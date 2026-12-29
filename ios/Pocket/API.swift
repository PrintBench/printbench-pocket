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
    configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)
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
        return try await workshop.respond(path, query: query, method: method, body: body ?? [:])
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
      && (["queue", "prints", "imports", "maintenance/records"].contains(path) || path.hasSuffix("/move")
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
    return data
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
