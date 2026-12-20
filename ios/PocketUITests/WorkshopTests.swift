import XCTest

final class WorkshopTests: XCTestCase {
  @MainActor
  func testBrowseModelsByCollection() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()

    let collections = app.navigationBars["Models"].buttons["Collections"]
    XCTAssertTrue(collections.waitForExistence(timeout: 8))
    collections.tap()
    XCTAssertTrue(app.navigationBars["Collections"].waitForExistence(timeout: 5))
    let weekend = app.staticTexts["Weekend projects"]
    XCTAssertTrue(weekend.waitForExistence(timeout: 8))
    weekend.tap()

    XCTAssertTrue(app.navigationBars["Weekend projects"].waitForExistence(timeout: 5))
    let vase = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase"))
      .firstMatch
    XCTAssertTrue(vase.waitForExistence(timeout: 8))
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Planetary gear"))
      .firstMatch.exists)
  }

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
    let pencilCup = find("Hex pencil cup")
    let gear = find("Planetary gear")
    XCTAssertLessThan(pencilCup.frame.minY, gear.frame.minY)
    capture("models")
    vase.tap()
    XCTAssertTrue(app.navigationBars["Model"].waitForExistence(timeout: 5))
    capture("model-details")
    app.navigationBars.buttons.firstMatch.tap()

    let searchField = app.searchFields["Search all models"]
    XCTAssertTrue(searchField.waitForExistence(timeout: 5))
    app.swipeUp()
    XCTAssertTrue(searchField.isHittable, "Search should stay visible after scrolling")

    let tabs = [
      ("Queue", "Planetary gear"), ("Filaments", "Lagoon"),
      ("Prints", "Studio MK4S"), ("Printers", "Voron 2.4")
    ]
    for (tab, content) in tabs {
      app.tabBars.buttons[tab].tap()
      XCTAssertTrue(app.navigationBars[tab].waitForExistence(timeout: 5))
      _ = find(content)
      if tab == "Queue" {
        app.buttons["Closed"].tap()
        _ = find("Pleated shade")
        XCTAssertFalse(vase.exists)
      }
    }

    // Exercise real tab taps above, but capture the resting tab bar without
    // carrying the previous tab's glass animation into the next screenshot.
    for (index, item) in tabs.enumerated() {
      let (tab, content) = item
      app.launchEnvironment["POCKET_INITIAL_TAB"] = String(index + 1)
      app.launch()
      XCTAssertTrue(app.navigationBars[tab].waitForExistence(timeout: 5))
      XCTAssertTrue(app.tabBars.buttons[tab].isSelected)
      _ = find(content)
      capture(tab.lowercased())
    }

    app.launchEnvironment.removeValue(forKey: "POCKET_INITIAL_TAB")
    app.launchArguments.append("-PocketSetup")
    app.launch()
    _ = find("Get started")
    capture("welcome")
  }
}
