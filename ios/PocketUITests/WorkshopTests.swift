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

  @MainActor
  func testQueueModelSearchAndReplacement() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "1"
    app.launch()

    let newRequest = app.navigationBars["Queue"].buttons["New request"]
    XCTAssertTrue(newRequest.waitForExistence(timeout: 8))
    newRequest.tap()
    let chooseModel = app.buttons["queue-choose-model"]
    XCTAssertTrue(chooseModel.waitForExistence(timeout: 5))
    chooseModel.tap()

    let vase = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase"))
      .firstMatch
    XCTAssertTrue(vase.waitForExistence(timeout: 8))
    vase.tap()
    let title = app.textFields["Title"]
    XCTAssertTrue(title.waitForExistence(timeout: 5))
    XCTAssertEqual(title.value as? String, "Helix vase")
    chooseModel.tap()

    let searchField = app.searchFields["Search models"]
    XCTAssertTrue(searchField.waitForExistence(timeout: 5))
    searchField.tap()
    searchField.typeText("Ribbed")
    let planter = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Ribbed planter"))
      .firstMatch
    let otherResults = NSPredicate(format: "exists == false")
    expectation(for: otherResults, evaluatedWith: vase)
    waitForExpectations(timeout: 8)
    XCTAssertTrue(planter.waitForExistence(timeout: 8))
    planter.tap()
    XCTAssertEqual(title.value as? String, "Ribbed planter")
    app.buttons["Remove model link"].tap()
    XCTAssertFalse(app.buttons["Remove model link"].exists)
    XCTAssertEqual(title.value as? String, "Ribbed planter")
  }

}
