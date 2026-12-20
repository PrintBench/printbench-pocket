import SwiftUI

struct RequestItem: Decodable, Identifiable {
  let id, title, priority, status: String
  let notes, material, requestedBy, dueAt: String?
  let quantity: Int
  let model: ModelLink?
}
struct ModelLink: Decodable { let publicId, name: String }

struct QueueScreen: View {
  @EnvironmentObject var bench: Bench
  @State private var closed = false
  @State private var pending: Removal?
  var body: some View {
    VStack(spacing: 0) {
      Picker("Queue status", selection: $closed) {
        Text("Open").tag(false)
        Text("Closed").tag(true)
      }.pickerStyle(.segmented).padding(.horizontal).padding(.vertical, 8)
      Feed(path: "queue", query: ["status": closed ? "done,cancelled" : "requested,printing"]) {
        (items: [RequestItem]) in
        ForEach(items) { item in
          NavigationLink {
            RequestEditor(item: item)
          } label: {
            VStack(alignment: .leading, spacing: 8) {
              Text(item.title).font(.headline)
              HStack {
                Badge(text: item.status, color: item.status == "done" ? .green : .bench)
                if item.priority != "normal" {
                  Badge(text: item.priority, color: item.priority == "high" ? .orange : .secondary)
                }
                Spacer()
                Text("×\(item.quantity)").monospacedDigit()
              }
              if let material = item.material {
                Text(material).font(.caption).foregroundStyle(.secondary)
              }
            }.padding(.vertical, 5)
          }.swipeToDelete(.request(item), pending: $pending, permitted: bench.can("queue:write"))
        }
      }.id(closed)
    }
      .confirmRemoval($pending)
      .toolbar {
        if bench.can("queue:write") {
          NavigationLink {
            RequestEditor()
          } label: {
            Label("New request", systemImage: "plus")
          }
        }
      }
  }
}
struct RequestEditor: View {
  @EnvironmentObject var bench: Bench
  @Environment(\.dismiss) var dismiss
  let item: RequestItem?
  @State private var selectedModel: ModelLink?
  @State private var choosingModel = false
  @State private var pending: Removal?
  @State var title: String
  @State var priority: String
  @State var status: String
  @State var material: String
  @State var notes: String
  @State var person: String
  @State var quantity: Int
  init(item: RequestItem? = nil, model: Model? = nil) {
    self.item = item
    _selectedModel = State(initialValue: model.map { ModelLink(publicId: $0.id, name: $0.name) })
    _title = State(initialValue: item?.title ?? model?.name ?? "")
    _priority = State(initialValue: item?.priority ?? "normal")
    _status = State(initialValue: item?.status ?? "requested")
    _quantity = State(initialValue: item?.quantity ?? 1)
    _material = State(initialValue: item?.material ?? "")
    _notes = State(initialValue: item?.notes ?? "")
    _person = State(initialValue: item?.requestedBy ?? "")
  }
  var body: some View {
    Form {
      if let link = item?.model, bench.can("model:read") {
        NavigationLink(link.name) { ModelScreen(id: link.publicId) }
      }
      if item == nil && bench.can("queue:write") && bench.can("model:read") {
        Section("Model") {
          Button {
            choosingModel = true
          } label: {
            LabeledContent("Choose model", value: selectedModel?.name ?? "Optional")
          }.accessibilityIdentifier("queue-choose-model")
          if selectedModel != nil {
            Button("Remove model link") { selectedModel = nil }
          }
        }
      }
      Group {
        Section("Request") {
          TextField("Title", text: $title)
          TextField("Requested by", text: $person)
          Stepper("Quantity · \(quantity)", value: $quantity, in: 1...999)
          Picker("Priority", selection: $priority) {
            ForEach(["low", "normal", "high"], id: \.self) { Text($0.capitalized) }
          }
          TextField("Material", text: $material)
          TextField("Notes", text: $notes, axis: .vertical)
          if let due = item?.dueAt { LabeledContent("Due", value: String(due.prefix(10))) }
        }
        if let item {
          Section {
            Picker("Status", selection: $status) {
              ForEach(["requested", "printing", "done", "cancelled"], id: \.self) {
                Text($0.capitalized)
              }
            }
          } footer: {
            if item.model != nil && status == "done" && item.status != status {
              Text("Saving will also log a print for this model.")
            }
          }
        }
      }.disabled(!bench.can("queue:write"))
      if let item, ["requested", "printing"].contains(item.status) {
        TrackButton(target: .init(source: .queue, id: item.id, name: item.title))
      }
      if bench.can("queue:write") {
        Action(item == nil ? "Add to queue" : "Save request") {
          var body: [String: Any] = [
            "title": title.clean, "quantity": quantity, "priority": priority,
            "material": material.nullable, "notes": notes.nullable, "requestedBy": person.nullable,
          ]
          if let item {
            if item.status != status { body["status"] = status }
            try await bench.write("queue/" + item.id, body, method: "PATCH")
          } else {
            body["modelPublicId"] = selectedModel?.publicId
            try await bench.write("queue", body)
          }
          dismiss()
        }.disabled(title.clean.isEmpty)
        if let item {
          Section {
            Button("Delete request", role: .destructive) { pending = .request(item) }
          }
        }
      }
    }.sheet(isPresented: $choosingModel) {
      QueueModelPicker { model in
        if title.clean.isEmpty || title == selectedModel?.name { title = model.name }
        selectedModel = ModelLink(publicId: model.id, name: model.name)
      }
    }.confirmRemoval($pending) { dismiss() }.pocketTitle(
      item == nil ? "New request" : "Request"
    )
  }
}


private struct QueueModelPicker: View {
  @Environment(\.dismiss) private var dismiss
  @State private var query = ""
  @State private var term = ""
  let select: (Model) -> Void

  var body: some View {
    NavigationStack {
      VStack(spacing: 0) {
        TextField("Search models", text: $query)
          .textFieldStyle(.roundedBorder)
          .padding(.horizontal)
          .padding(.vertical, 8)
        Feed(path: term.isEmpty ? "models" : "search", query: term.isEmpty ? [:] : ["q": term]) {
          (models: [Model]) in
          ForEach(models) { model in
            Button {
              select(model)
              dismiss()
            } label: {
              VStack(alignment: .leading) {
                Text(model.name)
                Text(model.libraryName).font(.caption).foregroundStyle(.secondary)
              }
            }.accessibilityIdentifier("queue-model-result-" + model.id)
          }
        }.id(term)
      }.pocketTitle("Choose model")
        .task(id: query) {
          do {
            try await Task.sleep(for: .milliseconds(300))
            term = query.clean
          } catch {}
        }
        .toolbar {
          ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        }
    }
  }
}
