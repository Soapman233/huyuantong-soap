import XCTest
@testable import Campus

final class WidgetSnapshotTests: XCTestCase {
    func testSnapshotRoundTripAndClearing() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = WidgetSnapshotStore(directory: dir)
        XCTAssertTrue(try store.read().slots.isEmpty)
        var snapshot = WidgetSnapshot.empty
        snapshot.wallet = BalanceCard(title: "示例钱包", value: "¥12.34", updatedAt: Date())
        try store.write(snapshot)
        XCTAssertEqual(try store.read().wallet?.value, "¥12.34")
        XCTAssertTrue(try store.read().hideAmounts)
        let json = try String(contentsOf: dir.appendingPathComponent("cards-v1.json"), encoding: .utf8)
        for credential in ["loginCode", "password", "cookie", "telephone"] { XCTAssertFalse(json.contains(credential)) }
        try store.write(.empty)
        XCTAssertNil(try store.read().wallet)
    }
    func testUnknownSchemaCannotDisplayStaleOrUntrustedData() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = WidgetSnapshotStore(directory: dir)
        try store.write(.empty)
        var snapshot = WidgetSnapshot.empty; snapshot.schemaVersion = 99
        let data = try JSONEncoder().encode(snapshot)
        try data.write(to: dir.appendingPathComponent("cards-v1.json"))
        XCTAssertThrowsError(try store.read())
    }
}
