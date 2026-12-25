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
 * 3. Tripwires detect unallow-listed UI database references or domain UI imports (REQ-PRO-050.3).
 * 4. docs/architecture.md defines explicit resource and timing budgets (SWE.2.BP4, REQ-PRO-052, REQ-PRO-130).
 */
// Linked test specs: TST-PRO-050, TST-PRO-052, TST-PRO-129, TST-PRO-130, TST-STR-001
class ArchitectureConformanceContractTest {

    companion object {
        private val DB_PATTERN = Regex("""\b[A-Za-z0-9_]*(?:DatabaseManager|DbHelper)\b""")
        private val BLOCK_COMMENT_PATTERN = Regex("""/\*[\s\S]*?\*/""")
        private val LINE_COMMENT_PATTERN = Regex("""//.*""")

        private val FORBIDDEN_DOMAIN_PATTERNS = listOf(
            Regex("""\bandroid\.view\b"""),
            Regex("""\bandroidx\.compose\b"""),
            Regex("""\bandroid\.widget\b"""),
            Regex("""\b[A-Za-z0-9_]*(?:DatabaseManager|DbHelper)\b""")
        )

        private val DATABASE_COMPOSE_IMPORT_PATTERN = Regex("""\bandroidx\.compose\b""")
        private val DATABASE_UPWARD_UI_IMPORT_PATTERN = Regex("""\bimport\s+(?:static\s+)?com\.atrainingtracker\..*\.ui\b""")

        private val FORBIDDEN_DATABASE_UPWARD_PATTERNS = listOf(
            DATABASE_COMPOSE_IMPORT_PATTERN,
            DATABASE_UPWARD_UI_IMPORT_PATTERN
        )

        /**
         * Ratcheted baseline of remaining legacy `trainingtracker/database/` files importing `com.atrainingtracker...ui.*`
         * DTOs/repositories (REQ-PRO-050.5, REQ-PRO-130.3, ATT-8202).
         * `WorkoutClusterEngine.kt` has been decoupled (0 `.ui.*` imports) and `banalservice/database/` stays at 0.
         */
        val BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS: Set<String> = setOf(
            "com/atrainingtracker/trainingtracker/database/ClimbsDatabaseManager.kt",
            "com/atrainingtracker/trainingtracker/database/RoutesDatabaseManager.kt",
            "com/atrainingtracker/trainingtracker/database/TrackingViewsDatabaseManager.java",
            "com/atrainingtracker/trainingtracker/database/WorkoutClusterCorridorDetector.kt",
            "com/atrainingtracker/trainingtracker/database/WorkoutClusterRepository.kt",
            "com/atrainingtracker/trainingtracker/database/WorkoutDeletionHelper.java",
            "com/atrainingtracker/trainingtracker/database/WorkoutPhotoManager.kt",
            "com/atrainingtracker/trainingtracker/database/WorkoutSummariesDatabaseManager.java",
            "com/atrainingtracker/trainingtracker/database/hrv/HrvPostWorkoutRecomputer.kt"
        )

        /**
         * Ratcheted baseline of existing UI files referencing DatabaseManager / DbHelper (REQ-PRO-050.3).
         * Net-new UI classes must use repositories/use-cases and are forbidden from direct DB bindings.
         * Enforces downward ratcheting: (baseline - detectedCallers).isEmpty() and size <= 23.
         */
        val BASELINE_ALLOWED_UI_DB_CALLERS: Set<String> = setOf(
            "com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt",
            "com/atrainingtracker/banalservice/ui/devices/devicedata/RawDeviceDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/EquipmentDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/SportDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMapper.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/editworkout/EditWorkoutViewModel.kt",
            "com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteMetricsRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersViewModel.kt",
            "com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/components/stats/StatsData.kt",
            "com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationsViewModel.kt",
            "com/atrainingtracker/trainingtracker/ui/map/MapInitialLocationResolver.kt",
            "com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/tracking/TrackingViewsRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/tracking/editsensorfield/EditSensorFieldViewModel.kt"
        )

        /**
         * Downward-ratcheting LoC ceiling baseline for existing > 1,500 LoC production files
         * (REQ-PRO-129.2, TST-PRO-129.2, ATT-8203).
         * Net-new files > 1,500 LoC and upward LoC growth beyond baseline fail immediately.
         * When a file is refactored below 1,501 LoC, remove it from this map to ratchet down.
         */
        const val MAX_MONOLITH_LOC_THRESHOLD = 1500
        val MAX_MONOLITH_FILE_LOC_BASELINE: Map<String, Int> = mapOf(
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt" to 5117,
            "com/atrainingtracker/trainingtracker/tracker/TrackerService.java" to 3220,
            "com/atrainingtracker/trainingtracker/database/WorkoutSummariesDatabaseManager.java" to 3148,
            "com/atrainingtracker/trainingtracker/database/TrackingViewsDatabaseManager.java" to 2631,
            "com/atrainingtracker/trainingtracker/settings/TuningPreferencesDataStore.kt" to 2410,
            "com/atrainingtracker/trainingtracker/TrainingApplication.java" to 2050,
            "com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileScreen.kt" to 1975,
            "com/atrainingtracker/trainingtracker/ui/map/TelemetryMetricGraph.kt" to 1965,
            "com/atrainingtracker/trainingtracker/ui/tracking/tracking/SensorGridScreen.kt" to 1953,
            "com/atrainingtracker/banalservice/devices/DeviceManager.java" to 1708,
            "com/atrainingtracker/banalservice/database/DevicesDatabaseManager.java" to 1671,
            "com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt" to 1635
        )

        fun stripComments(content: String): String {
            return content.replace(BLOCK_COMMENT_PATTERN, "").replace(LINE_COMMENT_PATTERN, "")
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
            ceiling = 17,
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

    // Linked test specs: TST-PRO-130.3
    @Test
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
        val detectedUiImporters = mutableSetOf<String>()
        val banalUiImporters = mutableListOf<String>()
        dbDirs.forEach { dbDir ->
            dbDir.walkTopDown().forEach { file ->
                if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                    val relPath = normalizePath(file, mainDir)
                    val lines = file.readLines()
                    lines.forEachIndexed { lineIdx, line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("import ")) {
                            if (DATABASE_COMPOSE_IMPORT_PATTERN.containsMatchIn(trimmed)) {
                                composeViolations.add("$relPath:${lineIdx + 1}: $trimmed")
                            }
                            if (DATABASE_UPWARD_UI_IMPORT_PATTERN.containsMatchIn(trimmed)) {
                                detectedUiImporters.add(relPath)
                                if (relPath.startsWith("com/atrainingtracker/banalservice/database/")) {
                                    banalUiImporters.add("$relPath:${lineIdx + 1}: $trimmed")
                                }
                            }
                        }
                    }
                }
            }
        }

        assertTrue(
            "Database persistence layer must never import Compose classes (REQ-PRO-050.5):\n  " +
                composeViolations.joinToString("\n  "),
            composeViolations.isEmpty()
        )
        assertTrue(
            "banalservice/database/ must remain strictly at 0 upward .ui.* imports (REQ-PRO-130.3):\n  " +
                banalUiImporters.joinToString("\n  "),
            banalUiImporters.isEmpty()
        )
        assertFalse(
            "WorkoutClusterEngine.kt must remain decoupled with 0 upward .ui.* imports (REQ-PRO-130.2)",
            "com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt" in detectedUiImporters
        )

        AuditBaselineRatchet.assertOneDirectionalSetBaseline(
            auditName = "ArchitectureConformanceContractTest(DB->UI)",
            detected = detectedUiImporters,
            baseline = BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS,
            ceiling = 10,
            baselineHintPath = "ArchitectureConformanceContractTest.BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS",
            requirementRef = "REQ-PRO-130.3"
        )
    }

    @Test
    @Tst("TST-PRO-050.1")
    fun testBaseline_containsExpectedCount() {
        val current = BASELINE_ALLOWED_UI_DB_CALLERS.size
        if (current < 17) {
            println("INFO [ArchitectureConformanceContractTest] Positive ratchet: UI DB callers shrunk to $current <= 17; lower ceiling when ready.")
        }
        assertTrue(
            "Recorded legacy UI database callers in ratcheting baseline must stay <= 17 (REQ-PRO-050.3, ATT-10115, ATT-10515): current=$current",
            current <= 17
        )
    }

    @Test
    @Tst("TST-PRO-050.1")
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

        val monolithImproved = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("Foo.kt" to 1400),
            baselineMaxLocByPath = mapOf("Foo.kt" to 1700, "Deleted.kt" to 1600),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 16,
            requirementRef = "REQ-PRO-129.2"
        )
        assertTrue("Monolith shrinking <= 1500 LoC or removed must pass with INFO hint", monolithImproved.passed)
        assertNull(monolithImproved.failureMessage)
        assertNotNull(monolithImproved.ratchetInfo)
        assertTrue(monolithImproved.ratchetInfo!!.contains("Foo.kt"))

        val monolithGrown = AuditBaselineRatchet.evaluateMonolithLocBaseline(
            actualLocByPath = mapOf("Foo.kt" to 1701),
            baselineMaxLocByPath = mapOf("Foo.kt" to 1700),
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 16,
            requirementRef = "REQ-PRO-129.2"
        )
        assertFalse("Monolith growing above baseline LoC must fail", monolithGrown.passed)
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

    // Linked test specs: TST-PRO-130.3
    @Test
    fun testRatchetingTripwire_detectsForbiddenDatabaseUpwardImport() {
        val mockComposeImport = "import androidx.compose.ui.graphics.Color"
        val mockUiScreenImport = "import com.atrainingtracker.trainingtracker.ui.tracking.TrackingTabsScreen"
        val mockUiAftermathRepoImport = "import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository"
        val mockUiAftermathDtoImport = "import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData"

        assertTrue(
            "Tripwire must catch forbidden Compose import in database layer (REQ-PRO-050.5)",
            FORBIDDEN_DATABASE_UPWARD_PATTERNS.any { it.containsMatchIn(mockComposeImport) }
        )
        assertTrue(
            "Tripwire must catch forbidden UI screen import in database layer (REQ-PRO-050.5)",
            FORBIDDEN_DATABASE_UPWARD_PATTERNS.any { it.containsMatchIn(mockUiScreenImport) }
        )
        assertTrue(
            "Tripwire must catch non-UI-suffix upward ui.aftermath repository import in database layer (REQ-PRO-130.3)",
            FORBIDDEN_DATABASE_UPWARD_PATTERNS.any { it.containsMatchIn(mockUiAftermathRepoImport) }
        )
        assertTrue(
            "Tripwire must catch non-UI-suffix upward ui.aftermath DTO import in database layer (REQ-PRO-130.3)",
            FORBIDDEN_DATABASE_UPWARD_PATTERNS.any { it.containsMatchIn(mockUiAftermathDtoImport) }
        )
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
     * Enforces monotonic downward-ratcheting LoC ceiling across all Kotlin/Java files > 1,500 LoC
     * in app/src/main/java (REQ-PRO-129.2, TST-PRO-129.2, ATT-8203).
     */
    // Linked test specs: TST-PRO-129.2
    @Test
    fun testMonolithLocRatchet_noNewOrGrowingGodClasses() {
        val mainDir = findMainSourceDir()
        val actualLocByPath = mutableMapOf<String, Int>()

        mainDir.walkTopDown().forEach { file ->
            if (file.isFile && (file.name.endsWith(".kt") || file.name.endsWith(".java"))) {
                val relPath = normalizePath(file, mainDir)
                actualLocByPath[relPath] = file.readLines().size
            }
        }

        AuditBaselineRatchet.assertOneDirectionalMonolithLocBaseline(
            actualLocByPath = actualLocByPath,
            baselineMaxLocByPath = MAX_MONOLITH_FILE_LOC_BASELINE,
            locThreshold = MAX_MONOLITH_LOC_THRESHOLD,
            maxBaselineCount = 16,
            requirementRef = "REQ-PRO-129.2"
        )
    }

    @Test
    fun testMonolithLocBaseline_containsExpectedCeilingCount() {
        assertTrue(
            "Monolith baseline size (${MAX_MONOLITH_FILE_LOC_BASELINE.size}) must stay <= 16 (REQ-PRO-129.2)",
            MAX_MONOLITH_FILE_LOC_BASELINE.size <= 16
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
            "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository",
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
}
