import UIKit

/// 「全部订阅」的一行: 订着的一部 ([id] 是 Bangumi 条目号), 番名 [title], 第二行 [detail] (下一集什么时候 / 已完结 · 共 N 集, 已经按界面语言写好),
/// 有没看的集时 [unwatched] (「3 集未看」, 写在第二行前面、主题色), 封面 [coverURL] (竖版, 行里取上部方块), 要打码时 [obscured];
/// [menuKey] 是它在卡片菜单里的编号 (正式 app 里菜单、预览、拖出去照它取)。
struct SubscriptionListRow: Hashable {
	let id: Int
	let title: String
	let detail: String
	let unwatched: String?
	let coverURL: String
	let obscured: Bool
	let menuKey: String
}

/// 一组 (连载中 / 已完结): [key] 认这一组, [title] 组名
struct SubscriptionListSection: Hashable {
	let key: String
	let title: String
	let rows: [SubscriptionListRow]
}

/// 这一页此刻的样子 (外壳每次有变化整份推过来): 标题 [title] 与下面一行 [summary] (「2 部 · 13 集未看」), 几组 [sections],
/// 最后一段说明 [footer]; 一部都没订时 [sections] 为空, 显示 [emptyTitle] 与 [footer]。[covers] 页头那块图用的几张封面。
/// 系统里这个应用的通知关着时 [notificationsOff] 有值 (标题、说明、按钮), 挂在页头下面。
struct SubscriptionListContent {
	let title: String
	let summary: String
	let covers: [String]
	let sections: [SubscriptionListSection]
	let footer: String
	let emptyTitle: String
	let notificationsOff: SubscriptionListNotice?

	var isEmpty: Bool { sections.allSatisfy { $0.rows.isEmpty } }
}

/// 页头下面那条「通知已关闭」: 点 [button] 去系统设置
struct SubscriptionListNotice {
	let title: String
	let body: String
	let button: String
}

/// 这一页上用到的固定的字 (按界面语言, 外壳给)
struct SubscriptionListStrings {
	/// 左滑露出的、多选后批量的「取消订阅」
	let unsubscribe: String
	/// 「⋯」的读屏名
	let more: String
	/// 批量取消前问的那句: 一部时 (番名), 几部时 (部数)
	let confirmOne: (String) -> String
	let confirmMany: (Int) -> String
	/// 问的那句下面的说明, 与「取消」
	let confirmBody: String
	let cancel: String
	/// 多选时中间那行字: 「已选择 N 部」
	let selected: (Int) -> String
}

/// 这一页要外壳做的事 (正式 app 里由 Kotlin 那边实现, 原型里是假的)
protocol SubscriptionListHost: AnyObject {
	/// 点一行: 进这一部的详情
	func open(_ id: Int)
	/// 取消订阅这几部 (左滑一部, 或多选后批量; 批量的已经问过)
	func unsubscribe(_ ids: [Int])
	/// 下拉刷新: 做完调 [done]
	func refresh(done: @escaping () -> Void)
	/// 这一部的菜单 (「⋯」点开的、长按出来的是同一份): 正式 app 里同长按卡片的那份 (收藏、播放、订阅、分享)
	func menu(for row: SubscriptionListRow) -> UIMenu
	/// 长按抬起来的预览 (正式 app 里同长按卡片的那张); 点它 = 打开
	func preview(for row: SubscriptionListRow) -> UIViewController?
	/// 拖出去的东西 (这一部的链接)
	func dragItem(for row: SubscriptionListRow) -> NSItemProvider?
	/// 取一张图 (封面), 取到在主线程交回; 取不到交 nil
	func loadImage(_ url: String, completion: @escaping (UIImage?) -> Void)
	/// 通知关着时点了「去设置打开」
	func openNotificationSettings()
	/// 多选的样子变了 (进出多选、选了几部): 顶上一行跟着换 (正式 app 里顶上一行由外壳画)
	func selectionChanged(editing: Bool, selected: Int, total: Int)
}
