package com.tnc.jsalbionscan.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Tải và lưu cache (RAM + đĩa) đúng icon vật phẩm chính chủ từ Albion Online Render API:
 * https://render.albiononline.com/v1/item/{uniqueName}.png?size=64
 */
object ItemIconLoader {

    private val memoryCache = object : LruCache<String, Bitmap>(400) {}
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val failedKeys = ConcurrentHashMap.newKeySet<String>()
    private val executor = Executors.newFixedThreadPool(12)

    private fun safeFileName(uniqueName: String): String {
        return uniqueName.replace(Regex("[^A-Za-z0-9_@-]"), "_") + ".png"
    }

    fun getCached(uniqueName: String?): Bitmap? {
        if (uniqueName.isNullOrBlank() || uniqueName.startsWith("ITEM_")) return null
        return memoryCache.get(uniqueName)
    }

    fun getCachedSpell(spellUniqueName: String?): Bitmap? {
        if (spellUniqueName.isNullOrBlank()) return null
        return memoryCache.get("SPELL_$spellUniqueName")
    }

    fun getOrLoadSpell(context: Context, spellUniqueName: String?, onLoaded: () -> Unit): Bitmap? {
        if (spellUniqueName.isNullOrBlank()) return null
        val cacheKey = "SPELL_$spellUniqueName"
        memoryCache.get(cacheKey)?.let { return it }
        if (failedKeys.contains(cacheKey) || !inFlight.add(cacheKey)) return null
        val appCtx = context.applicationContext
        executor.execute {
            try {
                val cacheDir = File(appCtx.cacheDir, "albion_icons").apply { if (!exists()) mkdirs() }
                val cacheFile = File(cacheDir, safeFileName(cacheKey))
                if (cacheFile.exists() && cacheFile.length() > 100L) {
                    val bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
                    if (bmp != null) {
                        memoryCache.put(cacheKey, bmp)
                        onLoaded()
                        return@execute
                    }
                }
                val url = "https://render.albiononline.com/v1/spell/$spellUniqueName.png?size=64"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "JS-Albion-Online-Scan/2.17")
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        memoryCache.put(cacheKey, bmp)
                        try { FileOutputStream(cacheFile).use { it.write(bytes) } } catch (_: Exception) {}
                        onLoaded()
                    } else {
                        failedKeys.add(cacheKey)
                    }
                } else {
                    failedKeys.add(cacheKey)
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                inFlight.remove(cacheKey)
            }
        }
        return null
    }

    fun getOrLoad(context: Context, uniqueName: String?, onLoaded: () -> Unit): Bitmap? {
        if (uniqueName.isNullOrBlank() || uniqueName.startsWith("ITEM_")) return null
        memoryCache.get(uniqueName)?.let { return it }
        if (failedKeys.contains(uniqueName) || !inFlight.add(uniqueName)) return null

        val appCtx = context.applicationContext
        executor.execute {
            try {
                val cacheDir = File(appCtx.cacheDir, "albion_icons").apply {
                    if (!exists()) mkdirs()
                }
                val cacheFile = File(cacheDir, safeFileName(uniqueName))

                if (cacheFile.exists() && cacheFile.length() > 100L) {
                    val bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
                    if (bmp != null) {
                        memoryCache.put(uniqueName, bmp)
                        onLoaded()
                        return@execute
                    }
                }

                val url = "https://render.albiononline.com/v1/item/$uniqueName.png?size=64"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "JS-Albion-Online-Scan/2.5")
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        memoryCache.put(uniqueName, bmp)
                        try {
                            FileOutputStream(cacheFile).use { it.write(bytes) }
                        } catch (_: Exception) {
                        }
                        onLoaded()
                    } else {
                        failedKeys.add(uniqueName)
                    }
                } else {
                    failedKeys.add(uniqueName)
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                inFlight.remove(uniqueName)
            }
        }
        return null
    }

    fun getOrLoadBlocking(context: Context, uniqueName: String?): Bitmap? {
        if (uniqueName.isNullOrBlank() || uniqueName.startsWith("ITEM_")) return null
        memoryCache.get(uniqueName)?.let { return it }
        if (failedKeys.contains(uniqueName)) return null

        val appCtx = context.applicationContext
        val cacheDir = File(appCtx.cacheDir, "albion_icons").apply { if (!exists()) mkdirs() }
        val cacheFile = File(cacheDir, safeFileName(uniqueName))
        if (cacheFile.exists() && cacheFile.length() > 100L) {
            val bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
            if (bmp != null) {
                memoryCache.put(uniqueName, bmp)
                return bmp
            }
        }

        return try {
            val url = "https://render.albiononline.com/v1/item/$uniqueName.png?size=64"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("User-Agent", "JS-Albion-Online-Scan/2.24")
            }
            var result: Bitmap? = null
            if (conn.responseCode in 200..299) {
                val bytes = conn.inputStream.use { it.readBytes() }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    memoryCache.put(uniqueName, bmp)
                    try { FileOutputStream(cacheFile).use { it.write(bytes) } } catch (_: Exception) {}
                    result = bmp
                } else {
                    failedKeys.add(uniqueName)
                }
            } else {
                failedKeys.add(uniqueName)
            }
            conn.disconnect()
            result
        } catch (_: Exception) {
            null
        }
    }
}
