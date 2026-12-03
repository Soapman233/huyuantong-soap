import XCTest

final class OfflineTimetableUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }
    private func text(_ app: XCUIApplication, _ value: String) -> XCUIElement {
        app.webViews.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", value)).firstMatch
    }
    private func capture(_ app: XCUIApplication, _ name: String) {
        let image = XCTAttachment(screenshot: app.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
    }
    func testLaunchWeekNavigationDetailsAndRefresh() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(text(app, "iOS 离线示例").waitForExistence(timeout: 20))
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 10))
        capture(app, "offline-portrait")
        app.webViews.buttons["下一周"].tap()
        XCTAssertTrue(text(app, "第 2 周").waitForExistence(timeout: 5))
        app.webViews.buttons["上一周"].tap()
        XCTAssertTrue(text(app, "第 1 周").waitForExistence(timeout: 5))
        text(app, "示例：高等数学").tap()
        XCTAssertTrue(app.webViews.buttons["关闭"].waitForExistence(timeout: 5))
        capture(app, "course-details")
        app.webViews.buttons["关闭"].tap()
        app.webViews.buttons["刷新"].tap()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 10))
    }
    func testRotationAndColdRelaunch() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 20))
        XCUIDevice.shared.orientation = .landscapeLeft
        XCTAssertTrue(text(app, "iOS 离线示例").waitForExistence(timeout: 5))
        capture(app, "offline-landscape")
        XCUIDevice.shared.orientation = .portrait
        app.terminate()
        app.launch()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 20))
        XCTAssertTrue(text(app, "第 1 周").exists)
    }
}
