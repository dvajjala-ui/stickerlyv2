import SwiftUI
import UIKit

struct KeyboardView: View {
    @ObservedObject var model: KeyboardModel

    private var rowHeight: CGFloat { model.compact ? 26 : 38 }

    var body: some View {
        VStack(spacing: 4) {
            if !model.fullAccess {
                Text(KeyboardModel.fullAccessHelp)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                    .padding(.horizontal, 8)
            }
            switch model.mode {
            case .stickers:
                tabs
                grid
            case .search:
                searchRow
                results
                LetterPad(keyHeight: rowHeight, symbols: false, insert: { model.insert($0) }, backspace: { model.backspace() })
            case .typing:
                Spacer(minLength: 0)
                LetterPad(keyHeight: rowHeight, symbols: true, insert: { model.insert($0) }, backspace: { model.backspace() })
            }
            bottomRow
        }
        .padding(.vertical, 4)
        .overlay(alignment: .top) { notice }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: Stickers

    private var tabs: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(spacing: 6) {
                tab(.forYou) { Text("For you") }
                tab(.favourites) { Image(systemName: "star.fill") }.accessibilityLabel("Favourites")
                tab(.recent) { Image(systemName: "clock") }.accessibilityLabel("Recent")
                ForEach(model.index.packs) { pack in
                    tab(.pack(pack.id)) { picture(pack.cover, size: 28) }.accessibilityLabel(pack.name)
                }
            }
            .padding(.horizontal, 6)
        }
        .frame(height: 38)
    }

    private func tab<Content: View>(_ tab: KeyboardModel.Tab, @ViewBuilder content: () -> Content) -> some View {
        let selected = model.tab == tab
        return Button { model.tab = tab } label: {
            content()
                .font(.footnote.weight(selected ? .bold : .regular))
                .foregroundStyle(Color(uiColor: .label))
                .padding(.horizontal, 10)
                .frame(height: 34)
                .background(Capsule().fill(Color(uiColor: selected ? .systemGray2 : .systemGray5)))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    @ViewBuilder
    private var grid: some View {
        let stickers = model.shown
        if stickers.isEmpty {
            Text(model.emptyText)
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 74), spacing: 4)], spacing: 4) {
                    ForEach(stickers) { tile($0, size: 74) }
                }
                .padding(.horizontal, 6)
            }
            // A new tab starts at its top.
            .id(model.tab)
        }
    }

    private func tile(_ sticker: KeyboardSticker, size: CGFloat) -> some View {
        Button { model.copy(sticker) } label: {
            picture(sticker.id, size: size)
                .overlay(alignment: .bottomTrailing) {
                    if sticker.animated {
                        Image(systemName: "play.circle.fill").font(.caption2).foregroundStyle(.secondary)
                    }
                }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(sticker.label)
        .accessibilityHint("Copies the sticker")
    }

    @ViewBuilder
    private func picture(_ id: String, size: CGFloat) -> some View {
        if let folder = model.folder {
            StickerPicture(url: folder.file(for: id), thumbnails: model.thumbnails, size: size)
        }
    }

    // MARK: Search

    private var searchRow: some View {
        HStack(spacing: 6) {
            Text(model.query.isEmpty ? "Search stickers" : model.query)
                .font(.footnote)
                .foregroundStyle(model.query.isEmpty ? Color.secondary : Color.primary)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 12)
                .frame(height: 30)
                .background(Capsule().fill(Color(uiColor: .systemGray5)))
            Button { model.mode = .stickers } label: {
                Image(systemName: "xmark").frame(width: 34, height: 30)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Close search")
        }
        .padding(.horizontal, 6)
    }

    @ViewBuilder
    private var results: some View {
        let stickers = model.found
        if stickers.isEmpty {
            Text("No sticker with those words. Try one shorter word.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 4) {
                    ForEach(stickers) { tile($0, size: model.compact ? 48 : 64) }
                }
                .padding(.horizontal, 6)
            }
            .frame(maxHeight: .infinity)
        }
    }

    // MARK: Bottom row

    private var bottomRow: some View {
        HStack(spacing: 5) {
            if model.needsGlobe {
                GlobeKey(controller: model.controller).frame(width: 40, height: rowHeight)
            }
            if model.mode == .stickers {
                KeyButton(title: "ABC", height: rowHeight) { model.mode = .typing }.frame(width: 52)
                KeyButton(symbol: "magnifyingglass", label: "Search stickers", height: rowHeight) { model.search() }.frame(width: 44)
            } else {
                KeyButton(symbol: "face.smiling", label: "Stickers", height: rowHeight) { model.mode = .stickers }.frame(width: 52)
            }
            KeyButton(title: "space", height: rowHeight) { model.insert(" ") }
            if model.mode == .stickers {
                KeyButton(symbol: "delete.left", label: "Delete", height: rowHeight) { model.backspace() }
                    .buttonRepeatBehavior(.enabled)
                    .frame(width: 44)
            }
            if model.mode != .search {
                KeyButton(title: "return", height: rowHeight) { model.insert("\n") }.frame(width: 70)
            }
        }
        .padding(.horizontal, 5)
    }

    @ViewBuilder
    private var notice: some View {
        if let text = model.notice {
            Text(text)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Color(uiColor: .systemBackground))
                .multilineTextAlignment(.center)
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 12).fill(Color(uiColor: .label)))
                .padding(8)
                .allowsHitTesting(false)
        }
    }
}

/// Loads its small picture when it appears and lets go of it when it scrolls away.
private struct StickerPicture: View {
    let url: URL
    let thumbnails: Thumbnails
    let size: CGFloat
    @State private var image: UIImage? = nil

    var body: some View {
        ZStack {
            Color.clear
            if let image {
                Image(uiImage: image).resizable().scaledToFit()
            }
        }
        .frame(width: size, height: size)
        .contentShape(Rectangle())
        .task(id: url) { image = await thumbnails.image(at: url, pixels: Int(size * 2)) }
        .onDisappear { image = nil }
    }
}

/// Letters for search and for short replies, so the keyboard also types without Full Access.
private struct LetterPad: View {
    let keyHeight: CGFloat
    /// Adds the shift and 123 keys.
    let symbols: Bool
    let insert: (String) -> Void
    let backspace: () -> Void

    @State private var capital = false
    @State private var numbers = false

    private static let letters = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    private static let signs = ["1234567890", "-/:;()&@\"", ".,?!'#%+"]

    var body: some View {
        let rows = numbers ? Self.signs : Self.letters
        VStack(spacing: 5) {
            keys(rows[0])
            keys(rows[1]).padding(.horizontal, 14)
            HStack(spacing: 5) {
                if symbols {
                    KeyButton(symbol: capital ? "shift.fill" : "shift", label: "Shift", height: keyHeight) { capital.toggle() }
                        .frame(width: 38)
                        .disabled(numbers)
                    KeyButton(title: numbers ? "abc" : "123", height: keyHeight) { numbers.toggle() }.frame(width: 42)
                }
                keys(rows[2])
                KeyButton(symbol: "delete.left", label: "Delete", height: keyHeight, action: backspace)
                    .buttonRepeatBehavior(.enabled)
                    .frame(width: 42)
            }
        }
        .padding(.horizontal, 5)
    }

    private func keys(_ row: String) -> some View {
        HStack(spacing: 5) {
            ForEach(row.map(String.init), id: \.self) { key in
                let text = capital && !numbers ? key.uppercased() : key
                KeyButton(title: text, height: keyHeight) {
                    insert(text)
                    capital = false
                }
            }
        }
    }
}

private struct KeyButton: View {
    var title: String?
    var symbol: String?
    var label: String?
    let height: CGFloat
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Group {
                if let symbol { Image(systemName: symbol) } else { Text(title ?? "").lineLimit(1).minimumScaleFactor(0.7) }
            }
            .font(.callout)
            .foregroundStyle(Color(uiColor: .label))
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .background(RoundedRectangle(cornerRadius: 6).fill(Color(uiColor: .systemGray4)))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label ?? title ?? "")
    }
}

/// Apple's own behaviour: a tap goes to the next keyboard, holding lists them all. It needs the real touch events.
private struct GlobeKey: UIViewRepresentable {
    /// Weak: the controller owns this view.
    weak var controller: UIInputViewController?

    func makeUIView(context: Context) -> UIButton {
        let button = UIButton(type: .system)
        button.setImage(UIImage(systemName: "globe"), for: .normal)
        button.tintColor = .label
        button.accessibilityLabel = "Next keyboard"
        if let controller {
            button.addTarget(controller, action: #selector(UIInputViewController.handleInputModeList(from:with:)), for: .allTouchEvents)
        }
        return button
    }

    func updateUIView(_ button: UIButton, context: Context) {}
}
