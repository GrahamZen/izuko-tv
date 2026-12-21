import UIKit
import application

// 「全部订阅」(iPhone、iPad) 的原生页: 页面本身 (SubscriptionList*) 与纯 Swift 原型 subs-proto 里的同一份,
// 下面接 Kotlin 的 PlatformSubscriptionList (SubscriptionListBridge / SubscriptionListPageAdapter)。

// MARK: - SubscriptionListModel

/// 「全部订阅」的一行: 订着的一部 ([id] 是 Bangumi 条目号), 番名 [title], 第二行 [detail] (下一集什么时候 / 已完结 · 共 N 集, 已经按界面语言写好),
/// 有没看的集时 [unwatched] (「3 集未看」, 写在第二行前面、主题色), 封面 [coverURL] (竖版, 行里取上部方块), 要打码时 [obscured];
/// [menuKey] 是它在卡片菜单里的编号 (正式 app 里菜单、预览、拖出去照它取); [searchNames] 搜索认的名字 (中文名、原名、别名)。
struct SubscriptionListRow: Hashable {
	let id: Int
	let title: String
	let detail: String
	let unwatched: String?
	let coverURL: String
	let obscured: Bool
	let menuKey: String
	let searchNames: [String]
	/// 电视上开着它的自动下载 (多选取消前要写明电视会怎样)
	let downloadingOnTV: Bool

	/// 搜索框里的字 [query] 按空格拆开, 每个词都在某个名字里就算 (不分大小写、全半角、声调符号, 名字里的空格不算)
	func matches(_ query: String) -> Bool {
		query.split(whereSeparator: \.isWhitespace).allSatisfy { word in
			searchNames.contains { name in
				name.filter { !$0.isWhitespace }
					.range(of: word, options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: .current) != nil
			}
		}
	}
}

/// 一组 (连载中 / 已完结): [key] 认这一组, [title] 组名
struct SubscriptionListSection: Hashable {
	let key: String
	let title: String
	let rows: [SubscriptionListRow]
}

/// 这一页此刻的样子 (外壳每次有变化整份推过来): 标题 [title] (导航栏的标题), 几组 [sections], 最后一段说明 [footer];
/// 一部都没订时 [sections] 为空, 显示 [emptyTitle] 与 [footer]。
/// 系统里这个应用的通知关着时 [notificationsOff] 有值 (标题、说明、按钮), 列表最上面挂一条。
struct SubscriptionListContent: Equatable {
	let title: String
	let sections: [SubscriptionListSection]
	let footer: String
	let emptyTitle: String
	let notificationsOff: SubscriptionListNotice?

	var isEmpty: Bool { sections.allSatisfy { $0.rows.isEmpty } }
}

/// 列表最上面那条「通知已关闭」: 点 [button] 去系统设置
struct SubscriptionListNotice: Equatable {
	let title: String
	let body: String
	let button: String
}

/// 这一页上用到的固定的字 (按界面语言, 外壳给)
struct SubscriptionListStrings {
	/// 左滑露出的、多选后批量的「取消订阅」
	let unsubscribe: String
	/// 右滑露出的「播放」
	let play: String
	/// 「⋯」的读屏名
	let more: String
	/// 批量取消前问的那句: 一部时 (番名), 几部时 (部数)
	let confirmOne: (String) -> String
	let confirmMany: (Int) -> String
	/// 问的那句下面的说明, 与「取消」
	let confirmBody: String
	let cancel: String
	/// 所选的里有电视上开着自动下载的时, 说明后面接的一段: 只选了一部时, 几部时 (其中有几部)
	let confirmOnTV: String
	let confirmSomeOnTV: (Int) -> String
	/// 多选时的标题: 「已选择 N 部」
	let selected: (Int) -> String
	/// 导航栏上几颗按钮的读屏名: 返回、进多选、退出多选、全选
	let back: String
	let select: String
	let exitSelection: String
	let selectAll: String
}

/// 这一页要外壳做的事 (正式 app 里由 Kotlin 那边实现, 原型里是假的)
protocol SubscriptionListHost: AnyObject {
	/// 点一行: 进这一部的详情
	func open(_ id: Int)
	/// 取消订阅这几部: 多选后批量的已经问过 (confirmed), 左滑一部的没有
	func unsubscribe(_ ids: [Int], confirmed: Bool)
	/// 右滑「播放」这一部 (正式 app 里同长按卡片菜单的「播放」: 播哪一集由它定, 没有能播的集时提示一句)
	func play(_ row: SubscriptionListRow)
	/// 下拉刷新: 做完调 [done]
	func refresh(done: @escaping () -> Void)
	/// 这一部的菜单 (「⋯」点开的、长按出来的是同一份): 正式 app 里同长按卡片的那份 (收藏、播放、订阅、分享)
	func menu(for row: SubscriptionListRow) -> UIMenu
	/// 长按抬起来的预览 (正式 app 里同长按卡片的那张); 点它 = 打开
	func preview(for row: SubscriptionListRow) -> UIViewController?
	/// 拖起来的那一项 (同拖卡片: 拖到常驻条上松手后台播这一部, 拖到别的 App 是链接)
	func dragItem(for row: SubscriptionListRow) -> UIDragItem?
	/// 取一张图 (封面), 取到在主线程交回; 取不到交 nil
	func loadImage(_ url: String, completion: @escaping (UIImage?) -> Void)
	/// 通知关着时点了「去设置打开」
	func openNotificationSettings()
	/// 导航栏左边的返回
	func back()
	/// 进出多选 (正式 app 里返回手势在多选时先退出多选)
	func editingChanged(_ editing: Bool)
	/// 有一行抬起来了 (长按出了菜单, 或拖着) / 放下了
	func rowLifted(_ lifted: Bool)
}

// MARK: - SubscriptionListCell

/// 一行右边的「⋯」: 系统的菜单按钮, 记着有没有哪一行的菜单开着 ([menuOpen]; 收的动画走完才算收了, 点外面收菜单的那一下还算开着)
final class SubscriptionListMoreButton: UIButton {
	private(set) static var menuOpen = false

	override func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willDisplayMenuFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		super.contextMenuInteraction(interaction, willDisplayMenuFor: configuration, animator: animator)
		Self.menuOpen = true
	}

	override func contextMenuInteraction(
		_ interaction: UIContextMenuInteraction,
		willEndFor configuration: UIContextMenuConfiguration,
		animator: (any UIContextMenuInteractionAnimating)?
	) {
		super.contextMenuInteraction(interaction, willEndFor: configuration, animator: animator)
		guard let animator else {
			Self.menuOpen = false
			return
		}
		animator.addCompletion { Self.menuOpen = false }
	}
}

/// 一行 (照 Apple Music 播放列表里的一首): 左边方形封面 (竖版封面取上部, 小圆角、细边), 右边番名与第二行 (没看的集数用主题色写在前面),
/// 最右一颗「⋯」(系统的菜单按钮: 点了弹菜单, 按住滑着选)。编辑 (多选) 时左边出系统的选择圆圈, 「⋯」收起。分隔线从字的左边起。
@available(iOS 15.0, *)
final class SubscriptionListCell: UICollectionViewListCell {
	/// iPad 上字与封面小一档, 同侧边栏与订阅页; iPhone 上同 Apple Music
	private static let pad = UIDevice.current.userInterfaceIdiom == .pad
	static let artSize: CGFloat = pad ? 40 : 48

	/// 页面的底色 (行平时就是它, 按下、选中时换成系统的那一层)
	var pageBackground: UIColor = .systemBackground {
		didSet { if pageBackground != oldValue { setNeedsUpdateConfiguration() } }
	}

	/// 排好后报这一行左边的边距 (多选时内容让开勾选圈, 不报): 页头、页尾照它对齐, 见页面的 alignSupplementaries
	var onLeadingMargin: ((CGFloat) -> Void)?

	private let art = UIImageView()
	private let artBlur = UIVisualEffectView(effect: UIBlurEffect(style: .systemThinMaterial))
	private let titleLabel = UILabel()
	private let detailLabel = UILabel()
	private let moreButton = SubscriptionListMoreButton(type: .system)
	private var shownURL: String?

	override init(frame: CGRect) {
		super.init(frame: frame)
		art.contentMode = .scaleAspectFill
		art.clipsToBounds = true
		art.layer.cornerRadius = 5
		art.layer.cornerCurve = .continuous
		art.layer.borderWidth = 0.5
		art.layer.borderColor = UIColor.separator.cgColor
		art.backgroundColor = .tertiarySystemFill
		artBlur.isHidden = true
		titleLabel.font = .preferredFont(forTextStyle: Self.pad ? .subheadline : .body)
		titleLabel.adjustsFontForContentSizeCategory = true
		detailLabel.font = .preferredFont(forTextStyle: Self.pad ? .footnote : .subheadline)
		detailLabel.adjustsFontForContentSizeCategory = true
		detailLabel.textColor = .secondaryLabel

		var config = UIButton.Configuration.plain()
		config.image = UIImage(systemName: "ellipsis")
		config.baseForegroundColor = .secondaryLabel
		config.contentInsets = NSDirectionalEdgeInsets(top: 10, leading: 10, bottom: 10, trailing: 4)
		moreButton.configuration = config
		moreButton.showsMenuAsPrimaryAction = true

		let text = UIStackView(arrangedSubviews: [titleLabel, detailLabel])
		text.axis = .vertical
		text.spacing = 2
		for view in [art, text] as [UIView] {
			view.translatesAutoresizingMaskIntoConstraints = false
			contentView.addSubview(view)
		}
		artBlur.translatesAutoresizingMaskIntoConstraints = false
		art.addSubview(artBlur)
		NSLayoutConstraint.activate([
			art.leadingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.leadingAnchor),
			art.centerYAnchor.constraint(equalTo: contentView.centerYAnchor),
			art.widthAnchor.constraint(equalToConstant: Self.artSize),
			art.heightAnchor.constraint(equalToConstant: Self.artSize),
			art.topAnchor.constraint(greaterThanOrEqualTo: contentView.topAnchor, constant: 4),
			contentView.bottomAnchor.constraint(greaterThanOrEqualTo: art.bottomAnchor, constant: 4),
			artBlur.leadingAnchor.constraint(equalTo: art.leadingAnchor),
			artBlur.trailingAnchor.constraint(equalTo: art.trailingAnchor),
			artBlur.topAnchor.constraint(equalTo: art.topAnchor),
			artBlur.bottomAnchor.constraint(equalTo: art.bottomAnchor),
			text.leadingAnchor.constraint(equalTo: art.trailingAnchor, constant: 12),
			text.trailingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.trailingAnchor),
			text.centerYAnchor.constraint(equalTo: contentView.centerYAnchor),
			text.topAnchor.constraint(greaterThanOrEqualTo: contentView.topAnchor, constant: 8),
			contentView.bottomAnchor.constraint(greaterThanOrEqualTo: text.bottomAnchor, constant: 8),
			// 分隔线从字的左边起 (同 Apple Music)
			separatorLayoutGuide.leadingAnchor.constraint(equalTo: text.leadingAnchor),
		])
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func layoutSubviews() {
		super.layoutSubviews()
		if contentView.frame.minX == 0 { onLeadingMargin?(contentView.directionalLayoutMargins.leading) }
	}

	override func updateConfiguration(using state: UICellConfigurationState) {
		super.updateConfiguration(using: state)
		var background = UIBackgroundConfiguration.listPlainCell().updated(for: state)
		if !state.isHighlighted && !state.isSelected { background.backgroundColor = pageBackground }
		backgroundConfiguration = background
	}

	func configure(_ row: SubscriptionListRow, menu: UIMenu, moreLabel: String, host: SubscriptionListHost?) {
		titleLabel.text = row.title
		let detail = NSMutableAttributedString()
		if let unwatched = row.unwatched {
			detail.append(NSAttributedString(string: "● \(unwatched)", attributes: [.foregroundColor: tintColor ?? .tintColor]))
			detail.append(NSAttributedString(string: " · "))
		}
		detail.append(NSAttributedString(string: row.detail))
		detailLabel.attributedText = detail
		artBlur.isHidden = !row.obscured
		moreButton.menu = menu
		moreButton.accessibilityLabel = moreLabel
		accessories = [
			.multiselect(displayed: .whenEditing),
			.customView(configuration: .init(customView: moreButton, placement: .trailing(displayed: .whenNotEditing), reservedLayoutWidth: .actual)),
		]
		if shownURL != row.coverURL {
			shownURL = row.coverURL
			art.image = nil
			let url = row.coverURL
			host?.loadImage(url) { [weak self] image in
				guard let self, self.shownURL == url else { return }
				self.art.image = image.map(Self.topSquare)
			}
		}
	}

	/// 竖版封面取上部的方块 (脸多在那里), 就画成显示的大小: 照图的大小画的话, 大封面一张就是几千像素见方的位图, 一屏十几行在主线程上要画一秒
	private static func topSquare(_ image: UIImage) -> UIImage {
		let scale = artSize / max(1, min(image.size.width, image.size.height))
		let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
		let origin = CGPoint(x: (artSize - size.width) / 2, y: -max(0, size.height - artSize) * 0.2)
		return UIGraphicsImageRenderer(size: CGSize(width: artSize, height: artSize)).image { _ in image.draw(in: CGRect(origin: origin, size: size)) }
	}
}

// MARK: - SubscriptionListHeader

/// 页头: 只有通知关着时那一条「通知已关闭」(点按钮去系统设置); 通知开着时是空的、不占高。
@available(iOS 15.0, *)
final class SubscriptionListHeader: UICollectionReusableView {
	static let kind = "subscription-list-header"

	private let notice = SubscriptionListNoticeView()
	/// 那一条在的时候的约束 / 不在时页头高 0 的约束
	private var noticeShown: [NSLayoutConstraint] = []
	private var noticeHidden: NSLayoutConstraint!
	private var shown = false

	override init(frame: CGRect) {
		super.init(frame: frame)
		notice.translatesAutoresizingMaskIntoConstraints = false
		addSubview(notice)
		noticeShown = [
			notice.topAnchor.constraint(equalTo: topAnchor, constant: 8),
			notice.leadingAnchor.constraint(equalTo: layoutMarginsGuide.leadingAnchor),
			notice.trailingAnchor.constraint(equalTo: layoutMarginsGuide.trailingAnchor),
			notice.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -8),
		]
		noticeHidden = heightAnchor.constraint(equalToConstant: 0)
		noticeHidden.priority = .required - 1
		NSLayoutConstraint.activate([noticeHidden])
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	func configure(_ content: SubscriptionListContent, host: SubscriptionListHost?) {
		let off = content.notificationsOff
		if let off { notice.configure(off) { host?.openNotificationSettings() } }
		let show = off != nil
		notice.isHidden = !show
		guard show != shown else { return }
		shown = show
		if show {
			noticeHidden.isActive = false
			NSLayoutConstraint.activate(noticeShown)
		} else {
			NSLayoutConstraint.deactivate(noticeShown)
			noticeHidden.isActive = true
		}
	}
}

/// 「通知已关闭」那一条: 浅红底, 标题、说明, 右边一颗按钮
@available(iOS 15.0, *)
private final class SubscriptionListNoticeView: UIView {
	private let titleLabel = UILabel()
	private let bodyLabel = UILabel()
	private let button = UIButton(type: .system)
	private var onTap: (() -> Void)?

	override init(frame: CGRect) {
		super.init(frame: frame)
		backgroundColor = UIColor.systemRed.withAlphaComponent(0.15)
		layer.cornerRadius = 14
		layer.cornerCurve = .continuous
		titleLabel.font = .preferredFont(forTextStyle: .headline)
		bodyLabel.font = .preferredFont(forTextStyle: .footnote)
		bodyLabel.textColor = .secondaryLabel
		bodyLabel.numberOfLines = 0
		var config = UIButton.Configuration.filled()
		config.baseBackgroundColor = .systemRed
		config.cornerStyle = .capsule
		button.configuration = config
		button.addAction(UIAction { [weak self] _ in self?.onTap?() }, for: .touchUpInside)
		let text = UIStackView(arrangedSubviews: [titleLabel, bodyLabel])
		text.axis = .vertical
		text.spacing = 2
		let row = UIStackView(arrangedSubviews: [text, button])
		row.alignment = .center
		row.spacing = 12
		row.translatesAutoresizingMaskIntoConstraints = false
		addSubview(row)
		NSLayoutConstraint.activate([
			row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 14),
			row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -14),
			row.topAnchor.constraint(equalTo: topAnchor, constant: 12),
			row.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -12),
		])
		button.setContentHuggingPriority(.required, for: .horizontal)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	func configure(_ notice: SubscriptionListNotice, onTap: @escaping () -> Void) {
		titleLabel.text = notice.title
		bodyLabel.text = notice.body
		button.configuration?.title = notice.button
		self.onTap = onTap
	}
}

// MARK: - SubscriptionListViewController

/// 「全部订阅」(iPhone、iPad), 照 Apple Music 的播放列表那一页, 整页都用系统的; 装在自己的导航控制器里 (见 [navigation]):
/// - 导航栏: 左边返回、中间标题、右边「选择」; 内容滚到它后面时的模糊是系统的。通知关着时列表最上面一条「通知已关闭」([SubscriptionListHeader]);
/// - 搜索: 导航栏的 UISearchController, 平时收着, 在最上面往下拉露出来; 点进去升到顶上一行、右边是系统的取消。只在订着的里面筛 (照名字,
///   见 [SubscriptionListRow.matches]), 分组照旧; 一部都没有时是系统的「无结果」;
/// - 分「连载中 / 已完结」两组, 一行见 [SubscriptionListCell]: 点了打开, 右滑「播放」, 左滑「取消订阅」, 长按出预览与菜单 (同长按卡片, 能拖出去),
///   「⋯」点了弹同一份菜单; 最后一段说明怎么添加; 下拉刷新;
/// - 多选 ([setEditing], 「选择」): 左边出系统的选择圆圈, 导航栏换成 退出 · 已选择 N 部 · 全选、取消订阅 (先问一句再一起取消)。
/// 内容由外壳整份推过来 ([apply]), 这一页只管画与手势; 要做的事都交给 [host]。
@available(iOS 15.0, *)
final class SubscriptionListViewController: UIViewController, UICollectionViewDelegate, UICollectionViewDragDelegate, UISearchResultsUpdating {
	weak var host: SubscriptionListHost?
	private let strings: SubscriptionListStrings
	private var content: SubscriptionListContent?
	private var rows: [Int: SubscriptionListRow] = [:]

	private var collectionView: UICollectionView!
	private var dataSource: UICollectionViewDiffableDataSource<String, Int>!
	/// 行左边的边距 (见 SubscriptionListCell.onLeadingMargin), 还没排出行时为 nil
	private var rowMargin: CGFloat?
	private let searchController = UISearchController(searchResultsController: nil)
	/// 此刻照着筛的字 (空 = 不筛)
	private var query = ""
	private let emptyView = SubscriptionListEmpty()
	private weak var header: SubscriptionListHeader?
	private weak var footer: SubscriptionListFooter?

	/// 有一行的菜单开着 / 正拖着一行 (从菜单接着拖出去时, 菜单先收、拖动还在)
	private var rowMenuOpen = false
	private var draggingRow = false
	private var rowLifted = false

	/// 页面的底色 (外壳给)
	private var pageBackground: UIColor = .systemBackground

	/// 底下要让开的高 (外壳给: 手机上是底栏连同常驻条); 没给时只让开安全区
	private var bottomInset: CGFloat = 0

	private lazy var backItem = barItem("chevron.backward", strings.back) { $0.host?.back() }
	private lazy var selectItem = barItem("checkmark.circle", strings.select) { $0.setEditing(true, animated: true) }
	private lazy var exitItem = barItem("xmark", strings.exitSelection) { $0.setEditing(false, animated: true) }
	private lazy var selectAllItem = barItem("checkmark.circle.fill", strings.selectAll) { $0.toggleSelectAll() }
	private lazy var unsubscribeItem = barItem("bell.slash", strings.unsubscribe) { $0.unsubscribeSelected() }

	/// 装着这一页的导航控制器 (外壳嵌的是它)
	func navigation() -> UINavigationController {
		let navigation = UINavigationController(rootViewController: self)
		if #unavailable(iOS 26.0) {
			// iOS 26 起按钮本来就是正文色
			navigation.navigationBar.tintColor = .label
		}
		return navigation
	}

	init(strings: SubscriptionListStrings, host: SubscriptionListHost?) {
		self.strings = strings
		self.host = host
		super.init(nibName: nil, bundle: nil)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func viewDidLoad() {
		super.viewDidLoad()
		collectionView = UICollectionView(frame: view.bounds, collectionViewLayout: makeLayout())
		collectionView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		showPageBackground()
		collectionView.allowsMultipleSelectionDuringEditing = true
		collectionView.alwaysBounceVertical = true
		// 搜索时一滚就收键盘
		collectionView.keyboardDismissMode = .onDrag
		// 末行滚得到底栏上面再高一截
		collectionView.contentInset.bottom = 24
		collectionView.delegate = self
		collectionView.dragDelegate = self
		// iPhone 上列表默认不让拖
		collectionView.dragInteractionEnabled = true
		let refresh = UIRefreshControl()
		refresh.addAction(UIAction { [weak self, weak refresh] _ in
			self?.host?.refresh { refresh?.endRefreshing() }
		}, for: .valueChanged)
		collectionView.refreshControl = refresh
		view.addSubview(collectionView)
		setContentScrollView(collectionView)
		if #unavailable(iOS 17.0) {
			emptyView.isHidden = true
			collectionView.backgroundView = emptyView
		}
		makeDataSource()
		setUpSearch()
		updateBar(animated: false)
		applyRows()
	}

	// MARK: 内容

	/// 页面的底色换成 [color] (同应用里别的卡片页)
	func setPageBackground(_ color: UIColor) {
		guard color != pageBackground else { return }
		pageBackground = color
		guard isViewLoaded else { return }
		showPageBackground()
		var snapshot = dataSource.snapshot()
		snapshot.reconfigureItems(snapshot.itemIdentifiers)
		dataSource.apply(snapshot, animatingDifferences: false)
	}

	private func showPageBackground() {
		view.backgroundColor = pageBackground
		collectionView.backgroundColor = pageBackground
	}

	/// 底下要让开 [points] 高 (手机上是底栏连同常驻条, 末行才滚得出来)
	func setBottomInset(_ points: CGFloat) {
		bottomInset = points
		updateBottomInset()
	}

	override func viewSafeAreaInsetsDidChange() {
		super.viewSafeAreaInsetsDidChange()
		updateBottomInset()
	}

	/// 系统的边距在进了窗口、转屏、分屏之后才定下来或变掉
	override func viewLayoutMarginsDidChange() {
		super.viewLayoutMarginsDidChange()
		alignSupplementaries()
	}

	/// 页头、页尾两边跟行对齐: 照行排好后报上来的边距 ([rowMargin]; 有的系统版本上跟 systemMinimumLayoutMargins 不一样);
	/// 还没有行时先用系统的, 不贴着窗口边的那一侧 (iPad 上左边是侧边栏) 系统给 0, 照另一侧的
	private func alignSupplementaries() {
		let side = rowMargin ?? max(systemMinimumLayoutMargins.leading, systemMinimumLayoutMargins.trailing)
		let margins = NSDirectionalEdgeInsets(top: 0, leading: side, bottom: 0, trailing: side)
		header?.directionalLayoutMargins = margins
		footer?.directionalLayoutMargins = margins
	}

	/// 点了状态栏 (iPhone 上由外壳接, 见 ContentView 的 PhoneStatusBarTapCatcher): 滚回最上面
	func scrollToTop() {
		guard isViewLoaded else { return }
		collectionView.setContentOffset(CGPoint(x: 0, y: -collectionView.adjustedContentInset.top), animated: true)
	}

	/// 外壳给的高已经含了系统的安全区, 只补多出来的那截
	private func updateBottomInset() {
		let extra = max(0, bottomInset - (navigationController?.view.safeAreaInsets.bottom ?? 0))
		if additionalSafeAreaInsets.bottom != extra { additionalSafeAreaInsets.bottom = extra }
	}

	/// 外壳推来的新样子 (整份): 跟上次一样就不动; 列表按差异更新, 只重画内容变了的行 (下一集、未看数), 页头重画
	func apply(_ content: SubscriptionListContent) {
		guard content != self.content else { return }
		self.content = content
		// 还没加载时先记着, 加载时照它排 (见 viewDidLoad)
		guard isViewLoaded else { return }
		applyRows()
		header?.configure(content, host: host)
	}

	/// 照推来的内容与搜索框里的字排一遍列表: 按差异更新, 只重画内容变了的行
	private func applyRows() {
		guard let content else { return }
		let old = rows
		rows = Dictionary(content.sections.flatMap { $0.rows }.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
		var snapshot = NSDiffableDataSourceSnapshot<String, Int>()
		// 同一部只出现一次 (连载中、已完结各算一组; 万一两组都有, 留前面那组的): 标识重复时系统的列表直接崩
		var seen = Set<Int>()
		for section in content.sections {
			let ids = section.rows.filter { query.isEmpty || $0.matches(query) }.map(\.id).filter { seen.insert($0).inserted }
			guard !ids.isEmpty else { continue }
			snapshot.appendSections([section.key])
			snapshot.appendItems(ids, toSection: section.key)
		}
		let changed = snapshot.itemIdentifiers.filter { id in old[id].map { $0 != rows[id] } ?? false }
		if !changed.isEmpty { snapshot.reconfigureItems(changed) }
		dataSource.apply(snapshot, animatingDifferences: collectionView.window != nil)
		if #available(iOS 17.0, *) {
			setNeedsUpdateContentUnavailableConfiguration()
		} else {
			emptyView.configure(title: content.emptyTitle, body: content.footer)
			emptyView.isHidden = !content.isEmpty
		}
		// 搜索时不写怎么添加
		footer?.isHidden = !query.isEmpty
		// 取消订阅了的从所选里拿掉
		updateSelection()
	}

	/// 列表里一行都没有时: 一部都没订写怎么添加, 搜索没有找到的是系统的「无结果」
	@available(iOS 17.0, *)
	override func updateContentUnavailableConfiguration(using state: UIContentUnavailableConfigurationState) {
		guard let content, dataSource.snapshot().numberOfItems == 0 else {
			contentUnavailableConfiguration = nil
			return
		}
		if content.isEmpty {
			var empty = UIContentUnavailableConfiguration.empty()
			empty.text = content.emptyTitle
			empty.secondaryText = content.footer
			contentUnavailableConfiguration = empty
		} else {
			contentUnavailableConfiguration = UIContentUnavailableConfiguration.search().updated(for: state)
		}
	}

	// MARK: 搜索

	private func setUpSearch() {
		searchController.searchResultsUpdater = self
		// 筛的就是这个列表, 不盖一层
		searchController.obscuresBackgroundDuringPresentation = false
		searchController.searchBar.autocapitalizationType = .none
		// 平时收着, 在最上面往下拉才露出来
		navigationItem.hidesSearchBarWhenScrolling = true
		if #available(iOS 16.0, *) {
			// 排在导航栏下面 (iOS 26 起默认摆到屏幕底下)
			navigationItem.preferredSearchBarPlacement = .stacked
		}
		definesPresentationContext = true
	}

	/// 页面出现之后才把搜索框挂上导航栏: 出现之前就挂着的, 系统一开始会让它露着
	override func viewDidAppear(_ animated: Bool) {
		super.viewDidAppear(animated)
		if navigationItem.searchController == nil { navigationItem.searchController = searchController }
	}

	func updateSearchResults(for searchController: UISearchController) {
		let bar = searchController.searchBar
		// 拼音还没上屏时先不筛
		guard bar.searchTextField.markedTextRange == nil else { return }
		let text = (bar.text ?? "").trimmingCharacters(in: .whitespaces)
		guard text != query else { return }
		query = text
		applyRows()
	}

	private func makeLayout() -> UICollectionViewLayout {
		var list = UICollectionLayoutListConfiguration(appearance: .plain)
		list.headerMode = .supplementary
		list.showsSeparators = true
		// 露出列表自己的底
		list.backgroundColor = .clear
		list.trailingSwipeActionsConfigurationProvider = { [weak self] indexPath in
			guard let self, let id = self.dataSource.itemIdentifier(for: indexPath) else { return nil }
			let action = UIContextualAction(style: .destructive, title: self.strings.unsubscribe) { [weak self] _, _, done in
				// 电视上开着自动下载的先问一句: 行留着, 只把露出来的按钮收回去
				let asks = self?.rows[id]?.downloadingOnTV == true
				self?.host?.unsubscribe([id], confirmed: false)
				done(!asks)
			}
			action.image = UIImage(systemName: "bell.slash")
			return UISwipeActionsConfiguration(actions: [action])
		}
		list.leadingSwipeActionsConfigurationProvider = { [weak self] indexPath in
			guard let self, let id = self.dataSource.itemIdentifier(for: indexPath) else { return nil }
			let action = UIContextualAction(style: .normal, title: self.strings.play) { [weak self] _, _, done in
				if let self, let row = self.rows[id] { self.host?.play(row) }
				done(true)
			}
			action.image = UIImage(systemName: "play.fill")
			action.backgroundColor = .systemBlue
			return UISwipeActionsConfiguration(actions: [action])
		}
		let layout = UICollectionViewCompositionalLayout { _, environment in
			let section = NSCollectionLayoutSection.list(using: list, layoutEnvironment: environment)
			// 组名跟着内容滚走 (同 Apple Music), 不钉在导航栏下面压着行
			section.boundarySupplementaryItems.forEach { $0.pinToVisibleBounds = false }
			return section
		}
		let config = UICollectionViewCompositionalLayoutConfiguration()
		let header = NSCollectionLayoutBoundarySupplementaryItem(
			layoutSize: NSCollectionLayoutSize(widthDimension: .fractionalWidth(1), heightDimension: .estimated(44)),
			elementKind: SubscriptionListHeader.kind, alignment: .top
		)
		let footer = NSCollectionLayoutBoundarySupplementaryItem(
			layoutSize: NSCollectionLayoutSize(widthDimension: .fractionalWidth(1), heightDimension: .estimated(80)),
			elementKind: SubscriptionListFooter.kind, alignment: .bottom
		)
		config.boundarySupplementaryItems = [header, footer]
		layout.configuration = config
		return layout
	}

	private func makeDataSource() {
		let cells = UICollectionView.CellRegistration<SubscriptionListCell, Int> { [weak self] cell, _, id in
			guard let self, let row = self.rows[id] else { return }
			cell.pageBackground = self.pageBackground
			cell.onLeadingMargin = { [weak self] margin in
				guard let self, self.rowMargin != margin else { return }
				self.rowMargin = margin
				self.alignSupplementaries()
			}
			cell.configure(row, menu: self.menu(for: row), moreLabel: self.strings.more, host: self.host)
		}
		dataSource = UICollectionViewDiffableDataSource(collectionView: collectionView) { collectionView, indexPath, id in
			collectionView.dequeueConfiguredReusableCell(using: cells, for: indexPath, item: id)
		}
		let sectionHeaders = UICollectionView.SupplementaryRegistration<UICollectionViewListCell>(elementKind: UICollectionView.elementKindSectionHeader) {
			[weak self] view, _, indexPath in
			guard let self, let key = self.dataSource.sectionIdentifier(for: indexPath.section),
				let section = self.content?.sections.first(where: { $0.key == key }) else { return }
			var config = UIListContentConfiguration.plainHeader()
			config.text = section.title
			config.textProperties.font = .systemFont(ofSize: self.traitCollection.userInterfaceIdiom == .pad ? 17 : 20, weight: .bold)
			config.textProperties.color = .label
			view.contentConfiguration = config
			view.backgroundConfiguration = .clear()
		}
		let pageHeader = UICollectionView.SupplementaryRegistration<SubscriptionListHeader>(elementKind: SubscriptionListHeader.kind) {
			[weak self] view, _, _ in
			guard let self else { return }
			self.header = view
			self.alignSupplementaries()
			if let content = self.content { view.configure(content, host: self.host) }
		}
		let pageFooter = UICollectionView.SupplementaryRegistration<SubscriptionListFooter>(elementKind: SubscriptionListFooter.kind) { [weak self] view, _, _ in
			guard let self else { return }
			self.footer = view
			self.alignSupplementaries()
			view.isHidden = !self.query.isEmpty
			view.configure(self.content.flatMap { $0.isEmpty ? nil : $0.footer } ?? "")
		}
		dataSource.supplementaryViewProvider = { collectionView, kind, indexPath in
			switch kind {
			case SubscriptionListHeader.kind: collectionView.dequeueConfiguredReusableSupplementary(using: pageHeader, for: indexPath)
			case SubscriptionListFooter.kind: collectionView.dequeueConfiguredReusableSupplementary(using: pageFooter, for: indexPath)
			default: collectionView.dequeueConfiguredReusableSupplementary(using: sectionHeaders, for: indexPath)
			}
		}
	}

	/// 一行的菜单 (「⋯」与长按同一份)
	private func menu(for row: SubscriptionListRow) -> UIMenu {
		host?.menu(for: row) ?? UIMenu(children: [])
	}

	// MARK: 多选

	override func setEditing(_ editing: Bool, animated: Bool) {
		super.setEditing(editing, animated: animated)
		collectionView.isEditing = editing
		if !editing {
			collectionView.indexPathsForSelectedItems?.forEach { collectionView.deselectItem(at: $0, animated: animated) }
		}
		updateBar(animated: animated)
		host?.editingChanged(editing)
	}

	private func barItem(_ symbol: String, _ label: String, action: @escaping (SubscriptionListViewController) -> Void) -> UIBarButtonItem {
		let item = UIBarButtonItem(image: UIImage(systemName: symbol), primaryAction: UIAction { [weak self] _ in
			if let self { action(self) }
		})
		item.accessibilityLabel = label
		return item
	}

	/// 导航栏上的按钮: 平常 返回 · 选择; 多选时 退出 · 全选、取消订阅 (这时不能搜)
	private func updateBar(animated: Bool) {
		navigationItem.setLeftBarButton(isEditing ? exitItem : backItem, animated: animated)
		navigationItem.setRightBarButtonItems(isEditing ? [unsubscribeItem, selectAllItem] : [selectItem], animated: animated)
		searchController.searchBar.searchTextField.isEnabled = !isEditing
		updateSelection()
	}

	/// 标题与按钮照选了几部: 一部没选时「取消订阅」灰着, 全选上了「全选」换成全不选
	private func updateSelection() {
		guard isViewLoaded else { return }
		let selected = selectedIDs().count
		let total = dataSource.snapshot().numberOfItems
		let title = isEditing ? strings.selected(selected) : content?.title
		if navigationItem.title != title { navigationItem.title = title }
		selectItem.isEnabled = total > 0
		unsubscribeItem.isEnabled = selected > 0
		selectAllItem.image = UIImage(systemName: total > 0 && selected == total ? "circle.dashed" : "checkmark.circle.fill")
	}

	/// 全选; 已经全选上了就全不选
	private func toggleSelectAll() {
		guard isEditing else { return }
		let all = dataSource.snapshot().itemIdentifiers.compactMap { dataSource.indexPath(for: $0) }
		let selected = collectionView.indexPathsForSelectedItems ?? []
		if selected.count == all.count {
			selected.forEach { collectionView.deselectItem(at: $0, animated: true) }
		} else {
			all.forEach { collectionView.selectItem(at: $0, animated: true, scrollPosition: []) }
		}
		updateSelection()
	}

	/// 取消订阅所选的几部: 先问一句 (从底下升起的那种, 同系统删东西), 确定才取消并退出多选
	private func unsubscribeSelected() {
		let ids = selectedIDs()
		guard !ids.isEmpty else { return }
		let title = ids.count == 1 ? strings.confirmOne(rows[ids[0]]?.title ?? "") : strings.confirmMany(ids.count)
		let onTV = ids.filter { rows[$0]?.downloadingOnTV == true }.count
		let tvNote = onTV == 0 ? nil : ids.count == 1 ? strings.confirmOnTV : strings.confirmSomeOnTV(onTV)
		let message = [strings.confirmBody, tvNote].compactMap { $0 }.joined(separator: "\n\n")
		let sheet = UIAlertController(title: title, message: message, preferredStyle: .actionSheet)
		sheet.addAction(UIAlertAction(title: strings.unsubscribe, style: .destructive) { [weak self] _ in
			self?.host?.unsubscribe(ids, confirmed: true)
			self?.setEditing(false, animated: true)
		})
		sheet.addAction(UIAlertAction(title: strings.cancel, style: .cancel))
		sheet.popoverPresentationController?.barButtonItem = unsubscribeItem
		// iPad 上搜索开着时也能多选, 这时搜索占着这一页的弹出
		(presentedViewController ?? self).present(sheet, animated: true)
	}

	private func selectedIDs() -> [Int] {
		(collectionView.indexPathsForSelectedItems ?? []).compactMap { dataSource.itemIdentifier(for: $0) }
	}

	// MARK: UICollectionViewDelegate

	/// 「⋯」的菜单开着 (到收完) 时点别处只收菜单: 系统照样把这一下交给列表, 这里不认成点了那一行
	func collectionView(_ collectionView: UICollectionView, shouldHighlightItemAt indexPath: IndexPath) -> Bool {
		!SubscriptionListMoreButton.menuOpen
	}

	func collectionView(_ collectionView: UICollectionView, shouldSelectItemAt indexPath: IndexPath) -> Bool {
		!SubscriptionListMoreButton.menuOpen
	}

	func collectionView(_ collectionView: UICollectionView, didSelectItemAt indexPath: IndexPath) {
		if isEditing { return updateSelection() }
		collectionView.deselectItem(at: indexPath, animated: true)
		searchController.searchBar.resignFirstResponder()
		if let id = dataSource.itemIdentifier(for: indexPath) { host?.open(id) }
	}

	func collectionView(_ collectionView: UICollectionView, didDeselectItemAt indexPath: IndexPath) {
		if isEditing { updateSelection() }
	}

	func collectionView(_ collectionView: UICollectionView, contextMenuConfigurationForItemsAt indexPaths: [IndexPath], point: CGPoint) -> UIContextMenuConfiguration? {
		guard !isEditing, indexPaths.count == 1, let id = dataSource.itemIdentifier(for: indexPaths[0]), let row = rows[id] else { return nil }
		return UIContextMenuConfiguration(
			identifier: NSNumber(value: id),
			previewProvider: { [weak self] in self?.host?.preview(for: row) },
			actionProvider: { [weak self] _ in self?.menu(for: row) }
		)
	}

	func collectionView(_ collectionView: UICollectionView, willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration, animator: any UIContextMenuInteractionCommitAnimating) {
		guard let id = (configuration.identifier as? NSNumber)?.intValue else { return }
		animator.addCompletion { [weak self] in self?.host?.open(id) }
	}

	func collectionView(_ collectionView: UICollectionView, willDisplayContextMenu configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
		rowMenuOpen = true
		updateRowLifted()
	}

	func collectionView(_ collectionView: UICollectionView, willEndContextMenuInteraction configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?) {
		rowMenuOpen = false
		updateRowLifted()
	}

	private func updateRowLifted() {
		let lifted = rowMenuOpen || draggingRow
		guard lifted != rowLifted else { return }
		rowLifted = lifted
		host?.rowLifted(lifted)
	}

	// MARK: UICollectionViewDragDelegate

	func collectionView(_ collectionView: UICollectionView, itemsForBeginning session: any UIDragSession, at indexPath: IndexPath) -> [UIDragItem] {
		guard !isEditing, let id = dataSource.itemIdentifier(for: indexPath), let row = rows[id], let item = host?.dragItem(for: row) else { return [] }
		return [item]
	}

	func collectionView(_ collectionView: UICollectionView, dragSessionWillBegin session: any UIDragSession) {
		draggingRow = true
		updateRowLifted()
	}

	func collectionView(_ collectionView: UICollectionView, dragSessionDidEnd session: any UIDragSession) {
		draggingRow = false
		updateRowLifted()
	}
}

/// 列表最后那段说明 (怎么添加)
@available(iOS 15.0, *)
final class SubscriptionListFooter: UICollectionReusableView {
	static let kind = "subscription-list-footer"
	private let label = UILabel()

	override init(frame: CGRect) {
		super.init(frame: frame)
		label.font = .preferredFont(forTextStyle: UIDevice.current.userInterfaceIdiom == .pad ? .caption1 : .footnote)
		label.textColor = .secondaryLabel
		label.numberOfLines = 0
		label.translatesAutoresizingMaskIntoConstraints = false
		addSubview(label)
		NSLayoutConstraint.activate([
			label.leadingAnchor.constraint(equalTo: layoutMarginsGuide.leadingAnchor),
			label.trailingAnchor.constraint(equalTo: layoutMarginsGuide.trailingAnchor),
			label.topAnchor.constraint(equalTo: topAnchor, constant: 20),
			label.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -8),
		])
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	func configure(_ text: String) { label.text = text }
}

/// 一部都没订时列表背后的那几行字 (iOS 17 起用系统的空白页, 见 updateContentUnavailableConfiguration)
@available(iOS 15.0, *)
private final class SubscriptionListEmpty: UIView {
	private let titleLabel = UILabel()
	private let bodyLabel = UILabel()

	override init(frame: CGRect) {
		super.init(frame: frame)
		titleLabel.font = .preferredFont(forTextStyle: .headline)
		titleLabel.textAlignment = .center
		bodyLabel.font = .preferredFont(forTextStyle: .subheadline)
		bodyLabel.textColor = .secondaryLabel
		bodyLabel.textAlignment = .center
		bodyLabel.numberOfLines = 0
		let stack = UIStackView(arrangedSubviews: [titleLabel, bodyLabel])
		stack.axis = .vertical
		stack.spacing = 8
		stack.translatesAutoresizingMaskIntoConstraints = false
		addSubview(stack)
		NSLayoutConstraint.activate([
			stack.leadingAnchor.constraint(equalTo: layoutMarginsGuide.leadingAnchor, constant: 16),
			stack.trailingAnchor.constraint(equalTo: layoutMarginsGuide.trailingAnchor, constant: -16),
			stack.centerYAnchor.constraint(equalTo: centerYAnchor, constant: 120),
		])
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	func configure(title: String, body: String) {
		titleLabel.text = title
		bodyLabel.text = body
	}
}

// MARK: - 接 Kotlin

/// Kotlin 的 PlatformSubscriptionList: 建「全部订阅」那一页 (起来时设好, 见 ContentView)
@available(iOS 15.0, *)
final class SubscriptionListBridge: NSObject, PlatformSubscriptionList {
	func makePage(strings: PlatformSubscriptionListStrings, listener: PlatformSubscriptionListListener) -> PlatformSubscriptionListPage {
		SubscriptionListPageAdapter(strings: strings, listener: listener)
	}
}

/// 建出来的一页: Kotlin 推来的内容换成页面认的样子, 页面要做的事报回 Kotlin ([listener]);
/// 一行的菜单、预览、拖出去照它在卡片菜单里的编号 (menuKey) 取, 同长按卡片 (见 PhoneCardMenuPresenter 的扩展)。
@available(iOS 15.0, *)
final class SubscriptionListPageAdapter: NSObject, PlatformSubscriptionListPage, SubscriptionListHost {
	private let listener: PlatformSubscriptionListListener
	private let page: SubscriptionListViewController
	private let navigation: UINavigationController

	var controller: Any { navigation }

	init(strings: PlatformSubscriptionListStrings, listener: PlatformSubscriptionListListener) {
		self.listener = listener
		// Kotlin 给的字里番名 / 部数的位置写着 {}
		let fill: (String, String) -> String = { template, value in template.replacingOccurrences(of: "{}", with: value) }
		page = SubscriptionListViewController(
			strings: SubscriptionListStrings(
				unsubscribe: strings.unsubscribe,
				play: strings.play,
				more: strings.more,
				confirmOne: { fill(strings.confirmOne, $0) },
				confirmMany: { fill(strings.confirmMany, String($0)) },
				confirmBody: strings.confirmBody,
				cancel: strings.cancel,
				confirmOnTV: strings.confirmOnTv,
				confirmSomeOnTV: { fill(strings.confirmSomeOnTv, String($0)) },
				selected: { fill(strings.selected, String($0)) },
				back: strings.back,
				select: strings.select,
				exitSelection: strings.exitSelection,
				selectAll: strings.selectAll
			),
			host: nil
		)
		navigation = page.navigation()
		super.init()
		page.host = self
	}

	// MARK: PlatformSubscriptionListPage

	func setContent(content: PlatformSubscriptionListContent) {
		page.apply(SubscriptionListContent(
			title: content.title,
			sections: content.sections.map { section in
				SubscriptionListSection(key: section.key, title: section.title, rows: section.rows.map { row in
					SubscriptionListRow(
						id: Int(row.subjectId), title: row.title, detail: row.detail, unwatched: row.unwatched,
						coverURL: row.coverUrl, obscured: row.obscured, menuKey: row.menuKey, searchNames: row.searchNames,
						downloadingOnTV: row.downloadingOnTv
					)
				})
			},
			footer: content.footer,
			emptyTitle: content.emptyTitle,
			notificationsOff: content.notificationsOff.map { SubscriptionListNotice(title: $0.title, body: $0.body, button: $0.button) }
		))
	}

	func setPageBackground(argb: Int32) {
		page.setPageBackground(UIColor(argb: argb))
	}

	func setBottomInset(points: Double) {
		page.setBottomInset(CGFloat(points))
	}

	func setEditing(editing: Bool) {
		page.setEditing(editing, animated: true)
	}

	func scrollToTop() {
		page.scrollToTop()
	}

	// MARK: SubscriptionListHost

	func open(_ id: Int) {
		listener.onOpen(subjectId: Int32(id))
	}

	func unsubscribe(_ ids: [Int], confirmed: Bool) {
		listener.onUnsubscribe(subjectIds: ids.map { KotlinInt(value: Int32($0)) }, confirmed: confirmed)
	}

	func play(_ row: SubscriptionListRow) {
		PhoneCardMenuPresenter.main?.play(forKey: row.menuKey)
	}

	func refresh(done: @escaping () -> Void) {
		listener.onRefresh(done: SubscriptionListDoneReceiver(done))
	}

	func menu(for row: SubscriptionListRow) -> UIMenu {
		PhoneCardMenuPresenter.main?.menu(forKey: row.menuKey) ?? UIMenu(children: [])
	}

	func preview(for row: SubscriptionListRow) -> UIViewController? {
		PhoneCardMenuPresenter.main?.preview(forKey: row.menuKey)
	}

	func dragItem(for row: SubscriptionListRow) -> UIDragItem? {
		PhoneCardMenuPresenter.main?.dragItem(forKey: row.menuKey)
	}

	func loadImage(_ url: String, completion: @escaping (UIImage?) -> Void) {
		PhoneImages.load(url) { completion($0) }
	}

	func openNotificationSettings() {
		listener.onOpenNotificationSettings()
	}

	func back() {
		listener.onBack()
	}

	func editingChanged(_ editing: Bool) {
		listener.onEditingChanged(editing: editing)
	}

	func rowLifted(_ lifted: Bool) {
		// 同抬起一张卡片: 停掉页面上那颗收底栏用的拖动手势, 不然手指一挪它就当成滚动, 把菜单打断、拖不出去
		PhoneCardMenuPresenter.main?.onLift?(lifted)
	}
}

/// 下拉刷新做完了 (Kotlin 那边刷完调)
@available(iOS 15.0, *)
final class SubscriptionListDoneReceiver: NSObject, PlatformSubscriptionListDone {
	private let done: () -> Void
	init(_ done: @escaping () -> Void) { self.done = done }
	func onDone() { done() }
}

/// 原生画的列表里的一行用长按卡片的那一套: 按它在卡片菜单里的编号取菜单 (打开时才查现在是哪种收藏)、预览 (左边封面、右边番名与条目信息,
/// 查到就填上)、拖出去的链接。用主界面那一份 ([main], 挂在 Compose 视图或系统底栏那一层, 不是弹窗层的)。
extension PhoneCardMenuPresenter {
	static weak var main: PhoneCardMenuPresenter?

	func menu(forKey key: String) -> UIMenu? {
		guard let source, let card = source.cardOf(key: key) else { return nil }
		return UIMenu(children: [
			UIDeferredMenuElement { [weak self] completion in
				source.menu(key: key, callback: PhoneCardMenuReceiver { content in
					completion(self?.menuElements(content, card: card, source: source) ?? [])
				})
			},
		])
	}

	func preview(forKey key: String) -> UIViewController? {
		guard let source, let card = source.cardOf(key: key) else { return nil }
		PhoneImages.load(card.coverUrl) { _ in }
		let width = min(UIScreen.main.bounds.width - 32, PhoneCardPreviewController.maxWidth)
		let controller = PhoneCardPreviewController(cover: nil, card: card, width: width, accent: accent)
		source.details(key: key, callback: PhoneCardDetailsReceiver { [weak controller] details in controller?.apply(details) })
		return controller
	}

	/// 播这一部 (同菜单里的「播放」)
	func play(forKey key: String) {
		source?.onCardMenuAction(key: key, itemKey: "play")
	}

	/// 拖起这一行 (同拖卡片: 拖到常驻条上松手后台播这一部, 拖到别的 App 是链接, 见 phoneCardDragItem)
	func dragItem(forKey key: String) -> UIDragItem? {
		source?.cardOf(key: key).flatMap { phoneCardDragItem($0) }
	}
}
