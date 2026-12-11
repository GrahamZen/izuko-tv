import SwiftUI
import UIKit // Import UIKit for UIViewController specifics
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

	override init() {
		super.init()
		// 图标同 Compose 外壳的三项: 首页、追番、我的 (名字由外壳给, 跟着界面语言)
		let symbols = ["house.fill", "star.fill", "person.fill"]
		pages = symbols.enumerated().map { index, symbol in
			let page = PhoneTabScrollProxyController()
			page.tabBarItem = UITabBarItem(title: nil, image: UIImage(systemName: symbol), tag: index)
			page.onSettled = { [weak self] in self?.settle() }
			return page
		}
		tabs.viewControllers = pages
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

	private lazy var menuPresenter = PhoneAccessoryMenuPresenter(
		listener: { [weak self] in self?.listener },
		artImage: { [weak self] in self?.accessoryView.artImage }
	)

	/// 装到 [container] 上: 标签栏控制器盖在 Compose 页面 [composeView] 上面, 只有底栏与常驻条接点按, 别处穿下去。
	func install(in container: UIViewController, composeView: UIView) {
		self.composeView = composeView
		overlay.frame = container.view.bounds
		overlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		overlay.backgroundColor = .clear
		container.view.addSubview(overlay)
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
			if visible, index == tabs.selectedIndex, let view = composeView {
				page.attachPan(to: view)
			} else {
				page.detachPan()
			}
		}
	}

	private func settle() {
		guard tabs.selectedIndex < pages.count else { return }
		pages[tabs.selectedIndex].settle(atTop: atTop)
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
		guard i >= 0, i < pages.count, tabs.selectedIndex != i else { return }
		tabs.selectedIndex = i
		attachPan()
		settle()
	}

	func setTabLabels(home: String, collection: String, me: String) {
		for (page, title) in zip(pages, [home, collection, me]) {
			page.tabBarItem.title = title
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
		tabs.tabBar.tintColor = color
	}

	func setListener(listener: PlatformPhoneTabBarListener?) {
		self.listener = listener
	}

	// MARK: UITabBarControllerDelegate

	func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
		attachPan()
		listener?.onTabSelected(index: Int32(tabBarController.selectedIndex))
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
		return PhoneNowPlayingPreviewController(image: artImage(), title: model.title, lines: model.lines)
	}
}

/// 菜单上面那张预览卡 (照 Apple Music 的: 左边大方图、番名与几行小字、右边一个 ›)。
@available(iOS 26.0, *)
final class PhoneNowPlayingPreviewController: UIViewController {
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

/// 页面顶上一行系统玻璃按钮 (UIButton.Configuration.glass(), 同底栏一样是真的液态玻璃, 糊下面那层 Compose): 左边几颗、中间一个占满余下宽度的胶囊
/// (首页的搜索框)、右边几颗, 位置同 Compose 的首页顶栏那一行 (安全区下 6、高 44、左右 16、间距 10)。钉在屏幕上, 换页时不跟着页面滑:
/// 换了一套按钮就整行交叉淡入淡出 (同 iOS 的导航栏), 只是状态变了 (通知数、在不在投屏) 原地改。只有按钮接点按, 别处穿下去给 Compose。
/// 写什么见 Kotlin 的 TouchPhoneNativeTopBarHost。
@available(iOS 26.0, *)
final class PhoneTopGlassBar: UIView {
	var onTap: ((String) -> Void)?
	private var row: UIView?
	/// 这一行现在是哪几颗 (按位置与 key 认), 一样时原地改状态, 不重建。
	private var signature: [String] = []
	private var buttons: [String: UIButton] = [:]
	private var badges: [String: UILabel] = [:]

	func set(_ model: PhoneTopButtons) {
		let items = model.left + (model.center.map { [$0] } ?? []) + model.right
		let newSignature = model.left.map { "L:" + $0.key } + (model.center.map { ["C:" + $0.key] } ?? []) + model.right.map { "R:" + $0.key }
		if newSignature == signature, row != nil {
			for item in items { update(item) }
			return
		}
		signature = newSignature
		let old = row
		// 右滑返回把旧的那一行淡到一半时换页: 新的一行马上淡入, 不再等
		let afterSwipe = gestureRow != nil && gestureRow === old
		gestureRow = nil
		row = nil
		buttons = [:]
		badges = [:]
		if !items.isEmpty {
			let newRow = makeRow(model)
			newRow.alpha = 0
			addSubview(newRow)
			NSLayoutConstraint.activate([
				newRow.leadingAnchor.constraint(equalTo: leadingAnchor),
				newRow.trailingAnchor.constraint(equalTo: trailingAnchor),
				newRow.topAnchor.constraint(equalTo: topAnchor),
				newRow.bottomAnchor.constraint(equalTo: bottomAnchor),
			])
			// 先排好版再淡入: 不然按钮在淡入途中才排到位、玻璃底半路才出来, 图标先歪着出来再跳回正位
			layoutIfNeeded()
			row = newRow
			UIView.animate(withDuration: afterSwipe ? 0.2 : 0.3, delay: old == nil || afterSwipe ? 0 : 0.1, options: [.allowUserInteraction]) { newRow.alpha = 1 }
		}
		if let old {
			UIView.animate(withDuration: afterSwipe ? 0.12 : 0.2, animations: { old.alpha = 0 }, completion: { _ in old.removeFromSuperview() })
		}
	}

	/// 右滑返回时跟着手指变淡的那一行 (开始拖时的那一行); nil = 没在拖。换页 ([set]) 时清掉。
	private var gestureRow: UIView?

	/// 右滑返回的进度 (0 = 没在拖): 这一行跟着变淡。回到 0 时等一下再恢复: 返回成功时页面换过来、新的一套推过来要晚一两帧,
	/// 那时 [set] 已经清掉了 [gestureRow], 不会先恢复一下再换; 等到了还是这一行 (松手取消了) 才恢复。
	func setBackProgress(_ progress: Double) {
		if progress > 0 {
			if gestureRow == nil { gestureRow = row }
			guard let current = gestureRow, current === row else { return }
			current.layer.removeAllAnimations()
			current.alpha = CGFloat(max(0, 1 - progress))
		} else {
			guard let current = gestureRow else { return }
			DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(150)) { [weak self] in
				guard let self, self.gestureRow === current, self.row === current else { return }
				self.gestureRow = nil
				UIView.animate(withDuration: 0.15, delay: 0, options: [.allowUserInteraction]) { current.alpha = 1 }
			}
		}
	}

	private func makeRow(_ model: PhoneTopButtons) -> UIView {
		let row = UIView()
		row.translatesAutoresizingMaskIntoConstraints = false
		// 一行的那条道: 安全区下 6、高 44
		let lane = UILayoutGuide()
		row.addLayoutGuide(lane)
		let left = UIStackView(arrangedSubviews: model.left.map { makeButton($0) })
		let right = UIStackView(arrangedSubviews: model.right.map { makeButton($0) })
		for stack in [left, right] {
			stack.axis = .horizontal
			stack.spacing = 10
			stack.translatesAutoresizingMaskIntoConstraints = false
			row.addSubview(stack)
		}
		var constraints = [
			lane.topAnchor.constraint(equalTo: row.safeAreaLayoutGuide.topAnchor, constant: 6),
			lane.heightAnchor.constraint(equalToConstant: 44),
			lane.leadingAnchor.constraint(equalTo: row.leadingAnchor, constant: 16),
			lane.trailingAnchor.constraint(equalTo: row.trailingAnchor, constant: -16),
			left.leadingAnchor.constraint(equalTo: lane.leadingAnchor),
			left.centerYAnchor.constraint(equalTo: lane.centerYAnchor),
			right.trailingAnchor.constraint(equalTo: lane.trailingAnchor),
			right.centerYAnchor.constraint(equalTo: lane.centerYAnchor),
		]
		if let center = model.center {
			let pill = makeButton(center)
			row.addSubview(pill)
			constraints += [
				model.left.isEmpty
					? pill.leadingAnchor.constraint(equalTo: lane.leadingAnchor)
					: pill.leadingAnchor.constraint(equalTo: left.trailingAnchor, constant: 10),
				model.right.isEmpty
					? pill.trailingAnchor.constraint(equalTo: lane.trailingAnchor)
					: pill.trailingAnchor.constraint(equalTo: right.leadingAnchor, constant: -10),
				pill.centerYAnchor.constraint(equalTo: lane.centerYAnchor),
				pill.heightAnchor.constraint(equalToConstant: 44),
			]
		}
		NSLayoutConstraint.activate(constraints)
		return row
	}

	private func makeButton(_ item: PhoneTopButton) -> UIButton {
		let button = UIButton(configuration: Self.configuration(item))
		let key = item.key
		button.addAction(UIAction { [weak self] _ in self?.onTap?(key) }, for: .touchUpInside)
		button.translatesAutoresizingMaskIntoConstraints = false
		if item.title.isEmpty {
			button.widthAnchor.constraint(equalToConstant: 44).isActive = true
			button.heightAnchor.constraint(equalToConstant: 44).isActive = true
		} else {
			button.contentHorizontalAlignment = .leading
		}
		buttons[key] = button
		// 右上角红底数字 (通知数), 挂在按钮上、不接点按
		let badge = UILabel()
		badge.font = .systemFont(ofSize: 11, weight: .semibold)
		badge.textColor = .white
		badge.backgroundColor = .systemRed
		badge.textAlignment = .center
		badge.layer.cornerRadius = 9
		badge.clipsToBounds = true
		badge.isUserInteractionEnabled = false
		badge.translatesAutoresizingMaskIntoConstraints = false
		button.addSubview(badge)
		NSLayoutConstraint.activate([
			badge.heightAnchor.constraint(equalToConstant: 18),
			badge.widthAnchor.constraint(greaterThanOrEqualToConstant: 18),
			badge.centerXAnchor.constraint(equalTo: button.trailingAnchor, constant: -6),
			badge.centerYAnchor.constraint(equalTo: button.topAnchor, constant: 6),
		])
		badges[key] = badge
		applyBadge(item)
		return button
	}

	private func update(_ item: PhoneTopButton) {
		buttons[item.key]?.configuration = Self.configuration(item)
		applyBadge(item)
	}

	private func applyBadge(_ item: PhoneTopButton) {
		guard let badge = badges[item.key] else { return }
		badge.isHidden = item.badge <= 0
		badge.text = item.badge > 99 ? " 99+ " : " \(item.badge) "
	}

	private static func configuration(_ item: PhoneTopButton) -> UIButton.Configuration {
		var config = UIButton.Configuration.glass()
		config.image = UIImage(systemName: item.symbol)
		config.cornerStyle = .capsule
		if item.title.isEmpty {
			config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
			// 开着的状态 (在投屏) 用强调色
			config.baseForegroundColor = item.active ? .tintColor : .label
		} else {
			// 胶囊 (搜索框): 放大镜与字用次一级的颜色, 同 iOS 搜索框的占位字
			config.title = item.title
			config.imagePadding = 8
			config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 15, weight: .medium)
			config.baseForegroundColor = .secondaryLabel
			config.contentInsets = NSDirectionalEdgeInsets(top: 0, leading: 14, bottom: 0, trailing: 14)
		}
		return config
	}

	/// 只有按钮接点按, 这一行别处穿下去。
	override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
		guard let hit = super.hitTest(point, with: event) else { return nil }
		var view: UIView? = hit
		while let candidate = view, candidate !== self {
			if candidate is UIButton { return hit }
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
