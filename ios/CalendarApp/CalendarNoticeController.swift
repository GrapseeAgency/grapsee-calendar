import Foundation
import SwiftUI
import UIKit
import UserNotifications

enum CalendarNoticeAuthorization: String {
  case notDetermined, denied, authorized
}

@MainActor protocol CalendarNoticeSystem {
  func authorization() async -> CalendarNoticeAuthorization
  func requestAuthorization() async -> CalendarNoticeAuthorization
  func pending() async -> Set<String>
  func delivered() async -> [String: Date]
  func removePending(_ identifiers: [String])
  func removeDelivered(_ identifiers: [String])
  func add(_ item: CalendarLocalNoticeRequest, now: Date) async throws
}

@MainActor final class NativeCalendarNoticeSystem: CalendarNoticeSystem {
  static let prefix = "grapsee.calendar.local."
  static let category = "grapsee.calendar.local.snoozable.v1"
  static let digestCategory = "grapsee.calendar.local.digest.v1"
  static let snoozeAction = "grapsee.calendar.local.snooze.v1"
  private let center = UNUserNotificationCenter.current()

  func authorization() async -> CalendarNoticeAuthorization {
    let settings = await center.notificationSettings()
    switch settings.authorizationStatus {
    case .authorized, .provisional, .ephemeral:
      // Permission can stay granted while every notification display channel
      // is disabled in Settings. Do not claim a usable reminder channel then.
      if settings.alertSetting == .disabled && settings.lockScreenSetting == .disabled
        && settings.notificationCenterSetting == .disabled { return .denied }
      return .authorized
    case .denied: return .denied
    case .notDetermined: return .notDetermined
    @unknown default: return .denied
    }
  }

  func requestAuthorization() async -> CalendarNoticeAuthorization {
    // Only called from the explicit Settings enable or retry action.
    _ = try? await center.requestAuthorization(options: [.alert, .sound])
    return await authorization()
  }

  func pending() async -> Set<String> {
    Set(await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefix) })
  }
  func delivered() async -> [String: Date] {
    var result: [String: Date] = [:]
    for item in await center.deliveredNotifications() where item.request.identifier.hasPrefix(Self.prefix) {
      let id = item.request.identifier
      result[id] = max(result[id] ?? .distantPast, item.date)
    }
    return result
  }
  func removePending(_ identifiers: [String]) {
    center.removePendingNotificationRequests(withIdentifiers: identifiers.filter { $0.hasPrefix(Self.prefix) })
  }
  func removeDelivered(_ identifiers: [String]) {
    center.removeDeliveredNotifications(withIdentifiers: identifiers.filter { $0.hasPrefix(Self.prefix) })
  }

  func add(_ item: CalendarLocalNoticeRequest, now: Date) async throws {
    let identifier = Self.prefix + item.identifier
    let due: Date
    if item.due > now { due = item.due }
    else if let record = item.record, record.snoozed, !record.delivered,
            record.due > now.addingTimeInterval(-CalendarLocalNoticePlanner.lateSeconds) {
      // A timely accepted snooze recovered after its exact due can be reinstalled
      // briefly; its durable due is never changed by zone or app reopen.
      due = now.addingTimeInterval(1)
    } else { return }
    let content = UNMutableNotificationContent()
    content.sound = .default
    // Keep lock-screen notification content generic, including when previews are enabled.
    switch item.category {
    case .event:
      content.title = "Calendar reminder"; content.body = "A scheduled event is approaching."
      content.categoryIdentifier = Self.category
    case .manualTravel:
      content.title = "Calendar travel reminder"; content.body = "Check your manually planned departure time."
      content.categoryIdentifier = Self.category
    case .digest:
      content.title = "Calendar daily digest"
      content.body = "\(item.eventCount ?? 0) scheduled events today."
      content.categoryIdentifier = Self.digestCategory
    }
    // The planner chooses a true instant. UTC components avoid wall-clock drift for
    // already scheduled locked events; significant device changes reconcile future plans.
    var cal = Calendar(identifier: .gregorian)
    cal.timeZone = TimeZone(secondsFromGMT: 0)!
    var components = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: due)
    components.calendar = cal; components.timeZone = cal.timeZone
    let trigger = UNCalendarNotificationTrigger(dateMatching: components, repeats: false)
    try await center.add(UNNotificationRequest(identifier: identifier, content: content, trigger: trigger))
  }
}

/// Retained at app launch so a background notification tap can be queued until the
/// Book's protected records open. Registration itself requests no authorization.
@MainActor final class CalendarNoticeDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
  enum Action { case delivered(String, Date), snooze(String, Date, () -> Void) }
  static let sharedQueue = CalendarNoticeActionQueue()

  func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
    #if DEBUG && targetEnvironment(simulator)
    if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"].flatMap(UUID.init(uuidString:)) != nil { return true }
    #endif
    let center = UNUserNotificationCenter.current()
    center.delegate = self
    let action = UNNotificationAction(identifier: NativeCalendarNoticeSystem.snoozeAction, title: "Snooze", options: [.authenticationRequired])
    let category = UNNotificationCategory(identifier: NativeCalendarNoticeSystem.category, actions: [action],
      intentIdentifiers: [], hiddenPreviewsBodyPlaceholder: "Calendar reminder", categorySummaryFormat: nil, options: [])
    let digest = UNNotificationCategory(identifier: NativeCalendarNoticeSystem.digestCategory, actions: [],
      intentIdentifiers: [], hiddenPreviewsBodyPlaceholder: "Calendar digest", categorySummaryFormat: nil, options: [])
    center.getNotificationCategories { current in
      center.setNotificationCategories(Set(current.filter { $0.identifier != category.identifier && $0.identifier != digest.identifier })
        .union([category, digest]))
    }
    // Background actions may launch without a SwiftUI scene. Retain the production
    // controller and load only the protected local files required for reconciliation.
    CalendarNoticeController.production.bootstrap()
    return true
  }

  func applicationProtectedDataDidBecomeAvailable(_ application: UIApplication) {
    #if DEBUG && targetEnvironment(simulator)
    if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"].flatMap(UUID.init(uuidString:)) != nil { return }
    #endif
    CalendarNoticeController.production.bootstrap()
  }

  nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                         withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
    let identifier = notification.request.identifier
    let deliveredAt = notification.date
    Task { @MainActor in
      if identifier.hasPrefix(NativeCalendarNoticeSystem.prefix) {
        Self.sharedQueue.send(.delivered(identifier, deliveredAt))
        completionHandler([.banner, .list, .sound])
      } else { completionHandler([]) }
    }
  }

  nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                         withCompletionHandler completionHandler: @escaping () -> Void) {
    let identifier = response.notification.request.identifier
    let deliveredAt = response.notification.date
    let action = response.actionIdentifier
    Task { @MainActor in
      guard identifier.hasPrefix(NativeCalendarNoticeSystem.prefix) else { completionHandler(); return }
      if action == NativeCalendarNoticeSystem.snoozeAction {
        Self.sharedQueue.send(.snooze(identifier, deliveredAt, completionHandler))
      } else {
        Self.sharedQueue.send(.delivered(identifier, deliveredAt)); completionHandler()
      }
    }
  }
}

@MainActor final class CalendarNoticeActionQueue {
  private var waiting: [CalendarNoticeDelegate.Action] = []
  var receiver: ((CalendarNoticeDelegate.Action) -> Void)? {
    didSet {
      guard let receiver else { return }
      let actions = waiting; waiting = []
      for action in actions { receiver(action) }
    }
  }
  func send(_ action: CalendarNoticeDelegate.Action) {
    if let receiver { receiver(action) } else { waiting.append(action) }
  }
}

private struct CalendarNoticeDiskEntry: Codable {
  var identifier: String
  var record: CalendarLocalNoticeRecord
}

private struct CalendarNoticeDiskEnvelope: Codable {
  var version = 1
  var entries: [CalendarNoticeDiskEntry] = []
}

@MainActor private struct CalendarNoticeDisk {
  let url: URL
  func read() throws -> CalendarNoticeDiskEnvelope {
    let bytes: Data
    do { bytes = try Data(contentsOf: url) }
    catch let error as NSError where error.domain == NSCocoaErrorDomain && [NSFileReadNoSuchFileError, NSFileNoSuchFileError].contains(error.code) {
      return CalendarNoticeDiskEnvelope()
    }
    let result = try JSONDecoder().decode(CalendarNoticeDiskEnvelope.self, from: bytes)
    guard result.version == 1, result.entries.count <= 512,
          Set(result.entries.map(\.identifier)).count == result.entries.count,
          result.entries.allSatisfy({ entry in
            let original = entry.record.identity.originalAt.timeIntervalSince1970
            let due = entry.record.due.timeIntervalSince1970
            return original.isFinite && due.isFinite && (-5_000_000_000.0...8_000_000_000.0).contains(original)
              && (-5_000_000_000.0...8_000_000_000.0).contains(due)
              && entry.identifier == NativeCalendarNoticeSystem.prefix + entry.record.identity.identifier
              && Days.date(entry.record.identity.sourceDay) != nil
          }) else {
      throw Problem("Calendar reminder records could not be read.")
    }
    return result
  }
  func write(_ value: CalendarNoticeDiskEnvelope) throws {
    let data = try JSONEncoder().encode(value)
    var directory = url.deletingLastPathComponent()
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    var values = URLResourceValues(); values.isExcludedFromBackup = true
    try directory.setResourceValues(values)
    try data.write(to: url, options: [.atomic, .completeFileProtection])
  }
}

@MainActor final class CalendarNoticeController: ObservableObject {
  static var folder: URL {
    FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
      .appendingPathComponent("GrapseeCalendar", isDirectory: true)
  }
  static let production = CalendarNoticeController(folder: CalendarNoticeController.folder, system: NativeCalendarNoticeSystem(),
                                                     requiresProtectedData: true)
  #if DEBUG && targetEnvironment(simulator)
  private final class FixtureClock {
    var current: Date
    init(_ current: Date) { self.current = current }
  }
  private var fixtureClock: FixtureClock?
  @Published private(set) var fixtureSnoozeAccepted = false
  var showsSnoozeFixtureControl: Bool {
    fixtureClock != nil && ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_NOTICE_TEST_SNOOZE"] == "1"
  }
  static func fixture(folder: URL, now: Date, allowed: Bool) -> CalendarNoticeController {
    let clock = FixtureClock(now)
    let result = CalendarNoticeController(folder: folder, system: FixtureCalendarNoticeSystem(allowed: allowed), clock: { clock.current })
    result.fixtureClock = clock
    return result
  }
  func simulateSnoozeForFixture() {
    guard showsSnoozeFixtureControl, let clock = fixtureClock, let records = try? disk.read(),
          let first = records.entries.filter({ !$0.record.delivered && $0.record.due > clock.current })
            .min(by: { $0.record.due < $1.record.due })
    else { return }
    fixtureSnoozeAccepted = false
    clock.current = first.record.due.addingTimeInterval(1)
    receive(.snooze(first.identifier, clock.current, {}))
  }
  #endif

  @Published private(set) var authorization: CalendarNoticeAuthorization = .notDetermined
  @Published private(set) var pendingCount = 0
  @Published private(set) var status = "Local reminders are off"
  private let folder: URL
  private let system: CalendarNoticeSystem
  private let disk: CalendarNoticeDisk
  private let clock: () -> Date
  private let requiresProtectedData: Bool
  private var canReadProtectedData: Bool { !requiresProtectedData || UIApplication.shared.isProtectedDataAvailable }
  private struct Input {
    let events: [PlanEvent]
    let prefs: CalendarLocalNoticePreferences
    let zone: TimeZone
    let available: Bool
  }
  private var latest: Input?
  private var wanted = false
  private var explicitPermission = false
  private var actions: [CalendarNoticeDelegate.Action] = []
  private var work: Task<Void, Never>?
  private var revision = 0

  private init(folder: URL, system: CalendarNoticeSystem, clock: @escaping () -> Date = Date.init,
               requiresProtectedData: Bool = false) {
    self.folder = folder; self.system = system; self.clock = clock
    self.requiresProtectedData = requiresProtectedData
    self.disk = CalendarNoticeDisk(url: folder.appendingPathComponent("calendar-notice-records-v1.json"))
  }

  /// Production startup/notification-action fallback only. No authorization request.
  func bootstrap() {
    CalendarNoticeDelegate.sharedQueue.receiver = { [weak self] action in self?.receive(action) }
    guard canReadProtectedData else { status = "Unlock your iPhone to refresh Calendar reminders"; return }
    if latest == nil || latest?.available == false {
      do {
        let workspace = try CalendarWorkspaceFile(url: folder.appendingPathComponent("workspace-v1.json")).read()
        let saved = try EventFile(url: folder.appendingPathComponent("events-v1.json")).read()
        let events = CalendarEventRecovery.remap(saved, allowedCalendars: Set(workspace.calendars.map(\.id)))
        submit(events, prefs: workspace.preferences.localNotices ?? CalendarLocalNoticePreferences(), zone: .current)
      } catch {
        submit([], prefs: CalendarLocalNoticePreferences(), zone: .current, available: false)
      }
    }
    wanted = true; drain()
  }

  func submit(_ events: [PlanEvent], prefs: CalendarLocalNoticePreferences, zone: TimeZone, available: Bool = true) {
    guard canReadProtectedData else { status = "Unlock your iPhone to refresh Calendar reminders"; return }
    latest = Input(events: events, prefs: prefs, zone: zone, available: available)
    revision &+= 1; wanted = true
    drain()
  }

  func askAfterExplicitEnable() {
    guard canReadProtectedData, latest?.prefs.localEnabled == true, latest?.available == true else { return }
    explicitPermission = true
    wanted = true
    drain()
  }

  private func receive(_ action: CalendarNoticeDelegate.Action) {
    if !canReadProtectedData {
      deferUntilUnlocked([action])
      return
    }
    actions.append(action); wanted = true
    drain()
  }

  private func deferUntilUnlocked(_ incoming: [CalendarNoticeDelegate.Action]) {
    for action in incoming {
      if case .snooze(let identifier, let deliveredAt, let done) = action {
        // Authentication is required for the action. If the data is nonetheless
        // still unavailable, finish the OS callback and retry on unlock if timely.
        done(); actions.append(.snooze(identifier, deliveredAt, {}))
      } else { actions.append(action) }
    }
    wanted = true
    status = "Unlock your iPhone to refresh Calendar reminders"
  }

  private func drain() {
    guard canReadProtectedData, work == nil, latest != nil else { return }
    work = Task { [weak self] in
      guard let self else { return }
      while wanted || !actions.isEmpty {
        guard canReadProtectedData, let input = latest else { break }
        wanted = false
        let ask = explicitPermission
        explicitPermission = false
        let incoming = actions
        actions = []
        await reconcile(input, ask: ask, incoming: incoming)
      }
      work = nil
    }
  }

  private func reconcile(_ initial: Input, ask: Bool, incoming: [CalendarNoticeDelegate.Action]) async {
    // Complete every native response, including errors and unsupported actions.
    guard canReadProtectedData else { deferUntilUnlocked(incoming); return }
    var shouldComplete = true
    defer {
      if shouldComplete {
        for action in incoming { if case .snooze(_, _, let done) = action { done() } }
      }
    }
    let initialAuthorization = await system.authorization()
    guard canReadProtectedData else { shouldComplete = false; deferUntilUnlocked(incoming); return }
    authorization = initialAuthorization
    if ask && latest?.available == true && latest?.prefs.localEnabled == true {
      authorization = await system.requestAuthorization()
    }
    let pending = await system.pending()
    let delivered = await system.delivered()
    guard canReadProtectedData else { shouldComplete = false; deferUntilUnlocked(incoming); return }
    let input = latest ?? initial
    let capturedRevision = revision
    guard input.available else {
      system.removePending(Array(pending))
      pendingCount = 0; status = "Local calendar records unavailable; reminders paused"
      return
    }
    guard input.prefs.localEnabled, authorization == .authorized else {
      system.removePending(Array(pending))
      system.removeDelivered(Array(delivered.keys))
      // A revoked or explicitly disabled channel cannot honor a prior snooze.
      do { try disk.write(CalendarNoticeDiskEnvelope()) }
      catch { status = "Reminders stopped; local reminder record cleanup failed"; pendingCount = 0; return }
      pendingCount = 0
      status = !input.prefs.localEnabled ? "Local reminders are off" :
        authorization == .denied ? "iOS notifications denied; your preferences are saved" :
        "Allow iOS notifications to schedule reminders"
      return
    }

    let now = clock()
    do {
      var saved = try disk.read()
      // Records are keyed by owned native IDs. A delivered callback is authoritative;
      // a just-passed, dismissed notice is retained only if observed as delivered.
      for index in saved.entries.indices {
        let record = saved.entries[index].record
        if let deliveredAt = delivered[saved.entries[index].identifier], deliveredAt >= record.due,
           deliveredAt <= now.addingTimeInterval(60) { saved.entries[index].record.delivered = true }
      }
      var acted = Set<String>()
      for action in incoming {
        switch action {
        case .delivered(let identifier, let deliveredAt):
          if let index = saved.entries.firstIndex(where: { $0.identifier == identifier }),
             deliveredAt >= saved.entries[index].record.due, deliveredAt <= now.addingTimeInterval(60) {
            saved.entries[index].record.delivered = true
          }
        case .snooze(let identifier, let deliveredAt, _):
          guard acted.insert(identifier).inserted,
                let index = saved.entries.firstIndex(where: { $0.identifier == identifier }),
                deliveredAt >= saved.entries[index].record.due,
                deliveredAt <= now.addingTimeInterval(60) else { continue }
          saved.entries[index].record.delivered = true
          if let snoozed = CalendarLocalNoticePlanner.snooze(record: saved.entries[index].record,
            prefs: input.prefs, now: now, deviceZone: input.zone) {
            saved.entries[index].record = snoozed
          }
          system.removeDelivered([identifier])
        }
      }
      // Stable identifiers and accepted absolute snooze instants are persisted before
      // changing any native requests. Prioritize pending snoozes over delivered history.
      // Store the accepted action before yielding to a potentially long recurrence expansion.
      try disk.write(saved)
      let ordered = saved.entries.map(\.record).sorted {
        let active0 = $0.snoozed && !$0.delivered && $0.due > now
        let active1 = $1.snoozed && !$1.delivered && $1.due > now
        if active0 != active1 { return active0 }
        return $0.due < $1.due
      }
      let events = input.events; let prefs = input.prefs; let zone = input.zone
      let plan = await Task.detached(priority: .utility) {
        CalendarLocalNoticePlanner.plan(events: events, prefs: prefs, oldRecords: ordered,
          now: now, deviceZone: zone).filter { $0.due > now }
      }.value
      guard capturedRevision == revision, canReadProtectedData else { return }
      let desired = Set(plan.map { NativeCalendarNoticeSystem.prefix + $0.identifier })
      let plannedEntries = plan.compactMap { item -> CalendarNoticeDiskEntry? in
        item.record.map { CalendarNoticeDiskEntry(identifier: NativeCalendarNoticeSystem.prefix + item.identifier, record: $0) }
      }
      let validIDs = Set(input.events.map(\.id))
      let history = saved.entries.filter {
        !desired.contains($0.identifier) && $0.record.delivered &&
          $0.record.due >= now.addingTimeInterval(-CalendarLocalNoticePlanner.lateSeconds) &&
          validIDs.contains($0.record.identity.eventID)
      }
      try disk.write(CalendarNoticeDiskEnvelope(entries: plannedEntries + Array(history.suffix(48))))
      // Do not remove/re-add the same identifier. UN add with the same ID replaces
      // scheduled content, and removal is asynchronous.
      system.removePending(Array(pending.subtracting(desired)))
      var failed = false
      for item in plan.prefix(CalendarLocalNoticePlanner.capacity) {
        if capturedRevision != revision || !canReadProtectedData { return }
        do { try await system.add(item, now: clock()) }
        catch { failed = true }
      }
      let observed = await system.pending()
      pendingCount = observed.intersection(desired).count
      #if DEBUG && targetEnvironment(simulator)
      if showsSnoozeFixtureControl && plannedEntries.contains(where: {
        $0.record.snoozed && observed.contains($0.identifier)
      }) { fixtureSnoozeAccepted = true }
      #endif
      status = failed || pendingCount < desired.count
        ? "Some local reminders could not be scheduled; reopen Calendar to retry"
        : "\(pendingCount) local requests scheduled"
    } catch {
      if !canReadProtectedData {
        status = "Unlock your iPhone to refresh Calendar reminders"
        return
      }
      system.removePending(Array(pending))
      pendingCount = 0
      status = "Reminder records could not be saved; local reminders paused"
    }
  }
}

/// Used only by UUID-scoped simulator fixtures to avoid native permission prompts
/// and requests in CI. No real notifications, system state, or event data leave it.
#if DEBUG && targetEnvironment(simulator)
@MainActor private final class FixtureCalendarNoticeSystem: CalendarNoticeSystem {
  private let allowed: Bool
  private var state: CalendarNoticeAuthorization = .notDetermined
  private var requests: [String: CalendarLocalNoticeRequest] = [:]
  init(allowed: Bool) { self.allowed = allowed }
  func authorization() async -> CalendarNoticeAuthorization { state }
  func requestAuthorization() async -> CalendarNoticeAuthorization {
    state = allowed ? .authorized : .denied; return state
  }
  func pending() async -> Set<String> { Set(requests.keys) }
  func delivered() async -> [String: Date] { [:] }
  func removePending(_ identifiers: [String]) { for identifier in identifiers { requests.removeValue(forKey: identifier) } }
  func removeDelivered(_ identifiers: [String]) {}
  func add(_ item: CalendarLocalNoticeRequest, now: Date) async throws {
    if item.due > now { requests[NativeCalendarNoticeSystem.prefix + item.identifier] = item }
  }
}

#endif
