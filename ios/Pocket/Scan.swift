import AVFoundation
import SwiftUI
import VisionKit

/// What the catalogue sells under a barcode, ready to become a filament and its spools.
struct ScanMatch: Decodable, Identifiable, Hashable {
  /// A filament already on the server in this colour. Spools are added to it.
  let filamentId: String?
  let catalogVariantUuid, catalogSizeUuid, name, brand, material, colorName: String
  let colorHex: String?
  let diameterMm: Double
  let nozzleTempC, bedTempC, nominalWeight, emptyWeight: Double?
  var id: String { catalogSizeUuid }
  var size: String? { nominalWeight.map { $0.formatted() + " g" } }
}

/// What was scanned on the way to adding a roll, to save with it.
struct Scanned: Hashable {
  var barcode: String?
  /// A blank label that is going on the roll.
  var label: String?
}

struct ScanResult: Decodable {
  let kind: String
  let code, barcode: String?
  let spool: Spool?
  let filament: Filament?
  let matches: [ScanMatch]

  enum Step: Hashable {
    /// Another roll of a filament, like the last one with this barcode.
    case another(Filament, last: Spool, Scanned, others: [ScanMatch])
    case add(ScanMatch, Scanned)
    case choose([ScanMatch], Scanned)
    case unknown(Scanned, archived: String?)
    case pick(Scanned)
    case catalogue(Scanned)
    case manual(Scanned)
    case label(String)
    case attach(String)
    case spool(Spool)
  }

  /// `label` is a blank one scanned just before, which goes on whatever this is.
  func next(label: String?) throws -> Step {
    if kind == "spool", let spool {
      if label != nil {
        throw Failure("That is the label of a roll you have. Scan the barcode on the new roll’s box.")
      }
      return .spool(spool)
    }
    if kind == "unused_label", let code { return .label(code) }
    guard let barcode else {
      throw Failure("PrintBench can’t save that code. Use the barcode with a number under it.")
    }
    let scanned = Scanned(barcode: barcode, label: label)
    let archived = filament?.archived == true
    if let filament, let spool, !archived {
      return .another(
        filament, last: spool, scanned, others: matches.filter { $0.filamentId != filament.id })
    }
    if matches.count == 1 { return .add(matches[0], scanned) }
    if !matches.isEmpty { return .choose(matches, scanned) }
    return .unknown(scanned, archived: archived ? filament?.name : nil)
  }
}

/// Boxes also carry serial numbers, shipping labels and links to a shop. Only a
/// retail barcode or a PrintBench label is worth stopping for.
func scannable(_ code: String) -> Bool {
  if code.contains("://") { return code.contains("/s/") }
  return [8, 12, 13].contains(code.count) && code.allSatisfy { $0.isASCII && $0.isNumber }
}

/// The camera, and a box to type in for when it can’t be used.
private struct ScanPane: View {
  /// Off once something is read. A box left in view would otherwise be read again straight away.
  @Binding var watching: Bool
  @Binding var typed: String
  let busy: Bool
  var again = "Scan again"
  var ignoring: String?
  let look: (String) async -> Void

  var body: some View {
    Section {
      if watching {
        CodeCamera(ignoring: ignoring) { code in Task { await look(code) } }
      } else if busy {
        ProgressView("Looking it up…").frame(maxWidth: .infinity, minHeight: 120)
      } else {
        Button {
          watching = true
        } label: {
          Label(again, systemImage: "barcode.viewfinder")
            .frame(maxWidth: .infinity, minHeight: 120)
        }
      }
    }.listRowInsets(EdgeInsets())
    Section {
      TextField("Number or label code", text: $typed).autocorrectionDisabled()
        .textInputAutocapitalization(.characters).submitLabel(.search)
        .onSubmit { Task { await look(typed) } }
      Button("Look up") { Task { await look(typed) } }.disabled(typed.clean.isEmpty || busy)
    } header: {
      Text("Or type it")
    }
  }
}

struct ScanScreen: View {
  @EnvironmentObject private var bench: Bench
  @Environment(\.dismiss) private var dismiss
  @State private var path: [ScanResult.Step] = []
  @State private var watching = true
  @State private var busy = false
  @State private var typed = ""
  @State private var failure: String?
  /// What was just done, until the next scan.
  @State private var notice: String?
  /// A blank label waiting for its roll’s box to be scanned.
  @State private var label: String?
  /// Rolls just added, which can each have a label scanned onto them.
  @State private var added: [Spool] = []
  @State private var labelling = false
  /// The label just used is still in view when the next one is wanted.
  @State private var lastLabel: String?

  var body: some View {
    NavigationStack(path: $path) {
      Form {
        if let notice {
          Label(notice, systemImage: "checkmark.circle").foregroundStyle(Color.positive)
        }
        if labelling, let roll = added.first {
          Section {
            Text("Scan a blank label for \(roll.name)").font(.headline)
            Text(added.count == 1 ? "Last one" : "\(added.count) rolls to go")
              .foregroundStyle(Color.muted)
            Button("Stop") { stopLabelling() }
          }
        } else if let label {
          Section {
            Text("Label \(label) goes on the next roll").font(.headline)
            Text("Scan the barcode on its box.").foregroundStyle(Color.muted)
            Button("Don’t use this label") { self.label = nil }
          }
        } else if !added.isEmpty {
          Button(added.count == 1 ? "Put a label on it" : "Put labels on them") {
            notice = nil
            labelling = true
            watching = true
          }
        }
        ScanPane(
          watching: Binding(get: { watching && path.isEmpty }, set: { watching = $0 }),
          typed: $typed, busy: busy, again: added.isEmpty ? "Scan again" : "Scan the next roll",
          ignoring: labelling ? lastLabel : nil, look: look)
      }.pocketTitle("Scan")
        .toolbar {
          ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
        }
        .navigationDestination(for: ScanResult.Step.self) { step in screen(step) }
        .alert(
          "Couldn’t use that code",
          isPresented: Binding(get: { failure != nil }, set: { if !$0 { failure = nil } })
        ) {
          Button("OK") {}
        } message: {
          Text(failure ?? "")
        }
    }
  }

  @ViewBuilder private func screen(_ step: ScanResult.Step) -> some View {
    switch step {
    case .another(let filament, let last, let scanned, let others):
      AddRolls(filament: filament, last: last, scanned: scanned, others: others, onSave: finish)
    case .add(let match, let scanned):
      AddRolls(match: match, scanned: scanned, onSave: finish)
    case .choose(let matches, let scanned):
      List {
        Section {
          ForEach(matches) { match in
            NavigationLink(value: ScanResult.Step.add(match, scanned)) {
              FilamentLabel(
                name: match.name, detail: [match.brand, match.material, match.size],
                hex: match.colorHex)
            }
          }
        } footer: {
          Text("This barcode is used for more than one roll. Choose yours.")
        }
      }.pocketTitle("Which roll is it?")
    case .unknown(let scanned, let archived):
      List {
        Section {
          LabeledContent("Barcode", value: scanned.barcode ?? "")
          choices(scanned)
        } footer: {
          Text(
            (archived.map { "Your last roll was \($0), which is archived. Restore it on the web to use it again. " }
              ?? "") + "Tell PrintBench what this is once and it will know the barcode next time.")
        }
      }.pocketTitle("New barcode")
    case .pick(let scanned):
      Feed(path: "filaments") { (items: [Filament]) in
        ForEach(items) { item in
          NavigationLink {
            AddRolls(filament: item, scanned: scanned, onSave: finish)
          } label: {
            FilamentLabel(name: item.name, detail: [item.brand, item.material], hex: item.colorHex)
          }
        }
      }.pocketTitle("Choose a filament")
    case .catalogue(let scanned): Catalogue(scanned: scanned, onSave: finish)
    case .manual(let scanned): FilamentEditor(scanned: scanned, onSave: finish)
    case .label(let code):
      List {
        Section {
          LabeledContent("Label", value: code)
        } footer: {
          Text("This label isn’t on a roll yet.")
        }
        if bench.can("filament:write") {
          Section("Add a new roll") {
            Button("Scan its box") {
              label = code
              path = []
              watching = true
            }
            choices(Scanned(label: code))
          }
          Section {
            NavigationLink("Put it on a spool I have", value: ScanResult.Step.attach(code))
          }
        }
      }.pocketTitle("New label")
    case .attach(let code):
      AttachLabel(code: code) { spool in
        path = []
        label = nil
        notice = "Label \(code) is on \(spool.name)"
      }
    case .spool(let spool): SpoolScreen(spool: spool)
    }
  }

  @ViewBuilder private func choices(_ scanned: Scanned) -> some View {
    NavigationLink("Choose a filament I have", value: ScanResult.Step.pick(scanned))
    NavigationLink("Find it in the catalogue", value: ScanResult.Step.catalogue(scanned))
    NavigationLink("Enter it manually", value: ScanResult.Step.manual(scanned))
  }

  private func finish(_ spools: [Spool]) {
    notice = "Saved to your filaments"
    // A roll whose label was scanned first has it already.
    added = path.contains(where: \.hasLabel) ? [] : spools
    label = nil
    path = []
  }

  private func stopLabelling() {
    labelling = false
    added = []
    lastLabel = nil
    watching = false
  }

  private func look(_ code: String) async {
    guard !busy, !code.clean.isEmpty else { return }
    busy = true
    watching = false
    notice = nil
    defer { busy = false }
    do {
      let found: ScanResult = try await bench.api.get("filament-lookup", ["code": code.clean])
      typed = ""
      if labelling {
        try await putLabel(found, scanned: code)
      } else {
        path = [try found.next(label: label)]
        added = []
      }
    } catch { failure = error.localizedDescription }
  }

  private func putLabel(_ found: ScanResult, scanned: String) async throws {
    guard let roll = added.first else { return }
    if let other = found.spool, found.kind == "spool" {
      throw Failure("That label is already on \(other.name). Scan one that hasn’t been used.")
    }
    guard found.kind == "unused_label", let code = found.code else {
      throw Failure("That isn’t a PrintBench label. Scan one you have printed.")
    }
    try await bench.write("spools/" + roll.id, ["code": code], method: "PATCH")
    lastLabel = scanned
    added.removeFirst()
    notice = "Label \(code) is on \(roll.name)"
    if added.isEmpty { stopLabelling() } else { watching = true }
  }
}

extension ScanResult.Step {
  fileprivate var hasLabel: Bool {
    switch self {
    case .another(_, _, let scanned, _), .add(_, let scanned), .choose(_, let scanned),
      .unknown(let scanned, _), .pick(let scanned), .catalogue(let scanned), .manual(let scanned):
      scanned.label != nil
    default: false
    }
  }
}

private struct AttachLabel: View {
  @EnvironmentObject private var bench: Bench
  let code: String
  let done: (Spool) -> Void
  @State private var chosen: Spool?
  @State private var failure: String?

  var body: some View {
    Feed(path: "filaments") { (items: [Filament]) in
      ForEach(items) { item in
        NavigationLink {
          Feed(path: "filaments/" + item.id + "/spools") { (spools: [Spool]) in
            ForEach(spools) { spool in
              Button("\(spool.name) · \(spool.remaining.formatted()) g") { chosen = spool }
            }
          }.pocketTitle(item.name)
            .alert(
              "Put label \(code) on “\(chosen?.name ?? "")”?",
              isPresented: Binding(get: { chosen != nil }, set: { if !$0 { chosen = nil } }),
              presenting: chosen
            ) { spool in
              Button("Use this label") {
                Task {
                  do {
                    try await bench.write("spools/" + spool.id, ["code": code], method: "PATCH")
                    done(spool)
                  } catch { failure = error.localizedDescription }
                }
              }
              Button("Cancel", role: .cancel) {}
            } message: { _ in
              Text("If you have already put a label on this spool, the old one will stop working.")
            }
        } label: {
          FilamentLabel(name: item.name, detail: [item.brand, item.material], hex: item.colorHex)
        }
      }
    }.pocketTitle("Choose a spool")
      .alert(
        "Couldn’t use that label",
        isPresented: Binding(get: { failure != nil }, set: { if !$0 { failure = nil } })
      ) {
        Button("OK") {}
      } message: {
        Text(failure ?? "")
      }
  }
}

/// Finds one spool by its label, for a print log.
struct ScanSpool: View {
  @EnvironmentObject private var bench: Bench
  let found: (Filament, Spool) -> Void
  @State private var watching = true
  @State private var busy = false
  @State private var typed = ""
  @State private var failure: String?

  var body: some View {
    Form {
      if let failure { Text(failure).foregroundStyle(.red) }
      ScanPane(watching: $watching, typed: $typed, busy: busy, look: look)
    }.pocketTitle("Scan a label")
  }

  private func look(_ code: String) async {
    guard !busy, !code.clean.isEmpty else { return }
    busy = true
    watching = false
    failure = nil
    defer { busy = false }
    do {
      let result: ScanResult = try await bench.api.get("filament-lookup", ["code": code.clean])
      guard result.kind == "spool", let spool = result.spool, let filament = result.filament else {
        throw Failure("That isn’t the label of a spool. Scan the PrintBench label on the roll.")
      }
      guard spool.archived != true else { throw Failure("\(spool.name) is archived.") }
      found(filament, spool)
    } catch { failure = error.localizedDescription }
  }
}

private struct FilamentLabel: View {
  let name: String
  let detail: [String?]
  let hex: String?
  var body: some View {
    HStack(spacing: 12) {
      Circle().fill(Color.filament(hex)).frame(width: 30, height: 30)
        .overlay(Circle().stroke(.secondary.opacity(0.24))).accessibilityHidden(true)
      VStack(alignment: .leading, spacing: 3) {
        Text(name).font(.body.weight(.semibold))
        Text(detail.compactMap { $0 }.joined(separator: " · ")).font(.footnote)
          .foregroundStyle(Color.muted)
      }
    }.accessibilityElement(children: .combine)
  }
}

private struct AddRolls: View {
  @EnvironmentObject private var bench: Bench
  let filament: Filament?
  let match: ScanMatch?
  let others: [ScanMatch]
  let scanned: Scanned
  let onSave: ([Spool]) -> Void
  @State private var stock: NewStock

  init(
    filament: Filament? = nil, last: Spool? = nil, match: ScanMatch? = nil, scanned: Scanned,
    others: [ScanMatch] = [], onSave: @escaping ([Spool]) -> Void
  ) {
    self.filament = filament
    self.match = match
    self.others = others
    self.scanned = scanned
    self.onSave = onSave
    var stock = NewStock(scanned)
    stock.filamentID = filament?.id ?? match?.filamentId
    stock.sizeID = match?.catalogSizeUuid ?? last?.catalogSizeUuid
    stock.full = match?.nominalWeight ?? last?.nominalWeight ?? 1000
    stock.tare = match?.emptyWeight ?? last?.emptyWeight
    stock.cost = last?.purchaseCost
    stock.low = last?.lowStockThreshold
    stock.place = last?.location ?? ""
    _stock = State(initialValue: stock)
  }

  var body: some View {
    Form {
      Section {
        FilamentLabel(
          name: filament?.name ?? match?.name ?? "",
          detail: [filament?.brand ?? match?.brand, filament?.material ?? match?.material],
          hex: filament?.colorHex ?? match?.colorHex)
        if !others.isEmpty {
          NavigationLink(
            "It’s a different colour", value: ScanResult.Step.choose(others, scanned))
        }
      } footer: {
        Text(
          match != nil && match?.filamentId == nil
            ? "From the catalogue. It will be added to your filaments."
            : "You have this filament. The rolls will be added to it.")
      }
      if let label = scanned.label { LabeledContent("Label", value: label) }
      StockFields(stock: $stock)
      Action(stock.count == 1 ? "Add 1 roll" : "Add \(stock.count) rolls") {
        if stock.filamentID == nil, let match {
          struct Created: Decodable { let id: String }
          var body: [String: Any] = [
            "name": match.name, "brand": match.brand, "material": match.material,
            "colorName": match.colorName, "diameterMm": match.diameterMm,
            "catalogVariantUuid": match.catalogVariantUuid,
          ]
          body["colorHex"] = match.colorHex
          body["nozzleTempC"] = match.nozzleTempC.map { Int($0) }
          body["bedTempC"] = match.bedTempC.map { Int($0) }
          let data = try await bench.write("filaments", body)
          stock.filamentID = try JSONDecoder().decode(Created.self, from: data).id
        }
        try await bench.addSpools($stock)
        onSave(stock.added)
      }.disabled(!stock.isValid)
    }.pocketTitle("Add rolls")
  }
}

private struct CodeCamera: View {
  var ignoring: String?
  let found: (String) -> Void
  @State private var allowed: Bool?
  @Environment(\.scenePhase) private var phase
  @Environment(\.openURL) private var openURL

  var body: some View {
    Group {
      if !DataScannerViewController.isSupported {
        note("This device can’t scan barcodes. Type the number instead.")
      } else if allowed == true {
        // The system stops the camera in the background and leaves it stopped, so start afresh.
        if phase == .background {
          Color.black.frame(height: 300)
        } else {
          CodeScanner(ignoring: ignoring, found: found).frame(height: 300)
            .accessibilityLabel("Camera. Point it at the barcode on a box or at a label.")
        }
      } else if allowed == false {
        VStack(spacing: 12) {
          note("Allow camera access to scan barcodes, or type the number.")
          Button("Open Settings") {
            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
          }.buttonStyle(.borderless).padding(.bottom)
        }
      } else {
        ProgressView().frame(maxWidth: .infinity, minHeight: 300)
      }
    }.task {
      guard DataScannerViewController.isSupported else { return }
      allowed = await AVCaptureDevice.requestAccess(for: .video)
    }
  }

  private func note(_ text: String) -> some View {
    Text(text).font(.subheadline).foregroundStyle(Color.muted).padding()
      .frame(maxWidth: .infinity)
  }
}

private struct CodeScanner: UIViewControllerRepresentable {
  let ignoring: String?
  let found: (String) -> Void

  final class Coordinator: NSObject, DataScannerViewControllerDelegate {
    let ignoring: String?
    let found: (String) -> Void
    private var done = false
    init(_ ignoring: String?, _ found: @escaping (String) -> Void) {
      self.ignoring = ignoring
      self.found = found
    }

    func dataScanner(
      _ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]
    ) { read(items, scanner) }
    func dataScanner(
      _ scanner: DataScannerViewController, didUpdate items: [RecognizedItem],
      allItems: [RecognizedItem]
    ) { read(items, scanner) }

    private func read(_ items: [RecognizedItem], _ scanner: DataScannerViewController) {
      guard !done else { return }
      for case .barcode(let item) in items {
        guard let code = item.payloadStringValue, scannable(code), code != ignoring else { continue }
        done = true
        scanner.stopScanning()
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        return found(code)
      }
    }
  }

  func makeCoordinator() -> Coordinator { Coordinator(ignoring, found) }
  func makeUIViewController(context: Context) -> DataScannerViewController {
    let scanner = DataScannerViewController(
      recognizedDataTypes: [.barcode(symbologies: [.ean13, .ean8, .qr])], qualityLevel: .balanced,
      recognizesMultipleItems: true, isHighlightingEnabled: true)
    scanner.delegate = context.coordinator
    return scanner
  }
  func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
    // Starting needs the view on screen, which it is not until this update is over.
    Task { @MainActor in
      if !scanner.isScanning { try? scanner.startScanning() }
    }
  }
  static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
    scanner.stopScanning()
  }
}
