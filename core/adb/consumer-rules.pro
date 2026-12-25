# Keep libadb-android, Shizuku, Conscrypt TLSv1.3, SPAKE2 JNI, and BouncyCastle for R8 release builds
-keep class io.github.muntashirakon.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.bouncycastle.** { *; }
-keepclassmembers class * {
    native <methods>;
}
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn io.github.muntashirakon.**
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**
