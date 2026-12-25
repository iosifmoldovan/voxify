import UIKit
// Only this one: the shared code has classes such as Context and Uri, which would be mistaken for those of Apple.
import class VoxifyKit.Voxify

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        Voxify.shared.start()
        #if DEBUG
        // Books for the walk through the screens in the simulator.
        ProcessInfo.processInfo.environment["VOXIFY_OPEN"]?.split(separator: "|").forEach { Voxify.shared.open(url: URL(fileURLWithPath: String($0))) }
        #endif
        return true
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = Voxify.shared.controller()
        window.makeKeyAndVisible()
        self.window = window
        open(options.urlContexts)
    }
    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) { open(contexts) }
    private func open(_ contexts: Set<UIOpenURLContext>) { contexts.forEach { Voxify.shared.open(url: $0.url) } }

    func sceneDidBecomeActive(_ scene: UIScene) { Voxify.shared.foreground(); takeShared() }
    func sceneDidEnterBackground(_ scene: UIScene) { Voxify.shared.background() }

    /// What was sent to Voxify from other apps waits in a drawer that both can reach.
    private func takeShared() {
        guard let drawer = UserDefaults(suiteName: "group.ro.voxify.app"), let all = drawer.stringArray(forKey: "shared"), !all.isEmpty else { return }
        drawer.removeObject(forKey: "shared")
        all.forEach { Voxify.shared.openText(text: $0) }
    }
}
