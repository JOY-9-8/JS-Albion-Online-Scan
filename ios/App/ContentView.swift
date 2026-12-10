import SwiftUI
import UIKit

struct PiPHostView: UIViewRepresentable {
    let controller: PiPOverlayController
    let provider: () -> (String, [String], Int)

    func makeUIView(context: Context) -> UIView {
        let v = UIView(frame: CGRect(x: 0, y: 0, width: 240, height: 140))
        v.backgroundColor = .clear
        controller.attach(to: v, provider: provider)
        return v
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        controller.attach(to: uiView, provider: provider)
    }
}

struct FlipResultItem: Identifiable {
    let id: String
    let label: String
    let buyCity: String
    let sellCity: String
    let buySellPrice: Int64
    let buyBuyPrice: Int64
    let sellBuyPrice: Int64
    let sellSellPrice: Int64
    let profit: Int64
    let roi: Double
    let buySource: String
    let sellSource: String
    let buyDateMs: Int64
    let sellDateMs: Int64
}

struct ContentView: View {
    @StateObject private var vpn = VpnManager()
    @StateObject private var pip = PiPOverlayController()

    @AppStorage("app_language") private var appLanguage: String = "vi"
    @State private var activeTab: Int = 0
    @State private var selectedDayIndex: Int = 0
    @State private var compactMode: Bool = false
    @State private var copiedDpsFeedback: Bool = false

    @State private var flipBuyCity: String = "Thetford"
    @State private var flipSellCity: String = "Fort Sterling"
    @State private var flipSortNewest: Bool = false
    @State private var flipLoading: Bool = false
    @State private var flipStatus: String = "Chọn Mua → Bán rồi bấm 🔍 Quét Flip"
    @State private var flipItems: [FlipResultItem] = []

    private let flipBuyCities = ["Bridgewatch", "Fort Sterling", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien"]
    private let flipSellCities = ["Fort Sterling", "Bridgewatch", "Lymhurst", "Martlock", "Thetford", "Caerleon", "Brecilien", "Black Market"]

    private let obsidian = Color(red: 0.035, green: 0.051, blue: 0.086)
    private let cardBg = Color(red: 0.075, green: 0.106, blue: 0.180)
    private let gold = Color(red: 0.831, green: 0.686, blue: 0.216)
    private let goldLight = Color(red: 0.953, green: 0.843, blue: 0.490)
    private let borderSlate = Color(red: 0.141, green: 0.196, blue: 0.302)

    private var tabs: [String] {
        switch appLanguage {
        case "en": return ["⚔️DPS", "🏰Farm", "⛏️Gath", "🔥Flip", "🗺️Map", "🔍Check"]
        case "zh": return ["⚔️伤害", "🏰刷图", "⛏️采集", "🔥倒卖", "🗺️地图", "🔍检查"]
        default: return ["⚔️DPS", "🏰Farm", "⛏️Gath", "🔥Flip", "🗺️Map", "🔍Check"]
        }
    }

    private func fmt(_ v: Int64) -> String {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.locale = Locale(identifier: "en_US")
        return f.string(from: NSNumber(value: v)) ?? "\(v)"
    }

    var body: some View {
        ZStack {
            obsidian.ignoresSafeArea()

            if compactMode {
                compactAndroidOverlayView
            } else {
                ScrollView {
                    VStack(spacing: 14) {
                        headerCard
                        Picker("Language", selection: $appLanguage) {
                            Text("Tiếng Việt").tag("vi")
                            Text("English").tag("en")
                            Text("中文").tag("zh")
                        }
                        .pickerStyle(.segmented)
                        modeCard
                        actionRow
                        if !pip.pipStatusNote.isEmpty {
                            Text(pip.pipStatusNote)
                                .font(.caption)
                                .foregroundColor(goldLight)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(cardBg)
                                .cornerRadius(10)
                        }
                        if !vpn.errorMessage.isEmpty {
                            Text(vpn.errorMessage)
                                .font(.caption)
                                .foregroundColor(.red)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(cardBg)
                                .cornerRadius(10)
                        }
                        tabBar
                        activeTabCard
                        pipPreviewCard
                        dailyHistoryCard
                        logCard
                    }
                    .padding(16)
                }
            }
        }
        .preferredColorScheme(.dark)
        .onAppear {
            pip.onSkipTab = { delta in
                activeTab = (activeTab + delta + tabs.count) % tabs.count
            }
        }
        .onChange(of: vpn.snapshot.updatedAtMs) { _ in
            if let checks = vpn.snapshot.checkLog, !checks.isEmpty {
                pip.prefetchIcons(for: checks)
            }
        }
    }

    private var compactAndroidOverlayView: some View {
        VStack(spacing: 8) {
            // Thanh tiêu đề y hệt bảng nổi Android
            HStack(spacing: 6) {
                Text("\(vpn.isConnected ? "🟢" : "🔴") \(vpn.snapshot.currentCity) · ☁️ \(fmt(vpn.snapshot.pricesUploaded)) giá")
                    .font(.system(size: 12.2, weight: .bold))
                    .foregroundColor(gold)
                    .lineLimit(1)
                Spacer()
                Button(action: { compactMode = false }) {
                    Text("⚙️")
                        .font(.system(size: 13))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(cardBg)
                        .overlay(RoundedRectangle(cornerRadius: 7).stroke(borderSlate, lineWidth: 1))
                        .cornerRadius(7)
                }
                Button(action: { vpn.toggleScan() }) {
                    Text(vpn.isConnected ? "⏹️" : "▶️")
                        .font(.system(size: 13))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(vpn.isConnected ? Color.red.opacity(0.85) : gold)
                        .cornerRadius(7)
                }
            }

            tabBar

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    switch activeTab {
                    case 0: dpsTabView
                    case 1: farmTabView
                    case 2: gatherTabView
                    case 3: flipTabView
                    case 4: mapTabView
                    default: checkTabView
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(10)
            }
            .background(cardBg)
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(borderSlate, lineWidth: 1))
            .cornerRadius(10)

            Text(vpn.snapshot.lastLog)
                .font(.system(size: 11))
                .foregroundColor(Color(red: 0.58, green: 0.64, blue: 0.72))
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)

            quickCheckBanner

            HStack(spacing: 8) {
                if activeTab == 0 {
                    Button(action: copyPartyDpsReport) {
                        Text(copiedDpsFeedback ? "✅ Đã sao chép!" : "📋 Sao chép DPS")
                            .font(.system(size: 12.2, weight: .bold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(copiedDpsFeedback ? Color.green.opacity(0.85) : Color(red: 0.059, green: 0.463, blue: 0.431))
                            .cornerRadius(9)
                    }
                } else if activeTab == 5 {
                    let botOn = vpn.snapshot.checkBotEnabled ?? false
                    Button(action: { vpn.sendCommand("TOGGLE_CHECK_BOT") }) {
                        Text(botOn ? "🤖 Bot: ON" : "🤖 Bot: OFF")
                            .font(.system(size: 12.2, weight: .bold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(botOn ? Color(red: 0.082, green: 0.502, blue: 0.239) : Color(red: 0.2, green: 0.255, blue: 0.333))
                            .cornerRadius(9)
                    }
                }
                Button(action: {
                    vpn.sendCommand(activeTab == 4 ? "CLEAR_MAP" : "RESET_SESSION")
                }) {
                    Text("Rest")
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundColor(obsidian)
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(gold)
                        .cornerRadius(9)
                }
            }
        }
        .padding(12)
        .background(obsidian)
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(gold, lineWidth: 1.5))
        .cornerRadius(16)
        .padding(8)
    }

    private var pipPreviewCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("📺 XEM TRƯỚC CỬA SỔ NỔI (PiP)")
                .font(.system(size: 11.5, weight: .bold))
                .foregroundColor(gold)
            PiPHostView(controller: pip) { self.buildPiPContent() }
                .frame(height: 150)
                .frame(maxWidth: .infinity)
                .cornerRadius(12)
        }
        .padding(12)
        .background(cardBg)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderSlate, lineWidth: 1))
        .cornerRadius(14)
    }

    private var headerCard: some View {
        HStack(spacing: 12) {
            Image("AppLogo")
                .resizable()
                .scaledToFill()
                .frame(width: 48, height: 48)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(gold, lineWidth: 1.2))

            VStack(alignment: .leading, spacing: 3) {
                Text("JS ALBION SCAN")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(.white)
                Text("🟢 \(vpn.snapshot.currentCity) · ☁️ \(fmt(vpn.snapshot.pricesUploaded)) giá · 📡 \(fmt(vpn.snapshot.packetsScanned))")
                    .font(.system(size: 11))
                    .foregroundColor(gold)
                    .lineLimit(1)
            }
            Spacer()
            Text(vpn.vpnStatusText)
                .font(.system(size: 12, weight: .bold))
                .foregroundColor(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(obsidian)
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(gold, lineWidth: 1))
                .cornerRadius(16)
        }
        .padding(14)
        .background(cardBg)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(gold.opacity(0.6), lineWidth: 1))
        .cornerRadius(14)
    }

    private var modeCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Button(action: { vpn.usePcHotspot = true }) {
                    Text("📡 PC Hotspot (Free)")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(vpn.usePcHotspot ? obsidian : .white)
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(vpn.usePcHotspot ? gold : obsidian)
                        .cornerRadius(8)
                }
                Button(action: { vpn.usePcHotspot = false }) {
                    Text("🔒 iOS VPN (Dev)")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(!vpn.usePcHotspot ? obsidian : .white)
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(!vpn.usePcHotspot ? gold : obsidian)
                        .cornerRadius(8)
                }
            }
            if vpn.usePcHotspot {
                HStack(spacing: 8) {
                    Text("IP PC:")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(goldLight)
                    TextField("192.168.137.1:8787", text: $vpn.pcAddress)
                        .font(.system(size: 13))
                        .foregroundColor(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(obsidian)
                        .overlay(RoundedRectangle(cornerRadius: 8).stroke(borderSlate, lineWidth: 1))
                        .cornerRadius(8)
                        .autocapitalization(.none)
                        .disableAutocorrection(true)
                }
            }
        }
        .padding(12)
        .background(cardBg)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(borderSlate, lineWidth: 1))
        .cornerRadius(12)
    }

    private var actionRow: some View {
        HStack(spacing: 10) {
            Button(action: { vpn.toggleScan() }) {
                Text(vpn.isConnected ? (vpn.usePcHotspot ? "⏹️ NGẮT PC" : "⏹️ DỪNG QUÉT") : (vpn.usePcHotspot ? "▶️ KẾT NỐI PC" : "▶️ BẮT ĐẦU QUÉT"))
                    .font(.system(size: 15, weight: .bold))
                    .foregroundColor(vpn.isConnected ? .white : obsidian)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(vpn.isConnected ? Color.red.opacity(0.85) : gold)
                    .cornerRadius(12)
            }

            Button(action: { compactMode = true }) {
                Text("🪟 Gọn")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(goldLight)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 48)
                    .background(cardBg)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(gold, lineWidth: 1))
                    .cornerRadius(12)
            }

            Button(action: {
                if pip.isPiPActive {
                    pip.stopPiP()
                } else {
                    pip.startPiP { self.buildPiPContent() }
                }
            }) {
                Text(pip.isPiPActive ? "📺 Tắt PiP" : "📺 PiP")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(goldLight)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 48)
                    .background(cardBg)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(gold, lineWidth: 1))
                    .cornerRadius(12)
            }
        }
    }

    private var tabBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(0..<tabs.count, id: \.self) { idx in
                    Button(action: { activeTab = idx }) {
                        Text(tabs[idx])
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(activeTab == idx ? obsidian : Color.white.opacity(0.85))
                            .padding(.horizontal, 11)
                            .padding(.vertical, 8)
                            .background(activeTab == idx ? gold : cardBg)
                            .overlay(RoundedRectangle(cornerRadius: 8).stroke(borderSlate, lineWidth: activeTab == idx ? 0 : 1))
                            .cornerRadius(8)
                    }
                }
            }
        }
    }

    private var activeTabCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            switch activeTab {
            case 0: dpsTabView
            case 1: farmTabView
            case 2: gatherTabView
            case 3: flipTabView
            case 4: mapTabView
            default: checkTabView
            }

            quickCheckBanner

            HStack(spacing: 8) {
                if activeTab == 0 {
                    Button(action: copyPartyDpsReport) {
                        Text(copiedDpsFeedback ? "✅ Đã sao chép!" : "📋 Sao chép DPS")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity, minHeight: 36)
                            .background(copiedDpsFeedback ? Color.green.opacity(0.85) : Color(red: 0.059, green: 0.463, blue: 0.431))
                            .cornerRadius(9)
                    }
                } else if activeTab == 5 {
                    let botOn = vpn.snapshot.checkBotEnabled ?? false
                    Button(action: { vpn.sendCommand("TOGGLE_CHECK_BOT") }) {
                        Text(botOn ? "🤖 Bot: ON" : "🤖 Bot: OFF")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity, minHeight: 36)
                            .background(botOn ? Color(red: 0.082, green: 0.502, blue: 0.239) : Color(red: 0.2, green: 0.255, blue: 0.333))
                            .cornerRadius(9)
                    }
                }
                Button(action: {
                    vpn.sendCommand(activeTab == 4 ? "CLEAR_MAP" : "RESET_SESSION")
                }) {
                    Text("Rest")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(obsidian)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(gold)
                        .cornerRadius(9)
                }
            }
            .padding(.top, 4)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(cardBg)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderSlate, lineWidth: 1))
        .cornerRadius(14)
    }

    private var farmTabView: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let cur = vpn.snapshot.currentFarmRun {
                let sec = max(1, (cur.exitedAtMs - cur.enteredAtMs) / 1000)
                VStack(alignment: .leading, spacing: 3) {
                    Text("🏰 CHUYẾN ĐANG FARM:")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(gold)
                    Text("📍 \(cur.clusterName) (\(cur.zoneType)) · ⏱️ \(sec / 60)m\(sec % 60)s")
                        .font(.system(size: 12.5, weight: .semibold)).foregroundColor(.white)
                    Text("⭐ +\(fmt(cur.fame)) Fame · 💰 +\(fmt(cur.silver)) · 📦 \(cur.chestCount) · 🎒 \(cur.lootCount)")
                        .font(.system(size: 12)).foregroundColor(goldLight)
                }
                .padding(8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(obsidian.opacity(0.75))
                .cornerRadius(8)
            }
            let runs = Array((vpn.snapshot.farmRunHistory ?? []).prefix(3))
            if !runs.isEmpty {
                VStack(alignment: .leading, spacing: 3) {
                    Text("📜 Chuyến gần đây (\(vpn.snapshot.farmRunHistory?.count ?? 0)):")
                        .font(.system(size: 12, weight: .bold)).foregroundColor(gold)
                    ForEach(runs) { r in
                        let sec = max(1, (r.exitedAtMs - r.enteredAtMs) / 1000)
                        Text("• [\(r.timeText)] \(r.clusterName) (\(sec / 60)m\(sec % 60)s): ⭐\(fmt(r.fame)) · 💰\(fmt(r.silver)) · 📦\(r.chestCount)")
                            .font(.system(size: 11.8)).foregroundColor(.white.opacity(0.9))
                    }
                }
            }
            Divider().background(borderSlate)
            chestTabView
            Divider().background(borderSlate)
            fameTabView
            Divider().background(borderSlate)
            lootTabView
        }
    }

    @ViewBuilder
    private var quickCheckBanner: some View {
        if let qa = vpn.snapshot.quickCheckAlert {
            let allyGuild: String = {
                if !qa.allianceName.isEmpty && !qa.guildName.isEmpty { return "[\(qa.allianceName)] | \(qa.guildName)" }
                if !qa.guildName.isEmpty { return qa.guildName }
                if !qa.allianceName.isEmpty { return "[\(qa.allianceName)]" }
                return "No Guild"
            }()
            let ip = qa.itemPower > 0 ? "\(fmt(Int64(qa.itemPower))) IP" : "-- IP"
            let est = qa.estValue > 0 ? " · 💰 \(fmt(qa.estValue))" : ""
            let mapDir = qa.direction.isEmpty ? qa.zoneName : "\(qa.zoneName) | \(qa.direction)"
            VStack(alignment: .leading, spacing: 4) {
                Text("Inspect : \(qa.playerName) · \(allyGuild) · \(ip)\(est)")
                    .font(.system(size: 11.2, weight: .bold))
                    .foregroundColor(Color(red: 0.996, green: 0.941, blue: 0.541))
                if !qa.equipmentUniqueNames.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 4) {
                            ForEach(Array(qa.equipmentUniqueNames.enumerated()), id: \.offset) { _, uid in
                                if let url = ItemRepository.iconURL(for: uid) {
                                    AsyncImage(url: url) { img in
                                        img.resizable().scaledToFit()
                                    } placeholder: {
                                        RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                                    }
                                    .frame(width: 24, height: 24)
                                }
                            }
                        }
                    }
                }
                Text("📍 \(mapDir)")
                    .font(.system(size: 10.8, weight: .semibold))
                    .foregroundColor(Color(red: 0.992, green: 0.902, blue: 0.541))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(8)
            .background(Color(red: 0.486, green: 0.176, blue: 0.071))
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(red: 0.961, green: 0.620, blue: 0.043), lineWidth: 1))
            .cornerRadius(8)
        }
    }

    private func formatShortAge(_ ms: Int64) -> String {
        guard ms > 0 else { return "--" }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let m = max(0, (nowMs - ms) / 60_000)
        if m < 60 { return "\(m)p" }
        if m < 48 * 60 { return "\(m / 60)h" }
        return "\(m / (24 * 60))d"
    }

    private func fetchFlip() {
        guard flipBuyCity != flipSellCity else {
            flipStatus = "⚠️ Chọn 2 thành phố khác nhau!"
            return
        }
        guard !flipLoading else { return }
        flipLoading = true
        flipStatus = "⏳ Đang quét \(flipBuyCity) → \(flipSellCity)..."
        let bEnc = flipBuyCity.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? flipBuyCity
        let sEnc = flipSellCity.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? flipSellCity
        let sort = flipSortNewest ? "newest" : "profit_desc"
        guard let url = URL(string: "https://joy-6apy.onrender.com/api/albion-flip?buyCity=\(bEnc)&sellCity=\(sEnc)&sort=\(sort)") else {
            flipLoading = false
            return
        }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.setValue("0634278", forHTTPHeaderField: "x-api-key")
        URLSession.shared.dataTask(with: req) { data, resp, err in
            DispatchQueue.main.async {
                flipLoading = false
                if let err = err {
                    flipStatus = "⚠️ Lỗi mạng: \(err.localizedDescription)"
                    return
                }
                let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                guard (200...299).contains(code), let data = data,
                      let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let arr = obj["items"] as? [[String: Any]] else {
                    flipStatus = "⚠️ Lỗi HTTP \(code)"
                    return
                }
                flipItems = arr.prefix(30).compactMap { it in
                    let id = (it["itemId"] as? String) ?? ""
                    guard !id.isEmpty else { return nil }
                    return FlipResultItem(
                        id: id,
                        label: (it["label"] as? String) ?? id,
                        buyCity: (it["buyCity"] as? String) ?? flipBuyCity,
                        sellCity: (it["sellCity"] as? String) ?? flipSellCity,
                        buySellPrice: (it["buySellPrice"] as? NSNumber)?.int64Value ?? 0,
                        buyBuyPrice: (it["buyBuyPrice"] as? NSNumber)?.int64Value ?? 0,
                        sellBuyPrice: (it["sellBuyPrice"] as? NSNumber)?.int64Value ?? 0,
                        sellSellPrice: (it["sellSellPrice"] as? NSNumber)?.int64Value ?? 0,
                        profit: (it["profit"] as? NSNumber)?.int64Value ?? 0,
                        roi: (it["roi"] as? NSNumber)?.doubleValue ?? 0,
                        buySource: ((it["buySource"] as? String) == "tnc_live") ? "JS" : "AODP",
                        sellSource: ((it["sellSource"] as? String) == "tnc_live") ? "JS" : "AODP",
                        buyDateMs: (it["buyDateMs"] as? NSNumber)?.int64Value ?? 0,
                        sellDateMs: (it["sellDateMs"] as? NSNumber)?.int64Value ?? 0
                    )
                }
                flipStatus = "✅ \(flipItems.count) món: \(flipBuyCity) → \(flipSellCity)"
            }
        }.resume()
    }

    private var flipTabView: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Menu {
                    ForEach(flipBuyCities, id: \.self) { c in
                        Button(c) { flipBuyCity = c }
                    }
                } label: {
                    Text("🛒 Mua: \(flipBuyCity) ▾")
                        .font(.system(size: 11.5, weight: .bold))
                        .foregroundColor(.white)
                        .frame(maxWidth: .infinity, minHeight: 32)
                        .background(obsidian)
                        .cornerRadius(7)
                }
                Menu {
                    ForEach(flipSellCities, id: \.self) { c in
                        Button(c) { flipSellCity = c }
                    }
                } label: {
                    Text("💰 Bán: \(flipSellCity) ▾")
                        .font(.system(size: 11.5, weight: .bold))
                        .foregroundColor(.white)
                        .frame(maxWidth: .infinity, minHeight: 32)
                        .background(obsidian)
                        .cornerRadius(7)
                }
            }
            HStack(spacing: 6) {
                Button(action: {
                    flipSortNewest.toggle()
                    if !flipItems.isEmpty { fetchFlip() }
                }) {
                    Text(flipSortNewest ? "⏱️ Mới update" : "💰 Giá cao → thấp")
                        .font(.system(size: 11.5, weight: .bold))
                        .foregroundColor(goldLight)
                        .frame(maxWidth: .infinity, minHeight: 32)
                        .background(obsidian)
                        .cornerRadius(7)
                }
                Button(action: fetchFlip) {
                    Text("🔍 Quét Flip")
                        .font(.system(size: 11.8, weight: .bold))
                        .foregroundColor(obsidian)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 32)
                        .background(gold)
                        .cornerRadius(7)
                }
            }
            Text(flipStatus)
                .font(.system(size: 11.5))
                .foregroundColor(.gray)

            ForEach(flipItems) { it in
                HStack(spacing: 8) {
                    if let url = ItemRepository.iconURL(for: it.id) {
                        AsyncImage(url: url) { img in
                            img.resizable().scaledToFit()
                        } placeholder: {
                            RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                        }
                        .frame(width: 28, height: 28)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(it.label)
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(goldLight)
                            .lineLimit(1)
                        Text("🛒 \(it.buyCity): Bán \(fmt(it.buySellPrice))\(it.buyBuyPrice > 0 ? " | Mua \(fmt(it.buyBuyPrice))" : "") (\(it.buySource) \(formatShortAge(it.buyDateMs)))")
                            .font(.system(size: 10.8))
                            .foregroundColor(.white.opacity(0.85))
                        Text("💰 \(it.sellCity): Mua \(it.sellBuyPrice > 0 ? fmt(it.sellBuyPrice) : "--")\(it.sellSellPrice > 0 ? " | Bán \(fmt(it.sellSellPrice))" : "") (\(it.sellSource) \(formatShortAge(it.sellDateMs)))")
                            .font(.system(size: 10.8))
                            .foregroundColor(.white.opacity(0.85))
                        let sign = it.profit >= 0 ? "+" : ""
                        Text("Lãi: \(sign)\(fmt(it.profit)) (\(sign)\(String(format: "%.1f", it.roi))%)")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(it.profit >= 0 ? Color.green : Color.red)
                    }
                }
                .padding(7)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(obsidian.opacity(0.75))
                .cornerRadius(8)
            }
        }
    }

    private var marketTabView: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("🏙️ Thành phố: \(vpn.snapshot.currentCity)")
            Text("📡 Gói UDP: \(fmt(vpn.snapshot.packetsScanned))")
            Text("💎 Giá bắt được: \(fmt(vpn.snapshot.pricesCaptured))")
            Text("☁️ Đã gửi Bot: \(fmt(vpn.snapshot.pricesUploaded)) · \(vpn.snapshot.lastSyncText)")
        }
        .font(.system(size: 13.5))
        .foregroundColor(.white)
    }

    private var gatherTabView: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("⛏️ Đã thu hoạch: \(fmt(vpn.snapshot.gatherCount))")
            Text("⭐ Fame Gather: \(fmt(vpn.snapshot.gatherFame))")
            Text("💵 Profit Gather: \(fmt(vpn.snapshot.gatherProfit)) Silver")
            Text("📈 Profit / giờ: \(fmt(vpn.snapshot.gatherProfitPerHour)) Silver/h")

            if !vpn.snapshot.topGathered.isEmpty {
                Divider().background(borderSlate)
                ForEach(vpn.snapshot.topGathered) { item in
                    itemRow(uniqueName: item.uniqueName, title: "\(item.displayName) ×\(fmt(item.quantity))", trailing: item.estimatedValue > 0 ? "~\(fmt(item.estimatedValue))" : nil)
                }
            }
        }
        .font(.system(size: 13.5))
        .foregroundColor(.white)
    }

    private var lootTabView: some View {
        let allLoot = vpn.snapshot.selfLoot + vpn.snapshot.otherLoot
        var groupedOrder = [String]()
        var groupedMap = [String: [LootEntrySnapshot]]()
        for item in allLoot {
            let looter = item.looter.isEmpty ? "Tôi" : item.looter
            if groupedMap[looter] == nil { groupedOrder.append(looter) }
            groupedMap[looter, default: []].append(item)
        }
        let totalQty = allLoot.reduce(0) { $0 + $1.quantity }
        return VStack(alignment: .leading, spacing: 8) {
            if allLoot.isEmpty {
                Text("🎒 Chưa ghi nhận lượt loot nào trong phiên.")
                    .font(.system(size: 13))
                    .foregroundColor(.gray)
            } else {
                Text("🎒 Loot (Tổng: \(fmt(Int64(totalQty))) món):")
                    .font(.system(size: 12.5, weight: .bold))
                    .foregroundColor(gold)
                ForEach(groupedOrder, id: \.self) { looter in
                    let entries = groupedMap[looter] ?? []
                    let looterTotal = entries.reduce(0) { $0 + $1.quantity }
                    var itemOrder = [String]()
                    var itemTotals = [String: Int]()
                    let _ = entries.forEach { e in
                        let k = e.uniqueName.isEmpty ? e.itemName : e.uniqueName
                        if itemTotals[k] == nil { itemOrder.append(k) }
                        itemTotals[k, default: 0] += e.quantity
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(looter) (Tổng: \(fmt(Int64(looterTotal))) món):")
                            .font(.system(size: 12.2, weight: .bold))
                            .foregroundColor(goldLight)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(itemOrder, id: \.self) { uid in
                                    VStack(spacing: 2) {
                                        if let url = ItemRepository.iconURL(for: uid) {
                                            AsyncImage(url: url) { img in
                                                img.resizable().scaledToFit()
                                            } placeholder: {
                                                RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                                            }
                                            .frame(width: 28, height: 28)
                                        }
                                        Text("x\(itemTotals[uid] ?? 1)")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundColor(Color(red: 0.29, green: 0.87, blue: 0.50))
                                    }
                                }
                            }
                        }
                    }
                    .padding(8)
                    .background(obsidian.opacity(0.75))
                    .cornerRadius(8)
                }
            }
        }
    }

    private var chestTabView: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("📦 TỔNG PHẨM CHẤT RƯƠNG:")
                .font(.system(size: 12.5, weight: .bold))
                .foregroundColor(gold)
            Text("🟢 Green: \(vpn.snapshot.chestGreen) · 🔵 Blue: \(vpn.snapshot.chestBlue) · 🟣 Purple: \(vpn.snapshot.chestPurple) · 🟡 Gold: \(vpn.snapshot.chestGold)")
                .font(.system(size: 13))
                .foregroundColor(.white)
            let totalChestProf = vpn.snapshot.chestLog.filter { $0.quality != "PENDING" }.reduce(Int64(0)) { $0 + ($1.estimatedProfit ?? 0) }
            if totalChestProf > 0 {
                Text("💰 Tổng Profit Rương: ~\(fmt(totalChestProf)) Silver")
                    .font(.system(size: 12.5, weight: .bold))
                    .foregroundColor(goldLight)
            }

            if let latest = vpn.snapshot.chestLog.first {
                Divider().background(borderSlate)
                Text("✨ RƯƠNG GẦN NHẤT:")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(goldLight)
                Text("Loại: \(latest.chestColor) (\(latest.chestType))")
                Text("Phẩm chất: \(latest.qualityLabel)")
                if latest.quality != "PENDING", let prof = latest.estimatedProfit, prof > 0 {
                    Text("💰 Profit rương: ~\(fmt(prof)) Silver")
                        .foregroundColor(goldLight)
                }
                Text("⏱️ [\(latest.timeText)]").font(.caption).foregroundColor(.gray)

                if vpn.snapshot.chestLog.count > 1 {
                    Divider().background(borderSlate)
                    Text("📋 Lịch sử rương (\(vpn.snapshot.chestLog.count)):")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(gold)
                    ForEach(vpn.snapshot.chestLog) { c in
                        let profTag = (c.quality != "PENDING" && (c.estimatedProfit ?? 0) > 0) ? " · 💰~\(fmt(c.estimatedProfit ?? 0))" : ""
                        Text("• [\(c.timeText)] \(c.chestColor) (\(c.chestType)) → \(c.qualityLabel)\(profTag)")
                            .font(.system(size: 12))
                    }
                }
            } else {
                Text("👉 Khi gặp rương trong Dungeon/Open World, tool sẽ hiện Loại rương, Phẩm chất và Tổng Profit rương.")
                    .font(.system(size: 12.5))
                    .foregroundColor(.gray)
            }
        }
        .font(.system(size: 13))
        .foregroundColor(.white)
    }

    private var fameTabView: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("🔴 Fame Đỏ (Combat): \(fmt(vpn.snapshot.redFame))")
            Text("🟡 Fame Vàng (Credit): \(fmt(vpn.snapshot.yellowFame))")
            Text("⚡ Fame / giờ: \(fmt(vpn.snapshot.famePerHour))")
            Text("💰 Silver nhặt: \(fmt(vpn.snapshot.silverGained))")
            Text("📈 Silver / giờ: \(fmt(vpn.snapshot.silverPerHour))")
            Text("⏱️ Phiên: \(vpn.snapshot.elapsedMinutes) phút")
        }
        .font(.system(size: 13.5))
        .foregroundColor(.white)
    }

    private var dpsTabView: some View {
        VStack(alignment: .leading, spacing: 6) {
            if vpn.snapshot.partyDps.isEmpty && vpn.snapshot.otherDps.isEmpty {
                Text("⚔️ Chưa có dữ liệu Dame / Heal của người chơi trong map.")
                    .font(.system(size: 13))
                    .foregroundColor(.gray)
            } else {
                if !vpn.snapshot.partyDps.isEmpty {
                    HStack {
                        Text("👥 Party của tôi:")
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundColor(gold)
                        Spacer()
                        Button(action: copyPartyDpsReport) {
                            Text(copiedDpsFeedback ? "✅ Đã sao chép!" : "📋 Sao chép DPS")
                                .font(.system(size: 11.5, weight: .bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(copiedDpsFeedback ? Color.green.opacity(0.8) : Color(red: 0.059, green: 0.463, blue: 0.431))
                                .cornerRadius(8)
                        }
                    }
                    ForEach(Array(vpn.snapshot.partyDps.enumerated()), id: \.element.id) { idx, m in
                        Text("\(idx + 1). \(m.name): ⚔️\(fmt(m.damage)) (\(fmt(m.dps))/s · \(m.pct)%)\(m.healing > 0 ? " | 💚\(fmt(m.healing))" : "")")
                            .font(.system(size: 12.5)).foregroundColor(.white)
                    }
                }
                if !vpn.snapshot.otherDps.isEmpty {
                    Text("👤 Ngoài Party:").font(.system(size: 12.5, weight: .bold)).foregroundColor(gold).padding(.top, 4)
                    ForEach(Array(vpn.snapshot.otherDps.enumerated()), id: \.element.id) { idx, m in
                        Text("\(idx + 1). \(m.name): ⚔️\(fmt(m.damage)) (\(fmt(m.dps))/s · \(m.pct)%)\(m.healing > 0 ? " | 💚\(fmt(m.healing))" : "")")
                            .font(.system(size: 12.5)).foregroundColor(.white)
                    }
                }
            }
        }
    }

    private func copyPartyDpsReport() {
        let party = vpn.snapshot.partyDps
        let list = !party.isEmpty ? party : vpn.snapshot.otherDps
        guard !list.isEmpty else { return }
        let totalDmg = max(1, list.reduce(Int64(0)) { $0 + $1.damage })
        let totalDps = list.reduce(Int64(0)) { $0 + $1.dps }
        let totalHeal = list.reduce(Int64(0)) { $0 + $1.healing }
        let combatSec = max(1, vpn.snapshot.combatSeconds ?? 1)
        let timeText = String(format: "%02d:%02d", combatSec / 60, combatSec % 60)
        let header = !party.isEmpty ? "DPS PARTY" : "DPS METER"
        var lines = [header, "Time: \(timeText)"]
        for m in list {
            let role = m.role ?? "DPS"
            let pct = Int((m.damage * 100) / totalDmg)
            let healTag = m.healing > 0 ? " | Heal: \(fmt(m.healing)) (\(fmt(m.hps))/s)" : ""
            lines.append("\(m.name): \(role) - \(fmt(m.damage)) (\(fmt(m.dps))/s | \(pct)%)\(healTag)")
        }
        let healSum = totalHeal > 0 ? " | Heal Total: \(fmt(totalHeal))" : ""
        lines.append("Dame Total: \(fmt(list.reduce(Int64(0)) { $0 + $1.damage })) (\(fmt(totalDps))/s)\(healSum)")
        UIPasteboard.general.string = lines.joined(separator: "\n")
        copiedDpsFeedback = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) {
            copiedDpsFeedback = false
        }
    }

    private var mapTabView: some View {
        Text(vpn.snapshot.mapSummaryText)
            .font(.system(size: 12.8))
            .foregroundColor(.white)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var checkTabView: some View {
        let roster = vpn.snapshot.partyRoster ?? []
        let checks = vpn.snapshot.checkLog ?? []
        return VStack(alignment: .leading, spacing: 8) {
            if !roster.isEmpty {
                Text("👥 Party (\(roster.count)):")
                    .font(.system(size: 12.5, weight: .bold))
                    .foregroundColor(Color(red: 0.576, green: 0.773, blue: 0.992))
                ForEach(roster) { p in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("👤 \(p.name) · \(p.roleLabel)")
                                .font(.system(size: 12.2, weight: .semibold))
                                .foregroundColor(.white)
                                .lineLimit(1)
                            Spacer()
                            Text(p.itemPower > 0 ? "⚡ \(fmt(Int64(p.itemPower))) IP" : "⚡ -- IP")
                                .font(.system(size: 11.8, weight: .bold))
                                .foregroundColor(goldLight)
                        }
                        if let eq = p.equipmentUniqueNames, !eq.isEmpty {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 4) {
                                    ForEach(Array(eq.enumerated()), id: \.offset) { _, uid in
                                        if let url = ItemRepository.iconURL(for: uid) {
                                            AsyncImage(url: url) { img in
                                                img.resizable().scaledToFit()
                                            } placeholder: {
                                                RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                                            }
                                            .frame(width: 24, height: 24)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 5)
                    .background(obsidian.opacity(0.75))
                    .cornerRadius(7)
                }
            }
            if checks.isEmpty && roster.isEmpty {
                Text("🔍 Chưa có Party hoặc lịch sử Inspect.\n👉 Vào Party để xem Role/IP hoặc bấm Inspect (Y) vào người chơi để kiểm tra trang bị.")
                    .font(.system(size: 12.8))
                    .foregroundColor(.gray)
            } else if !checks.isEmpty {
                Text("🔍 Lịch sử Inspect (\(checks.count)):")
                    .font(.system(size: 12.5, weight: .bold))
                    .foregroundColor(gold)
                ForEach(checks) { c in
                    VStack(alignment: .leading, spacing: 5) {
                        let ally = c.allianceName.isEmpty ? "" : "[\(c.allianceName)] "
                        let guild = c.guildName.isEmpty ? "Không Guild" : "\(ally)\(c.guildName)"
                        let ip = c.itemPower > 0 ? "\(fmt(Int64(c.itemPower))) IP" : "-- IP"
                        let gVal = (c.estimatedGearValue ?? 0) > 0 ? " · 💰 Est: \(fmt(c.estimatedGearValue ?? 0))" : ""
                        Text("👤 \(c.playerName)  ·  🛡️ \(guild)")
                            .font(.system(size: 12.8, weight: .bold))
                            .foregroundColor(goldLight)
                            .lineLimit(1)
                        Text("⚡ \(ip)\(gVal)")
                            .font(.system(size: 11.8, weight: .semibold))
                            .foregroundColor(.white.opacity(0.9))
                            .lineLimit(1)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 5) {
                                ForEach(Array(c.equipmentUniqueNames.enumerated()), id: \.offset) { _, uid in
                                    if let url = ItemRepository.iconURL(for: uid) {
                                        AsyncImage(url: url) { img in
                                            img.resizable().scaledToFit()
                                        } placeholder: {
                                            RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                                        }
                                        .frame(width: 30, height: 30)
                                    }
                                }
                            }
                        }
                    }
                    .padding(8)
                    .background(obsidian.opacity(0.75))
                    .cornerRadius(8)
                }
            }
        }
    }

    private func groupSpellsBySlot(_ rawSpells: [String]) -> [(tag: String, spells: [String])] {
        var result = [(tag: String, spells: [String])]()
        for raw in rawSpells {
            let parts = raw.split(separator: "|", maxSplits: 1).map(String.init)
            let tag = parts.count == 2 ? parts[0] : "⚡"
            let uid = parts.count == 2 ? parts[1] : raw
            if let lastIdx = result.indices.last, result[lastIdx].tag == tag {
                result[lastIdx].spells.append(uid)
            } else {
                result.append((tag: tag, spells: [uid]))
            }
        }
        return result
    }

    private func itemRow(uniqueName: String, title: String, trailing: String?) -> some View {
        HStack(spacing: 8) {
            if let url = ItemRepository.iconURL(for: uniqueName) {
                AsyncImage(url: url) { img in
                    img.resizable().scaledToFit()
                } placeholder: {
                    RoundedRectangle(cornerRadius: 4).fill(Color.gray.opacity(0.25))
                }
                .frame(width: 26, height: 26)
            }
            Text(title)
                .font(.system(size: 12.5))
                .foregroundColor(.white)
                .lineLimit(1)
            Spacer()
            if let t = trailing {
                Text(t)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(goldLight)
            }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .background(obsidian.opacity(0.75))
        .cornerRadius(8)
    }

    private var dailyHistoryCard: some View {
        let days = vpn.dailyHistory
        let totalCount = days.count
        let clampedIdx = min(selectedDayIndex, totalCount)
        let rec: DailyRecordSnapshot? = totalCount == 0 ? nil : (clampedIdx == totalCount ? vpn.totals30Days : days[clampedIdx])
        let headerText: String = {
            if totalCount == 0 { return "📅 LỊCH SỬ NGÀY (0/30)" }
            if clampedIdx == totalCount { return "📅 TỔNG \(totalCount) NGÀY (TỐI ĐA 30)" }
            return "📅 NGÀY \(days[clampedIdx].date)\(clampedIdx == 0 ? " · Hôm nay" : "") (\(totalCount)/30)"
        }()

        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(headerText)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(gold)
                Spacer()
                Button("◀") { if selectedDayIndex < totalCount { selectedDayIndex += 1 } }
                    .padding(.horizontal, 8).padding(.vertical, 4).background(obsidian).cornerRadius(6)
                Button("▶") { if selectedDayIndex > 0 { selectedDayIndex -= 1 } }
                    .padding(.horizontal, 8).padding(.vertical, 4).background(obsidian).cornerRadius(6)
            }
            if let r = rec {
                Text("⛏️ Đã thu hoạch: \(fmt(r.gatherCount)) · Fame Gather: \(fmt(r.gatherFame))")
                Text("💵 Profit Gather: \(fmt(r.gatherProfit)) Silver")
                Text("🔴 Fame Đỏ: \(fmt(r.redFame)) · 🟡 Fame Vàng: \(fmt(r.yellowFame))")
                Text("💰 Silver: \(fmt(r.silverGained)) · 🎒 Loot: \(fmt(r.lootCount)) món")
            } else {
                Text("Chưa có dữ liệu lưu theo ngày.").foregroundColor(.gray)
            }
        }
        .font(.system(size: 12.5))
        .foregroundColor(.white)
        .padding(14)
        .background(cardBg)
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderSlate, lineWidth: 1))
        .cornerRadius(14)
    }

    private var logCard: some View {
        Text(vpn.snapshot.lastLog)
            .font(.system(size: 12))
            .foregroundColor(Color(red: 0.22, green: 0.74, blue: 0.97))
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(cardBg)
            .cornerRadius(12)
    }

    private func buildPiPContent() -> (String, [String], Int) {
        let base = buildPiPBaseContent()
        guard let qa = vpn.snapshot.quickCheckAlert else { return base }
        let allyGuild: String = {
            if !qa.allianceName.isEmpty && !qa.guildName.isEmpty { return "[\(qa.allianceName)] | \(qa.guildName)" }
            if !qa.guildName.isEmpty { return qa.guildName }
            if !qa.allianceName.isEmpty { return "[\(qa.allianceName)]" }
            return "No Guild"
        }()
        let ip = qa.itemPower > 0 ? "\(fmt(Int64(qa.itemPower))) IP" : "-- IP"
        let est = qa.estValue > 0 ? " · 💰 \(fmt(qa.estValue))" : ""
        let mapDir = qa.direction.isEmpty ? qa.zoneName : "\(qa.zoneName) | \(qa.direction)"
        var merged = Array(base.1.prefix(4))
        merged.append("🔍 Inspect : \(qa.playerName) · \(allyGuild) · \(ip)\(est)")
        if !qa.equipmentUniqueNames.isEmpty {
            merged.append("@@ICONS@@" + qa.equipmentUniqueNames.joined(separator: ","))
        }
        merged.append("📍 \(mapDir)")
        return (base.0, merged, base.2)
    }

    private func buildPiPBaseContent() -> (String, [String], Int) {
        let s = vpn.snapshot
        let statusDot = vpn.isConnected ? "🟢" : "🔴"
        let hdrCity = "\(statusDot) \(s.currentCity) · ☁️ \(fmt(s.pricesUploaded))"
        switch activeTab {
        case 0:
            var lines = [String]()
            if !s.partyDps.isEmpty {
                lines.append("👥 Party của tôi:")
                for (i, m) in s.partyDps.prefix(6).enumerated() {
                    let heal = m.healing > 0 ? " | 💚\(fmt(m.healing))" : ""
                    lines.append("\(i + 1). \(m.name): ⚔️\(fmt(m.damage)) (\(fmt(m.dps))/s · \(m.pct)%)\(heal)")
                }
            }
            if !s.otherDps.isEmpty {
                if !lines.isEmpty { lines.append("") }
                lines.append("👤 Ngoài Party (trong map):")
                for (i, m) in s.otherDps.prefix(5).enumerated() {
                    let heal = m.healing > 0 ? " | 💚\(fmt(m.healing))" : ""
                    lines.append("\(i + 1). \(m.name): ⚔️\(fmt(m.damage)) (\(fmt(m.dps))/s · \(m.pct)%)\(heal)")
                }
            }
            if lines.isEmpty { lines.append("⚔️ Chưa có dữ liệu Dame / Heal của người chơi trong map.") }
            return ("\(hdrCity) · DPS", lines, 0)
        case 1:
            var lines = [String]()
            if let cur = s.currentFarmRun {
                let sec = max(1, (cur.exitedAtMs - cur.enteredAtMs) / 1000)
                lines.append("🏰 Đang farm: \(cur.clusterName) (\(cur.zoneType)) · \(sec / 60)m\(sec % 60)s")
                lines.append("   ⭐+\(fmt(cur.fame)) · 💰+\(fmt(cur.silver)) · 📦\(cur.chestCount) · 🎒\(cur.lootCount)")
            }
            if let runs = s.farmRunHistory, !runs.isEmpty {
                lines.append("📜 Chuyến gần đây (\(runs.count)):")
                for r in runs.prefix(2) {
                    let sec = max(1, (r.exitedAtMs - r.enteredAtMs) / 1000)
                    lines.append("• \(r.clusterName) (\(sec / 60)m\(sec % 60)s): ⭐\(fmt(r.fame)) · 💰\(fmt(r.silver)) · 📦\(r.chestCount)")
                }
            }
            let totalChestProf = s.chestLog.filter { $0.quality != "PENDING" }.reduce(Int64(0)) { $0 + ($1.estimatedProfit ?? 0) }
            let totalChestStr = totalChestProf > 0 ? " · 💰~\(fmt(totalChestProf))" : ""
            lines.append("📦 Chest: 🟢\(s.chestGreen) 🔵\(s.chestBlue) 🟣\(s.chestPurple) 🟡\(s.chestGold)\(totalChestStr)")
            if let latest = s.chestLog.first {
                let prof = (latest.quality != "PENDING" && (latest.estimatedProfit ?? 0) > 0) ? " · 💰~\(fmt(latest.estimatedProfit ?? 0))" : ""
                lines.append("✨ Mới nhất: \(latest.chestColor) → \(latest.qualityLabel)\(prof)")
            }
            lines.append("🔴 Fame: \(fmt(s.redFame)) · 🟡 \(fmt(s.yellowFame)) (⚡\(fmt(s.famePerHour))/h)")
            lines.append("💰 Silver: \(fmt(s.silverGained)) (📈\(fmt(s.silverPerHour))/h) · 🎒 \(s.selfLoot.count) loot")
            return ("\(hdrCity) · FARM", lines, 1)
        case 2:
            var lines = [
                "⛏️ Đã thu hoạch: \(fmt(s.gatherCount))",
                "⭐ Fame Gather: \(fmt(s.gatherFame))",
                "💵 Profit Gather: \(fmt(s.gatherProfit)) Silver",
                "📈 Profit / giờ: \(fmt(s.gatherProfitPerHour)) Silver/h"
            ]
            if !s.topGathered.isEmpty {
                lines.append("")
                for it in s.topGathered.prefix(8) {
                    let val = it.estimatedValue > 0 ? " (~\(fmt(it.estimatedValue)))" : ""
                    lines.append("• \(it.displayName) ×\(fmt(it.quantity))\(val)")
                }
            }
            return ("\(hdrCity) · GATHER", lines, 2)
        case 3:
            var lines = ["🛒 \(flipBuyCity) → 💰 \(flipSellCity) (\(flipSortNewest ? "Mới update" : "Giá cao → thấp"))"]
            if flipItems.isEmpty {
                lines.append("👉 Bấm 🔍 Quét Flip trong app để xem giá 2 thành phố.")
            } else {
                for it in flipItems.prefix(6) {
                    let sign = it.profit >= 0 ? "+" : ""
                    lines.append("• \(it.label): \(fmt(it.buySellPrice)) → \(it.sellBuyPrice > 0 ? fmt(it.sellBuyPrice) : fmt(it.sellSellPrice)) (\(sign)\(fmt(it.profit)))")
                }
            }
            return ("\(hdrCity) · FLIP", lines, 3)
        case 4:
            let mapLines = s.mapSummaryText.components(separatedBy: "\n")
            return ("\(hdrCity) · MAP", mapLines, 4)
        default:
            let roster = s.partyRoster ?? []
            let checks = s.checkLog ?? []
            var lines = [String]()
            if !roster.isEmpty {
                lines.append("👥 Party (\(roster.count)):")
                for p in roster.prefix(4) {
                    let ip = p.itemPower > 0 ? "\(fmt(Int64(p.itemPower))) IP" : "-- IP"
                    lines.append("• \(p.name) · \(p.roleLabel) · ⚡\(ip)")
                }
            }
            if checks.isEmpty && roster.isEmpty {
                lines.append("🔍 Chưa có Party hoặc lịch sử Inspect.")
                lines.append("👉 Bấm Inspect vào người chơi để lưu Tên - Guild - IP & icon gear.")
            } else if !checks.isEmpty {
                lines.append("🔍 Lịch sử Inspect (\(checks.count)):")
                for c in checks.prefix(4) {
                    let ally = c.allianceName.isEmpty ? "" : "[\(c.allianceName)] "
                    let guild = c.guildName.isEmpty ? "Không Guild" : "\(ally)\(c.guildName)"
                    let ip = c.itemPower > 0 ? "\(fmt(Int64(c.itemPower))) IP" : "-- IP"
                    let gVal = (c.estimatedGearValue ?? 0) > 0 ? " · 💰 Est: \(fmt(c.estimatedGearValue ?? 0))" : ""
                    lines.append("👤 \(c.playerName)  ·  🛡️ \(guild)")
                    lines.append("⚡ \(ip)\(gVal)")
                    if !c.equipmentUniqueNames.isEmpty {
                        lines.append("@@ICONS@@" + c.equipmentUniqueNames.joined(separator: ","))
                    }
                }
            }
            return ("\(hdrCity) · CHECK", lines, 5)
        }
    }
}
