# GameVerse release R8 rules (isMinifyEnabled + isShrinkResources).
# Consumer rules shipped inside the AndroidX/Compose/OkHttp AARs cover
# those libraries; this file only keeps what R8 cannot see: JNI entry
# points resolved by name from C++, the .gvpkg container reader, the
# org.json model contract, and service-loader / reflection surfaces.

# Keep readable stack traces (CrashCapture reports) without keeping code.
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# --- JNI: NativeRuntime -------------------------------------------------
# jni_bridge.cpp exports Java_com_gameverse_app_nativebridge_NativeRuntime_*
# symbols; renaming the class or any external fun breaks every native
# call at runtime. Keep the whole nativebridge package (NativeRuntime
# and GvPkg) exactly as named.
-keep class com.gameverse.app.nativebridge.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# --- .gvpkg container ---------------------------------------------------
# GvPkg.Header fields mirror the binary formatVersion 2 header; kept
# above via nativebridge. Its nested data class is named explicitly so
# a future package move cannot silently drop the keep.
-keep class com.gameverse.app.nativebridge.GvPkg { *; }
-keep class com.gameverse.app.nativebridge.GvPkg$Header { *; }

# --- JSON models --------------------------------------------------------
# Server/persisted JSON is parsed manually with org.json (framework
# class, not in the APK) into data.model types via fromJson companions.
# Keys are string literals so renaming would technically be safe, but
# the model names/fields are the wire contract shared with the backend
# and cloud saves — keep them stable and debuggable.
-keep class org.json.** { *; }
-keep class com.gameverse.app.data.model.** { *; }
-keepclassmembers class com.gameverse.app.data.model.** {
    public static ** fromJson(org.json.JSONObject);
}
# Enums persisted/compared by name (settings, destinations, filters).
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Activities ---------------------------------------------------------
# Manifest keeps these, but name them explicitly: MainActivity is the
# deep-link entry (gameverse://game/<id>) and GameActivity is started
# by explicit class from the shell.
-keep class com.gameverse.app.MainActivity { *; }
-keep class com.gameverse.app.game.GameActivity { *; }

# --- Compose ------------------------------------------------------------
# Compose runtime/AAR consumer rules handle most of this. Keep the
# runtime's snapshot/state internals that are reached reflectively and
# silence warnings for optional platform APIs.
-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**
-dontwarn androidx.lifecycle.**
-dontwarn androidx.activity.**

# --- Baseline Profile ---------------------------------------------------
-keep class androidx.profileinstaller.** { *; }
-dontwarn androidx.profileinstaller.**

# --- Coroutines ---------------------------------------------------------
# Main dispatcher is loaded via ServiceLoader; keep its factory.
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keepclassmembers class kotlinx.coroutines.internal.MainDispatcherFactory {
    *** INSTANCE;
}
-keepclassmembers class kotlinx.coroutines.CoroutineExceptionHandler { *; }
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**

# --- Koin ---------------------------------------------------------------
# DI graph is declared in code (no annotation processing), but Koin
# resolves some definitions reflectively by class.
-keep class org.koin.** { *; }
-dontwarn org.koin.**

# --- WebRTC -------------------------------------------------------------
# libwebrtc's Java API is called from native code by name.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# --- OkHttp / Okio ------------------------------------------------------
# AAR consumer rules cover the API; these are the documented extras.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# --- Misc optional-API warnings ----------------------------------------
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
-dontwarn sun.misc.**
