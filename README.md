# 轻醒 QuickWake

跨平台 Wake-on-LAN (WoL) 远程与局域网唤醒套件，采用极简柔和雾感扁平设计，统一覆盖 **Windows 桌面端 + WebUI**、**Linux 服务端 + WebUI**、**Docker 部署**、**Android 原生客户端** 与 **iOS SwiftUI 客户端**。

## 核心特性

- **双模式唤醒**
  - **直接 WoL**：移动端在局域网 Wi-Fi 下直接发送 UDP 魔术包（Magic Packet），零依赖即点即醒。
  - **服务端中继（支持 FRP / 公网 IP）**：外网环境下客户端携带鉴权密钥连接内网服务端，由服务端在内网广播唤醒目标电脑，安全稳定。
- **简单安全的鉴权**：支持管理员密码登录（HMAC-SHA256 会话令牌）、永久 API Key（`X-API-Key` / `Bearer`）、登录防爆破限流、以及反向代理 / FRP `X-Forwarded-For` 适配。
- **内网设备与管理**：支持服务端局域网在线设备扫描（ARP + 轻量探测）、已保存设备重命名与管理、唤醒历史记录回溯与一键重试。
- **统一视觉体验**：参考「轻松翻译」柔和雾感渐变底色（`#E0E8FC → #EEF0FA → #F4F1FA`）、纯白悬浮圆角卡片、靛蓝主色（`#526BC0`）与居中大号圆形开机按钮。

## 快速开始

### 1. Windows 桌面端（同时开启 WebUI 与服务端）
```powershell
python -m desktop.windows_app
```
启动后会弹出原生桌面窗口，同时在 `http://0.0.0.0:8787` 提供 WebUI 与中继 API（可直接通过 FRP 映射 8787 端口供外网手机连接）。

### 2. Linux 服务端（WebUI + API）
```bash
pip install -r server/requirements.txt
WOL_PASSWORD="your-strong-password" python3 -m server.main
```
或使用 `deploy/install-linux.sh` 与 `deploy/quickwake.service` 注册为系统服务。

### 3. Docker 部署（推荐 host 网络以支持内网广播与 ARP）
```bash
cd deploy
WOL_PASSWORD="your-strong-password" docker compose up -d --build
```

### 4. Android 客户端构建
```powershell
powershell -ExecutionPolicy Bypass -File deploy/build-android.ps1 -Tasks testDebugUnitTest,assembleDebug
```
编译产物位于 `android/app/build/outputs/apk/debug/app-debug.apk`。

### 5. iOS 客户端
源代码位于 `ios/QuickWake/`（SwiftUI + `Network.framework` UDP WoL + 服务端中继），可在 macOS 上使用 XcodeGen (`project.yml`) 或直接导入 Xcode 编译。

## FRP 外网配置示例 (`frpc.toml`)
```toml
[[proxies]]
name = "quickwake"
type = "tcp" # 或 http / https
localIP = "127.0.0.1"
localPort = 8787
remotePort = 18787
```
在手机客户端「设置 -> 添加服务端」中填入 `http://你的公网IP:18787`（或 HTTPS 域名）以及 WebUI 设置页中生成的 `API Key`，即可随时随地远程唤醒内网电脑。
