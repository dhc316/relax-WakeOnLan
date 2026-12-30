import SwiftUI

struct HomeView: View {
    @EnvironmentObject var vm: AppViewModel
    @EnvironmentObject var locale: AppLocale
    let onOpenDrawer: () -> Void
    let onOpenSettings: () -> Void

    private var activeList: [SavedDevice] {
        (vm.mode == .server && !vm.serverDevices.isEmpty) ? vm.serverDevices : vm.savedDevices
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(locale.text("轻醒", "Relax WakeOnLan"))
                        .font(.system(size: 22, weight: .medium))
                        .foregroundColor(Ink.title)
                    Text(
                        vm.mode == .direct
                            ? locale.text("直接 WoL · 局域网广播", "Direct WoL · Local Broadcast")
                            : (vm.activeServer.map { locale.text("服务端中继 · \($0.name)", "Server Relay · \($0.name)") }
                                ?? locale.text("服务端中继 · 未配置", "Server Relay · Not configured"))
                    )
                    .font(.system(size: 12.5))
                    .foregroundColor(Ink.muted)
                }
                Spacer()
                CircleActionButton(systemImage: "line.3.horizontal", action: onOpenDrawer)
            }
            .padding(.horizontal, 20)
            .padding(.top, 12)
            .padding(.bottom, 8)

            ScrollView(showsIndicators: false) {
                VStack(spacing: 18) {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(vm.mode == .server ? Ink.green : Ink.blue)
                            .frame(width: 7, height: 7)
                        Text(vm.draftName.isEmpty ? (vm.draftMac.isEmpty ? locale.text("未命名目标设备", "Unnamed Target") : vm.draftMac) : vm.draftName)
                            .font(.system(size: 13, weight: .medium))
                            .foregroundColor(Ink.dark)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 6)
                    .background(Ink.card.opacity(0.9))
                    .clipShape(Capsule())

                    ZStack {
                        Circle()
                            .fill(Ink.card.opacity(0.8))
                            .frame(width: 184, height: 184)
                            .shadow(color: Ink.dark.opacity(0.08), radius: 16, y: 6)

                        Button(action: { vm.wakeCurrentTarget() }) {
                            VStack(spacing: 8) {
                                Image(systemName: "power")
                                    .font(.system(size: 42, weight: .medium))
                                Text(powerLabel)
                                    .font(.system(size: 13.5, weight: .semibold))
                            }
                            .foregroundColor(.white)
                            .frame(width: 152, height: 152)
                            .background(powerGradient)
                            .clipShape(Circle())
                            .shadow(color: Ink.blue.opacity(0.28), radius: 18, y: 8)
                        }
                        .buttonStyle(.plain)
                    }

                    Text(locale.tr(vm.wakeStatusText))
                        .font(.system(size: 13.5))
                        .foregroundColor(statusColor)

                    if !activeList.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(activeList.prefix(8)) { dev in
                                    let selected = dev.id == vm.selectedDeviceId
                                    Button(action: { vm.selectSavedDevice(dev) }) {
                                        Text(dev.name.isEmpty ? dev.mac : dev.name)
                                            .font(.system(size: 12.5, weight: selected ? .semibold : .medium))
                                            .foregroundColor(selected ? .white : Ink.muted)
                                            .padding(.horizontal, 14)
                                            .padding(.vertical, 8)
                                            .background(selected ? Ink.blue : Ink.card.opacity(0.9))
                                            .clipShape(Capsule())
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }

                    VStack(spacing: 12) {
                        HStack(spacing: 10) {
                            Circle().fill(Ink.blue).frame(width: 8, height: 8)
                            TextField(locale.text("输入设备名称（可重命名）", "Device name (editable)"), text: $vm.draftName)
                                .font(.system(size: 15.5, weight: .semibold))
                                .foregroundColor(Ink.dark)
                            Image(systemName: "pencil")
                                .font(.system(size: 13))
                                .foregroundColor(Ink.muted)
                        }
                        Divider().background(Ink.line)

                        FlatInputField(label: locale.text("MAC 地址", "MAC Address"), placeholder: "AA:BB:CC:DD:EE:FF", text: $vm.draftMac, mono: true)

                        HStack(spacing: 8) {
                            FlatInputField(label: locale.text("目标 IP / 广播地址", "Target IP / Broadcast"), placeholder: "255.255.255.255", text: $vm.draftIp, mono: true)
                            FlatInputField(label: locale.text("端口", "Port"), placeholder: "9", text: $vm.draftPort, mono: true)
                                .frame(width: 66)
                            FlatInputField(label: locale.text("探测", "Probe"), placeholder: locale.text("自动", "Auto"), text: $vm.draftProbePort, mono: true)
                                .frame(width: 68)
                        }

                        HStack {
                            Button(action: { vm.saveCurrentDraft() }) {
                                Label(
                                    vm.selectedDeviceId == nil
                                        ? locale.text("保存设备", "Save Device")
                                        : locale.text("更新保存", "Update"),
                                    systemImage: "checkmark"
                                )
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundColor(Ink.blue)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 9)
                                .background(Ink.blue.opacity(0.12))
                                .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
                            }
                            .buttonStyle(.plain)

                            Button(action: onOpenDrawer) {
                                Label(
                                    vm.mode == .server
                                        ? locale.text("服务端列表", "Server List")
                                        : locale.text("已保存", "Saved"),
                                    systemImage: "list.bullet"
                                )
                                .font(.system(size: 13, weight: .medium))
                                .foregroundColor(Ink.dark)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 9)
                                .background(Ink.pale)
                                .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
                            }
                            .buttonStyle(.plain)

                            Spacer()

                            Button(action: { vm.createNewBlankDraft() }) {
                                Image(systemName: "plus")
                                    .font(.system(size: 15, weight: .medium))
                                    .foregroundColor(Ink.muted)
                                    .frame(width: 36, height: 36)
                                    .background(Ink.pale)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.top, 2)
                    }
                    .padding(18)
                    .background(Ink.card)
                    .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
                    .shadow(color: Ink.dark.opacity(0.08), radius: 16, y: 6)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 12)
            }

            VStack(spacing: 8) {
                if vm.mode == .server {
                    Button(action: onOpenSettings) {
                        HStack(spacing: 8) {
                            Circle()
                                .fill(vm.serverConnected ? Ink.green : (vm.activeServer == nil ? Ink.danger : Ink.blue))
                                .frame(width: 8, height: 8)
                            Text(
                                vm.activeServer.map { locale.text("\($0.name) · 点击配置", "\($0.name) · Tap to switch") }
                                    ?? locale.text("尚未配置服务端 · 点此添加", "No server configured · Tap to add")
                            )
                            .font(.system(size: 12.5))
                            .foregroundColor(Ink.dark)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(Ink.card.opacity(0.92))
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }

                HStack(spacing: 4) {
                    modeButton(title: locale.text("直接 WoL", "Direct WoL"), icon: "wifi", target: .direct)
                    modeButton(title: locale.text("连接服务端", "Server Relay"), icon: "globe", target: .server)
                }
                .padding(5)
                .background(Ink.card.opacity(0.92))
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                .shadow(color: Ink.dark.opacity(0.08), radius: 12, y: 4)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
        }
    }

    private func modeButton(title: String, icon: String, target: WakeMode) -> some View {
        let selected = vm.mode == target
        return Button(action: { vm.setMode(target) }) {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 14))
                Text(title).font(.system(size: 13.5, weight: selected ? .semibold : .medium))
            }
            .foregroundColor(selected ? .white : Ink.muted)
            .frame(maxWidth: .infinity)
            .frame(height: 40)
            .background(selected ? Ink.blue : .clear)
            .clipShape(RoundedRectangle(cornerRadius: 17, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private var powerLabel: String {
        if vm.wakeState == .sending { return locale.text("发送中", "Sending") }
        if vm.isWaitingOnline { return locale.text("等待上线", "Booting...") }
        if vm.hostConfirmedOnline { return locale.text("已上线", "Online") }
        switch vm.wakeState {
        case .idle: return locale.text("一键唤醒", "Wake Up")
        case .sending: return locale.text("发送中", "Sending")
        case .success: return locale.text("已发送", "Sent")
        case .error: return locale.text("重试", "Retry")
        }
    }

    private var powerGradient: LinearGradient {
        switch vm.wakeState {
        case .success:
            return LinearGradient(colors: [Color(red: 0x6C/255, green: 0xA0/255, blue: 0x96/255), Ink.green], startPoint: .topLeading, endPoint: .bottomTrailing)
        case .error:
            return LinearGradient(colors: [Color(red: 0xD5/255, green: 0x71/255, blue: 0x7E/255), Ink.danger], startPoint: .topLeading, endPoint: .bottomTrailing)
        default:
            return LinearGradient(colors: [Color(red: 0x63/255, green: 0x7C/255, blue: 0xD1/255), Ink.blue], startPoint: .topLeading, endPoint: .bottomTrailing)
        }
    }

    private var statusColor: Color {
        switch vm.wakeState {
        case .success: return Ink.green
        case .error: return Ink.danger
        default: return Ink.muted
        }
    }
}
