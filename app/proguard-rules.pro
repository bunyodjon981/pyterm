# Keep Chaquopy runtime and Python-to-Kotlin callback interfaces intact in APK release builds
-keep class com.chaquo.python.** { *; }
-keep interface com.example.core.PyTextCallback { *; }
-keep interface com.example.core.PyBoolCallback { *; }
-keep interface com.example.core.PyShellCallback { *; }
-keep class * implements com.example.core.PyTextCallback { *; }
-keep class * implements com.example.core.PyBoolCallback { *; }
-keep class * implements com.example.core.PyShellCallback { *; }

# Keep OkHttp TLS/networking classes
-dontwarn okhttp3.**
-dontwarn okio.**

# Keep Firestore data models
-keep class com.example.core.UserAccount { *; }
-keep class com.example.core.Announcement { *; }
-keep class com.example.core.PublishedPackage { *; }
-keepattributes Signature,RuntimeVisibleAnnotations,*Annotation*

