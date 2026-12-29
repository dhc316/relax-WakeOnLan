"""Relax WakeOnLan configuration and real multi-NIC IPv4 interface discovery."""

import os
import re
import socket
import subprocess
import sys
from dataclasses import dataclass, field
from ipaddress import IPv4Address, IPv4Network
from pathlib import Path

_VIRTUAL_ADAPTER_HINTS = (
    "vethernet", "wsl", "hyper-v", "docker", "br-", "virbr", "vmnet", "vbox",
    "tailscale", "zerotier", "wireguard", "wg", "utun", "tun", "tap",
    "clash", "mihomo", "sing-box", "meta", "vpn", "loopback", "bluetooth",
)
_BENCHMARK_NET = IPv4Network("198.18.0.0/15")
_CGNAT_NET = IPv4Network("100.64.0.0/10")


@dataclass(frozen=True)
class LanInterface:
    name: str
    ip: str
    netmask: str
    broadcast: str
    is_virtual: bool = False


def detect_platform() -> str:
    if sys.platform == "win32":
        return "windows"
    if Path("/.dockerenv").exists() or Path("/run/.containerenv").exists():
        return "docker"
    return "linux"


def _is_usable_lan_ip(ip: IPv4Address) -> bool:
    if (ip.is_loopback or ip.is_link_local or ip.is_multicast
            or ip.is_reserved or ip.is_unspecified or ip.packed[0] == 0):
        return False
    if ip in _BENCHMARK_NET:
        return False
    return True


def _is_virtual_name(name: str) -> bool:
    lower = name.lower()
    return any(hint in lower for hint in _VIRTUAL_ADAPTER_HINTS)


def parse_windows_ipconfig(output: str) -> list[LanInterface]:
    """Parse English or Chinese Windows `ipconfig` output into active IPv4 interfaces."""
    interfaces: list[LanInterface] = []
    adapter_name = ""
    current_ip: str | None = None
    current_mask: str | None = None

    def flush():
        nonlocal current_ip, current_mask
        if not current_ip or not current_mask:
            current_ip = current_mask = None
            return
        try:
            addr = IPv4Address(current_ip)
            net = IPv4Network(f"{current_ip}/{current_mask}", strict=False)
        except ValueError:
            current_ip = current_mask = None
            return
        if _is_usable_lan_ip(addr):
            virtual = _is_virtual_name(adapter_name) or (addr in _CGNAT_NET)
            interfaces.append(LanInterface(
                name=adapter_name or current_ip,
                ip=str(addr),
                netmask=str(net.netmask),
                broadcast=str(net.broadcast_address),
                is_virtual=virtual,
            ))
        current_ip = current_mask = None

    ip_re = re.compile(r"(?:IPv4\s+(?:Address|地址))[^:：]*[:：]\s*([0-9]+\.[0-9]+\.[0-9]+\.[0-9]+)", re.IGNORECASE)
    mask_re = re.compile(r"(?:Subnet\s+Mask|子网掩码)[^:：]*[:：]\s*([0-9]+\.[0-9]+\.[0-9]+\.[0-9]+)", re.IGNORECASE)

    for raw_line in output.splitlines():
        line = raw_line.rstrip()
        if not line:
            continue
        if not line[0].isspace() and line.endswith((":", "：")):
            flush()
            adapter_name = line.rstrip(":：").strip()
            continue
        m_ip = ip_re.search(line)
        if m_ip:
            flush()
            current_ip = m_ip.group(1)
            continue
        m_mask = mask_re.search(line)
        if m_mask and current_ip:
            current_mask = m_mask.group(1)
            flush()
    flush()
    return _prioritize_interfaces(interfaces)


def _prioritize_interfaces(interfaces: list[LanInterface]) -> list[LanInterface]:
    dedup: dict[str, LanInterface] = {}
    for iface in interfaces:
        dedup.setdefault(iface.ip, iface)
    items = list(dedup.values())
    physical = [i for i in items if not i.is_virtual]
    chosen = physical if physical else items
    return sorted(chosen, key=lambda i: (not IPv4Address(i.ip).is_private, IPv4Address(i.ip)))


def _linux_interfaces() -> list[LanInterface]:
    import fcntl
    import struct

    interfaces: list[LanInterface] = []
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            for _, name in socket.if_nameindex():
                try:
                    req = struct.pack("256s", os.fsencode(name)[:15])
                    ip_raw = fcntl.ioctl(sock, 0x8915, req)[20:24]    # SIOCGIFADDR
                    mask_raw = fcntl.ioctl(sock, 0x891B, req)[20:24]  # SIOCGIFNETMASK
                    addr = IPv4Address(ip_raw)
                    mask = IPv4Address(mask_raw)
                    if not _is_usable_lan_ip(addr):
                        continue
                    net = IPv4Network(f"{addr}/{mask}", strict=False)
                    virtual = _is_virtual_name(name) or (addr in _CGNAT_NET)
                    interfaces.append(LanInterface(
                        name=name,
                        ip=str(addr),
                        netmask=str(net.netmask),
                        broadcast=str(net.broadcast_address),
                        is_virtual=virtual,
                    ))
                except OSError:
                    continue
    except OSError:
        return []
    return _prioritize_interfaces(interfaces)


def get_lan_interfaces() -> list[LanInterface]:
    """Discover active local IPv4 interfaces with real subnet masks and broadcasts."""
    if sys.platform == "win32":
        try:
            proc = subprocess.run(
                ["ipconfig"],
                capture_output=True,
                timeout=3,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            if proc.returncode == 0 and proc.stdout:
                decoded = proc.stdout.decode("utf-8", errors="ignore")
                parsed = parse_windows_ipconfig(decoded)
                if not parsed:
                    decoded = proc.stdout.decode("mbcs", errors="ignore")
                    parsed = parse_windows_ipconfig(decoded)
                if parsed:
                    return parsed
        except (OSError, subprocess.SubprocessError):
            pass
    elif sys.platform.startswith("linux"):
        parsed = _linux_interfaces()
        if parsed:
            return parsed

    fallback: list[LanInterface] = []
    for ip_str in get_lan_ips():
        net = IPv4Network(f"{ip_str}/24", strict=False)
        fallback.append(LanInterface(
            name=ip_str, ip=ip_str, netmask="255.255.255.0",
            broadcast=str(net.broadcast_address),
            is_virtual=IPv4Address(ip_str) in _CGNAT_NET,
        ))
    return _prioritize_interfaces(fallback)


def get_lan_ips() -> list[str]:
    """Use local host records, without connecting to an Internet endpoint."""
    try:
        records = socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET,
                                     socket.SOCK_DGRAM)
    except OSError:
        records = []
    addresses = {IPv4Address(record[4][0]) for record in records}

    # On Linux the hostname may resolve only to 127.0.1.1.
    if sys.platform.startswith("linux"):
        import fcntl
        import struct

        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                for _, name in socket.if_nameindex():
                    try:
                        request = struct.pack("256s", os.fsencode(name)[:15])
                        result = fcntl.ioctl(sock, 0x8915, request)  # SIOCGIFADDR
                        addresses.add(IPv4Address(result[20:24]))
                    except OSError:
                        continue
        except OSError:
            pass
    return [
        str(ip) for ip in sorted(addresses, key=lambda ip: (not ip.is_private, ip))
        if _is_usable_lan_ip(ip)
    ]


@dataclass(frozen=True)
class Config:
    host: str = "0.0.0.0"
    port: int = 8787
    data_dir: Path = Path("data")
    password: str | None = field(default=None, repr=False)
    api_key: str | None = field(default=None, repr=False)
    allow_origins: str = "*"
    trust_proxy: bool = False
    trusted_proxies: str = "127.0.0.1,::1"
    allow_remote_setup: bool = False
    platform: str = field(default_factory=detect_platform)

    def __post_init__(self):
        if not 1 <= self.port <= 65535:
            raise ValueError("Port must be in 1..65535")
        if self.platform not in {"windows", "linux", "docker"}:
            raise ValueError("WOL_PLATFORM must be windows, linux or docker")

    @classmethod
    def from_env(cls):
        return cls(
            host=os.getenv("WOL_HOST") or "0.0.0.0",
            port=int(os.getenv("WOL_PORT") or "8787"),
            data_dir=Path(os.getenv("WOL_DATA_DIR") or "data").expanduser(),
            password=os.getenv("WOL_PASSWORD") or None,
            api_key=os.getenv("WOL_API_KEY") or None,
            allow_origins=os.getenv("WOL_ALLOW_ORIGINS", "*"),
            trust_proxy=os.getenv("WOL_TRUST_PROXY", "false").strip().lower()
            in {"1", "true", "yes", "on"},
            trusted_proxies=os.getenv("WOL_TRUSTED_PROXIES", "127.0.0.1,::1"),
            allow_remote_setup=os.getenv("WOL_ALLOW_REMOTE_SETUP", "false").strip().lower()
            in {"1", "true", "yes", "on"},
            platform=(os.getenv("WOL_PLATFORM") or detect_platform()).lower(),
        )
