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
// Runtime-only fragment metadata. File validation rejects it alongside occurrenceToken.
struct CalendarDisplayFragment: Codable, Equatable {
  var sourceDay: String
  var index: Int
  var count: Int
  var elapsedMinutes: Int
  var actualStart: Date
  var actualEnd: Date
  var utcOffsetSeconds: Int
}

struct PlanEvent: Identifiable, Codable, Equatable {
  let id: UUID
  var title: String
  var day: String
  var start: Int?
  var end: Int?
  var notes: String
  var timeZoneID: String? = nil
  var repeatRule: EventRepeatRule? = nil
  var occurrenceToken: String? = nil
  var projection: CalendarDisplayFragment? = nil
  var category: CalendarCategory? = nil
  var calendarID: UUID? = nil
  var location: String? = nil
  var url: String? = nil
  var renderID: String { id.uuidString + (occurrenceToken.map { "|" + $0 } ?? "") }
  var occurrenceIdentity: String {
    id.uuidString + ((projection?.sourceDay ?? occurrenceToken).map { "|" + $0 } ?? "")
  }
  var projectionLabel: String? {
    guard let projection else { return nil }
    let seconds = projection.utcOffsetSeconds
    let minutes = abs(seconds) / 60
    let offset = String(format: "UTC%@%02d:%02d", seconds < 0 ? "-" : "+", minutes / 60, minutes % 60)
    return projection.count == 1 ? offset : "Part \(projection.index + 1)/\(projection.count) • " + offset
  }
  var displayCategory: CalendarCategory { category ?? .general }
  var durationMinutes: Int {
    if let projection { return projection.elapsedMinutes }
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
    guard occurrenceToken == nil, projection == nil, let localDay = Days.date(day)
    else { throw Problem("Choose a date between 1900 and 2100.") }
    if let rule = repeatRule { _ = try rule.checked(anchor: localDay) }
    if let timeZoneID {
      guard let zone = CalendarWallTime.validZone(timeZoneID), let start, let end,
        let from = CalendarWallTime.instant(localDay, minute: start, in: zone),
        let to = CalendarWallTime.instant(localDay, minute: end, in: zone), to > from
      else { throw Problem("Set real start and end times in the selected time zone; all-day events stay floating.") }
    }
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

enum RepeatFrequency: String, Codable, CaseIterable {
  case daily, weekly, monthly, yearly
}

struct EventRepeatRule: Codable, Equatable {
  var frequency: RepeatFrequency
  var interval = 1
  var weekdays: Set<Int> = []
  var until: String? = nil
  var count: Int? = nil

  func checked(anchor: Date) throws -> Self {
    let weekday = Days.calendar.component(.weekday, from: anchor)
    guard (1...52).contains(interval), weekdays.isSubset(of: Set(1...7)),
          (frequency == .weekly) || weekdays.isEmpty,
          weekdays.isEmpty || weekdays.contains(weekday),
          !(until != nil && count != nil), count.map({ (1...999).contains($0) }) ?? true
    else { throw Problem("Choose a valid repeat interval, weekdays, and ending.") }
    if let until {
      guard let end = Days.date(until), end >= anchor
      else { throw Problem("The repeat end date must be on or after the event date.") }
    }
    return self
  }

  func matches(_ candidate: Date, anchor: Date) -> Bool {
    let cal = Days.calendar
    guard candidate >= anchor else { return false }
    let distance = cal.dateComponents([.day], from: anchor, to: candidate).day ?? 0
    let source = cal.dateComponents([.year, .month, .day, .weekday, .weekdayOrdinal], from: anchor)
    let target = cal.dateComponents([.year, .month, .day, .weekday, .weekdayOrdinal], from: candidate)
    switch frequency {
    case .daily:
      return distance % interval == 0
    case .weekly:
      let initialWeekday = source.weekday ?? 1
      let anchorOffset = (initialWeekday + 5) % 7
      let selected = weekdays.isEmpty ? [initialWeekday] : Array(weekdays)
      return ((distance + anchorOffset) / 7) % interval == 0 && selected.contains(target.weekday ?? 1)
    case .monthly:
      let months = ((target.year ?? 0) - (source.year ?? 0)) * 12 + (target.month ?? 0) - (source.month ?? 0)
      return months % interval == 0 && target.weekday == source.weekday && target.weekdayOrdinal == source.weekdayOrdinal
    case .yearly:
      return ((target.year ?? 0) - (source.year ?? 0)) % interval == 0
        && target.month == source.month && target.day == source.day
    }
  }
}

enum CalendarWallTime {
  static func validZone(_ id: String) -> TimeZone? {
    guard id == "UTC" || TimeZone.knownTimeZoneIdentifiers.contains(id) else { return nil }
    return TimeZone(identifier: id)
  }

  static func instant(_ day: Date, minute: Int, in zone: TimeZone) -> Date? {
    guard (0..<1440).contains(minute) else { return nil }
    let parts = Days.calendar.dateComponents([.year, .month, .day], from: day)
    var cal = Calendar(identifier: .gregorian)
    cal.timeZone = zone
    var noon = parts
    noon.hour = 12
    guard let midday = cal.date(from: noon) else { return nil }
    let lower = cal.startOfDay(for: midday).addingTimeInterval(-1)
    guard let exact = cal.nextDate(after: lower,
      matching: DateComponents(hour: minute / 60, minute: minute % 60, second: 0),
      matchingPolicy: .strict, repeatedTimePolicy: .first, direction: .forward)
    else { return nil }
    let result = cal.dateComponents([.year, .month, .day, .hour, .minute], from: exact)
    guard result.year == parts.year, result.month == parts.month, result.day == parts.day,
      result.hour == minute / 60, result.minute == minute % 60 else { return nil }
    return exact
  }

  static func projection(_ actual: Date, in zone: TimeZone) -> (day: Date, minute: Int)? {
    var local = Calendar(identifier: .gregorian)
    local.timeZone = zone
    let date = local.dateComponents([.year, .month, .day], from: actual)
    guard let day = Days.calendar.date(from: date), Days.date(Days.key(day)) != nil else { return nil }
    let clock = local.dateComponents([.hour, .minute], from: actual)
    return (day, (clock.hour ?? 0) * 60 + (clock.minute ?? 0))
  }
}

enum CalendarOccurrence {
  static func anchor(_ event: PlanEvent, viewingZone: TimeZone = .current) -> [PlanEvent] {
    guard let base = Days.date(event.day) else { return [] }
    return display(event, date: base, locked: event.timeZoneID.flatMap(CalendarWallTime.validZone),
                   viewingZone: viewingZone)
  }

  /// Source ids remain intact for editing and exporting the original series.
  /// Only transient copies carry occurrenceToken, and checked() rejects them on write.
  static func visible(_ saved: [PlanEvent], start: Date, end: Date, viewingZone: TimeZone = .current,
                      keepFutureOneOffs: Bool = false) -> [PlanEvent] {
    guard end >= start else { return [] }
    var output: [PlanEvent] = []
    let cal = Days.calendar
    let zoneLookbehind = cal.date(byAdding: .day, value: -2, to: start) ?? start
    let zoneLookahead = cal.date(byAdding: .day, value: 2, to: end) ?? end
    for event in saved {
      guard let base = Days.date(event.day) else { continue }
      let locked = event.timeZoneID.flatMap(CalendarWallTime.validZone)
      let includeOutsideEnd = keepFutureOneOffs && event.repeatRule == nil
      let startBound = locked == nil ? start : zoneLookbehind
      let endBound = locked == nil ? end : zoneLookahead
      let canDisplay: (Date) -> Bool = { $0 >= start && (includeOutsideEnd || $0 <= end) }
      if let rule = event.repeatRule {
        let last = min(endBound, rule.until.flatMap { Days.date($0) } ?? endBound)
        var cursor = rule.count != nil ? base : max(base, startBound)
        var used = 0
        while cursor <= last && (rule.count.map { used < $0 } ?? true) {
          if rule.matches(cursor, anchor: base) {
            // Recurrence count is a property of source dates, never of how a viewer's clock
            // slices that instant (including a day beyond the supported display rectangle).
            if (locked.map { actualSpan(event, date: cursor, locked: $0) != nil } ?? true) {
              used += 1
              if cursor >= startBound {
                let occurrences = display(event, date: cursor, locked: locked, viewingZone: viewingZone)
                output += occurrences.filter { Days.date($0.day).map(canDisplay) ?? false }
              }
            }
          }
          guard let next = cal.date(byAdding: .day, value: 1, to: cursor), next > cursor else { break }
          cursor = next
        }
      } else if base >= startBound && (includeOutsideEnd || base <= endBound) {
        output += display(event, date: base, locked: locked, viewingZone: viewingZone)
          .filter { Days.date($0.day).map(canDisplay) ?? false }
      }
    }
    return output.sorted { a, b in
      (a.day, a.start ?? -1, a.title.lowercased(), a.renderID) <
        (b.day, b.start ?? -1, b.title.lowercased(), b.renderID)
    }
  }

  private static func actualSpan(_ event: PlanEvent, date: Date, locked: TimeZone) -> (Date, Date)? {
    guard let start = event.start, let end = event.end,
          let actualStart = CalendarWallTime.instant(date, minute: start, in: locked),
          let actualEnd = CalendarWallTime.instant(date, minute: end, in: locked), actualEnd > actualStart
    else { return nil }
    return (actualStart, actualEnd)
  }

  private static func display(_ event: PlanEvent, date: Date, locked: TimeZone?, viewingZone: TimeZone) -> [PlanEvent] {
    let anchor = Days.key(date)
    var item = event
    item.day = anchor
    if event.repeatRule != nil || locked != nil { item.occurrenceToken = anchor }
    guard let locked else { return [item] }
    guard let (actualStart, actualEnd) = actualSpan(event, date: date, locked: locked) else { return [] }

    // A single nominal clock range can be backwards during a repeated hour. Split
    // instants at local day boundaries and offset changes, then draw each monotonic
    // portion. Real source records and identifiers are never rewritten.
    var viewer = Calendar(identifier: .gregorian)
    viewer.timeZone = viewingZone
    var cursor = actualStart
    var parts: [PlanEvent] = []
    while cursor < actualEnd {
      guard let dayInterval = viewer.dateInterval(of: .day, for: cursor) else { break }
      var boundary = min(actualEnd, dayInterval.end)
      if let offsetChange = viewingZone.nextDaylightSavingTimeTransition(after: cursor),
         offsetChange > cursor, offsetChange < boundary {
        boundary = offsetChange
      }
      guard boundary > cursor else { break }
      let offset = viewingZone.secondsFromGMT(for: cursor)
      if let local = CalendarWallTime.projection(cursor, in: viewingZone) {
        var part = item
        let elapsed = boundary.timeIntervalSince(cursor) / 60
        let endMinute = min(1440, max(local.minute + 1, local.minute + Int(ceil(elapsed))))
        part.day = Days.key(local.day)
        part.start = local.minute
        part.end = endMinute
        part.occurrenceToken = anchor + "-" + String(parts.count)
        part.projection = CalendarDisplayFragment(sourceDay: anchor, index: parts.count, count: 0,
                                                 elapsedMinutes: max(1, Int(elapsed.rounded())), actualStart: cursor, actualEnd: boundary, utcOffsetSeconds: offset)
        parts.append(part)
      }
      cursor = boundary
    }
    let count = parts.count
    for index in parts.indices { parts[index].projection?.count = count }
    return parts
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
    return try Self.decode(data)
  }
  static func decode(_ data: Data) throws -> [PlanEvent] {
    let doc = try JSONDecoder().decode(Envelope.self, from: data)
    guard doc.version == 1, Set(doc.events.map(\.id)).count == doc.events.count else {
      throw Problem("Unsupported or damaged calendar.")
    }
    return try doc.events.map { try $0.checked() }.sorted(by: PlanEvent.ordered)
  }
  static func encode(_ entries: [PlanEvent]) throws -> Data {
    let checked = try entries.map { try $0.checked() }
    guard Set(checked.map(\.id)).count == checked.count else {
      throw Problem("Duplicate event identifier.")
    }
    return try JSONEncoder().encode(Envelope(version: 1, events: checked))
  }
  func write(_ entries: [PlanEvent]) throws {
    let bytes = try Self.encode(entries)
    var directory = url.deletingLastPathComponent()
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    #if os(iOS)
      var values = URLResourceValues()
      values.isExcludedFromBackup = true
      try directory.setResourceValues(values)
    #endif
    #if os(iOS)
      try bytes.write(to: url, options: [.atomic, .completeFileProtection])
    #else
      try bytes.write(to: url, options: .atomic)
    #endif
  }
}

/// App-private event-only snapshots. The first committed point for a UTC day is immutable.
struct CalendarDailyBackups {
  struct Point: Identifiable, Equatable {
    let day: String
    let byteCount: Int64
    var id: String { day }
  }

  static let retention = 12
  let folder: URL

  private func file(for day: String) throws -> URL {
    guard let date = Days.date(day), Days.key(date) == day else {
      throw Problem("Choose a valid automatic backup date.")
    }
    return folder.appendingPathComponent("daily-" + day + ".json", isDirectory: false)
  }

  func points() throws -> [Point] {
    let manager = FileManager.default
    guard manager.fileExists(atPath: folder.path) else { return [] }
    let keys: Set<URLResourceKey> = [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey]
    let contents = try manager.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys),
                                                   options: [.skipsHiddenFiles])
    return try contents.compactMap { url -> Point? in
      let name = url.lastPathComponent
      guard name.hasPrefix("daily-"), name.hasSuffix(".json") else { return nil }
      let day = String(name.dropFirst(6).dropLast(5))
      guard let canonical = try? file(for: day), canonical.lastPathComponent == name else { return nil }
      let metadata = try url.resourceValues(forKeys: keys)
      guard metadata.isRegularFile == true, metadata.isSymbolicLink != true else { return nil }
      return Point(day: day, byteCount: Int64(metadata.fileSize ?? 0))
    }.sorted { $0.day > $1.day }
  }

  func read(_ day: String) throws -> [PlanEvent] {
    // Unlike EventFile.read(), a missing known snapshot is not an empty event file.
    guard try points().contains(where: { $0.day == day }) else { throw Problem("The selected automatic backup is missing.") }
    return try EventFile.decode(Data(contentsOf: file(for: day)))
  }

  /// A successful new point is published by a same-folder non-replacing move.
  /// Retention only removes older known automatic points after a valid point is committed.
  func record(_ events: [PlanEvent], at instant: Date = Date()) throws -> [Point] {
    let day = Days.key(instant)
    let target = try file(for: day)
    let manager = FileManager.default
    let previous = try points()
    if previous.contains(where: { $0.day == day }) {
      _ = try read(day)
    } else {
      if let latest = previous.first, latest.day > day {
        throw Problem("Device date is earlier than the newest automatic backup. No backup was replaced.")
      }
      let pending = folder.appendingPathComponent(".pending-" + UUID().uuidString + ".json")
      // EventFile supplies atomic protected writes and excludes this app-private directory from OS backup.
      defer { try? manager.removeItem(at: pending) }
      try EventFile(url: pending).write(events)
      try manager.moveItem(at: pending, to: target)
    }
    // Clean only app-generated abandoned staging filenames (a process could have stopped before the move).
    for child in try manager.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil, options: []) {
      let name = child.lastPathComponent
      if name.hasPrefix(".pending-"), name.hasSuffix(".json"),
         UUID(uuidString: String(name.dropFirst(9).dropLast(5))) != nil {
        try manager.removeItem(at: child)
      }
    }
    let committed = try points()
    for old in committed.dropFirst(Self.retention) { try manager.removeItem(at: file(for: old.day)) }
    return try points()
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
enum CalendarEventText: String, CaseIterable, Codable {
  case system, larger
  var label: String { self == .system ? "System text size" : "Larger event titles" }
  var multiplier: Double { self == .system ? 1 : 1.16 }
}

enum CalendarMonthDensity: String, CaseIterable, Codable {
  case standard, spacious
  var label: String { self == .standard ? "Standard" : "Spacious" }
  var rowScale: Double { self == .standard ? 1 : 1.24 }
}

enum CalendarAccentTheme: String, CaseIterable, Codable {
  case cobalt, forest, plum
  var label: String {
    switch self {
    case .cobalt: return "Cobalt & Soft Tones"
    case .forest: return "Forest"
    case .plum: return "Plum"
    }
  }
}

struct CalendarPreferences: Codable, Equatable {
  // Optional Codable fields preserve version-1 files that predate these controls.
  var localNotices: CalendarLocalNoticePreferences? = nil
  var defaultTimeZoneID: String? = nil
  var availableDefaultTimeZoneID: String? {
    defaultTimeZoneID.flatMap { CalendarWallTime.validZone($0) == nil ? nil : $0 }
  }
  // Preserve explicit saved records and clicked local timeline slots. A blank timed
  // draft alone inherits the user's named zone; local Quick Add remains local.
  func zoneForNewDraft(seed: PlanEvent?, fromTimelineSlot: Bool, isTemplate: Bool) -> String? {
    if let seed { return seed.timeZoneID }
    return fromTimelineSlot || isTemplate ? nil : availableDefaultTimeZoneID
  }
  var eventText: CalendarEventText? = nil
  var monthDensity: CalendarMonthDensity? = nil
  var accentTheme: CalendarAccentTheme? = nil
  var visibleEventText: CalendarEventText { eventText ?? .system }
  var visibleMonthDensity: CalendarMonthDensity { monthDensity ?? .standard }
  var visibleAccentTheme: CalendarAccentTheme { accentTheme ?? .cobalt }
  var duration = 60
  var calendarKey = CalendarCategory.general.rawValue
  var theme = "system"
  var mondayFirst = false
  var twelveHour = false
  var showWeekNumbers: Bool? = nil
  var conflictWarnings: Bool? = nil
  var preferredMaps: String? = nil
  var preferredVideo: String? = nil
  var suggestSavedLocations: Bool? = nil
  var enableLocationLinks: Bool? = nil
  // Missing in existing v1 workspaces: automatic event snapshots are off by default.
  var automaticEventBackups: Bool? = nil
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
    if let notices = preferences.localNotices { _ = try notices.checked() }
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
    let zones = Dictionary(grouping: events.filter { $0.repeatRule != nil && $0.timeZoneID != nil }) { $0.timeZoneID! }
    let definitions = try zones.keys.sorted().flatMap { key -> [String] in
      guard let zone = CalendarWallTime.validZone(key) else { throw Problem("Unsupported time zone.") }
      let earliest = zones[key, default: []].compactMap { Days.date($0.day) }.min() ?? Days.today
      return zoneDefinition(key, zone: zone, earliest: earliest)
    }
    let components = try events.flatMap {
      try lines(for: $0, includeNotes: includeNotes, includeDetails: includeDetails, exportedAt: exportedAt)
    }
    return Data((header + definitions + components + ["END:VCALENDAR"]).map(fold).joined().utf8)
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
      if let key = e.timeZoneID, let zone = CalendarWallTime.validZone(key), let date = Days.date(e.day),
        let actualStart = CalendarWallTime.instant(date, minute: start, in: zone),
        let actualEnd = CalendarWallTime.instant(date, minute: end, in: zone)
      {
        if e.repeatRule == nil {
          lines += ["DTSTART:" + timestamp.string(from: actualStart), "DTEND:" + timestamp.string(from: actualEnd)]
        } else {
          lines += ["DTSTART;TZID=" + key + ":" + localTime(day, start),
                    "DTEND;TZID=" + key + ":" + localTime(day, end)]
        }
      } else {
        lines += ["DTSTART:" + localTime(day, start), "DTEND:" + localTime(day, end)]
      }
    } else {
      guard let date = Days.date(e.day),
        let next = Days.calendar.date(byAdding: .day, value: 1, to: date)
      else { throw Problem("Could not export the event date.") }
      let nextDay = Days.key(next).replacingOccurrences(of: "-", with: "")
      lines += ["DTSTART;VALUE=DATE:" + day, "DTEND;VALUE=DATE:" + nextDay]
    }
    if let rule = e.repeatRule { lines.append(try exportRule(rule, event: e, timestamp: timestamp)) }
    lines.append("SUMMARY:" + escape(e.title))
    if includeNotes && !e.notes.isEmpty { lines.append("DESCRIPTION:" + escape(e.notes)) }
    if includeDetails {
      if let location = e.location, !location.isEmpty { lines.append("LOCATION:" + escape(location)) }
      if let raw = e.url, let url = URL(string: raw), !raw.isEmpty { lines.append("URL:" + url.absoluteString) }
    }
    return lines + ["END:VEVENT"]
  }

  private static func exportRule(_ rule: EventRepeatRule, event: PlanEvent, timestamp: DateFormatter) throws -> String {
    var settings = ["FREQ=" + rule.frequency.rawValue.uppercased()]
    if rule.interval > 1 { settings.append("INTERVAL=" + String(rule.interval)) }
    let names = ["SU", "MO", "TU", "WE", "TH", "FR", "SA"]
    if let base = Days.date(event.day) {
      let weekday = Days.calendar.component(.weekday, from: base)
      if rule.frequency == .weekly {
        let days = rule.weekdays.isEmpty ? [weekday] : rule.weekdays.sorted()
        settings += ["BYDAY=" + days.map { names[$0 - 1] }.joined(separator: ","), "WKST=MO"]
      } else if rule.frequency == .monthly {
        settings.append("BYDAY=" + String(Days.calendar.component(.weekdayOrdinal, from: base)) + names[weekday - 1])
      }
    }
    if let count = rule.count { settings.append("COUNT=" + String(count)) }
    if let until = rule.until {
      let compact = until.replacingOccurrences(of: "-", with: "")
      if event.start == nil { settings.append("UNTIL=" + compact) }
      else if let key = event.timeZoneID, let zone = CalendarWallTime.validZone(key),
              let date = Days.date(until), let instant = CalendarWallTime.instant(date, minute: 1439, in: zone) {
        settings.append("UNTIL=" + timestamp.string(from: instant.addingTimeInterval(59)))
      } else if event.timeZoneID == nil { settings.append("UNTIL=" + compact + "T235959") }
      else { throw Problem("The selected end date cannot be exported in that time zone.") }
    }
    return "RRULE:" + settings.joined(separator: ";")
  }

  private static func zoneDefinition(_ id: String, zone: TimeZone, earliest: Date) -> [String] {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.calendar = Days.calendar
    formatter.timeZone = Days.utc
    formatter.dateFormat = "yyyyMMdd'T'HHmmss"
    func offset(_ seconds: Int) -> String {
      let magnitude = abs(seconds)
      let basic = (seconds < 0 ? "-" : "+") + String(format: "%02d%02d", magnitude / 3600, magnitude / 60 % 60)
      return magnitude % 60 == 0 ? basic : basic + String(format: "%02d", magnitude % 60)
    }
    func boundary(_ name: String, _ instant: Date, _ from: Int, _ to: Int) -> [String] {
      ["BEGIN:" + name, "DTSTART:" + formatter.string(from: instant.addingTimeInterval(Double(from))),
       "TZOFFSETFROM:" + offset(from), "TZOFFSETTO:" + offset(to), "END:" + name]
    }
    let begin = earliest.addingTimeInterval(-370 * 86400)
    let limit = Days.calendar.date(byAdding: .year, value: 1, to: Days.date("2100-12-31")!)!
    var cursor = begin
    let initial = zone.secondsFromGMT(for: begin)
    var out = ["BEGIN:VTIMEZONE", "TZID:" + id]
    out += boundary(zone.isDaylightSavingTime(for: begin) ? "DAYLIGHT" : "STANDARD", begin, initial, initial)
    for _ in 0..<450 {
      guard let step = zone.nextDaylightSavingTimeTransition(after: cursor), step < limit else { break }
      let from = zone.secondsFromGMT(for: step.addingTimeInterval(-1))
      let to = zone.secondsFromGMT(for: step.addingTimeInterval(1))
      if from != to {
        let nextName = zone.isDaylightSavingTime(for: step.addingTimeInterval(1)) ? "DAYLIGHT" : "STANDARD"
        out += boundary(nextName, step, from, to)
      }
      cursor = step.addingTimeInterval(1)
    }
    return out + ["END:VTIMEZONE"]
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

struct CalendarConflict: Equatable {
  let event: PlanEvent
  let overlap: Int
  var ambiguousClockProjection: Bool = false
}

enum CalendarAvailability {
  private struct TimedOccurrence {
    var event: PlanEvent
    var start: Date
    var end: Date
  }

  private static func zone(_ event: PlanEvent, floatingZone: TimeZone) -> TimeZone? {
    if let identifier = event.timeZoneID { return CalendarWallTime.validZone(identifier) }
    return floatingZone
  }

  private static func interval(_ event: PlanEvent, day: Date, zone: TimeZone) -> (Date, Date)? {
    guard let start = event.start, let end = event.end, end > start,
          let lo = CalendarWallTime.instant(day, minute: start, in: zone),
          let hi = CalendarWallTime.instant(day, minute: end, in: zone), hi > lo
    else { return nil }
    return (lo, hi)
  }

  // Expand source dates within two days of the draft's civil date (the outer bound
  // covers time-zone differences and a same-day timed event). Compare actual instants,
  // not wall-clock numbers projected into the draft's zone. A floating appointment
  // is interpreted in the viewer's local zone, even when the draft is locked elsewhere.
  private static func busy(_ event: PlanEvent, among saved: [PlanEvent],
                           floatingZone: TimeZone) -> [TimedOccurrence] {
    guard let day = Days.date(event.day),
          let lower = Days.calendar.date(byAdding: .day, value: -2, to: day),
          let upper = Days.calendar.date(byAdding: .day, value: 2, to: day) else { return [] }
    var result: [TimedOccurrence] = []
    for saved in saved where saved.id != event.id {
      guard let base = Days.date(saved.day), let zone = zone(saved, floatingZone: floatingZone),
            saved.start != nil, saved.end != nil else { continue }
      func add(_ date: Date, _ span: (Date, Date)) {
        var copy = saved
        copy.day = Days.key(date)
        copy.occurrenceToken = Days.key(date)
        result.append(TimedOccurrence(event: copy, start: span.0, end: span.1))
      }
      if let rule = saved.repeatRule {
        let last = min(upper, rule.until.flatMap(Days.date) ?? upper)
        var cursor = rule.count == nil ? max(lower, base) : base
        var used = 0
        while cursor <= last && (rule.count.map { used < $0 } ?? true) {
          if rule.matches(cursor, anchor: base) {
            let span = interval(saved, day: cursor, zone: zone)
            // Floating recurring records retain their civil-date schedule; a local
            // gap has no comparable instant but does not alter their stored count.
            if span != nil || saved.timeZoneID == nil { used += 1 }
            if cursor >= lower, let span { add(cursor, span) }
          }
          guard let next = Days.calendar.date(byAdding: .day, value: 1, to: cursor), next > cursor else { break }
          cursor = next
        }
      } else if base >= lower && base <= upper, let span = interval(saved, day: base, zone: zone) {
        add(base, span)
      }
    }
    return result.sorted {
      ($0.start, $0.end, $0.event.renderID) < ($1.start, $1.end, $1.event.renderID)
    }
  }

  static func conflicts(_ event: PlanEvent, among saved: [PlanEvent],
                        viewingZone: TimeZone = .current) -> [CalendarConflict] {
    guard let day = Days.date(event.day), let draftZone = zone(event, floatingZone: viewingZone),
          let span = interval(event, day: day, zone: draftZone) else { return [] }
    return busy(event, among: saved, floatingZone: viewingZone).compactMap { prior in
      let lower = max(span.0, prior.start)
      let upper = min(span.1, prior.end)
      guard upper > lower else { return nil }
      let seconds = upper.timeIntervalSince(lower)
      let overlap = max(1, Int(ceil(seconds / 60)))
      var projected = prior.event
      let start = CalendarWallTime.projection(prior.start, in: draftZone)
      let end = CalendarWallTime.projection(prior.end, in: draftZone)
      let low = start.map { $0.day < day ? 0 : $0.minute }
      let high = end.map { $0.day > day ? 1440 : $0.minute }
      let ambiguous = low == nil || high == nil || (high ?? 0) <= (low ?? 0)
        || (draftZone.secondsFromGMT(for: prior.start) != draftZone.secondsFromGMT(for: prior.end))
        || (draftZone.secondsFromGMT(for: span.0) != draftZone.secondsFromGMT(for: span.1))
      if let low, let high, high > low {
        projected.day = event.day; projected.start = low; projected.end = high
      }
      return CalendarConflict(event: projected, overlap: overlap, ambiguousClockProjection: ambiguous)
    }
  }

  static func nextStart(for event: PlanEvent, among saved: [PlanEvent], atOrAfter minimum: Int,
                        viewingZone: TimeZone = .current) -> Int? {
    guard let start = event.start, let end = event.end, end > start, minimum >= 0,
          let day = Days.date(event.day), let draftZone = zone(event, floatingZone: viewingZone),
          minimum < 1440 else { return nil }
    let duration = end - start
    guard duration < 1440, minimum + duration < 1440 else { return nil }
    let occupied = busy(event, among: saved, floatingZone: viewingZone)
    // Search the actual civil minutes rather than stopping at the first invalid DST gap.
    for candidate in minimum..<(1440 - duration) {
      var proposed = event
      proposed.start = candidate; proposed.end = candidate + duration
      guard let span = interval(proposed, day: day, zone: draftZone) else { continue }
      if !occupied.contains(where: { $0.start < span.1 && span.0 < $0.end }) {
        return candidate
      }
    }
    return nil
  }
}

enum LocalQuickAdd {
  private static let labels = ["sun(?:day)?","mon(?:day)?","tue(?:sday)?","wed(?:nesday)?",
                               "thu(?:rsday)?","fri(?:day)?","sat(?:urday)?"]
  static func parse(_ input: String, today: Date, on selectedDate: Date, defaultDuration: Int,
                    defaultCategory: CalendarCategory, defaultCalendar: UUID? = nil) throws -> PlanEvent {
    var text = input.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !text.isEmpty, text.utf16.count <= 600 else { throw Problem("Enter a short event description up to 600 characters.") }
    var date = selectedDate
    var category = defaultCategory
    var calendar = defaultCalendar
    if let m = take(#"(?:^|\s)[#/]([a-z]+)\b"#, in: &text) {
      guard let parsed = CalendarCategory(rawValue: m[1].lowercased()) else {
        throw Problem("Use #work, #personal, #focus or #general.")
      }
      category = parsed; calendar = nil
    }
    guard first(#"(?:^|\s)[#/](?:work|personal|focus|general)\b"#, in: text) == nil
    else { throw Problem("Choose one calendar tag.") }

    let link = take(#"\bhttps?://[^\s]+"#, in: &text)?.first
    let allDay = take(#"\ball[- ]day\b"#, in: &text) != nil
    let allDays = labels.joined(separator: "|")
    let weeklyPattern = "\\bevery\\s+((?:" + allDays + ")(?:\\s*,\\s*(?:" + allDays + "))*)\\b"
    var repeatRule: EventRepeatRule?
    if let matched = take(weeklyPattern, in: &text) {
      let tokens = matched[1].split(separator: ",").map { String($0).trimmingCharacters(in: .whitespaces) }
      let weekdays = Set(tokens.compactMap(Self.weekday))
      if !weekdays.isEmpty { repeatRule = EventRepeatRule(frequency: .weekly, weekdays: weekdays) }
    } else if take(#"\b(?:every day|daily)\b"#, in: &text) != nil {
      repeatRule = EventRepeatRule(frequency: .daily)
    }

    let relative = take(#"\b(today|tomorrow)\b"#, in: &text)?.last
    let nextWeekday = take("\\bnext\\s+(" + allDays + ")\\b", in: &text)?.last
    let monthPattern = #"\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:\s*,?\s+(\d{4}))?\b"#
    let explicit = take(monthPattern, in: &text)
    guard [relative != nil, nextWeekday != nil, explicit != nil].filter({ $0 }).count < 2
    else { throw Problem("Use one date phrase.") }
    let cal = Days.calendar
    if let relative {
      date = cal.date(byAdding: .day, value: relative.lowercased() == "tomorrow" ? 1 : 0, to: today) ?? today
    } else if let nextWeekday, let wanted = weekday(nextWeekday) {
      let difference = (wanted - cal.component(.weekday, from: today) + 7) % 7
      date = cal.date(byAdding: .day, value: difference == 0 ? 7 : difference, to: today) ?? today
    } else if let explicit {
      let names = ["jan","feb","mar","apr","may","jun","jul","aug","sep","oct","nov","dec"]
      let baseYear = cal.component(.year, from: today)
      guard let i = names.firstIndex(of: String(explicit[1].prefix(3)).lowercased()), let day = Int(explicit[2])
      else { throw Problem("Choose a real date.") }
      let year = Int(explicit[3]) ?? baseYear
      func make(_ y: Int) -> Date? { Days.date(String(format: "%04d-%02d-%02d", y, i+1, day)) }
      guard let explicitDate = make(year) else { throw Problem("Choose a real date.") }
      if explicit[3].isEmpty && explicitDate < today { date = make(year + 1) ?? explicitDate }
      else { date = explicitDate }
    }
    if let rule = repeatRule, rule.frequency == .weekly {
      let basis = (relative == nil && nextWeekday == nil && explicit == nil) ? today : date
      guard let first = (0..<7).compactMap({ cal.date(byAdding: .day, value: $0, to: basis) })
        .first(where: { rule.weekdays.contains(cal.component(.weekday, from: $0)) })
      else { throw Problem("Choose a weekday for the series.") }
      date = first
    }

    let token = #"\d{1,2}(?::\d{2})?\s*(?:am|pm)?"#
    let range = take("\\b(?:at\\s+)?(" + token + ")\\s*(?:to|[-–])\\s*(" + token + ")\\b", in: &text)
    let timed = range == nil ? take(#"\b(?:at\s+)?((?:\d{1,2}:\d{2}\s*(?:am|pm)?|\d{1,2}\s*(?:am|pm)))\b"#, in: &text) : nil
    guard !allDay || (range == nil && timed == nil) else { throw Problem("Remove the clock time for an all-day event.") }
    var start: Int?
    var end: Int?
    if let range {
      start = clock(range[1], fallback: meridiem(range[2]))
      end = clock(range[2], fallback: meridiem(range[1]))
      guard let start, let end, end > start else { throw Problem("Use start and end times on the same day, with AM/PM where needed.") }
    } else if let timed {
      guard let chosen = clock(timed[1], fallback: nil), chosen + defaultDuration < 1440
      else { throw Problem("Choose a valid time that ends before midnight.") }
      start = chosen; end = chosen + defaultDuration
    }

    var location: String?
    if let place = take(#"\s+at\s+(.+)$"#, in: &text) {
      location = place[1].trimmingCharacters(in: .whitespacesAndNewlines)
      if first(#"^\d{1,2}(?:\s|$)"#, in: location ?? "") != nil && start == nil {
        throw Problem("Use AM/PM or 24-hour HH:mm for a clock time.")
      }
    }
    let pieces = text.split(whereSeparator: \.isWhitespace)
    let title = pieces.joined(separator: " ").trimmingCharacters(in: CharacterSet(charactersIn: " ,;–"))
    guard let validDay = Days.date(Days.key(date)) else { throw Problem("Choose a date from 1900 through 2100.") }
    return try PlanEvent(id: UUID(), title: title, day: Days.key(validDay), start: start, end: end, notes: "",
                         repeatRule: repeatRule, category: category == .general ? nil : category,
                         calendarID: calendar, location: location, url: link).checked()
  }

  private static func first(_ pattern: String, in text: String) -> (full: Range<String.Index>, values: [String])? {
    guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]),
          let match = regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
          let full = Range(match.range, in: text) else { return nil }
    let values = (0..<match.numberOfRanges).map { i in Range(match.range(at: i), in: text).map { String(text[$0]) } ?? "" }
    return (full, values)
  }
  private static func take(_ pattern: String, in text: inout String) -> [String]? {
    guard let match = first(pattern, in: text) else { return nil }
    text.replaceSubrange(match.full, with: " ")
    return match.values
  }
  private static func weekday(_ token: String) -> Int? {
    ["sun","mon","tue","wed","thu","fri","sat"].firstIndex(of: String(token.prefix(3)).lowercased()).map { $0 + 1 }
  }
  private static func meridiem(_ token: String) -> String? {
    let unit = token.lowercased().trimmingCharacters(in: .whitespaces)
    if unit.hasSuffix("am") { return "am" }
    if unit.hasSuffix("pm") { return "pm" }
    return nil
  }
  private static func clock(_ raw: String, fallback: String?) -> Int? {
    let token = raw.lowercased().replacingOccurrences(of: " ", with: "")
    let explicit = meridiem(token)
    let time = explicit == nil ? token : String(token.dropLast(2))
    let parts = time.split(separator: ":", omittingEmptySubsequences: false)
    guard parts.count == 1 || parts.count == 2, let hour = Int(parts[0]) else { return nil }
    let minute = parts.count == 1 ? 0 : (Int(parts[1]) ?? -1)
    guard (0..<60).contains(minute) else { return nil }
    if let unit = explicit ?? (parts.count == 1 ? fallback : nil) {
      guard (1...12).contains(hour) else { return nil }
      return (hour % 12 + (unit == "pm" ? 12 : 0)) * 60 + minute
    }
    guard parts.count == 2, (0..<24).contains(hour) else { return nil }
    return hour * 60 + minute
  }
}
