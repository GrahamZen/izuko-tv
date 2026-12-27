import SwiftUI
import AVFoundation
import UIKit
import UIKit.UIGestureRecognizerSubclass
import LinkPresentation
import Network
import application

struct ComposeView: UIViewControllerRepresentable {
	typealias UIViewControllerType = MyUIViewController
	typealias Context = UIViewControllerRepresentableContext<Self>
	
	let app: AniIosApplication
	
	func makeUIViewController(context: Context) -> UIViewControllerType {
		// 手机找回换了 IP 的电视时在局域网里查 (见 Kotlin 的 PlatformLanServiceBrowser)
		PlatformLanServiceBrowserKt.platformLanServiceBrowser = PhoneLanServiceBrowser()
		// 连不上电视时分清是不是「本地网络」权限被拒 (见 Kotlin 的 PlatformLocalNetworkAccess)
		PlatformLocalNetworkAccessKt.platformLocalNetworkAccess = PhoneLocalNetworkAccess()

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
		// 长按海报卡出系统的菜单: iPhone iOS 26 起挂在系统底栏那一层 (见 NativePhoneTabBar), 没有系统底栏的 (iPad、更早的 iPhone) 单独挂在 Compose 视图上
		// (见 PadCardMenuHost); 同样在建 Compose 页面之前设好
		var padCardMenu: PadCardMenuHost? = nil
		if nativeBar == nil {
			let host = PadCardMenuHost()
			PlatformCardMenuKt.platformCardMenu = host
			padCardMenu = host
		}
		// iPhone 上搜索筛选、追番标签排序这几个系统的半屏面板: iOS 15 起都有, 跟有没有系统底栏无关 (见 PhoneSheetsHost)
		var phoneSheets: AnyObject? = nil
		if #available(iOS 15.0, *), UIDevice.current.userInterfaceIdiom == .phone {
			let sheets = PhoneSheetsHost()
			PlatformPhoneSheetsKt.platformPhoneSheets = sheets
			phoneSheets = sheets
		}
		// 提示画成系统样子的顶部胶囊 (iPhone 与 iPad, 见 PhoneToastHost)
		let phoneToast = PhoneToastHost()
		PlatformToastKt.platformToast = phoneToast
		// 剪贴板里别的 App 复制的 Bangumi 链接 (见 ExternalLinks.swift)
		CopiedLinkSourceKt.iosCopiedLinkSource = CopiedLinkReader()
		// 「全部订阅」那一页由 Swift 画 (见 SubscriptionListPage.swift)
		if #available(iOS 15.0, *) { PlatformSubscriptionListKt.platformSubscriptionList = SubscriptionListBridge() }

		// --- Embed KMP View Controller ---
		let kmpViewController = AniIosKt.MainViewController(
			app: app
		) // Create the KMP UIViewController instance
		kmpViewController.view.backgroundColor = UIColor(named: "LaunchBackground")
		containerController.composeView = kmpViewController.view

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
		if let host = padCardMenu {
			host.install(on: kmpViewController.view)
		}
		// 点状态栏回到最上面: 有系统底栏的由底栏那一层接 (见 NativePhoneTabBar), 没有的 (iPad、更早的 iPhone) 在这里接
		if nativeBar == nil {
			let tap = PhoneStatusBarTapCatcher()
			tap.onTap = { IosStatusBarTapKt.onIosStatusBarTap() }
			tap.install(in: containerController.view)
			containerController.statusBarTap = tap
		}
		if #available(iOS 15.0, *), let sheets = phoneSheets as? PhoneSheetsHost {
			sheets.attach(composeView: kmpViewController.view)
		}
		phoneToast.attach(composeView: kmpViewController.view)

		if #available(iOS 16.0, *) {
			kmpViewController.setNeedsUpdateOfSupportedInterfaceOrientations()
		} else {
			UIViewController.attemptRotationToDeviceOrientation()
		}
		
		return containerController
	}
	
	func updateUIViewController(_ uiViewController: UIViewControllerType, context: Context) {}
}

class MyUIViewController : UIViewController {
	/// 接状态栏点按的那颗 (没有系统底栏的设备上, 见 ComposeView)
	var statusBarTap: PhoneStatusBarTapCatcher?

	override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation {
		return .slide
	}

	/// 转屏时 Compose 的页面要过几帧才按新尺寸排好, 中间透过画布 (透明的, 见 blackenPage) 露出它底下的几层: 本页与 Compose 视图
	/// (开屏底色, 浅色模式下是浅灰)、SwiftUI 根视图与窗口 (浅色模式下系统给的底色是白)。都垫黑, 同系统转屏时屏幕四角转出来的黑连成一片。
	/// 窗口与 SwiftUI 那两层: SwiftUI 在界面风格变了时 (应用固定深浅色, 见 setInterfaceStyle) 会把根视图的底色设回系统色,
	/// 所以出现时、风格变了、每次转屏开始时都再垫一次。本页与 Compose 视图在转屏开始时才垫 (见 blackenPage):
	/// 冷启动时开屏页撤掉到 Compose 画出第一帧之间露出的是它们, 要跟开屏页同色
	override func viewIsAppearing(_ animated: Bool) {
		super.viewIsAppearing(animated)
		blackenBackdrop()
	}

	override func viewWillTransition(to size: CGSize, with coordinator: UIViewControllerTransitionCoordinator) {
		blackenBackdrop()
		blackenPage()
		super.viewWillTransition(to: size, with: coordinator)
	}

	/// Compose 页面那个视图 (建页面时设, 见 ComposeView); 盖在它上面的系统底栏那一层是透明的, 不能垫
	weak var composeView: UIView?

	/// 本页与 Compose 视图垫黑 (转屏一定在开屏之后, 这时已用不着开屏底色)
	private func blackenPage() {
		view.backgroundColor = .black
		guard let composeView else { return }
		composeView.backgroundColor = .black
		// Compose 的画布 (图层是 CMPMetalLayer, 不分线程画时是 CAMetalLayer) 是透明的 (见 Kotlin 的 MainViewController: opaque = false):
		// 转屏时画布先变成新的大小, 页面还按旧尺寸排着, 没画到的地方透出画布底下的几层。
		// 画布视图自己的 backgroundColor 不能动: 视频垫在画布底下, 画布在那一块挖成透明才露出来, 背景色一垫上视频就被盖住。
		guard let canvas = Self.findCanvas(in: composeView), let container = canvas.superview else { return }
		// 画布的父视图 (Compose 的 ComposeContainerView, 在 composeView 里面一层) 自己的底色在界面特征变了时
		// (iPhone 横竖的尺寸类别不同, 转屏就会变) 被 Compose 按深浅色设回白, 透明的画布底下露出的就是这层白。
		// 父视图里排在画布底下的那一层 (原生视图垫在画布底下时放在它里面, 如视频) 铺满整个父视图, 它垫黑就盖住了那层白;
		// 视频是它里面的视图, 画在这层黑上面, 照样看得见
		if let canvasIndex = container.subviews.firstIndex(of: canvas) {
			container.subviews[..<canvasIndex].forEach { $0.backgroundColor = .black }
		}
	}

	/// Compose 的画布: 图层是 Metal 图层的那个视图 (CMPMetalLayer, 不分线程画时是 CAMetalLayer)
	private static func findCanvas(in view: UIView) -> UIView? {
		if NSStringFromClass(type(of: view.layer)).hasSuffix("MetalLayer") { return view }
		for subview in view.subviews {
			if let canvas = findCanvas(in: subview) { return canvas }
		}
		return nil
	}

	override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
		super.traitCollectionDidChange(previousTraitCollection)
		blackenBackdrop()
	}

	private func blackenBackdrop() {
		guard let window = view.window else { return }
		window.backgroundColor = .black
		window.rootViewController?.view.backgroundColor = .black
		// SwiftUI 包这个页面的那一层 (UIViewControllerRepresentable 的宿主) 同样垫黑
		view.superview?.backgroundColor = .black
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
			// 转屏时露出来的是黑 (见 MyUIViewController.blackenBackdrop)
			.background(Color.black.ignoresSafeArea())
			.modifier(SystemBarsModifier())
	}
}

class SwiftBridgeImpl : ISwiftBridge {
    func createEnhancedPlayerView(player: AVPlayer, onUnavailable: @escaping () -> Void) -> UIView {
        EnhancedPlayerView(player: player, onUnavailable: onUnavailable)
    }

    func updateEnhancedPlayerView(view: UIView, mode: Int32, aspect: Int32) {
        (view as? EnhancedPlayerView)?.update(mode: Int(mode), aspect: Int(aspect))
    }

    func releaseEnhancedPlayerView(view: UIView) {
        (view as? EnhancedPlayerView)?.close()
    }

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
		PhoneOrientationCheck.shared.start(uiViewController, fullscreen: fullscreen)
	}
}

/// iPhone 上转横屏 / 转回竖屏之后核对真转过去没有: 系统正转着时来的请求会被丢掉 (连着点全屏按钮), 界面就停在上一个方向。
/// 隔一会儿看一次, 没转过去就再请求一次; 只认最后一次要的方向 ([serial])。
private final class PhoneOrientationCheck {
	static let shared = PhoneOrientationCheck()
	private static let interval: TimeInterval = 0.5
	private static let attempts = 6
	private var serial = 0

	func start(_ viewController: UIViewController, fullscreen: Bool) {
		guard #available(iOS 16.0, *), UIDevice.current.userInterfaceIdiom == .phone else { return }
		serial += 1
		check(viewController, fullscreen: fullscreen, serial: serial, remaining: Self.attempts)
	}

	@available(iOS 16.0, *)
	private func check(_ viewController: UIViewController, fullscreen: Bool, serial: Int, remaining: Int) {
		guard remaining > 0 else { return }
		DispatchQueue.main.asyncAfter(deadline: .now() + Self.interval) { [weak viewController] in
			guard serial == self.serial, let viewController,
				  let window = viewController.view.window, let scene = window.windowScene,
				  scene.interfaceOrientation.isLandscape != fullscreen else { return }
			// 不在前台时系统不转, 回来再说
			if scene.activationState == .foregroundActive {
				window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
				scene.requestGeometryUpdate(.iOS(interfaceOrientations: fullscreen ? .landscape : .portrait)) { _ in }
			}
			self.check(viewController, fullscreen: fullscreen, serial: serial, remaining: remaining - 1)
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

	/// 底栏的标签: 首页、追番、订阅、下载、搜索, 展开时五项排在同一条里; 顺序同 Compose 外壳的 TouchPhoneTab。名字由外壳给, 跟着界面语言。
	/// 搜索在 iOS 27 上 (而且是用 iOS 27 的 SDK 编的包, 见 [linkedAgainstIOS27]) 用系统的搜索标签: 展开时同别的并排, 往下滚收起后单独一颗在最右 (同 Apple Music);
	/// 之前的系统上系统的搜索标签展开时也单独一颗, 用普通标签 (收起后不单独出)。
	private var tabItems: [UITab] = []

	override init() {
		super.init()
		pages = (0..<5).map { _ in
			let page = PhoneTabScrollProxyController()
			page.onSettled = { [weak self] in self?.settle() }
			return page
		}
		let home = UITab(title: "", image: UIImage(systemName: "house.fill"), identifier: "home") { [unowned self] _ in self.pages[0] }
		let collection = UITab(title: "", image: UIImage(systemName: "star.fill"), identifier: "collection") { [unowned self] _ in self.pages[1] }
		let subscriptions = UITab(title: "", image: UIImage(systemName: "play.square.stack.fill"), identifier: "subscriptions") { [unowned self] _ in self.pages[2] }
		let downloads = UITab(title: "", image: UIImage(systemName: "arrow.down.circle.fill"), identifier: "downloads") { [unowned self] _ in self.pages[3] }
		// 搜索页由 Compose 画 (搜索框、筛选、历史都在那边): 点了不弹系统的搜索框
		let search: UITab
		if #available(iOS 27.0, *), Self.linkedAgainstIOS27 {
			let searchTab = UISearchTab { [unowned self] _ in self.pages[4] }
			searchTab.automaticallyActivatesSearch = false
			search = searchTab
		} else {
			search = UITab(title: "", image: UIImage(systemName: "magnifyingglass"), identifier: "search") { [unowned self] _ in self.pages[4] }
		}
		tabItems = [home, collection, subscriptions, downloads, search]
		tabs.tabs = tabItems
		tabs.delegate = self
		tabs.view.backgroundColor = .clear
		tabs.tabBarMinimizeBehavior = .onScrollDown
		tabs.setTabBarHidden(true, animated: false)
		accessoryView.onTap = { [weak self] in self?.listener?.onAccessoryTap() }
		accessoryView.onButton = { [weak self] in self?.listener?.onAccessoryButton() }
		accessoryView.onCast = { [weak self] in self?.listener?.onAccessoryCast() }
		accessoryView.onSwipe = { [weak self] older in self?.listener?.onAccessorySwipe(older: older) }
		accessoryView.onLayout = { [weak self] in self?.barMoved() }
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

	/// 上次报给外壳的底栏高; 0 = 这次显示后还没报过
	private var reportedHeight: CGFloat = 0

	/// 常驻条换了大小 (底栏收起 / 展开、刚显示出来): 等这一轮布局落定再量; 动画走完后再核一次。
	private func barMoved() {
		DispatchQueue.main.async { [weak self] in self?.reportBarHeight() }
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self] in self?.reportBarHeight() }
	}

	/// 底栏此刻多高 = 常驻条顶边离屏幕底多远 (展开时它在标签栏上面一排, 收起时与标签并成一排); 外壳照它挪应用内小窗。
	private func reportBarHeight() {
		guard visible, accessoryView.window != nil else { return }
		let height = overlay.bounds.height - accessoryView.convert(accessoryView.bounds, to: overlay).minY
		guard height > 0, height < overlay.bounds.height / 2, abs(height - reportedHeight) > 0.5 else { return }
		reportedHeight = height
		listener?.onBarHeightChanged(height: height)
	}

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
		cardMenu.attachDrop(linkDrop)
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
		// 海报卡拖到常驻条上松手 = 在后台播这一部 (见 PhoneCardDropTarget)
		cardDrop.accessory = accessoryView
		cardDrop.source = { [weak self] in self?.cardMenu.source }
		accessoryView.addInteraction(UIDropInteraction(delegate: cardDrop))
	}

	private let cardDrop = PhoneCardDropTarget()
	/// 别的 App 拖到页面上的 Bangumi 链接
	private let linkDrop = ExternalLinkDropTarget()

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
		reportedHeight = 0
		tabs.setTabBarHidden(!visible, animated: true)
		// 藏标签栏时常驻条不会跟着藏, 一起拿掉
		tabs.setBottomAccessory(visible ? accessory : nil, animated: true)
		if visible { barMoved() }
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

	/// 包是用 iOS 27 起的 SDK 编的 (Xcode 写进 Info.plist 的 DTPlatformVersion): 系统按编包用的 SDK 决定标签栏的新摆法, 旧 SDK 编的包在 iOS 27 上照 iOS 26 摆
	private static let linkedAgainstIOS27: Bool = {
		guard let version = Bundle.main.object(forInfoDictionaryKey: "DTPlatformVersion") as? String,
			let major = version.split(separator: ".").first.flatMap({ Int($0) }) else { return false }
		return major >= 27
	}()

	func setTabLabels(labels: [String]) {
		for (tab, title) in zip(tabItems, labels) {
			tab.title = title
		}
	}

	/// 标签角上的数字 (系统画的角标); 空串不标
	func setTabBadges(badges: [String]) {
		for (tab, badge) in zip(tabItems, badges) {
			let value = badge.isEmpty ? nil : badge
			if tab.badgeValue != value { tab.badgeValue = value }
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

	/// 应用的底部面板开着: 这一层不接手指; 面板把整页盖严了时顶上那一行收起来 (玻璃按钮隔着面板也跟着手指放大, 从面板边上看得见)
	func setPanelOver(open: Bool, coversPage: Bool) {
		overlay.isUserInteractionEnabled = !open
		topBar.isHidden = coversPage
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

	/// 应用的主题色: 盖在 Compose 上面的这一层 (底栏、常驻条、顶上那一行) 都从它继承 tintColor, 系统那几处不再是默认的蓝。
	func setAccentColor(argb: Int32) {
		let color = UIColor(argb: argb)
		overlay.tintColor = color
		cardMenu.accent = color
		tabs.tabBar.tintColor = color
	}

	/// 底栏、顶上那一行、常驻条、系统面板与长按菜单都从窗口继承深浅色 (见 applyAppInterfaceStyle)
	func setInterfaceStyle(style: Int32) {
		applyAppInterfaceStyle(style)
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
		if let url, let cached = PhoneImages.cached(url) {
			accessoryView.setArtwork(cached)
			return
		}
		accessoryView.setArtwork(nil)
		guard let url else { return }
		PhoneImages.load(url) { [weak self] image in
			guard let self, self.artworkUrl == url else { return }
			self.accessoryView.setArtwork(image)
		}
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
/// iPhone 上摆在只把点按交给底栏的那层上, 没有系统底栏的设备 (iPad) 上摆在 Compose 页面上面。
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
	/// 换了大小 (底栏收起 / 展开)。
	var onLayout: (() -> Void)?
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
					// 翻到另一条时轻震一下 (同 Compose 画的常驻条)
					UISelectionFeedbackGenerator().selectionChanged()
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

	override func layoutSubviews() {
		super.layoutSubviews()
		if bounds.size != laidOutSize {
			laidOutSize = bounds.size
			onLayout?()
		}
	}

	private var laidOutSize = CGSize.zero

	/// 外壳给的两行 (拖着卡片悬在上面时先换成提示, 拖走了换回这两行)
	private var shownTitle = ""
	private var shownSubtitle = ""
	private var dropHint: String?

	/// 卡片拖到上方: 写 [hint] (「松手在后台播放「番名」」), 常驻条略放大、垫一层强调色; nil = 拖走了 / 松手了, 回到原来的两行。
	func setDropHint(_ hint: String?) {
		guard hint != dropHint else { return }
		dropHint = hint
		applyTexts()
		// 垫色照系统胶囊的圆角; 放大的是里面那一行 (整条放大会被外面的玻璃裁掉边)
		layer.cornerRadius = bounds.height / 2
		layer.cornerCurve = .continuous
		UIView.animate(withDuration: 0.25, delay: 0, usingSpringWithDamping: 0.7, initialSpringVelocity: 0, options: [.allowUserInteraction, .beginFromCurrentState]) {
			self.row.transform = hint == nil ? .identity : CGAffineTransform(scaleX: 1.05, y: 1.05)
			self.backgroundColor = hint == nil ? .clear : self.tintColor.withAlphaComponent(0.18)
		}
	}

	/// 拖进来的那部没有能播的集: 左右晃一下 (同 iOS 输错密码)
	func shake() {
		let animation = CAKeyframeAnimation(keyPath: "transform.translation.x")
		animation.values = [0, -10, 10, -7, 7, -3, 3, 0]
		animation.duration = 0.4
		row.layer.add(animation, forKey: "shake")
		UINotificationFeedbackGenerator().notificationOccurred(.error)
	}

	private func applyTexts() {
		if let hint = dropHint {
			titleLabel.text = hint
			subtitleLabel.isHidden = true
		} else {
			titleLabel.text = shownTitle
			subtitleLabel.text = shownSubtitle
			subtitleLabel.isHidden = shownSubtitle.isEmpty
		}
	}

	/// [button]: 0 不画、1 播放、2 暂停。
	func update(title: String, subtitle: String, button kind: Int) {
		shownTitle = title
		shownSubtitle = subtitle
		applyTexts()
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
/// Compose 自带的拖放会把菜单之后的拖动接走 (见 removeComposeDragAndDrop), 挂上时摘掉。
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
	/// 拖动预览用的那张卡片的图 (哪张卡 → 按住时画的), 见 previewForLifting
	private var dragImage: (card: PhoneCardMenu, image: UIImage)?
	private var dragging = false
	/// 卡片抬起来了 (菜单出来了或拖着): true 时外面停掉页面上那颗收底栏用的拖动手势 (它不在页面的父视图里, 系统不会替它停,
	/// 手指一挪它就当成滚动, 把菜单打断、拖不出去); 收回来了 false 时恢复。
	var onLift: ((Bool) -> Void)?
	/// 菜单开着时点别处只收菜单, 不再传给底下 (系统照样会传): 挂在弹窗那一层的用, 不然点弹窗外面时弹窗跟着一起关
	var blocksTouchesUnderMenu = false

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

	/// 只看手指什么时候抬起的识别 (不认、不吃触摸): 按住卡片还没等菜单出来就松手 (这一下算点了卡片, 当场进详情页), 抬起的那张快照当场藏掉 ——
	/// 系统这时让它慢慢缩回原处, 详情页从旁边推进来时它还盖在原地, 看着像一块残影
	private lazy var touchEndWatch: PhoneTouchEndWatch = {
		let watch = PhoneTouchEndWatch(target: nil, action: nil)
		// 按下时先摘一遍 Compose 自带的拖放 (离长按成立还有半秒): 它的视图可能比 attach 那几次摘晚建, iPad 上拖放默认开着, 会先接走长按, 菜单与预览都出不来。
		watch.onBegan = { [weak self] location in
			guard let self else { return }
			self.removeComposeDragAndDrop()
			// 后来加进来的视图盖在上面时问不到它, 挪回最上面
			if let host = self.hostView, host.subviews.last !== self.dragProbe {
				host.bringSubviewToFront(self.menuButtonProbe)
				host.bringSubviewToFront(self.dragProbe)
			}
		}
		watch.onEnded = { [weak self] in
			guard let self, !self.menuShown else { return }
			self.liftShot?.alpha = 0
		}
		watch.delegate = self
		return watch
	}()

	/// 没按在海报卡上的这一下关掉系统的拖放: 拖放按住一小会儿就先认下这一下 (之后才问拖什么), Compose 见别的手势认下了就不再管这一下,
	/// 它自己认的长按 (人物、评论、选集卡) 就等不到了。按在卡上照旧能拖。
	/// 关 (UIDragInteraction.isEnabled) 对已经开始的这一下不起作用, 等手指按下的回调再关就晚了, 到下一次按才见效; 让它等别的手势不成立
	/// (require(toFail:) 那一类) 也拦不住。所以在系统问「点在哪个视图上」时关, 那时这一下还没派给任何手势 (见 PhoneTouchProbe)。
	/// 问的是不留痕迹的 hasCardAt (cardAt 会把这一下记成在等系统的菜单, 点卡片要多等一会儿)。
	/// 菜单开着时的这一下由它接住 ([blocksTouchesUnderMenu]), 不再传下去
	private lazy var dragProbe: PhoneTouchProbe = {
		let probe = PhoneTouchProbe()
		probe.onHit = { [weak self] location in
			guard let self, let drag = self.ownDrag else { return false }
			if self.lifted || self.dragging { return self.blocksTouchesUnderMenu && !self.dragging }
			let onCard = self.source?.hasCardAt(x: Double(location.x), y: Double(location.y)) ?? false
			if drag.isEnabled != onCard { drag.isEnabled = onCard }
			return false
		}
		return probe
	}()


	/// 「⋯」这类登记成菜单按钮的那一块 (PhoneCardMenuSource.menuButtonAt): 手指按下时问到落在它上面, 由系统的菜单按钮接住这一下, 当场弹这一部的菜单
	/// (同长按卡片的那份, 不出预览; 按住可以滑着选, 同系统的菜单按钮)。不落在上面的照常交给 Compose; 卡片抬着、拖着时不接。
	private lazy var menuButtonProbe: PhoneMenuButtonProbe = {
		let probe = PhoneMenuButtonProbe()
		probe.buttonAt = { [weak self] location in
			guard let self, let source = self.source, !self.lifted, !self.dragging,
				let card = source.menuButtonAt(x: Double(location.x), y: Double(location.y)) else { return nil }
			let menu = UIMenu(children: [
				UIDeferredMenuElement { [weak self] completion in
					source.menu(key: card.key, callback: PhoneCardMenuReceiver { content in
						completion(self?.menuElements(content, card: card, source: source) ?? [])
					})
				},
			])
			return (self.rect(card.frame), menu)
		}
		return probe
	}()
	/// 挂着菜单与拖放的那个视图 (Compose 视图)
	private weak var hostView: UIView?
	/// 自己挂的拖放 (摘 Compose 自带的那些时跳过它)
	private weak var ownDrag: UIDragInteraction?
	/// 自己挂的接住拖放 (见 [attachDrop]), 同样跳过
	private weak var ownDrop: UIDropInteraction?

	/// 只看手指的那颗与系统的菜单、拖放、Compose 的触摸都同时成立
	func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
		true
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
		// 主界面那一份 (不是弹窗层的): 原生画的列表 (全部订阅) 的菜单与预览也用它, 见 SubscriptionListPage.swift
		if !blocksTouchesUnderMenu { Self.main = self }
		hostView = view
		view.addGestureRecognizer(scrollWatch)
		view.addGestureRecognizer(touchEndWatch)
		let drag = UIDragInteraction(delegate: self)
		// iPhone 上拖放默认关着
		drag.isEnabled = true
		view.addInteraction(drag)
		ownDrag = drag
		dragProbe.frame = view.bounds
		dragProbe.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		view.addSubview(dragProbe)
		menuButtonProbe.frame = view.bounds
		menuButtonProbe.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		view.addSubview(menuButtonProbe)
		view.addInteraction(UIContextMenuInteraction(delegate: self))
		// Compose 自己的视图建得比这里晚: 隔几下各摘一次, 之后每次长按再看一眼 (见 removeComposeDragAndDrop)
		for delay in [0.0, 0.5, 2.0, 5.0] {
			DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in self?.removeComposeDragAndDrop() }
		}
	}

	/// 在挂菜单的那个视图上再挂一个接住拖放的 ([delegate] 由调用方留着, 系统只弱引用它), 只挂一个: iPad 的侧边栏是 Compose 画的, 拖放只能挂在整个 Compose 视图上;
	/// 别的 App 拖来的链接在页面哪儿松手都行 (见 ExternalLinkDrop)
	func attachDrop(_ delegate: UIDropInteractionDelegate) {
		guard let view = hostView else { return }
		let drop = UIDropInteraction(delegate: delegate)
		view.addInteraction(drop)
		ownDrop = drop
	}

	/// 摘掉 Compose 自带的拖放 (它在自己的视图上挂着 UIDragInteraction / UIDropInteraction, iPhone 上也开着): 菜单出来后接着拖时, 系统把拖动交给
	/// 离手指最近的那个拖放, 也就是 Compose 的 —— 它没有可拖的东西, 拖动当场作罢, 卡片拖不出去 (原型 glass-proto 的拖动测试页对照过: Compose 页面上
	/// 只有摘掉它才拖得动, 原生视图、自己画的预览、按位置找卡都不影响)。应用里没用 Compose 的拖放 (iOS 上拖进来的一律不认, 见 DragAndDrop.ios.kt)。
	/// 嵌在 Compose 里的原生页 (全部订阅, 装在自己的导航控制器里) 的列表靠自己的拖放拖出一行, 整页跳过。
	private func removeComposeDragAndDrop() {
		guard let root = hostView else { return }
		func walk(_ view: UIView) {
			if view.next is UINavigationController { return }
			for interaction in view.interactions where (interaction is UIDragInteraction || interaction is UIDropInteraction) && interaction !== ownDrag && interaction !== ownDrop {
				view.removeInteraction(interaction)
			}
			view.subviews.forEach(walk)
		}
		walk(root)
	}

	func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
		guard let source, let view = interaction.view,
			let card = source.cardAt(x: Double(location.x), y: Double(location.y)) else { return nil }
		self.card = card
		details = nil
		menuShown = false
		committing = false
		let key = card.key
		// Compose 又建了视图 (带着它的拖放) 时摘掉, 下一次长按起作用
		removeComposeDragAndDrop()
		// 条目信息现在就去查, 预览出来时多半已经有了; 晚到的直接填进已经出来的预览
		source.details(key: key, callback: PhoneCardDetailsReceiver { [weak self] details in
			guard let self, self.card?.key == key else { return }
			self.details = details
			self.preview?.apply(details)
		})
		// 预览的图现在就去取 (系统要按住一会儿才出预览, 多半来得及)。番的卡片与一集的剧照先垫那一块的快照 (同一张图);
		// 角色与制作人员不垫: 圆头像只截到一角, 跟预览里铺满的整张构图不同, 换图时会跳一下, 没取到时先空着
		PhoneImages.load(card.coverUrl) { _ in }
		let cover = card.playable ? snapshot(of: card.frame, in: view) : nil
		// 按住时卡片还好好画着, 先画成一张图留给拖动的预览 (见 previewForLifting)
		dragImage = image(of: card.frame, in: view).map { (card, $0) }
		let width = min(view.bounds.width - 32, PhoneCardPreviewController.maxWidth)
		return UIContextMenuConfiguration(
			identifier: key as NSString,
			previewProvider: { [weak self] in
				if card.imageOnly { return PhoneCardImagePreviewController(cover: cover, card: card, width: width) }
				let controller = PhoneCardPreviewController(cover: cover, card: card, width: width, accent: self?.accent ?? .systemOrange)
				if let details = self?.details { controller.apply(details) }
				self?.preview = controller
				return controller
			},
			actionProvider: { [weak self] _ in
				// 打开时才查现在是哪种收藏 (每次长按都新建这一项, 它记下的结果只用这一次; 不缓存的写法 .uncached 要 iOS 15)
				UIMenu(children: [
					UIDeferredMenuElement { completion in
						source.menu(key: key, callback: PhoneCardMenuReceiver { content in
							completion(self?.menuElements(content, card: card, source: source) ?? [])
						})
					},
				])
			}
		)
	}

	/// 菜单: 最上面一排并排的几颗 (分享、播放、后台播放, 见 PhoneCardMenuContent.actions), 下面「订阅」(有的话), 再下面几种收藏, 最下面「取消追番」。
	/// 一集的剧照: 播放一段, 图片那几项 (分享、保存、拷贝) 一段。
	/// 分享在这边直接弹系统的分享面板 (番名或角色、人物的名字 + Bangumi 链接), 图片那几项也在这边做 (见 PhoneCardImageActions); 其余点了报给外壳。
	func menuElements(_ content: PhoneCardMenuContent, card: PhoneCardMenu, source: PhoneCardMenuSource) -> [UIMenuElement] {
		let key = card.key
		let actions = content.actions.map { item in
			UIAction(title: item.title, image: item.symbol.isEmpty ? nil : UIImage(systemName: item.symbol)) { [weak self] _ in
				source.onCardMenuAction(key: key, itemKey: item.key)
				// 分享这一颗 (PhoneCardMenu.SHARE, Kotlin 那边照写这个字) 在这边弹系统的分享面板
				if item.key == "share" { self?.share(card) }
			}
		}
		let states = content.states.map { item in
			UIAction(title: item.title, image: item.symbol.isEmpty ? nil : UIImage(systemName: item.symbol), state: item.checked ? .on : .off) { _ in
				source.onCardMenuAction(key: key, itemKey: item.key)
			}
		}
		if !content.image.isEmpty {
			let image = content.image.map { item in
				UIAction(title: item.title, image: item.symbol.isEmpty ? nil : UIImage(systemName: item.symbol)) { [weak self] _ in
					source.onCardMenuAction(key: key, itemKey: item.key)
					_ = PhoneCardImageActions.perform(
						item.key, card: card,
						report: { source.onCardMenuAction(key: key, itemKey: $0) },
						presentShare: { self?.presentShare([$0], activities: [], card: card) }
					)
				}
			}
			return [UIMenu(options: .displayInline, children: actions), UIMenu(options: .displayInline, children: image)]
		}
		// 只有那一排、没有收藏几项的 (角色、制作人员: 只有分享) 照普通的几行排, 一颗按钮占一排的宽不像样
		if states.isEmpty { return actions }
		var elements: [UIMenuElement] = []
		if !actions.isEmpty {
			let row = UIMenu(options: .displayInline, children: actions)
			// 图标在上、字在下的一排要 iOS 16; 更早的照普通的几行排
			if #available(iOS 16.0, *) { row.preferredElementSize = .medium }
			elements.append(row)
		}
		// 「订阅」单独一段, 在收藏几项上面 (订着时打勾, 同电视收藏菜单最前面那一项; 只有基础订阅的地方才给)
		if let subscribe = content.subscribe {
			let image = subscribe.symbol.isEmpty ? nil : UIImage(systemName: subscribe.symbol)
			elements.append(UIMenu(options: .displayInline, children: [
				UIAction(title: subscribe.title, image: image, state: subscribe.checked ? .on : .off) { _ in
					source.onCardMenuAction(key: key, itemKey: subscribe.key)
				},
			]))
		}
		elements.append(UIMenu(options: .displayInline, children: states))
		if let remove = content.remove {
			let onRemove: UIActionHandler = { _ in source.onCardMenuAction(key: key, itemKey: remove.key) }
			// 动作的副标题要 iOS 15; 更早的不写那句说明
			let confirm: UIAction
			if #available(iOS 15.0, *) {
				confirm = UIAction(title: remove.confirmTitle, subtitle: remove.note, image: UIImage(systemName: "trash"), attributes: .destructive, handler: onRemove)
			} else {
				confirm = UIAction(title: remove.confirmTitle, image: UIImage(systemName: "trash"), attributes: .destructive, handler: onRemove)
			}
			elements.append(UIMenu(options: .displayInline, children: [
				UIMenu(title: remove.title, image: UIImage(systemName: "trash"), options: .destructive, children: [confirm]),
			]))
		}
		return elements
	}

	/// 分享这一页在 Bangumi 上的链接 (见 PhoneCardShareItem: 面板顶上出链接预览, 拷贝的是链接), 外加「在 Safari 中打开」
	private func share(_ card: PhoneCardMenu) {
		guard let url = URL(string: card.shareUrl) else { return }
		let item = PhoneCardShareItem(url: url, title: card.title, image: shareImage(card))
		presentShare([item], activities: [PhoneOpenInSafariActivity(title: card.openInSafariTitle)], card: card)
	}

	/// 弹系统的分享面板, 分享 [items]; iPad 上指着那张卡弹出。面板开着时页面上盖挡板 (见 PhoneSheetShield)
	private func presentShare(_ items: [Any], activities: [UIActivity], card: PhoneCardMenu) {
		guard let host = hostView, let root = host.window?.rootViewController else { return }
		var presenter = root
		while let next = presenter.presentedViewController { presenter = next }
		let sheet = UIActivityViewController(activityItems: items, applicationActivities: activities)
		if let popover = sheet.popoverPresentationController {
			popover.sourceView = host
			popover.sourceRect = source?.frameOf(key: card.key).map { rect($0) } ?? rect(card.frame)
			// 点气泡外面只关气泡, 不穿过去点到页面
			popover.passthroughViews = []
		}
		presenter.present(sheet, animated: true)
		// 挡板盖上、点到挡板各记一行 (经卡片菜单的日志, 见 Kotlin 的 TvWallCardSystemMenu)
		let key = card.key
		PhoneSheetShield.cover(sheet, onInstalled: { [weak self] in self?.source?.onCardMenuAction(key: key, itemKey: "share-shield") }) { [weak sheet, weak self] in
			self?.source?.onCardMenuAction(key: key, itemKey: "share-shield-tap")
			sheet?.dismiss(animated: true)
		}
	}

	/// 链接预览上的图: 预览已经取到的大图 (番是封面, 角色与人物是头像), 没有就用长按时那张卡的快照
	private func shareImage(_ card: PhoneCardMenu) -> UIImage? {
		for url in [details?.coverUrl, card.coverUrl] {
			if let url, let image = PhoneImages.cached(url) { return image }
		}
		return dragImage(of: card)
	}

	/// 为这张卡画好的图: 同一块、写着同一部的才算 (轮播一直是同一块, 换一部只换内容)
	private func dragImage(of card: PhoneCardMenu) -> UIImage? {
		guard let drawn = dragImage, drawn.card.key == card.key, drawn.card.shareUrl == card.shareUrl else { return nil }
		return drawn.image
	}

	@available(iOS 16.0, *)
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		configuration: UIContextMenuConfiguration,
		highlightPreviewForItemWithIdentifier identifier: NSCopying
	) -> UITargetedPreview? {
		highlightPreview(interaction)
	}

	/// iOS 15 及以前系统问的是这个 (16 起问上面那个)
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		previewForHighlightingMenuWithConfiguration configuration: UIContextMenuConfiguration
	) -> UITargetedPreview? {
		highlightPreview(interaction)
	}

	private func highlightPreview(_ interaction: UIContextMenuInteraction) -> UITargetedPreview? {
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
	}

	/// 没出菜单就结束了 (按住后滑走, 列表滚了起来): 抬起的快照藏掉, 不在原处缩回去
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willEndFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		if !menuShown {
			liftShot?.alpha = 0
			// 没等菜单出来就结束了: 外壳那边这一下的点按照常做 (见 Kotlin 的 TvWallCardSystemMenu.deferClick)
			if let key = card?.key { source?.onCardMenuAction(key: key, itemKey: "menu-ended-early") }
		}
		if !dragging { setLifted(false) }
		animator?.addCompletion { [weak self] in
			self?.dismissShot = nil
			self?.stopDismissWatch()
		}
	}

	/// 落回时卡片在哪再问一次: 列表滚过了跟着落到新位置; 不在屏上了 (nil) 系统原地淡出。
	/// 点了预览进详情页时不落回 (落回去的那张会压在滑进来的详情页上), 也是原地淡出
	@available(iOS 16.0, *)
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		configuration: UIContextMenuConfiguration,
		dismissalPreviewForItemWithIdentifier identifier: NSCopying
	) -> UITargetedPreview? {
		dismissalPreview(interaction)
	}

	/// iOS 15 及以前系统问的是这个 (16 起问上面那个)
	func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		previewForDismissingMenuWithConfiguration configuration: UIContextMenuConfiguration
	) -> UITargetedPreview? {
		dismissalPreview(interaction)
	}

	private func dismissalPreview(_ interaction: UIContextMenuInteraction) -> UITargetedPreview? {
		guard !committing, let card, let view = interaction.view, let frame = source?.frameOf(key: card.key),
			let preview = targetedPreview(frame, card: card, in: view) else { return nil }
		// 从菜单接着拖出去了: 预览已经变成手指下面那一张, 缩回卡片原位的那张快照看不见 (不然在原地留一下影子)
		if dragging {
			preview.view.alpha = 0
			return preview
		}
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
		guard let card = source.cardAt(x: Double(location.x), y: Double(location.y)), let item = phoneCardDragItem(card) else { return [] }
		dragCard = card
		// 没经菜单直接拖: 这一刻卡片还画着, 现在画
		if dragImage(of: card) == nil { dragImage = image(of: card.frame, in: view).map { (card, $0) } }
		return [item]
	}

	/// 拖动的预览: 按住时画好的那张图 ([dragImage])。不现拍快照 —— 菜单抬着时拍 Compose 视图 (Metal 画的) 得到的快照视图是空的, 拖出去只看到一块透明的框
	func dragInteraction(_ interaction: UIDragInteraction, previewForLifting item: UIDragItem, session: UIDragSession) -> UITargetedDragPreview? {
		guard let card = dragCard, let view = interaction.view, let image = dragImage(of: card) else { return nil }
		let bounds = rect(card.frame)
		let shot = UIImageView(image: image)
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

	/// 拖出去了 / 拖完了: 收底栏的手势跟着停 / 恢复
	func dragInteraction(_ interaction: UIDragInteraction, sessionWillBegin session: UIDragSession) {
		dragging = true
		setLifted(true)
	}

	func dragInteraction(_ interaction: UIDragInteraction, session: UIDragSession, didEndWith operation: UIDropOperation) {
		dragging = false
		setLifted(false)
	}

	func dragInteraction(_ interaction: UIDragInteraction, sessionAllowsMoveOperation session: UIDragSession) -> Bool {
		false
	}

	private func rect(_ frame: PhoneCardFrame) -> CGRect {
		CGRect(x: frame.x, y: frame.y, width: frame.width, height: frame.height)
	}

	/// Compose 视图那一块此刻画在屏上的样子, 画成一张图 (同调试控制台截图的画法; 不像快照视图那样在菜单抬着时变空)
	private func image(of frame: PhoneCardFrame, in view: UIView) -> UIImage? {
		let bounds = rect(frame)
		guard bounds.width > 0, bounds.height > 0 else { return nil }
		return UIGraphicsImageRenderer(bounds: bounds).image { _ in
			view.drawHierarchy(in: view.bounds, afterScreenUpdates: false)
		}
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

/// 长按卡片「分享」分享的那一样: 这一页在 Bangumi 上的链接 (不是一段字), 系统按链接对待 —— 面板顶上出链接预览 (标题是 [title], 图是 [image]),
/// 「拷贝」拷的是链接, 多出「添加到阅读列表」这类只有链接才有的项; 发信息时那条链接预览照这个标题, 邮件的主题写 [title]。
final class PhoneCardShareItem: NSObject, UIActivityItemSource {
	private let url: URL
	private let title: String
	private let image: UIImage?

	init(url: URL, title: String, image: UIImage?) {
		self.url = url
		self.title = title
		self.image = image
	}

	func activityViewControllerPlaceholderItem(_ activityViewController: UIActivityViewController) -> Any { url }

	func activityViewController(_ activityViewController: UIActivityViewController, itemForActivityType activityType: UIActivity.ActivityType?) -> Any? { url }

	func activityViewController(_ activityViewController: UIActivityViewController, subjectForActivityType activityType: UIActivity.ActivityType?) -> String { title }

	func activityViewControllerLinkMetadata(_ activityViewController: UIActivityViewController) -> LPLinkMetadata? {
		let metadata = LPLinkMetadata()
		metadata.originalURL = url
		metadata.url = url
		metadata.title = title
		if let image {
			metadata.imageProvider = NSItemProvider(object: image)
			metadata.iconProvider = NSItemProvider(object: image)
		}
		return metadata
	}
}

/// 分享面板里的「在 Safari 中打开」([title], Kotlin 那边给的文案): 系统不给别的应用这一项, 同常见的做法自己加。打开分享的那个链接
final class PhoneOpenInSafariActivity: UIActivity {
	private let title: String
	private var url: URL?

	init(title: String) {
		self.title = title
		super.init()
	}

	override class var activityCategory: UIActivity.Category { .action }
	override var activityType: UIActivity.ActivityType? { UIActivity.ActivityType("izuko.open-in-safari") }
	override var activityTitle: String? { title }
	override var activityImage: UIImage? { UIImage(systemName: "safari") }

	override func canPerform(withActivityItems activityItems: [Any]) -> Bool { activityItems.contains { $0 is URL } }

	override func prepare(withActivityItems activityItems: [Any]) {
		url = activityItems.lazy.compactMap { $0 as? URL }.first
	}

	override func perform() {
		guard let url else { return activityDidFinish(false) }
		UIApplication.shared.open(url) { [weak self] opened in self?.activityDidFinish(opened) }
	}
}

/// 系统的半屏面板 (分享、搜索筛选、追番标签排序) 开着时盖在页面上的透明挡板, 面板在它上面: iOS 26 起半屏的面板不一定挡后面的页面,
/// 不盖的话点面板外面会直接点到 Compose 画的卡片 (进了详情页、换了轮播)。盖着时手指一碰页面 (连同底栏) 只做 [onTap] (关掉面板, 同别的 app);
/// 面板本来就挡着后面时 (压暗的那层在挡板上面) 碰不到它。
/// 挡板直接放进窗口, 插在这次弹出的那一层 (窗口里装着弹出容器的那个子视图) 正下方: 窗口找点按的视图时先问弹出的那一层 —— 点在面板上归面板,
/// 点在外面时不压暗的面板放行, 落到挡板上, 碰不到下面的页面与底栏。不放进弹出的容器里: 不压暗的半屏面板的容器把面板外面的点按直接放给后面,
/// 里面的子视图接不到; 也不放在应用的根视图 (SwiftUI 的宿主) 上。
/// 从长按菜单里点出来的面板, 系统要等菜单收起才弹, 调这里时可能还没有容器: 每 [RETRY_INTERVAL] 秒再看一次, 至多等 [RETRY_LIMIT] 次;
/// 等不到 (没弹成) 不盖, 不然页面一直点不动。面板不在了 (不论怎么关掉的) 就撤。[onInstalled] 盖上时叫 (记日志用)。
enum PhoneSheetShield {
	private static let RETRY_INTERVAL = 0.05
	private static let RETRY_LIMIT = 30

	/// [presented] 刚交给 present
	static func cover(_ presented: UIViewController, onInstalled: (() -> Void)? = nil, onTap: @escaping () -> Void) {
		install(presented, attemptsLeft: RETRY_LIMIT, onInstalled: onInstalled, onTap: onTap)
	}

	private static func install(_ presented: UIViewController, attemptsLeft: Int, onInstalled: (() -> Void)?, onTap: @escaping () -> Void) {
		let container = presented.transitionCoordinator?.containerView ?? presented.presentationController?.containerView
		guard let container, let window = container.window, let layer = topLevel(of: container, in: window) else {
			guard attemptsLeft > 0 else { return }
			DispatchQueue.main.asyncAfter(deadline: .now() + RETRY_INTERVAL) { [weak presented] in
				guard let presented else { return }
				install(presented, attemptsLeft: attemptsLeft - 1, onInstalled: onInstalled, onTap: onTap)
			}
			return
		}
		let shield = UIControl(frame: window.bounds)
		shield.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		// 只做一次: 面板收起的动画途中再点, 不再关一次
		var tapped = false
		shield.addAction(UIAction { _ in
			guard !tapped else { return }
			tapped = true
			onTap()
		}, for: .touchDown)
		window.insertSubview(shield, belowSubview: layer)
		onInstalled?()
		// 面板不在了就撤: 弹出的那一层离开窗口、或面板已经不是弹出着的
		Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak presented, weak shield, weak layer] timer in
			guard let shield, shield.superview != nil else { return timer.invalidate() }
			if layer?.window == nil || presented?.presentingViewController == nil {
				shield.removeFromSuperview()
				timer.invalidate()
			}
		}
	}

	/// [view] 往上找到窗口的直接子视图 (弹出的那一层)
	private static func topLevel(of view: UIView, in window: UIWindow) -> UIView? {
		var current: UIView? = view
		while let candidate = current, candidate.superview !== window { current = candidate.superview }
		return current
	}
}

/// 只看手指什么时候按下、抬起的识别: 不认 (一直不成立)、不吃也不压触摸, 按下时叫 [onBegan] (手指在挂着的视图里的位置), 抬起时叫 [onEnded]。见 PhoneCardMenuPresenter.touchEndWatch。
final class PhoneTouchEndWatch: UIGestureRecognizer {
	var onBegan: ((CGPoint) -> Void)?
	var onEnded: (() -> Void)?

	override init(target: Any?, action: Selector?) {
		super.init(target: target, action: action)
		cancelsTouchesInView = false
		delaysTouchesBegan = false
		delaysTouchesEnded = false
	}

	override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
		super.touchesBegan(touches, with: event)
		if let touch = touches.first { onBegan?(touch.location(in: view)) }
	}

	override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
		super.touchesEnded(touches, with: event)
		onEnded?()
		state = .failed
	}

	override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
		super.touchesCancelled(touches, with: event)
		state = .failed
	}
}

/// 透明的一层, 盖在最上面: 系统派触摸之前先问各个视图「点在哪个上」, 借这时知道手指要落在哪 ([onHit], 父视图里的位置; 同一下可能问好几次)。
/// [onHit] 返回 true = 这一下由它接住 (底下的视图收不到), 平时是 false, 什么都不接。见 PhoneCardMenuPresenter.dragProbe。
final class PhoneTouchProbe: UIView {
	var onHit: ((CGPoint) -> Bool)?

	override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
		// 指针悬停也来问, 那不是按下
		guard event?.type == .touches, let onHit, onHit(convert(point, to: superview)) else { return nil }
		return self
	}
}

/// 盖在 Compose 视图上的一层, 平时不接触摸 (问「点在哪个视图上」时答不是自己): 落在登记成菜单按钮的那一块上时 ([buttonAt] 交回那一块的框与菜单),
/// 把里面那颗系统的菜单按钮挪到那里、换上那份菜单, 让它接住这一下 —— 点了当场弹菜单, 按住滑着选, 都是系统的做法。
/// 菜单开着时点别处只收菜单: 系统收菜单时照样把这一下交给底下, 这一层接住、什么也不做, 不让底下的页面当成点按 (到菜单收完为止)。
final class PhoneMenuButtonProbe: UIView {
	var buttonAt: ((CGPoint) -> (CGRect, UIMenu)?)?

	private let button: PhoneMenuButton = {
		let button = PhoneMenuButton(type: .custom)
		button.showsMenuAsPrimaryAction = true
		button.backgroundColor = .clear
		return button
	}()

	override init(frame: CGRect) {
		super.init(frame: frame)
		addSubview(button)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
		// 菜单开着、按钮自己在跟手指时照旧交给它
		if button.isTracking { return button }
		// 指针悬停也来问, 那不是按下
		guard event?.type == .touches else { return nil }
		if button.menuOpen { return self }
		guard let found = buttonAt?(convert(point, to: superview)) else { return nil }
		button.frame = convert(found.0, from: superview)
		button.menu = found.1
		return button
	}

	// 接住的那一下 (菜单开着时点在别处) 到此为止, 不顺着响应链交给 Compose 视图
	override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {}
	override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {}
	override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {}
	override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {}
}

/// [PhoneMenuButtonProbe] 里那颗系统的菜单按钮: 记着它的菜单开着没有 ([menuOpen]; 收的动画走完才算收了, 点外面收菜单的那一下连同抬起都还算开着)。
private final class PhoneMenuButton: UIButton {
	private(set) var menuOpen = false

	override func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willDisplayMenuFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		super.contextMenuInteraction(interaction, willDisplayMenuFor: configuration, animator: animator)
		menuOpen = true
	}

	override func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willEndFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		super.contextMenuInteraction(interaction, willEndFor: configuration, animator: animator)
		guard let animator else {
			menuOpen = false
			return
		}
		animator.addCompletion { [weak self] in self?.menuOpen = false }
	}
}

/// 没有系统底栏时 (iPad、iOS 26 以前的 iPhone) 长按海报卡与首页轮播出系统的菜单, 同 iOS 26 起 iPhone 的 [PhoneCardMenuPresenter] (那时它挂在系统底栏那一层; 这里单独挂在 Compose 视图上)。
/// 卡片从哪问、应用的主题色与深浅色由 Kotlin 经 PlatformCardMenu 给 (见 ui-tv 的 TouchPadCardMenuHost)。
final class PadCardMenuHost: NSObject, PlatformCardMenu {
	private let presenter = PhoneCardMenuPresenter()
	private let composeDrop = ComposeCardDropTarget()

	func install(on composeView: UIView) {
		presenter.attach(to: composeView)
		composeDrop.source = { [weak self] in self?.presenter.source }
		presenter.attachDrop(composeDrop)
	}

	func setCardMenuSource(source: PhoneCardMenuSource?) {
		presenter.source = source
	}

	/// 弹窗那一层 (Compose 把弹窗都画在主界面上面的另一个视图里) 各自的一份, 同主界面那份, 只是卡片从自己的 source 问
	private let layerPresenters = NSMapTable<UIView, PhoneCardMenuPresenter>.weakToStrongObjects()

	func setLayerCardMenuSource(layerView: Any, source: PhoneCardMenuSource?) {
		guard let view = layerView as? UIView else { return }
		if let attached = layerPresenters.object(forKey: view) {
			attached.source = source
			return
		}
		guard source != nil else { return }
		let layer = PhoneCardMenuPresenter()
		layer.accent = presenter.accent
		layer.source = source
		layer.blocksTouchesUnderMenu = true
		layer.attach(to: view)
		layerPresenters.setObject(layer, forKey: view)
	}

	func setAccentColor(argb: Int32) {
		presenter.accent = UIColor(argb: argb)
		for case let layer as PhoneCardMenuPresenter in layerPresenters.objectEnumerator() ?? NSEnumerator() { layer.accent = presenter.accent }
	}

	/// 系统画的预览与菜单从窗口继承深浅色 (见 applyAppInterfaceStyle)
	func setInterfaceStyle(style: Int32) {
		applyAppInterfaceStyle(style)
	}
}

/// 应用的深浅色设置 (0 跟随系统、1 浅色、2 深色; 见 Kotlin 的 platformInterfaceStyleOf)。应用固定了深浅色时整个窗口照它 —— 系统画的那几处
/// (iPhone 的底栏、顶上那一行、常驻条, 两边的系统面板与长按菜单) 都从窗口继承; 跟随系统时撤掉覆盖 (Compose 读「系统是不是深色」读的就是窗口, 不能盖住)。
func applyAppInterfaceStyle(_ style: Int32) {
	let interfaceStyle: UIUserInterfaceStyle = style == 1 ? .light : style == 2 ? .dark : .unspecified
	for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
		for window in scene.windows { window.overrideUserInterfaceStyle = interfaceStyle }
	}
}

/// 外壳查好预览上的详细信息交回来 (PhoneCardMenuSource.details)
final class PhoneCardDetailsReceiver: NSObject, PhoneCardDetailsCallback {
	private let done: (PhoneCardDetails) -> Void
	init(_ done: @escaping (PhoneCardDetails) -> Void) { self.done = done }
	func onDetails(details: PhoneCardDetails) { done(details) }
}

/// 外壳查好菜单交回来 (PhoneCardMenuSource.menu)
final class PhoneCardMenuReceiver: NSObject, PhoneCardMenuCallback {
	private let done: (PhoneCardMenuContent) -> Void
	init(_ done: @escaping (PhoneCardMenuContent) -> Void) { self.done = done }
	func onMenu(content: PhoneCardMenuContent) { done(content) }
}

/// 拖起一张卡 ([card]) 时的那一项 (卡片、全部订阅里的一行都用它): 拖到别的 App 是这部 (剧照是这一集) 的链接; 能播的 (番、一集) 带上 [PhoneCardDrag],
/// 拖到常驻条上松手 = 后台播它 (见 PhoneCardDropTarget)。角色、制作人员不带: 拖出去只是链接, 常驻条与侧边栏不接
func phoneCardDragItem(_ card: PhoneCardMenu) -> UIDragItem? {
	guard let url = URL(string: card.shareUrl) else { return nil }
	let provider = NSItemProvider(object: url as NSURL)
	// 链接的名字 (同 Safari 拖出去的链接带的那一项): 备忘录、提醒事项、邮件里链接照这个名字显示, 不只是一串网址
	let name = card.title
	provider.registerDataRepresentation(forTypeIdentifier: "public.url-name", visibility: .all) { completion in
		completion(name.data(using: .utf8), nil)
		return nil
	}
	// 只收文字的地方收到「名字 链接」
	provider.registerObject(card.shareText as NSString, visibility: .all)
	provider.suggestedName = card.title
	let item = UIDragItem(itemProvider: provider)
	if card.playable { item.localObject = PhoneCardDrag(key: card.key, dropHint: card.accessoryDropHint) }
	return item
}

/// 从应用里拖起来的一张海报卡 (拖动项的 localObject): 哪张卡 [key], 拖到常驻条上方时常驻条写的 [dropHint]。只有应用自己认得它, 拖到别的 App 是链接。
final class PhoneCardDrag: NSObject {
	let key: String
	let dropHint: String
	init(key: String, dropHint: String) {
		self.key = key
		self.dropHint = dropHint
	}

	/// [session] 拖着的是不是应用里拖起来的一张海报卡 (落点只认它; 别的 App 拖来的、一次拖好几样的不认)
	static func of(_ session: UIDropSession) -> PhoneCardDrag? {
		guard session.localDragSession != nil, session.items.count == 1 else { return nil }
		return session.items.first?.localObject as? PhoneCardDrag
	}
}

/// 常驻条接住从应用里拖起来的海报卡 (PhoneCardDrag; 别的 App 拖来的不认): 悬在上方时常驻条放大一点、垫强调色、写「松手在后台播放「番名」」,
/// 松手后卡片缩进常驻条左边那张图的位置, 交给外壳在后台播这一部 (PhoneCardMenuSource.dropOnAccessory, 播哪一集同「播放」,
/// 开着「播放到电视」时是电视播); 开播了轻震一下, 常驻条随后变成这一部; 没有能播的集时常驻条左右晃一下 (外壳另提示一句)。
/// 常驻条收起成小条时同样接得住。
@available(iOS 26.0, *)
final class PhoneCardDropTarget: NSObject, UIDropInteractionDelegate {
	weak var accessory: PhoneNowPlayingAccessoryView?
	var source: () -> PhoneCardMenuSource? = { nil }

	func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
		PhoneCardDrag.of(session) != nil
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnter session: UIDropSession) {
		guard let card = PhoneCardDrag.of(session) else { return }
		accessory?.setDropHint(card.dropHint)
		UISelectionFeedbackGenerator().selectionChanged()
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
		UIDropProposal(operation: PhoneCardDrag.of(session) != nil ? .copy : .cancel)
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidExit session: UIDropSession) {
		accessory?.setDropHint(nil)
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnd session: UIDropSession) {
		accessory?.setDropHint(nil)
	}

	/// 松手时卡片缩进常驻条左边那张图的位置
	func dropInteraction(_ interaction: UIDropInteraction, previewForDropping item: UIDragItem, withDefault defaultPreview: UITargetedDragPreview) -> UITargetedDragPreview? {
		guard let accessory else { return nil }
		let target = UIDragPreviewTarget(
			container: accessory,
			center: CGPoint(x: 31, y: accessory.bounds.midY),
			transform: CGAffineTransform(scaleX: 0.1, y: 0.1)
		)
		return defaultPreview.retargetedPreview(with: target)
	}

	func dropInteraction(_ interaction: UIDropInteraction, performDrop session: UIDropSession) {
		accessory?.setDropHint(nil)
		guard let card = PhoneCardDrag.of(session), let source = source() else { return }
		source.dropOnAccessory(key: card.key, callback: PhoneCardDropReceiver { [weak self] started in
			if started {
				UIImpactFeedbackGenerator(style: .medium).impactOccurred()
			} else {
				self?.accessory?.shake()
			}
		})
	}
}

/// 海报卡拖到 Compose 画的落点上松手 = 在后台播这一部 (同 iOS 26 起 iPhone 拖到系统画的常驻条上, 见 PhoneCardDropTarget)。落点有 iPad 的侧边栏与
/// Compose 画的常驻条 (iPad 窄窗口里的手机布局、iOS 26 以前的 iPhone), 都是 Compose 画的, 这个挂在整个 Compose 视图上 (见 PhoneCardMenuPresenter.attachDrop),
/// 认应用里拖起来的海报卡 (PhoneCardDrag); 别的 App 拖来的链接在哪儿松手都接 (ExternalLinkDrop)。卡片的落点在哪、悬在上面画什么、松手后卡片缩到哪都由外壳定 (Kotlin 的 CardDropTargets):
/// 每挪一下按位置问 (PhoneCardMenuSource.dropPointAt), 在落点上才接、报给外壳 (onDropHover); 松手后卡片缩到问来的那一点,
/// 交给外壳在后台播 (dropOnAccessory; 没有能播的集时外壳提示一句)。
final class ComposeCardDropTarget: NSObject, UIDropInteractionDelegate {
	var source: () -> PhoneCardMenuSource? = { nil }
	/// 悬在落点上 (报过 onDropHover 还没撤)
	private var hovering = false
	/// 松手时卡片缩到的地方 (外壳给的)
	private var dropPoint: CGPoint?

	func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
		PhoneCardDrag.of(session) != nil || ExternalLinkDrop.accepts(session)
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
		if ExternalLinkDrop.accepts(session) { return UIDropProposal(operation: .copy) }
		guard let card = PhoneCardDrag.of(session), let source = source(), let view = interaction.view else { return UIDropProposal(operation: .cancel) }
		let location = session.location(in: view)
		guard let point = source.dropPointAt(x: Double(location.x), y: Double(location.y)) else {
			endHover()
			return UIDropProposal(operation: .cancel)
		}
		if !hovering { UISelectionFeedbackGenerator().selectionChanged() }
		hovering = true
		source.onDropHover(key: card.key, x: Double(location.x), y: Double(location.y))
		dropPoint = CGPoint(x: point.x, y: point.y)
		return UIDropProposal(operation: .copy)
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidExit session: UIDropSession) {
		endHover()
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidEnd session: UIDropSession) {
		endHover()
		dropPoint = nil
	}

	private func endHover() {
		guard hovering else { return }
		hovering = false
		source()?.onDropHover(key: nil, x: 0, y: 0)
	}

	/// 松手时卡片缩到外壳给的那一点 (侧边栏是中线、手指那一高度; 常驻条是左边那张图)
	func dropInteraction(_ interaction: UIDropInteraction, previewForDropping item: UIDragItem, withDefault defaultPreview: UITargetedDragPreview) -> UITargetedDragPreview? {
		guard let view = interaction.view, let point = dropPoint else { return nil }
		let target = UIDragPreviewTarget(container: view, center: point, transform: CGAffineTransform(scaleX: 0.1, y: 0.1))
		return defaultPreview.retargetedPreview(with: target)
	}

	func dropInteraction(_ interaction: UIDropInteraction, performDrop session: UIDropSession) {
		endHover()
		if ExternalLinkDrop.accepts(session) { return ExternalLinkDrop.open(session) }
		guard let card = PhoneCardDrag.of(session), let source = source() else { return }
		source.dropOnAccessory(key: card.key, callback: PhoneCardDropReceiver { started in
			if started { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
		})
	}
}

/// 卡片拖到常驻条 (iPad 是侧边栏) 上之后外壳交回来开没开播 (PhoneCardMenuSource.dropOnAccessory)
final class PhoneCardDropReceiver: NSObject, PhoneCardDropCallback {
	private let done: (Bool) -> Void
	init(_ done: @escaping (Bool) -> Void) { self.done = done }
	func onResult(started: Bool) { done(started) }
}

/// 原生控件上网上的图 (常驻条的封面、长按的预览与分享面板的链接预览、顶上那一行的头像) 共用的一份: 同一地址取过就用记着的,
/// 正在取就跟着等, 只发一次请求 (长按时先取、预览出来又要, 是同一张)。只在主线程上用
enum PhoneImages {
	private static let cache = NSCache<NSString, UIImage>()
	private static var pending: [String: [(UIImage) -> Void]] = [:]

	static func cached(_ url: String) -> UIImage? { cache.object(forKey: url as NSString) }

	/// 取 [url] 那张图交给 [done]: 记着的当场给, 否则取到后在主线程上给; 取不到不回
	static func load(_ url: String, done: @escaping (UIImage) -> Void) {
		if let cached = cached(url) { return done(cached) }
		guard !url.isEmpty, let address = URL(string: url) else { return }
		if pending[url] != nil {
			pending[url]?.append(done)
			return
		}
		pending[url] = [done]
		URLSession.shared.dataTask(with: address) { data, _, _ in
			let image = data.flatMap { UIImage(data: $0) }
			DispatchQueue.main.async {
				let waiting = Self.pending.removeValue(forKey: url) ?? []
				guard let image else { return }
				Self.cache.setObject(image, forKey: url as NSString)
				waiting.forEach { $0(image) }
			}
		}.resume()
	}
}

/// 长按海报卡抬起后的预览 (照别家 app): 左边封面, 右边番名 (粗, 至多三行)、原名、「季度 · 连载 · 共几话」、「★ 评分 #排名 · 人数」(星与分数用应用的主题色, 同详情页);
/// 灰字简介 (Bangumi 的, 没有就不排) 接在右边那栏下面, 封面旁边剩几行排几行 (至少两行); 横的预览简介在字下面整宽至多三行。
/// 先写卡片上的字 (番名与那行小字), 封面先用卡片给的图 (长按一开始就去取, 见 PhoneImages; 番的卡片取到之前垫那一块的快照);
/// 信息到了 ([apply]) 填上并换大图 (番是条目的海报, 角色与制作人员是原图), 高度跟着变 (系统把预览的变化做成动画)。
final class PhoneCardPreviewController: UIViewController {
	private static let artSize = CGSize(width: 104, height: 148)
	private static let padding: CGFloat = 16
	private static let spacing: CGFloat = 16
	private static let minSummaryLines = 2
	private static let landscapeSummaryLines = 3

	/// 预览至多多宽: iPhone 420; iPad 上系统给预览的宽至多 343 (12.9 寸上量的, 卡片在屏幕哪儿、横卡竖卡都一样, 菜单排在预览底下),
	/// 要得更宽的话整张等比缩小 (见 [viewDidLayoutSubviews]), 字跟着变小, 所以照它给得出的宽要, 字照原大
	static let maxWidth: CGFloat = UIDevice.current.userInterfaceIdiom == .pad ? 343 : 420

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
	/// 角色那一格的预览: 图多是全身立绘, 按比例铺满那一格时贴着上边裁 (头在上面); 番的封面、制作人员的照片居中裁 (见 PhoneCardMenu.coverTopAligned)
	private let topAligned: Bool
	/// 上一次按多大排的 (见 [viewDidLayoutSubviews])
	private var laidOut = CGSize.zero
	/// 装着全部内容的那一层: 系统把预览按比例缩小时整层跟着缩 (见 [viewDidLayoutSubviews])
	private let content = UIView()

	init(cover: UIView?, card: PhoneCardMenu, width: CGFloat, accent: UIColor) {
		self.cover = cover
		self.card = card
		self.width = width
		self.accent = accent
		landscape = card.frame.width > card.frame.height * 1.1
		topAligned = card.coverTopAligned
		super.init(nibName: nil, bundle: nil)
	}

	/// 按宽 [width] 排时封面那一格多大: 竖卡固定; 横卡与字同宽、同卡片的比例
	private func artSize(forWidth width: CGFloat) -> CGSize {
		guard landscape else { return Self.artSize }
		let artWidth = width - Self.padding * 2
		return CGSize(width: artWidth, height: (artWidth * CGFloat(card.frame.height / card.frame.width)).rounded())
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground
		art.layer.cornerRadius = 10
		art.clipsToBounds = true
		art.backgroundColor = .tertiarySystemFill
		view.addSubview(content)
		content.addSubview(art)
		// 封面: 番的卡片先垫那一块的快照 (按比例铺满那一格, 见 layout), 图取到了盖在上面; 角色与制作人员没有快照, 取到之前是底色
		if let cover { art.addSubview(cover) }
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
		content.addSubview(texts)
		summaryLabel.font = .systemFont(ofSize: 13)
		summaryLabel.textColor = .secondaryLabel
		summaryLabel.lineBreakMode = .byTruncatingTail
		summaryLabel.isHidden = true
		content.addSubview(summaryLabel)
		loadCover(card.coverUrl)
		requestSize()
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
		requestSize()
	}

	/// 按要的宽 ([width]) 排一遍, 把整张要多大报给系统 (preferredContentSize)。系统给的比要的小时 (iPad 上预览要与菜单一起放得下) 它只缩框、
	/// 不缩内容, 由 [viewDidLayoutSubviews] 处理
	private func requestSize() {
		preferredContentSize = CGSize(width: width, height: layout(width: width))
	}

	/// 系统给的大小与要的不一样时:
	/// - 按原比例缩小了 (系统给的宽比要的窄, 高按同一比例; iPad 上要的宽超过 [maxWidth] 时就这样): 内容照要的大小排, 整层等比缩小 —— 样子同 iPhone 上的, 只是小一号。
	///   按缩小后的大小重排的话封面 (固定大小) 被裁掉、简介挤没, 样子就不一样了
	/// - 只窄了或只矮了 (比例变了): 按实际大小重排, 字那一栏变窄就多换行, 排不下时简介少几行 (省略号收尾), 不被裁掉
	override func viewDidLayoutSubviews() {
		super.viewDidLayoutSubviews()
		let size = view.bounds.size
		let wanted = preferredContentSize
		guard size.width > 0, size.height > 0, wanted.width > 0, wanted.height > 0 else { return }
		let sameRatio = abs(size.width / size.height - wanted.width / wanted.height) < wanted.width / wanted.height * 0.02
		if sameRatio {
			if abs(laidOut.width - wanted.width) > 0.5 || abs(laidOut.height - wanted.height) > 0.5 { layout(width: wanted.width) }
			let scale = min(size.width / wanted.width, 1)
			content.transform = CGAffineTransform(scaleX: scale, y: scale)
		} else {
			content.transform = .identity
			if abs(size.width - laidOut.width) > 0.5 || abs(size.height - laidOut.height) > 0.5 {
				layout(width: size.width, maxHeight: size.height)
			}
		}
		content.center = CGPoint(x: size.width / 2, y: size.height / 2)
	}

	/// 竖卡: 字那一栏在封面右边、上边对齐; 简介接在这一栏下面, 行数 = 封面下沿以上还排得下几行, 不到两行按两行 (伸到封面下面)。
	/// 横卡: 字那一栏在图下面, 与图同宽; 简介再往下, 同宽至多三行。
	/// 按宽 [width] 排, 不超过 [maxHeight] 高 (排不下时简介少几行, 再不够就不排简介); 返回整张要多高 = 封面、字那一栏、简介里最低的那个 + 下留白
	@discardableResult
	private func layout(width: CGFloat, maxHeight: CGFloat = .infinity) -> CGFloat {
		let artBox = artSize(forWidth: width)
		art.frame = CGRect(origin: CGPoint(x: Self.padding, y: Self.padding), size: artBox)
		fitArtImage()
		if let cover {
			let size = cover.bounds.size
			if size.width > 0, size.height > 0 {
				let scale = max(artBox.width / size.width, artBox.height / size.height)
				cover.transform = CGAffineTransform(scaleX: scale, y: scale)
				cover.center = CGPoint(x: artBox.width / 2, y: artBox.height / 2)
			}
		}
		let textsX = landscape ? Self.padding : Self.padding + artBox.width + Self.spacing
		let textsY = landscape ? Self.padding + artBox.height + Self.spacing * 0.75 : Self.padding
		let textsWidth = max(0, width - textsX - Self.padding)
		let fitted = texts.systemLayoutSizeFitting(
			CGSize(width: textsWidth, height: UIView.layoutFittingCompressedSize.height),
			withHorizontalFittingPriority: .required,
			verticalFittingPriority: .fittingSizeLevel
		)
		// 字那一栏也不超出给的高 (窄到连这一栏都放不下时最下面几行被截, 极少见)
		let textsHeight = min(ceil(fitted.height), max(0, maxHeight - Self.padding - textsY))
		texts.frame = CGRect(x: textsX, y: textsY, width: textsWidth, height: textsHeight)
		let textsBottom = texts.frame.maxY
		var bottom = landscape ? textsBottom : max(Self.padding + artBox.height, textsBottom)
		summaryLabel.frame = .zero
		if !summaryLabel.isHidden {
			let summaryY = textsBottom + (landscape ? Self.spacing * 0.75 : Self.spacing * 0.5)
			var lines: Int
			if landscape {
				lines = Self.landscapeSummaryLines
			} else {
				let room = Self.padding + artBox.height - summaryY
				lines = max(Self.minSummaryLines, Int(floor(room / summaryLabel.font.lineHeight)))
			}
			// 给了高 (系统给的比要的矮) 时放不下这么多行就少排几行; 没给高 (按要的宽排, maxHeight 是无穷大) 时不算 —— 那样除出来的数转不成 Int
			if maxHeight.isFinite {
				lines = min(lines, Int(floor(max(0, maxHeight - Self.padding - summaryY) / summaryLabel.font.lineHeight)))
			}
			if lines > 0 {
				summaryLabel.numberOfLines = lines
				let summaryHeight = ceil(summaryLabel.sizeThatFits(CGSize(width: textsWidth, height: .greatestFiniteMagnitude)).height)
				summaryLabel.frame = CGRect(x: textsX, y: summaryY, width: textsWidth, height: summaryHeight)
				bottom = max(bottom, summaryLabel.frame.maxY)
			}
		}
		let height = bottom + Self.padding
		// 记下按多大排的: 给了高就记给的高 (内容比它矮时不再重排)
		laidOut = CGSize(width: width, height: maxHeight.isFinite ? maxHeight : height)
		content.bounds = CGRect(origin: .zero, size: laidOut)
		return height
	}

	/// 封面换成 [url] 那张: 缓存里有的当场换, 要等的取到后淡入; 后要的那张为准 (先要的晚到了不盖回去), 取不到留着原来的
	private func loadCover(_ url: String) {
		guard !url.isEmpty, url != loadingUrl else { return }
		loadingUrl = url
		var waited = false
		PhoneImages.load(url) { [weak self] image in
			guard let self, self.loadingUrl == url else { return }
			let show = {
				self.artImage.image = image
				self.fitArtImage()
			}
			if waited {
				UIView.transition(with: self.artImage, duration: 0.2, options: .transitionCrossDissolve, animations: show)
			} else {
				show()
			}
		}
		waited = true
	}

	/// 大图在封面那一格里的框: 按比例铺满那一格 (art 裁掉多出来的); 角色的 ([topAligned]) 贴着上边, 别的居中 (同 scaleAspectFill)
	private func fitArtImage() {
		let box = art.bounds.size
		guard topAligned, let size = artImage.image?.size, size.width > 0, size.height > 0, box.width > 0, box.height > 0 else {
			artImage.frame = art.bounds
			return
		}
		let scale = max(box.width / size.width, box.height / size.height)
		let fitted = CGSize(width: size.width * scale, height: size.height * scale)
		artImage.frame = CGRect(x: (box.width - fitted.width) / 2, y: 0, width: fitted.width, height: fitted.height)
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

/// iPhone 上几个系统画的半屏面板 (Kotlin 的 PlatformPhoneSheets: 搜索的筛选、追番标签的排序), iOS 15 起, 有没有系统底栏都在;
/// 从 Compose 视图所在窗口的根视图控制器弹出来。
@available(iOS 15.0, *)
final class PhoneSheetsHost: NSObject, PlatformPhoneSheets {
	private weak var composeView: UIView?
	private let filterSheet = PhoneFilterSheetPresenter()
	private let reorderSheet = PhoneReorderSheetPresenter()

	func attach(composeView: UIView) {
		self.composeView = composeView
	}

	func showFilterSheet(sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener) {
		guard let host = composeView?.window?.rootViewController else { return }
		filterSheet.show(sheet, listener: listener, from: host)
	}

	func hideFilterSheet() {
		filterSheet.hide()
	}

	func showReorderSheet(sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener) {
		guard let host = composeView?.window?.rootViewController else { return }
		reorderSheet.show(sheet, listener: listener, from: host)
	}

	func hideReorderSheet() {
		reorderSheet.hide()
	}
}

/// 搜索的筛选面板: 系统的 sheet (半屏、往上拉到全屏, 顶上有拖动条, 往下滑关掉), 里面一个导航栈 —— 第一页分组列表 (PhoneFilterSheetController),
/// 点一行推一页选项 (PhoneFilterOptionsController)。写什么、选中了哪些都由外壳给 (PlatformPhoneSheets.showFilterSheet, 见 PhoneSheetsHost), 点了只报给外壳,
/// 外壳算好新的再推过来 (原地刷新, 推进去的选项页也跟着刷新)。往下滑关掉算取消。
@available(iOS 15.0, *)
final class PhoneFilterSheetPresenter {
	private let presenter = PhoneSheetPresenter()
	private var root: PhoneFilterSheetController?
	private var listener: PhoneFilterSheetListener?

	func show(_ sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener, from host: UIViewController) {
		self.listener = listener
		if let root, presenter.isShowing {
			root.update(sheet, listener: listener)
			return
		}
		let root = PhoneFilterSheetController(sheet: sheet, listener: listener)
		self.root = root
		presenter.present(root, background: UIColor(argb: sheet.background), from: host) { [weak self] in
			let listener = self?.listener
			self?.root = nil
			self?.listener = nil
			listener?.onFilterCancel()
		}
	}

	/// 收起后不再拿着外壳的监听 (它带着那一页的草稿与回调)
	func hide() {
		root = nil
		listener = nil
		presenter.hide()
	}
}

/// 筛选面板第一页: 导航栏 取消 / 标题 / 完成, 第一组 (排序、最低评分、年份、季度), 第二组「标签」, 最下面「重置」(没有可重置的时候变灰点不了)。
/// 每行左边名字、右边现在选的 (灰字), 点了推那一行的选项页。
@available(iOS 15.0, *)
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
@available(iOS 15.0, *)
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
/// 写什么由外壳给 (PlatformPhoneSheets.showReorderSheet, 见 PhoneSheetsHost); 开着时再推来的不换, 不打断正在排的。完成 / 取消只报给外壳, 由外壳收起 (hideReorderSheet)。
@available(iOS 15.0, *)
final class PhoneReorderSheetPresenter {
	private let presenter = PhoneSheetPresenter()
	private var listener: PhoneReorderSheetListener?

	func show(_ sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener, from host: UIViewController) {
		if presenter.isShowing { return }
		self.listener = listener
		let root = PhoneReorderSheetController(sheet: sheet, listener: listener)
		presenter.present(root, background: UIColor(argb: sheet.background), from: host) { [weak self] in
			let listener = self?.listener
			self?.listener = nil
			listener?.onReorderCancel()
		}
	}

	func hide() {
		listener = nil
		presenter.hide()
	}
}

/// iPhone 上系统的半屏面板 (搜索的筛选、追番标签的排序) 的公共部分: 一个导航栈装着第一页, 系统的 sheet (半屏、往上拉到全屏, 顶上有拖动条);
/// 字、按钮与打勾用正文色 (同顶上那一行系统按钮), 不用主题色; 底色照 App, 半屏全屏一样。开着时点外面只关面板, 不点到后面的页面 (见 PhoneSheetShield)。
/// 往下滑关掉、点外面都算取消 (交给 [present] 的 onCancel); 外壳收起 ([hide]) 不算。
@available(iOS 15.0, *)
final class PhoneSheetPresenter: NSObject, UIAdaptivePresentationControllerDelegate {
	private var navigation: UINavigationController?
	private var onCancel: (() -> Void)?

	/// 面板开着
	var isShowing: Bool { navigation?.presentingViewController != nil }

	/// 从 [host] 之上最上面那一层弹出装着 [root] 的面板, 底色 [background]
	func present(_ root: UIViewController, background: UIColor, from host: UIViewController, onCancel: @escaping () -> Void) {
		self.onCancel = onCancel
		let navigation = UINavigationController(rootViewController: root)
		navigation.modalPresentationStyle = .pageSheet
		navigation.view.tintColor = .label
		let bar = UINavigationBarAppearance()
		bar.configureWithTransparentBackground()
		navigation.navigationBar.standardAppearance = bar
		navigation.navigationBar.scrollEdgeAppearance = bar
		navigation.view.backgroundColor = background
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
		PhoneSheetShield.cover(navigation) { [weak self] in self?.cancelByOutsideTap() }
	}

	/// 外壳收起 (不算取消)
	func hide() {
		onCancel = nil
		guard let navigation else { return }
		self.navigation = nil
		if navigation.presentingViewController != nil { navigation.dismiss(animated: true) }
	}

	/// 点了面板外面: 同往下滑, 算取消
	private func cancelByOutsideTap() {
		guard let navigation else { return }
		self.navigation = nil
		navigation.dismiss(animated: true)
		takeCancel()?()
	}

	/// 往下滑关掉了: 算取消
	func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
		navigation = nil
		takeCancel()?()
	}

	/// 取出取消的回调并松手: 关掉之后不再拿着它 (它连着外壳的监听)
	private func takeCancel() -> (() -> Void)? {
		let cancel = onCancel
		onCancel = nil
		return cancel
	}
}

/// 排序面板的列表: 一打开就在编辑态, 第一组每行右边是系统的拖动把手 (按住拖着换位置, 抬起、让位的动画与震动都是系统的), 不能删、不缩进;
/// 第二组一行「恢复默认顺序」(已经是默认顺序时变灰点不了)。导航栏 取消 / 标题 / 完成, 完成交回排好的 key。
@available(iOS 15.0, *)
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
/// 钉在屏幕上, 换页时不跟着页面滑: 换了一套按钮由系统淡入淡出 (切了底栏的标签时直接换上, 见 PhoneTopButtons.animated), 只是状态变了 (通知数、在不在投屏) 原地改。只有按钮接点按, 别处穿下去给 Compose。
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
		// 进页、返回时淡入淡出; 切了底栏的标签时直接换上 (同 iOS 各标签各一条顶栏)
		navItem.setLeftBarButtonItems(side(model.left, reversed: false), animated: model.animated)
		navItem.setRightBarButtonItems(side(model.right, reversed: true), animated: model.animated)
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

	/// 状态 (数字、开着、图、长按菜单) 原地改
	private func update(_ button: PhoneTopButton) {
		guard let item = items[button.key] else { return }
		item.badge = button.badge > 0 ? .count(Int(button.badge)) : nil
		item.tintColor = button.active ? .tintColor : nil
		item.isEnabled = button.enabled
		// 有点按又有菜单的按钮: 点按照旧, 长按出菜单 (系统顶栏按钮的做法, 如返回键长按列出往回的几页), 选了报那一项的 key
		item.menu = button.menu.isEmpty ? nil : UIMenu(children: button.menu.map { entry in
			UIAction(
				title: entry.title,
				subtitle: entry.subtitle,
				image: entry.symbol.isEmpty ? nil : UIImage(systemName: entry.symbol),
				state: entry.checked ? .on : .off
			) { [weak self] _ in self?.onTap?(entry.key) }
		})
		// 点了直接出菜单的 (如详情页的「⋯」): 没有主动作, 点一下系统就弹菜单
		if button.menuOnTap { item.primaryAction = nil }
		if let image = images[button.key] { item.image = image.withRenderingMode(.alwaysOriginal) }
	}

	/// 取网上的图 (见 PhoneImages), 裁成圆的, 原色画; 这一行换掉了就不再写回去
	private func loadImage(_ url: String, key: String) {
		PhoneImages.load(url) { [weak self] image in
			self?.setImage(Self.circle(image, diameter: 32), key: key)
		}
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
				switch state {
				case .failed:
					finish()
				// 「本地网络」权限被拒时停在 waiting, 错误是 DNS-SD 的 PolicyDenied (-65570): 报给 Kotlin, 好说去设置里打开
				case .waiting(let error):
					if case .dns(let code) = error, code == -65570 {
						callback.onLocalNetworkDenied()
						finish()
					}
				default:
					break
				}
			}
			browser.start(queue: .main)
			DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int(timeoutMillis))) { finish() }
		}
	}
}

/// 系统是不是因「本地网络」权限拦着连局域网 (Kotlin 的 PlatformLocalNetworkAccess: 手机连不上电视时分清是权限被拒还是电视关着):
/// 试连那台电视的地址, 被拦着时连接停在 waiting、路径的 unsatisfiedReason 是 localNetworkDenied; 连上了、被对方拒绝 (路径本身是通的) 或到点都算没拦。
final class PhoneLocalNetworkAccess: NSObject, PlatformLocalNetworkAccess {
	func checkDenied(host: String, port: Int32, timeoutMillis: Int64, callback: LocalNetworkCheckCallback) {
		DispatchQueue.main.async {
			guard let nwPort = NWEndpoint.Port(rawValue: UInt16(clamping: port)) else {
				callback.onResult(denied: false)
				return
			}
			let connection = NWConnection(host: NWEndpoint.Host(host), port: nwPort, using: .tcp)
			var done = false
			let finish = { (denied: Bool) in
				guard !done else { return }
				done = true
				connection.stateUpdateHandler = nil
				connection.cancel()
				callback.onResult(denied: denied)
			}
			connection.stateUpdateHandler = { state in
				switch state {
				case .waiting:
					// unsatisfiedReason 要 iOS 14.2, 更早的系统判不了, 算没拦
					if #available(iOS 14.2, *) {
						finish(connection.currentPath?.unsatisfiedReason == .localNetworkDenied)
					} else {
						finish(false)
					}
				case .ready, .failed, .cancelled:
					finish(false)
				default:
					break
				}
			}
			connection.start(queue: .main)
			DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int(timeoutMillis))) { finish(false) }
		}
	}

	/// 系统设置里本应用那一页 (「本地网络」开关在那里)
	func openSettings() {
		DispatchQueue.main.async {
			guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
			UIApplication.shared.open(url)
		}
	}
}
