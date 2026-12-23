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
}
