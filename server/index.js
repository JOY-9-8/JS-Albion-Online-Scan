const http = require('http');
const crypto = require('crypto');
const { Readable } = require('stream');
const { JsonStore } = require('./store');
const { AuthService, sanitizeUserResponse } = require('./auth');
const { RoomService } = require('./rooms');
const { PaymentService } = require('./payments');
const { MultiTenantDiscordBot } = require('./discord-bot');
const { getAdminHtml } = require('./admin-html');
const { getPortalHtml } = require('./portal-html');
const { buildEquipStripPng } = require('./equip-strip');

const PORT = Number(process.env.PORT || 3000);
const REPO = process.env.GITHUB_REPO || 'JOY-9-8/JS-Albion-Online-Scan';
const ADMIN_USERNAME = (process.env.ADMIN_USERNAME || '').trim();
const ADMIN_PASSWORD = (process.env.ADMIN_PASSWORD || '').trim();
let cachedRelease = { fetchedAt: 0, data: null };
let lastMarketPriceInfo = '';

function timingSafeMatch(a, b) {
  const bufA = Buffer.from(String(a || ''), 'utf8');
  const bufB = Buffer.from(String(b || ''), 'utf8');
  if (bufA.length === 0 || bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function getClientIp(req) {
  const xff = String(req.headers?.['x-forwarded-for'] || '').split(',')[0].trim();
  return xff || req.socket?.remoteAddress || 'unknown';
}

class RateLimiter {
  constructor() {
    this.buckets = new Map();
  }

  check(key, maxHits, windowMs, consume = true) {
    const now = Date.now();
    const cutoff = now - windowMs;
    const arr = (this.buckets.get(key) || []).filter(t => t > cutoff);
    if (arr.length >= maxHits) {
      this.buckets.set(key, arr);
      return false;
    }
    if (consume) {
      arr.push(now);
      this.buckets.set(key, arr);
    }
    return true;
  }

  clear(key) {
    this.buckets.delete(key);
  }
}

async function fetchLatestRelease() {
  const now = Date.now();
  if (cachedRelease.data && now - cachedRelease.fetchedAt < 60_000) {
    return cachedRelease.data;
  }
  const ghToken = (process.env.GITHUB_RELEASE_TOKEN || process.env.GITHUB_TOKEN || '').trim();
  const headers = {
    Accept: 'application/vnd.github+json',
    'User-Agent': 'Albion-Scan-OTA'
  };
  if (ghToken) headers.Authorization = `Bearer ${ghToken}`;

  const resp = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers,
    signal: AbortSignal.timeout(10_000)
  });
  if (!resp.ok) {
    throw new Error(`GitHub Release trả lỗi HTTP ${resp.status}`);
  }
  const data = await resp.json();
  cachedRelease = { fetchedAt: now, data };
  return data;
}

function readRawBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', c => {
      total += c.length;
      if (total > 1024 * 1024) {
        reject(new Error('Payload too large'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

function verifyDiscordEd25519(rawBody, signatureHex, timestamp, publicKeyHex) {
  try {
    if (!signatureHex || !timestamp || !publicKeyHex) return false;
    const spkiDer = Buffer.concat([
      Buffer.from('302a300506032b6570032100', 'hex'),
      Buffer.from(String(publicKeyHex).trim(), 'hex')
    ]);
    const keyObj = crypto.createPublicKey({ key: spkiDer, format: 'der', type: 'spki' });
    return crypto.verify(
      null,
      Buffer.from(`${timestamp}${rawBody}`, 'utf8'),
      keyObj,
      Buffer.from(String(signatureHex).trim(), 'hex')
    );
  } catch {
    return false;
  }
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', c => {
      total += c.length;
      if (total > 1024 * 1024) {
        reject(new Error('Payload too large'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => {
      if (chunks.length === 0) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        resolve({});
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(data));
}

function createAppServer(options = {}) {
  const store = options.store || new JsonStore();
  const authService = new AuthService(store);
  const roomService = new RoomService(store);
  const paymentService = new PaymentService(store);
  const botRef = options.botRef || { current: null };
  const adminUsername = options.adminUsername ?? ADMIN_USERNAME;
  const adminPassword = options.adminPassword ?? ADMIN_PASSWORD;
  const limiter = new RateLimiter();

  const server = http.createServer(async (req, res) => {
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('Referrer-Policy', 'no-referrer');
    const clientIp = getClientIp(req);
    const parsedUrl = new URL(req.url, 'http://localhost');
    const pathname = parsedUrl.pathname;

    if (req.method === 'OPTIONS') {
      res.writeHead(204, {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
        'Access-Control-Allow-Headers': 'Content-Type, Authorization, x-api-key, x-admin-password'
      });
      res.end();
      return;
    }

    if (pathname === '/health') {
      return sendJson(res, 200, {
        status: 'ok',
        service: 'JS-Albion-Online-Scan-Server',
        uptimeSeconds: Math.floor(process.uptime()),
        storageMode: store.hasSupabase() ? 'supabase' : 'local_json',
        supabase: store.getSupabaseStatus(),
        lastRoomDispatch: roomService.lastDispatchInfo,
        lastMarketPrice: lastMarketPriceInfo,
        discordBot: botRef.current ? botRef.current.getStatus() : { configured: Boolean(process.env.DISCORD_BOT_TOKEN), connected: false }
      });
    }

    if (req.method === 'GET' && (pathname === '/' || pathname === '/portal' || pathname === '/register')) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      res.end(getPortalHtml());
      return;
    }

    if (req.method === 'GET' && pathname === '/admin') {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      res.end(getAdminHtml());
      return;
    }

    // --- Discord HTTP Interactions Endpoint (Zero outbound API call -> immune to Render 429) ---
    if (req.method === 'POST' && pathname === '/api/discord/interactions') {
      const rawBody = await readRawBody(req);
      const sig = req.headers['x-signature-ed25519'];
      const ts = req.headers['x-signature-timestamp'];
      const pubKey = options.discordPublicKey || process.env.DISCORD_PUBLIC_KEY || '';
      if (!verifyDiscordEd25519(rawBody, sig, ts, pubKey)) {
        res.writeHead(401, { 'Content-Type': 'text/plain' });
        res.end('invalid request signature');
        return;
      }
      let interaction = {};
      try { interaction = JSON.parse(rawBody); } catch {}
      if (interaction.type === 1) {
        return sendJson(res, 200, { type: 1 });
      }
      const activeBot = botRef.current || new MultiTenantDiscordBot({ store, authService, roomService });
      const reply = await activeBot.buildInteractionReply(interaction);
      if (!reply) {
        return sendJson(res, 200, { type: 4, data: { content: 'Lệnh không hợp lệ.', flags: 64 } });
      }
      return sendJson(res, 200, {
        type: 4,
        data: {
          content: reply.content,
          flags: reply.ephemeral ? 64 : 0
        }
      });
    }

    if (req.method === 'GET' && pathname === '/api/equip-strip.png') {
      const itemsParam = parsedUrl.searchParams.get('items') || '';
      const items = itemsParam.split(',').map(s => s.trim()).filter(Boolean).slice(0, 10);
      const png = await buildEquipStripPng(items);
      if (!png) {
        res.writeHead(404);
        return res.end();
      }
      res.writeHead(200, {
        'Content-Type': 'image/png',
        'Content-Length': png.length,
        'Cache-Control': 'public, max-age=86400'
      });
      return res.end(png);
    }

    if (req.method === 'GET' && pathname === '/api/scan-config') {
      return sendJson(res, 200, {
        ok: true,
        eventCodes: {
          healthUpdate: 6,
          newCharacter: 29,
          updateMoney: 81,
          updateFame: 82,
          updateReSpecPoints: 84,
          partyJoined: 230,
          partyPlayerJoined: 232,
          otherGrabbedLoot: 278,
          fishingFinished: 357
        },
        opCodes: {
          join: 2,
          changeCluster: 41,
          auctionGetOffers: 81,
          auctionGetRequests: 82
        }
      });
    }

    const selfBase = (process.env.RENDER_EXTERNAL_URL || `http://${req.headers.host || 'localhost'}`).replace(/\/+$/, '');

    if (req.method === 'GET' && pathname === '/api/app-update/latest') {
      try {
        const rel = await fetchLatestRelease();
        const name = String(rel?.name || '');
        const m = name.match(/v?(\d+\.\d+\.\d+)/);
        const latestVersion = m ? m[1] : '';
        return sendJson(res, 200, {
          ok: true,
          latestVersion,
          name,
          downloadUrl: `${selfBase}/api/app-update/download?asset=JS-TOOL.apk`,
          pcDownloadUrl: `${selfBase}/api/app-update/download?asset=JS-TOOL.exe`
        });
      } catch (err) {
        return sendJson(res, 502, { ok: false, error: err.message });
      }
    }

    if (req.method === 'GET' && pathname === '/api/app-update/download') {
      try {
        const assetName = String(parsedUrl.searchParams.get('asset') || 'JS-TOOL.apk').trim();
        const allowed = new Set([
          'JS-TOOL.apk', 'JS-TOOL.ipa', 'JS-TOOL.exe',
          'JS-Albion-Online-Scan.apk', 'JS-Albion-Online-Scan.ipa', 'JS-Albion-PC-Scanner.exe'
        ]);
        if (!allowed.has(assetName)) {
          return sendJson(res, 400, { ok: false, error: 'Tên file không hợp lệ.' });
        }
        const fallbackMap = {
          'JS-Albion-Online-Scan.apk': 'JS-TOOL.apk',
          'JS-Albion-Online-Scan.ipa': 'JS-TOOL.ipa',
          'JS-Albion-PC-Scanner.exe': 'JS-TOOL.exe',
          'JS-TOOL.apk': 'JS-Albion-Online-Scan.apk',
          'JS-TOOL.ipa': 'JS-Albion-Online-Scan.ipa',
          'JS-TOOL.exe': 'JS-Albion-PC-Scanner.exe'
        };
        const rel = await fetchLatestRelease();
        const assets = rel?.assets || [];
        const asset = assets.find(a => a?.name === assetName) || assets.find(a => a?.name === fallbackMap[assetName]);
        if (!asset?.url) {
          return sendJson(res, 404, { ok: false, error: `Không tìm thấy ${assetName}` });
        }
        const ghToken = (process.env.GITHUB_RELEASE_TOKEN || process.env.GITHUB_TOKEN || '').trim();
        const headers = { Accept: 'application/octet-stream', 'User-Agent': 'Albion-Scan-OTA' };
        if (ghToken) headers.Authorization = `Bearer ${ghToken}`;

        const assetResp = await fetch(asset.url, { headers, redirect: 'manual', signal: AbortSignal.timeout(15_000) });
        const loc = assetResp.headers.get('location');
        if (loc) {
          res.writeHead(302, { Location: loc });
          res.end();
          return;
        }
        if (!assetResp.ok || !assetResp.body) {
          return sendJson(res, 502, { ok: false, error: `HTTP ${assetResp.status}` });
        }
        res.writeHead(200, {
          'Content-Type': 'application/octet-stream',
          'Content-Disposition': `attachment; filename="${assetName}"`
        });
        Readable.fromWeb(assetResp.body).pipe(res);
      } catch (err) {
        return sendJson(res, 502, { ok: false, error: err.message });
      }
      return;
    }

    // --- Auth & VIP 30-day / 2-Device Endpoints ---
    if (req.method === 'POST' && pathname.startsWith('/api/albion-auth/')) {
      const body = await readJsonBody(req);
      const bearerAuth = authService.authenticateRequest(req);
      const action = pathname.slice('/api/albion-auth/'.length);

      if (action === 'register') {
        if (!limiter.check(`reg:${clientIp}`, 6, 10 * 60_000)) {
          return sendJson(res, 429, { ok: false, error: 'Quá nhiều lượt đăng ký từ IP này. Vui lòng thử lại sau 10 phút.' });
        }
        const r = authService.register(body);
        return sendJson(res, r.status, r.body);
      }
      if (action === 'login') {
        if (!limiter.check(`login:${clientIp}`, 12, 5 * 60_000)) {
          return sendJson(res, 429, { ok: false, error: 'Thử đăng nhập quá nhiều lần. Vui lòng đợi 5 phút.' });
        }
        const r = authService.login(body);
        if (r.status === 200) limiter.clear(`login:${clientIp}`);
        return sendJson(res, r.status, r.body);
      }
      if (action === 'verify' || action === 'heartbeat') {
        const r = authService.verify({ ...body, bearerAuth });
        return sendJson(res, r.status, r.body);
      }
      if (action === 'unlink-device') {
        const r = authService.unlinkDevice({ ...body, bearerAuth });
        return sendJson(res, r.status, r.body);
      }
      if (action === 'redeem-key') {
        const r = authService.redeemKey({ ...body, bearerAuth });
        return sendJson(res, r.status, r.body);
      }
      if (action === 'forgot') {
        const r = authService.forgotPassword(body);
        return sendJson(res, r.status, r.body);
      }
      return sendJson(res, 404, { ok: false, error: 'Auth endpoint không tồn tại.' });
    }

    // --- 2-Layer Squad / Guild Rooms (Requires Active VIP) ---
    if (req.method === 'POST' && pathname === '/api/rooms/create') {
      const bearerAuth = authService.authenticateRequest(req);
      if (!bearerAuth?.user) {
        return sendJson(res, 401, { ok: false, error: 'Vui lòng đăng nhập tài khoản VIP để tạo phòng.' });
      }
      if (bearerAuth.user.banned || Number(bearerAuth.user.expiresAtMs || 0) <= Date.now()) {
        return sendJson(res, 403, { ok: false, error: 'Tài khoản cần có VIP đang hoạt động để tạo phòng.' });
      }
      if (!limiter.check(`room:${bearerAuth.user.username}`, 10, 10 * 60_000)) {
        return sendJson(res, 429, { ok: false, error: 'Tạo phòng quá nhanh. Vui lòng thử lại sau.' });
      }
      const body = await readJsonBody(req);
      const room = roomService.createRoom({ ...body, ownerUsername: bearerAuth.user.username });
      return sendJson(res, 201, { ok: true, room });
    }

    if (req.method === 'POST' && pathname === '/api/rooms/join') {
      const body = await readJsonBody(req);
      const access = roomService.validateAccess(body.roomId, body.roomSecret, body.selfGuild, body.selfAlliance);
      if (!access.ok) return sendJson(res, access.status, { ok: false, code: access.code, error: access.error });
      return sendJson(res, 200, {
        ok: true,
        roomId: access.room.roomId,
        name: access.room.name,
        boundGuild: access.room.boundGuild,
        boundAlliance: access.room.boundAlliance
      });
    }

    if (req.method === 'POST' && pathname === '/api/rooms/rotate') {
      const body = await readJsonBody(req);
      const bearerAuth = authService.authenticateRequest(req);
      const r = roomService.rotateSecret(body.roomId, bearerAuth?.user?.username || body.username);
      if (!r.ok) return sendJson(res, r.status, { ok: false, error: r.error });
      return sendJson(res, 200, { ok: true, roomId: r.room.roomId, roomSecret: r.room.roomSecret });
    }

    // --- Market Prices -> Google Sheet Webhook ---
    if (req.method === 'POST' && pathname === '/api/albion-prices') {
      const body = await readJsonBody(req);
      const rawList = Array.isArray(body?.items) ? body.items : (Array.isArray(body?.prices) ? body.prices : (Array.isArray(body) ? body : [body]));
      const items = rawList
        .filter(x => x && (x.itemId || x.item_id))
        .map(x => ({
          itemId: x.itemId || x.item_id,
          city: x.city || '',
          sellPriceMin: Number(x.sellPriceMin ?? x.sell_price_min ?? 0),
          buyPriceMax: Number(x.buyPriceMax ?? x.buy_price_max ?? 0),
          sellAmount: Number(x.sellAmount ?? x.sell_amount ?? 0),
          sellOrders: Number(x.sellOrders ?? x.sell_orders ?? 0),
          buyAmount: Number(x.buyAmount ?? x.buy_amount ?? 0),
          buyOrders: Number(x.buyOrders ?? x.buy_orders ?? 0)
        }));
      const sheetUrl = (process.env.GOOGLE_SHEET_WEBHOOK_URL || '').trim();
      if (!sheetUrl) {
        lastMarketPriceInfo = `Received ${items.length} items, no GOOGLE_SHEET_WEBHOOK_URL`;
      } else if (items.length > 0) {
        fetch(sheetUrl, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ items }),
          signal: AbortSignal.timeout(8_000)
        }).then(r => {
          lastMarketPriceInfo = `Sheet HTTP ${r.status} (${items.length} items)`;
        }).catch(err => {
          lastMarketPriceInfo = `Sheet error: ${err.message}`;
        });
      }
      return sendJson(res, 200, { ok: true, count: items.length, sheetForwarded: Boolean(sheetUrl) });
    }

    // --- Isolated Inspect Check & Feed ---
    if (req.method === 'POST' && pathname === '/api/albion-check') {
      const body = await readJsonBody(req);
      const r = roomService.submitInspect(body);
      return sendJson(res, r.status, r.body);
    }

    if (req.method === 'GET' && pathname === '/api/albion-check/recent') {
      const r = roomService.getRecentInspects({
        roomId: parsedUrl.searchParams.get('roomId') || req.headers['x-room-id'],
        roomSecret: parsedUrl.searchParams.get('roomSecret') || req.headers['x-room-secret'],
        selfGuild: parsedUrl.searchParams.get('selfGuild') || req.headers['x-self-guild'] || '',
        selfAlliance: parsedUrl.searchParams.get('selfAlliance') || req.headers['x-self-alliance'] || '',
        since: parsedUrl.searchParams.get('since') || 0
      });
      return sendJson(res, r.status, r.body);
    }

    if ((req.method === 'GET' || req.method === 'POST') && pathname === '/api/rooms/nap') {
      const body = req.method === 'POST' ? await readJsonBody(req) : {};
      const roomId = req.method === 'POST' ? body.roomId : parsedUrl.searchParams.get('roomId');
      const roomSecret = req.method === 'POST' ? body.roomSecret : parsedUrl.searchParams.get('roomSecret');
      const selfGuild = req.method === 'POST' ? (body.selfGuild || '') : (parsedUrl.searchParams.get('selfGuild') || '');
      const selfAlliance = req.method === 'POST' ? (body.selfAlliance || '') : (parsedUrl.searchParams.get('selfAlliance') || '');
      const access = roomService.validateAccess(roomId, roomSecret, selfGuild, selfAlliance);
      if (!access.ok) {
        return sendJson(res, access.status, { ok: false, code: access.code, error: access.error });
      }
      const nap = req.method === 'POST'
        ? roomService.manageNap(access.room, { action: body.action || 'set', players: body.players || '', guilds: body.guilds || '' })
        : { napPlayers: access.room.napPlayers || [], napGuilds: access.room.napGuilds || [] };
      return sendJson(res, 200, { ok: true, roomId: access.room.roomId, ...nap });
    }

    // --- MoMo Payments & Auto-Webhook ---
    if (req.method === 'GET' && pathname === '/api/payments/plans') {
      return sendJson(res, 200, { ok: true, ...paymentService.getPublicInfo() });
    }

    if (req.method === 'POST' && pathname === '/api/payments/create-order') {
      if (!limiter.check(`order:${clientIp}`, 10, 10 * 60_000)) {
        return sendJson(res, 429, { ok: false, error: 'Tạo quá nhiều đơn hàng. Vui lòng thử lại sau.' });
      }
      const body = await readJsonBody(req);
      const bearerAuth = authService.authenticateRequest(req);
      const username = bearerAuth?.user?.username || body.username || '';
      const r = paymentService.createOrder({
        username,
        planId: body.planId,
        discordGuildId: body.discordGuildId
      });
      return sendJson(res, r.status, r.body);
    }

    if (req.method === 'GET' && pathname === '/api/payments/order') {
      const r = paymentService.getOrderStatus(parsedUrl.searchParams.get('code'));
      return sendJson(res, r.status, r.body);
    }

    if (req.method === 'POST' && pathname === '/api/payments/webhook') {
      const body = await readJsonBody(req);
      const secret = req.headers['x-webhook-secret'] || parsedUrl.searchParams.get('secret') || body.secret || '';
      const r = paymentService.handleAutoWebhook(body, secret);
      return sendJson(res, r.status, r.body);
    }

    // --- Admin API ---
    if (pathname.startsWith('/api/admin/')) {
      if (!adminUsername || !adminPassword) {
        return sendJson(res, 503, { ok: false, error: 'Chưa cấu hình ADMIN_USERNAME / ADMIN_PASSWORD trên Server.' });
      }
      if (!limiter.check(`admin_fail:${clientIp}`, 5, 15 * 60_000, false)) {
        return sendJson(res, 429, { ok: false, error: 'Nhập sai quá 5 lần. IP tạm khóa 15 phút.' });
      }
      const suppliedUser = String(req.headers['x-admin-username'] || '');
      const suppliedPwd = String(req.headers['x-admin-password'] || '');
      if (!timingSafeMatch(suppliedUser, adminUsername) || !timingSafeMatch(suppliedPwd, adminPassword)) {
        limiter.check(`admin_fail:${clientIp}`, 5, 15 * 60_000, true);
        return sendJson(res, 401, { ok: false, error: 'Sai tài khoản hoặc mật khẩu Admin.' });
      }
      limiter.clear(`admin_fail:${clientIp}`);
      const now = Date.now();
      if (req.method === 'GET' && pathname === '/api/admin/overview') {
        const users = store.listUsers().map(u => sanitizeUserResponse(u));
        const keys = store.listKeys();
        const rooms = store.listRooms();
        const guildSubs = store.listGuildSubs();
        const orders = store.listOrders();
        const paymentConfig = store.getPaymentConfig();
        return sendJson(res, 200, {
          ok: true,
          stats: {
            totalUsers: users.length,
            activeVipUsers: users.filter(u => u.active).length,
            onlineUsers: store.listUsers().filter(u => now - Number(u.lastHeartbeatMs || 0) <= 5 * 60_000).length,
            totalRooms: rooms.length,
            unusedKeys: keys.filter(k => !k.redeemedBy).length,
            pendingOrders: orders.filter(o => o.status === 'pending').length
          },
          users,
          keys,
          rooms,
          guildSubs,
          orders,
          paymentConfig
        });
      }
      if (req.method === 'POST' && pathname === '/api/admin/payment-config') {
        const body = await readJsonBody(req);
        store.setPaymentConfig({
          momoPhone: String(body.momoPhone || '').trim(),
          momoName: String(body.momoName || '').trim(),
          vip30Price: Number(body.vip30Price || 99000),
          vip90Price: Number(body.vip90Price || 249000),
          guild30Price: Number(body.guild30Price || 199000)
        });
        return sendJson(res, 200, { ok: true, paymentConfig: store.getPaymentConfig() });
      }
      if (req.method === 'POST' && pathname === '/api/admin/orders/approve') {
        const body = await readJsonBody(req);
        const r = paymentService.approveOrder(body.orderCode, 'web-admin');
        return sendJson(res, r.status, r.body);
      }
      if (req.method === 'POST' && pathname === '/api/admin/orders/cancel') {
        const body = await readJsonBody(req);
        const r = paymentService.cancelOrder(body.orderCode);
        return sendJson(res, r.status, r.body);
      }
      if (req.method === 'POST' && pathname === '/api/admin/keys/generate') {
        const body = await readJsonBody(req);
        const keys = authService.generateKeys({ count: body.count, days: body.days, createdBy: 'web-admin' });
        return sendJson(res, 200, { ok: true, keys });
      }
      if (req.method === 'POST' && pathname === '/api/admin/users/extend') {
        const body = await readJsonBody(req);
        const u = store.getUser(body.username);
        if (!u) return sendJson(res, 404, { ok: false, error: 'Không tìm thấy user.' });
        const days = Number(body.days || 30);
        u.expiresAtMs = Math.max(now, Number(u.expiresAtMs || 0)) + days * 86400_000;
        u.isTrial = false;
        store.setUser(u);
        return sendJson(res, 200, sanitizeUserResponse(u));
      }
      if (req.method === 'POST' && pathname === '/api/admin/users/reset-devices') {
        const body = await readJsonBody(req);
        const u = store.getUser(body.username);
        if (!u) return sendJson(res, 404, { ok: false, error: 'Không tìm thấy user.' });
        u.devices = [];
        store.setUser(u);
        return sendJson(res, 200, sanitizeUserResponse(u));
      }
      if (req.method === 'POST' && pathname === '/api/admin/users/ban') {
        const body = await readJsonBody(req);
        const u = store.getUser(body.username);
        if (!u) return sendJson(res, 404, { ok: false, error: 'Không tìm thấy user.' });
        u.banned = Boolean(body.banned);
        store.setUser(u);
        return sendJson(res, 200, sanitizeUserResponse(u));
      }
      if (req.method === 'POST' && pathname === '/api/admin/guilds/extend') {
        const body = await readJsonBody(req);
        const gid = String(body.discordGuildId || '').trim();
        if (!gid) return sendJson(res, 400, { ok: false, error: 'Thiếu discordGuildId.' });
        const existing = store.getGuildSub(gid);
        const days = Number(body.days || 30);
        const sub = {
          discordGuildId: gid,
          guildName: String(body.guildName || existing?.guildName || gid),
          active: true,
          expiresAtMs: Math.max(now, Number(existing?.expiresAtMs || 0)) + days * 86400_000,
          createdAtMs: existing?.createdAtMs || now
        };
        store.setGuildSub(sub);
        return sendJson(res, 200, { ok: true, sub });
      }
      return sendJson(res, 404, { ok: false, error: 'Admin endpoint không tồn tại.' });
    }

    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Not Found');
  });

  return { server, store, authService, roomService };
}

async function startServer() {
  const botRef = { current: null };
  const { server, store, authService, roomService } = createAppServer({ botRef });
  await store.init();
  const bot = new MultiTenantDiscordBot({ store, authService, roomService });
  botRef.current = bot;
  bot.start().catch(() => {});
  server.listen(PORT, '0.0.0.0', () => {
    console.log(`🌐 JS-Albion-Online-Scan Server listening on ${PORT}`);
  });
  const gracefulShutdown = async () => {
    await store.flushToSupabase();
    process.exit(0);
  };
  process.on('SIGTERM', gracefulShutdown);
  process.on('SIGINT', gracefulShutdown);
  return server;
}

if (require.main === module) {
  startServer();
}

module.exports = { createAppServer, startServer };
