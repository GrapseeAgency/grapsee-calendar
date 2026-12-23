import SwiftUI
import UniformTypeIdentifiers

@main
@MainActor
struct GrapseeCalendarApp: App {
  @StateObject private var book = Book()
  var body: some Scene {
    WindowGroup { CalendarHome(book: book).preferredColorScheme(book.preferredScheme) }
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
  @Published var error: String?
  @Published private(set) var workspace = CalendarWorkspace()
  @Published var workspaceError: String?
  private var workspaceReady = false

  let initialDay: Date
  private let file: EventFile
  private let workspaceFile: CalendarWorkspaceFile
  private let previewWorkspace: CalendarWorkspace?
  private let fixtureDay: Date?
  let timetableMinute: Int?
  private let previewEntries: [PlanEvent]
  var homeToday: Date { fixtureDay ?? Days.today }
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
  func calendarKey(_ event: PlanEvent) -> String { event.calendarID?.uuidString ?? event.displayCategory.rawValue }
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
    fixtureDay = day
    timetableMinute = fixedMinute
    initialDay = day ?? Days.today
    previewEntries = preview
    file = EventFile(url: folder.appendingPathComponent("events-v1.json"))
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
      events = try file.read()
      ready = true
      error = nil
    } catch {
      ready = false
      self.error = "Your calendar could not be opened. Your saved file has not been replaced."
    }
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
      try workspaceFile.write(next)
      workspace = next
      workspaceError = nil
      return true
    } catch {
      workspaceError = "Could not save Calendar settings."
      return false
    }
  }

  func commit(_ next: [PlanEvent]) -> Bool {
    guard ready else { return false }
    do {
      try file.write(next)
      events = next.sorted(by: PlanEvent.ordered)
      return true
    } catch { return false }
  }
}
private enum Mode: String, CaseIterable {
  case month = "Month", agenda = "Agenda", day = "Day", threeDays = "3-Day", week = "Week", year = "Year"

  var isTimeline: Bool { self == .day || self == .threeDays || self == .week }
  var pinsHeader: Bool { self == .agenda || self == .year || isTimeline }
}
private enum HomePanel: String, Identifiable {
  case jump, search, calendars, templates, settings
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
  @State private var panelEditor: EditItem?
  @State private var exportAll = false
  @State private var jumpDay: Date
  @State private var agendaScrollRequest = 0
  @Environment(\.colorScheme) private var scheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .body) private var dayFont: CGFloat = 13.5
  @ScaledMetric(relativeTo: .headline) private var titleFont: CGFloat = 18.0
  @ScaledMetric(relativeTo: .body) private var eventFont: CGFloat = 13.0
  @ScaledMetric(relativeTo: .caption) private var smallFont: CGFloat = 11.0
  @ScaledMetric(relativeTo: .body) private var dayRowUnit: CGFloat = 51.4

  init(book: Book) {
    self.book = book
    _day = State(initialValue: book.initialDay)
    _jumpDay = State(initialValue: book.initialDay)
  }

  private var dark: Bool { scheme == .dark }
  private var paper: Color { dark ? Color(white: 0.10) : Color(red: 0.986, green: 0.980, blue: 0.963) }
  private var agendaPaper: Color { dark ? Color(white: 0.13) : Color(red: 0.974, green: 0.966, blue: 0.941) }
  private var cardPaper: Color { dark ? Color(white: 0.15) : Color(red: 0.986, green: 0.981, blue: 0.959) }
  private var segmentPaper: Color { dark ? Color(white: 0.17) : Color(red: 0.946, green: 0.932, blue: 0.910) }
  private var rule: Color { dark ? Color.white.opacity(0.19) : Color(red: 0.85, green: 0.83, blue: 0.79) }
  private var blue: Color { Color(red: 0.19, green: 0.39, blue: 0.87) }
  private var tileFill: LinearGradient {
    LinearGradient(
      colors: [Color(red: 0.25, green: 0.44, blue: 0.84), Color(red: 0.23, green: 0.40, blue: 0.83)],
      startPoint: .topLeading, endPoint: .bottomTrailing
    )
  }
  private var fabFill: LinearGradient {
    LinearGradient(
      colors: [Color(red: 0.24, green: 0.44, blue: 0.90), blue],
      startPoint: .topLeading, endPoint: .bottomTrailing
    )
  }
  private var mutedBlue: Color { dark ? Color(red: 0.73, green: 0.83, blue: 1) : Color(red: 0.16, green: 0.32, blue: 0.62) }
  private var today: Date { book.homeToday }
  private var filtered: [PlanEvent] { book.events.filter { book.visibleKeys.contains(book.calendarKey($0)) } }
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
    .fullScreenCover(item: $editing) { item in
      Editor(item: item, book: book) { newDay in
        if mode != .agenda { day = newDay }
        editing = nil
      }
    }
    .fullScreenCover(item: $panel) { item in panelView(item) }
    .fullScreenCover(item: $detail) { item in
      EventDetail(id: item.id, onBack: { detail = nil }, book: book)
    }
    .alert("Calendar unavailable", isPresented: Binding(
      get: { book.error != nil }, set: { if !$0 { book.error = nil } })
    ) {
      Button("OK") { book.error = nil }
    } message: {
      Text(book.error ?? "")
    }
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
            calendarName: book.calendarName,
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
                  colors: [agendaPaper, dark ? Color(white: 0.12) : paper],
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
        Menu {
          Button { selectDay(adjacentDate(-1)) } label: {
            Label("Previous " + navigationUnit, systemImage: "chevron.left")
          }.disabled(adjacentDate(-1) == day)
          Button { selectDay(adjacentDate(1)) } label: {
            Label("Next " + navigationUnit, systemImage: "chevron.right")
          }.disabled(adjacentDate(1) == day)
          Button { jumpDay = day; panel = .jump } label: {
            Label("Jump to date", systemImage: "calendar")
          }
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
        }
        toolbarButton("Calendar categories", id: "calendar.layers", width: iconWidth, height: toolbarHeight) {
          panel = .calendars
        } glyph: {
          CalendarLayersGlyph()
            .stroke(style: StrokeStyle(lineWidth: 1.35, lineCap: .round, lineJoin: .round))
            .frame(width: 20, height: 20)
        }
        toolbarButton("Calendar settings", id: "calendar.about", width: iconWidth, height: toolbarHeight) {
          panel = .settings
        } glyph: {
          Image(systemName: "person.fill")
            .font(.system(size: 13, weight: .medium))
            .foregroundStyle(dark ? Color(white: 0.83) : Color(red: 0.33, green: 0.40, blue: 0.37))
            .frame(width: 24, height: 24)
            .background(
              dark ? Color(white: 0.24) : Color(red: 0.84, green: 0.87, blue: 0.82), in: Circle()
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

  private func modeButton(_ option: Mode, fills: Bool) -> some View {
    Button {
      mode = option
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
    let preferred = dayRowUnit * min(460, viewportSize.width) / 402
    // Normal-density estimate: toolbar, weekday labels, four rows of agenda,
    // and the quick-add control. Overflow remains scrollable.
    let nonWeekBudget: CGFloat = 469
    let compactLimit = (viewportSize.height - nonWeekBudget) / 6
    let rowHeight = max(44, typeSize.isAccessibilitySize ? preferred : min(preferred, compactLimit))
    let dates = Days.homeMonthDates(day, mondayFirst: book.workspace.preferences.mondayFirst)
    let groupsByDay = byDay
    let labels = Days.weekdaySymbols(mondayFirst: book.workspace.preferences.mondayFirst)
    return LazyVGrid(
      columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: 0
    ) {
      ForEach(labels.indices, id: \.self) { i in
        Text(labels[i]).font(.system(size: smallFont))
          .foregroundStyle(.secondary).frame(height: 25).accessibilityHidden(true)
      }
      ForEach(dates.indices, id: \.self) { i in
        let date = dates[i]
        let key = Days.key(date)
        let entries = groupsByDay[key, default: []]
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
      .accessibilityValue(entries.count == 1 ? "1 event" : "\(entries.count) events")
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
                VStack(spacing: 9) {
                  ForEach(entries) { event in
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
        ForEach(entries) { event in
          eventRow(event, reservesFAB: event.id == entries.last?.id && dayTitle)
        }
      }
    }.padding(.horizontal, 14).padding(.top, 14).padding(.bottom, 7)
      .frame(maxWidth: .infinity, alignment: .leading).background(agendaPaper)
  }

  private func agendaHeader(
    _ date: Date, entries: [PlanEvent], includesToday: Bool, showDuration: Bool = true
  ) -> some View {
    let isToday = includesToday && date == today
    let count = entries.count == 1 ? "1 event" : "\(entries.count) events"
    let minutes = entries.reduce(0) { $0 + $1.durationMinutes }
    let summary = showDuration && minutes > 0 ? count + " • " + duration(minutes) : count
    let title = Text(Days.display(date, "EEEEMMMMd") + (isToday ? " • Today" : ""))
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
    let detail = [book.calendarName(event), event.location ?? "", event.notes]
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
          .background(dark ? Color(white: 0.16) : Color.white, in: RoundedRectangle(cornerRadius: 8))
          .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(rule, lineWidth: 0.65).allowsHitTesting(false) }
          .shadow(color: .black.opacity(dark ? 0.10 : 0.05), radius: 1.5, y: 1)
          .padding(.vertical, 5).contentShape(Rectangle())
      }.buttonStyle(.plain).disabled(!book.ready).accessibilityIdentifier("calendar.new")
        .padding(.horizontal, 14)
    }.background(paper.ignoresSafeArea(edges: .bottom))
  }

  @ViewBuilder private func panelView(_ choice: HomePanel) -> some View {
    switch choice {
    case .jump:
      NavigationStack {
        Form {
          DatePicker("Date", selection: $jumpDay, in: Days.date("1900-01-01")!...Days.date("2100-12-31")!,
                     displayedComponents: .date)
          Button("Go to Date") { panel = nil; selectDay(jumpDay) }
        }.environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
          .navigationTitle("Jump to Date")
          .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { panel = nil } } }
      }
    case .search:
      CalendarSearch(book: book, day: day, onBack: { panel = nil })
    case .calendars:
      workspacePanel(.calendars)
    case .templates:
      workspacePanel(.templates)
    case .settings:
      workspacePanel(.settings)
    }
  }

  private func workspacePanel(_ screen: WorkspaceScreen) -> some View {
    CalendarWorkspacePanels(
      book: book, screen: screen, onBack: { panel = nil },
      onNew: { panelEditor = EditItem(id: UUID(), existing: nil, day: day) },
      onTemplate: { template in
        panelEditor = EditItem(id: UUID(), existing: nil, day: day, prototype: template.event, templateID: template.id)
      },
      onAddTemplate: { panelEditor = EditItem(id: UUID(), existing: nil, day: day, asTemplate: true) },
      onExportAll: { exportAll = true }
    )
    .fullScreenCover(item: $panelEditor) { item in Editor(item: item, book: book) { _ in panelEditor = nil } }
    .sheet(isPresented: $exportAll) { CalendarExportSheet(events: book.events, book: book) }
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
  let calendarName: (PlanEvent) -> String
  let onSelect: (Date) -> Void
  let onOpenDay: (Date) -> Void
  let onOpen: (PlanEvent) -> Void
  let onAdd: (Date, Int) -> Void

  @Environment(\.colorScheme) private var theme
  @Environment(\.dynamicTypeSize) private var textSize
  private var singleDay: Bool { dates.count == 1 }
  private var narrow: Bool { dates.count > 3 }
  private var dark: Bool { theme == .dark }
  private var paper: Color { dark ? Color(white: 0.10) : Color(red: 0.987, green: 0.981, blue: 0.965) }
  private var railPaper: Color { dark ? Color(white: 0.14) : Color(red: 0.973, green: 0.964, blue: 0.943) }
  private var rule: Color { dark ? .white.opacity(0.18) : Color(red: 0.86, green: 0.84, blue: 0.81) }
  private var selection: Color { Color(red: 0.24, green: 0.44, blue: 0.86) }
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
      Text(zoneLabel).font(.system(size: 10.5)).lineLimit(1).minimumScaleFactor(0.7)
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
      ForEach(Array(events.prefix(limit))) { event in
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
      ForEach(blocks, id: \.event.id) { block in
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
            .font(.system(size: compact ? (narrow ? 9.1 : 10.5) : 13, weight: .semibold))
            .lineLimit(compact && height >= 36 ? (narrow ? 2 : 3) : 1)
          if !short && (!compact || (!narrow && height > 40)) {
            let detail = block.event.location ?? block.event.notes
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
      .accessibilityLabel(block.event.title + ", " + time + ", " + calendarName(block.event))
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
            ForEach(entries(on: date)) { event in
              Button { onOpen(event) } label: {
                VStack(alignment: .leading, spacing: 3) {
                  Text(event.title).font(.body.weight(.semibold))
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
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .headline) private var monthFont: CGFloat = 13
  @ScaledMetric(relativeTo: .body) private var numberFont: CGFloat = 10.5
  @ScaledMetric(relativeTo: .caption) private var weekdayFont: CGFloat = 10
  @ScaledMetric(relativeTo: .body) private var dayRow: CGFloat = 16.5
  @ScaledMetric(relativeTo: .caption) private var summaryFont: CGFloat = 11
  @ScaledMetric(relativeTo: .body) private var monthGap: CGFloat = 16

  private var year: Int { Days.calendar.component(.year, from: day) }
  private var yearKey: String { String(Days.key(day).prefix(4)) + "-" }
  private var rule: Color {
    scheme == .dark ? .white.opacity(0.19) : Color(red: 0.85, green: 0.83, blue: 0.79)
  }
  private var footer: Color {
    scheme == .dark ? Color(white: 0.13) : Color(red: 0.974, green: 0.966, blue: 0.941)
  }
  private var tile: Color { Color(red: 0.23, green: 0.42, blue: 0.82) }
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
      Text("Tap a month to open grid • " + eventCount(yearEvents.count) + " in "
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
    .accessibilityValue(eventCount(monthEvents.count))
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
    return String(format: "%d:%02d %@", hour % 12 == 0 ? 12 : hour % 12, m, hour < 12 ? "AM" : "PM")
  }
}

private struct CalendarPanelStyle {
  let dark: Bool
  var paper: Color { dark ? Color(white: 0.10) : Color(red: 0.986, green: 0.980, blue: 0.963) }
  var surface: Color { dark ? Color(white: 0.13) : Color(red: 0.974, green: 0.966, blue: 0.941) }
  var rule: Color { dark ? .white.opacity(0.18) : Color(red: 0.85, green: 0.83, blue: 0.79) }
  var blue: Color { dark ? Color(red: 0.62, green: 0.74, blue: 1) : Color(red: 0.16, green: 0.32, blue: 0.62) }
  var card: some View {
    RoundedRectangle(cornerRadius: 10).fill(paper)
      .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(rule, lineWidth: 0.7) }
      .shadow(color: .black.opacity(dark ? 0.14 : 0.07), radius: 1.5, y: 1)
  }
  var line: some View { Rectangle().fill(rule).frame(height: 0.65).accessibilityHidden(true) }
  func floatingAdd(action: @escaping () -> Void) -> some View {
    Button(action: action) {
      Image(systemName: "plus").font(.system(size: 20, weight: .medium))
        .foregroundStyle(Color.white).frame(width: 44, height: 44)
        .background(Color(red: 0.19, green: 0.39, blue: 0.87), in: Circle())
        .shadow(color: Color.blue.opacity(0.27), radius: 5, y: 3)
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
        .background(dark ? Color(white: 0.15) : Color.white, in: RoundedRectangle(cornerRadius: 8))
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
  @Environment(\.colorScheme) private var scheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .title3) private var heroSize: CGFloat = 17.5
  @State private var editing: EditItem?
  @State private var deleting = false
  @State private var sharing = false
  @State private var notice: String?
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: scheme == .dark) }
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
          .accessibilityIdentifier("calendar.detail.edit")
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
    .sheet(isPresented: $sharing) {
      if let event { CalendarExportSheet(events: [event], book: book) }
    }
    .confirmationDialog("Delete this event?", isPresented: $deleting, titleVisibility: .visible) {
      Button("Delete", role: .destructive) {
        if book.commit(book.events.filter { $0.id != id }) { onBack() }
        else { notice = "Could not delete the event. Try again." }
      }
      Button("Keep event", role: .cancel) {}
    }
    .alert("Calendar", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
      Button("OK") { notice = nil }
    } message: { Text(notice ?? "") }
  }

  private func details(_ event: PlanEvent) -> some View {
    let date = Days.date(event.day) ?? Days.today
    let title = book.calendarName(event)
    return VStack(alignment: .leading, spacing: 10) {
      VStack(alignment: .leading, spacing: 7) {
        // Keep the design's single line when it fits; longer titles and Dynamic Type still wrap.
        Text(event.title).font(.system(size: heroSize, weight: .semibold))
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
        Text(book.timeRange(event)).font(.title3.weight(.semibold))
        if event.durationMinutes > 0 {
          Text(CalendarText.duration(event.durationMinutes)).font(.subheadline).foregroundStyle(.secondary)
        }
        Text("Local wall time • " + TimeZone.current.identifier).font(.caption).foregroundStyle(.secondary)
      }
      if event.location?.isEmpty == false || event.url?.isEmpty == false {
        info("mappin.and.ellipse", event.location?.isEmpty == false ? (event.location ?? "Location") : "Link") {
          if let url = event.url, !url.isEmpty, let address = URL(string: url) {
            Link(url, destination: address).font(.subheadline).foregroundStyle(ui.blue)
              .tint(ui.blue).fixedSize(horizontal: false, vertical: true)
          }
        }
      }
      info("note.text", "Notes") {
        Text(event.notes.isEmpty ? "No notes" : event.notes).font(.subheadline)
          .foregroundStyle(event.notes.isEmpty ? Color.secondary : Color.primary)
          .textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
      }
      info("repeat", "Repeat") { Text("Does not repeat").font(.subheadline).foregroundStyle(.secondary) }
      info("bell", "Alerts") {
        Text("This event does not schedule notifications.").font(.subheadline).foregroundStyle(.secondary)
      }
      info("calendar.circle", "Calendar: " + title) {
        Text("Saved locally in this app").font(.subheadline).foregroundStyle(.secondary)
      }
      HStack(spacing: 8) {
        Button("Delete Event", role: .destructive) { deleting = true }
          .accessibilityIdentifier("calendar.detail.delete")
        Button("Duplicate") {
          editing = EditItem(id: UUID(), existing: nil, day: date, prototype: event)
        }.accessibilityIdentifier("calendar.detail.duplicate")
        Button("Template") {
          var next = book.workspace
          next.templates.append(CalendarTemplate(event: event))
          notice = book.commitWorkspace(next) ? "Template saved." : "Could not save the template."
        }.accessibilityIdentifier("calendar.detail.template")
      }.buttonStyle(.bordered).tint(ui.blue).controlSize(.small)
    }.padding(14)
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
  @Environment(\.dismiss) private var dismiss
  @State private var includeNotes = false
  @State private var includeDetails = false
  @State private var exporting = false
  @State private var document: EventCalendarDocument?
  @State private var status: String?

  private var hasNotes: Bool { events.contains { !$0.notes.isEmpty } }
  private var hasDetails: Bool { events.contains { $0.location?.isEmpty == false || $0.url?.isEmpty == false } }

  var body: some View {
    NavigationStack {
      Form {
        Section("Export saved events") {
          let label = events.count == 1 ? (events.first?.title ?? "") : "\(events.count) saved events"
          Text(label).accessibilityIdentifier("calendar.export.preview")
          Text("The file includes saved titles, dates, times, event IDs and export time. Unsaved edits are never included.")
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
          Button("Save .ics file") { save() }.disabled(events.isEmpty).accessibilityIdentifier("calendar.export")
          if let status { Text(status).font(.footnote) }
        }
      }.navigationTitle("Export .ics").navigationBarTitleDisplayMode(.inline)
        .toolbar {
          ToolbarItem(placement: .cancellationAction) {
            Button("Cancel") { dismiss() }.accessibilityIdentifier("calendar.export.cancel")
          }
        }
    }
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

  init(item: EditItem, book: Book, finish: @escaping (Date) -> Void) {
    self.item = item; self.book = book; self.finish = finish
    let seed = item.existing ?? item.prototype
    _title = State(initialValue: seed?.title ?? "")
    _notes = State(initialValue: seed?.notes ?? "")
    _location = State(initialValue: seed?.location ?? "")
    _url = State(initialValue: seed?.url ?? "")
    _calendarKey = State(initialValue: seed.map { book.calendarKey($0) } ?? book.workspace.preferences.calendarKey)
    _date = State(initialValue: item.day)
    _allDay = State(initialValue: seed?.start == nil && item.suggestedStart == nil)
    let minute = seed?.start ?? item.suggestedStart ?? 540
    _start = State(initialValue: Date(timeIntervalSince1970: Double(minute * 60)))
    _end = State(initialValue: Date(timeIntervalSince1970: Double((seed?.end ?? min(1439, minute + book.workspace.preferences.duration)) * 60)))
  }

  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: scheme == .dark) }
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
              .font(.title3.weight(.semibold)).accessibilityIdentifier("calendar.title")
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
              if !url.isEmpty {
                Text(url).font(.caption).foregroundStyle(ui.blue).lineLimit(1)
              }
            }
          }
          inputCard("repeat") {
            VStack(alignment: .leading, spacing: 4) {
              Text("Repeat").font(.subheadline.weight(.semibold))
              Text("Does not repeat").font(.caption).foregroundStyle(.secondary)
            }
          }
          inputCard("bell") {
            VStack(alignment: .leading, spacing: 4) {
              Text("Alerts").font(.subheadline.weight(.semibold))
              Text("Local notifications are not scheduled.").font(.caption).foregroundStyle(.secondary)
            }
          }
          inputCard("note.text") {
            TextField("Optional notes", text: $notes, axis: .vertical)
              .focused($focusedInput, equals: .notes)
              .lineLimit(2...8).accessibilityIdentifier("calendar.notes")
          }
          DisclosureGroup(isExpanded: $options) {
            TextField("https://example.com", text: $url)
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
      Text("Local wall time • " + TimeZone.current.identifier)
        .font(.caption).foregroundStyle(.secondary)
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
      if !item.asTemplate { editorDatePicker(allDay ? "Date" : "Starts") }
      if !allDay {
        editorTimePicker("Start time", at: $start, id: "start")
        ui.line
        editorTimePicker("End time", at: $end, id: "end")
      }
    }
  }

  private func editorDatePicker(_ label: String) -> some View {
    DatePicker(label, selection: $date,
               in: Days.date("1900-01-01")!...Days.date("2100-12-31")!, displayedComponents: .date)
      .font(.subheadline).accessibilityIdentifier("calendar.editor.date")
  }

  private func editorTimePicker(_ label: String, at value: Binding<Date>, id: String) -> some View {
    DatePicker(label, selection: value, displayedComponents: .hourAndMinute)
      .font(.subheadline).accessibilityIdentifier("calendar.editor." + id)
  }

  private func inputCard<Content: View>(_ symbol: String, @ViewBuilder content: () -> Content) -> some View {
    HStack(alignment: .top, spacing: 10) {
      Image(systemName: symbol).foregroundStyle(.secondary).frame(width: 19).accessibilityHidden(true)
      content().frame(maxWidth: .infinity, alignment: .leading)
    }.padding(11).background(ui.card)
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
    do {
      let event = try PlanEvent(id: item.id, title: clean(title), day: Days.key(date),
        start: allDay ? nil : minute(start), end: allDay ? nil : minute(end), notes: clean(notes),
        category: accent == .general ? nil : accent, calendarID: UUID(uuidString: calendarKey),
        location: clean(location).isEmpty ? nil : clean(location), url: clean(url).isEmpty ? nil : clean(url)).checked()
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
      finish(date)
    } catch { warning = error.localizedDescription }
  }
}

private enum SearchWindow: String, CaseIterable { case any = "Any time", upcoming = "Upcoming", past = "Past" }

@MainActor
private struct CalendarSearch: View {
  @ObservedObject var book: Book
  let day: Date
  let onBack: () -> Void
  @Environment(\.colorScheme) private var scheme
  @State private var query = ""
  @FocusState private var queryFocused: Bool
  @State private var key: String?
  @State private var when: SearchWindow = .any
  @State private var hasLocation = false
  @State private var selected: PlanEvent?
  @State private var creating: EditItem?
  private var ui: CalendarPanelStyle { CalendarPanelStyle(dark: scheme == .dark) }
  private var term: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
  private var matching: [PlanEvent] {
    let words = term.split(whereSeparator: \.isWhitespace).map(String.init)
    return book.events.filter { event in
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
          let finished: (PlanEvent) -> Bool = { $0.day < today || ($0.day == today && ($0.end ?? 1440) <= minute) }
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
    .fullScreenCover(item: $selected) { event in EventDetail(id: event.id, onBack: { selected = nil }, book: book) }
    .fullScreenCover(item: $creating) { item in Editor(item: item, book: book) { _ in creating = nil } }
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
          Menu {
            Button("All Calendars") { key = nil }
            ForEach(book.calendarChoices) { choice in Button(choice.name) { key = choice.id } }
          } label: {
            Label(book.calendarChoices.first { $0.id == key }?.name ?? "All Calendars", systemImage: "chevron.down")
              .font(.caption).padding(7).background(ui.card)
          }.accessibilityIdentifier("calendar.search.calendar")
          Menu {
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
      ForEach(list) { event in
        Button { selected = event } label: {
          VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .top) {
              Text(Days.display(Days.date(event.day) ?? day, "EEEEMMMdyyyy") + " • " + book.timeRange(event))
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
  case calendars, templates, settings

  var title: String {
    switch self {
    case .calendars: return "Calendars & Focus Sets"
    case .templates: return "Event Templates"
    case .settings: return "Settings"
    }
  }
  var quickAction: String {
    switch self {
    case .calendars: return "Add new calendar…"
    case .templates: return "Add new event template…"
    case .settings: return "Quick add event…"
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
  let onNew: () -> Void
  let onTemplate: (CalendarTemplate) -> Void
  let onAddTemplate: () -> Void
  let onExportAll: () -> Void

  @State private var draft: WorkspaceEditorDraft?
  @State private var managesFocus = false
  @State private var query = ""
  @State private var templateFilter: WorkspaceTemplateFilter = .all
  @State private var error: String?
  @State private var pendingTemplateDeletion: CalendarTemplate?
  @State private var pendingFocusDeletion: CalendarFocusSet?
  @Environment(\.colorScheme) private var scheme
  @Environment(\.dynamicTypeSize) private var typeSize
  @ScaledMetric(relativeTo: .body) private var mainFont: CGFloat = 13
  @ScaledMetric(relativeTo: .footnote) private var secondaryFont: CGFloat = 10.8
  @ScaledMetric(relativeTo: .headline) private var titleFont: CGFloat = 18

  private var dark: Bool { scheme == .dark }
  private var blue: Color { dark ? Color(red: 0.47, green: 0.67, blue: 1) : Color(red: 0.17, green: 0.36, blue: 0.82) }
  private var fabBlue: Color { Color(red: 0.17, green: 0.36, blue: 0.84) }
  private var paper: Color { dark ? Color(white: 0.105) : Color(red: 0.985, green: 0.980, blue: 0.956) }
  private var page: Color { dark ? Color(white: 0.13) : Color(red: 0.966, green: 0.955, blue: 0.931) }
  private var rule: Color { dark ? Color.white.opacity(0.17) : Color(red: 0.86, green: 0.84, blue: 0.81) }
  private var selectedFill: Color { dark ? blue.opacity(0.14) : Color(red: 0.91, green: 0.94, blue: 0.985) }
  private var focusSets: [CalendarFocusSet] { book.workspace.focusSets }
  private var calendars: [LocalCalendarChoice] { book.calendarChoices }
  private var displayedKeys: Set<String> { Set(calendars.map(\.id)) }
  private var shownKeys: Set<String> { book.visibleKeys.intersection(displayedKeys) }
  private var compact: Bool { typeSize < .xxLarge }
  private var workspaceBarHeight: CGFloat { compact ? 34 : 44 }
  private var mutedText: Color {
    dark ? Color(white: 0.72) : Color(red: 0.36, green: 0.35, blue: 0.33)
  }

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
                LinearGradient(colors: [Color(red: 0.26, green: 0.46, blue: 0.91), fabBlue],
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
    .sheet(item: $draft) { draft in
      WorkspaceDraftEditor(draft: draft, calendars: calendars, onSave: saveDraft)
        .presentationDragIndicator(.visible)
    }
    .alert("Could not save", isPresented: Binding(
      get: { error != nil }, set: { if !$0 { error = nil } })
    ) { Button("OK") { error = nil } } message: { Text(error ?? "") }
    .confirmationDialog("Delete template?", isPresented: Binding(
      get: { pendingTemplateDeletion != nil }, set: { if !$0 { pendingTemplateDeletion = nil } }
    ), titleVisibility: .visible, presenting: pendingTemplateDeletion) { template in
      Button("Delete Template", role: .destructive) { deleteTemplate(template) }
      Button("Cancel", role: .cancel) {}
    } message: { _ in Text("Saved events created from this template will remain.") }
    .confirmationDialog("Delete focus set?", isPresented: Binding(
      get: { pendingFocusDeletion != nil }, set: { if !$0 { pendingFocusDeletion = nil } }
    ), titleVisibility: .visible, presenting: pendingFocusDeletion) { set in
      Button("Delete Focus Set", role: .destructive) { deleteFocus(set) }
      Button("Cancel", role: .cancel) {}
    } message: { _ in Text("Your calendars and events will remain.") }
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
        Button(action: newCalendar) {
          Label("Add", systemImage: "plus").font(.system(size: mainFont))
            .frame(minHeight: workspaceBarHeight).contentShape(Rectangle().inset(by: -4))
        }.buttonStyle(.plain).foregroundStyle(blue).accessibilityIdentifier("calendar.calendar.add")
      case .templates:
        Button(action: onAddTemplate) {
          Label("Create", systemImage: "plus").font(.system(size: mainFont))
            .frame(minHeight: workspaceBarHeight).contentShape(Rectangle().inset(by: -4))
        }.buttonStyle(.plain).foregroundStyle(blue).accessibilityIdentifier("calendar.template.add")
      case .settings: EmptyView()
      }
      if !typeSize.isAccessibilitySize {
        Image(systemName: "person.crop.circle.fill")
          .resizable().scaledToFit().frame(width: 24, height: 24)
          .foregroundStyle(.secondary)
          .accessibilityHidden(true)
      }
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
      .background(dark ? Color(white: 0.15) : Color.white, in: RoundedRectangle(cornerRadius: 9))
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
    case .calendars: newCalendar()
    case .templates: onAddTemplate()
    case .settings: onNew()
    }
  }

  private func card<Content: View>(selected: Bool = false, @ViewBuilder content: () -> Content) -> some View {
    content()
      .frame(maxWidth: .infinity, alignment: .leading)
      .background(selected ? selectedFill : paper, in: RoundedRectangle(cornerRadius: 10))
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
          Menu {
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
      .background(dark ? Color(white: 0.15) : Color.white, in: RoundedRectangle(cornerRadius: 9))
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
          Menu {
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
        settingChoice("Default Event Duration", value: durationText(book.workspace.preferences.duration),
          id: "calendar.settings.duration") {
          ForEach([15, 30, 45, 60, 90, 120], id: \.self) { minute in
            Button(durationText(minute)) { updatePreference(\.duration, minute) }
          }
        }
        divider
        settingRow("Time Zone", value: deviceZone, actionable: false)
      }
      settingsGroup("Appearance") {
        let names = ["system": "System", "light": "Light (Cream)", "dark": "Dark"]
        settingChoice("Theme", value: names[book.workspace.preferences.theme] ?? "System",
          id: "calendar.settings.theme") {
          ForEach(["system", "light", "dark"], id: \.self) { key in
            Button(names[key] ?? key) { updatePreference(\.theme, key) }
          }
        }
        divider
        settingRow("Event Typography", value: "System text size", actionable: false)
        divider
        settingRow("Month Grid Style", value: "Category markers", actionable: false)
        divider
        settingRow("Color Palette", value: "Cobalt & Soft Tones", actionable: false)
      }
      settingsGroup("Defaults & Notifications") {
        let current = calendars.first { $0.id == book.workspace.preferences.calendarKey }
        settingChoice("Default Calendar", value: current?.name ?? "General",
          id: "calendar.settings.default-calendar") {
          ForEach(calendars, id: \.id) { choice in
            Button(choice.name) { updatePreference(\.calendarKey, choice.id) }
          }
        }
        divider
        settingRow("Event Alerts", value: "Not scheduled", actionable: false)
        divider
        settingRow("Device Notifications", value: "Not integrated", actionable: false)
      }
      settingsGroup("Local Data & Privacy") {
        settingRow("Local Storage", value: "On this device", actionable: false)
        divider
        Button(action: onExportAll) {
          settingRow("Export All Data (.ics)", value: "\(book.events.count) events", actionable: true)
            .contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityIdentifier("calendar.settings.export")
        divider
        settingRow("Backup & Restore", value: "No in-app backup", actionable: false)
      }
      settingsGroup("About") {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        settingRow("Grapsee Calendar", value: version.map { "Version " + $0 } ?? "Local app", actionable: false)
        divider
        settingRow("Local data", value: "No Grapsee sync", actionable: false)
      }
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
    _ title: String, value: String, id: String, @ViewBuilder choices: () -> Content
  ) -> some View {
    Menu(content: choices) {
      settingRow(title, value: value, actionable: true)
    }.buttonStyle(.plain)
      .accessibilityLabel(title)
      .accessibilityValue(value)
      .accessibilityIdentifier(id)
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
  @Environment(\.dismiss) private var dismiss
  @State private var error: String?

  var body: some View {
    NavigationStack {
      Form {
        Section("Name") {
          TextField(draft.kind == .calendar ? "Calendar name" : "Focus set name", text: $draft.name)
            .accessibilityIdentifier("calendar.workspace.name")
        }
        switch draft.kind {
        case .calendar:
          if draft.existingID == nil {
            Section("Color") {
              Picker("Accent", selection: $draft.accent) {
                ForEach(CalendarCategory.allCases, id: \.self) { category in
                  Label(workspaceCategoryName(category), systemImage: "circle.fill")
                    .foregroundStyle(workspaceColor(category)).tag(category)
                }
              }
            }
          }
        case .focus:
          Section("Calendars") {
            ForEach(calendars, id: \.id) { choice in
              Toggle(isOn: Binding(
                get: { draft.keys.contains(choice.id) },
                set: { selected in
                  if selected { draft.keys.insert(choice.id) } else { draft.keys.remove(choice.id) }
                }
              )) {
                Label(choice.name, systemImage: "circle.fill")
                  .foregroundStyle(workspaceColor(choice.accent))
              }
              .accessibilityIdentifier("calendar.focus.edit." + choice.id)
            }
          }
        }
        if let error { Text(error).font(.footnote).foregroundStyle(.red) }
      }
      .navigationTitle(draft.title)
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button("Cancel") { dismiss() }.accessibilityIdentifier("calendar.workspace.cancel")
        }
        ToolbarItem(placement: .confirmationAction) {
          Button("Save") {
            if let issue = onSave(draft) { error = issue } else { dismiss() }
          }.accessibilityIdentifier("calendar.workspace.save")
        }
      }
    }
  }
}
