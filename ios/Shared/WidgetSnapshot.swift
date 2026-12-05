import Foundation

struct BalanceCard: Codable, Equatable {
    var title: String
    var value: String
    var updatedAt: Date?
    var needsLogin: Bool = false
}

struct WidgetSnapshot: Codable {
    var schemaVersion = 1
    var slots: [ScheduleSlot] = []
    var calendar: TermCalendar?
    var coursesUpdatedAt: Date?
    var courseNeedsLogin = false
    var wallet: BalanceCard?
    var utilities: BalanceCard?
    var hideAmounts = true
    static var empty: Self { Self() }
}

enum WidgetStorageError: Error { case unavailable, invalidData }

struct WidgetSnapshotStore {
    let directory: URL
    static func shared() throws -> Self {
        guard let group = Bundle.main.object(forInfoDictionaryKey: "CampusAppGroup") as? String,
              !group.isEmpty, let directory = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) else {
            throw WidgetStorageError.unavailable
        }
        return Self(directory: directory)
    }
    func read() throws -> WidgetSnapshot {
        let file = directory.appendingPathComponent("cards-v1.json")
        guard FileManager.default.fileExists(atPath: file.path) else { return .empty }
        let data = try Data(contentsOf: file)
        guard data.count < 2_000_000 else { throw WidgetStorageError.invalidData }
        let snapshot = try JSONDecoder().decode(WidgetSnapshot.self, from: data)
        guard snapshot.schemaVersion == 1 else { throw WidgetStorageError.invalidData }
        return snapshot
    }
    func write(_ snapshot: WidgetSnapshot) throws {
        guard snapshot.schemaVersion == 1 else { throw WidgetStorageError.invalidData }
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let file = directory.appendingPathComponent("cards-v1.json")
        try JSONEncoder().encode(snapshot).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        var resource = file; try resource.setResourceValues(values)
    }
}
