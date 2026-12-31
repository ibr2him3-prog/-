# Keep Firestore data models and alarm records intact under R8/ProGuard
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class com.example.data.NoteItem {
    *;
}
-keepclassmembers class com.example.notifications.LocalAlarmRecord {
    *;
}

# Remove verbose debug/info log calls from release builds
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

# Obscure original source filenames if stack trace line numbers are preserved
-renamesourcefileattribute SourceFile
