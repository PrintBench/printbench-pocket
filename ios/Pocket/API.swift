import Foundation
import Security

struct Failure: LocalizedError {
  let message: String
  /// The HTTP status, when the server answered with one.
  let status: Int?
  init(_ message: String, status: Int? = nil) {
    self.message = message
    self.status = status
  }
  var errorDescription: String? { message }
}

struct Credentials: Codable {
  let server: URL
  let token: String

  static func endpoint(_ address: String) throws -> URL {
    guard
      let parts = URLComponents(string: address.trimmingCharacters(in: .whitespacesAndNewlines)),
      let host = parts.host, !host.isEmpty, parts.user == nil, parts.password == nil,
      parts.query == nil, parts.fragment == nil,
      let url = parts.url
    else { throw Failure("Enter the server address, including https://.") }
    guard
      parts.scheme?.lowercased() == "https"
        || (parts.scheme == "http" && ["localhost", "127.0.0.1", "[::1]"].contains(host))
    else { throw Failure("Use HTTPS to protect your API token.") }
    return url.path.hasSuffix("/api/v1") ? url : url.appending(path: "api/v1")
  }

  init(address: String, token: String) throws {
    server = try Self.endpoint(address)
    self.token = token.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !self.token.isEmpty else { throw Failure("Enter a personal API token.") }
  }

  private static let query: [String: Any] = [
    kSecClass as String: kSecClassGenericPassword,
    kSecAttrService as String: "com.owlmedia.printbench", kSecAttrAccount as String: "connection",
  ]
  static func load() -> Credentials? {
    var item: CFTypeRef?
    var q = query
    q[kSecReturnData as String] = true
    guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let data = item as? Data
    else { return nil }
    return try? JSONDecoder().decode(Self.self, from: data)
  }
  func save() throws {
    let fields: [String: Any] = [
      kSecValueData as String: try JSONEncoder().encode(self),
      kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
    ]
    var status = SecItemUpdate(Self.query as CFDictionary, fields as CFDictionary)
    if status == errSecItemNotFound {
      status = SecItemAdd(Self.query.merging(fields) { _, b in b } as CFDictionary, nil)
    }
    guard status == errSecSuccess else {
      throw Failure("Couldn’t save this connection in Keychain.")
    }
  }
  static func clear() throws {
    DeviceData.reset()
    let status = SecItemDelete(query as CFDictionary)
    guard status == errSecSuccess || status == errSecItemNotFound else {
      throw Failure("Couldn’t remove the saved connection.")
    }
  }
}

struct Account: Decodable {
  struct User: Decodable { let name: String }
  struct Token: Decodable { let scopes: [String] }
  let user: User
  let token: Token
}

private final class NoRedirect: NSObject, URLSessionTaskDelegate {
  func urlSession(
    _ session: URLSession, task: URLSessionTask,
    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
    completionHandler: @escaping (URLRequest?) -> Void
  ) { completionHandler(nil) }
}

struct API {
  let device = DeviceData()
  let credentials: Credentials
  #if DEBUG
    let workshop: DemoWorkshop?
    init(demo: DemoWorkshop) {
      credentials = try! Credentials(address: "https://workshop.invalid", token: "offline")
      workshop = demo
    }
    var isDemo: Bool { workshop != nil }
  #else
    var isDemo: Bool { false }
  #endif
  private let session = URLSession(
    configuration: { let config = URLSessionConfiguration.ephemeral; config.httpShouldSetCookies = false; return config }(), delegate: NoRedirect(), delegateQueue: nil)
  init(_ credentials: Credentials) {
    self.credentials = credentials
    #if DEBUG
      workshop = nil
    #endif
  }
  func data(
    _ path: String, query: [String: String] = [:], method: String = "GET",
    body: [String: Any]? = nil, photo: (jpeg: Data, key: UUID)? = nil
  ) async throws -> Data {
    #if DEBUG
      if let workshop {
        try await Task.sleep(for: .milliseconds(110))
        return try await workshop.respond(
          path, query: query, method: method, body: body ?? [:], photo: photo?.jpeg)
      }
    #endif
    var url = credentials.server.appending(path: path)
    if !query.isEmpty {
      url.append(queryItems: query.map { URLQueryItem(name: $0.key, value: $0.value) })
    }
    var request = URLRequest(url: url, timeoutInterval: path.hasSuffix("/jobs") ? 300 : 30)
    request.httpMethod = method
    request.setValue("Bearer " + credentials.token, forHTTPHeaderField: "Authorization")
    if let photo {
      request.httpBody = photo.jpeg
      request.setValue("image/jpeg", forHTTPHeaderField: "Content-Type")
      request.setValue(photo.key.uuidString, forHTTPHeaderField: "Idempotency-Key")
    } else if let body {
      request.httpBody = try JSONSerialization.data(withJSONObject: body)
      request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    }
    if method == "POST"
      && (["queue", "prints", "imports", "uploads", "maintenance/records"].contains(path) || path.hasSuffix("/move")
        || path.hasSuffix("/jobs"))
    {
      request.setValue(UUID().uuidString, forHTTPHeaderField: "Idempotency-Key")
    }
    let (data, response) = try await session.data(for: request)
    guard let http = response as? HTTPURLResponse else {
      throw Failure("No response from PrintBench.")
    }
    guard (200..<300).contains(http.statusCode) else {
      struct Problem: Decodable {
        let detail: String?
        let title: String?
      }
      let error = try? JSONDecoder().decode(Problem.self, from: data)
      if [404, 405].contains(http.statusCode) && path.hasSuffix("/photos") {
        throw Failure("Print photos are unavailable. Update PrintBench or check that this print still exists.", status: http.statusCode)
      }
      if [404, 405].contains(http.statusCode) && path.hasSuffix("/move") {
        throw Failure(
          "This server doesn’t have the model move API. Update PrintBench or move the model on desktop."
        )
      }
      if http.statusCode == 401 {
        throw Failure("Token rejected. Reconnect with a valid API token.")
      }
      throw Failure(
        error?.detail ?? error?.title
          ?? "PrintBench returned HTTP \(http.statusCode). Check the server address and permissions.",
        status: http.statusCode)
    }
    if method == "GET" && path.hasPrefix("models/") { device.capture(path, bytes: data) }
    return data
  }
  /// Whether the server has this method at a path. Lets a feature wait for a server that supports it.
  func allows(_ method: String, _ path: String) async throws -> Bool {
    if isDemo { return true }
    var request = URLRequest(url: credentials.server.appending(path: path), timeoutInterval: 30)
    request.httpMethod = "OPTIONS"
    request.setValue("Bearer " + credentials.token, forHTTPHeaderField: "Authorization")
    let (_, response) = try await session.data(for: request)
    guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
      throw Failure("Couldn’t check what this server supports.")
    }
    let allowed = http.value(forHTTPHeaderField: "Allow") ?? ""
    return allowed.split(separator: ",").contains {
      $0.trimmingCharacters(in: .whitespaces).uppercased() == method
    }
  }
  func thumbnail(_ id: String, detail: Bool) async throws -> Data {
    let path = "files/" + id + "/thumbnail"
    let bytes = try await data(path)
    if detail && !isDemo { device.capture(path, bytes: bytes) }
    return bytes
  }
  func get<T: Decodable>(_ path: String, _ query: [String: String] = [:]) async throws -> T {
    let bytes = try await data(path, query: query)
    return try decode(bytes)
  }
  func decode<T: Decodable>(_ bytes: Data) throws -> T {
    do { return try JSONDecoder().decode(T.self, from: bytes) } catch {
      throw Failure("Unexpected response. Check the server address and PrintBench API version.")
    }
  }
  /// Every page of a list that is short enough to hold whole.
  func every<Item: Decodable>(_ path: String) async throws -> [Item] {
    var items: [Item] = []
    var cursor: String?
    repeat {
      let page: Page<Item> = try await get(path, cursor.map { ["cursor": $0] } ?? [:])
      items += page.data
      cursor = page.nextCursor
    } while cursor != nil
    return items
  }
}

struct Page<Item: Decodable>: Decodable {
  let data: [Item]
  let nextCursor: String?
}

extension API {
  private func transferURL(_ value: String?, from base: URL, storage: Bool = false) throws -> URL {
    let server = credentials.server
    guard let value, !value.isEmpty, let url = URL(string: value, relativeTo: base)?.absoluteURL,
      url.user == nil, url.password == nil,
      (url.scheme == server.scheme && url.host == server.host && url.port == server.port)
        || (storage && url.scheme == "https")
    else { throw Failure("Unsafe transfer address.") }
    return url
  }

  func download(_ path: String, name: String) async throws -> URL {
    var request = URLRequest(url: credentials.server.appending(path: path), timeoutInterval: 300)
    request.setValue("Bearer " + credentials.token, forHTTPHeaderField: "Authorization")
    for hop in 0...3 {
      let (file, response) = try await session.download(for: request)
      guard let http = response as? HTTPURLResponse else { break }
      if hop > 0 && http.statusCode == 200 {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let safe = name.replacingOccurrences(of: "/", with: "_")
        let target = folder.appendingPathComponent(["", ".", ".."].contains(safe) ? "Download" : safe)
        try FileManager.default.moveItem(at: file, to: target)
        return target
      }
      guard hop == 0 ? http.statusCode == 302 : [301,302,303,307,308].contains(http.statusCode) else { break }
      let next = try transferURL(http.value(forHTTPHeaderField: "Location"), from: request.url!, storage: hop > 0)
      request = URLRequest(url: next, timeoutInterval: 300)
    }
    throw Failure("Download unavailable.")
  }

  func upload(_ source: URL, library: String, progress: @MainActor (Double) -> Void) async throws -> String {
    struct Ticket: Decodable { let id, uploadUrl: String }
    let file = try FileHandle(forReadingFrom: source)
    defer { try? file.close() }
    let size = try file.seekToEnd()
    let failure = Failure("Upload interrupted.")
    guard size > 0, size <= 8589934592 else { throw failure }
    let ticket: Ticket = try decode(try await data("uploads", method: "POST",
      body: ["libraryId": library, "path": source.lastPathComponent, "size": size]))
    func tus(_ url: URL, _ method: String) -> URLRequest {
      var request = URLRequest(url: url, timeoutInterval: 300)
      request.httpMethod = method
      request.setValue("1.0.0", forHTTPHeaderField: "Tus-Resumable")
      return request
    }
    let create = try transferURL(ticket.uploadUrl, from: credentials.server)
    var post = tus(create, "POST")
    post.setValue(String(size), forHTTPHeaderField: "Upload-Length")
    let (_, response) = try await session.data(for: post)
    guard let http = response as? HTTPURLResponse, http.statusCode == 201 else { throw failure }
    let url = try transferURL(http.value(forHTTPHeaderField: "Location"), from: create)
    var offset: UInt64 = 0
    var retries = 0
    while offset < size {
      try Task.checkCancellation()
      try file.seek(toOffset: offset)
      guard let chunk = try file.read(upToCount: 4194304), !chunk.isEmpty else { throw failure }
      let end = offset + UInt64(chunk.count)
      var patch = tus(url, "PATCH")
      patch.setValue(String(offset), forHTTPHeaderField: "Upload-Offset")
      patch.setValue("application/offset+octet-stream", forHTTPHeaderField: "Content-Type")
      do {
        let (_, result) = try await session.upload(for: patch, from: chunk)
        guard let ack = result as? HTTPURLResponse, ack.statusCode == 204,
          ack.value(forHTTPHeaderField: "Upload-Offset") == String(end) else { throw failure }
        offset = end
        retries = 0
      } catch is URLError where retries < 2 {
        retries += 1
        try await Task.sleep(for: .milliseconds(500))
        let (_, result) = try await session.data(for: tus(url, "HEAD"))
        guard let ack = result as? HTTPURLResponse, (200...299).contains(ack.statusCode),
          let resumed = UInt64(ack.value(forHTTPHeaderField: "Upload-Offset") ?? ""),
          (offset...end).contains(resumed) else { throw failure }
        offset = resumed
      }
      await progress(Double(offset) / Double(size))
    }
    return ticket.id
  }
}
