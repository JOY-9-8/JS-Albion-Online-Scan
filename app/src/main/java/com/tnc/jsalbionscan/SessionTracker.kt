package com.tnc.jsalbionscan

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
 * Bộ theo dõi phiên chơi trực tiếp chuẩn mã sự kiện từ Triky313/AlbionOnline-StatisticsAnalysis:
 * - Hỗ trợ cập nhật mã sự kiện từ xa (OTA Config) từ Bot JOY không cần cài lại APK
 * - Chỉ ghi nhận DPS/Heal của NGƯỜI CHƠI THẬT (lọc bỏ 100% quái vật / Player #...)
 * - Phân tách rõ 👥 Party của tôi và 👤 Người chơi ngoài Party trong cùng map
 */
object SessionTracker {

    data class LootEntry(
        val timeText: String,
        val looter: String,
        val itemName: String,
        val quantity: Int,
        val source: String
    )

    data class CombatMemberStats(
        val id: Long,
        var name: String,
        var isParty: Boolean = false,
        var damage: Long = 0L,
        var healing: Long = 0L,
        var lastActionMs: Long = System.currentTimeMillis()
    )

    // Mã sự kiện có thể cập nhật từ xa (OTA) từ Bot JOY
    @Volatile private var evHealthUpdate = 6
    @Volatile private var evNewCharacter = 29
    @Volatile private var evUpdateMoney = 81
    @Volatile private var evUpdateFame = 82
    @Volatile private var evUpdateReSpecPoints = 84
    @Volatile private var evPartyJoined = 230
    @Volatile private var evPartyPlayerJoined = 232
    @Volatile private var evOtherGrabbedLoot = 278

    @Volatile private var opJoin = 2
    @Volatile private var opChangeCluster = 41
    @Volatile private var opAuctionGetOffers = 81
    @Volatile private var opAuctionGetRequests = 82

    private const val OTA_CONFIG_URL = "https://joy-6apy.onrender.com/api/scan-config"
    private val otaExecutor = Executors.newSingleThreadExecutor()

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
    @Volatile var lastKnownSilver: Long = -1L
    @Volatile var selfObjectId: Long = -1L
    @Volatile var selfName: String = ""

    val redFame = AtomicLong(0L)
    val yellowFame = AtomicLong(0L)
    val silverGained = AtomicLong(0L)
    val lootLog = CopyOnWriteArrayList<LootEntry>()

    // Chỉ chứa NGƯỜI CHƠI THẬT (không bao giờ chứa quái vật)
    private val playerNames = ConcurrentHashMap<Long, String>()
    private val playerGuids = ConcurrentHashMap<Long, String>()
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
                        evUpdateMoney = ev.optInt("updateMoney", evUpdateMoney)
                        evUpdateFame = ev.optInt("updateFame", evUpdateFame)
                        evUpdateReSpecPoints = ev.optInt("updateReSpecPoints", evUpdateReSpecPoints)
                        evPartyJoined = ev.optInt("partyJoined", evPartyJoined)
                        evPartyPlayerJoined = ev.optInt("partyPlayerJoined", evPartyPlayerJoined)
                        evOtherGrabbedLoot = ev.optInt("otherGrabbedLoot", evOtherGrabbedLoot)
                    }
                    json.optJSONObject("opCodes")?.let { op ->
                        opJoin = op.optInt("join", opJoin)
                        opChangeCluster = op.optInt("changeCluster", opChangeCluster)
                        opAuctionGetOffers = op.optInt("auctionGetOffers", opAuctionGetOffers)
                        opAuctionGetRequests = op.optInt("auctionGetRequests", opAuctionGetRequests)
                    }
                    ScanStats.log("Đã đồng bộ cấu hình OTA mới nhất từ server.")
                }
                conn.disconnect()
            } catch (_: Exception) {
                // Giữ cấu hình mặc định nếu mạng tạm chậm
            }
        }
    }

    private fun bytesToHex(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format("%02x", b))
        }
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

    fun resetSession() {
        sessionStartMs = System.currentTimeMillis()
        combatStartMs = 0L
        redFame.set(0L)
        yellowFame.set(0L)
        silverGained.set(0L)
        lootLog.clear()
        combatStats.clear()
        ScanStats.log("Đã reset phiên Fame / Silver / Loot / DPS.")
        ScanStats.notifyListeners()
    }

    fun getElapsedSeconds(): Long = ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(1L)

    fun getCombatSeconds(): Long {
        if (combatStartMs <= 0L) return 1L
        return ((System.currentTimeMillis() - combatStartMs) / 1000L).coerceAtLeast(1L)
    }

    fun getTotalFame(): Long = redFame.get() + yellowFame.get()

    fun getFamePerHour(): Long = (getTotalFame() * 3600L) / getElapsedSeconds()

    fun getSilverPerHour(): Long = (silverGained.get() * 3600L) / getElapsedSeconds()

    fun getPartyCombatMembers(limit: Int = 5): List<CombatMemberStats> {
        return combatStats.values
            .filter { it.isParty && (it.damage > 0L || it.healing > 0L) }
            .sortedByDescending { it.damage + it.healing }
            .take(limit)
    }

    fun getOtherCombatMembers(limit: Int = 5): List<CombatMemberStats> {
        return combatStats.values
            .filter { !it.isParty && (it.damage > 0L || it.healing > 0L) }
            .sortedByDescending { it.damage + it.healing }
            .take(limit)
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
        if (msg.msgType == 3) {
            val opCode = (p[253] as? Number)?.toInt() ?: msg.code
            when (opCode) {
                opJoin -> handleJoinResponse(p)
                opChangeCluster -> handleChangeClusterResponse(p)
                opAuctionGetOffers -> handleAuctionResponse(p, isRequest = false, onMarketPrice = onMarketPrice)
                opAuctionGetRequests -> handleAuctionResponse(p, isRequest = true, onMarketPrice = onMarketPrice)
            }
            return
        }

        if (msg.msgType == 4) {
            val eventCode = (p[252] as? Number)?.toInt() ?: msg.code
            when (eventCode) {
                evNewCharacter -> handleNewCharacter(p)
                evPartyJoined -> handlePartyJoined(p)
                evPartyPlayerJoined -> handlePartyPlayerJoined(p)
                evHealthUpdate -> handleHealthUpdate(p)
                evUpdateFame -> handleUpdateFame(p)
                evUpdateReSpecPoints -> handleUpdateReSpecPoints(p)
                evUpdateMoney -> handleUpdateMoney(p)
                evOtherGrabbedLoot -> handleGrabbedLoot(p)
            }
        }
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
        val city = resolveCityFromCluster(mapIndex)
        if (city != null) {
            ScanStats.currentCity = city
            ScanStats.log("Tự động nhận diện thành phố: $city")
        }

        val rawSilver = (p[33] as? Number)?.toLong()
        if (rawSilver != null && rawSilver > 0L) {
            lastKnownSilver = rawSilver / 10_000L
        }
        ScanStats.notifyListeners()
    }

    private fun handleChangeClusterResponse(p: Map<Int, Any?>) {
        // Chuyển map mới -> làm mới danh sách người chơi xung quanh (giữ lại chính mình)
        playerNames.clear()
        playerGuids.clear()
        if (selfObjectId > 0L && selfName.isNotEmpty()) {
            playerNames[selfObjectId] = selfName
        }

        val clusterRaw = p[0]?.toString()
        val city = resolveCityFromCluster(clusterRaw)
        if (city != null) {
            ScanStats.currentCity = city
            ScanStats.log("Đã di chuyển tới: $city")
            ScanStats.notifyListeners()
        }
    }

    private fun handleAuctionResponse(
        p: Map<Int, Any?>,
        isRequest: Boolean,
        onMarketPrice: ((MarketPriceUpdate) -> Unit)?
    ) {
        if (onMarketPrice == null) return
        val rawOrders = p[0] as? List<*> ?: return
        val offersByKey = HashMap<String, Long>()
        val requestsByKey = HashMap<String, Long>()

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

                val locCity = resolveCityFromCluster(obj.optString("LocationId", ""))
                if (locCity != null) ScanStats.currentCity = locCity
                val city = locCity ?: ScanStats.currentCity
                if (city.isBlank() || city == "Đang nhận diện...") continue

                val auctionType = obj.optString("AuctionType", if (isRequest) "request" else "offer").lowercase()
                val key = "$itemId|$city"
                if (auctionType == "request") {
                    val prev = requestsByKey[key] ?: 0L
                    if (silverPrice > prev) requestsByKey[key] = silverPrice
                } else {
                    val prev = offersByKey[key] ?: Long.MAX_VALUE
                    if (silverPrice < prev) offersByKey[key] = silverPrice
                }
            } catch (_: Exception) {
            }
        }

        val allKeys = HashSet<String>().apply {
            addAll(offersByKey.keys)
            addAll(requestsByKey.keys)
        }
        for (key in allKeys) {
            val parts = key.split('|')
            if (parts.size != 2) continue
            onMarketPrice(
                MarketPriceUpdate(
                    itemId = parts[0],
                    city = parts[1],
                    sellPriceMin = offersByKey[key] ?: 0L,
                    buyPriceMax = requestsByKey[key] ?: 0L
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
        }

        val inParty = isPartyMember(id, name)
        combatStats[id]?.let {
            it.name = name
            it.isParty = inParty
        }
    }

    private fun handlePartyJoined(p: Map<Int, Any?>) {
        partyGuids.clear()
        partyNames.clear()
        if (selfName.isNotEmpty()) partyNames.add(selfName)

        val guids = (p[4] as? List<*>)?.mapNotNull { bytesToHex(it as? ByteArray).takeIf { s -> s.isNotEmpty() } } ?: emptyList()
        val names = (p[5] as? List<*>)?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } } ?: emptyList()
        partyGuids.addAll(guids)
        partyNames.addAll(names)

        // Cập nhật lại trạng thái party cho các thành viên đang có trong bảng DPS
        for (stat in combatStats.values) {
            stat.isParty = isPartyMember(stat.id, stat.name)
        }
        if (names.isNotEmpty()) {
            ScanStats.log("👥 Party (${names.size}): ${names.take(5).joinToString(", ")}")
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
            ScanStats.log("👥 Party: $name vừa vào nhóm.")
        }
    }

    private fun handleHealthUpdate(p: Map<Int, Any?>) {
        val delta = (p[2] as? Number)?.toDouble() ?: return
        val causerId = (p[6] as? Number)?.toLong() ?: return
        if (causerId <= 0L || delta == 0.0) return

        // CHỈ tính DPS/Heal cho NGƯỜI CHƠI THẬT (lọc bỏ hoàn toàn quái vật / Player #...)
        val realPlayerName = playerNames[causerId] ?: return
        val amount = abs(delta).toLong()
        if (amount <= 0L || amount > 500_000L) return

        if (combatStartMs == 0L) combatStartMs = System.currentTimeMillis()
        val inParty = isPartyMember(causerId, realPlayerName)
        val entry = combatStats.computeIfAbsent(causerId) {
            CombatMemberStats(causerId, realPlayerName, isParty = inParty)
        }
        entry.name = realPlayerName
        entry.isParty = inParty
        entry.lastActionMs = System.currentTimeMillis()

        if (delta < 0.0) {
            entry.damage += amount
        } else {
            entry.healing += amount
        }
        ScanStats.notifyListeners()
    }

    private fun handleUpdateFame(p: Map<Int, Any?>) {
        val rawZoneFame = (p[2] as? Number)?.toLong() ?: 0L
        val isPremium = (p[5] as? Boolean) == true
        val rawSatchel = (p[10] as? Number)?.toLong() ?: 0L

        var gain = rawZoneFame / 10_000L
        if (isPremium) gain = (gain * 15L) / 10L
        gain += rawSatchel / 10_000L

        if (gain > 0L) {
            redFame.addAndGet(gain)
            ScanStats.notifyListeners()
        }
    }

    private fun handleUpdateReSpecPoints(p: Map<Int, Any?>) {
        val rawCredits = (p[2] as? Number)?.toLong() ?: 0L
        val credits = rawCredits / 10_000L
        if (credits > 0L) {
            yellowFame.addAndGet(credits)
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
                ScanStats.notifyListeners()
            }
        }
    }

    private fun handleGrabbedLoot(p: Map<Int, Any?>) {
        val isSilver = (p[3] as? Boolean) == true
        val looter = (p[2] as? String)?.trim().orEmpty().ifEmpty { return }
        val rawQty = (p[5] as? Number)?.toLong() ?: 1L

        if (isSilver) {
            val silver = if (rawQty >= 10_000L) rawQty / 10_000L else rawQty
            if (silver > 0L) {
                silverGained.addAndGet(silver)
                ScanStats.notifyListeners()
            }
            return
        }

        val source = (p[1] as? String)?.trim().orEmpty().ifEmpty { "Quái / Rương" }
        val itemNum = (p[4] as? Number)?.toInt()
        val itemStr = (p[4] as? String)?.trim()
        val itemName = itemStr?.takeIf { it.isNotEmpty() } ?: "Item #${itemNum ?: "?"}"

        val entry = LootEntry(
            timeText = timeFormat.format(Date()),
            looter = looter,
            itemName = itemName,
            quantity = rawQty.toInt().coerceAtLeast(1),
            source = source
        )
        lootLog.add(0, entry)
        while (lootLog.size > 50) {
            lootLog.removeAt(lootLog.lastIndex)
        }
        ScanStats.notifyListeners()
    }
}
