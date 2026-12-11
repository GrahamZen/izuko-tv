import UIKit
import Proto

/// 页面顶上一行: 系统的导航栏 (UINavigationBar, 不在导航控制器里, 只拿它画按钮), 左上角返回、右上角几颗 (从左到右)。
/// 按钮的液态玻璃、按下去鼓起来的动画、同一组几颗并成一块胶囊、红底数字都是系统的: 同一组 (TopButton.group 相同、非 0) 挨着的几颗
/// 共用一块玻璃, 组与组之间插一个 0 宽的固定空隙分开 (iOS 26 的做法); 带图的 (TopButton.imageUrl, 头像) 画成圆形的图, 取到之前先画图标。
/// 导航栏底色透明, 只有按钮; 画在原生那层、钉在屏幕上: 换页时按钮由系统淡入淡出。只有按钮接点按, 别处穿下去给 Compose。
@available(iOS 26.0, *)
final class TopGlassBar: UIView {
    var onTap: ((String) -> Void)?

    private let bar = UINavigationBar()
    private let navItem = UINavigationItem()
    private var signature: [String] = []
    private static let images = NSCache<NSString, UIImage>()

    override init(frame: CGRect) {
        super.init(frame: frame)
        let appearance = UINavigationBarAppearance()
        appearance.configureWithTransparentBackground()
        bar.standardAppearance = appearance
        bar.scrollEdgeAppearance = appearance
        bar.compactAppearance = appearance
        bar.setItems([navItem], animated: false)
        bar.translatesAutoresizingMaskIntoConstraints = false
        addSubview(bar)
        NSLayoutConstraint.activate([
            bar.leadingAnchor.constraint(equalTo: leadingAnchor),
            bar.trailingAnchor.constraint(equalTo: trailingAnchor),
            // 同 Compose 那边留的位置: 按钮中心在安全区下 28 (安全区下 6、高 44 那一行的正中)
            bar.topAnchor.constraint(equalTo: safeAreaLayoutGuide.topAnchor, constant: 6),
        ])
        alpha = 0
    }

    required init?(coder: NSCoder) { fatalError() }

    /// [showBack] 左上角返回; [right] 右上角那几颗 (从左到右)。换了一套由系统淡入淡出; 都没有时整行淡出。
    func set(back showBack: Bool, right: [TopButton]) {
        let newSignature = ["back:\(showBack)"] + right.map { "\($0.key)|\($0.symbol)|\($0.group)|\($0.imageUrl ?? "")|\($0.badge)" }
        if newSignature != signature {
            signature = newSignature
            navItem.setLeftBarButtonItems(showBack ? [makeItem(key: "back", symbol: "chevron.backward")] : [], animated: true)
            navItem.setRightBarButtonItems(rightItems(right), animated: true)
        }
        let visible = showBack || !right.isEmpty
        UIView.animate(withDuration: visible ? 0.3 : 0.2, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction]) {
            self.alpha = visible ? 1 : 0
        }
    }

    /// 右边那几颗: 导航栏从右往左排 (第一个在最右), 所以倒着放; 不在同一组的两颗之间插一个 0 宽的固定空隙, 各自一块玻璃
    private func rightItems(_ right: [TopButton]) -> [UIBarButtonItem] {
        var items: [UIBarButtonItem] = []
        var previousGroup: Int32?
        for button in right.reversed() {
            if let previous = previousGroup, previous == 0 || previous != button.group {
                items.append(.fixedSpace(0))
            }
            let item = makeItem(key: button.key, symbol: button.symbol)
            if button.badge > 0 { item.badge = .count(Int(button.badge)) }
            if let url = button.imageUrl { loadImage(url, into: item) }
            items.append(item)
            previousGroup = button.group
        }
        return items
    }

    private func makeItem(key: String, symbol: String) -> UIBarButtonItem {
        UIBarButtonItem(image: UIImage(systemName: symbol), primaryAction: UIAction { [weak self] _ in self?.onTap?(key) })
    }

    /// 取网上的图 (同一地址取过就用记着的), 裁成圆的, 原色画
    private func loadImage(_ url: String, into item: UIBarButtonItem) {
        if let cached = TopGlassBar.images.object(forKey: url as NSString) {
            item.image = cached.withRenderingMode(.alwaysOriginal)
            return
        }
        guard let address = URL(string: url) else { return }
        URLSession.shared.dataTask(with: address) { [weak item] data, _, _ in
            guard let data, let image = UIImage(data: data) else { return }
            let round = TopGlassBar.circle(image, diameter: 32)
            DispatchQueue.main.async {
                TopGlassBar.images.setObject(round, forKey: url as NSString)
                item?.image = round.withRenderingMode(.alwaysOriginal)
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

    /// 只有按钮接点按 (导航栏里的按钮是 UIControl), 这一行别处 (导航栏的空白、透明底) 穿下去。
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard alpha > 0.01, let hit = super.hitTest(point, with: event) else { return nil }
        var view: UIView? = hit
        while let candidate = view, candidate !== self {
            if candidate is UIControl { return hit }
            view = candidate.superview
        }
        return nil
    }
}
