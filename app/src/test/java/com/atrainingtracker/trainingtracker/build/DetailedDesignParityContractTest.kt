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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract test enforcing ASPICE SWE.3 living detailed-design completeness,
 * JVM-reflection code-to-documentation parity (zero production source-text reading),
 * SWE.2 cross-referencing, and Stage 3 governance
 * (REQ-PRO-114, TST-PRO-114, REQ-PRO-129.2, TST-PRO-129.2, ATT-8159, ATT-8203).
 */
// Linked test specs: TST-PRO-114, TST-PRO-129
class DetailedDesignParityContractTest {

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath from working directory: ${File(".").absolutePath}")
    }

    private fun loadProductionClass(fqcn: String): Class<*> {
        return try {
            Class.forName(fqcn, false, javaClass.classLoader)
        } catch (e: ClassNotFoundException) {
            throw AssertionError("Required production class '$fqcn' must exist on classpath", e)
        }
    }

    private fun enumConstantNames(fqcn: String): List<String> {
        val enumClass = loadProductionClass(fqcn)
        val constants = enumClass.enumConstants
            ?: throw AssertionError("Class '$fqcn' must be an enum")
        return constants.map { (it as Enum<*>).name }
    }

    private fun collectDeclaredMembers(vararg fqcns: String): Set<String> {
        val members = mutableSetOf<String>()
        for (fqcn in fqcns) {
            val clazz = loadProductionClass(fqcn)
            members.add(clazz.simpleName)
            clazz.declaredFields.forEach { members.add(it.name) }
            clazz.declaredMethods.forEach {
                members.add(it.name)
                val demangled = it.name.substringBefore('$').substringBefore('-')
                members.add(demangled)
            }
            clazz.declaredClasses.forEach { members.add(it.simpleName) }
        }
        return members
    }

    /**
     * TST-PRO-114.1 / TST-PRO-129.2: Verifies structural completeness and valid Mermaid state diagrams
     * across all four living detailed-design documents.
     */
    @Test
    fun testDetailedDesignDocs_structuralAndMermaidCompleteness() {
        val docPaths = listOf(
            "docs/architecture/detailed_design/tracker_service.md",
            "docs/architecture/detailed_design/banal_service.md",
            "docs/architecture/detailed_design/my_btle_device.md",
            "docs/architecture/detailed_design/fusion_ekf.md",
            "docs/architecture/detailed_design/persistence_managers.md",
            "docs/architecture/detailed_design/workout_repository.md"
        )
        val requiredSections = listOf(
            "stateDiagram-v2",
            "Events, Guards & Transitions",
            "Interfaces",
            "Threading",
            "Error Handling",
            "Resource Constraints",
            "Verification"
        )

        for (path in docPaths) {
            val file = findRepoRootFile(path)
            assertTrue("$path must exist (REQ-PRO-114.1)", file.exists() && file.isFile)
            val content = file.readText()
            assertTrue("$path must be substantial", content.length > 1500)

            for (section in requiredSections) {
                assertTrue("$path must contain '$section' (TST-PRO-114.1)", content.contains(section))
            }

            val mermaidBlocks = Regex("""```mermaid\s+stateDiagram-v2([\s\S]*?)```""").findAll(content).toList()
            assertTrue("$path must contain at least one stateDiagram-v2 block", mermaidBlocks.isNotEmpty())
            for (block in mermaidBlocks) {
                val body = block.groupValues[1]
                assertTrue("$path stateDiagram-v2 must define transitions (-->)", body.contains("-->"))
                val hasHtmlTag = Regex("""</?[a-zA-Z]+>""").containsMatchIn(body)
                assertFalse("$path stateDiagram-v2 must not contain HTML tags", hasHtmlTag)
            }
        }
    }

    /**
     * TST-PRO-114.2: Verifies 100% code-to-documentation parity via JVM reflection
     * for all states, enums, lifecycle/concurrency fields, methods, and cited test classes.
     */
    @Test
    fun testDetailedDesignDocs_codeParityAcrossStatesSymbolsAndTests() {
        val trackerDesign = findRepoRootFile("docs/architecture/detailed_design/tracker_service.md").readText()
        val banalDesign = findRepoRootFile("docs/architecture/detailed_design/banal_service.md").readText()
        val btleDesign = findRepoRootFile("docs/architecture/detailed_design/my_btle_device.md").readText()
        val fusionDesign = findRepoRootFile("docs/architecture/detailed_design/fusion_ekf.md").readText()
        val persistDesign = findRepoRootFile("docs/architecture/detailed_design/persistence_managers.md").readText()
        val workoutDesign = findRepoRootFile("docs/architecture/detailed_design/workout_repository.md").readText()

        assertEnumStatesDocumented(trackerDesign, banalDesign, btleDesign, fusionDesign)
        assertTrackerSymbols(trackerDesign)
        assertBanalSymbols(banalDesign)
        assertBtleSymbols(btleDesign)
        assertWorkoutSymbols(workoutDesign)
        assertFusionSymbols(fusionDesign)
        assertPersistenceSymbols(persistDesign)
        assertCitedTestsExist(
            listOf(trackerDesign, banalDesign, btleDesign, fusionDesign, persistDesign, workoutDesign)
        )
    }

    private fun assertEnumStatesDocumented(
        trackerDesign: String,
        banalDesign: String,
        btleDesign: String,
        fusionDesign: String
    ) {
        for (mode in enumConstantNames("com.atrainingtracker.trainingtracker.TrackingMode")) {
            assertTrue("tracker_service.md must document TrackingMode.$mode", trackerDesign.contains(mode))
        }
        for (apState in enumConstantNames("com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseState")) {
            assertTrue("tracker_service.md must document AutoPauseState.$apState", trackerDesign.contains(apState))
        }
        for (startType in enumConstantNames("com.atrainingtracker.trainingtracker.tracker.TrackerService\$StartType")) {
            assertTrue("tracker_service.md must document StartType.$startType", trackerDesign.contains(startType))
        }
        val btleStateFqcn = "com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice\$State"
        for (btleState in enumConstantNames(btleStateFqcn)) {
            assertTrue("my_btle_device.md must document MyBTLEDevice.State.$btleState", btleDesign.contains(btleState))
        }
        for (carriageMode in enumConstantNames("com.atrainingtracker.banalservice.odometry.PhoneCarriageMode")) {
            assertTrue(
                "fusion_ekf.md must document PhoneCarriageMode.$carriageMode",
                fusionDesign.contains(carriageMode)
            )
        }
        for (sportHint in enumConstantNames("com.atrainingtracker.banalservice.odometry.SportContextHint")) {
            assertTrue("fusion_ekf.md must document SportContextHint.$sportHint", fusionDesign.contains(sportHint))
        }

        // Honest negative guard: BANALService declares no SearchingState enum in production bytecode
        val banalClass = loadProductionClass("com.atrainingtracker.banalservice.BANALService")
        assertFalse(
            "BANALService must not be falsely modeled as declaring SearchingState enum",
            banalClass.declaredClasses.any { it.simpleName == "SearchingState" }
        )
        assertTrue(
            "banal_service.md must explicitly clarify absence of SearchingState enum",
            banalDesign.contains("**no** standalone `SearchingState` enum")
        )
    }

    private fun assertTrackerSymbols(trackerDesign: String) {
        val trackerMembers = collectDeclaredMembers(
            "com.atrainingtracker.trainingtracker.tracker.TrackerService"
        )
        val trackerSymbols = listOf(
            "mIsStopping", "mTrackingInterrupted", "mIsRehydrating", "mSearching", "mBanalBound",
            "mReceiversRegistered", "mSessionGeneration", "mTableInitializationFuture", "mFinalizationFuture",
            "mScheduler", "mDbExecutor", "mRrFlushExecutor", "mLiveRrQueue", "mAutoPauseManager",
            "mDiagnosticCollector", "RR_FLUSH_BATCH_THRESHOLD", "onStartCommand", "handleActionStop",
            "sampleAndWriteToDb", "endWorkout", "recreateValuesWhenResuming", "applyResumedState",
            "rehydrateLiveSession", "handleTrackingAborted", "performStartForeground", "performStopSelf",
            "runOnMainThread"
        )
        assertSymbolsInDesignAndMembers("tracker_service.md", trackerDesign, trackerSymbols, trackerMembers)
    }

    private fun assertBanalSymbols(banalDesign: String) {
        val banalMembers = collectDeclaredMembers(
            "com.atrainingtracker.banalservice.BANALService",
            "com.atrainingtracker.banalservice.devices.DeviceManager",
            "com.atrainingtracker.banalservice.devices.MyDevice",
            "com.atrainingtracker.banalservice.devices.MyRemoteDevice",
            "com.atrainingtracker.banalservice.devices.ant_plus.MyANTDevice",
            "com.atrainingtracker.banalservice.sensor.ProxySensor",
            "com.atrainingtracker.banalservice.filters.FilterManager"
        )
        val banalSymbols = listOf(
            "cServiceContext", "cSensorManager", "cDeviceManager", "cFilterManager",
            "mIsIndoorMode", "mHaveUserSelectedSportType", "mUserSelectedSportTypeId", "mActivityTypeMax",
            "BANALServiceComm", "isSearching", "getBestSensorData", "getAvailableSensorTypeSet",
            "setUserSelectedSportTypeId", "updateIndoorModeForSportType", "newLap",
            "cMyRemoteDeviceCurrentlySearchingFor", "mSearchQueue", "mMyRemoteDeviceTries",
            "mAntAsyncSearchEngine", "mBTSearchForNewDevicesEngine",
            "startSearchForPairedDevices", "searchForNextRemoteDevice", "isSearchingForARemoteDevice",
            "startSearchForNewRemoteDevices", "stopSearchForNewRemoteDevices",
            "mSearching", "notifyStartSearching", "notifyStopSearching",
            "mSourceSensor", "mSourceLock", "MAX_LISTENER_ATTACH_RETRIES", "getSourceSensor",
            "getBestSensor", "setSourceSensor", "isAccumulatorBacked",
            "myFilterMap", "mMapFilter2Sensor", "mAccumulatorFilters", "createFilter",
            "resolveSensor", "resetAllFilters",
            "mAntDeviceNumber", "pccReleaseHandle", "requestAccess", "releaseAccess", "onDeviceStateChangeHandler"
        )
        assertSymbolsInDesignAndMembers("banal_service.md", banalDesign, banalSymbols, banalMembers)
    }

    private fun assertBtleSymbols(btleDesign: String) {
        val btleMembers = collectDeclaredMembers(
            "com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice"
        )
        val btleSymbols = listOf(
            "mState", "mGattLock", "mBluetoothGatt", "mIsShutDown", "mIsGattPaused", "mIsScanning",
            "mHasConnectedInSession", "mGattOperationPending", "mGattQueue", "mReadCharacteristicQueue",
            "mGattCallback", "mScanCallback", "mSearchTimeoutRunnable", "mReconnectRunnable",
            "mBatteryReadRunnable", "mGattTimeoutRunnable", "GATT_OP_TIMEOUT_MS", "MAX_SCANS_IN_WINDOW",
            "SCAN_QUOTA_WINDOW_MS", "WriteDescriptorOp", "ReadCharacteristicOp",
            "WriteCharacteristicOp", "RequestMtuOp", "startSearching", "startScanAssistance",
            "stopScanAssistance", "triggerGattConnect", "readNextCharacteristic", "configureServices",
            "disconnectFromGatt", "pauseGattOperations", "resumeGattOperations",
            "obtainSnapshotCharacteristic", "isRandomStaticAddress", "isMidSessionOrWorkoutActive"
        )
        assertSymbolsInDesignAndMembers("my_btle_device.md", btleDesign, btleSymbols, btleMembers)
    }

    private fun assertWorkoutSymbols(workoutDesign: String) {
        val workoutMembers = collectDeclaredMembers(
            "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository",
            "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository\$Companion"
        )
        val workoutSymbols = listOf(
            "INSTANCE", "getInstance", "resetForTesting", "discoverNamedSourceColumns",
            "discoverMultiSourceOverlayColumns", "parseTimestampOffset", "quoteSqlIdentifier",
            "getSamplesTableName", "job", "_allWorkouts", "allWorkouts", "getWorkoutById",
            "getWorkoutDataDirect", "initialWorkoutLoaded", "deletionProgress", "saveFinishedEvent",
            "activeReloadWorkoutIds", "dirtyReloadWorkoutIds", "isListLoading", "deletedDuringLoadIds",
            "loadAllWorkouts", "refreshWorkout", "cropWorkout", "deleteWorkout", "deleteWorkoutCascade",
            "recordLiveSample", "handleMissingColumns", "getResumedWorkoutState",
            "markWorkoutFinishedBlocking", "getLaps"
        )
        assertSymbolsInDesignAndMembers("workout_repository.md", workoutDesign, workoutSymbols, workoutMembers)
    }

    private fun assertFusionSymbols(fusionDesign: String) {
        val fusionMembers = collectDeclaredMembers(
            "com.atrainingtracker.banalservice.devices.AttFusedDevice",
            "com.atrainingtracker.banalservice.devices.AttFusedHorizontalController",
            "com.atrainingtracker.banalservice.devices.AttFusedVerticalController",
            "com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier",
            "com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf",
            "com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf\$Companion",
            "com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf",
            "com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf\$Companion",
            "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother",
            "com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother"
        )
        val fusionSymbols = listOf(
            "UnicycleOdometryEkf", "KinematicAltitudeSlopeEkf", "PhoneCarriageClassifier",
            "ExtendedRtsOdometrySmoother", "ExtendedRtsAltitudeSlopeSmoother",
            "MAX_SNAPSHOTS", "MAX_GNSS_ACCURACY_METERS", "MIN_DOPPLER_SPEED_MPS",
            "BARO_AGGREGATION_WINDOW_MS", "STARTUP_REFERENCE_GRACE_MS", "DEM_STALENESS_THRESHOLD_MS",
            "STANDSTILL_SLOPE_CLEAR_DELAY_MS", "is3StateMode", "isInitialized", "hasReferenceAnchor",
            "reanchorOnResume", "updateBarometer", "updateReferenceAltitude", "updateGnssPosition",
            "updateDopplerHeading", "handlePressureMeasurement", "calculateMetrics",
            "ingestAccelerometer", "ingestGyro", "ingestRotationVector", "ingestGnssSpeed"
        )
        assertSymbolsInDesignAndMembers("fusion_ekf.md", fusionDesign, fusionSymbols, fusionMembers)
    }

    private fun assertPersistenceSymbols(persistDesign: String) {
        val persistMembers = collectDeclaredMembers(
            "com.atrainingtracker.database.BaseDatabaseManager",
            "com.atrainingtracker.trainingtracker.migration.DatabaseConnectionManager",
            "com.atrainingtracker.database.SqliteSchemaUtils",
            "com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry",
            "com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager\$WorkoutSummariesDbHelper",
            "com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager\$WorkoutSamplesDbHelper",
            "com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager",
            "com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager\$Companion",
            "com.atrainingtracker.banalservice.database.DevicesDatabaseManager",
            "com.atrainingtracker.banalservice.database.DevicesDatabaseManager\$DevicesDbHelper"
        )
        val persistSymbols = listOf(
            "BaseDatabaseManager", "getDatabase", "closeDatabase", "isDatabaseOpen",
            "DatabaseConnectionManager", "quiesceAllDatabases", "checkpointWithRetry",
            "SqliteSchemaUtils", "DatabaseSchemaRegistry", "getMaxSupportedVersion",
            "WorkoutSummariesDatabaseManager", "WorkoutSummariesDbHelper", "updateWorkoutData",
            "WorkoutSamplesDatabaseManager", "WorkoutSamplesDbHelper", "createNewTable",
            "getTableName", "makeColumns", "patchMissingHeartRateSamples",
            "WorkoutClusterDatabaseManager", "mapCursorToCluster", "fromCursorBatchKeys",
            "DevicesDatabaseManager", "DevicesDbHelper", "getAllDevicesForCache"
        )
        assertSymbolsInDesignAndMembers("persistence_managers.md", persistDesign, persistSymbols, persistMembers)
    }

    private fun assertCitedTestsExist(designDocs: List<String>) {
        val testSrcDir = findRepoRootFile("app/src/test")
        val testClassNames = testSrcDir.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .map { it.nameWithoutExtension }
            .toSet()

        val allDesignText = designDocs.joinToString("\n")
        val citedTests = Regex("""`([A-Za-z0-9_]+Test)`""")
            .findAll(allDesignText)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue("Detailed design docs must cite unit/characterisation tests", citedTests.size >= 20)
        for (testClass in citedTests) {
            assertTrue(
                "Cited test class '$testClass' must exist under app/src/test",
                testClassNames.contains(testClass)
            )
        }
    }

    private fun assertSymbolsInDesignAndMembers(
        docName: String,
        designText: String,
        symbols: List<String>,
        declaredMembers: Set<String>
    ) {
        for (symbol in symbols) {
            assertTrue("$docName must document symbol '$symbol'", designText.contains(symbol))
            assertTrue("Compiled bytecode for $docName must declare symbol '$symbol'", declaredMembers.contains(symbol))
        }
    }

    /**
     * TST-PRO-114.3: Verifies SWE.2 cross-reference in docs/architecture.md
     * and continuous SWE.3 maintenance rule in .agents/skills/stage3-impl-plan/SKILL.md.
     */
    @Test
    fun testSwe2CrossReferenceAndStage3GovernanceRule() {
        val archText = findRepoRootFile("docs/architecture.md").readText()
        val requiredArchitectureLinks = listOf(
            "docs/architecture/detailed_design/",
            "detailed_design/tracker_service.md",
            "detailed_design/banal_service.md",
            "detailed_design/my_btle_device.md",
            "detailed_design/fusion_ekf.md",
            "detailed_design/persistence_managers.md",
            "detailed_design/workout_repository.md",
            "DetailedDesignParityContractTest"
        )
        for (token in requiredArchitectureLinks) {
            assertTrue("docs/architecture.md must reference $token", archText.contains(token))
        }

        val stage3Skill = findRepoRootFile(".agents/skills/stage3-impl-plan/SKILL.md").readText()
        assertTrue("Stage 3 skill must reference REQ-PRO-114", stage3Skill.contains("REQ-PRO-114"))
        assertTrue(
            "Stage 3 skill must mandate updating docs/architecture/detailed_design/",
            stage3Skill.contains("docs/architecture/detailed_design/")
        )
        val requiredComponents = listOf(
            "TrackerService",
            "BANALService",
            "MyBTLEDevice",
            "fusion_ekf.md",
            "persistence_managers.md"
        )
        for (component in requiredComponents) {
            assertTrue("Stage 3 skill must cover $component", stage3Skill.contains(component))
        }
        assertTrue(
            "Stage 3 skill must require deterministic LoC budget enforcement via tooling",
            stage3Skill.contains("auto_gate.py") && stage3Skill.contains("ArchitectureConformanceContractTest")
        )
    }
}
