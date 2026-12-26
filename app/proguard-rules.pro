-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn org.jspecify.**
-dontwarn com.google.re2j.**
# ML Kit finds its parts by name and makes them with an empty constructor, which its own rules do not ask to be kept.
# Without it translation, scanned pages and handwriting fail, and only in the version people install.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
# The offline voice: its native half looks these up by name.
-keep class ai.onnxruntime.** { *; }
