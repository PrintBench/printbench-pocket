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
@main struct PocketApp: App {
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
          Dashboard(disconnect: { self.bench = nil }).environmentObject(bench)
        } else {
          Connect(connected: { bench = $0 })
        }
      }.tint(.bench).environmentObject(lock)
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
      section("Models", "cube", "model:read", 0) { Models() }
      section("Queue", "list.clipboard", "queue:read", 1) { QueueScreen() }
      section("Filaments", "circle.circle", "filament:read", 2) { Filaments() }
      section("Prints", "clock.arrow.circlepath", "print:read", 3) { History() }
      section("Printers", "printer", "printer:read", 4) { Printers() }
        .badge(bench.maintenanceDue)
    }.sheet(isPresented: $account) {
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
          Section { AppLockSettings() }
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
              Image("Mark").resizable().frame(width: 26, height: 26)
              if bench.api.isDemo {
                Text("Demo").font(.caption.weight(.semibold)).foregroundStyle(Color.bench)
              }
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
