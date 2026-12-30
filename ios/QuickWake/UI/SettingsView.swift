import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var vm: AppViewModel
    @EnvironmentObject var locale: AppLocale
    let onBack: () -> Void
    let onAddServer: () -> Void
    let onEditServer: (ServerProfile) -> Void

    @State private var broadcast = "255.255.255.255"
    @State private var portText = "9"
    @State private var repeatText = "3"
    @State private var pairingText = ""
    @State private var showPairingPrompt = false

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 16) {
                CircleActionButton(systemImage: "arrow.left", action: onBack)
                Text(locale.text("设置", "Settings"))
                    .font(.system(size: 22, weight: .medium))
                    .foregroundColor(Ink.title)
                Spacer()
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)

            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 22) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(locale.text("界面语言 / Language", "Language")).font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                        Picker("Language", selection: $locale.language) {
                            Text(locale.text("跟随系统", "System")).tag(AppLanguage.auto)
                            Text("中文").tag(AppLanguage.zh)
                            Text("English").tag(AppLanguage.en)
                        }
                        .pickerStyle(.segmented)
                        .padding(12)
                        .background(Ink.card)
                        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text(locale.text("远程服务端", "Remote Servers")).font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                        Text(locale.text("连接通过 FRP 或公网 IP 开放的 Relax WakeOnLan 服务端", "Connect to your Relax WakeOnLan server via FRP or public IP"))
                            .font(.system(size: 12.5))
                            .foregroundColor(Ink.muted)

                        VStack(spacing: 0) {
                            ForEach(vm.servers) { srv in
                                HStack(spacing: 12) {
                                    Image(systemName: "globe")
                                        .foregroundColor(Ink.blue)
                                        .frame(width: 40, height: 40)
                                        .background(Ink.pale)
                                        .clipShape(Circle())
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(srv.name).font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                                        Text(srv.baseUrl).font(.system(size: 12, design: .monospaced)).foregroundColor(Ink.muted)
                                    }
                                    Spacer()
                                    Button(action: { vm.deleteServer(srv.id) }) {
                                        Image(systemName: "trash").foregroundColor(Ink.muted)
                                    }.buttonStyle(.plain)
                                    Button(action: { onEditServer(srv) }) {
                                        Image(systemName: "chevron.right").foregroundColor(Ink.muted)
                                    }.buttonStyle(.plain)
                                }
                                .padding(.vertical, 12)
                                .contentShape(Rectangle())
                                .onTapGesture { vm.selectServer(srv.id) }
                                Divider().background(Ink.line)
                            }

                            HStack(spacing: 0) {
                                Button(action: onAddServer) {
                                    Label(locale.text("添加服务端", "Add Server"), systemImage: "plus")
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(Ink.blue)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 14)
                                }
                                .buttonStyle(.plain)

                                Divider().frame(height: 20).background(Ink.line)

                                Button(action: { showPairingPrompt = true }) {
                                    Label(locale.text("导入配对链接", "Paste Pairing"), systemImage: "qrcode")
                                        .font(.system(size: 14, weight: .medium))
                                        .foregroundColor(Ink.dark)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 14)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 16)
                        .background(Ink.card)
                        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                    }

                    if vm.activeServer != nil && !vm.schedules.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(locale.text("定时唤醒计划（Cron）", "Scheduled Wake (Cron)"))
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(Ink.dark)
                            VStack(spacing: 0) {
                                ForEach(vm.schedules) { sch in
                                    HStack(spacing: 10) {
                                        Toggle("", isOn: Binding(
                                            get: { sch.enabled },
                                            set: { _ in vm.toggleSchedule(sch.id) }
                                        ))
                                        .labelsHidden()
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text("\(sch.name) · \(sch.cron)")
                                                .font(.system(size: 14, weight: .semibold))
                                                .foregroundColor(Ink.dark)
                                            Text(sch.mac)
                                                .font(.system(size: 11.5, design: .monospaced))
                                                .foregroundColor(Ink.muted)
                                        }
                                        Spacer()
                                        Button(locale.text("执行", "Run")) { vm.runSchedule(sch.id) }
                                            .font(.system(size: 12.5, weight: .semibold))
                                            .foregroundColor(Ink.blue)
                                        Button(action: { vm.deleteSchedule(sch.id) }) {
                                            Image(systemName: "trash").foregroundColor(Ink.muted)
                                        }.buttonStyle(.plain)
                                    }
                                    .padding(.vertical, 11)
                                    Divider().background(Ink.line)
                                }
                            }
                            .padding(.horizontal, 16)
                            .background(Ink.card)
                            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text(locale.text("直接 WoL 参数", "Direct WoL Defaults")).font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                        VStack(spacing: 12) {
                            FlatInputField(label: locale.text("默认广播地址", "Default Broadcast"), placeholder: "255.255.255.255", text: $broadcast, mono: true)
                            HStack(spacing: 10) {
                                FlatInputField(label: locale.text("UDP 端口", "UDP Port"), placeholder: "9", text: $portText, mono: true)
                                FlatInputField(label: locale.text("连发次数", "Repeat"), placeholder: "3", text: $repeatText, mono: true)
                            }
                            HStack {
                                Spacer()
                                Button(locale.text("保存参数", "Save Settings")) {
                                    vm.updateDirectSettings(
                                        broadcast: broadcast.trimmingCharacters(in: .whitespacesAndNewlines),
                                        port: Int(portText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? -1,
                                        repeatCount: Int(repeatText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? -1
                                    )
                                }
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 20)
                                .padding(.vertical, 11)
                                .background(Ink.blue)
                                .clipShape(Capsule())
                            }
                        }
                        .padding(18)
                        .background(Ink.card)
                        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                    }
                }
                .padding(20)
            }
        }
        .onAppear {
            broadcast = vm.directSettings.defaultBroadcast
            portText = String(vm.directSettings.defaultPort)
            repeatText = String(vm.directSettings.repeatCount)
        }
        .alert(locale.text("导入配对链接", "Import Pairing Link"), isPresented: $showPairingPrompt) {
            TextField("relaxwol://pair?url=...&key=...", text: $pairingText)
            Button(locale.text("取消", "Cancel"), role: .cancel) { pairingText = "" }
            Button(locale.text("导入", "Import")) {
                _ = vm.importPairingPayload(pairingText)
                pairingText = ""
            }
        }
    }
}
