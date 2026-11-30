# Mi TV (FireTV) - R8 / ProGuard Rules

# Preserve Kotlin metadata, annotations and Compose @Immutable/@Stable models
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @androidx.compose.runtime.Immutable *;
}
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

# Protect WebView JavascriptInterface bridge (YouTube embed error fallback)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class cu.mtw.raat.ui.components.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Data models, repositories (SharedPreferences), and auto-updater
-keep class cu.mtw.raat.data.model.** { *; }
-keepclassmembers class cu.mtw.raat.data.repository.** { *; }
-keep class cu.mtw.raat.updater.** { *; }

# Keep ViewModels referenced dynamically via Compose viewModel()
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}

# OkHttp / Okio optional platform warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3 / ExoPlayer HLS & OkHttpDataSource
-dontwarn androidx.media3.**
-keep class androidx.media3.datasource.okhttp.** { *; }
-keep class androidx.media3.exoplayer.hls.** { *; }
