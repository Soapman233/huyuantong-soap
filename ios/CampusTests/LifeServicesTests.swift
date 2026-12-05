import XCTest
@testable import Campus

final class LifeServicesTests: XCTestCase {
    func testEncodingKeepsSecretsInsideValues() {
        XCTAssertEqual(String(data: LifeClient.form(["a": "x&b=+ 中"]), encoding: .utf8), "a=x%26b%3D%2B%20%E4%B8%AD")
        XCTAssertEqual(LifeClient.digest("abc"), "900150983cd24fb0d6963f7d28e17f72")
    }
    func testAuthenticationAndMalformedResponses() {
        for (json, code) in [("{}", 302), (#"{"errorCode":8}"#, 200), (#"{"statusCode":204}"#, 200)] {
            XCTAssertThrowsError(try LifeClient.validate(Data(json.utf8), status: code)) { error in
                guard case LifeError.auth = error else { return XCTFail("Expected authentication failure") }
            }
        }
        XCTAssertThrowsError(try LifeClient.validate(Data("<html>login</html>".utf8), status: 200))
        XCTAssertThrowsError(try LifeClient.validate(Data(#"{"success":false}"#.utf8), status: 200))
    }
    func testMissingBalanceIsNeverZero() throws {
        XCTAssertThrowsError(try LifeClient.parseWallet(["data": [:]]))
        XCTAssertThrowsError(try LifeClient.parseWallet(["data": ["money": true]]))
        XCTAssertThrowsError(try LifeClient.parseWallet(["data": ["money": "12invalid"]]))
        XCTAssertEqual(try LifeClient.parseWallet(["data": ["money": "0.00"]]).value, "¥0.00")
        XCTAssertThrowsError(try LifeClient.parseUtilities(["data": ["surplusList": []]], fallback: "宿舍"))
        XCTAssertEqual(try LifeClient.parseUtilities(["data": ["surplusList": [["mdname": "电", "totalSurplus": "12.5"]]]], fallback: "A101").title, "A101")
    }
    func testOfficialLoginScope() {
        XCTAssertTrue(UtilitiesLoginPolicy.allows(URL(string: "https://h5.xiaofubao.com/login")))
        for raw in ["http://h5.xiaofubao.com/login", "https://h5.xiaofubao.com.evil.test/", "https://h5.xiaofubao.com:8443/", "https://user@h5.xiaofubao.com/"] {
            XCTAssertFalse(UtilitiesLoginPolicy.allows(URL(string: raw)))
        }
        let foreign = HTTPCookie(properties: [.name: "shiroJID", .value: "secret", .domain: "evil.test", .path: "/"])!
        XCTAssertNil(UtilitiesLoginPolicy.cookie([foreign]))
    }
    func testLifeVaultReplaceAndClear() throws {
        let vault = LifeVault(account: "test-" + UUID().uuidString)
        defer { try? vault.clear() }
        var state = LifeSnapshot()
        state.utilitiesCookie = "test-cookie"
        try vault.save(state)
        XCTAssertEqual(try vault.read().utilitiesCookie, "test-cookie")
        try vault.save(LifeSnapshot())
        XCTAssertNil(try vault.read().utilitiesCookie)
        try vault.clear()
        XCTAssertNil(try vault.read().walletSession)
    }
}
