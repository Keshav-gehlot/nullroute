# WorkManager instantiates workers reflectively.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# Keep C++20 NDK JNI bridge class and native method names intact under R8 minify/obfuscation.
-keep class io.github.keshavgehlot.nullroute.ndk.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Page scripts call these by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve Credential Manager & Google ID runtime metadata classes.
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
