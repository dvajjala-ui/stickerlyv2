import Foundation
import ImageIO
import UIKit
import UniformTypeIdentifiers

/// Small still pictures for the grid. iOS ends a keyboard that uses roughly 50 MB, so stickers are decoded one at a
/// time, straight to the size shown, and only a few megabytes are kept.
final class Thumbnails: @unchecked Sendable {
    private let cache = NSCache<NSString, UIImage>()
    private let queue = DispatchQueue(label: "app.stickerdock.keyboard.thumbnails", qos: .userInitiated)

    init() {
        cache.totalCostLimit = 10 * 1024 * 1024
    }

    func image(at url: URL, pixels: Int) async -> UIImage? {
        let key = "\(url.lastPathComponent)#\(pixels)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        return await withCheckedContinuation { continuation in
            queue.async {
                let image: UIImage? = autoreleasepool {
                    let options = [kCGImageSourceShouldCache: false] as CFDictionary
                    guard let source = CGImageSourceCreateWithURL(url as CFURL, options) else { return nil }
                    return StickerPictures.firstFrame(source, pixels: pixels).map { UIImage(cgImage: $0) }
                }
                if let image { self.cache.setObject(image, forKey: key, cost: pixels * pixels * 4) }
                continuation.resume(returning: image)
            }
        }
    }

    func clear() {
        cache.removeAllObjects()
    }
}

enum StickerPictures {
    /// The first frame of a still or moving WebP, scaled down while decoding.
    static func firstFrame(_ source: CGImageSource, pixels: Int) -> CGImage? {
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: pixels,
        ] as [CFString: Any] as CFDictionary
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options)
    }

    /// A PNG of the sticker with its see-through background, for apps that don't take WebP.
    static func png(from webp: Data) -> Data? {
        guard let source = CGImageSourceCreateWithData(webp as CFData, nil),
              let frame = firstFrame(source, pixels: 512) else { return nil }
        let data = NSMutableData()
        guard let target = CGImageDestinationCreateWithData(data as CFMutableData, UTType.png.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(target, frame, nil)
        return CGImageDestinationFinalize(target) ? data as Data : nil
    }
}

/// One sticker for the pasteboard, in two forms the receiving app chooses from: the original WebP (WhatsApp's own
/// sticker format, and the only one that keeps movement) and a PNG with a see-through background. WhatsApp documents
/// neither for pasting on iPhone; see docs/IOS.md.
struct CopiedSticker {
    let webp: Data
    let png: Data?

    init?(file: URL) {
        guard let webp = try? Data(contentsOf: file) else { return nil }
        self.webp = webp
        png = autoreleasepool { StickerPictures.png(from: webp) }
    }

    func put(on pasteboard: UIPasteboard) {
        var item: [String: Any] = [UTType.webP.identifier: webp]
        if let png { item[UTType.png.identifier] = png }
        // This phone only: a sticker shouldn't travel to the user's other devices through Universal Clipboard.
        pasteboard.setItems([item], options: [.localOnly: true])
    }
}
