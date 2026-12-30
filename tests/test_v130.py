import asyncio
import ctypes
import sys
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import call, patch

from fastapi.testclient import TestClient

from server import scanner
from server.app import create_app
from server.config import Config
from server.models import ScheduleCreate
from server.scheduler import WakeScheduler
from server.storage import Store


DEVICE = {"name": "Office", "mac": "AA:BB:CC:DD:EE:FF", "ip": "10.0.0.10", "port": 7}
SECOND = {"name": "Lab", "mac": "00:11:22:33:44:55", "ip": "10.0.0.11"}
SCHEDULE = {**DEVICE, "name": "Morning", "cron": "30 8 * * 1-5", "enabled": False}
SETTINGS = {"default_broadcast": "10.0.0.255", "default_port": 8, "default_repeat": 5}


class TrayTests(unittest.TestCase):
    def test_non_windows_imports_and_noops(self):
        for platform in ("linux", "darwin"):
            with self.subTest(platform=platform), patch.dict(sys.modules), \
                    patch.object(sys, "platform", platform), \
                    patch.object(ctypes, "WINFUNCTYPE", create=True, side_effect=AttributeError):
                for name in ("desktop", "desktop.tray", "desktop.windows_app"):
                    sys.modules.pop(name, None)
                from desktop import tray, windows_app

                self.assertIs(windows_app.SystemTray, tray.SystemTray)
                for name in ("wintypes", "_WNDPROC", "_WNDCLASSW", "_NOTIFYICONDATAW"):
                    self.assertFalse(hasattr(tray, name))
                self.assertFalse(tray.get_autostart())
                self.assertFalse(tray.set_autostart(True))
                icon = tray.SystemTray("http://localhost", None, None)
                self.assertFalse(icon.start())
                icon.stop()


class ManualWakeTests(unittest.TestCase):
    def test_manual_runs_bypass_claim_but_suppress_same_minute_ticks(self):
        store = Store(Path(self.enterContext(TemporaryDirectory())))
        scheduler = WakeScheduler(store)
        row = store.create_schedule(ScheduleCreate(**DEVICE, cron="* * * * *"))
        when = datetime(2026, 1, 5, 8, 30, 10).astimezone()
        self.enterContext(patch("server.scheduler.get_lan_interfaces", return_value=[]))
        send = self.enterContext(patch("server.wol.send_wol", return_value={"packets_sent": 3}))
        with patch("server.scheduler.datetime", wraps=datetime) as clock:
            for i in (0, 1):
                clock.now.return_value = when + timedelta(seconds=i)
                result = scheduler.run_schedule_now(row["id"])
                self.assertEqual(result["packets_sent"], 3)
                self.assertEqual(result["schedule"]["last_run_at"], clock.now.return_value.isoformat())
                self.assertEqual(result["schedule"]["last_status"], "ok")
                scheduler.tick_once(when + timedelta(seconds=20))
                self.assertEqual(send.call_count, i + 1)
        self.assertEqual([r["success"] for r in store.history(10)], [True, True])
        scheduler.tick_once(when + timedelta(minutes=1))
        scheduler.tick_once(when + timedelta(minutes=1, seconds=10))
        self.assertEqual(send.call_count, 3)


class HostnameTests(unittest.IsolatedAsyncioTestCase):
    async def test_only_refresh_resolves_first_32_and_tolerates_failures(self):
        rows = [{**DEVICE, "ip": f"10.0.0.{n}", "arp_state": "reachable"} for n in range(1, 35)]

        def lookup(ip):
            if ip == "10.0.0.2":
                raise OSError
            return "pc-" + ip.split(".")[-1], [], [ip]

        with patch.object(scanner, "read_neighbors", return_value=rows), patch.object(scanner, "_refresh"), \
                patch.object(scanner.socket, "gethostbyaddr", side_effect=lookup) as dns:
            cached = await scanner.scan_lan("linux", [], [])
            dns.assert_not_called()
            self.assertTrue(all(r["hostname"] == "" for r in cached["devices"]))
            result = await scanner.scan_lan("linux", ["10.0.0.99"], [], True)
        self.assertEqual(dns.call_count, 32)
        names = [r["hostname"] for r in result["devices"]]
        self.assertEqual(names[:3], ["pc-1", "", "pc-3"])
        self.assertEqual(names[-3:], ["pc-32", "", ""])
        self.assertIsNone(result["warning"])

    async def test_timeout_retains_completed_names(self):
        rows = [{**r, "arp_state": "reachable"} for r in (DEVICE, SECOND)]
        to_thread = asyncio.to_thread
        cancelled = asyncio.Event()

        async def stall_one(func, *args):
            if func is scanner.socket.gethostbyaddr and args == (DEVICE["ip"],):
                try:
                    await asyncio.Event().wait()
                finally:
                    cancelled.set()
            return await to_thread(func, *args)

        with patch.object(scanner, "read_neighbors", return_value=rows), patch.object(scanner, "_refresh"), \
                patch.object(scanner.socket, "gethostbyaddr", return_value=("lab.local", [], [])), \
                patch.object(asyncio, "to_thread", stall_one):
            result = await asyncio.wait_for(scanner.scan_lan("linux", ["10.0.0.99"], [], True), 1.5)
        self.assertTrue(cancelled.is_set())
        self.assertEqual([r["hostname"] for r in result["devices"]], ["", "lab.local"])


class V130ApiTests(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(TemporaryDirectory()))
        self.app = create_app(Config(data_dir=root, api_key="secret-test-key"))
        self.store = self.app.state.store
        self.enterContext(patch("server.app.get_lan_ips", return_value=[]))
        self.interfaces = self.enterContext(patch("server.app.get_lan_interfaces", return_value=[]))
        self.send = self.enterContext(patch("server.wol.send_wol", return_value={"packets_sent": 6}))
        self.client = self.enterContext(TestClient(self.app))
        self.client.headers["X-API-Key"] = "secret-test-key"

    def add_device(self, data):
        response = self.client.post("/api/devices", json=data)
        self.assertEqual(response.status_code, 201)
        return response.json()["device"]["id"]

    def test_new_endpoints_require_auth(self):
        del self.client.headers["X-API-Key"]
        self.assertEqual(self.client.get("/api/backup").status_code, 401)
        self.assertEqual(self.client.post("/api/backup/import", json={}).status_code, 401)
        self.assertEqual(self.client.post("/api/wake/batch", json={"device_ids": ["x"]}).status_code, 401)
        self.send.assert_not_called()

    def test_server_clock_and_version(self):
        self.assertEqual(self.client.get("/api/health").json()["version"], "1.3.0")
        before = datetime.now().astimezone()
        info = self.client.get("/api/server/info").json()
        stamp = datetime.fromisoformat(info["server_time"])
        self.assertLessEqual(before, stamp)
        self.assertLessEqual(stamp, datetime.now().astimezone())
        self.assertEqual(stamp.utcoffset(), stamp.astimezone().utcoffset())
        self.assertEqual(info["timezone"], stamp.astimezone().tzname() or "UTC")

    def test_export_round_trip_without_auth_or_runtime_state(self):
        old_id = self.add_device({**DEVICE, "probe_port": 8080, "favorite": True})
        schedule = self.client.post("/api/schedules", json={**SCHEDULE, "device_id": old_id}).json()["schedule"]
        self.client.put("/api/server/settings", json=SETTINGS)
        response = self.client.get("/api/backup")
        backup = response.json()
        self.assertEqual(set(backup), {"version", "exported_at", "devices", "schedules", "settings"})
        self.assertEqual(backup["version"], "1.3.0")
        self.assertIsNotNone(datetime.fromisoformat(backup["exported_at"]).tzinfo)
        self.assertEqual(backup["schedules"], [schedule])
        self.assertEqual(backup["devices"], self.store.devices())
        self.assertEqual(backup["settings"], SETTINGS)
        auth = self.store.auth_state()
        for field in ("api_key", "api_key_hash", "password_hash", "hmac_secret"):
            self.assertNotIn(field, response.text)
            if auth[field]:
                self.assertNotIn(auth[field], response.text)

        self.store.delete_device(old_id)
        self.store.delete_schedule(schedule["id"])
        self.client.put("/api/server/settings", json={**SETTINGS, "default_port": 9})
        backup["schedules"][0]["last_status"] = "error"
        for _ in range(2):
            restored = self.client.post("/api/backup/import", json=backup)
            self.assertEqual(restored.json(), {"ok": True, "devices_imported": 1,
                                                "schedules_imported": 1, "settings_updated": True})
        device, = self.store.devices()
        self.assertNotEqual(device["id"], old_id)
        self.assertEqual(device["probe_port"], 8080)
        self.assertTrue(device["favorite"])
        restored, = self.store.schedules()
        self.assertEqual(restored["device_id"], device["id"])
        self.assertIsNone(restored["last_status"])
        self.assertEqual(self.store.settings(), SETTINGS)
        self.assertEqual(self.store.auth_state(), auth)

    def test_import_normalizes_mac_and_matches_schedule_tuple(self):
        device_id = self.add_device(DEVICE)
        original = self.client.post("/api/schedules", json=SCHEDULE).json()["schedule"]
        payload = {
            "devices": [{**DEVICE, "name": "Updated", "mac": "aabb.ccdd.eeff"}, SECOND],
            "schedules": [{**SCHEDULE, "mac": "aa-bb-cc-dd-ee-ff", "cron": "30  8 * * 1-5", "port": 8},
                          {**SCHEDULE, "cron": "0 10 * * *"}, {**SCHEDULE, "name": "Other"}],
        }
        for _ in range(2):
            reply = self.client.post("/api/backup/import", json=payload)
            self.assertEqual(reply.json(), {"ok": True, "devices_imported": 2,
                                             "schedules_imported": 3, "settings_updated": False})
        devices = {d["id"]: d for d in self.store.devices()}
        self.assertEqual(len(devices), 2)
        self.assertEqual(devices[device_id]["name"], "Updated")
        self.assertEqual(len(self.store.schedules()), 3)
        self.assertEqual(self.store.get_schedule(original["id"])["port"], 8)

    def test_invalid_import_does_not_write(self):
        for body in ({"devices": [DEVICE] * 501}, {"schedules": [SCHEDULE] * 201},
                     {"devices": [DEVICE], "schedules": [{**SCHEDULE, "cron": "bad"}]},
                     {"settings": {**SETTINGS, "default_repeat": True}},
                     {"devices": [{**DEVICE, "unknown": 1}]}, {"api_key": "no"}):
            self.assertEqual(self.client.post("/api/backup/import", json=body).status_code, 422)
        self.assertEqual(self.store.devices(), [])
        self.assertEqual(self.store.schedules(), [])

    def test_import_rolls_back_on_storage_failure(self):
        body = {"devices": [DEVICE], "schedules": [SCHEDULE], "settings": SETTINGS}
        with patch.object(self.store, "_set_settings", side_effect=RuntimeError("write failed")):
            with self.assertRaisesRegex(RuntimeError, "write failed"):
                self.client.post("/api/backup/import", json=body)
        self.assertEqual(self.store.devices(), [])
        self.assertEqual(self.store.schedules(), [])

    def test_batch_order_delay_missing_and_history(self):
        first, second = self.add_device(DEVICE), self.add_device(SECOND)
        self.client.put("/api/server/settings", json=SETTINGS)
        ids = [first, "absent", first, second, "absent"]
        with patch("server.app.asyncio.sleep") as sleep:
            reply = self.client.post("/api/wake/batch", json={"device_ids": ids, "delay_ms": 125})
        sleep.assert_awaited_once_with(0.125)
        self.interfaces.assert_called_once_with()
        data = reply.json()
        results = data.pop("results")
        self.assertEqual(data, {"ok": True, "total": 3, "succeeded": 2, "failed": 1})
        self.assertEqual([r["device_id"] for r in results], [first, "absent", second])
        self.assertEqual([r["packets_sent"] for r in results], [6, 0, 6])
        self.assertFalse(results[1]["ok"])
        self.assertEqual(results[1]["message"], "Device not found")
        self.assertEqual(self.send.call_args_list, [
            call(DEVICE["mac"], DEVICE["ip"], 7, 5, interfaces=[]),
            call(SECOND["mac"], SECOND["ip"], 9, 5, interfaces=[]),
        ])
        history = self.store.history(10)
        self.assertEqual([h["device_id"] for h in history], [second, first])
        self.assertTrue(all(h["success"] for h in history))
        self.assertEqual(results[0]["message"], history[1]["message"])

    def test_batch_continues_after_send_failure_and_handles_no_success(self):
        ids = [self.add_device(DEVICE), self.add_device(SECOND)]
        self.send.side_effect = [OSError("private details"), {"packets_sent": 1}]
        reply = self.client.post("/api/wake/batch", json={"device_ids": ids})
        self.assertNotIn("private details", reply.text)
        self.assertEqual([r["ok"] for r in reply.json()["results"]], [False, True])
        self.assertEqual([h["success"] for h in self.store.history(10)], [True, False])
        failed = self.client.post("/api/wake/batch", json={"device_ids": ["missing"]}).json()
        self.assertFalse(failed["ok"])
        self.assertEqual(failed["failed"], 1)
        self.assertEqual(len(self.store.history(10)), 2)

    def test_batch_validation(self):
        for ids, delay in (([], 0), (["x"] * 33, 0), ([True], 0), (["x"], -1),
                           (["x"], 10001), (["x"], "1")):
            body = {"device_ids": ids, "delay_ms": delay}
            self.assertEqual(self.client.post("/api/wake/batch", json=body).status_code, 422)
        self.send.assert_not_called()
