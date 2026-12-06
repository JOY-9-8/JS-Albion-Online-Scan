package com.tnc.jsalbionscan.vpn

import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Bộ chuyển tiếp TCP IPv4 nhẹ chạy trên VpnService để Albion Online đăng nhập (HTTPS/TCP)
 * và kết nối mạng hoàn toàn bình thường trong khi VPN đang bật.
 */
class TcpForwarder(
    private val protectSocket: (java.net.Socket) -> Boolean,
    private val selector: Selector,
    private val registerOnSelector: (java.nio.channels.SelectableChannel, Int, Any) -> Unit,
    private val writeToTun: (ByteArray) -> Unit
) {
    companion object {
        private const val FLAG_FIN = 0x01
        private const val FLAG_SYN = 0x02
        private const val FLAG_RST = 0x04
        private const val FLAG_PSH = 0x08
        private const val FLAG_ACK = 0x10
        private const val MSS = 1360
    }

    private class TcpSession(
        val key: String,
        val channel: SocketChannel,
        val clientIp: ByteArray,
        val clientPort: Int,
        val remoteIp: ByteArray,
        val remotePort: Int,
        @Volatile var clientSeq: Long,
        @Volatile var serverSeq: Long,
        @Volatile var established: Boolean = false,
        @Volatile var synAckSent: Boolean = false,
        @Volatile var closed: Boolean = false,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis(),
        val pendingOut: ConcurrentLinkedQueue<ByteArray> = ConcurrentLinkedQueue()
    )

    private val sessions = ConcurrentHashMap<String, TcpSession>()
    private var initialSeqCounter = 100_000L

    fun handleOutgoingTcp(
        packet: ByteArray,
        ipHeaderLen: Int,
        totalLen: Int,
        clientIp: ByteArray,
        remoteIp: ByteArray
    ) {
        if (totalLen < ipHeaderLen + 20) return
        val clientPort = ((packet[ipHeaderLen].toInt() and 0xFF) shl 8) or (packet[ipHeaderLen + 1].toInt() and 0xFF)
        val remotePort = ((packet[ipHeaderLen + 2].toInt() and 0xFF) shl 8) or (packet[ipHeaderLen + 3].toInt() and 0xFF)
        val seqNum = ByteBuffer.wrap(packet, ipHeaderLen + 4, 4).int.toLong() and 0xFFFFFFFFL
        val dataOffset = ((packet[ipHeaderLen + 12].toInt() ushr 4) and 0x0F) * 4
        val flags = packet[ipHeaderLen + 13].toInt() and 0xFF
        val payloadOffset = ipHeaderLen + dataOffset
        val payloadLen = (totalLen - payloadOffset).coerceAtLeast(0)

        val key = "$clientPort->${InetAddress.getByAddress(remoteIp).hostAddress}:$remotePort"

        if ((flags and FLAG_RST) != 0) {
            closeSession(key, sendRst = false)
            return
        }

        if ((flags and FLAG_SYN) != 0 && (flags and FLAG_ACK) == 0) {
            closeSession(key, sendRst = false)
            openSession(key, clientIp, clientPort, remoteIp, remotePort, seqNum)
            return
        }

        val session = sessions[key] ?: run {
            // Không tìm thấy phiên -> trả RST để client mở lại kết nối sạch
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = remoteIp,
                    srcPort = remotePort,
                    dstIp = clientIp,
                    dstPort = clientPort,
                    seq = 0L,
                    ack = (seqNum + payloadLen.toLong() + if ((flags and FLAG_FIN) != 0) 1L else 0L) and 0xFFFFFFFFL,
                    flags = FLAG_RST or FLAG_ACK,
                    payload = ByteArray(0)
                )
            )
            return
        }

        session.lastActiveMs = System.currentTimeMillis()

        if ((flags and FLAG_FIN) != 0) {
            session.clientSeq = (seqNum + payloadLen.toLong() + 1L) and 0xFFFFFFFFL
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = session.remoteIp,
                    srcPort = session.remotePort,
                    dstIp = session.clientIp,
                    dstPort = session.clientPort,
                    seq = session.serverSeq,
                    ack = session.clientSeq,
                    flags = FLAG_FIN or FLAG_ACK,
                    payload = ByteArray(0)
                )
            )
            closeSession(key, sendRst = false)
            return
        }

        if (payloadLen > 0) {
            val expectedSeq = session.clientSeq
            val nextSeq = (seqNum + payloadLen.toLong()) and 0xFFFFFFFFL
            val diff = ((seqNum - expectedSeq) and 0xFFFFFFFFL)
            // Retransmission / duplicate (seqNum < expectedSeq): just re-ACK, do NOT duplicate data into socket
            if (diff != 0L && diff > 0x7FFFFFFFL) {
                writeToTun(
                    buildIpv4TcpPacket(
                        srcIp = session.remoteIp,
                        srcPort = session.remotePort,
                        dstIp = session.clientIp,
                        dstPort = session.clientPort,
                        seq = session.serverSeq,
                        ack = session.clientSeq,
                        flags = FLAG_ACK,
                        payload = ByteArray(0)
                    )
                )
                return
            }
            // Out-of-order future packet: ignore so client retransmits in order
            if (seqNum != expectedSeq) {
                return
            }

            val data = packet.copyOfRange(payloadOffset, payloadOffset + payloadLen)
            session.clientSeq = nextSeq
            // Gửi ACK xác nhận đã nhận dữ liệu từ client
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = session.remoteIp,
                    srcPort = session.remotePort,
                    dstIp = session.clientIp,
                    dstPort = session.clientPort,
                    seq = session.serverSeq,
                    ack = session.clientSeq,
                    flags = FLAG_ACK,
                    payload = ByteArray(0)
                )
            )

            if (session.established) {
                writeDataToChannel(session, data)
            } else {
                session.pendingOut.add(data)
            }
        }
    }

    private fun openSession(
        key: String,
        clientIp: ByteArray,
        clientPort: Int,
        remoteIp: ByteArray,
        remotePort: Int,
        clientInitialSeq: Long
    ) {
        try {
            val channel = SocketChannel.open()
            protectSocket(channel.socket())
            channel.configureBlocking(false)
            channel.socket().tcpNoDelay = true
            channel.socket().receiveBufferSize = 65536
            channel.socket().sendBufferSize = 65536

            val initServerSeq = (initialSeqCounter + 1000L) and 0xFFFFFFFFL
            initialSeqCounter = initServerSeq

            val session = TcpSession(
                key = key,
                channel = channel,
                clientIp = clientIp,
                clientPort = clientPort,
                remoteIp = remoteIp,
                remotePort = remotePort,
                clientSeq = (clientInitialSeq + 1L) and 0xFFFFFFFFL,
                serverSeq = initServerSeq
            )
            sessions[key] = session

            val connected = channel.connect(InetSocketAddress(InetAddress.getByAddress(remoteIp), remotePort))
            if (connected) {
                onSessionConnected(session)
                registerOnSelector(channel, SelectionKey.OP_READ, session)
            } else {
                registerOnSelector(channel, SelectionKey.OP_CONNECT, session)
            }
        } catch (_: Exception) {
            closeSession(key, sendRst = true)
        }
    }

    fun handleSelectedKey(key: SelectionKey, recvBuf: ByteBuffer): Boolean {
        val session = key.attachment() as? TcpSession ?: return false
        if (session.closed) return true

        try {
            if (key.isConnectable) {
                if (session.channel.finishConnect()) {
                    onSessionConnected(session)
                    key.interestOps(SelectionKey.OP_READ)
                }
                return true
            }

            if (key.isReadable) {
                recvBuf.clear()
                val n = session.channel.read(recvBuf)
                if (n < 0) {
                    writeToTun(
                        buildIpv4TcpPacket(
                            srcIp = session.remoteIp,
                            srcPort = session.remotePort,
                            dstIp = session.clientIp,
                            dstPort = session.clientPort,
                            seq = session.serverSeq,
                            ack = session.clientSeq,
                            flags = FLAG_FIN or FLAG_ACK,
                            payload = ByteArray(0)
                        )
                    )
                    closeSession(session.key, sendRst = false)
                    return true
                }
                if (n > 0) {
                    session.lastActiveMs = System.currentTimeMillis()
                    recvBuf.flip()
                    val allData = ByteArray(n)
                    recvBuf.get(allData)

                    var offset = 0
                    while (offset < allData.size) {
                        val chunkLen = minOf(MSS, allData.size - offset)
                        val chunk = allData.copyOfRange(offset, offset + chunkLen)
                        val isLast = (offset + chunkLen >= allData.size)
                        val tcpFlags = if (isLast) (FLAG_PSH or FLAG_ACK) else FLAG_ACK
                        writeToTun(
                            buildIpv4TcpPacket(
                                srcIp = session.remoteIp,
                                srcPort = session.remotePort,
                                dstIp = session.clientIp,
                                dstPort = session.clientPort,
                                seq = session.serverSeq,
                                ack = session.clientSeq,
                                flags = tcpFlags,
                                payload = chunk
                            )
                        )
                        session.serverSeq = (session.serverSeq + chunkLen.toLong()) and 0xFFFFFFFFL
                        offset += chunkLen
                    }
                }
                return true
            }
        } catch (_: Exception) {
            closeSession(session.key, sendRst = true)
            return true
        }
        return true
    }

    private fun onSessionConnected(session: TcpSession) {
        if (session.synAckSent) return
        session.synAckSent = true
        session.established = true
        writeToTun(
            buildIpv4TcpPacket(
                srcIp = session.remoteIp,
                srcPort = session.remotePort,
                dstIp = session.clientIp,
                dstPort = session.clientPort,
                seq = session.serverSeq,
                ack = session.clientSeq,
                flags = FLAG_SYN or FLAG_ACK,
                payload = ByteArray(0)
            )
        )
        session.serverSeq = (session.serverSeq + 1L) and 0xFFFFFFFFL

        while (true) {
            val next = session.pendingOut.poll() ?: break
            writeDataToChannel(session, next)
        }
    }

    private fun writeDataToChannel(session: TcpSession, data: ByteArray) {
        try {
            val buf = ByteBuffer.wrap(data)
            var attempts = 0
            while (buf.hasRemaining() && attempts < 200) {
                val written = session.channel.write(buf)
                if (written == 0) {
                    attempts += 1
                    Thread.sleep(2)
                }
            }
        } catch (_: Exception) {
            closeSession(session.key, sendRst = true)
        }
    }

    private fun closeSession(key: String, sendRst: Boolean) {
        val session = sessions.remove(key) ?: return
        if (session.closed) return
        session.closed = true
        if (sendRst) {
            try {
                writeToTun(
                    buildIpv4TcpPacket(
                        srcIp = session.remoteIp,
                        srcPort = session.remotePort,
                        dstIp = session.clientIp,
                        dstPort = session.clientPort,
                        seq = session.serverSeq,
                        ack = session.clientSeq,
                        flags = FLAG_RST or FLAG_ACK,
                        payload = ByteArray(0)
                    )
                )
            } catch (_: Exception) {
            }
        }
        try {
            session.channel.close()
        } catch (_: Exception) {
        }
    }

    fun cleanupIdle() {
        val now = System.currentTimeMillis()
        for ((k, s) in sessions.entries) {
            if (now - s.lastActiveMs > 90_000L) {
                closeSession(k, sendRst = false)
            }
        }
    }

    fun closeAll() {
        for (k in sessions.keys.toList()) {
            closeSession(k, sendRst = false)
        }
    }

    private fun buildIpv4TcpPacket(
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray
    ): ByteArray {
        val tcpLen = 20 + payload.size
        val totalLen = 20 + tcpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IPv4 Header
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort())
        buf.put(64.toByte())
        buf.put(6.toByte()) // TCP
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

        val ipChecksum = calcChecksum(packet, 0, 20)
        packet[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        // TCP Header
        buf.position(20)
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt(seq.toInt())
        buf.putInt(ack.toInt())
        buf.put(0x50.toByte()) // Data offset = 5 (20 bytes)
        buf.put(flags.toByte())
        buf.putShort(65535.toShort()) // Window size
        buf.putShort(0) // Checksum placeholder
        buf.putShort(0) // Urgent pointer
        buf.put(payload)

        val tcpChecksum = calcTcpChecksum(srcIp, dstIp, packet, 20, tcpLen)
        packet[36] = ((tcpChecksum ushr 8) and 0xFF).toByte()
        packet[37] = (tcpChecksum and 0xFF).toByte()

        return packet
    }

    private fun calcChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun calcTcpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += 6 // Protocol TCP
        sum += tcpLen

        var i = tcpOffset
        val end = tcpOffset + tcpLen
        while (i + 1 < end) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }
}
