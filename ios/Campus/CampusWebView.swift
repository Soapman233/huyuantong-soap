import SwiftUI
import WebKit

struct CampusWebView: UIViewRepresentable {
    func makeCoordinator() -> Coordinator { Coordinator() }
    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.userContentController.add(context.coordinator, name: "campus")
        let web = WKWebView(frame: .zero, configuration: configuration)
        web.navigationDelegate = context.coordinator
        web.isOpaque = false
        guard let entry = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "web") else {
            web.loadHTMLString("<h1>资源缺失</h1><p>请重新构建 iOS 应用。</p>", baseURL: nil)
            return web
        }
        context.coordinator.entry = entry.standardizedFileURL
        web.loadFileURL(entry, allowingReadAccessTo: entry.deletingLastPathComponent())
        return web
    }
    func updateUIView(_ view: WKWebView, context: Context) {}
    static func dismantleUIView(_ view: WKWebView, coordinator: Coordinator) {
        view.configuration.userContentController.removeScriptMessageHandler(forName: "campus")
        view.navigationDelegate = nil
    }
    final class Coordinator: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
        var entry: URL?
        private let service = try? OfflineService()
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            // Only bundled UI receives the bridge. Never expose it to campus login pages.
            decisionHandler(action.request.url?.standardizedFileURL == entry && entry != nil ? .allow : .cancel)
        }
        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "campus", message.frameInfo.isMainFrame,
                  message.frameInfo.request.url?.standardizedFileURL == entry, entry != nil,
                  let request = message.body as? [String: Any],
                  request["version"] as? Int == 1,
                  let channel = request["channel"] as? String, ["data", "native"].contains(channel),
                  let path = request["path"] as? String, path.count <= 100,
                  let id = request["id"] as? String, id.count <= 64,
                  request["body"] is [String: Any] else { return }
            let response = service?.reply(channel: channel, path: path)
                ?? OfflineService.failure("storage", "无法读取离线示例资源，请重新安装")
            // Serialize both arguments; never concatenate an unescaped request identifier into JS.
            guard let bytes = try? JSONSerialization.data(withJSONObject: [id, response]),
                  let arguments = String(data: bytes, encoding: .utf8) else { return }
            message.webView?.evaluateJavaScript("window.__api && window.__api.apply(null, " + arguments + ")", completionHandler: nil)
        }
    }
}
