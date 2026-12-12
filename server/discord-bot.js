const crypto = require('crypto');
const DISCORD_API = 'https://discord.com/api/v10';

const GLOBAL_CUSTOMER_COMMANDS = [
  {
    name: 'setup-scout',
    description: 'Cài đặt kênh nhận Inspect Scout & tạo phòng Squad riêng cho Guild',
    default_member_permissions: '8', // Administrator
    options: [
      {
        name: 'channel',
        description: 'Kênh Discord nhận thông báo Inspect',
        type: 7, // CHANNEL
        channel_types: [0, 5], // GuildText, GuildAnnouncement
        required: true
      },
      {
        name: 'guild_name',
        description: 'Tên Guild in-game để khóa 2 lớp (BỎ TRỐNG nếu chơi Solo / không vào Guild)',
        type: 3, // STRING
        required: false
      },
      {
        name: 'ping_role',
        description: 'Role cần ping khi gặp mục tiêu IP cao (>=1500 IP)',
        type: 8, // ROLE
        required: false
      }
    ]
  },
  {
    name: 'scout-filter',
    description: 'Cài đặt ngưỡng lọc IP & Silver tối thiểu để gửi lên kênh Scout',
    default_member_permissions: '8',
    options: [
      { name: 'min_ip', description: 'IP tối thiểu (ví dụ 1200, 0 = tắt)', type: 4, required: true },
      { name: 'min_silver', description: 'Giá trị đồ tối thiểu (ví dụ 500000)', type: 4, required: false },
      { name: 'ignore_same_guild', description: 'Bỏ qua người cùng Guild (true/false)', type: 5, required: false }
    ]
  },
  {
    name: 'scout-nap',
    description: 'Quản lý danh sách NAP (Guild / Người chơi hòa bình, bỏ qua thông báo)',
    default_member_permissions: '8',
    options: [
      {
        name: 'action',
        description: 'Thao tác',
        type: 3,
        required: true,
        choices: [
          { name: 'Xem danh sách (list)', value: 'list' },
          { name: 'Thêm vào NAP (add)', value: 'add' },
          { name: 'Xóa khỏi NAP (remove)', value: 'remove' },
          { name: 'Xóa sạch NAP (clear)', value: 'clear' }
        ]
      },
      { name: 'guilds', description: 'Tên Guild NAP (cách nhau dấu phẩy)', type: 3, required: false },
      { name: 'players', description: 'Tên người chơi NAP (cách nhau dấu phẩy)', type: 3, required: false }
    ]
  },
  {
    name: 'room-info',
    description: 'Xem mã Phòng & Room Secret hiện tại của Guild (chỉ mình bạn thấy)',
    default_member_permissions: '8'
  },
  {
    name: 'room-rotate',
    description: 'Đổi mã Room Secret mới ngay lập tức để đá thành viên cũ / chống spy',
    default_member_permissions: '8'
  },
  {
    name: 'vip-status',
    description: 'Kiểm tra trạng thái gói Bot Pro của Discord Server này'
  },
  {
    name: 'getidguild',
    description: 'Lấy ID của Server Discord hiện tại để mua hoặc kích hoạt Bot Pro'
  }
];

const OWNER_ADMIN_COMMANDS = [
  {
    name: 'admin-genkey',
    description: '[OWNER] Tạo Key VIP cho khách hàng',
    default_member_permissions: '8',
    options: [
      { name: 'days', description: 'Số ngày VIP (mặc định 30)', type: 4, required: false },
      { name: 'count', description: 'Số lượng key (1-20)', type: 4, required: false }
    ]
  },
  {
    name: 'admin-guild-vip',
    description: '[OWNER] Kích hoạt hoặc gia hạn Bot Pro cho một Discord Server',
    default_member_permissions: '8',
    options: [
      { name: 'guild_id', description: 'Discord Guild ID của khách', type: 3, required: true },
      { name: 'days', description: 'Số ngày cộng thêm (ví dụ 30)', type: 4, required: true },
      { name: 'guild_name', description: 'Tên gợi nhớ', type: 3, required: false }
    ]
  }
];

class MultiTenantDiscordBot {
  constructor({ store, authService, roomService }) {
    this.store = store;
    this.authService = authService;
    this.roomService = roomService;
    this.token = (process.env.DISCORD_BOT_TOKEN || '').trim();
    this.appId = (process.env.DISCORD_APP_ID || '').trim() || this.extractAppIdFromToken(this.token);
    this.ownerGuildId = (process.env.OWNER_DISCORD_GUILD_ID || '').trim();
    this.ws = null;
    this.heartbeatTimer = null;
    this.seq = null;
    this.connected = false;
    this.botTag = '';
    this.lastError = '';
    this.lastInteraction = '';
    this.registeredGuilds = new Set();
    this.pendingGuildQueue = [];
    this.queueRunning = false;
  }

  extractAppIdFromToken(token) {
    try {
      const firstPart = String(token || '').split('.')[0];
      if (!firstPart) return '';
      const decoded = Buffer.from(firstPart, 'base64').toString('utf8').trim();
      return /^\d{15,22}$/.test(decoded) ? decoded : '';
    } catch {
      return '';
    }
  }

  getStatus() {
    return {
      configured: Boolean(this.token),
      connected: this.connected,
      botTag: this.botTag,
      ownerGuildId: this.ownerGuildId,
      registeredGuilds: Array.from(this.registeredGuilds),
      pendingQueue: this.pendingGuildQueue.length,
      lastInteraction: this.lastInteraction,
      lastError: this.lastError
    };
  }

  async start() {
    if (!this.token) {
      console.log('[DiscordBot] DISCORD_BOT_TOKEN chưa cấu hình -> Bỏ qua Gateway Bot (vẫn hỗ trợ Webhook).');
      return;
    }
    // Connect Gateway immediately; appId is extracted from token/READY and commands are queued on GUILD_CREATE
    this.connectGateway();
  }

  async apiFetch(path, options = {}, retries = 3) {
    for (let attempt = 0; attempt <= retries; attempt++) {
      const resp = await fetch(`${DISCORD_API}${path}`, {
        ...options,
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bot ${this.token}`,
          ...(options.headers || {})
        },
        signal: AbortSignal.timeout(10_000)
      });
      if (resp.status === 429 && attempt < retries) {
        const hdrRetry = Number(resp.headers.get('retry-after') || 0);
        const bodyData = await resp.json().catch(() => ({}));
        const waitSec = Math.min(30, Math.max(2, hdrRetry || Number(bodyData?.retry_after || 5)));
        console.warn(`[DiscordBot] HTTP 429 trên ${path}, tự thử lại sau ${waitSec}s...`);
        await new Promise(r => setTimeout(r, waitSec * 1000));
        continue;
      }
      if (!resp.ok) {
        const txt = await resp.text().catch(() => '');
        throw new Error(`Discord API ${path} HTTP ${resp.status}: ${txt}`);
      }
      if (resp.status === 204) return null;
      return resp.json();
    }
  }

  enqueueGuildRegistration(guildId) {
    if (!guildId || this.registeredGuilds.has(guildId)) return;
    const cmds = (this.ownerGuildId && guildId === this.ownerGuildId)
      ? [...GLOBAL_CUSTOMER_COMMANDS, ...OWNER_ADMIN_COMMANDS]
      : GLOBAL_CUSTOMER_COMMANDS;
    const hash = crypto.createHash('sha1').update(JSON.stringify(cmds)).digest('hex').slice(0, 12);
    if (this.store.getBotGuildHash(guildId) === hash) {
      this.registeredGuilds.add(guildId);
      return;
    }
    if (!this.pendingGuildQueue.includes(guildId)) {
      this.pendingGuildQueue.push(guildId);
    }
    if (!this.queueRunning) {
      this.processGuildQueue().catch(() => {});
    }
  }

  async processGuildQueue() {
    this.queueRunning = true;
    try {
      while (this.pendingGuildQueue.length > 0) {
        const gid = this.pendingGuildQueue.shift();
        try {
          await this.registerCommandsForGuild(gid);
          this.lastError = '';
        } catch (err) {
          this.lastError = `Guild ${gid}: ${err.message}`;
          console.warn(`[DiscordBot] Lỗi nạp lệnh cho Guild ${gid}:`, err.message);
          setTimeout(() => this.enqueueGuildRegistration(gid), 60_000);
        }
        await new Promise(r => setTimeout(r, 3000));
      }
    } finally {
      this.queueRunning = false;
    }
  }

  async registerCommandsForGuild(guildId) {
    if (!guildId || this.registeredGuilds.has(guildId)) return;
    if (!this.appId) {
      const me = await this.apiFetch('/users/@me');
      this.appId = me.id;
    }
    const cmds = (this.ownerGuildId && guildId === this.ownerGuildId)
      ? [...GLOBAL_CUSTOMER_COMMANDS, ...OWNER_ADMIN_COMMANDS]
      : GLOBAL_CUSTOMER_COMMANDS;
    const hash = crypto.createHash('sha1').update(JSON.stringify(cmds)).digest('hex').slice(0, 12);
    await this.apiFetch(`/applications/${this.appId}/guilds/${guildId}/commands`, {
      method: 'PUT',
      body: JSON.stringify(cmds)
    });
    this.registeredGuilds.add(guildId);
    this.store.setBotGuildHash(guildId, hash);
    console.log(`[DiscordBot] Đã nạp tức thì ${cmds.length} lệnh / cho Server ${guildId}.`);
  }

  connectGateway() {
    if (typeof WebSocket === 'undefined') {
      this.lastError = 'Missing global WebSocket';
      console.warn('[DiscordBot] Node runtime thiếu WebSocket toàn cục.');
      return;
    }
    const ws = new WebSocket('wss://gateway.discord.gg/?v=10&encoding=json');
    this.ws = ws;

    ws.addEventListener('message', async evt => {
      try {
        const msg = JSON.parse(typeof evt.data === 'string' ? evt.data : evt.data.toString());
        if (msg.s !== null && msg.s !== undefined) this.seq = msg.s;

        if (msg.op === 10) {
          // Hello -> start heartbeat & identify
          const interval = msg.d.heartbeat_interval || 41250;
          clearInterval(this.heartbeatTimer);
          this.heartbeatTimer = setInterval(() => {
            if (ws.readyState === WebSocket.OPEN) {
              ws.send(JSON.stringify({ op: 1, d: this.seq }));
            }
          }, interval);
          ws.send(JSON.stringify({
            op: 2,
            d: {
              token: this.token,
              intents: 1 << 0, // GUILDS only (slash commands don't need message content)
              properties: { os: process.platform, browser: 'js-albion-scan', device: 'js-albion-scan' },
              presence: {
                status: 'online',
                afk: false,
                activities: [{ name: 'JS Albion Scan', type: 0 }]
              }
            }
          }));
        } else if (msg.op === 0 && msg.t === 'READY') {
          this.connected = true;
          this.lastError = '';
          if (msg.d?.application?.id) this.appId = msg.d.application.id;
          const u = msg.d?.user;
          this.botTag = u ? `${u.username}#${u.discriminator || '0'}` : 'online';
          const readyGuilds = Array.isArray(msg.d?.guilds) ? msg.d.guilds : [];
          for (const g of readyGuilds) {
            if (g?.id) this.enqueueGuildRegistration(g.id);
          }
          if (this.ownerGuildId) {
            this.enqueueGuildRegistration(this.ownerGuildId);
          }
          console.log(`[DiscordBot] READY! Đã online với tên ${this.botTag} (appId=${this.appId}, guilds=${readyGuilds.length})`);
        } else if (msg.op === 0 && msg.t === 'GUILD_CREATE') {
          const gid = msg.d?.id;
          if (gid) {
            this.enqueueGuildRegistration(gid);
          }
        } else if (msg.op === 0 && msg.t === 'INTERACTION_CREATE') {
          this.lastInteraction = `${new Date().toISOString()} cmd=${msg.d?.data?.name || msg.d?.type}`;
          this.handleInteraction(msg.d).catch(err => {
            this.lastError = `Interaction ${msg.d?.data?.name || ''}: ${err.message}`;
            console.error('[DiscordBot] Interaction error:', err.message);
          });
        }
      } catch (err) {
        this.lastError = err.message;
        console.error('[DiscordBot] Gateway message error:', err.message);
      }
    });

    ws.addEventListener('error', err => {
      this.lastError = err?.message || 'WebSocket error';
      console.error('[DiscordBot] WebSocket error:', this.lastError);
    });

    ws.addEventListener('close', evt => {
      this.connected = false;
      this.lastError = `Gateway closed (${evt.code}${evt.reason ? ': ' + evt.reason : ''})`;
      console.warn('[DiscordBot]', this.lastError);
      clearInterval(this.heartbeatTimer);
      setTimeout(() => this.connectGateway(), 5000);
    });
  }

  async replyInteraction(interaction, content, ephemeral = true) {
    await this.apiFetch(`/interactions/${interaction.id}/${interaction.token}/callback`, {
      method: 'POST',
      body: JSON.stringify({
        type: 4,
        data: {
          content,
          flags: ephemeral ? 64 : 0
        }
      })
    }, 0);
  }

  getOption(interaction, name) {
    const opts = interaction.data?.options || [];
    return opts.find(o => o.name === name)?.value;
  }

  async handleInteraction(interaction) {
    const reply = await this.buildInteractionReply(interaction);
    if (!reply) return;
    await this.replyInteraction(interaction, reply.content, reply.ephemeral);
  }

  async buildInteractionReply(interaction) {
    if (!interaction || interaction.type !== 2) return null;
    const cmd = interaction.data?.name;
    const guildId = interaction.guild_id;

    if (cmd === 'setup-scout') {
      if (!guildId) return { content: 'Lệnh này chỉ dùng trong Discord Server.', ephemeral: true };
      const channelId = this.getOption(interaction, 'channel');
      const guildName = String(this.getOption(interaction, 'guild_name') || '').trim();
      const pingRoleId = String(this.getOption(interaction, 'ping_role') || '').trim();

      let room = this.store.findRoomByDiscordGuild(guildId);
      if (!room) {
        room = this.roomService.createRoom({
          name: guildName ? `Guild ${guildName}` : `Discord ${guildId}`,
          ownerUsername: interaction.member?.user?.username || 'discord-admin',
          boundGuild: guildName
        });
      }
      room.discordGuildId = guildId;
      room.scoutChannelId = channelId;
      if (guildName) room.boundGuild = guildName;
      if (pingRoleId) room.pingRoleId = pingRoleId;
      this.store.setRoom(room);

      const sub = this.store.getGuildSub(guildId);
      const vipActive = process.env.FREE_BOT_MODE === 'true' ||
        (sub && sub.active && Number(sub.expiresAtMs || 0) > Date.now());
      const vipNote = vipActive
        ? '✅ Gói Bot Pro đang hoạt động.'
        : '⚠️ Server này chưa kích hoạt gói **Bot Pro** (liên hệ Admin để kích hoạt, hoặc dùng Webhook miễn phí trong Tool).';

      return {
        content:
          `✅ **Đã cài đặt kênh Scout:** <#${channelId}>\n` +
          `🔐 **Room ID:** \`${room.roomId}\`\n` +
          `🔑 **Room Secret:** \`${room.roomSecret}\`\n` +
          `🏰 **Khóa Guild in-game:** ${room.boundGuild ? `\`${room.boundGuild}\`` : '_Không khóa_'}\n\n` +
          `👉 Thành viên nhập **Room ID + Room Secret** vào Settings của Tool để đồng bộ Inspect!\n${vipNote}`,
        ephemeral: true
      };
    }

    if (cmd === 'scout-filter') {
      const room = this.store.findRoomByDiscordGuild(guildId);
      if (!room) return { content: 'Chưa chạy `/setup-scout`.', ephemeral: true };
      room.minIp = Number(this.getOption(interaction, 'min_ip') ?? room.minIp) || 0;
      const minSilver = this.getOption(interaction, 'min_silver');
      if (minSilver !== undefined) room.minEstValue = Number(minSilver) || 0;
      const ignoreSame = this.getOption(interaction, 'ignore_same_guild');
      if (ignoreSame !== undefined) room.ignoreSameGuild = Boolean(ignoreSame);
      this.store.setRoom(room);
      return {
        content: `✅ Đã cập nhật bộ lọc: Min IP = **${room.minIp}**, Min Silver = **${room.minEstValue.toLocaleString()}**, Bỏ qua cùng Guild = **${room.ignoreSameGuild ? 'BẬT' : 'TẮT'}**.`,
        ephemeral: true
      };
    }

    if (cmd === 'scout-nap') {
      const room = this.store.findRoomByDiscordGuild(guildId);
      if (!room) return { content: 'Chưa chạy `/setup-scout`.', ephemeral: true };
      const action = String(this.getOption(interaction, 'action') || 'list');
      const guilds = String(this.getOption(interaction, 'guilds') || '');
      const players = String(this.getOption(interaction, 'players') || '');
      const res = this.roomService.manageNap(room, { action, players, guilds });
      return {
        content:
          `🕊️ **Danh sách NAP (Room ${room.roomId})**\n` +
          `🏰 **Guilds:** ${res.napGuilds.length ? res.napGuilds.map(g => `\`${g}\``).join(', ') : '_Trống_'}\n` +
          `👤 **Players:** ${res.napPlayers.length ? res.napPlayers.map(p => `\`${p}\``).join(', ') : '_Trống_'}`,
        ephemeral: true
      };
    }

    if (cmd === 'room-info') {
      const room = this.store.findRoomByDiscordGuild(guildId);
      if (!room) return { content: 'Chưa cài đặt `/setup-scout`.', ephemeral: true };
      return {
        content: `🔐 **Room ID:** \`${room.roomId}\`\n🔑 **Room Secret:** \`${room.roomSecret}\`\n🏰 **Guild khóa:** ${room.boundGuild || '_Không_'}\n📢 **Kênh:** <#${room.scoutChannelId}>`,
        ephemeral: true
      };
    }

    if (cmd === 'room-rotate') {
      const room = this.store.findRoomByDiscordGuild(guildId);
      if (!room) return { content: 'Chưa cài đặt `/setup-scout`.', ephemeral: true };
      const res = this.roomService.rotateSecret(room.roomId, null, guildId);
      if (!res.ok) return { content: `❌ ${res.error}`, ephemeral: true };
      return {
        content: `🔄 Đã đổi mã mới! Mã cũ đã bị vô hiệu hóa.\n🔑 **Room Secret mới:** \`${res.room.roomSecret}\``,
        ephemeral: true
      };
    }

    if (cmd === 'vip-status') {
      const sub = this.store.getGuildSub(guildId);
      if (process.env.FREE_BOT_MODE === 'true') {
        return { content: '✅ Bot Pro đang ở chế độ mở rộng miễn phí.', ephemeral: true };
      }
      if (!sub || !sub.active || Number(sub.expiresAtMs || 0) <= Date.now()) {
        return { content: `❌ Server này (\`${guildId}\`) chưa có gói Bot Pro hoặc đã hết hạn.`, ephemeral: true };
      }
      const days = Math.max(1, Math.ceil((sub.expiresAtMs - Date.now()) / 86400_000));
      return { content: `✅ Bot Pro (\`${guildId}\`) còn **${days} ngày** (Hết hạn: <t:${Math.floor(sub.expiresAtMs / 1000)}:R>).`, ephemeral: true };
    }

    if (cmd === 'getidguild') {
      if (!guildId) return { content: 'Lệnh này chỉ dùng bên trong một Server Discord.', ephemeral: true };
      return {
        content: `🆔 **Discord Server ID của bạn:** \`${guildId}\`\n👉 Copy mã này dán vào mục **Bot Pro Guild** trên trang Web để thanh toán hoặc kích hoạt!`,
        ephemeral: true
      };
    }

    // --- Owner-only commands ---
    if (cmd === 'admin-genkey') {
      if (guildId !== this.ownerGuildId) return { content: 'Không có quyền.', ephemeral: true };
      const days = Number(this.getOption(interaction, 'days') || 30);
      const count = Number(this.getOption(interaction, 'count') || 1);
      const keys = this.authService.generateKeys({ count, days, createdBy: `discord:${interaction.member?.user?.username || 'owner'}` });
      return {
        content: `🎟️ **Đã tạo ${keys.length} Key (${days} ngày):**\n` + keys.map(k => `\`${k.code}\``).join('\n'),
        ephemeral: true
      };
    }

    if (cmd === 'admin-guild-vip') {
      if (guildId !== this.ownerGuildId) return { content: 'Không có quyền.', ephemeral: true };
      const targetGuild = String(this.getOption(interaction, 'guild_id') || '').trim();
      const days = Number(this.getOption(interaction, 'days') || 30);
      const gName = String(this.getOption(interaction, 'guild_name') || targetGuild).trim();
      const existing = this.store.getGuildSub(targetGuild);
      const base = Math.max(Date.now(), Number(existing?.expiresAtMs || 0));
      const sub = {
        discordGuildId: targetGuild,
        guildName: gName,
        active: true,
        expiresAtMs: base + days * 86400_000,
        createdAtMs: existing?.createdAtMs || Date.now()
      };
      this.store.setGuildSub(sub);
      return {
        content: `✅ Đã cộng **+${days} ngày Bot Pro** cho Guild \`${targetGuild}\` (${gName}).`,
        ephemeral: true
      };
    }
    return null;
  }
}

module.exports = { MultiTenantDiscordBot, GLOBAL_CUSTOMER_COMMANDS, OWNER_ADMIN_COMMANDS };
