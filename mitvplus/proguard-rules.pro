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

# NewPipeExtractor & Mozilla Rhino JS player deobfuscation
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.classfile.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
