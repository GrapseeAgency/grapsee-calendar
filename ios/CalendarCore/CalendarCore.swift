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
  // Home always includes adjacent dates and six complete weeks.
  static func homeMonthDates(_ selected: Date, mondayFirst: Bool = false) -> [Date] {
    guard let first = calendar.date(from: calendar.dateComponents([.year, .month], from: selected))
    else { return [] }
    let preceding = (calendar.component(.weekday, from: first) + (mondayFirst ? 5 : 6)) % 7
    return (0..<42).compactMap { calendar.date(byAdding: .day, value: $0 - preceding, to: first) }
  }
  static func weekdaySymbols(mondayFirst: Bool) -> [String] {
    let symbols = calendar.veryShortStandaloneWeekdaySymbols
    return mondayFirst ? Array(symbols.dropFirst()) + Array(symbols.prefix(1)) : symbols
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
  var calendarID: UUID? = nil
  var location: String? = nil
  var url: String? = nil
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
    if let location {
      guard location.utf16.count <= 360 && !location.contains(where: { $0.isNewline })
      else { throw Problem("Use a single location line of up to 360 characters.") }
    }
    if let url, !url.isEmpty {
      guard url.utf16.count <= 2048, let parts = URLComponents(string: url),
            let scheme = parts.scheme?.lowercased(), ["http", "https"].contains(scheme),
            let host = parts.host, !host.isEmpty, parts.user == nil, parts.password == nil,
            !url.contains(where: { $0.isWhitespace })
      else { throw Problem("Use an http or https web address.") }
    }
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

struct CustomCalendar: Identifiable, Codable, Equatable {
  var id = UUID()
  var name: String
  var accent: CalendarCategory
}
struct CalendarFocusSet: Identifiable, Codable, Equatable {
  var id = UUID()
  var name: String
  var keys: Set<String>
}
struct CalendarTemplate: Identifiable, Codable, Equatable {
  var id = UUID()
  var event: PlanEvent
  var uses = 0
}
struct CalendarPreferences: Codable, Equatable {
  var duration = 60
  var calendarKey = CalendarCategory.general.rawValue
  var theme = "system"
  var mondayFirst = false
  var twelveHour = false
}
struct CalendarWorkspace: Codable, Equatable {
  var version = 1
  var calendars: [CustomCalendar] = []
  var focusSets: [CalendarFocusSet] = []
  var templates: [CalendarTemplate] = []
  var visible: Set<String>? = nil
  var preferences = CalendarPreferences()

  func checked() throws -> Self {
    func validName(_ name: String) -> Bool {
      !name.isEmpty && name == name.trimmingCharacters(in: .whitespacesAndNewlines)
        && name.utf16.count <= 80
    }
    guard version == 1, Set(calendars.map(\.id)).count == calendars.count,
      Set(focusSets.map(\.id)).count == focusSets.count, Set(templates.map(\.id)).count == templates.count,
      calendars.allSatisfy({ validName($0.name) }), focusSets.allSatisfy({ validName($0.name) }),
      templates.allSatisfy({ $0.uses >= 0 }), (5...720).contains(preferences.duration),
      ["system", "light", "dark"].contains(preferences.theme)
    else { throw Problem("Calendar workspace is invalid.") }
    for template in templates { _ = try template.event.checked() }
    return self
  }
}

struct CalendarWorkspaceFile {
  let url: URL
  func read() throws -> CalendarWorkspace {
    let data: Data
    do { data = try Data(contentsOf: url) } catch let error as NSError
      where error.domain == NSCocoaErrorDomain && error.code == NSFileReadNoSuchFileError
    { return CalendarWorkspace() }
    return try JSONDecoder().decode(CalendarWorkspace.self, from: data).checked()
  }
  func write(_ snapshot: CalendarWorkspace) throws {
    var folder = url.deletingLastPathComponent()
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    #if os(iOS)
      var values = URLResourceValues()
      values.isExcludedFromBackup = true
      try folder.setResourceValues(values)
    #endif
    let bytes = try JSONEncoder().encode(snapshot.checked())
    #if os(iOS)
      try bytes.write(to: url, options: [.atomic, .completeFileProtection])
    #else
      try bytes.write(to: url, options: .atomic)
    #endif
  }
}

/** One or more saved events represented as a floating RFC 5545 calendar file. */
enum CalendarExport {
  static func bytes(
    _ event: PlanEvent, includeNotes: Bool = false, includeDetails: Bool = false, exportedAt: Date = Date()
  ) throws -> Data {
    try bytes([event], includeNotes: includeNotes, includeDetails: includeDetails, exportedAt: exportedAt)
  }

  static func bytes(
    _ events: [PlanEvent], includeNotes: Bool = false, includeDetails: Bool = false, exportedAt: Date = Date()
  ) throws -> Data {
    guard Set(events.map(\.id)).count == events.count else { throw Problem("Duplicate event identifier.") }
    let header = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Grapsee//Calendar//EN"]
    let components = try events.flatMap {
      try lines(for: $0, includeNotes: includeNotes, includeDetails: includeDetails, exportedAt: exportedAt)
    }
    return Data((header + components + ["END:VCALENDAR"]).map(fold).joined().utf8)
  }

  private static func lines(for event: PlanEvent, includeNotes: Bool, includeDetails: Bool, exportedAt: Date) throws -> [String] {
    let e = try event.checked()
    let day = e.day.replacingOccurrences(of: "-", with: "")
    let timestamp = DateFormatter()
    timestamp.locale = Locale(identifier: "en_US_POSIX")
    timestamp.calendar = Days.calendar
    timestamp.timeZone = Days.utc
    timestamp.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
    var lines = [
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
    if includeDetails {
      if let location = e.location, !location.isEmpty { lines.append("LOCATION:" + escape(location)) }
      if let raw = e.url, let url = URL(string: raw), !raw.isEmpty { lines.append("URL:" + url.absoluteString) }
    }
    return lines + ["END:VEVENT"]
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
