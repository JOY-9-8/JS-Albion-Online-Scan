package com.tnc.jsalbionscan.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bản đồ Open World + Roads of Avalon (từ world_graph.tsv 1,427 map chính chủ):
 * - Thông tin đầy đủ Ava Road (Tier, Rương Green/Blue/Gold, Bãi Gather Lớn/Nhỏ, Cổng Brecilien)
 * - Tự động nối cổng Ava Road đã quét / đi qua trong map hiện tại
 * - Tìm tuyến đường thoát gank an toàn gần nhất (TUYỆT ĐỐI KHÔNG chỉ vào Static Dungeon)
 * - Tách riêng hiển thị Open World và Static Dungeon ("Static: <Tên>")
 */
object MapRepository {

    data class GatherSpot(
        val resource: String, // Ore, Wood, Fiber, Hide, Stone
        val isLarge: Boolean  // true = Bãi lớn, false = Bãi nhỏ
    )

    data class ZoneNode(
        val id: String,
        val name: String,
        val type: String, // CITY, BLUE, YELLOW, RED, BLACK, AVA, STATIC, OTHER
        val tier: String,
        val greenChests: Int,
        val blueChests: Int,
        val goldChests: Int,
        val gatherSpots: List<GatherSpot>,
        val staticNeighbors: List<String>
    )

    data class AvaLink(
        val fromId: String,
        val toId: String,
        val discoveredAtMs: Long,
        val expiresAtMs: Long
    )

    data class RouteStep(
        val zoneId: String,
        val zoneName: String,
        val zoneType: String,
        val viaAvaPortal: Boolean
    )

    data class SafeRoute(
        val label: String,
        val destinationName: String,
        val hops: Int,
        val steps: List<RouteStep>
    )

    private const val PREFS_NAME = "js_albion_ava_map_prefs"
    private const val KEY_AVA_LINKS = "ava_links_json"
    private const val DEFAULT_AVA_TTL_MS = 8L * 60L * 60L * 1000L // 8 giờ

    private val zonesById = ConcurrentHashMap<String, ZoneNode>()
    private val zoneIdByLowerName = ConcurrentHashMap<String, String>()
    private val avaLinks = ConcurrentHashMap<String, AvaLink>() // key = sorted "idA|idB"
    private val brecilienPortalZones = ConcurrentHashMap.newKeySet<String>()
    private val loaded = AtomicBoolean(false)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var appContext: Context? = null
    @Volatile var currentClusterId: String = ""
    @Volatile var currentZoneName: String = "Đang nhận diện..."
    @Volatile var currentZoneType: String = "OTHER"

    fun initAsync(context: Context) {
        appContext = context.applicationContext
        if (!loaded.compareAndSet(false, true)) return
        val ctx = context.applicationContext
        ioExecutor.execute {
            try {
                ctx.assets.open("world_graph.tsv").use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                        for (line in lines) {
                            val parts = line.split('\t')
                            if (parts.size < 3) continue
                            val id = parts[0].trim()
                            val name = parts[1].trim()
                            val type = parts[2].trim()
                            val tier = parts.getOrNull(3)?.trim().orEmpty()
                            val avaMeta = parts.getOrNull(4)?.trim().orEmpty()
                            val neighborsRaw = parts.getOrNull(5)?.trim().orEmpty()

                            var g = 0
                            var b = 0
                            var y = 0
                            val spots = ArrayList<GatherSpot>()
                            if (avaMeta.isNotEmpty()) {
                                val metaParts = avaMeta.split('|')
                                val chestStr = metaParts.getOrNull(0).orEmpty()
                                for (kv in chestStr.split(',')) {
                                    val pair = kv.split(':')
                                    if (pair.size != 2) continue
                                    val cnt = pair[1].toIntOrNull() ?: 0
                                    when (pair[0]) {
                                        "G" -> g = cnt
                                        "B" -> b = cnt
                                        "Y" -> y = cnt
                                    }
                                }
                                val resStr = metaParts.getOrNull(1).orEmpty()
                                if (resStr.isNotEmpty()) {
                                    for (kv in resStr.split(',')) {
                                        val pair = kv.split(':')
                                        if (pair.size != 2) continue
                                        spots.add(GatherSpot(pair[0], pair[1] == "L"))
                                    }
                                }
                            }

                            val neighbors = if (neighborsRaw.isNotEmpty()) {
                                neighborsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            } else {
                                emptyList()
                            }
                            if (id.isEmpty() || name.isEmpty()) continue
                            zonesById[id] = ZoneNode(id, name, type, tier, g, b, y, spots, neighbors)
                            zoneIdByLowerName[name.lowercase()] = id
                        }
                    }
                }
                loadPersistedLinks(ctx)
            } catch (_: Exception) {
            }
        }
    }

    fun getZone(id: String?): ZoneNode? {
        if (id.isNullOrBlank()) return null
        val clean = normalizeClusterId(id)
        return zonesById[clean] ?: zonesById[id.trim()]
    }

    fun findClusterId(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val base = normalizeClusterId(clean)
        if (zonesById.containsKey(base)) return base
        if (zonesById.containsKey(clean)) return clean
        val byName = zoneIdByLowerName[clean.lowercase()]
        if (byName != null) return byName
        val noLeadingZeros = base.trimStart('0')
        if (noLeadingZeros.isNotEmpty() && zonesById.containsKey(noLeadingZeros)) return noLeadingZeros
        return null
    }

    private fun normalizeClusterId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.contains('@')) {
            val left = trimmed.substringBefore('@').trim()
            val right = trimmed.substringAfter('@').trim()
            if (zonesById.containsKey(right)) return right
            if (zonesById.containsKey(left)) return left
            return left
        }
        return trimmed
    }

    fun onEnteredCluster(rawCluster: String?): ZoneNode? {
        val newId = findClusterId(rawCluster) ?: return null
        val newNode = zonesById[newId] ?: return null
        val prevId = currentClusterId

        if (prevId.isNotEmpty() && prevId != newId) {
            val prevNode = zonesById[prevId]
            val isStaticNeighbor = prevNode?.staticNeighbors?.contains(newId) == true ||
                newNode.staticNeighbors.contains(prevId)
            val involvesAva = prevNode?.type == "AVA" || newNode.type == "AVA"
            if (involvesAva || (!isStaticNeighbor && prevNode != null && prevNode.type != "CITY" && newNode.type != "CITY")) {
                recordAvaLink(prevId, newId)
            }
            if (prevNode?.type == "AVA" && isBrecilienId(newId)) {
                brecilienPortalZones.add(prevId)
            } else if (newNode.type == "AVA" && isBrecilienId(prevId)) {
                brecilienPortalZones.add(newId)
            }
        }

        currentClusterId = newId
        currentZoneName = newNode.name
        currentZoneType = newNode.type
        return newNode
    }

    fun onSawTunnelExit(params: Map<Int, Any?>): String? {
        val curId = currentClusterId
        if (curId.isEmpty()) return null
        for ((_, value) in params) {
            val s = (value as? String)?.trim().orEmpty()
            if (s.length < 3 || s.length > 64) continue
            val destId = findClusterId(s)
            if (destId != null && destId != curId) {
                recordAvaLink(curId, destId)
                if (isBrecilienId(destId)) {
                    brecilienPortalZones.add(curId)
                }
                return zonesById[destId]?.name ?: destId
            }
        }
        return null
    }

    fun markBrecilienPortalInCurrentZone(): Boolean {
        val curId = currentClusterId
        if (curId.isEmpty()) return false
        val added = brecilienPortalZones.add(curId)
        if (zonesById.containsKey("5000")) {
            recordAvaLink(curId, "5000")
        }
        return added
    }

    fun hasBrecilienPortal(clusterId: String): Boolean {
        if (clusterId.isBlank()) return false
        if (brecilienPortalZones.contains(clusterId)) return true
        for (link in avaLinks.values) {
            if ((link.fromId == clusterId && isBrecilienId(link.toId)) ||
                (link.toId == clusterId && isBrecilienId(link.fromId))
            ) {
                return true
            }
        }
        return false
    }

    private fun isBrecilienId(id: String): Boolean {
        if (id == "5000" || id == "5003") return true
        return zonesById[id]?.name?.contains("Brecilien", ignoreCase = true) == true
    }

    fun recordAvaLink(idA: String, idB: String) {
        if (idA.isBlank() || idB.isBlank() || idA == idB) return
        val key = if (idA < idB) "$idA|$idB" else "$idB|$idA"
        val now = System.currentTimeMillis()
        avaLinks[key] = AvaLink(idA, idB, now, now + DEFAULT_AVA_TTL_MS)
        pruneExpiredLinks()
        persistLinksAsync()
    }

    fun clearAvaLinks() {
        avaLinks.clear()
        brecilienPortalZones.clear()
        persistLinksAsync()
    }

    fun getDirectAvaConnections(clusterId: String): List<Pair<ZoneNode, AvaLink>> {
        pruneExpiredLinks()
        if (clusterId.isBlank()) return emptyList()
        val out = ArrayList<Pair<ZoneNode, AvaLink>>()
        for (link in avaLinks.values) {
            val otherId = when (clusterId) {
                link.fromId -> link.toId
                link.toId -> link.fromId
                else -> continue
            }
            val node = zonesById[otherId] ?: continue
            out.add(node to link)
        }
        return out.sortedByDescending { it.second.discoveredAtMs }
    }

    fun getTotalActiveAvaLinks(): Int {
        pruneExpiredLinks()
        return avaLinks.size
    }

    fun getZoneBadge(type: String): String = when (type) {
        "CITY" -> "🏙️"
        "BLUE" -> "🔵"
        "YELLOW" -> "🟡"
        "RED" -> "🔴"
        "BLACK" -> "⚫"
        "AVA" -> "🟣"
        "STATIC" -> "⚔️"
        else -> "🗺️"
    }

    fun getResourceIcon(resource: String): String = when (resource) {
        "Ore" -> "⛏️"
        "Wood" -> "🪵"
        "Fiber" -> "🌿"
        "Hide" -> "🦊"
        "Stone" -> "🪨"
        else -> "📦"
    }

    fun formatGatherSpots(spots: List<GatherSpot>): String {
        if (spots.isEmpty()) return "Không có bãi tài nguyên"
        val large = spots.filter { it.isLarge }.joinToString(" ") { "${getResourceIcon(it.resource)}${it.resource}" }
        val small = spots.filter { !it.isLarge }.joinToString(" ") { "${getResourceIcon(it.resource)}${it.resource}" }
        return when {
            large.isNotEmpty() && small.isNotEmpty() -> "Lớn: $large | Nhỏ: $small"
            large.isNotEmpty() -> "Lớn: $large"
            else -> "Nhỏ: $small"
        }
    }

    fun formatAvaCompactTag(node: ZoneNode): String {
        if (node.type != "AVA") return if (node.tier.isNotEmpty()) node.tier else ""
        val parts = ArrayList<String>()
        if (node.tier.isNotEmpty()) parts.add(node.tier)
        val chests = buildString {
            if (node.greenChests > 0) append("🟢${node.greenChests}")
            if (node.blueChests > 0) append("🔵${node.blueChests}")
            if (node.goldChests > 0) append("🟡${node.goldChests}")
        }
        if (chests.isNotEmpty()) parts.add(chests)
        if (node.gatherSpots.isNotEmpty()) {
            parts.add(node.gatherSpots.joinToString("") { "${getResourceIcon(it.resource)}${if (it.isLarge) "L" else "N"}" })
        }
        return parts.joinToString(" ")
    }

    private fun hopCost(type: String, viaAva: Boolean): Int {
        if (viaAva) return 2
        return when (type) {
            "CITY", "BLUE", "YELLOW" -> 1
            "AVA" -> 2
            "RED" -> 3
            "BLACK" -> 4
            else -> 99
        }
    }

    /**
     * Tìm tuyến đường thoát gank an toàn nhất từ map hiện tại:
     * - TUYỆT ĐỐI KHÔNG đi qua Static Dungeon (STATIC) hoặc vùng không hợp lệ (OTHER).
     */
    fun findSafeEscapeRoutes(startId: String = currentClusterId): List<SafeRoute> {
        pruneExpiredLinks()
        if (startId.isBlank() || !zonesById.containsKey(startId)) return emptyList()

        val results = ArrayList<SafeRoute>()
        findShortestPath(startId) { it.type == "CITY" }?.let {
            results.add(it.copy(label = "🏙️ Về Thành / Rest gần nhất"))
        }
        findShortestPath(startId) { it.type == "BLUE" || it.type == "YELLOW" }?.let { route ->
            if (results.none { it.destinationName == route.destinationName }) {
                results.add(route.copy(label = "🛡️ Về vùng Xanh / Vàng"))
            }
        }
        return results
    }

    private data class PathState(
        val id: String,
        val cost: Int,
        val hops: Int
    )

    private fun findShortestPath(startId: String, isGoal: (ZoneNode) -> Boolean): SafeRoute? {
        val startNode = zonesById[startId] ?: return null
        if (isGoal(startNode)) {
            return SafeRoute(
                label = "🛡️ Đang ở vùng an toàn",
                destinationName = startNode.name,
                hops = 0,
                steps = listOf(RouteStep(startNode.id, startNode.name, startNode.type, false))
            )
        }

        val avaAdj = HashMap<String, MutableList<String>>()
        for (link in avaLinks.values) {
            avaAdj.getOrPut(link.fromId) { ArrayList() }.add(link.toId)
            avaAdj.getOrPut(link.toId) { ArrayList() }.add(link.fromId)
        }

        val dist = HashMap<String, Int>()
        val parent = HashMap<String, Pair<String, Boolean>>()
        val pq = PriorityQueue<PathState>(compareBy<PathState> { it.cost }.thenBy { it.hops })

        dist[startId] = 0
        pq.add(PathState(startId, 0, 0))

        var goalId: String? = null
        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (cur.cost > (dist[cur.id] ?: Int.MAX_VALUE)) continue
            if (cur.hops > 12) continue

            val curNode = zonesById[cur.id] ?: continue
            if (cur.id != startId && isGoal(curNode)) {
                goalId = cur.id
                break
            }

            // 1) Cổng Open World tĩnh — BỎ QUA HOÀN TOÀN STATIC & OTHER
            for (nextId in curNode.staticNeighbors) {
                val nextNode = zonesById[nextId] ?: continue
                if (nextNode.type == "STATIC" || nextNode.type == "OTHER") continue
                val newCost = cur.cost + hopCost(nextNode.type, viaAva = false)
                if (newCost < (dist[nextId] ?: Int.MAX_VALUE)) {
                    dist[nextId] = newCost
                    parent[nextId] = cur.id to false
                    pq.add(PathState(nextId, newCost, cur.hops + 1))
                }
            }

            // 2) Cổng Avalon Road sống đã quét trong ngày
            val avaNeighbors = avaAdj[cur.id] ?: continue
            for (nextId in avaNeighbors) {
                val nextNode = zonesById[nextId] ?: continue
                if (nextNode.type == "STATIC" || nextNode.type == "OTHER") continue
                val newCost = cur.cost + hopCost(nextNode.type, viaAva = true)
                if (newCost < (dist[nextId] ?: Int.MAX_VALUE)) {
                    dist[nextId] = newCost
                    parent[nextId] = cur.id to true
                    pq.add(PathState(nextId, newCost, cur.hops + 1))
                }
            }
        }

        val foundGoal = goalId ?: return null
        val steps = ArrayList<RouteStep>()
        var cursor: String? = foundGoal
        while (cursor != null) {
            val node = zonesById[cursor] ?: break
            val pInfo = parent[cursor]
            steps.add(RouteStep(node.id, node.name, node.type, pInfo?.second == true))
            cursor = pInfo?.first
        }
        steps.reverse()
        val destNode = zonesById[foundGoal] ?: return null
        return SafeRoute(
            label = "🛡️ Tuyến đường an toàn",
            destinationName = destNode.name,
            hops = (steps.size - 1).coerceAtLeast(0),
            steps = steps
        )
    }

    private fun pruneExpiredLinks() {
        val now = System.currentTimeMillis()
        avaLinks.entries.removeIf { it.value.expiresAtMs <= now }
    }

    private fun loadPersistedLinks(context: Context) {
        try {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_AVA_LINKS, null) ?: return
            val arr = JSONArray(raw)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val from = obj.optString("f", "")
                val to = obj.optString("t", "")
                val disc = obj.optLong("d", now)
                val exp = obj.optLong("e", 0L)
                if (from.isNotEmpty() && to.isNotEmpty() && exp > now) {
                    val key = if (from < to) "$from|$to" else "$to|$from"
                    avaLinks[key] = AvaLink(from, to, disc, exp)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun persistLinksAsync() {
        val ctx = appContext ?: return
        ioExecutor.execute {
            try {
                val arr = JSONArray()
                for (link in avaLinks.values) {
                    arr.put(
                        JSONObject().apply {
                            put("f", link.fromId)
                            put("t", link.toId)
                            put("d", link.discoveredAtMs)
                            put("e", link.expiresAtMs)
                        }
                    )
                }
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_AVA_LINKS, arr.toString())
                    .apply()
            } catch (_: Exception) {
            }
        }
    }
}
