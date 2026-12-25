import SwiftUI
import VoxifyKit

@main
struct VoxifyMain: App {
    @Environment(\.scenePhase) private var phase

    init() { Voxify.shared.start() }

    var body: some Scene {
        WindowGroup {
            Screens()
                .ignoresSafeArea(.all)
                .onOpenURL { Voxify.shared.open(url: $0) }
        }
        .onChange(of: phase) { now in
            if now == .active { Voxify.shared.foreground(); takeShared() }
            if now == .background { Voxify.shared.background() }
        }
    }

    /// What was sent to Voxify from other apps waits in a drawer that both can reach.
    private func takeShared() {
        guard let drawer = UserDefaults(suiteName: "group.ro.voxify.app"), let all = drawer.stringArray(forKey: "shared"), !all.isEmpty else { return }
        drawer.removeObject(forKey: "shared")
        all.forEach { Voxify.shared.openText(text: $0) }
    }
}

struct Screens: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { Voxify.shared.controller() }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
