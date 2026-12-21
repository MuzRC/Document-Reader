package com.muzrc.documentreader.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Menyusun hasil OCR mengikut kedudukan Bounding Box:
 * - Mod Kolum / Artikel: mengekalkan aliran perenggan & kolum bacaan.
 * - Mod Jadual / Resit: menghimpunkan baris pada jaluran paksi-Y yang sama
 *   dan menyusunnya dari kiri ke kanan dengan jarak kolum yang kemas.
 */
object BoundingBoxLayoutSorter {

    fun formatColumnArticle(
        blocks: List<OcrBlock>,
        pageIndex: Int,
        imageWidth: Int
    ): FormattedOcrOutput {
        if (blocks.isEmpty()) return FormattedOcrOutput("", emptyList())

        val sortedBlocks = sortBlocksForReadingOrder(blocks, imageWidth)
        val builder = StringBuilder()
        val spans = mutableListOf<HighlightedWordSpan>()

        sortedBlocks.forEachIndexed { blockIdx, block ->
            val lines = sortLinesInBlock(block.lines)
            if (lines.isEmpty()) return@forEachIndexed

            if (builder.isNotEmpty() && blockIdx > 0) {
                builder.append("\n\n")
            }

            lines.forEachIndexed { lineIdx, line ->
                if (lineIdx > 0) builder.append("\n")
                appendLineWords(builder, spans, line, pageIndex)
            }
        }

        return FormattedOcrOutput(
            text = builder.toString().trim(),
            lowConfidenceSpans = spans
        )
    }

    fun formatTableReceipt(
        lines: List<OcrLine>,
        pageIndex: Int
    ): FormattedOcrOutput {
        if (lines.isEmpty()) return FormattedOcrOutput("", emptyList())

        val linesWithBox = lines.filter { it.boundingBox != null }
        val linesWithoutBox = lines.filter { it.boundingBox == null }

        val heights = linesWithBox
            .mapNotNull { it.boundingBox?.height }
            .filter { it > 0 }
            .sorted()
        val medianHeight = if (heights.isEmpty()) 24f else heights[heights.size / 2].toFloat()

        // Susun semua baris ikut centerY terlebih dahulu untuk membentuk jaluran (Y-band)
        val preSorted = linesWithBox.sortedWith(
            compareBy<OcrLine> { it.boundingBox!!.centerY }
                .thenBy { it.boundingBox!!.left }
        )

        val bands = mutableListOf<MutableList<OcrLine>>()
        for (line in preSorted) {
            val box = line.boundingBox!!
            var placed = false

            for (band in bands) {
                val bandAvgCenterY = band.map { it.boundingBox!!.centerY }.average().toFloat()
                val bandAvgHeight = band.map { it.boundingBox!!.height }.average().toFloat()
                val tolerance = max(medianHeight * 0.52f, min(bandAvgHeight, box.height.toFloat()) * 0.55f)

                val overlapsVertically = band.any { existing ->
                    val eb = existing.boundingBox!!
                    val overlap = min(eb.bottom, box.bottom) - max(eb.top, box.top)
                    val minH = min(eb.height, box.height).coerceAtLeast(1)
                    overlap.toFloat() / minH.toFloat() >= 0.45f
                }

                if (abs(box.centerY - bandAvgCenterY) <= tolerance || overlapsVertically) {
                    band.add(line)
                    placed = true
                    break
                }
            }

            if (!placed) {
                bands.add(mutableListOf(line))
            }
        }

        // Susun jaluran dari atas ke bawah, dan item dalam setiap jaluran dari kiri ke kanan
        val orderedBands = bands
            .sortedBy { band -> band.map { it.boundingBox!!.top }.minOrNull() ?: 0 }
            .map { band -> band.sortedBy { it.boundingBox!!.left } }

        val builder = StringBuilder()
        val spans = mutableListOf<HighlightedWordSpan>()

        orderedBands.forEachIndexed { bandIdx, band ->
            if (bandIdx > 0) builder.append("\n")
            band.forEachIndexed { itemIdx, line ->
                if (itemIdx > 0) {
                    val prevRight = band[itemIdx - 1].boundingBox!!.right
                    val curLeft = line.boundingBox!!.left
                    val gap = curLeft - prevRight
                    // Jarak besar menandakan kolum berasingan (contoh item dan harga pada resit)
                    if (gap > medianHeight * 1.35f) {
                        builder.append("   ")
                    } else {
                        builder.append(" ")
                    }
                }
                appendLineWords(builder, spans, line, pageIndex)
            }
        }

        if (linesWithoutBox.isNotEmpty()) {
            linesWithoutBox.forEach { line ->
                if (builder.isNotEmpty()) builder.append("\n")
                appendLineWords(builder, spans, line, pageIndex)
            }
        }

        return FormattedOcrOutput(
            text = builder.toString().trim(),
            lowConfidenceSpans = spans
        )
    }

    private fun sortBlocksForReadingOrder(
        blocks: List<OcrBlock>,
        imageWidth: Int
    ): List<OcrBlock> {
        val withBoxes = blocks.filter { it.boundingBox != null }
        val withoutBoxes = blocks.filter { it.boundingBox == null }
        if (withBoxes.size <= 1) return withBoxes + withoutBoxes

        // Kesan susunan dua kolum mudah apabila imej mempunyai blok jelas di kiri dan kanan
        val effectiveWidth = if (imageWidth > 0) {
            imageWidth.toFloat()
        } else {
            (withBoxes.maxOfOrNull { it.boundingBox!!.right } ?: 1000).toFloat()
        }
        val midX = effectiveWidth * 0.5f

        val fullWidthHeaderBlocks = mutableListOf<OcrBlock>()
        val leftCol = mutableListOf<OcrBlock>()
        val rightCol = mutableListOf<OcrBlock>()

        for (block in withBoxes) {
            val box = block.boundingBox!!
            val crossesMid = box.left < midX * 0.88f && box.right > midX * 1.12f
            if (crossesMid) {
                fullWidthHeaderBlocks.add(block)
            } else if (box.centerX < midX) {
                leftCol.add(block)
            } else {
                rightCol.add(block)
            }
        }

        val hasTrueTwoColumns = leftCol.size >= 2 && rightCol.size >= 2 &&
            leftCol.any { lb ->
                val lBox = lb.boundingBox!!
                rightCol.any { rb ->
                    val rBox = rb.boundingBox!!
                    min(lBox.bottom, rBox.bottom) - max(lBox.top, rBox.top) > 0
                }
            }

        if (hasTrueTwoColumns) {
            val topThreshold = min(
                leftCol.minOf { it.boundingBox!!.top },
                rightCol.minOf { it.boundingBox!!.top }
            )
            val topHeaders = fullWidthHeaderBlocks
                .filter { it.boundingBox!!.top <= topThreshold }
                .sortedBy { it.boundingBox!!.top }
            val bottomFooters = fullWidthHeaderBlocks
                .filter { it.boundingBox!!.top > topThreshold }
                .sortedBy { it.boundingBox!!.top }

            return topHeaders +
                leftCol.sortedBy { it.boundingBox!!.top } +
                rightCol.sortedBy { it.boundingBox!!.top } +
                bottomFooters +
                withoutBoxes
        }

        // Lalai: susun dari atas ke bawah; jika dua blok bertindih paksi-Y > 50%, dahulukan kiri
        return withBoxes.sortedWith { a, b ->
            val ba = a.boundingBox!!
            val bb = b.boundingBox!!
            val overlapY = min(ba.bottom, bb.bottom) - max(ba.top, bb.top)
            val minH = min(ba.height, bb.height).coerceAtLeast(1)
            if (overlapY.toFloat() / minH.toFloat() >= 0.5f) {
                ba.left.compareTo(bb.left)
            } else {
                ba.top.compareTo(bb.top)
            }
        } + withoutBoxes
    }

    private fun sortLinesInBlock(lines: List<OcrLine>): List<OcrLine> {
        if (lines.size <= 1) return lines
        return lines.sortedWith { a, b ->
            val ba = a.boundingBox
            val bb = b.boundingBox
            if (ba == null || bb == null) return@sortedWith 0
            val overlapY = min(ba.bottom, bb.bottom) - max(ba.top, bb.top)
            val minH = min(ba.height, bb.height).coerceAtLeast(1)
            if (overlapY.toFloat() / minH.toFloat() >= 0.5f) {
                ba.left.compareTo(bb.left)
            } else {
                ba.top.compareTo(bb.top)
            }
        }
    }

    private fun appendLineWords(
        builder: StringBuilder,
        spans: MutableList<HighlightedWordSpan>,
        line: OcrLine,
        pageIndex: Int
    ) {
        if (line.words.isEmpty()) {
            builder.append(line.text.trim())
            return
        }

        val orderedWords = line.words.sortedBy { it.boundingBox?.left ?: Int.MAX_VALUE }
        orderedWords.forEachIndexed { idx, word ->
            val clean = word.text.trim()
            if (clean.isEmpty()) return@forEachIndexed
            if (idx > 0 && builder.isNotEmpty() && !builder.endsWith("\n") && !builder.endsWith(" ")) {
                builder.append(" ")
            }
            val start = builder.length
            builder.append(clean)
            val end = builder.length
            if (word.isLowConfidence) {
                spans.add(
                    HighlightedWordSpan(
                        start = start,
                        end = end,
                        word = word,
                        pageIndex = pageIndex
                    )
                )
            }
        }
    }
}
