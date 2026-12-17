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

    public string ServerUrl { get; set; } = "https://js-albion-online-scan-5vpc.onrender.com";
    public string Username { get; set; } = "";
    public string Token { get; set; } = "";
    public string DeviceId { get; set; } = "";
    public string Language { get; set; } = "en"; // Default: en | vi | zh

    public string RoomId { get; set; } = "";
    public string RoomSecret { get; set; } = "";
    public bool SendInspectToDiscord { get; set; } = true;
    public bool MessengerNotifyMode { get; set; } = true;
    public int MinIpFilter { get; set; } = 0;
    public long MinSilverFilter { get; set; } = 0;
    public bool IgnoreSameGuild { get; set; } = true;
    public string NapList { get; set; } = "";
    public string CustomScoutPos { get; set; } = "";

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
            ["send_discord_toggle"] = "Send Inspect to Discord / Squad (ON/OFF)",
            ["test_messenger"] = "Test Messenger Notification",
            ["room_title"] = "Squad / Guild Room & Discord Settings",
            ["save_settings"] = "Save Settings",
            ["check_update"] = "Check Updates",
            ["language"] = "Language",
            ["tab_dashboard"] = "Dashboard",
            ["tab_guide"] = "Guide & About",
            ["waiting_data"] = "Waiting for Albion packets...",
            ["guide_text"] = @"📖 HOW TO USE JS TOOL & SETUP DISCORD

1. Quick Start (PC & Mobile):
- Register/Login on the web portal or inside the app (1 VIP account supports up to 3 devices).
- On PC: Ensure Npcap is installed (with WinPcap API-compatible mode), then launch Albion Online.
- Inspect notifications appear cleanly like a Messenger alert with Equipment Icons (no game overlay).

2. Setup Discord Bot for your Guild:
- Invite the official JS TOOL Bot to your Guild Discord server.
- Run /setup-scout in Discord (select your #scout channel and optionally lock your in-game Guild name).
- Run /getidguild in Discord to get your Server ID if you want to activate Guild Bot Pro.
- Copy the Room ID and Room Secret from the bot into JS TOOL Settings, toggle ON ""Send Inspect to Discord"", and click Save.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ ABOUT JS TOOL

JS TOOL is a statistics and data analysis utility built on the principles of Albion Online Statistics Analysis (PC), supporting Android, iOS, and PC.

How it works:
• Passive data reading only: The tool only records metrics from your own actions while playing.
• Zero game interference: We commit to never modifying game client files, no map radar, no auto-inspect, and strictly no automation or macros.

Is JS TOOL safe and compliant?
Based on the same operating principles as Albion Online Statistics Analysis, you can refer to the official statement from SirisLi (former SBI - Albion Online dev team) on the official forum:
https://forum.albiononline.com/index.php/Thread/124819-Regarding-3rd-Party-Software-and-Network-Traffic-aka-do-not-cheat-Update-16-45-U/

Summary of SBI's response:
""This analysis tool is permitted as long as it preserves its original nature, is not modified, and complies with our Terms of Service (ToS). You can use it with peace of mind. However, please read Support's rules carefully to ensure the tool always operates as described. Any feature exceeding allowed limits will be considered a violation."""
        },
        ["vi"] = new()
        {
            ["app_title"] = "JS TOOL — Phiên bản PC",
            ["vip_status"] = "Trạng thái VIP",
            ["login"] = "Đăng nhập",
            ["register"] = "Đăng ký",
            ["logout"] = "Đăng xuất",
            ["redeem_key"] = "Nạp Key VIP",
            ["npcap_ok"] = "Npcap: Sẵn sàng",
            ["npcap_missing"] = "Thiếu Npcap! Bấm để cài đặt",
            ["install_npcap"] = "Cài Npcap ngay",
            ["send_discord_toggle"] = "Bật/Tắt gửi Inspect lên Discord / Nhóm",
            ["test_messenger"] = "Test Thông báo Messenger",
            ["room_title"] = "Phòng Squad / Guild & Cài đặt Discord",
            ["save_settings"] = "Lưu cấu hình",
            ["check_update"] = "Kiểm tra cập nhật",
            ["language"] = "Ngôn ngữ",
            ["tab_dashboard"] = "Bảng điều khiển",
            ["tab_guide"] = "Hướng dẫn & Giới thiệu",
            ["waiting_data"] = "Đang chờ gói tin Albion...",
            ["guide_text"] = @"📖 HƯỚNG DẪN SỬ DỤNG JS TOOL & CÀI ĐẶT DISCORD

1. Bắt đầu nhanh (PC & Điện thoại):
- Đăng ký / Đăng nhập tài khoản (1 tài khoản VIP dùng tối đa 3 thiết bị: PC + Mobile).
- Trên PC: Cài Npcap (tích WinPcap API-compatible Mode), sau đó mở Albion Online.
- Thông báo Inspect hiện gọn ở góc dưới như tin nhắn Messenger kèm Icon trang bị (không vẽ UI đè lên game).

2. Cài đặt Discord Bot cho Guild:
- Mời Bot JS TOOL vào server Discord của Guild bạn.
- Gõ lệnh /setup-scout trên Discord (chọn kênh #scout và nhập tên Guild in-game để khóa bảo mật 2 lớp).
- Gõ /getidguild nếu cần lấy ID Server Discord để kích hoạt gói Bot Pro Guild.
- Nhập Room ID và Room Secret vào mục Cài đặt của JS TOOL, bật công tắc gửi Inspect lên Discord rồi bấm Lưu.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ GIỚI THIỆU VỀ JS TOOL

JS TOOL là công cụ thống kê và phân tích dữ liệu được phát triển dựa trên nguyên lý của Albion Online Statistics Analysis (bản PC), hỗ trợ đa nền tảng trên Android, iOS và PC.

Cơ chế hoạt động:
• Chỉ đọc dữ liệu bị động: Công cụ chỉ ghi nhận các thông số từ chính hành động của bạn trong quá trình chơi.
• Không can thiệp vào game: Cam kết không chỉnh sửa tệp tin game (client), không phải radar quét bản đồ, không tự động soi đồ và hoàn toàn không chứa tính năng auto hay macro.

JS TOOL có hợp lệ và an toàn không?
Về nguyên tắc hoạt động tương tự Albion Online Statistics Analysis, bạn có thể tham khảo phản hồi chính thức từ SirisLi (cựu nhân viên đội ngũ phát triển SBI - Albion Online) tại diễn đàn của game:
https://forum.albiononline.com/index.php/Thread/124819-Regarding-3rd-Party-Software-and-Network-Traffic-aka-do-not-cheat-Update-16-45-U/

Tóm tắt phản hồi từ phía SBI:
""Công cụ phân tích này được phép sử dụng, miễn là nó giữ nguyên bản chất gốc, không bị chỉnh sửa và tuân thủ Điều khoản dịch vụ (ToS) của chúng tôi. Bạn hoàn toàn có thể yên tâm sử dụng. Tuy nhiên, hãy đọc kỹ các quy định từ đội ngũ hỗ trợ để đảm bảo công cụ luôn hoạt động đúng như mô tả. Nếu phát hiện bất kỳ tính năng nào vượt quá giới hạn cho phép, phần mềm đó sẽ bị coi là vi phạm."""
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
            ["send_discord_toggle"] = "开启/关闭 发送检查信息到 Discord",
            ["test_messenger"] = "测试 Messenger 通知",
            ["room_title"] = "公会/小队房间 & Discord 设置",
            ["save_settings"] = "保存设置",
            ["check_update"] = "检查更新",
            ["language"] = "语言",
            ["tab_dashboard"] = "控制面板",
            ["tab_guide"] = "使用指南 & 关于",
            ["waiting_data"] = "正在等待阿尔比恩数据包...",
            ["guide_text"] = @"📖 JS TOOL 使用指南 & DISCORD 配置

1. 快速开始（PC & 手机）：
- 注册/登录账号（1 个 VIP 账号最多支持 3 台设备）。
- PC 端：确保已安装 Npcap（勾选 WinPcap 兼容模式），然后启动阿尔比恩 OL。
- 装备检查通知将以 Messenger 气泡形式显示在屏幕右下角并展示装备图标（无游戏内覆盖 UI）。

2. 为公会配置 Discord 机器人：
- 将官方 JS TOOL 机器人邀请到您的公会 Discord 服务器。
- 在 Discord 中输入 /setup-scout（选择接收频道并可绑定游戏内公会名称实现双重验证）。
- 输入 /getidguild 可获取当前服务器 ID 用于开通公会 Bot Pro。
- 将机器人返回的 Room ID 与 Room Secret 填入 JS TOOL 设置，开启发送开关并保存。

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ 关于 JS TOOL

JS TOOL 是基于 Albion Online Statistics Analysis（PC 版）原理开发的统计与数据分析工具，支持 Android、iOS 和 PC 多平台。

运行机制：
• 仅被动读取数据：工具仅记录您在游戏过程中的自身操作统计数据。
• 不干预游戏：承诺绝不修改游戏客户端文件，非地图雷达，不自动扫描玩家装备，完全不包含任何挂机或宏功能。

JS TOOL 是否合规且安全？
由于工作原理与 Albion Online Statistics Analysis 相同，您可参考官方论坛中 SirisLi（SBI 阿尔比恩开发团队前成员）的正式回复：
https://forum.albiononline.com/index.php/Thread/124819-Regarding-3rd-Party-Software-and-Network-Traffic-aka-do-not-cheat-Update-16-45-U/

SBI 官方回复摘要：
“只要该分析工具保持原有本质、未被篡改并遵守我们的服务条款（ToS），即允许使用，您可以放心使用。但请仔细阅读支持团队的规定，确保工具始终按描述运行。一旦发现任何超出允许范围的功能，该软件将被视为违规。”"
        }
    };

    public static string T(string lang, string key)
    {
        if (Strings.TryGetValue(lang, out var dict) && dict.TryGetValue(key, out var val)) return val;
        if (Strings["en"].TryGetValue(key, out var fb)) return fb;
        return key;
    }
}
