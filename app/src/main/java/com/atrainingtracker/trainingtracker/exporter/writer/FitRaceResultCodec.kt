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

package com.atrainingtracker.trainingtracker.exporter.writer

import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.garmin.fit.DeveloperDataIdMesg
import com.garmin.fit.DeveloperField
import com.garmin.fit.FieldDescriptionMesg
import com.garmin.fit.FileEncoder
import com.garmin.fit.Fit
import com.garmin.fit.SessionMesg

/**
 * Garmin FIT 2.0 Developer Field encoder and decoder for official race results under
 * `APP_METADATA_DEVELOPER_DATA_ID` (`developerDataIndex = 1`, field definition numbers `9..19`,
 * immediately following `is_epic = 8` from `ATT-9021`) (`REQ-DAT-051.3`, `ATT-9025`).
 *
 * Uses Garmin FIT SDK 21.141.0 verified base types (`BASE_TYPE_FLOAT64`, `BASE_TYPE_UINT32`,
 * `BASE_TYPE_STRING`) and clamps `UINT32` values strictly below `Fit.UINT32_INVALID` (`0xFFFFFFFFL`)
 * while decoding `official_time_ms` via unsigned `longValue` to avoid signed-32-bit wraparound.
 */
object FitRaceResultCodec {

    const val DEV_DATA_INDEX: Short = 1

    const val FIELD_NUM_OFFICIAL_DISTANCE_M: Int = 9
    const val FIELD_NUM_OFFICIAL_TIME_MS: Int = 10
    const val FIELD_NUM_DISTANCE_CATEGORY: Int = 11
    const val FIELD_NUM_PLACE_OVERALL: Int = 12
    const val FIELD_NUM_TOTAL_FINISHERS: Int = 13
    const val FIELD_NUM_AGE_GROUP: Int = 14
    const val FIELD_NUM_PLACE_AGE_GROUP: Int = 15
    const val FIELD_NUM_TOTAL_AGE_GROUP_FINISHERS: Int = 16
    const val FIELD_NUM_PLACE_GENDER: Int = 17
    const val FIELD_NUM_TOTAL_GENDER_FINISHERS: Int = 18
    const val FIELD_NUM_BIB_NUMBER: Int = 19
    const val FIELD_NUM_SWIM_TIME_MS: Int = 20
    const val FIELD_NUM_SWIM_DISTANCE_M: Int = 21
    const val FIELD_NUM_T1_TIME_MS: Int = 22
    const val FIELD_NUM_BIKE_TIME_MS: Int = 23
    const val FIELD_NUM_BIKE_DISTANCE_M: Int = 24
    const val FIELD_NUM_T2_TIME_MS: Int = 25
    const val FIELD_NUM_RUN_TIME_MS: Int = 26
    const val FIELD_NUM_RUN_DISTANCE_M: Int = 27
    const val FIELD_NUM_RACE_SPORT: Int = 28

    const val NAME_OFFICIAL_DISTANCE_M: String = "official_distance_m"
    const val NAME_OFFICIAL_TIME_MS: String = "official_time_ms"
    const val NAME_DISTANCE_CATEGORY: String = "distance_category"
    const val NAME_PLACE_OVERALL: String = "place_overall"
    const val NAME_TOTAL_FINISHERS: String = "total_finishers"
    const val NAME_AGE_GROUP: String = "age_group"
    const val NAME_PLACE_AGE_GROUP: String = "place_age_group"
    const val NAME_TOTAL_AGE_GROUP_FINISHERS: String = "total_age_group_finishers"
    const val NAME_PLACE_GENDER: String = "place_gender"
    const val NAME_TOTAL_GENDER_FINISHERS: String = "total_gender_finishers"
    const val NAME_BIB_NUMBER: String = "bib_number"
    const val NAME_SWIM_TIME_MS: String = "swim_time_ms"
    const val NAME_SWIM_DISTANCE_M: String = "swim_distance_m"
    const val NAME_T1_TIME_MS: String = "t1_time_ms"
    const val NAME_BIKE_TIME_MS: String = "bike_time_ms"
    const val NAME_BIKE_DISTANCE_M: String = "bike_distance_m"
    const val NAME_T2_TIME_MS: String = "t2_time_ms"
    const val NAME_RUN_TIME_MS: String = "run_time_ms"
    const val NAME_RUN_DISTANCE_M: String = "run_distance_m"
    const val NAME_RACE_SPORT: String = "race_sport"

    private const val MAX_VALID_UINT32: Long = 0xFFFFFFFEL

    /**
     * Holds header-registered [FieldDescriptionMesg] instances paired with the values
     * to attach to [SessionMesg]. Only populated non-null fields are registered so
     * non-race FIT exports remain byte-identical and unset optional fields decode as `null`.
     */
    class PreparedFields internal constructor(
        internal val entries: List<Pair<FieldDescriptionMesg, Any>>
    )

    fun prepareFieldDescriptions(encoder: FileEncoder, raceResult: RaceResult?): PreparedFields? {
        if (raceResult == null || !raceResult.hasFitCoreMetadata()) return null
        val entries = ArrayList<Pair<FieldDescriptionMesg, Any>>(11)

        fun register(fieldNum: Int, baseType: Int, name: String, value: Any, units: String? = null) {
            val desc = FieldDescriptionMesg().apply {
                developerDataIndex = DEV_DATA_INDEX
                fieldDefinitionNumber = fieldNum.toShort()
                fitBaseTypeId = baseType.toShort()
                setFieldName(0, name)
                if (units != null) {
                    setUnits(0, units)
                }
            }
            encoder.write(desc)
            entries.add(desc to value)
        }

        raceResult.officialDistanceM?.takeIf { it.isFinite() && it > 0.0 }?.let {
            register(FIELD_NUM_OFFICIAL_DISTANCE_M, Fit.BASE_TYPE_FLOAT64, NAME_OFFICIAL_DISTANCE_M, it, "m")
        }
        raceResult.officialTimeMs?.takeIf { it > 0L }?.let { rawMs ->
            val clampedMs = rawMs.coerceAtMost(MAX_VALID_UINT32)
            register(FIELD_NUM_OFFICIAL_TIME_MS, Fit.BASE_TYPE_UINT32, NAME_OFFICIAL_TIME_MS, clampedMs, "ms")
        }
        raceResult.distanceCategory?.trim()?.takeIf { it.isNotEmpty() }?.let {
            register(FIELD_NUM_DISTANCE_CATEGORY, Fit.BASE_TYPE_STRING, NAME_DISTANCE_CATEGORY, it)
        }
        raceResult.placeOverall?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_PLACE_OVERALL, Fit.BASE_TYPE_UINT32, NAME_PLACE_OVERALL, it.toLong())
        }
        raceResult.totalFinishers?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_TOTAL_FINISHERS, Fit.BASE_TYPE_UINT32, NAME_TOTAL_FINISHERS, it.toLong())
        }
        raceResult.ageGroup?.trim()?.takeIf { it.isNotEmpty() }?.let {
            register(FIELD_NUM_AGE_GROUP, Fit.BASE_TYPE_STRING, NAME_AGE_GROUP, it)
        }
        raceResult.placeAgeGroup?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_PLACE_AGE_GROUP, Fit.BASE_TYPE_UINT32, NAME_PLACE_AGE_GROUP, it.toLong())
        }
        raceResult.totalAgeGroupFinishers?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_TOTAL_AGE_GROUP_FINISHERS, Fit.BASE_TYPE_UINT32, NAME_TOTAL_AGE_GROUP_FINISHERS, it.toLong())
        }
        raceResult.placeGender?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_PLACE_GENDER, Fit.BASE_TYPE_UINT32, NAME_PLACE_GENDER, it.toLong())
        }
        raceResult.totalGenderFinishers?.takeIf { it > 0 }?.let {
            register(FIELD_NUM_TOTAL_GENDER_FINISHERS, Fit.BASE_TYPE_UINT32, NAME_TOTAL_GENDER_FINISHERS, it.toLong())
        }
        raceResult.bibNumber?.trim()?.takeIf { it.isNotEmpty() }?.let {
            register(FIELD_NUM_BIB_NUMBER, Fit.BASE_TYPE_STRING, NAME_BIB_NUMBER, it)
        }
        registerTriathlonFields(raceResult, ::register)

        return if (entries.isEmpty()) null else PreparedFields(entries)
    }

    private fun registerTriathlonFields(
        raceResult: RaceResult,
        register: (Int, Int, String, Any, String?) -> Unit
    ) {
        val splits = raceResult.triathlonSplits
        registerOptionalSplitTime(splits?.swimTimeMs, FIELD_NUM_SWIM_TIME_MS, NAME_SWIM_TIME_MS, register)
        registerOptionalSplitDist(splits?.swimDistanceM, FIELD_NUM_SWIM_DISTANCE_M, NAME_SWIM_DISTANCE_M, register)
        registerOptionalSplitTime(splits?.t1TimeMs, FIELD_NUM_T1_TIME_MS, NAME_T1_TIME_MS, register)
        registerOptionalSplitTime(splits?.bikeTimeMs, FIELD_NUM_BIKE_TIME_MS, NAME_BIKE_TIME_MS, register)
        registerOptionalSplitDist(splits?.bikeDistanceM, FIELD_NUM_BIKE_DISTANCE_M, NAME_BIKE_DISTANCE_M, register)
        registerOptionalSplitTime(splits?.t2TimeMs, FIELD_NUM_T2_TIME_MS, NAME_T2_TIME_MS, register)
        registerOptionalSplitTime(splits?.runTimeMs, FIELD_NUM_RUN_TIME_MS, NAME_RUN_TIME_MS, register)
        registerOptionalSplitDist(splits?.runDistanceM, FIELD_NUM_RUN_DISTANCE_M, NAME_RUN_DISTANCE_M, register)
        if (raceResult.isTriathlon()) {
            register(
                FIELD_NUM_RACE_SPORT,
                Fit.BASE_TYPE_STRING,
                NAME_RACE_SPORT,
                RaceSportType.TRIATHLON.storageKey,
                null
            )
        }
    }

    private fun registerOptionalSplitTime(
        timeMs: Long?,
        fieldNum: Int,
        name: String,
        register: (Int, Int, String, Any, String?) -> Unit
    ) {
        timeMs?.takeIf { it > 0L }?.let {
            register(fieldNum, Fit.BASE_TYPE_UINT32, name, it.coerceAtMost(MAX_VALID_UINT32), "ms")
        }
    }

    private fun registerOptionalSplitDist(
        meters: Double?,
        fieldNum: Int,
        name: String,
        register: (Int, Int, String, Any, String?) -> Unit
    ) {
        meters?.takeIf { it.isFinite() && it > 0.0 }?.let {
            register(fieldNum, Fit.BASE_TYPE_FLOAT64, name, it, "m")
        }
    }

    fun attachToSession(
        sessionMesg: SessionMesg,
        metaDevDataIdMesg: DeveloperDataIdMesg,
        prepared: PreparedFields?
    ) {
        if (prepared == null) return
        for ((desc, value) in prepared.entries) {
            val field = DeveloperField(desc, metaDevDataIdMesg)
            field.setValue(value)
            sessionMesg.addDeveloperField(field)
        }
    }

    /**
     * Stateful accumulator used by `FitWorkoutParser` strictly inside the
     * `matchesAppId(..., APP_METADATA_DEVELOPER_DATA_ID)` guard.
     */
    class Decoder {
        private var officialDistanceM: Double? = null
        private var officialTimeMs: Long? = null
        private var distanceCategory: String? = null
        private var placeOverall: Int? = null
        private var totalFinishers: Int? = null
        private var ageGroup: String? = null
        private var placeAgeGroup: Int? = null
        private var totalAgeGroupFinishers: Int? = null
        private var placeGender: Int? = null
        private var totalGenderFinishers: Int? = null
        private var bibNumber: String? = null
        private var swimTimeMs: Long? = null
        private var swimDistanceM: Double? = null
        private var t1TimeMs: Long? = null
        private var bikeTimeMs: Long? = null
        private var bikeDistanceM: Double? = null
        private var t2TimeMs: Long? = null
        private var runTimeMs: Long? = null
        private var runDistanceM: Double? = null
        private var raceSport: String? = null
        private var anyDecoded: Boolean = false

        fun consume(devField: DeveloperField) {
            val fieldName = devField.name
            val num = devField.num
            when {
                fieldName == NAME_OFFICIAL_DISTANCE_M || num == FIELD_NUM_OFFICIAL_DISTANCE_M -> {
                    val v = devField.doubleValue ?: (devField.value as? Number)?.toDouble()
                    if (v != null && v.isFinite() && v > 0.0) {
                        officialDistanceM = v
                        anyDecoded = true
                    }
                }
                fieldName == NAME_OFFICIAL_TIME_MS || num == FIELD_NUM_OFFICIAL_TIME_MS -> {
                    val v = readUnsignedLong(devField)
                    if (v != null && v > 0L) {
                        officialTimeMs = v
                        anyDecoded = true
                    }
                }
                fieldName == NAME_DISTANCE_CATEGORY || num == FIELD_NUM_DISTANCE_CATEGORY -> {
                    readNonBlankString(devField)?.let {
                        distanceCategory = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_PLACE_OVERALL || num == FIELD_NUM_PLACE_OVERALL -> {
                    readPositiveInt(devField)?.let {
                        placeOverall = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_TOTAL_FINISHERS || num == FIELD_NUM_TOTAL_FINISHERS -> {
                    readPositiveInt(devField)?.let {
                        totalFinishers = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_AGE_GROUP || num == FIELD_NUM_AGE_GROUP -> {
                    readNonBlankString(devField)?.let {
                        ageGroup = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_PLACE_AGE_GROUP || num == FIELD_NUM_PLACE_AGE_GROUP -> {
                    readPositiveInt(devField)?.let {
                        placeAgeGroup = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_TOTAL_AGE_GROUP_FINISHERS || num == FIELD_NUM_TOTAL_AGE_GROUP_FINISHERS -> {
                    readPositiveInt(devField)?.let {
                        totalAgeGroupFinishers = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_PLACE_GENDER || num == FIELD_NUM_PLACE_GENDER -> {
                    readPositiveInt(devField)?.let {
                        placeGender = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_TOTAL_GENDER_FINISHERS || num == FIELD_NUM_TOTAL_GENDER_FINISHERS -> {
                    readPositiveInt(devField)?.let {
                        totalGenderFinishers = it
                        anyDecoded = true
                    }
                }
                fieldName == NAME_BIB_NUMBER || num == FIELD_NUM_BIB_NUMBER -> {
                    readNonBlankString(devField)?.let {
                        bibNumber = it
                        anyDecoded = true
                    }
                }
                else -> consumeTriathlonField(devField, fieldName, num)
            }
        }

        private fun consumeTriathlonField(devField: DeveloperField, fieldName: String?, num: Int) {
            when {
                fieldName == NAME_SWIM_TIME_MS || num == FIELD_NUM_SWIM_TIME_MS ->
                    readUnsignedLong(devField)?.takeIf { it > 0L }?.let { swimTimeMs = it; anyDecoded = true }
                fieldName == NAME_SWIM_DISTANCE_M || num == FIELD_NUM_SWIM_DISTANCE_M ->
                    readPositiveDouble(devField)?.let { swimDistanceM = it; anyDecoded = true }
                fieldName == NAME_T1_TIME_MS || num == FIELD_NUM_T1_TIME_MS ->
                    readUnsignedLong(devField)?.takeIf { it > 0L }?.let { t1TimeMs = it; anyDecoded = true }
                fieldName == NAME_BIKE_TIME_MS || num == FIELD_NUM_BIKE_TIME_MS ->
                    readUnsignedLong(devField)?.takeIf { it > 0L }?.let { bikeTimeMs = it; anyDecoded = true }
                fieldName == NAME_BIKE_DISTANCE_M || num == FIELD_NUM_BIKE_DISTANCE_M ->
                    readPositiveDouble(devField)?.let { bikeDistanceM = it; anyDecoded = true }
                fieldName == NAME_T2_TIME_MS || num == FIELD_NUM_T2_TIME_MS ->
                    readUnsignedLong(devField)?.takeIf { it > 0L }?.let { t2TimeMs = it; anyDecoded = true }
                fieldName == NAME_RUN_TIME_MS || num == FIELD_NUM_RUN_TIME_MS ->
                    readUnsignedLong(devField)?.takeIf { it > 0L }?.let { runTimeMs = it; anyDecoded = true }
                fieldName == NAME_RUN_DISTANCE_M || num == FIELD_NUM_RUN_DISTANCE_M ->
                    readPositiveDouble(devField)?.let { runDistanceM = it; anyDecoded = true }
                fieldName == NAME_RACE_SPORT || num == FIELD_NUM_RACE_SPORT ->
                    readNonBlankString(devField)?.let { raceSport = it; anyDecoded = true }
            }
        }

        fun buildOrNull(): RaceResult? {
            if (!anyDecoded) return null
            val splits = TriathlonSplits(
                swimTimeMs = swimTimeMs,
                swimDistanceM = swimDistanceM,
                t1TimeMs = t1TimeMs,
                bikeTimeMs = bikeTimeMs,
                bikeDistanceM = bikeDistanceM,
                t2TimeMs = t2TimeMs,
                runTimeMs = runTimeMs,
                runDistanceM = runDistanceM
            ).takeIf { it.hasAnySplit() }
            return RaceResult(
                bSport = raceSport,
                officialDistanceM = officialDistanceM,
                officialTimeMs = officialTimeMs,
                distanceCategory = distanceCategory,
                placeOverall = placeOverall,
                totalFinishers = totalFinishers,
                ageGroup = ageGroup,
                placeAgeGroup = placeAgeGroup,
                totalAgeGroupFinishers = totalAgeGroupFinishers,
                placeGender = placeGender,
                totalGenderFinishers = totalGenderFinishers,
                bibNumber = bibNumber,
                triathlonSplits = splits
            )
        }

        private fun readPositiveDouble(devField: DeveloperField): Double? {
            val v = devField.doubleValue ?: (devField.value as? Number)?.toDouble() ?: return null
            return v.takeIf { it.isFinite() && it > 0.0 }
        }

        private fun readUnsignedLong(devField: DeveloperField): Long? {
            val raw = devField.longValue ?: (devField.value as? Number)?.toLong() ?: return null
            val unsigned = if (raw < 0L) raw and 0xFFFFFFFFL else raw
            if (unsigned == Fit.UINT32_INVALID) return null
            return unsigned
        }

        private fun readPositiveInt(devField: DeveloperField): Int? {
            val raw = readUnsignedLong(devField) ?: return null
            if (raw <= 0L || raw > Int.MAX_VALUE.toLong()) return null
            return raw.toInt()
        }

        private fun readNonBlankString(devField: DeveloperField): String? {
            val s = devField.stringValue ?: (devField.value as? String) ?: return null
            return s.trim().takeIf { it.isNotEmpty() }
        }
    }
}
