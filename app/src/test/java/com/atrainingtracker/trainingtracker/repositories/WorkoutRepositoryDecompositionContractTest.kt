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
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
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
import java.lang.reflect.Modifier
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Architectural & behavioral contract suite verifying `ATT-10157` (`REQ-DAT-057.1`..`.5`)
 * without reading production `app/src/main/` source text (`docs/coding_standards.md §5.4`):
 * - Relocation of all data/repository types to `repositories/` with pure-`typealias` `ui/aftermath/` shims
 * - Domain collaborator decomposition, monolith baseline removal, and injectable `CoroutineDispatcher`s
 * - Zero raw `SQLiteDatabase`, `Cursor`, `.getDatabase()`, or `fun col(` backdoors via JVM reflection
 * - Zero `SharedPreferences` / `PreferenceManager` dependencies + legacy flag migration carry-over
 * - Unified non-1-Hz timestamp parsing, retired `pendingDeleteCascadeFlag`, and zero Detekt baseline entries
 */
// Linked test specs: TST-DAT-057, TST-DAT-057.1, TST-DAT-057.2, TST-DAT-057.3, TST-DAT-057.4, TST-DAT-057.5
class WorkoutRepositoryDecompositionContractTest {

    private companion object {
        const val EXPECTED_TS_0_S = 0L
        const val EXPECTED_TS_1_S = 5L
        const val EXPECTED_TS_2_S = 17L
        const val MAX_UI_DB_CALLER_CEILING = 5
        const val EXPECTED_ADVISORY_LOC = 1500
        const val EXPECTED_MAX_MONOLITH_LOC = 3000

        val RELOCATED_CLASS_NAMES = listOf(
            "com.atrainingtracker.trainingtracker.repositories.WorkoutRepository",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutRepositoryCacheSyncService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutLiveIngestionService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutTelemetryStreamService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutCropTransactionService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutLapMutationService",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutBackfillAndRaceService",
            "com.atrainingtracker.trainingtracker.repositories.PeriodsRepository",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapper",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapperMathKt",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutMmpRepositoryHelper",
            "com.atrainingtracker.trainingtracker.repositories.WorkoutMultiSourceSampleDiscovery",
            "com.atrainingtracker.trainingtracker.repositories.EquipmentDataProvider",
            "com.atrainingtracker.trainingtracker.repositories.SportDataProvider"
        )
    }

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

    private fun assertClassAbsent(fqcn: String) {
        val loaded = runCatching { Class.forName(fqcn, false, javaClass.classLoader) }.getOrNull()
        assertTrue("Class $fqcn must not exist on classpath", loaded == null)
    }

    private fun loadClassOrNull(fqcn: String): Class<*>? =
        runCatching { Class.forName(fqcn, false, javaClass.classLoader) }.getOrNull()

    private fun collectTargetClasses(baseFqcns: List<String>): List<Class<*>> = buildList {
        for (fqcn in baseFqcns) {
            val clazz = Class.forName(fqcn, false, javaClass.classLoader)
            add(clazz)
            addAll(clazz.declaredClasses)
            if (!fqcn.endsWith("Kt")) {
                loadClassOrNull("${fqcn}Kt")?.let { add(it) }
            }
        }
    }

    @Test
    @Tst("TST-DAT-057.1")
    fun testRelocation_classesExistInRepositoriesAndAftermathShimsAreZeroDb() {
        for (fqcn in RELOCATED_CLASS_NAMES) {
            assertNotNull("Class $fqcn must exist on classpath", Class.forName(fqcn, false, javaClass.classLoader))
        }

        // Compatibility typealiases resolve directly to repositories.* classes at compile time
        assertEquals(WorkoutRepository::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository::class.java)
        assertEquals(WorkoutStatsSummary::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary::class.java)
        assertEquals(PeriodsRepository::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository::class.java)
        assertEquals(WorkoutDataMapper::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper::class.java)
        assertEquals(
            WorkoutMultiSourceSampleDiscovery::class.java,
            com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMultiSourceSampleDiscovery::class.java
        )
        assertEquals(EquipmentDataProvider::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.EquipmentDataProvider::class.java)
        assertEquals(SportDataProvider::class.java, com.atrainingtracker.trainingtracker.ui.aftermath.SportDataProvider::class.java)

        val mainDir = findMainSourceDir()
        assertFalse(
            "WorkoutPathCursorExtractor.kt must be removed from ui/aftermath/",
            File(mainDir, "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutPathCursorExtractor.kt").exists()
        )
        assertFalse(
            "WorkoutMmpRepositoryHelper.kt must be removed from ui/aftermath/",
            File(mainDir, "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutMmpRepositoryHelper.kt").exists()
        )
        assertClassAbsent("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutPathCursorExtractor")
        assertClassAbsent("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutPathCursorExtractorKt")
        assertClassAbsent("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMmpRepositoryHelper")
        assertClassAbsent("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMmpRepositoryHelperKt")

        val shimFilesAndFqcns = listOf(
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMapper.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutMultiSourceSampleDiscovery.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMultiSourceSampleDiscovery",
            "com/atrainingtracker/trainingtracker/ui/aftermath/EquipmentDataProvider.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.EquipmentDataProvider",
            "com/atrainingtracker/trainingtracker/ui/aftermath/SportDataProvider.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.SportDataProvider",
            "com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepository.kt" to
                "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository"
        )
        // Pure typealias Kotlin files emit zero JVM classes; any *Kt facade holds only @Metadata (0 fields/methods/ctors)
        for ((rel, fqcn) in shimFilesAndFqcns) {
            assertTrue("Compatibility shim must exist: $rel", File(mainDir, rel).isFile)
            assertClassAbsent(fqcn)
            val ktFacade = loadClassOrNull("${fqcn}Kt")
            if (ktFacade != null) {
                assertTrue(
                    "${fqcn}Kt shim facade must declare 0 fields",
                    ktFacade.declaredFields.isEmpty()
                )
                assertTrue(
                    "${fqcn}Kt shim facade must declare 0 methods",
                    ktFacade.declaredMethods.isEmpty()
                )
                assertTrue(
                    "${fqcn}Kt shim facade must declare 0 constructors",
                    ktFacade.declaredConstructors.isEmpty()
                )
                assertTrue(
                    "${fqcn}Kt shim facade must declare 0 nested classes",
                    ktFacade.declaredClasses.isEmpty()
                )
            }
        }

        val uiDbBaseline = ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS
        assertTrue("BASELINE_ALLOWED_UI_DB_CALLERS must ratchet <= $MAX_UI_DB_CALLER_CEILING", uiDbBaseline.size <= MAX_UI_DB_CALLER_CEILING)
        assertTrue(
            "Relocated repositories must not remain in BASELINE_ALLOWED_UI_DB_CALLERS",
            uiDbBaseline.none { it.contains("WorkoutRepository") || it.contains("PeriodsRepository") }
        )
    }

    @Test
    @Tst("TST-DAT-057.2")
    fun testDecomposition_allCollaboratorsRegisteredWithInjectableDispatchers() {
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
            assertTrue("Decomposed file must exist: $rel", File(mainDir, rel).isFile)
        }

        // Verify WorkoutRepository composes WorkoutRepositoryCollaborators & all 6 extracted services
        assertTrue(
            "WorkoutRepository must hold WorkoutRepositoryCollaborators",
            WorkoutRepository::class.java.declaredFields.any { it.type == WorkoutRepositoryCollaborators::class.java }
        )
        val collaboratorReturnTypes = WorkoutRepositoryCollaborators::class.java.declaredMethods.map { it.returnType }.toSet()
        val expectedCollaborators = listOf(
            WorkoutRepositoryCacheSyncService::class.java,
            WorkoutLiveIngestionService::class.java,
            WorkoutTelemetryStreamService::class.java,
            WorkoutCropTransactionService::class.java,
            WorkoutLapMutationService::class.java,
            WorkoutBackfillAndRaceService::class.java
        )
        for (collab in expectedCollaborators) {
            assertTrue(
                "WorkoutRepositoryCollaborators must compose ${collab.simpleName}",
                collab in collaboratorReturnTypes
            )
        }

        val dispatcherClasses = expectedCollaborators + listOf(
            WorkoutRepository::class.java,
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

        val monolithBaseline = ArchitectureConformanceContractTest.MAX_MONOLITH_FILE_LOC_BASELINE
        assertFalse(
            "repositories/WorkoutRepository.kt must stay removed from MAX_MONOLITH_FILE_LOC_BASELINE",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt" in monolithBaseline
        )
        assertFalse(
            "ui/aftermath/WorkoutRepository.kt must stay removed from MAX_MONOLITH_FILE_LOC_BASELINE",
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt" in monolithBaseline
        )
        assertEquals(EXPECTED_ADVISORY_LOC, ArchitectureConformanceContractTest.ADVISORY_MONOLITH_LOC_THRESHOLD)
        assertEquals(EXPECTED_MAX_MONOLITH_LOC, ArchitectureConformanceContractTest.MAX_MONOLITH_LOC_THRESHOLD)
    }

    @Test
    @Tst("TST-DAT-057.3")
    fun testEncapsulation_zeroRawSqliteCursorOrDatabaseBackdoorsInTargetedRepositories() {
        val inspectedClasses = collectTargetClasses(RELOCATED_CLASS_NAMES)
        for (clazz in inspectedClasses) {
            for (field in clazz.declaredFields) {
                assertFalse(
                    "${clazz.simpleName}.${field.name} must not have type Cursor (REQ-DAT-057.3)",
                    Cursor::class.java.isAssignableFrom(field.type)
                )
                assertFalse(
                    "${clazz.simpleName}.${field.name} must not have type SQLiteDatabase (REQ-DAT-057.3)",
                    SQLiteDatabase::class.java.isAssignableFrom(field.type)
                )
            }
            for (ctor in clazz.declaredConstructors) {
                for (param in ctor.parameterTypes) {
                    assertFalse(
                        "${clazz.simpleName} constructor must not accept Cursor (REQ-DAT-057.3)",
                        Cursor::class.java.isAssignableFrom(param)
                    )
                    assertFalse(
                        "${clazz.simpleName} constructor must not accept SQLiteDatabase (REQ-DAT-057.3)",
                        SQLiteDatabase::class.java.isAssignableFrom(param)
                    )
                }
            }
            for (method in clazz.declaredMethods) {
                assertFalse(
                    "${clazz.simpleName}.${method.name} must not expose col() helper (REQ-DAT-057.3)",
                    method.name == "col"
                )
                assertFalse(
                    "${clazz.simpleName}.${method.name} must not expose getDatabase/getDbHelper backdoor (REQ-DAT-057.3)",
                    method.name == "getDatabase" || method.name == "getDbHelper"
                )
                assertFalse(
                    "${clazz.simpleName}.${method.name} must not take or return Cursor (REQ-DAT-057.3)",
                    Cursor::class.java.isAssignableFrom(method.returnType) ||
                        method.parameterTypes.any { Cursor::class.java.isAssignableFrom(it) }
                )
                assertFalse(
                    "${clazz.simpleName}.${method.name} must not take or return SQLiteDatabase (REQ-DAT-057.3)",
                    SQLiteDatabase::class.java.isAssignableFrom(method.returnType) ||
                        method.parameterTypes.any { SQLiteDatabase::class.java.isAssignableFrom(it) }
                )
                if (!method.isSynthetic && !Modifier.isPrivate(method.modifiers)) {
                    val retName = method.returnType.simpleName
                    assertFalse(
                        "${clazz.simpleName}.${method.name} must not expose public/internal *DatabaseManager or *DbHelper getter (REQ-DAT-057.3)",
                        retName.endsWith("DatabaseManager") || retName.endsWith("DbHelper")
                    )
                }
            }
        }

        val externalDbBaseline = ArchitectureConformanceContractTest.BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS
        assertFalse(
            "WorkoutRepository.kt must not appear in BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS",
            "com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt" in externalDbBaseline
        )
        assertTrue(
            "DATABASE upward UI imports baseline must remain empty",
            ArchitectureConformanceContractTest.BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS.isEmpty()
        )
    }

    @Test
    @Tst("TST-DAT-057.4")
    fun testPreferencesMigration_zeroPreferenceManagerAndLegacyFlagCarryOver() = runBlocking {
        val prefCheckedClasses = collectTargetClasses(
            listOf(
                "com.atrainingtracker.trainingtracker.repositories.WorkoutRepository",
                "com.atrainingtracker.trainingtracker.repositories.WorkoutBackfillAndRaceService",
                "com.atrainingtracker.trainingtracker.repositories.PeriodsRepository"
            )
        )
        for (clazz in prefCheckedClasses) {
            for (field in clazz.declaredFields) {
                assertFalse(
                    "${clazz.simpleName}.${field.name} must not hold SharedPreferences (REQ-DAT-057.4)",
                    SharedPreferences::class.java.isAssignableFrom(field.type)
                )
            }
            for (method in clazz.declaredMethods) {
                assertFalse(
                    "${clazz.simpleName}.${method.name} must not accept/return SharedPreferences (REQ-DAT-057.4)",
                    SharedPreferences::class.java.isAssignableFrom(method.returnType) ||
                        method.parameterTypes.any { SharedPreferences::class.java.isAssignableFrom(it) }
                )
            }
        }

        assertTrue(
            "WorkoutBackfillAndRaceService must route maintenance flags through SettingsDataStore",
            WorkoutBackfillAndRaceService::class.java.declaredMethods.any {
                it.returnType == SettingsDataStore::class.java ||
                    it.parameterTypes.any { p -> p == SettingsDataStore::class.java }
            }
        )
        assertTrue(
            "PeriodsRepository must route obsolete DB cleanup flag through SettingsDataStore",
            PeriodsRepository::class.java.declaredClasses.any { nested ->
                nested.declaredMethods.any { it.returnType == SettingsDataStore::class.java }
            }
        )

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
        assertEquals(EXPECTED_TS_0_S, t0)
        assertEquals(EXPECTED_TS_1_S, t1)
        assertEquals(EXPECTED_TS_2_S, t2)

        // 2. Legacy pendingDeleteCascadeFlag ThreadLocal retired
        assertFalse(
            "pendingDeleteCascadeFlag ThreadLocal must be retired",
            WorkoutRepository::class.java.declaredFields.any { it.name == "pendingDeleteCascadeFlag" }
        )

        // 3. Zero Detekt baseline entries remain for all 8 targeted files (via XML DOM parsing)
        val baselineDoc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(findRepoRootFile("app/detekt-baseline.xml"))
        val issueNodes = baselineDoc.getElementsByTagName("ID")
        val issueIds = (0 until issueNodes.length).map { issueNodes.item(it).textContent.orEmpty() }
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
                issueIds.any { it.contains(marker) }
            )
        }
    }
}
