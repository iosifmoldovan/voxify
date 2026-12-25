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
        pause(8)
        snap("01-home"); labels("home")
        tap("tab-library"); snap("02-library")
        tap("tab-notes"); tap("Caiete"); tap("Foaie nouă"); pause(1)
        at(0.3, 0.35).press(forDuration: 0.02, thenDragTo: at(0.6, 0.5))
        tap("Foaia și trimiterea"); snap("05-sheet-menu"); labels("sheet menu"); at(0.5, 0.05).tap(); tap("Înapoi")
        tap("tab-home"); tap("Setări"); at(0.5, 0.8).press(forDuration: 0.02, thenDragTo: at(0.5, 0.05)); snap("08-settings-more")
        at(0.5, 0.8).press(forDuration: 0.02, thenDragTo: at(0.5, 0.05)); snap("08b-settings-end"); tap("Înapoi")
    }

    func testB_Read() {
        start()
        tap("tab-library"); tap("Povestea casei"); tap("Citește"); pause(1); tap("Capitolul 1"); pause(2); snap("10-reader"); labels("reader")
        at(0.4, 0.4).press(forDuration: 1.0); pause(1); snap("12-selection"); labels("selection")
        tap("Scrie o notiță", wait: 2); snap("12b-note"); at(0.5, 0.05).tap(); pause(1)
        at(0.95, 0.5).tap(); pause(1); snap("13-next")
        at(0.5, 0.5).tap(); pause(1); tap("Aspectul textului"); snap("14-look")
    }

    func testC_Listen() {
        start()
        tap("tab-library"); tap("Povestea casei"); tap("Ascultă"); pause(12); snap("20-player"); labels("player")
        tap("Mod mașină"); snap("21-car"); tap("Ieși din modul mașină")
        tap("Capitole"); snap("22-chapters"); at(0.5, 0.05).tap()
        pause(15); snap("23-later")
        XCUIDevice.shared.press(.home); pause(3); app.activate(); pause(2); snap("24-back")
    }

    func testD_Pdf() {
        start()
        tap("tab-library"); tap("Amintiri din"); snap("30-pdf-book"); tap("Citește"); pause(3); snap("31-pdf"); labels("pdf")
        at(0.95, 0.5).tap(); pause(1); at(0.9, 0.5).press(forDuration: 0.02, thenDragTo: at(0.1, 0.5)); pause(1); snap("32-pdf-turned")
        at(0.5, 0.5).tap(); pause(1); snap("33-pdf-bars"); labels("pdf bars")
        tap("Caută în carte"); let field = app.textFields.firstMatch; if field.waitForExistence(timeout: 4) { field.tap(); field.typeText("bunicul"); pause(2) }; snap("34-search")
    }

    func testE_Landscape() {
        XCUIDevice.shared.orientation = .landscapeLeft
        start()
        snap("40-wide-home"); tap("tab-library"); tap("Povestea casei"); tap("Citește"); pause(2); snap("41-wide-reader"); tap("Caietul cărții", wait: 2); snap("42-wide-side")
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDown() { print("MISSING IN ALL: \(missing)") }
}
