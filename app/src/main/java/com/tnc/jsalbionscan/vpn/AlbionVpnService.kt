package com.tnc.jsalbionscan.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.tnc.jsalbionscan.MainActivity
import com.tnc.jsalbionscan.ScanStats
import com.tnc.jsalbionscan.net.PriceUploader
import com.tnc.jsalbionscan.photon.PhotonMarketParser
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class AlbionVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.tnc.jsalbionscan.START"
        const val ACTION_STOP = "com.tnc.jsalbionscan.STOP"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_API_KEY = "api_key"
        const val EXTRA_FALLBACK_CITY = "fallback_city"

        private const val NOTIF_CHANNEL_ID = "js_albion_scan_channel"
        private const val NOTIF_ID = 1001
        private const val ALBION_PACKAGE = "com.albiononline"
        private const val PHOTON_PORT = 5056
    }

    private data class UdpSession(
        val channel: DatagramChannel,
        val clientIp: ByteArray,
        val clientPort: Int,
        val remoteIp: ByteArray,
        val remotePort: Int,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
    )

    private var vpnInterface: ParcelFileDescriptor? = null
    private var uploader: PriceUploader? = null
    private var parser: PhotonMarketParser? = null
    private var executor = Executors.newFixedThreadPool(2)
    private var selector: Selector? = null
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()
    private val tunWriteLock = Any()

    @Volatile
    private var running = false

    @Volatile
    private var fallbackCity: String = "Tự động"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopScanning()
            stopSelf()
            return START_NOT_STICKY
        }

        val serverUrl = intent?.getStringExtra(EXTRA_SERVER_URL)?.trim()
            .takeUnless { it.isNullOrEmpty() }
            ?: "https://joy-6apy.onrender.com/api/albion-prices"
        val apiKey = intent?.getStringExtra(EXTRA_API_KEY)?.trim().orEmpty()
        fallbackCity = intent?.getStringExtra(EXTRA_FALLBACK_CITY)?.trim().orEmpty()
            .ifEmpty { "Tự động" }

        startForeground(NOTIF_ID, buildNotification("Đang quét dữ liệu chợ Albion Online..."))
        startScanning(serverUrl, apiKey)
        return START_STICKY
    }

    override fun onDestroy() {
        stopScanning()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopScanning()
        stopSelf()
        super.onRevoke()
    }

    private fun startScanning(serverUrl: String, apiKey: String) {
        if (running) return
        running = true
        ScanStats.isRunning.set(true)
        ScanStats.currentCity = fallbackCity

        val builder = Builder()
            .setSession("JS Albion Online Scan")
            .setMtu(1500)
            .addAddress("10.111.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")

        // Chỉ định tuyến duy nhất gói tin của game Albion Online để không ảnh hưởng app khác
        try {
            packageManager.getPackageInfo(ALBION_PACKAGE, 0)
            builder.addAllowedApplication(ALBION_PACKAGE)
            ScanStats.log("Đã khóa mục tiêu vào ứng dụng Albion Online ($ALBION_PACKAGE).")
        } catch (_: PackageManager.NameNotFoundException) {
            ScanStats.log("Chưa thấy Albion Online trên máy; đang chạy chế độ lắng nghe chung.")
        }

        val tun = builder.establish()
        if (tun == null) {
            ScanStats.log("Không thể khởi tạo VpnService (người dùng chưa cấp quyền VPN).")
            stopScanning()
            stopSelf()
            return
        }
        vpnInterface = tun

        val priceUploader = PriceUploader(serverUrl, apiKey).also { it.start() }
        uploader = priceUploader
        parser = PhotonMarketParser(
            fallbackCityProvider = { fallbackCity },
            onPriceFound = { priceUploader.enqueue(it) }
        )

        selector = Selector.open()
        executor = Executors.newFixedThreadPool(2)
        executor.execute { tunReadLoop(tun) }
        executor.execute { udpReceiveLoop(tun) }

        ScanStats.log("Bắt đầu chạy nền! Hãy mở Albion Online và lướt chợ bình thường.")
    }

    private fun stopScanning() {
        if (!running && vpnInterface == null) return
        running = false
        ScanStats.isRunning.set(false)

        try {
            selector?.wakeup()
            selector?.close()
        } catch (_: Exception) {
        }
        selector = null

        for (session in udpSessions.values) {
            try {
                session.channel.close()
            } catch (_: Exception) {
            }
        }
        udpSessions.clear()

        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null

        try {
            uploader?.stop()
        } catch (_: Exception) {
        }
        uploader = null

        executor.shutdownNow()
        ScanStats.log("Đã dừng quét dữ liệu.")
    }

    private fun tunReadLoop(tun: ParcelFileDescriptor) {
        val input = FileInputStream(tun.fileDescriptor)
        val packet = ByteArray(32767)
        while (running) {
            val len = try {
                input.read(packet)
            } catch (_: Exception) {
                break
            }
            if (len <= 20) continue
            handleOutgoingIpPacket(packet, len)
        }
    }

    private fun handleOutgoingIpPacket(packet: ByteArray, length: Int) {
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return
        val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
        val protocol = packet[9].toInt() and 0xFF
        // Tập trung chuyển tiếp UDP (giao thức Photon của Albion Online chạy trên UDP 5056)
        if (protocol != 17 || length < ipHeaderLen + 8) return

        val clientIp = packet.copyOfRange(12, 16)
        val remoteIp = packet.copyOfRange(16, 20)
        val clientPort = ((packet[ipHeaderLen].toInt() and 0xFF) shl 8) or (packet[ipHeaderLen + 1].toInt() and 0xFF)
        val remotePort = ((packet[ipHeaderLen + 2].toInt() and 0xFF) shl 8) or (packet[ipHeaderLen + 3].toInt() and 0xFF)
        val udpPayloadOffset = ipHeaderLen + 8
        val payloadLen = length - udpPayloadOffset
        if (payloadLen <= 0) return

        val key = "${clientPort}->${InetAddress.getByAddress(remoteIp).hostAddress}:${remotePort}"
        var session = udpSessions[key]
        if (session == null) {
            session = createUdpSession(clientIp, clientPort, remoteIp, remotePort) ?: return
            udpSessions[key] = session
        }

        session.lastActiveMs = System.currentTimeMillis()
        try {
            val outBuf = ByteBuffer.wrap(packet, udpPayloadOffset, payloadLen)
            session.channel.write(outBuf)
        } catch (_: Exception) {
            udpSessions.remove(key)
            try {
                session.channel.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun createUdpSession(
        clientIp: ByteArray,
        clientPort: Int,
        remoteIp: ByteArray,
        remotePort: Int
    ): UdpSession? {
        return try {
            val channel = DatagramChannel.open()
            protect(channel.socket())
            channel.configureBlocking(false)
            channel.connect(InetSocketAddress(InetAddress.getByAddress(remoteIp), remotePort))
            val session = UdpSession(channel, clientIp, clientPort, remoteIp, remotePort)
            val sel = selector ?: return null
            sel.wakeup()
            channel.register(sel, SelectionKey.OP_READ, session)
            session
        } catch (_: Exception) {
            null
        }
    }

    private fun udpReceiveLoop(tun: ParcelFileDescriptor) {
        val tunOut = FileOutputStream(tun.fileDescriptor)
        val recvBuf = ByteBuffer.allocate(32767)

        while (running) {
            val sel = selector ?: break
            val ready = try {
                sel.select(1000L)
            } catch (_: Exception) {
                break
            }
            if (ready <= 0) {
                cleanupIdleSessions()
                continue
            }

            val it = sel.selectedKeys().iterator()
            while (it.hasNext()) {
                val key = it.next()
                it.remove()
                if (!key.isValid || !key.isReadable) continue
                val session = key.attachment() as? UdpSession ?: continue

                recvBuf.clear()
                val bytesRead = try {
                    session.channel.read(recvBuf)
                } catch (_: Exception) {
                    -1
                }
                if (bytesRead <= 0) continue

                session.lastActiveMs = System.currentTimeMillis()
                val udpPayload = ByteArray(bytesRead)
                recvBuf.flip()
                recvBuf.get(udpPayload)

                // Giải mã gói tin từ server Albion (port 5056) trước khi trả về game
                if (session.remotePort == PHOTON_PORT || session.clientPort == PHOTON_PORT) {
                    try {
                        parser?.feedUdpPayload(udpPayload)
                    } catch (_: Exception) {
                    }
                }

                // Dựng lại gói IPv4 + UDP trả về cho game Albion
                val ipPacket = buildIpv4UdpPacket(
                    srcIp = session.remoteIp,
                    srcPort = session.remotePort,
                    dstIp = session.clientIp,
                    dstPort = session.clientPort,
                    payload = udpPayload
                )
                synchronized(tunWriteLock) {
                    try {
                        tunOut.write(ipPacket)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun cleanupIdleSessions() {
        val now = System.currentTimeMillis()
        val expired = udpSessions.entries.filter { now - it.value.lastActiveMs > 60_000L }
        for ((k, s) in expired) {
            udpSessions.remove(k)
            try {
                s.channel.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildIpv4UdpPacket(
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val totalLen = 20 + 8 + payload.size
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IPv4 Header (20 bytes)
        buf.put(0x45.toByte()) // Version 4, IHL 5
        buf.put(0x00.toByte()) // TOS
        buf.putShort(totalLen.toShort())
        buf.putShort(0) // Identification
        buf.putShort(0x4000.toShort()) // Don't Fragment
        buf.put(64.toByte()) // TTL
        buf.put(17.toByte()) // Protocol = UDP
        buf.putShort(0) // Header Checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // Tính IPv4 Header Checksum
        var sum = 0
        for (i in 0 until 20 step 2) {
            val word = ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            sum += word
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val checksum = sum.inv() and 0xFFFF
        packet[10] = ((checksum ushr 8) and 0xFF).toByte()
        packet[11] = (checksum and 0xFF).toByte()

        // UDP Header (8 bytes)
        buf.position(20)
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((8 + payload.size).toShort())
        buf.putShort(0) // UDP Checksum = 0 (hợp lệ trên IPv4)
        buf.put(payload)

        return packet
    }

    private fun buildNotification(text: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                "JS Albion Online Scan",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setContentTitle("JS Albion Online Scan")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }
}
