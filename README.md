<div align="center">

<img src="web/assets/brand.svg" width="76" height="76" alt="轻醒 QuickWake" />

# 轻醒 QuickWake

**一处部署，全网唤醒 · 跨平台极简 Wake-on-LAN 套件**

[![Windows](https://img.shields.io/badge/Windows-桌面端%20%2B%20WebUI-526BC0?style=flat-square)](#windows-桌面端同时开启-webui-与服务端)
[![Linux](https://img.shields.io/badge/Linux-服务端%20%2B%20WebUI-526BC0?style=flat-square)](#linux-服务端)
[![Docker](https://img.shields.io/badge/Docker-NAS%20%2F%20软路由即插即用-526BC0?style=flat-square)](#docker-部署推荐-nas--软路由)
[![Android](https://img.shields.io/badge/Android-Jetpack%20Compose-5B8C83?style=flat-square)](#android-客户端)
[![iOS](https://img.shields.io/badge/iOS-SwiftUI-5B8C83?style=flat-square)](#ios-客户端)

</div>

---

## 为什么选择轻醒？（核心优势）

传统远程开机（WoL）方案最大的痛点是：**内网有几台电脑，就要在路由器折腾几条端口转发 / 静态 ARP / DDNS，甚至把 UDP 端口直接裸奔在公网上**，既麻烦又不安全。

**轻醒的核心思路非常直接 ——「一处内网部署，唤醒整个局域网」：**

- **只部署一台内网常驻服务端即可**：把轻醒服务端跑在家中或办公室的 **NAS、软路由（OpenWrt / iStoreOS 等）、Docker 容器、Linux 小主机或任意 Windows 电脑**上。
- **无需为每台电脑单独对外开放 WoL**：内网里的台式机、工作站、游戏机只需要在 BIOS/网卡里开启 Wake-on-LAN，**完全不需要暴露到公网**。
- **单入口安全鉴权 + 内网代发魔术包**：仅通过 **FRP / 公网 IP / 反向代理** 开放这一个轻醒服务端入口（自带密码登录、API Key 鉴权与防爆破限流）。手机或外网浏览器发起唤醒请求后，由**内网服务端直接在局域网内发送魔术包**，稳定穿透路由器限制，真正实现随时随地外网开机。
- **回家自动无缝直连（双模式切换）**：移动端同时内置**直接 WoL** 能力——在局域网 Wi-Fi 下不依赖任何服务端，也能一键发包唤醒；出门切回**连接服务端**模式，体验完全一致。

```mermaid
flowchart LR
    A["📱 手机客户端 (Android / iOS)<br/>或 任意外网浏览器"]
    B["🌐 FRP / 公网 IP / HTTPS<br/>(仅需暴露 1 个鉴权入口)"]
    C["🏠 内网轻醒服务端<br/>Docker / NAS / 软路由 / Linux / Windows"]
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

> 统一采用扁平柔和雾感设计：通透微蓝渐变底色、纯白悬浮圆角卡片、主屏正中偏上大号圆形开机键，操作动线极简直觉。

### 桌面端 & WebUI（Windows 原生窗口 / Linux / Docker 统一界面）

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-home.png" alt="桌面端主界面" />
      <br /><sub><b>主界面</b>：居中大号圆形唤醒键 · 设备快捷切换 · 内嵌 IP/MAC 配置卡片</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/desktop-settings.png" alt="服务端与外网接入设置" />
      <br /><sub><b>设置页</b>：一键复制内网地址与 API Key · 管理远程服务端 · 自定义发包参数</sub>
    </td>
  </tr>
</table>

### 移动端响应式视图（与 Android Compose / iOS SwiftUI 保持统一视觉与交互）

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/mobile-home.png" width="320" alt="移动端主界面" />
      <br /><sub><b>移动端主页</b>：单手大按钮一键开机 · 底部切换直连 / 服务端模式</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/mobile-drawer.png" width="320" alt="移动端侧滑抽屉" />
      <br /><sub><b>侧滑抽屉</b>：已保存设备（重命名/删除）· 局域网在线发现 · 历史记录</sub>
    </td>
  </tr>
</table>

---

## 全平台形态一览

| 平台 | 角色 | 形态与核心能力 |
| --- | --- | --- |
| **Docker** | 服务端 + WebUI | 推荐部署在 **NAS / 软路由**，支持 `host` 网络实时广播与 ARP 局域网设备发现 |
| **Linux** | 服务端 + WebUI | 轻量 FastAPI + SQLite，附 `systemd` 服务与一键安装脚本，资源占用极低 |
| **Windows** | 桌面 App + 服务端 + WebUI | 原生 `pywebview` 桌面窗口，启动即同时提供内网/FRP 中继服务与 WebUI，支持 PyInstaller 打包 |
| **Android** | 移动客户端 | 原生 Kotlin + Jetpack Compose，支持**局域网直接 UDP WoL** 与 **服务端中继唤醒**双模式 |
| **iOS** | 移动客户端 | 原生 SwiftUI + `Network.framework`，完整覆盖直连与服务端中继功能（含 XcodeGen 配置） |

## 核心功能亮点

- **一处鉴权，保护内网**：支持首次初始化管理员密码、HMAC-SHA256 会话令牌、`qw_` 永久 API Key（随时重置）、登录失败防爆破限流（10 次 / 5 分钟）与反向代理 `X-Forwarded-For` 识别。
- **高可靠魔术包发送**：自动规范化任意格式 MAC 地址（`:` / `-` / `.` / 纯 12 位），同时向目标 IP、推导 `/24` 网段广播及全局 `255.255.255.255` 多包连发，大幅提升跨路由器/交换机唤醒成功率。
- **局域网在线设备发现**：服务端解析跨平台 ARP 表（Windows `arp -a` / Linux `/proc/net/arp` & `ip neigh`）并支持主动轻量扫描，手机远程连入即可查看内网在线设备并一键填充或唤醒。
- **顺手的设备与历史管理**：支持设备保存、重命名、快捷胶囊切换、搜索过滤与完整唤醒历史回溯（支持一键重试）。

---

## 快速部署指南

### Docker 部署（推荐 NAS / 软路由）

在 NAS、软路由或 Linux 主机上使用 `host` 网络模式启动（确保二层局域网广播与 ARP 扫描直接生效）：

```bash
git clone https://github.com/dhc316/relax-WakeOnLan.git
cd relax-WakeOnLan/deploy

# 设置访问密码（也支持不填，首次打开 WebUI 时在页面引导设置）
WOL_PASSWORD="your-strong-password" docker compose up -d --build
```

启动后访问 `http://<NAS或软路由IP>:8787` 即可进入 WebUI，并在「设置」页复制 **API Key** 给手机客户端使用。

### Linux 服务端

```bash
pip install -r server/requirements.txt
WOL_PASSWORD="your-strong-password" python3 -m server.main --host 0.0.0.0 --port 8787
```

如需开机自启，可直接使用 [deploy/install-linux.sh](deploy/install-linux.sh) 与 [deploy/quickwake.service](deploy/quickwake.service)。

### Windows 桌面端（同时开启 WebUI 与服务端）

```powershell
pip install -r server/requirements.txt pywebview
python -m desktop.windows_app
```

- 启动后会弹出原生桌面窗口，同时后台监听 `0.0.0.0:8787` 对外提供 WebUI 与中继 API。
- 如需无窗口纯后台运行：`python -m desktop.windows_app --headless`。
- 如需打包独立 `.exe`：`python desktop/build_windows.py`。

### FRP 外网接入示例（`frpc.toml`）

只需把内网那**一台**轻醒服务端的 `8787` 端口映射到公网即可唤醒整个内网：

```toml
[[proxies]]
name = "quickwake"
type = "tcp" # 亦可使用 http / https 配合域名反代
localIP = "127.0.0.1"
localPort = 8787
remotePort = 18787
```

随后在手机端「设置 → 添加服务端」中填写 `http://你的公网IP:18787`（或 HTTPS 域名）与 **API Key**，即可在 5G / 外部 Wi-Fi 下随时唤醒家中任意电脑。

### Android 客户端

项目已内置完整的 Jetpack Compose 工程（`android/`），可使用 Gradle 直接构建 Debug APK：

```powershell
powershell -ExecutionPolicy Bypass -File deploy/build-android.ps1 -Tasks testDebugUnitTest,assembleDebug
```

产物输出路径：`android/app/build/outputs/apk/debug/app-debug.apk`。

### iOS 客户端

源码位于 `ios/QuickWake/`（SwiftUI + `Network.framework`），可在 macOS 上运行 `xcodegen generate` 生成 Xcode 工程后编译运行。

---

## 目录结构

```text
relax-WakeOnLan/
├── server/          # Python FastAPI 跨平台服务端（鉴权 / WoL / ARP 扫描 / SQLite）
├── desktop/         # Windows pywebview 桌面端与 PyInstaller 打包脚本
├── deploy/          # Dockerfile、docker-compose.yml、Linux systemd 与 Android 构建脚本
├── web/             # 统一响应式 WebUI（扁平柔和雾感前端 + 核心逻辑）
├── android/         # Android 原生 Kotlin + Jetpack Compose 客户端与 JUnit 单测
├── ios/QuickWake/   # iOS 原生 SwiftUI 客户端与 XcodeGen 配置
├── docs/screenshots/# 实际运行界面截图
├── tests/           # Python 服务端/桌面端测试 + Node Web Core 测试
└── CONTRACT.md      # 前后端与跨端核心模块接口契约
```

## 测试覆盖

```bash
# Python 服务端 + 桌面端测试（34 tests）
python -m unittest discover -s tests -p "test_*.py" -v

# WebUI 核心逻辑测试（14 tests）
node --test tests/test_web_core.mjs
```
