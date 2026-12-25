package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.exp

/**
 * Unit tests for [PowerPhysiologyCalculator] verifying `REQ-UI-399` / `TST-UI-362`:
 * - 2-point work-time solver ($W = CP \cdot t + W'$)
 * - Skiba 1-Hz $W'_{\text{bal}}$ depletion ($P > CP$), zero floor, and exponential reconstitution ($P \le CP$)
 * - Series evaluation and empty-tank warning ($< 10\%$).
 */
// Linked test specs: TST-UI-363, TST-UI-459, TST-WKO-039, TST-WKO-039.1, TST-WKO-039.2
class PowerPhysiologyCalculatorTest {

    @Test
    fun estimateCpAndWPrime_solvesTwoPointWorkTimeModelAccurately() {
        // 3 min (180s) at 420W -> W1 = 75,600 J
        // 12 min (720s) at 320W -> W2 = 230,400 J
        // CP = (230,400 - 75,600) / (720 - 180) = 154,800 / 540 = 286.6667 W (287 W)
        // W' = 75,600 - 286.6667 * 180 = 24,000 J = 24.0 kJ
        val estimate = PowerPhysiologyCalculator.estimateCpAndWPrime(
            p1Watts = 420.0,
            t1Seconds = 180,
            p2Watts = 320.0,
            t2Seconds = 720
        )
        assertNotNull(estimate)
        assertEquals(286.6667, estimate!!.cpWatts, 0.01)
        assertEquals(287, estimate.cpWattsRounded)
        assertEquals(24000.0, estimate.wPrimeJoules, 1.0)
        assertEquals(24.0, estimate.wPrimeKj, 0.01)
    }

    @Test
    fun estimateCpAndWPrime_handlesReversedDurationOrderAndRejectsInvalidInputs() {
        val reversed = PowerPhysiologyCalculator.estimateCpAndWPrime(
            p1Watts = 320.0,
            t1Seconds = 720,
            p2Watts = 420.0,
            t2Seconds = 180
        )
        assertNotNull(reversed)
        assertEquals(24.0, reversed!!.wPrimeKj, 0.01)

        // Invalid: longer duration has higher power than shorter duration -> negative W'
        assertNull(PowerPhysiologyCalculator.estimateCpAndWPrime(300.0, 180, 350.0, 720))
        // Invalid: identical durations
        assertNull(PowerPhysiologyCalculator.estimateCpAndWPrime(400.0, 180, 300.0, 180))
        // Invalid: non-positive power or duration
        assertNull(PowerPhysiologyCalculator.estimateCpAndWPrime(0.0, 180, 300.0, 720))
        assertNull(PowerPhysiologyCalculator.estimateCpAndWPrime(400.0, -10, 300.0, 720))
    }

    @Test
    fun stepWPrimeBalanceJoules_depletesLinearlyAboveCpAndRechargesExponentiallyBelowCp() {
        val cp = 300.0
        val wPrimeJ = 20_000.0
        var bal = wPrimeJ

        // 100 seconds at 400W (100W above CP -> 10,000 J expended)
        repeat(100) {
            bal = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(bal, 400.0, cp, wPrimeJ, 1.0)
        }
        assertEquals(10_000.0, bal, 1e-6)

        // 100 seconds recovery at 200W (DCP = 100W -> tau = 546 * exp(-1.0) + 316)
        val expectedTau = 546.0 * exp(-1.0) + 316.0
        assertEquals(expectedTau, PowerPhysiologyCalculator.calculateSkibaTauSeconds(200.0, cp), 1e-6)

        repeat(100) {
            bal = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(bal, 200.0, cp, wPrimeJ, 1.0)
        }
        val expectedRecharged = wPrimeJ - (wPrimeJ - 10_000.0) * exp(-100.0 / expectedTau)
        assertEquals(expectedRecharged, bal, 1e-3)
    }

    @Test
    fun stepWPrimeBalanceJoules_clampsAtZeroUnderExcessiveSupraCpEffort() {
        val cp = 300.0
        val wPrimeJ = 20_000.0
        var bal = wPrimeJ

        // 300 seconds at 400W (30,000 J demand > 20,000 J capacity)
        repeat(300) {
            bal = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(bal, 400.0, cp, wPrimeJ, 1.0)
        }
        assertEquals(0.0, bal, 1e-9)
    }

    @Test
    fun computeWPrimeBalanceSeries_calculatesMinPctAndEmptyTankWarning() {
        // CP = 300W, W' = 20.0 kJ.
        // 185s at 400W expends 18.5 kJ -> min W'bal = 1.5 kJ (7.5% < 10% -> empty tank warning true)
        val samples = List(185) { 400.0 } + List(15) { 200.0 }
        val result = PowerPhysiologyCalculator.computeWPrimeBalanceSeries(
            powerSamplesWatts = samples,
            cpWatts = 300.0,
            wPrimeKj = 20.0
        )
        assertEquals(200, result.seriesKj.size)
        assertNotNull(result.minWPrimeBalKj)
        assertEquals(1.5, result.minWPrimeBalKj!!, 0.01)
        assertEquals(7.5, result.minWPrimeBalPct!!, 0.05)
        assertTrue(result.isEmptyTankWarning)

        // Moderate effort: 50s at 400W -> min W'bal = 15.0 kJ (75% >= 10% -> empty tank warning false)
        val moderate = PowerPhysiologyCalculator.computeWPrimeBalanceSeries(
            powerSamplesWatts = List(50) { 400.0 },
            cpWatts = 300.0,
            wPrimeKj = 20.0
        )
        assertEquals(15.0, moderate.minWPrimeBalKj!!, 0.01)
        assertEquals(75.0, moderate.minWPrimeBalPct!!, 0.05)
        assertFalse(moderate.isEmptyTankWarning)
    }

    @Test
    fun calculateNormalizedPower_and_cyclingEfficiencyFactor_and_PwHrDecoupling() {
        // AC-1: H1 = 60s at 240W, HR = 150 bpm -> EF1 = 240 / 150 = 1.60 W/bpm
        //       H2 = 60s at 240W, HR = 160 bpm -> EF2 = 240 / 160 = 1.50 W/bpm
        //       Decoupling % = (1.60 - 1.50) / 1.60 * 100 = 6.25% (>= 5.0% -> High Drift)
        val powerStream = List(120) { 240.0 }
        val hrStream = List(60) { 150.0 } + List(60) { 160.0 }

        val np = PowerPhysiologyCalculator.calculateNormalizedPower(powerStream)
        assertNotNull(np)
        assertEquals(240.0, np!!, 1e-4)

        val result = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamplesWatts = powerStream,
            speedSamplesMps = emptyList(),
            hrSamplesBpm = hrStream,
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        assertTrue(result.isPowerBased)
        assertNotNull(result.efficiencyFactor)
        // Full-session NP = 240W, Avg HR = 155 bpm -> EF = 240 / 155 = 1.548387 W/bpm
        assertEquals(240.0 / 155.0, result.efficiencyFactor!!, 1e-4)
        assertEquals(1.60, result.efFirstHalf!!, 1e-4)
        assertEquals(1.50, result.efSecondHalf!!, 1e-4)
        assertEquals(6.25, result.decouplingPct!!, 1e-4)
        assertTrue(result.isHighDrift)
    }

    @Test
    fun computeAerobicEfficiencyAndDecoupling_runningPaHrCoupledResponseAndEdgeCases() {
        // AC-2: Running without power:
        // H1 = 60s at 3.5 m/s (210 m/min), HR = 150 bpm -> EF1 = 210 / 150 = 1.40 m/min/bpm
        // H2 = 60s at 3.5 m/s (210 m/min), HR = 153 bpm -> EF2 = 210 / 153 = 1.372549 m/min/bpm
        // Decoupling % = (1.40 - 1.372549) / 1.40 * 100 = 1.96078% (< 5.0% -> Coupled)
        val speedStream = List(120) { 3.5 }
        val hrStream = List(60) { 150.0 } + List(60) { 153.0 }

        val result = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamplesWatts = emptyList(),
            speedSamplesMps = speedStream,
            hrSamplesBpm = hrStream,
            bSportType = com.atrainingtracker.banalservice.BSportType.RUN
        )
        assertFalse(result.isPowerBased)
        assertEquals(1.40, result.efFirstHalf!!, 1e-4)
        assertEquals(210.0 / 153.0, result.efSecondHalf!!, 1e-4)
        assertEquals((3.0 / 153.0) * 100.0, result.decouplingPct!!, 1e-4)
        assertFalse(result.isHighDrift)

        // Missing HR returns null EF and decoupling safely
        val noHr = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamplesWatts = List(30) { 250.0 },
            speedSamplesMps = emptyList(),
            hrSamplesBpm = emptyList(),
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        assertNull(noHr.efficiencyFactor)
        assertNull(noHr.decouplingPct)
        assertFalse(noHr.isHighDrift)
    }

    @Test
    fun computePowerTrainingMetrics_steadyAndVariablePower_matchesCogganFormulas() {
        // TST-MIG-049 (REQ-MIG-039.1): 1 hour (3600s) steady at 250W, FTP = 250W, weight = 75.0kg
        val steady1Hour = List(3600) { 250.0 }
        val steadyResult = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = steady1Hour,
            activeTimeSeconds = 3600,
            ftpWatts = 250.0,
            athleteWeightKg = 75.0
        )
        assertEquals(250.0, steadyResult.normalizedPowerWatts!!, 1e-4)
        assertEquals(250.0, steadyResult.avgPowerWatts!!, 1e-4)
        assertEquals(250.0, steadyResult.maxPowerWatts!!, 1e-4)
        assertEquals(1.00, steadyResult.variabilityIndex!!, 1e-4)
        assertEquals(1.00, steadyResult.intensityFactor!!, 1e-4)
        assertEquals(100.0, steadyResult.tss!!, 1e-4)
        assertEquals(900.0, steadyResult.workKj!!, 1e-4)
        assertEquals(250.0 / 75.0, steadyResult.avgPowerToWeight!!, 1e-4)
        assertEquals(250.0 / 75.0, steadyResult.maxPowerToWeight!!, 1e-4)
        assertEquals(250.0 / 75.0, steadyResult.npPowerToWeight!!, 1e-4)

        // Variable interval workout: 30s at 300W + 30s at 100W (Avg = 200W, NP > 200W, VI > 1.0)
        val variableStream = List(30) { 300.0 } + List(30) { 100.0 }
        val varResult = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = variableStream,
            activeTimeSeconds = 60,
            ftpWatts = 250.0,
            athleteWeightKg = 70.0
        )
        assertEquals(200.0, varResult.avgPowerWatts!!, 1e-4)
        assertEquals(300.0, varResult.maxPowerWatts!!, 1e-4)
        assertTrue(varResult.normalizedPowerWatts!! > 200.0)
        assertTrue(varResult.variabilityIndex!! > 1.0)
        assertEquals(12.0, varResult.workKj!!, 1e-4) // (30*300 + 30*100) / 1000 = 12.0 kJ

        // FIT session fallback seeds when sample stream is empty
        val fallbackResult = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = emptyList(),
            activeTimeSeconds = 1800,
            ftpWatts = 250.0,
            athleteWeightKg = 75.0,
            fallbackNpWatts = 225.0,
            fallbackIf = 0.90,
            fallbackTss = 40.5,
            fallbackWorkKj = 380.0
        )
        assertEquals(225.0, fallbackResult.normalizedPowerWatts!!, 1e-4)
        assertEquals(0.90, fallbackResult.intensityFactor!!, 1e-4)
        assertEquals(40.5, fallbackResult.tss!!, 1e-4)
        assertEquals(380.0, fallbackResult.workKj!!, 1e-4)
        assertEquals(225.0 / 75.0, fallbackResult.npPowerToWeight!!, 1e-4)

        // Empty stream with no fallbacks returns null fields safely
        val emptyResult = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = emptyList()
        )
        assertNull(emptyResult.normalizedPowerWatts)
        assertNull(emptyResult.intensityFactor)
        assertNull(emptyResult.tss)
        assertNull(emptyResult.workKj)
        assertNull(emptyResult.avgPowerToWeight)
    }

    @Test
    @Tst("TST-MIG-049", "TST-GEO-004.3")
    fun importAndHistoricalThresholdResolution_apiContractsAndDecomposedUnitsArePresent() {
        val dbManagerClass = Class.forName(
            "com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager"
        )
        assertTrue(
            "AthleteMetricsDatabaseManager must expose getEntryEffectiveAt",
            dbManagerClass.declaredMethods.any { it.name == "getEntryEffectiveAt" }
        )

        val settingsHelperClass = Class.forName(
            "com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper"
        )
        val settingsMethods = settingsHelperClass.declaredMethods.map { it.name }.toSet()
        assertTrue(settingsMethods.contains("resolveEffectiveFtpAt"))
        assertTrue(settingsMethods.contains("resolveEffectiveWeightKgAt"))

        val fitParserClass = Class.forName(
            "com.atrainingtracker.trainingtracker.migration.parsers.FitWorkoutParser"
        )
        assertNotNull(fitParserClass)
        val importEngineClass = Class.forName(
            "com.atrainingtracker.trainingtracker.migration.LegacyImportEngine"
        )
        assertNotNull(importEngineClass)

        val bikePowerSensors = ActivityType.getSensorTypeArray(ActivityType.BIKE_POWER, null).toSet()
        val requiredSensors = listOf(
            SensorType.POWER,
            SensorType.NORMALIZED_POWER,
            SensorType.INTENSITY_FACTOR,
            SensorType.TSS,
            SensorType.WORK_KJ,
            SensorType.POWER_TO_WEIGHT
        )
        for (sensor in requiredSensors) {
            assertTrue("ActivityType.BIKE_POWER must expose $sensor", bikePowerSensors.contains(sensor))
        }

        // Verify decomposed internal calculation units back PowerPhysiologyCalculator cleanly
        val metrics = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = List(60) { 250.0 },
            activeTimeSeconds = 3600,
            ftpWatts = 250.0,
            athleteWeightKg = 70.0
        )
        assertEquals(250.0, metrics.normalizedPowerWatts!!, 1e-4)
        assertEquals(1.0, metrics.intensityFactor!!, 1e-4)
        assertEquals(100.0, metrics.tss!!, 1e-4)
        assertEquals(15.0, metrics.workKj!!, 1e-4)
        assertEquals(250.0 / 70.0, metrics.avgPowerToWeight!!, 1e-4)
    }

    @Test
    fun calculateHrTssAndResolveWorkoutTrainingLoad_followThreeTierHierarchy() {
        // TST-UI-364 (REQ-UI-401.1)
        // 1 hour (3600s) at HR_r = 0.85 (hrRest = 50, hrMax = 190 -> hrAvg = 50 + 0.85 * 140 = 169 bpm) -> hrTSS = 100.0
        val hrTss1hAtThreshold = PowerPhysiologyCalculator.calculateHrTss(
            activeTimeSeconds = 3600.0,
            avgHrBpm = 169.0,
            hrRestBpm = 50.0,
            hrMaxBpm = 190.0
        )
        assertNotNull(hrTss1hAtThreshold)
        assertEquals(100.0, hrTss1hAtThreshold!!, 1e-4)

        // Easy recovery run: HR_r = 0.60 (hrAvg = 50 + 0.60 * 140 = 134 bpm) for 1 hour -> < 100 hrTSS
        val hrTssEasy = PowerPhysiologyCalculator.calculateHrTss(
            activeTimeSeconds = 3600.0,
            avgHrBpm = 134.0,
            hrRestBpm = 50.0,
            hrMaxBpm = 190.0
        )
        assertNotNull(hrTssEasy)
        assertTrue(hrTssEasy!! in 30.0..60.0)

        // Tier 1: Stored powerTss takes precedence
        val tier1Sample = WorkoutTrainingLoadSample(
            timestampMs = 1_760_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = 88.5,
            normalizedPowerWatts = 250.0,
            avgHrBpm = 169.0
        )
        assertEquals(88.5, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier1Sample, ftpWatts = 250.0), 1e-4)

        // Tier 2: Derived power TSS when powerTss is null
        val tier2Sample = WorkoutTrainingLoadSample(
            timestampMs = 1_760_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = null,
            normalizedPowerWatts = 250.0,
            avgHrBpm = 169.0
        )
        assertEquals(100.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier2Sample, ftpWatts = 250.0), 1e-4)

        // Tier 3: hrTSS fallback when no power data exists
        val tier3Sample = WorkoutTrainingLoadSample(
            timestampMs = 1_760_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = null,
            normalizedPowerWatts = null,
            avgPowerWatts = null,
            avgHrBpm = 169.0
        )
        assertEquals(
            100.0,
            PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(
                tier3Sample,
                ftpWatts = 250.0,
                hrRestBpm = 50.0,
                hrMaxBpm = 190.0
            ),
            1e-4
        )

        // Tier 4: TSS-normalized Session-RPE fallback when no power and no HR data exists (REQ-WKO-039 / TST-WKO-039)
        val tier4Sample = WorkoutTrainingLoadSample(
            timestampMs = 1_760_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = null,
            normalizedPowerWatts = null,
            avgPowerWatts = null,
            avgHrBpm = null,
            rpe = 7
        )
        // 1h @ RPE 7 -> 80.0 TSS (TSS-normalized per REQ-WKO-039.2)
        assertEquals(
            80.0,
            PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier4Sample),
            1e-4
        )
    }

    @Test
    @Tst("TST-WKO-039")
    fun calculateRpeTss_mapsAllTenBorgCr10LevelsScalesLinearlyAndGuardsInvalidInputs_tstWko039_2() {
        val expectedTssPerHour = mapOf(
            1 to 20.0,
            2 to 30.0,
            3 to 40.0,
            4 to 50.0,
            5 to 60.0,
            6 to 70.0,
            7 to 80.0,
            8 to 100.0,
            9 to 120.0,
            10 to 140.0
        )
        for ((rpe, tssPerHour) in expectedTssPerHour) {
            assertEquals("1h @ RPE $rpe", tssPerHour, PowerPhysiologyCalculator.calculateRpeTss(rpe, 3600.0), 1e-4)
            assertEquals("30m @ RPE $rpe", tssPerHour * 0.5, PowerPhysiologyCalculator.calculateRpeTss(rpe, 1800.0), 1e-4)
        }

        // Tier-4 resolution for 1h @ RPE 8 equals 100.0 TSS (calibrated to 1h @ FTP / LTHR)
        val rpe8Sample = WorkoutTrainingLoadSample(
            timestampMs = 1_760_000_000_000L,
            activeTimeSeconds = 3600,
            rpe = 8
        )
        assertEquals(100.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(rpe8Sample), 1e-4)

        // Out-of-range RPE or non-positive / non-finite durations return 0.0
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(0, 3600.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(-2, 3600.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(11, 3600.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(8, 0.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(8, -60.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(8, Double.NaN), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateRpeTss(8, Double.POSITIVE_INFINITY), 1e-4)

        // Strict REQ-WKO-038 invariant: Foster calculateSessionRpe remains untouched (7 * 60 = 420.0)
        assertEquals(420.0, PowerPhysiologyCalculator.calculateSessionRpe(7, 3600.0), 1e-4)
    }

    @Test
    fun calculateSessionRpe_computesFosterScoreCorrectly() {
        // RPE 7 for 60 min (3600s) -> 7 * 60 = 420.0
        assertEquals(420.0, PowerPhysiologyCalculator.calculateSessionRpe(7, 3600.0), 1e-4)

        // Invalid durations or out-of-range RPE scores return 0.0
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(7, 0.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(7, -60.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(0, 3600.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(11, 3600.0), 1e-4)
    }

    @Test
    @Tst("TST-WKO-039")
    fun computePerformanceManagementChart_computesCtlAtlTsbAcwrRampRateAndZones() {
        // TST-UI-364 (REQ-UI-401.1) & TST-WKO-039.1 (REQ-WKO-039.1)
        val dayMs = 86_400_000L
        val startDay = 20_000L
        val startMs = startDay * dayMs

        // 14 days of 100 TSS/day followed by 7 days of rest (0 TSS/day)
        val samples = (0 until 14).map { d ->
            WorkoutTrainingLoadSample(
                timestampMs = startMs + d * dayMs + 3600_000L,
                activeTimeSeconds = 3600,
                powerTss = 100.0
            )
        }
        val endMs = startMs + 20 * dayMs + 3600_000L

        val pmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = samples,
            nowMs = endMs
        )

        assertEquals(21, pmc.dailyPoints.size)

        // Day 0: TSB_0 = 0.0, CTL_0 = 100/42 = 2.38, ATL_0 = 100/7 = 14.29, C28_0 = 100/28 = 3.57 (< MIN_CHRONIC_LOAD_FOR_ACWR = 20.0)
        // -> active ACWR gated to null, rawAcwr populated (ATL / C28 = 4.0) for dashed Aufbauphase plotting
        val day0 = pmc.dailyPoints[0]
        assertEquals(0.0, day0.tsb, 1e-6)
        assertEquals(100.0 / 42.0, day0.ctl, 1e-6)
        assertEquals(100.0 / 7.0, day0.atl, 1e-6)
        assertEquals(100.0 / 28.0, day0.chronicLoad28d, 1e-6)
        assertEquals(day0.atl / day0.chronicLoad28d, day0.rawAcwr!!, 1e-6)
        assertNull("ACWR must be gated to null while chronicLoad28d < 20.0", day0.acwr)
        assertNull("ACWR zone must be null while chronicLoad28d < 20.0", day0.acwrZone)

        // Day 7: C28 >= 20.0 -> ACWR active (ATL / C28) and ramp > 8 CTL/wk -> aggressive ramp warning
        val day7 = pmc.dailyPoints[7]
        assertTrue(
            "Expected day 7 chronicLoad28d >= 20.0, got ${day7.chronicLoad28d}",
            day7.chronicLoad28d >= PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_ACWR
        )
        assertEquals(day7.atl / day7.chronicLoad28d, day7.acwr!!, 1e-4)
        assertEquals(day7.acwr, day7.rawAcwr!!, 1e-6)
        assertEquals(AcwrZone.DANGER_ZONE, day7.acwrZone)
        assertTrue(day7.rampRate7d > 8.0)
        assertTrue(day7.isAggressiveRampUp)
        assertEquals(TsbReadinessZone.HIGH_FATIGUE_RISK, day7.tsbZone)
        assertEquals(pmc.dailyPoints.last().chronicLoad28d, pmc.currentChronicLoad28d, 1e-6)

        // Verify zone classification helpers across all boundaries
        assertEquals(TsbReadinessZone.FRESH_RACE_READY, PowerPhysiologyCalculator.classifyTsbZone(12.0))
        assertEquals(TsbReadinessZone.NEUTRAL, PowerPhysiologyCalculator.classifyTsbZone(0.0))
        assertEquals(TsbReadinessZone.OPTIMAL_OVERLOAD, PowerPhysiologyCalculator.classifyTsbZone(-18.0))
        assertEquals(TsbReadinessZone.HIGH_FATIGUE_RISK, PowerPhysiologyCalculator.classifyTsbZone(-35.0))

        assertEquals(AcwrZone.UNDER_TRAINING, PowerPhysiologyCalculator.classifyAcwrZone(0.65))
        assertEquals(AcwrZone.UNDER_TRAINING, PowerPhysiologyCalculator.classifyAcwrZone(0.799))
        assertEquals(AcwrZone.SWEET_SPOT, PowerPhysiologyCalculator.classifyAcwrZone(0.80))
        assertEquals(AcwrZone.SWEET_SPOT, PowerPhysiologyCalculator.classifyAcwrZone(1.05))
        assertEquals(AcwrZone.SWEET_SPOT, PowerPhysiologyCalculator.classifyAcwrZone(1.30))
        assertEquals(AcwrZone.HIGH_LOAD_CAUTION, PowerPhysiologyCalculator.classifyAcwrZone(1.301))
        assertEquals(AcwrZone.HIGH_LOAD_CAUTION, PowerPhysiologyCalculator.classifyAcwrZone(1.50))
        assertEquals(AcwrZone.DANGER_ZONE, PowerPhysiologyCalculator.classifyAcwrZone(1.501))
    }

    @Test
    @Tst("TST-WKO-039")
    fun computePerformanceManagementChart_gatesAcwrStrictlyAtMinChronicLoad20AndExposesRawAcwr_tstWko039_1() {
        val dayMs = 86_400_000L
        val baseMs = 20_000L * dayMs + 3600_000L

        // 1. Exact rawAcwr floor boundary: C28 = 0.50 (<= 0.5) -> rawAcwr == null, acwr == null
        val tinyPmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(
                WorkoutTrainingLoadSample(
                    timestampMs = baseMs,
                    activeTimeSeconds = 1800,
                    powerTss = 0.50 * PowerPhysiologyCalculator.CHRONIC_ACWR_TAU_DAYS
                )
            ),
            nowMs = baseMs
        )
        assertEquals(0.50, tinyPmc.currentChronicLoad28d, 1e-6)
        assertNull("rawAcwr must be null when chronicLoad28d <= 0.5", tinyPmc.dailyPoints.last().rawAcwr)
        assertNull("currentAcwr must be null when chronicLoad28d <= 0.5", tinyPmc.currentAcwr)

        // 2. Just above rawAcwr floor: C28 = 0.51 (> 0.5, < 20.0) -> rawAcwr populated, active acwr null
        val aboveRawFloorPmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(
                WorkoutTrainingLoadSample(
                    timestampMs = baseMs,
                    activeTimeSeconds = 1800,
                    powerTss = 0.51 * PowerPhysiologyCalculator.CHRONIC_ACWR_TAU_DAYS
                )
            ),
            nowMs = baseMs
        )
        assertEquals(0.51, aboveRawFloorPmc.currentChronicLoad28d, 1e-4)
        assertEquals(
            aboveRawFloorPmc.currentAtl / aboveRawFloorPmc.currentChronicLoad28d,
            aboveRawFloorPmc.dailyPoints.last().rawAcwr!!,
            1e-4
        )
        assertNull("currentAcwr must be null while chronicLoad28d < 20.0", aboveRawFloorPmc.currentAcwr)
        assertNull("currentAcwrZone must be null while chronicLoad28d < 20.0", aboveRawFloorPmc.currentAcwrZone)

        // 3. Exact below-threshold boundary: C28 = 19.99 (< 20.0) -> rawAcwr populated, active acwr == null
        val belowSample = WorkoutTrainingLoadSample(
            timestampMs = baseMs,
            activeTimeSeconds = 3600,
            powerTss = 19.99 * PowerPhysiologyCalculator.CHRONIC_ACWR_TAU_DAYS
        )
        val belowPmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(belowSample),
            nowMs = baseMs
        )
        assertEquals(19.99, belowPmc.currentChronicLoad28d, 1e-4)
        assertEquals(belowPmc.currentAtl / belowPmc.currentChronicLoad28d, belowPmc.dailyPoints.last().rawAcwr!!, 1e-4)
        assertNull("currentAcwr must be null at C28=19.99", belowPmc.currentAcwr)
        assertNull("currentAcwrZone must be null at C28=19.99", belowPmc.currentAcwrZone)
        assertNull("daily acwr must be null at C28=19.99", belowPmc.dailyPoints.last().acwr)

        // 4. Exact threshold boundary: C28 = 20.0 (>= 20.0) -> acwr == atl / chronicLoad28d and zone classified
        val atThresholdSample = WorkoutTrainingLoadSample(
            timestampMs = baseMs,
            activeTimeSeconds = 3600,
            powerTss = 20.0 * PowerPhysiologyCalculator.CHRONIC_ACWR_TAU_DAYS
        )
        val atThresholdPmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(atThresholdSample),
            nowMs = baseMs
        )
        assertEquals(20.0, atThresholdPmc.currentChronicLoad28d, 1e-4)
        assertEquals(
            atThresholdPmc.currentAtl / atThresholdPmc.currentChronicLoad28d,
            atThresholdPmc.currentAcwr!!,
            1e-4
        )
        assertEquals(atThresholdPmc.currentAcwr, atThresholdPmc.dailyPoints.last().rawAcwr!!, 1e-6)
        assertEquals(AcwrZone.DANGER_ZONE, atThresholdPmc.currentAcwrZone)
    }

    @Test
    fun computePerformanceManagementChart_localTimezoneBucketsLateWorkoutIntoLocalCalendarDay() {
        // TST-PER-021.3 (REQ-PER-015.3)
        val berlinZone = ZoneId.of("Europe/Berlin")

        // 2026-07-15 00:30:00 CEST (UTC+2 in summer) -> 2026-07-14 22:30:00 UTC
        val localDateTime = LocalDateTime.of(2026, 7, 15, 0, 30, 0)
        val sampleMs = localDateTime.atZone(berlinZone).toInstant().toEpochMilli()
        val expectedLocalEpochDay = LocalDate.of(2026, 7, 15).toEpochDay()
        val utcEpochDay = Instant.ofEpochMilli(sampleMs).atZone(ZoneId.of("UTC")).toLocalDate().toEpochDay()

        assertEquals("UTC epoch day must be the prior day (2026-07-14)", expectedLocalEpochDay - 1L, utcEpochDay)

        val sample = WorkoutTrainingLoadSample(
            timestampMs = sampleMs,
            activeTimeSeconds = 3600,
            powerTss = 75.0
        )

        // Evaluate PMC using Europe/Berlin zone
        val pmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(sample),
            nowMs = sampleMs + 3600_000L,
            zoneId = berlinZone
        )

        assertEquals(1, pmc.dailyPoints.size)
        val point = pmc.dailyPoints.first()
        assertEquals("Sample must be bucketed into Europe/Berlin local calendar day (2026-07-15)", expectedLocalEpochDay, point.dayEpochIndex)
        assertEquals(75.0, point.dailyTss, 1e-4)

        // Test America/New_York (UTC-4 in summer): 2026-07-15 21:00:00 EDT -> 2026-07-16 01:00:00 UTC
        val nyZone = ZoneId.of("America/New_York")
        val nyLocalDt = LocalDateTime.of(2026, 7, 15, 21, 0, 0)
        val nySampleMs = nyLocalDt.atZone(nyZone).toInstant().toEpochMilli()
        val nyExpectedLocalEpochDay = LocalDate.of(2026, 7, 15).toEpochDay()
        val nyUtcEpochDay = Instant.ofEpochMilli(nySampleMs).atZone(ZoneId.of("UTC")).toLocalDate().toEpochDay()

        assertEquals("UTC epoch day must be the next day (2026-07-16)", nyExpectedLocalEpochDay + 1L, nyUtcEpochDay)

        val nySample = WorkoutTrainingLoadSample(
            timestampMs = nySampleMs,
            activeTimeSeconds = 3600,
            powerTss = 85.0
        )

        val nyPmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(nySample),
            nowMs = nySampleMs + 3600_000L,
            zoneId = nyZone
        )

        assertEquals(1, nyPmc.dailyPoints.size)
        assertEquals("Sample must be bucketed into America/New_York local calendar day (2026-07-15)", nyExpectedLocalEpochDay, nyPmc.dailyPoints.first().dayEpochIndex)
        assertEquals(85.0, nyPmc.dailyPoints.first().dailyTss, 1e-4)
    }

    /**
     * TST-MAP-070.4: Verifies that calculateNormalizedPower dynamically adapts its rolling window size
     * based on sampleIntervalSec, while preserving bit-parity for the default 1.0s interval.
     */
    @Test
    fun calculateNormalizedPower_scalesRollingWindowWithSampleInterval() {
        // Stream of varying power: alternating 200W and 300W blocks
        val baseStream = (0 until 60).map { if (it % 2 == 0) 200.0 else 300.0 }

        // Default 1.0s interval (30-sample window)
        val npDefault = PowerPhysiologyCalculator.calculateNormalizedPower(baseStream)
        val npExplicit1 = PowerPhysiologyCalculator.calculateNormalizedPower(baseStream, 1.0)
        assertNotNull(npDefault)
        assertEquals("Explicit 1.0s must match default", npDefault!!, npExplicit1!!, 1e-9)

        // 2.0s interval (windowSize = round(30 / 2.0) = 15 samples)
        val np2s = PowerPhysiologyCalculator.calculateNormalizedPower(baseStream, 2.0)
        assertNotNull(np2s)

        // 0.5s interval (windowSize = round(30 / 0.5) = 60 samples)
        val npHalfSec = PowerPhysiologyCalculator.calculateNormalizedPower(baseStream, 0.5)
        assertNotNull(npHalfSec)

        // Verify computePowerTrainingMetrics passes sampleIntervalSec through to NP and workKj
        val metrics = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            powerSamplesWatts = baseStream,
            ftpWatts = 250.0,
            activeTimeSeconds = 120,
            sampleIntervalSec = 2.0
        )
        assertNotNull(metrics.normalizedPowerWatts)
        assertEquals(np2s!!, metrics.normalizedPowerWatts!!, 1e-9)
        // Work kJ = (sum of watts * 2.0s) / 1000.0
        val expectedKj = baseStream.sum() * 2.0 / 1000.0
        assertEquals(expectedKj, metrics.workKj!!, 1e-4)
    }

    @Test
    fun computeWPrimeBalanceSeries_leadingNullsAndMidGapRecharge_exactNumericParity_TST_PRO_137_3() {
        val cp = 250.0
        val wPrimeKj = 20.0
        val samples = listOf(null, Double.NaN, 350.0, 350.0, null, -5.0, 200.0)
        val result = PowerPhysiologyCalculator.computeWPrimeBalanceSeries(samples, cp, wPrimeKj, 1.0)

        assertNull(result.seriesKj[0])
        assertNull(result.seriesKj[1])
        // Step 2: 20000 - (350 - 250)*1 = 19900 J = 19.9 kJ
        assertEquals(19.9f, result.seriesKj[2]!!, 1e-5f)
        // Step 3: 19900 - 100 = 19800 J = 19.8 kJ
        assertEquals(19.8f, result.seriesKj[3]!!, 1e-5f)
        // Step 4 & 5 (null / negative after start): recharge at 0 W
        var expectedJ = 19800.0
        expectedJ = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(expectedJ, 0.0, cp, 20_000.0, 1.0)
        assertEquals((expectedJ / 1000.0).toFloat(), result.seriesKj[4]!!, 1e-5f)
        expectedJ = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(expectedJ, 0.0, cp, 20_000.0, 1.0)
        assertEquals((expectedJ / 1000.0).toFloat(), result.seriesKj[5]!!, 1e-5f)
        expectedJ = PowerPhysiologyCalculator.stepWPrimeBalanceJoules(expectedJ, 200.0, cp, 20_000.0, 1.0)
        assertEquals((expectedJ / 1000.0).toFloat(), result.seriesKj[6]!!, 1e-5f)
        assertEquals(expectedJ / 1000.0, result.endWPrimeBalKj!!, 1e-9)
    }

    @Test
    fun computeAerobicEfficiencyAndDecoupling_powerVsSpeedAsymmetricPredicatesAndAggregators_TST_PRO_137_3() {
        val hr = listOf(140.0, 140.0, 150.0, 150.0)
        // Power allows 0.0 samples in paired set while speed strictly requires s > 0.0
        val powerWithZero = listOf(0.0, 200.0, 200.0, 200.0)
        val powerRes = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamplesWatts = powerWithZero,
            speedSamplesMps = emptyList(),
            hrSamplesBpm = hr,
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        assertTrue(powerRes.isPowerBased)
        val expectedNp = PowerPhysiologyCalculator.calculateNormalizedPower(powerWithZero)!!
        assertEquals(expectedNp / 145.0, powerRes.efficiencyFactor!!, 1e-9)

        // Speed branch on RUN ignores 0.0 m/s samples and uses mean aggregator
        val speedWithZero = listOf(0.0, 3.0, 3.0, 3.0, 3.0)
        val hrRun = listOf(130.0, 140.0, 140.0, 150.0, 150.0)
        val runRes = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamplesWatts = listOf(null, null, null, null, null),
            speedSamplesMps = speedWithZero,
            hrSamplesBpm = hrRun,
            bSportType = com.atrainingtracker.banalservice.BSportType.RUN
        )
        assertFalse(runRes.isPowerBased)
        assertEquals((3.0 * 60.0) / 145.0, runRes.efficiencyFactor!!, 1e-9)
        assertEquals((3.0 * 60.0) / 140.0, runRes.efFirstHalf!!, 1e-9)
        assertEquals((3.0 * 60.0) / 150.0, runRes.efSecondHalf!!, 1e-9)
    }

    @Test
    fun calculateHrTss_usesConfiguredSportLthrAndPreservesBitForBit85PctHrrFallback_TST_SET_135_3() {
        // 1 hour at configured LTHR = 172 bpm (HRrest = 50, HRmax = 190) -> exact hrTSS = 100.0
        val hrTssAtConfiguredLthr = PowerPhysiologyCalculator.calculateHrTss(
            activeTimeSeconds = 3600.0,
            avgHrBpm = 172.0,
            hrRestBpm = 50.0,
            hrMaxBpm = 190.0,
            lthrBpm = 172.0
        )
        assertNotNull(hrTssAtConfiguredLthr)
        assertEquals(100.0, hrTssAtConfiguredLthr!!, 1e-9)

        // When LTHR is unset (null), result MUST match legacy 85% HRR bit-for-bit
        val hrTssDefaultArg = PowerPhysiologyCalculator.calculateHrTss(3600.0, 158.0, 50.0, 190.0)!!
        val hrTssNullLthr = PowerPhysiologyCalculator.calculateHrTss(3600.0, 158.0, 50.0, 190.0, lthrBpm = null)!!
        val expectedLegacy = run {
            val hrr = (158.0 - 50.0) / (190.0 - 50.0)
            val num = 60.0 * hrr * kotlin.math.exp(1.92 * hrr)
            val den = 60.0 * 0.85 * kotlin.math.exp(1.92 * 0.85)
            100.0 * (num / den)
        }
        assertEquals(java.lang.Double.doubleToRawLongBits(expectedLegacy), java.lang.Double.doubleToRawLongBits(hrTssDefaultArg))
        assertEquals(java.lang.Double.doubleToRawLongBits(expectedLegacy), java.lang.Double.doubleToRawLongBits(hrTssNullLthr))

        // Historical sport-specific PMC resolution: 2026-10-15 run uses LTHR_RUN = 172 & HR_MAX_RUN = 190
        val oct15Ms = java.time.LocalDate.of(2026, 10, 15)
            .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val runSample = WorkoutTrainingLoadSample(
            timestampMs = oct15Ms,
            activeTimeSeconds = 3600,
            avgHrBpm = 172.0,
            bSportType = com.atrainingtracker.banalservice.BSportType.RUN
        )
        val pmc = PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = listOf(runSample),
            nowMs = oct15Ms,
            zoneId = java.time.ZoneOffset.UTC,
            thresholdResolver = { sport, _ ->
                if (sport == com.atrainingtracker.banalservice.BSportType.RUN) {
                    WorkoutThresholds(hrRestBpm = 50.0, hrMaxBpm = 190.0, lthrBpm = 172.0)
                } else null
            }
        )
        assertEquals(100.0, pmc.dailyPoints.last().dailyTss, 1e-6)
    }

    @Test
    fun computeMmpPeakPowers_enforcesFullWindowCompletenessSpikeRejectionAndNoGapStitching_TST_DAT_052_1() {
        // 1. Shorter than 5s -> empty
        assertTrue(PowerPhysiologyCalculator.computeMmpPeakPowers(listOf(500.0, 500.0, 500.0, 500.0)).isEmpty())

        // 2. All-zero coasting -> empty
        assertTrue(PowerPhysiologyCalculator.computeMmpPeakPowers(List(1200) { 0.0 }).isEmpty())

        // 3. 10-min (600s) ride starting with 1s 1000W sprint + 599s @ 250W -> 5s/1m/5m present, 20m omitted, early sprint never locks long windows
        val ride10m = listOf(1000.0) + List(599) { 250.0 }
        val peaks10m = PowerPhysiologyCalculator.computeMmpPeakPowers(ride10m)
        assertEquals(3, peaks10m.size)
        assertEquals(400.0, peaks10m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!, 1e-6)
        assertEquals((1000.0 + 59 * 250.0) / 60.0, peaks10m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_1M]!!, 1e-6)
        assertEquals((1000.0 + 299 * 250.0) / 300.0, peaks10m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5M]!!, 1e-6)
        assertNull(peaks10m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_20M])

        // 4. 25-min (1500s) ride with embedded 1m 400W effort + 5s 800W sprint -> all 4 monotonic
        val ride25m = List(100) { 200.0 } + List(5) { 800.0 } + List(55) { 400.0 } + List(1340) { 250.0 }
        val peaks25m = PowerPhysiologyCalculator.computeMmpPeakPowers(ride25m)
        assertEquals(4, peaks25m.size)
        val p5s = peaks25m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!
        val p1m = peaks25m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_1M]!!
        val p5m = peaks25m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5M]!!
        val p20m = peaks25m[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_20M]!!
        assertEquals(800.0, p5s, 1e-6)
        assertTrue("Monotonic MMP ordering violated: $p5s >= $p1m >= $p5m >= $p20m", p5s >= p1m && p1m >= p5m && p5m >= p20m)

        // 5. No gap-stitching across null / negative / NaN / >2500W glitches (slots preserved as 0W in-place)
        val separatedSprints = listOf(800.0, 800.0, 800.0, null, 15126.0, -50.0, Double.NaN, 800.0, 800.0, 800.0)
        val separatedPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(separatedSprints)
        assertEquals(480.0, separatedPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!, 1e-6)

        // 6. Boundary: 2500.0 W accepted, 2500.1 W rejected
        val atBound = PowerPhysiologyCalculator.computeMmpPeakPowers(List(5) { 2500.0 })
        assertEquals(2500.0, atBound[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!, 1e-6)
        assertTrue(PowerPhysiologyCalculator.computeMmpPeakPowers(List(5) { 2500.1 }).isEmpty())
    }

    @Test
    fun computeMmpPeakPowers_handlesSmartRecordingAutoPauseAndCorruptTimestamps_TST_DAT_052_1() {
        // 1. Variable-interval Garmin Smart Recording (alternating 3s and 7s steps over 1300s @ 300W -> all 4 benchmarks exact)
        val smartTs = mutableListOf<Long?>()
        val smartPwr = mutableListOf<Double?>()
        var t = 1_700_000_000L
        var stepIdx = 0
        while (t <= 1_700_001_300L) {
            smartTs.add(t)
            smartPwr.add(300.0)
            t += if (stepIdx % 2 == 0) 3L else 7L
            stepIdx++
        }
        val smartPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(smartPwr, timestampsSec = smartTs)
        assertEquals(4, smartPeaks.size)
        assertEquals(300.0, smartPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!, 1e-6)
        assertEquals(300.0, smartPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_1M]!!, 1e-6)
        assertEquals(300.0, smartPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5M]!!, 1e-6)
        assertEquals(300.0, smartPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_20M]!!, 1e-6)

        // 2. Auto-pause gap (dt > 15s) splits segments: two 3s 900W sprints 10 min apart MUST NOT stitch into a 5s PR
        val pausedTs = listOf<Long?>(100L, 101L, 102L, 700L, 701L, 702L)
        val pausedPwr = listOf<Double?>(900.0, 900.0, 900.0, 900.0, 900.0, 900.0)
        assertTrue(PowerPhysiologyCalculator.computeMmpPeakPowers(pausedPwr, timestampsSec = pausedTs).isEmpty())

        // 3. Corrupt backward + 20-year timestamp jump runs in O(N) without OOM and preserves valid 5s segment
        val corruptTs = listOf<Long?>(1000L, 1001L, 500L, 700_000_000L, 700_000_001L, 700_000_002L, 700_000_003L, 700_000_004L)
        val corruptPwr = listOf<Double?>(200.0, 200.0, 200.0, 400.0, 400.0, 400.0, 400.0, 400.0)
        val corruptPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(corruptPwr, timestampsSec = corruptTs)
        assertEquals(1, corruptPeaks.size)
        assertEquals(400.0, corruptPeaks[com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S]!!, 1e-6)
    }

    @Test
    fun durationDependentPrCeilings_enforceExactPhysiologicalBounds_TST_DAT_053_1() {
        assertEquals(2500.0, PowerPhysiologyCalculator.maxPlausiblePrWatts(5), 1e-6)
        assertEquals(1200.0, PowerPhysiologyCalculator.maxPlausiblePrWatts(60), 1e-6)
        assertEquals(700.0, PowerPhysiologyCalculator.maxPlausiblePrWatts(300), 1e-6)
        assertEquals(600.0, PowerPhysiologyCalculator.maxPlausiblePrWatts(1200), 1e-6)

        assertTrue(PowerPhysiologyCalculator.isPlausiblePrPower(5, 2500.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(5, 2500.1))
        assertTrue(PowerPhysiologyCalculator.isPlausiblePrPower(60, 1200.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(60, 1200.1))
        assertTrue(PowerPhysiologyCalculator.isPlausiblePrPower(300, 700.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(300, 700.1))
        assertTrue(PowerPhysiologyCalculator.isPlausiblePrPower(1200, 600.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(1200, 600.1))

        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(60, 0.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(60, -25.0))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(60, Double.NaN))
        assertFalse(PowerPhysiologyCalculator.isPlausiblePrPower(60, Double.POSITIVE_INFINITY))
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-WKO-047.1")
    fun resolveWorkoutTrainingLoadDetails_coversAll4TiersSecondaryHrAndExactPmcParity_TST_WKO_047_1() {
        // Tier 1: Stored Power TSS + valid HR telemetry -> POWER primary + positive secondaryHrLoad
        val tier1WithHr = WorkoutTrainingLoadSample(
            timestampMs = 1_766_500_000_000L,
            activeTimeSeconds = 7080,
            powerTss = 112.4,
            normalizedPowerWatts = 220.0,
            avgHrBpm = 142.2,
            rpe = 7,
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        val res1 = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(
            sample = tier1WithHr,
            ftpWatts = 260.0,
            hrRestBpm = 52.0,
            hrMaxBpm = 186.0,
            lthrBpm = 166.0
        )
        assertNotNull(res1)
        assertEquals(TrainingLoadSource.POWER, res1!!.primarySource)
        assertEquals(112.4, res1.primaryLoad, 1e-6)
        val expectedHrTss = PowerPhysiologyCalculator.calculateHrTss(7080.0, 142.2, 52.0, 186.0, 166.0)!!
        assertNotNull(res1.secondaryHrLoad)
        assertEquals(expectedHrTss, res1.secondaryHrLoad!!, 1e-6)
        assertEquals(
            res1.primaryLoad,
            PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier1WithHr, 260.0, 52.0, 186.0, 166.0),
            1e-9
        )

        // Tier 1 without HR -> POWER primary, secondaryHrLoad == null
        val tier1NoHr = tier1WithHr.copy(avgHrBpm = null)
        val res1NoHr = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(tier1NoHr, ftpWatts = 260.0)
        assertNotNull(res1NoHr)
        assertEquals(TrainingLoadSource.POWER, res1NoHr!!.primarySource)
        assertNull(res1NoHr.secondaryHrLoad)

        // Tier 2: Derived Power TSS from NP + FTP + valid HR -> POWER primary + secondaryHrLoad
        val tier2 = WorkoutTrainingLoadSample(
            timestampMs = 1_766_500_000_000L,
            activeTimeSeconds = 3600,
            powerTss = null,
            normalizedPowerWatts = 250.0,
            avgHrBpm = 155.0,
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        val res2 = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(
            sample = tier2,
            ftpWatts = 250.0,
            hrRestBpm = 55.0,
            hrMaxBpm = 185.0
        )
        assertNotNull(res2)
        assertEquals(TrainingLoadSource.POWER, res2!!.primarySource)
        assertEquals(100.0, res2.primaryLoad, 1e-4)
        assertNotNull(res2.secondaryHrLoad)
        assertTrue(res2.secondaryHrLoad!! > 0.0)
        assertEquals(
            res2.primaryLoad,
            PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier2, 250.0, 55.0, 185.0),
            1e-9
        )

        // Tier 3 (AC1): Non-power bike ride (1h 58m = 7080s, avg HR 142.2 bpm) -> HR primary, secondaryHrLoad == null
        val tier3NonPowerBike = WorkoutTrainingLoadSample(
            timestampMs = 1_766_500_000_000L,
            activeTimeSeconds = 7080,
            powerTss = null,
            normalizedPowerWatts = null,
            avgPowerWatts = null,
            avgHrBpm = 142.2,
            rpe = 6,
            bSportType = com.atrainingtracker.banalservice.BSportType.BIKE
        )
        val res3 = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(
            sample = tier3NonPowerBike,
            ftpWatts = 260.0,
            hrRestBpm = 52.0,
            hrMaxBpm = 186.0,
            lthrBpm = 166.0
        )
        assertNotNull(res3)
        assertEquals(TrainingLoadSource.HR, res3!!.primarySource)
        assertEquals(expectedHrTss, res3.primaryLoad, 1e-6)
        assertNull(res3.secondaryHrLoad)
        assertEquals(
            res3.primaryLoad,
            PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier3NonPowerBike, 260.0, 52.0, 186.0, 166.0),
            1e-9
        )

        // Tier 4 (AC3): RPE-only fallback (no Power, no HR, RPE=5, 1h -> 60.0)
        val tier4Rpe = WorkoutTrainingLoadSample(
            timestampMs = 1_766_500_000_000L,
            activeTimeSeconds = 3600,
            rpe = 5,
            bSportType = com.atrainingtracker.banalservice.BSportType.UNKNOWN
        )
        val res4 = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(tier4Rpe)
        assertNotNull(res4)
        assertEquals(TrainingLoadSource.RPE, res4!!.primarySource)
        assertEquals(60.0, res4.primaryLoad, 1e-6)
        assertNull(res4.secondaryHrLoad)
        assertEquals(60.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(tier4Rpe), 1e-9)

        // Zero-load omission (AC4): no Power, no HR, no RPE -> null (scalar 0.0)
        val emptySample = WorkoutTrainingLoadSample(
            timestampMs = 1_766_500_000_000L,
            activeTimeSeconds = 3600
        )
        assertNull(PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(emptySample))
        assertEquals(0.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(emptySample), 1e-9)

        // Edge: Power present, HR <= HRrest (yields 0.0 hrTSS) -> secondaryHrLoad omitted (null)
        val hrAtRest = tier1WithHr.copy(avgHrBpm = 50.0)
        val resHrAtRest = PowerPhysiologyCalculator.resolveWorkoutTrainingLoadDetails(
            sample = hrAtRest,
            hrRestBpm = 52.0,
            hrMaxBpm = 186.0
        )
        assertNotNull(resHrAtRest)
        assertEquals(TrainingLoadSource.POWER, resHrAtRest!!.primarySource)
        assertNull("Non-positive hrTSS must not populate secondaryHrLoad", resHrAtRest.secondaryHrLoad)
    }
}

