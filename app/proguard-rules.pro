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

# Preserve useful release crash diagnostics.
-keepattributes SourceFile,LineNumberTable

# Do not keep all application classes. Activities are kept by the manifest rules.
# The app does not use reflection, serialization or JNI, so R8 may obfuscate
# application code. Library shrinking and resource shrinking remain enabled.
# Keep enum helpers only if reflection-based lookup is added later.
#-keepclassmembers enum com.gusndem.gta5tools.** {
#  public static **[] values();
#  public static ** valueOf(java.lang.String);
#}
