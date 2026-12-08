# ---- kotlinx.serialization (the library also ships its own rules; these cover our models)
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**

-keepclassmembers @kotlinx.serialization.Serializable class com.jaybharti.vocabwall.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class com.jaybharti.vocabwall.**
-keep class <1>$$serializer { *; }
-keepclassmembers class com.jaybharti.vocabwall.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- Room (generated *_Impl classes are created reflectively)
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# ---- WorkManager instantiates workers reflectively
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ---- security-crypto / Tink: compile-only annotations and optional deps referenced by Tink
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.api.client.http.**
-dontwarn org.joda.time.**

# ---- OkHttp / Okio optional TLS providers
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
