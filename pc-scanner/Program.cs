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
<div class="card"><h2>⛏️ GATHER · 🎒 LOOT · 📦 CHEST · ⭐ FAME</h2><pre id="stats"></pre></div>
<div class="card"><h2>🗺️ MAP & AVA ROAD</h2><pre id="map"></pre></div>
<button onclick="fetch('/api/reset',{method:'POST'})">Rest phiên</button>
<script>
const fmt=n=>(n||0).toLocaleString('en-US');
async function tick(){
  try{
    const s=await (await fetch('/api/snapshot')).json();
    document.getElementById('status').textContent=`🏙️ ${s.currentCity} · 📡 UDP: ${fmt(s.packetsScanned)} · ☁️ Bot: ${fmt(s.pricesUploaded)}`;
    document.getElementById('stats').textContent=
      `⛏️ Đã thu hoạch: ${fmt(s.gatherCount)} · Fame Gather: ${fmt(s.gatherFame)} · Profit: ${fmt(s.gatherProfit)} (${fmt(s.gatherProfitPerHour)}/h)\n`+
      `📦 Chest: 🟢${s.chestGreen} 🔵${s.chestBlue} 🟣${s.chestPurple} 🟡${s.chestGold}\n`+
      `🔴 Fame Đỏ: ${fmt(s.redFame)} · 🟡 Fame Vàng: ${fmt(s.yellowFame)} · ⚡ ${fmt(s.famePerHour)}/h\n`+
      `💰 Silver: ${fmt(s.silverGained)} (${fmt(s.silverPerHour)}/h) · 🎒 Self Loot: ${(s.selfLoot||[]).length}`;
    document.getElementById('map').textContent=s.mapSummaryText||'';
  }catch(e){}
}
setInterval(tick,1000);tick();
</script>
</body>
</html>
""";
}
