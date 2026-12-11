const crypto = require('crypto');

const FEED_TTL_MS = 15 * 60 * 1000;
const FEED_MAX_PER_ROOM = 100;
const DEDUP_WINDOW_MS = 30 * 1000;

function randomRoomId() {
  return 'RM-' + crypto.randomBytes(3).toString('hex').toUpperCase();
}

function randomRoomSecret() {
  return crypto.randomBytes(12).toString('base64url');
}

function buildInspectEmbed(alert, room) {
  const est = Number(alert.estValue || 0);
  const estFormatted = `${est.toLocaleString('en-US')} Silver`;

  const allyGuild = [alert.allianceName ? `[${alert.allianceName}]` : '', alert.guildName || 'No Guild']
    .filter(Boolean)
    .join(' ');

  const ip = Number(alert.itemPower || 0);
  const color = ip >= 1500 ? 0xef4444 : ip >= 1300 ? 0xf59e0b : 0x3b82f6;

  const content = (room.pingRoleId && ip >= Number(room.pingMinIp || 1500))
    ? `<@&${room.pingRoleId}> Phát hiện mục tiêu IP cao!`
    : undefined;

  const publicBase = (process.env.PUBLIC_BASE_URL || 'https://js-albion-online-scan-8vfd.onrender.com').replace(/\/+$/, '');
  const gearItems = Array.isArray(alert.equipmentUniqueNames)
    ? alert.equipmentUniqueNames.map(x => String(x || '').trim()).filter(Boolean).slice(0, 10)
    : [];
  const image = gearItems.length > 0
    ? { url: `${publicBase}/api/equip-strip.png?items=${encodeURIComponent(gearItems.join(','))}` }
    : undefined;

  return {
    content,
    embeds: [
      {
        title: `🔍 CHECK INSPECT — ${alert.playerName}`,
        color,
        fields: [
          { name: '🛡️ Guild / Liên minh', value: allyGuild || 'N/A', inline: true },
          { name: '⚡ Item Power', value: `${ip.toLocaleString('en-US')} IP`, inline: true },
          { name: '💰 Est. Market Value', value: estFormatted, inline: true },
          { name: '📍 Map & Vị trí', value: `${alert.zoneName || 'Unknown'}${alert.direction ? ` (**${alert.direction}**)` : ''}`, inline: false }
        ],
        image,
        footer: { text: `JS TOOL • Báo bởi ${alert.reporter || 'Scout'} • Room ${room.roomId}` },
        timestamp: new Date(alert.createdAtMs || Date.now()).toISOString()
      }
    ]
  };
}

class RoomService {
  constructor(store) {
    this.store = store;
    this.feeds = new Map();       // roomId -> Array<alert>
    this.dedup = new Map();       // `${roomId}:${playerLower}` -> { ts, estValue }
    this.webhookQueue = [];
    this.webhookBusy = false;
    this.lastDispatchInfo = '';
  }

  createRoom({ name, ownerUsername, boundGuild = '', boundAlliance = '', webhookUrl = '', minIp = 0, minEstValue = 0, ignoreSameGuild = true }) {
    let roomId;
    do {
      roomId = randomRoomId();
    } while (this.store.getRoom(roomId));
    const room = {
      roomId,
      roomSecret: randomRoomSecret(),
      name: String(name || `${ownerUsername}'s Squad`).slice(0, 48),
      ownerUsername: ownerUsername || 'owner',
      boundGuild: String(boundGuild || '').trim(),
      boundAlliance: String(boundAlliance || '').trim(),
      discordGuildId: '',
      scoutChannelId: '',
      webhookUrl: String(webhookUrl || '').trim(),
      minIp: Number(minIp) || 0,
      minEstValue: Number(minEstValue) || 0,
      pingRoleId: '',
      pingMinIp: 1500,
      ignoreSameGuild: Boolean(ignoreSameGuild),
      createdAtMs: Date.now()
    };
    this.store.setRoom(room);
    return room;
  }

  validateAccess(roomId, roomSecret, selfGuild = '', selfAlliance = '') {
    const room = this.store.getRoom(roomId);
    if (!room) {
      return { ok: false, status: 404, error: 'Không tìm thấy phòng Squad/Guild.' };
    }
    if (!roomSecret || room.roomSecret !== String(roomSecret).trim()) {
      return { ok: false, status: 403, error: 'Sai mã khóa phòng (Room Secret).' };
    }
    // 2nd layer: In-game Guild/Alliance verification if bound
    if (room.boundGuild) {
      const g = String(selfGuild || '').trim().toLowerCase();
      const expected = room.boundGuild.toLowerCase();
      if (!g || g !== expected) {
        return {
          ok: false,
          status: 403,
          code: 'GUILD_MISMATCH',
          error: `Phòng này chỉ dành cho thành viên Guild [${room.boundGuild}]. Guild hiện tại của bạn: [${selfGuild || 'Chưa vào Guild'}].`
        };
      }
    }
    if (room.boundAlliance) {
      const a = String(selfAlliance || '').trim().toLowerCase();
      if (!a || a !== room.boundAlliance.toLowerCase()) {
        return {
          ok: false,
          status: 403,
          code: 'ALLIANCE_MISMATCH',
          error: `Phòng này yêu cầu Alliance [${room.boundAlliance}].`
        };
      }
    }
    return { ok: true, room };
  }

  rotateSecret(roomId, requesterUsername, discordGuildId = '') {
    const room = this.store.getRoom(roomId);
    if (!room) return { ok: false, status: 404, error: 'Không tìm thấy phòng.' };
    const isOwner = requesterUsername && room.ownerUsername === requesterUsername;
    const isDiscordOwner = discordGuildId && room.discordGuildId === String(discordGuildId);
    if (!isOwner && !isDiscordOwner) {
      return { ok: false, status: 403, error: 'Bạn không có quyền đổi mã phòng này.' };
    }
    room.roomSecret = randomRoomSecret();
    this.store.setRoom(room);
    return { ok: true, room };
  }

  submitInspect(payload) {
    const {
      roomId,
      roomSecret,
      selfGuild = '',
      selfAlliance = '',
      playerName = '',
      guildName = '',
      allianceName = '',
      itemPower = 0,
      estValue = 0,
      zoneName = '',
      direction = '',
      reporter = '',
      equipmentUniqueNames = []
    } = payload || {};

    if (!playerName || !String(playerName).trim()) {
      return { status: 400, body: { ok: false, error: 'Thiếu tên người chơi bị inspect.' } };
    }

    const access = this.validateAccess(roomId, roomSecret, selfGuild, selfAlliance);
    if (!access.ok) {
      return { status: access.status, body: { ok: false, code: access.code, error: access.error } };
    }
    const room = access.room;

    // Filter same guild if enabled
    if (room.ignoreSameGuild && room.boundGuild && guildName &&
        guildName.trim().toLowerCase() === room.boundGuild.toLowerCase()) {
      return { status: 200, body: { ok: true, skipped: 'same_guild' } };
    }

    // Threshold filters
    if (Number(itemPower) < Number(room.minIp || 0) && Number(estValue) < Number(room.minEstValue || 0)) {
      return { status: 200, body: { ok: true, skipped: 'below_threshold' } };
    }

    const now = Date.now();
    const dedupKey = `${room.roomId}:${String(playerName).trim().toLowerCase()}`;
    const fingerprint = `${Number(itemPower) || 0}:${Number(estValue) || 0}:${String(zoneName || '').trim()}:${Array.isArray(equipmentUniqueNames) ? equipmentUniqueNames.length : 0}`;
    const prev = this.dedup.get(dedupKey);
    if (prev && now - prev.ts < DEDUP_WINDOW_MS && prev.fingerprint === fingerprint) {
      return { status: 200, body: { ok: true, skipped: 'dedup_cooldown' } };
    }
    this.dedup.set(dedupKey, { ts: now, estValue: Number(estValue) || 0, fingerprint });

    const alert = {
      id: crypto.randomUUID ? crypto.randomUUID() : crypto.randomBytes(8).toString('hex'),
      playerName: String(playerName).trim(),
      guildName: String(guildName || '').trim(),
      allianceName: String(allianceName || '').trim(),
      itemPower: Number(itemPower) || 0,
      estValue: Number(estValue) || 0,
      zoneName: String(zoneName || '').trim(),
      direction: String(direction || '').trim(),
      reporter: String(reporter || '').trim(),
      equipmentUniqueNames: Array.isArray(equipmentUniqueNames) ? equipmentUniqueNames.slice(0, 12) : [],
      createdAtMs: now
    };

    const list = this.feeds.get(room.roomId) || [];
    list.push(alert);
    // Prune expired & cap size
    const cutoff = now - FEED_TTL_MS;
    const pruned = list.filter(x => x.createdAtMs >= cutoff).slice(-FEED_MAX_PER_ROOM);
    this.feeds.set(room.roomId, pruned);

    // Dispatch to Discord (Bot channel if Guild Pro active, or Webhook fallback)
    this.enqueueDiscordDispatch(room, alert);

    return { status: 200, body: { ok: true, id: alert.id } };
  }

  getRecentInspects({ roomId, roomSecret, selfGuild = '', selfAlliance = '', since = 0 }) {
    const access = this.validateAccess(roomId, roomSecret, selfGuild, selfAlliance);
    if (!access.ok) {
      return { status: access.status, body: { ok: false, code: access.code, error: access.error } };
    }
    const now = Date.now();
    const cutoff = now - FEED_TTL_MS;
    const sinceNum = Number(since) || 0;
    const list = (this.feeds.get(access.room.roomId) || [])
      .filter(x => x.createdAtMs >= cutoff && x.createdAtMs > sinceNum);
    return { status: 200, body: { ok: true, roomId: access.room.roomId, items: list } };
  }

  enqueueDiscordDispatch(room, alert) {
    const hasBotTarget = Boolean(room.discordGuildId && room.scoutChannelId && process.env.DISCORD_BOT_TOKEN);
    const hasWebhook = Boolean(room.webhookUrl && room.webhookUrl.startsWith('https://discord.com/api/webhooks/'));
    if (!hasBotTarget && !hasWebhook) return;

    this.webhookQueue.push({ roomId: room.roomId, alert });
    if (!this.webhookBusy) {
      this.processQueue().catch(() => {});
    }
  }

  async processQueue() {
    this.webhookBusy = true;
    try {
      while (this.webhookQueue.length > 0) {
        const job = this.webhookQueue.shift();
        const room = this.store.getRoom(job.roomId);
        if (!room) continue;
        const payload = buildInspectEmbed(job.alert, room);

        // Prefer Official Bot Channel when Guild Pro subscription is active (or FREE_BOT_MODE=true)
        const guildSub = room.discordGuildId ? this.store.getGuildSub(room.discordGuildId) : null;
        const guildVipActive = process.env.FREE_BOT_MODE === 'true' ||
          (guildSub && guildSub.active && Number(guildSub.expiresAtMs || 0) > Date.now());

        let sentViaBot = false;
        const discordApiBase = (process.env.DISCORD_API_BASE || 'https://discord.com/api/v10').replace(/\/+$/, '');
        if (room.discordGuildId && room.scoutChannelId && process.env.DISCORD_BOT_TOKEN && guildVipActive) {
          try {
            let resp = await fetch(`${discordApiBase}/channels/${room.scoutChannelId}/messages`, {
              method: 'POST',
              headers: {
                'Content-Type': 'application/json',
                Authorization: `Bot ${process.env.DISCORD_BOT_TOKEN}`
              },
              body: JSON.stringify(payload),
              signal: AbortSignal.timeout(8_000)
            });
            if (resp.status === 429) {
              const retryAfter = Number(resp.headers.get('retry-after') || 2) * 1000;
              await new Promise(r => setTimeout(r, Math.min(10_000, retryAfter)));
              resp = await fetch(`${discordApiBase}/channels/${room.scoutChannelId}/messages`, {
                method: 'POST',
                headers: {
                  'Content-Type': 'application/json',
                  Authorization: `Bot ${process.env.DISCORD_BOT_TOKEN}`
                },
                body: JSON.stringify(payload),
                signal: AbortSignal.timeout(8_000)
              });
            }
            if (!resp.ok) {
              const txt = await resp.text().catch(() => '');
              this.lastDispatchInfo = `Bot HTTP ${resp.status} -> ch ${room.scoutChannelId}: ${txt.slice(0, 140)}`;
              console.warn('[DiscordBot]', this.lastDispatchInfo);
            } else {
              sentViaBot = true;
              this.lastDispatchInfo = `OK Bot -> ch ${room.scoutChannelId} (${job.alert.playerName})`;
            }
          } catch (err) {
            this.lastDispatchInfo = `Bot error: ${err.message}`;
            console.error('[DiscordBot] Dispatch error:', err.message);
          }
        } else if (room.discordGuildId && !guildVipActive) {
          this.lastDispatchInfo = `Skipped Discord: Guild ${room.discordGuildId} chua kich hoat Bot Pro`;
        }
        if (!sentViaBot && room.webhookUrl && room.webhookUrl.startsWith('https://discord.com/api/webhooks/')) {
          try {
            const resp = await fetch(room.webhookUrl, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify(payload),
              signal: AbortSignal.timeout(8_000)
            });
            if (resp.status === 429) {
              const retryAfter = Number(resp.headers.get('retry-after') || 2) * 1000;
              await new Promise(r => setTimeout(r, Math.min(10_000, retryAfter)));
            } else if (resp.ok) {
              this.lastDispatchInfo = `OK Webhook (${job.alert.playerName})`;
            }
          } catch (err) {
            console.error('[Webhook] Dispatch error:', err.message);
          }
        }
        if (this.webhookQueue.length > 0) {
          await new Promise(r => setTimeout(r, 100));
        }
      }
    } finally {
      this.webhookBusy = false;
    }
  }
}

module.exports = { RoomService, buildInspectEmbed };
