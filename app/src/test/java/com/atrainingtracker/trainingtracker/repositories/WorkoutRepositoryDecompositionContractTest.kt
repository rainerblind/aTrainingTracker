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

package com.atrainingtracker.trainingtracker.repositories

import android.content.SharedPreferences
import androidx.datastore.preferences.core.emptyPreferences
import com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural & behavioral contract suite verifying `ATT-10157` (`REQ-DAT-057.1`..`.5`):
 * - Relocation of all 8 data/repository files to `repositories/` with zero-DB `ui/aftermath/` shims
 * - `< 1,000` LoC decomposition and injectable `CoroutineDispatcher`s across all collaborators
 * - Zero raw `SQLiteDatabase`, `Cursor`, `.database`/`.getDatabase()`, or `fun col(` backdoors
 * - Zero `PreferenceManager.getDefaultSharedPreferences` + legacy flag upgrade carry-over
 * - Unified non-1-Hz timestamp parsing, retired `pendingDeleteCascadeFlag`, single-reload cluster sync,
 *   and zero Detekt baseline entries across the 8 targeted files.
 */
// Linked test specs: TST-DAT-057, TST-DAT-057.1, TST-DAT-057.2, TST-DAT-057.3, TST-DAT-057.4, TST-DAT-057.5
class WorkoutRepositoryDecompositionContractTest {

    private fun findMainSourceDir(): File {
        val candidates = listOf(
            File("app/src/main/java"),
            File("src/main/java"),
            File("../app/src/main/java"),
            File("../src/main/java")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
    }

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    @Tst("TST-DAT-057.1")
    fun testRelocation_classesExistInRepositoriesAndAftermathShimsAreZeroDb() {
        val relocatedFqcns = listOf(
            "com.atrainingtracker.trainingtracker.repositories.WorkoutRepository",
            "com.atrainingtracker.trainingtracker.repositories.PeriodsRepository",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapper",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutMmpRepositoryHelper",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutMultiSourceSampleDiscovery",
            "com.atrainingtracker.trainingtracker.repositories.EquipmentDataProvider",
            "com.atrainingtracker.trainingtracker.repositories.SportDataProvider",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutLiveIngestionService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutTelemetryStreamService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutCropTransactionService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutLapMutationService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutBackfillAndRaceService"
        )
        for (fqcn in relocatedFqcns) {
            assertNotNull("Class $fqcn must exist on classpath", Class.forName(fqcn, false, javaClass.classLoader))
        }

        val mainDir = findMainSourceDir()
        assertFalse(
            "WorkoutPathCursorExtractor.kt must be removed from ui/aftermath/",
            File(mainDir, "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutPathCursorExtractor.kt").exists()
        )
        assertFalse(
            "WorkoutMmpRepositoryHelper.kt must be removed from ui/aftermath/",
            File(mainDir, "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutMmpRepositoryHelper.kt").exists()
        )

        val shimPaths = listOf(
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMapper.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutMultiSourceSampleDiscovery.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/EquipmentDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/SportDataProvider.kt",
            "com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepository.kt"
        )
        for (rel in shimPaths) {
            val file = File(mainDir, rel)
            assertTrue("Compatibility shim must exist: $rel", file.isFile)
            val stripped = ArchitectureConformanceContractTest.stripComments(file.readText())
            assertTrue("Shim $rel must only contain typealias declarations", stripped.contains("typealias "))
            assertFalse("Shim $rel must not reference DatabaseManager", stripped.contains("DatabaseManager"))
            assertFalse("Shim $rel must not reference DbHelper", stripped.contains("DbHelper"))
            assertFalse("Shim $rel must not reference Cursor", stripped.contains("Cursor"))
            assertFalse("Shim $rel must not reference SQLiteDatabase", stripped.contains("SQLiteDatabase"))
        }
    }

    @Test
    @Tst("TST-DAT-057.2")
    fun testDecomposition_allCollaboratorsUnder1000LocWithInjectableDispatchers() {
        val mainDir = findMainSourceDir()
        val decomposedFiles = listOf(
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepositoryCacheSyncService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutLiveIngestionService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutTelemetryStreamService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutCropTransactionService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutLapMutationService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutBackfillAndRaceService.kt",
            "com/atrainingtracker/trainingtracker/repositories/PeriodsRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutDataMapper.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutDataMapperMath.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutMmpRepositoryHelper.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutMultiSourceSampleDiscovery.kt",
            "com/atrainingtracker/trainingtracker/repositories/EquipmentDataProvider.kt",
            "com/atrainingtracker/trainingtracker/repositories/SportDataProvider.kt"
        )
        for (rel in decomposedFiles) {
            val file = File(mainDir, rel)
            assertTrue("Decomposed file must exist: $rel", file.isFile)
            val loc = file.readLines().size
            assertTrue("$rel must stay strictly < 1,000 LoC (actual=$loc)", loc < 1000)
        }

        val dispatcherClasses = listOf(
            WorkoutRepository::class.java,
            WorkoutRepositoryCacheSyncService::class.java,
            WorkoutLiveIngestionService::class.java,
            WorkoutTelemetryStreamService::class.java,
            WorkoutCropTransactionService::class.java,
            WorkoutLapMutationService::class.java,
            WorkoutBackfillAndRaceService::class.java,
            PeriodsRepository::class.java
        )
        for (clazz in dispatcherClasses) {
            val hasDispatcherParam = clazz.declaredConstructors.any { ctor ->
                ctor.parameterTypes.any { CoroutineDispatcher::class.java.isAssignableFrom(it) }
            }
            assertTrue(
                "${clazz.simpleName} must accept an injectable CoroutineDispatcher constructor parameter",
                hasDispatcherParam
            )
        }
    }

    @Test
    @Tst("TST-DAT-057.3")
    fun testEncapsulation_zeroRawSqliteCursorOrDatabaseBackdoorsInTargetedRepositories() {
        val mainDir = findMainSourceDir()
        val guardedFiles = listOf(
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepositoryCacheSyncService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutLiveIngestionService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutTelemetryStreamService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutCropTransactionService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutLapMutationService.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutBackfillAndRaceService.kt",
            "com/atrainingtracker/trainingtracker/repositories/PeriodsRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutDataMapper.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutDataMapperMath.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutMmpRepositoryHelper.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutMultiSourceSampleDiscovery.kt",
            "com/atrainingtracker/trainingtracker/repositories/EquipmentDataProvider.kt",
            "com/atrainingtracker/trainingtracker/repositories/SportDataProvider.kt"
        )
        val rawDbCall = Regex("""\.(?:database|getDatabase\s*\(\s*\))\b""")
        val forbiddenTokens = listOf(
            "android.database.Cursor",
            "android.database.sqlite.SQLiteDatabase",
            "fun col("
        )
        for (rel in guardedFiles) {
            val stripped = ArchitectureConformanceContractTest.stripComments(File(mainDir, rel).readText())
            val nonImportCode = stripped.lineSequence()
                .filterNot { it.trimStart().startsWith("import ") || it.trimStart().startsWith("package ") }
                .joinToString("\n")
            for (token in forbiddenTokens) {
                assertFalse("$rel must not contain '$token' (REQ-DAT-057.3)", stripped.contains(token))
            }
            assertFalse(
                "$rel must not directly access .database / .getDatabase() (REQ-DAT-057.3)",
                rawDbCall.containsMatchIn(nonImportCode)
            )
        }
    }

    @Test
    @Tst("TST-DAT-057.4")
    fun testPreferencesMigration_zeroPreferenceManagerAndLegacyFlagCarryOver() = runBlocking {
        val mainDir = findMainSourceDir()
        val prefCheckedFiles = listOf(
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutBackfillAndRaceService.kt",
            "com/atrainingtracker/trainingtracker/repositories/PeriodsRepository.kt"
        )
        for (rel in prefCheckedFiles) {
            val stripped = ArchitectureConformanceContractTest.stripComments(File(mainDir, rel).readText())
            assertFalse(
                "$rel must not access PreferenceManager.getDefaultSharedPreferences (REQ-DAT-057.4)",
                stripped.contains("PreferenceManager.getDefaultSharedPreferences")
            )
        }

        val legacySp = mockk<SharedPreferences>(relaxed = true)
        val legacyEditor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { legacySp.edit() } returns legacyEditor
        every { legacyEditor.remove(any()) } returns legacyEditor
        every { legacySp.contains(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1) } returns true
        every { legacySp.getBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1, false) } returns true
        every { legacySp.contains(WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2) } returns true
        every { legacySp.getBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2, false) } returns true
        every { legacySp.contains(WorkoutRepository.PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3) } returns false
        every {
            legacySp.contains(PeriodsRepository.PREF_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED)
        } returns true
        every {
            legacySp.getBoolean(PeriodsRepository.PREF_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED, false)
        } returns true

        val migration = SettingsDataStore.createLegacyMaintenanceFlagsMigration(
            sharedPreferencesProvider = { legacySp }
        )
        val initial = emptyPreferences()
        assertTrue("Migration must activate when legacy flags are present", migration.shouldMigrate(initial))

        val migrated = migration.migrate(initial)
        assertEquals(true, migrated[SettingsDataStore.KEY_CLIMBS_WORKOUT_BACKFILL_V1])
        assertEquals(true, migrated[SettingsDataStore.KEY_CLIMBS_WORKOUT_CLEANUP_V2])
        assertEquals(null, migrated[SettingsDataStore.KEY_CLIMBS_WORKOUT_DEDUPLICATION_V3])
        assertEquals(true, migrated[SettingsDataStore.KEY_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED])

        migration.cleanUp()
        verify(exactly = 1) { legacyEditor.remove(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1) }
        verify(exactly = 1) { legacyEditor.remove(WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2) }
        verify(exactly = 1) { legacyEditor.remove(PeriodsRepository.PREF_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED) }
        verify(exactly = 1) { legacyEditor.apply() }
    }

    @Test
    @Tst("TST-DAT-057.5")
    fun testWorkaroundCleanup_unifiedTimestampsNoThreadLocalAndZeroDetektBaselineEntries() {
        // 1. Unified non-1-Hz ISO timestamp parsing (fixes cursor.position drift in cardio-power dynamics)
        val (t0, anchor0) = WorkoutTelemetryStreamService.resolveSampleElapsedSeconds(
            timeActiveS = null,
            timeTotalS = null,
            timeStr = "2026-12-20 10:00:00",
            sampleIndex = 0L,
            initialEpochSec = null
        )
        val (t1, anchor1) = WorkoutTelemetryStreamService.resolveSampleElapsedSeconds(
            timeActiveS = null,
            timeTotalS = null,
            timeStr = "2026-12-20 10:00:05",
            sampleIndex = 1L,
            initialEpochSec = anchor0
        )
        val (t2, _) = WorkoutTelemetryStreamService.resolveSampleElapsedSeconds(
            timeActiveS = null,
            timeTotalS = null,
            timeStr = "2026-12-20 10:00:17",
            sampleIndex = 2L,
            initialEpochSec = anchor1
        )
        assertEquals(0L, t0)
        assertEquals(5L, t1)
        assertEquals(17L, t2)

        // 2. Legacy pendingDeleteCascadeFlag ThreadLocal retired
        assertFalse(
            "pendingDeleteCascadeFlag ThreadLocal must be retired",
            WorkoutRepository::class.java.declaredFields.any { it.name == "pendingDeleteCascadeFlag" }
        )

        // 3. Zero Detekt baseline entries remain for all 8 targeted files
        val baselineText = findRepoRootFile("app/detekt-baseline.xml").readText()
        val targetedFiles = listOf(
            ":WorkoutRepository.kt$",
            ":PeriodsRepository.kt$",
            ":WorkoutDataMapper.kt$",
            ":WorkoutPathCursorExtractor.kt$",
            ":EquipmentDataProvider.kt$",
            ":SportDataProvider.kt$",
            ":WorkoutMmpRepositoryHelper.kt$",
            ":WorkoutMultiSourceSampleDiscovery.kt$"
        )
        for (marker in targetedFiles) {
            assertFalse(
                "app/detekt-baseline.xml must contain 0 entries for $marker (REQ-DAT-057.5)",
                baselineText.contains(marker)
            )
        }
    }
}
