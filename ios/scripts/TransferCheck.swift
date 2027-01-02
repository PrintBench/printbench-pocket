import Foundation

// Stand in for the on-device cache in this host-side networking check.
struct DeviceData {
  static func reset() {}
  func capture(_ path: String, bytes: Data) {}
}

@main struct TransferCheck {
  static func main() async throws {
    let api = API(try Credentials(address: CommandLine.arguments[1], token: "sample"))
    let source = URL(fileURLWithPath: CommandLine.arguments[2])
    let id = try await api.upload(source, library: "library") { _ in }
    precondition(id == "ticket")
    let file = try await api.download("models/m/archive", name: "example.zip")
    defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
    let data = try Data(contentsOf: file)
    precondition(data == Data("download".utf8))
    do {
      _ = try await api.download("files/f/content", name: "example.stl")
      fatalError("Unexpected redirect accepted")
    } catch let error as Failure {
      precondition(error.message == "Unsafe transfer address.")
    }
    let old = try await api.allows("DELETE", "old")
    let new = try await api.allows("DELETE", "new")
    precondition(!old && new, "Only a server that lists DELETE supports removal")
    print("Swift API upload, download and redirect checks passed")
  }
}
