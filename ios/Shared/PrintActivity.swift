import ActivityKit
import AppIntents
import Foundation

struct PrintActivity: ActivityAttributes, Equatable {
  struct ContentState: Codable, Hashable {
    let status: String
    let checked: Date
  }
  enum Source: String, Codable { case printers, queue, prints }
  let source: Source
  let id: String
  let name: String
  var demo: Bool?
}

// LiveActivityIntent executes in the app process. The widget never receives a token.
struct RefreshPrint: LiveActivityIntent {
  static let title: LocalizedStringResource = "Refresh print status"
  static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
  @Parameter(title: "Activity") var activityID: String

  init() {}
  init(_ id: String) { activityID = id }
  func perform() async throws -> some IntentResult {
    #if POCKET_APP
      guard let live = Tracking.Live.activities.first(where: { $0.id == activityID })
      else { return .result() }
      #if DEBUG
        if live.attributes.demo == true {
          _ = try await Tracking.refresh(live, api: API(demo: .shared))
          return .result()
        }
      #endif
      guard live.attributes.demo != true, let credentials = Credentials.load() else {
        return .result()
      }
      _ = try await Tracking.refresh(live, api: API(credentials))
    #endif
    return .result()
  }
}
