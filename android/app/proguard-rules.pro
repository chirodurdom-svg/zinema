# The video engine calls these classes from native code.
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**
# Called from the pages.
-keepclassmembers class app.porda.MainActivity$Bridge { @android.webkit.JavascriptInterface <methods>; }
-keepattributes SourceFile,LineNumberTable
