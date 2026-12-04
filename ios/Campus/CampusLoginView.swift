import SwiftUI
import WebKit

/// Remote login has no script message handlers and no access to the local app bridge.
struct CampusLoginView: UIViewRepresentable {
    let completion: ([SessionCookie]) -> Void
    let failure: (String) -> Void
    func makeCoordinator() -> Coordinator { Coordinator(completion: completion, failure: failure) }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.load(URLRequest(url: CampusPolicy.entry))
        return web
    }
    func updateUIView(_ web: WKWebView, context: Context) {}
    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        coordinator.finished = true
        web.stopLoading()
        web.navigationDelegate = nil
    }
    final class Coordinator: NSObject, WKNavigationDelegate {
        var finished = false
        let completion: ([SessionCookie]) -> Void
        let failure: (String) -> Void
        init(completion: @escaping ([SessionCookie]) -> Void, failure: @escaping (String) -> Void) {
            self.completion = completion; self.failure = failure
        }
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            let allowed = CampusPolicy.allows(action.request.url)
            decisionHandler(allowed ? .allow : .cancel)
            if !allowed && !finished { failure("登录页跳转到未支持的地址，已停止。请使用学校官方入口确认登录方式。") }
        }
        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard !finished, CampusPolicy.isLoginComplete(webView.url) else { return }
            webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { [weak self] cookies in
                guard let self, !self.finished else { return }
                let scoped = cookies.compactMap(SessionCookie.init)
                guard !scoped.isEmpty else { self.failure("未取得教务会话，请重试登录。"); return }
                self.finished = true
                self.completion(scoped)
            }
        }
        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            guard !finished, (error as NSError).code != NSURLErrorCancelled else { return }
            failure("无法打开学校登录页，请检查校园网或 VPN。")
        }
    }
}
