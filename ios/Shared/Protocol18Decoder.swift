import Foundation

/// Bộ giải mã nhị phân Photon Protocol18 (GpBinaryV18) chuẩn Albion Online cho iOS.
public enum Protocol18Decoder {

    public struct DecodedMessage {
        public let msgType: Int // 2 = OpRequest, 3 = OpResponse, 4 = EventData
        public let code: Int
        public let params: [Int: Any]
    }

    private final class Reader {
        let data: [UInt8]
        var pos: Int = 0

        init(_ data: [UInt8]) {
            self.data = data
        }

        var remaining: Int { data.count - pos }

        func readByte() throws -> UInt8 {
            guard pos < data.count else { throw NSError(domain: "P18", code: 1) }
            let b = data[pos]
            pos += 1
            return b
        }

        func readBytes(_ len: Int) throws -> [UInt8] {
            guard len >= 0, len <= remaining else { throw NSError(domain: "P18", code: 2) }
            let slice = Array(data[pos..<(pos + len)])
            pos += len
            return slice
        }

        func readShortLE() throws -> Int16 {
            let b0 = UInt16(try readByte())
            let b1 = UInt16(try readByte())
            return Int16(bitPattern: b0 | (b1 << 8))
        }

        func readUShortLE() throws -> Int {
            let b0 = Int(try readByte())
            let b1 = Int(try readByte())
            return b0 | (b1 << 8)
        }

        func readFloatLE() throws -> Float {
            let b = try readBytes(4)
            let bits = UInt32(b[0]) | (UInt32(b[1]) << 8) | (UInt32(b[2]) << 16) | (UInt32(b[3]) << 24)
            return Float(bitPattern: bits)
        }

        func readDoubleLE() throws -> Double {
            let b = try readBytes(8)
            var bits: UInt64 = 0
            for i in 0..<8 { bits |= UInt64(b[i]) << UInt64(i * 8) }
            return Double(bitPattern: bits)
        }

        func readCompressedUInt32() throws -> UInt32 {
            var value: UInt32 = 0
            var shift: UInt32 = 0
            while shift != 35 {
                let cur = try readByte()
                value |= UInt32(cur & 0x7F) << shift
                shift += 7
                if (cur & 0x80) == 0 { return value }
            }
            return value
        }

        func readCompressedUInt64() throws -> UInt64 {
            var value: UInt64 = 0
            var shift: UInt64 = 0
            while shift != 70 {
                let cur = try readByte()
                value |= UInt64(cur & 0x7F) << shift
                shift += 7
                if (cur & 0x80) == 0 { return value }
            }
            return value
        }

        func readCompressedInt32() throws -> Int {
            let u = try readCompressedUInt32()
            let signed = Int32(bitPattern: (u >> 1) ^ (0 &- (u & 1)))
            return Int(signed)
        }

        func readCompressedInt64() throws -> Int64 {
            let u = try readCompressedUInt64()
            return Int64(bitPattern: (u >> 1) ^ (0 &- (u & 1)))
        }
    }

    public static func decode(_ bytes: [UInt8]) -> DecodedMessage? {
        guard bytes.count >= 4 else { return nil }
        let r = Reader(bytes)
        do {
            let magic = try r.readByte()
            let rawType = (magic == 0xF3 || magic == 0xFD) ? try r.readByte() : magic
            if (rawType & 0x80) != 0 { return nil }
            let msgType = Int(rawType & 0x7F)

            switch msgType {
            case 2:
                let opCode = Int(try r.readByte())
                let params = try readParameterTable(r)
                return DecodedMessage(msgType: 2, code: opCode, params: params)
            case 3, 7:
                let opCode = Int(try r.readByte())
                _ = try r.readShortLE()
                let debugType = Int(try r.readByte())
                _ = try readValue(r, typeCode: debugType)
                let params = try readParameterTable(r)
                return DecodedMessage(msgType: 3, code: opCode, params: params)
            case 4:
                let eventCode = Int(try r.readByte())
                let params = try readParameterTable(r)
                return DecodedMessage(msgType: 4, code: eventCode, params: params)
            default:
                return nil
            }
        } catch {
            return nil
        }
    }

    private static func readParameterTable(_ r: Reader) throws -> [Int: Any] {
        let size = Int(try r.readByte())
        var map = [Int: Any](minimumCapacity: size)
        for _ in 0..<size {
            let key = Int(try r.readByte())
            let typeCode = Int(try r.readByte())
            if let val = try readValue(r, typeCode: typeCode) {
                map[key] = val
            }
        }
        return map
    }

    private static func readValue(_ r: Reader, typeCode: Int) throws -> Any? {
        if typeCode >= 128 && typeCode <= 228 {
            let len = Int(try r.readCompressedUInt32())
            return Data(try r.readBytes(len))
        }

        switch typeCode {
        case 0, 8: return nil
        case 2: return (try r.readByte()) != 0
        case 3: return Int(try r.readByte())
        case 4: return Int(try r.readShortLE())
        case 5: return try r.readFloatLE()
        case 6: return try r.readDoubleLE()
        case 7: return try readString(r)
        case 9: return try r.readCompressedInt32()
        case 10: return try r.readCompressedInt64()
        case 11: return Int(try r.readByte())
        case 12: return -Int(try r.readByte())
        case 13: return try r.readUShortLE()
        case 14: return -(try r.readUShortLE())
        case 15: return Int64(try r.readByte())
        case 16: return -Int64(try r.readByte())
        case 17: return Int64(try r.readUShortLE())
        case 18: return -Int64(try r.readUShortLE())
        case 19:
            _ = try r.readByte()
            let len = Int(try r.readCompressedUInt32())
            return Data(try r.readBytes(len))
        case 20: return try readDictionary(r)
        case 21: return try readHashtable(r)
        case 23: return try readObjectArray(r)
        case 24:
            let op = Int(try r.readByte())
            return DecodedMessage(msgType: 2, code: op, params: try readParameterTable(r))
        case 25:
            let op = Int(try r.readByte())
            _ = try r.readShortLE()
            _ = try readValue(r, typeCode: Int(try r.readByte()))
            return DecodedMessage(msgType: 3, code: op, params: try readParameterTable(r))
        case 26:
            let ev = Int(try r.readByte())
            return DecodedMessage(msgType: 4, code: ev, params: try readParameterTable(r))
        case 27: return false
        case 28: return true
        case 29, 30, 34: return 0
        case 31: return Int64(0)
        case 32: return Float(0)
        case 33: return Double(0)
        case 64: return try readArrayInArray(r)
        case 66: return try readBooleanArray(r)
        case 67:
            let len = Int(try r.readCompressedUInt32())
            return Data(try r.readBytes(len))
        case 68:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in Int(try r.readShortLE()) }
        case 69:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try r.readFloatLE() }
        case 70:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try r.readDoubleLE() }
        case 71:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try readString(r) }
        case 73:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try r.readCompressedInt32() }
        case 74:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try r.readCompressedInt64() }
        case 83:
            let len = Int(try r.readCompressedUInt32())
            _ = try r.readByte()
            return try (0..<len).map { _ in Data(try r.readBytes(Int(try r.readCompressedUInt32()))) }
        case 84: return try readDictionaryArray(r)
        case 85:
            let len = Int(try r.readCompressedUInt32())
            return try (0..<len).map { _ in try readHashtable(r) }
        default:
            throw NSError(domain: "P18", code: typeCode)
        }
    }

    private static func readString(_ r: Reader) throws -> String {
        let len = Int(try r.readCompressedUInt32())
        if len == 0 { return "" }
        let bytes = try r.readBytes(len)
        return String(bytes: bytes, encoding: .utf8) ?? ""
    }

    private static func readBooleanArray(_ r: Reader) throws -> [Bool] {
        let len = Int(try r.readCompressedUInt32())
        var out = [Bool]()
        out.reserveCapacity(len)
        var i = 0
        while i < len {
            let b = try r.readByte()
            var bit = 0
            while bit < 8 && i < len {
                out.append(((b >> bit) & 1) != 0)
                bit += 1
                i += 1
            }
        }
        return out
    }

    private static func readObjectArray(_ r: Reader) throws -> [Any] {
        let len = Int(try r.readCompressedUInt32())
        var out = [Any]()
        out.reserveCapacity(len)
        for _ in 0..<len {
            let tc = Int(try r.readByte())
            if let v = try readValue(r, typeCode: tc) { out.append(v) }
        }
        return out
    }

    private static func readArrayInArray(_ r: Reader) throws -> [Any] {
        let len = Int(try r.readCompressedUInt32())
        let elemType = Int(try r.readByte())
        var out = [Any]()
        out.reserveCapacity(len)
        for _ in 0..<len {
            if let v = try readValue(r, typeCode: elemType) { out.append(v) }
        }
        return out
    }

    private static func readDictionary(_ r: Reader) throws -> [String: Any] {
        let keyType = Int(try r.readByte())
        let valType = Int(try r.readByte())
        let size = Int(try r.readCompressedUInt32())
        var out = [String: Any](minimumCapacity: size)
        for _ in 0..<size {
            let kt = (keyType == 0 || keyType == 42) ? Int(try r.readByte()) : keyType
            let k = try readValue(r, typeCode: kt)
            let vt = (valType == 0 || valType == 42) ? Int(try r.readByte()) : valType
            let v = try readValue(r, typeCode: vt)
            if let ks = k, let vs = v { out["\(ks)"] = vs }
        }
        return out
    }

    private static func readDictionaryArray(_ r: Reader) throws -> [[String: Any]] {
        let len = Int(try r.readCompressedUInt32())
        return try (0..<len).map { _ in try readDictionary(r) }
    }

    private static func readHashtable(_ r: Reader) throws -> [String: Any] {
        let size = Int(try r.readCompressedUInt32())
        var out = [String: Any](minimumCapacity: size)
        for _ in 0..<size {
            let k = try readValue(r, typeCode: Int(try r.readByte()))
            let v = try readValue(r, typeCode: Int(try r.readByte()))
            if let ks = k, let vs = v { out["\(ks)"] = vs }
        }
        return out
    }
}
