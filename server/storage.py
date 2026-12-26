"""SQLite persistence. Connections belong to a single transaction and thread."""

import sqlite3
from contextlib import contextmanager
from pathlib import Path
from uuid import uuid4

from .models import APIError, DeviceCreate, DeviceUpdate, Settings, WakeRequest, now_iso


_SCHEMA = """
CREATE TABLE IF NOT EXISTS devices (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, mac TEXT NOT NULL, ip TEXT NOT NULL,
    port INTEGER NOT NULL, note TEXT NOT NULL, favorite INTEGER NOT NULL,
    created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_woken_at TEXT
);
CREATE INDEX IF NOT EXISTS device_mac ON devices(mac);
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


class Store:
    def __init__(self, data_dir: Path):
        directory = Path(data_dir)
        directory.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.path = directory / "quickwake.db"
        # The authenticated info endpoint needs a retrievable API key.
        self.path.touch(mode=0o600, exist_ok=True)
        with self._connection() as db:
            db.executescript(_SCHEMA)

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
            db.execute(
                "UPDATE settings SET default_broadcast=?, default_port=?, default_repeat=? "
                "WHERE id=1", (settings.default_broadcast, settings.default_port,
                               settings.default_repeat),
            )

    def devices(self) -> list[dict]:
        with self._connection() as db:
            return [_device(row) for row in db.execute(
                "SELECT * FROM devices ORDER BY favorite DESC, rowid DESC"
            )]

    def create_device(self, device: DeviceCreate) -> dict:
        now = now_iso()
        data = dict(device.model_dump(), id=str(uuid4()), created_at=now,
                    updated_at=now, last_woken_at=None)
        with self._connection(write=True) as db:
            db.execute(
                "INSERT INTO devices VALUES (:id,:name,:mac,:ip,:port,:note,:favorite,"
                ":created_at,:updated_at,:last_woken_at)", data,
            )
        return data

    def update_device(self, device_id: str, changes: DeviceUpdate) -> dict:
        with self._connection(write=True) as db:
            data = _device(db.execute("SELECT * FROM devices WHERE id=?", (device_id,)).fetchone())
            data.update(changes.model_dump(exclude_unset=True), updated_at=now_iso())
            db.execute(
                "UPDATE devices SET name=:name, mac=:mac, ip=:ip, port=:port, note=:note, "
                "favorite=:favorite, updated_at=:updated_at WHERE id=:id", data,
            )
        return data

    def delete_device(self, device_id: str):
        with self._connection(write=True) as db:
            if not db.execute("DELETE FROM devices WHERE id=?", (device_id,)).rowcount:
                raise APIError(404, "NOT_FOUND", "Device not found")

    def record_wake(self, request: WakeRequest, success: bool, message: str) -> dict:
        with self._connection(write=True) as db:
            match = db.execute(
                "SELECT id, name FROM devices WHERE id=? OR mac=? "
                "ORDER BY (id=?) DESC, rowid DESC LIMIT 1",
                (request.device_id, request.mac, request.device_id),
            ).fetchone()
            entry = {
                "id": str(uuid4()),
                "device_id": match["id"] if match else request.device_id,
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
