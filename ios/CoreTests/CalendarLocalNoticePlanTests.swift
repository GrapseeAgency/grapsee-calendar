import Foundation
import XCTest
@testable import CalendarCore

final class CalendarLocalNoticePlanTests: XCTestCase {
  private let utc = TimeZone(identifier: "UTC")!
  private let dhaka = TimeZone(identifier: "Asia/Dhaka")!
  private let newYork = TimeZone(identifier: "America/New_York")!
  private let day = "2027-01-12"
  private func at(_ text: String) -> Date { ISO8601DateFormatter().date(from: text)! }
  private func fixture(day: String = "2027-01-12", start: Int? = 600, end: Int? = 660,
                       zone: String? = nil, rule: EventRepeatRule? = nil,
                       category: CalendarCategory = .work) -> PlanEvent {
    PlanEvent(id: UUID(uuidString: "CB4736B1-1D38-4A28-AC40-E043B4FCDAA5")!, title: "Synthetic event",
      day: day, start: start, end: end, notes: "Synthetic private notes", timeZoneID: zone,
      repeatRule: rule, category: category, location: "Synthetic place")
  }
  private func activePrefs() -> CalendarLocalNoticePreferences {
    var prefs = CalendarLocalNoticePreferences(); prefs.localEnabled = true; return prefs
  }

  func testCorruptOutOfRangeIdentityDoesNotTrap() {
    let malformed = CalendarLocalNoticeIdentity(eventID: UUID(), sourceDay: "2027-01-12",
      originalAt: Date(timeIntervalSince1970: Double.greatestFiniteMagnitude), leadMinutes: 15)
    XCTAssertTrue(malformed.identifier.hasSuffix(".invalid"))
  }

  func testDefaultDisabledAndInvalidPrefsCannotPlan() {
    let event = fixture(), now = at("2027-01-12T00:00:00Z")
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [event], prefs: CalendarLocalNoticePreferences(),
      now: now, deviceZone: utc).isEmpty)
    var prefs = activePrefs(); prefs.snoozeMinutes = 0
    XCTAssertThrowsError(try prefs.checked())
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [event], prefs: prefs, now: now, deviceZone: utc).isEmpty)
  }

  func testFloatingAndLockedAndAllDayLeadTimesUseCorrectClock() {
    let now = at("2027-01-12T00:00:00Z"), prefs = activePrefs()
    let floating = CalendarLocalNoticePlanner.plan(events: [fixture()], prefs: prefs, now: now, deviceZone: dhaka)
    let locked = CalendarLocalNoticePlanner.plan(events: [fixture(zone: "UTC")], prefs: prefs, now: now, deviceZone: dhaka)
    let allDay = CalendarLocalNoticePlanner.plan(events: [fixture(start: nil, end: nil)], prefs: prefs, now: now, deviceZone: dhaka)
    XCTAssertEqual(floating.map(\.due), [at("2027-01-12T03:45:00Z")])
    XCTAssertEqual(locked.map(\.due), [at("2027-01-12T09:45:00Z")])
    XCTAssertEqual(allDay.map(\.due), [at("2027-01-12T03:00:00Z")])
    XCTAssertEqual(floating.first?.record?.originalZoneID, dhaka.identifier)
    XCTAssertNil(locked.first?.record?.originalZoneID)
    XCTAssertNil(allDay.first?.record?.identity.leadMinutes)
  }

  func testDuplicateLeadUsesManualTravelCategoryAndQuietHoursSuppress() {
    var prefs = activePrefs(); prefs.firstLead = 15; prefs.secondLead = 5; prefs.travelLead = 15
    let now = at("2027-01-12T00:00:00Z")
    let planned = CalendarLocalNoticePlanner.plan(events: [fixture()], prefs: prefs, now: now, deviceZone: utc)
    XCTAssertEqual(planned.map(\.due), [at("2027-01-12T09:45:00Z"), at("2027-01-12T09:55:00Z")])
    XCTAssertEqual(planned.map(\.category), [.manualTravel, .event])
    prefs.quietStart = 580; prefs.quietEnd = 590
    XCTAssertEqual(CalendarLocalNoticePlanner.plan(events: [fixture()], prefs: prefs, now: now, deviceZone: utc).map(\.due),
      [at("2027-01-12T09:55:00Z")])
    prefs.mutedCalendarKeys = ["work"]
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [fixture()], prefs: prefs, now: now, deviceZone: utc).isEmpty)
    XCTAssertTrue(CalendarLocalNoticePlanner.quietAt(5, start: 1320, end: 420))
    XCTAssertFalse(CalendarLocalNoticePlanner.quietAt(600, start: 1320, end: 420))
  }

  func testRecurrenceKeepsAuthoredCountAndSkipsLockedGap() {
    let event = fixture(day: "2027-03-13", start: 150, end: 180, zone: "America/New_York",
      rule: EventRepeatRule(frequency: .daily, count: 2))
    let planned = CalendarLocalNoticePlanner.plan(events: [event], prefs: activePrefs(),
      now: at("2027-03-13T00:00:00Z"), deviceZone: utc)
    XCTAssertEqual(planned.compactMap { $0.record?.identity.sourceDay }, ["2027-03-13","2027-03-15"])
    XCTAssertEqual(planned.map(\.due), [at("2027-03-13T07:15:00Z"),at("2027-03-15T06:15:00Z")])
  }

  func testCountOnlyDigestDeduplicatesLocalDateFragmentsAndRespectsMutedCalendars() {
    var prefs = activePrefs(); prefs.firstLead = nil; prefs.digestMinute = 480
    let event = fixture(start: 120, end: 180, zone: "UTC")
    let now = at("2027-01-11T09:00:00Z")
    let planned = CalendarLocalNoticePlanner.plan(events: [event], prefs: prefs, now: now, deviceZone: newYork)
    let digest = planned.first(where: { $0.category == .digest })
    XCTAssertEqual(digest?.identifier, "grapsee.calendar.digest.2027-01-11")
    XCTAssertEqual(digest?.eventCount, 1)
    XCTAssertEqual(digest?.title, "Upcoming Event Digest")
    XCTAssertNil(digest?.record)
    prefs.mutedCalendarKeys = ["work"]
    XCTAssertEqual(CalendarLocalNoticePlanner.plan(events: [event], prefs: prefs, now: now, deviceZone: newYork)
      .first(where: { $0.category == .digest })?.eventCount, 0)
  }

  func testSnoozePersistsElapsedDueAndRevalidatesAcrossTimezoneChanges() throws {
    let prefs = activePrefs(), source = fixture(), now = at("2027-01-12T00:00:00Z")
    let original = try XCTUnwrap(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, now: now, deviceZone: dhaka).first?.record)
    var delivered = original; delivered.delivered = true
    let pressed = original.due.addingTimeInterval(30)
    let snooze = try XCTUnwrap(CalendarLocalNoticePlanner.snooze(record: delivered, prefs: prefs, now: pressed, deviceZone: dhaka))
    let restored = CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, oldRecords: [snooze], now: pressed, deviceZone: utc)
    XCTAssertEqual(restored.count, 1) // no second newly projected original for the same accepted snooze
    XCTAssertEqual(restored.first?.record?.due, pressed.addingTimeInterval(300))
    XCTAssertEqual(restored.first?.identifier, original.identity.identifier)
    let data = try JSONEncoder().encode(snooze)
    XCTAssertEqual(try JSONDecoder().decode(CalendarLocalNoticeRecord.self, from: data), snooze)
    let text = String(decoding: data, as: UTF8.self)
    XCTAssertFalse(text.contains(source.title)); XCTAssertFalse(text.contains(source.notes))
    XCTAssertFalse(text.contains("Synthetic place"))
  }

  func testChangedDeletedMutedAndDeliveredSnoozesAreNotRestored() throws {
    var prefs = activePrefs(); let source = fixture(), now = at("2027-01-12T00:00:00Z")
    var original = try XCTUnwrap(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, now: now, deviceZone: utc).first?.record)
    original.delivered = true
    let pressed = original.due.addingTimeInterval(30)
    let accepted = try XCTUnwrap(CalendarLocalNoticePlanner.snooze(record: original, prefs: prefs, now: pressed, deviceZone: utc))
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [], prefs: prefs, oldRecords: [accepted], now: pressed, deviceZone: utc).isEmpty)
    var edited = source; edited.start = 615
    XCTAssertFalse(CalendarLocalNoticePlanner.plan(events: [edited], prefs: prefs, oldRecords: [accepted], now: pressed, deviceZone: utc)
      .contains(where: { $0.record?.snoozed == true }))
    var replayed = accepted; replayed.delivered = true
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, oldRecords: [replayed], now: pressed, deviceZone: utc).isEmpty)
    prefs.mutedCalendarKeys = ["work"]
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, oldRecords: [accepted], now: pressed, deviceZone: utc).isEmpty)
  }

  func testOverdueUnexpiredSnoozeGetsFutureTriggerWithoutChangingRecord() throws {
    let prefs = activePrefs(), source = fixture(), now = at("2027-01-12T00:00:00Z")
    var original = try XCTUnwrap(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, now: now, deviceZone: utc).first?.record)
    original.delivered = true
    let accepted = try XCTUnwrap(CalendarLocalNoticePlanner.snooze(record: original, prefs: prefs, now: original.due, deviceZone: utc))
    let reopened = accepted.due.addingTimeInterval(10)
    let restored = try XCTUnwrap(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, oldRecords: [accepted], now: reopened, deviceZone: utc).first)
    XCTAssertEqual(restored.record?.due, accepted.due)
    XCTAssertGreaterThan(restored.due, reopened)
    XCTAssertTrue(CalendarLocalNoticePlanner.plan(events: [source], prefs: prefs, oldRecords: [accepted],
      now: accepted.due.addingTimeInterval(CalendarLocalNoticePlanner.lateSeconds), deviceZone: utc).isEmpty)
  }

  func testPlanCapacityAndStableIdentifiers() {
    var prefs = activePrefs(); prefs.digestMinute = 480; prefs.secondLead = 5
    let event = fixture(rule: EventRepeatRule(frequency: .daily))
    let now = at("2027-01-12T00:00:00Z")
    let first = CalendarLocalNoticePlanner.plan(events: [event], prefs: prefs, now: now, deviceZone: utc)
    let second = CalendarLocalNoticePlanner.plan(events: [event], prefs: prefs, now: now, deviceZone: utc)
    XCTAssertEqual(first, second)
    XCTAssertEqual(first.count, CalendarLocalNoticePlanner.capacity)
    XCTAssertEqual(Set(first.map(\.identifier)).count, first.count)
    XCTAssertEqual(first.filter { $0.category == .digest }.count, CalendarLocalNoticePlanner.digestHorizonDays)
  }
}
