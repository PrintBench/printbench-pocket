import SwiftUI

struct NamedItem: Decodable, Identifiable, Hashable {
  let id, name: String
}

enum ModelOperation: String, Identifiable {
  case queue, collections, move, delete, importURL
  var id: String { rawValue }
}

struct ModelActions: View {
  @EnvironmentObject var bench: Bench
  let model: Model
  @Binding var action: ModelOperation?
  var includeQueue = true
  var body: some View {
    if includeQueue && bench.can("queue:write") {
      Button {
        action = .queue
      } label: {
        Label("Add to queue", systemImage: "text.badge.plus")
      }
    }
    if bench.can("model:write") {
      Button {
        action = .collections
      } label: {
        Label("Add to collection", systemImage: "square.stack")
      }
      Button {
        action = .move
      } label: {
        Label("Move model", systemImage: "folder")
      }
    }
    if bench.can("model:delete") {
      Button(role: .destructive) {
        action = .delete
      } label: {
        Label("Delete model", systemImage: "trash")
      }
    }
  }
}

struct OperationSheet: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let operation: ModelOperation
  let model: Model?
  var deleted: () -> Void = {}
  var body: some View {
    NavigationStack {
      Group {
        if operation == .importURL {
          Transfer(model: nil)
        } else if let model {
          switch operation {
          case .queue: RequestEditor(model: model)
          case .collections: CollectionPicker(model: model)
          case .move: Transfer(model: model)
          case .delete:
            Form {
              Section {
                Label(model.name, systemImage: "cube").font(.headline)
                Text(
                  "Remove this model from \(model.libraryName)? Its files will stay in storage and future scans will skip it."
                )
              }
              Action("Confirm deletion", role: .destructive) {
                try await bench.write("models/" + model.id, method: "DELETE")
                dismiss()
                deleted()
              }
            }.pocketTitle("Delete model")
          case .importURL: EmptyView()
          }
        }
      }
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
    }
  }
}

private struct CollectionPicker: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let model: Model
  @State private var memberIDs: Set<String>?
  @State private var error: String?
  @State private var adding = false
  @State private var failed = false
  var body: some View {
    Group {
      if let memberIDs {
        Feed(path: "collections") { (collections: [NamedItem]) in
          Section("Add " + model.name + " to") {
            ForEach(collections) { group in
              let joined = memberIDs.contains(group.id)
              Button {
                adding = true
                Task {
                  defer { adding = false }
                  do {
                    try await bench.write(
                      "models/" + model.id + "/collections/" + group.id, method: "PUT")
                    dismiss()
                  } catch { self.error = error.localizedDescription }
                }
              } label: {
                HStack {
                  Label(group.name, systemImage: "square.stack.3d.up")
                  Spacer()
                  Image(systemName: joined ? "checkmark" : "plus")
                }
              }.disabled(joined || adding)
            }
          }
        }
      } else if !failed {
        ProgressView()
      } else {
        Button("Retry") { Task { await load() } }
      }
    }.task { await load() }.pocketTitle("Add to collection")
      .alert(
        "Couldn’t update collections",
        isPresented: Binding(get: { error != nil }, set: { _ in error = nil })
      ) {
        Button("OK") {}
      } message: {
        Text(error ?? "")
      }
  }
  private func load() async {
    failed = false
    do {
      let detail: Model = try await bench.api.get("models/" + model.id)
      memberIDs = Set((detail.collections ?? []).map(\.id))
    } catch {
      if !Task.isCancelled {
        failed = true
        self.error = error.localizedDescription
      }
    }
  }
}

private struct ImportStatus: Decodable {
  let id, state: String
  let modelPublicId, error: String?
}

private struct Transfer: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let model: Model?
  @State private var destination: NamedItem?
  @State private var input = ""
  @State private var pending = false
  @State private var job: ImportStatus?
  @State private var result: String?
  @State private var failure: String?
  private var missingAccess: Bool {
    !bench.can("library:read") || (model == nil && !bench.can("model:upload"))
  }
  private var validURL: Bool {
    guard let url = URLComponents(string: input.clean), let host = url.host, !host.isEmpty else {
      return false
    }
    return ["https", "http"].contains(url.scheme?.lowercased() ?? "") && url.user == nil
      && url.password == nil
  }
  var body: some View {
    Form {
      if missingAccess {
        Label(
          "Reconnect with library:read" + (model == nil ? " and model:upload" : "") + " access.",
          systemImage: "lock")
      } else if let result {
        Section {
          if result.hasPrefix("Move queued") {
            Label(result, systemImage: "clock")
          } else {
            Label(result, systemImage: "checkmark.circle.fill").foregroundStyle(.green)
          }
          if let id = job?.modelPublicId {
            NavigationLink("View imported model") { ModelScreen(id: id) }
          }
          Button("Done") { dismiss() }
        }
      } else {
        Group {
          if let model {
            Section("Move from " + model.libraryName) {
              Text(model.name).font(.headline)
              Text(model.path ?? model.name).font(.caption).foregroundStyle(.secondary)
            }
            Section {
              TextField("Keep current folder", text: $input).autocorrectionDisabled()
                .textInputAutocapitalization(.never)
            } header: {
              Text("New relative path (optional)")
            } footer: {
              Text(
                "The server moves the files. Notes, collections and share links stay with the model."
              )
            }
          } else {
            Section {
              TextField("Paste a model URL", text: $input, axis: .vertical).keyboardType(.URL)
                .autocorrectionDisabled().textInputAutocapitalization(.never).lineLimit(1...5)
            } header: {
              Text("Model link")
            } footer: {
              Text(
                "Use a MakerWorld or Thingiverse model page. Both require a connected account in PrintBench. Printables only allows downloads in a browser, so upload those files in PrintBench instead."
              )
            }
          }
          Section("Destination") {
            NavigationLink {
              LibraryPicker(current: model?.libraryId, selected: $destination)
            } label: {
              LabeledContent("Library", value: destination?.name ?? "Choose library")
            }
          }
        }.disabled(pending || job != nil)
        if let failure { Text(failure).foregroundStyle(.red) }
        if model == nil && job == nil && !input.clean.isEmpty && !validURL {
          Text("Paste the full link, including https://.").font(.footnote).foregroundStyle(
            .secondary)
        }
        if pending {
          HStack {
            ProgressView()
            Text(model == nil ? "Importing model…" : "Moving model…")
          }
          Text("You can close this screen. Accepted jobs continue on the server.").font(.footnote)
        } else if let destination {
          Action(
            job != nil
              ? "Check import status"
              : model == nil ? "Import model" : "Move to " + destination.name
          ) {
            if let model {
              var body: [String: Any] = ["destinationLibraryId": destination.id]
              if !input.clean.isEmpty { body["destinationPath"] = input.clean }
              try await bench.write("models/" + model.id + "/move", body)
            } else if job == nil {
              let bytes = try await bench.api.data(
                "imports", method: "POST", body: ["url": input.clean, "libraryId": destination.id])
              job = try JSONDecoder().decode(ImportStatus.self, from: bytes)
            }
            failure = nil
            pending = true
          }.disabled(model == nil && job == nil && !validURL)
        }
      }
    }.pocketTitle(model == nil ? "Import from URL" : "Move model")
      .task(id: pending) { if pending { await monitor() } }
  }

  private func monitor() async {
    defer { pending = false }
    do {
      for _ in 0..<30 {
        if let model {
          let updated: Model = try await bench.api.get("models/" + model.id)
          if updated.libraryId == destination?.id {
            result = "Moved to " + updated.libraryName
            bench.revision += 1
            return
          }
        } else if let job {
          if job.state == "failed" {
            failure = job.error ?? "Import failed. Check the link and account settings."
            self.job = nil
            return
          }
          if job.state == "complete" {
            result = "Model imported"
            bench.revision += 1
            return
          }
          self.job = try await bench.api.get("imports/" + job.id)
        }
        try await Task.sleep(for: .seconds(2))
      }
      if model != nil {
        result = "Move queued. Refresh the model later to confirm its location."
      } else {
        failure = "Still waiting for the server. Check again in a moment."
      }
    } catch {
      if !Task.isCancelled {
        if model != nil {
          result = "Move queued. Refresh the model to check its location."
        } else {
          failure = error.localizedDescription
        }
      }
    }
  }
}

private struct LibraryPicker: View {
  @Environment(\.dismiss) var dismiss
  let current: String?
  @Binding var selected: NamedItem?
  var body: some View {
    Feed(path: "libraries", query: ["acceptsUploads": "true"]) { (items: [NamedItem]) in
      ForEach(items) { item in
        Button {
          selected = item
          dismiss()
        } label: {
          HStack {
            Label(item.name, systemImage: "books.vertical")
            Spacer()
            if item.id == current {
              Text("Current")
            } else if item.id == selected?.id {
              Image(systemName: "checkmark")
            }
          }
        }.disabled(item.id == current)
      }
    }.pocketTitle("Choose library")
  }
}
