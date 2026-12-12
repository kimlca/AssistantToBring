# Project-specific R8 rules go here.

# Strip debug and verbose logging from release builds, so nothing logged
# while developing can reach logcat on a user's phone.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
