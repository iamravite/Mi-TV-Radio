-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve app models, release/update models, and BuildConfig
-keep class cu.mitvplus.raat.BuildConfig { *; }
-keep class cu.mitvplus.raat.data.model.** { *; }
-keep class cu.mitvplus.raat.data.portal.** { *; }
-keep class cu.mitvplus.raat.data.GitHubReleaseInfo { *; }
-keep class cu.mitvplus.raat.data.AppUpdateUiState { *; }

# Media3 / ExoPlayer HLS & OkHttp DataSource
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class org.jellyfin.media3.** { *; }
-dontwarn org.jellyfin.media3.**

# OkHttp / Okio / Conscrypt optional JVM bindings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**

# Coroutines & DataStore
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# Firebase AI Logic, App Check & reCAPTCHA
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-keep class com.google.android.recaptcha.** { *; }
-dontwarn com.google.android.recaptcha.**
-dontwarn com.google.android.gms.**
-keep class cu.mitvplus.raat.firebase.** { *; }
