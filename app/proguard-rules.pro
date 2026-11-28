# ===== 湖院通 keep 规则 =====

# JS 桥：WebView 通过 @JavascriptInterface 反射调用，混淆会断桥
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.hzu.campus.net.Bridge { *; }
-keep class com.hzu.campus.net.UiBridge { *; }
-keep class com.hzu.campus.ui.WebLoginLauncher { *; }

# kotlinx.serialization：Bridge 里大量 Json.parseToJsonElement + jsonObject 扩展，
# 数据类字段名被 JSON 键引用，不能改名
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.hzu.campus.**$$serializer { *; }
-keepclassmembers class com.hzu.campus.** { *** Companion; }

# OkHttp / Okio 平台告警抑制
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# WebView JS 与 H5 通信保留 window.__api 全局（在 assets JS 里，不受影响，但保险）
-keepattributes JavascriptInterface
