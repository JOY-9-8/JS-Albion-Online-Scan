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
    botGuildHashes: {} // discordGuildId -> registered command hash
  };
}

class JsonStore {
  constructor() {
    this.db = createDefaultDb();
    this.load();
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
        botGuildHashes: parsed.botGuildHashes || {}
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
    ensureDataDir();
    const tmp = `${DB_PATH}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this.db, null, 2), 'utf8');
    fs.renameSync(tmp, DB_PATH);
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
}

module.exports = { JsonStore };
