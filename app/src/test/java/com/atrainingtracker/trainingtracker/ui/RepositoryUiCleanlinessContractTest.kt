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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural contract test verifying database manager decoupling across presentation layers
 * (REQ-UI-507, TST-UI-507.1).
 *
 * Ensures that presentation layer files (MainActivityWithNavigation, ImportBackupTabsScreen,
 * ControlTrackingViewModel, EquipmentViewModel) route all database access through domain repositories
 * and eliminate direct SQLite database manager calls.
 */
// Linked test specs: TST-UI-510
class RepositoryUiCleanlinessContractTest {

    private fun resolveFile(relativePath: String): File {
        val projectDir = File(System.getProperty("user.dir") ?: ".")
        val candidates = listOf(
            File(projectDir, relativePath),
            File(projectDir, "app/$relativePath"),
            File(projectDir, "../app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() } ?: File(projectDir, "app/$relativePath")
    }

    private val dbManagerPattern = Regex("""\b(Devices|SportType|TrackingViews|WorkoutSummaries)DatabaseManager\b""")

    @Test
    fun testMainActivityWithNavigation_zeroDatabaseManagerReferences() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt")
        val delegateFile = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/activities/SensorBatteryMonitorDelegate.kt")
        assertTrue("MainActivityWithNavigation.kt must exist", file.exists())
        assertTrue("SensorBatteryMonitorDelegate.kt must exist", delegateFile.exists())
        val content = file.readText()
        val delegateContent = delegateFile.readText()

        val matches = dbManagerPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "MainActivityWithNavigation.kt must contain zero DatabaseManager references (REQ-UI-507.1), found: $matches",
            matches.isEmpty()
        )
        val delegateMatches = dbManagerPattern.findAll(delegateContent).map { it.value }.toList()
        assertTrue(
            "SensorBatteryMonitorDelegate.kt must contain zero DatabaseManager references (REQ-UI-507.1), found: $delegateMatches",
            delegateMatches.isEmpty()
        )
        assertTrue(
            "MainActivityWithNavigation.kt must route through DeviceDataRepository (directly or via SensorBatteryMonitorDelegate)",
            content.contains("DeviceDataRepository.getInstance") ||
                (content.contains("SensorBatteryMonitorDelegate") && delegateContent.contains("DeviceDataRepository.getInstance"))
        )
        assertTrue(
            "MainActivityWithNavigation.kt must route through TrackingViewsRepository",
            content.contains("TrackingViewsRepository.getInstance")
        )
        assertTrue(
            "MainActivityWithNavigation.kt must route through WorkoutRepository",
            content.contains("WorkoutRepository.getInstance")
        )
    }

    @Test
    fun testImportBackupTabsScreen_zeroDatabaseManagerReferences() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/migration/ImportBackupTabsScreen.kt")
        assertTrue("ImportBackupTabsScreen.kt must exist", file.exists())
        val content = file.readText()

        val matches = dbManagerPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "ImportBackupTabsScreen.kt must contain zero DatabaseManager references (REQ-UI-507.2), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "ImportBackupTabsScreen.kt must route through SportTypesRepository",
            content.contains("SportTypesRepository")
        )
    }

    @Test
    fun testControlTrackingViewModel_zeroDatabaseManagerReferences() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/controltracking/ControlTrackingViewModel.kt")
        assertTrue("ControlTrackingViewModel.kt must exist", file.exists())
        val content = file.readText()

        val matches = dbManagerPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "ControlTrackingViewModel.kt must contain zero DatabaseManager references (REQ-UI-507.4), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "ControlTrackingViewModel.kt must route sensor seeding through DeviceDataRepository",
            content.contains("devicesRepository.hasPairedRemoteDevices()")
        )
        assertTrue(
            "ControlTrackingViewModel.kt must route unfinished workout check through WorkoutRepository",
            content.contains("workoutRepository.hasUnfinishedWorkout()")
        )
    }

    @Test
    fun testEquipmentViewModel_zeroDatabaseManagerGetInstance() {
        val file = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt")
        assertTrue("EquipmentViewModel.kt must exist", file.exists())
        val content = file.readText()

        assertFalse(
            "EquipmentViewModel.kt must not contain DatabaseManager imports or calls (REQ-UI-507.3, REQ-UI-511.3)",
            content.contains("DatabaseManager")
        )
        assertFalse(
            "EquipmentViewModel.kt must not contain DbHelper imports or calls (REQ-UI-511.3)",
            content.contains("DbHelper")
        )
        assertFalse(
            "EquipmentViewModel.kt must not contain deprecated dbSportHelper (REQ-UI-511.3)",
            content.contains("dbSportHelper")
        )
        assertFalse(
            "EquipmentViewModel.kt must not contain deprecated dbDevicesHelper (REQ-UI-511.3)",
            content.contains("dbDevicesHelper")
        )
        assertFalse(
            "EquipmentViewModel.kt must not contain deprecated dbSummariesManager (REQ-UI-511.3)",
            content.contains("dbSummariesManager")
        )
        assertTrue(
            "EquipmentViewModel.kt must support EquipmentRepository injection (REQ-UI-511.3)",
            content.contains("equipmentRepository: EquipmentRepository")
        )
        assertTrue(
            "EquipmentViewModel.kt must support SportTypesRepository injection",
            content.contains("sportTypesRepository: SportTypesRepository")
        )
        assertTrue(
            "EquipmentViewModel.kt must support DeviceDataRepository injection",
            content.contains("deviceDataRepository: DeviceDataRepository")
        )
        assertTrue(
            "EquipmentViewModel.kt must support WorkoutRepository injection",
            content.contains("workoutRepository: WorkoutRepository")
        )
    }

    @Test
    fun testRepositories_returnPureDomainDtos() {
        val devRepoFile = resolveFile("src/main/java/com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt")
        assertTrue("DeviceDataRepository.kt must exist", devRepoFile.exists())
        val devRepoContent = devRepoFile.readText()
        assertTrue(
            "DeviceDataRepository must return List<CriticalBatteryDevice> (REQ-UI-511.1)",
            devRepoContent.contains("fun getCriticalBatteryDevices(threshold: Int): List<CriticalBatteryDevice>")
        )
        assertTrue(
            "DeviceDataRepository.allRemoteSensors must return List<SimpleSensorInfo> (REQ-UI-511.1)",
            devRepoContent.contains("val allRemoteSensors: List<SimpleSensorInfo>")
        )
        assertTrue(
            "DeviceDataRepository.getSensorsForSportType must return List<SimpleSensorInfo> (REQ-UI-511.1)",
            devRepoContent.contains("fun getSensorsForSportType(sportType: BSportType): List<SimpleSensorInfo>")
        )

        val sportRepoFile = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/repositories/SportTypesRepository.kt")
        assertTrue("SportTypesRepository.kt must exist", sportRepoFile.exists())
        val sportRepoContent = sportRepoFile.readText()
        assertTrue(
            "SportTypesRepository.sportTypesList must return List<SimpleSportTypeInfo> (REQ-UI-511.1)",
            sportRepoContent.contains("val sportTypesList: List<SimpleSportTypeInfo>")
        )
        assertTrue(
            "SportTypesRepository.getSportTypes must return List<SimpleSportTypeInfo> (REQ-UI-511.1)",
            sportRepoContent.contains("fun getSportTypes(bSportType: BSportType?): List<SimpleSportTypeInfo>")
        )

        val workoutRepoFile = resolveFile("src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt")
        assertTrue("WorkoutRepository.kt must exist", workoutRepoFile.exists())
        val workoutRepoContent = workoutRepoFile.readText()
        assertTrue(
            "WorkoutRepository.getEquipmentStats must return WorkoutStatsSummary (REQ-UI-511.1)",
            workoutRepoContent.contains("fun getEquipmentStats(equipmentId: Long): WorkoutStatsSummary")
        )
        assertTrue(
            "WorkoutRepository.getEquipmentStatsForPeriod must return WorkoutStatsSummary (REQ-UI-511.1)",
            workoutRepoContent.contains("fun getEquipmentStatsForPeriod(equipmentId: Long, startS: Long, endS: Long): WorkoutStatsSummary")
        )
    }

    @Test
    fun testPackageWideUiAndActivities_zeroDatabaseManagerGetInstance() {
        val rootDirs = listOf(
            resolveFile("src/main/java/com/atrainingtracker/trainingtracker/ui"),
            resolveFile("src/main/java/com/atrainingtracker/trainingtracker/activities")
        )
        val directDbInstantiationPattern = Regex("""\b\w*DatabaseManager\s*\.\s*getInstance\s*\(""")
        val violations = mutableListOf<String>()

        for (dir in rootDirs) {
            assertTrue("Directory ${dir.path} must exist", dir.exists())
            dir.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .filterNot { it.name.endsWith("Repository.kt") }
                .forEach { file ->
                    val content = file.readText()
                    val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
                    if (matches.isNotEmpty()) {
                        violations.add("${file.name}: $matches")
                    }
                }
        }

        assertTrue(
            "Package-wide scan across ui/ and activities/ must contain zero DatabaseManager.getInstance references (REQ-UI-510.3), found: $violations",
            violations.isEmpty()
        )
    }

    @Test
    fun testSweepTargetClasses_zeroDatabaseManagerGetInstance() {
        val targetFiles = listOf(
            "src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersViewModel.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/trackingtabs/TrackingTabsViewModel.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileViewModel.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/components/strava/StravaActivitySection.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusDataProvider.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutDataMapper.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapInitialLocationResolver.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/migration/ImportBackupTabsScreen.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt",
            "src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/editworkout/EditWorkoutViewModel.kt"
        )
        val directDbInstantiationPattern = Regex("""\b\w*(DatabaseManager|DbHelper)\s*\.\s*getInstance\s*\(""")

        for (relPath in targetFiles) {
            val file = resolveFile(relPath)
            assertTrue("Target file ${file.path} must exist", file.exists())
            val content = file.readText()
            val matches = directDbInstantiationPattern.findAll(content).map { it.value }.toList()
            assertTrue(
                "Target file ${file.name} must contain zero DatabaseManager/DbHelper.getInstance references (REQ-UI-510.1), found: $matches",
                matches.isEmpty()
            )
        }
    }

    @Test
    fun testDevicesTabbedViewModel_zeroDatabaseManagerReferences() {
        val file = resolveFile("src/main/java/com/atrainingtracker/banalservice/ui/devices/devicetabs/DevicesTabbedViewModel.kt")
        assertTrue("DevicesTabbedViewModel.kt must exist", file.exists())
        val content = file.readText()

        val matches = dbManagerPattern.findAll(content).map { it.value }.toList()
        assertTrue(
            "DevicesTabbedViewModel.kt must contain zero DatabaseManager references (REQ-ARC-009.1), found: $matches",
            matches.isEmpty()
        )
        assertTrue(
            "DevicesTabbedViewModel.kt must route device name resolution through DeviceDataRepository",
            content.contains("deviceDBRepository.getDeviceName(deviceId)")
        )
        assertTrue(
            "DevicesTabbedViewModel.kt must route device type resolution through DeviceDataRepository",
            content.contains("deviceDBRepository.getDeviceType(deviceId)")
        )
    }

    @Test
    fun testSportTypeViewModel_zeroWorkoutSummariesDatabaseManagerReferences() {
        val file = resolveFile("src/main/java/com/atrainingtracker/banalservice/ui/sporttype/SportTypeViewModel.kt")
        assertTrue("SportTypeViewModel.kt must exist", file.exists())
        val content = file.readText()

        assertFalse(
            "SportTypeViewModel.kt must not instantiate WorkoutSummariesDatabaseManager directly (REQ-ARC-009.1)",
            content.contains("WorkoutSummariesDatabaseManager")
        )
        assertTrue(
            "SportTypeViewModel.kt must route sport stats through WorkoutRepository",
            content.contains("workoutRepository.getSportTypeStats(")
        )
        assertTrue(
            "SportTypeViewModel.kt must route period sport stats through WorkoutRepository",
            content.contains("workoutRepository.getSportTypeStatsForPeriod(")
        )
    }
}
