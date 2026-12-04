import XCTest
@testable import Campus

final class CampusSessionTests: XCTestCase {
    private let payload = Data(#"{"kbList":[{"kcmc":"合成课程","xqj":"1","jcs":"1-2","zcd":"1-8周(单)","xm":"示例教师","cdmc":"A101"}]}"#.utf8)

    func testLoginOriginAndCompletionAreExact() {
        XCTAssertTrue(CampusPolicy.allows(CampusPolicy.entry))
        XCTAssertTrue(CampusPolicy.allows(URL(string: "https://ca.zjhzu.edu.cn/cas/login")))
        for value in ["http://ca.zjhzu.edu.cn/cas/login", "https://ca.zjhzu.edu.cn.evil.test/", "https://user@ca.zjhzu.edu.cn/", "https://ca.zjhzu.edu.cn:444/"] {
            XCTAssertFalse(CampusPolicy.allows(URL(string: value)))
        }
        XCTAssertTrue(CampusPolicy.isLoginComplete(URL(string: "https://zfjw.zjhzu.edu.cn/jwglxt/xtgl/index_initMenu.html")))
        XCTAssertFalse(CampusPolicy.isLoginComplete(URL(string: "https://ca.zjhzu.edu.cn/?next=/jwglxt/xtgl/index_initMenu.html")))
    }
    func testCookieIsolationAndExpiry() throws {
        func cookie(_ domain: String, expires: Date? = nil) throws -> HTTPCookie {
            var p: [HTTPCookiePropertyKey: Any] = [.name: "session", .value: "synthetic", .domain: domain, .path: "/"]
            if let expires { p[.expires] = expires }
            return try XCTUnwrap(HTTPCookie(properties: p))
        }
        XCTAssertNil(SessionCookie(try cookie("ca.zjhzu.edu.cn")))
        XCTAssertNil(SessionCookie(try cookie("evil.test")))
        let scoped = try XCTUnwrap(SessionCookie(try cookie(CampusPolicy.host)))
        XCTAssertEqual(scoped.cookie?.domain, CampusPolicy.host)
        XCTAssertTrue(scoped.cookie?.isSecure == true)
        XCTAssertNil(SessionCookie(try cookie(CampusPolicy.host, expires: Date(timeIntervalSinceNow: -60)))?.cookie)
    }
    func testTimetableRetainsRawWeeksAndRejectsMalformedRows() throws {
        let result = try AcademicTimetable.parse(payload, year: "2026", term: "3")
        XCTAssertEqual(result.courses.first?.weeks, "1-8周(单)")
        XCTAssertEqual(result.courses.first?.room, "A101")
        XCTAssertEqual(try AcademicTimetable.parse(Data(#"{"kbList":[]}"#.utf8), year: "2026", term: "3").courses.count, 0)
        for raw in ["{}", #"{"kbList":[{"kcmc":"broken"}]}"#, "<html>login</html>"] {
            XCTAssertThrowsError(try AcademicTimetable.parse(Data(raw.utf8), year: "2026", term: "3"))
        }
    }
    func testExpiredSessionsAndUnexpectedResponsesFail() throws {
        for status in [302, 401, 403, 901] {
            let response = try XCTUnwrap(HTTPURLResponse(url: CampusPolicy.entry, statusCode: status, httpVersion: nil, headerFields: [:]))
            XCTAssertThrowsError(try AcademicClient.validate(payload, response: response)) { error in
                guard case CampusError.auth = error else { return XCTFail("Expected auth failure") }
            }
        }
        let html = try XCTUnwrap(HTTPURLResponse(url: CampusPolicy.entry, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type":"text/html"]))
        XCTAssertThrowsError(try AcademicClient.validate(Data("<form action='/cas/login'>".utf8), response: html))
        let json = try XCTUnwrap(HTTPURLResponse(url: CampusPolicy.entry, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type":"application/json"]))
        XCTAssertNoThrow(try AcademicClient.validate(payload, response: json))
    }
    func testVaultRoundTripReplacementAndDeletion() throws {
        let vault = CampusVault(account: "test-" + UUID().uuidString)
        defer { try? vault.clear() }
        XCTAssertNil(try vault.read())
        let table = try AcademicTimetable.parse(payload, year: "2026", term: "3")
        try vault.save(CampusSnapshot(cookies: [], timetable: table))
        XCTAssertEqual(try vault.read()?.timetable?.courses, table.courses)
        try vault.save(CampusSnapshot(cookies: [], timetable: nil))
        XCTAssertNil(try vault.read()?.timetable)
        try vault.clear()
        XCTAssertNil(try vault.read())
    }
    func testInvalidTermAndMissingSessionNeverStartNetwork() async {
        do { _ = try await AcademicClient.fetch(cookies: [], year: "2026&x=1", term: "3"); XCTFail("Invalid year accepted") }
        catch { XCTAssertTrue(error is CampusError) }
        do { _ = try await AcademicClient.fetch(cookies: [], year: "2026", term: "3"); XCTFail("Missing session accepted") }
        catch { guard case CampusError.auth = error else { return XCTFail("Expected auth") } }
    }
}
