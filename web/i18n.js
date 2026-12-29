/**
 * Relax WakeOnLan (轻醒) — Bilingual (zh-CN / en) Presentation Dictionary
 */
(function () {
  "use strict";

  const STORAGE_KEY = "relax_wol_lang";

  const DICT = {
    zh: {
      pageTitle: "轻醒 · Relax WakeOnLan",
      brandTitle: "轻醒",
      brandBadge: "Relax WakeOnLan",
      newDevice: "新建设备",
      searchPlaceholder: "搜索设备、MAC 或历史",
      tabSaved: "已保存",
      tabLan: "局域网在线",
      tabHistory: "历史记录",
      scanLanBtn: "扫描内网",
      scanRefresh: "刷新扫描",
      scanning: "扫描中...",
      clearBtn: "清空",
      savedSection: (n) => `已保存设备 (${n})`,
      lanSection: (n) => `局域网在线 (${n})`,
      historySection: (n) => `唤醒历史 (${n})`,
      emptySaved: "还没有保存的设备<br/>点击上方「新建设备」或直接填写下方卡片保存",
      emptyLan: "暂未发现局域网设备<br/>点击右上角「刷新扫描」探测内网 ARP 表",
      emptyHistory: "暂无唤醒历史记录",
      unnamedDevice: "未命名设备",
      autoBroadcast: "自动广播",
      badgeSaved: "已保存",
      badgeSent: "已发送",
      badgeFailed: "失败",
      badgeCurrent: "当前",
      tooltipRename: "重命名",
      tooltipDelete: "删除",
      tooltipWakeNow: "立即唤醒",
      tooltipRewake: "再次唤醒",
      tooltipClearForm: "清空当前表单",
      promptRename: "输入新的设备名称",
      fillTargetPrompt: "请填写目标设备",
      heroBtnIdle: "一键唤醒",
      heroBtnSending: "发送中...",
      heroBtnWaiting: "等待上线",
      heroBtnOnline: "已上线",
      heroBtnSuccess: "已唤醒",
      heroBtnError: "发送失败",
      checkStatus: "检测在线",
      checkingStatus: "检测中...",
      heroStatusDefault: "点击发送魔术包唤醒目标主机",
      namePlaceholder: "输入设备名称（可随时重命名）",
      counterNew: "新建",
      labelMac: "MAC 地址",
      labelIp: "目标 IP / 广播地址",
      ipPlaceholder: "192.168.1.255（留空自动广播）",
      labelPort: "UDP 端口",
      btnSaveDevice: "保存设备",
      btnUpdateDevice: "更新保存",
      btnLanDiscover: "局域网发现",
      modeLocal: "本机内网唤醒",
      modeRemote: "连接远程服务端",
      selectServer: "选择服务端",
      addServerShort: "添加服务端",
      topSubLocal: (host) => `${host} · 内网直连唤醒`,
      topSubRemote: (name) => (name ? `远程服务端中继 · ${name}` : "远程服务端中继 · 请先添加服务端"),
      footerLocalTitle: "本机服务端运行中",
      footerLocalSubDefault: "已就绪，支持 FRP 映射",
      footerRemoteNone: "未选择远程服务端",
      footerRemoteNoneSub: "点击右侧齿轮添加 FRP / 公网服务端",
      settingsTitle: "设置",
      langGroupTitle: "界面语言 / Language",
      langGroupSub: "即时切换中文与英文界面",
      langZh: "简体中文",
      langEn: "English",
      serverGroupTitle: "当前服务端与外网接入",
      serverGroupSub: "手机客户端连接此服务端（局域网或 FRP）时使用下方地址与密钥",
      loading: "加载中...",
      copyUrl: "复制地址",
      apiKeyTitle: "API 鉴权密钥（API Key）",
      notGenerated: "未生成",
      showBtn: "显示",
      hideBtn: "隐藏",
      copyBtn: "复制",
      rotateKeyBtn: "重置 API Key",
      rotateKeyConfirm: "重置后旧的 API Key 将立即失效，确定继续吗？",
      changePwBtn: "修改登录密码",
      logoutBtn: "退出登录",
      remoteGroupTitle: "远程服务端列表",
      remoteGroupSub: "添加家中 / 办公室通过 FRP 或公网 IP 暴露的 Relax WakeOnLan 服务端",
      emptyServers: "尚未添加远程服务端",
      connectBtn: "连接",
      editBtn: "编辑",
      addRemoteServer: "添加远程服务端",
      wolGroupTitle: "默认唤醒参数",
      wolGroupSub: "发包广播地址、默认端口与重复次数（提升跨交换机唤醒成功率）",
      defaultBroadcast: "默认广播地址",
      defaultPort: "默认 UDP 端口",
      repeatCount: "连发次数",
      saveParams: "保存参数",
      authSetupTitle: "首次设置管理员密码",
      authSetupSub: "为外网 / FRP 接入设置访问密码，系统将自动生成 API Key",
      authSetupSubmit: "完成初始化",
      authLoginTitle: "登录 Relax WakeOnLan",
      authLoginSubHost: (h) => `服务端：${h}`,
      authLoginSubDefault: "请输入密码或 API Key 进行身份鉴权",
      authTabPw: "管理员密码",
      authTabKey: "API Key",
      authPwLabel: "管理员密码",
      authPwPlaceholder: "至少 4 位字符",
      authConfirmLabel: "确认密码",
      authConfirmPlaceholder: "再次输入密码",
      authLoginSubmit: "登录",
      authPwMismatch: "两次输入的密码不一致",
      modalServerTitle: "添加远程服务端",
      modalServerEditTitle: "编辑远程服务端",
      modalServerName: "名称",
      modalServerNamePh: "例如：家庭 NAS / 软路由",
      modalServerUrl: "服务地址（支持 FRP / 公网 IP / HTTPS）",
      modalServerUrlPh: "https://wol.example.com 或 http://1.2.3.4:18787",
      modalTestBtn: "测试连接",
      modalTesting: "正在连接测试...",
      modalSaveServer: "保存服务端",
      modalPwTitle: "修改管理员密码",
      modalPwCurrent: "当前密码",
      modalPwNew: "新密码（至少 4 位）",
      modalPwSubmit: "确认修改",
      copied: (label) => `已复制${label}`,
      copyLabelUrl: "服务地址",
      copyLabelKey: " API Key",
      portLabel: (p) => `端口 ${p}`,
      coreMissing: "核心逻辑模块未加载，请启动完整服务端。",
      localHostFallback: "本机服务端",
    },
    en: {
      pageTitle: "Relax WakeOnLan · Remote Wake",
      brandTitle: "Relax WakeOnLan",
      brandBadge: "轻醒",
      newDevice: "New Device",
      searchPlaceholder: "Search devices, MAC, or history",
      tabSaved: "Saved",
      tabLan: "LAN Online",
      tabHistory: "History",
      scanLanBtn: "Scan LAN",
      scanRefresh: "Rescan",
      scanning: "Scanning...",
      clearBtn: "Clear",
      savedSection: (n) => `Saved Devices (${n})`,
      lanSection: (n) => `LAN Online (${n})`,
      historySection: (n) => `Wake History (${n})`,
      emptySaved: "No saved devices yet.<br/>Tap \"New Device\" above or fill out the card below to save.",
      emptyLan: "No LAN devices discovered yet.<br/>Click \"Rescan\" to inspect the local ARP table.",
      emptyHistory: "No wake history yet.",
      unnamedDevice: "Unnamed Device",
      autoBroadcast: "Auto Broadcast",
      badgeSaved: "Saved",
      badgeSent: "Sent",
      badgeFailed: "Failed",
      badgeCurrent: "Active",
      tooltipRename: "Rename",
      tooltipDelete: "Delete",
      tooltipWakeNow: "Wake Now",
      tooltipRewake: "Wake Again",
      tooltipClearForm: "Clear Form",
      promptRename: "Enter new device name",
      fillTargetPrompt: "Enter target device",
      heroBtnIdle: "Wake Up",
      heroBtnSending: "Sending...",
      heroBtnWaiting: "Booting...",
      heroBtnOnline: "Online",
      heroBtnSuccess: "Sent",
      heroBtnError: "Failed",
      checkStatus: "Check Online",
      checkingStatus: "Checking...",
      heroStatusDefault: "Tap to send a Wake-on-LAN magic packet",
      namePlaceholder: "Device name (editable anytime)",
      counterNew: "New",
      labelMac: "MAC Address",
      labelIp: "Target IP / Broadcast",
      ipPlaceholder: "192.168.1.255 (blank = auto broadcast)",
      labelPort: "UDP Port",
      btnSaveDevice: "Save Device",
      btnUpdateDevice: "Update",
      btnLanDiscover: "LAN Scan",
      modeLocal: "Local Server",
      modeRemote: "Remote Relay",
      selectServer: "Select Server",
      addServerShort: "Add Server",
      topSubLocal: (host) => `${host} · Local LAN Wake`,
      topSubRemote: (name) => (name ? `Remote Relay · ${name}` : "Remote Relay · No server selected"),
      footerLocalTitle: "Local Server Running",
      footerLocalSubDefault: "Ready for LAN & FRP access",
      footerRemoteNone: "No Remote Server",
      footerRemoteNoneSub: "Open Settings to add an FRP / public server",
      settingsTitle: "Settings",
      langGroupTitle: "Language / 界面语言",
      langGroupSub: "Switch between English and Simplified Chinese instantly",
      langZh: "简体中文",
      langEn: "English",
      serverGroupTitle: "Server Access & Authentication",
      serverGroupSub: "Use the URL and API Key below to connect from mobile clients via LAN or FRP",
      loading: "Loading...",
      copyUrl: "Copy URL",
      apiKeyTitle: "API Key",
      notGenerated: "Not generated",
      showBtn: "Show",
      hideBtn: "Hide",
      copyBtn: "Copy",
      rotateKeyBtn: "Rotate API Key",
      rotateKeyConfirm: "Rotating invalidates the previous API Key immediately. Continue?",
      changePwBtn: "Change Password",
      logoutBtn: "Sign Out",
      remoteGroupTitle: "Remote Relay Servers",
      remoteGroupSub: "Add home or office Relax WakeOnLan servers exposed via FRP or public IP",
      emptyServers: "No remote servers added yet",
      connectBtn: "Use",
      editBtn: "Edit",
      addRemoteServer: "Add Remote Server",
      wolGroupTitle: "Default Wake Parameters",
      wolGroupSub: "Broadcast address, UDP port, and packet repeat count for reliability",
      defaultBroadcast: "Default Broadcast",
      defaultPort: "Default UDP Port",
      repeatCount: "Repeat Count",
      saveParams: "Save Settings",
      authSetupTitle: "Initial Password Setup",
      authSetupSub: "Set an admin password to protect your LAN wake server (an API Key will be generated)",
      authSetupSubmit: "Finish Setup",
      authLoginTitle: "Sign In to Relax WakeOnLan",
      authLoginSubHost: (h) => `Server: ${h}`,
      authLoginSubDefault: "Authenticate with your password or API Key",
      authTabPw: "Password",
      authTabKey: "API Key",
      authPwLabel: "Admin Password",
      authPwPlaceholder: "At least 4 characters",
      authConfirmLabel: "Confirm Password",
      authConfirmPlaceholder: "Re-enter password",
      authLoginSubmit: "Sign In",
      authPwMismatch: "Passwords do not match",
      modalServerTitle: "Add Remote Server",
      modalServerEditTitle: "Edit Remote Server",
      modalServerName: "Name",
      modalServerNamePh: "e.g. Home NAS / OpenWrt Router",
      modalServerUrl: "Server URL (FRP / Public IP / HTTPS)",
      modalServerUrlPh: "https://wol.example.com or http://1.2.3.4:18787",
      modalTestBtn: "Test Connection",
      modalTesting: "Testing connection...",
      modalSaveServer: "Save Server",
      modalPwTitle: "Change Admin Password",
      modalPwCurrent: "Current Password",
      modalPwNew: "New Password (min 4 chars)",
      modalPwSubmit: "Update Password",
      copied: (label) => `Copied ${label}`,
      copyLabelUrl: "Server URL",
      copyLabelKey: "API Key",
      portLabel: (p) => `Port ${p}`,
      coreMissing: "Core logic scripts failed to load. Please start the full server.",
      localHostFallback: "Local Server",
    },
  };

  function detectLang() {
    try {
      const saved = window.localStorage.getItem(STORAGE_KEY);
      if (saved === "zh" || saved === "en") return saved;
    } catch {
      // ignore storage errors
    }
    const nav = (navigator.language || "zh").toLowerCase();
    return nav.startsWith("zh") ? "zh" : "en";
  }

  let currentLang = detectLang();
  const listeners = new Set();

  function translateDynamic(text) {
    if (!text || currentLang === "zh") return text;
    const raw = String(text);
    const exact = {
      "点击发送魔术包唤醒目标主机": "Tap to send a Wake-on-LAN magic packet",
      "正在发送唤醒信号...": "Sending magic packet...",
      "正在发送魔术包...": "Sending magic packet...",
      "设备已保存": "Device saved",
      "设备已更新": "Device updated",
      "设备已删除": "Device deleted",
      "设备已重命名": "Device renamed",
      "历史记录已清空": "Wake history cleared",
      "参数已保存": "Settings saved",
      "设置已保存": "Settings saved",
      "密码已修改": "Password updated",
      "API Key 已重置": "API Key rotated",
      "服务端已保存": "Server saved",
      "服务端已删除": "Server deleted",
      "请输入有效的 MAC 地址": "Please enter a valid MAC address",
      "请输入有效的 IPv4 地址": "Please enter a valid IPv4 address",
      "请先添加并选择远程服务端": "Please add and select a remote server first",
      "请先配置远程服务端": "Please configure a remote server first",
      "连接成功": "Connected successfully",
      "密码长度至少 4 位": "Password must be at least 4 characters",
      "密码或 API Key 错误": "Invalid password or API Key",
      "Current password is incorrect": "Current password is incorrect",
      "原服务端已删除或无法唯一匹配，无法重放": "Original server was deleted; cannot replay",
      "魔术包已发送，正在等待主机上线...": "Magic packet sent, waiting for host to come online...",
      "主机已上线": "Host is online!",
      "魔术包已发送（主机暂未响应探测）": "Magic packet sent (host did not reply to probe yet)",
      "魔术包已发送": "Magic packet sent",
    };
    if (exact[raw]) return exact[raw];
    if (currentLang === "zh") {
      const zhMap = {
        "Current password is incorrect": "当前密码不正确",
        "Device not found": "未找到该设备",
        "Too many login attempts": "登录失败次数过多，请稍后再试",
        "Initial password setup is restricted to localhost or LAN unless WOL_ALLOW_REMOTE_SETUP=true":
          "为防止公网抢注，首次设置密码仅允许在本机或局域网内完成（或通过环境变量 WOL_PASSWORD 预设）",
      };
      if (zhMap[raw]) return zhMap[raw];
    }
    const mSent = raw.match(/发送\s*(\d+)\s*个魔术包/);
    if (mSent) return `Sent ${mSent[1]} magic packet(s)`;
    const mConn = raw.match(/^连接成功[:：]\s*(.+)$/);
    if (mConn) return `Connected: ${mConn[1]}`;
    return raw;
  }

  const api = {
    getLang() {
      return currentLang;
    },
    setLang(lang) {
      if (lang !== "zh" && lang !== "en") return;
      if (lang === currentLang) return;
      currentLang = lang;
      try {
        window.localStorage.setItem(STORAGE_KEY, lang);
      } catch {
        // ignore
      }
      document.documentElement.lang = lang === "zh" ? "zh-CN" : "en";
      listeners.forEach((fn) => fn(lang));
    },
    toggleLang() {
      this.setLang(currentLang === "zh" ? "en" : "zh");
    },
    t(key, ...args) {
      const table = DICT[currentLang] || DICT.zh;
      const entry = table[key] !== undefined ? table[key] : DICT.zh[key];
      if (typeof entry === "function") return entry(...args);
      return entry !== undefined ? entry : key;
    },
    translateDynamic,
    subscribe(fn) {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
  };

  document.documentElement.lang = currentLang === "zh" ? "zh-CN" : "en";
  window.RelaxI18n = api;
})();
