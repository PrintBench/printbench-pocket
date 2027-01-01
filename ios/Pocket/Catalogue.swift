import SwiftUI

struct CatalogueProduct: Decodable, Identifiable {
  struct Swatch: Decodable, Identifiable {
    let uuid, name: String
    let colorHex: String?
    var id: String { uuid }
  }
  struct Brand: Decodable { let name: String }
  let uuid, name, material: String
  let brand: Brand
  let colors: [Swatch]
  let totalColors: Int
  let minPrintTempC, maxPrintTempC, minBedTempC, maxBedTempC: Double?
  var id: String { uuid }
  var title: String {
    name.lowercased().hasPrefix(brand.name.lowercased()) ? name : brand.name + " " + name
  }
  func suggestion(_ low: Double?, _ high: Double?) -> Int? {
    guard let first = low ?? high else { return nil }
    return Int(((first + (high ?? first)) / 10).rounded()) * 5
  }
}

struct Catalogue: View {
  @Environment(\.dismiss) private var dismiss
  var scanned: Scanned?
  var onSave: (([Spool]) -> Void)?
  @State private var query = ""
  @State private var term = ""
  var body: some View {
    Feed(path: "filament-catalog", query: term.isEmpty ? [:] : ["q": term]) {
      (items: [CatalogueProduct]) in
      ForEach(items) { product in
        Section {
          ForEach(product.colors) { swatch in
            NavigationLink {
              FilamentEditor(
                product: product, swatch: swatch, scanned: scanned,
                onSave: onSave ?? { _ in dismiss() })
            } label: {
              HStack(spacing: 12) {
                Circle().fill(Color.filament(swatch.colorHex)).frame(width: 26, height: 26)
                  .overlay(Circle().stroke(.secondary.opacity(0.24)))
                Text(swatch.name)
                Spacer()
                Text(product.material).font(.caption.bold()).foregroundStyle(Color.bench).padding(
                  .horizontal, 9
                ).padding(.vertical, 4).background(Color.bench.opacity(0.12), in: Capsule())
              }
            }
          }
        } header: {
          Text(product.title).textCase(nil).font(.headline)
        } footer: {
          if product.totalColors > product.colors.count {
            Text(
              "Showing \(product.colors.count) of \(product.totalColors) colours. Search for a colour to narrow the results."
            )
          }
        }
      }
    }.id(term).searchable(text: $query, prompt: "Brand, material or colour")
      .task(id: query) {
        do {
          try await Task.sleep(for: .milliseconds(300))
          term = query.clean
        } catch {}
      }.pocketTitle("Filament catalogue")
  }
}

extension Color {
  static func filament(_ hex: String?) -> Color {
    guard let hex, hex.count == 7, let rgb = Int(hex.dropFirst(), radix: 16) else {
      return .secondary
    }
    return Color(
      red: Double(rgb >> 16) / 255, green: Double(rgb >> 8 & 255) / 255,
      blue: Double(rgb & 255) / 255)
  }
}
