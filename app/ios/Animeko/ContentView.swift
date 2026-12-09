import SwiftUI
import UIKit // Import UIKit for UIViewController specifics
import application // Import your KMP shared module (ensure this is the correct name)

struct ComposeView: UIViewControllerRepresentable {
	// Use the specific type of your container view controller
	typealias UIViewControllerType = MyUIViewController
	typealias Context = UIViewControllerRepresentableContext<Self>
	
	let app: AniIosApplication
	
	func makeUIViewController(context: Context) -> UIViewControllerType {
		let containerController = MyUIViewController()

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
/// 都是系统自己的。Compose 的手机外壳经 Kotlin 的 PlatformPhoneTabBar 同步标签、正在播放、显不显示、页面在不在顶上, 点按经 listener 回去。
///
/// 收起: 系统盯着每个标签页的「内容滚动视图」, 只认手指真拖它。这里每页一个看不见的滚动视图 (ScrollProxyViewController), 它的拖动手势
/// 挂到 Compose 页面上 (与 Compose 的手势同时成立、只认竖着拖), 手指拖页面的同时也真拖它。松手停下后按页面在不在顶上把它摆回 0 (往下拉才
/// 弹得回来、展开) 或摆到中间 (中途往回滚碰不到顶, 不展开); 这是代码改偏移, 系统不当它是滚动。
@available(iOS 26.0, *)
final class NativePhoneTabBar: NSObject, PlatformPhoneTabBar, UITabBarControllerDelegate {
	private let tabs = UITabBarController()
	private let overlay = PhoneTabBarPassthroughView()
	private let accessoryView = PhoneNowPlayingAccessoryView()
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
		accessoryView.onLongPress = { [weak self] in
			guard let self else { return }
			// 动作面板从常驻条长出来: 报常驻条在 Compose 页面里的位置与大小 (点)
			let frame = self.composeView.map { self.accessoryView.convert(self.accessoryView.bounds, to: $0) } ?? .zero
			self.listener?.onAccessoryLongPress(x: Double(frame.minX), y: Double(frame.minY), width: Double(frame.width), height: Double(frame.height))
		}
		accessoryView.onButton = { [weak self] in self?.listener?.onAccessoryButton() }
		accessoryView.onSwipe = { [weak self] older in self?.listener?.onAccessorySwipe(older: older) }
	}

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
		overlay.interactiveViews = { [weak self] in
			guard let self, self.visible else { return [] }
			return [self.tabs.tabBar, self.accessoryView]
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

	func setAccessoryHidden(hidden: Bool) {
		// 动作面板从常驻条长出来、盖住它时连同系统给的玻璃外壳一起藏起来 (只找常驻条自己那几层, 标签栏不藏)
		accessoryShell().alpha = hidden ? 0 : 1
		// 面板开着时标签栏压暗 (Compose 那边的遮罩盖不到系统画的这一层)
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

/// 常驻条里的内容 (系统给套上玻璃): 左边一张方图 (剧照居中裁, 没有图时画占位), 中间番名与「第 N 集 · 状态」, 右边播放 / 暂停。
/// 点别处 = 进播放页 (没得播时开动作面板), 按住 = 开动作面板; 左右滑 = 翻播放记录 (照 Apple Music 的迷你播放器: 内容跟着手指在玻璃里滑,
/// 松手过了四分之一宽或甩得快就翻过去 —— 滑出去、等新内容到了从另一边滑进来; 翻不动的那边拉着回弹)。见 Kotlin 的 PlatformPhoneTabBarListener。
@available(iOS 26.0, *)
final class PhoneNowPlayingAccessoryView: UIView {
	var onTap: (() -> Void)?
	var onLongPress: (() -> Void)?
	var onButton: (() -> Void)?
	/// 翻过去了: true = 往左 (更早的播放记录)。
	var onSwipe: ((Bool) -> Void)?
	var canNewer = false
	var canOlder = false

	private let art = UIImageView()
	private let titleLabel = UILabel()
	private let subtitleLabel = UILabel()
	private let button = UIButton(type: .system)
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

		titleLabel.font = .systemFont(ofSize: 15, weight: .semibold)
		titleLabel.textColor = .label
		subtitleLabel.font = .systemFont(ofSize: 13)
		subtitleLabel.textColor = .secondaryLabel

		let texts = UIStackView(arrangedSubviews: [titleLabel, subtitleLabel])
		texts.axis = .vertical
		texts.spacing = 0

		button.tintColor = .label
		button.addAction(UIAction { [weak self] _ in self?.onButton?() }, for: .touchUpInside)
		button.translatesAutoresizingMaskIntoConstraints = false

		for view in [art, texts, button] { row.addArrangedSubview(view) }
		row.axis = .horizontal
		row.alignment = .center
		row.spacing = 10
		row.translatesAutoresizingMaskIntoConstraints = false
		addSubview(row)
		NSLayoutConstraint.activate([
			art.widthAnchor.constraint(equalToConstant: 32),
			art.heightAnchor.constraint(equalToConstant: 32),
			button.widthAnchor.constraint(equalToConstant: 40),
			button.heightAnchor.constraint(equalToConstant: 40),
			row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 8),
			row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -8),
			row.topAnchor.constraint(equalTo: topAnchor),
			row.bottomAnchor.constraint(equalTo: bottomAnchor),
		])
		let longPress = UILongPressGestureRecognizer(target: self, action: #selector(longPressed(_:)))
		longPress.minimumPressDuration = 0.4
		addGestureRecognizer(longPress)
		let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
		// 按住的那一下不再算点
		tap.require(toFail: longPress)
		addGestureRecognizer(tap)
		addGestureRecognizer(pan)
	}

	required init?(coder: NSCoder) { fatalError() }

	@objc private func tapped() { onTap?() }

	@objc private func longPressed(_ gesture: UILongPressGestureRecognizer) {
		guard gesture.state == .began else { return }
		UIImpactFeedbackGenerator(style: .medium).impactOccurred()
		onLongPress?()
	}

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
		button.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 20, weight: .medium)), for: .normal)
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
