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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI, draft/merge logic, SQLite in-place update, and multi-locale
 * `360.dp @ 1.3x` stress-layout test suite for `ATT-10005` (`REQ-HRV-040`, `REQ-HRV-041`,
 * `TST-HRV-040`, `TST-HRV-041`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MorningHrvHistoryEditDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        HrvReadinessRepository.resetForTesting(null)
        HrvReadinessDatabaseManager.resetForTesting(null)
    }

    private fun sampleMeasuredEntry(
        id: Long = 1L,
        dateIso: String = "2026-12-03",
        timestampMs: Long = 1_764_745_200_000L,
        sleepDurationMin: Int? = 450,
        sleepBedtimeMin: Int? = 1380,
        sleepWakeMin: Int? = 390,
        sleepQuality1To5: Int? = 4,
        morningEnergy1To5: Int? = 4,
        muscleSoreness1To5: Int? = 2,
        contextTags: String? = "Rest"
    ): HrvReadinessEntry = HrvReadinessEntry(
        id = id,
        timestampMs = timestampMs,
        dateIso = dateIso,
        timezoneId = "Europe/Berlin",
        restingHrBpm = 50,
        rmssdMs = 66.5,
        lnRmssd = 4.20,
        hrvScore100 = 84.0,
        sdnnMs = 74.2,
        artifactRatePct = 1.1,
        durationSec = 60,
        posture = HrvPosture.SUPINE,
        isPrimaryForDay = true,
        notes = "morning note",
        sleepDurationMin = sleepDurationMin,
        sleepQuality1To5 = sleepQuality1To5,
        morningEnergy1To5 = morningEnergy1To5,
        muscleSoreness1To5 = muscleSoreness1To5,
        contextTags = contextTags,
        sensorModality = HrvSensorModality.ECG,
        sleepBedtimeMin = sleepBedtimeMin,
        sleepWakeMin = sleepWakeMin
    )

    @Test
    fun draftFromHrvOnlyEntry_seedsSensibleDefaultsPerSleepInputMode_TST_HRV_040() {
        val hrvOnly = sampleMeasuredEntry(
            sleepDurationMin = null,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            sleepQuality1To5 = null,
            morningEnergy1To5 = null,
            muscleSoreness1To5 = null,
            contextTags = null
        )

        val bedtimeCfg = MorningCheckEditConfig(
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            defaultSleepBedtimeMin = 1350, // 22:30
            defaultSleepWakeMin = 390      // 06:30 -> 8h00m (480 min)
        )
        val bedtimeDraft = MorningHrvWellnessEditDraft.fromEntry(hrvOnly, bedtimeCfg)
        assertEquals(1350, bedtimeDraft.sleepBedtimeMin)
        assertEquals(390, bedtimeDraft.sleepWakeMin)
        assertEquals(480, bedtimeDraft.sleepDurationMin)
        assertEquals(3, bedtimeDraft.sleepQuality1To5)
        assertEquals(3, bedtimeDraft.morningEnergy1To5)
        assertEquals(5, bedtimeDraft.muscleFeel1To5)
        assertTrue(bedtimeDraft.selectedContextTags.isEmpty())

        val sliderCfg = MorningCheckEditConfig(sleepInputMode = SleepInputMode.DURATION_SLIDER)
        val sliderDraft = MorningHrvWellnessEditDraft.fromEntry(hrvOnly, sliderCfg)
        assertEquals(450, sliderDraft.sleepDurationMin)
    }

    @Test
    fun applyWellnessEdit_preservesMeasuredHrvAndDisabledFieldsUntouched_TST_HRV_041() {
        val original = sampleMeasuredEntry(
            sleepDurationMin = 420,
            sleepBedtimeMin = 1380,
            sleepWakeMin = 360,
            sleepQuality1To5 = 3,
            morningEnergy1To5 = 3,
            muscleSoreness1To5 = 5,
            contextTags = "Sick,CUSTOM_LEGACY"
        )
        val config = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            enableMorningEnergy = true,
            enableMuscleSoreness = false, // Disabled -> MUST remain 5 on save!
            enableContextTags = true
        )
        val draft = MorningHrvWellnessEditDraft.fromEntry(original, config)
            .withWake(420) // 07:00 -> 8h00m (480 min)
            .copy(
                sleepQuality1To5 = 5,
                morningEnergy1To5 = 4,
                muscleFeel1To5 = 5 // Must be ignored because enableMuscleSoreness == false
            )
            .toggleContextTag("Alcohol")
            .copy(alcoholPortions = 2)

        val updated = applyWellnessEditToEntry(original, draft, config)

        // Measured HRV & identity fields untouched
        assertEquals(original.id, updated.id)
        assertEquals(original.timestampMs, updated.timestampMs)
        assertEquals(original.dateIso, updated.dateIso)
        assertEquals(original.rmssdMs, updated.rmssdMs)
        assertEquals(original.lnRmssd, updated.lnRmssd)
        assertEquals(original.restingHrBpm, updated.restingHrBpm)
        assertEquals(original.sdnnMs, updated.sdnnMs)
        assertEquals(original.artifactRatePct, updated.artifactRatePct)
        assertEquals(original.posture, updated.posture)
        assertEquals(original.sensorModality, updated.sensorModality)
        assertEquals(original.notes, updated.notes)

        // Enabled fields updated
        assertEquals(480, updated.sleepDurationMin)
        assertEquals(1380, updated.sleepBedtimeMin)
        assertEquals(420, updated.sleepWakeMin)
        assertEquals(5, updated.sleepQuality1To5)
        assertEquals(4, updated.morningEnergy1To5)
        val updatedTags = requireNotNull(updated.contextTags)
        assertTrue(updatedTags.contains("Alcohol:2"))
        assertTrue(updatedTags.contains("Sick"))
        assertTrue(updatedTags.contains("CUSTOM_LEGACY"))

        // Disabled field strictly untouched
        assertEquals(5, updated.muscleSoreness1To5)
    }

    @Test
    fun realSqliteRepository_updatesRowInPlaceWithZeroDuplicates_TST_HRV_041() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbManager = HrvReadinessDatabaseManager.getInstance(context)
        dbManager.clearDatabase()
        val repo = HrvReadinessRepository(dbManager)

        val row1Id = repo.insertEntry(
            sampleMeasuredEntry(
                id = 0L,
                dateIso = "2026-12-01",
                timestampMs = 1_764_572_400_000L,
                sleepDurationMin = null,
                sleepBedtimeMin = null,
                sleepWakeMin = null,
                sleepQuality1To5 = null,
                morningEnergy1To5 = null,
                muscleSoreness1To5 = null,
                contextTags = null
            )
        )
        val row2Id = repo.insertEntry(
            sampleMeasuredEntry(
                id = 0L,
                dateIso = "2026-12-03",
                timestampMs = 1_764_745_200_000L
            )
        )
        assertEquals(2L, dbManager.getEntriesCount())

        val stored1 = repo.getEntryById(row1Id)!!
        val config = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
        val edited = applyWellnessEditToEntry(
            original = stored1,
            draft = MorningHrvWellnessEditDraft.fromEntry(stored1, config)
                .withSleepDuration(450)
                .withSleepQuality(5)
                .withMorningEnergy(4)
                .withMuscleFeel(5)
                .toggleContextTag("Travel"),
            config = config
        )
        assertTrue(repo.updateEntry(edited))
        assertEquals("In-place update must produce zero duplicate rows", 2L, dbManager.getEntriesCount())

        val reloaded = repo.getEntryById(row1Id)!!
        assertEquals(stored1.rmssdMs, reloaded.rmssdMs)
        assertEquals(stored1.lnRmssd, reloaded.lnRmssd)
        assertEquals(stored1.restingHrBpm, reloaded.restingHrBpm)
        assertEquals(450, reloaded.sleepDurationMin)
        assertEquals(5, reloaded.sleepQuality1To5)
        assertEquals(4, reloaded.morningEnergy1To5)
        assertEquals(1, reloaded.muscleSoreness1To5)
        assertEquals(5, reloaded.muscleFeel1To5)
        assertEquals("Travel", reloaded.contextTags)
        assertNotNull(repo.getEntryById(row2Id))

        dbManager.close()
    }

    @Test
    fun hrvHistoryList_rendersNewestFirst_andEditsExistingWellnessOnSave_Criterion1And2_TST_HRV_040() {
        val older = sampleMeasuredEntry(
            id = 1L,
            dateIso = "2026-12-01",
            timestampMs = 1_764_572_400_000L,
            sleepQuality1To5 = 3,
            morningEnergy1To5 = 3,
            muscleSoreness1To5 = 3
        )
        val newer = sampleMeasuredEntry(
            id = 2L,
            dateIso = "2026-12-03",
            timestampMs = 1_764_745_200_000L,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 4,
            muscleSoreness1To5 = 2
        )
        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = listOf(older, newer),
            selectedPosture = HrvPosture.SUPINE
        )
        val savedEntries = mutableListOf<HrvReadinessEntry>()

        // Pass intentionally ascending (oldest-first) list to prove UI renders newest-first
        var uiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                enableCardioPowerDynamics = false,
                hasHrvReadings = true,
                hrvReadinessEntries = listOf(older, newer),
                hrvTrendSeries = series,
                morningCheckEditConfig = MorningCheckEditConfig(
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = true,
                    enableContextTags = true
                )
            )
        )
        val hrvTabIndex = resolveFitnessHubTabs(
            enablePmcModel = false,
            enableCardioPowerDynamics = false,
            hasMmpBenchmarks = false
        ).indexOf(R.string.fitness_tab_hrv)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalHrvHistoryCallbacks provides HrvHistoryCallbacks(
                        onUpdateHrvReadingWellness = { updated ->
                            savedEntries.add(updated)
                            uiState = uiState.copy(
                                hrvReadinessEntries = uiState.hrvReadinessEntries.map {
                                    if (it.id == updated.id) updated else it
                                }
                            )
                        }
                    )
                ) {
                    AthleteProfileContent(
                        uiState = uiState,
                        onSelectPlotMetric = {},
                        onSelectTimeRange = {},
                        onSelectHistoryFilter = {},
                        onAddEntry = { _, _, _ -> },
                        onUpdateEntry = { _, _, _, _ -> },
                        onDeleteEntry = { _, _ -> },
                        initialTab = hrvTabIndex
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Criterion 1: newest entry appears ABOVE older entry
        composeRule.onNodeWithTag("hrv_history_entry_2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_1").performScrollTo().assertIsDisplayed()
        val newerBounds = composeRule.onNodeWithTag("hrv_history_entry_2").getUnclippedBoundsInRoot()
        val olderBounds = composeRule.onNodeWithTag("hrv_history_entry_1").getUnclippedBoundsInRoot()
        assertTrue(
            "Newest entry (top=${newerBounds.top}) must appear above older entry (top=${olderBounds.top})",
            newerBounds.top < olderBounds.top
        )
        // HRV trend chart remains oldest-to-newest
        assertEquals(listOf("2026-12-01", "2026-12-03"), series.points.map { it.dateIso })

        // Criterion 2: tap newest row -> edit values -> Save
        composeRule.onNodeWithTag("hrv_history_entry_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hrv_history_edit_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_edit_readonly_header").assertIsDisplayed()

        composeRule.onNodeWithTag("morning_hrv_sleep_quality_5").performScrollTo().performClick()
        composeRule.onNodeWithTag("morning_hrv_morning_energy_5").performScrollTo().performClick()
        composeRule.onNodeWithTag("morning_hrv_context_tag_Alcohol").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_hrv_alcohol_portion_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        assertEquals(1, savedEntries.size)
        val saved = savedEntries.first()
        assertEquals(2L, saved.id)
        assertEquals(66.5, saved.rmssdMs!!, 1e-6)
        assertEquals(5, saved.sleepQuality1To5)
        assertEquals(5, saved.morningEnergy1To5)
        assertTrue(saved.contextTags!!.contains("Alcohol:2"))
        composeRule.onNodeWithTag("hrv_history_edit_dialog").assertDoesNotExist()
    }

    @Test
    fun hrvOnlyEntry_backfillsWellnessAndReflectsImmediatelyOnRow_Criterion3_TST_HRV_040() {
        val hrvOnly = sampleMeasuredEntry(
            id = 5L,
            sleepDurationMin = null,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            sleepQuality1To5 = null,
            morningEnergy1To5 = null,
            muscleSoreness1To5 = null,
            contextTags = null
        )
        var uiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                enableCardioPowerDynamics = false,
                hasHrvReadings = true,
                hrvReadinessEntries = listOf(hrvOnly),
                morningCheckEditConfig = MorningCheckEditConfig(
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = true,
                    enableContextTags = true
                )
            )
        )
        val hrvTabIndex = resolveFitnessHubTabs(
            enablePmcModel = false,
            enableCardioPowerDynamics = false,
            hasMmpBenchmarks = false
        ).indexOf(R.string.fitness_tab_hrv)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalHrvHistoryCallbacks provides HrvHistoryCallbacks(
                        onUpdateHrvReadingWellness = { updated ->
                            uiState = uiState.copy(hrvReadinessEntries = listOf(updated))
                        }
                    )
                ) {
                    AthleteProfileContent(
                        uiState = uiState,
                        onSelectPlotMetric = {},
                        onSelectTimeRange = {},
                        onSelectHistoryFilter = {},
                        onAddEntry = { _, _, _ -> },
                        onUpdateEntry = { _, _, _, _ -> },
                        onDeleteEntry = { _, _ -> },
                        initialTab = hrvTabIndex
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Initially HRV-only row has no sleep or ratings summary
        composeRule.onNodeWithTag("hrv_history_entry_sleep_5").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_history_entry_ratings_5").assertDoesNotExist()

        // Tap row -> adjust ONLY energy to 4 & toggle Travel -> Save (must NOT fabricate untouched sleep!)
        composeRule.onNodeWithTag("hrv_history_entry_5").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_hrv_morning_energy_4").performScrollTo().performClick()
        composeRule.onNodeWithTag("morning_hrv_context_tag_Travel").performScrollTo().performClick()
        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        // Explicitly edited values appear; untouched sleep remains null (zero fabrication per REQ-HRV-060.3)
        composeRule.onNodeWithTag("hrv_history_entry_sleep_5").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_history_entry_ratings_5").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_tags_5").performScrollTo().assertIsDisplayed()
        val updated = uiState.hrvReadinessEntries.single()
        assertNull("Untouched sleepDurationMin must not be fabricated", updated.sleepDurationMin)
        assertNull("Untouched sleepQuality1To5 must not be fabricated", updated.sleepQuality1To5)
        assertEquals(4, updated.morningEnergy1To5)
        assertNull("Untouched muscleSoreness1To5 must not be fabricated", updated.muscleSoreness1To5)
        assertEquals("Travel", updated.contextTags)
    }

    @Test
    fun editDialog_respectsExpertSettingsTogglesAndSleepInputMode_Criterion4_TST_HRV_041() {
        val entry = sampleMeasuredEntry(
            id = 9L,
            muscleSoreness1To5 = 4
        )
        val filteredConfig = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            enableMorningEnergy = true,
            enableMuscleSoreness = false,
            enableContextTags = false
        )
        var savedEntry: HrvReadinessEntry? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvHistoryEditDialog(
                    entry = entry,
                    config = filteredConfig,
                    onDismiss = {},
                    onSave = { savedEntry = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("morning_hrv_sleep_bedtime_wake_section").assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_sleep_slider_section").assertDoesNotExist()
        composeRule.onNodeWithTag("morning_hrv_morning_energy_section").assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_muscle_soreness_section").assertDoesNotExist()
        composeRule.onNodeWithTag("morning_hrv_context_tags_flow_row").assertDoesNotExist()

        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        val persisted = requireNotNull(savedEntry)
        assertEquals("Disabled soreness must stay untouched", 4, persisted.muscleSoreness1To5)
        assertEquals("Disabled contextTags must stay untouched", "Rest", persisted.contextTags)
    }

    @Test
    fun cancelPerformsZeroSave_andDeleteIconTriggersOnlyDeleteConfirmation_Criterion5_TST_HRV_041() {
        val entry = sampleMeasuredEntry(id = 7L)
        var saveCount = 0
        var deleteCount = 0
        val hrvTabIndex = resolveFitnessHubTabs(
            enablePmcModel = false,
            enableCardioPowerDynamics = false,
            hasMmpBenchmarks = false
        ).indexOf(R.string.fitness_tab_hrv)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalHrvHistoryCallbacks provides HrvHistoryCallbacks(
                        onUpdateHrvReadingWellness = { saveCount++ }
                    )
                ) {
                    AthleteProfileContent(
                        uiState = AthleteProfileUiState(
                            enablePmcModel = false,
                            enableCardioPowerDynamics = false,
                            hasHrvReadings = true,
                            hrvReadinessEntries = listOf(entry),
                            morningCheckEditConfig = MorningCheckEditConfig()
                        ),
                        onSelectPlotMetric = {},
                        onSelectTimeRange = {},
                        onSelectHistoryFilter = {},
                        onAddEntry = { _, _, _ -> },
                        onUpdateEntry = { _, _, _, _ -> },
                        onDeleteEntry = { _, _ -> },
                        onDeleteHrvReading = { deleteCount++ },
                        initialTab = hrvTabIndex
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Open Edit Dialog -> modify -> Cancel -> zero DB write
        composeRule.onNodeWithTag("hrv_history_entry_7").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_hrv_morning_energy_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("hrv_history_edit_cancel").performClick()
        composeRule.waitForIdle()

        assertEquals("Cancel must trigger zero saves", 0, saveCount)
        composeRule.onNodeWithTag("hrv_history_edit_dialog").assertDoesNotExist()

        // Tap Delete icon independently -> Delete confirmation opens, Edit Dialog does NOT open
        composeRule.onNodeWithTag("hrv_history_delete_7").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hrv_history_edit_dialog").assertDoesNotExist()
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeRule.onNodeWithText(context.getString(R.string.hrv_delete_entry_title)).assertIsDisplayed()
        assertEquals("Delete confirmation must not execute delete until confirmed", 0, deleteCount)
    }

    @Test
    fun stressLocales_deAndPl_360dp_fontScale1_3_singleLineActionsAndZeroOverflow_TST_HRV_041() {
        val sample = sampleMeasuredEntry(
            id = 11L,
            contextTags = "Alcohol:4+,Travel,Rest"
        )
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var currentLocale by mutableStateOf(Locale.forLanguageTag("de"))

        composeRule.setContent {
            val localizedConfig = Configuration(baseContext.resources.configuration).apply {
                setLocale(currentLocale)
            }
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(density = LocalDensity.current.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(modifier = Modifier.width(360.dp)) {
                        HrvHistoryDayCard(
                            dayGroup = HrvHistoryDayGroup(sample.dateIso, listOf(sample)),
                            onEditEntry = {},
                            onDeleteEntry = {}
                        )
                        MorningHrvHistoryEditDialog(
                            entry = sample,
                            config = MorningCheckEditConfig(),
                            onDismiss = {},
                            onSave = {}
                        )
                    }
                }
            }
        }

        for (locale in listOf(Locale.forLanguageTag("de"), Locale.forLanguageTag("pl"))) {
            currentLocale = locale
            composeRule.waitForIdle()

            val cancelBounds = composeRule.onNodeWithTag("hrv_history_edit_cancel").getUnclippedBoundsInRoot()
            val saveBounds = composeRule.onNodeWithTag("hrv_history_edit_save").getUnclippedBoundsInRoot()
            val cancelHeightDp = cancelBounds.bottom - cancelBounds.top
            val saveHeightDp = saveBounds.bottom - saveBounds.top

            assertTrue(
                "Locale ${locale.language}: Cancel button must stay single-line (height=$cancelHeightDp)",
                cancelHeightDp <= 60.dp
            )
            assertTrue(
                "Locale ${locale.language}: Save button must stay single-line (height=$saveHeightDp)",
                saveHeightDp <= 60.dp
            )
            assertTrue(
                "Locale ${locale.language}: Cancel and Save must sit cleanly side-by-side without overlap",
                cancelBounds.right <= saveBounds.left
            )
        }
    }

    @Test
    fun editDialogAndHistoryRow_invertLegacyMuscleSorenessRowsAndRoundTrip_ATT10009_TST_HRV_041() {
        // ATT-10009 Criterion 1 & 3:
        // Legacy DB row muscle_soreness_1_5 = 1 (no soreness) renders as Muscle feel: 5/5,
        // loads Muscle Feel 5 in Edit Dialog (with left/right anchors), and changing to 1 saves 5.
        val legacyFresh = sampleMeasuredEntry(
            id = 21L,
            dateIso = "2026-12-03",
            muscleSoreness1To5 = 1
        )
        val legacySore = sampleMeasuredEntry(
            id = 22L,
            dateIso = "2026-12-02",
            muscleSoreness1To5 = 5
        )
        val config = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = false
        )
        var editingEntry by mutableStateOf<HrvReadinessEntry?>(null)
        val savedEntries = mutableListOf<HrvReadinessEntry>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column {
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(legacyFresh.dateIso, listOf(legacyFresh)),
                        onEditEntry = { editingEntry = it },
                        onDeleteEntry = {}
                    )
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(legacySore.dateIso, listOf(legacySore)),
                        onEditEntry = { editingEntry = it },
                        onDeleteEntry = {}
                    )
                }
                editingEntry?.let { entry ->
                    MorningHrvHistoryEditDialog(
                        entry = entry,
                        config = config,
                        onDismiss = { editingEntry = null },
                        onSave = { updated ->
                            savedEntries.add(updated)
                            editingEntry = null
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val muscleLabel = context.getString(R.string.wellness_legend_muscle_soreness)
        composeRule.onNodeWithText(
            context.getString(R.string.wellness_readout_score_fmt, muscleLabel, 5)
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            context.getString(R.string.wellness_readout_score_fmt, muscleLabel, 1)
        ).assertIsDisplayed()

        // Tap legacyFresh (soreness=1 -> feel=5), verify anchor labels & header 5/5, tap 1 (Very sore) -> saves soreness=5
        composeRule.onNodeWithTag("hrv_history_entry_21").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.morning_hrv_muscle_soreness_label, 5)).assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_muscle_soreness_anchor_low").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_muscle_soreness_anchor_high").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_muscle_soreness_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        assertEquals(1, savedEntries.size)
        assertEquals(5, savedEntries[0].muscleSoreness1To5)
        assertEquals(1, savedEntries[0].muscleFeel1To5)

        // Tap legacySore (soreness=5 -> feel=1), save untouched -> preserves soreness=5
        composeRule.onNodeWithTag("hrv_history_entry_22").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.morning_hrv_muscle_soreness_label, 1)).assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        assertEquals(2, savedEntries.size)
        assertEquals(5, savedEntries[1].muscleSoreness1To5)
        assertEquals(1, savedEntries[1].muscleFeel1To5)
    }

    @Test
    @Tst("TST-HRV-054.5")
    fun editDialog_loadsAndEditsStructuredInjuredAndSickTagsDirectlyWithoutCarryOver_TST_HRV_054_5() {
        val originalDetails = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = setOf(HrvContextTagCodec.REGION_CALF),
            note = "right soleus, uphill"
        )
        val entry = sampleMeasuredEntry(
            id = 31L,
            contextTags = HrvContextTagCodec.encode(
                selectedTags = setOf(HrvContextTagCodec.TAG_INJURED, HrvContextTagCodec.TAG_SICK),
                injuredDetails = originalDetails,
                sickDetails = null // legacy plain "Sick"
            )
        )
        val config = MorningCheckEditConfig(
            enableSleepDurationAndQuality = false,
            enableMorningEnergy = false,
            enableMuscleSoreness = false,
            enableContextTags = true
        )

        val draft = MorningHrvWellnessEditDraft.fromEntry(entry, config)
        assertEquals(setOf(HrvContextTagCodec.TAG_INJURED, HrvContextTagCodec.TAG_SICK), draft.selectedContextTags)
        assertEquals(originalDetails, draft.injuredDetails)
        assertEquals(null, draft.sickDetails)

        // Saving untouched preserves structured Injured AND legacy plain Sick
        val savedUntouched = applyWellnessEditToEntry(entry, draft, config)
        assertEquals(originalDetails, savedUntouched.injuredTagDetails)
        assertEquals(null, savedUntouched.sickTagDetails)
        assertTrue(HrvContextTagCodec.hasTag(savedUntouched.contextTags, HrvContextTagCodec.TAG_SICK))

        // Updating Injured severity to Severe + adding Knee region round-trips cleanly in dialog UI
        val savedEntries = mutableListOf<HrvReadinessEntry>()
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvHistoryEditDialog(
                    entry = entry,
                    config = config,
                    onDismiss = {},
                    onSave = { savedEntries.add(it) }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_hrv_injured_details_panel").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("morning_hrv_injured_severity_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("morning_hrv_injured_detail_knee").performScrollTo().performClick()
        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        assertEquals(1, savedEntries.size)
        val edited = savedEntries.single()
        assertEquals(
            StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_SEVERE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.REGION_CALF),
                note = "right soleus, uphill"
            ),
            edited.injuredTagDetails
        )
        assertEquals(entry.rmssdMs, edited.rmssdMs)
    }

    @Test
    @Tst("TST-HRV-060.3")
    fun hrvOnlyEdit_neverFabricatesUntouchedFields_preservesUnknownStructuredTagsAndUntouchedSleepTimes_TST_HRV_060_3() {
        val unknownStructuredToken = "Caffeine:s=2;d=espresso|late;n=double%20shot"
        val hrvOnly = sampleMeasuredEntry(
            id = 41L,
            sleepDurationMin = null,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            sleepQuality1To5 = null,
            morningEnergy1To5 = null,
            muscleSoreness1To5 = null,
            contextTags = unknownStructuredToken
        )
        val config = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )

        // 1. Saving with ONLY Travel toggled: zero sleep/rating fabrication, unknown structured tag preserved verbatim
        val tagOnlyDraft = MorningHrvWellnessEditDraft.fromEntry(hrvOnly, config).toggleContextTag("Travel")
        val savedTagOnly = applyWellnessEditToEntry(hrvOnly, tagOnlyDraft, config)
        assertNull(savedTagOnly.sleepDurationMin)
        assertNull(savedTagOnly.sleepBedtimeMin)
        assertNull(savedTagOnly.sleepWakeMin)
        assertNull(savedTagOnly.sleepQuality1To5)
        assertNull(savedTagOnly.morningEnergy1To5)
        assertNull(savedTagOnly.muscleSoreness1To5)
        val tags = requireNotNull(savedTagOnly.contextTags)
        assertTrue(tags.contains(unknownStructuredToken))
        assertTrue(tags.contains("Travel"))

        // 2. Saving with contextTags untouched returns original.contextTags verbatim
        val energyOnlyDraft = MorningHrvWellnessEditDraft.fromEntry(hrvOnly, config).withMorningEnergy(5)
        val savedEnergyOnly = applyWellnessEditToEntry(hrvOnly, energyOnlyDraft, config)
        assertEquals(unknownStructuredToken, savedEnergyOnly.contextTags)
        assertEquals(5, savedEnergyOnly.morningEnergy1To5)
        assertNull(savedEnergyOnly.sleepDurationMin)

        // 3. Duration-only existing sleep row keeps bedtime/wake null when sleep is untouched
        val durationOnlySleep = sampleMeasuredEntry(
            id = 42L,
            sleepDurationMin = 420,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            contextTags = null
        )
        val untouchedSleepDraft = MorningHrvWellnessEditDraft.fromEntry(durationOnlySleep, config).toggleContextTag("Rest")
        val savedDurationOnly = applyWellnessEditToEntry(durationOnlySleep, untouchedSleepDraft, config)
        assertEquals(420, savedDurationOnly.sleepDurationMin)
        assertNull("Untouched sleep must not fabricate bedtime", savedDurationOnly.sleepBedtimeMin)
        assertNull("Untouched sleep must not fabricate wake time", savedDurationOnly.sleepWakeMin)
        assertEquals("Rest", savedDurationOnly.contextTags)
    }

    @Test
    @Tst("TST-HRV-060.3")
    fun editDialog_retainsUnsavedDraftAcrossConfigUpdates_andCapturesRule85Png_TST_HRV_060_3() {
        val hrvOnly = sampleMeasuredEntry(
            id = 45L,
            sleepDurationMin = null,
            sleepBedtimeMin = null,
            sleepWakeMin = null,
            sleepQuality1To5 = null,
            morningEnergy1To5 = null,
            muscleSoreness1To5 = null,
            contextTags = null
        )
        var liveConfig by mutableStateOf(
            MorningCheckEditConfig(
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                enableMuscleSoreness = true,
                enableContextTags = true,
                defaultSleepBedtimeMin = 23 * 60,
                defaultSleepWakeMin = 6 * 60 + 30
            )
        )
        val savedEntries = mutableListOf<HrvReadinessEntry>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvHistoryEditDialog(
                    entry = hrvOnly,
                    config = liveConfig,
                    onDismiss = {},
                    onSave = { savedEntries.add(it) }
                )
            }
        }
        composeRule.waitForIdle()

        // User edits energy=5 and toggles Injured
        composeRule.onNodeWithTag("morning_hrv_morning_energy_5").performScrollTo().performClick()
        composeRule.onNodeWithTag("morning_hrv_context_tag_Injured").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Live DataStore config updates mid-edit -> remember(entry.id) MUST retain unsaved edits
        liveConfig = liveConfig.copy(defaultSleepWakeMin = 7 * 60 + 15)
        composeRule.waitForIdle()

        // Scroll the Injured details panel completely into view so the Rule 8.5 PNG shows
        // severity, body-region chips, and note field cleanly above the sticky Cancel/Save footer.
        composeRule.onNodeWithTag("morning_hrv_injured_details_panel").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()

        val shotDir = System.getenv("ATT10264_SCREENSHOT_DIR") ?: System.getProperty("att10264.screenshot.dir")
        if (shotDir != null) {
            val outDir = File(shotDir).apply { mkdirs() }
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            FileOutputStream(File(outDir, "ATT-10264_history_edit_dialog_en_light.png")).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }

        composeRule.onNodeWithTag("hrv_history_edit_save").performClick()
        composeRule.waitForIdle()

        val saved = savedEntries.single()
        assertEquals("Unsaved energy edit must survive config update", 5, saved.morningEnergy1To5)
        assertTrue(
            "Unsaved Injured tag must survive config update",
            HrvContextTagCodec.hasTag(saved.contextTags, HrvContextTagCodec.TAG_INJURED)
        )
        assertNull("Untouched sleepDurationMin must stay null after config update", saved.sleepDurationMin)
        assertNull("Untouched sleepBedtimeMin must stay null after config update", saved.sleepBedtimeMin)
        assertNull("Untouched sleepWakeMin must stay null after config update", saved.sleepWakeMin)
        assertNull("Untouched sleepQuality1To5 must stay null", saved.sleepQuality1To5)
        assertNull("Untouched muscleSoreness1To5 must stay null", saved.muscleSoreness1To5)
    }

    @Test
    @Tst("TST-HRV-060.3")
    @Config(qualifiers = "de-w360dp-h800dp-xxhdpi")
    fun editDialog_stressLocaleDe_360dp_fontScale1_3_rendersInjuredDetailsCleanly_TST_HRV_060_3() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val deLocale = Locale.forLanguageTag("de")
        val deConfig = Configuration(baseContext.resources.configuration).apply {
            setLocale(deLocale)
        }
        val deContext = baseContext.createConfigurationContext(deConfig)
        val entry = sampleMeasuredEntry(
            id = 46L,
            contextTags = HrvContextTagCodec.encode(
                selectedTags = setOf(HrvContextTagCodec.TAG_INJURED),
                injuredDetails = StructuredHrvTagDetails(
                    severity = HrvContextTagCodec.SEVERITY_MODERATE,
                    detailKeys = setOf(HrvContextTagCodec.REGION_KNEE),
                    note = "linkes Knie"
                )
            )
        )
        val allEnabledConfig = MorningCheckEditConfig(
            enableSleepDurationAndQuality = true,
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides deContext,
                LocalConfiguration provides deConfig,
                LocalDensity provides Density(density = LocalDensity.current.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvHistoryEditDialog(
                        entry = entry,
                        config = allEnabledConfig,
                        onDismiss = {},
                        onSave = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_hrv_injured_details_panel").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()

        val cancelBounds = composeRule.onNodeWithTag("hrv_history_edit_cancel").getUnclippedBoundsInRoot()
        val saveBounds = composeRule.onNodeWithTag("hrv_history_edit_save").getUnclippedBoundsInRoot()
        assertTrue("DE Cancel button must stay single-line", (cancelBounds.bottom - cancelBounds.top) <= 60.dp)
        assertTrue("DE Save button must stay single-line", (saveBounds.bottom - saveBounds.top) <= 60.dp)
        assertTrue("DE Cancel and Save must not overlap", cancelBounds.right <= saveBounds.left)

        val shotDir = System.getenv("ATT10264_SCREENSHOT_DIR") ?: System.getProperty("att10264.screenshot.dir")
        if (shotDir != null) {
            val outDir = File(shotDir).apply { mkdirs() }
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            FileOutputStream(File(outDir, "ATT-10264_history_edit_dialog_de_light.png")).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    @Tst("TST-PER-039.4")
    fun overnightWearableNullHrvAndLegacyZeroRhrRows_renderCleanlyWithoutZeroMsZeroBpmOrNan_tstPer039_4() {
        val polarRhrAndSleep = HrvReadinessEntry(
            id = 51L,
            timestampMs = 1_766_386_800_000L,
            dateIso = "2026-12-22",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 51,
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            isPrimaryForDay = true,
            notes = "HealthConnect:fi.polar.polarflow",
            sleepDurationMin = 450,
            sleepBedtimeMin = 23 * 60,
            sleepWakeMin = 6 * 60 + 30
        )
        val sleepOnly = polarRhrAndSleep.copy(
            id = 52L,
            dateIso = "2026-12-21",
            restingHrBpm = null,
            sleepDurationMin = 420
        )
        val legacyZeroRhrAndNanHrv = polarRhrAndSleep.copy(
            id = 53L,
            dateIso = "2026-12-20",
            restingHrBpm = 0,
            rmssdMs = Double.NaN,
            lnRmssd = Double.NaN,
            sleepDurationMin = 410
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column {
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(polarRhrAndSleep.dateIso, listOf(polarRhrAndSleep)),
                        onEditEntry = {},
                        onDeleteEntry = {}
                    )
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(sleepOnly.dateIso, listOf(sleepOnly)),
                        onEditEntry = {},
                        onDeleteEntry = {}
                    )
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(legacyZeroRhrAndNanHrv.dateIso, listOf(legacyZeroRhrAndNanHrv)),
                        onEditEntry = {},
                        onDeleteEntry = {}
                    )
                    HrvEntryReadOnlyHeaderCard(entry = legacyZeroRhrAndNanHrv)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("hrv_history_entry_51").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_51").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_sleep_51").assertIsDisplayed()
        composeRule.onNodeWithText("HR: 51 bpm").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_52").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_52").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_history_entry_53").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_53").assertDoesNotExist()
        composeRule.onNodeWithText("--", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("0 bpm", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("0.0 ms", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("NaN", substring = true).assertDoesNotExist()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        composeRule.onNodeWithText(ctx.getString(R.string.hrv_history_edit_no_hrv_badge)).assertIsDisplayed()

        val shotDir = System.getenv("ATT11026_SCREENSHOT_DIR") ?: System.getProperty("att11026.screenshot.dir")
        if (shotDir != null) {
            val outDir = File(shotDir).apply { mkdirs() }
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            FileOutputStream(File(outDir, "ATT-11026_overnight_null_hrv_history_en.png")).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    @Tst("TST-HRV-040")
    fun groupedDayCards_renderSingleDateHeading_omitEmptyPlaceholders_andIsolatePerEntryActions_ATT11132() {
        val wakingJan01 = HrvReadinessEntry(
            id = 101L,
            timestampMs = 1_798_786_800_000L,
            dateIso = "2027-01-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 70,
            rmssdMs = 17.9,
            lnRmssd = 2.89,
            posture = HrvPosture.SEATED,
            isPrimaryForDay = true,
            sleepDurationMin = 300,
            sleepBedtimeMin = 180,
            sleepWakeMin = 480,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 4,
            muscleSoreness1To5 = 1,
            contextTags = "Alcohol:4+"
        )
        val polarSleepOnlyJan01 = HrvReadinessEntry(
            id = 102L,
            timestampMs = 1_798_788_960_000L,
            dateIso = "2027-01-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            notes = "HealthConnect:fi.polar.polarflow",
            sleepDurationMin = 330,
            sleepBedtimeMin = 186,
            sleepWakeMin = 516
        )
        val polarRhrOnlyDec31 = HrvReadinessEntry(
            id = 103L,
            timestampMs = 1_798_702_500_000L,
            dateIso = "2026-12-31",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 51,
            rmssdMs = null,
            lnRmssd = null,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            notes = "HealthConnect:fi.polar.polarflow",
            sleepDurationMin = 389,
            sleepBedtimeMin = 106,
            sleepWakeMin = 495
        )
        val hrvOnlyDec30 = HrvReadinessEntry(
            id = 104L,
            timestampMs = 1_798_614_000_000L,
            dateIso = "2026-12-30",
            timezoneId = "Europe/Berlin",
            restingHrBpm = null,
            rmssdMs = 62.0,
            lnRmssd = 4.13,
            posture = HrvPosture.SUPINE
        )

        val deletedIds = mutableListOf<Long>()
        val hrvTabIndex = resolveFitnessHubTabs(
            enablePmcModel = false,
            enableCardioPowerDynamics = false,
            hasMmpBenchmarks = false
        ).indexOf(R.string.fitness_tab_hrv)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = false,
                        hasHrvReadings = true,
                        hrvReadinessEntries = listOf(
                            hrvOnlyDec30,
                            polarSleepOnlyJan01,
                            wakingJan01,
                            polarRhrOnlyDec31
                        ),
                        morningCheckEditConfig = MorningCheckEditConfig()
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onDeleteHrvReading = { deletedIds.add(it) },
                    initialTab = hrvTabIndex
                )
            }
        }
        composeRule.waitForIdle()

        // Single date heading per calendar day (zero duplicate "2027-01-01" headings)
        composeRule.onNodeWithTag("hrv_history_day_2027-01-01").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("2027-01-01").assertCountEquals(1)

        // Waking SEATED entry appears above passive OVERNIGHT_WEARABLE import even though wearable has later timestamp
        val wakingBounds = composeRule.onNodeWithTag("hrv_history_entry_101").getUnclippedBoundsInRoot()
        val wearableBounds = composeRule.onNodeWithTag("hrv_history_entry_102").getUnclippedBoundsInRoot()
        assertTrue(
            "Waking entry (${wakingBounds.top}) must appear above overnight wearable (${wearableBounds.top})",
            wakingBounds.top < wearableBounds.top
        )

        // Health Connect provenance rendered for wearable import, omitted for waking check
        composeRule.onNodeWithTag("hrv_history_entry_source_101").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_history_entry_source_102")
            .assertIsDisplayed()
            .assertTextEquals("Health Connect (Polar)")

        // Sleep-only wearable omits empty placeholder metrics line completely
        composeRule.onNodeWithTag("hrv_history_entry_metrics_101").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_102").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_history_entry_sleep_102").assertIsDisplayed()
        composeRule.onNodeWithText("--", substring = true).assertDoesNotExist()

        // Partial-metric rows render only populated metrics without "--"
        composeRule.onNodeWithTag("hrv_history_day_2026-12-31").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("2026-12-31").assertCountEquals(1)
        composeRule.onNodeWithText("HR: 51 bpm").assertIsDisplayed()

        composeRule.onNodeWithTag("hrv_history_day_2026-12-30").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("2026-12-30").assertCountEquals(1)
        composeRule.onNodeWithText("ln(rMSSD): 4.13 | rMSSD: 62.0 ms").assertIsDisplayed()

        // Independent per-entry tap-to-edit on paired day: entry 102 opens Wellness-only edit dialog
        composeRule.onNodeWithTag("hrv_history_entry_102").performScrollTo().performClick()
        composeRule.waitForIdle()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        composeRule.onNodeWithTag("hrv_history_edit_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(ctx.getString(R.string.hrv_history_edit_no_hrv_badge)).assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_edit_cancel").performClick()
        composeRule.waitForIdle()

        // Independent per-entry Delete on paired day targets ONLY entry 102
        composeRule.onNodeWithTag("hrv_history_delete_102").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(ctx.getString(R.string.delete)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(102L), deletedIds)
    }

    @Test
    @Tst("TST-HRV-041")
    fun groupedDayCard_stressLocalesDeAndPl_360dp_fontScale1_3_rendersLocalizedPartialMetricsAnd48dpTargets_ATT11132() {
        val pairedGroup = HrvHistoryDayGroup(
            dateIso = "2027-01-01",
            entries = listOf(
                HrvReadinessEntry(
                    id = 201L,
                    timestampMs = 1_798_786_800_000L,
                    dateIso = "2027-01-01",
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = 70,
                    rmssdMs = 17.9,
                    lnRmssd = 2.89,
                    posture = HrvPosture.SEATED,
                    sleepDurationMin = 300,
                    sleepBedtimeMin = 180,
                    sleepWakeMin = 480
                ),
                HrvReadinessEntry(
                    id = 202L,
                    timestampMs = 1_798_788_960_000L,
                    dateIso = "2027-01-01",
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = null,
                    rmssdMs = null,
                    lnRmssd = null,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    notes = "HealthConnect:fi.polar.polarflow",
                    sleepDurationMin = 330,
                    sleepBedtimeMin = 186,
                    sleepWakeMin = 516
                ),
                HrvReadinessEntry(
                    id = 203L,
                    timestampMs = 1_798_788_000_000L,
                    dateIso = "2027-01-01",
                    timezoneId = "Europe/Berlin",
                    restingHrBpm = 51,
                    rmssdMs = null,
                    lnRmssd = null,
                    posture = HrvPosture.OVERNIGHT_WEARABLE,
                    notes = "HealthConnect:com.ouraring.oura"
                )
            )
        )
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var currentLocale by mutableStateOf(Locale.forLanguageTag("de"))

        composeRule.setContent {
            val localizedConfig = Configuration(baseContext.resources.configuration).apply {
                setLocale(currentLocale)
            }
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(density = LocalDensity.current.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(modifier = Modifier.width(360.dp)) {
                        HrvHistoryDayCard(
                            dayGroup = pairedGroup,
                            onEditEntry = {},
                            onDeleteEntry = {}
                        )
                    }
                }
            }
        }

        // German stress check
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("2027-01-01").assertCountEquals(1)
        composeRule.onNodeWithText("HF: 51 bpm").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_202").assertDoesNotExist()
        composeRule.onNodeWithText("--", substring = true).assertDoesNotExist()
        val delete201Bounds = composeRule.onNodeWithTag("hrv_history_delete_201").getUnclippedBoundsInRoot()
        val delete202Bounds = composeRule.onNodeWithTag("hrv_history_delete_202").getUnclippedBoundsInRoot()
        assertTrue("Delete 201 >= 48dp", (delete201Bounds.right - delete201Bounds.left) >= 47.5.dp)
        assertTrue("Delete 202 >= 48dp", (delete202Bounds.bottom - delete202Bounds.top) >= 47.5.dp)

        // Polish stress check
        currentLocale = Locale.forLanguageTag("pl")
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("2027-01-01").assertCountEquals(1)
        composeRule.onNodeWithText("Tętno: 51 bpm").assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_history_entry_metrics_202").assertDoesNotExist()
        composeRule.onNodeWithText("--", substring = true).assertDoesNotExist()
    }
}
