import UIKit
import Proto

/// 长按常驻条的系统菜单 (UIContextMenuInteraction, 照 Apple Music): 上面一张预览卡 (点了进详情页), 下面菜单 (顶上一排小按钮、再往下几段)。
/// 内容由 Compose 那边算好推过来 ([update]); 菜单开着时推来新的就原地刷新 (updateVisibleMenu), 网络检测结果、后台任务进度这类边开着边变的靠它。
/// 按住的反馈、背景压暗、玻璃、展开动画、震动都是系统的。
final class AccessoryMenuPresenter: NSObject, UIContextMenuInteractionDelegate {
    private let controller: ProtoController
    private let artImage: () -> UIImage?
    /// 常驻条连同系统给的玻璃外壳 (按下去时那颗起点用, 见 [previewMode])。
    private let shell: () -> UIView
    private lazy var interaction = UIContextMenuInteraction(delegate: self)
    private var model: AccessoryMenu?
    private var visible = false

    /// 按下去时那颗起点画什么 (试验): 0 系统默认、1 连同玻璃外壳、2 只有常驻条里的内容。
    var previewMode = 0

    init(controller: ProtoController, artImage: @escaping () -> UIImage?, shell: @escaping () -> UIView) {
        self.controller = controller
        self.artImage = artImage
        self.shell = shell
    }

    func attach(to view: UIView) {
        if interaction.view !== view { view.addInteraction(interaction) }
    }

    func detach() {
        interaction.view?.removeInteraction(interaction)
    }

    func update(_ model: AccessoryMenu) {
        self.model = model
        guard visible else { return }
        interaction.updateVisibleMenu { [weak self] menu in
            guard let self else { return menu }
            return menu.replacingChildren(self.children())
        }
    }

    // MARK: 菜单内容

    private func children() -> [UIMenuElement] {
        guard let model else { return [] }
        var out: [UIMenuElement] = []
        if !model.topRow.isEmpty {
            // 顶上一排: 图标在上、字在下 (同 Apple Music 的添加 / 喜爱 / 共享)
            let row = UIMenu(title: "", options: .displayInline, children: model.topRow.map(action))
            row.preferredElementSize = .medium
            out.append(row)
        }
        for section in model.sections where !section.isEmpty {
            out.append(UIMenu(title: "", options: .displayInline, children: section.map(action)))
        }
        return out
    }

    private func action(_ item: AccessoryMenuItem) -> UIAction {
        var attributes: UIMenuElement.Attributes = []
        if item.destructive { attributes.insert(.destructive) }
        if item.keepsOpen { attributes.insert(.keepsMenuPresented) }
        if item.disabled { attributes.insert(.disabled) }
        let key = item.key
        let action = UIAction(title: item.title, image: UIImage(systemName: item.symbol), identifier: UIAction.Identifier(key), attributes: attributes) { [weak self] _ in
            self?.controller.accessoryMenuAction(key: key)
        }
        action.subtitle = item.subtitle
        return action
    }

    // MARK: UIContextMenuInteractionDelegate

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
        guard model != nil else { return nil }
        return UIContextMenuConfiguration(
            identifier: nil,
            previewProvider: { [weak self] in self?.makePreview() },
            actionProvider: { [weak self] _ in UIMenu(children: self?.children() ?? []) }
        )
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willDisplayMenuFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
        visible = true
        controller.accessoryMenuWillShow()
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willEndFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
        visible = false
        controller.accessoryMenuDidHide()
    }

    /// 点了预览卡: 菜单收起后进详情页。
    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration, animator: any UIContextMenuInteractionCommitAnimating) {
        animator.preferredCommitStyle = .dismiss
        animator.addCompletion { [weak self] in self?.controller.accessoryPreviewTapped() }
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, previewForHighlightingMenuWithConfiguration configuration: UIContextMenuConfiguration) -> UITargetedPreview? {
        targetedPreview()
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, previewForDismissingMenuWithConfiguration configuration: UIContextMenuConfiguration) -> UITargetedPreview? {
        targetedPreview()
    }

    /// 按下去、收回来时那颗起点: 常驻条的胶囊 (连同玻璃外壳或只有内容); 0 交给系统。
    private func targetedPreview() -> UITargetedPreview? {
        guard previewMode != 0, let content = interaction.view, content.window != nil else { return nil }
        let view = previewMode == 1 ? shell() : content
        let parameters = UIPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: view.bounds, cornerRadius: view.bounds.height / 2)
        parameters.backgroundColor = .clear
        return UITargetedPreview(view: view, parameters: parameters)
    }

    private func makePreview() -> UIViewController? {
        guard let model else { return nil }
        return NowPlayingPreviewController(image: artImage(), title: model.title, lines: model.lines)
    }
}

/// 菜单上面那张预览卡 (照 Apple Music 的: 白底、左边大方图、番名与几行小字、右边一个 ›)。
final class NowPlayingPreviewController: UIViewController {
    private let image: UIImage?
    private let titleText: String
    private let lines: [String]

    init(image: UIImage?, title: String, lines: [String]) {
        self.image = image
        self.titleText = title
        self.lines = lines
        super.init(nibName: nil, bundle: nil)
        // 宽同 Apple Music (屏宽减约 51), 高 124
        let width = min(UIScreen.main.bounds.width - 51, 380)
        preferredContentSize = CGSize(width: width, height: 124)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground

        let art = UIImageView(image: image)
        art.contentMode = .scaleAspectFill
        art.backgroundColor = .tertiarySystemFill
        art.layer.cornerRadius = 12
        art.layer.cornerCurve = .continuous
        art.clipsToBounds = true
        art.translatesAutoresizingMaskIntoConstraints = false

        let title = UILabel()
        title.text = titleText
        title.font = .systemFont(ofSize: 17, weight: .semibold)
        title.textColor = .label
        let texts = UIStackView(arrangedSubviews: [title] + lines.map { line in
            let label = UILabel()
            label.text = line
            label.font = .systemFont(ofSize: 15)
            label.textColor = .secondaryLabel
            return label
        })
        texts.axis = .vertical
        texts.spacing = 2
        texts.translatesAutoresizingMaskIntoConstraints = false

        let chevron = UIImageView(image: UIImage(systemName: "chevron.right", withConfiguration: UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)))
        chevron.tintColor = .tertiaryLabel
        chevron.translatesAutoresizingMaskIntoConstraints = false
        chevron.setContentHuggingPriority(.required, for: .horizontal)

        for subview in [art, texts, chevron] { view.addSubview(subview) }
        NSLayoutConstraint.activate([
            art.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 16),
            art.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            art.widthAnchor.constraint(equalToConstant: 92),
            art.heightAnchor.constraint(equalToConstant: 92),
            texts.leadingAnchor.constraint(equalTo: art.trailingAnchor, constant: 16),
            texts.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            texts.trailingAnchor.constraint(lessThanOrEqualTo: chevron.leadingAnchor, constant: -12),
            chevron.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -16),
            chevron.centerYAnchor.constraint(equalTo: view.centerYAnchor),
        ])
    }
}
