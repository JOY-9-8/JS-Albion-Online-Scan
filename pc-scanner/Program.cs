using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using PacketDotNet;
using SharpPcap;

namespace JSAlbionPcScanner;

internal static class Program
{
    private const int Port = 8787;

    private static async Task Main()
    {
        Console.OutputEncoding = Encoding.UTF8;
        Console.Title = "JS Albion Online Scan — PC Hotspot Scanner";
        Console.WriteLine("==========================================================");
        Console.WriteLine("   JS ALBION ONLINE SCAN · PC HOTSPOT SCANNER (iOS/PC)   ");
        Console.WriteLine("==========================================================");

        var engine = new PcEngine();
        engine.Initialize();
        Console.WriteLine("[OK] Da nap 12,255 vat pham + 1,427 map Open World & Ava Road.");

        var openDevices = new List<ILiveDevice>();
        try
        {
            var devices = CaptureDeviceList.Instance;
            if (devices.Count == 0)
            {
                Console.WriteLine("[LOI] Khong tim thay card mang nao! Hay cai Npcap (https://npcap.com) roi chay lai.");
            }
            else
            {
                foreach (var dev in devices)
                {
                    try
                    {
                        dev.OnPacketArrival += (_, e) =>
                        {
                            try
                            {
                                var raw = e.GetPacket();
                                var pkt = Packet.ParsePacket(raw.LinkLayerType, raw.Data);
                                var udp = pkt.Extract<UdpPacket>();
                                if (udp == null) return;
                                int sp = udp.SourcePort, dp = udp.DestinationPort;
                                if ((sp is >= 5055 and <= 5058) || (dp is >= 5055 and <= 5058))
                                {
                                    var payload = udp.PayloadData;
                                    if (payload != null && payload.Length >= 12)
                                        engine.FeedUdpPayload(payload);
                                }
                            }
                            catch { }
                        };
                        dev.Open(DeviceModes.Promiscuous, 100);
                        dev.Filter = "udp port 5055 or udp port 5056 or udp port 5058";
                        dev.StartCapture();
                        openDevices.Add(dev);
                    }
                    catch { }
                }
                Console.WriteLine($"[OK] Dang lang nghe thu dong UDP 5055-5058 tren {openDevices.Count} card mang (bao gom Mobile Hotspot).");
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[LOI NPCAP] {ex.Message}");
            Console.WriteLine("-> Hay cai Npcap (https://npcap.com/#download) tich 'Install Npcap in WinPcap API-compatible Mode' roi chay lai!");
        }

        var ips = GetLocalIPv4s();
        Console.WriteLine();
        Console.WriteLine("HUONG DAN KET NOI TREN IPHONE / IPAD:");
        Console.WriteLine("  1. Bat 'Mobile Hotspot' tren Windows PC -> cho iPhone/iPad bat Wi-Fi do.");
        Console.WriteLine("  2. Mo app JS Albion Scan tren iOS -> chon che do 'PC Hotspot' -> bam KET NOI PC.");
        Console.WriteLine("  3. Dia chi IP PC cua ban (mac dinh Hotspot la 192.168.137.1:8787):");
        foreach (var ip in ips)
            Console.WriteLine($"     -> http://{ip}:{Port}");
        Console.WriteLine();
        Console.WriteLine("[OK] Dang chay may chu API cong 8787... (Bam Ctrl+C de thoat)");

        var cts = new CancellationTokenSource();
        Console.CancelKeyPress += (_, e) => { e.Cancel = true; cts.Cancel(); };

        await RunHttpServerAsync(engine, cts.Token);

        foreach (var dev in openDevices)
        {
            try { dev.StopCapture(); dev.Close(); } catch { }
        }
    }

    private static List<string> GetLocalIPv4s()
    {
        var list = new List<string>();
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ua.Address))
                        list.Add(ua.Address.ToString());
                }
            }
        }
        catch { }
        return list.OrderByDescending(ip => ip.StartsWith("192.168.137.")).Distinct().ToList();
    }

    private static async Task RunHttpServerAsync(PcEngine engine, CancellationToken ct)
    {
        var listener = new TcpListener(IPAddress.Any, Port);
        listener.Start();
        try
        {
            while (!ct.IsCancellationRequested)
            {
                var client = await listener.AcceptTcpClientAsync(ct);
                _ = Task.Run(() => HandleClientAsync(client, engine), ct);
            }
        }
        catch (OperationCanceledException) { }
        finally { listener.Stop(); }
    }

    private static async Task HandleClientAsync(TcpClient client, PcEngine engine)
    {
        using (client)
        {
            try
            {
                client.ReceiveTimeout = 3000;
                client.SendTimeout = 3000;
                using var stream = client.GetStream();
                var buf = new byte[4096];
                int read = await stream.ReadAsync(buf);
                if (read <= 0) return;

                string reqText = Encoding.UTF8.GetString(buf, 0, read);
                var firstLine = reqText.Split("\r\n", StringSplitOptions.None)[0].Split(' ');
                if (firstLine.Length < 2) return;
                string method = firstLine[0].ToUpperInvariant();
                string path = firstLine[1].Split('?')[0];

                if (method == "OPTIONS")
                {
                    await WriteResponseAsync(stream, 204, "text/plain", "");
                    return;
                }

                if (path == "/api/snapshot")
                {
                    string json = JsonSerializer.Serialize(engine.BuildSnapshot());
                    await WriteResponseAsync(stream, 200, "application/json; charset=utf-8", json);
                }
                else if (path == "/api/reset")
                {
                    engine.ResetSession();
                    await WriteResponseAsync(stream, 200, "application/json; charset=utf-8", "{\"ok\":true}");
                }
                else if (path == "/api/clear-map")
                {
                    engine.ClearAvaLinks();
                    await WriteResponseAsync(stream, 200, "application/json; charset=utf-8", "{\"ok\":true}");
                }
                else if (path == "/api/check-bot")
                {
                    bool? explicitVal = firstLine[1].Contains("enabled=true", StringComparison.OrdinalIgnoreCase) ? true
                        : firstLine[1].Contains("enabled=false", StringComparison.OrdinalIgnoreCase) ? false : null;
                    bool state = engine.ToggleCheckBot(explicitVal);
                    await WriteResponseAsync(stream, 200, "application/json; charset=utf-8", $"{{\"ok\":true,\"enabled\":{(state ? "true" : "false")}}}");
                }
                else
                {
                    await WriteResponseAsync(stream, 200, "text/html; charset=utf-8", WebDashboardHtml);
                }
            }
            catch { }
        }
    }

    private static async Task WriteResponseAsync(NetworkStream stream, int code, string contentType, string body)
    {
        var bodyBytes = Encoding.UTF8.GetBytes(body);
        var header = $"HTTP/1.1 {code} OK\r\nContent-Type: {contentType}\r\nContent-Length: {bodyBytes.Length}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n";
        var headerBytes = Encoding.ASCII.GetBytes(header);
        await stream.WriteAsync(headerBytes);
        if (bodyBytes.Length > 0) await stream.WriteAsync(bodyBytes);
    }

    private const string WebDashboardHtml = """
<!doctype html>
<html lang="vi">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>JS Albion Online Scan — Live Dashboard</title>
<style>
body{background:#090D16;color:#F8FAFC;font-family:-apple-system,Segoe UI,sans-serif;margin:0;padding:16px}
.card{background:#131B2E;border:1px solid #D4AF37;border-radius:14px;padding:14px;margin-bottom:12px}
h2{margin:0 0 8px;color:#D4AF37;font-size:16px}
pre{white-space:pre-wrap;margin:0;font-family:inherit;font-size:13px;line-height:1.5}
button{background:#D4AF37;color:#090D16;border:0;border-radius:8px;padding:8px 14px;font-weight:700;cursor:pointer}
</style>
</head>
<body>
<div class="card"><h2>🟢 JS ALBION SCAN · PC HOTSPOT LIVE</h2><div id="status">Đang kết nối...</div></div>
<div class="card"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><h2 style="margin:0">⚔️ DPS METER (PARTY)</h2><button id="btnCopyDps" onclick="copyPartyDps()" style="background:#0F766E;color:#fff;padding:5px 10px;font-size:12px">📋 Sao chép DPS</button></div><pre id="dps">Chưa có dữ liệu Dame / Heal của Party.</pre></div>
<div class="card"><h2>🏰 FARM RUN · RƯƠNG · FAME · LOOT</h2><pre id="farm"></pre></div>
<div class="card"><h2>⛏️ GATHER</h2><pre id="gather"></pre></div>
<div class="card">
  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;flex-wrap:wrap;gap:6px">
    <h2 style="margin:0">🔥 FLIP CHỢ (ALBION DATA + JOY)</h2>
    <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center">
      <select id="flipBuy" style="background:#090D16;color:#fff;border:1px solid #334155;border-radius:6px;padding:4px 8px">
        <option>Bridgewatch</option><option>Fort Sterling</option><option>Lymhurst</option><option>Martlock</option><option selected>Thetford</option><option>Caerleon</option><option>Brecilien</option>
      </select>
      <span>→</span>
      <select id="flipSell" style="background:#090D16;color:#fff;border:1px solid #334155;border-radius:6px;padding:4px 8px">
        <option>Bridgewatch</option><option selected>Fort Sterling</option><option>Lymhurst</option><option>Martlock</option><option>Thetford</option><option>Caerleon</option><option>Brecilien</option><option>Black Market</option>
      </select>
      <select id="flipSort" style="background:#090D16;color:#F3D77D;border:1px solid #334155;border-radius:6px;padding:4px 8px">
        <option value="profit_desc">💰 Giá cao đến thấp</option>
        <option value="newest">⏱️ Mới update gần nhất</option>
      </select>
      <button onclick="scanFlip()" style="padding:5px 12px;font-size:12px">🔍 Quét Flip</button>
    </div>
  </div>
  <div id="flipStatus" style="font-size:12px;color:#94A3B8;margin-bottom:6px">Chọn 2 thành phố rồi bấm Quét Flip.</div>
  <div id="flipList" style="font-size:12.5px"></div>
</div>
<div class="card"><h2>🗺️ MAP & AVA ROAD</h2><pre id="map"></pre></div>
<div class="card"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><h2 style="margin:0">🔍 PARTY & CHECK (INSPECT)</h2><button id="btnCheckBot" onclick="fetch('/api/check-bot',{method:'POST'}).then(()=>tick())" style="background:#334155;color:#fff;padding:5px 10px;font-size:12px">🤖 Bot: OFF</button></div><div id="partyRoster" style="font-size:13px;margin-bottom:8px"></div><div id="checkList" style="font-size:13px;color:#94A3B8">Bấm Inspect vào người chơi địch trong game để lưu Tên, Guild, IP & Est tại đây.</div></div>
<div id="quickAlert" style="display:none;background:#7C2D12;border:1px solid #F59E0B;color:#FEF08A;border-radius:10px;padding:10px;margin-bottom:10px;font-size:13px;font-weight:700"></div>
<button onclick="fetch('/api/reset',{method:'POST'})">Rest phiên</button>
<script>
const fmt=n=>(n||0).toLocaleString('en-US');
let lastSnap=null;
function buildPartyDpsReport(s){
  const party=(s&&s.partyDps)||[];
  const list=party.length?party:((s&&s.otherDps)||[]);
  if(!list.length) return '';
  const totalDmg=Math.max(1,list.reduce((a,m)=>a+(m.damage||0),0));
  const totalDps=list.reduce((a,m)=>a+(m.dps||0),0);
  const totalHeal=list.reduce((a,m)=>a+(m.healing||0),0);
  const sec=Math.max(1,s.combatSeconds||1);
  const mm=String(Math.floor(sec/60)).padStart(2,'0');
  const ss=String(sec%60).padStart(2,'0');
  const title=party.length?'DPS PARTY':'DPS METER';
  const lines=[title,`Time: ${mm}:${ss}`];
  list.forEach(m=>{
    const pct=Math.floor(((m.damage||0)*100)/totalDmg);
    const heal=m.healing>0?` | Heal: ${fmt(m.healing)} (${fmt(m.hps)}/s)`:'';
    lines.push(`${m.name}: ${m.role||'DPS'} - ${fmt(m.damage)} (${fmt(m.dps)}/s | ${pct}%)${heal}`);
  });
  const healSum=totalHeal>0?` | Heal Total: ${fmt(totalHeal)}`:'';
  lines.push(`Dame Total: ${fmt(list.reduce((a,m)=>a+(m.damage||0),0))} (${fmt(totalDps)}/s)${healSum}`);
  return lines.join('\n');
}
async function copyPartyDps(){
  const txt=buildPartyDpsReport(lastSnap);
  const btn=document.getElementById('btnCopyDps');
  if(!txt){btn.textContent='⚠️ Chưa có DPS';setTimeout(()=>btn.textContent='📋 Sao chép DPS',1500);return;}
  try{await navigator.clipboard.writeText(txt);btn.textContent='✅ Đã sao chép!';setTimeout(()=>btn.textContent='📋 Sao chép DPS',2000);}catch(e){}
}
async function tick(){
  try{
    const s=await (await fetch('/api/snapshot')).json();
    lastSnap=s;
    document.getElementById('status').textContent=`🏙️ ${s.currentCity} · 📡 UDP: ${fmt(s.packetsScanned)} · ☁️ Bot: ${fmt(s.pricesUploaded)} giá`;
    const p=s.partyDps||[];
    document.getElementById('dps').textContent=p.length?p.map((m,i)=>`${i+1}. ${m.name}: ⚔️${fmt(m.damage)} (${fmt(m.dps)}/s · ${m.pct}%)${m.healing>0?` | 💚${fmt(m.healing)}`:''}`).join('\n'):'Chưa có dữ liệu Dame / Heal của Party.';
    const farmLines=[];
    if(s.currentFarmRun){
      const r=s.currentFarmRun;
      const sec=Math.max(1,Math.floor(((r.exitedAtMs||Date.now())-r.enteredAtMs)/1000));
      farmLines.push(`🏰 Đang farm: ${r.clusterName} (${r.zoneType}) · ⏱️ ${Math.floor(sec/60)}m${sec%60}s`);
      farmLines.push(`   ⭐ +${fmt(r.fame)} Fame · 💰 +${fmt(r.silver)} Silver · 📦 ${r.chestCount} Rương · 🎒 ${r.lootCount} Loot`);
    }
    if((s.farmRunHistory||[]).length){
      farmLines.push(`📜 Chuyến gần đây (${s.farmRunHistory.length}):`);
      s.farmRunHistory.slice(0,3).forEach(r=>{
        const sec=Math.max(1,Math.floor((r.exitedAtMs-r.enteredAtMs)/1000));
        farmLines.push(`• [${r.timeText}] ${r.clusterName} (${Math.floor(sec/60)}m${sec%60}s): ⭐${fmt(r.fame)} · 💰${fmt(r.silver)} · 📦${r.chestCount}`);
      });
    }
    const chests=(s.chestLog||[]).filter(c=>c.quality!=='PENDING');
    const totalChestProf=chests.reduce((a,c)=>a+(c.estimatedProfit||0),0);
    farmLines.push(`📦 Chest: 🟢${s.chestGreen} 🔵${s.chestBlue} 🟣${s.chestPurple} 🟡${s.chestGold}${totalChestProf>0?` · 💰 ~${fmt(totalChestProf)}`:''}`);
    if(chests.length&&chests[0].estimatedProfit>0){
      farmLines.push(`✨ Rương mới nhất: ${chests[0].chestColor} (${chests[0].chestType}) → ${chests[0].qualityLabel} · 💰 ~${fmt(chests[0].estimatedProfit)} Silver`);
    }
    farmLines.push(`🔴 Fame Đỏ: ${fmt(s.redFame)} · 🟡 Fame Vàng: ${fmt(s.yellowFame)} · ⚡ ${fmt(s.famePerHour)}/h`);
    farmLines.push(`💰 Silver: ${fmt(s.silverGained)} (${fmt(s.silverPerHour)}/h) · 🎒 Self Loot: ${(s.selfLoot||[]).length}`);
    document.getElementById('farm').textContent=farmLines.join('\n');
    document.getElementById('gather').textContent=
      `⛏️ Đã thu hoạch: ${fmt(s.gatherCount)} · ⭐ Fame: ${fmt(s.gatherFame)}\n`+
      `💵 Profit: ${fmt(s.gatherProfit)} Silver · 📈 ${fmt(s.gatherProfitPerHour)} Silver/h`;
    document.getElementById('map').textContent=s.mapSummaryText||'';
    const pr=s.partyRoster||[];
    document.getElementById('partyRoster').innerHTML=pr.length?`<div style="color:#93C5FD;font-weight:700;margin-bottom:4px">👥 Party (${pr.length}):</div>`+pr.map(m=>{const icons=(m.equipmentUniqueNames||[]).map(u=>`<img src="https://render.albiononline.com/v1/item/${encodeURIComponent(u)}.png?size=64" style="width:24px;height:24px;margin-right:3px;border-radius:4px;background:#090D16">`).join('');return `<div style="padding:5px 8px;background:#090D16;border-radius:6px;margin-bottom:4px"><div style="display:flex;justify-content:space-between"><span>👤 ${m.name} · ${m.roleLabel}</span><span style="color:#FDE047">⚡ ${m.itemPower>0?fmt(m.itemPower)+' IP':'-- IP'}</span></div>${icons?`<div style="margin-top:3px">${icons}</div>`:''}</div>`;}).join(''):'';
    const cl=s.checkLog||[];
    const cb=document.getElementById('btnCheckBot');
    if(cb){cb.textContent=s.checkBotEnabled?'🤖 Bot: ON':'🤖 Bot: OFF';cb.style.background=s.checkBotEnabled?'#15803D':'#334155';}
    document.getElementById('checkList').innerHTML=cl.length?cl.map(c=>{
      const ally=c.allianceName?`[${c.allianceName}] `:'';
      const guild=c.guildName?`${ally}${c.guildName}`:'Không Guild';
      const ip=c.itemPower>0?`${fmt(c.itemPower)} IP`:'-- IP';
      const gVal=c.estimatedGearValue>0?` · 💰 Est: ${fmt(c.estimatedGearValue)}`:'';
      const icons=(c.equipmentUniqueNames||[]).map(u=>`<img src="https://render.albiononline.com/v1/item/${encodeURIComponent(u)}.png?size=64" style="width:34px;height:34px;margin-right:4px;border-radius:5px;background:#090D16" title="${u}">`).join('');
      return `<div style="margin-bottom:8px;padding:8px;background:#090D16;border-radius:8px"><div style="color:#F3D77D;font-weight:700">👤 ${c.playerName} · 🛡️ ${guild}</div><div style="color:#E2E8F0;font-size:12px;margin:2px 0 5px">⚡ ${ip}${gVal}</div><div>${icons}</div></div>`;
    }).join(''):'Bấm Inspect vào người chơi trong game để lưu Tên - Guild - IP & icon gear tại đây.';
    const qa=s.quickCheckAlert;
    const qaEl=document.getElementById('quickAlert');
    if(qaEl){
      if(qa&&qa.playerName){
        const allyGuild=qa.allianceName&&qa.guildName?`[${qa.allianceName}] | ${qa.guildName}`:(qa.guildName||(qa.allianceName?`[${qa.allianceName}]`:'No Guild'));
        const ip=qa.itemPower>0?`${fmt(qa.itemPower)} IP`:'-- IP';
        const est=qa.estValue>0?` · 💰 ${fmt(qa.estValue)}`:'';
        const mapDir=qa.direction?`${qa.zoneName} | ${qa.direction}`:qa.zoneName;
        const icons=(qa.equipmentUniqueNames||[]).map(u=>`<img src="https://render.albiononline.com/v1/item/${encodeURIComponent(u)}.png?size=64" style="width:26px;height:26px;margin-right:3px;border-radius:4px;background:#090D16" title="${u}">`).join('');
        qaEl.innerHTML=`<div>Inspect : ${qa.playerName} · ${allyGuild} · ${ip}${est}</div>${icons?`<div style="margin:4px 0">${icons}</div>`:''}<div style="font-size:12px;color:#FDE68A">📍 ${mapDir}</div>`;
        qaEl.style.display='block';
      }else{
        qaEl.style.display='none';
      }
    }
  }catch(e){}
}
async function scanFlip(){
  const b=document.getElementById('flipBuy').value;
  const s=document.getElementById('flipSell').value;
  const sort=document.getElementById('flipSort').value;
  const st=document.getElementById('flipStatus');
  if(b===s){st.textContent='⚠️ Chọn 2 thành phố khác nhau!';return;}
  st.textContent=`⏳ Đang quét ${b} → ${s}...`;
  try{
    const res=await fetch(`https://joy-6apy.onrender.com/api/albion-flip?buyCity=${encodeURIComponent(b)}&sellCity=${encodeURIComponent(s)}&sort=${sort}`,{headers:{'x-api-key':'0634278'}});
    const data=await res.json();
    const items=data.items||[];
    st.textContent=`✅ Tìm thấy ${items.length} món (${b} → ${s})`;
    document.getElementById('flipList').innerHTML=items.slice(0,30).map(it=>{
      const sign=it.profit>=0?'+':'';
      const col=it.profit>=0?'#4ADE80':'#F87171';
      return `<div style="display:flex;align-items:center;gap:8px;padding:6px;background:#090D16;border-radius:7px;margin-bottom:5px"><img src="https://render.albiononline.com/v1/item/${encodeURIComponent(it.itemId)}.png?size=64" style="width:30px;height:30px"><div><div style="color:#F3D77D;font-weight:700">${it.label}</div><div style="color:#CBD5E1;font-size:11.5px">🛒 ${it.buyCity}: Bán ${fmt(it.buySellPrice)}${it.buyBuyPrice>0?' | Mua '+fmt(it.buyBuyPrice):''} → 💰 ${it.sellCity}: Mua ${it.sellBuyPrice>0?fmt(it.sellBuyPrice):'--'}${it.sellSellPrice>0?' | Bán '+fmt(it.sellSellPrice):''}</div><div style="color:${col};font-weight:700;font-size:11.5px">Lãi: ${sign}${fmt(it.profit)} Silver (${sign}${it.roi}%)</div></div></div>`;
    }).join('');
  }catch(e){st.textContent='⚠️ Lỗi tải Flip.';}
}
setInterval(tick,1000);tick();
</script>
</body>
</html>
""";
}
