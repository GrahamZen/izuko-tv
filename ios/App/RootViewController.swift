import UIKit
import Proto

/// 根: 最底下一层是 Compose 页面 (整屏); 上面一层是系统的标签栏控制器, 只露出底栏与常驻条, 其余地方的点按都穿下去给 Compose。
/// 底栏是 iOS 自己的 UITabBar (iOS 26 上就是液态玻璃), 糊的是下面那层 Compose 画出来的东西。
///
/// 收起 (tabBarMinimizeBehavior = .onScrollDown) 看的是每个标签页里那个滚动视图; 三种喂法现场切换 (Compose 页面顶上的按钮):
/// - 0 推偏移: Compose 滚多少就用代码改它的 contentOffset;
/// - 1 跟手势: 把它的拖动手势挂到 Compose 页面上 (不吃触摸), 手指拖 Compose 的同时也真拖它;
/// - 2 原生列表: 它变成看得见、能用手指滚的原生列表 (对照: 这样都不收起就是这套搭法的问题)。
final class RootViewController: UIViewController, UITabBarControllerDelegate, NativeBar {
    private lazy var controller = ProtoController(nativeBar: self)
    private let tabs = UITabBarController()
    private let overlay = PassthroughView()
    private let accessoryView = NowPlayingAccessoryView()
    private var accessory: AnyObject?
    private var pages: [ScrollProxyViewController] = []
    private var composeView: UIView!
    private var mode = 0

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let compose = controller.viewController()
        addChild(compose)
        compose.view.frame = view.bounds
        compose.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(compose.view)
        compose.didMove(toParent: self)
        composeView = compose.view

        let items: [(String, String)] = [("首页", "house.fill"), ("追番", "star.fill"), ("我的", "person.fill")]
        pages = items.enumerated().map { index, item in
            let page = ScrollProxyViewController(index: index)
            page.onScrolled = { [weak self] y, dragging in
                guard let self, self.tabs.selectedIndex == index else { return }
                let state = dragging ? " · 拖动中" : ""
                self.accessoryView.setDebug("滚动视图 y=\(Int(y))\(state)")
            }
            page.onExit = { [weak self] in
                guard let self else { return }
                self.mode = 0
                self.applyMode()
                self.controller.collapseModeSetByNative(mode: 0)
            }
            page.tabBarItem = UITabBarItem(title: item.0, image: UIImage(systemName: item.1), tag: index)
            return page
        }
        tabs.viewControllers = pages
        tabs.delegate = self
        tabs.view.backgroundColor = .clear
        if #available(iOS 26.0, *) {
            tabs.tabBarMinimizeBehavior = .onScrollDown
            accessoryView.onTap = { [weak self] in self?.controller.accessoryTapped() }
            accessoryView.onPlayPause = { [weak self] in self?.controller.playPauseTapped() }
            let acc = UITabAccessory(contentView: accessoryView)
            accessory = acc
            tabs.bottomAccessory = acc
        }

        overlay.frame = view.bounds
        overlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        overlay.backgroundColor = .clear
        view.addSubview(overlay)
        addChild(tabs)
        tabs.view.frame = overlay.bounds
        tabs.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        overlay.addSubview(tabs.view)
        tabs.didMove(toParent: self)
        // 只有底栏、常驻条 (与对照模式下的原生列表) 接点按, 别处穿下去
        overlay.interactiveViews = { [weak self] in
            guard let self else { return [] }
            var views: [UIView] = [self.tabs.tabBar, self.accessoryView]
            if self.mode == 2, self.tabs.selectedIndex < self.pages.count {
                views.append(self.pages[self.tabs.selectedIndex].proxy)
            }
            return views
        }
        applyMode()
    }

    private func applyMode() {
        for (index, page) in pages.enumerated() {
            page.setVisibleList(mode == 2)
            // 跟手势: 只有当前标签那一页的拖动手势挂到 Compose 上, 别的挂回自己身上
            if mode == 1 && index == tabs.selectedIndex {
                page.attachPan(to: composeView)
            } else {
                page.detachPan()
            }
        }
    }

    // MARK: 原生 → Compose

    func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
        controller.selectTab(index: Int32(tabBarController.selectedIndex))
        applyMode()
    }

    // MARK: Compose → 原生 (NativeBar)

    func barHiddenChanged(hidden: Bool) {
        tabs.setTabBarHidden(hidden, animated: true)
        // 藏标签栏时常驻条不会跟着藏, 一起拿掉
        if #available(iOS 26.0, *) {
            tabs.setBottomAccessory(hidden ? nil : accessory as? UITabAccessory, animated: true)
        }
    }

    func contentScrolled(dy: Double, atTop: Bool) {
        guard tabs.selectedIndex < pages.count else { return }
        let page = pages[tabs.selectedIndex]
        switch mode {
        case 0: page.scroll(by: dy, atTop: atTop)
        case 1: if atTop { page.settleAtTop() }
        default: break
        }
    }

    func nowPlayingChanged(title: String, subtitle: String, playing: Bool) {
        accessoryView.update(title: title, subtitle: subtitle, playing: playing)
    }

    func collapseModeChanged(mode: Int32) {
        self.mode = Int(mode)
        applyMode()
    }
}

/// 只把落在 [interactiveViews] 里的点按留给自己, 别的都返回 nil, 让下面那层 (Compose) 接。
final class PassthroughView: UIView {
    var interactiveViews: () -> [UIView] = { [] }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard let hit = super.hitTest(point, with: event) else { return nil }
        for view in interactiveViews() where hit.isDescendant(of: view) {
            return hit
        }
        return nil
    }
}

/// 每个标签一页, 里面一个滚动视图 (系统底栏照它的滚动收起 / 展开): 平时看不见, 对照模式下是一列原生的行。
final class ScrollProxyViewController: UIViewController, UIScrollViewDelegate {
    let proxy = ProxyScrollView()
    /// 滚动视图每动一下报一次 (纵向偏移、是不是正被手指拖着), 根上写进常驻条副标题里看。
    var onScrolled: ((CGFloat, Bool) -> Void)?
    private let rows = UIStackView()
    private let index: Int
    /// 对照模式下列表顶上那颗「回到 Compose」按下时。
    var onExit: (() -> Void)?

    init(index: Int) {
        self.index = index
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        proxy.frame = view.bounds
        proxy.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        proxy.contentInsetAdjustmentBehavior = .never
        proxy.showsVerticalScrollIndicator = false
        proxy.alwaysBounceVertical = true
        // 接不接手指由上面那层 (PassthroughView) 决定: 只有原生列表模式才把点按交给它
        proxy.isUserInteractionEnabled = true
        proxy.backgroundColor = .clear
        proxy.delegate = self
        view.addSubview(proxy)

        rows.axis = .vertical
        rows.spacing = 12
        rows.translatesAutoresizingMaskIntoConstraints = false
        let exit = UIButton(configuration: .filled())
        exit.configuration?.title = "回到 A (推偏移), 显示 Compose 页面"
        exit.addAction(UIAction { [weak self] _ in self?.onExit?() }, for: .touchUpInside)
        exit.heightAnchor.constraint(equalToConstant: 50).isActive = true
        rows.addArrangedSubview(exit)
        let colors: [UIColor] = [.systemPink, .systemOrange, .systemYellow, .systemGreen, .systemTeal, .systemBlue, .systemPurple]
        for i in 0..<60 {
            let label = PaddedLabel()
            label.text = "原生列表 第 \(i + 1) 行 (对照: 手指直接滚原生滚动视图)"
            label.textColor = .white
            label.font = .systemFont(ofSize: 17, weight: .semibold)
            label.backgroundColor = colors[(i + index * 2) % colors.count]
            label.layer.cornerRadius = 14
            label.clipsToBounds = true
            label.heightAnchor.constraint(equalToConstant: 84).isActive = true
            rows.addArrangedSubview(label)
        }
        proxy.addSubview(rows)
        NSLayoutConstraint.activate([
            rows.leadingAnchor.constraint(equalTo: proxy.contentLayoutGuide.leadingAnchor, constant: 16),
            rows.trailingAnchor.constraint(equalTo: proxy.contentLayoutGuide.trailingAnchor, constant: -16),
            rows.topAnchor.constraint(equalTo: proxy.contentLayoutGuide.topAnchor, constant: 120),
            rows.bottomAnchor.constraint(equalTo: proxy.contentLayoutGuide.bottomAnchor, constant: -180),
            rows.widthAnchor.constraint(equalTo: proxy.frameLayoutGuide.widthAnchor, constant: -32),
        ])
        setContentScrollView(proxy, for: .bottom)
        setVisibleList(false)
    }

    /// 对照模式: 原生列表看得见 (上面那层也把点按交给它); 平时藏起来, 只当收起的信号源。
    func setVisibleList(_ visible: Bool) {
        guard isViewLoaded else { return }
        rows.isHidden = !visible
        proxy.backgroundColor = visible ? UIColor.black : .clear
        proxy.contentOffset = .zero
    }

    /// 推偏移: Compose 滚多少就改多少 (回到顶上归零)。行藏着时内容高由行撑着, 照样能推。
    func scroll(by dy: Double, atTop: Bool) {
        let maxY = max(0, proxy.contentSize.height - proxy.bounds.height)
        let y = atTop ? 0 : min(max(proxy.contentOffset.y + dy, 0), maxY)
        proxy.contentOffset = CGPoint(x: 0, y: y)
    }

    /// 跟手势: 把滚动视图的拖动手势挂到 [view] 上, 不吃触摸 (Compose 照样收到)。
    func attachPan(to view: UIView) {
        let pan = proxy.panGestureRecognizer
        pan.cancelsTouchesInView = false
        pan.delaysTouchesBegan = false
        pan.delaysTouchesEnded = false
        if pan.view !== view { view.addGestureRecognizer(pan) }
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        onScrolled?(scrollView.contentOffset.y, scrollView.isDragging)
    }

    /// 拖动手势挂回滚动视图自己身上。
    func detachPan() {
        let pan = proxy.panGestureRecognizer
        if pan.view !== proxy { proxy.addGestureRecognizer(pan) }
    }

    /// 跟手势时 Compose 已经回到顶上: 手指不在拖、也没在惯性滚的话把它也拉回顶上 (两边的惯性不完全一样)。
    func settleAtTop() {
        if !proxy.isDragging && !proxy.isDecelerating {
            proxy.setContentOffset(.zero, animated: false)
        }
    }
}

/// 带左右内边距的标签 (原生列表的行)。
final class PaddedLabel: UILabel {
    override func drawText(in rect: CGRect) {
        super.drawText(in: rect.inset(by: UIEdgeInsets(top: 0, left: 16, bottom: 0, right: 16)))
    }
}

/// 拖动手势允许与别的手势同时成立: 挂到 Compose 页面上时, Compose 自己的手势先认下了触摸, 默认会让这颗认不出来。
final class ProxyScrollView: UIScrollView {
    // 滚动视图是自己那颗拖动手势的代理, UIKit 照选择子来问 (不另声明遵守协议, 免得与 SDK 里的声明重复)
    @objc func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        true
    }
}
