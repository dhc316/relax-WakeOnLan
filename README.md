<div align="center">

<img src="web/assets/brand.svg" width="76" height="76" alt="Relax WakeOnLan" />

# 轻醒 · Relax WakeOnLan

**一处内网部署，全网远程唤醒 · 中英双语跨平台 Wake-on-LAN 套件**

**简体中文** | [English](README.en.md)

[![Windows](https://img.shields.io/badge/Windows-桌面端%20%2B%20WebUI-526BC0?style=flat-square)](#windows-桌面端同时开启-webui-与服务端)
[![Linux](https://img.shields.io/badge/Linux-服务端%20%2B%20WebUI-526BC0?style=flat-square)](#linux-服务端)
[![Docker](https://img.shields.io/badge/Docker-NAS%20%2F%20软路由即插即用-526BC0?style=flat-square)](#docker-部署推荐-nas--软路由)
[![Android](https://img.shields.io/badge/Android-Jetpack%20Compose-5B8C83?style=flat-square)](#android-客户端)
[![iOS](https://img.shields.io/badge/iOS-SwiftUI%20(未验证)-9D9BCC?style=flat-square)](#ios-客户端)
[![i18n](https://img.shields.io/badge/Language-中文%20%2F%20English-526BC0?style=flat-square)](#核心功能亮点)
[![License](https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-5B8C83?style=flat-square)](LICENSE)

</div>

> [!IMPORTANT]
> - **关于 iOS 版本**：开发者目前没有 iOS / macOS 设备，因此 `ios/` 目录下的 SwiftUI 客户端**尚未经过实机或 Xcode 编译验证**（源码完整开放，欢迎有 Apple 设备的朋友测试或提 PR 完善）。**推荐 iOS 用户直接使用 Safari 打开 WebUI → 分享 →「添加到主屏幕」（已原生支持 PWA 独立全屏模式）**，零编译门槛即可当作原生 App 使用！
> - **欢迎反馈与支持**：使用中遇到任何问题、路由器/网卡兼容情况或有新点子，都非常欢迎直接提 [Issue](https://github.com/dhc316/relax-WakeOnLan/issues)！如果这个项目帮到了你，**非常感谢顺手点一颗免费的 Star ⭐ 支持一下！**

---

## 为什么选择 Relax WakeOnLan？（最大优势）

传统外网 Wake-on-LAN 往往需要给每台电脑在路由器里折腾静态 ARP、端口转发，甚至把 UDP 端口直接暴露到公网——不仅配置繁琐，还存在安全隐患。

**Relax WakeOnLan 采用「单点内网中继 + 移动端双模式」架构：**

- **只需在 NAS、软路由或任意一台内网常开设备上部署即可**：支持 **Docker / Linux / Windows** 三端服务端，把服务端跑在家里或办公室的 NAS、OpenWrt/iStoreOS 软路由、Linux 小主机或常开 Windows 电脑上。
- **无需为每台目标电脑单独对外开放 WoL**：内网里的所有台式机、工作站、游戏机只需开启主板/网卡 WoL，**完全不需要暴露到公网**。
- **单入口鉴权，安全穿透外网**：仅通过 **FRP / 公网 IP / HTTPS 反代**暴露这唯一一个轻醒服务端入口（内置密码登录、API Key 鉴权与防爆破限流）。你在外面通过手机 App 或浏览器点一下开机，请求先发给内网服务端，再由服务端在内网局域网广播魔术包，稳定实现外网唤醒。
- **支持全平台中英双语 & 回家无缝直连**：WebUI、Windows 桌面端、Android 与 iOS 均内置**中文 / English 双语一键切换**；回到局域网 Wi-Fi 后，移动端还可直接切到**直接 WoL** 模式，无需任何服务端也能即点即醒。

```mermaid
flowchart LR
    A["📱 手机客户端 (Android / iOS)<br/>或 任意外网浏览器"]
    B["🌐 FRP / 公网 IP / HTTPS<br/>(仅需暴露 1 个鉴权入口)"]
    C["🏠 内网 Relax WakeOnLan 服务端<br/>Docker / NAS / 软路由 / Linux / Windows"]
    D["🖥️ 书房主力机"]
    E["🎮 客厅游戏主机"]
    F["🐧 工作室 Linux 节点"]

    A -- "HTTPS + API Key 鉴权" --> B --> C
    C -- "局域网 UDP 魔术包" --> D
    C -- "局域网 UDP 魔术包" --> E
    C -- "局域网 UDP 魔术包" --> F
```

---

## 实际运行截图

> 全端统一扁平柔和雾感设计：微蓝渐变背景、纯白悬浮圆角卡片、主屏正中偏上圆形大开机按钮，支持实时 **中文 / English** 双语切换。

### 桌面端 & WebUI（中英双语界面实拍）

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-home.png" alt="中文桌面端主界面" />
      <br /><sub><b>中文主界面</b>：居中大号圆形唤醒键 · 快捷切换 · IP/MAC 卡片</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-home-en.png" alt="English Desktop UI" />
      <br /><sub><b>English UI</b>：顶部与设置页一键切换中英双语</sub>
    </td>
  </tr>
</table>

### 设置页与移动端响应式界面（与 Android Compose / iOS SwiftUI 视觉统一）

<table>
  <tr>
    <td width="46%" align="center">
      <img src="docs/screenshots/desktop-settings.png" alt="设置与外网接入" />
      <br /><sub><b>设置页</b>：语言切换 · 内网地址与 API Key · 远程服务端管理</sub>
    </td>
    <td width="27%" align="center">
      <img src="docs/screenshots/mobile-home.png" alt="移动端主界面" />
      <br /><sub><b>移动端主页</b>：单手大按钮 · 底部模式切换</sub>
    </td>
    <td width="27%" align="center">
      <img src="docs/screenshots/mobile-drawer.png" alt="移动端侧滑抽屉" />
      <br /><sub><b>侧滑抽屉</b>：已保存 · 局域网在线 · 历史</sub>
    </td>
  </tr>
</table>

---

## 全平台形态一览

| 平台 | 角色 | 状态 | 形态与核心能力 |
| --- | --- | --- | --- |
| **Docker** | 服务端 + WebUI | 已验证 | 推荐部署在 **NAS / 软路由**，`host` 网络支持内网广播与 ARP 设备发现 |
| **Linux** | 服务端 + WebUI | 已验证 | 轻量 FastAPI + SQLite，附 `systemd` 服务与安装脚本 |
| **Windows** | 桌面 App + 服务端 + WebUI | 已验证 | 原生 `pywebview` 桌面窗口，同时开启 WebUI 与中继 API，支持 PyInstaller 打包 |
| **Android** | 移动客户端 | 已编译与单测通过 | 原生 Kotlin + Jetpack Compose，支持**直接 UDP WoL** 与 **服务端中继**双模式 + 中英双语 |
| **iOS** | 移动客户端 | ⚠️ 未经验证 | 原生 SwiftUI + `Network.framework`（开发者无 iOS 设备，未实机测试，欢迎 PR） |

## 核心功能亮点

- **全端中英双语**：WebUI、Windows 桌面端、Android 与 iOS 均支持跟随系统语言及界面内即时切换 **简体中文 / English**。
- **手机扫码一键配对**：WebUI 设置页纯本地零依赖生成 `relaxwol://pair?...` 配对二维码（可自定义为 FRP / 公网域名实时刷新），手机系统相机扫码或复制粘贴 1 秒绑定远程服务端。
- **Android 桌面小组件 & 下拉快捷开关**：支持在抽屉中将常用主力机固定到桌面 Widget 和系统通知栏 Quick Settings Tile，不打开 App 也能一键开机。
- **服务端定时唤醒计划（Cron）**：内置纯标准库 5 段 Cron 调度器（如 `30 8 * * 1-5` 工作日自动开机），支持 WebUI / 移动端开关、手动触发与分钟级去重。
- **唤醒后实时确认上线 + 自定义探测端口**：免 Root TCP 探活（支持为单台设备指定 `probe_port`，如 `3389` / `22` / `445`），唤醒后自动轮询确认开机上线，并在局域网扫描中明确区分 **已确认在线** 与 **ARP 缓存**。
- **Windows 系统托盘后台常驻 + 开机自启**：Windows 桌面端关闭窗口默认最小化到右下角系统托盘继续提供 WebUI 与 FRP 中继服务，右键托盘菜单一键开关开机自启或彻底退出。
- **多网卡精准广播（兼容 VPN / Clash / Docker / 非 `/24`）**：自动读取物理网卡真实子网掩码并逐网卡绑定发送魔术包，避免代理虚拟网卡吞掉广播包。
- **简单安全的公网鉴权与防抢注**：首次无密码冷启动默认仅允许本机/局域网完成初始化（防公网抢注，可通过 `WOL_ALLOW_REMOTE_SETUP=true` 或 `WOL_PASSWORD` 控制）、HMAC-SHA256 会话令牌、`qw_` 永久 API Key（重置即撤销旧密钥会话）、登录防爆破限流与可信代理边界（`WOL_TRUSTED_PROXIES`）。
- **PWA 离线外壳（iOS / 手机浏览器秒变 App）**：内置 `manifest.webmanifest` 与 Service Worker，iPhone/iPad Safari 添加到主屏幕即可全屏使用。
- **一键批量唤醒 & JSON 配置备份恢复**：支持在侧栏一键唤醒全部已保存设备，设置页一键导出/导入设备列表与定时计划（自动剔除密码与密钥，迁移 NAS/重装无忧）。
- **设备保存、重命名与历史记录**：完整管理常用电脑与唤醒历史，支持一键重试。

---

## 快速部署指南

### Docker 部署（推荐 NAS / 软路由，支持 `amd64` & `arm64`）

在 NAS、软路由或 Linux 主机使用 `host` 网络启动（确保局域网广播与 ARP 发现正常生效）：

```bash
# 方式一：直接拉取 GHCR 多架构镜像（支持 x86_64 与 ARM64 软路由/树莓派/NAS，内置 tzdata 支持本地 Cron 时区）
docker run -d --name relax-wakeonlan \
  --network host --restart unless-stopped \
  -v relax_wol_data:/data \
  -e TZ=Asia/Shanghai \
  -e WOL_PASSWORD="your-strong-password" \
  ghcr.io/dhc316/relax-wakeonlan:latest

# 方式二：源码本地构建启动
git clone https://github.com/dhc316/relax-WakeOnLan.git
cd relax-WakeOnLan/deploy
WOL_PASSWORD="your-strong-password" docker compose up -d --build
```

浏览器打开 `http://<NAS或软路由IP>:8787`，在「设置」页扫码或复制 **配对链接 / API Key** 导入手机端即可。

### Linux 服务端

```bash
pip install -r server/requirements.txt
WOL_PASSWORD="your-strong-password" python3 -m server.main --host 0.0.0.0 --port 8787
```

支持通过 [deploy/install-linux.sh](deploy/install-linux.sh) 与 [deploy/quickwake.service](deploy/quickwake.service) 配置为 `systemd` 后台服务。

### Windows 桌面端（同时开启 WebUI 与服务端）

```powershell
pip install -r server/requirements.txt pywebview
python -m desktop.windows_app
```

- 无窗口后台运行：`python -m desktop.windows_app --headless`
- 打包独立 `.exe`：`python desktop/build_windows.py`

### FRP 外网映射示例（`frpc.toml`）

只需映射内网那**一台** Relax WakeOnLan 服务端的 `8787` 端口：

```toml
[[proxies]]
name = "relax-wol"
type = "tcp" # 或 http / https
localIP = "127.0.0.1"
localPort = 8787
remotePort = 18787
```

### Android 客户端

```powershell
# 运行单元测试并构建 R8 压缩版 Release APK（配置 KEYSTORE_PATH 等环境变量可自动使用正式签名）
powershell -ExecutionPolicy Bypass -File deploy/build-android.ps1 -Tasks testDebugUnitTest,assembleRelease,--no-daemon
```

产物位于 `android/app/build/outputs/apk/release/app-release.apk`。

### iOS 客户端

> ⚠️ 开发者没有 iOS / macOS 设备，以下工程尚未实机编译验证，欢迎有条件的开发者测试反馈。

源码位于 `ios/QuickWake/`（已内置 `QuickWake.entitlements` 多播权限与 `relaxwol://` URL Scheme），可在 macOS 上安装 XcodeGen 后执行 `xcodegen generate` 生成 Xcode 项目。

---

## 常见问题与 WoL 排障手册

<details>
<summary><b>点此展开：发送了魔术包但电脑没有开机？逐项自查清单</b></summary>

1. **BIOS 设置（最常见原因）**
   - 进入主板 BIOS，开启 **Wake on LAN / Wake on PCI-E / Resume by PCI-E Device**。
   - **关闭 ErP / Deep Sleep（深度节能）**：开启 ErP 后主板关机时会彻底切断网卡供电，导致无法响应魔术包。
2. **Windows 快速启动 & 网卡电源管理**
   - 打开「控制面板 → 电源选项 → 选择电源按钮的功能」，**取消勾选「启用快速启动」**（快速启动进入 S4 休眠状态，部分主板/网卡在此状态下不响应 WoL）。
   - 打开「设备管理器 → 网络适配器 → 你的有线网卡 → 属性」：
     - **高级** 选项卡：开启「魔术封包唤醒（Wake on Magic Packet）」与「关机网络唤醒（Shutdown Wake-On-Lan）」。
     - **电源管理** 选项卡：勾选「允许此设备唤醒计算机」及「只允许幻数据包唤醒计算机」。
3. **网线连接与交换机 / 路由器**
   - 绝大多数台式机/笔记本仅**有线网口（RJ45）**支持关机 WoL，无线 Wi-Fi 通常不支持。
   - 关机后观察电脑网口指示灯是否仍亮起或微闪；若彻底熄灭，说明主板未给网卡待机供电（请回查第 1、2 项）。
4. **Docker 部署网络模式**
   - Docker 服务端务必使用 `network_mode: host`；默认 bridge 网络无法向物理局域网发送二层广播包。
5. **开机成功但「检测在线」未变绿？**
   - 确认设备填写了具体的局域网单播 IP（而非 `255.255.255.255`），若目标机防火墙拦截默认探测端口，可在设备卡片的「探测端口」填入该机开放的端口（如 `3389`、`22`、`80` 等）。

</details>

<details>
<summary><b>联动示例：iOS 快捷指令（Siri 语音开机） / Home Assistant</b></summary>

- **iOS 快捷指令（"嘿 Siri，打开电脑"）**：新建快捷指令 → 添加「获取 URL 内容」→ URL 填 `https://你的服务端地址/api/wake` → 方法选 `POST` → 请求头添加 `X-API-Key: qw_你的密钥` → JSON 请求体填 `{"mac": "AA:BB:CC:DD:EE:FF", "ip": "192.168.1.100"}`。
- **Home Assistant `configuration.yaml`**：
  ```yaml
  rest_command:
    wake_desktop:
      url: "http://192.168.1.10:8787/api/wake"
      method: POST
      headers:
        X-API-Key: "qw_你的密钥"
        Content-Type: "application/json"
      payload: '{"mac":"AA:BB:CC:DD:EE:FF","ip":"192.168.1.100"}'
  ```

</details>

---

## 测试验证

```bash
# Python 服务端 + Windows 桌面端单测（77 tests）
python -m unittest discover -s tests -p "test_*.py" -v

# WebUI 核心逻辑 + 二维码测试（35 tests）
node --test tests/test_web_core.mjs
```

---

## 开源协议与支持

- 本项目基于 [CC BY-NC-SA 4.0](LICENSE)（署名-非商业性使用-相同方式共享 4.0 国际）协议开源。
- 遇到任何 Bug、功能建议或 iOS 测试反馈，欢迎随时提交 [GitHub Issue](https://github.com/dhc316/relax-WakeOnLan/issues) 或 Pull Request！
- 如果 **Relax WakeOnLan** 让你的远程开机更省心，**非常感谢点一颗 Star ⭐ 支持！**
