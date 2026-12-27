"""Wake-on-LAN packet construction and UDP delivery."""

import socket
from collections.abc import Iterable

from .config import get_lan_ips
from .models import normalize_mac, validate_ipv4

BROADCAST = "255.255.255.255"


def build_magic_packet(mac: str) -> bytes:
    address = bytes.fromhex(normalize_mac(mac).replace(":", ""))
    return b"\xff" * 6 + address * 16


def broadcast_for(ip: str) -> str:
    return validate_ipv4(ip).rsplit(".", 1)[0] + ".255"


def resolve_targets(ip: str | None = None, lan_ips: Iterable[str] | None = None) -> list[str]:
    if ip and ip.strip():
        address = validate_ipv4(ip)
        targets = [address, broadcast_for(address), BROADCAST]
    else:
        local = get_lan_ips() if lan_ips is None else lan_ips
        targets = [BROADCAST, *(broadcast_for(addr) for addr in local)]
    return list(dict.fromkeys(targets))


def send_wol(mac: str, ip: str | None = None, port: int = 9, repeat: int = 3,
             lan_ips: Iterable[str] | None = None) -> dict:
    if not 1 <= port <= 65535 or not 1 <= repeat <= 10:
        raise ValueError("Invalid port or repeat count")
    packet = build_magic_packet(mac)
    targets = resolve_targets(ip, lan_ips)
    sent = 0
    targets_sent = []
    last_error = None
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.settimeout(1)
        for address in targets:
            before = sent
            for _ in range(repeat):
                try:
                    sock.sendto(packet, (address, port))
                except OSError as exc:
                    last_error = exc
                    break
                sent += 1
            if sent > before:
                targets_sent.append(f"{address}:{port}")
    if not sent:
        raise OSError("No Wake-on-LAN packets sent") from last_error
    return {"targets_sent": targets_sent, "packets_sent": sent}
