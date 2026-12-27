import os
import unittest
from datetime import datetime
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

from fastapi.testclient import TestClient

from server.app import create_app
from server.auth import LoginLimiter, SESSION_SECONDS, hash_password, verify_password
from server.config import Config
from server.models import APIError


def bearer(value):
    return {"Authorization": "Bearer " + value}


class AuthTests(unittest.TestCase):
    def setUp(self):
        self.directory = Path(self.enterContext(TemporaryDirectory(
            dir=Path(__file__).resolve().parents[1] / "server")))
        self.client = self.start()

    def start(self, **options):
        app = create_app(Config(data_dir=self.directory, **options))
        return self.enterContext(TestClient(app))

    def initialize(self):
        r = self.client.post("/api/auth/setup", json={"password": "pass123"})
        self.assertEqual(r.status_code, 200)
        return r.json()

    def test_setup_and_login(self):
        client = self.client
        self.assertEqual(client.post("/api/auth/setup", json={"password": "123"}).status_code, 422)
        data = self.initialize()
        self.assertEqual(set(data), {"api_key", "token", "api_key_hint", "expires_at"})
        self.assertRegex(data["api_key"], r"^qw_[a-zA-Z0-9_-]{32,}$")
        self.assertEqual(data["api_key_hint"], "qw_****" + data["api_key"][-4:])
        second = client.post("/api/auth/setup", json={"password": "other"})
        self.assertEqual(second.status_code, 409)
        self.assertEqual(second.json()["error"]["code"], "SETUP_ALREADY_DONE")
        for body in [{"password": "pass123"}, {"api_key": data["api_key"]}]:
            r = client.post("/api/auth/login", json=body)
            self.assertEqual(r.status_code, 200)
            self.assertEqual(set(r.json()), {"token", "api_key_hint", "expires_at"})
            session = r.json()["token"]
            self.assertNotEqual(session, data["token"])
            self.assertEqual(client.get("/api/auth/me", headers=bearer(session)).json(),
                             {"authenticated": True, "auth_type": "session", "has_password": True,
                              "api_key_hint": data["api_key_hint"]})
        for headers in [bearer(data["api_key"]), {"X-API-Key": data["api_key"]}]:
            self.assertEqual(client.get("/api/auth/me", headers=headers).json()["auth_type"],
                             "api_key")
        for headers in [bearer(data["token"] + "x"), {"X-API-Key": data["token"]}, bearer("bad")]:
            self.assertEqual(client.get("/api/auth/me", headers=headers).status_code, 401)

    def test_expiration_and_restart(self):
        with patch("server.auth.time.time", return_value=1800000000):
            data = self.initialize()
        expiry = 1800000000 + SESSION_SECONDS
        self.assertEqual(datetime.fromisoformat(data["expires_at"]).timestamp(), expiry)
        client = self.start()
        with patch("server.auth.time.time", return_value=expiry - 1):
            self.assertEqual(client.get("/api/auth/me", headers=bearer(data["token"])).status_code, 200)
        with patch("server.auth.time.time", return_value=expiry):
            self.assertEqual(client.get("/api/auth/me", headers=bearer(data["token"])).status_code, 401)

    def test_rotate_and_change_password(self):
        client = self.client
        data = self.initialize()
        headers = bearer(data["token"])
        login = client.post("/api/auth/login", json={"api_key": data["api_key"]})
        key_session = bearer(login.json()["token"])
        self.assertEqual(client.get("/api/auth/me", headers=key_session).status_code, 200)
        rotated = client.post("/api/auth/rotate-key", headers=headers).json()
        self.assertEqual(client.get("/api/auth/me", headers=key_session).status_code, 401)
        self.assertTrue(client.get("/api/server/info", headers=headers).json()["has_password"])
        self.assertEqual(set(rotated), {"api_key", "api_key_hint"})
        self.assertNotEqual(rotated["api_key"], data["api_key"])
        self.assertEqual(client.get("/api/auth/me", headers=bearer(data["api_key"])).status_code, 401)
        self.assertEqual(client.get("/api/server/info", headers=bearer(rotated["api_key"])).json()
                         ["api_key"], rotated["api_key"])
        body = {"current_password": "wrong", "new_password": "changed"}
        typo = client.post("/api/auth/password", json=body, headers=headers)
        self.assertEqual(typo.status_code, 400)
        self.assertEqual(typo.json()["error"], {"code": "INVALID_CURRENT_PASSWORD",
                                                "message": "Current password is incorrect"})
        body["current_password"] = "pass123"
        self.assertEqual(client.post("/api/auth/password", json=body, headers=headers).json(), {"ok": True})
        self.assertEqual(client.get("/api/auth/me", headers=headers).status_code, 401)
        self.assertEqual(client.post("/api/auth/login", json={"password": "pass123"}).status_code, 401)
        self.assertEqual(client.post("/api/auth/login", json={"password": "changed"}).status_code, 200)

    def test_password_hash(self):
        digest = hash_password("密钥🐱")
        self.assertNotIn("密钥", digest)
        self.assertNotEqual(digest, hash_password("密钥🐱"))
        self.assertTrue(verify_password("密钥🐱", digest))
        self.assertFalse(verify_password("密钥", digest))

    def test_env_password(self):
        with patch.dict(os.environ, {"WOL_DATA_DIR": str(self.directory), "WOL_PASSWORD": "secret",
                                     "WOL_API_KEY": "", "WOL_PLATFORM": "docker"}, clear=False):
            with TestClient(create_app()) as client:
                health = client.get("/api/health").json()
                self.assertTrue(health["initialized"])
                self.assertEqual(health["platform"], "docker")
                login = client.post("/api/auth/login", json={"password": "secret"})
                self.assertEqual(login.status_code, 200)
                self.assertTrue(login.json()["api_key_hint"].startswith("qw_****"))

    def test_env_key_only(self):
        client = self.start(api_key="env_key")
        headers = {"X-API-Key": "env_key"}
        self.assertFalse(client.get("/api/auth/me", headers=headers).json()["has_password"])
        self.assertTrue(client.get("/api/health").json()["initialized"])
        self.assertEqual(client.post("/api/auth/login", json={"password": ""}).status_code, 401)
        new_key = client.post("/api/auth/rotate-key", headers=headers).json()["api_key"]
        restarted = self.start(api_key="env_key")
        self.assertEqual(restarted.get("/api/auth/me", headers=headers).status_code, 401)
        self.assertEqual(restarted.get("/api/auth/me", headers=bearer(new_key)).status_code, 200)

    def test_proxy_defaults(self):
        with patch.dict(os.environ, {}, clear=True):
            self.assertFalse(Config.from_env().trust_proxy)
            self.assertEqual(Config.from_env().trusted_proxies, "127.0.0.1,::1")
            os.environ.update(WOL_TRUST_PROXY="true", WOL_TRUSTED_PROXIES="10.0.0.1")
            self.assertTrue(Config.from_env().trust_proxy)
            self.assertEqual(Config.from_env().trusted_proxies, "10.0.0.1")

    def test_rate_limit_and_proxy(self):
        for trust, proxies, allowed in [
            (True, "testclient, 10.1.1.2", True), (True, "*", True),
            (False, "*", False), (True, "127.0.0.1,::1", False),
            (True, "testclient", False),
        ]:
            client = self.start(api_key="key", trust_proxy=trust, trusted_proxies=proxies)
            headers = {"X-Forwarded-For": "10.1.1.1, 10.1.1.2"}
            for _ in range(10):
                r = client.post("/api/auth/login", json={"api_key": "wrong"}, headers=headers)
                self.assertEqual(r.status_code, 401)
            blocked = client.post("/api/auth/login", json={"api_key": "key"}, headers=headers)
            self.assertEqual(blocked.status_code, 429)
            self.assertEqual(blocked.json()["error"]["code"], "RATE_LIMITED")
            headers["X-Forwarded-For"] = "10.1.1.3, 10.1.1.2"
            other = client.post("/api/auth/login", json={"api_key": "key"}, headers=headers)
            self.assertEqual(other.status_code, 200 if allowed else 429)

    def test_limit_window(self):
        limiter = LoginLimiter()
        with patch("server.auth.time.monotonic", return_value=100):
            for _ in range(10):
                limiter.reserve("test")
        with patch("server.auth.time.monotonic", return_value=399), self.assertRaises(APIError):
            limiter.reserve("test")
        with patch("server.auth.time.monotonic", return_value=400):
            limiter.reserve("test")
