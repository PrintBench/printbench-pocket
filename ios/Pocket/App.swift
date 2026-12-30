import SwiftUI

@MainActor final class Bench: ObservableObject {
  let api: API
  let account: Account
  @Published var demoPhotos: [String: [Data]] = [:]
  @Published var revision = 0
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
  static let bench = Color(red: 0.12, green: 0.65, blue: 0.77)
  static let ocean = LinearGradient(
    colors: [Color(red: 0.11, green: 0.5, blue: 0.86), Color(red: 0.17, green: 0.75, blue: 0.61)],
    startPoint: .bottomLeading, endPoint: .topTrailing)
}
struct Brand: View {
  var body: some View {
    HStack {
      Image("Mark").resizable().frame(width: 38, height: 38)
      (Text("Print") + Text("Bench").foregroundColor(.bench)).font(.title2.bold())
      Text("Pocket").font(.subheadline.weight(.medium)).foregroundStyle(.secondary)
    }
  }
}
@main struct PocketApp: App {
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
        if let bench {
          Dashboard(disconnect: { self.bench = nil }).environmentObject(bench)
        } else {
          Connect(connected: { bench = $0 })
        }
      }.tint(.bench)
    }
  }
}
struct Dashboard: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.scenePhase) var phase
  let disconnect: () -> Void
  @State private var account = false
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
    return 0
  }()
  var body: some View {
    TabView(selection: $tab) {
      section("Models", "square.grid.2x2", "model:read", 0) { Models() }
      section("Queue", "list.bullet.rectangle", "queue:read", 1) { QueueScreen() }
      section("Filaments", "circle.hexagongrid", "filament:read", 2) { Filaments() }
      section("Prints", "clock.arrow.circlepath", "print:read", 3) { History() }
      section("Printers", "printer", "printer:read", 4) { Printers() }
        .badge(bench.maintenanceDue)
    }.sheet(isPresented: $account) {
      NavigationStack {
        List {
          Section {
            Brand()
            Text(bench.account.user.name)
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
            ForEach(bench.account.token.scopes, id: \.self) { Text($0).font(.body.monospaced()) }
          }
          if !bench.api.isDemo {
            Action("Disconnect", role: .destructive) {
              try Credentials.clear()
              await Tracking.stop(demo: bench.api.isDemo)
              disconnect()
            }
          }
        }.pocketTitle("Connection").toolbar { Button("Done") { account = false } }
      }
    }
    .task(id: MonitorKey(phase: phase, revision: bench.revision)) {
      if phase == .active { await bench.monitor() }
    }
    .task(id: MonitorKey(phase: phase, revision: bench.revision)) {
      if phase == .active { await bench.loadMaintenance() }
    }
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
          Button {
            account = true
          } label: {
            HStack(spacing: 5) {
              Image("Mark").resizable().frame(width: 32, height: 32)
              if bench.api.isDemo { Badge(text: "Demo") }
            }
          }.accessibilityLabel("Connection")
        }
      }
    }.tabItem { Label(title, systemImage: icon) }.tag(tag)
  }
}
struct MonitorKey: Equatable {
  let phase: ScenePhase
  let revision: Int
}
