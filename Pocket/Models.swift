import SwiftUI

struct Model: Decodable, Identifiable {
  var id: String { publicId }
  let publicId, name, libraryName: String
  let thumbnailFileId: String?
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
struct Models: View {
  @State private var query = ""
  @State private var term = ""
  @State private var liked = false
  var body: some View {
    Feed(
      path: term.isEmpty ? (liked ? "me/likes" : "models") : "search",
      query: term.isEmpty ? [:] : ["q": term]
    ) { (models: [Model]) in
      LazyVGrid(
        columns: [GridItem(.adaptive(minimum: 145), spacing: 14)], alignment: .leading, spacing: 16
      ) {
        ForEach(models) { model in
          NavigationLink {
            ModelScreen(id: model.id)
          } label: {
            VStack(alignment: .leading, spacing: 6) {
              Thumbnail(id: model.thumbnailFileId)
              Text(model.name).font(.subheadline.bold()).lineLimit(1)
              Text(
                "\(model.libraryName) · \(model.fileCount) \(model.fileCount == 1 ? "file" : "files")"
              ).font(.caption)
                .foregroundStyle(.secondary).lineLimit(1)
            }.padding(9).background(
              Color(uiColor: .secondarySystemGroupedBackground),
              in: RoundedRectangle(cornerRadius: 16))
          }.buttonStyle(.plain)
        }
      }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
    }.id(term + "|" + String(liked)).searchable(text: $query, prompt: "Search all models")
      .task(id: query) {
        do {
          try await Task.sleep(for: .milliseconds(300))
          term = query.clean
        } catch {}
      }
      .toolbar {
        Button {
          liked.toggle()
        } label: {
          Image(systemName: liked ? "heart.fill" : "heart")
        }.disabled(!query.isEmpty).accessibilityLabel(liked ? "Show all" : "Show liked")
      }
  }
}

struct ModelScreen: View {
  @EnvironmentObject var bench: Bench
  let id: String
  var body: some View {
    Detail(path: "models/" + id) { (model: Model) in
      Section {
        Thumbnail(id: model.thumbnailFileId)
        Text(model.name).font(.title2.bold())
        Text("\(model.libraryName) · \(model.printCount ?? 0) prints").foregroundStyle(.secondary)
        if let tags = model.tags, !tags.isEmpty {
          Text(tags.joined(separator: "  ·  ")).foregroundStyle(Color.bench)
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
        if bench.can("queue:write") {
          NavigationLink("Add to queue") { RequestEditor(model: model) }
        }
        if bench.can("print:write") { NavigationLink("Log print") { PrintEditor(model: model) } }
        if bench.can("model:write") { NavigationLink("Edit model") { ModelEditor(model: model) } }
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
    }.navigationTitle("Model").navigationBarTitleDisplayMode(.inline)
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
    }.navigationTitle("Edit model")
  }
}
