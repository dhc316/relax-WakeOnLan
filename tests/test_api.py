import os
import unittest
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from uuid import UUID

from fastapi.testclient import TestClient

from server.app import create_app
from server.config import Config, get_lan_ips
from server.models import DeviceUpdate


ROOT = Path(__file__).resolve().parents[1]
MAC = "AA:BB:CC:DD:EE:FF"
DEVICE = {"name": "书房电脑", "mac": "aabb.ccdd.eeff", "ip": "192.168.1.100"}


class ApiTests(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch("server.app.get_lan_ips", return_value=["192.168.1.8"]))
        data = Path(self.enterContext(TemporaryDirectory(dir=ROOT / "server")))
        self.config = Config(data_dir=data, api_key="test-key", platform="linux")
        self.app = create_app(self.config)
        self.client = self.enterContext(TestClient(self.app))
        self.client.headers["X-API-Key"] = "test-key"

    def assert_error(self, response, status, code=None):
        self.assertEqual(response.status_code, status)
        self.assertEqual(set(response.json()), {"error"})
        error = response.json()["error"]
        self.assertEqual(set(error), {"code", "message"})
        self.assertIn(error["code"], {"UNAUTHORIZED", "INVALID_MAC", "INVALID_IP", "NOT_FOUND",
                                      "RATE_LIMITED", "SETUP_ALREADY_DONE", "INTERNAL_ERROR",
                                      "INVALID_CURRENT_PASSWORD"})
        self.assertTrue(error["message"])
        if code:
            self.assertEqual(error["code"], code)

    def add_device(self):
        response = self.client.post("/api/devices", json=DEVICE)
        self.assertEqual(response.status_code, 201)
        return response.json()["device"]

    def test_fresh_server(self):
        with TemporaryDirectory(dir=ROOT / "server") as tmp, \
                TestClient(create_app(Config(data_dir=Path(tmp)))) as client:
            health = client.get("/api/health").json()
            self.assertEqual(set(health), {"status", "app", "version", "platform", "auth_required",
                                           "initialized", "setup_local_only", "hostname", "lan_ips", "port"})
            self.assertFalse(health["initialized"])
            self.assertTrue(health["auth_required"])
            self.assertEqual(health["app"], "Relax WakeOnLan")
            self.assertEqual(health["status"], "ok")
            self.assertEqual(health["version"], "1.3.0")
            self.assertEqual(health["port"], 8787)
            self.assertEqual(health["lan_ips"], ["192.168.1.8"])
            self.assert_error(client.get("/api/server/info"), 401, "UNAUTHORIZED")
            setup = client.post("/api/auth/setup", json={"password": "1234"})
            self.assertEqual(setup.status_code, 200)
            self.assertTrue(client.get("/api/health").json()["initialized"])
            login = client.post("/api/auth/login", json={"api_key": setup.json()["api_key"]})
            client.headers["Authorization"] = "Bearer " + login.json()["token"]
            self.assertEqual(client.get("/api/auth/me").json()["auth_type"], "session")

    def test_auth_required(self):
        del self.client.headers["X-API-Key"]
        for method, paths in [
            ("GET", ["auth/me", "devices", "lan/devices", "history", "server/info"]),
            ("POST", ["auth/password", "auth/rotate-key", "wake", "devices", "lan/scan"]),
            ("PUT", ["devices/1", "server/settings"]), ("DELETE", ["devices/1", "history"]),
        ]:
            for path in paths:
                with self.subTest(path=path, method=method):
                    self.assert_error(self.client.request(method, "/api/" + path), 401, "UNAUTHORIZED")

    def test_devices(self):
        device = self.add_device()
        UUID(device["id"])
        datetime.fromisoformat(device["created_at"])
        self.assertEqual(device, {**DEVICE, "id": device["id"], "mac": MAC, "port": 9,
                                  "probe_port": None, "note": "", "favorite": False, "last_woken_at": None,
                                  "created_at": device["created_at"], "updated_at": device["created_at"]})
        url = "/api/devices/" + device["id"]
        updated = self.client.put(url, json={"name": "new", "favorite": True, "port": 7}).json()["device"]
        self.assertTrue(updated["favorite"])
        self.assertEqual(updated["name"], "new")
        self.assertEqual(updated["mac"], MAC)
        self.assertEqual(updated["port"], 7)
        self.assertEqual(self.client.get("/api/devices").json(), {"devices": [updated]})
        self.assertEqual(self.client.delete(url).json(), {"deleted": True, "id": device["id"]})
        self.assertEqual(self.client.get("/api/devices").json(), {"devices": []})
        self.assert_error(self.client.delete(url), 404, "NOT_FOUND")
        self.assert_error(self.client.put(url, json={"note": "x"}), 404, "NOT_FOUND")

    def test_concurrent_updates(self):
        device = self.add_device()
        store = self.app.state.store
        with ThreadPoolExecutor(max_workers=4) as pool:
            changes = [DeviceUpdate(name="new"), DeviceUpdate(favorite=True),
                       DeviceUpdate(note="changed"), DeviceUpdate(port=8)]
            futures = [pool.submit(store.update_device, device["id"], change) for change in changes]
            for future in futures:
                future.result()
        saved = store.devices()[0]
        self.assertEqual((saved["name"], saved["favorite"], saved["note"], saved["port"]),
                         ("new", True, "changed", 8))

    @patch("server.wol.socket")
    def test_wake_and_history(self, mock_socket):
        client = self.client
        device = self.add_device()
        result = client.post("/api/wake", json={"mac": DEVICE["mac"], "ip": "192.168.1.255"})
        self.assertEqual(result.status_code, 200)
        wake = result.json()
        self.assertEqual(set(wake), {"ok", "mac", "targets_sent", "packets_sent", "history_entry"})
        self.assertTrue(wake["ok"])
        self.assertEqual(wake["mac"], MAC)
        self.assertEqual(wake["targets_sent"], ["192.168.1.255:9", "255.255.255.255:9"])
        self.assertEqual(wake["packets_sent"], 6)
        udp = mock_socket.socket.return_value.__enter__.return_value
        self.assertEqual(udp.sendto.call_count, 6)
        entry = wake["history_entry"]
        UUID(entry["id"])
        self.assertEqual(entry, {
            "id": entry["id"], "device_id": device["id"], "device_name": device["name"],
            "mac": MAC, "ip": "192.168.1.255", "port": 9, "mode": "server",
            "success": True, "message": "已通过服务端发送 6 个魔术包", "timestamp": entry["timestamp"],
        })
        saved = client.get("/api/devices").json()["devices"][0]
        self.assertEqual(saved["last_woken_at"], entry["timestamp"])
        second = client.post("/api/wake", json={"mac": MAC, "device_id": device["id"], "ip": None,
                                                "port": 7, "repeat": 1}).json()
        self.assertEqual(second["targets_sent"], ["255.255.255.255:7", "192.168.1.255:7"])
        self.assertEqual(second["packets_sent"], 2)
        self.assertEqual(client.get("/api/history?limit=1").json(), {"history": [second["history_entry"]]})
        self.assertEqual(client.get("/api/history").json(), {"history": [second["history_entry"], entry]})
        self.assertEqual(client.delete("/api/history").json(), {"cleared": True})
        self.assertEqual(client.get("/api/history").json(), {"history": []})

    @patch("server.wol.socket")
    def test_wake_mismatched_id(self, udp):
        wrong = self.add_device()
        body = {"device_id": wrong["id"], "mac": "0011.2233.4455"}
        entry = self.client.post("/api/wake", json=body).json()["history_entry"]
        self.assertIsNone(entry["device_id"])
        right = self.client.post("/api/devices", json={
            "name": "target", "mac": "00:11:22:33:44:55",
        }).json()["device"]
        entry = self.client.post("/api/wake", json=body).json()["history_entry"]
        self.assertEqual(entry["device_id"], right["id"])
        times = {d["id"]: d["last_woken_at"] for d in self.app.state.store.devices()}
        self.assertIsNone(times[wrong["id"]])
        self.assertEqual(times[right["id"]], entry["timestamp"])

    @patch("server.wol.send_wol", side_effect=PermissionError("private details"))
    def test_wake_failure(self, send):
        self.add_device()
        result = self.client.post("/api/wake", json={"mac": MAC})
        self.assert_error(result, 500, "INTERNAL_ERROR")
        self.assertNotIn("private details", result.text)
        self.assertFalse(self.client.get("/api/history").json()["history"][0]["success"])
        self.assertIsNone(self.client.get("/api/devices").json()["devices"][0]["last_woken_at"])

    @patch("server.wol.send_wol")
    def test_validation(self, send):
        for body, code in [({"mac": "invalid"}, "INVALID_MAC"), ({"ip": "::1"}, "INVALID_IP"),
                           ({"port": 0}, None), ({"repeat": 11}, None)]:
            self.assert_error(self.client.post("/api/wake", json={"mac": MAC, **body}), 422, code)
        send.assert_not_called()
        self.assert_error(self.client.post("/api/devices", json={**DEVICE, "ip": "bad"}), 422, "INVALID_IP")
        self.assert_error(self.client.put("/api/devices/x", json={"mac": None}), 422, "INVALID_MAC")
        self.assert_error(self.client.put("/api/server/settings", json={
            "default_broadcast": "", "default_repeat": 1, "default_port": 7,
        }), 422, "INVALID_IP")

    @patch("server.probe.probe_host", return_value={"online": True})
    @patch("server.scanner.read_neighbors")
    @patch("server.scanner._refresh")
    def test_lan(self, refresh, read, probe_host):
        read.return_value = [{"ip": DEVICE["ip"], "mac": MAC, "interface": "eth0"}]
        saved = self.add_device()
        data = self.client.get("/api/lan/devices").json()
        refresh.assert_not_awaited()
        self.assertEqual(set(data), {"devices", "scanned_at", "warning"})
        row = data["devices"][0]
        self.assertEqual(row["saved_device_id"], saved["id"])
        self.assertEqual(row["mac"], MAC)
        self.assertEqual(row["reachability"], "arp_cache")
        probe_host.assert_not_awaited()
        self.assertIsNone(data["warning"])
        self.assertEqual(self.client.get("/api/lan/devices?refresh=true").status_code, 200)
        scanned = self.client.post("/api/lan/scan")
        self.assertEqual(scanned.status_code, 200)
        self.assertEqual(scanned.json()["devices"][0]["reachability"], "confirmed")
        self.assertEqual(refresh.await_count, 2)

    def test_settings_and_restart(self):
        def stable_info(response):
            info = response.json()
            for key in ("server_time", "timezone"):
                value = info.pop(key, None)
                self.assertIsInstance(value, str, key)
                self.assertTrue(value.strip(), key)
            return info

        response = self.client.get("/api/server/info")
        self.assertEqual(response.headers["cache-control"], "no-store")
        info = stable_info(response)
        self.assertEqual(info, {
            "hostname": info["hostname"], "platform": "linux", "host": "0.0.0.0", "port": 8787,
            "lan_urls": ["http://192.168.1.8:8787"], "api_key": "test-key", "has_password": False,
            "default_broadcast": "255.255.255.255", "default_port": 9, "default_repeat": 3,
        })
        new = {"default_broadcast": "10.0.1.255", "default_port": 7, "default_repeat": 2}
        response = self.client.put("/api/server/settings", json=new)
        self.assertEqual(response.json(), {"ok": True, **new})
        with TestClient(create_app(self.config)) as restarted:
            restarted.headers["X-API-Key"] = "test-key"
            self.assertEqual(stable_info(restarted.get("/api/server/info")), {**info, **new})
            with patch("server.wol.socket"):
                result = restarted.post("/api/wake", json={"mac": MAC}).json()
                self.assertEqual(result["targets_sent"], ["10.0.1.255:7", "255.255.255.255:7"])
                self.assertEqual(result["packets_sent"], 4)

    def test_web_and_cors(self):
        del self.client.headers["X-API-Key"]
        index = self.client.get("/")
        self.assertTrue(index.headers["content-type"].startswith("text/html"))
        self.assertEqual(index.content, (ROOT / "web" / "index.html").read_bytes())
        self.assertEqual(self.client.get("/some/route").content, index.content)
        for asset in ("styles.css", "ui.js", "assets/brand.svg", "core/api.js"):
            file = ROOT / "web" / asset
            response = self.client.get("/" + asset)
            if file.is_file():
                self.assertEqual(response.content, file.read_bytes())
            else:
                self.assertEqual(response.status_code, 404)
        self.assert_error(self.client.get("/api/missing"), 404, "NOT_FOUND")
        self.assert_error(self.client.post("/api/unknown"), 404, "NOT_FOUND")
        preflight = self.client.options("/api/devices", headers={
            "Origin": "https://example.test", "Access-Control-Request-Method": "PUT",
            "Access-Control-Request-Headers": "x-api-key",
        })
        self.assertEqual(preflight.status_code, 200)
        self.assertEqual(preflight.headers["access-control-allow-origin"], "*")

    def test_lan_ipv4_filtering(self):
        addresses = ["127.0.0.1", "192.168.1.8", "169.254.1.1", "192.168.1.8",
                     "224.0.0.1", "0.0.0.0", "255.255.255.255", "10.0.0.5"]
        records = [(None, None, None, None, (ip, 0)) for ip in addresses]
        with patch("server.config.sys.platform", "win32"), \
                patch("server.config.socket.getaddrinfo", return_value=records) as lookup:
            self.assertEqual(get_lan_ips(), ["10.0.0.5", "192.168.1.8"])
            lookup.side_effect = OSError
            self.assertEqual(get_lan_ips(), [])

    def test_cli_and_env(self):
        env = {"WOL_HOST": "localhost", "WOL_PORT": "9000", "WOL_TRUST_PROXY": "false",
               "WOL_ALLOW_ORIGINS": "https://example.test", "WOL_PLATFORM": "windows"}
        with patch.dict(os.environ, env, clear=True):
            cfg = Config.from_env()
            self.assertEqual((cfg.host, cfg.port, cfg.trust_proxy), ("localhost", 9000, False))
            self.assertEqual(cfg.allow_origins, env["WOL_ALLOW_ORIGINS"])
            self.assertEqual(cfg.platform, "windows")
        from server.main import main
        with patch("server.main.uvicorn.run") as run, patch("sys.argv", [
            "server.main", "--host", "127.0.0.1", "--port", "8888",
            "--data-dir", str(self.config.data_dir),
        ]):
            main()
            self.assertEqual(run.call_args.kwargs, {
                "host": "127.0.0.1", "port": 8888, "proxy_headers": False,
            })
            self.assertEqual(run.call_args.args[0].state.config.data_dir, self.config.data_dir)
