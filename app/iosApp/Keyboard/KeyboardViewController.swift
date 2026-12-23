import SwiftUI
import UIKit

/// StickerDock's keyboard: iOS lets no keyboard put a picture into a chat, so a tap copies the sticker and the user
/// pastes it. Native and small on purpose: the shared Compose UI alone would go past a keyboard's memory limit.
final class KeyboardViewController: UIInputViewController {
    private let model = KeyboardModel()
    private var height: NSLayoutConstraint?

    override func viewDidLoad() {
        super.viewDidLoad()
        model.controller = self

        let host = UIHostingController(rootView: KeyboardView(model: model))
        host.safeAreaRegions = []
        host.view.backgroundColor = .clear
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

        // Below required: iOS sets its own height for a moment while the keyboard opens or turns.
        let height = view.heightAnchor.constraint(equalToConstant: 300)
        height.priority = UILayoutPriority(999)
        height.isActive = true
        self.height = height
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        model.reload()
    }

    override func viewWillLayoutSubviews() {
        super.viewWillLayoutSubviews()
        let compact = traitCollection.verticalSizeClass == .compact
        let wanted: CGFloat = compact ? 220 : 300
        if let height, height.constant != wanted { height.constant = wanted }
        if model.compact != compact { model.compact = compact }
        if model.needsGlobe != needsInputModeSwitchKey { model.needsGlobe = needsInputModeSwitchKey }
    }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        // Some chats ask for a dark keyboard while the phone is light; otherwise follow the phone.
        let style: UIUserInterfaceStyle = textDocumentProxy.keyboardAppearance == UIKeyboardAppearance.dark ? .dark : .unspecified
        if overrideUserInterfaceStyle != style { overrideUserInterfaceStyle = style }
    }

    override func didReceiveMemoryWarning() {
        super.didReceiveMemoryWarning()
        model.thumbnails.clear()
    }
}
