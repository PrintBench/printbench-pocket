import ActivityKit
import SwiftUI

enum Tracking {
  typealias Live = Activity<PrintActivity>
  static func current(demo: Bool) -> PrintActivity? {
    Live.activities.first {
      ($0.attributes.demo == true) == demo
        && ($0.activityState == .active || $0.activityState == .stale)
    }?.attributes
  }
  static func stop(demo: Bool = false) async {
    if !demo, Credentials.load() != nil { DeviceData().widget("status", nil) }
    for activity in Live.activities where (activity.attributes.demo == true) == demo {
      await activity.end(nil, dismissalPolicy: .immediate)
    }
  }
  static func content(_ status: String) -> ActivityContent<PrintActivity.ContentState> {
    ActivityContent(
      state: .init(status: status, checked: .now), staleDate: .now.addingTimeInterval(75))
  }
  static func status(_ target: PrintActivity, api: API) async throws -> (String, Bool) {
    let path = target.source.rawValue + "/" + target.id
    switch target.source {
    case .queue:
      let item: RequestItem = try await api.get(path)
      return (RequestItem.label(item.status), RequestItem.closed.contains(item.status))
    case .prints:
      let run: Run = try await api.get(path)
      return (
        run.status.replacingOccurrences(of: "_", with: " ").capitalized, run.status != "in_progress"
      )
    case .printers:
      let probe: Probe = try await api.get(path + "/status")
      return (probe.label, false)
    }
  }
  static func refresh(_ live: Live, api: API) async throws -> Bool {
    let (state, finished) = try await status(live.attributes, api: api)
    try Task.checkCancellation()
    api.widget("status", state)
    let update = content(state)
    if finished {
      await live.end(update, dismissalPolicy: .after(.now.addingTimeInterval(120)))
    } else {
      await live.update(update)
    }
    return finished
  }
}

extension Bench {
  func track(_ target: PrintActivity) async throws {
    guard ActivityAuthorizationInfo().areActivitiesEnabled else {
      throw Failure("Enable Live Activities for PrintBench Pocket in Settings.")
    }
    let (state, finished) = try await Tracking.status(target, api: api)
    guard !finished else { throw Failure("This print is already closed.") }
    await Tracking.stop(demo: api.isDemo)
    tracking = nil
    _ = try Tracking.Live.request(
      attributes: target, content: Tracking.content(state), pushType: nil)
    api.widget("status", state)
    tracking = target
  }
  func monitor() async {
    while !Task.isCancelled {
      tracking = Tracking.current(demo: api.isDemo)
      if let target = tracking,
        let live = Tracking.Live.activities.first(where: { $0.attributes == target })
      {
        do {
          if try await Tracking.refresh(live, api: api), tracking == target { tracking = nil }
        } catch {
          // Preserve the last successful reading. ActivityKit marks it stale on schedule.
        }
      }
      do { try await Task.sleep(for: .seconds(20)) } catch { return }
    }
  }
}
struct TrackButton: View {
  @EnvironmentObject var bench: Bench
  let target: PrintActivity
  private var item: PrintActivity {
    var value = target
    if bench.api.isDemo { value.demo = true }
    return value
  }
  var body: some View {
    Section {
      if bench.tracking == item {
        Action("Stop Live Activity") {
          await Tracking.stop(demo: bench.api.isDemo)
          bench.tracking = nil
        }
      } else {
        Action(bench.tracking == nil ? "Start Live Activity" : "Replace Live Activity") {
          try await bench.track(item)
        }
      }
    } footer: {
      Text(
        "Shows \(target.source == .printers ? "printer connectivity and reported state":"the recorded status") on your Lock Screen and Dynamic Island. Updates automatically while Pocket is open. Tap refresh on the activity for a new reading in the background."
      )
    }
  }
}
