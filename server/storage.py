"""SQLite persistence. Connections belong to a single transaction and thread."""

import sqlite3
from contextlib import contextmanager
from pathlib import Path
from uuid import uuid4

from .models import (APIError, BackupImport, DeviceCreate, DeviceUpdate, ScheduleCreate,
                     ScheduleUpdate, Settings, WakeRequest, now_iso)


_SCHEMA = """
CREATE TABLE IF NOT EXISTS devices (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, mac TEXT NOT NULL, ip TEXT NOT NULL,
    port INTEGER NOT NULL, note TEXT NOT NULL, favorite INTEGER NOT NULL,
    created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_woken_at TEXT, probe_port INTEGER
);
CREATE INDEX IF NOT EXISTS device_mac ON devices(mac);
CREATE TABLE IF NOT EXISTS schedules (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, device_id TEXT, mac TEXT NOT NULL,
    ip TEXT NOT NULL, port INTEGER NOT NULL, cron TEXT NOT NULL, enabled INTEGER NOT NULL,
    last_run_at TEXT, last_status TEXT, last_message TEXT,
    created_at TEXT NOT NULL, updated_at TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS wake_history (
    id TEXT PRIMARY KEY, device_id TEXT, device_name TEXT NOT NULL,
    mac TEXT NOT NULL, ip TEXT NOT NULL, port INTEGER NOT NULL, mode TEXT NOT NULL,
    success INTEGER NOT NULL, message TEXT NOT NULL, timestamp TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS settings (
    id INTEGER PRIMARY KEY CHECK(id = 1), default_broadcast TEXT NOT NULL,
    default_port INTEGER NOT NULL, default_repeat INTEGER NOT NULL
);
INSERT OR IGNORE INTO settings VALUES (1, '255.255.255.255', 9, 3);
CREATE TABLE IF NOT EXISTS auth_state (
    id INTEGER PRIMARY KEY CHECK(id = 1), password_hash TEXT,
    api_key TEXT NOT NULL, api_key_hash TEXT NOT NULL, hmac_secret TEXT NOT NULL
);
"""


def _device(row: sqlite3.Row | None) -> dict:
    if row is None:
        raise APIError(404, "NOT_FOUND", "Device not found")
    return {**row, "favorite": bool(row["favorite"])}


def _schedule(row: sqlite3.Row | None) -> dict:
    if row is None:
        raise APIError(404, "NOT_FOUND", "Schedule not found")
    return {**row, "enabled": bool(row["enabled"])}


class Store:
    def __init__(self, data_dir: Path):
        directory = Path(data_dir)
        directory.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.path = directory / "quickwake.db"
        # The authenticated info endpoint needs a retrievable API key.
        self.path.touch(mode=0o600, exist_ok=True)
        with self._connection() as db:
            db.executescript(_SCHEMA)
            db.execute("BEGIN IMMEDIATE")
            if not any(col["name"] == "probe_port" for col in db.execute("PRAGMA table_info(devices)")):
                db.execute("ALTER TABLE devices ADD COLUMN probe_port INTEGER")

    @contextmanager
    def _connection(self, *, write=False):
        db = sqlite3.connect(self.path, timeout=10)
        db.row_factory = sqlite3.Row
        try:
            with db:
                if write:
                    db.execute("BEGIN IMMEDIATE")
                yield db
        finally:
            db.close()

    def auth_state(self) -> dict | None:
        with self._connection() as db:
            row = db.execute("SELECT * FROM auth_state WHERE id=1").fetchone()
            return dict(row) if row else None

    def initialize_auth(self, password_hash: str | None, key: str, key_hash: str,
                        secret: str) -> bool:
        with self._connection(write=True) as db:
            return db.execute(
                "INSERT OR IGNORE INTO auth_state VALUES (1, ?, ?, ?, ?)",
                (password_hash, key, key_hash, secret),
            ).rowcount == 1

    def rotate_key(self, key: str, key_hash: str):
        with self._connection(write=True) as db:
            db.execute("UPDATE auth_state SET api_key=?, api_key_hash=? WHERE id=1",
                       (key, key_hash))

    def change_password(self, previous: str | None, password_hash: str, secret: str) -> bool:
        with self._connection(write=True) as db:
            return db.execute(
                "UPDATE auth_state SET password_hash=?, hmac_secret=? "
                "WHERE id=1 AND password_hash IS ?", (password_hash, secret, previous),
            ).rowcount == 1

    def settings(self) -> dict:
        with self._connection() as db:
            return dict(db.execute(
                "SELECT default_broadcast, default_port, default_repeat FROM settings WHERE id=1"
            ).fetchone())

    def set_settings(self, settings: Settings):
        with self._connection(write=True) as db:
            self._set_settings(db, settings)

    @staticmethod
    def _set_settings(db, settings: Settings):
        db.execute(
            "UPDATE settings SET default_broadcast=?, default_port=?, default_repeat=? "
            "WHERE id=1", (settings.default_broadcast, settings.default_port,
                           settings.default_repeat),
        )

    def import_backup(self, backup: BackupImport):
        # Match and write under the same lock, including duplicates within this backup.
        with self._connection(write=True) as db:
            device_ids = {}
            for device in backup.devices:
                match = db.execute(
                    "SELECT * FROM devices WHERE mac=? ORDER BY rowid DESC LIMIT 1", (device.mac,),
                ).fetchone()
                saved = self._save_device(db, device.model_dump(), match)
                device_ids[device.mac] = saved["id"]

            for schedule in backup.schedules:
                match = db.execute(
                    "SELECT * FROM schedules WHERE name=? AND mac=? AND cron=? "
                    "ORDER BY rowid DESC LIMIT 1", (schedule.name, schedule.mac, schedule.cron),
                ).fetchone()
                data = schedule.model_dump()
                if schedule.device_id is not None and schedule.mac in device_ids:
                    data["device_id"] = device_ids[schedule.mac]
                self._save_schedule(db, data, match)

            if backup.settings is not None:
                self._set_settings(db, backup.settings)

    def devices(self) -> list[dict]:
        with self._connection() as db:
            return [_device(row) for row in db.execute(
                "SELECT * FROM devices ORDER BY favorite DESC, rowid DESC"
            )]

    def create_device(self, device: DeviceCreate) -> dict:
        with self._connection(write=True) as db:
            return self._save_device(db, device.model_dump())

    def update_device(self, device_id: str, changes: DeviceUpdate) -> dict:
        with self._connection(write=True) as db:
            current = _device(db.execute("SELECT * FROM devices WHERE id=?", (device_id,)).fetchone())
            return self._save_device(db, changes.model_dump(exclude_unset=True), current)

    @staticmethod
    def _save_device(db, fields: dict, current=None) -> dict:
        now = now_iso()
        if current is None:
            data = dict(fields, id=str(uuid4()), created_at=now, updated_at=now, last_woken_at=None)
            db.execute(
                "INSERT INTO devices (id,name,mac,ip,port,note,favorite,created_at,updated_at,"
                "last_woken_at,probe_port) VALUES (:id,:name,:mac,:ip,:port,:note,:favorite,"
                ":created_at,:updated_at,:last_woken_at,:probe_port)", data,
            )
        else:
            data = {**current, **fields, "updated_at": now}
            db.execute(
                "UPDATE devices SET name=:name, mac=:mac, ip=:ip, port=:port, note=:note, "
                "probe_port=:probe_port, favorite=:favorite, updated_at=:updated_at WHERE id=:id", data,
            )
        return data

    def delete_device(self, device_id: str):
        with self._connection(write=True) as db:
            if not db.execute("DELETE FROM devices WHERE id=?", (device_id,)).rowcount:
                raise APIError(404, "NOT_FOUND", "Device not found")

    def schedules(self) -> list[dict]:
        with self._connection() as db:
            return [_schedule(row) for row in db.execute("SELECT * FROM schedules ORDER BY rowid DESC")]

    def get_schedule(self, schedule_id: str) -> dict:
        with self._connection() as db:
            return _schedule(db.execute("SELECT * FROM schedules WHERE id=?", (schedule_id,)).fetchone())

    def create_schedule(self, schedule: ScheduleCreate) -> dict:
        with self._connection(write=True) as db:
            return self._save_schedule(db, schedule.model_dump())

    def update_schedule(self, schedule_id: str, changes: ScheduleUpdate) -> dict:
        with self._connection(write=True) as db:
            current = _schedule(db.execute("SELECT * FROM schedules WHERE id=?", (schedule_id,)).fetchone())
            return self._save_schedule(db, changes.model_dump(exclude_unset=True), current)

    @staticmethod
    def _save_schedule(db, fields: dict, current=None) -> dict:
        now = now_iso()
        if current is None:
            data = dict(fields, id=str(uuid4()), created_at=now, updated_at=now,
                        last_run_at=None, last_status=None, last_message=None)
            db.execute(
                "INSERT INTO schedules (id,name,device_id,mac,ip,port,cron,enabled,created_at,updated_at) "
                "VALUES (:id,:name,:device_id,:mac,:ip,:port,:cron,:enabled,:created_at,:updated_at)", data,
            )
        else:
            data = {**current, **fields, "updated_at": now}
            db.execute(
                "UPDATE schedules SET name=:name, device_id=:device_id, mac=:mac, ip=:ip, "
                "port=:port, cron=:cron, enabled=:enabled, updated_at=:updated_at WHERE id=:id", data,
            )
        return data

    def delete_schedule(self, schedule_id: str):
        with self._connection(write=True) as db:
            if not db.execute("DELETE FROM schedules WHERE id=?", (schedule_id,)).rowcount:
                raise APIError(404, "NOT_FOUND", "Schedule not found")

    def begin_manual_run(self, schedule_id: str, run_at: str):
        # Block a concurrent tick before sending, but never reject a repeat manual run.
        with self._connection(write=True) as db:
            if not db.execute(
                "UPDATE schedules SET last_run_at=?, last_status=NULL, last_message=NULL WHERE id=?",
                (run_at, schedule_id),
            ).rowcount:
                raise APIError(404, "NOT_FOUND", "Schedule not found")

    def claim_schedule_run(self, schedule: dict, run_at: str) -> bool:
        # Reserve the local ISO minute atomically across ticks and workers.
        # Only advance the clock, even when a DST change repeats an entire local hour.
        with self._connection(write=True) as db:
            return db.execute(
                "UPDATE schedules SET last_run_at=?, last_status=NULL, last_message=NULL "
                "WHERE id=? AND updated_at=? AND coalesce(substr(last_run_at,1,16), '') < ?",
                (run_at, schedule["id"], schedule["updated_at"], run_at[:16]),
            ).rowcount == 1

    def mark_schedule_run(self, schedule_id: str, run_at: str, status: str, message: str):
        with self._connection(write=True) as db:
            db.execute(
                "UPDATE schedules SET last_status=?, last_message=?, updated_at=? "
                "WHERE id=? AND last_run_at=?", (status, message, now_iso(), schedule_id, run_at),
            )

    def record_wake(self, request: WakeRequest, success: bool, message: str) -> dict:
        with self._connection(write=True) as db:
            match = db.execute(
                "SELECT id, name FROM devices WHERE mac=? "
                "ORDER BY (id=?) DESC, rowid DESC LIMIT 1",
                (request.mac, request.device_id),
            ).fetchone()
            entry = {
                "id": str(uuid4()),
                "device_id": match["id"] if match else None,
                "device_name": request.device_name or (match["name"] if match else ""),
                "mac": request.mac, "ip": request.ip or "", "port": request.port,
                "mode": "server", "success": success, "message": message, "timestamp": now_iso(),
            }
            db.execute(
                "INSERT INTO wake_history VALUES (:id,:device_id,:device_name,:mac,:ip,"
                ":port,:mode,:success,:message,:timestamp)", entry,
            )
            if success and match:
                db.execute("UPDATE devices SET last_woken_at=? WHERE id=?",
                           (entry["timestamp"], match["id"]))
        return entry

    def history(self, limit: int) -> list[dict]:
        with self._connection() as db:
            return [{**row, "success": bool(row["success"])} for row in db.execute(
                "SELECT * FROM wake_history ORDER BY rowid DESC LIMIT ?", (limit,)
            )]

    def clear_history(self):
        with self._connection(write=True) as db:
            db.execute("DELETE FROM wake_history")
