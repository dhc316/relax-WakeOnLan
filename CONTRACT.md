# QuickWake (轻醒) — Master Architecture & Engineering Contract

This document is the single source of truth between **Antigravity** (Architecture, Contracts, Visual Design, Frontend UI/UX) and **Codex** (100% of Backend, Core Business Logic, Networking, Storage, Packaging, and Tests).

---

## 1. Division of Ownership (Strict Boundary)

- **Antigravity owns (UI / Presentation / Docs / Build Config)**:
  - `CONTRACT.md`, `README.md`, `.codex-workflow-lock.json`
  - `web/index.html`, `web/styles.css`, `web/ui.js`, `web/assets/brand.svg`
  - `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/app/build.gradle.kts`, `android/app/proguard-rules.pro`, `android/app/src/main/AndroidManifest.xml`, `android/app/src/main/res/**`
  - `android/app/src/main/java/com/quickwake/app/ui/*.kt`
  - `ios/QuickWake/Info.plist`, `ios/QuickWake/UI/*.swift`
- **Codex owns 100% of (Backend / Logic / Network / Storage / Deploy / Tests)**:
  - `server/` (`__init__.py`, `config.py`, `models.py`, `storage.py`, `auth.py`, `wol.py`, `scanner.py`, `app.py`, `main.py`, `requirements.txt`)
  - `desktop/` (`__init__.py`, `windows_app.py`, `build_windows.py`)
  - `deploy/` (`Dockerfile`, `docker-compose.yml`, `quickwake.service`, `install-linux.sh`, `build-android.ps1`)
  - `web/core/` (`validators.js`, `api.js`, `store.js`)
  - `android/app/src/main/java/com/quickwake/app/core/` (`Models.kt`, `WolSender.kt`, `ServerApiClient.kt`, `LocalStorage.kt`, `AppViewModel.kt`)
  - `android/app/src/test/java/com/quickwake/app/core/` (Unit tests)
  - `ios/QuickWake/Core/` (`Models.swift`, `WolSender.swift`, `ServerApiClient.swift`, `LocalStorage.swift`, `AppViewModel.swift`) + `ios/QuickWake/project.yml`
  - `tests/` (Python `unittest` backend suite + Node `test_web_core.mjs`)

---

## 2. Backend HTTP REST API Contract (`server/`)

Runtime: Python 3.12+, FastAPI, Uvicorn, Pydantic v2, SQLite (via stdlib `sqlite3`).
Default bind: `0.0.0.0:8787` (configurable via env `WOL_HOST`, `WOL_PORT`, `WOL_DATA_DIR`, `WOL_PASSWORD`, `WOL_API_KEY`, `WOL_ALLOW_ORIGINS`, `WOL_TRUST_PROXY`).
Static WebUI: Mount `web/` at `/` with fallback to `web/index.html` for non-`/api/*` routes.

### 2.1 Error Envelope
All non-2xx API errors return:
```json
{
  "error": {
    "code": "UNAUTHORIZED | INVALID_MAC | INVALID_IP | NOT_FOUND | RATE_LIMITED | SETUP_ALREADY_DONE | INTERNAL_ERROR",
    "message": "Readable Chinese/English error message"
  }
}
```

### 2.2 Public Endpoints (No Auth Required)
1. `GET /api/health` -> `200`
   ```json
   {
     "status": "ok",
     "app": "QuickWake",
     "version": "1.0.0",
     "platform": "windows | linux | docker",
     "auth_required": true,
     "initialized": true,
     "hostname": "HOST-NAME",
     "lan_ips": ["192.168.1.10"],
     "port": 8787
   }
   ```
2. `POST /api/auth/setup` (only valid when `initialized == false`; returns `409 SETUP_ALREADY_DONE` if already initialized)
   - Request: `{"password": "string (>= 4 chars)"}`
   - Generates a cryptographically secure `api_key` prefixed `qw_` (32+ random hex/urlsafe chars), stores salted PBKDF2-HMAC-SHA256 password hash + API key hash & encrypted/local retrievable key for authenticated admin display.
   - Response `200`: `{"token": "<signed_session_token>", "api_key": "qw_...", "api_key_hint": "qw_****abcd", "expires_at": "ISO8601"}`
   - Note: If env `WOL_PASSWORD` or `WOL_API_KEY` is provided at startup, server initializes automatically (`initialized = true`).
3. `POST /api/auth/login`
   - Request: `{"password": "..."}` OR `{"api_key": "..."}`
   - Brute-force protection: max 10 failed attempts per client IP (respecting `X-Forwarded-For` when `WOL_TRUST_PROXY=true`) within 300s -> `429 RATE_LIMITED`.
   - Response `200`: `{"token": "<signed_session_token>", "api_key_hint": "qw_****abcd", "expires_at": "ISO8601"}`

### 2.3 Authenticated Endpoints
Accepts EITHER:
- `Authorization: Bearer <session_token_or_api_key>`
- `X-API-Key: <api_key>`

4. `GET /api/auth/me` -> `200`
   ```json
   {"authenticated": true, "auth_type": "session | api_key", "api_key_hint": "qw_****abcd"}
   ```
5. `POST /api/auth/rotate-key` -> `200`
   ```json
   {"api_key": "qw_new...", "api_key_hint": "qw_****wxyz"}
   ```
6. `POST /api/auth/password`
   - Request: `{"current_password": "...", "new_password": "..."}`
   - Response `200`: `{"ok": true}`
7. `POST /api/wake`
   - Request:
     ```json
     {
       "mac": "AA:BB:CC:DD:EE:FF",
       "ip": "192.168.1.255",
       "port": 9,
       "device_id": null,
       "device_name": "客厅主力机",
       "repeat": 3
     }
     ```
   - Rules:
     - Normalize MAC accepting `:`, `-`, `.`, or bare 12 hex digits -> uppercase `AA:BB:CC:DD:EE:FF`. Reject invalid MAC with `422 INVALID_MAC`.
     - Validate `port` in `1..65535` (default `9`), `repeat` in `1..10` (default `3`).
     - Construct standard 102-byte WoL magic packet: `b"\xff" * 6 + bytes.fromhex(clean_mac) * 16`.
     - Target IP logic (for reliable LAN wake):
       - If `ip` is provided and valid IPv4: send to `(ip, port)`. If `ip` is not `.255` and not `255.255.255.255`, also derive `/24` broadcast `<a.b.c>.255` and include `255.255.255.255`.
       - If `ip` is empty/null: send to `255.255.255.255` and derived `/24` broadcasts of detected LAN IPs.
       - Enable `SO_BROADCAST` on UDP socket. Deduplicate targets. Send `repeat` packets per target.
     - Persist a `WakeHistoryEntry` in SQLite; if `device_id` matches a saved device (or MAC matches), update `last_woken_at`.
   - Response `200`:
     ```json
     {
       "ok": true,
       "mac": "AA:BB:CC:DD:EE:FF",
       "targets_sent": ["192.168.1.255:9", "255.255.255.255:9"],
       "packets_sent": 6,
       "history_entry": {
         "id": "uuid",
         "device_id": "uuid | null",
         "device_name": "客厅主力机",
         "mac": "AA:BB:CC:DD:EE:FF",
         "ip": "192.168.1.255",
         "port": 9,
         "mode": "server",
         "success": true,
         "message": "已通过服务端发送 6 个魔术包",
         "timestamp": "ISO8601"
       }
     }
     ```
8. `GET /api/devices` -> `200`: `{"devices": [Device, ...]}`
   - `Device`:
     ```json
     {
       "id": "uuid",
       "name": "书房台式机",
       "mac": "AA:BB:CC:DD:EE:FF",
       "ip": "192.168.1.100",
       "port": 9,
       "note": "",
       "favorite": false,
       "created_at": "ISO8601",
       "updated_at": "ISO8601",
       "last_woken_at": "ISO8601 | null"
     }
     ```
9. `POST /api/devices`
   - Request: `{"name": "string", "mac": "string", "ip": "string", "port": 9, "note": "", "favorite": false}`
   - Response `201`: `{"device": Device}`
10. `PUT /api/devices/{device_id}`
    - Request: partial update of `name`, `mac`, `ip`, `port`, `note`, `favorite`
    - Response `200`: `{"device": Device}` (`404 NOT_FOUND` if missing)
11. `DELETE /api/devices/{device_id}`
    - Response `200`: `{"deleted": true, "id": "uuid"}` (`404 NOT_FOUND` if missing)
12. `GET /api/lan/devices?refresh=false` and `POST /api/lan/scan`
    - Parses OS ARP cache (`arp -a` on Windows; `/proc/net/arp` and/or `ip neigh` on Linux/Docker).
    - Filters out invalid/incomplete/multicast/broadcast MACs (`00:00:00:00:00:00`, `FF:FF:FF:FF:FF:FF`, multicast bit).
    - On `refresh=true` or `POST /api/lan/scan`: optionally runs a bounded fast async probe (<= 2.5s timeout, max 254 hosts in primary `/24`) to freshen ARP table, gracefully catching permission/container errors and returning `warning` string without failing the request.
    - Matches `saved_device_id` against stored devices by normalized MAC.
    - Response `200`:
      ```json
      {
        "devices": [
          {
            "ip": "192.168.1.50",
            "mac": "AA:BB:CC:DD:EE:FF",
            "hostname": "DESKTOP-HOME",
            "online": true,
            "interface": "eth0",
            "source": "arp",
            "last_seen": "ISO8601",
            "saved_device_id": "uuid | null"
          }
        ],
        "scanned_at": "ISO8601",
        "warning": null
      }
      ```
13. `GET /api/history?limit=50` -> `200`: `{"history": [WakeHistoryEntry, ...]}`
14. `DELETE /api/history` -> `200`: `{"cleared": true}`
15. `GET /api/server/info` -> `200`
    ```json
    {
      "hostname": "MY-PC",
      "platform": "windows | linux | docker",
      "host": "0.0.0.0",
      "port": 8787,
      "lan_urls": ["http://192.168.1.10:8787"],
      "api_key": "qw_...",
      "default_broadcast": "255.255.255.255",
      "default_port": 9,
      "default_repeat": 3
    }
    ```
16. `PUT /api/server/settings`
    - Request: `{"default_broadcast": "255.255.255.255", "default_port": 9, "default_repeat": 3}`
    - Response `200`: `{"ok": true, "default_broadcast": "...", "default_port": 9, "default_repeat": 3}`

---

## 3. WebUI Core Logic Contract (`web/core/`)

`web/index.html` loads scripts in exact order:
```html
<script src="/core/validators.js"></script>
<script src="/core/api.js"></script>
<script src="/core/store.js"></script>
<script src="/ui.js"></script>
```
Zero external bundler required; files MUST work both in browser (`window.QuickWakeCore`, `window.QuickWakeValidators`, `window.QuickWakeApi`) and in Node ESM/CJS tests (`typeof module !== 'undefined'` or dual export pattern).

### 3.1 `window.QuickWakeValidators` (`web/core/validators.js`)
- `normalizeMac(raw: string): string` — returns uppercase `AA:BB:CC:DD:EE:FF` or `""` if invalid.
- `formatMacInput(raw: string): string` — live-formats partial user typing into `AA:BB:CC...` uppercase hex pairs.
- `isValidMac(raw: string): boolean`
- `isValidIpv4(raw: string): boolean` — empty string allowed when optional; non-empty must be valid IPv4.
- `parsePort(raw: string | number, fallback = 9): number` — clamped/validated `1..65535`.

### 3.2 `window.QuickWakeCore` (`web/core/store.js`)
Reactive state controller consumed by `web/ui.js`:
- `subscribe(listener: (state) => void): () => void`
- `getState(): WebAppState`
  ```ts
  interface WebAppState {
    ready: boolean;
    health: HealthInfo | null;
    authenticated: boolean;
    needsSetup: boolean;
    authError: string | null;
    serverInfo: ServerInfo | null;

    // Mode: 'local' (this server's LAN) or 'remote' (connected remote QuickWake server via FRP/IP)
    mode: "local" | "remote";
    servers: ServerProfile[];          // saved remote server profiles in localStorage
    activeServerId: string | null;

    // Current hero editor fields
    selectedDeviceId: string | null;
    draftName: string;
    draftMac: string;
    draftIp: string;
    draftPort: number;
    draftNote: string;

    // Collections
    savedDevices: Device[];
    lanDevices: LanDevice[];
    history: WakeHistoryEntry[];
    lanWarning: string | null;

    // Transient UI status
    wakeStatus: "idle" | "sending" | "success" | "error";
    wakeMessage: string;
    scanningLan: boolean;
    loading: boolean;
    toast: { id: number; text: string; kind: "info" | "success" | "error" } | null;
  }
  ```
- Methods on `window.QuickWakeCore`:
  - `init(): Promise<void>`
  - `setupPassword(password: string): Promise<boolean>`
  - `login({ password?, apiKey? }): Promise<boolean>`
  - `logout(): void`
  - `setMode(mode: "local" | "remote"): Promise<void>`
  - `setDraft(patch: { name?, mac?, ip?, port?, note?, selectedDeviceId? }): void`
  - `selectDevice(device: Device): void`
  - `selectLanDevice(lanDevice: LanDevice): void`
  - `newBlankDevice(): void`
  - `saveCurrentDevice(): Promise<Device | null>`
  - `renameDevice(deviceId: string, newName: string): Promise<Device | null>`
  - `deleteDevice(deviceId: string): Promise<boolean>`
  - `wakeCurrent(): Promise<boolean>`
  - `wakeDevice(device: { id?, name, mac, ip, port }): Promise<boolean>`
  - `refreshAll(): Promise<void>`
  - `scanLan(): Promise<void>`
  - `clearHistory(): Promise<void>`
  - `saveRemoteServer(profile: { id?, name, url, apiKey }): Promise<ServerProfile>`
  - `deleteRemoteServer(id: string): void`
  - `selectRemoteServer(id: string): Promise<void>`
  - `testRemoteServer(url: string, apiKey: string): Promise<{ ok: boolean; message: string; hostname?: string }>`
  - `rotateApiKey(): Promise<string | null>`
  - `updatePassword(currentPassword: string, newPassword: string): Promise<boolean>`
  - `updateServerSettings(settings: { default_broadcast, default_port, default_repeat }): Promise<boolean>`
  - `dismissToast(): void`

---

## 4. Android Core Logic Contract (`android/app/src/main/java/com/quickwake/app/core/`)

Package: `com.quickwake.app.core`
Dependencies already cached in local Gradle repo: Kotlin 2.1.20, Coroutines 1.10.1, OkHttp 4.12.0, Lifecycle ViewModel 2.8.7, AndroidX Compose BOM 2025.03.01, `org.json`.

### 4.1 Models (`Models.kt`)
```kotlin
package com.quickwake.app.core

enum class WakeMode { DIRECT, SERVER }
enum class WakeVisualState { IDLE, SENDING, SUCCESS, ERROR }
enum class DrawerTab { SAVED, SERVER_ONLINE, HISTORY }

data class SavedDevice(
    val id: String,
    val name: String,
    val mac: String,
    val ip: String = "255.255.255.255",
    val port: Int = 9,
    val note: String = "",
    val favorite: Boolean = false,
    val lastWokenAt: Long? = null,
    val source: String = "local" // "local" or "server"
)

data class ServerProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val lastHostname: String = "",
    val lastConnectedOk: Boolean? = null
)

data class OnlineLanDevice(
    val ip: String,
    val mac: String,
    val hostname: String,
    val online: Boolean = true,
    val lastSeen: String = "",
    val savedDeviceId: String? = null
)

data class WakeHistoryItem(
    val id: String,
    val deviceName: String,
    val mac: String,
    val ip: String,
    val port: Int,
    val mode: WakeMode,
    val serverName: String? = null,
    val success: Boolean,
    val message: String,
    val timestampMs: Long
)

data class DirectWolSettings(
    val defaultBroadcast: String = "255.255.255.255",
    val defaultPort: Int = 9,
    val repeatCount: Int = 3
)

data class AppUiState(
    val mode: WakeMode = WakeMode.DIRECT,
    val selectedDeviceId: String? = null,
    val draftName: String = "",
    val draftMac: String = "",
    val draftIp: String = "255.255.255.255",
    val draftPort: String = "9",
    val savedDevices: List<SavedDevice> = emptyList(),
    val serverDevices: List<SavedDevice> = emptyList(),
    val onlineLanDevices: List<OnlineLanDevice> = emptyList(),
    val history: List<WakeHistoryItem> = emptyList(),
    val servers: List<ServerProfile> = emptyList(),
    val activeServerId: String? = null,
    val directSettings: DirectWolSettings = DirectWolSettings(),
    val wakeState: WakeVisualState = WakeVisualState.IDLE,
    val wakeStatusText: String = "点击一键唤醒",
    val isRefreshingServer: Boolean = false,
    val isScanningLan: Boolean = false,
    val serverStatusText: String = "未连接服务端",
    val serverConnected: Boolean = false,
    val toastMessage: String? = null
) {
    val activeServer: ServerProfile?
        get() = servers.firstOrNull { it.id == activeServerId } ?: servers.firstOrNull()
}
```

### 4.2 `WolSender.kt`
- `object MacUtils`:
  - `fun normalize(raw: String): String?`
  - `fun formatInput(raw: String): String`
  - `fun isValid(raw: String): Boolean`
  - `fun isValidIpv4(raw: String): Boolean`
  - `fun buildMagicPacket(mac: String): ByteArray` (exact 102 bytes: 6x `0xFF` + 16x 6-byte MAC)
- `class WolSender`:
  - `suspend fun sendDirect(mac: String, targetIp: String, port: Int = 9, repeat: Int = 3): Result<List<String>>`
    - Sends UDP broadcast packet via `DatagramSocket` with `broadcast = true` on `Dispatchers.IO`.
    - Supports specific target IP, derived `/24` broadcast, and `255.255.255.255`.

### 4.3 `ServerApiClient.kt`
- Uses OkHttp 4.12.0 + `org.json` on `Dispatchers.IO`.
- `suspend fun testConnection(baseUrl: String, apiKey: String): Result<String>` (returns hostname)
- `suspend fun fetchDevices(server: ServerProfile): Result<List<SavedDevice>>`
- `suspend fun saveDevice(server: ServerProfile, device: SavedDevice): Result<SavedDevice>`
- `suspend fun deleteDevice(server: ServerProfile, deviceId: String): Result<Unit>`
- `suspend fun fetchOnlineLanDevices(server: ServerProfile, refresh: Boolean = false): Result<List<OnlineLanDevice>>`
- `suspend fun fetchHistory(server: ServerProfile): Result<List<WakeHistoryItem>>`
- `suspend fun wakeRemote(server: ServerProfile, mac: String, ip: String, port: Int, deviceId: String?, deviceName: String): Result<String>`

### 4.4 `AppViewModel.kt`
`class AppViewModel(application: Application) : AndroidViewModel(application)`
Exposes:
- `val uiState: StateFlow<AppUiState>`
- `fun setMode(mode: WakeMode)`
- `fun updateDraftName(value: String)`
- `fun updateDraftMac(value: String)`
- `fun updateDraftIp(value: String)`
- `fun updateDraftPort(value: String)`
- `fun selectSavedDevice(device: SavedDevice)`
- `fun selectOnlineDevice(device: OnlineLanDevice)`
- `fun createNewBlankDraft()`
- `fun saveCurrentDraft()`
- `fun renameSavedDevice(deviceId: String, newName: String)`
- `fun deleteSavedDevice(deviceId: String)`
- `fun wakeCurrentTarget()`
- `fun wakeSpecific(name: String, mac: String, ip: String, port: Int, deviceId: String? = null)`
- `fun clearHistory()`
- `fun upsertServer(id: String?, name: String, baseUrl: String, apiKey: String)`
- `fun deleteServer(id: String)`
- `fun selectServer(id: String)`
- `fun testServer(baseUrl: String, apiKey: String, onResult: (Boolean, String) -> Unit)`
- `fun refreshServerData(scanLan: Boolean = false)`
- `fun updateDirectSettings(broadcast: String, port: Int, repeat: Int)`
- `fun clearToast()`

---

## 5. iOS Core Logic Contract (`ios/QuickWake/Core/`)

Swift 5.9+, SwiftUI, `Network.framework` (`NWConnection` UDP), `URLSession`, `UserDefaults` JSON persistence.
Exposes `final class AppViewModel: ObservableObject` with `@Published` properties matching Android's `AppUiState` semantics:
- `mode: WakeMode` (`.direct`, `.server`)
- `selectedDeviceId: String?`
- `draftName`, `draftMac`, `draftIp`, `draftPort`
- `savedDevices: [SavedDevice]`, `serverDevices: [SavedDevice]`, `onlineLanDevices: [OnlineLanDevice]`, `history: [WakeHistoryItem]`, `servers: [ServerProfile]`, `activeServerId: String?`
- `directSettings: DirectWolSettings`
- `wakeState: WakeVisualState` (`.idle`, `.sending`, `.success`, `.error`), `wakeStatusText: String`
- `isRefreshingServer: Bool`, `isScanningLan: Bool`, `serverConnected: Bool`, `serverStatusText: String`, `toastMessage: String?`
- Same action methods: `setMode`, `selectSavedDevice`, `selectOnlineDevice`, `createNewBlankDraft`, `saveCurrentDraft`, `renameSavedDevice`, `deleteSavedDevice`, `wakeCurrentTarget`, `wakeSpecific`, `clearHistory`, `upsertServer`, `deleteServer`, `selectServer`, `testServer`, `refreshServerData`, `updateDirectSettings`, `clearToast`.

---

## 6. Windows Desktop & Deployment Contract (`desktop/`, `deploy/`)

- `desktop/windows_app.py`:
  - Starts the FastAPI `server.app` on a local/LAN port (`0.0.0.0:8787` by default, configurable via CLI/env) in a daemon background thread via `uvicorn`.
  - Waits for `/api/health` readiness, then opens a crisp native Windows desktop window (`pywebview.create_window("轻醒 QuickWake", f"http://127.0.0.1:{port}", width=1080, height=760, min_size=(420, 660))`).
  - Supports `--headless` flag (server-only mode) and `--port` / `--host` CLI options.
  - Exposes a clean JS bridge (`window.pywebview.api`) if needed, while remaining 100% functional as a standard WebUI from any browser on LAN or via FRP.
- `desktop/build_windows.py`: PyInstaller packaging script bundling `server/`, `desktop/`, and `web/` static files into a standalone Windows executable.
- `deploy/Dockerfile` & `deploy/docker-compose.yml`:
  - Lean `python:3.12-slim` image, `network_mode: host` (recommended for real LAN WoL broadcast & ARP discovery), `/data` volume for SQLite persistence, env vars `WOL_PORT`, `WOL_PASSWORD`, `WOL_API_KEY`, `WOL_TRUST_PROXY`.
- `deploy/quickwake.service` & `deploy/install-linux.sh`: clean Linux deployment.
- `deploy/build-android.ps1`: reuses `08_LLM翻译App\.local` Android SDK & Gradle 8.11.1 cache to run `assembleDebug` and `testDebugUnitTest` cleanly.

---

## 7. Verification Commands

Codex MUST run and pass these exact verification commands for its respective tasks:
1. Python Backend Suite:
   `python -m unittest discover -s tests -p "test_*.py" -v`
2. Web Core Logic Suite:
   `node --test tests/test_web_core.mjs`
3. Android Unit Tests & Debug APK Build:
   `powershell -ExecutionPolicy Bypass -File deploy/build-android.ps1 -Tasks testDebugUnitTest,assembleDebug`
4. Server Smoke Check:
   Import & test FastAPI `TestClient` against all endpoints including `/api/health`, `/api/auth/setup`, `/api/auth/login`, `/api/wake`, `/api/devices`, `/api/lan/devices`, `/api/history`, `/api/server/info`, and static `/` WebUI delivery.

---

## 8. v1.1.0 Contract Extensions (Hardening, Multi-NIC WoL, Host Probe, Windows Tray)

### 8.1 First-Run Setup Guard (`server/auth.py`, `server/config.py`, `server/app.py`)
- New env var `WOL_ALLOW_REMOTE_SETUP` (default `false`).
- `GET /api/health` adds `"setup_local_only": bool` (`not config.allow_remote_setup`).
- `POST /api/auth/setup`: unless `WOL_ALLOW_REMOTE_SETUP=true`, reject non-local/non-private client IPs (determined via trusted-proxy-aware `client_ip`) with HTTP `403` `{"error": {"code": "SETUP_LOCAL_ONLY", "message": "Initial password setup is only allowed from localhost or LAN unless WOL_ALLOW_REMOTE_SETUP=true"}}`.
  - Allowed local/LAN IPs: loopback (`127.0.0.0/8`, `::1`), RFC1918 private IPv4 (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), link-local (`169.254.0.0/16`, `fe80::/10`), and ULA IPv6 (`fc00::/7`), plus `"testclient"` in Starlette TestClient.

### 8.2 Multi-NIC Accurate Subnet Broadcast (`server/config.py`, `server/wol.py`)
- Discover real active local IPv4 interfaces with their actual subnet mask and directed broadcast address:
  - `get_lan_interfaces() -> list[LanInterface]` where `LanInterface(name: str, ip: str, netmask: str, broadcast: str)`.
  - Exclude loopback (`127.0.0.0/8`), link-local (`169.254.0.0/16`), CGNAT/benchmark/TUN ranges (`198.18.0.0/15`, `100.64.0.0/10` unless no other private NIC exists), and virtual/VPN adapter names when physical LAN adapters exist.
  - On Windows: parse `ipconfig` / Win32 adapter table with real netmask; on Linux: `SIOCGIFADDR` + `SIOCGIFNETMASK` + `SIOCGIFBRDADDR` via `fcntl.ioctl`.
- In `server/wol.py`:
  - Derive broadcast using real interface subnet mask when target IP falls inside a known local interface subnet (no longer assuming `/24` blindly; fall back to `/24` only for unknown subnets).
  - Bind UDP socket per active physical LAN interface `(iface.ip, 0)` when sending broadcast packets so VPN/Clash/Docker virtual default routes do not swallow WoL packets, plus default unbound send for explicit unicast/global broadcast.

### 8.3 Host Online Reachability Probe (`server/probe.py`, `server/app.py`)
- Pure stdlib TCP reachability probe (`asyncio.open_connection` across candidate ports `[445, 3389, 135, 22, 80, 443]` or custom `ports`):
  - **Connected** OR **TCP RST (`ConnectionRefusedError` / `ECONNREFUSED`)** => `online: true` (host OS network stack responded!).
  - Timeout / `HostUnreachable` / `NetworkUnreachable` across all ports => `online: false`.
  - Reject broadcast/multicast/unspecified/loopback? Allow valid non-broadcast IPv4 unicast (`not ip.is_multicast`, not `.255` / `255.255.255.255`); for broadcast IP return `{"ip": ip, "online": false, "checked": false, "reason": "broadcast_address"}`.
- Endpoints (Authenticated):
  - `POST /api/probe`
    - Request: `{"ip": "192.168.1.108", "ports": [445, 3389, 135, 22, 80, 443], "timeout": 1.2}` (`ports` & `timeout` optional, timeout clamped `0.2..5.0`).
    - Response `200`: `{"ip": "192.168.1.108", "online": true, "checked": true, "latency_ms": 12, "method": "tcp_connect | tcp_rst | timeout | broadcast_address"}`
  - `GET /api/devices/status`
    - Concurrently probes all saved devices with valid unicast IPs (bounded concurrency, <= 2.5s total).
    - Response `200`: `{"statuses": {"<device_id>": {"online": true, "checked": true, "latency_ms": 12, "method": "tcp_rst"}}, "checked_at": "ISO8601"}`

### 8.4 Windows System Tray & Auto-Start (`desktop/tray.py`, `desktop/windows_app.py`)
- Zero third-party dependency Win32 tray controller (`desktop/tray.py`) using stdlib `ctypes` (`Shell_NotifyIconW`, `CreatePopupMenu`, `TrackPopupMenu`) + `winreg` (`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`, value `"RelaxWakeOnLan"`).
- Window close behavior in `desktop/windows_app.py`:
  - Unless `--no-tray` or `--headless` is passed, closing the `pywebview` window hides it to the system tray while the embedded server keeps running in the background (`on_closing` returns `False` and calls `window.hide()`).
  - Tray menu items: Open Window (`显示主窗口`), Open in Browser (`浏览器打开 WebUI`), Auto-Start on Login toggle (`开机自启`), Quit (`彻底退出` — destroys window and shuts down embedded server cleanly).
  - CLI flags: `--headless`, `--no-tray`, `--start-minimized`.
- `DesktopBridge` adds `get_autostart() -> bool` and `set_autostart(enabled: bool) -> bool`.

### 8.5 Frontend Core State Extensions (`web/core/`, `android/.../core/`, `ios/.../Core/`)
- **WebUI Core (`web/core/store.js` & `api.js`)**:
  - `api.probeHost(ip, ports?, timeout?)`, `api.getDeviceStatuses()`.
  - `state.deviceStatuses`: `Record<string, { online: boolean, checked: boolean, latency_ms?: number }>`
  - `state.wakeProbeState`: `"idle" | "waiting" | "online" | "timeout"`
  - `refreshDeviceStatuses(): Promise<void>`
  - `cancelWakeProbe(): void`
  - After a successful wake targeting a unicast IP (non-`.255`), automatically poll `probeHost` every 3s (up to 15 attempts = 45s); on `online: true`, set `wakeProbeState = "online"` and `wakeStatus = "success"` with message `"主机已上线"`!
- **Android & iOS Core**:
  - `ServerApiClient`: `probeHost(server, ip)` and `fetchDeviceStatuses(server)` + local direct TCP probe helper `HostProber.probe(ip)` for `DIRECT` mode!
  - `AppUiState` / `AppViewModel`:
    - `deviceStatuses: Map<String, Boolean>` (`[String: Bool]` on iOS)
    - `isWaitingOnline: Boolean` (`Bool`)
    - `hostConfirmedOnline: Boolean` (`Bool`)
    - `refreshDeviceStatuses()` & automatic post-wake online polling (every 3s up to 45s for unicast IPs, cancelled on new wake / mode switch)!

---

## 9. v1.2.0 Contract Extensions (QR Pairing, Android Widget/Tile, CI/CD + Multi-Arch Docker, Release Signing, LAN Reachability & Probe Port, Schedules, CC BY-NC-SA 4.0 License)

### 9.1 Per-Device Custom `probe_port` & LAN Reachability (`server/models.py`, `server/storage.py`, `server/probe.py`, `server/scanner.py`, `server/app.py`)
- **Device `probe_port`**:
  - SQLite `devices` table auto-migrates on startup: if `probe_port` column does not exist (`PRAGMA table_info(devices)`), run `ALTER TABLE devices ADD COLUMN probe_port INTEGER`.
  - `DeviceCreate`: adds `probe_port: Port | None = None`.
  - `DeviceUpdate`: adds `probe_port: Port | None = None`. Explicit `null` MUST be allowed ONLY for `probe_port` (so users can clear a custom port back to auto-probe); other fields continue rejecting explicit `null`.
  - `Device` response dict includes `"probe_port": int | null`.
  - `probe.probe_devices(devices, ...)`: if a device defines `probe_port` (non-null `1..65535`), probe `[device["probe_port"]]` first (specifically `ports=[device["probe_port"], *DEFAULT_PROBE_PORTS]`).
- **LAN Scan Reachability Distinction**:
  - `parse_ip_neigh` captures ARP neighbor state (`REACHABLE` -> `arp_state="reachable"`, `STALE`/`DELAY`/`PROBE`/`PERMANENT` -> `arp_state="stale"`). Windows `arp -a` and `/proc/net/arp` set `arp_state="arp_cache"`.
  - Each LAN device entry in `GET /api/lan/devices` and `POST /api/lan/scan` adds:
    - `"reachability": "confirmed" | "arp_cache"`
    - `"arp_state": "reachable" | "stale" | "arp_cache"`
    - Keep `"online": true` for backward compatibility with v1.0/v1.1 clients and tests.
  - When `refresh=True`, after reading neighbors, run a bounded concurrent TCP reachability probe (`timeout=0.35`, overall cap `<= 1.0s`, up to 64 neighbors) via `probe.probe_host`: if `arp_state == "reachable"` OR `probe_host` returns `online: true`, set `reachability = "confirmed"`, otherwise `"arp_cache"`. When `refresh=False`, `arp_state == "reachable"` -> `"confirmed"`, else `"arp_cache"` (no extra network probe).

### 9.2 Server-Side Scheduled Wake / Cron (`server/scheduler.py`, `server/storage.py`, `server/models.py`, `server/app.py`)
- Pure-stdlib 5-field cron parser (`minute hour day_of_month month day_of_week`) supporting `*`, `*/step`, `a-b`, `a-b/step`, comma lists, and `dow` `0` or `7` = Sunday (POSIX Sunday=0..Saturday=6). Reject invalid expressions with `ValueError` (HTTP `422` via FastAPI validation).
- SQLite `schedules` table:
  ```sql
  CREATE TABLE IF NOT EXISTS schedules (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      device_id TEXT,
      mac TEXT NOT NULL,
      ip TEXT NOT NULL,
      port INTEGER NOT NULL,
      cron TEXT NOT NULL,
      enabled INTEGER NOT NULL,
      last_run_at TEXT,
      last_status TEXT,
      last_message TEXT,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL
  );
  ```
- `Schedule` response object:
  ```json
  {
    "id": "uuid",
    "name": "工作日早上开机",
    "device_id": "uuid | null",
    "mac": "AA:BB:CC:DD:EE:FF",
    "ip": "192.168.1.100",
    "port": 9,
    "cron": "30 8 * * 1-5",
    "enabled": true,
    "next_run_at": "ISO8601 | null",
    "last_run_at": "ISO8601 | null",
    "last_status": "ok | error | null",
    "last_message": "string | null",
    "created_at": "ISO8601",
    "updated_at": "ISO8601"
  }
  ```
- Endpoints (all Authenticated under `/api`):
  - `GET /api/schedules` -> `200`: `{"schedules": [Schedule, ...]}`
  - `POST /api/schedules` -> `201`: `{"schedule": Schedule}`
  - `PUT /api/schedules/{schedule_id}` -> `200`: `{"schedule": Schedule}` (`404 NOT_FOUND` if missing)
  - `DELETE /api/schedules/{schedule_id}` -> `200`: `{"deleted": true, "id": "uuid"}` (`404 NOT_FOUND` if missing)
  - `POST /api/schedules/{schedule_id}/run` -> `200`: executes immediate wake, records wake history, updates `last_run_at`/`last_status`/`last_message`, returns `{"ok": true, "schedule": Schedule, "packets_sent": int}`
- Background `WakeScheduler` started/stopped in FastAPI `lifespan` (ticks every 15s, deduplicates per `(schedule_id, YYYY-MM-DD HH:MM)` minute bucket in local timezone so it fires at most once per scheduled minute).
- Bump `server/__init__.py` `__version__ = "1.2.0"`.

### 9.3 QR Pairing Payload & Zero-Dep QR Generator (`web/core/qr.js`, `web/core/validators.js`, `android/.../core/PairingParser.kt`, `ios/.../Core/`)
- Canonical pairing URI format:
  `relaxwol://pair?url=<percent-encoded-base-url>&key=<percent-encoded-api-key>&name=<percent-encoded-name>`
- Parser also accepts JSON payload `{"url": "http://...", "api_key": "qw_...", "name": "..."}` (or `"key"` alias).
- Validation: `url` must be valid `http://` or `https://` without credentials/query/fragment; `key` must be non-empty printable ASCII.
- `web/core/qr.js`: zero-dependency pure-JS QR Code encoder (`window.QuickWakeQr` / CommonJS) supporting Byte mode Versions 1–10 with Error Correction Level M, returning `{ size, modules }` and `toSvg(text, { margin, dark, light }) -> string`.
- `web/core/store.js`: adds `draftProbePort`, `schedules`, `createSchedule`, `updateSchedule`, `toggleSchedule`, `deleteSchedule`, `runSchedule`, `importPairingPayload(raw)`.

### 9.4 Android AppWidget, Quick Settings Tile & Release Signing (`android/.../core/`, `deploy/build-android.ps1`)
- `PairingParser.kt`: parses `relaxwol://pair?...` and JSON pairing payloads into `PairingPayload(baseUrl, apiKey, name)`.
- `WakeExecutor.kt`: shared coroutine helper that wakes a `SavedDevice` (either direct WoL via `WolSender` or remote via `ServerApiClient` using the matching `ServerProfile`), updates `LocalStorage` history, and returns `Result<String>`.
- `QuickWakeWidgetProvider.kt`: `AppWidgetProvider` with `ACTION_WIDGET_WAKE = "com.quickwake.app.ACTION_WIDGET_WAKE"`, uses `R.layout.widget_quick_wake`, `R.id.widget_title`, `R.id.widget_subtitle`, `R.id.widget_status`, `R.id.widget_wake_btn`; displays the pinned device (`pinnedWidgetDeviceId`, falling back to favorite or first saved/server device) and wakes it in one tap via `goAsync()`.
- `QuickWakeTileService.kt`: `TileService` (`@RequiresApi(Build.VERSION_CODES.N)`) displaying target device name on Quick Settings tile and triggering `WakeExecutor` on click.
- `AppViewModel.kt`: adds `updateDraftProbePort`, `importPairingPayload(raw: String): Boolean`, `pinDeviceForQuickAction(deviceId: String?)`, `createSchedule`, `toggleSchedule`, `deleteSchedule`, `runSchedule`; uses `device.probePort` when probing in `DIRECT` mode.
- `deploy/build-android.ps1`: supports `-Tasks` as before and optional `-GenerateKeystore` helper; Release signing reads `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` env vars in `android/app/build.gradle.kts`.

### 9.5 CI/CD, Multi-Arch Docker & iOS Entitlements (`.github/workflows/`, `deploy/`, `ios/`)
- `.github/workflows/ci.yml`: runs Python `unittest`, Node `test_web_core.mjs`, Android `testDebugUnitTest` + `assembleDebug`, and Docker build check on push/PR.
- `.github/workflows/release.yml`: on tag `v*` (or manual dispatch), builds & pushes multi-arch (`linux/amd64,linux/arm64`) image to `ghcr.io/${{ github.repository_owner }}/relax-wakeonlan`, builds Windows zip + Linux/Docker tarball + Android APK (signed Release when keystore secrets exist, else Debug), computes `SHA256SUMS.txt`, and publishes GitHub Release.
- `deploy/Dockerfile`: multi-arch safe `python:3.12-slim` with OCI source label and `HEALTHCHECK`.
- `ios/QuickWake/QuickWake.entitlements`: `com.apple.developer.networking.multicast = true`, referenced in `ios/QuickWake/project.yml`.

---

## 10. v1.3.0 Contract Extensions (CI Cross-Platform Fixes, Timezone, Manual Run, Reverse DNS, Backup/Restore, Batch Wake, Bilingual Widget/Tile, PWA)

### 10.1 Cross-Platform CI & Scheduler Reliability (`desktop/tray.py`, `server/scheduler.py`, `deploy/Dockerfile`, `deploy/docker-compose.yml`, `.github/workflows/ci.yml`)
- `desktop/tray.py`: guard Win32 `ctypes.WINFUNCTYPE` / `_NOTIFYICONDATAW` / `_WNDCLASSW` under `if sys.platform == "win32":` so importing `desktop.tray` and `desktop.windows_app` works cleanly on Linux/macOS (returning safe no-ops for tray & autostart on non-Windows).
- `server/scheduler.py`: `run_schedule_now(schedule_id)` MUST execute immediately even if the schedule already ran in the current minute (`manual=True` bypasses the automatic minute-bucket dedup check while still recording history & updating `last_run_at`/`last_status`/`last_message`). `tick_once()` continues deduplicating strictly per minute bucket!
- `deploy/Dockerfile`: install `tzdata` and set default `ENV TZ=Asia/Shanghai`; document `TZ` env override in `deploy/docker-compose.yml`.
- `.github/workflows/ci.yml`: upgrade `setup-node` to `22` (and make `tests/test_web_core.mjs` avoid Node-22-only `Promise.withResolvers()` via a portable helper so it passes on both Node 20 and Node 22+).

### 10.2 Server Clock Info, Reverse Hostname Discovery, Backup/Restore & Batch Wake (`server/`)
- `GET /api/server/info`: adds `"server_time": ISO8601` (local timezone aware) and `"timezone": str` (e.g. `"CST"` / `"UTC"`).
- `server/scanner.py`: when `refresh=True`, after reading neighbors, run a bounded concurrent `socket.gethostbyaddr` reverse lookup (up to 32 neighbors, capped at `<= 0.6s` total) to populate `hostname` where available (silently ignoring lookup failures/timeouts).
- **Backup Export / Import (Authenticated)**:
  - `GET /api/backup` -> `200`:
    ```json
    {
      "version": "1.3.0",
      "exported_at": "ISO8601",
      "devices": [Device, ...],
      "schedules": [Schedule, ...],
      "settings": {"default_broadcast": "...", "default_port": 9, "default_repeat": 3}
    }
    ```
    (NEVER exports `password_hash`, `api_key`, or `hmac_secret`!)
  - `POST /api/backup/import`:
    - Request: `{"devices": [...], "schedules": [...], "settings": {...}}` (all optional; validated strictly).
    - Upserts devices by normalized MAC (updates existing or inserts new), upserts schedules by `(name, mac, cron)`, updates settings if provided.
    - Response `200`: `{"ok": true, "devices_imported": int, "schedules_imported": int, "settings_updated": bool}`
- **Batch / Group Wake (Authenticated)**:
  - `POST /api/wake/batch`:
    - Request: `{"device_ids": ["id1", "id2"], "delay_ms": 0}` (`device_ids`: 1..32 strings; `delay_ms`: `0..10000`, default `0`).
    - Wakes each existing saved device (optionally sleeping `delay_ms` between devices), records wake history for each, and returns:
      `{"ok": true, "total": int, "succeeded": int, "failed": int, "results": [{"device_id": "...", "name": "...", "mac": "...", "ok": true, "packets_sent": int, "message": "..."}]}`
- Bump `server/__init__.py` `__version__ = "1.3.0"`.

### 10.3 WebUI Core Extensions (`web/core/api.js`, `web/core/store.js`, `tests/test_web_core.mjs`)
- `api.js`: add `exportBackup()`, `importBackup(payload)`, `wakeBatch(deviceIds, delayMs = 0)`.
- `store.js`: add `exportBackup()`, `importBackup(payload)` (refreshes devices/schedules/settings on success), and `wakeAllSaved(delayMs = 0)` / `wakeBatch(deviceIds, delayMs = 0)`.

### 10.4 Android Bilingual Widget & Tile (`android/.../core/QuickWakeWidgetProvider.kt`, `QuickWakeTileService.kt`)
- Read saved UI language preference from `SharedPreferences("relax_wol_ui_prefs", MODE_PRIVATE)` key `"app_language"` (`"auto" | "zh" | "en"`, falling back to `Locale.getDefault()`) and localize all Widget & Quick Settings Tile labels/statuses cleanly in English or Simplified Chinese.



