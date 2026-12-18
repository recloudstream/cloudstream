# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# ---------- R8 keeps for CloudCache ----------
# Everything the app reflects on, serializes with Gson, or loads by name.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Kotlin metadata (reflection, kotlinx.serialization, data class copy())
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlin.** { *; }

# Gson / java serialization of the app's model and extension API types
-keep class com.lagradost.cloudstream3.** { *; }
-keepclassmembers class com.lagradost.cloudstream3.** { *; }
-keep class com.lagradost.api.** { *; }
-keep class com.lagradost.cloudstream4.** { *; }
-keepclassmembers class com.lagradost.cloudstream4.** { *; }
-keep class com.lagradost.nicehttp.** { *; }
-keep class com.lagradost.models.** { *; }

# Extension (plugin) loading uses reflection and a stable ABI - never rename these.
-keep class * extends com.lagradost.cloudstream3.plugins.Plugin { *; }
-keep class * implements com.lagradost.api.MainAPI { *; }
-keep class * implements com.lagradost.models.BaseProvider { *; }

# Extensions are downloaded after the APK is built, so R8 cannot see their
# calls into the host or its dependencies. Keep the public/protected ABI of
# every public host class and interface, including libraries such as Gson,
# FuzzyWuzzy and Zipline that may be referenced only by downloaded plugins.
# Keeping members without allowing optimization also prevents signature or
# implementation changes that could break externally compiled extensions.
# Non-public implementation code remains eligible for R8 optimization.
# This conservative policy increases APK size and still needs device testing:
# reflection into non-public members and native/JNI entry points may require
# additional, targeted rules.
-keep public class * {
    public *;
    protected *;
}
-keep public interface * {
    public *;
    protected *;
}

# Preserve full internals of dependencies commonly used reflectively by
# extensions, not merely their public ABI.
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep interface kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep interface kotlinx.serialization.** { *; }
-keep class kotlinx.datetime.** { *; }
-keep interface kotlinx.datetime.** { *; }
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep interface okio.** { *; }
-keep class org.jsoup.** { *; }
-keep interface org.jsoup.** { *; }
-keep class com.fleeksoft.ksoup.** { *; }
-keep interface com.fleeksoft.ksoup.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep interface com.fasterxml.jackson.** { *; }
-keep class io.ktor.** { *; }
-keep interface io.ktor.** { *; }
-keep class dev.whyoleg.cryptography.** { *; }
-keep interface dev.whyoleg.cryptography.** { *; }

# androidx / compose / media3 entry points referenced from XML and manifest
-keep class androidx.** { *; }
-keep interface androidx.** { *; }
-keep class androidx.media3.** { *; }
-dontwarn androidx.**

# Lottie
-keep class com.airbnb.lottie.** { *; }
-dontwarn com.airbnb.lottie.**

# WebView JS bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep enum values() / valueOf() (used by preferences)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable / Serializable
-keep class * implements android.os.Parcelable { *; }
-keepclassmembers class * implements java.io.Serializable { *; }

# Crash reporting should keep readable names for the app's own entry points
-keepnames class com.lagradost.cloudstream3.MainActivity
-keepnames class com.lagradost.cloudstream3.ui.account.AccountSelectActivity2
-keepnames class com.lagradost.cloudstream3.ui.player.NetflixSplashActivity

# Silence common harmless warnings
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlinx.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Rhino (JS engine used by the extension sandbox) references desktop-only java.beans /
# javax.script classes that do not exist on Android. R8 fails on them unless silenced.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.**
-keep class org.mozilla.javascript.** { *; }

# Ktor's optional desktop debugger detection references management APIs that
# Android does not provide. This is not used by the Android app.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
