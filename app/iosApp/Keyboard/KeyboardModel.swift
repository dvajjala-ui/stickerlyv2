import SwiftUI
import UIKit

@MainActor
final class KeyboardModel: ObservableObject {
    enum Mode { case stickers, search, typing }

    enum Tab: Hashable {
        case forYou, favourites, recent
        case pack(String)
    }

    @Published private(set) var index = KeyboardIndex()
    @Published private(set) var emptyText = "Loading your stickers"
    @Published private(set) var fullAccess = true
    @Published private(set) var notice: String?
    @Published private(set) var query = ""
    @Published var needsGlobe = true
    @Published var compact = false
    @Published var tab = Tab.forYou
    @Published var mode = Mode.stickers

    let thumbnails = Thumbnails()
    let folder = KeyboardFolder()
    /// Weak: the controller owns this model.
    weak var controller: UIInputViewController?

    private var byId: [String: KeyboardSticker] = [:]
    private var noticeCount = 0

    static let fullAccessHelp = "To copy stickers, open Settings, General, Keyboard, Keyboards, StickerDock and turn on Allow Full Access."
    /// More than anyone scrolls through in a keyboard; keeps the grid light.
    private static let shownAtOnce = 240

    func reload() {
        fullAccess = controller?.hasFullAccess ?? false
        guard let folder else {
            emptyText = "This copy of StickerDock can't share stickers with its keyboard. Open the app and send them from there."
            return
        }
        Task {
            let loaded = await Task.detached(priority: .userInitiated) { folder.load() }.value
            index = loaded ?? KeyboardIndex()
            byId = Dictionary(index.stickers.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            emptyText = index.stickers.isEmpty ? "Open StickerDock once and your stickers appear here." : "Nothing here yet"
            if case .pack(let id) = tab, !index.packs.contains(where: { $0.id == id }) { tab = .forYou }
        }
    }

    // MARK: What to show

    var shown: [KeyboardSticker] {
        let all: [KeyboardSticker]
        switch tab {
        case .forYou: all = index.stickers
        case .favourites: all = index.stickers.filter(\.favorite)
        case .recent: all = index.recents.compactMap { byId[$0] }
        case .pack(let id): all = (index.packs.first { $0.id == id }?.stickers ?? []).compactMap { byId[$0] }
        }
        return Array(all.prefix(Self.shownAtOnce))
    }

    /// Every word typed must be found somewhere in the sticker's words.
    var found: [KeyboardSticker] {
        let wanted = query.lowercased().split(separator: " ")
        if wanted.isEmpty { return Array(index.stickers.prefix(40)) }
        return Array(index.stickers.lazy.filter { sticker in wanted.allSatisfy { sticker.words.contains($0) } }.prefix(80))
    }

    // MARK: Actions

    func copy(_ sticker: KeyboardSticker) {
        guard fullAccess else { return show(Self.fullAccessHelp) }
        guard let folder else { return }
        Task {
            let copied = await Task.detached(priority: .userInitiated) { CopiedSticker(file: folder.file(for: sticker.id)) }.value
            guard let copied else { return show("This sticker isn't here any more. Open StickerDock to update the keyboard.") }
            copied.put(on: .general)
            folder.addUsed(sticker.id)
            show("Copied. Tap the message box and choose Paste")
        }
    }

    func search() {
        query = ""
        mode = .search
    }

    func insert(_ text: String) {
        if mode == .search {
            if text != " " || (!query.isEmpty && !query.hasSuffix(" ")) { query = String((query + text).prefix(30)) }
        } else {
            controller?.textDocumentProxy.insertText(text)
        }
    }

    func backspace() {
        if mode == .search { query = String(query.dropLast()) } else { controller?.textDocumentProxy.deleteBackward() }
    }

    private func show(_ text: String) {
        notice = text
        noticeCount += 1
        let current = noticeCount
        UIAccessibility.post(notification: .announcement, argument: text)
        Task {
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            if current == noticeCount { notice = nil }
        }
    }
}
