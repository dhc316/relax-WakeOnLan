"""Single-admin credentials, signed sessions and per-client login throttling."""

import hashlib
import hmac
import secrets
import time
from datetime import UTC, datetime
from ipaddress import IPv4Address, IPv4Network, IPv6Address, IPv6Network, ip_address
from threading import Lock

from fastapi import Request

from .config import Config
from .models import APIError, ChangePassword, Login
from .storage import Store

ITERATIONS = 600_000
SESSION_SECONDS = 7 * 24 * 60 * 60

_LOCAL_V4 = (
    IPv4Network("127.0.0.0/8"),
    IPv4Network("10.0.0.0/8"),
    IPv4Network("172.16.0.0/12"),
    IPv4Network("192.168.0.0/16"),
    IPv4Network("169.254.0.0/16"),
)
_LOCAL_V6 = (
    IPv6Network("::1/128"),
    IPv6Network("fc00::/7"),
    IPv6Network("fe80::/10"),
)


def _derive(password: str, salt: bytes, rounds: int) -> str:
    return hashlib.pbkdf2_hmac("sha256", password.encode(), salt, rounds).hex()


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    return "$".join(("pbkdf2_sha256", str(ITERATIONS), salt.hex(),
                     _derive(password, salt, ITERATIONS)))


def verify_password(password: str, stored: str | None) -> bool:
    if not stored:
        return False
    algorithm, rounds, salt, expected = stored.split("$")
    return algorithm == "pbkdf2_sha256" and hmac.compare_digest(
        _derive(password, bytes.fromhex(salt), int(rounds)), expected
    )


def generate_api_key() -> str:
    return "qw_" + secrets.token_urlsafe(32)


def key_hash(key: str) -> str:
    return hashlib.sha256(key.encode()).hexdigest()


def key_hint(key: str) -> str:
    return "qw_****" + (key[-4:] if len(key) > 4 else "")


def _sign(payload: str, state: dict) -> str:
    # Bind key logins to the current key without exposing its hash in the token.
    if payload.startswith("api_key."):
        payload += "." + state["api_key_hash"]
    return hmac.new(bytes.fromhex(state["hmac_secret"]), payload.encode(), "sha256").hexdigest()


def issue_session(state: dict, auth_type: str) -> dict:
    expiry = int(time.time()) + SESSION_SECONDS
    payload = f"{auth_type}.{expiry}.{secrets.token_urlsafe(24)}"
    return {
        "token": f"{payload}.{_sign(payload, state)}",
        "expires_at": datetime.fromtimestamp(expiry, UTC).isoformat(),
        "api_key_hint": key_hint(state["api_key"]),
    }


def valid_session(token: str, state: dict) -> bool:
    if not token.isascii():
        return False
    payload, _, signature = token.rpartition(".")
    auth_type, _, body = payload.partition(".")
    if auth_type not in {"password", "api_key"}:
        return False
    if not hmac.compare_digest(signature, _sign(payload, state)):
        return False
    expiry, _, nonce = body.partition(".")
    return bool(nonce) and expiry.isdecimal() and int(expiry) > time.time()


def is_local_or_lan_ip(raw_ip: str) -> bool:
    """Return True strictly for localhost, Starlette TestClient, and RFC1918/ULA/link-local LAN peers."""
    if raw_ip in {"testclient", "localhost"}:
        return True
    try:
        addr = ip_address(raw_ip.strip())
    except ValueError:
        return False
    if isinstance(addr, IPv4Address):
        return any(addr in net for net in _LOCAL_V4)
    if isinstance(addr, IPv6Address):
        if addr.ipv4_mapped is not None:
            return any(addr.ipv4_mapped in net for net in _LOCAL_V4)
        return any(addr in net for net in _LOCAL_V6)
    return False


def client_ip(request: Request, trusted_proxies: set[str]) -> str:
    if not request.client:
        return "unknown"
    peer = request.client.host
    if peer not in trusted_proxies and "*" not in trusted_proxies:
        return peer
    # Walk back through trusted hops, ignoring any client-supplied prefix.
    for value in reversed(request.headers.get("x-forwarded-for", "").split(",")):
        try:
            address = str(ip_address(value.strip()))
        except ValueError:
            return peer
        if "*" not in trusted_proxies and address not in trusted_proxies:
            return address
    return address


class LoginLimiter:
    """Reserve a slot before PBKDF2 so concurrent attempts cannot bypass the limit."""

    def __init__(self):
        self._lock = Lock()
        self._attempts: dict[str, list[float]] = {}
        self._next_cleanup = 0.0

    def reserve(self, ip: str):
        with self._lock:
            now = time.monotonic()
            cutoff = now - 300
            if now >= self._next_cleanup:
                self._attempts = {k: v for k, v in self._attempts.items() if v[-1] > cutoff}
                self._next_cleanup = now + 300
            attempts = [t for t in self._attempts.get(ip, ()) if t > cutoff]
            if len(attempts) >= 10:
                raise APIError(429, "RATE_LIMITED", "Too many failed logins. Try again later.")
            self._attempts[ip] = [*attempts, now]

    def reset(self, ip: str):
        with self._lock:
            self._attempts.pop(ip, None)


def unauthorized() -> APIError:
    return APIError(401, "UNAUTHORIZED", "Missing or invalid credentials")


class Auth:
    def __init__(self, store: Store, config: Config):
        self.store = store
        self.trusted_proxies = ({p.strip() for p in config.trusted_proxies.split(",") if p.strip()}
                                if config.trust_proxy else set())
        self.allow_remote_setup = config.allow_remote_setup
        self.limiter = LoginLimiter()
        # Environment credentials bootstrap only. Restarting must not undo rotations.
        if (config.password or config.api_key) and not store.auth_state():
            self._initialize(config.password, config.api_key)

    def _initialize(self, password: str | None, api_key: str | None) -> bool:
        key = api_key or generate_api_key()
        return self.store.initialize_auth(
            hash_password(password) if password else None,
            key, key_hash(key), secrets.token_hex(32),
        )

    def setup(self, password: str, request: Request | None = None) -> dict:
        if request is not None and not self.allow_remote_setup:
            peer = client_ip(request, self.trusted_proxies)
            if not is_local_or_lan_ip(peer):
                raise APIError(
                    403,
                    "SETUP_LOCAL_ONLY",
                    "Initial password setup is restricted to localhost or LAN unless WOL_ALLOW_REMOTE_SETUP=true",
                )
        if self.store.auth_state() or not self._initialize(password, None):
            raise APIError(409, "SETUP_ALREADY_DONE", "Server already initialized")
        state = self.store.auth_state()
        return {**issue_session(state, "password"), "api_key": state["api_key"]}

    def login(self, request: Request, body: Login) -> dict:
        ip = client_ip(request, self.trusted_proxies)
        self.limiter.reserve(ip)
        state = self.store.auth_state()
        if not state:
            raise unauthorized()
        if body.api_key is not None:
            ok = hmac.compare_digest(key_hash(body.api_key), state["api_key_hash"])
        else:
            ok = verify_password(body.password, state["password_hash"])
        if not ok:
            raise unauthorized()
        self.limiter.reset(ip)
        return issue_session(state, "api_key" if body.api_key is not None else "password")

    def require(self, request: Request) -> str:
        state = self.store.auth_state()
        if not state:
            raise unauthorized()
        scheme, _, credential = request.headers.get("authorization", "").partition(" ")
        bearer = credential.strip() if scheme.lower() == "bearer" else ""
        for key in (request.headers.get("x-api-key"), bearer):
            if key and hmac.compare_digest(key_hash(key), state["api_key_hash"]):
                return "api_key"
        if bearer and valid_session(bearer, state):
            return "session"
        raise unauthorized()

    def rotate_key(self) -> dict:
        key = generate_api_key()
        self.store.rotate_key(key, key_hash(key))
        return {"api_key": key, "api_key_hint": key_hint(key)}

    def change_password(self, body: ChangePassword):
        previous = self.store.auth_state()["password_hash"]
        # Key-only bootstrap has no old password. Still requires authentication.
        if previous is None:
            valid = body.current_password == ""
        else:
            valid = verify_password(body.current_password, previous)
        if not valid or not self.store.change_password(
            previous, hash_password(body.new_password), secrets.token_hex(32)
        ):
            raise APIError(400, "INVALID_CURRENT_PASSWORD", "Current password is incorrect")
