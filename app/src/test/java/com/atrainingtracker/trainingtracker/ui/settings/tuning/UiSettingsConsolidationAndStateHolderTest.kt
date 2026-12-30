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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.app.Application
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaAuthRepository
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSyncWorker
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.StravaRoutesSyncWorker
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.segments.StravaSegmentsSyncWorker
import com.atrainingtracker.trainingtracker.settings.PoolLengthUnit
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.settings.search.SearchSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.strava.StravaSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.trackingtabs.CopyTrackingTabContent
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PoolLengthPreset
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI, state-holder, and excision tests for Slice 1 `ui/settings/`
 * consolidation (`REQ-SET-159.1`–`.4`, `REQ-RAD-007.1`, `TST-SET-159.1`–`.4`, `ATT-10256`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class UiSettingsConsolidationAndStateHolderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            PreferenceManager.getDefaultSharedPreferences(context)
        )
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    @After
    fun tearDown() {
        unmockkAll()
        SegmentsRepository.resetForTesting(null)
        RoutesRepository.resetForTesting(null)
        AuthCredentialsStore.clearStravaCredentials(context)
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Test
    @Tst("TST-SET-159.1")
    fun searchSettingsDialog_delegatesToSensorSearchPreferencesAndSection_roundTripSave_tstSet159_1() {
        var dismissed = false
        composeRule.setContent {
            ATrainingTrackerTheme {
                SearchSettingsDialog(onDismiss = { dismissed = true })
            }
        }

        // ANT+ adapter warning toggle is omitted in SearchSettingsDialog (lives in AdvancedTuningScreen)
        composeRule.onNodeWithText(context.getString(R.string.tuning_show_ant_missing_adapter_warnings_title))
            .assertDoesNotExist()

        // Toggle "Start search when tracking starts" and choose 30s periodic re-search period
        composeRule.onNodeWithText(context.getString(R.string.prefsStartSearchWhenTrackingStartsTitle))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("periodic_research_period_30")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitForIdle()

        assertTrue(dismissed)
        val loaded = SensorSearchPreferences.load(context)
        assertTrue("startSearchWhenTrackingStarts must persist via SensorSearchPreferences", loaded.startSearchWhenTrackingStarts)
        assertEquals(30, loaded.periodicResearchFinalPeriodSec)
    }

    @Test
    @Tst("TST-SET-159.1")
    fun stravaSettingsDialog_omitsDuplicateRadarSummaryToggleAndPreservesPreference_tstSet159_1() {
        AuthCredentialsStore.setStravaAccessToken(context, "test_access_token")
        TrainingApplication.setUploadStravaRadarSummary(true)

        val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
        every { mockSegmentsRepo.isSyncing } returns MutableStateFlow(false)
        SegmentsRepository.resetForTesting(mockSegmentsRepo)

        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        every { mockRoutesRepo.isSyncing } returns MutableStateFlow(false)
        RoutesRepository.resetForTesting(mockRoutesRepo)

        mockkObject(StravaSegmentsSyncWorker)
        every { StravaSegmentsSyncWorker.schedule(any()) } returns Unit
        mockkObject(StravaRoutesSyncWorker)
        every { StravaRoutesSyncWorker.schedule(any()) } returns Unit
        mockkObject(StravaEquipmentSyncWorker)
        every { StravaEquipmentSyncWorker.schedule(any()) } returns Unit
        StravaAuthRepository.getInstance().resetState()

        var dismissed = false
        composeRule.setContent {
            ATrainingTrackerTheme {
                StravaSettingsDialog(onDismiss = { dismissed = true })
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.selectiveUpload))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.radar_strava_summary_title))
            .assertDoesNotExist()

        composeRule.onNodeWithText(context.getString(R.string.save))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertTrue(dismissed)
        assertTrue(
            "Saving StravaSettingsDialog must not clobber uploadStravaRadarSummary governed by RadarSettingsSection",
            TrainingApplication.uploadStravaRadarSummary()
        )
    }

    @Test
    @Tst("TST-SET-159.2")
    fun deadIslandComposablesRemoved_andCopyTrackingTabContentRendersWithoutUnusedParam_tstSet159_2() {
        val formControlsMethods = Class.forName(
            "com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningFormControlsKt"
        ).declaredMethods.map { it.name }
        assertFalse(
            "TuningResetDefaultsButton must be removed (§1.12)",
            formControlsMethods.any { it.startsWith("TuningResetDefaultsButton") }
        )

        val masksMethods = Class.forName(
            "com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSectionKt"
        ).declaredMethods.map { it.name }
        assertFalse(
            "WorkoutAftermathMatrixSection must be removed (§1.12)",
            masksMethods.any { it.startsWith("WorkoutAftermathMatrixSection") }
        )

        val garageMethods = Class.forName(
            "com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialogKt"
        ).declaredMethods.map { it.name }
        assertFalse(
            "GarageDetectorDialog must be removed (§1.12)",
            garageMethods.any { it.startsWith("GarageDetectorDialog") }
        )

        val copyTabMethod = Class.forName(
            "com.atrainingtracker.trainingtracker.ui.settings.trackingtabs.CopyTrackingTabDialogKt"
        ).declaredMethods.first { it.name == "CopyTrackingTabContent" }
        assertFalse(
            "CopyTrackingTabContent must not carry unused ActivityType parameter",
            copyTabMethod.parameterTypes.any { it == ActivityType::class.java }
        )

        var confirmed: List<ActivityType>? = null
        composeRule.setContent {
            ATrainingTrackerTheme {
                CopyTrackingTabContent(
                    onConfirm = { confirmed = it },
                    onDismiss = {}
                )
            }
        }

        val copyActionText = context.getString(R.string.copy_tab_action)
        composeRule.onNodeWithText(copyActionText).assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(ActivityType.RUN_SPEED_AND_CADENCE.titleId))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText(copyActionText).assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(ActivityType.RUN_SPEED_AND_CADENCE), confirmed)
    }

    @Test
    @Tst("TST-SET-159.3")
    fun advancedTuningStateHolder_hydrationGateAtomicSaveAndConfirmedReset_tstSet159_3() = runBlocking {
        val holder = AdvancedTuningStateHolder()
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true)

        assertFalse("canSave must be false prior to full hydration", holder.canSave)
        val blockedSave = holder.save(
            appContext = context,
            tuningDataStore = mockTuningStore,
            preferenceManager = mockPrefMgr,
            ioDispatcher = Dispatchers.Unconfined,
            swimActivator = {},
            sensorSearchSaver = { _, _ -> },
            stravaRadarSummarySaver = {}
        )
        assertFalse("Frame-0 unhydrated save must return false", blockedSave)
        coVerify(exactly = 0) { mockTuningStore.saveTuningConfig(any()) }

        // Hydrate all 6 sources
        holder.hydrateConfig(
            TuningConfig(
                gpsAccuracyThresholdMeters = 65f,
                autoPauseBikeEnabled = true,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )
        holder.hydrateWorkoutCardPrefs(WorkoutCardSectionPreferences(showHrv = true))
        holder.hydrateWorkoutDetailPrefs(WorkoutDetailPreferences())
        holder.hydrateWorkoutSectionsOrder(WorkoutSectionType.DEFAULT_ORDER)
        holder.hydrateWorkoutDetailTabs(WorkoutDetailTabConfig.DEFAULT_TABS)
        holder.hydrateIoPrefs(
            appContext = context,
            ioDispatcher = Dispatchers.Unconfined,
            swimActivatedLoader = { false },
            sensorSearchLoader = { SensorSearchPreferences(numberOfSearchTries = 4) },
            stravaRadarSummaryLoader = { true }
        )

        assertTrue("canSave must become true once all 6 sources hydrate", holder.canSave)
        assertEquals(4, holder.sensorSearchPrefs.numberOfSearchTries)
        assertTrue(holder.stagedStravaRadarSummary)

        // Mutate staged fields
        holder.updateConfig { it.copy(radarOverlayMode = RadarOverlayMode.SMART_OVERLAY) }
        holder.selectPoolLengthPreset(PoolLengthPreset.YD_25)
        assertEquals(PoolLengthUnit.YARDS, holder.draftConfig.defaultPoolLengthUnit)
        holder.isSwimActivated = true
        holder.stagedStravaRadarSummary = false

        var swimActivatedCount = 0
        var savedSearch: SensorSearchPreferences? = null
        var savedStravaRadar: Boolean? = null

        val didSave = holder.save(
            appContext = context,
            tuningDataStore = mockTuningStore,
            preferenceManager = mockPrefMgr,
            ioDispatcher = Dispatchers.Unconfined,
            swimActivator = { swimActivatedCount++ },
            sensorSearchSaver = { _, p -> savedSearch = p },
            stravaRadarSummarySaver = { savedStravaRadar = it }
        )

        assertTrue(didSave)
        assertEquals(1, swimActivatedCount)
        assertTrue(holder.persistedSwimActivated)
        assertEquals(4, savedSearch?.numberOfSearchTries)
        assertEquals(false, savedStravaRadar)

        val savedSlot = slot<TuningConfig>()
        coVerify(exactly = 1) { mockTuningStore.saveTuningConfig(capture(savedSlot)) }
        assertEquals(65f, savedSlot.captured.gpsAccuracyThresholdMeters, 0.01f)
        assertTrue(savedSlot.captured.autoPauseBikeEnabled)
        assertEquals(RadarLightMode.DAY_FLASH, savedSlot.captured.radarLightDefaultMode)
        assertEquals(RadarOverlayMode.SMART_OVERLAY, savedSlot.captured.radarOverlayMode)

        // Reset restores defaults while preserving already-persisted swim activation
        var searchResetCalled = false
        val didReset = holder.resetToDefaults(
            appContext = context,
            tuningDataStore = mockTuningStore,
            preferenceManager = mockPrefMgr,
            ioDispatcher = Dispatchers.Unconfined,
            sensorSearchResetter = { searchResetCalled = true },
            stravaRadarSummarySaver = { savedStravaRadar = it }
        )
        assertTrue(didReset)
        assertTrue(searchResetCalled)
        assertTrue("Already persisted swim activation must remain true after reset", holder.isSwimActivated)
        assertEquals(TuningConfig(), holder.draftConfig)
        assertEquals(SensorSearchPreferences(), holder.sensorSearchPrefs)
        assertEquals(false, savedStravaRadar)
    }
}
