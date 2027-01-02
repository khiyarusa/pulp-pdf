# Pulp v2 release rules.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Rust core: UniFFI-generated Kotlin bindings + JNA reflection.
-keep class dev.pumpkinlabs.pulp.core.rust.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# PDFBox-Android (studio page operations, forms, flattening and compression).
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn javax.**
-dontwarn java.awt.**

# Keep enum valueOf/values used by persistence.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
