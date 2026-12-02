import SwiftUI

@main
struct JSAlbionScanApp: App {
    init() {
        DailyStatsRepository.shared.initSync()
        ItemRepository.shared.initAsync()
        MapRepository.shared.initAsync()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
