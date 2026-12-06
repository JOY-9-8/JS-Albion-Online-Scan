import Foundation

/// Từ điển 12,255+ vật phẩm Albion Online (tải offline từ items_index.tsv)
/// + Bộ tra giá ước tính tự động từ Albion Asia API cho thống kê Profit Gather / Câu cá.
public final class ItemRepository {
    public static let shared = ItemRepository()

    public struct ItemEntry {
        public let uniqueName: String
        public let englishName: String
    }

    private struct CachedPrice {
        let price: Int64
        let updatedAt: TimeInterval
        let isFromMarket: Bool
    }

    private let lock = NSLock()
    private var byIndex: [Int: ItemEntry] = [:]
    private var spellByIndex: [Int: String] = [:]
    private var priceCache: [String: CachedPrice] = [:]
    private var inFlight: Set<String> = []
    private var loaded = false
    private let marketPricesDefaultsKey = "js_albion_market_prices_v1"
    private let apiTtlSec: TimeInterval = 30 * 60
    private let marketTtlSec: TimeInterval = 24 * 60 * 60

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
            if let saved = UserDefaults.standard.dictionary(forKey: self.marketPricesDefaultsKey) as? [String: String] {
                let now = Date().timeIntervalSince1970
                self.lock.lock()
                for (k, raw) in saved {
                    let parts = raw.split(separator: "|")
                    if parts.count >= 2, let p = Int64(parts[0]), let ts = TimeInterval(parts[1]), p > 0, now - ts <= self.marketTtlSec {
                        self.priceCache[k] = CachedPrice(price: p, updatedAt: ts, isFromMarket: true)
                    }
                }
                self.lock.unlock()
            }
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

            if let spUrl = Bundle.main.url(forResource: "spells_index", withExtension: "tsv"),
               let spContent = try? String(contentsOf: spUrl, encoding: .utf8) {
                var spMap = [Int: String](minimumCapacity: 10000)
                spContent.enumerateLines { line, _ in
                    let parts = line.split(separator: "\t", omittingEmptySubsequences: false)
                    guard parts.count >= 2, let idx = Int(parts[0]) else { return }
                    let u = String(parts[1]).trimmingCharacters(in: .whitespaces)
                    if !u.isEmpty { spMap[idx] = u }
                }
                self.lock.lock()
                self.spellByIndex = spMap
                self.lock.unlock()
            }
        }
    }

    public func getSpellUniqueName(_ index: Int?) -> String? {
        guard let idx = index, idx > 0 else { return nil }
        lock.lock()
        defer { lock.unlock() }
        return spellByIndex[idx]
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

    public func recordMarketPrice(_ uniqueName: String, sellPriceMin: Int64, buyPriceMax: Int64) {
        let unit = sellPriceMin > 0 ? sellPriceMin : buyPriceMax
        guard !uniqueName.isEmpty, unit > 0 else { return }
        let now = Date().timeIntervalSince1970
        lock.lock()
        priceCache[uniqueName] = CachedPrice(price: unit, updatedAt: now, isFromMarket: true)
        lock.unlock()
        var saved = (UserDefaults.standard.dictionary(forKey: marketPricesDefaultsKey) as? [String: String]) ?? [:]
        saved[uniqueName] = "\(unit)|\(Int64(now))"
        UserDefaults.standard.set(saved, forKey: marketPricesDefaultsKey)
    }

    public func getCachedPrice(_ uniqueName: String) -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return priceCache[uniqueName]?.price ?? 0
    }

    public func fetchEstimatedPriceAsync(_ uniqueName: String, onUpdated: @escaping () -> Void) {
        guard !uniqueName.isEmpty else { return }
        let now = Date().timeIntervalSince1970
        lock.lock()
        if let existing = priceCache[uniqueName] {
            let ttl = existing.isFromMarket ? marketTtlSec : apiTtlSec
            if now - existing.updatedAt < ttl {
                lock.unlock()
                return
            }
        }
        if inFlight.contains(uniqueName) {
            lock.unlock()
            return
        }
        inFlight.insert(uniqueName)
        lock.unlock()

        let encodedId = uniqueName.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? uniqueName
        let locs = "Bridgewatch,Fort%20Sterling,Lymhurst,Martlock,Thetford"
        guard let url = URL(string: "https://east.albion-online-data.com/api/v2/stats/prices/\(encodedId).json?locations=\(locs)&qualities=1") else { return }
        var req = URLRequest(url: url, timeoutInterval: 8)
        req.setValue("JS-Albion-Online-Scan/2.13", forHTTPHeaderField: "User-Agent")

        URLSession.shared.dataTask(with: req) { data, _, _ in
            defer {
                self.lock.lock()
                self.inFlight.remove(uniqueName)
                self.lock.unlock()
            }
            guard let data = data,
                  let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return }
            var sellCandidates = [(String, Int64)]()
            var buyCandidates = [(String, Int64)]()
            for obj in arr {
                if let sell = (obj["sell_price_min"] as? NSNumber)?.int64Value, sell > 0,
                   let dt = obj["sell_price_min_date"] as? String, !dt.isEmpty, !dt.hasPrefix("0001") {
                    sellCandidates.append((dt, sell))
                }
                if let buy = (obj["buy_price_max"] as? NSNumber)?.int64Value, buy > 0,
                   let dt = obj["buy_price_max_date"] as? String, !dt.isEmpty, !dt.hasPrefix("0001") {
                    buyCandidates.append((dt, buy))
                }
            }
            let src = !sellCandidates.isEmpty ? sellCandidates : buyCandidates
            let top = src.sorted { $0.0 > $1.0 }.prefix(3).map { $0.1 }.sorted()
            if !top.isEmpty {
                let median = top[top.count / 2]
                self.lock.lock()
                let cur = self.priceCache[uniqueName]
                if cur == nil || !cur!.isFromMarket {
                    self.priceCache[uniqueName] = CachedPrice(price: median, updatedAt: Date().timeIntervalSince1970, isFromMarket: false)
                    self.lock.unlock()
                    onUpdated()
                    return
                }
                self.lock.unlock()
            }
            // Fallback sang dữ liệu Tool JOY nếu Albion Data trống
            if let jUrl = URL(string: "https://joy-6apy.onrender.com/api/albion-price?item_id=\(encodedId)") {
                URLSession.shared.dataTask(with: URLRequest(url: jUrl, timeoutInterval: 5)) { jData, _, _ in
                    guard let jData = jData,
                          let jObj = try? JSONSerialization.jsonObject(with: jData) as? [String: Any],
                          let jPrice = (jObj["price"] as? NSNumber)?.int64Value, jPrice > 0 else { return }
                    self.lock.lock()
                    let cur = self.priceCache[uniqueName]
                    if cur == nil || cur!.price <= 0 {
                        self.priceCache[uniqueName] = CachedPrice(price: jPrice, updatedAt: Date().timeIntervalSince1970, isFromMarket: false)
                        self.lock.unlock()
                        onUpdated()
                    } else {
                        self.lock.unlock()
                    }
                }.resume()
            }
        }.resume()
    }

    public static func iconURL(for uniqueName: String) -> URL? {
        guard !uniqueName.isEmpty, !uniqueName.hasPrefix("ITEM_") else { return nil }
        return URL(string: "https://render.albiononline.com/v1/item/\(uniqueName).png?size=64")
    }

    public static func spellIconURL(for spellUniqueName: String) -> URL? {
        guard !spellUniqueName.isEmpty else { return nil }
        return URL(string: "https://render.albiononline.com/v1/spell/\(spellUniqueName).png?size=64")
    }
}
