import Foundation

public let kAppGroupSuite = "group.com.tnc.jsalbionscan"
public let kSnapshotKey = "js_albion_live_snapshot_v1"

public struct GatherItemSnapshot: Codable, Identifiable {
    public var id: String { uniqueName }
    public let uniqueName: String
    public let displayName: String
    public let quantity: Int64
    public let estimatedValue: Int64
}

public struct LootEntrySnapshot: Codable, Identifiable {
    public let id: String
    public let timeText: String
    public let looter: String
    public let itemName: String
    public let uniqueName: String
    public let quantity: Int
    public let source: String
    public let isSelf: Bool
}

public struct ChestEntrySnapshot: Codable, Identifiable {
    public var id: Int64 { objectId }
    public let objectId: Int64
    public let timeText: String
    public let chestColor: String
    public let chestType: String
    public let quality: String
    public let qualityLabel: String
    public let zoneName: String
    public let estimatedProfit: Int64?

    public init(objectId: Int64, timeText: String, chestColor: String, chestType: String, quality: String, qualityLabel: String, zoneName: String, estimatedProfit: Int64? = 0) {
        self.objectId = objectId
        self.timeText = timeText
        self.chestColor = chestColor
        self.chestType = chestType
        self.quality = quality
        self.qualityLabel = qualityLabel
        self.zoneName = zoneName
        self.estimatedProfit = estimatedProfit
    }
}

public struct CombatMemberSnapshot: Codable, Identifiable {
    public let id: Int64
    public let name: String
    public let isParty: Bool
    public let damage: Int64
    public let healing: Int64
    public let dps: Int64
    public let hps: Int64
    public let pct: Int
    public let role: String?

    public init(id: Int64, name: String, isParty: Bool, damage: Int64, healing: Int64, dps: Int64, hps: Int64, pct: Int, role: String? = "DPS") {
        self.id = id
        self.name = name
        self.isParty = isParty
        self.damage = damage
        self.healing = healing
        self.dps = dps
        self.hps = hps
        self.pct = pct
        self.role = role
    }
}

public struct CheckEntrySnapshot: Codable, Identifiable {
    public var id: String { guid }
    public let guid: String
    public let timeText: String
    public let playerName: String
    public let guildName: String
    public let allianceName: String
    public let itemPower: Int
    public let equipmentUniqueNames: [String]
    public let activeSpellUniqueNames: [String]?
    public let estimatedGearValue: Int64?

    public init(guid: String, timeText: String, playerName: String, guildName: String, allianceName: String, itemPower: Int, equipmentUniqueNames: [String], activeSpellUniqueNames: [String]? = [], estimatedGearValue: Int64? = 0) {
        self.guid = guid
        self.timeText = timeText
        self.playerName = playerName
        self.guildName = guildName
        self.allianceName = allianceName
        self.itemPower = itemPower
        self.equipmentUniqueNames = equipmentUniqueNames
        self.activeSpellUniqueNames = activeSpellUniqueNames
        self.estimatedGearValue = estimatedGearValue
    }
}

public struct FarmRunSnapshot: Codable, Identifiable {
    public var id: Int64 { enteredAtMs }
    public let clusterName: String
    public let zoneType: String
    public let timeText: String
    public let enteredAtMs: Int64
    public var exitedAtMs: Int64
    public var fame: Int64
    public var silver: Int64
    public var chestCount: Int
    public var lootCount: Int
}

public struct PartyRosterSnapshot: Codable, Identifiable {
    public var id: String { name }
    public let name: String
    public let roleLabel: String
    public let itemPower: Int
    public let weaponUniqueName: String
    public let equipmentUniqueNames: [String]?

    public init(name: String, roleLabel: String, itemPower: Int, weaponUniqueName: String, equipmentUniqueNames: [String]? = []) {
        self.name = name
        self.roleLabel = roleLabel
        self.itemPower = itemPower
        self.weaponUniqueName = weaponUniqueName
        self.equipmentUniqueNames = equipmentUniqueNames
    }
}

public struct QuickCheckAlertSnapshot: Codable {
    public let playerName: String
    public let guildName: String
    public let allianceName: String
    public let itemPower: Int
    public let estValue: Int64
    public let zoneName: String
    public let direction: String
    public let reporter: String
    public let equipmentUniqueNames: [String]
    public let receivedAtMs: Int64
}

public struct DailyRecordSnapshot: Codable, Identifiable {
    public var id: String { date }
    public let date: String
    public var gatherCount: Int64
    public var gatherFame: Int64
    public var gatherProfit: Int64
    public var redFame: Int64
    public var yellowFame: Int64
    public var silverGained: Int64
    public var lootCount: Int64
}

public struct LiveScanSnapshot: Codable {
    public var isRunning: Bool = false
    public var currentCity: String = "Đang nhận diện..."
    public var packetsScanned: Int64 = 0
    public var pricesCaptured: Int64 = 0
    public var pricesUploaded: Int64 = 0
    public var lastSyncText: String = "Chưa gửi"
    public var lastLog: String = "Sẵn sàng quét dữ liệu Albion Online."

    public var gatherCount: Int64 = 0
    public var gatherFame: Int64 = 0
    public var gatherProfit: Int64 = 0
    public var gatherProfitPerHour: Int64 = 0
    public var topGathered: [GatherItemSnapshot] = []

    public var selfLoot: [LootEntrySnapshot] = []
    public var otherLoot: [LootEntrySnapshot] = []

    public var chestGreen: Int64 = 0
    public var chestBlue: Int64 = 0
    public var chestPurple: Int64 = 0
    public var chestGold: Int64 = 0
    public var chestLog: [ChestEntrySnapshot] = []

    public var redFame: Int64 = 0
    public var yellowFame: Int64 = 0
    public var famePerHour: Int64 = 0
    public var silverGained: Int64 = 0
    public var silverPerHour: Int64 = 0
    public var elapsedMinutes: Int64 = 0

    public var partyDps: [CombatMemberSnapshot] = []
    public var otherDps: [CombatMemberSnapshot] = []
    public var combatSeconds: Int64? = 1

    public var currentFarmRun: FarmRunSnapshot? = nil
    public var farmRunHistory: [FarmRunSnapshot]? = []
    public var partyRoster: [PartyRosterSnapshot]? = []
    public var quickCheckAlert: QuickCheckAlertSnapshot? = nil

    public var mapSummaryText: String = "👉 Di chuyển qua 1 map bất kỳ để tự nhận diện & gợi ý đường thoát an toàn."
    public var checkLog: [CheckEntrySnapshot]? = []
    public var checkBotEnabled: Bool? = false
    public var dailyHistory: [DailyRecordSnapshot]? = nil
    public var updatedAtMs: Int64 = 0
}

public enum SharedStore {
    public static var defaults: UserDefaults {
        UserDefaults(suiteName: kAppGroupSuite) ?? UserDefaults.standard
    }

    public static func saveSnapshot(_ snapshot: LiveScanSnapshot) {
        if let data = try? JSONEncoder().encode(snapshot) {
            defaults.set(data, forKey: kSnapshotKey)
        }
    }

    public static func loadSnapshot() -> LiveScanSnapshot {
        guard let data = defaults.data(forKey: kSnapshotKey),
              let snap = try? JSONDecoder().decode(LiveScanSnapshot.self, from: data) else {
            return LiveScanSnapshot()
        }
        return snap
    }
}
