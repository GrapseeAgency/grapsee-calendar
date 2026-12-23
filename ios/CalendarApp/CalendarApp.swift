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
  private let previewEntries: [PlanEvent]
  var homeToday: Date { fixtureDay ?? Days.today }
  init() {
    let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    var folder = support.appendingPathComponent("GrapseeCalendar", isDirectory: true)
    var day: Date?
    var preview: [PlanEvent] = []
    #if DEBUG && targetEnvironment(simulator)
      if let raw = ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"] {
        guard let fixture = UUID(uuidString: raw) else {
          preconditionFailure("Calendar UI fixture requires a UUID")
        }
        folder = support.appendingPathComponent("GrapseeCalendarUITests", isDirectory: true)
          .appendingPathComponent(fixture.uuidString, isDirectory: true)
        if ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_AGENDA_PREVIEW"] == "1" {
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
    private static func referenceFixture(agenda: Bool = false) -> [PlanEvent] {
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
        return events + [
          entry(5, "Earlier sample plan", "", "2027-01-11", 540, 570, .general),
          entry(6, "Weekly Build Review", "Call / Project Notes", "2027-01-13", 540, 600, .work),
          entry(7, "Afternoon Reading", "Library nook", "2027-01-13", 840, 900, .personal),
          entry(8, "Project Welcome Session", "Video call", "2027-01-14", 660, 720, .work),
          entry(9, "Planning Debrief", "Team space", "2027-01-15", 630, 690, .work),
          entry(10, "Evening Music & Puzzles", "Neighborhood Café", "2027-01-15", 1110, 1260, .personal),
        ]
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
}
private enum HomePanel: String, Identifiable {
  case jump, search, calendars, about
  var id: String { rawValue }
}
private struct EditItem: Identifiable {
  let id: UUID
  let existing: PlanEvent?
  let day: Date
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
  private var toolbarTitle: String { mode == .agenda ? "Agenda" : Days.display(day, "MMMMyyyy") }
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
      if mode == .agenda {
        header(viewportWidth: viewportSize.width)
        separator
      }
      ScrollViewReader { proxy in
        ScrollView {
          if mode == .agenda {
            agendaTimeline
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
          } else {
            agendaPaper
          }
        }
        .onChange(of: agendaScrollRequest) { _ in
          if mode == .agenda { proxy.scrollTo(Self.agendaTop, anchor: .top) }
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
          Button { selectDay(Days.stepMonth(day, -1)) } label: {
            Label("Previous month", systemImage: "chevron.left")
          }.disabled(monthKey == "1900-01")
          Button { selectDay(Days.stepMonth(day, 1)) } label: {
            Label("Next month", systemImage: "chevron.right")
          }.disabled(monthKey == "2100-12")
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
    case .day:
      periodAgenda(title: "Day", dates: [day])
    case .threeDays:
      let dates = Days.consecutive(from: day, count: 3)
      periodAgenda(title: "Three days", dates: dates)
    case .week:
      let weekdayOffset = Days.calendar.component(.weekday, from: day) - 1
      let weekStart = Days.calendar.date(byAdding: .day, value: -weekdayOffset, to: day) ?? day
      periodAgenda(title: "Week", dates: Days.consecutive(from: weekStart, count: 7))
    case .year:
      yearPicker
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

  private func periodAgenda(title: String, dates: [Date]) -> some View {
    VStack(alignment: .leading, spacing: 7) {
      HStack {
        Button { stepPeriod(-1) } label: { Image(systemName: "chevron.left").frame(width: 44, height: 44) }
          .accessibilityLabel("Previous period")
        Spacer()
        Text(title).font(.headline)
          .accessibilityAddTraits(.isHeader)
        Spacer()
        Button { stepPeriod(1) } label: { Image(systemName: "chevron.right").frame(width: 44, height: 44) }
          .accessibilityLabel("Next period")
      }.buttonStyle(.plain).padding(.horizontal, 13)
      if dates.isEmpty {
        agendaSection(day, entries: [], dayTitle: false)
      } else {
        ForEach(dates, id: \.self) { date in
          agendaSection(date, entries: byDay[Days.key(date)] ?? [], dayTitle: true)
        }
      }
    }
  }

  private var yearPicker: some View {
    let year = Days.calendar.component(.year, from: day)
    return VStack(spacing: 8) {
      HStack {
        Button { day = Days.stepMonth(day, -12) } label: { Image(systemName: "chevron.left").frame(width: 44, height: 44) }
          .accessibilityLabel("Previous year").disabled(year == 1900)
        Spacer()
        Text(String(year)).font(.headline).accessibilityAddTraits(.isHeader)
        Spacer()
        Button { day = Days.stepMonth(day, 12) } label: { Image(systemName: "chevron.right").frame(width: 44, height: 44) }
          .accessibilityLabel("Next year").disabled(year == 2100)
      }.buttonStyle(.plain)
      LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: typeSize.isAccessibilitySize ? 1 : 3)) {
        ForEach(1...12, id: \.self) { month in
          if let first = Days.calendar.date(from: DateComponents(year: year, month: month, day: 1)) {
            Button {
              day = first; mode = .month
            } label: {
              Text(Days.display(first, "MMMM")).font(.subheadline)
                .frame(maxWidth: .infinity, minHeight: 48).background(card)
            }.buttonStyle(.plain)
          }
        }
      }
    }.padding(13)
  }

  private var quickAdd: some View {
    VStack(spacing: 0) {
      separator
      Button(action: addEvent) {
        Label(
          mode == .agenda ? "Add event to Agenda…" : "Add event for \(Days.display(day, "EEEE"))…",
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
    if mode == .agenda { agendaScrollRequest &+= 1 }
  }

  private func addEvent() { editing = EditItem(id: UUID(), existing: nil, day: day) }
  private func editEvent(_ event: PlanEvent) {
    guard let eventDate = Days.date(event.day) else { return }
    editing = EditItem(id: event.id, existing: event, day: eventDate)
  }

  private func stepPeriod(_ direction: Int) {
    let length = mode == .week ? 7 : (mode == .day ? 1 : 3)
    if let moved = Days.calendar.date(byAdding: .day, value: length * direction, to: day),
       Days.date(Days.key(moved)) != nil { day = moved }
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
    _allDay = State(initialValue: item.existing?.start == nil)
    _start = State(
      initialValue: Date(timeIntervalSince1970: Double((item.existing?.start ?? 540) * 60)))
    _end = State(
      initialValue: Date(timeIntervalSince1970: Double((item.existing?.end ?? 600) * 60)))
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
          Toggle("All day", isOn: $allDay)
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
