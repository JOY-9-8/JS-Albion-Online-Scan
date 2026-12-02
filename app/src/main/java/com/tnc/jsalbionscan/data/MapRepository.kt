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
 * Bản đồ Open World + Roads of Avalon (từ world_graph.tsv 1,427 map chính chủ)
 * + Ghi nhận tự động các cổng Avalon Road đã đi qua / đã quét trong map hiện tại
 * + Tìm tuyến đường thoát gank / về thành an toàn gần nhất (Weighted Dijkstra).
 */
object MapRepository {

    data class ZoneNode(
        val id: String,
        val name: String,
        val type: String, // CITY, BLUE, YELLOW, RED, BLACK, AVA, OTHER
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
                            val neighbors = if (parts.size >= 4 && parts[3].isNotBlank()) {
                                parts[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            } else {
                                emptyList()
                            }
                            if (id.isEmpty() || name.isEmpty()) continue
                            zonesById[id] = ZoneNode(id, name, type, neighbors)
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
        // Thử bỏ tiền tố 0 thừa (vd "0007" -> "7")
        val noLeadingZeros = base.trimStart('0')
        if (noLeadingZeros.isNotEmpty() && zonesById.containsKey(noLeadingZeros)) return noLeadingZeros
        return null
    }

    private fun normalizeClusterId(raw: String): String {
        val trimmed = raw.trim()
        // Nếu dạng "guid@2209" lấy phần sau @; nếu dạng "TNL-001@..." lấy phần trước @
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
                return zonesById[destId]?.name ?: destId
            }
        }
        return null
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
        else -> "🗺️"
    }

    private fun hopCost(type: String, viaAva: Boolean): Int {
        if (viaAva) return 2
        return when (type) {
            "CITY", "BLUE", "YELLOW" -> 1
            "AVA" -> 2
            "RED" -> 3
            "BLACK" -> 4
            else -> 3
        }
    }

    /**
     * Tìm tuyến đường thoát gank an toàn nhất từ map hiện tại:
     * - Ưu tiên tuyến về Thành / Rest / Portal City gần nhất (CITY)
     * - Và tuyến về vùng Xanh/Vàng an toàn (BLUE / YELLOW) nếu có đường nối (qua Ava hoặc Royal)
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

        // Xây map cạnh Ava 2 chiều
        val avaAdj = HashMap<String, MutableList<String>>()
        for (link in avaLinks.values) {
            avaAdj.getOrPut(link.fromId) { ArrayList() }.add(link.toId)
            avaAdj.getOrPut(link.toId) { ArrayList() }.add(link.fromId)
        }

        val dist = HashMap<String, Int>()
        val parent = HashMap<String, Pair<String, Boolean>>() // childId -> (parentId, viaAva)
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

            // 1) Cổng Open World tĩnh
            for (nextId in curNode.staticNeighbors) {
                val nextNode = zonesById[nextId] ?: continue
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
