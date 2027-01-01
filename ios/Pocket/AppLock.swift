import LocalAuthentication
import SwiftUI

@MainActor final class AppLock: ObservableObject {
  private static let key = "pocketAppLock"
  @Published private(set) var enabled = UserDefaults.standard.bool(forKey: key)
  @Published private(set) var hasOpened = !UserDefaults.standard.bool(forKey: key)
  @Published private(set) var checking = false
  @Published private(set) var message: String?
  private var context: LAContext?
  private var shield: UIWindow?
  private weak var content: UIWindow?
  private var locked = false

  // A separate window covers presented sheets too, without discarding unsaved edits.
  func cover(_ scene: UIWindowScene) {
    guard enabled, hasOpened, shield == nil else { return }
    content = scene.keyWindow
    content?.accessibilityElementsHidden = true
    content?.isUserInteractionEnabled = false
    let window = UIWindow(windowScene: scene)
    window.windowLevel = .alert + 1
    window.rootViewController = UIHostingController(rootView: LockedScreen(lock: self))
    window.backgroundColor = .systemBackground
    shield = window
    window.makeKeyAndVisible()
  }

  func background() {
    context?.invalidate()
    context = nil
    checking = false
    message = nil
    locked = enabled
  }

  func activate() {
    if !locked { dismissShield() }
  }

  private func dismissShield() {
    content?.accessibilityElementsHidden = false
    content?.isUserInteractionEnabled = true
    content?.makeKey()
    content = nil
    shield?.isHidden = true
    shield = nil
  }

  func authenticate(setting: Bool? = nil) {
    guard !checking else { return }
    let request = LAContext()
    context = request
    checking = true
    message = nil
    let reason = setting == nil ? "Unlock PrintBench Pocket" : "Change App lock for PrintBench Pocket"
    Task {
      do {
        let success = try await request.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)
        guard context === request else { return }
        guard success else { throw LAError(.authenticationFailed) }
        if let setting {
          UserDefaults.standard.set(setting, forKey: Self.key)
          enabled = setting
          if setting { DeviceData.hideWidget() }
        } else {
          hasOpened = true
          locked = false
        }
        if UIApplication.shared.applicationState == .active { dismissShield() }
      } catch {
        guard context === request else { return }
        message = error.localizedDescription
      }
      context = nil
      checking = false
    }
  }
}

struct LockedScreen: View {
  @ObservedObject var lock: AppLock

  var body: some View {
    ZStack {
      Color.canvas.ignoresSafeArea()
      VStack(spacing: 20) {
        Brand()
        Image(systemName: "lock.fill").font(.largeTitle).foregroundStyle(Color.bench)
        Text("Pocket is locked").font(.headline)
        if let message = lock.message { Text(message).font(.callout) }
        Button("Unlock") { lock.authenticate() }
          .buttonStyle(.borderedProminent).tint(.bench).disabled(lock.checking)
      }.multilineTextAlignment(.center).padding()
    }
  }
}

struct AppLockSettings: View {
  @EnvironmentObject var lock: AppLock

  var body: some View {
    VStack(alignment: .leading, spacing: 10) {
      Toggle("App lock", isOn: Binding(get: { lock.enabled }, set: { lock.authenticate(setting: $0) }))
        .disabled(lock.checking)
      if let message = lock.message { Text(message).font(.callout).foregroundStyle(.secondary) }
      Text("Require Face ID, Touch ID or your device passcode when you open or return to Pocket. Live Activities stay visible.")
        .font(.footnote).foregroundStyle(.secondary)
    }
  }
}
