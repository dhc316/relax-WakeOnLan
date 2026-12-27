#!/bin/sh
set -eu

[ "$(id -u)" = 0 ] || { echo "Run as root." >&2; exit 1; }
cd "$(dirname "$0")/.."
app=/opt/quickwake
for cmd in python3 systemctl ip; do
    command -v "$cmd" >/dev/null || { echo "Missing $cmd (requires Python 3 with venv, systemd and iproute2)." >&2; exit 1; }
done
if ! python3 -c 'import sys; sys.exit(0 if sys.version_info >= (3, 12) else 1)'; then
    echo "QuickWake requires Python 3.12 or newer. Upgrade python3 before installing." >&2
    exit 1
fi

umask 022
install -d -m 755 "$app"
cp -R server web "$app/"
python3 -m venv "$app/.venv"
"$app/.venv/bin/python" -m pip install -r "$app/server/requirements.txt"
install -m 644 deploy/quickwake.service /etc/systemd/system/quickwake.service
systemctl daemon-reload
systemctl enable quickwake.service
systemctl restart quickwake.service
echo "QuickWake started. Configure /etc/quickwake.env and restart quickwake.service to apply changes."
