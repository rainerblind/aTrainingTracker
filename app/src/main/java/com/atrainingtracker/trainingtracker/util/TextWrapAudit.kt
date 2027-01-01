/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.util

/**
 * Pure-Kotlin line-wrap audit helper used by Compose layout verification to detect unintended
 * mid-word and single-character orphan breaks in space-delimited scripts while permitting normal
 * script-natural wraps in Japanese and CJK ideographic/syllabic text (`ATT-11004`).
 */
object TextWrapAudit {

    private const val HALFWIDTH_KATAKANA_START = 0xFF65
    private const val HALFWIDTH_KATAKANA_END = 0xFF9F

    private val CJK_SCRIPTS: Set<Character.UnicodeScript> = setOf(
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.BOPOMOFO
    )

    private val CJK_BLOCKS: Set<Character.UnicodeBlock?> = setOf(
        Character.UnicodeBlock.HIRAGANA,
        Character.UnicodeBlock.KATAKANA,
        Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS,
        Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_C,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_D,
        Character.UnicodeBlock.CJK_COMPATIBILITY,
        Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
        Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS_SUPPLEMENT,
        Character.UnicodeBlock.CJK_COMPATIBILITY_FORMS,
        Character.UnicodeBlock.CJK_RADICALS_SUPPLEMENT,
        Character.UnicodeBlock.KANGXI_RADICALS
    )

    /** Represents a rendered line slice `[start, visibleEnd)` within a multi-line string. */
    data class LineSpan(val start: Int, val visibleEnd: Int)

    /** Describes a detected mid-word or orphan character break across two adjacent rendered lines. */
    data class MidWordWrapBreak(
        val prevLine: String,
        val nextLine: String,
        val boundaryIndex: Int
    )

    /**
     * Returns `true` when [codePoint] belongs to a CJK / Japanese script or block that naturally
     * wraps across lines without ASCII spaces (Hiragana, Katakana, Han/Kanji + Extensions,
     * Bopomofo, Halfwidth Katakana, or prolonged sound marks `ー`/`ｰ`).
     */
    fun isCjkLineBreakableCodePoint(codePoint: Int): Boolean {
        val script = Character.UnicodeScript.of(codePoint)
        val block = Character.UnicodeBlock.of(codePoint)
        return script in CJK_SCRIPTS ||
            block in CJK_BLOCKS ||
            codePoint in HALFWIDTH_KATAKANA_START..HALFWIDTH_KATAKANA_END
    }

    /**
     * Inspects consecutive rendered [lines] of [text] and returns the first soft line break where
     * adjacent code points are letters in space-delimited (non-CJK) scripts, or `null` if clean.
     */
    fun findFirstMidWordWrap(text: String, lines: List<LineSpan>): MidWordWrapBreak? =
        if (lines.size < 2 || text.isEmpty()) {
            null
        } else {
            (0 until lines.size - 1).firstNotNullOfOrNull { lineIdx ->
                checkBoundaryBreak(text, lines[lineIdx], lines[lineIdx + 1])
            }
        }

    private fun checkBoundaryBreak(
        text: String,
        current: LineSpan,
        next: LineSpan
    ): MidWordWrapBreak? {
        val lineEnd = current.visibleEnd
        val nextStart = next.start
        var violation: MidWordWrapBreak? = null
        if (lineEnd == nextStart && lineEnd in 1 until text.length) {
            val prevCp = Character.codePointBefore(text, lineEnd)
            val nextCp = Character.codePointAt(text, lineEnd)
            if (isSpaceDelimitedWordBreak(prevCp, nextCp)) {
                val prevStart = current.start.coerceIn(0, lineEnd)
                val nextLineEnd = next.visibleEnd.coerceIn(nextStart, text.length)
                violation = MidWordWrapBreak(
                    prevLine = text.substring(prevStart, lineEnd),
                    nextLine = text.substring(nextStart, nextLineEnd),
                    boundaryIndex = lineEnd
                )
            }
        }
        return violation
    }

    private fun isSpaceDelimitedWordBreak(prevCodePoint: Int, nextCodePoint: Int): Boolean =
        Character.isLetter(prevCodePoint) &&
            Character.isLetter(nextCodePoint) &&
            !isCjkLineBreakableCodePoint(prevCodePoint) &&
            !isCjkLineBreakableCodePoint(nextCodePoint)
}
