package com.tnc.jsalbionscan

import com.tnc.jsalbionscan.data.DailyStatsRepository
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
import com.tnc.jsalbionscan.net.MarketPriceUpdate
import com.tnc.jsalbionscan.photon.Protocol18Decoder
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Bộ theo dõi phiên chơi trực tiếp chuẩn Triky313/AlbionOnline-StatisticsAnalysis:
 * - Chợ (Market) & Auto nhận diện thành phố
 * - Gather + Câu cá (số lượng, Fame Gather, Profit Gather, Profit Gather / giờ)
 * - Loot (tên tiếng Anh chuẩn từ từ điển 12,255 vật phẩm)
 * - Fame (Fame Đỏ, Fame Vàng, Fame/giờ) & Silver (Silver/giờ)
 * - DPS / Heal Meter (chỉ người chơi thật: 👥 Party & 👤 Ngoài Party)
 */
object SessionTracker {

    data class LootEntry(
        val timeText: String,
        val looter: String,
        val itemName: String,
        val uniqueName: String,
        val quantity: Int,
        val source: String,
        val isSelf: Boolean = false
    )

    private data class DiscoveredItem(
        val itemIndex: Int,
        val quantity: Int,
        val estMarketValue: Long = 0L
    )

    private data class LootContainer(
        val objectId: Long,
        val slots: MutableList<Long>
    )

    data class GatherItemStats(
        val uniqueName: String,
        val displayName: String,
        var quantity: Long = 0L,
        var isFishing: Boolean = false
    )

    data class CombatMemberStats(
        val id: Long,
        var name: String,
        var isParty: Boolean = false,
        var damage: Long = 0L,
        var healing: Long = 0L,
        var activeCombatMs: Long = 1_000L,
        var lastActionMs: Long = System.currentTimeMillis()
    ) {
        fun getDps(): Long = (damage * 1_000L) / activeCombatMs.coerceAtLeast(1_000L)
        fun getHps(): Long = (healing * 1_000L) / activeCombatMs.coerceAtLeast(1_000L)
    }

    data class FarmRunEntry(
        val id: String,
        val runName: String,
        val runType: String,
        val startMs: Long,
        @Volatile var endMs: Long = 0L,
        @Volatile var fame: Long = 0L,
        @Volatile var silver: Long = 0L,
        @Volatile var chests: Int = 0,
        @Volatile var lootCount: Int = 0,
        @Volatile var estProfit: Long = 0L
    )

    data class PartyRosterEntry(
        val name: String,
        val role: String,
        val itemPower: Int,
        val equipmentUniqueNames: List<String> = emptyList()
    )

    data class QuickCheckAlert(
        val id: String,
        val playerName: String,
        val guildName: String,
        val allianceName: String,
        val itemPower: Int,
        val estValue: Long,
        val zoneName: String,
        val direction: String,
        val reporter: String,
        val equipmentUniqueNames: List<String>,
        val receivedAtMs: Long,
        val eventType: String = "inspect",
        val killerName: String = ""
    )

    private data class TrackedEnemy(
        val id: Long,
        val guid: String,
        val name: String,
        val guild: String,
        val alliance: String,
        var posX: Double,
        var posY: Double,
        var hasPos: Boolean,
        val ip: Int = 0,
        val equip: List<String> = emptyList(),
        val spawnDist: Double = 0.0,
        val joinedAtMs: Long = System.currentTimeMillis()
    )

    data class ChestEntry(
        val objectId: Long,
        val timeText: String,
        val chestColor: String,       // 🟢 Rương Green, 🔵 Rương Blue, 🟣 Rương Purple, 🟡 Rương Gold
        val chestType: String,        // Solo, Group, Sách, Static, Ava...
        @Volatile var quality: String,      // GREEN, BLUE, PURPLE, GOLD, PENDING
        @Volatile var qualityLabel: String, // 🟢 Green, 🔵 Blue, 🟣 Purple, 🟡 Gold
        val zoneName: String,
        @Volatile var leftRangeAtMs: Long = 0L,
        @Volatile var openedAtMs: Long = 0L,
        val lootedItems: ConcurrentHashMap<String, Pair<String, Int>> = ConcurrentHashMap()
    ) {
        fun getEstimatedProfit(): Long {
            var sum = 0L
            for ((uid, qty) in lootedItems.values) {
                val unit = ItemRepository.getCachedPrice(uid)
                if (unit > 0L) sum += unit * qty
            }
            return sum
        }
    }

    data class CheckEntry(
        val guid: String,
        val timeText: String,
        val playerName: String,
        val guildName: String,
        val allianceName: String,
        val itemPower: Int,
        val equipmentUniqueNames: List<String>,
        val activeSpellUniqueNames: List<String> = emptyList(),
        val inspectEstValue: Long = 0L,
        @Volatile var leftRangeAtMs: Long = 0L
    ) {
        fun getEstimatedGearValue(): Long {
            if (inspectEstValue > 0L) return inspectEstValue
            var sum = 0L
            for (uid in equipmentUniqueNames) {
                val p = ItemRepository.getCachedPrice(uid)
                if (p > 0L) sum += p
            }
            return sum
        }
    }

    private data class PlayerProfile(
        val name: String,
        val guild: String,
        val alliance: String
    )

    @Volatile private var evLeave = 1
    @Volatile private var evMove = 3
    @Volatile private var evHealthUpdate = 6
    @Volatile private var evInventoryPutItem = 26
    @Volatile private var evNewCharacter = 29
    @Volatile private var evNewEquipmentItem = 30
    @Volatile private var evNewSimpleItem = 32
    @Volatile private var evHarvestFinished = 61
    @Volatile private var evUpdateMoney = 81
    @Volatile private var evUpdateFame = 82
    @Volatile private var evUpdateReSpecPoints = 84
    @Volatile private var evCharacterEquipmentChanged = 90
    @Volatile private var evNewLoot = 98
    @Volatile private var evAttachItemContainer = 99
    @Volatile private var evDetachItemContainer = 100
    @Volatile private var evNewOrbObject = 111
    @Volatile private var evNewTreasureChest = 117
    @Volatile private var evOrbUpdate = 131
    @Volatile private var evOrbClaimed = 132
    @Volatile private var evOrbReset = 133
    @Volatile private var evNewMatchLootChest = 135
    @Volatile private var evPartyJoined = 230
    @Volatile private var evPartyPlayerJoined = 232
    @Volatile private var evOtherGrabbedLoot = 278
    @Volatile private var evLocalTreasuresUpdate = 284
    @Volatile private var evFishingFinished = 357
    @Volatile private var evNewLootChest = 392
    @Volatile private var evUpdateLootChest = 393
    @Volatile private var evLootChestOpened = 394
    @Volatile private var evLootProtectedMinimap = 395
    @Volatile private var evMinimapPositionMarkers = 447
    @Volatile private var evNewTunnelExit = 448
    @Volatile private var evNewPowerCrystal = 486
    @Volatile private var evMinimapCrystalMarker = 487
    @Volatile private var evDied = 165
    @Volatile private var evNewTunnelExitTemp = 524
    @Volatile private var evNewMistsCityRoadsEntrance = 528

    @Volatile private var opJoin = 2
    @Volatile private var opInventoryMoveItem = 30
    @Volatile private var opChangeCluster = 41
    @Volatile private var opAuctionGetOffers = 89
    @Volatile private var opAuctionGetRequests = 90
    @Volatile private var opGetCharacterEquipment = 143

    private const val OTA_CONFIG_URL = "https://js-albion-online-scan-5vpc.onrender.com/api/scan-config"
    private const val CHECK_BOT_URL = "https://js-albion-online-scan-5vpc.onrender.com/api/albion-check"
    private const val CHECK_BOT_API_KEY = "0634278"
    private val otaExecutor = Executors.newSingleThreadExecutor()
    private val inspectSendExecutor = Executors.newFixedThreadPool(3)
    private val roomPollExecutor = Executors.newSingleThreadExecutor()
    private val roomPollInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    private val clusterToCity = mapOf(
        "0007" to "Thetford",
        "7" to "Thetford",
        "0301" to "Thetford",
        "1002" to "Lymhurst",
        "1301" to "Lymhurst",
        "2004" to "Bridgewatch",
        "2301" to "Bridgewatch",
        "3003" to "Black Market",
        "3005" to "Caerleon",
        "3008" to "Martlock",
        "3301" to "Martlock",
        "4002" to "Fort Sterling",
        "4301" to "Fort Sterling",
        "5003" to "Brecilien",
        "5000" to "Brecilien"
    )

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Volatile var sessionStartMs: Long = System.currentTimeMillis()
    @Volatile var combatStartMs: Long = 0L
    @Volatile var activeCombatMs: Long = 0L
    @Volatile var lastCombatEventMs: Long = 0L
    @Volatile var lastKnownSilver: Long = -1L
    @Volatile var selfObjectId: Long = -1L
    @Volatile var selfName: String = ""
    @Volatile var selfGuild: String = ""
    @Volatile var selfAlliance: String = ""
    @Volatile var checkBotEnabled: Boolean = false
    @Volatile var onInspectMessengerAlert: ((String, String, List<String>) -> Unit)? = null
    @Volatile var squadRoomId: String = ""
    @Volatile var squadRoomSecret: String = ""
    @Volatile var customScoutPos: String = ""
    @Volatile var minIpFilter: Int = 0
    @Volatile var minSilverFilter: Long = 0L
    @Volatile var ignoreSameGuildFilter: Boolean = true
    @Volatile private var selfPosX: Double = 0.0
    @Volatile private var selfPosY: Double = 0.0
    @Volatile private var hasSelfPos: Boolean = false
    private val checkBotSentMs = ConcurrentHashMap<String, Pair<Long, String>>()
    private val trackedEnemies = ConcurrentHashMap<Long, TrackedEnemy>()
    private val napTokens = java.util.concurrent.CopyOnWriteArraySet<String>()
    private val roomNapTokens = java.util.concurrent.CopyOnWriteArraySet<String>()
    @Volatile private var lastAttackerName: String = ""
    @Volatile private var lastAttackerMs: Long = 0L
    @Volatile private var lastScoutDiedSentMs: Long = 0L
    @Volatile var lastGatherActionMs: Long = 0L
    @Volatile var lastFishingFinishedMs: Long = 0L
    @Volatile private var lastKnownTotalFame: Long = 0L

    val redFame = AtomicLong(0L)
    val yellowFame = AtomicLong(0L)
    val gatherFame = AtomicLong(0L)
    val gatherCount = AtomicLong(0L)
    val fishingCount = AtomicLong(0L)
    val fishingFame = AtomicLong(0L)
    val silverGained = AtomicLong(0L)
    val lootLog = CopyOnWriteArrayList<LootEntry>()
    val chestLog = CopyOnWriteArrayList<ChestEntry>()
    val checkLog = CopyOnWriteArrayList<CheckEntry>()
    val farmRunHistory = CopyOnWriteArrayList<FarmRunEntry>()
    @Volatile var currentFarmRun: FarmRunEntry? = null
    @Volatile var quickCheckAlert: QuickCheckAlert? = null
    @Volatile private var lastQuickCheckCreatedAtMs: Long = 0L
    @Volatile private var lastQuickCheckPollMs: Long = 0L
    val chestGreenCount = AtomicLong(0L)
    val chestBlueCount = AtomicLong(0L)
    val chestPurpleCount = AtomicLong(0L)
    val chestGoldCount = AtomicLong(0L)

    private val chestByObjectId = ConcurrentHashMap<Long, ChestEntry>()
    private val gatherItems = ConcurrentHashMap<String, GatherItemStats>()
    private val discoveredItems = ConcurrentHashMap<Long, DiscoveredItem>()
    private val lootBodies = ConcurrentHashMap<Long, String>()
    private val itemContainers = ConcurrentHashMap<String, LootContainer>()
    private val lootContainerItems = ConcurrentHashMap<Long, String>()
    private val lootContainerObjectIds = ConcurrentHashMap<Long, Long>()
    @Volatile private var lastOpenedChestId: Long = 0L
    @Volatile private var lastOpenedChestMs: Long = 0L
    private val recentSelfLootDedup = ConcurrentHashMap<String, Long>()
    @Volatile private var selfInventoryGuid: String = ""
    private val playerNames = ConcurrentHashMap<Long, String>()
    private val playerGuids = ConcurrentHashMap<Long, String>()
    private val playerProfilesByGuid = ConcurrentHashMap<String, PlayerProfile>()
    private val playerEquipByGuid = ConcurrentHashMap<String, List<String>>()
    private val playerSpellsByGuid = ConcurrentHashMap<String, List<String>>()
    private val playerIpByGuid = ConcurrentHashMap<String, Int>()
    private val partyGuids = ConcurrentHashMap.newKeySet<String>()
    private val partyNames = ConcurrentHashMap.newKeySet<String>()
    private val combatStats = ConcurrentHashMap<Long, CombatMemberStats>()

    fun fetchOtaConfigAsync() {
        otaExecutor.execute {
            try {
                val conn = (URL(OTA_CONFIG_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    json.optJSONObject("eventCodes")?.let { ev ->
                        evHealthUpdate = ev.optInt("healthUpdate", evHealthUpdate)
                        evNewCharacter = ev.optInt("newCharacter", evNewCharacter)
                        evHarvestFinished = ev.optInt("harvestFinished", evHarvestFinished)
                        evUpdateMoney = ev.optInt("updateMoney", evUpdateMoney)
                        evUpdateFame = ev.optInt("updateFame", evUpdateFame)
                        evUpdateReSpecPoints = ev.optInt("updateReSpecPoints", evUpdateReSpecPoints)
                        evPartyJoined = ev.optInt("partyJoined", evPartyJoined)
                        evPartyPlayerJoined = ev.optInt("partyPlayerJoined", evPartyPlayerJoined)
                        evOtherGrabbedLoot = ev.optInt("otherGrabbedLoot", evOtherGrabbedLoot)
                        evFishingFinished = ev.optInt("fishingFinished", evFishingFinished)
                    }
                    json.optJSONObject("opCodes")?.let { op ->
                        opJoin = op.optInt("join", opJoin)
                        opChangeCluster = op.optInt("changeCluster", opChangeCluster)
                        opAuctionGetOffers = op.optInt("auctionGetOffers", opAuctionGetOffers)
                        opAuctionGetRequests = op.optInt("auctionGetRequests", opAuctionGetRequests)
                    }
                    ScanStats.log("Đã đồng bộ cấu hình OTA từ server.")
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                roomPollInFlight.set(false)
            }
        }
    }

    private fun bytesToHex(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    private fun isPartyMember(id: Long, name: String): Boolean {
        if (id == selfObjectId && selfObjectId > 0L) return true
        if (name.isNotEmpty() && name == selfName) return true
        if (name.isNotEmpty() && partyNames.contains(name)) return true
        val guid = playerGuids[id]
        if (!guid.isNullOrEmpty() && partyGuids.contains(guid)) return true
        return false
    }

    fun resolveCityFromCluster(rawCluster: String?): String? {
        val clean = rawCluster?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val base = clean.substringBefore('@').substringBefore('-').trim()
        clusterToCity[base]?.let { return it }
        val lower = clean.lowercase()
        return when {
            lower.contains("blackmarket") || lower.contains("black market") -> "Black Market"
            lower.contains("bridgewatch") -> "Bridgewatch"
            lower.contains("fortsterling") || lower.contains("fort sterling") -> "Fort Sterling"
            lower.contains("lymhurst") -> "Lymhurst"
            lower.contains("martlock") -> "Martlock"
            lower.contains("thetford") -> "Thetford"
            lower.contains("caerleon") -> "Caerleon"
            lower.contains("brecilien") -> "Brecilien"
            else -> null
        }
    }

    fun pollRemoteQuickChecksIfNeeded() {
        val rId = squadRoomId.trim()
        val rSec = squadRoomSecret.trim()
        if (rId.isEmpty() || rSec.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastQuickCheckPollMs < 400L) return
        if (!roomPollInFlight.compareAndSet(false, true)) return
        lastQuickCheckPollMs = now
        roomPollExecutor.execute {
            try {
                val encRoom = java.net.URLEncoder.encode(rId, "UTF-8")
                val encSec = java.net.URLEncoder.encode(rSec, "UTF-8")
                val encGuild = java.net.URLEncoder.encode(selfGuild, "UTF-8")
                val encAlly = java.net.URLEncoder.encode(selfAlliance, "UTF-8")
                val url = URL("https://js-albion-online-scan-5vpc.onrender.com/api/albion-check/recent?since=$lastQuickCheckCreatedAtMs&roomId=$encRoom&roomSecret=$encSec&selfGuild=$encGuild&selfAlliance=$encAlly")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 2000
                    readTimeout = 2000
                    setRequestProperty("x-api-key", CHECK_BOT_API_KEY)
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val srvNap = HashSet<String>()
                    json.optJSONArray("napPlayers")?.let { arr ->
                        for (k in 0 until arr.length()) arr.optString(k, "").trim().lowercase().takeIf { it.isNotEmpty() }?.let { srvNap.add(it) }
                    }
                    json.optJSONArray("napGuilds")?.let { arr ->
                        for (k in 0 until arr.length()) arr.optString(k, "").trim().lowercase().takeIf { it.isNotEmpty() }?.let { srvNap.add(it) }
                    }
                    roomNapTokens.clear()
                    roomNapTokens.addAll(srvNap)
                    val items = json.optJSONArray("items") ?: return@execute
                    var newestCreated = lastQuickCheckCreatedAtMs
                    val receivedAlerts = ArrayList<QuickCheckAlert>()
                    for (i in 0 until items.length()) {
                        val obj = items.optJSONObject(i) ?: continue
                        val created = obj.optLong("createdAtMs", 0L)
                        if (created > newestCreated) newestCreated = created
                        val rep = obj.optString("reporter", "").trim()
                        if (selfName.isNotBlank() && rep.equals(selfName, ignoreCase = true)) continue
                        val gearArr = obj.optJSONArray("equipmentUniqueNames")
                        val gearList = ArrayList<String>()
                        if (gearArr != null) {
                            for (g in 0 until gearArr.length()) {
                                val u = gearArr.optString(g, "").trim()
                                if (u.isNotEmpty()) gearList.add(u)
                            }
                        }
                        val alertItem = QuickCheckAlert(
                            id = obj.optString("id", ""),
                            playerName = obj.optString("playerName", ""),
                            guildName = obj.optString("guildName", ""),
                            allianceName = obj.optString("allianceName", ""),
                            itemPower = obj.optInt("itemPower", 0),
                            estValue = obj.optLong("estValue", 0L),
                            zoneName = obj.optString("zoneName", ""),
                            direction = obj.optString("direction", ""),
                            reporter = rep,
                            equipmentUniqueNames = gearList,
                            receivedAtMs = System.currentTimeMillis(),
                            eventType = obj.optString("eventType", "inspect"),
                            killerName = obj.optString("killerName", "")
                        )
                        if (alertItem.playerName.isNotBlank()) {
                            receivedAlerts.add(alertItem)
                        }
                    }
                    lastQuickCheckCreatedAtMs = newestCreated
                    if (receivedAlerts.isNotEmpty()) {
                        val fmt = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
                        val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                        for (picked in receivedAlerts) {
                            quickCheckAlert = picked
                            val scoutGuid = "scout:${picked.id.ifBlank { "${picked.playerName}:${picked.itemPower}" }}"
                            if (checkLog.none { it.guid == scoutGuid }) {
                                checkLog.add(0, CheckEntry(
                                    guid = scoutGuid,
                                    timeText = timeFmt.format(java.util.Date()),
                                    playerName = "📡 ${picked.playerName} (${picked.reporter.ifBlank { "Scout" }})",
                                    guildName = picked.guildName,
                                    allianceName = picked.allianceName,
                                    itemPower = picked.itemPower,
                                    equipmentUniqueNames = picked.equipmentUniqueNames,
                                    inspectEstValue = picked.estValue
                                ))
                                while (checkLog.size > 50) checkLog.removeAt(checkLog.size - 1)
                            }
                            val allyTag = if (picked.allianceName.isNotBlank()) " [${picked.allianceName}]" else ""
                            val guildTag = if (picked.guildName.isNotBlank()) " [${picked.guildName}]" else ""
                            val dirTag = if (picked.direction.isNotBlank()) " (${picked.direction})" else ""
                            val zoneTag = if (picked.zoneName.isNotBlank()) " · 🗺️ ${picked.zoneName}$dirTag" else ""
                            val repTag = if (picked.reporter.isNotBlank()) " · 👁️ ${picked.reporter}" else ""
                            when (picked.eventType) {
                                "scout_died" -> {
                                    onInspectMessengerAlert?.invoke(
                                        "💀 SCOUT ĐÃ CHẾT · ${picked.reporter.ifBlank { picked.playerName }}",
                                        "🗡️ Killer: ${picked.killerName.ifBlank { "Unknown" }}$zoneTag",
                                        emptyList()
                                    )
                                    ScanStats.log("💀 Scout ${picked.reporter} chết bởi ${picked.killerName}$zoneTag")
                                }
                                "join" -> {
                                    onInspectMessengerAlert?.invoke(
                                        "🟢 JOIN · ${picked.playerName}$allyTag$guildTag$repTag",
                                        "⚔️ ${picked.itemPower} IP$zoneTag",
                                        picked.equipmentUniqueNames
                                    )
                                    ScanStats.log("🟢 Join: ${picked.playerName}$zoneTag")
                                }
                                "out" -> {
                                    onInspectMessengerAlert?.invoke(
                                        "🚪 OUT MAP · ${picked.playerName}$allyTag$guildTag$repTag",
                                        "⚔️ ${picked.itemPower} IP$zoneTag",
                                        picked.equipmentUniqueNames
                                    )
                                    ScanStats.log("🚪 Out map: ${picked.playerName}$zoneTag")
                                }
                                else -> {
                                    onInspectMessengerAlert?.invoke(
                                        "${picked.playerName}$allyTag$guildTag$repTag",
                                        "⚔️ ${picked.itemPower} IP · 💰 ~${fmt.format(picked.estValue)}$zoneTag",
                                        picked.equipmentUniqueNames
                                    )
                                    ScanStats.log("📡 Scout (${picked.reporter}): ${picked.playerName} (${picked.itemPower} IP)")
                                }
                            }
                        }
                        ScanStats.notifyListeners()
                    }
                } else if (conn.responseCode == 403) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    ScanStats.log("⚠️ Phòng từ chối nhận Inspect (403): $err")
                    ScanStats.notifyListeners()
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                roomPollInFlight.set(false)
            }
        }
    }

    fun getActiveQuickCheckAlert(): QuickCheckAlert? {
        val alert = quickCheckAlert ?: return null
        if (System.currentTimeMillis() - alert.receivedAtMs > 15_000L) {
            quickCheckAlert = null
            return null
        }
        return alert
    }

    fun resetSession() {
        // Ghi toàn bộ dữ liệu phiên vào log trước khi làm mới
        val elapsedMin = getElapsedSeconds() / 60L
        val gCount = gatherCount.get()
        val gFame = gatherFame.get()
        val gProfit = getGatherProfit()
        val rFame = redFame.get()
        val yFame = yellowFame.get()
        val silver = silverGained.get()
        val cG = chestGreenCount.get()
        val cB = chestBlueCount.get()
        val cP = chestPurpleCount.get()
        val cY = chestGoldCount.get()
        val totalChestProfit = chestLog.filter { it.quality != "PENDING" }.sumOf { it.getEstimatedProfit() }
        val totalLoot = lootLog.size
        val partyCount = getPartyCombatMembers(20).size
        val hasAnyData = gCount > 0L || rFame > 0L || yFame > 0L || silver > 0L || totalLoot > 0 || (cG + cB + cP + cY) > 0L || partyCount > 0
        if (hasAnyData) {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val summary = buildString {
                appendLine("🕒 [$stamp] KẾT THÚC PHIÊN (${elapsedMin}p · ${MapRepository.currentZoneName})")
                appendLine("⛏️ Gather: $gCount · Fame Gather: $gFame · Profit: $gProfit Silver")
                appendLine("📦 Rương: 🟢$cG 🔵$cB 🟣$cP 🟡$cY · Tổng Profit Rương: $totalChestProfit Silver")
                appendLine("⭐ Fame Đỏ: $rFame · Fame Vàng: $yFame · 💰 Silver: $silver · 🎒 Loot: $totalLoot dòng")
            }.trimEnd()
            DailyStatsRepository.appendSessionLog(summary)
        } else {
            DailyStatsRepository.flushNow()
        }

        sessionStartMs = System.currentTimeMillis()
        combatStartMs = 0L
        activeCombatMs = 0L
        lastCombatEventMs = 0L
        redFame.set(0L)
        yellowFame.set(0L)
        gatherFame.set(0L)
        gatherCount.set(0L)
        fishingCount.set(0L)
        fishingFame.set(0L)
        silverGained.set(0L)
        gatherItems.clear()
        lootLog.clear()
        chestLog.clear()
        chestGreenCount.set(0L)
        chestBlueCount.set(0L)
        chestPurpleCount.set(0L)
        chestGoldCount.set(0L)
        chestByObjectId.clear()
        checkLog.clear()
        farmRunHistory.clear()
        currentFarmRun = null
        lastOpenedChestId = 0L
        lastOpenedChestMs = 0L
        combatStats.clear()
        ScanStats.log("💾 Đã lưu log phiên trước khi làm mới!")
        ScanStats.notifyListeners()
    }

    fun getActiveCheckLog(limit: Int = 30): List<CheckEntry> {
        val now = System.currentTimeMillis()
        val expired = checkLog.filter { it.leftRangeAtMs > 0L && now - it.leftRangeAtMs >= 30_000L }
        if (expired.isNotEmpty()) {
            checkLog.removeAll(expired)
        }
        return checkLog.take(limit)
    }

    fun getActiveChestLog(limit: Int = 25): List<ChestEntry> {
        val now = System.currentTimeMillis()
        val expired = chestLog.filter { it.quality == "PENDING" && it.leftRangeAtMs > 0L && now - it.leftRangeAtMs >= 10_000L }
        if (expired.isNotEmpty()) {
            for (c in expired) {
                chestLog.remove(c)
                chestByObjectId.remove(c.objectId)
            }
        }
        return chestLog.take(limit)
    }

    fun getElapsedSeconds(): Long = ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(1L)

    fun getCombatSeconds(): Long {
        if (activeCombatMs <= 0L) return 1L
        return (activeCombatMs / 1000L).coerceAtLeast(1L)
    }

    private fun inferRoleFromWeapon(weaponUid: String?): String {
        val u = weaponUid?.uppercase().orEmpty()
        if (u.isEmpty()) return "⚔️DPS"
        return when {
            u.contains("HOLY") || u.contains("NATURESTAFF") -> "💚Heal"
            u.contains("MACE") || u.contains("HAMMER") || u.contains("QUARTERSTAFF") || u.contains("INCUBUS") -> "🛡️Tank"
            u.contains("ARCANE") || u.contains("ENIGMATIC") || u.contains("LOCUS") || u.contains("CURSE") || u.contains("DAMNATION") -> "✨Supp"
            else -> "⚔️DPS"
        }
    }

    fun inferPlainRoleFromWeapon(weaponUniqueName: String?): String {
        val u = weaponUniqueName?.uppercase().orEmpty()
        if (u.isEmpty()) return "DPS"
        return when {
            u.contains("HOLY") || u.contains("NATURESTAFF") -> "Heal"
            u.contains("MACE") || u.contains("HAMMER") || u.contains("QUARTERSTAFF") || u.contains("INCUBUS") -> "Tank"
            u.contains("ARCANE") || u.contains("ENIGMATIC") || u.contains("LOCUS") || u.contains("CURSE") || u.contains("DAMNATION") -> "Supp"
            else -> "DPS"
        }
    }

    fun getPlayerRolePlain(playerName: String): String {
        val guid = playerProfilesByGuid.entries.firstOrNull { it.value.name.equals(playerName, ignoreCase = true) }?.key
        val weapon = guid?.let { playerEquipByGuid[it]?.firstOrNull() }
        return inferPlainRoleFromWeapon(weapon)
    }

    private fun estimateIpFromEquip(eq: List<String>): Int {
        if (eq.isEmpty()) return 0
        var sum = 0
        var cnt = 0
        for (uid in eq.take(6)) {
            val m = Regex("^T(\\d)_.*?(?:@(\\d))?$").find(uid.uppercase()) ?: continue
            val tier = m.groupValues[1].toIntOrNull() ?: continue
            val ench = m.groupValues[2].toIntOrNull() ?: 0
            sum += (tier + 3) * 100 + ench * 100 + 150
            cnt++
        }
        return if (cnt > 0) sum / cnt else 0
    }

    fun getPartyRoster(limit: Int = 12): List<PartyRosterEntry> {
        val names = LinkedHashSet<String>()
        if (selfName.isNotEmpty()) names.add(selfName)
        names.addAll(partyNames)
        val out = ArrayList<PartyRosterEntry>()
        for (n in names.take(limit)) {
            val guid = playerProfilesByGuid.entries.firstOrNull { it.value.name.equals(n, ignoreCase = true) }?.key
            val eq = guid?.let { playerEquipByGuid[it] }.orEmpty()
            val weapon = eq.firstOrNull()
            val exactIp = guid?.let { playerIpByGuid[it] } ?: 0
            val ip = if (exactIp > 0) exactIp else estimateIpFromEquip(eq)
            out.add(PartyRosterEntry(n, inferRoleFromWeapon(weapon), ip, eq))
        }
        return out
    }

    fun getTotalFame(): Long = redFame.get() + yellowFame.get()

    fun getFamePerHour(): Long = (getTotalFame() * 3600L) / getElapsedSeconds()

    fun getSilverPerHour(): Long = (silverGained.get() * 3600L) / getElapsedSeconds()

    fun getGatherProfit(): Long {
        var total = 0L
        for (item in gatherItems.values) {
            val unitPrice = ItemRepository.getCachedPrice(item.uniqueName)
            if (unitPrice > 0L) {
                total += unitPrice * item.quantity
            }
        }
        return total
    }

    fun getGatherProfitPerHour(): Long = (getGatherProfit() * 3600L) / getElapsedSeconds()

    fun getTopGatheredItems(limit: Int = 5): List<GatherItemStats> {
        return gatherItems.values
            .sortedByDescending { it.quantity * ItemRepository.getCachedPrice(it.uniqueName).coerceAtLeast(1L) }
            .take(limit)
    }

    fun getSelfLootLog(limit: Int = 25): List<LootEntry> = lootLog.filter { it.isSelf }.take(limit)

    fun getOtherLootLog(limit: Int = 25): List<LootEntry> = lootLog.filter { !it.isSelf }.take(limit)

    fun getPartyCombatMembers(limit: Int = 5): List<CombatMemberStats> {
        val merged = LinkedHashMap<String, CombatMemberStats>()
        for (m in combatStats.values) {
            if (!m.isParty || (m.damage <= 0L && m.healing <= 0L)) continue
            val key = m.name.trim().lowercase()
            val prev = merged[key]
            if (prev == null) {
                merged[key] = m.copy()
            } else {
                prev.damage += m.damage
                prev.healing += m.healing
                prev.activeCombatMs = maxOf(prev.activeCombatMs, m.activeCombatMs)
            }
        }
        return merged.values.sortedByDescending { it.damage + it.healing }.take(limit)
    }

    fun getOtherCombatMembers(limit: Int = 5): List<CombatMemberStats> {
        val partyKeys = combatStats.values.filter { it.isParty }.map { it.name.trim().lowercase() }.toSet()
        val merged = LinkedHashMap<String, CombatMemberStats>()
        for (m in combatStats.values) {
            if (m.isParty || (m.damage <= 0L && m.healing <= 0L)) continue
            val key = m.name.trim().lowercase()
            if (partyKeys.contains(key)) continue
            val prev = merged[key]
            if (prev == null) {
                merged[key] = m.copy()
            } else {
                prev.damage += m.damage
                prev.healing += m.healing
                prev.activeCombatMs = maxOf(prev.activeCombatMs, m.activeCombatMs)
            }
        }
        return merged.values.sortedByDescending { it.damage + it.healing }.take(limit)
    }

    fun getTopDamageMembers(limit: Int = 8): List<CombatMemberStats> {
        return combatStats.values
            .filter { it.damage > 0L || it.healing > 0L }
            .sortedByDescending { it.damage + it.healing }
            .take(limit)
    }

    fun handleDecodedMessage(
        msg: Protocol18Decoder.DecodedMessage,
        onMarketPrice: ((MarketPriceUpdate) -> Unit)? = null
    ) {
        val p = msg.params
        if (msg.msgType == 2) {
            val opCode = (p[253] as? Number)?.toInt() ?: msg.code
            if (opCode == 22) {
                handleSelfMoveRequest(p)
            } else if (opCode == opInventoryMoveItem) {
                handleInventoryMoveItemRequest(p)
            } else if (opCode in 140..152) {
                handleInspectRequest(p)
            }
            return
        }

        if (msg.msgType == 3) {
            val opCode = (p[253] as? Number)?.toInt() ?: msg.code
            if (opCode != opJoin && opCode != opChangeCluster && opCode != opGetCharacterEquipment) {
                val summary = p.entries.filter { it.key != 253 && it.key != 252 }
                    .joinToString(",") { "${it.key}:${it.value?.javaClass?.simpleName}" }
                android.util.Log.d("JSTOOL_MKT", "op=$opCode keys=[$summary]")
                if (opCode == 95) {
                    val p1 = (p[1] as? List<*>)
                    val p2 = (p[2] as? List<*>)
                    android.util.Log.d("JSTOOL_MKT", "op95 p1(${p1?.size})=${p1?.firstOrNull()?.toString()?.take(120)} p2(${p2?.size})=${p2?.firstOrNull()?.toString()?.take(120)}")
                }
            }
            when (opCode) {
                opJoin -> handleJoinResponse(p)
                opChangeCluster -> handleChangeClusterResponse(p)
                opAuctionGetOffers, 81, 89 -> handleAuctionResponse(p, isRequest = false, onMarketPrice = onMarketPrice)
                opAuctionGetRequests, 82, 90 -> handleAuctionResponse(p, isRequest = true, onMarketPrice = onMarketPrice)
                opGetCharacterEquipment -> handleInspectEquipmentResponse(p)
                else -> {
                    val p0List = p[0] as? List<*>
                    val firstOrder = p0List?.firstOrNull() as? String
                    if (firstOrder != null && firstOrder.contains("UnitPriceSilver") && firstOrder.contains("ItemTypeId")) {
                        handleAuctionResponse(p, isRequest = firstOrder.contains("\"request\""), onMarketPrice = onMarketPrice)
                    } else {
                        val g0 = bytesToHex(p[0] as? ByteArray)
                        if (g0.length == 32 && (opCode in 140..152 || extractIntArray(p[1]).size >= 8)) {
                            handleInspectEquipmentResponse(p)
                        }
                    }
                }
            }
            return
        }

        if (msg.msgType == 4) {
            val eventCode = (p[252] as? Number)?.toInt() ?: msg.code
            when (eventCode) {
                evLeave -> handleLeave(p)
                evMove -> handleMove(p)
                evNewCharacter -> handleNewCharacter(p)
                evDied -> handleDied(p)
                evCharacterEquipmentChanged -> handleCharacterEquipmentChanged(p)
                evNewEquipmentItem, evNewSimpleItem -> handleDiscoveredItem(p)
                evNewLoot -> handleNewLoot(p)
                evNewLootChest, evNewTreasureChest, evNewMatchLootChest -> handleNewLootChest(p)
                evUpdateLootChest -> handleUpdateLootChest(p)
                evAttachItemContainer -> handleAttachItemContainer(p)
                evDetachItemContainer -> handleDetachItemContainer(p)
                evPartyJoined -> handlePartyJoined(p)
                evPartyPlayerJoined -> handlePartyPlayerJoined(p)
                evHealthUpdate -> handleHealthUpdate(p)
                evHarvestFinished -> handleHarvestFinished(p)
                evFishingFinished -> handleFishingFinished(p)
                evInventoryPutItem -> handleInventoryPutItem(p)
                evUpdateFame -> handleUpdateFame(p)
                evUpdateReSpecPoints -> handleUpdateReSpecPoints(p)
                evUpdateMoney -> handleUpdateMoney(p)
                evOtherGrabbedLoot -> handleGrabbedLoot(p)
                evNewTunnelExit, evNewTunnelExitTemp -> handleTunnelExit(p)
                evNewMistsCityRoadsEntrance -> handleBrecilienPortal()
                evNewOrbObject, evOrbUpdate -> handlePublicVortex(p)
                evOrbClaimed, evOrbReset -> handlePublicVortexClaimed(p)
                evLootChestOpened -> handleLootChestOpened(p)
                evNewPowerCrystal, evMinimapCrystalMarker -> handlePublicPowerCore(p)
                evLocalTreasuresUpdate -> handleLocalTreasuresUpdate(p, replaceSnapshot = true)
                evMinimapPositionMarkers, evLootProtectedMinimap -> handleLocalTreasuresUpdate(p, replaceSnapshot = false)
            }
        }
    }

    private fun recordGatheredItem(itemIndex: Int, quantity: Long, isFishing: Boolean = false) {
        if (itemIndex <= 0 || quantity <= 0L) return
        val entry = ItemRepository.getEntry(itemIndex)
        val uniqueName = entry?.uniqueName ?: "ITEM_$itemIndex"
        val displayName = ItemRepository.getDisplayName(itemIndex)

        lastGatherActionMs = System.currentTimeMillis()
        gatherCount.addAndGet(quantity)
        if (isFishing) fishingCount.addAndGet(quantity)
        val stats = gatherItems.computeIfAbsent(uniqueName) {
            GatherItemStats(uniqueName, displayName, isFishing = isFishing)
        }
        stats.quantity += quantity
        if (isFishing) stats.isFishing = true

        val cachedUnit = ItemRepository.getCachedPrice(uniqueName)
        DailyStatsRepository.addGather(quantity, cachedUnit * quantity)
        DailyStatsRepository.addGatherItem(uniqueName, displayName, quantity)

        if (entry != null) {
            ItemRepository.fetchEstimatedPriceAsync(entry.uniqueName) {
                if (cachedUnit == 0L) {
                    val fetchedUnit = ItemRepository.getCachedPrice(entry.uniqueName)
                    if (fetchedUnit > 0L) {
                        DailyStatsRepository.addGather(0L, fetchedUnit * quantity)
                    }
                }
                ScanStats.notifyListeners()
            }
        }
        ScanStats.notifyListeners()
    }

    private fun handleHarvestFinished(p: Map<Int, Any?>) {
        val userObjId = (p[0] as? Number)?.toLong() ?: return
        if (selfObjectId > 0L && userObjId != selfObjectId) return
        val itemId = (p[4] as? Number)?.toInt() ?: return
        val std = (p[5] as? Number)?.toLong() ?: 0L
        val bonus = (p[6] as? Number)?.toLong() ?: 0L
        val prem = (p[7] as? Number)?.toLong() ?: 0L
        val total = (std + bonus + prem).coerceAtLeast(1L)
        recordGatheredItem(itemId, total)
    }

    private fun handleFishingFinished(p: Map<Int, Any?>) {
        val success = (p[1] as? Boolean) ?: true
        if (!success) return
        val now = System.currentTimeMillis()
        lastFishingFinishedMs = now
        lastGatherActionMs = now
        // Nếu gói FishingFinished mang sẵn itemId ở param[2] hoặc param[3]
        val fishItemId = (p[2] as? Number)?.toInt() ?: (p[3] as? Number)?.toInt()
        if (fishItemId != null && fishItemId > 0 && ItemRepository.getEntry(fishItemId) != null) {
            recordGatheredItem(fishItemId, 1L, isFishing = true)
        }
    }

    private fun handleInventoryPutItem(p: Map<Int, Any?>) {
        val objOrItemId = (p[0] as? Number)?.toLong() ?: 0L
        val targetGuid = bytesToHex(p[2] as? ByteArray)
        if (targetGuid.isNotEmpty() && selfInventoryGuid.isEmpty()) {
            selfInventoryGuid = targetGuid
        }

        // 1) Bắt nhanh Loot cá nhân (Quick Loot trên mobile hoặc kéo từ xác/rương vào túi)
        var handledAsLoot = false
        if (objOrItemId > 0L) {
            val sourceFromLoot = lootContainerItems.remove(objOrItemId)
            val containerObjId = lootContainerObjectIds.remove(objOrItemId)
            val discovered = discoveredItems[objOrItemId]
            if (sourceFromLoot != null && discovered != null) {
                handledAsLoot = true
                val uniqueName = ItemRepository.getUniqueName(discovered.itemIndex).orEmpty()
                val displayName = ItemRepository.getDisplayName(discovered.itemIndex)
                recordChestItem(containerObjId, "obj_$objOrItemId", uniqueName, discovered.quantity)
                addLootEntry(
                    looter = selfName.ifEmpty { "Tôi" },
                    itemName = displayName,
                    uniqueName = uniqueName,
                    quantity = discovered.quantity,
                    source = sourceFromLoot,
                    isSelf = true
                )
            }
        }

        // 2) Bắt cá/rong biển/rương câu/tome vừa câu vào túi trong vòng 5 giây sau FishingFinished
        if (handledAsLoot || System.currentTimeMillis() - lastFishingFinishedMs > 5_000L) return
        val discoveredFish = if (objOrItemId > 0L) discoveredItems[objOrItemId] else null
        if (discoveredFish != null) {
            val uid = ItemRepository.getUniqueName(discoveredFish.itemIndex) ?: ""
            if (isFishingCatchUniqueName(uid)) {
                recordGatheredItem(discoveredFish.itemIndex, discoveredFish.quantity.toLong().coerceIn(1L, 20L), isFishing = true)
                return
            }
        }
        val itemId = (p[1] as? Number)?.toInt() ?: (p[2] as? Number)?.toInt() ?: return
        val qty = ((p[2] as? Number)?.toLong() ?: (p[3] as? Number)?.toLong() ?: 1L).coerceIn(1L, 20L)
        val uid = ItemRepository.getUniqueName(itemId) ?: return
        if (isFishingCatchUniqueName(uid)) {
            recordGatheredItem(itemId, qty, isFishing = true)
        }
    }

    private fun isFishingCatchUniqueName(uid: String): Boolean {
        return uid.contains("_FISH_") ||
            uid.contains("_SEAWEED") ||
            uid.contains("TREASURE") ||
            uid.contains("FISHING") ||
            uid.contains("_JOURNAL_FISHING") ||
            uid.contains("_TOME_")
    }

    private fun handleJoinResponse(p: Map<Int, Any?>) {
        val userObjId = (p[0] as? Number)?.toLong()
        val guidHex = bytesToHex(p[1] as? ByteArray)
        val username = (p[2] as? String)?.trim()
        if (userObjId != null && !username.isNullOrEmpty()) {
            selfObjectId = userObjId
            selfName = username
            playerNames[userObjId] = username
            if (guidHex.isNotEmpty()) {
                playerGuids[userObjId] = guidHex
                partyGuids.add(guidHex)
            }
            partyNames.add(username)
            combatStats[userObjId]?.let {
                it.name = username
                it.isParty = true
            }
        }

        val mapIndex = p[8]?.toString()
        val zoneNode = MapRepository.onEnteredCluster(mapIndex)
        val city = resolveCityFromCluster(mapIndex)
        if (city != null) {
            ScanStats.currentCity = city
            ScanStats.log("Tự động nhận diện: $city")
        } else if (zoneNode != null) {
            ScanStats.log("📍 Map: ${zoneNode.name}")
        }

        val rawSilver = (p[33] as? Number)?.toLong()
        if (rawSilver != null && rawSilver > 0L) {
            lastKnownSilver = rawSilver / 10_000L
        }
        val myGuild = (p[58] as? String)?.trim().orEmpty()
        if (myGuild.isNotEmpty()) selfGuild = myGuild
        val myAlly = (p[79] as? String)?.trim().orEmpty()
        if (myAlly.isNotEmpty()) selfAlliance = myAlly
        extractPos(p[9])?.let { (x, y) ->
            selfPosX = x
            selfPosY = y
            hasSelfPos = true
        }
        ScanStats.notifyListeners()
    }

    private fun handleSelfMoveRequest(p: Map<Int, Any?>) {
        extractPos(p[1])?.let { (x, y) ->
            selfPosX = x
            selfPosY = y
            hasSelfPos = true
        }
    }

    private fun extractMoveBytesPos(raw: Any?): Pair<Double, Double>? {
        val b = raw as? ByteArray ?: return null
        if (b.size < 17) return null
        return try {
            val bb = java.nio.ByteBuffer.wrap(b, 9, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val x = bb.float.toDouble()
            val y = bb.float.toDouble()
            if (x.isFinite() && y.isFinite() && kotlin.math.abs(x) <= 1000.0 && kotlin.math.abs(y) <= 1000.0 && (x != 0.0 || y != 0.0)) x to y else null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractPos(raw: Any?): Pair<Double, Double>? {
        return when (raw) {
            is ByteArray -> extractMoveBytesPos(raw)
            is FloatArray -> if (raw.size >= 2) raw[0].toDouble() to raw[1].toDouble() else null
            is DoubleArray -> if (raw.size >= 2) raw[0] to raw[1] else null
            is List<*> -> if (raw.size >= 2) {
                val x = (raw[0] as? Number)?.toDouble() ?: return null
                val y = (raw[1] as? Number)?.toDouble() ?: return null
                x to y
            } else null
            else -> null
        }
    }

    private fun formatPositionLabel(x: Double, y: Double): String {
        val custom = customScoutPos.trim()
        if (custom.isNotEmpty()) return custom
        val east = x + y
        val north = y - x
        val dist = kotlin.math.hypot(east, north)
        if (dist < 90.0) return "midle"
        var deg = Math.toDegrees(kotlin.math.atan2(north, east))
        if (deg < 0.0) deg += 360.0
        val dir = when {
            deg < 22.5 || deg >= 337.5 -> "E"
            deg < 67.5 -> "NE"
            deg < 112.5 -> "N"
            deg < 157.5 -> "NW"
            deg < 202.5 -> "W"
            deg < 247.5 -> "SW"
            deg < 292.5 -> "S"
            else -> "SE"
        }
        val ring = if (dist < 190.0) "around" else "near"
        return "$ring $dir"
    }

    fun currentCompassDirection(): String {
        val custom = customScoutPos.trim()
        if (custom.isNotEmpty()) return custom
        if (!hasSelfPos) return ""
        return formatPositionLabel(selfPosX, selfPosY)
    }

    private fun handleChangeClusterResponse(p: Map<Int, Any?>) {
        val now = System.currentTimeMillis()
        hasSelfPos = false
        trackedEnemies.clear()
        for (c in checkLog) {
            if (c.leftRangeAtMs == 0L) c.leftRangeAtMs = now
        }
        playerNames.clear()
        playerGuids.clear()
        lootBodies.clear()
        itemContainers.clear()
        lootContainerItems.clear()
        chestByObjectId.clear()
        if (discoveredItems.size > 500) discoveredItems.clear()
        if (selfObjectId > 0L && selfName.isNotEmpty()) {
            playerNames[selfObjectId] = selfName
        }

        val clusterRaw = p[0]?.toString()
        val zoneNode = MapRepository.onEnteredCluster(clusterRaw)
        updateFarmRunOnCluster(clusterRaw, zoneNode)
        val city = resolveCityFromCluster(clusterRaw)
        if (city != null) {
            ScanStats.currentCity = city
            ScanStats.log("Đã di chuyển tới: $city")
            ScanStats.notifyListeners()
        } else if (zoneNode != null) {
            ScanStats.log("📍 Đang ở: ${zoneNode.name}")
            ScanStats.notifyListeners()
        }
    }

    private fun updateFarmRunOnCluster(rawCluster: String?, zoneNode: MapRepository.ZoneNode?) {
        val raw = rawCluster?.uppercase().orEmpty()
        val runType = when {
            raw.contains("CORRUPTED") -> "Corrupted"
            raw.contains("MISTS") -> "Mists"
            raw.contains("HELLGATE") -> "Hellgate"
            raw.contains("EXPEDITION") -> "Expedition"
            zoneNode?.type == "STATIC" || raw.contains("DNG-") -> "Dungeon"
            zoneNode?.type == "AVA" -> "Avalon Road"
            else -> ""
        }
        val now = System.currentTimeMillis()
        if (runType.isNotEmpty()) {
            val runName = zoneNode?.name ?: rawCluster?.substringAfter('@')?.takeIf { it.isNotBlank() } ?: runType
            val cur = currentFarmRun
            if (cur == null || (cur.runName != runName && cur.runType != runType)) {
                finalizeCurrentFarmRun(now)
                currentFarmRun = FarmRunEntry(
                    id = "${now}_$runName",
                    runName = runName,
                    runType = runType,
                    startMs = now
                )
            }
        } else {
            finalizeCurrentFarmRun(now)
        }
    }

    private fun finalizeCurrentFarmRun(now: Long) {
        val cur = currentFarmRun ?: return
        currentFarmRun = null
        if (cur.fame <= 0L && cur.silver <= 0L && cur.chests <= 0 && cur.lootCount <= 0) return
        cur.endMs = now
        farmRunHistory.add(0, cur)
        while (farmRunHistory.size > 20) {
            farmRunHistory.removeAt(farmRunHistory.lastIndex)
        }
    }

    private fun handleTunnelExit(p: Map<Int, Any?>) {
        val linkedDest = MapRepository.onSawTunnelExit(p)
        if (!linkedDest.isNullOrEmpty()) {
            ScanStats.log("🟣 Nối cổng Ava: ${MapRepository.currentZoneName} ↔ $linkedDest")
            ScanStats.notifyListeners()
        }
    }

    private fun handleBrecilienPortal() {
        if (MapRepository.markBrecilienPortalInCurrentZone()) {
            ScanStats.log("🌀 Phát hiện cổng về Brecilien tại ${MapRepository.currentZoneName}!")
            ScanStats.notifyListeners()
        }
    }

    private fun parseObjectiveStrength(p: Map<Int, Any?>): String {
        for (s in MapRepository.extractAllStrings(p)) {
            val u = s.uppercase()
            when {
                u.contains("LEGENDARY") || u.contains("GOLD") || u.contains("LEVEL_4") -> return "🟡 Gold"
                u.contains("RARE") || u.contains("PURPLE") || u.contains("LEVEL_3") -> return "🟣 Purple"
                u.contains("UNCOMMON") || u.contains("BLUE") || u.contains("LEVEL_2") -> return "🔵 Blue"
                u.contains("COMMON") || u.contains("STANDARD") || u.contains("GREEN") || u.contains("LEVEL_1") -> return "🟢 Green"
            }
        }
        val candidates = listOfNotNull(
            (p[1] as? Number)?.toInt(),
            (p[2] as? Number)?.toInt(),
            (p[3] as? Number)?.toInt(),
            (p[4] as? Number)?.toInt(),
            (p[5] as? Number)?.toInt()
        )
        for (v in candidates) {
            when (v) {
                1 -> return "🟢 Green"
                2 -> return "🔵 Blue"
                3 -> return "🟣 Purple"
                4 -> return "🟡 Gold"
            }
        }
        return ""
    }

    private fun handlePublicVortex(p: Map<Int, Any?>) {
        val objId = (p[0] as? Number)?.toLong() ?: 0L
        val st = parseObjectiveStrength(p)
        val unlockMs = MapRepository.extractDotNetUnlockTimeMs(p)
        val label = if (st.isNotEmpty()) "Energy Vortex · Strength: $st" else "Energy Vortex"
        MapRepository.recordPublicObjective("vortex_$objId", "🌀", label, unlockMs)
        ScanStats.log("🌀 Map có $label")
        ScanStats.notifyListeners()
    }

    private fun handlePublicVortexClaimed(p: Map<Int, Any?>) {
        val objId = (p[0] as? Number)?.toLong() ?: return
        MapRepository.removePublicObjective("vortex_$objId")
        ScanStats.notifyListeners()
    }

    private fun handleLootChestOpened(p: Map<Int, Any?>) {
        val objId = (p[0] as? Number)?.toLong() ?: return
        MapRepository.removePublicObjective("chest_$objId")
        ScanStats.notifyListeners()
    }

    private fun handlePublicPowerCore(p: Map<Int, Any?>) {
        val objId = (p[0] as? Number)?.toLong() ?: 0L
        val st = parseObjectiveStrength(p)
        val unlockMs = MapRepository.extractDotNetUnlockTimeMs(p)
        val label = if (st.isNotEmpty()) "Power Core · Strength: $st" else "Power Core"
        MapRepository.recordPublicObjective("core_$objId", "⚡", label, unlockMs)
        ScanStats.log("⚡ Map có $label")
        ScanStats.notifyListeners()
    }

    private fun classifyObjectiveString(raw: String): Pair<String, String>? {
        val u = raw.uppercase()
        if (u.length < 3 || u.startsWith("TNL-") || MapRepository.findClusterId(raw) != null) return null

        val tierFromRegex = Regex("(?:^|_)T([4-8])(?:_|$)|TIER\\s*([4-8])").find(u)
        var tierNum = tierFromRegex?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()

        val enchant = when {
            u.contains("LEVEL4") || u.contains("LEVEL_4") || u.contains("@4") || u.contains(".4") || u.contains("PRISTINE") -> ".4"
            u.contains("LEVEL3") || u.contains("LEVEL_3") || u.contains("@3") || u.contains(".3") || u.contains("EXCEPTIONAL") -> ".3"
            u.contains("LEVEL2") || u.contains("LEVEL_2") || u.contains("@2") || u.contains(".2") || u.contains("RARE") -> ".2"
            u.contains("LEVEL1") || u.contains("LEVEL_1") || u.contains("@1") || u.contains(".1") || u.contains("UNCOMMON") -> ".1"
            else -> ""
        }

        // Nhận diện Node tài nguyên công khai trên bản đồ M (Ore / Wood / Fiber / Hide / Stone + tên nguyên liệu)
        val resPair: Pair<String, String>? = when {
            u.contains("ORE") || u.contains("IRON") || u.contains("TITANIUM") || u.contains("RUNITE") || u.contains("METEORITE") || u.contains("ADAMANTIUM") -> {
                if (tierNum.isEmpty()) tierNum = when {
                    u.contains("ADAMANTIUM") -> "8"; u.contains("METEORITE") -> "7"; u.contains("RUNITE") -> "6"
                    u.contains("TITANIUM") -> "5"; u.contains("IRON") -> "4"; else -> ""
                }
                "⛏️" to "Ore"
            }
            u.contains("WOOD") || u.contains("LOGS") || u.contains("PINE") || u.contains("CEDAR") || u.contains("BLOODOAK") || u.contains("ASHEN") || u.contains("WHITEWOOD") -> {
                if (tierNum.isEmpty()) tierNum = when {
                    u.contains("WHITEWOOD") -> "8"; u.contains("ASHEN") -> "7"; u.contains("BLOODOAK") -> "6"
                    u.contains("CEDAR") -> "5"; u.contains("PINE") -> "4"; else -> ""
                }
                "🪵" to "Wood"
            }
            u.contains("FIBER") || u.contains("HEMP") || u.contains("SKYFLOWER") || u.contains("AMBERLEAF") || u.contains("SUNFLAX") || u.contains("GHOSTHEMP") -> {
                if (tierNum.isEmpty()) tierNum = when {
                    u.contains("GHOSTHEMP") -> "8"; u.contains("SUNFLAX") -> "7"; u.contains("AMBERLEAF") -> "6"
                    u.contains("SKYFLOWER") -> "5"; u.contains("HEMP") -> "4"; else -> ""
                }
                "🌿" to "Fiber"
            }
            u.contains("HIDE") || u.contains("LEATHER") || u.contains("STAG") || u.contains("BOAR") || u.contains("MAMMOTH") -> {
                "🦊" to "Hide"
            }
            u.contains("ROCK") || u.contains("STONE") || u.contains("TRAVERTINE") || u.contains("GRANITE") || u.contains("SLATE") || u.contains("BASALT") || u.contains("MARBLE") -> {
                if (tierNum.isEmpty()) tierNum = when {
                    u.contains("MARBLE") -> "8"; u.contains("BASALT") -> "7"; u.contains("SLATE") -> "6"
                    u.contains("GRANITE") -> "5"; u.contains("TRAVERTINE") -> "4"; else -> ""
                }
                "🪨" to "Stone"
            }
            else -> null
        }
        if (resPair != null) {
            val te = when {
                tierNum.isNotEmpty() && enchant.isNotEmpty() -> " $tierNum$enchant"
                tierNum.isNotEmpty() -> " T$tierNum"
                enchant.isNotEmpty() -> " $enchant"
                else -> ""
            }
            return resPair.first to "${resPair.second}$te"
        }

        val q = when {
            u.contains("LEGENDARY") || u.contains("GOLD") -> "🟡 Gold"
            u.contains("RARE") || u.contains("PURPLE") -> "🟣 Purple"
            u.contains("UNCOMMON") || u.contains("BLUE") -> "🔵 Blue"
            u.contains("COMMON") || u.contains("STANDARD") || u.contains("GREEN") -> "🟢 Green"
            else -> ""
        }
        if (u.contains("CORE") || u.contains("CRYSTAL")) {
            return "⚡" to if (q.isNotEmpty()) "Power Core · Strength: $q" else "Power Core"
        }
        if (u.contains("ORB") || u.contains("VORTEX")) {
            return "🌀" to if (q.isNotEmpty()) "Energy Vortex · Strength: $q" else "Energy Vortex"
        }
        if (u.contains("CHEST") || u.contains("TREASURE")) {
            val chestSize = when {
                u.contains("LARGE") || u.contains("BIG") || u.contains("MAJOR") || u.contains("GROUP") -> "Large Chest"
                u.contains("MEDIUM") || u.contains("MID") -> "Medium Chest"
                u.contains("SMALL") || u.contains("MINOR") || u.contains("SOLO") -> "Small Chest"
                u.contains("BOOK") -> "Book Chest"
                else -> "Treasure Chest"
            }
            return "📦" to listOf(chestSize, q).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        return null
    }

    private fun handleLocalTreasuresUpdate(p: Map<Int, Any?>, replaceSnapshot: Boolean) {
        if (replaceSnapshot) {
            MapRepository.removePublicObjectivesByPrefix("local_")
        }
        val now = System.currentTimeMillis()
        val strings = MapRepository.extractAllStrings(p)
        val times = MapRepository.extractDotNetUnlockTimesMs(p)
        var added = 0
        strings.forEachIndexed { idx, s ->
            val pair = classifyObjectiveString(s) ?: return@forEachIndexed
            val unlockMs = times.getOrNull(idx) ?: times.firstOrNull() ?: 0L
            val key = "local_${idx}_${pair.second}"
            MapRepository.recordPublicObjective(key, pair.first, pair.second, unlockMs)
            added++
        }
        if (added == 0 && times.isNotEmpty()) {
            times.forEachIndexed { idx, unlockMs ->
                val isTimedChest = unlockMs > now
                val icon = if (isTimedChest) "📦" else "⛏️"
                val title = if (isTimedChest) "Chest" else "Node"
                MapRepository.recordPublicObjective("local_ev_$idx", icon, title, unlockMs)
            }
            added = times.size
        }
        if (added > 0 || replaceSnapshot) ScanStats.notifyListeners()
    }

    private fun handleAuctionResponse(
        p: Map<Int, Any?>,
        isRequest: Boolean,
        onMarketPrice: ((MarketPriceUpdate) -> Unit)?
    ) {
        val rawOrders: List<*>? = (p[0] as? List<*>) ?: (p[0] as? Array<*>)?.toList()
        if (rawOrders == null) {
            ScanStats.log("⚠️ Gói chợ op=${if (isRequest) 82 else 81} p[0]=${p[0]?.javaClass?.simpleName}")
            return
        }
        android.util.Log.d("JSTOOL_MKT", "handleAuction size=${rawOrders.size} raw0=${rawOrders.firstOrNull()?.toString()?.take(180)}")
        val offersByKey = HashMap<String, Long>()
        val requestsByKey = HashMap<String, Long>()
        val offerAmtByKey = HashMap<String, Int>()
        val offerCntByKey = HashMap<String, Int>()
        val reqAmtByKey = HashMap<String, Int>()
        val reqCntByKey = HashMap<String, Int>()

        for (entry in rawOrders) {
            val jsonStr = entry as? String ?: continue
            try {
                val obj = JSONObject(jsonStr)
                val itemId = obj.optString("ItemTypeId", "").trim()
                val quality = obj.optInt("QualityLevel", 1)
                if (itemId.isEmpty() || quality != 1) continue

                val rawPrice = obj.optLong("UnitPriceSilver", 0L)
                val silverPrice = if (rawPrice >= 10_000L) rawPrice / 10_000L else rawPrice
                if (silverPrice <= 0L) continue
                val amount = obj.optInt("Amount", 1).coerceAtLeast(1)

                val locRaw = obj.optString("LocationId", "").trim()
                val locCity = resolveCityFromCluster(locRaw)
                if (locCity != null) ScanStats.currentCity = locCity
                val city = locCity ?: ScanStats.currentCity.takeIf { it.isNotBlank() && it != "Đang nhận diện..." } ?: locRaw.ifBlank { "Market" }

                val auctionType = obj.optString("AuctionType", if (isRequest) "request" else "offer").lowercase()
                val key = "$itemId|$city"
                if (auctionType == "request") {
                    val prev = requestsByKey[key] ?: 0L
                    if (silverPrice > prev) requestsByKey[key] = silverPrice
                    reqAmtByKey[key] = (reqAmtByKey[key] ?: 0) + amount
                    reqCntByKey[key] = (reqCntByKey[key] ?: 0) + 1
                } else {
                    val prev = offersByKey[key] ?: Long.MAX_VALUE
                    if (silverPrice < prev) offersByKey[key] = silverPrice
                    offerAmtByKey[key] = (offerAmtByKey[key] ?: 0) + amount
                    offerCntByKey[key] = (offerCntByKey[key] ?: 0) + 1
                }
            } catch (_: Exception) {
            }
        }

        val allKeys = HashSet<String>().apply {
            addAll(offersByKey.keys)
            addAll(requestsByKey.keys)
        }
        val fmt = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
        for (key in allKeys) {
            val parts = key.split('|')
            if (parts.size != 2) continue
            val sell = offersByKey[key] ?: 0L
            val buy = requestsByKey[key] ?: 0L
            val sAmt = offerAmtByKey[key] ?: 0
            val sCnt = offerCntByKey[key] ?: 0
            val bAmt = reqAmtByKey[key] ?: 0
            val bCnt = reqCntByKey[key] ?: 0
            ItemRepository.recordMarketPrice(parts[0], sell, buy)
            if (sCnt > 0 || bCnt > 0) {
                ScanStats.log("📊 ${parts[0]} (${parts[1]}): Sell ${fmt.format(sell)} ($sAmt món/$sCnt đơn) | Buy ${fmt.format(buy)} ($bAmt món/$bCnt đơn)")
            }
            onMarketPrice?.invoke(
                MarketPriceUpdate(
                    itemId = parts[0],
                    city = parts[1],
                    sellPriceMin = sell,
                    buyPriceMax = buy,
                    sellAmount = sAmt,
                    sellOrders = sCnt,
                    buyAmount = bAmt,
                    buyOrders = bCnt
                )
            )
        }
    }

    private fun handleNewCharacter(p: Map<Int, Any?>) {
        val id = (p[0] as? Number)?.toLong() ?: return
        val name = (p[1] as? String)?.trim() ?: return
        if (name.isEmpty()) return

        playerNames[id] = name
        val guidHex = bytesToHex(p[7] as? ByteArray)
        if (guidHex.isNotEmpty()) {
            playerGuids[id] = guidHex
            val guild = (p[8] as? String)?.trim().orEmpty()
            val alliance = (p[51] as? String)?.trim().orEmpty()
            playerProfilesByGuid[guidHex] = PlayerProfile(name, guild, alliance)
            if (playerProfilesByGuid.size > 600) playerProfilesByGuid.clear()
            val eq = resolveEquipmentUniqueNames(extractIntArray(p[40])).first
            if (eq.isNotEmpty()) playerEquipByGuid[guidHex] = eq
            val sp = resolveActiveSpellUniqueNames(findSpellArray(p, 43, 40))
            if (sp.isNotEmpty()) playerSpellsByGuid[guidHex] = sp
            val toRemove = ArrayList<CheckEntry>()
            for (i in checkLog.indices) {
                val c = checkLog[i]
                if (c.guid == guidHex) {
                    c.leftRangeAtMs = 0L
                    if (isFriendlyGuildOrAlly(name, guild, alliance)) {
                        toRemove.add(c)
                    } else if (c.playerName.startsWith("Player #") || (c.guildName.isEmpty() && guild.isNotEmpty())) {
                        checkLog[i] = c.copy(playerName = name, guildName = guild, allianceName = alliance)
                    }
                }
            }
            if (toRemove.isNotEmpty()) checkLog.removeAll(toRemove)
        }

        val inParty = isPartyMember(id, name)
        val pos = extractPos(p[14]) ?: extractPos(p[13]) ?: extractPos(p[15])
        if (!inParty && guidHex.isNotEmpty()) {
            val guild = (p[8] as? String)?.trim().orEmpty()
            val alliance = (p[51] as? String)?.trim().orEmpty()
            val eq = playerEquipByGuid[guidHex] ?: emptyList()
            val ip = playerIpByGuid[guidHex] ?: 0
            if (MapRepository.getZone(MapRepository.currentClusterId)?.type != "CITY" && !isFriendlyGuildOrAlly(name, guild, alliance)) {
                val hasEnemyPos = pos != null
                val ex = pos?.first ?: 0.0
                val ey = pos?.second ?: 0.0
                val existed = trackedEnemies.containsKey(id)
                val spawnDist = if (hasEnemyPos) kotlin.math.hypot(ex + ey, ey - ex) else 0.0
                trackedEnemies[id] = TrackedEnemy(id, guidHex, name, guild, alliance, ex, ey, hasEnemyPos, ip, eq, spawnDist)
                if (!existed && checkBotEnabled) {
                    val posLabel = if (hasEnemyPos) formatPositionLabel(ex, ey) else currentCompassDirection()
                    val checkDist = if (hasEnemyPos) spawnDist else if (hasSelfPos) kotlin.math.hypot(selfPosX + selfPosY, selfPosY - selfPosX) else 0.0
                    val tag = if (checkDist >= 190.0) "Join map · $posLabel" else "Xuất hiện · $posLabel"
                    sendRoomEventAsync("join", name, guild, alliance, ip, 0L, eq, tag)
                }
            }
        }
        combatStats[id]?.let {
            it.name = name
            it.isParty = inParty
        }
    }

    private fun handleMove(p: Map<Int, Any?>) {
        val id = (p[0] as? Number)?.toLong() ?: return
        val te = trackedEnemies[id] ?: return
        val pos = extractPos(p[1]) ?: extractPos(p[4]) ?: return
        te.posX = pos.first
        te.posY = pos.second
        te.hasPos = true
        if (te.spawnDist == 0.0) {
            trackedEnemies[id] = te.copy(spawnDist = kotlin.math.hypot(pos.first + pos.second, pos.second - pos.first))
        }
    }

    private fun handleDied(p: Map<Int, Any?>) {
        val victimId = (p[0] as? Number)?.toLong() ?: -1L
        val victimName = (p[2] as? String)?.trim().orEmpty()
        val isSelf = (selfObjectId > 0L && victimId == selfObjectId) ||
            (selfName.isNotBlank() && victimName.equals(selfName, ignoreCase = true))
        if (!isSelf) return
        val killer = listOfNotNull(p[4] as? String, p[3] as? String)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.equals(selfName, ignoreCase = true) }
            ?: if (System.currentTimeMillis() - lastAttackerMs <= 20_000L) lastAttackerName else "Unknown"
        triggerScoutDiedAlert(killer)
    }

    private fun triggerScoutDiedAlert(killer: String) {
        val now = System.currentTimeMillis()
        if (now - lastScoutDiedSentMs < 10_000L) return
        lastScoutDiedSentMs = now
        val posLabel = currentCompassDirection()
        ScanStats.log("💀 Scout đã chết bởi $killer ($posLabel)")
        ScanStats.notifyListeners()
        if (checkBotEnabled) {
            sendRoomEventAsync("scout_died", selfName.ifBlank { "Scout" }, selfGuild, selfAlliance, 0, 0L, emptyList(), posLabel, killer)
        }
    }

    private fun handleCharacterEquipmentChanged(p: Map<Int, Any?>) {
        val id = (p[0] as? Number)?.toLong() ?: return
        val guidHex = playerGuids[id] ?: return
        val eq = resolveEquipmentUniqueNames(extractIntArray(p[2])).first
        if (eq.isNotEmpty()) playerEquipByGuid[guidHex] = eq
        val sp = resolveActiveSpellUniqueNames(findSpellArray(p, 7, 2))
        if (sp.isNotEmpty()) playerSpellsByGuid[guidHex] = sp
        ScanStats.notifyListeners()
    }

    private fun findSpellArray(p: Map<Int, Any?>, preferredKey: Int, equipKey: Int): List<Int> {
        val pref = extractIntArray(p[preferredKey])
        if (pref.size >= 6 && pref.any { it > 0 && !ItemRepository.getSpellUniqueName(it).isNullOrEmpty() }) {
            return pref
        }
        for ((k, v) in p) {
            if (k == equipKey || k == 0 || k == 252 || k == 253) continue
            val arr = extractIntArray(v)
            if (arr.size in 6..20) {
                val hits = arr.count { it > 0 && !ItemRepository.getSpellUniqueName(it).isNullOrEmpty() }
                if (hits >= 2) return arr
            }
        }
        return pref
    }

    private fun resolveActiveSpellUniqueNames(rawSpells: List<Int>): List<String> {
        val out = ArrayList<String>()
        val orderedSlots = listOf(
            "⚔️" to 0, "⚔️" to 1, "⚔️" to 2, "⚔️" to 6,
            "🪖" to 4, "🪖" to 8,
            "🥋" to 3, "🥋" to 7,
            "🥾" to 5, "🥾" to 9,
            "🎒" to 10, "🐎" to 11,
            "🧪" to 12, "🍖" to 13
        )
        val seen = HashSet<String>()
        for ((tag, slot) in orderedSlots) {
            if (slot >= rawSpells.size) continue
            val idx = rawSpells[slot]
            if (idx <= 0) continue
            val u = ItemRepository.getSpellUniqueName(idx)
            if (!u.isNullOrEmpty() && seen.add("$tag|$u")) {
                out.add("$tag|$u")
            }
        }
        return out
    }

    private fun resolveEquipmentUniqueNames(rawEquip: List<Int>): Pair<List<String>, Long> {
        val out = ArrayList<String>()
        var estTotal = 0L
        for (idx in rawEquip) {
            if (idx <= 0) continue
            val disc = discoveredItems[idx.toLong()]
            if (disc != null) {
                val viaObj = ItemRepository.getUniqueName(disc.itemIndex)
                if (!viaObj.isNullOrEmpty()) {
                    out.add(viaObj)
                    if (disc.estMarketValue > 0L) estTotal += disc.estMarketValue * disc.quantity
                    continue
                }
            }
            val direct = ItemRepository.getUniqueName(idx)
            if (!direct.isNullOrEmpty()) {
                out.add(direct)
            }
        }
        return out to estTotal
    }

    private fun extractIntArray(raw: Any?): List<Int> {
        val out = ArrayList<Int>()
        when (raw) {
            is List<*> -> for (el in raw) out.add((el as? Number)?.toInt() ?: 0)
            is IntArray -> for (v in raw) out.add(v)
            is ShortArray -> for (v in raw) out.add(v.toInt())
            is ByteArray -> for (v in raw) out.add(v.toInt() and 0xFF)
            is LongArray -> for (v in raw) out.add(v.toInt())
        }
        return out
    }

    fun updateNapList(raw: String) {
        napTokens.clear()
        for (part in raw.split(",", ";", "\n")) {
            val t = part.trim().lowercase()
            if (t.isNotEmpty()) napTokens.add(t)
        }
    }

    fun syncNapToRoomAsync(raw: String) {
        val rId = squadRoomId.trim()
        val rSec = squadRoomSecret.trim()
        if (rId.isEmpty() || rSec.isEmpty()) return
        inspectSendExecutor.execute {
            try {
                val payload = JSONObject().apply {
                    put("roomId", rId)
                    put("roomSecret", rSec)
                    put("selfGuild", selfGuild)
                    put("selfAlliance", selfAlliance)
                    put("action", "set")
                    put("guilds", raw)
                    put("players", raw)
                }
                val conn = (URL("https://js-albion-online-scan-5vpc.onrender.com/api/rooms/nap").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4000
                    readTimeout = 4000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun isNapIgnored(playerName: String, guild: String): Boolean {
        val pLow = playerName.trim().lowercase()
        val gLow = guild.trim().lowercase()
        if (pLow.isNotEmpty() && (napTokens.contains(pLow) || roomNapTokens.contains(pLow))) return true
        if (gLow.isNotEmpty() && (napTokens.contains(gLow) || roomNapTokens.contains(gLow))) return true
        return false
    }

    private fun isFriendlyGuildOrAlly(playerName: String, guild: String, alliance: String): Boolean {
        if (selfName.isNotEmpty() && playerName.equals(selfName, ignoreCase = true)) return true
        if (playerName.isNotBlank() && isPartyMember(0L, playerName)) return true
        if (selfGuild.isNotEmpty() && guild.isNotEmpty() && guild.equals(selfGuild, ignoreCase = true)) return true
        if (selfAlliance.isNotEmpty() && alliance.isNotEmpty() && alliance.equals(selfAlliance, ignoreCase = true)) return true
        if (isNapIgnored(playerName, guild)) return true
        return false
    }

    private fun sendRoomEventAsync(
        eventType: String,
        playerName: String,
        guildName: String,
        allianceName: String,
        itemPower: Int,
        estValue: Long,
        equipmentUniqueNames: List<String>,
        posLabel: String,
        killerName: String = ""
    ) {
        val rId = squadRoomId.trim()
        val rSec = squadRoomSecret.trim()
        if (rId.isEmpty() || rSec.isEmpty()) return
        val zoneName = MapRepository.getZone(MapRepository.currentClusterId)?.name ?: MapRepository.currentZoneName
        val reporter = selfName
        inspectSendExecutor.execute {
            try {
                val uidArr = org.json.JSONArray()
                for (u in equipmentUniqueNames) uidArr.put(u)
                val payload = JSONObject().apply {
                    put("roomId", rId)
                    put("roomSecret", rSec)
                    put("selfGuild", selfGuild)
                    put("selfAlliance", selfAlliance)
                    put("eventType", eventType)
                    put("killerName", killerName)
                    put("playerName", playerName)
                    put("guildName", guildName)
                    put("allianceName", allianceName)
                    put("itemPower", itemPower)
                    put("estValue", estValue)
                    put("zoneName", zoneName)
                    put("direction", posLabel)
                    put("reporter", reporter)
                    put("equipmentUniqueNames", uidArr)
                }
                val conn = (URL(CHECK_BOT_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3000
                    readTimeout = 3000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-api-key", CHECK_BOT_API_KEY)
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun sendCheckToDiscordAsync(entry: CheckEntry) {
        val rId = squadRoomId.trim()
        val rSec = squadRoomSecret.trim()
        if (rId.isEmpty() || rSec.isEmpty()) return
        val estVal = entry.getEstimatedGearValue()
        if (minIpFilter > 0 && entry.itemPower < minIpFilter && (minSilverFilter <= 0L || estVal < minSilverFilter)) return
        if (minSilverFilter > 0L && estVal < minSilverFilter && minIpFilter <= 0) return

        val zoneName = MapRepository.getZone(MapRepository.currentClusterId)?.name ?: MapRepository.currentZoneName
        val direction = currentCompassDirection()
        val reporter = selfName
        inspectSendExecutor.execute {
            try {
                val uidArr = org.json.JSONArray()
                for (u in entry.equipmentUniqueNames) uidArr.put(u)
                val payload = JSONObject().apply {
                    put("roomId", rId)
                    put("roomSecret", rSec)
                    put("selfGuild", selfGuild)
                    put("selfAlliance", selfAlliance)
                    put("playerName", entry.playerName)
                    put("guildName", entry.guildName)
                    put("allianceName", entry.allianceName)
                    put("itemPower", entry.itemPower)
                    put("estValue", estVal)
                    put("zoneName", zoneName)
                    put("direction", direction)
                    put("reporter", reporter)
                    put("equipmentUniqueNames", uidArr)
                }
                val conn = (URL(CHECK_BOT_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-api-key", CHECK_BOT_API_KEY)
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    ScanStats.log("🤖 Đã gửi Check ${entry.playerName} lên Discord!")
                    ScanStats.notifyListeners()
                } else {
                    val errText = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val errMsg = try { JSONObject(errText).optString("error", "HTTP ${conn.responseCode}") } catch (_: Exception) { "HTTP ${conn.responseCode}" }
                    ScanStats.log("⚠️ Check Discord lỗi: $errMsg")
                    ScanStats.notifyListeners()
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                roomPollInFlight.set(false)
            }
        }
    }

    private fun recordManualInspect(guidHex: String, fallbackName: String?, equipNames: List<String>, spellNames: List<String>, ip: Int, inspectEstValue: Long = 0L) {
        if (ip > 0 && guidHex.isNotEmpty()) playerIpByGuid[guidHex] = ip
        val profile = if (guidHex.isNotEmpty()) playerProfilesByGuid[guidHex] else null
        val finalEquip = if (equipNames.isNotEmpty()) equipNames else (playerEquipByGuid[guidHex] ?: emptyList())
        val finalSpells = if (spellNames.isNotEmpty()) spellNames else (playerSpellsByGuid[guidHex] ?: emptyList())
        if (finalEquip.isEmpty() && profile == null && fallbackName.isNullOrBlank()) return

        val playerName = profile?.name ?: fallbackName?.takeIf { it.isNotBlank() }
            ?: (if (guidHex.length >= 6) "Player #${guidHex.take(6)}" else "Player")
        val guildName = profile?.guild.orEmpty()
        val allianceName = profile?.alliance.orEmpty()

        // Tự động bỏ qua chính mình, Guild mình và Ally mình — chỉ hiện địch
        if (isFriendlyGuildOrAlly(playerName, guildName, allianceName)) return

        val keyGuid = guidHex.ifEmpty { playerName }

        val prevEntry = checkLog.firstOrNull { it.guid == keyGuid }
        val finalIp = if (ip > 0) ip else (prevEntry?.itemPower ?: 0)
        val finalEst = if (inspectEstValue > 0L) inspectEstValue else (prevEntry?.inspectEstValue ?: 0L)
        val mergedSpells = if (finalSpells.isNotEmpty()) finalSpells else (prevEntry?.activeSpellUniqueNames ?: emptyList())
        val newEntry = CheckEntry(
            guid = keyGuid,
            timeText = timeFormat.format(Date()),
            playerName = playerName,
            guildName = guildName,
            allianceName = allianceName,
            itemPower = finalIp,
            equipmentUniqueNames = finalEquip,
            activeSpellUniqueNames = mergedSpells,
            inspectEstValue = finalEst
        )
        checkLog.removeAll { it.guid == keyGuid }
        checkLog.add(0, newEntry)
        while (checkLog.size > 40) {
            checkLog.removeAt(checkLog.lastIndex)
        }
        if (finalEst == 0L) {
            for (uid in finalEquip) {
                ItemRepository.fetchEstimatedPriceAsync(uid) {
                    ScanStats.notifyListeners()
                }
            }
        }
        val ipTag = if (finalIp > 0) " (${finalIp} IP)" else ""
        ScanStats.log("🔍 Đã lưu Inspect: $playerName$ipTag")
        ScanStats.notifyListeners()

        if (checkBotEnabled && (finalIp > 0 || finalEst > 0L || finalEquip.isNotEmpty())) {
            val now = System.currentTimeMillis()
            val fp = "$finalIp"
            val prev = checkBotSentMs[keyGuid]
            if (prev == null || prev.second != fp || now - prev.first >= 60_000L) {
                checkBotSentMs[keyGuid] = Pair(now, fp)
                sendCheckToDiscordAsync(newEntry)
            }
        }
    }

    private fun handleInspectRequest(p: Map<Int, Any?>) {
        val guidHex = bytesToHex(p[0] as? ByteArray).ifEmpty { bytesToHex(p[1] as? ByteArray) }
        if (guidHex.length == 32 && playerProfilesByGuid.containsKey(guidHex)) {
            recordManualInspect(guidHex, null, emptyList(), emptyList(), 0, 0L)
            return
        }
        val targetName = (p[0] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: (p[1] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        if (targetName != null) {
            val match = playerProfilesByGuid.entries.firstOrNull { it.value.name.equals(targetName, ignoreCase = true) }
            if (match != null) {
                recordManualInspect(match.key, targetName, emptyList(), emptyList(), 0, 0L)
            }
        }
    }

    private fun handleInspectEquipmentResponse(p: Map<Int, Any?>) {
        val guidHex = bytesToHex(p[0] as? ByteArray)
        val (equipNames, estTotal) = resolveEquipmentUniqueNames(extractIntArray(p[1]))
        val spellNames = resolveActiveSpellUniqueNames(findSpellArray(p, 2, 1))
        val ip = ((p[3] as? Number)?.toDouble() ?: (p[2] as? Number)?.toDouble() ?: 0.0).toInt()
        if (equipNames.isEmpty() && (guidHex.isEmpty() || !playerProfilesByGuid.containsKey(guidHex))) return
        recordManualInspect(guidHex, null, equipNames, spellNames, ip, estTotal)
    }

    private fun handlePartyJoined(p: Map<Int, Any?>) {
        partyGuids.clear()
        partyNames.clear()
        if (selfName.isNotEmpty()) partyNames.add(selfName)

        val guids = (p[4] as? List<*>)?.mapNotNull { bytesToHex(it as? ByteArray).takeIf { s -> s.isNotEmpty() } } ?: emptyList()
        val names = (p[5] as? List<*>)?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } } ?: emptyList()
        partyGuids.addAll(guids)
        partyNames.addAll(names)

        for (stat in combatStats.values) {
            stat.isParty = isPartyMember(stat.id, stat.name)
        }
        if (names.isNotEmpty()) {
            ScanStats.log("Party (${names.size}): ${names.take(5).joinToString(", ")}")
        }
    }

    private fun handlePartyPlayerJoined(p: Map<Int, Any?>) {
        val guidHex = bytesToHex(p[1] as? ByteArray)
        val name = (p[2] as? String)?.trim().orEmpty()
        if (guidHex.isNotEmpty()) partyGuids.add(guidHex)
        if (name.isNotEmpty()) {
            partyNames.add(name)
            for (stat in combatStats.values) {
                if (stat.name == name) stat.isParty = true
            }
            ScanStats.log("Party: $name vừa vào nhóm.")
        }
    }

    private fun handleHealthUpdate(p: Map<Int, Any?>) {
        val affectedId = (p[0] as? Number)?.toLong() ?: 0L
        val delta = (p[2] as? Number)?.toDouble() ?: return
        val causerId = (p[6] as? Number)?.toLong() ?: return
        if (causerId <= 0L || delta == 0.0) return
        if (affectedId == selfObjectId && delta < 0.0 && causerId != selfObjectId) {
            playerNames[causerId]?.let { atk ->
                lastAttackerName = atk
                lastAttackerMs = System.currentTimeMillis()
            }
            val newHp = (p[3] as? Number)?.toDouble()
            if (newHp != null && newHp <= 0.0) {
                val killer = playerNames[causerId] ?: lastAttackerName.ifBlank { "Unknown" }
                triggerScoutDiedAlert(killer)
            }
        }
        // Loại trừ tự gây sát thương cho chính mình (chuẩn Triky313 CombatController)
        if (affectedId == causerId && delta < 0.0) return

        val realPlayerName = playerNames[causerId]
            ?: if (causerId == selfObjectId && selfName.isNotBlank()) selfName else return
        val amount = abs(delta).toLong()
        if (amount <= 0L || amount > 500_000L) return

        val inParty = isPartyMember(causerId, realPlayerName)
        // Bỏ qua tick hồi máu tự nhiên / thức ăn nhỏ lẻ ngoài combat
        if (delta > 0.0 && affectedId == causerId && amount < 35L && !inParty) return

        val now = System.currentTimeMillis()
        if (combatStartMs == 0L) combatStartMs = now
        if (lastCombatEventMs > 0L) {
            val gap = now - lastCombatEventMs
            activeCombatMs += if (gap <= 6_000L) gap else 1_000L
        } else {
            activeCombatMs = 1_000L
        }
        lastCombatEventMs = now

        val entry = combatStats.computeIfAbsent(causerId) {
            CombatMemberStats(causerId, realPlayerName, isParty = inParty, activeCombatMs = 1_000L, lastActionMs = now)
        }
        if (entry.damage + entry.healing > 0L) {
            val memberGap = (now - entry.lastActionMs).coerceAtLeast(0L)
            entry.activeCombatMs += if (memberGap <= 6_000L) memberGap else 1_000L
        }
        entry.name = realPlayerName
        entry.isParty = inParty
        entry.lastActionMs = now

        if (delta < 0.0) entry.damage += amount else entry.healing += amount
        ScanStats.notifyListeners()
    }

    private fun handleUpdateFame(p: Map<Int, Any?>) {
        val rawTotalFame = (p[1] as? Number)?.toLong() ?: 0L
        val newTotalFame = if (rawTotalFame > 0L) rawTotalFame / 10_000L else 0L

        var gain = 0L
        if (newTotalFame > 0L && lastKnownTotalFame > 0L) {
            val diff = newTotalFame - lastKnownTotalFame
            if (diff in 1L..5_000_000L) {
                gain = diff
            }
        }
        if (newTotalFame > 0L) {
            lastKnownTotalFame = newTotalFame
        }

        if (gain <= 0L) {
            val rawZoneFame = (p[2] as? Number)?.toLong() ?: 0L
            val isPremium = (p[5] as? Boolean) == true
            val rawSatchel = (p[10] as? Number)?.toLong() ?: 0L
            gain = rawZoneFame / 10_000L
            if (isPremium) gain = (gain * 15L) / 10L
            gain += rawSatchel / 10_000L
        }

        if (gain > 0L) {
            val now = System.currentTimeMillis()
            redFame.addAndGet(gain)
            currentFarmRun?.let { it.fame += gain }
            DailyStatsRepository.addRedFame(gain)
            if (now - lastGatherActionMs <= 5_000L) {
                gatherFame.addAndGet(gain)
                DailyStatsRepository.addGatherFame(gain)
            }
            if (now - lastFishingFinishedMs <= 5_000L) {
                fishingFame.addAndGet(gain)
            }
            ScanStats.notifyListeners()
        }
    }

    private fun handleUpdateReSpecPoints(p: Map<Int, Any?>) {
        val rawCredits = (p[2] as? Number)?.toLong() ?: 0L
        val credits = rawCredits / 10_000L
        if (credits > 0L) {
            yellowFame.addAndGet(credits)
            DailyStatsRepository.addYellowFame(credits)
            ScanStats.notifyListeners()
        }
    }

    private fun handleUpdateMoney(p: Map<Int, Any?>) {
        val rawCurrent = (p[1] as? Number)?.toLong() ?: return
        val currentSilver = rawCurrent / 10_000L
        if (currentSilver < 0L) return
        val prev = lastKnownSilver
        lastKnownSilver = currentSilver
        if (prev >= 0L && currentSilver > prev) {
            val delta = currentSilver - prev
            if (delta in 1L..500_000_000L) {
                silverGained.addAndGet(delta)
                currentFarmRun?.let { it.silver += delta }
                DailyStatsRepository.addSilver(delta)
                ScanStats.notifyListeners()
            }
        }
    }

    private fun handleDiscoveredItem(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        val itemIndex = (p[1] as? Number)?.toInt() ?: return
        if (objectId <= 0L || itemIndex <= 0) return
        val qty = (p[2] as? Number)?.toInt()?.coerceAtLeast(1) ?: 1
        val rawEst = (p[4] as? Number)?.toLong() ?: 0L
        val estSilver = if (rawEst >= 10_000L) rawEst / 10_000L else rawEst
        discoveredItems[objectId] = DiscoveredItem(itemIndex, qty, estSilver)
        if (discoveredItems.size > 2000) {
            discoveredItems.clear()
        }
    }

    private fun handleLeave(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        val now = System.currentTimeMillis()
        val chest = chestByObjectId[objectId]
        if (chest != null && chest.quality == "PENDING" && chest.leftRangeAtMs == 0L) {
            chest.leftRangeAtMs = now
        }
        val guid = playerGuids[objectId]
        if (!guid.isNullOrEmpty()) {
            for (c in checkLog) {
                if (c.guid == guid && c.leftRangeAtMs == 0L) {
                    c.leftRangeAtMs = now
                }
            }
        }
        val te = trackedEnemies.remove(objectId)
        if (te != null && checkBotEnabled && MapRepository.getZone(MapRepository.currentClusterId)?.type != "CITY" && !isFriendlyGuildOrAlly(te.name, te.guild, te.alliance)) {
            val posLabel = if (te.hasPos) formatPositionLabel(te.posX, te.posY) else currentCompassDirection()
            val lastDist = if (te.hasPos) kotlin.math.hypot(te.posX + te.posY, te.posY - te.posX) else 0.0
            val distToScout = if (te.hasPos && hasSelfPos) kotlin.math.hypot(te.posX - selfPosX, te.posY - selfPosY) else 999.0
            val tag = when {
                te.hasPos && hasSelfPos && distToScout < 35.0 -> "Out map · $posLabel"
                te.hasPos && te.spawnDist > 0.0 && lastDist < te.spawnDist - 15.0 -> "Vào trong · $posLabel"
                else -> "Khuất tầm · $posLabel"
            }
            sendRoomEventAsync("out", te.name, te.guild, te.alliance, te.ip, 0L, te.equip, tag)
        }
    }

    private fun recordChestItem(containerObjId: Long?, dedupKey: String, uniqueName: String, quantity: Int) {
        if (uniqueName.isBlank() || quantity <= 0) return
        val now = System.currentTimeMillis()
        val targetChest = (containerObjId?.let { chestByObjectId[it] })
            ?: if (lastOpenedChestId > 0L && now - lastOpenedChestMs <= 25_000L) chestByObjectId[lastOpenedChestId] else null
        if (targetChest == null) return
        targetChest.lootedItems[dedupKey] = uniqueName to quantity
        ItemRepository.fetchEstimatedPriceAsync(uniqueName) {
            ScanStats.notifyListeners()
        }
    }

    private fun handleNewLoot(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        val rawBody = (p[3] as? String)?.trim().orEmpty()
        val bodyName = if (rawBody.isNotEmpty()) "Xác $rawBody" else "Quái / Túi Loot"
        lootBodies[objectId] = bodyName
    }

    private fun mapChestQuality(rawCode: Int?): Pair<String, String>? {
        return when (rawCode) {
            0 -> "GREEN" to "🟢 Green"
            1 -> "BLUE" to "🔵 Blue"
            2 -> "PURPLE" to "🟣 Purple"
            3 -> "GOLD" to "🟡 Gold"
            else -> null
        }
    }

    private fun incrementChestQualityCount(quality: String) {
        currentFarmRun?.let { it.chests += 1 }
        when (quality) {
            "GOLD" -> chestGoldCount.incrementAndGet()
            "PURPLE" -> chestPurpleCount.incrementAndGet()
            "BLUE" -> chestBlueCount.incrementAndGet()
            "GREEN" -> chestGreenCount.incrementAndGet()
        }
    }

    private fun handleNewLootChest(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        lootBodies[objectId] = "Rương Loot"

        val uniqueName = (p[3] as? String)?.trim().orEmpty()
        val uniqueLoc = (p[4] as? String)?.trim().orEmpty()
        val combined = "$uniqueName $uniqueLoc".uppercase()

        // 1) Loại / Màu rương gốc (từ tên rương)
        val chestColor = when {
            combined.contains("LEGENDARY") -> "🟡 Rương Gold"
            combined.contains("RARE") -> "🟣 Rương Purple"
            combined.contains("UNCOMMON") -> "🔵 Rương Blue"
            else -> "🟢 Rương Green"
        }

        val chestType = when {
            combined.contains("BOOKCHEST") -> "Sách"
            combined.contains("CORRUPTED") -> "Corrupted"
            combined.contains("MISTS") -> "Mists"
            combined.contains("STATIC") -> "Static"
            combined.contains("AVALON") || combined.contains("ROADS") -> "Ava"
            combined.contains("GROUP") -> "Group"
            combined.contains("SOLO") -> "Solo"
            else -> "Dungeon"
        }

        // 2) Phẩm chất thật sự của rương (p[21] hoặc p[23] nếu Static)
        val rawQuality = (p[21] as? Number)?.toInt()
            ?: if (uniqueName.startsWith("STATIC_", ignoreCase = true)) (p[23] as? Number)?.toInt() else null
        val mapped = mapChestQuality(rawQuality)
        val quality = mapped?.first ?: "PENDING"
        val qualityLabel = mapped?.second ?: "⏳ Chờ roll phẩm chất..."

        val existing = chestByObjectId[objectId]
        if (existing != null) {
            existing.leftRangeAtMs = 0L
            lootBodies[objectId] = "$chestColor ($chestType)"
            if (existing.quality == "PENDING" && mapped != null) {
                existing.quality = quality
                existing.qualityLabel = qualityLabel
                existing.openedAtMs = System.currentTimeMillis()
                lastOpenedChestId = objectId
                lastOpenedChestMs = existing.openedAtMs
                incrementChestQualityCount(quality)
                ScanStats.log("📦 ${existing.chestColor} (${existing.chestType}) → $qualityLabel")
                ScanStats.notifyListeners()
            }
            return
        }

        lootBodies[objectId] = "$chestColor ($chestType)"
        if (mapped != null) {
            incrementChestQualityCount(quality)
            lastOpenedChestId = objectId
            lastOpenedChestMs = System.currentTimeMillis()
        }

        val entry = ChestEntry(
            objectId = objectId,
            timeText = timeFormat.format(Date()),
            chestColor = chestColor,
            chestType = chestType,
            quality = quality,
            qualityLabel = qualityLabel,
            zoneName = MapRepository.currentZoneName,
            openedAtMs = if (mapped != null) System.currentTimeMillis() else 0L
        )
        chestByObjectId[objectId] = entry
        chestLog.add(0, entry)
        while (chestLog.size > 40) {
            chestLog.removeAt(chestLog.lastIndex)
        }
        val chestUnlockMs = MapRepository.extractDotNetUnlockTimeMs(p)
        MapRepository.recordPublicObjective("chest_$objectId", "📦", "Chest", chestUnlockMs)
        ScanStats.log("📦 $chestColor ($chestType) → $qualityLabel")
        ScanStats.notifyListeners()
    }

    private fun handleUpdateLootChest(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        val rawQuality = (p[13] as? Number)?.toInt() ?: return
        val mapped = mapChestQuality(rawQuality) ?: return

        val existing = chestByObjectId[objectId]
        if (existing != null) {
            existing.leftRangeAtMs = 0L
            if (existing.quality != mapped.first) {
                if (existing.quality == "PENDING") {
                    incrementChestQualityCount(mapped.first)
                }
                existing.quality = mapped.first
                existing.qualityLabel = mapped.second
                existing.openedAtMs = System.currentTimeMillis()
                lastOpenedChestId = objectId
                lastOpenedChestMs = existing.openedAtMs
                ScanStats.log("📦 ${existing.chestColor} (${existing.chestType}) → ${mapped.second}")
                ScanStats.notifyListeners()
            }
            return
        }

        // Trường hợp UpdateLootChest về trước hoặc bỏ lỡ NewLootChest
        incrementChestQualityCount(mapped.first)
        val now = System.currentTimeMillis()
        lastOpenedChestId = objectId
        lastOpenedChestMs = now
        val entry = ChestEntry(
            objectId = objectId,
            timeText = timeFormat.format(Date()),
            chestColor = "📦 Rương Dungeon",
            chestType = "Dungeon",
            quality = mapped.first,
            qualityLabel = mapped.second,
            zoneName = MapRepository.currentZoneName,
            openedAtMs = now
        )
        chestByObjectId[objectId] = entry
        lootBodies[objectId] = "📦 Rương Dungeon"
        chestLog.add(0, entry)
        while (chestLog.size > 40) {
            chestLog.removeAt(chestLog.lastIndex)
        }
        ScanStats.log("📦 Rương → ${mapped.second}")
        ScanStats.notifyListeners()
    }

    private fun handleAttachItemContainer(p: Map<Int, Any?>) {
        val objectId = (p[0] as? Number)?.toLong() ?: return
        val containerGuid = bytesToHex(p[1] as? ByteArray)
        if (containerGuid.isEmpty()) return

        val slots = ArrayList<Long>()
        when (val rawSlots = p[3]) {
            is List<*> -> for (el in rawSlots) slots.add((el as? Number)?.toLong() ?: 0L)
            is ByteArray -> for (b in rawSlots) slots.add((b.toInt() and 0xFF).toLong())
            is IntArray -> for (v in rawSlots) slots.add(v.toLong())
            is LongArray -> for (v in rawSlots) slots.add(v)
            is ShortArray -> for (v in rawSlots) slots.add(v.toLong())
        }
        if (slots.isNotEmpty()) {
            itemContainers[containerGuid] = LootContainer(objectId, slots)
            if (containerGuid != selfInventoryGuid) {
                val source = lootBodies[objectId] ?: "Rương / Túi Loot"
                val isChestContainer = chestByObjectId.containsKey(objectId)
                for (itemObjId in slots) {
                    if (itemObjId > 0L) {
                        lootContainerItems[itemObjId] = source
                        lootContainerObjectIds[itemObjId] = objectId
                        if (isChestContainer) {
                            val disc = discoveredItems[itemObjId]
                            if (disc != null) {
                                val uid = ItemRepository.getUniqueName(disc.itemIndex).orEmpty()
                                recordChestItem(objectId, "obj_$itemObjId", uid, disc.quantity)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleDetachItemContainer(p: Map<Int, Any?>) {
        val containerGuid = bytesToHex(p[0] as? ByteArray)
        if (containerGuid.isNotEmpty()) {
            itemContainers.remove(containerGuid)
        }
    }

    private fun handleInventoryMoveItemRequest(p: Map<Int, Any?>) {
        val fromSlot = (p[0] as? Number)?.toInt() ?: return
        val fromGuid = bytesToHex(p[1] as? ByteArray)
        val toGuid = bytesToHex(p[4] as? ByteArray)
        if (fromGuid.isEmpty() || fromGuid == toGuid) return
        if (fromGuid == selfInventoryGuid) return

        val container = itemContainers[fromGuid] ?: return
        if (fromSlot !in container.slots.indices) return

        val itemObjId = container.slots[fromSlot]
        if (itemObjId <= 0L) return
        val item = discoveredItems[itemObjId] ?: return

        if (toGuid.isNotEmpty()) {
            selfInventoryGuid = toGuid
        }
        container.slots[fromSlot] = 0L
        lootContainerItems.remove(itemObjId)
        lootContainerObjectIds.remove(itemObjId)

        val sourceBody = lootBodies[container.objectId] ?: "Rương / Túi Loot"
        val uniqueName = ItemRepository.getUniqueName(item.itemIndex).orEmpty()
        val displayName = ItemRepository.getDisplayName(item.itemIndex)
        val myName = selfName.ifEmpty { "Tôi" }

        recordChestItem(container.objectId, "obj_$itemObjId", uniqueName, item.quantity)
        addLootEntry(
            looter = myName,
            itemName = displayName,
            uniqueName = uniqueName,
            quantity = item.quantity,
            source = sourceBody,
            isSelf = true
        )
    }

    private fun addLootEntry(
        looter: String,
        itemName: String,
        uniqueName: String,
        quantity: Int,
        source: String,
        isSelf: Boolean
    ) {
        if (isSelf) {
            val now = System.currentTimeMillis()
            val dedupKey = "$uniqueName|$itemName|$quantity"
            val prev = recentSelfLootDedup[dedupKey]
            if (prev != null && now - prev < 2_500L) return
            recentSelfLootDedup[dedupKey] = now
        }

        val entry = LootEntry(
            timeText = timeFormat.format(Date()),
            looter = looter,
            itemName = itemName,
            uniqueName = uniqueName,
            quantity = quantity.coerceAtLeast(1),
            source = source,
            isSelf = isSelf
        )
        lootLog.add(0, entry)
        while (lootLog.size > 250) {
            lootLog.removeAt(lootLog.lastIndex)
        }
        if (isSelf) {
            currentFarmRun?.let { it.lootCount += quantity.coerceAtLeast(1) }
            DailyStatsRepository.addLoot(quantity.coerceAtLeast(1).toLong())
            DailyStatsRepository.addLootItem(uniqueName, itemName, quantity.coerceAtLeast(1).toLong())
        }
        ScanStats.notifyListeners()
    }

    private fun handleGrabbedLoot(p: Map<Int, Any?>) {
        val isSilver = (p[3] as? Boolean) == true
        val looter = (p[2] as? String)?.trim().orEmpty().ifEmpty { return }
        val rawQty = (p[5] as? Number)?.toLong() ?: 1L

        if (isSilver) {
            // Silver thực nhận sau khi trừ thuế Guild đã được cập nhật chính xác qua handleUpdateMoney (tránh cộng trùng & tính trước thuế)
            return
        }

        val source = (p[1] as? String)?.trim().orEmpty().ifEmpty { "Quái / Rương" }
        val itemNum = (p[4] as? Number)?.toInt()
        val itemStr = (p[4] as? String)?.trim()
        val itemName = if (itemNum != null && itemNum > 0) {
            ItemRepository.getDisplayName(itemNum)
        } else {
            itemStr?.takeIf { it.isNotEmpty() } ?: "Unknown Item"
        }

        val isSelf = selfName.isNotEmpty() && looter.equals(selfName, ignoreCase = true)

        // Nếu chính mình vừa câu cá/nhặt cá vào túi
        if (itemNum != null && isSelf && System.currentTimeMillis() - lastFishingFinishedMs <= 5_000L) {
            val uid = ItemRepository.getUniqueName(itemNum)
            if (uid != null && (uid.contains("_FISH_") || uid.contains("_SEAWEED"))) {
                recordGatheredItem(itemNum, rawQty.coerceAtLeast(1L))
            }
        }

        val itemUniqueName = if (itemNum != null && itemNum > 0) {
            ItemRepository.getUniqueName(itemNum).orEmpty()
        } else {
            itemStr?.takeIf { it.startsWith("T") && it.contains("_") }.orEmpty()
        }

        val nearOpenedChest = lastOpenedChestId > 0L && System.currentTimeMillis() - lastOpenedChestMs <= 25_000L
        if (itemUniqueName.isNotEmpty() && (nearOpenedChest || source.contains("Chest", ignoreCase = true) || source.contains("Rương", ignoreCase = true) || source.contains("Treasure", ignoreCase = true))) {
            recordChestItem(null, "grab_${System.currentTimeMillis()}_${itemUniqueName}", itemUniqueName, rawQty.toInt().coerceAtLeast(1))
        }

        addLootEntry(
            looter = looter,
            itemName = itemName,
            uniqueName = itemUniqueName,
            quantity = rawQty.toInt().coerceAtLeast(1),
            source = source,
            isSelf = isSelf
        )
    }
}
