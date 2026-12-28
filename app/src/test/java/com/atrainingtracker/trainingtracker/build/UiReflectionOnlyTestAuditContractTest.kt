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

package com.atrainingtracker.trainingtracker.build

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural audit contract test banning new reflection-only UI tests across `app/src/test/`
 * (outside legitimate `build/` contract suites) that reflect on `*Kt` Compose file classes via
 * `Class.forName(...)` (directly or through string variables/collections/templates) without an
 * un-commented `createComposeRule()` / `createAndroidComposeRule()` invocation, while preserving
 * legitimate `build/` and non-`*Kt` architectural/excision reflection checks
 * (REQ-PRO-132, TST-PRO-132, docs/coding_standards.md §5.4, ATT-8198, ATT-10285).
 */
class UiReflectionOnlyTestAuditContractTest {

    companion object {
        private const val LEGACY_BASELINE_CEILING = 113
        private const val EXEMPT_BUILD_PACKAGE_PREFIX = "com/atrainingtracker/trainingtracker/build/"
        private const val MAX_CARTESIAN_EXPANSION = 64

        private val COMPOSE_RULE_CALL_REGEX =
            Regex("""\bcreate(?:Android)?ComposeRule\s*(?:<[^>\n]+>)?\s*\(""")
        private val RAW_STRING_REGEX = Regex("\"\"\"([\\s\\S]*?)\"\"\"(\"*)")
        private val STRING_REPLACE_SLASH_REGEX =
            Regex("\"([^\"\\n]*)\"\\s*\\.\\s*replace\\s*\\(\\s*'/'\\s*,\\s*'\\.'\\s*\\)")
        private val SCALAR_DECL_OR_ASSIGN_REGEX =
            Regex("""^(?:(?:const|private|internal|protected|public|final|static|override)\s+)*(?:(?:val|var|String)\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*String\??)?\s*=\s*(.+)$""")
        private val COLLECTION_VAR_DECL_REGEX =
            Regex("""\b(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::[^=\n]+)?=\s*(?:listOf|mutableListOf|setOf|mutableSetOf|arrayOf|sequenceOf)\s*(?:<[^>\n]+>\s*)?\(""")
        private val COLLECTION_CALL_START_REGEX =
            Regex("""\b(?:listOf|mutableListOf|setOf|mutableSetOf|arrayOf|sequenceOf)\s*(?:<[^>\n]+>\s*)?\(""")
        private val FOR_LOOP_COLLECTION_REGEX =
            Regex("""\bfor\s*\(\s*(?:\(\s*([^)]+)\s*\)|([A-Za-z_][A-Za-z0-9_]*))\s+in\s+([A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        private val FOR_LOOP_INLINE_COLLECTION_REGEX =
            Regex("""\bfor\s*\(\s*(?:\(\s*([^)]+)\s*\)|([A-Za-z_][A-Za-z0-9_]*))\s+in\s+(?:listOf|mutableListOf|setOf|mutableSetOf|arrayOf|sequenceOf)\s*(?:<[^>\n]+>\s*)?\(""")
        private val VAR_FOREACH_REGEX =
            Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*\.\s*(forEach|forEachIndexed|onEach|map|any|all|none)\s*\{""")
        private val CHAIN_FOREACH_REGEX =
            Regex("""^\.\s*(forEach|forEachIndexed|onEach|map|any|all|none)\s*\{""")
        private val LAMBDA_PARAM_HEADER_REGEX =
            Regex("""^\s*(?:\(\s*([^)]+)\s*\)|([A-Za-z_][A-Za-z0-9_]*(?:\s*,\s*[A-Za-z_][A-Za-z0-9_]*)*))\s*->""")
        private val CLASS_FOR_NAME_START_REGEX =
            Regex("""\bClass\s*\.\s*forName\s*\(""")
        private val QUOTED_STRING_REGEX = Regex("\"([^\"\\n]*)\"")
        private val SIMPLE_IDENT_REGEX = Regex("""^[A-Za-z_][A-Za-z0-9_]*$""")
        private val TEMPLATE_VAR_REGEX = Regex("""\$\{([A-Za-z_][A-Za-z0-9_]*)\}|\$([A-Za-z_][A-Za-z0-9_]*)""")
        private val UNICODE_CHAR_LITERAL_REGEX = Regex("""^'\\u[0-9a-fA-F]{4}'""")
        private val ESCAPED_CHAR_LITERAL_REGEX = Regex("""^'\\[^'\n\r]'|^'\\''|^'\\\\'""")

        private data class ScopedBinding(
            val startOffset: Int,
            val endOffset: Int,
            val varName: String,
            val values: Set<String>
        )

        /**
         * Returns the end index (exclusive) of a Kotlin single-quoted character literal starting at
         * [start] (`'x'`, `'"'`, `')'`, `'\\'`, `'\''`, `'\u0022'`), or `-1` if [start] is not a
         * valid char literal.
         */
        private fun findCharLiteralEnd(source: String, start: Int): Int {
            val n = source.length
            if (start >= n || source[start] != '\'') return -1
            if (start + 2 >= n) return -1
            if (source[start + 1] != '\\') {
                return if (source[start + 1] != '\'' && source[start + 1] != '\n' && source[start + 1] != '\r' && source[start + 2] == '\'') {
                    start + 3
                } else {
                    -1
                }
            }
            // Escaped char literal: '\'', '\\', '\n', or '\uXXXX'
            val sliceEnd = minOf(n, start + 8)
            val slice = source.substring(start, sliceEnd)
            val unicodeMatch = UNICODE_CHAR_LITERAL_REGEX.find(slice)
            if (unicodeMatch != null) return start + unicodeMatch.value.length
            if (start + 3 < n && source[start + 3] == '\'') return start + 4
            val escapedMatch = ESCAPED_CHAR_LITERAL_REGEX.find(slice)
            return if (escapedMatch != null) start + escapedMatch.value.length else -1
        }

        /**
         * Returns the end index (exclusive) of a Kotlin triple-quoted raw string starting at [start],
         * correctly consuming trailing extra quotes such as `"""foo""""`.
         */
        private fun findRawStringEnd(source: String, start: Int): Int {
            val n = source.length
            var end = source.indexOf("\"\"\"", start + 3)
            if (end == -1) return n
            while (end + 3 < n && source[end + 3] == '"') {
                end++
            }
            return end + 3
        }

        /**
         * Returns the end index (exclusive) of a double-quoted string literal starting at [start].
         */
        private fun findQuotedStringEnd(source: String, start: Int): Int {
            val n = source.length
            var i = start + 1
            while (i < n) {
                val ch = source[i]
                if (ch == '\\' && i + 1 < n) {
                    i += 2
                    continue
                }
                if (ch == '"') {
                    return i + 1
                }
                if (ch == '\n' || ch == '\r') {
                    return i
                }
                i++
            }
            return n
        }

        /**
         * Strips `//` line comments and nested `/* ... /* ... */ ... */` block comments while
         * preserving string literals (raw `"""...""""` and `"..."`), single-quoted char literals
         * (`'"'`, `')'`, `'\''`, `'\\'`), and line numbers.
         */
        internal fun stripCommentsPreservingStrings(source: String): String {
            val out = StringBuilder(source.length)
            var i = 0
            val n = source.length
            while (i < n) {
                when {
                    source.startsWith("\"\"\"", i) -> {
                        val end = findRawStringEnd(source, i)
                        out.append(source, i, end)
                        i = end
                    }
                    source[i] == '"' -> {
                        val end = findQuotedStringEnd(source, i)
                        out.append(source, i, end)
                        i = end
                    }
                    source[i] == '\'' -> {
                        val charEnd = findCharLiteralEnd(source, i)
                        if (charEnd != -1) {
                            out.append(source, i, charEnd)
                            i = charEnd
                        } else {
                            out.append('\'')
                            i++
                        }
                    }
                    source.startsWith("//", i) -> {
                        val nl = source.indexOf('\n', i)
                        if (nl == -1) break
                        out.append('\n')
                        i = nl + 1
                    }
                    source.startsWith("/*", i) -> {
                        var depth = 1
                        i += 2
                        while (i < n && depth > 0) {
                            when {
                                source.startsWith("/*", i) -> {
                                    depth++
                                    i += 2
                                }
                                source.startsWith("*/", i) -> {
                                    depth--
                                    i += 2
                                }
                                else -> {
                                    if (source[i] == '\n') out.append('\n')
                                    i++
                                }
                            }
                        }
                    }
                    else -> {
                        out.append(source[i])
                        i++
                    }
                }
            }
            return out.toString()
        }

        /**
         * Strips comments, string literal contents, and char literal contents so commented or
         * string-embedded `createComposeRule()` text cannot masquerade as a live Compose rule.
         */
        internal fun stripCommentsAndStrings(source: String): String {
            val noComments = stripCommentsPreservingStrings(source)
            val out = StringBuilder(noComments.length)
            var i = 0
            val n = noComments.length
            while (i < n) {
                when {
                    noComments.startsWith("\"\"\"", i) -> {
                        out.append("\"\"")
                        i = findRawStringEnd(noComments, i)
                    }
                    noComments[i] == '"' -> {
                        out.append("\"\"")
                        i = findQuotedStringEnd(noComments, i)
                    }
                    noComments[i] == '\'' -> {
                        val charEnd = findCharLiteralEnd(noComments, i)
                        if (charEnd != -1) {
                            out.append("''")
                            i = charEnd
                        } else {
                            out.append('\'')
                            i++
                        }
                    }
                    else -> {
                        out.append(noComments[i])
                        i++
                    }
                }
            }
            return out.toString()
        }

        internal fun hasBehavioralComposeRule(source: String): Boolean {
            val codeOnly = stripCommentsAndStrings(source)
            return COMPOSE_RULE_CALL_REGEX.containsMatchIn(codeOnly)
        }

        private fun isKtClassCandidate(value: String): Boolean =
            value.isNotEmpty() && !value.any { it.isWhitespace() } && value.endsWith("Kt")

        private fun extractBalancedRange(text: String, openIndex: Int, openChar: Char, closeChar: Char): Pair<String, Int>? {
            if (openIndex < 0 || openIndex >= text.length || text[openIndex] != openChar) return null
            var depth = 0
            var i = openIndex
            val n = text.length
            while (i < n) {
                when {
                    text.startsWith("\"\"\"", i) -> i = findRawStringEnd(text, i)
                    text[i] == '"' -> i = findQuotedStringEnd(text, i)
                    text[i] == '\'' -> {
                        val charEnd = findCharLiteralEnd(text, i)
                        i = if (charEnd != -1) charEnd else i + 1
                    }
                    text[i] == openChar -> {
                        depth++
                        i++
                    }
                    text[i] == closeChar -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(openIndex + 1, i) to (i + 1)
                        }
                        i++
                    }
                    else -> i++
                }
            }
            return null
        }

        private fun splitFirstCallArg(argList: String): String {
            var parenDepth = 0
            var angleDepth = 0
            var bracketDepth = 0
            var i = 0
            val n = argList.length
            while (i < n) {
                when {
                    argList.startsWith("\"\"\"", i) -> i = findRawStringEnd(argList, i)
                    argList[i] == '"' -> i = findQuotedStringEnd(argList, i)
                    argList[i] == '\'' -> {
                        val charEnd = findCharLiteralEnd(argList, i)
                        i = if (charEnd != -1) charEnd else i + 1
                    }
                    argList[i] == '(' -> {
                        parenDepth++
                        i++
                    }
                    argList[i] == ')' -> {
                        parenDepth = maxOf(0, parenDepth - 1)
                        i++
                    }
                    argList[i] == '<' -> {
                        angleDepth++
                        i++
                    }
                    argList[i] == '>' -> {
                        angleDepth = maxOf(0, angleDepth - 1)
                        i++
                    }
                    argList[i] == '[' -> {
                        bracketDepth++
                        i++
                    }
                    argList[i] == ']' -> {
                        bracketDepth = maxOf(0, bracketDepth - 1)
                        i++
                    }
                    argList[i] == ',' && parenDepth == 0 && angleDepth == 0 && bracketDepth == 0 -> {
                        return argList.substring(0, i).trim()
                    }
                    else -> i++
                }
            }
            return argList.trim()
        }

        private fun splitTopLevelPlus(expr: String): List<String> {
            val parts = mutableListOf<String>()
            var parenDepth = 0
            var bracketDepth = 0
            var start = 0
            var i = 0
            val n = expr.length
            while (i < n) {
                when {
                    expr.startsWith("\"\"\"", i) -> i = findRawStringEnd(expr, i)
                    expr[i] == '"' -> i = findQuotedStringEnd(expr, i)
                    expr[i] == '\'' -> {
                        val charEnd = findCharLiteralEnd(expr, i)
                        i = if (charEnd != -1) charEnd else i + 1
                    }
                    expr[i] == '(' -> {
                        parenDepth++
                        i++
                    }
                    expr[i] == ')' -> {
                        parenDepth = maxOf(0, parenDepth - 1)
                        i++
                    }
                    expr[i] == '[' -> {
                        bracketDepth++
                        i++
                    }
                    expr[i] == ']' -> {
                        bracketDepth = maxOf(0, bracketDepth - 1)
                        i++
                    }
                    expr[i] == '+' && parenDepth == 0 && bracketDepth == 0 -> {
                        parts.add(expr.substring(start, i).trim())
                        i++
                        start = i
                    }
                    else -> i++
                }
            }
            parts.add(expr.substring(start).trim())
            return parts.filter { it.isNotEmpty() }
        }

        private fun collapseRawStringsAndReplaceSlash(strippedSource: String): String {
            var code = RAW_STRING_REGEX.replace(strippedSource) { m ->
                val rawBody = m.groupValues[1] + m.groupValues[2]
                val inner = rawBody.replace("\"", "\\\"").replace("\r", "").replace("\n", " ")
                "\"$inner\""
            }
            code = STRING_REPLACE_SLASH_REGEX.replace(code) { m ->
                "\"${m.groupValues[1].replace('/', '.')}\""
            }
            return code
        }

        private fun evaluateStringExpr(
            expr: String,
            varValues: Map<String, Set<String>>,
            scopedVars: Map<String, Set<String>> = emptyMap()
        ): Set<String> {
            var trimmed = expr.trim()
            if (trimmed.isEmpty()) return emptySet()

            // Unwrap outer balanced parentheses
            while (trimmed.startsWith("(") && trimmed.endsWith(")")) {
                val inner = extractBalancedRange(trimmed, 0, '(', ')')
                if (inner != null && inner.second == trimmed.length) {
                    trimmed = inner.first.trim()
                } else {
                    break
                }
            }

            // Handle concatenation chains: expr1 + expr2 + ...
            val plusParts = splitTopLevelPlus(trimmed)
            if (plusParts.size > 1) {
                var acc = listOf("")
                for (part in plusParts) {
                    val partVals = evaluateStringExpr(part, varValues, scopedVars)
                    if (partVals.isEmpty()) return emptySet()
                    acc = acc.flatMap { prefix ->
                        partVals.map { suffix -> prefix + suffix }
                    }.distinct().take(MAX_CARTESIAN_EXPANSION)
                }
                return acc.toSet()
            }

            // Handle quoted string literal (with optional $var / ${var} interpolation)
            if (trimmed.startsWith("\"") && findQuotedStringEnd(trimmed, 0) == trimmed.length) {
                val rawLiteral = trimmed.substring(1, trimmed.length - 1)
                val templateMatches = TEMPLATE_VAR_REGEX.findAll(rawLiteral).toList()
                if (templateMatches.isEmpty()) {
                    return setOf(rawLiteral)
                }
                var expanded = listOf(rawLiteral)
                for (tm in templateMatches) {
                    val ident = tm.groupValues[1].ifEmpty { tm.groupValues[2] }
                    val replacements = ((scopedVars[ident].orEmpty()) + (varValues[ident].orEmpty())).distinct()
                    if (replacements.isNotEmpty()) {
                        expanded = expanded.flatMap { cur ->
                            replacements.map { rep -> cur.replace(tm.value, rep) }
                        }.distinct().take(MAX_CARTESIAN_EXPANSION)
                    }
                }
                return expanded.toSet()
            }

            // Handle simple identifier (variable or alias)
            if (SIMPLE_IDENT_REGEX.matches(trimmed)) {
                return scopedVars[trimmed].orEmpty() + varValues[trimmed].orEmpty()
            }

            return emptySet()
        }

        private fun collectCollectionElements(
            argsText: String,
            varValues: Map<String, Set<String>>
        ): Set<String> {
            val out = linkedSetOf<String>()
            QUOTED_STRING_REGEX.findAll(argsText).forEach { m ->
                out.add(m.groupValues[1])
            }
            // Also resolve top-level variable or concatenated items inside listOf(...)
            var start = 0
            var parenDepth = 0
            var bracketDepth = 0
            var i = 0
            val n = argsText.length
            while (i <= n) {
                val atEnd = i == n
                val c = if (!atEnd) argsText[i] else ','
                when {
                    !atEnd && argsText[i] == '"' -> {
                        i = findQuotedStringEnd(argsText, i)
                        continue
                    }
                    !atEnd && argsText[i] == '\'' -> {
                        val ce = findCharLiteralEnd(argsText, i)
                        i = if (ce != -1) ce else i + 1
                        continue
                    }
                    !atEnd && c == '(' -> parenDepth++
                    !atEnd && c == ')' -> parenDepth = maxOf(0, parenDepth - 1)
                    !atEnd && c == '[' -> bracketDepth++
                    !atEnd && c == ']' -> bracketDepth = maxOf(0, bracketDepth - 1)
                    (atEnd || (c == ',' && parenDepth == 0 && bracketDepth == 0)) -> {
                        val item = argsText.substring(start, i).trim()
                        if (item.isNotEmpty()) {
                            out.addAll(evaluateStringExpr(item, varValues))
                        }
                        start = i + 1
                    }
                }
                i++
            }
            return out
        }

        private fun findLoopBodySpan(code: String, afterParenIdx: Int): Pair<Int, Int>? {
            var idx = afterParenIdx
            while (idx < code.length && code[idx].isWhitespace()) idx++
            if (idx >= code.length) return null
            if (code[idx] == '{') {
                val block = extractBalancedRange(code, idx, '{', '}') ?: return null
                return (idx + 1) to (block.second - 1)
            }
            // Braceless single-statement `for (...) Class.forName(x)`
            val nl = code.indexOf('\n', idx).let { if (it == -1) code.length else it }
            return idx to nl
        }

        private fun extractLambdaLoopParamNames(body: String, isIndexed: Boolean): List<String> {
            val header = LAMBDA_PARAM_HEADER_REGEX.find(body) ?: return listOf("it")
            val rawParams = header.groupValues[1].ifEmpty { header.groupValues[2] }
            val params = rawParams.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (params.isEmpty()) return listOf("it")
            return if (isIndexed && params.size >= 2) {
                listOf(params[1])
            } else {
                params
            }
        }

        /**
         * Extracts resolved `*Kt` class names passed to `Class.forName(...)`, folding scalar string
         * constants/variables (with multi-value candidate retention and aliasing), `var1 + var2`
         * concatenations, templates, and lexically scoped collection loops (`for`, `forEach`,
         * `forEachIndexed`).
         */
        internal fun extractKtClassReflectionTargets(source: String): List<String> {
            if (!source.contains("forName")) return emptyList()
            val stripped = stripCommentsPreservingStrings(source)
            if (!stripped.contains("forName")) return emptyList()

            val code = collapseRawStringsAndReplaceSlash(stripped)

            // Iterative fixed-point propagation over multi-value variable map (no last-write-wins!)
            val varValues = mutableMapOf<String, MutableSet<String>>()
            val candidateLines = code.lines().map { it.trim() }.filter { '=' in it && !it.startsWith("if") && !it.startsWith("assert") }
            repeat(4) {
                var changed = false
                for (line in candidateLines) {
                    val m = SCALAR_DECL_OR_ASSIGN_REGEX.find(line) ?: continue
                    val name = m.groupValues[1]
                    val rhs = m.groupValues[2].trim().removeSuffix(";")
                    val resolved = evaluateStringExpr(rhs, varValues)
                    if (resolved.isNotEmpty()) {
                        val set = varValues.getOrPut(name) { linkedSetOf() }
                        if (set.addAll(resolved)) changed = true
                    }
                }
                if (!changed) return@repeat
            }

            // Collect string items held inside named collections (including generic type args)
            val collectionStrings = mutableMapOf<String, MutableSet<String>>()
            COLLECTION_VAR_DECL_REGEX.findAll(code).forEach { m ->
                val varName = m.groupValues[1]
                val openIdx = m.range.last
                val extracted = extractBalancedRange(code, openIdx, '(', ')') ?: return@forEach
                val items = collectCollectionElements(extracted.first, varValues)
                if (items.isNotEmpty()) {
                    collectionStrings.getOrPut(varName) { linkedSetOf() }.addAll(items)
                }
            }

            // Bind loop and lambda variables strictly to their lexical body spans [start, end)
            val scopedBindings = mutableListOf<ScopedBinding>()
            fun addScopedBinding(start: Int, end: Int, paramNames: List<String>, values: Set<String>) {
                if (values.isEmpty()) return
                for (param in paramNames) {
                    if (param.isNotBlank() && param != "_") {
                        scopedBindings.add(ScopedBinding(start, end, param, values))
                    }
                }
            }

            FOR_LOOP_COLLECTION_REGEX.findAll(code).forEach { m ->
                val colValues = collectionStrings[m.groupValues[3]] ?: return@forEach
                val span = findLoopBodySpan(code, m.range.last + 1) ?: return@forEach
                val params = if (m.groupValues[2].isNotEmpty()) {
                    listOf(m.groupValues[2])
                } else {
                    m.groupValues[1].split(',').map { it.trim() }
                }
                addScopedBinding(span.first, span.second, params, colValues)
            }

            FOR_LOOP_INLINE_COLLECTION_REGEX.findAll(code).forEach { m ->
                val openIdx = m.range.last
                val colArgs = extractBalancedRange(code, openIdx, '(', ')') ?: return@forEach
                val closeParen = code.indexOf(')', colArgs.second)
                if (closeParen == -1) return@forEach
                val span = findLoopBodySpan(code, closeParen + 1) ?: return@forEach
                val colValues = collectCollectionElements(colArgs.first, varValues)
                val params = if (m.groupValues[2].isNotEmpty()) {
                    listOf(m.groupValues[2])
                } else {
                    m.groupValues[1].split(',').map { it.trim() }
                }
                addScopedBinding(span.first, span.second, params, colValues)
            }

            VAR_FOREACH_REGEX.findAll(code).forEach { m ->
                val colName = m.groupValues[1]
                val method = m.groupValues[2]
                val colValues = collectionStrings[colName] ?: return@forEach
                val openBrace = m.range.last
                val bodyRange = extractBalancedRange(code, openBrace, '{', '}') ?: return@forEach
                val params = extractLambdaLoopParamNames(bodyRange.first, isIndexed = method == "forEachIndexed")
                addScopedBinding(openBrace + 1, bodyRange.second - 1, params, colValues)
            }

            COLLECTION_CALL_START_REGEX.findAll(code).forEach { m ->
                val openIdx = m.range.last
                val extracted = extractBalancedRange(code, openIdx, '(', ')') ?: return@forEach
                val after = code.substring(extracted.second)
                val wsLen = after.indexOfFirst { !it.isWhitespace() }.let { if (it == -1) after.length else it }
                val trimmedAfter = after.substring(wsLen)
                val chainMatch = CHAIN_FOREACH_REGEX.find(trimmedAfter) ?: return@forEach
                val method = chainMatch.groupValues[1]
                val openBrace = extracted.second + wsLen + chainMatch.range.last
                val bodyRange = extractBalancedRange(code, openBrace, '{', '}') ?: return@forEach
                val colValues = collectCollectionElements(extracted.first, varValues)
                val params = extractLambdaLoopParamNames(bodyRange.first, isIndexed = method == "forEachIndexed")
                addScopedBinding(openBrace + 1, bodyRange.second - 1, params, colValues)
            }

            val targets = mutableListOf<String>()
            CLASS_FOR_NAME_START_REGEX.findAll(code).forEach { m ->
                val callPos = m.range.first
                val openIdx = m.range.last
                val extracted = extractBalancedRange(code, openIdx, '(', ')') ?: return@forEach
                val firstArg = splitFirstCallArg(extracted.first)

                // Innermost span wins per variable name so sibling/nested `it` never cross-taints
                val activeScoped = mutableMapOf<String, Set<String>>()
                scopedBindings
                    .filter { callPos in it.startOffset..it.endOffset }
                    .sortedBy { it.endOffset - it.startOffset }
                    .forEach { binding ->
                        activeScoped.putIfAbsent(binding.varName, binding.values)
                    }

                evaluateStringExpr(firstArg, varValues, activeScoped)
                    .filter { isKtClassCandidate(it) }
                    .forEach { targets.add(it) }
            }
            return targets
        }
    }

    private fun findRepoRootFile(relativePath: String, appRelativePath: String? = null): File {
        val candidates = buildList {
            add(File(relativePath))
            if (appRelativePath != null) add(File(appRelativePath))
            add(File("../$relativePath"))
            if (appRelativePath != null) add(File("../$appRelativePath"))
        }
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath in working directory: ${File(".").absolutePath}")
    }

    private fun findTestDir(): File {
        val candidates = listOf(
            File("app/src/test/java"),
            File("src/test/java"),
            File("../app/src/test/java"),
            File("../src/test/java")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: throw IllegalStateException("Could not locate test directory in: ${File(".").absolutePath}")
    }

    private fun loadBaselineLegacyReflectionTests(): Set<String> {
        val file = findRepoRootFile("app/ui-reflection-baseline.txt", "ui-reflection-baseline.txt")
        return file.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toSet()
    }

    internal fun isExemptBuildContract(relativePath: String): Boolean =
        relativePath.startsWith(EXEMPT_BUILD_PACKAGE_PREFIX)

    internal fun isReflectionOnlyUiTest(relativePath: String, content: String): Boolean {
        if (isExemptBuildContract(relativePath)) return false
        if (!content.contains("forName")) return false
        if (hasBehavioralComposeRule(content)) return false
        return extractKtClassReflectionTargets(content).isNotEmpty()
    }

    private fun scanReflectionOnlyUiTests(testDir: File): Set<String> {
        val detected = mutableSetOf<String>()
        val thisClassName = "UiReflectionOnlyTestAuditContractTest.kt"

        testDir.walkTopDown().forEach { file ->
            if ((file.name.endsWith(".kt") || file.name.endsWith(".java")) && file.name != thisClassName) {
                val relativePath = file.relativeTo(testDir).invariantSeparatorsPath
                if (!isExemptBuildContract(relativePath)) {
                    val content = file.readText()
                    if (isReflectionOnlyUiTest(relativePath, content)) {
                        detected.add(relativePath)
                    }
                }
            }
        }
        return detected
    }

    /**
     * TST-PRO-132.1: Ensures zero unallowlisted reflection-only UI tests exist across `app/src/test/`.
     */
    @Test
    @Tst("TST-PRO-132.1")
    fun testUiReflectionAudit_noUnallowlistedReflectionOnlyUiTests() {
        val testDir = findTestDir()
        val detected = scanReflectionOnlyUiTests(testDir)
        val baseline = loadBaselineLegacyReflectionTests()

        val unallowlisted = detected - baseline
        assertTrue(
            "Found unallowlisted reflection-only UI tests using Class.forName(\"*Kt\") without createComposeRule() " +
                "(REQ-PRO-132.1, docs/coding_standards.md §5.4):\n  " + unallowlisted.sorted().joinToString("\n  "),
            unallowlisted.isEmpty()
        )
    }

    /**
     * TST-PRO-132.1: Enforces one-directional upper-bound baseline compliance (`actual <= baseline <= ceiling`)
     * and emits an `INFO` ratchet suggestion whenever burn-down improvements shrink `detected` below `baseline`.
     */
    @Test
    @Tst("TST-PRO-132.1")
    fun testBaseline_containsOnlyExpectedLegacyCount() {
        val testDir = findTestDir()
        val detected = scanReflectionOnlyUiTests(testDir)
        val baseline = loadBaselineLegacyReflectionTests()

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "UiReflectionOnlyTestAuditContractTest",
            detected = detected,
            baseline = baseline,
            ceiling = LEGACY_BASELINE_CEILING,
            baselineHintPath = "app/ui-reflection-baseline.txt",
            requirementRef = "REQ-PRO-132.1"
        )
    }

    /**
     * TST-PRO-132.1 (ATT-10515): Verifies one-directional baseline tolerance (`actual < baseline` passes
     * with an `INFO` ratchet suggestion; `actual > baseline` or ceiling breach fails deterministically).
     */
    @Test
    @Tst("TST-PRO-132.1")
    fun testOneDirectionalBaselineTolerance_passesWithRatchetHintAndFailsAboveBaseline() {
        val baseline = setOf("ui/A.kt", "ui/B.kt", "ui/C.kt")

        val improved = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "UiReflectionOnlyTestAuditContractTest",
            detected = setOf("ui/A.kt"),
            baseline = baseline,
            ceiling = 3,
            baselineHintPath = "app/ui-reflection-baseline.txt",
            requirementRef = "REQ-PRO-132.1"
        )
        assertTrue("Shrinking detected count below baseline must pass without failing Tier-2", improved.passed)
        assertNull(improved.failureMessage)
        assertNotNull("Shrinking detected count below baseline must emit INFO ratchet hint", improved.ratchetInfo)
        val ratchetInfo = requireNotNull(improved.ratchetInfo)
        assertTrue(ratchetInfo.contains("INFO"))
        assertTrue(ratchetInfo.contains("actual=1 <= baseline=3"))
        assertTrue(ratchetInfo.contains("ui/B.kt"))

        val regressed = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "UiReflectionOnlyTestAuditContractTest",
            detected = baseline + "ui/NewViolation.kt",
            baseline = baseline,
            ceiling = 5,
            baselineHintPath = "app/ui-reflection-baseline.txt",
            requirementRef = "REQ-PRO-132.1"
        )
        assertFalse("Adding unallowlisted violation (actual > baseline) must fail", regressed.passed)
        assertTrue(requireNotNull(regressed.failureMessage).contains("ui/NewViolation.kt"))

        val ceilingBreached = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "UiReflectionOnlyTestAuditContractTest",
            detected = baseline,
            baseline = baseline,
            ceiling = 2,
            baselineHintPath = "app/ui-reflection-baseline.txt",
            requirementRef = "REQ-PRO-132.1"
        )
        assertFalse("Exceeding ratcheted ceiling must fail", ceilingBreached.passed)
    }

    /**
     * TST-PRO-132.1 & TST-PRO-132.2: Verifies evasion tripwires across non-`ui/` paths,
     * variable/collection `Class.forName(...)` indirection, and commented/string-literal
     * `createComposeRule()` bypass attempts, while preserving legitimate `build/`, non-`*Kt`,
     * and `createComposeRule()`/`createAndroidComposeRule()` tests.
     */
    @Test
    @Tst("TST-PRO-132.1")
    fun testEvasionTripwires_nonUiPathsVariableIndirectionAndCommentedCreateComposeRule() {
        val baseline = loadBaselineLegacyReflectionTests()

        // (a) Non-ui/ path using Class.forName("...Kt") without createComposeRule()
        val nonUiPath = "com/atrainingtracker/trainingtracker/migration/FakeNonUiComposeReflectionTest.kt"
        val directKtCode = """
            class FakeNonUiComposeReflectionTest {
                fun check() {
                    val clazz = Class.forName("com.atrainingtracker.trainingtracker.migration.FakeTabsScreenKt")
                    assert(clazz.declaredMethods.isNotEmpty())
                }
            }
        """.trimIndent()
        assertTrue(
            "Non-ui/ path calling Class.forName(\"...Kt\") without createComposeRule() must be flagged",
            isReflectionOnlyUiTest(nonUiPath, directKtCode)
        )
        assertFalse("Synthetic non-ui/ test must not be in baseline", nonUiPath in baseline)

        // (b) Variable, concatenation, and list indirection passed to Class.forName(...)
        val scalarVarIndirection = """
            class VarIndirectionTest {
                fun check() {
                    val cls = "com.atrainingtracker.trainingtracker.ui.FakeScreenKt"
                    Class.forName(cls)
                }
            }
        """.trimIndent()
        assertTrue(
            "Scalar variable Class.forName(cls) pointing to *Kt must be detected",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/VarIndirectionTest.kt", scalarVarIndirection)
        )

        val listForLoopIndirection = """
            class ListLoopIndirectionTest {
                fun check() {
                    val expected = listOf(
                        "com.atrainingtracker.trainingtracker.ui.Helper",
                        "com.atrainingtracker.trainingtracker.ui.FakeCardKt"
                    )
                    for (className in expected) {
                        Class.forName(className)
                    }
                }
            }
        """.trimIndent()
        assertTrue(
            "for-loop over listOf(\"...Kt\") calling Class.forName(className) must be detected",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/ListLoopIndirectionTest.kt", listForLoopIndirection)
        )

        val listForEachIndirection = """
            class ForEachIndirectionTest {
                fun check() {
                    listOf("com.atrainingtracker.trainingtracker.ui.FakeSheetKt").forEach { Class.forName(it) }
                }
            }
        """.trimIndent()
        assertTrue(
            "listOf(\"...Kt\").forEach { Class.forName(it) } must be detected",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/zones/ForEachIndirectionTest.kt", listForEachIndirection)
        )

        // (c) Commented or string-literal createComposeRule() bypass attempts
        val lineCommentBypass = """
            class LineCommentBypassTest {
                // val rule = createComposeRule()
                fun check() {
                    Class.forName("com.atrainingtracker.trainingtracker.ui.FakeBypassKt")
                }
            }
        """.trimIndent()
        assertTrue(
            "Line-commented // createComposeRule() must NOT bypass detection",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/LineCommentBypassTest.kt", lineCommentBypass)
        )

        val blockCommentBypass = """
            class BlockCommentBypassTest {
                /*
                 * createComposeRule()
                 */
                fun check() {
                    Class.forName("com.atrainingtracker.trainingtracker.ui.FakeBlockBypassKt")
                }
            }
        """.trimIndent()
        assertTrue(
            "Block-commented /* createComposeRule() */ must NOT bypass detection",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/BlockCommentBypassTest.kt", blockCommentBypass)
        )

        val stringLiteralBypass = """
            class StringLiteralBypassTest {
                fun check() {
                    val hint = "createComposeRule()"
                    Class.forName("com.atrainingtracker.trainingtracker.ui.FakeStringBypassKt")
                }
            }
        """.trimIndent()
        assertTrue(
            "String-literal \"createComposeRule()\" must NOT bypass detection",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/StringLiteralBypassTest.kt", stringLiteralBypass)
        )

        // (d) Non-false-positives: real behavioral createComposeRule() / createAndroidComposeRule() & pure-JVM non-*Kt
        val legitimateComposeWithReflection = """
            class LegitComposeTest {
                @get:Rule
                val composeRule = createComposeRule()
                fun check() {
                    Class.forName("com.atrainingtracker.trainingtracker.ui.RealScreenKt")
                }
            }
        """.trimIndent()
        assertFalse(
            "Real createComposeRule() test with auxiliary *Kt reflection must NOT be flagged",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/migration/LegitComposeTest.kt", legitimateComposeWithReflection)
        )

        val legitimateAndroidComposeRule = """
            class LegitAndroidComposeTest {
                @get:Rule
                val composeRule = createAndroidComposeRule<ComponentActivity>()
                fun check() {
                    Class.forName("com.atrainingtracker.trainingtracker.ui.RealScreenKt")
                }
            }
        """.trimIndent()
        assertFalse(
            "Real createAndroidComposeRule<...>() test must NOT be flagged",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/LegitAndroidComposeTest.kt", legitimateAndroidComposeRule)
        )

        val legitimatePureJvmNonKt = """
            class PureJvmNonKtTest {
                fun check() {
                    val cls = "com.atrainingtracker.trainingtracker.database.WorkoutRepository"
                    Class.forName(cls)
                }
            }
        """.trimIndent()
        assertFalse(
            "Non-UI pure-JVM Class.forName on non-*Kt class must NOT be flagged",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/database/PureJvmNonKtTest.kt", legitimatePureJvmNonKt)
        )
        assertEquals(emptyList<String>(), extractKtClassReflectionTargets(legitimatePureJvmNonKt))
    }

    /**
     * TST-PRO-132.1 & TST-PRO-132.2: Regression tests for nested Kotlin block comments,
     * single-quoted char literals (`'"'`, `')'`), raw strings ending in extra quotes (`"""foo""""`),
     * variable-to-variable concatenation & aliasing, multi-declaration variable shadowing defense,
     * cross-loop `"it"` isolation, `forEachIndexed`, and generic collection type arguments.
     */
    @Test
    @Tst("TST-PRO-132.1")
    fun testParserHardening_nestedCommentsCharLiteralsRawStringsAliasingAndLoopScoping() {
        // 1. Nested block comments cannot leak createComposeRule()
        val nestedBlockBypass = """
            class NestedCommentBypassTest {
                /* outer /* inner */ createComposeRule() */
                fun check() {
                    Class.forName("com.atrainingtracker.trainingtracker.ui.NestedBypassKt")
                }
            }
        """.trimIndent()
        assertTrue(
            "Nested block comment /* outer /* inner */ createComposeRule() */ must be stripped cleanly",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/NestedCommentBypassTest.kt", nestedBlockBypass)
        )

        // 2. Single-quoted char literals ('"', ')') and raw strings ending with extra quotes ("""foo"""")
        val charLiteralAndExtraQuoteRaw = listOf(
            "class CharLiteralAndRawStringTest {",
            "    fun check() {",
            "        val quote = '\"'",
            "        val paren = ')'",
            "        val raw = \"\"\"foo\"\"\"\"",
            "        Class.forName(\"com.atrainingtracker.trainingtracker.ui.AfterCharAndRawKt\")",
            "    }",
            "}"
        ).joinToString("\n")
        assertTrue(
            "Char literals ('\"', ')') and raw string \"\"\"foo\"\"\"\" must not break string/paren lexing",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/CharLiteralAndRawStringTest.kt", charLiteralAndExtraQuoteRaw)
        )

        val charLiteralAroundComposeRule = listOf(
            "class CharLiteralAroundComposeRuleTest {",
            "    val q1 = '\"'",
            "    @get:Rule val composeRule = createComposeRule()",
            "    val q2 = '\"'",
            "    fun check() {",
            "        Class.forName(\"com.atrainingtracker.trainingtracker.ui.SomeScreenKt\")",
            "    }",
            "}"
        ).joinToString("\n")
        assertFalse(
            "Single-quoted '\"' char literals around createComposeRule() must NOT erase real rule",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/CharLiteralAroundComposeRuleTest.kt", charLiteralAroundComposeRule)
        )

        val parenCharInForEach = """
            class ParenCharInForEachTest {
                fun check() {
                    listOf(')', "com.atrainingtracker.trainingtracker.ui.AfterParenCharKt").forEach {
                        Class.forName(it)
                    }
                }
            }
        """.trimIndent()
        assertTrue(
            "listOf(')', \"...Kt\").forEach must NOT close prematurely at ')' char literal",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/ParenCharInForEachTest.kt", parenCharInForEach)
        )

        // 3. Variable-to-variable concatenation (pkg + cls) & aliasing (val alias = full)
        val varConcatAndAlias = """
            class VarConcatAndAliasTest {
                fun check() {
                    val pkg = "com.atrainingtracker.trainingtracker.ui."
                    val cls = "AliasedScreenKt"
                    val full = pkg + cls
                    val alias = full
                    Class.forName(alias)
                }
            }
        """.trimIndent()
        assertTrue(
            "Variable-to-variable concatenation (pkg + cls) and aliasing (val alias = full) must be detected",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/VarConcatAndAliasTest.kt", varConcatAndAlias)
        )

        // 4. Multi-declaration same-name var (later non-Kt must NOT overwrite earlier *Kt)
        val multiDeclSameName = """
            class MultiDeclSameNameTest {
                fun check1() {
                    val cls = "com.atrainingtracker.trainingtracker.ui.EarlierScreenKt"
                    Class.forName(cls)
                }
                fun check2() {
                    val cls = "com.atrainingtracker.trainingtracker.database.DbHelper"
                    Class.forName(cls)
                }
            }
        """.trimIndent()
        assertTrue(
            "Later non-*Kt assignment to same variable name must NOT hide earlier *Kt Class.forName(cls)",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/MultiDeclSameNameTest.kt", multiDeclSameName)
        )

        // 5. Cross-loop `it` isolation (unrelated earlier *Kt forEach must NOT taint later non-Kt forEach)
        val crossLoopItNonTaint = """
            class CrossLoopIsolationTest {
                fun check() {
                    val uiNames = listOf("com.atrainingtracker.trainingtracker.ui.SomeScreenKt")
                    uiNames.forEach { println(it) }
                    listOf("com.atrainingtracker.trainingtracker.database.WorkoutRepository").forEach {
                        Class.forName(it)
                    }
                }
            }
        """.trimIndent()
        assertFalse(
            "Earlier *Kt collection forEach must NOT taint later non-*Kt forEach { Class.forName(it) }",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/database/CrossLoopIsolationTest.kt", crossLoopItNonTaint)
        )

        // 6. Multi-param forEachIndexed & generic collection type args (listOf<String>(...))
        val genericForEachIndexed = """
            class GenericForEachIndexedTest {
                fun check() {
                    val targets = listOf<String>(
                        "com.atrainingtracker.trainingtracker.ui.GenericTargetKt"
                    )
                    targets.forEachIndexed { idx, name ->
                        Class.forName(name)
                    }
                }
            }
        """.trimIndent()
        assertTrue(
            "listOf<String>(...) + forEachIndexed { idx, name -> Class.forName(name) } must be detected",
            isReflectionOnlyUiTest("com/atrainingtracker/trainingtracker/ui/GenericForEachIndexedTest.kt", genericForEachIndexed)
        )
    }

    /**
     * TST-PRO-132.1 & TST-PRO-132.2: Verifies negative tripwire detection and protection of legitimate
     * `build/`, non-`*Kt`, and `createComposeRule()`-backed tests on disk.
     */
    @Test
    @Tst("TST-PRO-132.2")
    fun testRatchetingTripwire_andLegitimateReflectionProtections() {
        val baseline = loadBaselineLegacyReflectionTests()

        val syntheticViolationPath = "com/atrainingtracker/trainingtracker/ui/fake/NewReflectionOnlyUiTest.kt"
        val syntheticViolationCode = """
            class NewReflectionOnlyUiTest {
                fun check() {
                    val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.fake.FakeScreenKt")
                    assert(clazz.declaredMethods.isNotEmpty())
                }
            }
        """.trimIndent()
        assertTrue(
            "Detector must flag reflection-only UI test under trainingtracker/ui/",
            isReflectionOnlyUiTest(syntheticViolationPath, syntheticViolationCode)
        )
        assertFalse(
            "Synthetic unallowlisted UI test must fail baseline check",
            syntheticViolationPath in baseline
        )

        val banalUiViolationPath = "com/atrainingtracker/banalservice/ui/fake/NewBanalUiReflectionTest.kt"
        assertTrue(
            "Detector must also flag reflection-only UI test under banalservice/ui/",
            isReflectionOnlyUiTest(banalUiViolationPath, syntheticViolationCode)
        )

        // Legitimate protections (REQ-PRO-132.2)
        val testDir = findTestDir()
        val protectedCases = listOf(
            "com/atrainingtracker/trainingtracker/build/AndroidViewModelReflectionContractTest.kt",
            "com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt",
            "com/atrainingtracker/trainingtracker/activities/PermissionOnboardingLaunchContractTest.kt",
            "com/atrainingtracker/trainingtracker/migration/DatabaseSchemaRegistryParityContractTest.kt",
            "com/atrainingtracker/trainingtracker/zones/HrvDfaA1SettingsContractTest.kt",
            "com/atrainingtracker/trainingtracker/ui/navigation/CoreDependencyAlignmentTest.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepositoryDeleteTest.kt",
            "com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarLightQuickSwitchSheetTest.kt",
            "com/atrainingtracker/trainingtracker/ui/tracking/controltracking/SensorSourceDialogContractTest.kt"
        )
        for (relPath in protectedCases) {
            val file = File(testDir, relPath)
            assertTrue("Protected test file must exist on disk: $relPath", file.exists())
            assertFalse(
                "Legitimate test must NOT be flagged as reflection-only UI test: $relPath",
                isReflectionOnlyUiTest(relPath, file.readText())
            )
        }
    }

    /**
     * TST-PRO-132.3: Verifies docs/coding_standards.md §5.4 and Stage 4/5 skills mandate
     * behavioral Compose UI testing via createComposeRule().
     */
    @Test
    @Tst("TST-PRO-132.3")
    fun testBehavioralComposeMandate_codingStandardsAndSkillsAligned() {
        val codingStandards = findRepoRootFile("docs/coding_standards.md").readText()
        assertTrue(
            "docs/coding_standards.md §5.4 must mandate createComposeRule() behavioral UI verification",
            codingStandards.contains("createComposeRule()") && codingStandards.contains("UiReflectionOnlyTestAuditContractTest")
        )
        assertTrue(
            "docs/coding_standards.md §5.4 must preserve legitimate excision/decoupling reflection guidance",
            codingStandards.contains("Excision/decoupling")
        )

        val stage4 = findRepoRootFile(".agents/skills/stage4-implementation/SKILL.md").readText()
        assertTrue(
            "Stage 4 skill must mandate createComposeRule() behavioral Compose UI tests",
            stage4.contains("createComposeRule()")
        )

        val stage5 = findRepoRootFile(".agents/skills/stage5-verification/SKILL.md").readText()
        assertTrue(
            "Stage 5 skill must mandate createComposeRule() behavioral Compose UI verification",
            stage5.contains("createComposeRule()")
        )
    }
}
