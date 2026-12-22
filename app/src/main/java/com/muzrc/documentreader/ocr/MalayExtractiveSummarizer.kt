package com.muzrc.documentreader.ocr

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.ln

/**
 * Ringkasan ekstraktif 100% offline untuk dokumen Bahasa Melayu (dan istilah campuran Inggeris):
 * - Membuang kata tugas lazim (stopwords BM & ringkas EN).
 * - Menggunakan stemming imbuhan Bahasa Melayu ringan dengan senarai kata dasar terpelihara
 *   (elak over-stemming perkataan seperti penting, amaran, segera, keputusan).
 * - Memberi keutamaan kepada kekerapan kata dasar, nilai RM, tarikh, peratusan, dan kata tindakan penting.
 * - Mengelakkan ayat berulang (Jaccard overlap) dan mengekalkan urutan bacaan asal.
 */
object MalayExtractiveSummarizer {

    private val malayAndBasicStopwords = setOf(
        // Kata hubung, sendi, tugas & penegas BM
        "yang", "dan", "di", "ke", "dari", "daripada", "untuk", "dengan", "pada", "dalam",
        "ini", "itu", "adalah", "ialah", "akan", "telah", "sudah", "belum", "tidak", "bukan",
        "ada", "tiada", "juga", "atau", "tetapi", "tapi", "kerana", "sebab", "jika", "kalau",
        "apabila", "bila", "seperti", "oleh", "sebagai", "kepada", "terhadap", "antara", "serta",
        "sambil", "supaya", "agar", "namun", "walaupun", "meskipun", "maka", "bahawa", "tersebut",
        "bagi", "hingga", "sehingga", "selepas", "sebelum", "semasa", "ketika", "lebih", "kurang",
        "sangat", "amat", "paling", "sahaja", "saja", "hanya", "semua", "setiap", "beberapa",
        "banyak", "sedikit", "mana", "mengapa", "kenapa", "bagaimana", "siapa", "apa", "iaitu",
        "yakni", "sering", "sentiasa", "masih", "pernah", "dapat", "boleh", "mesti", "harus",
        "pula", "lagi", "pun", "lah", "kah", "tah", "nya", "sini", "situ", "sana", "atas", "bawah",
        "luar", "tanpa", "melalui", "tentang", "mengenai", "menurut", "selain", "kecuali", "walau",
        "kami", "kita", "saya", "aku", "anda", "awak", "kamu", "mereka", "dia", "beliau",
        "satu", "dua", "tiga", "empat", "lima", "para", "pihak", "orang", "hal", "perkara",
        // Stopwords Inggeris asas (dokumen campuran/resit)
        "the", "and", "for", "with", "from", "that", "this", "are", "was", "were", "have",
        "has", "had", "not", "but", "you", "your", "our", "their", "been", "into", "more", "will"
    )

    /**
     * Kata dasar lazim yang tidak wajar dipotong awalan/akhirannya supaya makna tidak rosak.
     */
    private val protectedRootWords = setOf(
        "penting", "amaran", "segera", "senarai", "semak", "sementara", "selamat",
        "setuju", "sedia", "sebut", "perkara", "periksa", "perintah", "peraturan",
        "pengguna", "pekerja", "pegawai", "pejabat", "pelajar", "pembeli", "penjual",
        "mesyuarat", "tarikh", "jumlah", "akaun", "invois", "resit", "notis", "denda",
        "perlu", "mohon", "bayar", "tamat", "akhir", "wajib", "tindak", "hantar",
        "lulus", "lapor", "batal", "putus", "total", "amount", "deadline", "urgent", "notice"
    )

    private val actionKeywordsStemmed = setOf(
        "bayar", "jumlah", "baki", "tarikh", "tamat", "akhir", "wajib", "perlu", "mohon",
        "ohon", "sila", "tindak", "hantar", "lulus", "putus", "utus", "keputus", "lapor",
        "mesyuarat", "penting", "amaran", "notis", "resit", "invois", "akaun", "denda",
        "sah", "batal", "segera", "total", "due", "amount", "paid", "deadline", "urgent", "notice"
    )

    private val rmCueRegex = Regex("\\bRM\\s?\\d", RegexOption.IGNORE_CASE)
    private val receiptTabularRegex = Regex("(?:\\t|\\s{3,}).*(?:RM\\s?\\d|\\d+[.,]\\d{2})\\s*$", RegexOption.IGNORE_CASE)
    private val receiptLabelValueRegex = Regex(
        "^(?:jumlah|total|subjumlah|subtotal|baki|tunai|cukai|sst|gst|diskaun|bayaran|amount|due)\\b[^.!?]{0,45}RM\\s?\\d",
        RegexOption.IGNORE_CASE
    )
    private val dateCueRegex = Regex(
        "\\b\\d{1,2}[/\\-]\\d{1,2}[/\\-](?:19|20)\\d{2}\\b|\\b\\d{1,2}\\s+(?:Januari|Februari|Mac|April|Mei|Jun|Julai|Ogos|September|Oktober|November|Disember)\\b",
        RegexOption.IGNORE_CASE
    )
    private val percentCueRegex = Regex("\\b\\d+(?:\\.\\d+)?%")
    private val pageHeaderRegex = Regex("^---\\s*Halaman\\s+\\d+.*---$", RegexOption.IGNORE_CASE)
    private val wordSplitRegex = Regex("[^\\p{L}\\p{N}]+")
    private val numberedLineRegex = Regex("^\\d+[.)]\\s+.*")
    // Longgarkan sedikit supaya kesilapan huruf kecil OCR selepas noktah masih dipecahkan kepada ayat berasingan
    private val sentenceBoundaryRegex = Regex("(?<=[.!?])\\s+(?=[\\p{L}0-9\"'\\(\\[])")
    private val multiSpaceRegex = Regex("\\s+")

    private val commonAbbrevEndings = listOf(
        "en.", "pn.", "dr.", "prof.", "hj.", "hjh.", "bil.", "no.", "hlm.", "hal.",
        "sdn.", "bhd.", "dll.", "dsb.", "spt.", "jln.", "mr.", "mrs.", "ms.", "rm."
    )

    private data class CandidateSentence(
        val index: Int,
        val text: String,
        val stems: Set<String>,
        val score: Double
    )

    /**
     * Hasilkan ringkasan ekstraktif BM.
     * - Jika [maxSentences] ialah `null` atau `<= 0` (mod Auto), bilangan ayat ditentukan secara
     *   dinamik mengikut jumlah ayat unik dan ambang skor kepentingan relatif.
     * - Jika [maxSentences] diberikan (`>= 1`), bilangan ayat dihadkan kepada nilai tersebut (maks. 15).
     */
    fun summarize(rawText: String, maxSentences: Int? = null): String {
        val manualLimit = maxSentences?.takeIf { it > 0 }?.coerceIn(1, 15)
        val sentences = splitIntoSentences(rawText)
        if (sentences.isEmpty()) return ""
        if (manualLimit != null && sentences.size <= manualLimit) {
            return sentences.joinToString("\n") { "- $it" }
        }
        if (manualLimit == null && sentences.size <= 3) {
            return sentences.joinToString("\n") { "- $it" }
        }

        val sentenceStemsList = sentences.map { tokenizeAndStem(it) }

        val termFreq = mutableMapOf<String, Int>()
        sentenceStemsList.forEach { stems ->
            stems.forEach { stem ->
                termFreq[stem] = (termFreq[stem] ?: 0) + 1
            }
        }
        val maxTf = termFreq.values.maxOrNull()?.toDouble()?.coerceAtLeast(1.0) ?: 1.0

        val candidates = sentences.mapIndexed { idx, sentence ->
            val stems = sentenceStemsList[idx]
            val uniqueStems = stems.toSet()

            val tfScore = if (uniqueStems.isEmpty()) {
                0.0
            } else {
                val sum = uniqueStems.sumOf { (termFreq[it] ?: 0) / maxTf }
                sum / ln(uniqueStems.size + 2.5)
            }

            var cueBonus = 0.0
            if (rmCueRegex.containsMatchIn(sentence)) cueBonus += 0.90
            if (dateCueRegex.containsMatchIn(sentence)) cueBonus += 0.80
            if (percentCueRegex.containsMatchIn(sentence)) cueBonus += 0.45
            val actionMatches = uniqueStems.count { it in actionKeywordsStemmed }
            cueBonus += (actionMatches * 0.25).coerceAtMost(0.75)

            val positionBonus = when (idx) {
                0 -> 0.45
                1 -> 0.20
                else -> 0.0
            }

            val lengthFactor = when {
                sentence.length < 22 -> 0.55
                sentence.length in 35..190 -> 1.10
                sentence.length > 320 -> 0.82
                else -> 1.0
            }

            val totalScore = (tfScore + cueBonus + positionBonus) * lengthFactor
            CandidateSentence(
                index = idx,
                text = sentence,
                stems = uniqueStems,
                score = totalScore
            )
        }

        val sortedCandidates = candidates.sortedByDescending { it.score }
        val uniqueCandidates = mutableListOf<CandidateSentence>()
        for (candidate in sortedCandidates) {
            val isDuplicate = uniqueCandidates.any { picked ->
                jaccardOverlap(picked.stems, candidate.stems) > 0.65
            }
            if (!isDuplicate) {
                uniqueCandidates.add(candidate)
            }
        }

        val selected = if (manualLimit == null) {
            val uniqueCount = uniqueCandidates.size
            if (uniqueCount <= 3) {
                uniqueCandidates
            } else {
                val minCount = minOf(uniqueCount, maxOf(2, ceil(uniqueCount * 0.25).toInt()))
                val maxCount = minOf(uniqueCount, maxOf(minCount, minOf(15, ceil(uniqueCount * 0.45).toInt())))
                val topScore = uniqueCandidates.firstOrNull()?.score ?: 0.0
                val threshold = topScore * 0.55
                val strongCount = if (topScore <= 0.0) {
                    minCount
                } else {
                    uniqueCandidates.count { it.score >= threshold }
                }
                val autoTarget = strongCount.coerceIn(minCount, maxCount)
                uniqueCandidates.take(autoTarget)
            }
        } else {
            val picked = uniqueCandidates.take(manualLimit).toMutableList()
            if (picked.size < manualLimit) {
                for (candidate in sortedCandidates) {
                    if (picked.size >= manualLimit) break
                    if (picked.none { it.index == candidate.index }) {
                        picked.add(candidate)
                    }
                }
            }
            picked
        }

        return selected
            .sortedBy { it.index }
            .joinToString("\n") { "- ${it.text}" }
    }

    internal fun splitIntoSentences(rawText: String): List<String> {
        val result = mutableListOf<String>()
        val cleanedLines = rawText
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !pageHeaderRegex.matches(it) }

        val blocks = mutableListOf<String>()
        val currentParagraph = StringBuilder()

        fun flushParagraph() {
            val txt = currentParagraph.toString().replace(multiSpaceRegex, " ").trim()
            if (txt.isNotEmpty()) blocks.add(txt)
            currentParagraph.clear()
        }

        for (line in cleanedLines) {
            val isBulletOrNumbered = line.startsWith("- ") || line.startsWith("• ") ||
                line.startsWith("* ") || numberedLineRegex.matches(line)
            val looksLikeStandaloneReceiptRow = receiptTabularRegex.containsMatchIn(line) ||
                receiptLabelValueRegex.containsMatchIn(line)

            if (isBulletOrNumbered || looksLikeStandaloneReceiptRow) {
                flushParagraph()
                blocks.add(
                    line.removePrefix("- ")
                        .removePrefix("• ")
                        .removePrefix("* ")
                        .replace(multiSpaceRegex, " ")
                        .trim()
                )
            } else {
                if (currentParagraph.isNotEmpty()) currentParagraph.append(' ')
                currentParagraph.append(line)
                if (line.endsWith('.') || line.endsWith('!') || line.endsWith('?') || line.endsWith(':')) {
                    val lower = line.lowercase(Locale.ROOT)
                    if (commonAbbrevEndings.none { lower.endsWith(it) }) {
                        flushParagraph()
                    }
                }
            }
        }
        flushParagraph()

        for (block in blocks) {
            val rawParts = block.split(sentenceBoundaryRegex)
            val merged = mutableListOf<String>()
            for (part in rawParts) {
                val p = part.trim()
                if (p.isEmpty()) continue
                if (merged.isNotEmpty()) {
                    val prevLower = merged.last().lowercase(Locale.ROOT)
                    if (commonAbbrevEndings.any { prevLower.endsWith(it) }) {
                        merged[merged.lastIndex] = "${merged.last()} $p"
                        continue
                    }
                }
                merged.add(p)
            }
            merged.forEach { sentence ->
                if (sentence.any { it.isLetterOrDigit() } && sentence.length >= 8) {
                    result.add(sentence)
                }
            }
        }

        // Fallback untuk teks sangat pendek (contoh resit ringkas) supaya tidak senyap kosong
        if (result.isEmpty()) {
            cleanedLines.forEach { line ->
                val normalized = line.replace(multiSpaceRegex, " ").trim()
                if (normalized.length >= 3 && normalized.any { it.isLetterOrDigit() }) {
                    result.add(normalized)
                }
            }
        }

        return result
    }

    internal fun tokenizeAndStem(sentence: String): List<String> {
        return sentence
            .lowercase(Locale.ROOT)
            .split(wordSplitRegex)
            .filter { token ->
                token.length >= 3 &&
                    token !in malayAndBasicStopwords &&
                    token.any { it.isLetter() }
            }
            .map { stemMalayWord(it) }
            .filter { it.length >= 3 && it !in malayAndBasicStopwords }
    }

    internal fun stemMalayWord(word: String): String {
        var w = word.lowercase(Locale.ROOT)
        if (w.length <= 4 || w in protectedRootWords) return w

        for (particle in listOf("lah", "kah", "tah", "pun")) {
            if (w.endsWith(particle) && w.length - particle.length >= 4) {
                w = w.dropLast(particle.length)
                break
            }
        }
        if (w in protectedRootWords) return w

        if (w.endsWith("nya") && w.length - 3 >= 4) {
            w = w.dropLast(3)
        }
        if (w in protectedRootWords) return w

        // Semak akhiran dahulu jika baki ialah kata dasar terpelihara (cth: tindakan -> tindak, laporan -> lapor)
        for (suffix in listOf("kan", "an", "i")) {
            if (w.endsWith(suffix) && w.length - suffix.length >= 4) {
                val candidate = w.dropLast(suffix.length)
                if (candidate in protectedRootWords) return candidate
            }
        }

        val prefixes = listOf(
            "menge", "peng", "meng", "peny", "meny", "pem", "mem", "pen", "men",
            "per", "ber", "ter", "di", "ke", "se"
        )
        for (prefix in prefixes) {
            if (w.startsWith(prefix) && w.length - prefix.length >= 4) {
                w = w.removePrefix(prefix)
                break
            }
        }
        if (w in protectedRootWords) return w

        val suffixes = listOf("kan", "an", "i")
        for (suffix in suffixes) {
            if (w.endsWith(suffix) && w.length - suffix.length >= 4) {
                w = w.dropLast(suffix.length)
                break
            }
        }

        return w
    }

    private fun jaccardOverlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.count { it in b }
        val union = a.size + b.size - intersection
        return if (union <= 0) 0.0 else intersection.toDouble() / union.toDouble()
    }
}
