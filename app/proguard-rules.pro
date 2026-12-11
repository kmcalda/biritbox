# BiritBox is currently a debug/sideload app. Keep this file for release builds.

# NewPipeExtractor uses Rhino for YouTube player signature handling.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
