const zlib = require('zlib');

const ICON_CACHE = new Map();
const MAX_ICON_CACHE = 500;

const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
    }
    t[n] = c >>> 0;
  }
  return t;
})();

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function makeChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

function paethPredictor(a, b, c) {
  const p = a + b - c;
  const pa = Math.abs(p - a);
  const pb = Math.abs(p - b);
  const pc = Math.abs(p - c);
  if (pa <= pb && pa <= pc) return a;
  if (pb <= pc) return b;
  return c;
}

function decodePngRgba(buf) {
  if (!Buffer.isBuffer(buf) || buf.length < 33) return null;
  if (buf.readUInt32BE(0) !== 0x89504e47 || buf.readUInt32BE(4) !== 0x0d0a1a0a) return null;

  let offset = 8;
  let width = 0;
  let height = 0;
  let bitDepth = 0;
  let colorType = 0;
  const idatChunks = [];

  while (offset + 8 <= buf.length) {
    const len = buf.readUInt32BE(offset);
    const type = buf.toString('ascii', offset + 4, offset + 8);
    const dataStart = offset + 8;
    const dataEnd = dataStart + len;
    if (dataEnd + 4 > buf.length) break;

    if (type === 'IHDR' && len >= 13) {
      width = buf.readUInt32BE(dataStart);
      height = buf.readUInt32BE(dataStart + 4);
      bitDepth = buf[dataStart + 8];
      colorType = buf[dataStart + 9];
    } else if (type === 'IDAT') {
      idatChunks.push(buf.subarray(dataStart, dataEnd));
    } else if (type === 'IEND') {
      break;
    }
    offset = dataEnd + 4;
  }

  if (width <= 0 || height <= 0 || bitDepth !== 8 || (colorType !== 6 && colorType !== 2)) {
    return null;
  }

  const bpp = colorType === 6 ? 4 : 3;
  const stride = width * bpp;
  const raw = zlib.inflateSync(Buffer.concat(idatChunks));
  if (raw.length < height * (stride + 1)) return null;

  const pixels = Buffer.alloc(width * height * bpp);
  for (let y = 0; y < height; y++) {
    const rowStart = y * (stride + 1);
    const filter = raw[rowStart];
    const outRow = y * stride;
    const prevRow = (y - 1) * stride;

    for (let x = 0; x < stride; x++) {
      const val = raw[rowStart + 1 + x];
      const a = x >= bpp ? pixels[outRow + x - bpp] : 0;
      const b = y > 0 ? pixels[prevRow + x] : 0;
      const c = (x >= bpp && y > 0) ? pixels[prevRow + x - bpp] : 0;
      let recon = val;
      if (filter === 1) recon = (val + a) & 0xff;
      else if (filter === 2) recon = (val + b) & 0xff;
      else if (filter === 3) recon = (val + ((a + b) >> 1)) & 0xff;
      else if (filter === 4) recon = (val + paethPredictor(a, b, c)) & 0xff;
      pixels[outRow + x] = recon;
    }
  }

  if (bpp === 4) return { width, height, rgba: pixels };
  const rgba = Buffer.alloc(width * height * 4);
  for (let i = 0, j = 0; i < pixels.length; i += 3, j += 4) {
    rgba[j] = pixels[i];
    rgba[j + 1] = pixels[i + 1];
    rgba[j + 2] = pixels[i + 2];
    rgba[j + 3] = 255;
  }
  return { width, height, rgba };
}

function encodePngRgba(width, height, rgba) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const stride = width * 4;
  const raw = Buffer.alloc(height * (stride + 1));
  for (let y = 0; y < height; y++) {
    const srcOff = y * stride;
    const dstOff = y * (stride + 1);
    raw[dstOff] = 0; // filter None
    rgba.copy(raw, dstOff + 1, srcOff, srcOff + stride);
  }
  const compressed = zlib.deflateSync(raw, { level: 6 });

  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    makeChunk('IHDR', ihdr),
    makeChunk('IDAT', compressed),
    makeChunk('IEND', Buffer.alloc(0))
  ]);
}

async function fetchIconRgba(uniqueName) {
  const key = String(uniqueName || '').trim();
  if (!key) return null;
  if (ICON_CACHE.has(key)) return ICON_CACHE.get(key);

  try {
    const url = `https://render.albiononline.com/v1/item/${encodeURIComponent(key)}.png?size=64`;
    const resp = await fetch(url, { signal: AbortSignal.timeout(4000) });
    if (!resp.ok) return null;
    const buf = Buffer.from(await resp.arrayBuffer());
    const decoded = decodePngRgba(buf);
    if (decoded) {
      if (ICON_CACHE.size >= MAX_ICON_CACHE) {
        const firstKey = ICON_CACHE.keys().next().value;
        ICON_CACHE.delete(firstKey);
      }
      ICON_CACHE.set(key, decoded);
    }
    return decoded;
  } catch {
    return null;
  }
}

function fillRect(canvas, cw, x0, y0, w, h, r, g, b, a = 255) {
  for (let y = y0; y < y0 + h; y++) {
    for (let x = x0; x < x0 + w; x++) {
      const idx = (y * cw + x) * 4;
      canvas[idx] = r;
      canvas[idx + 1] = g;
      canvas[idx + 2] = b;
      canvas[idx + 3] = a;
    }
  }
}

function blitAlpha(canvas, cw, ch, dx, dy, icon) {
  for (let y = 0; y < icon.height; y++) {
    const ty = dy + y;
    if (ty < 0 || ty >= ch) continue;
    for (let x = 0; x < icon.width; x++) {
      const tx = dx + x;
      if (tx < 0 || tx >= cw) continue;
      const sIdx = (y * icon.width + x) * 4;
      const sa = icon.rgba[sIdx + 3];
      if (sa === 0) continue;
      const dIdx = (ty * cw + tx) * 4;
      if (sa === 255) {
        canvas[dIdx] = icon.rgba[sIdx];
        canvas[dIdx + 1] = icon.rgba[sIdx + 1];
        canvas[dIdx + 2] = icon.rgba[sIdx + 2];
        canvas[dIdx + 3] = 255;
      } else {
        const inv = 255 - sa;
        canvas[dIdx] = (icon.rgba[sIdx] * sa + canvas[dIdx] * inv) / 255;
        canvas[dIdx + 1] = (icon.rgba[sIdx + 1] * sa + canvas[dIdx + 1] * inv) / 255;
        canvas[dIdx + 2] = (icon.rgba[sIdx + 2] * sa + canvas[dIdx + 2] * inv) / 255;
        canvas[dIdx + 3] = 255;
      }
    }
  }
}

async function buildEquipStripPng(uniqueNames) {
  const list = (uniqueNames || []).map(x => String(x || '').trim()).filter(Boolean).slice(0, 10);
  if (list.length === 0) return null;

  const icons = await Promise.all(list.map(u => fetchIconRgba(u)));
  const slotSize = 64;
  const pad = 10;
  const gap = 6;
  const width = pad * 2 + list.length * slotSize + (list.length - 1) * gap;
  const height = pad * 2 + slotSize;

  const canvas = Buffer.alloc(width * height * 4);
  // Dark slate background #0F172A
  fillRect(canvas, width, 0, 0, width, height, 15, 23, 42, 255);

  for (let i = 0; i < list.length; i++) {
    const sx = pad + i * (slotSize + gap);
    const sy = pad;
    // Slot border #334155 & inner #1E293B
    fillRect(canvas, width, sx, sy, slotSize, slotSize, 51, 65, 85, 255);
    fillRect(canvas, width, sx + 1, sy + 1, slotSize - 2, slotSize - 2, 30, 41, 59, 255);
    const icon = icons[i];
    if (icon) {
      const ox = sx + Math.floor((slotSize - icon.width) / 2);
      const oy = sy + Math.floor((slotSize - icon.height) / 2);
      blitAlpha(canvas, width, height, ox, oy, icon);
    }
  }

  return encodePngRgba(width, height, canvas);
}

module.exports = { decodePngRgba, encodePngRgba, buildEquipStripPng };
