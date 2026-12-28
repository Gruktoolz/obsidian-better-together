# R8 only drops what nothing reaches: Compose, AndroidX and Kotlin code the
# launcher never calls. Classes that native code or the Java engine reach by
# name (JNI FindClass/RegisterNatives, callbacks from LWJGL and the JVM) are
# kept whole, with their names.

# Readable stack traces in diagnostics and tombstones; no renaming at all, so
# no name that JNI looks up can change.
-dontobfuscate

# The launcher, the Rust bridge (NativeBridge, ObsidianNativeActivity) and the
# Java engine's Android side.
-keep class dev.obsidianreborn.android.** { *; }
-keep class dev.obsidian.uikit.** { *; }

# Called from the Java engine's native libraries (pojavexec, LWJGL, the JVM
# launcher) by their fixed names.
-keep class org.lwjgl.** { *; }
-keep class com.movtery.** { *; }
-keep class com.oracle.dalvik.** { *; }
-keep class com.bytedance.** { *; }

-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# obsidian:hook controles-perfiles - the editor finds its fonts by name in R.
-keep class dev.obsidianreborn.android.R$font { *; }
