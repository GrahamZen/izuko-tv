import UIKit

/// 一行 (照 Apple Music 播放列表里的一首): 左边方形封面 (竖版封面取上部, 小圆角、细边), 右边番名与第二行 (没看的集数用主题色写在前面),
/// 最右一颗「⋯」(系统的菜单按钮: 点了弹菜单, 按住滑着选)。编辑 (多选) 时左边出系统的选择圆圈, 「⋯」收起。分隔线从字的左边起。
final class SubscriptionListCell: UICollectionViewListCell {
	static let artSize: CGFloat = 48

	private let art = UIImageView()
	private let artBlur = UIVisualEffectView(effect: UIBlurEffect(style: .systemThinMaterial))
	private let titleLabel = UILabel()
	private let detailLabel = UILabel()
	private let moreButton = UIButton(type: .system)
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
