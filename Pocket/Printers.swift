import SwiftUI

struct Printer: Decodable, Identifiable {
  let id, name: String
  let acceptedExtensions: [String]
}
struct Probe: Decodable {
  let online: Bool
  let state, version: String?
  var label: String { online ? (state ?? "Online") : "Offline" }
}
struct Printers: View {
  @EnvironmentObject var bench: Bench
  var body: some View {
    Feed(path: "printers") { (printers: [Printer]) in
      ForEach(printers) { printer in
        NavigationLink {
          PrinterScreen(printer: printer)
        } label: {
          Label(printer.name, systemImage: "printer")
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
      if bench.can("printer:send") {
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
      Section("Accepted files") {
        Text(printer.acceptedExtensions.joined(separator: " · ").uppercased())
      }
    }.navigationTitle(printer.name).refreshable { await refresh() }
      .task(id: phase) {
        guard phase == .active, bench.can("printer:send") else { return }
        while !Task.isCancelled {
          await refresh()
          do { try await Task.sleep(for: .seconds(20)) } catch { return }
        }
      }
  }
  func refresh() async {
    guard bench.can("printer:send") else { return }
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
        ForEach(printers) { printer in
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
    .navigationTitle("Send file")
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
