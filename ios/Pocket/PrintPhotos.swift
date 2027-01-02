import PhotosUI
import SwiftUI

struct PrintPhoto: Decodable, Identifiable, Equatable {
  let id: String
  let caption: String?
}

/// The print whose photos a screen is showing or adding to.
struct PrintPhotoTarget: Hashable {
  let id, name: String
  init(_ run: Run) {
    id = run.id
    name = run.model.name
  }
}

/// One copy of each print's photos, so history, print details and the photo screens agree.
/// Uploads live here too. They carry on when the screen that started them closes.
@MainActor final class PrintPhotoStore: ObservableObject {
  struct Upload: Identifiable {
    /// Also the idempotency key, so trying again cannot add the photo twice.
    let id = UUID()
    let item: PhotosPickerItem
    var jpeg: Data?
    var preview: UIImage?
    var failure: String?
  }

  @Published private(set) var photos: [String: [PrintPhoto]] = [:]
  @Published private(set) var uploads: [String: [Upload]] = [:]
  @Published private(set) var failures: [String: String] = [:]
  /// Nil until a server answers. Earlier servers can add photos but not remove them.
  @Published private(set) var removable: Bool?
  /// Changes when someone asks for fresh photos.
  @Published private(set) var refreshes = 0
  private let api: API
  private let thumbnails = NSCache<NSString, UIImage>()
  /// Counts local changes, so a list requested before one cannot undo it.
  private var changes: [String: Int] = [:]

  init(_ api: API) {
    self.api = api
    thumbnails.countLimit = 200
  }

  private func path(_ run: String) -> String { "prints/" + run + "/photos" }

  func refresh() { refreshes += 1 }

  func load(_ run: String) async {
    let change = changes[run, default: 0]
    do {
      let list: [PrintPhoto] = try await api.every(path(run))
      guard !Task.isCancelled, changes[run, default: 0] == change else { return }
      if photos[run] != list { photos[run] = list }
      if failures[run] != nil { failures[run] = nil }
    } catch { if !Task.isCancelled { failures[run] = error.localizedDescription } }
  }

  func image(_ photo: String, of run: String, thumbnail: Bool) async throws -> UIImage {
    if thumbnail, let image = thumbnails.object(forKey: photo as NSString) { return image }
    let data = try await api.data(
      path(run) + "/" + photo, query: thumbnail ? ["variant": "thumb"] : [:])
    guard let image = await Self.scaled(data, to: thumbnail ? 480 : 3072) else {
      throw Failure("Couldn’t read this photo.")
    }
    if thumbnail { thumbnails.setObject(image, forKey: photo as NSString) }
    return image
  }

  func add(_ items: [PhotosPickerItem], to run: String) {
    let added = items.map { Upload(item: $0) }
    uploads[run, default: []] += added
    Task { for upload in added { await send(upload.id, to: run) } }
  }

  func retry(_ upload: UUID, to run: String) { Task { await send(upload, to: run) } }

  func discard(_ upload: UUID, from run: String) { uploads[run]?.removeAll { $0.id == upload } }

  private func update(_ upload: UUID, of run: String, _ change: (inout Upload) -> Void) {
    guard let index = uploads[run]?.firstIndex(where: { $0.id == upload }) else { return }
    change(&uploads[run]![index])
  }

  private func send(_ id: UUID, to run: String) async {
    guard let upload = uploads[run]?.first(where: { $0.id == id }) else { return }
    update(id, of: run) { $0.failure = nil }
    do {
      let jpeg: Data
      if let ready = upload.jpeg {
        jpeg = ready
      } else {
        jpeg = try await Self.jpeg(upload.item)
        let preview = await Self.scaled(jpeg, to: 480)
        update(id, of: run) {
          $0.jpeg = jpeg
          $0.preview = preview
        }
      }
      struct Receipt: Decodable { let id: String }
      let receipt: Receipt = try api.decode(
        try await api.data(path(run), method: "POST", photo: (jpeg, id)))
      changes[run, default: 0] += 1
      if let preview = uploads[run]?.first(where: { $0.id == id })?.preview {
        thumbnails.setObject(preview, forKey: receipt.id as NSString)
      }
      discard(id, from: run)
      if photos[run] == nil {
        await load(run)
      } else if photos[run]?.contains(where: { $0.id == receipt.id }) == false {
        photos[run]?.insert(PrintPhoto(id: receipt.id, caption: nil), at: 0)
      }
    } catch { update(id, of: run) { $0.failure = error.localizedDescription } }
  }

  func remove(_ photo: String, from run: String) async throws {
    _ = try await api.data(path(run) + "/" + photo, method: "DELETE")
    changes[run, default: 0] += 1
    photos[run]?.removeAll { $0.id == photo }
  }

  /// Ask once. A failed check leaves the answer unknown, so the next visit asks again.
  func checkRemoval(of photo: String, from run: String) async {
    guard removable == nil else { return }
    removable = try? await api.allows("DELETE", path(run) + "/" + photo)
  }

  private nonisolated static func jpeg(_ item: PhotosPickerItem) async throws -> Data {
    guard let bytes = try await item.loadTransferable(type: Data.self),
      let data = await scaled(bytes, to: 3072)?.jpegData(compressionQuality: 0.9)
    else { throw Failure("Choose a readable image.") }
    return data
  }

  /// Decodes away from the main actor and applies the camera orientation.
  private nonisolated static func scaled(_ data: Data, to size: Int) async -> UIImage? {
    guard let source = CGImageSourceCreateWithData(data as CFData, nil),
      let image = CGImageSourceCreateThumbnailAtIndex(
        source, 0,
        [
          kCGImageSourceCreateThumbnailFromImageAlways: true,
          kCGImageSourceCreateThumbnailWithTransform: true,
          kCGImageSourceThumbnailMaxPixelSize: size,
        ] as CFDictionary)
    else { return nil }
    return UIImage(cgImage: image)
  }
}

// MARK: - Adding

private struct PrintPhotoPicker: ViewModifier {
  @EnvironmentObject private var bench: Bench
  @Binding var target: PrintPhotoTarget?
  @State private var selection: [PhotosPickerItem] = []
  /// The picker closes before it reports a selection.
  @State private var destination: PrintPhotoTarget?

  func body(content: Content) -> some View {
    content
      .photosPicker(
        isPresented: Binding(get: { target != nil }, set: { if !$0 { target = nil } }),
        selection: $selection, maxSelectionCount: 10, matching: .images
      )
      .onChange(of: target) { if let target { destination = target } }
      .onChange(of: selection) {
        guard !selection.isEmpty, let destination else { return }
        bench.printPhotos.add(selection, to: destination.id)
        selection = []
      }
  }
}

extension View {
  /// Opens the system photo picker for a print and adds what it returns.
  func addsPrintPhotos(to target: Binding<PrintPhotoTarget?>) -> some View {
    modifier(PrintPhotoPicker(target: target))
  }

  func showsPrintPhotos(_ target: Binding<PrintPhotoTarget?>) -> some View {
    navigationDestination(item: target) { PrintPhotos(run: $0) }
  }
}

// MARK: - Tiles

/// A square, cropped photo like those in the system photo grid.
private struct PrintPhotoThumbnail: View {
  @EnvironmentObject private var bench: Bench
  let run: String
  let photo: PrintPhoto
  @State private var image: UIImage?
  @State private var failed = false

  var body: some View {
    Color.inset.aspectRatio(1, contentMode: .fit)
      .overlay {
        if let image {
          Image(uiImage: image).resizable().scaledToFill()
        } else if failed {
          Image(systemName: "photo").foregroundStyle(Color.muted)
        }
      }
      .clipped().contentShape(Rectangle())
      .task(id: photo.id) {
        do {
          image = try await bench.printPhotos.image(photo.id, of: run, thumbnail: true)
        } catch { if !Task.isCancelled { failed = true } }
      }
  }
}

private struct PrintPhotoUpload: View {
  @EnvironmentObject private var bench: Bench
  let run: String
  let upload: PrintPhotoStore.Upload

  private var tile: some View {
    Color.inset.aspectRatio(1, contentMode: .fit)
      .overlay {
        if let preview = upload.preview {
          Image(uiImage: preview).resizable().scaledToFill().opacity(0.5)
        }
      }
      .clipped().contentShape(Rectangle())
  }

  var body: some View {
    if let failure = upload.failure {
      Menu {
        Section(failure) {
          Button {
            bench.printPhotos.retry(upload.id, to: run)
          } label: {
            Label("Try again", systemImage: "arrow.clockwise")
          }
          Button(role: .destructive) {
            bench.printPhotos.discard(upload.id, from: run)
          } label: {
            Label("Discard", systemImage: "trash")
          }.tint(.red)
        }
      } label: {
        tile.overlay {
          Image(systemName: "exclamationmark.circle.fill").font(.title3)
            .symbolRenderingMode(.palette).foregroundStyle(.white, Color.critical)
        }
      }.accessibilityLabel("Photo not added. \(failure)")
    } else {
      tile.overlay { ProgressView() }
        .accessibilityElement(children: .ignore).accessibilityLabel("Adding photo")
    }
  }
}

/// A print's newest photos with a tile for adding more.
struct PrintPhotoStrip: View {
  @EnvironmentObject private var bench: Bench
  @ObservedObject var store: PrintPhotoStore
  let run: PrintPhotoTarget
  /// Print details explain a failure. A history card leaves the strip out instead.
  var detailed = false
  @Binding var viewing: PrintPhotoTarget?
  @Binding var adding: PrintPhotoTarget?
  @ScaledMetric private var scaled: CGFloat = 56
  private let limit = 3

  private struct Trigger: Equatable { let revision, refreshes: Int }
  private var side: CGFloat { min(scaled, 72) }
  private var photos: [PrintPhoto]? { store.photos[run.id] }
  private var uploads: [PrintPhotoStore.Upload] { store.uploads[run.id] ?? [] }
  private var canAdd: Bool { bench.can("print:write") }

  var body: some View {
    Group {
      if photos == nil, uploads.isEmpty, let failure = store.failures[run.id] {
        if detailed {
          VStack(alignment: .leading, spacing: 8) {
            Text(failure).foregroundStyle(.secondary)
            Button("Retry") { store.refresh() }.buttonStyle(.borderless)
          }
        } else {
          Color.clear.frame(height: 0)
        }
      } else if canAdd || photos?.isEmpty == false || !uploads.isEmpty {
        tiles.padding(.top, detailed ? 0 : 10)
      } else if detailed {
        Text(photos == nil ? "Loading photos…" : "No photos yet").foregroundStyle(.secondary)
      } else {
        Color.clear.frame(height: 0)
      }
    }.task(id: Trigger(revision: bench.revision, refreshes: store.refreshes)) {
      await store.load(run.id)
    }
  }

  private var tiles: some View {
    HStack(spacing: 8) {
      ForEach(uploads.prefix(limit)) { upload in
        framed(PrintPhotoUpload(run: run.id, upload: upload))
      }
      let all = photos ?? []
      let shown = all.prefix(max(0, limit - uploads.count))
      let hidden = all.count - shown.count + max(0, uploads.count - limit)
      ForEach(Array(shown.enumerated()), id: \.element.id) { index, photo in
        Button {
          viewing = run
        } label: {
          framed(
            PrintPhotoThumbnail(run: run.id, photo: photo).overlay {
              if hidden > 0, index == shown.count - 1 {
                Color.black.opacity(0.5)
                Text("+\(hidden)").font(.subheadline.weight(.semibold)).foregroundStyle(.white)
              }
            })
        }.buttonStyle(.borderless)
          .accessibilityLabel("Photo \(index + 1) of \(all.count), \(run.name)")
          .accessibilityHint("Shows every photo of this print")
      }
      if canAdd {
        Button {
          adding = run
        } label: {
          Image(systemName: "plus").font(.body.weight(.medium)).foregroundStyle(Color.bench)
            .frame(width: side, height: side)
            .background(Color.highlight, in: RoundedRectangle(cornerRadius: 8))
        }.buttonStyle(.borderless).disabled(photos == nil)
          .accessibilityLabel("Add photos to \(run.name)")
      }
    }.frame(maxWidth: .infinity, alignment: .leading)
  }

  private func framed(_ tile: some View) -> some View {
    tile.frame(width: side, height: side).clipShape(RoundedRectangle(cornerRadius: 8))
  }
}

// MARK: - Screens

private struct PrintPhotos: View {
  @EnvironmentObject private var bench: Bench
  let run: PrintPhotoTarget

  var body: some View { PrintPhotoGrid(store: bench.printPhotos, run: run) }
}

private struct PrintPhotoGrid: View {
  @EnvironmentObject private var bench: Bench
  @ObservedObject var store: PrintPhotoStore
  let run: PrintPhotoTarget
  @State private var adding: PrintPhotoTarget?
  @State private var removing: Removal?
  @State private var selected: String?
  private var canEdit: Bool { bench.can("print:write") }

  var body: some View {
    let photos = store.photos[run.id]
    let uploads = store.uploads[run.id] ?? []
    ScrollView {
      LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), spacing: 2)], spacing: 2) {
        ForEach(uploads) { PrintPhotoUpload(run: run.id, upload: $0) }
        ForEach(Array((photos ?? []).enumerated()), id: \.element.id) { index, photo in
          Button {
            selected = photo.id
          } label: {
            PrintPhotoThumbnail(run: run.id, photo: photo)
          }.buttonStyle(.plain)
            .accessibilityLabel(photo.caption ?? "Photo \(index + 1) of \(photos?.count ?? 0)")
            .accessibilityIdentifier("print-photo")
            .modifier(
              PrintPhotoMenu(editable: canEdit, removable: store.removable) {
                removing = .photo(photo.id, run: run.id)
              })
        }
      }
    }
    .overlay {
      if uploads.isEmpty {
        if let photos {
          if photos.isEmpty { empty }
        } else if let failure = store.failures[run.id] {
          ContentUnavailableView {
            Label("Couldn’t load photos", systemImage: "photo.on.rectangle")
          } description: {
            Text(failure)
          } actions: {
            Button("Retry") { Task { await store.load(run.id) } }
          }
        } else {
          ProgressView()
        }
      }
    }
    .refreshable { await store.load(run.id) }
    .pocketTitle("Print photos")
    .toolbar {
      if canEdit {
        Button {
          adding = run
        } label: {
          Label("Add photos", systemImage: "plus")
        }.disabled(photos == nil)
      }
    }
    .addsPrintPhotos(to: $adding)
    .confirmRemoval($removing)
    .navigationDestination(item: $selected) { photo in
      PrintPhotoViewer(store: store, run: run, current: photo)
    }
    .task { await store.load(run.id) }
    .task(id: photos?.first?.id) {
      if canEdit, let photo = photos?.first { await store.checkRemoval(of: photo.id, from: run.id) }
    }
  }

  private var empty: some View {
    ContentUnavailableView {
      Label("No photos yet", systemImage: "photo.on.rectangle")
    } description: {
      Text(canEdit ? "Add photos of \(run.name)." : "Photos of \(run.name) will appear here.")
    }
  }
}

private struct PrintPhotoMenu: ViewModifier {
  let editable: Bool
  let removable: Bool?
  let remove: () -> Void

  func body(content: Content) -> some View {
    if editable {
      // A menu that starts empty never opens, even once it has an item. Keep the item in place
      // while the server is asked.
      content.contextMenu {
        Button(role: .destructive, action: remove) {
          Label("Remove photo", systemImage: "trash")
          if removable == false { Text("This PrintBench server can’t remove photos yet") }
        }.tint(removable == true ? .red : nil).disabled(removable != true)
      }
    } else {
      content
    }
  }
}

private struct PrintPhotoViewer: View {
  @EnvironmentObject private var bench: Bench
  @Environment(\.dismiss) private var dismiss
  @ObservedObject var store: PrintPhotoStore
  let run: PrintPhotoTarget
  @State var current: String
  @State private var removing: Removal?
  private var photos: [PrintPhoto] { store.photos[run.id] ?? [] }

  var body: some View {
    let index = photos.firstIndex { $0.id == current } ?? 0
    TabView(selection: $current) {
      ForEach(photos) { photo in
        PrintPhotoPage(run: run.id, photo: photo).tag(photo.id)
      }
    }
    .tabViewStyle(.page(indexDisplayMode: .never))
    .pocketTitle("\(index + 1) of \(photos.count)")
    .toolbar {
      if bench.can("print:write"), store.removable == true {
        Button(role: .destructive) {
          removing = .photo(current, run: run.id)
        } label: {
          Label("Remove photo", systemImage: "trash")
        }
      }
    }
    .confirmRemoval($removing)
    .onChange(of: photos) { old, new in
      guard !new.contains(where: { $0.id == current }) else { return }
      // Stay where the removed photo was, like the system viewer.
      let index = old.firstIndex { $0.id == current } ?? 0
      if new.isEmpty { dismiss() } else { current = new[min(index, new.count - 1)].id }
    }
  }
}

private struct PrintPhotoPage: View {
  @EnvironmentObject private var bench: Bench
  let run: String
  let photo: PrintPhoto
  @State private var image: UIImage?
  @State private var failure: String?
  @State private var attempt = 0

  var body: some View {
    VStack(spacing: 0) {
      if let image {
        ZoomableImage(image: image, label: photo.caption ?? "Print photo")
        if let caption = photo.caption, !caption.isEmpty {
          Text(caption).font(.footnote).foregroundStyle(Color.muted).padding()
        }
      } else if let failure {
        ContentUnavailableView {
          Label("Couldn’t load photo", systemImage: "photo")
        } description: {
          Text(failure)
        } actions: {
          Button("Retry") { attempt += 1 }
        }
      } else {
        ProgressView()
      }
    }.frame(maxWidth: .infinity, maxHeight: .infinity)
      .task(id: attempt) {
        failure = nil
        do {
          image = try await bench.printPhotos.image(photo.id, of: run, thumbnail: false)
        } catch { if !Task.isCancelled { failure = error.localizedDescription } }
      }
      // Full photos are large. Keep only the pages near the one on screen.
      .onDisappear { image = nil }
  }
}

/// Pinch and double-tap zoom from UIKit, which also hands paging back at the edges.
private struct ZoomableImage: UIViewRepresentable {
  let image: UIImage
  let label: String

  func makeUIView(context: Context) -> ZoomView { ZoomView() }
  func updateUIView(_ view: ZoomView, context: Context) {
    view.photo.image = image
    view.photo.accessibilityLabel = label
  }

  final class ZoomView: UIScrollView, UIScrollViewDelegate {
    let photo = UIImageView()
    private var fitted = CGSize.zero

    init() {
      super.init(frame: .zero)
      delegate = self
      maximumZoomScale = 5
      showsHorizontalScrollIndicator = false
      showsVerticalScrollIndicator = false
      contentInsetAdjustmentBehavior = .never
      photo.contentMode = .scaleAspectFit
      photo.isAccessibilityElement = true
      photo.accessibilityTraits = .image
      addSubview(photo)
      let tap = UITapGestureRecognizer(target: self, action: #selector(toggle))
      tap.numberOfTapsRequired = 2
      addGestureRecognizer(tap)
    }
    required init?(coder: NSCoder) { nil }

    override func layoutSubviews() {
      super.layoutSubviews()
      guard fitted != bounds.size else { return }
      fitted = bounds.size
      zoomScale = 1
      photo.frame = CGRect(origin: .zero, size: fitted)
      contentSize = fitted
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { photo }

    @objc private func toggle(_ tap: UITapGestureRecognizer) {
      guard zoomScale == 1 else { return setZoomScale(1, animated: true) }
      let point = tap.location(in: photo)
      let size = CGSize(width: bounds.width / 2.5, height: bounds.height / 2.5)
      zoom(
        to: CGRect(
          x: point.x - size.width / 2, y: point.y - size.height / 2, width: size.width,
          height: size.height), animated: true)
    }
  }
}
