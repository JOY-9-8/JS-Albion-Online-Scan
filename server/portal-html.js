function getPortalHtml() {
  return `<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>JS Albion Online Scan — VIP Portal</title>
  <style>
    :root { --bg:#090d16; --card:#111827; --border:#1f2937; --text:#f8fafc; --muted:#94a3b8; --gold:#d4af37; --gold2:#f3d77d; --green:#10b981; --red:#ef4444; --blue:#2563eb; }
    * { box-sizing:border-box; font-family: system-ui, -apple-system, Segoe UI, sans-serif; }
    body { margin:0; background:radial-gradient(circle at top, #172036 0%, var(--bg) 60%); color:var(--text); min-height:100vh; padding:24px 16px; }
    .wrap { max-width:520px; margin:0 auto; }
    .top { display:flex; justify-content:space-between; align-items:center; margin-bottom:18px; }
    .brand { font-size:20px; font-weight:800; color:var(--gold2); letter-spacing:.3px; }
    .card { background:var(--card); border:1px solid var(--border); border-radius:14px; padding:20px; margin-bottom:14px; box-shadow:0 12px 30px rgba(0,0,0,.35); }
    .tabs { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-bottom:16px; }
    .tab { padding:10px; border-radius:8px; border:1px solid var(--border); background:#0f172a; color:var(--muted); font-weight:700; cursor:pointer; text-align:center; }
    .tab.active { background:var(--gold); color:#090d16; border-color:var(--gold); }
    label { display:block; font-size:12px; color:var(--muted); margin:10px 0 4px; }
    input, select { width:100%; padding:10px 12px; border-radius:8px; border:1px solid #334155; background:#0f172a; color:var(--text); font-size:14px; }
    button { width:100%; padding:11px; border-radius:8px; border:0; font-weight:700; font-size:14px; cursor:pointer; margin-top:14px; }
    .btn-gold { background:var(--gold); color:#090d16; }
    .btn-blue { background:var(--blue); color:#fff; }
    .btn-red { background:#991b1b; color:#fff; width:auto; padding:6px 10px; margin:0; font-size:12px; }
    .btn-outline { background:#1e293b; color:var(--text); border:1px solid #334155; margin-top:8px; }
    .msg { margin-top:12px; font-size:13px; padding:10px; border-radius:8px; display:none; }
    .msg.ok { display:block; background:rgba(16,185,129,.15); color:var(--green); border:1px solid rgba(16,185,129,.35); }
    .msg.err { display:block; background:rgba(239,68,68,.15); color:var(--red); border:1px solid rgba(239,68,68,.35); }
    .hidden { display:none; }
    .dev-row { display:flex; justify-content:space-between; align-items:center; padding:8px 10px; background:#0f172a; border:1px solid var(--border); border-radius:8px; margin-top:8px; font-size:13px; }
    .dl-grid { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-top:10px; }
    .dl-btn { display:block; text-align:center; padding:10px; border-radius:8px; background:#0f172a; border:1px solid #334155; color:var(--gold2); text-decoration:none; font-weight:700; font-size:13px; }
    .dl-btn:hover { border-color:var(--gold); }
    .badge { display:inline-block; padding:3px 10px; border-radius:999px; font-size:12px; font-weight:700; }
    .badge-ok { background:rgba(16,185,129,.15); color:var(--green); }
    .badge-bad { background:rgba(239,68,68,.15); color:var(--red); }
  </style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div class="brand">⚔️ JS Albion Scan</div>
    <select id="langSel" style="width:auto;padding:6px 10px;font-size:12px" onchange="setLang(this.value)">
      <option value="vi">Tiếng Việt</option>
      <option value="en">English</option>
      <option value="zh">中文</option>
    </select>
  </div>

  <!-- Auth Card -->
  <div id="authCard" class="card">
    <div class="tabs">
      <div id="tabReg" class="tab active" onclick="switchMode('register')" data-i18n="tab_reg">Đăng ký tài khoản</div>
      <div id="tabLog" class="tab" onclick="switchMode('login')" data-i18n="tab_log">Đăng nhập</div>
    </div>

    <label data-i18n="lbl_user">Tên đăng nhập (3-32 ký tự)</label>
    <input id="inpUser" type="text" placeholder="player123" autocomplete="username" />

    <label data-i18n="lbl_pass">Mật khẩu (tối thiểu 6 ký tự)</label>
    <input id="inpPass" type="password" placeholder="••••••" autocomplete="current-password" />

    <div id="passConfirmWrap">
      <label data-i18n="lbl_pass2">Nhập lại mật khẩu</label>
      <input id="inpPass2" type="password" placeholder="••••••" autocomplete="new-password" />
    </div>

    <button id="btnSubmit" class="btn-gold" onclick="submitAuth()">Tạo tài khoản</button>
    <div id="authMsg" class="msg"></div>
  </div>

  <!-- Account Dashboard Card -->
  <div id="accountCard" class="card hidden">
    <div style="display:flex;justify-content:space-between;align-items:center">
      <div>
        <div style="font-size:12px;color:var(--muted)" data-i18n="acc_title">Tài khoản</div>
        <div id="accUser" style="font-size:18px;font-weight:800;color:var(--gold2)">-</div>
      </div>
      <span id="accBadge" class="badge badge-bad">-</span>
    </div>
    <div id="accExp" style="font-size:13px;color:var(--muted);margin-top:6px"></div>

    <hr style="border:0;border-top:1px solid var(--border);margin:14px 0" />

    <label data-i18n="lbl_key">Kích hoạt / Gia hạn bằng Key VIP</label>
    <input id="inpKey" type="text" placeholder="JS-30D-XXXX-XXXX-XXXX" />
    <button class="btn-gold" onclick="redeemKey()" data-i18n="btn_redeem">Nạp Key VIP</button>
    <div id="keyMsg" class="msg"></div>

    <hr style="border:0;border-top:1px solid var(--border);margin:14px 0" />

    <div style="font-size:13px;font-weight:700" data-i18n="dev_title">Thiết bị đang sử dụng (tối đa 2 máy)</div>
    <div id="devList"></div>

    <button class="btn-outline" onclick="logoutPortal()" data-i18n="btn_logout">Đăng xuất</button>
  </div>

  <!-- Downloads Card -->
  <div class="card">
    <div style="font-size:14px;font-weight:700;color:var(--gold2)" data-i18n="dl_title">📦 Tải ứng dụng chính thức</div>
    <div style="font-size:12px;color:var(--muted);margin-top:4px" data-i18n="dl_sub">Dùng chung 1 tài khoản cho PC &amp; Điện thoại (tối đa 2 thiết bị).</div>
    <div class="dl-grid">
      <a class="dl-btn" href="/api/app-update/download?asset=JS-Albion-PC-Scanner.exe">💻 Windows PC (.exe)</a>
      <a class="dl-btn" href="/api/app-update/download?asset=JS-Albion-Online-Scan.apk">🤖 Android (.apk)</a>
    </div>
  </div>
</div>

<script>
const I18N = {
  vi: {
    tab_reg: 'Đăng ký tài khoản', tab_log: 'Đăng nhập',
    lbl_user: 'Tên đăng nhập (3-32 ký tự)', lbl_pass: 'Mật khẩu (tối thiểu 6 ký tự)', lbl_pass2: 'Nhập lại mật khẩu',
    btn_reg: 'Tạo tài khoản', btn_log: 'Đăng nhập',
    acc_title: 'Tài khoản', lbl_key: 'Kích hoạt / Gia hạn bằng Key VIP', btn_redeem: 'Nạp Key VIP',
    dev_title: 'Thiết bị đang sử dụng (tối đa 2 máy)', btn_logout: 'Đăng xuất',
    dl_title: '📦 Tải ứng dụng chính thức', dl_sub: 'Dùng chung 1 tài khoản cho PC & Điện thoại (tối đa 2 thiết bị).',
    pass_mismatch: 'Mật khẩu nhập lại không khớp.', no_dev: 'Chưa gắn thiết bị nào (còn trống 2/2).',
    unlink: 'Gỡ máy'
  },
  en: {
    tab_reg: 'Create Account', tab_log: 'Sign In',
    lbl_user: 'Username (3-32 chars)', lbl_pass: 'Password (min 6 chars)', lbl_pass2: 'Confirm Password',
    btn_reg: 'Register Account', btn_log: 'Sign In',
    acc_title: 'Account', lbl_key: 'Activate / Extend with VIP Key', btn_redeem: 'Redeem VIP Key',
    dev_title: 'Linked Devices (Max 2)', btn_logout: 'Sign Out',
    dl_title: '📦 Official Downloads', dl_sub: 'Share 1 account across PC & Mobile (up to 2 devices).',
    pass_mismatch: 'Passwords do not match.', no_dev: 'No devices linked yet (2/2 slots free).',
    unlink: 'Unlink'
  },
  zh: {
    tab_reg: '注册账号', tab_log: '登录',
    lbl_user: '用户名 (3-32位字符)', lbl_pass: '密码 (至少6位)', lbl_pass2: '确认密码',
    btn_reg: '注册账号', btn_log: '登录',
    acc_title: '账号', lbl_key: '使用 VIP 激活码激活/续费', btn_redeem: '兑换 VIP 激活码',
    dev_title: '已绑定设备 (最多2台)', btn_logout: '退出登录',
    dl_title: '📦 官方下载', dl_sub: 'PC 与手机共用同一账号（最多支持2台设备）。',
    pass_mismatch: '两次输入的密码不一致。', no_dev: '暂未绑定设备（剩余 2/2 名额）。',
    unlink: '解绑'
  }
};

let lang = localStorage.getItem('js_portal_lang') || 'vi';
let mode = 'register';
let token = localStorage.getItem('js_portal_token') || '';

function setLang(l) {
  lang = l;
  localStorage.setItem('js_portal_lang', l);
  document.getElementById('langSel').value = l;
  const d = I18N[l] || I18N.vi;
  document.querySelectorAll('[data-i18n]').forEach(el => {
    const k = el.getAttribute('data-i18n');
    if (d[k]) el.textContent = d[k];
  });
  document.getElementById('btnSubmit').textContent = mode === 'register' ? d.btn_reg : d.btn_log;
}

function switchMode(m) {
  mode = m;
  document.getElementById('tabReg').classList.toggle('active', m === 'register');
  document.getElementById('tabLog').classList.toggle('active', m === 'login');
  document.getElementById('passConfirmWrap').classList.toggle('hidden', m !== 'register');
  const d = I18N[lang] || I18N.vi;
  document.getElementById('btnSubmit').textContent = m === 'register' ? d.btn_reg : d.btn_log;
  showMsg('authMsg', '', false);
}

function showMsg(id, text, ok) {
  const el = document.getElementById(id);
  if (!text) { el.className = 'msg'; el.textContent = ''; return; }
  el.className = 'msg ' + (ok ? 'ok' : 'err');
  el.textContent = text;
}

async function submitAuth() {
  const username = document.getElementById('inpUser').value.trim();
  const password = document.getElementById('inpPass').value;
  const d = I18N[lang] || I18N.vi;
  if (mode === 'register') {
    const p2 = document.getElementById('inpPass2').value;
    if (password !== p2) return showMsg('authMsg', d.pass_mismatch, false);
  }
  const ep = mode === 'register' ? '/api/albion-auth/register' : '/api/albion-auth/login';
  const r = await fetch(ep, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password, skipDeviceBind: true })
  });
  const data = await r.json();
  if (!r.ok || !data.ok) return showMsg('authMsg', data.error || ('HTTP ' + r.status), false);
  token = data.token;
  localStorage.setItem('js_portal_token', token);
  renderAccount(data);
}

function renderAccount(data) {
  document.getElementById('authCard').classList.add('hidden');
  document.getElementById('accountCard').classList.remove('hidden');
  document.getElementById('accUser').textContent = data.username;
  const badge = document.getElementById('accBadge');
  badge.textContent = data.active ? ('VIP: ' + data.remainingText) : 'EXPIRED';
  badge.className = 'badge ' + (data.active ? 'badge-ok' : 'badge-bad');
  document.getElementById('accExp').textContent = data.expiresAtMs ? new Date(data.expiresAtMs).toLocaleString() : '';

  const d = I18N[lang] || I18N.vi;
  const list = document.getElementById('devList');
  list.innerHTML = '';
  const devs = data.devices || [];
  if (devs.length === 0) {
    list.innerHTML = '<div style="font-size:12px;color:var(--muted);margin-top:6px">' + d.no_dev + '</div>';
  } else {
    devs.forEach(dev => {
      const row = document.createElement('div');
      row.className = 'dev-row';
      row.innerHTML = '<span><b>' + dev.deviceName + '</b> (' + dev.platform + ')</span>';
      const btn = document.createElement('button');
      btn.className = 'btn-red';
      btn.textContent = d.unlink;
      btn.onclick = () => unlinkDev(dev.deviceId);
      row.appendChild(btn);
      list.appendChild(row);
    });
  }
}

async function redeemKey() {
  const keyCode = document.getElementById('inpKey').value.trim();
  const r = await fetch('/api/albion-auth/redeem-key', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
    body: JSON.stringify({ keyCode })
  });
  const data = await r.json();
  if (!r.ok || !data.ok) return showMsg('keyMsg', data.error || 'Error', false);
  showMsg('keyMsg', data.message || 'OK', true);
  renderAccount(data);
}

async function unlinkDev(targetDeviceId) {
  const r = await fetch('/api/albion-auth/unlink-device', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
    body: JSON.stringify({ targetDeviceId })
  });
  const data = await r.json();
  if (r.ok && data.ok) await refreshPortal();
}

async function refreshPortal() {
  if (!token) return;
  const r = await fetch('/api/albion-auth/verify', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
    body: JSON.stringify({})
  });
  const data = await r.json();
  if (r.ok && data.ok) renderAccount(data);
  else logoutPortal();
}

function logoutPortal() {
  token = '';
  localStorage.removeItem('js_portal_token');
  document.getElementById('accountCard').classList.add('hidden');
  document.getElementById('authCard').classList.remove('hidden');
}

setLang(lang);
if (token) refreshPortal().catch(() => {});
</script>
</body>
</html>`;
}

module.exports = { getPortalHtml };
