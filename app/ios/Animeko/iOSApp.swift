import SwiftUI
import UIKit
import application


class AppDelegate: NSObject, UIApplicationDelegate {
	/// 非 nil 时, App 只允许这些屏幕方向. 全屏播放时会锁定为横屏.
	///
	/// 只靠 `requestGeometryUpdate` 旋转一次是不够的: 竖屏仍然是受支持的方向,
	/// 从后台切回来时系统会按设备实际方向 (或竖排方向锁定) 把界面转回竖屏.
	static var orientationLock: UIInterfaceOrientationMask? = nil

	func application(
		_ application: UIApplication,
		supportedInterfaceOrientationsFor window: UIWindow?
	) -> UIInterfaceOrientationMask {
		if let lock = AppDelegate.orientationLock {
			return lock
		}
		// iPad 与 Info.plist 的 UISupportedInterfaceOrientations 一致; iPhone 只在播放页全屏时横过来 (见 setDeviceOrientation), 其余竖屏
		return UIDevice.current.userInterfaceIdiom == .pad ? .all : .portrait
	}

	/// 场景交给 [QuickActionSceneDelegate] 接桌面图标长按的快捷操作; 冷启动时从快捷操作进来的在这里就拿得到 (界面还没起来, Kotlin 那边记着等主页起好再跳)
	func application(
		_ application: UIApplication,
		configurationForConnecting connectingSceneSession: UISceneSession,
		options: UIScene.ConnectionOptions
	) -> UISceneConfiguration {
		if let item = options.shortcutItem {
			_ = IosQuickActionsKt.openIosUrl(url: "ani://shortcut/" + item.type)
		}
		let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
		configuration.delegateClass = QuickActionSceneDelegate.self
		return configuration
	}
}

/// 桌面图标长按的快捷操作在这里建 (Kotlin 给几行字, 见 IosQuickActions.kt 的 IosQuickActionsHost): 「继续播放」与「搜索」,
/// 类型 `continue` / `search` 同 Kotlin 那边认的 `ani://shortcut/<类型>`。
final class PhoneQuickActions: NSObject, IosQuickActionsHost {
	func setShortcutItems(continueTitle: String?, continueSubtitle: String?, searchTitle: String) {
		var items: [UIApplicationShortcutItem] = []
		if let title = continueTitle {
			items.append(UIApplicationShortcutItem(
				type: "continue",
				localizedTitle: title,
				localizedSubtitle: continueSubtitle,
				icon: UIApplicationShortcutIcon(systemImageName: "play.circle"),
				userInfo: nil
			))
		}
		items.append(UIApplicationShortcutItem(
			type: "search",
			localizedTitle: searchTitle,
			localizedSubtitle: nil,
			icon: UIApplicationShortcutIcon(systemImageName: "magnifyingglass"),
			userInfo: nil
		))
		UIApplication.shared.shortcutItems = items
	}
}

/// 应用开着 (含在后台) 时点了桌面图标长按的快捷操作: 转成 `ani://shortcut/<类型>` 交给 Kotlin (见 IosQuickActions.kt)。
/// 窗口照旧由 SwiftUI 管, 这里不建窗口。
final class QuickActionSceneDelegate: NSObject, UIWindowSceneDelegate {
	/// 冷启动时场景沿用上次留下的 (系统没调 configurationForConnecting), 从快捷操作进来的在这里拿
	func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
		if let item = connectionOptions.shortcutItem {
			_ = IosQuickActionsKt.openIosUrl(url: "ani://shortcut/" + item.type)
		}
	}

	func windowScene(
		_ windowScene: UIWindowScene,
		performActionFor shortcutItem: UIApplicationShortcutItem,
		completionHandler: @escaping (Bool) -> Void
	) {
		completionHandler(IosQuickActionsKt.openIosUrl(url: "ani://shortcut/" + shortcutItem.type))
	}
}

@main
struct iOSApp: App {
	@UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

	let app: AniIosApplication

	init() {
		SwiftBridgeKt.SwiftBridge = SwiftBridgeImpl()
		// 要在 Kotlin 那边起来之前放好, 播放记录一读到就设快捷操作
		IosQuickActionsKt.iosQuickActionsHost = PhoneQuickActions()
		app = AniIosKt.startIosApp()
	}

	var body: some Scene {
		WindowGroup {
			ContentView(app: app)
				.onOpenURL { url in
					// ani:// 链接, 例如扫码登录的 ani://qr-login?requestId=...
					_ = app.openUrl(url: url.absoluteString)
				}
		}
	}
}
