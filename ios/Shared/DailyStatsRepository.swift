import Foundation

/// Lưu lịch sử thống kê theo từng ngày (yyyy-MM-dd), tối đa 30 ngày gần nhất trong App Group.
public final class DailyStatsRepository {
    public static let shared = DailyStatsRepository()

    private let keyRecords = "js_albion_ios_daily_records_v1"
    private let maxDays = 30
    private let lock = NSLock()
    private var records: [String: DailyRecordSnapshot] = [:]
    private var initialized = false

    private init() {}

    private func todayKey() -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        return df.string(from: Date())
    }

    public func initSync() {
        lock.lock()
        defer { lock.unlock() }
        if initialized { return }
        initialized = true
        loadLocked()
    }

    private func loadLocked() {
        guard let data = SharedStore.defaults.data(forKey: keyRecords),
              let arr = try? JSONDecoder().decode([DailyRecordSnapshot].self, from: data) else { return }
        for r in arr { records[r.date] = r }
        pruneLocked()
    }

    private func getOrCreateTodayLocked() -> DailyRecordSnapshot {
        let key = todayKey()
        if let existing = records[key] { return existing }
        let created = DailyRecordSnapshot(date: key, gatherCount: 0, gatherFame: 0, gatherProfit: 0, redFame: 0, yellowFame: 0, silverGained: 0, lootCount: 0)
        records[key] = created
        pruneLocked()
        return created
    }

    private func pruneLocked() {
        guard records.count > maxDays else { return }
        let keep = Set(records.keys.sorted(by: >).prefix(maxDays))
        records = records.filter { keep.contains($0.key) }
    }

    private func saveLocked() {
        pruneLocked()
        let arr = records.values.sorted { $0.date > $1.date }
        if let data = try? JSONEncoder().encode(arr) {
            SharedStore.defaults.set(data, forKey: keyRecords)
        }
    }

    public func addGather(qty: Int64, estProfit: Int64) {
        guard qty > 0 || estProfit > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.gatherCount += max(0, qty)
        rec.gatherProfit += max(0, estProfit)
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func addGatherFame(_ fame: Int64) {
        guard fame > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.gatherFame += fame
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func addRedFame(_ fame: Int64) {
        guard fame > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.redFame += fame
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func addYellowFame(_ fame: Int64) {
        guard fame > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.yellowFame += fame
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func addSilver(_ silver: Int64) {
        guard silver > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.silverGained += silver
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func addLoot(_ qty: Int64) {
        guard qty > 0 else { return }
        lock.lock()
        var rec = getOrCreateTodayLocked()
        rec.lootCount += qty
        records[rec.date] = rec
        saveLocked()
        lock.unlock()
    }

    public func getAllDaysDescending() -> [DailyRecordSnapshot] {
        lock.lock()
        defer { lock.unlock() }
        loadLocked()
        return records.values.sorted { $0.date > $1.date }
    }

    public func get30DayTotals() -> DailyRecordSnapshot {
        let days = getAllDaysDescending()
        var total = DailyRecordSnapshot(date: "30 ngày", gatherCount: 0, gatherFame: 0, gatherProfit: 0, redFame: 0, yellowFame: 0, silverGained: 0, lootCount: 0)
        for d in days {
            total.gatherCount += d.gatherCount
            total.gatherFame += d.gatherFame
            total.gatherProfit += d.gatherProfit
            total.redFame += d.redFame
            total.yellowFame += d.yellowFame
            total.silverGained += d.silverGained
            total.lootCount += d.lootCount
        }
        return total
    }
}
