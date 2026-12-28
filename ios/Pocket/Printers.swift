import SwiftUI

struct Printer: Decodable, Identifiable {
  let id, name: String
  /// Missing from servers before printer models, where every printer has a connection.
  let manufacturer, model, kind: String?
  let acceptedExtensions: [String]
  var make: String { [manufacturer, model].compactMap { $0 }.joined(separator: " ") }
  /// Listed only so work can be recorded against it; there is nothing to ask or send.
  var isReference: Bool { kind == "reference" }
}
struct Probe: Decodable {
  let online: Bool
  let state, version: String?
  /// Servers send states such as "idle" in lower case, and a Live Activity shows this text as it is.
  var label: String {
    guard online else { return "Offline" }
    return (state ?? "Online").replacingOccurrences(of: "_", with: " ").capitalized
  }
}
struct Printers: View {
  @EnvironmentObject var bench: Bench
  var body: some View {
    Feed(path: "printers", refreshed: bench.loadMaintenance) { (printers: [Printer]) in
      MaintenanceNotice()
      Section {
        ForEach(printers) { printer in
          NavigationLink {
            PrinterScreen(printer: printer)
          } label: {
            Label {
              VStack(alignment: .leading, spacing: 2) {
                Text(printer.name)
                if !printer.make.isEmpty {
                  Text(printer.make).font(.subheadline).foregroundStyle(.secondary)
                }
              }
            } icon: {
              Image(systemName: "printer")
            }
          }
        }
      }
    }
  }
}
struct PrinterScreen: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.scenePhase) var phase
  let printer: Printer
  @State private var probe: Probe?
  @State private var checked: Date?
  @State private var error: String?
  var body: some View {
    List {
      if !printer.make.isEmpty { LabeledContent("Model", value: printer.make) }
      if let upkeep = bench.maintenance?.first(where: { $0.id == printer.id }) {
        NavigationLink {
          PrinterTasks(id: upkeep.id, name: upkeep.name)
        } label: {
          LabeledContent("Maintenance", value: upkeep.standing)
        }
      }
      if printer.isReference {
        Text(
          "PrintBench has no connection to this printer, so there is no status to show. You can still give it queue requests and log prints on it."
        ).foregroundStyle(.secondary)
      } else if bench.can("printer:send") {
        Section("Printer status") {
          if let probe {
            Badge(text: probe.label, color: probe.online ? .green : .orange)
            if let version = probe.version { LabeledContent("Version", value: version) }
            if let checked { LabeledContent("Checked") { Text(checked, style: .time) } }
          } else if error == nil {
            ProgressView()
          }
          if let error { Text(error).foregroundStyle(.secondary) }
        }
        TrackButton(target: .init(source: .printers, id: printer.id, name: printer.name))
      } else {
        Text("Printer status requires printer:send access.")
      }
      if !printer.acceptedExtensions.isEmpty {
        Section("Accepted files") {
          Text(printer.acceptedExtensions.joined(separator: " · ").uppercased())
        }
      }
    }.pocketTitle(printer.name).refreshable { await refresh() }
      .task(id: phase) {
        guard phase == .active else { return }
        while canAsk && !Task.isCancelled {
          await refresh()
          do { try await Task.sleep(for: .seconds(20)) } catch { return }
        }
      }
  }
  private var canAsk: Bool { bench.can("printer:send") && !printer.isReference }
  func refresh() async {
    guard canAsk else { return }
    do {
      probe = try await bench.api.get("printers/" + printer.id + "/status")
      checked = Date()
      error = nil
    } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
  }
}

struct SendFile: View {
  @EnvironmentObject var bench: Bench
  let file: Part
  @State private var selected: Printer?
  @State private var start = false
  @State private var result: String?
  @State private var busy = false
  var body: some View {
    Feed(path: "printers") { (printers: [Printer]) in
      Section {
        Text(file.filename)
        Toggle("Start after upload", isOn: $start)
      }
      Section("Send to") {
        let ready = printers.filter { !$0.acceptedExtensions.isEmpty }
        if ready.isEmpty {
          Text(
            "None of your printers can be sent files."
          ).foregroundStyle(.secondary)
        }
        ForEach(ready) { printer in
          Button(printer.name) { selected = printer }.disabled(
            !printer.acceptedExtensions.contains(file.suffix.lowercased()))
        }
      }
    }.disabled(busy).overlay {
      if busy {
        ProgressView("Sending…").padding().background(
          .regularMaterial, in: RoundedRectangle(cornerRadius: 16))
      }
    }
    .pocketTitle("Send file")
    .confirmationDialog(
      "Send \(file.filename) to \(selected?.name ?? "")?",
      isPresented: Binding(get: { selected != nil }, set: { if !$0 { selected = nil } }),
      titleVisibility: .visible, presenting: selected
    ) { printer in
      Button(start ? "Upload and start print" : "Upload only") {
        busy = true
        let shouldStart = start
        Task {
          defer { busy = false }
          do {
            try await bench.write(
              "printers/" + printer.id + "/jobs", ["fileId": file.id, "startPrint": shouldStart])
            result =
              shouldStart ? "Print started on " + printer.name : "Uploaded to " + printer.name
          } catch { result = error.localizedDescription + " Check the printer before retrying." }
        }
      }
    }.alert("Printer job", isPresented: Binding(get: { result != nil }, set: { _ in result = nil }))
    {
      Button("OK") {}
    } message: {
      Text(result ?? "")
    }
  }
}
