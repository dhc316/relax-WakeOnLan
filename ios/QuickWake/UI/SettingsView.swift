import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var vm: AppViewModel
    let onBack: () -> Void
    let onAddServer: () -> Void
    let onEditServer: (ServerProfile) -> Void

    @State private var broadcast = "255.255.255.255"
    @State private var portText = "9"
    @State private var repeatText = "3"

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 16) {
                CircleActionButton(systemImage: "arrow.left", action: onBack)
                Text("设置")
                    .font(.system(size: 22, weight: .medium))
                    .foregroundColor(Ink.title)
                Spacer()
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)

            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 22) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("远程服务端").font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                        Text("连接通过 FRP 或公网 IP 开放的轻醒服务端").font(.system(size: 12.5)).foregroundColor(Ink.muted)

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

                            Button(action: onAddServer) {
                                Label("添加服务端", systemImage: "plus")
                                    .font(.system(size: 14.5, weight: .semibold))
                                    .foregroundColor(Ink.blue)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 14)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.horizontal, 16)
                        .background(Ink.card)
                        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("直接 WoL 参数").font(.system(size: 15, weight: .semibold)).foregroundColor(Ink.dark)
                        VStack(spacing: 12) {
                            FlatInputField(label: "默认广播地址", placeholder: "255.255.255.255", text: $broadcast, mono: true)
                            HStack(spacing: 10) {
                                FlatInputField(label: "UDP 端口", placeholder: "9", text: $portText, mono: true)
                                FlatInputField(label: "连发次数", placeholder: "3", text: $repeatText, mono: true)
                            }
                            HStack {
                                Spacer()
                                Button("保存参数") {
                                    vm.updateDirectSettings(
                                        broadcast: broadcast.isEmpty ? "255.255.255.255" : broadcast,
                                        port: Int(portText) ?? 9,
                                        repeatCount: Int(repeatText) ?? 3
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
    }
}
