import ActivityKit
import SwiftUI
import WidgetKit

@main struct PocketLive: Widget {
  var body: some WidgetConfiguration {
    ActivityConfiguration(for: PrintActivity.self) { context in
      HStack(spacing: 12) {
        Image(systemName: "printer.fill").font(.title).foregroundStyle(.mint)
        VStack(alignment: .leading, spacing: 4) {
          Text(context.attributes.name).font(.headline).lineLimit(1)
          Text(context.state.status).foregroundStyle(context.isStale ? .secondary : Color.mint)
            .lineLimit(1)
        }
        Spacer()
        Checked(context: context)
        RefreshButton(id: context.activityID)
      }.padding().activityBackgroundTint(Color(red: 0.043, green: 0.067, blue: 0.098))
        .foregroundStyle(.white)
    } dynamicIsland: { context in
      DynamicIsland {
        DynamicIslandExpandedRegion(.leading) {
          Label("PrintBench", systemImage: "printer.fill").foregroundStyle(.mint)
        }
        DynamicIslandExpandedRegion(.trailing) { Checked(context: context) }
        DynamicIslandExpandedRegion(.bottom) {
          HStack {
            Text(context.attributes.name).bold().lineLimit(1)
            RefreshButton(id: context.activityID)
            Spacer()
            Text(context.state.status).foregroundStyle(context.isStale ? .gray : .mint)
          }
        }
      } compactLeading: {
        Image(systemName: "printer.fill").foregroundStyle(.mint)
      } compactTrailing: {
        Text(context.isStale ? "Stale" : context.state.status).font(.caption2.bold()).lineLimit(1)
          .frame(maxWidth: 68)
      } minimal: {
        Image(systemName: context.isStale ? "clock" : "printer.fill").foregroundStyle(.mint)
      }
      .keylineTint(.mint)
    }
  }
}
struct Checked: View {
  let context: ActivityViewContext<PrintActivity>
  var body: some View {
    VStack(alignment: .trailing) {
      Text(context.isStale ? "Stale · open Pocket" : "Updated")
      Text(context.state.checked, style: .time)
    }.font(.caption).foregroundStyle(context.isStale ? .orange : .gray)
  }
}

struct RefreshButton: View {
  let id: String
  var body: some View {
    Button(intent: RefreshPrint(id)) { Image(systemName: "arrow.clockwise") }.tint(.mint)
      .accessibilityLabel("Refresh status")
  }
}
