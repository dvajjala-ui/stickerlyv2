import SwiftUI
import UIKit

/// "StickerDock" in the share sheet: keeps the shared message or screenshot for the reply finder, then says to open
/// the app. A share extension may not open its app: Apple supports `NSExtensionContext.open` only for Today widgets
/// and iMessage apps.
final class ShareViewController: UIViewController {
    private let state = ShareState()

    override func viewDidLoad() {
        super.viewDidLoad()
        let host = UIHostingController(rootView: ShareView(state: state) { [weak self] in
            self?.extensionContext?.completeRequest(returningItems: nil, completionHandler: nil)
        })
        host.view.translatesAutoresizingMaskIntoConstraints = false
        addChild(host)
        view.addSubview(host.view)
        NSLayoutConstraint.activate([
            host.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            host.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            host.view.topAnchor.constraint(equalTo: view.topAnchor),
            host.view.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
        host.didMove(toParent: self)

        let items = (extensionContext?.inputItems ?? []).compactMap { $0 as? NSExtensionItem }
        Task { state.result = await ReplyInbox.save(items) }
    }
}

@MainActor
final class ShareState: ObservableObject {
    @Published var result = ReplyInbox.Result.saving
}

private struct ShareView: View {
    @ObservedObject var state: ShareState
    let done: () -> Void

    var body: some View {
        VStack(spacing: 20) {
            Spacer()
            switch state.result {
            case .saving:
                ProgressView()
                message("Saving", nil)
            case .saved:
                Image(systemName: "checkmark.circle.fill").font(.largeTitle)
                message("Saved", "Open StickerDock now to find stickers for your reply.")
            case .unavailable:
                message("Not saved", "This copy of StickerDock can't receive shared items. Open StickerDock and add the text or screenshot in its reply finder.")
            case .failed:
                message("Not saved", "Share one picture or some text and try again.")
            }
            Spacer()
            Button(action: done) {
                Text("Done").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 6)
            }
            .buttonStyle(.borderedProminent)
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(uiColor: .systemBackground))
    }

    private func message(_ title: String, _ detail: String?) -> some View {
        VStack(spacing: 8) {
            Text(title).font(.title2.bold())
            if let detail { Text(detail).foregroundStyle(.secondary).multilineTextAlignment(.center) }
        }
        .accessibilityElement(children: .combine)
    }
}
