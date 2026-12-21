import UIKit

/// 「全部订阅」(iPhone、iPad), 照 Apple Music 的播放列表那一页, 用系统的列表 (UICollectionView 的 list):
/// - 页头见 [SubscriptionListHeader] (铺到屏顶, 顶上一行的按钮浮在上面); 往上滚过那块图后顶上垫一层渐隐的模糊, 标题滚走后报给外壳换小标题;
/// - 分「连载中 / 已完结」两组, 一行见 [SubscriptionListCell]: 点了打开, 左滑「取消订阅」, 长按出预览与菜单 (同长按卡片, 能拖出去),
///   「⋯」点了弹同一份菜单; 最后一段说明怎么添加; 下拉刷新;
/// - 多选 ([setEditing], 外壳顶上的「选择」): 左边出系统的选择圆圈, 选了几部报给外壳 ([SubscriptionListHost.selectionChanged]);
///   [toggleSelectAll] 全选 / 全不选, [unsubscribeSelected] 先问一句再一起取消。
/// 内容由外壳整份推过来 ([apply]), 这一页只管画与手势; 要做的事都交给 [host]。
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
