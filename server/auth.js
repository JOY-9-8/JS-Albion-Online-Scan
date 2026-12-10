const crypto = require('crypto');

const MAX_DEVICES_PER_ACCOUNT = 2;
const TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 days max token, verified against user.expiresAtMs on server
const DEFAULT_TRIAL_MS = Number(process.env.TRIAL_DAYS || 1) * 24 * 60 * 60 * 1000;

function hashPassword(password, salt = crypto.randomBytes(16).toString('hex')) {
  const derived = crypto.scryptSync(String(password), salt, 64).toString('hex');
  return { salt, hash: derived };
}

function verifyPassword(password, salt, expectedHash) {
  if (!salt || !expectedHash) return false;
  const derived = crypto.scryptSync(String(password), salt, 64);
  const expectedBuf = Buffer.from(expectedHash, 'hex');
  if (derived.length !== expectedBuf.length) return false;
  return crypto.timingSafeEqual(derived, expectedBuf);
}

function base64UrlEncode(bufOrStr) {
  return Buffer.from(bufOrStr).toString('base64url');
}

function base64UrlDecode(str) {
  return Buffer.from(str, 'base64url').toString('utf8');
}

function signToken(payload, secret) {
  const header = base64UrlEncode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const body = base64UrlEncode(JSON.stringify(payload));
  const sig = crypto.createHmac('sha256', secret).update(`${header}.${body}`).digest('base64url');
  return `${header}.${body}.${sig}`;
}

function verifyToken(token, secret) {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [header, body, sig] = parts;
  const expectedSig = crypto.createHmac('sha256', secret).update(`${header}.${body}`).digest('base64url');
  const sigBuf = Buffer.from(sig);
  const expBuf = Buffer.from(expectedSig);
  if (sigBuf.length !== expBuf.length || !crypto.timingSafeEqual(sigBuf, expBuf)) {
    return null;
  }
  try {
    const parsed = JSON.parse(base64UrlDecode(body));
    if (!parsed || typeof parsed.exp !== 'number' || parsed.exp < Date.now()) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function formatRemaining(expiresAtMs, now = Date.now()) {
  const diff = expiresAtMs - now;
  if (diff <= 0) return 'Đã hết hạn';
  const mins = Math.floor(diff / 60_000);
  const days = Math.floor(mins / (60 * 24));
  const hours = Math.floor((mins % (60 * 24)) / 60);
  const remMins = mins % 60;
  if (days > 0) return `${days} ngày ${hours} giờ`;
  if (hours > 0) return `${hours} giờ ${remMins} phút`;
  return `${Math.max(1, remMins)} phút`;
}

function sanitizeUserResponse(user, token = undefined) {
  const now = Date.now();
  const active = !user.banned && Number(user.expiresAtMs || 0) > now;
  const res = {
    ok: true,
    username: user.username,
    active,
    banned: Boolean(user.banned),
    isTrial: Boolean(user.isTrial),
    expiresAtMs: Number(user.expiresAtMs || 0),
    remainingText: formatRemaining(Number(user.expiresAtMs || 0), now),
    maxDevices: MAX_DEVICES_PER_ACCOUNT,
    devices: (user.devices || []).map(d => ({
      deviceId: d.deviceId,
      deviceName: d.deviceName || d.deviceId,
      platform: d.platform || 'unknown',
      lastSeenMs: d.lastSeenMs || 0
    }))
  };
  if (token) res.token = token;
  return res;
}

class AuthService {
  constructor(store) {
    this.store = store;
  }

  issueSessionToken(user, deviceId) {
    return signToken(
      {
        sub: user.username,
        dev: deviceId,
        iat: Date.now(),
        exp: Date.now() + TOKEN_TTL_MS
      },
      this.store.getTokenSecret()
    );
  }

  authenticateRequest(req) {
    const authHeader = String(req.headers['authorization'] || '');
    if (!authHeader.startsWith('Bearer ')) return null;
    const token = authHeader.slice(7).trim();
    const payload = verifyToken(token, this.store.getTokenSecret());
    if (!payload || !payload.sub) return null;
    const user = this.store.getUser(payload.sub);
    if (!user || user.banned) return null;
    if (payload.dev !== 'web') {
      const hasDevice = (user.devices || []).some(d => d.deviceId === payload.dev);
      if (!hasDevice) return null;
    }
    return { user, deviceId: payload.dev, tokenPayload: payload };
  }

  bindOrValidateDevice(user, deviceId, deviceName, platform) {
    if (!deviceId) {
      return { ok: false, status: 400, error: 'Thiếu mã định danh thiết bị (deviceId).' };
    }
    const now = Date.now();
    user.devices = user.devices || [];
    const existing = user.devices.find(d => d.deviceId === deviceId);
    if (existing) {
      existing.lastSeenMs = now;
      if (deviceName) existing.deviceName = String(deviceName).slice(0, 64);
      if (platform) existing.platform = String(platform).slice(0, 24);
      return { ok: true };
    }
    if (user.devices.length >= MAX_DEVICES_PER_ACCOUNT) {
      return {
        ok: false,
        status: 409,
        code: 'DEVICE_LIMIT_REACHED',
        error: `Tài khoản đã đạt giới hạn ${MAX_DEVICES_PER_ACCOUNT} thiết bị. Vui lòng gỡ bớt 1 thiết bị cũ.`,
        devices: user.devices
      };
    }
    user.devices.push({
      deviceId,
      deviceName: String(deviceName || platform || 'Thiết bị').slice(0, 64),
      platform: String(platform || 'unknown').slice(0, 24),
      addedAtMs: now,
      lastSeenMs: now
    });
    return { ok: true };
  }

  register({ username, password, deviceId, deviceName, platform, skipDeviceBind = false }) {
    const cleanUser = String(username || '').trim();
    if (!/^[a-zA-Z0-9_.-]{3,32}$/.test(cleanUser)) {
      return { status: 400, body: { ok: false, error: 'Tên đăng nhập phải dài 3-32 ký tự (chữ, số, _ . -).' } };
    }
    if (!password || String(password).length < 6) {
      return { status: 400, body: { ok: false, error: 'Mật khẩu tối thiểu 6 ký tự.' } };
    }
    if (!skipDeviceBind && !deviceId) {
      return { status: 400, body: { ok: false, error: 'Thiếu deviceId.' } };
    }
    if (this.store.getUser(cleanUser)) {
      return { status: 409, body: { ok: false, error: 'Tài khoản đã tồn tại.' } };
    }

    const now = Date.now();
    const { salt, hash } = hashPassword(password);
    const devices = skipDeviceBind ? [] : [
      {
        deviceId: String(deviceId).trim(),
        deviceName: String(deviceName || platform || 'Thiết bị 1').slice(0, 64),
        platform: String(platform || 'unknown').slice(0, 24),
        addedAtMs: now,
        lastSeenMs: now
      }
    ];
    const user = {
      userId: crypto.randomUUID ? crypto.randomUUID() : crypto.randomBytes(16).toString('hex'),
      username: cleanUser,
      passwordHash: hash,
      salt,
      createdAtMs: now,
      expiresAtMs: now + DEFAULT_TRIAL_MS,
      isTrial: DEFAULT_TRIAL_MS > 0,
      banned: false,
      lastHeartbeatMs: now,
      devices
    };
    this.store.setUser(user);
    const token = this.issueSessionToken(user, skipDeviceBind ? 'web' : user.devices[0].deviceId);
    const res = sanitizeUserResponse(user, token);
    res.message = DEFAULT_TRIAL_MS > 0
      ? `Đăng ký thành công! Tặng dùng thử ${Math.round(DEFAULT_TRIAL_MS / 86400_000)} ngày.`
      : 'Đăng ký thành công! Vui lòng nhập Key VIP để kích hoạt.';
    return { status: 201, body: res };
  }

  login({ username, password, deviceId, deviceName, platform, skipDeviceBind = false }) {
    const user = this.store.getUser(username);
    if (!user || !verifyPassword(password, user.salt, user.passwordHash)) {
      return { status: 401, body: { ok: false, error: 'Sai tài khoản hoặc mật khẩu.' } };
    }
    if (user.banned) {
      return { status: 403, body: { ok: false, banned: true, error: 'Tài khoản đã bị khóa.' } };
    }
    if (!skipDeviceBind) {
      const devCheck = this.bindOrValidateDevice(user, String(deviceId || '').trim(), deviceName, platform);
      if (!devCheck.ok) {
        return {
          status: devCheck.status,
          body: {
            ok: false,
            code: devCheck.code,
            error: devCheck.error,
            devices: devCheck.devices || []
          }
        };
      }
    }
    user.lastHeartbeatMs = Date.now();
    this.store.setUser(user);
    const token = this.issueSessionToken(user, skipDeviceBind ? 'web' : String(deviceId).trim());
    const res = sanitizeUserResponse(user, token);
    res.message = res.active ? 'Đăng nhập thành công!' : 'Đăng nhập thành công (VIP đã hết hạn, vui lòng gia hạn).';
    return { status: 200, body: res };
  }

  verify({ username, deviceId, bearerAuth }) {
    const user = bearerAuth?.user || this.store.getUser(username);
    const devId = bearerAuth?.deviceId || String(deviceId || '').trim();
    if (!user) {
      return { status: 404, body: { ok: false, error: 'Tài khoản không tồn tại.' } };
    }
    if (user.banned) {
      return { status: 403, body: { ok: false, banned: true, error: 'Tài khoản đã bị khóa.' } };
    }
    const isWeb = bearerAuth?.deviceId === 'web';
    const existing = isWeb ? { lastSeenMs: Date.now() } : (user.devices || []).find(d => d.deviceId === devId);
    if (!existing) {
      return {
        status: 403,
        body: { ok: false, code: 'DEVICE_UNLINKED', error: 'Thiết bị này đã bị gỡ khỏi tài khoản. Vui lòng đăng nhập lại.' }
      };
    }
    const now = Date.now();
    existing.lastSeenMs = now;
    user.lastHeartbeatMs = now;
    this.store.setUser(user);
    const res = sanitizeUserResponse(user);
    res.message = res.active ? 'VIP đang hoạt động.' : 'Gói VIP đã hết hạn.';
    return { status: 200, body: res };
  }

  unlinkDevice({ username, password, targetDeviceId, bearerAuth }) {
    let user = bearerAuth?.user;
    if (!user) {
      user = this.store.getUser(username);
      if (!user || !verifyPassword(password, user.salt, user.passwordHash)) {
        return { status: 401, body: { ok: false, error: 'Xác thực không hợp lệ để gỡ thiết bị.' } };
      }
    }
    const before = (user.devices || []).length;
    user.devices = (user.devices || []).filter(d => d.deviceId !== targetDeviceId);
    if (user.devices.length === before) {
      return { status: 404, body: { ok: false, error: 'Không tìm thấy thiết bị cần gỡ.' } };
    }
    this.store.setUser(user);
    return {
      status: 200,
      body: {
        ok: true,
        message: 'Đã gỡ thiết bị thành công.',
        devices: user.devices
      }
    };
  }

  redeemKey({ username, keyCode, bearerAuth }) {
    const user = bearerAuth?.user || this.store.getUser(username);
    if (!user) {
      return { status: 404, body: { ok: false, error: 'Không tìm thấy tài khoản.' } };
    }
    if (user.banned) {
      return { status: 403, body: { ok: false, banned: true, error: 'Tài khoản đang bị khóa.' } };
    }
    const keyObj = this.store.getKey(keyCode);
    if (!keyObj) {
      return { status: 404, body: { ok: false, error: 'Mã Key VIP không tồn tại.' } };
    }
    if (keyObj.redeemedBy) {
      return { status: 409, body: { ok: false, error: 'Mã Key này đã được sử dụng.' } };
    }
    const now = Date.now();
    const baseMs = Math.max(now, Number(user.expiresAtMs || 0));
    const addMs = Number(keyObj.days || 30) * 24 * 60 * 60 * 1000;
    user.expiresAtMs = baseMs + addMs;
    user.isTrial = false;
    keyObj.redeemedBy = user.username;
    keyObj.redeemedAtMs = now;
    this.store.setUser(user);
    this.store.setKey(keyObj);

    const res = sanitizeUserResponse(user);
    res.message = `Kích hoạt thành công +${keyObj.days} ngày VIP!`;
    return { status: 200, body: res };
  }

  forgotPassword({ username, newPassword, deviceId }) {
    const user = this.store.getUser(username);
    if (!user) {
      return { status: 404, body: { ok: false, error: 'Không tìm thấy tài khoản.' } };
    }
    if (!newPassword || String(newPassword).length < 6) {
      return { status: 400, body: { ok: false, error: 'Mật khẩu mới tối thiểu 6 ký tự.' } };
    }
    const isBoundDevice = (user.devices || []).some(d => d.deviceId === String(deviceId || '').trim());
    if (!isBoundDevice) {
      return {
        status: 403,
        body: { ok: false, error: 'Chỉ đổi được mật khẩu từ thiết bị đã đăng ký. Liên hệ Admin để reset.' }
      };
    }
    const { salt, hash } = hashPassword(newPassword);
    user.salt = salt;
    user.passwordHash = hash;
    this.store.setUser(user);
    return { status: 200, body: { ok: true, message: 'Đổi mật khẩu thành công!' } };
  }

  // --- Admin Helpers ---
  generateKeys({ count = 1, days = 30, createdBy = 'admin' }) {
    const safeCount = Math.min(50, Math.max(1, Number(count) || 1));
    const safeDays = Math.min(3650, Math.max(1, Number(days) || 30));
    const created = [];
    for (let i = 0; i < safeCount; i++) {
      let code;
      do {
        const part1 = crypto.randomBytes(2).toString('hex').toUpperCase();
        const part2 = crypto.randomBytes(2).toString('hex').toUpperCase();
        const part3 = crypto.randomBytes(2).toString('hex').toUpperCase();
        code = `JS-${safeDays}D-${part1}-${part2}-${part3}`;
      } while (this.store.getKey(code));
      const keyObj = {
        code,
        days: safeDays,
        createdAtMs: Date.now(),
        createdBy,
        redeemedBy: null,
        redeemedAtMs: null
      };
      this.store.setKey(keyObj);
      created.push(keyObj);
    }
    return created;
  }
}

module.exports = {
  AuthService,
  MAX_DEVICES_PER_ACCOUNT,
  formatRemaining,
  sanitizeUserResponse
};
