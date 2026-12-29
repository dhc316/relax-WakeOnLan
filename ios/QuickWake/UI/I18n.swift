import Foundation
import SwiftUI

enum AppLanguage: String, CaseIterable, Identifiable {
    case auto, zh, en
    var id: String { rawValue }
}

@MainActor
final class AppLocale: ObservableObject {
    @Published var language: AppLanguage {
        didSet {
            UserDefaults.standard.set(language.rawValue, forKey: "relax_wol_ios_lang")
        }
    }

    init() {
        let saved = UserDefaults.standard.string(forKey: "relax_wol_ios_lang")
        self.language = AppLanguage(rawValue: saved ?? "auto") ?? .auto
    }

    var isEnglish: Bool {
        switch language {
        case .en: return true
        case .zh: return false
        case .auto:
            let preferred = Locale.preferredLanguages.first?.lowercased() ?? "en"
            return !preferred.hasPrefix("zh")
        }
    }

    func text(_ zh: String, _ en: String) -> String {
        isEnglish ? en : zh
    }

    func tr(_ raw: String) -> String {
        guard isEnglish, !raw.isEmpty else { return raw }
        let map: [String: String] = [
            "点击一键唤醒": "Tap to wake target device",
            "正在发送唤醒信号": "Sending magic packet...",
            "未连接服务端": "Not connected to server",
            "设备已保存": "Device saved",
            "设备已删除": "Device deleted",
            "设备名称不能为空": "Device name cannot be empty",
            "请先配置服务端": "Please configure a server first",
            "请输入有效的 MAC 地址": "Please enter a valid MAC address",
            "请输入有效的 IPv4 地址": "Please enter a valid IPv4 address",
            "参数已保存": "Settings saved",
            "魔术包已发送，正在等待主机上线...": "Packet sent, waiting for host to boot...",
            "主机已上线": "Host is online!",
            "魔术包已发送（主机暂未响应探测）": "Packet sent (host did not reply yet)",
        ]
        if let hit = map[raw] { return hit }
        if raw.hasPrefix("连接成功：") {
            return "Connected: " + raw.dropFirst("连接成功：".count)
        }
        if raw.hasPrefix("已连接 ") {
            return "Connected to " + raw.dropFirst("已连接 ".count)
        }
        return raw
    }
}
