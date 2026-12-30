"""Zero-privilege TCP host reachability probe (TCP connect OR TCP RST == host awake)."""

import asyncio
import time
from collections.abc import Iterable
from ipaddress import IPv4Address, IPv4Network

from .config import LanInterface
from .models import now_iso, validate_ipv4

DEFAULT_PROBE_PORTS = (445, 3389, 135, 22, 80, 443)


def is_broadcast_ipv4(ip: str, interfaces: Iterable[LanInterface] | None = None) -> bool:
    if not ip or not ip.strip():
        return True
    try:
        addr = IPv4Address(validate_ipv4(ip))
    except ValueError:
        return True
    if addr.is_multicast or addr.is_unspecified or addr.packed[3] in (0, 255):
        return True
    if interfaces is not None:
        for iface in interfaces:
            try:
                net = IPv4Network(f"{iface.ip}/{iface.netmask}", strict=False)
                if addr == net.broadcast_address or addr == net.network_address:
                    return True
            except ValueError:
                continue
    return False


async def _probe_single_port(ip: str, port: int, timeout: float) -> tuple[bool, str]:
    try:
        _, writer = await asyncio.wait_for(asyncio.open_connection(ip, port), timeout=timeout)
        writer.close()
        try:
            await asyncio.wait_for(writer.wait_closed(), timeout=0.2)
        except Exception:
            pass
        return True, "tcp_connect"
    except ConnectionRefusedError:
        # Host kernel actively replied with TCP RST -> machine is awake on LAN!
        return True, "tcp_rst"
    except (TimeoutError, OSError):
        return False, "timeout"


async def probe_host(
    ip: str,
    ports: Iterable[int] | None = None,
    timeout: float = 1.2,
    interfaces: Iterable[LanInterface] | None = None,
) -> dict:
    clean_ip = (ip or "").strip()
    if is_broadcast_ipv4(clean_ip, interfaces):
        return {
            "ip": clean_ip,
            "online": False,
            "checked": False,
            "latency_ms": None,
            "method": "broadcast_address",
        }
    clean_ip = validate_ipv4(clean_ip)
    candidate_ports = list(dict.fromkeys(ports or DEFAULT_PROBE_PORTS))[:12]
    clamped_timeout = max(0.2, min(float(timeout), 5.0))
    started = time.monotonic()

    tasks = [
        asyncio.create_task(_probe_single_port(clean_ip, int(p), clamped_timeout))
        for p in candidate_ports
    ]
    online = False
    method = "timeout"
    try:
        for done in asyncio.as_completed(tasks):
            ok, kind = await done
            if ok:
                online = True
                method = kind
                break
    finally:
        for task in tasks:
            if not task.done():
                task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)

    latency = int(round((time.monotonic() - started) * 1000)) if online else None
    return {
        "ip": clean_ip,
        "online": online,
        "checked": True,
        "latency_ms": latency,
        "method": method,
    }


async def probe_devices(
    devices: list[dict],
    timeout: float = 1.0,
    interfaces: Iterable[LanInterface] | None = None,
) -> dict:
    sem = asyncio.Semaphore(16)
    statuses: dict[str, dict] = {}

    async def check_one(dev: dict):
        async with sem:
            ports = [dev["probe_port"], *DEFAULT_PROBE_PORTS] if dev.get("probe_port") else None
            statuses[dev["id"]] = await probe_host(
                dev.get("ip", ""), ports=ports, timeout=timeout, interfaces=interfaces
            )

    tasks = [asyncio.create_task(check_one(d)) for d in devices]
    try:
        await asyncio.wait_for(asyncio.gather(*tasks, return_exceptions=True), timeout=2.5)
    except TimeoutError:
        for task in tasks:
            if not task.done():
                task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        for dev in devices:
            statuses.setdefault(dev["id"], {
                "ip": dev.get("ip", ""),
                "online": False,
                "checked": True,
                "latency_ms": None,
                "method": "timeout",
            })
    return {"statuses": statuses, "checked_at": now_iso()}
