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

    /**
     * Calculates percentage of Earth's Equator covered by [distanceKm].
     */
    fun calculateEquatorPercentage(distanceKm: Double): Double {
        if (distanceKm <= 0.0) return 0.0
        return (distanceKm / EARTH_EQUATOR_KM) * 100.0
    }

    /**
     * Calculates the Mount Everest vertical multiple from [elevationMeters].
     */
    fun calculateEverestMultiplier(elevationMeters: Double): Double {
        if (elevationMeters <= 0.0) return 0.0
        return elevationMeters / MOUNT_EVEREST_METERS
    }

    /**
     * Converts active training hours to continuous 24-hour days.
     */
    fun calculateNonstopDays(activeHours: Double): Double {
        if (activeHours <= 0.0) return 0.0
        return activeHours / 24.0
    }

    /**
     * Calculates pedal revolutions from average cadence in RPM and active time in seconds.
     */
    fun calculateRevolutions(avgCadenceRpm: Double, activeTimeSeconds: Long): Long {
        if (avgCadenceRpm <= 0.0 || activeTimeSeconds <= 0) return 0L
        return ((avgCadenceRpm * activeTimeSeconds) / 60.0).roundToLong()
    }

    /**
     * Calculates estimated heartbeats from average HR in BPM and active time in seconds.
     */
    fun calculateHeartbeats(avgHeartRateBpm: Double, activeTimeSeconds: Long): Long {
        if (avgHeartRateBpm <= 0.0 || activeTimeSeconds <= 0) return 0L
        return ((avgHeartRateBpm * activeTimeSeconds) / 60.0).roundToLong()
    }

    /**
     * Converts mechanical work in kilojoules (kJ) to kilowatt-hours (kWh).
     */
    fun calculateKwhFromKj(workKj: Double): Double {
        if (workKj <= 0.0) return 0.0
        return workKj / 3600.0
    }

    /**
     * Converts average power in Watts and active seconds into kilowatt-hours (kWh).
     */
    fun calculateKwhFromPower(avgPowerWatts: Double, activeTimeSeconds: Long): Double {
        if (avgPowerWatts <= 0.0 || activeTimeSeconds <= 0) return 0.0
        return (avgPowerWatts * activeTimeSeconds) / 3_600_000.0
    }

    /**
     * Calculates e-bike travel equivalent in kilometers for [kwh].
     */
    fun calculateEbikeKm(kwh: Double): Double {
        if (kwh <= 0.0) return 0.0
        return (kwh * 1000.0) / EBIKE_WH_PER_KM
    }

    /**
     * Calculates the number of espresso shots brewable with [kwh].
     */
    fun calculateEspressoCount(kwh: Double): Int {
        if (kwh <= 0.0) return 0
        return (kwh / ESPRESSO_KWH).roundToInt()
    }

    /**
     * Calculates the number of full smartphone battery charges equivalent to [kwh].
     */
    fun calculateSmartphoneCharges(kwh: Double): Int {
        if (kwh <= 0.0) return 0
        return (kwh / SMARTPHONE_CHARGE_KWH).roundToInt()
    }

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
        val elevationPerKm = if (input.totalDistanceKm > 0.0) {
            (input.totalElevationM.coerceAtLeast(0).toDouble() / input.totalDistanceKm)
        } else {
            0.0
        }

        val id = when {
            earlyPct >= DAWN_CLIMBER_MIN_EARLY_PCT && elevationPerKm >= DAWN_CLIMBER_MIN_ELEVATION_M_PER_KM ->
                AthleteArchetypeId.DAWN_CLIMBER
            input.powerTrackedWorkoutsCount >= WATT_ENGINE_MIN_POWER_SESSIONS &&
                input.mechanicalKwh >= WATT_ENGINE_MIN_KWH ->
                AthleteArchetypeId.WATT_ENGINE
            explorerPct >= EXPLORER_MIN_EXPLORER_PCT && winterPct >= EXPLORER_MIN_WINTER_PCT ->
                AthleteArchetypeId.ALL_WEATHER_EXPLORER
            ritualPct >= RITUAL_CENTURION_MIN_RITUAL_PCT &&
                input.longestWorkoutKm >= RITUAL_CENTURION_MIN_LONGEST_KM ->
                AthleteArchetypeId.RITUAL_CENTURION
            else -> AthleteArchetypeId.ENDURANCE_VOYAGER
        }

        val evidence = AthleteArchetypeEvidence(
            earlyMorningPct = earlyPct,
            elevationMetersPerKm = elevationPerKm,
            explorerPct = explorerPct,
            winterPct = winterPct,
            ritualPct = ritualPct,
            longestWorkoutKm = input.longestWorkoutKm.coerceAtLeast(0.0),
            mechanicalKwh = input.mechanicalKwh.coerceAtLeast(0.0),
            powerTrackedWorkoutsCount = input.powerTrackedWorkoutsCount.coerceAtLeast(0),
            totalWorkouts = input.totalWorkouts,
            totalDistanceKm = input.totalDistanceKm.coerceAtLeast(0.0)
        )
        return AthleteArchetype(id = id, evidence = evidence)
    }

    /**
     * Computes clamped `[0f..1f]` progress toward a trophy [target] (`REQ-SPT-003`, `ATT-9841`).
     */
    fun calculateProgressFraction(current: Double, target: Double): Float =
        if (target <= 0.0 || current <= 0.0) {
            0f
        } else {
            (current / target).toFloat().coerceIn(0f, 1f)
        }

    /**
     * Converts a `[0f..1f]` [fraction] into a rounded integer percentage `[0..100]`.
     */
    fun calculateProgressPercent(fraction: Float): Int =
        (fraction.coerceIn(0f, 1f) * PERCENT_SCALE_FLOAT).roundToInt().coerceIn(0, PERCENT_MAX)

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
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val sinLat = sin(dLat / HAVERSINE_HALF)
        val sinLng = sin(dLng / HAVERSINE_HALF)
        val a = sinLat * sinLat +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sinLng * sinLng
        val c = HAVERSINE_HALF * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Computes the diagonal geographic bounding-box span in kilometers across valid [points].
     */
    fun calculateGeographicSpanKm(points: Collection<SportingFootprintPoint>): Double {
        if (points.size < 2) return 0.0
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY
        var maxLng = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
            if (p.longitude < minLng) minLng = p.longitude
            if (p.longitude > maxLng) maxLng = p.longitude
        }
        return calculateHaversineKm(minLat, minLng, maxLat, maxLng)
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
