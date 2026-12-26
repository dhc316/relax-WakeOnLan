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
