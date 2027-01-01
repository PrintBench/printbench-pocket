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

struct ScanResult: Decodable {
  let kind: String
  let barcode: String?
  let spool: Spool?
  let filament: Filament?
  let matches: [ScanMatch]

  enum Step: Hashable {
    /// Another roll of a filament, like the last one with this barcode.
    case another(Filament, last: Spool, barcode: String, others: [ScanMatch])
    case add(ScanMatch, barcode: String)
    case choose([ScanMatch], barcode: String)
    case unknown(barcode: String, archived: String?)
    case pick(barcode: String)
    case catalogue(barcode: String)
    case manual(barcode: String)
    case spool(Spool)
  }

  func next() throws -> Step {
    if kind == "spool", let spool { return .spool(spool) }
    if kind == "unused_label" {
      throw Failure("That label isn’t on a spool. Scan the barcode on the box to add a roll.")
    }
    guard let barcode else {
      throw Failure("PrintBench can’t save that code. Use the barcode with a number under it.")
    }
    let archived = filament?.archived == true
    if let filament, let spool, !archived {
      return .another(
        filament, last: spool, barcode: barcode,
        others: matches.filter { $0.filamentId != filament.id })
    }
    if matches.count == 1 { return .add(matches[0], barcode: barcode) }
    if !matches.isEmpty { return .choose(matches, barcode: barcode) }
    return .unknown(barcode: barcode, archived: archived ? filament?.name : nil)
  }
}

/// Boxes also carry serial numbers, shipping labels and links to a shop. Only a
/// retail barcode or a PrintBench label is worth stopping for.
func scannable(_ code: String) -> Bool {
  if code.contains("://") { return code.contains("/s/") }
  return [8, 12, 13].contains(code.count) && code.allSatisfy { $0.isASCII && $0.isNumber }
}

struct ScanRolls: View {
  @EnvironmentObject private var bench: Bench
  @Environment(\.dismiss) private var dismiss
  @State private var path: [ScanResult.Step] = []
  /// Off once something is read. A box left in view would otherwise be read again straight away.
  @State private var watching = true
  @State private var busy = false
  @State private var saved = false
  @State private var typed = ""
  @State private var failure: String?

  var body: some View {
    NavigationStack(path: $path) {
      Form {
        Section {
          if watching && path.isEmpty {
            CodeCamera { code in Task { await look(code) } }
          } else if busy {
            ProgressView("Looking it up…").frame(maxWidth: .infinity, minHeight: 120)
          } else {
            Button {
              saved = false
              watching = true
            } label: {
              Label(saved ? "Scan the next roll" : "Scan again", systemImage: "barcode.viewfinder")
                .frame(maxWidth: .infinity, minHeight: 120)
            }
          }
        } header: {
          if saved {
            Label("Saved to your filaments", systemImage: "checkmark.circle").textCase(nil)
              .foregroundStyle(Color.positive)
          }
        }.listRowInsets(EdgeInsets())
        Section {
          TextField("Number under the barcode", text: $typed).autocorrectionDisabled()
            .textInputAutocapitalization(.characters).submitLabel(.search)
            .onSubmit { Task { await look(typed) } }
          Button("Look up") { Task { await look(typed) } }
            .disabled(typed.clean.isEmpty || busy)
        } header: {
          Text("Or type it")
        }
      }.pocketTitle("Scan barcode")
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
    case .another(let filament, let last, let barcode, let others):
      AddRolls(filament: filament, last: last, barcode: barcode, others: others, onSave: finish)
    case .add(let match, let barcode):
      AddRolls(match: match, barcode: barcode, onSave: finish)
    case .choose(let matches, let barcode):
      List {
        Section {
          ForEach(matches) { match in
            NavigationLink(value: ScanResult.Step.add(match, barcode: barcode)) {
              FilamentLabel(
                name: match.name, detail: [match.brand, match.material, match.size],
                hex: match.colorHex)
            }
          }
        } footer: {
          Text("This barcode is used for more than one roll. Choose yours.")
        }
      }.pocketTitle("Which roll is it?")
    case .unknown(let barcode, let archived):
      List {
        Section {
          LabeledContent("Barcode", value: barcode)
          NavigationLink("Choose a filament I have", value: ScanResult.Step.pick(barcode: barcode))
          NavigationLink("Find it in the catalogue", value: ScanResult.Step.catalogue(barcode: barcode))
          NavigationLink("Enter it manually", value: ScanResult.Step.manual(barcode: barcode))
        } footer: {
          Text(
            (archived.map { "Your last roll was \($0), which is archived. Restore it on the web to use it again. " }
              ?? "") + "Tell PrintBench what this is once and it will know the barcode next time.")
        }
      }.pocketTitle("New barcode")
    case .pick(let barcode):
      Feed(path: "filaments") { (items: [Filament]) in
        ForEach(items) { item in
          NavigationLink {
            AddRolls(filament: item, barcode: barcode, onSave: finish)
          } label: {
            FilamentLabel(name: item.name, detail: [item.brand, item.material], hex: item.colorHex)
          }
        }
      }.pocketTitle("Choose a filament")
    case .catalogue(let barcode): Catalogue(barcode: barcode, onSave: finish)
    case .manual(let barcode): FilamentEditor(barcode: barcode, onSave: finish)
    case .spool(let spool): SpoolScreen(spool: spool)
    }
  }

  private func finish() {
    typed = ""
    saved = true
    path = []
  }

  private func look(_ code: String) async {
    guard !busy, !code.clean.isEmpty else { return }
    busy = true
    watching = false
    saved = false
    defer { busy = false }
    do {
      let found: ScanResult = try await bench.api.get("filament-lookup", ["code": code.clean])
      path = [try found.next()]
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
  let barcode: String
  let onSave: () -> Void
  @State private var stock: NewStock

  init(
    filament: Filament? = nil, last: Spool? = nil, match: ScanMatch? = nil, barcode: String,
    others: [ScanMatch] = [], onSave: @escaping () -> Void
  ) {
    self.filament = filament
    self.match = match
    self.others = others
    self.barcode = barcode
    self.onSave = onSave
    var stock = NewStock()
    stock.minimum = 1
    stock.barcode = barcode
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
            "It’s a different colour", value: ScanResult.Step.choose(others, barcode: barcode))
        }
      } footer: {
        Text(
          match != nil && match?.filamentId == nil
            ? "From the catalogue. It will be added to your filaments."
            : "You have this filament. The rolls will be added to it.")
      }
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
        onSave()
      }.disabled(!stock.isValid)
    }.pocketTitle("Add rolls")
  }
}

private struct CodeCamera: View {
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
          CodeScanner(found: found).frame(height: 300)
            .accessibilityLabel("Camera. Point it at the barcode on the box.")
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
  let found: (String) -> Void

  final class Coordinator: NSObject, DataScannerViewControllerDelegate {
    let found: (String) -> Void
    private var done = false
    init(_ found: @escaping (String) -> Void) { self.found = found }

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
        guard let code = item.payloadStringValue, scannable(code) else { continue }
        done = true
        scanner.stopScanning()
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        return found(code)
      }
    }
  }

  func makeCoordinator() -> Coordinator { Coordinator(found) }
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
