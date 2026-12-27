import SwiftUI

struct DrawerView: View {
    @EnvironmentObject var vm: AppViewModel
    @EnvironmentObject var locale: AppLocale
    let onClose: () -> Void
    let onOpenSettings: () -> Void

    @State private var tab: DrawerTab = .saved
    @State private var search = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(locale.text("轻醒", "Relax WakeOnLan"))
                    .font(.system(size: 20, weight: .medium))
                    .foregroundColor(Ink.title)
                Spacer()
                CircleActionButton(systemImage: "xmark", action: onClose)
            }

            Button(action: {
                vm.createNewBlankDraft()
                onClose()
            }) {
                Label(locale.text("新建设备", "New Device"), systemImage: "plus")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity)
                    .frame(height: 48)
                    .background(Ink.blue)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)

            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundColor(Ink.muted)
                TextField(locale.text("搜索设备、MAC 或历史", "Search devices, MAC, or history"), text: $search)
                    .font(.system(size: 14))
                    .foregroundColor(Ink.dark)
            }
            .padding(.horizontal, 14)
            .frame(height: 42)
            .background(Color.white.opacity(0.8))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

            Picker("List", selection: $tab) {
                Text(locale.text("已保存", "Saved")).tag(DrawerTab.saved)
                Text(locale.text("服务端", "Server")).tag(DrawerTab.serverOnline)
                Text(locale.text("历史", "History")).tag(DrawerTab.history)
            }
            .pickerStyle(.segmented)

            ScrollView(showsIndicators: false) {
                LazyVStack(spacing: 8) {
                    switch tab {
                    case .saved:
                        ForEach(vm.savedDevices.filter { matches($0.name, $0.mac, $0.ip) }) { dev in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(dev.name.isEmpty ? locale.text("未命名", "Unnamed") : dev.name)
                                        .font(.system(size: 14.5, weight: .semibold))
                                        .foregroundColor(Ink.dark)
                                    Text("\(dev.mac) · \(dev.ip)")
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundColor(Ink.muted)
                                }
                                Spacer()
                                Button(action: { vm.deleteSavedDevice(dev.id) }) {
                                    Image(systemName: "trash").foregroundColor(Ink.muted)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(13)
                            .background(dev.id == vm.selectedDeviceId ? Ink.pale : Color.clear)
                            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .onTapGesture {
                                vm.selectSavedDevice(dev)
                                onClose()
                            }
                        }

                    case .serverOnline:
                        HStack {
                            Text(locale.text("服务端与内网设备", "Server & LAN Devices"))
                                .font(.system(size: 12))
                                .foregroundColor(Ink.muted)
                            Spacer()
                            Button(locale.text("刷新扫描", "Scan LAN")) { vm.refreshServerData(scanLan: true) }
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundColor(Ink.blue)
                        }
                        if let warn = vm.lanWarning, !warn.isEmpty {
                            Text(locale.tr(warn))
                                .font(.system(size: 12))
                                .foregroundColor(Ink.danger)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        ForEach(vm.serverDevices.filter { matches($0.name, $0.mac, $0.ip) }) { dev in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(dev.name.isEmpty ? locale.text("未命名", "Unnamed") : dev.name)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(Ink.dark)
                                    Text("\(dev.mac) · \(dev.ip)")
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundColor(Ink.muted)
                                }
                                Spacer()
                                Button(action: { vm.deleteSavedDevice(dev.id) }) {
                                    Image(systemName: "trash").foregroundColor(Ink.muted)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(12)
                            .background(Color.white.opacity(0.7))
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .onTapGesture {
                                vm.selectSavedDevice(dev)
                                onClose()
                            }
                        }
                        ForEach(vm.onlineLanDevices.filter { matches($0.hostname, $0.mac, $0.ip) }) { lan in
                            HStack {
                                Circle().fill(lan.online ? Ink.green : Ink.muted).frame(width: 8, height: 8)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(lan.hostname.isEmpty ? lan.ip : lan.hostname)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(Ink.dark)
                                    Text("\(lan.ip) · \(lan.mac)")
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundColor(Ink.muted)
                                }
                                Spacer()
                                Button(action: { vm.wakeOnlineDevice(lan) }) {
                                    Image(systemName: "power").foregroundColor(Ink.blue)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(12)
                            .background(Color.white.opacity(0.7))
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .onTapGesture {
                                vm.selectOnlineDevice(lan)
                                onClose()
                            }
                        }

                    case .history:
                        if !vm.history.isEmpty {
                            HStack {
                                Spacer()
                                Button(locale.text("清空历史", "Clear")) { vm.clearHistory() }
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundColor(Ink.blue)
                            }
                        }
                        ForEach(vm.history.filter { matches($0.deviceName, $0.mac, $0.ip) }) { item in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.deviceName.isEmpty ? item.mac : item.deviceName)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(Ink.dark)
                                    Text("\(item.mac) · \(item.success ? locale.text("已发送", "Sent") : locale.text("失败", "Failed"))")
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundColor(item.success ? Ink.green : Ink.danger)
                                }
                                Spacer()
                                Image(systemName: "arrow.clockwise").foregroundColor(Ink.blue)
                            }
                            .padding(12)
                            .background(Color.white.opacity(0.7))
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .onTapGesture {
                                vm.replayHistory(item)
                            }
                        }
                    }
                }
            }

            Divider().background(Ink.line)

            HStack {
                Circle().fill(Ink.green).frame(width: 9, height: 9)
                VStack(alignment: .leading, spacing: 2) {
                    Text(vm.mode == .direct ? locale.text("保存在本机", "Stored Locally") : (vm.activeServer?.name ?? locale.text("未连接服务端", "No Server")))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(Ink.dark)
                    Text(vm.mode == .direct ? locale.text("设备与历史，随时唤醒", "Devices & history ready offline") : locale.tr(vm.serverStatusText))
                        .font(.system(size: 11.5))
                        .foregroundColor(Ink.muted)
                }
                Spacer()
                CircleActionButton(systemImage: "gearshape", action: onOpenSettings)
            }
        }
        .padding(20)
        .frame(width: min(UIScreen.main.bounds.width * 0.85, 340))
        .frame(maxHeight: .infinity)
        .background(Ink.drawer)
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
    }

    private func matches(_ a: String, _ b: String, _ c: String) -> Bool {
        let q = search.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if q.isEmpty { return true }
        return a.lowercased().contains(q) || b.lowercased().contains(q) || c.lowercased().contains(q)
    }
}
