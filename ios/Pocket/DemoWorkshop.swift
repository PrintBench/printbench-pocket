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
      ("Bench P1S", "Bambu Lab", "P1S"), ("Travel A1 Mini", "Bambu Lab", "A1 Mini"),
    ].enumerated().map { i, printer in
      let connected = i < 3
      return [
        "id": "p\(i)", "name": printer.0, "manufacturer": printer.1, "model": printer.2,
        "kind": connected ? "network" : i == 4 ? "bambu" : "reference",
        "acceptedExtensions": connected ? ["gcode", "bgcode", "3mf"] : [String](),
      ]
    }
    private var nextRequest = 7
    private var states = ["p0": "Printing", "p1": "Ready", "p2": "Offline", "p4": "Ready"]
    /// By printer. Unlike a server, the demo keeps what a record replaced so that it can go back.
    private var upkeep: [String: Row] = [:]
    private var replaced: [String: (printer: String, task: Row)] = [:]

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
          "lowStockThreshold": 150.0, "lowStock": weight <= 150, "location": "Dry box \(i+1)", "label": name + " · 01",
        ])
        if i == 0 { spools[0].merge(["barcode": "5901234123457", "purchaseCost": 24.5, "emptyWeight": 193.0]) { $1 } }
        spools[i]["code"] = ["P0CKT1V", "P0CKT2S", "P0CKT3Q", "P0CKT4N", "P0CKT5K"][i]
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
          "printerId": "p\(i % 2)",
          "printerName": i % 2 == 0 ? "Studio MK4S" : "Voron 2.4", "durationMinutes": 35 + i * 26,
          "filamentUsed": Double(24 + i * 13),
          "filamentUsage": [["spoolId": "s\(i)", "grams": Double(24 + i * 13)] as Row],
          "settings": ["material": filaments[i]["material"]!, "layerHeightMm": 0.2] as Row,
        ])
      }
    }

    private static func upkeepReason(_ days: Int) -> String {
      let format = DateFormatter()
      format.locale = Locale(identifier: "en_GB")
      format.timeZone = TimeZone(identifier: "UTC")
      format.dateFormat = "d MMM"
      let day = Date.workshopNow.addingTimeInterval(Double(days) * 86400)
      return (days < 0 ? "Due since " : "Due ") + format.string(from: day)
    }
    /// From the file both apps share, with its days turned into dates.
    private static func readUpkeep() throws -> [String: Row] {
      guard
        let url = Bundle.main.url(
          forResource: "maintenance", withExtension: "json", subdirectory: "DemoArt"),
        let file = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? Row,
        let rows = file["printers"] as? [Row]
      else { throw Failure("Maintenance is missing from the demo.") }
      return Dictionary(
        uniqueKeysWithValues: rows.map { row in
          var row = row
          row["since"] = date(-(row["since"] as? Int ?? 0))
          row["tasks"] = (row["tasks"] as? [Row] ?? []).map { task in
            var task = task
            if let days = task["dueIn"] as? Int { task["reason"] = upkeepReason(days) }
            if var done = task["lastDone"] as? Row {
              done["at"] = date(-(done["at"] as? Int ?? 0))
              task["lastDone"] = done
            }
            return task
          }
          return (row["id"] as? String ?? "", row)
        })
    }
    private func maintenance() throws -> [Row] {
      if upkeep.isEmpty { upkeep = try Self.readUpkeep() }
      return printers.map { printer in
        var row: Row = [
          "schedule": NSNull(), "tasks": [Row](), "usageUnknown": false, "since": Self.date(),
        ]
        if let known = upkeep[printer["id"] as? String ?? ""] { row.merge(known) { $1 } }
        for key in ["id", "name", "manufacturer", "model"] { row[key] = printer[key] }
        let wanted = (row["tasks"] as? [Row] ?? []).filter { $0["skipped"] as? Bool != true }
        for status in ["due", "soon"] {
          row[status] = wanted.filter { $0["status"] as? String == status }.count
        }
        return row
      }
    }
    private func recordMaintenance(_ body: Row) throws -> Row {
      _ = try maintenance()
      let printer = body["printerId"] as? String ?? ""
      guard var tasks = upkeep[printer]?["tasks"] as? [Row] else {
        throw Failure("Unknown printer.")
      }
      for id in body["taskIds"] as? [String] ?? [] {
        guard let i = tasks.firstIndex(where: { $0["id"] as? String == id }) else {
          throw Failure("Unknown task.")
        }
        let record = UUID().uuidString
        replaced[record] = (printer, tasks[i])
        if tasks[i]["status"] as? String != "as-needed" { tasks[i]["status"] = "ok" }
        tasks[i]["reason"] =
          (tasks[i]["every"] as? Int).map(Self.upkeepReason) ?? tasks[i]["reset"] ?? NSNull()
        tasks[i]["lastDone"] =
          [
            "id": record, "at": Self.date(), "userName": Self.account.user.name, "canUndo": true,
          ] as Row
      }
      upkeep[printer]?["tasks"] = tasks
      return try maintenance().first { $0["id"] as? String == printer } ?? [:]
    }
    private func undoMaintenance(_ record: String) throws {
      guard let (printer, before) = replaced.removeValue(forKey: record),
        var tasks = upkeep[printer]?["tasks"] as? [Row],
        let i = tasks.firstIndex(where: { ($0["lastDone"] as? Row)?["id"] as? String == record })
      else { throw Failure("That record is not there to remove.") }
      tasks[i] = before
      upkeep[printer]?["tasks"] = tasks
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
          ["makerworld.com", "thingiverse.com"].contains(where: {
            host == $0 || host.hasSuffix("." + $0)
          })
        else {
          throw Failure("Use a MakerWorld or Thingiverse model page.")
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
      } else if path == "maintenance/records", method == "POST" {
        result = try recordMaintenance(body)
      } else if method == "GET" {
        result = try read(parts[0], id, parts.last!, query)
      } else {
        try write(
          parts[0], id, parts.last!, method, body,
          collection: parts.count == 4 && parts[2] == "collections")
        result =
          switch (method, path) {
          case ("POST", "filaments"): filaments[0]
          case ("POST", _) where path.hasSuffix("/spools"): spools[0]
          default: [:]
          }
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
      case "maintenance": return list(try maintenance())
      case "collections": return list(groups)
      case "creators":
        var seen = Set<String>()
        let creators = models.compactMap { $0["creator"] as? [String: String] }
          .filter { seen.insert($0["id"] ?? "").inserted }
          .sorted { ($0["name"] ?? "") < ($1["name"] ?? "") }
        return list(creators)
      case "tags":
        let tags = Set(models.flatMap { $0["tags"] as? [String] ?? [] })
        return list(tags.sorted().map { ["id": $0, "name": $0] })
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
              if let tag = query["tagId"], !(row["tags"] as? [String] ?? []).contains(tag) {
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
      case "search" where id == "quick":
        var hits = [Row]()
        let term = query["q"] ?? ""
        for (kind, path) in [("model", "models"), ("creator", "creators"), ("tag", "tags"), ("collection", "collections")] {
          let entries = try read(path, "", path, [:])["data"] as? [Row] ?? []
          for entry in entries {
            guard let name = entry["name"] as? String, name.localizedCaseInsensitiveContains(term),
              let key = entry["publicId"] ?? entry["id"] else { continue }
            var hit: Row = ["kind": kind, "label": name, "id": key]
            if kind == "model" { hit["publicId"] = key }
            hits.append(hit)
          }
        }
        return list(Array(hits.prefix(12)))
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
        let rows = area == "queue" ? requests : prints.filter { row in
          (query["modelPublicId"].map { $0 == row["modelPublicId"] as? String } ?? true)
            && (query["printerId"].map { $0 == row["printerId"] as? String } ?? true)
        }
        if area == "prints", id == "stats" {
          let successes = rows.filter { $0["status"] as? String == "success" }.count
          let failures = rows.filter { $0["status"] as? String == "failed" }.count
          let settled = successes + failures
          let rate = settled > 0 ? Double(successes) / Double(settled) : nil
          return [
            "total": rows.count, "successes": successes, "failures": failures,
            "successRate": rate as Any? ?? NSNull(),
            "totalFilament": rows.reduce(0.0) { $0 + (($1["filamentUsed"] as? NSNumber)?.doubleValue ?? 0) },
            "totalDurationMinutes": rows.reduce(0) { $0 + (($1["durationMinutes"] as? NSNumber)?.intValue ?? 0) },
          ]
        }
        if !id.isEmpty { return linked(try one(rows)) }
        let statuses = query["status"]?.components(separatedBy: ",")
        return list(
          rows.filter { row in
            (statuses?.contains(row["status"] as? String ?? "") ?? true)
              && (query["due"].map { $0 == due(row) } ?? true)
          }.map(linked))
      case "filament-lookup": return lookup(query["code"] ?? "")
      case "filaments":
        let active = spools.filter { $0["archived"] as? Bool != true }
        if route == "spools" { return list(active.filter { $0["filamentId"] as? String == id }) }
        return list(
          filaments.filter { $0["archived"] as? Bool != true }.map { row in
            var item = row
            let stock = active.filter { $0["filamentId"] as? String == row["id"] as? String }
            item["spoolCount"] = stock.count
            item["remaining"] = stock.reduce(0.0) { $0 + ($1["remaining"] as? Double ?? 0) }
            return item
          })
      case "spools":
        let uses = prints.compactMap { run -> Row? in
          guard let lines = run["filamentUsage"] as? [Row],
            let line = lines.first(where: { $0["spoolId"] as? String == id }),
            let model = model(run)
          else { return nil }
          var use = run
          use["model"] = model
          use["grams"] = line["grams"]
          use["at"] = (run["startedAt"] as? String) ?? run["createdAt"]
          return use
        }
        return ["spool": try one(spools), "changes": changes[id] ?? [], "prints": uses]
      case "printers":
        if route == "status", let state = states[id] {
          return ["online": state != "Offline", "state": state, "version": "Demo firmware"]
        }
        return list(printers)
      default: break
      }
      throw Failure("This screen is unavailable in the demo.")
    }

    /// One barcode for each way a scan can go. Any other is unknown until a spool is saved with it.
    private func lookup(_ code: String) -> Row {
      let label = String(code.split(separator: "/").last ?? "").uppercased()
      if label.count == 7 {
        let spool = spools.first { $0["code"] as? String == label }
        var filament = filaments.first { $0["id"] as? String == spool?["filamentId"] as? String }
        filament?["remaining"] = 0
        filament?["spoolCount"] = 1
        return [
          "kind": spool == nil ? "unused_label" : "spool", "code": label,
          "spool": spool ?? NSNull(), "filament": filament ?? NSNull(), "matches": [Row](),
        ]
      }
      let barcode = code.count == 13 && code.hasPrefix("0") ? String(code.dropFirst()) : code
      func match(_ id: String, _ name: String, _ hex: String, _ brand: String, _ material: String)
        -> Row
      {
        [
          "filamentId": filaments.first { $0["catalogVariantUuid"] as? String == id }?["id"] ?? NSNull(),
          "catalogVariantUuid": id, "catalogSizeUuid": id + "-1000", "name": brand + " " + name,
          "brand": brand, "material": material, "colorName": name, "colorHex": hex,
          "diameterMm": 1.75, "nozzleTempC": 215, "bedTempC": 60, "nominalWeight": 1000,
          "emptyWeight": 193, "discontinued": false,
        ]
      }
      let matches: [Row] =
        switch barcode {
        case "198973776067": [match("black", "Galaxy Black", "#323340", "Prusament", "PLA")]
        case "4006381333931":
          [
            match("blue", "Ocean Blue", "#17749E", "Polymaker", "PETG"),
            match("orange", "Orange", "#F36F21", "Polymaker", "PETG"),
          ]
        default: []
        }
      // New rows go in front, so the first is the newest.
      let spool = spools.first { $0["barcode"] as? String == barcode }
      var filament = filaments.first { $0["id"] as? String == spool?["filamentId"] as? String }
      filament?["remaining"] = 0
      filament?["spoolCount"] = 1
      return [
        "kind": spool == nil && matches.isEmpty ? "unknown" : "product", "barcode": barcode,
        "spool": spool ?? NSNull(), "filament": filament ?? NSNull(), "matches": matches,
      ]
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
      spools[i]["lowStock"] = weight <= (spools[i]["lowStockThreshold"] as? Double ?? 150)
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
      case "maintenance": try undoMaintenance(route)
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
        let old = prints.first { $0["id"] as? String == id } ?? [:]
        var update = body
        if let name = body["printerName"] {
          update["printerId"] = printers.first { $0["name"] as? String == name as? String }?["id"] ?? NSNull()
        }
        if let settings = body["settings"] as? Row {
          update["settings"] = (old["settings"] as? Row ?? [:]).merging(settings) { _, new in new }
        }
        let next = old.merging(update) { _, new in new }
        if body["fileId"] != nil {
          let files = model(next)?["files"] as? [Row] ?? []
          update["file"] = files.first { $0["id"] as? String == body["fileId"] as? String } as Any? ?? NSNull()
        }
        func usage(_ row: Row) -> [String: Double] {
          var amounts: [String: Double] = [:]
          for line in row["filamentUsage"] as? [Row] ?? [] {
            if let key = line["spoolId"] as? String { amounts[key] = line["grams"] as? Double }
          }
          return amounts
        }
        let amounts = usage(next)
        if !amounts.isEmpty { update["filamentUsed"] = amounts.values.reduce(0, +) }
        let before = old["status"] as? String == "in_progress" ? [:] : usage(old)
        let after = next["status"] as? String == "in_progress" ? [:] : amounts
        for sid in Set(before.keys).union(after.keys) {
          let delta = (before[sid] ?? 0) - (after[sid] ?? 0)
          if delta != 0, let current = spools.first(where: { $0["id"] as? String == sid })?["remaining"] as? Double {
            try record(sid, weight: max(0, current + delta), reason: "Print logged")
          }
        }
        try save(&prints, defaults: ["createdAt": Self.date()], body: update)
      case "filaments":
        if route == "spools", let full = body["nominalWeight"] as? Double {
          let weight = body["remaining"] as? Double ?? full
          try save(
            &spools, defaults: ["filamentId": id, "remaining": weight, "lowStockThreshold": 150.0,
              "lowStock": weight <= (body["lowStockThreshold"] as? Double ?? 150)],
            body: body)
        } else {
          try save(&filaments, body: body)
        }
      case "spools" where method == "DELETE" || method == "PATCH":
        guard let index = spools.firstIndex(where: { $0["id"] as? String == id }) else {
          throw Failure("Unknown spool.")
        }
        if method == "DELETE" {
          spools[index]["archived"] = true
        } else {
          try save(&spools, body: body)
          let current = spools[index]
          spools[index]["lowStock"] = (current["remaining"] as? Double ?? 0)
            <= (current["lowStockThreshold"] as? Double ?? 150)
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
