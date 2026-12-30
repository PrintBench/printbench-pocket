import SwiftUI

struct Filament: Identifiable, Decodable {
  let id, name, material: String
  let brand, colorHex: String?
  let remaining: Double
  let spoolCount: Int
  var color: Color { .filament(colorHex) }
  var stock: String {
    switch spoolCount {
    case 0: "No spools"
    case 1: "1 spool"
    default: "\(spoolCount) spools"
    }
  }
}
struct Spool: Identifiable, Decodable {
  let id: String
  let location, label: String?
  let nominalWeight, remaining: Double
  let lowStock: Bool
  var name: String { label ?? "Spool · " + String(id.prefix(6)) }
}
struct Filaments: View {
  enum AddMode: String, Identifiable {
    case manual, catalogue
    var id: String { rawValue }
  }
  @State private var mode: AddMode?
  @State private var pending: Removal?
  @EnvironmentObject var bench: Bench
  var body: some View {
    Feed(path: "filaments", panels: true) { (items: [Filament]) in
      ForEach(items) { item in
        NavigationLink {
          Inventory(item: item)
        } label: {
          HStack(spacing: 14) {
            ZStack {
              Circle().fill(item.color.gradient)
              ForEach(0..<6) { turn in
                Circle().strokeBorder(.black.opacity(0.12), lineWidth: 0.6)
                  .padding(CGFloat(turn) * 2)
              }
              Circle().fill(Color.panel).frame(width: 14, height: 14)
                .overlay { Circle().strokeBorder(Color.ink.opacity(0.2), lineWidth: 2) }
            }.frame(width: 42, height: 42).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 6) {
              Text(item.name).font(.body.weight(.semibold))
              Text(
                [item.brand, item.material, item.stock].compactMap { $0 }.joined(separator: " · ")
              ).font(.footnote).foregroundStyle(Color.muted)
            }
            Spacer(minLength: 0)
            // "0 g" would read as an empty spool rather than none at all.
            if item.spoolCount > 0 {
              Text("\(item.remaining.formatted()) g").font(
                .subheadline.weight(.medium).monospacedDigit())
            }
          }
        }.workshopRow().swipeToDelete(
          .filament(item), pending: $pending, permitted: bench.can("filament:write"))
      }
    }.confirmRemoval($pending).toolbar {
      if bench.can("filament:write") {
        Menu {
          Button {
            mode = .catalogue
          } label: {
            Label("From catalogue", systemImage: "books.vertical")
          }
          Button {
            mode = .manual
          } label: {
            Label("Enter manually", systemImage: "pencil")
          }
        } label: {
          Label("Add filament", systemImage: "plus")
        }
      }
    }.sheet(item: $mode) { choice in
      NavigationStack {
        Group {
          switch choice {
          case .manual: FilamentEditor()
          case .catalogue: Catalogue()
          }
        }.toolbar {
          ToolbarItem(placement: .cancellationAction) { Button("Cancel") { mode = nil } }
        }
      }
    }
  }
}
struct Inventory: View {
  @Environment(\.dismiss) private var dismiss
  @State private var pending: Removal?
  @EnvironmentObject var bench: Bench
  let item: Filament
  var body: some View {
    Feed(path: "filaments/" + item.id + "/spools") { (spools: [Spool]) in
      ForEach(spools) { spool in
        NavigationLink {
          SpoolScreen(spool: spool)
        } label: {
          VStack(alignment: .leading, spacing: 9) {
            HStack {
              Text(spool.name).font(.headline)
              if spool.lowStock { Badge(text: "Low stock", color: .warning) }
            }
            ProgressView(
              value: min(spool.remaining, spool.nominalWeight), total: spool.nominalWeight
            ).tint(item.color)
            Text("\(spool.remaining.formatted()) of \(spool.nominalWeight.formatted()) g").font(
              .subheadline.monospacedDigit())
            if let place = spool.location { Text(place).font(.caption).foregroundStyle(.secondary) }
          }.padding(.vertical, 6)
        }
      }
    }.confirmRemoval($pending) { dismiss() }.pocketTitle(item.name)
      .toolbar {
        if bench.can("filament:write") {
          Menu {
            NavigationLink {
              FilamentEditor(item: item)
            } label: {
              Label("Edit filament", systemImage: "pencil")
            }
            Button(role: .destructive) {
              pending = .filament(item)
            } label: {
              Label("Delete filament", systemImage: "trash")
            }
          } label: {
            Label("Filament actions", systemImage: "ellipsis.circle")
          }
          NavigationLink {
            NewSpool(item: item)
          } label: {
            Label("Add spool", systemImage: "plus")
          }
        }
      }
  }
}

struct FilamentEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let item: Filament?
  @State var name: String
  @State var brand: String
  @State var material: String
  @State var hex: String
  let swatch: CatalogueProduct.Swatch?
  let onSave: (() -> Void)?
  @State var nozzle: Int?
  @State var bed: Int?
  @State private var stock = NewStock()
  init(
    item: Filament? = nil, product: CatalogueProduct? = nil, swatch: CatalogueProduct.Swatch? = nil,
    onSave: (() -> Void)? = nil
  ) {
    self.swatch = swatch
    self.onSave = onSave
    _nozzle = State(
      initialValue: product?.suggestion(product?.minPrintTempC, product?.maxPrintTempC))
    _bed = State(initialValue: product?.suggestion(product?.minBedTempC, product?.maxBedTempC))
    self.item = item
    _name = State(
      initialValue: item?.name
        ?? [product?.title, swatch?.name].compactMap { $0 }.joined(separator: " "))
    _brand = State(initialValue: item?.brand ?? product?.brand.name ?? "")
    _material = State(initialValue: item?.material ?? product?.material ?? "")
    _hex = State(initialValue: item?.colorHex ?? swatch?.colorHex ?? "")
  }
  var body: some View {
    Form {
      Section("Filament") {
        TextField("Name", text: $name)
        TextField("Material (PLA, PETG…)", text: $material)
        TextField("Brand", text: $brand)
        TextField("Colour hex (#1FA5C4)", text: $hex).autocorrectionDisabled()
      }
      if let swatch {
        Section("Catalogue suggestions") {
          LabeledContent("Colour", value: swatch.name)
          LabeledContent("Nozzle (°C)") {
            TextField("Optional", value: $nozzle, format: .number).multilineTextAlignment(.trailing)
              .keyboardType(.numberPad)
          }
          LabeledContent("Bed (°C)") {
            TextField("Optional", value: $bed, format: .number).multilineTextAlignment(.trailing)
              .keyboardType(.numberPad)
          }
        }
      }
      if item == nil { StockFields(stock: $stock) }
      Action("Save filament") {
        var body: [String: Any] = [
          "name": name.clean, "brand": brand.nullable, "material": material.clean,
          "colorHex": hex.nullable,
        ]
        if let swatch {
          body["catalogVariantUuid"] = swatch.uuid
          body["colorName"] = swatch.name
          body["nozzleTempC"] = nozzle
          body["bedTempC"] = bed
        }
        if let id = item?.id ?? stock.filamentID {
          try await bench.write("filaments/" + id, body, method: "PATCH")
        } else {
          struct Created: Decodable { let id: String }
          let data = try await bench.write("filaments", body)
          stock.filamentID = try JSONDecoder().decode(Created.self, from: data).id
        }
        if let id = stock.filamentID { try await addSpools(to: id) }
        if let onSave { onSave() } else { dismiss() }
      }.disabled(
        name.clean.isEmpty || material.clean.isEmpty || (item == nil && !stock.isValid))
    }.pocketTitle(item == nil ? "New filament" : "Edit filament")
  }
  private func addSpools(to id: String) async throws {
    while stock.saved < stock.count {
      do {
        try await bench.write("filaments/" + id + "/spools", stock.body(stock.saved))
      } catch {
        throw Failure(
          "The filament is saved, but spool \(stock.saved + 1) of \(stock.count) wasn’t added. Save again to add the rest. \(error.localizedDescription)"
        )
      }
      stock.saved += 1
    }
  }
}

/// The spools to add with a new filament. The API saves each one separately, so
/// this remembers what succeeded and a retry never adds anything twice.
struct NewStock {
  static let limit = 20
  static let weights = 0.0...100_000
  var filamentID: String?
  var saved = 0
  var count = 1
  var full: Double? = 1000
  /// Grams left on each spool. Nil means full.
  var remaining = [Double?](repeating: nil, count: limit)
  var place = ""
  static func valid(full: Double?, remaining: Double?) -> Bool {
    guard let full, full > 0, weights.contains(full) else { return false }
    return remaining.map(weights.contains) ?? true
  }
  var isValid: Bool {
    (saved..<max(saved, count)).allSatisfy { Self.valid(full: full, remaining: remaining[$0]) }
  }
  func body(_ index: Int) -> [String: Any] {
    var body: [String: Any] = ["location": place.nullable]
    body["nominalWeight"] = full
    body["remaining"] = remaining[index] ?? full
    return body
  }
}

private struct StockFields: View {
  @Binding var stock: NewStock
  var body: some View {
    Section {
      Stepper("Spools · \(stock.count)", value: $stock.count, in: stock.saved...NewStock.limit)
      if stock.count > 0 {
        LabeledContent("Full spool (g)") {
          TextField("Required", value: $stock.full, format: .number)
            .multilineTextAlignment(.trailing).keyboardType(.decimalPad)
        }
        ForEach(0..<stock.count, id: \.self) { index in
          LabeledContent("Left on spool \(index + 1) (g)") {
            TextField(
              stock.full?.formatted() ?? "Full", value: $stock.remaining[index], format: .number
            )
            .multilineTextAlignment(.trailing).keyboardType(.decimalPad)
          }.disabled(index < stock.saved)
        }
        TextField("Location", text: $stock.place)
      }
    } header: {
      Text("Stock")
    } footer: {
      if stock.count > 0 { Text("Leave the amount left blank for a full spool.") }
    }
  }
}

struct NewSpool: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let item: Filament
  @State var label = ""
  @State var place = ""
  @State var grams: Double? = 1000
  @State var remaining: Double?
  var body: some View {
    Form {
      TextField("Spool label", text: $label)
      TextField("Location", text: $place)
      Section("Full spool weight in grams") {
        TextField("Grams", value: $grams, format: .number).keyboardType(.decimalPad)
      }
      Section {
        TextField(grams?.formatted() ?? "Full", value: $remaining, format: .number)
          .keyboardType(.decimalPad).accessibilityLabel("Grams left on the spool")
      } header: {
        Text("Grams left on the spool")
      } footer: {
        Text("Leave blank for a full spool.")
      }
      Action("Add spool") {
        guard let grams else { return }
        try await bench.write(
          "filaments/" + item.id + "/spools",
          [
            "label": label.nullable, "location": place.nullable, "nominalWeight": grams,
            "remaining": remaining ?? grams,
          ])
        dismiss()
      }.disabled(!NewStock.valid(full: grams, remaining: remaining))
    }.pocketTitle("New spool")
  }
}
struct SpoolScreen: View {
  struct History: Decodable {
    struct Change: Identifiable, Decodable {
      let id, reason, at: String
      let amount: Double
    }
    let spool: Spool
    let changes: [Change]
  }
  @EnvironmentObject var bench: Bench
  let spool: Spool
  @FocusState private var measuring: Bool
  @State var grams: Double?
  var body: some View {
    Detail(path: "spools/" + spool.id + "/history") { (history: History) in
      LabeledContent("Remaining", value: history.spool.remaining.formatted() + " g")
      if bench.can("filament:write") {
        Section("Update stock") {
          TextField("Net filament weight (g)", value: $grams, format: .number).keyboardType(
            .decimalPad
          ).focused($measuring)
          Action("Record measurement") {
            guard let grams else { return }
            try await bench.write("spools/" + spool.id + "/measurements", ["remaining": grams])
            measuring = false
            self.grams = nil
          }.disabled((grams ?? -1) < 0)
        }
      }
      Section("Stock changes") {
        ForEach(history.changes) { change in
          LabeledContent {
            Text(change.amount.formatted() + " g")
          } label: {
            Text(change.reason)
            Text(String(change.at.prefix(10)))
          }
        }
      }
    }.pocketTitle(spool.name)
  }
}
