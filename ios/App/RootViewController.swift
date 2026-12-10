import UIKit
import Proto

/// 根: 最底下一层是 Compose 页面 (整屏); 上面一层是系统的标签栏控制器, 只露出底栏与常驻条, 其余地方的点按都穿下去给 Compose。
/// 底栏是 iOS 自己的 UITabBar (iOS 26 上就是液态玻璃), 糊的是下面那层 Compose 画出来的东西。
final class RootViewController: UIViewController, UITabBarControllerDelegate, NativeBar {
    private lazy var controller = ProtoController(nativeBar: self)
    private let tabs = UITabBarController()
    private let overlay = PassthroughView()
    private let accessory = NowPlayingAccessoryView()
    private var pages: [ScrollProxyViewController] = []

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let compose = controller.viewController()
        addChild(compose)
        compose.view.frame = view.bounds
        compose.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(compose.view)
        compose.didMove(toParent: self)

        let items: [(String, String)] = [("首页", "house.fill"), ("追番", "star.fill"), ("我的", "person.fill")]
        pages = items.enumerated().map { index, item in
            let page = ScrollProxyViewController()
            page.tabBarItem = UITabBarItem(title: item.0, image: UIImage(systemName: item.1), tag: index)
            return page
        }
        tabs.viewControllers = pages
        tabs.delegate = self
        tabs.view.backgroundColor = .clear
        if #available(iOS 26.0, *) {
            tabs.tabBarMinimizeBehavior = .onScrollDown
            accessory.onTap = { [weak self] in self?.controller.accessoryTapped() }
            accessory.onPlayPause = { [weak self] in self?.controller.playPauseTapped() }
            tabs.bottomAccessory = UITabAccessory(contentView: accessory)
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
        // 只有底栏与常驻条接点按, 别处穿下去
        overlay.interactiveViews = { [weak self] in
            guard let self else { return [] }
            return [self.tabs.tabBar, self.accessory]
        }
    }

    // MARK: 原生 → Compose

    func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
        controller.selectTab(index: Int32(tabBarController.selectedIndex))
    }

    // MARK: Compose → 原生 (NativeBar)

    func barHiddenChanged(hidden: Bool) {
        tabs.setTabBarHidden(hidden, animated: true)
    }

    func contentScrolled(dy: Double, atTop: Bool) {
        guard tabs.selectedIndex < pages.count else { return }
        pages[tabs.selectedIndex].scroll(by: dy, atTop: atTop)
    }

    func nowPlayingChanged(title: String, subtitle: String, playing: Bool) {
        accessory.update(title: title, subtitle: subtitle, playing: playing)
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

/// 每个标签一页空白, 里面一个看不见的滚动视图: Compose 滚了多少就把它推多少, 系统底栏照它的滚动收起 / 展开。
final class ScrollProxyViewController: UIViewController {
    private let proxy = UIScrollView()

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        proxy.frame = view.bounds
        proxy.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        proxy.contentSize = CGSize(width: 1, height: 200_000)
        proxy.contentInsetAdjustmentBehavior = .never
        proxy.showsVerticalScrollIndicator = false
        proxy.isUserInteractionEnabled = false
        proxy.backgroundColor = .clear
        view.addSubview(proxy)
        setContentScrollView(proxy, for: .bottom)
    }

    func scroll(by dy: Double, atTop: Bool) {
        let maxY = max(0, proxy.contentSize.height - proxy.bounds.height)
        let y = atTop ? 0 : min(max(proxy.contentOffset.y + dy, 0), maxY)
        proxy.contentOffset = CGPoint(x: 0, y: y)
    }
}
