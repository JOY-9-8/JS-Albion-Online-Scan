using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.Win32;

namespace JSAlbionPcScanner;

public sealed class PcConfig
{
    private static readonly string ConfigDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "JSAlbionScan");
    private static readonly string ConfigPath = Path.Combine(ConfigDir, "config.json");

    public string ServerUrl { get; set; } = "https://js-albion-online-scan-8vfd.onrender.com";
    public string Username { get; set; } = "";
    public string Token { get; set; } = "";
    public string DeviceId { get; set; } = "";
    public string Language { get; set; } = "vi"; // vi | en | zh

    public string RoomId { get; set; } = "";
    public string RoomSecret { get; set; } = "";
    public string WebhookUrl { get; set; } = "";
    public int MinIpFilter { get; set; } = 0;
    public long MinSilverFilter { get; set; } = 0;
    public bool IgnoreSameGuild { get; set; } = true;

    public bool OverlayVisible { get; set; } = true;
    public bool MessengerNotifyMode { get; set; } = true;
    public bool OverlayClickThrough { get; set; } = false;
    public double OverlayOpacity { get; set; } = 0.90;
    public double OverlayX { get; set; } = 24;
    public double OverlayY { get; set; } = 24;
    public double OverlayWidth { get; set; } = 340;
    public double OverlayHeight { get; set; } = 270;

    public static PcConfig Load()
    {
        PcConfig cfg;
        try
        {
            if (File.Exists(ConfigPath))
            {
                var json = File.ReadAllText(ConfigPath, Encoding.UTF8);
                cfg = JsonSerializer.Deserialize<PcConfig>(json) ?? new PcConfig();
            }
            else cfg = new PcConfig();
        }
        catch
        {
            cfg = new PcConfig();
        }

        if (string.IsNullOrWhiteSpace(cfg.DeviceId))
        {
            cfg.DeviceId = ComputeStableMachineId();
            cfg.Save();
        }
        return cfg;
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(ConfigDir);
            File.WriteAllText(ConfigPath, JsonSerializer.Serialize(this, new JsonSerializerOptions { WriteIndented = true }), Encoding.UTF8);
        }
        catch { }
    }

    private static string ComputeStableMachineId()
    {
        string raw = $"{Environment.MachineName}|{Environment.UserName}";
        try
        {
            using var key = Registry.LocalMachine.OpenSubKey(@"SOFTWARE\Microsoft\Cryptography");
            var guid = key?.GetValue("MachineGuid")?.ToString();
            if (!string.IsNullOrWhiteSpace(guid)) raw = guid;
        }
        catch { }
        var hash = SHA256.HashData(Encoding.UTF8.GetBytes("JS-ALBION-" + raw));
        return "pc-" + Convert.ToHexString(hash)[..16].ToLowerInvariant();
    }
}

public static class PcI18n
{
    private static readonly Dictionary<string, Dictionary<string, string>> Strings = new()
    {
        ["vi"] = new()
        {
            ["app_title"] = "JS TOOL — PC Edition",
            ["vip_status"] = "Trạng thái VIP",
            ["login"] = "Đăng nhập",
            ["register"] = "Đăng ký",
            ["logout"] = "Đăng xuất",
            ["redeem_key"] = "Nạp Key VIP",
            ["npcap_ok"] = "Npcap: Sẵn sàng",
            ["npcap_missing"] = "Thiếu Npcap! Bấm để cài đặt",
            ["install_npcap"] = "Cài Npcap ngay",
            ["overlay_toggle"] = "Hiện Mini Overlay",
            ["overlay_lock"] = "Khóa chuột xuyên (Click-through)",
            ["overlay_reset"] = "Đặt lại vị trí góc",
            ["room_title"] = "Phòng Squad / Guild (Bảo mật 2 lớp)",
            ["filter_title"] = "Bộ lọc Inspect & Discord",
            ["save_settings"] = "Lưu cấu hình",
            ["check_update"] = "Kiểm tra cập nhật",
            ["language"] = "Ngôn ngữ",
            ["width_label"] = "Chiều rộng",
            ["height_label"] = "Chiều dài",
            ["tab_inspect"] = "Inspect",
            ["tab_stats"] = "Fame/Gather",
            ["tab_dps"] = "DPS",
            ["tab_loot"] = "Loot",
            ["no_inspect"] = "Chưa có dữ liệu Inspect địch.",
            ["waiting_data"] = "Đang chờ gói tin Albion..."
        },
        ["en"] = new()
        {
            ["app_title"] = "JS TOOL — PC Edition",
            ["vip_status"] = "VIP Status",
            ["login"] = "Login",
            ["register"] = "Register",
            ["logout"] = "Logout",
            ["redeem_key"] = "Redeem VIP Key",
            ["npcap_ok"] = "Npcap: Ready",
            ["npcap_missing"] = "Npcap Missing! Click to install",
            ["install_npcap"] = "Install Npcap",
            ["overlay_toggle"] = "Show Mini Overlay",
            ["overlay_lock"] = "Lock Click-Through",
            ["overlay_reset"] = "Reset Corner Position",
            ["room_title"] = "Squad / Guild Room (2-Layer Isolation)",
            ["filter_title"] = "Inspect & Discord Filter",
            ["save_settings"] = "Save Settings",
            ["check_update"] = "Check Updates",
            ["language"] = "Language",
            ["width_label"] = "Width",
            ["height_label"] = "Height",
            ["tab_inspect"] = "Inspect",
            ["tab_stats"] = "Fame/Gather",
            ["tab_dps"] = "DPS",
            ["tab_loot"] = "Loot",
            ["no_inspect"] = "No enemy inspect data yet.",
            ["waiting_data"] = "Waiting for Albion packets..."
        },
        ["zh"] = new()
        {
            ["app_title"] = "JS TOOL — PC 桌面版",
            ["vip_status"] = "VIP 状态",
            ["login"] = "登录",
            ["register"] = "注册",
            ["logout"] = "退出登录",
            ["redeem_key"] = "兑换 VIP 激活码",
            ["npcap_ok"] = "Npcap: 已就绪",
            ["npcap_missing"] = "缺少 Npcap！点击安装",
            ["install_npcap"] = "立即安装 Npcap",
            ["overlay_toggle"] = "显示悬浮小窗",
            ["overlay_lock"] = "锁定鼠标穿透",
            ["overlay_reset"] = "重置角落位置",
            ["room_title"] = "公会/小队房间 (双重验证)",
            ["filter_title"] = "装备检查与 Discord 过滤",
            ["save_settings"] = "保存设置",
            ["check_update"] = "检查更新",
            ["language"] = "语言",
            ["width_label"] = "宽度",
            ["height_label"] = "高度",
            ["tab_inspect"] = "装备检查",
            ["tab_stats"] = "声望/采集",
            ["tab_dps"] = "伤害统计",
            ["tab_loot"] = "战利品",
            ["no_inspect"] = "暂无敌方装备检查数据。",
            ["waiting_data"] = "正在等待阿尔比恩数据包..."
        }
    };

    public static string T(string lang, string key)
    {
        if (Strings.TryGetValue(lang, out var dict) && dict.TryGetValue(key, out var val)) return val;
        if (Strings["vi"].TryGetValue(key, out var fb)) return fb;
        return key;
    }
}
