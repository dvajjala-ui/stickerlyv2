import SwiftUI
import Shared

@main
struct StickerDockApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
                // Files opened with StickerDock (.wastickers, .zip), pack links and the Share extension's messages.
                .onOpenURL { url in
                    _ = MainViewControllerKt.openUrl(url: url)
                }
        }
    }
}
