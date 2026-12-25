import UIKit
import UniformTypeIdentifiers

/// Takes an article or a text from another app and leaves it for Voxify, which makes a book of it when it is opened.
final class ShareController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let romanian = Locale.preferredLanguages.first?.hasPrefix("ro") ?? false
        let label = UILabel()
        label.text = romanian ? "Trimis. Îl găsești în Voxify." : "Sent. You will find it in Voxify."
        label.font = .preferredFont(forTextStyle: .headline)
        label.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(label)
        NSLayoutConstraint.activate([label.centerXAnchor.constraint(equalTo: view.centerXAnchor), label.centerYAnchor.constraint(equalTo: view.centerYAnchor)])

        let given = (extensionContext?.inputItems as? [NSExtensionItem])?.flatMap { $0.attachments ?? [] } ?? []
        let page = given.first { $0.hasItemConformingToTypeIdentifier(UTType.url.identifier) }
        let text = given.first { $0.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) }
        guard let item = page ?? text else { return finish() }
        let kind = page != nil ? UTType.url.identifier : UTType.plainText.identifier
        item.loadItem(forTypeIdentifier: kind) { value, _ in
            if let found = (value as? URL)?.absoluteString ?? value as? String, let drawer = UserDefaults(suiteName: "group.ro.voxify.app") {
                drawer.set((drawer.stringArray(forKey: "shared") ?? []) + [found], forKey: "shared")
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { self.finish() }
        }
    }
    private func finish() { extensionContext?.completeRequest(returningItems: nil) }
}
