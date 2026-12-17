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
import com.tnc.jsalbionscan.SessionTracker
import com.tnc.jsalbionscan.data.DailyStatsRepository
import com.tnc.jsalbionscan.data.ItemRepository
import com.tnc.jsalbionscan.data.MapRepository
import com.tnc.jsalbionscan.net.PriceUploader
import com.tnc.jsalbionscan.photon.PhotonMarketParser
import com.tnc.jsalbionscan.ui.MessengerNotificationHelper
import com.tnc.jsalbionscan.ui.OverlayPrefs
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectableChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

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
        private const val DEFAULT_SERVER_URL = "https://js-albion-online-scan-5vpc.onrender.com/api/albion-prices"
        private const val DEFAULT_API_KEY = "0634278"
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
    private var tcpForwarder: TcpForwarder? = null
    private var executor = Executors.newFixedThreadPool(2)
    private var parserExecutor: ExecutorService? = null
    private var quickCheckPoller: java.util.concurrent.ScheduledExecutorService? = null
    private var selector: Selector? = null
    private var tunOutStream: FileOutputStream? = null
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()
    private val pendingSelectorTasks = ConcurrentLinkedQueue<Runnable>()
    private val tunWriteLock = Any()

    private fun registerOnSelector(channel: SelectableChannel, ops: Int, attachment: Any) {
        val sel = selector ?: return
        pendingSelectorTasks.add(Runnable {
            try {
                if (sel.isOpen && channel.isOpen) {
                    channel.register(sel, ops, attachment)
                }
            } catch (_: Exception) {
            }
        })
        sel.wakeup()
    }

    @Volatile
    private var running = false

    @Volatile
    private var fallbackCity: String = "Bridgewatch"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopScanning()
            stopSelf()
            return START_NOT_STICKY
        }

        val serverUrl = intent?.getStringExtra(EXTRA_SERVER_URL)?.trim()
            .takeUnless { it.isNullOrEmpty() }
            ?: DEFAULT_SERVER_URL
        val apiKey = intent?.getStringExtra(EXTRA_API_KEY)?.trim()
            .takeUnless { it.isNullOrEmpty() }
            ?: DEFAULT_API_KEY
        fallbackCity = "Đang nhận diện..."

        startForeground(NOTIF_ID, buildNotification("ONLINE · Đang quét dữ liệu Albion Online"))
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

    private fun writePacketToTun(packet: ByteArray) {
        val out = tunOutStream ?: return
        synchronized(tunWriteLock) {
            try {
                out.write(packet)
            } catch (_: Exception) {
            }
        }
    }

    private fun startScanning(serverUrl: String, apiKey: String) {
        if (running) return
        running = true
        ScanStats.isRunning.set(true)
        ScanStats.currentCity = fallbackCity
        DailyStatsRepository.init(this)
        ItemRepository.initAsync(this)
        MapRepository.initAsync(this)
        SessionTracker.fetchOtaConfigAsync()

        val builder = Builder()
            .setSession("JS Albion Online Scan")
            .setMtu(1500)
            .addAddress("10.111.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("1.1.1.1")
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    allowBypass()
                }
            }

        // Chỉ định tuyến duy nhất gói tin của game Albion Online để không ảnh hưởng app khác
        try {
            packageManager.getPackageInfo(ALBION_PACKAGE, 0)
            builder.addAllowedApplication(ALBION_PACKAGE)
            ScanStats.log("Đã khóa mục tiêu: Albion Online ($ALBION_PACKAGE).")
        } catch (_: PackageManager.NameNotFoundException) {
            ScanStats.log("Chưa thấy Albion Online trên máy; đang chạy chế độ lắng nghe chung.")
        }

        val tun = builder.establish()
        if (tun == null) {
            ScanStats.log("Không thể khởi tạo VPN (chưa cấp quyền).")
            stopScanning()
            stopSelf()
            return
        }
        vpnInterface = tun
        tunOutStream = FileOutputStream(tun.fileDescriptor)

        val priceUploader = PriceUploader(serverUrl, apiKey).also { it.start() }
        uploader = priceUploader
        parser = PhotonMarketParser(
            fallbackCityProvider = { fallbackCity },
            onPriceFound = { priceUploader.enqueue(it) }
        )

        val sel = Selector.open()
        selector = sel
        tcpForwarder = TcpForwarder(
            protectSocket = { socket -> protect(socket) },
            selector = sel,
            registerOnSelector = { ch, ops, att -> registerOnSelector(ch, ops, att) },
            writeToTun = { pkt -> writePacketToTun(pkt) }
        )

        SessionTracker.squadRoomId = OverlayPrefs.getRoomId(this)
        SessionTracker.squadRoomSecret = OverlayPrefs.getRoomSecret(this)
        SessionTracker.minIpFilter = OverlayPrefs.getMinIpFilter(this)
        SessionTracker.minSilverFilter = OverlayPrefs.getMinSilverFilter(this)
        SessionTracker.updateNapList(OverlayPrefs.getNapList(this))
        SessionTracker.customScoutPos = OverlayPrefs.getCustomScoutPos(this)
        SessionTracker.checkBotEnabled = OverlayPrefs.isDiscordInspectEnabled(this)
        SessionTracker.onInspectMessengerAlert = { title, subtitle, equip ->
            MessengerNotificationHelper.showInspectNotification(this, title, subtitle, equip)
        }

        executor = Executors.newFixedThreadPool(2)
        quickCheckPoller?.shutdownNow()
        quickCheckPoller = Executors.newSingleThreadScheduledExecutor().also { sched ->
            sched.scheduleAtFixedRate({
                if (running) {
                    SessionTracker.pollRemoteQuickChecksIfNeeded()
                }
            }, 400L, 400L, TimeUnit.MILLISECONDS)
        }
        parserExecutor = ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(256),
            ThreadPoolExecutor.DiscardOldestPolicy()
        )
        executor.execute { tunReadLoop(tun) }
        executor.execute { networkReceiveLoop() }

        ScanStats.log("Sẵn sàng! Mở Albion Online (login & lướt chợ bình thường).")
    }

    private fun stopScanning() {
        if (!running && vpnInterface == null) return
        running = false
        ScanStats.isRunning.set(false)
        SessionTracker.onInspectMessengerAlert = null
        try {
            quickCheckPoller?.shutdownNow()
        } catch (_: Exception) {
        }
        quickCheckPoller = null

        try {
            tcpForwarder?.closeAll()
        } catch (_: Exception) {
        }
        tcpForwarder = null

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
            tunOutStream?.close()
        } catch (_: Exception) {
        }
        tunOutStream = null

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

        DailyStatsRepository.flushNow()
        parserExecutor?.shutdownNow()
        parserExecutor = null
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
        val clientIp = packet.copyOfRange(12, 16)
        val remoteIp = packet.copyOfRange(16, 20)

        // Chuyển tiếp TCP (giúp login HTTPS, cập nhật & kết nối server bình thường)
        if (protocol == 6) {
            tcpForwarder?.handleOutgoingTcp(packet, ipHeaderLen, length, clientIp, remoteIp)
            return
        }

        // Chuyển tiếp UDP (DNS + Photon game/market 5055–5058)
        if (protocol != 17 || length < ipHeaderLen + 8) return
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
        if (remotePort in 5050..5065 || remotePort == 4535 || (remotePort != 53 && payloadLen >= 200)) {
            val copy = packet.copyOfRange(udpPayloadOffset, length)
            parserExecutor?.execute {
                try {
                    parser?.feedUdpPayload(copy)
                } catch (_: Throwable) {
                }
            }
        }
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
            channel.socket().receiveBufferSize = 65536
            channel.socket().sendBufferSize = 65536
            channel.connect(InetSocketAddress(InetAddress.getByAddress(remoteIp), remotePort))
            val session = UdpSession(channel, clientIp, clientPort, remoteIp, remotePort)
            registerOnSelector(channel, SelectionKey.OP_READ, session)
            session
        } catch (_: Exception) {
            null
        }
    }

    private fun networkReceiveLoop() {
        val recvBuf = ByteBuffer.allocate(32767)

        while (running) {
            while (true) {
                val task = pendingSelectorTasks.poll() ?: break
                task.run()
            }
            val sel = selector ?: break
            val ready = try {
                sel.select(500L)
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
                if (!key.isValid) continue

                // Ưu tiên xử lý TCP nếu key thuộc TcpForwarder
                if (tcpForwarder?.handleSelectedKey(key, recvBuf) == true) {
                    continue
                }

                if (!key.isReadable) continue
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

                // Quét gói tin Photon (port 5050–5065, 4535 hoặc gói UDP lớn không phải DNS)
                if (session.remotePort in 5050..5065 || session.clientPort in 5050..5065 ||
                    session.remotePort == 4535 || session.clientPort == 4535 ||
                    (session.remotePort != 53 && bytesRead >= 200)
                ) {
                    parserExecutor?.execute {
                        try {
                            parser?.feedUdpPayload(udpPayload)
                        } catch (_: Throwable) {
                        }
                    }
                }

                val ipPacket = buildIpv4UdpPacket(
                    srcIp = session.remoteIp,
                    srcPort = session.remotePort,
                    dstIp = session.clientIp,
                    dstPort = session.clientPort,
                    payload = udpPayload
                )
                writePacketToTun(ipPacket)
            }
        }
    }

    private fun cleanupIdleSessions() {
        tcpForwarder?.cleanupIdle()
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

        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort())
        buf.put(64.toByte())
        buf.put(17.toByte()) // UDP
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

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

        buf.position(20)
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((8 + payload.size).toShort())
        buf.putShort(0)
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
