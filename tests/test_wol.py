import socket
import unittest
from unittest.mock import call, patch

from pydantic import ValidationError

from server.models import WakeRequest, normalize_mac
from server.wol import build_magic_packet, resolve_targets, send_wol


MAC = "AA:BB:CC:DD:EE:FF"


class WakeTests(unittest.TestCase):
    def test_mac_forms(self):
        for text in (MAC, " aA-bB-CC-dd-ee-ff ", "aabbccddeeff",
                     "aabb.ccdd.eeff", "aa.bb.cc.dd.ee.ff"):
            with self.subTest(text=text):
                self.assertEqual(normalize_mac(text), MAC)
        for bad in (None, "", "a:b:c:d:e:f", "AABBCCDDEEFF00", "aabbccddeezz",
                    "aa-bb:cc:dd:ee:ff", "aa bb cc dd ee ff", "..aabb.ccdd.eeff", MAC + ":"):
            with self.subTest(text=bad), self.assertRaises(ValueError):
                normalize_mac(bad)

    def test_magic_packet(self):
        packet = build_magic_packet("aabb.ccdd.eeff")
        self.assertEqual(len(packet), 102)
        self.assertEqual(packet, b"\xff" * 6 + b"\xaa\xbb\xcc\xdd\xee\xff" * 16)

    def test_input_limits(self):
        for key, invalid in [("ip", ["::1", "1.2.3", "1.2.3.256", "host"]),
                             ("port", [0, 65536, True, 1.25, "9"]),
                             ("repeat", [-1, 0, 11, False])]:
            for value in invalid:
                with self.subTest(key=key, value=value), self.assertRaises(ValidationError):
                    WakeRequest(mac=MAC, **{key: value})
        self.assertEqual(WakeRequest(mac=MAC, port=65535, repeat=10).repeat, 10)
        self.assertEqual(WakeRequest(mac=MAC, port=1, repeat=1).port, 1)

    def test_target_derivation(self):
        global_ip = "255.255.255.255"
        self.assertEqual(resolve_targets("10.1.2.3"), ["10.1.2.3", "10.1.2.255", global_ip])
        self.assertEqual(resolve_targets("10.1.2.255"), ["10.1.2.255", global_ip])
        self.assertEqual(resolve_targets(global_ip), [global_ip])
        self.assertEqual(resolve_targets(None, []), [global_ip])
        self.assertEqual(resolve_targets("", ["10.0.1.5", "10.0.1.6", "192.168.1.23"]),
                         [global_ip, "10.0.1.255", "192.168.1.255"])

    @patch("server.wol.socket.socket")
    def test_partial_and_total_failure(self, udp):
        send = udp.return_value.__enter__.return_value.sendto
        send.side_effect = [OSError(), 102, OSError(), 102, 102]
        self.assertEqual(send_wol(MAC, "10.1.2.3", repeat=2), {
            "targets_sent": ["10.1.2.255:9", "255.255.255.255:9"], "packets_sent": 3,
        })
        send.side_effect = OSError("unreachable")
        with self.assertRaises(OSError):
            send_wol(MAC, "10.1.2.3")

    @patch("server.wol.socket.socket")
    def test_send(self, udp):
        result = send_wol(MAC, "192.168.1.16", 7, 2)
        udp.assert_called_once_with(socket.AF_INET, socket.SOCK_DGRAM)
        sock = udp.return_value.__enter__.return_value
        sock.setsockopt.assert_called_once_with(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        ips = ["192.168.1.16", "192.168.1.255", "255.255.255.255"]
        self.assertEqual(sock.sendto.call_args_list,
                         [call(build_magic_packet(MAC), (ip, 7)) for ip in ips for _ in range(2)])
        self.assertEqual(result, {"targets_sent": [ip + ":7" for ip in ips], "packets_sent": 6})
