"""Wake-on-LAN packet construction and multi-NIC UDP delivery."""

import socket
from collections.abc import Iterable
from ipaddress import IPv4Address, IPv4Network

from .config import LanInterface, get_lan_interfaces, get_lan_ips
from .models import normalize_mac, validate_ipv4

BROADCAST = "255.255.255.255"


def build_magic_packet(mac: str) -> bytes:
    address = bytes.fromhex(normalize_mac(mac).replace(":", ""))
    return b"\xff" * 6 + address * 16


def broadcast_for(ip: str, interfaces: Iterable[LanInterface] | None = None) -> str:
    address = validate_ipv4(ip)
    target = IPv4Address(address)
    if interfaces is not None:
        for iface in interfaces:
            try:
                net = IPv4Network(f"{iface.ip}/{iface.netmask}", strict=False)
                if target in net:
                    return iface.broadcast
            except ValueError:
                continue
    return address.rsplit(".", 1)[0] + ".255"


def resolve_targets(ip: str | None = None, lan_ips: Iterable[str] | None = None,
                    interfaces: Iterable[LanInterface] | None = None) -> list[str]:
    iface_list = list(interfaces) if interfaces is not None else None
    if ip and ip.strip():
        address = validate_ipv4(ip)
        targets = [address, broadcast_for(address, iface_list), BROADCAST]
    elif iface_list is not None:
        targets = [BROADCAST, *(iface.broadcast for iface in iface_list)]
    else:
        local = get_lan_ips() if lan_ips is None else lan_ips
        targets = [BROADCAST, *(broadcast_for(addr) for addr in local)]
    return list(dict.fromkeys(targets))


def _matching_bind_ips(target_ip: str | None, interfaces: list[LanInterface]) -> list[str]:
    if not interfaces:
        return []
    if target_ip and target_ip.strip():
        clean = validate_ipv4(target_ip)
        if clean != BROADCAST:
            addr = IPv4Address(clean)
            return [
                iface.ip for iface in interfaces
                if addr in IPv4Network(f"{iface.ip}/{iface.netmask}", strict=False)
            ]
    return [iface.ip for iface in interfaces]


def send_wol(mac: str, ip: str | None = None, port: int = 9, repeat: int = 3,
             lan_ips: Iterable[str] | None = None,
             interfaces: Iterable[LanInterface] | None = None) -> dict:
    if not 1 <= port <= 65535 or not 1 <= repeat <= 10:
        raise ValueError("Invalid port or repeat count")
    packet = build_magic_packet(mac)
    if interfaces is not None:
        iface_list = list(interfaces)
    elif (not ip or not ip.strip()) and lan_ips is None:
        iface_list = get_lan_interfaces()
    else:
        iface_list = []
    targets = resolve_targets(ip, lan_ips, iface_list if iface_list else None)
    sent = 0
    targets_sent: list[str] = []
    last_error: OSError | None = None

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

    # Bind explicitly to each active physical LAN NIC so VPN/Clash/Docker default routes
    # cannot swallow directed or limited broadcast magic packets.
    bind_ips = _matching_bind_ips(ip, iface_list)
    for bind_ip in bind_ips:
        iface = next((i for i in iface_list if i.ip == bind_ip), None)
        if not iface:
            continue
        nic_targets = list(dict.fromkeys([iface.broadcast, BROADCAST]))
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as nic_sock:
                nic_sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
                nic_sock.settimeout(1)
                nic_sock.bind((bind_ip, 0))
                for address in nic_targets:
                    before = sent
                    for _ in range(repeat):
                        try:
                            nic_sock.sendto(packet, (address, port))
                        except OSError as exc:
                            last_error = exc
                            break
                        sent += 1
                    if sent > before:
                        label = f"{address}:{port}"
                        if label not in targets_sent:
                            targets_sent.append(label)
        except OSError as exc:
            last_error = exc

    if not sent:
        raise OSError("No Wake-on-LAN packets sent") from last_error
    return {"targets_sent": targets_sent, "packets_sent": sent}
