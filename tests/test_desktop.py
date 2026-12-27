import errno
import json
import os
import socket
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch
from urllib.request import ProxyHandler, build_opener

from desktop import windows_app as desktop


class DesktopTests(unittest.TestCase):
    def setUp(self):
        data = self.enterContext(tempfile.TemporaryDirectory())
        self.enterContext(patch.dict(os.environ, WOL_DATA_DIR=data, WOL_HOST="",
                                     WOL_PORT="", WOL_PASSWORD="", WOL_API_KEY=""))

    def test_cli(self):
        args = desktop.parse_args([])
        self.assertEqual((args.host, args.port, args.headless), ("0.0.0.0", 8787, False))
        os.environ.update(WOL_HOST="localhost", WOL_PORT="9000")
        args = desktop.parse_args([])
        self.assertEqual((args.host, args.port), ("localhost", 9000))
        args = desktop.parse_args(["--host", "127.0.0.1", "--port", "0", "--headless"])
        self.assertEqual((args.host, args.port, args.headless), ("127.0.0.1", 0, True))

    def test_headless_lifecycle(self):
        host = "127.0.0.1"
        os.environ["WOL_PORT"] = "0"
        with desktop.embedded_server(host, 0) as (bridge, thread):
            self.assertEqual(os.environ["WOL_PORT"], "0")
            self.assertTrue(thread.daemon and thread.is_alive())
            opener = build_opener(ProxyHandler({}))
            with opener.open(bridge.url + "/api/health", timeout=3) as response:
                health = json.load(response)
            self.assertEqual(health["status"], "ok")
            self.assertGreater(health["port"], 0)
            self.assertEqual(bridge.get_server_urls(), [f"http://{host}:{health['port']}"])
        self.assertFalse(thread.is_alive())
        with socket.socket() as probe:
            probe.settimeout(1)
            self.assertNotEqual(probe.connect_ex((host, health["port"])), 0)

    def test_window_reuses_live_instance_only(self):
        webview = Mock()
        with desktop.embedded_server("127.0.0.1", 0) as (bridge, thread):
            args = ["--host", "127.0.0.1", "--port", bridge.url.rsplit(":", 1)[1]]
            with patch.dict(sys.modules, webview=webview):
                desktop.main(args)
            self.assertEqual(webview.create_window.call_args.args[1], bridge.url)
            self.assertTrue(thread.is_alive())
            with self.assertRaises(OSError):
                desktop.main([*args, "--headless"])

    @patch.object(desktop.socket, "create_server", side_effect=OSError(errno.EADDRINUSE, "busy"))
    @patch.object(desktop, "HTTPConnection")
    def test_unrelated_instance_rejected(self, connection, bind):
        response = connection.return_value.getresponse.return_value.__enter__.return_value
        response.status = 200
        response.read.return_value = b'{"app":"other","status":"ok"}'
        with self.assertRaises(OSError):
            desktop.main([])
        connection.return_value.request.assert_called_once_with("GET", "/api/health")

    def test_window_close(self):
        webview = Mock()
        with patch.dict(sys.modules, webview=webview):
            desktop.main(["--host", "127.0.0.1", "--port", "0"])
        webview.start.assert_called_once_with()
        call = webview.create_window.call_args
        self.assertEqual(call.args, ("轻醒 · Relax WakeOnLan", call.kwargs["js_api"].url))

    def test_bridge(self):
        bridge = desktop.DesktopBridge(8787)
        with patch.object(desktop, "get_lan_ips", return_value=["192.168.1.5"]):
            self.assertEqual(bridge.get_server_urls(), [
                "http://127.0.0.1:8787", "http://192.168.1.5:8787"])
        with patch.object(desktop.subprocess, "run") as run:
            self.assertTrue(bridge.copy_to_clipboard("轻醒"))
            self.assertEqual(run.call_args.kwargs["input"], "轻醒".encode("utf-16le"))
            run.side_effect = OSError
            self.assertFalse(bridge.copy_to_clipboard("test"))
