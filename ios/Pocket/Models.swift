import SwiftUI

struct Model: Decodable, Identifiable {
  var id: String { publicId }
  let publicId, name, libraryName: String
  let thumbnailFileId: String?
  let libraryId, path: String?
  let totalSize: Int64?
  let creator: NamedItem?
  let creatorId: String?
  let collections: [NamedItem]?
  var size: String {
    totalSize.map { ByteCountFormatter.string(fromByteCount: $0, countStyle: .file) } ?? "Unknown"
  }
  var location: String {
    let folder = path ?? "Root"
    // Many model folders repeat the title directly above this line.
    let parent = folder.hasSuffix("/" + name) ? String(folder.dropLast(name.count + 1)) : folder
    return "\(libraryName) · \(parent)"
  }
  var fileSummary: String { "\(fileCount) \(fileCount == 1 ? "file" : "files") · \(size)" }
  var memberships: String { (collections ?? []).map(\.name).joined(separator: ", ") }
  let fileCount: Int
  let notes: String?
  let liked: Bool?
  let tags: [String]?
  let files: [Part]?
  let printCount: Int?
}
struct Part: Decodable, Identifiable {
  let id, filename: String
  let missing: Bool
  let size: Int64
  let suffix: String
  enum CodingKeys: String, CodingKey {
    case id, filename, missing, size
    case suffix = "extension"
  }
}
private struct Thumbnail: View {
  @EnvironmentObject var bench: Bench
  let model: Model
  var detail = false
  @State private var image: UIImage?

  // Keep each model's backdrop stable when filtering or reordering the gallery.
  private static let palette: [Color] = [
    .adaptive(0xD6E9E6, 0x17393D), .adaptive(0xE4E9D9, 0x283328),
    .adaptive(0xEFDFD6, 0x3F302E), .adaptive(0xE6E3D5, 0x363428),
    .adaptive(0xE4DFEF, 0x302C44), .adaptive(0xEBE4D5, 0x393328),
    .adaptive(0xD9E5F1, 0x233447),
  ]
  private var backdrop: Color {
    Self.palette[model.id.utf8.reduce(0) { $0 + Int($1) } % Self.palette.count]
  }

  var body: some View {
    backdrop.aspectRatio(detail ? 1.45 : 4 / 3, contentMode: .fit)
      .overlay {
        LinearGradient(
          colors: [.white.opacity(0.18), .clear], startPoint: .topLeading,
          endPoint: .bottomTrailing)
        if let image {
          Image(uiImage: image).resizable().scaledToFit().padding(detail ? 16 : 9)
            .shadow(color: .black.opacity(0.10), radius: 5, y: 4)
            .accessibilityHidden(true)
        } else {
          Image(systemName: "cube").font(.largeTitle).foregroundStyle(Color.muted)
        }
      }
      .overlay(alignment: .bottomTrailing) {
        if let ext = model.files?.first?.suffix, !ext.isEmpty {
          Text(ext.uppercased()).font(.caption2.monospaced().weight(.medium))
            .foregroundStyle(.white).padding(.horizontal, 6).padding(.vertical, 3)
            .background(.black.opacity(0.50), in: RoundedRectangle(cornerRadius: 4)).padding(8)
        }
      }
      .task(id: model.thumbnailFileId) {
        image = nil
        if let id = model.thumbnailFileId,
          let bytes = try? await bench.api.thumbnail(id, detail: detail), !Task.isCancelled
        {
          image = UIImage(data: bytes)
        }
      }
  }
}

private struct ModelCard: View {
  let model: Model
  @Environment(\.dynamicTypeSize) private var type
  var body: some View {
    VStack(alignment: .leading, spacing: 0) {
      Thumbnail(model: model)
        .overlay(alignment: .topLeading) {
          if model.liked == true {
            Image(systemName: "heart.fill").font(.caption).foregroundStyle(Color.critical)
              .padding(6).background(Color.panel, in: Circle()).padding(8).accessibilityLabel(
                "Liked")
          }
        }
      VStack(alignment: .leading, spacing: 5) {
        Text(model.name).font(.subheadline.weight(.semibold)).foregroundStyle(Color.ink)
        Text(model.location).truncationMode(.middle)
        Label(
          model.creator?.name ?? (model.creatorId == nil ? "Unassigned" : "See details"),
          systemImage: "person")
        Label(
          model.collections == nil
            ? "See details"
            : model.memberships.isEmpty ? "No collection" : model.memberships,
          systemImage: "square.stack")
        Label(model.fileSummary, systemImage: "doc.on.doc").monospacedDigit()
      }.font(.caption).foregroundStyle(Color.muted).labelStyle(CardLabel())
        .lineLimit(type.isAccessibilitySize ? nil : 1).padding(11)
    }.benchPanel()
  }
}

private enum ModelGroup: Hashable {
  case creator(NamedItem)
  case collection(NamedItem)
  case tag(NamedItem)

  var title: String {
    switch self {
    case .creator(let item), .collection(let item), .tag(let item): return item.name
    }
  }

  var query: [String: String] {
    switch self {
    case .creator(let item): return ["creatorId": item.id]
    case .collection(let item): return ["collectionId": item.id]
    case .tag(let item): return ["tagId": item.id]
    }
  }
}

private struct QuickHit: Decodable {
  let kind, id, label: String
  let publicId, detail: String?
  var group: ModelGroup? {
    let item = NamedItem(id: id, name: label)
    switch kind {
    case "creator": return .creator(item)
    case "collection": return .collection(item)
    case "tag": return .tag(item)
    default: return nil
    }
  }
}

struct Models: View {
  @EnvironmentObject private var bench: Bench
  @State private var matches: [QuickHit] = []
  @State private var submitted = false
  @ScaledMetric(relativeTo: .body) private var cardWidth: CGFloat = 145
  private let group: ModelGroup?
  init() { group = nil }
  fileprivate init(group: ModelGroup) { self.group = group }
  @State private var action: ModelOperation?
  @State private var target: Model?
  @State private var query = ""
  @State private var term = ""
  @State private var liked = false
  @State private var selection: String?
  @State private var showingCollections = false
  var body: some View {
    Group {
      if let group {
        grid.pocketTitle(group.title)
      } else {
        searchResults.searchable(
          text: $query, placement: .navigationBarDrawer(displayMode: .always),
          prompt: "Search all models")
          .onSubmit(of: .search) { submitted = true }
          .task(id: query) {
            submitted = false
            matches = []
            let text = query.clean
            guard !text.isEmpty else { term = ""; return }
            do {
              try await Task.sleep(for: .milliseconds(300))
              if text.utf16.count <= 200 && !submitted {
                let page: Page<QuickHit> = try await bench.api.get("search/quick", ["q": text])
                try Task.checkCancellation()
                matches = page.data.filter { $0.publicId != nil || $0.group != nil }
              }
            } catch {
              if Task.isCancelled { return }
              // Older servers can still search the complete model library.
            }
            term = text
          }
          .toolbar {
            Button {
              showingCollections = true
            } label: {
              Label("Collections", systemImage: "square.stack")
            }
            Button {
              target = nil
              action = .importURL
            } label: {
              Label("Import model", systemImage: "plus")
            }
            Button {
              liked.toggle()
            } label: {
              Image(systemName: liked ? "heart.fill" : "heart")
            }.disabled(!query.isEmpty).accessibilityLabel(liked ? "Show all" : "Show liked")
          }
      }
    }
    .navigationDestination(item: $selection) { ModelScreen(id: $0) }
    .navigationDestination(isPresented: $showingCollections) { ModelCollections() }
    .sheet(item: $action) { item in OperationSheet(operation: item, model: target) }
  }

  @ViewBuilder private var searchResults: some View {
    if !submitted && !matches.isEmpty && term == query.clean {
      List {
        ForEach(matches.indices, id: \.self) { index in
          let hit = matches[index]
          NavigationLink {
            if let group = hit.group { Models(group: group) }
            else if let id = hit.publicId { ModelScreen(id: id) }
          } label: {
            VStack(alignment: .leading, spacing: 4) {
              Text(hit.label).font(.headline)
              Text([hit.kind.capitalized, hit.detail].compactMap { $0 }.joined(separator: " · "))
                .font(.caption).foregroundStyle(Color.muted)
            }
          }
        }
        Button("Search all models") { submitted = true }
      }
    } else if !query.clean.isEmpty && term != query.clean {
      ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
    } else {
      grid
    }
  }

  private var grid: some View {
    Feed(
      path: term.isEmpty ? (liked ? "me/likes" : "models") : "search",
      query: group?.query ?? (term.isEmpty ? [:] : ["q": term]), panels: true
    ) { (models: [Model]) in
      LazyVGrid(
        columns: [GridItem(.adaptive(minimum: min(cardWidth, 285)), spacing: 12)],
        alignment: .leading, spacing: 12
      ) {
        ForEach(models) { model in
          Button {
            selection = model.id
          } label: {
            ModelCard(model: model)
          }.buttonStyle(.plain)
            .contextMenu {
              ModelActions(
                model: model,
                action: Binding(
                  get: { action },
                  set: {
                    target = model
                    action = $0
                  }))
            }
        }
      }.panelRow()
    }.id(term + "|" + String(liked))
  }
}

struct ModelScreen: View {
  @Environment(\.dismiss) private var dismiss
  @State private var action: ModelOperation?
  @EnvironmentObject var bench: Bench
  let id: String
  @State private var actionModel: Model?
  @State private var logging = false
  @State private var editing = false
  var body: some View {
    Detail(path: "models/" + id, topMargin: 0) { (model: Model) in
      VStack(alignment: .leading, spacing: 14) {
        VStack(alignment: .leading, spacing: 0) {
          Thumbnail(model: model, detail: true)
            .overlay(alignment: .topTrailing) {
              if bench.can("like:write") {
                let liked = model.liked == true
                Action(liked ? "Unlike" : "Like", symbol: liked ? "heart.fill" : "heart") {
                  try await bench.write("models/" + id + "/like", method: liked ? "DELETE" : "PUT")
                }.labelStyle(.iconOnly).buttonStyle(.borderless)
                  .foregroundStyle(liked ? Color.critical : .ink)
                  .frame(width: 44, height: 44).background(Color.panel, in: Circle()).padding(10)
              }
            }
          VStack(alignment: .leading, spacing: 9) {
            Text(model.name).font(.title2.weight(.semibold)).tracking(-0.4)
            let count = model.printCount ?? 0
            Text("\(model.fileSummary) · \(count) \(count == 1 ? "print" : "prints")")
              .font(.subheadline).foregroundStyle(Color.muted)
            if let tags = model.tags, !tags.isEmpty {
              TagLayout {
                ForEach(tags.indices, id: \.self) { index in
                  Badge(label: tags[index], color: .muted)
                }
              }
            }
            if let notes = model.notes, !notes.isEmpty {
              Text(notes).font(.subheadline).fixedSize(horizontal: false, vertical: true)
            }
          }.padding(16)
        }.benchPanel()
        TagLayout {
          actions(model)
        }.font(.subheadline.weight(.medium)).labelStyle(CardLabel())
      }
      // Keep the actions clear of the grouped list's rounded section mask.
      .padding(.vertical, 12).listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
      Section("Details") {
        LabeledContent("Library", value: model.libraryName)
        LabeledContent("Folder", value: model.path ?? "Root").textSelection(.enabled)
        LabeledContent("Size", value: model.size)
        if bench.can("print:read") {
          NavigationLink("Print history") {
            History(modelID: model.id).pocketTitle(model.name)
          }
        }
        if let creator = model.creator {
          NavigationLink {
            Models(group: .creator(creator))
          } label: {
            LabeledContent("Creator", value: creator.name)
          }
        } else {
          LabeledContent("Creator", value: "Unassigned")
        }
        if let collections = model.collections, !collections.isEmpty {
          ForEach(collections) { item in
            NavigationLink {
              Models(group: .collection(item))
            } label: {
              LabeledContent("Collection", value: item.name)
            }
          }
        } else {
          LabeledContent("Collection", value: "None")
        }
      }
      Section("Files") {
        if !bench.api.isDemo {
          DownloadFile(path: "models/" + model.id + "/archive", name: model.name + ".zip", label: "Download ZIP")
        }
        ForEach(model.files ?? []) { file in
          let label = VStack(alignment: .leading) {
            Text(file.filename)
            Text(
              file.missing
                ? "Missing" : ByteCountFormatter.string(fromByteCount: file.size, countStyle: .file)
            ).font(.caption).foregroundStyle(.secondary)
          }
          if !file.missing && bench.can("printer:read") && bench.can("printer:send")
            && ["gcode", "bgcode", "sl1", "sl1s", "ctb", "3mf"].contains(file.suffix.lowercased())
          {
            NavigationLink {
              SendFile(file: file)
            } label: {
              label
            }
          } else {
            label
          }
          if !bench.api.isDemo && !file.missing {
            DownloadFile(path: "files/" + file.id + "/content", name: file.filename, label: "Download file")
          }
        }
      }
    }.sheet(item: $action) { operation in
      OperationSheet(operation: operation, model: actionModel, deleted: { dismiss() })
    }.navigationDestination(isPresented: $logging) {
      if let actionModel { PrintEditor(model: actionModel) }
    }.navigationDestination(isPresented: $editing) {
      if let actionModel { ModelEditor(model: actionModel) }
    }.pocketTitle("Model")
  }

  @ViewBuilder private func actions(_ model: Model) -> some View {
    if bench.can("queue:write") {
      Button {
        actionModel = model
        action = .queue
      } label: {
        Label("Add to queue", systemImage: "plus").padding(.horizontal, 12)
          .frame(minHeight: 44).foregroundStyle(.white)
          .background(Color.adaptive(0x007B94, 0x006C82), in: RoundedRectangle(cornerRadius: 10))
      }.buttonStyle(.borderless)
    }
    if bench.can("print:write") {
      Button {
        actionModel = model
        logging = true
      } label: {
        Label("Log print", systemImage: "printer").padding(.horizontal, 12)
          .frame(minHeight: 44).foregroundStyle(Color.ink).benchPanel()
      }.buttonStyle(.borderless)
    }
    if bench.can("model:write") || bench.can("model:delete") {
      Menu {
        if bench.can("model:write") {
          Button {
            actionModel = model
            editing = true
          } label: {
            Label("Edit model", systemImage: "pencil")
          }
        }
        ModelActions(
          model: model,
          action: Binding(
            get: { action },
            set: {
              actionModel = model; action = $0
            }), includeQueue: false)
      } label: {
        Label("More actions", systemImage: "ellipsis").labelStyle(.iconOnly)
          .frame(width: 44, height: 44).benchPanel()
      }.buttonStyle(.borderless)
    }
  }
}
struct ModelEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let model: Model
  @State var name: String
  @State var notes: String
  init(model: Model) {
    self.model = model
    _name = State(initialValue: model.name)
    _notes = State(initialValue: model.notes ?? "")
  }
  var body: some View {
    Form {
      Section("Name") { TextField("Name", text: $name) }
      Section("Notes") { TextField("Notes", text: $notes, axis: .vertical).lineLimit(4...12) }
      Action("Save") {
        try await bench.write(
          "models/" + model.id, ["name": name.clean, "notes": notes.nullable], method: "PATCH")
        dismiss()
      }.disabled(name.clean.isEmpty)
    }.pocketTitle("Edit model")
  }
}

private struct ModelCollections: View {
  var body: some View {
    VStack(spacing: 0) {
      HStack(spacing: 24) {
        NavigationLink {
          directory("creators", group: ModelGroup.creator).pocketTitle("Creators")
        } label: {
          Label("Creators", systemImage: "person.2")
        }
        NavigationLink {
          directory("tags", group: ModelGroup.tag).pocketTitle("Tags")
        } label: {
          Label("Tags", systemImage: "tag")
        }
      }.padding(.horizontal).frame(minHeight: 44)
      directory("collections", group: ModelGroup.collection)
    }.pocketTitle("Collections")
  }

  private func directory(_ path: String, group: @escaping (NamedItem) -> ModelGroup) -> some View {
    Feed(path: path) { (entries: [NamedItem]) in
      ForEach(entries) { entry in
        NavigationLink(entry.name) { Models(group: group(entry)) }
      }
    }
  }
}
