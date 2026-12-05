import Foundation
import Security

enum CampusError: LocalizedError {
    case auth, network, invalidResponse, storage
    var errorDescription: String? {
        switch self {
        case .auth: return "教务会话已失效，请重新网页登录。"
        case .network: return "无法连接教务系统，请检查校园网或 VPN 后重试。"
        case .invalidResponse: return "教务返回的数据格式不符合预期，未覆盖上次课表。"
        case .storage: return "无法访问本机安全存储，请解锁设备后重试。"
        }
    }
}

enum CampusPolicy {
    static let host = "zfjw.zjhzu.edu.cn"
    static let entry = URL(string: "https://zfjw.zjhzu.edu.cn/sso/jziotlogin")!
    static func allows(_ url: URL?) -> Bool {
        guard let url else { return false }
        return url.scheme == "https" && url.user == nil && url.password == nil
            && (url.port == nil || url.port == 443)
            && [host, "ca.zjhzu.edu.cn"].contains(url.host ?? "")
    }
    static func isLoginComplete(_ url: URL?) -> Bool {
        allows(url) && url?.host == host && url?.path == "/jwglxt/xtgl/index_initMenu.html"
    }
}

struct SessionCookie: Codable {
    let name: String
    let value: String
    let path: String
    let expires: Date?
    init?(_ cookie: HTTPCookie) {
        // Export only host-scoped academic cookies; never forward CAS cookies across domains.
        guard cookie.domain == CampusPolicy.host else { return nil }
        name = cookie.name; value = cookie.value; path = cookie.path; expires = cookie.expiresDate
    }
    var cookie: HTTPCookie? {
        guard expires.map({ $0 > Date() }) ?? true else { return nil }
        var properties: [HTTPCookiePropertyKey: Any] = [
            .name: name, .value: value, .domain: CampusPolicy.host, .path: path, .secure: "TRUE"
        ]
        if let expires { properties[.expires] = expires }
        return HTTPCookie(properties: properties)
    }
}

struct AcademicCourse: Codable, Equatable {
    let name: String
    let teacher: String
    let room: String
    let weekday: String
    let periods: String
    let weeks: String
    func slot(id: String) -> ScheduleSlot? {
        guard let day = Int(weekday), (1...7).contains(day), let period = CourseParsing.periods(periods),
              let parsedWeeks = CourseParsing.weeks(weeks) else { return nil }
        return ScheduleSlot(id: id, name: name, room: room, teacher: teacher, weekday: day,
                            first: period.lowerBound, last: period.upperBound, weeks: parsedWeeks)
    }
}

struct AcademicPractice: Codable, Equatable {
    let name: String
    let teacher: String
    let room: String
    let weeks: String
}

struct AcademicTimetable: Codable {
    let year: String
    let term: String
    let fetchedAt: Date
    let courses: [AcademicCourse]
    var practice: [AcademicPractice]? = nil
    var slots: [ScheduleSlot] { courses.enumerated().compactMap { $0.element.slot(id: String($0.offset)) } }
    static func parse(_ data: Data, year: String, term: String) throws -> Self {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let rows = root["kbList"] as? [[String: Any]] else { throw CampusError.invalidResponse }
        let courses = try rows.map { row -> AcademicCourse in
            guard let name = row["kcmc"] as? String, !name.isEmpty,
                  let day = row["xqj"] as? String, let number = Int(day), (1...7).contains(number),
                  let periods = (row["jcs"] ?? row["jc"]) as? String,
                  let weeks = row["zcd"] as? String else { throw CampusError.invalidResponse }
            return AcademicCourse(name: name, teacher: row["xm"] as? String ?? "",
                                  room: row["cdmc"] as? String ?? "", weekday: day,
                                  periods: periods, weeks: weeks)
        }
        var practice: [AcademicPractice] = []
        if let raw = root["sjkList"] {
            guard let rows = raw as? [[String: Any]] else { throw CampusError.invalidResponse }
            practice = try rows.map { row in
                guard let name = row["kcmc"] as? String, !name.isEmpty else { throw CampusError.invalidResponse }
                return AcademicPractice(name: name, teacher: row["jsxm"] as? String ?? "",
                                        room: row["cdmc"] as? String ?? "",
                                        weeks: (row["qsjsz"] ?? row["sjkcgs"]) as? String ?? "待学校安排")
            }
        }
        return Self(year: year, term: term, fetchedAt: Date(), courses: courses, practice: practice)
    }
}

struct CampusSnapshot: Codable {
    var cookies: [SessionCookie]
    var timetable: AcademicTimetable?
    var calendar: TermCalendar? = nil
    var authRequired: Bool? = nil
}

struct CampusVaultFailure: Error {
    let status: OSStatus
}

/// One atomic account snapshot avoids mixing an old account's cache with a new session.
struct CampusVault {
    var account = "academic-session-v1"
    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "com.soap.huyuantong.ios.campus",
         kSecAttrAccount as String: account]
    }
    func read() throws -> CampusSnapshot? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw CampusVaultFailure(status: status) }
        guard let data = result as? Data,
              let snapshot = try? JSONDecoder().decode(CampusSnapshot.self, from: data) else { throw CampusError.storage }
        return snapshot
    }
    func save(_ snapshot: CampusSnapshot) throws {
        let data = try JSONEncoder().encode(snapshot)
        let attributes: [String: Any] = [kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        var status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(query.merging(attributes) { _, new in new } as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw CampusVaultFailure(status: status) }
    }
    func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw CampusVaultFailure(status: status) }
    }
}

/// A JSON request must never follow redirects to a login page or another origin.
final class CampusRedirectGuard: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

enum AcademicClient {
    static func validate(_ data: Data, response: HTTPURLResponse) throws {
        if [301, 302, 303, 307, 308, 401, 403, 901].contains(response.statusCode) { throw CampusError.auth }
        guard (200...299).contains(response.statusCode) else { throw CampusError.network }
        if response.mimeType?.contains("html") == true,
           let html = String(data: data, encoding: .utf8),
           html.contains("cas/login") || html.contains("login_slogin") {
            throw CampusError.auth
        }
        guard response.mimeType?.contains("json") == true, data.count <= 4_000_000 else {
            throw CampusError.invalidResponse
        }
    }
    static func fetch(cookies: [SessionCookie], year: String, term: String,
                      configuration: URLSessionConfiguration = .ephemeral) async throws -> (AcademicTimetable, [SessionCookie]) {
        guard year.range(of: "^[0-9]{4}$", options: .regularExpression) != nil,
              ["3", "12"].contains(term) else { throw CampusError.invalidResponse }
        let config = configuration
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 45
        config.httpCookieAcceptPolicy = .onlyFromMainDocumentDomain
        config.urlCache = nil
        let validCookies = cookies.compactMap(\.cookie)
        guard !validCookies.isEmpty else { throw CampusError.auth }
        validCookies.forEach { config.httpCookieStorage?.setCookie($0) }
        let session = URLSession(configuration: config, delegate: CampusRedirectGuard(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: URL(string: "https://zfjw.zjhzu.edu.cn/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151")!)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("XMLHttpRequest", forHTTPHeaderField: "X-Requested-With")
        request.setValue("https://zfjw.zjhzu.edu.cn/jwglxt/xtgl/index_initMenu.html", forHTTPHeaderField: "Referer")
        request.httpBody = Data("xnm=\(year)&xqm=\(term)&kzlx=ck".utf8)
        let data: Data
        let response: URLResponse
        do { (data, response) = try await session.data(for: request) }
        catch { throw CampusError.network }
        guard let http = response as? HTTPURLResponse else { throw CampusError.invalidResponse }
        try validate(data, response: http)
        let timetable = try AcademicTimetable.parse(data, year: year, term: term)
        let updated = (config.httpCookieStorage?.cookies ?? []).compactMap(SessionCookie.init)
        return (timetable, updated)
    }
}
