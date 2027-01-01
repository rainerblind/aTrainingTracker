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
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Architectural conformance contract test enforcing layer boundaries, dependency directions,
 * and quantitative resource & timing budgets (docs/architecture.md, REQ-PRO-050, TST-PRO-050,
 * REQ-PRO-052, TST-PRO-052, ATT-6182, ATT-6181).
 *
 * Enforces:
 * 1. UI layer files must not reference raw SQLite *DatabaseManager or *DbHelper singletons
 *    outside the ratcheted baseline allow-list (REQ-PRO-050.1, REQ-PRO-050.3).
 * 2. Domain calculation engines remain pure JVM without Android UI or database coupling (REQ-PRO-050.2).
 *    Audited pure domain/scientific/DSP/spatial/parser/formatter packages also enforce a monotonic
 *    downward ratchet against android.*, com.atrainingtracker.R, and com.google.android.gms.*
 *    imports backing ADR-008 (REQ-PRO-050.6).
 * 3. Tripwires detect unallow-listed UI database references, domain UI/platform imports, or stale baseline entries (REQ-PRO-050.3, REQ-PRO-050.6).
 * 4. docs/architecture.md defines explicit resource and timing budgets (SWE.2.BP4, REQ-PRO-052, REQ-PRO-130).
 */
// Linked test specs: TST-PRO-050, TST-PRO-052, TST-PRO-129, TST-PRO-130, TST-STR-001, TST-DAT-055, TST-ARC-011, TST-ARC-012, TST-ARC-013, TST-ARC-014, TST-ARC-015
class ArchitectureConformanceContractTest {

    companion object {
        private val DB_PATTERN = Regex("""\b[A-Za-z0-9_]*(?:DatabaseManager|DbHelper)\b""")
        private val BLOCK_COMMENT_PATTERN = Regex("""/\*[\s\S]*?\*/""")
        private val LINE_COMMENT_PATTERN = Regex("""//.*""")
        private val SINGLE_PASS_COMMENT_PATTERN = Regex("""//[^\n]*|/\*[\s\S]*?\*/""")

        private val FORBIDDEN_DOMAIN_PATTERNS = listOf(
            Regex("""\bandroid\.view\b"""),
            Regex("""\bandroidx\.compose\b"""),
            Regex("""\bandroid\.widget\b"""),
            Regex("""\b[A-Za-z0-9_]*(?:DatabaseManager|DbHelper)\b""")
        )

        private val FORBIDDEN_DOMAIN_PLATFORM_IMPORT_PATTERN = Regex(
            """^\s*import\s+(?:static\s+)?(?:android\.|com\.atrainingtracker\.R(?:\b|\.)|com\.google\.android\.gms\.)"""
        )

        /**
         * Pure algorithmic, domain, scientific, DSP, spatial, parser, and formatter packages
         * audited for Android SDK / resource / GMS Maps import isolation under ADR-008 (REQ-PRO-050.6).
         * Platform adapter packages (devices/, TrackerService, database/, activities/, UI/map wrappers)
         * are explicitly excluded.
         */
        val DOMAIN_PLATFORM_AUDITED_PACKAGES: List<String> = listOf(
            "com/atrainingtracker/trainingtracker/domain",
            "com/atrainingtracker/trainingtracker/physiology",
            "com/atrainingtracker/trainingtracker/routes",
            "com/atrainingtracker/banalservice/filters",
            "com/atrainingtracker/banalservice/odometry",
            "com/atrainingtracker/banalservice/sensor/formater",
            "com/atrainingtracker/trainingtracker/geo",
            "com/atrainingtracker/trainingtracker/zones",
            "com/atrainingtracker/trainingtracker/tcx",
            "com/atrainingtracker/trainingtracker/climbs",
            "com/atrainingtracker/trainingtracker/tracker/model"
        )

        /**
         * Strict monotonic downward-ratchet baseline of pre-existing files inside
         * [DOMAIN_PLATFORM_AUDITED_PACKAGES] that still import `android.*`, `com.atrainingtracker.R`,
         * or `com.google.android.gms.*` (REQ-PRO-050.6, ADR-008, ATT-11106).
         * Any net-new file (or clean file adding one) fails immediately; any cleaned file MUST be
         * pruned from this set (stale entries fail the downward ratchet).
         */
        val BASELINE_ALLOWED_DOMAIN_PLATFORM_IMPORTS: Set<String> = setOf(
            "com/atrainingtracker/banalservice/filters/FilterManager.kt",
            "com/atrainingtracker/banalservice/filters/FilterType.kt",
            "com/atrainingtracker/banalservice/filters/MaxValueFilter.kt",
            "com/atrainingtracker/banalservice/filters/TimedMovingAverageFilter.kt",
            "com/atrainingtracker/banalservice/odometry/MultisportTransitionBridge.kt",
            "com/atrainingtracker/banalservice/odometry/PhoneCarriageMode.kt",
            "com/atrainingtracker/banalservice/odometry/PhoneRawBaroSidecarExtractor.kt",
            "com/atrainingtracker/banalservice/odometry/RawSidecarPdrRtsRefiner.kt",
            "com/atrainingtracker/banalservice/odometry/VehicleDrivingBridge.kt",
            "com/atrainingtracker/banalservice/sensor/formater/BatteryRemainingTimeFormatter.kt",
            "com/atrainingtracker/banalservice/sensor/formater/GroundContactBalanceFormatter.kt",
            "com/atrainingtracker/banalservice/sensor/formater/PhoneCarriageModeFormatter.kt",
            "com/atrainingtracker/trainingtracker/climbs/Climb.kt",
            "com/atrainingtracker/trainingtracker/climbs/ClimbDeduplicator.kt",
            "com/atrainingtracker/trainingtracker/climbs/ClimbDetector.kt",
            "com/atrainingtracker/trainingtracker/climbs/LiveClimbsRepository.kt",
            "com/atrainingtracker/trainingtracker/climbs/WorkoutClimbIngestionCoordinator.kt",
            "com/atrainingtracker/trainingtracker/domain/crop/CropSamplePoint.kt",
            "com/atrainingtracker/trainingtracker/domain/crop/CropWorkoutMath.kt",
            "com/atrainingtracker/trainingtracker/geo/GeoMath.kt",
            "com/atrainingtracker/trainingtracker/geo/PathPoint.kt",
            "com/atrainingtracker/trainingtracker/geo/PolylineProgressTracker.kt",
            "com/atrainingtracker/trainingtracker/routes/AndroidGeoDistance.kt",
            "com/atrainingtracker/trainingtracker/routes/ElevationAwareEtaCalculator.kt",
            "com/atrainingtracker/trainingtracker/routes/ForkModels.kt",
            "com/atrainingtracker/trainingtracker/routes/ForkNavigationRepository.kt",
            "com/atrainingtracker/trainingtracker/routes/ForkRouteMatcher.kt",
            "com/atrainingtracker/trainingtracker/routes/GpxRouteImporter.kt",
            "com/atrainingtracker/trainingtracker/routes/HomeLocationResolver.kt",
            "com/atrainingtracker/trainingtracker/routes/NavigationAudioAlertManager.kt",
            "com/atrainingtracker/trainingtracker/routes/ReturnCorridorSnapper.kt",
            "com/atrainingtracker/trainingtracker/routes/ReturnNavigationRepository.kt",
            "com/atrainingtracker/trainingtracker/routes/RouteAutoDetector.kt",
            "com/atrainingtracker/trainingtracker/routes/RouteDivergenceDetector.kt",
            "com/atrainingtracker/trainingtracker/routes/RouteSegmentMatcher.kt",
            "com/atrainingtracker/trainingtracker/routes/RouteWaypoint.kt",
            "com/atrainingtracker/trainingtracker/routes/StravaRoutesSyncWorker.kt",
            "com/atrainingtracker/trainingtracker/routes/TcxCourseParser.kt",
            "com/atrainingtracker/trainingtracker/routes/TurnByTurnNavigationEngine.kt",
            "com/atrainingtracker/trainingtracker/routes/TurnByTurnNavigationRepository.kt",
            "com/atrainingtracker/trainingtracker/routes/TurnCue.kt",
            "com/atrainingtracker/trainingtracker/routes/TurnCueDetector.kt",
            "com/atrainingtracker/trainingtracker/tracker/model/ExtremaUpdate.kt",
            "com/atrainingtracker/trainingtracker/tracker/model/LiveWorkoutCardStateStore.kt",
            "com/atrainingtracker/trainingtracker/zones/HrvZoneComparisonMath.kt",
            "com/atrainingtracker/trainingtracker/zones/ZoneValidator.kt"
        )

        data class DomainPlatformImportHit(
            val filePath: String,
            val lineNumber: Int,
            val importStatement: String
        )

        private val DATABASE_COMPOSE_IMPORT_PATTERN = Regex("""\bandroidx\.compose\b""")
        private val DATABASE_UPWARD_UI_PATTERN = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\b""")
        private val DATABASE_UPWARD_LAYER_PATTERN = Regex(
            """\bcom\.atrainingtracker\.trainingtracker\.(?:repositories|exporter|cloud)\b"""
        )

        private val FORBIDDEN_DATABASE_UPWARD_PATTERNS = listOf(
            DATABASE_COMPOSE_IMPORT_PATTERN,
            DATABASE_UPWARD_UI_PATTERN,
            DATABASE_UPWARD_LAYER_PATTERN
        )

        /**
         * Fail-closed 0-entry baseline for upward dependencies (`androidx.compose.*`, `ui.*`,
         * `repositories.*`, `exporter.*`, `cloud.*`) from `trainingtracker/database/` and
         * `banalservice/database/` (REQ-DAT-055.1, REQ-PRO-050.5, REQ-PRO-130.3, ATT-10139).
         */
        val BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS: Set<String> = emptySet()

        /**
         * Ratcheted baseline of remaining external files outside `/database/` calling `.getDatabase()`
         * or `.database` directly (REQ-DAT-055.2, REQ-DAT-057.3, REQ-ARC-011.2, REQ-DAT-058.2, REQ-ARC-013.2, ATT-10139, ATT-10157, ATT-10145, ATT-10152, ATT-10207).
         * Non-repository exporters/importers, `ImportEngine`, `OrphanDataDiagnosticHelper`, `WorkoutRepository`, `RoutesRepository`, and `TrackingViewsRepository` have been encapsulated (ceiling = 9).
         */
        val BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS: Set<String> = setOf(
            "com/atrainingtracker/trainingtracker/repositories/MultisportLapSamplesRepositoryHelper.kt",
            "com/atrainingtracker/trainingtracker/repositories/NonCausalAutoPauseSampleStore.kt",
            "com/atrainingtracker/trainingtracker/repositories/RaceResultsStore.kt",
            "com/atrainingtracker/trainingtracker/repositories/SportingJourneyDataPorts.kt",
            "com/atrainingtracker/trainingtracker/repositories/SportingJourneyRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutClusterRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutPauseRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutPauseStore.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutSensorMergeRepository.kt"
        )

        /**
         * Ratcheted baseline of existing UI files referencing DatabaseManager / DbHelper
         * (REQ-PRO-050.3, REQ-DAT-055.3, REQ-DAT-057.1, REQ-DAT-058.1).
         * Enforces downward ratcheting: (baseline - detectedCallers).isEmpty() and size <= 4.
         */
        val BASELINE_ALLOWED_UI_DB_CALLERS: Set<String> = setOf(
            "com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt",
            "com/atrainingtracker/banalservice/ui/devices/devicedata/RawDeviceDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/map/MapInitialLocationResolver.kt"
        )

        /**
         * Two-tier monolith LoC governance thresholds and grandfathered `> 3,000` LoC baseline
         * (REQ-PRO-129.2, TST-PRO-129.2, REQ-DAT-055.6, REQ-DAT-057.2, ATT-10157):
         * - `1,501..3,000` LoC: non-blocking `ADVISORY / WARN` reminding reviewers to confirm cohesion.
         * - `> 3,000` LoC: hard failure for net-new files or upward growth beyond grandfathered entries.
         * `WorkoutRepository.kt` was decomposed into `< 1,000` LoC collaborators in ATT-10157 and removed.
         */
        const val ADVISORY_MONOLITH_LOC_THRESHOLD = 1500
        const val MAX_MONOLITH_LOC_THRESHOLD = 3000
        val MAX_MONOLITH_FILE_LOC_BASELINE: Map<String, Int> = mapOf(
            "com/atrainingtracker/trainingtracker/tracker/TrackerService.java" to 3342
        )

        /**
         * Reformatted target production files guaranteed to remain at 0 semicolon-packed lines
         * (REQ-PRO-129.5, TST-PRO-129.5, ATT-10656).
         */
        val CLEANED_SEMICOLON_PACKING_FILES: List<String> = listOf(
            "com/atrainingtracker/trainingtracker/ui/settings/tuning/AdvancedTuningScreen.kt",
            "com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarOnlineStreamingBridge.kt",
            "com/atrainingtracker/banalservice/devices/bluetooth_le/MyBTLEDevice.java",
            "com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt",
            "com/atrainingtracker/banalservice/devices/AttFusedHorizontalController.kt",
            "com/atrainingtracker/trainingtracker/tracker/TrackerService.java"
        )

        private sealed class LexMode {
            object Normal : LexMode()
            object DoubleString : LexMode()
            object RawString : LexMode()
            class TemplateExpr(var braceDepth: Int) : LexMode()
        }

        /**
         * Lexical state-machine detector for semicolon-packed multi-statement lines in Kotlin/Java
         * production code (REQ-PRO-129.5, TST-PRO-129.5, ATT-10656). Symmetric with Python
         * `tools/auto_gate.py:scan_semicolon_packed_lines`.
         */
        fun findSemicolonPackedLines(content: String, isKotlin: Boolean): List<Pair<Int, String>> {
            val lines = content.split('\n')
            val n = content.length
            var i = 0
            var lineNo = 1
            var inLineComment = false
            var blockCommentDepth = 0
            var inCharLiteral = false
            val lexStack = ArrayDeque<LexMode>().apply { addLast(LexMode.Normal) }
            val delimStack = ArrayDeque<String>()
            var lastWord = ""
            val curWord = StringBuilder()
            val lineTokens = linkedMapOf<Int, MutableList<Pair<String, String?>>>()

            fun addToken(tok: String, ctx: String? = null) {
                lineTokens.getOrPut(lineNo) { mutableListOf() }.add(tok to ctx)
            }

            fun flushWord() {
                if (curWord.isNotEmpty()) {
                    lastWord = curWord.toString()
                    curWord.setLength(0)
                }
            }

            while (i < n) {
                val ch = content[i]
                val nxt = if (i + 1 < n) content[i + 1] else '\u0000'
                if (ch == '\n') {
                    flushWord()
                    inLineComment = false
                    lineNo++
                    i++
                    continue
                }
                if (inLineComment) {
                    i++
                    continue
                }
                if (blockCommentDepth > 0) {
                    if (isKotlin && ch == '/' && nxt == '*') {
                        blockCommentDepth++
                        i += 2
                    } else if (ch == '*' && nxt == '/') {
                        blockCommentDepth--
                        i += 2
                    } else {
                        i++
                    }
                    continue
                }
                if (inCharLiteral) {
                    if (ch == '\\' && i + 1 < n) {
                        i += 2
                    } else if (ch == '\'') {
                        inCharLiteral = false
                        addToken("S")
                        i++
                    } else {
                        i++
                    }
                    continue
                }
                when (val mode = lexStack.last()) {
                    is LexMode.DoubleString -> {
                        if (ch == '\\' && i + 1 < n) {
                            i += 2
                        } else if (isKotlin && ch == '$' && nxt == '{') {
                            lexStack.addLast(LexMode.TemplateExpr(1))
                            i += 2
                        } else if (ch == '"') {
                            lexStack.removeLast()
                            addToken("S")
                            i++
                        } else {
                            i++
                        }
                    }
                    is LexMode.RawString -> {
                        if (isKotlin && ch == '$' && nxt == '{') {
                            lexStack.addLast(LexMode.TemplateExpr(1))
                            i += 2
                        } else if (ch == '"' && i + 2 < n && content[i + 1] == '"' && content[i + 2] == '"') {
                            var runEnd = i + 3
                            while (runEnd < n && content[runEnd] == '"') runEnd++
                            lexStack.removeLast()
                            addToken("S")
                            i = runEnd
                        } else {
                            i++
                        }
                    }
                    is LexMode.Normal, is LexMode.TemplateExpr -> {
                        if (ch == '/' && nxt == '/') {
                            flushWord()
                            inLineComment = true
                            i += 2
                        } else if (ch == '/' && nxt == '*') {
                            flushWord()
                            blockCommentDepth = 1
                            i += 2
                        } else if (ch == '"' && i + 2 < n && content[i + 1] == '"' && content[i + 2] == '"') {
                            flushWord()
                            lexStack.addLast(LexMode.RawString)
                            i += 3
                        } else if (ch == '"') {
                            flushWord()
                            lexStack.addLast(LexMode.DoubleString)
                            i++
                        } else if (ch == '\'') {
                            flushWord()
                            inCharLiteral = true
                            i++
                        } else if (ch.isLetterOrDigit() || ch == '_') {
                            curWord.append(ch)
                            addToken("C")
                            i++
                        } else {
                            if (curWord.isNotEmpty()) flushWord()
                            when {
                                ch == '(' -> {
                                    val kind = if (!isKotlin && lastWord == "for") "for_paren"
                                    else if (!isKotlin && lastWord == "try") "try_paren"
                                    else "paren"
                                    delimStack.addLast(kind)
                                    lastWord = ""
                                    addToken("(", kind)
                                }
                                ch == ')' -> {
                                    if (delimStack.isNotEmpty()) delimStack.removeLast()
                                    lastWord = ""
                                    addToken(")")
                                }
                                ch == '{' -> {
                                    if (mode is LexMode.TemplateExpr) mode.braceDepth++
                                    delimStack.addLast("brace")
                                    lastWord = ""
                                    addToken("{")
                                }
                                ch == '}' -> {
                                    lastWord = ""
                                    if (mode is LexMode.TemplateExpr) {
                                        mode.braceDepth--
                                        if (mode.braceDepth == 0) {
                                            lexStack.removeLast()
                                        } else {
                                            if (delimStack.isNotEmpty()) delimStack.removeLast()
                                            addToken("}")
                                        }
                                    } else {
                                        if (delimStack.isNotEmpty()) delimStack.removeLast()
                                        addToken("}")
                                    }
                                }
                                ch == ';' -> {
                                    val top = delimStack.lastOrNull()
                                    lastWord = ""
                                    addToken(";", top)
                                }
                                !ch.isWhitespace() -> {
                                    lastWord = ""
                                    addToken(ch.toString())
                                }
                            }
                            i++
                        }
                    }
                }
            }

            val hits = mutableListOf<Pair<Int, String>>()
            for ((ln, toks) in lineTokens) {
                for (idx in toks.indices) {
                    val (tok, ctx) = toks[idx]
                    if (tok == ";" && ctx != "for_paren" && ctx != "try_paren") {
                        val hasBefore = toks.subList(0, idx).any { it.first != "{" && it.first != ";" }
                        val hasAfter = toks.subList(idx + 1, toks.size)
                            .any { it.first != "}" && it.first != ")" && it.first != ";" }
                        if (hasBefore && hasAfter) {
                            val raw = lines.getOrNull(ln - 1)?.trimEnd('\r') ?: ""
                            hits.add(ln to raw)
                            break
                        }
                    }
                }
            }
            return hits
        }

        fun stripComments(content: String): String {
            return content.replace(BLOCK_COMMENT_PATTERN, "").replace(LINE_COMMENT_PATTERN, "")
        }

        /**
         * Strips line and block comments in a single left-to-right pass while preserving newline
         * counts so reported 1-based line numbers match the original source file and a
         * block-comment start token inside a line comment cannot swallow subsequent code before a
         * later block comment.
         */
        fun stripCommentsPreservingLines(content: String): String {
            return SINGLE_PASS_COMMENT_PATTERN.replace(content) { match ->
                if (match.value.startsWith("//")) {
                    ""
                } else {
                    buildString(match.value.length) {
                        for (ch in match.value) {
                            append(if (ch == '\n') '\n' else ' ')
                        }
                    }
                }
            }
        }

        fun findDomainPlatformImports(filePath: String, content: String): List<DomainPlatformImportHit> {
            val stripped = stripCommentsPreservingLines(content)
            val hits = mutableListOf<DomainPlatformImportHit>()
            stripped.lines().forEachIndexed { lineIdx, line ->
                val trimmed = line.trim()
                if (FORBIDDEN_DOMAIN_PLATFORM_IMPORT_PATTERN.containsMatchIn(trimmed)) {
                    hits.add(DomainPlatformImportHit(filePath, lineIdx + 1, trimmed))
                }
            }
            return hits
        }

        internal fun evaluateDomainPlatformImportRatchet(
            hits: List<DomainPlatformImportHit>,
            baseline: Set<String>
        ): AuditBaselineRatchet.Evaluation {
            val failures = mutableListOf<String>()
            val unallowlistedHits = hits
                .filter { it.filePath !in baseline }
                .sortedWith(compareBy({ it.filePath }, { it.lineNumber }))
            if (unallowlistedHits.isNotEmpty()) {
                val formattedHits = unallowlistedHits.joinToString("\n  ") { hit ->
                    "${hit.filePath}:${hit.lineNumber}: ${hit.importStatement}"
                }
                failures.add(
                    "Pure domain/scientific packages must not introduce android.*, com.atrainingtracker.R, or " +
                        "com.google.android.gms.* imports (ADR-008: docs/architecture/adr_008_multiplatform_apple_os_readiness.md, " +
                        "docs/coding_standards.md §1.13, REQ-PRO-050.6). Remove the platform import or move platform " +
                        "adapters out of the shared core:\n  $formattedHits"
                )
            }

            val detectedFiles = hits.map { it.filePath }.toSet()
            val staleBaselineEntries = (baseline - detectedFiles).sorted()
            if (staleBaselineEntries.isNotEmpty()) {
                failures.add(
                    "Downward ratchet failure (REQ-PRO-050.7, ADR-008: docs/architecture/adr_008_multiplatform_apple_os_readiness.md, " +
                        "docs/coding_standards.md §1.13): ${staleBaselineEntries.size} grandfathered file(s) no longer contain " +
                        "android.*, com.atrainingtracker.R, or com.google.android.gms.* imports and MUST be removed from " +
                        "ArchitectureConformanceContractTest.BASELINE_ALLOWED_DOMAIN_PLATFORM_IMPORTS:\n  " +
                        staleBaselineEntries.joinToString("\n  ")
                )
            }

            return AuditBaselineRatchet.Evaluation(
                passed = failures.isEmpty(),
                failureMessage = failures.joinToString("\n\n").ifEmpty { null }
            )
        }
    }

    private fun findMainSourceDir(): File {
        val candidates = listOf(
            File("app/src/main/java"),
            File("src/main/java"),
            File("../app/src/main/java"),
            File("../src/main/java")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: throw IllegalStateException("Could not locate main source directory in: ${File(".").absolutePath}")
    }

    private fun normalizePath(file: File, baseDir: File): String {
        return file.relativeTo(baseDir).path.replace('\\', '/')
    }

    @Test
    fun testUiLayer_noUnallowlistedDatabaseManagerReferences() {
        val mainDir = findMainSourceDir()
        val uiDirs = listOf(
            File(mainDir, "com/atrainingtracker/trainingtracker/ui"),
            File(mainDir, "com/atrainingtracker/banalservice/ui")
        )
        uiDirs.forEach { dir ->
            assertTrue("UI source directory must exist: ${dir.absolutePath}", dir.exists() && dir.isDirectory)
        }

        val detectedCallers = mutableSetOf<String>()
        uiDirs.forEach { uiDir ->
            uiDir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val content = stripComments(file.readText())
                    if (DB_PATTERN.containsMatchIn(content)) {
                        detectedCallers.add(normalizePath(file, mainDir))
                    }
                }
            }
        }

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "ArchitectureConformanceContractTest(UI->DB)",
            detected = detectedCallers,
            baseline = BASELINE_ALLOWED_UI_DB_CALLERS,
            ceiling = 4,
            baselineHintPath = "ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS",
            requirementRef = "REQ-PRO-050.3"
        )
    }

    @Test
    fun testDomainLayer_pureJvmIsolation() {
        val mainDir = findMainSourceDir()
        val domainDirs = listOf(
            File(mainDir, "com/atrainingtracker/trainingtracker/domain"),
            File(mainDir, "com/atrainingtracker/trainingtracker/physiology")
        )
        domainDirs.forEach { dir ->
            assertTrue("Domain/Physiology directory must exist: ${dir.absolutePath}", dir.exists() && dir.isDirectory)
        }

        val violations = mutableListOf<String>()
        domainDirs.forEach { domainDir ->
            domainDir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val relPath = normalizePath(file, mainDir)
                    val lines = file.readLines()
                    lines.forEachIndexed { lineIdx, line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("import ")) {
                            FORBIDDEN_DOMAIN_PATTERNS.forEach { pattern ->
                                if (pattern.containsMatchIn(trimmed)) {
                                    violations.add("$relPath:${lineIdx + 1}: $trimmed (matched $pattern)")
                                }
                            }
                        }
                    }
                }
            }
        }

        assertTrue(
            "Domain and physiology calculation layer must remain pure JVM without Android UI or database dependencies " +
                "(REQ-PRO-050.2):\n  " + violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    /**
     * Enforces a monotonic downward ratchet against `android.*` (excluding compile-only
     * `androidx.annotation.*`), `com.atrainingtracker.R`, and `com.google.android.gms.*` imports across
     * pure algorithmic, domain, scientific, DSP, spatial, parser, and formatter packages
     * (`ADR-008`, `docs/coding_standards.md` §1.13, `REQ-PRO-050.6`, `TST-PRO-050.6`).
     */
    @Test
    @Tst("TST-PRO-050.6")
    fun testDomainAndScientificPackages_platformImportDownwardRatchet() {
        val mainDir = findMainSourceDir()
        val allHits = mutableListOf<DomainPlatformImportHit>()

        for (pkg in DOMAIN_PLATFORM_AUDITED_PACKAGES) {
            val dir = File(mainDir, pkg)
            assertTrue("Audited domain/scientific package directory must exist: ${dir.absolutePath}", dir.exists() && dir.isDirectory)
            dir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val relPath = normalizePath(file, mainDir)
                    allHits.addAll(findDomainPlatformImports(relPath, file.readText()))
                }
            }
        }

        val eval = evaluateDomainPlatformImportRatchet(allHits, BASELINE_ALLOWED_DOMAIN_PLATFORM_IMPORTS)
        assertTrue(eval.failureMessage ?: "", eval.passed)
    }

    @Test
    @Tst("TST-GEO-004.2")
    fun testCoreNonUiPackages_zeroUpwardUiImports() {
        val mainDir = findMainSourceDir()
        val purePackages = listOf(
            "com/atrainingtracker/trainingtracker/routes",
            "com/atrainingtracker/trainingtracker/domain",
            "com/atrainingtracker/trainingtracker/physiology",
            "com/atrainingtracker/trainingtracker/zones",
            "com/atrainingtracker/trainingtracker/elevation",
            "com/atrainingtracker/trainingtracker/geo",
            "com/atrainingtracker/trainingtracker/location"
        )
        val upwardUiImport = Regex("""^\s*import\s+(?:static\s+)?com\.atrainingtracker\.trainingtracker\.ui\.""")
        val violations = mutableListOf<String>()

        for (pkg in purePackages) {
            val dir = File(mainDir, pkg)
            assertTrue("Core package directory must exist: ${dir.absolutePath}", dir.exists() && dir.isDirectory)
            dir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val relPath = normalizePath(file, mainDir)
                    file.readLines().forEachIndexed { idx, line ->
                        if (upwardUiImport.containsMatchIn(line)) {
                            violations.add("$relPath:${idx + 1}: ${line.trim()}")
                        }
                    }
                }
            }
        }

        assertTrue(
            "Core non-UI packages must have 0 upward com.atrainingtracker.trainingtracker.ui.* imports " +
                "(REQ-GEO-004.2 / ATT-10231):\n  " + violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    // Linked test specs: TST-PRO-130.3, TST-DAT-055.1
    @Test
    @Tst("TST-PRO-130.3", "TST-DAT-055.1")
    fun testDatabaseLayer_noUpwardUiOrComposeImports() {
        val mainDir = findMainSourceDir()
        val dbDirs = listOf(
            File(mainDir, "com/atrainingtracker/trainingtracker/database"),
            File(mainDir, "com/atrainingtracker/banalservice/database")
        )
        dbDirs.forEach { dir ->
            assertTrue("Database directory must exist: ${dir.absolutePath}", dir.exists() && dir.isDirectory)
        }

        val composeViolations = mutableListOf<String>()
        val detectedUpwardImporters = mutableSetOf<String>()
        val upwardDetails = mutableListOf<String>()
        dbDirs.forEach { dbDir ->
            dbDir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val relPath = normalizePath(file, mainDir)
                    val stripped = stripComments(file.readText())
                    stripped.lines().forEachIndexed { lineIdx, line ->
                        val trimmed = line.trim()
                        if (DATABASE_COMPOSE_IMPORT_PATTERN.containsMatchIn(trimmed)) {
                            composeViolations.add("$relPath:${lineIdx + 1}: $trimmed")
                        }
                        if (DATABASE_UPWARD_UI_PATTERN.containsMatchIn(trimmed) ||
                            DATABASE_UPWARD_LAYER_PATTERN.containsMatchIn(trimmed)
                        ) {
                            detectedUpwardImporters.add(relPath)
                            upwardDetails.add("$relPath:${lineIdx + 1}: $trimmed")
                        }
                    }
                }
            }
        }

        assertTrue(
            "Database persistence layer must never reference Compose classes (REQ-PRO-050.5, REQ-DAT-055.1):\n  " +
                composeViolations.joinToString("\n  "),
            composeViolations.isEmpty()
        )
        assertTrue(
            "trainingtracker/database/ and banalservice/database/ must have 0 upward imports or FQCNs " +
                "to ui.*, repositories.*, exporter.*, or cloud.* (REQ-DAT-055.1):\n  " +
                upwardDetails.joinToString("\n  "),
            upwardDetails.isEmpty()
        )
        assertFalse(
            "WorkoutClusterEngine.kt must remain decoupled with 0 upward imports (REQ-PRO-130.2)",
            "com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt" in detectedUpwardImporters
        )

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "ArchitectureConformanceContractTest(DB->Upward)",
            detected = detectedUpwardImporters,
            baseline = BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS,
            ceiling = 0,
            baselineHintPath = "ArchitectureConformanceContractTest.BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS",
            requirementRef = "REQ-DAT-055.1"
        )
    }

    @Test
    @Tst("TST-DAT-055.2")
    fun testDatabaseLayer_zeroCursorProviderBackdoorsAndExternalGetDatabaseRatchet() {
        val mainDir = findMainSourceDir()
        val trainingDbDir = File(mainDir, "com/atrainingtracker/trainingtracker/database")
        assertTrue("trainingtracker/database directory must exist", trainingDbDir.exists() && trainingDbDir.isDirectory)

        val cursorProviderHits = mutableListOf<String>()
        trainingDbDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val stripped = stripComments(file.readText())
                if (stripped.contains("@CursorProvider")) {
                    cursorProviderHits.add(normalizePath(file, mainDir))
                }
            }
        }
        assertTrue(
            "All @CursorProvider raw Cursor backdoors in trainingtracker/database/ must remain retired " +
                "(REQ-DAT-055.2):\n  " + cursorProviderHits.joinToString("\n  "),
            cursorProviderHits.isEmpty()
        )

        val getDatabaseCall = Regex("""\.getDatabase\s*\(\s*\)""")
        val databasePropertyAccess = Regex(
            """\b(?!(?:trainingtracker|banalservice|android|atrainingtracker)\b)[a-z][A-Za-z0-9_]*(?:\([^)]*\))?\.database\b(?!\.(?:sqlite|Cursor|DatabaseUtils|[A-Z])\b)"""
        )
        val managerDatabaseAccess = Regex("""[A-Za-z0-9_]+(?:DatabaseManager|DbHelper)\s*\.\s*getInstance\s*\([^)]*\)\.database\b""")
        val detectedExternalCallers = mutableSetOf<String>()

        mainDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val relPath = normalizePath(file, mainDir)
                if ("/database/" in relPath) return@forEach
                val body = stripComments(file.readText())
                    .lineSequence()
                    .filterNot { it.trimStart().startsWith("import ") || it.trimStart().startsWith("package ") }
                    .joinToString("\n")
                if (getDatabaseCall.containsMatchIn(body) ||
                    databasePropertyAccess.containsMatchIn(body) ||
                    managerDatabaseAccess.containsMatchIn(body)
                ) {
                    detectedExternalCallers.add(relPath)
                }
            }
        }

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "ArchitectureConformanceContractTest(External->getDatabase)",
            detected = detectedExternalCallers,
            baseline = BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS,
            ceiling = 9,
            baselineHintPath = "ArchitectureConformanceContractTest.BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS",
            requirementRef = "REQ-DAT-055.2"
        )
    }

    @Test
    @Tst("TST-PRO-050.1", "TST-DAT-055.2")
    fun testBaseline_containsExpectedCount() {
        val current = BASELINE_ALLOWED_UI_DB_CALLERS.size
        if (current < 4) {
            println("INFO [ArchitectureConformanceContractTest] Positive ratchet: UI DB callers shrunk to $current <= 4; lower ceiling when ready.")
        }
        assertTrue(
            "Recorded legacy UI database callers in ratcheting baseline must stay <= 4 (REQ-PRO-050.3, REQ-DAT-055.3, REQ-DAT-057.1, REQ-DAT-058.1, ATT-10152): current=$current",
            current <= 4
        )
    }

    @Test
    @Tst("TST-PRO-050.1", "TST-PRO-129.2")
    fun testOneDirectionalBaselineTolerance_uiDbUpwardImportAndMonolithRatchets() {
        val improvedSet = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "ArchitectureConformanceContractTest(UI->DB)",
            detected = setOf("ui/A.kt"),
            baseline = setOf("ui/A.kt", "ui/B.kt"),
            ceiling = 17,
            baselineHintPath = "BASELINE_ALLOWED_UI_DB_CALLERS",
            requirementRef = "REQ-PRO-050.3"
        )
        assertTrue(improvedSet.passed)
        assertNotNull(improvedSet.ratchetInfo)
        assertTrue(improvedSet.ratchetInfo!!.contains("INFO"))

        val regressedSet = AuditBaselineRatchet.evaluateSetBaseline(
            auditName = "ArchitectureConformanceContractTest(UI->DB)",
            detected = setOf("ui/A.kt", "ui/B.kt", "ui/C.kt"),
            baseline = setOf("ui/A.kt", "ui/B.kt"),
            ceiling = 17,
            baselineHintPath = "BASELINE_ALLOWED_UI_DB_CALLERS",
            requirementRef = "REQ-PRO-050.3"
        )
        assertFalse(regressedSet.passed)

        val monolithAdvisory = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("CohesiveFile.kt" to 1850),
            baselineMaxLocByPath = mapOf("LegacyBig.kt" to 3400),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 3,
            requirementRef = "REQ-PRO-129.2",
            advisoryThreshold = ADVISORY_MONOLITH_LOC_THRESHOLD
        )
        assertTrue("1,501..3,000 LoC file must pass with advisory warning", monolithAdvisory.passed)
        assertNull(monolithAdvisory.failureMessage)
        assertNotNull(monolithAdvisory.advisoryWarning)
        assertTrue(monolithAdvisory.advisoryWarning!!.contains("ADVISORY / WARN"))
        assertTrue(monolithAdvisory.advisoryWarning!!.contains("CohesiveFile.kt"))

        val monolithImproved = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("Foo.kt" to 2900),
            baselineMaxLocByPath = mapOf("Foo.kt" to 3200, "Deleted.kt" to 3100),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 3,
            requirementRef = "REQ-PRO-129.2",
            advisoryThreshold = ADVISORY_MONOLITH_LOC_THRESHOLD
        )
        assertTrue("Grandfathered monolith shrinking <= 3000 LoC or removed must pass with INFO hint", monolithImproved.passed)
        assertNull(monolithImproved.failureMessage)
        assertNotNull(monolithImproved.ratchetInfo)
        assertTrue(monolithImproved.ratchetInfo!!.contains("Foo.kt"))

        val monolithNetNewOver3000 = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("NewMonolith.kt" to 3001),
            baselineMaxLocByPath = emptyMap(),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 3,
            requirementRef = "REQ-PRO-129.2",
            advisoryThreshold = ADVISORY_MONOLITH_LOC_THRESHOLD
        )
        assertFalse("Net-new file > 3000 LoC must fail", monolithNetNewOver3000.passed)

        val monolithGrown = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("Foo.kt" to 3201),
            baselineMaxLocByPath = mapOf("Foo.kt" to 3200),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 3,
            requirementRef = "REQ-PRO-129.2",
            advisoryThreshold = ADVISORY_MONOLITH_LOC_THRESHOLD
        )
        assertFalse("Grandfathered > 3000 LoC monolith growing above baseline LoC must fail", monolithGrown.passed)
    }

    @Test
    @Tst("TST-SET-147.5")
    fun testBanalServiceLayerDecoupling_noUpwardUiImportsOrRawRepositoryDbUpdates() {
        val mainDir = findMainSourceDir()
        val uiRefPattern = Regex("""com\.atrainingtracker\.(?:banalservice|trainingtracker)\.ui\b""")
        val checkedBanalFiles = listOf(
            "com/atrainingtracker/banalservice/BANALService.java",
            "com/atrainingtracker/banalservice/devices/DeviceManager.java",
            "com/atrainingtracker/banalservice/database/DevicesDatabaseManager.java",
            "com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarOfflineGattCoordinator.kt"
        )
        for (rel in checkedBanalFiles) {
            val stripped = stripComments(File(mainDir, rel).readText())
            assertFalse("$rel must not reference any .ui.* package (REQ-SET-147.5)", uiRefPattern.containsMatchIn(stripped))
        }
        val repoContent = stripComments(
            File(mainDir, "com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt").readText()
        )
        assertFalse(
            "DeviceDataRepository must not execute raw .database.update() or .database.query() (REQ-SET-147.5)",
            Regex("""\.database\.(?:update|query)\s*\(""").containsMatchIn(repoContent)
        )
    }

    @Test
    fun testRatchetingTripwire_detectsUnallowlistedUiDatabaseCall() {
        val mockDetected = setOf("com/atrainingtracker/trainingtracker/ui/fake/NewComposeScreen.kt")
        val unallowlisted = mockDetected - BASELINE_ALLOWED_UI_DB_CALLERS

        assertFalse(
            "Ratcheting tripwire must detect unallow-listed UI class referencing DatabaseManager (REQ-PRO-050.3)",
            unallowlisted.isEmpty()
        )
        assertEquals("NewComposeScreen.kt", File(unallowlisted.first()).name)
    }

    @Test
    fun testRatchetingTripwire_detectsForbiddenDomainImport() {
        val mockImport = "import androidx.compose.runtime.Composable"
        val matched = FORBIDDEN_DOMAIN_PATTERNS.any { it.containsMatchIn(mockImport) }
        assertTrue(
            "Tripwire must catch forbidden Compose import in domain layer (REQ-PRO-050.2, REQ-PRO-050.3)",
            matched
        )
    }

    @Test
    @Tst("TST-PRO-050.6")
    fun testRatchetingTripwire_detectsForbiddenDomainPlatformImportsAndEnforcesDownwardRatchet() {
        val offendingSource = """
            package com.atrainingtracker.trainingtracker.physiology

            import androidx.annotation.NonNull
            import androidx.annotation.VisibleForTesting
            import com.atrainingtracker.Routes
            import android.content.Context
            import android.util.Log // trailing comment
            import	android.os.Build
            import static android.util.Log.d;
            import com.atrainingtracker.R
            import com.atrainingtracker.R.*
            import com.atrainingtracker.R as AppR
            import com.google.android.gms.maps.model.LatLng

            class SyntheticCalculator
        """.trimIndent()
        val samplePath = "com/atrainingtracker/trainingtracker/physiology/SyntheticCalculator.kt"

        val hits = findDomainPlatformImports(samplePath, offendingSource)
        assertEquals(
            "Must detect all forbidden platform/R/gms imports (incl. tab, static, R.*, alias, trailing comment) while excluding androidx.annotation.* and Routes",
            listOf(
                DomainPlatformImportHit(samplePath, 6, "import android.content.Context"),
                DomainPlatformImportHit(samplePath, 7, "import android.util.Log"),
                DomainPlatformImportHit(samplePath, 8, "import\tandroid.os.Build"),
                DomainPlatformImportHit(samplePath, 9, "import static android.util.Log.d;"),
                DomainPlatformImportHit(samplePath, 10, "import com.atrainingtracker.R"),
                DomainPlatformImportHit(samplePath, 11, "import com.atrainingtracker.R.*"),
                DomainPlatformImportHit(samplePath, 12, "import com.atrainingtracker.R as AppR"),
                DomainPlatformImportHit(samplePath, 13, "import com.google.android.gms.maps.model.LatLng")
            ),
            hits
        )

        val regressionEval = evaluateDomainPlatformImportRatchet(
            hits = hits,
            baseline = setOf("com/atrainingtracker/trainingtracker/geo/LegacyFile.kt")
        )
        assertFalse("Unallowlisted platform imports and stale baseline entries must fail", regressionEval.passed)
        val msg = regressionEval.failureMessage!!
        assertTrue("Failure message must include offending file and line number", msg.contains("$samplePath:6: import android.content.Context"))
        assertTrue("Failure message must reference ADR-008", msg.contains("ADR-008"))
        assertTrue("Failure message must reference docs/coding_standards.md", msg.contains("docs/coding_standards.md"))
        assertTrue(
            "Downward ratchet must fail citing REQ-PRO-050.7 when a grandfathered file becomes clean/stale",
            msg.contains("Downward ratchet failure") &&
                msg.contains("REQ-PRO-050.7") &&
                msg.contains("com/atrainingtracker/trainingtracker/geo/LegacyFile.kt")
        )
    }

    @Test
    @Tst("TST-PRO-050.6")
    fun testRatchetingTripwire_domainPlatformCommentStrippingPreventsFalsePositive() {
        val commentOnlyAndShiftedImportSource = """
            package com.atrainingtracker.trainingtracker.domain
            // import android.content.Context
            // import com.atrainingtracker.R
            /*
             * import android.util.Log
             * import com.google.android.gms.maps.model.LatLng
             */
            class CleanDomainModel
        """.trimIndent()
        val path = "com/atrainingtracker/trainingtracker/domain/CleanDomainModel.kt"
        assertTrue(
            "Commented-out android.*/R/gms.* imports must produce 0 false positives",
            findDomainPlatformImports(path, commentOnlyAndShiftedImportSource).isEmpty()
        )

        val lineCommentWithSlashStarBeforeKdoc = """
            package com.atrainingtracker.trainingtracker.domain
            // Note: handles /* wildcards
            import android.content.Context
            /**
             * KDoc block comment
             */
            class LeakyBetweenLineSlashStarAndKdoc
        """.trimIndent()
        assertEquals(
            "A /* token inside a // line comment must NOT swallow a real import before a later KDoc comment",
            listOf(
                DomainPlatformImportHit(
                    "LeakyBetweenLineSlashStarAndKdoc.kt",
                    3,
                    "import android.content.Context"
                )
            ),
            findDomainPlatformImports("LeakyBetweenLineSlashStarAndKdoc.kt", lineCommentWithSlashStarBeforeKdoc)
        )

        val realImportAfterMultilineComment = """
            /*
             * Multi-line header comment
             */
            package com.atrainingtracker.trainingtracker.domain

            import android.util.Log

            class LeakyAfterComment
        """.trimIndent()
        val hits = findDomainPlatformImports("LeakyAfterComment.kt", realImportAfterMultilineComment)
        assertEquals(
            "Line-preserving comment stripping must report exact 1-based line number 6",
            listOf(DomainPlatformImportHit("LeakyAfterComment.kt", 6, "import android.util.Log")),
            hits
        )
    }

    @Test
    fun testRatchetingTripwire_commentStrippingPreventsFalsePositive() {
        val mockFileWithComments = """
            package com.atrainingtracker.trainingtracker.ui.fake
            // Refactored from WorkoutSummariesDatabaseManager
            /* In legacy version, this used DevicesDatabaseManager directly */
            class CleanUiScreen {
                val title = "Safe Title"
            }
        """.trimIndent()

        assertTrue(
            "Raw content without comment stripping would falsely match DB_PATTERN",
            DB_PATTERN.containsMatchIn(mockFileWithComments)
        )
        assertFalse(
            "Stripped content must NOT match DB_PATTERN when references exist only in comments (REQ-PRO-050.1)",
            DB_PATTERN.containsMatchIn(stripComments(mockFileWithComments))
        )
    }

    // Linked test specs: TST-PRO-130.3, TST-DAT-055.1
    @Test
    @Tst("TST-PRO-130.3", "TST-DAT-055.1")
    fun testRatchetingTripwire_detectsForbiddenDatabaseUpwardImport() {
        val forbiddenSamples = listOf(
            "import androidx.compose.ui.graphics.Color",
            "import com.atrainingtracker.trainingtracker.ui.tracking.TrackingTabsScreen",
            "import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository",
            "import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData",
            "import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository",
            "import com.atrainingtracker.trainingtracker.exporter.ExportManager",
            "import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager",
            "val fqcnCall = com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.notifySportTypesChanged()",
            "val uiFqcn = com.atrainingtracker.trainingtracker.ui.map.PathPoint(0.0, 0.0)"
        )

        for (sample in forbiddenSamples) {
            assertTrue(
                "Tripwire must catch forbidden upward reference in database layer (REQ-DAT-055.1): $sample",
                FORBIDDEN_DATABASE_UPWARD_PATTERNS.any { it.containsMatchIn(sample) }
            )
        }
    }

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath in working directory: ${File(".").absolutePath}")
    }

    /**
     * Asserts that docs/architecture.md defines explicit resource and timing budgets
     * for runtime-critical subsystems (REQ-PRO-052.1, REQ-PRO-052.2, TST-PRO-052.1, TST-PRO-052.2).
     */
    @Test
    fun testArchitectureDoc_definesResourceAndTimingBudgets() {
        val archFile = findRepoRootFile("docs/architecture.md")
        val content = archFile.readText()

        // TST-PRO-052.1: Section 4.9 and critical subsystem domains present
        assertTrue(
            "docs/architecture.md must contain Section 4.9 (Resource and Timing Budgets) (REQ-PRO-052.1, TST-PRO-052.1)",
            content.contains("### 4.9 Resource and Timing Budgets")
        )
        assertTrue(
            "docs/architecture.md must specify budgets for TrackerService (REQ-PRO-052.1, TST-PRO-052.1)",
            content.contains("TrackerService")
        )
        assertTrue(
            "docs/architecture.md must specify budgets for BANALService / ProxySensor (REQ-PRO-052.1, TST-PRO-052.1)",
            content.contains("BANALService") && content.contains("ProxySensor")
        )
        assertTrue(
            "docs/architecture.md must specify budgets for WorkoutSamplesDatabaseManager (REQ-PRO-052.1, TST-PRO-052.1)",
            content.contains("WorkoutSamplesDatabaseManager")
        )
        assertTrue(
            "docs/architecture.md must specify budgets for Cockpit UI and Map (REQ-PRO-052.1, TST-PRO-052.1)",
            content.contains("SensorGridScreen") && content.contains("ATrainingTrackerMap")
        )

        // TST-PRO-052.2: Quantitative metric thresholds present
        assertTrue("Must specify CPU consumption ceiling (< 5%) (REQ-PRO-052.1)", content.contains("< 5%"))
        assertTrue("Must specify dedicated heap footprint ceiling (< 40 MB) (REQ-PRO-052.1)", content.contains("< 40 MB"))
        assertTrue("Must specify periodic tick latency budget (< 50 ms) (REQ-PRO-052.1)", content.contains("< 50 ms"))
        assertTrue("Must specify background battery drain ceiling (< 5%/h) (REQ-PRO-052.1)", content.contains("< 5%/h"))
        assertTrue("Must specify sensor dispatch latency (< 25 ms) (REQ-PRO-052.1)", content.contains("< 25 ms"))
        assertTrue("Must specify sensor failover window (3.5 s) (REQ-PRO-052.1)", content.contains("3.5 s"))
        assertTrue("Must specify database write latency (< 30 ms) (REQ-PRO-052.1)", content.contains("< 30 ms"))
        assertTrue("Must specify database storage growth rate (~360 KB/h) (REQ-PRO-052.1)", content.contains("360 KB/h"))
        assertTrue("Must specify UI frame render budget (< 16.6 ms) (REQ-PRO-052.1)", content.contains("16.6 ms"))

        // TST-PRO-052.3 & TST-PRO-115.2: WakeLock attribution & symbol-anchor accuracy (ATT-6735, ATT-8160, REQ-PRO-052.2, REQ-PRO-115.2)
        assertTrue(
            "Section 4.9 must attribute PARTIAL_WAKE_LOCK to TrackerService via symbol anchors (ATT-6735, ATT-8160)",
            content.contains("`PARTIAL_WAKE_LOCK` (`aTrainingTracker:TrackingLock`)") &&
                content.contains("TrackerService#acquireWakeLock") &&
                content.contains("TrackerService#releaseWakeLock")
        )
        assertFalse(
            "Section 4.9 must not rely on brittle TrackerService.java:842-857 line numbers (ATT-8160)",
            content.contains("TrackerService.java:842-857")
        )
        assertTrue(
            "Section 4.9 must accurately attribute 1-Hz database writes to mScheduler / mDbExecutor (ATT-6735)",
            content.contains("mScheduler") && content.contains("mDbExecutor")
        )

        // TST-PRO-052.4: Explicit REQ-NFR-* Traceability Links (ATT-6735, REQ-NFR-003..014)
        for (i in 3..14) {
            val nfrId = String.format(java.util.Locale.US, "REQ-NFR-%03d", i)
            assertTrue("Section 4.9 must explicitly link to $nfrId (ATT-6735)", content.contains(nfrId))
        }

        // TST-PRO-130.1: Singleton repository heap/cache/vertex & GoogleMap instance budgets in §4.9 (ATT-8202)
        val requiredBudgetTokens = listOf(
            "MAX_OVERLAY_POINTS = 800",
            "recentHrvThresholdsCache",
            "MAX_SUMMARY_THUMBNAIL_TRACKS = 8",
            "PeriodSummaries.db",
            "LruCache(64)",
            "MAX_CARD_MINI_MAP_VERTICES = 2_000",
            "MAX_DETAILED_MAP_VERTICES = 8_000",
            "RadarStateRepository",
            "extraBufferCapacity = 16",
            "liteMode(true)",
            "beyondViewportPageCount = 0",
            "REQ-PRO-130.1"
        )
        for (token in requiredBudgetTokens) {
            assertTrue("Section 4.9 must document singleton/map budget token '$token' (REQ-PRO-130.1)", content.contains(token))
        }
    }

    /**
     * Enforces two-tier monolith LoC governance across all production source roots
     * (`app/src/main/java`, `app/src/play/java`, `app/src/opensource/java`):
     * `1,501..3,000` LoC emits non-blocking `ADVISORY / WARN`; `> 3,000` LoC fails on net-new files
     * or upward growth beyond grandfathered baselines (REQ-PRO-129.2, TST-PRO-129.2, ATT-10656).
     */
    @Test
    @Tst("TST-PRO-129.2", "TST-DAT-055.4")
    fun testMonolithLocRatchet_noNewOrGrowingGodClasses() {
        val mainDir = findMainSourceDir()
        val appSrcDir = mainDir.parentFile?.parentFile
            ?: throw IllegalStateException("Could not resolve app/src directory from ${mainDir.absolutePath}")
        val sourceRoots = listOf(
            "" to mainDir,
            "play/" to File(appSrcDir, "play/java"),
            "opensource/" to File(appSrcDir, "opensource/java")
        )
        val actualLocByPath = mutableMapOf<String, Int>()

        for ((prefix, rootDir) in sourceRoots) {
            if (!rootDir.exists() || !rootDir.isDirectory) continue
            rootDir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val key = prefix + normalizePath(file, rootDir)
                    actualLocByPath[key] = file.readLines().size
                }
            }
        }

        AuditBaselineRatchet.assertOneDirectionalMonolithLocBaseline(
            actualLocByPath = actualLocByPath,
            baselineMaxLocByPath = MAX_MONOLITH_FILE_LOC_BASELINE,
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 1,
            requirementRef = "REQ-PRO-129.2",
            advisoryThreshold = ADVISORY_MONOLITH_LOC_THRESHOLD
        )
    }

    @Test
    @Tst("TST-PRO-129.2", "TST-DAT-055.4")
    fun testMonolithLocBaseline_containsExpectedCeilingCount() {
        assertTrue(
            "Grandfathered > 3,000 LoC monolith baseline size (${MAX_MONOLITH_FILE_LOC_BASELINE.size}) must stay <= 1 (REQ-PRO-129.2, REQ-DAT-057.2)",
            MAX_MONOLITH_FILE_LOC_BASELINE.size <= 1
        )
    }

    /**
     * Verifies lexical anti-semicolon-packing detection (including Kotlin `${...}` template nesting,
     * Java `for`/`try-with-resources`, raw strings, nested comments, and enum terminators) and
     * enforces zero regressions across all 6 reformatted target production files
     * (REQ-PRO-129.5, TST-PRO-129.5, ATT-10656).
     */
    @Test
    @Tst("TST-PRO-129.5")
    fun testSemicolonPackingGuard_lexicalEdgeCasesAndCleanedTargets() {
        val ktBad = """
            val a = 1; val b = 2
            var flag: Boolean = false; private set
            val packedTpl = "${'$'}{a(); b()}"
        """.trimIndent()
        assertEquals(listOf(1, 2, 3), findSemicolonPackedLines(ktBad, isKotlin = true).map { it.first })

        val ktGood = """
            // val a = 1; val b = 2
            /* outer /* inner; nested; */ still; comment */
            val s = "text/csv; charset=utf-8"
            val tag = "${'$'}tagKey:${'$'}{parts.joinToString(";")}"
            val quoteCount = "${'$'}{s.count { it == '"' }}"
            val raw = ""${'"'}
                line1; line2
                ${'$'}{parts.joinToString(";")}
            ""${'"'}
            val escaped = "a\"; b"
            val ch = ';'
            enum class Mode {
                A, B;
                fun label() = name
            }
        """.trimIndent()
        assertTrue(
            "Valid Kotlin constructs incl. \${...} template nesting must produce 0 false positives: " +
                findSemicolonPackedLines(ktGood, isKotlin = true),
            findSemicolonPackedLines(ktGood, isKotlin = true).isEmpty()
        )

        val javaBad = """
            int a = 1; int b = 2;
            try { work(); } catch (Exception e) {}
            if (ok) runA(); else runB();
            for (Runnable r = () -> { a(); b(); }; ok; step()) {}
        """.trimIndent()
        assertEquals(listOf(1, 2, 3, 4), findSemicolonPackedLines(javaBad, isKotlin = false).map { it.first })

        val javaGood = """
            // int a = 1; int b = 2;
            /* a = 1; b = 2; */
            public int getValue() { return value; }
            void loop(int n) {
                for (int i = 0; i < n; i++) {
                    step(i);
                }
                for (
                    int j = 0;
                    j < n;
                    j++
                ) {
                    step(j);
                }
                try (AutoCloseable a = openA(); AutoCloseable b = openB()) {
                    use(a, b);
                }
                String s = "a; b";
                char c = ';';
            }
        """.trimIndent()
        assertTrue(
            "Valid Java for/try-with-resources/getters/literals must produce 0 false positives: " +
                findSemicolonPackedLines(javaGood, isKotlin = false),
            findSemicolonPackedLines(javaGood, isKotlin = false).isEmpty()
        )

        val mainDir = findMainSourceDir()
        val liveViolations = mutableListOf<String>()
        for (rel in CLEANED_SEMICOLON_PACKING_FILES) {
            val file = File(mainDir, rel)
            assertTrue("Cleaned target file must exist: $rel", file.isFile)
            val hits = findSemicolonPackedLines(file.readText(), isKotlin = file.name.endsWith(".kt"))
            hits.forEach { (ln, txt) -> liveViolations.add("$rel:$ln: ${txt.trim()}") }
        }
        assertTrue(
            "All 6 reformatted target production files must contain 0 semicolon-packed lines (REQ-PRO-129.5):\n  " +
                liveViolations.joinToString("\n  "),
            liveViolations.isEmpty()
        )
    }

    /**
     * Enforces code-grounded AndroidManifest activity/service counts, 0 Fragment subclasses,
     * and absence of disproven architecture.md claims (Finding C-09 / AC 1).
     */
    @Test
    fun testManifestAndCode_activityServiceAndFragmentParity() {
        val manifestFile = findRepoRootFile("app/src/main/AndroidManifest.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(manifestFile)

        val activities = doc.getElementsByTagName("activity")
        val activityAliases = doc.getElementsByTagName("activity-alias")
        val services = doc.getElementsByTagName("service")

        assertEquals("AndroidManifest.xml must declare exactly 4 <activity> entries", 4, activities.length)
        assertEquals("AndroidManifest.xml must declare exactly 9 <activity-alias> entries", 9, activityAliases.length)
        assertEquals("AndroidManifest.xml must declare exactly 3 <service> entries", 3, services.length)

        val expectedActivityNames = setOf(
            ".trainingtracker.activities.MainActivityWithNavigation",
            ".trainingtracker.activities.GpxImportActivity",
            ".trainingtracker.onlinecommunities.strava.StravaOAuthCallbackActivity",
            "com.dropbox.core.android.AuthActivity"
        )
        val actualActivityNames = (0 until activities.length)
            .map { (activities.item(it) as Element).getAttribute("android:name") }
            .toSet()
        assertEquals(expectedActivityNames, actualActivityNames)

        assertZeroFragmentSubclasses()

        val archText = findRepoRootFile("docs/architecture.md").readText()
        assertFalse(
            "docs/architecture.md must not falsely claim Single Activity Architecture",
            archText.contains("Single Activity Architecture") || archText.contains("Single-activity architecture")
        )
        assertFalse(
            "docs/architecture.md must not falsely attribute alpha-smoothing to ProxySensor",
            archText.contains("Apply Exponential Smoothing (α-filter)")
        )
        val documentsActivities = archText.contains("4 specialized manifest") ||
            (archText.contains("3 specialized manifest `<activity>`") && archText.contains("0 `Fragment` subclasses"))
        assertTrue(
            "docs/architecture.md must document 4 manifest <activity> entries and 0 Fragment subclasses",
            documentsActivities
        )
    }

    private fun assertZeroFragmentSubclasses() {
        val mainDir = findMainSourceDir()
        val fragmentClass = androidx.fragment.app.Fragment::class.java
        val fragmentSubclasses = mutableListOf<String>()
        mainDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val rel = normalizePath(file, mainDir)
                val fqcn = rel.removeSuffix(".kt").removeSuffix(".java").replace('/', '.')
                val loaded = try {
                    Class.forName(fqcn, false, javaClass.classLoader)
                } catch (_: Throwable) {
                    null
                }
                if (loaded != null && fragmentClass.isAssignableFrom(loaded)) {
                    fragmentSubclasses.add(fqcn)
                }
            }
        }
        assertTrue(
            "Expected 0 Fragment subclasses in app/src/main/java, found: $fragmentSubclasses",
            fragmentSubclasses.isEmpty()
        )
    }

    /**
     * Enforces 100% REQ prefix-family allocation in docs/architecture.md §2 with zero phantom prefixes
     * and verifies core architectural component existence via JVM reflection (Finding C-09 / AC 1).
     */
    @Test
    fun testArchitectureDoc_100PercentPrefixFamilyAllocationAndCoreComponents() {
        assertSection2PrefixFamiliesMatchRequirements()
        assertCoreComponentsOnClasspath()
    }

    private fun assertSection2PrefixFamiliesMatchRequirements() {
        val reqDir = findRepoRootFile("docs/requirements")
        val reqHeadingRegex = Regex("""^###\s+REQ-([A-Z]+)-\d+""", RegexOption.MULTILINE)
        val declaredPrefixes = reqDir.listFiles { _, name -> name.endsWith(".md") }
            ?.flatMap { file -> reqHeadingRegex.findAll(file.readText()).map { it.groupValues[1] }.toList() }
            ?.toSet()
            ?: emptySet()
        assertTrue("Must discover requirement prefix families in docs/requirements/", declaredPrefixes.size >= 30)

        val archText = findRepoRootFile("docs/architecture.md").readText()
        val sec2Start = archText.indexOf("## 2. Requirement Allocation to Architecture")
        val sec2End = archText.indexOf("\n---", sec2Start)
        assertTrue(
            "Section 2 allocation table must exist in docs/architecture.md",
            sec2Start >= 0 && sec2End > sec2Start
        )
        val sec2 = archText.substring(sec2Start, sec2End)

        val allocatedPrefixes = mutableSetOf<String>()
        for (line in sec2.lines()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("|")) continue
            val cols = trimmed.split("|").map { it.trim() }.filter { it.isNotEmpty() }
            if (cols.size >= 2 && cols[0].startsWith("**")) {
                Regex("""`([A-Z]{2,6})`""").findAll(cols[1]).forEach { allocatedPrefixes.add(it.groupValues[1]) }
            }
        }

        assertEquals(
            "docs/architecture.md §2 Requirement Prefix Families must match " +
                "docs/requirements/ 100% (no missing or phantom prefixes)",
            declaredPrefixes,
            allocatedPrefixes
        )
    }

    private fun assertCoreComponentsOnClasspath() {
        val coreComponentFqcns = listOf(
            "com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation",
            "com.atrainingtracker.trainingtracker.activities.GpxImportActivity",
            "com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaOAuthCallbackActivity",
            "com.atrainingtracker.trainingtracker.tracker.TrackerService",
            "com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingService",
            "com.atrainingtracker.banalservice.BANALService",
            "com.atrainingtracker.banalservice.sensor.MySensorManager",
            "com.atrainingtracker.banalservice.sensor.ProxySensor",
            "com.atrainingtracker.banalservice.filters.FilterManager",
            "com.atrainingtracker.banalservice.devices.DeviceManager",
            "com.atrainingtracker.banalservice.devices.MyDevice",
            "com.atrainingtracker.banalservice.devices.MyRemoteDevice",
            "com.atrainingtracker.banalservice.devices.ant_plus.MyANTDevice",
            "com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice",
            "com.atrainingtracker.banalservice.devices.AttFusedDevice",
            "com.atrainingtracker.banalservice.devices.AttFusedHorizontalController",
            "com.atrainingtracker.banalservice.devices.AttFusedVerticalController",
            "com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier",
            "com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf",
            "com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf",
            "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother",
            "com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutRepository",
            "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository",
            "com.atrainingtracker.database.BaseDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager",
            "com.atrainingtracker.banalservice.database.DevicesDatabaseManager"
        )
        for (fqcn in coreComponentFqcns) {
            try {
                Class.forName(fqcn, false, javaClass.classLoader)
            } catch (e: ClassNotFoundException) {
                throw AssertionError("Core architectural component '$fqcn' must exist on classpath", e)
            }
        }
    }

    /**
     * Enforces acyclic `tracker/` <-> `ui.aftermath` architecture boundaries via `tracker.model`,
     * Compose/UI isolation inside `tracker/` and `tracker/model/`, removal of misplaced Polar/ERTS
     * assembly from `VehicleDrivingStopTrimCoordinator`, and excision of dead `TrackerService` members
     * (`REQ-PRO-143.2`, `REQ-PRO-143.4`, `TST-PRO-142.2`, `TST-PRO-142.4`, `ATT-9944`).
     */
    @Test
    @Tst("TST-PRO-142.2", "TST-PRO-142.4")
    fun testTrackerArchitectureDecoupling_breaksAftermathCycleAndExcisesDeadTrackerMembers() {
        val mainDir = findMainSourceDir()

        // 1. ui/aftermath/** must NEVER import or reference non-model com.atrainingtracker.trainingtracker.tracker.*
        val aftermathDir = File(mainDir, "com/atrainingtracker/trainingtracker/ui/aftermath")
        assertTrue("ui/aftermath directory must exist", aftermathDir.exists() && aftermathDir.isDirectory)
        val nonModelTrackerRef = Regex("""com\.atrainingtracker\.trainingtracker\.tracker\.(?!model\b)[A-Za-z0-9_]+""")
        val aftermathViolations = mutableListOf<String>()
        aftermathDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val stripped = stripComments(file.readText())
                nonModelTrackerRef.findAll(stripped).forEach { match ->
                    aftermathViolations.add("${normalizePath(file, mainDir)}: ${match.value}")
                }
            }
        }
        assertTrue(
            "ui/aftermath must only depend on tracker.model.* (no tracker <-> ui.aftermath cycle, REQ-PRO-143.4):\n  " +
                aftermathViolations.joinToString("\n  "),
            aftermathViolations.isEmpty()
        )

        // 2. tracker/model/** must have 0 imports of ui.*, androidx.compose.*, or parent tracker.<NonModel>
        val trackerModelDir = File(mainDir, "com/atrainingtracker/trainingtracker/tracker/model")
        assertTrue("tracker/model directory must exist", trackerModelDir.exists() && trackerModelDir.isDirectory)
        val modelForbiddenImport = Regex(
            """^\s*import\s+(?:androidx\.compose\.|com\.atrainingtracker\.trainingtracker\.ui\.|com\.atrainingtracker\.trainingtracker\.tracker\.(?!model\b))"""
        )
        val modelViolations = mutableListOf<String>()
        trackerModelDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                file.readLines().forEachIndexed { idx, line ->
                    if (modelForbiddenImport.containsMatchIn(line)) {
                        modelViolations.add("${normalizePath(file, mainDir)}:${idx + 1}: ${line.trim()}")
                    }
                }
            }
        }
        assertTrue(
            "tracker/model must remain acyclic and free of Compose/UI/parent-tracker imports (REQ-PRO-143.4):\n  " +
                modelViolations.joinToString("\n  "),
            modelViolations.isEmpty()
        )

        // 3. tracker/** must have 0 imports of androidx.compose.*, ui.components.*, or ui.util.*
        val trackerDir = File(mainDir, "com/atrainingtracker/trainingtracker/tracker")
        val trackerForbiddenUiImport = Regex(
            """^\s*import\s+(?:androidx\.compose\.|com\.atrainingtracker\.trainingtracker\.ui\.(?:components|util)\.)"""
        )
        val trackerUiViolations = mutableListOf<String>()
        trackerDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                file.readLines().forEachIndexed { idx, line ->
                    if (trackerForbiddenUiImport.containsMatchIn(line)) {
                        trackerUiViolations.add("${normalizePath(file, mainDir)}:${idx + 1}: ${line.trim()}")
                    }
                }
            }
        }
        assertTrue(
            "tracker/ must not import Compose or ui.components/ui.util overlay helpers (REQ-PRO-143.4):\n  " +
                trackerUiViolations.joinToString("\n  "),
            trackerUiViolations.isEmpty()
        )

        // 4. Dead TrackerService members & misplaced VehicleDrivingStopTrimCoordinator.enqueuePostProcessing excised
        val trackerClass = Class.forName("com.atrainingtracker.trainingtracker.tracker.TrackerService", false, javaClass.classLoader)
        val trackerMethods = trackerClass.declaredMethods.map { it.name }.toSet()
        val trackerFields = trackerClass.declaredFields.map { it.name }.toSet()
        assertFalse("Dead TrackerService.handleMissingColumns must be deleted", "handleMissingColumns" in trackerMethods)
        assertFalse("Dead TrackerService.hasColumnInCursor must be deleted", "hasColumnInCursor" in trackerMethods)
        assertFalse("Dead TrackerService.mTrackerHandle must be deleted", "mTrackerHandle" in trackerFields)
        assertFalse(
            "Mutable call-parameter field mDeferHrPhysiologyToPostProcessing must be deleted",
            "mDeferHrPhysiologyToPostProcessing" in trackerFields
        )

        val trimCoordinatorClass = Class.forName(
            "com.atrainingtracker.trainingtracker.tracker.VehicleDrivingStopTrimCoordinator",
            false,
            javaClass.classLoader
        )
        assertFalse(
            "Polar/ERTS request builder must live in WorkoutPostProcessingCoordinator, not VehicleDrivingStopTrimCoordinator",
            trimCoordinatorClass.declaredMethods.any { it.name == "enqueuePostProcessing" }
        )
        val postProcClass = Class.forName(
            "com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator",
            false,
            javaClass.classLoader
        )
        assertTrue(
            "WorkoutPostProcessingCoordinator must own enqueueFromEndWorkout()",
            postProcClass.declaredMethods.any { it.name == "enqueueFromEndWorkout" }
        )
    }

    /**
     * Enforces `repositories/` Slice 1 architectural decoupling, zero `CoroutineScope` inheritance,
     * `RoutesRepository` §2.5 closure, and `< 1,000 LoC` monolith decomposition ceilings
     * (`REQ-ARC-011.1`–`.3`, `TST-ARC-011.1`–`.3`, `ATT-10145`).
     */
    @Test
    @Tst("TST-ARC-011.1", "TST-ARC-011.2", "TST-ARC-011.3")
    fun testRepositoriesSlice1_zeroUpwardUiInversionsNoCoroutineScopeAndMonolithCeilings() {
        val mainDir = findMainSourceDir()
        val uiRefPattern = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\b""")
        val decoupledRepoFiles = listOf(
            "com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/LiveSparklineRegistry.kt",
            "com/atrainingtracker/trainingtracker/repositories/LiveTrackRehydrationCoordinator.kt",
            "com/atrainingtracker/trainingtracker/repositories/ActiveWheelPositionCache.kt",
            "com/atrainingtracker/trainingtracker/repositories/BanalServiceBroadcastBridge.kt",
            "com/atrainingtracker/trainingtracker/repositories/BANALServiceModels.kt",
            "com/atrainingtracker/trainingtracker/repositories/BanalServiceLifecycleCoordinator.kt",
            "com/atrainingtracker/trainingtracker/repositories/StoppingWorkoutStateCoordinator.kt",
            "com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt",
            "com/atrainingtracker/trainingtracker/repositories/PowerMeterControlRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/RoutesRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/RaceResultsStore.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutSensorMergeRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutSensorMergeSummaryRecomputer.kt",
            "com/atrainingtracker/trainingtracker/repositories/RepositoryDomainContracts.kt",
            "com/atrainingtracker/trainingtracker/repositories/LiveSparklineBuffer.kt",
            "com/atrainingtracker/trainingtracker/repositories/RaceResultModels.kt"
        )
        val uiViolations = mutableListOf<String>()
        for (rel in decoupledRepoFiles) {
            val file = File(mainDir, rel)
            assertTrue("Decoupled repository file must exist: $rel", file.isFile)
            val stripped = stripComments(file.readText())
            if (uiRefPattern.containsMatchIn(stripped)) {
                uiViolations.add(rel)
            }
        }
        assertTrue(
            "Decoupled repositories/ files must have 0 upward .ui.* references (REQ-ARC-011.1): $uiViolations",
            uiViolations.isEmpty()
        )
        // WorkoutDeletionCoordinator decoupled from WorkoutData, toClusterWorkoutSnapshot & ExportStatusRepository;
        // only sealed-class WorkoutMutationEvent remains until post-ATT-10157 Slice 2 (KT-34281 typealias restriction).
        val deletionCoordBody = stripComments(
            File(mainDir, "com/atrainingtracker/trainingtracker/repositories/WorkoutDeletionCoordinator.kt").readText()
        )
        val deletionUiRefs = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\.[A-Za-z0-9_.]+""")
            .findAll(deletionCoordBody)
            .map { it.value }
            .filterNot { it == "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent" }
            .toList()
        assertTrue(
            "WorkoutDeletionCoordinator.kt must not reference any ui.* type other than sealed WorkoutMutationEvent (REQ-ARC-011.1): $deletionUiRefs",
            deletionUiRefs.isEmpty()
        )

        val itpmsBody = stripComments(
            File(mainDir, "com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt").readText()
        )
        assertFalse("ItpmsSessionCoordinator must not reference R.string (REQ-ARC-011.1)", itpmsBody.contains("R.string."))
        assertFalse("ItpmsSessionCoordinator must not hardcode Locale.US (REQ-ARC-011.1)", itpmsBody.contains("Locale.US"))

        val reposDir = File(mainDir, "com/atrainingtracker/trainingtracker/repositories")
        val scopeSubclasses = mutableListOf<String>()
        val scopeInterface = kotlinx.coroutines.CoroutineScope::class.java
        reposDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val fqcn = normalizePath(file, mainDir).removeSuffix(".kt").removeSuffix(".java").replace('/', '.')
                val loaded = runCatching { Class.forName(fqcn, false, javaClass.classLoader) }.getOrNull()
                if (loaded != null && scopeInterface.isAssignableFrom(loaded)) {
                    scopeSubclasses.add(fqcn)
                }
            }
        }
        // WorkoutRepository was relocated from ui/aftermath/ in ATT-10157 and is tracked for Slice 2 (ATT-11040).
        val grandfatheredCoroutineScopeRepos = setOf(
            "com.atrainingtracker.trainingtracker.repositories.WorkoutRepository"
        )
        val unexpectedScopeSubclasses = scopeSubclasses.filterNot { it in grandfatheredCoroutineScopeRepos }
        assertTrue(
            "No non-grandfathered classes in repositories/ may directly implement CoroutineScope (REQ-ARC-011.2): $unexpectedScopeSubclasses",
            unexpectedScopeSubclasses.isEmpty()
        )

        val routesRepoBody = stripComments(
            File(mainDir, "com/atrainingtracker/trainingtracker/repositories/RoutesRepository.kt").readText()
        )
        assertFalse(
            "RoutesRepository.kt must not call .getDatabase() directly (REQ-ARC-011.2)",
            routesRepoBody.contains(".getDatabase()")
        )
        assertFalse(
            "RoutesRepository.kt must be removed from BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS",
            "com/atrainingtracker/trainingtracker/repositories/RoutesRepository.kt" in BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS
        )

        val banalLoc = File(mainDir, "com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt").readLines().size
        val mergeLoc = File(mainDir, "com/atrainingtracker/trainingtracker/repositories/WorkoutSensorMergeRepository.kt").readLines().size
        assertTrue("BANALServiceRepository.kt must stay <= 950 LoC (< 1,000 LoC), was $banalLoc (REQ-ARC-011.3)", banalLoc <= 950)
        assertTrue("WorkoutSensorMergeRepository.kt must stay <= 800 LoC (< 1,000 LoC), was $mergeLoc (REQ-ARC-011.3)", mergeLoc <= 800)
    }

    /**
     * Enforces app-core Slice 1 architectural decoupling (0 upward `ui.*` imports/FQCNs in
     * `MyPreferenceManager`, `TuningPreferencesDataStore`, `PhotoTrackOverlayComposer`, `ShareUtils`,
     * decoupled radar controller updates via observers, `< 1,500 LoC` monolith ceilings, and
     * 0 semicolon-packed lines) (`REQ-ARC-012.2`–`.3`, `TST-ARC-012.2`–`.3`, `ATT-10221`).
     */
    @Test
    @Tst("TST-ARC-012.2", "TST-ARC-012.3")
    fun testAppCoreSlice1_zeroUpwardUiInversionsAndMonolithCeilings() {
        val mainDir = findMainSourceDir()
        val uiRefPattern = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\b""")
        val decoupledAppCoreFiles = listOf(
            "com/atrainingtracker/trainingtracker/MyPreferenceManager.kt",
            "com/atrainingtracker/trainingtracker/settings/TuningPreferencesDataStore.kt",
            "com/atrainingtracker/trainingtracker/helpers/PhotoTrackOverlayComposer.kt",
            "com/atrainingtracker/trainingtracker/helpers/ShareUtils.kt"
        )
        val uiViolations = decoupledAppCoreFiles.filter { rel ->
            val file = File(mainDir, rel)
            assertTrue("Decoupled app-core file must exist: $rel", file.isFile)
            uiRefPattern.containsMatchIn(stripComments(file.readText()))
        }
        assertTrue(
            "Decoupled app-core files must have 0 upward .ui.* references (REQ-ARC-012.2): $uiViolations",
            uiViolations.isEmpty()
        )

        val tuningBody = stripComments(
            File(mainDir, "com/atrainingtracker/trainingtracker/settings/TuningPreferencesDataStore.kt").readText()
        )
        assertFalse(
            "TuningPreferencesDataStore must not directly mutate SmartBrakeLightDetector (REQ-ARC-012.2)",
            tuningBody.contains("SmartBrakeLightDetector")
        )
        assertFalse(
            "TuningPreferencesDataStore must not directly mutate RadarLightController (REQ-ARC-012.2)",
            tuningBody.contains("RadarLightController")
        )

        val monolithCeilings = mapOf(
            "com/atrainingtracker/trainingtracker/settings/TuningPreferencesDataStore.kt" to 1500,
            "com/atrainingtracker/trainingtracker/settings/SettingsDataStore.kt" to 1500,
            "com/atrainingtracker/trainingtracker/TrainingApplication.java" to 1500,
            "com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt" to 1500
        )
        monolithCeilings.forEach { (rel, maxLoc) ->
            val file = File(mainDir, rel)
            assertTrue("Decomposed monolith must exist: $rel", file.isFile)
            val content = file.readText()
            val loc = content.lines().size
            assertTrue("$rel must stay < $maxLoc LoC (was $loc) (REQ-ARC-012.3)", loc < maxLoc)
            val packed = findSemicolonPackedLines(content, isKotlin = rel.endsWith(".kt"))
            assertTrue("$rel must have 0 semicolon-packed lines (REQ-ARC-012.3): $packed", packed.isEmpty())
        }
    }

    @Test
    @Tst("TST-ARC-013.1", "TST-ARC-013.2", "TST-ARC-013.3")
    fun testMigrationLayerDecoupling_zeroUpwardUiImportsDbEncapsulationAndDeadIslandRemoval() {
        val mainDir = findMainSourceDir()

        // 1. TST-ARC-013.1: Zero upward com.atrainingtracker.*.ui.* imports/FQCNs in 6 migration domain/engine files
        val uiRefPattern = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\.""")
        val decoupledMigrationFiles = listOf(
            "com/atrainingtracker/trainingtracker/migration/MigrationEngine.kt",
            "com/atrainingtracker/trainingtracker/migration/ImportEngine.kt",
            "com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt",
            "com/atrainingtracker/trainingtracker/migration/WorkoutSensorMergeEngine.kt",
            "com/atrainingtracker/trainingtracker/migration/BulkImportBatchContext.kt",
            "com/atrainingtracker/trainingtracker/migration/parsers/ParsedWorkoutData.kt"
        )
        for (rel in decoupledMigrationFiles) {
            val stripped = stripComments(File(mainDir, rel).readText())
            assertFalse("$rel must have 0 upward ui.* references (REQ-ARC-013.1)", uiRefPattern.containsMatchIn(stripped))
        }

        // 2. TST-ARC-013.2: Zero direct *DatabaseManager / *DbHelper / SQLiteDatabase accesses in 4 migration files
        val rawSqlitePattern = Regex("""\b(?:SQLiteDatabase|[A-Za-z0-9_]*(?:DatabaseManager|DbHelper))\b""")
        val encapsulatedMigrationFiles = listOf(
            "com/atrainingtracker/trainingtracker/migration/ImportEngine.kt",
            "com/atrainingtracker/trainingtracker/migration/OrphanDataDiagnosticHelper.kt",
            "com/atrainingtracker/trainingtracker/migration/StravaBulkExportImporter.kt",
            "com/atrainingtracker/trainingtracker/migration/ExistingWorkoutsSnapshot.kt"
        )
        for (rel in encapsulatedMigrationFiles) {
            val stripped = stripComments(File(mainDir, rel).readText())
            assertFalse(
                "$rel must not reference *DatabaseManager, *DbHelper, or SQLiteDatabase directly (REQ-ARC-013.2)",
                rawSqlitePattern.containsMatchIn(stripped)
            )
        }
        assertFalse(
            "ImportEngine.kt must be removed from BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS (REQ-ARC-013.2)",
            "com/atrainingtracker/trainingtracker/migration/ImportEngine.kt" in BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS
        )
        assertFalse(
            "OrphanDataDiagnosticHelper.kt must be removed from BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS (REQ-ARC-013.2)",
            "com/atrainingtracker/trainingtracker/migration/OrphanDataDiagnosticHelper.kt" in BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS
        )

        // 3. TST-ARC-013.3: Zero resurrection of removed dead BackupRestore / ImportEngine island APIs
        val vmMethods = com.atrainingtracker.trainingtracker.migration.BackupRestoreViewModel::class.java.declaredMethods
            .map { it.name }
            .toSet()
        assertFalse("BackupRestoreViewModel.uploadToDropbox must remain deleted (REQ-ARC-013.3)", "uploadToDropbox" in vmMethods)
        assertFalse("BackupRestoreViewModel.uploadToGoogleDrive must remain deleted (REQ-ARC-013.3)", "uploadToGoogleDrive" in vmMethods)
        assertFalse("BackupRestoreViewModel.bulkRecoverGoogleDriveData must remain deleted (REQ-ARC-013.3)", "bulkRecoverGoogleDriveData" in vmMethods)

        val tabsScreenMethods = Class.forName(
            "com.atrainingtracker.trainingtracker.migration.ImportBackupTabsScreenKt"
        ).declaredMethods.map { it.name }.toSet()
        assertFalse("PreImportTuningDialog must remain deleted (REQ-ARC-013.3)", "PreImportTuningDialog" in tabsScreenMethods)

        val storeMethods = com.atrainingtracker.trainingtracker.database.IncrementalBackupImportStore::class.java.declaredMethods
        assertFalse("Legacy non-ATTACH disambiguateBaseName must remain deleted (REQ-ARC-013.3)", storeMethods.any { it.name == "disambiguateBaseName" })
        assertFalse("Legacy non-ATTACH isBaseNameTaken must remain deleted (REQ-ARC-013.3)", storeMethods.any { it.name == "isBaseNameTaken" })
        assertFalse(
            "Legacy 4-arg copySamplesTable must remain deleted (REQ-ARC-013.3)",
            storeMethods.any { it.name == "copySamplesTable" && it.parameterCount == 4 }
        )
    }

    /**
     * Enforces 0 upward `com.atrainingtracker.*.ui.*` imports or qualified references across
     * `exporter/`, `cloud/`, and `onlinecommunities/` (REQ-ARC-015.1, TST-ARC-015.1, ATT-10197).
     */
    @Test
    @Tst("TST-ARC-015.1")
    fun testExporterCloudOnlineCommunities_zeroUpwardUiInversions() {
        val mainDir = findMainSourceDir()
        val uiRefPattern = Regex("""\bcom\.atrainingtracker\.(?:trainingtracker|banalservice)\.ui\b""")
        val targetDirs = listOf(
            "com/atrainingtracker/trainingtracker/exporter",
            "com/atrainingtracker/trainingtracker/cloud",
            "com/atrainingtracker/trainingtracker/onlinecommunities"
        )
        val violations = mutableListOf<String>()
        for (dirRel in targetDirs) {
            val dir = File(mainDir, dirRel)
            assertTrue("Target directory must exist: $dirRel", dir.isDirectory)
            dir.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .forEach { file ->
                    val stripped = stripComments(file.readText())
                    if (uiRefPattern.containsMatchIn(stripped)) {
                        violations.add(file.relativeTo(mainDir).path.replace(File.separatorChar, '/'))
                    }
                }
        }
        assertTrue(
            "exporter/, cloud/, and onlinecommunities/ must have 0 upward .ui.* references (REQ-ARC-015.1): $violations",
            violations.isEmpty()
        )
    }
}
