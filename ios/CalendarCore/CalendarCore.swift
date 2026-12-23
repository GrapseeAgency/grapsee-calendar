import Foundation

// All display values are local wall dates/minutes. UTC below is arithmetic only,
// never a conversion of a user's event into an instant.
enum Days {
  static let utc = TimeZone(secondsFromGMT: 0)!
  static var calendar: Calendar {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = utc
    c.firstWeekday = 2
    return c
  }
  static func key(_ d: Date) -> String {
    let c = calendar.dateComponents([.year, .month, .day], from: d)
    return String(format: "%04d-%02d-%02d", c.year!, c.month!, c.day!)
  }
  static func date(_ s: String) -> Date? {
    let p = s.split(separator: "-")
    guard p.count == 3, let y = Int(p[0]), let m = Int(p[1]), let d = Int(p[2]),
      (1900...2100).contains(y),
      let v = calendar.date(from: DateComponents(year: y, month: m, day: d)), key(v) == s
    else { return nil }
    return v
  }
  static var today: Date {
    var local = Calendar(identifier: .gregorian)
    local.timeZone = .current
    return calendar.date(from: local.dateComponents([.year, .month, .day], from: Date()))!
  }
  static func stepMonth(_ d: Date, _ delta: Int) -> Date {
    let first = calendar.date(from: calendar.dateComponents([.year, .month], from: d))!
    let next = calendar.date(byAdding: .month, value: delta, to: first)!
    let n = min(
      calendar.component(.day, from: d), calendar.range(of: .day, in: .month, for: next)!.count)
    let result = calendar.date(byAdding: .day, value: n - 1, to: next)!
    return date(key(result)) == nil ? d : result
  }
  static func monthCells(_ d: Date) -> [Date?] {
    let first = calendar.date(from: calendar.dateComponents([.year, .month], from: d))!
    let offset = (calendar.component(.weekday, from: first) + 5) % 7
    var cells = [Date?](repeating: nil, count: offset)
    for n in 0..<calendar.range(of: .day, in: .month, for: first)!.count {
      cells.append(calendar.date(byAdding: .day, value: n, to: first))
    }
    return cells
  }
  static func monthKey(_ date: Date) -> String { String(key(date).prefix(7)) }
  static func consecutive(from start: Date, count: Int) -> [Date] {
    (0..<count).compactMap { offset in
      guard let day = calendar.date(byAdding: .day, value: offset, to: start), date(key(day)) != nil
      else { return nil }
      return day
    }
  }
  // The Home design is Sunday-first, including adjacent dates and six complete weeks.
  static func homeMonthDates(_ selected: Date) -> [Date] {
    guard let first = calendar.date(from: calendar.dateComponents([.year, .month], from: selected))
    else { return [] }
    let preceding = calendar.component(.weekday, from: first) - 1
    return (0..<42).compactMap { calendar.date(byAdding: .day, value: $0 - preceding, to: first) }
  }
  static func display(_ d: Date, _ template: String) -> String {
    let f = DateFormatter()
    f.locale = .current
    f.calendar = calendar
    f.timeZone = utc
    f.setLocalizedDateFormatFromTemplate(template)
    return f.string(from: d)
  }
  static func clock(_ m: Int) -> String {
    let d = Date(timeIntervalSince1970: Double(m * 60))
    return display(d, "jm")
  }
}
enum CalendarCategory: String, CaseIterable, Codable {
  case general, work, personal, focus
}
struct PlanEvent: Identifiable, Codable, Equatable {
  let id: UUID
  var title: String
  var day: String
  var start: Int?
  var end: Int?
  var notes: String
  var category: CalendarCategory? = nil
  var displayCategory: CalendarCategory { category ?? .general }
  var durationMinutes: Int {
    guard let start, let end else { return 0 }
    return end - start
  }
  func checked() throws -> Self {
    guard !title.isEmpty, title == title.trimmingCharacters(in: .whitespacesAndNewlines),
      title.utf16.count <= 160
    else { throw Problem("Use a title of 1–160 characters.") }
    guard notes.utf16.count <= 4000 else { throw Problem("Keep notes under 4,001 characters.") }
    guard Days.date(day) != nil else { throw Problem("Choose a date between 1900 and 2100.") }
    switch (start, end) {
    case (nil, nil): break
    case (let s?, let e?) where s >= 0 && e > s && e < 1440: break
    default: throw Problem("End time must be later on the same day.")
    }
    return self
  }
  static func ordered(_ a: Self, _ b: Self) -> Bool {
    (a.day, a.start ?? -1, a.title.lowercased(), a.id.uuidString) < (
      b.day, b.start ?? -1, b.title.lowercased(), b.id.uuidString
    )
  }
}
struct Problem: LocalizedError {
  let message: String
  init(_ message: String) { self.message = message }
  var errorDescription: String? { message }
}
struct EventFile {
  let url: URL
  private struct Envelope: Codable {
    let version: Int
    let events: [PlanEvent]
  }
  func read() throws -> [PlanEvent] {
    let data: Data
    do { data = try Data(contentsOf: url) } catch let error as NSError
      where error.domain == NSCocoaErrorDomain && error.code == NSFileReadNoSuchFileError
    { return [] }
    let doc = try JSONDecoder().decode(Envelope.self, from: data)
    guard doc.version == 1, Set(doc.events.map(\.id)).count == doc.events.count else {
      throw Problem("Unsupported or damaged calendar.")
    }
    return try doc.events.map { try $0.checked() }.sorted(by: PlanEvent.ordered)
  }
  func write(_ entries: [PlanEvent]) throws {
    let checked = try entries.map { try $0.checked() }
    guard Set(checked.map(\.id)).count == checked.count else {
      throw Problem("Duplicate event identifier.")
    }
    var directory = url.deletingLastPathComponent()
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    #if os(iOS)
      var values = URLResourceValues()
      values.isExcludedFromBackup = true
      try directory.setResourceValues(values)
    #endif
    let bytes = try JSONEncoder().encode(Envelope(version: 1, events: checked))
    #if os(iOS)
      try bytes.write(to: url, options: [.atomic, .completeFileProtection])
    #else
      try bytes.write(to: url, options: .atomic)
    #endif
  }
}

/** One saved event represented as a floating RFC 5545 calendar file. */
enum CalendarExport {
  static func bytes(
    _ event: PlanEvent, includeNotes: Bool = false, exportedAt: Date = Date()
  ) throws -> Data {
    let e = try event.checked()
    let day = e.day.replacingOccurrences(of: "-", with: "")
    let timestamp = DateFormatter()
    timestamp.locale = Locale(identifier: "en_US_POSIX")
    timestamp.calendar = Days.calendar
    timestamp.timeZone = Days.utc
    timestamp.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
    var lines = [
      "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Grapsee//Calendar//EN",
      "BEGIN:VEVENT", "UID:" + e.id.uuidString.lowercased(),
      "DTSTAMP:" + timestamp.string(from: exportedAt),
    ]
    if let start = e.start, let end = e.end {
      lines += ["DTSTART:" + localTime(day, start), "DTEND:" + localTime(day, end)]
    } else {
      guard let date = Days.date(e.day),
        let next = Days.calendar.date(byAdding: .day, value: 1, to: date)
      else { throw Problem("Could not export the event date.") }
      let nextDay = Days.key(next).replacingOccurrences(of: "-", with: "")
      lines += ["DTSTART;VALUE=DATE:" + day, "DTEND;VALUE=DATE:" + nextDay]
    }
    lines.append("SUMMARY:" + escape(e.title))
    if includeNotes && !e.notes.isEmpty { lines.append("DESCRIPTION:" + escape(e.notes)) }
    lines += ["END:VEVENT", "END:VCALENDAR"]
    return Data(lines.map(fold).joined().utf8)
  }

  private static func localTime(_ day: String, _ minutes: Int) -> String {
    func pair(_ n: Int) -> String { (n < 10 ? "0" : "") + String(n) }
    return day + "T" + pair(minutes / 60) + pair(minutes % 60) + "00"
  }

  private static func escape(_ value: String) -> String {
    let normalized = value.replacingOccurrences(of: "\r\n", with: "\n")
      .replacingOccurrences(of: "\r", with: "\n")
    var result = ""
    for scalar in normalized.unicodeScalars {
      switch scalar.value {
      case 10: result += "\\n"
      case 44, 59, 92:
        result += "\\"
        result.unicodeScalars.append(scalar)
      case 9: result += "\t"
      case 0...31, 127: result += "\u{FFFD}"
      default: result.unicodeScalars.append(scalar)
      }
    }
    return result
  }

  private static func fold(_ line: String) -> String {
    var result = ""
    var count = 0
    for scalar in line.unicodeScalars {
      let width = String(scalar).utf8.count
      if count + width > 75 {
        result += "\r\n "
        count = 1
      }
      result.unicodeScalars.append(scalar)
      count += width
    }
    return result + "\r\n"
  }
}
