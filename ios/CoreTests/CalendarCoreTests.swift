import Foundation
import XCTest

@testable import CalendarCore

final class CalendarCoreTests: XCTestCase {
  func event(_ title: String = "Planning", day: String = "2028-02-29", s: Int? = nil, e: Int? = nil)
    -> PlanEvent
  {
    PlanEvent(id: UUID(), title: title, day: day, start: s, end: e, notes: "")
  }
  func tempFile() -> EventFile {
    let d = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    addTeardownBlock { try? FileManager.default.removeItem(at: d) }
    return EventFile(url: d.appendingPathComponent("events.json"))
  }
  func testAppearancePreferencesDecodeLegacyWorkspaceAndPersistChoices() throws {
    let bytes = Data(#"{"version":1,"calendars":[],"focusSets":[],"templates":[],"preferences":{"duration":60,"calendarKey":"general","theme":"system","mondayFirst":false,"twelveHour":false}}"#.utf8)
    var workspace = try JSONDecoder().decode(CalendarWorkspace.self, from: bytes).checked()
    XCTAssertEqual(workspace.preferences.visibleEventText, .system)
    XCTAssertEqual(workspace.preferences.visibleMonthDensity, .standard)
    XCTAssertEqual(workspace.preferences.visibleAccentTheme, .cobalt)
    workspace.preferences.eventText = .larger
    workspace.preferences.monthDensity = .spacious
    workspace.preferences.accentTheme = .forest
    let roundTrip = try JSONDecoder().decode(CalendarWorkspace.self, from: JSONEncoder().encode(workspace)).checked()
    XCTAssertEqual(roundTrip, workspace)
    XCTAssertGreaterThan(roundTrip.preferences.visibleEventText.multiplier, 1)
    XCTAssertGreaterThan(roundTrip.preferences.visibleMonthDensity.rowScale, 1)
  }

  func testCivilDates() {
    XCTAssertNotNil(Days.date("2028-02-29"))
    for k in ["2027-02-29", "2028-04-31", "2028-2-1", "2028-00-00", "1899-01-01", "2101-02-03"] {
      XCTAssertNil(Days.date(k))
    }
  }
  func testMonthMondayAlignment() {
    let cells = Days.monthCells(Days.date("2028-02-10")!)
    XCTAssertNil(cells[0])
    XCTAssertEqual(cells.compactMap { $0 }.count, 29)
    XCTAssertEqual(Days.key(cells[1]!), "2028-02-01")
  }
  func testHomeMonthStartsSundayAndIncludesAdjacentDays() throws {
    let january = try XCTUnwrap(Days.date("2027-01-12"))
    let grid = Days.homeMonthDates(january)
    XCTAssertEqual(grid.count, 42)
    XCTAssertEqual(grid.first.map(Days.key), "2026-12-27")
    XCTAssertEqual(grid[16], january)
    XCTAssertEqual(grid.last.map(Days.key), "2027-02-06")
    let boundary = try XCTUnwrap(Days.date("2100-12-31"))
    XCTAssertEqual(Days.consecutive(from: boundary, count: 3), [boundary])
  }
  func testCategoriesDecodeExistingV1AndRoundTrip() throws {
    let f = tempFile()
    let id = UUID()
    let old = """
      {"version":1,"events":[{"id":"\(id.uuidString)","title":"Old plan","day":"2027-01-12","notes":""}]}
      """
    try FileManager.default.createDirectory(at: f.url.deletingLastPathComponent(), withIntermediateDirectories: true)
    try Data(old.utf8).write(to: f.url)
    var planned = try XCTUnwrap(f.read().first)
    XCTAssertNil(planned.category)
    XCTAssertEqual(planned.displayCategory, .general)
    XCTAssertEqual(planned.durationMinutes, 0)
    planned.category = .focus
    planned.start = 900
    planned.end = 990
    try f.write([planned])
    XCTAssertEqual(try f.read(), [planned])
    XCTAssertEqual(try f.read().first?.durationMinutes, 90)
  }
  func testStepClamps() {
    XCTAssertEqual(Days.key(Days.stepMonth(Days.date("2028-01-31")!, 1)), "2028-02-29")
    XCTAssertEqual(Days.key(Days.stepMonth(Days.date("1900-01-01")!, -1)), "1900-01-01")
  }
  func testTimes() {
    XCTAssertNoThrow(try event(s: 0, e: 1).checked())
    XCTAssertNoThrow(try event(s: 1438, e: 1439).checked())
    for x in [
      event(s: 1), event(e: 1), event(s: 1, e: 1), event(s: 2, e: 1), event(s: 1, e: 1440),
      event(s: -1, e: 1),
    ] { XCTAssertThrowsError(try x.checked()) }
  }
  func testTitle() {
    XCTAssertThrowsError(try event(" ").checked())
    XCTAssertThrowsError(try event(String(repeating: "a", count: 161)).checked())
  }
  func testCRUDAndRelaunch() throws {
    let f = tempFile()
    XCTAssertEqual(try f.read(), [])
    let a = event()
    let b = event("Later", s: 500, e: 560)
    try f.write([b, a])
    XCTAssertEqual(try EventFile(url: f.url).read(), [a, b])
    var edited = a
    edited.title = "Revised"
    try f.write([b, edited])
    XCTAssertEqual(try f.read().first?.id, a.id)
    try f.write([b])
    XCTAssertEqual(try f.read(), [b])
    try f.write([])
    XCTAssertEqual(try f.read(), [])
  }
  func testRejectedSavePreservesPreviousData() throws {
    let f = tempFile()
    let good = event()
    try f.write([good])
    XCTAssertThrowsError(try f.write([good, good]))
    XCTAssertEqual(try f.read(), [good])
    XCTAssertThrowsError(try f.write([event(s: 8, e: 1)]))
    XCTAssertEqual(try f.read(), [good])
  }
  func testUnknownVersionAndCorruptBytes() throws {
    let f = tempFile()
    try f.write([])
    for bad in ["not json", "{\"version\":2,\"events\":[]}"] {
      let b = Data(bad.utf8)
      try b.write(to: f.url)
      XCTAssertThrowsError(try f.read())
      XCTAssertEqual(try Data(contentsOf: f.url), b)
    }
  }
  func testAddedFieldsRoundTripAndStayOutOfExportByDefault() throws {
    var e = event("Workshop", s: 540, e: 600)
    e.calendarID = UUID()
    e.location = "Study Room, A"
    e.url = "https://example.com/workshop"
    e.notes = "Private note"
    let f = tempFile()
    try f.write([e])
    XCTAssertEqual(try f.read(), [e])
    let plain = String(decoding: try CalendarExport.bytes([e, event("Review")]), as: UTF8.self)
    XCTAssertEqual(plain.components(separatedBy: "BEGIN:VEVENT").count - 1, 2)
    XCTAssertFalse(plain.contains("Private note"))
    XCTAssertFalse(plain.contains("LOCATION:"))
    XCTAssertFalse(plain.contains("URL:"))
    let consented = String(decoding: try CalendarExport.bytes(e, includeDetails: true), as: UTF8.self)
    XCTAssertTrue(consented.contains("LOCATION:Study Room\\, A"))
    XCTAssertTrue(consented.contains("URL:https://example.com/workshop"))
    XCTAssertFalse(consented.contains("Private note"))
    e.url = "file:///local-file"
    XCTAssertThrowsError(try e.checked())
  }

  func testWorkspacePersistsVisibilitySetsAndTemplates() throws {
    let f = CalendarWorkspaceFile(url: tempFile().url)
    XCTAssertEqual(try f.read(), CalendarWorkspace())
    let local = CustomCalendar(name: "Sample Projects", accent: .focus)
    var next = CalendarWorkspace()
    next.calendars = [local]
    next.visible = [local.id.uuidString, "focus"]
    next.focusSets = [CalendarFocusSet(name: "Quiet Work", keys: ["focus"])]
    next.templates = [CalendarTemplate(event: event("Template"))]
    next.preferences.mondayFirst = true
    next.preferences.duration = 45
    next.preferences.calendarKey = local.id.uuidString
    try f.write(next)
    XCTAssertEqual(try f.read(), next)
    var invalid = next
    invalid.calendars.append(local)
    XCTAssertThrowsError(try f.write(invalid))
    XCTAssertEqual(try f.read(), next)
  }

  func testMondayPreferenceChangesMonthAlignment() throws {
    let january = try XCTUnwrap(Days.date("2027-01-12"))
    XCTAssertEqual(Days.homeMonthDates(january, mondayFirst: true).first.map(Days.key), "2026-12-28")
    XCTAssertEqual(Days.weekdaySymbols(mondayFirst: true).last, Days.weekdaySymbols(mondayFirst: false).first)
  }

  func testRecurrenceCountUntilAndMonthlyOrdinal() throws {
    var e = event("Weekly", day: "2027-01-11", s: 600, e: 660)
    e.repeatRule = EventRepeatRule(frequency: .weekly, weekdays: [2,4], count: 3)
    let january = try XCTUnwrap(Days.date("2027-01-01"))
    let last = try XCTUnwrap(Days.date("2027-04-01"))
    let results = CalendarOccurrence.visible([e], start: january, end: last)
    XCTAssertEqual(results.map(\.day), ["2027-01-11","2027-01-13","2027-01-18"])
    XCTAssertEqual(Set(results.map(\.renderID)).count, 3)
    XCTAssertTrue(results.allSatisfy { $0.id == e.id })
    XCTAssertThrowsError(try tempFile().write(results))

    e.day = "2027-01-12"
    e.repeatRule = EventRepeatRule(frequency: .monthly, until: "2027-03-09")
    XCTAssertEqual(CalendarOccurrence.visible([e], start: january, end: last).map(\.day),
                   ["2027-01-12", "2027-02-09", "2027-03-09"])
    e.repeatRule = EventRepeatRule(frequency: .monthly, until: "2027-01-01")
    XCTAssertThrowsError(try e.checked())
  }

  func testNamedZonesPreserveInstantsAndFloatingEventsDoNotShift() throws {
    var lock = event("Named", day: "2027-01-12", s: 600, e: 660)
    lock.timeZoneID = "America/New_York"
    let unlocked = event("Floating", day: "2027-01-12", s: 600, e: 660)
    let date = try XCTUnwrap(Days.date(lock.day))
    let utc = try XCTUnwrap(CalendarWallTime.validZone("UTC"))
    let shown = CalendarOccurrence.visible([lock, unlocked], start: date, end: date, viewingZone: utc)
    XCTAssertEqual(shown.map(\.start), [600, 900])
    XCTAssertEqual(shown.first, unlocked)
    XCTAssertEqual(shown.last?.id, lock.id)
    let file = tempFile()
    try file.write([lock, unlocked])
    XCTAssertEqual(try file.read().first { $0.id == lock.id }?.timeZoneID, "America/New_York")
    let sent = String(decoding: try CalendarExport.bytes(lock), as: UTF8.self)
    XCTAssertTrue(sent.contains("DTSTART:20270112T150000Z"))
    lock.repeatRule = EventRepeatRule(frequency: .weekly, count: 4)
    let series = String(decoding: try CalendarExport.bytes(lock), as: UTF8.self)
    XCTAssertTrue(series.contains("BEGIN:VTIMEZONE"))
    XCTAssertTrue(series.contains("DTSTART;TZID=America/New_York:20270112T100000"))
    XCTAssertTrue(series.contains("RRULE:FREQ=WEEKLY;BYDAY=TU;WKST=MO;COUNT=4"))
  }

  func testDSTGapDoesNotConsumeCountAndAmbiguousTimeTakesFirst() throws {
    let zone = try XCTUnwrap(CalendarWallTime.validZone("America/New_York"))
    let gap = try XCTUnwrap(Days.date("2027-03-14"))
    XCTAssertNil(CalendarWallTime.instant(gap, minute: 150, in: zone))
    let fold = try XCTUnwrap(Days.date("2027-11-07"))
    let actual = try XCTUnwrap(CalendarWallTime.instant(fold, minute: 90, in: zone))
    XCTAssertEqual(Days.calendar.component(.hour, from: actual), 5)
    var lockedEvent = event("DST sample", day: "2027-03-13", s: 150, e: 165)
    lockedEvent.timeZoneID = "America/New_York"
    lockedEvent.repeatRule = EventRepeatRule(frequency: .daily, count: 3)
    let from = try XCTUnwrap(Days.date("2027-03-13"))
    let thru = try XCTUnwrap(Days.date("2027-03-19"))
    XCTAssertEqual(CalendarOccurrence.visible([lockedEvent], start: from, end: thru, viewingZone: zone).map(\.day),
                   ["2027-03-13", "2027-03-15", "2027-03-16"])
    lockedEvent.day = "2027-03-14"
    XCTAssertThrowsError(try lockedEvent.checked())
  }

  func testLateLockedEventProjectsAcrossMidnight() throws {
    var lockedEvent = event("Late", day: "2027-01-12", s: 1110, e: 1170)
    lockedEvent.timeZoneID = "America/New_York"
    let utc = try XCTUnwrap(CalendarWallTime.validZone("UTC"))
    let first = try XCTUnwrap(Days.date("2027-01-12"))
    let second = try XCTUnwrap(Days.date("2027-01-13"))
    let parts = CalendarOccurrence.visible([lockedEvent], start: first, end: second, viewingZone: utc)
    XCTAssertEqual(parts.map(\.day), ["2027-01-12","2027-01-13"])
    XCTAssertEqual(parts.map(\.start), [1410, 0])
    XCTAssertEqual(parts.map(\.end), [1440, 30])
    XCTAssertTrue(parts.allSatisfy { $0.id == lockedEvent.id })
  }

  func testToolPreferencesRemainOptionalForOlderWorkspaceRecords() throws {
    let saved = Data("""
      {"duration":60,"calendarKey":"general","theme":"system","mondayFirst":false,"twelveHour":false}
      """.utf8)
    let old = try JSONDecoder().decode(CalendarPreferences.self, from: saved)
    XCTAssertNil(old.showWeekNumbers)
    XCTAssertNil(old.conflictWarnings)
  }

  func testQuickAddResolvesExactWeekdayRangeWithoutNetwork() throws {
    let today = try XCTUnwrap(Days.date("2027-01-12"))
    let result = try LocalQuickAdd.parse("Studio review next Tuesday 10am to 11:30am at Workshop B #work",
      today: today, on: today, defaultDuration: 60, defaultCategory: .general)
    XCTAssertEqual(result.title, "Studio review")
    XCTAssertEqual(result.day, "2027-01-19")
    XCTAssertEqual(result.start, 600)
    XCTAssertEqual(result.end, 690)
    XCTAssertEqual(result.location, "Workshop B")
    XCTAssertEqual(result.displayCategory, .work)
    XCTAssertNil(result.url)
    XCTAssertNil(result.timeZoneID)
  }

  func testQuickAddHandlesWeeklyAndRejectsAmbiguousOrInvalidValues() throws {
    let today = try XCTUnwrap(Days.date("2027-01-12"))
    let source = "Exercise every Mon, Wed, Fri 6pm #personal"
    let result = try LocalQuickAdd.parse(source, today: today, on: today, defaultDuration: 45, defaultCategory: .general)
    XCTAssertEqual(result.title, "Exercise")
    XCTAssertEqual(result.day, "2027-01-13")
    XCTAssertEqual(result.end, 1125)
    XCTAssertEqual(result.repeatRule?.weekdays, [2,4,6])
    let allDay = try LocalQuickAdd.parse("All-day Workshop Jan 24 #focus", today: today, on: today,
                                       defaultDuration: 60, defaultCategory: .general)
    XCTAssertNil(allDay.start)
    XCTAssertEqual(allDay.day, "2027-01-24")
    XCTAssertEqual(allDay.title, "Workshop")
    for invalid in ["Meeting Feb 30 at 10am", "Review 11pm to 8am", "All-day workshop tomorrow at 10am",
                    "Review tomorrow today", "Call tomorrow at 7"] {
      XCTAssertThrowsError(try LocalQuickAdd.parse(invalid, today: today, on: today, defaultDuration: 60,
                                                  defaultCategory: .general), invalid)
    }
  }

  func testFarFutureAndSparseSeriesStayDiscoverableWithoutExpandingAllFutureDates() throws {
    let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
    let start = try XCTUnwrap(Days.date("2027-01-12"))
    let end = try XCTUnwrap(Days.date("2028-01-12"))
    var far = event("Far future", day: "2040-01-12", s: 600, e: 660)
    far.repeatRule = EventRepeatRule(frequency: .yearly, interval: 5)
    var sparse = event("Sparse", day: "2026-01-12", s: 600, e: 660)
    sparse.repeatRule = EventRepeatRule(frequency: .yearly, interval: 5, count: 2)
    XCTAssertTrue(CalendarOccurrence.visible([far, sparse], start: start, end: end, viewingZone: utc).isEmpty)
    let visible = CalendarOccurrence.visible([far, sparse], start: start, end: end, viewingZone: utc, keepFutureOneOffs: true, keepFutureSeries: true)
    XCTAssertEqual(visible.map(\.day), ["2031-01-12", "2040-01-12"])
    XCTAssertEqual(Set(visible.map(\.id)), Set([far.id, sparse.id]))
    sparse.repeatRule?.count = 1
    XCTAssertTrue(CalendarOccurrence.visible([sparse], start: start, end: end, viewingZone: utc, keepFutureSeries: true).isEmpty)
  }

  func testSparseLeapYearSeriesAndSupportedDateBounds() throws {
    let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
    let start = try XCTUnwrap(Days.date("2099-03-01"))
    let end = try XCTUnwrap(Days.date("2100-12-31"))
    var leap = event("Leap anniversary", day: "2096-02-29", s: 600, e: 660)
    leap.repeatRule = EventRepeatRule(frequency: .yearly)
    let beyond = try XCTUnwrap(Days.calendar.date(byAdding: .year, value: 8, to: end))
    XCTAssertTrue(CalendarOccurrence.visible([leap], start: start, end: beyond, viewingZone: utc, keepFutureSeries: true).isEmpty)
    var daily = event("Daily", day: "2100-12-31", s: 600, e: 660)
    daily.repeatRule = EventRepeatRule(frequency: .daily)
    XCTAssertEqual(CalendarOccurrence.visible([daily], start: start, end: beyond, viewingZone: utc, keepFutureSeries: true).map(\.day), ["2100-12-31"])
  }

  func testSeriesConflictFindsLaterOccurrenceAndRespectsCountAndIdentity() throws {
    let today = try XCTUnwrap(Days.date("2027-01-12"))
    let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
    var draft = event("Series", day: "2027-01-12", s: 540, e: 600)
    draft.repeatRule = EventRepeatRule(frequency: .daily, count: 3)
    let later = event("Later", day: "2027-01-14", s: 570, e: 630)
    let beyond = event("Beyond count", day: "2027-01-15", s: 540, e: 600)
    XCTAssertEqual(CalendarAvailability.firstConflictDay(draft, among: [later, draft], today: today, viewingZone: utc), "2027-01-14")
    XCTAssertNil(CalendarAvailability.firstConflictDay(draft, among: [beyond, draft], today: today, viewingZone: utc))
    XCTAssertNil(CalendarAvailability.firstConflictDay(draft, among: [draft], today: today, viewingZone: utc))
  }

  func testQuickAddDefaultZoneAppliesOnlyToTimedAndRejectsDSTGap() throws {
    let today = try XCTUnwrap(Days.date("2027-03-14"))
    let timed = try LocalQuickAdd.parse("Meeting at 10am", today: today, on: today,
      defaultDuration: 60, defaultCategory: .general, defaultTimeZoneID: "America/New_York")
    XCTAssertEqual(timed.timeZoneID, "America/New_York")
    let allDay = try LocalQuickAdd.parse("All-day Workshop", today: today, on: today,
      defaultDuration: 60, defaultCategory: .general, defaultTimeZoneID: "America/New_York")
    XCTAssertNil(allDay.timeZoneID)
    XCTAssertThrowsError(try LocalQuickAdd.parse("Meeting at 2:30am", today: today, on: today,
      defaultDuration: 60, defaultCategory: .general, defaultTimeZoneID: "America/New_York"))
  }

  func testAvailabilityUsesActualOverlapAndSkipsSameID() throws {
    let target = event("Draft", day: "2027-01-12", s: 540, e: 600)
    let first = event("Prior", day: "2027-01-12", s: 510, e: 555)
    let second = event("Starts at end", day: "2027-01-12", s: 600, e: 690)
    let allDay = event("All day", day: "2027-01-12")
    let saved = [first, second, allDay, target]
    let found = CalendarAvailability.conflicts(target, among: saved)
    XCTAssertEqual(found.map(\.event.id), [first.id])
    XCTAssertEqual(found.map(\.overlap), [15])
    XCTAssertEqual(CalendarAvailability.nextStart(for: target, among: saved, atOrAfter: 540), 690)
    XCTAssertNil(CalendarAvailability.nextStart(for: target, among: saved, atOrAfter: 1400))
  }

  func testMixedFloatingAndLockedConflictsCompareActualInstants() throws {
    let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
    var draft = event("New York draft", day: "2027-01-12", s: 600, e: 660)
    draft.timeZoneID = "America/New_York" // 15:00–16:00 UTC.
    let morning = event("UTC morning", day: "2027-01-12", s: 600, e: 660)
    let afternoon = event("UTC meeting", day: "2027-01-12", s: 900, e: 930)
    let found = CalendarAvailability.conflicts(draft, among: [morning, afternoon], viewingZone: utc)
    XCTAssertEqual(found.map { $0.event.id }, [afternoon.id])
    XCTAssertEqual(found.map(\.overlap), [30])
    XCTAssertEqual(found.first?.event.start, 600)
    XCTAssertEqual(CalendarAvailability.nextStart(for: draft, among: [morning, afternoon],
                                                  atOrAfter: 600, viewingZone: utc), 630)
  }

  func testFreeSlotSkipsSpringGapAndFoldConflictsMeasureElapsedTime() throws {
    let newYork = try XCTUnwrap(TimeZone(identifier: "America/New_York"))
    let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
    var draft = event("Spring gap", day: "2027-03-14", s: 150, e: 180)
    draft.timeZoneID = "America/New_York"
    XCTAssertEqual(CalendarAvailability.nextStart(for: draft, among: [], atOrAfter: 150, viewingZone: utc), 180)
    var fold = event("Autumn fold", day: "2027-11-07", s: 90, e: 150)
    fold.timeZoneID = "America/New_York" // 05:30–07:30 UTC (120 elapsed minutes).
    let prior = event("Overlap during repeated hour", day: "2027-11-07", s: 375, e: 405)
    let found = CalendarAvailability.conflicts(fold, among: [prior], viewingZone: utc)
    XCTAssertEqual(found.map(\.overlap), [30])
    XCTAssertTrue(found.first?.ambiguousClockProjection == true)
    XCTAssertNotNil(CalendarWallTime.instant(try XCTUnwrap(Days.date(fold.day)), minute: 90, in: newYork))
  }

  func testReadOnlyProjectionRollsUtcAcrossDhakaAndLosAngelesDays() throws {
    let dhaka = try XCTUnwrap(TimeZone(identifier: "Asia/Dhaka"))
    let losAngeles = try XCTUnwrap(TimeZone(identifier: "America/Los_Angeles"))
    var late = event("Late UTC", day: "2027-01-12", s: 1080, e: 1140)
    late.timeZoneID = "UTC"
    var early = event("Early UTC", day: "2027-01-12", s: 60, e: 120)
    early.timeZoneID = "UTC"
    let sourceDay = try XCTUnwrap(Days.date("2027-01-12"))
    let next = try XCTUnwrap(Days.date("2027-01-13"))
    let prior = try XCTUnwrap(Days.date("2027-01-11"))
    XCTAssertTrue(CalendarOccurrence.visible([late], start: sourceDay, end: sourceDay, viewingZone: dhaka).isEmpty)
    let dhakaDay = CalendarOccurrence.visible([late], start: next, end: next, viewingZone: dhaka)
    XCTAssertEqual(dhakaDay.map(\.day), ["2027-01-13"])
    XCTAssertEqual(dhakaDay.map(\.start), [0])
    XCTAssertEqual(dhakaDay.first?.projection?.sourceDay, late.day)
    XCTAssertThrowsError(try XCTUnwrap(dhakaDay.first).checked())
    let laDay = CalendarOccurrence.visible([early], start: prior, end: prior, viewingZone: losAngeles)
    XCTAssertEqual(laDay.map(\.start), [1020])
    XCTAssertEqual(laDay.map(\.day), ["2027-01-11"])
    XCTAssertEqual(laDay.first?.projection?.sourceDay, early.day)
    XCTAssertEqual(late.start, 1080)
    XCTAssertEqual(late.day, "2027-01-12")
    XCTAssertNil(late.projection)
  }

  func testProjectionSplitsBackwardsFallClockAndPreservesRecurrenceCount() throws {
    let newYork = try XCTUnwrap(TimeZone(identifier: "America/New_York"))
    var locked = event("Repeated clock", day: "2027-11-07", s: 345, e: 375)
    locked.timeZoneID = "UTC" // 01:45 EDT to 01:15 EST on this date.
    locked.repeatRule = EventRepeatRule(frequency: .daily, count: 2)
    let first = try XCTUnwrap(Days.date("2027-11-07"))
    let last = try XCTUnwrap(Days.date("2027-11-10"))
    let results = CalendarOccurrence.visible([locked], start: first, end: last, viewingZone: newYork)
    let fold = results.filter { $0.day == "2027-11-07" }.sorted {
      ($0.projection?.index ?? 0) < ($1.projection?.index ?? 0)
    }
    XCTAssertEqual(fold.map(\.start), [105, 60])
    XCTAssertEqual(fold.map(\.end), [120, 75])
    XCTAssertEqual(fold.map(\.durationMinutes), [15, 15])
    XCTAssertEqual(fold.first?.projection?.actualEnd, fold.last?.projection?.actualStart)
    XCTAssertEqual(fold.compactMap { $0.projection?.utcOffsetSeconds }, [-14400, -18000])
    XCTAssertEqual(Set(fold.map(\.occurrenceIdentity)).count, 1)
    XCTAssertEqual(Set(results.map(\.occurrenceIdentity)).count, 2)
    XCTAssertEqual(Set(results.map(\.renderID)).count, 3)
    XCTAssertTrue(results.allSatisfy { $0.id == locked.id })
    XCTAssertFalse(results.contains { $0.day == "2027-11-09" })
  }

  func testFloatingAndAllDayDoNotChangeWithViewerZone() throws {
    let dhaka = try XCTUnwrap(TimeZone(identifier: "Asia/Dhaka"))
    let la = try XCTUnwrap(TimeZone(identifier: "America/Los_Angeles"))
    let date = try XCTUnwrap(Days.date("2027-01-12"))
    let floating = event("Floating", day: "2027-01-12", s: 30, e: 60)
    let allDay = event("All day", day: "2027-01-12")
    let expected = [allDay, floating]
    XCTAssertEqual(CalendarOccurrence.visible(expected, start: date, end: date, viewingZone: dhaka), expected)
    XCTAssertEqual(CalendarOccurrence.visible(expected, start: date, end: date, viewingZone: la), expected)
    XCTAssertEqual(CalendarOccurrence.anchor(floating, viewingZone: dhaka), [floating])
  }

  func testDefaultNamedZoneAppliesOnlyToBlankTimedDraftsAndMigrates() throws {
    var prefs = CalendarPreferences()
    XCTAssertNil(prefs.zoneForNewDraft(seed: nil, fromTimelineSlot: false, isTemplate: false))
    prefs.defaultTimeZoneID = "Asia/Dhaka"
    XCTAssertEqual(prefs.zoneForNewDraft(seed: nil, fromTimelineSlot: false, isTemplate: false), "Asia/Dhaka")
    XCTAssertNil(prefs.zoneForNewDraft(seed: nil, fromTimelineSlot: true, isTemplate: false))
    XCTAssertNil(prefs.zoneForNewDraft(seed: nil, fromTimelineSlot: false, isTemplate: true))
    let floating = event("Floating", day: "2027-01-12", s: 600, e: 660)
    XCTAssertNil(prefs.zoneForNewDraft(seed: floating, fromTimelineSlot: false, isTemplate: false))
    var locked = floating; locked.timeZoneID = "UTC"
    XCTAssertEqual(prefs.zoneForNewDraft(seed: locked, fromTimelineSlot: false, isTemplate: false), "UTC")
    let restored = try JSONDecoder().decode(CalendarPreferences.self, from: JSONEncoder().encode(prefs))
    XCTAssertEqual(restored.availableDefaultTimeZoneID, "Asia/Dhaka")
    prefs.defaultTimeZoneID = "Unavailable/Zone"
    XCTAssertNil(prefs.availableDefaultTimeZoneID)
  }

  func testEventArchiveUsesStrictVersionAndValidatesBeforeRead() throws {
    var e = event("Local stored data")
    e.notes = "Private"
    let archive = try EventFile.encode([e])
    XCTAssertEqual(try EventFile.decode(archive), [e])
    XCTAssertThrowsError(try EventFile.decode(Data("{\"version\":2,\"events\":[]}".utf8)))
    XCTAssertThrowsError(try EventFile.encode([e,e]))
  }


  func testAutomaticBackupPreferenceIsAdditiveAndDefaultOff() throws {
    let bytes = Data(#"{"version":1,"calendars":[],"focusSets":[],"templates":[],"preferences":{"duration":60,"calendarKey":"general","theme":"system","mondayFirst":false,"twelveHour":false}}"#.utf8)
    var workspace = try JSONDecoder().decode(CalendarWorkspace.self, from: bytes).checked()
    XCTAssertNil(workspace.preferences.automaticEventBackups)
    workspace.preferences.automaticEventBackups = true
    let encoded = try JSONEncoder().encode(workspace.checked())
    XCTAssertEqual(try JSONDecoder().decode(CalendarWorkspace.self, from: encoded).preferences.automaticEventBackups, true)
    workspace.preferences.automaticEventBackups = false
    XCTAssertEqual(try JSONDecoder().decode(CalendarWorkspace.self, from: JSONEncoder().encode(workspace)).preferences.automaticEventBackups, false)
  }

  func testAutomaticBackupFirstPointImmutableAndEventDetailsRoundTrip() throws {
    let manual = tempFile()
    let folder = manual.url.deletingLastPathComponent()
    let store = CalendarDailyBackups(folder: folder.appendingPathComponent("daily"))
    var original = event("Original")
    original.notes = "Synthetic private note"
    original.location = "Sample location"
    original.url = "https://example.com/meeting"
    try manual.write([original])
    let day = try XCTUnwrap(Days.date("2027-01-01"))
    XCTAssertEqual(try store.record([original], at: day).map(\.day), ["2027-01-01"])
    var changed = original; changed.title = "Changed later"
    XCTAssertEqual(try store.record([changed], at: day.addingTimeInterval(3599)).count, 1)
    XCTAssertEqual(try store.read("2027-01-01"), [original])
    XCTAssertEqual(try manual.read(), [original])
    #if os(iOS)
      let resource = try store.folder.resourceValues(forKeys: [.isExcludedFromBackupKey])
      XCTAssertEqual(resource.isExcludedFromBackup, true)
    #endif
  }

  func testAutomaticBackupRetentionPreservesManualAndRejectsClockRollback() throws {
    let manual = tempFile()
    let store = CalendarDailyBackups(folder: manual.url.deletingLastPathComponent().appendingPathComponent("daily"))
    let initial = event("Manual")
    try manual.write([initial])
    let first = try XCTUnwrap(Days.date("2027-01-01"))
    for offset in 0..<14 {
      let date = try XCTUnwrap(Days.calendar.date(byAdding: .day, value: offset, to: first))
      _ = try store.record([event("Day \(offset)")], at: date)
    }
    XCTAssertEqual(try store.points().count, CalendarDailyBackups.retention)
    XCTAssertEqual(try store.points().first?.day, "2027-01-14")
    XCTAssertEqual(try store.points().last?.day, "2027-01-03")
    XCTAssertThrowsError(try store.read("2027-01-01"))
    XCTAssertThrowsError(try store.record([], at: first))
    XCTAssertEqual(try manual.read(), [initial])
    XCTAssertEqual(try store.read("2027-01-14").first?.title, "Day 13")
  }

  func testAutomaticBackupMissingCorruptAndInvalidWriteDoNotReplaceCommittedPoint() throws {
    let manual = tempFile()
    let store = CalendarDailyBackups(folder: manual.url.deletingLastPathComponent().appendingPathComponent("daily"))
    let valid = event("Committed")
    let first = try XCTUnwrap(Days.date("2027-01-01"))
    let second = try XCTUnwrap(Days.date("2027-01-02"))
    _ = try store.record([valid], at: first)
    XCTAssertThrowsError(try store.read("../../events.json"))
    XCTAssertThrowsError(try store.read("2027-01-02"))
    XCTAssertThrowsError(try store.record([valid, valid], at: second))
    XCTAssertEqual(try store.points().map(\.day), ["2027-01-01"])
    let corrupt = store.folder.appendingPathComponent("daily-2027-01-02.json")
    try Data("broken".utf8).write(to: corrupt)
    XCTAssertThrowsError(try store.read("2027-01-02"))
    XCTAssertThrowsError(try store.record([valid], at: second))
    XCTAssertEqual(try Data(contentsOf: corrupt), Data("broken".utf8))
    XCTAssertEqual(try store.read("2027-01-01"), [valid])
    let unrelated = store.folder.appendingPathComponent("do-not-delete.json")
    try Data("unrelated".utf8).write(to: unrelated)
    _ = try store.record([valid], at: try XCTUnwrap(Days.date("2027-01-03")))
    XCTAssertTrue(FileManager.default.fileExists(atPath: unrelated.path))
  }
  func testEventRecoveryPreservesContentAndLiveCustomCalendars() throws {
    let existingCalendar = UUID()
    var retained = event("Current calendar")
    retained.calendarID = existingCalendar
    var orphaned = event("Deleted calendar")
    orphaned.calendarID = UUID()
    orphaned.category = .personal
    orphaned.notes = "Private local note"
    let recovered = CalendarEventRecovery.remap([retained, orphaned], allowedCalendars: [existingCalendar])
    XCTAssertEqual(recovered[0], retained)
    var expected = orphaned; expected.calendarID = nil
    XCTAssertEqual(recovered[1], expected)
    XCTAssertEqual(recovered[1].displayCategory, .personal)
    XCTAssertNil(recovered[1].calendarID)
    XCTAssertNotNil(orphaned.calendarID)
  }

  func testEventRecoveryRechecksConcurrentIDsAndCalendarRemoval() throws {
    var incoming = event("Incoming")
    incoming.calendarID = UUID()
    let nowPresent = event("Already present")
    let new = CalendarEventRecovery.newEntries([incoming, nowPresent],
      existing: [nowPresent], allowedCalendars: [])
    XCTAssertEqual(new.map(\.id), [incoming.id])
    XCTAssertNil(new.first?.calendarID)
    XCTAssertTrue(CalendarEventRecovery.newEntries([nowPresent], existing: [nowPresent],
      allowedCalendars: []).isEmpty)
  }

  func testSavedFilesDistinguishMissingFromCorruption() throws {
    let missing = tempFile()
    XCTAssertEqual(try missing.read(), [])
    let workspace = CalendarWorkspaceFile(url: missing.url.deletingLastPathComponent().appendingPathComponent("workspace.json"))
    XCTAssertEqual(try workspace.read(), CalendarWorkspace())
    try FileManager.default.createDirectory(at: missing.url.deletingLastPathComponent(), withIntermediateDirectories: true)
    try Data("damaged".utf8).write(to: missing.url)
    try Data("damaged".utf8).write(to: workspace.url)
    XCTAssertThrowsError(try missing.read())
    XCTAssertThrowsError(try workspace.read())
  }

}
