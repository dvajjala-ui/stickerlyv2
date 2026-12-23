import UIKit
import UniformTypeIdentifiers

/// `reply-inbox/` in the App Group container: what the user shared, waiting for StickerDock to find a sticker reply.
/// One file per share, `<uuid>.txt` (UTF-8) or `<uuid>.img` (the picture's own bytes). A file appears under its final
/// name only when it is complete; names starting with a dot are unfinished.
enum ReplyInbox {
    enum Result { case saving, saved, unavailable, failed }

    private static let maxImageBytes = 30 * 1024 * 1024
    private static let maxText = 4_000

    static func save(_ items: [NSExtensionItem]) async -> Result {
        guard let folder = folder() else { return .unavailable }
        let providers = items.flatMap { $0.attachments ?? [] }
        if let picture = providers.first(where: { $0.hasItemConformingToTypeIdentifier(UTType.image.identifier) }) {
            return await saveImage(picture, to: folder) ? .saved : .failed
        }
        for provider in providers where provider.canLoadObject(ofClass: NSString.self) {
            if let text = await loadText(from: provider), saveText(text, to: folder) { return .saved }
        }
        let texts = items.compactMap { $0.attributedContentText?.string }
        return texts.contains(where: { saveText($0, to: folder) }) ? .saved : .failed
    }

    private static func folder() -> URL? {
        guard let group = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.app.stickerdock") else { return nil }
        let folder = group.appendingPathComponent("reply-inbox", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }

    private static func loadText(from provider: NSItemProvider) async -> String? {
        await withCheckedContinuation { (continuation: CheckedContinuation<String?, Never>) in
            _ = provider.loadObject(ofClass: NSString.self) { object, _ in
                continuation.resume(returning: (object as? NSString).map { $0 as String })
            }
        }
    }

    private static func saveText(_ text: String, to folder: URL) -> Bool {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty { return false }
        return publish("txt", to: folder) { try Data(clean.prefix(maxText).utf8).write(to: $0) }
    }

    private static func saveImage(_ provider: NSItemProvider, to folder: URL) async -> Bool {
        // The picture goes from file to file, mapped, so a large photo never fills this extension's small memory.
        let copied = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            _ = provider.loadFileRepresentation(forTypeIdentifier: UTType.image.identifier) { url, _ in
                // The system deletes its file when this block returns, so it is copied right here.
                guard let url, let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= maxImageBytes else {
                    return continuation.resume(returning: false)
                }
                // Written as a new file, not copied: a copy keeps the photo's old date and the app skips old shares.
                continuation.resume(returning: publish("img", to: folder) { try Data(contentsOf: url, options: .alwaysMapped).write(to: $0) })
            }
        }
        if copied { return true }
        // Some apps hand over a picture object without any file behind it.
        guard provider.canLoadObject(ofClass: UIImage.self) else { return false }
        return await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            _ = provider.loadObject(ofClass: UIImage.self) { object, _ in
                guard let data = (object as? UIImage)?.jpegData(compressionQuality: 0.9) else {
                    return continuation.resume(returning: false)
                }
                continuation.resume(returning: publish("img", to: folder) { try data.write(to: $0) })
            }
        }
    }

    private static func publish(_ type: String, to folder: URL, write: (URL) throws -> Void) -> Bool {
        let id = UUID().uuidString.lowercased()
        let unfinished = folder.appendingPathComponent(".\(id).tmp")
        do {
            try write(unfinished)
            try FileManager.default.moveItem(at: unfinished, to: folder.appendingPathComponent("\(id).\(type)"))
            return true
        } catch {
            try? FileManager.default.removeItem(at: unfinished)
            return false
        }
    }
}
