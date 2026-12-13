import SwiftUI

@MainActor final class Bench: ObservableObject {
  let api: API
  let account: Account
  @Published var revision = 0
  @Published var tracking = Tracking.current
  init(_ api: API, _ account: Account) {
    self.api = api
    self.account = account
  }
  func can(_ scope: String) -> Bool { account.token.scopes.contains(scope) }
  func write(_ path: String, _ body: [String: Any]? = nil, method: String = "POST") async throws {
    _ = try await api.data(path, method: method, body: body)
    revision += 1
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
  @State private var bench: Bench?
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
struct Connect: View {
  let connected: (Bench) -> Void
  @State private var address = ""
  @State private var token = ""
  @State private var hasSaved = false
  @State private var busy = false
  @State private var error: String?
  var body: some View {
    NavigationStack {
      Form {
        Section {
          VStack(alignment: .leading, spacing: 16) {
            Brand()
            Text(
              "Connect to your PrintBench instance to browse models, manage stock and follow prints."
            ).foregroundStyle(.secondary)
          }.padding(.vertical, 10)
        }
        Section("Your instance") {
          TextField("Server address (https://…)", text: $address).keyboardType(.URL)
          SecureField("Personal API token", text: $token).textContentType(.oneTimeCode)
        }.textInputAutocapitalization(.never).autocorrectionDisabled()
        Section {
          Button {
            Task { await connect() }
          } label: {
            HStack {
              Spacer()
              if busy { ProgressView() } else { Text("Connect").bold() }
              Spacer()
            }
          }.disabled(busy || address.isEmpty || token.isEmpty)
        } footer: {
          Text(
            "Create a personal token in PrintBench on desktop. Pocket stores it in this iPhone’s Keychain."
          )
        }
        if let error { Text(error).foregroundStyle(.red) }
        if hasSaved && !busy {
          Button("Retry saved connection") { Task { await connect(Credentials.load()) } }
          Action("Forget saved connection", role: .destructive) {
            try Credentials.clear()
            await Tracking.stop()
            hasSaved = false
            error = nil
            address = ""
          }
        }
      }.disabled(busy)
    }.task {
      if let saved = Credentials.load() {
        hasSaved = true
        address = saved.server.absoluteString
        await connect(saved)
      }
    }
  }
  @MainActor func connect(_ saved: Credentials? = nil) async {
    busy = true
    error = nil
    defer { busy = false }
    do {
      let credentials = try saved ?? Credentials(address: address, token: token)
      let api = API(credentials)
      let account: Account = try await api.get("me")
      if saved == nil {
        try credentials.save()
        await Tracking.stop()
      }
      connected(Bench(api, account))
    } catch { self.error = error.localizedDescription }
  }
}

struct Dashboard: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.scenePhase) var phase
  let disconnect: () -> Void
  @State private var account = false
  @State private var tab = 0
  var body: some View {
    TabView(selection: $tab) {
      section("Models", "square.grid.2x2", "model:read", 0) { Models() }
      section("Queue", "list.bullet.rectangle", "queue:read", 1) { QueueScreen() }
      section("Filaments", "circle.hexagongrid", "filament:read", 2) { Filaments() }
      section("Prints", "clock.arrow.circlepath", "print:read", 3) { History() }
      section("Printers", "printer", "printer:read", 4) { Printers() }
    }.sheet(isPresented: $account) {
      NavigationStack {
        List {
          Section {
            Brand()
            Text(bench.account.user.name)
            Text(bench.api.credentials.server.absoluteString).font(.footnote).foregroundStyle(
              .secondary)
          }
          if let target = bench.tracking {
            Section("Live Activity") {
              Text(target.name)
              Action("Stop Live Activity") {
                await Tracking.stop()
                bench.tracking = nil
              }
            }
          }
          Section("Token access") {
            ForEach(bench.account.token.scopes, id: \.self) { Text($0).font(.body.monospaced()) }
          }
          Action("Disconnect", role: .destructive) {
            try Credentials.clear()
            await Tracking.stop()
            disconnect()
          }
        }.navigationTitle("Connection").toolbar { Button("Done") { account = false } }
      }
    }
    .task(id: MonitorKey(phase: phase, revision: bench.revision)) {
      if phase == .active { await bench.monitor() }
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
      .navigationTitle(title).toolbar {
        ToolbarItem(placement: .topBarLeading) {
          Button {
            account = true
          } label: {
            Image("Mark").resizable().frame(width: 32, height: 32)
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
