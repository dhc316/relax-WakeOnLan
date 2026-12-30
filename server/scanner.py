"""LAN device discovery from the host's IPv4 neighbor cache."""

import asyncio
import re
import socket
import subprocess
from ipaddress import IPv4Address, IPv4Network
from itertools import islice
from pathlib import Path

from . import probe
from .models import normalize_mac, now_iso

_PRIVATE = tuple(map(IPv4Network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))


def _neighbor(ip: str, mac: str, interface: str) -> dict | None:
    try:
        address = IPv4Address(ip)
        mac = normalize_mac(mac)
    except ValueError:
        return None
    if (address.is_loopback or address.is_multicast or address.is_unspecified
            or address.is_reserved or mac == "00:00:00:00:00:00" or int(mac[:2], 16) & 1):
        return None
    return {"ip": str(address), "mac": mac, "interface": interface, "arp_state": "arp_cache"}


def parse_windows_arp(text: str) -> list[dict]:
    interface = ""
    rows = []
    for line in text.splitlines():
        # Match the interface address, not the localized header text.
        header = re.search(r"(\d+(?:\.\d+){3})\s+---", line)
        if header:
            interface = header[1]
            continue
        fields = line.split()
        if len(fields) >= 2 and (row := _neighbor(fields[0], fields[1], interface)):
            rows.append(row)
    return rows


def parse_proc_arp(text: str) -> list[dict]:
    rows = []
    for line in text.splitlines():
        fields = line.split()
        if len(fields) < 6:
            continue
        try:
            complete = int(fields[2], 0) & 0x02  # ATF_COM
        except ValueError:
            continue
        if complete and (row := _neighbor(fields[0], fields[3], fields[5])):
            rows.append(row)
    return rows


def parse_ip_neigh(text: str) -> list[dict]:
    rows = []
    for line in text.splitlines():
        fields = line.split()
        if "FAILED" in fields or "INCOMPLETE" in fields:
            continue
        try:
            mac = fields[fields.index("lladdr") + 1]
            interface = fields[fields.index("dev") + 1]
        except (ValueError, IndexError):
            continue
        if row := _neighbor(fields[0], mac, interface):
            row["arp_state"] = "reachable" if "REACHABLE" in fields else "stale"
            rows.append(row)
    return rows


def _command(*args: str) -> str:
    result = subprocess.run(args, capture_output=True, timeout=1.5, check=True,
                            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    return result.stdout.decode("ascii", errors="replace")


def read_neighbors(platform: str) -> list[dict]:
    if platform == "windows":
        return parse_windows_arp(_command("arp", "-a"))
    try:
        text = Path("/proc/net/arp").read_text(encoding="ascii", errors="replace")
        rows = parse_proc_arp(text)
    except OSError:
        return parse_ip_neigh(_command("ip", "-4", "neigh", "show"))
    if rows:
        return rows
    try:
        return parse_ip_neigh(_command("ip", "-4", "neigh", "show"))
    except (OSError, subprocess.SubprocessError):
        return rows  # A readable, empty /proc/net/arp is valid on minimal Docker images.


async def _refresh(local_ip: str):
    """Trigger ARP resolution only on the primary private LAN, without awaiting replies."""
    local = IPv4Address(local_ip)
    if not any(local in network for network in _PRIVATE):
        raise OSError("Not a private LAN")
    subnet = IPv4Network(f"{local}/24", strict=False)
    loop = asyncio.get_running_loop()
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.setblocking(False)
        sock.bind((local_ip, 0))
        for index, host in enumerate(subnet.hosts()):
            if host != local:
                await loop.sock_sendto(sock, b"", (str(host), 9))
            if index % 16 == 15:
                await asyncio.sleep(0.02)
        await asyncio.sleep(0.25)


async def _confirm_neighbors(rows: list[dict]):
    async def check(row: dict):
        result = await probe.probe_host(row["ip"], timeout=0.35)
        if result["online"]:
            row["reachability"] = "confirmed"

    candidates = (row for row in rows if row["arp_state"] != "reachable")
    checks = (check(row) for row in islice(candidates, 64))
    try:
        await asyncio.wait_for(asyncio.gather(*checks, return_exceptions=True), timeout=1.0)
    except TimeoutError:
        pass  # Completed confirmations survive cancellation of the remaining probes.


async def _resolve_hostnames(rows: list[dict]):
    async def resolve(row: dict):
        hostname, _, _ = await asyncio.to_thread(socket.gethostbyaddr, row["ip"])
        row["hostname"] = hostname

    lookups = (resolve(row) for row in rows[:32])
    try:
        await asyncio.wait_for(asyncio.gather(*lookups, return_exceptions=True), timeout=0.6)
    except TimeoutError:
        pass  # Keep resolved names; cancelled lookups cannot modify the returned rows.


async def scan_lan(platform: str, lan_ips: list[str], devices: list[dict],
                   refresh: bool = False) -> dict:
    warnings = []
    if refresh:
        try:
            if not lan_ips:
                raise OSError("No local IPv4 address")
            await asyncio.wait_for(_refresh(lan_ips[0]), timeout=2.5)
        except (OSError, ValueError, NotImplementedError):
            warnings.append("LAN refresh unavailable; showing cached neighbors.")
    try:
        neighbors = await asyncio.to_thread(read_neighbors, platform)
    except (OSError, subprocess.SubprocessError):
        neighbors = []
        warnings.append("Cannot read the system ARP cache.")
    saved = {normalize_mac(device["mac"]): device["id"] for device in devices}
    scanned_at = now_iso()
    unique = {}
    for row in neighbors:
        mac = row["mac"]
        state = row.get("arp_state", "arp_cache")
        if (row["ip"], mac) in unique and state != "reachable":
            continue
        unique[row["ip"], mac] = {
            **row, "hostname": "", "online": True, "source": "arp",
            "arp_state": state,
            "reachability": "confirmed" if state == "reachable" else "arp_cache",
            "last_seen": scanned_at, "saved_device_id": saved.get(mac),
        }
    rows = list(unique.values())
    if refresh and rows:
        await asyncio.gather(_confirm_neighbors(rows), _resolve_hostnames(rows))
    return {"devices": rows, "scanned_at": scanned_at,
            "warning": " ".join(warnings) or None}
