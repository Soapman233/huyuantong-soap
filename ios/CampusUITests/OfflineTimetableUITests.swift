import XCTest

final class OfflineTimetableUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }
    private func text(_ app: XCUIApplication, _ value: String) -> XCUIElement {
        app.webViews.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", value)).firstMatch
    }
    private func capture(_ name: String) {
        // Capture the display rather than an application element's cropped bounds.
        let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
    }
    func testLaunchWeekNavigationDetailsAndRefresh() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(text(app, "iOS 离线示例").waitForExistence(timeout: 20))
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 10))
        capture("offline-portrait")
        app.webViews.buttons["下一周"].tap()
        XCTAssertTrue(text(app, "第 2 周").waitForExistence(timeout: 5))
        app.webViews.buttons["上一周"].tap()
        XCTAssertTrue(text(app, "第 1 周").waitForExistence(timeout: 5))
        text(app, "示例：高等数学").tap()
        XCTAssertTrue(app.webViews.buttons["关闭"].waitForExistence(timeout: 5))
        capture("course-details")
        app.webViews.buttons["关闭"].tap()
        app.webViews.buttons["刷新"].tap()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 10))
    }
    func testRotationAndColdRelaunch() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 20))
        XCUIDevice.shared.orientation = .landscapeLeft
        let landscape = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            let frame = app.webViews.firstMatch.frame
            return frame.width > frame.height && frame.height > 0
                && app.webViews.buttons["下一周"].isHittable
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [landscape], timeout: 10), .completed)
        XCTAssertTrue(text(app, "iOS 离线示例").waitForExistence(timeout: 5))
        app.webViews.buttons["下一周"].tap()
        XCTAssertTrue(text(app, "第 2 周").waitForExistence(timeout: 5))
        capture("offline-landscape")
        XCUIDevice.shared.orientation = .portrait
        app.terminate()
        app.launch()
        XCTAssertTrue(text(app, "示例：高等数学").waitForExistence(timeout: 20))
        XCTAssertTrue(text(app, "第 1 周").exists)
    }

    func testAcademicEntryDoesNotStartLoginAutomatically() {
        let app = XCUIApplication()
        app.launch()
        app.tabBars.buttons["教务课表"].tap()
        XCTAssertTrue(app.buttons["登录教务网页"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["读取 / 刷新课表"].exists)
        app.tabBars.buttons["离线示例"].tap()
        XCTAssertTrue(text(app, "iOS 离线示例").waitForExistence(timeout: 10))
    }
    func testLifeAndCardEntriesDoNotRequestCredentialsAutomatically() {
        let app = XCUIApplication()
        app.launch()
        app.tabBars.buttons["生活余额"].tap()
        XCTAssertTrue(app.buttons["绑定钱包"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["打开易校园官方登录"].exists)
        XCTAssertEqual(app.webViews.count, 0)
        capture("life-unbound")
        app.tabBars.buttons["卡片与提醒"].tap()
        XCTAssertTrue(app.switches["向桌面卡片共享摘要"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.switches["向桌面卡片共享摘要"].value as? String, "0")
        capture("card-settings-default")
    }
}
