# XiaomiTool China R8 / ProGuard rules

# Preserve line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# DataStore Preferences
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# OkHttp / Okio / Conscrypt / libadb / BouncyCastle (CRITICAL for TLSv1.3 & SPAKE2 JNI)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn io.github.muntashirakon.**
-keep class io.github.muntashirakon.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.bouncycastle.** { *; }
-keepclassmembers class * {
    native <methods>;
}

# Hilt / Dagger reflection safety
-keep class dagger.hilt.** { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# AIDL shell-uid server IPC interfaces
-keep class io.github.intelgigabyte.xiaomitool.core.server.** { *; }
-keep interface io.github.intelgigabyte.xiaomitool.core.server.** { *; }
