import SwiftUI

@main
struct QuickWakeApp: App {
    @StateObject private var vm = AppViewModel()
    @StateObject private var locale = AppLocale()

    var body: some Scene {
        WindowGroup {
            RootContainerView()
                .environmentObject(vm)
                .environmentObject(locale)
                .preferredColorScheme(.light)
                .onOpenURL { url in
                    if url.scheme?.lowercased() == "relaxwol" {
                        vm.importPairingPayload(url.absoluteString)
                    }
                }
        }
    }
}

struct RootContainerView: View {
    @EnvironmentObject var vm: AppViewModel
    @EnvironmentObject var locale: AppLocale
    @State private var showDrawer = false
    @State private var showSettings = false
    @State private var showServerEditor = false
    @State private var editingServer: ServerProfile? = nil

    var body: some View {
        ZStack(alignment: .leading) {
            MistBackground()

            if showSettings {
                SettingsView(
                    onBack: { showSettings = false },
                    onAddServer: {
                        editingServer = nil
                        showServerEditor = true
                    },
                    onEditServer: { srv in
                        editingServer = srv
                        showServerEditor = true
                    }
                )
            } else {
                HomeView(
                    onOpenDrawer: { withAnimation(.spring(response: 0.28, dampingFraction: 0.88)) { showDrawer = true } },
                    onOpenSettings: { showSettings = true }
                )
            }

            if showDrawer {
                Ink.dark.opacity(0.22)
                    .ignoresSafeArea()
                    .onTapGesture {
                        withAnimation(.easeOut(duration: 0.2)) { showDrawer = false }
                    }

                DrawerView(
                    onClose: { withAnimation(.easeOut(duration: 0.2)) { showDrawer = false } },
                    onOpenSettings: {
                        showDrawer = false
                        showSettings = true
                    }
                )
                .transition(.move(edge: .leading))
            }

            if let toast = vm.toastMessage {
                VStack {
                    Spacer()
                    Text(locale.tr(toast))
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundColor(.white)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(Ink.dark)
                        .clipShape(Capsule())
                        .padding(.bottom, 86)
                }
                .frame(maxWidth: .infinity)
                .allowsHitTesting(false)
            }
        }
        .sheet(isPresented: $showServerEditor) {
            ServerEditorSheet(initial: editingServer)
                .environmentObject(vm)
                .environmentObject(locale)
        }
    }
}
