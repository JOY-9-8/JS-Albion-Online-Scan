const test = require('node:test');
const assert = require('node:assert/strict');
const { PassThrough } = require('stream');
const os = require('os');
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'js-albion-test-'));
process.env.DATA_DIR = tmpDir;

const { createAppServer } = require('./index');

function createTestApp() {
  return createAppServer({ adminUsername: 'bi0634278', adminPassword: 'test-admin-pw' });
}

function invokeHttp(server, method, url, { headers = {}, body = null } = {}) {
  return new Promise((resolve, reject) => {
    const req = new PassThrough();
    req.method = method;
    req.url = url;
    req.headers = { host: 'localhost', ...Object.fromEntries(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v])) };

    const chunks = [];
    const res = {
      statusCode: 200,
      headers: {},
      writeHead(status, hdrs = {}) {
        this.statusCode = status;
        Object.assign(this.headers, hdrs);
      },
      setHeader(k, v) { this.headers[k.toLowerCase()] = v; },
      write(chunk) { chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(String(chunk))); },
      end(chunk) {
        if (chunk) this.write(chunk);
        const text = Buffer.concat(chunks).toString('utf8');
        let json = null;
        try { json = JSON.parse(text); } catch {}
        resolve({ status: this.statusCode, headers: this.headers, text, json });
      }
    };

    server.emit('request', req, res);
    if (body !== null) {
      req.end(typeof body === 'string' ? body : JSON.stringify(body));
    } else {
      req.end();
    }
  });
}

test('VIP 30-day key redemption and max 3 devices limit', async () => {
  const { server } = createTestApp();

  // 1. Register on Device 1
  let r = await invokeHttp(server, 'POST', '/api/albion-auth/register', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', deviceId: 'dev-1', deviceName: 'Phone 1', platform: 'android' }
  });
  assert.equal(r.status, 201);
  assert.equal(r.json.ok, true);
  assert.ok(r.json.token);
  assert.equal(r.json.devices.length, 1);

  // 2. Login on Device 2 & Device 3 (allowed up to 3)
  r = await invokeHttp(server, 'POST', '/api/albion-auth/login', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', deviceId: 'dev-2', deviceName: 'PC Home', platform: 'windows' }
  });
  assert.equal(r.status, 200);
  const login2 = r.json;
  assert.equal(login2.devices.length, 2);

  r = await invokeHttp(server, 'POST', '/api/albion-auth/login', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', deviceId: 'dev-3', deviceName: 'Tablet', platform: 'ios' }
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.devices.length, 3);

  // 3. Login on Device 4 (blocked with 409 DEVICE_LIMIT_REACHED)
  r = await invokeHttp(server, 'POST', '/api/albion-auth/login', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', deviceId: 'dev-4', deviceName: 'Laptop', platform: 'windows' }
  });
  assert.equal(r.status, 409);
  assert.equal(r.json.code, 'DEVICE_LIMIT_REACHED');

  // 4. Unlink Device 1, then Device 4 can login
  r = await invokeHttp(server, 'POST', '/api/albion-auth/unlink-device', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', targetDeviceId: 'dev-1' }
  });
  assert.equal(r.status, 200);

  r = await invokeHttp(server, 'POST', '/api/albion-auth/login', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'player1', password: 'secret123', deviceId: 'dev-4', deviceName: 'Laptop', platform: 'windows' }
  });
  assert.equal(r.status, 200);

  // 5. Admin generates 30-day key -> user redeems it
  r = await invokeHttp(server, 'POST', '/api/admin/keys/generate', {
    headers: { 'Content-Type': 'application/json', 'x-admin-username': 'bi0634278', 'x-admin-password': 'test-admin-pw' },
    body: { days: 30, count: 1 }
  });
  assert.equal(r.status, 200);
  const keyCode = r.json.keys[0].code;

  const beforeExp = login2.expiresAtMs;
  r = await invokeHttp(server, 'POST', '/api/albion-auth/redeem-key', {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${login2.token}` },
    body: { keyCode }
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.active, true);
  assert.ok(r.json.expiresAtMs >= beforeExp + 29 * 86400_000);
});

test('2-layer Squad Room isolates Guild A inspect feed from Guild B', async () => {
  const { server } = createTestApp();

  // Unauthenticated room creation is rejected (401)
  let r = await invokeHttp(server, 'POST', '/api/rooms/create', {
    headers: { 'Content-Type': 'application/json' },
    body: { name: 'Guild A Scout', boundGuild: 'Guild A', minIp: 1000 }
  });
  assert.equal(r.status, 401);

  // Register active VIP leaderA
  r = await invokeHttp(server, 'POST', '/api/albion-auth/register', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'leaderA', password: 'secret123', skipDeviceBind: true }
  });
  assert.equal(r.status, 201);
  const leaderToken = r.json.token;

  // Create room bound to Guild A with VIP token
  r = await invokeHttp(server, 'POST', '/api/rooms/create', {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${leaderToken}` },
    body: { name: 'Guild A Scout', boundGuild: 'Guild A', minIp: 1000 }
  });
  assert.equal(r.status, 201);
  const { room } = r.json;

  // Guild A scout submits enemy inspect
  r = await invokeHttp(server, 'POST', '/api/albion-check', {
    headers: { 'Content-Type': 'application/json' },
    body: {
      roomId: room.roomId,
      roomSecret: room.roomSecret,
      selfGuild: 'Guild A',
      playerName: 'EnemyGanker',
      guildName: 'Guild B',
      itemPower: 1450,
      estValue: 2500000,
      zoneName: 'Morgana Rest',
      reporter: 'ScoutA',
      equipmentUniqueNames: ['T8_MAIN_DAGGER']
    }
  });
  assert.equal(r.status, 200);

  // Guild A member reads feed -> sees EnemyGanker
  r = await invokeHttp(server, 'GET', `/api/albion-check/recent?roomId=${room.roomId}&roomSecret=${room.roomSecret}&selfGuild=Guild%20A`);
  assert.equal(r.status, 200);
  assert.equal(r.json.items.length, 1);
  assert.equal(r.json.items[0].playerName, 'EnemyGanker');

  // Guild B spy tries to read feed EVEN WITH stolen roomId + roomSecret -> blocked 403 GUILD_MISMATCH
  r = await invokeHttp(server, 'GET', `/api/albion-check/recent?roomId=${room.roomId}&roomSecret=${room.roomSecret}&selfGuild=Guild%20B`);
  assert.equal(r.status, 403);
  assert.equal(r.json.code, 'GUILD_MISMATCH');

  // Rotate secret -> old secret fails even for Guild A
  r = await invokeHttp(server, 'POST', '/api/rooms/rotate', {
    headers: { 'Content-Type': 'application/json' },
    body: { roomId: room.roomId, username: 'leaderA' }
  });
  assert.equal(r.status, 200);

  r = await invokeHttp(server, 'GET', `/api/albion-check/recent?roomId=${room.roomId}&roomSecret=${room.roomSecret}&selfGuild=Guild%20A`);
  assert.equal(r.status, 403);
});

test('Admin web dashboard and auth guard', async () => {
  const { server } = createTestApp();

  let r = await invokeHttp(server, 'GET', '/admin');
  assert.equal(r.status, 200);
  assert.ok(r.text.includes('JS TOOL'));

  r = await invokeHttp(server, 'GET', '/api/admin/overview');
  assert.equal(r.status, 401);

  r = await invokeHttp(server, 'GET', '/api/admin/overview', {
    headers: { 'x-admin-username': 'bi0634278', 'x-admin-password': 'test-admin-pw' }
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.ok, true);

  // 5 failed admin attempts -> 6th returns 429
  for (let i = 0; i < 5; i++) {
    r = await invokeHttp(server, 'GET', '/api/admin/overview', {
      headers: { 'x-admin-username': 'bi0634278', 'x-admin-password': 'wrong' }
    });
    assert.equal(r.status, 401);
  }
  r = await invokeHttp(server, 'GET', '/api/admin/overview', {
    headers: { 'x-admin-username': 'bi0634278', 'x-admin-password': 'test-admin-pw' }
  });
  assert.equal(r.status, 429);
});

test('Customer Web Portal serves HTML and registers without consuming device slots', async () => {
  const { server } = createTestApp();

  let r = await invokeHttp(server, 'GET', '/');
  assert.equal(r.status, 200);
  assert.ok(r.text.includes('JS TOOL'));

  r = await invokeHttp(server, 'POST', '/api/albion-auth/register', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'webuser', password: 'secret123', skipDeviceBind: true }
  });
  assert.equal(r.status, 201);
  assert.equal(r.json.devices.length, 0);
  assert.ok(r.json.token);

  r = await invokeHttp(server, 'POST', '/api/albion-auth/verify', {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${r.json.token}` },
    body: {}
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.username, 'webuser');
});

test('Discord HTTP Interactions Endpoint verifies Ed25519 and replies directly to /setup-scout', async () => {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const spkiDer = publicKey.export({ format: 'der', type: 'spki' });
  const pubHex = spkiDer.subarray(spkiDer.length - 32).toString('hex');

  const { server } = createAppServer({ adminUsername: 'bi0634278', adminPassword: 'test-admin-pw', discordPublicKey: pubHex });

  const pingBody = JSON.stringify({ type: 1 });
  const ts = String(Math.floor(Date.now() / 1000));
  const pingSig = crypto.sign(null, Buffer.from(`${ts}${pingBody}`, 'utf8'), privateKey).toString('hex');

  let r = await invokeHttp(server, 'POST', '/api/discord/interactions', {
    headers: { 'Content-Type': 'application/json', 'x-signature-ed25519': pingSig, 'x-signature-timestamp': ts },
    body: pingBody
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.type, 1);

  const cmdBody = JSON.stringify({
    type: 2,
    guild_id: '999888777',
    member: { user: { username: 'leaderA' } },
    data: {
      name: 'setup-scout',
      options: [
        { name: 'channel', value: '111222333' },
        { name: 'guild_name', value: 'Guild A' }
      ]
    }
  });
  const cmdSig = crypto.sign(null, Buffer.from(`${ts}${cmdBody}`, 'utf8'), privateKey).toString('hex');
  r = await invokeHttp(server, 'POST', '/api/discord/interactions', {
    headers: { 'Content-Type': 'application/json', 'x-signature-ed25519': cmdSig, 'x-signature-timestamp': ts },
    body: cmdBody
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.type, 4);
  assert.ok(r.json.data.content.includes('RM-'));
});

test('MoMo payment order creation and auto-webhook VIP activation', async () => {
  const { server, store } = createTestApp();

  // Admin configures MoMo phone & name
  let r = await invokeHttp(server, 'POST', '/api/admin/payment-config', {
    headers: { 'Content-Type': 'application/json', 'x-admin-username': 'bi0634278', 'x-admin-password': 'test-admin-pw' },
    body: { momoPhone: '0901234567', momoName: 'NGUYEN VAN A', vip30Price: 99000 }
  });
  assert.equal(r.status, 200);
  const webhookSecret = store.getPaymentConfig().webhookSecret;

  // Customer registers
  r = await invokeHttp(server, 'POST', '/api/albion-auth/register', {
    headers: { 'Content-Type': 'application/json' },
    body: { username: 'buyer1', password: 'secret123', skipDeviceBind: true }
  });
  assert.equal(r.status, 201);
  const token = r.json.token;

  // Customer creates VIP 30-day MoMo order
  r = await invokeHttp(server, 'POST', '/api/payments/create-order', {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: { planId: 'vip30' }
  });
  assert.equal(r.status, 201);
  const orderCode = r.json.order.orderCode;
  assert.equal(r.json.order.amount, 99000);
  assert.equal(r.json.order.status, 'pending');

  // Auto-webhook receives MoMo notification text -> auto-activates VIP 30 days
  r = await invokeHttp(server, 'POST', `/api/payments/webhook?secret=${webhookSecret}`, {
    headers: { 'Content-Type': 'application/json' },
    body: { text: `Ban vua nhan duoc 99,000d tu NGUYEN VAN B. Noi dung: ${orderCode}`, amount: 99000 }
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.order.status, 'paid');
  assert.ok(r.json.order.issuedKey && r.json.order.issuedKey.startsWith('JS-30D-'));

  // Verify customer VIP is now active (>= 30 days)
  r = await invokeHttp(server, 'POST', '/api/albion-auth/verify', {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: {}
  });
  assert.equal(r.status, 200);
  assert.equal(r.json.active, true);
  assert.ok(r.json.expiresAtMs > Date.now() + 29 * 86400_000);
});
