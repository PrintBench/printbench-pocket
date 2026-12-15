import XCTest

final class WorkshopTests: XCTestCase {
  @MainActor
  func testWorkshop() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()

    func find(_ text: String) -> XCUIElement {
      let item = app.descendants(matching: .any)
        .matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
      XCTAssertTrue(item.waitForExistence(timeout: 8), "Missing \(text)")
      return item
    }
    func capture(_ name: String) {
      // SwiftUI can finish loading the list before the tab bar transition ends.
      var previous = app.screenshot().pngRepresentation
      for _ in 0..<12 {
        Thread.sleep(forTimeInterval: 0.4)
        let current = app.screenshot().pngRepresentation
        if current == previous {
          let attachment = XCTAttachment(data: current, uniformTypeIdentifier: "public.png")
          attachment.name = "pocket-\(name)"
          attachment.lifetime = .keepAlways
          add(attachment)
          return
        }
        previous = current
      }
      XCTFail("Screen did not settle for \(name)")
    }

    let vase = find("Helix vase")
    capture("models")
    vase.tap()
    XCTAssertTrue(app.navigationBars["Model"].waitForExistence(timeout: 5))
    capture("model-details")
    app.navigationBars.buttons.firstMatch.tap()

    for (tab, content) in [
      ("Queue", "Planetary gear"), ("Filaments", "Lagoon"),
      ("Prints", "Studio MK4S"), ("Printers", "Voron 2.4")
    ] {
      app.tabBars.buttons[tab].tap()
      XCTAssertTrue(app.navigationBars[tab].waitForExistence(timeout: 5))
      _ = find(content)
      capture(tab.lowercased())
      if tab == "Queue" {
        app.buttons["Closed"].tap()
        _ = find("Pleated shade")
        XCTAssertFalse(vase.exists)
      }
    }

    app.launchArguments.append("-PocketSetup")
    app.launch()
    _ = find("Get started")
    capture("welcome")
  }
}
