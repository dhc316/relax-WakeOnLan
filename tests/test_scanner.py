import unittest
from unittest.mock import AsyncMock, Mock, patch

from server import scanner


WINDOWS = """
Interface: 192.168.1.3 --- 0x12
  Internet Address      Physical Address      Type
  192.168.1.101         aa-bb-cc-dd-ee-ff     dynamic
  192.168.1.102         00-00-00-00-00-00     static
  192.168.1.103         incomplete
  192.168.1.104         01-00-5e-00-00-02     static
  192.168.1.105         ff-ff-ff-ff-ff-ff     static
  192.168.1.106         33-33-00-00-00-01     dynamic
  192.168.1.999         aa-bb-cc-dd-ee-ff     dynamic
接口: 10.0.0.1 --- 0x8
  10.0.0.2              00-11-22-33-44-55     动态
"""

PROC = """
IP address       HW type     Flags       HW address            Mask     Device
192.168.1.101    0x1         0x2         aa:bb:cc:dd:ee:ff     *        eth0
192.168.1.128    0x1         0x0         14:22:33:44:55:66     *        eth0
192.168.1.129    0x1         0x2         00:00:00:00:00:00     *        eth0
192.168.1.254    0x1         0x6         ff:ff:ff:ff:ff:ff     *        eth0
192.168.1.107    0x1         0x2         03:66:77:88:99:00     *        eth0
malformed line
"""

NEIGH = """
192.168.1.101 dev eth0 lladdr aa:bb:cc:dd:ee:ff STALE
192.168.1.102 dev eth0 INCOMPLETE
192.168.1.103 dev eth0 lladdr 00:02:20:33:44:55 FAILED
fe80::dead:beef dev eth0 lladdr a0:22:33:44:55:66 REACHABLE
"""


class ScannerTests(unittest.IsolatedAsyncioTestCase):
    def test_windows(self):
        self.assertEqual(scanner.parse_windows_arp(WINDOWS), [
            {"ip": "192.168.1.101", "mac": "AA:BB:CC:DD:EE:FF", "interface": "192.168.1.3", "arp_state": "arp_cache"},
            {"ip": "10.0.0.2", "mac": "00:11:22:33:44:55", "interface": "10.0.0.1", "arp_state": "arp_cache"},
        ])

    def test_linux(self):
        row = {"ip": "192.168.1.101", "mac": "AA:BB:CC:DD:EE:FF", "interface": "eth0"}
        self.assertEqual(scanner.parse_proc_arp(PROC), [{**row, "arp_state": "arp_cache"}])
        expected = [{**row, "arp_state": "stale"}]
        self.assertEqual(scanner.parse_ip_neigh(NEIGH), expected)
        with patch.object(scanner.Path, "read_text", side_effect=PermissionError), \
                patch.object(scanner, "_command", return_value=NEIGH):
            self.assertEqual(scanner.read_neighbors("docker"), expected)

    @patch("server.scanner._command", return_value=WINDOWS)
    async def test_saved_matches(self, command):
        result = await scanner.scan_lan("windows", [], [{"mac": "aabb.ccdd.eeff", "id": "123"}])
        command.assert_called_once_with("arp", "-a")
        self.assertIsNone(result["warning"])
        found, unknown = result["devices"]
        self.assertEqual(found["saved_device_id"], "123")
        self.assertTrue(found["online"])
        self.assertEqual(found["source"], "arp")
        self.assertEqual(found["last_seen"], result["scanned_at"])
        self.assertIsNone(unknown["saved_device_id"])

    @patch("server.scanner.read_neighbors", side_effect=PermissionError)
    @patch("server.scanner._refresh", side_effect=TimeoutError)
    async def test_restrictions(self, refresh, read):
        result = await scanner.scan_lan("docker", ["10.0.0.3"], [], True)
        self.assertTrue(result["warning"])
        self.assertEqual(result["devices"], [])
        refresh.assert_awaited_once_with("10.0.0.3")

    async def test_refresh_boundaries_without_network(self):
        loop = Mock(sock_sendto=AsyncMock())
        with patch("server.scanner.socket"), \
                patch("server.scanner.asyncio.get_running_loop", return_value=loop), \
                patch("server.scanner.asyncio.sleep", new_callable=AsyncMock):
            await scanner._refresh("192.168.50.3")
            with self.assertRaises(OSError):
                await scanner._refresh("203.0.113.1")
        hosts = {call.args[2][0] for call in loop.sock_sendto.await_args_list}
        self.assertEqual(hosts, {f"192.168.50.{i}" for i in range(1, 255) if i != 3})
