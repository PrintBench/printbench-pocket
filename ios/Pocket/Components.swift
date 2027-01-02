import SwiftUI

extension View {
  func pocketTitle(_ title: String) -> some View {
    navigationTitle(title).navigationBarTitleDisplayMode(.inline)
      .scrollContentBackground(.hidden)
      .background(Color.canvas.ignoresSafeArea())
  }

  func benchPanel() -> some View {
    let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
    return background(Color.panel).clipShape(shape)
      .overlay { shape.strokeBorder(Color.rule, lineWidth: 1).allowsHitTesting(false) }
      .shadow(color: .black.opacity(0.045), radius: 4, y: 2)
  }

  func workshopRow() -> some View {
    listRowInsets(EdgeInsets(top: 13, leading: 14, bottom: 13, trailing: 12))
      .listRowSeparator(.hidden)
      .listRowBackground(Color.panel.benchPanel())
  }

  func panelRow() -> some View {
    listRowInsets(EdgeInsets())
      .listRowSeparator(.hidden).listRowBackground(Color.clear)
  }
}

struct Action: View {
  let label: String
  let symbol: String?
  let role: ButtonRole?
  let run: () async throws -> Void
  @State private var busy = false
  @State private var error: String?
  init(
    _ label: String, symbol: String? = nil, role: ButtonRole? = nil,
    run: @escaping () async throws -> Void
  ) {
    self.label = label
    self.symbol = symbol
    self.role = role
    self.run = run
  }
  var body: some View {
    Button(role: role) {
      busy = true
      Task {
        defer { busy = false }
        do { try await run() } catch { self.error = error.localizedDescription }
      }
    } label: {
      if busy {
        ProgressView()
      } else if let symbol {
        Label(label, systemImage: symbol).frame(minWidth: 44, minHeight: 44).contentShape(
          Rectangle())
      } else {
        Text(label)
      }
    }.disabled(busy)
      .alert(
        "Couldn’t complete action",
        isPresented: Binding(get: { error != nil }, set: { _ in error = nil })
      ) {
        Button("OK") {}
      } message: {
        Text(error ?? "")
      }
  }
}

struct Feed<Item: Decodable & Identifiable, Content: View>: View {
  @EnvironmentObject var bench: Bench
  let path: String
  var query: [String: String] = [:]
  var panels = false
  /// Runs alongside a pull to refresh, for anything shown next to the list.
  var refreshed: (() async -> Void)?
  @ViewBuilder let content: ([Item]) -> Content
  @State private var items: [Item] = []
  @State private var cursor: String?
  @State private var loadedRevision: Int?
  // A detail view can dismiss before the refreshed page arrives. Hide a confirmed
  // deletion immediately, then let the next successful response own the list.
  private var visibleItems: [Item] {
    guard loadedRevision != bench.revision, let deleted = bench.deletedPath else { return items }
    return items.filter { "\(path)/\($0.id)" != deleted }
  }
  @State private var loading = true
  @State private var error: String?
  @State private var request = UUID()
  var body: some View {
    Group {
      if panels {
        list.listStyle(.plain).listRowSpacing(10)
          .contentMargins(.horizontal, 16, for: .scrollContent)
          .contentMargins(.top, 12, for: .scrollContent)
      } else {
        list
      }
    }
  }

  private var list: some View {
    List {
      let rows = visibleItems
      if !rows.isEmpty { content(rows) }
      if let error {
        Text(error).foregroundStyle(.secondary)
        Button("Retry") { Task { await load(cursor) } }
      } else if loading {
        ProgressView().frame(maxWidth: .infinity)
      } else if rows.isEmpty {
        ContentUnavailableView("Nothing here yet", systemImage: "tray")
      } else if let cursor {
        Button("Load more") { Task { await load(cursor) } }
      }
    }.refreshable {
      await load(nil)
      await refreshed?()
    }
      .task(id: bench.revision) { await load(nil) }
  }
  @MainActor func load(_ next: String?) async {
    let id = UUID()
    let revision = bench.revision
    request = id
    loading = true
    error = nil
    defer { if request == id { loading = false } }
    var params = query
    params["cursor"] = next
    do {
      let page: Page<Item> = try await bench.api.get(path, params)
      guard request == id, !Task.isCancelled else { return }
      var result = next == nil ? [] : items
      var ids = Set(result.map(\.id))
      result.append(contentsOf: page.data.filter { ids.insert($0.id).inserted })
      items = result
      loadedRevision = revision
      cursor = page.nextCursor
    } catch {
      if request == id && !Task.isCancelled {
        self.error = error.localizedDescription
        cursor = next
      }
    }
  }
}

struct Detail<Value: Decodable, Content: View>: View {
  @EnvironmentObject var bench: Bench
  let path: String
  var topMargin: CGFloat = 12
  @ViewBuilder let content: (Value) -> Content
  @State private var value: Value?
  @State private var error: String?
  var body: some View {
    List {
      if let value { content(value) }
      if let error {
        Text(error)
        Button("Retry") { Task { await load() } }
      } else if value == nil {
        ProgressView()
      }
    }.listSectionSpacing(14).contentMargins(.top, topMargin, for: .scrollContent)
      .task(id: bench.revision) { await load() }.refreshable { await load() }
  }
  func load() async {
    do {
      value = try await bench.api.get(path)
      error = nil
    } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
  }
}

struct WorkshopIcon: View {
  let symbol: String
  var tint: Color = .muted

  var body: some View {
    Image(systemName: symbol).font(.body).foregroundStyle(tint)
      .frame(width: 38, height: 38)
      .background(
        tint == .muted ? Color.inset : tint.opacity(0.10),
        in: RoundedRectangle(cornerRadius: 9)
      )
      .accessibilityHidden(true)
  }
}

struct Badge: View {
  private let label: String
  private let color: Color
  init(text: String, color: Color = .bench) {
    self.init(label: text.replacingOccurrences(of: "_", with: " ").capitalized, color: color)
  }
  /// Shows the label exactly as given.
  init(label: String, color: Color = .bench) {
    self.label = label
    self.color = color
  }
  var body: some View {
    Text(label).font(.caption.weight(.medium))
      .foregroundStyle(color).padding(.horizontal, 8).padding(.vertical, 3).background(
        color == .bench ? .highlight : color.opacity(0.1), in: Capsule())
  }
}
extension String {
  var clean: String { trimmingCharacters(in: .whitespacesAndNewlines) }
  var nullable: Any {
    if clean.isEmpty { return NSNull() }
    return clean
  }
}

enum Removal {
  case request(RequestItem)
  case filament(Filament)
  case spool(Spool)
  case photo(String, run: String)

  var verb: String {
    switch self {
    case .spool: return "Archive"
    case .photo: return "Remove"
    case .request, .filament: return "Delete"
    }
  }

  var title: String {
    switch self {
    case .spool(let item): return "Archive “\(item.name)”?"
    case .request(let item): return "Delete “\(item.title)”?"
    case .filament(let item): return "Delete “\(item.name)”?"
    case .photo: return "Remove this photo?"
    }
  }

  var message: String {
    switch self {
    case .spool:
      return "This spool will leave stock totals and spool pickers. Past prints and usage will be kept."
    case .request:
      return
        "This permanently removes the request from the queue. To keep a record, change its status to Cancelled instead."
    case .filament:
      return
        "PrintBench will archive this filament and remove its spools from stock totals. Print history will be kept."
    case .photo:
      return "This permanently removes the photo from this print and its model."
    }
  }

  @MainActor func perform(on bench: Bench) async throws {
    switch self {
    case .spool(let item):
      try await bench.write("spools/" + item.id, method: "DELETE")
    case .request(let item):
      try await bench.write("queue/" + item.id, method: "DELETE")
      if let target = bench.tracking, target.source == .queue, target.id == item.id {
        await Tracking.stop(demo: bench.api.isDemo)
        if bench.tracking == target { bench.tracking = nil }
      }
    case .filament(let item):
      try await bench.write("filaments/" + item.id, method: "DELETE")
    case .photo(let id, let run):
      try await bench.printPhotos.remove(id, from: run)
    }
  }
}

private struct RemovalConfirmation: ViewModifier {
  @EnvironmentObject var bench: Bench
  @Binding var pending: Removal?
  let onSuccess: () -> Void
  @State private var busy = false
  @State private var failure: String?

  func body(content: Content) -> some View {
    content.disabled(busy)
      .overlay { if busy { ProgressView().padding().background(.regularMaterial, in: Capsule()) } }
      .alert(
        pending?.title ?? "",
        isPresented: Binding(
          get: { pending != nil }, set: { if !$0 { pending = nil } }
        ), presenting: pending
      ) { item in
        Button(item.verb, role: .destructive) {
          busy = true
          Task {
            defer { busy = false }
            do {
              try await item.perform(on: bench)
              onSuccess()
            } catch { failure = error.localizedDescription }
          }
        }
        Button("Cancel", role: .cancel) {}
      } message: { item in
        Text(item.message)
      }
      .alert(
        "Couldn’t complete action",
        isPresented: Binding(
          get: { failure != nil }, set: { if !$0 { failure = nil } }
        )
      ) {
        Button("OK") {}
      } message: {
        Text(failure ?? "")
      }
  }
}

extension View {
  func confirmRemoval(_ pending: Binding<Removal?>, onSuccess: @escaping () -> Void = {})
    -> some View
  {
    modifier(RemovalConfirmation(pending: pending, onSuccess: onSuccess))
  }

  func swipeToDelete(_ item: Removal, pending: Binding<Removal?>, permitted: Bool) -> some View {
    swipeActions(edge: .trailing, allowsFullSwipe: false) {
      if permitted {
        // Keep the row visible until the user confirms and the server accepts the change.
        Button {
          pending.wrappedValue = item
        } label: {
          Label("Delete", systemImage: "trash")
        }.tint(.red)
      }
    }
  }
}

struct CardLabel: LabelStyle {
  func makeBody(configuration: Configuration) -> some View {
    HStack(spacing: 6) {
      configuration.icon.frame(width: 14)
      configuration.title
    }
  }
}

struct TagLayout: Layout {
  private let spacing: CGFloat = 6

  func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
    let frames = frames(for: subviews, width: proposal.width ?? .infinity)
    return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
  }

  func placeSubviews(
    in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()
  ) {
    for (view, frame) in zip(subviews, frames(for: subviews, width: bounds.width)) {
      view.place(
        at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
        anchor: .topLeading, proposal: ProposedViewSize(frame.size))
    }
  }

  private func frames(for subviews: Subviews, width: CGFloat) -> [CGRect] {
    var x: CGFloat = 0
    var y: CGFloat = 0
    var rowHeight: CGFloat = 0
    return subviews.map { view in
      let size = view.sizeThatFits(
        ProposedViewSize(width: width.isFinite ? width : nil, height: nil))
      if x > 0 && x + size.width > width {
        x = 0
        y += rowHeight + spacing
        rowHeight = 0
      }
      let frame = CGRect(origin: CGPoint(x: x, y: y), size: size)
      x += size.width + spacing
      rowHeight = max(rowHeight, size.height)
      return frame
    }
  }
}
