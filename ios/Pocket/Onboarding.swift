import SwiftUI

struct Connect: View {
  @EnvironmentObject var lock: AppLock
  enum Step: Int { case welcome, server, token, ready }
  let connected: (Bench) -> Void
  @State private var step = Step.welcome
  @State private var address = ""
  @State private var token = ""
  @State private var unavailable = false
  @State private var browse = false
  @State private var saved: Credentials?
  @State private var verified: Bench?
  @State private var busy = false
  @State private var restoring = true
  @State private var error: String?
  @State private var showHelp = false
  @FocusState private var focused: Bool
  @Environment(\.accessibilityReduceMotion) private var reduceMotion

  private var endpoint: URL? { try? Credentials.endpoint(address) }
  private var settings: URL? {
    guard let endpoint else { return nil }
    let url = endpoint.deletingLastPathComponent().deletingLastPathComponent().appending(
      path: "settings")
    var parts = URLComponents(url: url, resolvingAgainstBaseURL: false)
    parts?.fragment = "api-tokens"
    return parts?.url
  }
  private var label: String {
    switch step {
    case .welcome: return "Get started"
    case .server: return "Continue"
    case .token: return "Verify connection"
    case .ready: return "Open PrintBench"
    }
  }

  var body: some View {
    ZStack {
      Color.canvas.ignoresSafeArea()
      if restoring {
        VStack(spacing: 24) {
          Brand()
          ProgressView("Connecting…")
        }
      } else {
        VStack(spacing: 0) {
          header
          ScrollView {
            VStack(alignment: .leading, spacing: 18) {
              switch step {
              case .welcome: welcome
              case .server: server
              case .token: access
              case .ready: ready
              }
              if let error {
                Label(error, systemImage: "exclamationmark.circle").font(.subheadline)
                  .foregroundStyle(.red)
              }
            }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 20).id(step)
          }.scrollIndicators(.hidden).scrollDismissesKeyboard(.interactively)
          Button(action: advance) {
            HStack {
              if busy {
                ProgressView().tint(.white)
                Text("Connecting…")
              } else {
                Text(label)
                Image(systemName: "arrow.right").font(.subheadline.bold())
              }
            }.font(.headline).foregroundStyle(.white).frame(maxWidth: .infinity).frame(
              minHeight: 55
            )
            .background(Color.adaptive(0x007B94, 0x006C82), in: RoundedRectangle(cornerRadius: 11))
          }.disabled(blocked).opacity(blocked && !busy ? 0.48 : 1).padding(.vertical, 12)
          if !focused {
            Label("Token stored securely in Keychain", systemImage: "lock.fill").font(
              .caption
            ).foregroundStyle(.secondary).padding(.bottom, 8)
          }
        }.padding(.horizontal, 24).frame(maxWidth: 550).disabled(busy)
      }
    }.task {
      guard restoring else { return }
      #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-PocketUITest") {
          restoring = false
          return
        }
      #endif
      saved = Credentials.load()
      if let saved {
        address = saved.server.absoluteString
        await verify(saved)
      }
      restoring = false
    }.sheet(isPresented: $showHelp) { TokenGuide(settings: settings) }
  }

  private var header: some View {
    HStack {
      if step == .welcome {
        Brand()
      } else {
        Button {
          move(step == .server ? .welcome : step == .ready ? .token : .server)
        } label: {
          Image(systemName: "chevron.left").font(.headline).foregroundStyle(.primary).frame(
            width: 44, height: 44
          ).background(.quaternary, in: Circle())
        }.accessibilityLabel("Back")
        Spacer()
        HStack(spacing: 5) {
          ForEach(1...3, id: \.self) { index in
            Capsule().fill(index <= step.rawValue ? Color.bench : Color.secondary.opacity(0.2))
              .frame(width: 28, height: 5)
          }
        }.accessibilityElement().accessibilityLabel("Step \(step.rawValue) of 3")
        Spacer()
        Image("Mark").resizable().frame(width: 36, height: 36).padding(4)
      }
    }.frame(maxWidth: .infinity, alignment: .leading).padding(.top, 10)
  }

  @ViewBuilder private var welcome: some View {
    BuildPlate().aspectRatio(1.65, contentMode: .fit).accessibilityHidden(true)
    title(
      "Your workshop,\nin your pocket.",
      "Browse models, queue the next job and follow a print from your Lock Screen.")
    VStack(alignment: .leading, spacing: 12) {
      Text("What you’ll need").font(.subheadline.weight(.semibold))
      Label("Your PrintBench server address", systemImage: "server.rack")
      Label("A personal API token", systemImage: "key.horizontal")
    }.labelStyle(SetupLabel()).font(.subheadline)
      .frame(maxWidth: .infinity, alignment: .leading).padding(16).benchPanel()
  }

  @ViewBuilder private var server: some View {
    emblem("server.rack")
    title(
      "Find your server",
      "Enter the address you use to open PrintBench. Include the full path if it’s hosted in a subfolder."
    )
    VStack(alignment: .leading, spacing: 9) {
      Text("Server address").font(.subheadline.bold())
      TextField(
        "Server address", text: $address, prompt: Text(verbatim: "https://prints.example.com")
      ).keyboardType(.URL).submitLabel(.next)
        .accessibilityLabel("Server address").modifier(EntryStyle()).focused($focused).onSubmit {
          if !blocked { advance() }
        }
    }
    if let saved {
      VStack(alignment: .leading, spacing: 12) {
        if unavailable && DeviceData.enabled {
          Button("Browse saved data") { browse = true }.sheet(isPresented: $browse) {
            NavigationStack { SavedWorkshop().toolbar { Button("Done") { browse = false } } }
          }
        }
        Button("Retry \(saved.server.host() ?? "saved server")") { Task { await verify(saved) } }
        Action("Forget saved connection", role: .destructive) {
          try Credentials.clear()
          await Tracking.stop()
          self.saved = nil
          address = ""
          error = nil
        }
      }
    } else {
      hint(
        "wifi",
        "If you usually connect over Wi-Fi or a VPN, connect your iPhone to the same network first."
      )
    }
  }

  @ViewBuilder private var access: some View {
    title(
      "Connect your account",
      "Create a personal token in PrintBench under Account settings → API tokens, then paste it below."
    )
    HStack {
      Image(systemName: "lock.shield").foregroundStyle(Color.bench)
      Text(
        endpoint?.deletingLastPathComponent().deletingLastPathComponent().absoluteString ?? address
      ).font(.subheadline.weight(.medium))
      Spacer()
      Button("Edit") { move(.server) }.font(.subheadline.bold())
    }
    VStack(alignment: .leading, spacing: 10) {
      Text("Personal API token").font(.subheadline.bold())
      SecureField("Paste your token", text: $token).textContentType(.oneTimeCode).submitLabel(.go)
        .modifier(EntryStyle()).focused($focused).onSubmit { if !blocked { advance() } }
    }
    Button {
      showHelp = true
    } label: {
      Label("How to create a token", systemImage: "questionmark.circle").font(.subheadline.bold())
    }
    if let settings {
      Link(destination: settings) {
        Label("Open token settings", systemImage: "arrow.up.right.square").font(.subheadline.bold())
      }
    }
  }

  @ViewBuilder private var ready: some View {
    if let verified {
      emblem("checkmark.circle.fill")
      title(
        "You’re connected",
        "Signed in as \(verified.account.user.name) on \(verified.api.credentials.server.host() ?? address)."
      )
      VStack(alignment: .leading, spacing: 12) {
        Text("Protect Pocket on this device?").font(.headline)
        AppLockSettings()
      }.padding(16).benchPanel()
      VStack(alignment: .leading, spacing: 14) {
        Text("Available in Pocket").font(.headline)
        ForEach(Self.sections, id: \.0) { name, scope in
          let allowed = verified.can(scope + ":read")
          HStack {
            Image(systemName: allowed ? "checkmark.circle.fill" : "lock").foregroundStyle(
              allowed ? Color.bench : .secondary)
            Text(name)
            Spacer()
            Text(
              !allowed
                ? "No access"
                : verified.can(scope + (scope == "printer" ? ":send" : ":write"))
                  ? (scope == "printer" ? "View & send" : "View & edit") : "View only"
            ).foregroundStyle(.secondary)
          }.font(.subheadline)
        }
      }.padding(16).benchPanel()
      Text("Your PrintBench role also applies. Go back to use a different token.").font(.footnote)
        .foregroundStyle(.secondary)
    }
  }
  static let sections = [
    ("Models", "model"), ("Queue", "queue"), ("Filaments", "filament"), ("Prints", "print"),
    ("Printers", "printer"),
  ]

  private var blocked: Bool {
    busy || lock.checking || (step == .server && address.clean.isEmpty) || (step == .token && token.clean.isEmpty)
  }
  private func title(_ heading: String, _ detail: String) -> some View {
    VStack(alignment: .leading, spacing: 12) {
      Text(heading).font(.largeTitle.weight(.semibold)).tracking(-0.8).accessibilityAddTraits(
        .isHeader)
      Text(detail).font(.body).foregroundStyle(Color.muted).lineSpacing(3)
    }.fixedSize(horizontal: false, vertical: true)
  }
  private func emblem(_ symbol: String) -> some View {
    Image(systemName: symbol).font(.system(size: 34, weight: .medium)).foregroundStyle(Color.bench)
      .frame(width: 74, height: 74).background(
        Color.bench.opacity(0.1), in: RoundedRectangle(cornerRadius: 22))
  }
  private func hint(_ icon: String, _ text: String) -> some View {
    Label(text, systemImage: icon).font(.subheadline).foregroundStyle(.secondary).lineSpacing(3)
  }
  private func move(_ next: Step) {
    focused = false
    error = nil
    if next != .ready { verified = nil }
    if next == .server || next == .welcome { token = "" }
    withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) { step = next }
  }
  private func advance() {
    focused = false
    error = nil
    switch step {
    case .welcome: move(.server)
    case .server:
      do {
        _ = try Credentials.endpoint(address)
        move(.token)
      } catch { self.error = error.localizedDescription }
    case .token: Task { await verify(nil) }
    case .ready:
      guard let verified else { return }
      do {
        try verified.api.credentials.save()
        DeviceData.reset(connection: verified.api.device)
        busy = true
        Task {
          await Tracking.stop()
          connected(verified)
        }
      } catch { self.error = error.localizedDescription }
    }
  }
  @MainActor private func verify(_ saved: Credentials?) async {
    busy = true
    error = nil
    defer { busy = false }
    do {
      let api = API(try saved ?? Credentials(address: address, token: token))
      let account: Account = try await api.get("me")
      let bench = Bench(api, account)
      if saved != nil {
        connected(bench)
        return
      }
      guard Self.sections.contains(where: { bench.can($0.1 + ":read") }) else {
        throw Failure(
          "This token can’t open any sections. Choose at least one read permission and try again.")
      }
      verified = bench
      move(.ready)
    } catch {
      unavailable = saved != nil && error is URLError
      if saved != nil { move(.server) }
      self.error = error.localizedDescription
    }
  }
}

private struct EntryStyle: ViewModifier {
  @Environment(\.isFocused) var active
  func body(content: Content) -> some View {
    content.textInputAutocapitalization(.never).autocorrectionDisabled().padding(16)
      .background(
        Color.panel, in: RoundedRectangle(cornerRadius: 10)
      )
      .overlay(
        RoundedRectangle(cornerRadius: 10).stroke(
          active ? Color.bench : Color.rule, lineWidth: 1))
  }
}

private struct TokenGuide: View {
  let settings: URL?
  @Environment(\.dismiss) var dismiss
  var body: some View {
    NavigationStack {
      List {
        Section("1 · Open Account settings") {
          Text("Sign in to your PrintBench server and find API tokens.")
          if let settings { Link("Open token settings", destination: settings) }
        }
        Section("2 · Choose access") {
          Text(
            "Name the token PrintBench Pocket and select an expiry. Choose read access for the sections you want."
          )
          ForEach(Connect.sections, id: \.0) { name, scope in
            LabeledContent(name, value: scope + ":read")
          }
          Text(
            "Add write permissions for editing and like:write for favourites. Printer status requires printer:send, which also lets you send jobs. Printer maintenance uses printer:read, and print:write to record it as done."
          )
        }
        Section("Model management") {
          Text(
            "Choose library:read to select a destination. Add model:upload to import links, model:write to move models or add them to collections, and model:delete to remove models. Queue requests need queue:write."
          )
        }
        Section("3 · Copy the token") {
          Text(
            "Select Create token. Copy the new token while it’s visible and paste it into Pocket.")
        }
      }.pocketTitle("Create a token").toolbar {
        Button("Done") { dismiss() }
      }
    }
  }
}

private struct BuildPlate: View {
  var body: some View {
    ZStack {
      LinearGradient(
        colors: [.adaptive(0xF2F6F7, 0x192733), .adaptive(0xD7E7E9, 0x112028)],
        startPoint: .top, endPoint: .bottom)
      Canvas { context, size in
        let w = size.width
        let h = size.height
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
          CGPoint(x: w * (0.5 + (x - y) * 0.215), y: h * (0.745 + (x + y) * 0.107))
        }
        var grid = Path()
        for i in -16...16 {
          let t = CGFloat(i) / 8
          grid.move(to: point(t, -2))
          grid.addLine(to: point(t, 2))
          grid.move(to: point(-2, t))
          grid.addLine(to: point(2, t))
        }
        context.stroke(grid, with: .color(Color.muted.opacity(0.38)), lineWidth: 0.6)
        let outline = Path { p in
          p.move(to: point(-1, -1))
          p.addLine(to: point(1, -1))
          p.addLine(to: point(1, 1))
          p.addLine(to: point(-1, 1))
          p.closeSubpath()
        }
        context.fill(outline, with: .color(Color.panel.opacity(0.42)))
        context.stroke(outline, with: .color(Color.bench.opacity(0.7)), lineWidth: 1)
      }
      GeometryReader { geo in
        Image("Vase").resizable().scaledToFit().frame(height: geo.size.height * 0.81).shadow(
          color: .black.opacity(0.16), radius: 10, y: 7
        ).position(x: geo.size.width / 2, y: geo.size.height * 0.47)
      }
    }.benchPanel()
  }
}

private struct SetupLabel: LabelStyle {
  func makeBody(configuration: Configuration) -> some View {
    HStack(spacing: 12) {
      configuration.icon.frame(width: 30, height: 30).foregroundStyle(Color.bench)
        .background(Color.bench.opacity(0.1), in: RoundedRectangle(cornerRadius: 9))
      configuration.title
    }
  }
}
