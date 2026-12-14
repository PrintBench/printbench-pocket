import SwiftUI

struct Filament: Identifiable, Decodable {
  let id, name, material: String
  let brand, colorHex: String?
  let remaining: Double
  let spoolCount: Int
  var color: Color { .filament(colorHex) }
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
    Feed(path: "filaments") { (items: [Filament]) in
      ForEach(items) { item in
        NavigationLink {
          Inventory(item: item)
        } label: {
          HStack(spacing: 14) {
            Circle().stroke(item.color, lineWidth: 11).frame(width: 27, height: 27).padding(7)
              .background(.secondary.opacity(0.12), in: Circle())
            VStack(alignment: .leading, spacing: 6) {
              Text(item.name).font(.headline)
              Text(
                [
                  item.brand, item.material,
                  item.spoolCount == 1 ? "1 spool" : "\(item.spoolCount) spools",
                ].compactMap { $0 }.joined(
                  separator: " · ")
              ).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Text("\(item.remaining.formatted()) g").font(.subheadline.monospacedDigit())
          }.padding(.vertical, 6)
        }.swipeToDelete(.filament(item), pending: $pending, permitted: bench.can("filament:write"))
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
          Label("New filament", systemImage: "plus")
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
              if spool.lowStock { Badge(text: "Low stock", color: .orange) }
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
    }.confirmRemoval($pending) { dismiss() }.navigationTitle(item.name)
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
        try await bench.write(
          item.map { "filaments/" + $0.id } ?? "filaments", body,
          method: item == nil ? "POST" : "PATCH")
        if let onSave { onSave() } else { dismiss() }
      }.disabled(name.clean.isEmpty || material.clean.isEmpty)
    }.navigationTitle(item == nil ? "New filament" : "Edit filament")
  }
}

struct NewSpool: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let item: Filament
  @State var label = ""
  @State var place = ""
  @State var grams: Double? = 1000
  var body: some View {
    Form {
      TextField("Spool label", text: $label)
      TextField("Location", text: $place)
      Section("Full spool weight in grams") {
        TextField("Grams", value: $grams, format: .number).keyboardType(.decimalPad)
      }
      Action("Add spool") {
        guard let grams else { return }
        try await bench.write(
          "filaments/" + item.id + "/spools",
          ["label": label.nullable, "location": place.nullable, "nominalWeight": grams])
        dismiss()
      }.disabled((grams ?? 0) <= 0)
    }.navigationTitle("New spool")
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
    }.navigationTitle(spool.name)
  }
}
