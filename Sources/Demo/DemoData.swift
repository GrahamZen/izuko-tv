import UIKit

/// 原型的假数据: 几部订着的作品 (连载中、已完结), 封面是现画的色块 (不连网), 菜单照正式 app 长按卡片的那份排 (点了只弹提示)。
enum DemoData {
	struct Subscription {
		let id: Int
		let title: String
		let detail: String
		let unwatched: Int
		let finished: Bool
		let hue: CGFloat
		let obscured: Bool
	}

	static var subscriptions: [Subscription] = [
		Subscription(id: 101, title: "你好，我是受心上人所托来做恋爱药的魔女。", detail: "第 12 集 · 今天 12:30", unwatched: 3, finished: false, hue: 0.62, obscured: false),
		Subscription(id: 102, title: "青之箱 第二季", detail: "第 37 集 · 周日 07:30", unwatched: 10, finished: false, hue: 0.08, obscured: false),
		Subscription(id: 103, title: "学生会也有洞！", detail: "第 12 集 · 下周六 09:30", unwatched: 0, finished: false, hue: 0.33, obscured: false),
		Subscription(id: 104, title: "药屋少女的呢喃 第三季", detail: "第 52 集 · 周五 23:40", unwatched: 1, finished: false, hue: 0.9, obscured: false),
		Subscription(id: 105, title: "某部要打码的作品", detail: "第 4 集 · 周四 01:00", unwatched: 2, finished: false, hue: 0.75, obscured: true),
		Subscription(id: 201, title: "FX战士久留美", detail: "已完结 · 共 12 集", unwatched: 12, finished: true, hue: 0.0, obscured: false),
		Subscription(id: 202, title: "葬送的芙莉莲 第二季", detail: "已完结 · 共 10 集", unwatched: 0, finished: true, hue: 0.5, obscured: false),
	]

	static let strings = SubscriptionListStrings(
		unsubscribe: "取消订阅",
		more: "更多",
		confirmOne: { "取消订阅「\($0)」？" },
		confirmMany: { "取消订阅这 \($0) 部作品？" },
		confirmBody: "之后播出新集时不再提醒，也不再出现在订阅页。",
		cancel: "取消",
		selected: { "已选择 \($0) 部" },
	)

	static func title(of id: Int) -> String { subscriptions.first { $0.id == id }?.title ?? "\(id)" }

	static func content(_ list: [Subscription], notificationsOff: Bool) -> SubscriptionListContent {
		func row(_ s: Subscription) -> SubscriptionListRow {
			SubscriptionListRow(
				id: s.id, title: s.title, detail: s.detail,
				unwatched: s.unwatched > 0 ? "\(s.unwatched) 集未看" : nil,
				coverURL: "demo://\(s.id)", obscured: s.obscured, menuKey: "demo-\(s.id)",
			)
		}
		let unwatched = list.reduce(0) { $0 + $1.unwatched }
		return SubscriptionListContent(
			title: "全部订阅",
			summary: unwatched > 0 ? "\(list.count) 部 · \(unwatched) 集未看" : "\(list.count) 部",
			covers: list.filter { !$0.obscured }.map { "demo://\($0.id)" },
			sections: [
				SubscriptionListSection(key: "airing", title: "连载中", rows: list.filter { !$0.finished }.map(row)),
				SubscriptionListSection(key: "finished", title: "已完结", rows: list.filter { $0.finished }.map(row)),
			],
			footer: "在作品详情或长按卡片，选「订阅」即可添加。订阅只提醒播出，不会自动下载。",
			emptyTitle: "还没有订阅",
			notificationsOff: notificationsOff ? SubscriptionListNotice(title: "通知已关闭", body: "订阅的作品播出时不会提醒。", button: "去设置打开") : nil,
		)
	}

	private static var covers: [String: UIImage] = [:]

	/// 现画一张竖版封面 (渐变底 + 番名), 记下来下次直接给; 稍等一下再交, 像从网上取的
	static func cover(_ url: String, completion: @escaping (UIImage?) -> Void) {
		if let cached = covers[url] { return completion(cached) }
		guard let id = Int(url.replacingOccurrences(of: "demo://", with: "")), let s = subscriptions.first(where: { $0.id == id }) ?? removed[id] else {
			return completion(nil)
		}
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
			let size = CGSize(width: 300, height: 420)
			let image = UIGraphicsImageRenderer(size: size).image { context in
				let colors = [UIColor(hue: s.hue, saturation: 0.55, brightness: 0.95, alpha: 1).cgColor,
							  UIColor(hue: s.hue + 0.08, saturation: 0.7, brightness: 0.45, alpha: 1).cgColor] as CFArray
				let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1])!
				context.cgContext.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: size.width, y: size.height), options: [])
				let face = UIBezierPath(ovalIn: CGRect(x: 90, y: 60, width: 120, height: 120))
				UIColor.white.withAlphaComponent(0.35).setFill()
				face.fill()
				let paragraph = NSMutableParagraphStyle()
				paragraph.alignment = .center
				(s.title as NSString).draw(
					in: CGRect(x: 16, y: 250, width: size.width - 32, height: 150),
					withAttributes: [.font: UIFont.boldSystemFont(ofSize: 30), .foregroundColor: UIColor.white, .paragraphStyle: paragraph],
				)
			}
			covers[url] = image
			completion(image)
		}
	}

	/// 取消订阅了的还要画得出封面 (落回的动画、拖着的那张)
	private static var removed: [Int: Subscription] = Dictionary(uniqueKeysWithValues: subscriptions.map { ($0.id, $0) })

	/// 照正式 app 长按卡片的那份菜单排: 最上面一排 (分享、播放、后台播放), 「订阅」(订着, 打勾), 几种收藏 (现在的打勾), 最下面「取消追番」
	static func menu(for row: SubscriptionListRow, toast: @escaping (String) -> Void) -> UIMenu {
		let top = UIMenu(options: .displayInline, children: [
			UIAction(title: "分享", image: UIImage(systemName: "square.and.arrow.up")) { _ in toast("分享 \(row.title)") },
			UIAction(title: "播放", image: UIImage(systemName: "play.fill")) { _ in toast("播放 \(row.title)") },
			UIAction(title: "后台播放", image: UIImage(systemName: "play.rectangle.on.rectangle")) { _ in toast("后台播放") },
		])
		top.preferredElementSize = .medium
		let subscribe = UIMenu(options: .displayInline, children: [
			UIAction(title: "订阅", image: UIImage(systemName: "bell"), state: .on) { _ in toast("取消订阅 \(row.title)") },
		])
		let states = UIMenu(options: .displayInline, children: ["想看", "在看", "看过", "搁置", "抛弃"].enumerated().map { index, name in
			UIAction(title: name, state: index == 1 ? .on : .off) { _ in toast("改成\(name)") }
		})
		let confirm = UIAction(title: "取消追番", image: UIImage(systemName: "trash"), attributes: .destructive) { _ in toast("取消追番") }
		let remove = UIMenu(options: .displayInline, children: [
			UIMenu(title: "取消追番", image: UIImage(systemName: "trash"), options: .destructive, children: [confirm]),
		])
		return UIMenu(children: [top, subscribe, states, remove])
	}
}
