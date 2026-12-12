import UIKit
import Proto

/// 拖动测试页: 长按卡片出系统菜单, 手指不松接着拖出去 (拖到下面的框里, 或别的 app)。顶上切几种挂法, 每一步系统做了什么写进下面的日志,
/// 看拖不起来卡在哪一步、跟哪种挂法有关 (Izuko 正式版 = 第 6 种)。
struct DragLabPreset {
    enum Host { case nativeCards, nativeWhole, compose, composeWrapped }
    let title: String
    let host: Host
    var menu = true
    var customPreview = false
    var helpers = false
    var stripComposeDrag = false
}

final class DragLabViewController: UIViewController, UIContextMenuInteractionDelegate, UIDragInteractionDelegate,
    UIDropInteractionDelegate, UIGestureRecognizerDelegate, DragLabListener {

    private let presets: [DragLabPreset] = [
        DragLabPreset(title: "1 原生卡片 (每张卡一个原生视图)", host: .nativeCards),
        DragLabPreset(title: "2 原生卡片 + 自定义预览", host: .nativeCards, customPreview: true),
        DragLabPreset(title: "3 原生整页 (一个视图按位置找卡)", host: .nativeWhole),
        DragLabPreset(title: "4 Compose", host: .compose),
        DragLabPreset(title: "5 Compose + 自定义预览", host: .compose, customPreview: true),
        DragLabPreset(title: "6 Compose + 自定义预览 + 两个辅助手势 (= 正式版)", host: .compose, customPreview: true, helpers: true),
        DragLabPreset(title: "7 Compose, 去掉 Compose 自带的拖放", host: .compose, stripComposeDrag: true),
        DragLabPreset(title: "8 Compose 外面套一层原生视图, 挂在外层", host: .composeWrapped),
        DragLabPreset(title: "9 Compose 只挂拖放 (没有菜单)", host: .compose, menu: false),
    ]
    private var current = 0

    private let picker = UIButton(configuration: .tinted())
    private let stage = UIView()
    private let dropZone = UILabel()
    private let logView = UITextView()
    private var lines: [String] = []

    private var composeController: UIViewController?
    private var composeView: UIView?
    private var cardViews: [LabCardView] = []
    /// 我们挂上去的交互 (去掉 Compose 自带拖放时跳过它们)
    private var ours: [UIInteraction] = []
    private var menuHit: Hit?
    private var dragHit: Hit?
    private var lifted = false

    private struct Hit {
        let index: Int
        /// 卡片在交互所在视图里的框
        let rect: CGRect
    }

    // MARK: 两个辅助手势 (同正式版)

    private lazy var scrollWatch: UIPanGestureRecognizer = {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(fingerDragged(_:)))
        pan.cancelsTouchesInView = false
        pan.delaysTouchesBegan = false
        pan.delaysTouchesEnded = false
        pan.delegate = self
        return pan
    }()

    private lazy var liftClaim: LabLiftClaimGestureRecognizer = {
        let claim = LabLiftClaimGestureRecognizer(target: nil, action: nil)
        claim.isLifted = { [weak self] in self?.lifted ?? false }
        claim.onBegan = { [weak self] in self?.log("辅助手势: 抬着时手指挪了, 认下") }
        claim.delegate = self
        return claim
    }()

    @objc private func fingerDragged(_ pan: UIPanGestureRecognizer) {
        if pan.state == .began { log("辅助手势: 看到手指拖起来") }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        guard gestureRecognizer === liftClaim, let root = gestureRecognizer.view, let other = otherGestureRecognizer.view else { return true }
        return !(other !== root && other.isDescendant(of: root))
    }

    // MARK: 页面

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        DragLab.shared.listener = self

        picker.showsMenuAsPrimaryAction = true
        picker.configuration?.titleLineBreakMode = .byTruncatingTail
        let old = UIButton(configuration: .plain())
        old.configuration?.title = "底栏原型"
        old.addAction(UIAction { [weak self] _ in self?.view.window?.rootViewController = RootViewController() }, for: .touchUpInside)

        dropZone.text = "拖到这里放下"
        dropZone.textAlignment = .center
        dropZone.numberOfLines = 2
        dropZone.font = .systemFont(ofSize: 15, weight: .medium)
        dropZone.textColor = .secondaryLabel
        dropZone.layer.borderWidth = 2
        dropZone.layer.borderColor = UIColor.systemBlue.cgColor
        dropZone.layer.cornerRadius = 14
        dropZone.isUserInteractionEnabled = true
        dropZone.addInteraction(UIDropInteraction(delegate: self))

        logView.isEditable = false
        logView.font = .monospacedSystemFont(ofSize: 11, weight: .regular)
        logView.backgroundColor = .secondarySystemBackground
        logView.layer.cornerRadius = 10

        stage.clipsToBounds = true
        for v in [picker, old, stage, dropZone, logView] as [UIView] {
            v.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(v)
        }
        let guide = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            picker.topAnchor.constraint(equalTo: guide.topAnchor, constant: 6),
            picker.leadingAnchor.constraint(equalTo: guide.leadingAnchor, constant: 12),
            picker.trailingAnchor.constraint(equalTo: old.leadingAnchor, constant: -6),
            picker.heightAnchor.constraint(equalToConstant: 40),
            old.centerYAnchor.constraint(equalTo: picker.centerYAnchor),
            old.trailingAnchor.constraint(equalTo: guide.trailingAnchor, constant: -8),
            old.widthAnchor.constraint(equalToConstant: 88),

            stage.topAnchor.constraint(equalTo: picker.bottomAnchor, constant: 6),
            stage.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            stage.trailingAnchor.constraint(equalTo: view.trailingAnchor),

            dropZone.topAnchor.constraint(equalTo: stage.bottomAnchor, constant: 8),
            dropZone.leadingAnchor.constraint(equalTo: guide.leadingAnchor, constant: 12),
            dropZone.trailingAnchor.constraint(equalTo: guide.trailingAnchor, constant: -12),
            dropZone.heightAnchor.constraint(equalToConstant: 64),

            logView.topAnchor.constraint(equalTo: dropZone.bottomAnchor, constant: 8),
            logView.leadingAnchor.constraint(equalTo: guide.leadingAnchor, constant: 12),
            logView.trailingAnchor.constraint(equalTo: guide.trailingAnchor, constant: -12),
            logView.heightAnchor.constraint(equalToConstant: 200),
            logView.bottomAnchor.constraint(equalTo: guide.bottomAnchor, constant: -4),
        ])
        log("长按卡片, 菜单出来后手指别松, 拖到上面的蓝框里; 每种挂法都试一次 (也试试按住不等菜单直接拖)")
        apply(0)
    }

    private func rebuildPicker() {
        picker.configuration?.title = presets[current].title
        picker.menu = UIMenu(children: presets.enumerated().map { index, preset in
            UIAction(title: preset.title, state: index == current ? .on : .off) { [weak self] _ in self?.apply(index) }
        })
    }

    private func apply(_ index: Int) {
        current = index
        rebuildPicker()
        teardown()
        let preset = presets[index]
        log("———— \(preset.title)")
        switch preset.host {
        case .nativeCards, .nativeWhole:
            let list = makeNativeList()
            pin(list, in: stage)
            if preset.host == .nativeCards {
                cardViews.forEach { attach(to: $0, preset: preset) }
            } else {
                attach(to: list, preset: preset)
            }
        case .compose, .composeWrapped:
            let controller = DragLab.shared.viewController()
            addChild(controller)
            let host: UIView
            if preset.host == .composeWrapped {
                host = UIView()
                pin(host, in: stage)
                pin(controller.view, in: host)
            } else {
                host = controller.view
                pin(host, in: stage)
            }
            controller.didMove(toParent: self)
            composeController = controller
            composeView = controller.view
            // Compose 里面的视图出来以后再数它自带的拖放 (要去掉的先去掉再挂我们的)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
                guard let self, self.composeView === controller.view else { return }
                self.reportComposeDrag(in: controller.view, strip: preset.stripComposeDrag)
                self.attach(to: host, preset: preset)
            }
        }
    }

    private func teardown() {
        scrollWatch.view?.removeGestureRecognizer(scrollWatch)
        liftClaim.view?.removeGestureRecognizer(liftClaim)
        ours.forEach { $0.view?.removeInteraction($0) }
        ours = []
        if let controller = composeController {
            controller.willMove(toParent: nil)
            controller.view.removeFromSuperview()
            controller.removeFromParent()
        }
        composeController = nil
        composeView = nil
        cardViews = []
        stage.subviews.forEach { $0.removeFromSuperview() }
        menuHit = nil
        dragHit = nil
        lifted = false
    }

    private func attach(to view: UIView, preset: DragLabPreset) {
        let drag = UIDragInteraction(delegate: self)
        drag.isEnabled = true
        view.addInteraction(drag)
        ours.append(drag)
        if preset.menu {
            let menu = UIContextMenuInteraction(delegate: self)
            view.addInteraction(menu)
            ours.append(menu)
        }
        if preset.helpers {
            view.addGestureRecognizer(scrollWatch)
            view.addGestureRecognizer(liftClaim)
        }
    }

    private func reportComposeDrag(in root: UIView, strip: Bool) {
        var found: [(UIView, UIInteraction)] = []
        func walk(_ v: UIView) {
            for i in v.interactions where (i is UIDragInteraction || i is UIDropInteraction) && !ours.contains(where: { $0 === i }) {
                found.append((v, i))
            }
            v.subviews.forEach(walk)
        }
        walk(root)
        let drags = found.compactMap { $0.1 as? UIDragInteraction }
        log("Compose 自带: 拖 \(drags.count) 个 (开着 \(drags.filter(\.isEnabled).count)), 放 \(found.count - drags.count) 个")
        if strip {
            found.forEach { $0.0.removeInteraction($0.1) }
            log("已去掉 Compose 自带的 \(found.count) 个")
        }
    }

    private func makeNativeList() -> UIScrollView {
        let scroll = UIScrollView()
        scroll.alwaysBounceVertical = true
        scroll.backgroundColor = UIColor(white: 0.06, alpha: 1)
        let stack = UIStackView()
        stack.axis = .vertical
        stack.spacing = 12
        stack.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor, constant: 14),
            stack.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -14),
            stack.leadingAnchor.constraint(equalTo: scroll.frameLayoutGuide.leadingAnchor, constant: 16),
            stack.trailingAnchor.constraint(equalTo: scroll.frameLayoutGuide.trailingAnchor, constant: -16),
        ])
        for index in 0..<40 {
            let card = LabCardView(index: index)
            card.heightAnchor.constraint(equalToConstant: 96).isActive = true
            card.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(nativeCardTapped(_:))))
            stack.addArrangedSubview(card)
            cardViews.append(card)
        }
        return scroll
    }

    @objc private func nativeCardTapped(_ tap: UITapGestureRecognizer) {
        if let card = tap.view as? LabCardView { log("点了卡片 \(card.index + 1)") }
    }

    func cardClicked(index: Int32) {
        log("点了卡片 \(index + 1) (Compose)")
    }

    private func pin(_ child: UIView, in parent: UIView) {
        child.translatesAutoresizingMaskIntoConstraints = false
        parent.addSubview(child)
        NSLayoutConstraint.activate([
            child.topAnchor.constraint(equalTo: parent.topAnchor),
            child.bottomAnchor.constraint(equalTo: parent.bottomAnchor),
            child.leadingAnchor.constraint(equalTo: parent.leadingAnchor),
            child.trailingAnchor.constraint(equalTo: parent.trailingAnchor),
        ])
    }

    private func log(_ text: String) {
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm:ss.SS"
        lines.append("\(formatter.string(from: Date())) \(text)")
        if lines.count > 200 { lines.removeFirst(lines.count - 200) }
        logView.text = lines.joined(separator: "\n")
        logView.layoutIfNeeded()
        let bottom = max(0, logView.contentSize.height - logView.bounds.height)
        logView.setContentOffset(CGPoint(x: 0, y: bottom), animated: false)
    }

    // MARK: 按位置找卡

    private func hit(in view: UIView, at point: CGPoint) -> Hit? {
        if let card = view as? LabCardView { return Hit(index: card.index, rect: card.bounds) }
        if let compose = composeView {
            let p = view.convert(point, to: compose)
            guard let card = DragLab.shared.cardAt(x: Double(p.x), y: Double(p.y)) else { return nil }
            let rect = compose.convert(CGRect(x: card.x, y: card.y, width: card.width, height: card.height), to: view)
            return Hit(index: Int(card.index), rect: rect)
        }
        for card in cardViews {
            let rect = card.convert(card.bounds, to: view)
            if rect.contains(point) { return Hit(index: card.index, rect: rect) }
        }
        return nil
    }

    private func snapshot(_ hit: Hit, in view: UIView) -> UIView? {
        let shot = view.resizableSnapshotView(from: hit.rect, afterScreenUpdates: false, withCapInsets: .zero)
        shot?.frame = CGRect(origin: .zero, size: hit.rect.size)
        return shot
    }

    private func targetedPreview(in interaction: UIContextMenuInteraction) -> UITargetedPreview? {
        guard let hit = menuHit, let view = interaction.view, let shot = snapshot(hit, in: view) else { return nil }
        let parameters = UIPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: shot.bounds, cornerRadius: 18)
        parameters.backgroundColor = .clear
        let target = UIPreviewTarget(container: view, center: CGPoint(x: hit.rect.midX, y: hit.rect.midY))
        return UITargetedPreview(view: shot, parameters: parameters, target: target)
    }

    // MARK: 菜单

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
        guard let view = interaction.view, let hit = hit(in: view, at: location) else {
            log("长按: 不在卡上, 不出菜单")
            return nil
        }
        menuHit = hit
        let number = hit.index + 1
        log("长按卡片 \(number): 要出菜单")
        let custom = presets[current].customPreview
        return UIContextMenuConfiguration(
            identifier: NSNumber(value: hit.index),
            previewProvider: custom ? { LabPreviewController(number: number) } : nil,
            actionProvider: { [weak self] _ in
                UIMenu(children: [
                    UIAction(title: "分享…", image: UIImage(systemName: "square.and.arrow.up")) { _ in self?.share(number) },
                    UIAction(title: "想看", image: UIImage(systemName: "heart")) { _ in self?.log("菜单: 想看") },
                ])
            }
        )
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configuration: UIContextMenuConfiguration, highlightPreviewForItemWithIdentifier identifier: any NSCopying) -> UITargetedPreview? {
        targetedPreview(in: interaction)
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configuration: UIContextMenuConfiguration, dismissalPreviewForItemWithIdentifier identifier: any NSCopying) -> UITargetedPreview? {
        targetedPreview(in: interaction)
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willDisplayMenuFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
        lifted = true
        log("菜单出来了 (手指别松, 接着拖)")
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willEndFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
        lifted = false
        log("菜单收起")
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration, animator: any UIContextMenuInteractionCommitAnimating) {
        log("点了预览")
    }

    private func share(_ number: Int) {
        log("菜单: 分享")
        let text = "卡片 \(number)"
        var items: [Any] = [text]
        if let url = URL(string: "https://bgm.tv/subject/\(1000 + number)") { items.append(url) }
        present(UIActivityViewController(activityItems: items, applicationActivities: nil), animated: true)
    }

    // MARK: 拖出去

    func dragInteraction(_ interaction: UIDragInteraction, itemsForBeginning session: any UIDragSession) -> [UIDragItem] {
        guard let view = interaction.view else { return [] }
        guard let hit = hit(in: view, at: session.location(in: view)) else {
            log("① 系统来要拖的内容: 不在卡上, 不拖")
            return []
        }
        dragHit = hit
        let number = hit.index + 1
        log("① 系统来要拖的内容: 卡片 \(number)")
        let provider = NSItemProvider(object: "卡片 \(number) https://bgm.tv/subject/\(1000 + number)" as NSString)
        if let url = URL(string: "https://bgm.tv/subject/\(1000 + number)") {
            provider.registerObject(url as NSURL, visibility: .all)
        }
        return [UIDragItem(itemProvider: provider)]
    }

    func dragInteraction(_ interaction: UIDragInteraction, previewForLifting item: UIDragItem, session: any UIDragSession) -> UITargetedDragPreview? {
        guard let hit = dragHit, let view = interaction.view, let shot = snapshot(hit, in: view) else { return nil }
        let parameters = UIDragPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: shot.bounds, cornerRadius: 18)
        parameters.backgroundColor = .clear
        let target = UIDragPreviewTarget(container: view, center: CGPoint(x: hit.rect.midX, y: hit.rect.midY))
        return UITargetedDragPreview(view: shot, parameters: parameters, target: target)
    }

    func dragInteraction(_ interaction: UIDragInteraction, willAnimateLiftWith animator: any UIDragAnimating, session: any UIDragSession) {
        log("② 拖动抬起")
    }

    func dragInteraction(_ interaction: UIDragInteraction, sessionWillBegin session: any UIDragSession) {
        log("③ 拖动开始 (卡片跟着手指走了)")
    }

    func dragInteraction(_ interaction: UIDragInteraction, item: UIDragItem, willAnimateCancelWith animator: any UIDragAnimating) {
        log("拖动作罢 (没放到能收的地方)")
    }

    func dragInteraction(_ interaction: UIDragInteraction, session: any UIDragSession, didEndWith operation: UIDropOperation) {
        log("④ 拖动结束 (\(operation == .copy ? "被收下" : "没被收下"))")
    }

    func dragInteraction(_ interaction: UIDragInteraction, sessionIsRestrictedToDraggingApplication session: any UIDragSession) -> Bool {
        false
    }

    func dragInteraction(_ interaction: UIDragInteraction, sessionAllowsMoveOperation session: any UIDragSession) -> Bool {
        false
    }

    // MARK: 放下的框

    func dropInteraction(_ interaction: UIDropInteraction, canHandle session: any UIDropSession) -> Bool {
        session.canLoadObjects(ofClass: NSString.self)
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnter session: any UIDropSession) {
        dropZone.backgroundColor = UIColor.systemBlue.withAlphaComponent(0.15)
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidExit session: any UIDropSession) {
        dropZone.backgroundColor = .clear
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnd session: any UIDropSession) {
        dropZone.backgroundColor = .clear
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: any UIDropSession) -> UIDropProposal {
        UIDropProposal(operation: .copy)
    }

    func dropInteraction(_ interaction: UIDropInteraction, performDrop session: any UIDropSession) {
        session.loadObjects(ofClass: NSString.self) { [weak self] items in
            let text = (items.first as? NSString).map { String($0) } ?? ""
            self?.dropZone.text = "收到: \(text)"
            self?.log("⑤ 放下了, 收到: \(text)")
        }
    }
}

/// 原生画的一张卡 (同 Compose 那边的渐变)
final class LabCardView: UIView {
    let index: Int
    private let gradient = CAGradientLayer()

    init(index: Int) {
        self.index = index
        super.init(frame: .zero)
        let palette: [(UIColor, UIColor)] = [
            (.systemPink, .systemOrange), (.systemIndigo, .systemBlue), (.systemGreen, .systemTeal), (.systemPurple, .systemPink),
        ]
        let colors = palette[index % palette.count]
        gradient.colors = [colors.0.cgColor, colors.1.cgColor]
        gradient.startPoint = CGPoint(x: 0, y: 0)
        gradient.endPoint = CGPoint(x: 1, y: 1)
        layer.addSublayer(gradient)
        layer.cornerRadius = 18
        clipsToBounds = true
        let label = UILabel()
        label.text = "原生卡片 \(index + 1)"
        label.textColor = .white
        label.font = .systemFont(ofSize: 19, weight: .semibold)
        label.translatesAutoresizingMaskIntoConstraints = false
        addSubview(label)
        NSLayoutConstraint.activate([
            label.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 20),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
        ])
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        gradient.frame = bounds
    }
}

/// 抬起后的自定义预览 (正式版也是自己给预览)
final class LabPreviewController: UIViewController {
    private let number: Int

    init(number: Int) {
        self.number = number
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let label = UILabel()
        label.text = "自定义预览 · 卡片 \(number)"
        label.font = .systemFont(ofSize: 20, weight: .bold)
        label.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(label)
        NSLayoutConstraint.activate([
            label.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            label.centerYAnchor.constraint(equalTo: view.centerYAnchor),
        ])
        preferredContentSize = CGSize(width: 340, height: 164)
    }
}

/// 同正式版的 PhoneLiftClaimGestureRecognizer: 卡片抬着时手指一挪就认下, 把触摸从 Compose 手里要过来
final class LabLiftClaimGestureRecognizer: UIGestureRecognizer {
    var isLifted: () -> Bool = { false }
    var onBegan: (() -> Void)?

    override init(target: Any?, action: Selector?) {
        super.init(target: target, action: action)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesMoved(touches, with: event)
        switch state {
        case .possible:
            if isLifted() {
                state = .began
                onBegan?()
            }
        case .began, .changed: state = .changed
        default: break
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesEnded(touches, with: event)
        state = (state == .began || state == .changed) ? .ended : .failed
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesCancelled(touches, with: event)
        state = (state == .began || state == .changed) ? .cancelled : .failed
    }
}
