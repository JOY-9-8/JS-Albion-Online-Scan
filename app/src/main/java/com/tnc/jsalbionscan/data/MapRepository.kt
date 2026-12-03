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

    data class ZoneObjective(
        val key: String,
        val icon: String,
        val title: String,
        val unlockAtMs: Long, // 0 = đang mở / hoạt động
        val updatedAtMs: Long
    )

    private const val PREFS_NAME = "js_albion_ava_map_prefs"
    private const val KEY_AVA_LINKS = "ava_links_json"
    private const val KEY_HO_ZONES = "ho_zones_json"
    private const val DEFAULT_AVA_TTL_MS = 8L * 60L * 60L * 1000L // 8 giờ

    private val zonesById = ConcurrentHashMap<String, ZoneNode>()
    private val zoneIdByLowerName = ConcurrentHashMap<String, String>()
    private val avaLinks = ConcurrentHashMap<String, AvaLink>() // key = sorted "idA|idB"
    private val brecilienPortalZones = ConcurrentHashMap.newKeySet<String>()
    private val hideoutZones = ConcurrentHashMap.newKeySet<String>()
    private val denByParentZone = ConcurrentHashMap<String, String>()
    private val activeZoneObjectives = ConcurrentHashMap<String, ZoneObjective>()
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
                            if (type == "DEN" && id.startsWith("BLACKBANK-")) {
                                val parentId = id.removePrefix("BLACKBANK-")
                                if (parentId.isNotEmpty()) denByParentZone[parentId] = id
                            }
                        }
                    }
                }
                loadPersistedLinks(ctx)
                loadHideoutZones(ctx)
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
        val raw = rawCluster?.trim().orEmpty()
        if (raw.contains("HIDEOUT", ignoreCase = true) && currentClusterId.isNotEmpty()) {
            markHideoutZone(currentClusterId)
            return zonesById[currentClusterId]
        }
        val newId = findClusterId(raw) ?: return null
        val newNode = zonesById[newId] ?: return null
        val prevId = currentClusterId

        if (prevId.isNotEmpty() && prevId != newId) {
            val prevNode = zonesById[prevId]
            val isStaticNeighbor = prevNode?.staticNeighbors?.contains(newId) == true ||
                newNode.staticNeighbors.contains(prevId) ||
                denByParentZone[prevId] == newId || denByParentZone[newId] == prevId
            val involvesAva = prevNode?.type == "AVA" || newNode.type == "AVA"
            if (involvesAva || (!isStaticNeighbor && prevNode != null && !isSafeHavenType(prevNode.type) && !isSafeHavenType(newNode.type))) {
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
        if (prevId != newId) {
            activeZoneObjectives.clear()
        }
        return newNode
    }

    fun clearZoneObjectives() {
        activeZoneObjectives.clear()
    }

    fun recordPublicObjective(key: String, icon: String, title: String, unlockAtMs: Long = 0L) {
        if (key.isBlank() || title.isBlank()) return
        val now = System.currentTimeMillis()
        activeZoneObjectives[key] = ZoneObjective(key, icon, title, unlockAtMs, now)
    }

    fun removePublicObjective(key: String) {
        activeZoneObjectives.remove(key)
    }

    fun removePublicObjectivesByPrefix(prefix: String) {
        activeZoneObjectives.entries.removeIf { it.key.startsWith(prefix) }
    }

    fun getActiveZoneObjectives(): List<ZoneObjective> {
        val now = System.currentTimeMillis()
        activeZoneObjectives.entries.removeIf { (_, obj) ->
            (now - obj.updatedAtMs > 12L * 60_000L) ||
                (obj.unlockAtMs > 0L && now - obj.unlockAtMs > 10L * 60_000L)
        }
        return activeZoneObjectives.values
            .sortedWith(compareBy<ZoneObjective> { if (it.unlockAtMs > now) it.unlockAtMs else Long.MAX_VALUE }.thenByDescending { it.updatedAtMs })
    }

    fun extractDotNetUnlockTimesMs(params: Map<Int, Any?>): List<Long> {
        val now = System.currentTimeMillis()
        val out = ArrayList<Long>()
        fun visit(v: Any?) {
            when (v) {
                is Number -> {
                    val ticks = v.toLong()
                    if (ticks in 638_000_000_000_000_000L..655_000_000_000_000_000L) {
                        val ms = (ticks - 621_355_968_000_000_000L) / 10_000L
                        if (ms in (now - 120_000L)..(now + 4L * 3600_000L)) out.add(ms)
                    }
                }
                is List<*> -> v.forEach { visit(it) }
            }
        }
        params.values.forEach { visit(it) }
        return out
    }

    fun extractDotNetUnlockTimeMs(params: Map<Int, Any?>): Long =
        extractDotNetUnlockTimesMs(params).firstOrNull() ?: 0L

    fun extractAllStrings(params: Map<Int, Any?>): List<String> {
        val out = ArrayList<String>()
        fun visit(v: Any?) {
            when (v) {
                is String -> if (v.isNotBlank()) out.add(v.trim())
                is List<*> -> v.forEach { visit(it) }
            }
        }
        params.values.forEach { visit(it) }
        return out
    }

    fun markHideoutZone(clusterId: String) {
        if (clusterId.isBlank()) return
        if (hideoutZones.add(clusterId)) {
            persistHideoutZonesAsync()
        }
    }

    fun isHideoutZone(clusterId: String): Boolean = hideoutZones.contains(clusterId)

    private fun isSafeHavenType(type: String): Boolean =
        type == "CITY" || type == "PORTAL" || type == "REST" || type == "DEN"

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
        "HO" -> "🏠"
        "CITY" -> "🏙️"
        "PORTAL" -> "🌀"
        "REST" -> "🏕️"
        "DEN" -> "🏴"
        "BLUE" -> "🔵"
        "YELLOW" -> "🟡"
        "RED" -> "🔴"
        "BLACK" -> "⚫"
        "AVA" -> "🟣"
        "STATIC" -> "⚔️"
        else -> "🗺️"
    }

    fun safetyPriority(node: ZoneNode): Int {
        if (hideoutZones.contains(node.id)) return 0
        return when (node.type) {
            "CITY" -> 1
            "PORTAL" -> 2
            "REST" -> 3
            "DEN" -> 4
            "BLUE" -> 5
            "YELLOW" -> 6
            "AVA" -> 7
            "RED" -> 8
            "BLACK" -> 9
            "STATIC" -> 98
            else -> 99
        }
    }

    fun getSmartNeighbors(clusterId: String): List<ZoneNode> {
        val cur = zonesById[clusterId] ?: return emptyList()
        val ids = LinkedHashSet<String>()
        ids.addAll(cur.staticNeighbors)
        denByParentZone[clusterId]?.let { ids.add(it) }
        return ids.mapNotNull { zonesById[it] }.sortedBy { safetyPriority(it) }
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
            "CITY", "PORTAL", "REST", "DEN", "BLUE", "YELLOW" -> 1
            "AVA" -> 2
            "RED" -> 3
            "BLACK" -> 4
            else -> 99
        }
    }

    /**
     * Tìm & sắp xếp thông minh top 3 tuyến đường thoát gank an toàn nhất:
     * Ưu tiên HO (Hideout) · Den (Smuggler's Den) · Rest · Portal · City · Blue/Yellow.
     * TUYỆT ĐỐI KHÔNG đi qua Static Dungeon (STATIC).
     */
    fun findSafeEscapeRoutes(startId: String = currentClusterId): List<SafeRoute> {
        pruneExpiredLinks()
        if (startId.isBlank() || !zonesById.containsKey(startId)) return emptyList()

        val candidates = ArrayList<SafeRoute>()
        if (hideoutZones.isNotEmpty()) {
            findShortestPath(startId) { hideoutZones.contains(it.id) }?.let {
                candidates.add(it.copy(label = "🏠 Về HO gần nhất"))
            }
        }
        findShortestPath(startId) { it.type == "DEN" }?.let {
            candidates.add(it.copy(label = "🏴 Về Den gần nhất"))
        }
        findShortestPath(startId) { it.type == "REST" }?.let {
            candidates.add(it.copy(label = "🏕️ Về Rest gần nhất"))
        }
        findShortestPath(startId) { it.type == "PORTAL" || it.type == "CITY" }?.let {
            val tag = if (zonesById[it.steps.lastOrNull()?.zoneId]?.type == "PORTAL") "🌀 Về Portal gần nhất" else "🏙️ Về City gần nhất"
            candidates.add(it.copy(label = tag))
        }
        findShortestPath(startId) { it.type == "BLUE" || it.type == "YELLOW" }?.let {
            candidates.add(it.copy(label = "🛡️ Về vùng Xanh / Vàng"))
        }

        val seenDest = HashSet<String>()
        return candidates
            .sortedWith(compareBy<SafeRoute> { it.hops }.thenBy { it.steps.sumOf { s -> hopCost(s.zoneType, s.viaAvaPortal) } })
            .filter { seenDest.add(it.destinationName) }
            .take(3)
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

            // 1) Cổng Open World tĩnh + Smuggler's Den trong map — BỎ QUA HOÀN TOÀN STATIC & OTHER
            val allStaticIds = ArrayList<String>(curNode.staticNeighbors.size + 1).apply {
                addAll(curNode.staticNeighbors)
                denByParentZone[cur.id]?.let { add(it) }
            }
            for (nextId in allStaticIds) {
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

    private fun loadHideoutZones(context: Context) {
        try {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_HO_ZONES, null) ?: return
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val id = arr.optString(i, "").trim()
                if (id.isNotEmpty()) hideoutZones.add(id)
            }
        } catch (_: Exception) {
        }
    }

    private fun persistHideoutZonesAsync() {
        val ctx = appContext ?: return
        ioExecutor.execute {
            try {
                val arr = JSONArray()
                for (id in hideoutZones) arr.put(id)
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_HO_ZONES, arr.toString())
                    .apply()
            } catch (_: Exception) {
            }
        }
    }
}
