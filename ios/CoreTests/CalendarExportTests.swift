import Foundation
import XCTest

@testable import CalendarCore

final class CalendarExportTests: XCTestCase {
  private let id = "550e8400-e29b-41d4-a716-446655440000"
  private let now = Date(timeIntervalSince1970: 1797827379)
  private var saved: PlanEvent {
    PlanEvent(
      id: UUID(uuidString: id)!, title: "Read the guide", day: "2028-02-29",
      start: nil, end: nil, notes: "")
  }

  private func file(_ event: PlanEvent, includeNotes: Bool = false) throws -> String {
    let bytes = try CalendarExport.bytes(event, includeNotes: includeNotes, exportedAt: now)
    return try XCTUnwrap(String(data: bytes, encoding: .utf8))
  }

  func testAllDayUsesExclusiveNextDateAndNoUnrequestedFields() throws {
    XCTAssertEqual(try file(saved), [
      "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Grapsee//Calendar//EN",
      "BEGIN:VEVENT", "UID:" + id, "DTSTAMP:20261221T042939Z",
      "DTSTART;VALUE=DATE:20280229", "DTEND;VALUE=DATE:20280301",
      "SUMMARY:Read the guide", "END:VEVENT", "END:VCALENDAR", "",
    ].joined(separator: "\r\n"))
    var yearEdge = saved
    yearEdge.day = "2100-12-31"
    XCTAssertTrue(try file(yearEdge).contains("DTEND;VALUE=DATE:21010101\r\n"))
  }

  func testTimedEventHasNoZoneOrOffsetEvenDuringCivilClockTransition() throws {
    var event = saved
    event.day = "2026-03-08"
    event.start = 119
    event.end = 121
    let timed = try file(event)
    XCTAssertTrue(timed.contains("\r\nDTSTART:20260308T015900\r\nDTEND:20260308T020100\r\n"))
    XCTAssertFalse(timed.contains("TZID"))
    XCTAssertFalse(timed.contains("VTIMEZONE"))
  }

  func testMultilinePunctuationAndInjectedPropertiesStayInsideText() throws {
    var event = saved
    event.title = "Room, 4; west\\wing"
    event.notes = "Bring tea\r\nATTENDEE:fake\rNext\n\u{0000}"
    let exported = try file(event, includeNotes: true)
    XCTAssertTrue(exported.contains("\r\nSUMMARY:Room\\, 4\\; west\\\\wing\r\n"))
    XCTAssertTrue(exported.contains("\r\nDESCRIPTION:Bring tea\\nATTENDEE:fake\\nNext\\n\u{FFFD}\r\n"))
    XCTAssertFalse(exported.contains("\r\nATTENDEE"))
    XCTAssertEqual(event.notes, "Bring tea\r\nATTENDEE:fake\rNext\n\u{0000}")
  }

  func testFoldsByUtf8OctetsWithoutSplittingScalars() throws {
    var event = saved
    event.notes = String(repeating: "📖বাংলা", count: 70)
    let result = try file(event, includeNotes: true)
    let lines = result.components(separatedBy: "\r\n")
    XCTAssertTrue(lines.contains { $0.utf8.first == 0x20 })
    XCTAssertTrue(lines.allSatisfy { $0.utf8.count <= 75 })
    // A leading ASCII space and a Bengali combining scalar may form one Swift
    // Character. RFC 5545 unfolding removes the space octet, not the grapheme.
    let unfolded = lines.reduce(into: [String]()) { logical, line in
      if line.utf8.first == 0x20, !logical.isEmpty {
        logical[logical.count - 1] += String(decoding: line.utf8.dropFirst(), as: UTF8.self)
      } else {
        logical.append(line)
      }
    }
    XCTAssertTrue(unfolded.contains {
      $0.utf8.elementsEqual(("DESCRIPTION:" + event.notes).utf8)
    })
    XCTAssertFalse(result.contains("\u{FFFD}"))
  }

  func testNotesAreOmittedByDefaultAndOnlyIncludedForOneExplicitExport() throws {
    var withNotes = saved
    withNotes.notes = "A fictional private note"
    XCTAssertEqual(try file(saved), try file(withNotes))
    XCTAssertTrue(try file(withNotes, includeNotes: true).contains(
      "\r\nDESCRIPTION:A fictional private note\r\n"))
    XCTAssertEqual(try file(saved), try file(withNotes))
    XCTAssertEqual(try file(saved), try file(saved, includeNotes: true))
  }

  func testRepeatedExportKeepsUidAndInvalidDataCannotExport() throws {
    var event = saved
    event.title = "New title"
    XCTAssertTrue(try file(event).contains("\r\nUID:" + id + "\r\n"))
    event.start = 10
    event.end = 9
    XCTAssertThrowsError(try file(event))
  }
  func testICSImportOwnExportRoundTrip() throws {
    let allDay = PlanEvent(id: UUID(), title: "Private, all-day", day: "2027-01-12",
      start: nil, end: nil, notes: "First\nSecond")
    var floating = PlanEvent(id: UUID(), title: "Recurring", day: "2027-01-12",
      start: 480, end: 540, notes: "Synthetic", location: "Room; 2", url: "https://example.com/")
    floating.repeatRule = EventRepeatRule(frequency: .weekly, weekdays: [3], count: 3)
    var locked = floating
    locked.id = UUID(); locked.timeZoneID = "America/New_York"
    locked.repeatRule = EventRepeatRule(frequency: .daily, until: "2027-01-15")
    let lastDay = PlanEvent(id: UUID(), title: "Last supported day", day: "2100-12-31", start: nil, end: nil, notes: "")
    let original = [allDay, floating, locked, lastDay]
    let bytes = try CalendarExport.bytes(original, includeNotes: true, includeDetails: true)
    let imported = try CalendarICSImport.decode(bytes)
    XCTAssertEqual(imported.sorted(by: PlanEvent.ordered), original.sorted(by: PlanEvent.ordered))
  }

  func testICSImportUTCAndDeterministicForeignUID() throws {
    let bytes = Data("""
    BEGIN:VCALENDAR
    VERSION:2.0
    BEGIN:VEVENT
    UID:fictional@example.invalid
    DTSTART:20270112T080000Z
    DTEND:20270112T090000Z
    SUMMARY:UTC example
    END:VEVENT
    END:VCALENDAR
    """.utf8)
    let a = try CalendarICSImport.decode(bytes)
    XCTAssertEqual(a, try CalendarICSImport.decode(bytes))
    XCTAssertEqual(a.first?.timeZoneID, "UTC")
    XCTAssertEqual(a.first?.start, 480)
  }

  func testICSImportRejectsUnrepresentableOrMalformedEventsAtomically() throws {
    func file(_ properties: String) -> Data {
      Data(("BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:one\nSUMMARY:Example\n" + properties +
        "\nEND:VEVENT\nEND:VCALENDAR").utf8)
    }
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART:20270112T080000\nDTEND:20270113T090000")))
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART:20270112T080000\nDTEND:20270112T090000\nRRULE:FREQ=MONTHLY")))
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART:20270112T080000\nDTEND:20270112T090000\nEXDATE:20270112T080000")))
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART;TZID=America/New_York:20270314T023000\nDTEND;TZID=America/New_York:20270314T033000")))
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART:20270112T080000\nDTEND:20270112T090000\nRRULE:FREQ=DAILY;UNTIL=20270112T075959")))
    XCTAssertThrowsError(try CalendarICSImport.decode(file("DTSTART;VALUE=DATE:20270112\nDTEND;VALUE=DATE:20270114")))
  }

  func testLockedOneOffCrossingUTCDateRoundTripsAuthoredDay() throws {
    var dhaka = saved
    dhaka.day = "2027-01-12"
    dhaka.start = 330; dhaka.end = 390; dhaka.timeZoneID = "Asia/Dhaka"
    let exported = try CalendarExport.bytes(dhaka)
    let text = try XCTUnwrap(String(data: exported, encoding: .utf8))
    XCTAssertTrue(text.contains("DTSTART;TZID=Asia/Dhaka:20270112T053000"))
    XCTAssertTrue(text.contains("DTEND;TZID=Asia/Dhaka:20270112T063000"))
    XCTAssertTrue(text.contains("BEGIN:VTIMEZONE"))
    XCTAssertEqual(try CalendarICSImport.decode(exported), [dhaka])
  }

  func testICSInclusiveUntilAtAndBeforeOccurrenceStart() throws {
    func decode(_ start: String, _ end: String, _ until: String) throws -> String? {
      let text = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:example\nSUMMARY:Example\n" +
        start + "\n" + end + "\nRRULE:FREQ=DAILY;UNTIL=" + until + "\nEND:VEVENT\nEND:VCALENDAR"
      return try CalendarICSImport.decode(Data(text.utf8)).first?.repeatRule?.until
    }
    XCTAssertEqual(try decode("DTSTART:20270112T080000", "DTEND:20270112T090000", "20270115T080000"), "2027-01-15")
    XCTAssertEqual(try decode("DTSTART:20270112T080000", "DTEND:20270112T090000", "20270115T075959"), "2027-01-14")
    XCTAssertEqual(try decode("DTSTART;TZID=Asia/Dhaka:20270112T053000", "DTEND;TZID=Asia/Dhaka:20270112T063000", "20270114T233000Z"), "2027-01-15")
    XCTAssertEqual(try decode("DTSTART;TZID=Asia/Dhaka:20270112T053000", "DTEND;TZID=Asia/Dhaka:20270112T063000", "20270114T232959Z"), "2027-01-14")
  }

  func testFiniteAlternativeTimeZoneBaselineAndTampering() throws {
    // Different from the iOS exporter's rolling 370-day baseline, like the
    // Android exporter using Jan 1 preceding the earliest event.
    let definition = """
    BEGIN:VTIMEZONE
    TZID:Asia/Dhaka
    BEGIN:STANDARD
    DTSTART:20260101T000000
    TZOFFSETFROM:+0600
    TZOFFSETTO:+0600
    END:STANDARD
    END:VTIMEZONE
    """
    func file(_ zone: String) -> Data {
      Data(("BEGIN:VCALENDAR\nVERSION:2.0\n" + zone +
        "\nBEGIN:VEVENT\nUID:fictional-zone\nSUMMARY:Example\nDTSTART;TZID=Asia/Dhaka:20270112T053000\n" +
        "DTEND;TZID=Asia/Dhaka:20270112T063000\nEND:VEVENT\nEND:VCALENDAR").utf8)
    }
    XCTAssertEqual(try CalendarICSImport.decode(file(definition)).first?.timeZoneID, "Asia/Dhaka")
    XCTAssertThrowsError(try CalendarICSImport.decode(file(definition.replacingOccurrences(of: "+0600", with: "+0500"))))
    XCTAssertThrowsError(try CalendarICSImport.decode(file(definition.replacingOccurrences(of: "20260101", with: "20280101"))))
    XCTAssertThrowsError(try CalendarICSImport.decode(file(definition.replacingOccurrences(of: "END:STANDARD", with: "RRULE:FREQ=YEARLY\nEND:STANDARD"))))
  }

  func testFiniteDefinitionMustIncludeAllRelevantTransitions() throws {
    let zone = """
    BEGIN:VTIMEZONE
    TZID:America/New_York
    BEGIN:STANDARD
    DTSTART:20270101T000000
    TZOFFSETFROM:-0500
    TZOFFSETTO:-0500
    END:STANDARD
    BEGIN:DAYLIGHT
    DTSTART:20270314T020000
    TZOFFSETFROM:-0500
    TZOFFSETTO:-0400
    END:DAYLIGHT
    END:VTIMEZONE
    """
    func file(_ definition: String) -> Data {
      Data(("BEGIN:VCALENDAR\nVERSION:2.0\n" + definition +
        "\nBEGIN:VEVENT\nUID:fictional-dst\nSUMMARY:Example\nDTSTART;TZID=America/New_York:20270701T080000\n" +
        "DTEND;TZID=America/New_York:20270701T090000\nEND:VEVENT\nEND:VCALENDAR").utf8)
    }
    XCTAssertEqual(try CalendarICSImport.decode(file(zone)).first?.start, 480)
    let incomplete = zone.components(separatedBy: "BEGIN:DAYLIGHT")[0] + "END:VTIMEZONE"
    XCTAssertThrowsError(try CalendarICSImport.decode(file(incomplete)))
    XCTAssertThrowsError(try CalendarICSImport.decode(file(zone.replacingOccurrences(of: "-0400", with: "-0300"))))
  }

}
