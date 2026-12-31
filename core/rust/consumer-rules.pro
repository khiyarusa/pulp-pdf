# UniFFI + JNA keep rules (generated Kotlin bindings call into libpulp_core.so through JNA).
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class dev.pumpkinlabs.pulp.core.rust.** { *; }
-dontwarn java.awt.**
