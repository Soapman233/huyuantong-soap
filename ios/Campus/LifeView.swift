import SwiftUI
import WebKit

@MainActor
final class LifeModel: ObservableObject {
    @Published var state = LifeSnapshot()
    @Published var busy = false
    @Published var message = ""
    private let vault = LifeVault()
    init() { do { state = try vault.read() } catch { message = "无法读取服务缓存，请解锁设备后重试。" } }
    func save(_ next: LifeSnapshot) throws {
        try vault.save(next); state = next; _ = CardPublisher.refresh()
    }
    func run(_ work: () async throws -> Void) async {
        guard !busy else { return }; busy = true; defer { busy = false }
        do { try await work(); message = "操作完成" }
        catch let error as LifeError { message = error.localizedDescription }
        catch { message = "无法保存或读取服务数据，请稍后重试。" }
    }
    func login(phone: String, secret: String, sms: Bool) async {
        await run {
            let session = try await LifeClient.login(phone: phone, password: secret, sms: sms)
            var next = state; next.walletSession = session; next.wallet = nil
            try save(next)
        }
    }
    func bind(cookie: String) async {
        await run {
            let rooms = try await LifeClient.rooms(cookie: cookie)
            var next = state; next.utilitiesCookie = cookie; next.rooms = rooms
            next.selectedRoom = nil; next.utilities = nil; try save(next)
        }
    }
    func refresh(wallet: Bool) async {
        await run {
            do {
                var next = state
                if wallet {
                    guard let session = state.walletSession else { throw LifeError.auth }
                    next.wallet = try await LifeClient.wallet(session)
                } else {
                    guard let cookie = state.utilitiesCookie, let room = state.selectedRoom else { throw LifeError.argument }
                    next.utilities = try await LifeClient.utilities(cookie: cookie, room: room)
                }
                try save(next)
            } catch LifeError.auth {
                var next = state
                if wallet { next.wallet?.needsLogin = true } else { next.utilities?.needsLogin = true }
                try save(next); throw LifeError.auth
            }
        }
    }
    func select(_ room: ServiceRoom) {
        guard !busy else { return }
        do { var next = state; next.selectedRoom = room; next.utilities = nil; try save(next) }
        catch { message = "保存房间失败" }
    }
    func logout(wallet: Bool) {
        guard !busy else { return }
        do {
            var next = state
            if wallet { next.walletSession = nil; next.wallet = nil }
            else { next.utilitiesCookie = nil; next.rooms = []; next.selectedRoom = nil; next.utilities = nil }
            try save(next)
        } catch { message = "解除绑定失败，请重试。" }
    }
}

struct LifeView: View {
    @StateObject private var model = LifeModel()
    @State private var phone = ""
    @State private var secret = ""
    @State private var sms = false
    @State private var nextSMS = Date.distantPast
    @State private var login = false
    var body: some View {
        NavigationStack {
            Form {
                Section("趣智钱包") {
                    if model.state.walletSession == nil {
                        TextField("手机号", text: $phone).keyboardType(.phonePad).textContentType(.telephoneNumber)
                        Toggle("使用短信验证码", isOn: $sms)
                        SecureField(sms ? "验证码" : "密码", text: $secret)
                        if sms {
                            TimelineView(.periodic(from: .now, by: 1)) { context in
                                Button(context.date < nextSMS ? "请稍后再获取验证码" : "获取验证码") {
                                    Task { await model.run { try await LifeClient.sendCode(phone: phone); nextSMS = Date().addingTimeInterval(60) } }
                                }.disabled(context.date < nextSMS)
                            }
                        }
                        Button("绑定钱包") {
                            let value = secret; secret = ""
                            Task { await model.login(phone: phone, secret: value, sms: sms) }
                        }
                    } else {
                        balance(model.state.wallet)
                        Button("刷新钱包") { Task { await model.refresh(wallet: true) } }
                        Button("解除钱包绑定", role: .destructive) { model.logout(wallet: true) }
                    }
                }
                Section("易校园水电") {
                    if model.state.utilitiesCookie == nil {
                        Button("打开易校园官方登录") { login = true }
                    } else {
                        if model.state.rooms.isEmpty { Text("没有已绑定房间。请先在易校园官方应用绑定房间，再重新登录。") }
                        ForEach(model.state.rooms) { room in
                            Button { model.select(room) } label: {
                                HStack { Text(room.name); Spacer(); if model.state.selectedRoom == room { Image(systemName: "checkmark") } }
                            }
                        }
                        balance(model.state.utilities)
                        Button("刷新所选房间") { Task { await model.refresh(wallet: false) } }.disabled(model.state.selectedRoom == nil)
                        Button("解除水电绑定", role: .destructive) { model.logout(wallet: false) }
                    }
                }
                Section { Text(model.message).font(.caption); Text("仅查询余额，不充值、不控制设备。密码不保存；登录会话保存在本机钥匙串。金额和余量以服务方返回为准。首次使用需要联网登录。缓存不是实时余额。咨询或支付请使用官方服务。暑假或换宿舍后请重新选择房间。") .font(.footnote) }
            }.disabled(model.busy).navigationTitle("生活余额")
                .sheet(isPresented: $login) {
                    UtilitiesLoginSheet { cookie in login = false; Task { await model.bind(cookie: cookie) } }
                }
        }
    }
    @ViewBuilder private func balance(_ card: BalanceCard?) -> some View {
        if let card {
            Text(card.title); Text(card.value).font(.title2)
            if let updated = card.updatedAt { Text("更新于 \(updated.formatted())").font(.caption) }
            if card.needsLogin { Text("登录失效，显示上次缓存。请解除绑定后重新登录。").foregroundStyle(.orange) }
        } else { Text("尚未查询余额") }
    }
}

enum UtilitiesLoginPolicy {
    static func allows(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", url.user == nil, url.password == nil,
              url.port == nil || url.port == 443 else { return false }
        return ["h5.xiaofubao.com", "application.xiaofubao.com", "auth.xiaofubao.com", "compus.xiaofubao.com"].contains(url.host ?? "")
    }
    static func cookie(_ cookies: [HTTPCookie], now: Date = Date()) -> String? {
        cookies.first { cookie in
            let domain = cookie.domain.lowercased()
            return cookie.name == "shiroJID" && [".xiaofubao.com", "xiaofubao.com", "application.xiaofubao.com"].contains(domain)
                && (cookie.expiresDate == nil || cookie.expiresDate! > now) && cookie.path == "/"
        }?.value
    }
}

struct UtilitiesLoginSheet: View {
    let completion: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var store = WKWebsiteDataStore.nonPersistent()
    @State private var message = "在官方网页完成登录后，点击完成。"
    var body: some View {
        NavigationStack {
            VStack { Text(message).font(.caption); UtilitiesWebView(store: store) }
                .navigationTitle("易校园登录").toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("完成") {
                            store.httpCookieStore.getAllCookies { cookies in
                                if let value = UtilitiesLoginPolicy.cookie(cookies) { completion(value) }
                                else { message = "尚未取得有效会话，请先完成登录。" }
                            }
                        }
                    }
                }
        }
    }
}
struct UtilitiesWebView: UIViewRepresentable {
    let store: WKWebsiteDataStore
    func makeCoordinator() -> Coordinator { Coordinator() }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration(); config.websiteDataStore = store
        let web = WKWebView(frame: .zero, configuration: config); web.navigationDelegate = context.coordinator
        web.load(URLRequest(url: URL(string: "https://h5.xiaofubao.com/login")!)); return web
    }
    func updateUIView(_ web: WKWebView, context: Context) {}
    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) { web.stopLoading(); web.navigationDelegate = nil }
    final class Coordinator: NSObject, WKNavigationDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            decisionHandler(UtilitiesLoginPolicy.allows(action.request.url) ? .allow : .cancel)
        }
    }
}
