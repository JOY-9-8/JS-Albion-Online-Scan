import Foundation

public struct MarketPriceUpdate {
    public let itemId: String
    public let city: String
    public let sellPriceMin: Int64
    public let buyPriceMax: Int64
}

/// Bộ theo dõi phiên chơi trực tiếp đầy đủ 7 tab cho iOS:
/// Chợ · Gather & Câu cá · Loot (Tôi & Người khác) · Chest (Loại & Phẩm chất) · Fame/Silver · DPS · Map (Open World & Ava Road)
public final class SessionTracker {
    public static let shared = SessionTracker()

    private struct DiscoveredItem {
        let itemIndex: Int
        let quantity: Int
        let estMarketValue: Int64
    }

    private struct LootContainer {
        let objectId: Int64
        var slots: [Int64]
    }

    private struct GatherStats {
        let uniqueName: String
        let displayName: String
        var quantity: Int64
    }

    private struct CombatStats {
        let id: Int64
        var name: String
        var isParty: Bool
        var damage: Int64
        var healing: Int64
    }

    private let lock = NSLock()
    private let serverUrl = "https://joy-6apy.onrender.com/api/albion-prices"
    private let checkBotUrl = "https://joy-6apy.onrender.com/api/albion-check"
    private let apiKey = "0634278"

    private let clusterToCity: [String: String] = [
        "0007": "Thetford", "7": "Thetford", "0301": "Thetford",
        "1002": "Lymhurst", "1301": "Lymhurst",
        "2004": "Bridgewatch", "2301": "Bridgewatch",
        "3003": "Black Market", "3005": "Caerleon",
        "3008": "Martlock", "3301": "Martlock",
        "4002": "Fort Sterling", "4301": "Fort Sterling",
        "5003": "Brecilien", "5000": "Brecilien"
    ]

    private var isRunning = false
    private var currentCity = "Đang nhận diện..."
    private var packetsScanned: Int64 = 0
    private var pricesCaptured: Int64 = 0
    private var pricesUploaded: Int64 = 0
    private var lastSyncText = "Chưa gửi"
    private var lastLog = "Sẵn sàng quét dữ liệu Albion Online."

    private var sessionStartMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    private var combatStartMs: Int64 = 0
    private var activeCombatMs: Int64 = 0
    private var lastCombatEventMs: Int64 = 0
    private var currentFarmRun: FarmRunSnapshot? = nil
    private var farmRunHistory: [FarmRunSnapshot] = []
    private var quickCheckAlert: QuickCheckAlertSnapshot? = nil
    private var lastQuickCheckCreatedAtMs: Int64 = 0
    private var lastKnownSilver: Int64 = -1
    private var selfObjectId: Int64 = -1
    private var selfName: String = ""
    private var selfGuild: String = ""
    private var selfAlliance: String = ""
    private var checkBotEnabled: Bool = false
    private var selfPosX: Double = 0
    private var selfPosY: Double = 0
    private var hasSelfPos: Bool = false
    private var checkBotSentMs: [String: Int64] = [:]
    private var selfInventoryGuid: String = ""
    private var lastGatherActionMs: Int64 = 0
    private var lastFishingFinishedMs: Int64 = 0

    private var redFame: Int64 = 0
    private var yellowFame: Int64 = 0
    private var gatherFame: Int64 = 0
    private var gatherCount: Int64 = 0
    private var silverGained: Int64 = 0

    private var chestGreen: Int64 = 0
    private var chestBlue: Int64 = 0
    private var chestPurple: Int64 = 0
    private var chestGold: Int64 = 0

    private var gatherItems: [String: GatherStats] = [:]
    private var lootLog: [LootEntrySnapshot] = []
    private var chestLog: [ChestEntrySnapshot] = []
    private var chestByObjectId: [Int64: ChestEntrySnapshot] = [:]
    private var discoveredItems: [Int64: DiscoveredItem] = [:]
    private var lootBodies: [Int64: String] = [:]
    private var itemContainers: [String: LootContainer] = [:]
    private var lootContainerItems: [Int64: String] = [:]
    private var lootContainerObjIds: [Int64: Int64] = [:]
    private var chestLeftRangeMs: [Int64: Int64] = [:]
    private var chestItemsByObjId: [Int64: [String: (String, Int)]] = [:]
    private var lastOpenedChestId: Int64 = 0
    private var lastOpenedChestMs: Int64 = 0
    private var recentSelfLootDedup: [String: Int64] = [:]

    private var playerNames: [Int64: String] = [:]
    private var playerGuids: [Int64: String] = [:]
    private var playerProfilesByGuid: [String: (name: String, guild: String, alliance: String)] = [:]
    private var playerEquipByGuid: [String: [String]] = [:]
    private var playerSpellsByGuid: [String: [String]] = [:]
    private var playerIpByGuid: [String: Int] = [:]
    private var checkLog: [CheckEntrySnapshot] = []
    private var checkLeftRangeMs: [String: Int64] = [:]
    private var checkInspectEstByGuid: [String: Int64] = [:]
    private var partyGuids: Set<String> = []
    private var partyNames: Set<String> = []
    private var combatStats: [Int64: CombatStats] = [:]

    private var pendingPrices: [String: MarketPriceUpdate] = [:]
    private var lastSnapshotSaveMs: Int64 = 0
    private var uploadTimer: DispatchSourceTimer?

    private init() {}

    private func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000.0) }

    private func timeNowText() -> String {
        let df = DateFormatter()
        df.dateFormat = "HH:mm:ss"
        return df.string(from: Date())
    }

    public func start() {
        DailyStatsRepository.shared.initSync()
        ItemRepository.shared.initAsync()
        MapRepository.shared.initAsync()

        lock.lock()
        isRunning = true
        lastLog = "🟢 Đang quét gói tin Albion Online (UDP 5055–5058)..."
        saveSnapshotLocked(force: true)
        lock.unlock()

        let timer = DispatchSource.makeTimerSource(queue: DispatchQueue.global(qos: .utility))
        timer.schedule(deadline: .now() + 3, repeating: 3)
        timer.setEventHandler { [weak self] in
            self?.flushMarketPrices()
            self?.pollRecentQuickChecks()
            self?.forcePublishSnapshot()
        }
        timer.resume()
        uploadTimer = timer
    }

    public func stop() {
        uploadTimer?.cancel()
        uploadTimer = nil
        flushMarketPrices()

        lock.lock()
        isRunning = false
        lastLog = "🔴 Đã dừng quét dữ liệu."
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    public func toggleCheckBot() -> Bool {
        lock.lock()
        checkBotEnabled.toggle()
        let state = checkBotEnabled
        lastLog = state ? "🤖 Bot Check Discord: BẬT" : "🤖 Bot Check Discord: TẮT"
        saveSnapshotLocked(force: true)
        lock.unlock()
        return state
    }

    public func resetSession() {
        lock.lock()
        let now = nowMs()
        let elapsedMin = max(0, (now - sessionStartMs) / 60000)
        var gProfit: Int64 = 0
        for item in gatherItems.values {
            gProfit += ItemRepository.shared.getCachedPrice(item.uniqueName) * item.quantity
        }
        var totalChestProfit: Int64 = 0
        for ch in chestLog where ch.quality != "PENDING" {
            totalChestProfit += computeChestProfitLocked(ch.objectId)
        }
        let hasData = gatherCount > 0 || redFame > 0 || yellowFame > 0 || silverGained > 0 || !lootLog.isEmpty || (chestGreen + chestBlue + chestPurple + chestGold) > 0 || !combatStats.isEmpty
        if hasData {
            let df = DateFormatter()
            df.dateFormat = "yyyy-MM-dd HH:mm:ss"
            let summary = """
            🕒 [\(df.string(from: Date()))] KẾT THÚC PHIÊN (\(elapsedMin)p · \(MapRepository.shared.currentZoneName))
            ⛏️ Gather: \(gatherCount) · Fame Gather: \(gatherFame) · Profit: \(gProfit) Silver
            📦 Rương: 🟢\(chestGreen) 🔵\(chestBlue) 🟣\(chestPurple) 🟡\(chestGold) · Tổng Profit Rương: \(totalChestProfit) Silver
            ⭐ Fame Đỏ: \(redFame) · Fame Vàng: \(yellowFame) · 💰 Silver: \(silverGained) · 🎒 Loot: \(lootLog.count) dòng
            """
            var logs = (UserDefaults.standard.stringArray(forKey: "js_albion_session_logs_v1")) ?? []
            logs.insert(summary, at: 0)
            if logs.count > 50 { logs = Array(logs.prefix(50)) }
            UserDefaults.standard.set(logs, forKey: "js_albion_session_logs_v1")
        }

        sessionStartMs = now
        combatStartMs = 0
        activeCombatMs = 0
        lastCombatEventMs = 0
        currentFarmRun = nil
        farmRunHistory.removeAll()
        redFame = 0
        yellowFame = 0
        gatherFame = 0
        gatherCount = 0
        silverGained = 0
        chestGreen = 0
        chestBlue = 0
        chestPurple = 0
        chestGold = 0
        gatherItems.removeAll()
        lootLog.removeAll()
        chestLog.removeAll()
        chestByObjectId.removeAll()
        chestLeftRangeMs.removeAll()
        chestItemsByObjId.removeAll()
        checkLog.removeAll()
        checkLeftRangeMs.removeAll()
        checkInspectEstByGuid.removeAll()
        lastOpenedChestId = 0
        lastOpenedChestMs = 0
        combatStats.removeAll()
        lastLog = "💾 Đã lưu log phiên trước khi làm mới!"
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    public func incrementPackets() {
        lock.lock()
        packetsScanned += 1
        if packetsScanned % 20 == 0 {
            saveSnapshotLocked(force: false)
        }
        lock.unlock()
    }

    public func enqueueMarketPrice(_ update: MarketPriceUpdate) {
        lock.lock()
        pricesCaptured += 1
        let key = "\(update.itemId)|\(update.city)"
        pendingPrices[key] = update
        lock.unlock()
    }

    public func resolveCityFromCluster(_ raw: String?) -> String? {
        let clean = (raw ?? "").trimmingCharacters(in: .whitespaces)
        guard !clean.isEmpty else { return nil }
        let base = clean.split(separator: "@").first.map(String.init) ?? clean
        let prefix = base.split(separator: "-").first.map(String.init) ?? base
        if let city = clusterToCity[prefix] { return city }
        let lower = clean.lowercased()
        if lower.contains("blackmarket") || lower.contains("black market") { return "Black Market" }
        if lower.contains("bridgewatch") { return "Bridgewatch" }
        if lower.contains("fortsterling") || lower.contains("fort sterling") { return "Fort Sterling" }
        if lower.contains("lymhurst") { return "Lymhurst" }
        if lower.contains("martlock") { return "Martlock" }
        if lower.contains("thetford") { return "Thetford" }
        if lower.contains("caerleon") { return "Caerleon" }
        if lower.contains("brecilien") { return "Brecilien" }
        return nil
    }

    public func handleDecodedMessage(_ msg: Protocol18Decoder.DecodedMessage) {
        let p = msg.params
        if msg.msgType == 2 {
            let opCode = intVal(p[253]) ?? msg.code
            if opCode == 22 {
                handleSelfMoveRequest(p)
            } else if opCode == 30 {
                handleInventoryMoveItemRequest(p)
            } else if opCode >= 140 && opCode <= 152 {
                handleInspectRequest(p)
            }
            return
        }
        if msg.msgType == 3 {
            let opCode = intVal(p[253]) ?? msg.code
            switch opCode {
            case 2: handleJoinResponse(p)
            case 41: handleChangeClusterResponse(p)
            case 81: handleAuctionResponse(p, isRequest: false)
            case 82: handleAuctionResponse(p, isRequest: true)
            case 143: handleInspectEquipmentResponse(p)
            default:
                let g0 = hexStr(p[0])
                if g0.count == 32 && ((opCode >= 140 && opCode <= 152) || extractIntArray(p[1]).count >= 8) {
                    handleInspectEquipmentResponse(p)
                }
            }
            return
        }
        if msg.msgType == 4 {
            let evCode = intVal(p[252]) ?? msg.code
            switch evCode {
            case 1: handleLeave(p)
            case 6: handleHealthUpdate(p)
            case 26: handleInventoryPutItem(p)
            case 29: handleNewCharacter(p)
            case 30, 32: handleDiscoveredItem(p)
            case 61: handleHarvestFinished(p)
            case 81: handleUpdateMoney(p)
            case 82: handleUpdateFame(p)
            case 84: handleUpdateReSpecPoints(p)
            case 90: handleCharacterEquipmentChanged(p)
            case 98: handleNewLoot(p)
            case 99: handleAttachItemContainer(p)
            case 100: handleDetachItemContainer(p)
            case 111, 131: handlePublicVortex(p)
            case 132, 133: handlePublicVortexClaimed(p)
            case 117, 135, 392: handleNewLootChest(p)
            case 230: handlePartyJoined(p)
            case 232: handlePartyPlayerJoined(p)
            case 278: handleGrabbedLoot(p)
            case 284: handleLocalTreasures(p, replaceSnapshot: true)
            case 395, 447: handleLocalTreasures(p, replaceSnapshot: false)
            case 357: handleFishingFinished(p)
            case 393: handleUpdateLootChest(p)
            case 394: handleLootChestOpened(p)
            case 448, 524: handleTunnelExit(p)
            case 486, 487: handlePublicCore(p)
            case 528: handleBrecilienPortal()
            default: break
            }
        }
    }

    private func intVal(_ any: Any?) -> Int? {
        if let n = any as? Int { return n }
        if let n = any as? Int64 { return Int(n) }
        if let n = any as? NSNumber { return n.intValue }
        return nil
    }

    private func int64Val(_ any: Any?) -> Int64? {
        if let n = any as? Int64 { return n }
        if let n = any as? Int { return Int64(n) }
        if let n = any as? NSNumber { return n.int64Value }
        return nil
    }

    private func doubleVal(_ any: Any?) -> Double? {
        if let n = any as? Double { return n }
        if let n = any as? Float { return Double(n) }
        if let n = any as? NSNumber { return n.doubleValue }
        return nil
    }

    private func hexStr(_ any: Any?) -> String {
        guard let data = any as? Data, !data.isEmpty else { return "" }
        return data.map { String(format: "%02x", $0) }.joined()
    }

    private func isPartyMemberLocked(id: Int64, name: String) -> Bool {
        if id == selfObjectId && selfObjectId > 0 { return true }
        if !name.isEmpty && name == selfName { return true }
        if !name.isEmpty && partyNames.contains(name) { return true }
        if let guid = playerGuids[id], !guid.isEmpty, partyGuids.contains(guid) { return true }
        return false
    }

    private func recordGatheredLocked(itemIndex: Int, quantity: Int64) {
        guard itemIndex > 0, quantity > 0 else { return }
        let entry = ItemRepository.shared.getEntry(itemIndex)
        let uid = entry?.uniqueName ?? "ITEM_\(itemIndex)"
        let displayName = ItemRepository.shared.getDisplayName(itemIndex)

        lastGatherActionMs = nowMs()
        gatherCount += quantity
        var cur = gatherItems[uid] ?? GatherStats(uniqueName: uid, displayName: displayName, quantity: 0)
        cur.quantity += quantity
        gatherItems[uid] = cur

        let cachedUnit = ItemRepository.shared.getCachedPrice(uid)
        DailyStatsRepository.shared.addGather(qty: quantity, estProfit: cachedUnit * quantity)

        if let e = entry {
            ItemRepository.shared.fetchEstimatedPriceAsync(e.uniqueName) { [weak self] in
                if cachedUnit == 0 {
                    let fetched = ItemRepository.shared.getCachedPrice(e.uniqueName)
                    if fetched > 0 {
                        DailyStatsRepository.shared.addGather(qty: 0, estProfit: fetched * quantity)
                    }
                }
                self?.forcePublishSnapshot()
            }
        }
        saveSnapshotLocked(force: false)
    }

    private func handleHarvestFinished(_ p: [Int: Any]) {
        guard let userId = int64Val(p[0]), let itemId = intVal(p[4]) else { return }
        lock.lock()
        if selfObjectId > 0 && userId != selfObjectId {
            lock.unlock()
            return
        }
        let total = max(1, (int64Val(p[5]) ?? 0) + (int64Val(p[6]) ?? 0) + (int64Val(p[7]) ?? 0))
        recordGatheredLocked(itemIndex: itemId, quantity: total)
        lock.unlock()
    }

    private func handleFishingFinished(_ p: [Int: Any]) {
        if let ok = p[1] as? Bool, !ok { return }
        lock.lock()
        let now = nowMs()
        lastFishingFinishedMs = now
        lastGatherActionMs = now
        if let fishId = intVal(p[2]) ?? intVal(p[3]), fishId > 0, ItemRepository.shared.getEntry(fishId) != nil {
            recordGatheredLocked(itemIndex: fishId, quantity: 1)
        }
        lock.unlock()
    }

    private func handleInventoryPutItem(_ p: [Int: Any]) {
        let objId = int64Val(p[0]) ?? 0
        let targetGuid = hexStr(p[2])
        lock.lock()
        if !targetGuid.isEmpty && selfInventoryGuid.isEmpty { selfInventoryGuid = targetGuid }
        if objId > 0, let source = lootContainerItems.removeValue(forKey: objId), let item = discoveredItems[objId] {
            let cObjId = lootContainerObjIds.removeValue(forKey: objId)
            let uid = ItemRepository.shared.getUniqueName(item.itemIndex) ?? ""
            let name = ItemRepository.shared.getDisplayName(item.itemIndex)
            recordChestItemLocked(containerObjId: cObjId, dedupKey: "obj_\(objId)", uniqueName: uid, qty: item.quantity)
            addLootEntryLocked(looter: selfName.isEmpty ? "Tôi" : selfName, itemName: name, uniqueName: uid, quantity: item.quantity, source: source, isSelf: true)
        }
        if nowMs() - lastFishingFinishedMs <= 4000,
           let itemId = intVal(p[1]) ?? intVal(p[2]),
           let uid = ItemRepository.shared.getUniqueName(itemId),
           (uid.contains("_FISH_") || uid.contains("_SEAWEED")) {
            let qty = min(20, max(1, int64Val(p[2]) ?? int64Val(p[3]) ?? 1))
            recordGatheredLocked(itemIndex: itemId, quantity: qty)
        }
        lock.unlock()
    }

    private func handleJoinResponse(_ p: [Int: Any]) {
        lock.lock()
        let userId = int64Val(p[0])
        let guidHex = hexStr(p[1])
        let username = (p[2] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        if let uid = userId, !username.isEmpty {
            selfObjectId = uid
            selfName = username
            playerNames[uid] = username
            if !guidHex.isEmpty {
                playerGuids[uid] = guidHex
                partyGuids.insert(guidHex)
            }
            partyNames.insert(username)
        }
        let mapIndex = p[8].map { "\($0)" }
        let zone = MapRepository.shared.onEnteredCluster(mapIndex)
        if let city = resolveCityFromCluster(mapIndex) {
            currentCity = city
            lastLog = "Tự động nhận diện: \(city)"
        } else if let z = zone {
            lastLog = "📍 Map: \(z.name)"
        }
        if let rawSilver = int64Val(p[33]), rawSilver > 0 {
            lastKnownSilver = rawSilver / 10000
        }
        if let g = (p[58] as? String)?.trimmingCharacters(in: .whitespaces), !g.isEmpty {
            selfGuild = g
        }
        if let a = (p[79] as? String)?.trimmingCharacters(in: .whitespaces), !a.isEmpty {
            selfAlliance = a
        }
        if let pos = extractPos(p[9]) {
            selfPosX = pos.0
            selfPosY = pos.1
            hasSelfPos = true
        }
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    private func handleSelfMoveRequest(_ p: [Int: Any]) {
        guard let pos = extractPos(p[1]) else { return }
        lock.lock()
        selfPosX = pos.0
        selfPosY = pos.1
        hasSelfPos = true
        lock.unlock()
    }

    private func extractPos(_ raw: Any?) -> (Double, Double)? {
        if let arr = raw as? [Any], arr.count >= 2, let x = doubleVal(arr[0]), let y = doubleVal(arr[1]) {
            return (x, y)
        }
        if let fa = raw as? [Float], fa.count >= 2 { return (Double(fa[0]), Double(fa[1])) }
        if let da = raw as? [Double], da.count >= 2 { return (da[0], da[1]) }
        return nil
    }

    private func currentCompassDirectionLocked() -> String {
        guard hasSelfPos else { return "" }
        let east = selfPosX + selfPosY
        let north = selfPosY - selfPosX
        if hypot(east, north) < 55.0 { return "Giữa map" }
        var deg = atan2(north, east) * 180.0 / Double.pi
        if deg < 0 { deg += 360.0 }
        if deg < 22.5 || deg >= 337.5 { return "E" }
        if deg < 67.5 { return "NE" }
        if deg < 112.5 { return "N" }
        if deg < 157.5 { return "NW" }
        if deg < 202.5 { return "W" }
        if deg < 247.5 { return "SW" }
        if deg < 292.5 { return "S" }
        return "SE"
    }

    private func handleChangeClusterResponse(_ p: [Int: Any]) {
        lock.lock()
        hasSelfPos = false
        let now = nowMs()
        for c in checkLog where checkLeftRangeMs[c.guid] == nil {
            checkLeftRangeMs[c.guid] = now
        }
        playerNames.removeAll()
        playerGuids.removeAll()
        lootBodies.removeAll()
        itemContainers.removeAll()
        lootContainerItems.removeAll()
        chestByObjectId.removeAll()
        if discoveredItems.count > 500 { discoveredItems.removeAll() }
        if selfObjectId > 0 && !selfName.isEmpty { playerNames[selfObjectId] = selfName }

        let clusterRaw = p[0].map { "\($0)" }
        let zone = MapRepository.shared.onEnteredCluster(clusterRaw)
        updateFarmRunOnClusterLocked(clusterRaw: clusterRaw, zone: zone)
        if let city = resolveCityFromCluster(clusterRaw) {
            currentCity = city
            lastLog = "Đã di chuyển tới: \(city)"
        } else if let z = zone {
            lastLog = "📍 Đang ở: \(z.name)"
        }
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    private func finalizeCurrentFarmRunLocked(_ now: Int64) {
        guard var run = currentFarmRun else { return }
        run.exitedAtMs = now
        if run.fame > 0 || run.silver > 0 || run.chestCount > 0 || run.lootCount > 0 {
            farmRunHistory.insert(run, at: 0)
            if farmRunHistory.count > 20 { farmRunHistory.removeLast() }
        }
        currentFarmRun = nil
    }

    private func updateFarmRunOnClusterLocked(clusterRaw: String?, zone: MapRepository.ZoneNode?) {
        let now = nowMs()
        let rUpper = (clusterRaw ?? "").uppercased()
        let zType = zone?.type ?? MapRepository.shared.currentZoneType
        var runType = ""
        if rUpper.contains("MIST") { runType = "Mists" }
        else if rUpper.contains("CORRUPTED") { runType = "Corrupted" }
        else if rUpper.contains("HELLGATE") { runType = "Hellgate" }
        else if rUpper.contains("EXPEDITION") { runType = "Expedition" }
        else if rUpper.contains("DUNGEON") { runType = "Dungeon" }
        else if zType == "AVA" { runType = "Ava Road" }
        else if zType == "STATIC" { runType = "Static" }

        if !runType.isEmpty {
            let cName = zone?.name ?? (MapRepository.shared.currentZoneName.isEmpty ? runType : MapRepository.shared.currentZoneName)
            if let cur = currentFarmRun, cur.clusterName == cName && cur.zoneType == runType { return }
            finalizeCurrentFarmRunLocked(now)
            currentFarmRun = FarmRunSnapshot(
                clusterName: cName,
                zoneType: runType,
                timeText: timeNowText(),
                enteredAtMs: now,
                exitedAtMs: now,
                fame: 0,
                silver: 0,
                chestCount: 0,
                lootCount: 0
            )
        } else {
            finalizeCurrentFarmRunLocked(now)
        }
    }

    private func handleTunnelExit(_ p: [Int: Any]) {
        if let dest = MapRepository.shared.onSawTunnelExit(p) {
            lock.lock()
            lastLog = "🟣 Nối cổng Ava: \(MapRepository.shared.currentZoneName) ↔ \(dest)"
            saveSnapshotLocked(force: true)
            lock.unlock()
        }
    }

    private func handleBrecilienPortal() {
        if MapRepository.shared.markBrecilienPortalInCurrentZone() {
            lock.lock()
            lastLog = "🌀 Phát hiện cổng về Brecilien tại \(MapRepository.shared.currentZoneName)!"
            saveSnapshotLocked(force: true)
            lock.unlock()
        }
    }

    private func parseObjStrength(_ p: [Int: Any]) -> String {
        for s in MapRepository.shared.extractAllStrings(p) {
            let u = s.uppercased()
            if u.contains("LEGENDARY") || u.contains("GOLD") || u.contains("LEVEL_4") { return "🟡 Gold" }
            if u.contains("RARE") || u.contains("PURPLE") || u.contains("LEVEL_3") { return "🟣 Purple" }
            if u.contains("UNCOMMON") || u.contains("BLUE") || u.contains("LEVEL_2") { return "🔵 Blue" }
            if u.contains("COMMON") || u.contains("STANDARD") || u.contains("GREEN") || u.contains("LEVEL_1") { return "🟢 Green" }
        }
        for key in [1, 2, 3, 4, 5] {
            if let v = intVal(p[key]) {
                switch v {
                case 1: return "🟢 Green"
                case 2: return "🔵 Blue"
                case 3: return "🟣 Purple"
                case 4: return "🟡 Gold"
                default: break
                }
            }
        }
        return ""
    }

    private func handlePublicVortex(_ p: [Int: Any]) {
        let objId = int64Val(p[0]) ?? 0
        let st = parseObjStrength(p)
        let unlockMs = MapRepository.shared.extractDotNetUnlockTimeMs(p)
        let label = st.isEmpty ? "Energy Vortex" : "Energy Vortex · Strength: \(st)"
        MapRepository.shared.recordPublicObjective(key: "vortex_\(objId)", icon: "🌀", title: label, unlockAtMs: unlockMs)
        lock.lock(); lastLog = "🌀 Map có \(label)"; saveSnapshotLocked(force: true); lock.unlock()
    }

    private func handlePublicVortexClaimed(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        MapRepository.shared.removePublicObjective(key: "vortex_\(objId)")
        forcePublishSnapshot()
    }

    private func handleLootChestOpened(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        MapRepository.shared.removePublicObjective(key: "chest_\(objId)")
        forcePublishSnapshot()
    }

    private func handlePublicCore(_ p: [Int: Any]) {
        let objId = int64Val(p[0]) ?? 0
        let st = parseObjStrength(p)
        let unlockMs = MapRepository.shared.extractDotNetUnlockTimeMs(p)
        let label = st.isEmpty ? "Power Core" : "Power Core · Strength: \(st)"
        MapRepository.shared.recordPublicObjective(key: "core_\(objId)", icon: "⚡", title: label, unlockAtMs: unlockMs)
        lock.lock(); lastLog = "⚡ Map có \(label)"; saveSnapshotLocked(force: true); lock.unlock()
    }

    private func classifyObjectiveString(_ raw: String) -> (String, String)? {
        let u = raw.uppercased()
        if u.count < 3 || u.hasPrefix("TNL-") { return nil }

        var tierNum = ""
        for t in ["4", "5", "6", "7", "8"] {
            if u.contains("T\(t)_") || u.contains("_T\(t)") || u.contains("TIER \(t)") { tierNum = t; break }
        }
        let enchant: String = (u.contains("LEVEL4") || u.contains("LEVEL_4") || u.contains("@4") || u.contains(".4") || u.contains("PRISTINE")) ? ".4"
            : (u.contains("LEVEL3") || u.contains("LEVEL_3") || u.contains("@3") || u.contains(".3") || u.contains("EXCEPTIONAL")) ? ".3"
            : (u.contains("LEVEL2") || u.contains("LEVEL_2") || u.contains("@2") || u.contains(".2") || u.contains("RARE")) ? ".2"
            : (u.contains("LEVEL1") || u.contains("LEVEL_1") || u.contains("@1") || u.contains(".1") || u.contains("UNCOMMON")) ? ".1" : ""

        var resPair: (String, String)? = nil
        if u.contains("ORE") || u.contains("IRON") || u.contains("TITANIUM") || u.contains("RUNITE") || u.contains("METEORITE") || u.contains("ADAMANTIUM") {
            if tierNum.isEmpty {
                if u.contains("ADAMANTIUM") { tierNum = "8" } else if u.contains("METEORITE") { tierNum = "7" }
                else if u.contains("RUNITE") { tierNum = "6" } else if u.contains("TITANIUM") { tierNum = "5" } else if u.contains("IRON") { tierNum = "4" }
            }
            resPair = ("⛏️", "Ore")
        } else if u.contains("WOOD") || u.contains("LOGS") || u.contains("PINE") || u.contains("CEDAR") || u.contains("BLOODOAK") || u.contains("ASHEN") || u.contains("WHITEWOOD") {
            if tierNum.isEmpty {
                if u.contains("WHITEWOOD") { tierNum = "8" } else if u.contains("ASHEN") { tierNum = "7" }
                else if u.contains("BLOODOAK") { tierNum = "6" } else if u.contains("CEDAR") { tierNum = "5" } else if u.contains("PINE") { tierNum = "4" }
            }
            resPair = ("🪵", "Wood")
        } else if u.contains("FIBER") || u.contains("HEMP") || u.contains("SKYFLOWER") || u.contains("AMBERLEAF") || u.contains("SUNFLAX") || u.contains("GHOSTHEMP") {
            if tierNum.isEmpty {
                if u.contains("GHOSTHEMP") { tierNum = "8" } else if u.contains("SUNFLAX") { tierNum = "7" }
                else if u.contains("AMBERLEAF") { tierNum = "6" } else if u.contains("SKYFLOWER") { tierNum = "5" } else if u.contains("HEMP") { tierNum = "4" }
            }
            resPair = ("🌿", "Fiber")
        } else if u.contains("HIDE") || u.contains("LEATHER") {
            resPair = ("🦊", "Hide")
        } else if u.contains("ROCK") || u.contains("STONE") || u.contains("TRAVERTINE") || u.contains("GRANITE") || u.contains("SLATE") || u.contains("BASALT") || u.contains("MARBLE") {
            if tierNum.isEmpty {
                if u.contains("MARBLE") { tierNum = "8" } else if u.contains("BASALT") { tierNum = "7" }
                else if u.contains("SLATE") { tierNum = "6" } else if u.contains("GRANITE") { tierNum = "5" } else if u.contains("TRAVERTINE") { tierNum = "4" }
            }
            resPair = ("🪨", "Stone")
        }
        if let rp = resPair {
            let te = !tierNum.isEmpty && !enchant.isEmpty ? " \(tierNum)\(enchant)" : (!tierNum.isEmpty ? " T\(tierNum)" : (!enchant.isEmpty ? " \(enchant)" : ""))
            return (rp.0, "\(rp.1)\(te)")
        }

        let q: String = u.contains("LEGENDARY") || u.contains("GOLD") ? "🟡 Gold"
            : u.contains("RARE") || u.contains("PURPLE") ? "🟣 Purple"
            : u.contains("UNCOMMON") || u.contains("BLUE") ? "🔵 Blue"
            : (u.contains("COMMON") || u.contains("STANDARD") || u.contains("GREEN")) ? "🟢 Green" : ""
        if u.contains("CORE") || u.contains("CRYSTAL") { return ("⚡", q.isEmpty ? "Power Core" : "Power Core · Strength: \(q)") }
        if u.contains("ORB") || u.contains("VORTEX") { return ("🌀", q.isEmpty ? "Energy Vortex" : "Energy Vortex · Strength: \(q)") }
        if u.contains("CHEST") || u.contains("TREASURE") {
            let chestSize: String = (u.contains("LARGE") || u.contains("BIG") || u.contains("MAJOR") || u.contains("GROUP")) ? "Large Chest"
                : (u.contains("MEDIUM") || u.contains("MID")) ? "Medium Chest"
                : (u.contains("SMALL") || u.contains("MINOR") || u.contains("SOLO")) ? "Small Chest"
                : u.contains("BOOK") ? "Book Chest" : "Treasure Chest"
            return ("📦", [chestSize, q].filter { !$0.isEmpty }.joined(separator: " · "))
        }
        return nil
    }

    private func handleLocalTreasures(_ p: [Int: Any], replaceSnapshot: Bool) {
        if replaceSnapshot {
            MapRepository.shared.removePublicObjectives(prefix: "local_")
        }
        let now = nowMs()
        let strings = MapRepository.shared.extractAllStrings(p)
        let times = MapRepository.shared.extractDotNetUnlockTimesMs(p)
        var added = 0
        for (idx, s) in strings.enumerated() {
            guard let (icon, label) = classifyObjectiveString(s) else { continue }
            let unlockMs = idx < times.count ? times[idx] : (times.first ?? 0)
            MapRepository.shared.recordPublicObjective(key: "local_\(idx)_\(label)", icon: icon, title: label, unlockAtMs: unlockMs)
            added += 1
        }
        if added == 0 && !times.isEmpty {
            for (idx, t) in times.enumerated() {
                let isTimedChest = t > now
                MapRepository.shared.recordPublicObjective(key: "local_ev_\(idx)", icon: isTimedChest ? "📦" : "⛏️", title: isTimedChest ? "Chest" : "Node", unlockAtMs: t)
            }
            added = times.count
        }
        if added > 0 || replaceSnapshot { forcePublishSnapshot() }
    }

    private func handleAuctionResponse(_ p: [Int: Any], isRequest: Bool) {
        guard let rawOrders = p[0] as? [Any] else { return }
        var offers = [String: Int64]()
        var requests = [String: Int64]()

        lock.lock()
        let fallbackCity = currentCity
        lock.unlock()

        for entry in rawOrders {
            guard let jsonStr = entry as? String,
                  let data = jsonStr.data(using: .utf8),
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { continue }
            let itemId = (obj["ItemTypeId"] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
            let quality = (obj["QualityLevel"] as? NSNumber)?.intValue ?? 1
            guard !itemId.isEmpty, quality == 1 else { continue }
            let rawPrice = (obj["UnitPriceSilver"] as? NSNumber)?.int64Value ?? 0
            let silver = rawPrice >= 10000 ? rawPrice / 10000 : rawPrice
            guard silver > 0 else { continue }

            let locCity = resolveCityFromCluster(obj["LocationId"].map { "\($0)" })
            if let lc = locCity {
                lock.lock()
                currentCity = lc
                lock.unlock()
            }
            let city = locCity ?? fallbackCity
            guard !city.isEmpty, city != "Đang nhận diện..." else { continue }

            let aType = ((obj["AuctionType"] as? String) ?? (isRequest ? "request" : "offer")).lowercased()
            let key = "\(itemId)|\(city)"
            if aType == "request" {
                requests[key] = max(requests[key] ?? 0, silver)
            } else {
                offers[key] = min(offers[key] ?? Int64.max, silver)
            }
        }

        let allKeys = Set(offers.keys).union(requests.keys)
        for key in allKeys {
            let parts = key.split(separator: "|").map(String.init)
            guard parts.count == 2 else { continue }
            let sell = offers[key] ?? 0
            let buy = requests[key] ?? 0
            ItemRepository.shared.recordMarketPrice(parts[0], sellPriceMin: sell, buyPriceMax: buy)
            enqueueMarketPrice(MarketPriceUpdate(itemId: parts[0], city: parts[1], sellPriceMin: sell, buyPriceMax: buy))
        }
    }

    private func handleNewCharacter(_ p: [Int: Any]) {
        guard let id = int64Val(p[0]),
              let name = (p[1] as? String)?.trimmingCharacters(in: .whitespaces), !name.isEmpty else { return }
        let guidHex = hexStr(p[7])
        let guild = (p[8] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        let alliance = (p[51] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        lock.lock()
        playerNames[id] = name
        if !guidHex.isEmpty {
            playerGuids[id] = guidHex
            playerProfilesByGuid[guidHex] = (name: name, guild: guild, alliance: alliance)
            if playerProfilesByGuid.count > 600 { playerProfilesByGuid.removeAll() }
            let eq = resolveEquipmentUniqueNamesLocked(extractIntArray(p[40])).items
            if !eq.isEmpty { playerEquipByGuid[guidHex] = eq }
            let sp = resolveActiveSpellUniqueNames(findSpellArray(p, preferredKey: 43, equipKey: 40))
            if !sp.isEmpty { playerSpellsByGuid[guidHex] = sp }
            checkLeftRangeMs.removeValue(forKey: guidHex)
            var removeIds = Set<String>()
            for idx in checkLog.indices {
                let c = checkLog[idx]
                if c.guid == guidHex {
                    if isFriendlyGuildOrAllyLocked(playerName: name, guild: guild, alliance: alliance) {
                        removeIds.insert(c.guid)
                    } else if c.playerName.hasPrefix("Player #") || (c.guildName.isEmpty && !guild.isEmpty) {
                        checkLog[idx] = CheckEntrySnapshot(guid: c.guid, timeText: c.timeText, playerName: name, guildName: guild, allianceName: alliance, itemPower: c.itemPower, equipmentUniqueNames: c.equipmentUniqueNames, activeSpellUniqueNames: c.activeSpellUniqueNames, estimatedGearValue: c.estimatedGearValue)
                    }
                }
            }
            if !removeIds.isEmpty { checkLog.removeAll { removeIds.contains($0.guid) } }
        }
        let inParty = isPartyMemberLocked(id: id, name: name)
        if var st = combatStats[id] {
            st.name = name
            st.isParty = inParty
            combatStats[id] = st
        }
        lock.unlock()
    }

    private func handleCharacterEquipmentChanged(_ p: [Int: Any]) {
        guard let id = int64Val(p[0]) else { return }
        lock.lock()
        if let guidHex = playerGuids[id], !guidHex.isEmpty {
            let eq = resolveEquipmentUniqueNamesLocked(extractIntArray(p[2])).items
            if !eq.isEmpty { playerEquipByGuid[guidHex] = eq }
            let sp = resolveActiveSpellUniqueNames(findSpellArray(p, preferredKey: 7, equipKey: 2))
            if !sp.isEmpty { playerSpellsByGuid[guidHex] = sp }
            saveSnapshotLocked(force: true)
        }
        lock.unlock()
    }

    private func findSpellArray(_ p: [Int: Any], preferredKey: Int, equipKey: Int) -> [Int] {
        let pref = extractIntArray(p[preferredKey])
        if pref.count >= 6 && pref.contains(where: { $0 > 0 && !(ItemRepository.shared.getSpellUniqueName($0) ?? "").isEmpty }) {
            return pref
        }
        for (k, v) in p {
            if k == equipKey || k == 0 || k == 252 || k == 253 { continue }
            let arr = extractIntArray(v)
            if arr.count >= 6 && arr.count <= 20 {
                let hits = arr.filter { $0 > 0 && !(ItemRepository.shared.getSpellUniqueName($0) ?? "").isEmpty }.count
                if hits >= 2 { return arr }
            }
        }
        return pref
    }

    private func resolveActiveSpellUniqueNames(_ rawSpells: [Int]) -> [String] {
        var out = [String]()
        var seen = Set<String>()
        let orderedSlots: [(String, Int)] = [
            ("⚔️", 0), ("⚔️", 1), ("⚔️", 2), ("⚔️", 6),
            ("🪖", 4), ("🪖", 8),
            ("🥋", 3), ("🥋", 7),
            ("🥾", 5), ("🥾", 9),
            ("🎒", 10), ("🐎", 11),
            ("🧪", 12), ("🍖", 13)
        ]
        for (tag, slot) in orderedSlots {
            guard slot < rawSpells.count else { continue }
            let idx = rawSpells[slot]
            if idx > 0, let u = ItemRepository.shared.getSpellUniqueName(idx), !u.isEmpty {
                let key = "\(tag)|\(u)"
                if seen.insert(key).inserted { out.append(key) }
            }
        }
        return out
    }

    private func extractIntArray(_ raw: Any?) -> [Int] {
        var out = [Int]()
        if let arr = raw as? [Any] {
            for el in arr { out.append(intVal(el) ?? 0) }
        } else if let data = raw as? Data {
            for b in data { out.append(Int(b)) }
        }
        return out
    }

    private func resolveEquipmentUniqueNamesLocked(_ rawEquip: [Int]) -> (items: [String], estTotal: Int64) {
        var out = [String]()
        var estTotal: Int64 = 0
        for idx in rawEquip where idx > 0 {
            if let disc = discoveredItems[Int64(idx)], let via = ItemRepository.shared.getUniqueName(disc.itemIndex), !via.isEmpty {
                out.append(via)
                if disc.estMarketValue > 0 { estTotal += disc.estMarketValue * Int64(disc.quantity) }
            } else if let direct = ItemRepository.shared.getUniqueName(idx), !direct.isEmpty {
                out.append(direct)
            }
        }
        return (out, estTotal)
    }

    private func isFriendlyGuildOrAllyLocked(playerName: String, guild: String, alliance: String) -> Bool {
        if !selfName.isEmpty && playerName.caseInsensitiveCompare(selfName) == .orderedSame { return true }
        if !selfGuild.isEmpty && !guild.isEmpty && guild.caseInsensitiveCompare(selfGuild) == .orderedSame { return true }
        if !selfAlliance.isEmpty && !alliance.isEmpty && alliance.caseInsensitiveCompare(selfAlliance) == .orderedSame { return true }
        return false
    }

    private func sendCheckToDiscordAsync(_ entry: CheckEntrySnapshot, zoneName: String, direction: String, reporter: String) {
        guard let url = URL(string: checkBotUrl) else { return }
        let payload: [String: Any] = [
            "playerName": entry.playerName,
            "guildName": entry.guildName,
            "allianceName": entry.allianceName,
            "itemPower": entry.itemPower,
            "estValue": entry.estimatedGearValue ?? 0,
            "zoneName": zoneName,
            "direction": direction,
            "reporter": reporter,
            "equipmentUniqueNames": entry.equipmentUniqueNames
        ]
        guard let body = try? JSONSerialization.data(withJSONObject: payload) else { return }
        var req = URLRequest(url: url, timeoutInterval: 6)
        req.httpMethod = "POST"
        req.httpBody = body
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(apiKey, forHTTPHeaderField: "x-api-key")
        URLSession.shared.dataTask(with: req) { [weak self] _, resp, _ in
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode), let self = self else { return }
            self.lock.lock()
            self.lastLog = "🤖 Đã gửi Check \(entry.playerName) lên Discord!"
            self.saveSnapshotLocked(force: true)
            self.lock.unlock()
        }.resume()
    }

    private func recordManualInspectLocked(guidHex: String, fallbackName: String?, equipNames: [String], spellNames: [String], ip: Int, inspectEstValue: Int64 = 0) {
        let prof = !guidHex.isEmpty ? playerProfilesByGuid[guidHex] : nil
        let finalEquip = !equipNames.isEmpty ? equipNames : (playerEquipByGuid[guidHex] ?? [])
        let finalSpells = !spellNames.isEmpty ? spellNames : (playerSpellsByGuid[guidHex] ?? [])
        if finalEquip.isEmpty && prof == nil && (fallbackName?.isEmpty ?? true) { return }

        let pName = prof?.name ?? (fallbackName?.isEmpty == false ? fallbackName! : (guidHex.count >= 6 ? "Player #\(guidHex.prefix(6))" : "Player"))
        let pGuild = prof?.guild ?? ""
        let pAlly = prof?.alliance ?? ""
        if isFriendlyGuildOrAllyLocked(playerName: pName, guild: pGuild, alliance: pAlly) { return }

        let keyGuid = guidHex.isEmpty ? pName : guidHex
        let prev = checkLog.first(where: { $0.guid == keyGuid })
        let finalIp = ip > 0 ? ip : (prev?.itemPower ?? 0)
        let finalEst = inspectEstValue > 0 ? inspectEstValue : (checkInspectEstByGuid[keyGuid] ?? 0)
        if finalEst > 0 { checkInspectEstByGuid[keyGuid] = finalEst }
        let mergedSpells = !finalSpells.isEmpty ? finalSpells : (prev?.activeSpellUniqueNames ?? [])

        checkLog.removeAll { $0.guid == keyGuid }
        checkLeftRangeMs.removeValue(forKey: keyGuid)
        let entry = CheckEntrySnapshot(
            guid: keyGuid,
            timeText: timeNowText(),
            playerName: pName,
            guildName: pGuild,
            allianceName: pAlly,
            itemPower: finalIp,
            equipmentUniqueNames: finalEquip,
            activeSpellUniqueNames: mergedSpells,
            estimatedGearValue: finalEst
        )
        checkLog.insert(entry, at: 0)
        if checkLog.count > 40 { checkLog.removeLast() }
        if finalEst == 0 {
            for uid in finalEquip {
                ItemRepository.shared.fetchEstimatedPriceAsync(uid) { [weak self] in
                    self?.forcePublishSnapshot()
                }
            }
        }
        lastLog = "🔍 Đã lưu Inspect: \(pName)\(finalIp > 0 ? " (\(finalIp) IP)" : "")"
        saveSnapshotLocked(force: true)

        if checkBotEnabled && (finalIp > 0 || finalEst > 0) {
            let now = nowMs()
            let lastSent = checkBotSentMs[keyGuid] ?? 0
            if now - lastSent >= 30_000 {
                checkBotSentMs[keyGuid] = now
                sendCheckToDiscordAsync(entry, zoneName: MapRepository.shared.currentZoneName, direction: currentCompassDirectionLocked(), reporter: selfName)
            }
        }
    }

    private func handleInspectRequest(_ p: [Int: Any]) {
        var guidHex = hexStr(p[0])
        if guidHex.count != 32 { guidHex = hexStr(p[1]) }
        lock.lock()
        if guidHex.count == 32 && playerProfilesByGuid[guidHex] != nil {
            recordManualInspectLocked(guidHex: guidHex, fallbackName: nil, equipNames: [], spellNames: [], ip: 0, inspectEstValue: 0)
            lock.unlock()
            return
        }
        let targetName = ((p[0] as? String)?.trimmingCharacters(in: .whitespaces)).flatMap { $0.isEmpty ? nil : $0 }
            ?? ((p[1] as? String)?.trimmingCharacters(in: .whitespaces)).flatMap { $0.isEmpty ? nil : $0 }
        if let tn = targetName,
           let match = playerProfilesByGuid.first(where: { $0.value.name.caseInsensitiveCompare(tn) == .orderedSame }) {
            recordManualInspectLocked(guidHex: match.key, fallbackName: tn, equipNames: [], spellNames: [], ip: 0, inspectEstValue: 0)
        }
        lock.unlock()
    }

    private func handleInspectEquipmentResponse(_ p: [Int: Any]) {
        let guidHex = hexStr(p[0])
        let rawEquip = extractIntArray(p[1])
        let ip = Int(doubleVal(p[3]) ?? doubleVal(p[2]) ?? 0)
        lock.lock()
        if !guidHex.isEmpty && ip > 0 { playerIpByGuid[guidHex] = ip }
        let resolved = resolveEquipmentUniqueNamesLocked(rawEquip)
        let spellNames = resolveActiveSpellUniqueNames(findSpellArray(p, preferredKey: 2, equipKey: 1))
        if resolved.items.isEmpty && (guidHex.isEmpty || playerProfilesByGuid[guidHex] == nil) {
            lock.unlock()
            return
        }
        recordManualInspectLocked(guidHex: guidHex, fallbackName: nil, equipNames: resolved.items, spellNames: spellNames, ip: ip, inspectEstValue: resolved.estTotal)
        lock.unlock()
    }

    private func handlePartyJoined(_ p: [Int: Any]) {
        lock.lock()
        partyGuids.removeAll()
        partyNames.removeAll()
        if !selfName.isEmpty { partyNames.insert(selfName) }
        if let guids = p[4] as? [Any] {
            for g in guids {
                let h = hexStr(g)
                if !h.isEmpty { partyGuids.insert(h) }
            }
        }
        if let names = p[5] as? [Any] {
            for n in names {
                if let s = (n as? String)?.trimmingCharacters(in: .whitespaces), !s.isEmpty {
                    partyNames.insert(s)
                }
            }
        }
        for (id, var st) in combatStats {
            st.isParty = isPartyMemberLocked(id: id, name: st.name)
            combatStats[id] = st
        }
        lock.unlock()
    }

    private func handlePartyPlayerJoined(_ p: [Int: Any]) {
        let guidHex = hexStr(p[1])
        let name = (p[2] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        lock.lock()
        if !guidHex.isEmpty { partyGuids.insert(guidHex) }
        if !name.isEmpty {
            partyNames.insert(name)
            for (id, var st) in combatStats where st.name == name {
                st.isParty = true
                combatStats[id] = st
            }
        }
        lock.unlock()
    }

    private func handleHealthUpdate(_ p: [Int: Any]) {
        let affectedId = int64Val(p[0])
        guard let delta = doubleVal(p[2]), delta != 0,
              let causerId = int64Val(p[6]), causerId > 0 else { return }
        if let aff = affectedId, aff == causerId && delta < 0 { return }
        let amount = Int64(abs(delta))
        guard amount > 0 && amount <= 500_000 else { return }

        lock.lock()
        guard let realName = playerNames[causerId] else {
            lock.unlock()
            return
        }
        let now = nowMs()
        if combatStartMs == 0 { combatStartMs = now }
        if lastCombatEventMs > 0 {
            let gap = now - lastCombatEventMs
            activeCombatMs += gap <= 8000 ? gap : 1000
        } else {
            activeCombatMs += 1000
        }
        lastCombatEventMs = now
        let inParty = isPartyMemberLocked(id: causerId, name: realName)
        var st = combatStats[causerId] ?? CombatStats(id: causerId, name: realName, isParty: inParty, damage: 0, healing: 0)
        st.name = realName
        st.isParty = inParty
        if delta < 0 { st.damage += amount } else { st.healing += amount }
        combatStats[causerId] = st
        saveSnapshotLocked(force: false)
        lock.unlock()
    }

    private func getCombatSecondsLocked(_ now: Int64) -> Int64 {
        if activeCombatMs > 0 { return max(1, activeCombatMs / 1000) }
        return combatStartMs > 0 ? max(1, (now - combatStartMs) / 1000) : 1
    }

    private func inferRoleFromWeapon(_ uid: String?) -> String {
        guard let uid = uid, !uid.isEmpty else { return "⚔️ DPS" }
        let u = uid.uppercased()
        if u.contains("HOLY") || u.contains("NATUR") { return "💚 Heal" }
        if u.contains("_MACE") || u.contains("_HAMMER") || u.contains("QUARTERSTAFF") || u.contains("SHAPESHIFTER_EARTH") { return "🛡️ Tank" }
        if u.contains("ARCANE") || u.contains("ENIGMATIC") || u.contains("LOCUS") || u.contains("OATHKEEPER") || u.contains("DAMNATION") || u.contains("SHADOWCALLER") { return "✨ Supp" }
        return "⚔️ DPS"
    }

    private func inferPlainRoleFromWeapon(_ uid: String?) -> String {
        guard let uid = uid, !uid.isEmpty else { return "DPS" }
        let u = uid.uppercased()
        if u.contains("HOLY") || u.contains("NATUR") { return "Heal" }
        if u.contains("_MACE") || u.contains("_HAMMER") || u.contains("QUARTERSTAFF") || u.contains("SHAPESHIFTER_EARTH") { return "Tank" }
        if u.contains("ARCANE") || u.contains("ENIGMATIC") || u.contains("LOCUS") || u.contains("OATHKEEPER") || u.contains("DAMNATION") || u.contains("SHADOWCALLER") { return "Supp" }
        return "DPS"
    }

    private func estimateIpFromEquip(_ eq: [String]) -> Int {
        guard !eq.isEmpty else { return 0 }
        var sum = 0
        var cnt = 0
        for uid in eq.prefix(6) {
            let u = uid.uppercased()
            guard u.hasPrefix("T"), u.count >= 3, let tier = Int(String(Array(u)[1])) else { continue }
            var ench = 0
            if let atIdx = u.lastIndex(of: "@"), let eVal = Int(String(u[u.index(after: atIdx)...].prefix(1))) {
                ench = eVal
            }
            sum += (tier + 3) * 100 + ench * 100 + 150
            cnt += 1
        }
        return cnt > 0 ? (sum / cnt) : 0
    }

    private func getPlayerRolePlainLocked(_ name: String) -> String {
        let guid = playerProfilesByGuid.first(where: { $0.value.name.caseInsensitiveCompare(name) == .orderedSame })?.key
        let weapon = guid.flatMap { playerEquipByGuid[$0]?.first }
        return inferPlainRoleFromWeapon(weapon)
    }

    private func getPartyRosterLocked(limit: Int = 12) -> [PartyRosterSnapshot] {
        var seen = Set<String>()
        var result: [PartyRosterSnapshot] = []
        for g in partyGuids {
            guard let prof = playerProfilesByGuid[g], !prof.name.isEmpty else { continue }
            let key = prof.name.lowercased()
            if seen.contains(key) { continue }
            seen.insert(key)
            let eq = playerEquipByGuid[g] ?? []
            let weapon = eq.first ?? ""
            let exactIp = playerIpByGuid[g] ?? 0
            let ip = exactIp > 0 ? exactIp : estimateIpFromEquip(eq)
            result.append(PartyRosterSnapshot(name: prof.name, roleLabel: inferRoleFromWeapon(weapon), itemPower: ip, weaponUniqueName: weapon, equipmentUniqueNames: eq))
            if result.count >= limit { return result }
        }
        for name in partyNames {
            if name.isEmpty { continue }
            let key = name.lowercased()
            if seen.contains(key) { continue }
            seen.insert(key)
            result.append(PartyRosterSnapshot(name: name, roleLabel: "⚔️ DPS", itemPower: 0, weaponUniqueName: "", equipmentUniqueNames: []))
            if result.count >= limit { break }
        }
        return result
    }

    private func handleUpdateFame(_ p: [Int: Any]) {
        let rawZone = int64Val(p[2]) ?? 0
        let isPrem = (p[5] as? Bool) == true
        let rawSatchel = int64Val(p[10]) ?? 0
        var gain = rawZone / 10000
        if isPrem { gain = (gain * 15) / 10 }
        gain += rawSatchel / 10000
        guard gain > 0 else { return }

        lock.lock()
        redFame += gain
        currentFarmRun?.fame += gain
        DailyStatsRepository.shared.addRedFame(gain)
        if nowMs() - lastGatherActionMs <= 3500 {
            gatherFame += gain
            DailyStatsRepository.shared.addGatherFame(gain)
        }
        saveSnapshotLocked(force: false)
        lock.unlock()
    }

    private func handleUpdateReSpecPoints(_ p: [Int: Any]) {
        let credits = (int64Val(p[2]) ?? 0) / 10000
        guard credits > 0 else { return }
        lock.lock()
        yellowFame += credits
        currentFarmRun?.fame += credits
        DailyStatsRepository.shared.addYellowFame(credits)
        saveSnapshotLocked(force: false)
        lock.unlock()
    }

    private func handleUpdateMoney(_ p: [Int: Any]) {
        guard let raw = int64Val(p[1]) else { return }
        let current = raw / 10000
        guard current >= 0 else { return }
        lock.lock()
        let prev = lastKnownSilver
        lastKnownSilver = current
        if prev >= 0 && current > prev {
            let delta = current - prev
            if delta > 0 && delta <= 500_000_000 {
                silverGained += delta
                currentFarmRun?.silver += delta
                DailyStatsRepository.shared.addSilver(delta)
                saveSnapshotLocked(force: false)
            }
        }
        lock.unlock()
    }

    private func handleDiscoveredItem(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]), objId > 0, let idx = intVal(p[1]), idx > 0 else { return }
        let qty = max(1, intVal(p[2]) ?? 1)
        let rawEst = int64Val(p[4]) ?? 0
        let estSilver = rawEst >= 10_000 ? rawEst / 10_000 : rawEst
        lock.lock()
        discoveredItems[objId] = DiscoveredItem(itemIndex: idx, quantity: qty, estMarketValue: estSilver)
        if discoveredItems.count > 2000 { discoveredItems.removeAll() }
        lock.unlock()
    }

    private func handleLeave(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        lock.lock()
        let now = nowMs()
        if let ch = chestByObjectId[objId], ch.quality == "PENDING", chestLeftRangeMs[objId] == nil {
            chestLeftRangeMs[objId] = now
        }
        if let guid = playerGuids[objId], !guid.isEmpty, checkLeftRangeMs[guid] == nil {
            if checkLog.contains(where: { $0.guid == guid }) {
                checkLeftRangeMs[guid] = now
            }
        }
        lock.unlock()
    }

    private func computeChestProfitLocked(_ objId: Int64) -> Int64 {
        guard let map = chestItemsByObjId[objId] else { return 0 }
        var sum: Int64 = 0
        for (_, pair) in map {
            sum += ItemRepository.shared.getCachedPrice(pair.0) * Int64(pair.1)
        }
        return sum
    }

    private func recordChestItemLocked(containerObjId: Int64?, dedupKey: String, uniqueName: String, qty: Int) {
        guard !uniqueName.isEmpty, qty > 0 else { return }
        let now = nowMs()
        var targetId: Int64? = nil
        if let cid = containerObjId, chestByObjectId[cid] != nil {
            targetId = cid
        } else if lastOpenedChestId > 0, now - lastOpenedChestMs <= 25_000, chestByObjectId[lastOpenedChestId] != nil {
            targetId = lastOpenedChestId
        }
        guard let tid = targetId else { return }
        var items = chestItemsByObjId[tid] ?? [:]
        items[dedupKey] = (uniqueName, qty)
        chestItemsByObjId[tid] = items
        ItemRepository.shared.fetchEstimatedPriceAsync(uniqueName) { [weak self] in
            self?.forcePublishSnapshot()
        }
    }

    private func handleNewLoot(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        let body = (p[3] as? String)?.trimmingCharacters(in: .whitespaces)
        lock.lock()
        lootBodies[objId] = (body?.isEmpty == false) ? "Xác \(body!)" : "Quái / Túi Loot"
        lock.unlock()
    }

    private func handleAttachItemContainer(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        let guid = hexStr(p[1])
        guard !guid.isEmpty else { return }
        var slots = [Int64]()
        if let arr = p[3] as? [Any] {
            for el in arr { slots.append(int64Val(el) ?? 0) }
        } else if let data = p[3] as? Data {
            for b in data { slots.append(Int64(b)) }
        }
        guard !slots.isEmpty else { return }
        lock.lock()
        itemContainers[guid] = LootContainer(objectId: objId, slots: slots)
        if guid != selfInventoryGuid {
            let src = lootBodies[objId] ?? "Rương / Túi Loot"
            let isChest = chestByObjectId[objId] != nil
            for id in slots where id > 0 {
                lootContainerItems[id] = src
                lootContainerObjIds[id] = objId
                if isChest, let disc = discoveredItems[id], let uid = ItemRepository.shared.getUniqueName(disc.itemIndex) {
                    recordChestItemLocked(containerObjId: objId, dedupKey: "obj_\(id)", uniqueName: uid, qty: disc.quantity)
                }
            }
        }
        lock.unlock()
    }

    private func handleDetachItemContainer(_ p: [Int: Any]) {
        let guid = hexStr(p[0])
        guard !guid.isEmpty else { return }
        lock.lock()
        itemContainers.removeValue(forKey: guid)
        lock.unlock()
    }

    private func handleInventoryMoveItemRequest(_ p: [Int: Any]) {
        guard let fromSlot = intVal(p[0]) else { return }
        let fromGuid = hexStr(p[1])
        let toGuid = hexStr(p[4])
        guard !fromGuid.isEmpty, fromGuid != toGuid else { return }

        lock.lock()
        guard fromGuid != selfInventoryGuid,
              var container = itemContainers[fromGuid],
              fromSlot >= 0 && fromSlot < container.slots.count else {
            lock.unlock()
            return
        }
        let itemObjId = container.slots[fromSlot]
        guard itemObjId > 0, let item = discoveredItems[itemObjId] else {
            lock.unlock()
            return
        }
        if !toGuid.isEmpty { selfInventoryGuid = toGuid }
        container.slots[fromSlot] = 0
        itemContainers[fromGuid] = container
        lootContainerItems.removeValue(forKey: itemObjId)
        lootContainerObjIds.removeValue(forKey: itemObjId)

        let src = lootBodies[container.objectId] ?? "Rương / Túi Loot"
        let uid = ItemRepository.shared.getUniqueName(item.itemIndex) ?? ""
        let name = ItemRepository.shared.getDisplayName(item.itemIndex)
        recordChestItemLocked(containerObjId: container.objectId, dedupKey: "obj_\(itemObjId)", uniqueName: uid, qty: item.quantity)
        addLootEntryLocked(looter: selfName.isEmpty ? "Tôi" : selfName, itemName: name, uniqueName: uid, quantity: item.quantity, source: src, isSelf: true)
        lock.unlock()
    }

    private func mapChestQuality(_ raw: Int?) -> (String, String)? {
        switch raw {
        case 0: return ("GREEN", "🟢 Green")
        case 1: return ("BLUE", "🔵 Blue")
        case 2: return ("PURPLE", "🟣 Purple")
        case 3: return ("GOLD", "🟡 Gold")
        default: return nil
        }
    }

    private func incChestCountLocked(_ q: String) {
        switch q {
        case "GOLD": chestGold += 1
        case "PURPLE": chestPurple += 1
        case "BLUE": chestBlue += 1
        case "GREEN": chestGreen += 1
        default: break
        }
        currentFarmRun?.chestCount += 1
    }

    private func handleNewLootChest(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]) else { return }
        let uName = (p[3] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        let uLoc = (p[4] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
        let combined = "\(uName) \(uLoc)".uppercased()

        let chestColor: String
        if combined.contains("LEGENDARY") { chestColor = "🟡 Rương Gold" }
        else if combined.contains("RARE") { chestColor = "🟣 Rương Purple" }
        else if combined.contains("UNCOMMON") { chestColor = "🔵 Rương Blue" }
        else { chestColor = "🟢 Rương Green" }

        let chestType: String
        if combined.contains("BOOKCHEST") { chestType = "Sách" }
        else if combined.contains("CORRUPTED") { chestType = "Corrupted" }
        else if combined.contains("MISTS") { chestType = "Mists" }
        else if combined.contains("STATIC") { chestType = "Static" }
        else if combined.contains("AVALON") || combined.contains("ROADS") { chestType = "Ava" }
        else if combined.contains("GROUP") { chestType = "Group" }
        else if combined.contains("SOLO") { chestType = "Solo" }
        else { chestType = "Dungeon" }

        let rawQ = intVal(p[21]) ?? (uName.uppercased().hasPrefix("STATIC_") ? intVal(p[23]) : nil)
        let mapped = mapChestQuality(rawQ)

        lock.lock()
        lootBodies[objId] = "\(chestColor) (\(chestType))"
        chestLeftRangeMs.removeValue(forKey: objId)
        if let existing = chestByObjectId[objId] {
            if existing.quality == "PENDING", let m = mapped {
                incChestCountLocked(m.0)
                lastOpenedChestId = objId
                lastOpenedChestMs = nowMs()
                let updated = ChestEntrySnapshot(objectId: objId, timeText: existing.timeText, chestColor: existing.chestColor, chestType: existing.chestType, quality: m.0, qualityLabel: m.1, zoneName: existing.zoneName, estimatedProfit: computeChestProfitLocked(objId))
                chestByObjectId[objId] = updated
                if let idx = chestLog.firstIndex(where: { $0.objectId == objId }) { chestLog[idx] = updated }
                lastLog = "📦 \(existing.chestColor) (\(existing.chestType)) → \(m.1)"
                saveSnapshotLocked(force: true)
            }
            lock.unlock()
            return
        }

        if let m = mapped {
            incChestCountLocked(m.0)
            lastOpenedChestId = objId
            lastOpenedChestMs = nowMs()
        }
        let entry = ChestEntrySnapshot(
            objectId: objId,
            timeText: timeNowText(),
            chestColor: chestColor,
            chestType: chestType,
            quality: mapped?.0 ?? "PENDING",
            qualityLabel: mapped?.1 ?? "⏳ Chờ roll phẩm chất...",
            zoneName: MapRepository.shared.currentZoneName,
            estimatedProfit: 0
        )
        chestByObjectId[objId] = entry
        chestLog.insert(entry, at: 0)
        if chestLog.count > 40 { chestLog.removeLast() }
        let cUnlock = MapRepository.shared.extractDotNetUnlockTimeMs(p)
        MapRepository.shared.recordPublicObjective(key: "chest_\(objId)", icon: "📦", title: "Chest", unlockAtMs: cUnlock)
        lastLog = "📦 \(chestColor) (\(chestType)) → \(entry.qualityLabel)"
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    private func handleUpdateLootChest(_ p: [Int: Any]) {
        guard let objId = int64Val(p[0]), let m = mapChestQuality(intVal(p[13])) else { return }
        lock.lock()
        chestLeftRangeMs.removeValue(forKey: objId)
        if let existing = chestByObjectId[objId] {
            if existing.quality != m.0 {
                if existing.quality == "PENDING" { incChestCountLocked(m.0) }
                lastOpenedChestId = objId
                lastOpenedChestMs = nowMs()
                let updated = ChestEntrySnapshot(objectId: objId, timeText: existing.timeText, chestColor: existing.chestColor, chestType: existing.chestType, quality: m.0, qualityLabel: m.1, zoneName: existing.zoneName, estimatedProfit: computeChestProfitLocked(objId))
                chestByObjectId[objId] = updated
                if let idx = chestLog.firstIndex(where: { $0.objectId == objId }) { chestLog[idx] = updated }
                lastLog = "📦 \(existing.chestColor) (\(existing.chestType)) → \(m.1)"
                saveSnapshotLocked(force: true)
            }
            lock.unlock()
            return
        }
        incChestCountLocked(m.0)
        lastOpenedChestId = objId
        lastOpenedChestMs = nowMs()
        lootBodies[objId] = "📦 Rương Dungeon"
        let entry = ChestEntrySnapshot(objectId: objId, timeText: timeNowText(), chestColor: "📦 Rương Dungeon", chestType: "Dungeon", quality: m.0, qualityLabel: m.1, zoneName: MapRepository.shared.currentZoneName, estimatedProfit: 0)
        chestByObjectId[objId] = entry
        chestLog.insert(entry, at: 0)
        if chestLog.count > 40 { chestLog.removeLast() }
        lastLog = "📦 Rương → \(m.1)"
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    private func addLootEntryLocked(looter: String, itemName: String, uniqueName: String, quantity: Int, source: String, isSelf: Bool) {
        if isSelf {
            let now = nowMs()
            let key = "\(uniqueName)|\(itemName)|\(quantity)"
            if let prev = recentSelfLootDedup[key], now - prev < 2500 { return }
            recentSelfLootDedup[key] = now
        }
        let entry = LootEntrySnapshot(
            id: UUID().uuidString,
            timeText: timeNowText(),
            looter: looter,
            itemName: itemName,
            uniqueName: uniqueName,
            quantity: max(1, quantity),
            source: source,
            isSelf: isSelf
        )
        lootLog.insert(entry, at: 0)
        if lootLog.count > 250 { lootLog.removeLast() }
        currentFarmRun?.lootCount += max(1, quantity)
        if isSelf { DailyStatsRepository.shared.addLoot(Int64(max(1, quantity))) }
        saveSnapshotLocked(force: true)
    }

    private func handleGrabbedLoot(_ p: [Int: Any]) {
        let isSilver = (p[3] as? Bool) == true
        guard let looter = (p[2] as? String)?.trimmingCharacters(in: .whitespaces), !looter.isEmpty else { return }
        let rawQty = int64Val(p[5]) ?? 1

        if isSilver {
            // Silver thực nhận sau khi trừ thuế Guild đã được cập nhật chính xác qua handleUpdateMoney (tránh cộng trùng & tính trước thuế)
            return
        }

        let source = ((p[1] as? String)?.trimmingCharacters(in: .whitespaces)).flatMap { $0.isEmpty ? nil : $0 } ?? "Quái / Rương"
        let itemNum = intVal(p[4])
        let itemStr = (p[4] as? String)?.trimmingCharacters(in: .whitespaces)
        let itemName = (itemNum != nil && itemNum! > 0) ? ItemRepository.shared.getDisplayName(itemNum) : (itemStr?.isEmpty == false ? itemStr! : "Unknown Item")
        let uid = (itemNum != nil && itemNum! > 0) ? (ItemRepository.shared.getUniqueName(itemNum) ?? "") : ((itemStr?.hasPrefix("T") == true && itemStr?.contains("_") == true) ? itemStr! : "")

        lock.lock()
        let isSelf = !selfName.isEmpty && looter.caseInsensitiveCompare(selfName) == .orderedSame
        if let num = itemNum, isSelf, nowMs() - lastFishingFinishedMs <= 5000,
           (uid.contains("_FISH_") || uid.contains("_SEAWEED")) {
            recordGatheredLocked(itemIndex: num, quantity: max(1, rawQty))
        }
        let nearOpenedChest = lastOpenedChestId > 0 && nowMs() - lastOpenedChestMs <= 25_000
        if !uid.isEmpty, (nearOpenedChest || source.localizedCaseInsensitiveContains("chest") || source.localizedCaseInsensitiveContains("rương") || source.localizedCaseInsensitiveContains("treasure")) {
            recordChestItemLocked(containerObjId: nil, dedupKey: "grab_\(nowMs())_\(uid)", uniqueName: uid, qty: Int(max(1, rawQty)))
        }
        addLootEntryLocked(looter: looter, itemName: itemName, uniqueName: uid, quantity: Int(max(1, rawQty)), source: source, isSelf: isSelf)
        lock.unlock()
    }

    private func pollRecentQuickChecks() {
        lock.lock()
        let since = lastQuickCheckCreatedAtMs
        let myName = selfName
        lock.unlock()

        guard let url = URL(string: "https://joy-6apy.onrender.com/api/albion-check/recent?since=\(since)") else { return }
        var req = URLRequest(url: url, timeoutInterval: 4)
        req.httpMethod = "GET"
        req.setValue(apiKey, forHTTPHeaderField: "x-api-key")
        URLSession.shared.dataTask(with: req) { [weak self] data, resp, _ in
            guard let self = self,
                  let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
                  let data = data,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let items = json["items"] as? [[String: Any]] else { return }

            var newest = since
            var picked: QuickCheckAlertSnapshot? = nil
            let now = self.nowMs()
            for obj in items {
                let created = (obj["createdAtMs"] as? NSNumber)?.int64Value ?? 0
                if created > newest { newest = created }
                let rep = (obj["reporter"] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
                if !myName.isEmpty && rep.caseInsensitiveCompare(myName) == .orderedSame { continue }
                if picked == nil {
                    let pName = (obj["playerName"] as? String) ?? ""
                    if !pName.isEmpty {
                        picked = QuickCheckAlertSnapshot(
                            playerName: pName,
                            guildName: (obj["guildName"] as? String) ?? "",
                            allianceName: (obj["allianceName"] as? String) ?? "",
                            itemPower: (obj["itemPower"] as? NSNumber)?.intValue ?? 0,
                            estValue: (obj["estValue"] as? NSNumber)?.int64Value ?? 0,
                            zoneName: (obj["zoneName"] as? String) ?? "",
                            direction: (obj["direction"] as? String) ?? "",
                            reporter: rep,
                            equipmentUniqueNames: (obj["equipmentUniqueNames"] as? [String]) ?? [],
                            receivedAtMs: now
                        )
                    }
                }
            }
            self.lock.lock()
            self.lastQuickCheckCreatedAtMs = newest
            if let p = picked {
                self.quickCheckAlert = p
                self.saveSnapshotLocked(force: true)
            }
            self.lock.unlock()
        }.resume()
    }

    private func flushMarketPrices() {
        lock.lock()
        if pendingPrices.isEmpty {
            lock.unlock()
            return
        }
        let batch = Array(pendingPrices.values)
        pendingPrices.removeAll()
        lock.unlock()

        guard let url = URL(string: serverUrl) else { return }
        let arr: [[String: Any]] = batch.map {
            [
                "item_id": $0.itemId,
                "city": $0.city,
                "sell_price_min": $0.sellPriceMin,
                "buy_price_max": $0.buyPriceMax
            ]
        }
        guard let body = try? JSONSerialization.data(withJSONObject: ["prices": arr]) else { return }

        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.httpBody = body
        req.timeoutInterval = 8
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(apiKey, forHTTPHeaderField: "x-api-key")

        URLSession.shared.dataTask(with: req) { [weak self] _, resp, _ in
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode), let self = self else { return }
            self.lock.lock()
            self.pricesUploaded += Int64(batch.count)
            self.lastSyncText = self.timeNowText()
            self.saveSnapshotLocked(force: true)
            self.lock.unlock()
        }.resume()
    }

    public func forcePublishSnapshot() {
        lock.lock()
        saveSnapshotLocked(force: true)
        lock.unlock()
    }

    private func saveSnapshotLocked(force: Bool) {
        let now = nowMs()
        if !force && now - lastSnapshotSaveMs < 600 { return }
        lastSnapshotSaveMs = now

        let elapsedSec = max(1, (now - sessionStartMs) / 1000)
        let combatSec = getCombatSecondsLocked(now)

        var gProfit: Int64 = 0
        var topG = [GatherItemSnapshot]()
        for item in gatherItems.values {
            let unit = ItemRepository.shared.getCachedPrice(item.uniqueName)
            let est = unit * item.quantity
            gProfit += est
            topG.append(GatherItemSnapshot(uniqueName: item.uniqueName, displayName: item.displayName, quantity: item.quantity, estimatedValue: est))
        }
        topG.sort { max(1, $0.estimatedValue) > max(1, $1.estimatedValue) }

        let allDmg = max(1, combatStats.values.reduce(0) { $0 + $1.damage })
        var partyMerged = [String: CombatStats]()
        for st in combatStats.values where st.isParty && (st.damage > 0 || st.healing > 0) {
            let k = st.name.trimmingCharacters(in: .whitespaces).lowercased()
            if var prev = partyMerged[k] {
                prev.damage += st.damage
                prev.healing += st.healing
                partyMerged[k] = prev
            } else {
                partyMerged[k] = st
            }
        }
        let partyKeys = Set(partyMerged.keys)
        var otherMerged = [String: CombatStats]()
        for st in combatStats.values where !st.isParty && (st.damage > 0 || st.healing > 0) {
            let k = st.name.trimmingCharacters(in: .whitespaces).lowercased()
            if partyKeys.contains(k) { continue }
            if var prev = otherMerged[k] {
                prev.damage += st.damage
                prev.healing += st.healing
                otherMerged[k] = prev
            } else {
                otherMerged[k] = st
            }
        }

        let partyList = partyMerged.values
            .sorted { ($0.damage + $0.healing) > ($1.damage + $1.healing) }
            .prefix(10)
            .map { CombatMemberSnapshot(id: $0.id, name: $0.name, isParty: true, damage: $0.damage, healing: $0.healing, dps: $0.damage / combatSec, hps: $0.healing / combatSec, pct: Int(($0.damage * 100) / allDmg), role: getPlayerRolePlainLocked($0.name)) }

        let otherList = otherMerged.values
            .sorted { ($0.damage + $0.healing) > ($1.damage + $1.healing) }
            .prefix(10)
            .map { CombatMemberSnapshot(id: $0.id, name: $0.name, isParty: false, damage: $0.damage, healing: $0.healing, dps: $0.damage / combatSec, hps: $0.healing / combatSec, pct: Int(($0.damage * 100) / allDmg), role: getPlayerRolePlainLocked($0.name)) }

        var snap = LiveScanSnapshot()
        snap.isRunning = isRunning
        snap.currentCity = currentCity
        snap.packetsScanned = packetsScanned
        snap.pricesCaptured = pricesCaptured
        snap.pricesUploaded = pricesUploaded
        snap.lastSyncText = lastSyncText
        snap.lastLog = lastLog

        snap.gatherCount = gatherCount
        snap.gatherFame = gatherFame
        snap.gatherProfit = gProfit
        snap.gatherProfitPerHour = (gProfit * 3600) / elapsedSec
        snap.topGathered = Array(topG.prefix(20))

        // Tự gỡ rương chưa mở (PENDING) sau 10 giây kể từ lúc rời phạm vi
        let expiredIds = chestLog.filter { ch in
            ch.quality == "PENDING" && (chestLeftRangeMs[ch.objectId].map { now - $0 >= 10_000 } ?? false)
        }.map { $0.objectId }
        if !expiredIds.isEmpty {
            let exSet = Set(expiredIds)
            chestLog.removeAll { exSet.contains($0.objectId) }
            for eid in expiredIds {
                chestByObjectId.removeValue(forKey: eid)
                chestLeftRangeMs.removeValue(forKey: eid)
            }
        }
        let refreshedChests: [ChestEntrySnapshot] = chestLog.prefix(25).map { c in
            let prof = computeChestProfitLocked(c.objectId)
            return ChestEntrySnapshot(objectId: c.objectId, timeText: c.timeText, chestColor: c.chestColor, chestType: c.chestType, quality: c.quality, qualityLabel: c.qualityLabel, zoneName: c.zoneName, estimatedProfit: prof)
        }

        snap.selfLoot = Array(lootLog.filter { $0.isSelf }.prefix(40))
        snap.otherLoot = Array(lootLog.filter { !$0.isSelf }.prefix(40))

        snap.chestGreen = chestGreen
        snap.chestBlue = chestBlue
        snap.chestPurple = chestPurple
        snap.chestGold = chestGold
        snap.chestLog = refreshedChests

        snap.redFame = redFame
        snap.yellowFame = yellowFame
        snap.famePerHour = ((redFame + yellowFame) * 3600) / elapsedSec
        snap.silverGained = silverGained
        snap.silverPerHour = (silverGained * 3600) / elapsedSec
        snap.elapsedMinutes = elapsedSec / 60

        snap.partyDps = Array(partyList)
        snap.otherDps = Array(otherList)
        snap.combatSeconds = combatSec

        if var run = currentFarmRun {
            run.exitedAtMs = now
            snap.currentFarmRun = run
        } else {
            snap.currentFarmRun = nil
        }
        snap.farmRunHistory = Array(farmRunHistory.prefix(10))
        snap.partyRoster = getPartyRosterLocked(limit: 12)
        if let qa = quickCheckAlert, now - qa.receivedAtMs <= 15_000 {
            snap.quickCheckAlert = qa
        } else {
            quickCheckAlert = nil
            snap.quickCheckAlert = nil
        }

        // Tự xóa lịch sử Check sau 30 giây kể từ lúc không còn thấy nhau
        let expiredCheckGuids = checkLog.filter { c in
            checkLeftRangeMs[c.guid].map { now - $0 >= 30_000 } ?? false
        }.map { $0.guid }
        if !expiredCheckGuids.isEmpty {
            let exSet = Set(expiredCheckGuids)
            checkLog.removeAll { exSet.contains($0.guid) }
            for g in expiredCheckGuids { checkLeftRangeMs.removeValue(forKey: g) }
        }

        let refreshedChecks: [CheckEntrySnapshot] = checkLog.prefix(30).map { c in
            let inspectEst = checkInspectEstByGuid[c.guid] ?? 0
            let gv = inspectEst > 0 ? inspectEst : c.equipmentUniqueNames.reduce(Int64(0)) { $0 + ItemRepository.shared.getCachedPrice($1) }
            return CheckEntrySnapshot(guid: c.guid, timeText: c.timeText, playerName: c.playerName, guildName: c.guildName, allianceName: c.allianceName, itemPower: c.itemPower, equipmentUniqueNames: c.equipmentUniqueNames, activeSpellUniqueNames: c.activeSpellUniqueNames, estimatedGearValue: gv)
        }

        snap.mapSummaryText = MapRepository.shared.buildMapSummaryText()
        snap.checkLog = refreshedChecks
        snap.checkBotEnabled = checkBotEnabled
        snap.updatedAtMs = now
        SharedStore.saveSnapshot(snap)
    }
}
