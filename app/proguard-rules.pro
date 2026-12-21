# Document-Reader ProGuard / R8 Rules
# Peraturan khusus ML Kit, PDFBox-Android, Room & BYOK ditambah mengikut fasa.

-keepattributes SourceFile,LineNumberTable

# Fasa 1: ML Kit Text Recognition v2 & Document Scanner
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.vision.documentscanner.** { *; }
-dontwarn com.google.mlkit.**
