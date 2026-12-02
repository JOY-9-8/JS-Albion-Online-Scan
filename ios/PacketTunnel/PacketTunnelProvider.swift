import Foundation
import Network
import NetworkExtension

/// Local VPN PacketTunnelProvider trên iOS:
/// - Chuyển tiếp UDP (bao gồm DNS + Photon 5055–5058) qua NWConnection
/// - Đọc thụ động gói tin Photon UDP 5055–5058 cả chiều đi & chiều về vào PhotonMarketParser
/// - Phản hồi IPC (reset / clearMap) từ app chính.
final class PacketTunnelProvider: NEPacketTunnelProvider {

    private final class UdpSession {
        let conn: NWConnection
        let clientIp: [UInt8]
        let clientPort: UInt16
        let remoteIp: [UInt8]
        let remotePort: UInt16
        var lastActive: TimeInterval = Date().timeIntervalSince1970

        init(conn: NWConnection, clientIp: [UInt8], clientPort: UInt16, remoteIp: [UInt8], remotePort: UInt16) {
            self.conn = conn
            self.clientIp = clientIp
            self.clientPort = clientPort
            self.remoteIp = remoteIp
            self.remotePort = remotePort
        }
    }

    private let queue = DispatchQueue(label: "com.tnc.jsalbionscan.tunnel")
    private let parser = PhotonMarketParser()
    private var udpSessions: [String: UdpSession] = [:]
    private var isStopping = false

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "10.8.0.1")
        let ipv4 = NEIPv4Settings(addresses: ["10.8.0.2"], subnetMasks: ["255.255.255.0"])
        // Route các dải server game Albion Online (Asia / West / Europe) vào TUN để giữ HTTPS/iOS hoàn toàn mượt
        ipv4.includedRoutes = [
            NEIPv4Route(destinationAddress: "5.45.187.0", subnetMask: "255.255.255.0"),
            NEIPv4Route(destinationAddress: "5.188.125.0", subnetMask: "255.255.255.0"),
            NEIPv4Route(destinationAddress: "193.169.238.0", subnetMask: "255.255.255.0"),
            NEIPv4Route(destinationAddress: "185.218.131.0", subnetMask: "255.255.255.0"),
            NEIPv4Route(destinationAddress: "103.224.212.0", subnetMask: "255.255.255.0"),
            NEIPv4Route(destinationAddress: "45.64.28.0", subnetMask: "255.255.255.0")
        ]
        settings.ipv4Settings = ipv4
        settings.mtu = 1400

        setTunnelNetworkSettings(settings) { [weak self] error in
            if let error = error {
                completionHandler(error)
                return
            }
            guard let self = self else {
                completionHandler(nil)
                return
            }
            self.isStopping = false
            SessionTracker.shared.start()
            self.readPacketsLoop()
            completionHandler(nil)
        }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        isStopping = true
        queue.async { [weak self] in
            guard let self = self else {
                completionHandler()
                return
            }
            for session in self.udpSessions.values {
                session.conn.cancel()
            }
            self.udpSessions.removeAll()
            SessionTracker.shared.stop()
            completionHandler()
        }
    }

    override func handleAppMessage(_ messageData: Data, completionHandler: ((Data?) -> Void)?) {
        let cmd = String(data: messageData, encoding: .utf8) ?? ""
        if cmd == "RESET_SESSION" {
            SessionTracker.shared.resetSession()
        } else if cmd == "CLEAR_MAP" {
            MapRepository.shared.clearAvaLinks()
            SessionTracker.shared.forcePublishSnapshot()
        }
        completionHandler?(Data("OK".utf8))
    }

    private func readPacketsLoop() {
        packetFlow.readPackets { [weak self] packets, protocols in
            guard let self = self, !self.isStopping else { return }
            self.queue.async {
                for (i, packet) in packets.enumerated() {
                    if i < protocols.count && protocols[i].int32Value == AF_INET {
                        self.handleOutgoingIPv4(packet)
                    }
                }
            }
            self.readPacketsLoop()
        }
    }

    private func handleOutgoingIPv4(_ data: Data) {
        let bytes = [UInt8](data)
        guard bytes.count >= 28 else { return }
        let version = (bytes[0] >> 4) & 0x0F
        guard version == 4 else { return }
        let ihl = Int(bytes[0] & 0x0F) * 4
        guard bytes[9] == 17, bytes.count >= ihl + 8 else { return } // UDP only

        let clientIp = Array(bytes[12..<16])
        let remoteIp = Array(bytes[16..<20])
        let clientPort = (UInt16(bytes[ihl]) << 8) | UInt16(bytes[ihl + 1])
        let remotePort = (UInt16(bytes[ihl + 2]) << 8) | UInt16(bytes[ihl + 3])
        let payloadOffset = ihl + 8
        guard payloadOffset < bytes.count else { return }
        let payload = Array(bytes[payloadOffset..<bytes.count])

        if remotePort >= 5055 && remotePort <= 5058 {
            parser.feedUdpPayload(payload)
        }

        let remoteIpStr = "\(remoteIp[0]).\(remoteIp[1]).\(remoteIp[2]).\(remoteIp[3])"
        let key = "\(clientPort)->\(remoteIpStr):\(remotePort)"
        let session: UdpSession
        if let existing = udpSessions[key] {
            session = existing
        } else {
            let host = NWEndpoint.Host(remoteIpStr)
            guard let port = NWEndpoint.Port(rawValue: remotePort) else { return }
            let conn = NWConnection(host: host, port: port, using: .udp)
            let created = UdpSession(conn: conn, clientIp: clientIp, clientPort: clientPort, remoteIp: remoteIp, remotePort: remotePort)
            udpSessions[key] = created
            conn.start(queue: queue)
            receiveLoop(session: created, key: key)
            session = created
        }

        session.lastActive = Date().timeIntervalSince1970
        session.conn.send(content: Data(payload), completion: .contentProcessed { _ in })

        if udpSessions.count > 64 {
            let now = Date().timeIntervalSince1970
            for (k, s) in udpSessions where now - s.lastActive > 60 {
                s.conn.cancel()
                udpSessions.removeValue(forKey: k)
            }
        }
    }

    private func receiveLoop(session: UdpSession, key: String) {
        session.conn.receiveMessage { [weak self] data, _, _, error in
            guard let self = self, !self.isStopping else { return }
            if let data = data, !data.isEmpty {
                session.lastActive = Date().timeIntervalSince1970
                let payload = [UInt8](data)
                if session.remotePort >= 5055 && session.remotePort <= 5058 {
                    self.parser.feedUdpPayload(payload)
                }
                let ipv4Packet = self.buildIPv4UdpPacket(
                    srcIp: session.remoteIp,
                    srcPort: session.remotePort,
                    dstIp: session.clientIp,
                    dstPort: session.clientPort,
                    payload: payload
                )
                self.packetFlow.writePackets([Data(ipv4Packet)], withProtocols: [NSNumber(value: AF_INET)])
            }
            if error == nil {
                self.receiveLoop(session: session, key: key)
            } else {
                session.conn.cancel()
                self.udpSessions.removeValue(forKey: key)
            }
        }
    }

    private func buildIPv4UdpPacket(srcIp: [UInt8], srcPort: UInt16, dstIp: [UInt8], dstPort: UInt16, payload: [UInt8]) -> [UInt8] {
        let totalLen = 20 + 8 + payload.count
        var pkt = [UInt8](repeating: 0, count: totalLen)
        pkt[0] = 0x45
        pkt[2] = UInt8((totalLen >> 8) & 0xFF)
        pkt[3] = UInt8(totalLen & 0xFF)
        pkt[6] = 0x40
        pkt[8] = 64
        pkt[9] = 17
        for i in 0..<4 { pkt[12 + i] = srcIp[i] }
        for i in 0..<4 { pkt[16 + i] = dstIp[i] }

        var sum: UInt32 = 0
        var i = 0
        while i < 20 {
            sum += (UInt32(pkt[i]) << 8) | UInt32(pkt[i + 1])
            i += 2
        }
        while (sum >> 16) != 0 { sum = (sum & 0xFFFF) + (sum >> 16) }
        let csum = ~UInt16(sum & 0xFFFF)
        pkt[10] = UInt8((csum >> 8) & 0xFF)
        pkt[11] = UInt8(csum & 0xFF)

        let udpLen = 8 + payload.count
        pkt[20] = UInt8((srcPort >> 8) & 0xFF)
        pkt[21] = UInt8(srcPort & 0xFF)
        pkt[22] = UInt8((dstPort >> 8) & 0xFF)
        pkt[23] = UInt8(dstPort & 0xFF)
        pkt[24] = UInt8((udpLen >> 8) & 0xFF)
        pkt[25] = UInt8(udpLen & 0xFF)
        pkt.replaceSubrange(28..<totalLen, with: payload)
        return pkt
    }
}
