import UIKit
import application

/// iPhone 与 iPad 上应用里的提示 (Kotlin 的 PlatformToast): 从灵动岛 / 刘海下面滑出的毛玻璃胶囊, 同系统「静音模式」那种, 几秒后自己收回去。
/// 画在 Compose 视图所在窗口的最上面 (iPad 分屏、台前调度时就是 Izuko 那个窗口的顶上): 盖住页面、Compose 的弹窗与系统底栏, 只有胶囊本身接点按, 别处的点按照常落到下面。
/// - 正显示着又来一条: 原地换字 (淡入淡出)、重新计时, 不再滑一次。
/// - 显示多久按字数算 (见 `duration(of:)`): 短的两秒多, 长的最多六秒。
/// - 点了: 带动作的 (onTap 不为空, 末尾一个 ›) 先收起再回调; 不带的只收起。往上一划提前收起。
/// - 读屏开着时把字念出来。
final class PhoneToastHost: NSObject, PlatformToast {
	private weak var composeView: UIView?
	private var pill: PhoneToastPill?
	private var currentTap: PlatformToastTap?
	private var hideWork: DispatchWorkItem?

	/// 挂到 Compose 视图上: 显示时画在它所在的窗口里。
	func attach(composeView: UIView) {
		self.composeView = composeView
	}

	func show(text: String, onTap: PlatformToastTap?) {
		if Thread.isMainThread {
			present(text, onTap)
		} else {
			DispatchQueue.main.async { self.present(text, onTap) }
		}
	}

	private func present(_ text: String, _ onTap: PlatformToastTap?) {
		guard let window = composeView?.window else { return }
		currentTap = onTap
		if let pill, pill.superview === window {
			pill.update(text: text, tappable: onTap != nil, animated: true)
			window.bringSubviewToFront(pill)
		} else {
			let pill = PhoneToastPill()
			pill.onTap = { [weak self] in self?.tapped() }
			pill.onSwipeUp = { [weak self] in self?.hide() }
			pill.update(text: text, tappable: onTap != nil, animated: false)
			pill.install(in: window)
			pill.slideIn()
			self.pill = pill
		}
		UIAccessibility.post(notification: .announcement, argument: text)
		scheduleHide(after: Self.duration(of: text))
	}

	private func tapped() {
		let action = currentTap
		hide()
		action?.onTap()
	}

	private func hide() {
		hideWork?.cancel()
		hideWork = nil
		currentTap = nil
		guard let pill else { return }
		self.pill = nil
		pill.slideOut()
	}

	private func scheduleHide(after seconds: TimeInterval) {
		hideWork?.cancel()
		let work = DispatchWorkItem { [weak self] in self?.hide() }
		hideWork = work
		DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
	}

	/// 显示多久: 读完要的时间, 不短于 2.5 秒、不长于 6 秒。
	static func duration(of text: String) -> TimeInterval {
		min(6, max(2.5, 1.5 + Double(text.count) * 0.08))
	}
}

/// 那个胶囊: iOS 26 起是系统的液态玻璃 (同系统底栏, 按住有系统的反馈), 更早是系统的毛玻璃加一圈很淡的描边与投影; 都跟窗口的深浅色。
/// 中间一到三行字, 能点的末尾一个 ›。
final class PhoneToastPill: UIView {
	var onTap: (() -> Void)?
	var onSwipeUp: (() -> Void)?

	/// 底: 液态玻璃或毛玻璃 (见 init)
	private let blur: UIVisualEffectView
	/// 是液态玻璃: 形状交给系统的胶囊圆角, 不另加描边与投影 (玻璃自己有边缘高光)
	private let usesGlass: Bool
	private let label = UILabel()
	private let chevron = UIImageView(
		image: UIImage(systemName: "chevron.right", withConfiguration: UIImage.SymbolConfiguration(pointSize: 12, weight: .semibold))
	)

	override init(frame: CGRect) {
		if #available(iOS 26.0, *) {
			let glass = UIGlassEffect(style: .regular)
			glass.isInteractive = true
			let view = UIVisualEffectView(effect: glass)
			view.cornerConfiguration = .capsule()
			blur = view
			usesGlass = true
		} else {
			blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
			usesGlass = false
		}
		super.init(frame: frame)
		translatesAutoresizingMaskIntoConstraints = false
		blur.translatesAutoresizingMaskIntoConstraints = false
		if !usesGlass {
			layer.shadowColor = UIColor.black.cgColor
			layer.shadowOpacity = 0.14
			layer.shadowRadius = 18
			layer.shadowOffset = CGSize(width: 0, height: 6)
			blur.clipsToBounds = true
			blur.layer.cornerCurve = .continuous
			blur.layer.borderWidth = 1 / UIScreen.main.scale
			blur.layer.borderColor = UIColor.label.withAlphaComponent(0.08).cgColor
		}
		addSubview(blur)

		// 副标题在默认字号下的 15 点, 跟系统字号设置缩放一次 (preferredFont 取到的已经是缩放过的, 再交给 UIFontMetrics 会放大两次)
		label.font = UIFontMetrics(forTextStyle: .subheadline).scaledFont(for: .systemFont(ofSize: 15, weight: .semibold))
		label.adjustsFontForContentSizeCategory = true
		label.textColor = .label
		label.textAlignment = .center
		label.numberOfLines = 3
		label.setContentCompressionResistancePriority(.required, for: .vertical)
		chevron.tintColor = .secondaryLabel
		chevron.setContentHuggingPriority(.required, for: .horizontal)
		chevron.setContentCompressionResistancePriority(.required, for: .horizontal)

		let row = UIStackView(arrangedSubviews: [label, chevron])
		row.translatesAutoresizingMaskIntoConstraints = false
		row.axis = .horizontal
		row.alignment = .center
		row.spacing = 6
		blur.contentView.addSubview(row)

		NSLayoutConstraint.activate([
			blur.leadingAnchor.constraint(equalTo: leadingAnchor),
			blur.trailingAnchor.constraint(equalTo: trailingAnchor),
			blur.topAnchor.constraint(equalTo: topAnchor),
			blur.bottomAnchor.constraint(equalTo: bottomAnchor),
			row.leadingAnchor.constraint(equalTo: blur.contentView.leadingAnchor, constant: 20),
			row.trailingAnchor.constraint(equalTo: blur.contentView.trailingAnchor, constant: -20),
			row.topAnchor.constraint(equalTo: blur.contentView.topAnchor, constant: 12),
			row.bottomAnchor.constraint(equalTo: blur.contentView.bottomAnchor, constant: -12),
			heightAnchor.constraint(greaterThanOrEqualToConstant: 44),
		])

		addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(handleTap)))
		let swipe = UISwipeGestureRecognizer(target: self, action: #selector(handleSwipe))
		swipe.direction = .up
		addGestureRecognizer(swipe)
		isAccessibilityElement = true
	}

	required init?(coder: NSCoder) {
		fatalError("init(coder:) has not been implemented")
	}

	override func layoutSubviews() {
		super.layoutSubviews()
		guard !usesGlass else { return }
		blur.layer.cornerRadius = bounds.height / 2
		layer.shadowPath = UIBezierPath(roundedRect: bounds, cornerRadius: bounds.height / 2).cgPath
	}

	override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
		super.traitCollectionDidChange(previousTraitCollection)
		// 描边是取出来的颜色, 深浅色换了要重取
		if !usesGlass {
			blur.layer.borderColor = UIColor.label.withAlphaComponent(0.08).cgColor
		}
	}

	func update(text: String, tappable: Bool, animated: Bool) {
		let apply = {
			self.label.text = text
			self.chevron.isHidden = !tappable
		}
		if animated, label.text != text {
			UIView.transition(with: self, duration: 0.2, options: [.transitionCrossDissolve, .allowUserInteraction], animations: apply)
		} else {
			apply()
		}
		accessibilityLabel = text
		accessibilityTraits = tappable ? .button : .staticText
	}

	/// 放进窗口: 水平居中, 顶在安全区下面一点 (灵动岛 / 刘海下面; 横屏没有安全区时离屏顶 12), 左右各留 16、最宽 420。
	func install(in window: UIWindow) {
		window.addSubview(self)
		// 顶在安全区下面 6 点, 但离屏顶至少 12 点 (横屏没有安全区时): 前一条让给后一条, 不打架
		let belowSafeArea = topAnchor.constraint(equalTo: window.safeAreaLayoutGuide.topAnchor, constant: 6)
		belowSafeArea.priority = .defaultHigh
		NSLayoutConstraint.activate([
			centerXAnchor.constraint(equalTo: window.centerXAnchor),
			belowSafeArea,
			topAnchor.constraint(greaterThanOrEqualTo: window.topAnchor, constant: 12),
			widthAnchor.constraint(lessThanOrEqualTo: window.widthAnchor, constant: -32),
			widthAnchor.constraint(lessThanOrEqualToConstant: 420),
		])
		window.layoutIfNeeded()
	}

	/// 从屏幕顶上带一点回弹滑下来。
	func slideIn() {
		alpha = 0
		transform = CGAffineTransform(translationX: 0, y: -(frame.maxY + 20))
		UIView.animate(
			withDuration: 0.55, delay: 0, usingSpringWithDamping: 0.8, initialSpringVelocity: 0,
			options: [.allowUserInteraction, .beginFromCurrentState]
		) {
			self.alpha = 1
			self.transform = .identity
		}
	}

	/// 收回屏幕顶上, 收完从窗口上拿掉。
	func slideOut() {
		isUserInteractionEnabled = false
		UIView.animate(withDuration: 0.3, delay: 0, options: [.curveEaseIn, .beginFromCurrentState]) {
			self.alpha = 0
			self.transform = CGAffineTransform(translationX: 0, y: -(self.frame.maxY + 20))
		} completion: { _ in
			self.removeFromSuperview()
		}
	}

	@objc private func handleTap() {
		onTap?()
	}

	@objc private func handleSwipe() {
		onSwipeUp?()
	}
}
