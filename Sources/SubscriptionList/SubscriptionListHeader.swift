import UIKit

/// 页头 (照 Apple Music 播放列表那一页): 顶上一块图 (订着的前几部封面拼成两行两列, 糊开; 顶上略暗、往下淡进页面底色) 压着大字标题,
/// 铺到屏顶 (顶上一行的按钮浮在图上); 图下面居中标题与「N 部 · M 集未看」; 通知关着时再挂一条「通知已关闭」(点按钮去系统设置)。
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
