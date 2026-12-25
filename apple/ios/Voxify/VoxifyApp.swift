import SwiftUI
import VoxifyKit

@main
struct VoxifyMain: App {
    @Environment(\.scenePhase) private var phase

    init() {
        Voxify.shared.start()
        #if DEBUG
        // Books for the walk through the screens in the simulator.
        ProcessInfo.processInfo.environment["VOXIFY_OPEN"]?.split(separator: "|").forEach { Voxify.shared.open(url: URL(fileURLWithPath: String($0))) }
        #endif
    }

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
    func makeUIViewController(context: UIViewControllerRepresentableContext<Screens>) -> UIViewController { Voxify.shared.controller() }
    func updateUIViewController(_ controller: UIViewController, context: UIViewControllerRepresentableContext<Screens>) {}
}
