import SwiftUI
import WidgetKit

// A connection owns its snapshots. Invalidate old requests before removing their files.
final class DeviceData {
  private static let lock = NSLock()
  private static var generation = UUID()
  private static let folder = URL.applicationSupportDirectory.appending(path: "Workshop", directoryHint: .isDirectory)
  private static let group = UserDefaults(suiteName: "group.com.owlmedia.printbench.pocket")
  private var owner = lock.withLock { generation }

  static func reset(connection: DeviceData? = nil) {
    lock.withLock {
      generation = UUID()
      connection?.owner = generation
      clearFiles()
      group?.removeObject(forKey: "workshop")
      if connection == nil, let directory = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.owlmedia.printbench.pocket") {
        try? FileManager.default.removeItem(at: directory.appending(path: "pending"))
      }
    }
    WidgetCenter.shared.reloadTimelines(ofKind: "Workshop")
  }

  static func hideWidget() {
    lock.withLock { group?.removeObject(forKey: "workshop") }
    WidgetCenter.shared.reloadTimelines(ofKind: "Workshop")
  }

  func widget(_ key: String, _ value: String?) {
    Self.lock.withLock {
      guard owner == Self.generation, !UserDefaults.standard.bool(forKey: "pocketAppLock") else { return }
      var values = Self.group?.dictionary(forKey: "workshop") as? [String:String] ?? [:]
      values[key] = value
      values["checked"] = Date.now.formatted(date: .abbreviated, time: .shortened)
      Self.group?.set(values, forKey: "workshop")
      WidgetCenter.shared.reloadTimelines(ofKind: "Workshop")
    }
  }

  static var enabled: Bool { UserDefaults.standard.bool(forKey: "offline") }
  private static func clearFiles() {
    UserDefaults.standard.removeObject(forKey: "offline")
    try? FileManager.default.removeItem(at: folder)
  }
  static func enable(_ value: Bool) {
    lock.withLock {
      if value { UserDefaults.standard.set(true, forKey: "offline") }
      else { clearFiles() }
    }
  }

  private static func entries(_ prefix: String) -> [URL] {
    let urls = (try? FileManager.default.contentsOfDirectory(at: folder,
      includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
    return urls.filter { $0.lastPathComponent.hasPrefix(prefix) }.sorted {
      (date($0) ?? .distantPast) > (date($1) ?? .distantPast)
    }
  }
  static func date(_ url: URL) -> Date? {
    try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate
  }
  func save(_ key: String, bytes: Data) throws {
    try Self.lock.withLock {
      guard Self.enabled, owner == Self.generation, !key.contains("/") else { return }
      guard bytes.count <= 8_388_608 else { throw Failure("This snapshot is too large to save.") }
      var folder = Self.folder
      try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
      var options = URLResourceValues()
      options.isExcludedFromBackup = true
      try folder.setResourceValues(options)
      try bytes.write(to: folder.appendingPathComponent(key), options: [.atomic, .completeFileProtection])
      for prefix in ["model-", "image-"] where key.hasPrefix(prefix) {
        for old in Self.entries(prefix).dropFirst(20) { try? FileManager.default.removeItem(at: old) }
      }
    }
  }
  func capture(_ path: String, bytes: Data) {
    guard Self.enabled else { return }
    let parts = path.split(separator: "/")
    if parts.count == 2, parts.first == "models", let model = try? JSONDecoder().decode(Model.self, from: bytes) {
      // Exclude external links and other server fields that offline browsing never displays.
      let fields: Set<String> = ["publicId", "name", "libraryName", "thumbnailFileId", "path",
        "totalSize", "fileCount", "notes", "files"]
      guard let object = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any],
        let data = try? JSONSerialization.data(withJSONObject: object.filter { fields.contains($0.key) })
      else { return }
      try? save("model-" + model.id, bytes: data)
    } else if parts.count == 3, parts.first == "files", parts.last == "thumbnail",
      Self.entries("model-").contains(where: { Self.read(Model.self, $0)?.thumbnailFileId == String(parts[1]) }) {
      try? save("image-" + parts[1], bytes: bytes)
    }
  }

  static func read<T: Decodable>(_ type: T.Type, _ url: URL) -> T? {
    guard let data = try? Data(contentsOf: url) else { return nil }
    return try? JSONDecoder().decode(type, from: data)
  }
  struct Row: Codable, Identifiable {
    let id, title, detail: String
  }
  struct Snapshot {
    let models = entries("model-").compactMap { read(Model.self, $0) }
    let lists = ["Queue", "Stock"].map { name in
      let file = folder.appending(path: name)
      return (name, date(file), read([Row].self, file) ?? [])
    }
    func thumbnail(_ model: Model) -> UIImage? {
      guard let id = model.thumbnailFileId, !id.contains("/") else { return nil }
      return UIImage(contentsOfFile: DeviceData.folder.appendingPathComponent("image-" + id).path)
    }
  }
}

extension API {
  func widget(_ key: String, _ value: String?) {
    if !isDemo && !Task.isCancelled { device.widget(key, value) }
  }
}

extension Bench {
  func saveOffline() async throws {
    guard !api.isDemo, DeviceData.enabled else { return }
    var failed = false
    if can("queue:read") {
      do {
        let queue: [RequestItem] = try await api.every("queue")
        let rows = queue.map { DeviceData.Row(id: $0.id, title: $0.title,
          detail: [RequestItem.label($0.status), "×\($0.quantity)", $0.due?.formatted(date: .abbreviated, time: .omitted), $0.notes].compactMap { $0 }.joined(separator: " · ")) }
        try api.device.save("Queue", bytes: JSONEncoder().encode(rows))
      } catch { failed = true }
    }
    if can("filament:read") {
      let stock: [Filament] = try await api.every("filaments")
      let rows = stock.map { DeviceData.Row(id: $0.id, title: $0.name,
        detail: $0.material + " · " + $0.remaining.formatted() + " g · " + $0.stock) }
      try api.device.save("Stock", bytes: JSONEncoder().encode(rows))
    }
    if failed { throw Failure("Couldn’t update the saved queue.") }
  }
}

struct OfflineSettings: View {
  @EnvironmentObject var bench: Bench
  @AppStorage("offline") private var enabled = false
  @State private var error: String?
  var body: some View {
    Section {
      Toggle("Save offline", isOn: Binding(get: { enabled }, set: { value in
        DeviceData.enable(value)
        if value {
          Task {
            do { try await bench.saveOffline() }
            catch { self.error = "Couldn’t refresh all saved data." }
          }
        }
      }))
      if enabled {
        NavigationLink("Browse saved data") { SavedWorkshop() }
        Action("Refresh saved data") { try await bench.saveOffline(); error = nil }
        if let error { Text(error) }
      }
    } footer: {
      Text("Keep up to 20 recent models and thumbnails, queue and stock on this device. Turning this off or disconnecting clears saved data.")
    }
  }
}

struct SavedWorkshop: View {
  private let snapshot = DeviceData.Snapshot()
  var body: some View {
    List {
      Text("Read only · Saved data may be out of date.").foregroundStyle(.secondary)
      Section("Recent models") {
        if snapshot.models.isEmpty { Text("No saved models") }
        ForEach(snapshot.models) { model in
          DisclosureGroup(model.name) {
            if let image = snapshot.thumbnail(model) { Image(uiImage: image).resizable().scaledToFit() }
            Text(model.location)
            Text(model.fileSummary)
            if let notes = model.notes { Text(notes) }
            ForEach(model.files ?? []) { file in Text(file.filename) }
          }
        }
      }
      ForEach(snapshot.lists.indices, id: \.self) { index in
        let list = snapshot.lists[index]
        if let date = list.1 {
          Section(list.0 + " · " + date.formatted()) {
            if list.2.isEmpty { Text("No entries") }
            ForEach(list.2) { row in
              VStack(alignment: .leading) { Text(row.title); Text(row.detail).font(.caption) }
            }
          }
        }
      }
    }.pocketTitle("Saved offline")
  }
}
