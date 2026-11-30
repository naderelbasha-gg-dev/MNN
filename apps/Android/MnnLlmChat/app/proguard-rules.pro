# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# --- Hardening keep rules (release builds only) -------------------------------------------
# Native entry points
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
# App, runtime and download code that is reached through reflection or JNI
-keep class com.alibaba.mnnllm.** { *; }
-keep class com.alibaba.mls.** { *; }
-keep class com.alibaba.mnn.** { *; }
-keep class org.koin.** { *; }
-keep class io.ktor.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class **$$serializer { *; }
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, SourceFile, LineNumberTable
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keepclassmembers,allowobfuscation class * { @com.google.gson.annotations.SerializedName <fields>; }
-keep class timber.log.** { *; }
-keep class com.jaredrummler.android.device.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn io.netty.**
-dontwarn org.conscrypt.**
# JVM-only classes referenced by ktor server code paths that never run on Android (R8 missing-class fix)
-dontwarn java.lang.management.**
-dontwarn com.sun.nio.file.**
-dontwarn reactor.blockhound.**
