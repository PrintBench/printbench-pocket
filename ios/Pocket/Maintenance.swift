import SwiftUI

/// What a printer is due, worked out by the server. Pocket shows it and never counts for itself.
struct PrinterMaintenance: Decodable, Identifiable {
  struct Schedule: Decodable {
    let publisher, sourceUrl: String
    let notes: [String]
  }
  let id, name, since: String
  let manufacturer, model: String?
  /// Nil when PrintBench knows no schedule for this make and model, which is most of them.
  let schedule: Schedule?
  let due, soon: Int
  let usageUnknown: Bool
  let tasks: [MaintenanceTask]

  var make: String { [manufacturer, model].compactMap { $0 }.joined(separator: " ") }
  /// Leaves out tasks an admin has said this printer does not need.
  func tasks(_ status: String) -> [MaintenanceTask] {
    tasks.filter { !$0.skipped && $0.status == status }
  }
  var standing: String {
    if schedule == nil { return "No schedule" }
    if due > 0 { return "\(due) due" }
    return soon > 0 ? "\(soon) coming up" : "Up to date"
  }
}
struct MaintenanceTask: Decodable, Identifiable {
  struct Record: Decodable {
    let id, at: String
    let userName: String?
    let canUndo: Bool
  }
  let id, name, status: String
  let reason, power, guideUrl: String?
  let intervals, triggers, requires, tools, supplies, warnings, instructions: [String]
  let lastDone: Record?
  let skipped: Bool

  var label: String {
    switch status {
    case "due": "Due"
    case "soon": "Coming up"
    case "ok": "Up to date"
    case "as-needed": "When needed"
    default: status.capitalized
    }
  }
  var tint: Color {
    switch status {
    case "due": .critical
    case "soon": .warning
    case "ok": .positive
    default: .secondary
    }
  }
  /// Each interval reads as a sentence of its own, so the later ones lose their capital.
  var summary: String {
    let often = intervals.joined(separator: ", or ")
      .replacingOccurrences(of: ", or Every", with: ", or every")
    return [reason, often.isEmpty ? triggers.first : often].compactMap { $0 }
      .joined(separator: " · ")
  }
  var guide: URL? { guideUrl.flatMap(URL.init(webAddress:)) }
  var powerAdvice: String? {
    switch power {
    case "off": "Turn the printer off first."
    case "on": "The printer needs to be on."
    case "both":
      "Turn the printer off to work on it, and on for the steps that move or heat it."
    default: nil
    }
  }
}
extension URL {
  /// Links come from the server, so only web pages are opened.
  init?(webAddress: String) {
    guard let url = URL(string: webAddress), ["https", "http"].contains(url.scheme?.lowercased())
    else { return nil }
    self = url
  }
}

extension Bench {
  var maintenanceDue: Int { maintenance?.reduce(0) { $0 + $1.due } ?? 0 }
  var scheduledMaintenance: [PrinterMaintenance] {
    // The server lists printers by name, and that order holds among equals.
    (maintenance ?? []).filter { $0.schedule != nil }.enumerated()
      .sorted { ($1.element.due, $1.element.soon, $0.offset) < ($0.element.due, $0.element.soon, $1.offset) }
      .map(\.element)
  }
  func loadMaintenance() async {
    guard can("printer:read") else { return }
    let request = UUID()
    maintenanceRequest = request
    do {
      let latest: [PrinterMaintenance] = try await api.every("maintenance")
      guard maintenanceRequest == request, !Task.isCancelled else { return }
      maintenance = latest
      api.widget("Due", String(maintenanceDue))
      maintenanceFailure = nil
    } catch {
      guard maintenanceRequest == request, !Task.isCancelled else { return }
      // A server from before maintenance, or an account that may not see it.
      if let status = (error as? Failure)?.status, [403, 404, 405].contains(status) {
        maintenance = nil
      }
      maintenanceFailure = error.localizedDescription
    }
  }
  func recordMaintenance(_ task: String, on printer: String) async throws {
    let answer = try await api.data(
      "maintenance/records", method: "POST", body: ["printerId": printer, "taskIds": [task]])
    let updated: PrinterMaintenance = try api.decode(answer)
    // Any reading that began before this one is out of date.
    maintenanceRequest = UUID()
    maintenance = maintenance?.map { $0.id == updated.id ? updated : $0 }
  }
  func undoMaintenance(_ record: String) async throws {
    _ = try await api.data("maintenance/records/" + record, method: "DELETE")
    await loadMaintenance()
  }
}

/// On the Printers tab, where there is a schedule to follow.
struct MaintenanceNotice: View {
  @EnvironmentObject var bench: Bench
  private var detail: String {
    let printers = bench.scheduledMaintenance
    let due = bench.maintenanceDue
    if due > 0 {
      let count = printers.filter { $0.due > 0 }.count
      return "\(due) \(due == 1 ? "task" : "tasks") due on \(count) \(count == 1 ? "printer" : "printers")"
    }
    let soon = printers.reduce(0) { $0 + $1.soon }
    return soon > 0 ? "Nothing due yet, \(soon) coming up" : "Up to date"
  }
  var body: some View {
    if !bench.scheduledMaintenance.isEmpty {
      NavigationLink {
        MaintenanceScreen()
      } label: {
        HStack(spacing: 12) {
          let tint: Color = bench.maintenanceDue > 0 ? .critical : .bench
          WorkshopIcon(symbol: "wrench.and.screwdriver", tint: tint)
          VStack(alignment: .leading, spacing: 3) {
            Text("Maintenance").font(.body.weight(.semibold))
            Text(detail).font(.footnote).foregroundStyle(tint)
          }
        }
      }.workshopRow().accessibilityIdentifier("maintenance")
    }
  }
}

struct MaintenanceScreen: View {
  @EnvironmentObject var bench: Bench
  var body: some View {
    List {
      MaintenanceProblem()
      ForEach(bench.scheduledMaintenance) { printer in
        Section(printer.name) {
          if printer.usageUnknown { UsageUnknown() }
          TaskRows(printer: printer, tasks: printer.tasks("due") + printer.tasks("soon"))
          NavigationLink {
            PrinterTasks(id: printer.id, name: printer.name)
          } label: {
            LabeledContent("All tasks", value: printer.due > 0 ? "" : printer.standing)
          }
        }
      }
      let others = (bench.maintenance ?? []).filter { $0.schedule == nil }
      if !others.isEmpty {
        Section {
          ForEach(others) { printer in
            VStack(alignment: .leading, spacing: 2) {
              Text(printer.name)
              if !printer.make.isEmpty {
                Text(printer.make).font(.subheadline).foregroundStyle(.secondary)
              }
            }
          }
        } header: {
          Text("Without a schedule")
        } footer: {
          Text(PrinterTasks.noSchedule)
        }
      }
    }.pocketTitle("Maintenance").refreshable { await bench.loadMaintenance() }
  }
}

/// One printer's tasks, by how pressing they are.
struct PrinterTasks: View {
  @EnvironmentObject var bench: Bench
  let id, name: String
  static let noSchedule =
    "PrintBench has maintenance schedules for Bambu Lab printers so far, and matches them by make and model. An admin can set a printer’s model on desktop."
  var body: some View {
    List {
      MaintenanceProblem()
      if let printer = bench.maintenance?.first(where: { $0.id == id }) {
        if let schedule = printer.schedule {
          if printer.usageUnknown { UsageUnknown() }
          ForEach(["due", "soon", "ok", "as-needed"], id: \.self) { status in
            let tasks = printer.tasks(status)
            if let first = tasks.first {
              Section(first.label) { TaskRows(printer: printer, tasks: tasks, badges: false) }
            }
          }
          Section {
            if let guide = URL(webAddress: schedule.sourceUrl) {
              Link("\(schedule.publisher)’s maintenance guide", destination: guide)
            }
          } footer: {
            VStack(alignment: .leading, spacing: 6) {
              ForEach(schedule.notes, id: \.self) { Text($0) }
              if let since = Date(timestamp: printer.since) {
                Text(
                  "Tasks never recorded are counted from \(since.formatted(date: .abbreviated, time: .omitted))."
                )
              }
            }
          }
        } else {
          Text("No maintenance schedule").font(.headline)
          Text(Self.noSchedule).foregroundStyle(.secondary)
        }
      }
    }.pocketTitle(name).refreshable { await bench.loadMaintenance() }
  }
}

private struct TaskRows: View {
  let printer: PrinterMaintenance
  let tasks: [MaintenanceTask]
  var badges = true
  var body: some View {
    ForEach(tasks) { task in
      NavigationLink {
        TaskScreen(printer: printer.id, id: task.id)
      } label: {
        VStack(alignment: .leading, spacing: 6) {
          Text(task.name).font(.headline)
          if badges { Badge(label: task.label, color: task.tint) }
          if !task.summary.isEmpty {
            Text(task.summary).font(.caption).foregroundStyle(.secondary)
          }
        }.padding(.vertical, 3)
      }
    }
  }
}

/// How to do a task, and the record of doing it.
struct TaskScreen: View {
  @EnvironmentObject var bench: Bench
  let printer, id: String
  @State private var undoing: MaintenanceTask.Record?
  @State private var busy = false
  @State private var failure: String?
  var body: some View {
    let owner = bench.maintenance?.first { $0.id == printer }
    List {
      MaintenanceProblem()
      if let task = owner?.tasks.first(where: { $0.id == id }) {
        Section {
          Text(task.name).font(.headline)
          Badge(label: task.label, color: task.tint)
          if !task.summary.isEmpty { Text(task.summary).foregroundStyle(.secondary) }
          if !task.requires.isEmpty {
            Text("Only for a printer fitted with: \(task.requires.joined(separator: ", ")).")
              .foregroundStyle(.secondary)
          }
        }
        Section {
          LabeledContent("Last done", value: lastDone(task.lastDone))
          if bench.can("print:write") {
            Action("Record as done") { try await bench.recordMaintenance(id, on: printer) }
              .disabled(busy)
            if let record = task.lastDone, record.canUndo {
              Button("Undo last record", role: .destructive) { undoing = record }.disabled(busy)
            }
          }
        }
        if !task.warnings.isEmpty || task.power != nil {
          Section("Before you start") {
            ForEach(task.warnings, id: \.self) { warning in
              Label {
                Text(warning)
              } icon: {
                Image(systemName: "exclamationmark.triangle").foregroundStyle(.orange)
                  .accessibilityLabel("Warning")
              }
            }
            if let advice = task.powerAdvice { Text(advice) }
          }
        }
        if !task.instructions.isEmpty || task.guide != nil {
          Section("Steps") {
            ForEach(Array(task.instructions.enumerated()), id: \.offset) { index, step in
              HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text("\(index + 1).").monospacedDigit().foregroundStyle(.secondary)
                Text(step)
              }.accessibilityElement(children: .combine)
            }
            if let guide = task.guide { Link("Full guide", destination: guide) }
          }
        }
        facts("Also do it when", task.triggers)
        facts("Tools", task.tools)
        facts("Supplies", task.supplies)
      }
    }.pocketTitle(owner?.name ?? "Maintenance").refreshable { await bench.loadMaintenance() }
      .alert(
        "Undo last record?",
        isPresented: Binding(get: { undoing != nil }, set: { if !$0 { undoing = nil } }),
        presenting: undoing
      ) { record in
        Button("Undo", role: .destructive) {
          busy = true
          Task {
            defer { busy = false }
            do { try await bench.undoMaintenance(record.id) } catch {
              failure = error.localizedDescription
            }
          }
        }
        Button("Cancel", role: .cancel) {}
      } message: { _ in
        Text("This removes the record. The one before it, if any, counts again.")
      }
      .alert(
        "Couldn’t undo", isPresented: Binding(get: { failure != nil }, set: { _ in failure = nil })
      ) {
        Button("OK") {}
      } message: {
        Text(failure ?? "")
      }
  }
  private func lastDone(_ record: MaintenanceTask.Record?) -> String {
    guard let record, let date = Date(timestamp: record.at) else { return "Not recorded" }
    let day = date.formatted(date: .abbreviated, time: .omitted)
    return record.userName.map { "\(day) by \($0)" } ?? day
  }
  @ViewBuilder private func facts(_ title: String, _ items: [String]) -> some View {
    if !items.isEmpty {
      Section(title) {
        ForEach(items, id: \.self) { Text($0.prefix(1).uppercased() + $0.dropFirst()) }
      }
    }
  }
}

private struct UsageUnknown: View {
  var body: some View {
    Text(
      "No prints logged on this printer in the last 30 days, so tasks counted in spools or print hours may be due sooner than shown."
    ).font(.footnote).foregroundStyle(.secondary)
  }
}
/// Why what is shown may be out of date.
private struct MaintenanceProblem: View {
  @EnvironmentObject var bench: Bench
  var body: some View {
    if let failure = bench.maintenanceFailure {
      Text(failure).foregroundStyle(.secondary)
      Button("Retry") { Task { await bench.loadMaintenance() } }
    }
  }
}
