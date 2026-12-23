import CoreGraphics
import Foundation
import ImageIO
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
    detailEdit(in: app)
    enterTitle(revised, in: app)
    app.buttons["calendar.save"].tap()
    closeDetail(in: app)
    assertGone(row(original, in: app))
    XCTAssertTrue(row(revised, in: app).waitForExistence(timeout: 8))

    row(revised, in: app).tap()
    detailEdit(in: app)
    enterTitle(discarded, in: app)
    app.buttons["calendar.cancel"].tap()
    closeDetail(in: app)
    XCTAssertTrue(row(revised, in: app).waitForExistence(timeout: 8))
    XCTAssertFalse(row(discarded, in: app).exists)

    app.terminate()
    let reopened = launch(token)
    XCTAssertTrue(row(revised, in: reopened).waitForExistence(timeout: 8))
    XCTAssertFalse(row(original, in: reopened).exists)
    row(revised, in: reopened).tap()
    requestDelete(in: reopened)
    reopened.buttons["Keep event"].tap()
    XCTAssertTrue(reopened.buttons["calendar.detail.edit"].waitForExistence(timeout: 8))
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
    let hideKeyboard = app.buttons["calendar.editor.dismiss-keyboard"]
    XCTAssertTrue(hideKeyboard.waitForExistence(timeout: 8))
    hideKeyboard.tap()
    let notes = app.descendants(matching: .any).matching(identifier: "calendar.notes").firstMatch
    let editorScroll = app.scrollViews.firstMatch
    for _ in 0..<3 where !notes.isHittable { editorScroll.swipeUp() }
    XCTAssertTrue(notes.isHittable)
    notes.tap()
    notes.typeText("A fictional private note")
    app.buttons["calendar.save"].tap()
    let savedRow = row(savedTitle, in: app)
    XCTAssertTrue(savedRow.waitForExistence(timeout: 8))

    savedRow.tap()
    openDetailExport(in: app)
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
    app.buttons["calendar.export.cancel"].tap()
    closeDetail(in: app)
    XCTAssertTrue(savedRow.waitForExistence(timeout: 8))
    savedRow.tap()
    openDetailExport(in: app)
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
    XCTAssertTrue(app.buttons["calendar.detail.edit"].waitForExistence(timeout: 8))
    closeDetail(in: app)
    app.buttons["calendar.panel.done"].tap()
    XCTAssertTrue(row("Morning Review & Plan", in: app).waitForExistence(timeout: 8))

    app.buttons["calendar.mode.Day"].tap()
    XCTAssertFalse(selected.exists)
    let dayEvent = timelineEvent("Morning Review & Plan", in: app)
    let dayEventVisible = XCTNSPredicateExpectation(
      predicate: NSPredicate(format: "hittable == true"), object: dayEvent
    )
    XCTAssertEqual(XCTWaiter.wait(for: [dayEventVisible], timeout: 8), .completed)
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
    detailEdit(in: app)
    let editor = app.textFields["calendar.title"]
    XCTAssertTrue(editor.waitForExistence(timeout: 8))
    XCTAssertEqual(editor.value as? String, "Morning Review & Plan")
    app.buttons["calendar.cancel"].tap()
    closeDetail(in: app)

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
  func testDayTimelineScreenshot() {
    continueAfterFailure = false
    let app = launchTimetable(mode: "Day")
    XCTAssertTrue(timelineEvent("Morning Review & Plan", in: app).waitForExistence(timeout: 8))
    XCTAssertTrue(timelineEvent("Reading Hour: Color and Typography", in: app).isHittable)
    XCTAssertTrue(app.buttons.matching(identifier: "calendar.timeline.all-day").firstMatch.isHittable)
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    captureTimeline("calendar-day-reference-ios")
  }

  @MainActor
  func testThreeDayTimelineScreenshot() {
    continueAfterFailure = false
    let app = launchTimetable(mode: "3-Day")
    XCTAssertTrue(app.buttons["calendar.timeline.day.2027-01-14"].waitForExistence(timeout: 8))
    XCTAssertTrue(timelineEvent("Weekly Build Review", in: app).waitForExistence(timeout: 8))
    XCTAssertTrue(timelineEvent("Demo Rehearsal", in: app).isHittable)
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    captureTimeline("calendar-three-day-reference-ios")
  }

  @MainActor
  func testWeekTimelineScreenshot() {
    continueAfterFailure = false
    let app = launchTimetable(mode: "Week")
    XCTAssertTrue(app.buttons["calendar.timeline.day.2027-01-10"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons["calendar.timeline.day.2027-01-16"].isHittable)
    XCTAssertTrue(timelineEvent("Planning Sync", in: app).isHittable)
    XCTAssertTrue(timelineEvent("Morning Walk", in: app).isHittable)
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    captureTimeline("calendar-week-reference-ios")
  }

  @MainActor
  func testYearOverviewScreenshot() {
    continueAfterFailure = false
    let app = launchTimetable(mode: "Year")
    XCTAssertTrue(app.buttons["calendar.year.month.1"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons["calendar.year.month.12"].isHittable)
    let summary = app.staticTexts["calendar.year.summary"]
    XCTAssertTrue(summary.waitForExistence(timeout: 8))
    XCTAssertTrue(summary.isHittable, "Year count must be visible without scrolling before capture")
    XCTAssertTrue(summary.label.contains("20 events in 2027"))
    XCTAssertTrue(app.buttons["calendar.new"].isHittable)
    captureTimeline("calendar-year-reference-ios")
  }

  @MainActor
  func testTimetableNavigationAndTimedCreation() {
    continueAfterFailure = false
    let app = launchTimetable(mode: "Day")
    let gap = app.buttons["calendar.timeline.gap.2027-01-12.810"]
    XCTAssertTrue(gap.waitForExistence(timeout: 8))
    XCTAssertTrue(gap.isHittable)
    gap.tap()
    let allDay = app.switches["calendar.editor.all-day"]
    XCTAssertTrue(allDay.waitForExistence(timeout: 8))
    XCTAssertEqual(allDay.value as? String, "0")
    enterTitle("Afternoon sample booking", in: app)
    app.buttons["calendar.save"].tap()
    let saved = timelineEvent("Afternoon sample booking", in: app)
    XCTAssertTrue(saved.waitForExistence(timeout: 8))
    XCTAssertTrue(saved.label.contains("13:30–14:30"))
    saved.tap()
    detailEdit(in: app)
    XCTAssertTrue(app.textFields["calendar.title"].waitForExistence(timeout: 8))
    app.buttons["calendar.cancel"].tap()
    closeDetail(in: app)

    app.buttons["calendar.mode.3-Day"].tap()
    XCTAssertTrue(app.buttons["calendar.timeline.day.2027-01-14"].waitForExistence(timeout: 8))
    app.buttons["calendar.mode.Week"].tap()
    XCTAssertTrue(app.buttons["calendar.timeline.day.2027-01-10"].waitForExistence(timeout: 8))
    app.buttons["calendar.mode.Year"].tap()
    let february = app.buttons["calendar.year.month.2"]
    XCTAssertTrue(february.waitForExistence(timeout: 8))
    february.tap()
    XCTAssertTrue(app.buttons["calendar.day.2027-02-01"].waitForExistence(timeout: 8))
  }

  @MainActor
  private func launchTimetable(mode: String) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = UUID().uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_TIMETABLE_PREVIEW"] = "1"
    app.launchArguments = [
      "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
      "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL",
    ]
    app.launch()
    let segment = app.buttons["calendar.mode." + mode]
    XCTAssertTrue(segment.waitForExistence(timeout: 8))
    segment.tap()
    return app
  }

  @MainActor
  private func timelineEvent(_ title: String, in app: XCUIApplication) -> XCUIElement {
    app.buttons.matching(
      NSPredicate(format: "identifier == %@ AND label CONTAINS %@", "calendar.timeline.event", title)
    ).firstMatch
  }

  @MainActor
  private func captureTimeline(_ name: String) {
    let capture = XCTAttachment(
      data: XCUIScreen.main.screenshot().pngRepresentation, uniformTypeIdentifier: "public.png"
    )
    capture.name = name
    capture.lifetime = .keepAlways
    add(capture)
  }

  @MainActor
  func testEventDetailScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    row("Prototype Walkthrough: Button States", in: app).tap()
    XCTAssertTrue(app.buttons["calendar.detail.edit"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["Sample Workshop"].exists)
    captureTimeline("calendar-detail-reference-ios")
  }

  @MainActor
  func testEventEditorScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    row("Prototype Walkthrough: Button States", in: app).tap()
    detailEdit(in: app)
    XCTAssertTrue(app.textFields["calendar.title"].waitForExistence(timeout: 8))
    XCTAssertEqual(app.textFields["calendar.title"].value as? String, "Prototype Walkthrough: Button States")
    XCTAssertTrue(app.staticTexts["Edit Event"].exists)
    app.buttons["calendar.cancel"].tap()
    closeDetail(in: app)

    newEvent(in: app)
    XCTAssertTrue(app.staticTexts["New Event"].waitForExistence(timeout: 8))
    let standard = app.switches["calendar.editor.all-day"]
    XCTAssertTrue(standard.waitForExistence(timeout: 8))
    standard.tap()
    XCTAssertEqual(standard.value as? String, "0")
    app.buttons["calendar.editor.calendar.work"].tap()
    enterTitle("Prototype Review: Interaction Notes", in: app)
    hideEditorKeyboard(in: app)
    let scroll = app.scrollViews.firstMatch
    let location = app.textFields["calendar.editor.location"]
    for _ in 0..<3 where !location.isHittable { scroll.swipeUp() }
    XCTAssertTrue(location.isHittable)
    location.tap()
    location.typeText("Sample Workshop")
    hideEditorKeyboard(in: app)
    let notes = app.descendants(matching: .any).matching(identifier: "calendar.notes").firstMatch
    for _ in 0..<3 where !notes.isHittable { scroll.swipeUp() }
    XCTAssertTrue(notes.isHittable)
    notes.tap()
    notes.typeText("Compare the draft interactions and write a short review.")
    hideEditorKeyboard(in: app)
    let title = app.textFields["calendar.title"]
    for _ in 0..<3 where !title.isHittable { scroll.swipeDown() }
    XCTAssertTrue(title.isHittable)
    XCTAssertEqual(title.value as? String, "Prototype Review: Interaction Notes")
    captureTimeline("calendar-editor-reference-ios")
  }

  @MainActor
  func testEventSearchScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    let query = populateSearch("Prototype", in: app)
    query.typeText("\n")
    XCTAssertTrue(app.staticTexts["UPCOMING MATCHES (2)"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["PAST MATCHES (1)"].exists)
    captureTimeline("calendar-search-reference-ios")
  }

  @MainActor
  func testCalendarsFocusSetsScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    app.buttons["calendar.layers"].tap()
    assertWorkspace("Calendars & Focus Sets", in: app)
    XCTAssertTrue(app.buttons["calendar.category.work"].exists)
    captureTimeline("calendar-calendars-reference-ios")
  }

  @MainActor
  func testEventTemplatesScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openTemplates(in: app)
    assertWorkspace("Event Templates", in: app)
    XCTAssertTrue(app.staticTexts["Morning Review & Plan"].exists)
    captureTimeline("calendar-templates-reference-ios")
  }

  @MainActor
  func testCalendarSettingsScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openSettings(in: app)
    assertWorkspace("Settings", in: app)
    XCTAssertTrue(app.buttons["calendar.settings.duration"].exists)
    captureTimeline("calendar-settings-reference-ios")
  }

  @MainActor
  func testSharedDarkHomeProfileAndDurationUseOneSurfacePalette() throws {
    let app = launchEditorReference(UUID())
    app.buttons["calendar.profile.open"].tap()
    let appearance = app.buttons["calendar.profile.appearance"]
    XCTAssertTrue(appearance.waitForExistence(timeout: 8))
    appearance.tap()
    let theme = app.buttons["calendar.settings.theme"]
    XCTAssertTrue(theme.waitForExistence(timeout: 8))
    theme.tap()
    app.buttons["Dark"].tap()
    let accent = app.buttons["calendar.settings.accent"]
    XCTAssertTrue(accent.waitForExistence(timeout: 8))
    accent.tap()
    app.buttons["Forest"].tap()
    XCTAssertEqual(accent.value as? String, "Forest")
    app.buttons["calendar.panel.done"].tap()
    let profileBack = app.buttons["calendar.profile.back"]
    XCTAssertTrue(profileBack.waitForExistence(timeout: 8))
    profileBack.tap()

    let avatar = app.buttons["calendar.profile.open"]
    XCTAssertTrue(avatar.waitForExistence(timeout: 8))
    let home = try sampleScreenPixel(in: app, x: app.frame.minX + 5, y: avatar.frame.midY)
    XCTAssertLessThan(home.max() ?? 255, 60)
    XCTAssertLessThanOrEqual((home.max() ?? 255) - (home.min() ?? 0), 3)
    captureTimeline("calendar-shared-dark-home-ios")
    avatar.tap()
    XCTAssertTrue(profileBack.waitForExistence(timeout: 8))
    let profile = try sampleScreenPixel(in: app, x: profileBack.frame.minX - 3, y: profileBack.frame.midY)
    XCTAssertTrue(zip(home, profile).allSatisfy { abs($0.0 - $0.1) <= 5 },
                  "Home and profile must use the same dark base; Home=\(home), Account=\(profile)")
    captureTimeline("calendar-shared-dark-profile-ios")

    let settings = app.buttons["calendar.profile.settings"]
    XCTAssertTrue(settings.waitForExistence(timeout: 8))
    settings.tap()
    let duration = app.buttons["calendar.settings.duration"]
    XCTAssertTrue(duration.waitForExistence(timeout: 8))
    if !duration.isHittable { app.scrollViews.firstMatch.swipeDown() }
    duration.tap()
    let cancel = app.buttons["calendar.duration.cancel"]
    XCTAssertTrue(cancel.waitForExistence(timeout: 8))
    let overlay = try sampleScreenPixel(in: app, x: cancel.frame.minX - 5, y: cancel.frame.midY)
    XCTAssertTrue(zip(home, overlay).allSatisfy { abs($0.0 - $0.1) <= 5 },
                  "Modal padding must use the same dark base; Home=\(home), Modal=\(overlay)")
    captureTimeline("calendar-shared-dark-duration-ios")
    cancel.tap()
  }

  @MainActor
  private func sampleScreenPixel(in app: XCUIApplication, x: CGFloat, y: CGFloat) throws -> [Int] {
    let bytes = XCUIScreen.main.screenshot().pngRepresentation
    let source = try XCTUnwrap(CGImageSourceCreateWithData(bytes as CFData, nil))
    let image = try XCTUnwrap(CGImageSourceCreateImageAtIndex(source, 0, nil))
    let frame = app.frame
    let px = CGFloat(image.width) * (x - frame.minX) / frame.width
    let py = CGFloat(image.height) * (y - frame.minY) / frame.height
    let crop = try XCTUnwrap(image.cropping(to: CGRect(x: floor(px), y: floor(py), width: 1, height: 1)))
    var pixel = [UInt8](repeating: 0, count: 4)
    let decoded = pixel.withUnsafeMutableBytes { bytes -> Bool in
      guard let context = CGContext(data: bytes.baseAddress, width: 1, height: 1, bitsPerComponent: 8,
        bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
      else { return false }
      context.draw(crop, in: CGRect(x: 0, y: 0, width: 1, height: 1))
      return true
    }
    XCTAssertTrue(decoded)
    return pixel.prefix(3).map(Int.init)
  }

  @MainActor
  func testCalendarWarmDurationRespectsAppAppearanceAndPersists() {
    let token = UUID()
    let app = launchEditorReference(token)
    openSettings(in: app)
    let theme = app.buttons["calendar.settings.theme"]
    XCTAssertTrue(theme.waitForExistence(timeout: 8))
    if !theme.isHittable { app.scrollViews.firstMatch.swipeUp() }
    theme.tap()
    app.buttons["Dark"].tap()
    let duration = app.buttons["calendar.settings.duration"]
    if !duration.isHittable { app.scrollViews.firstMatch.swipeDown() }
    duration.tap()
    let overlay = app.descendants(matching: .any).matching(identifier: "calendar.duration.overlay").firstMatch
    XCTAssertTrue(overlay.waitForExistence(timeout: 8))
    XCTAssertEqual(overlay.value as? String, "Dark appearance")
    let selected = app.buttons["calendar.duration.option.60"]
    let first = app.buttons["calendar.duration.option.15"]
    let last = app.buttons["calendar.duration.option.120"]
    XCTAssertEqual(selected.value as? String, "Selected")
    XCTAssertEqual(first.value as? String, "Not selected")
    XCTAssertTrue(app.buttons["calendar.duration.cancel"].isHittable)
    captureTimeline("calendar-warm-duration-dark-ios")
    let list = app.scrollViews["calendar.duration.scroll"]
    for _ in 0..<3 where !last.isHittable { list.swipeUp() }
    XCTAssertTrue(last.isHittable)
    last.tap()

    if !theme.isHittable { app.scrollViews.firstMatch.swipeUp() }
    theme.tap()
    app.buttons["Light (Cream)"].tap()
    if !duration.isHittable { app.scrollViews.firstMatch.swipeDown() }
    duration.tap()
    XCTAssertTrue(overlay.waitForExistence(timeout: 8))
    XCTAssertEqual(overlay.value as? String, "Light appearance")
    captureTimeline("calendar-warm-duration-light-ios")
    app.buttons["calendar.duration.cancel"].tap()
    app.terminate()

    let reopened = launchEditorReference(token)
    openSettings(in: reopened)
    let persisted = reopened.buttons["calendar.settings.duration"]
    XCTAssertTrue(persisted.waitForExistence(timeout: 8))
    XCTAssertEqual(persisted.value as? String, "2h")
  }

  @MainActor
  private func openSettings(in app: XCUIApplication) {
    app.buttons["calendar.profile.open"].tap()
    let settings = app.buttons["calendar.profile.settings"]
    XCTAssertTrue(settings.waitForExistence(timeout: 8))
    settings.tap()
    XCTAssertTrue(app.staticTexts["calendar.workspace.title"].waitForExistence(timeout: 8))
  }

  @MainActor
  func testAccountGuestRoutesAndAppearanceAffectsCalendar() {
    let token = UUID()
    let app = launchEditorReference(token)
    let selectedDate = app.buttons["calendar.day.2027-01-12"]
    XCTAssertTrue(selectedDate.waitForExistence(timeout: 8))
    let standardHeight = selectedDate.frame.height
    app.buttons["calendar.profile.open"].tap()
    XCTAssertTrue(app.staticTexts["calendar.profile.guest"].waitForExistence(timeout: 8))
    let appearance = app.buttons["calendar.profile.appearance"]
    XCTAssertTrue(appearance.waitForExistence(timeout: 8))
    appearance.tap()
    let density = app.buttons["calendar.settings.month-density"]
    XCTAssertTrue(density.waitForExistence(timeout: 8))
    density.tap()
    app.buttons["Spacious"].tap()
    XCTAssertEqual(density.value as? String, "Spacious")
    let text = app.buttons["calendar.settings.event-text"]
    text.tap()
    app.buttons["Larger event titles"].tap()
    XCTAssertEqual(text.value as? String, "Larger event titles")
    let accent = app.buttons["calendar.settings.accent"]
    accent.tap()
    app.buttons["Forest"].tap()
    XCTAssertEqual(accent.value as? String, "Forest")
    app.buttons["calendar.panel.done"].tap()
    XCTAssertTrue(app.buttons["calendar.profile.back"].waitForExistence(timeout: 8))
    app.buttons["calendar.profile.back"].tap()
    XCTAssertTrue(selectedDate.waitForExistence(timeout: 8))
    XCTAssertGreaterThan(selectedDate.frame.height, standardHeight)
    app.terminate()

    let reopened = launchEditorReference(token)
    reopened.buttons["calendar.profile.open"].tap()
    XCTAssertTrue(reopened.staticTexts["calendar.profile.guest"].waitForExistence(timeout: 8))
    captureTimeline("calendar-account-guest-reference-ios")
    let persistedAppearance = reopened.buttons["calendar.profile.appearance"]
    persistedAppearance.tap()
    XCTAssertTrue(reopened.buttons["calendar.settings.month-density"].waitForExistence(timeout: 8))
    XCTAssertEqual(reopened.buttons["calendar.settings.month-density"].value as? String, "Spacious")
    XCTAssertEqual(reopened.buttons["calendar.settings.event-text"].value as? String, "Larger event titles")
    XCTAssertEqual(reopened.buttons["calendar.settings.accent"].value as? String, "Forest")
  }

  @MainActor
  func testGuestAccountWebsiteActionsRejectWithoutConnectingCalendar() {
    let token = UUID()
    let app = launchEditorReference(token, rejectAccountBrowser: true)
    app.buttons["calendar.profile.open"].tap()
    let guest = app.staticTexts["calendar.profile.guest"]
    XCTAssertTrue(guest.waitForExistence(timeout: 8))
    let links = [
      ("calendar.profile.browser-sign-in", "https://grapsee.com/account-signin?next=%2Fmail"),
      ("calendar.profile.browser-create", "https://grapsee.com/account-signin?mode=signup"),
      ("calendar.profile.help", "https://grapsee.com/help/products/grapmail"),
    ]
    for (identifier, url) in links {
      let action = app.buttons[identifier]
      XCTAssertTrue(action.waitForExistence(timeout: 8))
      action.tap()
      XCTAssertTrue(app.staticTexts["Could not open browser"].waitForExistence(timeout: 8))
      XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", url)).firstMatch.exists)
      app.buttons["OK"].tap()
      XCTAssertTrue(guest.exists)
      XCTAssertTrue(app.staticTexts["calendar.profile.device-status"].label.contains("No account connected"))
    }
    let local = app.buttons["calendar.profile.settings"]
    if !local.isHittable { app.swipeUp() }
    XCTAssertTrue(local.isHittable)
    local.tap()
    XCTAssertTrue(app.buttons["calendar.settings.week-start"].waitForExistence(timeout: 8))
    app.terminate()

    let reopened = launchEditorReference(token)
    reopened.buttons["calendar.profile.open"].tap()
    XCTAssertTrue(reopened.staticTexts["calendar.profile.guest"].waitForExistence(timeout: 8))
    XCTAssertTrue(reopened.staticTexts["calendar.profile.device-status"].label.contains("No account connected"))
  }

  @MainActor
  func testFictionalNativeIdentityLinkAndDisconnectDoNotChangeCalendar() {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = UUID().uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_EDITOR_PREVIEW"] = "1"
    app.launchEnvironment["GRAPSEE_CALENDAR_TEST_NATIVE_IDENTITY"] = "1"
    app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    XCTAssertTrue(row("Prototype Walkthrough: Button States", in: app).waitForExistence(timeout: 8))
    app.buttons["calendar.profile.open"].tap()
    let link = app.buttons["calendar.profile.native.link"]
    XCTAssertTrue(link.waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["calendar.profile.guest"].exists)
    link.tap()
    XCTAssertTrue(app.staticTexts["calendar.profile.linked"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons["calendar.profile.browser-sign-in"].exists)
    let unlink = app.buttons["calendar.profile.native.unlink"]
    XCTAssertTrue(unlink.waitForExistence(timeout: 8))
    unlink.tap()
    let confirm = app.buttons["calendar.profile.native.confirm-unlink"]
    XCTAssertTrue(confirm.waitForExistence(timeout: 8))
    confirm.tap()
    XCTAssertTrue(link.waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["calendar.profile.guest"].exists)
    app.buttons["calendar.profile.back"].tap()
    XCTAssertTrue(row("Prototype Walkthrough: Button States", in: app).waitForExistence(timeout: 8))
  }

  @MainActor
  func testCalendarWarmAddModalScreenshot() {
    let app = launchEditorReference(UUID())
    app.buttons["calendar.layers"].tap()
    let add = app.buttons["calendar.calendar.add"]
    XCTAssertTrue(add.waitForExistence(timeout: 8))
    add.tap()
    let calendar = app.buttons["calendar.add-choice.calendar"]
    let focus = app.buttons["calendar.add-choice.focus"]
    let cancel = app.buttons["calendar.add-choice.cancel"]
    XCTAssertTrue(calendar.waitForExistence(timeout: 8))
    XCTAssertTrue(focus.isHittable)
    XCTAssertTrue(cancel.isHittable)
    XCTAssertFalse(add.isHittable)
    captureTimeline("calendar-warm-add-reference-ios")
    cancel.tap()
    XCTAssertTrue(add.waitForExistence(timeout: 8))
    XCTAssertFalse(calendar.exists)
    add.tap()
    XCTAssertTrue(focus.waitForExistence(timeout: 8))
    focus.tap()
    XCTAssertTrue(app.textFields["calendar.workspace.name"].waitForExistence(timeout: 8))
    app.buttons["calendar.workspace.cancel"].tap()
    XCTAssertTrue(add.waitForExistence(timeout: 8))
  }

  @MainActor
  func testEditorDetailsAndLocalCalendarPersist() {
    continueAfterFailure = false
    let token = UUID()
    let app = launchEditorReference(token)
    app.buttons["calendar.layers"].tap()
    let add = app.buttons["calendar.calendar.add"]
    XCTAssertTrue(add.waitForExistence(timeout: 8))
    add.tap()
    let addCalendar = app.buttons["calendar.add-choice.calendar"]
    XCTAssertTrue(addCalendar.waitForExistence(timeout: 8))
    addCalendar.tap()
    let name = app.textFields["calendar.workspace.name"]
    XCTAssertTrue(name.waitForExistence(timeout: 8))
    name.tap()
    name.typeText("Sample Projects Two")
    let hideKeyboard = app.buttons["calendar.workspace.keyboard"]
    if hideKeyboard.exists { hideKeyboard.tap() }
    app.buttons["calendar.workspace.save"].tap()
    XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Sample Projects Two")).firstMatch.waitForExistence(timeout: 8))
    app.buttons["calendar.panel.done"].tap()

    newEvent(in: app)
    enterTitle("Test Workshop Followup", in: app)
    let location = app.textFields["calendar.editor.location"]
    XCTAssertTrue(location.waitForExistence(timeout: 8))
    location.tap()
    location.typeText("Sample Study Room")
    app.buttons["calendar.save"].tap()
    XCTAssertTrue(row("Test Workshop Followup", in: app).waitForExistence(timeout: 8))
    app.terminate()

    let reopened = launchEditorReference(token)
    XCTAssertTrue(row("Test Workshop Followup", in: reopened).waitForExistence(timeout: 8))
    row("Test Workshop Followup", in: reopened).tap()
    XCTAssertTrue(reopened.staticTexts["Sample Study Room"].waitForExistence(timeout: 8))
    closeDetail(in: reopened)
    reopened.buttons["calendar.layers"].tap()
    XCTAssertTrue(reopened.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Sample Projects Two")).firstMatch.waitForExistence(timeout: 8))
  }

  @MainActor
  private func launchEditorReference(_ token: UUID = UUID(), rejectAccountBrowser: Bool = false) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = token.uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_EDITOR_PREVIEW"] = "1"
    if rejectAccountBrowser {
      app.launchEnvironment["GRAPSEE_CALENDAR_REJECT_ACCOUNT_BROWSER"] = "1"
    }
    app.launchArguments = [
      "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
      "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL",
    ]
    app.launch()
    XCTAssertTrue(row("Prototype Walkthrough: Button States", in: app).waitForExistence(timeout: 8))
    return app
  }
  @MainActor
  private func openTemplates(in app: XCUIApplication) {
    app.descendants(matching: .any).matching(identifier: "calendar.month").firstMatch.tap()
    let option = app.buttons["Event Templates"]
    XCTAssertTrue(option.waitForExistence(timeout: 8))
    option.tap()
  }
  @MainActor
  private func assertWorkspace(_ title: String, in app: XCUIApplication) {
    let header = app.staticTexts["calendar.workspace.title"]
    XCTAssertTrue(header.waitForExistence(timeout: 8))
    XCTAssertEqual(header.label, title)
  }
  @MainActor
  private func populateSearch(_ text: String, in app: XCUIApplication) -> XCUIElement {
    app.buttons["calendar.search"].tap()
    let query = app.textFields["calendar.search.query"]
    XCTAssertTrue(query.waitForExistence(timeout: 8))
    query.tap()
    query.typeText(text)
    return query
  }
  @MainActor
  private func detailEdit(in app: XCUIApplication) {
    let edit = app.buttons["calendar.detail.edit"]
    XCTAssertTrue(edit.waitForExistence(timeout: 8))
    edit.tap()
  }
  @MainActor
  private func hideEditorKeyboard(in app: XCUIApplication) {
    let hide = app.buttons["calendar.editor.dismiss-keyboard"]
    XCTAssertTrue(hide.waitForExistence(timeout: 8))
    hide.tap()
  }
  @MainActor
  private func closeDetail(in app: XCUIApplication) {
    let close = app.buttons["calendar.detail.back"]
    XCTAssertTrue(close.waitForExistence(timeout: 8))
    close.tap()
  }
  @MainActor
  private func openDetailExport(in app: XCUIApplication) {
    let export = app.buttons["calendar.detail.export"]
    XCTAssertTrue(export.waitForExistence(timeout: 8))
    export.tap()
  }

  @MainActor
  func testCalendarViewMenuScreenshot() {
    continueAfterFailure = false
    let app = launchReferenceHome()
    app.buttons["calendar.mode.Month"].tap()
    XCTAssertTrue(app.buttons["calendar.view-menu.Month"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons["calendar.view-menu.week-numbers"].exists)
    XCTAssertTrue(app.staticTexts["Cross-device sync unavailable"].exists)
    captureTimeline("calendar-view-menu-reference-ios")
  }

  @MainActor
  func testCalendarJumpToDateScreenshot() {
    continueAfterFailure = false
    let app = launchReferenceHome()
    openJump(in: app)
    XCTAssertTrue(app.staticTexts["calendar.jump.preview"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["calendar.jump.preview"].label.contains("January 12"))
    XCTAssertTrue(app.buttons["calendar.jump.go"].isHittable)
    captureTimeline("calendar-jump-to-date-reference-ios")
  }

  @MainActor
  func testCalendarDateTimeToolScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    newTimedDraft(in: app)
    app.buttons["calendar.editor.date"].tap()
    XCTAssertTrue(app.buttons["calendar.date-time.done"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons["calendar.date-time.day.2027-01-12"].exists)
    captureTimeline("calendar-date-time-reference-ios")
  }

  @MainActor
  func testDefaultNamedZoneReachesBlankDraft() {
    let app = launchEditorReference(UUID())
    openSettings(in: app)
    let row = app.buttons["calendar.settings.default-zone"]
    XCTAssertTrue(row.waitForExistence(timeout: 8))
    if !row.isHittable { app.scrollViews.firstMatch.swipeUp() }
    row.tap()
    let utc = app.buttons["calendar.timezone.option.UTC"]
    XCTAssertTrue(utc.waitForExistence(timeout: 8))
    if !utc.isHittable { app.scrollViews.firstMatch.swipeUp() }
    utc.tap()
    app.buttons["calendar.timezone.done"].tap()
    XCTAssertEqual(row.value as? String, "UTC")
    app.buttons["calendar.panel.done"].tap()
    XCTAssertTrue(app.buttons["calendar.profile.back"].waitForExistence(timeout: 8))
    app.buttons["calendar.profile.back"].tap()
    newEvent(in: app)
    let allDay = app.switches["calendar.editor.all-day"]
    XCTAssertTrue(allDay.waitForExistence(timeout: 8))
    if allDay.value as? String == "1" { allDay.tap() }
    let zone = app.buttons["calendar.editor.timezone"]
    XCTAssertTrue(zone.waitForExistence(timeout: 8))
    XCTAssertTrue(zone.label.contains("UTC"))
    app.buttons["calendar.cancel"].tap()
  }

  @MainActor
  func testCalendarTimeZoneToolScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    newTimedDraft(in: app)
    app.buttons["calendar.editor.timezone"].tap()
    let eastern = app.buttons["calendar.timezone.option.America/New_York"]
    XCTAssertTrue(eastern.waitForExistence(timeout: 8))
    eastern.tap()
    XCTAssertTrue(app.buttons["calendar.timezone.done"].isHittable)
    captureTimeline("calendar-time-zone-reference-ios")
  }

  @MainActor
  func testCalendarRepeatRulesScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    newTimedDraft(in: app)
    app.buttons["calendar.editor.repeat"].tap()
    let weekly = app.buttons["calendar.repeat.weekly"]
    XCTAssertTrue(weekly.waitForExistence(timeout: 8))
    weekly.tap()
    XCTAssertTrue(app.buttons["calendar.repeat.done"].exists)
    XCTAssertTrue(app.segmentedControls["calendar.repeat.end-mode"].exists)
    captureTimeline("calendar-repeat-rules-reference-ios")
  }

  @MainActor
  func testLocalNotificationOptInDeniedPreservesPreferenceAndOffCancels() {
    let app = notificationFixture(permission: "deny")
    openAlerts(in: app)
    let toggle = app.switches["calendar.alerts.enable-local"]
    XCTAssertTrue(toggle.waitForExistence(timeout: 8))
    XCTAssertEqual(toggle.value as? String, "0")
    toggle.tap()
    let status = app.staticTexts["calendar.alerts.native-status"]
    let denied = NSPredicate(format: "label CONTAINS %@", "denied")
    expectation(for: denied, evaluatedWith: status)
    waitForExpectations(timeout: 8)
    XCTAssertEqual(toggle.value as? String, "1")
    XCTAssertTrue(app.staticTexts["calendar.alerts.pending-count"].label.hasPrefix("0 "))
    toggle.tap()
    expectation(for: NSPredicate(format: "label CONTAINS %@", "off"), evaluatedWith: status)
    waitForExpectations(timeout: 8)
    XCTAssertEqual(toggle.value as? String, "0")
  }

  @MainActor
  func testLocalNotificationOptInSchedulesAndOffRemovesFixtureRequests() {
    let app = notificationFixture(permission: "allow")
    openAlerts(in: app)
    let toggle = app.switches["calendar.alerts.enable-local"]
    XCTAssertTrue(toggle.waitForExistence(timeout: 8))
    let count = app.staticTexts["calendar.alerts.pending-count"]
    XCTAssertTrue(count.waitForExistence(timeout: 8))
    XCTAssertTrue(count.label.hasPrefix("0 "))
    toggle.tap()
    expectation(for: NSPredicate(format: "label CONTAINS %@", "local requests scheduled"),
                evaluatedWith: app.staticTexts["calendar.alerts.native-status"])
    waitForExpectations(timeout: 12)
    let pending = Int(count.label.split(separator: " ").first ?? "0") ?? 0
    XCTAssertGreaterThan(pending, 0)
    XCTAssertLessThanOrEqual(pending, 48)
    toggle.tap()
    expectation(for: NSPredicate(format: "label BEGINSWITH %@", "0 "), evaluatedWith: count)
    waitForExpectations(timeout: 8)
    XCTAssertEqual(toggle.value as? String, "0")
  }

  @MainActor
  func testFixtureDeliveredSnoozeIsPersistedAndRequeuedByController() {
    let app = notificationFixture(permission: "allow", snoozeFixture: true)
    openAlerts(in: app)
    app.switches["calendar.alerts.enable-local"].tap()
    let status = app.staticTexts["calendar.alerts.native-status"]
    expectation(for: NSPredicate(format: "label CONTAINS %@", "local requests scheduled"), evaluatedWith: status)
    waitForExpectations(timeout: 12)
    let snooze = app.buttons["calendar.alerts.fixture-snooze"]
    XCTAssertTrue(snooze.waitForExistence(timeout: 8))
    snooze.tap()
    XCTAssertTrue(app.staticTexts["calendar.alerts.fixture-snooze-result"].waitForExistence(timeout: 12))
    app.switches["calendar.alerts.enable-local"].tap()
    expectation(for: NSPredicate(format: "label BEGINSWITH %@", "0 "),
                evaluatedWith: app.staticTexts["calendar.alerts.pending-count"])
    waitForExpectations(timeout: 8)
  }

  @MainActor
  private func notificationFixture(permission: String, snoozeFixture: Bool = false) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["GRAPSEE_CALENDAR_UI_FIXTURE"] = UUID().uuidString
    app.launchEnvironment["GRAPSEE_CALENDAR_EDITOR_PREVIEW"] = "1"
    app.launchEnvironment["GRAPSEE_CALENDAR_NOTICE_PERMISSION"] = permission
    if snoozeFixture { app.launchEnvironment["GRAPSEE_CALENDAR_NOTICE_TEST_SNOOZE"] = "1" }
    app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    app.launch()
    XCTAssertTrue(row("Prototype Walkthrough: Button States", in: app).waitForExistence(timeout: 8))
    return app
  }

  @MainActor
  func testCalendarAlertsScreenScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openAlerts(in: app)
    let warning = app.switches["calendar.alerts.conflict"]
    XCTAssertTrue(warning.waitForExistence(timeout: 8))
    for _ in 0..<5 where !warning.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(warning.isHittable)
    warning.tap()
    XCTAssertEqual(warning.value as? String, "1")
    XCTAssertTrue(app.staticTexts["Not integrated"].exists)
    captureTimeline("calendar-alerts-notifications-reference-ios")
  }

  @MainActor
  func testCalendarToolsPersistRulesAndNavigate() {
    continueAfterFailure = false
    let token = UUID()
    let app = launchEditorReference(token)
    app.buttons["calendar.mode.Month"].tap()
    let weeks = app.buttons["calendar.view-menu.week-numbers"]
    XCTAssertTrue(weeks.waitForExistence(timeout: 8))
    weeks.tap()
    app.buttons["calendar.view-menu.Month"].tap()
    XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH %@", "calendar.week-number.")).firstMatch.waitForExistence(timeout: 8))
    openJump(in: app)
    app.buttons["calendar.jump.shortcut.tomorrow"].tap()
    app.buttons["calendar.jump.go"].tap()
    XCTAssertTrue(app.buttons["calendar.day.2027-01-13"].waitForExistence(timeout: 8))
    app.buttons["calendar.today"].tap()

    newTimedDraft(in: app)
    app.buttons["calendar.editor.timezone"].tap()
    let utc = app.buttons["calendar.timezone.option.UTC"]
    XCTAssertTrue(utc.waitForExistence(timeout: 8))
    utc.tap()
    app.buttons["calendar.timezone.done"].tap()
    app.buttons["calendar.editor.repeat"].tap()
    let weekly = app.buttons["calendar.repeat.weekly"]
    XCTAssertTrue(weekly.waitForExistence(timeout: 8))
    weekly.tap()
    app.buttons["calendar.repeat.done"].tap()
    app.buttons["calendar.save"].tap()
    let original = row("Tools sample draft", in: app)
    XCTAssertTrue(original.waitForExistence(timeout: 8))
    original.tap()
    XCTAssertTrue(app.staticTexts["Locked to UTC"].waitForExistence(timeout: 8))
    closeDetail(in: app)
    app.terminate()

    let reopened = launchEditorReference(token)
    reopened.buttons["calendar.day.2027-01-19"].tap()
    XCTAssertTrue(row("Tools sample draft", in: reopened).waitForExistence(timeout: 8))
    XCTAssertTrue(reopened.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH %@", "calendar.week-number.")).firstMatch.exists)
  }

  @MainActor
  private func openJump(in app: XCUIApplication) {
    app.descendants(matching: .any).matching(identifier: "calendar.month").firstMatch.tap()
    let option = app.buttons["Jump to date"]
    XCTAssertTrue(option.waitForExistence(timeout: 8))
    option.tap()
  }
  @MainActor
  private func newTimedDraft(in app: XCUIApplication) {
    newEvent(in: app)
    let allDay = app.switches["calendar.editor.all-day"]
    XCTAssertTrue(allDay.waitForExistence(timeout: 8))
    allDay.tap()
    enterTitle("Tools sample draft", in: app)
    hideEditorKeyboard(in: app)
  }
  @MainActor
  private func openAlerts(in app: XCUIApplication) {
    openSettings(in: app)
    let alerts = app.buttons["calendar.settings.alerts"]
    for _ in 0..<3 where !alerts.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(alerts.isHittable)
    alerts.tap()
    XCTAssertTrue(app.buttons["calendar.alerts.done"].waitForExistence(timeout: 8))
  }

  @MainActor
  func testLocalDigestIsAvailableWithoutSchedulingNotifications() {
    let app = launchEditorReference(UUID())
    app.buttons["calendar.profile.open"].tap()
    let alerts = app.buttons["calendar.profile.alerts"]
    XCTAssertTrue(alerts.waitForExistence(timeout: 8))
    for _ in 0..<3 where !alerts.isHittable { app.scrollViews.firstMatch.swipeUp() }
    alerts.tap()
    let digest = app.buttons["calendar.alerts.digest"]
    XCTAssertTrue(digest.waitForExistence(timeout: 8))
    for _ in 0..<5 where !digest.isHittable { app.scrollViews.firstMatch.swipeUp() }
    digest.tap()
    XCTAssertTrue(app.staticTexts["calendar.digest.title"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["calendar.digest.summary"].exists)
    XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "Prototype Walkthrough")).firstMatch.exists)
    app.buttons["calendar.digest.close"].tap()
    XCTAssertTrue(digest.waitForExistence(timeout: 8))
  }

  @MainActor
  func testManualTravelBufferCreatesAnEditableLocalDraft() {
    let app = launchEditorReference(UUID())
    openUtility("location", in: app)
    let travel = app.buttons["calendar.utility.location.travel-buffer"]
    XCTAssertTrue(travel.waitForExistence(timeout: 8))
    for _ in 0..<3 where !travel.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(travel.isHittable)
    travel.tap()
    let title = app.textFields["calendar.title"]
    XCTAssertTrue(title.waitForExistence(timeout: 8))
    XCTAssertEqual(title.value as? String, "Travel buffer")
    let end = app.buttons["calendar.editor.end"]
    XCTAssertTrue(end.waitForExistence(timeout: 8))
    XCTAssertTrue(end.label.contains("09:15") || end.label.contains("9:15"))
    // This is the ordinary editor; no event is stored until Save is tapped.
    app.buttons["calendar.cancel"].tap()
    XCTAssertTrue(row("Prototype Walkthrough: Button States", in: app).waitForExistence(timeout: 8))
    XCTAssertFalse(row("Travel buffer", in: app).exists)
  }

  @MainActor
  func testCalendarLocationToolsScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openUtility("location", in: app)
    XCTAssertTrue(app.staticTexts["Location & Video Calls"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.switches["calendar.utility.location.suggestions"].exists)
    XCTAssertTrue(app.staticTexts["None connected"].exists)
    captureTimeline("calendar-location-video-reference-ios")
  }

  @MainActor
  func testCalendarKeyboardToolsScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openUtility("shortcuts", in: app)
    XCTAssertTrue(app.staticTexts["Keyboard & Power Shortcuts"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Go to Today")).firstMatch.exists)
    captureTimeline("calendar-keyboard-shortcuts-reference-ios")
  }

  @MainActor
  func testCalendarNaturalQuickAddScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openQuickText(in: app)
    let example = app.buttons["Studio review next Tuesday 10am to 11:30am at Workshop B #work"]
    XCTAssertTrue(example.waitForExistence(timeout: 8))
    example.tap()
    XCTAssertTrue(app.buttons["calendar.quick-text.create"].isEnabled)
    XCTAssertTrue(app.staticTexts["Studio review"].exists)
    captureTimeline("calendar-natural-quick-add-reference-ios")
  }

  @MainActor
  func testCalendarScheduleConflictScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openAlerts(in: app)
    let warning = app.switches["calendar.alerts.conflict"]
    XCTAssertTrue(warning.waitForExistence(timeout: 8))
    for _ in 0..<5 where !warning.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(warning.isHittable)
    warning.tap()
    app.buttons["calendar.alerts.done"].tap()
    app.buttons["calendar.panel.done"].tap()
    newTimedDraft(in: app)
    app.buttons["calendar.save"].tap()
    XCTAssertTrue(app.staticTexts["Schedule Conflict"].waitForExistence(timeout: 8))
    XCTAssertTrue(app.staticTexts["calendar.conflict.overlap"].exists || app.staticTexts["Overlap: 15m"].exists)
    XCTAssertTrue(app.buttons["calendar.conflict.reschedule"].exists)
    captureTimeline("calendar-schedule-conflict-reference-ios")
  }

  @MainActor
  func testCalendarExportDataManagementScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openUtility("data", in: app)
    XCTAssertTrue(app.staticTexts["Export & Data Management"].waitForExistence(timeout: 8))
    let notes = app.switches["calendar.utility.data.notes"]
    XCTAssertTrue(notes.exists)
    XCTAssertEqual(notes.value as? String, "0")
    XCTAssertTrue(app.buttons["calendar.utility.data.export"].exists)
    captureTimeline("calendar-export-data-reference-ios")
  }

  @MainActor
  func testCalendarLocalOfflineStatusScreenshot() {
    continueAfterFailure = false
    let app = launchEditorReference()
    openUtility("offline", in: app)
    XCTAssertTrue(app.staticTexts["Local-First & Offline Status"].waitForExistence(timeout: 8))
    let verify = app.buttons["calendar.utility.offline.verify"]
    for _ in 0..<3 where !verify.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(verify.isHittable)
    verify.tap()
    XCTAssertTrue(app.staticTexts["calendar.utility.status"].waitForExistence(timeout: 8))
    captureTimeline("calendar-local-offline-reference-ios")
  }

  @MainActor
  func testCalendarUtilityCreatesEventAndKeepsManualBackup() {
    continueAfterFailure = false
    let token = UUID()
    let app = launchEditorReference(token)
    openQuickText(in: app)
    let example = app.buttons["All-day Workshop Jan 24 #focus"]
    XCTAssertTrue(example.waitForExistence(timeout: 8))
    example.tap()
    app.buttons["calendar.quick-text.create"].tap()
    XCTAssertTrue(row("Workshop", in: app).waitForExistence(timeout: 8))
    openUtility("data", in: app)
    let backup = app.buttons["calendar.utility.data.backup"]
    for _ in 0..<3 where !backup.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(backup.isHittable)
    backup.tap()
    app.buttons["Create Event Backup"].tap()
    let result = app.staticTexts["calendar.utility.status"]
    XCTAssertTrue(result.waitForExistence(timeout: 8))
    XCTAssertEqual(result.label, "On-device event backup saved.")
    app.terminate()

    let again = launchEditorReference(token)
    openUtility("data", in: again)
    let restore = again.buttons["calendar.utility.data.restore"]
    for _ in 0..<3 where !restore.isHittable { again.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(restore.isHittable)
    XCTAssertTrue(restore.isEnabled)
  }


  @MainActor
  func testAutomaticBackupOptInPersistsAndRestoreCanBeCancelled() {
    continueAfterFailure = false
    let token = UUID()
    let app = launchEditorReference(token)
    openUtility("data", in: app)
    let enabled = app.switches["calendar.utility.data.auto-backup"]
    for _ in 0..<4 where !enabled.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(enabled.isHittable)
    XCTAssertEqual(enabled.value as? String, "0")
    enabled.tap()
    XCTAssertEqual(enabled.value as? String, "1")
    let restore = app.buttons["calendar.utility.data.restore-automatic"]
    for _ in 0..<3 where !restore.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(restore.isHittable)
    XCTAssertTrue(restore.isEnabled)
    app.terminate()

    let reopened = launchEditorReference(token)
    openUtility("data", in: reopened)
    let persisted = reopened.switches["calendar.utility.data.auto-backup"]
    for _ in 0..<4 where !persisted.isHittable { reopened.scrollViews.firstMatch.swipeUp() }
    XCTAssertEqual(persisted.value as? String, "1")
    persisted.tap()
    XCTAssertEqual(persisted.value as? String, "0")
    let existing = reopened.buttons["calendar.utility.data.restore-automatic"]
    for _ in 0..<3 where !existing.isHittable { reopened.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(existing.isHittable)
    XCTAssertTrue(existing.isEnabled)
    existing.tap()
    let point = reopened.buttons.containing(NSPredicate(format: "identifier BEGINSWITH %@", "calendar.utility.data.snapshot.")).firstMatch
    XCTAssertTrue(point.waitForExistence(timeout: 8))
    point.tap()
    XCTAssertTrue(reopened.buttons["Replace Saved Events"].waitForExistence(timeout: 8))
    reopened.buttons["Cancel"].tap()
    XCTAssertTrue(existing.waitForExistence(timeout: 8))
    XCTAssertTrue(existing.isEnabled)
    XCTAssertFalse(reopened.staticTexts["calendar.utility.status"].exists)
  }

  @MainActor
  private func openUtility(_ id: String, in app: XCUIApplication) {
    openSettings(in: app)
    let utility = app.buttons["calendar.settings.utility." + id]
    for _ in 0..<4 where !utility.isHittable { app.scrollViews.firstMatch.swipeUp() }
    XCTAssertTrue(utility.isHittable)
    utility.tap()
    XCTAssertTrue(app.buttons["calendar.utility.done"].waitForExistence(timeout: 8))
  }

  @MainActor
  private func openQuickText(in app: XCUIApplication) {
    app.descendants(matching: .any).matching(identifier: "calendar.month").firstMatch.tap()
    let item = app.buttons["Natural Language Quick Add"]
    XCTAssertTrue(item.waitForExistence(timeout: 8))
    item.tap()
    XCTAssertTrue(app.buttons["calendar.quick-text.cancel"].waitForExistence(timeout: 8))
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
    let button = app.buttons["calendar.detail.delete"]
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
