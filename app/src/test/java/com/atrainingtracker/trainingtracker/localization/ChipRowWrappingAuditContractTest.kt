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

package com.atrainingtracker.trainingtracker.localization

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static contract audit ensuring multi-chip groups (`FilterChip`, `AssistChip`, `InputChip`)
 * with localized labels never sit inside fixed non-wrapping `Row` containers in `app/src/main/`
 * (excluding explicitly scrollable `Row(Modifier.horizontalScroll(...))`, `FlowRow`, and `LazyRow`).
 *
 * Implements `REQ-LOC-004.1` / `TST-LOC-004.1` (`docs/design_guidelines.md` §5.13, `ATT-9742`).
 */
class ChipRowWrappingAuditContractTest {

    data class ChipRowViolation(
        val filePath: String,
        val lineNumber: Int,
        val chipCount: Int,
        val hasLoopChip: Boolean
    ) {
        override fun toString(): String =
            "$filePath:$lineNumber (directChips=$chipCount, hasLoopChip=$hasLoopChip)"
    }

    companion object {
        private val CHIP_CALL_REGEX = Regex("""\b(?:FilterChip|AssistChip|InputChip)\s*\(""")
        private val ROW_CALL_REGEX = Regex("""(?<![A-Za-z0-9_.])Row\s*\(""")
        private val NON_WRAPPING_SUBCONTAINER_REGEX = Regex("""(?<![A-Za-z0-9_.])(?:FlowRow|LazyRow|Column|Row)\s*(?:\(|\{)""")
        private val LOOP_CONSTRUCT_REGEX = Regex("""(?:\.\s*forEach(?:Indexed)?\s*\{|\bfor\s*\(|\brepeat\s*\()""")

        internal fun stripCommentsAndStrings(source: String): String {
            val out = StringBuilder(source.length)
            var i = 0
            val n = source.length
            while (i < n) {
                val c = source[i]
                if (c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                    out.append("\"\"")
                    i += 3
                    while (i < n) {
                        if (source[i] == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                            i += 3
                            break
                        }
                        if (source[i] == '\n') out.append('\n')
                        i++
                    }
                } else if (c == '"') {
                    out.append("\"\"")
                    i++
                    while (i < n) {
                        val sc = source[i]
                        if (sc == '\n') out.append('\n')
                        i++
                        if (sc == '\\' && i < n) {
                            i++
                        } else if (sc == '"') {
                            break
                        }
                    }
                } else if (c == '/' && i + 1 < n && source[i + 1] == '/') {
                    i += 2
                    while (i < n && source[i] != '\n') i++
                } else if (c == '/' && i + 1 < n && source[i + 1] == '*') {
                    i += 2
                    while (i + 1 < n && !(source[i] == '*' && source[i + 1] == '/')) {
                        if (source[i] == '\n') out.append('\n')
                        i++
                    }
                    i = minOf(n, i + 2)
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }

        private fun findMatchingDelimiter(text: String, openIndex: Int, openCh: Char, closeCh: Char): Int {
            var depth = 0
            var i = openIndex
            while (i < text.length) {
                when (text[i]) {
                    openCh -> depth++
                    closeCh -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
                i++
            }
            return -1
        }

        private fun skipWhitespace(text: String, startIndex: Int): Int {
            var i = startIndex
            while (i < text.length && text[i].isWhitespace()) i++
            return i
        }

        /**
         * Scans a single Compose Kotlin file for fixed non-wrapping `Row(...) { ... }` blocks
         * that directly host >= 3 `FilterChip`/`AssistChip`/`InputChip` calls or a loop-generated
         * chip group, excluding rows configured with `horizontalScroll(...)`.
         */
        internal fun findFixedRowMultiChipViolations(filePath: String, source: String): List<ChipRowViolation> {
            val cleaned = stripCommentsAndStrings(source)
            val violations = mutableListOf<ChipRowViolation>()

            for (match in ROW_CALL_REGEX.findAll(cleaned)) {
                val openParen = cleaned.indexOf('(', match.range.first)
                if (openParen < 0) continue
                val closeParen = findMatchingDelimiter(cleaned, openParen, '(', ')')
                if (closeParen < 0) continue

                val argsText = cleaned.substring(openParen + 1, closeParen)
                if (argsText.contains("horizontalScroll(")) continue

                val bodyStart = skipWhitespace(cleaned, closeParen + 1)
                if (bodyStart >= cleaned.length || cleaned[bodyStart] != '{') continue
                val bodyEnd = findMatchingDelimiter(cleaned, bodyStart, '{', '}')
                if (bodyEnd < 0) continue

                val rowBody = cleaned.substring(bodyStart + 1, bodyEnd)
                val (directChipCount, hasLoopChip) = inspectRowBody(rowBody)
                if (directChipCount >= 3 || hasLoopChip) {
                    val lineNumber = cleaned.substring(0, match.range.first).count { it == '\n' } + 1
                    violations.add(
                        ChipRowViolation(
                            filePath = filePath,
                            lineNumber = lineNumber,
                            chipCount = directChipCount,
                            hasLoopChip = hasLoopChip
                        )
                    )
                }
            }
            return violations
        }

        private fun inspectRowBody(body: String): Pair<Int, Boolean> {
            var directChipCount = 0
            var hasLoopChip = false
            var i = 0
            while (i < body.length) {
                val subMatch = NON_WRAPPING_SUBCONTAINER_REGEX.find(body, i)
                val chipMatch = CHIP_CALL_REGEX.find(body, i)
                val loopMatch = LOOP_CONSTRUCT_REGEX.find(body, i)

                val nextOffset = listOfNotNull(
                    subMatch?.range?.first,
                    chipMatch?.range?.first,
                    loopMatch?.range?.first
                ).minOrNull() ?: break

                when {
                    subMatch != null && subMatch.range.first == nextOffset -> {
                        var cursor = subMatch.range.last
                        if (body[cursor] == '(') {
                            val closeParen = findMatchingDelimiter(body, cursor, '(', ')')
                            if (closeParen < 0) break
                            cursor = skipWhitespace(body, closeParen + 1)
                        }
                        if (cursor < body.length && body[cursor] == '{') {
                            val closeBrace = findMatchingDelimiter(body, cursor, '{', '}')
                            if (closeBrace < 0) break
                            i = closeBrace + 1
                        } else {
                            i = cursor
                        }
                    }

                    loopMatch != null && loopMatch.range.first == nextOffset -> {
                        var cursor = loopMatch.range.last
                        if (body[cursor] == '(') {
                            val closeParen = findMatchingDelimiter(body, cursor, '(', ')')
                            if (closeParen < 0) break
                            cursor = skipWhitespace(body, closeParen + 1)
                        }
                        if (cursor < body.length && body[cursor] == '{') {
                            val closeBrace = findMatchingDelimiter(body, cursor, '{', '}')
                            if (closeBrace < 0) break
                            val loopBody = body.substring(cursor + 1, closeBrace)
                            if (CHIP_CALL_REGEX.containsMatchIn(stripNestedContainers(loopBody))) {
                                hasLoopChip = true
                            }
                            i = closeBrace + 1
                        } else {
                            i = cursor
                        }
                    }

                    chipMatch != null && chipMatch.range.first == nextOffset -> {
                        directChipCount++
                        val openParen = body.indexOf('(', chipMatch.range.first)
                        val closeParen = if (openParen >= 0) findMatchingDelimiter(body, openParen, '(', ')') else -1
                        i = if (closeParen >= 0) closeParen + 1 else chipMatch.range.last + 1
                    }
                }
            }
            return directChipCount to hasLoopChip
        }

        private fun stripNestedContainers(body: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < body.length) {
                val subMatch = NON_WRAPPING_SUBCONTAINER_REGEX.find(body, i)
                if (subMatch == null) {
                    sb.append(body, i, body.length)
                    break
                }
                sb.append(body, i, subMatch.range.first)
                var cursor = subMatch.range.last
                if (body[cursor] == '(') {
                    val closeParen = findMatchingDelimiter(body, cursor, '(', ')')
                    if (closeParen < 0) break
                    cursor = skipWhitespace(body, closeParen + 1)
                }
                if (cursor < body.length && body[cursor] == '{') {
                    val closeBrace = findMatchingDelimiter(body, cursor, '{', '}')
                    if (closeBrace < 0) break
                    i = closeBrace + 1
                } else {
                    i = cursor
                }
            }
            return sb.toString()
        }
    }

    private fun findMainSourceDir(): File {
        val candidates = listOf(
            File("app/src/main"),
            File("src/main"),
            File("../app/src/main"),
            File("../src/main")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: throw IllegalStateException("Could not locate app/src/main from: ${File(".").absolutePath}")
    }

    @Test
    fun productionComposeFiles_haveZeroMultiChipGroupsInFixedNonWrappingRows() {
        val mainDir = findMainSourceDir()
        val violations = mutableListOf<ChipRowViolation>()

        mainDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .sortedBy { it.path }
            .forEach { file ->
                val relPath = file.relativeTo(mainDir).invariantSeparatorsPath
                violations += findFixedRowMultiChipViolations(relPath, file.readText())
            }

        assertTrue(
            "Found multi-chip groups inside fixed non-wrapping Row containers (use FlowRow, LazyRow, or horizontalScroll; " +
                "docs/design_guidelines.md §5.13, REQ-LOC-004.1):\n  " + violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    @Test
    fun negativeSelfTest_syntheticFixedRowWithFourLocalizedFilterChips_failsDeterministically() {
        val syntheticViolation = """
            @Composable
            fun BrokenContextTagsRow() {
                Row(modifier = Modifier.fillMaxWidth()) {
                    FilterChip(selected = false, onClick = {}, label = { Text("Krank") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Alkohol") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Reise") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Ruhetag") })
                }
            }
        """.trimIndent()

        val detected = findFixedRowMultiChipViolations("SyntheticBrokenContextTags.kt", syntheticViolation)
        assertFalse(
            "Synthetic fixed Row with 4 localized FilterChips MUST fail the audit deterministically",
            detected.isEmpty()
        )
        assertTrue(
            "Expected direct chip count >= 4, got $detected",
            detected.first().chipCount == 4
        )
    }

    @Test
    fun negativeSelfTest_syntheticFixedRowWithForEachLoop_failsDeterministically() {
        val syntheticLoopViolation = """
            @Composable
            fun BrokenLoopChipsRow(tags: List<Int>) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    tags.forEach { resId ->
                        FilterChip(selected = false, onClick = {}, label = { Text(stringResource(resId)) })
                    }
                }
            }
        """.trimIndent()

        val detected = findFixedRowMultiChipViolations("SyntheticBrokenLoop.kt", syntheticLoopViolation)
        assertFalse(
            "Synthetic fixed Row with forEach FilterChip loop MUST fail the audit deterministically",
            detected.isEmpty()
        )
        assertTrue("Expected hasLoopChip == true, got $detected", detected.first().hasLoopChip)
    }

    @Test
    fun positiveSelfTest_flowRowLazyRowAndHorizontalScrollRow_passAudit() {
        val compliant = """
            @Composable
            fun CompliantChipGroups(tags: List<Int>) {
                FlowRow(modifier = Modifier.fillMaxWidth()) {
                    tags.forEach { resId ->
                        FilterChip(selected = false, onClick = {}, label = { Text(stringResource(resId), maxLines = 1, softWrap = false) })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = false, onClick = {}, label = { Text("Krank") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Alkohol") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Reise") })
                    FilterChip(selected = false, onClick = {}, label = { Text("Ruhetag") })
                }
                LazyRow {
                    items(4) {
                        AssistChip(onClick = {}, label = { Text("Chip") })
                    }
                }
            }
        """.trimIndent()

        val detected = findFixedRowMultiChipViolations("CompliantChipGroups.kt", compliant)
        assertTrue(
            "FlowRow, LazyRow, and horizontalScroll Row must pass with zero violations, got $detected",
            detected.isEmpty()
        )
    }
}
