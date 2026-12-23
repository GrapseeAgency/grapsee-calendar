import Foundation

/// Local notification preferences; no network/account/critical-alert capabilities.
/// The native adapter must separately check authorization before reconciling.
struct CalendarLocalNoticePreferences: Codable, Equatable {
  var firstLead: Int? = 15
  var secondLead: Int? = nil
  var allDayMinute = 540
  var localEnabled = false
  var snoozeMinutes = 5
  var quietStart: Int? = nil
  var quietEnd: Int? = nil
  var mutedCalendarKeys: Set<String> = []
  var travelLead: Int? = nil
  var digestMinute: Int? = nil

  func checked() throws -> Self {
    guard [firstLead, secondLead].compactMap({ $0 }).allSatisfy({ (0...10080).contains($0) }),
          (0..<1440).contains(allDayMinute), (1...60).contains(snoozeMinutes),
          (quietStart == nil) == (quietEnd == nil),
          [quietStart, quietEnd].compactMap({ $0 }).allSatisfy({ (0..<1440).contains($0) }),
          quietStart == nil || quietStart != quietEnd,
          travelLead.map({ (1...1440).contains($0) }) ?? true,
          digestMinute.map({ (0..<1440).contains($0) }) ?? true,
          mutedCalendarKeys.count <= 100, mutedCalendarKeys.allSatisfy({
            CalendarCategory(rawValue: $0) != nil || UUID(uuidString: $0) != nil
          })
    else { throw Problem("Invalid local notification preferences.") }
    return self
  }
}

enum CalendarLocalNoticeCategory: String, Codable, Equatable {
  case event, manualTravel, digest
}

/// Stored snooze metadata contains no titles, locations, notes, URLs, or event payload.
struct CalendarLocalNoticeIdentity: Codable, Hashable {
  var eventID: UUID
  var sourceDay: String
  var originalAt: Date
  var leadMinutes: Int?  // nil is an all-day alert, not absence of a reminder

  var identifier: String {
    let stamp = Int64(exactly: originalAt.timeIntervalSince1970.rounded()).map(String.init) ?? "invalid"
    return "grapsee.calendar.notice.\(eventID.uuidString).\(sourceDay).\(leadMinutes.map(String.init) ?? "allDay").\(stamp)"
  }
}

struct CalendarLocalNoticeRecord: Codable, Equatable {
  var identity: CalendarLocalNoticeIdentity
  var due: Date
  var snoozed = false
  var delivered = false
  /// Wall-time basis of the accepted floating/all-day original, nil for a locked timed event.
  var originalZoneID: String? = nil
}

struct CalendarLocalNoticeRequest: Equatable {
  var identifier: String
  var due: Date
  var title: String              // local private notification title only
  var category: CalendarLocalNoticeCategory
  var eventCount: Int? = nil     // digest includes a count only; no event names
  var record: CalendarLocalNoticeRecord? = nil
}

enum CalendarLocalNoticePlanner {
  /// Keep a conservative finite plan below the platform pending request ceiling.
  static let capacity = 48
  static let eventHorizonDays = 366
  static let digestHorizonDays = 7
  static let lateSeconds: TimeInterval = 3600

  private struct Original {
    var identity: CalendarLocalNoticeIdentity
    var manualTravel: Bool
    var originalZoneID: String?
  }
  private struct Restored {
    var request: CalendarLocalNoticeRequest
    var currentOriginal: CalendarLocalNoticeIdentity
  }

  static func quietAt(_ minute: Int, start: Int?, end: Int?) -> Bool {
    guard let start, let end, start != end else { return false }
    return start < end ? (start..<end).contains(minute) : minute >= start || minute < end
  }

  private static func deviceMinute(_ at: Date, zone: TimeZone) -> Int {
    var local = Calendar(identifier: .gregorian)
    local.timeZone = zone
    let clock = local.dateComponents([.hour, .minute], from: at)
    return (clock.hour ?? 0) * 60 + (clock.minute ?? 0)
  }
  private static func muted(_ event: PlanEvent, by prefs: CalendarLocalNoticePreferences) -> Bool {
    let key = event.calendarID?.uuidString ?? event.displayCategory.rawValue
    return prefs.mutedCalendarKeys.contains(where: { $0.caseInsensitiveCompare(key) == .orderedSame })
  }

  /// Mirror the authored iOS recurrence rule. A locked occurrence whose start
  /// or end doesn't exist is skipped and does not consume the rule's count.
  private static func authoredStart(_ event: PlanEvent, day: Date, deviceZone: TimeZone, allDayMinute: Int) -> Date? {
    if let key = event.timeZoneID {
      guard let zone = CalendarWallTime.validZone(key), let start = event.start, let end = event.end,
        let from = CalendarWallTime.instant(day, minute: start, in: zone),
        let to = CalendarWallTime.instant(day, minute: end, in: zone), to > from
      else { return nil }
      return from
    }
    // Floating civil times use the device zone. Do not silently shift a
    // nonexistent spring-gap wall time into another hour.
    return CalendarWallTime.instant(day, minute: event.start ?? allDayMinute, in: deviceZone)
  }

  /// Walk source dates, never the split display fragments. The existing iOS
  /// count is based on valid locked occurrence dates (floating gaps count as
  /// authored dates even though that particular notification cannot be sent).
  private static func occurrenceDates(_ event: PlanEvent, from: Date, through: Date, deviceZone: TimeZone,
                                      allDayMinute: Int, consume: (Date) -> Void) {
    guard through >= from, let anchor = Days.date(event.day) else { return }
    guard let rule = event.repeatRule else {
      if anchor >= from && anchor <= through { consume(anchor) }
      return
    }
    guard (try? rule.checked(anchor: anchor)) != nil else { return }
    let cal = Days.calendar
    let last = min(through, rule.until.flatMap(Days.date) ?? through)
    var cursor = rule.count == nil ? max(anchor, from) : anchor
    var used = 0
    while cursor <= last && (rule.count.map { used < $0 } ?? true) {
      if rule.matches(cursor, anchor: anchor) {
        if event.timeZoneID == nil || authoredStart(event, day: cursor, deviceZone: deviceZone, allDayMinute: allDayMinute) != nil {
          used += 1
          if cursor >= from { consume(cursor) }
        }
      }
      guard let next = cal.date(byAdding: .day, value: 1, to: cursor), next > cursor else { break }
      cursor = next
    }
  }
  private static func originals(_ event: PlanEvent, day: Date, prefs: CalendarLocalNoticePreferences,
                                deviceZone: TimeZone) -> [Original] {
    guard let at = authoredStart(event, day: day, deviceZone: deviceZone, allDayMinute: prefs.allDayMinute) else { return [] }
    let key = Days.key(day)
    let zoneID = event.timeZoneID == nil ? deviceZone.identifier : nil
    if event.start == nil {
      return [Original(identity: CalendarLocalNoticeIdentity(eventID: event.id, sourceDay: key, originalAt: at, leadMinutes: nil),
                       manualTravel: false, originalZoneID: zoneID)]
    }
    let leads = Set([prefs.firstLead, prefs.secondLead, prefs.travelLead].compactMap { $0 }).sorted()
    return leads.map { lead in
      Original(identity: CalendarLocalNoticeIdentity(eventID: event.id, sourceDay: key,
                    originalAt: at.addingTimeInterval(-Double(lead) * 60), leadMinutes: lead),
        manualTravel: lead == prefs.travelLead, originalZoneID: zoneID)
    }
  }

  private static func request(_ event: PlanEvent, record: CalendarLocalNoticeRecord,
                              manualTravel: Bool) -> CalendarLocalNoticeRequest {
    CalendarLocalNoticeRequest(identifier: record.identity.identifier, due: record.due,
      title: event.title, category: manualTravel ? .manualTravel : .event, record: record)
  }

  /// A user-accepted snooze is an elapsed-time promise; never move its due instant
  /// just because the device zone changed. Revalidate the source and same lead
  /// against both the original clock basis and the current clock before restoring.
  private static func restore(_ records: [CalendarLocalNoticeRecord], events: [PlanEvent],
                              prefs: CalendarLocalNoticePreferences, now: Date, deviceZone: TimeZone) -> [Restored] {
    let lookup = Dictionary(uniqueKeysWithValues: events.map { ($0.id, $0) })
    var output: [Restored] = []
    var seen = Set<CalendarLocalNoticeIdentity>()
    for record in records.sorted(by: { $0.due < $1.due }) {
      guard output.count < capacity, record.snoozed, !record.delivered,
            record.due > record.identity.originalAt,
            record.due > now.addingTimeInterval(-lateSeconds),
            record.due <= now.addingTimeInterval(lateSeconds),
            let event = lookup[record.identity.eventID], !muted(event, by: prefs),
            let sourceDay = Days.date(record.identity.sourceDay),
            (event.timeZoneID == nil) == (record.originalZoneID != nil)
      else { continue }
      let basis: TimeZone
      if let zoneID = record.originalZoneID {
        guard let zone = TimeZone(identifier: zoneID) else { continue }
        basis = zone
      } else { basis = deviceZone }
      var exists = false
      occurrenceDates(event, from: sourceDay, through: sourceDay, deviceZone: basis, allDayMinute: prefs.allDayMinute) { _ in exists = true }
      guard exists,
        originals(event, day: sourceDay, prefs: prefs, deviceZone: basis).contains(where: { $0.identity == record.identity }),
        let current = originals(event, day: sourceDay, prefs: prefs, deviceZone: deviceZone)
          .first(where: { $0.identity.leadMinutes == record.identity.leadMinutes }),
        !quietAt(deviceMinute(record.due, zone: deviceZone), start: prefs.quietStart, end: prefs.quietEnd),
        !quietAt(deviceMinute(max(now, record.due), zone: deviceZone), start: prefs.quietStart, end: prefs.quietEnd),
        seen.insert(current.identity).inserted
      else { continue }
      var restored = request(event, record: record, manualTravel: current.manualTravel)
      // A one-shot native trigger must be in the future. Keep the accepted
      // record's elapsed due instant unchanged; replay only a still-unexpired
      // overdue snooze promptly on reopen.
      restored.due = max(record.due, now.addingTimeInterval(1))
      output.append(Restored(request: restored, currentOriginal: current.identity))
    }
    return output
  }

  /// The native adapter must supply a just-delivered record from the app's own
  /// notification response, and persist the returned record before scheduling.
  /// No digest or arbitrary event may be snoozed.
  static func snooze(record: CalendarLocalNoticeRecord, prefs: CalendarLocalNoticePreferences,
                     now: Date, deviceZone: TimeZone) -> CalendarLocalNoticeRecord? {
    guard prefs.localEnabled, (try? prefs.checked()) != nil, record.delivered,
      now >= record.due, now < record.due.addingTimeInterval(lateSeconds)
    else { return nil }
    let due = now.addingTimeInterval(Double(prefs.snoozeMinutes) * 60)
    guard !quietAt(deviceMinute(due, zone: deviceZone), start: prefs.quietStart, end: prefs.quietEnd) else { return nil }
    var result = record
    result.due = due; result.snoozed = true; result.delivered = false
    return result
  }

  /// Plan only upcoming local requests. Recompute after durable event/settings
  /// changes, opening the app, or changes to the clock/zone. No background
  /// delivery or exact timing is promised by this pure planner.
  static func plan(events: [PlanEvent], prefs: CalendarLocalNoticePreferences,
                   oldRecords: [CalendarLocalNoticeRecord] = [], now: Date, deviceZone: TimeZone) -> [CalendarLocalNoticeRequest] {
    guard prefs.localEnabled, (try? prefs.checked()) != nil,
          Set(events.map(\.id)).count == events.count,
          events.allSatisfy({ (try? $0.checked()) != nil }),
          let today = CalendarWallTime.projection(now, in: deviceZone)?.day
    else { return [] }
    let active = events.filter { !muted($0, by: prefs) }
    let recovered = restore(Array(oldRecords.prefix(capacity)), events: active, prefs: prefs, now: now, deviceZone: deviceZone)
    let replaced = Set(recovered.map(\.currentOriginal))
    var result = recovered.map(\.request)
    // Precompute at most seven daily digest dates. Each scheduled copy carries
    // only the number of visible occurrences; delivery does not rely on a server.
    if let minute = prefs.digestMinute {
      for offset in 0..<digestHorizonDays where result.count < capacity {
        guard let day = Days.calendar.date(byAdding: .day, value: offset, to: today),
          Days.date(Days.key(day)) != nil, let due = CalendarWallTime.instant(day, minute: minute, in: deviceZone),
          due > now, !quietAt(minute, start: prefs.quietStart, end: prefs.quietEnd) else { continue }
        let visible = CalendarOccurrence.visible(active, start: day, end: day, viewingZone: deviceZone)
        let count = Set(visible.map(\.occurrenceIdentity)).count
        result.append(CalendarLocalNoticeRequest(identifier: "grapsee.calendar.digest." + Days.key(day), due: due,
          title: "Upcoming Event Digest", category: .digest, eventCount: count))
      }
    }
    let slots = capacity - result.count
    guard slots > 0 else { return result.sorted { $0.due < $1.due } }
    let limit = now.addingTimeInterval(Double(eventHorizonDays) * 86400)
    var upcoming: [CalendarLocalNoticeRequest] = []
    for event in active {
      let authoredZone = event.timeZoneID.flatMap(CalendarWallTime.validZone) ?? deviceZone
      guard let startDay = CalendarWallTime.projection(now, in: authoredZone)?.day,
        let lastDay = CalendarWallTime.projection(limit, in: authoredZone)?.day ?? Days.date("2100-12-31"),
        let from = Days.calendar.date(byAdding: .day, value: -1, to: startDay),
        let through = Days.calendar.date(byAdding: .day, value: 8, to: lastDay)
      else { continue }
      occurrenceDates(event, from: from, through: through, deviceZone: deviceZone, allDayMinute: prefs.allDayMinute) { day in
        for original in originals(event, day: day, prefs: prefs, deviceZone: deviceZone) {
          let identity = original.identity
          guard identity.originalAt > now, identity.originalAt <= limit, !replaced.contains(identity),
            !quietAt(deviceMinute(identity.originalAt, zone: deviceZone), start: prefs.quietStart, end: prefs.quietEnd)
          else { continue }
          let record = CalendarLocalNoticeRecord(identity: identity, due: identity.originalAt,
            originalZoneID: original.originalZoneID)
          let candidate = request(event, record: record, manualTravel: original.manualTravel)
          if upcoming.count >= slots, let worst = upcoming.last,
             (candidate.due, candidate.identifier) >= (worst.due, worst.identifier) { continue }
          upcoming.append(candidate)
          upcoming.sort { ($0.due, $0.identifier) < ($1.due, $1.identifier) }
          if upcoming.count > slots { upcoming.removeLast() }
        }
      }
    }
    result += upcoming
    return result.sorted { ($0.due,$0.identifier) < ($1.due,$1.identifier) }
  }
}
