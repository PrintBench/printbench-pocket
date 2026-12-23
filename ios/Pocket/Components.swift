import SwiftUI

extension View {
  func pocketTitle(_ title: String) -> some View {
    navigationTitle(title).navigationBarTitleDisplayMode(.inline)
  }
}

struct Action: View {
  let label: String
  let role: ButtonRole?
  let run: () async throws -> Void
  @State private var busy = false
  @State private var error: String?
  init(_ label: String, role: ButtonRole? = nil, run: @escaping () async throws -> Void) {
    self.label = label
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
      if busy { ProgressView() } else { Text(label) }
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
    }.task(id: bench.revision) { await load() }.refreshable { await load() }
  }
  func load() async {
    do {
      value = try await bench.api.get(path)
      error = nil
    } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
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
    Text(label).font(.caption.bold())
      .foregroundStyle(color).padding(.horizontal, 9).padding(.vertical, 4).background(
        color.opacity(0.12), in: Capsule())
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

  var title: String {
    switch self {
    case .request(let item): return "Delete “\(item.title)”?"
    case .filament(let item): return "Delete “\(item.name)”?"
    }
  }

  var message: String {
    switch self {
    case .request:
      return
        "This permanently removes the request from the queue. To keep a record, change its status to Cancelled instead."
    case .filament:
      return
        "PrintBench will archive this filament and remove its spools from stock totals. Print history will be kept."
    }
  }

  @MainActor func perform(on bench: Bench) async throws {
    switch self {
    case .request(let item):
      try await bench.write("queue/" + item.id, method: "DELETE")
      if let target = bench.tracking, target.source == .queue, target.id == item.id {
        await Tracking.stop(demo: bench.api.isDemo)
        if bench.tracking == target { bench.tracking = nil }
      }
    case .filament(let item):
      try await bench.write("filaments/" + item.id, method: "DELETE")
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
        Button("Delete", role: .destructive) {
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
        "Couldn’t delete",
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
