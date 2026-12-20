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
struct Thumbnail: View {
  @EnvironmentObject var bench: Bench
  let id: String?
  @State private var image: UIImage?
  var body: some View {
    ZStack {
      RoundedRectangle(cornerRadius: 12).fill(Color.secondary.opacity(0.09))
      if let image {
        Image(uiImage: image).resizable().scaledToFit()
      } else {
        Image(systemName: "cube").font(.largeTitle).foregroundStyle(Color.ocean)
      }
    }.aspectRatio(1.25, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 12))
      .task(id: id) {
        image = nil
        if let id, let bytes = try? await bench.api.data("files/\(id)/thumbnail"), !Task.isCancelled
        {
          image = UIImage(data: bytes)
        }
      }
  }
}
private struct CardLabel: LabelStyle {
  func makeBody(configuration: Configuration) -> some View {
    HStack(spacing: 6) {
      configuration.icon.frame(width: 14)
      configuration.title
    }
  }
}

private enum ModelGroup: Hashable {
  case creator(NamedItem)
  case collection(NamedItem)

  var title: String {
    switch self {
    case .creator(let item), .collection(let item): return item.name
    }
  }

  var query: [String: String] {
    switch self {
    case .creator(let item): return ["creatorId": item.id]
    case .collection(let item): return ["collectionId": item.id]
    }
  }
}

struct Models: View {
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
        grid.searchable(
          text: $query, placement: .navigationBarDrawer(displayMode: .always),
          prompt: "Search all models")
          .task(id: query) {
            do {
              try await Task.sleep(for: .milliseconds(300))
              term = query.clean
            } catch {}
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
              Label("Import from URL", systemImage: "plus")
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

  private var grid: some View {
    Feed(
      path: term.isEmpty ? (liked ? "me/likes" : "models") : "search",
      query: group?.query ?? (term.isEmpty ? [:] : ["q": term])
    ) { (models: [Model]) in
      LazyVGrid(
        columns: [GridItem(.adaptive(minimum: 145), spacing: 14)], alignment: .leading, spacing: 16
      ) {
        ForEach(models) { model in
          Button {
            selection = model.id
          } label: {
            VStack(alignment: .leading, spacing: 6) {
              Thumbnail(id: model.thumbnailFileId)
              HStack(spacing: 4) {
                Text(model.name).font(.subheadline.bold()).lineLimit(1)
                Spacer(minLength: 0)
              }
              VStack(alignment: .leading, spacing: 4) {
                Label(model.libraryName, systemImage: "books.vertical")
                Label(model.path ?? "Root", systemImage: "folder").truncationMode(.middle)
                Label(
                  model.creator?.name ?? (model.creatorId == nil ? "Unassigned" : "See details"),
                  systemImage: "person")
                Label(
                  model.collections == nil
                    ? "See details"
                    : model.memberships.isEmpty ? "No collection" : model.memberships,
                  systemImage: "square.stack")
                Text("\(model.size) · \(model.fileCount) \(model.fileCount == 1 ? "file":"files")")
                  .monospacedDigit()
              }.labelStyle(CardLabel()).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }.padding(9).background(
              Color(uiColor: .secondarySystemGroupedBackground),
              in: RoundedRectangle(cornerRadius: 16))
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
      }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
    }.id(term + "|" + String(liked))
  }
}

private struct TagLayout: Layout {
  private let spacing: CGFloat = 6

  func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
    let frames = frames(for: subviews, width: proposal.width ?? .infinity)
    return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
  }

  func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
    for (view, frame) in zip(subviews, frames(for: subviews, width: bounds.width)) {
      view.place(
        at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
        anchor: .topLeading, proposal: ProposedViewSize(frame.size))
    }
  }

  private func frames(for subviews: Subviews, width: CGFloat) -> [CGRect] {
    var x: CGFloat = 0
    var y: CGFloat = 0
    var rowHeight: CGFloat = 0
    return subviews.map { view in
      let size = view.sizeThatFits(ProposedViewSize(width: width.isFinite ? width : nil, height: nil))
      if x > 0 && x + size.width > width {
        x = 0
        y += rowHeight + spacing
        rowHeight = 0
      }
      let frame = CGRect(origin: CGPoint(x: x, y: y), size: size)
      x += size.width + spacing
      rowHeight = max(rowHeight, size.height)
      return frame
    }
  }
}

struct ModelScreen: View {
  @Environment(\.dismiss) private var dismiss
  @State private var action: ModelOperation?
  @EnvironmentObject var bench: Bench
  let id: String
  @State private var actionModel: Model?
  var body: some View {
    Detail(path: "models/" + id) { (model: Model) in
      Section {
        Thumbnail(id: model.thumbnailFileId)
        Text(model.name).font(.title2.bold())
        Text(
          "\(model.fileCount) \(model.fileCount==1 ? "file":"files") · \(model.printCount ?? 0) prints"
        ).foregroundStyle(
          .secondary)
        if let tags = model.tags, !tags.isEmpty {
          TagLayout {
            ForEach(tags.indices, id: \.self) { index in
              Text(tags[index]).font(.caption.bold()).foregroundStyle(Color.bench)
                .padding(.horizontal, 9).padding(.vertical, 4)
                .background(Color.bench.opacity(0.12), in: Capsule())
                .fixedSize(horizontal: false, vertical: true)
            }
          }
        }
        if let notes = model.notes, !notes.isEmpty { Text(notes) }
      }
      Section {
        if bench.can("like:write") {
          Action(model.liked == true ? "Unlike" : "Like") {
            try await bench.write(
              "models/" + id + "/like", method: model.liked == true ? "DELETE" : "PUT")
          }
        }
        ModelActions(
          model: model,
          action: Binding(
            get: { action },
            set: {
              actionModel = model
              action = $0
            }))
        if bench.can("print:write") { NavigationLink("Log print") { PrintEditor(model: model) } }
        if bench.can("model:write") { NavigationLink("Edit model") { ModelEditor(model: model) } }
      }
      Section("Details") {
        LabeledContent("Library", value: model.libraryName)
        LabeledContent("Folder", value: model.path ?? "Root").textSelection(.enabled)
        LabeledContent("Size", value: model.size)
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
        }
      }
    }.sheet(item: $action) { operation in
      OperationSheet(operation: operation, model: actionModel, deleted: { dismiss() })
    }.pocketTitle("Model")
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
    Feed(path: "collections") { (collections: [NamedItem]) in
      ForEach(collections) { collection in
        NavigationLink(collection.name) {
          Models(group: .collection(collection))
        }
      }
    }.pocketTitle("Collections")
  }
}
