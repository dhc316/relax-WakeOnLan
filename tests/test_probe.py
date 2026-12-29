import asyncio
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

from fastapi.testclient import TestClient

from desktop import tray, windows_app
from server import probe, wol
from server.app import create_app
from server.auth import is_local_or_lan_ip
from server.config import Config, LanInterface, parse_windows_ipconfig


class V110HardeningAndProbeTests(unittest.TestCase):
    def test_is_local_or_lan_ip(self):
        for ok in ("127.0.0.1", "::1", "192.168.1.20", "10.0.0.5", "172.16.8.1", "testclient"):
            self.assertTrue(is_local_or_lan_ip(ok), ok)
        for bad in ("8.8.8.8", "1.1.1.1", "203.0.113.5", "unknown", ""):
            self.assertFalse(is_local_or_lan_ip(bad), bad)

    def test_setup_blocks_public_ip_via_trusted_proxy_unless_allowed(self):
        with tempfile.TemporaryDirectory() as tmp:
            cfg = Config(data_dir=Path(tmp), trust_proxy=True, trusted_proxies="testclient,127.0.0.1")
            client = TestClient(create_app(cfg))
            self.assertTrue(client.get("/api/health").json()["setup_local_only"])

            blocked = client.post(
                "/api/auth/setup",
                json={"password": "secret123"},
                headers={"X-Forwarded-For": "203.0.113.99"},
            )
            self.assertEqual(blocked.status_code, 403)
            self.assertEqual(blocked.json()["error"]["code"], "SETUP_LOCAL_ONLY")

            allowed_lan = client.post(
                "/api/auth/setup",
                json={"password": "secret123"},
                headers={"X-Forwarded-For": "192.168.1.50"},
            )
            self.assertEqual(allowed_lan.status_code, 200)

        with tempfile.TemporaryDirectory() as tmp:
            cfg = Config(
                data_dir=Path(tmp),
                trust_proxy=True,
                trusted_proxies="testclient",
                allow_remote_setup=True,
            )
            client = TestClient(create_app(cfg))
            self.assertFalse(client.get("/api/health").json()["setup_local_only"])
            res = client.post(
                "/api/auth/setup",
                json={"password": "secret123"},
                headers={"X-Forwarded-For": "203.0.113.99"},
            )
            self.assertEqual(res.status_code, 200)

    def test_windows_ipconfig_parsing_and_non24_broadcast(self):
        sample = """
Windows IP Configuration

以太网适配器 vEthernet (WSL):
   IPv4 地址 . . . . . . . . . . . . : 172.24.16.1
   子网掩码  . . . . . . . . . . . . : 255.255.240.0

未知适配器 Clash:
   IPv4 地址 . . . . . . . . . . . . : 198.18.0.1
   子网掩码  . . . . . . . . . . . . : 255.255.0.0

无线局域网适配器 WLAN:
   IPv4 地址 . . . . . . . . . . . . : 192.168.1.10(首选)
   子网掩码  . . . . . . . . . . . . : 255.255.255.128

Ethernet adapter Office:
   IPv4 Address. . . . . . . . . . . : 10.1.2.3
   Subnet Mask . . . . . . . . . . . : 255.255.0.0
"""
        ifaces = parse_windows_ipconfig(sample)
        ips = [i.ip for i in ifaces]
        self.assertEqual(ips, ["10.1.2.3", "192.168.1.10"])
        self.assertEqual(wol.broadcast_for("192.168.1.42", ifaces), "192.168.1.127")
        self.assertEqual(wol.broadcast_for("10.1.99.5", ifaces), "10.1.255.255")

    def test_multi_nic_wol_binds_matching_interface(self):
        ifaces = [
            LanInterface("eth0", "192.168.1.10", "255.255.255.128", "192.168.1.127"),
            LanInterface("eth1", "10.0.0.5", "255.255.255.0", "10.0.0.255"),
        ]
        with patch("server.wol.socket.socket") as sock_cls:
            sock = sock_cls.return_value.__enter__.return_value
            res = wol.send_wol("AA:BB:CC:DD:EE:FF", "192.168.1.42", port=9, repeat=1, interfaces=ifaces)
            self.assertIn("192.168.1.127:9", res["targets_sent"])
            sock.bind.assert_called_once_with(("192.168.1.10", 0))

    def test_probe_host_tcp_connect_rst_timeout_and_broadcast(self):
        # Broadcast skipped cleanly
        bcast = asyncio.run(probe.probe_host("192.168.1.255"))
        self.assertFalse(bcast["online"])
        self.assertFalse(bcast["checked"])
        self.assertEqual(bcast["method"], "broadcast_address")

        # TCP RST == host is awake!
        async def fake_rst(host, port):
            raise ConnectionRefusedError()

        with patch("server.probe.asyncio.open_connection", side_effect=fake_rst):
            rst = asyncio.run(probe.probe_host("192.168.1.108", ports=[445], timeout=0.5))
            self.assertTrue(rst["online"])
            self.assertTrue(rst["checked"])
            self.assertEqual(rst["method"], "tcp_rst")

        # TCP Connect == host is awake!
        writer = MagicMock()
        async def fake_wait_closed():
            return None
        writer.wait_closed = fake_wait_closed

        async def fake_connect(host, port):
            return MagicMock(), writer

        with patch("server.probe.asyncio.open_connection", side_effect=fake_connect):
            conn = asyncio.run(probe.probe_host("192.168.1.108", ports=[3389], timeout=0.5))
            self.assertTrue(conn["online"])
            self.assertEqual(conn["method"], "tcp_connect")

        # Timeout == offline
        async def fake_timeout(host, port):
            raise TimeoutError()

        with patch("server.probe.asyncio.open_connection", side_effect=fake_timeout):
            off = asyncio.run(probe.probe_host("192.168.1.108", ports=[445], timeout=0.3))
            self.assertFalse(off["online"])
            self.assertTrue(off["checked"])
            self.assertEqual(off["method"], "timeout")

    def test_probe_and_device_status_api_endpoints(self):
        with tempfile.TemporaryDirectory() as tmp:
            client = TestClient(create_app(Config(data_dir=Path(tmp))))
            tok = client.post("/api/auth/setup", json={"password": "pass1234"}).json()["token"]
            headers = {"Authorization": f"Bearer {tok}"}
            dev = client.post(
                "/api/devices",
                headers=headers,
                json={"name": "PC", "mac": "AA:BB:CC:DD:EE:FF", "ip": "192.168.1.108", "port": 9},
            ).json()["device"]

            async def fake_rst(host, port):
                raise ConnectionRefusedError()

            with patch("server.probe.asyncio.open_connection", side_effect=fake_rst):
                r1 = client.post("/api/probe", headers=headers, json={"ip": "192.168.1.108", "ports": [445]})
                self.assertEqual(r1.status_code, 200)
                self.assertTrue(r1.json()["online"])
                self.assertEqual(r1.json()["method"], "tcp_rst")

                r2 = client.get("/api/devices/status", headers=headers)
                self.assertEqual(r2.status_code, 200)
                self.assertTrue(r2.json()["statuses"][dev["id"]]["online"])

    def test_desktop_tray_autostart_and_close_to_tray(self):
        class FakeKey:
            def __enter__(self): return self
            def __exit__(self, *a): return False

        store = {}
        fake_reg = MagicMock()
        fake_reg.HKEY_CURRENT_USER = 1
        fake_reg.KEY_READ = 2
        fake_reg.REG_SZ = 1
        fake_reg.OpenKey.return_value = FakeKey()
        fake_reg.CreateKey.return_value = FakeKey()
        fake_reg.SetValueEx.side_effect = lambda k, name, r, t, val: store.__setitem__(name, val)
        fake_reg.QueryValueEx.side_effect = lambda k, name: (store[name], 1) if name in store else (_ for _ in ()).throw(FileNotFoundError())
        fake_reg.DeleteValue.side_effect = lambda k, name: store.pop(name)

        self.assertFalse(tray.get_autostart(reg_module=fake_reg))
        self.assertTrue(tray.set_autostart(True, reg_module=fake_reg))
        self.assertTrue(tray.get_autostart(reg_module=fake_reg))
        self.assertIn("--start-minimized", store[tray.RUN_VALUE_NAME])
        self.assertTrue(tray.set_autostart(False, reg_module=fake_reg))
        self.assertFalse(tray.get_autostart(reg_module=fake_reg))

        win = MagicMock()
        quitting = {"quit": False}
        handler = windows_app.attach_close_to_tray(win, quitting)
        self.assertFalse(handler())
        win.hide.assert_called_once()
        quitting["quit"] = True
        self.assertTrue(handler())


if __name__ == "__main__":
    unittest.main()
