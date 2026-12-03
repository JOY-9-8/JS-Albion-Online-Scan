import Foundation
import NetworkExtension
import Combine

final class VpnManager: ObservableObject {
    @Published var snapshot: LiveScanSnapshot = SharedStore.loadSnapshot()
    @Published var dailyHistory: [DailyRecordSnapshot] = DailyStatsRepository.shared.getAllDaysDescending()
    @Published var totals30Days: DailyRecordSnapshot = DailyStatsRepository.shared.get30DayTotals()
    @Published var vpnStatusText: String = "🔴 OFFLINE"
    @Published var isConnected: Bool = false
    @Published var errorMessage: String = ""

    @Published var usePcHotspot: Bool = true
    @Published var pcAddress: String = "192.168.137.1:8787"

    private let keyPcAddr = "js_albion_pc_hotspot_addr"
    private var manager: NETunnelProviderManager?
    private var pollTimer: Timer?
    private var pcPollingActive = false
    private var pcPollInFlight = false

    init() {
        DailyStatsRepository.shared.initSync()
        if let saved = UserDefaults.standard.string(forKey: keyPcAddr), !saved.isEmpty {
            pcAddress = saved
        }
        loadManager()
        startPolling()
    }

    deinit {
        pollTimer?.invalidate()
    }

    func savePcAddress() {
        let clean = pcAddress.trimmingCharacters(in: .whitespacesAndNewlines)
        if !clean.isEmpty {
            pcAddress = clean
            UserDefaults.standard.set(clean, forKey: keyPcAddr)
        }
    }

    func loadManager() {
        NETunnelProviderManager.loadAllFromPreferences { [weak self] managers, _ in
            DispatchQueue.main.async {
                if let existing = managers?.first {
                    self?.manager = existing
                    if self?.usePcHotspot == false {
                        self?.updateVpnStatus(existing.connection.status)
                    }
                }
            }
        }
    }

    func toggleScan() {
        errorMessage = ""
        if usePcHotspot {
            savePcAddress()
            pcPollingActive.toggle()
            if pcPollingActive {
                isConnected = true
                vpnStatusText = "🟡 ĐANG KẾT NỐI..."
                pollPcOnce()
            } else {
                isConnected = false
                vpnStatusText = "🔴 OFFLINE"
            }
            return
        }

        if isConnected {
            manager?.connection.stopVPNTunnel()
            return
        }
        let target = manager ?? NETunnelProviderManager()
        let proto = NETunnelProviderProtocol()
        proto.providerBundleIdentifier = "com.tnc.jsalbionscan.tunnel"
        proto.serverAddress = "JS Albion Online Scan"
        target.protocolConfiguration = proto
        target.localizedDescription = "JS Albion Online Scan"
        target.isEnabled = true

        target.saveToPreferences { [weak self] saveErr in
            if let saveErr = saveErr {
                DispatchQueue.main.async {
                    self?.errorMessage = "Không thể lưu VPN (cần chứng chỉ có Network Extension, hoặc chuyển sang chế độ PC Hotspot): \(saveErr.localizedDescription)"
                }
                return
            }
            target.loadFromPreferences { loadErr in
                if let loadErr = loadErr {
                    DispatchQueue.main.async {
                        self?.errorMessage = "Lỗi nạp VPN: \(loadErr.localizedDescription)"
                    }
                    return
                }
                do {
                    try target.connection.startVPNTunnel()
                    DispatchQueue.main.async {
                        self?.manager = target
                        self?.updateVpnStatus(target.connection.status)
                    }
                } catch {
                    DispatchQueue.main.async {
                        self?.errorMessage = "Không thể bật VPN: \(error.localizedDescription)"
                    }
                }
            }
        }
    }

    func sendCommand(_ command: String) {
        if usePcHotspot {
            let path: String
            if command == "CLEAR_MAP" { path = "/api/clear-map" }
            else if command == "TOGGLE_CHECK_BOT" { path = "/api/check-bot" }
            else { path = "/api/reset" }
            guard let url = pcUrl(path: path) else { return }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 3
            URLSession.shared.dataTask(with: req) { [weak self] _, _, _ in
                self?.pollPcOnce()
            }.resume()
            return
        }

        guard let session = manager?.connection as? NETunnelProviderSession else {
            if command == "RESET_SESSION" {
                SessionTracker.shared.resetSession()
            } else if command == "CLEAR_MAP" {
                MapRepository.shared.clearAvaLinks()
            } else if command == "TOGGLE_CHECK_BOT" {
                _ = SessionTracker.shared.toggleCheckBot()
            }
            refreshLocal()
            return
        }
        try? session.sendProviderMessage(Data(command.utf8)) { [weak self] _ in
            DispatchQueue.main.async { self?.refreshLocal() }
        }
    }

    private func pcUrl(path: String) -> URL? {
        var host = pcAddress.trimmingCharacters(in: .whitespacesAndNewlines)
        if !host.hasPrefix("http://") && !host.hasPrefix("https://") {
            host = "http://\(host)"
        }
        if host.hasSuffix("/") { host.removeLast() }
        return URL(string: "\(host)\(path)")
    }

    private func pollPcOnce() {
        guard pcPollingActive, !pcPollInFlight, let url = pcUrl(path: "/api/snapshot") else { return }
        pcPollInFlight = true
        var req = URLRequest(url: url)
        req.timeoutInterval = 2.0
        URLSession.shared.dataTask(with: req) { [weak self] data, resp, err in
            DispatchQueue.main.async {
                guard let self = self else { return }
                self.pcPollInFlight = false
                guard self.pcPollingActive else { return }
                if let err = err {
                    self.vpnStatusText = "🟡 CHỜ PC..."
                    self.errorMessage = "Chưa kết nối được PC (\(self.pcAddress)): \(err.localizedDescription)"
                    return
                }
                guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
                      let data = data,
                      let snap = try? JSONDecoder().decode(LiveScanSnapshot.self, from: data) else {
                    self.vpnStatusText = "🟡 CHỜ PC..."
                    return
                }
                self.errorMessage = ""
                self.isConnected = true
                self.vpnStatusText = "🟢 ONLINE (PC)"
                self.snapshot = snap
                if let dh = snap.dailyHistory {
                    self.dailyHistory = dh
                    var total = DailyRecordSnapshot(date: "30 ngày", gatherCount: 0, gatherFame: 0, gatherProfit: 0, redFame: 0, yellowFame: 0, silverGained: 0, lootCount: 0)
                    for d in dh {
                        total.gatherCount += d.gatherCount
                        total.gatherFame += d.gatherFame
                        total.gatherProfit += d.gatherProfit
                        total.redFame += d.redFame
                        total.yellowFame += d.yellowFame
                        total.silverGained += d.silverGained
                        total.lootCount += d.lootCount
                    }
                    self.totals30Days = total
                }
            }
        }.resume()
    }

    private func updateVpnStatus(_ status: NEVPNStatus) {
        switch status {
        case .connected:
            isConnected = true
            vpnStatusText = "🟢 ONLINE"
        case .connecting, .reasserting:
            isConnected = true
            vpnStatusText = "🟡 ĐANG BẬT..."
        default:
            isConnected = false
            vpnStatusText = "🔴 OFFLINE"
        }
    }

    private func startPolling() {
        pollTimer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            if self.usePcHotspot {
                if self.pcPollingActive { self.pollPcOnce() }
            } else {
                self.refreshLocal()
            }
        }
    }

    func refreshLocal() {
        if let m = manager {
            updateVpnStatus(m.connection.status)
        }
        snapshot = SharedStore.loadSnapshot()
        dailyHistory = DailyStatsRepository.shared.getAllDaysDescending()
        totals30Days = DailyStatsRepository.shared.get30DayTotals()
    }
}
