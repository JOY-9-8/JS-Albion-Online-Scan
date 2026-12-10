const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const DATA_DIR = path.resolve(process.env.DATA_DIR || path.join(__dirname, 'data'));
const DB_PATH = path.join(DATA_DIR, 'db.json');

function ensureDataDir() {
  if (!fs.existsSync(DATA_DIR)) {
    fs.mkdirSync(DATA_DIR, { recursive: true });
  }
}

function createDefaultDb() {
  return {
    meta: {
      tokenSecret: crypto.randomBytes(32).toString('hex'),
      createdAtMs: Date.now()
    },
    users: {},      // usernameLower -> user object
    keys: {},       // keyCode -> key object
    rooms: {},      // roomId -> room object
    guildSubs: {},  // discordGuildId -> subscription object
    botGuildHashes: {}, // discordGuildId -> registered command hash
    orders: {},     // orderCode -> payment order object
    paymentConfig: {
      momoPhone: process.env.MOMO_PHONE || '',
      momoName: process.env.MOMO_NAME || '',
      vip30Price: Number(process.env.VIP30_PRICE || 99000),
      vip90Price: Number(process.env.VIP90_PRICE || 249000),
      guild30Price: Number(process.env.GUILD30_PRICE || 199000),
      webhookSecret: process.env.PAYMENT_WEBHOOK_SECRET || crypto.randomBytes(12).toString('hex')
    }
  };
}

class JsonStore {
  constructor() {
    this.db = createDefaultDb();
    this.supabaseUrl = (process.env.SUPABASE_URL || '').trim().replace(/\/+$/, '').replace(/\/rest\/v1$/i, '');
    this.supabaseKey = (process.env.SUPABASE_SERVICE_KEY || '').trim();
    this.supabaseTable = (process.env.SUPABASE_TABLE || 'js_albion_state').trim();
    this.syncTimer = null;
    this.initCompleted = false;
    this.lastSyncAtMs = 0;
    this.lastSyncError = '';
    this.load();
  }

  hasSupabase() {
    return Boolean(this.supabaseUrl && this.supabaseKey);
  }

  getSupabaseStatus() {
    return {
      enabled: this.hasSupabase(),
      initCompleted: this.initCompleted,
      lastSyncAtMs: this.lastSyncAtMs,
      lastSyncError: this.lastSyncError
    };
  }

  async init() {
    if (!this.hasSupabase()) return;
    try {
      const resp = await fetch(`${this.supabaseUrl}/rest/v1/${this.supabaseTable}?select=id,data`, {
        headers: {
          apikey: this.supabaseKey,
          Authorization: `Bearer ${this.supabaseKey}`
        },
        signal: AbortSignal.timeout(10_000)
      });
      if (!resp.ok) {
        const errTxt = await resp.text().catch(() => '');
        this.lastSyncError = `Init HTTP ${resp.status}: ${errTxt}`;
        console.warn(`[Store] Supabase ${this.lastSyncError}`);
        return;
      }
      const rows = await resp.json();
      this.initCompleted = true;
      this.lastSyncError = '';
      if (Array.isArray(rows) && rows.length > 0) {
        for (const r of rows) {
          if (r?.id && r?.data && Object.prototype.hasOwnProperty.call(this.db, r.id)) {
            this.db[r.id] = r.data;
          }
        }
        if (!this.db.meta?.tokenSecret) {
          this.db.meta = { tokenSecret: crypto.randomBytes(32).toString('hex'), createdAtMs: Date.now() };
        }
        this.saveLocalOnly();
        console.log(`[Store] Đã nạp dữ liệu từ Supabase (${Object.keys(this.db.users).length} users, ${Object.keys(this.db.keys).length} keys, ${Object.keys(this.db.rooms).length} rooms).`);
      } else {
        await this.flushToSupabase();
        console.log('[Store] Khởi tạo dữ liệu ban đầu lên Supabase.');
      }
    } catch (err) {
      this.lastSyncError = `Init error: ${err.message}`;
      console.warn('[Store] Không kết nối được Supabase lúc khởi động:', err.message);
    }
  }

  async flushToSupabase() {
    if (!this.hasSupabase()) return;
    if (!this.initCompleted) {
      // Prevent overwriting Supabase with empty local state if initial load failed
      await this.init();
      if (!this.initCompleted) return;
    }
    try {
      const rows = ['meta', 'users', 'keys', 'rooms', 'guildSubs', 'botGuildHashes', 'orders', 'paymentConfig'].map(id => ({
        id,
        data: this.db[id] || {},
        updated_at: new Date().toISOString()
      }));
      const resp = await fetch(`${this.supabaseUrl}/rest/v1/${this.supabaseTable}?on_conflict=id`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          apikey: this.supabaseKey,
          Authorization: `Bearer ${this.supabaseKey}`,
          Prefer: 'resolution=merge-duplicates'
        },
        body: JSON.stringify(rows),
        signal: AbortSignal.timeout(10_000)
      });
      if (!resp.ok) {
        const errTxt = await resp.text().catch(() => '');
        this.lastSyncError = `Sync HTTP ${resp.status}: ${errTxt}`;
        console.warn(`[Store] Supabase ${this.lastSyncError}`);
      } else {
        this.lastSyncAtMs = Date.now();
        this.lastSyncError = '';
      }
    } catch (err) {
      this.lastSyncError = `Sync error: ${err.message}`;
      console.warn('[Store] Supabase sync error:', err.message);
    }
  }

  scheduleSupabaseSync() {
    if (!this.hasSupabase()) return;
    clearTimeout(this.syncTimer);
    this.syncTimer = setTimeout(() => {
      this.flushToSupabase().catch(() => {});
    }, 100);
  }

  saveLocalOnly() {
    ensureDataDir();
    const tmp = `${DB_PATH}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this.db, null, 2), 'utf8');
    fs.renameSync(tmp, DB_PATH);
  }

  load() {
    ensureDataDir();
    if (!fs.existsSync(DB_PATH)) {
      this.save();
      return;
    }
    try {
      const raw = fs.readFileSync(DB_PATH, 'utf8');
      const parsed = JSON.parse(raw);
      this.db = {
        meta: parsed.meta || { tokenSecret: crypto.randomBytes(32).toString('hex'), createdAtMs: Date.now() },
        users: parsed.users || {},
        keys: parsed.keys || {},
        rooms: parsed.rooms || {},
        guildSubs: parsed.guildSubs || {},
        botGuildHashes: parsed.botGuildHashes || {},
        orders: parsed.orders || {},
        paymentConfig: {
          ...createDefaultDb().paymentConfig,
          ...(parsed.paymentConfig || {})
        }
      };
      if (!this.db.meta.tokenSecret) {
        this.db.meta.tokenSecret = crypto.randomBytes(32).toString('hex');
        this.save();
      }
    } catch (err) {
      console.error('[Store] Failed to load db.json, using empty state:', err.message);
    }
  }

  save() {
    this.saveLocalOnly();
    this.scheduleSupabaseSync();
  }

  getTokenSecret() {
    return process.env.AUTH_TOKEN_SECRET || this.db.meta.tokenSecret;
  }

  // --- Users ---
  getUser(username) {
    if (!username) return null;
    return this.db.users[String(username).trim().toLowerCase()] || null;
  }

  setUser(user) {
    this.db.users[user.username.toLowerCase()] = user;
    this.save();
  }

  listUsers() {
    return Object.values(this.db.users);
  }

  // --- License Keys ---
  getKey(code) {
    if (!code) return null;
    return this.db.keys[String(code).trim().toUpperCase()] || null;
  }

  setKey(keyObj) {
    this.db.keys[keyObj.code] = keyObj;
    this.save();
  }

  listKeys() {
    return Object.values(this.db.keys);
  }

  // --- Squad Rooms ---
  getRoom(roomId) {
    if (!roomId) return null;
    return this.db.rooms[String(roomId).trim().toUpperCase()] || null;
  }

  findRoomByDiscordGuild(discordGuildId) {
    if (!discordGuildId) return null;
    return Object.values(this.db.rooms).find(r => r.discordGuildId === String(discordGuildId)) || null;
  }

  setRoom(room) {
    this.db.rooms[room.roomId] = room;
    this.save();
  }

  listRooms() {
    return Object.values(this.db.rooms);
  }

  // --- Discord Guild Pro Subscriptions ---
  getGuildSub(discordGuildId) {
    if (!discordGuildId) return null;
    return this.db.guildSubs[String(discordGuildId)] || null;
  }

  setGuildSub(sub) {
    this.db.guildSubs[sub.discordGuildId] = sub;
    this.save();
  }

  listGuildSubs() {
    return Object.values(this.db.guildSubs);
  }

  getBotGuildHash(guildId) {
    return (this.db.botGuildHashes && this.db.botGuildHashes[String(guildId)]) || '';
  }

  setBotGuildHash(guildId, hash) {
    if (!this.db.botGuildHashes) this.db.botGuildHashes = {};
    this.db.botGuildHashes[String(guildId)] = hash;
    this.save();
  }

  // --- Payment Orders & MoMo Config ---
  getPaymentConfig() {
    return this.db.paymentConfig || createDefaultDb().paymentConfig;
  }

  setPaymentConfig(cfg) {
    this.db.paymentConfig = { ...this.getPaymentConfig(), ...cfg };
    this.save();
  }

  getOrder(orderCode) {
    if (!orderCode) return null;
    return (this.db.orders && this.db.orders[String(orderCode).trim().toUpperCase()]) || null;
  }

  setOrder(order) {
    if (!this.db.orders) this.db.orders = {};
    this.db.orders[order.orderCode] = order;
    this.save();
  }

  listOrders() {
    return Object.values(this.db.orders || {}).sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
  }
}

module.exports = { JsonStore };
