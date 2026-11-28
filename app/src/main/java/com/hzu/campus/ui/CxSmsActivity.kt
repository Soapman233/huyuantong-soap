package com.hzu.campus.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

/**
 * 学习通短信验证码滑块页。
 *
 * 流程：账号管理点「发送验证码」→ 本 Activity 加载 cx_sms.html（超星官方滑块）
 * → 用户滑动通过 → onVerify 拿 validate → 页面内 fetch 直接调发码接口
 * → 成功后 Native.notifySmsSent → Toast 提示 → 用户回填验证码点绑定。
 *
 * 为什么不原生发码：发码必须带滑块 validate，滑块只能在 WebView 里完成。
 */
class CxSmsActivity : Activity() {

    private lateinit var web: WebView
    private var phone: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        phone = intent.getStringExtra("phone") ?: ""

        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        web.addJavascriptInterface(object : Any() {
            @JavascriptInterface
            fun notifySmsSent(state: String) {
                runOnUiThread {
                    Toast.makeText(this@CxSmsActivity, "验证码已发送，请回 App 填写", Toast.LENGTH_LONG).show()
                    setResult(RESULT_OK)
                    finish()
                }
            }
        }, "Native")
        web.webViewClient = WebViewClient()
        setContentView(web)
        web.loadUrl("file:///android_asset/web/cx_sms.html")
        // 注入手机号
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript("setPhone && setPhone('$phone')", null)
            }
        }
    }

    override fun onBackPressed() {
        setResult(RESULT_CANCELED)
        finish()
    }
}
