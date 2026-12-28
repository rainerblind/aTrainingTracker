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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.app.Application
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ln

internal fun createMockBanalSensorHarness(
    initialSensors: Set<SensorType> = emptySet(),
    initialData: List<FilteredSensorData<*>> = emptyList()
): MockBanalSensorHarness {
    val activeSensorsFlow = MutableStateFlow(initialSensors)
    val filteredDataFlow = MutableStateFlow(initialData)
    val mockRepo = mockk<BANALServiceRepository>(relaxed = true)
    every { mockRepo.activeSensors } returns activeSensorsFlow
    every { mockRepo.allFilteredSensorData } returns filteredDataFlow
    return MockBanalSensorHarness(activeSensorsFlow, filteredDataFlow, mockRepo)
}

private val FIXED_TEST_DATE: LocalDate = LocalDate.of(2026, 6, 15)

internal fun createMorningHrvViewModel(
    application: Application,
    banalRepository: BANALServiceRepository,
    hrvRepository: HrvReadinessRepository,
    dispatcher: TestDispatcher
): MorningHrvCheckViewModel = MorningHrvCheckViewModel(
    application = application,
    banalServiceRepository = banalRepository,
    hrvReadinessRepository = hrvRepository,
    dispatcher = dispatcher,
    ioDispatcher = dispatcher,
    localDateProvider = { FIXED_TEST_DATE }
)

private suspend fun seedHistoricalSupineEcgDays(
    hrvRepository: HrvReadinessRepository,
    days: Int
) {
    val today = FIXED_TEST_DATE
    for (i in 1..days) {
        hrvRepository.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1731000000000L + i * 86_400_000L,
                dateIso = today.minusDays(i.toLong()).toString(),
                timezoneId = "UTC",
                restingHrBpm = 48,
                rmssdMs = 75.0,
                lnRmssd = ln(75.0),
                hrvScore100 = 86.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.verifyOpticalPpiNonStickyAndIsolatedPersistence(
    viewModel: MorningHrvCheckViewModel,
    hrvRepository: HrvReadinessRepository
) {
    advanceUntilIdle()
    seedHistoricalSupineEcgDays(hrvRepository, days = 14)

    viewModel.setPosture(HrvPosture.SUPINE)
    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(2)
    // First valid optical beat auto-starts STABILIZING; cancel once to verify READY optical->ECG non-stickiness
    viewModel.handleRrBeat(RrBeatEvent(1000L, 950.0, 1, ProtocolType.BLE, isOpticalPpi = true))
    assertTrue(viewModel.uiState.value.isOpticalPpiSession)
    viewModel.cancelMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
    viewModel.handleRrBeat(RrBeatEvent(1950L, 940.0, 2, ProtocolType.BLE, isOpticalPpi = false))
    assertFalse(
        "Switching to ECG strap in READY must immediately clear optical mode",
        viewModel.uiState.value.isOpticalPpiSession
    )

    viewModel.startMeasurement()
    advanceTimeBy(500L)
    viewModel.handleRrBeat(RrBeatEvent(2000L, 950.0, 3, ProtocolType.BLE, isOpticalPpi = true))
    assertTrue(viewModel.uiState.value.isOpticalPpiSession)
    viewModel.handleRrBeat(RrBeatEvent(2950L, 950.0, 4, ProtocolType.BLE, isOpticalPpi = false))
    assertFalse(
        "Switching to ECG strap in STABILIZING must immediately clear optical mode",
        viewModel.uiState.value.isOpticalPpiSession
    )

    advanceTimeBy(600L)
    assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
    var ts = 5000L
    for (i in 0 until 45) {
        ts += 950L
        val rr = if (i % 5 == 0) 952.0 else 950.0
        viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE, isOpticalPpi = true))
    }
    advanceTimeBy(2500L)
    advanceUntilIdle()
    verifyOpticalPpiIsolatedCompletion(viewModel, hrvRepository)
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun TestScope.verifyOpticalPpiIsolatedCompletion(
    viewModel: MorningHrvCheckViewModel,
    hrvRepository: HrvReadinessRepository
) {
    val state = viewModel.uiState.value
    assertEquals(MorningHrvPhase.COMPLETED, state.phase)
    assertTrue(state.isOpticalPpiSession)
    assertEquals(
        "Optical PPI must bypass ECG quantized/smoothed false positives",
        HrvSignalQualityStatus.VALID,
        state.signalQualityStatus
    )
    assertEquals(HrvSensorModality.OPTICAL_PPI, state.computedEntry?.sensorModality)
    assertEquals(1, state.readinessResult?.n60d)
    assertEquals(ReadinessStatus.CALIBRATING, state.readinessResult?.status)

    val rowId = viewModel.saveReading()
    advanceUntilIdle()
    assertTrue(rowId > 0)
    val persisted = hrvRepository.getEntryById(rowId)
    assertEquals(HrvSensorModality.OPTICAL_PPI, persisted?.sensorModality)
    assertEquals(1, viewModel.uiState.value.readinessResult?.n60d)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifySensorAvailabilityTransitions(
    viewModel: MorningHrvCheckViewModel,
    harness: MockBanalSensorHarness
) {
    advanceUntilIdle()
    assertFalse(viewModel.uiState.value.isHrSensorAvailable)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
    assertFalse(viewModel.uiState.value.canStartMeasurement)

    verifyHrWithoutRrAndDisconnect(viewModel, harness)
    verifyRrReconnectAndMidMeasurementDisconnect(viewModel, harness)
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.verifyHrWithoutRrAndDisconnect(
    viewModel: MorningHrvCheckViewModel,
    harness: MockBanalSensorHarness
) {
    harness.activeSensors.value = setOf(SensorType.HR)
    harness.filteredData.value = listOf(
        FilteredSensorData(SensorType.HR, 58, "58", null, FilterType.INSTANTANEOUS, 1.0)
    )
    advanceUntilIdle()

    assertTrue(viewModel.uiState.value.isHrSensorAvailable)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertFalse(
        "HR BPM without live RR/PPI intervals must block startMeasurement",
        viewModel.uiState.value.canStartMeasurement
    )
    assertEquals(58, viewModel.uiState.value.currentHeartRateBpm)

    harness.filteredData.value = listOf(
        FilteredSensorData(SensorType.HR, 61, "61", null, FilterType.INSTANTANEOUS, 1.0)
    )
    advanceUntilIdle()
    assertEquals(61, viewModel.uiState.value.currentHeartRateBpm)

    viewModel.startMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)

    harness.activeSensors.value = emptySet()
    harness.filteredData.value = emptyList()
    advanceUntilIdle()

    assertFalse("Disconnect must clear isHrSensorAvailable", viewModel.uiState.value.isHrSensorAvailable)
    assertFalse("Disconnect must clear isRrStreamAvailable", viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
    assertFalse("Disconnect must disable canStartMeasurement", viewModel.uiState.value.canStartMeasurement)
    assertNull("Disconnect in READY must clear stale BPM", viewModel.uiState.value.currentHeartRateBpm)
    assertFalse(viewModel.uiState.value.isOpticalPpiSession)

    viewModel.startMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.verifyRrReconnectAndMidMeasurementDisconnect(
    viewModel: MorningHrvCheckViewModel,
    harness: MockBanalSensorHarness
) {
    harness.activeSensors.value = setOf(SensorType.HR, SensorType.RR_INTERVAL)
    advanceUntilIdle()
    assertTrue(viewModel.uiState.value.isHrSensorAvailable)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertFalse(viewModel.uiState.value.canStartMeasurement)

    viewModel.setStabilizationDurationSec(2)
    viewModel.setDurationSec(5)
    viewModel.handleRrBeat(RrBeatEvent(1000L, 980.0, 1, ProtocolType.BLE))
    assertTrue(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
    assertEquals(
        "ATT-10096: First valid RR beat auto-starts STABILIZING",
        MorningHrvPhase.STABILIZING,
        viewModel.uiState.value.phase
    )
    assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

    harness.activeSensors.value = emptySet()
    runCurrent()
    assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
    assertTrue(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

    viewModel.cancelMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
    assertFalse(viewModel.uiState.value.isHrSensorAvailable)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvSensorReadiness.NO_HR_SENSOR, viewModel.uiState.value.sensorReadiness)
    assertNull(viewModel.uiState.value.currentHeartRateBpm)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.verifyHrConnectedWithoutRrStalenessAndRecovery(
    viewModel: MorningHrvCheckViewModel
) {
    advanceUntilIdle()
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertFalse(viewModel.uiState.value.canStartMeasurement)
    assertEquals(59, viewModel.uiState.value.currentHeartRateBpm)

    viewModel.handleRrBeat(
        RrBeatEvent(
            1000L,
            960.0,
            1,
            ProtocolType.BLE,
            artifactFlag = RrBeatEvent.ARTIFACT_GAP,
            isOpticalPpi = true
        )
    )
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertFalse(viewModel.uiState.value.canStartMeasurement)
    assertFalse(viewModel.uiState.value.isOpticalPpiSession)

    viewModel.setWellnessTogglesForTesting(enableMorningSleepAndWellness = true)
    val rowId = viewModel.saveStandaloneWellness()
    advanceUntilIdle()
    assertTrue("Standalone wellness must save in HR_CONNECTED_NO_RR", rowId > 0)
    assertTrue(viewModel.uiState.value.isWellnessSaved)

    viewModel.handleRrBeat(
        RrBeatEvent(
            2000L,
            950.0,
            2,
            ProtocolType.BLE,
            artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
            isOpticalPpi = true
        )
    )
    assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
    assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
    assertTrue(viewModel.uiState.value.isOpticalPpiSession)

    // Cancel initial auto-start to verify READY-state staleness expiry & recovery without re-auto-starting
    viewModel.cancelMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)
    assertTrue(viewModel.uiState.value.canStartMeasurement)

    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 1L)
    advanceUntilIdle()
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertTrue(viewModel.uiState.value.isHrSensorAvailable)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertFalse(viewModel.uiState.value.canStartMeasurement)
    assertFalse("Stale RR in READY clears optical PPI guidance", viewModel.uiState.value.isOpticalPpiSession)

    viewModel.startMeasurement()
    assertEquals(MorningHrvPhase.READY, viewModel.uiState.value.phase)

    viewModel.handleRrBeat(RrBeatEvent(8000L, 940.0, 3, ProtocolType.BLE, isOpticalPpi = true))
    assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
    assertEquals("Post-cancel RR recovery must NOT auto-start a second time", MorningHrvPhase.READY, viewModel.uiState.value.phase)
    assertTrue(viewModel.uiState.value.canStartMeasurement)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyMidMeasurementRrDropoutAndRecovery(
    viewModel: MorningHrvCheckViewModel
) {
    advanceUntilIdle()
    viewModel.setStabilizationDurationSec(8)
    viewModel.setDurationSec(10)
    viewModel.handleRrBeat(RrBeatEvent(1000L, 1000.0, 1, ProtocolType.BLE))
    viewModel.startMeasurement()
    assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
    assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
    assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)
    assertTrue(
        "RR stall during STABILIZING must surface live signal-lost guidance",
        viewModel.uiState.value.isRrSignalLostDuringMeasurement
    )
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)

    viewModel.handleRrBeat(RrBeatEvent(6500L, 990.0, 2, ProtocolType.BLE))
    assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

    advanceTimeBy(3000L)
    assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
    viewModel.handleRrBeat(RrBeatEvent(9500L, 980.0, 3, ProtocolType.BLE))
    assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)

    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 100L)
    assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)
    assertTrue(
        "RR stall during MEASURING must surface live signal-lost guidance",
        viewModel.uiState.value.isRrSignalLostDuringMeasurement
    )

    viewModel.handleRrBeat(RrBeatEvent(15000L, 985.0, 4, ProtocolType.BLE))
    assertFalse(viewModel.uiState.value.isRrSignalLostDuringMeasurement)
    viewModel.cancelMeasurement()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyMidMeasurementDisconnectZeroBeatReset(
    viewModel: MorningHrvCheckViewModel,
    harness: MockBanalSensorHarness
) {
    advanceUntilIdle()
    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(2)
    viewModel.handleRrBeat(RrBeatEvent(1000L, 960.0, 1, ProtocolType.BLE, isOpticalPpi = true))
    assertTrue(viewModel.uiState.value.isHrSensorAvailable)
    assertTrue(viewModel.uiState.value.isOpticalPpiSession)
    assertEquals(63, viewModel.uiState.value.currentHeartRateBpm)

    viewModel.startMeasurement()
    advanceTimeBy(1001L)
    assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

    harness.activeSensors.value = emptySet()
    advanceUntilIdle()
    assertFalse(viewModel.uiState.value.isHrSensorAvailable)

    advanceTimeBy(2500L)
    advanceUntilIdle()
    val state = viewModel.uiState.value
    assertEquals(MorningHrvPhase.READY, state.phase)
    assertEquals("remainingSec must reset to 0 on 0-beat completion", 0, state.remainingSec)
    assertNull("Stale pre-disconnect BPM must clear on 0-beat completion", state.currentHeartRateBpm)
    assertFalse("Stale optical PPI flag must clear on 0-beat completion", state.isOpticalPpiSession)
    assertFalse(state.isHrSensorAvailable)
    assertFalse(state.canStartMeasurement)
    assertEquals(R.string.morning_hrv_error_no_rr, state.errorMessageResId)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyConcurrentRrBeatBurstAndGenerationGuard(
    viewModel: MorningHrvCheckViewModel
) {
    advanceUntilIdle()
    runConcurrentRrBeatBurst(viewModel, threadCount = 8, beatsPerThread = 25)

    assertEquals(MorningHrvSensorReadiness.RR_READY, viewModel.uiState.value.sensorReadiness)
    assertTrue(viewModel.uiState.value.isRrStreamAvailable)
    assertEquals(MorningHrvPhase.STABILIZING, viewModel.uiState.value.phase)

    // Cancel initial auto-start to exercise READY-state staleness watchdog & generation guard
    viewModel.cancelMeasurement()
    assertTrue(viewModel.uiState.value.canStartMeasurement)

    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS - 500L)
    viewModel.handleRrBeat(RrBeatEvent(20_000L, 960.0, 999, ProtocolType.BLE))
    advanceTimeBy(1_000L)
    assertEquals(
        "Stale prior-generation watchdog must never clobber a newer beat's RR_READY state",
        MorningHrvSensorReadiness.RR_READY,
        viewModel.uiState.value.sensorReadiness
    )
    assertTrue(viewModel.uiState.value.isRrStreamAvailable)

    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS)
    assertEquals(MorningHrvSensorReadiness.HR_CONNECTED_NO_RR, viewModel.uiState.value.sensorReadiness)
    assertFalse(viewModel.uiState.value.isRrStreamAvailable)
    assertFalse(viewModel.uiState.value.canStartMeasurement)

    viewModel.handleRrBeat(RrBeatEvent(30_000L, 960.0, 1000, ProtocolType.BLE))
    viewModel.onCleared()
    advanceTimeBy(MorningHrvCheckViewModel.RR_STREAM_STALE_TIMEOUT_MS + 1000L)
}

private fun runConcurrentRrBeatBurst(
    viewModel: MorningHrvCheckViewModel,
    threadCount: Int,
    beatsPerThread: Int
) {
    val startLatch = CountDownLatch(1)
    val doneLatch = CountDownLatch(threadCount)
    val errors = CopyOnWriteArrayList<Throwable>()

    val workers = (0 until threadCount).map { t ->
        Thread {
            try {
                startLatch.await()
                for (i in 0 until beatsPerThread) {
                    viewModel.handleRrBeat(
                        RrBeatEvent(
                            beatTimestampMs = 10_000L + t * 1000L + i * 10L,
                            rrMs = 950.0 + (i % 5) * 5.0,
                            rawCounter = t * beatsPerThread + i,
                            protocol = ProtocolType.BLE
                        )
                    )
                }
            } catch (e: Throwable) {
                errors.add(e)
            } finally {
                doneLatch.countDown()
            }
        }.also { it.start() }
    }
    startLatch.countDown()
    assertTrue("Worker threads must complete within timeout", doneLatch.await(10, TimeUnit.SECONDS))
    workers.forEach { it.join(1000) }
    assertTrue("Concurrent handleRrBeat() must throw zero exceptions: $errors", errors.isEmpty())
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyLiveArtifactWarmupExactThreshold(
    viewModel: MorningHrvCheckViewModel
) {
    viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(30)
    viewModel.startMeasurement()
    advanceTimeBy(1001L)
    assertEquals(MorningHrvPhase.MEASURING, viewModel.uiState.value.phase)

    var ts = 1000L
    for (i in 0 until 24) {
        ts += 1000L
        val flag = if (i == 8 || i == 9) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
        assertFalse(
            "Live highArtifactWarning must remain suppressed during warmup (raw beats=${i + 1})",
            viewModel.uiState.value.highArtifactWarning
        )
    }
    assertTrue(
        "Live artifact rate should still be computed during warmup once lookahead passes",
        (viewModel.uiState.value.artifactRatePct ?: 0.0) > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT
    )

    ts += 1000L
    viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, 24, ProtocolType.BLE))
    assertTrue(
        "Live highArtifactWarning must trigger at exact boundary (20 evaluated, 2 artifacts)",
        viewModel.uiState.value.highArtifactWarning
    )

    for (i in 25 until 45) {
        ts += 1000L
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE))
    }
    assertFalse(
        "Live highArtifactWarning must clear once cumulative rate drops to <= 5.0%",
        viewModel.uiState.value.highArtifactWarning
    )
    viewModel.cancelMeasurement()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyLiveArtifactWarmupSingleAndPostOutliers(
    viewModel: MorningHrvCheckViewModel
) {
    viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(30)
    viewModel.startMeasurement()
    advanceTimeBy(1001L)

    var ts = 1000L
    for (i in 0 until 25) {
        ts += 1000L
        val flag = if (i == 7) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
        assertFalse(
            "Single early artifact must never trigger highArtifactWarning (beat=$i)",
            viewModel.uiState.value.highArtifactWarning
        )
    }

    for (i in 25 until 35) {
        val rr = if (i == 26 || i == 28) 1420.0 else 1000.0
        ts += rr.toLong()
        viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
    }
    assertTrue(
        "Post-warmup sustained artifacts (> 5.0%, >= 20 evaluated, >= 2 artifacts) must raise warning",
        viewModel.uiState.value.highArtifactWarning
    )
    viewModel.cancelMeasurement()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.verifyLiveArtifactWarmupPreservesFinalVerdict(
    shortVm: MorningHrvCheckViewModel,
    fullVm: MorningHrvCheckViewModel
) {
    shortVm.setStabilizationDurationSec(1)
    shortVm.setDurationSec(2)
    shortVm.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
    if (shortVm.uiState.value.phase == MorningHrvPhase.READY) {
        shortVm.startMeasurement()
    }
    advanceTimeBy(1001L)

    var ts = 1000L
    for (i in 0 until 14) {
        ts += 1000L
        val flag = if (i == 4 || i == 6) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
        shortVm.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
        assertFalse("Warmup must suppress live warning", shortVm.uiState.value.highArtifactWarning)
    }

    advanceTimeBy(2500L)
    runCurrent()
    assertEquals(MorningHrvPhase.EXTENDING, shortVm.uiState.value.phase)
    shortVm.finishExtensionNow()
    advanceUntilIdle()
    val shortCompleted = shortVm.uiState.value
    assertEquals(MorningHrvPhase.COMPLETED, shortCompleted.phase)
    assertTrue("Final verdict must flag highArtifactWarning", shortCompleted.highArtifactWarning)
    assertTrue((shortCompleted.artifactRatePct ?: 0.0) > MorningHrvCheckViewModel.ARTIFACT_THRESHOLD_PCT)
    assertEquals(HrvSignalQualityStatus.INSUFFICIENT_DATA, shortCompleted.signalQualityStatus)

    fullVm.setStabilizationDurationSec(1)
    fullVm.setDurationSec(2)
    fullVm.handleRrBeat(RrBeatEvent(500L, 980.0, 0, ProtocolType.BLE))
    if (fullVm.uiState.value.phase == MorningHrvPhase.READY) {
        fullVm.startMeasurement()
    }
    advanceTimeBy(1001L)

    val rsaPattern = listOf(960.0, 990.0, 1020.0, 1040.0, 1010.0, 980.0)
    ts = 1000L
    for (i in 0 until 45) {
        val rr = if (i == 8) 1280.0 else rsaPattern[i % rsaPattern.size]
        ts += rr.toLong()
        fullVm.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
        assertFalse("Early RSA outlier must not flash warning (beat=$i)", fullVm.uiState.value.highArtifactWarning)
    }

    advanceTimeBy(2500L)
    advanceUntilIdle()
    val fullCompleted = fullVm.uiState.value
    assertEquals(MorningHrvPhase.COMPLETED, fullCompleted.phase)
    assertFalse("Clean full session must complete without warning", fullCompleted.highArtifactWarning)
    assertEquals(HrvSignalQualityStatus.VALID, fullCompleted.signalQualityStatus)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.verifyCancelAndResetClearsArtifactState(
    viewModel: MorningHrvCheckViewModel
) {
    viewModel.handleRrBeat(RrBeatEvent(500L, 1000.0, 0, ProtocolType.BLE))
    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(30)
    viewModel.startMeasurement()
    advanceTimeBy(1001L)

    var ts = 1000L
    for (i in 0 until 25) {
        ts += 1000L
        val flag = if (i == 8 || i == 9) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
    }
    assertTrue(viewModel.uiState.value.highArtifactWarning)
    assertNotNull(viewModel.uiState.value.artifactRatePct)

    viewModel.cancelMeasurement()
    val afterCancel = viewModel.uiState.value
    assertEquals(MorningHrvPhase.READY, afterCancel.phase)
    assertFalse("cancelMeasurement() must clear highArtifactWarning", afterCancel.highArtifactWarning)
    assertNull("cancelMeasurement() must clear artifactRatePct", afterCancel.artifactRatePct)
    assertNull(afterCancel.computedEntry)
    assertNull(afterCancel.readinessResult)
    assertFalse(afterCancel.isSaved)

    viewModel.setDurationSec(2)
    viewModel.startMeasurement()
    advanceTimeBy(1001L)
    for (i in 0 until 4) {
        ts += 1000L
        val flag = if (i == 2) RrBeatEvent.ARTIFACT_GAP else RrBeatEvent.ARTIFACT_NORMAL
        viewModel.handleRrBeat(RrBeatEvent(ts, 1000.0, i, ProtocolType.BLE, artifactFlag = flag))
    }
    advanceTimeBy(2500L)
    runCurrent()
    assertEquals(MorningHrvPhase.EXTENDING, viewModel.uiState.value.phase)
    viewModel.finishExtensionNow()
    advanceUntilIdle()
    assertEquals(MorningHrvPhase.COMPLETED, viewModel.uiState.value.phase)
    assertTrue(viewModel.uiState.value.highArtifactWarning)
    assertNotNull(viewModel.uiState.value.computedEntry)

    viewModel.discardReading()
    val afterDiscard = viewModel.uiState.value
    assertEquals(MorningHrvPhase.READY, afterDiscard.phase)
    assertFalse("discardReading() must clear highArtifactWarning", afterDiscard.highArtifactWarning)
    assertNull("discardReading() must clear artifactRatePct", afterDiscard.artifactRatePct)
    assertNull("discardReading() must clear computedEntry", afterDiscard.computedEntry)
    assertNull("discardReading() must clear readinessResult", afterDiscard.readinessResult)
    assertFalse("discardReading() must clear isSaved", afterDiscard.isSaved)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.verifyAlcoholPortionsToggleAndPersistence(
    viewModel: MorningHrvCheckViewModel,
    hrvRepository: HrvReadinessRepository
) {
    viewModel.setWellnessTogglesForTesting(
        enableMorningSleepAndWellness = true,
        enableContextTags = true
    )

    assertNull(viewModel.uiState.value.alcoholPortions)
    assertNull(viewModel.uiState.value.effectiveAlcoholPortions)
    viewModel.setAlcoholPortions(3)
    assertNull(
        "setAlcoholPortions must be ignored while Alcohol is unselected",
        viewModel.uiState.value.alcoholPortions
    )

    viewModel.toggleContextTag("Alcohol")
    assertTrue(viewModel.uiState.value.selectedContextTags.contains("Alcohol"))
    assertEquals(1, viewModel.uiState.value.alcoholPortions)
    assertEquals(1, viewModel.uiState.value.effectiveAlcoholPortions)

    viewModel.setAlcoholPortions(2)
    viewModel.toggleContextTag("Travel")
    assertEquals(2, viewModel.uiState.value.alcoholPortions)

    val standaloneId = viewModel.saveStandaloneWellness()
    advanceUntilIdle()
    val persistedStandalone = hrvRepository.getEntryById(standaloneId)
    assertNotNull(persistedStandalone)
    assertEquals("Alcohol:2,Travel", persistedStandalone!!.contextTags)
    assertEquals(2, persistedStandalone.alcoholPortions)

    viewModel.setAlcoholPortions(9)
    assertEquals(4, viewModel.uiState.value.alcoholPortions)
    viewModel.setAlcoholPortions(0)
    assertEquals(1, viewModel.uiState.value.alcoholPortions)
    viewModel.setAlcoholPortions(4)

    viewModel.toggleContextTag("Alcohol")
    assertFalse(viewModel.uiState.value.selectedContextTags.contains("Alcohol"))
    assertNull(viewModel.uiState.value.alcoholPortions)
    assertNull(viewModel.uiState.value.effectiveAlcoholPortions)

    viewModel.setWellnessTogglesForTesting(
        enableMorningSleepAndWellness = true,
        enableContextTags = true
    )
    val clearedId = viewModel.saveStandaloneWellness()
    advanceUntilIdle()
    val persistedCleared = hrvRepository.getEntryById(clearedId)
    assertEquals("Travel", persistedCleared!!.contextTags)
    assertNull(persistedCleared.alcoholPortions)

    viewModel.toggleContextTag("Alcohol")
    assertEquals("Re-selecting Alcohol must default back to 1", 1, viewModel.uiState.value.alcoholPortions)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.verifyAutoSaveAndInPlaceAlcoholPortionsMerge(
    viewModel: MorningHrvCheckViewModel,
    hrvRepository: HrvReadinessRepository
) {
    viewModel.setWellnessTogglesForTesting(
        enableMorningSleepAndWellness = true,
        enableContextTags = true
    )

    viewModel.setStabilizationDurationSec(1)
    viewModel.setDurationSec(2)
    viewModel.handleRrBeat(RrBeatEvent(500L, 950.0, 0, ProtocolType.BLE))
    viewModel.startMeasurement()
    advanceTimeBy(1001L)

    var ts = 1000L
    for (i in 0 until 32) {
        val rr = 920.0 + (i % 3) * 15.0
        ts += rr.toLong()
        viewModel.handleRrBeat(RrBeatEvent(ts, rr, i, ProtocolType.BLE))
    }
    viewModel.toggleContextTag("Alcohol")
    viewModel.setAlcoholPortions(4)

    advanceTimeBy(3000L)
    advanceUntilIdle()

    val autoSavedId = viewModel.uiState.value.savedEntryId
    assertNotNull("Clean completion must auto-save HRV row", autoSavedId)
    val autoSavedEntry = hrvRepository.getEntryById(autoSavedId!!)
    assertNotNull(autoSavedEntry)
    assertNull(
        "Auto-saved HRV row must leave contextTags null until wellness save is tapped",
        autoSavedEntry!!.contextTags
    )

    viewModel.setWellnessTogglesForTesting(
        enableMorningSleepAndWellness = true,
        enableContextTags = true
    )

    val mergedRowId = viewModel.saveStandaloneWellness()
    advanceUntilIdle()
    assertEquals("Wellness save must update the auto-saved HRV row in-place", autoSavedId, mergedRowId)
    assertEquals("In-place merge must leave exactly 1 row in DB", 1, hrvRepository.getAllEntries().size)

    val saved = hrvRepository.getEntryById(mergedRowId)
    assertNotNull(saved)
    assertEquals("Alcohol:4+", saved!!.contextTags)
    assertEquals(4, saved.alcoholPortions)
    assertTrue(saved.parsedContextTags.first().isPlus)
    assertNotNull("Merged row must preserve HRV rMSSD", saved.rmssdMs)
    assertEquals("Alcohol:4+", viewModel.uiState.value.computedEntry?.contextTags)
}
