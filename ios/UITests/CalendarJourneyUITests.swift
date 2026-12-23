import CoreGraphics
import Foundation
import XCTest

final class CalendarJourneyUITests: XCTestCase {
  @MainActor
  func testCreateEditCancelDeleteAndRelaunch() {
    continueAfterFailure = false
    let token = UUID()
    let app = launch(token)
    XCTAssertTrue(app.staticTexts["Nothing scheduled"].waitForExistence(timeout: 8))

    let original = "Sample reading session"
    let revised = "Sample library session"
    let discarded = "Discard this draft"
    create(original, in: app)
    row(original, in: app).tap()
    enterTitle(revised, in: app)
    app.buttons["calendar.save"].tap()
    assertGone(row(original, in: app))
    XCTAssertTrue(row(revised, in: app).waitForExistence(timeout: 8))

    row(revised, in: app).tap()
    enterTitle(discarded, in: app)
    app.buttons["calendar.cancel"].tap()
    XCTAssertTrue(row(revised, in: app).waitForExistence(timeout: 8))
    XCTAssertFalse(row(discarded, in: app).exists)

    app.terminate()
    let reopened = launch(token)
    XCTAssertTrue(row(revised, in: reopened).waitForExistence(timeout: 8))
    XCTAssertFalse(row(original, in: reopened).exists)
    row(revised, in: reopened).tap()
    requestDelete(in: reopened)
    reopened.buttons["Keep event"].tap()
    XCTAssertTrue(reopened.textFields["calendar.title"].waitForExistence(timeout: 8))
    requestDelete(in: reopened)
    reopened.buttons["Delete"].tap()
    assertGone(row(revised, in: reopened))
    XCTAssertTrue(reopened.staticTexts["Nothing scheduled"].waitForExistence(timeout: 8))

    reopened.terminate()
    let afterDelete = launch(token)
    XCTAssertTrue(afterDelete.staticTexts["Nothing scheduled"].waitForExistence(timeout: 8))
    XCTAssertFalse(row(revised, in: afterDelete).exists)
  }

  @MainActor
  func testBlankTitleStaysInEditorAndFixtureDoesNotLeak() {
    continueAfterFailure = false
    let firstToken = UUID()
    let first = launch(firstToken)
    newEvent(in: first)
    first.buttons["calendar.save"].tap()
    let error = first.staticTexts["calendar.error"]
    XCTAssertTrue(error.waitForExistence(timeout: 8))
    XCTAssertTrue(error.label.contains("Use a title"))
    XCTAssertTrue(first.textFields["calendar.title"].isHittable)

    let sample = "Fixture one only"
    enterTitle(sample, in: first)
    first.buttons["calendar.save"].tap()
    XCTAssertTrue(row(sample, in: first).waitForExistence(timeout: 8))
    first.terminate()
    let second = launch(UUID())
    XCTAssertTrue(second.staticTexts["Nothing scheduled"].waitForExistence(timeout: 8))
    XCTAssertFalse(row(sample, in: second).exists)
    second.terminate()
    XCTAssertTrue(row(sample, in: launch(firstToken)).waitForExistence(timeout: 8))
  }

  @MainActor
  func testSavedEventExportRequiresExplicitNoteOptIn() {
    continueAfterFailure = false
    let app = launch(UUID())
    let savedTitle = "Sample export event"
    newEvent(in: app)
    XCTAssertFalse(app.buttons["calendar.export"].exists)
    enterTitle(savedTitle, in: app)
    let notes = app.descendants(matching: .any).matching(identifier: "calendar.notes").firstMatch
    for _ in 0..<3 where !notes.isHittable { app.swipeUp() }
    XCTAssertTrue(notes.isHittable)
    notes.tap()
    notes.typeText("A fictional private note")
    app.buttons["calendar.save"].tap()
    let savedRow = row(savedTitle, in: app)
    XCTAssertTrue(savedRow.waitForExistence(timeout: 8))

    savedRow.tap()
    let notesChoice = app.buttons["calendar.export.notes"]
    let disclosure = app.staticTexts["calendar.export.disclosure"]
    func assertDisclosure(_ expected: String) {
      let label = NSPredicate(format: "exists == true AND label == %@", expected)
      let choice = XCTNSPredicateExpectation(predicate: label, object: disclosure)
      XCTAssertEqual(XCTWaiter.wait(for: [choice], timeout: 6), .completed)
    }
    for _ in 0..<4 where !notesChoice.isHittable { app.swipeUp() }
    XCTAssertTrue(notesChoice.isHittable)
    XCTAssertEqual(notesChoice.label, "Include saved notes")
    assertDisclosure("Saved notes are not included.")
    XCTAssertTrue(app.staticTexts["calendar.export.preview"].label.contains(savedTitle))
    notesChoice.tap()
    assertDisclosure("The full saved notes will be included in this file.")
    XCTAssertEqual(notesChoice.label, "Leave saved notes out")
    notesChoice.tap()
    assertDisclosure("Saved notes are not included.")
    XCTAssertEqual(notesChoice.label, "Include saved notes")
    notesChoice.tap()
    assertDisclosure("The full saved notes will be included in this file.")
    // Do not open a destination or export actual data from the UI test.
    app.buttons["calendar.cancel"].tap()
    XCTAssertTrue(savedRow.waitForExistence(timeout: 8))
    savedRow.tap()
    for _ in 0..<4 where !notesChoice.isHittable { app.swipeUp() }
    XCTAssertTrue(notesChoice.isHittable)
    XCTAssertEqual(notesChoice.label, "Include saved notes")
    assertDisclosure("Saved notes are not included.")
  }

  @MainActor
  func testCalendarHomeScreenshot() {
    continueAfterFailure = false
    let app = launchReferenceHome()
    let selected = app.buttons["calendar.day.2027-01-12"]
    let summary = app.staticTexts["calendar.summary"]
    XCTAssertTrue(selected.waitForExistence(timeout: 8))
    XCTAssertTrue(summary.waitForExistence(timeout: 8))
    XCTAssertEqual(summary.label, "4 events • 4h 45m")
    for title in ["Morning Review & Plan", "Prototype Walkthrough: Button States",
                  "Midday music break", "Reading Hour: Color and Typography"] {
      XCTAssertTrue(row(title, in: app).isHittable, "Agenda must show \(title) before capture")
    }
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    let capture = XCTAttachment(
      data: XCUIScreen.main.screenshot().pngRepresentation, uniformTypeIdentifier: "public.png"
    )
    capture.name = "calendar-home-reference-ios"
    capture.lifetime = .keepAlways
    add(capture)
  }

  @MainActor
  private func launchReferenceHome() -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = UUID().uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_HOME_PREVIEW"] = "1"
    app.launchArguments = [
      "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
      "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL",
    ]
    app.launch()
    return app
  }

  @MainActor
  func testReferenceMonthHomeAndInteractions() {
    continueAfterFailure = false
    let app = launchReferenceHome()

    let selected = app.buttons["calendar.day.2027-01-12"]
    let summary = app.staticTexts["calendar.summary"]
    XCTAssertTrue(selected.waitForExistence(timeout: 8))
    XCTAssertTrue(summary.waitForExistence(timeout: 8))
    XCTAssertEqual(summary.label, "4 events • 4h 45m")
    XCTAssertTrue(row("Morning Review & Plan", in: app).isHittable)
    XCTAssertTrue(row("Reading Hour: Color and Typography", in: app).isHittable)
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)

    app.buttons["calendar.day.2027-01-13"].tap()
    XCTAssertTrue(row("Work sample", in: app).waitForExistence(timeout: 8))
    XCTAssertEqual(summary.label, "3 events")
    app.buttons["calendar.today"].tap()
    XCTAssertTrue(row("Morning Review & Plan", in: app).waitForExistence(timeout: 8))

    app.buttons["calendar.layers"].tap()
    let personal = app.buttons["calendar.category.personal"]
    XCTAssertTrue(personal.waitForExistence(timeout: 8))
    XCTAssertEqual(personal.value as? String, "Shown")
    personal.tap()
    let hidden = XCTNSPredicateExpectation(
      predicate: NSPredicate(format: "value == %@", "Hidden"), object: personal
    )
    XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 8), .completed)
    app.buttons["calendar.panel.done"].tap()
    let filtered = XCTNSPredicateExpectation(
      predicate: NSPredicate(format: "label == %@", "3 events • 3h 45m"), object: summary
    )
    XCTAssertEqual(XCTWaiter.wait(for: [filtered], timeout: 8), .completed)
    XCTAssertFalse(row("Midday music break", in: app).exists)

    app.buttons["calendar.search"].tap()
    let search = app.textFields["calendar.search.query"]
    XCTAssertTrue(search.waitForExistence(timeout: 8))
    search.tap()
    search.typeText("Morning Review")
    let result = app.buttons.matching(identifier: "calendar.search.result").firstMatch
    XCTAssertTrue(result.waitForExistence(timeout: 8))
    result.tap()
    XCTAssertTrue(row("Morning Review & Plan", in: app).waitForExistence(timeout: 8))

    app.buttons["calendar.mode.Day"].tap()
    XCTAssertFalse(selected.exists)
    XCTAssertTrue(row("Morning Review & Plan", in: app).isHittable)
    app.buttons["calendar.mode.Month"].tap()
    XCTAssertTrue(selected.waitForExistence(timeout: 8))

    app.buttons["calendar.fab"].tap()
    XCTAssertTrue(app.textFields["calendar.title"].waitForExistence(timeout: 8))
    app.buttons["calendar.cancel"].tap()
    XCTAssertTrue(selected.waitForExistence(timeout: 8))
  }

  @MainActor
  func testCalendarAgendaScreenshot() {
    continueAfterFailure = false
    let app = launchReferenceAgenda()
    let tuesday = app.staticTexts["calendar.agenda.day.2027-01-12"]
    let summary = app.staticTexts["calendar.agenda.count.2027-01-12"]
    XCTAssertTrue(tuesday.waitForExistence(timeout: 8))
    XCTAssertTrue(tuesday.label.contains("Today"))
    XCTAssertEqual(summary.label, "4 events")
    for (day, count) in [("13", "2 events"), ("14", "1 event"), ("15", "2 events")] {
      let heading = app.staticTexts["calendar.agenda.day.2027-01-" + day]
      XCTAssertTrue(heading.waitForExistence(timeout: 8))
      XCTAssertFalse(heading.label.contains("Today"))
      XCTAssertEqual(app.staticTexts["calendar.agenda.count.2027-01-" + day].label, count)
    }
    XCTAssertFalse(app.staticTexts["calendar.agenda.day.2027-01-11"].exists)
    for title in ["Morning Review & Plan", "Prototype Walkthrough: Button States",
                  "Midday music break", "Reading Hour: Color and Typography",
                  "Weekly Build Review", "Afternoon Reading", "Project Welcome Session",
                  "Planning Debrief"] {
      XCTAssertTrue(row(title, in: app).isHittable, "Agenda must show \(title) before capture")
    }
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    let capture = XCTAttachment(
      data: XCUIScreen.main.screenshot().pngRepresentation, uniformTypeIdentifier: "public.png"
    )
    capture.name = "calendar-agenda-reference-ios"
    capture.lifetime = .keepAlways
    add(capture)
  }

  @MainActor
  func testAgendaNavigationAndInteractions() {
    continueAfterFailure = false
    let app = launchReferenceAgenda()
    let first = row("Morning Review & Plan", in: app)
    XCTAssertTrue(first.waitForExistence(timeout: 8))
    first.tap()
    let editor = app.textFields["calendar.title"]
    XCTAssertTrue(editor.waitForExistence(timeout: 8))
    XCTAssertEqual(editor.value as? String, "Morning Review & Plan")
    app.buttons["calendar.cancel"].tap()

    let scroll = app.scrollViews.firstMatch
    XCTAssertTrue(scroll.exists)
    scroll.swipeUp()
    XCTAssertTrue(app.buttons["calendar.mode.Agenda"].isHittable)
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    app.buttons["calendar.today"].tap()
    let scrolledHome = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == true"), object: first)
    XCTAssertEqual(XCTWaiter.wait(for: [scrolledHome], timeout: 8), .completed)

    app.buttons["calendar.layers"].tap()
    let personal = app.buttons["calendar.category.personal"]
    XCTAssertTrue(personal.waitForExistence(timeout: 8))
    XCTAssertEqual(personal.value as? String, "Shown")
    personal.tap()
    let hidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", "Hidden"), object: personal)
    XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 8), .completed)
    app.buttons["calendar.panel.done"].tap()
    let summary = app.staticTexts["calendar.agenda.count.2027-01-12"]
    let filtered = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", "3 events"), object: summary)
    XCTAssertEqual(XCTWaiter.wait(for: [filtered], timeout: 8), .completed)
    XCTAssertFalse(row("Midday music break", in: app).exists)

    create("New sample agenda plan", in: app)
    XCTAssertTrue(app.buttons["calendar.mode.Agenda"].isHittable)
    XCTAssertEqual(summary.label, "4 events")

    app.buttons["calendar.mode.Month"].tap()
    let jan13 = app.buttons["calendar.day.2027-01-13"]
    XCTAssertTrue(jan13.waitForExistence(timeout: 8))
    jan13.tap()
    app.buttons["calendar.mode.Agenda"].tap()
    XCTAssertTrue(app.staticTexts["calendar.agenda.day.2027-01-13"].waitForExistence(timeout: 8))
    XCTAssertFalse(app.staticTexts["calendar.agenda.day.2027-01-12"].exists)
    XCTAssertFalse(first.exists)
  }

  @MainActor
  private func launchReferenceAgenda() -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = UUID().uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_AGENDA_PREVIEW"] = "1"
    app.launchArguments = [
      "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
      "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL",
    ]
    app.launch()
    let agenda = app.buttons["calendar.mode.Agenda"]
    XCTAssertTrue(agenda.waitForExistence(timeout: 8))
    agenda.tap()
    let menu = app.descendants(matching: .any).matching(identifier: "calendar.month").firstMatch
    XCTAssertTrue(menu.waitForExistence(timeout: 8))
    XCTAssertEqual(menu.label, "Agenda")
    return app
  }

  @MainActor
  private func launch(_ token: UUID) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = token.uuidString
    app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    let month = app.descendants(matching: .any).matching(identifier: "calendar.month").firstMatch
    XCTAssertTrue(month.waitForExistence(timeout: 8))
    XCTAssertEqual(month.label, "February 2032", "Fixture must start at the synthetic date")
    return app
  }

  @MainActor
  private func newEvent(in app: XCUIApplication) {
    let button = app.buttons["calendar.new"]
    XCTAssertTrue(button.waitForExistence(timeout: 8))
    let enabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: button)
    XCTAssertEqual(XCTWaiter.wait(for: [enabled], timeout: 8), .completed)
    button.tap()
  }

  @MainActor
  private func enterTitle(_ value: String, in app: XCUIApplication) {
    let field = app.textFields["calendar.title"]
    XCTAssertTrue(field.waitForExistence(timeout: 8))
    // Tap the trailing edge so the short synthetic title is edited from its end.
    field.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
    if let old = field.value as? String, !old.isEmpty, old != field.placeholderValue {
      field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count))
    }
    field.typeText(value)
    XCTAssertEqual(field.value as? String, value)
  }

  @MainActor
  private func create(_ name: String, in app: XCUIApplication) {
    newEvent(in: app)
    enterTitle(name, in: app)
    app.buttons["calendar.save"].tap()
    XCTAssertTrue(row(name, in: app).waitForExistence(timeout: 8))
  }

  @MainActor
  private func requestDelete(in app: XCUIApplication) {
    let button = app.buttons["calendar.delete.request"]
    for _ in 0..<3 where !button.isHittable { app.swipeUp() }
    XCTAssertTrue(button.isHittable)
    button.tap()
    XCTAssertTrue(app.buttons["Delete"].waitForExistence(timeout: 8))
  }

  @MainActor
  private func row(_ title: String, in app: XCUIApplication) -> XCUIElement {
    app.buttons.matching(
      NSPredicate(format: "identifier == %@ AND label CONTAINS %@", "calendar.event", title)
    ).firstMatch
  }

  @MainActor
  private func assertGone(_ element: XCUIElement) {
    let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: element)
    XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 8), .completed)
  }
}
