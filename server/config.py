"""QuickWake configuration and local IPv4 discovery."""

import os
import socket
import sys
from dataclasses import dataclass, field
from ipaddress import IPv4Address
from pathlib import Path


def detect_platform() -> str:
    if sys.platform == "win32":
        return "windows"
    if Path("/.dockerenv").exists() or Path("/run/.containerenv").exists():
        return "docker"
    return "linux"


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
        if not (ip.is_loopback or ip.is_link_local or ip.is_multicast
                or ip.is_reserved or ip.is_unspecified or ip.packed[0] == 0)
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
    platform: str = field(default_factory=detect_platform)
    trusted_proxies: str = "127.0.0.1,::1"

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
            trusted_proxies=os.getenv("WOL_TRUSTED_PROXIES", cls.trusted_proxies),
            platform=(os.getenv("WOL_PLATFORM") or detect_platform()).lower(),
        )
