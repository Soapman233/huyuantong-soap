import XCTest
@testable import Campus

final class OfflineServiceTests: XCTestCase {
    func testDemoNeverClaimsAnAuthenticatedAccount() throws {
        let service = try OfflineService(bundle: Bundle(for: Self.self))
        let status = try XCTUnwrap(service.reply(channel: "data", path: "/status")["data"] as? [String: Any])
        XCTAssertEqual(status["bound"] as? Bool, false)
        XCTAssertEqual(status["offlineDemo"] as? Bool, true)
    }
    func testOfflineTimetableAndEmptyCustomCourses() throws {
        let service = try OfflineService(bundle: Bundle(for: Self.self))
        let data = try XCTUnwrap(service.reply(channel: "data", path: "/timetable")["data"] as? [String: Any])
        XCTAssertEqual((data["slots"] as? [[String: Any]])?.count, 2)
        XCTAssertEqual((service.reply(channel: "data", path: "/customCourses")["data"] as? [Any])?.count, 0)
    }
    func testUnknownAndNativeRoutesFailExplicitly() throws {
        let service = try OfflineService(bundle: Bundle(for: Self.self))
        for (channel, path) in [("data", "/login"), ("native", "/pinWidget"), ("data", "/updateWidgetData")] {
            let response = service.reply(channel: channel, path: path)
            XCTAssertEqual(response["ok"] as? Bool, false)
            XCTAssertEqual(response["kind"] as? String, "unsupported")
        }
    }
}
