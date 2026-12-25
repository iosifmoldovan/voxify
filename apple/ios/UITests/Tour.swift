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

    func testTour() {
        start(books: env["BOOKS"])
        pause(8)
        snap("01-home"); labels("home")
        tap("tab-library"); snap("02-library")
        tap("tab-plan"); snap("03-plan")
        tap("tab-notes"); snap("04-notes")
        tap("Caiete"); tap("Foaie nouă"); pause(1)
        at(0.3, 0.35).press(forDuration: 0.02, thenDragTo: at(0.6, 0.5)); at(0.35, 0.6).press(forDuration: 0.02, thenDragTo: at(0.7, 0.55))
        tap("Marker"); at(0.3, 0.45).press(forDuration: 0.02, thenDragTo: at(0.7, 0.45))
        snap("05-sheet"); labels("sheet")
        tap("Înapoi"); snap("06-notebook"); tap("Înapoi", wait: 2)
        tap("tab-home"); tap("Setări"); snap("07-settings"); at(0.5, 0.8).press(forDuration: 0.02, thenDragTo: at(0.5, 0.1)); snap("08-settings-more"); tap("Înapoi")
        tap("tab-library"); tap("Povestea casei"); snap("09-book"); labels("book")
        tap("Citește"); pause(2); snap("10-reader"); at(0.5, 0.5).tap(); pause(1); snap("11-reader-bars"); labels("reader")
        at(0.4, 0.4).press(forDuration: 1.0); snap("12-selection")
        at(0.5, 0.9).tap(); at(0.95, 0.5).tap(); snap("13-next")
    }

    func testListen() {
        start()
        tap("tab-library"); tap("Povestea casei"); tap("Ascultă"); pause(12); snap("20-player"); labels("player")
        tap("Mod mașină"); snap("21-car"); tap("Ieși din modul mașină")
        tap("Capitole"); snap("22-chapters"); at(0.5, 0.1).tap()
        pause(10); snap("23-later")
    }

    func testPdf() {
        start()
        tap("tab-library"); tap("mintiri"); snap("30-pdf-book"); tap("Citește"); pause(3); snap("31-pdf"); labels("pdf")
        at(0.95, 0.5).tap(); pause(1); at(0.9, 0.5).press(forDuration: 0.02, thenDragTo: at(0.1, 0.5)); pause(1); snap("32-pdf-turned")
        at(0.5, 0.5).tap(); pause(1); snap("33-pdf-bars"); labels("pdf bars")
    }

    override func tearDown() { print("MISSING IN ALL: \(missing)") }
}
