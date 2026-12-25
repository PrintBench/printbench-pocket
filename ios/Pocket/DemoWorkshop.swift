#if DEBUG
  import UIKit

  /// All requests in a demo session terminate here, including unsupported routes.
  actor DemoWorkshop {
    typealias Row = [String: Any]
    static let shared = DemoWorkshop()
    static let account = Account(
      user: .init(name: "Alex Morgan"),
      token: .init(scopes: [
        "library:read", "model:upload", "model:delete", "model:read", "model:write", "like:write",
        "queue:read", "queue:write", "filament:read",
        "filament:write",
        "print:read", "print:write", "printer:read", "printer:send",
      ]))

    private let libraries: [Row] = ["Home", "Workshop", "Sculpture", "Accessories"].map {
      ["id": $0, "name": $0]
    }
    private let groups: [Row] = ["Weekend projects", "Desk essentials", "Gift ideas"].map {
      ["id": $0, "name": $0]
    }
    private var imports: [String: Row] = [:]
    private var models: [Row] = []
    private var requests: [Row] = []
    private var prints: [Row] = []
    private var filaments: [Row] = []
    private var spools: [Row] = []
    private var changes: [String: [Row]] = [:]
    private let printers: [Row] = [
      ("Studio MK4S", "Prusa", "MK4S"), ("Voron 2.4", "Voron", "2.4 350"),
      ("Mini+", "Prusa", "MINI+"), ("Garage Ender", "Creality", "Ender 3 V3"),
    ].enumerated().map { i, printer in
      let connected = i < 3
      return [
        "id": "p\(i)", "name": printer.0, "manufacturer": printer.1, "model": printer.2,
        "kind": connected ? "network" : "reference",
        "acceptedExtensions": connected ? ["gcode", "bgcode", "3mf"] : [String](),
      ]
    }
    private var nextRequest = 7
    private var states = ["p0": "Printing", "p1": "Ready", "p2": "Offline"]

    private static func date(_ days: Int = 0) -> String {
      Date.workshopNow.addingTimeInterval(Double(days) * 86400).ISO8601Format()
    }
    private static func reference(_ number: Int) -> String { String(format: "PB-%03d", number) }
    private static func assigned(_ id: String?, _ printers: [Row]) -> Row? {
      printers.first { $0["id"] as? String == id }.map { ["id": $0["id"]!, "name": $0["name"]!] }
    }
    init() {
      let library = [
        (
          "Vase", "Helix vase", "Home",
          "Use spiral vase mode and a 0.6 mm line width for a smooth finish."
        ),
        (
          "Gear", "Planetary gear", "Workshop",
          "Print flat with no supports. Allow 0.2 mm clearance."
        ),
        ("Planter", "Ribbed planter", "Home", "Designed for a 90 mm nursery pot."),
        ("Knot", "Trefoil knot", "Sculpture", "Use organic supports under the lower loops."),
        ("Shade", "Pleated shade", "Home", "Use translucent filament with an LED light."),
        ("Tower", "Hex pencil cup", "Workshop", "Three walls for extra stiffness."),
        ("Pendant", "Wave bracelet", "Accessories", "Print with flexible TPU."),
        ("Bowl", "Scalloped bowl", "Home", "A shallow tray for keys and spare parts."),
      ]
      for (i, entry) in library.enumerated() {
        let (id, name, group, notes) = entry
        let files: [Row] = (i % 3 == 1 ? ["stl"] : ["stl", "gcode"]).map { ext in
          [
            "id": id + "-" + ext, "filename": id.lowercased() + "." + ext, "extension": ext,
            "missing": false, "size": (i + 1) * 385104,
          ]
        }
        let creator = [
          "id": "maker" + String(i % 3), "name": ["Rowan Lee", "Alex Morgan", "Robin Chen"][i % 3],
        ]
        let memberships: [Row] = i % 2 == 0 ? [groups[i % 3]] : []
        models.append([
          "libraryId": group, "path": "Projects/" + name, "creator": creator,
          "collections": memberships,
          "totalSize": files.count * (i + 1) * 385104,
          "publicId": id, "name": name, "libraryName": group, "fileCount": files.count,
          "files": files,
          "thumbnailFileId": id, "liked": i % 3 == 0, "notes": notes,
          "tags": [group, i % 2 == 0 ? "PLA" : "PETG"],
        ])
      }
      for (i, colour) in [
        ("Lagoon", "PLA", "#16B7B0", 624), ("Marigold", "PETG", "#FAAC36", 96),
        ("Sage", "PLA", "#91BA83", 870), ("Iris", "TPU", "#9576DA", 420),
        ("Graphite", "ABS", "#4C5561", 750),
      ].enumerated() {
        let (name, material, hex, weight) = colour
        filaments.append([
          "id": "f\(i)", "name": name, "material": material,
          "brand": i % 2 == 0 ? "Prusament" : "Polymaker", "colorHex": hex,
        ])
        spools.append([
          "id": "s\(i)", "filamentId": "f\(i)", "nominalWeight": 1000, "remaining": Double(weight),
          "lowStock": weight < 150, "location": "Dry box \(i+1)", "label": name + " · 01",
        ])
        changes["s\(i)"] = [
          ["id": "initial", "amount": weight - 1000, "reason": "Stock check", "at": Self.date(-2)]
        ]
      }
      for (i, status) in ["printing", "requested", "requested", "reprint", "done", "cancelled"]
        .enumerated()
      {
        var request: Row = [
          "id": "q\(i)", "reference": Self.reference(i + 1), "title": library[i].1,
          "modelPublicId": library[i].0, "quantity": i == 1 ? 4 : 1, "priority": i == 1 ? "high" : "normal", "status": status,
          "requestedBy": i == 2 ? "Sam" : "Alex", "material": i % 2 == 0 ? "PLA" : "PETG",
          "dueAt": Self.date(i == 3 ? -1 : i + 1),
        ]
        if i == 0 || i == 3 { request["printer"] = Self.assigned(i == 0 ? "p0" : "p1", printers) }
        requests.append(request)
      }
      for (i, status) in ["in_progress", "success", "partial", "failed", "success"].enumerated() {
        prints.append([
          "id": "r\(i)", "modelPublicId": library[i].0, "status": status,
          "createdAt": Self.date(-i),
          "printerName": i % 2 == 0 ? "Studio MK4S" : "Voron 2.4", "durationMinutes": 35 + i * 26,
          "filamentUsed": Double(24 + i * 13),
        ])
      }
    }

    func respond(_ path: String, query: [String: String], method: String, body: Row) throws -> Data
    {
      let parts = path.components(separatedBy: "/")
      let id = parts.count > 1 ? parts[1] : ""
      if parts.first == "files", parts.last == "thumbnail" {
        if id == "Vase", let data = UIImage(named: "Vase")?.pngData() { return data }
        guard
          let url = Bundle.main.url(forResource: id, withExtension: "png", subdirectory: "DemoArt")
        else { throw Failure("Preview unavailable.") }
        return try Data(contentsOf: url)
      }
      let result: Row
      if method == "POST", path == "imports" {
        guard let location = body["libraryId"] as? String, let text = body["url"] as? String,
          let url = URL(string: text),
          let host = url.host()?.lowercased(),
          ["printables.com", "makerworld.com", "thingiverse.com"].contains(where: {
            host == $0 || host.hasSuffix("." + $0)
          })
        else {
          throw Failure("Use a Printables, MakerWorld or Thingiverse model page.")
        }
        let key = UUID().uuidString
        let title = url.lastPathComponent.replacingOccurrences(of: "-", with: " ").capitalized
        let name = title.isEmpty ? "Imported model" : title
        models.insert(
          [
            "publicId": key, "libraryId": location, "libraryName": location,
            "path": "Imports/" + name, "name": name, "fileCount": 1, "totalSize": 1_120_000,
            "thumbnailFileId": "Knot", "collections": [Row](),
            "files": [
              [
                "id": key, "filename": "import.stl", "extension": "stl", "size": 1_120_000,
                "missing": false,
              ] as Row
            ], "notes": "Simulated import from " + host,
          ], at: 0)
        imports[key] = ["id": key, "state": "complete", "modelPublicId": key]
        result = ["id": key, "state": "queued"]
      } else if method == "GET" {
        result = try read(parts[0], id, parts.last!, query)
      } else {
        try write(
          parts[0], id, parts.last!, method, body,
          collection: parts.count == 4 && parts[2] == "collections")
        result = method == "POST" && path == "filaments" ? filaments[0] : [:]
      }
      return try JSONSerialization.data(withJSONObject: result)
    }

    private func model(_ row: Row) -> Row? {
      models.first { $0["publicId"] as? String == row["modelPublicId"] as? String }
    }
    private func linked(_ item: Row) -> Row {
      var row = item
      if let linked = model(row) { row["model"] = linked }
      return row
    }
    private func read(_ area: String, _ id: String, _ route: String, _ query: [String: String])
      throws -> Row
    {
      func list(_ rows: [Row]) -> Row { ["data": rows] }
      func one(_ rows: [Row]) throws -> Row {
        guard let row = rows.first(where: { $0["id"] as? String == id }) else {
          throw Failure("Item not found.")
        }
        return row
      }
      switch area {
      case "imports": return try one(Array(imports.values))
      case "libraries": return list(libraries)
      case "collections": return list(groups)
      case "filament-catalog":
        let q = (query["q"] ?? "").lowercased().split(separator: " ")
        let products: [Row] = [
          [
            "uuid": "pla", "name": "Galaxy PLA", "material": "PLA", "brand": ["name": "Prusament"],
            "totalColors": 2, "minPrintTempC": 205, "maxPrintTempC": 225, "minBedTempC": 50,
            "maxBedTempC": 60,
            "colors": [
              ["uuid": "black", "name": "Galaxy Black", "colorHex": "#323340"],
              ["uuid": "silver", "name": "Silver", "colorHex": "#BBBEC3"],
            ],
          ],
          [
            "uuid": "petg", "name": "PolyLite PETG", "material": "PETG",
            "brand": ["name": "Polymaker"], "totalColors": 2, "minPrintTempC": 230,
            "maxPrintTempC": 250,
            "colors": [
              ["uuid": "blue", "name": "Ocean Blue", "colorHex": "#17749E"],
              ["uuid": "orange", "name": "Orange", "colorHex": "#F36F21"],
            ],
          ],
        ]
        return list(
          products.filter { product in
            let text = String(describing: product).lowercased()
            return q.allSatisfy { text.contains($0) }
          })
      case "models":
        if id.isEmpty {
          return list(
            models.filter { row in
              if let creator = query["creatorId"],
                (row["creator"] as? Row)?["id"] as? String != creator
              {
                return false
              }
              if let group = query["collectionId"] {
                return (row["collections"] as? [Row] ?? []).contains {
                  $0["id"] as? String == group
                }
              }
              return true
            }.sorted { lhs, rhs in
              ((lhs["name"] as? String ?? ""), (lhs["publicId"] as? String ?? ""))
                < ((rhs["name"] as? String ?? ""), (rhs["publicId"] as? String ?? ""))
            })
        }
        if var row = models.first(where: { $0["publicId"] as? String == id }) {
          row["printCount"] = prints.filter { $0["modelPublicId"] as? String == id }.count
          return row
        }
      case "search":
        return list(
          models.filter { row in
            let words =
              [row["name"] as? String, row["libraryName"] as? String].compactMap { $0 }
              + (row["tags"] as? [String] ?? [])
            return words.joined(separator: " ").localizedCaseInsensitiveContains(query["q"] ?? "")
          })
      case "me": if route == "likes" { return list(models.filter { $0["liked"] as? Bool == true }) }
      case "queue" where id == "stats": return queueStats()
      case "queue" where id == "requesters":
        let names = Set(requests.compactMap { $0["requestedBy"] as? String }).sorted()
        return list(names.map { ["id": $0, "name": $0] })
      case "queue" where id == "printers": return list(printers)
      case "queue", "prints":
        let rows = area == "queue" ? requests : prints
        if !id.isEmpty { return linked(try one(rows)) }
        let statuses = query["status"]?.components(separatedBy: ",")
        return list(
          rows.filter { row in
            (statuses?.contains(row["status"] as? String ?? "") ?? true)
              && (query["due"].map { $0 == due(row) } ?? true)
          }.map(linked))
      case "filaments":
        if route == "spools" { return list(spools.filter { $0["filamentId"] as? String == id }) }
        return list(
          filaments.filter { $0["archived"] as? Bool != true }.map { row in
            var item = row
            let stock = spools.filter { $0["filamentId"] as? String == row["id"] as? String }
            item["spoolCount"] = stock.count
            item["remaining"] = stock.reduce(0.0) { $0 + ($1["remaining"] as? Double ?? 0) }
            return item
          })
      case "spools": return ["spool": try one(spools), "changes": changes[id] ?? []]
      case "printers":
        if route == "status", let state = states[id] {
          return ["online": state != "Offline", "state": state, "version": "Demo firmware"]
        }
        return list(printers)
      default: break
      }
      throw Failure("This screen is unavailable in the demo.")
    }

    private func due(_ request: Row) -> String? {
      guard !RequestItem.closed.contains(request["status"] as? String ?? ""),
        let date = (request["dueAt"] as? String).flatMap(Date.init(timestamp:))
      else { return nil }
      let now = Date.workshopNow
      if date < now { return "overdue" }
      return date <= now.addingTimeInterval(3 * 86400) ? "soon" : nil
    }
    private func queueStats() -> Row {
      let statuses = requests.compactMap { $0["status"] as? String }
      return [
        "open": statuses.filter { !RequestItem.closed.contains($0) }.count,
        "printing": statuses.filter { $0 == "printing" }.count,
        "overdue": requests.filter { due($0) == "overdue" }.count,
        "dueSoon": requests.filter { due($0) == "soon" }.count,
      ]
    }

    private func record(_ id: String, weight: Double, reason: String) throws {
      guard let i = spools.firstIndex(where: { $0["id"] as? String == id }),
        let old = spools[i]["remaining"] as? Double
      else { throw Failure("Unknown spool.") }
      spools[i]["remaining"] = weight
      spools[i]["lowStock"] = weight < 150
      changes[id, default: []].insert(
        ["id": UUID().uuidString, "at": Self.date(), "amount": weight - old, "reason": reason],
        at: 0)
    }

    private func write(
      _ area: String, _ id: String, _ route: String, _ method: String, _ body: Row, collection: Bool
    )
      throws
    {
      let key = UUID().uuidString
      func save(_ rows: inout [Row], defaults: Row = [:], body: Row) throws {
        if method == "POST" {
          var row = defaults.merging(body) { _, new in new }
          row["id"] = key
          rows.insert(row, at: 0)
        } else if let index = rows.firstIndex(where: { $0["id"] as? String == id }) {
          if method == "DELETE" {
            if area == "filaments" {
              rows[index]["archived"] = true
            } else if area == "queue" {
              rows.remove(at: index)
            } else {
              throw Failure("Unsupported deletion.")
            }
          } else {
            rows[index].merge(body) { _, new in new }
          }
        } else {
          throw Failure("Unknown item.")
        }
      }
      switch area {
      case "models":
        guard let i = models.firstIndex(where: { $0["publicId"] as? String == id }) else {
          throw Failure("Unknown model.")
        }
        if collection, let group = groups.first(where: { $0["id"] as? String == route }) {
          var existing = models[i]["collections"] as? [Row] ?? []
          existing.removeAll { $0["id"] as? String == route }
          if method == "PUT" { existing.append(group) }
          models[i]["collections"] = existing
        } else if route == "move", let destination = body["destinationLibraryId"] as? String {
          models[i]["libraryId"] = destination
          models[i]["libraryName"] = destination
          if let path = body["destinationPath"] as? String { models[i]["path"] = path }
        } else if route == id && method == "DELETE" {
          requests = requests.map { row in
            var row = row
            if row["modelPublicId"] as? String == id { row.removeValue(forKey: "modelPublicId") }
            return row
          }
          prints.removeAll { $0["modelPublicId"] as? String == id }
          models.remove(at: i)
        } else if route == "like" {
          models[i]["liked"] = method == "PUT"
        } else {
          models[i].merge(body) { _, new in new }
        }
      case "queue":
        let old = requests.first { $0["id"] as? String == id }
        var body = body
        if let printer = body.removeValue(forKey: "printerId") {
          body["printer"] = Self.assigned(printer as? String, printers) ?? NSNull()
        }
        try save(
          &requests,
          defaults: ["status": "requested", "reference": Self.reference(nextRequest)], body: body)
        if method == "POST" { nextRequest += 1 }
        let results = ["done": "success", "failed": "failed"]
        if let status = body["status"] as? String, status != old?["status"] as? String,
          let result = results[status], let modelID = old?["modelPublicId"] as? String
        {
          prints.insert(
            ["id": key, "modelPublicId": modelID, "status": result, "createdAt": Self.date()],
            at: 0)
        }
      case "prints":
        var info: Row = ["createdAt": Self.date()]
        if let usage = (body["filamentUsage"] as? [Row])?.first,
          let sid = usage["spoolId"] as? String,
          let grams = usage["grams"] as? Double,
          let current = spools.first(where: { $0["id"] as? String == sid })?["remaining"] as? Double
        {
          info["filamentUsed"] = grams
          try record(sid, weight: max(0, current - grams), reason: "Print logged")
        }
        try save(&prints, defaults: info, body: body)
      case "filaments":
        if route == "spools", let full = body["nominalWeight"] as? Double {
          let weight = body["remaining"] as? Double ?? full
          try save(
            &spools, defaults: ["filamentId": id, "remaining": weight, "lowStock": weight < 150],
            body: body)
        } else {
          try save(&filaments, body: body)
        }
      case "spools":
        guard let weight = body["remaining"] as? Double else { throw Failure("Enter a weight.") }
        try record(id, weight: weight, reason: "Measured")
      case "printers":
        guard states[id] != "Offline" else { throw Failure("This demo printer is offline.") }
        if body["startPrint"] as? Bool == true { states[id] = "Printing" }
      default: throw Failure("This action is unavailable in the demo.")
      }
    }
  }
#endif
