# Mi TV (Apklis) - R8 / ProGuard Rules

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

# Data models, repositories (SharedPreferences), auto-updater, and push service
-keep class cu.mtw.raat.data.model.** { *; }
-keepclassmembers class cu.mtw.raat.data.repository.** { *; }
-keep class cu.mtw.raat.updater.** { *; }
-keep class cu.mtw.raat.notifications.** { *; }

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

# Firebase Messaging & Firestore
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# Coil SVG / AndroidSVG (used heavily for channel country logos in release APK)
-keep class com.caverock.androidsvg.** { *; }
-dontwarn com.caverock.androidsvg.**
-keep class coil.decode.SvgDecoder** { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**
