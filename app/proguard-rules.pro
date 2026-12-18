# Pulp release rules. R8 minification is disabled for the alpha release; keep these rules as a
# starting point when shrinking is enabled after device verification.
-keep class io.legere.pdfiumandroid.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.googlecode.tesseract.** { *; }
-keep class com.googlecode.leptonica.** { *; }
-dontwarn javax.**
-dontwarn java.awt.**
