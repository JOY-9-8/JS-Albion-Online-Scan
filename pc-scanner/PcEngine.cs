using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Reflection;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace JSAlbionPcScanner;

public sealed class GatherItemDto
{
    [JsonPropertyName("uniqueName")] public string UniqueName { get; set; } = "";
    [JsonPropertyName("displayName")] public string DisplayName { get; set; } = "";
    [JsonPropertyName("quantity")] public long Quantity { get; set; }
    [JsonPropertyName("estimatedValue")] public long EstimatedValue { get; set; }
}

public sealed class LootEntryDto
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("timeText")] public string TimeText { get; set; } = "";
    [JsonPropertyName("looter")] public string Looter { get; set; } = "";
    [JsonPropertyName("itemName")] public string ItemName { get; set; } = "";
    [JsonPropertyName("uniqueName")] public string UniqueName { get; set; } = "";
    [JsonPropertyName("quantity")] public int Quantity { get; set; }
    [JsonPropertyName("source")] public string Source { get; set; } = "";
    [JsonPropertyName("isSelf")] public bool IsSelf { get; set; }
}

public sealed class ChestEntryDto
{
    [JsonPropertyName("objectId")] public long ObjectId { get; set; }
    [JsonPropertyName("timeText")] public string TimeText { get; set; } = "";
    [JsonPropertyName("chestColor")] public string ChestColor { get; set; } = "";
    [JsonPropertyName("chestType")] public string ChestType { get; set; } = "";
    [JsonPropertyName("quality")] public string Quality { get; set; } = "";
    [JsonPropertyName("qualityLabel")] public string QualityLabel { get; set; } = "";
    [JsonPropertyName("zoneName")] public string ZoneName { get; set; } = "";
    [JsonPropertyName("estimatedProfit")] public long EstimatedProfit { get; set; }
    [JsonIgnore] public long LeftRangeAtMs { get; set; }
    [JsonIgnore] public Dictionary<string, (string UniqueName, int Qty)> LootedItems { get; } = new();
}

public sealed class CombatMemberDto
{
    [JsonPropertyName("id")] public long Id { get; set; }
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("isParty")] public bool IsParty { get; set; }
    [JsonPropertyName("damage")] public long Damage { get; set; }
    [JsonPropertyName("healing")] public long Healing { get; set; }
    [JsonPropertyName("dps")] public long Dps { get; set; }
    [JsonPropertyName("hps")] public long Hps { get; set; }
    [JsonPropertyName("pct")] public int Pct { get; set; }
    [JsonPropertyName("role")] public string Role { get; set; } = "DPS";
}

public sealed class CheckEntryDto
{
    [JsonPropertyName("guid")] public string Guid { get; set; } = "";
    [JsonPropertyName("timeText")] public string TimeText { get; set; } = "";
    [JsonPropertyName("playerName")] public string PlayerName { get; set; } = "";
    [JsonPropertyName("guildName")] public string GuildName { get; set; } = "";
    [JsonPropertyName("allianceName")] public string AllianceName { get; set; } = "";
    [JsonPropertyName("itemPower")] public int ItemPower { get; set; }
    [JsonPropertyName("equipmentUniqueNames")] public List<string> EquipmentUniqueNames { get; set; } = new();
    [JsonPropertyName("activeSpellUniqueNames")] public List<string> ActiveSpellUniqueNames { get; set; } = new();
    [JsonPropertyName("estimatedGearValue")] public long EstimatedGearValue { get; set; }
    [JsonPropertyName("zoneName")] public string ZoneName { get; set; } = "";
    [JsonPropertyName("direction")] public string Direction { get; set; } = "";
    [JsonIgnore] public long InspectEstValue { get; set; }
    [JsonIgnore] public long LeftRangeAtMs { get; set; }
}

public sealed class DailyRecordDto
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("gatherCount")] public long GatherCount { get; set; }
    [JsonPropertyName("gatherFame")] public long GatherFame { get; set; }
    [JsonPropertyName("fishingCount")] public long FishingCount { get; set; }
    [JsonPropertyName("fishingFame")] public long FishingFame { get; set; }
    [JsonPropertyName("gatherProfit")] public long GatherProfit { get; set; }
    [JsonPropertyName("redFame")] public long RedFame { get; set; }
    [JsonPropertyName("yellowFame")] public long YellowFame { get; set; }
    [JsonPropertyName("silverGained")] public long SilverGained { get; set; }
    [JsonPropertyName("lootCount")] public long LootCount { get; set; }
}

public sealed class FarmRunDto
{
    [JsonPropertyName("clusterName")] public string ClusterName { get; set; } = "";
    [JsonPropertyName("zoneType")] public string ZoneType { get; set; } = "";
    [JsonPropertyName("timeText")] public string TimeText { get; set; } = "";
    [JsonPropertyName("enteredAtMs")] public long EnteredAtMs { get; set; }
    [JsonPropertyName("exitedAtMs")] public long ExitedAtMs { get; set; }
    [JsonPropertyName("fame")] public long Fame { get; set; }
    [JsonPropertyName("silver")] public long Silver { get; set; }
    [JsonPropertyName("chestCount")] public int ChestCount { get; set; }
    [JsonPropertyName("lootCount")] public int LootCount { get; set; }
}

public sealed class PartyRosterDto
{
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("roleLabel")] public string RoleLabel { get; set; } = "⚔️ DPS";
    [JsonPropertyName("itemPower")] public int ItemPower { get; set; }
    [JsonPropertyName("weaponUniqueName")] public string WeaponUniqueName { get; set; } = "";
    [JsonPropertyName("equipmentUniqueNames")] public List<string> EquipmentUniqueNames { get; set; } = new();
}

public sealed class QuickCheckAlertDto
{
    [JsonPropertyName("playerName")] public string PlayerName { get; set; } = "";
    [JsonPropertyName("guildName")] public string GuildName { get; set; } = "";
    [JsonPropertyName("allianceName")] public string AllianceName { get; set; } = "";
    [JsonPropertyName("itemPower")] public int ItemPower { get; set; }
    [JsonPropertyName("estValue")] public long EstValue { get; set; }
    [JsonPropertyName("zoneName")] public string ZoneName { get; set; } = "";
    [JsonPropertyName("direction")] public string Direction { get; set; } = "";
    [JsonPropertyName("reporter")] public string Reporter { get; set; } = "";
    [JsonPropertyName("equipmentUniqueNames")] public List<string> EquipmentUniqueNames { get; set; } = new();
    [JsonPropertyName("receivedAtMs")] public long ReceivedAtMs { get; set; }
    [JsonPropertyName("eventType")] public string EventType { get; set; } = "inspect";
    [JsonPropertyName("killerName")] public string KillerName { get; set; } = "";
}

internal sealed class TrackedEnemy
{
    public long Id;
    public string Guid = "";
    public string Name = "";
    public string Guild = "";
    public string Alliance = "";
    public double PosX, PosY, SpawnDist;
    public bool HasPos;
    public int Ip;
    public List<string> Equip = new();
}

public sealed class LiveSnapshotDto
{
    [JsonPropertyName("isRunning")] public bool IsRunning { get; set; } = true;
    [JsonPropertyName("currentCity")] public string CurrentCity { get; set; } = "Đang nhận diện...";
    [JsonPropertyName("packetsScanned")] public long PacketsScanned { get; set; }
    [JsonPropertyName("pricesCaptured")] public long PricesCaptured { get; set; }
    [JsonPropertyName("pricesUploaded")] public long PricesUploaded { get; set; }
    [JsonPropertyName("lastSyncText")] public string LastSyncText { get; set; } = "Chưa gửi";
    [JsonPropertyName("lastLog")] public string LastLog { get; set; } = "PC Scanner đang lắng nghe gói tin Albion Online...";

    [JsonPropertyName("gatherCount")] public long GatherCount { get; set; }
    [JsonPropertyName("gatherFame")] public long GatherFame { get; set; }
    [JsonPropertyName("fishingCount")] public long FishingCount { get; set; }
    [JsonPropertyName("fishingFame")] public long FishingFame { get; set; }
    [JsonPropertyName("gatherProfit")] public long GatherProfit { get; set; }
    [JsonPropertyName("gatherProfitPerHour")] public long GatherProfitPerHour { get; set; }
    [JsonPropertyName("topGathered")] public List<GatherItemDto> TopGathered { get; set; } = new();

    [JsonPropertyName("selfLoot")] public List<LootEntryDto> SelfLoot { get; set; } = new();
    [JsonPropertyName("otherLoot")] public List<LootEntryDto> OtherLoot { get; set; } = new();

    [JsonPropertyName("chestGreen")] public long ChestGreen { get; set; }
    [JsonPropertyName("chestBlue")] public long ChestBlue { get; set; }
    [JsonPropertyName("chestPurple")] public long ChestPurple { get; set; }
    [JsonPropertyName("chestGold")] public long ChestGold { get; set; }
    [JsonPropertyName("chestLog")] public List<ChestEntryDto> ChestLog { get; set; } = new();

    [JsonPropertyName("redFame")] public long RedFame { get; set; }
    [JsonPropertyName("yellowFame")] public long YellowFame { get; set; }
    [JsonPropertyName("famePerHour")] public long FamePerHour { get; set; }
    [JsonPropertyName("silverGained")] public long SilverGained { get; set; }
    [JsonPropertyName("silverPerHour")] public long SilverPerHour { get; set; }
    [JsonPropertyName("elapsedMinutes")] public long ElapsedMinutes { get; set; }

    [JsonPropertyName("partyDps")] public List<CombatMemberDto> PartyDps { get; set; } = new();
    [JsonPropertyName("otherDps")] public List<CombatMemberDto> OtherDps { get; set; } = new();
    [JsonPropertyName("combatSeconds")] public long CombatSeconds { get; set; } = 1;

    [JsonPropertyName("currentFarmRun")] public FarmRunDto? CurrentFarmRun { get; set; }
    [JsonPropertyName("farmRunHistory")] public List<FarmRunDto> FarmRunHistory { get; set; } = new();
    [JsonPropertyName("partyRoster")] public List<PartyRosterDto> PartyRoster { get; set; } = new();
    [JsonPropertyName("quickCheckAlert")] public QuickCheckAlertDto? QuickCheckAlert { get; set; }
    [JsonPropertyName("remoteAlertBatch")] public List<QuickCheckAlertDto> RemoteAlertBatch { get; set; } = new();

    [JsonPropertyName("mapSummaryText")] public string MapSummaryText { get; set; } = "👉 Di chuyển qua 1 map bất kỳ để tự nhận diện & gợi ý đường thoát an toàn.";
    [JsonPropertyName("checkLog")] public List<CheckEntryDto> CheckLog { get; set; } = new();
    [JsonPropertyName("checkBotEnabled")] public bool CheckBotEnabled { get; set; }
    [JsonPropertyName("dailyHistory")] public List<DailyRecordDto> DailyHistory { get; set; } = new();
    [JsonPropertyName("updatedAtMs")] public long UpdatedAtMs { get; set; }
}

public sealed class PcEngine
{
    private sealed record ItemEntry(string UniqueName, string EnglishName);
    private sealed record GatherSpot(string Resource, bool IsLarge);
    private sealed record ZoneNode(string Id, string Name, string Type, string Tier, int G, int B, int Y, List<GatherSpot> Spots, List<string> Neighbors);
    private sealed record AvaLink(string FromId, string ToId, long DiscoveredAtMs, long ExpiresAtMs);
    private sealed record DiscoveredItem(int ItemIndex, int Quantity, long EstMarketValue);
    private sealed class LootContainer(long objId, List<long> slots) { public long ObjectId = objId; public List<long> Slots = slots; }
    private sealed class GatherStats(string uid, string name) { public string UniqueName = uid; public string DisplayName = name; public long Quantity; }
    private sealed class CombatStats(long id, string name, bool isParty) { public long Id = id; public string Name = name; public bool IsParty = isParty; public long Damage; public long Healing; public long ActiveCombatMs = 1000; public long LastActionMs; }
    private sealed class FragBuf(int total, int count) { public int TotalLength = total; public int FragCount = count; public Dictionary<int, byte[]> Chunks = new(); public long CreatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(); }

    private sealed record CachedPrice(long Price, long UpdatedAtMs, bool IsFromMarket);

    private static readonly HttpClient Http = CreateHttpClient();
    private static HttpClient CreateHttpClient()
    {
        var handler = new HttpClientHandler
        {
            AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate
        };
        var client = new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(8) };
        client.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", "JS-Albion-Online-Scan/2.13");
        return client;
    }

    private const string ServerUrl = "https://js-albion-online-scan-5vpc.onrender.com/api/albion-prices";
    private string _serverBaseUrl = "https://js-albion-online-scan-5vpc.onrender.com";
    private string _roomId = "";
    private string _roomSecret = "";
    private int _minIpFilter;
    private long _minSilverFilter;
    private bool _ignoreSameGuild = true;
    private string _customScoutPos = "";
    private readonly HashSet<string> _napTokens = new(StringComparer.OrdinalIgnoreCase);
    private readonly HashSet<string> _roomNapTokens = new(StringComparer.OrdinalIgnoreCase);

    public void UpdateRoomSettings(string serverUrl, string roomId, string roomSecret, int minIp, long minSilver, bool ignoreSameGuild, bool sendDiscord = true, string napList = "", string customScoutPos = "")
    {
        lock (_lock)
        {
            if (!string.IsNullOrWhiteSpace(serverUrl)) _serverBaseUrl = serverUrl.TrimEnd('/');
            _roomId = roomId.Trim().ToUpperInvariant();
            _roomSecret = roomSecret.Trim();
            _minIpFilter = Math.Max(0, minIp);
            _minSilverFilter = Math.Max(0, minSilver);
            _ignoreSameGuild = ignoreSameGuild;
            _customScoutPos = (customScoutPos ?? "").Trim();
            _checkBotEnabled = sendDiscord && _roomId.Length > 0 && _roomSecret.Length > 0;
            _napTokens.Clear();
            foreach (var part in (napList ?? "").Split(new[] { ',', ';', '\n' }, StringSplitOptions.RemoveEmptyEntries))
            {
                var t = part.Trim();
                if (t.Length > 0) _napTokens.Add(t);
            }
        }
    }

    public void SyncNapToRoomAsync(string napList)
    {
        string rId, rSec, sUrl, sGuild, sAlly;
        lock (_lock) { rId = _roomId; rSec = _roomSecret; sUrl = _serverBaseUrl; sGuild = _selfGuild; sAlly = _selfAlliance; }
        if (rId.Length == 0 || rSec.Length == 0) return;
        _ = Task.Run(async () =>
        {
            try
            {
                var payload = new { roomId = rId, roomSecret = rSec, selfGuild = sGuild, selfAlliance = sAlly, action = "set", guilds = napList ?? "", players = napList ?? "" };
                using var req = new HttpRequestMessage(HttpMethod.Post, $"{sUrl}/api/rooms/nap")
                {
                    Content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json")
                };
                await Http.SendAsync(req);
            }
            catch { }
        });
    }
    private const string ApiKey = "0634278";
    private const long ApiPriceTtlMs = 30L * 60L * 1000L;
    private const long MarketPriceTtlMs = 24L * 60L * 60L * 1000L;

    private readonly object _lock = new();
    private readonly Dictionary<int, ItemEntry> _items = new();
    private readonly Dictionary<int, string> _spells = new();
    private readonly ConcurrentDictionary<string, CachedPrice> _priceCache = new();
    private readonly ConcurrentDictionary<string, byte> _inFlightPrices = new();
    private readonly string _marketPriceFilePath = Path.Combine(AppContext.BaseDirectory, "js_albion_market_prices.json");

    private readonly Dictionary<string, ZoneNode> _zones = new();
    private readonly Dictionary<string, string> _zoneByName = new(StringComparer.OrdinalIgnoreCase);
    private readonly Dictionary<string, AvaLink> _avaLinks = new();
    private readonly HashSet<string> _brecilienZones = new();
    private readonly HashSet<string> _hideoutZones = new();
    private readonly Dictionary<string, string> _denByParent = new();
    private readonly Dictionary<string, (string Icon, string Title, long UnlockMs, long UpdatedMs)> _zoneObjectives = new();

    private readonly Dictionary<string, DailyRecordDto> _daily = new();
    private readonly string _dailyFilePath = Path.Combine(AppContext.BaseDirectory, "js_albion_daily_30d.json");
    private readonly string _sessionLogFilePath = Path.Combine(AppContext.BaseDirectory, "js_albion_session_logs.txt");

    private readonly ConcurrentDictionary<int, FragBuf> _frags = new();
    private readonly Dictionary<string, (string ItemId, string City, long Sell, long Buy)> _pendingPrices = new();

    private static readonly Dictionary<string, string> ClusterToCity = new()
    {
        ["0007"] = "Thetford", ["7"] = "Thetford", ["0301"] = "Thetford",
        ["1002"] = "Lymhurst", ["1301"] = "Lymhurst",
        ["2004"] = "Bridgewatch", ["2301"] = "Bridgewatch",
        ["3003"] = "Black Market", ["3005"] = "Caerleon",
        ["3008"] = "Martlock", ["3301"] = "Martlock",
        ["4002"] = "Fort Sterling", ["4301"] = "Fort Sterling",
        ["5003"] = "Brecilien", ["5000"] = "Brecilien"
    };

    private long _sessionStartMs = NowMs();
    private long _combatStartMs;
    private long _activeCombatMs;
    private long _lastCombatEventMs;
    private FarmRunDto? _currentFarmRun;
    private readonly List<FarmRunDto> _farmRunHistory = new();
    private QuickCheckAlertDto? _quickCheckAlert;
    private readonly Queue<QuickCheckAlertDto> _pendingRemoteAlerts = new();
    private long _lastQuickCheckCreatedAtMs;
    private long _lastKnownSilver = -1;
    private long _selfObjectId = -1;
    private string _selfName = "";
    private string _selfGuild = "";
    private string _selfAlliance = "";
    private string _selfInventoryGuid = "";
    private double _selfPosX, _selfPosY;
    private bool _hasSelfPos;
    private bool _checkBotEnabled;
    private readonly Dictionary<string, (long Ts, string Fp)> _checkBotSentMs = new();
    private readonly Dictionary<long, TrackedEnemy> _trackedEnemies = new();
    private string _lastAttackerName = "";
    private long _lastAttackerMs;
    private long _lastScoutDiedSentMs;
    private long _lastGatherMs;
    private long _lastFishMs;
    private long _lastKnownTotalFame;

    private string _currentCity = "Đang nhận diện...";
    private string _currentClusterId = "";
    private string _currentZoneName = "Đang nhận diện...";
    private string _currentZoneType = "OTHER";
    private string _lastSyncText = "Chưa gửi";
    private string _lastLog = "PC Hotspot Scanner sẵn sàng! Hãy kết nối iPhone/iPad vào Wi-Fi Hotspot và mở Albion Online.";

    private long _packetsScanned, _pricesCaptured, _pricesUploaded;
    private long _redFame, _yellowFame, _gatherFame, _gatherCount, _fishingCount, _fishingFame, _silverGained;
    private long _chestGreen, _chestBlue, _chestPurple, _chestGold;

    private readonly Dictionary<string, GatherStats> _gatherItems = new();
    private readonly List<LootEntryDto> _lootLog = new();
    private readonly List<ChestEntryDto> _chestLog = new();
    private readonly Dictionary<long, ChestEntryDto> _chestById = new();
    private readonly Dictionary<long, DiscoveredItem> _discoveredItems = new();
    private readonly Dictionary<long, string> _lootBodies = new();
    private readonly Dictionary<string, LootContainer> _containers = new();
    private readonly Dictionary<long, string> _lootContainerItems = new();
    private readonly Dictionary<long, long> _lootContainerObjIds = new();
    private long _lastOpenedChestId;
    private long _lastOpenedChestMs;
    private readonly Dictionary<string, long> _selfLootDedup = new();
    private readonly Dictionary<long, string> _playerNames = new();
    private readonly Dictionary<long, string> _playerGuids = new();
    private readonly Dictionary<string, (string Name, string Guild, string Alliance)> _playerProfilesByGuid = new();
    private readonly Dictionary<string, List<string>> _playerEquipByGuid = new();
    private readonly Dictionary<string, List<string>> _playerSpellsByGuid = new();
    private readonly Dictionary<string, int> _playerIpByGuid = new();
    private readonly List<CheckEntryDto> _checkLog = new();
    private readonly HashSet<string> _partyGuids = new();
    private readonly HashSet<string> _partyNames = new();
    private readonly Dictionary<long, CombatStats> _combatStats = new();

    private static long NowMs() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    private static string TimeNow() => DateTime.Now.ToString("HH:mm:ss");
    private static string TodayKey() => DateTime.Now.ToString("yyyy-MM-dd");

    public void Initialize()
    {
        LoadEmbeddedItems();
        LoadEmbeddedSpells();
        LoadEmbeddedWorldGraph();
        LoadDailyStats();
        LoadMarketPriceCache();
        _ = Task.Run(async () =>
        {
            while (true)
            {
                await Task.Delay(3000);
                await FlushMarketPricesAsync();
            }
        });
        _ = Task.Run(async () =>
        {
            while (true)
            {
                await Task.Delay(400);
                await PollRecentQuickChecksAsync();
            }
        });
    }

    private void LoadMarketPriceCache()
    {
        try
        {
            if (!File.Exists(_marketPriceFilePath)) return;
            var map = JsonSerializer.Deserialize<Dictionary<string, CachedPrice>>(File.ReadAllText(_marketPriceFilePath));
            if (map == null) return;
            long now = NowMs();
            foreach (var (k, v) in map)
                if (v.Price > 0 && now - v.UpdatedAtMs <= MarketPriceTtlMs) _priceCache[k] = v;
        }
        catch { }
    }

    private void SaveMarketPriceCache()
    {
        try
        {
            long now = NowMs();
            var toSave = _priceCache.Where(kv => kv.Value.IsFromMarket && kv.Value.Price > 0 && now - kv.Value.UpdatedAtMs <= MarketPriceTtlMs)
                .ToDictionary(kv => kv.Key, kv => kv.Value);
            File.WriteAllText(_marketPriceFilePath, JsonSerializer.Serialize(toSave));
        }
        catch { }
    }

    private long GetCachedPrice(string uid) => _priceCache.TryGetValue(uid, out var c) ? c.Price : 0L;

    private void LoadEmbeddedItems()
    {
        var asm = Assembly.GetExecutingAssembly();
        using var stream = asm.GetManifestResourceStream("items_index.tsv");
        if (stream == null) return;
        using var reader = new StreamReader(stream, Encoding.UTF8);
        while (reader.ReadLine() is { } line)
        {
            var p = line.Split('\t');
            if (p.Length >= 3 && int.TryParse(p[0], out int idx))
                _items[idx] = new ItemEntry(p[1], p[2]);
        }
    }

    private void LoadEmbeddedSpells()
    {
        var asm = Assembly.GetExecutingAssembly();
        using var stream = asm.GetManifestResourceStream("spells_index.tsv");
        if (stream == null) return;
        using var reader = new StreamReader(stream, Encoding.UTF8);
        while (reader.ReadLine() is { } line)
        {
            var p = line.Split('\t');
            if (p.Length >= 2 && int.TryParse(p[0], out int idx) && p[1].Length > 0)
                _spells[idx] = p[1].Trim();
        }
    }

    private void LoadEmbeddedWorldGraph()
    {
        var asm = Assembly.GetExecutingAssembly();
        using var stream = asm.GetManifestResourceStream("world_graph.tsv");
        if (stream == null) return;
        using var reader = new StreamReader(stream, Encoding.UTF8);
        while (reader.ReadLine() is { } line)
        {
            var p = line.Split('\t');
            if (p.Length < 3) continue;
            string id = p[0].Trim(), name = p[1].Trim(), type = p[2].Trim();
            string tier = p.Length > 3 ? p[3].Trim() : "";
            string meta = p.Length > 4 ? p[4].Trim() : "";
            string nRaw = p.Length > 5 ? p[5].Trim() : "";
            int g = 0, b = 0, y = 0;
            var spots = new List<GatherSpot>();
            if (!string.IsNullOrEmpty(meta))
            {
                var mp = meta.Split('|');
                foreach (var kv in mp[0].Split(','))
                {
                    var pair = kv.Split(':');
                    if (pair.Length == 2 && int.TryParse(pair[1], out int cnt))
                    {
                        if (pair[0] == "G") g = cnt;
                        else if (pair[0] == "B") b = cnt;
                        else if (pair[0] == "Y") y = cnt;
                    }
                }
                if (mp.Length > 1 && !string.IsNullOrEmpty(mp[1]))
                {
                    foreach (var kv in mp[1].Split(','))
                    {
                        var pair = kv.Split(':');
                        if (pair.Length == 2) spots.Add(new GatherSpot(pair[0], pair[1] == "L"));
                    }
                }
            }
            var neighbors = string.IsNullOrEmpty(nRaw) ? new List<string>() : nRaw.Split(',', StringSplitOptions.RemoveEmptyEntries).Select(s => s.Trim()).ToList();
            if (id.Length > 0 && name.Length > 0)
            {
                _zones[id] = new ZoneNode(id, name, type, tier, g, b, y, spots, neighbors);
                _zoneByName[name] = id;
                if (type == "DEN" && id.StartsWith("BLACKBANK-", StringComparison.Ordinal))
                {
                    var pid = id["BLACKBANK-".Length..];
                    if (pid.Length > 0) _denByParent[pid] = id;
                }
            }
        }
    }

    private void LoadDailyStats()
    {
        try
        {
            if (!File.Exists(_dailyFilePath)) return;
            var list = JsonSerializer.Deserialize<List<DailyRecordDto>>(File.ReadAllText(_dailyFilePath));
            if (list == null) return;
            foreach (var r in list) _daily[r.Date] = r;
            PruneDailyLocked();
        }
        catch { }
    }

    private DailyRecordDto TodayRecordLocked()
    {
        var k = TodayKey();
        if (!_daily.TryGetValue(k, out var r))
        {
            r = new DailyRecordDto { Date = k };
            _daily[k] = r;
            PruneDailyLocked();
        }
        return r;
    }

    private void PruneDailyLocked()
    {
        if (_daily.Count <= 30) return;
        var keep = _daily.Keys.OrderByDescending(x => x).Take(30).ToHashSet();
        foreach (var k in _daily.Keys.Where(k => !keep.Contains(k)).ToList()) _daily.Remove(k);
    }

    private void SaveDailyLocked()
    {
        try
        {
            PruneDailyLocked();
            var list = _daily.Values.OrderByDescending(x => x.Date).ToList();
            File.WriteAllText(_dailyFilePath, JsonSerializer.Serialize(list));
        }
        catch { }
    }

    public void ResetSession()
    {
        lock (_lock)
        {
            long elapsedMin = Math.Max(0, (NowMs() - _sessionStartMs) / 60000);
            long gProfit = _gatherItems.Values.Sum(g => GetCachedPrice(g.UniqueName) * g.Quantity);
            long totalChestProfit = _chestLog.Where(c => c.Quality != "PENDING").Sum(c => ComputeChestProfitLocked(c));
            bool hasData = _gatherCount > 0 || _redFame > 0 || _yellowFame > 0 || _silverGained > 0 || _lootLog.Count > 0 || (_chestGreen + _chestBlue + _chestPurple + _chestGold) > 0 || _combatStats.Count > 0;
            if (hasData)
            {
                try
                {
                    var sb = new StringBuilder();
                    sb.AppendLine($"🕒 [{DateTime.Now:yyyy-MM-dd HH:mm:ss}] KẾT THÚC PHIÊN ({elapsedMin}p · {_currentZoneName})");
                    sb.AppendLine($"⛏️ Gather: {_gatherCount} · Fame Gather: {_gatherFame} · Profit: {gProfit:N0} Silver");
                    sb.AppendLine($"📦 Rương: 🟢{_chestGreen} 🔵{_chestBlue} 🟣{_chestPurple} 🟡{_chestGold} · Tổng Profit Rương: {totalChestProfit:N0} Silver");
                    sb.AppendLine($"⭐ Fame Đỏ: {_redFame:N0} · Fame Vàng: {_yellowFame:N0} · 💰 Silver: {_silverGained:N0} · 🎒 Loot: {_lootLog.Count} dòng");
                    sb.AppendLine(new string('=', 48));
                    File.AppendAllText(_sessionLogFilePath, sb.ToString(), Encoding.UTF8);
                }
                catch { }
            }
            SaveDailyLocked();

            _sessionStartMs = NowMs();
            _combatStartMs = 0;
            _activeCombatMs = 0;
            _lastCombatEventMs = 0;
            _currentFarmRun = null;
            _farmRunHistory.Clear();
            _redFame = _yellowFame = _gatherFame = _gatherCount = _silverGained = 0;
            _chestGreen = _chestBlue = _chestPurple = _chestGold = 0;
            _gatherItems.Clear();
            _lootLog.Clear();
            _chestLog.Clear();
            _chestById.Clear();
            _checkLog.Clear();
            _lastOpenedChestId = 0;
            _lastOpenedChestMs = 0;
            _combatStats.Clear();
            _lastLog = "💾 Đã lưu log phiên trước khi làm mới!";
        }
    }

    public bool ToggleCheckBot(bool? explicitState = null)
    {
        lock (_lock)
        {
            _checkBotEnabled = explicitState ?? !_checkBotEnabled;
            _lastLog = _checkBotEnabled ? "🤖 Bot Check Discord: BẬT (tự gửi khi Inspect địch)" : "🤖 Bot Check Discord: TẮT";
            return _checkBotEnabled;
        }
    }

    public void ClearAvaLinks()
    {
        lock (_lock)
        {
            _avaLinks.Clear();
            _brecilienZones.Clear();
            _lastLog = "Đã xóa liên kết cổng Ava Road đã quét.";
        }
    }

    public void FeedUdpPayload(byte[] payload)
    {
        if (payload.Length < 12) return;
        lock (_lock) { _packetsScanned++; }

        int cmdCount = payload[3];
        int offset = 12;
        for (int i = 0; i < cmdCount; i++)
        {
            if (offset + 12 > payload.Length) break;
            byte cmdType = payload[offset];
            int cmdLen = ReadInt32BE(payload, offset + 4);
            if (cmdLen < 12 || offset + cmdLen > payload.Length) break;
            int bodyStart = offset + 12;
            int bodyLen = cmdLen - 12;

            if (cmdType == 6)
            {
                var msg = new byte[bodyLen];
                Buffer.BlockCopy(payload, bodyStart, msg, 0, bodyLen);
                ProcessDecoded(msg);
            }
            else if (cmdType == 7 && bodyLen > 4)
            {
                var msg = new byte[bodyLen - 4];
                Buffer.BlockCopy(payload, bodyStart + 4, msg, 0, bodyLen - 4);
                ProcessDecoded(msg);
            }
            else if (cmdType == 8 && bodyLen >= 20)
            {
                int startSeq = ReadInt32BE(payload, bodyStart);
                int fragCount = ReadInt32BE(payload, bodyStart + 4);
                int totalLen = ReadInt32BE(payload, bodyStart + 12);
                int fragOff = ReadInt32BE(payload, bodyStart + 16);
                var chunk = new byte[bodyLen - 20];
                Buffer.BlockCopy(payload, bodyStart + 20, chunk, 0, chunk.Length);
                HandleFragment(startSeq, fragCount, totalLen, fragOff, chunk);
            }
            offset += cmdLen;
        }
    }

    private void HandleFragment(int startSeq, int fragCount, int totalLen, int fragOff, byte[] chunk)
    {
        if (fragCount <= 0 || fragCount > 512 || totalLen <= 0 || totalLen > 4_000_000) return;
        var buf = _frags.GetOrAdd(startSeq, _ => new FragBuf(totalLen, fragCount));
        lock (buf)
        {
            buf.Chunks[fragOff] = chunk;
            if (buf.Chunks.Count >= buf.FragCount)
            {
                _frags.TryRemove(startSeq, out _);
                var assembled = new byte[buf.TotalLength];
                foreach (var (off, bytes) in buf.Chunks)
                    if (off >= 0 && off + bytes.Length <= assembled.Length)
                        Buffer.BlockCopy(bytes, 0, assembled, off, bytes.Length);
                ProcessDecoded(assembled);
            }
        }
        if (_frags.Count > 96)
        {
            long now = NowMs();
            foreach (var kv in _frags) if (now - kv.Value.CreatedAt > 15000) _frags.TryRemove(kv.Key, out _);
        }
    }

    private void ProcessDecoded(byte[] msg)
    {
        var decoded = Protocol18Decoder.Decode(msg);
        if (decoded == null) return;
        var p = decoded.Params;

        if (decoded.MsgType == 2)
        {
            int op = ToInt(p.GetValueOrDefault(253)) ?? decoded.Code;
            if (op == 22) HandleSelfMove(p);
            else if (op == 30) HandleInventoryMoveItem(p);
            else if (op is >= 140 and <= 152) HandleInspectRequest(p);
            return;
        }
        if (decoded.MsgType == 3)
        {
            int op = ToInt(p.GetValueOrDefault(253)) ?? decoded.Code;
            if (op == 2) HandleJoin(p);
            else if (op == 41) HandleChangeCluster(p);
            else if (op == 81) HandleAuction(p, false);
            else if (op == 82) HandleAuction(p, true);
            else if (op == 143) HandleInspectEquipment(p);
            else
            {
                var g0 = ToHex(p.GetValueOrDefault(0));
                if (g0.Length == 32 && (op is >= 140 and <= 152 || ExtractIntList(p.GetValueOrDefault(1)).Count >= 8))
                    HandleInspectEquipment(p);
            }
            return;
        }
        if (decoded.MsgType == 4)
        {
            int ev = ToInt(p.GetValueOrDefault(252)) ?? decoded.Code;
            switch (ev)
            {
                case 1: HandleLeave(p); break;
                case 3: HandleMove(p); break;
                case 6: HandleHealthUpdate(p); break;
                case 26: HandleInventoryPutItem(p); break;
                case 29: HandleNewCharacter(p); break;
                case 165: HandleDied(p); break;
                case 30 or 32: HandleDiscoveredItem(p); break;
                case 61: HandleHarvestFinished(p); break;
                case 81: HandleUpdateMoney(p); break;
                case 82: HandleUpdateFame(p); break;
                case 84: HandleUpdateReSpec(p); break;
                case 90: HandleCharacterEquipmentChanged(p); break;
                case 98: HandleNewLoot(p); break;
                case 99: HandleAttachContainer(p); break;
                case 100: HandleDetachContainer(p); break;
                case 111 or 131: HandlePublicVortex(p); break;
                case 132 or 133: HandlePublicVortexClaimed(p); break;
                case 117 or 135 or 392: HandleNewLootChest(p); break;
                case 230: HandlePartyJoined(p); break;
                case 232: HandlePartyPlayerJoined(p); break;
                case 278: HandleGrabbedLoot(p); break;
                case 284: HandleLocalTreasures(p, true); break;
                case 395 or 447: HandleLocalTreasures(p, false); break;
                case 357: HandleFishingFinished(p); break;
                case 393: HandleUpdateLootChest(p); break;
                case 394: HandleLootChestOpened(p); break;
                case 448 or 524: HandleTunnelExit(p); break;
                case 486 or 487: HandlePublicCore(p); break;
                case 528: HandleBrecilienPortal(); break;
            }
        }
    }

    private string GetDisplayName(int idx)
    {
        if (!_items.TryGetValue(idx, out var e)) return $"Item #{idx}";
        var tM = Regex.Match(e.UniqueName, @"^T(\d)_");
        var eM = Regex.Match(e.UniqueName, @"@(\d)$");
        string pre = (tM.Success, eM.Success) switch
        {
            (true, true) => $"T{tM.Groups[1].Value}.{eM.Groups[1].Value} ",
            (true, false) => $"T{tM.Groups[1].Value} ",
            _ => ""
        };
        return (pre + e.EnglishName).Trim();
    }

    private void FetchPriceAsync(string uid, long qtyToAddIfZero)
    {
        if (string.IsNullOrEmpty(uid)) return;
        long now = NowMs();
        if (_priceCache.TryGetValue(uid, out var existing))
        {
            long ttl = existing.IsFromMarket ? MarketPriceTtlMs : ApiPriceTtlMs;
            if (now - existing.UpdatedAtMs < ttl) return;
        }
        if (!_inFlightPrices.TryAdd(uid, 1)) return;
        _ = Task.Run(async () =>
        {
            try
            {
                // Chỉ lấy 5 thành phố Royal trên server Asia (East) + gzip decompression để tránh throttle & giá ảo
                string url = $"https://east.albion-online-data.com/api/v2/stats/prices/{Uri.EscapeDataString(uid)}.json?locations=Bridgewatch,Fort%20Sterling,Lymhurst,Martlock,Thetford&qualities=1";
                var json = await Http.GetStringAsync(url);
                using var doc = JsonDocument.Parse(json);
                var sellCandidates = new List<(string Date, long Price)>();
                var buyCandidates = new List<(string Date, long Price)>();
                foreach (var el in doc.RootElement.EnumerateArray())
                {
                    if (el.TryGetProperty("sell_price_min", out var sp) && sp.GetInt64() > 0 &&
                        el.TryGetProperty("sell_price_min_date", out var sd))
                    {
                        string dt = sd.GetString() ?? "";
                        if (dt.Length > 0 && !dt.StartsWith("0001", StringComparison.Ordinal))
                            sellCandidates.Add((dt, sp.GetInt64()));
                    }
                    if (el.TryGetProperty("buy_price_max", out var bp) && bp.GetInt64() > 0 &&
                        el.TryGetProperty("buy_price_max_date", out var bd))
                    {
                        string dt = bd.GetString() ?? "";
                        if (dt.Length > 0 && !dt.StartsWith("0001", StringComparison.Ordinal))
                            buyCandidates.Add((dt, bp.GetInt64()));
                    }
                }
                var src = sellCandidates.Count > 0 ? sellCandidates : buyCandidates;
                var top = src.OrderByDescending(x => x.Date).Take(3).Select(x => x.Price).OrderBy(x => x).ToList();
                if (top.Count > 0)
                {
                    long med = top[top.Count / 2];
                    if (!_priceCache.TryGetValue(uid, out var cur) || !cur.IsFromMarket)
                    {
                        _priceCache[uid] = new CachedPrice(med, NowMs(), false);
                        if (qtyToAddIfZero > 0)
                        {
                            lock (_lock) { TodayRecordLocked().GatherProfit += med * qtyToAddIfZero; SaveDailyLocked(); }
                        }
                    }
                }
            }
            catch { }
            finally { _inFlightPrices.TryRemove(uid, out _); }
        });
    }

    private void RecordGatheredLocked(int itemIndex, long qty, bool isFishing = false)
    {
        if (itemIndex <= 0 || qty <= 0) return;
        string uid = _items.TryGetValue(itemIndex, out var e) ? e.UniqueName : $"ITEM_{itemIndex}";
        string name = GetDisplayName(itemIndex);
        _lastGatherMs = NowMs();
        _gatherCount += qty;
        if (isFishing) _fishingCount += qty;
        if (!_gatherItems.TryGetValue(uid, out var st)) _gatherItems[uid] = st = new GatherStats(uid, name);
        st.Quantity += qty;

        long cached = GetCachedPrice(uid);
        var today = TodayRecordLocked();
        today.GatherCount += qty;
        today.GatherProfit += cached * qty;
        SaveDailyLocked();
        if (e != null) FetchPriceAsync(e.UniqueName, cached == 0 ? qty : 0);
    }

    private void HandleHarvestFinished(Dictionary<int, object?> p)
    {
        var uid = ToLong(p.GetValueOrDefault(0));
        var itemId = ToInt(p.GetValueOrDefault(4));
        if (uid == null || itemId == null) return;
        lock (_lock)
        {
            if (_selfObjectId > 0 && uid != _selfObjectId) return;
            long total = Math.Max(1, (ToLong(p.GetValueOrDefault(5)) ?? 0) + (ToLong(p.GetValueOrDefault(6)) ?? 0) + (ToLong(p.GetValueOrDefault(7)) ?? 0));
            RecordGatheredLocked(itemId.Value, total);
        }
    }

    private void HandleFishingFinished(Dictionary<int, object?> p)
    {
        if (p.GetValueOrDefault(1) is bool ok && !ok) return;
        lock (_lock)
        {
            long now = NowMs();
            _lastFishMs = _lastGatherMs = now;
            var fid = ToInt(p.GetValueOrDefault(2)) ?? ToInt(p.GetValueOrDefault(3));
            if (fid is > 0 && _items.ContainsKey(fid.Value)) RecordGatheredLocked(fid.Value, 1, isFishing: true);
        }
    }

    private static bool IsFishingCatchUniqueName(string uid) =>
        uid.Contains("_FISH_") || uid.Contains("_SEAWEED") || uid.Contains("TREASURE") ||
        uid.Contains("FISHING") || uid.Contains("_JOURNAL_FISHING") || uid.Contains("_TOME_");

    private void HandleInventoryPutItem(Dictionary<int, object?> p)
    {
        long objId = ToLong(p.GetValueOrDefault(0)) ?? 0;
        string targetGuid = ToHex(p.GetValueOrDefault(2));
        lock (_lock)
        {
            if (targetGuid.Length > 0 && _selfInventoryGuid.Length == 0) _selfInventoryGuid = targetGuid;
            bool handledAsLoot = false;
            if (objId > 0 && _lootContainerItems.Remove(objId, out var src) && _discoveredItems.TryGetValue(objId, out var item))
            {
                handledAsLoot = true;
                _lootContainerObjIds.Remove(objId, out var cObjId);
                string uid = _items.TryGetValue(item.ItemIndex, out var e) ? e.UniqueName : "";
                RecordChestItemLocked(cObjId > 0 ? cObjId : null, $"obj_{objId}", uid, item.Quantity);
                AddLootLocked(_selfName.Length > 0 ? _selfName : "Tôi", GetDisplayName(item.ItemIndex), uid, item.Quantity, src, true);
            }
            if (!handledAsLoot && NowMs() - _lastFishMs <= 5000)
            {
                if (objId > 0 && _discoveredItems.TryGetValue(objId, out var disc) && _items.TryGetValue(disc.ItemIndex, out var de) && IsFishingCatchUniqueName(de.UniqueName))
                {
                    RecordGatheredLocked(disc.ItemIndex, Math.Clamp(disc.Quantity, 1, 20), isFishing: true);
                    return;
                }
                var iid = ToInt(p.GetValueOrDefault(1)) ?? ToInt(p.GetValueOrDefault(2));
                if (iid is > 0 && _items.TryGetValue(iid.Value, out var e) && IsFishingCatchUniqueName(e.UniqueName))
                {
                    long qty = Math.Clamp(ToLong(p.GetValueOrDefault(2)) ?? ToLong(p.GetValueOrDefault(3)) ?? 1, 1, 20);
                    RecordGatheredLocked(iid.Value, qty, isFishing: true);
                }
            }
        }
    }

    private void HandleJoin(Dictionary<int, object?> p)
    {
        lock (_lock)
        {
            var uid = ToLong(p.GetValueOrDefault(0));
            var guid = ToHex(p.GetValueOrDefault(1));
            var name = (p.GetValueOrDefault(2) as string)?.Trim() ?? "";
            if (uid != null && name.Length > 0)
            {
                _selfObjectId = uid.Value;
                _selfName = name;
                _playerNames[uid.Value] = name;
                if (guid.Length > 0) { _playerGuids[uid.Value] = guid; _partyGuids.Add(guid); }
                _partyNames.Add(name);
            }
            var mapRaw = p.GetValueOrDefault(8)?.ToString();
            var zone = OnEnteredClusterLocked(mapRaw);
            var city = ResolveCity(mapRaw);
            if (city != null) { _currentCity = city; _lastLog = $"Tự động nhận diện: {city}"; }
            else if (zone != null) { _lastLog = $"📍 Map: {zone.Name}"; }
            var silver = ToLong(p.GetValueOrDefault(33));
            if (silver is > 0) _lastKnownSilver = silver.Value / 10000;
            var myGuild = (p.GetValueOrDefault(58) as string)?.Trim();
            if (!string.IsNullOrEmpty(myGuild)) _selfGuild = myGuild;
            var myAlly = (p.GetValueOrDefault(79) as string)?.Trim();
            if (!string.IsNullOrEmpty(myAlly)) _selfAlliance = myAlly;
            if (TryExtractPos(p.GetValueOrDefault(9), out var px, out var py)) { _selfPosX = px; _selfPosY = py; _hasSelfPos = true; }
        }
    }

    private void HandleSelfMove(Dictionary<int, object?> p)
    {
        if (TryExtractPos(p.GetValueOrDefault(1), out var px, out var py))
        {
            lock (_lock) { _selfPosX = px; _selfPosY = py; _hasSelfPos = true; }
        }
    }

    private static bool TryExtractPos(object? raw, out double x, out double y)
    {
        x = 0; y = 0;
        if (raw is byte[] ba && ba.Length >= 17)
        {
            float bx = BitConverter.ToSingle(ba, 9);
            float by = BitConverter.ToSingle(ba, 13);
            if (!float.IsNaN(bx) && !float.IsNaN(by) && Math.Abs(bx) <= 1000f && Math.Abs(by) <= 1000f && (bx != 0f || by != 0f))
            {
                x = bx; y = by;
                return true;
            }
        }
        if (raw is float[] fa && fa.Length >= 2) { x = fa[0]; y = fa[1]; return true; }
        if (raw is double[] da && da.Length >= 2) { x = da[0]; y = da[1]; return true; }
        if (raw is List<object?> list && list.Count >= 2)
        {
            var dx = ToDouble(list[0]); var dy = ToDouble(list[1]);
            if (dx.HasValue && dy.HasValue) { x = dx.Value; y = dy.Value; return true; }
        }
        return false;
    }

    private string FormatPositionLabel(double x, double y)
    {
        if (_customScoutPos.Length > 0) return _customScoutPos;
        double east = x + y;
        double north = y - x;
        double dist = Math.Sqrt(east * east + north * north);
        if (dist < 90.0) return "midle";
        double deg = Math.Atan2(north, east) * 180.0 / Math.PI;
        if (deg < 0) deg += 360.0;
        string dir = deg < 22.5 || deg >= 337.5 ? "E"
            : deg < 67.5 ? "NE"
            : deg < 112.5 ? "N"
            : deg < 157.5 ? "NW"
            : deg < 202.5 ? "W"
            : deg < 247.5 ? "SW"
            : deg < 292.5 ? "S" : "SE";
        string ring = dist < 190.0 ? "around" : "near";
        return $"{ring} {dir}";
    }

    private string CurrentCompassDirectionLocked()
    {
        if (_customScoutPos.Length > 0) return _customScoutPos;
        if (!_hasSelfPos) return "";
        return FormatPositionLabel(_selfPosX, _selfPosY);
    }

    private void HandleChangeCluster(Dictionary<int, object?> p)
    {
        lock (_lock)
        {
            long now = NowMs();
            _hasSelfPos = false;
            _trackedEnemies.Clear();
            foreach (var ch in _checkLog) if (ch.LeftRangeAtMs == 0) ch.LeftRangeAtMs = now;
            _playerNames.Clear(); _playerGuids.Clear(); _lootBodies.Clear(); _containers.Clear(); _lootContainerItems.Clear(); _chestById.Clear();
            if (_discoveredItems.Count > 500) _discoveredItems.Clear();
            if (_selfObjectId > 0 && _selfName.Length > 0) _playerNames[_selfObjectId] = _selfName;
            var raw = p.GetValueOrDefault(0)?.ToString();
            var zone = OnEnteredClusterLocked(raw);
            UpdateFarmRunOnClusterLocked(raw, zone);
            var city = ResolveCity(raw);
            if (city != null) { _currentCity = city; _lastLog = $"Đã di chuyển tới: {city}"; }
            else if (zone != null) { _lastLog = $"📍 Đang ở: {zone.Name}"; }
        }
    }

    private void FinalizeCurrentFarmRunLocked(long now)
    {
        if (_currentFarmRun == null) return;
        _currentFarmRun.ExitedAtMs = now;
        if (_currentFarmRun.Fame > 0 || _currentFarmRun.Silver > 0 || _currentFarmRun.ChestCount > 0 || _currentFarmRun.LootCount > 0)
        {
            _farmRunHistory.Insert(0, _currentFarmRun);
            if (_farmRunHistory.Count > 20) _farmRunHistory.RemoveAt(_farmRunHistory.Count - 1);
        }
        _currentFarmRun = null;
    }

    private void UpdateFarmRunOnClusterLocked(string? raw, ZoneNode? zone)
    {
        long now = NowMs();
        string rUpper = (raw ?? "").ToUpperInvariant();
        string zType = zone?.Type ?? _currentZoneType;
        string runType = "";
        if (rUpper.Contains("MIST")) runType = "Mists";
        else if (rUpper.Contains("CORRUPTED")) runType = "Corrupted";
        else if (rUpper.Contains("HELLGATE")) runType = "Hellgate";
        else if (rUpper.Contains("EXPEDITION")) runType = "Expedition";
        else if (rUpper.Contains("DUNGEON")) runType = "Dungeon";
        else if (zType == "AVA") runType = "Ava Road";
        else if (zType == "STATIC") runType = "Static";

        if (runType.Length > 0)
        {
            string cName = zone?.Name ?? (string.IsNullOrWhiteSpace(_currentZoneName) ? runType : _currentZoneName);
            if (_currentFarmRun != null && _currentFarmRun.ClusterName == cName && _currentFarmRun.ZoneType == runType) return;
            FinalizeCurrentFarmRunLocked(now);
            _currentFarmRun = new FarmRunDto
            {
                ClusterName = cName,
                ZoneType = runType,
                TimeText = TimeNow(),
                EnteredAtMs = now
            };
        }
        else
        {
            FinalizeCurrentFarmRunLocked(now);
        }
    }

    private void HandleTunnelExit(Dictionary<int, object?> p)
    {
        lock (_lock)
        {
            if (_currentClusterId.Length == 0) return;
            foreach (var v in p.Values)
            {
                if (v is not string s) continue;
                var t = s.Trim();
                if (t.Length < 3 || t.Length > 64) continue;
                var dest = FindClusterIdLocked(t);
                if (dest != null && dest != _currentClusterId)
                {
                    RecordAvaLinkLocked(_currentClusterId, dest);
                    if (IsBrecilienLocked(dest)) _brecilienZones.Add(_currentClusterId);
                    _lastLog = $"🟣 Nối cổng Ava: {_currentZoneName} ↔ {(_zones.TryGetValue(dest, out var zn) ? zn.Name : dest)}";
                    break;
                }
            }
        }
    }

    private void HandleBrecilienPortal()
    {
        lock (_lock)
        {
            if (_currentClusterId.Length == 0) return;
            if (_brecilienZones.Add(_currentClusterId))
            {
                if (_zones.ContainsKey("5000")) RecordAvaLinkLocked(_currentClusterId, "5000");
                _lastLog = $"🌀 Phát hiện cổng về Brecilien tại {_currentZoneName}!";
            }
        }
    }

    private static List<long> ExtractUnlockTimesMs(Dictionary<int, object?> p)
    {
        long now = NowMs();
        var outList = new List<long>();
        void Visit(object? v)
        {
            if (v is List<object?> list) { foreach (var el in list) Visit(el); return; }
            var ticks = ToLong(v);
            if (ticks is >= 638_000_000_000_000_000L and <= 655_000_000_000_000_000L)
            {
                long ms = (ticks.Value - 621_355_968_000_000_000L) / 10000L;
                if (ms >= now - 120_000 && ms <= now + 4L * 3600_000) outList.Add(ms);
            }
        }
        foreach (var v in p.Values) Visit(v);
        return outList;
    }

    private static long ExtractUnlockMs(Dictionary<int, object?> p) => ExtractUnlockTimesMs(p).FirstOrDefault();

    private static List<string> ExtractAllStrings(Dictionary<int, object?> p)
    {
        var outList = new List<string>();
        void Visit(object? v)
        {
            if (v is string s && !string.IsNullOrWhiteSpace(s)) outList.Add(s.Trim());
            else if (v is List<object?> list) foreach (var el in list) Visit(el);
        }
        foreach (var v in p.Values) Visit(v);
        return outList;
    }

    private static string ParseObjStrength(Dictionary<int, object?> p)
    {
        foreach (var s in ExtractAllStrings(p))
        {
            var u = s.ToUpperInvariant();
            if (u.Contains("LEGENDARY") || u.Contains("GOLD") || u.Contains("LEVEL_4")) return "🟡 Gold";
            if (u.Contains("RARE") || u.Contains("PURPLE") || u.Contains("LEVEL_3")) return "🟣 Purple";
            if (u.Contains("UNCOMMON") || u.Contains("BLUE") || u.Contains("LEVEL_2")) return "🔵 Blue";
            if (u.Contains("COMMON") || u.Contains("STANDARD") || u.Contains("GREEN") || u.Contains("LEVEL_1")) return "🟢 Green";
        }
        foreach (var key in new[] { 1, 2, 3, 4, 5 })
        {
            var v = ToInt(p.GetValueOrDefault(key));
            if (v == 1) return "🟢 Green";
            if (v == 2) return "🔵 Blue";
            if (v == 3) return "🟣 Purple";
            if (v == 4) return "🟡 Gold";
        }
        return "";
    }

    private void HandlePublicVortex(Dictionary<int, object?> p)
    {
        long id = ToLong(p.GetValueOrDefault(0)) ?? 0;
        string st = ParseObjStrength(p);
        long unlock = ExtractUnlockMs(p);
        string label = st.Length > 0 ? $"Energy Vortex · Strength: {st}" : "Energy Vortex";
        lock (_lock) { _zoneObjectives[$"vortex_{id}"] = ("🌀", label, unlock, NowMs()); _lastLog = $"🌀 Map có {label}"; }
    }

    private void HandlePublicVortexClaimed(Dictionary<int, object?> p)
    {
        var id = ToLong(p.GetValueOrDefault(0));
        if (id != null) lock (_lock) { _zoneObjectives.Remove($"vortex_{id}"); }
    }

    private void HandleLootChestOpened(Dictionary<int, object?> p)
    {
        var id = ToLong(p.GetValueOrDefault(0));
        if (id != null) lock (_lock) { _zoneObjectives.Remove($"chest_{id}"); }
    }

    private void HandlePublicCore(Dictionary<int, object?> p)
    {
        long id = ToLong(p.GetValueOrDefault(0)) ?? 0;
        string st = ParseObjStrength(p);
        long unlock = ExtractUnlockMs(p);
        string label = st.Length > 0 ? $"Power Core · Strength: {st}" : "Power Core";
        lock (_lock) { _zoneObjectives[$"core_{id}"] = ("⚡", label, unlock, NowMs()); _lastLog = $"⚡ Map có {label}"; }
    }

    private static (string Icon, string Label)? ClassifyObjectiveString(string raw)
    {
        var u = raw.ToUpperInvariant();
        if (u.Length < 3 || u.StartsWith("TNL-", StringComparison.Ordinal)) return null;

        var tMatch = Regex.Match(u, @"(?:^|_)T([4-8])(?:_|$)|TIER\s*([4-8])");
        string tierNum = tMatch.Success ? (tMatch.Groups[1].Value.Length > 0 ? tMatch.Groups[1].Value : tMatch.Groups[2].Value) : "";
        string enchant = (u.Contains("LEVEL4") || u.Contains("LEVEL_4") || u.Contains("@4") || u.Contains(".4") || u.Contains("PRISTINE")) ? ".4"
            : (u.Contains("LEVEL3") || u.Contains("LEVEL_3") || u.Contains("@3") || u.Contains(".3") || u.Contains("EXCEPTIONAL")) ? ".3"
            : (u.Contains("LEVEL2") || u.Contains("LEVEL_2") || u.Contains("@2") || u.Contains(".2") || u.Contains("RARE")) ? ".2"
            : (u.Contains("LEVEL1") || u.Contains("LEVEL_1") || u.Contains("@1") || u.Contains(".1") || u.Contains("UNCOMMON")) ? ".1" : "";

        (string Icon, string Name)? resPair = null;
        if (u.Contains("ORE") || u.Contains("IRON") || u.Contains("TITANIUM") || u.Contains("RUNITE") || u.Contains("METEORITE") || u.Contains("ADAMANTIUM"))
        {
            if (tierNum.Length == 0) tierNum = u.Contains("ADAMANTIUM") ? "8" : u.Contains("METEORITE") ? "7" : u.Contains("RUNITE") ? "6" : u.Contains("TITANIUM") ? "5" : u.Contains("IRON") ? "4" : "";
            resPair = ("⛏️", "Ore");
        }
        else if (u.Contains("WOOD") || u.Contains("LOGS") || u.Contains("PINE") || u.Contains("CEDAR") || u.Contains("BLOODOAK") || u.Contains("ASHEN") || u.Contains("WHITEWOOD"))
        {
            if (tierNum.Length == 0) tierNum = u.Contains("WHITEWOOD") ? "8" : u.Contains("ASHEN") ? "7" : u.Contains("BLOODOAK") ? "6" : u.Contains("CEDAR") ? "5" : u.Contains("PINE") ? "4" : "";
            resPair = ("🪵", "Wood");
        }
        else if (u.Contains("FIBER") || u.Contains("HEMP") || u.Contains("SKYFLOWER") || u.Contains("AMBERLEAF") || u.Contains("SUNFLAX") || u.Contains("GHOSTHEMP"))
        {
            if (tierNum.Length == 0) tierNum = u.Contains("GHOSTHEMP") ? "8" : u.Contains("SUNFLAX") ? "7" : u.Contains("AMBERLEAF") ? "6" : u.Contains("SKYFLOWER") ? "5" : u.Contains("HEMP") ? "4" : "";
            resPair = ("🌿", "Fiber");
        }
        else if (u.Contains("HIDE") || u.Contains("LEATHER"))
        {
            resPair = ("🦊", "Hide");
        }
        else if (u.Contains("ROCK") || u.Contains("STONE") || u.Contains("TRAVERTINE") || u.Contains("GRANITE") || u.Contains("SLATE") || u.Contains("BASALT") || u.Contains("MARBLE"))
        {
            if (tierNum.Length == 0) tierNum = u.Contains("MARBLE") ? "8" : u.Contains("BASALT") ? "7" : u.Contains("SLATE") ? "6" : u.Contains("GRANITE") ? "5" : u.Contains("TRAVERTINE") ? "4" : "";
            resPair = ("🪨", "Stone");
        }
        if (resPair != null)
        {
            string te = (tierNum.Length > 0 && enchant.Length > 0) ? $" {tierNum}{enchant}" : (tierNum.Length > 0 ? $" T{tierNum}" : (enchant.Length > 0 ? $" {enchant}" : ""));
            return (resPair.Value.Icon, $"{resPair.Value.Name}{te}");
        }

        string q = (u.Contains("LEGENDARY") || u.Contains("GOLD")) ? "🟡 Gold"
            : (u.Contains("RARE") || u.Contains("PURPLE")) ? "🟣 Purple"
            : (u.Contains("UNCOMMON") || u.Contains("BLUE")) ? "🔵 Blue"
            : (u.Contains("COMMON") || u.Contains("STANDARD") || u.Contains("GREEN")) ? "🟢 Green" : "";
        if (u.Contains("CORE") || u.Contains("CRYSTAL")) return ("⚡", q.Length > 0 ? $"Power Core · Strength: {q}" : "Power Core");
        if (u.Contains("ORB") || u.Contains("VORTEX")) return ("🌀", q.Length > 0 ? $"Energy Vortex · Strength: {q}" : "Energy Vortex");
        if (u.Contains("CHEST") || u.Contains("TREASURE"))
        {
            string chestSize = (u.Contains("LARGE") || u.Contains("BIG") || u.Contains("MAJOR") || u.Contains("GROUP")) ? "Large Chest"
                : (u.Contains("MEDIUM") || u.Contains("MID")) ? "Medium Chest"
                : (u.Contains("SMALL") || u.Contains("MINOR") || u.Contains("SOLO")) ? "Small Chest"
                : u.Contains("BOOK") ? "Book Chest" : "Treasure Chest";
            return ("📦", string.Join(" · ", new[] { chestSize, q }.Where(x => x.Length > 0)));
        }
        return null;
    }

    private void HandleLocalTreasures(Dictionary<int, object?> p, bool replaceSnapshot)
    {
        var strings = ExtractAllStrings(p);
        var times = ExtractUnlockTimesMs(p);
        long now = NowMs();
        int added = 0;
        lock (_lock)
        {
            if (replaceSnapshot)
            {
                foreach (var k in _zoneObjectives.Keys.Where(k => k.StartsWith("local_", StringComparison.Ordinal)).ToList())
                    _zoneObjectives.Remove(k);
            }
            for (int i = 0; i < strings.Count; i++)
            {
                var pair = ClassifyObjectiveString(strings[i]);
                if (pair == null) continue;
                long unlock = i < times.Count ? times[i] : times.FirstOrDefault();
                _zoneObjectives[$"local_{i}_{pair.Value.Label}"] = (pair.Value.Icon, pair.Value.Label, unlock, now);
                added++;
            }
            if (added == 0 && times.Count > 0)
            {
                for (int i = 0; i < times.Count; i++)
                {
                    bool isTimedChest = times[i] > now;
                    _zoneObjectives[$"local_ev_{i}"] = (isTimedChest ? "📦" : "⛏️", isTimedChest ? "Chest" : "Node", times[i], now);
                }
            }
        }
    }

    private void HandleAuction(Dictionary<int, object?> p, bool isReq)
    {
        if (p.GetValueOrDefault(0) is not List<object?> orders) return;
        var offers = new Dictionary<string, long>();
        var reqs = new Dictionary<string, long>();
        var offerAmt = new Dictionary<string, int>();
        var offerCnt = new Dictionary<string, int>();
        var reqAmt = new Dictionary<string, int>();
        var reqCnt = new Dictionary<string, int>();
        string fallbackCity;
        lock (_lock) { fallbackCity = _currentCity; }

        foreach (var o in orders)
        {
            if (o is not string js) continue;
            try
            {
                using var doc = JsonDocument.Parse(js);
                var root = doc.RootElement;
                string itemId = root.TryGetProperty("ItemTypeId", out var it) ? it.GetString()?.Trim() ?? "" : "";
                int qual = root.TryGetProperty("QualityLevel", out var ql) ? ql.GetInt32() : 1;
                if (itemId.Length == 0 || qual != 1) continue;
                long rawP = root.TryGetProperty("UnitPriceSilver", out var up) ? up.GetInt64() : 0;
                long silver = rawP >= 10000 ? rawP / 10000 : rawP;
                if (silver <= 0) continue;
                int amount = root.TryGetProperty("Amount", out var am) ? Math.Max(1, am.GetInt32()) : 1;
                string locRaw = root.TryGetProperty("LocationId", out var li) ? li.ToString() : "";
                var locCity = ResolveCity(locRaw);
                if (locCity != null) lock (_lock) { _currentCity = locCity; }
                string city = locCity ?? (fallbackCity.Length > 0 && fallbackCity != "Đang nhận diện..." ? fallbackCity : (locRaw.Length > 0 ? locRaw : "Market"));
                string aType = root.TryGetProperty("AuctionType", out var at) ? (at.GetString() ?? "").ToLowerInvariant() : (isReq ? "request" : "offer");
                string key = $"{itemId}|{city}";
                if (aType == "request")
                {
                    reqs[key] = Math.Max(reqs.GetValueOrDefault(key, 0), silver);
                    reqAmt[key] = reqAmt.GetValueOrDefault(key, 0) + amount;
                    reqCnt[key] = reqCnt.GetValueOrDefault(key, 0) + 1;
                }
                else
                {
                    offers[key] = Math.Min(offers.GetValueOrDefault(key, long.MaxValue), silver);
                    offerAmt[key] = offerAmt.GetValueOrDefault(key, 0) + amount;
                    offerCnt[key] = offerCnt.GetValueOrDefault(key, 0) + 1;
                }
            }
            catch { }
        }
        bool updatedMarketCache = false;
        long nowMs = NowMs();
        lock (_lock)
        {
            foreach (var key in offers.Keys.Union(reqs.Keys))
            {
                var sp = key.Split('|');
                if (sp.Length != 2) continue;
                long sell = offers.GetValueOrDefault(key, 0);
                long buy = reqs.GetValueOrDefault(key, 0);
                int oAmt = offerAmt.GetValueOrDefault(key, 0);
                int oCnt = offerCnt.GetValueOrDefault(key, 0);
                int bAmt = reqAmt.GetValueOrDefault(key, 0);
                int bCnt = reqCnt.GetValueOrDefault(key, 0);
                long unit = sell > 0 ? sell : buy;
                if (unit > 0)
                {
                    _priceCache[sp[0]] = new CachedPrice(unit, nowMs, true);
                    updatedMarketCache = true;
                }
                _pricesCaptured++;
                _pendingPrices[key] = (sp[0], sp[1], sell, buy);
                _lastLog = $"📊 {sp[0]} ({sp[1]}): Sell {sell:N0} ({oAmt} món/{oCnt} đơn) | Buy {buy:N0} ({bAmt} món/{bCnt} đơn)";
            }
        }
        if (updatedMarketCache) SaveMarketPriceCache();
    }

    private void HandleNewCharacter(Dictionary<int, object?> p)
    {
        var id = ToLong(p.GetValueOrDefault(0));
        var name = (p.GetValueOrDefault(1) as string)?.Trim() ?? "";
        if (id == null || name.Length == 0) return;
        var guid = ToHex(p.GetValueOrDefault(7));
        var guild = (p.GetValueOrDefault(8) as string)?.Trim() ?? "";
        var alliance = (p.GetValueOrDefault(51) as string)?.Trim() ?? "";
        lock (_lock)
        {
            _playerNames[id.Value] = name;
            if (guid.Length > 0)
            {
                _playerGuids[id.Value] = guid;
                _playerProfilesByGuid[guid] = (name, guild, alliance);
                if (_playerProfilesByGuid.Count > 600) _playerProfilesByGuid.Clear();
                var eq = ResolveEquipmentUniqueNamesLocked(ExtractIntList(p.GetValueOrDefault(40))).Items;
                if (eq.Count > 0) _playerEquipByGuid[guid] = eq;
                var sp = ResolveActiveSpellUniqueNamesLocked(FindSpellArrayLocked(p, 43, 40));
                if (sp.Count > 0) _playerSpellsByGuid[guid] = sp;
                foreach (var ch in _checkLog.ToList())
                {
                    if (ch.Guid == guid)
                    {
                        ch.LeftRangeAtMs = 0;
                        if (IsFriendlyGuildOrAllyLocked(name, guild, alliance))
                        {
                            _checkLog.Remove(ch);
                        }
                        else if (ch.PlayerName.StartsWith("Player #", StringComparison.Ordinal) || (ch.GuildName.Length == 0 && guild.Length > 0))
                        {
                            ch.PlayerName = name;
                            ch.GuildName = guild;
                            ch.AllianceName = alliance;
                        }
                    }
                }
            }
            if (_combatStats.TryGetValue(id.Value, out var st)) { st.Name = name; st.IsParty = IsPartyLocked(id.Value, name); }
            if (!IsPartyLocked(id.Value, name) && guid.Length > 0 && _currentZoneType != "SAFE" && !IsFriendlyGuildOrAllyLocked(name, guild, alliance))
            {
                bool hasEnemyPos = TryExtractPos(p.GetValueOrDefault(14), out var ex, out var ey)
                    || TryExtractPos(p.GetValueOrDefault(13), out ex, out ey)
                    || TryExtractPos(p.GetValueOrDefault(15), out ex, out ey);
                _playerEquipByGuid.TryGetValue(guid, out var eqList);
                bool existed = _trackedEnemies.ContainsKey(id.Value);
                double spawnDist = hasEnemyPos ? Math.Sqrt((ex + ey) * (ex + ey) + (ey - ex) * (ey - ex)) : 0.0;
                _trackedEnemies[id.Value] = new TrackedEnemy
                {
                    Id = id.Value, Guid = guid, Name = name, Guild = guild, Alliance = alliance,
                    PosX = ex, PosY = ey, SpawnDist = spawnDist, HasPos = hasEnemyPos, Equip = eqList ?? new List<string>()
                };
                if (!existed && _checkBotEnabled)
                {
                    string posLabel = hasEnemyPos ? FormatPositionLabel(ex, ey) : CurrentCompassDirectionLocked();
                    double checkDist = hasEnemyPos ? spawnDist : (_hasSelfPos ? Math.Sqrt((_selfPosX + _selfPosY) * (_selfPosX + _selfPosY) + (_selfPosY - _selfPosX) * (_selfPosY - _selfPosX)) : 0.0);
                    string tag = checkDist >= 190.0 ? $"Join map · {posLabel}" : $"Xuất hiện · {posLabel}";
                    SendRoomEventAsync("join", name, guild, alliance, 0, 0, eqList ?? new List<string>(), posLabel: tag);
                }
            }
        }
    }

    private void HandleMove(Dictionary<int, object?> p)
    {
        var id = ToLong(p.GetValueOrDefault(0));
        if (id == null) return;
        if (TryExtractPos(p.GetValueOrDefault(1), out var x, out var y) || TryExtractPos(p.GetValueOrDefault(4), out x, out y))
        {
            lock (_lock)
            {
                if (_trackedEnemies.TryGetValue(id.Value, out var te))
                {
                    te.PosX = x; te.PosY = y; te.HasPos = true;
                    if (te.SpawnDist == 0.0) te.SpawnDist = Math.Sqrt((x + y) * (x + y) + (y - x) * (y - x));
                }
            }
        }
    }

    private void HandleDied(Dictionary<int, object?> p)
    {
        var victimId = ToLong(p.GetValueOrDefault(0)) ?? -1;
        var victimName = (p.GetValueOrDefault(2) as string)?.Trim() ?? "";
        lock (_lock)
        {
            bool isSelf = (_selfObjectId > 0 && victimId == _selfObjectId) ||
                (_selfName.Length > 0 && victimName.Equals(_selfName, StringComparison.OrdinalIgnoreCase));
            if (!isSelf) return;
            string killer = (p.GetValueOrDefault(4) as string)?.Trim() ?? "";
            if (string.IsNullOrEmpty(killer) || killer.Equals(_selfName, StringComparison.OrdinalIgnoreCase))
                killer = (p.GetValueOrDefault(3) as string)?.Trim() ?? "";
            if (string.IsNullOrEmpty(killer) || killer.Equals(_selfName, StringComparison.OrdinalIgnoreCase))
                killer = (NowMs() - _lastAttackerMs <= 20_000 && _lastAttackerName.Length > 0) ? _lastAttackerName : "Unknown";
            TriggerScoutDiedLocked(killer);
        }
    }

    private void TriggerScoutDiedLocked(string killer)
    {
        long now = NowMs();
        if (now - _lastScoutDiedSentMs < 10_000) return;
        _lastScoutDiedSentMs = now;
        string posLabel = CurrentCompassDirectionLocked();
        _lastLog = $"💀 Scout đã chết bởi {killer} ({posLabel})";
        if (_checkBotEnabled)
        {
            SendRoomEventAsync("scout_died", _selfName.Length > 0 ? _selfName : "Scout", _selfGuild, _selfAlliance, 0, 0, new List<string>(), posLabel, killer);
        }
    }

    private void HandleCharacterEquipmentChanged(Dictionary<int, object?> p)
    {
        var id = ToLong(p.GetValueOrDefault(0));
        if (id == null) return;
        lock (_lock)
        {
            if (!_playerGuids.TryGetValue(id.Value, out var guid) || guid.Length == 0) return;
            var eq = ResolveEquipmentUniqueNamesLocked(ExtractIntList(p.GetValueOrDefault(2))).Items;
            if (eq.Count > 0) _playerEquipByGuid[guid] = eq;
            var sp = ResolveActiveSpellUniqueNamesLocked(FindSpellArrayLocked(p, 7, 2));
            if (sp.Count > 0) _playerSpellsByGuid[guid] = sp;
        }
    }

    private List<int> FindSpellArrayLocked(Dictionary<int, object?> p, int preferredKey, int equipKey)
    {
        var pref = ExtractIntList(p.GetValueOrDefault(preferredKey));
        if (pref.Count >= 6 && pref.Any(v => v > 0 && _spells.ContainsKey(v))) return pref;
        foreach (var kv in p)
        {
            if (kv.Key == equipKey || kv.Key == 0 || kv.Key == 252 || kv.Key == 253) continue;
            var arr = ExtractIntList(kv.Value);
            if (arr.Count is >= 6 and <= 20)
            {
                int hits = arr.Count(v => v > 0 && _spells.ContainsKey(v));
                if (hits >= 2) return arr;
            }
        }
        return pref;
    }

    private List<string> ResolveActiveSpellUniqueNamesLocked(List<int> rawSpells)
    {
        var outList = new List<string>();
        var seen = new HashSet<string>();
        var orderedSlots = new (string Tag, int Slot)[]
        {
            ("⚔️", 0), ("⚔️", 1), ("⚔️", 2), ("⚔️", 6),
            ("🪖", 4), ("🪖", 8),
            ("🥋", 3), ("🥋", 7),
            ("🥾", 5), ("🥾", 9),
            ("🎒", 10), ("🐎", 11),
            ("🧪", 12), ("🍖", 13)
        };
        foreach (var (tag, slot) in orderedSlots)
        {
            if (slot >= rawSpells.Count) continue;
            int idx = rawSpells[slot];
            if (idx > 0 && _spells.TryGetValue(idx, out var u) && u.Length > 0 && seen.Add($"{tag}|{u}"))
                outList.Add($"{tag}|{u}");
        }
        return outList;
    }

    private (List<string> Items, long EstTotal) ResolveEquipmentUniqueNamesLocked(List<int> rawEquip)
    {
        var outList = new List<string>();
        long estTotal = 0;
        foreach (var idx in rawEquip)
        {
            if (idx <= 0) continue;
            if (_discoveredItems.TryGetValue(idx, out var disc) && _items.TryGetValue(disc.ItemIndex, out var it2) && it2.UniqueName.Length > 0)
            {
                outList.Add(it2.UniqueName);
                if (disc.EstMarketValue > 0) estTotal += disc.EstMarketValue * disc.Quantity;
            }
            else if (_items.TryGetValue(idx, out var it) && it.UniqueName.Length > 0)
            {
                outList.Add(it.UniqueName);
            }
        }
        return (outList, estTotal);
    }

    private static List<int> ExtractIntList(object? raw)
    {
        var outList = new List<int>();
        if (raw is List<object?> list) foreach (var el in list) outList.Add(ToInt(el) ?? 0);
        else if (raw is int[] ia) foreach (var v in ia) outList.Add(v);
        else if (raw is short[] sa) foreach (var v in sa) outList.Add(v);
        else if (raw is byte[] ba) foreach (var v in ba) outList.Add(v);
        else if (raw is long[] la) foreach (var v in la) outList.Add((int)v);
        return outList;
    }

    private bool IsFriendlyGuildOrAllyLocked(string playerName, string guild, string alliance)
    {
        if (_selfName.Length > 0 && playerName.Equals(_selfName, StringComparison.OrdinalIgnoreCase)) return true;
        if (playerName.Length > 0 && IsPartyLocked(0, playerName)) return true;
        if (_selfGuild.Length > 0 && guild.Length > 0 && guild.Equals(_selfGuild, StringComparison.OrdinalIgnoreCase)) return true;
        if (_selfAlliance.Length > 0 && alliance.Length > 0 && alliance.Equals(_selfAlliance, StringComparison.OrdinalIgnoreCase)) return true;
        if (playerName.Length > 0 && (_napTokens.Contains(playerName.Trim()) || _roomNapTokens.Contains(playerName.Trim()))) return true;
        if (guild.Length > 0 && (_napTokens.Contains(guild.Trim()) || _roomNapTokens.Contains(guild.Trim()))) return true;
        return false;
    }

    private void SendRoomEventAsync(string eventType, string playerName, string guildName, string allianceName, int itemPower, long estValue, List<string> equip, string posLabel, string killerName = "")
    {
        string rId, rSec, sUrl, sGuild, sAlly, zName, reporter;
        lock (_lock)
        {
            rId = _roomId; rSec = _roomSecret; sUrl = _serverBaseUrl;
            sGuild = _selfGuild; sAlly = _selfAlliance; zName = _currentZoneName; reporter = _selfName;
        }
        if (rId.Length == 0 || rSec.Length == 0) return;
        var payload = new
        {
            roomId = rId, roomSecret = rSec, selfGuild = sGuild, selfAlliance = sAlly,
            eventType, killerName, playerName, guildName, allianceName,
            itemPower, estValue, zoneName = zName, direction = posLabel, reporter,
            equipmentUniqueNames = equip
        };
        _ = Task.Run(async () =>
        {
            try
            {
                using var req = new HttpRequestMessage(HttpMethod.Post, $"{sUrl}/api/albion-check")
                {
                    Content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json")
                };
                req.Headers.Add("x-api-key", ApiKey);
                await Http.SendAsync(req);
            }
            catch { }
        });
    }

    private void SendCheckToDiscordAsync(CheckEntryDto entry, string zoneName, string direction, string reporter)
    {
        string rId, rSec, sUrl, sGuild, sAlly;
        int minIp;
        long minSilver;
        lock (_lock)
        {
            rId = _roomId;
            rSec = _roomSecret;
            sUrl = _serverBaseUrl;
            sGuild = _selfGuild;
            sAlly = _selfAlliance;
            minIp = _minIpFilter;
            minSilver = _minSilverFilter;
        }
        if (rId.Length == 0 || rSec.Length == 0) return;
        if (minIp > 0 && entry.ItemPower < minIp && (minSilver <= 0 || entry.EstimatedGearValue < minSilver)) return;
        if (minSilver > 0 && entry.EstimatedGearValue < minSilver && minIp <= 0) return;

        var payload = new
        {
            roomId = rId,
            roomSecret = rSec,
            selfGuild = sGuild,
            selfAlliance = sAlly,
            playerName = entry.PlayerName,
            guildName = entry.GuildName,
            allianceName = entry.AllianceName,
            itemPower = entry.ItemPower,
            estValue = entry.EstimatedGearValue,
            zoneName,
            direction,
            reporter,
            equipmentUniqueNames = entry.EquipmentUniqueNames
        };
        _ = Task.Run(async () =>
        {
            try
            {
                using var req = new HttpRequestMessage(HttpMethod.Post, $"{sUrl}/api/albion-check")
                {
                    Content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json")
                };
                req.Headers.Add("x-api-key", ApiKey);
                var resp = await Http.SendAsync(req);
                if (resp.IsSuccessStatusCode)
                    lock (_lock) { _lastLog = $"🤖 Sent Inspect {entry.PlayerName} to Discord/Squad!"; }
                else
                {
                    var errBody = await resp.Content.ReadAsStringAsync();
                    lock (_lock) { _lastLog = $"⚠️ Discord/Squad HTTP {(int)resp.StatusCode}: {errBody}"; }
                }
            }
            catch { }
        });
    }

    private void RecordManualInspectLocked(string guid, string? fallbackName, List<string> equipNames, List<string> spellNames, int ip, long inspectEstValue = 0)
    {
        (string Name, string Guild, string Alliance) prof = default;
        bool hasProf = guid.Length > 0 && _playerProfilesByGuid.TryGetValue(guid, out prof);
        var finalEquip = equipNames.Count > 0 ? equipNames : (guid.Length > 0 && _playerEquipByGuid.TryGetValue(guid, out var cachedEq) ? new List<string>(cachedEq) : new List<string>());
        var finalSpells = spellNames.Count > 0 ? spellNames : (guid.Length > 0 && _playerSpellsByGuid.TryGetValue(guid, out var cachedSp) ? new List<string>(cachedSp) : new List<string>());
        if (finalEquip.Count == 0 && !hasProf && string.IsNullOrWhiteSpace(fallbackName)) return;

        string pName = hasProf && !string.IsNullOrEmpty(prof.Name) ? prof.Name
            : (!string.IsNullOrWhiteSpace(fallbackName) ? fallbackName.Trim() : (guid.Length >= 6 ? $"Player #{guid[..6]}" : "Player"));
        string pGuild = hasProf ? (prof.Guild ?? "") : "";
        string pAlly = hasProf ? (prof.Alliance ?? "") : "";

        // Tự động bỏ qua chính mình, Guild mình và Liên minh (Ally) mình — chỉ hiện địch
        if (IsFriendlyGuildOrAllyLocked(pName, pGuild, pAlly)) return;

        string keyGuid = guid.Length > 0 ? guid : pName;
        var prev = _checkLog.FirstOrDefault(x => x.Guid == keyGuid);
        int finalIp = ip > 0 ? ip : (prev?.ItemPower ?? 0);
        long finalEst = inspectEstValue > 0 ? inspectEstValue : (prev?.InspectEstValue ?? 0);
        var mergedSpells = finalSpells.Count > 0 ? finalSpells : (prev?.ActiveSpellUniqueNames ?? new List<string>());

        var entry = new CheckEntryDto
        {
            Guid = keyGuid, TimeText = TimeNow(), PlayerName = pName,
            GuildName = pGuild, AllianceName = pAlly,
            ItemPower = finalIp, EquipmentUniqueNames = finalEquip, ActiveSpellUniqueNames = mergedSpells,
            InspectEstValue = finalEst, EstimatedGearValue = finalEst,
            ZoneName = _currentZoneName, Direction = CurrentCompassDirectionLocked()
        };
        _checkLog.RemoveAll(x => x.Guid == keyGuid);
        _checkLog.Insert(0, entry);
        if (_checkLog.Count > 40) _checkLog.RemoveAt(_checkLog.Count - 1);
        if (finalEst == 0) foreach (var uid in finalEquip) FetchPriceAsync(uid, 0);
        _lastLog = $"🔍 Đã lưu Inspect: {pName}{(finalIp > 0 ? $" ({finalIp} IP)" : "")}";

        if (_checkBotEnabled && (finalIp > 0 || finalEst > 0 || finalEquip.Count > 0))
        {
            long now = NowMs();
            string fp = $"{finalIp}";
            if (!_checkBotSentMs.TryGetValue(keyGuid, out var prevSent) || prevSent.Fp != fp || now - prevSent.Ts >= 60_000)
            {
                if (finalIp > 0 || finalEst > 0)
                {
                    _checkBotSentMs[keyGuid] = (now, fp);
                    SendCheckToDiscordAsync(entry, _currentZoneName, CurrentCompassDirectionLocked(), _selfName);
                }
            }
        }
    }

    private void HandleInspectRequest(Dictionary<int, object?> p)
    {
        var guid = ToHex(p.GetValueOrDefault(0));
        if (guid.Length != 32) guid = ToHex(p.GetValueOrDefault(1));
        lock (_lock)
        {
            if (guid.Length == 32 && _playerProfilesByGuid.ContainsKey(guid))
            {
                RecordManualInspectLocked(guid, null, new List<string>(), new List<string>(), 0, 0);
                return;
            }
            var targetName = (p.GetValueOrDefault(0) as string)?.Trim();
            if (string.IsNullOrEmpty(targetName)) targetName = (p.GetValueOrDefault(1) as string)?.Trim();
            if (!string.IsNullOrEmpty(targetName))
            {
                var match = _playerProfilesByGuid.FirstOrDefault(kv => kv.Value.Name.Equals(targetName, StringComparison.OrdinalIgnoreCase));
                if (!string.IsNullOrEmpty(match.Key))
                    RecordManualInspectLocked(match.Key, targetName, new List<string>(), new List<string>(), 0, 0);
            }
        }
    }

    private void HandleInspectEquipment(Dictionary<int, object?> p)
    {
        var guid = ToHex(p.GetValueOrDefault(0));
        var rawEquip = ExtractIntList(p.GetValueOrDefault(1));
        int ip = (int)(ToDouble(p.GetValueOrDefault(3)) ?? ToDouble(p.GetValueOrDefault(2)) ?? 0);
        lock (_lock)
        {
            if (guid.Length > 0 && ip > 0) _playerIpByGuid[guid] = ip;
            var (equipNames, estTotal) = ResolveEquipmentUniqueNamesLocked(rawEquip);
            var spellNames = ResolveActiveSpellUniqueNamesLocked(FindSpellArrayLocked(p, 2, 1));
            if (equipNames.Count == 0 && (guid.Length == 0 || !_playerProfilesByGuid.ContainsKey(guid))) return;
            RecordManualInspectLocked(guid, null, equipNames, spellNames, ip, estTotal);
        }
    }

    private void HandlePartyJoined(Dictionary<int, object?> p)
    {
        lock (_lock)
        {
            _partyGuids.Clear(); _partyNames.Clear();
            if (_selfName.Length > 0) _partyNames.Add(_selfName);
            if (p.GetValueOrDefault(4) is List<object?> gs) foreach (var g in gs) { var h = ToHex(g); if (h.Length > 0) _partyGuids.Add(h); }
            if (p.GetValueOrDefault(5) is List<object?> ns) foreach (var n in ns) if (n is string s && s.Trim().Length > 0) _partyNames.Add(s.Trim());
            foreach (var st in _combatStats.Values) st.IsParty = IsPartyLocked(st.Id, st.Name);
        }
    }

    private void HandlePartyPlayerJoined(Dictionary<int, object?> p)
    {
        var guid = ToHex(p.GetValueOrDefault(1));
        var name = (p.GetValueOrDefault(2) as string)?.Trim() ?? "";
        lock (_lock)
        {
            if (guid.Length > 0) _partyGuids.Add(guid);
            if (name.Length > 0) { _partyNames.Add(name); foreach (var st in _combatStats.Values) if (st.Name == name) st.IsParty = true; }
        }
    }

    private void HandleHealthUpdate(Dictionary<int, object?> p)
    {
        var affected = ToLong(p.GetValueOrDefault(0));
        var delta = ToDouble(p.GetValueOrDefault(2));
        var causer = ToLong(p.GetValueOrDefault(6));
        if (delta == null || delta == 0 || causer == null || causer <= 0) return;
        if (affected.HasValue && affected.Value == causer.Value && delta < 0) return;
        long amt = (long)Math.Abs(delta.Value);
        if (amt <= 0 || amt > 500_000) return;
        lock (_lock)
        {
            if (affected.HasValue && affected.Value == _selfObjectId && delta < 0 && causer.Value != _selfObjectId)
            {
                if (_playerNames.TryGetValue(causer.Value, out var atkName) && atkName.Length > 0)
                {
                    _lastAttackerName = atkName;
                    _lastAttackerMs = NowMs();
                }
                var newHp = ToDouble(p.GetValueOrDefault(3));
                if (newHp.HasValue && newHp.Value <= 0)
                {
                    string killer = _playerNames.TryGetValue(causer.Value, out var kn) && kn.Length > 0 ? kn : (_lastAttackerName.Length > 0 ? _lastAttackerName : "Unknown");
                    TriggerScoutDiedLocked(killer);
                }
            }
            if (!_playerNames.TryGetValue(causer.Value, out var realName))
            {
                if (causer.Value == _selfObjectId && _selfName.Length > 0) realName = _selfName;
                else return;
            }
            bool inParty = IsPartyLocked(causer.Value, realName);
            if (delta > 0 && affected.HasValue && affected.Value == causer.Value && amt < 35 && !inParty) return;

            long now = NowMs();
            if (_combatStartMs == 0) _combatStartMs = now;
            if (_lastCombatEventMs > 0)
            {
                long gap = now - _lastCombatEventMs;
                _activeCombatMs += gap <= 6000 ? gap : 1000;
            }
            else
            {
                _activeCombatMs += 1000;
            }
            _lastCombatEventMs = now;
            if (!_combatStats.TryGetValue(causer.Value, out var st))
                _combatStats[causer.Value] = st = new CombatStats(causer.Value, realName, inParty) { ActiveCombatMs = 1000, LastActionMs = now };
            else if (st.Damage + st.Healing > 0)
            {
                long mGap = Math.Max(0, now - st.LastActionMs);
                st.ActiveCombatMs += mGap <= 6000 ? mGap : 1000;
            }
            st.Name = realName;
            st.IsParty = inParty;
            st.LastActionMs = now;
            if (delta < 0) st.Damage += amt; else st.Healing += amt;
        }
    }

    private long GetCombatSecondsLocked()
    {
        if (_activeCombatMs > 0) return Math.Max(1, _activeCombatMs / 1000);
        return _combatStartMs > 0 ? Math.Max(1, (NowMs() - _combatStartMs) / 1000) : 1;
    }

    private static string InferRoleFromWeapon(string? uid)
    {
        if (string.IsNullOrEmpty(uid)) return "⚔️ DPS";
        string u = uid.ToUpperInvariant();
        if (u.Contains("HOLY") || u.Contains("NATUR")) return "💚 Heal";
        if (u.Contains("_MACE") || u.Contains("_HAMMER") || u.Contains("QUARTERSTAFF") || u.Contains("SHAPESHIFTER_EARTH")) return "🛡️ Tank";
        if (u.Contains("ARCANE") || u.Contains("ENIGMATIC") || u.Contains("LOCUS") || u.Contains("OATHKEEPER") || u.Contains("DAMNATION") || u.Contains("SHADOWCALLER")) return "✨ Supp";
        return "⚔️ DPS";
    }

    private static string InferPlainRoleFromWeapon(string? uid)
    {
        if (string.IsNullOrEmpty(uid)) return "DPS";
        string u = uid.ToUpperInvariant();
        if (u.Contains("HOLY") || u.Contains("NATUR")) return "Heal";
        if (u.Contains("_MACE") || u.Contains("_HAMMER") || u.Contains("QUARTERSTAFF") || u.Contains("SHAPESHIFTER_EARTH")) return "Tank";
        if (u.Contains("ARCANE") || u.Contains("ENIGMATIC") || u.Contains("LOCUS") || u.Contains("OATHKEEPER") || u.Contains("DAMNATION") || u.Contains("SHADOWCALLER")) return "Supp";
        return "DPS";
    }

    private static int EstimateIpFromEquip(List<string> eq)
    {
        if (eq.Count == 0) return 0;
        int sum = 0, cnt = 0;
        foreach (var uid in eq.Take(6))
        {
            var m = Regex.Match(uid.ToUpperInvariant(), @"^T(\d)_.*?(?:@(\d))?$");
            if (!m.Success) continue;
            int tier = int.Parse(m.Groups[1].Value);
            int ench = m.Groups[2].Success ? int.Parse(m.Groups[2].Value) : 0;
            sum += (tier + 3) * 100 + ench * 100 + 150;
            cnt++;
        }
        return cnt > 0 ? sum / cnt : 0;
    }

    private string GetPlayerRolePlainLocked(string playerName)
    {
        foreach (var kv in _playerProfilesByGuid)
        {
            if (kv.Value.Name.Equals(playerName, StringComparison.OrdinalIgnoreCase))
            {
                string w = _playerEquipByGuid.TryGetValue(kv.Key, out var eq) && eq.Count > 0 ? eq[0] : "";
                return InferPlainRoleFromWeapon(w);
            }
        }
        return "DPS";
    }

    private List<PartyRosterDto> GetPartyRosterLocked(int limit = 12)
    {
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var result = new List<PartyRosterDto>();
        foreach (var g in _partyGuids)
        {
            if (!_playerProfilesByGuid.TryGetValue(g, out var prof) || prof.Name.Length == 0) continue;
            if (!seen.Add(prof.Name)) continue;
            var eq = _playerEquipByGuid.TryGetValue(g, out var eqList) ? new List<string>(eqList) : new List<string>();
            string weapon = eq.Count > 0 ? eq[0] : "";
            int exactIp = _playerIpByGuid.GetValueOrDefault(g, 0);
            int ip = exactIp > 0 ? exactIp : EstimateIpFromEquip(eq);
            result.Add(new PartyRosterDto { Name = prof.Name, RoleLabel = InferRoleFromWeapon(weapon), ItemPower = ip, WeaponUniqueName = weapon, EquipmentUniqueNames = eq });
            if (result.Count >= limit) return result;
        }
        foreach (var name in _partyNames)
        {
            if (name.Length == 0 || !seen.Add(name)) continue;
            result.Add(new PartyRosterDto { Name = name, RoleLabel = "⚔️ DPS", ItemPower = 0, WeaponUniqueName = "" });
            if (result.Count >= limit) break;
        }
        return result;
    }

    private void HandleUpdateFame(Dictionary<int, object?> p)
    {
        long rawTotal = ToLong(p.GetValueOrDefault(1)) ?? 0;
        long newTotal = rawTotal > 0 ? rawTotal / 10000 : 0;
        long gain = 0;

        lock (_lock)
        {
            if (newTotal > 0 && _lastKnownTotalFame > 0)
            {
                long diff = newTotal - _lastKnownTotalFame;
                if (diff is > 0 and <= 5_000_000) gain = diff;
            }
            if (newTotal > 0) _lastKnownTotalFame = newTotal;

            if (gain <= 0)
            {
                long rawZ = ToLong(p.GetValueOrDefault(2)) ?? 0;
                bool prem = p.GetValueOrDefault(5) is bool b && b;
                long rawS = ToLong(p.GetValueOrDefault(10)) ?? 0;
                gain = rawZ / 10000;
                if (prem) gain = (gain * 15) / 10;
                gain += rawS / 10000;
            }
            if (gain <= 0) return;

            long now = NowMs();
            _redFame += gain;
            if (_currentFarmRun != null) _currentFarmRun.Fame += gain;
            var today = TodayRecordLocked();
            today.RedFame += gain;
            if (now - _lastGatherMs <= 5000) { _gatherFame += gain; today.GatherFame += gain; }
            if (now - _lastFishMs <= 5000) { _fishingFame += gain; }
            SaveDailyLocked();
        }
    }

    private void HandleUpdateReSpec(Dictionary<int, object?> p)
    {
        long c = (ToLong(p.GetValueOrDefault(2)) ?? 0) / 10000;
        if (c <= 0) return;
        lock (_lock)
        {
            _yellowFame += c;
            if (_currentFarmRun != null) _currentFarmRun.Fame += c;
            TodayRecordLocked().YellowFame += c;
            SaveDailyLocked();
        }
    }

    private void HandleUpdateMoney(Dictionary<int, object?> p)
    {
        var raw = ToLong(p.GetValueOrDefault(1));
        if (raw == null) return;
        long cur = raw.Value / 10000;
        if (cur < 0) return;
        lock (_lock)
        {
            long prev = _lastKnownSilver;
            _lastKnownSilver = cur;
            if (prev >= 0 && cur > prev)
            {
                long d = cur - prev;
                if (d is > 0 and <= 500_000_000)
                {
                    _silverGained += d;
                    if (_currentFarmRun != null) _currentFarmRun.Silver += d;
                    TodayRecordLocked().SilverGained += d;
                    SaveDailyLocked();
                }
            }
        }
    }

    private void HandleDiscoveredItem(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        var idx = ToInt(p.GetValueOrDefault(1));
        if (objId is not > 0 || idx is not > 0) return;
        int qty = Math.Max(1, ToInt(p.GetValueOrDefault(2)) ?? 1);
        long rawEst = ToLong(p.GetValueOrDefault(4)) ?? 0;
        long estSilver = rawEst >= 10_000 ? rawEst / 10_000 : rawEst;
        lock (_lock)
        {
            _discoveredItems[objId.Value] = new DiscoveredItem(idx.Value, qty, estSilver);
            if (_discoveredItems.Count > 2000) _discoveredItems.Clear();
        }
    }

    private void HandleLeave(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        if (objId == null) return;
        lock (_lock)
        {
            long now = NowMs();
            if (_chestById.TryGetValue(objId.Value, out var ch) && ch.Quality == "PENDING" && ch.LeftRangeAtMs == 0)
                ch.LeftRangeAtMs = now;
            if (_playerGuids.TryGetValue(objId.Value, out var guid) && guid.Length > 0)
                foreach (var c in _checkLog) if (c.Guid == guid && c.LeftRangeAtMs == 0) c.LeftRangeAtMs = now;
            if (_trackedEnemies.Remove(objId.Value, out var te) && _checkBotEnabled && _currentZoneType != "SAFE" && !IsFriendlyGuildOrAllyLocked(te.Name, te.Guild, te.Alliance))
            {
                string posLabel = te.HasPos ? FormatPositionLabel(te.PosX, te.PosY) : CurrentCompassDirectionLocked();
                double lastDist = te.HasPos ? Math.Sqrt((te.PosX + te.PosY) * (te.PosX + te.PosY) + (te.PosY - te.PosX) * (te.PosY - te.PosX)) : 999.0;
                double distToScout = (te.HasPos && _hasSelfPos) ? Math.Sqrt((te.PosX - _selfPosX) * (te.PosX - _selfPosX) + (te.PosY - _selfPosY) * (te.PosY - _selfPosY)) : 999.0;
                string tag = (te.HasPos && _hasSelfPos && distToScout < 35.0)
                    ? $"Out map · {posLabel}"
                    : (te.HasPos && te.SpawnDist > 0.0 && lastDist < te.SpawnDist - 15.0 ? $"Vào trong · {posLabel}" : $"Khuất tầm · {posLabel}");
                SendRoomEventAsync("out", te.Name, te.Guild, te.Alliance, te.Ip, 0, te.Equip, tag);
            }
        }
    }

    private long ComputeChestProfitLocked(ChestEntryDto ch)
    {
        long sum = 0;
        foreach (var (uid, qty) in ch.LootedItems.Values)
            sum += GetCachedPrice(uid) * qty;
        ch.EstimatedProfit = sum;
        return sum;
    }

    private void RecordChestItemLocked(long? containerObjId, string dedupKey, string uid, int qty)
    {
        if (string.IsNullOrEmpty(uid) || qty <= 0) return;
        long now = NowMs();
        ChestEntryDto? target = null;
        if (containerObjId.HasValue) _chestById.TryGetValue(containerObjId.Value, out target);
        if (target == null && _lastOpenedChestId > 0 && now - _lastOpenedChestMs <= 25_000)
            _chestById.TryGetValue(_lastOpenedChestId, out target);
        if (target == null) return;
        target.LootedItems[dedupKey] = (uid, qty);
        FetchPriceAsync(uid, 0);
    }

    private async Task PollRecentQuickChecksAsync()
    {
        try
        {
            long since;
            string myName, rId, rSec, sUrl, sGuild, sAlly;
            lock (_lock)
            {
                since = _lastQuickCheckCreatedAtMs;
                myName = _selfName;
                rId = _roomId;
                rSec = _roomSecret;
                sUrl = _serverBaseUrl;
                sGuild = _selfGuild;
                sAlly = _selfAlliance;
            }
            if (rId.Length == 0 || rSec.Length == 0) return;
            var qs = $"since={since}&roomId={Uri.EscapeDataString(rId)}&roomSecret={Uri.EscapeDataString(rSec)}&selfGuild={Uri.EscapeDataString(sGuild)}&selfAlliance={Uri.EscapeDataString(sAlly)}";
            using var req = new HttpRequestMessage(HttpMethod.Get, $"{sUrl}/api/albion-check/recent?{qs}");
            req.Headers.Add("x-api-key", ApiKey);
            var resp = await Http.SendAsync(req);
            if (!resp.IsSuccessStatusCode)
            {
                if ((int)resp.StatusCode == 403)
                {
                    var errBody = await resp.Content.ReadAsStringAsync();
                    lock (_lock) { _lastLog = $"⚠️ Phòng từ chối nhận Inspect ({(int)resp.StatusCode}): {errBody}"; }
                }
                return;
            }
            var json = await resp.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(json);
            var srvNap = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            if (doc.RootElement.TryGetProperty("napPlayers", out var npEl) && npEl.ValueKind == JsonValueKind.Array)
                foreach (var x in npEl.EnumerateArray()) { var s = x.GetString()?.Trim(); if (!string.IsNullOrEmpty(s)) srvNap.Add(s); }
            if (doc.RootElement.TryGetProperty("napGuilds", out var ngEl) && ngEl.ValueKind == JsonValueKind.Array)
                foreach (var x in ngEl.EnumerateArray()) { var s = x.GetString()?.Trim(); if (!string.IsNullOrEmpty(s)) srvNap.Add(s); }
            lock (_lock)
            {
                _roomNapTokens.Clear();
                foreach (var s in srvNap) _roomNapTokens.Add(s);
            }
            if (!doc.RootElement.TryGetProperty("items", out var itemsEl) || itemsEl.ValueKind != JsonValueKind.Array) return;
            long newest = since;
            var batch = new List<QuickCheckAlertDto>();
            foreach (var el in itemsEl.EnumerateArray())
            {
                long created = el.TryGetProperty("createdAtMs", out var cm) ? cm.GetInt64() : 0;
                if (created > newest) newest = created;
                string rep = el.TryGetProperty("reporter", out var rp) ? (rp.GetString()?.Trim() ?? "") : "";
                if (myName.Length > 0 && rep.Equals(myName, StringComparison.OrdinalIgnoreCase)) continue;
                var eqList = new List<string>();
                if (el.TryGetProperty("equipmentUniqueNames", out var eqEl) && eqEl.ValueKind == JsonValueKind.Array)
                    foreach (var u in eqEl.EnumerateArray()) { var s = u.GetString()?.Trim(); if (!string.IsNullOrEmpty(s)) eqList.Add(s); }
                var alert = new QuickCheckAlertDto
                {
                    PlayerName = el.TryGetProperty("playerName", out var pn) ? (pn.GetString() ?? "") : "",
                    GuildName = el.TryGetProperty("guildName", out var gn) ? (gn.GetString() ?? "") : "",
                    AllianceName = el.TryGetProperty("allianceName", out var an) ? (an.GetString() ?? "") : "",
                    ItemPower = el.TryGetProperty("itemPower", out var ip) ? ip.GetInt32() : 0,
                    EstValue = el.TryGetProperty("estValue", out var ev) ? ev.GetInt64() : 0,
                    ZoneName = el.TryGetProperty("zoneName", out var zn) ? (zn.GetString() ?? "") : "",
                    Direction = el.TryGetProperty("direction", out var dr) ? (dr.GetString() ?? "") : "",
                    Reporter = rep,
                    EquipmentUniqueNames = eqList,
                    ReceivedAtMs = NowMs(),
                    EventType = el.TryGetProperty("eventType", out var et) ? (et.GetString() ?? "inspect") : "inspect",
                    KillerName = el.TryGetProperty("killerName", out var kl) ? (kl.GetString() ?? "") : ""
                };
                if (alert.PlayerName.Length > 0) batch.Add(alert);
            }
            lock (_lock)
            {
                _lastQuickCheckCreatedAtMs = newest;
                foreach (var picked in batch)
                {
                    _quickCheckAlert = picked;
                    _pendingRemoteAlerts.Enqueue(picked);
                    while (_pendingRemoteAlerts.Count > 12) _pendingRemoteAlerts.Dequeue();
                    _lastLog = $"📡 Scout ({picked.Reporter}): {picked.PlayerName} ({picked.ItemPower} IP)";
                    string scoutGuid = $"scout:{picked.PlayerName}:{picked.ItemPower}";
                    if (!_checkLog.Any(x => x.Guid == scoutGuid))
                    {
                        _checkLog.Insert(0, new CheckEntryDto
                        {
                            Guid = scoutGuid,
                            TimeText = TimeNow(),
                            PlayerName = $"📡 {picked.PlayerName} ({(string.IsNullOrEmpty(picked.Reporter) ? "Scout" : picked.Reporter)})",
                            GuildName = picked.GuildName,
                            AllianceName = picked.AllianceName,
                            ItemPower = picked.ItemPower,
                            EquipmentUniqueNames = picked.EquipmentUniqueNames,
                            EstimatedGearValue = picked.EstValue,
                            InspectEstValue = picked.EstValue,
                            ZoneName = picked.ZoneName,
                            Direction = picked.Direction
                        });
                        if (_checkLog.Count > 50) _checkLog.RemoveRange(50, _checkLog.Count - 50);
                    }
                }
            }
        }
        catch { }
    }

    private void HandleNewLoot(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        if (objId == null) return;
        var body = (p.GetValueOrDefault(3) as string)?.Trim();
        lock (_lock) { _lootBodies[objId.Value] = string.IsNullOrEmpty(body) ? "Quái / Túi Loot" : $"Xác {body}"; }
    }

    private void HandleAttachContainer(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        var guid = ToHex(p.GetValueOrDefault(1));
        if (objId == null || guid.Length == 0) return;
        var slots = new List<long>();
        var rawSlots = p.GetValueOrDefault(3);
        if (rawSlots is List<object?> list) foreach (var el in list) slots.Add(ToLong(el) ?? 0);
        else if (rawSlots is byte[] bs) foreach (var b in bs) slots.Add(b);
        else if (rawSlots is int[] ia) foreach (var v in ia) slots.Add(v);
        else if (rawSlots is long[] la) foreach (var v in la) slots.Add(v);
        else if (rawSlots is short[] sa) foreach (var v in sa) slots.Add(v);
        if (slots.Count == 0) return;
        lock (_lock)
        {
            _containers[guid] = new LootContainer(objId.Value, slots);
            if (guid != _selfInventoryGuid)
            {
                string src = _lootBodies.GetValueOrDefault(objId.Value, "Rương / Túi Loot");
                bool isChest = _chestById.ContainsKey(objId.Value);
                foreach (var sid in slots)
                {
                    if (sid <= 0) continue;
                    _lootContainerItems[sid] = src;
                    _lootContainerObjIds[sid] = objId.Value;
                    if (isChest && _discoveredItems.TryGetValue(sid, out var disc) && _items.TryGetValue(disc.ItemIndex, out var ie))
                        RecordChestItemLocked(objId.Value, $"obj_{sid}", ie.UniqueName, disc.Quantity);
                }
            }
        }
    }

    private void HandleDetachContainer(Dictionary<int, object?> p)
    {
        var guid = ToHex(p.GetValueOrDefault(0));
        if (guid.Length > 0) lock (_lock) { _containers.Remove(guid); }
    }

    private void HandleInventoryMoveItem(Dictionary<int, object?> p)
    {
        var fromSlot = ToInt(p.GetValueOrDefault(0));
        var fromGuid = ToHex(p.GetValueOrDefault(1));
        var toGuid = ToHex(p.GetValueOrDefault(4));
        if (fromSlot == null || fromGuid.Length == 0 || fromGuid == toGuid) return;
        lock (_lock)
        {
            if (fromGuid == _selfInventoryGuid || !_containers.TryGetValue(fromGuid, out var c)) return;
            if (fromSlot < 0 || fromSlot >= c.Slots.Count) return;
            long itemObjId = c.Slots[fromSlot.Value];
            if (itemObjId <= 0 || !_discoveredItems.TryGetValue(itemObjId, out var item)) return;
            if (toGuid.Length > 0) _selfInventoryGuid = toGuid;
            c.Slots[fromSlot.Value] = 0;
            _lootContainerItems.Remove(itemObjId);
            _lootContainerObjIds.Remove(itemObjId);
            string uid = _items.TryGetValue(item.ItemIndex, out var e) ? e.UniqueName : "";
            string src = _lootBodies.GetValueOrDefault(c.ObjectId, "Rương / Túi Loot");
            RecordChestItemLocked(c.ObjectId, $"obj_{itemObjId}", uid, item.Quantity);
            AddLootLocked(_selfName.Length > 0 ? _selfName : "Tôi", GetDisplayName(item.ItemIndex), uid, item.Quantity, src, true);
        }
    }

    private static (string, string)? MapChestQuality(int? q) => q switch
    {
        0 => ("GREEN", "🟢 Green"),
        1 => ("BLUE", "🔵 Blue"),
        2 => ("PURPLE", "🟣 Purple"),
        3 => ("GOLD", "🟡 Gold"),
        _ => null
    };

    private void IncChestLocked(string q)
    {
        if (q == "GOLD") _chestGold++;
        else if (q == "PURPLE") _chestPurple++;
        else if (q == "BLUE") _chestBlue++;
        else if (q == "GREEN") _chestGreen++;
        if (_currentFarmRun != null) _currentFarmRun.ChestCount++;
    }

    private void HandleNewLootChest(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        if (objId == null) return;
        string uName = (p.GetValueOrDefault(3) as string)?.Trim() ?? "";
        string uLoc = (p.GetValueOrDefault(4) as string)?.Trim() ?? "";
        string comb = $"{uName} {uLoc}".ToUpperInvariant();
        string color = comb.Contains("LEGENDARY") ? "🟡 Rương Gold" : comb.Contains("RARE") ? "🟣 Rương Purple" : comb.Contains("UNCOMMON") ? "🔵 Rương Blue" : "🟢 Rương Green";
        string cType = comb.Contains("BOOKCHEST") ? "Sách" : comb.Contains("CORRUPTED") ? "Corrupted" : comb.Contains("MISTS") ? "Mists" : comb.Contains("STATIC") ? "Static" : (comb.Contains("AVALON") || comb.Contains("ROADS")) ? "Ava" : comb.Contains("GROUP") ? "Group" : comb.Contains("SOLO") ? "Solo" : "Dungeon";
        var rawQ = ToInt(p.GetValueOrDefault(21)) ?? (uName.StartsWith("STATIC_", StringComparison.OrdinalIgnoreCase) ? ToInt(p.GetValueOrDefault(23)) : null);
        var mapped = MapChestQuality(rawQ);

        lock (_lock)
        {
            _lootBodies[objId.Value] = $"{color} ({cType})";
            if (_chestById.TryGetValue(objId.Value, out var ex))
            {
                ex.LeftRangeAtMs = 0;
                if (ex.Quality == "PENDING" && mapped != null)
                {
                    IncChestLocked(mapped.Value.Item1);
                    ex.Quality = mapped.Value.Item1;
                    ex.QualityLabel = mapped.Value.Item2;
                    _lastOpenedChestId = objId.Value;
                    _lastOpenedChestMs = NowMs();
                    _lastLog = $"📦 {ex.ChestColor} ({ex.ChestType}) → {ex.QualityLabel}";
                }
                return;
            }
            if (mapped != null)
            {
                IncChestLocked(mapped.Value.Item1);
                _lastOpenedChestId = objId.Value;
                _lastOpenedChestMs = NowMs();
            }
            var entry = new ChestEntryDto
            {
                ObjectId = objId.Value, TimeText = TimeNow(), ChestColor = color, ChestType = cType,
                Quality = mapped?.Item1 ?? "PENDING", QualityLabel = mapped?.Item2 ?? "⏳ Chờ roll phẩm chất...", ZoneName = _currentZoneName
            };
            _chestById[objId.Value] = entry;
            _chestLog.Insert(0, entry);
            if (_chestLog.Count > 40) _chestLog.RemoveAt(_chestLog.Count - 1);
            _zoneObjectives[$"chest_{objId.Value}"] = ("📦", "Chest", ExtractUnlockMs(p), NowMs());
            _lastLog = $"📦 {color} ({cType}) → {entry.QualityLabel}";
        }
    }

    private void HandleUpdateLootChest(Dictionary<int, object?> p)
    {
        var objId = ToLong(p.GetValueOrDefault(0));
        var mapped = MapChestQuality(ToInt(p.GetValueOrDefault(13)));
        if (objId == null || mapped == null) return;
        lock (_lock)
        {
            if (_chestById.TryGetValue(objId.Value, out var ex))
            {
                ex.LeftRangeAtMs = 0;
                if (ex.Quality != mapped.Value.Item1)
                {
                    if (ex.Quality == "PENDING") IncChestLocked(mapped.Value.Item1);
                    ex.Quality = mapped.Value.Item1;
                    ex.QualityLabel = mapped.Value.Item2;
                    _lastOpenedChestId = objId.Value;
                    _lastOpenedChestMs = NowMs();
                    _lastLog = $"📦 {ex.ChestColor} ({ex.ChestType}) → {ex.QualityLabel}";
                }
                return;
            }
            IncChestLocked(mapped.Value.Item1);
            _lastOpenedChestId = objId.Value;
            _lastOpenedChestMs = NowMs();
            _lootBodies[objId.Value] = "📦 Rương Dungeon";
            var entry = new ChestEntryDto
            {
                ObjectId = objId.Value, TimeText = TimeNow(), ChestColor = "📦 Rương Dungeon", ChestType = "Dungeon",
                Quality = mapped.Value.Item1, QualityLabel = mapped.Value.Item2, ZoneName = _currentZoneName
            };
            _chestById[objId.Value] = entry;
            _chestLog.Insert(0, entry);
            if (_chestLog.Count > 40) _chestLog.RemoveAt(_chestLog.Count - 1);
            _lastLog = $"📦 Rương → {entry.QualityLabel}";
        }
    }

    private void AddLootLocked(string looter, string itemName, string uid, int qty, string src, bool isSelf)
    {
        if (isSelf)
        {
            long now = NowMs();
            string dk = $"{uid}|{itemName}|{qty}";
            if (_selfLootDedup.TryGetValue(dk, out var prev) && now - prev < 2500) return;
            _selfLootDedup[dk] = now;
        }
        _lootLog.Insert(0, new LootEntryDto
        {
            Id = Guid.NewGuid().ToString("N"), TimeText = TimeNow(), Looter = looter,
            ItemName = itemName, UniqueName = uid, Quantity = Math.Max(1, qty), Source = src, IsSelf = isSelf
        });
        if (_lootLog.Count > 250) _lootLog.RemoveAt(_lootLog.Count - 1);
        if (_currentFarmRun != null) _currentFarmRun.LootCount += Math.Max(1, qty);
        if (isSelf) { TodayRecordLocked().LootCount += Math.Max(1, qty); SaveDailyLocked(); }
    }

    private void HandleGrabbedLoot(Dictionary<int, object?> p)
    {
        bool isSilver = p.GetValueOrDefault(3) is bool b && b;
        string looter = (p.GetValueOrDefault(2) as string)?.Trim() ?? "";
        if (looter.Length == 0) return;
        long rawQty = ToLong(p.GetValueOrDefault(5)) ?? 1;
        if (isSilver)
        {
            // Silver thực nhận sau khi trừ thuế Guild đã được cập nhật chính xác qua HandleUpdateMoney (tránh cộng trùng & tính trước thuế)
            return;
        }
        string src = (p.GetValueOrDefault(1) as string)?.Trim() is { Length: > 0 } st ? st : "Quái / Rương";
        var itemNum = ToInt(p.GetValueOrDefault(4));
        var itemStr = (p.GetValueOrDefault(4) as string)?.Trim();
        string itemName = itemNum is > 0 ? GetDisplayName(itemNum.Value) : (!string.IsNullOrEmpty(itemStr) ? itemStr : "Unknown Item");
        string uid = itemNum is > 0 ? (_items.TryGetValue(itemNum.Value, out var e) ? e.UniqueName : "") : (itemStr != null && itemStr.StartsWith('T') && itemStr.Contains('_') ? itemStr : "");
        lock (_lock)
        {
            bool isSelf = _selfName.Length > 0 && looter.Equals(_selfName, StringComparison.OrdinalIgnoreCase);
            if (itemNum is > 0 && isSelf && NowMs() - _lastFishMs <= 5000 && (uid.Contains("_FISH_") || uid.Contains("_SEAWEED")))
                RecordGatheredLocked(itemNum.Value, Math.Max(1, rawQty));
            bool nearOpenedChest = _lastOpenedChestId > 0 && NowMs() - _lastOpenedChestMs <= 25_000;
            if (uid.Length > 0 && (nearOpenedChest || src.Contains("Chest", StringComparison.OrdinalIgnoreCase) || src.Contains("Rương", StringComparison.OrdinalIgnoreCase) || src.Contains("Treasure", StringComparison.OrdinalIgnoreCase)))
                RecordChestItemLocked(null, $"grab_{NowMs()}_{uid}", uid, (int)Math.Max(1, rawQty));
            AddLootLocked(looter, itemName, uid, (int)Math.Max(1, rawQty), src, isSelf);
        }
    }

    private async Task FlushMarketPricesAsync()
    {
        List<(string ItemId, string City, long Sell, long Buy)> batch;
        lock (_lock)
        {
            if (_pendingPrices.Count == 0) return;
            batch = _pendingPrices.Values.ToList();
            _pendingPrices.Clear();
        }
        try
        {
            var payload = new { prices = batch.Select(x => new { item_id = x.ItemId, city = x.City, sell_price_min = x.Sell, buy_price_max = x.Buy }).ToList() };
            using var req = new HttpRequestMessage(HttpMethod.Post, ServerUrl)
            {
                Content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json")
            };
            req.Headers.Add("x-api-key", ApiKey);
            var resp = await Http.SendAsync(req);
            if (resp.IsSuccessStatusCode)
            {
                lock (_lock) { _pricesUploaded += batch.Count; _lastSyncText = TimeNow(); }
            }
        }
        catch { }
    }

    private bool IsPartyLocked(long id, string name)
    {
        if (id == _selfObjectId && _selfObjectId > 0) return true;
        if (name.Length > 0 && (name == _selfName || _partyNames.Contains(name))) return true;
        return _playerGuids.TryGetValue(id, out var g) && _partyGuids.Contains(g);
    }

    private static string? ResolveCity(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var baseId = raw.Split('@')[0].Split('-')[0].Trim();
        if (ClusterToCity.TryGetValue(baseId, out var c)) return c;
        var l = raw.ToLowerInvariant();
        if (l.Contains("blackmarket") || l.Contains("black market")) return "Black Market";
        if (l.Contains("bridgewatch")) return "Bridgewatch";
        if (l.Contains("fortsterling") || l.Contains("fort sterling")) return "Fort Sterling";
        if (l.Contains("lymhurst")) return "Lymhurst";
        if (l.Contains("martlock")) return "Martlock";
        if (l.Contains("thetford")) return "Thetford";
        if (l.Contains("caerleon")) return "Caerleon";
        if (l.Contains("brecilien")) return "Brecilien";
        return null;
    }

    private string? FindClusterIdLocked(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var t = raw.Trim();
        if (t.Contains('@'))
        {
            var sp = t.Split('@');
            if (_zones.ContainsKey(sp[1].Trim())) return sp[1].Trim();
            if (_zones.ContainsKey(sp[0].Trim())) return sp[0].Trim();
        }
        if (_zones.ContainsKey(t)) return t;
        if (_zoneByName.TryGetValue(t, out var id)) return id;
        var trimmed = t.TrimStart('0');
        return trimmed.Length > 0 && _zones.ContainsKey(trimmed) ? trimmed : null;
    }

    private bool IsBrecilienLocked(string id) => id is "5000" or "5003" || (_zones.TryGetValue(id, out var z) && z.Name.Contains("Brecilien", StringComparison.OrdinalIgnoreCase));

    private ZoneNode? OnEnteredClusterLocked(string? raw)
    {
        var r = raw?.Trim() ?? "";
        if (r.Contains("HIDEOUT", StringComparison.OrdinalIgnoreCase) && _currentClusterId.Length > 0)
        {
            _hideoutZones.Add(_currentClusterId);
            return _zones.GetValueOrDefault(_currentClusterId);
        }
        var newId = FindClusterIdLocked(r);
        if (newId == null || !_zones.TryGetValue(newId, out var newNode)) return null;
        if (_currentClusterId.Length > 0 && _currentClusterId != newId)
        {
            _zones.TryGetValue(_currentClusterId, out var prevNode);
            bool isStatic = prevNode?.Neighbors.Contains(newId) == true || newNode.Neighbors.Contains(_currentClusterId) || _denByParent.GetValueOrDefault(_currentClusterId) == newId || _denByParent.GetValueOrDefault(newId) == _currentClusterId;
            bool prevSafe = prevNode?.Type is "CITY" or "PORTAL" or "REST" or "DEN";
            bool newSafe = newNode.Type is "CITY" or "PORTAL" or "REST" or "DEN";
            if (prevNode?.Type == "AVA" || newNode.Type == "AVA" || (!isStatic && prevNode != null && !prevSafe && !newSafe))
                RecordAvaLinkLocked(_currentClusterId, newId);
            if (prevNode?.Type == "AVA" && IsBrecilienLocked(newId)) _brecilienZones.Add(_currentClusterId);
            else if (newNode.Type == "AVA" && IsBrecilienLocked(_currentClusterId)) _brecilienZones.Add(newId);
        }
        if (_currentClusterId != newId) _zoneObjectives.Clear();
        _currentClusterId = newId;
        _currentZoneName = newNode.Name;
        _currentZoneType = newNode.Type;
        return newNode;
    }

    private void RecordAvaLinkLocked(string a, string b)
    {
        if (a == b) return;
        string key = string.CompareOrdinal(a, b) < 0 ? $"{a}|{b}" : $"{b}|{a}";
        long now = NowMs();
        _avaLinks[key] = new AvaLink(a, b, now, now + 8L * 3600 * 1000);
    }

    private static string ZoneBadge(string t) => t switch { "HO" => "🏠", "CITY" => "🏙️", "PORTAL" => "🌀", "REST" => "🏕️", "DEN" => "🏴", "BLUE" => "🔵", "YELLOW" => "🟡", "RED" => "🔴", "BLACK" => "⚫", "AVA" => "🟣", "STATIC" => "⚔️", _ => "🗺️" };
    private int SafetyPriorityLocked(ZoneNode z) => _hideoutZones.Contains(z.Id) ? 0 : z.Type switch { "CITY" => 1, "PORTAL" => 2, "REST" => 3, "DEN" => 4, "BLUE" => 5, "YELLOW" => 6, "AVA" => 7, "RED" => 8, "BLACK" => 9, "STATIC" => 98, _ => 99 };
    private static string ResIcon(string r) => r switch { "Ore" => "⛏️", "Wood" => "🪵", "Fiber" => "🌿", "Hide" => "🦊", "Stone" => "🪨", _ => "📦" };

    private string BuildMapSummaryLocked()
    {
        long now = NowMs();
        foreach (var k in _avaLinks.Where(kv => kv.Value.ExpiresAtMs <= now).Select(kv => kv.Key).ToList()) _avaLinks.Remove(k);
        _zones.TryGetValue(_currentClusterId, out var node);
        var sb = new StringBuilder();
        string tierStr = node != null && node.Tier.Length > 0 ? $" [{node.Tier}]" : "";
        sb.AppendLine($"📍 Hiện tại: {ZoneBadge(node?.Type ?? _currentZoneType)} {node?.Name ?? _currentZoneName}{tierStr}");
        sb.AppendLine($"🟣 Cổng Ava đã nối hôm nay: {_avaLinks.Count}");
        foreach (var k in _zoneObjectives.Where(kv => (now - kv.Value.UpdatedMs > 12L * 60_000) || (kv.Value.UnlockMs > 0 && now - kv.Value.UnlockMs > 10L * 60_000)).Select(kv => kv.Key).ToList()) _zoneObjectives.Remove(k);
        if (_zoneObjectives.Count > 0)
        {
            sb.AppendLine();
            sb.AppendLine($"⚡ SỰ KIỆN TRONG MAP NÀY ({_zoneObjectives.Count}):");
            foreach (var obj in _zoneObjectives.Values.OrderBy(o => o.UnlockMs > now ? o.UnlockMs : long.MaxValue).Take(20))
            {
                string t = obj.UnlockMs > now ? $"mở sau {(obj.UnlockMs - now) / 60000:D2}:{((obj.UnlockMs - now) / 1000) % 60:D2}" : "Đang mở";
                sb.AppendLine($"  {obj.Icon} {obj.Title} — {t}");
            }
        }
        if (node == null) { sb.Append("👉 Di chuyển qua 1 map bất kỳ để tự nhận diện & gợi ý đường thoát an toàn."); return sb.ToString(); }

        if (node.Type == "AVA")
        {
            bool hasBrec = _brecilienZones.Contains(_currentClusterId) || _avaLinks.Values.Any(l => (l.FromId == _currentClusterId && IsBrecilienLocked(l.ToId)) || (l.ToId == _currentClusterId && IsBrecilienLocked(l.FromId)));
            var large = string.Join(" ", node.Spots.Where(s => s.IsLarge).Select(s => $"{ResIcon(s.Resource)}{s.Resource}"));
            var small = string.Join(" ", node.Spots.Where(s => !s.IsLarge).Select(s => $"{ResIcon(s.Resource)}{s.Resource}"));
            string gatherTxt = (large.Length > 0, small.Length > 0) switch { (true, true) => $"Lớn: {large} | Nhỏ: {small}", (true, false) => $"Lớn: {large}", (false, true) => $"Nhỏ: {small}", _ => "Không có bãi tài nguyên" };
            sb.AppendLine();
            sb.AppendLine($"🟣 THÔNG TIN AVA ROAD ({(node.Tier.Length > 0 ? node.Tier : "Ava")}):");
            sb.AppendLine($"  📦 Rương: 🟢Green {node.G} · 🔵Blue {node.B} · 🟡Gold {node.Y}");
            sb.AppendLine($"  ⛏️ Gather: {gatherTxt}");
            sb.AppendLine($"  🌀 Cổng Brecilien: {(hasBrec ? "✅ CÓ cổng về Brecilien" : "❌ Chưa thấy trong map")}");
        }

        var candidates = new List<(string Label, string Dest, int Hops, string Chain)>();
        if (_hideoutZones.Count > 0 && FindSafePathLocked(_currentClusterId, z => _hideoutZones.Contains(z.Id)) is { } hoR)
            candidates.Add(("🏠 Về HO gần nhất", hoR.Dest, hoR.Hops, hoR.Chain));
        if (FindSafePathLocked(_currentClusterId, z => z.Type == "DEN") is { } denR)
            candidates.Add(("🏴 Về Den gần nhất", denR.Dest, denR.Hops, denR.Chain));
        if (FindSafePathLocked(_currentClusterId, z => z.Type == "REST") is { } restR)
            candidates.Add(("🏕️ Về Rest gần nhất", restR.Dest, restR.Hops, restR.Chain));
        if (FindSafePathLocked(_currentClusterId, z => z.Type is "PORTAL" or "CITY") is { } cityR)
            candidates.Add((cityR.Chain.Contains("🌀") ? "🌀 Về Portal gần nhất" : "🏙️ Về City gần nhất", cityR.Dest, cityR.Hops, cityR.Chain));
        if (FindSafePathLocked(_currentClusterId, z => z.Type is "BLUE" or "YELLOW") is { } safeR)
            candidates.Add(("🛡️ Về vùng Xanh / Vàng", safeR.Dest, safeR.Hops, safeR.Chain));

        var seenDest = new HashSet<string>();
        var topRoutes = candidates.OrderBy(x => x.Hops).Where(x => seenDest.Add(x.Dest)).Take(3).ToList();
        if (topRoutes.Count > 0)
        {
            sb.AppendLine();
            sb.AppendLine("🛡️ TUYẾN ĐƯỜNG AN TOÀN NHẤT:");
            foreach (var r in topRoutes)
                sb.AppendLine($"{r.Label} ({(r.Hops == 0 ? "đang an toàn" : $"{r.Hops} map")}):\n  {r.Chain}");
        }

        var directAva = _avaLinks.Values
            .Select(l => (Other: l.FromId == _currentClusterId ? l.ToId : (l.ToId == _currentClusterId ? l.FromId : ""), Link: l))
            .Where(x => x.Other.Length > 0 && _zones.ContainsKey(x.Other))
            .OrderByDescending(x => x.Link.DiscoveredAtMs).ToList();
        if (directAva.Count > 0)
        {
            sb.AppendLine();
            sb.AppendLine("🟣 Cổng Ava nối với map này:");
            foreach (var (oid, link) in directAva)
            {
                var on = _zones[oid];
                long rem = Math.Max(1, (link.ExpiresAtMs - now) / 60000);
                sb.AppendLine($"  ↔ {ZoneBadge(on.Type)} {on.Name} (~{rem / 60}h{rem % 60}p)");
            }
        }

        var nIds = new HashSet<string>(node.Neighbors);
        if (_denByParent.TryGetValue(_currentClusterId, out var localDen)) nIds.Add(localDen);
        var sortedN = nIds.Where(id => _zones.ContainsKey(id)).Select(id => _zones[id]).OrderBy(SafetyPriorityLocked).ToList();
        if (sortedN.Count > 0)
        {
            var ow = new List<string>(); var statics = new List<string>();
            foreach (var n in sortedN)
            {
                if (n.Type == "STATIC") statics.Add($"Static: {n.Name}{(n.Tier.Length > 0 ? $" ({n.Tier})" : "")}");
                else if (n.Type != "OTHER") ow.Add($"{(_hideoutZones.Contains(n.Id) ? "🏠" : ZoneBadge(n.Type))}{n.Name}");
            }
            if (ow.Count > 0) { sb.AppendLine(); sb.AppendLine($"🚪 Lối ra (xếp theo độ an toàn): {string.Join(", ", ow.Take(6))}"); }
            if (statics.Count > 0) sb.Append($"⚔️ {string.Join(" · ", statics)}");
        }
        return sb.ToString().TrimEnd();
    }

    private (string Dest, int Hops, string Chain)? FindSafePathLocked(string startId, Func<ZoneNode, bool> isGoal)
    {
        if (!_zones.TryGetValue(startId, out var start)) return null;
        if (isGoal(start)) return (start.Name, 0, $"{ZoneBadge(start.Type)}{start.Name}");

        var avaAdj = new Dictionary<string, List<string>>();
        foreach (var l in _avaLinks.Values)
        {
            if (!avaAdj.TryGetValue(l.FromId, out var a)) avaAdj[l.FromId] = a = new();
            a.Add(l.ToId);
            if (!avaAdj.TryGetValue(l.ToId, out var b)) avaAdj[l.ToId] = b = new();
            b.Add(l.FromId);
        }

        var dist = new Dictionary<string, int> { [startId] = 0 };
        var parent = new Dictionary<string, (string Prev, bool ViaAva)>();
        var pq = new PriorityQueue<(string Id, int Cost, int Hops), (int, int)>();
        pq.Enqueue((startId, 0, 0), (0, 0));

        string? found = null;
        while (pq.Count > 0)
        {
            var (id, cost, hops) = pq.Dequeue();
            if (cost > dist.GetValueOrDefault(id, int.MaxValue) || hops > 12) continue;
            if (!_zones.TryGetValue(id, out var cur)) continue;
            if (id != startId && isGoal(cur)) { found = id; break; }

            var allStatic = new List<string>(cur.Neighbors);
            if (_denByParent.TryGetValue(id, out var dId)) allStatic.Add(dId);
            foreach (var nid in allStatic)
            {
                if (!_zones.TryGetValue(nid, out var nn) || nn.Type is "STATIC" or "OTHER") continue;
                int nc = cost + (nn.Type is "CITY" or "PORTAL" or "REST" or "DEN" or "BLUE" or "YELLOW" ? 1 : nn.Type == "AVA" ? 2 : nn.Type == "RED" ? 3 : 4);
                if (nc < dist.GetValueOrDefault(nid, int.MaxValue)) { dist[nid] = nc; parent[nid] = (id, false); pq.Enqueue((nid, nc, hops + 1), (nc, hops + 1)); }
            }
            if (avaAdj.TryGetValue(id, out var al))
            {
                foreach (var nid in al)
                {
                    if (!_zones.TryGetValue(nid, out var nn) || nn.Type is "STATIC" or "OTHER") continue;
                    int nc = cost + 2;
                    if (nc < dist.GetValueOrDefault(nid, int.MaxValue)) { dist[nid] = nc; parent[nid] = (id, true); pq.Enqueue((nid, nc, hops + 1), (nc, hops + 1)); }
                }
            }
        }
        if (found == null) return null;
        var steps = new List<string>();
        string? c = found;
        while (c != null && _zones.TryGetValue(c, out var zn))
        {
            bool viaAva = parent.TryGetValue(c, out var pi) && pi.ViaAva;
            steps.Add($"{(viaAva ? "🟣" : ZoneBadge(zn.Type))}{zn.Name}");
            c = parent.TryGetValue(c, out pi) ? pi.Prev : null;
        }
        steps.Reverse();
        return (_zones[found].Name, Math.Max(0, steps.Count - 1), string.Join(" → ", steps));
    }

    public LiveSnapshotDto BuildSnapshot()
    {
        lock (_lock)
        {
            long now = NowMs();
            long elapsedSec = Math.Max(1, (now - _sessionStartMs) / 1000);
            long combatSec = GetCombatSecondsLocked();

            long gProfit = 0;
            var topG = new List<GatherItemDto>();
            foreach (var g in _gatherItems.Values)
            {
                long est = GetCachedPrice(g.UniqueName) * g.Quantity;
                gProfit += est;
                topG.Add(new GatherItemDto { UniqueName = g.UniqueName, DisplayName = g.DisplayName, Quantity = g.Quantity, EstimatedValue = est });
            }
            topG = topG.OrderByDescending(x => Math.Max(1, x.EstimatedValue)).Take(20).ToList();

            long allDmg = Math.Max(1, _combatStats.Values.Sum(x => x.Damage));
            var partyMerged = new Dictionary<string, (long Id, string Name, long Dmg, long Heal, long ActiveMs)>(StringComparer.OrdinalIgnoreCase);
            foreach (var x in _combatStats.Values.Where(x => x.IsParty && (x.Damage > 0 || x.Healing > 0)))
            {
                if (partyMerged.TryGetValue(x.Name, out var prev))
                    partyMerged[x.Name] = (prev.Id, prev.Name, prev.Dmg + x.Damage, prev.Heal + x.Healing, Math.Max(prev.ActiveMs, x.ActiveCombatMs));
                else
                    partyMerged[x.Name] = (x.Id, x.Name, x.Damage, x.Healing, Math.Max(1000, x.ActiveCombatMs));
            }
            var otherMerged = new Dictionary<string, (long Id, string Name, long Dmg, long Heal, long ActiveMs)>(StringComparer.OrdinalIgnoreCase);
            foreach (var x in _combatStats.Values.Where(x => !x.IsParty && (x.Damage > 0 || x.Healing > 0)))
            {
                if (partyMerged.ContainsKey(x.Name)) continue;
                if (otherMerged.TryGetValue(x.Name, out var prev))
                    otherMerged[x.Name] = (prev.Id, prev.Name, prev.Dmg + x.Damage, prev.Heal + x.Healing, Math.Max(prev.ActiveMs, x.ActiveCombatMs));
                else
                    otherMerged[x.Name] = (x.Id, x.Name, x.Damage, x.Healing, Math.Max(1000, x.ActiveCombatMs));
            }
            var party = partyMerged.Values.OrderByDescending(x => x.Dmg + x.Heal).Take(10)
                .Select(x => new CombatMemberDto { Id = x.Id, Name = x.Name, IsParty = true, Damage = x.Dmg, Healing = x.Heal, Dps = (x.Dmg * 1000) / Math.Max(1000, x.ActiveMs), Hps = (x.Heal * 1000) / Math.Max(1000, x.ActiveMs), Pct = (int)((x.Dmg * 100) / allDmg), Role = GetPlayerRolePlainLocked(x.Name) }).ToList();
            var other = otherMerged.Values.OrderByDescending(x => x.Dmg + x.Heal).Take(10)
                .Select(x => new CombatMemberDto { Id = x.Id, Name = x.Name, IsParty = false, Damage = x.Dmg, Healing = x.Heal, Dps = (x.Dmg * 1000) / Math.Max(1000, x.ActiveMs), Hps = (x.Heal * 1000) / Math.Max(1000, x.ActiveMs), Pct = (int)((x.Dmg * 100) / allDmg), Role = GetPlayerRolePlainLocked(x.Name) }).ToList();

            // Tự gỡ rương chưa mở (PENDING) sau 10 giây kể từ lúc rời phạm vi
            var expiredChests = _chestLog.Where(c => c.Quality == "PENDING" && c.LeftRangeAtMs > 0 && now - c.LeftRangeAtMs >= 10_000).ToList();
            foreach (var ec in expiredChests)
            {
                _chestLog.Remove(ec);
                _chestById.Remove(ec.ObjectId);
            }
            foreach (var ch in _chestLog) ComputeChestProfitLocked(ch);
            // Tự xóa lịch sử Check sau 30 giây kể từ lúc không còn thấy nhau
            _checkLog.RemoveAll(c => c.LeftRangeAtMs > 0 && now - c.LeftRangeAtMs >= 30_000);
            foreach (var c in _checkLog)
            {
                if (c.InspectEstValue > 0)
                {
                    c.EstimatedGearValue = c.InspectEstValue;
                }
                else
                {
                    long gearVal = 0;
                    foreach (var u in c.EquipmentUniqueNames) gearVal += GetCachedPrice(u);
                    c.EstimatedGearValue = gearVal;
                }
            }

            return new LiveSnapshotDto
            {
                IsRunning = true,
                CurrentCity = _currentCity,
                PacketsScanned = _packetsScanned,
                PricesCaptured = _pricesCaptured,
                PricesUploaded = _pricesUploaded,
                LastSyncText = _lastSyncText,
                LastLog = _lastLog,
                GatherCount = _gatherCount,
                GatherFame = _gatherFame,
                FishingCount = _fishingCount,
                FishingFame = _fishingFame,
                GatherProfit = gProfit,
                GatherProfitPerHour = (gProfit * 3600) / elapsedSec,
                TopGathered = topG,
                SelfLoot = _lootLog.Where(x => x.IsSelf).Take(40).ToList(),
                OtherLoot = _lootLog.Where(x => !x.IsSelf).Take(40).ToList(),
                ChestGreen = _chestGreen,
                ChestBlue = _chestBlue,
                ChestPurple = _chestPurple,
                ChestGold = _chestGold,
                ChestLog = _chestLog.Take(25).ToList(),
                RedFame = _redFame,
                YellowFame = _yellowFame,
                FamePerHour = ((_redFame + _yellowFame) * 3600) / elapsedSec,
                SilverGained = _silverGained,
                SilverPerHour = (_silverGained * 3600) / elapsedSec,
                ElapsedMinutes = elapsedSec / 60,
                PartyDps = party,
                OtherDps = other,
                CombatSeconds = combatSec,
                CurrentFarmRun = _currentFarmRun == null ? null : new FarmRunDto
                {
                    ClusterName = _currentFarmRun.ClusterName, ZoneType = _currentFarmRun.ZoneType,
                    TimeText = _currentFarmRun.TimeText, EnteredAtMs = _currentFarmRun.EnteredAtMs,
                    ExitedAtMs = now, Fame = _currentFarmRun.Fame, Silver = _currentFarmRun.Silver,
                    ChestCount = _currentFarmRun.ChestCount, LootCount = _currentFarmRun.LootCount
                },
                FarmRunHistory = _farmRunHistory.Take(10).ToList(),
                PartyRoster = GetPartyRosterLocked(12),
                QuickCheckAlert = (_quickCheckAlert != null && now - _quickCheckAlert.ReceivedAtMs <= 15_000) ? _quickCheckAlert : (_quickCheckAlert = null),
                RemoteAlertBatch = DrainRemoteAlertsLocked(),
                MapSummaryText = BuildMapSummaryLocked(),
                CheckLog = _checkLog.Take(30).ToList(),
                CheckBotEnabled = _checkBotEnabled,
                DailyHistory = _daily.Values.OrderByDescending(x => x.Date).Take(30).ToList(),
                UpdatedAtMs = now
            };
        }
    }

    private List<QuickCheckAlertDto> DrainRemoteAlertsLocked()
    {
        var list = new List<QuickCheckAlertDto>();
        while (_pendingRemoteAlerts.Count > 0 && list.Count < 6)
            list.Add(_pendingRemoteAlerts.Dequeue());
        return list;
    }

    private static int ReadInt32BE(byte[] b, int o) => (b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3];
    private static int? ToInt(object? o) => o is int i ? i : o is long l ? (int)l : o is short s ? s : o is byte b ? b : null;
    private static long? ToLong(object? o) => o is long l ? l : o is int i ? i : o is short s ? s : o is byte b ? b : null;
    private static double? ToDouble(object? o) => o is double d ? d : o is float f ? f : o is int i ? i : o is long l ? l : null;
    private static string ToHex(object? o) => o is byte[] bs && bs.Length > 0 ? Convert.ToHexString(bs).ToLowerInvariant() : "";
}
