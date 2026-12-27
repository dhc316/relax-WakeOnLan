import SwiftUI

struct ServerEditorSheet: View {
    @EnvironmentObject var vm: AppViewModel
    @EnvironmentObject var locale: AppLocale
    @Environment(\.dismiss) private var dismiss

    let initial: ServerProfile?

    @State private var name = ""
    @State private var baseUrl = ""
    @State private var apiKey = ""
    @State private var testMessage: String? = nil
    @State private var testOk = false
    @State private var testing = false

    var body: some View {
        NavigationView {
            VStack(spacing: 14) {
                FlatInputField(label: locale.text("名称", "Name"), placeholder: locale.text("家庭 NAS / 软路由", "Home NAS / Router"), text: $name)
                FlatInputField(label: locale.text("服务端地址 (FRP / 公网 IP)", "Server URL (FRP / Public IP)"), placeholder: "http://1.2.3.4:18787", text: $baseUrl, mono: true)
                FlatInputField(label: "API Key", placeholder: "qw_...", text: $apiKey, mono: true)

                if let msg = testMessage {
                    Text(locale.tr(msg))
                        .font(.system(size: 13))
                        .foregroundColor(testOk ? Ink.green : Ink.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background((testOk ? Ink.green : Ink.danger).opacity(0.1))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }

                HStack {
                    Button(testing ? locale.text("测试中...", "Testing...") : locale.text("测试连接", "Test Connection")) {
                        let reqUrl = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
                        let reqKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
                        testing = true
                        testMessage = nil
                        vm.testServer(baseUrl: reqUrl, apiKey: reqKey) { ok, msg in
                            testing = false
                            if baseUrl.trimmingCharacters(in: .whitespacesAndNewlines) == reqUrl &&
                                apiKey.trimmingCharacters(in: .whitespacesAndNewlines) == reqKey {
                                testOk = ok
                                testMessage = msg
                            }
                        }
                    }
                    .disabled(testing || baseUrl.isEmpty)

                    Spacer()

                    Button(locale.text("保存", "Save")) {
                        let ok = vm.upsertServer(
                            id: initial?.id,
                            name: name.isEmpty ? locale.text("我的服务端", "My Server") : name,
                            baseUrl: baseUrl,
                            apiKey: apiKey
                        )
                        if ok { dismiss() }
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .background(Ink.blue)
                    .clipShape(Capsule())
                    .disabled(baseUrl.isEmpty || apiKey.isEmpty)
                }
                Spacer()
            }
            .padding(20)
            .navigationTitle(initial == nil ? locale.text("添加服务端", "Add Server") : locale.text("编辑服务端", "Edit Server"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(locale.text("关闭", "Close")) { dismiss() }
                }
            }
        }
        .onAppear {
            if let s = initial {
                name = s.name
                baseUrl = s.baseUrl
                apiKey = s.apiKey
            }
        }
    }
}
