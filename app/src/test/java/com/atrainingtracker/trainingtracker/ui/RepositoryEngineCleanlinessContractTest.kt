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

package com.atrainingtracker.trainingtracker.ui

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural contract test verifying database manager decoupling across Phase B engines,
 * exporters, and migration layer (REQ-DAT-041, TST-DAT-037.1).
 *
 * Ensures that background processing engines and exporters (WorkoutClusterEngine, LegacyImportEngine,
 * StravaUploader, FitFileWriter, TCXFileWriter, WorkoutDeletionHelper, BackupManager) eliminate direct
 * `*DatabaseManager.getInstance(...)` and `*DbHelper.getInstance(...)` calls, routing database access
 * cleanly through domain repositories.
 */
class RepositoryEngineCleanlinessContractTest {

    private fun resolveFile(relativePath: String): File {
        val projectDir = File(System.getProperty("user.dir") ?: ".")
        val candidates = listOf(
            File(projectDir, relativePath),
            File(projectDir, "app/$relativePath"),
            File(projectDir, "../app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() } ?: File(projectDir, "app/$relativePath")
    }

    private val directDbInstantiationPattern = Regex("""\b\w*(DatabaseManager|DbHelper)\s*\.\s*getInstance\s*\(""")

    @Test
    fun testWorkoutClusterEngine_zeroDatabaseManagerInstantiation() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt")
        assertTrue("WorkoutClusterEngine.kt must exist", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "WorkoutClusterEngine.kt must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.1), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "WorkoutClusterEngine.kt must route persistence through ClusterPersistencePorts (REQ-DAT-041.1, REQ-DAT-055.1)",
            content.contains("ClusterPersistencePorts.")
        )
    }

    @Test
    fun testLegacyImportEngine_zeroDatabaseManagerInstantiation() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt")
        assertTrue("LegacyImportEngine.kt must exist", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "LegacyImportEngine.kt must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.2), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "LegacyImportEngine.kt must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
        assertTrue(
            "LegacyImportEngine.kt must route export-status/Strava calls through ExportStatusPersistencePort (REQ-ARC-013.1)",
            content.contains("ExportStatusPersistencePort.")
        )
    }

    @Test
    fun testStravaUploader_zeroDatabaseManagerInstantiation() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/uploader/StravaUploader.kt")
        assertTrue("StravaUploader.kt must exist", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "StravaUploader.kt must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.3), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "StravaUploader.kt must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
        assertTrue(
            "StravaUploader.kt must route through StravaUploadPersistencePort",
            content.contains("StravaUploadPersistencePort.resolve")
        )
    }

    @Test
    fun testFitFileWriter_zeroDatabaseManagerInstantiation() {
        val ktFile = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.kt")
        val file = if (ktFile.exists()) ktFile else resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.java")
        assertTrue("FitFileWriter source must exist (.kt or .java)", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "FitFileWriter must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.4), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "FitFileWriter must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
        assertTrue(
            "FitFileWriter must route through SportTypesRepository",
            content.contains("SportTypesRepository.getInstance")
        )
    }

    @Test
    fun testTCXFileWriter_zeroDatabaseManagerInstantiation() {
        val ktFile = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.kt")
        val file = if (ktFile.exists()) ktFile else resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.java")
        assertTrue("TCXFileWriter source must exist (.kt or .java)", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "TCXFileWriter must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.4), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "TCXFileWriter must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
        assertTrue(
            "TCXFileWriter must route through SportTypesRepository",
            content.contains("SportTypesRepository.getInstance")
        )
    }

    @Test
    fun testWorkoutDeletionHelper_zeroDatabaseManagerInstantiation() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutDeletionHelper.java")
        assertTrue("WorkoutDeletionHelper.java must exist", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "WorkoutDeletionHelper.java must contain zero DatabaseManager/DbHelper getInstance references (REQ-DAT-041.5), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "WorkoutDeletionHelper.java must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
    }

    @Test
    fun testBackupManager_zeroDatabaseManagerInstantiation() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/migration/BackupManager.kt")
        assertTrue("BackupManager.kt must exist", file.exists())
        val content = file.readText()

        val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "BackupManager.kt must contain zero DatabaseManager/DbHelper getInstance references, found: $matches",
            matches.isEmpty()
        )
    }

    @Test
    fun testTST_DAT_038_1_repositoryReflection_zeroPublicDatabaseBackdoors() {
        val repoClasses = listOf(
            com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository::class.java,
            com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository::class.java,
            com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository::class.java,
            com.atrainingtracker.trainingtracker.repositories.RoutesRepository::class.java
        )

        val violations = mutableListOf<String>()

        for (clazz in repoClasses) {
            for (method in clazz.methods) {
                if (method.declaringClass == java.lang.Object::class.java) continue
                if (method.isSynthetic || method.name.startsWith("access$")) continue
                if (!java.lang.reflect.Modifier.isPublic(method.modifiers)) continue

                val returnType = method.returnType
                val returnTypeName = returnType.name

                if (returnTypeName == "android.database.Cursor" ||
                    returnTypeName == "android.database.sqlite.SQLiteDatabase" ||
                    returnTypeName.endsWith("DatabaseManager") ||
                    returnTypeName.endsWith("DbHelper")
                ) {
                    violations.add("${clazz.simpleName}.${method.name}() returns $returnTypeName")
                }
            }
        }

        assertTrue(
            "Repositories must expose zero public methods returning Cursor, SQLiteDatabase, *DatabaseManager, or *DbHelper (REQ-DAT-042.1, TST-DAT-038.1), found violations: $violations",
            violations.isEmpty()
        )
    }

    @Test
    fun testTST_DAT_038_2_phaseBEngines_zeroProhibitedDatabaseImports() {
        val filesToCheck = listOf(
            if (resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.kt").exists())
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.kt"
            else
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.java",
            if (resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.kt").exists())
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.kt"
            else
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.java",
            if (resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/BaseFileWriter.kt").exists())
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/BaseFileWriter.kt"
            else
                "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/BaseFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutDeletionHelper.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/uploader/StravaUploader.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/CSVFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/GCFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/GPXFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/SensorDiagnosticBundlePackager.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt"
        )

        val prohibitedImportPattern = Regex("""^import\s+.*(android\.database\.Cursor|android\.database\.sqlite\.SQLiteDatabase|\b\w*DatabaseManager\b|\b\w*DbHelper\b)""", RegexOption.MULTILINE)

        val violations = mutableListOf<String>()

        for (relativePath in filesToCheck) {
            val file = resolveFile(relativePath)
            assertTrue("File $relativePath must exist", file.exists())
            val content = file.readText()

            val matches = prohibitedImportPattern.findAll(content).map { it.value.trim() }.toList()
            if (matches.isNotEmpty()) {
                violations.add("${file.name}: $matches")
            }
        }

        assertTrue(
            "Phase B engines must contain zero imports of Cursor, SQLiteDatabase, *DatabaseManager, or *DbHelper (REQ-DAT-042.6, TST-DAT-038.2), violations: $violations",
            violations.isEmpty()
        )
    }

    @Test
    @Tst("TST-ARC-015.2")
    fun testExporterWorkoutDbRouting_zeroDirectWorkoutSamplesOrSummariesDbAccess() {
        val pureWriters = listOf(
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/CSVFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/GCFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/GPXFileWriter.java",
            "src/main/java/com/atrainingtracker/trainingtracker/exporter/SensorDiagnosticBundlePackager.kt"
        )
        for (rel in pureWriters) {
            val file = resolveFile(rel)
            assertTrue("$rel must exist", file.exists())
            val content = file.readText()
            val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
            assertTrue(
                "$rel must contain zero DatabaseManager/DbHelper getInstance calls (REQ-ARC-015.2), found: $matches",
                matches.isEmpty()
            )
            assertTrue(
                "$rel must route through WorkoutRepository (REQ-ARC-015.2)",
                content.contains("WorkoutRepository.getInstance")
            )
        }

        val exportManager = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/exporter/ExportManager.java")
        assertTrue("ExportManager.java must exist", exportManager.exists())
        val exportManagerContent = exportManager.readText()
        val forbiddenWorkoutDbPattern = Regex("""\b(WorkoutSummaries|WorkoutSamples|Laps)(DatabaseManager|DbHelper)\b""")
        val exportManagerViolations = forbiddenWorkoutDbPattern.findAll(exportManagerContent).map { it.value }.toList()
        assertTrue(
            "ExportManager.java must not directly access WorkoutSummaries/WorkoutSamples/Laps DB helpers (REQ-ARC-015.2): $exportManagerViolations",
            exportManagerViolations.isEmpty()
        )
        assertTrue(
            "ExportManager.java must route workout lookup through WorkoutRepository (REQ-ARC-015.2)",
            exportManagerContent.contains("WorkoutRepository.getInstance")
        )
    }
}
