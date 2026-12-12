import SwiftUI
import UIKit // Import UIKit for UIViewController specifics
import UIKit.UIGestureRecognizerSubclass
import Network
import application // Import your KMP shared module (ensure this is the correct name)

struct ComposeView: UIViewControllerRepresentable {
	// Use the specific type of your container view controller
	typealias UIViewControllerType = MyUIViewController
	typealias Context = UIViewControllerRepresentableContext<Self>
	
	let app: AniIosApplication
	
	func makeUIViewController(context: Context) -> UIViewControllerType {
		// 手机找回换了 IP 的电视时在局域网里查 (见 Kotlin 的 PlatformLanServiceBrowser)
		PlatformLanServiceBrowserKt.platformLanServiceBrowser = PhoneLanServiceBrowser()

		let containerController = MyUIViewController()
		// 底色同系统开屏页 (资源里的 LaunchBackground, 跟着系统深浅色): 开屏页撤掉到 Compose 画出第一帧之间露出的是它, 不闪白 / 黑
		containerController.view.backgroundColor = UIColor(named: "LaunchBackground")

		// iPhone 上 iOS 26 起手机底栏交给系统画 (见 NativePhoneTabBar), 要在建 Compose 页面之前设好, 外壳一组合就看得到
		var nativeBar: AnyObject? = nil
		if #available(iOS 26.0, *), UIDevice.current.userInterfaceIdiom == .phone {
			let bar = NativePhoneTabBar()
			PlatformPhoneTabBarKt.platformPhoneTabBar = bar
			nativeBar = bar
		}

		// --- Embed KMP View Controller ---
		let kmpViewController = AniIosKt.MainViewController(
			app: app
		) // Create the KMP UIViewController instance
		kmpViewController.view.backgroundColor = UIColor(named: "LaunchBackground")

		// 1. Add the KMP VC as a child of the container VC
		containerController.addChild(kmpViewController)
		
		// 2. Add the KMP VC's view as a subview to the container VC's view
		containerController.view.addSubview(kmpViewController.view)
		
		// 3. Set up layout constraints to make the KMP VC's view fill the container
		kmpViewController.view.translatesAutoresizingMaskIntoConstraints = false
		NSLayoutConstraint.activate([
			kmpViewController.view.leadingAnchor.constraint(equalTo: containerController.view.leadingAnchor),
			kmpViewController.view.trailingAnchor.constraint(equalTo: containerController.view.trailingAnchor),
			kmpViewController.view.topAnchor.constraint(equalTo: containerController.view.topAnchor),
			kmpViewController.view.bottomAnchor.constraint(equalTo: containerController.view.bottomAnchor)
		])
		
		
		// 4. Notify the child view controller that it has been moved to a parent
		kmpViewController.didMove(toParent: containerController)
		// --- End Embed KMP View Controller ---

		// 系统的标签栏盖在 Compose 页面上面 (只有底栏与常驻条接点按)
		if #available(iOS 26.0, *), let bar = nativeBar as? NativePhoneTabBar {
			bar.install(in: containerController, composeView: kmpViewController.view)
		}

		if #available(iOS 16.0, *) {
			kmpViewController.setNeedsUpdateOfSupportedInterfaceOrientations()
		} else {
			UIViewController.attemptRotationToDeviceOrientation()
		}
		
		return containerController
	}
	
	func updateUIViewController(_ uiViewController: UIViewControllerType, context: Context) {
		// This method is used to pass data updates from SwiftUI to the UIViewController.
		// Not needed for the current fullscreen/system bar problem.
	}
}

class MyUIViewController : UIViewController {
	override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation {
		return .slide
	}
	
	override var prefersHomeIndicatorAutoHidden: Bool {
		return MainViewControllerPropertyProvider.shared.prefersHomeIndicatorAutoHidden
	}
}

struct ContentView: View {
	let app: AniIosApplication
	
	var body: some View {
		ComposeView(app: app)
			.ignoresSafeArea(.all)
			.modifier(SystemBarsModifier())
		// .ignoresSafeArea(.keyboard)
	}
}

class SwiftBridgeImpl : ISwiftBridge {
	func navigationController(_ receiver: UIViewController) -> UINavigationController? {
		return receiver.navigationController
	}
	
	func setSystemBarsHidden(statusBar: Bool, homeIndicator: Bool) {
		let state = SystemBarsState.shared
		if state.statusBarHidden != statusBar {
			withAnimation(.easeInOut(duration: 0.25)) { state.statusBarHidden = statusBar }
		}
		if state.homeIndicatorHidden != homeIndicator {
			state.homeIndicatorHidden = homeIndicator
		}
	}

	func setDeviceOrientation(uiViewController: UIViewController, fullscreen: Bool) {
		// Get a UIWindowScene from the PlatformWindowMP if available
		
		let orientation = fullscreen ?
		UIDeviceOrientation.landscapeLeft
		:
		UIDeviceOrientation.portrait
		
		// 全屏期间锁定为横屏, 否则从后台切回来时系统会把界面转回竖屏. 必须在请求旋转之前设置.
		// iPhone 上播放页以外只用竖屏 (横过来只剩约 390pt 高), 退出全屏时锁回竖屏; iPad 不锁
		AppDelegate.orientationLock = fullscreen ? .landscape : (UIDevice.current.userInterfaceIdiom == .phone ? .portrait : nil)

		if #available(iOS 16.0, *) {
			uiViewController.view.window?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()

			if let scene = uiViewController.view.window?.windowScene {
				// 1. Build the geometry-preferences object
				let geometryPreferences = UIWindowScene.GeometryPreferences.iOS()
				geometryPreferences.interfaceOrientations = fullscreen
				? .landscape         // .landscapeLeft | .landscapeRight, whichever you allow elsewhere
				: .portrait          // .portrait  (or .portraitUpsideDown, etc.)
				
				// 2. Ask the scene to rotate. If the request fails, use the old hack.
				scene.requestGeometryUpdate(geometryPreferences) { error in
					UIDevice.current.setValue(orientation.rawValue, forKey: "orientation")
					UINavigationController.attemptRotationToDeviceOrientation()
					
				}
				
			} else {
				// No UIWindowScene available – fall back to the “old” UIDevice trick
				UIDevice.current.setValue(orientation.rawValue, forKey: "orientation")
				UINavigationController.attemptRotationToDeviceOrientation()
			}
		} else {
			if fullscreen {
				// Force-rotate to landscape-right
				UIDevice.current.setValue(
					UIDeviceOrientation.landscapeRight.rawValue,   // or UIInterfaceOrientation.landscapeRight.rawValue
					forKey: "orientation"
				)
				// Keep the screen awake
				UIApplication.shared.isIdleTimerDisabled = true
				
			} else {
				// Return to portrait / auto-rotation
				UIDevice.current.setValue(
					UIDeviceOrientation.portrait.rawValue,         // or UIInterfaceOrientation.portrait.rawValue
					forKey: "orientation"
				)
				// Allow the device to lock as normal
				UIApplication.shared.isIdleTimerDisabled = false
			}
		}
	}
}

/// 状态栏与主屏指示条藏不藏. 最外层是 SwiftUI 的窗口, 这两样认 SwiftUI 的修饰符; Kotlin 经 SwiftBridge.setSystemBarsHidden 改 (见 IosSystemBars).
final class SystemBarsState: ObservableObject {
	static let shared = SystemBarsState()
	@Published var statusBarHidden = false
	@Published var homeIndicatorHidden = false
}

private struct SystemBarsModifier: ViewModifier {
	@ObservedObject private var state = SystemBarsState.shared

	@ViewBuilder
	func body(content: Content) -> some View {
		if #available(iOS 16.0, *) {
			content
				.statusBarHidden(state.statusBarHidden)
				.persistentSystemOverlays(state.homeIndicatorHidden ? .hidden : .automatic)
		} else {
			content.statusBarHidden(state.statusBarHidden)
		}
	}
}

// MARK: - 手机底栏 (iPhone, iOS 26 起)

/// 手机底栏交给系统画: 系统的标签栏 (UITabBarController) + 常驻条 (bottomAccessory) 盖在 Compose 页面上面, 液态玻璃、往下滚收起 / 回到顶上展开
/// 都是系统自己的。Compose 的手机外壳经 Kotlin 的 PlatformPhoneTabBar 同步标签、正在播放、显不显示、页面在不在顶上、按住常驻条出的菜单
/// (PhoneAccessoryMenuPresenter), 点按经 listener 回去。
///
/// 收起: 系统盯着每个标签页的「内容滚动视图」, 只认手指真拖它。这里每页一个看不见的滚动视图 (ScrollProxyViewController), 它的拖动手势
/// 挂到 Compose 页面上 (与 Compose 的手势同时成立、只认竖着拖), 手指拖页面的同时也真拖它。松手停下后按页面在不在顶上把它摆回 0 (往下拉才
/// 弹得回来、展开) 或摆到中间 (中途往回滚碰不到顶, 不展开); 这是代码改偏移, 系统不当它是滚动。
@available(iOS 26.0, *)
final class NativePhoneTabBar: NSObject, PlatformPhoneTabBar, UITabBarControllerDelegate {
	private let tabs = UITabBarController()
	private let overlay = PhoneTabBarPassthroughView()
	private let accessoryView = PhoneNowPlayingAccessoryView()
	/// 页面顶上一行系统玻璃按钮 (同一层, 底栏藏起来时它照样在), 见 PhoneTopGlassBar。
	private let topBar = PhoneTopGlassBar()
	private var topListener: PlatformPhoneTopBarListener?
	private lazy var accessory = UITabAccessory(contentView: accessoryView)
	private var pages: [PhoneTabScrollProxyController] = []
	private weak var composeView: UIView?
	private var listener: PlatformPhoneTabBarListener?
	private var visible = false
	private var atTop = true
	private var artworkUrl: String?
	private let artworkCache = NSCache<NSString, UIImage>()

	/// 底栏的三个标签: 首页、追番, 与系统的搜索标签 (iOS 26 上单独一颗摆在最右); 顺序同 Compose 外壳的 TouchPhoneTab。名字由外壳给, 跟着界面语言。
	private var tabItems: [UITab] = []

	override init() {
		super.init()
		pages = (0..<3).map { _ in
			let page = PhoneTabScrollProxyController()
			page.onSettled = { [weak self] in self?.settle() }
			return page
		}
		let home = UITab(title: "", image: UIImage(systemName: "house.fill"), identifier: "home") { [unowned self] _ in self.pages[0] }
		let collection = UITab(title: "", image: UIImage(systemName: "star.fill"), identifier: "collection") { [unowned self] _ in self.pages[1] }
		// 点了搜索不弹系统的搜索框: 搜索页由 Compose 画 (搜索框、筛选、历史都在那边)
		let search = UISearchTab { [unowned self] _ in self.pages[2] }
		search.automaticallyActivatesSearch = false
		tabItems = [home, collection, search]
		tabs.tabs = tabItems
		tabs.delegate = self
		tabs.view.backgroundColor = .clear
		tabs.tabBarMinimizeBehavior = .onScrollDown
		tabs.setTabBarHidden(true, animated: false)
		accessoryView.onTap = { [weak self] in self?.listener?.onAccessoryTap() }
		accessoryView.onButton = { [weak self] in self?.listener?.onAccessoryButton() }
		accessoryView.onCast = { [weak self] in self?.listener?.onAccessoryCast() }
		accessoryView.onSwipe = { [weak self] older in self?.listener?.onAccessorySwipe(older: older) }
		// 按住常驻条出系统菜单 (照 Apple Music), 内容由外壳推过来 (setAccessoryMenu)
		menuPresenter.attach(to: accessoryView)
		menuPresenter.onEnded = { [weak self] in
			guard let self, self.hideAfterMenu else { return }
			self.hideAfterMenu = false
			self.applyVisible(false)
		}
	}

	/// 菜单开着 / 正在收时要藏 (菜单里点了跳页的项, 页面当场换了): 等菜单收回常驻条再藏, 不然它往一个正在撤走的常驻条上收。
	private var hideAfterMenu = false

	/// 接状态栏点按 (点顶上回到最上面), 报给外壳
	private let statusBarTap = PhoneStatusBarTapCatcher()

	private lazy var menuPresenter = PhoneAccessoryMenuPresenter(
		listener: { [weak self] in self?.listener },
		artImage: { [weak self] in self?.accessoryView.artImage }
	)

	/// 装到 [container] 上: 标签栏控制器盖在 Compose 页面 [composeView] 上面, 只有底栏与常驻条接点按, 别处穿下去。
	func install(in container: UIViewController, composeView: UIView) {
		self.composeView = composeView
		// 长按海报卡出系统的菜单: 整个 Compose 视图挂一个, 按位置问外壳是哪张卡 (见 PhoneCardMenuPresenter)
		cardMenu.attach(to: composeView)
		overlay.frame = container.view.bounds
		overlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		overlay.backgroundColor = .clear
		container.view.addSubview(overlay)
		// 点状态栏: 系统问离状态栏最近的滚动视图, Compose 页面不是滚动视图, 由屏顶这颗接 (它不在 interactiveViews 里, 不挡页面的点按)
		statusBarTap.onTap = { [weak self] in self?.listener?.onStatusBarTap() }
		statusBarTap.install(in: overlay)
		container.addChild(tabs)
		tabs.view.frame = overlay.bounds
		tabs.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		overlay.addSubview(tabs.view)
		tabs.didMove(toParent: container)
		topBar.frame = overlay.bounds
		topBar.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		topBar.onTap = { [weak self] key in self?.topListener?.onTopButton(key: key) }
		overlay.addSubview(topBar)
		overlay.interactiveViews = { [weak self] in
			guard let self else { return [] }
			// 顶上那一行不随底栏藏 (详情等页面上也在)
			return self.visible ? [self.topBar, self.tabs.tabBar, self.accessoryView] : [self.topBar]
		}
	}

	/// 只有显示着时, 当前标签那一页的拖动手势挂到 Compose 页面上; 别的都挂回自己身上 (详情、播放页里拖动不该动它)。
	private func attachPan() {
		for (index, page) in pages.enumerated() {
			if visible, index == selectedTabIndex, let view = composeView {
				page.attachPan(to: view)
			} else {
				page.detachPan()
			}
		}
	}

	private func settle() {
		guard selectedTabIndex < pages.count else { return }
		pages[selectedTabIndex].settle(atTop: atTop)
	}

	/// 选中的是第几个标签 (照 [tabItems] 的顺序)
	private var selectedTabIndex: Int {
		guard let selected = tabs.selectedTab else { return 0 }
		return tabItems.firstIndex(where: { $0 === selected }) ?? 0
	}

	// MARK: PlatformPhoneTabBar

	func setVisible(visible: Bool) {
		if !visible && menuPresenter.presenting {
			hideAfterMenu = true
			return
		}
		hideAfterMenu = false
		applyVisible(visible)
	}

	private func applyVisible(_ visible: Bool) {
		guard self.visible != visible else { return }
		self.visible = visible
		tabs.setTabBarHidden(!visible, animated: true)
		// 藏标签栏时常驻条不会跟着藏, 一起拿掉
		tabs.setBottomAccessory(visible ? accessory : nil, animated: true)
		attachPan()
		settle()
	}

	func setSelectedTab(index: Int32) {
		let i = Int(index)
		guard i >= 0, i < tabItems.count, selectedTabIndex != i else { return }
		tabs.selectedTab = tabItems[i]
		attachPan()
		settle()
	}

	func setTabLabels(home: String, collection: String, search: String) {
		for (tab, title) in zip(tabItems, [home, collection, search]) {
			tab.title = title
		}
	}

	func setNowPlaying(title: String, subtitle: String, artworkUrl: String?, button: Int32) {
		accessoryView.update(title: title, subtitle: subtitle, button: Int(button))
		loadArtwork(artworkUrl)
	}

	func setPaging(canNewer: Bool, canOlder: Bool) {
		accessoryView.canNewer = canNewer
		accessoryView.canOlder = canOlder
	}

	func setContentAtTop(atTop: Bool) {
		self.atTop = atTop
		settle()
	}

	func setAccessoryMenu(menu: PhoneAccessoryMenu) {
		menuPresenter.update(menu)
	}

	func setCast(available: Bool, casting: Bool) {
		accessoryView.setCast(available: available, casting: casting)
	}

	func setTopButtons(buttons: PhoneTopButtons) {
		topBar.set(buttons)
	}

	func setTopBackProgress(progress: Float) {
		topBar.setBackProgress(Double(progress))
	}

	func setTopListener(listener: PlatformPhoneTopBarListener?) {
		topListener = listener
	}

	private lazy var cardMenu: PhoneCardMenuPresenter = {
		let presenter = PhoneCardMenuPresenter()
		// 卡片抬起来时停掉各标签页挂在 Compose 上的那颗拖动手势 (见 PhoneCardMenuPresenter.onLift)
		presenter.onLift = { [weak self] lifted in
			self?.pages.forEach { $0.proxy.panGestureRecognizer.isEnabled = !lifted }
		}
		return presenter
	}()

	func setCardMenuSource(source: PhoneCardMenuSource?) {
		cardMenu.source = source
	}

	private let filterSheet = PhoneFilterSheetPresenter()

	func showFilterSheet(sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener) {
		guard let host = composeView?.window?.rootViewController else { return }
		filterSheet.show(sheet, listener: listener, from: host)
	}

	func hideFilterSheet() {
		filterSheet.hide()
	}

	private let reorderSheet = PhoneReorderSheetPresenter()

	func showReorderSheet(sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener) {
		guard let host = composeView?.window?.rootViewController else { return }
		reorderSheet.show(sheet, listener: listener, from: host)
	}

	func hideReorderSheet() {
		reorderSheet.hide()
	}

	/// 应用的主题色: 盖在 Compose 上面的这一层 (底栏、常驻条、顶上那一行) 都从它继承 tintColor, 系统那几处不再是默认的蓝。
	func setAccentColor(argb: Int32) {
		let value = UInt32(bitPattern: argb)
		let color = UIColor(
			red: CGFloat((value >> 16) & 0xFF) / 255,
			green: CGFloat((value >> 8) & 0xFF) / 255,
			blue: CGFloat(value & 0xFF) / 255,
			alpha: CGFloat((value >> 24) & 0xFF) / 255
		)
		overlay.tintColor = color
		cardMenu.accent = color
		tabs.tabBar.tintColor = color
	}

	/// 应用的深浅色设置 (0 跟随系统、1 浅色、2 深色; 见 PlatformPhoneTabBar.setInterfaceStyle)。应用固定了深浅色时整个窗口照它 ——
	/// 底栏、顶上那一行、常驻条、系统面板与长按菜单都从窗口继承; 跟随系统时撤掉覆盖 (Compose 读「系统是不是深色」读的就是窗口, 不能盖住)。
	private var interfaceStyle: UIUserInterfaceStyle = .unspecified

	func setInterfaceStyle(style: Int32) {
		interfaceStyle = style == 1 ? .light : style == 2 ? .dark : .unspecified
		applyInterfaceStyle()
	}

	private func applyInterfaceStyle() {
		for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
			for window in scene.windows { window.overrideUserInterfaceStyle = interfaceStyle }
		}
	}

	func setListener(listener: PlatformPhoneTabBarListener?) {
		self.listener = listener
	}

	// MARK: UITabBarControllerDelegate

	/// 点了已选中的那个也报给外壳 (那一叠退回最上面, 见 Kotlin 的 TouchPhoneTabStacks.select)
	func tabBarController(_ tabBarController: UITabBarController, shouldSelectTab tab: UITab) -> Bool {
		if tab === tabBarController.selectedTab, let index = tabItems.firstIndex(where: { $0 === tab }) {
			listener?.onTabSelected(index: Int32(index))
		}
		return true
	}

	func tabBarController(_ tabBarController: UITabBarController, didSelectTab selectedTab: UITab, previousTab: UITab?) {
		guard selectedTab !== previousTab else { return }
		attachPan()
		listener?.onTabSelected(index: Int32(selectedTabIndex))
	}

	// MARK: 常驻条的图

	private func loadArtwork(_ url: String?) {
		guard artworkUrl != url else { return }
		artworkUrl = url
		guard let url, let target = URL(string: url) else {
			accessoryView.setArtwork(nil)
			return
		}
		if let cached = artworkCache.object(forKey: url as NSString) {
			accessoryView.setArtwork(cached)
			return
		}
		accessoryView.setArtwork(nil)
		URLSession.shared.dataTask(with: target) { [weak self] data, _, _ in
			guard let data, let image = UIImage(data: data) else { return }
			DispatchQueue.main.async {
				guard let self else { return }
				self.artworkCache.setObject(image, forKey: url as NSString)
				if self.artworkUrl == url { self.accessoryView.setArtwork(image) }
			}
		}.resume()
	}
}

/// 只把落在 [interactiveViews] 里的点按留给自己, 别的都返回 nil, 让下面的 Compose 页面接。
@available(iOS 26.0, *)
final class PhoneTabBarPassthroughView: UIView {
	var interactiveViews: () -> [UIView] = { [] }

	override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
		guard let hit = super.hitTest(point, with: event) else { return nil }
		for view in interactiveViews() where hit.isDescendant(of: view) {
			return hit
		}
		return nil
	}
}

/// 每个标签一页, 里面一个看不见的滚动视图 (系统底栏照它的滚动收起 / 展开, 见 NativePhoneTabBar)。
@available(iOS 26.0, *)
final class PhoneTabScrollProxyController: UIViewController, UIScrollViewDelegate {
	let proxy = PhoneTabProxyScrollView()
	/// 手指松开且惯性停下时。
	var onSettled: (() -> Void)?

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .clear
		proxy.frame = view.bounds
		proxy.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		proxy.contentInsetAdjustmentBehavior = .never
		proxy.showsVerticalScrollIndicator = false
		proxy.showsHorizontalScrollIndicator = false
		proxy.alwaysBounceVertical = true
		proxy.backgroundColor = .clear
		// 点状态栏回顶由 PhoneStatusBarTapCatcher 接, 这颗不抢 (它滚回顶只会把底栏展开, 页面不动)
		proxy.scrollsToTop = false
		proxy.delegate = self
		view.addSubview(proxy)
		setContentScrollView(proxy, for: .bottom)
	}

	override func viewDidLayoutSubviews() {
		super.viewDidLayoutSubviews()
		// 内容很高, 往哪边拖都滚得动 (只当收起的信号源)
		let size = CGSize(width: view.bounds.width, height: 200_000)
		if proxy.contentSize != size { proxy.contentSize = size }
	}

	/// 把滚动视图的拖动手势挂到 [view] (Compose 页面) 上, 不吃、不耽误触摸。
	func attachPan(to view: UIView) {
		let pan = proxy.panGestureRecognizer
		pan.cancelsTouchesInView = false
		pan.delaysTouchesBegan = false
		pan.delaysTouchesEnded = false
		if pan.view !== view { view.addGestureRecognizer(pan) }
	}

	/// 拖动手势挂回滚动视图自己身上。
	func detachPan() {
		let pan = proxy.panGestureRecognizer
		if pan.view !== proxy { proxy.addGestureRecognizer(pan) }
	}

	/// 手指不在拖、也没在惯性滚时: 页面在顶上就摆回 0, 不在就摆到中间。
	func settle(atTop: Bool) {
		guard !proxy.isDragging, !proxy.isDecelerating else { return }
		let y: CGFloat = atTop ? 0 : 100_000
		if proxy.contentOffset.y != y { proxy.setContentOffset(CGPoint(x: 0, y: y), animated: false) }
	}

	func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
		if !decelerate { onSettled?() }
	}

	func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
		onSettled?()
	}
}

/// 接状态栏点按 (iOS 的「点顶上回到最上面」): 系统把点按交给离状态栏最近、开着 scrollsToTop 的滚动视图, 先问它的代理要不要滚
/// (scrollViewShouldScrollToTop)。Compose 的页面不是 UIScrollView, 接不到; 这颗看不见的滚动视图贴在屏顶 (1pt 高), 问到时报给外壳
/// ([onTap], 前台那一页的主列表滚回顶上) 并答「不滚」。内容比它高一点、停在中间: 已经在顶上的滚动视图系统不问。
/// 摆在只把点按交给底栏的那层上, 不接触摸。
@available(iOS 26.0, *)
final class PhoneStatusBarTapCatcher: NSObject, UIScrollViewDelegate {
	private let scrollView = UIScrollView()
	var onTap: (() -> Void)?

	override init() {
		super.init()
		scrollView.scrollsToTop = true
		scrollView.showsVerticalScrollIndicator = false
		scrollView.showsHorizontalScrollIndicator = false
		scrollView.backgroundColor = .clear
		scrollView.contentInsetAdjustmentBehavior = .never
		scrollView.delegate = self
	}

	func install(in container: UIView) {
		scrollView.frame = CGRect(x: 0, y: 0, width: container.bounds.width, height: 1)
		scrollView.autoresizingMask = [.flexibleWidth]
		scrollView.contentSize = CGSize(width: 1, height: 3)
		scrollView.contentOffset = CGPoint(x: 0, y: 1)
		container.addSubview(scrollView)
	}

	func scrollViewShouldScrollToTop(_ scrollView: UIScrollView) -> Bool {
		onTap?()
		return false
	}
}

/// 拖动手势与 Compose 的手势同时成立 (不然 Compose 的先认下触摸, 这颗起不来), 只认竖着拖 (横滑留给轮播)。
@available(iOS 26.0, *)
final class PhoneTabProxyScrollView: UIScrollView {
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
}

/// 常驻条里的内容 (系统给套上玻璃): 左边一张方图 (剧照居中裁, 没有图时画占位), 中间番名与「第 N 集 · 状态」, 右边投屏开关 (连着电视才有,
/// 收起时藏) 与播放 / 暂停。点别处 = 进播放页, 按住 = 系统菜单 (由 PhoneAccessoryMenuPresenter 挂在这上面); 左右滑 = 翻播放记录 (照 Apple Music 的迷你播放器: 内容跟着手指在玻璃里滑,
/// 松手过了四分之一宽或甩得快就翻过去 —— 滑出去、等新内容到了从另一边滑进来; 翻不动的那边拉着回弹)。见 Kotlin 的 PlatformPhoneTabBarListener。
@available(iOS 26.0, *)
final class PhoneNowPlayingAccessoryView: UIView {
	var onTap: (() -> Void)?
	var onButton: (() -> Void)?
	var onCast: (() -> Void)?
	/// 翻过去了: true = 往左 (更早的播放记录)。
	var onSwipe: ((Bool) -> Void)?
	var canNewer = false
	var canOlder = false

	private let art = UIImageView()
	private let titleLabel = UILabel()
	private let subtitleLabel = UILabel()
	private let button = UIButton(type: .system)
	private let castButton = UIButton(type: .system)
	/// 连着电视 (投屏开关才显示)。
	private var castAvailable = false
	private let row = UIStackView()
	private lazy var pan = UIPanGestureRecognizer(target: self, action: #selector(panned(_:)))
	/// 翻过去后新内容从哪边滑进来 (横向起点); nil = 没在翻。
	private var pendingSlideIn: CGFloat?

	override init(frame: CGRect) {
		super.init(frame: frame)
		clipsToBounds = true
		art.contentMode = .scaleAspectFill
		art.backgroundColor = .tertiarySystemFill
		art.tintColor = .secondaryLabel
		art.layer.cornerRadius = 6
		art.layer.cornerCurve = .continuous
		art.clipsToBounds = true
		art.translatesAutoresizingMaskIntoConstraints = false
		setArtwork(nil)

		// 尺寸照 Apple Music 的常驻条 (展开、收起两态一样): 左边空 16、图 30、图与字空 8、两行都是 13 (标题半粗、副标题常规, 同一个颜色),
		// 右边按钮 44 宽、离边 8 (按钮中心离边 30, 同 Apple Music 最右那颗), 播放字形 14
		titleLabel.font = .systemFont(ofSize: 13, weight: .semibold)
		titleLabel.textColor = .label
		subtitleLabel.font = .systemFont(ofSize: 13)
		subtitleLabel.textColor = .label

		let texts = UIStackView(arrangedSubviews: [titleLabel, subtitleLabel])
		texts.axis = .vertical
		texts.spacing = 0

		button.tintColor = .label
		button.addAction(UIAction { [weak self] _ in self?.onButton?() }, for: .touchUpInside)
		button.translatesAutoresizingMaskIntoConstraints = false

		// 投屏是开关 (点一下开 / 关「播放到电视」): 切换时轻轻一震
		castButton.addAction(UIAction { [weak self] _ in
			UISelectionFeedbackGenerator().selectionChanged()
			self?.onCast?()
		}, for: .touchUpInside)
		castButton.translatesAutoresizingMaskIntoConstraints = false

		// 投屏与播放挨着 (各 44 宽, 中心相距 44, 同 Apple Music 的播放与快进); 播放一直在最右, 收起时只留它
		for view in [art, texts, castButton, button] { row.addArrangedSubview(view) }
		row.axis = .horizontal
		row.alignment = .center
		row.spacing = 8
		row.setCustomSpacing(0, after: castButton)
		row.translatesAutoresizingMaskIntoConstraints = false
		addSubview(row)
		NSLayoutConstraint.activate([
			art.widthAnchor.constraint(equalToConstant: 30),
			art.heightAnchor.constraint(equalToConstant: 30),
			button.heightAnchor.constraint(equalToConstant: 44),
			castButton.heightAnchor.constraint(equalToConstant: 44),
			row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 16),
			row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -8),
			row.topAnchor.constraint(equalTo: topAnchor),
			row.bottomAnchor.constraint(equalTo: bottomAnchor),
		])
		// 两颗键的宽度约束让一点 (999): 藏起来时 UIStackView 要把它压成 0 宽, 写死 44 会跟那条冲突
		for view in [button, castButton] {
			let width = view.widthAnchor.constraint(equalToConstant: 44)
			width.priority = UILayoutPriority(999)
			width.isActive = true
		}
		addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tapped)))
		addGestureRecognizer(pan)
		setCast(available: false, casting: false)
		registerForTraitChanges([UITraitTabAccessoryEnvironment.self]) { (view: PhoneNowPlayingAccessoryView, _: UITraitCollection) in
			view.updateCastVisibility()
		}
	}

	/// 常驻条上那张图 (菜单的预览卡用同一张)。
	var artImage: UIImage? { art.contentMode == .scaleAspectFill ? art.image : nil }

	/// 投屏开关: [available] = 连着电视; [casting] = 「播放到电视」开着 (实心、强调色)。
	func setCast(available: Bool, casting: Bool) {
		castAvailable = available
		castButton.setImage(UIImage(systemName: casting ? "tv.fill" : "tv", withConfiguration: UIImage.SymbolConfiguration(pointSize: 15, weight: .medium)), for: .normal)
		castButton.tintColor = casting ? .tintColor : .label
		updateCastVisibility()
	}

	/// 没连电视、或常驻条收起 (缩在标签栏那一行里, 窄) 时藏起投屏开关。
	private func updateCastVisibility() {
		castButton.isHidden = !castAvailable || traitCollection.tabAccessoryEnvironment == .inline
	}

	required init?(coder: NSCoder) { fatalError() }

	@objc private func tapped() { onTap?() }

	/// 只认横着拖 (竖着拖留给系统收起底栏那一套)。
	override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
		if gestureRecognizer === pan {
			let v = pan.velocity(in: self)
			return abs(v.x) > abs(v.y)
		}
		return super.gestureRecognizerShouldBegin(gestureRecognizer)
	}

	@objc private func panned(_ gesture: UIPanGestureRecognizer) {
		let tx = gesture.translation(in: self).x
		let width = max(bounds.width, 1)
		switch gesture.state {
		case .changed:
			// 翻不动的那边拉着有阻尼
			let blocked = (tx < 0 && !canOlder) || (tx > 0 && !canNewer)
			let x = blocked ? tx * 0.3 : tx
			row.transform = CGAffineTransform(translationX: x, y: 0)
			row.alpha = 1 - min(abs(x) / width, 1) * 0.6
		case .ended, .cancelled, .failed:
			let vx = gesture.velocity(in: self).x
			let older = tx < 0
			let allowed = older ? canOlder : canNewer
			let far = abs(tx) > width / 4 || abs(vx) > 600
			let sameWay = vx == 0 || (vx < 0) == older
			if gesture.state == .ended && far && allowed && sameWay {
				UIView.animate(withDuration: 0.16, animations: {
					self.row.transform = CGAffineTransform(translationX: older ? -width : width, y: 0)
					self.row.alpha = 0
				}, completion: { _ in
					self.pendingSlideIn = older ? width : -width
					self.onSwipe?(older)
					// 新内容没及时到也滑回来
					DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { self.slideIn() }
				})
			} else {
				UIView.animate(withDuration: 0.35, delay: 0, usingSpringWithDamping: 0.8, initialSpringVelocity: 0, options: [.allowUserInteraction]) {
					self.row.transform = .identity
					self.row.alpha = 1
				}
			}
		default:
			break
		}
	}

	/// 翻过去后新内容从另一边滑进来。
	private func slideIn() {
		guard let from = pendingSlideIn else { return }
		pendingSlideIn = nil
		row.transform = CGAffineTransform(translationX: from, y: 0)
		row.alpha = 0
		UIView.animate(withDuration: 0.32, delay: 0, usingSpringWithDamping: 0.85, initialSpringVelocity: 0, options: [.allowUserInteraction]) {
			self.row.transform = .identity
			self.row.alpha = 1
		}
	}

	/// [button]: 0 不画、1 播放、2 暂停。
	func update(title: String, subtitle: String, button kind: Int) {
		titleLabel.text = title
		subtitleLabel.text = subtitle
		subtitleLabel.isHidden = subtitle.isEmpty
		button.isHidden = kind == 0
		let symbol = kind == 2 ? "pause.fill" : "play.fill"
		button.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 14, weight: .medium)), for: .normal)
		slideIn()
	}

	/// 那一集的剧照; nil = 没有 (或要打码), 画一个占位图标。
	func setArtwork(_ image: UIImage?) {
		if let image {
			art.image = image
			art.contentMode = .scaleAspectFill
		} else {
			art.image = UIImage(systemName: "play.rectangle.fill")
			art.contentMode = .center
		}
	}
}

/// 按住常驻条出的系统菜单 (UIContextMenuInteraction, 照 Apple Music): 上面一张预览卡 (点了进详情页), 下面菜单 (顶上一排小按钮、再往下几段)。
/// 写什么由外壳算好推过来 ([update], 见 Kotlin 的 TouchPhoneAccessoryMenu); 菜单开着时推来新的就原地刷新 (网络检测的结果这类)。
/// 按住的反馈 (按下去的起点用系统默认的)、背景压暗、玻璃、展开动画、震动都是系统的。
/// 点了哪一项 (含预览卡) 都当场报, 跳页不等菜单收完; 跳页要藏的底栏与常驻条由 NativePhoneTabBar 等菜单收回常驻条 ([onEnded]) 再藏。
@available(iOS 26.0, *)
final class PhoneAccessoryMenuPresenter: NSObject, UIContextMenuInteractionDelegate {
	private let listener: () -> PlatformPhoneTabBarListener?
	private let artImage: () -> UIImage?
	private lazy var interaction = UIContextMenuInteraction(delegate: self)
	private var model: PhoneAccessoryMenu?
	private var visible = false
	/// 菜单在收。
	private var ending = false
	/// 菜单收完了 (收回常驻条的动画走完)。
	var onEnded: (() -> Void)?

	/// 菜单开着或正在收。
	var presenting: Bool { visible || ending }

	init(listener: @escaping () -> PlatformPhoneTabBarListener?, artImage: @escaping () -> UIImage?) {
		self.listener = listener
		self.artImage = artImage
	}

	func attach(to view: UIView) {
		view.addInteraction(interaction)
	}

	func update(_ model: PhoneAccessoryMenu) {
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
			let row = UIMenu(title: "", options: .displayInline, children: model.topRow.map { self.action($0) })
			row.preferredElementSize = .medium
			out.append(row)
		}
		for section in model.sections where !section.isEmpty {
			out.append(UIMenu(title: "", options: .displayInline, children: section.map { self.action($0) }))
		}
		return out
	}

	private func action(_ item: PhoneAccessoryMenuItem) -> UIAction {
		var attributes: UIMenuElement.Attributes = []
		if item.destructive { attributes.insert(.destructive) }
		if item.keepsOpen { attributes.insert(.keepsMenuPresented) }
		let key = item.key
		let action = UIAction(title: item.title, image: UIImage(systemName: item.symbol), identifier: UIAction.Identifier(key), attributes: attributes) { [weak self] _ in
			self?.listener()?.onAccessoryMenuAction(key: key)
		}
		action.subtitle = item.subtitle
		return action
	}

	// MARK: UIContextMenuInteractionDelegate

	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
		// 外壳当场推一次带最新进度的 (预览卡这时就要画)
		listener()?.onAccessoryMenuRequested()
		guard let model else { return nil }
		let previewProvider: UIContextMenuContentPreviewProvider? = model.title.isEmpty ? nil : { [weak self] in self?.makePreview() }
		return UIContextMenuConfiguration(
			identifier: nil,
			previewProvider: previewProvider,
			actionProvider: { [weak self] _ in UIMenu(children: self?.children() ?? []) }
		)
	}

	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willDisplayMenuFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
		visible = true
		listener()?.onAccessoryMenuShown()
	}

	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willEndFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
		visible = false
		guard let animator else {
			onEnded?()
			return
		}
		ending = true
		animator.addCompletion { [weak self] in
			self?.ending = false
			self?.onEnded?()
		}
	}

	/// 点了预览卡: 当场进详情页, 菜单照常收回常驻条。
	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration, animator: any UIContextMenuInteractionCommitAnimating) {
		animator.preferredCommitStyle = .dismiss
		listener()?.onAccessoryPreviewTapped()
	}

	private func makePreview() -> UIViewController? {
		guard let model, !model.title.isEmpty else { return nil }
		return PhoneNowPlayingPreviewController(image: artImage(), title: model.title, lines: model.lines, summary: model.summary)
	}
}

/// 菜单上面那张预览卡 (照 Apple Music 的: 左边大方图、番名与几行小字、右边一个 ›)。
/// 有这一集的简介时在图下面整宽排, 至多三行灰字 (图右边那栏番名与两行小字已占去大半, 旁边只剩一行左右的空)。
@available(iOS 26.0, *)
final class PhoneNowPlayingPreviewController: UIViewController {
	private static let padding: CGFloat = 16
	private static let artSide: CGFloat = 92
	private static let summarySpacing: CGFloat = 12

	private let image: UIImage?
	private let titleText: String
	private let lines: [String]
	private let summaryLabel = UILabel()

	init(image: UIImage?, title: String, lines: [String], summary: String) {
		self.image = image
		self.titleText = title
		self.lines = lines
		super.init(nibName: nil, bundle: nil)
		summaryLabel.text = summary
		summaryLabel.font = .systemFont(ofSize: 13)
		summaryLabel.textColor = .secondaryLabel
		summaryLabel.numberOfLines = 3
		summaryLabel.lineBreakMode = .byTruncatingTail
		summaryLabel.isHidden = summary.isEmpty
		// 宽同 Apple Music (屏宽减约 51); 没有简介高 124 (图上下各空 16), 有简介再加图下的空与简介的高
		let width = min(UIScreen.main.bounds.width - 51, 380)
		var height = Self.padding * 2 + Self.artSide
		if !summary.isEmpty {
			let fitted = summaryLabel.sizeThatFits(CGSize(width: width - Self.padding * 2, height: .greatestFiniteMagnitude))
			height += Self.summarySpacing + ceil(fitted.height)
		}
		preferredContentSize = CGSize(width: width, height: height)
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground

		let art = UIImageView(image: image ?? UIImage(systemName: "play.rectangle.fill"))
		art.contentMode = image == nil ? .center : .scaleAspectFill
		art.backgroundColor = .tertiarySystemFill
		art.tintColor = .secondaryLabel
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

		summaryLabel.translatesAutoresizingMaskIntoConstraints = false

		for subview in [art, texts, chevron, summaryLabel] { view.addSubview(subview) }
		NSLayoutConstraint.activate([
			art.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: Self.padding),
			art.topAnchor.constraint(equalTo: view.topAnchor, constant: Self.padding),
			art.widthAnchor.constraint(equalToConstant: Self.artSide),
			art.heightAnchor.constraint(equalToConstant: Self.artSide),
			texts.leadingAnchor.constraint(equalTo: art.trailingAnchor, constant: 16),
			texts.centerYAnchor.constraint(equalTo: art.centerYAnchor),
			texts.trailingAnchor.constraint(lessThanOrEqualTo: chevron.leadingAnchor, constant: -12),
			chevron.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -Self.padding),
			chevron.centerYAnchor.constraint(equalTo: art.centerYAnchor),
			summaryLabel.topAnchor.constraint(equalTo: art.bottomAnchor, constant: Self.summarySpacing),
			summaryLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: Self.padding),
			summaryLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -Self.padding),
		])
	}
}

/// 长按海报卡出系统的菜单 (同 iOS 自带的 app: 卡片抬起成一张预览、背景变糊、下面一个液态玻璃菜单)。卡片是 Compose 画的, 不是一个个原生视图,
/// 所以整个 Compose 视图挂一个 UIContextMenuInteraction, 长按时按位置问外壳 (PhoneCardMenuSource.cardAt) 是哪张卡: 不在卡上不出菜单, 照常交给 Compose。
/// 抬起与落回用那张卡此刻画在屏上的样子 (Compose 视图那一块的快照, 摆在卡片的位置); 落回时再问一次卡片在哪 (列表滚过了就落到新位置, 不在屏上了就原地淡出);
/// 按住后没等菜单出来就滑走了 (列表滚起来), 抬起的那张快照藏掉, 不在原处缩回去留残影 —— 底下的卡片本来就跟着列表走;
/// 落回的快照还在时换了标签、进了别的页或卡片挪了, 同样当场藏掉 (见 checkDismissShot)。
/// 抬起后的预览 (PhoneCardPreviewController): 左边封面、右边番名、原名、季度与连载、评分, 条目信息一查到就填上; 点它同点卡片。
/// 菜单: 几种收藏 (现在是哪种打勾, 点了改成那种), 能取消时 (本地用户收藏着) 下面一项「取消追番」, 点开是要再点一下的确认。
/// 同一个视图上挂着拖放: 按住卡片拖出去是这部的链接 (PhoneCardMenu.shareUrl; 只收文字的地方是 shareText), 按住出了菜单再挪也是拖出去 (系统的做法)。
/// 菜单出来后手指一动, 这串触摸由 PhoneLiftClaimGestureRecognizer 从 Compose 手里要过来, 不然 Compose 当成滚动认下来, 把系统的拖动手势拦掉。
@available(iOS 26.0, *)
final class PhoneCardMenuPresenter: NSObject, UIContextMenuInteractionDelegate, UIDragInteractionDelegate, UIGestureRecognizerDelegate {
	var source: PhoneCardMenuSource?
	private var card: PhoneCardMenu?
	private var details: PhoneCardDetails?
	private weak var preview: PhoneCardPreviewController?
	/// 抬起那一下交给系统的快照
	private weak var liftShot: UIView?
	private var menuShown = false
	/// 点了预览、当场进详情页: 收起时不落回卡片 (卡片那一页正被详情页盖过去), 让系统原地淡掉
	private var committing = false
	private var dragCard: PhoneCardMenu?
	private var dragging = false
	/// 卡片抬起来了 (菜单出来了或拖着): true 时外面停掉页面上那颗收底栏用的拖动手势 (它不在页面的父视图里, 系统不会替它停,
	/// 手指一挪它就当成滚动, 把菜单打断、拖不出去); 收回来了 false 时恢复。
	var onLift: ((Bool) -> Void)?

	/// 菜单收回时交给系统落回卡片的那张快照: 收的过程中手指又拖起来 (列表滚了), 当场藏掉, 不在原处留影子 (底下的真卡片跟着列表走)
	private weak var dismissShot: UIView?

	/// 只看手指有没有拖起来的识别 (同时成立、不吃触摸, 不耽误 Compose)
	private lazy var scrollWatch: UIPanGestureRecognizer = {
		let pan = UIPanGestureRecognizer(target: self, action: #selector(fingerDragged(_:)))
		pan.cancelsTouchesInView = false
		pan.delaysTouchesBegan = false
		pan.delaysTouchesEnded = false
		pan.delegate = self
		return pan
	}()

	@objc private func fingerDragged(_ pan: UIPanGestureRecognizer) {
		guard pan.state == .began, dismissShot != nil else { return }
		hideDismissShot()
	}

	/// 落回的那张快照还在时每帧问一次卡片在哪 ([checkDismissShot]): 系统的落回动画收尾比看上去长, 快照一直盖在 Compose 视图上, 这时换了标签、
	/// 进了别的页 (卡片不在前台, 问不到) 或卡片挪了 (轮播换了一部), 快照当场藏掉, 不在新内容上留一会儿。动画收完 ([willEndFor] 的 completion) 或
	/// 过了 [dismissWatchLimit] 秒不再问。
	private var dismissWatch: CADisplayLink?
	private var dismissTarget: (key: String, frame: CGRect)?
	private var dismissWatchUntil: CFTimeInterval = 0
	private static let dismissWatchLimit: CFTimeInterval = 2

	private func watchDismissShot(key: String, frame: PhoneCardFrame) {
		stopDismissWatch()
		dismissTarget = (key, rect(frame))
		dismissWatchUntil = CACurrentMediaTime() + Self.dismissWatchLimit
		let link = CADisplayLink(target: self, selector: #selector(checkDismissShot))
		link.add(to: .main, forMode: .common)
		dismissWatch = link
	}

	@objc private func checkDismissShot() {
		guard dismissShot != nil, let target = dismissTarget, CACurrentMediaTime() < dismissWatchUntil else {
			stopDismissWatch()
			return
		}
		guard let now = source?.frameOf(key: target.key) else {
			hideDismissShot()
			return
		}
		let frame = rect(now)
		if abs(frame.minX - target.frame.minX) > 0.5 || abs(frame.minY - target.frame.minY) > 0.5 { hideDismissShot() }
	}

	private func hideDismissShot() {
		dismissShot?.alpha = 0
		dismissShot = nil
		stopDismissWatch()
	}

	private func stopDismissWatch() {
		dismissWatch?.invalidate()
		dismissWatch = nil
		dismissTarget = nil
	}

	/// 卡片抬着时手指一动就认下来, 把这串触摸从 Compose 手里要过来 (见 PhoneLiftClaimGestureRecognizer)
	private lazy var liftClaim: PhoneLiftClaimGestureRecognizer = {
		let claim = PhoneLiftClaimGestureRecognizer(target: nil, action: nil)
		claim.isLifted = { [weak self] in self?.lifted ?? false }
		claim.onBegan = { [weak self] in self?.logGestures("move") }
		claim.delegate = self
		return claim
	}()

	private weak var hostView: UIView?

	/// 拖不出去时查是哪颗手势先认了、哪颗失败了: 抬起、抬起后手指第一下挪动、收起时, Compose 视图上下各颗手势的状态记一行 (经外壳的日志)。
	/// 状态: 0 等着、1 认了、2 进行中、3 完了、4 取消、5 失败; 带 x 的是停用的。
	private func logGestures(_ moment: String) {
		guard let key = card?.key ?? dragCard?.key, let host = hostView else { return }
		var states: [String] = []
		func walk(_ view: UIView, depth: Int) {
			for g in view.gestureRecognizers ?? [] {
				states.append("\(type(of: g)):\(g.state.rawValue)\(g.isEnabled ? "" : "x")")
			}
			guard depth < 4 else { return }
			for sub in view.subviews { walk(sub, depth: depth + 1) }
		}
		walk(host, depth: 0)
		source?.onCardMenuAction(key: key, itemKey: "gestures-\(moment) [\(states.joined(separator: " "))]")
	}

	/// 只看手指的那颗与系统的菜单、拖放都同时成立; 抬着时要触摸的那颗 ([liftClaim]) 只跟 Compose 视图里面各层自己的手势 (Compose 的触摸识别) 互斥:
	/// 它一认, Compose 按自己的规矩 (canBePreventedByGestureRecognizer) 取消这串触摸
	func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
		guard gestureRecognizer === liftClaim, let root = gestureRecognizer.view, let other = otherGestureRecognizer.view else { return true }
		return !(other !== root && other.isDescendant(of: root))
	}

	/// 应用的主题色 (预览上的评分用它, 同详情页的「★ 评分」)
	var accent: UIColor = .systemOrange

	/// 卡片抬起 / 放下: 停 / 恢复收底栏的拖动手势, 并报给外壳 (轮播抬着时不自动换下一部, 见 TvWallCardSystemMenu.lifted)
	private var lifted = false

	private func setLifted(_ value: Bool) {
		guard value != lifted else { return }
		lifted = value
		onLift?(value)
		if let key = card?.key ?? dragCard?.key { source?.onCardMenuAction(key: key, itemKey: value ? "lifted" : "dropped") }
	}

	func attach(to view: UIView) {
		hostView = view
		view.addGestureRecognizer(scrollWatch)
		view.addGestureRecognizer(liftClaim)
		let drag = UIDragInteraction(delegate: self)
		// iPhone 上拖放默认关着
		drag.isEnabled = true
		// 抬起时别的手势照样能认 (系统默认): 抬起后手指一挪, 要触摸的那颗 (liftClaim) 与看手指的那颗都会认下来,
		// 不许同时认的话系统当场放弃这次拖动。Compose 的滚动由 liftClaim 拦下 (见上)
		drag.allowsSimultaneousRecognitionDuringLift = true
		// 拖放先装、菜单后装: 菜单出来后触摸整串归菜单 (页面上的手势收不到挪动), 从预览上接着拖出去要靠菜单把拖动交给同一个视图上已有的拖放
		view.addInteraction(drag)
		view.addInteraction(UIContextMenuInteraction(delegate: self))
	}

	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
		guard let source, let view = interaction.view,
			let card = source.cardAt(x: Double(location.x), y: Double(location.y)) else { return nil }
		self.card = card
		details = nil
		menuShown = false
		committing = false
		let key = card.key
		// 条目信息现在就去查, 预览出来时多半已经有了; 晚到的直接填进已经出来的预览
		source.details(key: key, callback: PhoneCardDetailsReceiver { [weak self] details in
			guard let self, self.card?.key == key else { return }
			self.details = details
			self.preview?.apply(details)
		})
		let cover = snapshot(of: card.frame, in: view)
		let width = min(view.bounds.width - 32, 420)
		return UIContextMenuConfiguration(
			identifier: key as NSString,
			previewProvider: { [weak self] in
				let controller = PhoneCardPreviewController(cover: cover, card: card, width: width, accent: self?.accent ?? .systemOrange)
				if let details = self?.details { controller.apply(details) }
				self?.preview = controller
				return controller
			},
			actionProvider: { _ in
				// 打开时才查现在是哪种收藏
				UIMenu(children: [
					UIDeferredMenuElement.uncached { completion in
						source.menu(key: key, callback: PhoneCardMenuReceiver { content in
							completion(Self.menuElements(content, key: key, source: source))
						})
					},
				])
			}
		)
	}

	private static func menuElements(_ content: PhoneCardMenuContent, key: String, source: PhoneCardMenuSource) -> [UIMenuElement] {
		let states = content.states.map { item in
			UIAction(title: item.title, image: item.symbol.isEmpty ? nil : UIImage(systemName: item.symbol), state: item.checked ? .on : .off) { _ in
				source.onCardMenuAction(key: key, itemKey: item.key)
			}
		}
		var elements: [UIMenuElement] = [UIMenu(options: .displayInline, children: states)]
		if let remove = content.remove {
			let confirm = UIAction(title: remove.confirmTitle, subtitle: remove.note, image: UIImage(systemName: "trash"), attributes: .destructive) { _ in
				source.onCardMenuAction(key: key, itemKey: remove.key)
			}
			elements.append(UIMenu(options: .displayInline, children: [
				UIMenu(title: remove.title, image: UIImage(systemName: "trash"), options: .destructive, children: [confirm]),
			]))
		}
		return elements
	}

	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		configuration: UIContextMenuConfiguration,
		highlightPreviewForItemWithIdentifier identifier: NSCopying
	) -> UITargetedPreview? {
		guard let card, let view = interaction.view, let preview = targetedPreview(card.frame, card: card, in: view) else { return nil }
		liftShot = preview.view
		return preview
	}

	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willDisplayMenuFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		menuShown = true
		setLifted(true)
		logGestures("lift")
	}

	/// 没出菜单就结束了 (按住后滑走, 列表滚了起来): 抬起的快照藏掉, 不在原处缩回去
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willEndFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		if !menuShown { liftShot?.alpha = 0 }
		logGestures("end")
		if !dragging { setLifted(false) }
		animator?.addCompletion { [weak self] in
			self?.dismissShot = nil
			self?.stopDismissWatch()
		}
	}

	/// 落回时卡片在哪再问一次: 列表滚过了跟着落到新位置; 不在屏上了 (nil) 系统原地淡出。
	/// 点了预览进详情页时不落回 (落回去的那张会压在滑进来的详情页上), 也是原地淡出
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		configuration: UIContextMenuConfiguration,
		dismissalPreviewForItemWithIdentifier identifier: NSCopying
	) -> UITargetedPreview? {
		guard !committing, let card, let view = interaction.view, let frame = source?.frameOf(key: card.key),
			let preview = targetedPreview(frame, card: card, in: view) else { return nil }
		dismissShot = preview.view
		watchDismissShot(key: card.key, frame: frame)
		return preview
	}

	/// 点了抬起后的预览: 同点卡片, 当场进详情页 (详情页从后面进来, 预览在上面淡出; 不等预览退完再进)
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration,
		animator: any UIContextMenuInteractionCommitAnimating
	) {
		guard let card, let source else { return }
		committing = true
		animator.preferredCommitStyle = .pop
		source.onCardMenuAction(key: card.key, itemKey: "preview")
	}

	// MARK: 拖出去 = 这部的链接

	func dragInteraction(_ interaction: UIDragInteraction, itemsForBeginning session: UIDragSession) -> [UIDragItem] {
		guard let source, let view = interaction.view else { return [] }
		let location = session.location(in: view)
		guard let card = source.cardAt(x: Double(location.x), y: Double(location.y)), let url = URL(string: card.shareUrl) else { return [] }
		dragCard = card
		let provider = NSItemProvider(object: url as NSURL)
		provider.registerObject(card.shareText as NSString, visibility: .all)
		provider.suggestedName = card.title
		let item = UIDragItem(itemProvider: provider)
		item.localObject = card.key
		source.onCardMenuAction(key: card.key, itemKey: "drag-items")
		return [item]
	}

	/// 拖动的几步报给外壳记日志 (拖不出去时看停在哪一步): 抬起、松手作罢
	func dragInteraction(_ interaction: UIDragInteraction, willAnimateLiftWith animator: any UIDragAnimating, session: UIDragSession) {
		if let card = dragCard { source?.onCardMenuAction(key: card.key, itemKey: "drag-lift") }
	}

	func dragInteraction(_ interaction: UIDragInteraction, item: UIDragItem, willAnimateCancelWith animator: any UIDragAnimating) {
		if let card = dragCard { source?.onCardMenuAction(key: card.key, itemKey: "drag-cancel") }
	}

	func dragInteraction(_ interaction: UIDragInteraction, previewForLifting item: UIDragItem, session: UIDragSession) -> UITargetedDragPreview? {
		guard let card = dragCard, let view = interaction.view, let shot = snapshot(of: card.frame, in: view) else { return nil }
		let bounds = rect(card.frame)
		shot.frame = CGRect(origin: .zero, size: bounds.size)
		let parameters = UIDragPreviewParameters()
		parameters.visiblePath = UIBezierPath(roundedRect: shot.bounds, cornerRadius: CGFloat(card.cornerRadius))
		parameters.backgroundColor = .clear
		let target = UIDragPreviewTarget(container: view, center: CGPoint(x: bounds.midX, y: bounds.midY))
		return UITargetedDragPreview(view: shot, parameters: parameters, target: target)
	}

	func dragInteraction(_ interaction: UIDragInteraction, sessionIsRestrictedToDraggingApplication session: UIDragSession) -> Bool {
		false
	}

	/// 拖出去了 / 拖完了: 报给外壳记一行 (认不认这个字由外壳定, 只记日志), 收底栏的手势跟着停 / 恢复
	func dragInteraction(_ interaction: UIDragInteraction, sessionWillBegin session: UIDragSession) {
		dragging = true
		setLifted(true)
		if let card = dragCard { source?.onCardMenuAction(key: card.key, itemKey: "drag-begin") }
	}

	func dragInteraction(_ interaction: UIDragInteraction, session: UIDragSession, didEndWith operation: UIDropOperation) {
		dragging = false
		setLifted(false)
		if let card = dragCard { source?.onCardMenuAction(key: card.key, itemKey: "drag-end-\(operation.rawValue)") }
	}

	func dragInteraction(_ interaction: UIDragInteraction, sessionAllowsMoveOperation session: UIDragSession) -> Bool {
		false
	}

	private func rect(_ frame: PhoneCardFrame) -> CGRect {
		CGRect(x: frame.x, y: frame.y, width: frame.width, height: frame.height)
	}

	/// Compose 视图那一块此刻画在屏上的样子
	private func snapshot(of frame: PhoneCardFrame, in view: UIView) -> UIView? {
		view.resizableSnapshotView(from: rect(frame), afterScreenUpdates: false, withCapInsets: .zero)
	}

	private func targetedPreview(_ frame: PhoneCardFrame, card: PhoneCardMenu, in view: UIView) -> UITargetedPreview? {
		let bounds = rect(frame)
		guard let shot = snapshot(of: frame, in: view) else { return nil }
		shot.frame = CGRect(origin: .zero, size: bounds.size)
		let parameters = UIPreviewParameters()
		parameters.visiblePath = UIBezierPath(roundedRect: shot.bounds, cornerRadius: CGFloat(card.cornerRadius))
		parameters.backgroundColor = .clear
		let target = UIPreviewTarget(container: view, center: CGPoint(x: bounds.midX, y: bounds.midY))
		return UITargetedPreview(view: shot, parameters: parameters, target: target)
	}
}

/// 卡片抬着 (菜单出来了) 时手指一动就认下来的手势, 挂在 Compose 视图上, 只为把这串触摸从 Compose 手里要过来。
/// Compose 的触摸识别 (TouchesGestureRecognizer) 跟着手指时, 对外面挂上来的手势一律「能拦」(canPreventGestureRecognizer): 菜单出来后手指一挪,
/// 它把挪动当成滚动认下来, 系统还没开始的拖动手势就被它拦掉, 卡片拖不出去。这颗抢在它前面认 (抬着之后的第一下挪动就认, 用不着过滚动的门槛),
/// Compose 那边被它拦下时自己取消这串触摸 (Compose 收到取消, 不留按着的手指)。与系统的菜单、拖放同时成立 (见 PhoneCardMenuPresenter 的代理), 不拦它们;
/// 没抬着时一直不认, 手指抬起就作罢。
@available(iOS 26.0, *)
final class PhoneLiftClaimGestureRecognizer: UIGestureRecognizer {
	var isLifted: () -> Bool = { false }
	/// 认下来那一刻 (记日志用)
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

/// 外壳查好预览上的详细信息交回来 (PhoneCardMenuSource.details)
@available(iOS 26.0, *)
final class PhoneCardDetailsReceiver: NSObject, PhoneCardDetailsCallback {
	private let done: (PhoneCardDetails) -> Void
	init(_ done: @escaping (PhoneCardDetails) -> Void) { self.done = done }
	func onDetails(details: PhoneCardDetails) { done(details) }
}

/// 外壳查好菜单交回来 (PhoneCardMenuSource.menu)
@available(iOS 26.0, *)
final class PhoneCardMenuReceiver: NSObject, PhoneCardMenuCallback {
	private let done: (PhoneCardMenuContent) -> Void
	init(_ done: @escaping (PhoneCardMenuContent) -> Void) { self.done = done }
	func onMenu(content: PhoneCardMenuContent) { done(content) }
}

/// 长按海报卡抬起后的预览 (照别家 app): 左边封面, 右边番名 (粗, 至多三行)、原名、「季度 · 连载 · 共几话」、「★ 评分 #排名 · 人数」(星与分数用应用的主题色, 同详情页);
/// 灰字简介 (Bangumi 的, 没有就不排) 接在右边那栏下面, 封面旁边剩几行排几行 (至少两行); 横的预览简介在字下面整宽至多三行。
/// 先写卡片上的字 (番名与那行小字), 封面先用卡片那一块的快照; 条目信息到了 ([apply]) 填上并换大图, 高度跟着变 (系统把预览的变化做成动画)。
@available(iOS 26.0, *)
final class PhoneCardPreviewController: UIViewController {
	private static let imageCache = NSCache<NSString, UIImage>()
	private static let artSize = CGSize(width: 104, height: 148)
	private static let padding: CGFloat = 16
	private static let spacing: CGFloat = 16
	private static let minSummaryLines = 2
	private static let landscapeSummaryLines = 3

	private let cover: UIView?
	private let card: PhoneCardMenu
	private let width: CGFloat
	private let art = UIView()
	private let artImage = UIImageView()
	private let titleLabel = UILabel()
	private let originalLabel = UILabel()
	private let metaLabel = UILabel()
	private let ratingLabel = UILabel()
	private let texts = UIStackView()
	private let summaryLabel = UILabel()
	private var loadingUrl: String?

	private let accent: UIColor

	/// 横的卡 (探索页的轮播): 预览也排成横的 —— 上面一张与卡片同比例的图 (就是卡上那张, 不换竖版海报), 字在下面。
	/// 竖的封面格配横图的话, 抬起时系统从横卡片变形到竖格、先露出裁过的横图再换成海报, 看着先横后竖闪一下
	private let landscape: Bool
	private let artSize: CGSize

	init(cover: UIView?, card: PhoneCardMenu, width: CGFloat, accent: UIColor) {
		self.cover = cover
		self.card = card
		self.width = width
		self.accent = accent
		landscape = card.frame.width > card.frame.height * 1.1
		if landscape {
			let artWidth = width - Self.padding * 2
			artSize = CGSize(width: artWidth, height: (artWidth * CGFloat(card.frame.height / card.frame.width)).rounded())
		} else {
			artSize = Self.artSize
		}
		super.init(nibName: nil, bundle: nil)
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground
		art.layer.cornerRadius = 10
		art.clipsToBounds = true
		art.backgroundColor = .tertiarySystemFill
		art.frame = CGRect(origin: CGPoint(x: Self.padding, y: Self.padding), size: artSize)
		view.addSubview(art)
		// 封面: 先放卡片那一块的快照 (按比例铺满那一格), 大图取到了盖在上面
		if let cover {
			art.addSubview(cover)
			let size = cover.bounds.size
			if size.width > 0, size.height > 0 {
				let scale = max(artSize.width / size.width, artSize.height / size.height)
				cover.transform = CGAffineTransform(scaleX: scale, y: scale)
				cover.center = CGPoint(x: artSize.width / 2, y: artSize.height / 2)
			}
		}
		artImage.frame = art.bounds
		artImage.contentMode = .scaleAspectFill
		art.addSubview(artImage)

		titleLabel.text = card.title
		titleLabel.font = .systemFont(ofSize: 18, weight: .bold)
		titleLabel.numberOfLines = 3
		originalLabel.font = .systemFont(ofSize: 13)
		originalLabel.textColor = .secondaryLabel
		originalLabel.numberOfLines = 1
		originalLabel.isHidden = true
		metaLabel.text = card.subtitle
		metaLabel.font = .systemFont(ofSize: 13)
		metaLabel.textColor = .secondaryLabel
		metaLabel.numberOfLines = 2
		metaLabel.isHidden = card.subtitle.isEmpty
		ratingLabel.numberOfLines = 1
		ratingLabel.isHidden = true
		for label in [titleLabel, originalLabel, metaLabel, ratingLabel] { texts.addArrangedSubview(label) }
		texts.axis = .vertical
		texts.alignment = .leading
		texts.spacing = 6
		texts.setCustomSpacing(4, after: titleLabel)
		view.addSubview(texts)
		summaryLabel.font = .systemFont(ofSize: 13)
		summaryLabel.textColor = .secondaryLabel
		summaryLabel.lineBreakMode = .byTruncatingTail
		summaryLabel.isHidden = true
		view.addSubview(summaryLabel)
		loadCover(card.coverUrl)
		layout()
	}

	/// 条目信息到了: 填上原名、季度与连载、评分、简介, 换大图
	func apply(_ details: PhoneCardDetails) {
		loadViewIfNeeded()
		originalLabel.text = details.originalTitle
		originalLabel.isHidden = details.originalTitle.isEmpty
		if !details.meta.isEmpty {
			metaLabel.text = details.meta
			metaLabel.isHidden = false
		}
		if details.score.isEmpty {
			ratingLabel.isHidden = true
		} else {
			let text = NSMutableAttributedString(
				string: "★ \(details.score)",
				attributes: [.font: UIFont.systemFont(ofSize: 14, weight: .semibold), .foregroundColor: accent]
			)
			if !details.ratingSummary.isEmpty {
				text.append(NSAttributedString(
					string: "  \(details.ratingSummary)",
					attributes: [.font: UIFont.systemFont(ofSize: 13), .foregroundColor: UIColor.secondaryLabel]
				))
			}
			ratingLabel.attributedText = text
			ratingLabel.isHidden = false
		}
		summaryLabel.text = details.summary
		summaryLabel.isHidden = details.summary.isEmpty
		// 横的预览一直用卡上那张横图 (条目的大图是竖版海报)
		if !landscape { loadCover(details.coverUrl) }
		layout()
	}

	/// 竖卡: 字那一栏在封面右边、上边对齐; 简介接在这一栏下面, 行数 = 封面下沿以上还排得下几行, 不到两行按两行 (伸到封面下面)。
	/// 横卡: 字那一栏在图下面, 与图同宽; 简介再往下, 同宽至多三行。
	/// 整张的高 = 封面、字那一栏、简介里最低的那个 + 下留白
	private func layout() {
		let textsX = landscape ? Self.padding : Self.padding + artSize.width + Self.spacing
		let textsY = landscape ? Self.padding + artSize.height + Self.spacing * 0.75 : Self.padding
		let textsWidth = width - textsX - Self.padding
		let fitted = texts.systemLayoutSizeFitting(
			CGSize(width: textsWidth, height: UIView.layoutFittingCompressedSize.height),
			withHorizontalFittingPriority: .required,
			verticalFittingPriority: .fittingSizeLevel
		)
		texts.frame = CGRect(x: textsX, y: textsY, width: textsWidth, height: ceil(fitted.height))
		let textsBottom = texts.frame.maxY
		var bottom = landscape ? textsBottom : max(Self.padding + artSize.height, textsBottom)
		if !summaryLabel.isHidden {
			let summaryY = textsBottom + (landscape ? Self.spacing * 0.75 : Self.spacing * 0.5)
			if landscape {
				summaryLabel.numberOfLines = Self.landscapeSummaryLines
			} else {
				let room = Self.padding + artSize.height - summaryY
				summaryLabel.numberOfLines = max(Self.minSummaryLines, Int(floor(room / summaryLabel.font.lineHeight)))
			}
			let summaryHeight = ceil(summaryLabel.sizeThatFits(CGSize(width: textsWidth, height: .greatestFiniteMagnitude)).height)
			summaryLabel.frame = CGRect(x: textsX, y: summaryY, width: textsWidth, height: summaryHeight)
			bottom = max(bottom, summaryLabel.frame.maxY)
		}
		preferredContentSize = CGSize(width: width, height: bottom + Self.padding)
	}

	private func loadCover(_ url: String) {
		guard !url.isEmpty, url != loadingUrl, let address = URL(string: url) else { return }
		loadingUrl = url
		if let cached = Self.imageCache.object(forKey: url as NSString) {
			artImage.image = cached
			return
		}
		URLSession.shared.dataTask(with: address) { [weak self] data, _, _ in
			guard let data, let image = UIImage(data: data) else { return }
			Self.imageCache.setObject(image, forKey: url as NSString)
			DispatchQueue.main.async {
				guard let self, self.loadingUrl == url else { return }
				UIView.transition(with: self.artImage, duration: 0.2, options: .transitionCrossDissolve) {
					self.artImage.image = image
				}
			}
		}.resume()
	}
}

/// ARGB (Kotlin 那边 Color.toArgb 的整数) 转 UIColor
extension UIColor {
	convenience init(argb: Int32) {
		let value = UInt32(bitPattern: argb)
		self.init(
			red: CGFloat((value >> 16) & 0xFF) / 255,
			green: CGFloat((value >> 8) & 0xFF) / 255,
			blue: CGFloat(value & 0xFF) / 255,
			alpha: CGFloat((value >> 24) & 0xFF) / 255
		)
	}
}

/// 搜索的筛选面板: 系统的 sheet (半屏、往上拉到全屏, 顶上有拖动条, 往下滑关掉), 里面一个导航栈 —— 第一页分组列表 (PhoneFilterSheetController),
/// 点一行推一页选项 (PhoneFilterOptionsController)。写什么、选中了哪些都由外壳给 (PlatformPhoneTabBar.showFilterSheet), 点了只报给外壳,
/// 外壳算好新的再推过来 (原地刷新, 推进去的选项页也跟着刷新)。往下滑关掉算取消。
@available(iOS 26.0, *)
final class PhoneFilterSheetPresenter: NSObject, UIAdaptivePresentationControllerDelegate {
	private var navigation: UINavigationController?
	private var root: PhoneFilterSheetController?
	private var listener: PhoneFilterSheetListener?

	func show(_ sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener, from host: UIViewController) {
		self.listener = listener
		if let root, navigation?.presentingViewController != nil {
			root.update(sheet, listener: listener)
			return
		}
		let root = PhoneFilterSheetController(sheet: sheet, listener: listener)
		let navigation = UINavigationController(rootViewController: root)
		navigation.modalPresentationStyle = .pageSheet
		// 字、按钮与打勾用正文色 (同顶上那一行系统按钮), 不用主题色; 底色照 App (见 PhoneFilterSheet.background), 半屏全屏一样
		navigation.view.tintColor = .label
		let bar = UINavigationBarAppearance()
		bar.configureWithTransparentBackground()
		navigation.navigationBar.standardAppearance = bar
		navigation.navigationBar.scrollEdgeAppearance = bar
		navigation.view.backgroundColor = UIColor(argb: sheet.background)
		if let controller = navigation.sheetPresentationController {
			controller.detents = [.medium(), .large()]
			controller.prefersGrabberVisible = true
			controller.prefersScrollingExpandsWhenScrolledToEdge = true
		}
		navigation.presentationController?.delegate = self
		self.root = root
		self.navigation = navigation
		var top = host
		while let presented = top.presentedViewController { top = presented }
		top.present(navigation, animated: true)
	}

	func hide() {
		guard let navigation else { return }
		self.navigation = nil
		root = nil
		if navigation.presentingViewController != nil { navigation.dismiss(animated: true) }
	}

	/// 往下滑关掉了: 算取消
	func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
		navigation = nil
		root = nil
		listener?.onFilterCancel()
	}
}

/// 筛选面板第一页: 导航栏 取消 / 标题 / 完成, 第一组 (排序、最低评分、年份、季度), 第二组「标签」, 最下面「重置」(没有可重置的时候变灰点不了)。
/// 每行左边名字、右边现在选的 (灰字), 点了推那一行的选项页。
@available(iOS 26.0, *)
final class PhoneFilterSheetController: UITableViewController {
	private(set) var sheet: PhoneFilterSheet
	private(set) var listener: PhoneFilterSheetListener

	init(sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener) {
		self.sheet = sheet
		self.listener = listener
		super.init(style: .insetGrouped)
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		tableView.register(UITableViewCell.self, forCellReuseIdentifier: "row")
		applyBar()
	}

	func update(_ sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener) {
		self.sheet = sheet
		self.listener = listener
		applyBar()
		tableView.reloadData()
		for case let page as PhoneFilterOptionsController in navigationController?.viewControllers ?? [] {
			if let row = (sheet.rows + sheet.tagRows).first(where: { $0.key == page.row.key }) { page.update(row) }
		}
	}

	private func applyBar() {
		tableView.backgroundColor = UIColor(argb: sheet.background)
		navigationController?.view.backgroundColor = UIColor(argb: sheet.background)
		title = sheet.title
		navigationItem.leftBarButtonItem = UIBarButtonItem(primaryAction: UIAction(title: sheet.cancel) { [weak self] _ in
			self?.listener.onFilterCancel()
		})
		let done = UIBarButtonItem(primaryAction: UIAction(title: sheet.done) { [weak self] _ in
			self?.listener.onFilterDone()
		})
		done.style = .done
		navigationItem.rightBarButtonItem = done
	}

	private var hasTags: Bool { !sheet.tagRows.isEmpty }
	private var resetSection: Int { hasTags ? 2 : 1 }

	private func rows(in section: Int) -> [PhoneFilterRow] {
		switch section {
		case 0: return sheet.rows
		case 1 where hasTags: return sheet.tagRows
		default: return []
		}
	}

	override func numberOfSections(in tableView: UITableView) -> Int { resetSection + 1 }

	override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
		section == resetSection ? 1 : rows(in: section).count
	}

	override func tableView(_ tableView: UITableView, titleForHeaderInSection section: Int) -> String? {
		section == 1 && hasTags ? sheet.tagsTitle : nil
	}

	override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
		let cell = tableView.dequeueReusableCell(withIdentifier: "row", for: indexPath)
		if indexPath.section == resetSection {
			var content = cell.defaultContentConfiguration()
			content.text = sheet.reset
			content.textProperties.alignment = .center
			content.textProperties.color = sheet.resetEnabled ? .tintColor : .tertiaryLabel
			cell.contentConfiguration = content
			cell.backgroundColor = UIColor(argb: sheet.rowBackground)
			cell.accessoryType = .none
			cell.selectionStyle = sheet.resetEnabled ? .default : .none
			return cell
		}
		let row = rows(in: indexPath.section)[indexPath.row]
		cell.backgroundColor = UIColor(argb: sheet.rowBackground)
		var content = UIListContentConfiguration.valueCell()
		content.text = row.title
		content.secondaryText = row.value
		content.secondaryTextProperties.numberOfLines = 1
		content.prefersSideBySideTextAndSecondaryText = true
		cell.contentConfiguration = content
		cell.accessoryType = .disclosureIndicator
		cell.selectionStyle = .default
		return cell
	}

	override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
		tableView.deselectRow(at: indexPath, animated: true)
		if indexPath.section == resetSection {
			if sheet.resetEnabled { listener.onFilterReset() }
			return
		}
		let row = rows(in: indexPath.section)[indexPath.row]
		navigationController?.pushViewController(PhoneFilterOptionsController(row: row, owner: self, colors: (sheet.background, sheet.rowBackground)), animated: true)
	}
}

/// 一行的选项页: 选着的打勾; 单选点了报给外壳并退回第一页, 多选点了切换、留在这一页。
@available(iOS 26.0, *)
final class PhoneFilterOptionsController: UITableViewController {
	private(set) var row: PhoneFilterRow
	private weak var owner: PhoneFilterSheetController?
	private let colors: (background: Int32, row: Int32)

	init(row: PhoneFilterRow, owner: PhoneFilterSheetController, colors: (Int32, Int32)) {
		self.row = row
		self.owner = owner
		self.colors = colors
		super.init(style: .insetGrouped)
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		title = row.title
		tableView.backgroundColor = UIColor(argb: colors.background)
		tableView.register(UITableViewCell.self, forCellReuseIdentifier: "option")
	}

	func update(_ row: PhoneFilterRow) {
		self.row = row
		tableView.reloadData()
	}

	override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { row.options.count }

	override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
		let cell = tableView.dequeueReusableCell(withIdentifier: "option", for: indexPath)
		let option = row.options[indexPath.row]
		var content = cell.defaultContentConfiguration()
		content.text = option.title
		cell.contentConfiguration = content
		cell.backgroundColor = UIColor(argb: colors.row)
		cell.accessoryType = option.selected ? .checkmark : .none
		return cell
	}

	override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
		tableView.deselectRow(at: indexPath, animated: true)
		let option = row.options[indexPath.row]
		owner?.listener.onFilterOption(rowKey: row.key, optionKey: option.key)
		if !row.multiple { navigationController?.popViewController(animated: true) }
	}
}

/// 排先后的面板 (追番页的标签顺序): 系统的 sheet (半屏、往上拉到全屏, 顶上有拖动条, 往下滑关掉算取消), 里面一个编辑态的列表 (PhoneReorderSheetController)。
/// 写什么由外壳给 (PlatformPhoneTabBar.showReorderSheet); 开着时再推来的不换, 不打断正在排的。完成 / 取消只报给外壳, 由外壳收起 (hideReorderSheet)。
@available(iOS 26.0, *)
final class PhoneReorderSheetPresenter: NSObject, UIAdaptivePresentationControllerDelegate {
	private var navigation: UINavigationController?
	private var listener: PhoneReorderSheetListener?

	func show(_ sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener, from host: UIViewController) {
		if navigation?.presentingViewController != nil { return }
		self.listener = listener
		let root = PhoneReorderSheetController(sheet: sheet, listener: listener)
		let navigation = UINavigationController(rootViewController: root)
		navigation.modalPresentationStyle = .pageSheet
		// 字与按钮用正文色 (同筛选面板), 底色照 App (见 PhoneReorderSheet.background)
		navigation.view.tintColor = .label
		let bar = UINavigationBarAppearance()
		bar.configureWithTransparentBackground()
		navigation.navigationBar.standardAppearance = bar
		navigation.navigationBar.scrollEdgeAppearance = bar
		navigation.view.backgroundColor = UIColor(argb: sheet.background)
		if let controller = navigation.sheetPresentationController {
			controller.detents = [.medium(), .large()]
			controller.prefersGrabberVisible = true
			controller.prefersScrollingExpandsWhenScrolledToEdge = true
		}
		navigation.presentationController?.delegate = self
		self.navigation = navigation
		var top = host
		while let presented = top.presentedViewController { top = presented }
		top.present(navigation, animated: true)
	}

	func hide() {
		guard let navigation else { return }
		self.navigation = nil
		if navigation.presentingViewController != nil { navigation.dismiss(animated: true) }
	}

	/// 往下滑关掉了: 算取消
	func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
		navigation = nil
		listener?.onReorderCancel()
	}
}

/// 排序面板的列表: 一打开就在编辑态, 第一组每行右边是系统的拖动把手 (按住拖着换位置, 抬起、让位的动画与震动都是系统的), 不能删、不缩进;
/// 第二组一行「恢复默认顺序」(已经是默认顺序时变灰点不了)。导航栏 取消 / 标题 / 完成, 完成交回排好的 key。
@available(iOS 26.0, *)
final class PhoneReorderSheetController: UITableViewController {
	private let sheet: PhoneReorderSheet
	private let listener: PhoneReorderSheetListener
	private var items: [PhoneReorderItem]

	init(sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener) {
		self.sheet = sheet
		self.listener = listener
		self.items = sheet.items
		super.init(style: .insetGrouped)
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		tableView.register(UITableViewCell.self, forCellReuseIdentifier: "row")
		tableView.backgroundColor = UIColor(argb: sheet.background)
		tableView.isEditing = true
		tableView.allowsSelectionDuringEditing = true
		title = sheet.title
		navigationItem.leftBarButtonItem = UIBarButtonItem(primaryAction: UIAction(title: sheet.cancel) { [weak self] _ in
			self?.listener.onReorderCancel()
		})
		let done = UIBarButtonItem(primaryAction: UIAction(title: sheet.done) { [weak self] _ in
			guard let self else { return }
			self.listener.onReorderDone(keys: self.items.map { $0.key })
		})
		done.style = .done
		navigationItem.rightBarButtonItem = done
	}

	private var isDefault: Bool { items.map { $0.key } == sheet.defaultKeys }

	override func numberOfSections(in tableView: UITableView) -> Int { 2 }

	override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
		section == 0 ? items.count : 1
	}

	override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
		let cell = tableView.dequeueReusableCell(withIdentifier: "row", for: indexPath)
		cell.backgroundColor = UIColor(argb: sheet.rowBackground)
		var content = cell.defaultContentConfiguration()
		if indexPath.section == 0 {
			content.text = items[indexPath.row].title
			cell.selectionStyle = .none
		} else {
			content.text = sheet.reset
			content.textProperties.alignment = .center
			content.textProperties.color = isDefault ? .tertiaryLabel : .tintColor
			cell.selectionStyle = isDefault ? .none : .default
		}
		cell.contentConfiguration = content
		return cell
	}

	override func tableView(_ tableView: UITableView, canMoveRowAt indexPath: IndexPath) -> Bool { indexPath.section == 0 }

	override func tableView(_ tableView: UITableView, canEditRowAt indexPath: IndexPath) -> Bool { indexPath.section == 0 }

	override func tableView(_ tableView: UITableView, editingStyleForRowAt indexPath: IndexPath) -> UITableViewCell.EditingStyle { .none }

	override func tableView(_ tableView: UITableView, shouldIndentWhileEditingRowAt indexPath: IndexPath) -> Bool { false }

	/// 拖到「恢复默认顺序」那一组上方 / 下方时夹回第一组的头尾
	override func tableView(
		_ tableView: UITableView,
		targetIndexPathForMoveFromRowAt sourceIndexPath: IndexPath,
		toProposedIndexPath proposedDestinationIndexPath: IndexPath
	) -> IndexPath {
		if proposedDestinationIndexPath.section == 0 { return proposedDestinationIndexPath }
		return IndexPath(row: items.count - 1, section: 0)
	}

	override func tableView(_ tableView: UITableView, moveRowAt sourceIndexPath: IndexPath, to destinationIndexPath: IndexPath) {
		let item = items.remove(at: sourceIndexPath.row)
		items.insert(item, at: destinationIndexPath.row)
		// 列表还在收尾这次移动: 下一轮再刷「恢复默认顺序」那一行的可点与否
		DispatchQueue.main.async { [weak self] in
			self?.tableView.reloadSections(IndexSet(integer: 1), with: .none)
		}
	}

	override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
		tableView.deselectRow(at: indexPath, animated: true)
		guard indexPath.section == 1, !isDefault else { return }
		items = sheet.defaultKeys.compactMap { key in sheet.items.first { $0.key == key } }
		tableView.reloadSections(IndexSet(integersIn: 0...1), with: .automatic)
	}
}

/// 页面顶上一行: 系统的导航栏 (UINavigationBar, 不在导航控制器里, 只拿它画按钮; 底色透明), 左边几颗 (返回)、右边几颗 (从左到右),
/// 按钮中心同 Compose 的首页顶栏那一行 (安全区下 6、高 44 的正中)。按钮的液态玻璃、按下去鼓起来的动画、红底数字都是系统的;
/// 同一组 (PhoneTopButton.group 相同、非 0) 挨着的几颗共用一块胶囊玻璃, 组与组之间插一个 0 宽的固定空隙分开 (iOS 26 的做法);
/// 带图的 (imageUrl, 头像) 画成圆形的图, 取到之前先画图标; 开着的状态 (active, 在投屏) 用强调色。
/// 钉在屏幕上, 换页时不跟着页面滑: 换了一套按钮由系统淡入淡出, 只是状态变了 (通知数、在不在投屏) 原地改。只有按钮接点按, 别处穿下去给 Compose。
/// 写什么见 Kotlin 的 TouchPhoneNativeTopBarHost。
@available(iOS 26.0, *)
final class PhoneTopGlassBar: UIView {
	var onTap: ((String) -> Void)?
	private let bar = UINavigationBar()
	private let navItem = UINavigationItem()
	/// 这一行现在是哪几颗 (按位置、key、分组、图认), 一样时原地改状态, 不重建。
	private var signature: [String] = []
	private var items: [String: UIBarButtonItem] = [:]
	/// 带图的那几颗此刻的图 (改状态时不丢)
	private var images: [String: UIImage] = [:]
	private static let imageCache = NSCache<NSString, UIImage>()

	override init(frame: CGRect) {
		super.init(frame: frame)
		let appearance = UINavigationBarAppearance()
		appearance.configureWithTransparentBackground()
		bar.standardAppearance = appearance
		bar.scrollEdgeAppearance = appearance
		bar.compactAppearance = appearance
		bar.setItems([navItem], animated: false)
		bar.translatesAutoresizingMaskIntoConstraints = false
		addSubview(bar)
		NSLayoutConstraint.activate([
			bar.leadingAnchor.constraint(equalTo: leadingAnchor),
			bar.trailingAnchor.constraint(equalTo: trailingAnchor),
			bar.topAnchor.constraint(equalTo: safeAreaLayoutGuide.topAnchor, constant: 6),
		])
	}

	required init?(coder: NSCoder) { fatalError() }

	/// 中间的标题 (系统的导航栏标题: 17 半粗、与两边按钮同一条中线、夹在两边之间截断); 换了淡入淡出
	private var title = ""

	private func applyTitle(_ newTitle: String) {
		guard newTitle != title else { return }
		title = newTitle
		UIView.transition(with: bar, duration: 0.15, options: [.transitionCrossDissolve, .allowUserInteraction]) {
			self.navItem.title = newTitle.isEmpty ? nil : newTitle
		}
	}

	func set(_ model: PhoneTopButtons) {
		applyTitle(model.title)
		let newSignature = model.left.map { "L:\($0.key)|\($0.symbol)|\($0.group)|\($0.imageUrl ?? "")" }
			+ model.right.map { "R:\($0.key)|\($0.symbol)|\($0.group)|\($0.imageUrl ?? "")" }
		if newSignature == signature {
			for item in model.left + model.right { update(item) }
			return
		}
		signature = newSignature
		// 右滑返回把这一行淡到一半时换页: 新的一套马上出来
		if gestureActive {
			gestureActive = false
			bar.layer.removeAllAnimations()
			UIView.animate(withDuration: 0.2, delay: 0, options: [.allowUserInteraction]) { self.bar.alpha = 1 }
		}
		items = [:]
		navItem.setLeftBarButtonItems(side(model.left, reversed: false), animated: true)
		navItem.setRightBarButtonItems(side(model.right, reversed: true), animated: true)
	}

	/// 右滑返回时跟着手指变淡; 没在拖 = false。换页 ([set]) 时清掉。
	private var gestureActive = false

	/// 右滑返回的进度 (0 = 没在拖): 这一行跟着变淡。回到 0 时等一下再恢复: 返回成功时页面换过来、新的一套推过来要晚一两帧,
	/// 那时 [set] 已经清掉了这次拖动, 不会先恢复一下再换; 等到了还没换 (松手取消了) 才恢复。
	func setBackProgress(_ progress: Double) {
		if progress > 0 {
			gestureActive = true
			bar.layer.removeAllAnimations()
			bar.alpha = CGFloat(max(0, 1 - progress))
		} else if gestureActive {
			let current = signature
			DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(150)) { [weak self] in
				guard let self, self.gestureActive, self.signature == current else { return }
				self.gestureActive = false
				UIView.animate(withDuration: 0.15, delay: 0, options: [.allowUserInteraction]) { self.bar.alpha = 1 }
			}
		}
	}

	/// 一边的几颗。右边导航栏从右往左排 (第一个在最右), 所以 [reversed]; 不在同一组的两颗之间插一个 0 宽的固定空隙, 各自一块玻璃
	private func side(_ buttons: [PhoneTopButton], reversed: Bool) -> [UIBarButtonItem] {
		var result: [UIBarButtonItem] = []
		var previousGroup: Int32?
		for button in (reversed ? buttons.reversed() : buttons) {
			if let previous = previousGroup, previous == 0 || previous != button.group {
				result.append(.fixedSpace(0))
			}
			let key = button.key
			let item = UIBarButtonItem(image: UIImage(systemName: button.symbol), primaryAction: UIAction { [weak self] _ in self?.onTap?(key) })
			items[key] = item
			update(button)
			if let url = button.imageUrl { loadImage(url, key: key) }
			result.append(item)
			previousGroup = button.group
		}
		return result
	}

	/// 状态 (数字、开着、图) 原地改
	private func update(_ button: PhoneTopButton) {
		guard let item = items[button.key] else { return }
		item.badge = button.badge > 0 ? .count(Int(button.badge)) : nil
		item.tintColor = button.active ? .tintColor : nil
		if let image = images[button.key] { item.image = image.withRenderingMode(.alwaysOriginal) }
	}

	/// 取网上的图 (同一地址取过就用记着的), 裁成圆的, 原色画; 这一行换掉了就不再写回去
	private func loadImage(_ url: String, key: String) {
		if let cached = Self.imageCache.object(forKey: url as NSString) {
			setImage(cached, key: key)
			return
		}
		guard let address = URL(string: url) else { return }
		URLSession.shared.dataTask(with: address) { [weak self] data, _, _ in
			guard let data, let image = UIImage(data: data) else { return }
			let round = Self.circle(image, diameter: 32)
			DispatchQueue.main.async {
				Self.imageCache.setObject(round, forKey: url as NSString)
				self?.setImage(round, key: key)
			}
		}.resume()
	}

	private func setImage(_ image: UIImage, key: String) {
		guard let item = items[key] else { return }
		images[key] = image
		item.image = image.withRenderingMode(.alwaysOriginal)
	}

	private static func circle(_ image: UIImage, diameter: CGFloat) -> UIImage {
		let size = CGSize(width: diameter, height: diameter)
		return UIGraphicsImageRenderer(size: size).image { _ in
			UIBezierPath(ovalIn: CGRect(origin: .zero, size: size)).addClip()
			let scale = max(diameter / image.size.width, diameter / image.size.height)
			let drawn = CGSize(width: image.size.width * scale, height: image.size.height * scale)
			image.draw(in: CGRect(x: (diameter - drawn.width) / 2, y: (diameter - drawn.height) / 2, width: drawn.width, height: drawn.height))
		}
	}

	/// 只有按钮接点按 (导航栏里的按钮是 UIControl), 这一行别处 (导航栏的空白、透明底) 穿下去。
	override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
		guard let hit = super.hitTest(point, with: event) else { return nil }
		var view: UIView? = hit
		while let candidate = view, candidate !== self {
			if candidate is UIControl { return hit }
			view = candidate.superview
		}
		return nil
	}
}

// MARK: - 局域网查找

/// 在局域网里按服务类型找设备 (Kotlin 的 PlatformLanServiceBrowser, 手机找回换了 IP 的电视用): 系统的 NWBrowser (Bonjour, 带 TXT 记录),
/// 找满给的时间 (或出错) 把找到的全交回去, 只交一次。地址不解析, 电视自己把 IP 与端口写在 TXT 里。要找的服务类型得在 Info.plist 的 NSBonjourServices 里列出。
final class PhoneLanServiceBrowser: NSObject, PlatformLanServiceBrowser {
	func browse(type: String, timeoutMillis: Int64, callback: LanServiceBrowseCallback) {
		DispatchQueue.main.async {
			let browser = NWBrowser(for: .bonjourWithTXTRecord(type: type, domain: nil), using: NWParameters())
			var found: [String: LanServiceInfo] = [:]
			var done = false
			let finish = {
				guard !done else { return }
				done = true
				browser.cancel()
				callback.onFinished(services: Array(found.values))
			}
			browser.browseResultsChangedHandler = { results, _ in
				for result in results {
					guard case let .bonjour(record) = result.metadata else { continue }
					found["\(result.endpoint)"] = LanServiceInfo(host: nil, port: 0, txt: record.dictionary)
				}
			}
			browser.stateUpdateHandler = { state in
				if case .failed = state { finish() }
			}
			browser.start(queue: .main)
			DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int(timeoutMillis))) { finish() }
		}
	}
}
