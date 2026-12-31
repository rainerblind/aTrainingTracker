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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.app.Application
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldDialog
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h1600dp-xhdpi")
class TrackingTabGridContentLifecycleTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
    }

    private fun sampleConfig(id: Long = 42L) = SensorFieldConfig(
        sensorFieldId = id,
        rowNr = 0,
        colNr = 0,
        sensorType = SensorType.HR,
        sourceDeviceId = -1L,
        sourceDeviceName = null,
        viewSize = ViewSize.NORMAL,
        filterType = FilterType.INSTANTANEOUS,
        filterConstant = 1.0,
        showValue = true,
        showBar = false,
        showGraph = false,
        colWeight = 1.0f
    )

    @Test
    @Tst("TST-STB-040.2")
    fun saveChanges_followedImmediatelyByViewModelStoreClear_completesDelayedSqliteAndDataStorePersistence() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dataStore = SettingsDataStore.getInstance(app)
        val trackingRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val banalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val initial = sampleConfig(42L)
        val writeCompleted = CompletableDeferred<Boolean>()

        every { trackingRepo.getSensorFieldConfig(42L) } returns flowOf(initial)
        every { trackingRepo.getSensorFieldConfigsForView(1L) } returns flowOf(listOf(initial))
        coEvery {
            trackingRepo.updateSensorFieldConfig(
                sensorFieldId = 42L,
                newSensorType = any(),
                newViewSize = any(),
                newSourceDeviceId = any(),
                newSourceDeviceName = any(),
                newFilterType = any(),
                newFilterConstant = any(),
                showValue = any(),
                showBar = any(),
                colWeight = any(),
                showGraph = any(),
                graphHorizonSeconds = any(),
                graphColor = any()
            )
        } coAnswers {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                delay(50L)
                writeCompleted.complete(true)
            }
        }

        val dialogStore = ViewModelStore()
        val vm = EditSensorFieldViewModel(
            application = app,
            trackingViewsRepository = trackingRepo,
            banalServiceRepository = banalRepo,
            activityType = ActivityType.BIKE_POWER,
            sensorFieldId = 42L,
            tabViewId = 1L,
            rowNr = 0,
            colNr = 0,
            tuningConfigFlow = flowOf(TuningConfig()),
            settingsDataStore = dataStore
        )
        dialogStore.put("edit_field_42", vm)

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.uiState.value.selectedSensorType == SensorType.HR
        }

        vm.onViewSizeChanged(ViewSize.LARGE)
        vm.onZoneDisplayOptionsChanged(ZoneProfileTarget.HR_BIKE, ZoneDisplayOptions(showTextColor = true))

        // Simulate Save + immediate dialog-scoped ViewModelStore.clear() on dismiss
        vm.saveChanges()
        dialogStore.clear()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            writeCompleted.isCompleted
        }
        assertTrue("SQLite write must survive immediate dialog ViewModelStore.clear()", writeCompleted.isCompleted)
        coVerify(exactly = 1) {
            trackingRepo.updateSensorFieldConfig(
                sensorFieldId = 42L,
                newSensorType = SensorType.HR,
                newViewSize = ViewSize.LARGE,
                newSourceDeviceId = any(),
                newSourceDeviceName = any(),
                newFilterType = any(),
                newFilterConstant = any(),
                showValue = any(),
                showBar = any(),
                colWeight = any(),
                showGraph = any(),
                graphHorizonSeconds = any(),
                graphColor = any()
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            runBlocking { dataStore.snapshotFlow.first().hrBikeDisplayOptions.showTextColor }
        }
        assertTrue(runBlocking { dataStore.snapshotFlow.first().hrBikeDisplayOptions.showTextColor })
    }

    @Test
    @Tst("TST-STB-040.2")
    fun cancelAndReopenReusedViewModel_resetsAllDraftFieldsToPersistedState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dataStore = SettingsDataStore.getInstance(app)
        val trackingRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val banalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val initial = sampleConfig(55L)
        every { trackingRepo.getSensorFieldConfig(55L) } returns flowOf(initial)
        every { trackingRepo.getSensorFieldConfigsForView(1L) } returns flowOf(listOf(initial))

        val vm = EditSensorFieldViewModel(
            application = app,
            trackingViewsRepository = trackingRepo,
            banalServiceRepository = banalRepo,
            activityType = ActivityType.BIKE_POWER,
            sensorFieldId = 55L,
            tabViewId = 1L,
            rowNr = 0,
            colNr = 0,
            tuningConfigFlow = flowOf(TuningConfig()),
            settingsDataStore = dataStore
        )

        var showDialog by mutableStateOf(true)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                if (showDialog) {
                    EditSensorFieldDialog(
                        title = app.getString(R.string.edit_field),
                        viewModel = vm,
                        onDismissRequest = { showDialog = false }
                    )
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.uiState.value.selectedSensorType == SensorType.HR
        }
        composeTestRule.waitForIdle()

        // Mutate sensorType, viewSize, filter, showGraph, colWeight
        vm.onSensorTypeChanged(SensorType.POWER)
        vm.onViewSizeChanged(ViewSize.XLARGE)
        vm.onFilterConstantChanged(10.0)
        vm.onShowGraphChanged(true)
        vm.onColWeightChanged(1.5f)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.uiState.value.selectedSensorType == SensorType.POWER
        }
        composeTestRule.waitForIdle()

        // Click Cancel -> triggers discardChanges()
        composeTestRule.onNodeWithText(app.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        assertFalse("Cancel button must dismiss EditSensorFieldDialog", showDialog)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.uiState.value.selectedSensorType == SensorType.HR
        }

        val resetState = vm.uiState.value
        assertEquals(SensorType.HR, resetState.selectedSensorType)
        assertEquals(ViewSize.NORMAL, resetState.selectedViewSize)
        assertEquals(FilterType.INSTANTANEOUS, resetState.selectedFilterType)
        assertEquals(1.0, resetState.filterConstant, 0.001)
        assertFalse(resetState.showGraph)
        assertEquals(1.0f, resetState.colWeight, 0.001f)
    }

    @Test
    @Tst("TST-STB-040.2")
    fun onFilterConfigDismissed_beforeAsyncLoadCompletes_neverThrowsUninitializedPropertyAccessException() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trackingRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val banalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val neverCompleting = CompletableDeferred<SensorFieldConfig>()

        every { trackingRepo.getSensorFieldConfig(99L) } returns flow { emit(neverCompleting.await()) }
        every { trackingRepo.getSensorFieldConfigsForView(1L) } returns flowOf(emptyList())

        val vm = EditSensorFieldViewModel(
            application = app,
            trackingViewsRepository = trackingRepo,
            banalServiceRepository = banalRepo,
            activityType = ActivityType.BIKE_POWER,
            sensorFieldId = 99L,
            tabViewId = 1L,
            rowNr = 0,
            colNr = 0,
            tuningConfigFlow = flowOf(TuningConfig()),
            settingsDataStore = null
        )

        // Fire onFilterConfigDismissed() before initialConfig has loaded -> must not crash
        vm.onConfigureFilterClicked()
        vm.onFilterConfigDismissed()
        assertFalse(vm.uiState.value.showFilterConfigDialog)
    }

    @Test
    @Tst("TST-STB-040.2")
    fun dialogScopedViewModelStore_clearsEditSensorFieldViewModelAndCancelsCollectorsOnDismiss() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trackingRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val banalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val tuningFlow = kotlinx.coroutines.flow.MutableStateFlow(TuningConfig())
        val initial = sampleConfig(77L)
        every { trackingRepo.getSensorFieldConfig(77L) } returns flowOf(initial)
        every { trackingRepo.getSensorFieldConfigsForView(1L) } returns flowOf(listOf(initial))

        var editingFieldId by mutableStateOf<Long?>(77L)
        var capturedVm: EditSensorFieldViewModel? = null
        var disposed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                editingFieldId?.let { fieldId ->
                    val dialogOwner = androidx.compose.runtime.remember(fieldId) {
                        object : androidx.lifecycle.ViewModelStoreOwner {
                            override val viewModelStore: ViewModelStore = ViewModelStore()
                        }
                    }
                    androidx.compose.runtime.DisposableEffect(dialogOwner) {
                        onDispose {
                            dialogOwner.viewModelStore.clear()
                            disposed = true
                        }
                    }
                    val vm: EditSensorFieldViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                        viewModelStoreOwner = dialogOwner,
                        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                return EditSensorFieldViewModel(
                                    application = app,
                                    trackingViewsRepository = trackingRepo,
                                    banalServiceRepository = banalRepo,
                                    activityType = ActivityType.BIKE_POWER,
                                    sensorFieldId = fieldId,
                                    tabViewId = 1L,
                                    rowNr = -1,
                                    colNr = -1,
                                    tuningConfigFlow = tuningFlow,
                                    settingsDataStore = null
                                ) as T
                            }
                        },
                        key = "edit_field_$fieldId"
                    )
                    capturedVm = vm
                    EditSensorFieldDialog(
                        title = app.getString(R.string.edit_field),
                        viewModel = vm,
                        onDismissRequest = { editingFieldId = null }
                    )
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            capturedVm?.uiState?.value?.selectedSensorType == SensorType.HR
        }
        composeTestRule.waitForIdle()
        val firstVm = capturedVm!!
        assertTrue("Expected active collector while dialog is open", tuningFlow.subscriptionCount.value > 0)

        // Dismiss dialog -> DisposableEffect clears dialog-scoped ViewModelStore
        editingFieldId = null
        composeTestRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        assertTrue("Dialog-scoped ViewModelStore must be cleared on dismiss", disposed)
        assertEquals("Collectors must stop once dialog-scoped ViewModelStore clears", 0, tuningFlow.subscriptionCount.value)

        // Reopen same tile -> must create a brand-new EditSensorFieldViewModel instance
        editingFieldId = 77L
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            capturedVm != null && capturedVm !== firstVm
        }
        assertTrue("Reopening same tile must allocate a fresh EditSensorFieldViewModel", capturedVm !== firstVm)
    }

    @Test
    fun trackingTabGridContent_underWrappedContext_resolvesLocalActivityWithoutThrowing() {
        composeTestRule.setContent {
            val wrappedContext = ContextThemeWrapper(LocalContext.current, R.style.Theme_aTrainingTracker)
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalContext provides wrappedContext) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("TrackingTabGridContentRoot")
                    ) {
                        TrackingTabGridContent(
                            tabViewId = 1L,
                            screenMode = ScreenMode.TRACKING
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        ShadowLooper.idleMainLooper()

        val bitmap = composeTestRule.onNodeWithTag("TrackingTabGridContentRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered TrackingTabGridContent bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
    }
}
