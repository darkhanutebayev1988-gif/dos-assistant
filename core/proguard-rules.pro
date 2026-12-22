# Vosk + JNA: native bindings resolved reflectively by JNA; keep everything.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn java.awt.*
-dontwarn com.sun.jna.**
# AIDL / IPC stubs
-keep class kz.utebayev.offlineassistant.ipc.** { *; }
# Keep crash traces readable
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keep class kz.utebayev.offlineassistant.core.llm.NativeLlm { *; }
