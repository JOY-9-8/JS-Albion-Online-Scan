const { GLOBAL_CUSTOMER_COMMANDS, OWNER_ADMIN_COMMANDS } = require('./discord-bot');

async function main() {
  const token = (process.env.DISCORD_BOT_TOKEN || '').trim();
  const ownerGuildId = (process.env.OWNER_DISCORD_GUILD_ID || '1435595660463308863').trim();
  const guildIds = (process.env.GUILD_IDS || '1435595660463308863,712258265769050164')
    .split(',')
    .map(s => s.trim())
    .filter(Boolean);

  if (!token) {
    console.error('Missing DISCORD_BOT_TOKEN env var.');
    process.exit(1);
  }

  const appId = Buffer.from(token.split('.')[0], 'base64').toString('utf8').trim();
  for (const gid of guildIds) {
    const cmds = gid === ownerGuildId
      ? [...GLOBAL_CUSTOMER_COMMANDS, ...OWNER_ADMIN_COMMANDS]
      : GLOBAL_CUSTOMER_COMMANDS;
    const resp = await fetch(`https://discord.com/api/v10/applications/${appId}/guilds/${gid}/commands`, {
      method: 'PUT',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bot ${token}`
      },
      body: JSON.stringify(cmds)
    });
    const text = await resp.text();
    console.log(`Guild ${gid}: HTTP ${resp.status}`, resp.ok ? `OK (${cmds.length} commands)` : text);
  }
}

main().catch(err => {
  console.error(err);
  process.exit(1);
});
