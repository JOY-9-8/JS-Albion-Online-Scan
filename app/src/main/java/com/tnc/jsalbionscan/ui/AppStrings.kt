package com.tnc.jsalbionscan.ui

import android.content.Context

object AppStrings {
    private val strings = mapOf(
        "vi" to mapOf(
            "settings_title" to "⚙️ CÀI ĐẶT",
            "language" to "🌐 Ngôn ngữ",
            "squad_room" to "🔐 Phòng Squad / Guild (2 lớp)",
            "room_id" to "Room ID",
            "room_secret" to "Room Secret",
            "min_ip" to "IP tối thiểu",
            "save" to "💾 Lưu",
            "saved" to "Đã lưu cấu hình!",
            "copy_dps" to "📋 Sao chép DPS",
            "reset" to "Làm mới",
            "tab_dps" to "⚔️DPS",
            "tab_farm" to "🏰Farm",
            "tab_gath" to "⛏️Gath",
            "tab_flip" to "🔥Flip",
            "tab_map" to "🗺️Map",
            "tab_check" to "🔍Check"
        ),
        "en" to mapOf(
            "settings_title" to "⚙️ SETTINGS",
            "language" to "🌐 Language",
            "squad_room" to "🔐 Squad / Guild Room (2-Layer)",
            "room_id" to "Room ID",
            "room_secret" to "Room Secret",
            "min_ip" to "Min IP Alert",
            "save" to "💾 Save",
            "saved" to "Settings saved!",
            "copy_dps" to "📋 Copy DPS",
            "reset" to "Reset",
            "tab_dps" to "⚔️DPS",
            "tab_farm" to "🏰Farm",
            "tab_gath" to "⛏️Gath",
            "tab_flip" to "🔥Flip",
            "tab_map" to "🗺️Map",
            "tab_check" to "🔍Check"
        ),
        "zh" to mapOf(
            "settings_title" to "⚙️ 设置",
            "language" to "🌐 语言",
            "squad_room" to "🔐 公会/小队房间 (双重验证)",
            "room_id" to "房间 ID",
            "room_secret" to "房间密钥",
            "min_ip" to "最低 IP 提醒",
            "save" to "💾 保存",
            "saved" to "设置已保存！",
            "copy_dps" to "📋 复制 DPS",
            "reset" to "重置",
            "tab_dps" to "⚔️伤害",
            "tab_farm" to "🏰刷图",
            "tab_gath" to "⛏️采集",
            "tab_flip" to "🔥倒卖",
            "tab_map" to "🗺️地图",
            "tab_check" to "🔍检查"
        )
    )

    fun t(context: Context, key: String): String {
        val lang = OverlayPrefs.getLanguage(context)
        return strings[lang]?.get(key) ?: strings["vi"]?.get(key) ?: key
    }
}
