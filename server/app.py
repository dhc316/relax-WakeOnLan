"""QuickWake HTTP API and static WebUI host."""

import asyncio
import socket
from contextlib import asynccontextmanager
from datetime import datetime
from pathlib import Path

from fastapi import APIRouter, Depends, FastAPI, Query, Request, Response
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from starlette.concurrency import run_in_threadpool
from starlette.exceptions import HTTPException

from . import __version__, probe, scanner, wol
from .auth import Auth, key_hint
from .config import Config, get_lan_interfaces, get_lan_ips
from .models import (APIError, BackupImport, BatchWakeRequest, ChangePassword,
                     DeviceCreate, DeviceUpdate, Login, ProbeRequest, ScheduleCreate,
                     ScheduleUpdate, Settings, Setup, WakeRequest, error_envelope, now_iso)
from .scheduler import WakeScheduler, schedule_response
from .storage import Store


class WebFiles(StaticFiles):
    async def get_response(self, path, scope):
        url = scope["path"]
        if url == "/api" or url.startswith("/api/"):
            raise HTTPException(404)
        try:
            return await super().get_response(path, scope)
        except HTTPException as exc:
            if exc.status_code != 404 or Path(path).suffix:
                raise
            return await super().get_response("index.html", scope)


class QuickWakeCORS(CORSMiddleware):
    def preflight_response(self, request_headers):
        response = super().preflight_response(request_headers)
        if response.status_code == 400:
            return JSONResponse(error_envelope("UNAUTHORIZED", "CORS request denied"), 400)
        return response


def install_errors(app: FastAPI):
    @app.exception_handler(APIError)
    async def api_error(request, exc):
        return JSONResponse(error_envelope(exc.code, str(exc)), exc.status)

    @app.exception_handler(RequestValidationError)
    async def validation_error(request, exc):
        error = exc.errors()[0]
        field = error["loc"][-1] if error["loc"] else "body"
        if field == "mac":
            code, message = "INVALID_MAC", "Invalid MAC address"
        elif field in ("ip", "default_broadcast"):
            code, message = "INVALID_IP", "Invalid IPv4 address"
        else:
            # Section 2.1 has no generic validation code. Preserve the 422
            # status and field detail without adding a new wire-format value.
            code, message = "INTERNAL_ERROR", f"{field}: {error['msg']}"
        return JSONResponse(error_envelope(code, message), 422)

    @app.exception_handler(HTTPException)
    async def http_error(request, exc):
        code = "NOT_FOUND" if exc.status_code in (404, 405) else "INTERNAL_ERROR"
        return JSONResponse(error_envelope(code, str(exc.detail)), exc.status_code,
                            headers=exc.headers)

    @app.exception_handler(Exception)
    async def internal_error(request, exc):
        return JSONResponse(error_envelope("INTERNAL_ERROR", "Internal server error"), 500)


def no_store(response: Response):
    response.headers["Cache-Control"] = "no-store"


def create_app(config: Config | None = None) -> FastAPI:
    config = config or Config.from_env()
    store = Store(config.data_dir)
    auth = Auth(store, config)
    scheduler = WakeScheduler(store)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        scheduler.start()
        try:
            yield
        finally:
            await run_in_threadpool(scheduler.stop)

    app = FastAPI(title="Relax WakeOnLan", version=__version__, redirect_slashes=False,
                  dependencies=[Depends(no_store)], lifespan=lifespan,
                  docs_url=None, redoc_url=None, openapi_url=None)
    app.state.config = config
    app.state.store = store
    app.state.scheduler = scheduler
    app.add_middleware(
        QuickWakeCORS,
        allow_origins=[o.strip() for o in config.allow_origins.split(",") if o.strip()],
        allow_methods=["GET", "POST", "PUT", "DELETE"],
        allow_headers=["Authorization", "X-API-Key", "Content-Type"],
    )
    install_errors(app)

    @app.get("/api/health")
    def health():
        return {
            "status": "ok", "app": "Relax WakeOnLan", "version": __version__,
            "platform": config.platform, "auth_required": True,
            "initialized": store.auth_state() is not None,
            "setup_local_only": not config.allow_remote_setup,
            "hostname": socket.gethostname(), "lan_ips": get_lan_ips(), "port": config.port,
        }

    @app.post("/api/auth/setup")
    def setup(request: Request, body: Setup):
        return auth.setup(body.password, request)

    @app.post("/api/auth/login")
    def login(request: Request, body: Login):
        return auth.login(request, body)

    protected = APIRouter(prefix="/api", dependencies=[Depends(auth.require)])

    @protected.get("/auth/me")
    def me(auth_type: str = Depends(auth.require)):
        state = store.auth_state()
        return {"authenticated": True, "auth_type": auth_type,
                "has_password": bool(state["password_hash"]),
                "api_key_hint": key_hint(state["api_key"])}

    @protected.post("/auth/rotate-key")
    def rotate_key():
        return auth.rotate_key()

    @protected.post("/auth/password")
    def password(body: ChangePassword):
        auth.change_password(body)
        return {"ok": True}

    @protected.post("/wake")
    def wake(body: WakeRequest):
        defaults = store.settings()
        if "port" not in body.model_fields_set:
            body.port = defaults["default_port"]
        if "repeat" not in body.model_fields_set:
            body.repeat = defaults["default_repeat"]
        if "ip" not in body.model_fields_set and defaults["default_broadcast"] != wol.BROADCAST:
            body.ip = defaults["default_broadcast"]
        return send_and_record(body)

    def wake_network():
        return get_lan_ips(), get_lan_interfaces()

    def send_and_record(body: WakeRequest, network=None):
        try:
            lan_ips, interfaces = network or wake_network()
            if lan_ips and interfaces and not ({i.ip for i in interfaces} & set(lan_ips)):
                result = wol.send_wol(body.mac, body.ip, body.port, body.repeat,
                                      lan_ips=lan_ips if not body.ip else None)
            else:
                result = wol.send_wol(body.mac, body.ip, body.port, body.repeat,
                                      interfaces=interfaces)
        except (OSError, ValueError) as exc:
            message = "Failed to send Wake-on-LAN packet"
            store.record_wake(body, False, message)
            raise APIError(500, "INTERNAL_ERROR", message) from exc
        message = f"已通过服务端发送 {result['packets_sent']} 个魔术包"
        entry = store.record_wake(body, True, message)
        return {"ok": True, "mac": body.mac, **result, "history_entry": entry}

    @protected.post("/wake/batch")
    async def wake_batch(body: BatchWakeRequest):
        devices = {d["id"]: d for d in await run_in_threadpool(store.devices)}
        defaults = await run_in_threadpool(store.settings)
        results = []
        network = None
        for device_id in dict.fromkeys(body.device_ids):
            device = devices.get(device_id)
            if device is None:
                results.append({"device_id": device_id, "name": "", "mac": "", "ok": False,
                                "packets_sent": 0, "message": "Device not found"})
                continue
            if network is None:
                # Discover interfaces once rather than launching ipconfig per device.
                network = await run_in_threadpool(wake_network)
            elif body.delay_ms:
                await asyncio.sleep(body.delay_ms / 1000.0)
            request = WakeRequest(device_id=device_id, device_name=device["name"],
                                  mac=device["mac"], ip=device["ip"], port=device["port"],
                                  repeat=defaults["default_repeat"])
            item = {"device_id": device_id, "name": device["name"], "mac": device["mac"]}
            try:
                sent = await run_in_threadpool(send_and_record, request, network)
            except APIError as exc:
                results.append({**item, "ok": False, "packets_sent": 0, "message": str(exc)})
            else:
                results.append({**item, "ok": True, "packets_sent": sent["packets_sent"],
                                "message": sent["history_entry"]["message"]})
        succeeded = sum(row["ok"] for row in results)
        return {"ok": succeeded > 0, "total": len(results), "succeeded": succeeded,
                "failed": len(results) - succeeded, "results": results}

    @protected.get("/backup")
    def export_backup():
        return {"version": __version__, "exported_at": now_iso(), "devices": store.devices(),
                "schedules": [schedule_response(row) for row in store.schedules()],
                "settings": store.settings()}

    @protected.post("/backup/import")
    def import_backup(body: BackupImport):
        store.import_backup(body)
        return {"ok": True, "devices_imported": len(body.devices),
                "schedules_imported": len(body.schedules), "settings_updated": body.settings is not None}

    @protected.get("/devices")
    def devices():
        return {"devices": store.devices()}

    @protected.get("/devices/status")
    async def devices_status():
        saved = await run_in_threadpool(store.devices)
        interfaces = await run_in_threadpool(get_lan_interfaces)
        return await probe.probe_devices(saved, interfaces=interfaces)

    @protected.post("/probe")
    async def probe_target(body: ProbeRequest):
        interfaces = await run_in_threadpool(get_lan_interfaces)
        return await probe.probe_host(body.ip, ports=body.ports, timeout=body.timeout,
                                      interfaces=interfaces)

    @protected.post("/devices", status_code=201)
    def add_device(body: DeviceCreate):
        return {"device": store.create_device(body)}

    @protected.put("/devices/{device_id}")
    def edit_device(device_id: str, body: DeviceUpdate):
        return {"device": store.update_device(device_id, body)}

    @protected.delete("/devices/{device_id}")
    def delete_device(device_id: str):
        store.delete_device(device_id)
        return {"deleted": True, "id": device_id}

    @protected.get("/schedules")
    def schedules():
        return {"schedules": [schedule_response(row) for row in store.schedules()]}

    @protected.post("/schedules", status_code=201)
    def add_schedule(body: ScheduleCreate):
        return {"schedule": schedule_response(store.create_schedule(body))}

    @protected.put("/schedules/{schedule_id}")
    def edit_schedule(schedule_id: str, body: ScheduleUpdate):
        return {"schedule": schedule_response(store.update_schedule(schedule_id, body))}

    @protected.delete("/schedules/{schedule_id}")
    def delete_schedule(schedule_id: str):
        store.delete_schedule(schedule_id)
        return {"deleted": True, "id": schedule_id}

    @protected.post("/schedules/{schedule_id}/run")
    def run_schedule(schedule_id: str):
        return scheduler.run_schedule_now(schedule_id)

    async def discover(refresh: bool):
        devices = await run_in_threadpool(store.devices)
        ips = await run_in_threadpool(get_lan_ips) if refresh else []
        return await scanner.scan_lan(config.platform, ips, devices, refresh)

    @protected.get("/lan/devices")
    async def lan_devices(refresh: bool = False):
        return await discover(refresh)

    @protected.post("/lan/scan")
    async def scan():
        return await discover(True)

    @protected.get("/history")
    def history(limit: int = Query(50, ge=1, le=2**63 - 1)):
        return {"history": store.history(limit)}

    @protected.delete("/history")
    def clear_history():
        store.clear_history()
        return {"cleared": True}

    @protected.get("/server/info")
    def info():
        state = store.auth_state()
        now = datetime.now().astimezone()
        return {
            "server_time": now.isoformat(), "timezone": now.tzname() or "UTC",
            "hostname": socket.gethostname(), "platform": config.platform,
            "host": config.host, "port": config.port,
            "lan_urls": [f"http://{ip}:{config.port}" for ip in get_lan_ips()],
            "api_key": state["api_key"], "has_password": bool(state["password_hash"]),
            **store.settings(),
        }

    @protected.put("/server/settings")
    def settings(body: Settings):
        store.set_settings(body)
        return {"ok": True, **body.model_dump()}

    app.include_router(protected)
    app.mount("/", WebFiles(directory=Path(__file__).resolve().parents[1] / "web", html=True))
    return app
