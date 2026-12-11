function getPortalHtml() {
  return `<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>JS TOOL — VIP Portal &amp; Auto Payment</title>
  <style>
    :root { --bg:#070b14; --card:#101726; --card2:#0c1220; --border:#1e293b; --text:#f8fafc; --muted:#94a3b8; --gold:#d4af37; --gold2:#f3d77d; --green:#10b981; --red:#ef4444; --blue:#2563eb; --momo:#a50064; }
    * { box-sizing:border-box; font-family: system-ui, -apple-system, Segoe UI, sans-serif; }
    body { margin:0; background:radial-gradient(circle at 50% 0%, #1a2440 0%, var(--bg) 55%); color:var(--text); min-height:100vh; }
    .nav { max-width:1080px; margin:0 auto; padding:18px 20px; display:flex; justify-content:space-between; align-items:center; }
    .brand { font-size:21px; font-weight:800; color:var(--gold2); display:flex; align-items:center; gap:8px; }
    .container { max-width:1080px; margin:0 auto; padding:10px 20px 50px; }
    .hero { text-align:center; padding:12px 12px 14px; }
    .hero h1 { margin:0 0 6px; font-size:26px; line-height:1.2; background:linear-gradient(90deg, #fff, var(--gold2)); -webkit-background-clip:text; -webkit-text-fill-color:transparent; }
    .hero p { margin:0 auto; max-width:680px; color:var(--muted); font-size:14px; line-height:1.45; }
    .hero-dl { display:flex; justify-content:center; gap:10px; flex-wrap:wrap; margin-top:12px; }
    .hero-dl a { display:inline-block; padding:9px 16px; border-radius:8px; background:linear-gradient(135deg,#1e293b,#0f172a); border:1px solid var(--gold); color:var(--gold2); text-decoration:none; font-weight:700; font-size:13px; }
    .hero-dl a:hover { background:var(--gold); color:#090d16; }
    .features { display:grid; grid-template-columns:repeat(auto-fit, minmax(210px, 1fr)); gap:10px; margin:12px 0 18px; }
    .feat { background:var(--card2); border:1px solid var(--border); border-radius:12px; padding:14px; font-size:13px; }
    .feat b { display:block; color:var(--gold2); margin-bottom:4px; font-size:14px; }
    .grid-2 { display:grid; grid-template-columns:repeat(auto-fit, minmax(320px, 1fr)); gap:18px; align-items:start; }
    .card { background:var(--card); border:1px solid var(--border); border-radius:16px; padding:22px; box-shadow:0 14px 34px rgba(0,0,0,.35); }
    .tabs { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-bottom:16px; }
    .tab { padding:10px; border-radius:8px; border:1px solid var(--border); background:#0b1120; color:var(--muted); font-weight:700; cursor:pointer; text-align:center; }
    .tab.active { background:var(--gold); color:#090d16; border-color:var(--gold); }
    label { display:block; font-size:12px; color:var(--muted); margin:10px 0 4px; }
    input, select { width:100%; padding:10px 12px; border-radius:8px; border:1px solid #334155; background:#0b1120; color:var(--text); font-size:14px; }
    button { width:100%; padding:11px; border-radius:8px; border:0; font-weight:700; font-size:14px; cursor:pointer; margin-top:12px; }
    .btn-gold { background:var(--gold); color:#090d16; }
    .btn-momo { background:var(--momo); color:#fff; }
    .btn-red { background:#991b1b; color:#fff; width:auto; padding:6px 10px; margin:0; font-size:12px; }
    .btn-outline { background:#1e293b; color:var(--text); border:1px solid #334155; }
    .pricing { display:grid; grid-template-columns:repeat(auto-fit, minmax(230px, 1fr)); gap:14px; margin-top:18px; }
    .plan { background:var(--card2); border:1px solid var(--border); border-radius:14px; padding:18px; display:flex; flex-direction:column; justify-content:space-between; }
    .plan.popular { border-color:var(--gold); box-shadow:0 0 0 1px rgba(212,175,55,.3); }
    .price { font-size:26px; font-weight:800; color:var(--gold2); margin:8px 0; }
    .msg { margin-top:12px; font-size:13px; padding:10px; border-radius:8px; display:none; }
    .msg.ok { display:block; background:rgba(16,185,129,.15); color:var(--green); border:1px solid rgba(16,185,129,.35); }
    .msg.err { display:block; background:rgba(239,68,68,.15); color:var(--red); border:1px solid rgba(239,68,68,.35); }
    .hidden { display:none !important; }
    .dev-row { display:flex; justify-content:space-between; align-items:center; padding:8px 10px; background:#0b1120; border:1px solid var(--border); border-radius:8px; margin-top:8px; font-size:13px; }
    .dl-grid { display:grid; grid-template-columns:1fr 1fr; gap:10px; margin-top:10px; }
    .dl-btn { display:block; text-align:center; padding:11px; border-radius:8px; background:#0b1120; border:1px solid #334155; color:var(--gold2); text-decoration:none; font-weight:700; font-size:13px; }
    .dl-btn:hover { border-color:var(--gold); }
    .badge { display:inline-block; padding:3px 10px; border-radius:999px; font-size:12px; font-weight:700; }
    .badge-ok { background:rgba(16,185,129,.15); color:var(--green); }
    .badge-bad { background:rgba(239,68,68,.15); color:var(--red); }
    .modal-bg { position:fixed; inset:0; background:rgba(0,0,0,.75); display:flex; align-items:center; justify-content:center; padding:16px; z-index:999; }
    .modal { background:var(--card); border:1px solid var(--momo); border-radius:16px; max-width:420px; width:100%; padding:22px; text-align:center; }
    .qr-box { background:#fff; padding:10px; border-radius:12px; display:inline-block; margin:10px 0; }
    .copy-line { display:flex; justify-content:space-between; align-items:center; background:#0b1120; border:1px solid var(--border); border-radius:8px; padding:8px 10px; margin-top:6px; font-size:13px; }
    .copy-btn { width:auto; margin:0; padding:4px 8px; font-size:11px; background:#1e293b; color:var(--gold2); }
  </style>
</head>
<body>
<div class="nav">
  <div class="brand">⚔️ JS TOOL</div>
  <select id="langSel" style="width:auto;padding:6px 10px;font-size:12px" onchange="setLang(this.value)">
    <option value="vi">Tiếng Việt</option>
    <option value="en">English</option>
    <option value="zh">中文</option>
  </select>
</div>

<div class="container">
  <div class="hero">
    <h1 data-i18n="hero_title">Công cụ hỗ trợ Albion Online chuyên nghiệp</h1>
    <p data-i18n="hero_sub">Thông báo Inspect kiểu Messenger hiện Icon trang bị, bảo mật 2 lớp theo Guild, Discord Bot tự động, đo Fame/DPS/Câu cá chuẩn xác. Dùng chung 1 tài khoản cho tối đa 3 thiết bị (PC &amp; Mobile).</p>
    <div class="hero-dl">
      <a href="/api/app-update/download?asset=JS-TOOL.exe">💻 Tải JS-TOOL.exe (Windows PC)</a>
      <a href="/api/app-update/download?asset=JS-TOOL.apk">🤖 Tải JS-TOOL.apk (Android)</a>
    </div>
  </div>

  <div class="features">
    <div class="feat"><b data-i18n="f1_t">🔔 Thông báo Messenger</b><span data-i18n="f1_d">Hiện góc màn hình kèm Icon trang bị, không vẽ UI đè lên game.</span></div>
    <div class="feat"><b data-i18n="f2_t">🔐 Scout Guild 2 lớp</b><span data-i18n="f2_d">Cô lập theo Room Secret + Guild in-game, không lộ thông tin cho địch.</span></div>
    <div class="feat"><b data-i18n="f3_t">🤖 Discord Bot Pro</b><span data-i18n="f3_d">Tự động bắn Embed trang bị, IP, Silver và tag Role vào kênh Guild.</span></div>
    <div class="feat"><b data-i18n="f4_t">📊 Fame · DPS · Fishing</b><span data-i18n="f4_d">Bám sát HUD game, DPS theo từng người và thống kê câu cá đầy đủ.</span></div>
  </div>

  <div class="grid-2">
    <!-- Left: Account Card -->
    <div>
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
        <label data-i18n="lbl_key">Nạp Key VIP (nếu đã mua mã Key)</label>
        <input id="inpKey" type="text" placeholder="JS-30D-XXXX-XXXX-XXXX" />
        <button class="btn-gold" onclick="redeemKey()" data-i18n="btn_redeem">Nạp Key VIP</button>
        <div id="keyMsg" class="msg"></div>

        <hr style="border:0;border-top:1px solid var(--border);margin:14px 0" />
        <div style="font-size:13px;font-weight:700" data-i18n="dev_title">Thiết bị đang sử dụng (tối đa 3 máy)</div>
        <div id="devList"></div>
        <button class="btn-outline" onclick="logoutPortal()" data-i18n="btn_logout">Đăng xuất</button>
      </div>

      <div class="card" style="margin-top:16px">
        <div style="font-size:15px;font-weight:700;color:var(--gold2)" data-i18n="dl_title">📦 Tải ứng dụng chính thức</div>
        <div style="font-size:12px;color:var(--muted);margin-top:4px" data-i18n="dl_sub">Dùng chung 1 tài khoản cho PC &amp; Điện thoại (tối đa 3 thiết bị).</div>
        <div class="dl-grid">
          <a class="dl-btn" href="/api/app-update/download?asset=JS-TOOL.exe">💻 Windows PC (.exe)</a>
          <a class="dl-btn" href="/api/app-update/download?asset=JS-TOOL.apk">🤖 Android (.apk)</a>
        </div>
      </div>
    </div>

    <!-- Right: Pricing & MoMo Auto Payment -->
    <div class="card">
      <div style="font-size:18px;font-weight:800;color:var(--gold2)" data-i18n="buy_title">💎 Mua &amp; Gia hạn VIP Tự động (MoMo)</div>
      <div style="font-size:13px;color:var(--muted);margin-top:4px" data-i18n="buy_sub">Đăng nhập tài khoản bên trái, chọn gói rồi quét QR MoMo để kích hoạt tự động.</div>

      <div id="plansContainer" class="pricing"></div>
    </div>
  </div>
</div>

<!-- MoMo Checkout Modal -->
<div id="momoModal" class="modal-bg hidden">
  <div class="modal">
    <div style="font-size:18px;font-weight:800;color:#ff66c4">💳 Thanh toán qua Ví MoMo</div>
    <div id="momoPlanName" style="font-size:13px;color:var(--muted);margin-top:4px">-</div>
    <div class="qr-box">
      <img id="momoQrImg" src="" alt="MoMo QR" width="190" height="190" style="display:block" />
    </div>
    <div class="copy-line"><span>SĐT MoMo: <b id="momoPhoneTxt">-</b></span><button class="copy-btn" onclick="copyTxt('momoPhoneTxt')">Copy</button></div>
    <div class="copy-line"><span>Chủ ví: <b id="momoNameTxt">-</b></span><span></span></div>
    <div class="copy-line"><span>Số tiền: <b id="momoAmtTxt" style="color:var(--gold2)">-</b></span><button class="copy-btn" onclick="copyRawAmt()">Copy</button></div>
    <div class="copy-line"><span>Nội dung CK: <b id="momoNoteTxt" style="color:var(--green)">-</b></span><button class="copy-btn" onclick="copyTxt('momoNoteTxt')">Copy</button></div>
    <div id="momoStatusTxt" style="margin-top:12px;font-size:13px;color:var(--gold2)">⏳ Đang chờ nhận thanh toán tự động...</div>
    <a id="momoDeepLink" href="#" target="_blank" style="display:block;margin-top:10px;padding:10px;border-radius:8px;background:var(--momo);color:#fff;text-decoration:none;font-weight:700;font-size:13px">📱 Mở nhanh ứng dụng MoMo</a>
    <button class="btn-outline" onclick="closeMomoModal()">Đóng</button>
  </div>
</div>

<script>
const I18N = {
  vi: {
    hero_title: 'Công cụ hỗ trợ Albion Online chuyên nghiệp',
    hero_sub: 'Thông báo Inspect kiểu Messenger hiện Icon trang bị, bảo mật 2 lớp theo Guild, Discord Bot tự động, đo Fame/DPS/Câu cá chuẩn xác. Dùng chung 1 tài khoản cho tối đa 3 thiết bị (PC & Mobile).',
    f1_t: '🔔 Thông báo Messenger', f1_d: 'Hiện góc màn hình kèm Icon trang bị, không vẽ UI đè lên game.',
    f2_t: '🔐 Scout Guild 2 lớp', f2_d: 'Cô lập theo Room Secret + Guild in-game, không lộ thông tin cho địch.',
    f3_t: '🤖 Discord Bot Pro', f3_d: 'Tự động bắn Embed trang bị, IP, Silver và tag Role vào kênh Guild.',
    f4_t: '📊 Fame · DPS · Fishing', f4_d: 'Bám sát HUD game, DPS theo từng người và thống kê câu cá đầy đủ.',
    tab_reg: 'Đăng ký tài khoản', tab_log: 'Đăng nhập',
    lbl_user: 'Tên đăng nhập (3-32 ký tự)', lbl_pass: 'Mật khẩu (tối thiểu 6 ký tự)', lbl_pass2: 'Nhập lại mật khẩu',
    btn_reg: 'Tạo tài khoản', btn_log: 'Đăng nhập',
    acc_title: 'Tài khoản', lbl_key: 'Nạp Key VIP (nếu đã mua mã Key)', btn_redeem: 'Nạp Key VIP',
    dev_title: 'Thiết bị đang sử dụng (tối đa 3 máy)', btn_logout: 'Đăng xuất',
    dl_title: '📦 Tải ứng dụng chính thức', dl_sub: 'Dùng chung 1 tài khoản cho PC & Điện thoại (tối đa 3 thiết bị).',
    buy_title: '💎 Mua & Gia hạn VIP Tự động (MoMo)', buy_sub: 'Đăng nhập tài khoản bên trái, chọn gói rồi quét QR MoMo để kích hoạt tự động.',
    pass_mismatch: 'Mật khẩu nhập lại không khớp.', no_dev: 'Chưa gắn thiết bị nào (còn trống 3/3).', unlink: 'Gỡ máy', buy_btn: 'Thanh toán MoMo'
  },
  en: {
    hero_title: 'Professional Albion Online Companion',
    hero_sub: 'Messenger-style Equipment Icon alerts, 2-layer Guild Inspect sharing, Discord Bot Pro, accurate Fame/DPS/Fishing. 1 account for up to 3 devices (PC & Mobile).',
    f1_t: '🔔 Messenger Icon Alerts', f1_d: 'Clean corner alerts with Equipment Icons — zero game overlay.',
    f2_t: '🔐 2-Layer Guild Scout', f2_d: 'Isolated by Room Secret + in-game Guild, zero leaks to enemies.',
    f3_t: '🤖 Discord Bot Pro', f3_d: 'Auto-dispatch gear Embeds, IP, Silver and Role pings to Guild channel.',
    f4_t: '📊 Fame · DPS · Fishing', f4_d: 'Exact Fame tracking, per-player DPS and full fishing catch stats.',
    tab_reg: 'Create Account', tab_log: 'Sign In',
    lbl_user: 'Username (3-32 chars)', lbl_pass: 'Password (min 6 chars)', lbl_pass2: 'Confirm Password',
    btn_reg: 'Register Account', btn_log: 'Sign In',
    acc_title: 'Account', lbl_key: 'Redeem VIP Key', btn_redeem: 'Redeem VIP Key',
    dev_title: 'Linked Devices (Max 3)', btn_logout: 'Sign Out',
    dl_title: '📦 Official Downloads', dl_sub: 'Share 1 account across PC & Mobile (up to 3 devices).',
    buy_title: '💎 Upgrade & Renew VIP (MoMo)', buy_sub: 'Sign in on the left, choose a plan and scan MoMo QR to activate automatically.',
    pass_mismatch: 'Passwords do not match.', no_dev: 'No devices linked yet (3/3 slots free).', unlink: 'Unlink', buy_btn: 'Pay with MoMo'
  },
  zh: {
    hero_title: '专业阿尔比恩 OL 辅助工具',
    hero_sub: '轻量 PC 悬浮窗、公会双重加密侦察、Discord 机器人、精准声望/伤害/钓鱼统计。PC 与手机共用同一账号。',
    f1_t: '🔔 Messenger 图标通知', f1_d: '右下角气泡直接展示装备图标，无任何游戏内覆盖界面。',
    f2_t: '🔐 双重公会侦察', f2_d: '房间密钥 + 游戏内公会双重隔离，绝不泄露情报给敌对。',
    f3_t: '🤖 Discord 专业机器人', f3_d: '自动发送装备、IP、银币估值与身份组提醒到公会频道。',
    f4_t: '📊 声望 · 伤害 · 钓鱼', f4_d: '紧贴游戏数据，独立计算每位玩家 DPS 及完整钓鱼统计。',
    tab_reg: '注册账号', tab_log: '登录',
    lbl_user: '用户名 (3-32位字符)', lbl_pass: '密码 (至少6位)', lbl_pass2: '确认密码',
    btn_reg: '注册账号', btn_log: '登录',
    acc_title: '账号', lbl_key: '兑换 VIP 激活码', btn_redeem: '兑换 VIP 激活码',
    dev_title: '已绑定设备 (最多3台)', btn_logout: '退出登录',
    dl_title: '📦 官方下载', dl_sub: 'PC 与手机共用同一账号（最多支持3台设备）。',
    buy_title: '💎 在线购买 / 续费 VIP (MoMo)', buy_sub: '先在左侧登录账号，选择套餐并扫码 MoMo 即可自动激活。',
    pass_mismatch: '两次输入的密码不一致。', no_dev: '暂未绑定设备（剩余 3/3 名额）。', unlink: '解绑', buy_btn: 'MoMo 扫码支付'
  }
};

let lang = localStorage.getItem('js_portal_lang') || 'vi';
let mode = 'register';
let token = localStorage.getItem('js_portal_token') || '';
let currentUser = '';
let currentOrder = null;
let orderTimer = null;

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
  loadPlans();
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

async function loadPlans() {
  try {
    const r = await fetch('/api/payments/plans');
    const data = await r.json();
    const box = document.getElementById('plansContainer');
    box.innerHTML = '';
    const d = I18N[lang] || I18N.vi;
    (data.plans || []).forEach((p, idx) => {
      const card = document.createElement('div');
      card.className = 'plan' + (idx === 0 ? ' popular' : '');
      const extraInput = p.type === 'guild'
        ? '<input id="guildPayId" type="text" placeholder="Discord Guild ID..." style="margin-top:8px;font-size:12px;padding:7px" />'
        : '';
      card.innerHTML = \`
        <div>
          <div style="font-size:15px;font-weight:700">\${p.name}</div>
          <div class="price">\${Number(p.amount).toLocaleString('vi-VN')}đ</div>
          <div style="font-size:12px;color:var(--muted)">\${p.type === 'guild' ? 'Bot Discord Pro 30 ngày cho cả Guild' : (p.days + ' ngày · Tối đa 3 thiết bị')}</div>
          \${extraInput}
        </div>
        <button class="btn-momo" onclick="buyPlan('\${p.id}')">\${d.buy_btn}</button>
      \`;
      box.appendChild(card);
    });
  } catch {}
}

async function buyPlan(planId) {
  if (planId !== 'guild30' && !token) {
    alert('Vui lòng đăng ký hoặc đăng nhập tài khoản ở khung bên trái trước!');
    return;
  }
  const discordGuildId = planId === 'guild30' ? (document.getElementById('guildPayId')?.value.trim() || '') : '';
  const r = await fetch('/api/payments/create-order', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: 'Bearer ' + token } : {})
    },
    body: JSON.stringify({ planId, username: currentUser, discordGuildId })
  });
  const data = await r.json();
  if (!r.ok || !data.ok) return alert(data.error || 'Không tạo được đơn hàng');
  openMomoModal(data.order);
}

function openMomoModal(order) {
  currentOrder = order;
  document.getElementById('momoPlanName').textContent = order.planName;
  document.getElementById('momoPhoneTxt').textContent = order.momoPhone;
  document.getElementById('momoNameTxt').textContent = order.momoName || 'Ví MoMo';
  document.getElementById('momoAmtTxt').textContent = Number(order.amount).toLocaleString('vi-VN') + 'đ';
  document.getElementById('momoNoteTxt').textContent = order.orderCode;
  document.getElementById('momoDeepLink').href = order.momoPayUrl;
  const qrData = encodeURIComponent('2|99|' + order.momoPhone + '|' + (order.momoName || 'JSALBION') + '||0|0|' + order.amount + '|' + order.orderCode + '|transfer_myqr');
  document.getElementById('momoQrImg').src = 'https://api.qrserver.com/v1/create-qr-code/?size=200x200&data=' + qrData;
  document.getElementById('momoStatusTxt').textContent = '⏳ Đang chờ nhận thanh toán tự động...';
  document.getElementById('momoStatusTxt').style.color = 'var(--gold2)';
  document.getElementById('momoModal').classList.remove('hidden');

  clearInterval(orderTimer);
  orderTimer = setInterval(checkOrderPaid, 3000);
}

function closeMomoModal() {
  clearInterval(orderTimer);
  document.getElementById('momoModal').classList.add('hidden');
}

async function checkOrderPaid() {
  if (!currentOrder) return;
  try {
    const r = await fetch('/api/payments/order?code=' + encodeURIComponent(currentOrder.orderCode));
    const data = await r.json();
    if (data.ok && data.order?.status === 'paid') {
      clearInterval(orderTimer);
      document.getElementById('momoStatusTxt').textContent = '✅ Thanh toán thành công! Key: ' + (data.order.issuedKey || 'VIP Active');
      document.getElementById('momoStatusTxt').style.color = 'var(--green)';
      await refreshPortal();
    }
  } catch {}
}

function copyTxt(id) {
  navigator.clipboard?.writeText(document.getElementById(id).textContent);
}
function copyRawAmt() {
  if (currentOrder) navigator.clipboard?.writeText(String(currentOrder.amount));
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
  currentUser = data.username;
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
  currentUser = '';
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
