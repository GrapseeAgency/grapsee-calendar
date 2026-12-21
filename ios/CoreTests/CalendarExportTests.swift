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
}
