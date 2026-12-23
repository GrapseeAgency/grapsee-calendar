import SwiftUI
import UniformTypeIdentifiers

@main
@MainActor
struct GrapseeCalendarApp: App {
  @StateObject private var book = Book()
  var body: some Scene { WindowGroup { CalendarHome(book: book) } }
}
@MainActor final class Book: ObservableObject {
  @Published private(set) var events: [PlanEvent] = []
  @Published private(set) var ready = false
  @Published var error: String?

  let initialDay: Date
  private let file: EventFile
  private let fixtureDay: Date?
  let timetableMinute: Int?
  private let previewEntries: [PlanEvent]
  var homeToday: Date { fixtureDay ?? Days.today }
  init() {
    let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    var folder = support.appendingPathComponent("GrapseeCalendar", isDirectory: true)
    var day: Date?
    var fixedMinute: Int?
    var preview: [PlanEvent] = []
    #if DEBUG && targetEnvironment(simulator)
      if let raw = ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"] {
        guard let fixture = UUID(uuidString: raw) else {
          preconditionFailure("Calendar UI fixture requires a UUID")
        }
        folder = support.appendingPathComponent("GrapseeCalendarUITests", isDirectory: true)
          .appendingPathComponent(fixture.uuidString, isDirectory: true)
        if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_TIMETABLE_PREVIEW"] == "1" {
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
  }
  func open() {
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
  case jump, search, calendars, about
  var id: String { rawValue }
}
private struct EditItem: Identifiable {
  let id: UUID
  let existing: PlanEvent?
  let day: Date
  var suggestedStart: Int? = nil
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
  @State private var panel: HomePanel?
  @State private var query = ""
  @State private var jumpDay: Date
  @State private var agendaScrollRequest = 0
  @State private var visible = Set(CalendarCategory.allCases)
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
  private var filtered: [PlanEvent] { book.events.filter { visible.contains($0.displayCategory) } }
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
      let offset = Days.calendar.component(.weekday, from: day) - 1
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
    .sheet(item: $editing) { item in
      Editor(item: item, book: book) { newDay in
        if mode != .agenda { day = newDay }
        editing = nil
      }
    }
    .sheet(item: $panel) { item in panelView(item) }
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
            onSelect: { date in day = date },
            onOpenDay: { date in selectDay(date); mode = .day },
            onOpen: editEvent,
            onAdd: addTimedEvent
          ).id(mode)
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
          query = ""; panel = .search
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
        toolbarButton("About this calendar", id: "calendar.about", width: iconWidth, height: toolbarHeight) {
          panel = .about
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
      CalendarYearOverview(day: day, events: filtered) { date in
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
    let dates = Days.homeMonthDates(day)
    let groupsByDay = byDay
    let labels = Days.calendar.veryShortStandaloneWeekdaySymbols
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
    let detail = event.displayCategory.title + (event.notes.isEmpty ? "" : " • " + event.notes)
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

  private func panelView(_ choice: HomePanel) -> some View {
    NavigationStack {
      Group {
        switch choice {
        case .jump:
          Form {
            DatePicker("Date", selection: $jumpDay, in: Days.date("1900-01-01")!...Days.date("2100-12-31")!,
                       displayedComponents: .date)
            Button("Go to Date") { panel = nil; selectDay(jumpDay) }
          }.environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
            .navigationTitle("Jump to Date")
        case .search:
          searchPanel.navigationTitle("Search")
        case .calendars:
          Form {
            Section("Show events in these categories") {
              ForEach(CalendarCategory.allCases, id: \.self) { category in
                let shown = visible.contains(category)
                Button {
                  if shown { visible.remove(category) } else { visible.insert(category) }
                } label: {
                  HStack {
                    Label(category.title, systemImage: "circle.fill").symbolRenderingMode(.palette)
                      .foregroundStyle(category.accent, Color.primary)
                    Spacer()
                    Image(systemName: shown ? "checkmark.circle.fill" : "circle")
                      .foregroundStyle(shown ? blue : Color.secondary)
                      .accessibilityHidden(true)
                  }
                  .frame(minHeight: 44)
                  .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(category.title)
                .accessibilityValue(shown ? "Shown" : "Hidden")
                .accessibilityIdentifier("calendar.category." + category.rawValue)
              }
            }
          }.navigationTitle("Calendars")
        case .about:
          List {
            Label("Grapsee Calendar", systemImage: "calendar")
            Text("Events are stored in this app and do not sync to Grapsee.")
            Text("No Grapsee account is required.")
          }.navigationTitle("About")
        }
      }
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button("Done") { panel = nil }.accessibilityIdentifier("calendar.panel.done")
        }
      }
    }
  }

  private var searchPanel: some View {
    let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
    let matches = term.isEmpty ? [] : book.events.filter {
      $0.title.localizedCaseInsensitiveContains(term) || $0.notes.localizedCaseInsensitiveContains(term)
    }
    return List {
      TextField("Find an event", text: $query)
        .textInputAutocapitalization(.never).accessibilityIdentifier("calendar.search.query")
      if term.isEmpty || matches.isEmpty {
        Text(term.isEmpty ? "Search event titles and notes." : "No matching events").foregroundStyle(.secondary)
      } else {
        ForEach(matches) { event in
          Button {
            visible.insert(event.displayCategory)
            panel = nil
            if let date = Days.date(event.day) {
              if mode != .agenda { mode = .month }
              selectDay(date)
            }
          } label: {
            VStack(alignment: .leading, spacing: 3) {
              Text(event.title).font(.headline)
              if let date = Days.date(event.day) {
                Text(Days.display(date, "EEEEMMMMdyyyy")).font(.subheadline).foregroundStyle(.secondary)
              }
            }
          }.accessibilityIdentifier("calendar.search.result")
        }
      }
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
    guard let eventDate = Days.date(event.day) else { return }
    editing = EditItem(id: event.id, existing: event, day: eventDate)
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
    String(format: "%02d:%02d", minute / 60, minute % 60)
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
                Text(event.displayCategory.title).font(.system(size: 10.5)).foregroundStyle(.secondary)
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
        }.buttonStyle(.plain).accessibilityLabel(event.title + ", All day, " + event.displayCategory.title)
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
          .frame(width: axis - 7, alignment: .trailing)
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
            Text(compact ? (category.title) : time + (block.event.notes.isEmpty ? "" : " • " + block.event.notes))
              .font(.system(size: compact ? 9.2 : 10.7))
              .foregroundStyle(.secondary).lineLimit(1)
          }
        }.frame(maxWidth: .infinity, alignment: .topLeading)
        if !compact {
          Text(category.title).font(.system(size: 9.5, weight: .semibold)).foregroundStyle(ink(category))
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
      .accessibilityLabel(block.event.title + ", " + time + ", " + category.title)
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
  private func clock(_ minute: Int) -> String { String(format: "%02d:%02d", minute / 60, minute % 60) }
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
      LazyVGrid(columns: monthColumns, spacing: 17) {
        ForEach(months, id: \.self) { month in
          monthButton(
            month, monthEvents: eventsByMonth[Days.monthKey(month), default: []]
          )
        }
      }
      .padding(.horizontal, 16)
      .padding(.top, 15)
      .padding(.bottom, 16)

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
    .accessibilityIdentifier("calendar.year")
  }

  private func eventCount(_ count: Int) -> String {
    count == 1 ? "1 event" : "\(count.formatted()) events"
  }

  private func monthButton(_ month: Date, monthEvents: [PlanEvent]) -> some View {
    let key = Days.monthKey(month)
    let monthNumber = Days.calendar.component(.month, from: month)
    let cells = Days.homeMonthDates(month)
    // Repeated last row belongs to the following month; don't add a blank week.
    let last = cells.lastIndex { Days.monthKey($0) == key }
    let size = last.map { ($0 / 7 + 1) * 7 } ?? 0
    let shown = Array(cells.prefix(size))
    let markers = Dictionary(grouping: monthEvents, by: \.day)
    let weekdays = Days.calendar.veryShortStandaloneWeekdaySymbols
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
private struct Editor: View {
  let item: EditItem
  @ObservedObject var book: Book
  let finish: (Date) -> Void
  @Environment(\.dismiss) private var dismiss
  @State private var title: String
  @State private var notes: String
  @State private var category: CalendarCategory
  @State private var date: Date
  @State private var allDay: Bool
  @State private var start: Date
  @State private var end: Date
  @State private var confirm = false
  @State private var warning: String?
  @State private var exporting = false
  @State private var includeExportNotes = false
  @State private var exportDocument: EventCalendarDocument?
  @State private var exportStatus: String?
  init(item: EditItem, book: Book, finish: @escaping (Date) -> Void) {
    self.item = item
    self.book = book
    self.finish = finish
    _title = State(initialValue: item.existing?.title ?? "")
    _notes = State(initialValue: item.existing?.notes ?? "")
    _category = State(initialValue: item.existing?.displayCategory ?? .general)
    _date = State(initialValue: item.day)
    _allDay = State(initialValue: item.existing?.start == nil && item.suggestedStart == nil)
    let start = item.existing?.start ?? item.suggestedStart ?? 540
    let end = item.existing?.end ?? min(1439, start + 60)
    _start = State(initialValue: Date(timeIntervalSince1970: Double(start * 60)))
    _end = State(initialValue: Date(timeIntervalSince1970: Double(end * 60)))
  }
  private func minute(_ d: Date) -> Int {
    Days.calendar.component(.hour, from: d) * 60 + Days.calendar.component(.minute, from: d)
  }
  var body: some View {
    NavigationStack {
      Form {
        Section("Event") {
          TextField("Title", text: $title).accessibilityIdentifier("calendar.title")
          DatePicker(
            "Date", selection: $date, in: Days.date("1900-01-01")!...Days.date("2100-12-31")!,
            displayedComponents: .date)
          Picker("Category", selection: $category) {
            ForEach(CalendarCategory.allCases, id: \.self) { item in Text(item.title).tag(item) }
          }.accessibilityIdentifier("calendar.editor.category")
          Toggle("All day", isOn: $allDay).accessibilityIdentifier("calendar.editor.all-day")
          if !allDay {
            DatePicker("Starts", selection: $start, displayedComponents: .hourAndMinute)
            DatePicker("Ends", selection: $end, displayedComponents: .hourAndMinute)
          }
        }
        Section("Notes") {
          TextField("Optional notes", text: $notes, axis: .vertical).lineLimit(2...8)
            .accessibilityIdentifier("calendar.notes")
        }
        if let warning {
          Section { Text(warning).foregroundStyle(.red).accessibilityIdentifier("calendar.error") }
        }
        if let saved = item.existing {
          Section("Export saved event") {
            let dateLabel = Days.display(item.day, "EEEE MMMM d yyyy")
            let timeLabel = saved.start.map { Days.clock($0) + " – " + Days.clock(saved.end!) } ?? "All day"
            Text(saved.title + " • " + dateLabel + " • " + timeLabel)
              .accessibilityIdentifier("calendar.export.preview")
            Text(
              "The file includes this saved title, date, time (if set), local event ID and export time. "
              + "Unsaved edits are never included."
            ).font(.footnote).foregroundStyle(.secondary)
            if !saved.notes.isEmpty {
              Button {
                includeExportNotes.toggle()
              } label: {
                Label(
                  includeExportNotes ? "Leave saved notes out" : "Include saved notes",
                  systemImage: includeExportNotes ? "checkmark.square.fill" : "square"
                ).frame(maxWidth: .infinity, alignment: .leading)
                  .contentShape(Rectangle())
              }.buttonStyle(.plain)
                .accessibilityValue(includeExportNotes ? "Included" : "Not included")
                .accessibilityIdentifier("calendar.export.notes")
            }
            Text(
              saved.notes.isEmpty ? "This event has no saved notes."
                : includeExportNotes ? "The full saved notes will be included in this file."
                : "Saved notes are not included."
            ).font(.footnote).foregroundStyle(.secondary)
              .accessibilityIdentifier("calendar.export.disclosure")
            Button("Save .ics file") {
              exportStatus = nil
              let exportNotes = !saved.notes.isEmpty && includeExportNotes
              includeExportNotes = false
              do {
                let bytes = try CalendarExport.bytes(saved, includeNotes: exportNotes)
                exportDocument = EventCalendarDocument(bytes: bytes)
                exporting = true
              } catch {
                exportStatus = "Could not prepare the saved event for export."
              }
            }.accessibilityIdentifier("calendar.export")
            if let exportStatus { Text(exportStatus).font(.footnote) }
          }
          Section {
            Button("Delete event", role: .destructive) { confirm = true }
              .accessibilityIdentifier("calendar.delete.request")
          }
        }
      }.navigationTitle(item.existing == nil ? "New event" : "Edit event")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
          ToolbarItem(placement: .cancellationAction) {
            Button("Cancel") { dismiss() }.accessibilityIdentifier("calendar.cancel")
          }
          ToolbarItem(placement: .confirmationAction) {
            Button("Save") { save() }.accessibilityIdentifier("calendar.save")
          }
        }
        .confirmationDialog("Delete this event?", isPresented: $confirm, titleVisibility: .visible)
      {
        Button("Delete", role: .destructive) {
          if book.commit(book.events.filter { $0.id != item.id }) {
            dismiss()
          } else {
            warning = "Could not delete the event. Try again."
          }
        }
        Button("Keep event", role: .cancel) {}
      }
    }
    .fileExporter(
      isPresented: $exporting, document: exportDocument,
      contentType: EventCalendarDocument.contentType, defaultFilename: "grapsee-event.ics"
    ) { result in
      exportDocument = nil
      switch result {
      case .success: exportStatus = "Event file saved."
      case .failure: exportStatus = "Could not write the event file. Choose another location and try again."
      }
    }
    .environment(\.calendar, Days.calendar).environment(\.timeZone, Days.utc)
  }
  private func save() {
    do {
      let e = try PlanEvent(
        id: item.id, title: title.trimmingCharacters(in: .whitespacesAndNewlines),
        day: Days.key(date), start: allDay ? nil : minute(start), end: allDay ? nil : minute(end),
        notes: notes.trimmingCharacters(in: .whitespacesAndNewlines),
        category: category == .general ? nil : category
      ).checked()
      if book.commit(book.events.filter { $0.id != item.id } + [e]) {
        finish(Days.date(e.day)!)
      } else {
        warning = "Could not save the event. Try again."
      }
    } catch { warning = error.localizedDescription }
  }
}
