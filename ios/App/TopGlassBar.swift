import UIKit
import Proto

/// 页面顶上一行系统玻璃按钮 (iOS 26 的液态玻璃, 同底栏糊下面那层 Compose): 左上角返回, 右上角几颗 (从左到右)。
/// 同一组 (TopButton.group 相同、非 0) 挨着的几颗共用一块胶囊玻璃 (UIGlassEffect, 里面是不带底的按钮, 同 iOS 顶栏并成一组的几颗);
/// 带图的 (TopButton.imageUrl, 头像) 画成圆形的图, 取不到时先画图标。
/// 画在原生那层、钉在屏幕上: 换页时不跟着页面滑, 只整行淡入淡出 (同 iOS 的导航栏)。只有按钮接点按, 别处穿下去给 Compose。
@available(iOS 26.0, *)
final class TopGlassBar: UIView {
    var onTap: ((String) -> Void)?

    private let back = TopGlassBar.makeGlassButton(symbol: "chevron.backward")
    private let rightStack = UIStackView()
    private var rightSignature: [String] = []
    private static let images = NSCache<NSString, UIImage>()

    override init(frame: CGRect) {
        super.init(frame: frame)
        back.addAction(UIAction { [weak self] _ in self?.onTap?("back") }, for: .touchUpInside)
        rightStack.axis = .horizontal
        rightStack.spacing = 8
        rightStack.alignment = .center
        for view in [back, rightStack] as [UIView] {
            view.translatesAutoresizingMaskIntoConstraints = false
            addSubview(view)
        }
        NSLayoutConstraint.activate([
            back.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 16),
            back.topAnchor.constraint(equalTo: safeAreaLayoutGuide.topAnchor, constant: 6),
            back.widthAnchor.constraint(equalToConstant: 44),
            back.heightAnchor.constraint(equalToConstant: 44),
            rightStack.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -16),
            rightStack.centerYAnchor.constraint(equalTo: back.centerYAnchor),
        ])
        alpha = 0
    }

    required init?(coder: NSCoder) { fatalError() }

    /// [showBack] 左上角返回; [right] 右上角那几颗。都没有时整行淡出, 有了淡入。
    func set(back showBack: Bool, right: [TopButton]) {
        let signature = right.map { "\($0.key)|\($0.symbol)|\($0.group)|\($0.imageUrl ?? "")" }
        if signature != rightSignature {
            rightSignature = signature
            rightStack.arrangedSubviews.forEach { $0.removeFromSuperview() }
            var index = 0
            while index < right.count {
                let group = right[index].group
                var members = [right[index]]
                index += 1
                while group != 0, index < right.count, right[index].group == group {
                    members.append(right[index])
                    index += 1
                }
                rightStack.addArrangedSubview(members.count > 1 ? makeGroup(members) : makeSingle(members[0]))
            }
        }
        back.isHidden = !showBack
        let visible = showBack || !right.isEmpty
        UIView.animate(withDuration: visible ? 0.3 : 0.2, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction]) {
            self.alpha = visible ? 1 : 0
        }
    }

    /// 只有按钮接点按, 这一行别处穿下去。
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard alpha > 0.01, let hit = super.hitTest(point, with: event) else { return nil }
        var view: UIView? = hit
        while let candidate = view, candidate !== self {
            if candidate is UIButton { return hit }
            view = candidate.superview
        }
        return nil
    }

    /// 单独一颗: 自己一块圆形玻璃 (带图的那颗是圆形的图)
    private func makeSingle(_ item: TopButton) -> UIView {
        let button = TopGlassBar.makeGlassButton(symbol: item.symbol)
        wire(button, item)
        button.widthAnchor.constraint(equalToConstant: 44).isActive = true
        button.heightAnchor.constraint(equalToConstant: 44).isActive = true
        if let url = item.imageUrl { loadImage(url, into: button) }
        return button
    }

    /// 一组: 一块胶囊玻璃, 里面一排不带底的按钮
    private func makeGroup(_ items: [TopButton]) -> UIView {
        let glass = UIVisualEffectView(effect: UIGlassEffect())
        glass.cornerConfiguration = .capsule()
        let stack = UIStackView(arrangedSubviews: items.map { item in
            var config = UIButton.Configuration.plain()
            config.image = UIImage(systemName: item.symbol)
            config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
            config.baseForegroundColor = .label
            let button = UIButton(configuration: config)
            wire(button, item)
            button.widthAnchor.constraint(equalToConstant: 44).isActive = true
            button.heightAnchor.constraint(equalToConstant: 44).isActive = true
            return button
        })
        stack.axis = .horizontal
        stack.translatesAutoresizingMaskIntoConstraints = false
        glass.contentView.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: glass.contentView.leadingAnchor, constant: 2),
            stack.trailingAnchor.constraint(equalTo: glass.contentView.trailingAnchor, constant: -2),
            stack.topAnchor.constraint(equalTo: glass.contentView.topAnchor),
            stack.bottomAnchor.constraint(equalTo: glass.contentView.bottomAnchor),
        ])
        return glass
    }

    private func wire(_ button: UIButton, _ item: TopButton) {
        let key = item.key
        button.addAction(UIAction { [weak self] _ in self?.onTap?(key) }, for: .touchUpInside)
    }

    /// 取网上的图 (同一地址取过就用记着的), 裁成圆的, 填满圆钮 (四周留一圈玻璃)
    private func loadImage(_ url: String, into button: UIButton) {
        let apply: (UIImage) -> Void = { [weak button] image in
            guard let button else { return }
            var config = button.configuration ?? UIButton.Configuration.glass()
            config.image = image.withRenderingMode(.alwaysOriginal)
            config.contentInsets = .zero
            button.configuration = config
        }
        if let cached = TopGlassBar.images.object(forKey: url as NSString) {
            apply(cached)
            return
        }
        guard let address = URL(string: url) else { return }
        URLSession.shared.dataTask(with: address) { data, _, _ in
            guard let data, let image = UIImage(data: data) else { return }
            let round = TopGlassBar.circle(image, diameter: 34)
            DispatchQueue.main.async {
                TopGlassBar.images.setObject(round, forKey: url as NSString)
                apply(round)
            }
        }.resume()
    }

    private static func circle(_ image: UIImage, diameter: CGFloat) -> UIImage {
        let size = CGSize(width: diameter, height: diameter)
        return UIGraphicsImageRenderer(size: size).image { _ in
            UIBezierPath(ovalIn: CGRect(origin: .zero, size: size)).addClip()
            let scale = max(diameter / image.size.width, diameter / image.size.height)
            let drawn = CGSize(width: image.size.width * scale, height: image.size.height * scale)
            image.draw(in: CGRect(x: (diameter - drawn.width) / 2, y: (diameter - drawn.height) / 2, width: drawn.width, height: drawn.height))
        }
    }

    private static func makeGlassButton(symbol: String) -> UIButton {
        var config = UIButton.Configuration.glass()
        config.image = UIImage(systemName: symbol)
        config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
        config.cornerStyle = .capsule
        return UIButton(configuration: config)
    }
}
