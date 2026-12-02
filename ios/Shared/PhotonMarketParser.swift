import Foundation

/// Bộ giải mã gói tin Photon UDP (5055–5058) + gom mảnh phân đoạn (Fragment) cho iOS.
public final class PhotonMarketParser {
    private struct FragmentBuffer {
        let totalLength: Int
        let fragmentCount: Int
        var chunks: [Int: [UInt8]] = [:]
        let createdAt: TimeInterval = Date().timeIntervalSince1970
    }

    private let lock = NSLock()
    private var fragmentStore: [Int32: FragmentBuffer] = [:]

    public init() {}

    public func feedUdpPayload(_ payload: [UInt8]) {
        guard payload.count >= 12 else { return }
        SessionTracker.shared.incrementPackets()

        let commandCount = Int(payload[3])
        var offset = 12

        for _ in 0..<commandCount {
            guard offset + 12 <= payload.count else { break }
            let cmdType = payload[offset]
            let cmdLength = readInt32BE(payload, offset + 4)
            guard cmdLength >= 12, offset + cmdLength <= payload.count else { break }
            let bodyStart = offset + 12
            let bodyLen = cmdLength - 12

            switch cmdType {
            case 6: // SendReliable
                let msg = Array(payload[bodyStart..<(bodyStart + bodyLen)])
                processMessage(msg)
            case 7: // SendUnreliable
                if bodyLen > 4 {
                    let msg = Array(payload[(bodyStart + 4)..<(bodyStart + bodyLen)])
                    processMessage(msg)
                }
            case 8: // SendFragment
                if bodyLen >= 20 {
                    let startSeq = Int32(bitPattern: readUInt32BE(payload, bodyStart))
                    let fragCount = readInt32BE(payload, bodyStart + 4)
                    let totalLen = readInt32BE(payload, bodyStart + 12)
                    let fragOffset = readInt32BE(payload, bodyStart + 16)
                    let chunk = Array(payload[(bodyStart + 20)..<(bodyStart + bodyLen)])
                    handleFragment(startSeq: startSeq, fragCount: fragCount, totalLen: totalLen, fragOffset: fragOffset, chunk: chunk)
                }
            default:
                break
            }
            offset += cmdLength
        }
    }

    private func processMessage(_ msg: [UInt8]) {
        if let decoded = Protocol18Decoder.decode(msg) {
            SessionTracker.shared.handleDecodedMessage(decoded)
        }
    }

    private func handleFragment(startSeq: Int32, fragCount: Int, totalLen: Int, fragOffset: Int, chunk: [UInt8]) {
        guard fragCount > 0 && fragCount <= 512 && totalLen > 0 && totalLen <= 4_000_000 else { return }
        lock.lock()
        var holder = fragmentStore[startSeq] ?? FragmentBuffer(totalLength: totalLen, fragmentCount: fragCount)
        holder.chunks[fragOffset] = chunk
        if holder.chunks.count >= holder.fragmentCount {
            fragmentStore.removeValue(forKey: startSeq)
            lock.unlock()
            var assembled = [UInt8](repeating: 0, count: holder.totalLength)
            for (off, bytes) in holder.chunks {
                if off >= 0 && off + bytes.count <= assembled.count {
                    assembled.replaceSubrange(off..<(off + bytes.count), with: bytes)
                }
            }
            processMessage(assembled)
        } else {
            fragmentStore[startSeq] = holder
            if fragmentStore.count > 96 {
                let now = Date().timeIntervalSince1970
                fragmentStore = fragmentStore.filter { now - $0.value.createdAt < 15 }
            }
            lock.unlock()
        }
    }

    private func readUInt32BE(_ b: [UInt8], _ o: Int) -> UInt32 {
        (UInt32(b[o]) << 24) | (UInt32(b[o + 1]) << 16) | (UInt32(b[o + 2]) << 8) | UInt32(b[o + 3])
    }

    private func readInt32BE(_ b: [UInt8], _ o: Int) -> Int {
        Int(Int32(bitPattern: readUInt32BE(b, o)))
    }
}
