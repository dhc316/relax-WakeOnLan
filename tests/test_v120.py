import asyncio
import sqlite3
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import UTC, datetime, timedelta
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from uuid import UUID

from fastapi.testclient import TestClient

from server import probe, scanner
from server.app import create_app
from server.config import Config
from server.models import DeviceCreate, DeviceUpdate, ScheduleCreate
from server.scheduler import NoRunInWindow, WakeScheduler, next_run_after, validate_cron
from server.storage import Store


DEVICE = {"name": "Office", "mac": "AA:BB:CC:DD:EE:FF", "ip": "192.168.1.10"}
SCHEDULE = {**DEVICE, "name": "Morning", "cron": "30 8 * * 1-5"}
INVALID = ("", "* * * *", "* * * * * *", "60 * * * *", "0 24 * * *",
           "0 0 0 * *", "0 0 32 * *", "0 0 * 13 *", "0 0 * * 8", "0 0 * * -1",
           "*/0 * * * *", "1/2 * * * *", "1-3/0 * * * *", "9-3 * * * *",
           "1,,2 * * * *", "1, * * * *", "0 0 * * Mon", "0 0 31 4,6 *", "0 0 30 2 *")


class ProbeAndScanTests(unittest.IsolatedAsyncioTestCase):
    async def test_custom_port_precedes_defaults(self):
        with patch.object(probe, "probe_host", return_value={"online": True}) as check:
            result = await probe.probe_devices([
                {**DEVICE, "id": "custom", "probe_port": 8123},
                {**DEVICE, "id": "default", "probe_port": None},
            ])
        check.assert_any_await(DEVICE["ip"], ports=[8123, *probe.DEFAULT_PROBE_PORTS],
                               timeout=1.0, interfaces=None)
        check.assert_any_await(DEVICE["ip"], ports=None, timeout=1.0, interfaces=None)
        self.assertEqual(set(result["statuses"]), {"custom", "default"})

    async def test_cached_scan_never_probes(self):
        states = ["REACHABLE", "STALE", "DELAY", "PROBE", "PERMANENT"]
        rows = scanner.parse_ip_neigh("\n".join(
            f"10.0.0.{i} dev eth0 lladdr aa:bb:cc:dd:ee:ff {state}"
            for i, state in enumerate(states, 1)
        ))
        rows += scanner.parse_windows_arp("10.0.0.6 aa-bb-cc-dd-ee-ff dynamic")
        rows += scanner.parse_proc_arp("10.0.0.7 0x1 0x2 aa:bb:cc:dd:ee:ff * eth0")
        self.assertEqual([r["arp_state"] for r in rows],
                         ["reachable"] + ["stale"] * 4 + ["arp_cache"] * 2)
        with patch.object(scanner, "read_neighbors", return_value=rows), \
                patch.object(probe, "probe_host") as check:
            found = (await scanner.scan_lan("linux", [], []))["devices"]
        check.assert_not_awaited()
        self.assertEqual([r["reachability"] for r in found], ["confirmed"] + ["arp_cache"] * 6)
        self.assertTrue(all(r["online"] is True for r in found))

    async def test_refresh_skips_reachable_and_caps_candidates(self):
        rows = [{**DEVICE, "arp_state": "reachable"}]
        rows.extend({**DEVICE, "ip": f"10.0.0.{i}", "arp_state": "stale"} for i in range(1, 66))

        async def check(ip, timeout):
            if ip == "10.0.0.2":
                raise TimeoutError
            return {"online": ip != "10.0.0.3"}

        with patch.object(scanner, "_refresh"), patch.object(scanner, "read_neighbors", return_value=rows), \
                patch.object(scanner.socket, "gethostbyaddr", side_effect=OSError), \
                patch.object(probe, "probe_host", side_effect=check) as tcp:
            found = (await scanner.scan_lan("linux", ["10.0.0.101"], [], True))["devices"]
        self.assertEqual(tcp.await_count, 64)
        self.assertTrue(all(c.kwargs == {"timeout": 0.35} for c in tcp.await_args_list))
        self.assertNotIn(DEVICE["ip"], [c.args[0] for c in tcp.await_args_list])
        self.assertEqual([r["reachability"] for r in found[:4]],
                         ["confirmed", "confirmed", "arp_cache", "arp_cache"])
        self.assertEqual(found[-1]["reachability"], "arp_cache")
        self.assertTrue(all(r["online"] is True for r in found))

    async def test_refresh_timeout_preserves_completed_confirmations(self):
        rows = scanner.parse_windows_arp("10.0.0.1 aa-bb-cc-dd-ee-ff\n10.0.0.2 aa-bb-cc-dd-ee-00")
        cancelled = asyncio.Event()

        async def slow(ip, timeout):
            if ip == "10.0.0.2":
                try:
                    await asyncio.Event().wait()
                finally:
                    cancelled.set()
            return {"online": True}

        with patch.object(scanner, "_refresh"), patch.object(scanner, "read_neighbors", return_value=rows), \
                patch.object(scanner.socket, "gethostbyaddr", side_effect=OSError), \
                patch.object(probe, "probe_host", side_effect=slow):
            result = await asyncio.wait_for(scanner.scan_lan("windows", ["10.0.0.3"], [], True), 2)
        self.assertTrue(cancelled.is_set())
        self.assertEqual([r["reachability"] for r in result["devices"]], ["confirmed", "arp_cache"])


class CronTests(unittest.TestCase):
    def test_steps_lists_ranges_and_strict_future(self):
        self.assertEqual(validate_cron("  */15  8-18/2 * * 1-5  "), "*/15 8-18/2 * * 1-5")
        start = datetime(2026, 1, 2, 8, 45, 59, tzinfo=UTC)
        self.assertEqual(next_run_after("*/15 8-18/2 * * 1-5", start),
                         datetime(2026, 1, 2, 10, tzinfo=UTC))
        self.assertEqual(next_run_after("5,10-40/10 8,11 * * 1-5", start),
                         datetime(2026, 1, 2, 11, 5, tzinfo=UTC))
        friday = datetime(2026, 1, 2, 8, 30)
        self.assertEqual(next_run_after(SCHEDULE["cron"], friday), datetime(2026, 1, 5, 8, 30))

    def test_sunday_and_month_boundary(self):
        saturday = datetime(2026, 1, 31, 23, 59)
        for sun in ("0", "7", "6-7", "0,7"):
            self.assertEqual(next_run_after(f"0 0 * * {sun}", saturday), datetime(2026, 2, 1))
        self.assertEqual(next_run_after("0 0 * * 1", saturday), datetime(2026, 2, 2))
        self.assertEqual(next_run_after("0 0 31 * *", saturday), datetime(2026, 3, 31))

    def test_leap_day_and_search_limit(self):
        expr = "0 0 29 2 *"
        self.assertEqual(next_run_after(expr, datetime(2027, 2, 28)), datetime(2028, 2, 29))
        with self.assertRaises(NoRunInWindow):
            next_run_after(expr, datetime(2026, 1, 1))

    def test_invalid_cron(self):
        for expr in INVALID:
            with self.subTest(expr=expr), self.assertRaises(ValueError):
                validate_cron(expr)


class StorageAndSchedulerTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(TemporaryDirectory()))
        self.enterContext(patch("server.scheduler.get_lan_interfaces", return_value=[]))
        self.send = self.enterContext(patch("server.wol.send_wol", return_value={"packets_sent": 3}))

    def test_legacy_migration_preserves_data_and_is_idempotent(self):
        with closing(sqlite3.connect(self.root / "quickwake.db")) as db:
            db.executescript("""
                CREATE TABLE devices (
                    id TEXT PRIMARY KEY, name TEXT NOT NULL, mac TEXT NOT NULL, ip TEXT NOT NULL,
                    port INTEGER NOT NULL, note TEXT NOT NULL, favorite INTEGER NOT NULL,
                    created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_woken_at TEXT
                );
                INSERT INTO devices VALUES ('old','PC','AA:BB:CC:DD:EE:FF','',7,'saved',1,'a','b',NULL);
            """)
        store = Store(self.root)
        old, = store.devices()
        self.assertIsNone(old["probe_port"])
        self.assertEqual((old["note"], old["port"], old["favorite"]), ("saved", 7, True))
        store.update_device("old", DeviceUpdate(probe_port=9000))
        store.create_device(DeviceCreate(**DEVICE, probe_port=123))
        self.assertEqual([row["probe_port"] for row in Store(self.root).devices()], [9000, 123])

    def test_ticks_deduplicate_across_workers_and_restarts(self):
        store = Store(self.root)
        first = store.create_schedule(ScheduleCreate(**SCHEDULE))
        store.create_schedule(ScheduleCreate(**SCHEDULE))
        store.create_schedule(ScheduleCreate(**SCHEDULE, enabled=False))
        schedulers = [WakeScheduler(store), WakeScheduler(Store(self.root))]
        when = datetime(2026, 1, 5, 8, 30)
        schedulers[0].tick_once(when - timedelta(minutes=1))
        self.send.assert_not_called()
        with ThreadPoolExecutor(max_workers=2) as pool:
            list(pool.map(lambda s: s.tick_once(when), schedulers))
        WakeScheduler(Store(self.root)).tick_once(when + timedelta(seconds=45))
        self.assertEqual(self.send.call_count, 2)
        saved = store.get_schedule(first["id"])
        self.assertEqual(datetime.fromisoformat(saved["last_run_at"]), when)
        self.assertEqual(saved["last_status"], "ok")
        self.assertTrue(saved["last_message"])
        schedulers[0].tick_once(when + timedelta(days=1))
        self.assertEqual(self.send.call_count, 4)
        self.assertEqual(len(store.history(10)), 4)

    def test_failure_is_recorded_once_without_blocking_other_schedules(self):
        store = Store(self.root)
        for _ in range(2):
            store.create_schedule(ScheduleCreate(**SCHEDULE))
        scheduler = WakeScheduler(store)
        self.send.side_effect = [PermissionError("sensitive"), {"packets_sent": 1}]
        for second in (0, 15):
            scheduler.tick_once(datetime(2026, 1, 5, 8, 30, second))
        self.assertEqual(self.send.call_count, 2)
        self.assertEqual([s["last_status"] for s in store.schedules()], ["error", "ok"])
        self.assertEqual([s["success"] for s in store.history(5)], [True, False])
        self.assertNotIn("sensitive", store.schedules()[0]["last_message"])

    def test_manual_run_and_tick_share_a_minute_bucket(self):
        store = Store(self.root)
        row = store.create_schedule(ScheduleCreate(**DEVICE, cron="* * * * *"))
        scheduler = WakeScheduler(store)
        ran = scheduler.run_schedule_now(row["id"])
        when = datetime.fromisoformat(ran["schedule"]["last_run_at"])
        scheduler.tick_once(when.replace(second=59))
        self.send.assert_called_once()
        scheduler.tick_once(when + timedelta(minutes=1))
        scheduler.tick_once(when)  # a repeated local minute after a clock adjustment
        self.assertEqual(self.send.call_count, 2)
        self.assertEqual(len(store.history(10)), 2)

    def test_lifespan_owns_worker(self):
        app = create_app(Config(data_dir=self.root))
        with TestClient(app):
            worker = app.state.scheduler._thread
            self.assertTrue(worker.is_alive())
        self.assertFalse(worker.is_alive())


class V120ApiTests(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(TemporaryDirectory()))
        self.app = create_app(Config(data_dir=root, api_key="test-key"))
        self.enterContext(patch("server.scheduler.get_lan_interfaces", return_value=[]))
        self.send = self.enterContext(patch("server.wol.send_wol", return_value={"packets_sent": 6}))
        self.client = self.enterContext(TestClient(self.app))
        self.client.headers["X-API-Key"] = "test-key"

    def test_device_probe_port_crud(self):
        url = "/api/devices"
        for port in (0, 65536, True, "123"):
            reply = self.client.post(url, json={**DEVICE, "probe_port": port})
            self.assertEqual(reply.status_code, 422)
        created = self.client.post(url, json={**DEVICE, "probe_port": 65535}).json()["device"]
        self.assertEqual(created["probe_port"], 65535)
        target = f"{url}/{created['id']}"
        for field in ("name", "port", "mac", "ip", "favorite", "note"):
            self.assertEqual(self.client.put(target, json={field: None}).status_code, 422)
        self.assertEqual(self.client.put(target, json={"probe_port": -1}).status_code, 422)
        for port in (1, None):
            updated = self.client.put(target, json={"probe_port": port}).json()["device"]
            self.assertEqual(updated["probe_port"], port)
            self.client.put(target, json={"favorite": True})
            self.assertEqual(self.client.get(url).json()["devices"][0]["probe_port"], port)

    def test_all_schedule_routes_require_auth(self):
        del self.client.headers["X-API-Key"]
        for method, suffix in (("GET", ""), ("POST", ""), ("PUT", "/x"), ("DELETE", "/x"),
                               ("POST", "/x/run")):
            with self.subTest(method=method, suffix=suffix):
                result = self.client.request(method, "/api/schedules" + suffix)
                self.assertEqual(result.status_code, 401)

    def test_schedule_crud_and_manual_run(self):
        url = "/api/schedules"
        device = self.client.post("/api/devices", json=DEVICE).json()["device"]
        body = {**SCHEDULE, "device_id": device["id"], "mac": "aabb.ccdd.eeff"}
        created = self.client.post(url, json=body)
        self.assertEqual(created.status_code, 201)
        row = created.json()["schedule"]
        UUID(row["id"])
        self.assertEqual(row["mac"], DEVICE["mac"])
        self.assertTrue(row["enabled"])
        self.assertEqual(row["port"], 9)
        self.assertIsNotNone(datetime.fromisoformat(row["next_run_at"]).tzinfo)
        for field in ("last_run_at", "last_status", "last_message"):
            self.assertIsNone(row[field])
        self.assertEqual(self.client.get(url).json(), {"schedules": [row]})
        target = f"{url}/{row['id']}"
        changed = self.client.put(target, json={"enabled": False, "cron": "*/5 * * * *", "port": 7})
        self.assertEqual(changed.status_code, 200)
        disabled = changed.json()["schedule"]
        self.assertIsNone(disabled["next_run_at"])
        self.assertEqual(disabled["cron"], "*/5 * * * *")
        result = self.client.post(target + "/run")
        self.assertEqual(result.status_code, 200)
        data = result.json()
        self.assertTrue(data["ok"])
        self.assertEqual(data["packets_sent"], 6)
        self.send.assert_called_once_with(DEVICE["mac"], DEVICE["ip"], 7, 3, interfaces=[])
        saved = data["schedule"]
        self.assertEqual(saved["last_status"], "ok")
        self.assertTrue(saved["last_message"])
        datetime.fromisoformat(saved["last_run_at"])
        self.assertEqual(self.client.get(url).json(), {"schedules": [saved]})
        history, = self.client.get("/api/history").json()["history"]
        self.assertTrue(history["success"])
        self.assertEqual(history["device_id"], device["id"])
        self.assertEqual(history["message"], saved["last_message"])
        self.assertEqual(self.client.delete(target).json(), {"deleted": True, "id": row["id"]})
        self.assertEqual(self.client.get(url).json(), {"schedules": []})
        for reply in (self.client.delete(target), self.client.put(target, json={"enabled": True}),
                      self.client.post(target + "/run")):
            self.assertEqual(reply.status_code, 404)
            self.assertEqual(reply.json()["error"]["code"], "NOT_FOUND")

    def test_manual_failure_records_error(self):
        self.send.side_effect = PermissionError("private details")
        row = self.client.post("/api/schedules", json={**SCHEDULE, "enabled": False}).json()["schedule"]
        failed = self.client.post(f"/api/schedules/{row['id']}/run")
        self.assertEqual(failed.status_code, 500)
        self.assertNotIn("private details", failed.text)
        self.assertEqual(self.client.get("/api/schedules").json()["schedules"][0]["last_status"], "error")
        self.assertFalse(self.client.get("/api/history").json()["history"][0]["success"])

    def test_invalid_schedules_return_422(self):
        url = "/api/schedules"
        for expr in INVALID:
            with self.subTest(expr=expr):
                reply = self.client.post(url, json={**SCHEDULE, "cron": expr})
                self.assertEqual(reply.status_code, 422)
        self.assertEqual(self.client.get(url).json()["schedules"], [])
        row = self.client.post(url, json={**SCHEDULE, "cron": "0 0 29 2 *"}).json()["schedule"]
        self.assertEqual(datetime.fromisoformat(row["next_run_at"]).day, 29)
        target = f"{url}/{row['id']}"
        for invalid in ({"cron": None}, {"cron": "invalid"}, {"port": 0}, {"enabled": None},
                        {"ip": "bad"}, {"name": "  "}, {"mac": "bad"}):
            self.assertEqual(self.client.put(target, json=invalid).status_code, 422)
