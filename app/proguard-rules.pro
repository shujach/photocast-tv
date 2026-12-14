-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn io.ktor.**
