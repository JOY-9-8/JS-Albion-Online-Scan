using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Reflection;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Threading.Tasks;

namespace JSAlbionPcScanner;

public sealed class AuthDeviceDto
{
    [JsonPropertyName("deviceId")] public string DeviceId { get; set; } = "";
    [JsonPropertyName("deviceName")] public string DeviceName { get; set; } = "";
    [JsonPropertyName("platform")] public string Platform { get; set; } = "";
}

public sealed class AuthResponseDto
{
    [JsonPropertyName("ok")] public bool Ok { get; set; }
    [JsonPropertyName("code")] public string Code { get; set; } = "";
    [JsonPropertyName("error")] public string Error { get; set; } = "";
    [JsonPropertyName("message")] public string Message { get; set; } = "";
    [JsonPropertyName("username")] public string Username { get; set; } = "";
    [JsonPropertyName("token")] public string Token { get; set; } = "";
    [JsonPropertyName("active")] public bool Active { get; set; }
    [JsonPropertyName("banned")] public bool Banned { get; set; }
    [JsonPropertyName("expiresAtMs")] public long ExpiresAtMs { get; set; }
    [JsonPropertyName("remainingText")] public string RemainingText { get; set; } = "";
    [JsonPropertyName("devices")] public List<AuthDeviceDto> Devices { get; set; } = new();
}

public sealed class PcAuthClient
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(10) };

    public static async Task<AuthResponseDto> PostAuthAsync(PcConfig cfg, string endpoint, object payload)
    {
        try
        {
            using var req = new HttpRequestMessage(HttpMethod.Post, $"{cfg.ServerUrl.TrimEnd('/')}/api/albion-auth/{endpoint.TrimStart('/')}");
            req.Content = new StringContent(JsonSerializer.Serialize(payload), Encoding.UTF8, "application/json");
            req.Headers.Add("x-api-key", "0634278");
            if (!string.IsNullOrWhiteSpace(cfg.Token))
                req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", cfg.Token);

            using var resp = await Http.SendAsync(req);
            var text = await resp.Content.ReadAsStringAsync();
            var dto = JsonSerializer.Deserialize<AuthResponseDto>(text) ?? new AuthResponseDto();
            if (dto.Ok && !string.IsNullOrWhiteSpace(dto.Token))
            {
                cfg.Token = dto.Token;
                cfg.Username = dto.Username;
                cfg.Save();
            }
            return dto;
        }
        catch (Exception ex)
        {
            return new AuthResponseDto { Ok = false, Error = ex.Message };
        }
    }

    public static Task<AuthResponseDto> LoginAsync(PcConfig cfg, string username, string password) =>
        PostAuthAsync(cfg, "login", new
        {
            username = username.Trim(),
            password,
            deviceId = cfg.DeviceId,
            deviceName = Environment.MachineName,
            platform = "windows"
        });

    public static Task<AuthResponseDto> RegisterAsync(PcConfig cfg, string username, string password) =>
        PostAuthAsync(cfg, "register", new
        {
            username = username.Trim(),
            password,
            deviceId = cfg.DeviceId,
            deviceName = Environment.MachineName,
            platform = "windows"
        });

    public static Task<AuthResponseDto> VerifyAsync(PcConfig cfg) =>
        PostAuthAsync(cfg, "verify", new { username = cfg.Username, deviceId = cfg.DeviceId });

    public static Task<AuthResponseDto> RedeemKeyAsync(PcConfig cfg, string keyCode) =>
        PostAuthAsync(cfg, "redeem-key", new { username = cfg.Username, keyCode = keyCode.Trim().ToUpperInvariant() });

    public static Task<AuthResponseDto> UnlinkDeviceAsync(PcConfig cfg, string username, string password, string targetDeviceId) =>
        PostAuthAsync(cfg, "unlink-device", new { username = username.Trim(), password, targetDeviceId });
}

public static class NpcapHelper
{
    public static bool IsNpcapInstalled()
    {
        try
        {
            string sys32 = Environment.GetFolderPath(Environment.SpecialFolder.System);
            string npcapDir = Path.Combine(sys32, "Npcap");
            return File.Exists(Path.Combine(npcapDir, "wpcap.dll")) ||
                   File.Exists(Path.Combine(sys32, "wpcap.dll"));
        }
        catch
        {
            return false;
        }
    }

    public static bool ShouldIgnoreVirtualAdapter(string description)
    {
        if (string.IsNullOrWhiteSpace(description)) return false;
        string d = description.ToLowerInvariant();
        return d.Contains("loopback") || d.Contains("bluetooth") ||
               d.Contains("vmware") || d.Contains("virtualbox") ||
               d.Contains("wan miniport") || d.Contains("kernel debug");
    }

    public static void OpenNpcapDownload()
    {
        try
        {
            Process.Start(new ProcessStartInfo("https://npcap.com/#download") { UseShellExecute = true });
        }
        catch { }
    }
}

public static class AutoUpdater
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(30) };

    public static string CurrentVersion =>
        Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "2.0.0";

    public static async Task<(bool HasUpdate, string LatestVersion, string DownloadUrl, string Error)> CheckUpdateAsync(PcConfig cfg)
    {
        try
        {
            var json = await Http.GetStringAsync($"{cfg.ServerUrl.TrimEnd('/')}/api/app-update/latest");
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (!root.TryGetProperty("ok", out var okEl) || !okEl.GetBoolean())
                return (false, "", "", "Server error");

            string latest = root.TryGetProperty("latestVersion", out var vEl) ? (vEl.GetString() ?? "") : "";
            string dlUrl = root.TryGetProperty("pcDownloadUrl", out var dEl) ? (dEl.GetString() ?? "") : "";
            if (string.IsNullOrWhiteSpace(dlUrl))
                dlUrl = $"{cfg.ServerUrl.TrimEnd('/')}/api/app-update/download?asset=JS-Albion-PC-Scanner.exe";

            bool hasNew = !string.IsNullOrWhiteSpace(latest) &&
                          Version.TryParse(latest, out var lv) &&
                          Version.TryParse(CurrentVersion, out var cv) &&
                          lv > cv;
            return (hasNew, latest, dlUrl, "");
        }
        catch (Exception ex)
        {
            return (false, "", "", ex.Message);
        }
    }

    public static async Task<bool> DownloadAndApplyUpdateAsync(string downloadUrl)
    {
        try
        {
            string? currentExe = Process.GetCurrentProcess().MainModule?.FileName;
            if (string.IsNullOrWhiteSpace(currentExe) || !currentExe.EndsWith(".exe", StringComparison.OrdinalIgnoreCase))
                return false;

            string tempExe = Path.Combine(Path.GetTempPath(), "JS-Albion-PC-Scanner-new.exe");
            var bytes = await Http.GetByteArrayAsync(downloadUrl);
            if (bytes.Length < 100_000) return false;
            await File.WriteAllBytesAsync(tempExe, bytes);

            string batPath = Path.Combine(Path.GetTempPath(), "js_albion_update.bat");
            string bat = $@"@echo off
timeout /t 2 /nobreak >nul
move /y ""{tempExe}"" ""{currentExe}""
start """" ""{currentExe}""
del ""%~f0""
";
            await File.WriteAllTextAsync(batPath, bat, Encoding.Default);
            Process.Start(new ProcessStartInfo(batPath) { CreateNoWindow = true, UseShellExecute = true, WindowStyle = ProcessWindowStyle.Hidden });
            return true;
        }
        catch
        {
            return false;
        }
    }
}
