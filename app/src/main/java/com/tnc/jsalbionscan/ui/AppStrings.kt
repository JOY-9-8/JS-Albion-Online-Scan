package com.tnc.jsalbionscan.ui

import android.content.Context

object AppStrings {
    const val SBI_FORUM_URL = "https://forum.albiononline.com/index.php/Thread/124819-Regarding-3rd-Party-Software-and-Network-Traffic-aka-do-not-cheat-Update-16-45-U/"

    private val strings = mapOf(
        "en" to mapOf(
            "nav_home" to "🏠 Home",
            "nav_settings" to "⚙️ Settings",
            "nav_guide" to "📖 Guide",
            "login_title" to "Sign In / Register",
            "btn_login" to "LOGIN",
            "btn_register" to "REGISTER",
            "btn_forgot" to "Forgot Password?",
            "btn_logout" to "Logout",
            "btn_start" to "▶ START",
            "btn_stop" to "⏹ STOP",
            "settings_title" to "⚙️ ACCOUNT & APP SETTINGS",
            "sec_account" to "👤 Account Information",
            "sec_password" to "🔑 Change Password",
            "new_pass_hint" to "New password (min 6 chars)",
            "btn_change_pass" to "Update Password",
            "sec_vip" to "💎 VIP Subscription & Renewal",
            "key_hint" to "Enter VIP Key (JS-30D-...)",
            "btn_redeem" to "Redeem Key",
            "btn_buy_momo" to "💳 Renew VIP via MoMo Web",
            "sec_app" to "🔧 App & Discord Settings",
            "chk_discord_inspect" to "Send Inspect to Discord / Squad (ON/OFF)",
            "room_id" to "Room ID",
            "room_secret" to "Room Secret",
            "min_ip" to "⚔️ Min IP Alert (0 = All)",
            "min_silver" to "💰 Min Est Silver (0 = All)",
            "language" to "🌐 Language",
            "save" to "💾 Save Settings",
            "saved" to "Settings saved!",
            "btn_open_forum" to "🔗 Open Official SBI Forum Thread",
            "guide_text" to """
📖 HOW TO USE JS TOOL & SETUP DISCORD

1. Quick Start:
• Sign in or register a VIP account (1 account supports up to 3 devices: PC + Mobile).
• Tap START SCAN to begin passive traffic capture (no overlay is drawn over your game).
• When you inspect an enemy or receive a Squad alert, JS TOOL shows a Messenger-style notification with Equipment Icons.

2. Setup Discord Bot for your Guild:
• Invite the official JS TOOL Bot to your Guild Discord server.
• Run /setup-scout in Discord (choose #scout channel and optionally bind your in-game Guild name).
• Run /getidguild to get your Server ID for Guild Bot Pro.
• Paste Room ID and Room Secret in Settings, enable "Send Inspect to Discord", and tap Save.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ ABOUT JS TOOL

JS TOOL is a statistics and data analysis utility built on the principles of Albion Online Statistics Analysis (PC), supporting Android, iOS, and PC.

How it works:
• Passive data reading only: The tool only records metrics from your own actions while playing.
• Zero game interference: We commit to never modifying game client files, no map radar, no auto-inspect, and strictly no automation or macros.

Is JS TOOL safe and compliant?
Based on the same operating principles as Albion Online Statistics Analysis, you can refer to the official statement from SirisLi (former SBI - Albion Online dev team) on the official forum:
$SBI_FORUM_URL

Summary of SBI's response:
"This analysis tool is permitted as long as it preserves its original nature, is not modified, and complies with our Terms of Service (ToS). You can use it with peace of mind. However, please read Support's rules carefully to ensure the tool always operates as described. Any feature exceeding allowed limits will be considered a violation."
""".trimIndent()
        ),
        "vi" to mapOf(
            "nav_home" to "🏠 Trang chủ",
            "nav_settings" to "⚙️ Cài đặt",
            "nav_guide" to "📖 Hướng dẫn",
            "login_title" to "Đăng nhập / Đăng ký",
            "btn_login" to "ĐĂNG NHẬP",
            "btn_register" to "ĐĂNG KÝ",
            "btn_forgot" to "Quên mật khẩu?",
            "btn_logout" to "Đăng xuất",
            "btn_start" to "▶ BẮT ĐẦU",
            "btn_stop" to "⏹ DỪNG",
            "settings_title" to "⚙️ CÀI ĐẶT TÀI KHOẢN & ỨNG DỤNG",
            "sec_account" to "👤 Thông tin tài khoản",
            "sec_password" to "🔑 Đổi mật khẩu",
            "new_pass_hint" to "Mật khẩu mới (tối thiểu 6 ký tự)",
            "btn_change_pass" to "Đổi mật khẩu",
            "sec_vip" to "💎 Thông tin & Gia hạn VIP",
            "key_hint" to "Nhập Key VIP (JS-30D-...)",
            "btn_redeem" to "Nạp Key",
            "btn_buy_momo" to "💳 Gia hạn VIP qua MoMo Web",
            "sec_app" to "🔧 Cài đặt App & Discord",
            "chk_discord_inspect" to "Bật/Tắt gửi Inspect lên Discord / Nhóm",
            "room_id" to "Room ID",
            "room_secret" to "Room Secret",
            "min_ip" to "⚔️ IP tối thiểu (0 = Tất cả)",
            "min_silver" to "💰 Giá Est tối thiểu (0 = Tất cả)",
            "language" to "🌐 Ngôn ngữ",
            "save" to "💾 Lưu cài đặt",
            "saved" to "Đã lưu cấu hình!",
            "btn_open_forum" to "🔗 Mở bài viết chính thức từ SBI",
            "guide_text" to """
📖 HƯỚNG DẪN SỬ DỤNG JS TOOL & CÀI ĐẶT DISCORD

1. Bắt đầu nhanh:
• Đăng nhập hoặc đăng ký tài khoản VIP (1 tài khoản dùng tối đa 3 thiết bị: PC + Điện thoại).
• Bấm BẮT ĐẦU QUÉT để chạy ngầm (không vẽ UI đè lên màn hình game).
• Khi bạn bấm Inspect địch hoặc nhận tin từ nhóm, JS TOOL gửi thông báo kiểu Messenger kèm Icon trang bị.

2. Cài đặt Discord Bot cho Guild:
• Mời Bot JS TOOL vào server Discord của Guild bạn.
• Gõ lệnh /setup-scout trên Discord (chọn kênh #scout và nhập tên Guild in-game để khóa 2 lớp).
• Gõ /getidguild nếu cần lấy ID Server Discord để kích hoạt Bot Pro Guild.
• Nhập Room ID và Room Secret vào mục Cài đặt, bật gửi Inspect lên Discord rồi bấm Lưu.

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ GIỚI THIỆU VỀ JS TOOL

JS TOOL là công cụ thống kê và phân tích dữ liệu được phát triển dựa trên nguyên lý của Albion Online Statistics Analysis (bản PC), hỗ trợ đa nền tảng trên Android, iOS và PC.

Cơ chế hoạt động:
• Chỉ đọc dữ liệu bị động: Công cụ chỉ ghi nhận các thông số từ chính hành động của bạn trong quá trình chơi.
• Không can thiệp vào game: Cam kết không chỉnh sửa tệp tin game (client), không phải radar quét bản đồ, không tự động soi đồ và hoàn toàn không chứa tính năng auto hay macro.

JS TOOL có hợp lệ và an toàn không?
Về nguyên tắc hoạt động tương tự Albion Online Statistics Analysis, bạn có thể tham khảo phản hồi chính thức từ SirisLi (cựu nhân viên đội ngũ phát triển SBI - Albion Online) tại diễn đàn của game:
$SBI_FORUM_URL

Tóm tắt phản hồi từ phía SBI:
"Công cụ phân tích này được phép sử dụng, miễn là nó giữ nguyên bản chất gốc, không bị chỉnh sửa và tuân thủ Điều khoản dịch vụ (ToS) của chúng tôi. Bạn hoàn toàn có thể yên tâm sử dụng. Tuy nhiên, hãy đọc kỹ các quy định từ đội ngũ hỗ trợ để đảm bảo công cụ luôn hoạt động đúng như mô tả. Nếu phát hiện bất kỳ tính năng nào vượt quá giới hạn cho phép, phần mềm đó sẽ bị coi là vi phạm."
""".trimIndent()
        ),
        "zh" to mapOf(
            "nav_home" to "🏠 主页",
            "nav_settings" to "⚙️ 设置",
            "nav_guide" to "📖 指南",
            "login_title" to "登录 / 注册",
            "btn_login" to "登录",
            "btn_register" to "注册",
            "btn_forgot" to "忘记密码？",
            "btn_logout" to "退出登录",
            "btn_start" to "▶ 开始",
            "btn_stop" to "⏹ 停止",
            "settings_title" to "⚙️ 账号与应用设置",
            "sec_account" to "👤 账号信息",
            "sec_password" to "🔑 修改密码",
            "new_pass_hint" to "新密码（至少6位）",
            "btn_change_pass" to "更新密码",
            "sec_vip" to "💎 VIP 套餐与续费",
            "key_hint" to "输入 VIP 激活码 (JS-30D-...)",
            "btn_redeem" to "兑换激活码",
            "btn_buy_momo" to "💳 通过 MoMo 网页续费",
            "sec_app" to "🔧 应用与 Discord 设置",
            "chk_discord_inspect" to "开启/关闭 发送检查信息到 Discord",
            "room_id" to "房间 ID",
            "room_secret" to "房间密钥",
            "min_ip" to "⚔️ 最低 IP 提醒 (0 = 全部)",
            "min_silver" to "💰 最低估值银币 (0 = 全部)",
            "language" to "🌐 语言",
            "save" to "💾 保存设置",
            "saved" to "设置已保存！",
            "btn_open_forum" to "🔗 打开 SBI 官方论坛原帖",
            "guide_text" to """
📖 JS TOOL 使用指南 & DISCORD 配置

1. 快速开始：
• 登录或注册 VIP 账号（1 个账号最多支持 3 台设备：PC + 手机）。
• 点击开始扫描即可在后台运行（无游戏内覆盖 UI）。
• 当您手动检查敌方玩家或收到小队提醒时，JS TOOL 会弹出类似 Messenger 的通知并显示装备图标。

2. 为公会配置 Discord 机器人：
• 将官方 JS TOOL 机器人邀请到您的公会 Discord 服务器。
• 在 Discord 中输入 /setup-scout（选择接收频道并可绑定游戏内公会名称）。
• 输入 /getidguild 获取服务器 ID 以开通公会 Bot Pro。
• 将 Room ID 与 Room Secret 填入设置，开启发送到 Discord 开关并保存。

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
ℹ️ 关于 JS TOOL

JS TOOL 是基于 Albion Online Statistics Analysis（PC 版）原理开发的统计与数据分析工具，支持 Android、iOS 和 PC 多平台。

运行机制：
• 仅被动读取数据：工具仅记录您在游戏过程中的自身操作统计数据。
• 不干预游戏：承诺绝不修改游戏客户端文件，非地图雷达，不自动扫描玩家装备，完全不包含任何挂机或宏功能。

JS TOOL 是否合规且安全？
由于工作原理与 Albion Online Statistics Analysis 相同，您可参考官方论坛中 SirisLi（SBI 阿尔比恩开发团队前成员）的正式回复：
$SBI_FORUM_URL

SBI 官方回复摘要：
“只要该分析工具保持原有本质、未被篡改并遵守我们的服务条款（ToS），即允许使用，您可以放心使用。但请仔细阅读支持团队的规定，确保工具始终按描述运行。一旦发现任何超出允许范围的功能，该软件将被视为违规。”
""".trimIndent()
        )
    )

    fun t(context: Context, key: String): String {
        val lang = OverlayPrefs.getLanguage(context)
        return strings[lang]?.get(key) ?: strings["en"]?.get(key) ?: key
    }
}
