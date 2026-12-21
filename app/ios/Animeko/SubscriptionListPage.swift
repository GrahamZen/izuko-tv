import UIKit
import application

// 「全部订阅」(iPhone、iPad) 的原生页: 页面本身 (SubscriptionList*) 与纯 Swift 原型 subs-proto 里的同一份,
// 下面接 Kotlin 的 PlatformSubscriptionList (SubscriptionListBridge / SubscriptionListPageAdapter)。

// MARK: - SubscriptionListModel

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

// MARK: - SubscriptionListCell

/// 一行 (照 Apple Music 播放列表里的一首): 左边方形封面 (竖版封面取上部, 小圆角、细边), 右边番名与第二行 (没看的集数用主题色写在前面),
/// 最右一颗「⋯」(系统的菜单按钮: 点了弹菜单, 按住滑着选)。编辑 (多选) 时左边出系统的选择圆圈, 「⋯」收起。分隔线从字的左边起。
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

@available(iOS 15.0, *)
final class SubscriptionListCell: UICollectionViewListCell {
	static let artSize: CGFloat = 48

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
		titleLabel.font = .preferredFont(forTextStyle: .body)
		titleLabel.adjustsFontForContentSizeCategory = true
		detailLabel.font = .preferredFont(forTextStyle: .subheadline)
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

	/// 竖版封面取上部的方块 (脸多在那里)
	private static func topSquare(_ image: UIImage) -> UIImage {
		let side = min(image.size.width, image.size.height)
		let top = max(0, (image.size.height - side) * 0.2)
		let rect = CGRect(x: (image.size.width - side) / 2, y: top, width: side, height: side)
		return UIGraphicsImageRenderer(size: rect.size).image { _ in image.draw(at: CGPoint(x: -rect.minX, y: -rect.minY)) }
	}
}

// MARK: - SubscriptionListHeader

/// 页头 (照 Apple Music 播放列表那一页): 顶上一块图 (订着的前几部封面拼成两行两列, 糊开; 顶上略暗、往下淡进页面底色) 压着大字标题,
/// 铺到屏顶 (顶上一行的按钮浮在图上); 图下面居中标题与「N 部 · M 集未看」; 通知关着时再挂一条「通知已关闭」(点按钮去系统设置)。
@available(iOS 15.0, *)
final class SubscriptionListHeader: UICollectionReusableView {
	static let kind = "subscription-list-header"
	/// 图的高 (另加状态栏那一截)
	static let artHeight: CGFloat = 300

	private let art = UIImageView()
	private let shade = CAGradientLayer()
	private let fade = CAGradientLayer()
	private let bigTitle = UILabel()
	private let titleLabel = UILabel()
	private let summaryLabel = UILabel()
	private let notice = SubscriptionListNoticeView()
	private var artHeight: NSLayoutConstraint!
	private var coversKey: [String] = []

	/// 页头的图占多高 (连同状态栏那一截), 页面按它算顶上的模糊什么时候出来
	var artBottom: CGFloat { artHeight.constant }

	override init(frame: CGRect) {
		super.init(frame: frame)
		art.contentMode = .scaleAspectFill
		art.clipsToBounds = true
		art.backgroundColor = .secondarySystemBackground
		shade.colors = [UIColor.black.withAlphaComponent(0.3).cgColor, UIColor.clear.cgColor]
		shade.locations = [0, 0.45]
		art.layer.addSublayer(shade)
		art.layer.addSublayer(fade)
		bigTitle.font = .systemFont(ofSize: 44, weight: .bold)
		bigTitle.textColor = .white
		bigTitle.numberOfLines = 2
		bigTitle.layer.shadowColor = UIColor.black.cgColor
		bigTitle.layer.shadowOpacity = 0.3
		bigTitle.layer.shadowRadius = 6
		bigTitle.layer.shadowOffset = .zero
		titleLabel.font = .systemFont(ofSize: 22, weight: .bold)
		titleLabel.textAlignment = .center
		summaryLabel.font = .preferredFont(forTextStyle: .body)
		summaryLabel.textColor = .secondaryLabel
		summaryLabel.textAlignment = .center
		let stack = UIStackView(arrangedSubviews: [titleLabel, summaryLabel, notice])
		stack.axis = .vertical
		stack.alignment = .fill
		stack.spacing = 2
		stack.setCustomSpacing(12, after: summaryLabel)
		for view in [art, bigTitle, stack] as [UIView] {
			view.translatesAutoresizingMaskIntoConstraints = false
			addSubview(view)
		}
		artHeight = art.heightAnchor.constraint(equalToConstant: Self.artHeight)
		NSLayoutConstraint.activate([
			art.topAnchor.constraint(equalTo: topAnchor),
			art.leadingAnchor.constraint(equalTo: leadingAnchor),
			art.trailingAnchor.constraint(equalTo: trailingAnchor),
			artHeight,
			bigTitle.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 24),
			bigTitle.trailingAnchor.constraint(lessThanOrEqualTo: trailingAnchor, constant: -24),
			bigTitle.bottomAnchor.constraint(equalTo: art.bottomAnchor, constant: -Self.artHeight * 0.42),
			stack.topAnchor.constraint(equalTo: art.bottomAnchor),
			stack.leadingAnchor.constraint(equalTo: layoutMarginsGuide.leadingAnchor),
			stack.trailingAnchor.constraint(equalTo: layoutMarginsGuide.trailingAnchor),
			stack.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -8),
		])
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func layoutSubviews() {
		super.layoutSubviews()
		CATransaction.begin()
		CATransaction.setDisableActions(true)
		shade.frame = art.bounds
		fade.frame = art.bounds
		CATransaction.commit()
	}

	override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
		super.traitCollectionDidChange(previousTraitCollection)
		updateFade()
	}

	private func updateFade() {
		let page = UIColor.systemBackground.resolvedColor(with: traitCollection)
		fade.colors = [page.withAlphaComponent(0).cgColor, page.cgColor]
		fade.locations = [0.55, 1]
	}

	/// [topInset] 状态栏那一截 (图铺到屏顶)
	func configure(_ content: SubscriptionListContent, topInset: CGFloat, host: SubscriptionListHost?) {
		artHeight.constant = topInset + Self.artHeight
		bigTitle.text = content.title
		titleLabel.text = content.title
		summaryLabel.text = content.summary
		notice.isHidden = content.notificationsOff == nil
		if let off = content.notificationsOff {
			notice.configure(off) { host?.openNotificationSettings() }
		}
		updateFade()
		let covers = Array(content.covers.prefix(4))
		guard covers != coversKey else { return }
		coversKey = covers
		loadCollage(covers, host: host)
	}

	/// 几张封面拼成两行两列 (不够四张的照着重复), 糊开铺上: 每到一张重拼一次 (取不到的那张不等, 取图那边取不到时不回)
	private func loadCollage(_ urls: [String], host: SubscriptionListHost?) {
		guard !urls.isEmpty, let host else {
			art.image = nil
			return
		}
		var images = [UIImage?](repeating: nil, count: urls.count)
		for (index, url) in urls.enumerated() {
			host.loadImage(url) { [weak self] image in
				guard let self, self.coversKey == urls, let image else { return }
				images[index] = image
				let loaded = images.compactMap { $0 }
				self.collageGeneration += 1
				let generation = self.collageGeneration
				// 几张差不多同时到: 等一下, 只拼最后那次
				DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
					guard self.collageGeneration == generation else { return }
					DispatchQueue.global(qos: .userInitiated).async {
						let collage = Self.collage(loaded)
						DispatchQueue.main.async {
							// 只放最后一次拼的 (后到的图拼得更全)
							guard self.coversKey == urls, self.collageGeneration == generation else { return }
							let first = self.art.image == nil
							UIView.transition(with: self.art, duration: first ? 0.25 : 0.15, options: .transitionCrossDissolve) { self.art.image = collage }
						}
					}
				}
			}
		}
	}

	private var collageGeneration = 0

	private static func collage(_ images: [UIImage]) -> UIImage? {
		// 先画小再糊 (糊开以后细节本来就没了), 糊得快
		let side: CGFloat = 80
		let format = UIGraphicsImageRendererFormat()
		format.scale = 1
		let grid = UIGraphicsImageRenderer(size: CGSize(width: side * 2, height: side * 2), format: format).image { context in
			for index in 0..<4 {
				let image = images[index % images.count]
				let cell = CGRect(x: CGFloat(index % 2) * side, y: CGFloat(index / 2) * side, width: side, height: side)
				let scale = max(side / image.size.width, side / image.size.height)
				let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
				context.cgContext.saveGState()
				UIBezierPath(rect: cell).addClip()
				image.draw(in: CGRect(x: cell.midX - size.width / 2, y: cell.minY - (size.height - side) * 0.2, width: size.width, height: size.height))
				context.cgContext.restoreGState()
			}
		}
		guard let input = CIImage(image: grid), let blur = CIFilter(name: "CIGaussianBlur") else { return grid }
		blur.setValue(input.clampedToExtent(), forKey: kCIInputImageKey)
		blur.setValue(14, forKey: kCIInputRadiusKey)
		guard let output = blur.outputImage?.cropped(to: input.extent),
			let cg = CIContext().createCGImage(output, from: input.extent) else { return grid }
		return UIImage(cgImage: cg)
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

/// 「全部订阅」(iPhone、iPad), 照 Apple Music 的播放列表那一页, 用系统的列表 (UICollectionView 的 list):
/// - 页头见 [SubscriptionListHeader] (铺到屏顶, 顶上一行的按钮浮在上面); 往上滚过那块图后顶上垫一层渐隐的模糊, 标题滚走后报给外壳换小标题;
/// - 分「连载中 / 已完结」两组, 一行见 [SubscriptionListCell]: 点了打开, 左滑「取消订阅」, 长按出预览与菜单 (同长按卡片, 能拖出去),
///   「⋯」点了弹同一份菜单; 最后一段说明怎么添加; 下拉刷新;
/// - 多选 ([setEditing], 外壳顶上的「选择」): 左边出系统的选择圆圈, 选了几部报给外壳 ([SubscriptionListHost.selectionChanged]);
///   [toggleSelectAll] 全选 / 全不选, [unsubscribeSelected] 先问一句再一起取消。
/// 内容由外壳整份推过来 ([apply]), 这一页只管画与手势; 要做的事都交给 [host]。
@available(iOS 15.0, *)
final class SubscriptionListViewController: UIViewController, UICollectionViewDelegate, UICollectionViewDragDelegate {
	weak var host: SubscriptionListHost?
	private let strings: SubscriptionListStrings
	private var content: SubscriptionListContent?
	private var rows: [Int: SubscriptionListRow] = [:]

	private var collectionView: UICollectionView!
	private var dataSource: UICollectionViewDiffableDataSource<String, Int>!
	private let edgeBlur = SubscriptionListEdgeBlur()
	private let emptyView = SubscriptionListEmpty()
	private weak var header: SubscriptionListHeader?
	/// 状态栏那一截 (按窗口算: 外面套着导航栏时也只算状态栏, 页头铺到屏顶)
	private var topInset: CGFloat { view.window?.safeAreaInsets.top ?? view.safeAreaInsets.top }

	/// 底下要让开的高 (外壳给: 手机上是底栏连同常驻条); 没给时让开安全区
	private var bottomInset: CGFloat = 0

	init(strings: SubscriptionListStrings, host: SubscriptionListHost?) {
		self.strings = strings
		self.host = host
		super.init(nibName: nil, bundle: nil)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground
		collectionView = UICollectionView(frame: view.bounds, collectionViewLayout: makeLayout())
		collectionView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		collectionView.backgroundColor = .systemBackground
		// 页头铺到屏顶
		collectionView.contentInsetAdjustmentBehavior = .never
		collectionView.allowsMultipleSelectionDuringEditing = true
		collectionView.delegate = self
		collectionView.dragDelegate = self
		// iPhone 上列表默认不让拖
		collectionView.dragInteractionEnabled = true
		if #available(iOS 26.0, *) {
			// 顶上的模糊自己画 (图滚过以后才出来), 不要系统那一道
			collectionView.topEdgeEffect.isHidden = true
		}
		let refresh = UIRefreshControl()
		refresh.addAction(UIAction { [weak self, weak refresh] _ in
			self?.host?.refresh { refresh?.endRefreshing() }
		}, for: .valueChanged)
		collectionView.refreshControl = refresh
		view.addSubview(collectionView)
		edgeBlur.alpha = 0
		edgeBlur.isUserInteractionEnabled = false
		view.addSubview(edgeBlur)
		emptyView.isHidden = true
		collectionView.backgroundView = emptyView
		makeDataSource()
		if let content { apply(content) }
	}

	override func viewDidLayoutSubviews() {
		super.viewDidLayoutSubviews()
		// 顶上的模糊盖住状态栏与顶上一行 (那一行 44 高, 上下各 6), 往下再伸一截淡掉
		edgeBlur.frame = CGRect(x: 0, y: 0, width: view.bounds.width, height: topInset + 56 + 16)
		edgeBlur.titleTop = topInset
		var insets = collectionView.contentInset
		insets.bottom = max(view.safeAreaInsets.bottom, bottomInset) + 24
		collectionView.contentInset = insets
		collectionView.verticalScrollIndicatorInsets = UIEdgeInsets(top: topInset, left: 0, bottom: view.safeAreaInsets.bottom, right: 0)
	}

	override func viewSafeAreaInsetsDidChange() {
		super.viewSafeAreaInsetsDidChange()
		// 页头的图高跟着状态栏那一截
		collectionView?.collectionViewLayout.invalidateLayout()
	}

	// MARK: 内容


	/// 底下要让开 [points] 高 (手机上是底栏连同常驻条, 末行才滚得出来)
	func setBottomInset(_ points: CGFloat) {
		bottomInset = points
		view.setNeedsLayout()
	}
	/// 外壳推来的新样子 (整份): 列表按差异更新, 页头重画
	func apply(_ content: SubscriptionListContent) {
		self.content = content
		guard isViewLoaded else { return }
		rows = Dictionary(content.sections.flatMap { $0.rows }.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
		var snapshot = NSDiffableDataSourceSnapshot<String, Int>()
		for section in content.sections where !section.rows.isEmpty {
			snapshot.appendSections([section.key])
			snapshot.appendItems(section.rows.map(\.id), toSection: section.key)
		}
		// 行的内容变了 (下一集、未看数) 也重画
		snapshot.reconfigureItems(snapshot.itemIdentifiers)
		dataSource.apply(snapshot, animatingDifferences: collectionView.window != nil)
		header?.configure(content, topInset: topInset, host: host)
		emptyView.configure(title: content.emptyTitle, body: content.footer)
		emptyView.isHidden = !content.isEmpty
		// 取消订阅了的从所选里拿掉
		reportSelection()
	}

	private func makeLayout() -> UICollectionViewLayout {
		var list = UICollectionLayoutListConfiguration(appearance: .plain)
		list.headerMode = .supplementary
		list.showsSeparators = true
		list.backgroundColor = .systemBackground
		list.trailingSwipeActionsConfigurationProvider = { [weak self] indexPath in
			guard let self, let id = self.dataSource.itemIdentifier(for: indexPath) else { return nil }
			let action = UIContextualAction(style: .destructive, title: self.strings.unsubscribe) { [weak self] _, _, done in
				self?.host?.unsubscribe([id])
				done(true)
			}
			action.image = UIImage(systemName: "bell.slash")
			return UISwipeActionsConfiguration(actions: [action])
		}
		let layout = UICollectionViewCompositionalLayout { [weak self] _, environment in
			let section = NSCollectionLayoutSection.list(using: list, layoutEnvironment: environment)
			// iPad 上内容限宽居中 (同 Compose 那版的 640)
			let width = environment.container.effectiveContentSize.width
			let side = max(0, (width - 640) / 2)
			section.contentInsets.leading += side
			section.contentInsets.trailing += side
			_ = self
			return section
		}
		let config = UICollectionViewCompositionalLayoutConfiguration()
		let header = NSCollectionLayoutBoundarySupplementaryItem(
			layoutSize: NSCollectionLayoutSize(widthDimension: .fractionalWidth(1), heightDimension: .estimated(420)),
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
			config.textProperties.font = .systemFont(ofSize: 20, weight: .bold)
			config.textProperties.color = .label
			view.contentConfiguration = config
		}
		let pageHeader = UICollectionView.SupplementaryRegistration<SubscriptionListHeader>(elementKind: SubscriptionListHeader.kind) {
			[weak self] view, _, _ in
			guard let self else { return }
			self.header = view
			if let content = self.content { view.configure(content, topInset: self.topInset, host: self.host) }
		}
		let pageFooter = UICollectionView.SupplementaryRegistration<SubscriptionListFooter>(elementKind: SubscriptionListFooter.kind) { [weak self] view, _, _ in
			view.configure(self?.content.flatMap { $0.isEmpty ? nil : $0.footer } ?? "")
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
		reportSelection()
	}

	/// 全选; 已经全选上了就全不选
	func toggleSelectAll() {
		guard isEditing else { return }
		let all = dataSource.snapshot().itemIdentifiers.compactMap { dataSource.indexPath(for: $0) }
		let selected = collectionView.indexPathsForSelectedItems ?? []
		if selected.count == all.count {
			selected.forEach { collectionView.deselectItem(at: $0, animated: true) }
		} else {
			all.forEach { collectionView.selectItem(at: $0, animated: true, scrollPosition: []) }
		}
		reportSelection()
	}

	/// 取消订阅所选的几部: 先问一句 (从底下升起的那种, 同系统删东西), 确定才取消并退出多选
	func unsubscribeSelected() {
		let ids = selectedIDs()
		guard !ids.isEmpty else { return }
		let title = ids.count == 1 ? strings.confirmOne(rows[ids[0]]?.title ?? "") : strings.confirmMany(ids.count)
		let sheet = UIAlertController(title: title, message: strings.confirmBody, preferredStyle: .actionSheet)
		sheet.addAction(UIAlertAction(title: strings.unsubscribe, style: .destructive) { [weak self] _ in
			self?.host?.unsubscribe(ids)
			self?.setEditing(false, animated: true)
		})
		sheet.addAction(UIAlertAction(title: strings.cancel, style: .cancel))
		if let popover = sheet.popoverPresentationController {
			popover.sourceView = view
			popover.sourceRect = CGRect(x: view.bounds.maxX - 44, y: topInset, width: 1, height: 44)
		}
		present(sheet, animated: true)
	}

	/// 原型截图用: 选上第一部
	func selectFirstForDemo() {
		guard let first = dataSource.snapshot().itemIdentifiers.first, let indexPath = dataSource.indexPath(for: first) else { return }
		collectionView.selectItem(at: indexPath, animated: false, scrollPosition: [])
		reportSelection()
	}

	private func selectedIDs() -> [Int] {
		(collectionView.indexPathsForSelectedItems ?? []).compactMap { dataSource.itemIdentifier(for: $0) }
	}

	private func reportSelection() {
		guard isViewLoaded else { return }
		host?.selectionChanged(editing: isEditing, selected: selectedIDs().count, total: dataSource.snapshot().numberOfItems)
		updateTopEdge()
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
		if isEditing { return reportSelection() }
		collectionView.deselectItem(at: indexPath, animated: true)
		if let id = dataSource.itemIdentifier(for: indexPath) { host?.open(id) }
	}

	func collectionView(_ collectionView: UICollectionView, didDeselectItemAt indexPath: IndexPath) {
		if isEditing { reportSelection() }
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

	func scrollViewDidScroll(_ scrollView: UIScrollView) {
		updateTopEdge()
	}

	/// 顶上一行压到页头那块图的下沿时模糊开始出来, 再滚 24 全出来; 图下面那行标题滚进顶上一行后面时, 中间写上小标题。
	/// 多选时模糊垫满, 中间一直写「已选择 N 部」。
	private func updateTopEdge() {
		guard let collectionView else { return }
		if isEditing {
			edgeBlur.alpha = 1
			edgeBlur.setTitle(strings.selected(selectedIDs().count), shown: true)
			return
		}
		let barBottom = topInset + 56
		let scrolled = collectionView.contentOffset.y
		let artBottom = header?.artBottom ?? 0
		edgeBlur.alpha = min(1, max(0, (scrolled - (artBottom - barBottom - 24)) / 24))
		edgeBlur.setTitle(content?.title ?? "", shown: scrolled > artBottom + 28 - barBottom)
	}

	// MARK: UICollectionViewDragDelegate

	func collectionView(_ collectionView: UICollectionView, itemsForBeginning session: any UIDragSession, at indexPath: IndexPath) -> [UIDragItem] {
		guard !isEditing, let id = dataSource.itemIdentifier(for: indexPath), let row = rows[id], let provider = host?.dragItem(for: row) else { return [] }
		return [UIDragItem(itemProvider: provider)]
	}
}

/// 顶上那层渐隐的模糊 (同追番页顶上): 系统的材质, 往下用渐变遮罩淡掉; 中间一行小标题 (顶上一行按钮的高度上), 淡入淡出
@available(iOS 15.0, *)
private final class SubscriptionListEdgeBlur: UIView {
	private let blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
	private let fadeMask = CAGradientLayer()
	private let title = UILabel()
	/// 小标题那一行的上下: 状态栏下面 6、高 44 (同顶上一行的按钮)
	var titleTop: CGFloat = 0

	override init(frame: CGRect) {
		super.init(frame: frame)
		addSubview(blur)
		title.font = .systemFont(ofSize: 17, weight: .semibold)
		title.textAlignment = .center
		title.alpha = 0
		addSubview(title)
		fadeMask.colors = [UIColor.black.cgColor, UIColor.black.cgColor, UIColor.clear.cgColor]
		fadeMask.locations = [0, 0.7, 1]
		blur.layer.mask = fadeMask
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func layoutSubviews() {
		super.layoutSubviews()
		blur.frame = bounds
		fadeMask.frame = bounds
		// 左右让开顶上一行两头的按钮
		title.frame = CGRect(x: 110, y: titleTop + 6, width: max(0, bounds.width - 220), height: 44)
	}

	func setTitle(_ text: String, shown: Bool) {
		if title.text != text { title.text = text }
		let alpha: CGFloat = shown ? 1 : 0
		guard title.alpha != alpha else { return }
		UIView.animate(withDuration: 0.2) { self.title.alpha = alpha }
	}
}

/// 列表最后那段说明 (怎么添加)
@available(iOS 15.0, *)
final class SubscriptionListFooter: UICollectionReusableView {
	static let kind = "subscription-list-footer"
	private let label = UILabel()

	override init(frame: CGRect) {
		super.init(frame: frame)
		label.font = .preferredFont(forTextStyle: .footnote)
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

/// 一部都没订时列表背后的那几行字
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

	var controller: Any { page }

	init(strings: PlatformSubscriptionListStrings, listener: PlatformSubscriptionListListener) {
		self.listener = listener
		// Kotlin 给的字里番名 / 部数的位置写着 {}
		let fill: (String, String) -> String = { template, value in template.replacingOccurrences(of: "{}", with: value) }
		page = SubscriptionListViewController(
			strings: SubscriptionListStrings(
				unsubscribe: strings.unsubscribe,
				more: strings.more,
				confirmOne: { fill(strings.confirmOne, $0) },
				confirmMany: { fill(strings.confirmMany, String($0)) },
				confirmBody: strings.confirmBody,
				cancel: strings.cancel,
				selected: { fill(strings.selected, String($0)) }
			),
			host: nil
		)
		super.init()
		page.host = self
	}

	// MARK: PlatformSubscriptionListPage

	func setContent(content: PlatformSubscriptionListContent) {
		page.apply(SubscriptionListContent(
			title: content.title,
			summary: content.summary,
			covers: content.covers,
			sections: content.sections.map { section in
				SubscriptionListSection(key: section.key, title: section.title, rows: section.rows.map { row in
					SubscriptionListRow(
						id: Int(row.subjectId), title: row.title, detail: row.detail, unwatched: row.unwatched,
						coverURL: row.coverUrl, obscured: row.obscured, menuKey: row.menuKey
					)
				})
			},
			footer: content.footer,
			emptyTitle: content.emptyTitle,
			notificationsOff: content.notificationsOff.map { SubscriptionListNotice(title: $0.title, body: $0.body, button: $0.button) }
		))
	}

	func setBottomInset(points: Double) {
		page.setBottomInset(CGFloat(points))
	}

	func setEditing(editing: Bool) {
		page.setEditing(editing, animated: true)
	}

	func toggleSelectAll() {
		page.toggleSelectAll()
	}

	func unsubscribeSelected() {
		page.unsubscribeSelected()
	}

	// MARK: SubscriptionListHost

	func open(_ id: Int) {
		listener.onOpen(subjectId: Int32(id))
	}

	func unsubscribe(_ ids: [Int]) {
		listener.onUnsubscribe(subjectIds: ids.map { KotlinInt(value: Int32($0)) })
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

	func dragItem(for row: SubscriptionListRow) -> NSItemProvider? {
		PhoneCardMenuPresenter.main?.dragProvider(forKey: row.menuKey)
	}

	func loadImage(_ url: String, completion: @escaping (UIImage?) -> Void) {
		PhoneImages.load(url) { completion($0) }
	}

	func openNotificationSettings() {
		listener.onOpenNotificationSettings()
	}

	func selectionChanged(editing: Bool, selected: Int, total: Int) {
		listener.onSelectionChanged(editing: editing, selected: Int32(selected), total: Int32(total))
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

	func dragProvider(forKey key: String) -> NSItemProvider? {
		guard let card = source?.cardOf(key: key), let url = URL(string: card.shareUrl) else { return nil }
		return NSItemProvider(object: url as NSURL)
	}
}
