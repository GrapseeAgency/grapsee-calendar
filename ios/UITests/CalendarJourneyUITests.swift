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
  private func launch(_ token: UUID) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = token.uuidString
    app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    let month = app.staticTexts["calendar.month"]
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
