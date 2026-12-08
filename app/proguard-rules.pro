# Official Release R8 Rules for Purrsi
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# Audit M2 (v13.2): the old blanket `-keep class com.purrsi.** { *; }` disabled R8 entirely for app code.
# Now R8 may SHRINK (drop unused code) and OPTIMIZE (inline, devirtualize) our classes, while names stay
# intact (no obfuscation) so crash traces in DexDiagLog / GitHub telemetry remain readable without a mapping
# file. Safe because the app uses no reflection (verified) and enums persist explicit `id` strings, not names.
# Manifest components (activities/services/receivers/provider) are kept automatically by AAPT2 rules.
-keep,allowshrinking,allowoptimization class com.purrsi.** { *; }

# Keep Coroutines MainDispatcherFactory & ExceptionHandler ServiceLoader providers
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory {
    public <init>();
    public *;
}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler {
    public <init>();
    public *;
}

# Keep AndroidX App Startup, Lifecycle, CoreComponentFactory, FileProvider & ProfileInstaller
-keep class androidx.core.app.CoreComponentFactory { public <init>(); *; }
-keep class androidx.core.content.FileProvider { public <init>(); *; }
-keep class androidx.startup.** { public <init>(); *; }
-keep class * implements androidx.startup.Initializer { public <init>(); *; }
-keep class androidx.lifecycle.ProcessLifecycleInitializer { public <init>(); *; }

# OkHttp / Okio platform reflection warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# v13.14: Vosk offline speech uses JNA (reflection + native callbacks)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# v13.14: ML Kit loads these by name from manifest meta-data (datatransport backend + component registrars)
-keep class com.google.android.datatransport.cct.CctBackendFactory { <init>(); }
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-dontwarn com.google.android.datatransport.**

# v14.0: Tesseract4Android — JNI reads/writes Java fields (mNativeData…) and calls back (ProgressNotifier)
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-dontwarn com.googlecode.tesseract.android.**
-dontwarn com.googlecode.leptonica.android.**
