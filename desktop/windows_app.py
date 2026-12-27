"""Run QuickWake with a native window or as a headless server."""

import argparse
import errno
import json
import os
import socket
import subprocess
import sys
import threading
import time
from contextlib import contextmanager
from dataclasses import replace
from http.client import HTTPConnection, HTTPException
from pathlib import Path
from urllib.request import ProxyHandler, build_opener

import uvicorn

if __name__ == "__main__" and not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from server.app import create_app
from server.config import Config, get_lan_ips


def parse_args(argv=None):
    parser = argparse.ArgumentParser(description="Relax WakeOnLan desktop")
    parser.add_argument("--host", default=os.getenv("WOL_HOST") or "0.0.0.0")
    parser.add_argument("--port", type=int, default=os.getenv("WOL_PORT") or "8787")
    parser.add_argument("--headless", action="store_true")
    args = parser.parse_args(argv)
    if not 0 <= args.port <= 65535:
        parser.error("port must be in 0..65535")
    return args


class DesktopBridge:
    def __init__(self, port, host="0.0.0.0"):
        self._port = port
        self._host = host
        local = "127.0.0.1" if host in ("0.0.0.0", "localhost") else host
        self.url = f"http://{local}:{port}"

    def get_server_urls(self):
        urls = [self.url]
        if self._host == "0.0.0.0":
            urls.extend(f"http://{ip}:{self._port}" for ip in get_lan_ips())
        return urls

    def copy_to_clipboard(self, text):
        if not isinstance(text, str):
            return False
        try:
            subprocess.run(["clip.exe"], input=text.encode("utf-16le"), check=True,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0), timeout=5)
        except (OSError, subprocess.SubprocessError):
            return False
        return True


def wait_ready(server, thread, url, timeout=10):
    opener = build_opener(ProxyHandler({}))
    deadline = time.monotonic() + timeout
    while (remaining := deadline - time.monotonic()) > 0:
        if not thread.is_alive():
            raise RuntimeError("QuickWake server stopped during startup")
        if server.started:
            try:
                with opener.open(url + "/api/health", timeout=min(1, remaining)) as response:
                    health = json.load(response)
                    if health.get("app") in ("Relax WakeOnLan", "QuickWake") and health.get("status") == "ok":
                        return
            except (OSError, ValueError):
                pass
        time.sleep(0.05)
    raise TimeoutError(f"QuickWake health check timed out: {url}")


def running_instance(port):
    # Connect directly to loopback without following redirects or system proxies.
    conn = HTTPConnection("127.0.0.1", port, timeout=1)
    try:
        conn.request("GET", "/api/health")
        with conn.getresponse() as response:
            if response.status != 200:
                return False
            health = json.loads(response.read(65536))
            return (isinstance(health, dict) and health.get("app") == "Relax WakeOnLan"
                    and health.get("status") == "ok")
    except (OSError, HTTPException, ValueError):
        return False
    finally:
        conn.close()


@contextmanager
def embedded_server(host, port, *, reuse=False):
    try:
        sock = socket.create_server((host, port))
    except OSError as exc:
        if not (reuse and port and exc.errno in (errno.EADDRINUSE, 10048)
                and running_instance(port)):
            raise
        yield DesktopBridge(port, "127.0.0.1"), None
        return
    with sock:
        port = sock.getsockname()[1]
        # Config validates WOL_PORT before CLI overrides; use the bound port for :0.
        previous = os.environ.get("WOL_PORT")
        try:
            os.environ["WOL_PORT"] = str(port)
            config = replace(Config.from_env(), host=host)
        finally:
            if previous is None:
                del os.environ["WOL_PORT"]
            else:
                os.environ["WOL_PORT"] = previous
        bridge = DesktopBridge(port, host)
        server = uvicorn.Server(uvicorn.Config(
            create_app(config), host=host, port=port, proxy_headers=False,
            log_config=None if sys.stderr is None else uvicorn.config.LOGGING_CONFIG,
            timeout_graceful_shutdown=3,
        ))
        thread = threading.Thread(target=server.run, kwargs={"sockets": [sock]},
                                  name="QuickWake", daemon=True)
        thread.start()
        try:
            wait_ready(server, thread, bridge.url)
            yield bridge, thread
        finally:
            server.should_exit = True
            thread.join(timeout=5)
            if thread.is_alive():
                raise RuntimeError("QuickWake server did not stop")


def main(argv=None):
    args = parse_args(argv)
    if getattr(sys, "frozen", False) and not os.getenv("WOL_DATA_DIR"):
        os.environ["WOL_DATA_DIR"] = str(Path(os.getenv("LOCALAPPDATA") or Path.home()) / "QuickWake")
    with embedded_server(args.host, args.port, reuse=not args.headless) as (bridge, thread):
        if args.headless:
            try:
                while thread.is_alive():
                    time.sleep(0.25)
            except KeyboardInterrupt:
                return
        else:
            import webview

            webview.create_window("轻醒 · Relax WakeOnLan", bridge.url, width=1080, height=760,
                                  min_size=(420, 660), js_api=bridge)
            webview.start()


if __name__ == "__main__":
    main()
