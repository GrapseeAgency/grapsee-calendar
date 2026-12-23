import SwiftUI
import UIKit
import UniformTypeIdentifiers

@main
@MainActor
struct GrapseeCalendarApp: App {
  @UIApplicationDelegateAdaptor(CalendarNoticeDelegate.self) private var noticeDelegate
  @StateObject private var book = Book()
  var body: some Scene {
    WindowGroup {
      CalendarHome(book: book)
        .environment(\.calendarAppearanceOverride, book.preferredScheme)
        .environment(\.calendarAccentTheme, book.workspace.preferences.visibleAccentTheme)
        .preferredColorScheme(book.preferredScheme)
    }
  }
}
struct LocalCalendarChoice: Identifiable {
  let id: String
  let name: String
  let accent: CalendarCategory
}

@MainActor final class Book: ObservableObject {
  @Published private(set) var events: [PlanEvent] = []
  @Published private(set) var ready = false
  @Published private(set) var viewingZone = TimeZone.current
  func refreshViewingZone() { viewingZone = TimeZone.current; refreshLocalNotices() }
  @Published var error: String?
  @Published private(set) var workspace = CalendarWorkspace()
  @Published var workspaceError: String?
  private var workspaceReady = false

  let initialDay: Date
  let noticeController: CalendarNoticeController
  private let file: EventFile
  private let backupFile: EventFile
  private let automaticBackups: CalendarDailyBackups
  @Published private(set) var automaticBackupPoints: [CalendarDailyBackups.Point] = []
  @Published private(set) var automaticBackupFailure: String?
  private let workspaceFile: CalendarWorkspaceFile
  private let previewWorkspace: CalendarWorkspace?
  private let fixtureDay: Date?
  let timetableMinute: Int?
  private let previewEntries: [PlanEvent]
  var homeToday: Date { fixtureDay ?? Days.today }
  var currentInstant: Date {
    if let fixtureDay, let timetableMinute,
       let instant = CalendarWallTime.instant(fixtureDay, minute: timetableMinute, in: viewingZone) {
      return instant
    }
    return Date()
  }
  var currentMinute: Int {
    if let timetableMinute { return timetableMinute }
    let parts = Calendar.current.dateComponents([.hour, .minute], from: Date())
    return (parts.hour ?? 0) * 60 + (parts.minute ?? 0)
  }
  var calendarChoices: [LocalCalendarChoice] {
    CalendarCategory.allCases.map { LocalCalendarChoice(id: $0.rawValue, name: $0.title, accent: $0) }
      + workspace.calendars.map { LocalCalendarChoice(id: $0.id.uuidString, name: $0.name, accent: $0.accent) }
  }
  var visibleKeys: Set<String> { workspace.visible ?? Set(calendarChoices.map(\.id)) }
  var preferredScheme: ColorScheme? {
    switch workspace.preferences.theme {
    case "dark": return .dark
    case "light": return .light
    default: return nil
    }
  }
  func calendarKey(_ event: PlanEvent) -> String {
    if let id = event.calendarID, workspace.calendars.contains(where: { $0.id == id }) {
      return id.uuidString
    }
    return event.displayCategory.rawValue
  }
  func calendarName(_ event: PlanEvent) -> String {
    calendarChoices.first { $0.id == calendarKey(event) }?.name ?? "Local Calendar"
  }
  func clock(_ minute: Int) -> String {
    CalendarClock.text(minute, twelveHour: workspace.preferences.twelveHour)
  }
  func timeRange(_ event: PlanEvent) -> String {
    guard let start = event.start, let end = event.end else { return "All day" }
    return clock(start) + " – " + clock(end)
  }
  init() {
    let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    var folder = support.appendingPathComponent("GrapseeCalendar", isDirectory: true)
    var day: Date?
    var fixedMinute: Int?
    var preview: [PlanEvent] = []
    var extras: CalendarWorkspace?
    #if DEBUG && targetEnvironment(simulator)
      if let raw = ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"] {
        guard let fixture = UUID(uuidString: raw) else {
          preconditionFailure("Calendar UI fixture requires a UUID")
        }
        folder = support.appendingPathComponent("GrapseeCalendarUITests", isDirectory: true)
          .appendingPathComponent(fixture.uuidString, isDirectory: true)
        if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_EDITOR_PREVIEW"] == "1" {
          folder = support.appendingPathComponent("GrapseeCalendarEditorUITests", isDirectory: true)
            .appendingPathComponent(fixture.uuidString, isDirectory: true)
          day = Days.date("2027-01-12")!
          fixedMinute = 540
          preview = Self.referenceFixture(agenda: true)
          preview[1].location = "Sample Workshop"
          preview[1].url = "https://example.com/workshop"
          preview += [
            PlanEvent(id: UUID(), title: "Prototype Review: Follow-up", day: "2027-01-21",
              start: 840, end: 930, notes: "Synthetic follow-up", category: .work, location: "Sample Workshop"),
            PlanEvent(id: UUID(), title: "Prototype Review: Notes", day: "2026-12-15",
              start: 600, end: 660, notes: "Synthetic previous notes", category: .work, location: "Sample Studio"),
          ]
          extras = Self.referenceWorkspace(preview)
        } else if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_TIMETABLE_PREVIEW"] == "1" {
          folder = support.appendingPathComponent("GrapseeCalendarTimetableUITests", isDirectory: true)
            .appendingPathComponent(fixture.uuidString, isDirectory: true)
          day = Days.date("2027-01-12")!
          fixedMinute = 624
          preview = Self.referenceFixture(agenda: true, timetable: true)
        } else if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_AGENDA_PREVIEW"] == "1" {
          folder = support.appendingPathComponent("GrapseeCalendarAgendaUITests", isDirectory: true)
            .appendingPathComponent(fixture.uuidString, isDirectory: true)
          day = Days.date("2027-01-12")!
          preview = Self.referenceFixture(agenda: true)
        } else if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_HOME_PREVIEW"] == "1" {
          day = Days.date("2027-01-12")!
          preview = Self.referenceFixture()
        } else {
          day = Days.date("2032-02-29")!
        }
      }
    #endif
    #if DEBUG && targetEnvironment(simulator)
    if let fixture = day {
      let instant = CalendarWallTime.instant(fixture, minute: fixedMinute ?? 540, in: TimeZone.current) ?? Date()
      noticeController = CalendarNoticeController.fixture(folder: folder, now: instant,
        allowed: ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_NOTICE_PERMISSION"] != "deny")
    } else { noticeController = CalendarNoticeController.production }
    #else
    noticeController = CalendarNoticeController.production
    #endif
    fixtureDay = day
    timetableMinute = fixedMinute
    initialDay = day ?? Days.today
    previewEntries = preview
    file = EventFile(url: folder.appendingPathComponent("events-v1.json"))
    backupFile = EventFile(url: folder.appendingPathComponent("manual-event-backup-v1.json"))
    automaticBackups = CalendarDailyBackups(folder: folder.appendingPathComponent("automatic-event-backups-v1", isDirectory: true))
    workspaceFile = CalendarWorkspaceFile(url: folder.appendingPathComponent("workspace-v1.json"))
    previewWorkspace = extras
  }
  func open() {
    do {
      if let previewWorkspace, !FileManager.default.fileExists(atPath: workspaceFile.url.path) {
        try workspaceFile.write(previewWorkspace)
      }
      workspace = try workspaceFile.read()
      workspaceReady = true
      workspaceError = nil
    } catch {
      workspaceReady = false
      workspaceError = "Calendar settings could not be opened. The saved file has not been replaced."
    }
    do {
      if !previewEntries.isEmpty && !FileManager.default.fileExists(atPath: file.url.path) {
        try file.write(previewEntries)
      }
      let saved = try file.read()
      events = workspaceReady
        ? CalendarEventRecovery.remap(saved, allowedCalendars: Set(workspace.calendars.map(\.id)))
        : saved
      ready = true
      error = nil
    } catch {
      ready = false
      self.error = "Your calendar could not be opened. Your saved file has not been replaced."
    }
    refreshAutomaticBackups(force: true)
    refreshLocalNotices()
  }

  func refreshLocalNotices() {
    noticeController.submit(events, prefs: workspace.preferences.localNotices ?? CalendarLocalNoticePreferences(),
                            zone: viewingZone, available: ready && workspaceReady)
  }

  #if DEBUG && targetEnvironment(simulator)
    private static func referenceWorkspace(_ events: [PlanEvent]) -> CalendarWorkspace {
      let studio = CustomCalendar(name: "Sample Studio", accent: .work)
      var result = CalendarWorkspace()
      result.calendars = [studio, CustomCalendar(name: "Sample Projects", accent: .focus)]
      result.focusSets = [
        CalendarFocusSet(name: "Sample Work", keys: ["work", studio.id.uuidString]),
        CalendarFocusSet(name: "Sample Free Time", keys: ["personal", "focus"]),
      ]
      result.templates = events.prefix(4).enumerated().map { index, event in
        CalendarTemplate(event: event, uses: index == 0 ? 2 : 0)
      }
      return result
    }

    private static func referenceFixture(agenda: Bool = false, timetable: Bool = false) -> [PlanEvent] {
      let selected = "2027-01-12"
      func entry(_ number: Int, _ title: String, _ notes: String, _ day: String,
                 _ start: Int?, _ end: Int?, _ category: CalendarCategory) -> PlanEvent {
        PlanEvent(id: UUID(uuidString: String(format: "00000000-0000-4000-8000-%012d", number))!,
                  title: title, day: day, start: start, end: end, notes: notes, category: category)
      }
      var events = [
        entry(1, "Morning Review & Plan", "Sample desk / Outline A", selected, 510, 555, .work),
        entry(2, "Prototype Walkthrough: Button States", "Compare draft states for a sample task",
              selected, 600, 690, .work),
        entry(3, "Midday music break", "Practice a new rhythm", selected, 750, 810, .personal),
        entry(4, "Reading Hour: Color and Typography", "Read one sample chapter", selected, 900, 990, .focus),
      ]
      if agenda {
        // Fictional data, isolated from the normal calendar and Month fixture.
        events += [
          entry(5, "Earlier sample plan", "", "2027-01-11", 540, 570, .general),
          entry(6, "Weekly Build Review", "Call / Project Notes", "2027-01-13", 540, 600, .work),
          entry(7, "Afternoon Reading", "Library nook", "2027-01-13", 840, 900, .personal),
          entry(8, "Project Welcome Session", "Video call", "2027-01-14", 660, 720, .work),
          entry(9, "Planning Debrief", "Team space", "2027-01-15", 630, 690, .work),
          entry(10, "Evening Music & Puzzles", "Neighborhood Café", "2027-01-15", 1110, 1260, .personal),
        ]
        if timetable {
          events += [
            entry(21, "Quarterly Notes", "Planning desk", selected, nil, nil, .work),
            entry(22, "Iteration Four", "", "2027-01-14", nil, nil, .work),
            entry(23, "Planning Sync", "Design room", "2027-01-11", 600, 660, .work),
            entry(24, "Afternoon Check-in", "", "2027-01-11", 900, 960, .work),
            entry(25, "Demo Rehearsal", "", "2027-01-14", 930, 1020, .work),
            entry(26, "Morning Walk", "", "2027-01-16", 600, 690, .personal),
            entry(27, "Studio Sketches", "", "2027-02-08", 720, 780, .focus),
            entry(28, "Book Swap", "", "2027-04-04", nil, nil, .personal),
            entry(29, "Resource Review", "", "2027-08-18", 540, 600, .work),
            entry(30, "Community Walk", "", "2027-11-12", nil, nil, .personal),
          ]
        }
        return events
      }
      for date in [1, 5, 6, 7, 8, 13, 15, 18, 19, 21, 25, 26, 27, 28] {
        for (index, category) in [CalendarCategory.work, .personal, .focus].enumerated()
          where date != 18 || category != .personal
        {
          events.append(entry(100 + date * 10 + index, category.title + " sample", "",
                              String(format: "2027-01-%02d", date), nil, nil, category))
        }
      }
      return events
    }
  #endif

  func commitWorkspace(_ next: CalendarWorkspace) -> Bool {
    guard workspaceReady else { return false }
    do {
      let noticePreferenceChanged = workspace.preferences.localNotices != next.preferences.localNotices
      let backupPreferenceChanged = (workspace.preferences.automaticEventBackups == true)
        != (next.preferences.automaticEventBackups == true)
      try workspaceFile.write(next)
      workspace = next
      workspaceError = nil
      if backupPreferenceChanged { refreshAutomaticBackups(force: true) }
      if noticePreferenceChanged { refreshLocalNotices() }
      return true
    } catch {
      workspaceError = "Could not save Calendar settings."
      return false
    }
  }

  var storageBytes: Int64 {
    [file.url, workspaceFile.url, backupFile.url].reduce(Int64(0)) { sum, url in
      sum + Int64((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)
    } + automaticBackupPoints.reduce(Int64(0)) { $0 + $1.byteCount }
  }
  var backupDate: Date? { try? backupFile.url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate }
  var savedPlaces: [String] {
    Array(Set(events.compactMap(\.location).filter { !$0.isEmpty })).sorted { $0.localizedCompare($1) == .orderedAscending }
  }
  func verifyLocal() throws {
    _ = try file.read()
    _ = try workspaceFile.read()
    if backupDate != nil { _ = try EventFile.decode(Data(contentsOf: backupFile.url)) }
    for point in try automaticBackups.points() { _ = try automaticBackups.read(point.day) }
  }

  func refreshAutomaticBackups(force: Bool = false) {
    guard ready && workspaceReady else { return }
    let enabled = workspace.preferences.automaticEventBackups == true
    if !force && (!enabled || (automaticBackupPoints.first?.day == Days.key(Date()) && automaticBackupFailure == nil)) {
      return
    }
    do {
      if enabled { automaticBackupPoints = try automaticBackups.record(events) }
      else { automaticBackupPoints = try automaticBackups.points() }
      automaticBackupFailure = nil
    } catch {
      automaticBackupFailure = "Automatic backups could not be verified or saved. The current calendar is separate from its backups."
      if let actual = try? automaticBackups.points() { automaticBackupPoints = actual }
    }
  }

  private func preserveBeforeDestructiveChange() throws {
    guard ready && workspaceReady else { throw Problem("Open your saved calendar and settings before changing it.") }
    guard workspace.preferences.automaticEventBackups == true else { return }
    do {
      automaticBackupPoints = try automaticBackups.record(events)
      automaticBackupFailure = nil
    } catch {
      automaticBackupFailure = "Automatic backups could not be verified or saved."
      throw Problem("Could not preserve today's automatic backup. Saved events were not replaced.")
    }
  }

  func makeEventBackup() throws {
    guard ready else { throw Problem("Open the saved calendar before creating a backup.") }
    try backupFile.write(events)
  }
  func restoreEventBackup() throws {
    guard FileManager.default.fileExists(atPath: backupFile.url.path) else { throw Problem("No event backup found.") }
    let saved = try EventFile.decode(Data(contentsOf: backupFile.url))
    try preserveBeforeDestructiveChange()
    guard commit(CalendarEventRecovery.remap(saved, allowedCalendars: Set(workspace.calendars.map(\.id)))) else { throw Problem("Could not restore the backup. Saved events were not replaced.") }
  }

  func restoreAutomaticBackup(_ day: String) throws {
    let saved = try automaticBackups.read(day)
    try preserveBeforeDestructiveChange()
    guard commit(CalendarEventRecovery.remap(saved, allowedCalendars: Set(workspace.calendars.map(\.id)))) else { throw Problem("Could not restore the automatic backup. Saved events were not replaced.") }
  }

  func clearSavedEvents() throws {
    try preserveBeforeDestructiveChange()
    guard commit([]) else { throw Problem("Could not erase events. Saved events were not replaced.") }
  }

  func commit(_ next: [PlanEvent]) -> Bool {
    guard ready && workspaceReady else { return false }
    do {
      let recovered = CalendarEventRecovery.remap(next, allowedCalendars: Set(workspace.calendars.map(\.id)))
      try file.write(recovered)
      events = recovered.sorted(by: PlanEvent.ordered)
      refreshAutomaticBackups()
      refreshLocalNotices()
      return true
    } catch { return false }
  }
}
private enum Mode: String, CaseIterable {
  case month = "Month", agenda = "Agenda", day = "Day", threeDays = "3-Day", week = "Week", year = "Year"

  var isTimeline: Bool { self == .day || self == .threeDays || self == .week }
  var pinsHeader: Bool { self == .agenda || self == .year || isTimeline }
  var menuTitle: String {
    switch self {
    case .month: return "Month View"
    case .agenda: return "Agenda View"
    case .day: return "Day Timeline"
    case .threeDays: return "3-Day View"
    case .week: return "Week View"
    case .year: return "Year Overview"
    }
  }
  var menuIcon: String {
    switch self {
    case .month: return "calendar"
    case .agenda: return "list.bullet"
    case .day: return "clock"
    case .threeDays: return "rectangle.split.3x1"
    case .week: return "calendar.day.timeline.left"
    case .year: return "circle.grid.3x3.fill"
    }
  }
  var menuDetail: String {
    switch self {
    case .month: return "Month grid with event markers"
    case .agenda: return "Chronological list of events"
    case .day: return "24-hour timeline for one day"
    case .threeDays: return "Three side-by-side days"
    case .week: return "Seven-day calendar timeline"
    case .year: return "Twelve tappable month grids"
    }
  }
}
private enum HomePanel: String, Identifiable {
  case search, calendars, templates, settings, profile, appearance, alerts
  var id: String { rawValue }
}
private struct EditItem: Identifiable {
  let id: UUID
  let existing: PlanEvent?
  let day: Date
  var suggestedStart: Int? = nil
  var prototype: PlanEvent? = nil
  var asTemplate = false
  var templateID: UUID? = nil
}
private extension CalendarCategory {
  var title: String {
    switch self {
    case .general: return "General"
    case .work: return "Work"
    case .personal: return "Personal"
    case .focus: return "Focus"
    }
  }
  var accent: Color {
    switch self {
    case .general: return Color(red: 0.43, green: 0.49, blue: 0.55)
    case .work: return Color(red: 0.50, green: 0.61, blue: 0.86)
    case .personal: return Color(red: 0.51, green: 0.73, blue: 0.61)
    case .focus: return Color(red: 0.68, green: 0.55, blue: 0.82)
    }
  }
}
private struct CalendarLayersGlyph: Shape {
  func path(in rect: CGRect) -> Path {
    let w = rect.width / 24
    let h = rect.height / 24
    func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
      CGPoint(x: rect.minX + x * w, y: rect.minY + y * h)
    }
    var path = Path()
    path.move(to: point(2, 7))
    path.addLine(to: point(12, 2))
    path.addLine(to: point(22, 7))
    path.addLine(to: point(12, 12))
    path.closeSubpath()
    for y in [CGFloat(12), 17] {
      path.move(to: point(2, y))
      path.addLine(to: point(12, y + 5))
      path.addLine(to: point(22, y))
    }
    return path
  }
}
@MainActor
struct CalendarHome: View {
  @ObservedObject var book: Book
  @State private var day: Date
  @State private var mode: Mode = .month
  @State private var editing: EditItem?
  @State private var detail: PlanEvent?
  @State private var panel: HomePanel?
  @State private var pendingPanel: HomePanel?
  @State private var returnsToProfile = false
  @State private var panelEditor: EditItem?
  @State private var utility: CalendarUtility?
  @State private var utilityPending: CalendarUtility?
  @State private var commandPending: CalendarCommand?
  @State private var reopenSettings = false
  @State private var showingQuickText = false
  @State private var exportAll = false
  @State private var jumpDay: Date
  @State private var showingJump = false
  @State private var showingViews = false
  @State private var agendaScrollRequest = 0
  @Environment(\.scenePhase) private var scenePhase
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .body) private var dayFont: CGFloat = 13.5
  @ScaledMetric(relativeTo: .headline) private var titleFont: CGFloat = 18.0
  @ScaledMetric(relativeTo: .body) private var baseEventFont: CGFloat = 13.0
  private var eventFont: CGFloat { baseEventFont * CGFloat(book.workspace.preferences.visibleEventText.multiplier) }
  @ScaledMetric(relativeTo: .caption) private var smallFont: CGFloat = 11.0
  @ScaledMetric(relativeTo: .body) private var dayRowUnit: CGFloat = 51.4

  init(book: Book) {
    self.book = book
    _day = State(initialValue: book.initialDay)
    _jumpDay = State(initialValue: book.initialDay)
  }

  private var dark: Bool { (book.preferredScheme ?? savedAppearance ?? scheme) == .dark }
  private var palette: CalendarThemePalette { .init(dark: dark, accent: book.workspace.preferences.visibleAccentTheme) }
  private var paper: Color { palette.base }
  private var agendaPaper: Color { palette.page }
  private var cardPaper: Color { palette.tile }
  private var segmentPaper: Color { palette.inset }
  private var rule: Color { palette.line }
  private var blue: Color { palette.accentInk }
  private var tileFill: LinearGradient {
    LinearGradient(
      colors: palette.actionGradient,
      startPoint: .topLeading, endPoint: .bottomTrailing
    )
  }
  private var fabFill: LinearGradient {
    LinearGradient(
      colors: [palette.actionGradient[0], palette.action],
      startPoint: .topLeading, endPoint: .bottomTrailing
    )
  }
  private var mutedBlue: Color { palette.accentInk }
  private var today: Date { book.homeToday }
  private var storedVisible: [PlanEvent] { book.events.filter { book.visibleKeys.contains(book.calendarKey($0)) } }
  private var showWeekNumbers: Bool { book.workspace.preferences.showWeekNumbers ?? false }
  private var filtered: [PlanEvent] {
    let start: Date
    let end: Date
    switch mode {
    case .month:
      let dates = Days.homeMonthDates(day, mondayFirst: book.workspace.preferences.mondayFirst)
      start = dates.first.flatMap { Days.date(Days.key($0)) } ?? (DatesForYear.first(1900) ?? day)
      end = dates.last.flatMap { Days.date(Days.key($0)) } ?? (Days.date("2100-12-31") ?? day)
    case .day, .threeDays, .week:
      start = timelineDates.first ?? day; end = timelineDates.last ?? day
    case .year:
      let year = Days.calendar.component(.year, from: day)
      start = DatesForYear.first(year) ?? day
      end = Days.date(String(format: "%04d-12-31", year)) ?? day
    case .agenda:
      start = day
      end = min(Days.calendar.date(byAdding: .year, value: 1, to: day) ?? day, Days.date("2100-12-31")!)
    }
    return CalendarOccurrence.visible(storedVisible, start: start, end: end, viewingZone: book.viewingZone, keepFutureOneOffs: mode == .agenda, keepFutureSeries: mode == .agenda)
  }
  private var byDay: [String: [PlanEvent]] { Dictionary(grouping: filtered, by: \.day) }
  private var toolbarTitle: String {
    switch mode {
    case .agenda: return "Agenda"
    case .day: return Days.display(day, "EEEEMMMd")
    case .year: return String(Days.calendar.component(.year, from: day))
    default: return Days.display(day, "MMMMyyyy")
    }
  }
  private var navigationUnit: String {
    switch mode {
    case .day: return "day"
    case .threeDays: return "three days"
    case .week: return "week"
    case .year: return "year"
    default: return "month"
    }
  }
  private var timelineDates: [Date] {
    switch mode {
    case .day: return [day]
    case .threeDays: return Days.consecutive(from: day, count: 3)
    case .week:
      let offset = (Days.calendar.component(.weekday, from: day) + (book.workspace.preferences.mondayFirst ? 5 : 6)) % 7
      guard let start = Days.calendar.date(byAdding: .day, value: -offset, to: day) else { return [day] }
      let dates = (0..<7).compactMap { Days.calendar.date(byAdding: .day, value: $0, to: start) }
      return dates.filter { Days.date(Days.key($0)) != nil }
    default: return []
    }
  }
  private static let agendaTop = "calendar.agenda.scroll.top"
  private var monthKey: String { Days.monthKey(day) }

  var body: some View {
    NavigationStack {
      GeometryReader { viewport in
        homeSurface(viewportSize: viewport.size)
      }
      .toolbar(.hidden, for: .navigationBar)
    }
    .tint(blue)
    .task { book.open() }
    .onReceive(NotificationCenter.default.publisher(for: .NSSystemTimeZoneDidChange)) { _ in book.refreshViewingZone() }
    .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
      book.refreshViewingZone()
    }
    .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in
      if book.ready { book.refreshViewingZone() } else { book.open() }
    }
    .onChange(of: scenePhase) { phase in
      if phase == .active {
        book.refreshViewingZone()
        book.refreshAutomaticBackups(force: true)
      }
    }
    .fullScreenCover(item: $editing) { item in
      Editor(item: item, book: book) { newDay in
        if mode != .agenda { day = newDay }
        editing = nil
      }
    }
    .fullScreenCover(item: $panel, onDismiss: {
      if let next = utilityPending { utilityPending = nil; utility = next }
      else if let next = pendingPanel { pendingPanel = nil; panel = next }
    }) { item in panelView(item) }
    .fullScreenCover(item: $utility, onDismiss: {
      if let command = commandPending {
        commandPending = nil; reopenSettings = false; returnsToProfile = false; perform(command)
      } else if reopenSettings { reopenSettings = false; panel = .settings }
      else if returnsToProfile { returnsToProfile = false; panel = .profile }
    }) { item in
      CalendarUtilityScreen(book: book, kind: item, onDone: { utility = nil },
        onNew: { commandPending = .new; utility = nil },
        onCommand: { command in commandPending = command; utility = nil })
    }
    .fullScreenCover(item: $detail) { item in
      EventDetail(id: item.id, onBack: { detail = nil }, book: book, presentedOccurrence: item)
    }
    .calendarMenuHost()
    .calendarOverlay(showingViews, height: 400, close: { showingViews = false }) {
      VStack(spacing: 0) {
        switchMenu
        CalendarWarmCancel { showingViews = false }.padding(.horizontal, 14)
      }
    }
    .calendarOverlay(showingJump, height: 490, close: { showingJump = false }) {
      CalendarJumpPanel(current: day, today: today, mode: mode, cancel: { showingJump = false },
                        go: { next in selectDay(next); showingJump = false }, selected: jumpDay)
    }
    .calendarOverlay(showingQuickText, height: 455, close: { showingQuickText = false }) {
      CalendarNaturalQuickAdd(book: book, selectedDate: day, cancel: { showingQuickText = false },
        finished: { result in selectDay(result); showingQuickText = false })
    }
    .calendarConfirmation("Calendar unavailable", message: book.error ?? "", shown: book.error != nil,
                          cancel: nil, close: { book.error = nil })
  }

  private func homeSurface(viewportSize: CGSize) -> some View {
    VStack(spacing: 0) {
      if mode.pinsHeader {
        header(viewportWidth: viewportSize.width)
        separator
      }
      Group {
        if mode.isTimeline {
          CalendarTimeGrid(
            dates: timelineDates, selected: day, today: today, fixedMinute: book.timetableMinute,
            entriesByDay: byDay, viewportWidth: viewportSize.width, scrollReset: agendaScrollRequest,
            twelveHour: book.workspace.preferences.twelveHour,
            weekNumber: mode == .week && showWeekNumbers ? weekNumber(day) : nil,
            calendarName: book.calendarName, eventText: book.workspace.preferences.visibleEventText,
            onSelect: { date in day = date },
            onOpenDay: { date in selectDay(date); mode = .day },
            onOpen: editEvent,
            onAdd: addTimedEvent
          ).id(mode)
        } else if mode == .year {
          // The year view scrolls its grid but keeps the result count with its footer.
          content(viewportSize: viewportSize)
        } else {
          ScrollViewReader { proxy in
            ScrollView {
              if mode.pinsHeader {
                content(viewportSize: viewportSize)
              } else {
                VStack(spacing: 0) {
                  header(viewportWidth: viewportSize.width)
                  separator
                  content(viewportSize: viewportSize)
                }
              }
            }
            .id(mode)
            .background {
              if mode == .agenda {
                LinearGradient(
                  colors: [agendaPaper, palette.raisedBase],
                  startPoint: .topLeading, endPoint: .bottomTrailing
                )
              } else { mode == .month ? agendaPaper : paper }
            }
            .onChange(of: agendaScrollRequest) { _ in
              if mode == .agenda { proxy.scrollTo(Self.agendaTop, anchor: .top) }
            }
          }
        }
      }
      .overlay(alignment: .bottomTrailing) {
        if book.ready && !typeSize.isAccessibilitySize {
          Button(action: addEvent) {
            Image(systemName: "plus").font(.system(size: 20, weight: .medium))
              .foregroundStyle(.white)
              .frame(width: 44, height: 44)
              .background(fabFill, in: Circle())
              .shadow(color: blue.opacity(0.28), radius: 5, y: 4)
          }.buttonStyle(.plain).accessibilityLabel("New event")
            .accessibilityIdentifier("calendar.fab").padding(.trailing, 14).padding(.bottom, 9)
        }
      }
    }
    .safeAreaInset(edge: .bottom, spacing: 0) { quickAdd }
    .background(paper.ignoresSafeArea())
  }

  private var separator: some View {
    Rectangle().fill(rule).frame(height: 0.65).accessibilityHidden(true)
  }

  private func header(viewportWidth: CGFloat) -> some View {
    let large = typeSize.isAccessibilitySize
    let toolbarHeight: CGFloat = large ? 44 : 32
    // Native status and navigation insets stay outside the app's toolbar.
    let iconWidth: CGFloat = large ? 44 : min(38, max(33, viewportWidth / 10.6))
    return VStack(alignment: .leading, spacing: large ? 4 : 0) {
      HStack(spacing: 0) {
        CalendarWarmMenu(toolbarTitle) {
          Button { selectDay(adjacentDate(-1)) } label: {
            Label("Previous " + navigationUnit, systemImage: "chevron.left")
          }.disabled(adjacentDate(-1) == day)
          Button { selectDay(adjacentDate(1)) } label: {
            Label("Next " + navigationUnit, systemImage: "chevron.right")
          }.disabled(adjacentDate(1) == day)
          Button { jumpDay = day; showingJump = true } label: {
            Label("Jump to date", systemImage: "calendar")
          }.accessibilityIdentifier("calendar.jump.open")
          Button { showingViews = true } label: {
            Label("Switch Calendar View", systemImage: "rectangle.split.3x1")
          }.accessibilityIdentifier("calendar.view-menu.open")
          Button { showingQuickText = true } label: {
            Label("Natural Language Quick Add", systemImage: "text.badge.plus")
          }.accessibilityIdentifier("calendar.quick-text.open")
          Button { panel = .templates } label: {
            Label("Event Templates", systemImage: "doc.on.doc")
          }.accessibilityIdentifier("calendar.templates.open")
        } label: {
          HStack(spacing: 6) {
            Text(toolbarTitle).font(.system(size: titleFont, weight: .semibold))
            Image(systemName: "chevron.down").font(.system(size: 9, weight: .medium))
              .foregroundStyle(.secondary).accessibilityHidden(true)
          }.frame(minHeight: toolbarHeight).contentShape(Rectangle())
        }.foregroundStyle(.primary)
          .accessibilityLabel(toolbarTitle)
          .accessibilityValue(mode == .agenda ? Days.display(day, "MMM d yyyy") : "")
          .accessibilityHint("Open date navigation")
          .accessibilityIdentifier("calendar.month")
        Spacer(minLength: 0)
        toolbarButton("Search events", id: "calendar.search", width: iconWidth, height: toolbarHeight) {
          panel = .search
        } glyph: {
          Image(systemName: "magnifyingglass").font(.system(size: 18, weight: .regular))
        }.keyboardShortcut("f", modifiers: .command)
        toolbarButton("Calendar categories", id: "calendar.layers", width: iconWidth, height: toolbarHeight) {
          panel = .calendars
        } glyph: {
          CalendarLayersGlyph()
            .stroke(style: StrokeStyle(lineWidth: 1.35, lineCap: .round, lineJoin: .round))
            .frame(width: 20, height: 20)
        }
        toolbarButton("Account and settings", id: "calendar.profile.open", width: iconWidth, height: toolbarHeight) {
          panel = .profile
        } glyph: {
          Image(systemName: "person.fill")
            .font(.system(size: 13, weight: .medium))
            .foregroundStyle(palette.muted)
            .frame(width: 24, height: 24)
            .background(
              palette.badge, in: Circle()
            )
        }
      }.padding(.trailing, -6)
      Button {
        selectDay(today)
      } label: {
        Text("Today").font(.system(size: smallFont, weight: .semibold)).foregroundStyle(mutedBlue)
          .padding(.horizontal, 11).padding(.vertical, 5)
          .background(blue.opacity(dark ? 0.27 : 0.10), in: Capsule())
          .frame(minHeight: typeSize.isAccessibilitySize ? 44 : 25, alignment: .leading)
          .contentShape(Rectangle().inset(by: -7))
      }.buttonStyle(.plain).accessibilityIdentifier("calendar.today")
        .keyboardShortcut("t", modifiers: .command)
      modeStrip.padding(.top, 7).padding(.bottom, 10)

    }
    .foregroundStyle(.primary).padding(.horizontal, 14).padding(.top, 1)
    .frame(maxWidth: .infinity, alignment: .leading)
    .background(paper)
  }

  private func toolbarButton<Glyph: View>(
    _ label: String, id: String, width: CGFloat, height: CGFloat,
    action: @escaping () -> Void, @ViewBuilder glyph: () -> Glyph
  ) -> some View {
    Button(action: action) {
      glyph()
        .frame(width: width, height: height)
        .contentShape(Rectangle().inset(by: -3))
    }.buttonStyle(.plain).accessibilityLabel(label).accessibilityIdentifier(id)
  }

  private var modeStrip: some View {
    Group {
      if typeSize.isAccessibilitySize {
        ScrollView(.horizontal, showsIndicators: false) {
          HStack(spacing: 1) {
            ForEach(Mode.allCases, id: \.self) { modeButton($0, fills: false) }
          }
        }
      } else {
        HStack(spacing: 0) {
          ForEach(Mode.allCases, id: \.self) { option in
            if option != .month {
              Rectangle().fill(rule).frame(width: 0.65, height: 13).accessibilityHidden(true)
            }
            modeButton(option, fills: true)
          }
        }
      }
    }
    .padding(2)
    .background(segmentPaper, in: RoundedRectangle(cornerRadius: 14))
    .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(rule, lineWidth: 0.7).allowsHitTesting(false) }
  }

  private var switchMenu: some View {
    CalendarViewMenu(mode: mode, showWeekNumbers: showWeekNumbers, onSelect: { choice in
      showingViews = false
      mode = choice
    }, onToggleWeekNumbers: {
      var next = book.workspace
      next.preferences.showWeekNumbers = !showWeekNumbers
      if !book.commitWorkspace(next) { book.error = book.workspaceError ?? "Could not save week numbers." }
    })
  }

  private func weekNumber(_ date: Date) -> Int {
    var cal = Days.calendar
    cal.firstWeekday = book.workspace.preferences.mondayFirst ? 2 : 1
    cal.minimumDaysInFirstWeek = book.workspace.preferences.mondayFirst ? 4 : 1
    return cal.component(.weekOfYear, from: date)
  }

  private func modeButton(_ option: Mode, fills: Bool) -> some View {
    Button {
      if mode == option { showingViews = true } else { mode = option }
    } label: {
      Text(option.rawValue)
        .font(.system(size: smallFont + 0.5, weight: mode == option ? .semibold : .regular))
        .lineLimit(1).minimumScaleFactor(0.8)
        .padding(.horizontal, fills ? 1 : 9).padding(.vertical, 5)
        .frame(maxWidth: fills ? .infinity : nil, minHeight: 26)
        .foregroundStyle(mode == option ? Color.white : Color.primary)
        .background {
        if mode == option { RoundedRectangle(cornerRadius: 11).fill(tileFill) }
      }
        .contentShape(Rectangle())
    }.buttonStyle(.plain).accessibilityAddTraits(mode == option ? .isSelected : [])
      .accessibilityIdentifier("calendar.mode." + option.rawValue)
      .keyboardShortcut(KeyEquivalent(Character(String((Mode.allCases.firstIndex(of: option) ?? 0) + 1))),
                        modifiers: .command)
  }

  @ViewBuilder private func content(viewportSize: CGSize) -> some View {
    switch mode {
    case .month:
      monthGrid(viewportSize: viewportSize)
      separator
      agendaSection(day, entries: byDay[Days.key(day)] ?? [], dayTitle: true)
    case .agenda:
      agendaTimeline
    case .day, .threeDays, .week:
      EmptyView() // Time grids own their pinned headers and scroll bounds.
    case .year:
      CalendarYearOverview(day: day, events: filtered, mondayFirst: book.workspace.preferences.mondayFirst) { date in
        selectDay(date)
        mode = .month
      }
    }
  }

  private func monthGrid(viewportSize: CGSize) -> some View {
    // Keep the six-week rhythm and reserve agenda room on shorter phones.
    // At accessibility sizes the view scrolls rather than shrinking the grid.
    let density = book.workspace.preferences.visibleMonthDensity
    let preferred = dayRowUnit * min(460, viewportSize.width) / 402
    // Normal-density estimate: toolbar, weekday labels, four rows of agenda,
    // and the quick-add control. Overflow remains scrollable.
    let nonWeekBudget: CGFloat = 469
    let compactLimit = (viewportSize.height - nonWeekBudget) / 6
    let baseline = max(44, typeSize.isAccessibilitySize ? preferred : min(preferred, compactLimit))
    let rowHeight = baseline * CGFloat(density.rowScale)
    let dates = Days.homeMonthDates(day, mondayFirst: book.workspace.preferences.mondayFirst)
    let groupsByDay = byDay
    let labels = Days.weekdaySymbols(mondayFirst: book.workspace.preferences.mondayFirst)
    return LazyVGrid(
      columns: (showWeekNumbers ? [GridItem(.fixed(24), spacing: 0)] : [])
        + Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: 0
    ) {
      if showWeekNumbers {
        Text("Wk").font(.caption2).foregroundStyle(.secondary).accessibilityHidden(true)
      }
      ForEach(labels.indices, id: \.self) { i in
        Text(labels[i]).font(.system(size: smallFont))
          .foregroundStyle(.secondary).frame(height: 25).accessibilityHidden(true)
      }
      ForEach(dates.indices, id: \.self) { i in
        let date = dates[i]
        let key = Days.key(date)
        let entries = groupsByDay[key, default: []]
        if showWeekNumbers && i % 7 == 0 {
          Text(String(weekNumber(date))).font(.caption2).foregroundStyle(.secondary)
            .accessibilityLabel("Week " + String(weekNumber(date)))
            .accessibilityIdentifier("calendar.week-number." + key)
        }
        if Days.date(key) != nil {
          dayCell(date, entries: entries, rowHeight: rowHeight)
        } else {
          dayNumber(date, entries: [], selected: false, rowHeight: rowHeight)
            .opacity(0.50).accessibilityHidden(true)
        }
      }
    }.padding(.horizontal, 12).padding(.top, 4).padding(.bottom, 10)
      .background(paper)
      .accessibilityIdentifier("calendar.grid")
  }

  private func dayCell(_ date: Date, entries: [PlanEvent], rowHeight: CGFloat) -> some View {
    let selected = date == day
    let key = Days.key(date)
    return Button {
      day = date
    } label: {
      dayNumber(date, entries: entries, selected: selected, rowHeight: rowHeight)
    }.buttonStyle(.plain)
      .accessibilityLabel(Days.display(date, "EEEEMMMMdyyyy"))
      .accessibilityValue(eventCountText(entries))
      .accessibilityAddTraits(selected ? .isSelected : [])
      .accessibilityIdentifier("calendar.day." + key)
  }

  private func dayNumber(_ date: Date, entries: [PlanEvent], selected: Bool, rowHeight: CGFloat) -> some View {
    let currentMonth = Days.monthKey(date) == monthKey
    let categories = CalendarCategory.allCases.filter { category in entries.contains { $0.displayCategory == category } }
    let size = min(42, rowHeight - 3)
    return VStack(spacing: 4) {
      Text(String(Days.calendar.component(.day, from: date)))
        .font(.system(size: dayFont, weight: selected ? .semibold : .regular))
        .lineLimit(1).minimumScaleFactor(0.65)
        .foregroundStyle(selected ? Color.white : (currentMonth ? Color.primary : Color.secondary))
      HStack(spacing: 3) {
        ForEach(categories, id: \.self) { category in
          Circle().fill(selected && category == .work ? Color(red: 0.64, green: 0.78, blue: 1) : category.accent)
            .frame(width: 5.2, height: 5.2)
        }
      }.frame(height: 5.2).accessibilityHidden(true)
    }
    .frame(minWidth: size, minHeight: max(36, rowHeight - 10))
    .background {
      if selected {
        RoundedRectangle(cornerRadius: 11).fill(tileFill)
          .shadow(color: blue.opacity(0.20), radius: 4, y: 3)
      }
    }
    .frame(maxWidth: .infinity, minHeight: rowHeight)
    .contentShape(Rectangle())
  }

  private var agendaTimeline: some View {
    let start = Days.key(day)
    let grouped = byDay
    let dates = grouped.keys.filter { $0 >= start }.sorted()
    return VStack(spacing: 0) {
      Color.clear.frame(height: 0).accessibilityHidden(true).id(Self.agendaTop)
      LazyVStack(alignment: .leading, spacing: 11) {
        if !book.ready {
          Button("Retry opening calendar") { book.open() }.buttonStyle(.bordered)
        } else if dates.isEmpty {
          VStack(alignment: .leading, spacing: 5) {
            Text("No events from this date").font(.headline)
            Text("Add an event or choose an earlier date.").font(.subheadline).foregroundStyle(.secondary)
          }
          .frame(maxWidth: .infinity, alignment: .leading)
          .padding(12).background(card)
        } else {
          ForEach(dates, id: \.self) { key in
            if let date = Days.date(key) {
              let entries = grouped[key, default: []]
              VStack(alignment: .leading, spacing: 7) {
                agendaHeader(date, entries: entries, includesToday: true, showDuration: false)
                if date > (Days.calendar.date(byAdding: .year, value: 1, to: day) ?? day),
                   entries.contains(where: { $0.repeatRule != nil }) {
                  Text("Next occurrence of a later series · recurring listings within one year")
                    .font(.caption).foregroundStyle(.secondary)
                }
                VStack(spacing: 9) {
                  ForEach(entries, id: \.renderID) { event in
                    eventRow(event, reservesFAB: false, minimumHeight: 50)
                  }
                }
              }
            }
          }
        }
      }
      // Let the final card scroll clear of the floating add button.
      .padding(.horizontal, 14).padding(.top, 9).padding(.bottom, 60)
    }
    .frame(maxWidth: .infinity, alignment: .leading)
  }

  private func agendaSection(_ date: Date, entries: [PlanEvent], dayTitle: Bool) -> some View {
    VStack(alignment: .leading, spacing: 9) {
      agendaHeader(date, entries: entries, includesToday: dayTitle)
      if !book.ready {
        Button("Retry opening calendar") { book.open() }.buttonStyle(.bordered)
      } else if entries.isEmpty {
        VStack(alignment: .leading, spacing: 5) {
          Text("Nothing scheduled").font(.system(size: eventFont, weight: .semibold))
          Text("Add an event to plan this day.").font(.system(size: smallFont)).foregroundStyle(.secondary)
        }
        .padding(.horizontal, 10).padding(.vertical, 7)
        .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading).background(card)
      } else {
        ForEach(entries, id: \.renderID) { event in
          eventRow(event, reservesFAB: event.renderID == entries.last?.renderID && dayTitle)
        }
      }
    }.padding(.horizontal, 14).padding(.top, 14).padding(.bottom, 7)
      .frame(maxWidth: .infinity, alignment: .leading).background(agendaPaper)
  }

  private func eventCountText(_ entries: [PlanEvent]) -> String {
    let count = Set(entries.map(\.occurrenceIdentity)).count
    return count == 1 ? "1 event" : "\(count) events"
  }

  private func agendaHeader(
    _ date: Date, entries: [PlanEvent], includesToday: Bool, showDuration: Bool = true
  ) -> some View {
    let isToday = includesToday && date == today
    let count = eventCountText(entries)
    let minutes = entries.reduce(0) { $0 + $1.durationMinutes }
    let summary = showDuration && minutes > 0 ? count + " • " + duration(minutes) : count
    let dateFormat = Days.calendar.component(.year, from: date) == Days.calendar.component(.year, from: day) ? "EEEEMMMMd" : "EEEEMMMMdyyyy"
    let title = Text(Days.display(date, dateFormat) + (isToday ? " • Today" : ""))
      .font(.system(size: eventFont + 0.5, weight: .semibold))
      .accessibilityAddTraits(.isHeader)
      .accessibilityIdentifier("calendar.agenda.day." + Days.key(date))
    let meta = Text(summary).font(.system(size: smallFont)).foregroundStyle(.secondary)
      .accessibilityIdentifier(showDuration ? "calendar.summary" : "calendar.agenda.count." + Days.key(date))
    return Group {
      if typeSize.isAccessibilitySize {
        VStack(alignment: .leading, spacing: 3) { title; meta }
      } else {
        HStack(alignment: .firstTextBaseline) {
          title
          Spacer(minLength: 6)
          meta.fixedSize(horizontal: true, vertical: false)
        }
      }
    }.frame(minHeight: 22)
  }

  private var card: some View {
    RoundedRectangle(cornerRadius: 10)
      .fill(cardPaper)
      .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(rule, lineWidth: 0.7) }
      .shadow(color: .black.opacity(dark ? 0.13 : 0.09), radius: 1.4, y: 1.5)
  }

  private func eventRow(_ event: PlanEvent, reservesFAB: Bool, minimumHeight: CGFloat = 52) -> some View {
    let time = event.start.flatMap { start in event.end.map { clock(start) + " – " + clock($0) } } ?? "All day"
    let detail = [book.calendarName(event), event.projectionLabel ?? "", event.location ?? "", event.notes]
      .filter { !$0.isEmpty }.joined(separator: " • ")
    let times = VStack(alignment: .leading, spacing: 4) {
      Text(time).font(.system(size: smallFont, weight: .semibold)).monospacedDigit()
        .lineLimit(typeSize.isAccessibilitySize ? nil : 1).minimumScaleFactor(0.86)
      if event.durationMinutes > 0 {
        Text(duration(event.durationMinutes)).font(.system(size: smallFont))
          .foregroundStyle(.secondary)
      }
    }
    let words = VStack(alignment: .leading, spacing: 4) {
      Text(event.title).font(.system(size: eventFont, weight: .semibold))
        .lineLimit(typeSize.isAccessibilitySize ? nil : 1).minimumScaleFactor(0.92)
      Text(detail).font(.system(size: smallFont)).foregroundStyle(.secondary)
        .lineLimit(typeSize.isAccessibilitySize ? nil : 1).minimumScaleFactor(0.88)
    }
    return Button {
      editEvent(event)
    } label: {
      Group {
        if typeSize.isAccessibilitySize {
          VStack(alignment: .leading, spacing: 6) { words; times }
        } else {
          HStack(alignment: .center, spacing: 9) {
            times.frame(width: 74, alignment: .leading)
            RoundedRectangle(cornerRadius: 2).fill(event.displayCategory.accent)
              .frame(width: 3.5, height: 32).accessibilityHidden(true)
            words
          }
        }
      }
      .padding(.leading, 11).padding(.trailing, reservesFAB && !typeSize.isAccessibilitySize ? 43 : 9)
      .padding(.vertical, 7)
      .frame(maxWidth: .infinity, minHeight: minimumHeight, alignment: .leading)
      .contentShape(Rectangle())
      .background(card)
    }.buttonStyle(.plain)
      .accessibilityLabel([event.title, time, detail].joined(separator: ", "))
      .accessibilityIdentifier("calendar.event")
  }

  private var quickAddLabel: String {
    switch mode {
    case .agenda: return "Add event to Agenda…"
    case .year: return "Add event to \(Days.calendar.component(.year, from: day))…"
    case .threeDays, .week: return "Add event…"
    default: return "Add event for \(Days.display(day, "EEEE"))…"
    }
  }

  private var quickAdd: some View {
    VStack(spacing: 0) {
      separator
      Button(action: addEvent) {
        Label(
          quickAddLabel,
          systemImage: "plus"
        )
          .font(.system(size: eventFont)).foregroundStyle(.secondary)
          .padding(.horizontal, 11).frame(maxWidth: .infinity, minHeight: 35, alignment: .leading)
          .background(palette.field, in: RoundedRectangle(cornerRadius: 8))
          .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(rule, lineWidth: 0.65).allowsHitTesting(false) }
          .shadow(color: .black.opacity(dark ? 0.10 : 0.05), radius: 1.5, y: 1)
          .padding(.vertical, 5).contentShape(Rectangle())
      }.buttonStyle(.plain).disabled(!book.ready).accessibilityIdentifier("calendar.new")
        .keyboardShortcut("n", modifiers: .command)
        .padding(.horizontal, 14)
    }.background(paper.ignoresSafeArea(edges: .bottom))
  }

  @ViewBuilder private func panelView(_ choice: HomePanel) -> some View {
    switch choice {
    case .search:
      CalendarSearch(book: book, day: day, onBack: { panel = nil })
    case .calendars:
      workspacePanel(.calendars)
    case .templates:
      workspacePanel(.templates)
    case .settings:
      workspacePanel(.settings)
    case .appearance:
      workspacePanel(.appearance)
    case .profile:
      CalendarAccountPanel(book: book, hasTools: true, onBack: { panel = nil },
        settings: { openFromProfile(.settings) }, calendars: { openFromProfile(.calendars) },
        appearance: { openFromProfile(.appearance) }, templates: { openFromProfile(.templates) },
        alerts: { openFromProfile(.alerts) }, location: { openUtilityFromProfile(.location) },
        storage: { openUtilityFromProfile(.offline) }, data: { openUtilityFromProfile(.data) })
    case .alerts:
      CalendarAlertsScreen(book: book, onDone: closeWorkspacePanel, onNew: nil)
    }
  }

  private func openFromProfile(_ next: HomePanel) {
    returnsToProfile = true
    pendingPanel = next; panel = nil
  }

  private func closeWorkspacePanel() {
    if returnsToProfile { returnsToProfile = false; pendingPanel = .profile }
    panel = nil
  }

  private func openAccountFromWorkspace() {
    returnsToProfile = false; pendingPanel = .profile; panel = nil
  }

  private func openUtilityFromProfile(_ next: CalendarUtility) {
    returnsToProfile = true
    utilityPending = next; panel = nil
  }

  private func workspacePanel(_ screen: WorkspaceScreen) -> some View {
    CalendarWorkspacePanels(
      book: book, screen: screen, onBack: closeWorkspacePanel, onProfile: openAccountFromWorkspace,
      onNew: { panelEditor = EditItem(id: UUID(), existing: nil, day: day) },
      onTemplate: { template in
        panelEditor = EditItem(id: UUID(), existing: nil, day: day, prototype: template.event, templateID: template.id)
      },
      onAddTemplate: { panelEditor = EditItem(id: UUID(), existing: nil, day: day, asTemplate: true) },
      onExportAll: { exportAll = true },
      onUtility: { kind in reopenSettings = true; utilityPending = kind; panel = nil }
    )
    .fullScreenCover(item: $panelEditor) { item in Editor(item: item, book: book) { _ in panelEditor = nil } }
    .calendarOverlay(exportAll, height: 470, close: { exportAll = false }) {
      CalendarExportSheet(events: book.events, book: book, close: { exportAll = false })
    }
  }

  private func perform(_ command: CalendarCommand) {
    switch command {
    case .today: selectDay(today)
    case .next: selectDay(adjacentDate(1))
    case .previous: selectDay(adjacentDate(-1))
    case .search: panel = .search
    case .jump: jumpDay = day; showingJump = true
    case .mode(let next): mode = next
    case .new: addEvent()
    case .travelBuffer:
      guard book.ready else { return }
      let choice = book.calendarChoices.first { $0.id == book.workspace.preferences.calendarKey }
      let draft = PlanEvent(id: UUID(), title: "Travel buffer", day: Days.key(day), start: 540, end: 555,
                            notes: "", category: choice?.accent, calendarID: UUID(uuidString: choice?.id ?? ""))
      editing = EditItem(id: UUID(), existing: nil, day: day, prototype: draft)
    case .calendars: panel = .calendars
    case .quickText: showingQuickText = true
    }
  }

  private func selectDay(_ next: Date) {
    day = next
    if mode == .agenda || mode.isTimeline { agendaScrollRequest &+= 1 }
  }

  private func addEvent() { editing = EditItem(id: UUID(), existing: nil, day: day) }

  private func addTimedEvent(_ date: Date, _ minute: Int) {
    guard book.ready else { return }
    editing = EditItem(id: UUID(), existing: nil, day: date, suggestedStart: minute)
  }
  private func editEvent(_ event: PlanEvent) {
    detail = event
  }

  private func adjacentDate(_ delta: Int) -> Date {
    if mode == .year { return Days.stepMonth(day, 12 * delta) }
    if !mode.isTimeline { return Days.stepMonth(day, delta) }
    let size = mode == .week ? 7 : (mode == .threeDays ? 3 : 1)
    guard let date = Days.calendar.date(byAdding: .day, value: size * delta, to: day),
          Days.date(Days.key(date)) != nil else { return day }
    return date
  }

  private func clock(_ minute: Int) -> String {
    book.clock(minute)
  }
  private func duration(_ minute: Int) -> String {
    let hours = minute / 60
    let rest = minute % 60
    if hours == 0 { return "\(rest)m" }
    return rest == 0 ? "\(hours)h" : "\(hours)h \(rest)m"
  }
}

private struct CalendarTimedBlock {
  let event: PlanEvent
  let start: Int
  let end: Int
  var lane = 0
  var lanes = 1

  // Partition overlapping intervals only within a connected group.
  static func layout(_ events: [PlanEvent]) -> [Self] {
    let sorted = events.compactMap { event -> Self? in
      guard let start = event.start, let end = event.end, end > start else { return nil }
      return Self(event: event, start: start, end: end)
    }.sorted { ($0.start, $0.end, $0.event.id.uuidString) < ($1.start, $1.end, $1.event.id.uuidString) }
    var result: [Self] = []
    var cluster: [Self] = []
    var laneEnds: [Int] = []
    var clusterEnd = 0
    func finish() {
      for var block in cluster { block.lanes = laneEnds.count; result.append(block) }
      cluster.removeAll(keepingCapacity: true)
      laneEnds.removeAll(keepingCapacity: true)
    }
    for var block in sorted {
      if block.start >= clusterEnd && !cluster.isEmpty { finish() }
      if let lane = laneEnds.firstIndex(where: { $0 <= block.start }) {
        laneEnds[lane] = block.end
        block.lane = lane
      } else {
        block.lane = laneEnds.count
        laneEnds.append(block.end)
      }
      clusterEnd = max(clusterEnd, block.end)
      cluster.append(block)
    }
    finish()
    return result
  }
}

private struct CalendarTimeGrid: View {
  let dates: [Date]
  let selected: Date
  let today: Date
  let fixedMinute: Int?
  let entriesByDay: [String: [PlanEvent]]
  let viewportWidth: CGFloat
  let scrollReset: Int
  let twelveHour: Bool
  let weekNumber: Int?
  let calendarName: (PlanEvent) -> String
  let eventText: CalendarEventText
  let onSelect: (Date) -> Void
  let onOpenDay: (Date) -> Void
  let onOpen: (PlanEvent) -> Void
  let onAdd: (Date, Int) -> Void

  @Environment(\.colorScheme) private var theme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var textSize
  private var singleDay: Bool { dates.count == 1 }
  private var narrow: Bool { dates.count > 3 }
  private var dark: Bool { (savedAppearance ?? theme) == .dark }
  private var palette: CalendarThemePalette { .init(dark: dark, accent: accentTheme) }
  private var paper: Color { palette.base }
  private var railPaper: Color { palette.page }
  private var rule: Color { palette.line }
  private var selection: Color { palette.action }
  private var nowInk: Color { dark ? Color(red: 1.0, green: 0.50, blue: 0.50) : Color(red: 0.72, green: 0.17, blue: 0.19) }
  private var axis: CGFloat { max(48, min(64, viewportWidth * 0.142)) }
  private var column: CGFloat { max(1, (viewportWidth - axis) / CGFloat(max(1, dates.count))) }
  private var hour: CGFloat { max(44, min(61, viewportWidth * 49 / 402)) }
  private var height: CGFloat { hour * 24 }
  private var initialOffset: CGFloat { hour * (singleDay ? 7.56 : 7.72) }
  private var allDayRows: Int {
    min(2, max(1, dates.map { entries(on: $0).filter { $0.start == nil }.count }.max() ?? 1))
  }

  var body: some View {
    if textSize.isAccessibilitySize {
      accessibleSchedule
    } else {
      VStack(spacing: 0) {
        if !singleDay { columnHeadings; rule.frame(height: 0.65) }
        allDayRail
        rule.frame(height: 0.65)
        ScrollViewReader { proxy in
          ScrollView(.vertical) { timetable }
            .background(paper)
            .task(id: scrollReset) {
              await Task.yield()
              proxy.scrollTo("calendar.timeline.initial", anchor: .top)
            }
        }
      }
      .background(paper)
    }
  }

  private var columnHeadings: some View {
    HStack(spacing: 0) {
      Text(weekNumber.map { "Week " + String($0) } ?? zoneLabel).font(.system(size: 10.5)).lineLimit(1).minimumScaleFactor(0.7)
        .foregroundStyle(.secondary)
        .frame(width: axis, height: 50)
      ForEach(dates, id: \.self) { date in
        Button { onSelect(date) } label: {
          let dayNumber = String(Days.calendar.component(.day, from: date))
          let isToday = date == today
          VStack(spacing: 3) {
            HStack(spacing: 4) {
              Text(dayNumber).font(.system(size: isToday ? 12 : 16, weight: .semibold))
                .foregroundStyle(isToday ? Color.white : Color.primary)
                .frame(width: 23, height: 23)
                .background(isToday ? selection : Color.clear, in: Circle())
              if !narrow && isToday {
                Text(Days.display(date, "EEE")).font(.system(size: 11.5, weight: .semibold))
                  .foregroundStyle(selection)
              }
            }
            Text(isToday && !narrow ? "Today" : Days.display(date, narrow ? "EEEEE" : "EEE"))
              .font(.system(size: 10.5))
              .foregroundStyle(.secondary)
          }
          .frame(width: column, height: 50)
          .background(date == selected && !isToday ? selection.opacity(0.08) : Color.clear)
          .contentShape(Rectangle())
          .overlay(alignment: .leading) { rule.frame(width: 0.65).allowsHitTesting(false) }
        }.buttonStyle(.plain)
          .accessibilityLabel(Days.display(date, "EEEEMMMMdyyyy") + (date == today ? ", Today" : ""))
          .accessibilityAddTraits(date == selected ? .isSelected : [])
          .accessibilityIdentifier("calendar.timeline.day." + Days.key(date))
      }
    }.background(railPaper)
  }

  private var allDayRail: some View {
    let rowHeight: CGFloat = singleDay ? 48 : 20
    let railHeight = CGFloat(allDayRows) * rowHeight + (singleDay ? 18 : 6)
    return HStack(spacing: 0) {
      Text("All-Day").font(.system(size: 10.5)).lineLimit(1).minimumScaleFactor(0.8)
        .foregroundStyle(.secondary)
        .frame(width: axis, height: railHeight)
      ForEach(dates, id: \.self) { date in
        allDayCell(date, rowHeight: rowHeight)
          .frame(width: column, height: railHeight, alignment: .center)
          .overlay(alignment: .leading) {
            if !singleDay { rule.frame(width: 0.65).allowsHitTesting(false) }
          }
      }
    }.background(singleDay ? railPaper : paper)
  }

  private func allDayCell(_ date: Date, rowHeight: CGFloat) -> some View {
    let events = entries(on: date).filter { $0.start == nil }
    let hasMore = !singleDay && events.count > allDayRows
    let limit = singleDay ? events.count : (hasMore ? allDayRows - 1 : allDayRows)
    let content = VStack(spacing: 2) {
      ForEach(Array(events.prefix(limit)), id: \.renderID) { event in
        Button { onOpen(event) } label: {
          HStack(spacing: 5) {
            if singleDay { Circle().fill(ink(event.displayCategory)).frame(width: 5, height: 5) }
            VStack(alignment: .leading, spacing: 3) {
              Text(event.title + (singleDay ? " • All Day" : ""))
                .font(.system(size: singleDay ? 13 : 9, weight: .semibold))
                .lineLimit(1)
              if singleDay {
                Text(calendarName(event)).font(.system(size: 10.5)).foregroundStyle(.secondary).lineLimit(1)
              }
            }
            Spacer(minLength: 0)
          }.padding(.horizontal, singleDay ? 8 : 4)
            .frame(height: rowHeight - 2)
            .background(tint(event.displayCategory), in: RoundedRectangle(cornerRadius: singleDay ? 8 : 4))
            .overlay {
              RoundedRectangle(cornerRadius: singleDay ? 8 : 4)
                .strokeBorder(ink(event.displayCategory).opacity(0.20), lineWidth: 0.7)
            }
        }.buttonStyle(.plain).accessibilityLabel(event.title + ", All day, " + calendarName(event))
          .accessibilityIdentifier("calendar.timeline.all-day")
      }
      if hasMore {
        Button { onOpenDay(date) } label: {
          Text("+\(events.count - limit) more").font(.system(size: 9, weight: .semibold))
            .frame(maxWidth: .infinity, minHeight: rowHeight - 2)
        }.buttonStyle(.plain)
          .accessibilityLabel("Show all \(events.count) all-day events, " + Days.display(date, "EEEEMMMMd"))
      }
    }.padding(.horizontal, singleDay ? 8 : 3)
    return Group {
      if singleDay && events.count > allDayRows {
        ScrollView(.vertical) { content }.frame(height: rowHeight * CGFloat(allDayRows))
      } else { content }
    }
  }

  private var timetable: some View {
    ZStack(alignment: .topLeading) {
      VStack(spacing: 0) {
        Color.clear.frame(height: initialOffset)
        Color.clear.frame(height: 1).id("calendar.timeline.initial")
        Color.clear.frame(height: max(0, height - initialOffset - 1))
      }.allowsHitTesting(false).accessibilityHidden(true)
      gridLines
      HStack(spacing: 0) {
        Color.clear.frame(width: axis, height: height)
        ForEach(dates, id: \.self) { date in
          scheduleColumn(date)
        }
      }
      ForEach(0..<24, id: \.self) { hourIndex in
        Text(clock(hourIndex * 60)).font(.system(size: 10.5)).monospacedDigit().foregroundStyle(.secondary)
          .lineLimit(1).minimumScaleFactor(0.70).frame(width: axis - 7, alignment: .trailing)
          .background(paper)
          .position(x: (axis - 7) / 2, y: max(8, CGFloat(hourIndex) * hour))
          .allowsHitTesting(false).accessibilityHidden(true)
      }
      TimelineView(.periodic(from: Date(timeIntervalSince1970: floor(Date().timeIntervalSince1970 / 60) * 60), by: 60)) { context in
        let markerDate = fixedMinute != nil ? today : Days.today
        if dates.contains(markerDate) {
          let parts = Calendar.current.dateComponents([.hour, .minute], from: context.date)
          let minute = fixedMinute ?? ((parts.hour ?? 0) * 60 + (parts.minute ?? 0))
          nowMarker(minute)
        }
      }.allowsHitTesting(false)
    }
    .frame(width: viewportWidth, height: height, alignment: .topLeading)
    .clipped()
  }

  private var gridLines: some View {
    Canvas { context, size in
      var lines = Path()
      for h in 0...24 {
        let y = CGFloat(h) * hour
        lines.move(to: CGPoint(x: axis - 5, y: y))
        lines.addLine(to: CGPoint(x: size.width, y: y))
      }
      if !singleDay {
        for i in 0..<dates.count {
          let x = axis + CGFloat(i) * column
          lines.move(to: CGPoint(x: x, y: 0))
          lines.addLine(to: CGPoint(x: x, y: size.height))
        }
      }
      context.stroke(lines, with: .color(rule), lineWidth: 0.65)
    }.frame(width: viewportWidth, height: height)
      .allowsHitTesting(false).accessibilityHidden(true)
  }

  private func scheduleColumn(_ date: Date) -> some View {
    let blocks = CalendarTimedBlock.layout(entries(on: date))
    return ZStack(alignment: .topLeading) {
      VStack(spacing: 0) {
        ForEach(0..<48, id: \.self) { slot in
          let minute = slot * 30
          let isOpen = !blocks.contains { $0.start < minute + 30 && $0.end > minute }
          let hint = singleDay && minute >= 720 && blocks.contains { $0.end == minute }
          if isOpen {
            Button { onAdd(date, minute) } label: {
              ZStack(alignment: .leading) {
                Color.clear
                if hint {
                  Text("+  Tap to add event")
                    .font(.system(size: 10.5)).foregroundStyle(.secondary)
                    .padding(.leading, 7).frame(maxWidth: .infinity, alignment: .leading)
                    .frame(height: max(15, hour / 2 - 4))
                    .overlay {
                      RoundedRectangle(cornerRadius: 6)
                        .strokeBorder(rule, style: StrokeStyle(lineWidth: 0.7, dash: [2, 3]))
                    }.padding(.horizontal, 7)
                }
              }
              .frame(width: column, height: hour / 2)
              .contentShape(Rectangle())
            }.buttonStyle(.plain)
              .accessibilityLabel("Add event at " + clock(minute) + ", " + Days.display(date, "EEEEMMMMd"))
              .accessibilityIdentifier("calendar.timeline.gap." + Days.key(date) + "." + String(minute))
          } else { Color.clear.frame(width: column, height: hour / 2) }
        }
      }
      ForEach(blocks, id: \.event.renderID) { block in
        let laneWidth = column / CGFloat(block.lanes)
        let inset: CGFloat = singleDay ? 8 : 2
        let cardWidth = max(1, laneWidth - inset * 2)
        let top = CGFloat(block.start) * hour / 60
        let blockHeight = max(7, CGFloat(block.end - block.start) * hour / 60 - 2)
        timedCard(block, width: cardWidth, height: blockHeight)
          .position(x: laneWidth * (CGFloat(block.lane) + 0.5), y: top + blockHeight / 2 + 1)
      }
    }.frame(width: column, height: height, alignment: .topLeading)
  }

  private func timedCard(_ block: CalendarTimedBlock, width: CGFloat, height: CGFloat) -> some View {
    let category = block.event.displayCategory
    let time = clock(block.start) + "–" + clock(block.end)
    let compact = !singleDay || width < 180
    let short = height < 29
    return Button { onOpen(block.event) } label: {
      HStack(alignment: .top, spacing: compact ? 4 : 8) {
        Capsule().fill(ink(category)).frame(width: compact ? 3 : 4)
          .padding(.vertical, 1).accessibilityHidden(true)
        VStack(alignment: .leading, spacing: 2) {
          if compact && !short {
            Text(narrow || width < 70 ? clock(block.start) : time)
              .font(.system(size: narrow ? 8.7 : 9.5)).foregroundStyle(.secondary)
              .lineLimit(1)
          }
          Text(block.event.title)
            .font(.system(size: (compact ? (narrow ? 9.1 : 10.5) : 13) * CGFloat(eventText.multiplier), weight: .semibold))
            .lineLimit(compact && height >= 36 ? (narrow ? 2 : 3) : 1)
          if !short && (!compact || (!narrow && height > 40)) {
            let detail = [block.event.projectionLabel, block.event.location ?? block.event.notes]
              .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " • ")
            Text(compact ? calendarName(block.event) : time + (detail.isEmpty ? "" : " • " + detail))
              .font(.system(size: compact ? 9.2 : 10.7))
              .foregroundStyle(.secondary).lineLimit(1)
          }
        }.frame(maxWidth: .infinity, alignment: .topLeading)
        if !compact {
          Text(calendarName(block.event)).font(.system(size: 9.5, weight: .semibold)).foregroundStyle(ink(category))
            .lineLimit(1).padding(.horizontal, 6).padding(.vertical, 2)
            .background(ink(category).opacity(0.08), in: Capsule())
        }
      }
      .padding(.vertical, short ? 1 : (compact ? 4 : 5))
      .padding(.horizontal, compact ? 3 : 7)
      .frame(width: width, height: height, alignment: .topLeading)
      .background(tint(category), in: RoundedRectangle(cornerRadius: compact ? 6 : 8))
      .overlay {
        RoundedRectangle(cornerRadius: compact ? 6 : 8)
          .strokeBorder(ink(category).opacity(0.22), lineWidth: 0.7)
      }.clipped().contentShape(Rectangle())
    }.buttonStyle(.plain)
      .accessibilityLabel([block.event.title, time, calendarName(block.event), block.event.projectionLabel ?? ""]
        .filter { !$0.isEmpty }.joined(separator: ", "))
      .accessibilityIdentifier("calendar.timeline.event")
  }

  private func nowMarker(_ minute: Int) -> some View {
    let y = CGFloat(minute) * hour / 60
    return ZStack(alignment: .topLeading) {
      Rectangle().fill(nowInk).frame(width: viewportWidth - axis + 5, height: 0.9)
        .position(x: (viewportWidth + axis - 5) / 2, y: y)
      Circle().fill(nowInk).frame(width: 5.5, height: 5.5).position(x: axis - 5, y: y)
      Text(clock(minute)).font(.system(size: 10.5, weight: .semibold)).monospacedDigit()
        .foregroundStyle(nowInk).padding(.horizontal, 2).background(paper)
        .position(x: (axis - 10) / 2, y: y)
    }.frame(width: viewportWidth, height: height)
      .accessibilityElement(children: .ignore)
      .accessibilityLabel("Current time, " + clock(minute))
      .accessibilityIdentifier("calendar.timeline.now")
  }

  private var accessibleSchedule: some View {
    ScrollView {
      LazyVStack(alignment: .leading, spacing: 16) {
        ForEach(dates, id: \.self) { date in
          VStack(alignment: .leading, spacing: 8) {
            Text(Days.display(date, "EEEEMMMMd")).font(.headline).accessibilityAddTraits(.isHeader)
            ForEach(entries(on: date), id: \.renderID) { event in
              Button { onOpen(event) } label: {
                VStack(alignment: .leading, spacing: 3) {
                  Text(event.title).font((eventText == .larger ? Font.title3 : .body).weight(.semibold))
                  Text(event.start.map { clock($0) } ?? "All day").font(.subheadline)
                }.frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                  .padding(6).background(tint(event.displayCategory), in: RoundedRectangle(cornerRadius: 6))
              }.buttonStyle(.plain)
            }
            Button("Add timed event") { onAdd(date, 540) }.frame(minHeight: 44)
          }
        }
      }.padding(14)
    }.background(paper)
  }

  private func entries(on date: Date) -> [PlanEvent] { entriesByDay[Days.key(date), default: []] }
  private func clock(_ minute: Int) -> String { CalendarClock.text(minute, twelveHour: twelveHour) }
  private var zoneLabel: String {
    let seconds = fixedMinute == nil ? TimeZone.current.secondsFromGMT() : -5 * 3600
    let sign = seconds < 0 ? "−" : "+"
    let hours = abs(seconds) / 3600
    let minutes = abs(seconds) % 3600 / 60
    if seconds == 0 { return "GMT" }
    return "GMT" + sign + String(hours) + (minutes == 0 ? "" : String(format: ":%02d", minutes))
  }

  private func tint(_ category: CalendarCategory) -> Color {
    if dark { return ink(category).opacity(0.17) }
    switch category {
    case .work: return Color(red: 0.916, green: 0.946, blue: 0.987)
    case .personal: return Color(red: 0.927, green: 0.976, blue: 0.946)
    case .focus: return Color(red: 0.965, green: 0.940, blue: 0.986)
    case .general: return Color(red: 0.952, green: 0.951, blue: 0.930)
    }
  }

  private func ink(_ category: CalendarCategory) -> Color {
    if dark { return category.accent }
    switch category {
    case .work: return Color(red: 0.16, green: 0.36, blue: 0.73)
    case .personal: return Color(red: 0.13, green: 0.50, blue: 0.34)
    case .focus: return Color(red: 0.45, green: 0.22, blue: 0.69)
    case .general: return Color(red: 0.33, green: 0.38, blue: 0.42)
    }
  }
}

/// A year of real, tappable month previews. The parent owns the current view
/// mode, header, add-event controls and scroll view.
struct CalendarYearOverview: View {
  let day: Date
  let events: [PlanEvent]
  let mondayFirst: Bool
  let onMonth: (Date) -> Void

  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .headline) private var monthFont: CGFloat = 13
  @ScaledMetric(relativeTo: .body) private var numberFont: CGFloat = 10.5
  @ScaledMetric(relativeTo: .caption) private var weekdayFont: CGFloat = 10
  @ScaledMetric(relativeTo: .body) private var dayRow: CGFloat = 16.5
  @ScaledMetric(relativeTo: .caption) private var summaryFont: CGFloat = 11
  @ScaledMetric(relativeTo: .body) private var monthGap: CGFloat = 16

  private var year: Int { Days.calendar.component(.year, from: day) }
  private var yearKey: String { String(Days.key(day).prefix(4)) + "-" }
  private var palette: CalendarThemePalette { .init(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var rule: Color { palette.line }
  private var footer: Color { palette.page }
  private var tile: Color { palette.action }
  private var monthColumns: [GridItem] {
    // Favor legibility over dense columns when the user asks for larger text.
    let count = typeSize.isAccessibilitySize ? 1 : (typeSize >= .xxLarge ? 2 : 3)
    return Array(repeating: GridItem(.flexible(minimum: 0), spacing: monthGap, alignment: .topLeading),
                 count: count)
  }

  var body: some View {
    let yearEvents = events.filter { $0.day.hasPrefix(yearKey) }
    let eventsByMonth = Dictionary(grouping: yearEvents) { String($0.day.prefix(7)) }
    let months = (1...12).compactMap {
      Days.calendar.date(from: DateComponents(year: year, month: $0, day: 1))
    }
    VStack(spacing: 0) {
      ScrollView {
        LazyVGrid(columns: monthColumns, spacing: 14) {
          ForEach(months, id: \.self) { month in
            monthButton(
              month, monthEvents: eventsByMonth[Days.monthKey(month), default: []]
            )
          }
        }
        .padding(.horizontal, 16)
        .padding(.top, 12)
        .padding(.bottom, 10)
      }

      Rectangle().fill(rule).frame(height: 0.65).accessibilityHidden(true)
      Text("Tap a month to open grid • " + eventCount(Set(yearEvents.map(\.occurrenceIdentity)).count) + " in "
        + year.formatted(.number.grouping(.never)))
        .font(.system(size: summaryFont))
        .foregroundStyle(.secondary)
        .multilineTextAlignment(.center)
        .padding(.horizontal, 16)
        .padding(.vertical, 7)
        .frame(maxWidth: .infinity)
        .background(footer)
        .accessibilityIdentifier("calendar.year.summary")
    }
  }

  private func eventCount(_ count: Int) -> String {
    count == 1 ? "1 event" : "\(count.formatted()) events"
  }

  private func monthButton(_ month: Date, monthEvents: [PlanEvent]) -> some View {
    let key = Days.monthKey(month)
    let monthNumber = Days.calendar.component(.month, from: month)
    let cells = Days.homeMonthDates(month, mondayFirst: mondayFirst)
    // Repeated last row belongs to the following month; don't add a blank week.
    let last = cells.lastIndex { Days.monthKey($0) == key }
    let size = last.map { ($0 / 7 + 1) * 7 } ?? 0
    let shown = Array(cells.prefix(size))
    let markers = Dictionary(grouping: monthEvents, by: \.day)
    let weekdays = Days.weekdaySymbols(mondayFirst: mondayFirst)
    let columns = Array(repeating: GridItem(.flexible(minimum: 0), spacing: 0), count: 7)
    let isSelected = key == Days.monthKey(day)
    // The selected month opens on the actual selected day; another month
    // starts on its first day, without inventing a highlighted date.
    let target = isSelected ? day : month
    return Button { onMonth(target) } label: {
      VStack(alignment: .leading, spacing: 2) {
        ViewThatFits(in: .horizontal) {
          Text(Days.display(month, "MMMM"))
            .font(.system(size: monthFont, weight: .semibold))
            .fixedSize(horizontal: true, vertical: false)
          Text(Days.display(month, "MMM"))
            .font(.system(size: monthFont, weight: .semibold))
        }
        LazyVGrid(columns: columns, spacing: 0) {
          ForEach(weekdays.indices, id: \.self) { index in
            Text(weekdays[index])
              .font(.system(size: weekdayFont))
              .foregroundStyle(.secondary)
              .lineLimit(1)
              .minimumScaleFactor(0.7)
              .frame(height: dayRow)
          }
          ForEach(shown, id: \.self) { date in
            miniDay(
              date, inMonth: Days.monthKey(date) == key,
              events: markers[Days.key(date), default: []]
            )
          }
        }
        .accessibilityHidden(true)
      }
      .frame(maxWidth: .infinity, alignment: .leading)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .accessibilityLabel(Days.display(month, "MMMMyyyy"))
    .accessibilityValue(eventCount(Set(monthEvents.map(\.occurrenceIdentity)).count))
    .accessibilityAddTraits(isSelected ? .isSelected : [])
    .accessibilityIdentifier("calendar.year.month.\(monthNumber)")
  }

  private func miniDay(_ date: Date, inMonth: Bool, events: [PlanEvent]) -> some View {
    let picked = inMonth && Days.key(date) == Days.key(day)
    let marked = Set(events.map(\.displayCategory))
    let inks = CalendarCategory.allCases.filter { marked.contains($0) }.prefix(3)
    return ZStack(alignment: .bottom) {
      if inMonth {
        Text(Days.calendar.component(.day, from: date).formatted())
          .font(.system(size: numberFont, weight: picked ? .semibold : .regular))
          .monospacedDigit()
          .lineLimit(1)
          .minimumScaleFactor(0.65)
          .foregroundStyle(picked ? Color.white : Color.primary)
          .frame(minWidth: min(dayRow - 2, numberFont + 5), minHeight: dayRow - 2)
          .background(picked ? tile : .clear, in: RoundedRectangle(cornerRadius: 3.5))
          .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
        if !inks.isEmpty {
          HStack(spacing: 0.8) {
            ForEach(Array(inks), id: \.self) { category in
              Circle().fill(dot(category, selected: picked)).frame(width: 2.6, height: 2.6)
            }
          }
          .offset(y: picked ? -0.5 : 1)
        }
      }
    }
    .frame(maxWidth: .infinity)
    .frame(height: dayRow)
  }

  private func dot(_ category: CalendarCategory, selected: Bool) -> Color {
    if selected || scheme == .dark {
      switch category {
      case .general: return Color(red: 0.84, green: 0.88, blue: 0.96)
      case .work: return Color(red: 0.62, green: 0.77, blue: 0.97)
      case .personal: return Color(red: 0.67, green: 0.85, blue: 0.74)
      case .focus: return Color(red: 0.81, green: 0.73, blue: 0.92)
      }
    }
    switch category {
    case .general: return Color(red: 0.43, green: 0.48, blue: 0.58)
    case .work: return Color(red: 0.43, green: 0.55, blue: 0.78)
    case .personal: return Color(red: 0.36, green: 0.58, blue: 0.46)
    case .focus: return Color(red: 0.59, green: 0.45, blue: 0.73)
    }
  }
}

private struct EventCalendarDocument: FileDocument {
  static let contentType: UTType = UTType(filenameExtension: "ics") ?? .calendarEvent
  static var readableContentTypes: [UTType] { [contentType] }

  let bytes: Data
  init(bytes: Data) { self.bytes = bytes }
  init(configuration: ReadConfiguration) throws {
    guard let contents = configuration.file.regularFileContents else {
      throw CocoaError(.fileReadCorruptFile)
    }
    bytes = contents
  }

  func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
    FileWrapper(regularFileWithContents: bytes)
  }
}
private enum CalendarClock {
  static func text(_ minute: Int, twelveHour: Bool) -> String {
    let hour = minute / 60, m = minute % 60
    if !twelveHour { return String(format: "%02d:%02d", hour, m) }
    return String(format: "%d:%02d %@", hour % 12 == 0 ? 12 : hour % 12, m, hour % 24 < 12 ? "AM" : "PM")
  }
}

private struct CalendarPanelStyle {
  let dark: Bool
  let accent: CalendarAccentTheme
  private var palette: CalendarThemePalette { .init(dark: dark, accent: accent) }
  var paper: Color { palette.base }
  var surface: Color { palette.page }
  var rule: Color { palette.line }
  var blue: Color { palette.accentInk }
  var card: some View {
    RoundedRectangle(cornerRadius: 10).fill(palette.tile)
      .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(rule, lineWidth: 0.7) }
      .shadow(color: .black.opacity(dark ? 0.14 : 0.07), radius: 1.5, y: 1)
  }
  var line: some View { Rectangle().fill(rule).frame(height: 0.65).accessibilityHidden(true) }
  func floatingAdd(action: @escaping () -> Void) -> some View {
    Button(action: action) {
      Image(systemName: "plus").font(.system(size: 20, weight: .medium))
        .foregroundStyle(Color.white).frame(width: 44, height: 44)
        .background(palette.action, in: Circle())
        .shadow(color: palette.action.opacity(0.27), radius: 5, y: 3)
    }.buttonStyle(.plain).accessibilityLabel("Add event")
      .padding(.trailing, 14).padding(.bottom, 9)
  }

  func footer(_ label: String, quickAdd: Bool = false, action: @escaping () -> Void) -> some View {
    VStack(spacing: 6) {
      line
      Button(action: action) {
        Group {
          if quickAdd {
            Label(label, systemImage: "plus").font(.subheadline)
              .foregroundStyle(.secondary)
              .frame(maxWidth: .infinity, alignment: .leading)
              .padding(.horizontal, 11)
          } else {
            Text(label).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
              .frame(maxWidth: .infinity)
          }
        }
        .frame(minHeight: 35)
        .background(palette.field, in: RoundedRectangle(cornerRadius: 8))
        .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(rule, lineWidth: 0.7).allowsHitTesting(false) }
        .padding(.vertical, 4).contentShape(Rectangle())
      }.buttonStyle(.plain).padding(.horizontal, 14)
    }.padding(.bottom, 1).background(paper.ignoresSafeArea(edges: .bottom))
  }
}

private struct CalendarScreenHeader<Action: View>: View {
  let title: String
  let backTitle: String
  let onBack: () -> Void
  let action: Action
  @Environment(\.dynamicTypeSize) private var typeSize
  private var barHeight: CGFloat { typeSize >= .xxLarge ? 44 : 32 }
  init(_ title: String, backTitle: String = "Back", onBack: @escaping () -> Void, @ViewBuilder action: () -> Action) {
    self.title = title
    self.backTitle = backTitle
    self.onBack = onBack
    self.action = action()
  }
  var body: some View {
    HStack(spacing: 8) {
      Button(action: onBack) {
        if backTitle == "Back" {
          Image(systemName: "chevron.left").font(.system(size: 14, weight: .medium))
            .frame(width: 32, height: barHeight).contentShape(Rectangle().inset(by: -5))
        } else {
          Text(backTitle).font(.subheadline).frame(minHeight: barHeight)
        }
      }.buttonStyle(.plain).foregroundStyle(.secondary)
        .accessibilityLabel(backTitle).accessibilityIdentifier("calendar.detail.back")
      Text(title).font(.headline).accessibilityAddTraits(.isHeader)
      Spacer(minLength: 0)
      action
    }.padding(.horizontal, 14)
  }
}

@MainActor
private struct EventDetail: View {
  let id: UUID
  let onBack: () -> Void
  @ObservedObject var book: Book
  var presentedOccurrence: PlanEvent? = nil
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.openURL) private var openURL
  @State private var mapDestination: URL?
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .title3) private var heroSize: CGFloat = 17.5
  @State private var editing: EditItem?
  @State private var deleting = false
  @State private var sharing = false
  @State private var notice: String?
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var event: PlanEvent? { book.events.first { $0.id == id } }
  private var barHeight: CGFloat { typeSize >= .xxLarge ? 44 : 32 }

  var body: some View {
    VStack(spacing: 0) {
      CalendarScreenHeader("Event Detail", onBack: onBack) {
        Button {
          if let event, let date = Days.date(event.day) {
            editing = EditItem(id: id, existing: event, day: date)
          }
        } label: {
          Label("Edit", systemImage: "pencil").font(.subheadline)
            .foregroundStyle(ui.blue).frame(minHeight: barHeight)
            .contentShape(Rectangle().inset(by: -3))
        }.buttonStyle(.plain).disabled(event == nil)
          .accessibilityIdentifier("calendar.detail.edit").keyboardShortcut("e", modifiers: .command)
        Button { sharing = true } label: {
          Label("Export", systemImage: "square.and.arrow.up").font(.subheadline)
            .foregroundStyle(ui.blue).frame(minHeight: barHeight)
            .contentShape(Rectangle().inset(by: -3))
        }.buttonStyle(.plain).disabled(event == nil)
          .accessibilityIdentifier("calendar.detail.export")
      }
      ui.line
      ScrollView {
        if let event { details(event) }

      }.background(ui.surface)
        .overlay(alignment: .bottomTrailing) {
          if let event, let day = Days.date(event.day) {
            ui.floatingAdd { editing = EditItem(id: UUID(), existing: nil, day: day) }
              .accessibilityIdentifier("calendar.detail.fab")
          }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
          if let event, let day = Days.date(event.day) {
            ui.footer("Add event for " + Days.display(day, "EEEE") + "…", quickAdd: true) {
              editing = EditItem(id: UUID(), existing: nil, day: day)
            }
          }
        }
    }
    .background(ui.paper.ignoresSafeArea())
    .fullScreenCover(item: $editing) { item in Editor(item: item, book: book) { _ in editing = nil } }
    .calendarOverlay(sharing, height: 470, close: { sharing = false }) {
      if let event { CalendarExportSheet(events: [event], book: book, close: { sharing = false }) }
    }
    .calendarConfirmation("Delete this event?", shown: deleting, cancel: "Keep event", confirm: "Delete",
      destructive: true, close: { deleting = false }, action: {
        if book.commit(book.events.filter { $0.id != id }) { onBack() }
        else { notice = "Could not delete the event. Try again." }
      })
    .calendarConfirmation("Open the saved address in Maps?",
      message: "The map provider receives this address only if you choose Open Maps.",
      shown: mapDestination != nil, confirm: "Open Maps", close: { mapDestination = nil },
      action: { [mapDestination] in if let mapDestination { openURL(mapDestination) } })
    .calendarConfirmation("Calendar", message: notice ?? "", shown: notice != nil,
                          cancel: nil, close: { notice = nil })
  }

  private func details(_ event: PlanEvent) -> some View {
    let displayed = currentDisplay(event)
    let date = Days.date(displayed.day) ?? Days.today
    let title = book.calendarName(event)
    return VStack(alignment: .leading, spacing: 10) {
      VStack(alignment: .leading, spacing: 7) {
        // Keep the design's single line when it fits; longer titles and Dynamic Type still wrap.
        Text(event.title).font(.system(size: heroSize * CGFloat(book.workspace.preferences.visibleEventText.multiplier), weight: .semibold))
          .fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader)
        HStack(spacing: 4) {
          Circle().fill(event.displayCategory.accent).frame(width: 6, height: 6)
            .accessibilityHidden(true)
          Text(title).font(.caption).foregroundStyle(ui.blue)
        }
        .padding(.horizontal, 8).padding(.vertical, 4)
        .background(event.displayCategory.accent.opacity(0.18), in: Capsule())
      }.padding(14).padding(.leading, 5).frame(maxWidth: .infinity, alignment: .leading)
        .background(ui.card).overlay(alignment: .leading) {
          RoundedRectangle(cornerRadius: 3).fill(event.displayCategory.accent).frame(width: 4)
        }
      info("calendar", Days.display(date, "EEEEMMMMdyyyy")) {
        Text(book.timeRange(displayed)).font(.title3.weight(.semibold))
        if displayed.durationMinutes > 0 {
          Text(CalendarText.duration(displayed.durationMinutes)).font(.subheadline).foregroundStyle(.secondary)
        }
        Text(event.timeZoneID.map { "Locked to " + $0 + " • shown in " + book.viewingZone.identifier }
             ?? "Local wall time • " + book.viewingZone.identifier)
          .font(.caption).foregroundStyle(.secondary)
        if let segment = displayed.projectionLabel {
          Text(segment).font(.caption).foregroundStyle(.secondary)
        }
      }
      if event.location?.isEmpty == false || event.url?.isEmpty == false {
        info("mappin.and.ellipse", event.location?.isEmpty == false ? (event.location ?? "Location") : "Link") {
          if let location = event.location, !location.isEmpty,
             book.workspace.preferences.enableLocationLinks != false, let address = mapURL(location) {
            Button { mapDestination = address } label: {
              Label("Open in Maps", systemImage: "map").font(.subheadline).foregroundStyle(ui.blue)
            }.buttonStyle(.plain).accessibilityIdentifier("calendar.detail.maps")
          }
          if let url = event.url, !url.isEmpty, let address = URL(string: url) {
            Link(destination: address) {
              Label(videoLabel(address), systemImage: "link").font(.subheadline).foregroundStyle(ui.blue)
            }.tint(ui.blue).accessibilityIdentifier("calendar.detail.open-link")
            Text(url).font(.caption).foregroundStyle(.secondary).lineLimit(2)
          }
        }
      }
      info("note.text", "Notes") {
        Text(event.notes.isEmpty ? "No notes" : event.notes).font(.subheadline)
          .foregroundStyle(event.notes.isEmpty ? Color.secondary : Color.primary)
          .textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
      }
      info("repeat", "Repeat") {
        if let rule = event.repeatRule {
          Text(rule.frequency.rawValue.capitalized + " • Changes apply to the series.")
            .font(.subheadline).foregroundStyle(.secondary)
        } else {
          Text("Does not repeat").font(.subheadline).foregroundStyle(.secondary)
        }
      }
      info("bell", "Alerts") {
        Text(book.workspace.preferences.localNotices?.localEnabled == true
             ? "Uses your local reminder preferences when iOS permits. Check Alerts for scheduling status."
             : "Local reminders are off.").font(.subheadline).foregroundStyle(.secondary)
      }
      info("calendar.circle", "Calendar: " + title) {
        Text("Saved locally in this app").font(.subheadline).foregroundStyle(.secondary)
      }
      HStack(spacing: 8) {
        Button("Delete Event", role: .destructive) { deleting = true }
          .accessibilityIdentifier("calendar.detail.delete").keyboardShortcut(.delete, modifiers: .command)
        Button("Duplicate") {
          editing = EditItem(id: UUID(), existing: nil, day: date, prototype: event)
        }.accessibilityIdentifier("calendar.detail.duplicate").keyboardShortcut("d", modifiers: .command)
        Button("Template") {
          var next = book.workspace
          next.templates.append(CalendarTemplate(event: event))
          notice = book.commitWorkspace(next) ? "Template saved." : "Could not save the template."
        }.accessibilityIdentifier("calendar.detail.template")
      }.buttonStyle(.bordered).tint(ui.blue).controlSize(.small)
    }.padding(14)
  }

  private func mapURL(_ location: String) -> URL? {
    var parts = URLComponents()
    parts.scheme = "https"
    if book.workspace.preferences.preferredMaps == "Google Maps" {
      parts.host = "www.google.com"; parts.path = "/maps/search/"
      parts.queryItems = [URLQueryItem(name: "api", value: "1"), URLQueryItem(name: "query", value: location)]
    } else {
      parts.host = "maps.apple.com"; parts.queryItems = [URLQueryItem(name: "q", value: location)]
    }
    return parts.url
  }

  private func videoLabel(_ address: URL) -> String {
    let host = address.host?.lowercased() ?? ""
    if host == "meet.google.com" { return "Open saved Google Meet link" }
    if host == "zoom.us" || host.hasSuffix(".zoom.us") { return "Open saved Zoom link" }
    if host == "teams.microsoft.com" || host == "teams.live.com" { return "Open saved Teams link" }
    return "Open saved web link"
  }

  private func currentDisplay(_ event: PlanEvent) -> PlanEvent {
    // Reproject the saved record after an edit instead of displaying stale captured times.
    if let occurrence = presentedOccurrence, let token = occurrence.occurrenceToken,
       let day = Days.date(occurrence.day) {
      let from = Days.calendar.date(byAdding: .day, value: -2, to: day) ?? day
      let through = Days.calendar.date(byAdding: .day, value: 2, to: day) ?? day
      let fresh = CalendarOccurrence.visible([event], start: from, end: through, viewingZone: book.viewingZone)
      if let match = fresh.first(where: { $0.occurrenceToken == token }) { return match }
      if let source = occurrence.projection?.sourceDay {
        if let match = fresh.first(where: { $0.projection?.sourceDay == source && $0.day == occurrence.day }) { return match }
        if let match = fresh.first(where: { $0.projection?.sourceDay == source }) { return match }
      }
    }
    return CalendarOccurrence.anchor(event, viewingZone: book.viewingZone).first ?? event
  }

  private func info<Content: View>(_ icon: String, _ title: String, @ViewBuilder content: () -> Content) -> some View {
    HStack(alignment: .top, spacing: 11) {
      Image(systemName: icon).foregroundStyle(.secondary).frame(width: 19).accessibilityHidden(true)
      VStack(alignment: .leading, spacing: 4) {
        Text(title).font(.subheadline.weight(.semibold))
        content()
      }.frame(maxWidth: .infinity, alignment: .leading)
    }.padding(11).background(ui.card)
  }
}

private enum CalendarText {
  static func duration(_ m: Int) -> String {
    let h = m / 60, min = m % 60
    if h == 0 { return "\(min)m" }
    return min == 0 ? "\(h)h" : "\(h)h \(min)m"
  }
}

@MainActor
private struct CalendarExportSheet: View {
  let events: [PlanEvent]
  @ObservedObject var book: Book
  let close: () -> Void
  @State private var includeNotes = false
  @State private var includeDetails = false
  @State private var exporting = false
  @State private var document: EventCalendarDocument?
  @State private var status: String?

  private var hasNotes: Bool { events.contains { !$0.notes.isEmpty } }
  private var hasDetails: Bool { events.contains { $0.location?.isEmpty == false || $0.url?.isEmpty == false } }

  var body: some View {
    ScrollView {
      CalendarWarmCard(title: "Export .ics", local: true) {
        VStack(alignment: .leading, spacing: 10) {
          let label = events.count == 1 ? (events.first?.title ?? "") : "\(events.count) saved events"
          Text(label).accessibilityIdentifier("calendar.export.preview")
          Text("The file includes saved titles, dates, times, event IDs, export time, and any saved time zones or repeat rules. Unsaved edits are never included.")
            .font(.footnote).foregroundStyle(.secondary)
          if hasNotes {
            Button {
              includeNotes.toggle()
            } label: {
              Label(includeNotes ? "Leave saved notes out" : "Include saved notes",
                    systemImage: includeNotes ? "checkmark.square.fill" : "square")
                .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityValue(includeNotes ? "Included" : "Not included")
              .accessibilityIdentifier("calendar.export.notes")
          }
          Text(!hasNotes ? "These events have no saved notes." :
            includeNotes ? "The full saved notes will be included in this file." : "Saved notes are not included.")
            .font(.footnote).foregroundStyle(.secondary).accessibilityIdentifier("calendar.export.disclosure")
          if hasDetails { Toggle("Include saved locations and URLs", isOn: $includeDetails) }
          if let status { Text(status).font(.footnote) }
        }
      } footer: {
        Button("Save .ics file") { save() }.buttonStyle(CalendarWarmConfirmationStyle())
          .disabled(events.isEmpty).accessibilityIdentifier("calendar.export")
        CalendarWarmCancel(action: close).accessibilityIdentifier("calendar.export.cancel")
      }
    }.scrollDismissesKeyboard(.interactively)
    .fileExporter(isPresented: $exporting, document: document,
                  contentType: EventCalendarDocument.contentType, defaultFilename: "grapsee-calendar.ics") { result in
      document = nil
      switch result {
      case .success: status = "Calendar file saved."
      case .failure: status = "Could not save the file. Try another location."
      }
    }
  }

  private func save() {
    let notes = includeNotes, details = includeDetails
    includeNotes = false; includeDetails = false
    do {
      document = EventCalendarDocument(bytes: try CalendarExport.bytes(events, includeNotes: notes, includeDetails: details))
      exporting = true
    } catch { status = "Could not prepare the saved events for export." }
  }
}

@MainActor
private struct Editor: View {
  private enum Input: Hashable { case title, location, notes, url }
  @FocusState private var focusedInput: Input?
  @Environment(\.dynamicTypeSize) private var typeSize
  let item: EditItem
  @ObservedObject var book: Book
  let finish: (Date) -> Void
  @Environment(\.dismiss) private var dismiss
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @State private var title: String
  @State private var notes: String
  @State private var location: String
  @State private var url: String
  @State private var calendarKey: String
  @State private var date: Date
  @State private var allDay: Bool
  @State private var start: Date
  @State private var end: Date
  @State private var warning: String?
  @State private var options = false
  @State private var timeZoneID: String?
  @State private var repeatRule: EventRepeatRule?
  @State private var tool: CalendarEditorTool?
  @State private var conflict: PlanEvent?
  @State private var showAlerts = false

  init(item: EditItem, book: Book, finish: @escaping (Date) -> Void) {
    self.item = item; self.book = book; self.finish = finish
    let seed = item.existing ?? item.prototype
    _title = State(initialValue: seed?.title ?? "")
    _notes = State(initialValue: seed?.notes ?? "")
    _location = State(initialValue: seed?.location ?? "")
    _url = State(initialValue: seed?.url ?? "")
    _timeZoneID = State(initialValue: book.workspace.preferences.zoneForNewDraft(seed: seed,
      fromTimelineSlot: item.suggestedStart != nil, isTemplate: item.asTemplate))
    _repeatRule = State(initialValue: seed?.repeatRule)
    _calendarKey = State(initialValue: seed.map { book.calendarKey($0) } ?? book.workspace.preferences.calendarKey)
    _date = State(initialValue: item.day)
    _allDay = State(initialValue: seed?.start == nil && item.suggestedStart == nil)
    let minute = seed?.start ?? item.suggestedStart ?? 540
    _start = State(initialValue: Date(timeIntervalSince1970: Double(minute * 60)))
    _end = State(initialValue: Date(timeIntervalSince1970: Double((seed?.end ?? min(1439, minute + book.workspace.preferences.duration)) * 60)))
  }

  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var caption: String { item.asTemplate ? "New Template" : item.existing == nil ? "New Event" : "Edit Event" }
  private var barHeight: CGFloat { typeSize >= .xxLarge ? 44 : 32 }
  private var featuredChoices: [LocalCalendarChoice] {
    let pins = ["work", "personal", "focus"]
    return pins.compactMap { key in book.calendarChoices.first { $0.id == key } }
      + book.calendarChoices.filter { !pins.contains($0.id) }
  }

  var body: some View {
    VStack(spacing: 0) {
      HStack(spacing: 8) {
        Button("Cancel") { dismiss() }.font(.subheadline).foregroundStyle(.secondary)
          .frame(minHeight: barHeight).contentShape(Rectangle().inset(by: -4))
          .accessibilityIdentifier("calendar.cancel")
        Spacer(minLength: 0)
        Text(caption).font(.headline).accessibilityAddTraits(.isHeader)
        Spacer(minLength: 0)
        if focusedInput != nil {
          Button {
            focusedInput = nil
          } label: {
            Image(systemName: "keyboard.chevron.compact.down")
              .foregroundStyle(.secondary).frame(width: 36, height: barHeight)
              .contentShape(Rectangle().inset(by: -4))
          }
          .accessibilityLabel("Hide keyboard")
          .accessibilityIdentifier("calendar.editor.dismiss-keyboard")
        }
        Button("Save", action: save).font(.subheadline.weight(.semibold)).foregroundStyle(ui.blue)
          .frame(minHeight: barHeight).contentShape(Rectangle().inset(by: -4))
          .accessibilityIdentifier("calendar.save")
      }.padding(.horizontal, 14)
      ui.line
      ScrollView {
        VStack(spacing: 10) {
          VStack(alignment: .leading, spacing: 8) {
            TextField(item.asTemplate ? "Template title" : "Event title", text: $title)
              .focused($focusedInput, equals: .title)
              .submitLabel(.done).onSubmit { focusedInput = nil }
              .font((book.workspace.preferences.visibleEventText == .larger ? Font.title2 : .title3).weight(.semibold)).accessibilityIdentifier("calendar.title")
            ui.line
            ScrollView(.horizontal, showsIndicators: false) {
              HStack(spacing: 6) {
                ForEach(featuredChoices) { choice in
                  Button {
                    calendarKey = choice.id
                  } label: {
                    HStack(spacing: 4) {
                      Circle().fill(choice.accent.accent).frame(width: 6, height: 6).accessibilityHidden(true)
                      Text(choice.name).font(.caption).lineLimit(1)
                        .foregroundStyle(calendarKey == choice.id ? ui.blue : Color.primary)
                    }
                    .padding(.horizontal, 8).padding(.vertical, 5)
                    .background(choice.accent.accent.opacity(calendarKey == choice.id ? 0.24 : 0.10), in: Capsule())
                    .contentShape(Rectangle().inset(by: -3))
                  }.buttonStyle(.plain).accessibilityAddTraits(calendarKey == choice.id ? .isSelected : [])
                    .accessibilityIdentifier("calendar.editor.calendar." + choice.id)
                }
              }
            }
          }.padding(11).background(ui.card)
          schedule
          inputCard("mappin.and.ellipse") {
            VStack(alignment: .leading, spacing: 4) {
              TextField("Location", text: $location)
                .focused($focusedInput, equals: .location)
                .submitLabel(.done).onSubmit { focusedInput = nil }
                .accessibilityIdentifier("calendar.editor.location")
              if focusedInput == .location && book.workspace.preferences.suggestSavedLocations != false {
                let prompt = location.trimmingCharacters(in: .whitespacesAndNewlines)
                if prompt.count >= 2 {
                  ForEach(Array(book.savedPlaces.filter {
                    $0.localizedCaseInsensitiveContains(prompt) && $0 != location
                  }.prefix(4)), id: \.self) { place in
                    Button { location = place; focusedInput = nil } label: {
                      Label(place, systemImage: "mappin").font(.caption).foregroundStyle(ui.blue)
                    }.buttonStyle(.plain)
                  }
                }
              }
              if !url.isEmpty {
                Text(url).font(.caption).foregroundStyle(ui.blue).lineLimit(1)
              }
            }
          }
          Button { focusedInput = nil; tool = .repeating } label: {
            toolCard("repeat", title: "Repeat", text: repeatRule?.frequency.rawValue.capitalized ?? "Does not repeat")
          }.buttonStyle(.plain).accessibilityIdentifier("calendar.editor.repeat")
          Button { focusedInput = nil; showAlerts = true } label: {
            toolCard("bell", title: "Alerts", text: book.workspace.preferences.localNotices?.localEnabled == true
              ? "Local preferences enabled" : "Local reminders off")
          }.buttonStyle(.plain).accessibilityIdentifier("calendar.editor.alerts")
          inputCard("note.text") {
            TextField("Optional notes", text: $notes, axis: .vertical)
              .focused($focusedInput, equals: .notes)
              .lineLimit(2...8).accessibilityIdentifier("calendar.notes")
          }
          DisclosureGroup(isExpanded: $options) {
            TextField(preferredMeetingPlaceholder, text: $url)
              .focused($focusedInput, equals: .url)
              .submitLabel(.done).onSubmit { focusedInput = nil }
              .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
              .accessibilityIdentifier("calendar.editor.url").padding(.top, 7)
          } label: {
            Text("More options (URL)…").font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
          }.tint(ui.blue).padding(11).background(ui.card).accessibilityIdentifier("calendar.editor.options")
        }.padding(14)
      }
      .scrollDismissesKeyboard(.interactively)
      .background(ui.surface)
      if let warning {
        Text(warning).foregroundStyle(.red).font(.footnote)
          .frame(maxWidth: .infinity, alignment: .leading)
          .padding(.horizontal, 14).padding(.vertical, 5)
          .accessibilityIdentifier("calendar.error")
      }
      ui.footer(item.asTemplate ? "Save Template" : "Save Event", action: save)
        .accessibilityIdentifier("calendar.save.footer")
    }
    .background(ui.paper.ignoresSafeArea())
    .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
    .calendarOverlay(tool != nil, height: 580, close: { tool = nil }) {
      if let choice = tool { switch choice {
      case .start, .end:
        CalendarDateTimeTool(draft: CalendarDateTimeDraft(date: date, allDay: allDay, start: start, end: end,
                                                         editingEnd: choice == .end),
          mondayFirst: book.workspace.preferences.mondayFirst, duration: book.workspace.preferences.duration,
          findFree: nextFree, cancel: { tool = nil }, done: { result in
            date = result.date; allDay = result.allDay; start = result.start; end = result.end; tool = nil
          })
      case .zone:
        CalendarTimeZoneTool(selected: timeZoneID, cancel: { tool = nil }, done: { selection in
          timeZoneID = selection; tool = nil
        })
      case .repeating:
        CalendarRepeatTool(anchor: date, chosen: repeatRule, cancel: { tool = nil }, done: { selection in
          repeatRule = selection; tool = nil
        })
      } }
    }
    .fullScreenCover(isPresented: $showAlerts) {
      CalendarAlertsScreen(book: book, onDone: { showAlerts = false }, onNew: nil)
    }
    .calendarOverlay(conflict != nil, height: 610, close: { conflict = nil }) {
      if let pending = conflict {
        CalendarConflictScreen(draft: pending, book: book, dismiss: { conflict = nil },
          anotherTime: { conflict = nil; tool = .start },
          confirm: { adjusted in conflict = nil; completeSave(adjusted) })
      }
    }
  }

  private var schedule: some View {
    VStack(alignment: .leading, spacing: 8) {
      Toggle("All day", isOn: $allDay).font(.subheadline.weight(.semibold))
        .accessibilityIdentifier("calendar.editor.all-day")
      ui.line
      if !allDay && !item.asTemplate && typeSize < .xxLarge {
        ViewThatFits(in: .horizontal) {
          compactDateTimes
          stackedDateTimes
        }
      } else {
        stackedDateTimes
      }
      if !allDay {
        if minute(end) > minute(start) {
          Text(CalendarText.duration(minute(end) - minute(start))).font(.caption).foregroundStyle(.secondary)
            .frame(maxWidth: .infinity, alignment: .trailing)
        }
      }
      ui.line
      Button {
        focusedInput = nil; tool = .zone
      } label: {
        HStack {
          Text(timeZoneID != nil && !allDay ? "Time zone • " + (timeZoneID ?? "") :
            allDay ? "All-day date stays local" : "Local wall time • " + TimeZone.current.identifier)
            .font(.caption)
          Spacer()
          if !allDay { Image(systemName: "chevron.right").font(.caption) }
        }.foregroundStyle(.secondary).contentShape(Rectangle())
      }.buttonStyle(.plain).disabled(allDay)
        .accessibilityIdentifier("calendar.editor.timezone")
    }.padding(11).background(ui.card)
  }

  private var compactDateTimes: some View {
    VStack(spacing: 6) {
      HStack(spacing: 6) {
        Text("Starts").font(.subheadline.weight(.semibold))
        Spacer(minLength: 6)
        editorDatePicker("Start date").labelsHidden()
        editorTimePicker("Start time", at: $start, id: "start").labelsHidden()
      }
      ui.line
      HStack(spacing: 6) {
        Text("Ends").font(.subheadline.weight(.semibold))
        Spacer(minLength: 6)
        Text(Days.display(date, "MMMdyyyy")).font(.caption)
          .padding(.horizontal, 8).padding(.vertical, 6)
          .background(ui.rule.opacity(0.31), in: RoundedRectangle(cornerRadius: 7))
          .accessibilityLabel("End date, same day: " + Days.display(date, "MMMEdyyyy"))
        editorTimePicker("End time", at: $end, id: "end").labelsHidden()
      }
    }.frame(maxWidth: .infinity, alignment: .leading)
  }

  private var stackedDateTimes: some View {
    VStack(alignment: .leading, spacing: 8) {
      if !item.asTemplate {
        HStack {
          Text(allDay ? "Date" : "Starts").font(.subheadline)
          Spacer()
          editorDatePicker(allDay ? "Date" : "Starts")
        }
      }
      if !allDay {
        HStack {
          Text("Start time").font(.subheadline)
          Spacer()
          editorTimePicker("Start time", at: $start, id: "start")
        }
        ui.line
        HStack {
          Text("End time").font(.subheadline)
          Spacer()
          editorTimePicker("End time", at: $end, id: "end")
        }
      }
    }
  }

  private func editorDatePicker(_ label: String) -> some View {
    Button { focusedInput = nil; tool = .start } label: {
      Text(Days.display(date, "MMMdyyyy")).font(.caption)
        .padding(.horizontal, 8).padding(.vertical, 6)
        .background(ui.rule.opacity(0.31), in: RoundedRectangle(cornerRadius: 7))
    }.buttonStyle(.plain).accessibilityLabel(label + ": " + Days.display(date, "EEEEMMMMdyyyy"))
      .accessibilityIdentifier("calendar.editor.date")
  }

  private func editorTimePicker(_ label: String, at value: Binding<Date>, id: String) -> some View {
    Button { focusedInput = nil; tool = id == "end" ? .end : .start } label: {
      Text(book.clock(minute(value.wrappedValue))).font(.caption)
        .padding(.horizontal, 8).padding(.vertical, 6)
        .background(ui.rule.opacity(0.31), in: RoundedRectangle(cornerRadius: 7))
    }.buttonStyle(.plain).accessibilityLabel(label + ": " + book.clock(minute(value.wrappedValue)))
      .accessibilityIdentifier("calendar.editor." + id)
  }

  private func inputCard<Content: View>(_ symbol: String, @ViewBuilder content: () -> Content) -> some View {
    HStack(alignment: .top, spacing: 10) {
      Image(systemName: symbol).foregroundStyle(.secondary).frame(width: 19).accessibilityHidden(true)
      content().frame(maxWidth: .infinity, alignment: .leading)
    }.padding(11).background(ui.card)
  }

  private var preferredMeetingPlaceholder: String {
    switch book.workspace.preferences.preferredVideo {
    case "Google Meet": return "Paste a saved Google Meet URL"
    case "Zoom": return "Paste a saved Zoom URL"
    case "Microsoft Teams": return "Paste a saved Teams URL"
    default: return "Paste a web or meeting URL"
    }
  }

  private func toolCard(_ icon: String, title: String, text: String) -> some View {
    inputCard(icon) {
      HStack {
        VStack(alignment: .leading, spacing: 4) {
          Text(title).font(.subheadline.weight(.semibold))
          Text(text).font(.caption).foregroundStyle(.secondary)
        }
        Spacer()
        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
      }.contentShape(Rectangle())
    }
  }
  private func nextFree(_ day: Date, _ lower: Int, _ duration: Int) -> Int? {
    guard lower >= 0, duration > 0, lower + duration < 1440 else { return nil }
    let trial = PlanEvent(id: item.id, title: "Availability", day: Days.key(day),
                          start: lower, end: lower + duration, notes: "", timeZoneID: timeZoneID)
    return CalendarAvailability.nextStart(for: trial, among: book.events, atOrAfter: lower, viewingZone: book.viewingZone)
  }

  private func minute(_ date: Date) -> Int {
    Days.calendar.component(.hour, from: date) * 60 + Days.calendar.component(.minute, from: date)
  }
  private func clean(_ value: String) -> String {
    value.trimmingCharacters(in: .whitespacesAndNewlines)
  }
  private func save() {
    let choice = book.calendarChoices.first { $0.id == calendarKey }
    let accent = choice?.accent ?? .general
    var adjustedRule = repeatRule
    if adjustedRule?.frequency == .weekly, adjustedRule?.weekdays.isEmpty == false {
      adjustedRule?.weekdays.insert(Days.calendar.component(.weekday, from: date))
    }
    do {
      let event = try PlanEvent(id: item.id, title: clean(title), day: Days.key(date),
        start: allDay ? nil : minute(start), end: allDay ? nil : minute(end), notes: clean(notes),
        timeZoneID: allDay ? nil : timeZoneID, repeatRule: adjustedRule,
        category: accent == .general ? nil : accent, calendarID: UUID(uuidString: calendarKey),
        location: clean(location).isEmpty ? nil : clean(location), url: clean(url).isEmpty ? nil : clean(url)).checked()
      if !item.asTemplate && book.workspace.preferences.conflictWarnings == true,
         CalendarAvailability.firstConflictDay(event, among: book.events, today: book.homeToday, viewingZone: book.viewingZone) != nil {
        focusedInput = nil; conflict = event; return
      }
      completeSave(event)
    } catch { warning = error.localizedDescription }
  }

  private func completeSave(_ event: PlanEvent) {
    if item.asTemplate {
      var next = book.workspace
      next.templates.append(CalendarTemplate(event: event))
      guard book.commitWorkspace(next) else { warning = "Could not save the template."; return }
    } else {
      guard book.commit(book.events.filter { $0.id != item.id } + [event]) else {
        warning = "Could not save the event. Try again."; return
      }
      if let id = item.templateID {
        var next = book.workspace
        if let index = next.templates.firstIndex(where: { $0.id == id }), next.templates[index].uses < Int.max {
          next.templates[index].uses += 1
          _ = book.commitWorkspace(next)
        }
      }
    }
    let displayDay = CalendarOccurrence.anchor(event, viewingZone: book.viewingZone)
      .first.flatMap { Days.date($0.day) }
    finish(item.asTemplate ? date : (displayDay ?? date))
  }
}

private enum SearchWindow: String, CaseIterable { case any = "Any time", upcoming = "Upcoming", past = "Past" }

@MainActor
private struct CalendarSearch: View {
  @ObservedObject var book: Book
  let day: Date
  let onBack: () -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @State private var query = ""
  @FocusState private var queryFocused: Bool
  @State private var key: String?
  @State private var when: SearchWindow = .any
  @State private var hasLocation = false
  @State private var selected: PlanEvent?
  @State private var creating: EditItem?
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var term: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
  private var matching: [PlanEvent] {
    let words = term.split(whereSeparator: \.isWhitespace).map(String.init)
    let today = book.homeToday
    let horizon = min(Days.calendar.date(byAdding: .year, value: 1, to: today) ?? today, Days.date("2100-12-31")!)
    let now = book.currentInstant
    let minute = book.currentMinute
    let todayKey = Days.key(today)
    let finished: (PlanEvent) -> Bool = {
      if let projected = $0.projection { return projected.actualEnd <= now }
      return $0.day < todayKey || ($0.day == todayKey && ($0.end ?? 1440) <= minute)
    }
    let candidates = book.events.flatMap { event -> [PlanEvent] in
      guard event.repeatRule != nil else { return CalendarOccurrence.anchor(event, viewingZone: book.viewingZone) }
      if when != .past {
        let forward = CalendarOccurrence.visible([event], start: today, end: horizon, viewingZone: book.viewingZone, keepFutureSeries: true)
        if let next = forward.first(where: { !finished($0) }) { return [next] }
        // A finished appointment today must not suppress a very sparse next occurrence.
        if let tomorrow = Days.calendar.date(byAdding: .day, value: 1, to: today), tomorrow <= horizon,
           let next = CalendarOccurrence.visible([event], start: tomorrow, end: horizon,
              viewingZone: book.viewingZone, keepFutureSeries: true).first { return [next] }
      }
      let pastStart = max(Days.calendar.date(byAdding: .year, value: -1, to: today) ?? today, Days.date("1900-01-01")!)
      let recent = CalendarOccurrence.visible([event], start: pastStart, end: today, viewingZone: book.viewingZone)
      if let last = recent.last(where: finished) { return [last] }
      return CalendarOccurrence.anchor(event, viewingZone: book.viewingZone)
    }.sorted(by: PlanEvent.ordered)
    return candidates.filter { event in
      let label = [event.title, event.notes, event.location ?? "", event.url ?? "", book.calendarName(event)].joined(separator: " ")
      return (key == nil || book.calendarKey(event) == key)
        && (!hasLocation || event.location?.isEmpty == false)
        && words.allSatisfy { label.range(of: $0, options: [.caseInsensitive, .diacriticInsensitive], locale: .current) != nil }
    }
  }

  var body: some View {
    VStack(spacing: 0) {
      searchHeader
      filterBar
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 13) {
          let today = Days.key(book.homeToday)
          let snapshot = matching
          let minute = book.currentMinute
          let now = book.currentInstant
          let finished: (PlanEvent) -> Bool = {
            if let projected = $0.projection { return projected.actualEnd <= now }
            return $0.day < today || ($0.day == today && ($0.end ?? 1440) <= minute)
          }
          let upcoming = snapshot.filter { !finished($0) }
          let past = Array(snapshot.filter(finished).reversed())
          let displayed = when == .upcoming ? upcoming : when == .past ? past : upcoming + past
          if term.isEmpty && key == nil && when == .any && !hasLocation {
            Text("Search saved events by title, location or notes.").font(.subheadline).foregroundStyle(.secondary)
              .padding(11).frame(maxWidth: .infinity, alignment: .leading).background(ui.card)
          } else if displayed.isEmpty {
            Text("No matching events").font(.headline).padding(11).frame(maxWidth: .infinity, alignment: .leading)
              .background(ui.card)
          } else {
            if when != .past && !upcoming.isEmpty { results("UPCOMING MATCHES", upcoming) }
            if when != .upcoming && !past.isEmpty { results("PAST MATCHES", past) }
          }
        }.padding(14)
      }.background(ui.surface)
        .overlay(alignment: .bottomTrailing) {
          if book.ready {
            ui.floatingAdd(action: makeEvent).accessibilityIdentifier("calendar.search.fab")
          }
        }
      ui.footer(term.isEmpty ? "Add event…" : "Add event for " + String(term.prefix(30)) + "…",
                quickAdd: true, action: makeEvent)
    }
    .background(ui.paper.ignoresSafeArea())
    .fullScreenCover(item: $selected) { event in
      EventDetail(id: event.id, onBack: { selected = nil }, book: book, presentedOccurrence: event)
    }
    .fullScreenCover(item: $creating) { item in Editor(item: item, book: book) { _ in creating = nil } }
    .calendarMenuHost()
  }

  private var searchHeader: some View {
    HStack(spacing: 8) {
      Button(action: onBack) { Image(systemName: "chevron.left").frame(width: 26, height: 44) }
        .accessibilityLabel("Back")
      HStack(spacing: 6) {
        Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
        TextField("Find an event", text: $query).textInputAutocapitalization(.never)
          .focused($queryFocused).submitLabel(.search).onSubmit { queryFocused = false }
          .accessibilityIdentifier("calendar.search.query")
        if !query.isEmpty {
          Button { query = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
            .accessibilityLabel("Clear search")
        }
      }.padding(8).background(ui.card)
      Button("Cancel", action: onBack).font(.subheadline).frame(minHeight: 44)
        .accessibilityIdentifier("calendar.panel.done")
    }.buttonStyle(.plain).padding(.horizontal, 14)
  }

  private var filterBar: some View {
    VStack(alignment: .leading, spacing: 6) {
      ScrollView(.horizontal, showsIndicators: false) {
        HStack(spacing: 7) {
          CalendarWarmMenu("Filter Calendars") {
            Button("All Calendars") { key = nil }
            ForEach(book.calendarChoices) { choice in Button(choice.name) { key = choice.id } }
          } label: {
            Label(book.calendarChoices.first { $0.id == key }?.name ?? "All Calendars", systemImage: "chevron.down")
              .font(.caption).padding(7).background(ui.card)
          }.accessibilityIdentifier("calendar.search.calendar")
          CalendarWarmMenu("Filter Dates") {
            ForEach(SearchWindow.allCases, id: \.self) { value in Button(value.rawValue) { when = value } }
          } label: {
            Label("Date: " + when.rawValue, systemImage: "chevron.down").font(.caption).padding(7).background(ui.card)
          }.accessibilityIdentifier("calendar.search.date")
          ForEach(book.calendarChoices.prefix(4)) { choice in
            Button {
              key = key == choice.id ? nil : choice.id
            } label: {
              HStack(spacing: 4) {
                Circle().fill(choice.accent.accent).frame(width: 6, height: 6).accessibilityHidden(true)
                Text(choice.name).font(.caption).foregroundStyle(key == choice.id ? ui.blue : Color.primary)
              }.padding(7).background(ui.card)
            }.buttonStyle(.plain)
          }
        }.foregroundStyle(.primary).padding(.horizontal, 14).padding(.vertical, 3)
      }
      Button {
        hasLocation.toggle()
      } label: {
        Text("Has Location").font(.caption).padding(7).foregroundStyle(hasLocation ? ui.blue : Color.primary).background(ui.card)
      }.buttonStyle(.plain).accessibilityAddTraits(hasLocation ? .isSelected : [])
        .accessibilityIdentifier("calendar.search.has-location").padding(.horizontal, 14).padding(.bottom, 8)
    }
  }

  private func results(_ title: String, _ list: [PlanEvent]) -> some View {
    VStack(alignment: .leading, spacing: 9) {
      Text(title + " (\(list.count))").font(.caption).foregroundStyle(.secondary).accessibilityAddTraits(.isHeader)
      ForEach(list, id: \.renderID) { event in
        Button { selected = event } label: {
          VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .top) {
              Text(Days.display(Days.date(event.day) ?? day, "EEEEMMMdyyyy") + " • " + book.timeRange(event)
                + (event.projectionLabel.map { " • " + $0 } ?? ""))
                .font(.caption.weight(.semibold))
              Spacer(minLength: 5)
              if event.durationMinutes > 0 {
                Text(CalendarText.duration(event.durationMinutes)).font(.caption).foregroundStyle(.secondary)
              }
            }
            HStack(alignment: .top, spacing: 8) {
              Capsule().fill(event.displayCategory.accent).frame(width: 3, height: 32).accessibilityHidden(true)
              VStack(alignment: .leading, spacing: 4) {
                Text(event.title).font(.subheadline.weight(.semibold))
                Text(([book.calendarName(event), event.location ?? "", event.notes].filter { !$0.isEmpty }).joined(separator: " • "))
                  .font(.caption).foregroundStyle(.secondary).lineLimit(2)
              }
            }
          }.padding(11).frame(maxWidth: .infinity, alignment: .leading).background(ui.card)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.search.result")
      }
    }
  }

  private func makeEvent() {
    let seed = PlanEvent(id: UUID(), title: String(term.prefix(160)), day: Days.key(day),
                         start: nil, end: nil, notes: "", category: nil)
    creating = EditItem(id: UUID(), existing: nil, day: day, prototype: term.isEmpty ? nil : seed)
  }
}


// Native secondary workspace screens. All rows describe actual local state.
enum WorkspaceScreen: String {
  case calendars, templates, settings, appearance

  var title: String {
    switch self {
    case .calendars: return "Calendars & Focus Sets"
    case .templates: return "Event Templates"
    case .settings: return "Settings"
    case .appearance: return "Appearance & Views"
    }
  }
  var quickAction: String {
    switch self {
    case .calendars: return "Add new calendar…"
    case .templates: return "Add new event template…"
    case .settings, .appearance: return "Quick add event…"
    }
  }
}

private func workspaceCategoryName(_ category: CalendarCategory) -> String {
  switch category {
  case .general: return "General"
  case .work: return "Work"
  case .personal: return "Personal"
  case .focus: return "Focus"
  }
}

private func workspaceColor(_ category: CalendarCategory) -> Color {
  switch category {
  case .general: return Color(red: 0.42, green: 0.53, blue: 0.57)
  case .work: return Color(red: 0.20, green: 0.40, blue: 0.84)
  case .personal: return Color(red: 0.20, green: 0.62, blue: 0.42)
  case .focus: return Color(red: 0.63, green: 0.36, blue: 0.77)
  }
}

private enum WorkspaceTemplateFilter: String, CaseIterable {
  case all = "All", work = "Work", personal = "Personal", focus = "Focus", used = "Used"

  func includes(_ template: CalendarTemplate) -> Bool {
    switch self {
    case .all: return true
    case .work: return template.event.displayCategory == .work
    case .personal: return template.event.displayCategory == .personal
    case .focus: return template.event.displayCategory == .focus
    case .used: return template.uses > 0
    }
  }
}

private struct WorkspaceEditorDraft: Identifiable {
  enum Kind: Equatable { case calendar, focus }
  let kind: Kind
  let existingID: UUID?
  var name: String
  var accent: CalendarCategory
  var keys: Set<String>
  let id = UUID()

  var title: String {
    switch (kind, existingID) {
    case (.calendar, nil): return "Add Calendar"
    case (.calendar, _): return "Rename Calendar"
    case (.focus, nil): return "Create Focus Set"
    case (.focus, _): return "Edit Focus Set"
    }
  }
}

@MainActor
struct CalendarWorkspacePanels: View {
  @ObservedObject var book: Book
  let screen: WorkspaceScreen
  let onBack: () -> Void
  let onProfile: () -> Void
  let onNew: () -> Void
  let onTemplate: (CalendarTemplate) -> Void
  let onAddTemplate: () -> Void
  let onExportAll: () -> Void
  let onUtility: (CalendarUtility) -> Void

  @State private var draft: WorkspaceEditorDraft?
  @State private var addChoice = false
  @State private var choosingDuration = false
  @State private var choosingDefaultZone = false
  @State private var managesFocus = false
  @State private var alertsScreen = false
  @State private var newAfterAlerts = false
  @State private var query = ""
  @State private var templateFilter: WorkspaceTemplateFilter = .all
  @State private var error: String?
  @State private var pendingTemplateDeletion: CalendarTemplate?
  @State private var pendingFocusDeletion: CalendarFocusSet?
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .body) private var mainFont: CGFloat = 13
  @ScaledMetric(relativeTo: .footnote) private var secondaryFont: CGFloat = 10.8
  @ScaledMetric(relativeTo: .headline) private var titleFont: CGFloat = 18

  private var dark: Bool { (book.preferredScheme ?? savedAppearance ?? scheme) == .dark }
  private var palette: CalendarThemePalette { .init(dark: dark, accent: book.workspace.preferences.visibleAccentTheme) }
  private var blue: Color { palette.accentInk }
  private var fabBlue: Color { palette.action }
  private var paper: Color { palette.base }
  private var page: Color { palette.page }
  private var rule: Color { palette.line }
  private var selectedFill: Color { palette.selection }
  private var focusSets: [CalendarFocusSet] { book.workspace.focusSets }
  private var calendars: [LocalCalendarChoice] { book.calendarChoices }
  private var displayedKeys: Set<String> { Set(calendars.map(\.id)) }
  private var shownKeys: Set<String> { book.visibleKeys.intersection(displayedKeys) }
  private var compact: Bool { typeSize < .xxLarge }
  private var workspaceBarHeight: CGFloat { compact ? 34 : 44 }
  private var mutedText: Color { palette.muted }

  var body: some View {
    VStack(spacing: 0) {
      header
      divider
      if screen == .templates {
        templateFilters
        divider
      }
      ScrollView {
        VStack(alignment: .leading, spacing: 17) {
          switch screen {
          case .calendars: calendarContent
          case .templates: templateContent
          case .settings: settingsContent
          case .appearance: appearanceContent
          }
        }
        .padding(.horizontal, 14)
        .padding(.top, screen == .settings && compact ? 12 : 16)
        .padding(.bottom, 58)
        .frame(maxWidth: .infinity, alignment: .leading)
      }
      .background(page)
      .overlay(alignment: .bottomTrailing) {
        if !typeSize.isAccessibilitySize {
          Button(action: quickAction) {
            Image(systemName: "plus").font(.system(size: 20, weight: .medium))
              .foregroundStyle(.white).frame(width: 44, height: 44)
              .background(
                LinearGradient(colors: [palette.actionGradient[0], fabBlue],
                               startPoint: .topLeading, endPoint: .bottomTrailing),
                in: Circle()
              )
              .shadow(color: fabBlue.opacity(0.25), radius: 5, y: 4)
          }
          .buttonStyle(.plain)
          .accessibilityLabel(screen.quickAction)
          .accessibilityIdentifier("calendar.workspace.fab")
          .padding(.trailing, 14).padding(.bottom, 10)
        }
      }
      divider
      quickFooter
    }
    .background(paper.ignoresSafeArea())
    .tint(blue)
    .fullScreenCover(isPresented: $alertsScreen, onDismiss: {
      if newAfterAlerts { newAfterAlerts = false; onNew() }
    }) {
      CalendarAlertsScreen(book: book, onDone: { alertsScreen = false }, onNew: {
        newAfterAlerts = true; alertsScreen = false
      })
    }
    .calendarMenuHost()
    .calendarOverlay(choosingDefaultZone, height: 580, close: { choosingDefaultZone = false }) {
      CalendarTimeZoneTool(selected: book.workspace.preferences.availableDefaultTimeZoneID,
        defaultMode: true, cancel: { choosingDefaultZone = false }, done: { selection in
          updatePreference(\.defaultTimeZoneID, selection)
          choosingDefaultZone = false
        })
    }
    .calendarOverlay(choosingDuration, height: 425, close: { choosingDuration = false }) {
      CalendarDurationChoices(selected: book.workspace.preferences.duration, label: durationText,
        cancel: { choosingDuration = false }, choose: { minute in
          choosingDuration = false
          updatePreference(\.duration, minute)
        })
    }
    .calendarOverlay(addChoice, close: { addChoice = false }) {
      CalendarWarmCard(title: "Add to Calendars", subtitle: "Choose what you want to create", local: true) {
        CalendarWarmOption(title: "Add Calendar", subtitle: "Create a new local calendar",
                           icon: .addCalendar) { addChoice = false; newCalendar() }
          .accessibilityIdentifier("calendar.add-choice.calendar")
        CalendarWarmOption(title: "Create Focus Set", subtitle: "Group calendars and toggle them together",
                           icon: .focusSet) { addChoice = false; newFocus() }
          .accessibilityIdentifier("calendar.add-choice.focus")
      } footer: {
        CalendarWarmCancel { addChoice = false }.accessibilityIdentifier("calendar.add-choice.cancel")
      }
    }
    .calendarOverlay(draft != nil, close: { draft = nil }) {
      if let item = draft {
        WorkspaceDraftEditor(draft: item, calendars: calendars, onSave: saveDraft, close: { draft = nil }).id(item.id)
      }
    }
    .calendarConfirmation("Delete template?", message: "Saved events created from this template will remain.",
      shown: pendingTemplateDeletion != nil, confirm: "Delete Template", destructive: true,
      close: { pendingTemplateDeletion = nil }, action: { [pendingTemplateDeletion] in
        if let pendingTemplateDeletion { deleteTemplate(pendingTemplateDeletion) }
      })
    .calendarConfirmation("Delete focus set?", message: "Your calendars and events will remain.",
      shown: pendingFocusDeletion != nil, confirm: "Delete Focus Set", destructive: true,
      close: { pendingFocusDeletion = nil }, action: { [pendingFocusDeletion] in
        if let pendingFocusDeletion { deleteFocus(pendingFocusDeletion) }
      })
    .calendarConfirmation("Could not save", message: error ?? "", shown: error != nil,
                          cancel: nil, close: { error = nil })
    .environment(\.calendarAccentTheme, book.workspace.preferences.visibleAccentTheme)
    .environment(\.calendarAppearanceOverride, book.preferredScheme)
    .environment(\.colorScheme, book.preferredScheme ?? scheme)
  }

  private var header: some View {
    HStack(spacing: 7) {
      Button(action: onBack) {
        Image(systemName: "chevron.left").font(.system(size: 15, weight: .medium))
          .frame(width: 31, height: workspaceBarHeight).contentShape(Rectangle().inset(by: -4))
      }
      .buttonStyle(.plain)
      .accessibilityLabel("Back")
      .accessibilityIdentifier("calendar.panel.done")

      Text(screen.title).font(.system(size: titleFont, weight: .semibold))
        .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("calendar.workspace.title")
      Spacer(minLength: 3)
      switch screen {
      case .calendars:
        Button { addChoice = true } label: {
          Label("Add", systemImage: "plus").font(.system(size: mainFont))
            .frame(minHeight: workspaceBarHeight).contentShape(Rectangle().inset(by: -4))
        }.buttonStyle(.plain).foregroundStyle(blue).accessibilityIdentifier("calendar.calendar.add")
      case .templates:
        Button(action: onAddTemplate) {
          Label("Create", systemImage: "plus").font(.system(size: mainFont))
            .frame(minHeight: workspaceBarHeight).contentShape(Rectangle().inset(by: -4))
        }.buttonStyle(.plain).foregroundStyle(blue).accessibilityIdentifier("calendar.template.add")
      case .settings, .appearance: EmptyView()
      }
      Button(action: onProfile) {
        Image(systemName: "person.crop.circle")
          .font(.system(size: 21)).foregroundStyle(.secondary)
          .frame(width: 36, height: workspaceBarHeight).contentShape(Rectangle().inset(by: -5))
      }.buttonStyle(.plain).accessibilityLabel("Account and settings")
        .accessibilityIdentifier("calendar.workspace.profile")
    }
    .padding(.horizontal, 11).padding(.vertical, compact ? 0 : 3)
    .frame(minHeight: workspaceBarHeight)
    .background(paper)
  }

  private var divider: some View {
    Rectangle().fill(rule).frame(height: 0.65).accessibilityHidden(true)
  }

  private var quickFooter: some View {
    Button(action: quickAction) {
      HStack(spacing: 9) {
        Image(systemName: "plus")
        Text(screen.quickAction).font(.system(size: mainFont))
        Spacer(minLength: 0)
      }
      .foregroundStyle(.secondary)
      .padding(.horizontal, 12).frame(minHeight: 39)
      .background(palette.field, in: RoundedRectangle(cornerRadius: 9))
      .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(rule, lineWidth: 0.7) }
      .shadow(color: .black.opacity(dark ? 0 : 0.05), radius: 1.3, y: 1)
      .contentShape(Rectangle()).frame(minHeight: 44)
    }
    .buttonStyle(.plain)
    .accessibilityIdentifier("calendar.workspace.quick")
    .padding(.horizontal, 14).padding(.vertical, 5)
    .background(paper.ignoresSafeArea(edges: .bottom))
  }

  private func quickAction() {
    switch screen {
    case .calendars: addChoice = true
    case .templates: onAddTemplate()
    case .settings, .appearance: onNew()
    }
  }

  private func card<Content: View>(selected: Bool = false, @ViewBuilder content: () -> Content) -> some View {
    content()
      .frame(maxWidth: .infinity, alignment: .leading)
      .background(selected ? selectedFill : palette.tile, in: RoundedRectangle(cornerRadius: 10))
      .overlay {
        RoundedRectangle(cornerRadius: 10)
          .strokeBorder(selected ? blue.opacity(0.36) : rule, lineWidth: 0.75)
          .allowsHitTesting(false)
      }
      .shadow(color: .black.opacity(dark ? 0 : 0.065), radius: 1.5, y: 1)
  }

  private func sectionTitle(_ title: String) -> some View {
    Text(title.uppercased()).font(.system(size: secondaryFont, weight: .regular))
      .foregroundStyle(.secondary).accessibilityAddTraits(.isHeader)
  }

  // MARK: Calendars and focus sets

  private var calendarContent: some View {
    VStack(alignment: .leading, spacing: 17) {
      VStack(alignment: .leading, spacing: 8) {
        HStack {
          sectionTitle("Focus sets")
          Spacer()
          Button(managesFocus ? "Done" : "Manage") { managesFocus.toggle() }
            .font(.system(size: secondaryFont)).buttonStyle(.plain)
            .foregroundStyle(managesFocus ? blue : Color.secondary)
            .frame(minHeight: 32)
            .accessibilityIdentifier("calendar.focus.manage")
        }
        focusRow(name: "All Calendars", icon: "calendar", keys: displayedKeys, editable: nil)
        ForEach(focusSets, id: \.id) { set in
          focusRow(name: set.name, icon: "scope", keys: set.keys.intersection(displayedKeys), editable: set)
        }
        if managesFocus || focusSets.isEmpty {
          Button(action: newFocus) {
            Label("Create New Focus Set…", systemImage: "plus")
              .font(.system(size: mainFont))
              .frame(maxWidth: .infinity, minHeight: 42, alignment: .leading)
              .padding(.horizontal, 11).contentShape(Rectangle())
          }.buttonStyle(.plain).foregroundStyle(blue)
            .accessibilityIdentifier("calendar.focus.add")
        }
      }

      VStack(alignment: .leading, spacing: 8) {
        sectionTitle("Local calendars")
        card {
          VStack(spacing: 0) {
            ForEach(calendars.indices, id: \.self) { index in
              calendarRow(calendars[index])
              if index < calendars.count - 1 { divider }
            }
          }
        }
      }.padding(.top, compact ? 16 : 0)

      VStack(alignment: .leading, spacing: 8) {
        sectionTitle("Device & system calendars")
        card {
          VStack(alignment: .leading, spacing: 4) {
            Label("Local calendars only", systemImage: "lock")
              .font(.system(size: mainFont, weight: .medium))
            Text("This app has no connection to iOS Calendar or Contacts.")
              .font(.system(size: secondaryFont)).foregroundStyle(.secondary)
          }
          .padding(12)
        }
      }

      HStack(spacing: 8) {
        Button("Add Calendar…", action: newCalendar)
          .font(.system(size: mainFont))
          .padding(.horizontal, 10).frame(minHeight: 40)
          .background(paper, in: RoundedRectangle(cornerRadius: 8))
          .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(rule, lineWidth: 0.7) }
          .buttonStyle(.plain)
        Button("Create Focus Set…", action: newFocus)
          .font(.system(size: mainFont))
          .padding(.horizontal, 10).frame(minHeight: 40)
          .background(paper, in: RoundedRectangle(cornerRadius: 8))
          .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(rule, lineWidth: 0.7) }
          .buttonStyle(.plain)
      }
    }
  }

  private func focusRow(
    name: String, icon: String, keys: Set<String>, editable: CalendarFocusSet?
  ) -> some View {
    let selected = keys == shownKeys
    let matching = calendars.filter { keys.contains($0.id) }
    let subtitle = matching.isEmpty ? "No calendars" : matching.map(\.name).joined(separator: ", ")
    let count = matching.count
    return card(selected: selected) {
      HStack(spacing: 0) {
        Button { applyVisible(keys) } label: {
          HStack(spacing: 10) {
            Image(systemName: icon).font(.system(size: 16, weight: .medium))
              .foregroundStyle(.secondary).frame(width: 25)
            VStack(alignment: .leading, spacing: 3) {
              Text(name).font(.system(size: mainFont, weight: .semibold)).foregroundStyle(.primary)
              Text("\(subtitle) • \(count) \(count == 1 ? "calendar" : "calendars")")
                .font(.system(size: secondaryFont)).foregroundStyle(.secondary)
                .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
            }
            Spacer(minLength: 4)
            Image(systemName: selected ? "checkmark.circle.fill" : "circle")
              .font(.system(size: 16)).foregroundStyle(selected ? blue : Color.secondary.opacity(0.5))
          }
          .padding(10).frame(minHeight: 49)
          .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(selected ? "Shown" : "Not selected")
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(editable.map { "calendar.focus." + $0.id.uuidString } ?? "calendar.focus.all")
        if managesFocus, let set = editable {
          CalendarWarmMenu("Manage " + name) {
            Button("Edit Focus Set") { editFocus(set) }
            Button("Delete Focus Set", role: .destructive) { pendingFocusDeletion = set }
          } label: {
            Image(systemName: "ellipsis.circle")
              .frame(width: 44, height: 44)
              .foregroundStyle(.secondary)
              .contentShape(Rectangle())
          }.accessibilityLabel("Manage \(name)")
        }
      }
    }
  }

  private func calendarRow(_ calendar: LocalCalendarChoice) -> some View {
    let selected = shownKeys.contains(calendar.id)
    let count = book.events.filter { book.calendarKey($0) == calendar.id }.count
    let custom = book.workspace.calendars.first { $0.id.uuidString == calendar.id }
    return HStack(spacing: 0) {
      Button {
        var keys = shownKeys
        if selected { keys.remove(calendar.id) } else { keys.insert(calendar.id) }
        applyVisible(keys)
      } label: {
        HStack(spacing: 9) {
          Image(systemName: selected ? "checkmark.square.fill" : "square").font(.system(size: 17))
            .foregroundStyle(selected ? blue : Color.secondary.opacity(0.7))
            .frame(width: 22)
          Circle().fill(workspaceColor(calendar.accent)).frame(width: 11, height: 11)
            .accessibilityHidden(true)
          VStack(alignment: .leading, spacing: 3) {
            Text(calendar.name).font(.system(size: mainFont, weight: .medium)).foregroundStyle(.primary)
            Text(custom == nil ? "Local calendar" : "Custom local calendar")
              .font(.system(size: secondaryFont)).foregroundStyle(.secondary)
          }
          Spacer(minLength: 5)
          Text("\(count) \(count == 1 ? "event" : "events")")
            .font(.system(size: secondaryFont)).foregroundStyle(.secondary)
        }
        .padding(.horizontal, 10).padding(.vertical, 8).frame(minHeight: 44)
        .contentShape(Rectangle())
      }.buttonStyle(.plain)
        .accessibilityLabel(calendar.name + ", \(count) \(count == 1 ? "event" : "events")")
        .accessibilityValue(selected ? "Shown" : "Hidden")
        .accessibilityIdentifier("calendar.category." + calendar.id)
      if let custom {
        Button { editCalendar(custom) } label: {
          Image(systemName: "info.circle").foregroundStyle(.secondary)
            .frame(width: 35, height: 44).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel("Rename " + calendar.name)
      }
    }
  }

  private func applyVisible(_ keys: Set<String>) {
    var next = book.workspace
    next.visible = keys == displayedKeys ? nil : keys
    commit(next)
  }

  private func newCalendar() {
    draft = WorkspaceEditorDraft(kind: .calendar, existingID: nil, name: "", accent: .work, keys: [])
  }
  private func editCalendar(_ calendar: CustomCalendar) {
    draft = WorkspaceEditorDraft(kind: .calendar, existingID: calendar.id,
                                 name: calendar.name, accent: calendar.accent, keys: [])
  }
  private func newFocus() {
    draft = WorkspaceEditorDraft(kind: .focus, existingID: nil, name: "", accent: .general, keys: shownKeys)
  }
  private func editFocus(_ set: CalendarFocusSet) {
    draft = WorkspaceEditorDraft(kind: .focus, existingID: set.id,
                                 name: set.name, accent: .general, keys: set.keys.intersection(displayedKeys))
  }

  private func saveDraft(_ item: WorkspaceEditorDraft) -> String? {
    let name = item.name.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !name.isEmpty, name.utf16.count <= 50 else { return "Use a name between 1 and 50 characters." }
    var next = book.workspace
    switch item.kind {
    case .calendar:
      guard !calendars.contains(where: { choice in
        choice.id != item.existingID?.uuidString && choice.name.localizedCaseInsensitiveCompare(name) == .orderedSame
      }) else { return "A calendar already uses this name." }
      if let existingID = item.existingID,
         let index = next.calendars.firstIndex(where: { $0.id == existingID }) {
        next.calendars[index] = CustomCalendar(id: existingID, name: name, accent: next.calendars[index].accent)
      } else {
        let id = UUID()
        next.calendars.append(CustomCalendar(id: id, name: name, accent: item.accent))
        if next.visible != nil { next.visible?.insert(id.uuidString) }
      }
    case .focus:
      guard name.localizedCaseInsensitiveCompare("All Calendars") != .orderedSame,
            !next.focusSets.contains(where: { candidate in
              candidate.id != item.existingID && candidate.name.localizedCaseInsensitiveCompare(name) == .orderedSame
            })
      else { return "A focus set already uses this name." }
      let keys = item.keys.intersection(displayedKeys)
      guard !keys.isEmpty else { return "Select at least one calendar." }
      let focus = CalendarFocusSet(id: item.existingID ?? UUID(), name: name, keys: keys)
      if let index = next.focusSets.firstIndex(where: { $0.id == focus.id }) {
        next.focusSets[index] = focus
      } else { next.focusSets.append(focus) }
    }
    guard book.commitWorkspace(next) else { return book.workspaceError ?? "Your changes were not saved." }
    return nil
  }

  private func deleteFocus(_ set: CalendarFocusSet) {
    var next = book.workspace
    next.focusSets.removeAll { $0.id == set.id }
    pendingFocusDeletion = nil
    commit(next)
  }

  // MARK: Saved templates

  private var templateFilters: some View {
    VStack(alignment: .leading, spacing: compact ? 7 : 11) {
      HStack(spacing: 8) {
        Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
        TextField("Search templates…", text: $query)
          .font(.system(size: mainFont))
          .accessibilityIdentifier("calendar.template.search")
        if !query.isEmpty {
          Button { query = "" } label: {
            Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
              .frame(width: 32, height: 32)
          }.buttonStyle(.plain).accessibilityLabel("Clear search")
        }
      }
      .padding(.horizontal, 10).frame(minHeight: 38)
      .background(palette.field, in: RoundedRectangle(cornerRadius: 9))
      .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(rule, lineWidth: 0.7) }

      ScrollView(.horizontal, showsIndicators: false) {
        HStack(spacing: 7) {
          ForEach(WorkspaceTemplateFilter.allCases, id: \.self) { filter in
            Button { templateFilter = filter } label: {
              Text(filter.rawValue).font(.system(size: mainFont))
                .foregroundStyle(templateFilter == filter ? blue : Color.primary)
                .padding(.horizontal, 10).frame(minHeight: 30)
                .background(templateFilter == filter ? selectedFill : paper, in: Capsule())
                .overlay { Capsule().strokeBorder(templateFilter == filter ? Color.clear : rule, lineWidth: 0.7) }
                .frame(minHeight: compact ? 36 : 44)
                .contentShape(Rectangle().inset(by: -3))
            }.buttonStyle(.plain)
              .accessibilityAddTraits(templateFilter == filter ? .isSelected : [])
              .accessibilityIdentifier("calendar.template.filter." + filter.rawValue)
          }
        }
      }
    }
    .padding(.horizontal, 14).padding(.vertical, compact ? 7 : 8)
    .background(paper)
  }

  private var matchedTemplates: [CalendarTemplate] {
    let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
    return book.workspace.templates.filter { template in
      templateFilter.includes(template) && (
        term.isEmpty ||
        template.event.title.localizedCaseInsensitiveContains(term) ||
        template.event.notes.localizedCaseInsensitiveContains(term) ||
        (template.event.location ?? "").localizedCaseInsensitiveContains(term)
      )
    }
  }

  private var templateContent: some View {
    let matches = matchedTemplates
    let mostUsed = Array(matches.filter { $0.uses > 0 }.sorted {
      if $0.uses != $1.uses { return $0.uses > $1.uses }
      return $0.event.title.localizedCaseInsensitiveCompare($1.event.title) == .orderedAscending
    }.prefix(4))
    let usedIDs = Set(mostUsed.map(\.id))
    let remaining = matches.filter { !usedIDs.contains($0.id) }
    return VStack(alignment: .leading, spacing: 18) {
      if matches.isEmpty {
        card {
          VStack(alignment: .leading, spacing: 6) {
            Text(book.workspace.templates.isEmpty ? "No event templates" : "No matching templates")
              .font(.system(size: mainFont, weight: .semibold))
            Text(book.workspace.templates.isEmpty
                 ? "Create a reusable event with the details you use most often."
                 : "Try a different search or filter.")
              .font(.system(size: secondaryFont)).foregroundStyle(.secondary)
          }.padding(13)
        }
      } else {
        if !mostUsed.isEmpty { templateGroup("Frequently used", templates: mostUsed) }
        if !remaining.isEmpty { templateGroup("All templates", templates: remaining) }
      }
    }
  }

  private func templateGroup(_ title: String, templates: [CalendarTemplate]) -> some View {
    VStack(alignment: .leading, spacing: 9) {
      sectionTitle("\(title) (\(templates.count))")
      ForEach(templates, id: \.id) { template in templateRow(template) }
    }
  }

  private func templateRow(_ template: CalendarTemplate) -> some View {
    let event = template.event
    return card {
      HStack(alignment: .top, spacing: 8) {
        VStack(alignment: .leading, spacing: 5) {
          Text(event.title).font(.system(size: mainFont, weight: .semibold))
            + Text(" · " + durationLabel(event)).font(.system(size: mainFont)).foregroundColor(.secondary)
          Text(templateDetail(event)).font(.system(size: secondaryFont)).foregroundStyle(.secondary)
            .lineLimit(typeSize.isAccessibilitySize ? nil : 3)
          if !event.notes.isEmpty {
            Label(event.notes, systemImage: "note.text").font(.system(size: secondaryFont))
              .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
              .foregroundStyle(.secondary)
          }
        }.frame(maxWidth: .infinity, alignment: .leading)
        VStack(spacing: 2) {
          Button { onTemplate(template) } label: {
            Text("Use").font(.system(size: mainFont, weight: .medium))
              .padding(.horizontal, 8).padding(.vertical, 5)
              .background(selectedFill, in: RoundedRectangle(cornerRadius: 6))
              .frame(minHeight: 36)
          }.buttonStyle(.plain).foregroundStyle(blue)
            .accessibilityLabel("Use " + event.title)
            .accessibilityIdentifier("calendar.template.use." + template.id.uuidString)
          CalendarWarmMenu("Manage " + event.title) {
            Button("Delete Template", role: .destructive) { pendingTemplateDeletion = template }
          } label: {
            Image(systemName: "ellipsis").foregroundStyle(.secondary)
              .frame(width: 35, height: 33)
              .contentShape(Rectangle())
          }.accessibilityLabel("Manage " + event.title)
        }
      }
      .padding(10).padding(.leading, 8).frame(minHeight: 57)
      .overlay(alignment: .leading) {
        RoundedRectangle(cornerRadius: 2).fill(workspaceColor(event.displayCategory))
          .frame(width: 4).padding(.vertical, 10).padding(.leading, 8)
          .allowsHitTesting(false).accessibilityHidden(true)
      }
    }
  }

  private func templateDetail(_ event: PlanEvent) -> String {
    var values = [book.calendarName(event)]
    if let start = event.start, let end = event.end {
      values.append(formatMinute(start) + " – " + formatMinute(end))
    } else {
      values.append("All day")
    }
    if let location = event.location, !location.isEmpty { values.append(location) }
    return values.joined(separator: " · ")
  }

  private func durationLabel(_ event: PlanEvent) -> String {
    guard event.start != nil else { return "All day" }
    return durationText(event.durationMinutes)
  }

  private func durationText(_ minutes: Int) -> String {
    if minutes < 60 { return "\(minutes)m" }
    return "\(minutes / 60)h" + (minutes % 60 == 0 ? "" : " \(minutes % 60)m")
  }

  private func formatMinute(_ minute: Int) -> String {
    if !book.workspace.preferences.twelveHour { return String(format: "%02d:%02d", minute / 60, minute % 60) }
    let hour = minute / 60
    return String(format: "%d:%02d ", hour % 12 == 0 ? 12 : hour % 12, minute % 60)
      + (hour < 12 ? "AM" : "PM")
  }

  private func deleteTemplate(_ template: CalendarTemplate) {
    var next = book.workspace
    next.templates.removeAll { $0.id == template.id }
    pendingTemplateDeletion = nil
    commit(next)
  }

  // MARK: Settings (only implemented preferences are actionable).

  private var settingsContent: some View {
    VStack(alignment: .leading, spacing: compact ? 14 : 18) {
      if let failure = book.workspaceError {
        Label(failure, systemImage: "exclamationmark.triangle").font(.footnote)
          .foregroundStyle(.secondary).accessibilityIdentifier("calendar.settings.storage-error")
      }
      settingsGroup("General") {
        settingChoice("Start Week On", value: book.workspace.preferences.mondayFirst ? "Monday" : "Sunday",
          id: "calendar.settings.week-start") {
          Button("Sunday") { updatePreference(\.mondayFirst, false) }
          Button("Monday") { updatePreference(\.mondayFirst, true) }
        }
        divider
        settingChoice("Time Format", value: book.workspace.preferences.twelveHour ? "12-hour (1:00 PM)" : "24-hour (13:00)",
          id: "calendar.settings.time-format") {
          Button("12-hour (1:00 PM)") { updatePreference(\.twelveHour, true) }
          Button("24-hour (13:00)") { updatePreference(\.twelveHour, false) }
        }
        divider
        Button { choosingDuration = true } label: {
          settingRow("Default Event Duration", value: durationText(book.workspace.preferences.duration), actionable: true)
        }.buttonStyle(.plain)
          .accessibilityLabel("Default Event Duration")
          .accessibilityValue(durationText(book.workspace.preferences.duration))
          .accessibilityIdentifier("calendar.settings.duration")
        divider
        Button { choosingDefaultZone = true } label: {
          VStack(alignment: .leading, spacing: 3) {
            settingRow("Default Time Zone Lock", value: defaultZoneLabel, actionable: true)
            Text("New timed drafts and Quick Add use this zone. Explicit timeline slots and all-day dates stay local.")
              .font(.caption2).foregroundStyle(.secondary).padding(.horizontal, 9).padding(.bottom, 7)
          }.contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel("Default Time Zone Lock")
          .accessibilityValue(defaultZoneLabel).accessibilityIdentifier("calendar.settings.default-zone")
      }
      appearanceContent
      settingsGroup("Defaults & Notifications") {
        let current = calendars.first { $0.id == book.workspace.preferences.calendarKey }
        settingChoice("Default Calendar", value: current?.name ?? "General",
          id: "calendar.settings.default-calendar") {
          ForEach(calendars, id: \.id) { choice in
            Button(choice.name) { updatePreference(\.calendarKey, choice.id) }
          }
        }
        divider
        Button { alertsScreen = true } label: {
          settingRow("Alerts & Notifications", value: "Local preferences", actionable: true)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.settings.alerts")
        divider
        settingRow("Device Notifications", value: book.workspace.preferences.localNotices?.localEnabled == true
                   ? "Enabled by preference" : "Off", actionable: false)
      }
      settingsGroup("Calendar Tools") {
        utilityButton(.location, id: "location")
        divider
        utilityButton(.shortcuts, id: "shortcuts")
        divider
        utilityButton(.data, id: "data")
        divider
        utilityButton(.offline, id: "offline")
      }
      settingsGroup("Local Data & Privacy") {
        settingRow("Local Storage", value: "On this device", actionable: false)
        divider
        Button(action: onExportAll) {
          settingRow("Export All Data (.ics)", value: "\(book.events.count) events", actionable: true)
            .contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.settings.export")
        divider
        settingRow("Manual event backup", value: book.backupDate == nil ? "None" : "On this device", actionable: false)
      }
      settingsGroup("About") {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        settingRow("Grapsee Calendar", value: version.map { "Version " + $0 } ?? "Local app", actionable: false)
        divider
        settingRow("Local data", value: "No Grapsee sync", actionable: false)
      }
    }
  }

  private func utilityButton(_ tool: CalendarUtility, id: String) -> some View {
    Button { onUtility(tool) } label: { settingRow(tool.title, value: "", actionable: true) }
      .buttonStyle(.plain).accessibilityIdentifier("calendar.settings.utility." + id)
  }

  private var appearanceContent: some View {
    settingsGroup("Appearance") {
      let names = ["system": "System", "light": "Light (Cream)", "dark": "Dark"]
      settingChoice("Theme", value: names[book.workspace.preferences.theme] ?? "System", id: "calendar.settings.theme") {
        ForEach(["system", "light", "dark"], id: \.self) { key in
          Button(names[key] ?? key) { updatePreference(\.theme, key) }
        }
      }
      divider
      settingChoice("Event Typography", value: book.workspace.preferences.visibleEventText.label,
                    id: "calendar.settings.event-text") {
        ForEach(CalendarEventText.allCases, id: \.self) { choice in
          Button(choice.label) { updatePreference(\.eventText, Optional(choice)) }
        }
      }
      divider
      settingChoice("Month Grid Density", value: book.workspace.preferences.visibleMonthDensity.label,
                    id: "calendar.settings.month-density") {
        ForEach(CalendarMonthDensity.allCases, id: \.self) { choice in
          Button(choice.label) { updatePreference(\.monthDensity, Optional(choice)) }
        }
      }
      divider
      settingChoice("Color Palette", value: book.workspace.preferences.visibleAccentTheme.label,
                    id: "calendar.settings.accent") {
        ForEach(CalendarAccentTheme.allCases, id: \.self) { choice in
          Button(choice.label) { updatePreference(\.accentTheme, Optional(choice)) }
        }
      }
      divider
      Toggle("Show week numbers", isOn: Binding(
        get: { book.workspace.preferences.showWeekNumbers ?? false },
        set: { updatePreference(\.showWeekNumbers, Optional($0)) }
      )).font(.subheadline).padding(.horizontal, 9).frame(minHeight: 44)
        .accessibilityIdentifier("calendar.settings.show-week-numbers")
    }
  }

  private func settingsGroup<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
    VStack(alignment: .leading, spacing: compact ? 6 : 7) {
      sectionTitle(title)
      card { VStack(spacing: 0, content: content) }
    }
  }

  private func settingRow(_ title: String, value: String, actionable: Bool) -> some View {
    Group {
      if typeSize.isAccessibilitySize {
        VStack(alignment: .leading, spacing: 3) {
          Text(title).font(.system(size: mainFont, weight: .medium))
          Text(value).font(.system(size: secondaryFont)).foregroundStyle(mutedText)
        }.frame(maxWidth: .infinity, alignment: .leading)
      } else {
        HStack(spacing: 5) {
          Text(title).font(.system(size: mainFont))
          Spacer(minLength: 4)
          Text(value).font(.system(size: mainFont)).foregroundStyle(mutedText)
            .multilineTextAlignment(.trailing)
          if actionable {
            Image(systemName: "chevron.right").font(.system(size: 10, weight: .medium))
              .foregroundStyle(mutedText).accessibilityHidden(true)
          }
        }
      }
    }
    .padding(.horizontal, 11).padding(.vertical, compact ? 5 : 8)
    .frame(minHeight: compact ? (actionable ? 33 : 28) : (actionable ? 44 : 34))
    .contentShape(Rectangle().inset(by: actionable && compact ? -3 : 0))
    .accessibilityElement(children: .combine)
  }

  private func settingChoice<Content: View>(
    _ title: String, value: String, id: String, @ViewBuilder choices: @escaping () -> Content
  ) -> some View {
    CalendarWarmMenu(title, content: choices) {
      settingRow(title, value: value, actionable: true)
    }.buttonStyle(.plain)
      .accessibilityLabel(title)
      .accessibilityValue(value)
      .accessibilityIdentifier(id)
  }

  private var defaultZoneLabel: String {
    if let selected = book.workspace.preferences.availableDefaultTimeZoneID { return selected }
    if book.workspace.preferences.defaultTimeZoneID != nil { return "Zone unavailable · Device local" }
    return "Device local"
  }

  private var deviceZone: String {
    let zone = TimeZone.current
    let seconds = zone.secondsFromGMT()
    let sign = seconds < 0 ? "−" : "+"
    let hour = abs(seconds) / 3600
    let minute = abs(seconds) / 60 % 60
    let suffix = minute == 0 ? "" : String(format: ":%02d", minute)
    return "Device local (GMT\(sign)\(hour)\(suffix))"
  }

  private func updatePreference<Value>(_ key: WritableKeyPath<CalendarPreferences, Value>, _ value: Value) {
    var next = book.workspace
    next.preferences[keyPath: key] = value
    commit(next)
  }

  private func commit(_ snapshot: CalendarWorkspace) {
    if !book.commitWorkspace(snapshot) {
      error = book.workspaceError ?? "Your changes were not saved."
    }
  }
}

@MainActor
private struct WorkspaceDraftEditor: View {
  @State var draft: WorkspaceEditorDraft
  let calendars: [LocalCalendarChoice]
  let onSave: (WorkspaceEditorDraft) -> String?
  let close: () -> Void
  @State private var error: String?
  @FocusState private var editingName: Bool

  var body: some View {
    CalendarWarmCard(title: draft.title, local: true) {
      VStack(alignment: .leading, spacing: 6) {
        HStack {
          TextField(draft.kind == .calendar ? "Calendar name" : "Focus set name", text: $draft.name)
            .focused($editingName).submitLabel(.done).onSubmit { editingName = false }
            .textFieldStyle(.plain).modifier(CalendarWarmField()).accessibilityIdentifier("calendar.workspace.name")
          if editingName {
            Button { editingName = false } label: {
              Image(systemName: "keyboard.chevron.compact.down").frame(width: 44, height: 44)
            }.buttonStyle(.plain).accessibilityLabel("Hide keyboard").accessibilityIdentifier("calendar.workspace.keyboard")
          }
        }
        if draft.kind == .calendar && draft.existingID == nil {
          Text("Color").font(.caption).foregroundStyle(.secondary)
          ForEach(CalendarCategory.allCases, id: \.self) { category in
            Button { draft.accent = category } label: {
              Label(workspaceCategoryName(category),
                    systemImage: draft.accent == category ? "checkmark.circle.fill" : "circle")
            }.buttonStyle(CalendarWarmRowStyle()).accessibilityAddTraits(draft.accent == category ? .isSelected : [])
          }
        }
        if draft.kind == .focus {
          Text("Calendars").font(.caption).foregroundStyle(.secondary)
          ForEach(calendars, id: \.id) { choice in
            Toggle(isOn: Binding(get: { draft.keys.contains(choice.id) }, set: { selected in
              if selected { draft.keys.insert(choice.id) } else { draft.keys.remove(choice.id) }
            })) {
              Label(choice.name, systemImage: "circle.fill")
            }.accessibilityIdentifier("calendar.focus.edit." + choice.id)
          }
        }
        if let error { Text(error).font(.footnote).foregroundStyle(.red) }
      }
    } footer: {
      Button("Save") {
        if let issue = onSave(draft) { error = issue } else { close() }
      }.buttonStyle(CalendarWarmConfirmationStyle()).accessibilityIdentifier("calendar.workspace.save")
      CalendarWarmCancel(action: close).accessibilityIdentifier("calendar.workspace.cancel")
    }
  }
}

private struct CalendarToolHeader: View {
  let title: String
  let action: String
  let cancel: () -> Void
  let done: () -> Void
  let actionID: String
  var body: some View {
    HStack {
      Button("Cancel", action: cancel).foregroundStyle(.secondary).frame(minHeight: 44)
      Spacer(minLength: 4)
      Text(title).font(.headline).accessibilityAddTraits(.isHeader)
      Spacer(minLength: 4)
      Button(action, action: done).font(.subheadline.weight(.semibold))
        .frame(minHeight: 44).accessibilityIdentifier(actionID)
    }.font(.subheadline).padding(.horizontal, 14)
  }
}

private struct CalendarViewMenu: View {
  let mode: Mode
  let showWeekNumbers: Bool
  let onSelect: (Mode) -> Void
  let onToggleWeekNumbers: () -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  var body: some View {
    ScrollView {
      VStack(spacing: 0) {
        Text("SWITCH CALENDAR VIEW").font(.caption.weight(.semibold))
          .foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading)
          .padding(10).background(ui.surface)
        ui.line
        ForEach(Array(Mode.allCases.enumerated()), id: \.offset) { i, value in
          Button { onSelect(value) } label: {
            HStack(spacing: 9) {
              Image(systemName: value == mode ? "checkmark" : value.menuIcon)
                .foregroundStyle(value == mode ? ui.blue : Color.secondary).frame(width: 17)
              VStack(alignment: .leading, spacing: 2) {
                Text(value.menuTitle).font(.subheadline.weight(.semibold))
                Text(value.menuDetail).font(.caption).foregroundStyle(.secondary)
              }
              Spacer(minLength: 3)
              if !typeSize.isAccessibilitySize {
                Text("⌘\(i+1)").font(.caption2.monospaced()).foregroundStyle(.secondary)
                  .padding(4).background(ui.surface, in: RoundedRectangle(cornerRadius: 4))
                  .accessibilityHidden(true)
              }
            }.padding(.horizontal, 12).padding(.vertical, 5)
              .frame(maxWidth: .infinity, minHeight: 45, alignment: .leading).contentShape(Rectangle())
          }.buttonStyle(.plain)
            .accessibilityAddTraits(value == mode ? .isSelected : [])
            .accessibilityIdentifier("calendar.view-menu." + value.rawValue)
            .keyboardShortcut(KeyEquivalent(Character(String(i+1))), modifiers: .command)
          ui.line
        }
        Button(action: onToggleWeekNumbers) {
          Label("Show week numbers", systemImage: showWeekNumbers ? "checkmark.square.fill" : "square")
            .font(.subheadline).frame(maxWidth: .infinity, minHeight: 42, alignment: .leading)
            .padding(.horizontal, 12).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityValue(showWeekNumbers ? "On" : "Off")
          .accessibilityIdentifier("calendar.view-menu.week-numbers")
        Label("Cross-device sync unavailable", systemImage: "icloud.slash")
          .font(.caption).foregroundStyle(.secondary).padding(.horizontal, 12)
          .frame(maxWidth: .infinity, minHeight: 37, alignment: .leading)
      }
    }.frame(idealWidth: 290, maxWidth: 330, idealHeight: 390, maxHeight: 490)
      .background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base)
  }
}

private struct CalendarJumpPanel: View {
  let current: Date
  let today: Date
  let mode: Mode
  let cancel: () -> Void
  let go: (Date) -> Void
  @State var selected: Date
  @State private var selectingYear = false
  @State private var proposedYear = 2027
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  init(current: Date, today: Date, mode: Mode, cancel: @escaping () -> Void,
       go: @escaping (Date) -> Void, selected: Date) {
    self.current = current; self.today = today; self.mode = mode
    self.cancel = cancel; self.go = go; _selected = State(initialValue: selected)
  }
  private var monthCount: Int { Days.calendar.range(of: .day, in: .month, for: selected)?.count ?? 31 }
  private var year: Int { Days.calendar.component(.year, from: selected) }
  private var month: Int { Days.calendar.component(.month, from: selected) }
  private var day: Int { Days.calendar.component(.day, from: selected) }

  var body: some View {
    GeometryReader { geo in
      VStack(spacing: 0) {
        HStack(spacing: 9) {
          Button("Cancel", action: cancel).foregroundStyle(.secondary).frame(minHeight: 44)
          Spacer()
          Button("Today") { selected = today }.buttonStyle(.bordered)
          Button("Go") { go(selected) }.buttonStyle(.borderedProminent)
            .accessibilityIdentifier("calendar.jump.go")
        }.font(.subheadline).padding(.horizontal, 14)
        ui.line
        ScrollView {
          VStack(alignment: .leading, spacing: 10) {
            Text("Jump to Date").font(.headline).accessibilityAddTraits(.isHeader)
            ForEach(0..<2, id: \.self) { index in
              ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                  if index == 0 {
                    shortcut("Today", today, id: "today")
                    if let tomorrow = shifted(1) { shortcut("Tomorrow", tomorrow, id: "tomorrow") }
                    if let monday = shifted(nextMonday) { shortcut("Next Monday", monday, id: "next-monday") }
                  } else {
                    let next = Days.stepMonth(today, 1)
                    shortcut("Next Month", next, id: "next-month")
                    Button { proposedYear = year; selectingYear = true } label: { chip("Custom Year") }
                      .buttonStyle(.plain).accessibilityIdentifier("calendar.jump.custom-year")
                  }
                }
              }
            }
            if typeSize.isAccessibilitySize {
              DatePicker("Selected date", selection: $selected,
                         in: Days.date("1900-01-01")!...Days.date("2100-12-31")!, displayedComponents: .date).datePickerStyle(.wheel)
            } else {
              HStack(spacing: 5) {
                Picker("Month", selection: Binding(get: { month }, set: { set(year: year, month: $0, day: day) })) {
                  ForEach(1...12, id: \.self) { value in
                    Text(Days.calendar.monthSymbols[value-1]).tag(value)
                  }
                }.accessibilityIdentifier("calendar.jump.month")
                Picker("Day", selection: Binding(get: { day }, set: { set(year: year, month: month, day: $0) })) {
                  ForEach(1...monthCount, id: \.self) { Text(String($0)).tag($0) }
                }.accessibilityIdentifier("calendar.jump.day")
                Picker("Year", selection: Binding(get: { year }, set: { set(year: $0, month: month, day: day) })) {
                  ForEach(1900...2100, id: \.self) { Text(String($0)).tag($0) }
                }.accessibilityIdentifier("calendar.jump.year")
              }.pickerStyle(.wheel).frame(height: 155).clipped().background(ui.card)
            }
            Text(Days.display(selected, "EEEEMMMMdyyyy")).font(.subheadline.weight(.semibold))
              .frame(maxWidth: .infinity).accessibilityIdentifier("calendar.jump.preview")
            ui.line
            Button("Go to Selected Date") { go(selected) }.font(.subheadline.weight(.semibold))
              .accessibilityIdentifier("calendar.jump.apply")
            Text("Current view: " + mode.rawValue + " • " + Days.display(current, "EEEEMMMMdyyyy"))
              .font(.caption).foregroundStyle(.secondary)
          }.padding(12)
        }
      }
      .frame(width: geo.size.width, height: geo.size.height)
    }
    .tint(ui.blue)
    .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
    .calendarOverlay(selectingYear, close: { selectingYear = false }) {
      CalendarWarmCard(title: "Custom Year") {
        Picker("Year", selection: $proposedYear) {
          ForEach(1900...2100, id: \.self) { Text(String($0)).tag($0) }
        }.pickerStyle(.wheel).frame(height: 140).clipped()
      } footer: {
        Button("Done") { set(year: proposedYear, month: month, day: day); selectingYear = false }
          .buttonStyle(CalendarWarmConfirmationStyle()).accessibilityIdentifier("calendar.jump.custom-year.done")
        CalendarWarmCancel { selectingYear = false }
      }
    }
  }
  private var nextMonday: Int {
    let offset = (2 - Days.calendar.component(.weekday, from: today) + 7) % 7
    return offset == 0 ? 7 : offset
  }
  private func shifted(_ offset: Int) -> Date? {
    Days.calendar.date(byAdding: .day, value: offset, to: today).flatMap { Days.date(Days.key($0)) }
  }
  private func set(year: Int, month: Int, day: Int) {
    let cal = Days.calendar
    guard let first = cal.date(from: DateComponents(year: year, month: month, day: 1)),
      let count = cal.range(of: .day, in: .month, for: first)?.count,
      let actual = cal.date(byAdding: .day, value: min(day, count)-1, to: first) else { return }
    selected = actual
  }
  private func shortcut(_ word: String, _ date: Date, id: String) -> some View {
    Button { selected = date } label: { chip(word + " (" + Days.display(date, id == "next-month" ? "MMMyyyy" : "MMMd") + ")") }
      .buttonStyle(.plain).accessibilityIdentifier("calendar.jump.shortcut." + id)
  }
  private func chip(_ text: String) -> some View {
    Text(text).font(.caption).padding(.horizontal, 8).padding(.vertical, 6)
      .background(ui.card).fixedSize()
  }
}

private enum CalendarEditorTool: String, Identifiable {
  case start, end, zone, repeating
  var id: String { rawValue }
}
private struct CalendarDateTimeDraft {
  var date: Date
  var allDay: Bool
  var start: Date
  var end: Date
  var editingEnd: Bool
}

private struct CalendarDateTimeTool: View {
  @State var draft: CalendarDateTimeDraft
  let mondayFirst: Bool
  let duration: Int
  let findFree: (Date, Int, Int) -> Int?
  let cancel: () -> Void
  let done: (CalendarDateTimeDraft) -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @State private var navigationMonth: Date?
  @State private var warning: String?
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var month: Date { navigationMonth ?? draft.date }
  init(draft: CalendarDateTimeDraft, mondayFirst: Bool, duration: Int,
       findFree: @escaping (Date, Int, Int) -> Int?, cancel: @escaping () -> Void,
       done: @escaping (CalendarDateTimeDraft) -> Void) {
    _draft = State(initialValue: draft); self.mondayFirst = mondayFirst; self.duration = duration
    self.findFree = findFree; self.cancel = cancel; self.done = done
  }

  var body: some View {
    VStack(spacing: 0) {
      CalendarToolHeader(title: "Select Date & Time", action: "Done", cancel: cancel, done: apply,
                         actionID: "calendar.date-time.done")
      ui.line
      ScrollView {
        VStack(spacing: 8) {
          VStack(alignment: .leading, spacing: 8) {
            Toggle("All-day", isOn: $draft.allDay).font(.subheadline.weight(.semibold))
            ui.line
            Picker("Which time", selection: $draft.editingEnd) {
              Text("Starts").tag(false)
              Text("Ends").tag(true)
            }.pickerStyle(.segmented).accessibilityIdentifier("calendar.date-time.part")
            ui.line
            if typeSize.isAccessibilitySize {
              DatePicker("Date", selection: $draft.date, in: Days.date("1900-01-01")!...Days.date("2100-12-31")!,
                         displayedComponents: .date).datePickerStyle(.wheel)
            } else {
              dayGrid
            }
            if !draft.allDay {
              ui.line
              if draft.editingEnd {
                DatePicker("End Time", selection: $draft.end, displayedComponents: .hourAndMinute).datePickerStyle(.wheel)
              } else {
                DatePicker("Start Time", selection: $draft.start, displayedComponents: .hourAndMinute).datePickerStyle(.wheel)
              }
              Text("Starts and ends use the same calendar date.").font(.caption).foregroundStyle(.secondary)
              Text("End time: " + Days.clock(minute(draft.end))).font(.caption).foregroundStyle(.secondary)
            }
          }.padding(10).background(ui.card)

          if !draft.allDay {
            ScrollView(.horizontal, showsIndicators: false) {
              HStack(spacing: 6) {
                ForEach([30, 60, 90, 120], id: \.self) { length in
                  Button("+" + CalendarText.duration(length)) { setEnd(length) }.buttonStyle(.bordered)
                }
                Button("Next Free Slot") {
                  let lower = minute(draft.start)
                  let length = max(15, minute(draft.end) - lower)
                  if let free = findFree(draft.date, lower, length) { setTime(free, length) }
                  else { warning = "No open slot remains on this date." }
                }.buttonStyle(.bordered)
                Button("Morning (9:00 AM)") { setTime(540, duration) }.buttonStyle(.bordered)
              }.font(.caption)
            }
          }
          if let warning { Text(warning).font(.caption).foregroundStyle(.red) }
        }.padding(14)
      }
    }.background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base).tint(ui.blue)
      .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
  }

  private var dayGrid: some View {
    VStack(spacing: 4) {
      HStack {
        Text(Days.display(month, "MMMMyyyy")).font(.subheadline.weight(.semibold))
        Spacer()
        Button { navigationMonth = Days.stepMonth(month, -1) } label: {
          Image(systemName: "chevron.left").frame(width: 32, height: 28)
        }.accessibilityLabel("Previous month")
        Button { navigationMonth = Days.stepMonth(month, 1) } label: {
          Image(systemName: "chevron.right").frame(width: 32, height: 28)
        }.accessibilityLabel("Next month")
      }.buttonStyle(.plain)
      LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 7), spacing: 3) {
        let weekdays = Days.weekdaySymbols(mondayFirst: mondayFirst)
        ForEach(weekdays.indices, id: \.self) { i in
          Text(weekdays[i]).font(.caption2).foregroundStyle(.secondary).accessibilityHidden(true)
        }
        ForEach(Days.homeMonthDates(month, mondayFirst: mondayFirst), id: \.self) { date in
          let key = Days.key(date)
          Button { draft.date = date; navigationMonth = date } label: {
            Text(String(Days.calendar.component(.day, from: date))).font(.subheadline)
              .foregroundStyle(date == draft.date ? Color.white : Days.monthKey(date) == Days.monthKey(month) ? Color.primary : Color.secondary)
              .frame(maxWidth: .infinity, minHeight: 27)
              .background(date == draft.date ? ui.blue : Color.clear, in: RoundedRectangle(cornerRadius: 6))
              .contentShape(Rectangle())
          }.buttonStyle(.plain)
            .disabled(Days.date(key) == nil)
            .accessibilityLabel(Days.display(date, "EEEEMMMMdyyyy"))
            .accessibilityIdentifier("calendar.date-time.day." + key)
        }
      }
    }
  }
  private func minute(_ value: Date) -> Int {
    let parts = Days.calendar.dateComponents([.hour, .minute], from: value)
    return (parts.hour ?? 0) * 60 + (parts.minute ?? 0)
  }
  private func stamp(_ minute: Int) -> Date { Date(timeIntervalSince1970: Double(minute * 60)) }
  private func setEnd(_ length: Int) { setTime(minute(draft.start), length) }
  private func setTime(_ from: Int, _ length: Int) {
    guard from + length < 1440 else { warning = "Choose an end time before midnight."; return }
    draft.start = stamp(from); draft.end = stamp(from + length); warning = nil
  }
  private func apply() {
    guard draft.allDay || minute(draft.end) > minute(draft.start)
    else { warning = "End time must be later than start time."; return }
    done(draft)
  }
}

private struct CalendarTimeZoneTool: View {
  @State var selected: String?
  let cancel: () -> Void
  let done: (String?) -> Void
  let defaultMode: Bool
  @State private var term = ""
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private let popular = ["Asia/Dhaka", "America/New_York", "UTC", "Europe/London", "Asia/Dubai",
                         "Asia/Singapore", "Asia/Tokyo", "America/Los_Angeles"]
  init(selected: String?, defaultMode: Bool = false, cancel: @escaping () -> Void, done: @escaping (String?) -> Void) {
    _selected = State(initialValue: selected); self.defaultMode = defaultMode; self.cancel = cancel; self.done = done
  }
  private var local: String { CalendarWallTime.validZone(TimeZone.current.identifier) == nil ? "UTC" : TimeZone.current.identifier }
  private var suggested: [String] {
    ([local] + Array(popular.prefix(3))).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
  }
  private var matches: [String] {
    let trimmed = term.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty { return popular.filter { !suggested.contains($0) } }
    return Array((TimeZone.knownTimeZoneIdentifiers + ["UTC"]).filter { value in
      value.localizedCaseInsensitiveContains(trimmed) || city(value).localizedCaseInsensitiveContains(trimmed)
        || (CalendarWallTime.validZone(value)?.localizedName(for: .standard, locale: .current)?.localizedCaseInsensitiveContains(trimmed) ?? false)
    }.prefix(60))
  }

  var body: some View {
    VStack(spacing: 0) {
      CalendarToolHeader(title: defaultMode ? "Default Time Zone" : "Select Time Zone", action: "Done", cancel: cancel, done: { done(selected) },
                         actionID: "calendar.timezone.done")
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 10) {
          Label {
            TextField("Search city or time zone…", text: $term).autocorrectionDisabled()
              .accessibilityIdentifier("calendar.timezone.search")
          } icon: { Image(systemName: "magnifyingglass").foregroundStyle(.secondary) }
            .padding(10).background(ui.card)
          Toggle(isOn: Binding(get: { selected != nil }, set: { selected = $0 ? (selected ?? local) : nil })) {
            VStack(alignment: .leading, spacing: 4) {
              Text(defaultMode ? "Lock blank timed drafts" : "Lock event to a time zone").font(.subheadline.weight(.semibold))
              Text(defaultMode ? "Uses this zone for blank timed event drafts; existing events and local timeline slots do not change." :
                "Keeps the event anchored to that zone.").font(.caption).foregroundStyle(.secondary)
            }
          }.padding(10).background(ui.card).accessibilityIdentifier("calendar.timezone.lock")
          if term.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            group("CURRENT & SUGGESTED", suggested)
          }
          group(term.isEmpty ? "POPULAR TIME ZONES" : "SEARCH RESULTS", matches)
        }.padding(14)
      }.scrollDismissesKeyboard(.interactively)
    }.background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base).tint(ui.blue)
  }

  private func group(_ label: String, _ list: [String]) -> some View {
    VStack(alignment: .leading, spacing: 6) {
      Text(label).font(.caption).foregroundStyle(.secondary)
      VStack(spacing: 0) {
        if list.isEmpty { Text("No matching time zones").foregroundStyle(.secondary).padding(10) }
        ForEach(list, id: \.self) { id in
          if let zone = CalendarWallTime.validZone(id) {
            Button { selected = id } label: {
              HStack {
                if selected == id { Image(systemName: "checkmark.circle.fill").foregroundStyle(ui.blue) }
                VStack(alignment: .leading, spacing: 3) {
                  Text(city(id)).font(.subheadline.weight(.semibold))
                  Text(id + " • " + (zone.abbreviation() ?? "")).font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 6)
                Text(localClock(zone)).font(.caption.monospacedDigit())
              }.frame(maxWidth: .infinity, alignment: .leading).padding(8).frame(minHeight: 44)
                .contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityAddTraits(selected == id ? .isSelected : [])
              .accessibilityIdentifier("calendar.timezone.option." + id)
            if id != list.last { ui.line }
          }
        }
      }.background(ui.card)
    }
  }
  private func city(_ id: String) -> String {
    if id == "UTC" { return "Coordinated Universal Time" }
    return id.split(separator: "/").last?.replacingOccurrences(of: "_", with: " ") ?? id
  }
  private func localClock(_ zone: TimeZone) -> String {
    let f = DateFormatter()
    f.timeZone = zone; f.timeStyle = .short
    return f.string(from: Date())
  }
}

private struct CalendarRepeatTool: View {
  let anchor: Date
  @State var chosen: EventRepeatRule?
  let cancel: () -> Void
  let done: (EventRepeatRule?) -> Void
  @State private var custom = false
  @State private var warning: String?
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var weekday: Int { Days.calendar.component(.weekday, from: anchor) }
  init(anchor: Date, chosen: EventRepeatRule?, cancel: @escaping () -> Void,
       done: @escaping (EventRepeatRule?) -> Void) {
    self.anchor = anchor; _chosen = State(initialValue: chosen); self.cancel = cancel; self.done = done
  }

  var body: some View {
    VStack(spacing: 0) {
      CalendarToolHeader(title: "Repeat Rules", action: "Done", cancel: cancel, done: apply,
                         actionID: "calendar.repeat.done")
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 9) {
          VStack(spacing: 0) {
            row("Does not repeat", detail: "", selected: chosen == nil) { chosen = nil; custom = false }
            ForEach(RepeatFrequency.allCases, id: \.self) { frequency in
              ui.line
              row(frequency.rawValue.capitalized, detail: detail(frequency),
                  selected: chosen?.frequency == frequency) {
                chosen = EventRepeatRule(frequency: frequency); custom = false
              }
              .accessibilityIdentifier("calendar.repeat." + frequency.rawValue)
            }
            ui.line
            row("Custom…", detail: "", selected: custom) {
              if chosen == nil { chosen = EventRepeatRule(frequency: .weekly) }
              custom.toggle()
            }
          }.background(ui.card)
          if let rule = chosen { options(rule) }
          if let warning { Text(warning).font(.footnote).foregroundStyle(.red) }
        }.padding(14)
      }
    }.background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base).tint(ui.blue)
      .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
  }

  private func row(_ title: String, detail: String, selected: Bool, action: @escaping () -> Void) -> some View {
    Button(action: action) {
      HStack(spacing: 8) {
        Image(systemName: "checkmark").foregroundStyle(selected ? ui.blue : Color.clear)
          .frame(width: 15).accessibilityHidden(true)
        Text(title).font(.subheadline.weight(.semibold))
        Spacer(minLength: 5)
        Text(detail).font(.caption).foregroundStyle(.secondary)
      }.padding(.horizontal, 10).frame(maxWidth: .infinity, minHeight: 33).contentShape(Rectangle())
    }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
  }

  private func options(_ rule: EventRepeatRule) -> some View {
    VStack(alignment: .leading, spacing: 7) {
      Text(custom ? "CUSTOM RULE DETAILS" : "RULE DETAILS").font(.caption).foregroundStyle(.secondary)
      if custom {
        Stepper("Repeat every \(rule.interval) " + unit(rule.frequency, rule.interval), value: binding(\.interval, 1), in: 1...52)
          .font(.subheadline)
        VStack(alignment: .leading, spacing: 4) {
          Text("Frequency").font(.caption)
          ForEach(RepeatFrequency.allCases, id: \.self) { frequency in
            Button { chosen?.frequency = frequency; chosen?.weekdays = [] } label: {
              Label(frequency.rawValue.capitalized, systemImage: rule.frequency == frequency ? "checkmark.circle.fill" : "circle")
            }.buttonStyle(CalendarWarmRowStyle()).accessibilityAddTraits(rule.frequency == frequency ? .isSelected : [])
          }
        }
        if rule.frequency == .weekly {
          HStack(spacing: 3) {
            ForEach(1...7, id: \.self) { day in
              let picked = day == weekday || rule.weekdays.contains(day)
              Button {
                var days = chosen?.weekdays ?? []
                days.insert(weekday)
                if day != weekday && !days.insert(day).inserted { days.remove(day) }
                chosen?.weekdays = days
              } label: {
                Text(Days.calendar.veryShortStandaloneWeekdaySymbols[day-1]).font(.caption)
                  .frame(maxWidth: .infinity, minHeight: 30)
                  .foregroundStyle(picked ? Color.white : Color.primary)
                  .background(picked ? ui.blue : Color.clear, in: Capsule())
              }.buttonStyle(.plain).disabled(day == weekday)
                .accessibilityLabel(Days.calendar.weekdaySymbols[day-1])
                .accessibilityAddTraits(picked ? .isSelected : [])
            }
          }
        }
      }
      Picker("Ends", selection: Binding(get: { rule.until != nil ? 1 : rule.count != nil ? 2 : 0 }, set: { value in
        chosen?.until = value == 1 ? Days.key(Days.stepMonth(anchor, 1)) : nil
        chosen?.count = value == 2 ? 10 : nil
      })) {
        Text("Never").tag(0); Text("On date").tag(1); Text("After").tag(2)
      }.pickerStyle(.segmented).accessibilityIdentifier("calendar.repeat.end-mode")
      if let until = rule.until, let initial = Days.date(until) {
        DatePicker("End date", selection: Binding(get: { Days.date(chosen?.until ?? "") ?? initial },
                                                  set: { chosen?.until = Days.key($0) }),
                   in: anchor...Days.date("2100-12-31")!, displayedComponents: .date).datePickerStyle(.wheel)
          .accessibilityIdentifier("calendar.repeat.until")
      }
      if let count = rule.count {
        Stepper("\(count) occurrences", value: Binding(get: { chosen?.count ?? 10 }, set: { chosen?.count = $0 }),
                in: 1...999).accessibilityIdentifier("calendar.repeat.count")
      }
      Text(schedule(rule)).font(.caption).foregroundStyle(.secondary).padding(6)
        .frame(maxWidth: .infinity, alignment: .leading).background(ui.blue.opacity(0.08), in: RoundedRectangle(cornerRadius: 7))
    }.padding(10).background(ui.card)
  }

  private func binding<T>(_ path: WritableKeyPath<EventRepeatRule,T>, _ defaultValue: T) -> Binding<T> {
    Binding(get: { chosen?[keyPath: path] ?? defaultValue }, set: { value in
      if var rule = chosen { rule[keyPath: path] = value; chosen = rule }
    })
  }
  private func apply() {
    do { if let chosen { _ = try chosen.checked(anchor: anchor) }; done(chosen) }
    catch { warning = error.localizedDescription }
  }
  private func detail(_ value: RepeatFrequency) -> String {
    switch value {
    case .daily: return "Every day"
    case .weekly: return "Every " + Days.display(anchor, "EEEE")
    case .monthly: return "Same weekday of the month"
    case .yearly: return "Every " + Days.display(anchor, "MMMMd")
    }
  }
  private func unit(_ value: RepeatFrequency, _ count: Int) -> String {
    let base = value == .daily ? "day" : value == .weekly ? "week" : value == .monthly ? "month" : "year"
    return base + (count == 1 ? "" : "s")
  }
  private func schedule(_ rule: EventRepeatRule) -> String {
    let start = Days.display(anchor, "MMMdyyyy")
    var text = "Repeats every \(rule.interval) " + unit(rule.frequency, rule.interval) + " starting " + start
    if let until = rule.until, let date = Days.date(until) { text += ", through " + Days.display(date, "MMMdyyyy") }
    if let count = rule.count { text += ", for \(count) occurrences" }
    return text + "."
  }
}

@MainActor
private struct CalendarAlertsScreen: View {
  @ObservedObject var book: Book
  @ObservedObject private var controller: CalendarNoticeController
  let onDone: () -> Void
  let onNew: (() -> Void)?
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @State private var failure = false
  @State private var showingDigest = false
  init(book: Book, onDone: @escaping () -> Void, onNew: (() -> Void)?) {
    self.book = book
    _controller = ObservedObject(wrappedValue: book.noticeController)
    self.onDone = onDone; self.onNew = onNew
  }
  private var prefs: CalendarLocalNoticePreferences { book.workspace.preferences.localNotices ?? CalendarLocalNoticePreferences() }
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  var body: some View {
    VStack(spacing: 0) {
      CalendarScreenHeader("Alerts & Notifications", onBack: onDone) {
        Button("Done", action: onDone).foregroundStyle(ui.blue)
          .accessibilityIdentifier("calendar.alerts.done")
      }
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 12) {
          notificationControls
          defaultAlertControls
          smartAlertControls
          calendarAlertControls
          if failure { Text("The preference could not be saved.").font(.footnote).foregroundStyle(.red) }
        }.padding(14)
      }.background(ui.surface)
      if let onNew { ui.footer("Quick add event…", quickAdd: true, action: onNew) }
    }.background(ui.paper.ignoresSafeArea()).tint(ui.blue)
      .calendarMenuHost()
      .calendarOverlay(showingDigest, height: 460, close: { showingDigest = false }) {
        CalendarLocalDigest(book: book, close: { showingDigest = false })
      }
  }

  private var notificationControls: some View {
    group("NOTIFICATION CHANNELS") {
      Toggle(isOn: Binding(get: { prefs.localEnabled }, set: { enabled in
        if change({ $0.localEnabled = enabled }) && enabled { controller.askAfterExplicitEnable() }
      })) {
        VStack(alignment: .leading, spacing: 3) {
          Text("Local iPhone reminders").font(.subheadline.weight(.semibold))
          Text("Optional. Permission is requested only after you explicitly enable or allow reminders.").font(.caption).foregroundStyle(.secondary)
        }
      }.padding(9).accessibilityIdentifier("calendar.alerts.enable-local")
      Text(controller.status).font(.footnote).foregroundStyle(.secondary).padding(9)
        .accessibilityIdentifier("calendar.alerts.native-status")
      Text("\(controller.pendingCount) queued by Calendar")
        .font(.caption).foregroundStyle(.secondary).padding(.horizontal, 9)
        .accessibilityIdentifier("calendar.alerts.pending-count")
      #if DEBUG && targetEnvironment(simulator)
      if controller.showsSnoozeFixtureControl {
        Button("Simulate delivered snooze", action: controller.simulateSnoozeForFixture)
          .accessibilityIdentifier("calendar.alerts.fixture-snooze")
        if controller.fixtureSnoozeAccepted {
          Text("Fixture snooze accepted and queued").accessibilityIdentifier("calendar.alerts.fixture-snooze-result")
        }
      }
      #endif
      if prefs.localEnabled && controller.authorization == .denied {
        Button("Open iOS notification settings") {
          if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
        }.font(.subheadline).frame(minHeight: 44).padding(.horizontal, 9)
          .accessibilityIdentifier("calendar.alerts.system-settings")
      } else if prefs.localEnabled && controller.authorization == .notDetermined {
        Button("Allow notifications") { controller.askAfterExplicitEnable() }
          .font(.subheadline).frame(minHeight: 44).padding(.horizontal, 9)
      }
      Text("Up to 48 upcoming local requests, with at most seven daily digests. Refilled when Calendar opens or changes. iOS may delay delivery. Snooze may require unlocking your iPhone.")
        .font(.caption).foregroundStyle(.secondary).padding(9)
      ui.line
      info("Critical alerts", "Unavailable")
      info("Push and email", "Unavailable")
    }
  }

  private var defaultAlertControls: some View {
    group("DEFAULT EVENT ALERTS") {
      leadMenu("First Alert", value: prefs.firstLead, id: "first") { value in _ = change { $0.firstLead = value } }
      ui.line
      leadMenu("Second Alert", value: prefs.secondLead, id: "second") { value in _ = change { $0.secondLead = value } }
      ui.line
      minuteMenu("All-Day Events", value: prefs.allDayMinute, id: "all-day") { value in _ = change { $0.allDayMinute = value } }
      ui.line
      leadMenu("Manual travel reminder", value: prefs.travelLead, id: "travel", choices: [15,30,45,60,90]) { value in
        _ = change { $0.travelLead = value }
      }
      Text("An optional manually chosen lead before each timed event. No route estimate or location permission.")
        .font(.caption).foregroundStyle(.secondary).padding(9)
    }
  }

  private var smartAlertControls: some View {
    group("SMART ALERTS & SNOOZE") {
      Toggle(isOn: Binding(get: { book.workspace.preferences.conflictWarnings ?? false }, set: { value in
        var next = book.workspace; next.preferences.conflictWarnings = value
        failure = !book.commitWorkspace(next)
      })) {
        VStack(alignment: .leading, spacing: 3) {
          Text("Conflict Warning").font(.subheadline.weight(.semibold))
          Text("Warn before saving an overlapping timed event.").font(.caption).foregroundStyle(.secondary)
        }
      }.padding(9).accessibilityIdentifier("calendar.alerts.conflict")
      ui.line
      Button { showingDigest = true } label: {
        HStack {
          VStack(alignment: .leading, spacing: 3) {
            Text("View today's digest").font(.subheadline.weight(.semibold))
            Text("On-demand schedule summary from visible local calendars.").font(.caption).foregroundStyle(.secondary)
          }
          Spacer(); Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
        }.padding(9).frame(minHeight: 44).contentShape(Rectangle())
      }.buttonStyle(.plain).accessibilityIdentifier("calendar.alerts.digest")
      ui.line
      CalendarWarmMenu("Snooze duration") {
        ForEach([5,10,15,30,60], id: \.self) { minutes in
          Button("\(minutes) min") { _ = change { $0.snoozeMinutes = minutes } }
        }
      } label: { settingRow("Snooze duration", "\(prefs.snoozeMinutes) min") }
        .accessibilityIdentifier("calendar.alerts.snooze")
      ui.line
      Toggle("Quiet hours", isOn: Binding(get: { prefs.quietStart != nil }, set: { enabled in
        _ = change { $0.quietStart = enabled ? 1320 : nil; $0.quietEnd = enabled ? 420 : nil }
      })).padding(9).accessibilityIdentifier("calendar.alerts.quiet")
      if let start = prefs.quietStart, let end = prefs.quietEnd {
        minuteMenu("Quiet starts", value: start, id: "quiet-start") { value in _ = change { $0.quietStart = value } }
        minuteMenu("Quiet ends", value: end, id: "quiet-end") { value in _ = change { $0.quietEnd = value } }
      }
      Text("Notifications and snoozes falling in quiet hours are skipped.").font(.caption)
        .foregroundStyle(.secondary).padding(9)
      ui.line
      CalendarWarmMenu("Daily digest") {
        Button("Off") { _ = change { $0.digestMinute = nil } }
        ForEach([420,480,540,720,1080,1200], id: \.self) { minute in
          Button(book.clock(minute)) { _ = change { $0.digestMinute = minute } }
        }
      } label: { settingRow("Daily digest", prefs.digestMinute.map(book.clock) ?? "Off") }
        .accessibilityIdentifier("calendar.alerts.daily-digest")
      Text("Scheduled summaries contain a count only. No event titles are displayed on the lock screen.")
        .font(.caption).foregroundStyle(.secondary).padding(9)
    }
  }

  private var calendarAlertControls: some View {
    group("CALENDAR-SPECIFIC NOTIFICATIONS") {
      ForEach(book.calendarChoices) { calendar in
        Toggle(isOn: Binding(get: { !prefs.mutedCalendarKeys.contains(calendar.id) }, set: { shown in
          _ = change { value in
            if shown { value.mutedCalendarKeys.remove(calendar.id) } else { value.mutedCalendarKeys.insert(calendar.id) }
          }
        })) {
          HStack {
            Circle().fill(calendar.accent.accent).frame(width: 7, height: 7)
            Text(calendar.name).font(.subheadline)
          }
        }.padding(9).accessibilityIdentifier("calendar.alerts.category." + calendar.id)
      }
    }
  }

  @discardableResult private func change(_ update: (inout CalendarLocalNoticePreferences) -> Void) -> Bool {
    var value = prefs; update(&value)
    guard (try? value.checked()) != nil else { failure = true; return false }
    var next = book.workspace; next.preferences.localNotices = value
    let saved = book.commitWorkspace(next); failure = !saved
    return saved
  }
  private func leadMenu(_ title: String, value: Int?, id: String, choices: [Int] = [0,5,10,15,30,60,1440],
                        apply: @escaping (Int?) -> Void) -> some View {
    CalendarWarmMenu(title) {
      Button("Off") { apply(nil) }
      ForEach(choices, id: \.self) { minutes in
        Button(leadText(minutes)) { apply(minutes) }
      }
    } label: { settingRow(title, value.map(leadText) ?? "Off") }
      .accessibilityIdentifier("calendar.alerts." + id)
  }
  private func leadText(_ minutes: Int) -> String {
    minutes == 0 ? "At event time" : CalendarText.duration(minutes) + " before"
  }
  private func minuteMenu(_ title: String, value: Int, id: String, apply: @escaping (Int) -> Void) -> some View {
    CalendarWarmMenu(title) {
      ForEach(Array(stride(from: 0, to: 1440, by: 60)), id: \.self) { minute in
        Button(book.clock(minute)) { apply(minute) }
      }
    } label: { settingRow(title, book.clock(value)) }
      .accessibilityIdentifier("calendar.alerts." + id)
  }
  private func settingRow(_ title: String, _ value: String) -> some View {
    HStack {
      Text(title).font(.subheadline)
      Spacer(minLength: 5)
      Text(value).font(.caption).foregroundStyle(.secondary)
      Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
    }.padding(9).frame(minHeight: 44).contentShape(Rectangle())
  }

  private func group<V: View>(_ title: String, @ViewBuilder body: () -> V) -> some View {
    VStack(alignment: .leading, spacing: 5) {
      Text(title).font(.caption).foregroundStyle(.secondary)
      VStack(spacing: 0, content: body).background(ui.card)
    }
  }
  private func info(_ title: String, _ value: String) -> some View {
    HStack {
      Text(title).font(.subheadline)
      Spacer(minLength: 8)
      Text(value).font(.caption).foregroundStyle(.secondary)
    }.padding(9)
  }
}


@MainActor
private struct CalendarLocalDigest: View {
  @ObservedObject var book: Book
  let close: () -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  private var palette: CalendarThemePalette { .init(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var entries: [PlanEvent] {
    CalendarOccurrence.visible(book.events.filter { book.visibleKeys.contains(book.calendarKey($0)) },
      start: book.homeToday, end: book.homeToday, viewingZone: book.viewingZone)
  }

  var body: some View {
    VStack(alignment: .leading, spacing: 10) {
      HStack {
        Text("Today's digest").font(.headline.weight(.bold)).accessibilityAddTraits(.isHeader)
          .accessibilityIdentifier("calendar.digest.title")
        Spacer()
      }
      Text(Days.display(book.homeToday, "EEEEMMMMdyyyy"))
        .font(.subheadline).foregroundStyle(palette.muted)
      let snapshot = entries
      let total = Set(snapshot.map(\.occurrenceIdentity)).count
      let allDay = Set(snapshot.filter { $0.start == nil }.map(\.occurrenceIdentity)).count
      Text("\(total) events • \(allDay) all-day • " + CalendarText.duration(snapshot.reduce(0) { $0 + $1.durationMinutes }) + " scheduled")
        .font(.caption.weight(.medium)).foregroundStyle(palette.ink)
        .accessibilityIdentifier("calendar.digest.summary")
      Text("Visible local calendars only. Nothing is sent or scheduled.").font(.caption).foregroundStyle(palette.muted)
      palette.line.frame(height: 0.65).accessibilityHidden(true)
      ScrollView {
        if !book.ready {
          Text("Your saved calendar could not be opened.").font(.footnote).foregroundStyle(palette.muted)
        } else if snapshot.isEmpty {
          Text("No events on your visible calendars today.").font(.subheadline).foregroundStyle(palette.muted)
        } else {
          VStack(spacing: 7) {
            ForEach(snapshot, id: \.renderID) { event in
              HStack(alignment: .top, spacing: 7) {
                Circle().fill(event.displayCategory.accent).frame(width: 7, height: 7).padding(.top, 4)
                  .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                  Text(event.title).font(.subheadline.weight(.medium))
                  Text(book.timeRange(event) + (event.projectionLabel.map { " • " + $0 } ?? ""))
                    .font(.caption).foregroundStyle(palette.muted)
                }.frame(maxWidth: .infinity, alignment: .leading)
              }.padding(9).background(palette.tile, in: RoundedRectangle(cornerRadius: 9))
                .accessibilityIdentifier("calendar.digest.event")
            }
          }
        }
      }
      palette.line.frame(height: 0.65).accessibilityHidden(true)
      CalendarWarmCancel(title: "Close", action: close).accessibilityIdentifier("calendar.digest.close")
    }.padding(16).background(palette.base)
  }
}

private enum DatesForYear {
  static func first(_ year: Int) -> Date? { Days.date(String(format: "%04d-01-01", year)) }
}


enum CalendarUtility: String, Identifiable {
  case location, shortcuts, data, offline
  var id: String { rawValue }
  var title: String {
    switch self {
    case .location: return "Location & Video Calls"
    case .shortcuts: return "Keyboard & Power Shortcuts"
    case .data: return "Export & Data Management"
    case .offline: return "Local-First & Offline Status"
    }
  }
}

private enum CalendarCommand {
  case today, next, previous, search, jump, mode(Mode), new, travelBuffer, calendars, quickText
}

private enum DataCommand: String, Identifiable {
  case backup, restore, restoreAutomatic, erase
  var id: String { rawValue }
  var title: String {
    switch self {
    case .backup: return "Create a private event backup?"
    case .restore, .restoreAutomatic: return "Replace your saved events with this backup?"
    case .erase: return "Erase all saved events?"
    }
  }
}

private struct CalendarExchangeDocument: FileDocument {
  static var readableContentTypes: [UTType] { [.json, EventCalendarDocument.contentType] }
  let bytes: Data
  init(_ bytes: Data) { self.bytes = bytes }
  init(configuration: ReadConfiguration) throws {
    guard let bytes = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
    self.bytes = bytes
  }
  func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
    FileWrapper(regularFileWithContents: bytes)
  }
}

@MainActor
private struct CalendarUtilityScreen: View {
  @ObservedObject var book: Book
  let kind: CalendarUtility
  let onDone: () -> Void
  let onNew: () -> Void
  let onCommand: (CalendarCommand) -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @State private var format = "ics"
  @State private var included: Set<String>?
  @State private var dateLimited = false
  @State private var from: Date
  @State private var through: Date
  @State private var notes = false
  @State private var details = false
  @State private var dataCommand: DataCommand?
  @State private var selectedAutomaticBackup: String?
  @State private var choosingAutomaticBackup = false
  @State private var confirmErase = false
  @State private var eraseText = ""
  @State private var reviewImport: [PlanEvent]?
  @State private var picker = false
  @State private var importICS = false
  @State private var exporting = false
  @State private var output: CalendarExchangeDocument?
  @State private var status: String?
  @State private var verified: String?

  init(book: Book, kind: CalendarUtility, onDone: @escaping () -> Void,
       onNew: @escaping () -> Void, onCommand: @escaping (CalendarCommand) -> Void) {
    self.book = book; self.kind = kind; self.onDone = onDone; self.onNew = onNew; self.onCommand = onCommand
    _from = State(initialValue: book.homeToday); _through = State(initialValue: book.homeToday)
  }

  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var compact: Bool { typeSize < .xxLarge }
  private var choices: Set<String> { included ?? Set(book.calendarChoices.map(\.id)) }
  private var exported: [PlanEvent] {
    book.events.filter { choices.contains(book.calendarKey($0))
      && (!dateLimited || (Days.key(from)...Days.key(max(from, through))).contains($0.day)) }
  }

  var body: some View {
    VStack(spacing: 0) {
      CalendarScreenHeader(kind.title, onBack: onDone) {
        Button("Done", action: onDone).buttonStyle(.plain).foregroundStyle(ui.blue)
          .accessibilityIdentifier("calendar.utility.done")
      }
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 13) {
          switch kind {
          case .location: location
          case .shortcuts: shortcuts
          case .data: data
          case .offline: offline
          }
        }.padding(.horizontal, 14).padding(.top, 13).padding(.bottom, 51)
      }.background(ui.surface)
        .overlay(alignment: .bottomTrailing) {
          if !typeSize.isAccessibilitySize && (kind == .location || kind == .shortcuts) {
            ui.floatingAdd(action: onNew)
          }
        }
      if let status {
        Text(status).font(.footnote).padding(8).frame(maxWidth: .infinity, alignment: .leading)
          .background(ui.paper).accessibilityIdentifier("calendar.utility.status")
      }
      switch kind {
      case .data:
        ui.footer("Save Selected Export", action: export)
      case .offline:
        ui.footer("Verify Local Data", action: verify)
      default:
        ui.footer("Quick add event…", quickAdd: true, action: onNew)
      }
    }.background(ui.paper.ignoresSafeArea()).tint(ui.blue)
      .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
      .fileExporter(isPresented: $exporting, document: output,
                    contentType: format == "json" ? .json : EventCalendarDocument.contentType,
                    defaultFilename: "grapsee-calendar." + format) { result in
        output = nil
        switch result {
        case .success: status = "Export saved."
        case .failure: status = "The export could not be saved."
        }
      }
      .fileImporter(isPresented: $picker, allowedContentTypes: importICS ? [EventCalendarDocument.contentType] : [.json]) { result in readImport(result) }
      .calendarMenuHost()
      .calendarOverlay(choosingAutomaticBackup, close: { choosingAutomaticBackup = false }) {
        CalendarWarmCard(title: "Choose an automatic backup", subtitle: "Private event-only snapshots, dated in UTC.", local: true) {
          ForEach(book.automaticBackupPoints) { point in
            Button {
              selectedAutomaticBackup = point.day
              choosingAutomaticBackup = false
              dataCommand = .restoreAutomatic
            } label: { row(point.day + " (UTC)", ByteCountFormatter.string(fromByteCount: point.byteCount, countStyle: .file), arrow: true) }
              .buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.snapshot." + point.day)
          }
        } footer: { CalendarWarmCancel { choosingAutomaticBackup = false } }
      }
      .calendarOverlay(dataCommand != nil, close: { dataCommand = nil }) {
        if let command = dataCommand {
          let detail: String = command == .backup
            ? "The protected on-device snapshot includes notes, locations and links. It replaces the previous manual backup."
            : command == .restore || command == .restoreAutomatic
              ? "Only saved events are replaced. Workspace settings and other snapshots are kept. If daily backup is enabled, today's existing point is preserved, or one is made before replacement."
              : "Deletes saved events. Your backups and workspace settings are kept."
          CalendarWarmCard(title: command.title, subtitle: detail, local: true) { EmptyView() } footer: {
            Button(command == .backup ? "Create Event Backup" : command == .erase ? "Continue to Erase" : "Replace Saved Events",
                   role: command == .backup ? nil : .destructive) {
              dataCommand = nil
              if command == .erase { eraseText = ""; confirmErase = true } else { perform(command) }
            }.buttonStyle(CalendarWarmConfirmationStyle())
            CalendarWarmCancel { dataCommand = nil }
          }
        }
      }
      .calendarOverlay(confirmErase, close: { confirmErase = false; eraseText = "" }) {
        CalendarWarmCard(title: "Type ERASE to remove saved events",
          subtitle: "Only saved events are removed. Backups and workspace are kept. If daily backup is enabled, today's existing point is preserved, or one is made before erasure.", local: true) {
          TextField("ERASE", text: $eraseText).textInputAutocapitalization(.characters)
            .autocorrectionDisabled().textFieldStyle(.plain).modifier(CalendarWarmField())
        } footer: {
          Button("Erase Saved Events", role: .destructive) {
            guard eraseText == "ERASE" else { return }
            confirmErase = false; eraseText = ""; perform(.erase)
          }.buttonStyle(CalendarWarmConfirmationStyle()).disabled(eraseText != "ERASE")
          CalendarWarmCancel { confirmErase = false; eraseText = "" }
        }
      }
      .calendarOverlay(reviewImport != nil, close: { reviewImport = nil }) {
        if let imported = reviewImport {
          CalendarWarmCard(title: "Merge selected calendar events?",
            subtitle: "The selected file can include notes, locations and links. Imported entries stay on this device.", local: true) {
            EmptyView()
          } footer: {
            Button("Import \(imported.count) Events") {
              let new = CalendarEventRecovery.newEntries(imported, existing: book.events,
                allowedCalendars: Set(book.workspace.calendars.map(\.id)))
              if new.isEmpty { status = "No new events in this file." }
              else if book.commit(book.events + new) { status = "Imported \(new.count) events. Existing IDs were skipped." }
              else { status = "Nothing imported. Your saved events were not replaced." }
              reviewImport = nil
            }.buttonStyle(CalendarWarmConfirmationStyle())
            CalendarWarmCancel { reviewImport = nil }
          }
        }
      }
  }

  private var location: some View {
    VStack(alignment: .leading, spacing: 13) {
      group("DEFAULT VIDEO CONFERENCING") {
        menu("Preferred saved-link provider", value: book.workspace.preferences.preferredVideo ?? "Any web link",
             choices: ["Any web link","Google Meet","Zoom","Microsoft Teams"]) { value in
          change { $0.preferredVideo = value }
        }
        ui.line
        row("Automatic meeting links", "Unavailable", hint: "Paste a meeting URL in the event editor.")
        ui.line
        row("Provider accounts", "None connected")
      }
      group("LOCATION SERVICES & MAPS") {
        menu("Default map provider", value: book.workspace.preferences.preferredMaps ?? "Apple Maps",
             choices: ["Apple Maps","Google Maps"]) { value in change { $0.preferredMaps = value } }
        ui.line
        toggle("Location suggestions", hint: "Suggest places from saved local events.",
               value: book.workspace.preferences.suggestSavedLocations ?? true,
               id: "calendar.utility.location.suggestions") { value in change { $0.suggestSavedLocations = value } }
        ui.line
        row("Automatic travel estimates", "Unavailable")
        ui.line
        Button { onCommand(.travelBuffer) } label: {
          row("Plan a manual travel buffer", "15 min draft",
              hint: "Choose the departure time, adjust duration, and save a local event. No route estimate or alert.",
              arrow: true)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.utility.location.travel-buffer")
      }
      group("SMART INTEGRATIONS") {
        toggle("Calendar location link", hint: "Show an explicit Open in Maps action.",
               value: book.workspace.preferences.enableLocationLinks ?? true,
               id: "calendar.utility.location.link") { value in change { $0.enableLocationLinks = value } }
        ui.line
        row("Automatic destination time zone", "Unavailable")
        ui.line
        row("Saved local places", "\(book.savedPlaces.count)", hint: "No map tiles or location history are downloaded.")
      }
      group("CONNECTED ACCOUNTS") {
        row("Cloud, video and maps accounts", "Not connected")
      }
    }
  }

  private var shortcuts: some View {
    VStack(alignment: .leading, spacing: 13) {
      group("NAVIGATION") {
        command("Go to Today", "⌘T", .today)
        command("Next Day / Period", "Tap", .next)
        command("Previous Day / Period", "Tap", .previous)
        command("Search Events", "⌘F", .search)
        command("Jump to Date", "Tap", .jump)
      }
      group("SWITCH VIEWS") {
        ForEach(Array(Mode.allCases.enumerated()), id: \.offset) { i, mode in
          command(mode.menuTitle, "⌘\(i+1)", .mode(mode))
        }
      }
      group("EVENT ACTIONS") {
        command("Create New Event", "⌘N", .new)
        row("Edit selected event", "⌘E", hint: "From Event Detail.")
        row("Delete selected event", "⌘⌫", hint: "From Event Detail; confirmation required.")
        row("Duplicate event", "⌘D", hint: "From Event Detail.")
      }
      group("POWER SHORTCUTS") {
        command("Calendars and Focus Sets", "Tap", .calendars)
        command("Natural Language Quick Add", "Tap", .quickText)
        row("Keyboard scope", "Calendar only", hint: "Command keys require an attached keyboard.")
      }
    }
  }

  private var data: some View {
    VStack(alignment: .leading, spacing: 13) {
      group("EXPORT CALENDAR DATA (.ICS / JSON)") {
        menu("Export Format", value: format == "ics" ? "iCalendar (.ics)" : "Grapsee JSON",
             choices: ["iCalendar (.ics)","Grapsee JSON"]) { format = $0 == "Grapsee JSON" ? "json" : "ics" }
        ui.line
        CalendarWarmMenu("Calendars to Include") {
          ForEach(book.calendarChoices) { calendar in
            Button {
              var ids = choices
              if !ids.insert(calendar.id).inserted { ids.remove(calendar.id) }
              included = ids
            } label: {
              Label(calendar.name, systemImage: choices.contains(calendar.id) ? "checkmark" : "circle")
            }
          }
          Button("All calendars") { included = nil }
        } label: {
          row("Calendars to Include", "\(choices.count) selected", arrow: true)
        }.buttonStyle(.plain)
        ui.line
        toggle("Filter date range", hint: "Filters by the saved source date; included series retain their repeat rules.",
               value: dateLimited, id: "calendar.utility.data.range") { dateLimited = $0 }
        if dateLimited {
          CalendarInlinePicker(title: "From", value: Binding(get: { from }, set: { value in
            from = value; if through < value { through = value }
          }))
          CalendarInlinePicker(title: "Through", value: $through, range: from...Date.distantFuture)
        }
        ui.line
        toggle("Include saved notes", hint: "Off unless you explicitly opt in for this export.",
               value: notes, id: "calendar.utility.data.notes") { notes = $0 }
        toggle("Include saved locations and links", hint: "", value: details,
               id: "calendar.utility.data.details") { details = $0 }
        Button(action: export) {
          row("Save ." + format + " export", "\(exported.count) events", arrow: true)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.export")
      }
      group("LOCAL BACKUP & RESTORE") {
        toggle("Automatic backups",
               hint: "Off unless enabled. First saved snapshot per UTC day when Calendar opens, becomes active, or saves. Keeps the newest 12 on this device, including saved notes and details. No background schedule. Turning off keeps existing snapshots.",
               value: book.workspace.preferences.automaticEventBackups == true, id: "calendar.utility.data.auto-backup") {
          enabled in change { $0.automaticEventBackups = enabled }
        }
        ui.line
        row("Automatic snapshots", "\(book.automaticBackupPoints.count)", hint: book.automaticBackupFailure ??
            book.automaticBackupPoints.first.map { "Latest: " + $0.day + " (UTC)" } ?? "No automatic snapshots")
          .accessibilityIdentifier("calendar.utility.data.auto-status")
        ui.line
        Button { choosingAutomaticBackup = true } label: {
          row("Restore Automatic Backup", "\(book.automaticBackupPoints.count) available", arrow: !book.automaticBackupPoints.isEmpty)
        }.buttonStyle(.plain).disabled(book.automaticBackupPoints.isEmpty)
          .accessibilityIdentifier("calendar.utility.data.restore-automatic")
        ui.line
        Button { dataCommand = .backup } label: { row("Create Manual Event Backup", "On device", arrow: true) }
          .buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.backup")
        ui.line
        Button { dataCommand = .restore } label: {
          row("Restore Event Backup", book.backupDate.map { $0.formatted(date: .abbreviated, time: .shortened) } ?? "None",
              arrow: book.backupDate != nil)
        }.buttonStyle(.plain).disabled(book.backupDate == nil).accessibilityIdentifier("calendar.utility.data.restore")
      }
      group("DATA SYNC & STORAGE") {
        row("Local Calendar Storage", ByteCountFormatter.string(fromByteCount: book.storageBytes, countStyle: .file))
        ui.line
        row("Attachment cache", "Not stored")
        ui.line
        Button(role: .destructive) { eraseText = ""; confirmErase = true } label: {
          row("Clear Saved Events", "Confirmation required", arrow: true).foregroundStyle(.red)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.erase")
      }
      group("IMPORT DATA") {
        Button { importICS = false; picker = true } label: { row("Import Grapsee JSON", "Merge only", hint: "Up to 2 MB.", arrow: true) }
          .buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.import")
        ui.line
        Button { importICS = true; picker = true } label: {
          row("Import .ics File", "Merge only", hint: "Single-day events and supported repeats, up to 2 MB.", arrow: true)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.utility.data.import-ics")
        ui.line
        row("System Calendar", "Not connected", hint: "Calendar imports selected files only. No system calendar access.")
      }
    }
  }

  private var offline: some View {
    VStack(alignment: .leading, spacing: 13) {
      HStack(alignment: .top, spacing: 9) {
        Image(systemName: "externaldrive.fill.badge.checkmark").foregroundStyle(.green)
        VStack(alignment: .leading, spacing: 4) {
          Text("Local-First Mode").font(.subheadline.weight(.semibold))
          Text("Events, search, and editing work without a connection. Nothing is queued for cloud sync.")
            .font(.caption).foregroundStyle(.secondary)
        }
      }.padding(11).frame(maxWidth: .infinity, alignment: .leading).background(ui.card)
      group("LOCAL DATABASE STATUS") {
        row("Storage engine", "App-private JSON")
        ui.line
        row("On-device storage", ByteCountFormatter.string(fromByteCount: book.storageBytes, countStyle: .file),
            hint: "\(book.events.count) saved events • \(book.workspace.templates.count) templates")
        ui.line
        row("Offline capability", "Available", hint: "Create, edit, search and view events offline.")
        ui.line
        row("Last sync / Pending changes", "No sync service")
      }
      group("SYNC & CLOUD REPLICATION") {
        row("Cloud or peer-to-peer sync", "Not integrated")
      }
      group("OFFLINE CACHE & ASSETS") {
        row("Saved location labels", "\(book.savedPlaces.count)")
        ui.line
        row("Saved event links", "\(book.events.filter { $0.url?.isEmpty == false }.count)", hint: "Opening an external service may require internet.")
        ui.line
        row("Map tiles and attachments", "Not cached")
      }
      group("DIAGNOSTICS & TOOLS") {
        Button(action: verify) {
          row("Verify local data", verified ?? "Check saved files", arrow: true)
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.utility.offline.verify")
        ui.line
        row("Sync check", "Unavailable")
      }
    }
  }

  private func group<Content: View>(_ title: String, @ViewBuilder body: () -> Content) -> some View {
    VStack(alignment: .leading, spacing: 5) {
      Text(title).font(.caption).foregroundStyle(.secondary).accessibilityAddTraits(.isHeader)
      VStack(spacing: 0, content: body).background(ui.card)
    }
  }

  private func row(_ title: String, _ value: String, hint: String = "", arrow: Bool = false) -> some View {
    HStack(alignment: .top, spacing: 7) {
      VStack(alignment: .leading, spacing: 3) {
        Text(title).font(.subheadline)
        if !hint.isEmpty { Text(hint).font(.caption).foregroundStyle(.secondary) }
      }
      Spacer(minLength: 5)
      Text(value).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.trailing)
      if arrow { Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary).accessibilityHidden(true) }
    }.padding(.horizontal, 10).padding(.vertical, compact ? 6 : 8)
      .frame(minHeight: compact ? 30 : 44, alignment: .leading).contentShape(Rectangle())
  }

  private func command(_ title: String, _ shortcut: String, _ action: CalendarCommand) -> some View {
    VStack(spacing: 0) {
      Button { onCommand(action) } label: { row(title, shortcut, arrow: true) }.buttonStyle(.plain)
      ui.line
    }
  }

  private func toggle(_ title: String, hint: String, value: Bool, id: String,
                      update: @escaping (Bool) -> Void) -> some View {
    Toggle(isOn: Binding(get: { value }, set: update)) {
      VStack(alignment: .leading, spacing: 3) {
        Text(title).font(.subheadline)
        if !hint.isEmpty { Text(hint).font(.caption).foregroundStyle(.secondary) }
      }
    }.padding(9).accessibilityIdentifier(id)
  }

  private func menu(_ title: String, value: String, choices: [String], apply: @escaping (String) -> Void) -> some View {
    CalendarWarmMenu(title) {
      ForEach(choices, id: \.self) { item in Button(item) { apply(item) } }
    } label: { row(title, value, arrow: true) }.buttonStyle(.plain)
  }

  private func change(_ update: (inout CalendarPreferences) -> Void) {
    var copy = book.workspace
    update(&copy.preferences)
    if !book.commitWorkspace(copy) { status = "The preference could not be saved." }
  }

  private func verify() {
    do { try book.verifyLocal(); verified = "Passed"; status = "Saved event and workspace files are readable and valid." }
    catch { verified = "Failed"; status = "A local file could not be verified. No data was changed." }
  }

  private func perform(_ action: DataCommand) {
    do {
      switch action {
      case .backup:
        try book.makeEventBackup()
        status = "On-device event backup saved."
      case .restore:
        try book.restoreEventBackup()
        status = "Saved events restored from the event backup."
      case .restoreAutomatic:
        guard let day = selectedAutomaticBackup else { throw Problem("Choose an automatic backup.") }
        try book.restoreAutomaticBackup(day)
        status = "Saved events restored from automatic backup " + day + " (UTC)."
      case .erase:
        try book.clearSavedEvents()
        status = "Saved events erased. Workspace settings and backups were kept."
      }
    } catch { status = error.localizedDescription }
    dataCommand = nil
    selectedAutomaticBackup = nil
  }

  private func export() {
    let picked = exported
    guard !picked.isEmpty else { status = "Select calendars and a date range with saved events."; return }
    do {
      let bytes: Data
      if format == "json" {
        bytes = try EventFile.encode(picked.map { source in
          var copy = source
          if !notes { copy.notes = "" }
          if !details { copy.location = nil; copy.url = nil }
          return copy
        })
      } else {
        bytes = try CalendarExport.bytes(picked, includeNotes: notes, includeDetails: details)
      }
      notes = false; details = false
      output = CalendarExchangeDocument(bytes); exporting = true
    } catch { status = "The selected records could not be exported." }
  }

  private func readImport(_ result: Result<URL, Error>) {
    do {
      let source = try result.get()
      let access = source.startAccessingSecurityScopedResource()
      defer { if access { source.stopAccessingSecurityScopedResource() } }
      let data = try FileHandle(forReadingFrom: source)
      defer { try? data.close() }
      let limit = 2 * 1024 * 1024
      var content = Data()
      while let chunk = try data.read(upToCount: min(64 * 1024, limit + 1 - content.count)), !chunk.isEmpty {
        content.append(chunk)
        guard content.count <= limit else { throw Problem("Choose a Grapsee JSON file up to 2 MB, or export a smaller date range.") }
      }
      let parsed = try (importICS ? CalendarICSImport.decode(content) : EventFile.decode(content))
      guard parsed.count <= 5_000 else { throw Problem("Import at most 5,000 records at once.") }
      let new = CalendarEventRecovery.newEntries(parsed, existing: book.events,
        allowedCalendars: Set(book.workspace.calendars.map(\.id)))
      if new.isEmpty { status = "No new events in this file." } else { reviewImport = new }
    } catch let problem as Problem {
      status = problem.message + " No data was changed."
    } catch { status = "Could not read the selected calendar file. No data was changed." }
  }
}


@MainActor
private struct CalendarConflictScreen: View {
  let draft: PlanEvent
  @ObservedObject var book: Book
  let dismiss: () -> Void
  let anotherTime: () -> Void
  let confirm: (PlanEvent) -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private var conflictOccurrence: PlanEvent {
    var occurrence = draft
    occurrence.day = CalendarAvailability.firstConflictDay(draft, among: book.events,
      today: book.homeToday, viewingZone: book.viewingZone) ?? draft.day
    return occurrence
  }
  private var conflicts: [CalendarConflict] { CalendarAvailability.conflicts(conflictOccurrence, among: book.events, viewingZone: book.viewingZone) }
  private var next: Int? {
    // A free slot on one day does not fix a whole recurring series.
    guard draft.repeatRule == nil else { return nil }
    return CalendarAvailability.nextStart(for: draft, among: book.events, atOrAfter: draft.start ?? 0, viewingZone: book.viewingZone)
  }
  private var alternate: Int? {
    guard let next else { return nil }
    return CalendarAvailability.nextStart(for: draft, among: book.events, atOrAfter: max(840, next + 30), viewingZone: book.viewingZone)
  }
  private var day: Date { Days.date(conflictOccurrence.day) ?? book.homeToday }
  private var warningInk: Color { scheme == .dark ? Color(red: 1, green: 0.77, blue: 0.34) : Color(red: 0.53, green: 0.34, blue: 0.11) }
  var body: some View {
    VStack(spacing: 0) {
      CalendarScreenHeader("Schedule Conflict", onBack: dismiss) {
        Button("Close", action: dismiss).buttonStyle(.plain).foregroundStyle(ui.blue)
          .accessibilityIdentifier("calendar.conflict.close")
      }
      ui.line
      ScrollView {
        VStack(alignment: .leading, spacing: 12) {
          banner
          comparison
          if draft.repeatRule != nil {
            Text("Recurring series: the anchor and next 90 days are checked for timed overlaps (anchor only with over 100 saved events). Choose another time manually; future overlaps are still possible.")
              .font(.caption).foregroundStyle(.secondary)
          }
          Text("RECOMMENDED RESOLUTIONS").font(.caption).foregroundStyle(.secondary)
          if let next { choice("Move to next free slot today", time(next), id: "next") { move(next) } }
          if let alternate, alternate != next {
            choice("Move to " + time(alternate), "No overlap with saved events", id: "alternate") { move(alternate) }
          }
          choice("Find another time…", "Return to date and time", id: "find", action: anotherTime)
          choice("Save anyway", "Keep overlapping appointments", id: "keep") { confirm(draft) }
        }.padding(14)
      }.background(ui.surface)
      ui.line
      Group {
        if typeSize.isAccessibilitySize {
          VStack(spacing: 6) { footerActions }
        } else {
          HStack(spacing: 8) { footerActions }
        }
      }.padding(12).background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base)
    }.background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).base).tint(ui.blue)
  }

  private var banner: some View {
    HStack(alignment: .top, spacing: 9) {
      Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(warningInk)
      VStack(alignment: .leading, spacing: 4) {
        Text("Conflict Detected • " + Days.display(day, "EEEEMMMMdyyyy")).font(.subheadline.weight(.semibold))
        Text("This event overlaps \(conflicts.count) saved \(conflicts.count == 1 ? "event" : "events") on this device.")
          .font(.subheadline)
      }.frame(maxWidth: .infinity, alignment: .leading)
    }.padding(11).background(warningInk.opacity(0.10), in: RoundedRectangle(cornerRadius: 9))
      .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(warningInk.opacity(0.4), lineWidth: 0.7) }
  }

  private var comparison: some View {
    VStack(alignment: .leading, spacing: 8) {
      Text("SCHEDULE COMPARISON (" + book.timeRange(draft) + (draft.timeZoneID.map { " • " + $0 } ?? " • device local") + ")")
        .font(.caption).foregroundStyle(.secondary)
      if let first = conflicts.first {
        if first.ambiguousClockProjection {
          Text("The local clock changes during this appointment. Overlap below is elapsed time, not clock-label distance.").font(.caption).foregroundStyle(.secondary)
          Text(first.event.title).font(.subheadline.weight(.semibold))
          Text(draft.title).font(.subheadline.weight(.medium))
        } else if typeSize.isAccessibilitySize {
          VStack(spacing: 7) { eventCard(first.event, hint: "Saved", color: warningInk); eventCard(draft, hint: "Proposed", color: ui.blue) }
        } else {
          comparisonTimeline(first.event)
        }
        Label("Overlap: " + CalendarText.duration(first.overlap), systemImage: "arrow.up.and.down")
          .font(.caption.weight(.semibold)).foregroundStyle(warningInk)
          .accessibilityIdentifier("calendar.conflict.overlap")
      }
      if conflicts.count > 1 {
        ForEach(conflicts.dropFirst(), id: \.event.renderID) { match in
          if match.ambiguousClockProjection {
            Text(match.event.title + " • Elapsed overlap: " + CalendarText.duration(match.overlap)).font(.subheadline)
          } else { eventCard(match.event, hint: "Overlap: " + CalendarText.duration(match.overlap), color: warningInk) }
        }
      }
    }.padding(11).background(ui.card)
  }

  private func comparisonTimeline(_ existing: PlanEvent) -> some View {
    let savedStart = existing.start ?? 0
    let savedEnd = existing.end ?? savedStart
    let proposedStart = draft.start ?? 0
    let proposedEnd = draft.end ?? proposedStart
    let origin = max(0, min(savedStart, proposedStart) / 30 * 30 - 30)
    let boundary = min(1440, ((max(savedEnd, proposedEnd) + 29) / 30 + 1) * 30)
    let range = max(30, boundary - origin)
    let step = range <= 210 ? 30 : range <= 420 ? 60 : 120
    return GeometryReader { geo in
      let axis: CGFloat = 62
      let width = max(1, geo.size.width - axis)
      let height = max(1, geo.size.height - 18)
      let minute: (Int) -> CGFloat = { value in 9 + height * CGFloat(value - origin) / CGFloat(range) }
      ZStack(alignment: .topLeading) {
        ForEach(Array(stride(from: origin, through: boundary, by: step)), id: \.self) { tick in
          let y = minute(tick)
          ui.rule.frame(width: width, height: 0.65)
            .position(x: axis + width / 2, y: y)
          Text(book.clock(tick)).font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            .frame(width: axis - 5, alignment: .leading).position(x: (axis - 5) / 2, y: y)
        }
        let overlapTop = minute(max(savedStart, proposedStart))
        let overlapHeight = max(0, minute(min(savedEnd, proposedEnd)) - overlapTop)
        Rectangle().fill(warningInk.opacity(0.08)).frame(width: width, height: overlapHeight)
          .position(x: axis + width / 2, y: overlapTop + overlapHeight / 2)
        let firstTop = minute(savedStart)
        let firstHeight = max(30, minute(savedEnd) - firstTop)
        eventCard(existing, hint: "Saved", color: warningInk)
          .frame(width: max(1, width / 2 - 5), height: firstHeight, alignment: .top)
          .clipped().position(x: axis + width / 4, y: firstTop + firstHeight / 2)
        let secondTop = minute(proposedStart)
        let secondHeight = max(30, minute(proposedEnd) - secondTop)
        eventCard(draft, hint: "Proposed", color: ui.blue)
          .frame(width: max(1, width / 2 - 5), height: secondHeight, alignment: .top)
          .clipped().position(x: axis + 3 * width / 4, y: secondTop + secondHeight / 2)
      }
    }.frame(height: 215)
      .accessibilityElement(children: .ignore)
      .accessibilityLabel("Schedule comparison: " + existing.title + " " + book.timeRange(existing)
                          + "; proposed " + draft.title + " " + book.timeRange(draft))
  }

  private func eventCard(_ event: PlanEvent, hint: String, color: Color) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(event.title).font(.subheadline.weight(.semibold))
      Text(book.timeRange(event)).font(.caption)
      Text(hint + " • " + book.calendarName(event)).font(.caption).foregroundStyle(.secondary)
      if let place = event.location, !place.isEmpty { Text(place).font(.caption).foregroundStyle(.secondary) }
    }.padding(8).frame(maxWidth: .infinity, alignment: .topLeading)
      .background(color.opacity(0.10), in: RoundedRectangle(cornerRadius: 6))
      .overlay(alignment: .leading) { Capsule().fill(color).frame(width: 3) }
  }
  private func choice(_ title: String, _ subtitle: String, id: String, action: @escaping () -> Void) -> some View {
    Button(action: action) {
      HStack {
        VStack(alignment: .leading, spacing: 4) {
          Text(title).font(.subheadline.weight(.semibold))
          Text(subtitle).font(.caption).foregroundStyle(.secondary)
        }
        Spacer()
        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
      }.padding(10).frame(maxWidth: .infinity, alignment: .leading).background(ui.card).contentShape(Rectangle())
    }.buttonStyle(.plain).accessibilityIdentifier("calendar.conflict." + id)
  }

  @ViewBuilder private var footerActions: some View {
    if let next {
      Button("Reschedule to " + book.clock(next)) { move(next) }
        .buttonStyle(.borderedProminent).accessibilityIdentifier("calendar.conflict.reschedule")
    }
    Button("Keep Both & Save") { confirm(draft) }
      .buttonStyle(.bordered).accessibilityIdentifier("calendar.conflict.keep-footer")
  }
  private func time(_ start: Int) -> String {
    book.clock(start) + " – " + book.clock(start + draft.durationMinutes)
  }
  private func move(_ start: Int) {
    var updated = draft
    updated.start = start; updated.end = start + draft.durationMinutes
    confirm(updated)
  }
}

@MainActor
private struct CalendarNaturalQuickAdd: View {
  @ObservedObject var book: Book
  let selectedDate: Date
  let cancel: () -> Void
  let finished: (Date) -> Void
  @State private var input = ""
  @State private var failure: String?
  @State private var conflict: PlanEvent?
  @FocusState private var editing: Bool
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme) }
  private let examples = [
    "Studio review next Tuesday 10am to 11:30am at Workshop B #work",
    "Reading tomorrow at 7pm #personal",
    "Exercise every Mon, Wed, Fri 6pm #personal",
    "All-day Workshop Jan 24 #focus",
  ]
  private var preview: Result<PlanEvent, Error>? {
    guard !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
    let choice = book.calendarChoices.first { $0.id == book.workspace.preferences.calendarKey }
    return Result {
      try LocalQuickAdd.parse(input, today: book.homeToday, on: selectedDate,
                             defaultDuration: book.workspace.preferences.duration,
                             defaultCategory: choice?.accent ?? .general,
                             defaultCalendar: UUID(uuidString: choice?.id ?? ""),
                             defaultTimeZoneID: book.workspace.preferences.availableDefaultTimeZoneID)
    }
  }
  var body: some View {
    GeometryReader { geo in
      VStack(spacing: 0) {
        HStack {
          Label("Natural Language Quick Add", systemImage: "text.badge.plus")
            .font(.subheadline.weight(.semibold)).accessibilityAddTraits(.isHeader)
          Spacer(minLength: 4)
          Button("Cancel", action: cancel).font(.subheadline).keyboardShortcut(.cancelAction)
            .accessibilityIdentifier("calendar.quick-text.cancel")
        }.padding(11)
        ui.line
        ScrollView {
          VStack(alignment: .leading, spacing: 10) {
            TextField("Describe an event…", text: $input, axis: .vertical)
              .lineLimit(2...6).focused($editing).modifier(CalendarWarmField())
              .accessibilityIdentifier("calendar.quick-text.input")
            if let preview {
              switch preview {
              case .success(let draft): previewCard(draft)
              case .failure(let error): Text(error.localizedDescription).font(.footnote).foregroundStyle(.secondary)
              }
            } else {
              Text("Interpreted event preview appears as you type.").font(.caption).foregroundStyle(.secondary)
            }
            Text("SYNTAX HINTS").font(.caption).foregroundStyle(.secondary)
            ForEach(examples, id: \.self) { example in
              Button { input = example } label: {
                Text(example).font(.caption).foregroundStyle(.primary)
                  .padding(.horizontal, 8).padding(.vertical, 5).background(ui.card).contentShape(Rectangle())
              }.buttonStyle(.plain)
            }
            if let failure { Text(failure).font(.caption).foregroundStyle(.red) }
          }.padding(11)
        }.scrollDismissesKeyboard(.interactively)
        ui.line
        HStack {
          Text("Parsed on this device").font(.caption).foregroundStyle(.secondary)
          Spacer()
          Button("Create Event", action: create).buttonStyle(.borderedProminent).keyboardShortcut(.defaultAction)
            .disabled(preview.flatMap { try? $0.get() } == nil)
            .accessibilityIdentifier("calendar.quick-text.create")
        }.padding(10)
      }
      .frame(width: geo.size.width, height: geo.size.height)
    }.tint(ui.blue)
      .calendarOverlay(conflict != nil, height: 420, close: { conflict = nil }) {
        if let event = conflict {
          CalendarConflictScreen(draft: event, book: book, dismiss: { conflict = nil },
            anotherTime: { conflict = nil; editing = true }, confirm: { draft in conflict = nil; store(draft) })
        }
      }
  }
  private func previewCard(_ event: PlanEvent) -> some View {
    VStack(alignment: .leading, spacing: 6) {
      Text("INTERPRETED EVENT PREVIEW").font(.caption).foregroundStyle(.secondary)
      Text(event.title).font(.headline)
      Label(Days.display(Days.date(event.day) ?? selectedDate, "EEEEMMMdyyyy") + " • " + book.timeRange(event),
            systemImage: "clock").font(.subheadline)
      if let location = event.location, !location.isEmpty { Label(location, systemImage: "mappin").font(.caption) }
      if let url = event.url, !url.isEmpty { Label("Saved link: " + url, systemImage: "link").font(.caption) }
      Label(book.calendarName(event), systemImage: "circle.fill").font(.caption).foregroundStyle(ui.blue)
      if let zone = event.timeZoneID { Label("Time zone: " + zone, systemImage: "globe").font(.caption) }
      if let repeatRule = event.repeatRule {
        Label(repeatRule.frequency.rawValue.capitalized, systemImage: "repeat").font(.caption)
      }
    }.padding(10).frame(maxWidth: .infinity, alignment: .leading).background(ui.card)
      .accessibilityIdentifier("calendar.quick-text.preview")
  }
  private func create() {
    guard let preview, let draft = try? preview.get() else { return }
    editing = false
    if book.workspace.preferences.conflictWarnings == true,
       CalendarAvailability.firstConflictDay(draft, among: book.events, today: book.homeToday, viewingZone: book.viewingZone) != nil { conflict = draft }
    else { store(draft) }
  }
  private func store(_ event: PlanEvent) {
    if book.commit(book.events + [event]) {
      let displayDay = CalendarOccurrence.anchor(event, viewingZone: book.viewingZone).first.flatMap { Days.date($0.day) }
      finished(displayDay ?? Days.date(event.day) ?? selectedDate)
    }
    else { failure = "The event could not be saved." }
  }
}


private struct CalendarAppearanceKey: EnvironmentKey {
  static let defaultValue: ColorScheme? = nil
}
private extension EnvironmentValues {
  var calendarAppearanceOverride: ColorScheme? {
    get { self[CalendarAppearanceKey.self] }
    set { self[CalendarAppearanceKey.self] = newValue }
  }
}

private struct CalendarAccentThemeKey: EnvironmentKey {
  static let defaultValue: CalendarAccentTheme = .cobalt
}
private extension EnvironmentValues {
  var calendarAccentTheme: CalendarAccentTheme {
    get { self[CalendarAccentThemeKey.self] }
    set { self[CalendarAccentThemeKey.self] = newValue }
  }
}

/// Home defines the active surface hierarchy. Overlay, profile, forms and
/// workspace components borrow these exact roles rather than independent themes.
private struct CalendarThemePalette {
  let dark: Bool
  let accent: CalendarAccentTheme
  var base: Color { dark ? Color(white: 0.10) : Color(red: 0.986, green: 0.980, blue: 0.963) }
  var raisedBase: Color { dark ? Color(white: 0.12) : base }
  var page: Color { dark ? Color(white: 0.13) : Color(red: 0.974, green: 0.966, blue: 0.941) }
  var tile: Color { dark ? Color(white: 0.15) : Color(red: 0.986, green: 0.981, blue: 0.959) }
  var field: Color { dark ? Color(white: 0.16) : Color.white }
  var inset: Color { dark ? Color(white: 0.17) : Color(red: 0.946, green: 0.932, blue: 0.910) }
  var pressed: Color { dark ? Color(white: 0.22) : inset }
  var badge: Color { dark ? Color(white: 0.24) : inset }
  var line: Color { dark ? Color.white.opacity(0.19) : Color(red: 0.85, green: 0.83, blue: 0.79) }
  var ink: Color { dark ? Color(white: 0.94) : Color(white: 0.13) }
  var muted: Color { dark ? Color(white: 0.73) : Color(white: 0.34) }
  var accentInk: Color { accent.readable(dark) }
  var focus: Color { dark ? Color(red: 0.81, green: 0.73, blue: 0.92) : Color(red: 0.45, green: 0.22, blue: 0.69) }
  var selection: Color { accentInk.opacity(dark ? 0.17 : 0.11) }
  var selectionLine: Color { accentInk.opacity(dark ? 0.80 : 0.55) }
  var action: Color { accent.calendarInk }
  var actionGradient: [Color] { accent.calendarTile }
  var destructiveInk: Color { dark ? Color(red: 1, green: 0.71, blue: 0.67) : Color(red: 0.61, green: 0.15, blue: 0.12) }
  var scrim: Color { Color(white: dark ? 0.05 : 0.12).opacity(dark ? 0.44 : 0.40) }
}

private struct CalendarWarmField: ViewModifier {
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  func body(content: Content) -> some View {
    let palette = CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme)
    content.foregroundStyle(palette.ink).tint(palette.accentInk)
      .padding(9).background(palette.tile, in: RoundedRectangle(cornerRadius: 9))
      .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(palette.line, lineWidth: 1).allowsHitTesting(false) }
  }
}

private struct CalendarWarmOverlay<Panel: View>: ViewModifier {
  let shown: Bool
  let height: CGFloat?
  let close: () -> Void
  @ViewBuilder var panel: () -> Panel
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @Environment(\.calendarAppearanceOverride) private var appearance
  private var effectiveScheme: ColorScheme { appearance ?? scheme }
  private var palette: CalendarThemePalette { .init(dark: effectiveScheme == .dark, accent: accentTheme) }

  func body(content: Content) -> some View {
    content
      .disabled(shown).accessibilityHidden(shown)
      .overlay {
        if shown {
          GeometryReader { geometry in
            let maxHeight = max(1, geometry.size.height - 24)
            let width = min(440, max(1, geometry.size.width * 0.73), max(1, geometry.size.width - 24))
            let usableWidth = typeSize.isAccessibilitySize
              ? min(480, max(1, geometry.size.width - 24)) : min(max(288, width), max(1, geometry.size.width - 24))
            ZStack {
              palette.scrim.ignoresSafeArea()
                .contentShape(Rectangle()).onTapGesture(perform: close).accessibilityHidden(true)
              Group {
                if let height {
                  panel().frame(height: min(height, maxHeight))
                } else {
                  CalendarFittingModal(maxHeight: maxHeight, panel: panel)
                }
              }
              .frame(width: usableWidth)
              .environment(\.colorScheme, effectiveScheme)
              .tint(palette.accentInk)
              .background(palette.base, in: RoundedRectangle(cornerRadius: 22))
              .clipShape(RoundedRectangle(cornerRadius: 22))
              .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(palette.line, lineWidth: 0.75).allowsHitTesting(false).accessibilityHidden(true) }
              .shadow(color: .black.opacity(0.23), radius: 19, y: 10)
              .accessibilityElement(children: .contain)
              .accessibilityAddTraits(.isModal)
              .accessibilityAction(.escape) { close() }
              .background {
                Button("Dismiss overlay", action: close).keyboardShortcut(.cancelAction)
                  .frame(width: 0, height: 0).clipped().accessibilityHidden(true)
              }
            }
            .frame(width: geometry.size.width, height: geometry.size.height)
          }
        }
      }
  }
}

private struct CalendarModalHeight: PreferenceKey {
  static let defaultValue: CGFloat = 0
  static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

private struct CalendarFittingModal<Panel: View>: View {
  let maxHeight: CGFloat
  @ViewBuilder var panel: () -> Panel
  @State private var measured: CGFloat = 0
  var body: some View {
    ScrollView {
      panel().frame(maxWidth: .infinity).fixedSize(horizontal: false, vertical: true)
        .background { GeometryReader { proxy in Color.clear.preference(key: CalendarModalHeight.self, value: proxy.size.height) } }
    }
    .scrollDismissesKeyboard(.interactively)
    .onPreferenceChange(CalendarModalHeight.self) { measured = $0 }
    .frame(height: measured > 0 ? min(measured, maxHeight) : maxHeight)
  }
}

private struct CalendarWarmCard<Rows: View, Footer: View>: View {
  let title: String
  var subtitle: String = ""
  var local: Bool = false
  @ViewBuilder var rows: () -> Rows
  @ViewBuilder var footer: () -> Footer
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @AccessibilityFocusState private var titleFocused: Bool
  var body: some View {
    VStack(alignment: .leading, spacing: 12) {
      VStack(alignment: .leading, spacing: 5) {
        VStack(alignment: .leading, spacing: 5) {
          ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 6) { heading; badge }.fixedSize()
            VStack(alignment: .leading, spacing: 6) { heading; badge }
          }
        }
        if !subtitle.isEmpty { Text(subtitle).font(.subheadline).foregroundStyle(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).muted) }
      }.frame(maxWidth: .infinity, alignment: .leading)
      VStack(spacing: 8, content: rows)
      CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).line.frame(height: 0.65).accessibilityHidden(true)
      VStack(spacing: 4, content: footer)
    }.padding(17)
      .onAppear { titleFocused = true }
  }
  private var heading: some View {
    Text(title).font(.headline.weight(.bold)).foregroundStyle(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).ink)
      .accessibilityAddTraits(.isHeader).accessibilityFocused($titleFocused)
  }
  @ViewBuilder private var badge: some View {
    if local {
      HStack(spacing: 4) {
        CalendarTactileGlyph(.localLock, ink: CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).muted).frame(width: 11, height: 11).accessibilityHidden(true)
        Text("Local-First")
      }.font(.caption2).foregroundStyle(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).muted)
        .padding(.vertical, 4).padding(.horizontal, 6)
        .background(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).line.opacity(0.55), in: Capsule())
    }
  }
}

private enum CalendarTactileIcon {
  case addCalendar, focusSet, duration(Int), localLock, plus, check
}

private struct CalendarTactileGlyph: View {
  let icon: CalendarTactileIcon
  var ink: Color
  init(_ icon: CalendarTactileIcon, ink: Color = .primary) { self.icon = icon; self.ink = ink }
  var body: some View {
    Canvas { context, size in
      let side = min(size.width, size.height)
      let scale = side / 24
      let origin = CGPoint(x: (size.width - side)/2, y: (size.height - side)/2)
      let p: (Double, Double) -> CGPoint = { x, y in
        CGPoint(x: origin.x + CGFloat(x)*scale, y: origin.y + CGFloat(y)*scale)
      }
      let rect: (Double, Double, Double, Double) -> CGRect = { x, y, w, h in
        CGRect(origin: p(x,y), size: CGSize(width: CGFloat(w)*scale, height: CGFloat(h)*scale))
      }
      func draw(_ path: Path, width: CGFloat = 1.55, opacity: Double = 1) {
        context.stroke(path, with: .color(ink.opacity(opacity)),
                       style: StrokeStyle(lineWidth: width*scale, lineCap: .round, lineJoin: .round))
      }
      func line(_ points: [(Double, Double)], width: CGFloat = 1.55) {
        draw(Path { path in
          guard let first = points.first else { return }
          path.move(to: p(first.0, first.1))
          for point in points.dropFirst() { path.addLine(to: p(point.0, point.1)) }
        }, width: width)
      }
      switch icon {
      case .duration(let minutes):
        let ratio = min(Double(minutes)/120, 1)
        draw(Path(ellipseIn: rect(3,3,18,18)), width: 1.1, opacity: 0.43)
        let center = p(12,12)
        draw(Path { path in
          path.addArc(center: center, radius: 9*scale, startAngle: .degrees(-90),
                      endAngle: .degrees(-90 + 360 * min(0.999, ratio)), clockwise: false)
        }, width: 2.2)
        let angle = 2 * Double.pi * ratio
        line([(12,12),(12 + sin(angle)*5.3,12 - cos(angle)*5.3)], width: 1.8)
        context.fill(Path(ellipseIn: rect(11,11,2,2)), with: .color(ink))
      case .addCalendar:
        line([(6,3),(6,7)]); line([(14,3),(14,7)])
        line([(3,9),(18,9)])
        draw(Path { path in
          path.move(to: p(11,19)); path.addLine(to: p(5,19))
          path.addQuadCurve(to: p(3,17), control: p(3,19)); path.addLine(to: p(3,7))
          path.addQuadCurve(to: p(5,5), control: p(3,5)); path.addLine(to: p(16,5))
          path.addQuadCurve(to: p(18,7), control: p(18,5)); path.addLine(to: p(18,12))
        })
        draw(Path(ellipseIn: rect(13,13,9,9)))
        line([(17.5,15.5),(17.5,19.5)], width: 1.3); line([(15.5,17.5),(19.5,17.5)], width: 1.3)
      case .focusSet:
        line([(2,8),(11,3),(20,8),(11,13),(2,8)])
        line([(2,12),(11,17),(13,16)]); line([(2,16),(11,21),(13,20)])
        draw(Path(roundedRect: rect(15,13,7,8), cornerRadius: 1.1*scale))
      case .localLock:
        draw(Path(roundedRect: rect(5,10,14,11), cornerRadius: 2*scale), width: 2.3)
        draw(Path { path in
          path.move(to: p(8,10)); path.addLine(to: p(8,7))
          path.addQuadCurve(to: p(16,7), control: p(12,0)); path.addLine(to: p(16,10))
        }, width: 2.3)
      case .plus:
        line([(5,12),(19,12)], width: 1.9); line([(12,5),(12,19)], width: 1.9)
      case .check:
        line([(4,12),(9.5,17),(20,6.5)], width: 2.35)
      }
    }
  }
}

private struct CalendarDurationChoices: View {
  let selected: Int
  let label: (Int) -> String
  let cancel: () -> Void
  let choose: (Int) -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @AccessibilityFocusState private var titleFocused: Bool
  var body: some View {
    let palette = CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme)
    VStack(alignment: .leading, spacing: 10) {
      Text("Default Event Duration")
        .font(.headline.weight(.bold)).foregroundStyle(palette.ink).accessibilityAddTraits(.isHeader)
        .accessibilityFocused($titleFocused)
      ScrollView {
        VStack(spacing: 6) {
          ForEach([15, 30, 45, 60, 90, 120], id: \.self) { minutes in
            CalendarWarmOption(title: label(minutes), subtitle: "", icon: .duration(minutes),
                               selected: minutes == selected) { choose(minutes) }
              .accessibilityIdentifier("calendar.duration.option." + String(minutes))
          }
        }.padding(.vertical, 2)
      }
      .accessibilityIdentifier("calendar.duration.scroll")
      palette.line.frame(height: 0.65).accessibilityHidden(true)
      CalendarWarmCancel(action: cancel).accessibilityIdentifier("calendar.duration.cancel")
    }
    .padding(16)
    .accessibilityElement(children: .contain)
    .accessibilityIdentifier("calendar.duration.overlay")
    .accessibilityValue(scheme == .dark ? "Dark appearance" : "Light appearance")
    .onAppear { titleFocused = true }
  }
}

private struct CalendarWarmOption: View {
  let title: String
  let subtitle: String
  let icon: CalendarTactileIcon
  var selected: Bool? = nil
  let action: () -> Void
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  var body: some View {
    let palette = CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme)
    let iconInk: Color = switch icon {
    case .focusSet: palette.focus
    default: palette.accentInk
    }
    Button(action: action) {
      HStack(spacing: 8) {
        CalendarTactileGlyph(icon, ink: iconInk).frame(width: 20, height: 20)
          .frame(width: 30, height: 30)
          .background(iconInk.opacity(scheme == .dark ? 0.16 : 0.10), in: RoundedRectangle(cornerRadius: 8))
          .accessibilityHidden(true)
        VStack(alignment: .leading, spacing: 2) {
          Text(title).font(.subheadline.weight(.semibold))
          if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(palette.muted) }
        }.frame(maxWidth: .infinity, alignment: .leading)
        if selected == nil {
          CalendarTactileGlyph(.plus, ink: palette.muted)
            .frame(width: 14, height: 14).accessibilityHidden(true)
        } else if selected == true {
          CalendarTactileGlyph(.check, ink: palette.accentInk)
            .frame(width: 15, height: 15).accessibilityHidden(true)
        } else {
          Color.clear.frame(width: 15, height: 15).accessibilityHidden(true)
        }
      }.padding(.vertical, subtitle.isEmpty ? 3 : 8).padding(.horizontal, 3)
    }.buttonStyle(CalendarWarmRowStyle(selected: selected == true))
      .accessibilityLabel(title).accessibilityHint(subtitle)
      .accessibilityAddTraits(selected == true ? .isSelected : [])
      .accessibilityValue(selected.map { $0 ? "Selected" : "Not selected" } ?? "")
  }
}

private struct CalendarWarmRowStyle: ButtonStyle {
  var selected = false
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  func makeBody(configuration: Configuration) -> some View {
    let palette = CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme)
    configuration.label
      .font(.subheadline.weight(.medium))
      .foregroundStyle(configuration.role == .destructive ? palette.destructiveInk : palette.ink)
      .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
      .padding(.horizontal, 8)
      .background(configuration.isPressed ? palette.pressed : selected ? palette.selection : palette.tile, in: RoundedRectangle(cornerRadius: 10))
      .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(selected ? palette.selectionLine : palette.line, lineWidth: 0.75).allowsHitTesting(false) }
      .shadow(color: .black.opacity(scheme == .dark ? 0.22 : 0.07), radius: 1, y: 1)
      .contentShape(Rectangle())
  }
}

private struct CalendarWarmConfirmationStyle: ButtonStyle {
  @Environment(\.isEnabled) private var enabled
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  func makeBody(configuration: Configuration) -> some View {
    configuration.label.font(.subheadline.weight(.semibold))
      .foregroundStyle(Color.white)
      .frame(maxWidth: .infinity, minHeight: 44)
      .padding(.horizontal, 6)
      .background((configuration.role == .destructive ? Color(red: 0.66, green: 0.12, blue: 0.14)
                   : CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).action).opacity(configuration.isPressed ? 0.78 : 1),
                  in: RoundedRectangle(cornerRadius: 9))
      .opacity(enabled ? 1 : 0.45)
      .contentShape(Rectangle())
  }
}

private struct CalendarWarmCancel: View {
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  var title: String = "Cancel"
  let action: () -> Void
  var body: some View {
    Button(role: .cancel, action: action) {
      Text(title).font(.subheadline.weight(.medium)).foregroundStyle(CalendarThemePalette(dark: (savedAppearance ?? scheme) == .dark, accent: accentTheme).muted)
        .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
    }.buttonStyle(.plain)
  }
}

private struct CalendarMenuRequest {
  let title: String
  let content: AnyView
}

private struct CalendarMenuDismissKey: EnvironmentKey {
  static let defaultValue: (() -> Void)? = nil
}
private struct CalendarMenuPresenterKey: EnvironmentKey {
  static let defaultValue: ((CalendarMenuRequest) -> Void)? = nil
}
private extension EnvironmentValues {
  var calendarDismissMenu: (() -> Void)? {
    get { self[CalendarMenuDismissKey.self] }
    set { self[CalendarMenuDismissKey.self] = newValue }
  }
  var calendarPresentMenu: ((CalendarMenuRequest) -> Void)? {
    get { self[CalendarMenuPresenterKey.self] }
    set { self[CalendarMenuPresenterKey.self] = newValue }
  }
}

private struct CalendarMenuActionStyle: PrimitiveButtonStyle {
  let close: () -> Void
  func makeBody(configuration: Configuration) -> some View {
    Button(role: configuration.role) {
      close()
      configuration.trigger()
    } label: {
      configuration.label
    }.buttonStyle(CalendarWarmRowStyle())
  }
}

private struct CalendarMenuHost: ViewModifier {
  @State private var menu: CalendarMenuRequest?
  func body(content: Content) -> some View {
    content.environment(\.calendarPresentMenu, { request in menu = request })
      .calendarOverlay(menu != nil, close: { menu = nil }) {
        if let menu {
          CalendarWarmCard(title: menu.title) {
            menu.content.buttonStyle(CalendarMenuActionStyle(close: { self.menu = nil }))
              .environment(\.calendarDismissMenu, { self.menu = nil })
          } footer: {
            CalendarWarmCancel { self.menu = nil }
          }
        }
      }
  }
}

private struct CalendarWarmMenu<Rows: View, Trigger: View>: View {
  let title: String
  let rows: () -> Rows
  let trigger: () -> Trigger
  @Environment(\.calendarPresentMenu) private var present
  init(_ title: String, @ViewBuilder content: @escaping () -> Rows, @ViewBuilder label: @escaping () -> Trigger) {
    self.title = title; rows = content; trigger = label
  }
  var body: some View {
    Button {
      present?(CalendarMenuRequest(title: title, content: AnyView(VStack(spacing: 7, content: rows))))
    } label: { trigger() }.buttonStyle(.plain)
  }
}

private extension View {
  func calendarMenuHost() -> some View { modifier(CalendarMenuHost()) }

  func calendarOverlay<Panel: View>(_ shown: Bool, height: CGFloat? = nil, close: @escaping () -> Void,
                                    @ViewBuilder panel: @escaping () -> Panel) -> some View {
    modifier(CalendarWarmOverlay(shown: shown, height: height, close: close, panel: panel))
  }

  func calendarConfirmation(_ title: String, message: String = "", shown: Bool,
                            cancel: String? = "Cancel", confirm: String = "OK", destructive: Bool = false,
                            close: @escaping () -> Void, action: (() -> Void)? = nil) -> some View {
    calendarOverlay(shown, close: close) {
      CalendarWarmCard(title: title, subtitle: message) { EmptyView() } footer: {
        Button(confirm, role: destructive ? .destructive : nil) { close(); action?() }
          .buttonStyle(CalendarWarmConfirmationStyle())
        if let cancel { CalendarWarmCancel(title: cancel, action: close) }
      }
    }
  }
}

private struct CalendarInlinePicker: View {
  let title: String
  @Binding var value: Date
  var range: ClosedRange<Date>? = nil
  var time = false
  var body: some View {
    CalendarWarmMenu(title) {
      CalendarPickerBody(initial: value, range: range, time: time) { value = $0 }
        .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
    } label: {
      Label(title + ": " + Days.display(value, time ? "jm" : "MMMdyyyy"),
            systemImage: time ? "clock" : "calendar")
        .font(.caption).padding(6)
    }
  }
}

private struct CalendarPickerBody: View {
  @State private var draft: Date
  let range: ClosedRange<Date>?
  let time: Bool
  let apply: (Date) -> Void
  @Environment(\.calendarDismissMenu) private var close
  init(initial: Date, range: ClosedRange<Date>?, time: Bool, apply: @escaping (Date) -> Void) {
    _draft = State(initialValue: initial); self.range = range; self.time = time; self.apply = apply
  }
  var body: some View {
    VStack(spacing: 7) {
      Group {
        if let range {
          DatePicker("Date", selection: $draft, in: range, displayedComponents: .date)
        } else if time {
          DatePicker("Time", selection: $draft, displayedComponents: .hourAndMinute)
        } else {
          DatePicker("Date", selection: $draft, displayedComponents: .date)
        }
      }.datePickerStyle(.wheel).labelsHidden().frame(height: 145).clipped()
      Button("Done") { apply(draft); close?() }.buttonStyle(CalendarWarmConfirmationStyle())
    }
  }
}

private extension CalendarAccentTheme {
  var calendarInk: Color {
    switch self {
    case .cobalt: return Color(red: 0.19, green: 0.39, blue: 0.87)
    case .forest: return Color(red: 0.16, green: 0.38, blue: 0.28)
    case .plum: return Color(red: 0.46, green: 0.26, blue: 0.55)
    }
  }
  var calendarTile: [Color] {
    switch self {
    case .cobalt: return [Color(red: 0.25, green: 0.44, blue: 0.84), Color(red: 0.23, green: 0.40, blue: 0.83)]
    case .forest: return [Color(red: 0.23, green: 0.43, blue: 0.32), calendarInk]
    case .plum: return [Color(red: 0.55, green: 0.32, blue: 0.65), calendarInk]
    }
  }
  func readable(_ dark: Bool) -> Color {
    guard dark else { return calendarInk }
    switch self {
    case .cobalt: return Color(red: 0.55, green: 0.69, blue: 1)
    case .forest: return Color(red: 0.63, green: 0.82, blue: 0.68)
    case .plum: return Color(red: 0.86, green: 0.68, blue: 0.95)
    }
  }
}

private enum CalendarAccountWebsite: String {
  case signIn = "https://grapsee.com/account-signin?next=%2Fmail"
  case createAccount = "https://grapsee.com/account-signin?mode=signup"
  case help = "https://grapsee.com/help/products/grapmail"
}

private struct CalendarAccountPanel: View {
  @ObservedObject var book: Book
  let hasTools: Bool
  let onBack: () -> Void
  let settings: () -> Void
  let calendars: () -> Void
  let appearance: () -> Void
  let templates: () -> Void
  let alerts: (() -> Void)?
  let location: (() -> Void)?
  let storage: (() -> Void)?
  let data: () -> Void
  @StateObject private var native = CalendarAccountController()
  @State private var confirmingUnlink = false
  @State private var showingSupport = false
  @Environment(\.scenePhase) private var accountScenePhase
  @State private var showingExport = false
  @State private var browserFailure: String?
  @Environment(\.openURL) private var openURL
  @Environment(\.colorScheme) private var scheme
  @Environment(\.calendarAppearanceOverride) private var savedAppearance
  @Environment(\.calendarAccentTheme) private var accentTheme
  @Environment(\.dynamicTypeSize) private var typeSize

  private var palette: CalendarThemePalette { .init(dark: (book.preferredScheme ?? savedAppearance ?? scheme) == .dark, accent: book.workspace.preferences.visibleAccentTheme) }
  private var visibleCount: Int { book.visibleKeys.intersection(Set(book.calendarChoices.map(\.id))).count }
  private var dataStatus: String {
    if let issue = book.workspaceError { return issue }
    if !book.ready { return book.error ?? "Reading calendar on this device…" }
    switch native.status {
    case .linked: return "Identity linked · Calendar data stays local"
    case .unlinkPending: return "Calendar disconnected · Remote revocation pending"
    case .expired: return "Identity session expired · Calendar stays local"
    case .storageUnavailable: return "Account status unavailable · Calendar stays local"
    default: return "On this device · No account connected"
    }
  }

  private var installedVersion: String? {
    let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
    let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String
    let metadata = [version.flatMap { $0.isEmpty ? nil : "Version " + $0 },
                    build.flatMap { $0.isEmpty ? nil : "Build " + $0 }].compactMap { $0 }
    return metadata.isEmpty ? nil : metadata.joined(separator: " · ")
  }

  private var browserAction: OpenURLAction {
    #if DEBUG && targetEnvironment(simulator)
    // Isolated simulator fixtures never access account websites.
    let fixture = ProcessInfo.processInfo.environment
    if let rawFixture = fixture["GRAPSEE_CALENDAR_UI_FIXTURE"], UUID(uuidString: rawFixture) != nil {
      return OpenURLAction { _ in .discarded }
    }
    #endif
    return openURL
  }

  private func openWebsite(_ destination: CalendarAccountWebsite) {
    guard let url = URL(string: destination.rawValue) else { return }
    browserAction(url) { accepted in
      if !accepted {
        DispatchQueue.main.async {
          browserFailure = "Open " + destination.rawValue + " manually in your browser. Calendar remains available as a local guest."
        }
      }
    }
  }

  var body: some View {
    VStack(spacing: 0) {
      HStack(spacing: 7) {
        Button(action: onBack) {
          Image(systemName: "chevron.left").frame(width: 42, height: 44).contentShape(Rectangle())
        }.disabled(native.busy).accessibilityLabel("Back").accessibilityIdentifier("calendar.profile.back")
        Text("Account & Settings").font(.headline).accessibilityAddTraits(.isHeader)
          .accessibilityIdentifier("calendar.profile.title")
        Spacer(minLength: 4)
        if native.busy {
          Button("Cancel", action: native.cancel).font(.subheadline)
            .accessibilityIdentifier("calendar.profile.native.cancel")
        } else {
        Button { openWebsite(.help) } label: {
          Image(systemName: "questionmark.circle").frame(width: 44, height: 44).contentShape(Rectangle())
        }.accessibilityLabel("Open GrapMail help in browser").accessibilityIdentifier("calendar.profile.help")
        }
      }.buttonStyle(.plain).padding(.horizontal, 8).background(palette.base)
      palette.line.frame(height: 0.65).accessibilityHidden(true)
      ScrollView {
        VStack(alignment: .leading, spacing: 15) {
          panel {
            HStack(alignment: .top, spacing: 10) {
              Image(systemName: "person.crop.circle").font(.system(size: 21, weight: .medium))
                .foregroundStyle(palette.accentInk).frame(width: 34, height: 36)
                .background(palette.accentInk.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
                .accessibilityHidden(true)
              VStack(alignment: .leading, spacing: 4) {
                Text(native.status == .linked ? "Grapsee identity linked" :
                  native.status == .storageUnavailable ? "Local calendar · Account status unavailable" : "Guest · Local calendar")
                  .font(.subheadline.weight(.semibold))
                  .accessibilityIdentifier(native.status == .linked ? "calendar.profile.linked" :
                    native.status == .storageUnavailable ? "calendar.profile.unknown" : "calendar.profile.guest")
                Text(dataStatus).font(.caption).foregroundStyle(palette.muted)
                  .accessibilityIdentifier("calendar.profile.device-status")
              }
              Spacer(minLength: 0)
            }.padding(11)
            line
            nativeActionRow
          }
          group("GrapMail Website") {
            row("Sign in", "Open GrapMail sign-in in your browser", "person.crop.circle.badge.checkmark", "browser-sign-in",
                { openWebsite(.signIn) })
            line
            row("Create account", "Open Grapsee registration in your browser", "person.crop.circle.badge.plus", "browser-create",
                { openWebsite(.createAccount) })
            line
            Text("These links open the Grapsee website only. They do not connect an account to Calendar, sync your events, or change your guest status.")
              .font(.caption).foregroundStyle(palette.muted).padding(10)
              .frame(maxWidth: .infinity, alignment: .leading)
              .accessibilityIdentifier("calendar.profile.browser-only")
          }
          group("Calendar Settings") {
            row("Calendar General Settings", "Week start, time format and default duration", "gearshape", "settings", settings)
            line
            row("Manage Calendars & Focus Sets", "\(visibleCount) visible local calendars", "calendar", "calendars", calendars)
            line
            row("Appearance & Views", "Theme, event typography, grid density and color", "paintpalette", "appearance", appearance)
            line
            row("Event Templates", "\(book.workspace.templates.count) saved on this device", "doc.on.doc", "templates", templates)
            line
            row("Alerts & Notification Preferences", hasTools ? "Optional local reminders and conflict warnings" : "Not available in this version",
                "bell", "alerts", alerts)
            line
            row("Location & Video Integrations", hasTools ? "Preferences for saved addresses and meeting links" : "Not available in this version",
                "mappin", "location", location)
          }
          group("Cloud Sync") {
            row("Sync unavailable", "Native identity linking does not provide cloud Calendar storage or synchronization.", "icloud.slash", "sync", nil)
          }
          group("Data & Privacy") {
            row("Local-First Policy", "Use Calendar without an account or internet connection.", "lock", "privacy",
                storage ?? { showingSupport = true })
            line
            row(hasTools ? "Export & Backup" : "Export saved events (.ics)",
                hasTools ? "Manage manual event backups and export files" : "Review which saved fields are included",
                "square.and.arrow.up", "data", hasTools ? data : { showingExport = true })
          }
          Label("Calendar does not send your saved events to Grapsee. Files you export are handled by the destination you choose.",
                systemImage: "checkmark.shield")
            .font(.caption).foregroundStyle(palette.muted).padding(10).frame(maxWidth: .infinity, alignment: .leading)
            .background(palette.tile, in: RoundedRectangle(cornerRadius: 9))
          if let installedVersion {
            Text("Grapsee Calendar · " + installedVersion).font(.caption2).foregroundStyle(palette.muted)
              .frame(maxWidth: .infinity, alignment: .center)
              .accessibilityIdentifier("calendar.profile.installed-version")
          }
        }.padding(.horizontal, 14).padding(.top, 13).padding(.bottom, 20)
      }.disabled(native.busy)
    }
    .background(palette.page.ignoresSafeArea())
    .background(CalendarAccountWindowReader { window in native.attach(window: window) }.frame(width: 0, height: 0))
    .onChange(of: accountScenePhase) { phase in if phase == .active { native.refresh() } }
    .task {
      // Read local secure session status while this panel is visible; never
      // perform discovery or a network refresh. Task cancellation ends polling.
      while !Task.isCancelled {
        do { try await Task.sleep(nanoseconds: 30_000_000_000) } catch { break }
        guard !Task.isCancelled else { break }
        if accountScenePhase == .active { native.refresh() }
      }
    }
    .calendarOverlay(confirmingUnlink, close: { confirmingUnlink = false }) {
      CalendarWarmCard(title: "Disconnect Calendar?",
        subtitle: "This removes Calendar identity locally and requests revocation from Grapsee. All events, templates and settings remain. If remote revocation fails, retry when online.",
        local: true) { EmptyView() } footer: {
        Button("Disconnect Calendar", role: .destructive) { confirmingUnlink = false; native.unlink() }
          .buttonStyle(CalendarWarmConfirmationStyle())
          .accessibilityIdentifier("calendar.profile.native.confirm-unlink")
        CalendarWarmCancel { confirmingUnlink = false }
      }
    }
    .calendarConfirmation("Calendar account", message: native.notice ?? "", shown: native.notice != nil,
      cancel: nil, close: { native.notice = nil })
    .calendarConfirmation("Calendar works without an account",
      message: native.status == .unavailable
        ? "GrapMail website sign-in is separate. Native account linking is not configured or supported on this device. Calendar remains available locally."
        : "Linking verifies a Grapsee account identity only. Calendar does not sync events, confirm mailbox ownership, or read GrapMail. You can use all local features without an account.",
      shown: showingSupport, cancel: nil, close: { showingSupport = false })
    .calendarConfirmation("Could not open browser", message: browserFailure ?? "",
      shown: browserFailure != nil, cancel: nil, close: { browserFailure = nil })
    .calendarOverlay(showingExport, height: 470, close: { showingExport = false }) {
      CalendarExportSheet(events: book.events, book: book, close: { showingExport = false })
    }
    .environment(\.calendarAccentTheme, book.workspace.preferences.visibleAccentTheme)
    .environment(\.calendarAppearanceOverride, book.preferredScheme)
    .environment(\.colorScheme, book.preferredScheme ?? scheme)
  }

  @ViewBuilder private var nativeActionRow: some View {
    if native.busy {
      HStack(spacing: 8) {
        ProgressView()
        Text("Working on Calendar identity…").font(.subheadline)
      }.padding(12).frame(maxWidth: .infinity, alignment: .leading)
    } else {
      switch native.status {
      case .unavailable:
        row("GrapMail connection unavailable", "Native linking is not configured or supported on this device.",
            "info.circle", "connection-info", { showingSupport = true })
      case .guest:
        row("Link Grapsee identity", "Optional • Opens the system sign-in browser; no events or mail are shared.",
            "link", "native.link", native.link)
      case .linked:
        row("Disconnect Calendar", "Remove identity only; all local calendars remain.",
            "link.badge.plus", "native.unlink", { confirmingUnlink = true })
      case .expired:
        row("Disconnect expired identity", "Disconnect the previous session before linking again.",
            "clock", "native.unlink", { confirmingUnlink = true })
      case .unlinkPending:
        row("Retry disconnect", "Calendar is already disconnected locally. Remote revocation is not confirmed.",
            "arrow.clockwise", "native.unlink", { confirmingUnlink = true })
      case .storageUnavailable:
        row("Account status could not be read", "Unlock the device and retry. No account state has been inferred.",
            "lock", "native.retry", native.refresh)
      }
    }
  }

  private var line: some View { palette.line.frame(height: 0.65).accessibilityHidden(true) }
  private func panel<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
    VStack(spacing: 0, content: content)
      .frame(maxWidth: .infinity, alignment: .leading)
      .background(palette.tile, in: RoundedRectangle(cornerRadius: 10))
      .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(palette.line, lineWidth: 0.65).allowsHitTesting(false) }
  }

  private func group<Content: View>(_ name: String, @ViewBuilder _ content: () -> Content) -> some View {
    VStack(alignment: .leading, spacing: 6) {
      Text(name.uppercased()).font(.caption).foregroundStyle(palette.muted).accessibilityAddTraits(.isHeader)
      panel(content)
    }
  }

  @ViewBuilder private func row(_ title: String, _ detail: String, _ icon: String, _ id: String,
                               _ action: (() -> Void)?) -> some View {
    if let action {
      Button(action: action) { rowLabel(title, detail, icon, actionable: true) }
        .buttonStyle(.plain).accessibilityIdentifier("calendar.profile." + id)
    } else {
      rowLabel(title, detail, icon, actionable: false).accessibilityElement(children: .combine)
        .accessibilityIdentifier("calendar.profile." + id)
    }
  }

  private func rowLabel(_ title: String, _ detail: String, _ icon: String, actionable: Bool) -> some View {
    HStack(alignment: .top, spacing: 8) {
      Image(systemName: icon).font(.system(size: 14)).frame(width: 19).padding(.top, 2).accessibilityHidden(true)
      VStack(alignment: .leading, spacing: 2) {
        Text(title).font(.subheadline.weight(.medium)).foregroundStyle(palette.ink)
        Text(detail).font(.caption).foregroundStyle(palette.muted)
      }.frame(maxWidth: .infinity, alignment: .leading)
      if actionable {
        Image(systemName: "chevron.right").font(.caption2.weight(.medium)).foregroundStyle(palette.muted)
          .accessibilityHidden(true)
      }
    }.padding(.horizontal, 10).padding(.vertical, 7).frame(minHeight: 44).contentShape(Rectangle())
  }
}
