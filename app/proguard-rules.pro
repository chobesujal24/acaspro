# The native bridge is called by name from JavaScript injected at document-start.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.acaspro.pure.bridge.** { *; }

# Upstream A.C.A.S JavaScript is loaded from assets by path, never reflected.
-keepclassmembers class com.acaspro.pure.injection.** { *; }
