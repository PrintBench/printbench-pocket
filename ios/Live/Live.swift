import ActivityKit
import SwiftUI
import WidgetKit

struct PocketLive: Widget {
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

@main struct PocketWidgets: WidgetBundle {
  var body: some Widget {
    WorkshopWidget()
    PocketLive()
  }
}

private struct WorkshopEntry: TimelineEntry {
  let date = Date()
  var data: [String: String] = [:]
}

private struct WorkshopProvider: TimelineProvider {
  func placeholder(in context: Context) -> WorkshopEntry { WorkshopEntry() }
  func getSnapshot(in context: Context, completion: @escaping (WorkshopEntry) -> Void) { completion(entry) }
  func getTimeline(in context: Context, completion: @escaping (Timeline<WorkshopEntry>) -> Void) {
    completion(Timeline(entries: [entry], policy: .never))
  }
  private var entry: WorkshopEntry {
    let defaults = UserDefaults(suiteName: "group.com.owlmedia.printbench.pocket")
    return WorkshopEntry(data: defaults?.dictionary(forKey: "workshop") as? [String:String] ?? [:])
  }
}

private struct WorkshopWidget: Widget {
  var body: some WidgetConfiguration {
    StaticConfiguration(kind: "Workshop", provider: WorkshopProvider()) { entry in
      VStack(alignment: .leading, spacing: 3) {
        Label("Workshop", systemImage: "printer.fill").font(.headline).foregroundStyle(.mint)
        if let checked = entry.data["checked"] {
          ForEach(["Open", "Low stock", "Due"], id: \.self) { key in
            if let count = entry.data[key] { HStack {
              Text(key == "Open" ? "Open requests" : key == "Due" ? "Maintenance due" : key)
              Spacer()
              Text(count).bold()
            } }
          }
          if let status = entry.data["status"] { Text("Tracking · " + status).bold().lineLimit(1) }
          Text(checked).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
        } else { Text("Open Pocket to view your workshop.") }
      }.font(.caption).minimumScaleFactor(0.75).privacySensitive()
        .containerBackground(for: .widget) { Color.black }
        .foregroundStyle(.white)
    }.configurationDisplayName("Workshop").description("Last saved counts and tracked status.")
      .supportedFamilies([.systemSmall, .systemMedium])
  }
}
