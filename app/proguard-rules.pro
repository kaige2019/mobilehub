# 保留 JSBridge 反射调用的方法
-keepclassmembers class com.lowcode.mobilehub.web.Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**