# Document-Reader ProGuard / R8 Rules
# Peraturan khusus ML Kit, PDFBox-Android, Room, BYOK & Kemas Kini ditambah mengikut fasa.

-keepattributes SourceFile,LineNumberTable

# Fasa 1: ML Kit Text Recognition v2 & Document Scanner
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.vision.documentscanner.** { *; }
-dontwarn com.google.mlkit.**

# Fasa 3: PDFBox-Android
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn org.bouncycastle.**

# Fasa 4: Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.muzrc.documentreader.data.local.** { *; }

# Fasa 5: BYOK AI & Keystore
-keep class com.muzrc.documentreader.ai.** { *; }

# Fasa 6: Semakan Kemas Kini Manual
-keep class com.muzrc.documentreader.update.** { *; }
