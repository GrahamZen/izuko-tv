import UIKit

/// 原型的壳: 系统的标签栏 (五格, 只有「订阅」有内容), 订阅那一格是导航栈 —— 根页一颗「全部订阅」按钮, 推进去是要验的那一页。
/// 顶上一行用系统的导航栏按钮, 代替正式 app 里外壳画的那一行 (同样是系统的液态玻璃按钮)。
@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
	func application(_ application: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
		let config = UISceneConfiguration(name: nil, sessionRole: session.role)
		config.delegateClass = SceneDelegate.self
		return config
	}
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
	var window: UIWindow?

	func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
		guard let scene = scene as? UIWindowScene else { return }
		let window = UIWindow(windowScene: scene)
		let tabs = UITabBarController()
		let arguments = ProcessInfo.processInfo.arguments
		/// 几格: 首页、追番、订阅 (导航栈: 根页一颗「全部订阅」)、下载、搜索。搜索默认是系统的搜索标签 (UISearchTab), 启动参数 -plainSearch 换成普通标签,
		/// 用来对照 iOS 26 两种的摆法 (展开时、往下滚收起时); 页面都是能滚的长列表 (收起要真滚)。
		func page(_ title: String) -> UIViewController { DemoScrollPage(title: title) }
		let subscriptions = UINavigationController(rootViewController: DemoFeedViewController())
		let home = UITab(title: "首页", image: UIImage(systemName: "house.fill"), identifier: "home") { _ in page("首页") }
		let collection = UITab(title: "追番", image: UIImage(systemName: "star.fill"), identifier: "collection") { _ in page("追番") }
		let subscribe = UITab(title: "订阅", image: UIImage(systemName: "play.square.stack.fill"), identifier: "subscriptions") { _ in subscriptions }
		let downloads = UITab(title: "下载", image: UIImage(systemName: "arrow.down.circle.fill"), identifier: "downloads") { _ in page("下载") }
		let search: UITab
		if arguments.contains("-plainSearch") {
			search = UITab(title: "搜索", image: UIImage(systemName: "magnifyingglass"), identifier: "search") { _ in page("搜索") }
		} else {
			let searchTab = UISearchTab { _ in page("搜索") }
			searchTab.automaticallyActivatesSearch = false
			// -searchFixed: 搜索跟别的格一样排在格子里 (不钉在尾巴上)
			if arguments.contains("-searchFixed") { searchTab.preferredPlacement = .fixed }
			if arguments.contains("-searchDefault") { searchTab.preferredPlacement = .default }
			if arguments.contains("-searchMovable") { searchTab.preferredPlacement = .movable }
			if arguments.contains("-searchOptional") { searchTab.preferredPlacement = .optional }
			search = searchTab
		}
		tabs.tabs = [home, collection, subscribe, downloads, search]
		tabs.selectedTab = arguments.contains("-searchSelected") ? search : arguments.contains("-homeSelected") ? home : subscribe
		if #available(iOS 26.0, *), !arguments.contains("-noAccessory") {
			tabs.tabBarMinimizeBehavior = .onScrollDown
			// 常驻条 (同 app 的正在播放)
			let label = UILabel()
			label.text = "正在播放 · 第 1 集"
			label.font = .preferredFont(forTextStyle: .subheadline)
			let accessory = UIView()
			label.translatesAutoresizingMaskIntoConstraints = false
			accessory.addSubview(label)
			NSLayoutConstraint.activate([
				label.leadingAnchor.constraint(equalTo: accessory.leadingAnchor, constant: 16),
				label.centerYAnchor.constraint(equalTo: accessory.centerYAnchor),
			])
			tabs.bottomAccessory = UITabAccessory(contentView: accessory)
		}
		// 截图用: 启动参数 -openList 直接推进「全部订阅」, -editing 再进多选并选上第一部
		if arguments.contains("-openList") {
			let list = DemoListContainer()
			list.startEditing = arguments.contains("-editing")
			subscriptions.pushViewController(list, animated: false)
		}
		window.rootViewController = tabs
		window.makeKeyAndVisible()
		self.window = window
	}
}

/// 订阅那一格的根页 (代替动态): 一颗按钮推进「全部订阅」
final class DemoFeedViewController: UIViewController {
	override func viewDidLoad() {
		super.viewDidLoad()
		title = "订阅"
		navigationItem.largeTitleDisplayMode = .always
		navigationController?.navigationBar.prefersLargeTitles = true
		view.backgroundColor = .systemBackground
		var config = UIButton.Configuration.bordered()
		config.title = "全部订阅"
		config.image = UIImage(systemName: "chevron.right")
		config.imagePlacement = .trailing
		let button = UIButton(configuration: config, primaryAction: UIAction { [weak self] _ in
			self?.navigationController?.pushViewController(DemoListContainer(), animated: true)
		})
		button.translatesAutoresizingMaskIntoConstraints = false
		view.addSubview(button)
		NSLayoutConstraint.activate([
			button.centerXAnchor.constraint(equalTo: view.centerXAnchor),
			button.centerYAnchor.constraint(equalTo: view.centerYAnchor),
		])
	}
}

/// 一页能滚的长列表 (代替别的几格): 启动参数 -scrolled 时起来一秒后自己往下滚一截 (看底栏收起的样子)
final class DemoScrollPage: UITableViewController {
	private let pageTitle: String

	init(title: String) {
		pageTitle = title
		super.init(style: .plain)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func viewDidLoad() {
		super.viewDidLoad()
		tableView.register(UITableViewCell.self, forCellReuseIdentifier: "cell")
		if ProcessInfo.processInfo.arguments.contains("-scrolled") {
			DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in
				self?.tableView.setContentOffset(CGPoint(x: 0, y: 600), animated: true)
			}
		}
	}

	override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { 80 }

	override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
		let cell = tableView.dequeueReusableCell(withIdentifier: "cell", for: indexPath)
		var config = cell.defaultContentConfiguration()
		config.text = "\(pageTitle) \(indexPath.row + 1)"
		cell.contentConfiguration = config
		return cell
	}
}
