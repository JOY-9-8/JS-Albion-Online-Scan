import Foundation

/// Từ điển 12,255+ vật phẩm Albion Online (tải offline từ items_index.tsv)
/// + Bộ tra giá ước tính tự động từ Albion Asia API cho thống kê Profit Gather / Câu cá.
public final class ItemRepository {
    public static let shared = ItemRepository()

    public struct ItemEntry {
        public let uniqueName: String
        public let englishName: String
    }

    private let lock = NSLock()
    private var byIndex: [Int: ItemEntry] = [:]
    private var priceCache: [String: Int64] = [:]
    private var inFlight: Set<String> = []
    private var loaded = false

    private init() {}

    public func initAsync() {
        lock.lock()
        if loaded {
            lock.unlock()
            return
        }
        loaded = true
        lock.unlock()

        DispatchQueue.global(qos: .utility).async {
            guard let url = Bundle.main.url(forResource: "items_index", withExtension: "tsv"),
                  let content = try? String(contentsOf: url, encoding: .utf8) else { return }
            var map = [Int: ItemEntry](minimumCapacity: 13000)
            content.enumerateLines { line, _ in
                let parts = line.split(separator: "\t", omittingEmptySubsequences: false)
                guard parts.count >= 3, let idx = Int(parts[0]) else { return }
                map[idx] = ItemEntry(uniqueName: String(parts[1]), englishName: String(parts[2]))
            }
            self.lock.lock()
            self.byIndex = map
            self.lock.unlock()
        }
    }

    public func getEntry(_ index: Int?) -> ItemEntry? {
        guard let idx = index, idx > 0 else { return nil }
        lock.lock()
        defer { lock.unlock() }
        return byIndex[idx]
    }

    public func getUniqueName(_ index: Int?) -> String? {
        getEntry(index)?.uniqueName
    }

    public func getDisplayName(_ index: Int?) -> String {
        guard let entry = getEntry(index) else { return "Item #\(index.map(String.init) ?? "?")" }
        return formatTieredName(uniqueName: entry.uniqueName, englishName: entry.englishName)
    }

    public func formatTieredName(uniqueName: String, englishName: String) -> String {
        var tier: String? = nil
        if uniqueName.count >= 3, uniqueName.hasPrefix("T") {
            let chars = Array(uniqueName)
            if chars[1].isNumber && chars[2] == "_" {
                tier = String(chars[1])
            }
        }
        var enchant: String? = nil
        if let atIdx = uniqueName.lastIndex(of: "@") {
            let after = uniqueName[uniqueName.index(after: atIdx)...]
            if after.count == 1, after.first?.isNumber == true {
                enchant = String(after)
            }
        }
        let prefix: String
        if let t = tier, let e = enchant {
            prefix = "T\(t).\(e) "
        } else if let t = tier {
            prefix = "T\(t) "
        } else {
            prefix = ""
        }
        return "\(prefix)\(englishName)".trimmingCharacters(in: .whitespaces)
    }

    public func getCachedPrice(_ uniqueName: String) -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return priceCache[uniqueName] ?? 0
    }

    public func fetchEstimatedPriceAsync(_ uniqueName: String, onUpdated: @escaping () -> Void) {
        guard !uniqueName.isEmpty else { return }
        lock.lock()
        if priceCache[uniqueName] != nil || inFlight.contains(uniqueName) {
            lock.unlock()
            return
        }
        inFlight.insert(uniqueName)
        lock.unlock()

        let encodedId = uniqueName.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? uniqueName
        let locs = "Bridgewatch,Fort%20Sterling,Lymhurst,Martlock,Thetford,Caerleon,Brecilien"
        guard let url = URL(string: "https://east.albion-online-data.com/api/v2/stats/prices/\(encodedId).json?locations=\(locs)&qualities=1") else { return }

        URLSession.shared.dataTask(with: url) { data, _, _ in
            defer {
                self.lock.lock()
                self.inFlight.remove(uniqueName)
                self.lock.unlock()
            }
            guard let data = data,
                  let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return }
            var prices = [Int64]()
            for obj in arr {
                if let sell = (obj["sell_price_min"] as? NSNumber)?.int64Value, sell > 0 {
                    prices.append(sell)
                }
            }
            guard !prices.isEmpty else { return }
            prices.sort()
            let median = prices[prices.count / 2]
            self.lock.lock()
            self.priceCache[uniqueName] = median
            self.lock.unlock()
            onUpdated()
        }.resume()
    }

    public static func iconURL(for uniqueName: String) -> URL? {
        guard !uniqueName.isEmpty, !uniqueName.hasPrefix("ITEM_") else { return nil }
        return URL(string: "https://render.albiononline.com/v1/item/\(uniqueName).png?size=64")
    }
}
