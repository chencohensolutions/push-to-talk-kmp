# ML Kit's code scanner (the enrollment QR code) finds its component registrars by name and makes them by reflection:
# without their constructors it logs NoSuchMethodException and the scanner doesn't start (as in journal-client-kmp).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.**.*Registrar { <init>(); }

# libsignal's Rust code calls back into its Java classes by name (@CalledFromNative): stores, records, exceptions.
-keep class org.signal.libsignal.** { *; }
-keep interface org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**
# Our libsignal stores are called from native code through libsignal's interfaces.
-keep class com.chencohen.ptt.crypto.SignalStore { *; }

# LiteRT from Google Play services (Silero, and Your picture's face models, 2026-11-24): its factory is made by
# reflection, so R8 must keep it.
-keep class com.google.android.gms.tflite.** { *; }
-keep class org.tensorflow.lite.** { *; }

# The QNN bridge's native methods are found by name (missed pushes as text, QnnTransducer).
-keepclasseswithmembernames class com.chencohen.ptt.speech.QnnTransducer { native <methods>; }

# LiteRT's Kotlin API (the NPU path, LiteRtNpuTransducer): its native side makes these classes and exceptions by name.
-keep class com.google.ai.edge.litert.** { *; }
# Its own downloading of NPU libraries (BuiltinNpuAcceleratorProvider, AiPackModelProvider) isn't used, and what that
# needs isn't here.
-dontwarn com.google.android.play.core.aipacks.**
-dontwarn com.google.common.util.concurrent.**
-dontwarn com.google.ai.edge.litert.**
