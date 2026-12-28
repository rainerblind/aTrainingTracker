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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure mathematical computation engine for the Sporting Journey / Trophy Vault (REQ-SPT-002, REQ-SPT-003, REQ-SPT-007).
 *
 * Performs deterministic conversions, planetary comparisons, biological calculations, streaks, and badge evaluations.
 */
object SportingJourneyCalculator {

    const val EARTH_EQUATOR_KM = 40_075.0
    const val MOUNT_EVEREST_METERS = 8_848.0
    const val MONT_BLANC_METERS = 4_808
    const val MT_EVEREST_METERS_INT = 8_848
    const val COMMERCIAL_CRUISE_METERS = 11_000
    const val STRATOSPHERE_METERS = 20_000
    const val KARMAN_LINE_METERS = 100_000
    const val EBIKE_WH_PER_KM = 10.0 // 10 Wh/km -> 100 km per kWh
    const val ESPRESSO_KWH = 0.025 // 25 Wh per espresso shot -> 40 espressos per kWh
    const val SMARTPHONE_CHARGE_KWH = 0.015 // 15 Wh per phone charge -> ~66.7 charges per kWh
    const val COMMUTE_CO2_GRAMS_PER_KM = 160.0 // Average passenger car reference (REQ-SPT-007.3)
    const val OUTDOOR_TEMP_MIN_C = -30.0
    const val OUTDOOR_TEMP_MAX_C = 55.0

    const val CENTURY_RIDER_KM = 100.0
    const val HALF_MARATHON_KM = 21.097
    const val MARATHON_KM = 42.195
    const val CONSISTENCY_STREAK_WEEKS = 12
    const val MILLION_CRANKS_REVS = 1_000_000L
    const val PIONEER_DAYS = 365L
    const val ROUTE_MASTER_CLUSTERS = 5
    const val ROUTE_MASTER_RITUALS = 10
    const val HUMAN_POWER_PLANT_KWH = 60.0
    const val HUMAN_POWER_PLANT_KJ = 216_000.0
    const val HALF_WAY_WORLD_KM = 20_037.5
    const val RACE_COMPETITOR_TARGET = 1
    const val PODIUM_MAX_PLACE = 3
    const val TOP_TEN_PERCENT_THRESHOLD = 0.10

    private const val PERCENT_SCALE = 100.0
    private const val PERCENT_SCALE_FLOAT = 100f
    private const val PERCENT_MAX = 100
    private const val HOURS_PER_DAY = 24.0
    private const val SECONDS_PER_MINUTE = 60.0
    private const val KJ_PER_KWH = 3600.0
    private const val WS_PER_KWH = 3_600_000.0
    private const val WH_PER_KWH = 1000.0
    private const val DAYS_PER_WEEK = 7L
    private const val GRAMS_PER_KG = 1000.0
    private const val FAHRENHEIT_SCALE = 9.0 / 5.0
    private const val FAHRENHEIT_OFFSET = 32.0
    private const val EARTH_RADIUS_KM = 6_371.0
    private const val HAVERSINE_HALF = 2.0
    private const val DAWN_CLIMBER_MIN_EARLY_PCT = 25
    private const val DAWN_CLIMBER_MIN_ELEVATION_M_PER_KM = 12.0
    private const val WATT_ENGINE_MIN_POWER_SESSIONS = 10
    private const val WATT_ENGINE_MIN_KWH = 15.0
    private const val EXPLORER_MIN_EXPLORER_PCT = 55
    private const val EXPLORER_MIN_WINTER_PCT = 25
    private const val RITUAL_CENTURION_MIN_RITUAL_PCT = 50
    private const val RITUAL_CENTURION_MIN_LONGEST_KM = 80.0
    private const val DAWN_START_HOUR = 5
    private const val DAWN_END_HOUR = 8
    private const val DAY_START_HOUR = 9
    private const val DAY_END_HOUR = 16
    private const val DUSK_START_HOUR = 17
    private const val DUSK_END_HOUR = 20
    private const val ELEV_TIER_1_MAX_M = 6_000
    private const val ELEV_TIER_2_MAX_M = 13_000
    private const val ELEV_TIER_3_MAX_M = 25_000
    private const val ELEV_TIER_4_MAX_M = 115_000
    private const val ELEV_TIER_1_FLOOR_M = 5_600.0
    private const val ELEV_TIER_2_FLOOR_M = 12_500.0
    private const val ELEV_TIER_3_FLOOR_M = 23_000.0
    private const val ELEV_TIER_4_FLOOR_M = 110_000.0
    private const val ELEV_HEADROOM_FACTOR = 1.15
    private const val ELEV_TIER_1_HEADROOM_FACTOR = 1.18
    private const val ELEV_FIVE_EVERESTS = 5
    private const val ELEV_MIN_LANDMARK_GAP_FRAC = 0.15
    private const val ELEV_MIN_VISIBLE_FRAC = 0.12
    private const val ELEV_MAX_VISIBLE_FRAC = 0.94
    private const val ELEV_MID_TARGET_FRAC = 0.55
    private const val ELEV_HIGH_TARGET_FRAC = 0.85
    private const val NICE_AXIS_BASE = 10.0
    private const val NICE_STEP_TWO = 2.0
    private const val NICE_STEP_TWO_HALF = 2.5
    private const val NICE_STEP_FIVE = 5.0
    private const val NICE_STEP_TEN = 10.0
    private const val PERIOD_DAWN_IDX = 0
    private const val PERIOD_DAY_IDX = 1
    private const val PERIOD_DUSK_IDX = 2
    private const val PERIOD_NIGHT_IDX = 3
    private val EVEREST_MULTIPLE_STEPS = listOf(10, 15, 20, 25, 30, 40, 50, 75, 100, 150, 200, 300, 500)

    /** Calculates percentage of Earth's Equator covered by [distanceKm]. */
    fun calculateEquatorPercentage(distanceKm: Double): Double =
        positiveFiniteDouble(distanceKm) { (it / EARTH_EQUATOR_KM) * PERCENT_SCALE }

    /** Calculates the Mount Everest vertical multiple from [elevationMeters]. */
    fun calculateEverestMultiplier(elevationMeters: Double): Double =
        positiveFiniteDouble(elevationMeters) { it / MOUNT_EVEREST_METERS }

    /** Converts active training hours to continuous 24-hour days. */
    fun calculateNonstopDays(activeHours: Double): Double =
        positiveFiniteDouble(activeHours) { it / HOURS_PER_DAY }

    /** Calculates pedal revolutions from average cadence in RPM and active time in seconds. */
    fun calculateRevolutions(avgCadenceRpm: Double, activeTimeSeconds: Long): Long =
        if (!avgCadenceRpm.isFinite() || avgCadenceRpm <= 0.0 || activeTimeSeconds <= 0) {
            0L
        } else {
            ((avgCadenceRpm * activeTimeSeconds) / SECONDS_PER_MINUTE)
                .takeIf { it.isFinite() }?.roundToLong() ?: 0L
        }

    /** Calculates estimated heartbeats from average HR in BPM and active time in seconds. */
    fun calculateHeartbeats(avgHeartRateBpm: Double, activeTimeSeconds: Long): Long =
        if (!avgHeartRateBpm.isFinite() || avgHeartRateBpm <= 0.0 || activeTimeSeconds <= 0) {
            0L
        } else {
            ((avgHeartRateBpm * activeTimeSeconds) / SECONDS_PER_MINUTE)
                .takeIf { it.isFinite() }?.roundToLong() ?: 0L
        }

    /** Converts mechanical work in kilojoules (kJ) to kilowatt-hours (kWh). */
    fun calculateKwhFromKj(workKj: Double): Double = positiveFiniteDouble(workKj) { it / KJ_PER_KWH }

    /** Converts average power in Watts and active seconds into kilowatt-hours (kWh). */
    fun calculateKwhFromPower(avgPowerWatts: Double, activeTimeSeconds: Long): Double =
        if (activeTimeSeconds <= 0) 0.0 else positiveFiniteDouble(avgPowerWatts) {
            (it * activeTimeSeconds) / WS_PER_KWH
        }

    /** Calculates e-bike travel equivalent in kilometers for [kwh]. */
    fun calculateEbikeKm(kwh: Double): Double =
        positiveFiniteDouble(kwh) { (it * WH_PER_KWH) / EBIKE_WH_PER_KM }

    /** Calculates the number of espresso shots brewable with [kwh]. */
    fun calculateEspressoCount(kwh: Double): Int =
        positiveFiniteDouble(kwh) { it / ESPRESSO_KWH }.roundToInt()

    /** Calculates the number of full smartphone battery charges equivalent to [kwh]. */
    fun calculateSmartphoneCharges(kwh: Double): Int =
        positiveFiniteDouble(kwh) { it / SMARTPHONE_CHARGE_KWH }.roundToInt()

    /**
     * Computes the percentage of ritual workouts (repeated cluster loops) vs total workouts.
     */
    fun calculateRitualPercentage(ritualWorkoutsCount: Int, totalWorkouts: Int): Int {
        if (totalWorkouts <= 0 || ritualWorkoutsCount <= 0) return 0
        val clampedRitual = ritualWorkoutsCount.coerceAtMost(totalWorkouts)
        return ((clampedRitual.toDouble() / totalWorkouts.toDouble()) * PERCENT_SCALE)
            .toInt()
            .coerceIn(0, PERCENT_MAX)
    }

    /**
     * Deterministically derives an [AthleteArchetype] from filtered telemetry ratios (REQ-SPT-002, ATT-9835).
     *
     * Returns `null` when [input] has zero completed workouts.
     */
    fun deriveAthleteArchetype(input: AthleteArchetypeInput): AthleteArchetype? {
        if (input.totalWorkouts <= 0) return null

        val earlyPct = computeSharePercent(input.earlyMorningWorkoutsCount, input.totalWorkouts)
        val winterPct = computeSharePercent(input.winterWorkoutsCount, input.totalWorkouts)
        val ritualPct = input.ritualPercentage.coerceIn(0, PERCENT_MAX)
        val explorerPct = (PERCENT_MAX - ritualPct).coerceIn(0, PERCENT_MAX)
        val safeTotalDistKm = input.totalDistanceKm.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val safeLongestKm = input.longestWorkoutKm.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val safeMechanicalKwh = input.mechanicalKwh.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val elevationPerKm = if (safeTotalDistKm > 0.0) {
            (input.totalElevationM.coerceAtLeast(0).toDouble() / safeTotalDistKm).takeIf { it.isFinite() } ?: 0.0
        } else {
            0.0
        }

        val id = when {
            earlyPct >= DAWN_CLIMBER_MIN_EARLY_PCT && elevationPerKm >= DAWN_CLIMBER_MIN_ELEVATION_M_PER_KM ->
                AthleteArchetypeId.DAWN_CLIMBER
            input.powerTrackedWorkoutsCount >= WATT_ENGINE_MIN_POWER_SESSIONS &&
                safeMechanicalKwh >= WATT_ENGINE_MIN_KWH ->
                AthleteArchetypeId.WATT_ENGINE
            explorerPct >= EXPLORER_MIN_EXPLORER_PCT && winterPct >= EXPLORER_MIN_WINTER_PCT ->
                AthleteArchetypeId.ALL_WEATHER_EXPLORER
            ritualPct >= RITUAL_CENTURION_MIN_RITUAL_PCT &&
                safeLongestKm >= RITUAL_CENTURION_MIN_LONGEST_KM ->
                AthleteArchetypeId.RITUAL_CENTURION
            else -> AthleteArchetypeId.ENDURANCE_VOYAGER
        }

        val evidence = AthleteArchetypeEvidence(
            earlyMorningPct = earlyPct,
            elevationMetersPerKm = elevationPerKm,
            explorerPct = explorerPct,
            winterPct = winterPct,
            ritualPct = ritualPct,
            longestWorkoutKm = safeLongestKm,
            mechanicalKwh = safeMechanicalKwh,
            powerTrackedWorkoutsCount = input.powerTrackedWorkoutsCount.coerceAtLeast(0),
            totalWorkouts = input.totalWorkouts,
            totalDistanceKm = safeTotalDistKm
        )
        return AthleteArchetype(id = id, evidence = evidence)
    }

    /**
     * Computes clamped `[0f..1f]` progress toward a trophy [target] (`REQ-SPT-003`, `ATT-9841`).
     */
    fun calculateProgressFraction(current: Double, target: Double): Float {
        val finiteInputs = current.isFinite() && target.isFinite()
        if (!finiteInputs || target <= 0.0 || current <= 0.0) return 0f
        val ratio = current / target
        return if (ratio.isFinite()) ratio.toFloat().coerceIn(0f, 1f) else 0f
    }

    /**
     * Converts a `[0f..1f]` [fraction] into a rounded integer percentage `[0..100]`.
     */
    fun calculateProgressPercent(fraction: Float): Int =
        if (!fraction.isFinite()) {
            0
        } else {
            (fraction.coerceIn(0f, 1f) * PERCENT_SCALE_FLOAT).roundToInt().coerceIn(0, PERCENT_MAX)
        }

    /**
     * Computes the longest streak of consecutive active calendar weeks from Monday-anchored
     * epoch week numbers (`epochDay / 7`), cleanly handling year transitions (`ATT-9841`).
     */
    fun calculateLongestConsecutiveWeeks(mondayEpochWeeks: Collection<Long>): Int {
        val sortedUnique = mondayEpochWeeks.distinct().sorted()
        var best = 0
        var current = 0
        var prevWeek: Long? = null
        for (week in sortedUnique) {
            current = if (prevWeek != null && week == prevWeek + 1L) current + 1 else 1
            if (current > best) {
                best = current
            }
            prevWeek = week
        }
        return best
    }

    /**
     * Returns `true` when [place] is an official podium position (`#1`..`#3`).
     */
    fun isPodiumPlace(place: Int?): Boolean = place != null && place in 1..PODIUM_MAX_PLACE

    /**
     * Returns `true` when [place] out of [totalFinishers] falls in the official Top 10%.
     */
    fun isTopTenPercentPlacement(place: Int?, totalFinishers: Int?): Boolean =
        place != null &&
            totalFinishers != null &&
            place >= 1 &&
            totalFinishers >= place &&
            (place.toDouble() / totalFinishers.toDouble()) <= TOP_TEN_PERCENT_THRESHOLD

    /**
     * Returns `true` when a `RaceResults` row qualifies for the Podium / Top 10% trophy (`ATT-9841`).
     */
    fun isOfficialPodiumOrTopTen(
        placeOverall: Int?,
        totalFinishers: Int?,
        placeAgeGroup: Int?,
        totalAgeGroupFinishers: Int?
    ): Boolean = isPodiumPlace(placeOverall) ||
        isPodiumPlace(placeAgeGroup) ||
        isTopTenPercentPlacement(placeOverall, totalFinishers) ||
        isTopTenPercentPlacement(placeAgeGroup, totalAgeGroupFinishers)

    /**
     * Computes deterministic ISO calendar week streaks and local calendar day streaks
     * across year/month boundaries and leap years (`REQ-SPT-007.2`, `ATT-9840`).
     */
    fun calculateConsistencyStreaks(
        localDates: Collection<LocalDate>,
        today: LocalDate = LocalDate.now()
    ): SportingConsistencyStreaks {
        if (localDates.isEmpty()) return SportingConsistencyStreaks()

        val sortedDays = localDates.asSequence().map { it.toEpochDay() }.distinct().sorted().toList()
        val sortedWeeks = localDates.asSequence()
            .map { toMondayEpochWeek(it) }
            .distinct()
            .sorted()
            .toList()

        val todayDay = today.toEpochDay()
        val todayWeek = toMondayEpochWeek(today)

        return SportingConsistencyStreaks(
            longestWeekStreak = calculateLongestConsecutiveRun(sortedWeeks),
            longestDailyStreak = calculateLongestConsecutiveRun(sortedDays),
            currentWeekStreak = calculateCurrentActiveRun(sortedWeeks, todayWeek),
            currentDailyStreak = calculateCurrentActiveRun(sortedDays, todayDay),
            activeDaysCount = sortedDays.size,
            activeWeeksCount = sortedWeeks.size
        )
    }

    /**
     * Converts [date] to a Monday-anchored ISO epoch week index (`monday.toEpochDay() / 7`).
     * Adjacent ISO calendar weeks always differ by `+1L` across year boundaries and 53-week years.
     */
    fun toMondayEpochWeek(date: LocalDate): Long =
        date.with(DayOfWeek.MONDAY).toEpochDay() / DAYS_PER_WEEK

    /**
     * Computes estimated kilograms of CO₂ avoided by commuting [distanceKm] instead of driving
     * a passenger car (`160 g/km` reference, `REQ-SPT-007.3`, `ATT-9840`).
     */
    fun calculateCommuteCo2AvoidedKg(distanceKm: Double): Double {
        if (!distanceKm.isFinite() || distanceKm <= 0.0) return 0.0
        return (distanceKm * COMMUTE_CO2_GRAMS_PER_KM) / GRAMS_PER_KG
    }

    /**
     * Converts Celsius to Fahrenheit for Imperial unit rendering (`REQ-SPT-007.4`).
     */
    fun celsiusToFahrenheit(tempCelsius: Double): Double =
        tempCelsius * FAHRENHEIT_SCALE + FAHRENHEIT_OFFSET

    /**
     * Returns `true` when [tempCelsius] lies within the plausible outdoor range (`-30..55 °C`).
     */
    fun isPlausibleOutdoorTemperature(tempCelsius: Double): Boolean =
        tempCelsius.isFinite() && tempCelsius in OUTDOOR_TEMP_MIN_C..OUTDOOR_TEMP_MAX_C

    /**
     * Computes great-circle Haversine distance in kilometers between two WGS-84 coordinates.
     */
    fun calculateHaversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val startFinite = lat1.isFinite() && lng1.isFinite()
        val endFinite = lat2.isFinite() && lng2.isFinite()
        if (!startFinite || !endFinite) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val sinLat = sin(dLat / HAVERSINE_HALF)
        val sinLng = sin(dLng / HAVERSINE_HALF)
        val a = sinLat * sinLat +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sinLng * sinLng
        val dist = if (a.isFinite()) {
            val c = HAVERSINE_HALF * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceIn(0.0, 1.0)))
            EARTH_RADIUS_KM * c
        } else {
            0.0
        }
        return if (dist.isFinite()) dist else 0.0
    }

    /**
     * Computes the diagonal geographic bounding-box span in kilometers across valid [points].
     */
    fun calculateGeographicSpanKm(points: Collection<SportingFootprintPoint>): Double {
        val finitePoints = points.filter { it.latitude.isFinite() && it.longitude.isFinite() }
        if (finitePoints.size < 2) return 0.0
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY
        var maxLng = Double.NEGATIVE_INFINITY
        for (p in finitePoints) {
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
            if (p.longitude < minLng) minLng = p.longitude
            if (p.longitude > maxLng) maxLng = p.longitude
        }
        return calculateHaversineKm(minLat, minLng, maxLat, maxLng)
    }

    /**
     * Groups 24-hour local workout buckets into Dawn (`05..08`), Day (`09..16`), Dusk (`17..20`),
     * and Night (`21..04`) totals (`REQ-SPT-008.1`, `ATT-9839`).
     */
    fun computeDayPeriodSplit(hourlyBuckets: Collection<SportingHourlyBucket>): SportingDayPeriodSplit {
        var dawn = 0
        var day = 0
        var dusk = 0
        var night = 0
        for (bucket in hourlyBuckets) {
            val count = bucket.workoutCount.coerceAtLeast(0)
            when (bucket.hour) {
                in DAWN_START_HOUR..DAWN_END_HOUR -> dawn += count
                in DAY_START_HOUR..DAY_END_HOUR -> day += count
                in DUSK_START_HOUR..DUSK_END_HOUR -> dusk += count
                else -> night += count
            }
        }
        return SportingDayPeriodSplit(
            dawnCount = dawn,
            dayCount = day,
            duskCount = dusk,
            nightCount = night
        )
    }

    /**
     * Allocates integer percentages summing to `100` across Dawn, Day, Dusk, and Night using
     * exact integer Hamilton (largest-remainder) apportionment strictly over non-zero periods
     * (`REQ-SPT-008.1`, `ATT-9839`).
     *
     * Guarantees zero-count buckets always receive `0%`, all-zero splits return `(0, 0, 0, 0)`,
     * and exact fractions (e.g. `7/14 = 50%`) never absorb another bucket's rounding remainder.
     */
    fun computeDayPeriodPercentages(split: SportingDayPeriodSplit): SportingDayPeriodPercentages {
        val counts = intArrayOf(
            split.dawnCount.coerceAtLeast(0),
            split.dayCount.coerceAtLeast(0),
            split.duskCount.coerceAtLeast(0),
            split.nightCount.coerceAtLeast(0)
        )
        val total = counts.sum()
        if (total <= 0) return SportingDayPeriodPercentages()

        val totalLong = total.toLong()
        val scaled = LongArray(counts.size) { idx -> counts[idx].toLong() * PERCENT_MAX.toLong() }
        val floors = IntArray(counts.size) { idx -> (scaled[idx] / totalLong).toInt() }
        val remainders = LongArray(counts.size) { idx -> scaled[idx] % totalLong }
        val pointsToDistribute = PERCENT_MAX - floors.sum()

        val eligibleOrder = counts.indices
            .filter { counts[it] > 0 }
            .sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
        for (i in 0 until pointsToDistribute.coerceAtMost(eligibleOrder.size)) {
            floors[eligibleOrder[i]] += 1
        }

        return SportingDayPeriodPercentages(
            dawnPct = floors[PERIOD_DAWN_IDX],
            dayPct = floors[PERIOD_DAY_IDX],
            duskPct = floors[PERIOD_DUSK_IDX],
            nightPct = floors[PERIOD_NIGHT_IDX]
        )
    }

    /**
     * Builds auto-scaled vertical benchmark landmarks for the Alpine Elevation Silhouette
     * (`REQ-SPT-008.3`, `ATT-9839`). Returns `null` when [totalElevationM] is `<= 0` (AC3).
     */
    fun buildElevationProfileData(
        totalElevationM: Int,
        highestAltitudePoint: SportingHighestAltitudePoint? = null
    ): SportingElevationProfileData? {
        if (totalElevationM <= 0) return null
        val scaleMax = computeElevationScaleMax(totalElevationM)
        val rawLandmarks = buildTierLandmarks(totalElevationM, scaleMax)
        val spacedLandmarks = filterSpacedLandmarks(rawLandmarks, scaleMax)
        return SportingElevationProfileData(
            totalElevationM = totalElevationM,
            scaleMaxMeters = scaleMax,
            everestMultiplier = calculateEverestMultiplier(totalElevationM.toDouble()),
            landmarks = spacedLandmarks,
            highestAltitudePoint = highestAltitudePoint
        )
    }

    /**
     * Computes a human-readable rounded Y-axis ceiling (`1, 2, 2.5, 5 × 10^k`, min `1.0`)
     * for bar charts (`REQ-SPT-008.2`, `ATT-9839`).
     */
    fun computeNiceAxisMax(rawMax: Double): Double {
        if (!rawMax.isFinite() || rawMax <= 0.0) return 1.0
        val exponent = floor(log10(rawMax))
        val magnitude = NICE_AXIS_BASE.pow(exponent)
        val normalized = rawMax / magnitude
        val step = when {
            normalized <= 1.0 -> 1.0
            normalized <= NICE_STEP_TWO -> NICE_STEP_TWO
            normalized <= NICE_STEP_TWO_HALF -> NICE_STEP_TWO_HALF
            normalized <= NICE_STEP_FIVE -> NICE_STEP_FIVE
            else -> NICE_STEP_TEN
        }
        return (step * magnitude).coerceAtLeast(1.0)
    }

    private fun computeElevationScaleMax(totalElevationM: Int): Double = when {
        totalElevationM < ELEV_TIER_1_MAX_M ->
            maxOf(ELEV_TIER_1_FLOOR_M, totalElevationM * ELEV_TIER_1_HEADROOM_FACTOR)
        totalElevationM < ELEV_TIER_2_MAX_M ->
            maxOf(ELEV_TIER_2_FLOOR_M, totalElevationM * ELEV_HEADROOM_FACTOR)
        totalElevationM < ELEV_TIER_3_MAX_M ->
            maxOf(ELEV_TIER_3_FLOOR_M, totalElevationM * ELEV_HEADROOM_FACTOR)
        totalElevationM < ELEV_TIER_4_MAX_M ->
            maxOf(ELEV_TIER_4_FLOOR_M, totalElevationM * ELEV_HEADROOM_FACTOR)
        else -> totalElevationM * ELEV_HEADROOM_FACTOR
    }

    private fun buildTierLandmarks(totalElevationM: Int, scaleMax: Double): List<SportingElevationLandmark> = when {
        totalElevationM < ELEV_TIER_1_MAX_M -> listOf(
            landmark(ElevationLandmarkKind.MONT_BLANC, MONT_BLANC_METERS, totalElevationM)
        )
        totalElevationM < ELEV_TIER_2_MAX_M -> listOf(
            landmark(ElevationLandmarkKind.MONT_BLANC, MONT_BLANC_METERS, totalElevationM),
            landmark(ElevationLandmarkKind.MT_EVEREST, MT_EVEREST_METERS_INT, totalElevationM),
            landmark(ElevationLandmarkKind.COMMERCIAL_CRUISE, COMMERCIAL_CRUISE_METERS, totalElevationM)
        )
        totalElevationM < ELEV_TIER_3_MAX_M -> listOf(
            landmark(ElevationLandmarkKind.MT_EVEREST, MT_EVEREST_METERS_INT, totalElevationM),
            landmark(ElevationLandmarkKind.STRATOSPHERE, STRATOSPHERE_METERS, totalElevationM)
        )
        totalElevationM < ELEV_TIER_4_MAX_M -> listOf(
            landmark(ElevationLandmarkKind.STRATOSPHERE, STRATOSPHERE_METERS, totalElevationM),
            everestMultipleLandmark(ELEV_FIVE_EVERESTS, totalElevationM),
            landmark(ElevationLandmarkKind.KARMAN_LINE, KARMAN_LINE_METERS, totalElevationM)
        )
        else -> buildUltraScaleLandmarks(totalElevationM, scaleMax)
    }

    private fun buildUltraScaleLandmarks(totalElevationM: Int, scaleMax: Double): List<SportingElevationLandmark> {
        val candidates = mutableListOf(
            landmark(ElevationLandmarkKind.KARMAN_LINE, KARMAN_LINE_METERS, totalElevationM)
        )
        val midTargetMult = ((scaleMax * ELEV_MID_TARGET_FRAC) / MOUNT_EVEREST_METERS).roundToInt()
        val highTargetMult = ((scaleMax * ELEV_HIGH_TARGET_FRAC) / MOUNT_EVEREST_METERS).roundToInt()
        pickNearestEverestMultiple(midTargetMult)?.let { mult ->
            candidates.add(everestMultipleLandmark(mult, totalElevationM))
        }
        pickNearestEverestMultiple(highTargetMult)?.let { mult ->
            if (candidates.none { it.kind == ElevationLandmarkKind.EVEREST_MULTIPLE && it.everestMultiple == mult }) {
                candidates.add(everestMultipleLandmark(mult, totalElevationM))
            }
        }
        return candidates.sortedBy { it.altitudeMeters }
    }

    private fun pickNearestEverestMultiple(targetMultiple: Int): Int? =
        EVEREST_MULTIPLE_STEPS.minByOrNull { kotlin.math.abs(it - targetMultiple) }

    private fun landmark(
        kind: ElevationLandmarkKind,
        altitudeMeters: Int,
        totalElevationM: Int
    ): SportingElevationLandmark = SportingElevationLandmark(
        kind = kind,
        altitudeMeters = altitudeMeters,
        reached = totalElevationM >= altitudeMeters
    )

    private fun everestMultipleLandmark(
        multiple: Int,
        totalElevationM: Int
    ): SportingElevationLandmark {
        val altitudeMeters = multiple * MT_EVEREST_METERS_INT
        return SportingElevationLandmark(
            kind = ElevationLandmarkKind.EVEREST_MULTIPLE,
            altitudeMeters = altitudeMeters,
            everestMultiple = multiple,
            reached = totalElevationM >= altitudeMeters
        )
    }

    private fun filterSpacedLandmarks(
        candidates: List<SportingElevationLandmark>,
        scaleMax: Double
    ): List<SportingElevationLandmark> {
        val kept = mutableListOf<SportingElevationLandmark>()
        var lastFrac = -1.0
        for (item in candidates.sortedBy { it.altitudeMeters }) {
            val frac = item.altitudeMeters.toDouble() / scaleMax
            val withinBounds = frac in ELEV_MIN_VISIBLE_FRAC..ELEV_MAX_VISIBLE_FRAC
            val hasGap = lastFrac < 0.0 || (frac - lastFrac) >= ELEV_MIN_LANDMARK_GAP_FRAC
            if (withinBounds && hasGap) {
                kept.add(item)
                lastFrac = frac
            }
        }
        return kept
    }

    private fun calculateLongestConsecutiveRun(sortedUniqueValues: List<Long>): Int {
        var best = 0
        var current = 0
        var prev: Long? = null
        for (value in sortedUniqueValues) {
            current = if (prev != null && value == prev + 1L) current + 1 else 1
            if (current > best) {
                best = current
            }
            prev = value
        }
        return best
    }

    private fun calculateCurrentActiveRun(sortedUniqueValues: List<Long>, referenceUnit: Long): Int {
        val anchorIdx = sortedUniqueValues.indexOfLast { it <= referenceUnit }
        val last = sortedUniqueValues.getOrNull(anchorIdx)
        var streak = 0
        if (last != null && last in (referenceUnit - 1L)..referenceUnit) {
            streak = 1
            var cursor: Long = last
            for (idx in anchorIdx - 1 downTo 0) {
                if (sortedUniqueValues[idx] == cursor - 1L) {
                    streak++
                    cursor = sortedUniqueValues[idx]
                } else {
                    break
                }
            }
        }
        return streak
    }

    private fun computeSharePercent(numerator: Int, denominator: Int): Int {
        if (denominator <= 0 || numerator <= 0) return 0
        val clamped = numerator.coerceAtMost(denominator)
        return ((clamped.toDouble() / denominator.toDouble()) * PERCENT_SCALE)
            .roundToInt()
            .coerceIn(0, PERCENT_MAX)
    }
}

private inline fun positiveFiniteDouble(value: Double, transform: (Double) -> Double): Double =
    if (!value.isFinite() || value <= 0.0) 0.0 else transform(value).takeIf { it.isFinite() } ?: 0.0
