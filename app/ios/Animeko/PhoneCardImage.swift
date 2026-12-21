import LinkPresentation
import Photos
import UIKit
import application

/// 长按只有一张图的卡片 (订阅动态里一集的剧照, PhoneCardMenu.imageOnly) 抬起后的预览: 只有那张图, 同 Safari 里长按图片, 不排字。
/// 先垫那一块的快照 ([cover]: 没有剧照的卡、打码的卡就一直是它), 图取到了淡入盖上 (长按一开始就去取, 见 PhoneImages)。
final class PhoneCardImagePreviewController: UIViewController {
	private let cover: UIView?
	private let imageUrl: String
	private let imageView = UIImageView()

	init(cover: UIView?, card: PhoneCardMenu, width: CGFloat) {
		self.cover = cover
		imageUrl = card.coverUrl
		super.init(nibName: nil, bundle: nil)
		// 比例同卡上那一块
		let ratio = card.frame.width > 0 ? card.frame.height / card.frame.width : 9.0 / 16
		preferredContentSize = CGSize(width: width, height: (width * CGFloat(ratio)).rounded())
	}

	required init?(coder: NSCoder) { fatalError() }

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .tertiarySystemFill
		view.clipsToBounds = true
		if let cover { view.addSubview(cover) }
		imageView.contentMode = .scaleAspectFill
		view.addSubview(imageView)
		var waited = false
		PhoneImages.load(imageUrl) { [weak self] image in
			guard let self else { return }
			let show = { self.imageView.image = image }
			if waited {
				UIView.transition(with: self.imageView, duration: 0.2, options: .transitionCrossDissolve, animations: show)
			} else {
				show()
			}
		}
		waited = true
	}

	override func viewDidLayoutSubviews() {
		super.viewDidLayoutSubviews()
		let size = view.bounds.size
		imageView.frame = view.bounds
		if let cover, cover.bounds.width > 0, cover.bounds.height > 0 {
			let scale = max(size.width / cover.bounds.width, size.height / cover.bounds.height)
			cover.transform = CGAffineTransform(scaleX: scale, y: scale)
			cover.center = CGPoint(x: size.width / 2, y: size.height / 2)
		}
	}
}

/// 长按菜单里图片那几项 (PhoneCardMenuContent.image) 做什么: 分享、保存到「照片」、拷贝, 用的都是原图 (PhoneCardMenu.originalImageUrl);
/// 原图取不到时用预览上那张小一档的, 都没有报「失败」。存好了、没有权限、失败由 [report] 交回外壳, 外壳出提示 (键同 Kotlin 的 PhoneCardMenu.IMAGE_*)。
enum PhoneCardImageActions {
	/// [itemKey] 是图片那几项之一就做, 返回 true; 分享面板由 [presentShare] 弹
	static func perform(
		_ itemKey: String,
		card: PhoneCardMenu,
		report: @escaping (String) -> Void,
		presentShare: @escaping (PhoneCardShareImage) -> Void
	) -> Bool {
		switch itemKey {
		case "share-image":
			load(card, report: report) { _, image in presentShare(PhoneCardShareImage(image: image, title: card.title)) }
		case "copy-image":
			load(card, report: report) { _, image in UIPasteboard.general.image = image }
		case "save-image":
			save(card, report: report)
		default:
			return false
		}
		return true
	}

	/// 先问权限 (只要「添加照片」, 读不到相册里别的), 再取图存进去
	private static func save(_ card: PhoneCardMenu, report: @escaping (String) -> Void) {
		PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
			DispatchQueue.main.async {
				guard status == .authorized || status == .limited else { return report("image-denied") }
				load(card, report: report) { data, _ in
					PHPhotoLibrary.shared().performChanges({
						PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
					}, completionHandler: { saved, _ in
						DispatchQueue.main.async { report(saved ? "image-saved" : "image-failed") }
					})
				}
			}
		}
	}

	/// 在主线程上交回图的原始数据与解出来的图
	private static func load(_ card: PhoneCardMenu, report: @escaping (String) -> Void, done: @escaping (Data, UIImage) -> Void) {
		let previewUrl = card.coverUrl
		let finish = { (data: Data?) in
			if let data, let image = UIImage(data: data) { return done(data, image) }
			if let image = PhoneImages.cached(previewUrl), let data = image.jpegData(compressionQuality: 0.95) { return done(data, image) }
			report("image-failed")
		}
		guard let url = URL(string: card.originalImageUrl) else { return finish(nil) }
		URLSession.shared.dataTask(with: URLRequest(url: url, timeoutInterval: 15)) { data, _, _ in
			DispatchQueue.main.async { finish(data) }
		}.resume()
	}
}

/// 分享面板里的一张图, 面板顶上写 [title] (「番名 · 第 N 集」) 与缩略图
final class PhoneCardShareImage: NSObject, UIActivityItemSource {
	private let image: UIImage
	private let title: String

	init(image: UIImage, title: String) {
		self.image = image
		self.title = title
	}

	func activityViewControllerPlaceholderItem(_ activityViewController: UIActivityViewController) -> Any { image }

	func activityViewController(_ activityViewController: UIActivityViewController, itemForActivityType activityType: UIActivity.ActivityType?) -> Any? { image }

	func activityViewController(_ activityViewController: UIActivityViewController, subjectForActivityType activityType: UIActivity.ActivityType?) -> String { title }

	func activityViewControllerLinkMetadata(_ activityViewController: UIActivityViewController) -> LPLinkMetadata? {
		let metadata = LPLinkMetadata()
		metadata.title = title
		metadata.imageProvider = NSItemProvider(object: image)
		metadata.iconProvider = NSItemProvider(object: image)
		return metadata
	}
}
