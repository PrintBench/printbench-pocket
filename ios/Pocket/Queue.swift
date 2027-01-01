import SwiftUI

struct RequestItem: Decodable, Identifiable {
  let id, title, priority, status: String
  let notes, material, requestedBy, dueAt: String?
  let quantity: Int
  let model: ModelLink?
  // Absent from servers that predate references and printer assignment.
  let reference: String?
  let printer: AssignedPrinter?

  static let closed = ["done", "cancelled"]
  static let statuses = ["requested", "printing", "failed", "reprint", "done", "cancelled"]
  static let earlierStatuses = ["requested", "printing", "done", "cancelled"]
  /// The names PrintBench uses on the web.
  static func label(_ status: String) -> String {
    switch status {
    case "requested": "Pending"
    case "reprint": "Re-print"
    case "done": "Printed"
    default: status.replacingOccurrences(of: "_", with: " ").capitalized
    }
  }
  static func tint(_ status: String) -> Color {
    switch status {
    case "done": .positive
    case "failed": .critical
    case "reprint": .warning
    case "cancelled", "requested": .muted
    default: .bench
    }
  }

  var due: Date? { dueAt.flatMap(Date.init(timestamp:)) }
  var isOverdue: Bool {
    guard let due, !Self.closed.contains(status) else { return false }
    return due < .workshopNow
  }
  var summary: String {
    [
      requestedBy.map { "For " + $0 }, material, printer?.name,
      due.map { "Due " + $0.formatted(date: .abbreviated, time: .omitted) },
    ].compactMap { $0 }.joined(separator: " · ")
  }
}
struct ModelLink: Decodable { let publicId, name: String }
struct AssignedPrinter: Decodable {
  /// Nil once the printer has been removed from PrintBench. The name is kept.
  let id: String?
  let name: String
}

extension Date {
  /// PrintBench sends fractional seconds, which the plain ISO 8601 style rejects.
  init?(timestamp: String) {
    let fractional = Date.ISO8601FormatStyle(includingFractionalSeconds: true)
    guard
      let date = (try? fractional.parse(timestamp)) ?? (try? Date.ISO8601FormatStyle().parse(timestamp))
    else { return nil }
    self = date
  }
  /// Something needed on Friday is not overdue on Friday morning.
  var endOfDay: Date {
    Calendar.current.date(bySettingHour: 23, minute: 59, second: 59, of: self) ?? self
  }
  static var workshopNow: Date {
    #if DEBUG
      // UI tests use a fixed day so their screenshots do not change.
      if ProcessInfo.processInfo.arguments.contains("-PocketUITest") {
        return Date(timeIntervalSince1970: 1_768_435_200)
      }
    #endif
    return .now
  }
}

struct QueueStats: Decodable {
  let printing: Int
  let open, overdue, dueSoon: Int?
}
struct QueueOption: Decodable, Identifiable { let id, name: String }

/// What the connected server's queue can do. Older servers count neither open nor due soon, reject
/// the failed and re-print statuses, and have no list of people or printers.
struct QueueSupport {
  let stats: QueueStats
  var people: [QueueOption] = []
  var printers: [QueueOption] = []
  var isCurrent: Bool { stats.open != nil }
  var openStatuses: String {
    (isCurrent ? RequestItem.statuses : RequestItem.earlierStatuses)
      .filter { !RequestItem.closed.contains($0) }.joined(separator: ",")
  }
}
extension API {
  func queueSupport(choices: Bool = false) async throws -> QueueSupport {
    var support = QueueSupport(stats: try await get("queue/stats"))
    if choices && support.isCurrent {
      support.people = try await every("queue/requesters")
      support.printers = try await every("queue/printers")
    }
    return support
  }
}

struct QueueScreen: View {
  enum Focus: Hashable { case open, overdue, soon, printing, closed }
  @EnvironmentObject var bench: Bench
  @Environment(\.dynamicTypeSize) private var type
  @State var focus = Focus.open
  @State private var pending: Removal?
  @State private var support: QueueSupport?
  @State private var failure: String?

  private var query: [String: String] {
    switch focus {
    case .open: ["status": support?.openStatuses ?? ""]
    case .overdue: ["due": "overdue"]
    case .soon: ["due": "soon"]
    case .printing: ["status": "printing"]
    case .closed: ["status": RequestItem.closed.joined(separator: ",")]
    }
  }
  var body: some View {
    VStack(spacing: 0) {
      Picker(
        "Queue status",
        selection: Binding(get: { focus == .closed }, set: { focus = $0 ? .closed : .open })
      ) {
        Text("Open").tag(false)
        Text("Closed").tag(true)
      }.pickerStyle(.segmented).padding(.horizontal).padding(.vertical, 8)
      if let support {
        if let open = support.stats.open {
          let columns = type.isAccessibilitySize ? 2 : 4
          LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: columns)) {
            tile("Open", open, .open)
            tile("Overdue", support.stats.overdue ?? 0, .overdue, alert: .critical)
            tile("Due soon", support.stats.dueSoon ?? 0, .soon, alert: .warning)
            tile("Printing", support.stats.printing, .printing)
          }.padding(.horizontal).padding(.top, 4)
        }
        Feed(path: "queue", query: query, panels: true, refreshed: load) { (items: [RequestItem]) in
          ForEach(items) { item in
            NavigationLink {
              RequestEditor(item: item)
            } label: {
              RequestRow(item: item)
            }.workshopRow().swipeToDelete(
              .request(item), pending: $pending, permitted: bench.can("queue:write"))
          }
        }.id(focus)
      } else if let failure {
        List {
          Text(failure).foregroundStyle(.secondary)
          Button("Retry") { Task { await load() } }
        }
      } else {
        ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
      }
    }
      .task(id: bench.revision) { await load() }
      .confirmRemoval($pending)
      .toolbar {
        if bench.can("queue:write") {
          NavigationLink {
            RequestEditor()
          } label: {
            Label("New request", systemImage: "plus")
          }
        }
      }
  }
  private func load() async {
    do {
      let latest = try await bench.api.queueSupport()
      guard !Task.isCancelled else { return }
      support = latest
      failure = nil
    } catch {
      // Keep the last counts. The list reports its own failures.
      if !Task.isCancelled { failure = error.localizedDescription }
    }
  }
  private func tile(_ label: String, _ count: Int, _ target: Focus, alert: Color? = nil)
    -> some View
  {
    Button {
      focus = target
    } label: {
      VStack(spacing: 2) {
        Text("\(count)").font(.title3.weight(.semibold).monospacedDigit())
          .foregroundStyle(count > 0 ? alert ?? (focus == target ? Color.bench : .ink) : .ink)
        Text(label).font(.caption).foregroundStyle(focus == target ? Color.bench : .muted)
          .lineLimit(type.isAccessibilitySize ? 2 : 1).minimumScaleFactor(0.8)
      }.frame(maxWidth: .infinity).padding(.vertical, 10)
        .background(
          focus == target ? Color.highlight : .panel, in: RoundedRectangle(cornerRadius: 10)
        )
        .overlay {
          RoundedRectangle(cornerRadius: 10)
            .strokeBorder(focus == target ? Color.bench : .rule, lineWidth: 1)
        }
    }.buttonStyle(.plain)
      .accessibilityElement(children: .ignore)
      .accessibilityLabel("\(label), \(count)")
      .accessibilityAddTraits(focus == target ? [.isButton, .isSelected] : .isButton)
      .accessibilityIdentifier("queue-stat-" + label)
  }
}
private struct RequestRow: View {
  let item: RequestItem
  var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      HStack(alignment: .firstTextBaseline) {
        Text(item.title).font(.body.weight(.semibold))
        Spacer(minLength: 4)
        Text("×\(item.quantity)").font(.subheadline.monospacedDigit()).foregroundStyle(Color.muted)
      }
      if !item.summary.isEmpty {
        Text(item.summary).font(.footnote).foregroundStyle(Color.muted)
      }
      TagLayout {
        if let reference = item.reference {
          Text(reference).font(.caption.monospaced()).foregroundStyle(Color.muted).padding(
            .vertical, 3)
        }
        Badge(label: RequestItem.label(item.status), color: RequestItem.tint(item.status))
        if item.isOverdue { Badge(label: "Overdue", color: .critical) }
        if item.priority != "normal" {
          Badge(text: item.priority, color: item.priority == "high" ? .warning : .muted)
        }
      }
    }
  }
}
struct RequestEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let item: RequestItem?
  @State private var selectedModel: ModelLink?
  @State private var choosingModel = false
  @State private var pending: Removal?
  @State private var support: QueueSupport?
  @State var title: String
  @State var priority: String
  @State var status: String
  @State var material: String
  @State var notes: String
  @State var person: String
  @State var quantity: Int
  @State private var printer: String
  @State private var hasDueDate: Bool
  @State private var due: Date
  private let suggestedPrinter: String?
  init(item: RequestItem? = nil, model: Model? = nil, template: Run? = nil) {
    suggestedPrinter = template?.printerId
    self.item = item
    _selectedModel = State(
      initialValue: item?.model ?? template?.model ?? model.map { ModelLink(publicId: $0.id, name: $0.name) })
    _title = State(initialValue: item?.title ?? template?.model.name ?? model?.name ?? "")
    _priority = State(initialValue: item?.priority ?? "normal")
    _status = State(initialValue: item?.status ?? "requested")
    _quantity = State(initialValue: item?.quantity ?? 1)
    _material = State(initialValue: item?.material ?? template?.settings?["material"]?.text ?? "")
    _notes = State(initialValue: item?.notes ?? "")
    _person = State(initialValue: item?.requestedBy ?? "")
    _printer = State(initialValue: Self.key(item?.printer))
    _hasDueDate = State(initialValue: item?.due != nil)
    _due = State(initialValue: item?.due ?? .workshopNow.endOfDay)
  }
  /// A removed printer has no id, but the request still shows its name.
  private static func key(_ printer: AssignedPrinter?) -> String {
    printer.map { $0.id ?? "removed" } ?? ""
  }
  private var printers: [QueueOption] {
    var options = support?.printers ?? []
    let key = Self.key(item?.printer)
    if let assigned = item?.printer, !options.contains(where: { $0.id == key }) {
      options.append(QueueOption(id: key, name: assigned.name))
    }
    return options
  }
  private var statuses: [String] {
    let known = support?.isCurrent == true ? RequestItem.statuses : RequestItem.earlierStatuses
    return known.contains(status) ? known : known + [status]
  }
  private var consequence: String? {
    guard let item, item.status != status, selectedModel != nil else { return nil }
    if status == "done" { return "Saving will also log a print for this model." }
    guard support?.isCurrent == true else { return nil }
    if status == "failed" { return "Saving will also log a failed print for this model." }
    if status == "requested", ["done", "failed"].contains(item.status) {
      return "Saving will also withdraw the print this request logged."
    }
    return nil
  }
  var body: some View {
    Form {
      if let item, let reference = item.reference {
        LabeledContent("Reference", value: reference)
      }
      if let link = item?.model, bench.can("model:read") {
        NavigationLink(link.name) { ModelScreen(id: link.publicId) }
      }
      if bench.can("queue:write") && bench.can("model:read") {
        Section {
          Button {
            choosingModel = true
          } label: {
            LabeledContent("Choose model", value: selectedModel?.name ?? "Not in the library")
          }.accessibilityIdentifier("queue-choose-model")
          if selectedModel != nil {
            Button("Remove model link") { selectedModel = nil }
          }
        } header: {
          Text("Model")
        } footer: {
          if selectedModel == nil {
            Text("Not in the library yet? Describe it below and link the model once you have it.")
          }
        }
      }
      Group {
        Section("Request") {
          TextField("Title", text: $title)
          HStack {
            TextField("Requested by", text: $person)
            if let people = support?.people, !people.isEmpty {
              Menu {
                ForEach(people) { known in Button(known.name) { person = known.name } }
              } label: {
                Image(systemName: "person.crop.circle.badge.plus")
              }.accessibilityLabel("Choose a person")
            }
          }
          Stepper("Quantity · \(quantity)", value: $quantity, in: 1...999)
          Picker("Priority", selection: $priority) {
            ForEach(["low", "normal", "high"], id: \.self) { Text($0.capitalized) }
          }
          TextField("Material", text: $material)
          TextField("Notes", text: $notes, axis: .vertical)
          Toggle("Needed by a date", isOn: $hasDueDate)
          if hasDueDate {
            DatePicker("Needed by", selection: $due, displayedComponents: .date)
          }
        }
        if !printers.isEmpty {
          Section {
            Picker("Printer", selection: $printer) {
              Text("Not assigned").tag("")
              ForEach(printers) { Text($0.name).tag($0.id) }
            }
          } footer: {
            Text("Records where this is printed. Nothing is sent to the printer.")
          }
        }
        if item != nil {
          Section {
            Picker("Status", selection: $status) {
              ForEach(statuses, id: \.self) { Text(RequestItem.label($0)) }
            }
          } footer: {
            if let consequence { Text(consequence) }
          }
        }
      }.disabled(!bench.can("queue:write"))
      if let item, !RequestItem.closed.contains(item.status) {
        TrackButton(target: .init(source: .queue, id: item.id, name: item.title))
      }
      if bench.can("queue:write") {
        Action(item == nil ? "Add to queue" : "Save request") {
          if let item {
            try await bench.write("queue/" + item.id, changes(to: item), method: "PATCH")
          } else {
            try await bench.write("queue", changes(to: nil))
          }
          dismiss()
        }.disabled(title.clean.isEmpty)
        if let item {
          Section {
            Button("Delete request", role: .destructive) { pending = .request(item) }
          }
        }
      }
    }.task {
      // The form works without these. It only loses the suggestions and printer list.
      let firstLoad = support == nil
      guard bench.can("queue:read") else { return }
      support = try? await bench.api.queueSupport(choices: true)
      if firstLoad, let suggestedPrinter, printers.contains(where: { $0.id == suggestedPrinter }) {
        printer = suggestedPrinter
      }
    }.sheet(isPresented: $choosingModel) {
      QueueModelPicker { model in
        if title.clean.isEmpty || title == selectedModel?.name { title = model.name }
        selectedModel = ModelLink(publicId: model.id, name: model.name)
      }
    }.confirmRemoval($pending) { dismiss() }.pocketTitle(
      item == nil ? "New request" : "Request"
    )
  }
  /// Status, printer, model and due date are sent only when changed. Older servers do not know
  /// every value, and some changes need more access than editing your own request.
  private func changes(to item: RequestItem?) -> [String: Any] {
    var body: [String: Any] = [
      "title": title.clean, "quantity": quantity, "priority": priority,
      "material": material.nullable, "notes": notes.nullable, "requestedBy": person.nullable,
    ]
    if let item, item.status != status { body["status"] = status }
    if printer != Self.key(item?.printer) { body["printerId"] = printer.nullable }
    if selectedModel?.publicId != item?.model?.publicId {
      body["modelPublicId"] = selectedModel?.publicId.nullable ?? NSNull()
    }
    let day = hasDueDate ? due.endOfDay : nil
    if day != item?.due?.endOfDay {
      body["dueAt"] = day.map { $0.ISO8601Format() as Any } ?? NSNull()
    }
    return body
  }
}

private struct QueueModelPicker: View {
  @Environment(\.dismiss) private var dismiss
  @State private var query = ""
  @State private var term = ""
  let select: (Model) -> Void

  var body: some View {
    NavigationStack {
      VStack(spacing: 0) {
        TextField("Search models", text: $query)
          .textFieldStyle(.roundedBorder)
          .padding(.horizontal)
          .padding(.vertical, 8)
        Feed(path: term.isEmpty ? "models" : "search", query: term.isEmpty ? [:] : ["q": term]) {
          (models: [Model]) in
          ForEach(models) { model in
            Button {
              select(model)
              dismiss()
            } label: {
              VStack(alignment: .leading) {
                Text(model.name)
                Text(model.libraryName).font(.caption).foregroundStyle(.secondary)
              }
            }.accessibilityIdentifier("queue-model-result-" + model.id)
          }
        }.id(term)
      }.pocketTitle("Choose model")
        .task(id: query) {
          do {
            try await Task.sleep(for: .milliseconds(300))
            term = query.clean
          } catch {}
        }
        .toolbar {
          ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        }
    }
  }
}
