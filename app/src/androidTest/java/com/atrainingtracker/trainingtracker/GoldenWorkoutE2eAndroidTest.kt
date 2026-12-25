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

package com.atrainingtracker.trainingtracker

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModel
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Golden End-to-End Workout Lifecycle instrumented verification on Android ART (`emulator-5554`):
 * Start workout -> record samples -> Pause -> Resume -> record additional samples -> Stop ->
 * verify SQLite persistence (`FINISHED = 1` + sample rows) -> verify workout appears in Workout
 * List and opens cleanly in Workout Detail without crashes or ANRs (`REQ-TST-005.1`, `TST-TST-005.1`, `ATT-9922`).
 */
// Linked test specs: TST-TST-005, TST-TST-005.1
@RunWith(AndroidJUnit4::class)
class GoldenWorkoutE2eAndroidTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @Test
    @Tst("TST-TST-005.1", "TST-PRO-183.1")
    fun goldenE2eWorkoutStartSamplePauseResumeStopListAndDetail_TST_TST_005_1() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        assertNotNull("Target context must be non-null", appContext)

        var workoutId = -1L

        ActivityScenario.launch(MainActivityWithNavigation::class.java).use { scenario ->
            try {
                // 1. Start active workout via production broadcast path
                val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(appContext)
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "TrackerService must enter active tracking with a newly created workout ID (> $maxExistingWorkoutId)",
                    AndroidTestHarness.waitUntil(timeoutMs = 8_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                    }
                )
                workoutId = TrainingApplication.getActiveWorkoutID()
                assertTrue("Expected newly persisted active workout ID > $maxExistingWorkoutId", workoutId > maxExistingWorkoutId)

                // 2. Await genuine 1-Hz TrackerService live sample persistence (fail-closed, zero synthetic fallback)
                val fileBaseName = waitForFileBaseName(appContext, workoutId)
                assertNotNull("Workout summary must persist fileBaseName", fileBaseName)

                val samplesBeforePause = waitForLiveSamples(
                    context = appContext,
                    fileBaseName = fileBaseName!!,
                    minExpectedRows = 1,
                    timeoutMs = 15_000L
                )
                assertTrue(
                    "Live 1-Hz TrackerService recording must persist >= 1 sample before pause " +
                        "(actual=$samplesBeforePause, tracking=${TrainingApplication.isTracking()}, service=${TrackerService.isRunning()})",
                    samplesBeforePause >= 1
                )

                // 3. Pause tracking and verify PAUSED state holds cleanly
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_PAUSE_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must transition to TrackingMode.PAUSED",
                    AndroidTestHarness.waitUntil(timeoutMs = 4_000L) {
                        TrainingApplication.getTrackingMode() == TrackingMode.PAUSED &&
                            TrainingApplication.isPaused()
                    }
                )
                instrumentation.waitForIdleSync()
                assertEquals(
                    "Tracking must remain PAUSED until resumed",
                    TrackingMode.PAUSED,
                    TrainingApplication.getTrackingMode()
                )

                // 4. Resume tracking from paused and await additional live 1-Hz sample(s)
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_RESUME_FROM_PAUSED).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must resume to TrackingMode.TRACKING",
                    AndroidTestHarness.waitUntil(timeoutMs = 4_000L) {
                        TrainingApplication.getTrackingMode() == TrackingMode.TRACKING &&
                            !TrainingApplication.isPaused()
                    }
                )
                val samplesAfterResume = waitForLiveSamples(
                    context = appContext,
                    fileBaseName = fileBaseName,
                    minExpectedRows = samplesBeforePause + 1,
                    timeoutMs = 15_000L
                )
                assertTrue(
                    "Resumed live 1-Hz TrackerService recording must persist additional samples " +
                        "(before=$samplesBeforePause, after=$samplesAfterResume, tracking=${TrainingApplication.isTracking()}, service=${TrackerService.isRunning()})",
                    samplesAfterResume > samplesBeforePause
                )

                // 5. Stop tracking and await full finalization + post-processing drain
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking and post-processing must finalize cleanly after stop",
                    AndroidTestHarness.waitUntil(timeoutMs = 10_000L) {
                        !TrainingApplication.isTracking() &&
                            !TrackerService.isRunning() &&
                            !WorkoutPostProcessingCoordinator.hasActiveWork()
                    }
                )

                // 6. Verify persisted SQLite workout summary (`FINISHED = 1`) and sample rows
                assertTrue(
                    "Persisted workout summary must be marked FINISHED = 1",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) { isWorkoutFinishedInDb(appContext, workoutId) }
                )
                val finalSampleCount = countWorkoutSamples(appContext, fileBaseName)
                assertTrue(
                    "Final persisted sample count must be >= 2 (actual=$finalSampleCount)",
                    finalSampleCount >= 2
                )
                val persistedWorkout = WorkoutRepository.getInstance(appContext).getWorkoutDataDirect(workoutId)
                assertNotNull("WorkoutRepository must load finalized workout $workoutId", persistedWorkout)
                assertTrue("Loaded WorkoutData must have finished=true", persistedWorkout!!.finished)

                // 7. Navigate to Workout List and verify the persisted workout appears in ViewModel state
                scenario.onActivity { activity ->
                    assertFalse("Activity must be alive before navigating to Workout List", activity.isFinishing)
                    activity.navigateToDrawerItem(R.id.drawer_workouts)
                }
                instrumentation.waitForIdleSync()

                var foundInWorkoutList = false
                assertTrue(
                    "WorkoutSummariesViewModel must list persisted workout $workoutId",
                    AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                        scenario.onActivity { activity ->
                            val vm = ViewModelProvider(activity)[WorkoutSummariesViewModel::class.java]
                            foundInWorkoutList = vm.workouts.value.any { it.id == workoutId }
                        }
                        foundInWorkoutList
                    }
                )

                // 8. Open Workout Detail directly via NavRoutes and verify crash/ANR-free rendering
                scenario.onActivity { activity ->
                    val nav = activity.navController
                    assertNotNull("NavController must be ready", nav)
                    nav!!.navigate(NavRoutes.workouts(workoutId = workoutId))
                }
                instrumentation.waitForIdleSync()
                assertTrue(
                    "NavController must reach Workout Detail destination",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
                        var onWorkoutsRoute = false
                        scenario.onActivity { activity ->
                            val route = activity.navController?.currentBackStackEntry?.destination?.route ?: ""
                            onWorkoutsRoute = route.startsWith(NavRoutes.WORKOUTS)
                        }
                        onWorkoutsRoute
                    }
                )

                scenario.onActivity { activity ->
                    assertFalse("Activity must stay alive on Workout Detail", activity.isFinishing)
                    assertFalse("Activity must not be destroyed on Workout Detail", activity.isDestroyed)
                    val backStack = activity.navController?.currentBackStackEntry
                    assertNotNull("Active back stack entry must exist on Workout Detail", backStack)
                    val route = backStack!!.destination.route ?: ""
                    assertTrue(
                        "Current route must target Workouts/Detail, actual=$route",
                        route.startsWith(NavRoutes.WORKOUTS)
                    )
                    assertEquals(
                        "Workout Detail route argument must match persisted workoutId",
                        workoutId,
                        backStack.arguments?.getLong(NavRoutes.ARG_WORKOUT_ID)
                    )
                }
            } finally {
                AndroidTestHarness.stopTrackingAndDeleteWorkout(appContext, workoutId)
            }
        }
    }

    private fun waitForFileBaseName(context: Context, workoutId: Long): String? {
        var baseName: String? = null
        AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
            baseName = queryFileBaseName(context, workoutId)
            !baseName.isNullOrBlank()
        }
        return baseName
    }

    private fun queryFileBaseName(context: Context, workoutId: Long): String? {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FILE_BASE_NAME),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun isWorkoutFinishedInDb(context: Context, workoutId: Long): Boolean {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FINISHED),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    private fun waitForLiveSamples(
        context: Context,
        fileBaseName: String,
        minExpectedRows: Int,
        timeoutMs: Long
    ): Int {
        AndroidTestHarness.waitUntil(timeoutMs = timeoutMs, pollMs = 200L) {
            countWorkoutSamples(context, fileBaseName) >= minExpectedRows
        }
        return countWorkoutSamples(context, fileBaseName)
    }

    private fun queryTableColumns(db: android.database.sqlite.SQLiteDatabase, table: String): Set<String> {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) {
                    cols.add(cursor.getString(nameIdx))
                }
            }
        }
        return cols
    }

    private fun countWorkoutSamples(context: Context, fileBaseName: String): Int {
        val db = WorkoutSamplesDatabaseManager.getInstance(context).database
        val table = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        if (queryTableColumns(db, table).isEmpty()) return 0
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }
}
