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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [TextWrapAudit] (`ATT-11004`), verifying CJK/Japanese soft-wrap
 * exemptions alongside deterministic mid-word/orphan-wrap detection for space-delimited scripts.
 */
class TextWrapAuditTest {

    private fun spansForLines(vararg lines: String, separator: String = ""): Pair<String, List<TextWrapAudit.LineSpan>> {
        val builder = StringBuilder()
        val spans = mutableListOf<TextWrapAudit.LineSpan>()
        lines.forEachIndexed { index, line ->
            if (index > 0 && separator.isNotEmpty()) {
                builder.append(separator)
            }
            val start = builder.length
            builder.append(line)
            val end = builder.length
            spans.add(TextWrapAudit.LineSpan(start = start, visibleEnd = end))
        }
        return builder.toString() to spans
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun japaneseRacesEmptyHintMultiLineWrap_reportsNoMidWordWrap() {
        val line1 = "ワークアウト編集で「レース」をオンにすると"
        val line2 = "ここに表示されます。"
        val (text, spans) = spansForLines(line1, line2)

        assertNull(
            "Normal Japanese multi-line wrap must not be flagged as MID_WORD_WRAP",
            TextWrapAudit.findFirstMidWordWrap(text, spans)
        )
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun japaneseKatakanaProlongedMarkAndHalfwidthAndKanjiExtensions_reportsNoMidWordWrap() {
        val prolongedKatakana = spansForLines("トレー", "ニング")
        assertNull(
            "Katakana prolonged sound mark U+30FC boundary must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(prolongedKatakana.first, prolongedKatakana.second)
        )

        val halfwidthKatakana = spansForLines("ﾄﾚｰ", "ﾆﾝｸﾞ")
        assertNull(
            "Halfwidth Katakana and U+FF70 boundary must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(halfwidthKatakana.first, halfwidthKatakana.second)
        )

        val singleJaOrphan = spansForLines("表示されま", "す。")
        assertNull(
            "Single Hiragana character before Japanese punctuation must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(singleJaOrphan.first, singleJaOrphan.second)
        )

        val cjkExtB = spansForLines("\uD842\uDFB7", "野")
        assertNull(
            "Supplementary CJK Extension B surrogate pair must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(cjkExtB.first, cjkExtB.second)
        )
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun germanAndLatinMidWordAndOrphanWraps_areDeterministicallyFlagged() {
        val ruhetag = spansForLines("Ruheta", "g")
        val ruhetagBreak = TextWrapAudit.findFirstMidWordWrap(ruhetag.first, ruhetag.second)
        assertNotNull("German orphan wrap 'Ruheta' / 'g' must be flagged", ruhetagBreak)
        assertEquals("Ruheta", ruhetagBreak!!.prevLine)
        assertEquals("g", ruhetagBreak.nextLine)

        val messungen = spansForLines("Messung", "en")
        val messungenBreak = TextWrapAudit.findFirstMidWordWrap(messungen.first, messungen.second)
        assertNotNull("German mid-word wrap 'Messung' / 'en' must be flagged", messungenBreak)
        assertEquals("Messung", messungenBreak!!.prevLine)
        assertEquals("en", messungenBreak.nextLine)

        val umlaut = spansForLines("Unterstütze", "r")
        assertNotNull("German umlaut orphan wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(umlaut.first, umlaut.second))
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun polishCyrillicRomanceMidWordWraps_areDeterministicallyFlagged() {
        val polish = spansForLines("Trening", "ów")
        assertNotNull("Polish mid-word wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(polish.first, polish.second))

        val cyrillic = spansForLines("Тренировк", "а")
        assertNotNull("Cyrillic orphan wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(cyrillic.first, cyrillic.second))

        val french = spansForLines("Entraîn", "ement")
        assertNotNull("French mid-word wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(french.first, french.second))

        val spanish = spansForLines("Configuraci", "ón")
        assertNotNull("Spanish mid-word wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(spanish.first, spanish.second))

        val portuguese = spansForLines("Treinam", "ento")
        assertNotNull("Portuguese mid-word wrap must be flagged", TextWrapAudit.findFirstMidWordWrap(portuguese.first, portuguese.second))
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun mixedLatinInsideJapanese_catchesBrokenEnglishWordWhileAllowingScriptTransitions() {
        val brokenEnglishInJapanese = spansForLines("ワークアウトWork", "outの編集")
        val violation = TextWrapAudit.findFirstMidWordWrap(
            brokenEnglishInJapanese.first,
            brokenEnglishInJapanese.second
        )
        assertNotNull("English word broken mid-word inside Japanese text must still be flagged", violation)
        assertEquals("ワークアウトWork", violation!!.prevLine)
        assertEquals("outの編集", violation.nextLine)

        val cleanScriptBoundary1 = spansForLines("ワークアウト", "Workout")
        assertNull(
            "Clean break between Japanese and English word must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(cleanScriptBoundary1.first, cleanScriptBoundary1.second)
        )

        val cleanScriptBoundary2 = spansForLines("Workout", "編集")
        assertNull(
            "Clean break between English word and Japanese must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(cleanScriptBoundary2.first, cleanScriptBoundary2.second)
        )
    }

    @Test
    @Tst("TST-PRO-135.5")
    fun spaceSeparatedAndHyphenatedWraps_andScriptClassification_areHandledCleanly() {
        val spaceWrapped = spansForLines("Mark any", "workout", separator = " ")
        assertNull(
            "Normal space-delimited wrap must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(spaceWrapped.first, spaceWrapped.second)
        )

        val hyphenWrapped = spansForLines("Bronze-", "Unterstützer")
        assertNull(
            "Hyphenated wrap must not be flagged",
            TextWrapAudit.findFirstMidWordWrap(hyphenWrapped.first, hyphenWrapped.second)
        )

        assertTrue(TextWrapAudit.isCjkLineBreakableCodePoint('と'.code))
        assertTrue(TextWrapAudit.isCjkLineBreakableCodePoint('ー'.code))
        assertTrue(TextWrapAudit.isCjkLineBreakableCodePoint('ｱ'.code))
        assertTrue(TextWrapAudit.isCjkLineBreakableCodePoint('漢'.code))
        assertFalse(TextWrapAudit.isCjkLineBreakableCodePoint('A'.code))
        assertFalse(TextWrapAudit.isCjkLineBreakableCodePoint('Ａ'.code))
        assertFalse(TextWrapAudit.isCjkLineBreakableCodePoint('ł'.code))
        assertFalse(TextWrapAudit.isCjkLineBreakableCodePoint('Д'.code))
    }
}
