import UIKit

/// 常驻条里的内容 (系统给套上玻璃): 左边一张方图, 中间番名与「第 N 集 · 状态」, 右边播放 / 暂停。点别处 = 开动作面板。
final class NowPlayingAccessoryView: UIView {
    var onTap: (() -> Void)?
    var onPlayPause: (() -> Void)?
    var onLongPress: (() -> Void)?

    private let art = UIImageView()
    private let titleLabel = UILabel()
    private let subtitleLabel = UILabel()
    private let button = UIButton(type: .system)

    override init(frame: CGRect) {
        super.init(frame: frame)
        art.image = Self.gradientImage()
        art.layer.cornerRadius = 6
        art.layer.cornerCurve = .continuous
        art.clipsToBounds = true
        art.translatesAutoresizingMaskIntoConstraints = false

        titleLabel.font = .systemFont(ofSize: 15, weight: .semibold)
        titleLabel.textColor = .label
        subtitleLabel.font = .systemFont(ofSize: 13)
        subtitleLabel.textColor = .secondaryLabel

        let texts = UIStackView(arrangedSubviews: [titleLabel, subtitleLabel])
        texts.axis = .vertical
        texts.spacing = 0

        button.tintColor = .label
        button.setImage(UIImage(systemName: "play.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 20, weight: .medium)), for: .normal)
        button.addAction(UIAction { [weak self] _ in self?.onPlayPause?() }, for: .touchUpInside)
        button.translatesAutoresizingMaskIntoConstraints = false

        let row = UIStackView(arrangedSubviews: [art, texts, button])
        row.axis = .horizontal
        row.alignment = .center
        row.spacing = 10
        row.translatesAutoresizingMaskIntoConstraints = false
        addSubview(row)
        NSLayoutConstraint.activate([
            art.widthAnchor.constraint(equalToConstant: 32),
            art.heightAnchor.constraint(equalToConstant: 32),
            button.widthAnchor.constraint(equalToConstant: 40),
            button.heightAnchor.constraint(equalToConstant: 40),
            row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 8),
            row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -8),
            row.topAnchor.constraint(equalTo: topAnchor),
            row.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])
        // 按住开动作面板 (震一下); 点按要等按住落空才算
        let long = UILongPressGestureRecognizer(target: self, action: #selector(longPressed(_:)))
        long.minimumPressDuration = 0.4
        addGestureRecognizer(long)
        let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
        tap.require(toFail: long)
        addGestureRecognizer(tap)
    }

    required init?(coder: NSCoder) { fatalError() }

    @objc private func tapped() { onTap?() }

    @objc private func longPressed(_ recognizer: UILongPressGestureRecognizer) {
        guard recognizer.state == .began else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        onLongPress?()
    }

    /// 试验用: 有值时副标题写它 (滚动视图滚到哪), 盖过 Compose 给的那句。
    private var debugText: String?
    private var subtitleText = ""

    func setDebug(_ text: String?) {
        debugText = text
        subtitleLabel.text = text ?? subtitleText
    }

    func update(title: String, subtitle: String, playing: Bool) {
        titleLabel.text = title
        subtitleText = subtitle
        subtitleLabel.text = debugText ?? subtitle
        let symbol = playing ? "pause.fill" : "play.fill"
        button.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 20, weight: .medium)), for: .normal)
    }

    private static func gradientImage() -> UIImage {
        let size = CGSize(width: 64, height: 64)
        return UIGraphicsImageRenderer(size: size).image { context in
            let colors = [UIColor.systemPink.cgColor, UIColor.systemOrange.cgColor] as CFArray
            let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1])!
            context.cgContext.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: size.width, y: size.height), options: [])
        }
    }
}
