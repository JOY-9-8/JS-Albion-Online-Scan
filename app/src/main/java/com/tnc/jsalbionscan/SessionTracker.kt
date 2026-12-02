package com.tnc.jsalbionscan

import com.tnc.jsalbionscan.net.MarketPriceUpdate
import com.tnc.jsalbionscan.photon.Protocol16Decoder
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Bộ theo dõi phiên chơi trực tiếp chuẩn mã sự kiện từ Triky313/AlbionOnline-StatisticsAnalysis:
 * - Tự động nhận dạng thành phố khi di chuyển (Join = Op 2, ChangeCluster = Op 41)
 * - Market (AuctionGetOffers = Op 81, AuctionGetRequests = Op 82)
 * - Loot (OtherGrabbedLoot = Ev 278)
 * - Fame Đỏ (UpdateFame = Ev 82) + Fame Vàng (UpdateReSpecPoints = Ev 84) + Fame/giờ
 * - Silver (UpdateMoney = Ev 81 + Loot Silver Ev 278) + Silver/giờ
 * - DPS & Heal Meter Party (HealthUpdate = Ev 6, NewCharacter = Ev 29, PartyJoined = Ev 230/232)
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
        var damage: Long = 0L,
        var healing: Long = 0L,
        var lastActionMs: Long = System.currentTimeMillis()
    )

    // Exact EventCodes from Triky313/AlbionOnline-StatisticsAnalysis (main)
    private const val EV_HEALTH_UPDATE = 6
    private const val EV_NEW_CHARACTER = 29
    private const val EV_UPDATE_MONEY = 81
    private const val EV_UPDATE_FAME = 82
    private const val EV_UPDATE_RESPEC_POINTS = 84
    private const val EV_PARTY_JOINED = 230
    private const val EV_PARTY_PLAYER_JOINED = 232
    private const val EV_OTHER_GRABBED_LOOT = 278

    // Exact OperationCodes from Triky313/AlbionOnline-StatisticsAnalysis (main)
    private const val OP_JOIN = 2
    private const val OP_CHANGE_CLUSTER = 41
    private const val OP_AUCTION_GET_OFFERS = 81
    private const val OP_AUCTION_GET_REQUESTS = 82

    // Bản đồ Cluster Index -> Thành phố chuẩn Albion Online (gồm cả Market / Bank / Portal sub-clusters)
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

    val redFame = AtomicLong(0L)
    val yellowFame = AtomicLong(0L)
    val silverGained = AtomicLong(0L)
    val lootLog = CopyOnWriteArrayList<LootEntry>()

    private val entityNames = ConcurrentHashMap<Long, String>()
    private val combatStats = ConcurrentHashMap<Long, CombatMemberStats>()

    fun resolveCityFromCluster(rawCluster: String?): String? {
        val clean = rawCluster?.trim().orEmpty()
        if (clean.isEmpty()) return null
        // Trích mã cluster trước dấu '@' hoặc '-' (VD: "2004", "3005@...", "0007-Market")
        val base = clean.substringBefore('@').substringBefore('-').trim()
        clusterToCity[base]?.let { return it }
        // Kiểm tra tên thành phố trực tiếp nếu có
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

    fun getTopDamageMembers(limit: Int = 8): List<CombatMemberStats> {
        return combatStats.values
            .filter { it.damage > 0L || it.healing > 0L }
            .sortedByDescending { it.damage + it.healing }
            .take(limit)
    }

    fun handleDecodedMessage(
        msg: Protocol16Decoder.DecodedMessage,
        onMarketPrice: ((MarketPriceUpdate) -> Unit)? = null
    ) {
        val p = msg.params
        if (msg.msgType == 3) {
            // OperationResponse: opCode nằm ở param[253] hoặc msg.code
            val opCode = (p[253] as? Number)?.toInt() ?: msg.code
            when (opCode) {
                OP_JOIN -> handleJoinResponse(p)
                OP_CHANGE_CLUSTER -> handleChangeClusterResponse(p)
                OP_AUCTION_GET_OFFERS -> handleAuctionResponse(p, isRequest = false, onMarketPrice = onMarketPrice)
                OP_AUCTION_GET_REQUESTS -> handleAuctionResponse(p, isRequest = true, onMarketPrice = onMarketPrice)
            }
            return
        }

        if (msg.msgType == 4) {
            // EventData: eventCode nằm ở param[252] hoặc msg.code
            val eventCode = (p[252] as? Number)?.toInt() ?: msg.code
            when (eventCode) {
                EV_NEW_CHARACTER -> handleNewCharacter(p)
                EV_PARTY_JOINED, EV_PARTY_PLAYER_JOINED -> handlePartyInfo(p)
                EV_HEALTH_UPDATE -> handleHealthUpdate(p)
                EV_UPDATE_FAME -> handleUpdateFame(p)
                EV_UPDATE_RESPEC_POINTS -> handleUpdateReSpecPoints(p)
                EV_UPDATE_MONEY -> handleUpdateMoney(p)
                EV_OTHER_GRABBED_LOOT -> handleGrabbedLoot(p)
            }
        }
    }

    private fun handleJoinResponse(p: Map<Int, Any?>) {
        val userObjId = (p[0] as? Number)?.toLong()
        val username = (p[2] as? String)?.trim()
        if (userObjId != null && !username.isNullOrEmpty()) {
            entityNames[userObjId] = username
            combatStats[userObjId]?.name = username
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
                if (locCity != null) {
                    ScanStats.currentCity = locCity
                }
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
        if (name.isNotEmpty()) {
            entityNames[id] = name
            combatStats[id]?.name = name
        }
    }

    private fun handlePartyInfo(p: Map<Int, Any?>) {
        val names = (p[5] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val singleName = (p[2] as? String)?.trim()
        if (!singleName.isNullOrEmpty()) {
            ScanStats.log("Party: $singleName đã tham gia.")
        } else if (names.isNotEmpty()) {
            ScanStats.log("Party (${names.size}): ${names.take(5).joinToString(", ")}")
        }
    }

    private fun handleHealthUpdate(p: Map<Int, Any?>) {
        val delta = (p[2] as? Number)?.toDouble() ?: return
        val causerId = (p[6] as? Number)?.toLong() ?: return
        if (causerId <= 0L || delta == 0.0) return

        val amount = abs(delta).toLong()
        if (amount <= 0L || amount > 500_000L) return

        if (combatStartMs == 0L) combatStartMs = System.currentTimeMillis()
        val name = entityNames[causerId] ?: "Player #$causerId"
        val entry = combatStats.computeIfAbsent(causerId) { CombatMemberStats(causerId, name) }
        entry.name = entityNames[causerId] ?: entry.name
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
