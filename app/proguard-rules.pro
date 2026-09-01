# ClipStack R8 / ProGuard configuration.

# Keep line numbers so Play Console crash reports stay readable, but hide the
# original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Annotations are needed by reflection-based libraries below.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# ---------------------------------------------------------------------------
# Koin — resolves dependencies reflectively by type.
# ---------------------------------------------------------------------------
-keep class org.koin.** { *; }
-keepclassmembers class * {
    public <init>(...);
}

# ---------------------------------------------------------------------------
# Media3 (ExoPlayer / Transformer) — instantiates renderers and codecs by name.
# ---------------------------------------------------------------------------
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ---------------------------------------------------------------------------
# Google Generative AI client — kotlinx.serialization models.
# ---------------------------------------------------------------------------
-keep class com.google.ai.client.generativeai.** { *; }
-dontwarn com.google.ai.client.generativeai.**

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.clipstack.**$$serializer { *; }
-keepclassmembers class com.example.clipstack.** {
    *** Companion;
}

# ---------------------------------------------------------------------------
# Google Play Billing.
# ---------------------------------------------------------------------------
-keep class com.android.billingclient.api.** { *; }
-dontwarn com.android.billingclient.**

# ---------------------------------------------------------------------------
# Vosk on-device speech recognition — loaded through JNI.
# ---------------------------------------------------------------------------
-keep class org.vosk.** { *; }
-dontwarn org.vosk.**
-keep class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**

# ---------------------------------------------------------------------------
# Domain models — persisted as JSON via reflection-free code, but kept so field
# names stay stable across releases for saved projects.
# ---------------------------------------------------------------------------
-keep class com.example.clipstack.domain.** { *; }

# ---------------------------------------------------------------------------
# Kotlin coroutines.
# ---------------------------------------------------------------------------
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ---------------------------------------------------------------------------
# OkHttp / Okio (transitive via the Generative AI client).
# ---------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
