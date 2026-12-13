import SwiftUI

struct Run: Decodable, Identifiable {
  let id, status, createdAt: String
  let model: ModelLink
  let printerName, notes: String?
  let filamentUsed: Double?
  let durationMinutes: Int?
}

struct History: View {
  var body: some View {
    Feed(path: "prints") { (runs: [Run]) in
      ForEach(runs) { run in
        NavigationLink {
          PrintEditor(run: run)
        } label: {
          VStack(alignment: .leading, spacing: 7) {
            Text(run.model.name).font(.headline)
            HStack {
              Badge(
                text: run.status,
                color: run.status == "success" ? .green : run.status == "failed" ? .red : .bench)
              Spacer()
              Text(String(run.createdAt.prefix(10))).font(.caption).foregroundStyle(.secondary)
            }
            if let printer = run.printerName { Text(printer).font(.subheadline) }
          }.padding(.vertical, 4)
        }
      }
    }
  }
}
struct PrintEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let model: Model?
  let run: Run?
  @State var status: String
  @State var printer: String
  @State var notes: String
  @State var minutes: Int?
  @State var grams: Double?
  @State var spool: Spool?
  @State var choosing = false
  init(model: Model? = nil, run: Run? = nil) {
    self.model = model
    self.run = run
    _status = State(initialValue: run?.status ?? "success")
    _printer = State(initialValue: run?.printerName ?? "")
    _notes = State(initialValue: run?.notes ?? "")
    _minutes = State(initialValue: run?.durationMinutes)
    _grams = State(initialValue: run?.filamentUsed)
  }
  var body: some View {
    Form {
      if let link = run?.model, bench.can("model:read") {
        NavigationLink(link.name) { ModelScreen(id: link.publicId) }
      } else {
        Text(model?.name ?? run?.model.name ?? "")
      }
      Section("Print details") {
        Picker("Result", selection: $status) {
          ForEach(["in_progress", "success", "partial", "failed"], id: \.self) {
            Text($0.replacingOccurrences(of: "_", with: " ").capitalized)
          }
        }
        TextField("Printer", text: $printer)
        LabeledContent("Minutes") {
          TextField("Optional", value: $minutes, format: .number).keyboardType(.numberPad)
            .multilineTextAlignment(.trailing)
        }
        TextField("Notes", text: $notes, axis: .vertical)
      }.disabled(!bench.can("print:write"))
      if run == nil {
        Section("Filament") {
          TextField("Grams used", value: $grams, format: .number).keyboardType(.decimalPad)
          if bench.can("filament:read") {
            Button(spool?.name ?? "Deduct from a spool…") { choosing = true }
            if spool != nil { Button("Clear spool") { spool = nil } }
          }
        }
      } else if let grams {
        LabeledContent("Filament", value: grams.formatted() + " g")
      }
      if let run, run.status == "in_progress" {
        TrackButton(target: .init(source: .prints, id: run.id, name: run.model.name))
      }
      if bench.can("print:write") {
        Action("Save print") {
          var body: [String: Any] = [
            "status": status, "printerName": printer.nullable, "notes": notes.nullable,
            "durationMinutes": minutes as Any? ?? NSNull(),
          ]
          if let run {
            try await bench.write("prints/" + run.id, body, method: "PATCH")
          } else if let model {
            body["modelPublicId"] = model.id
            if let spool, let grams {
              body["filamentUsage"] = [["spoolId": spool.id, "grams": grams]]
            } else {
              body["filamentUsed"] = grams
            }
            try await bench.write("prints", body)
          }
          dismiss()
        }.disabled(spool != nil && (grams ?? 0) <= 0)
      }
    }.navigationTitle(run == nil ? "Log print" : "Print details")
      .sheet(isPresented: $choosing) {
        NavigationStack {
          Feed(path: "filaments") { (items: [Filament]) in
            ForEach(items) { item in
              NavigationLink(item.name) {
                Feed(path: "filaments/" + item.id + "/spools") { (spools: [Spool]) in
                  ForEach(spools) { s in
                    Button("\(s.name) · \(s.remaining.formatted()) g") {
                      spool = s
                      choosing = false
                    }
                  }
                }.navigationTitle(item.name)
              }
            }
          }.navigationTitle("Choose filament").toolbar { Button("Cancel") { choosing = false } }
        }
      }
  }
}
