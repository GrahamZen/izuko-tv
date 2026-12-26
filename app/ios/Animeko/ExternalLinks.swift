import UIKit
import application

/// 别的 App 给过来的东西 (拖进来的、剪贴板里的) 里的链接与文字
enum ExternalLinkText {
	/// 取 [providers] 里的链接与文字拼成一段 (链接在前) 交给 [done] (主线程); 一样都取不到时是空的。[linkOnly] = 有链接时不再取文字
	static func load(_ providers: [NSItemProvider], linkOnly: Bool = false, done: @escaping (String) -> Void) {
		var links: [String] = []
		var texts: [String] = []
		let loading = DispatchGroup()
		for provider in providers {
			let hasLink = provider.canLoadObject(ofClass: NSURL.self)
			if hasLink {
				loading.enter()
				provider.loadObject(ofClass: NSURL.self) { item, _ in
					DispatchQueue.main.async {
						if let link = (item as? NSURL)?.absoluteString { links.append(link) }
						loading.leave()
					}
				}
			}
			if !(hasLink && linkOnly), provider.canLoadObject(ofClass: NSString.self) {
				loading.enter()
				provider.loadObject(ofClass: NSString.self) { item, _ in
					DispatchQueue.main.async {
						if let text = item as? String { texts.append(text) }
						loading.leave()
					}
				}
			}
		}
		loading.notify(queue: .main) { done((links + texts).joined(separator: "\n")) }
	}
}

/// 别的 App 拖进来的 Bangumi 链接 (Safari 的链接、一段带链接的文字): 在页面上松手就打开对应的页面 (Kotlin 的 TouchPhoneDeepLinks.openReceived)。
/// iPad 分屏时从旁边的 App 拖过来; iPhone 上按住链接, 另一只手切到 Izuko 再松手。
/// 松手之前系统不给看拖的是什么, 所以链接与文字都接, 里面没有认得的由 Kotlin 提示一句。应用里拖起来的 (海报卡也带着链接) 不算。
/// 弹窗开着时接不到: Compose 的弹窗画在另一个视图里, 盖住了页面。
enum ExternalLinkDrop {
	static func accepts(_ session: UIDropSession) -> Bool {
		session.localDragSession == nil && (session.canLoadObjects(ofClass: NSURL.self) || session.canLoadObjects(ofClass: NSString.self))
	}

	/// 在 performDrop 里调 (出了它就读不到拖的东西了)
	static func open(_ session: UIDropSession) {
		session.progressIndicatorStyle = .none
		ExternalLinkText.load(session.items.map { $0.itemProvider }) { IosQuickActionsKt.openIosDrop(text: $0) }
	}
}

/// 只接别的 App 拖来的链接 (iOS 26 起的 iPhone: 海报卡拖到常驻条上由 PhoneCardDropTarget 接, 页面上没有别的落点)。
/// 没有系统底栏的 (iPad、更早的 iPhone) 页面上本来就有一个接海报卡的, 链接也由它接 (见 ComposeCardDropTarget)。
final class ExternalLinkDropTarget: NSObject, UIDropInteractionDelegate {
	func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
		ExternalLinkDrop.accepts(session)
	}

	func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
		UIDropProposal(operation: .copy)
	}

	func dropInteraction(_ interaction: UIDropInteraction, performDrop session: UIDropSession) {
		ExternalLinkDrop.open(session)
	}
}

/// 剪贴板里别的 App 复制的链接 (Kotlin 的 CopiedLinkSource, 什么时候看、认不认得由 TouchCopiedLinkHost 定)。
/// 换没换过、有没有链接系统不提示就能知道; 读内容时 iOS 16 起系统会问允不允许粘贴, 所以只在有链接时才读, 而且不在主线程上等。
final class CopiedLinkReader: NSObject, CopiedLinkSource {
	/// 离开应用那一刻的次数: 那之前复制的 (多半是应用自己复制的) 不算
	private var leftWith: Int?

	override init() {
		super.init()
		NotificationCenter.default.addObserver(self, selector: #selector(leaving), name: UIApplication.willResignActiveNotification, object: nil)
	}

	@objc private func leaving() {
		leftWith = UIPasteboard.general.changeCount
	}

	func stamp() -> String? {
		let count = UIPasteboard.general.changeCount
		return count == leftWith ? nil : String(count)
	}

	func readIfLink(callback: CopiedTextCallback) {
		let pasteboard = UIPasteboard.general
		if pasteboard.hasURLs { return read(callback) }
		guard pasteboard.hasStrings else { return callback.onText(text: nil) }
		let finish = { [weak self] (hasLink: Bool) in
			DispatchQueue.main.async {
				guard let self, hasLink else { return callback.onText(text: nil) }
				self.read(callback)
			}
		}
		// iOS 14 只认整段就是网址的
		if #available(iOS 15.0, *) {
			let links: Set<PartialKeyPath<UIPasteboard.DetectedValues>> = [\.probableWebURL, \.links]
			pasteboard.detectPatterns(for: links) { result in finish((try? result.get())?.isEmpty == false) }
		} else {
			let links: Set<UIPasteboard.DetectionPattern> = [.probableWebURL]
			pasteboard.detectPatterns(for: links) { result in finish((try? result.get())?.isEmpty == false) }
		}
	}

	/// 只取一样 (有链接就不再取文字): 每取一次系统都可能问一次
	private func read(_ callback: CopiedTextCallback) {
		let first = Array(UIPasteboard.general.itemProviders.prefix(1))
		ExternalLinkText.load(first, linkOnly: true) { callback.onText(text: $0.isEmpty ? nil : $0) }
	}
}
