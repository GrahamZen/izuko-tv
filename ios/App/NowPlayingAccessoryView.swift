import UIKit

/// 常驻条里的内容 (系统给套上玻璃): 左边一张方图, 中间番名与「第 N 集 · 状态」, 右边投屏开关 (绑定过电视才有, 收起时藏) 与播放 / 暂停。点别处 = 开动作面板。
final class NowPlayingAccessoryView: UIView {
    var onTap: (() -> Void)?
    var onPlayPause: (() -> Void)?
    var onLongPress: (() -> Void)?
    var onCast: (() -> Void)?

    private let art = UIImageView()
    private let titleLabel = UILabel()
    private let subtitleLabel = UILabel()
    private let button = UIButton(type: .system)
    private let castButton = UIButton(type: .system)
    /// 绑定过电视 (投屏键才显示)。
    private var castAvailable = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        art.image = Self.gradientImage()
        art.layer.cornerRadius = 6
        art.layer.cornerCurve = .continuous
        art.clipsToBounds = true
        art.translatesAutoresizingMaskIntoConstraints = false

        // 尺寸照 Apple Music 的常驻条 (展开、收起两态一样): 左边空 16、图 30、图与字空 8、两行都是 13 (标题半粗、副标题常规, 同一个颜色),
        // 右边按钮 44 宽、离边 8 (按钮中心离边 30), 播放字形 14
        titleLabel.font = .systemFont(ofSize: 13, weight: .semibold)
        titleLabel.textColor = .label
        subtitleLabel.font = .systemFont(ofSize: 13)
        subtitleLabel.textColor = .label

        let texts = UIStackView(arrangedSubviews: [titleLabel, subtitleLabel])
        texts.axis = .vertical
        texts.spacing = 0

        button.tintColor = .label
        button.setImage(UIImage(systemName: "play.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 14, weight: .medium)), for: .normal)
        button.addAction(UIAction { [weak self] _ in self?.onPlayPause?() }, for: .touchUpInside)
        button.translatesAutoresizingMaskIntoConstraints = false

        castButton.tintColor = .label
        // 投屏键是开关 (点一下开始投, 再点停止): 切换时轻轻一震
        castButton.addAction(UIAction { [weak self] _ in
            UISelectionFeedbackGenerator().selectionChanged()
            self?.onCast?()
        }, for: .touchUpInside)
        castButton.translatesAutoresizingMaskIntoConstraints = false

        // 两颗键挨着 (各 44 宽, 中心相距 44, 同 Apple Music 的播放与快进); 播放一直在最右, 收起时只留它
        let row = UIStackView(arrangedSubviews: [art, texts, castButton, button])
        row.axis = .horizontal
        row.alignment = .center
        row.spacing = 8
        row.setCustomSpacing(0, after: castButton)
        // 宽度约束让一点 (999): 藏起来时 UIStackView 要把它压成 0 宽, 写死 44 会跟那条冲突
        let castWidth = castButton.widthAnchor.constraint(equalToConstant: 44)
        castWidth.priority = UILayoutPriority(999)
        castWidth.isActive = true
        castButton.heightAnchor.constraint(equalToConstant: 44).isActive = true
        row.translatesAutoresizingMaskIntoConstraints = false
        addSubview(row)
        NSLayoutConstraint.activate([
            art.widthAnchor.constraint(equalToConstant: 30),
            art.heightAnchor.constraint(equalToConstant: 30),
            button.widthAnchor.constraint(equalToConstant: 44),
            button.heightAnchor.constraint(equalToConstant: 44),
            row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 16),
            row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -8),
            row.topAnchor.constraint(equalTo: topAnchor),
            row.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])
        setSystemMenu(false)
        setCast(available: false, casting: false)
        if #available(iOS 26.0, *) {
            registerForTraitChanges([UITraitTabAccessoryEnvironment.self]) { (view: NowPlayingAccessoryView, _: UITraitCollection) in
                view.updateCastVisibility()
            }
        }
    }

    /// 投屏键: [available] = 绑定过电视; [casting] = 正在投 (实心、强调色)。
    func setCast(available: Bool, casting: Bool) {
        castAvailable = available
        castButton.setImage(UIImage(systemName: casting ? "tv.fill" : "tv", withConfiguration: UIImage.SymbolConfiguration(pointSize: 15, weight: .medium)), for: .normal)
        castButton.tintColor = casting ? .tintColor : .label
        updateCastVisibility()
    }

    /// 没绑定电视、或常驻条收起 (缩在标签栏那一行里, 窄) 时藏起投屏键。
    private func updateCastVisibility() {
        var inline = false
        if #available(iOS 26.0, *) { inline = traitCollection.tabAccessoryEnvironment == .inline }
        castButton.isHidden = !castAvailable || inline
    }

    required init?(coder: NSCoder) { fatalError() }

    private var tap: UITapGestureRecognizer?
    private var long: UILongPressGestureRecognizer?

    /// 常驻条上那张图 (系统菜单的预览卡用同一张)。
    var artImage: UIImage? { art.image }

    /// 按住常驻条: [on] = 交给系统菜单 (UIContextMenuInteraction 由外面挂, 这里不再认按住); 否则自己认按住 (0.4 秒, 震一下) 开动作面板,
    /// 点按要等按住落空才算。两种之间切换时两颗手势都重建 (不留「点按等一颗已拿掉的按住落空」这种依赖)。
    func setSystemMenu(_ on: Bool) {
        if let tap { removeGestureRecognizer(tap) }
        if let long { removeGestureRecognizer(long) }
        let newTap = UITapGestureRecognizer(target: self, action: #selector(tapped))
        if on {
            long = nil
        } else {
            let newLong = UILongPressGestureRecognizer(target: self, action: #selector(longPressed(_:)))
            newLong.minimumPressDuration = 0.4
            addGestureRecognizer(newLong)
            newTap.require(toFail: newLong)
            long = newLong
        }
        addGestureRecognizer(newTap)
        tap = newTap
    }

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
        button.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 14, weight: .medium)), for: .normal)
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
