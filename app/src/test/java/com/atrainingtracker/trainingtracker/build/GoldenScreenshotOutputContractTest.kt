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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural contract test enforcing that Robolectric and JVM unit tests under `app/src/test*`
 * NEVER write PNG files directly into git-tracked `docs/` directories bypassing
 * [com.atrainingtracker.testing.GoldenScreenshotOutput] (`REQ-PRO-184`, `TST-PRO-184`, `ATT-10284`,
 * KW50 `test/` code review finding `G-03`).
 */
class GoldenScreenshotOutputContractTest {

    companion object {
        private val EXCLUDED_FILES = setOf(
            "com/atrainingtracker/testing/GoldenScreenshotOutput.kt",
            "com/atrainingtracker/testing/GoldenScreenshotOutputTest.kt",
            "com/atrainingtracker/trainingtracker/build/GoldenScreenshotOutputContractTest.kt"
        )

        private val DOCS_TARGET_REGEX = Regex(
            """(?:docs/engineering/(?:walkthroughs|test_evidence)|docs/guide|docs/store_presence|docs/[^\s"'`]*\.png)"""
        )
        private val DOCS_PNG_TARGET_REGEX = Regex(
            """docs/[^\s"'`]*\.png"""
        )
        private val REPO_ROOT_PROBE_REGEX = Regex(
            """(?:File\s*\([^()\n]*docs(?:/engineering(?:/(?:walkthroughs(?:/img)?|test_evidence))?)?["']\s*\)|"[^"\n]*docs(?:/engineering(?:/(?:walkthroughs(?:/img)?|test_evidence))?)?")\s*\.\s*(?:exists|isDirectory|isFile)\s*\(\s*\)"""
        )
        private val CUSTOM_EXPORT_BYPASS_REGEX = Regex(
            """(?:Boolean\.getBoolean|System\.getProperty)\s*\(\s*"att\d*\.(?:export|capture)[._]?[Ss]creenshots"\s*\)|System\.getenv\s*\(\s*"ATT\d*_(?:CAPTURE|EXPORT)_SCREENSHOTS"\s*\)"""
        )
        private val WRITE_CALL_REGEX = Regex(
            """\b(?:FileOutputStream|BufferedOutputStream|FileWriter|PrintWriter)\s*\(|\.\s*(?:outputStream|writeBytes|writeText|sink|copyTo)\s*\(|\bFiles\.(?:write(?:String|Bytes)?|newOutputStream|copy)\s*\(|\bImageIO\.write\s*\("""
        )
        private val PNG_COMPRESS_REGEX = Regex(
            """\.\s*compress\s*\(\s*(?:android\.graphics\.)?Bitmap\.CompressFormat\.PNG\b|\bImageIO\.write\s*\([^)]*["']png["']"""
        )
        private val GOLDEN_CALL_REGEX = Regex(
            """GoldenScreenshotOutput\s*\.\s*(?:saveBitmapPng|resolveOutputFile)\s*\("""
        )

        private val RAW_STRING_REGEX = Regex("\"\"\"([\\s\\S]*?)\"\"\"")
        private val SIMPLE_VAL_REGEX = Regex(
            """\b(?:const\s+)?(?:val|var|String)\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*String)?\s*=\s*"([^"\n]*)""""
        )
        private val CONCAT_REGEX = Regex(""""([^"\n]*)"\s*\+\s*"([^"\n]*)"""")
        private val JOINED_CALL_REGEX = Regex("""\b(?:listOf|arrayOf|Paths\.get|Path\.of|File)\s*\(([^()]*)\)""")
        private val QUOTED_ARG_REGEX = Regex(""""([^"\n]*)"""")
        private val RESOLVE_REGEX = Regex(""""([^"\n]*)"\s*\)\s*\.\s*resolve\s*\(\s*"([^"\n]*)"\s*\)""")
        private val PURE_STRING_DECL_REGEX = Regex(
            """^\s*(?:(?:private|internal|protected|public)\s+)?(?:const\s+)?(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*String)?\s*=\s*"[^"\n]*"\s*$"""
        )
        private val LEGACY_ASSET_DECL_REGEX = Regex(
            """^\s*(?:(?:private|internal|protected|public)\s+)?(?:val|var)\s+legacyAsset\s*="""
        )
        private val LEGACY_ASSET_IDENT_REGEX = Regex("""\blegacyAsset\b""")
        private val LEGACY_ASSET_READONLY_CALL_REGEX = Regex(
            """\blegacyAsset\s*\.\s*(?:exists|length|isFile)\s*\(\s*\)"""
        )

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

        internal fun normalizePathExpressions(strippedSource: String): String {
            var code = strippedSource
                .replace("\${File.separator}", "/")
                .replace("File.separatorChar", "\"/\"")
                .replace("File.separator", "\"/\"")

            code = RAW_STRING_REGEX.replace(code) { m ->
                val inner = m.groupValues[1].replace("\"", "\\\"").replace("\r", "").replace("\n", " ")
                "\"$inner\""
            }

            repeat(5) {
                val localVars = mutableMapOf<String, String>()
                SIMPLE_VAL_REGEX.findAll(code).forEach { m ->
                    localVars[m.groupValues[1]] = m.groupValues[2]
                }
                if (localVars.isNotEmpty()) {
                    code = Regex("""\$\{([A-Za-z_][A-Za-z0-9_]*)\}""").replace(code) { m ->
                        localVars[m.groupValues[1]] ?: m.value
                    }
                    code = Regex("""\$([A-Za-z_][A-Za-z0-9_]*)""").replace(code) { m ->
                        localVars[m.groupValues[1]] ?: m.value
                    }
                    code = Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*\+\s*([A-Za-z_][A-Za-z0-9_]*)\b""").replace(code) { m ->
                        val v1 = localVars[m.groupValues[1]]
                        val v2 = localVars[m.groupValues[2]]
                        when {
                            v1 != null && v2 != null -> "\"$v1$v2\""
                            v1 != null -> "\"$v1\" + ${m.groupValues[2]}"
                            v2 != null -> "${m.groupValues[1]} + \"$v2\""
                            else -> m.value
                        }
                    }
                    code = Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*\+\s*"""").replace(code) { m ->
                        val v = localVars[m.groupValues[1]]
                        if (v != null) "\"$v" else m.value
                    }
                    code = Regex(""""\s*\+\s*([A-Za-z_][A-Za-z0-9_]*)\b""").replace(code) { m ->
                        val v = localVars[m.groupValues[1]]
                        if (v != null) "$v\"" else m.value
                    }
                }
                code = CONCAT_REGEX.replace(code) { m ->
                    "\"${m.groupValues[1]}${m.groupValues[2]}\""
                }
                code = JOINED_CALL_REGEX.replace(code) { m ->
                    val rawArgs = m.groupValues[1]
                    val expandedArgs = if (localVars.isNotEmpty()) {
                        rawArgs.split(",").joinToString(",") { part ->
                            val t = part.trim()
                            val v = localVars[t]
                            if (v != null) "\"$v\"" else part
                        }
                    } else {
                        rawArgs
                    }
                    val args = QUOTED_ARG_REGEX.findAll(expandedArgs).map { it.groupValues[1] }.toList()
                    if (args.size >= 2 && expandedArgs.replace(QUOTED_ARG_REGEX, "").replace(",", "").isBlank()) {
                        val joined = args.joinToString("/").replace("//", "/")
                        "\"$joined\""
                    } else {
                        m.value
                    }
                }
                code = RESOLVE_REGEX.replace(code) { m ->
                    val joined = "${m.groupValues[1].trimEnd('/')}/${m.groupValues[2].trimStart('/')}"
                    "\"$joined\")"
                }
                code = Regex(""""([^"\n]*)"\s*\.\s*resolve\s*\(\s*"([^"\n]*)"\s*\)""").replace(code) { m ->
                    val joined = "${m.groupValues[1].trimEnd('/')}/${m.groupValues[2].trimStart('/')}"
                    "\"$joined\""
                }
            }
            return code
        }

        /**
         * Strips `GoldenScreenshotOutput.saveBitmapPng(...)` and `GoldenScreenshotOutput.resolveOutputFile(...)`
         * call arguments (matching balanced parentheses) so legitimate `GoldenScreenshotOutput` calls do not
         * appear as unguarded `docs/` target references.
         */
        internal fun stripGoldenCalls(code: String): String {
            val out = StringBuilder(code.length)
            var idx = 0
            while (idx < code.length) {
                val match = GOLDEN_CALL_REGEX.find(code, idx)
                if (match == null) {
                    out.append(code, idx, code.length)
                    break
                }
                out.append(code, idx, match.range.first)
                out.append("GoldenScreenshotOutputCall()")
                var pos = match.range.last + 1
                var depth = 1
                var inQuote = false
                while (pos < code.length && depth > 0) {
                    val c = code[pos]
                    if (c == '\\' && inQuote && pos + 1 < code.length) {
                        pos += 2
                        continue
                    }
                    if (c == '"') {
                        inQuote = !inQuote
                    } else if (!inQuote) {
                        if (c == '(') depth++
                        else if (c == ')') depth--
                    }
                    pos++
                }
                idx = pos
            }
            return out.toString()
        }

        /**
         * Detects direct `docs/` PNG writes or custom export-flag bypasses in test source code.
         * Returns human-readable violation reasons, or an empty list if compliant.
         */
        internal fun detectDirectDocsPngWrites(source: String): List<String> {
            val stripped = stripCommentsPreservingStrings(source)
            val normalized = normalizePathExpressions(stripped)
            val withoutGolden = stripGoldenCalls(normalized)
            val violations = mutableListOf<String>()

            if (CUSTOM_EXPORT_BYPASS_REGEX.containsMatchIn(withoutGolden)) {
                violations.add("Custom screenshot export property bypass (use GoldenScreenshotOutput / -DupdateGoldenScreenshots=true)")
            }

            // Scrub repoRoot existence probes as substrings (never dropping whole lines),
            // exclude unused golden-only string constants, and allow strictly read-only legacyAsset checks.
            val allLines = withoutGolden.lines().map { REPO_ROOT_PROBE_REGEX.replace(it, "") }
            val legacyAssetRead = allLines.any { LEGACY_ASSET_READONLY_CALL_REGEX.containsMatchIn(it) }
            val legacyAssetAllStrictReadOnly = legacyAssetRead && allLines.all { line ->
                val trimmed = line.trim()
                if (!LEGACY_ASSET_IDENT_REGEX.containsMatchIn(trimmed)) {
                    true
                } else if (LEGACY_ASSET_DECL_REGEX.containsMatchIn(trimmed)) {
                    val rhs = trimmed.substringAfter('=')
                    !LEGACY_ASSET_IDENT_REGEX.containsMatchIn(rhs)
                } else {
                    val withoutReadCalls = LEGACY_ASSET_READONLY_CALL_REGEX.replace(trimmed, "")
                    !LEGACY_ASSET_IDENT_REGEX.containsMatchIn(withoutReadCalls)
                }
            }
            val nonProbeLines = allLines.filterIndexed { idx, line ->
                val trimmed = line.trim()
                val isReadOnlyLegacyAsset =
                    legacyAssetAllStrictReadOnly && LEGACY_ASSET_IDENT_REGEX.containsMatchIn(trimmed)
                val declMatch = PURE_STRING_DECL_REGEX.matchEntire(trimmed)
                val isGoldenOnlyConst = if (declMatch != null) {
                    val varName = declMatch.groupValues[1]
                    val idRegex = Regex("""\b${Regex.escape(varName)}\b""")
                    allLines.withIndex().none { (otherIdx, otherLine) ->
                        otherIdx != idx && idRegex.containsMatchIn(otherLine)
                    }
                } else {
                    false
                }
                !isReadOnlyLegacyAsset && !isGoldenOnlyConst
            }.joinToString("\n")

            val hasNonGoldenDocsTarget = DOCS_TARGET_REGEX.containsMatchIn(nonProbeLines)
            val hasFileWrite = WRITE_CALL_REGEX.containsMatchIn(withoutGolden)
            val hasPngWrite = PNG_COMPRESS_REGEX.containsMatchIn(withoutGolden) ||
                Regex("""\.writeBytes\s*\(""").containsMatchIn(withoutGolden) ||
                DOCS_PNG_TARGET_REGEX.containsMatchIn(nonProbeLines)

            if (hasNonGoldenDocsTarget && hasFileWrite && hasPngWrite) {
                // Verify it's not merely a file that reads docs/ + writes an unrelated temp/cache PNG
                val lines = nonProbeLines.lines()
                val docsWriteLines = lines.mapIndexedNotNull { idx, line ->
                    if (DOCS_TARGET_REGEX.containsMatchIn(line) &&
                        !line.contains("assertTrue") &&
                        !line.contains("assertFalse") &&
                        !line.contains("readText") &&
                        !line.contains("readLines") &&
                        !line.contains("decodeFile")
                    ) {
                        "L${idx + 1}: ${line.trim()}"
                    } else {
                        null
                    }
                }
                if (docsWriteLines.isNotEmpty()) {
                    violations.add(
                        "Direct docs/ PNG write bypassing GoldenScreenshotOutput: " +
                            docsWriteLines.take(3).joinToString(" | ")
                    )
                }
            }
            return violations
        }
    }

    private fun findTestRoots(): List<File> {
        val candidates = listOf(
            "app/src/test/java",
            "src/test/java",
            "../app/src/test/java",
            "app/src/testPlay/java",
            "src/testPlay/java",
            "app/src/testOpensource/java",
            "src/testOpensource/java"
        )
        val resolved = candidates.mapNotNull { rel ->
            val f = File(rel)
            if (f.exists() && f.isDirectory) f.canonicalFile else null
        }.distinct()
        check(resolved.isNotEmpty()) {
            "Could not locate test source directories from ${File(".").canonicalPath}"
        }
        return resolved
    }

    @Test
    @Tst("TST-PRO-184.1", "TST-PRO-184.3")
    fun testNoDirectDocsPngWritesInUnitTests() {
        val roots = findTestRoots()
        val violations = mutableListOf<String>()

        roots.forEach { root ->
            root.walkTopDown().forEach { file ->
                if (file.name.endsWith(".kt") || file.name.endsWith(".java")) {
                    val rel = file.relativeTo(root).invariantSeparatorsPath
                    if (rel !in EXCLUDED_FILES) {
                        val hits = detectDirectDocsPngWrites(file.readText())
                        if (hits.isNotEmpty()) {
                            violations.add("$rel -> ${hits.joinToString("; ")}")
                        }
                    }
                }
            }
        }

        assertTrue(
            "Found unit test(s) writing PNGs directly into docs/ bypassing GoldenScreenshotOutput " +
                "(REQ-PRO-184, ATT-10284):\n  " + violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-184.2", "TST-PRO-184.3")
    fun testContractDetector_flagsDirectDocsPngWritesAndAllowsGoldenOutput() {
        val directWriteSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class BadScreenshotTest {
                fun capture(bmp: Bitmap) {
                    val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
                    val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9999_bad.png")
                    FileOutputStream(outFile).use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            }
        """.trimIndent()
        assertFalse(
            "Direct FileOutputStream write into docs/ must be rejected",
            detectDirectDocsPngWrites(directWriteSnippet).isEmpty()
        )

        val concatEvasionSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class EvasionScreenshotTest {
                fun capture(bmp: Bitmap) {
                    val base = "docs/engineering"
                    val sub = "/test_evidence/tickets/ATT-9999/screenshots/evade.png"
                    val outFile = File(base + sub)
                    FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        """.trimIndent()
        assertFalse(
            "Concatenated docs/ path evasion must be rejected",
            detectDirectDocsPngWrites(concatEvasionSnippet).isEmpty()
        )

        val customFlagBypassSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class CustomFlagTest {
                fun capture(bmp: Bitmap) {
                    val out = if (java.lang.Boolean.getBoolean("att.exportScreenshots")) {
                        File("docs/engineering/walkthroughs/img/custom.png")
                    } else {
                        File("app/build/outputs/test-screenshots/custom.png")
                    }
                    FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        """.trimIndent()
        assertFalse(
            "Custom -Datt.exportScreenshots bypass must be rejected",
            detectDirectDocsPngWrites(customFlagBypassSnippet).isEmpty()
        )

        val fileJoinVarSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class VarJoinScreenshotTest {
                fun capture(bmp: Bitmap) {
                    val dir = "docs/engineering/test_evidence/tickets/ATT-9999/screenshots"
                    val outFile = File(dir, "evade.png")
                    FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        """.trimIndent()
        assertFalse(
            "File(var, filename) docs/ path evasion must be rejected",
            detectDirectDocsPngWrites(fileJoinVarSnippet).isEmpty()
        )

        val singleLineProbePlusDocsWriteSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class SingleLineProbeTest {
                fun capture(bmp: Bitmap) {
                    val outFile = File(if (File("..", "docs/engineering").exists()) File("..") else File("."), "docs/engineering/walkthroughs/img/bad.png")
                    FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        """.trimIndent()
        assertFalse(
            "Single-line repoRoot probe sharing a line with docs/ PNG target must be rejected",
            detectDirectDocsPngWrites(singleLineProbePlusDocsWriteSnippet).isEmpty()
        )

        val envVarBypassSnippet = """
            package com.example
            class EnvVarBypassTest {
                fun shouldCapture(): Boolean = System.getenv("ATT_CAPTURE_SCREENSHOTS") == "1"
            }
        """.trimIndent()
        assertFalse(
            "System.getenv(\"ATT_CAPTURE_SCREENSHOTS\") bypass must be rejected",
            detectDirectDocsPngWrites(envVarBypassSnippet).isEmpty()
        )

        val copyToDocsPngSnippet = """
            package com.example
            import java.io.File
            class CopyToDocsTest {
                fun export(tmpPng: File) {
                    val outFile = File("docs/engineering/walkthroughs/img/copied.png")
                    tmpPng.copyTo(outFile, overwrite = true)
                }
            }
        """.trimIndent()
        assertFalse(
            "File.copyTo into docs/ PNG must be rejected",
            detectDirectDocsPngWrites(copyToDocsPngSnippet).isEmpty()
        )

        val filesCopyDocsPngSnippet = """
            package com.example
            import java.nio.file.Files
            import java.nio.file.Path
            class FilesCopyDocsTest {
                fun export(tmpPng: Path) {
                    Files.copy(tmpPng, Path.of("docs/engineering/walkthroughs/img/copied.png"))
                }
            }
        """.trimIndent()
        assertFalse(
            "Files.copy into docs/ PNG must be rejected",
            detectDirectDocsPngWrites(filesCopyDocsPngSnippet).isEmpty()
        )

        val legacyAssetAliasSnippet = """
            package com.example
            import android.graphics.Bitmap
            import java.io.File
            import java.io.FileOutputStream
            class LegacyAssetAliasTest {
                fun capture(bmp: Bitmap) {
                    val legacyAsset = File("docs/engineering/walkthroughs/img/bad.png")
                    assertTrue(legacyAsset.exists())
                    val out = legacyAsset
                    FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        """.trimIndent()
        assertFalse(
            "Aliased legacyAsset write into docs/ must be rejected",
            detectDirectDocsPngWrites(legacyAssetAliasSnippet).isEmpty()
        )

        val compliantGoldenSnippet = """
            package com.example
            import android.graphics.Bitmap
            import com.atrainingtracker.testing.GoldenScreenshotOutput
            import java.io.File
            import java.io.FileOutputStream
            class GoodScreenshotTest {
                private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9840/screenshots"
                fun capture(bmp: Bitmap, cacheDir: File) {
                    // docs/engineering/walkthroughs/img/comment_only.png must not trigger
                    val helperInput = File(cacheDir, "input.png")
                    FileOutputStream(helperInput).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
                    val legacyAsset = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-8953_dfa_a1_inverted_yaxis.png")
                    assertTrue(legacyAsset.exists() && legacyAsset.length() > 0L)
                    val outFile = GoldenScreenshotOutput.saveBitmapPng(
                        bitmap = bmp,
                        trackedRelativePath = "${'$'}screenshotDir/ATT-9999_good.png"
                    )
                    assertTrue(outFile.exists())
                }
            }
        """.trimIndent()
        assertTrue(
            "Compliant GoldenScreenshotOutput + cache PNG write must pass: ${detectDirectDocsPngWrites(compliantGoldenSnippet)}",
            detectDirectDocsPngWrites(compliantGoldenSnippet).isEmpty()
        )
    }
}
