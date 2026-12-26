"""Run on Windows after installing server requirements, pywebview and pyinstaller."""

import subprocess
import sys
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[1]
    subprocess.run([
        sys.executable, "-m", "PyInstaller", "--noconfirm", "--onedir", "--windowed",
        "--name", "RelaxWakeOnLan", "--paths", str(root), "--add-data", "web;web",
        "--collect-submodules", "uvicorn", "--collect-data", "webview",
        "desktop/windows_app.py",
    ], cwd=root, check=True)


if __name__ == "__main__":
    main()
