# Mi Radio (Apklis) - R8 / ProGuard Rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @androidx.compose.runtime.Immutable *;
}
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

-keep class cu.mrw.raat.data.model.** { *; }
-keepclassmembers class cu.mrw.raat.data.repository.** { *; }
-keep class cu.mrw.raat.updater.** { *; }
-keep class cu.mrw.raat.notifications.** { *; }

-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-dontwarn androidx.media3.**
-keep class androidx.media3.datasource.okhttp.** { *; }
-keep class androidx.media3.exoplayer.hls.** { *; }

# Firebase Messaging & Firestore
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
