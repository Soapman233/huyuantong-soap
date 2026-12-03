import Foundation

/// No credentials or network requests in the initial offline client.
struct OfflineService {
    private let fixture: [String: Any]
    init(bundle: Bundle = .main) throws {
        guard let url = bundle.url(forResource: "offline-timetable", withExtension: "json"),
              let object = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any],
              object["schemaVersion"] as? Int == 1,
              object["status"] is [String: Any], object["timetable"] is [String: Any] else {
            throw CocoaError(.fileReadCorruptFile)
        }
        fixture = object
    }
    func reply(channel: String, path: String) -> [String: Any] {
        guard channel == "data" else { return Self.failure("unsupported", "此 iOS 版本尚未接入该系统功能") }
        switch path {
        case "/status": return ["ok": true, "data": fixture["status"]!]
        case "/timetable": return ["ok": true, "data": fixture["timetable"]!]
        case "/customCourses": return ["ok": true, "data": [Any]()]
        default: return Self.failure("unsupported", "此 iOS 版本仅支持离线示例课表")
        }
    }
    static func failure(_ kind: String, _ message: String) -> [String: Any] {
        ["ok": false, "kind": kind, "error": message]
    }
}
