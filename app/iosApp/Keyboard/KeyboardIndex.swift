import Foundation

/// The list StickerDock writes for this keyboard. The app side is `KeyboardIndex.kt` in
/// app/shared/src/iosMain/kotlin/app/stickerdock/ios/keyboard: change both together.
struct KeyboardIndex: Decodable {
    var stickers: [KeyboardSticker] = []
    var recents: [String] = []
    var packs: [KeyboardPack] = []
}

struct KeyboardSticker: Decodable, Identifiable {
    let id: String
    let label: String
    /// Lowercase search text.
    let words: String
    let animated: Bool
    let favorite: Bool
}

struct KeyboardPack: Decodable, Identifiable {
    let id: String
    let name: String
    let cover: String
    let stickers: [String]
}

/// `keyboard/` in the App Group container. Reading works without Full Access; writing needs it.
struct KeyboardFolder {
    private let root: URL

    /// Nil when this copy of StickerDock was signed without the App Group.
    init?() {
        guard let group = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.app.stickerdock") else { return nil }
        root = group.appendingPathComponent("keyboard", isDirectory: true)
    }

    func file(for id: String) -> URL {
        root.appendingPathComponent("stickers", isDirectory: true).appendingPathComponent(id + ".webp")
    }

    /// Nil when the app has not written its list yet. Stickers whose file is gone are left out.
    func load() -> KeyboardIndex? {
        guard let data = try? Data(contentsOf: root.appendingPathComponent("index.json")),
              var index = try? JSONDecoder().decode(KeyboardIndex.self, from: data) else { return nil }
        let folder = root.appendingPathComponent("stickers", isDirectory: true).path
        let files = Set((try? FileManager.default.contentsOfDirectory(atPath: folder)) ?? [])
        index.stickers = index.stickers.filter { files.contains($0.id + ".webp") }
        // Stickers copied here since the app last ran are the most recent ones.
        let used = (try? String(contentsOf: usedList, encoding: .utf8)) ?? ""
        var seen = Set<String>()
        let newest = used.split(separator: "\n").map(String.init).reversed()
        index.recents = (Array(newest) + index.recents).filter { seen.insert($0).inserted }
        return index
    }

    /// Tells the app this sticker was used; it counts it the next time it runs.
    func addUsed(_ id: String) {
        let line = Data((id + "\n").utf8)
        if let handle = try? FileHandle(forWritingTo: usedList) {
            defer { try? handle.close() }
            guard let end = try? handle.seekToEnd(), end < 32_768 else { return }
            try? handle.write(contentsOf: line)
        } else {
            try? line.write(to: usedList)
        }
    }

    private var usedList: URL { root.appendingPathComponent("used.txt") }
}
