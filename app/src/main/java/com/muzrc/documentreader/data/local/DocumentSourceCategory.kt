package com.muzrc.documentreader.data.local

enum class DocumentSourceCategory(
    val key: String,
    val label: String
) {
    ALL("ALL", "Semua"),
    SCAN("SCAN", "Imbasan"),
    GALLERY("GALLERY", "Galeri"),
    PDF("PDF", "PDF");

    companion object {
        fun inferKeyFromSourceLabel(sourceLabel: String): String {
            val lower = sourceLabel.lowercase()
            return when {
                lower.contains("pdf") -> PDF.key
                lower.contains("galeri") -> GALLERY.key
                else -> SCAN.key
            }
        }

        fun fromKey(key: String): DocumentSourceCategory {
            return entries.firstOrNull { it.key == key } ?: SCAN
        }
    }
}
