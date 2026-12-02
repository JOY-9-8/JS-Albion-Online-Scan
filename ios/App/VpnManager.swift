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

    private var manager: NETunnelProviderManager?
    private var pollTimer: Timer?

    init() {
        DailyStatsRepository.shared.initSync()
        loadManager()
        startPolling()
    }

    deinit {
        pollTimer?.invalidate()
    }

    func loadManager() {
        NETunnelProviderManager.loadAllFromPreferences { [weak self] managers, error in
            DispatchQueue.main.async {
                if let error = error {
                    self?.errorMessage = "Lỗi tải cấu hình VPN: \(error.localizedDescription)"
                    return
                }
                if let existing = managers?.first {
                    self?.manager = existing
                    self?.updateStatus(existing.connection.status)
                }
            }
        }
    }

    func toggleScan() {
        if isConnected {
            manager?.connection.stopVPNTunnel()
            return
        }
        errorMessage = ""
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
                    self?.errorMessage = "Không thể lưu VPN (cần chứng chỉ có Network Extension): \(saveErr.localizedDescription)"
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
                        self?.updateStatus(target.connection.status)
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
        guard let session = manager?.connection as? NETunnelProviderSession else {
            if command == "RESET_SESSION" {
                SessionTracker.shared.resetSession()
            } else if command == "CLEAR_MAP" {
                MapRepository.shared.clearAvaLinks()
            }
            refreshLocal()
            return
        }
        try? session.sendProviderMessage(Data(command.utf8)) { [weak self] _ in
            DispatchQueue.main.async { self?.refreshLocal() }
        }
    }

    private func updateStatus(_ status: NEVPNStatus) {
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
        pollTimer = Timer.scheduledTimer(withTimeInterval: 0.8, repeats: true) { [weak self] _ in
            self?.refreshLocal()
        }
    }

    func refreshLocal() {
        if let m = manager {
            updateStatus(m.connection.status)
        }
        snapshot = SharedStore.loadSnapshot()
        dailyHistory = DailyStatsRepository.shared.getAllDaysDescending()
        totals30Days = DailyStatsRepository.shared.get30DayTotals()
    }
}
