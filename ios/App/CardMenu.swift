import UIKit
import Proto

/// 长按卡片出系统的菜单 (同别家 app: 卡片抬起成一张预览、背景变糊、下面液态玻璃菜单)。卡片是 Compose 画的, 不是一个个原生视图,
/// 所以整页挂一个 UIContextMenuInteraction (挂在哪由页面顶上切, 见 RootViewController.cardMenuHostChanged), 长按时按位置问 Compose
/// 是哪张卡 (ProtoController.cardAt): 不在卡上不出菜单, 照常交给 Compose。
/// 抬起与落回用一张同样的渐变卡摆在卡片原来的位置 (UIPreviewTarget, 不用在视图层级里); 抬起后的预览另画 (CardPreviewController), 点它进详情页。
final class CardMenuDelegate: NSObject, UIContextMenuInteractionDelegate {
    private let controller: ProtoController
    weak var composeView: UIView?
    private var card: ProtoCard?

    init(controller: ProtoController) {
        self.controller = controller
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
        guard let compose = composeView, let view = interaction.view else { return nil }
        let point = view.convert(location, to: compose)
        guard let card = controller.cardAt(x: Double(point.x), y: Double(point.y)) else { return nil }
        self.card = card
        let index = card.index
        let controller = self.controller
        return UIContextMenuConfiguration(
            identifier: NSNumber(value: index),
            previewProvider: { CardPreviewController(card: card) },
            actionProvider: { _ in
                let details = UIAction(title: "查看详情", image: UIImage(systemName: "info.circle")) { _ in
                    controller.cardMenuAction(index: index, key: "details")
                }
                let collect = UIMenu(
                    title: "收藏",
                    image: UIImage(systemName: "heart"),
                    children: ["想看", "在看", "看过", "搁置", "抛弃"].map { name in
                        UIAction(title: name, state: name == "在看" ? .on : .off) { _ in
                            controller.cardMenuAction(index: index, key: "collect:\(name)")
                        }
                    }
                )
                let remove = UIAction(title: "取消收藏", image: UIImage(systemName: "trash"), attributes: .destructive) { _ in
                    controller.cardMenuAction(index: index, key: "remove")
                }
                return UIMenu(children: [details, collect, remove])
            }
        )
    }

    func contextMenuInteraction(
        _ interaction: UIContextMenuInteraction,
        configuration: UIContextMenuConfiguration,
        highlightPreviewForItemWithIdentifier identifier: NSCopying
    ) -> UITargetedPreview? {
        targetedPreview()
    }

    func contextMenuInteraction(
        _ interaction: UIContextMenuInteraction,
        configuration: UIContextMenuConfiguration,
        dismissalPreviewForItemWithIdentifier identifier: NSCopying
    ) -> UITargetedPreview? {
        targetedPreview()
    }

    /// 点了抬起后的预览: 预览放大过去, 进详情页
    func contextMenuInteraction(
        _ interaction: UIContextMenuInteraction,
        willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration,
        animator: UIContextMenuInteractionCommitAnimating
    ) {
        guard let index = card?.index else { return }
        let controller = self.controller
        animator.preferredCommitStyle = .pop
        animator.addCompletion { controller.cardMenuAction(index: index, key: "details") }
    }

    /// 卡片原来那个位置的一张同样的渐变卡 (Compose 视图里的坐标), 抬起 / 落回从它开始
    private func targetedPreview() -> UITargetedPreview? {
        guard let card, let compose = composeView else { return nil }
        let frame = CGRect(x: card.x, y: card.y, width: card.width, height: card.height)
        let snapshot = GradientCardView(card: card, showsTitle: true)
        snapshot.frame = CGRect(origin: .zero, size: frame.size)
        let parameters = UIPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: snapshot.bounds, cornerRadius: 18)
        let target = UIPreviewTarget(container: compose, center: CGPoint(x: frame.midX, y: frame.midY))
        return UITargetedPreview(view: snapshot, parameters: parameters, target: target)
    }
}

/// 一张渐变卡 (同 Compose 那边的卡片配色), [showsTitle] 时左边留出方块位置写标题
final class GradientCardView: UIView {
    private let gradient = CAGradientLayer()

    init(card: ProtoCard, showsTitle: Bool) {
        super.init(frame: .zero)
        gradient.colors = [UIColor(argb: card.colorStart).cgColor, UIColor(argb: card.colorEnd).cgColor]
        gradient.startPoint = CGPoint(x: 0, y: 0)
        gradient.endPoint = CGPoint(x: 1, y: 1)
        layer.addSublayer(gradient)
        layer.cornerRadius = 18
        clipsToBounds = true
        if showsTitle {
            let label = UILabel()
            label.text = card.title
            label.textColor = .white
            label.font = .systemFont(ofSize: 19, weight: .semibold)
            label.translatesAutoresizingMaskIntoConstraints = false
            addSubview(label)
            NSLayoutConstraint.activate([
                label.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 114),
                label.centerYAnchor.constraint(equalTo: centerYAnchor),
            ])
        }
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        gradient.frame = bounds
    }
}

/// 抬起后的预览 (照别家 app: 白底圆角, 左边封面、右边标题与一行小字)
final class CardPreviewController: UIViewController {
    private let card: ProtoCard

    init(card: ProtoCard) {
        self.card = card
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let art = GradientCardView(card: card, showsTitle: false)
        art.layer.cornerRadius = 12
        let title = UILabel()
        title.text = card.title
        title.font = .systemFont(ofSize: 20, weight: .bold)
        title.numberOfLines = 2
        let subtitle = UILabel()
        subtitle.text = card.subtitle
        subtitle.font = .systemFont(ofSize: 14)
        subtitle.textColor = .secondaryLabel
        subtitle.numberOfLines = 3
        let texts = UIStackView(arrangedSubviews: [title, subtitle])
        texts.axis = .vertical
        texts.spacing = 8
        let row = UIStackView(arrangedSubviews: [art, texts])
        row.axis = .horizontal
        row.spacing = 16
        row.alignment = .center
        row.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(row)
        NSLayoutConstraint.activate([
            art.widthAnchor.constraint(equalToConstant: 96),
            art.heightAnchor.constraint(equalToConstant: 128),
            row.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 18),
            row.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -18),
            row.centerYAnchor.constraint(equalTo: view.centerYAnchor),
        ])
        preferredContentSize = CGSize(width: 340, height: 164)
    }
}

extension UIColor {
    /// 0xAARRGGBB
    convenience init(argb: Int64) {
        let value = UInt32(truncatingIfNeeded: argb)
        self.init(
            red: CGFloat((value >> 16) & 0xFF) / 255,
            green: CGFloat((value >> 8) & 0xFF) / 255,
            blue: CGFloat(value & 0xFF) / 255,
            alpha: CGFloat((value >> 24) & 0xFF) / 255
        )
    }
}
