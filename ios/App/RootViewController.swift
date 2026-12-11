import UIKit
import Proto

/// 根: 最底下一层是 Compose 页面 (整屏); 上面一层是系统的标签栏控制器, 只露出底栏与常驻条, 其余地方的点按都穿下去给 Compose。
/// 底栏是 iOS 自己的 UITabBar (iOS 26 上就是液态玻璃), 糊的是下面那层 Compose 画出来的东西。
///
/// 收起 (tabBarMinimizeBehavior = .onScrollDown) 看的是每个标签页里那个滚动视图; 三种喂法现场切换 (Compose 页面顶上的按钮):
/// - 0 推偏移: Compose 滚多少就用代码改它的 contentOffset;
/// - 1 跟手势: 把它的拖动手势挂到 Compose 页面上 (不吃触摸), 手指拖 Compose 的同时也真拖它;
/// - 2 原生列表: 它变成看得见、能用手指滚的原生列表 (对照: 这样都不收起就是这套搭法的问题);
/// - 3 包住页面: Compose 页面放在一个原生滚动视图 (HostScrollView) 里; 手指拖页面时它是 Compose 的上级, 同一下拖动它也真被拖着
///   (与 Compose 的手势同时成立, 只认竖着拖), Compose 页面钉在原处不跟着它走, 页面照旧由 Compose 自己滚。
final class RootViewController: UIViewController, UITabBarControllerDelegate, NativeBar {
    private lazy var controller = ProtoController(nativeBar: self)
    private let tabs = UITabBarController()
    private let overlay = PassthroughView()
    private let accessoryView = NowPlayingAccessoryView()
    /// 页面顶上一行系统玻璃按钮 (详情页的返回、投屏开关、更多), 见 TopGlassBar。
    private var topBar: UIView?
    private var accessory: AnyObject?
    private var pages: [ScrollProxyViewController] = []
    private var composeView: UIView!
    private let host = HostScrollView()
    /// Compose 那一列此刻在不在顶上 (包住页面时据此把外层滚动视图摆回顶上或摆到中间)。
    private var composeAtTop = true
    private var mode = 0
    /// 长按常驻条的系统菜单 (开着系统菜单时挂在常驻条上, 见 systemMenuEnabledChanged)。
    /// 长按卡片的系统菜单 (见 CardMenu.swift) 与它挂着的那个交互
    private lazy var cardMenu = CardMenuDelegate(controller: controller)
    private var cardMenuInteraction: UIContextMenuInteraction?
    private lazy var menuPresenter = AccessoryMenuPresenter(
        controller: controller,
        artImage: { [weak self] in self?.accessoryView.artImage }
    )

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        // Compose 页面放在外层原生滚动视图里 (只有包住页面那一种喂法时它才能滚, 别的时候就是个容器)
        host.frame = view.bounds
        host.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host)
        let compose = controller.viewController()
        addChild(compose)
        compose.view.frame = host.bounds
        host.addSubview(compose.view)
        host.pinned = compose.view
        compose.didMove(toParent: self)
        composeView = compose.view
        host.onScrolled = { [weak self] y, dragging in
            guard let self, self.mode == 3 else { return }
            let state = dragging ? " · 拖动中" : ""
            self.accessoryView.setDebug("外层 y=\(Int(y))\(state)")
        }
        host.onSettled = { [weak self] in self?.settleHost() }

        let items: [(String, String)] = [("首页", "house.fill"), ("追番", "star.fill"), ("搜索", "magnifyingglass")]
        pages = items.enumerated().map { index, item in
            let page = ScrollProxyViewController(index: index)
            page.onScrolled = { [weak self] y, dragging in
                guard let self, self.selectedTabIndex == index else { return }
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
        // 首页、追番两个标签; 搜索是系统的搜索标签 (iOS 26 上单独一颗摆在最右)。点了搜索不弹系统的搜索框, 页面照旧由 Compose 画
        let homeTab = UITab(title: items[0].0, image: UIImage(systemName: items[0].1), identifier: "home") { [unowned self] _ in self.pages[0] }
        let collectionTab = UITab(title: items[1].0, image: UIImage(systemName: items[1].1), identifier: "collection") { [unowned self] _ in self.pages[1] }
        let searchTab = UISearchTab { [unowned self] _ in self.pages[2] }
        if #available(iOS 26.0, *) {
            searchTab.automaticallyActivatesSearch = false
        }
        tabs.tabs = [homeTab, collectionTab, searchTab]
        tabs.delegate = self
        tabs.view.backgroundColor = .clear
        if #available(iOS 26.0, *) {
            tabs.tabBarMinimizeBehavior = .onScrollDown
            accessoryView.onTap = { [weak self] in self?.controller.accessoryTapped() }
            accessoryView.onPlayPause = { [weak self] in self?.controller.playPauseTapped() }
            accessoryView.onCast = { [weak self] in self?.controller.castTapped() }
            accessoryView.onLongPress = { [weak self] in
                guard let self else { return }
                // 动作面板从常驻条长出来: 报常驻条在 Compose 页面里的位置与大小 (点), 同 Izuko
                let frame = self.accessoryView.convert(self.accessoryView.bounds, to: self.composeView)
                self.controller.accessoryLongPressed(x: Double(frame.minX), y: Double(frame.minY), width: Double(frame.width), height: Double(frame.height))
            }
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
        if #available(iOS 26.0, *) {
            let bar = TopGlassBar(frame: overlay.bounds)
            bar.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            bar.onTap = { [weak self] key in self?.controller.topButtonTapped(key: key) }
            overlay.addSubview(bar)
            topBar = bar
        }
        // 只有底栏、常驻条 (与对照模式下的原生列表) 接点按, 别处穿下去
        overlay.interactiveViews = { [weak self] in
            guard let self else { return [] }
            var views: [UIView] = [self.tabs.tabBar, self.accessoryView]
            if let bar = self.topBar { views.append(bar) }
            if self.mode == 2, self.selectedTabIndex < self.pages.count {
                views.append(self.pages[self.selectedTabIndex].proxy)
            }
            return views
        }
        applyMode()
    }

    /// 选中的是第几个标签 (标签用 UITab 给的, 照 tabs 里的顺序)
    private var selectedTabIndex: Int {
        guard let selected = tabs.selectedTab else { return 0 }
        return tabs.tabs.firstIndex(where: { $0 === selected }) ?? 0
    }

    private func applyMode() {
        host.isScrollEnabled = mode == 3
        host.setContentOffset(.zero, animated: false)
        for (index, page) in pages.enumerated() {
            // 包住页面: 当前标签的「内容滚动视图」换成外层那个, 系统底栏照它收起
            page.setContentScrollView(mode == 3 && index == selectedTabIndex ? host : page.proxy, for: .bottom)
            page.setVisibleList(mode == 2)
            // 跟手势: 只有当前标签那一页的拖动手势挂到 Compose 上, 别的挂回自己身上
            if mode == 1 && index == selectedTabIndex {
                page.attachPan(to: composeView)
            } else {
                page.detachPan()
            }
        }
    }

    // MARK: 原生 → Compose

    /// 点了已选中的那个标签: 告诉 Compose (回到这一页的最上面)
    func tabBarController(_ tabBarController: UITabBarController, shouldSelectTab tab: UITab) -> Bool {
        if tab === tabBarController.selectedTab, let index = tabBarController.tabs.firstIndex(where: { $0 === tab }) {
            controller.reselectTab(index: Int32(index))
        }
        return true
    }

    func tabBarController(_ tabBarController: UITabBarController, didSelectTab selectedTab: UITab, previousTab: UITab?) {
        let index = tabBarController.tabs.firstIndex(where: { $0 === selectedTab }) ?? 0
        controller.selectTab(index: Int32(index))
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
        guard selectedTabIndex < pages.count else { return }
        let page = pages[selectedTabIndex]
        switch mode {
        case 0: page.scroll(by: dy, atTop: atTop)
        case 1: if atTop { page.settleAtTop() }
        case 3:
            composeAtTop = atTop
            settleHost()
        default: break
        }
    }

    /// 包住页面: 手指不在拖、也没在惯性滚时, 把外层滚动视图摆好 —— Compose 在顶上就回到 0 (往下拉才弹得回来、展开底栏),
    /// 不在顶上就摆到中间 (中途往回滚碰不到顶, 不会误展开)。这是代码改偏移, 系统不当它是滚动。
    private func settleHost() {
        guard mode == 3, !host.isDragging, !host.isDecelerating else { return }
        let target: CGFloat = composeAtTop ? 0 : 100_000
        if host.contentOffset.y != target { host.setContentOffset(CGPoint(x: 0, y: target), animated: false) }
    }

    func nowPlayingChanged(title: String, subtitle: String, playing: Bool) {
        accessoryView.update(title: title, subtitle: subtitle, playing: playing)
    }

    func setAccessoryHidden(hidden: Bool) {
        // 同 Izuko 的 NativePhoneTabBar: 连同系统给的玻璃外壳一起藏 (只找常驻条自己那几层, 标签栏不藏); 标签栏压暗
        accessoryShell().alpha = hidden ? 0 : 1
        UIView.animate(withDuration: 0.2) { self.tabs.tabBar.alpha = hidden ? 0.45 : 1 }
    }

    /// 常驻条连同包着它的玻璃: 从内容往上找, 只要还是常驻条那么大 (高不过它的 1.6 倍、宽不过 1.2 倍) 就算它的外壳, 最外面那层就是。
    private func accessoryShell() -> UIView {
        let size = accessoryView.bounds.size
        var shell: UIView = accessoryView
        var view = accessoryView.superview
        while let candidate = view, candidate !== tabs.view {
            let s = candidate.bounds.size
            if s.height > size.height * 1.6 || s.width > size.width * 1.2 { break }
            shell = candidate
            view = candidate.superview
        }
        return shell
    }

    func collapseModeChanged(mode: Int32) {
        self.mode = Int(mode)
        applyMode()
    }

    func systemMenuEnabledChanged(enabled: Bool) {
        accessoryView.setSystemMenu(enabled)
        if enabled {
            menuPresenter.attach(to: accessoryView)
        } else {
            menuPresenter.detach()
        }
    }

    func accessoryMenuChanged(menu: AccessoryMenu) {
        menuPresenter.update(menu)
    }

    func castChanged(available: Bool, casting: Bool) {
        accessoryView.setCast(available: available, casting: casting)
    }

    /// 长按卡片的系统菜单挂在哪: 0 不挂, 1 包着 Compose 的外层视图 (host), 2 Compose 视图本身
    func cardMenuHostChanged(mode: Int32) {
        if let old = cardMenuInteraction { old.view?.removeInteraction(old) }
        cardMenuInteraction = nil
        cardMenu.composeView = composeView
        let target: UIView? = mode == 1 ? host : (mode == 2 ? composeView : nil)
        guard let target else { return }
        let interaction = UIContextMenuInteraction(delegate: cardMenu)
        target.addInteraction(interaction)
        cardMenuInteraction = interaction
    }

    func topButtonsChanged(back: Bool, right: [TopButton]) {
        if #available(iOS 26.0, *), let bar = topBar as? TopGlassBar {
            bar.set(back: back, right: right)
        }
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
    // 滚动视图是自己那颗拖动手势的代理, UIKit 照选择子来问; 没声明遵守协议, 选择子要照协议里的写全 (Swift 按函数名推出来的对不上)
    @objc(gestureRecognizer:shouldRecognizeSimultaneouslyWithGestureRecognizer:)
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        true
    }
}

/// 包住 Compose 页面的原生滚动视图 (喂法 3): 手指竖着拖页面时它也真被拖着 (与 Compose 的手势同时成立), 系统底栏照它收起 / 展开。
/// 它滚动时把 [pinned] (Compose 页面) 摆回看得见的那一块, 页面不跟着它走; 横着拖 (轮播) 不认, 留给 Compose。
final class HostScrollView: UIScrollView, UIScrollViewDelegate {
    var pinned: UIView?
    /// 每动一下报一次 (纵向偏移、是不是正被手指拖着)。
    var onScrolled: ((CGFloat, Bool) -> Void)?
    /// 手指松开且惯性停下时。
    var onSettled: (() -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        contentInsetAdjustmentBehavior = .never
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        alwaysBounceVertical = true
        // 别耽误、别抢 Compose 收到的触摸 (Compose 照样自己滚、自己点)
        delaysContentTouches = false
        canCancelContentTouches = false
        isScrollEnabled = false
        delegate = self
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        // 内容很高 (够滚); 页面始终盖住看得见的那一块 (bounds 的原点就是偏移)
        let size = CGSize(width: bounds.width, height: 200_000)
        if contentSize != size { contentSize = size }
        pinned?.frame = bounds
    }

    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer === panGestureRecognizer {
            let v = panGestureRecognizer.velocity(in: self)
            return abs(v.y) > abs(v.x)
        }
        return super.gestureRecognizerShouldBegin(gestureRecognizer)
    }

    // 滚动视图是自己那颗拖动手势的代理, UIKit 照选择子来问; 没声明遵守协议, 选择子要照协议里的写全 (Swift 按函数名推出来的对不上)
    @objc(gestureRecognizer:shouldRecognizeSimultaneouslyWithGestureRecognizer:)
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        true
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        onScrolled?(contentOffset.y, isDragging)
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        if !decelerate { onSettled?() }
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        onSettled?()
    }
}
