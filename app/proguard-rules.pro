-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# SMBJ & BouncyCastle (reflection/SPI providers)
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class net.engio.mbassy.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn net.engio.mbassy.**
-dontwarn javax.el.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.security.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**

# Ktor CIO embedded server
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**

# Room & Entities
-keep class com.photocast.tv.data.db.** { *; }
