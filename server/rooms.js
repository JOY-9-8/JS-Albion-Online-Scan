const crypto = require('crypto');

const FEED_TTL_MS = 15 * 60 * 1000;
const FEED_MAX_PER_ROOM = 100;
const DEDUP_WINDOW_MS = 60 * 1000;

function randomRoomId() {
  return 'RM-' + crypto.randomBytes(3).toString('hex').toUpperCase();
}

function randomRoomSecret() {
  return crypto.randomBytes(12).toString('base64url');
}

function buildInspectEmbed(alert, room) {
  const eventType = String(alert.eventType || 'inspect').toLowerCase();
  const est = Number(alert.estValue || 0);
  const estFormatted = `${est.toLocaleString('en-US')} Silver`;

  const allyGuild = [alert.allianceName ? `[${alert.allianceName}]` : '', alert.guildName || 'No Guild']
    .filter(Boolean)
    .join(' ');

  const ip = Number(alert.itemPower || 0);
  const publicBase = (process.env.PUBLIC_BASE_URL || 'https://js-albion-online-scan-5vpc.onrender.com').replace(/\/+$/, '');
  const gearItems = Array.isArray(alert.equipmentUniqueNames)
    ? alert.equipmentUniqueNames.map(x => String(x || '').trim()).filter(Boolean).slice(0, 10)
    : [];
  const image = gearItems.length > 0
    ? { url: `${publicBase}/api/equip-strip.png?items=${encodeURIComponent(gearItems.join(','))}` }
    : undefined;

  if (eventType === 'scout_died') {
    return {
      content: room.pingRoleId ? `<@&${room.pingRoleId}> ⚠️ Scout bị hạ gục!` : undefined,
      embeds: [
        {
          title: `💀 SCOUT ĐÃ CHẾT — ${alert.reporter || alert.playerName}`,
          color: 0xdc2626,
          fields: [
            { name: '🗡️ Người hạ (Killer)', value: alert.killerName || 'Unknown', inline: true },
            { name: '📍 Map & Vị trí chết', value: `${alert.zoneName || 'Unknown'}${alert.direction ? ` (**${alert.direction}**)` : ''}`, inline: true },
            { name: '🏰 Guild / Liên minh', value: allyGuild || 'N/A', inline: true }
          ],
          footer: { text: `JS TOOL • Room ${room.roomId}` },
          timestamp: new Date(alert.createdAtMs || Date.now()).toISOString()
        }
      ]
    };
  }

  if (eventType === 'join' || eventType === 'out') {
    const isJoin = eventType === 'join';
    const dirStr = String(alert.direction || '');
    const isMoveIn = !isJoin && dirStr.startsWith('Vào trong');
    const isOutRange = !isJoin && dirStr.startsWith('Khuất tầm');
    const title = isJoin
      ? `🟢 ĐỊCH JOIN MAP — ${alert.playerName}`
      : isMoveIn
        ? `➡️ ĐỊCH VÀO TRONG MAP — ${alert.playerName}`
        : isOutRange
          ? `👁️ KHUẤT TẦM NHÌN — ${alert.playerName}`
          : `🚪 ĐỊCH OUT MAP — ${alert.playerName}`;
    const evColor = isJoin ? 0x10b981 : isMoveIn ? 0x3b82f6 : isOutRange ? 0x64748b : 0xf97316;
    return {
      embeds: [
        {
          title,
          color: evColor,
          fields: [
            { name: '🛡️ Guild / Liên minh', value: allyGuild || 'N/A', inline: true },
            { name: '⚡ Item Power', value: ip > 0 ? `${ip.toLocaleString('en-US')} IP` : 'N/A', inline: true },
            ...(est > 0 ? [{ name: '💰 Est. Market Value', value: estFormatted, inline: true }] : []),
            { name: '📍 Map & Vị trí', value: `${alert.zoneName || 'Unknown'}${alert.direction ? ` (**${alert.direction}**)` : ''}`, inline: false }
          ],
          image,
          footer: { text: `JS TOOL • Báo bởi ${alert.reporter || 'Scout'} • Room ${room.roomId}` },
          timestamp: new Date(alert.createdAtMs || Date.now()).toISOString()
        }
      ]
    };
  }

  const color = ip >= 1500 ? 0xef4444 : ip >= 1300 ? 0xf59e0b : 0x3b82f6;
  const content = (room.pingRoleId && ip >= Number(room.pingMinIp || 1500))
    ? `<@&${room.pingRoleId}> Phát hiện mục tiêu IP cao!`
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
    this.discordLiveMsgs = new Map(); // `${roomId}:${playerLower}` -> { messageId, channelId, alert, updatedAtMs }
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
      napPlayers: [],
      napGuilds: [],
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

  manageNap(room, { action = 'list', players = '', guilds = '' }) {
    if (!Array.isArray(room.napPlayers)) room.napPlayers = [];
    if (!Array.isArray(room.napGuilds)) room.napGuilds = [];
    const parseList = (raw) => String(raw || '').split(/[,;\n]+/).map(s => s.trim()).filter(Boolean);
    const pList = Array.isArray(players) ? players.map(s => String(s).trim()).filter(Boolean) : parseList(players);
    const gList = Array.isArray(guilds) ? guilds.map(s => String(s).trim()).filter(Boolean) : parseList(guilds);

    if (action === 'set') {
      room.napPlayers = [...new Set(pList)];
      room.napGuilds = [...new Set(gList)];
    } else if (action === 'add') {
      const pSet = new Set(room.napPlayers.map(x => x.toLowerCase()));
      for (const p of pList) if (!pSet.has(p.toLowerCase())) { room.napPlayers.push(p); pSet.add(p.toLowerCase()); }
      const gSet = new Set(room.napGuilds.map(x => x.toLowerCase()));
      for (const g of gList) if (!gSet.has(g.toLowerCase())) { room.napGuilds.push(g); gSet.add(g.toLowerCase()); }
    } else if (action === 'remove') {
      const pRm = new Set(pList.map(x => x.toLowerCase()));
      const gRm = new Set(gList.map(x => x.toLowerCase()));
      room.napPlayers = room.napPlayers.filter(x => !pRm.has(x.toLowerCase()));
      room.napGuilds = room.napGuilds.filter(x => !gRm.has(x.toLowerCase()));
    } else if (action === 'clear') {
      room.napPlayers = [];
      room.napGuilds = [];
    }
    this.store.setRoom(room);
    return { napPlayers: room.napPlayers, napGuilds: room.napGuilds };
  }

  isNapIgnored(room, playerName, guildName) {
    const pLow = String(playerName || '').trim().toLowerCase();
    const gLow = String(guildName || '').trim().toLowerCase();
    if (pLow && Array.isArray(room.napPlayers) && room.napPlayers.some(x => x.toLowerCase() === pLow)) return true;
    if (gLow && Array.isArray(room.napGuilds) && room.napGuilds.some(x => x.toLowerCase() === gLow)) return true;
    return false;
  }

  submitInspect(payload) {
    const {
      roomId,
      roomSecret,
      selfGuild = '',
      selfAlliance = '',
      eventType = 'inspect',
      killerName = '',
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

    const evType = String(eventType || 'inspect').trim().toLowerCase();
    if (!playerName || !String(playerName).trim()) {
      return { status: 400, body: { ok: false, error: 'Thiếu tên người chơi bị inspect.' } };
    }

    const access = this.validateAccess(roomId, roomSecret, selfGuild, selfAlliance);
    if (!access.ok) {
      return { status: access.status, body: { ok: false, code: access.code, error: access.error } };
    }
    const room = access.room;

    if (evType !== 'scout_died') {
      // Filter NAP peaceful players/guilds
      if (this.isNapIgnored(room, playerName, guildName)) {
        return { status: 200, body: { ok: true, skipped: 'nap_ignored' } };
      }

      // Filter same guild if enabled
      if (room.ignoreSameGuild && room.boundGuild && guildName &&
          guildName.trim().toLowerCase() === room.boundGuild.toLowerCase()) {
        return { status: 200, body: { ok: true, skipped: 'same_guild' } };
      }

      // Threshold filters (apply to inspect; join/out don't carry IP/Est until inspected)
      if (evType === 'inspect' && Number(itemPower) < Number(room.minIp || 0) && Number(estValue) < Number(room.minEstValue || 0)) {
        return { status: 200, body: { ok: true, skipped: 'below_threshold' } };
      }
    }

    const now = Date.now();
    const dedupKey = `${room.roomId}:${evType}:${String(playerName).trim().toLowerCase()}`;
    const fingerprint = evType === 'scout_died'
      ? `${String(killerName || '').trim().toLowerCase()}:${String(zoneName || '').trim().toLowerCase()}`
      : (evType === 'join' || evType === 'out')
        ? `${String(reporter || '').trim().toLowerCase()}:${String(direction || '').split('·')[0].trim().toLowerCase()}:${String(zoneName || '').trim().toLowerCase()}`
        : `${Number(itemPower) || 0}:${String(zoneName || '').trim().toLowerCase()}`;
    const windowMs = evType === 'scout_died' ? 10_000 : (evType === 'join' || evType === 'out') ? 4_000 : DEDUP_WINDOW_MS;
    const prev = this.dedup.get(dedupKey);
    if (prev && now - prev.ts < windowMs && prev.fingerprint === fingerprint) {
      return { status: 200, body: { ok: true, skipped: 'dedup_cooldown' } };
    }
    this.dedup.set(dedupKey, { ts: now, estValue: Number(estValue) || 0, fingerprint });

    const alert = {
      id: crypto.randomUUID ? crypto.randomUUID() : crypto.randomBytes(8).toString('hex'),
      eventType: evType,
      killerName: String(killerName || '').trim(),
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
    return {
      status: 200,
      body: {
        ok: true,
        roomId: access.room.roomId,
        napPlayers: access.room.napPlayers || [],
        napGuilds: access.room.napGuilds || [],
        items: list
      }
    };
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

  mergeLiveAlert(prev, next) {
    if (!prev) return next;
    const prevEq = Array.isArray(prev.equipmentUniqueNames) ? prev.equipmentUniqueNames : [];
    const nextEq = Array.isArray(next.equipmentUniqueNames) ? next.equipmentUniqueNames : [];
    const bestEq = nextEq.length >= prevEq.length && nextEq.length > 0 ? nextEq : prevEq;
    return {
      ...prev,
      ...next,
      guildName: next.guildName || prev.guildName,
      allianceName: next.allianceName || prev.allianceName,
      itemPower: Number(next.itemPower || 0) > 0 ? Number(next.itemPower) : Number(prev.itemPower || 0),
      estValue: Number(next.estValue || 0) > 0 ? Number(next.estValue) : Number(prev.estValue || 0),
      zoneName: next.zoneName || prev.zoneName,
      direction: next.direction || prev.direction,
      reporter: next.reporter || prev.reporter,
      equipmentUniqueNames: bestEq
    };
  }

  async processQueue() {
    this.webhookBusy = true;
    try {
      while (this.webhookQueue.length > 0) {
        const job = this.webhookQueue.shift();
        const room = this.store.getRoom(job.roomId);
        if (!room) continue;

        // Prefer Official Bot Channel when Guild Pro subscription is active (or FREE_BOT_MODE=true)
        const guildSub = room.discordGuildId ? this.store.getGuildSub(room.discordGuildId) : null;
        const guildVipActive = process.env.FREE_BOT_MODE === 'true' ||
          (guildSub && guildSub.active && Number(guildSub.expiresAtMs || 0) > Date.now());

        const now = Date.now();
        for (const [k, v] of this.discordLiveMsgs.entries()) {
          if (now - v.updatedAtMs > 300_000) this.discordLiveMsgs.delete(k);
        }

        const isLiveTrackable = job.alert.eventType !== 'scout_died';
        const liveKey = `${room.roomId}:${String(job.alert.playerName || '').trim().toLowerCase()}`;
        const existingLive = isLiveTrackable ? this.discordLiveMsgs.get(liveKey) : null;
        const canPatch = Boolean(
          existingLive &&
          existingLive.channelId === room.scoutChannelId &&
          (now - existingLive.updatedAtMs) < 180_000
        );

        const mergedAlert = canPatch ? this.mergeLiveAlert(existingLive.alert, job.alert) : job.alert;
        const payload = buildInspectEmbed(mergedAlert, room);

        let sentViaBot = false;
        const discordApiBase = (process.env.DISCORD_API_BASE || 'https://discord.com/api/v10').replace(/\/+$/, '');
        if (room.discordGuildId && room.scoutChannelId && process.env.DISCORD_BOT_TOKEN && guildVipActive) {
          try {
            let patchedOk = false;
            if (canPatch) {
              let patchResp = await fetch(`${discordApiBase}/channels/${room.scoutChannelId}/messages/${existingLive.messageId}`, {
                method: 'PATCH',
                headers: {
                  'Content-Type': 'application/json',
                  Authorization: `Bot ${process.env.DISCORD_BOT_TOKEN}`
                },
                body: JSON.stringify(payload),
                signal: AbortSignal.timeout(8_000)
              });
              if (patchResp.status === 429) {
                const retryAfter = Number(patchResp.headers.get('retry-after') || 2) * 1000;
                await new Promise(r => setTimeout(r, Math.min(10_000, retryAfter)));
                patchResp = await fetch(`${discordApiBase}/channels/${room.scoutChannelId}/messages/${existingLive.messageId}`, {
                  method: 'PATCH',
                  headers: {
                    'Content-Type': 'application/json',
                    Authorization: `Bot ${process.env.DISCORD_BOT_TOKEN}`
                  },
                  body: JSON.stringify(payload),
                  signal: AbortSignal.timeout(8_000)
                });
              }
              if (patchResp.ok) {
                patchedOk = true;
                sentViaBot = true;
                existingLive.alert = mergedAlert;
                existingLive.updatedAtMs = Date.now();
                this.lastDispatchInfo = `OK Bot PATCH -> ch ${room.scoutChannelId} (${mergedAlert.playerName})`;
              } else if (patchResp.status === 404) {
                this.discordLiveMsgs.delete(liveKey);
              }
            }

            if (!patchedOk) {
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
                const msgData = await resp.json().catch(() => null);
                if (isLiveTrackable && msgData?.id) {
                  this.discordLiveMsgs.set(liveKey, {
                    messageId: msgData.id,
                    channelId: room.scoutChannelId,
                    alert: mergedAlert,
                    updatedAtMs: Date.now()
                  });
                }
                this.lastDispatchInfo = `OK Bot -> ch ${room.scoutChannelId} (${mergedAlert.playerName})`;
              }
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
