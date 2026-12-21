import XCTest

/// 底栏的摆法: 系统搜索标签与普通标签, 停在首页 / 搜索, 展开时与往上划收起后, 各记一遍按钮的位置并截图 (附在测试结果里)
final class TabBarShots: XCTestCase {
	func testShots() {
		let variants: [(name: String, arguments: [String])] = [
			("searchTab-onHome", ["-homeSelected"]),
			("searchTab-onSearch", ["-searchSelected"]),
			("plain-onHome", ["-homeSelected", "-plainSearch"]),
		]
		for variant in variants {
			let app = XCUIApplication()
			app.launchArguments = variant.arguments
			app.launch()
			sleep(3)
			report(app, "\(variant.name)-expanded")
			app.swipeUp(velocity: .slow)
			sleep(2)
			report(app, "\(variant.name)-collapsed")
			app.terminate()
		}
	}

	private func report(_ app: XCUIApplication, _ name: String) {
		let height = app.windows.firstMatch.frame.height
		let buttons = app.descendants(matching: .button).allElementsBoundByIndex
			.filter { $0.frame.minY > height * 0.8 }
			.map { "\($0.label)@\(Int($0.frame.minX))-\(Int($0.frame.maxX)),\(Int($0.frame.minY))" }
		print("BAR \(name): \(buttons.joined(separator: " | "))")
		let shot = XCTAttachment(screenshot: app.screenshot())
		shot.name = name
		shot.lifetime = .keepAlways
		add(shot)
	}
}
