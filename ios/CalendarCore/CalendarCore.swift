import Foundation
import CryptoKit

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
                      keepFutureOneOffs: Bool = false, keepFutureSeries: Bool = false) -> [PlanEvent] {
    let start = max(start, Days.date("1900-01-01")!)
    let end = min(end, Days.date("2100-12-31")!)
    guard end >= start else { return [] }
    var output: [PlanEvent] = []
    let cal = Days.calendar
    let firstSupported = Days.date("1900-01-01")!
    let lastSupported = Days.date("2100-12-31")!
    let zoneLookbehind = max(firstSupported, cal.date(byAdding: .day, value: -2, to: start) ?? start)
    let zoneLookahead = min(lastSupported, cal.date(byAdding: .day, value: 2, to: end) ?? end)
    for event in saved {
      guard let base = Days.date(event.day) else { continue }
      let locked = event.timeZoneID.flatMap(CalendarWallTime.validZone)
      let includeOutsideEnd = keepFutureOneOffs && event.repeatRule == nil
      let startBound = locked == nil ? start : zoneLookbehind
      let endBound = locked == nil ? end : zoneLookahead
      let canDisplay: (Date) -> Bool = { $0 >= start && (includeOutsideEnd || $0 <= end) }
      if let rule = event.repeatRule {
        // Beyond the ordinary display horizon, retain only the next real
        // occurrence when the series otherwise has no visible rows.
        let searchEnd = keepFutureSeries ? lastSupported : endBound
        let last = min(searchEnd, rule.until.flatMap { Days.date($0) } ?? searchEnd)
        var cursor = rule.count != nil ? base : max(base, startBound)
        var used = 0
        var hasVisible = false
        while cursor <= last && (rule.count.map { used < $0 } ?? true) {
          if rule.matches(cursor, anchor: base) {
            // Recurrence count is a property of source dates, never of how a viewer's clock
            // slices that instant (including a day beyond the supported display rectangle).
            if (locked.map { actualSpan(event, date: cursor, locked: $0) != nil } ?? true) {
              used += 1
              if cursor >= startBound {
                let occurrences = display(event, date: cursor, locked: locked, viewingZone: viewingZone)
                let visible = occurrences.filter { Days.date($0.day).map(canDisplay) ?? false }
                if !visible.isEmpty { hasVisible = true; output += visible }
                if keepFutureSeries && !hasVisible {
                  let future = occurrences.filter { item in
                    Days.date(item.day).map { $0 > end } ?? false
                  }
                  if !future.isEmpty { output += future; break }
                }
              }
            }
          }
          if hasVisible && cursor >= endBound { break }
          // A yearly rule can match only the anchor month/day. Skip directly
          // between its anniversaries without walking decades of civil days.
          if rule.frequency == .yearly {
            let origin = cal.dateComponents([.year, .month, .day], from: base)
            let currentYear = cal.component(.year, from: cursor)
            let anchorYear = origin.year!
            let yearOffset = currentYear - anchorYear
            let year = anchorYear + (yearOffset / rule.interval + 1) * rule.interval
            // If this year's anniversary is still ahead, inspect it first.
            let firstYear = yearOffset % rule.interval == 0 ? currentYear : year
            var candidateYear = firstYear
            var candidate: Date?
            while candidateYear <= 2100 {
              let key = String(format: "%04d-%02d-%02d", candidateYear, origin.month!, origin.day!)
              if let date = Days.date(key), date > cursor { candidate = date; break }
              candidateYear += rule.interval
            }
            guard let next = candidate else { break }
            cursor = next
          } else {
            guard let next = cal.date(byAdding: .day, value: 1, to: cursor), next > cursor else { break }
            cursor = next
          }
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
      where error.domain == NSCocoaErrorDomain && [NSFileReadNoSuchFileError, NSFileNoSuchFileError].contains(error.code)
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

/// Event-only exchange never recreates deleted workspace calendars. Preserve
/// event content and fall back to the event's saved built-in category.
enum CalendarEventRecovery {
  static func remap(_ entries: [PlanEvent], allowedCalendars: Set<UUID>) -> [PlanEvent] {
    entries.map { event in
      var copy = event
      if let id = copy.calendarID, !allowedCalendars.contains(id) { copy.calendarID = nil }
      return copy
    }
  }

  static func newEntries(_ entries: [PlanEvent], existing: [PlanEvent], allowedCalendars: Set<UUID>) -> [PlanEvent] {
    let existingIDs = Set(existing.map(\.id))
    return remap(entries.filter { !existingIDs.contains($0.id) }, allowedCalendars: allowedCalendars)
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
  // draft inherits the user's named zone; typed Quick Add uses the same default.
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
      where error.domain == NSCocoaErrorDomain && [NSFileReadNoSuchFileError, NSFileNoSuchFileError].contains(error.code)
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
    let zones = Dictionary(grouping: events.filter { requiresLocalZone($0) }) { $0.timeZoneID! }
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

  /// A one-off can use UTC only when both resulting UTC dates equal its
  /// authored date. Otherwise local TZID preserves the supported same-day
  /// shape for import as well as the actual event instants.
  fileprivate static func requiresLocalZone(_ event: PlanEvent) -> Bool {
    guard let key = event.timeZoneID, let zone = CalendarWallTime.validZone(key),
          let date = Days.date(event.day), let start = event.start, let end = event.end,
          let actualStart = CalendarWallTime.instant(date, minute: start, in: zone),
          let actualEnd = CalendarWallTime.instant(date, minute: end, in: zone) else { return false }
    return event.repeatRule != nil || Days.key(actualStart) != event.day || Days.key(actualEnd) != event.day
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
        if !requiresLocalZone(e) {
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

  fileprivate static func zoneDefinition(_ id: String, zone: TimeZone, earliest: Date) -> [String] {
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

/// Strict import of the local single-day subset. Parsing is pure and atomic:
/// no destination writes, permissions, account calls, or alarms.
enum CalendarICSImport {
  private struct Property {
    let value: String
    let parameters: [String: String]
  }
  private struct Stamp {
    let day: Date
    let minute: Int?
    let second: Int
    let zone: String?
  }

  private static func invalid(_ reason: String) -> Problem { Problem(reason) }

  private static func property(_ line: String) throws -> (String, Property) {
    guard let colon = line.firstIndex(of: ":") else { throw invalid("Invalid iCalendar line.") }
    let head = line[..<colon].split(separator: ";", omittingEmptySubsequences: false)
    guard let name = head.first, !name.isEmpty else { throw invalid("Invalid iCalendar property.") }
    var parameters: [String: String] = [:]
    for part in head.dropFirst() {
      let pieces = part.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
      guard pieces.count == 2, !pieces[0].isEmpty, !pieces[1].isEmpty else { throw invalid("Invalid calendar parameter.") }
      let key = pieces[0].uppercased()
      guard parameters[key] == nil else { throw invalid("Duplicate calendar parameter.") }
      let raw = String(pieces[1])
      parameters[key] = raw.hasPrefix("\"") && raw.hasSuffix("\"") ? String(raw.dropFirst().dropLast()) : raw
    }
    return (name.uppercased(), Property(value: String(line[line.index(after: colon)...]), parameters: parameters))
  }

  private static func stamp(_ prop: Property, allowSeconds: Bool = false, exclusiveEnd: Bool = false) throws -> Stamp {
    let v = prop.value
    guard prop.parameters.keys.allSatisfy({ ["VALUE", "TZID"].contains($0) }) else { throw invalid("Unsupported date parameter.") }
    let kind = prop.parameters["VALUE"]
    let explicitZone = prop.parameters["TZID"]
    let bytes = Array(v.utf8)
    func digits(_ range: Range<Int>) -> Int? {
      guard range.upperBound <= bytes.count, bytes[range].allSatisfy({ (48...57).contains($0) }) else { return nil }
      return Int(String(decoding: bytes[range], as: UTF8.self))
    }
    guard let y = digits(0..<4), let m = digits(4..<6), let d = digits(6..<8) else { throw invalid("Invalid calendar date.") }
    let dateKey = String(format: "%04d-%02d-%02d", y, m, d)
    let date = Days.date(dateKey) ?? (exclusiveEnd && v == "21010101"
      ? Days.date("2100-12-31").flatMap { Days.calendar.date(byAdding: .day, value: 1, to: $0) } : nil)
    guard let day = date else { throw invalid("Invalid calendar date.") }
    if bytes.count == 8 {
      guard explicitZone == nil, kind == nil || kind == "DATE" else { throw invalid("Invalid all-day date.") }
      return Stamp(day: day, minute: nil, second: 0, zone: nil)
    }
    guard kind == nil || kind == "DATE-TIME", bytes.count == 15 || (bytes.count == 16 && bytes.last == 90),
          bytes[8] == 84,
          let h = digits(9..<11), let m = digits(11..<13), let sec = digits(13..<15),
          h < 24, m < 60, sec < 60, allowSeconds || sec == 0 else { throw invalid("Calendar uses whole-minute event times.") }
    let utc = bytes.count == 16
    guard !utc || explicitZone == nil else { throw invalid("Conflicting event time zones.") }
    let zone = utc ? "UTC" : explicitZone
    if let zone, CalendarWallTime.validZone(zone) == nil { throw invalid("Unsupported event time zone.") }
    return Stamp(day: day, minute: h * 60 + m, second: sec, zone: zone)
  }

  private static func unescape(_ value: String) throws -> String {
    var out = ""; var escaped = false
    for c in value {
      if escaped {
        switch c {
        case "n", "N": out.append("\n")
        case "\\", ",", ";": out.append(c)
        default: throw invalid("Unsupported calendar text escape.")
        }
        escaped = false
      } else if c == "\\" { escaped = true }
      else { out.append(c) }
    }
    guard !escaped else { throw invalid("Incomplete calendar text escape.") }
    return out
  }

  /// Match Android's nameUUIDFromBytes with the same namespace prefix.
  private static func identifier(_ uid: String) -> UUID {
    if let uuid = UUID(uuidString: uid) { return uuid }
    var digest = Array(Insecure.MD5.hash(data: Data(("calendar-import:" + uid).utf8)))
    digest[6] = (digest[6] & 0x0f) | 0x30
    digest[8] = (digest[8] & 0x3f) | 0x80
    return UUID(uuid: (digest[0],digest[1],digest[2],digest[3],digest[4],digest[5],digest[6],digest[7],
                       digest[8],digest[9],digest[10],digest[11],digest[12],digest[13],digest[14],digest[15]))
  }

  private static func rule(_ value: String, start: Stamp) throws -> EventRepeatRule {
    var fields: [String: String] = [:]
    for item in value.split(separator: ";", omittingEmptySubsequences: false) {
      let parts = item.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
      guard parts.count == 2, !parts[1].isEmpty, fields[String(parts[0])] == nil else { throw invalid("Invalid repeat rule.") }
      fields[String(parts[0])] = String(parts[1])
    }
    guard fields.keys.allSatisfy({ ["FREQ","INTERVAL","COUNT","UNTIL","BYDAY","WKST"].contains($0) }),
          fields["WKST"] == nil || fields["WKST"] == "MO",
          let raw = fields["FREQ"], let frequency = RepeatFrequency(rawValue: raw.lowercased()) else {
      throw invalid("Unsupported repeat rule.")
    }
    var result = EventRepeatRule(frequency: frequency)
    if let value = fields["INTERVAL"] {
      guard let n = Int(value) else { throw invalid("Invalid repeat interval.") }; result.interval = n
    }
    if let value = fields["COUNT"] {
      guard let n = Int(value) else { throw invalid("Invalid repeat count.") }; result.count = n
    }
    let names = ["SU","MO","TU","WE","TH","FR","SA"]
    let weekday = Days.calendar.component(.weekday, from: start.day)
    if frequency == .monthly {
      // RFC monthly-without-BYDAY defaults to day of month, not ordinal weekday.
      let ordinal = Days.calendar.component(.weekdayOrdinal, from: start.day)
      guard fields["BYDAY"] == "\(ordinal)\(names[weekday - 1])" else { throw invalid("Unsupported monthly repeat position.") }
    } else if let byDay = fields["BYDAY"] {
      guard frequency == .weekly else { throw invalid("Unsupported repeat weekdays.") }
      let parts = byDay.split(separator: ",", omittingEmptySubsequences: false)
      for part in parts {
        guard let day = names.firstIndex(of: String(part)), result.weekdays.insert(day + 1).inserted else {
          throw invalid("Invalid repeat weekdays.")
        }
      }
    }
    if let until = fields["UNTIL"] {
      let end = try stamp(Property(value: until, parameters: [:]), allowSeconds: true)
      if start.minute == nil {
        guard end.minute == nil else { throw invalid("All-day rules require a date ending.") }
        result.until = Days.key(end.day)
      } else if let zone = start.zone {
        // RFC UNTIL is an inclusive instant. Keep the projected civil day when
        // the authored start is at/before that instant, otherwise exclude that
        // day. A nonexistent start has no occurrence to include.
        guard end.zone == "UTC", let minute = end.minute, let startMinute = start.minute,
              let basis = CalendarWallTime.validZone(zone),
              let instant = CalendarWallTime.instant(end.day, minute: minute, in: Days.utc),
              let wall = CalendarWallTime.projection(instant.addingTimeInterval(Double(end.second)), in: basis)
        else { throw invalid("Unsupported timed repeat ending.") }
        let cutoff = instant.addingTimeInterval(Double(end.second))
        let authored = CalendarWallTime.instant(wall.day, minute: startMinute, in: basis)
        if let authored, authored > cutoff {
          guard let previous = Days.calendar.date(byAdding: .day, value: -1, to: wall.day) else { throw invalid("Invalid repeat ending.") }
          result.until = Days.key(previous)
        } else { result.until = Days.key(wall.day) }
      } else {
        guard end.zone == nil, let minute = end.minute, let startMinute = start.minute else {
          throw invalid("Unsupported floating repeat ending.")
        }
        // Floating starts occur on exact whole minutes. UNTIL at or after
        // that minute includes the day, including an exact start cutoff.
        if minute < startMinute {
          guard let previous = Days.calendar.date(byAdding: .day, value: -1, to: end.day) else { throw invalid("Invalid repeat ending.") }
          result.until = Days.key(previous)
        } else { result.until = Days.key(end.day) }
      }
    }
    return try result.checked(anchor: start.day)
  }

  /// Validate finite STANDARD/DAYLIGHT observances against the device's
  /// recognized IANA zone. Baselines may differ between native exporters.
  /// Reject incomplete/nonfinite or foreign definitions rather than silently
  /// reinterpreting event clocks.
  private static func verifyZone(_ id: String, lines: [String], events: [PlanEvent],
                                 verificationBudget: inout Int) throws {
    guard let zone = CalendarWallTime.validZone(id),
          lines.first == "BEGIN:VTIMEZONE", lines.last == "END:VTIMEZONE",
          lines.count >= 8, lines[1] == "TZID:" + id else { throw invalid("Invalid time-zone definition.") }
    let relevant = events.filter { $0.timeZoneID == id && $0.start != nil }
    guard !relevant.isEmpty else { throw invalid("Unused time-zone definition.") }
    var first = Date.distantFuture, last = Date.distantPast
    var local = Calendar(identifier: .gregorian); local.timeZone = zone
    for event in relevant {
      guard let day = Days.date(event.day), let start = event.start, let end = event.end,
            let from = CalendarWallTime.instant(day, minute: start, in: zone),
            let to = CalendarWallTime.instant(day, minute: end, in: zone) else { throw invalid("Invalid zoned event.") }
      first = min(first, from)
      if let rule = event.repeatRule {
        guard let until = Days.date(rule.until ?? "2100-12-31"),
              let next = Days.calendar.date(byAdding: .day, value: 1, to: until),
              let midnight = local.date(from: Days.calendar.dateComponents([.year,.month,.day], from: next)) else {
          throw invalid("Invalid time-zone verification horizon.")
        }
        last = max(last, local.startOfDay(for: midnight))
      } else { last = max(last, to) }
    }

    let format = DateFormatter()
    format.locale = Locale(identifier: "en_US_POSIX"); format.calendar = Days.calendar
    format.timeZone = Days.utc; format.dateFormat = "yyyyMMdd'T'HHmmss"; format.isLenient = false
    func offset(_ line: String, prefix: String) throws -> Int {
      guard line.hasPrefix(prefix) else { throw invalid("Missing time-zone offset.") }
      let b = Array(line.dropFirst(prefix.count).utf8)
      guard (b.count == 5 || b.count == 7), b[0] == 43 || b[0] == 45,
            b.dropFirst().allSatisfy({ (48...57).contains($0) }) else { throw invalid("Invalid time-zone offset.") }
      func pair(_ index: Int) -> Int { Int(b[index] - 48) * 10 + Int(b[index + 1] - 48) }
      let h = pair(1), m = pair(3), sec = b.count == 7 ? pair(5) : 0
      guard h <= 23, m < 60, sec < 60 else { throw invalid("Invalid time-zone offset.") }
      return (b[0] == 45 ? -1 : 1) * (h * 3600 + m * 60 + sec)
    }
    var observed: [(instant: Date, offset: Int)] = []
    var actual = Set<Date>()
    var cursor = 2
    while cursor < lines.count - 1 {
      guard cursor + 4 < lines.count - 1 else { throw invalid("Incomplete time-zone observance.") }
      let kind = lines[cursor]
      guard kind == "BEGIN:STANDARD" || kind == "BEGIN:DAYLIGHT",
            lines[cursor + 4] == "END:" + String(kind.dropFirst(6)),
            lines[cursor + 1].hasPrefix("DTSTART:") else { throw invalid("Unsupported time-zone observance.") }
      let value = String(lines[cursor + 1].dropFirst(8))
      guard value.utf8.count == 15, let onset = format.date(from: value), format.string(from: onset) == value,
            (1895...2102).contains(Days.calendar.component(.year, from: onset)) else {
        throw invalid("Invalid time-zone observance date.")
      }
      let before = try offset(lines[cursor + 2], prefix: "TZOFFSETFROM:")
      let after = try offset(lines[cursor + 3], prefix: "TZOFFSETTO:")
      let instant = onset.addingTimeInterval(-Double(before))
      if let previous = observed.last {
        guard instant > previous.instant, before != after,
              zone.secondsFromGMT(for: instant.addingTimeInterval(-1)) == before,
              zone.secondsFromGMT(for: instant) == after else { throw invalid("Time-zone definition redefines a saved event.") }
        actual.insert(instant)
      } else {
        guard instant <= first, before == after, zone.secondsFromGMT(for: instant) == before else {
          throw invalid("Unsupported time-zone baseline.")
        }
      }
      observed.append((instant, after)); cursor += 5
    }
    guard cursor == lines.count - 1, let baseline = observed.first else { throw invalid("Incomplete time-zone definition.") }

    // Every available platform transition changing the offset must be present.
    // Use an additional offset continuity sweep: fail closed when the native
    // transition API omits a non-DST offset change discovered by this check.
    var step = baseline.instant
    var transitions = 0
    while let next = zone.nextDaylightSavingTimeTransition(after: step), next <= last {
      guard next > step, transitions < 2000 else { throw invalid("Time-zone verification limit exceeded.") }
      transitions += 1
      if zone.secondsFromGMT(for: next.addingTimeInterval(-1)) != zone.secondsFromGMT(for: next),
         !actual.contains(next) { throw invalid("Time-zone definition omits a required transition.") }
      step = next
    }
    var probe = baseline.instant
    var index = 0
    while true {
      guard verificationBudget > 0 else { throw invalid("Time-zone verification limit exceeded.") }
      verificationBudget -= 1
      while index + 1 < observed.count && observed[index + 1].instant <= probe { index += 1 }
      guard zone.secondsFromGMT(for: probe) == observed[index].offset else {
        throw invalid("Time-zone definition omits an offset change.")
      }
      if probe >= last { break }
      probe = min(probe.addingTimeInterval(86400), last)
    }
  }

  static func decode(_ data: Data) throws -> [PlanEvent] {
    guard data.count <= 2 * 1024 * 1024, let text = String(data: data, encoding: .utf8) else {
      throw invalid("Choose a UTF-8 .ics file up to 2 MB.")
    }
    let normalized = text.replacingOccurrences(of: "\r\n", with: "\n")
    guard !normalized.contains("\r"), !normalized.contains("\0") else { throw invalid("Invalid calendar line endings.") }
    var lines: [String] = []
    for row in normalized.split(separator: "\n", omittingEmptySubsequences: false) {
      if row.first == " " || row.first == "\t" {
        guard !lines.isEmpty, lines[lines.count - 1].utf8.count + row.utf8.count <= 65536 else { throw invalid("Invalid folded line.") }
        lines[lines.count - 1].append(contentsOf: row.dropFirst())
      } else if !row.isEmpty {
        guard row.utf8.count <= 65536 else { throw invalid("Calendar line is too large.") }
        lines.append(String(row))
      }
    }
    guard lines.first == "BEGIN:VCALENDAR", lines.last == "END:VCALENDAR" else { throw invalid("Choose a valid .ics calendar.") }
    var events: [PlanEvent] = []; var attributes: [String: Property] = [:]
    var state = "calendar"; var version = false; var defaultZoneHint = false
    var zoneLines: [String] = []; var definitions: [String: [String]] = [:]
    for line in lines.dropFirst().dropLast() {
      if state == "zone" {
        zoneLines.append(line)
        if line == "END:VTIMEZONE" {
          guard zoneLines.count >= 4, zoneLines[1].hasPrefix("TZID:") else { throw invalid("Invalid time-zone definition.") }
          let zone = String(zoneLines[1].dropFirst(5))
          guard definitions.updateValue(zoneLines, forKey: zone) == nil else { throw invalid("Duplicate time-zone definition.") }
          state = "calendar"; zoneLines = []
        }
        continue
      }
      if state == "calendar" {
        if line == "BEGIN:VEVENT" { state = "event"; attributes = [:]; continue }
        if line == "BEGIN:VTIMEZONE" { state = "zone"; zoneLines = [line]; continue }
        let (name, prop) = try property(line)
        guard prop.parameters.isEmpty else { throw invalid("Unsupported calendar parameter.") }
        if name == "VERSION" { guard !version, prop.value == "2.0" else { throw invalid("Unsupported iCalendar version.") }; version = true }
        else if name == "METHOD" { guard prop.value == "PUBLISH" else { throw invalid("Meeting invitations or updates are not supported.") } }
        else if name == "CALSCALE" { guard prop.value == "GREGORIAN" else { throw invalid("Unsupported calendar scale.") } }
        else if name == "X-WR-TIMEZONE" { defaultZoneHint = true }
        else if !["PRODID", "X-WR-CALNAME", "X-WR-CALDESC"].contains(name) {
          throw invalid("Unsupported calendar component.")
        }
        continue
      }
      if line == "END:VEVENT" {
        func value(_ name: String) -> String? { attributes[name]?.value }
        guard let uid = value("UID"), !uid.trimmingCharacters(in: .whitespaces).isEmpty, uid.utf8.count <= 1024,
              let startProp = attributes["DTSTART"] else { throw invalid("An event lacks its identifier or start.") }
        let start = try stamp(startProp)
        let end = try attributes["DTEND"].map { try stamp($0, exclusiveEnd: true) }
        if let minute = start.minute {
          guard let end, end.day == start.day, end.zone == start.zone,
                let finish = end.minute, finish > minute else { throw invalid("Only single-day timed events in one time zone are supported.") }
        } else if let end {
          guard end.minute == nil, end.day == Days.calendar.date(byAdding: .day, value: 1, to: start.day) else {
            throw invalid("Multi-day all-day imports are not supported.")
          }
        }
        guard value("STATUS") != "CANCELLED" else { throw invalid("Cancelled events are not supported.") }
        let title = try unescape(value("SUMMARY") ?? "Untitled event").replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        var event = PlanEvent(id: identifier(uid), title: title, day: Days.key(start.day),
                              start: start.minute, end: end?.minute, notes: try unescape(value("DESCRIPTION") ?? ""))
        event.location = try value("LOCATION").map(unescape)
        event.url = value("URL")
        event.timeZoneID = start.zone
        event.repeatRule = try value("RRULE").map { try rule($0, start: start) }
        events.append(try event.checked())
        guard events.count <= 5000 else { throw invalid("Import at most 5,000 records at once.") }
        state = "calendar"; continue
      }
      let (name, prop) = try property(line)
      let supported = ["UID","DTSTART","DTEND","SUMMARY","DESCRIPTION","LOCATION","URL","RRULE","DTSTAMP","CREATED","LAST-MODIFIED","SEQUENCE","STATUS","TRANSP","CLASS"]
      guard supported.contains(name), attributes[name] == nil else {
        throw invalid("Unsupported event property, alarm, duration, recurrence exception, or duplicate.")
      }
      guard ["DTSTART","DTEND"].contains(name) || prop.parameters.isEmpty else { throw invalid("Unsupported event parameter.") }
      attributes[name] = prop
    }
    guard state == "calendar", version, !events.isEmpty, Set(events.map(\.id)).count == events.count else {
      throw invalid("Invalid or duplicate calendar events.")
    }
    if defaultZoneHint && events.contains(where: { $0.start != nil && $0.timeZoneID == nil }) {
      throw invalid("Calendar-level time zone with floating timed events is unsupported.")
    }
    // Never silently substitute a foreign timezone rule. Validate finite
    // definitions before returning any document records.
    var verificationBudget = 1_000_000
    for (zone, definition) in definitions {
      try verifyZone(zone, lines: definition, events: events, verificationBudget: &verificationBudget)
    }
    return events.sorted(by: PlanEvent.ordered)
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
                           floatingZone: TimeZone, through: Date? = nil) -> [TimedOccurrence] {
    guard let day = Days.date(event.day),
          let lower = Days.calendar.date(byAdding: .day, value: -2, to: day),
          let upper = Days.calendar.date(byAdding: .day, value: 2, to: through ?? day) else { return [] }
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

  /// Check the anchor and the next 90 civil days of a timed series. A bounded
  /// comparison is not a guarantee of lifetime availability. Larger collections
  /// retain the anchor-only check to keep the editor responsive.
  static func firstConflictDay(_ event: PlanEvent, among saved: [PlanEvent],
                               today: Date, viewingZone: TimeZone = .current) -> String? {
    if !conflicts(event, among: saved, viewingZone: viewingZone).isEmpty { return event.day }
    guard let rule = event.repeatRule, event.start != nil, saved.count <= 100,
          let anchor = Days.date(event.day), let draftZone = zone(event, floatingZone: viewingZone)
    else { return nil }
    let from = max(today, anchor)
    guard let through = Days.calendar.date(byAdding: .day, value: 89, to: from) else { return nil }
    // Source dates, not display fragments, determine count and actual overlap.
    let last = min(through, rule.until.flatMap(Days.date) ?? through)
    guard last >= from else { return nil }
    var boundedDraft = event
    boundedDraft.day = Days.key(from)
    let occupied = busy(boundedDraft, among: saved, floatingZone: viewingZone, through: last)
    var cursor = rule.count == nil ? from : anchor, used = 0
    while cursor <= last && (rule.count.map { used < $0 } ?? true) {
      if rule.matches(cursor, anchor: anchor) {
        let span = interval(event, day: cursor, zone: draftZone)
        if span != nil || event.timeZoneID == nil { used += 1 }
        if cursor >= from, let span, Days.date(Days.key(cursor)) != nil,
           occupied.contains(where: { $0.start < span.1 && span.0 < $0.end }) {
          return Days.key(cursor)
        }
      }
      guard let next = Days.calendar.date(byAdding: .day, value: 1, to: cursor), next > cursor else { break }
      cursor = next
    }
    return nil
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
                    defaultCategory: CalendarCategory, defaultCalendar: UUID? = nil,
                    defaultTimeZoneID: String? = nil) throws -> PlanEvent {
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
                         timeZoneID: start == nil ? nil : defaultTimeZoneID,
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
