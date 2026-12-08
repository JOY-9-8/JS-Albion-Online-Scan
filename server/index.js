const http = require('http');
const { Readable } = require('stream');

const PORT = Number(process.env.PORT || 3000);
const REPO = process.env.GITHUB_REPO || 'JOY-9-8/JS-Albion-Online-Scan';
const JOY_BOT_URL = (process.env.JOY_BOT_URL || 'https://discord-js-fhcu.onrender.com').trim().replace(/\/+$/, '');
let cachedRelease = { fetchedAt: 0, data: null };

async function fetchLatestRelease() {
  const now = Date.now();
  if (cachedRelease.data && now - cachedRelease.fetchedAt < 60_000) {
    return cachedRelease.data;
  }
  const ghToken = (process.env.GITHUB_RELEASE_TOKEN || process.env.GITHUB_TOKEN || '').trim();
  const headers = {
    Accept: 'application/vnd.github+json',
    'User-Agent': 'Albion-Scan-OTA'
  };
  if (ghToken) headers.Authorization = `Bearer ${ghToken}`;

  const resp = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers,
    signal: AbortSignal.timeout(10_000)
  });
  if (!resp.ok) {
    throw new Error(`GitHub Release trả lỗi HTTP ${resp.status}`);
  }
  const data = await resp.json();
  cachedRelease = { fetchedAt: now, data };
  return data;
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
      'Access-Control-Allow-Headers': 'Content-Type, x-api-key'
    });
    res.end();
    return;
  }

  if (req.url === '/' || req.url === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({
      status: 'ok',
      service: 'JS-Albion-Online-Scan-Server',
      uptimeSeconds: Math.floor(process.uptime())
    }));
    return;
  }

  if (req.method === 'GET' && req.url === '/api/scan-config') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({
      ok: true,
      eventCodes: {
        healthUpdate: 6,
        newCharacter: 29,
        updateMoney: 81,
        updateFame: 82,
        updateReSpecPoints: 84,
        partyJoined: 230,
        partyPlayerJoined: 232,
        otherGrabbedLoot: 278
      },
      opCodes: {
        join: 2,
        changeCluster: 41,
        auctionGetOffers: 81,
        auctionGetRequests: 82
      }
    }));
    return;
  }

  const selfBase = (process.env.RENDER_EXTERNAL_URL || `http://${req.headers.host || 'localhost'}`).replace(/\/+$/, '');

  if (req.method === 'GET' && req.url === '/api/app-update/latest') {
    try {
      const rel = await fetchLatestRelease();
      const name = String(rel?.name || '');
      const m = name.match(/v?(\d+\.\d+\.\d+)/);
      const latestVersion = m ? m[1] : '';
      res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({
        ok: true,
        latestVersion,
        name,
        downloadUrl: `${selfBase}/api/app-update/download?asset=JS-Albion-Online-Scan.apk`
      }));
    } catch (err) {
      res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ ok: false, error: err.message }));
    }
    return;
  }

  if (req.method === 'GET' && req.url.startsWith('/api/app-update/download')) {
    try {
      const parsedUrl = new URL(req.url, 'http://localhost');
      const assetName = String(parsedUrl.searchParams.get('asset') || 'JS-Albion-Online-Scan.apk').trim();
      const allowed = new Set(['JS-Albion-Online-Scan.apk', 'JS-Albion-Online-Scan.ipa', 'JS-Albion-PC-Scanner.exe']);
      if (!allowed.has(assetName)) {
        res.writeHead(400, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end(JSON.stringify({ ok: false, error: 'Tên file không hợp lệ.' }));
        return;
      }
      const rel = await fetchLatestRelease();
      const asset = (rel?.assets || []).find(a => a?.name === assetName);
      if (!asset?.url) {
        res.writeHead(404, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end(JSON.stringify({ ok: false, error: `Không tìm thấy ${assetName}` }));
        return;
      }
      const ghToken = (process.env.GITHUB_RELEASE_TOKEN || process.env.GITHUB_TOKEN || '').trim();
      const headers = { Accept: 'application/octet-stream', 'User-Agent': 'Albion-Scan-OTA' };
      if (ghToken) headers.Authorization = `Bearer ${ghToken}`;

      const assetResp = await fetch(asset.url, { headers, redirect: 'manual', signal: AbortSignal.timeout(15_000) });
      const loc = assetResp.headers.get('location');
      if (loc) {
        res.writeHead(302, { Location: loc });
        res.end();
        return;
      }
      if (!assetResp.ok || !assetResp.body) {
        res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end(JSON.stringify({ ok: false, error: `HTTP ${assetResp.status}` }));
        return;
      }
      res.writeHead(200, {
        'Content-Type': 'application/octet-stream',
        'Content-Disposition': `attachment; filename="${assetName}"`
      });
      Readable.fromWeb(assetResp.body).pipe(res);
    } catch (err) {
      res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ ok: false, error: err.message }));
    }
    return;
  }

  // Forward /api/albion-* and /api/debug-packet to JOY Bot Server so data stays 100% synced
  if (req.url.startsWith('/api/albion-') || req.url.startsWith('/api/debug-packet')) {
    const chunks = [];
    req.on('data', c => chunks.push(c));
    req.on('end', async () => {
      try {
        const body = chunks.length > 0 ? Buffer.concat(chunks) : undefined;
        const headers = {};
        if (req.headers['content-type']) headers['content-type'] = req.headers['content-type'];
        if (req.headers['x-api-key']) headers['x-api-key'] = req.headers['x-api-key'];
        const upstream = await fetch(`${JOY_BOT_URL}${req.url}`, {
          method: req.method,
          headers,
          body: req.method === 'GET' || req.method === 'HEAD' ? undefined : body,
          signal: AbortSignal.timeout(15_000)
        });
        const respBuf = Buffer.from(await upstream.arrayBuffer());
        res.writeHead(upstream.status, {
          'Content-Type': upstream.headers.get('content-type') || 'application/json; charset=utf-8'
        });
        res.end(respBuf);
      } catch (err) {
        res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end(JSON.stringify({ ok: false, error: err.message }));
      }
    });
    return;
  }

  res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('Not Found');
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`🌐 JS-Albion-Online-Scan Server listening on ${PORT}`);
});
