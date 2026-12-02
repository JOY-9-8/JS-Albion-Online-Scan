package com.tnc.jsalbionscan

import com.tnc.jsalbionscan.photon.Protocol16Decoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Bộ theo dõi phiên chơi trực tiếp (Loot, Fame Đỏ/Vàng, Silver, DPS/Heal Meter theo Party).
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

    // Mã sự kiện Albion Online (có thể cấu hình động từ server mà không cần cài lại APK)
    @Volatile var evNewCharacter: Int = 29
    @Volatile var evHealthUpdate: Int = 6
    @Volatile var evUpdateFame: Int = 82
    @Volatile var evUpdateMoney: Int = 81
    @Volatile var evOtherGrabbedLoot: Int = 275
    @Volatile var evPartyJoined: Int = 216
    @Volatile var evPartyPlayerJoined: Int = 218

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Volatile var sessionStartMs: Long = System.currentTimeMillis()
    @Volatile var combatStartMs: Long = 0L

    // Fame (Fame Đỏ = Combat Fame, Fame Vàng = Fame Credits / Respec)
    val redFame = AtomicLong(0L)
    val yellowFame = AtomicLong(0L)

    // Silver nhặt được trong phiên
    val silverGained = AtomicLong(0L)

    // Danh sách vật phẩm loot gần nhất
    val lootLog = CopyOnWriteArrayList<LootEntry>()

    // Bản đồ ObjectId -> Tên nhân vật + Thống kê DPS / Heal
    private val entityNames = ConcurrentHashMap<Long, String>()
    private val combatStats = ConcurrentHashMap<Long, CombatMemberStats>()

    fun resetSession() {
        sessionStartMs = System.currentTimeMillis()
        combatStartMs = 0L
        redFame.set(0L)
        yellowFame.set(0L)
        silverGained.set(0L)
        lootLog.clear()
        combatStats.clear()
        ScanStats.log("Đã reset phiên Fame / Silver / Loot / DPS!")
        ScanStats.notifyListeners()
    }

    fun getElapsedSeconds(): Long {
        return ((System.currentTimeMillis() - sessionStartMs) / 1000L).coerceAtLeast(1L)
    }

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

    fun handleDecodedMessage(msg: Protocol16Decoder.DecodedMessage) {
        if (msg.msgType != 4) return // Chỉ xử lý EventData
        val p = msg.params
        val eventCode = (p[252] as? Number)?.toInt() ?: msg.code

        when (eventCode) {
            evNewCharacter -> handleNewCharacter(p)
            evPartyJoined, evPartyPlayerJoined -> handlePartyInfo(p)
            evHealthUpdate -> handleHealthUpdate(p)
            evUpdateFame -> handleUpdateFame(p)
            evUpdateMoney -> handleUpdateMoney(p)
            evOtherGrabbedLoot -> handleGrabbedLoot(p)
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
        val ids = (p[4] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() } ?: emptyList()
        for (i in 0 until minOf(ids.size, names.size)) {
            if (names[i].isNotBlank()) {
                entityNames[ids[i]] = names[i]
                combatStats[ids[i]]?.name = names[i]
            }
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
        // Albion lưu Fame dạng fixed-point x10,000
        val rawGain = (p[2] as? Number)?.toLong() ?: 0L
        val rawCredits = (p[4] as? Number)?.toLong() ?: 0L
        val gain = if (rawGain >= 10_000L) rawGain / 10_000L else rawGain
        val credits = if (rawCredits >= 10_000L) rawCredits / 10_000L else rawCredits

        var changed = false
        if (gain > 0L) {
            redFame.addAndGet(gain)
            changed = true
        }
        if (credits > 0L) {
            yellowFame.addAndGet(credits)
            changed = true
        }
        if (changed) ScanStats.notifyListeners()
    }

    private fun handleUpdateMoney(p: Map<Int, Any?>) {
        val rawSilver = (p[1] as? Number)?.toLong() ?: (p[2] as? Number)?.toLong() ?: 0L
        val silver = if (rawSilver >= 10_000L) rawSilver / 10_000L else rawSilver
        if (silver in 1L..500_000_000L) {
            silverGained.addAndGet(silver)
            ScanStats.notifyListeners()
        }
    }

    private fun handleGrabbedLoot(p: Map<Int, Any?>) {
        val source = (p[1] as? String)?.trim().orEmpty().ifEmpty { "Rương / Quái" }
        val looter = (p[2] as? String)?.trim().orEmpty().ifEmpty { return }
        val itemNum = (p[4] as? Number)?.toInt()
        val itemStr = (p[4] as? String)?.trim()
        val qty = ((p[5] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
        val itemName = itemStr?.takeIf { it.isNotEmpty() } ?: "Item #${itemNum ?: "?"}"

        val entry = LootEntry(
            timeText = timeFormat.format(Date()),
            looter = looter,
            itemName = itemName,
            quantity = qty,
            source = source
        )
        lootLog.add(0, entry)
        while (lootLog.size > 50) {
            lootLog.removeAt(lootLog.lastIndex)
        }
        ScanStats.notifyListeners()
    }
}
