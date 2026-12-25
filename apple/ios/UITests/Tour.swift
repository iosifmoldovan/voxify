import XCTest

/// Walks through the app as a reader would and takes a picture of every screen. A step that is not found is told, and the walk goes on.
final class Tour: XCTestCase {
    private var app: XCUIApplication!
    private let env = ProcessInfo.processInfo.environment
    private var missing: [String] = []

    override func setUp() { continueAfterFailure = true }

    private func start(books: String? = nil) {
        app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(ro)", "-AppleLocale", "ro_RO"]
        if let books { app.launchEnvironment["VOXIFY_OPEN"] = books }
        app.launch()
        _ = app.wait(for: .runningForeground, timeout: 30)
        pause(4)
    }
    private func pause(_ s: Double) { Thread.sleep(forTimeInterval: s) }
    private func snap(_ name: String) {
        pause(0.8)
        let data = XCUIScreen.main.screenshot().image.jpegData(compressionQuality: 0.5)!
        try? data.write(to: URL(fileURLWithPath: "\(env["SHOTS"] ?? "/tmp")/\(name).jpg"))
    }
    private func find(_ label: String, _ wait: Double) -> XCUIElement? {
        let exact = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR identifier == %@", label, label)).firstMatch
        if exact.waitForExistence(timeout: wait) { return exact }
        let part = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", label)).firstMatch
        return part.exists ? part : nil
    }
    @discardableResult private func tap(_ label: String, wait: Double = 6) -> Bool {
        guard let e = find(label, wait) else { missing.append(label); print("MISSING \(label)"); return false }
        e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        pause(1.2)
        return true
    }
    private func at(_ x: Double, _ y: Double) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }
    private func labels(_ title: String) {
        let all = app.descendants(matching: .any).allElementsBoundByIndex.prefix(150).map { $0.label.isEmpty ? $0.identifier : $0.label }.filter { !$0.isEmpty }
        print("LABELS \(title): \(all.joined(separator: " | ").prefix(3000))")
    }

    func testA_Screens() {
        start(books: env["BOOKS"])
        pause(10)
        snap("01-home"); labels("home")
        tap("tab-library"); snap("02-library"); labels("library")
        tap("tab-plan"); app.switches.firstMatch.tap(); pause(1); snap("03-reminder"); tap("Salvează", wait: 2)
        tap("tab-home"); tap("Setări")
        // A key that is not one: the answer of Google shows that the network and the drawer for keys work.
        tap("Cheia API"); app.typeText("proba"); tap("Salvează și testează"); pause(6); snap("07-wrong-key"); app.swipeDown()
        at(0.5, 0.8).press(forDuration: 0.02, thenDragTo: at(0.5, 0.05)); at(0.5, 0.8).press(forDuration: 0.02, thenDragTo: at(0.5, 0.05)); snap("08-settings-end")
        tap("Descarcă voci"); snap("08b-voices")
    }

    func testB_Sheet() {
        start()
        tap("tab-notes"); tap("Caiete"); tap("Foaie nouă"); pause(1)
        at(0.3, 0.35).press(forDuration: 0.02, thenDragTo: at(0.6, 0.5))
        tap("Foaia și trimiterea"); tap("Linii"); tap("Trimite caietul ca PDF"); pause(4); snap("05-share")
    }

    func testC_Listen() {
        start()
        tap("tab-library"); tap("Povestea casei"); tap("Ascultă"); pause(8); snap("20-player")
        tap("Citește"); pause(3); snap("21-follow"); labels("follow")
        at(0.4, 0.95).tap(); pause(1); tap("Notiță"); pause(1); snap("22-note"); labels("note")
        if tap("Spune notița", wait: 2) { pause(4); snap("23-speak"); tap("Gata", wait: 2); pause(6); snap("24-spoken"); labels("spoken") }
    }

    func testD_Pdf() {
        start()
        tap("tab-library"); tap("Amintiri din"); tap("Citește"); pause(3); app.swipeLeft(); app.swipeLeft(); app.swipeLeft(); pause(1)
        at(0.5, 0.5).tap(); pause(1); tap("Scrie pe pagină"); pause(1)
        at(0.3, 0.3).press(forDuration: 0.02, thenDragTo: at(0.7, 0.33)); pause(1); snap("33-pdf-written"); tap("Ascunde uneltele")
        tap("Caută în carte"); pause(2); app.typeText("bunic"); pause(3); snap("34-search"); labels("search")
    }

    func testE_Scan() {
        start()
        tap("tab-library"); pause(4); snap("50-scan-library"); tap("Scan"); pause(3); snap("51-scan-book"); labels("scan"); tap("Citește"); pause(2); tap("Vezi ca text", wait: 3); pause(1); snap("52-scan-text"); labels("scan text")
    }

    override func tearDown() { print("MISSING IN ALL: \(missing)") }
}
