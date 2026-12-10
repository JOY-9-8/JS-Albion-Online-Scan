function getAdminHtml() {
  return `<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>JS TOOL — Admin Dashboard</title>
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
    <h1>⚔️ JS TOOL — Admin</h1>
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
      <div class="card"><div class="stat-num" id="stPending">0</div><div class="stat-label">Đơn MoMo chờ duyệt</div></div>
    </div>

    <div class="card">
      <h2>💳 Cấu hình Thanh toán MoMo &amp; Giá gói</h2>
      <div class="row" style="margin-bottom:8px">
        <input type="text" id="momoPhone" placeholder="SĐT ví MoMo nhận tiền" />
        <input type="text" id="momoName" placeholder="Tên chủ ví MoMo" />
        <input type="number" id="vip30Price" placeholder="Giá VIP 30d" style="width:120px" />
        <input type="number" id="vip90Price" placeholder="Giá VIP 90d" style="width:120px" />
        <input type="number" id="guild30Price" placeholder="Giá Bot Pro 30d" style="width:130px" />
        <button class="gold" onclick="savePaymentConfig()">💾 Lưu cấu hình MoMo</button>
      </div>
      <div style="font-size:12px;color:var(--muted)">
        Auto-Webhook URL (SePay / Casso / App đọc thông báo MoMo): <code id="webhookUrlOut" style="color:var(--green)">-</code>
      </div>
    </div>

    <div class="card">
      <h2>🧾 Đơn hàng MoMo</h2>
      <table>
        <thead><tr><th>Mã đơn</th><th>Tài khoản / Guild</th><th>Gói</th><th>Số tiền</th><th>Trạng thái</th><th>Thao tác</th></tr></thead>
        <tbody id="ordersTbody"></tbody>
      </table>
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
        <h2>👤 Quản lý Tài khoản & Thiết bị (Max 3)</h2>
        <input type="text" id="userSearch" placeholder="Tìm username..." oninput="renderUsers()" />
      </div>
      <table>
        <thead>
          <tr><th>Username</th><th>Trạng thái</th><th>Hết hạn</th><th>Thiết bị (max 3)</th><th>Thao tác</th></tr>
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
  document.getElementById('stPending').textContent = cachedData.stats.pendingOrders || 0;
  const pc = cachedData.paymentConfig || {};
  document.getElementById('momoPhone').value = pc.momoPhone || '';
  document.getElementById('momoName').value = pc.momoName || '';
  document.getElementById('vip30Price').value = pc.vip30Price || 99000;
  document.getElementById('vip90Price').value = pc.vip90Price || 249000;
  document.getElementById('guild30Price').value = pc.guild30Price || 199000;
  document.getElementById('webhookUrlOut').textContent = location.origin + '/api/payments/webhook?secret=' + (pc.webhookSecret || '');
  renderOrders();
  renderUsers();
  renderGuilds();
  renderRooms();
}

function renderOrders() {
  const tbody = document.getElementById('ordersTbody');
  tbody.innerHTML = '';
  (cachedData.orders || []).slice(0, 30).forEach(o => {
    const badge = o.status === 'paid'
      ? '<span class="badge badge-ok">ĐÃ THANH TOÁN</span>'
      : o.status === 'cancelled'
        ? '<span class="badge badge-bad">ĐÃ HỦY</span>'
        : '<span class="badge" style="background:rgba(245,158,11,.15);color:var(--gold)">CHỜ DUYỆT</span>';
    const target = o.type === 'guild' ? ('Guild: ' + o.discordGuildId) : o.username;
    const actions = o.status === 'pending'
      ? \`<button class="green" onclick="approveOrder('\${o.orderCode}')">Duyệt (+VIP)</button> <button class="red" onclick="cancelOrder('\${o.orderCode}')">Hủy</button>\`
      : (o.approvedBy || '-');
    const tr = document.createElement('tr');
    tr.innerHTML = \`<td><code>\${o.orderCode}</code></td><td><b>\${target}</b></td><td>\${o.planName}</td><td>\${Number(o.amount).toLocaleString('vi-VN')}đ</td><td>\${badge}</td><td class="row">\${actions}</td>\`;
    tbody.appendChild(tr);
  });
}

async function savePaymentConfig() {
  await api('/api/admin/payment-config', 'POST', {
    momoPhone: document.getElementById('momoPhone').value.trim(),
    momoName: document.getElementById('momoName').value.trim(),
    vip30Price: Number(document.getElementById('vip30Price').value || 99000),
    vip90Price: Number(document.getElementById('vip90Price').value || 249000),
    guild30Price: Number(document.getElementById('guild30Price').value || 199000)
  });
  alert('Đã lưu cấu hình MoMo!');
  await refreshAll();
}

async function approveOrder(orderCode) {
  await api('/api/admin/orders/approve', 'POST', { orderCode });
  await refreshAll();
}

async function cancelOrder(orderCode) {
  await api('/api/admin/orders/cancel', 'POST', { orderCode });
  await refreshAll();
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
    const chInfo = r.discordGuildId ? ('Guild: ' + r.discordGuildId + (r.scoutChannelId ? ' / Ch: ' + r.scoutChannelId : '')) : (r.webhookUrl ? 'Webhook' : '-');
    tr.innerHTML = \`<td><code>\${r.roomId}</code></td><td>\${r.name}</td><td>\${r.boundGuild || '-'}</td><td>\${chInfo}</td><td>IP≥\${r.minIp} / Silver≥\${r.minEstValue}</td>\`;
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
