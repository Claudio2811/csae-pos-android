# ===================================================================
# CSAE POS — R8 / ProGuard rules (F60b 2026-08-18) — MINIMAL
# ===================================================================
# Reduccion agresiva. Solo las reglas estrictamente necesarias.
# Las reglas detalladas estan comentadas abajo como referencia; las
# activamos solo si R8 reporta clases faltantes.
# ===================================================================

# Atributos para stack traces legibles
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- Kotlinx Serialization (CRITICO: si no, la app crashea al parsear JSON) ---
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,InnerClasses
-keep,includedescriptorclasses class cl.csae.mobile.**$$serializer { *; }
-keepclassmembers class cl.csae.mobile.** {
    *** Companion;
}
-keepclasseswithmembers class cl.csae.mobile.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# --- Retrofit + OkHttp ---
-keepattributes Signature, Exceptions
-keepclasseswithmembers,includedescriptorclasses class * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# --- Hilt / Dagger ---
-keep,allowobfuscation @dagger.hilt.android.lifecycle.HiltViewModel class *
-keep,allowobfuscation @dagger.hilt.android.HiltAndroidApp class *
-keep class dagger.hilt.android.internal.managers.** { *; }
-keep class hilt_aggregated_deps.** { *; }
-keep class * extends androidx.lifecycle.ViewModel { *; }
-keepclassmembers class * {
    @dagger.* <methods>;
    @javax.inject.* <fields>;
}

# --- WorkManager + HiltWorker ---
-keep class * extends androidx.work.Worker
-keep class * extends androidx.work.CoroutineWorker
-keep class * extends androidx.work.ListenableWorker
-keep class androidx.hilt.work.HiltWorkerFactory { *; }

# --- Compose (necesario para @Preview, @Composable runtime) ---
-keep class androidx.compose.runtime.** { *; }
-keep class androidx.compose.ui.tooling.** { *; }

# --- CameraX ---
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# --- ML Kit + ZXing ---
-keep class com.google.mlkit.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# --- Room ---
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# --- EncryptedSharedPreferences / Tink ---
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# --- ProblemDetails (RFC 7807) ---
-keep class cl.csae.mobile.data.api.ProblemDetails { *; }

# --- DataStore ---
-keep class androidx.datastore.preferences.protobuf.** { *; }

# --- ServiceLocator (legacy, modo kiosko) ---
-keep class cl.csae.mobile.di.ServiceLocator { *; }
-keep class cl.csae.mobile.di.ServiceLocator$* { *; }

# --- Dontwarn varios ---
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**
