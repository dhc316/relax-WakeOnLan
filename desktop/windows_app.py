"""Run Relax WakeOnLan with a native window (with system tray) or as a headless server."""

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
from http.client import HTTPConnection
from pathlib import Path
from urllib.parse import urlparse

import uvicorn

if __name__ == "__main__" and not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from desktop.tray import SystemTray, get_autostart, set_autostart
from server.app import create_app
from server.config import Config, get_lan_ips


def parse_args(argv=None):
    parser = argparse.ArgumentParser(description="Relax WakeOnLan desktop")
    parser.add_argument("--host", default=os.getenv("WOL_HOST") or "0.0.0.0")
    parser.add_argument("--port", type=int, default=os.getenv("WOL_PORT") or "8787")
    parser.add_argument("--headless", action="store_true")
    parser.add_argument("--no-tray", action="store_true")
    parser.add_argument("--start-minimized", action="store_true")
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

    def get_autostart(self):
        return get_autostart()

    def set_autostart(self, enabled):
        return set_autostart(bool(enabled))


def is_health_ok(url, timeout=1.0):
    parsed = urlparse(url)
    host = parsed.hostname or "127.0.0.1"
    port = parsed.port or 80
    conn = None
    try:
        conn = HTTPConnection(host, port, timeout=timeout)
        conn.request("GET", "/api/health")
        with conn.getresponse() as response:
            if response.status != 200:
                return False
            health = json.loads(response.read().decode("utf-8"))
            return health.get("app") in ("Relax WakeOnLan", "QuickWake") and health.get("status") == "ok"
    except (OSError, ValueError):
        return False
    finally:
        if conn is not None:
            try:
                conn.close()
            except OSError:
                pass


def wait_ready(server, thread, url, timeout=10):
    deadline = time.monotonic() + timeout
    while (remaining := deadline - time.monotonic()) > 0:
        if not thread.is_alive():
            raise RuntimeError("Relax WakeOnLan server stopped during startup")
        if server.started and is_health_ok(url, timeout=min(1, remaining)):
            return
        time.sleep(0.05)
    raise TimeoutError(f"Relax WakeOnLan health check timed out: {url}")


def _is_address_in_use(exc: OSError) -> bool:
    return exc.errno == errno.EADDRINUSE or getattr(exc, "winerror", None) == 10048


@contextmanager
def embedded_server(host, port, *, reuse_existing=False):
    try:
        sock = socket.create_server((host, port))
    except OSError as exc:
        if reuse_existing and port != 0 and _is_address_in_use(exc):
            bridge = DesktopBridge(port, host)
            if is_health_ok(bridge.url, timeout=1.5):
                yield bridge, None
                return
        raise

    with sock:
        port = sock.getsockname()[1]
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
                                  name="RelaxWakeOnLan", daemon=True)
        thread.start()
        try:
            wait_ready(server, thread, bridge.url)
            yield bridge, thread
        finally:
            server.should_exit = True
            thread.join(timeout=5)
            if thread.is_alive():
                raise RuntimeError("Relax WakeOnLan server did not stop")


def attach_close_to_tray(window, quitting_flag: dict):
    """Hide window on user close unless quitting_flag['quit'] is True."""
    def on_closing():
        if quitting_flag.get("quit"):
            return True
        try:
            window.hide()
        except Exception:
            return True
        return False

    if hasattr(window, "events") and hasattr(window.events, "closing"):
        try:
            window.events.closing += on_closing
        except TypeError:
            pass
    return on_closing


def main(argv=None):
    args = parse_args(argv)
    if getattr(sys, "frozen", False) and not os.getenv("WOL_DATA_DIR"):
        os.environ["WOL_DATA_DIR"] = str(Path(os.getenv("LOCALAPPDATA") or Path.home()) / "QuickWake")
    with embedded_server(args.host, args.port, reuse_existing=not args.headless) as (bridge, thread):
        if args.headless:
            try:
                while thread and thread.is_alive():
                    time.sleep(0.25)
            except KeyboardInterrupt:
                return
        else:
            import webview

            use_tray = (sys.platform == "win32") and (not args.no_tray) and (thread is not None)
            window = webview.create_window(
                "轻醒 · Relax WakeOnLan",
                bridge.url,
                width=1080,
                height=760,
                min_size=(420, 660),
                js_api=bridge,
                hidden=bool(args.start_minimized and use_tray),
            )
            tray = None
            if use_tray:
                quitting = {"quit": False}
                attach_close_to_tray(window, quitting)

                def show_win():
                    try:
                        window.show()
                        window.restore()
                    except Exception:
                        pass

                def quit_app():
                    quitting["quit"] = True
                    try:
                        window.destroy()
                    except Exception:
                        pass

                tray = SystemTray(bridge.url, on_show=show_win, on_quit=quit_app)
                tray.start()
            try:
                webview.start()
            finally:
                if tray:
                    tray.stop()


if __name__ == "__main__":
    main()
