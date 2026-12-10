function getAdminHtml() {
  return `<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>JS Albion Scan — Admin Dashboard</title>
  <style>
    :root { --bg: #0b1120; --card: #111827; --border: #1f2937; --text: #f3f4f6; --muted: #9ca3af; --gold: #f59e0b; --green: #10b981; --red: #ef4444; --blue: #3b82f6; }
    * { box-sizing: border-box; font-family: system-ui, -apple-system, sans-serif; }
    body { margin: 0; background: var(--bg); color: var(--text); padding: 20px; }
    .container { max-width: 1200px; margin: 0 auto; }
    h1, h2 { margin: 0 0 12px; }
    .header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20px; flex-wrap: wrap; gap: 12px; }
    .stats { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin-bottom: 20px; }
    .card { background: var(--card); border: 1px solid var(--border); border-radius: 10px; padding: 16px; margin-bottom: 16px; }
    .stat-num { font-size: 28px; font-weight: 700; color: var(--gold); }
    .stat-label { font-size: 13px; color: var(--muted); }
    input, select, button { padding: 8px 12px; border-radius: 6px; border: 1px solid var(--border); background: #0f172a; color: var(--text); font-size: 14px; }
    button { cursor: pointer; background: var(--blue); border-color: var(--blue); font-weight: 600; }
    button.gold { background: var(--gold); border-color: var(--gold); color: #111; }
    button.red { background: var(--red); border-color: var(--red); }
    button.green { background: var(--green); border-color: var(--green); color: #111; }
    table { width: 100%; border-collapse: collapse; font-size: 13px; }
    th, td { text-align: left; padding: 10px 8px; border-bottom: 1px solid var(--border); }
    th { color: var(--muted); font-weight: 600; }
    .badge { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 12px; font-weight: 600; }
    .badge-ok { background: rgba(16,185,129,.15); color: var(--green); }
    .badge-bad { background: rgba(239,68,68,.15); color: var(--red); }
    .row { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
    .hidden { display: none; }
    pre { background: #020617; padding: 10px; border-radius: 6px; overflow-x: auto; font-size: 13px; }
  </style>
</head>
<body>
<div class="container">
  <div class="header">
    <h1>⚔️ JS Albion Scan — Admin</h1>
    <div id="authBox" class="row">
      <input type="text" id="adminUser" placeholder="Tài khoản Admin..." />
      <input type="password" id="adminPass" placeholder="Mật khẩu Admin..." />
      <button onclick="loginAdmin()">Đăng nhập</button>
    </div>
    <div id="loggedBox" class="row hidden">
      <button onclick="refreshAll()">🔄 Làm mới</button>
      <button class="red" onclick="logoutAdmin()">Đăng xuất</button>
    </div>
  </div>

  <div id="dashboard" class="hidden">
    <div class="stats">
      <div class="card"><div class="stat-num" id="stUsers">0</div><div class="stat-label">Tổng tài khoản</div></div>
      <div class="card"><div class="stat-num" id="stActive">0</div><div class="stat-label">VIP đang hoạt động</div></div>
      <div class="card"><div class="stat-num" id="stOnline">0</div><div class="stat-label">Online (5 phút qua)</div></div>
      <div class="card"><div class="stat-num" id="stRooms">0</div><div class="stat-label">Phòng Squad/Guild</div></div>
      <div class="card"><div class="stat-num" id="stKeys">0</div><div class="stat-label">Key chưa dùng</div></div>
    </div>

    <div class="card">
      <h2>🎟️ Tạo Key VIP</h2>
      <div class="row">
        <label>Số ngày:</label>
        <input type="number" id="keyDays" value="30" style="width:90px" />
        <label>Số lượng:</label>
        <input type="number" id="keyCount" value="5" style="width:90px" />
        <button class="gold" onclick="genKeys()">Tạo Key</button>
      </div>
      <pre id="genKeysOut" class="hidden"></pre>
    </div>

    <div class="card">
      <div class="header" style="margin-bottom:10px">
        <h2>👤 Quản lý Tài khoản & Thiết bị (Max 2)</h2>
        <input type="text" id="userSearch" placeholder="Tìm username..." oninput="renderUsers()" />
      </div>
      <table>
        <thead>
          <tr><th>Username</th><th>Trạng thái</th><th>Hết hạn</th><th>Thiết bị (max 2)</th><th>Thao tác</th></tr>
        </thead>
        <tbody id="usersTbody"></tbody>
      </table>
    </div>

    <div class="card">
      <h2>🤖 Bot Pro cho Discord Guild</h2>
      <div class="row" style="margin-bottom:12px">
        <input type="text" id="gId" placeholder="Discord Guild ID" />
        <input type="text" id="gName" placeholder="Tên Guild" />
        <input type="number" id="gDays" value="30" style="width:90px" />
        <button class="green" onclick="addGuildVip()">Cộng ngày Bot Pro</button>
      </div>
      <table>
        <thead><tr><th>Guild ID</th><th>Tên Guild</th><th>Trạng thái</th><th>Hết hạn</th></tr></thead>
        <tbody id="guildsTbody"></tbody>
      </table>
    </div>

    <div class="card">
      <h2>🔐 Danh sách Phòng Squad/Guild</h2>
      <table>
        <thead><tr><th>Room ID</th><th>Tên</th><th>Guild khóa</th><th>Discord Channel</th><th>Filter</th></tr></thead>
        <tbody id="roomsTbody"></tbody>
      </table>
    </div>
  </div>
</div>
<script>
let adminUser = localStorage.getItem('js_admin_user') || '';
let adminPwd = localStorage.getItem('js_admin_pwd') || '';
let cachedData = null;

async function api(path, method = 'GET', body = null) {
  const opts = {
    method,
    headers: {
      'x-admin-username': adminUser,
      'x-admin-password': adminPwd,
      'Content-Type': 'application/json'
    }
  };
  if (body) opts.body = JSON.stringify(body);
  const r = await fetch(path, opts);
  const data = await r.json();
  if (!r.ok) throw new Error(data.error || ('HTTP ' + r.status));
  return data;
}

async function loginAdmin() {
  adminUser = document.getElementById('adminUser').value.trim();
  adminPwd = document.getElementById('adminPass').value;
  try {
    await refreshAll();
    localStorage.setItem('js_admin_user', adminUser);
    localStorage.setItem('js_admin_pwd', adminPwd);
    document.getElementById('authBox').classList.add('hidden');
    document.getElementById('loggedBox').classList.remove('hidden');
    document.getElementById('dashboard').classList.remove('hidden');
  } catch (e) {
    alert('Sai tài khoản/mật khẩu hoặc lỗi: ' + e.message);
  }
}

function logoutAdmin() {
  localStorage.removeItem('js_admin_user');
  localStorage.removeItem('js_admin_pwd');
  location.reload();
}

async function refreshAll() {
  cachedData = await api('/api/admin/overview');
  document.getElementById('stUsers').textContent = cachedData.stats.totalUsers;
  document.getElementById('stActive').textContent = cachedData.stats.activeVipUsers;
  document.getElementById('stOnline').textContent = cachedData.stats.onlineUsers;
  document.getElementById('stRooms').textContent = cachedData.stats.totalRooms;
  document.getElementById('stKeys').textContent = cachedData.stats.unusedKeys;
  renderUsers();
  renderGuilds();
  renderRooms();
}

function renderUsers() {
  if (!cachedData) return;
  const q = (document.getElementById('userSearch').value || '').toLowerCase();
  const tbody = document.getElementById('usersTbody');
  tbody.innerHTML = '';
  const now = Date.now();
  cachedData.users
    .filter(u => !q || u.username.toLowerCase().includes(q))
    .forEach(u => {
      const active = !u.banned && u.expiresAtMs > now;
      const badge = u.banned
        ? '<span class="badge badge-bad">BANNED</span>'
        : active
          ? '<span class="badge badge-ok">VIP OK</span>'
          : '<span class="badge badge-bad">HẾT HẠN</span>';
      const expStr = u.expiresAtMs ? new Date(u.expiresAtMs).toLocaleString('vi-VN') : '-';
      const devStr = (u.devices || []).map(d => d.deviceName + ' (' + d.platform + ')').join('<br>') || 'Chưa có';
      const tr = document.createElement('tr');
      tr.innerHTML = \`
        <td><b>\${u.username}</b></td>
        <td>\${badge}</td>
        <td>\${expStr}</td>
        <td>\${devStr}</td>
        <td class="row">
          <button class="green" onclick="extendUser('\${u.username}', 30)">+30d</button>
          <button onclick="resetDevices('\${u.username}')">Reset máy</button>
          <button class="red" onclick="toggleBan('\${u.username}', \${!u.banned})">\${u.banned ? 'Unban' : 'Ban'}</button>
        </td>\`;
      tbody.appendChild(tr);
    });
}

function renderGuilds() {
  const tbody = document.getElementById('guildsTbody');
  tbody.innerHTML = '';
  const now = Date.now();
  (cachedData.guildSubs || []).forEach(g => {
    const ok = g.active && g.expiresAtMs > now;
    const tr = document.createElement('tr');
    tr.innerHTML = \`<td>\${g.discordGuildId}</td><td>\${g.guildName}</td><td>\${ok ? '<span class="badge badge-ok">ACTIVE</span>' : '<span class="badge badge-bad">EXPIRED</span>'}</td><td>\${new Date(g.expiresAtMs).toLocaleString('vi-VN')}</td>\`;
    tbody.appendChild(tr);
  });
}

function renderRooms() {
  const tbody = document.getElementById('roomsTbody');
  tbody.innerHTML = '';
  (cachedData.rooms || []).forEach(r => {
    const tr = document.createElement('tr');
    tr.innerHTML = \`<td><code>\${r.roomId}</code></td><td>\${r.name}</td><td>\${r.boundGuild || '-'}</td><td>\${r.scoutChannelId || (r.webhookUrl ? 'Webhook' : '-')}</td><td>IP≥\${r.minIp} / Silver≥\${r.minEstValue}</td>\`;
    tbody.appendChild(tr);
  });
}

async function genKeys() {
  const days = Number(document.getElementById('keyDays').value || 30);
  const count = Number(document.getElementById('keyCount').value || 1);
  const res = await api('/api/admin/keys/generate', 'POST', { days, count });
  const out = document.getElementById('genKeysOut');
  out.textContent = res.keys.map(k => k.code).join('\\n');
  out.classList.remove('hidden');
  await refreshAll();
}

async function extendUser(username, days) {
  await api('/api/admin/users/extend', 'POST', { username, days });
  await refreshAll();
}

async function resetDevices(username) {
  if (!confirm('Xóa toàn bộ thiết bị của ' + username + '?')) return;
  await api('/api/admin/users/reset-devices', 'POST', { username });
  await refreshAll();
}

async function toggleBan(username, banned) {
  await api('/api/admin/users/ban', 'POST', { username, banned });
  await refreshAll();
}

async function addGuildVip() {
  const discordGuildId = document.getElementById('gId').value.trim();
  const guildName = document.getElementById('gName').value.trim();
  const days = Number(document.getElementById('gDays').value || 30);
  if (!discordGuildId) return alert('Nhập Discord Guild ID');
  await api('/api/admin/guilds/extend', 'POST', { discordGuildId, guildName, days });
  await refreshAll();
}

if (adminUser && adminPwd) {
  document.getElementById('adminUser').value = adminUser;
  document.getElementById('adminPass').value = adminPwd;
  loginAdmin().catch(() => {});
}
</script>
</body>
</html>`;
}

module.exports = { getAdminHtml };
