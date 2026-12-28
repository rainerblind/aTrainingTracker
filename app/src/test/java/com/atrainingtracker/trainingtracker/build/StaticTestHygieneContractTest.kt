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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static test-suite hygiene contract test enforcing:
 * - Zero tautological `assertTrue(..., true)` / `assertFalse(..., false)` assertions (REQ-PRO-175.2, TST-PRO-175.2)
 * - Downward-ratcheting `@Tst(...)` annotation baseline over `@Test`-bearing files (REQ-PRO-175.3, TST-PRO-175.3)
 * - Kotlin-only unit test suite and Robolectric `sdk=34` alignment (REQ-PRO-175.4, TST-PRO-175.4)
 */
class StaticTestHygieneContractTest {

    companion object {
        private const val UNTAGGED_TST_BASELINE_CEILING = 1139
        private const val ALLOWED_SDK_OUTLIER = "com/atrainingtracker/trainingtracker/ui/tracking/controltracking/SensorSourceDialogContractTest.kt"

        private val TAUTOLOGICAL_TRUE_REGEX =
            Regex("""\bassertTrue\s*\(\s*(?:"(?:[^"\\]|\\.)*"\s*,\s*)?true\s*\)""")
        private val TAUTOLOGICAL_FALSE_REGEX =
            Regex("""\bassertFalse\s*\(\s*(?:"(?:[^"\\]|\\.)*"\s*,\s*)?false\s*\)""")
        private val TEST_ANNOTATION_REGEX = Regex("""@(?:org\.junit\.)?Test\b""")
        private val TST_ANNOTATION_REGEX =
            Regex("""@(?:com\.atrainingtracker\.trainingtracker\.testing\.)?Tst\b""")
        private val CONFIG_SDK_REGEX = Regex("""@Config\s*\([^)]*sdk\s*=\s*\[([^\]]+)\]""")
        private val MOCKK_CALL_START_REGEX = Regex("""\bmockk(Static|Object|Constructor)\s*\(""")
        private val UNMOCKK_CALL_START_REGEX = Regex("""\bunmockk(All|Static|Object|Constructor)\s*\(""")
        private val AFTER_ANNOTATION_REGEX =
            Regex("""@(?:org\.junit\.)?After(?:Class)?\b|@(?:org\.junit\.jupiter\.api\.)?After(?:Each|All)\b""")
        private val AFTER_METHOD_SIGNATURE_REGEX =
            Regex("""\b(?:fun|void)\s+[A-Za-z_][A-Za-z0-9_]*\s*\(""")
        private val FINALLY_BLOCK_REGEX = Regex("""\bfinally\b\s*\{""")
        private val UNICODE_CHAR_LITERAL_REGEX = Regex("""^'\\u[0-9a-fA-F]{4}'""")
        private val ESCAPED_CHAR_LITERAL_REGEX = Regex("""^'\\[^'\n\r]'|^'\\''|^'\\\\'""")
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

    private fun loadUntaggedBaseline(): Set<String> {
        val file = findRepoRootFile("app/tst-annotation-baseline.txt", "tst-annotation-baseline.txt")
        return file.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toSet()
    }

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
     * (`'"'`, `'\''`, `'\\'`), and line numbers.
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

    internal fun findTautologicalAssertions(source: String): List<String> {
        val cleaned = stripCommentsPreservingStrings(source)
        val hits = mutableListOf<String>()
        TAUTOLOGICAL_TRUE_REGEX.findAll(cleaned).forEach { hits.add(it.value.replace(Regex("""\s+"""), " ")) }
        TAUTOLOGICAL_FALSE_REGEX.findAll(cleaned).forEach { hits.add(it.value.replace(Regex("""\s+"""), " ")) }
        return hits
    }

    internal fun isUntaggedTestFile(source: String): Boolean {
        val cleaned = stripCommentsPreservingStrings(source)
        return TEST_ANNOTATION_REGEX.containsMatchIn(cleaned) && !TST_ANNOTATION_REGEX.containsMatchIn(cleaned)
    }

    internal fun stripCommentsAndStrings(source: String): String {
        val noComments = stripCommentsPreservingStrings(source)
        val out = StringBuilder(noComments.length)
        var i = 0
        val n = noComments.length
        while (i < n) {
            when {
                noComments.startsWith("\"\"\"", i) -> {
                    val end = findRawStringEnd(noComments, i)
                    for (k in i until end) {
                        if (noComments[k] == '\n') out.append('\n')
                    }
                    out.append("\"\"")
                    i = end
                }
                noComments[i] == '"' -> {
                    val end = findQuotedStringEnd(noComments, i)
                    out.append("\"\"")
                    i = end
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

    private fun findMatchingDelimiter(source: String, openIndex: Int, openCh: Char, closeCh: Char): Int {
        var depth = 0
        var i = openIndex
        val n = source.length
        while (i < n) {
            val ch = source[i]
            if (ch == openCh) {
                depth++
            } else if (ch == closeCh) {
                depth--
                if (depth == 0) return i + 1
            }
            i++
        }
        return n
    }

    private fun extractTeardownBlocks(codeOnly: String): String {
        val blocks = mutableListOf<String>()
        FINALLY_BLOCK_REGEX.findAll(codeOnly).forEach { match ->
            val braceStart = codeOnly.indexOf('{', match.range.first)
            if (braceStart != -1) {
                val braceEnd = findMatchingDelimiter(codeOnly, braceStart, '{', '}')
                blocks.add(codeOnly.substring(braceStart, braceEnd))
            }
        }
        AFTER_ANNOTATION_REGEX.findAll(codeOnly).forEach { match ->
            val searchStart = match.range.last + 1
            val sigMatch = AFTER_METHOD_SIGNATURE_REGEX.find(codeOnly, searchStart) ?: return@forEach
            if (sigMatch.range.first - searchStart > 300) return@forEach
            val parenStart = sigMatch.range.last
            val parenEnd = findMatchingDelimiter(codeOnly, parenStart, '(', ')')
            var idx = parenEnd
            val n = codeOnly.length
            while (idx < n && codeOnly[idx] != '{' && codeOnly[idx] != '=') {
                idx++
            }
            if (idx < n) {
                if (codeOnly[idx] == '{') {
                    val braceEnd = findMatchingDelimiter(codeOnly, idx, '{', '}')
                    blocks.add(codeOnly.substring(idx, braceEnd))
                } else {
                    val nl = codeOnly.indexOf('\n', idx)
                    blocks.add(codeOnly.substring(idx, if (nl == -1) n else nl))
                }
            }
        }
        return blocks.joinToString("\n")
    }

    private fun extractMockkTargets(code: String, startRegex: Regex): Set<Pair<String, String>> {
        val hits = linkedSetOf<Pair<String, String>>()
        startRegex.findAll(code).forEach { match ->
            val kind = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(code, openParen, '(', ')')
            if (kind == "All") {
                hits.add("All" to "")
            } else {
                val inner = code.substring(openParen + 1, (closeParen - 1).coerceAtLeast(openParen + 1))
                var parenDepth = 0
                var angleDepth = 0
                val current = StringBuilder()
                val rawArgs = mutableListOf<String>()
                for (ch in inner) {
                    when (ch) {
                        '(', '[', '{' -> parenDepth++
                        ')', ']', '}' -> parenDepth--
                        '<' -> angleDepth++
                        '>' -> if (angleDepth > 0) angleDepth--
                    }
                    if (ch == ',' && parenDepth == 0 && angleDepth == 0) {
                        rawArgs.add(current.toString())
                        current.setLength(0)
                    } else {
                        current.append(ch)
                    }
                }
                rawArgs.add(current.toString())
                for (arg in rawArgs) {
                    val normalized = arg.replace(Regex("""\s+"""), "")
                    if (normalized.isNotEmpty() && !normalized.contains('=')) {
                        hits.add(kind to normalized)
                    }
                }
            }
        }
        return hits
    }

    private fun matchesMockTarget(mocked: String, cleaned: String): Boolean =
        mocked == cleaned || mocked.endsWith(".$cleaned") || cleaned.endsWith(".$mocked")

    internal fun findUncleanedMockkGlobalMocks(source: String): List<String> {
        val codeOnly = stripCommentsAndStrings(source)
        val mockedCalls = extractMockkTargets(codeOnly, MOCKK_CALL_START_REGEX)
            .sortedWith(compareBy({ it.first }, { it.second }))
        if (mockedCalls.isEmpty()) return emptyList()

        val teardownCode = extractTeardownBlocks(codeOnly)
        val cleanedCalls = extractMockkTargets(teardownCode, UNMOCKK_CALL_START_REGEX)
        if (("All" to "") in cleanedCalls) return emptyList()

        val uncleaned = mockedCalls.filter { (kind, target) ->
            cleanedCalls.none { (cKind, cTarget) ->
                cKind == kind && matchesMockTarget(target, cTarget)
            }
        }
        if (uncleaned.isEmpty()) return emptyList()

        val summary = uncleaned.joinToString(", ") { (kind, target) -> "mockk$kind($target)" }
        return listOf("$summary (missing matching unmockk* inside @After or finally)")
    }

    @Test
    @Tst("TST-PRO-175.2")
    fun testZeroTautologicalAssertionsInUnitTests() {
        val testDir = findTestDir()
        val violations = mutableListOf<String>()

        testDir.walkTopDown().forEach { file ->
            if ((file.name.endsWith(".kt") || file.name.endsWith(".java")) &&
                file.name != "StaticTestHygieneContractTest.kt"
            ) {
                val hits = findTautologicalAssertions(file.readText())
                if (hits.isNotEmpty()) {
                    val rel = file.relativeTo(testDir).invariantSeparatorsPath
                    violations.add("$rel: ${hits.joinToString("; ")}")
                }
            }
        }

        assertTrue(
            "Found tautological assertTrue(..., true) / assertFalse(..., false) assertions in app/src/test/ " +
                "(REQ-PRO-175.2):\n  " + violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-175.2")
    fun testTautologyDetector_rejectsSyntheticTautologiesAndIgnoresRealAssertionsAndComments() {
        val syntheticBad = """
            class FakeTautologyTest {
                @Test
                fun bad() {
                    assertTrue(true)
                    assertTrue("always passes", true)
                    assertFalse(false)
                    assertFalse("never fails", false)
                }
            }
        """.trimIndent()
        val hits = findTautologicalAssertions(syntheticBad)
        assertEquals("Must detect all 4 synthetic tautological assertions", 4, hits.size)

        val syntheticGood = """
            class LegitimateAssertionsTest {
                // assertTrue(true) in a comment must not fail
                /* assertFalse("commented", false) */
                @Test
                fun good() {
                    assertTrue(result.isNotEmpty())
                    assertFalse(intent.getBooleanExtra("EXTRA", true))
                    assertTrue("Valid check", intent.getBooleanExtra("EXTRA", false))
                }
            }
        """.trimIndent()
        assertTrue(
            "Legitimate assertions and comments must produce zero tautology hits",
            findTautologicalAssertions(syntheticGood).isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-175.3")
    fun testTstAnnotationRatchet_noUnallowlistedUntaggedTestFiles() {
        val testDir = findTestDir()
        val baseline = loadUntaggedBaseline()
        val detectedUntagged = mutableSetOf<String>()
        var totalTestFiles = 0
        var totalTestMethods = 0
        var annotatedMethods = 0

        testDir.walkTopDown().forEach { file ->
            if (file.name.endsWith(".kt") || file.name.endsWith(".java")) {
                val cleaned = stripCommentsPreservingStrings(file.readText())
                val testCount = TEST_ANNOTATION_REGEX.findAll(cleaned).count()
                if (testCount > 0) {
                    totalTestFiles++
                    totalTestMethods += testCount
                    annotatedMethods += TST_ANNOTATION_REGEX.findAll(cleaned).count()
                    if (!TST_ANNOTATION_REGEX.containsMatchIn(cleaned)) {
                        detectedUntagged.add(file.relativeTo(testDir).invariantSeparatorsPath)
                    }
                }
            }
        }

        val taggedFiles = totalTestFiles - detectedUntagged.size
        val filePct = if (totalTestFiles > 0) (taggedFiles * 100.0) / totalTestFiles else 0.0
        val methodPct = if (totalTestMethods > 0) (annotatedMethods * 100.0) / totalTestMethods else 0.0
        println(
            "INFO [StaticTestHygieneContractTest] @Tst adoption: " +
                "$taggedFiles/$totalTestFiles files (${"%.1f".format(filePct)}%), " +
                "$annotatedMethods/$totalTestMethods @Test methods (${"%.1f".format(methodPct)}%); " +
                "untagged=${detectedUntagged.size}"
        )

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "StaticTestHygieneContractTest(@Tst)",
            detected = detectedUntagged,
            baseline = baseline,
            ceiling = UNTAGGED_TST_BASELINE_CEILING,
            baselineHintPath = "app/tst-annotation-baseline.txt",
            requirementRef = "REQ-PRO-175.3"
        )
    }

    @Test
    @Tst("TST-PRO-175.3")
    fun testTstAnnotationRatchet_rejectsNewUntaggedFileAndAllowsBurnDown() {
        val syntheticUntagged = """
            package com.example
            import org.junit.Test
            class NewUntaggedTest {
                @Test
                fun missingTstAnnotation() {}
            }
        """.trimIndent()
        assertTrue("New @Test file without @Tst must be flagged", isUntaggedTestFile(syntheticUntagged))

        val syntheticTagged = """
            package com.example
            import com.atrainingtracker.trainingtracker.testing.Tst
            import org.junit.Test
            class NewTaggedTest {
                @Test
                @Tst("TST-PRO-175.3")
                fun hasTstAnnotation() {}
            }
        """.trimIndent()
        assertFalse("Tagged @Test file with @Tst must pass", isUntaggedTestFile(syntheticTagged))

        val baseline = setOf("a/LegacyA.kt", "b/LegacyB.kt")
        val regressed = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "StaticTestHygieneContractTest(@Tst)",
            detected = baseline + "c/NewUntaggedTest.kt",
            baseline = baseline,
            ceiling = 2,
            baselineHintPath = "app/tst-annotation-baseline.txt",
            requirementRef = "REQ-PRO-175.3"
        )
        assertFalse("Adding net-new untagged test file must fail", regressed.passed)
        assertTrue(requireNotNull(regressed.failureMessage).contains("c/NewUntaggedTest.kt"))

        val burnedDown = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "StaticTestHygieneContractTest(@Tst)",
            detected = setOf("a/LegacyA.kt"),
            baseline = baseline,
            ceiling = 2,
            baselineHintPath = "app/tst-annotation-baseline.txt",
            requirementRef = "REQ-PRO-175.3"
        )
        assertTrue("Migrating legacy file to @Tst must pass with ratchet hint", burnedDown.passed)
        assertNotNull(burnedDown.ratchetInfo)
        assertTrue(requireNotNull(burnedDown.ratchetInfo).contains("b/LegacyB.kt"))
    }

    @Test
    @Tst("TST-PRO-175.4")
    fun testZeroJavaUnitTestsAndAlignedRobolectricSdk() {
        val testDir = findTestDir()
        val javaFiles = mutableListOf<String>()
        val unexpectedSdkOutliers = mutableListOf<String>()

        testDir.walkTopDown().forEach { file ->
            if (file.name.endsWith(".java")) {
                javaFiles.add(file.relativeTo(testDir).invariantSeparatorsPath)
            }
            if (file.name.endsWith(".kt") || file.name.endsWith(".java")) {
                val rel = file.relativeTo(testDir).invariantSeparatorsPath
                val cleaned = stripCommentsPreservingStrings(file.readText())
                CONFIG_SDK_REGEX.findAll(cleaned).forEach { match ->
                    val sdk = match.groupValues[1].trim()
                    if (sdk != "34" && rel != ALLOWED_SDK_OUTLIER) {
                        unexpectedSdkOutliers.add("$rel (sdk=[$sdk])")
                    }
                }
            }
        }

        assertTrue(
            "All unit tests in app/src/test/ must be Kotlin (REQ-PRO-175.4), found Java files: $javaFiles",
            javaFiles.isEmpty()
        )
        assertTrue(
            "Unexpected Robolectric @Config(sdk != [34]) outliers found (REQ-PRO-175.4): $unexpectedSdkOutliers",
            unexpectedSdkOutliers.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-189.2")
    fun testZeroUncleanedMockkGlobalMocksInUnitTests() {
        val testDir = findTestDir()
        val violations = mutableListOf<String>()

        testDir.walkTopDown().forEach { file ->
            if ((file.name.endsWith(".kt") || file.name.endsWith(".java")) &&
                file.name != "StaticTestHygieneContractTest.kt"
            ) {
                val hits = findUncleanedMockkGlobalMocks(file.readText())
                if (hits.isNotEmpty()) {
                    val rel = file.relativeTo(testDir).invariantSeparatorsPath
                    violations.add("$rel: ${hits.joinToString("; ")}")
                }
            }
        }

        assertTrue(
            "Found mockkStatic/mockkObject/mockkConstructor without unmockk* + @After/finally cleanup (REQ-PRO-189.2):\n  " +
                violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-189.2")
    fun testUncleanedMockkDetector_rejectsSyntheticLeakAndAllowsCleanup() {
        val leakNoUnmockk = """
            class LeakyStaticTest {
                @Before fun setUp() { mockkStatic(Log::class) }
            }
        """.trimIndent()
        assertFalse(
            "Must flag mockkStatic without unmockk*",
            findUncleanedMockkGlobalMocks(leakNoUnmockk).isEmpty()
        )

        val leakNoAfterOrFinally = """
            class LeakyInlineTest {
                @Test fun bad() {
                    mockkObject(Foo)
                    mockkConstructor(Bar::class)
                    unmockkObject(Foo)
                }
            }
        """.trimIndent()
        assertFalse(
            "Must flag mockkObject/mockkConstructor lacking @After or finally guard",
            findUncleanedMockkGlobalMocks(leakNoAfterOrFinally).isEmpty()
        )

        val cleanWithAfter = """
            class CleanAfterTest {
                @Before fun setUp() { mockkStatic(Log::class) }
                @After fun tearDown() { unmockkAll() }
            }
        """.trimIndent()
        assertTrue(
            "Clean @After unmockkAll() must pass",
            findUncleanedMockkGlobalMocks(cleanWithAfter).isEmpty()
        )

        val cleanWithFinallyAndComments = """
            class CleanFinallyTest {
                // mockkStatic(Log::class) in comment must be ignored
                /* outer /* inner unmockkAll() */ /* still inside comment */ */
                @Test fun ok() {
                    val literal = "mockkConstructor(Intent::class)"
                    val ch = '"'
                    val escaped = '\''
                    val backslash = '\\'
                    val raw = ${'"'}${'"'}${'"'}mockkObject(Ignored)${'"'}${'"'}${'"'}${'"'}
                    mockkConstructor(Intent::class)
                    try { } finally { unmockkConstructor(Intent::class) }
                }
            }
        """.trimIndent()
        assertTrue(
            "Clean try/finally unmockkConstructor must pass and char/raw-string/nested comments handled accurately",
            findUncleanedMockkGlobalMocks(cleanWithFinallyAndComments).isEmpty()
        )

        val leakAfterCharLiteralAndNestedComment = """
            class LexerBoundaryLeakTest {
                /* outer /* inner */ mockkStatic(Log::class) */
                @Test fun run() {
                    val quote = '"'
                    mockkStatic(Log::class)
                }
            }
        """.trimIndent()
        assertFalse(
            "Quote char literal '\"' must not swallow subsequent mockkStatic leak",
            findUncleanedMockkGlobalMocks(leakAfterCharLiteralAndNestedComment).isEmpty()
        )

        val nestedBlockCommentIgnoresFakeCalls = """
            class NestedCommentOnlyTest {
                /* outer /* inner */ mockkStatic(Log::class) */
                @Test fun ok() {}
            }
        """.trimIndent()
        assertTrue(
            "Nested block comment /* /* */ ... */ must hide inner/trailing tokens completely",
            findUncleanedMockkGlobalMocks(nestedBlockCommentIgnoresFakeCalls).isEmpty()
        )

        val mixedKindsOnlyOneCleanedInFinally = """
            class MixedKindPartialCleanupTest {
                @Test fun partial() {
                    mockkObject(Foo)
                    mockkConstructor(Bar::class)
                    try { } finally { unmockkObject(Foo) }
                }
            }
        """.trimIndent()
        assertFalse(
            "Mixed kinds with only one unmocked in finally must be flagged",
            findUncleanedMockkGlobalMocks(mixedKindsOnlyOneCleanedInFinally).isEmpty()
        )

        val multiStaticOnlyOneCleanedInAfter = """
            class MultiTargetPartialCleanupTest {
                @Before fun setUp() {
                    mockkStatic(Foo::class)
                    mockkStatic(Bar::class)
                }
                @After fun tearDown() {
                    unmockkStatic(Foo::class)
                }
            }
        """.trimIndent()
        assertFalse(
            "Multiple mockkStatic targets with only one unmocked in @After must be flagged",
            findUncleanedMockkGlobalMocks(multiStaticOnlyOneCleanedInAfter).isEmpty()
        )

        val unrelatedAfterWithInlineUnmockk = """
            class UnrelatedAfterTest {
                @Test fun leakyInline() {
                    mockkStatic(Log::class)
                    unmockkAll()
                }
                @After fun tearDown() {
                    Dispatchers.resetMain()
                }
            }
        """.trimIndent()
        assertFalse(
            "Unrelated @After paired with inline unguarded unmockkAll() in test body must be flagged",
            findUncleanedMockkGlobalMocks(unrelatedAfterWithInlineUnmockk).isEmpty()
        )
    }
}
