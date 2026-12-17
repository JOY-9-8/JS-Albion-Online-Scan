import Foundation
import UserNotifications
import UIKit

public struct RemoteRoomAlert: Identifiable {
    public let id: String
    public let eventType: String
    public let playerName: String
    public let guildName: String
    public let allianceName: String
    public let itemPower: Int
    public let estValue: Int64
    public let zoneName: String
    public let direction: String
    public let reporter: String
    public let killerName: String
    public let equipmentUniqueNames: [String]
}

public final class RoomSyncService: ObservableObject {
    public static let shared = RoomSyncService()
    private let baseUrl = "https://js-albion-online-scan-5vpc.onrender.com"
    private let apiKey = "0634278"
    private let defaults = UserDefaults.standard

    @Published public var roomId: String { didSet { defaults.set(roomId, forKey: "js_room_id") } }
    @Published public var roomSecret: String { didSet { defaults.set(roomSecret, forKey: "js_room_secret") } }
    @Published public var minIp: Int { didSet { defaults.set(minIp, forKey: "js_min_ip") } }
    @Published public var minSilver: Int64 { didSet { defaults.set(minSilver, forKey: "js_min_silver") } }
    @Published public var napList: String { didSet { defaults.set(napList, forKey: "js_nap_list") } }
    @Published public var customScoutPos: String { didSet { defaults.set(customScoutPos, forKey: "js_custom_pos") } }
    @Published public var discordEnabled: Bool { didSet { defaults.set(discordEnabled, forKey: "js_discord_on") } }
    @Published public var remoteAlerts: [RemoteRoomAlert] = []

    private var pollTimer: Timer?
    private var lastCreatedAtMs: Int64 = 0
    private var pollInFlight = false

    private init() {
        roomId = defaults.string(forKey: "js_room_id") ?? ""
        roomSecret = defaults.string(forKey: "js_room_secret") ?? ""
        minIp = defaults.integer(forKey: "js_min_ip")
        minSilver = Int64(defaults.integer(forKey: "js_min_silver"))
        napList = defaults.string(forKey: "js_nap_list") ?? ""
        customScoutPos = defaults.string(forKey: "js_custom_pos") ?? ""
        discordEnabled = defaults.object(forKey: "js_discord_on") as? Bool ?? true
    }

    public func requestNotificationPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
    }

    public func startPolling() {
        stopPolling()
        requestNotificationPermission()
        pollTimer = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: true) { [weak self] _ in
            self?.pollOnce()
        }
    }

    public func stopPolling() {
        pollTimer?.invalidate()
        pollTimer = nil
    }

    public func syncNapToRoom() {
        let rId = roomId.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let rSec = roomSecret.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !rId.isEmpty, !rSec.isEmpty, let url = URL(string: "\(baseUrl)/api/rooms/nap") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let body: [String: Any] = ["roomId": rId, "roomSecret": rSec, "action": "set", "guilds": napList, "players": napList]
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        URLSession.shared.dataTask(with: req).resume()
    }

    private func pollOnce() {
        let rId = roomId.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let rSec = roomSecret.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !rId.isEmpty, !rSec.isEmpty, !pollInFlight else { return }
        pollInFlight = true
        var comps = URLComponents(string: "\(baseUrl)/api/albion-check/recent")!
        comps.queryItems = [
            URLQueryItem(name: "since", value: "\(lastCreatedAtMs)"),
            URLQueryItem(name: "roomId", value: rId),
            URLQueryItem(name: "roomSecret", value: rSec)
        ]
        var req = URLRequest(url: comps.url!)
        req.setValue(apiKey, forHTTPHeaderField: "x-api-key")
        URLSession.shared.dataTask(with: req) { [weak self] data, resp, _ in
            defer { self?.pollInFlight = false }
            guard let self = self,
                  let code = (resp as? HTTPURLResponse)?.statusCode, (200...299).contains(code),
                  let data = data,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let items = json["items"] as? [[String: Any]] else { return }

            var newest = self.lastCreatedAtMs
            var newAlerts: [RemoteRoomAlert] = []
            for obj in items {
                let created = (obj["createdAtMs"] as? NSNumber)?.int64Value ?? 0
                if created > newest { newest = created }
                let alert = RemoteRoomAlert(
                    id: obj["id"] as? String ?? UUID().uuidString,
                    eventType: obj["eventType"] as? String ?? "inspect",
                    playerName: obj["playerName"] as? String ?? "",
                    guildName: obj["guildName"] as? String ?? "",
                    allianceName: obj["allianceName"] as? String ?? "",
                    itemPower: (obj["itemPower"] as? NSNumber)?.intValue ?? 0,
                    estValue: (obj["estValue"] as? NSNumber)?.int64Value ?? 0,
                    zoneName: obj["zoneName"] as? String ?? "",
                    direction: obj["direction"] as? String ?? "",
                    reporter: obj["reporter"] as? String ?? "",
                    killerName: obj["killerName"] as? String ?? "",
                    equipmentUniqueNames: obj["equipmentUniqueNames"] as? [String] ?? []
                )
                if !alert.playerName.isEmpty { newAlerts.append(alert) }
            }
            self.lastCreatedAtMs = newest
            if !newAlerts.isEmpty {
                DispatchQueue.main.async {
                    self.remoteAlerts.insert(contentsOf: newAlerts.reversed(), at: 0)
                    if self.remoteAlerts.count > 50 { self.remoteAlerts = Array(self.remoteAlerts.prefix(50)) }
                }
                for a in newAlerts { self.postLocalBanner(a) }
            }
        }.resume()
    }

    private func postLocalBanner(_ a: RemoteRoomAlert) {
        let content = UNMutableNotificationContent()
        let ally = a.allianceName.isEmpty ? "" : "[\(a.allianceName)] "
        let guild = a.guildName.isEmpty ? "" : "[\(a.guildName)]"
        let dir = a.direction.isEmpty ? "" : " (\(a.direction))"
        if a.eventType == "scout_died" {
            content.title = "💀 SCOUT ĐÃ CHẾT · \(a.reporter)"
            content.body = "🗡️ Killer: \(a.killerName) · 🗺️ \(a.zoneName)\(dir)"
        } else if a.eventType == "join" {
            content.title = "🟢 JOIN · \(a.playerName) \(ally)\(guild)"
            content.body = "⚔️ \(a.itemPower) IP · 🗺️ \(a.zoneName)\(dir)"
        } else if a.eventType == "out" {
            content.title = "🚪 OUT MAP · \(a.playerName) \(ally)\(guild)"
            content.body = "⚔️ \(a.itemPower) IP · 🗺️ \(a.zoneName)\(dir)"
        } else {
            content.title = "\(a.playerName) \(ally)\(guild) · 👁️ \(a.reporter)"
            content.body = "⚔️ \(a.itemPower) IP · 💰 ~\(a.estValue) · 🗺️ \(a.zoneName)\(dir)"
        }
        content.sound = .default

        let req = UNNotificationRequest(identifier: a.id, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(req, withCompletionHandler: nil)
    }

    public func copyLatestInspect() -> String? {
        guard let a = remoteAlerts.first else { return nil }
        let allyGuild = [a.allianceName.isEmpty ? nil : "[\(a.allianceName)]", a.guildName.isEmpty ? nil : a.guildName]
            .compactMap { $0 }.joined(separator: " ")
        let g = allyGuild.isEmpty ? "No Guild" : allyGuild
        let mapDir = a.direction.isEmpty ? a.zoneName : "\(a.zoneName) (\(a.direction))"
        let line = "\(g) | \(a.playerName) | \(mapDir)"
        UIPasteboard.general.string = line
        return line
    }
}
