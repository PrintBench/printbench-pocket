import SwiftUI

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
  @ViewBuilder let content: ([Item]) -> Content
  @State private var items: [Item] = []
  @State private var cursor: String?
  @State private var loading = true
  @State private var error: String?
  @State private var request = UUID()
  var body: some View {
    List {
      if !items.isEmpty { content(items) }
      if let error {
        Text(error).foregroundStyle(.secondary)
        Button("Retry") { Task { await load(cursor) } }
      } else if loading {
        ProgressView().frame(maxWidth: .infinity)
      } else if items.isEmpty {
        ContentUnavailableView("Nothing here yet", systemImage: "tray")
      } else if let cursor {
        Button("Load more") { Task { await load(cursor) } }
      }
    }.refreshable { await load(nil) }
      .task(id: bench.revision) { await load(nil) }
  }
  @MainActor func load(_ next: String?) async {
    let id = UUID()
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
  let text: String
  var color: Color = .bench
  var body: some View {
    Text(text.replacingOccurrences(of: "_", with: " ").capitalized).font(.caption.bold())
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
