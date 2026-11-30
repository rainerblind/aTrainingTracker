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

import android.Manifest
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.PairingProtocolBottomSheet
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceDialog
import com.atrainingtracker.trainingtracker.database.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import com.atrainingtracker.trainingtracker.ui.equipment.EditEquipmentDialog
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * Multi-Locale Real Compose Rendering & Layout Audit on Android ART (`emulator-5554`) for
 * modal dialogs and bottom sheets missed by top-level drawer sweeps:
 * - Sensor Pairing (`PairingProtocolBottomSheet`)
 * - Edit Device (`EditDeviceDialog`)
 * - Edit Equipment (`EditEquipmentDialog`)
 * - Lap Editing (`LapEditBottomSheet`)
 *
 * Uses authentic OS-level per-app locales (`LocaleManager` on API 33+, `AppCompatDelegate` fallback)
 * so separate Android `Dialog` / `ModalBottomSheet` windows genuinely render German (`de`) and
 * Polish (`pl`) strings (`REQ-TST-005.3`, `TST-TST-005.3`, `ATT-9922`).
 */
// Linked test specs: TST-TST-005, TST-TST-005.3
@RunWith(AndroidJUnit4::class)
class DialogsMultiLocaleComposeAndroidTest {

    private enum class DialogTarget {
        PAIRING_PROTOCOL,
        EDIT_DEVICE,
        EDIT_EQUIPMENT,
        LAP_EDIT
    }

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    fun auditModalDialogsAndBottomSheetsInGermanAndPolish_TST_TST_005_3() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val previousLocales = readApplicationLocales(appContext)
        val devicesMgr = DevicesDatabaseManager.getInstance(appContext)
        val deviceRepo = DeviceDataRepository.getInstance(appContext)
        var seededDeviceId = -1L
        var seededWorkoutId = -1L

        try {
            seededDeviceId = devicesMgr.insertNewBluetoothDeviceIntoDB(
                DeviceType.HRM,
                "AA:BB:CC:99:22:01",
                "ATT-9922 Polar H10",
                "Polar",
                85,
                true
            )
            assertTrue("Seeded BLE HR device ID must be positive", seededDeviceId > 0L)
            runBlocking { deviceRepo.refreshDeviceFromDb(seededDeviceId) }
            assertNotNull(
                "DeviceDataRepository must hydrate seeded device $seededDeviceId",
                deviceRepo.getDeviceSnapshotById(seededDeviceId)
            )

            seededWorkoutId = ComposeLayoutAuditHelper.seedMultiSensorBikeWorkout(
                context = appContext,
                fileBaseName = "att9922_lap_dialog_2026_11_30"
            )
            val workoutData: WorkoutData? = WorkoutRepository.getInstance(appContext)
                .getWorkoutDataDirect(seededWorkoutId)
            assertNotNull("Seeded WorkoutData must load for LapEditBottomSheet", workoutData)

            val sampleEquipment = EquipmentItem(
                id = 992201L,
                name = "ATT-9922 Gravel Bike",
                linkedDeviceIds = listOf(seededDeviceId),
                linkedDeviceNames = "ATT-9922 Polar H10",
                linkedSportTypeIds = listOf(3L),
                linkedSportTypeNames = "Road Bike",
                frameType = 3,
                stravaName = null,
                stravaId = null,
                isRetired = false,
                firstUsed = "2026-01-01",
                lastUsed = "2026-11-30",
                statsData = StatsData(
                    primaryTitle = "ATT-9922 Gravel Bike",
                    secondaryTitle = "2026",
                    totalWorkouts = 12,
                    totalDistanceWithUnits = "420 km",
                    timeWithUnits = "16h 20m",
                    totalAscentWithUnits = "4800 m"
                )
            )
            val sampleSensors = listOf(
                SimpleSensorInfo(id = seededDeviceId, name = "ATT-9922 Polar H10", deviceType = DeviceType.HRM)
            )
            val sampleSports = listOf(
                SimpleSportTypeInfo(id = 3L, name = "Road Bike", bSportType = BSportType.BIKE)
            )

            val expectedCancelByLocale = mapOf("de" to "Abbrechen", "pl" to "Anuluj")

            for (localeTag in listOf("de", "pl")) {
                applyApplicationLocale(appContext, localeTag)
                SystemClock.sleep(300L)

                ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                    var activeTarget by mutableStateOf(DialogTarget.PAIRING_PROTOCOL)

                    scenario.onActivity { activity ->
                        assertEquals(
                            "Host Activity must genuinely load $localeTag locale resources",
                            expectedCancelByLocale[localeTag],
                            activity.getString(R.string.Cancel)
                        )
                        activity.setContent {
                            ATrainingTrackerTheme(setWindowColors = false) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    when (activeTarget) {
                                        DialogTarget.PAIRING_PROTOCOL -> PairingProtocolBottomSheet(
                                            onProtocolSelected = {},
                                            onDismiss = {}
                                        )
                                        DialogTarget.EDIT_DEVICE -> EditDeviceDialog(
                                            deviceId = seededDeviceId,
                                            onDismiss = {}
                                        )
                                        DialogTarget.EDIT_EQUIPMENT -> EditEquipmentDialog(
                                            item = sampleEquipment,
                                            availableSensors = sampleSensors,
                                            availableSportTypes = sampleSports,
                                            onConfirm = {},
                                            onDismiss = {}
                                        )
                                        DialogTarget.LAP_EDIT -> LapEditBottomSheet(
                                            workoutData = workoutData!!,
                                            initialLapNr = 1L,
                                            onDismissRequest = {},
                                            onSaveLap = { _, _, _ -> },
                                            isPlayServiceAvailable = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    for (target in DialogTarget.entries) {
                        composeRule.runOnIdle {
                            activeTarget = target
                        }
                        composeRule.waitUntil(timeoutMillis = 5_000L) {
                            ComposeLayoutAuditHelper.hasVisibleTextNodes(composeRule)
                        }
                        composeRule.waitForIdle()
                        SystemClock.sleep(350L)

                        ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                            composeRule = composeRule,
                            screenLabel = "${target.name}[$localeTag]"
                        )

                        if (localeTag == "de" && (target == DialogTarget.LAP_EDIT || target == DialogTarget.EDIT_DEVICE)) {
                            ComposeLayoutAuditHelper.captureScreenshot(
                                instrumentation,
                                appContext,
                                "att9922_dialog_${target.name.lowercase(Locale.ROOT)}_de.png"
                            )
                        }
                    }
                }
            }
        } finally {
            restoreApplicationLocales(appContext, previousLocales)
            if (seededWorkoutId > 0L) {
                WorkoutDeletionHelper(appContext).deleteWorkout(seededWorkoutId)
            }
            if (seededDeviceId > 0L) {
                devicesMgr.deleteDevice(seededDeviceId)
                runBlocking { deviceRepo.loadAllDevices() }
            }
        }
    }

    private fun readApplicationLocales(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            return lm?.applicationLocales?.toLanguageTags().orEmpty()
        }
        var tags = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        }
        return tags
    }

    private fun applyApplicationLocale(context: Context, languageTag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            lm?.applicationLocales = LocaleList.forLanguageTags(languageTag)
        } else {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languageTag))
            }
        }
    }

    private fun restoreApplicationLocales(context: Context, languageTags: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            lm?.applicationLocales = if (languageTags.isBlank()) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(languageTags)
            }
        } else {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                AppCompatDelegate.setApplicationLocales(
                    if (languageTags.isBlank()) {
                        LocaleListCompat.getEmptyLocaleList()
                    } else {
                        LocaleListCompat.forLanguageTags(languageTags)
                    }
                )
            }
        }
    }
}
