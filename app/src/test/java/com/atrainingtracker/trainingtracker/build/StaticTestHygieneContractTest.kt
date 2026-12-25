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

    internal fun stripCommentsPreservingStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            when {
                source.startsWith("\"\"\"", i) -> {
                    val end = source.indexOf("\"\"\"", i + 3)
                    if (end == -1) {
                        out.append(source, i, n)
                        break
                    }
                    out.append(source, i, end + 3)
                    i = end + 3
                }
                source[i] == '"' -> {
                    out.append('"')
                    i++
                    while (i < n) {
                        val ch = source[i]
                        out.append(ch)
                        if (ch == '\\' && i + 1 < n) {
                            out.append(source[i + 1])
                            i += 2
                            continue
                        }
                        if (ch == '"') {
                            i++
                            break
                        }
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
                    val end = source.indexOf("*/", i + 2)
                    if (end == -1) break
                    for (k in i until end + 2) {
                        if (source[k] == '\n') out.append('\n')
                    }
                    i = end + 2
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
}
