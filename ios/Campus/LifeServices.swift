import Foundation
import CryptoKit
import Security

enum LifeError: LocalizedError {
    case auth, network, format, rejected, argument
    var errorDescription: String? {
        switch self {
        case .auth: return "服务登录已失效，请重新绑定。"
        case .network: return "服务暂时无法连接，已保留上次缓存。"
        case .format: return "服务返回格式异常，已保留上次缓存。"
        case .rejected: return "服务未接受请求，请检查登录信息或稍后再试。"
        case .argument: return "请填写有效的手机号、密码或验证码。"
        }
    }
}

struct WalletSession: Codable {
    let loginCode: String
    let userId: String
    let accountId: String
    let projectId: String
    let telephone: String
    var query: [String: String] {
        ["loginCode": loginCode, "userId": userId, "accountId": accountId, "projectId": projectId,
         "telephone": telephone, "telPhone": telephone, "phoneSystem": "android", "version": "6.5.28"]
    }
}

struct ServiceRoom: Codable, Hashable, Identifiable {
    let area: String
    let building: String
    let floor: String
    let room: String
    let name: String
    var id: String { [area, building, floor, room].joined(separator: ":") }
    var form: [String: String] { ["areaId": area, "buildingCode": building, "floorCode": floor, "roomCode": room] }
}

struct LifeSnapshot: Codable {
    var walletSession: WalletSession?
    var wallet: BalanceCard?
    var utilitiesCookie: String?
    var rooms: [ServiceRoom] = []
    var selectedRoom: ServiceRoom?
    var utilities: BalanceCard?
}

struct LifeVault {
    var account = "life-v1"
    private var query: [String: Any] { [kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "com.soap.huyuantong.ios.life", kSecAttrAccount as String: account] }
    func read() throws -> LifeSnapshot {
        var query = query; query[kSecReturnData as String] = true; query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return LifeSnapshot() }
        guard status == errSecSuccess else { throw CampusVaultFailure(status: status) }
        guard let data = result as? Data else { throw CampusError.storage }
        return try JSONDecoder().decode(LifeSnapshot.self, from: data)
    }
    func save(_ state: LifeSnapshot) throws {
        let attrs: [String: Any] = [kSecValueData as String: try JSONEncoder().encode(state),
                                  kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        var status = SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(query.merging(attrs) { _, new in new } as CFDictionary, nil) }
        guard status == errSecSuccess else { throw CampusVaultFailure(status: status) }
    }
    func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw CampusVaultFailure(status: status) }
    }
}

enum LifeClient {
    static let walletHost = "v3-api.china-qzxy.cn"
    static let utilitiesHost = "application.xiaofubao.com"
    static func string(_ value: Any?) -> String? {
        if let value = value as? String, !value.isEmpty, value != "null" { return value }
        if let value = value as? NSNumber, CFGetTypeID(value) != CFBooleanGetTypeID() { return value.stringValue }
        return nil
    }
    static func form(_ values: [String: String]) -> Data {
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~")
        return Data(values.keys.sorted().map { key in
            key.addingPercentEncoding(withAllowedCharacters: allowed)! + "=" + values[key]!.addingPercentEncoding(withAllowedCharacters: allowed)!
        }.joined(separator: "&").utf8)
    }
    static func validate(_ data: Data, status: Int) throws -> [String: Any] {
        if [301, 302, 303, 307, 308, 401, 403].contains(status) { throw LifeError.auth }
        guard (200...299).contains(status) else { throw LifeError.network }
        guard data.count <= 2_000_000, let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw LifeError.format }
        let code = string(root["statusCode"]), errorCode = string(root["errorCode"])
        if code == "204" || errorCode == "8" { throw LifeError.auth }
        if root["success"] as? Bool == false { throw LifeError.rejected }
        if let code, !["0", "200"].contains(code) { throw LifeError.rejected }
        return root
    }
    static func request(host: String, path: String, query: [String: String] = [:], post: [String: String]? = nil, cookie: String? = nil) async throws -> [String: Any] {
        guard [walletHost, utilitiesHost].contains(host), path.hasPrefix("/"), !path.contains("?") else { throw LifeError.argument }
        var url = URLComponents(); url.scheme = "https"; url.host = host; url.path = path
        if !query.isEmpty { url.percentEncodedQuery = String(data: form(query), encoding: .utf8) }
        guard let endpoint = url.url else { throw LifeError.argument }
        var request = URLRequest(url: endpoint)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("okhttp/4.12.0", forHTTPHeaderField: "User-Agent")
        if let post {
            request.httpMethod = "POST"; request.httpBody = form(post)
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        }
        if host == utilitiesHost {
            guard let cookie, cookie.range(of: #"^[A-Za-z0-9._~%-]+$"#, options: .regularExpression) != nil else { throw LifeError.auth }
            request.setValue("shiroJID=" + cookie, forHTTPHeaderField: "Cookie")
            request.setValue("https://h5.xiaofubao.com/", forHTTPHeaderField: "Referer")
            request.setValue("cn.com.yunma.school.app", forHTTPHeaderField: "X-Requested-With")
        }
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false; config.urlCache = nil
        config.timeoutIntervalForRequest = 20; config.timeoutIntervalForResource = 30
        let session = URLSession(configuration: config, delegate: CampusRedirectGuard(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        let data: Data, response: URLResponse
        do { (data, response) = try await session.data(for: request) } catch { throw LifeError.network }
        guard let http = response as? HTTPURLResponse else { throw LifeError.format }
        return try validate(data, status: http.statusCode)
    }
    static func digest(_ text: String) -> String { Insecure.MD5.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined() }
    static func login(phone: String, password: String, sms: Bool) async throws -> WalletSession {
        guard phone.range(of: #"^1[0-9]{10}$"#, options: .regularExpression) != nil, !password.isEmpty else { throw LifeError.argument }
        let post = sms ? ["telephone": phone, "smsCode": password, "type": "5", "phoneSystem": "android", "version": "6.5.28"]
            : ["telephone": phone, "password": String(digest(password).suffix(10)).uppercased(), "type": "0", "phoneSystem": "android", "version": "6.5.28"]
        let root = try await request(host: walletHost, path: sms ? "/user/registerAndLogin" : "/user/login", post: post)
        return try session(root, phone: phone)
    }
    static func session(_ root: [String: Any], phone: String) throws -> WalletSession {
        guard let data = root["data"] as? [String: Any], let code = string(data["loginCode"]), let user = string(data["userId"]) else { throw LifeError.format }
        let account = data["userAccount"] as? [String: Any] ?? [:]
        return WalletSession(loginCode: code, userId: user, accountId: string(account["accountId"]) ?? "",
                             projectId: string(account["projectId"]) ?? "", telephone: phone)
    }
    static func sendCode(phone: String) async throws {
        guard phone.range(of: #"^1[0-9]{10}$"#, options: .regularExpression) != nil else { throw LifeError.argument }
        let secret = digest(String(phone.prefix(3)) + String(phone.suffix(4)) + "klcx")
        let root = try await request(host: walletHost, path: "/user/verification/code/get", query: ["telephone": phone, "typeId": "3", "platform": "1", "secret": secret])
        guard root["success"] as? Bool == true else { throw LifeError.rejected }
    }
    static func wallet(_ session: WalletSession) async throws -> BalanceCard {
        try parseWallet(await request(host: walletHost, path: "/account/wallet", query: session.query))
    }
    static func parseWallet(_ root: [String: Any]) throws -> BalanceCard {
        guard let data = root["data"] as? [String: Any], let money = string(data["money"]),
              money.range(of: #"^-?[0-9]+(\.[0-9]+)?$"#, options: .regularExpression) != nil,
              Decimal(string: money, locale: Locale(identifier: "en_US_POSIX")) != nil else { throw LifeError.format }
        return BalanceCard(title: "趣智钱包", value: "¥" + money, updatedAt: Date())
    }
    static func rooms(cookie: String) async throws -> [ServiceRoom] {
        let root = try await request(host: utilitiesHost, path: "/app/electric/queryBind", post: ["bindType": "3"], cookie: cookie)
        let rows = root["data"] as? [[String: Any]] ?? (root["data"] as? [String: Any])?["rows"] as? [[String: Any]]
        guard let rows else { throw LifeError.format }
        return try rows.map { row in
            guard let area = string(row["areaId"]), let building = string(row["buildingCode"]),
                  let floor = string(row["floorCode"]), let room = string(row["roomCode"]) else { throw LifeError.format }
            return ServiceRoom(area: area, building: building, floor: floor, room: room, name: string(row["roomName"]) ?? room)
        }
    }
    static func utilities(cookie: String, room: ServiceRoom) async throws -> BalanceCard {
        try parseUtilities(await request(host: utilitiesHost, path: "/app/electric/queryISIMSRoomSurplus", post: room.form, cookie: cookie), fallback: room.name)
    }
    static func parseUtilities(_ root: [String: Any], fallback: String) throws -> BalanceCard {
        guard let data = root["data"] as? [String: Any], let meters = data["surplusList"] as? [[String: Any]], !meters.isEmpty else { throw LifeError.format }
        let values = try meters.map { meter -> String in
            guard let name = string(meter["mdname"]), let value = string(meter["totalSurplus"] ?? meter["surplus"]) else { throw LifeError.format }
            return name + " " + value
        }
        return BalanceCard(title: string(data["displayRoomName"]) ?? fallback, value: values.joined(separator: " · "), updatedAt: Date())
    }
}
