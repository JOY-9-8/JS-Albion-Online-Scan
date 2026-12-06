import Foundation

/// Bản đồ 1,427 map Open World + Roads of Avalon (từ world_graph.tsv)
/// + Tự nối cổng Ava trong map hiện tại + Gợi ý tuyến đường thoát gank an toàn (không vào Static).
public final class MapRepository {
    public static let shared = MapRepository()

    public struct GatherSpot {
        public let resource: String
        public let isLarge: Bool
    }

    public struct ZoneNode {
        public let id: String
        public let name: String
        public let type: String
        public let tier: String
        public let greenChests: Int
        public let blueChests: Int
        public let goldChests: Int
        public let gatherSpots: [GatherSpot]
        public let staticNeighbors: [String]
    }

    public struct AvaLink: Codable {
        public let fromId: String
        public let toId: String
        public let discoveredAtMs: Int64
        public let expiresAtMs: Int64
    }

    public struct RouteStep {
        public let zoneId: String
        public let zoneName: String
        public let zoneType: String
        public let viaAvaPortal: Bool
    }

    public struct SafeRoute {
        public let label: String
        public let destinationName: String
        public let hops: Int
        public let steps: [RouteStep]
    }

    public struct ZoneObjective {
        public let key: String
        public let icon: String
        public let title: String
        public let unlockAtMs: Int64
        public let updatedAtMs: Int64
    }

    private let keyAvaLinks = "js_albion_ios_ava_links_v1"
    private let keyHoZones = "js_albion_ios_ho_zones_v1"
    private let defaultTtlMs: Int64 = 8 * 60 * 60 * 1000
    private let lock = NSLock()

    private var zonesById: [String: ZoneNode] = [:]
    private var zoneIdByLowerName: [String: String] = [:]
    private var avaLinks: [String: AvaLink] = [:]
    private var brecilienZones: Set<String> = []
    private var hideoutZones: Set<String> = []
    private var denByParent: [String: String] = [:]
    private var zoneObjectives: [String: ZoneObjective] = [:]
    private var loaded = false

    public var currentClusterId: String = ""
    public var currentZoneName: String = "Đang nhận diện..."
    public var currentZoneType: String = "OTHER"

    private init() {}

    public func initAsync() {
        lock.lock()
        if loaded {
            lock.unlock()
            return
        }
        loaded = true
        lock.unlock()

        DispatchQueue.global(qos: .utility).async {
            guard let url = Bundle.main.url(forResource: "world_graph", withExtension: "tsv"),
                  let content = try? String(contentsOf: url, encoding: .utf8) else { return }
            var byId = [String: ZoneNode](minimumCapacity: 1500)
            var byName = [String: String](minimumCapacity: 1500)
            var denMap = [String: String]()

            content.enumerateLines { line, _ in
                let parts = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
                guard parts.count >= 3 else { return }
                let id = parts[0].trimmingCharacters(in: .whitespaces)
                let name = parts[1].trimmingCharacters(in: .whitespaces)
                let type = parts[2].trimmingCharacters(in: .whitespaces)
                let tier = parts.count > 3 ? parts[3].trimmingCharacters(in: .whitespaces) : ""
                let avaMeta = parts.count > 4 ? parts[4].trimmingCharacters(in: .whitespaces) : ""
                let neighborsRaw = parts.count > 5 ? parts[5].trimmingCharacters(in: .whitespaces) : ""

                var g = 0, b = 0, y = 0
                var spots = [GatherSpot]()
                if !avaMeta.isEmpty {
                    let metaParts = avaMeta.split(separator: "|", omittingEmptySubsequences: false).map(String.init)
                    for kv in metaParts[0].split(separator: ",") {
                        let pair = kv.split(separator: ":")
                        guard pair.count == 2, let cnt = Int(pair[1]) else { continue }
                        switch pair[0] {
                        case "G": g = cnt
                        case "B": b = cnt
                        case "Y": y = cnt
                        default: break
                        }
                    }
                    if metaParts.count > 1 && !metaParts[1].isEmpty {
                        for kv in metaParts[1].split(separator: ",") {
                            let pair = kv.split(separator: ":")
                            guard pair.count == 2 else { continue }
                            spots.append(GatherSpot(resource: String(pair[0]), isLarge: pair[1] == "L"))
                        }
                    }
                }
                let neighbors = neighborsRaw.isEmpty ? [] : neighborsRaw.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                guard !id.isEmpty, !name.isEmpty else { return }
                byId[id] = ZoneNode(id: id, name: name, type: type, tier: tier, greenChests: g, blueChests: b, goldChests: y, gatherSpots: spots, staticNeighbors: neighbors)
                byName[name.lowercased()] = id
                if type == "DEN" && id.hasPrefix("BLACKBANK-") {
                    let pid = String(id.dropFirst("BLACKBANK-".count))
                    if !pid.isEmpty { denMap[pid] = id }
                }
            }

            self.lock.lock()
            self.zonesById = byId
            self.zoneIdByLowerName = byName
            self.denByParent = denMap
            self.loadPersistedLinksLocked()
            if let hoArr = SharedStore.defaults.stringArray(forKey: self.keyHoZones) {
                self.hideoutZones = Set(hoArr)
            }
            self.lock.unlock()
        }
    }

    private func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000.0) }

    private func normalizeIdLocked(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespaces)
        if let at = trimmed.firstIndex(of: "@") {
            let left = String(trimmed[..<at]).trimmingCharacters(in: .whitespaces)
            let right = String(trimmed[trimmed.index(after: at)...]).trimmingCharacters(in: .whitespaces)
            if zonesById[right] != nil { return right }
            if zonesById[left] != nil { return left }
            return left
        }
        return trimmed
    }

    private func findClusterIdLocked(_ raw: String?) -> String? {
        let clean = (raw ?? "").trimmingCharacters(in: .whitespaces)
        guard !clean.isEmpty else { return nil }
        let base = normalizeIdLocked(clean)
        if zonesById[base] != nil { return base }
        if zonesById[clean] != nil { return clean }
        if let byName = zoneIdByLowerName[clean.lowercased()] { return byName }
        let trimmedZeros = String(base.drop(while: { $0 == "0" }))
        if !trimmedZeros.isEmpty && zonesById[trimmedZeros] != nil { return trimmedZeros }
        return nil
    }

    private func isBrecilienLocked(_ id: String) -> Bool {
        if id == "5000" || id == "5003" { return true }
        return zonesById[id]?.name.lowercased().contains("brecilien") == true
    }

    @discardableResult
    public func onEnteredCluster(_ raw: String?) -> ZoneNode? {
        lock.lock()
        defer { lock.unlock() }
        let rawStr = (raw ?? "").trimmingCharacters(in: .whitespaces)
        if rawStr.uppercased().contains("HIDEOUT") && !currentClusterId.isEmpty {
            if hideoutZones.insert(currentClusterId).inserted {
                SharedStore.defaults.set(Array(hideoutZones), forKey: keyHoZones)
            }
            return zonesById[currentClusterId]
        }
        guard let newId = findClusterIdLocked(rawStr), let newNode = zonesById[newId] else { return nil }
        let prevId = currentClusterId
        if !prevId.isEmpty && prevId != newId {
            let prevNode = zonesById[prevId]
            let isStatic = prevNode?.staticNeighbors.contains(newId) == true || newNode.staticNeighbors.contains(prevId) || denByParent[prevId] == newId || denByParent[newId] == prevId
            let involvesAva = prevNode?.type == "AVA" || newNode.type == "AVA"
            let safeTypes: Set<String> = ["CITY", "PORTAL", "REST", "DEN"]
            if involvesAva || (!isStatic && prevNode != nil && !safeTypes.contains(prevNode!.type) && !safeTypes.contains(newNode.type)) {
                recordAvaLinkLocked(prevId, newId)
            }
            if prevNode?.type == "AVA" && isBrecilienLocked(newId) { brecilienZones.insert(prevId) }
            else if newNode.type == "AVA" && isBrecilienLocked(prevId) { brecilienZones.insert(newId) }
        }
        currentClusterId = newId
        currentZoneName = newNode.name
        currentZoneType = newNode.type
        if prevId != newId { zoneObjectives.removeAll() }
        return newNode
    }

    public func recordPublicObjective(key: String, icon: String, title: String, unlockAtMs: Int64) {
        guard !key.isEmpty, !title.isEmpty else { return }
        lock.lock()
        zoneObjectives[key] = ZoneObjective(key: key, icon: icon, title: title, unlockAtMs: unlockAtMs, updatedAtMs: nowMs())
        lock.unlock()
    }

    public func removePublicObjective(key: String) {
        lock.lock()
        zoneObjectives.removeValue(forKey: key)
        lock.unlock()
    }

    public func removePublicObjectives(prefix: String) {
        lock.lock()
        zoneObjectives = zoneObjectives.filter { !$0.key.hasPrefix(prefix) }
        lock.unlock()
    }

    public func extractDotNetUnlockTimesMs(_ params: [Int: Any]) -> [Int64] {
        let now = nowMs()
        var out = [Int64]()
        func visit(_ v: Any) {
            if let arr = v as? [Any] {
                for el in arr { visit(el) }
            } else if let n = v as? Int64 {
                if n >= 638_000_000_000_000_000 && n <= 655_000_000_000_000_000 {
                    let ms = (n - 621_355_968_000_000_000) / 10000
                    if ms >= now - 120_000 && ms <= now + 4 * 3600_000 { out.append(ms) }
                }
            } else if let n = v as? NSNumber {
                let t = n.int64Value
                if t >= 638_000_000_000_000_000 && t <= 655_000_000_000_000_000 {
                    let ms = (t - 621_355_968_000_000_000) / 10000
                    if ms >= now - 120_000 && ms <= now + 4 * 3600_000 { out.append(ms) }
                }
            }
        }
        for (_, val) in params { visit(val) }
        return out
    }

    public func extractDotNetUnlockTimeMs(_ params: [Int: Any]) -> Int64 {
        extractDotNetUnlockTimesMs(params).first ?? 0
    }

    public func extractAllStrings(_ params: [Int: Any]) -> [String] {
        var out = [String]()
        func visit(_ v: Any) {
            if let s = v as? String {
                let t = s.trimmingCharacters(in: .whitespaces)
                if !t.isEmpty { out.append(t) }
            } else if let arr = v as? [Any] {
                for el in arr { visit(el) }
            }
        }
        for (_, val) in params { visit(val) }
        return out
    }

    public func onSawTunnelExit(_ params: [Int: Any]) -> String? {
        lock.lock()
        defer { lock.unlock() }
        let curId = currentClusterId
        guard !curId.isEmpty else { return nil }
        for (_, val) in params {
            guard let s = val as? String else { continue }
            let trimmed = s.trimmingCharacters(in: .whitespaces)
            guard trimmed.count >= 3 && trimmed.count <= 64 else { continue }
            if let destId = findClusterIdLocked(trimmed), destId != curId {
                recordAvaLinkLocked(curId, destId)
                if isBrecilienLocked(destId) { brecilienZones.insert(curId) }
                return zonesById[destId]?.name ?? destId
            }
        }
        return nil
    }

    public func markBrecilienPortalInCurrentZone() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard !currentClusterId.isEmpty else { return false }
        let inserted = brecilienZones.insert(currentClusterId).inserted
        if zonesById["5000"] != nil { recordAvaLinkLocked(currentClusterId, "5000") }
        return inserted
    }

    public func clearAvaLinks() {
        lock.lock()
        avaLinks.removeAll()
        brecilienZones.removeAll()
        persistLinksLocked()
        lock.unlock()
    }

    private func recordAvaLinkLocked(_ a: String, _ b: String) {
        guard !a.isEmpty, !b.isEmpty, a != b else { return }
        let key = a < b ? "\(a)|\(b)" : "\(b)|\(a)"
        let now = nowMs()
        avaLinks[key] = AvaLink(fromId: a, toId: b, discoveredAtMs: now, expiresAtMs: now + defaultTtlMs)
        pruneExpiredLocked()
        persistLinksLocked()
    }

    private func pruneExpiredLocked() {
        let now = nowMs()
        avaLinks = avaLinks.filter { $0.value.expiresAtMs > now }
    }

    private func loadPersistedLinksLocked() {
        guard let data = SharedStore.defaults.data(forKey: keyAvaLinks),
              let arr = try? JSONDecoder().decode([AvaLink].self, from: data) else { return }
        let now = nowMs()
        for link in arr where link.expiresAtMs > now {
            let key = link.fromId < link.toId ? "\(link.fromId)|\(link.toId)" : "\(link.toId)|\(link.fromId)"
            avaLinks[key] = link
        }
    }

    private func persistLinksLocked() {
        let arr = Array(avaLinks.values)
        if let data = try? JSONEncoder().encode(arr) {
            SharedStore.defaults.set(data, forKey: keyAvaLinks)
        }
    }

    public func zoneBadge(_ type: String) -> String {
        switch type {
        case "HO": return "🏠"
        case "CITY": return "🏙️"
        case "PORTAL": return "🌀"
        case "REST": return "🏕️"
        case "DEN": return "🏴"
        case "BLUE": return "🔵"
        case "YELLOW": return "🟡"
        case "RED": return "🔴"
        case "BLACK": return "⚫"
        case "AVA": return "🟣"
        case "STATIC": return "⚔️"
        default: return "🗺️"
        }
    }

    private func safetyPriorityLocked(_ node: ZoneNode) -> Int {
        if hideoutZones.contains(node.id) { return 0 }
        switch node.type {
        case "CITY": return 1
        case "PORTAL": return 2
        case "REST": return 3
        case "DEN": return 4
        case "BLUE": return 5
        case "YELLOW": return 6
        case "AVA": return 7
        case "RED": return 8
        case "BLACK": return 9
        case "STATIC": return 98
        default: return 99
        }
    }

    private func resIcon(_ r: String) -> String {
        switch r {
        case "Ore": return "⛏️"
        case "Wood": return "🪵"
        case "Fiber": return "🌿"
        case "Hide": return "🦊"
        case "Stone": return "🪨"
        default: return "📦"
        }
    }

    private func formatGatherSpots(_ spots: [GatherSpot]) -> String {
        if spots.isEmpty { return "Không có bãi tài nguyên" }
        let large = spots.filter { $0.isLarge }.map { "\(resIcon($0.resource))\($0.resource)" }.joined(separator: " ")
        let small = spots.filter { !$0.isLarge }.map { "\(resIcon($0.resource))\($0.resource)" }.joined(separator: " ")
        if !large.isEmpty && !small.isEmpty { return "Lớn: \(large) | Nhỏ: \(small)" }
        if !large.isEmpty { return "Lớn: \(large)" }
        return "Nhỏ: \(small)"
    }

    private func formatCompactTag(_ node: ZoneNode) -> String {
        guard node.type == "AVA" else { return node.tier }
        var parts = [String]()
        if !node.tier.isEmpty { parts.append(node.tier) }
        var chests = ""
        if node.greenChests > 0 { chests += "🟢\(node.greenChests)" }
        if node.blueChests > 0 { chests += "🔵\(node.blueChests)" }
        if node.goldChests > 0 { chests += "🟡\(node.goldChests)" }
        if !chests.isEmpty { parts.append(chests) }
        if !node.gatherSpots.isEmpty {
            parts.append(node.gatherSpots.map { "\(resIcon($0.resource))\($0.isLarge ? "L" : "N")" }.joined())
        }
        return parts.joined(separator: " ")
    }

    private func hopCost(_ type: String, viaAva: Bool) -> Int {
        if viaAva { return 2 }
        switch type {
        case "CITY", "PORTAL", "REST", "DEN", "BLUE", "YELLOW": return 1
        case "AVA": return 2
        case "RED": return 3
        case "BLACK": return 4
        default: return 99
        }
    }

    private func findShortestPathLocked(startId: String, isGoal: (ZoneNode) -> Bool) -> SafeRoute? {
        guard let startNode = zonesById[startId] else { return nil }
        if isGoal(startNode) {
            return SafeRoute(label: "🛡️ Đang ở vùng an toàn", destinationName: startNode.name, hops: 0, steps: [RouteStep(zoneId: startNode.id, zoneName: startNode.name, zoneType: startNode.type, viaAvaPortal: false)])
        }

        var avaAdj = [String: [String]]()
        for link in avaLinks.values {
            avaAdj[link.fromId, default: []].append(link.toId)
            avaAdj[link.toId, default: []].append(link.fromId)
        }

        var dist = [String: Int]()
        var parent = [String: (String, Bool)]()
        var queue = [(id: String, cost: Int, hops: Int)]()
        dist[startId] = 0
        queue.append((startId, 0, 0))

        var goalId: String? = nil
        while !queue.isEmpty {
            queue.sort { $0.cost != $1.cost ? $0.cost < $1.cost : $0.hops < $1.hops }
            let cur = queue.removeFirst()
            if cur.cost > (dist[cur.id] ?? Int.max) || cur.hops > 12 { continue }
            guard let curNode = zonesById[cur.id] else { continue }
            if cur.id != startId && isGoal(curNode) {
                goalId = cur.id
                break
            }

            var allStatic = curNode.staticNeighbors
            if let denId = denByParent[cur.id] { allStatic.append(denId) }
            for nextId in allStatic {
                guard let nextNode = zonesById[nextId], nextNode.type != "STATIC", nextNode.type != "OTHER" else { continue }
                let nc = cur.cost + hopCost(nextNode.type, viaAva: false)
                if nc < (dist[nextId] ?? Int.max) {
                    dist[nextId] = nc
                    parent[nextId] = (cur.id, false)
                    queue.append((nextId, nc, cur.hops + 1))
                }
            }
            for nextId in (avaAdj[cur.id] ?? []) {
                guard let nextNode = zonesById[nextId], nextNode.type != "STATIC", nextNode.type != "OTHER" else { continue }
                let nc = cur.cost + hopCost(nextNode.type, viaAva: true)
                if nc < (dist[nextId] ?? Int.max) {
                    dist[nextId] = nc
                    parent[nextId] = (cur.id, true)
                    queue.append((nextId, nc, cur.hops + 1))
                }
            }
        }

        guard let found = goalId, let destNode = zonesById[found] else { return nil }
        var steps = [RouteStep]()
        var cursor: String? = found
        while let c = cursor, let node = zonesById[c] {
            let pInfo = parent[c]
            steps.append(RouteStep(zoneId: node.id, zoneName: node.name, zoneType: node.type, viaAvaPortal: pInfo?.1 == true))
            cursor = pInfo?.0
        }
        steps.reverse()
        return SafeRoute(label: "🛡️ Tuyến đường an toàn", destinationName: destNode.name, hops: max(0, steps.count - 1), steps: steps)
    }

    public func buildMapSummaryText() -> String {
        lock.lock()
        defer { lock.unlock() }
        pruneExpiredLocked()

        let curId = currentClusterId
        let curNode = zonesById[curId]
        let curName = curNode?.name ?? currentZoneName
        let curType = curNode?.type ?? currentZoneType
        let badge = zoneBadge(curType)
        let tierStr = (curNode?.tier.isEmpty == false) ? " [\(curNode!.tier)]" : ""

        var lines = [String]()
        lines.append("📍 Hiện tại: \(badge) \(curName)\(tierStr)")
        lines.append("🟣 Cổng Ava đã nối hôm nay: \(avaLinks.count)")

        let nowForObj = nowMs()
        zoneObjectives = zoneObjectives.filter {
            (nowForObj - $0.value.updatedAtMs <= 12 * 60_000) &&
            !($0.value.unlockAtMs > 0 && nowForObj - $0.value.unlockAtMs > 10 * 60_000)
        }
        let objs = zoneObjectives.values.sorted {
            let a = $0.unlockAtMs > nowForObj ? $0.unlockAtMs : Int64.max
            let b = $1.unlockAtMs > nowForObj ? $1.unlockAtMs : Int64.max
            return a != b ? a < b : $0.updatedAtMs > $1.updatedAtMs
        }
        if !objs.isEmpty {
            lines.append("")
            lines.append("⚡ SỰ KIỆN TRONG MAP NÀY (\(objs.count)):")
            for o in objs.prefix(20) {
                let timeStr: String
                if o.unlockAtMs > nowForObj {
                    let remSec = (o.unlockAtMs - nowForObj) / 1000
                    timeStr = String(format: "mở sau %02d:%02d", remSec / 60, remSec % 60)
                } else {
                    timeStr = "Đang mở"
                }
                lines.append("  \(o.icon) \(o.title) — \(timeStr)")
            }
        }

        guard let node = curNode else {
            lines.append("👉 Di chuyển qua 1 map bất kỳ để tự nhận diện & gợi ý đường thoát an toàn.")
            return lines.joined(separator: "\n")
        }

        if node.type == "AVA" {
            let hasBrec = brecilienZones.contains(curId) || avaLinks.values.contains { ($0.fromId == curId && isBrecilienLocked($0.toId)) || ($0.toId == curId && isBrecilienLocked($0.fromId)) }
            lines.append("")
            lines.append("🟣 THÔNG TIN AVA ROAD (\(node.tier.isEmpty ? "Ava" : node.tier)):")
            lines.append("  📦 Rương: 🟢Green \(node.greenChests) · 🔵Blue \(node.blueChests) · 🟡Gold \(node.goldChests)")
            lines.append("  ⛏️ Gather: \(formatGatherSpots(node.gatherSpots))")
            lines.append("  🌀 Cổng Brecilien: \(hasBrec ? "✅ CÓ cổng về Brecilien" : "❌ Chưa thấy trong map")")
        }

        var candidates = [SafeRoute]()
        if !hideoutZones.isEmpty, let hoR = findShortestPathLocked(startId: curId, isGoal: { hideoutZones.contains($0.id) }) {
            candidates.append(SafeRoute(label: "🏠 Về HO gần nhất", destinationName: hoR.destinationName, hops: hoR.hops, steps: hoR.steps))
        }
        if let denR = findShortestPathLocked(startId: curId, isGoal: { $0.type == "DEN" }) {
            candidates.append(SafeRoute(label: "🏴 Về Den gần nhất", destinationName: denR.destinationName, hops: denR.hops, steps: denR.steps))
        }
        if let restR = findShortestPathLocked(startId: curId, isGoal: { $0.type == "REST" }) {
            candidates.append(SafeRoute(label: "🏕️ Về Rest gần nhất", destinationName: restR.destinationName, hops: restR.hops, steps: restR.steps))
        }
        if let cityR = findShortestPathLocked(startId: curId, isGoal: { $0.type == "PORTAL" || $0.type == "CITY" }) {
            let isPortal = zonesById[cityR.steps.last?.zoneId ?? ""]?.type == "PORTAL"
            candidates.append(SafeRoute(label: isPortal ? "🌀 Về Portal gần nhất" : "🏙️ Về City gần nhất", destinationName: cityR.destinationName, hops: cityR.hops, steps: cityR.steps))
        }
        if let safeR = findShortestPathLocked(startId: curId, isGoal: { $0.type == "BLUE" || $0.type == "YELLOW" }) {
            candidates.append(SafeRoute(label: "🛡️ Về vùng Xanh / Vàng", destinationName: safeR.destinationName, hops: safeR.hops, steps: safeR.steps))
        }
        candidates.sort { $0.hops != $1.hops ? $0.hops < $1.hops : $0.steps.count < $1.steps.count }
        var seenDest = Set<String>()
        let routes = candidates.filter { seenDest.insert($0.destinationName).inserted }.prefix(3)
        if !routes.isEmpty {
            lines.append("")
            lines.append("🛡️ TUYẾN ĐƯỜNG AN TOÀN NHẤT:")
            for r in routes {
                let hopText = r.hops == 0 ? "đang an toàn" : "\(r.hops) map"
                lines.append("\(r.label) (\(hopText)):")
                let chain = r.steps.map { "\($0.viaAvaPortal ? "🟣" : zoneBadge($0.zoneType))\($0.zoneName)" }.joined(separator: " → ")
                lines.append("  \(chain)")
            }
        }

        let now = nowMs()
        let directAva = avaLinks.values.compactMap { link -> (ZoneNode, AvaLink)? in
            let otherId = link.fromId == curId ? link.toId : (link.toId == curId ? link.fromId : "")
            guard !otherId.isEmpty, let other = zonesById[otherId] else { return nil }
            return (other, link)
        }.sorted { $0.1.discoveredAtMs > $1.1.discoveredAtMs }

        if !directAva.isEmpty {
            lines.append("")
            lines.append("🟣 Cổng Ava nối với map này:")
            for (other, link) in directAva {
                let remMin = max(1, (link.expiresAtMs - now) / 60000)
                let tag = formatCompactTag(other)
                let tagStr = tag.isEmpty ? "" : " [\(tag)]"
                lines.append("  ↔ \(zoneBadge(other.type)) \(other.name)\(tagStr) (~\(remMin / 60)h\(remMin % 60)p)")
            }
        }

        var neighborIds = node.staticNeighbors
        if let denId = denByParent[curId], !neighborIds.contains(denId) { neighborIds.append(denId) }
        let sortedNeighbors = neighborIds.compactMap { zonesById[$0] }.sorted { safetyPriorityLocked($0) < safetyPriorityLocked($1) }
        if !sortedNeighbors.isEmpty {
            var ow = [String]()
            var statics = [String]()
            for n in sortedNeighbors {
                if n.type == "STATIC" {
                    let t = n.tier.isEmpty ? "" : " (\(n.tier))"
                    statics.append("Static: \(n.name)\(t)")
                } else if n.type != "OTHER" {
                    let b = hideoutZones.contains(n.id) ? "🏠" : zoneBadge(n.type)
                    ow.append("\(b)\(n.name)")
                }
            }
            if !ow.isEmpty {
                lines.append("")
                lines.append("🚪 Lối ra (xếp theo độ an toàn): \(ow.prefix(6).joined(separator: ", "))")
            }
            if !statics.isEmpty {
                lines.append("⚔️ \(statics.joined(separator: " · "))")
            }
        }

        return lines.joined(separator: "\n")
    }
}
