# kotlinx.serialization keeps generated serializers via its bundled rules.
# Ktor uses SLF4J optionally.
-dontwarn org.slf4j.**

# Release builds drop verbose, debug and info logging, so nothing typed or looked up ends up in
# the system log. Warnings and errors (without personal data) stay for crash reports.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
