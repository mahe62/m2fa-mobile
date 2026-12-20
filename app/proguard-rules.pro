# Strip debug logging in release builds (PRD S-04 / NFR Privacy)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
    public static int e(...);
}

# Keep Room schema/entities intact
-keep class * extends androidx.room.RoomDatabase
-dontwarn javax.annotation.**
