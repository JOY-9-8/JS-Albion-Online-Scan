using System;
using System.Collections.Generic;
using System.Text;

namespace JSAlbionPcScanner;

public sealed class DecodedMessage
{
    public int MsgType { get; init; } // 2=OpRequest, 3=OpResponse, 4=EventData
    public int Code { get; init; }
    public Dictionary<int, object?> Params { get; init; } = new();
}

/// <summary>
/// Bộ giải mã nhị phân Photon Protocol18 (GpBinaryV18) chuẩn Albion Online cho PC Scanner.
/// </summary>
public static class Protocol18Decoder
{
    private sealed class Reader(byte[] data)
    {
        public int Pos;
        public int Remaining => data.Length - Pos;

        public byte ReadByte()
        {
            if (Pos >= data.Length) throw new InvalidOperationException("EOF");
            return data[Pos++];
        }

        public byte[] ReadBytes(int len)
        {
            if (len < 0 || len > Remaining) throw new InvalidOperationException("EOF");
            var slice = new byte[len];
            Buffer.BlockCopy(data, Pos, slice, 0, len);
            Pos += len;
            return slice;
        }

        public short ReadShortLE()
        {
            int b0 = ReadByte();
            int b1 = ReadByte();
            return (short)(b0 | (b1 << 8));
        }

        public int ReadUShortLE()
        {
            int b0 = ReadByte();
            int b1 = ReadByte();
            return b0 | (b1 << 8);
        }

        public float ReadFloatLE() => BitConverter.ToSingle(ReadBytes(4), 0);
        public double ReadDoubleLE() => BitConverter.ToDouble(ReadBytes(8), 0);

        public uint ReadCompressedUInt32()
        {
            uint value = 0;
            int shift = 0;
            while (shift != 35)
            {
                byte cur = ReadByte();
                value |= (uint)(cur & 0x7F) << shift;
                shift += 7;
                if ((cur & 0x80) == 0) return value;
            }
            return value;
        }

        public ulong ReadCompressedUInt64()
        {
            ulong value = 0;
            int shift = 0;
            while (shift != 70)
            {
                byte cur = ReadByte();
                value |= (ulong)(cur & 0x7F) << shift;
                shift += 7;
                if ((cur & 0x80) == 0) return value;
            }
            return value;
        }

        public int ReadCompressedInt32()
        {
            uint u = ReadCompressedUInt32();
            return (int)((u >> 1) ^ (uint)-(int)(u & 1));
        }

        public long ReadCompressedInt64()
        {
            ulong u = ReadCompressedUInt64();
            return (long)((u >> 1) ^ (ulong)-(long)(u & 1));
        }
    }

    public static DecodedMessage? Decode(byte[] bytes)
    {
        if (bytes.Length < 4) return null;
        var r = new Reader(bytes);
        try
        {
            byte magic = r.ReadByte();
            byte rawType = (magic == 0xF3 || magic == 0xFD) ? r.ReadByte() : magic;
            if ((rawType & 0x80) != 0) return null;
            int msgType = rawType & 0x7F;

            return msgType switch
            {
                2 => new DecodedMessage { MsgType = 2, Code = r.ReadByte(), Params = ReadParameterTable(r) },
                3 or 7 => ReadOpResponse(r),
                4 => new DecodedMessage { MsgType = 4, Code = r.ReadByte(), Params = ReadParameterTable(r) },
                _ => null
            };
        }
        catch
        {
            return null;
        }
    }

    private static DecodedMessage ReadOpResponse(Reader r)
    {
        int op = r.ReadByte();
        r.ReadShortLE();
        int dbgType = r.ReadByte();
        ReadValue(r, dbgType);
        return new DecodedMessage { MsgType = 3, Code = op, Params = ReadParameterTable(r) };
    }

    private static Dictionary<int, object?> ReadParameterTable(Reader r)
    {
        int size = r.ReadByte();
        var map = new Dictionary<int, object?>(size);
        for (int i = 0; i < size; i++)
        {
            int key = r.ReadByte();
            int typeCode = r.ReadByte();
            map[key] = ReadValue(r, typeCode);
        }
        return map;
    }

    private static object? ReadValue(Reader r, int typeCode)
    {
        if (typeCode is >= 128 and <= 228)
        {
            int len = (int)r.ReadCompressedUInt32();
            return r.ReadBytes(len);
        }

        return typeCode switch
        {
            0 or 8 => null,
            2 => r.ReadByte() != 0,
            3 => (int)r.ReadByte(),
            4 => (int)r.ReadShortLE(),
            5 => r.ReadFloatLE(),
            6 => r.ReadDoubleLE(),
            7 => ReadString(r),
            9 => r.ReadCompressedInt32(),
            10 => r.ReadCompressedInt64(),
            11 => (int)r.ReadByte(),
            12 => -(int)r.ReadByte(),
            13 => r.ReadUShortLE(),
            14 => -r.ReadUShortLE(),
            15 => (long)r.ReadByte(),
            16 => -(long)r.ReadByte(),
            17 => (long)r.ReadUShortLE(),
            18 => -(long)r.ReadUShortLE(),
            19 => ReadCustom(r),
            20 => ReadDictionary(r),
            21 => ReadHashtable(r),
            23 => ReadObjectArray(r),
            24 => new DecodedMessage { MsgType = 2, Code = r.ReadByte(), Params = ReadParameterTable(r) },
            25 => ReadOpResponse(r),
            26 => new DecodedMessage { MsgType = 4, Code = r.ReadByte(), Params = ReadParameterTable(r) },
            27 => false,
            28 => true,
            29 or 30 or 34 => 0,
            31 => 0L,
            32 => 0f,
            33 => 0.0,
            64 => ReadArrayInArray(r),
            66 => ReadBooleanArray(r),
            67 => r.ReadBytes((int)r.ReadCompressedUInt32()),
            68 => ReadList(r, () => (object)(int)r.ReadShortLE()),
            69 => ReadList(r, () => (object)r.ReadFloatLE()),
            70 => ReadList(r, () => (object)r.ReadDoubleLE()),
            71 => ReadList(r, () => (object)ReadString(r)),
            73 => ReadList(r, () => (object)r.ReadCompressedInt32()),
            74 => ReadList(r, () => (object)r.ReadCompressedInt64()),
            83 => ReadCustomArray(r),
            84 => ReadList(r, () => (object)ReadDictionary(r)),
            85 => ReadList(r, () => (object)ReadHashtable(r)),
            _ => throw new InvalidOperationException($"Unsupported type {typeCode}")
        };
    }

    private static byte[] ReadCustom(Reader r)
    {
        r.ReadByte();
        int len = (int)r.ReadCompressedUInt32();
        return r.ReadBytes(len);
    }

    private static List<object?> ReadCustomArray(Reader r)
    {
        int len = (int)r.ReadCompressedUInt32();
        r.ReadByte();
        var list = new List<object?>(len);
        for (int i = 0; i < len; i++) list.Add(r.ReadBytes((int)r.ReadCompressedUInt32()));
        return list;
    }

    private static string ReadString(Reader r)
    {
        int len = (int)r.ReadCompressedUInt32();
        return len == 0 ? "" : Encoding.UTF8.GetString(r.ReadBytes(len));
    }

    private static List<object?> ReadList(Reader r, Func<object?> readItem)
    {
        int len = (int)r.ReadCompressedUInt32();
        var list = new List<object?>(len);
        for (int i = 0; i < len; i++) list.Add(readItem());
        return list;
    }

    private static List<object?> ReadBooleanArray(Reader r)
    {
        int len = (int)r.ReadCompressedUInt32();
        var list = new List<object?>(len);
        int i = 0;
        while (i < len)
        {
            byte b = r.ReadByte();
            for (int bit = 0; bit < 8 && i < len; bit++, i++)
                list.Add(((b >> bit) & 1) != 0);
        }
        return list;
    }

    private static List<object?> ReadObjectArray(Reader r)
    {
        int len = (int)r.ReadCompressedUInt32();
        var list = new List<object?>(len);
        for (int i = 0; i < len; i++) list.Add(ReadValue(r, r.ReadByte()));
        return list;
    }

    private static List<object?> ReadArrayInArray(Reader r)
    {
        int len = (int)r.ReadCompressedUInt32();
        int elemType = r.ReadByte();
        var list = new List<object?>(len);
        for (int i = 0; i < len; i++) list.Add(ReadValue(r, elemType));
        return list;
    }

    private static Dictionary<string, object?> ReadDictionary(Reader r)
    {
        int keyType = r.ReadByte();
        int valType = r.ReadByte();
        int size = (int)r.ReadCompressedUInt32();
        var dict = new Dictionary<string, object?>(size);
        for (int i = 0; i < size; i++)
        {
            int kt = (keyType == 0 || keyType == 42) ? r.ReadByte() : keyType;
            var k = ReadValue(r, kt);
            int vt = (valType == 0 || valType == 42) ? r.ReadByte() : valType;
            var v = ReadValue(r, vt);
            if (k != null) dict[k.ToString() ?? ""] = v;
        }
        return dict;
    }

    private static Dictionary<string, object?> ReadHashtable(Reader r)
    {
        int size = (int)r.ReadCompressedUInt32();
        var dict = new Dictionary<string, object?>(size);
        for (int i = 0; i < size; i++)
        {
            var k = ReadValue(r, r.ReadByte());
            var v = ReadValue(r, r.ReadByte());
            if (k != null) dict[k.ToString() ?? ""] = v;
        }
        return dict;
    }
}
