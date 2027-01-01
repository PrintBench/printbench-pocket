import XCTest

final class WorkshopTests: XCTestCase {
  @MainActor
  func testAppearancePersistsAcrossLaunches() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest"]
    for mode in ["Dark", "Light", "System"] {
      app.launch()
      let connection = app.buttons["Connection"].firstMatch
      XCTAssertTrue(connection.waitForExistence(timeout: 8))
      connection.tap()
      let picker = app.segmentedControls.firstMatch
      XCTAssertTrue(picker.waitForExistence(timeout: 5))
      if mode == "Light" { XCTAssertTrue(picker.buttons["Dark"].isSelected) }
      if mode == "System" { XCTAssertTrue(picker.buttons["Light"].isSelected) }
      picker.buttons[mode].tap()
      XCTAssertTrue(picker.buttons[mode].isSelected)
      app.terminate()
    }
  }

  @MainActor
  func testAppLockGatesWorkshopAndSetup() {
    for mode in [[], ["-PocketSetup"]] {
      let app = XCUIApplication()
      app.launchArguments = ["-PocketUITest", "-pocketAppLock", "YES"] + mode
      app.launch()
      XCTAssertTrue(app.buttons["Unlock"].waitForExistence(timeout: 8))
      XCTAssertFalse(app.navigationBars["Models"].exists)
      XCTAssertFalse(app.buttons["Get started"].exists)
      app.terminate()
    }
  }

  @MainActor
  func testBrowseTagAndOpenModelHistory() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    XCTAssertTrue(app.navigationBars["Workshop"].waitForExistence(timeout: 8))
    app.buttons["Models"].tap()
    let collections = app.navigationBars["Models"].buttons["Collections"]
    XCTAssertTrue(collections.waitForExistence(timeout: 8))
    collections.tap()
    app.buttons["Tags"].tap()
    let tag = app.staticTexts["PLA"]
    XCTAssertTrue(tag.waitForExistence(timeout: 5))
    tag.tap()
    let vase = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase")).firstMatch
    XCTAssertTrue(vase.waitForExistence(timeout: 5))
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Planetary gear"))
      .firstMatch.exists)
    vase.tap()
    let history = app.buttons["Print history"]
    XCTAssertTrue(history.waitForExistence(timeout: 5))
    history.tap()
    XCTAssertTrue(app.staticTexts["1 print"].waitForExistence(timeout: 5))
    XCTAssertFalse(app.staticTexts["0% success rate"].exists)
  }

  @MainActor
  func testBrowseModelsByCollection() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    XCTAssertTrue(app.navigationBars["Workshop"].waitForExistence(timeout: 8))
    app.buttons["Models"].tap()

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
  func testPrintSummaryAndOutcomeFilter() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "3"
    app.launch()
    let rate = app.staticTexts["67% success rate"]
    XCTAssertTrue(rate.waitForExistence(timeout: 8))
    app.buttons["Result, Filter prints"].tap()
    app.buttons["Failed"].tap()
    let failed = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Trefoil knot"))
    XCTAssertTrue(failed.firstMatch.waitForExistence(timeout: 5))
    XCTAssertFalse(rate.exists)
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase"))
      .firstMatch.exists)
  }

  @MainActor
  func testPrintNotesAndPhotos() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "3"
    app.launch()
    let printRow = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Studio MK4S")).firstMatch
    XCTAssertTrue(printRow.waitForExistence(timeout: 8))
    printRow.tap()
    XCTAssertTrue(app.navigationBars["Print details"].waitForExistence(timeout: 5))
    let photos = app.buttons["Print photos"]
    XCTAssertTrue(photos.waitForExistence(timeout: 5))
    photos.tap()
    XCTAssertTrue(app.buttons["Choose photo"].waitForExistence(timeout: 5))
    app.navigationBars.buttons.firstMatch.tap()
    let notes = app.descendants(matching: .any)["print-notes"]
    XCTAssertTrue(notes.waitForExistence(timeout: 5))
    notes.tap()
    notes.typeText("Smooth walls")
    let save = app.buttons["Save print"]
    for _ in 0..<8 where !save.isHittable { app.swipeUp() }
    save.tap()
    XCTAssertTrue(printRow.waitForExistence(timeout: 5))
    printRow.tap()
    XCTAssertTrue(notes.waitForExistence(timeout: 5))
    XCTAssertEqual(notes.value as? String, "Smooth walls")
  }

  @MainActor
  func testWorkshopRepeatDrafts() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    let active = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase")).firstMatch
    XCTAssertTrue(active.waitForExistence(timeout: 8))
    let low = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Marigold")).firstMatch
    XCTAssertTrue(low.waitForExistence(timeout: 8))
    let shot = XCTAttachment(screenshot: app.screenshot())
    shot.name = "pocket-workshop"
    shot.lifetime = .keepAlways
    add(shot)
    active.tap()
    XCTAssertTrue(app.navigationBars["Print details"].waitForExistence(timeout: 5))
    for action in ["Queue again", "Log another print"] {
      let button = app.buttons[action]
      for _ in 0..<8 where !button.isHittable { app.swipeUp() }
      button.tap()
      if action == "Queue again" {
        XCTAssertTrue(app.navigationBars["New request"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.textFields["Title"].value as? String, "Helix vase")
      } else {
        XCTAssertTrue(app.navigationBars["Log print"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.textFields.matching(NSPredicate(format: "value == %@", "Studio MK4S"))
          .firstMatch.exists)
        XCTAssertEqual(app.descendants(matching: .any)["print-notes"].value as? String,
          "Add notes about this print")
      }
      app.navigationBars.buttons.firstMatch.tap()
      XCTAssertTrue(app.navigationBars["Print details"].waitForExistence(timeout: 5))
    }
  }

  @MainActor
  func testWorkshop() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    XCTAssertTrue(app.navigationBars["Workshop"].waitForExistence(timeout: 8))
    app.buttons["Models"].tap()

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

    // Keep navigation coverage above. Launch each tab directly for its reference
    // so the Workshop transition cannot affect the glass behind Models search.
    let captures = [("Models", "Helix vase")] + tabs
    for (index, item) in captures.enumerated() {
      let (tab, content) = item
      app.launchEnvironment["POCKET_INITIAL_TAB"] = String(index)
      app.launch()
      XCTAssertTrue(app.navigationBars[tab].waitForExistence(timeout: 5))
      XCTAssertTrue(app.tabBars.buttons[tab].isSelected)
      _ = find(content)
      if tab == "Models" {
        XCTAssertTrue(searchField.waitForExistence(timeout: 5))
        let cup = find("Hex pencil cup")
        let gear = find("Planetary gear")
        XCTAssertLessThan(cup.frame.minY, gear.frame.minY)
      }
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

    let vase = app.buttons["queue-model-result-Vase"]
    XCTAssertTrue(vase.waitForExistence(timeout: 8))
    vase.tap()
    let title = app.textFields["Title"]
    XCTAssertTrue(title.waitForExistence(timeout: 5))
    XCTAssertEqual(title.value as? String, "Helix vase")
    chooseModel.tap()

    let searchField = app.textFields["Search models"]
    XCTAssertTrue(searchField.waitForExistence(timeout: 5))
    searchField.tap()
    searchField.typeText("Ribbed")
    let planter = app.buttons["queue-model-result-Planter"]
    let results = app.buttons.matching(
      NSPredicate(format: "identifier BEGINSWITH %@", "queue-model-result-"))
    let filtered = NSPredicate { _, _ in results.count == 1 && planter.isHittable }
    expectation(for: filtered, evaluatedWith: nil)
    waitForExpectations(timeout: 12)
    planter.tap()
    XCTAssertEqual(title.value as? String, "Ribbed planter")
    app.buttons["Remove model link"].tap()
    XCTAssertFalse(app.buttons["Remove model link"].exists)
    XCTAssertEqual(title.value as? String, "Ribbed planter")
  }

  @MainActor
  func testScanningABarcodeAddsRollsAndRemembersNewOnes() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "2"
    app.launch()

    func press(_ label: String) {
      let button = app.buttons[label]
      XCTAssertTrue(button.waitForExistence(timeout: 8), "No \(label)")
      for _ in 0..<5 where !button.isHittable { app.swipeUp() }
      button.tap()
    }
    func look(_ code: String) {
      let field = app.textFields["Number or label code"]
      XCTAssertTrue(field.waitForExistence(timeout: 8))
      field.tap()
      if let old = field.value as? String, old != "Number or label code" {
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count))
      }
      field.typeText(code + "\n")
    }
    func keep(_ name: String) {
      let shot = XCTAttachment(screenshot: app.screenshot())
      shot.name = name
      shot.lifetime = .keepAlways
      add(shot)
    }

    XCTAssertTrue(app.buttons["Scan"].waitForExistence(timeout: 8))
    keep("filaments-scan-button")
    press("Scan")
    // Known from the last roll, whose details are filled in.
    look("5901234123457")
    let more = app.steppers.firstMatch.buttons["Increment"]
    XCTAssertTrue(more.waitForExistence(timeout: 8))
    more.tap()
    keep("scan-add-rolls")
    press("Add 2 rolls")
    XCTAssertTrue(app.buttons["Scan the next roll"].waitForExistence(timeout: 8))
    keep("scan-saved")
    // Known from the catalogue, by the 13-digit form a camera reads.
    look("0198973776067")
    press("Add 1 roll")
    // The same barcode on two colours.
    look("4006381333931")
    let orange = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Orange"))
      .firstMatch
    XCTAssertTrue(orange.waitForExistence(timeout: 8))
    orange.tap()
    press("Add 1 roll")
    // Known to nobody, until it is saved once.
    look("96385074")
    XCTAssertTrue(app.buttons["Choose a filament I have"].waitForExistence(timeout: 8))
    keep("scan-unknown")
    press("Choose a filament I have")
    let sage = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Sage")).firstMatch
    XCTAssertTrue(sage.waitForExistence(timeout: 8))
    sage.tap()
    press("Add 1 roll")
    look("96385074")
    XCTAssertTrue(app.buttons["Add 1 roll"].waitForExistence(timeout: 8))
    app.navigationBars.buttons.firstMatch.tap()
    // The form is shared with Add filament, and the barcode goes with it.
    look("12345670")
    press("Enter it manually")
    app.textFields["Name"].tap()
    app.textFields["Name"].typeText("Mystery")
    let material = app.textFields.matching(
      NSPredicate(format: "placeholderValue BEGINSWITH %@", "Material")).firstMatch
    material.tap()
    material.typeText("PLA")
    press("Save filament")
    look("12345670")
    XCTAssertTrue(app.buttons["Add 1 roll"].waitForExistence(timeout: 8))
    app.navigationBars.buttons.firstMatch.tap()
    press("Close")
    let three = NSPredicate(format: "label CONTAINS %@", "3 spools")
    for _ in 0..<5 where !app.staticTexts.matching(three).firstMatch.exists { app.swipeUp() }
    XCTAssertTrue(app.staticTexts.matching(three).firstMatch.waitForExistence(timeout: 8))
  }

  @MainActor
  func testScanningALabelPutsItOnARollAndOpensItAfterThat() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "2"
    app.launch()

    func reach(_ element: XCUIElement) {
      XCTAssertTrue(element.waitForExistence(timeout: 8), "No \(element)")
      for _ in 0..<5 where !element.isHittable { app.swipeUp() }
    }
    func press(_ label: String) {
      reach(app.buttons[label].firstMatch)
      app.buttons[label].firstMatch.tap()
    }
    func look(_ code: String) {
      let field = app.textFields["Number or label code"]
      reach(field)
      field.tap()
      if let old = field.value as? String, old != "Number or label code" {
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count))
      }
      field.typeText(code + "\n")
    }
    func shows(_ text: String) {
      let found = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
      XCTAssertTrue(found.waitForExistence(timeout: 8), "No \(text)")
    }
    func keep(_ name: String) {
      let shot = XCTAttachment(screenshot: app.screenshot())
      shot.name = name
      shot.lifetime = .keepAlways
      add(shot)
    }

    press("Scan")
    // Two new rolls, then a label for each. One that is in use is refused.
    look("5901234123457")
    let more = app.steppers.firstMatch.buttons["Increment"]
    reach(more)
    more.tap()
    press("Add 2 rolls")
    press("Put labels on them")
    shows("2 rolls to go")
    keep("scan-labelling")
    look("https://bench.example.org/s/P0CKT2S")
    shows("already on Marigold")
    app.alerts.buttons["OK"].tap()
    look("NEWR010")
    shows("Last one")
    look("NEWR02Y")
    shows("Label NEWR02Y is on")

    // The label first, then the box it belongs to.
    look("NEWR03W")
    reach(app.buttons["Scan its box"])
    keep("scan-new-label")
    press("Scan its box")
    shows("Label NEWR03W goes on the next roll")
    look("198973776067")
    press("Add 1 roll")
    shows("Saved to your filaments")
    XCTAssertFalse(app.buttons["Put a label on it"].exists)

    // A label on a spool there already, which is then a scan away.
    look("BBBBBBB")
    press("Put it on a spool I have")
    let sage = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Sage")).firstMatch
    reach(sage)
    sage.tap()
    let roll = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Sage · 01")).firstMatch
    reach(roll)
    roll.tap()
    app.alerts.buttons["Use this label"].tap()
    shows("Label BBBBBBB is on Sage · 01")
    look("BBBBBBB")
    shows("870 g")
    let place = app.textFields["New location"]
    reach(place)
    place.tap()
    place.typeText("Shelf B")
    press("Move here")
    app.swipeDown()
    shows("Shelf B")
    app.navigationBars.buttons.firstMatch.tap()

    // The next roll is offered the same place, and weighed on its spool.
    look("P0CKT1V")
    // The switch can be found while its page is still sliding in, when a tap would miss it.
    XCTAssertTrue(app.textFields["Number or label code"].waitForNonExistence(timeout: 8))
    let toggle = app.switches["Weight includes the spool"]
    reach(toggle)
    toggle.switches.firstMatch.tap()
    XCTAssertEqual(toggle.value as? String, "1")
    let reading = app.textFields["Scale reading (g)"]
    reach(reading)
    reading.tap()
    reading.typeText("693")
    shows("500 g of filament")
    keep("scan-spool")
    reach(place)
    XCTAssertEqual(place.value as? String, "Shelf B")
    press("Record measurement")
    app.swipeDown()
    shows("500 g")
  }

  @MainActor
  func testPrintLogCanPickItsSpoolByLabel() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()

    func press(_ label: String) {
      let button = app.buttons[label].firstMatch
      // A row further down the list doesn't exist until it is scrolled to.
      for _ in 0..<8 where !button.waitForExistence(timeout: 1) || !button.isHittable {
        app.swipeUp()
      }
      button.tap()
    }
    let print = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Helix vase")).firstMatch
    XCTAssertTrue(print.waitForExistence(timeout: 8))
    print.tap()
    XCTAssertTrue(app.navigationBars["Print details"].waitForExistence(timeout: 5))
    press("Log another print")
    XCTAssertTrue(app.navigationBars["Log print"].waitForExistence(timeout: 5))
    press("Add spool")
    press("Scan a label")
    let field = app.textFields["Number or label code"]
    XCTAssertTrue(field.waitForExistence(timeout: 8))
    field.tap()
    field.typeText("P0CKT3Q\n")
    XCTAssertTrue(field.waitForNonExistence(timeout: 8))
    let used = app.descendants(matching: .any)
      .matching(NSPredicate(format: "label CONTAINS %@", "Sage · 01")).firstMatch
    XCTAssertTrue(used.waitForExistence(timeout: 8))
  }

  @MainActor
  func testAddFilamentWithItsSpools() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "2"
    app.launch()

    func reach(_ element: XCUIElement) {
      for _ in 0..<5 where !element.isHittable { app.swipeUp() }
      XCTAssertTrue(element.isHittable, "Cannot reach \(element)")
    }
    let addFilament = app.buttons["Add filament"]
    XCTAssertTrue(addFilament.waitForExistence(timeout: 8))
    addFilament.tap()
    app.buttons["From catalogue"].tap()
    let swatch = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Galaxy Black"))
      .firstMatch
    XCTAssertTrue(swatch.waitForExistence(timeout: 8))
    swatch.tap()

    let more = app.steppers.firstMatch.buttons["Increment"]
    XCTAssertTrue(app.textFields["Name"].waitForExistence(timeout: 5))
    reach(more)
    more.tap()
    let left = app.textFields["Left on spool 2 (g)"]
    reach(left)
    let form = XCTAttachment(screenshot: app.screenshot())
    form.name = "new-filament-stock"
    form.lifetime = .keepAlways
    add(form)
    left.tap()
    left.typeText("250")
    let save = app.buttons["Save filament"]
    reach(save)
    save.tap()

    let summary = NSPredicate(format: "label CONTAINS %@", "2 spools")
    XCTAssertTrue(app.staticTexts.matching(summary).firstMatch.waitForExistence(timeout: 8))
    app.staticTexts["Prusament Galaxy PLA Galaxy Black"].firstMatch.tap()
    XCTAssertTrue(app.staticTexts["250 of 1,000 g"].waitForExistence(timeout: 5))
    XCTAssertTrue(app.staticTexts["1,000 of 1,000 g"].exists)
  }

  @MainActor
  func testFilamentWithoutSpoolsSaysSo() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "2"
    app.launch()

    let addFilament = app.buttons["Add filament"]
    XCTAssertTrue(addFilament.waitForExistence(timeout: 8))
    addFilament.tap()
    app.buttons["Enter manually"].tap()
    let name = app.textFields["Name"]
    XCTAssertTrue(name.waitForExistence(timeout: 5))
    name.tap()
    name.typeText("Unopened")
    let material = app.textFields["Material (PLA, PETG…)"]
    material.tap()
    material.typeText("PLA")
    let fewer = app.steppers.firstMatch.buttons["Decrement"]
    for _ in 0..<5 where !fewer.isHittable { app.swipeUp() }
    fewer.tap()
    app.buttons["Save filament"].tap()

    let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Unopened")).firstMatch
    XCTAssertTrue(row.waitForExistence(timeout: 8))
    XCTAssertTrue(row.label.contains("No spools"), row.label)
    XCTAssertFalse(row.label.contains("0 g"), row.label)
  }

  @MainActor
  func testAssignPrinterAndMarkFailed() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "1"
    app.launch()

    let overdue = app.buttons["queue-stat-Overdue"]
    XCTAssertTrue(overdue.waitForExistence(timeout: 8))
    XCTAssertEqual(overdue.label, "Overdue, 1")
    overdue.tap()
    XCTAssertTrue(app.staticTexts["Trefoil knot"].waitForExistence(timeout: 5))
    XCTAssertFalse(app.staticTexts["Planetary gear"].exists)
    app.buttons["queue-stat-Open"].tap()

    let request = app.staticTexts["Planetary gear"]
    XCTAssertTrue(request.waitForExistence(timeout: 5))
    request.tap()
    choose("Voron 2.4", from: "Printer", in: app)
    choose("Failed", from: "Status", in: app)
    let save = app.buttons["Save request"]
    for _ in 0..<4 where !save.isHittable { app.swipeUp() }
    save.tap()

    XCTAssertTrue(request.waitForExistence(timeout: 5))
    XCTAssertTrue(app.staticTexts["Failed"].waitForExistence(timeout: 5))
    let assigned = NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "PETG", "Voron 2.4")
    XCTAssertTrue(app.staticTexts.matching(assigned).firstMatch.exists)
  }

  @MainActor
  func testPrinterWithNoConnectionShowsNoStatus() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "4"
    app.launch()

    let model = app.staticTexts["Creality Ender 3 V3"]
    XCTAssertTrue(model.waitForExistence(timeout: 8))
    app.staticTexts["Garage Ender"].tap()
    let note = NSPredicate(format: "label BEGINSWITH %@", "PrintBench has no connection")
    XCTAssertTrue(app.staticTexts.matching(note).firstMatch.waitForExistence(timeout: 5))
    XCTAssertFalse(app.buttons["Start Live Activity"].exists)

    app.navigationBars.buttons.firstMatch.tap()
    app.staticTexts["Voron 2.4"].tap()
    XCTAssertTrue(app.staticTexts["Ready"].waitForExistence(timeout: 5))
    XCTAssertTrue(app.buttons["Start Live Activity"].exists)
  }

  @MainActor
  func testMaintenanceIsNoticedRecordedAndUndone() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-PocketUITest", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launchEnvironment["POCKET_INITIAL_TAB"] = "4"
    app.launch()

    XCTAssertTrue(app.staticTexts["2 tasks due on 1 printer"].waitForExistence(timeout: 8))
    app.staticTexts["Maintenance"].tap()
    let fans = app.staticTexts["Clean the fans"]
    XCTAssertTrue(fans.waitForExistence(timeout: 5))
    fans.tap()
    let record = app.buttons["Record as done"]
    XCTAssertTrue(record.waitForExistence(timeout: 5))
    let undo = app.buttons["Undo last record"]
    XCTAssertFalse(undo.exists)
    record.tap()
    XCTAssertTrue(undo.waitForExistence(timeout: 5))
    app.navigationBars.buttons.firstMatch.tap()
    XCTAssertTrue(app.staticTexts["Clean the X-axis carbon rods"].waitForExistence(timeout: 5))
    XCTAssertFalse(fans.exists)

    app.staticTexts["All tasks"].firstMatch.tap()
    XCTAssertTrue(app.navigationBars["Bench P1S"].waitForExistence(timeout: 5))
    for _ in 0..<4 where !fans.isHittable { app.swipeUp() }
    XCTAssertFalse(app.staticTexts["Replace the hotend silicone sock"].exists)
    fans.tap()
    XCTAssertTrue(undo.waitForExistence(timeout: 5))
    undo.tap()
    let confirm = app.alerts.buttons["Undo"]
    XCTAssertTrue(confirm.waitForExistence(timeout: 5))
    confirm.tap()
    XCTAssertTrue(undo.waitForNonExistence(timeout: 5))

    app.launch()
    app.staticTexts["Voron 2.4"].tap()
    let none = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "No schedule"))
      .firstMatch
    XCTAssertTrue(none.waitForExistence(timeout: 5))
    none.tap()
    XCTAssertTrue(app.staticTexts["No maintenance schedule"].waitForExistence(timeout: 5))
  }

  @MainActor
  private func choose(_ option: String, from picker: String, in app: XCUIApplication) {
    let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", picker + ",")).firstMatch
    for _ in 0..<4 where !row.isHittable { app.swipeUp() }
    row.tap()
    let choice = app.buttons[option]
    XCTAssertTrue(choice.waitForExistence(timeout: 5))
    choice.tap()
  }
}
