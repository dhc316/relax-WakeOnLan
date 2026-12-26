package com.quickwake.app.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

enum class AppLanguage(val key: String) {
    AUTO("auto"),
    ZH("zh"),
    EN("en");

    companion object {
        fun fromKey(raw: String?): AppLanguage = entries.firstOrNull { it.key == raw } ?: AUTO
    }
}

object LanguagePrefs {
    private const val PREF = "relax_wol_ui_prefs"
    private const val KEY = "app_language"

    fun load(context: Context): AppLanguage {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "auto")
        return AppLanguage.fromKey(raw)
    }

    fun save(context: Context, lang: AppLanguage) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, lang.key).apply()
    }
}

data class UiStrings(
    val isEnglish: Boolean,
    val appTitle: String,
    val subtitleDirect: String,
    val subtitleServerNone: String,
    val subtitleServerPrefix: String,
    val openMenuDesc: String,
    val closeDesc: String,
    val backDesc: String,
    val settingsTitle: String,
    val unnamedTarget: String,
    val unnamedDevice: String,
    val wakeBtnIdle: String,
    val wakeBtnSending: String,
    val wakeBtnSuccess: String,
    val wakeBtnRetry: String,
    val wakeDefaultStatus: String,
    val namePlaceholder: String,
    val counterNew: String,
    val labelMac: String,
    val labelIp: String,
    val labelPort: String,
    val btnSaveDevice: String,
    val btnUpdateDevice: String,
    val btnServerDevices: String,
    val btnSavedList: String,
    val newDeviceDesc: String,
    val serverPillConfigure: String,
    val serverPillSwitchSuffix: String,
    val modeDirect: String,
    val modeServer: String,
    val btnNewDevice: String,
    val searchPlaceholder: String,
    val tabSaved: String,
    val tabServer: String,
    val tabHistory: String,
    val sectionSaved: String,
    val sectionServer: String,
    val sectionHistory: String,
    val scanLan: String,
    val scanningLan: String,
    val clear: String,
    val emptySaved: String,
    val emptyServerUnconfigured: String,
    val emptyServerDevices: String,
    val serverSavedHeader: String,
    val serverTag: String,
    val lanOnlineHeader: String,
    val emptyHistory: String,
    val modeBadgeServer: String,
    val modeBadgeDirect: String,
    val footerLocalTitle: String,
    val footerLocalSub: String,
    val footerServerNone: String,
    val langSectionTitle: String,
    val langSectionSub: String,
    val langAuto: String,
    val langZh: String,
    val langEn: String,
    val remoteSectionTitle: String,
    val remoteSectionSub: String,
    val emptyServers: String,
    val activeTag: String,
    val addServerBtn: String,
    val directSectionTitle: String,
    val directSectionSub: String,
    val labelDefaultBroadcast: String,
    val labelUdpPort: String,
    val labelRepeatCount: String,
    val saveParamsBtn: String,
    val aboutTitle: String,
    val aboutDesc: String,
    val dialogAddServerTitle: String,
    val dialogEditServerTitle: String,
    val dialogNameLabel: String,
    val dialogNamePh: String,
    val dialogUrlLabel: String,
    val dialogTestBtn: String,
    val dialogTestingBtn: String,
    val dialogCancel: String,
    val dialogSave: String,
    val dialogDefaultServerName: String,
    val dialogRenameTitle: String,
    val dialogNewNameLabel: String,
    val dialogNewNamePh: String,
    val dialogConfirm: String
) {
    fun tr(raw: String): String {
        if (!isEnglish || raw.isBlank()) return raw
        val exact = mapOf(
            "点击一键唤醒" to "Tap to wake target device",
            "正在发送唤醒信号" to "Sending magic packet...",
            "正在发送唤醒信号..." to "Sending magic packet...",
            "未连接服务端" to "Not connected to server",
            "设备已保存" to "Device saved",
            "设备已更新" to "Device updated",
            "设备已删除" to "Device deleted",
            "设备名称不能为空" to "Device name cannot be empty",
            "请先配置服务端" to "Please configure a server first",
            "请输入有效的 MAC 地址" to "Please enter a valid MAC address",
            "请输入有效的 IPv4 地址" to "Please enter a valid IPv4 address",
            "参数已保存" to "Settings saved",
            "历史记录已清空" to "History cleared",
            "服务端已保存" to "Server saved",
            "服务端已删除" to "Server deleted",
            "连接成功" to "Connected"
        )
        exact[raw]?.let { return it }
        Regex("已(?:通过服务端)?发送\\s*(\\d+)\\s*个魔术包").find(raw)?.let { m ->
            return "Sent ${m.groupValues[1]} magic packet(s)"
        }
        Regex("^连接成功[:：]\\s*(.+)$").find(raw)?.let { m ->
            return "Connected: ${m.groupValues[1]}"
        }
        Regex("^已连接\\s+(.+)$").find(raw)?.let { m ->
            return "Connected to ${m.groupValues[1]}"
        }
        return raw
    }
}

fun resolveStrings(language: AppLanguage): UiStrings {
    val isEn = when (language) {
        AppLanguage.EN -> true
        AppLanguage.ZH -> false
        AppLanguage.AUTO -> !Locale.getDefault().language.lowercase().startsWith("zh")
    }
    return if (isEn) {
        UiStrings(
            isEnglish = true,
            appTitle = "Relax WakeOnLan",
            subtitleDirect = "Direct WoL · Local Broadcast",
            subtitleServerNone = "Server Relay · Not configured",
            subtitleServerPrefix = "Server Relay · ",
            openMenuDesc = "Open Menu",
            closeDesc = "Close",
            backDesc = "Back",
            settingsTitle = "Settings",
            unnamedTarget = "Unnamed Target",
            unnamedDevice = "Unnamed Device",
            wakeBtnIdle = "Wake Up",
            wakeBtnSending = "Sending",
            wakeBtnSuccess = "Sent",
            wakeBtnRetry = "Retry",
            wakeDefaultStatus = "Tap to wake target device",
            namePlaceholder = "Device name (editable)",
            counterNew = "New",
            labelMac = "MAC Address",
            labelIp = "Target IP / Broadcast",
            labelPort = "Port",
            btnSaveDevice = "Save Device",
            btnUpdateDevice = "Update",
            btnServerDevices = "Server List",
            btnSavedList = "Saved List",
            newDeviceDesc = "New Device",
            serverPillConfigure = "No server configured · Tap to add",
            serverPillSwitchSuffix = " · Tap to switch",
            modeDirect = "Direct WoL",
            modeServer = "Server Relay",
            btnNewDevice = "New Device",
            searchPlaceholder = "Search devices, MAC, or history",
            tabSaved = "Saved",
            tabServer = "Server",
            tabHistory = "History",
            sectionSaved = "Saved Devices",
            sectionServer = "Server & LAN",
            sectionHistory = "Wake History",
            scanLan = "Scan LAN",
            scanningLan = "Scanning...",
            clear = "Clear",
            emptySaved = "No saved devices yet.\nEnter a MAC address on Home and tap Save.",
            emptyServerUnconfigured = "No server configured.\nOpen Settings to add an FRP or public IP server.",
            emptyServerDevices = "No server devices yet.\nTap \"Scan LAN\" above to refresh.",
            serverSavedHeader = "Saved on Server",
            serverTag = "Server",
            lanOnlineHeader = "Discovered on LAN",
            emptyHistory = "No wake history yet.",
            modeBadgeServer = "Server",
            modeBadgeDirect = "Direct",
            footerLocalTitle = "Stored Locally",
            footerLocalSub = "Devices & history ready offline",
            footerServerNone = "No Server",
            langSectionTitle = "Language",
            langSectionSub = "Follow system or switch between English and Chinese",
            langAuto = "System",
            langZh = "中文",
            langEn = "English",
            remoteSectionTitle = "Remote Servers",
            remoteSectionSub = "Connect to your Relax WakeOnLan server via FRP or public IP",
            emptyServers = "No remote servers added yet",
            activeTag = "Active",
            addServerBtn = "Add Server",
            directSectionTitle = "Direct WoL Defaults",
            directSectionSub = "Default UDP parameters when waking directly over local Wi-Fi",
            labelDefaultBroadcast = "Default Broadcast",
            labelUdpPort = "UDP Port",
            labelRepeatCount = "Repeat (1-10)",
            saveParamsBtn = "Save Settings",
            aboutTitle = "About Relax WakeOnLan",
            aboutDesc = "Relax WakeOnLan v1.0.0 · Direct LAN UDP WoL & Remote Server Relay",
            dialogAddServerTitle = "Add Remote Server",
            dialogEditServerTitle = "Edit Server",
            dialogNameLabel = "Name",
            dialogNamePh = "e.g. Home NAS / Router",
            dialogUrlLabel = "Server URL (FRP / Public IP)",
            dialogTestBtn = "Test",
            dialogTestingBtn = "Testing...",
            dialogCancel = "Cancel",
            dialogSave = "Save",
            dialogDefaultServerName = "My Server",
            dialogRenameTitle = "Rename Device",
            dialogNewNameLabel = "New Name",
            dialogNewNamePh = "Enter device name",
            dialogConfirm = "Confirm"
        )
    } else {
        UiStrings(
            isEnglish = false,
            appTitle = "轻醒",
            subtitleDirect = "直接 WoL · 局域网广播",
            subtitleServerNone = "服务端中继 · 未配置",
            subtitleServerPrefix = "服务端中继 · ",
            openMenuDesc = "打开菜单",
            closeDesc = "关闭",
            backDesc = "返回",
            settingsTitle = "设置",
            unnamedTarget = "未命名目标设备",
            unnamedDevice = "未命名设备",
            wakeBtnIdle = "一键唤醒",
            wakeBtnSending = "发送中",
            wakeBtnSuccess = "已发送",
            wakeBtnRetry = "重试",
            wakeDefaultStatus = "点击一键唤醒",
            namePlaceholder = "输入设备名称（可重命名）",
            counterNew = "新建",
            labelMac = "MAC 地址",
            labelIp = "目标 IP / 广播地址",
            labelPort = "端口",
            btnSaveDevice = "保存设备",
            btnUpdateDevice = "更新保存",
            btnServerDevices = "服务端设备",
            btnSavedList = "已保存列表",
            newDeviceDesc = "新建设备",
            serverPillConfigure = "尚未配置服务端 · 点此添加",
            serverPillSwitchSuffix = " · 点击切换或配置",
            modeDirect = "直接 WoL",
            modeServer = "连接服务端",
            btnNewDevice = "新建设备",
            searchPlaceholder = "搜索设备、MAC 或历史",
            tabSaved = "已保存",
            tabServer = "服务端列表",
            tabHistory = "历史记录",
            sectionSaved = "已保存设备",
            sectionServer = "服务端与局域网",
            sectionHistory = "唤醒历史",
            scanLan = "扫描内网",
            scanningLan = "扫描中...",
            clear = "清空",
            emptySaved = "还没有保存的设备\n在主页填好 MAC 后点击保存即可",
            emptyServerUnconfigured = "尚未配置服务端\n点击右下角齿轮添加 FRP / 公网服务端",
            emptyServerDevices = "暂未获取到服务端设备\n点击上方「扫描内网」刷新列表",
            serverSavedHeader = "服务端已保存",
            serverTag = "服务端",
            lanOnlineHeader = "局域网在线发现",
            emptyHistory = "暂无唤醒历史记录",
            modeBadgeServer = "服务端",
            modeBadgeDirect = "直连",
            footerLocalTitle = "保存在本机",
            footerLocalSub = "设备与历史，随时唤醒",
            footerServerNone = "未连接服务端",
            langSectionTitle = "界面语言 / Language",
            langSectionSub = "支持跟随系统或手动切换中文 / English",
            langAuto = "跟随系统",
            langZh = "中文",
            langEn = "English",
            remoteSectionTitle = "远程服务端",
            remoteSectionSub = "连接你通过 FRP 或公网 IP 开放的 Relax WakeOnLan 服务端",
            emptyServers = "尚未添加任何服务端",
            activeTag = "当前",
            addServerBtn = "添加服务端",
            directSectionTitle = "直接 WoL 默认设置",
            directSectionSub = "本机在局域网 Wi-Fi 下直接发送魔术包的默认参数",
            labelDefaultBroadcast = "默认广播地址",
            labelUdpPort = "UDP 端口",
            labelRepeatCount = "连发包数 (1-10)",
            saveParamsBtn = "保存参数",
            aboutTitle = "关于轻醒 Relax WakeOnLan",
            aboutDesc = "Relax WakeOnLan v1.0.0 · 支持直接局域网 UDP 魔术包与远程服务端中继唤醒",
            dialogAddServerTitle = "添加远程服务端",
            dialogEditServerTitle = "编辑服务端",
            dialogNameLabel = "名称",
            dialogNamePh = "例如：家庭 NAS / 软路由",
            dialogUrlLabel = "服务端地址 (FRP / 公网 IP)",
            dialogTestBtn = "测试连接",
            dialogTestingBtn = "测试中...",
            dialogCancel = "取消",
            dialogSave = "保存",
            dialogDefaultServerName = "我的服务端",
            dialogRenameTitle = "重命名设备",
            dialogNewNameLabel = "新名称",
            dialogNewNamePh = "输入设备名称",
            dialogConfirm = "确定"
        )
    }
}

val LocalStrings = staticCompositionLocalOf { resolveStrings(AppLanguage.AUTO) }
