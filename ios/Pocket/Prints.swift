import PhotosUI
import SwiftUI

struct Run: Decodable, Identifiable {
  let id, status, createdAt: String
  let model: ModelLink
  let printerId, printerName, notes: String?
  let filamentUsed: Double?
  let durationMinutes, rating: Int?
  let startedAt, finishedAt: String?
  struct File: Decodable {
    let id: String
    let filename: String?
  }
  let file: File?
  let settings: [String: SettingValue]?
  let filamentUsage: [Usage]?
}

struct SettingValue: Decodable {
  let text: String
  init(from decoder: Decoder) throws {
    let value = try decoder.singleValueContainer()
    if let number = try? value.decode(Double.self) {
      text = NSNumber(value: number).stringValue
    } else if let flag = try? value.decode(Bool.self) {
      text = String(flag)
    } else {
      text = (try? value.decode(String.self)) ?? ""
    }
  }
}

struct Usage: Decodable {
  struct Snapshot: Decodable { let name, spoolLabel: String? }
  let spoolId: String
  let grams: Double
  let filament: Snapshot?
}

private struct SpoolLine: Identifiable, Equatable {
  let id, name: String
  var grams: String
}

extension Run {
  fileprivate var lines: [SpoolLine] {
    (filamentUsage ?? []).map { use in
      SpoolLine(
        id: use.spoolId,
        name: use.filament?.spoolLabel ?? use.filament?.name ?? "Spool " + use.spoolId.prefix(6),
        grams: String(use.grams))
    }
  }
}

private func decimal(_ value: String, _ label: String, max: Double = 100000, whole: Bool = false)
  throws -> Double
{
  guard let number = Double(value.clean.replacingOccurrences(of: ",", with: ".")),
    (0...max).contains(number), !whole || number.rounded() == number
  else {
    throw Failure(
      "Enter \(whole ? "a whole number" : "a number") from 0 to \(Int(max)) for \(label).")
  }
  return number
}

private let printOutcomes = ["in_progress", "success", "partial", "failed"]

private struct PrintTotals: Decodable {
  let total, successes, failures, totalDurationMinutes: Int
  let totalFilament: Double
  let successRate: Double?
}

struct History: View {
  @EnvironmentObject private var bench: Bench
  var modelID: String? = nil
  var printerID: String? = nil
  @State var outcome = ""
  @State private var totals: PrintTotals?
  private var scope: [String: String] {
    if let printerID { return ["printerId": printerID] }
    return modelID.map { ["modelPublicId": $0] } ?? [:]
  }
  private var query: [String: String] {
    var params = scope
    if !outcome.isEmpty { params["status"] = outcome }
    return params
  }
  private func refreshTotals() async {
    guard printerID == nil else { return }
    let value: PrintTotals? = try? await bench.api.get("prints/stats", scope)
    if !Task.isCancelled { totals = value }
  }
  var body: some View {
    VStack(spacing: 0) {
      HStack {
        Text("Result").font(.subheadline)
        Spacer()
        Picker("Result", selection: $outcome) {
          Text("All prints").tag("")
          ForEach(printOutcomes, id: \.self) {
            Text($0.replacingOccurrences(of: "_", with: " ").capitalized)
          }
        }.labelsHidden().accessibilityLabel("Filter prints")
      }.padding(.horizontal, 16)
      Feed(path: "prints", query: query, panels: true, refreshed: refreshTotals) { [totals] (runs: [Run]) in
        if outcome.isEmpty, let totals {
          VStack(alignment: .leading, spacing: 6) {
            Text("\(totals.total) \(totals.total == 1 ? "print" : "prints")")
              .font(.headline)
            TagLayout {
              if let rate = totals.successRate {
                Text("\(rate.formatted(.percent.precision(.fractionLength(0)))) success rate")
              }
              Text("\(totals.successes) successful")
              Text("\(totals.failures) failed")
            }
            TagLayout {
              Label("\(totals.totalDurationMinutes) min", systemImage: "clock")
              Label("\(totals.totalFilament.formatted()) g", systemImage: "scalemass")
            }.labelStyle(CardLabel())
          }.font(.subheadline).workshopRow()
        }
        ForEach(runs) { run in
          NavigationLink {
            PrintEditor(run: run)
          } label: {
            VStack(alignment: .leading, spacing: 8) {
              HStack(alignment: .firstTextBaseline) {
                Text(run.model.name).font(.body.weight(.semibold)).foregroundStyle(Color.ink)
                Spacer(minLength: 4)
                Badge(
                  text: run.status,
                  color: run.status == "success"
                    ? .positive
                    : run.status == "failed" ? .critical : run.status == "partial" ? .warning : .bench
                )
              }
              if let printer = run.printerName {
                Label(printer, systemImage: "printer").font(.subheadline)
              }
              TagLayout {
                if let date = Date(timestamp: run.createdAt) {
                  Text(date, format: .dateTime.day().month(.abbreviated).year())
                } else {
                  Text(String(run.createdAt.prefix(10)))
                }
                if let minutes = run.durationMinutes {
                  Label("\(minutes) min", systemImage: "clock")
                }
                if let grams = run.filamentUsed {
                  Label("\(grams.formatted()) g", systemImage: "scalemass")
                }
              }.font(.caption.monospacedDigit())
            }.labelStyle(CardLabel()).foregroundStyle(Color.muted)
          }.workshopRow()
        }
      }.id(query)
    }
    // Totals belong to the history screen. Replacing the filtered feed must not cancel them.
    .task(id: bench.revision) { await refreshTotals() }
  }
}
struct PrintEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let model: Model?
  let run: Run?
  let template: Run?
  @State var status: String
  @State var printer: String
  @State var notes: String
  @State private var fields: [String: String]
  @State private var lines: [SpoolLine]
  @State private var files: [Part] = []
  @State private var fileError = false
  @State private var start: Date?
  @State private var finish: Date?
  @State private var rating: Int
  private var edit: Bool { bench.can("print:write") }
  private static func initial(_ run: Run?) -> [String: String] {
    var fields = run?.settings?.mapValues(\.text) ?? [:]
    fields["fileId"] = run?.file?.id
    fields["durationMinutes"] = run?.durationMinutes.map { String($0) }
    fields["filamentUsed"] = run?.filamentUsed.map { String($0) }
    return fields
  }
  @State var choosing = false
  init(model: Model? = nil, run: Run? = nil, template: Run? = nil) {
    self.template = template
    self.model = model
    self.run = run
    _status = State(initialValue: run?.status ?? "success")
    _printer = State(initialValue: (run ?? template)?.printerName ?? "")
    _notes = State(initialValue: run?.notes ?? "")
    var fields = Self.initial(run ?? template)
    if template != nil {
      fields["durationMinutes"] = nil
      fields["filamentUsed"] = nil
    }
    _fields = State(initialValue: fields)
    _lines = State(initialValue: run?.lines ?? [])
    _start = State(initialValue: run?.startedAt.flatMap(Date.init(timestamp:)))
    _finish = State(initialValue: run?.finishedAt.flatMap(Date.init(timestamp:)))
    _rating = State(initialValue: run?.rating ?? 0)
  }

  private func binding(_ key: String) -> Binding<String> {
    Binding(get: { fields[key] ?? "" }, set: { fields[key] = $0 })
  }

  private func field(_ label: String, _ key: String, numeric: Bool = false) -> some View {
    LabeledContent(label) {
      TextField("Optional", text: binding(key))
        .multilineTextAlignment(.trailing).keyboardType(numeric ? .decimalPad : .default)
        .accessibilityLabel(label).disabled(!edit)
    }
  }

  private func choice(_ label: String, _ key: String, _ options: [String]) -> some View {
    Picker(label, selection: binding(key)) {
      Text("Not recorded").tag("")
      ForEach(options, id: \.self) { value in
        Text(
          value == "true"
            ? "Yes"
            : value == "false" ? "No" : value.replacingOccurrences(of: "_", with: " ").capitalized
        )
        .tag(value)
      }
      if let value = fields[key], !value.isEmpty, !options.contains(value) {
        Text(value).tag(value)
      }
    }.disabled(!edit)
  }

  @ViewBuilder private func time(_ label: String, _ date: Binding<Date?>) -> some View {
    if let current = date.wrappedValue {
      DatePicker(
        label,
        selection: Binding(get: { date.wrappedValue ?? current }, set: { date.wrappedValue = $0 }))
      if edit { Button("Clear " + label.lowercased()) { date.wrappedValue = nil } }
    } else if edit {
      Button("Set " + label.lowercased()) { date.wrappedValue = .now }
    } else {
      LabeledContent(label, value: "Not recorded")
    }
  }

  private var settings: some View {
    Section("Print settings") {
      field("Material", "material")
      field("Colour (#RRGGBB)", "colorHex")
      field("Layer height (mm)", "layerHeightMm", numeric: true)
      field("Nozzle (mm)", "nozzleMm", numeric: true)
      choice(
        "Nozzle type", "nozzleType",
        ["brass", "hardened_steel", "ruby", "tungsten_carbide", "other"])
      DisclosureGroup("Filament details") {
        field("Brand", "filamentBrand")
        field("Colour name", "colorName")
        field("Nozzle (°C)", "nozzleTempC", numeric: true)
        field("Bed (°C)", "bedTempC", numeric: true)
      }
      DisclosureGroup("Slicer settings") {
        field("Slicer", "slicerName")
        field("Version", "slicerVersion")
        field("Profile", "slicerProfile")
        field("Infill (%)", "infillPercent", numeric: true)
        field("Walls", "wallCount", numeric: true)
        choice("Supports", "supports", ["true", "false"])
        choice("Bed adhesion", "adhesion", ["none", "skirt", "brim", "raft"])
      }
    }
  }

  private func payload() throws -> [String: Any] {
    let old = Self.initial(run)
    var body: [String: Any] = [:]
    if let model { body["modelPublicId"] = model.id }
    if let template { body["modelPublicId"] = template.model.publicId }
    if status != run?.status { body["status"] = status }
    if printer != (run?.printerName ?? "") { body["printerName"] = printer.nullable }
    if notes != (run?.notes ?? "") { body["notes"] = notes.nullable }
    if rating != (run?.rating ?? 0) { body["rating"] = rating == 0 ? NSNull() : rating as Any }
    let datesChanged =
      start != run?.startedAt.flatMap(Date.init(timestamp:))
      || finish != run?.finishedAt.flatMap(Date.init(timestamp:))
    if datesChanged {
      if let start, let finish, finish < start {
        throw Failure("Finish time must follow start time.")
      }
      body["startedAt"] = start?.ISO8601Format() as Any? ?? NSNull()
      body["finishedAt"] = finish?.ISO8601Format() as Any? ?? NSNull()
    }
    let limits = [
      "layerHeightMm": 10.0, "nozzleMm": 10, "nozzleTempC": 600, "bedTempC": 200,
      "infillPercent": 100, "wallCount": 100, "durationMinutes": 100000, "filamentUsed": 100000,
    ]
    var settings: [String: Any] = [:]
    for (key, value) in fields where value != (old[key] ?? "") {
      if key == "filamentUsed" && !lines.isEmpty { continue }
      var item: Any = value.nullable
      if !value.clean.isEmpty {
        if let limit = limits[key] {
          item = try decimal(
            value, key, max: limit, whole: key == "wallCount" || key == "durationMinutes")
        }
        if key == "supports" { item = value == "true" }
        if key == "colorHex",
          value.clean.range(of: "^#[0-9a-fA-F]{6}$", options: .regularExpression) == nil
        {
          throw Failure("Enter a colour like #0088FF.")
        }
      }
      if ["fileId", "durationMinutes", "filamentUsed"].contains(key) {
        body[key] = item
      } else {
        settings[key] = item
      }
    }
    if !settings.isEmpty { body["settings"] = settings }
    if let start, let finish, fields["durationMinutes", default: ""].clean.isEmpty,
      datesChanged || body["durationMinutes"] != nil
    {
      body["durationMinutes"] = Int((finish.timeIntervalSince(start) / 60).rounded())
    }
    if lines != (run?.lines ?? []) {
      body["filamentUsage"] = try lines.map { line -> [String: Any] in
        let weight = try decimal(line.grams, "spool weight")
        guard weight > 0 else { throw Failure("Enter positive grams for every spool.") }
        return ["spoolId": line.id, "grams": weight]
      }
    }
    return body
  }
  var body: some View {
    Form {
      if let link = (run ?? template)?.model, bench.can("model:read") {
        NavigationLink(link.name) { ModelScreen(id: link.publicId) }
      } else {
        Text(model?.name ?? (run ?? template)?.model.name ?? "")
      }
      if template != nil {
        Text("New log using the saved setup. Record fresh times and spool usage. Saving does not start a printer.")
          .font(.footnote).foregroundStyle(.secondary)
      }
      Section("Print details") {
        Picker("Result", selection: $status) {
          ForEach(printOutcomes, id: \.self) {
            Text($0.replacingOccurrences(of: "_", with: " ").capitalized)
          }
        }
        LabeledContent("Printer") {
          TextField("Optional", text: $printer).multilineTextAlignment(.trailing)
        }
        Picker("File printed", selection: binding("fileId")) {
          Text("Not recorded").tag("")
          if let file = (run ?? template)?.file, !files.contains(where: { $0.id == file.id }) {
            Text(file.filename ?? "Recorded file").tag(file.id)
          }
          ForEach(files) { Text($0.filename).tag($0.id) }
        }
        if fileError {
          Text("Couldn’t load model files. The saved selection is still available.").font(.caption)
        }
        Picker("Rating", selection: $rating) {
          Text("Not rated").tag(0)
          ForEach(1...5, id: \.self) {
            Text(String(repeating: "★", count: $0)).accessibilityLabel("\($0) stars")
          }
        }
      }.disabled(!bench.can("print:write"))
      Section("Notes") {
        TextField("Add notes about this print", text: $notes, axis: .vertical)
          .accessibilityIdentifier("print-notes")
          .lineLimit(3...10).disabled(!bench.can("print:write"))
      }
      Section("Photos") {
        if let run {
          NavigationLink("Print photos") { PrintPhotos(run: run) }
        } else {
          Text("Save this print, then open it in Prints to add photos.").foregroundStyle(.secondary)
        }
      }
      Section("Timing") {
        time("Started", $start)
        time("Finished", $finish)
        field("Duration (min)", "durationMinutes", numeric: true)
        Text("Leave duration blank to calculate it from both times.").font(.caption)
          .foregroundStyle(.secondary)
      }.disabled(!edit)
      Section("Spools used") {
        if lines.isEmpty { field("Filament used (g)", "filamentUsed", numeric: true) }
        ForEach($lines) { $line in
          LabeledContent(line.name) {
            TextField("Grams", text: $line.grams).keyboardType(.decimalPad).multilineTextAlignment(
              .trailing)
          }.disabled(!edit)
          if edit { Button("Remove spool") { lines.removeAll { $0.id == line.id } } }
        }
        if edit && bench.can("filament:read") && lines.count < 16 {
          Button("Add spool") { choosing = true }
        }
        if !lines.isEmpty {
          Text("Finished prints deduct these grams from stock, including failed prints.").font(
            .caption)
        }
      }
      settings
      if let run, edit || bench.can("queue:write") {
        Section("Print again") {
          if bench.can("queue:write") {
            NavigationLink("Queue again") { RequestEditor(template: run) }
          }
          if edit {
            NavigationLink("Log another print") { PrintEditor(template: run) }
          }
          Text("Review a new draft. Nothing is sent to the printer.").font(.footnote)
        }
      }
      if let run, run.status == "in_progress" {
        TrackButton(target: .init(source: .prints, id: run.id, name: run.model.name))
      }
    }.scrollDismissesKeyboard(.immediately).pocketTitle(run == nil ? "Log print" : "Print details")
      .toolbar {
        if edit {
          ToolbarItem(placement: .confirmationAction) {
            Action("Save print") {
              let body = try payload()
              if !body.isEmpty {
                try await bench.write(
                  run.map { "prints/" + $0.id } ?? "prints", body,
                  method: run == nil ? "POST" : "PATCH")
              }
              dismiss()
            }
          }
        }
      }
      .task {
        if let model {
          files = model.files ?? []
        } else if let run = run ?? template, edit, bench.can("model:read") {
          do {
            let detail: Model = try await bench.api.get("models/" + run.model.publicId)
            files = detail.files ?? []
          } catch { fileError = true }
        }
      }
      .sheet(isPresented: $choosing) {
        NavigationStack {
          Feed(path: "filaments") { (items: [Filament]) in
            ForEach(items) { item in
              NavigationLink(item.name) {
                Feed(path: "filaments/" + item.id + "/spools") { (spools: [Spool]) in
                  ForEach(spools.filter { spool in !lines.contains { $0.id == spool.id } }) { s in
                    Button("\(s.name) · \(s.remaining.formatted()) g") {
                      use(item, s)
                    }
                  }
                }.pocketTitle(item.name)
              }
            }
          }.pocketTitle("Choose filament").toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { choosing = false } }
            ToolbarItem(placement: .primaryAction) {
              NavigationLink {
                ScanSpool { item, spool in use(item, spool) }
              } label: {
                Label("Scan a label", systemImage: "barcode.viewfinder")
              }
            }
          }
        }
      }
  }

  private func use(_ filament: Filament, _ spool: Spool) {
    choosing = false
    // It may be scanned when it is already in the list.
    guard !lines.contains(where: { $0.id == spool.id }) else { return }
    lines.append(
      SpoolLine(
        id: spool.id, name: filament.name + " · " + spool.name,
        grams: lines.isEmpty ? fields["filamentUsed"] ?? "" : ""))
    if fields["material", default: ""].isEmpty { fields["material"] = filament.material }
    if fields["colorHex", default: ""].isEmpty { fields["colorHex"] = filament.colorHex }
  }
}

private struct PrintPhotos: View {
  @EnvironmentObject var bench: Bench
  let run: Run
  private struct Photo: Identifiable, Decodable {
    let id: String
    let caption: String?
  }
  @State private var photos: [Photo]?
  @State private var loadFailure: String?
  @State private var uploadKey = UUID()
  @State private var uploading = false
  @State private var selection: PhotosPickerItem?
  @State private var jpeg: Data?
  @State private var message = ""
  @State private var refresh = 0
  private var path: String { "prints/" + run.id + "/photos" }

  var body: some View {
    VStack {
      Text(run.model.name).font(.headline)
      if bench.can("print:write") && (bench.api.isDemo || photos != nil) {
        PhotosPicker("Choose photo", selection: $selection, matching: .images)
          .disabled(uploading)
          .task(id: selection) {
            jpeg = nil
            guard let selection else { return }
            do {
              guard let bytes = try await selection.loadTransferable(type: Data.self),
                let source = CGImageSourceCreateWithData(bytes as CFData, nil),
                let image = CGImageSourceCreateThumbnailAtIndex(
                  source, 0,
                  [
                    kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceCreateThumbnailWithTransform: true,
                    kCGImageSourceThumbnailMaxPixelSize: 3072,
                  ] as CFDictionary),
                let data = UIImage(cgImage: image).jpegData(compressionQuality: 0.9)
              else { throw Failure("Choose a readable image.") }
              try Task.checkCancellation()
              uploadKey = UUID()
              jpeg = data
              message = ""
            } catch { if !Task.isCancelled { message = error.localizedDescription } }
          }
        if let jpeg {
          HStack {
            if let preview = UIImage(data: jpeg) {
              Image(uiImage: preview).resizable().scaledToFit().frame(height: 80)
                .accessibilityLabel("Selected print photo")
            }
            Action(bench.api.isDemo ? "Add to demo" : "Upload to this print") {
              if bench.api.isDemo {
                bench.demoPhotos[run.id, default: []].append(jpeg)
              } else {
                uploading = true
                defer { uploading = false }
                let bytes = try await bench.api.data(path, method: "POST", photo: (jpeg, uploadKey))
                struct Receipt: Decodable { let id: String }
                let _: Receipt = try bench.api.decode(bytes)
                refresh += 1
              }
              selection = nil
              self.jpeg = nil
              message = "Photo added to this print."
            }
          }
        }
      }
      if !message.isEmpty { Text(message).font(.footnote) }
      if bench.api.isDemo {
        ScrollView {
          ForEach(Array((bench.demoPhotos[run.id] ?? []).enumerated()), id: \.offset) { _, data in
            if let image = UIImage(data: data) { Image(uiImage: image).resizable().scaledToFit() }
          }
        }
      } else {
        if let loadFailure {
          Text(loadFailure).foregroundStyle(.secondary)
          Button("Retry") { refresh += 1 }
        }
        if let photos {
          if photos.isEmpty {
            ContentUnavailableView("No photos yet", systemImage: "photo.on.rectangle")
          } else {
            ScrollView {
              LazyVStack(spacing: 16) {
                ForEach(photos) { photo in
                  PrintPhotoImage(path: path + "/" + photo.id, caption: photo.caption)
                }
              }
            }.refreshable { await load() }
          }
        } else if loadFailure == nil {
          ProgressView()
        }
      }
    }.padding().pocketTitle("Print photos")
      .task(id: refresh) { if !bench.api.isDemo { await load() } }
  }

  private func load() async {
    loadFailure = nil
    do { photos = try await bench.api.every(path) } catch {
      if !Task.isCancelled { loadFailure = error.localizedDescription }
    }
  }
}

private struct PrintPhotoImage: View {
  @EnvironmentObject var bench: Bench
  let path: String
  let caption: String?
  @State private var image: UIImage?
  @State private var failed = false
  @State private var retry = 0

  var body: some View {
    VStack {
      if let image {
        Image(uiImage: image).resizable().scaledToFit().accessibilityLabel(caption ?? "Print photo")
        if let caption { Text(caption).font(.caption) }
      } else if failed {
        Button("Retry photo") { retry += 1 }
      } else {
        ProgressView().frame(height: 180)
      }
    }.task(id: retry) {
      failed = false
      do {
        let data = try await bench.api.data(path)
        image = UIImage(data: data)
        failed = image == nil
      } catch { if !Task.isCancelled { failed = true } }
    }.onDisappear { image = nil }
  }
}
