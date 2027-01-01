import SwiftUI

@MainActor final class Bench: ObservableObject {
  let api: API
  let account: Account
  @Published var demoPhotos: [String: [Data]] = [:]
  @Published var revision = 0
  /// How the last spool was weighed, and where the last one was put. The next is often the same.
  @Published var weighsSpool = false
  @Published var lastPlace: String?
  private(set) var deletedPath: String?
  @Published var tracking: PrintActivity?
  /// Nil until it is read, and for good where the server or this account has no maintenance.
  @Published var maintenance: [PrinterMaintenance]?
  @Published var maintenanceFailure: String?
  var maintenanceRequest = UUID()
  init(_ api: API, _ account: Account) {
    self.api = api
    self.account = account
    tracking = Tracking.current(demo: api.isDemo)
  }
  func can(_ scope: String) -> Bool { account.token.scopes.contains(scope) }
  @discardableResult
  func write(_ path: String, _ body: [String: Any]? = nil, method: String = "POST") async throws
    -> Data
  {
    let data = try await api.data(path, method: method, body: body)
    deletedPath = method == "DELETE" ? path : nil
    revision += 1
    return data
  }
}

extension Color {
  static func adaptive(_ light: UInt32, _ dark: UInt32) -> Color {
    Color(
      uiColor: UIColor { traits in
        let hex = traits.userInterfaceStyle == .dark ? dark : light
        return UIColor(
          red: CGFloat(hex >> 16) / 255, green: CGFloat((hex >> 8) & 255) / 255,
          blue: CGFloat(hex & 255) / 255, alpha: 1)
      })
  }
  static let bench = adaptive(0x007B94, 0x33D4EC)
  static let canvas = adaptive(0xF8F9FA, 0x0C1118)
  static let panel = adaptive(0xFFFFFF, 0x141A22)
  static let ink = adaptive(0x1B2026, 0xF0F3F7)
  static let muted = adaptive(0x626C78, 0xA4ACB6)
  static let rule = adaptive(0xDCE1E6, 0x29303A)
  static let inset = adaptive(0xF2F4F6, 0x202833)
  static let highlight = adaptive(0xDBF4FC, 0x0C333C)
  static let positive = adaptive(0x147344, 0x63DB99)
  static let warning = adaptive(0x94520A, 0xFFBE60)
  static let critical = adaptive(0xBE3041, 0xFF8892)
}

struct Brand: View {
  var body: some View {
    HStack(spacing: 7) {
      Image("Mark").resizable().frame(width: 30, height: 30)
      Text("PrintBench").font(.title3.weight(.semibold)).tracking(-0.5)
      Text("Pocket").font(.subheadline).foregroundStyle(Color.muted)
    }
  }
}
enum Appearance: String, CaseIterable {
  case system, light, dark

  var colorScheme: ColorScheme? {
    switch self {
    case .system: nil
    case .light: .light
    case .dark: .dark
    }
  }
}

@main struct PocketApp: App {
  @UIApplicationDelegateAdaptor(LaunchActions.self) private var actions
  @AppStorage("appearance") private var appearance = Appearance.system
  @StateObject private var lock = AppLock()
  @State private var bench: Bench? = {
    #if DEBUG
      if !ProcessInfo.processInfo.arguments.contains("-PocketSetup") {
        return Bench(API(demo: .shared), DemoWorkshop.account)
      }
    #endif
    return nil
  }()
  var body: some Scene {
    WindowGroup {
      Group {
        if !lock.hasOpened {
          LockedScreen(lock: lock)
        } else if let bench {
          Dashboard(appearance: $appearance, disconnect: { self.bench = nil })
            .environmentObject(bench).environmentObject(actions)
        } else {
          Connect(connected: { bench = $0 })
        }
      }.tint(.bench).environmentObject(lock)
        .onReceive(NotificationCenter.default.publisher(for: .init("PocketShortcut"))) {
          actions.action = $0.object as? String
        }
        .preferredColorScheme(appearance.colorScheme)
        .onReceive(NotificationCenter.default.publisher(for: UIScene.willDeactivateNotification)) {
          if let scene = $0.object as? UIWindowScene { lock.cover(scene) }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIScene.didEnterBackgroundNotification)) {
          if let scene = $0.object as? UIWindowScene { lock.cover(scene) }
          lock.background()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIScene.didActivateNotification)) { _ in
          lock.activate()
        }
    }
  }
}
struct Dashboard: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.scenePhase) var phase
  @Binding var appearance: Appearance
  let disconnect: () -> Void
  @EnvironmentObject private var actions: LaunchActions
  @State private var destination: LaunchDestination?
  @State private var account = false

  private func receiveAction() {
    guard phase == .active, !account, destination == nil else { return }
    if let group = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.owlmedia.printbench.pocket") {
      let pending = group.appending(path: "pending")
      if let date = try? pending.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate {
        defer { try? FileManager.default.removeItem(at: pending) }
        if date.timeIntervalSinceNow > -900, let link = try? String(contentsOf: pending, encoding: .utf8) {
          destination = LaunchDestination(id: "import", link: link)
          return
        }
      }
    }
    if let action = actions.action {
      destination = LaunchDestination(id: action)
      actions.action = nil
    }
  }
  @State private var tab: Int = {
    #if DEBUG
      let process = ProcessInfo.processInfo
      if process.arguments.contains("-PocketUITest"),
        let value = process.environment["POCKET_INITIAL_TAB"],
        let index = Int(value), (0...4).contains(index)
      {
        return index
      }
    #endif
    return -1
  }()
  @ViewBuilder private var workspace: some View {
    if tab == -1 {
      NavigationStack {
        WorkshopOverview().pocketTitle("Workshop").toolbar {
          ToolbarItem(placement: .topBarLeading) { connection }
        }
      }.safeAreaInset(edge: .bottom, spacing: 0) {
        HStack(spacing: 0) {
          destination("Models", "cube", 0)
          destination("Queue", "list.clipboard", 1)
          destination("Filaments", "circle.circle", 2)
          destination("Prints", "clock.arrow.circlepath", 3)
          destination("Printers", "printer", 4)
        }.padding(.vertical, 6).background(.bar)
      }
    } else {
      tabs
    }
  }

  private func destination(_ name: String, _ icon: String, _ index: Int) -> some View {
    Button { tab = index } label: {
      VStack(spacing: 4) {
        Image(systemName: icon).font(.body)
        Text(name).font(.caption2).minimumScaleFactor(0.7)
      }.frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
    }.foregroundStyle(Color.ink).accessibilityLabel(name)
  }

  private var tabs: some View {
    TabView(selection: $tab) {
      section("Models", "cube", "model:read", 0) { Models() }
      section("Queue", "list.clipboard", "queue:read", 1) { QueueScreen() }
      section("Filaments", "circle.circle", "filament:read", 2) { Filaments() }
      section("Prints", "clock.arrow.circlepath", "print:read", 3) { History() }
      section("Printers", "printer", "printer:read", 4) { Printers() }
        .badge(bench.maintenanceDue)
    }
  }

  var body: some View {
    workspace.onAppear { receiveAction() }
      .onChange(of: actions.action) { _, _ in receiveAction() }
      .onChange(of: phase) { _, _ in receiveAction() }
      .sheet(item: $destination, onDismiss: receiveAction) { target in
        NavigationStack {
          Group {
            switch target.id {
            case "queue" where bench.can("queue:write"): RequestEditor()
            case "filament" where bench.can("filament:write"): FilamentEditor()
            case "import": Transfer(model: nil, shared: target.link)
            case "search" where bench.can("model:read"): Models().pocketTitle("Search or log print")
            default: Text("Your token doesn’t have access to this action.")
            }
          }.toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { destination = nil } } }
        }
      }
      .sheet(isPresented: $account, onDismiss: receiveAction) {
      NavigationStack {
        List {
          Section {
            VStack(alignment: .leading, spacing: 12) {
              Brand()
              Label(bench.account.user.name, systemImage: "person.crop.circle")
                .font(.body.weight(.medium))
            }.padding(.vertical, 6)
            if bench.api.isDemo {
              Text(
                "Demo workshop · Changes reset when you relaunch. No server or printer is connected."
              ).foregroundStyle(.secondary)
              Action("Set up my server") {
                await Tracking.stop(demo: true)
                disconnect()
              }
            } else {
              Text(bench.api.credentials.server.absoluteString).font(.footnote).foregroundStyle(
                .secondary)
            }
          }
          if tab != -1 {
            Button { account = false; tab = -1 } label: {
              Label("Workshop dashboard", systemImage: "square.grid.2x2")
            }
          }
          Section("Appearance") {
            Picker("Appearance", selection: $appearance) {
              ForEach(Appearance.allCases, id: \.self) { mode in
                Text(mode.rawValue.capitalized).tag(mode)
              }
            }.pickerStyle(.segmented)
          }
          Section { AppLockSettings() }
          if !bench.api.isDemo { OfflineSettings() }
          if let target = bench.tracking {
            Section("Live Activity") {
              Text(target.name)
              Action("Stop Live Activity") {
                await Tracking.stop(demo: bench.api.isDemo)
                bench.tracking = nil
              }
            }
          }
          Section("Token access") {
            TagLayout {
              ForEach(bench.account.token.scopes, id: \.self) { scope in
                Badge(label: scope, color: .muted).monospaced()
              }
            }.padding(.vertical, 6)
          }
          if !bench.api.isDemo {
            Action("Disconnect", role: .destructive) {
              try Credentials.clear()
              await Tracking.stop(demo: bench.api.isDemo)
              disconnect()
            }
          }
        }.pocketTitle("Connection").toolbar { Button("Done") { account = false } }
      }.preferredColorScheme(appearance.colorScheme)
    }
    .task(id: MonitorKey(phase: phase, revision: bench.revision)) {
      if phase == .active { await bench.monitor() }
    }
    .task(id: MonitorKey(phase: phase, revision: bench.revision)) {
      if phase == .active {
        await bench.loadMaintenance()
        try? await bench.saveOffline()
      }
    }
  }
  private var connection: some View {
    Button {
      account = true
    } label: {
      HStack(spacing: 5) {
        Image("Mark").resizable().frame(width: 26, height: 26)
        if bench.api.isDemo {
          Text("Demo").font(.caption.weight(.semibold)).foregroundStyle(Color.bench)
        }
      }
    }.accessibilityLabel("Connection")
  }
  func section<Content: View>(
    _ title: String, _ icon: String, _ scope: String, _ tag: Int,
    @ViewBuilder content: () -> Content
  ) -> some View {
    NavigationStack {
      Group {
        if bench.can(scope) {
          content()
        } else {
          ContentUnavailableView(
            "Permission needed", systemImage: "lock",
            description: Text("Reconnect with \(scope) access."))
        }
      }
      .pocketTitle(title).toolbar {
        ToolbarItem(placement: .topBarLeading) {
          connection
        }
      }
    }.tabItem { Label(title, systemImage: icon) }.tag(tag)
  }
}
struct MonitorKey: Equatable {
  let phase: ScenePhase
  let revision: Int
}

private struct WorkshopOverview: View {
  @EnvironmentObject private var bench: Bench
  @Environment(\.scenePhase) private var phase
  @State private var refresh = UUID()

  var body: some View {
    List {
      if bench.can("print:read") {
        OverviewSection(title: "Active prints", icon: "printer", empty: "No prints in progress") {
          let page: Page<Run> = try await bench.api.get("prints", ["status": "in_progress", "limit": "3"])
          return page.data
        } row: { run in
          NavigationLink { PrintEditor(run: run) } label: {
            VStack(alignment: .leading, spacing: 4) {
              Text(run.model.name).font(.headline)
              if let printer = run.printerName { Text(printer).foregroundStyle(Color.muted) }
            }
          }
        } more: {
          NavigationLink("View active prints") { History(outcome: "in_progress").pocketTitle("Active prints") }
        }
      }
      if bench.can("queue:read") {
        OverviewSection(title: "Overdue requests", icon: "calendar.badge.exclamationmark", empty: "Nothing overdue") {
          let stats: QueueStats = try await bench.api.get("queue/stats")
          bench.api.widget("Open", stats.open.map(String.init))
          guard stats.overdue != nil else { throw Failure("Update PrintBench to see overdue requests.") }
          let page: Page<RequestItem> = try await bench.api.get("queue", ["due": "overdue", "limit": "3"])
          return page.data
        } row: { request in
          NavigationLink { RequestEditor(item: request) } label: {
            VStack(alignment: .leading, spacing: 4) {
              Text(request.title).font(.headline)
              if let due = request.due {
                Text(due, style: .date).foregroundStyle(Color.critical)
              }
            }
          }
        } more: {
          NavigationLink("View overdue requests") { QueueScreen(focus: .overdue).pocketTitle("Queue") }
        }
      }
      if bench.can("printer:read") {
        Section {
          ForEach(bench.scheduledMaintenance.filter { $0.due + $0.soon > 0 }) { printer in
            NavigationLink { PrinterTasks(id: printer.id, name: printer.name) } label: {
              LabeledContent(printer.name, value: "\(printer.due) due · \(printer.soon) soon")
            }
          }
          if bench.maintenanceFailure != nil {
            Text("Maintenance unavailable").foregroundStyle(Color.muted)
          } else if bench.maintenance == nil { ProgressView() }
          else if bench.scheduledMaintenance.allSatisfy({ $0.due + $0.soon == 0 }) {
            Text(bench.scheduledMaintenance.isEmpty ? "No schedules" : "Up to date")
          }
        } header: { Label("Maintenance", systemImage: "wrench.and.screwdriver") }
      }
      if bench.can("filament:read") {
        OverviewSection(title: "Low stock", icon: "circle.circle", empty: "No spools low") {
          let low = try await bench.api.lowSpools()
          bench.api.widget("Low stock", String(low.count))
          return low
        } row: { entry in
          NavigationLink { SpoolScreen(spool: entry.spool) } label: {
            VStack(alignment: .leading, spacing: 4) {
              LabeledContent(entry.spool.name, value: entry.spool.remaining.formatted() + " g")
              Text(entry.filament).font(.caption).foregroundStyle(Color.muted)
            }
          }
        } more: { EmptyView() }
      }
      if !["print", "queue", "printer", "filament"].contains(where: { bench.can($0 + ":read") }) {
        Text("Open a tab below to browse. Workshop updates need print, queue, printer or filament read access.")
      }
    }.id(refresh)
      .toolbar {
        Button { refresh = UUID(); Task { await bench.loadMaintenance() } } label: {
          Label("Refresh workshop", systemImage: "arrow.clockwise")
        }
      }
      .onChange(of: phase) { _, value in if value == .active { refresh = UUID() } }
  }
}

private struct OverviewSection<Item: Identifiable, Row: View, More: View>: View {
  @EnvironmentObject private var bench: Bench
  let title, icon, empty: String
  let load: () async throws -> [Item]
  @ViewBuilder let row: (Item) -> Row
  @ViewBuilder let more: () -> More
  @State private var entries: [Item]?
  @State private var failure: String?
  var body: some View {
    Section {
      if let failure { Text(failure).foregroundStyle(Color.muted) }
      else if let entries {
        if entries.isEmpty { Text(empty).foregroundStyle(Color.muted) }
        else {
          ForEach(entries, content: row)
          more()
        }
      } else { ProgressView() }
    } header: { Label(title, systemImage: icon) }
    .task(id: bench.revision) {
      do {
        let result = try await load()
        try Task.checkCancellation()
        entries = result
        failure = nil
      } catch { if !Task.isCancelled { failure = error.localizedDescription } }
    }
  }
}

private struct LowSpool: Identifiable {
  let filament: String
  let spool: Spool
  var id: String { spool.id }
}

extension API {
  // The API reports thresholds on individual spools. Limit concurrent reads on small servers.
  fileprivate func lowSpools() async throws -> [LowSpool] {
    let stock: [Filament] = try await every("filaments")
    let stocked = stock.filter { $0.spoolCount > 0 }
    var low = [LowSpool]()
    for index in stride(from: 0, to: stocked.count, by: 4) {
      try Task.checkCancellation()
      try await withThrowingTaskGroup(of: [LowSpool].self) { group in
        for item in stocked[index...].prefix(4) {
          group.addTask {
            let page: Page<Spool> = try await self.get("filaments/" + item.id + "/spools")
            return page.data.filter(\.lowStock).map { LowSpool(filament: item.name, spool: $0) }
          }
        }
        for try await batch in group { low += batch }
      }
    }
    return low.sorted { $0.spool.remaining < $1.spool.remaining }
  }
}

@MainActor private final class LaunchActions: NSObject, UIApplicationDelegate, ObservableObject {
  @Published var action: String?
  func application(_ application: UIApplication, configurationForConnecting session: UISceneSession,
    options: UIScene.ConnectionOptions) -> UISceneConfiguration {
    action = options.shortcutItem?.type
    let configuration = UISceneConfiguration(name: nil, sessionRole: session.role)
    configuration.delegateClass = ShortcutScene.self
    return configuration
  }
}

private final class ShortcutScene: NSObject, UIWindowSceneDelegate {
  func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem,
    completionHandler: @escaping (Bool) -> Void) {
    NotificationCenter.default.post(name: .init("PocketShortcut"), object: shortcutItem.type)
    completionHandler(true)
  }
}

private struct LaunchDestination: Identifiable {
  let id: String
  var link = ""
}
