"""Launch with python -m server.main."""

import argparse
from dataclasses import replace
from pathlib import Path

import uvicorn

from .app import create_app
from .config import Config


def main():
    config = Config.from_env()
    parser = argparse.ArgumentParser(description="Relax WakeOnLan LAN server")
    parser.add_argument("--host", default=config.host)
    parser.add_argument("--port", type=int, default=config.port)
    parser.add_argument("--data-dir", type=Path, default=config.data_dir)
    args = parser.parse_args()
    config = replace(config, host=args.host, port=args.port, data_dir=args.data_dir.expanduser())
    # Interpret forwarded addresses in exactly one place, subject to WOL_TRUST_PROXY.
    uvicorn.run(create_app(config), host=config.host, port=config.port, proxy_headers=False)


if __name__ == "__main__":
    main()
