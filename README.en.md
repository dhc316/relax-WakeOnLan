<div align="center">

<img src="web/assets/brand.svg" width="76" height="76" alt="Relax WakeOnLan" />

# Relax WakeOnLan (轻醒)

**Deploy Once on Your LAN, Wake Any Machine Anywhere · Bilingual Cross-Platform Wake-on-LAN Suite**

[简体中文](README.md) | **English**

[![Windows](https://img.shields.io/badge/Windows-Desktop%20App%20%2B%20WebUI-526BC0?style=flat-square)](#windows-desktop-app--webui)
[![Linux](https://img.shields.io/badge/Linux-Server%20%2B%20WebUI-526BC0?style=flat-square)](#linux-server)
[![Docker](https://img.shields.io/badge/Docker-NAS%20%2F%20Soft%20Router%20Ready-526BC0?style=flat-square)](#docker-deployment-recommended-for-nas--soft-routers)
[![Android](https://img.shields.io/badge/Android-Jetpack%20Compose-5B8C83?style=flat-square)](#android-client)
[![iOS](https://img.shields.io/badge/iOS-SwiftUI%20(Untested)-9D9BCC?style=flat-square)](#ios-client)
[![i18n](https://img.shields.io/badge/Language-English%20%2F%20中文-526BC0?style=flat-square)](#key-features)
[![License](https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-5B8C83?style=flat-square)](LICENSE)

</div>

> [!IMPORTANT]
> - **iOS Disclaimer**: The developer does **not** own an iOS or macOS device, so the SwiftUI client under `ios/` is **untested and unverified on real Apple hardware / Xcode**. The full source code is provided as-is — testing reports and PRs from iOS users are warmly welcomed! **Tip for iOS users: open the WebUI in Safari → Share → "Add to Home Screen" (full PWA standalone mode is built in)** for an instant zero-build app experience.
> - **Issues & Stars**: Found a bug, router/NIC quirk, or have a feature request? Please feel free to open an [Issue](https://github.com/dhc316/relax-WakeOnLan/issues)! If Relax WakeOnLan helps you, **thank you so much for leaving a Star ⭐!**

---

## Why Relax WakeOnLan? (Core Advantage)

Traditional remote Wake-on-LAN setups force you to configure static ARP entries, multiple UDP port-forwards, or expose WoL ports directly to the public internet for every single PC on your network.

**Relax WakeOnLan solves this with a "Single LAN Relay Server + Dual-Mode Mobile Client" design:**

- **Deploy on just ONE always-on LAN device**: Run the lightweight server via **Docker, Linux, or Windows** on your **NAS, soft router (OpenWrt / iStoreOS), mini-PC, or always-on Windows desktop**.
- **Never expose individual PCs to the internet**: Every desktop, workstation, or gaming rig on your LAN only needs standard WoL enabled in BIOS/NIC — **no public ports per machine required**.
- **One authenticated entry point via FRP / Public IP / HTTPS**: Expose only this single Relax WakeOnLan server (protected by password login, API Key authentication, and brute-force rate limiting). When you tap Wake from outside your network, the client talks securely to your LAN server, and the server broadcasts the WoL magic packet inside your local network.
- **Bilingual (English / Chinese) & Seamless Direct WoL at Home**: Every client supports instant **English / 中文** switching. When you are back on your home Wi-Fi, mobile clients can switch to **Direct WoL** mode to send UDP magic packets locally without needing a server at all.

```mermaid
flowchart LR
    A["📱 Mobile App (Android / iOS)<br/>or Any Remote Browser"]
    B["🌐 FRP / Public IP / HTTPS<br/>(Only 1 Authenticated Entry Point)"]
    C["🏠 LAN Relax WakeOnLan Server<br/>Docker / NAS / Soft Router / Linux / Windows"]
    D["🖥️ Study Desktop"]
    E["🎮 Living Room Gaming PC"]
    F["🐧 Studio Linux Node"]

    A -- "HTTPS + API Key Auth" --> B --> C
    C -- "LAN UDP Magic Packet" --> D
    C -- "LAN UDP Magic Packet" --> E
    C -- "LAN UDP Magic Packet" --> F
```

---

## Live Screenshots

> Flat, airy mist-gradient aesthetic across every platform — centered large circular power button, clean floating device card, slide-in navigation drawer, and instant **English / 中文** bilingual toggle.

### Desktop & WebUI (Bilingual Live Views)

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-home-en.png" alt="English Desktop Home" />
      <br /><sub><b>English UI</b>: Centered Hero Power Button · Quick Switch Chips · Target Config Card</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-home.png" alt="Chinese Desktop Home" />
      <br /><sub><b>Chinese UI (中文)</b>: Instant one-click bilingual switching</sub>
    </td>
  </tr>
</table>

### Settings & Responsive Mobile Layout (Unified with Android Compose & iOS SwiftUI)

<table>
  <tr>
    <td width="46%" align="center">
      <img src="docs/screenshots/desktop-settings.png" alt="Server Access & Settings" />
      <br /><sub><b>Settings</b>: Language Toggle · LAN URLs & API Key · Remote Relay Servers</sub>
    </td>
    <td width="27%" align="center">
      <img src="docs/screenshots/mobile-home.png" alt="Mobile Home" />
      <br /><sub><b>Mobile Home</b>: One-thumb Power Button · Bottom Mode Switcher</sub>
    </td>
    <td width="27%" align="center">
      <img src="docs/screenshots/mobile-drawer.png" alt="Mobile Navigation Drawer" />
      <br /><sub><b>Drawer</b>: Saved Devices · LAN Online Discovery · Wake History</sub>
    </td>
  </tr>
</table>

---

## Platform Matrix

| Platform | Role | Status | Highlights |
| --- | --- | --- | --- |
| **Docker** | Server + WebUI | Verified | Ideal for **NAS / Soft Routers**; `host` networking enables real L2 WoL broadcast & ARP discovery |
| **Linux** | Server + WebUI | Verified | Lightweight FastAPI + SQLite with `systemd` unit and install script |
| **Windows** | Desktop App + Server + WebUI | Verified | Native `pywebview` desktop window serving WebUI & Relay API simultaneously + PyInstaller script |
| **Android** | Mobile Client | Built & Unit-Tested | Native Kotlin + Jetpack Compose with **Direct UDP WoL** + **Server Relay** modes + EN/ZH i18n |
| **iOS** | Mobile Client | ⚠️ Untested | Native SwiftUI + `Network.framework` (unverified — developer has no iOS device; PRs welcome!) |

## Key Features

- **Full Bilingual Support (English / 中文)**: Automatic system locale detection plus instant in-app switching on WebUI, Windows Desktop, Android, and iOS.
- **One-Scan Mobile QR Pairing**: WebUI Settings generates a zero-dependency `relaxwol://pair?...` QR code locally (editable for your FRP/public domain); scan with your phone camera or paste the link to pair in 1 second.
- **Android Home Screen Widget & Quick Settings Tile**: Pin your favorite PC from the drawer to wake it directly from your home screen or Quick Settings shade without opening the app.
- **Server-Side Scheduled Wake (Cron)**: Pure-stdlib 5-field cron scheduler (e.g. `30 8 * * 1-5` for weekday mornings) with WebUI & mobile toggles, manual test trigger, and minute-bucket deduplication.
- **Live Post-Wake Online Confirmation & Custom Probe Port**: Zero-root TCP reachability probe (supporting per-device custom `probe_port` like `3389` / `22` / `445`), automatic post-wake polling, and clear **Confirmed** vs **ARP Cache** badges in LAN discovery.
- **Windows System Tray & Auto-Start**: Closing the Windows desktop window minimizes it to the system tray so the LAN relay & WebUI stay alive 24/7, with one-click Start-with-Windows toggle in the tray menu.
- **Multi-NIC Accurate Subnet Broadcast (VPN / Clash / Docker / non-`/24` Safe)**: Reads real interface netmasks and binds UDP broadcasts per active physical LAN adapter so virtual/VPN routes never swallow magic packets.
- **Hardened Authentication & First-Run Setup Guard**: Fresh uninitialized servers restrict `/api/auth/setup` to localhost/LAN by default to prevent public hijacking (configurable via `WOL_PASSWORD` or `WOL_ALLOW_REMOTE_SETUP=true`), alongside rotatable `qw_` API Keys (revoking old key sessions), login rate limiting, and `WOL_TRUSTED_PROXIES`.
- **Installable PWA (Zero-Build iOS & Mobile Experience)**: Ships with `manifest.webmanifest` and a network-first Service Worker so iOS Safari and mobile browsers can install it directly to the Home Screen.
- **Batch / Group Wake & JSON Backup/Restore**: Wake all saved devices with one tap, and export/import devices, cron schedules, and defaults as portable JSON (passwords & API keys excluded).
- **Device Management & History**: Save, rename, search, quick-switch devices, and re-wake directly from wake history.

---

## Quick Start

### Docker Deployment (Recommended for NAS / Soft Routers — `amd64` & `arm64`)

Use `host` networking on your NAS, soft router, or Linux server so L2 broadcasts and ARP scanning work natively:

```bash
# Option 1: Pull prebuilt multi-arch GHCR image (x86_64 & ARM64 routers/NAS/Raspberry Pi, with tzdata for local cron)
docker run -d --name relax-wakeonlan \
  --network host --restart unless-stopped \
  -v relax_wol_data:/data \
  -e TZ=Asia/Shanghai \
  -e WOL_PASSWORD="your-strong-password" \
  ghcr.io/dhc316/relax-wakeonlan:latest

# Option 2: Build locally from source
git clone https://github.com/dhc316/relax-WakeOnLan.git
cd relax-WakeOnLan/deploy
WOL_PASSWORD="your-strong-password" docker compose up -d --build
```

Open `http://<YOUR-NAS-OR-ROUTER-IP>:8787`, then scan the QR code or copy the **Pairing Link / API Key** from Settings into your mobile app.

### Linux Server

```bash
pip install -r server/requirements.txt
WOL_PASSWORD="your-strong-password" python3 -m server.main --host 0.0.0.0 --port 8787
```

Use [deploy/install-linux.sh](deploy/install-linux.sh) and [deploy/quickwake.service](deploy/quickwake.service) to run as a `systemd` service.

### Windows Desktop App + WebUI

```powershell
pip install -r server/requirements.txt pywebview
python -m desktop.windows_app
```

- Headless server mode: `python -m desktop.windows_app --headless`
- Build standalone `.exe`: `python desktop/build_windows.py`

### FRP Tunnel Example (`frpc.toml`)

Only expose port `8787` of your **single** LAN Relax WakeOnLan server:

```toml
[[proxies]]
name = "relax-wol"
type = "tcp" # or http / https behind a reverse proxy
localIP = "127.0.0.1"
localPort = 8787
remotePort = 18787
```

### Android Client

```powershell
# Run unit tests & build R8-minified Release APK (set KEYSTORE_PATH/KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD for release signing)
powershell -ExecutionPolicy Bypass -File deploy/build-android.ps1 -Tasks testDebugUnitTest,assembleRelease,--no-daemon
```

Compiled APK output: `android/app/build/outputs/apk/release/app-release.apk`.

### iOS Client

> ⚠️ Note: The developer has no iOS/macOS hardware, so this target has not been built or tested on a physical device yet.

Source files live in `ios/QuickWake/` (including `QuickWake.entitlements` multicast capability and `relaxwol://` URL scheme). On macOS, run `xcodegen generate` inside `ios/QuickWake/` to generate the Xcode project.

---

## WoL Troubleshooting Checklist

<details>
<summary><b>Expand: Magic packet was sent, but the target PC did not power on?</b></summary>

1. **BIOS / UEFI Settings (Most Common)**
   - Enable **Wake on LAN / Wake on PCI-E / Resume by PCI-E Device**.
   - **Disable ErP / Deep Sleep**: ErP cuts standby power to the NIC after shutdown, preventing WoL from working.
2. **Windows Fast Startup & NIC Power Management**
   - Go to **Control Panel → Power Options → Choose what the power buttons do** and **uncheck "Turn on fast startup"**.
   - In **Device Manager → Network Adapters → Ethernet NIC → Properties**:
     - **Advanced**: enable *Wake on Magic Packet* and *Shutdown Wake-On-Lan*.
     - **Power Management**: check *Allow this device to wake the computer* and *Only allow a magic packet to wake the computer*.
3. **Wired Ethernet Required**
   - Most motherboards only support WoL over **wired Ethernet (RJ45)**, not Wi-Fi. Verify the Ethernet link LED stays lit/blinking after shutdown.
4. **Docker Host Network Mode**
   - Always run the Docker container with `network_mode: host`; Docker bridge networking blocks Layer-2 LAN broadcasts.
5. **PC booted up, but Online Probe did not turn green?**
   - Make sure you entered the machine's unicast LAN IP (not `255.255.255.255`), and if its firewall drops default ports, set a custom **Probe Port** (e.g. `3389`, `22`, `80`) on that device card.

</details>

<details>
<summary><b>Integrations: Siri Shortcuts & Home Assistant</b></summary>

- **Apple Shortcuts ("Hey Siri, wake my PC")**: Add action **Get Contents of URL** → `https://your-server/api/wake` → Method `POST` → Header `X-API-Key: qw_your_key` → JSON body `{"mac": "AA:BB:CC:DD:EE:FF", "ip": "192.168.1.100"}`.
- **Home Assistant `configuration.yaml`**:
  ```yaml
  rest_command:
    wake_desktop:
      url: "http://192.168.1.10:8787/api/wake"
      method: POST
      headers:
        X-API-Key: "qw_your_key"
        Content-Type: "application/json"
      payload: '{"mac":"AA:BB:CC:DD:EE:FF","ip":"192.168.1.100"}'
  ```

</details>

---

## Running Tests

```bash
# Python server + Windows desktop tests (77 tests)
python -m unittest discover -s tests -p "test_*.py" -v

# WebUI core logic + QR tests (35 tests)
node --test tests/test_web_core.mjs
```

---

## License & Support

- Licensed under [CC BY-NC-SA 4.0](LICENSE) (Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International).
- Found an issue, want to share router/NIC compatibility tips, or willing to help test the iOS build? Please open an [Issue](https://github.com/dhc316/relax-WakeOnLan/issues) or submit a PR!
- If **Relax WakeOnLan** is useful to you, **thank you for giving it a Star ⭐!**
