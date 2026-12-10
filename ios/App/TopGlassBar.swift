import UIKit
import Proto

/// 页面顶上一行系统玻璃按钮 (iOS 26 的 UIButton.Configuration.glass(), 同底栏一样是真的液态玻璃, 糊下面那层 Compose):
/// 左上角返回, 右上角几颗 (从左到右)。画在原生那层、钉在屏幕上: 换页时不跟着页面滑, 只整行淡入淡出 (同 iOS 的导航栏)。
/// 只有按钮接点按, 别处穿下去给 Compose。
@available(iOS 26.0, *)
final class TopGlassBar: UIView {
    var onTap: ((String) -> Void)?

    private let back = TopGlassBar.makeButton(symbol: "chevron.backward")
    private let rightStack = UIStackView()
    private var rightKeys: [String] = []
    private var rightSymbols: [String] = []

    override init(frame: CGRect) {
        super.init(frame: frame)
        back.addAction(UIAction { [weak self] _ in self?.onTap?("back") }, for: .touchUpInside)
        rightStack.axis = .horizontal
        rightStack.spacing = 8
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
        let keys = right.map { $0.key }
        let symbols = right.map { $0.symbol }
        if keys != rightKeys || symbols != rightSymbols {
            rightKeys = keys
            rightSymbols = symbols
            rightStack.arrangedSubviews.forEach { $0.removeFromSuperview() }
            for item in right {
                let button = TopGlassBar.makeButton(symbol: item.symbol)
                let key = item.key
                button.addAction(UIAction { [weak self] _ in self?.onTap?(key) }, for: .touchUpInside)
                button.widthAnchor.constraint(equalToConstant: 44).isActive = true
                button.heightAnchor.constraint(equalToConstant: 44).isActive = true
                rightStack.addArrangedSubview(button)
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
        guard alpha > 0.01, let hit = super.hitTest(point, with: event), hit !== self, hit !== rightStack else { return nil }
        return hit
    }

    private static func makeButton(symbol: String) -> UIButton {
        var config = UIButton.Configuration.glass()
        config.image = UIImage(systemName: symbol)
        config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
        config.cornerStyle = .capsule
        return UIButton(configuration: config)
    }
}
