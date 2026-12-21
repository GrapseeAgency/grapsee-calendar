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
  init() {
    let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    var folder = support.appendingPathComponent("GrapseeCalendar", isDirectory: true)
    var day = Days.today
    #if DEBUG && targetEnvironment(simulator)
      if let raw = ProcessInfo.processInfo.environment["GRAPSEE_CALENDAR_UI_FIXTURE"] {
        guard let fixture = UUID(uuidString: raw) else {
          preconditionFailure("Calendar UI fixture requires a UUID")
        }
        folder = support.appendingPathComponent("GrapseeCalendarUITests", isDirectory: true)
          .appendingPathComponent(fixture.uuidString, isDirectory: true)
        day = Days.date("2032-02-29")!
      }
    #endif
    initialDay = day
    file = EventFile(url: folder.appendingPathComponent("events-v1.json"))
  }
  func open() {
    do {
      events = try file.read()
      ready = true
      error = nil
    } catch {
      ready = false
      self.error = "Your calendar could not be opened. Your saved file has not been replaced."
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
  case month = "Month"
  case agenda = "Agenda"
}
private struct EditItem: Identifiable {
  let id: UUID
  let existing: PlanEvent?
  let day: Date
}
@MainActor
struct CalendarHome: View {
  @ObservedObject var book: Book
  @State private var day: Date
  @State private var mode: Mode = .month
  @State private var editing: EditItem?
  init(book: Book) {
    self.book = book
    _day = State(initialValue: book.initialDay)
  }
  private var shown: [PlanEvent] {
    book.events.filter {
      mode == .month ? $0.day == Days.key(day) : $0.day.prefix(7) == Days.key(day).prefix(7)
    }
  }
  var body: some View {
    NavigationStack {
      ScrollView {
        VStack(alignment: .leading, spacing: 16) {
          Text("GRAPSEE  /  CALENDAR").font(.caption.weight(.semibold)).tracking(1.5)
            .foregroundStyle(.secondary)
          HStack {
            Text(Days.display(day, "MMMM yyyy")).font(.largeTitle.bold()).accessibilityAddTraits(
              .isHeader).accessibilityIdentifier("calendar.month")
            Spacer()
            Button("Today") { day = Days.today }.buttonStyle(.bordered)
          }
          HStack {
            Picker("View", selection: $mode) {
              ForEach(Mode.allCases, id: \.self) { Text($0.rawValue).tag($0) }
            }.pickerStyle(.segmented)
            Button {
              day = Days.stepMonth(day, -1)
            } label: {
              Image(systemName: "chevron.left").frame(width: 30, height: 44)
            }.accessibilityLabel("Previous month").disabled(Days.key(day).hasPrefix("1900-01"))
            Button {
              day = Days.stepMonth(day, 1)
            } label: {
              Image(systemName: "chevron.right").frame(width: 30, height: 44)
            }.accessibilityLabel("Next month").disabled(Days.key(day).hasPrefix("2100-12"))
          }
          if mode == .month { monthGrid }
          Text(mode == .month ? Days.display(day, "EEEE MMMM d") : "This month").font(
            .title2.bold()
          ).accessibilityAddTraits(.isHeader)
          if !book.ready {
            Button("Retry opening calendar") { book.open() }
          } else if shown.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
              Text("Nothing scheduled").font(.headline)
              Text(
                mode == .month
                  ? "Add an event to plan this day."
                  : "Events you add to this month will appear here."
              ).foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading).padding().background(
              .thinMaterial, in: RoundedRectangle(cornerRadius: 16))
          } else {
            ForEach(shown) { e in
              let dateLabel = mode == .agenda ? Days.display(Days.date(e.day)!, "EEE d") + "  ·  " : ""
              let timeLabel = e.start.map { Days.clock($0) + " – " + Days.clock(e.end!) } ?? "All day"
              Button {
                editing = EditItem(id: e.id, existing: e, day: Days.date(e.day)!)
              } label: {
                VStack(alignment: .leading, spacing: 5) {
                  Text(dateLabel + timeLabel).font(.caption.bold()).foregroundStyle(Color.accentColor)
                  Text(e.title).font(.headline)
                  if !e.notes.isEmpty {
                    Text(e.notes).lineLimit(2).font(.subheadline).foregroundStyle(.secondary)
                  }
                }.frame(maxWidth: .infinity, alignment: .leading).padding().background(
                  .thinMaterial, in: RoundedRectangle(cornerRadius: 16))
              }.buttonStyle(.plain)
                .accessibilityLabel([e.title, dateLabel + timeLabel, e.notes].filter { !$0.isEmpty }.joined(separator: ", "))
                .accessibilityIdentifier("calendar.event")
            }
          }
        }.padding()
      }.safeAreaInset(edge: .bottom) {
        Button {
          editing = EditItem(id: UUID(), existing: nil, day: day)
        } label: {
          Label("New event", systemImage: "plus").frame(maxWidth: .infinity)
        }.buttonStyle(.borderedProminent).controlSize(.large).disabled(!book.ready)
          .accessibilityIdentifier("calendar.new").padding(
          .horizontal
        ).padding(.vertical, 8).background(.regularMaterial)
      }
      .toolbar(.hidden, for: .navigationBar)
    }.tint(Color("Brand")).onAppear { book.open() }.sheet(item: $editing) { item in
      Editor(item: item, book: book) { newDay in
        day = newDay
        editing = nil
      }
    }.alert(
      "Calendar unavailable",
      isPresented: Binding(get: { book.error != nil }, set: { if !$0 { book.error = nil } })
    ) {
      Button("OK") { book.error = nil }
    } message: {
      Text(book.error ?? "")
    }
  }
  private var monthGrid: some View {
    let cells = Days.monthCells(day)
    let counts = Dictionary(grouping: book.events, by: \.day).mapValues(\.count)
    return LazyVGrid(
      columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: 2
    ) {
      ForEach(Array(["M", "T", "W", "T", "F", "S", "S"].enumerated()), id: \.offset) { _, name in
        Text(name).font(.caption2).foregroundStyle(.secondary).accessibilityHidden(true)
      }
      ForEach(cells.indices, id: \.self) { i in
        if let d = cells[i] {
          let selected = Days.key(d) == Days.key(day)
          let count = counts[Days.key(d)] ?? 0
          Button {
            day = d
          } label: {
            ZStack(alignment: .bottom) {
              Text(String(Days.calendar.component(.day, from: d))).font(
                .body.weight(selected ? .bold : .regular)
              ).frame(maxWidth: .infinity, minHeight: 44)
              if count > 0 { Circle().frame(width: 4, height: 4).padding(.bottom, 3) }
            }.background(
              selected ? Color.accentColor.opacity(0.20) : .clear,
              in: RoundedRectangle(cornerRadius: 10))
          }.buttonStyle(.plain).accessibilityLabel(
            Days.display(d, "EEEE MMMM d yyyy") + ", " + String(count) + " events"
          ).accessibilityAddTraits(selected ? .isSelected : [])
        } else {
          Color.clear.frame(height: 44).accessibilityHidden(true)
        }
      }
    }.padding(6).background(.thinMaterial, in: RoundedRectangle(cornerRadius: 18))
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
        notes: notes.trimmingCharacters(in: .whitespacesAndNewlines)
      ).checked()
      if book.commit(book.events.filter { $0.id != item.id } + [e]) {
        finish(Days.date(e.day)!)
      } else {
        warning = "Could not save the event. Try again."
      }
    } catch { warning = error.localizedDescription }
  }
}
