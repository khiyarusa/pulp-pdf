# Pulp v2 release rules.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Rust core: UniFFI-generated Kotlin bindings + JNA reflection.
-keep class dev.pumpkinlabs.pulp.core.rust.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# Keep enum valueOf/values used by persistence.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
