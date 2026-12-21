import UIKit

/// 原型里「全部订阅」的外壳 (正式 app 里是 Kotlin 那边): 假的订阅数据, 顶上一行 (系统导航栏的按钮) 随多选换, 菜单与预览是假的,
/// 点了什么在底部弹一句提示。
final class DemoListContainer: UIViewController, SubscriptionListHost {
	private var subscriptions = DemoData.subscriptions
	private lazy var list = SubscriptionListViewController(strings: DemoData.strings, host: self)
	private var editingNow = false
	private var selectedCount = 0
	private var total = 0
	/// 截图用: 一打开就进多选并选上第一部
	var startEditing = false

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground
		navigationItem.largeTitleDisplayMode = .never
		addChild(list)
		list.view.frame = view.bounds
		list.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		view.addSubview(list.view)
		list.didMove(toParent: self)
		push()
		updateBar()
		if startEditing {
			DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
				self?.list.setEditing(true, animated: false)
				self?.list.selectFirstForDemo()
			}
		}
	}

	override func viewWillAppear(_ animated: Bool) {
		super.viewWillAppear(animated)
		// 顶上一行不垫底色 (页头的图铺到屏顶, 模糊由页面自己画)
		let appearance = UINavigationBarAppearance()
		appearance.configureWithTransparentBackground()
		navigationItem.standardAppearance = appearance
		navigationItem.scrollEdgeAppearance = appearance
	}

	private func push() {
		list.apply(DemoData.content(subscriptions, notificationsOff: false))
	}

	/// 顶上一行: 平常右边「选择」; 多选时左边退出、中间「已选择 N 部」、右边全选与取消订阅
	private func updateBar() {
		if editingNow {
			navigationItem.hidesBackButton = true
			navigationItem.leftBarButtonItem = UIBarButtonItem(systemItem: .close, primaryAction: UIAction { [weak self] _ in
				self?.list.setEditing(false, animated: true)
			})
			let all = UIBarButtonItem(
				image: UIImage(systemName: selectedCount == total && total > 0 ? "circle.dashed" : "checkmark.circle.fill"),
				primaryAction: UIAction { [weak self] _ in self?.list.toggleSelectAll() }
			)
			let unsubscribe = UIBarButtonItem(image: UIImage(systemName: "bell.slash"), primaryAction: UIAction { [weak self] _ in
				self?.list.unsubscribeSelected()
			})
			unsubscribe.isEnabled = selectedCount > 0
			navigationItem.rightBarButtonItems = [unsubscribe, all]
		} else {
			navigationItem.hidesBackButton = false
			navigationItem.leftBarButtonItem = nil
			let select = UIBarButtonItem(image: UIImage(systemName: "checkmark.circle"), primaryAction: UIAction { [weak self] _ in
				self?.list.setEditing(true, animated: true)
			})
			select.isEnabled = !subscriptions.isEmpty
			navigationItem.rightBarButtonItems = [select]
		}
	}

	// MARK: SubscriptionListHost

	func open(_ id: Int) {
		toast("打开详情: \(DemoData.title(of: id))")
	}

	func unsubscribe(_ ids: [Int]) {
		subscriptions.removeAll { ids.contains($0.id) }
		push()
		toast("已取消订阅")
	}

	func refresh(done: @escaping () -> Void) {
		DispatchQueue.main.asyncAfter(deadline: .now() + 1) { done() }
	}

	func menu(for row: SubscriptionListRow) -> UIMenu {
		DemoData.menu(for: row) { [weak self] text in self?.toast(text) }
	}

	func preview(for row: SubscriptionListRow) -> UIViewController? {
		DemoPreviewController(row: row)
	}

	func dragItem(for row: SubscriptionListRow) -> NSItemProvider? {
		NSItemProvider(object: URL(string: "https://bgm.tv/subject/\(row.id)")! as NSURL)
	}

	func loadImage(_ url: String, completion: @escaping (UIImage?) -> Void) {
		DemoData.cover(url, completion: completion)
	}

	func openNotificationSettings() {
		toast("去系统设置")
	}


	func selectionChanged(editing: Bool, selected: Int, total: Int) {
		editingNow = editing
		selectedCount = selected
		self.total = total
		updateBar()
	}

	private func toast(_ text: String) {
		let label = PaddingLabel()
		label.text = text
		label.font = .preferredFont(forTextStyle: .subheadline)
		label.textColor = .label
		label.backgroundColor = .secondarySystemBackground
		label.layer.cornerRadius = 16
		label.layer.cornerCurve = .continuous
		label.clipsToBounds = true
		label.alpha = 0
		label.translatesAutoresizingMaskIntoConstraints = false
		view.addSubview(label)
		NSLayoutConstraint.activate([
			label.centerXAnchor.constraint(equalTo: view.centerXAnchor),
			label.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -16),
		])
		UIView.animate(withDuration: 0.2) { label.alpha = 1 } completion: { _ in
			UIView.animate(withDuration: 0.3, delay: 1.5) { label.alpha = 0 } completion: { _ in label.removeFromSuperview() }
		}
	}
}

private final class PaddingLabel: UILabel {
	override func drawText(in rect: CGRect) { super.drawText(in: rect.insetBy(dx: 14, dy: 8)) }
	override var intrinsicContentSize: CGSize {
		let size = super.intrinsicContentSize
		return CGSize(width: size.width + 28, height: size.height + 16)
	}
}

/// 长按抬起来的那张预览 (代替正式 app 的 PhoneCardPreviewController): 左边封面, 右边番名与第二行
final class DemoPreviewController: UIViewController {
	private let row: SubscriptionListRow

	init(row: SubscriptionListRow) {
		self.row = row
		super.init(nibName: nil, bundle: nil)
	}

	required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .secondarySystemBackground
		let cover = UIImageView()
		cover.contentMode = .scaleAspectFill
		cover.clipsToBounds = true
		cover.layer.cornerRadius = 10
		DemoData.cover(row.coverURL) { cover.image = $0 }
		let title = UILabel()
		title.text = row.title
		title.font = .preferredFont(forTextStyle: .headline)
		title.numberOfLines = 2
		let detail = UILabel()
		detail.text = row.detail
		detail.font = .preferredFont(forTextStyle: .subheadline)
		detail.textColor = .secondaryLabel
		let text = UIStackView(arrangedSubviews: [title, detail])
		text.axis = .vertical
		text.spacing = 4
		let stack = UIStackView(arrangedSubviews: [cover, text])
		stack.spacing = 14
		stack.alignment = .center
		stack.translatesAutoresizingMaskIntoConstraints = false
		view.addSubview(stack)
		NSLayoutConstraint.activate([
			cover.widthAnchor.constraint(equalToConstant: 110),
			cover.heightAnchor.constraint(equalToConstant: 156),
			stack.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 14),
			stack.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -14),
			stack.topAnchor.constraint(equalTo: view.topAnchor, constant: 14),
			stack.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -14),
		])
		preferredContentSize = CGSize(width: 340, height: 184)
	}
}
