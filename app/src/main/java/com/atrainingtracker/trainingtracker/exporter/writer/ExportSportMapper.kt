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

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.PoolLengthUnit
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.garmin.fit.DisplayMeasure
import com.garmin.fit.Sport
import com.garmin.fit.SubSport
import java.util.Locale

/**
 * Canonical Golden Cheetah metadata tag pair for `RIDE.TAGS` (`REQ-DAT-027`).
 */
data class GoldenCheetahSportTags(
    val sport: String,
    val subSport: String?
)

/**
 * Canonical Garmin FIT protocol sport, subsport, and optional pool metadata (`REQ-DAT-018`).
 */
data class FitSportMapping(
    val sport: Sport,
    val subSport: SubSport,
    val sessionPoolLengthMeters: Float? = null,
    val sessionPoolLengthUnit: DisplayMeasure? = null
)

/**
 * Shared sport & subsport canonicalizer for Golden Cheetah JSON (`GCFileWriter`)
 * and Garmin FIT (`FitFileWriter`) exports (`ATT-10079`, `REQ-DAT-027`, `REQ-DAT-018`).
 */
object ExportSportMapper {

    const val GC_SPORT_BIKE = "Bike"
    const val GC_SPORT_RUN = "Run"
    const val GC_SPORT_WALK = "Walk"
    const val GC_SPORT_SWIM = "Swim"

    const val GC_SUBSPORT_MOUNTAIN = "Mountain"
    const val GC_SUBSPORT_GRAVEL_CYCLING = "Gravel Cycling"
    const val GC_SUBSPORT_INDOOR_CYCLING = "Indoor Cycling"
    const val GC_SUBSPORT_HIKING = "Hiking"
    const val GC_SUBSPORT_INDOOR_WALKING = "Indoor Walking"
    const val GC_SUBSPORT_TREADMILL = "Treadmill"
    const val GC_SUBSPORT_LAP_SWIMMING = "Lap Swimming"

    private val CYCLING_GC_SUBSPORT_PRESETS = listOf(
        "Road", GC_SUBSPORT_MOUNTAIN, GC_SUBSPORT_GRAVEL_CYCLING, GC_SUBSPORT_INDOOR_CYCLING,
        "Cyclocross", "Track Cycling", "Virtual Activity", "E-Bike", "Commuting"
    )
    private val RUN_WALK_GC_SUBSPORT_PRESETS = listOf(
        "Trail", "Track", GC_SUBSPORT_TREADMILL, GC_SUBSPORT_HIKING,
        GC_SUBSPORT_INDOOR_WALKING, "Street", "Virtual Activity"
    )
    private val GENERAL_GC_SUBSPORT_PRESETS = listOf(
        GC_SUBSPORT_LAP_SWIMMING, "Open Water", "Indoor Rowing",
        "Strength Training", "Cardio Training", "Yoga", "Virtual Activity"
    )

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")

    private val VIRTUAL_STRAVA_ALIASES = setOf(
        "virtualride",
        "virtual ride",
        "virtualrun",
        "virtual run"
    )

    private val SWIM_GC_ALIASES = setOf(
        "swim",
        "swimming",
        "schwimmen",
        "natación",
        "natacion",
        "natation",
        "nuoto",
        "水泳",
        "スイム",
        "スイミング",
        "zwemmen",
        "pływanie",
        "plywanie",
        "natação",
        "natacao"
    )
    private val SWIM_TCX_ALIASES = SWIM_GC_ALIASES + "nadar"

    private val GRAVEL_GC_ALIASES = setOf(
        "gravel",
        "gravel cycling",
        "gravel_cycling",
        "gravelbike",
        "gravel bike",
        "gravel-bike-fahrt",
        "gravelride",
        "gravel ride",
        "gravelrit",
        "グラベル",
        "グラベルライド"
    )
    private val GRAVEL_STRAVA_ALIASES = setOf("gravelride", "gravel ride")
    private val GRAVEL_UI_TOKENS = setOf(
        "gravel",
        "gravelbike",
        "gravelrit",
        "グラベル",
        "グラベルライド"
    )

    private val MTB_GC_ALIASES = setOf(
        "mtb",
        "mountain",
        "mountain bike",
        "mountainbike",
        "mountain_bike",
        "mountainbiking",
        "mountainbiken",
        "mountainbikerit",
        "e-mountainbikerit",
        "vtt",
        "vtt électrique",
        "vtt electrique",
        "btt",
        "btt elétrica",
        "btt eletrica",
        "bicicleta de montaña",
        "bicicleta de montana",
        "mountain bike elettrica",
        "jazda na rowerze górskim",
        "rower górski",
        "rower gorski",
        "マウンテンバイク",
        "e-マウンテンバイク"
    )
    private val MTB_STRAVA_ALIASES = setOf(
        "mountainbikeride",
        "mountain bike ride",
        "emountainbikeride",
        "e-mountain bike ride"
    )
    private val MTB_UI_TOKENS = setOf(
        "mtb",
        "mountainbike",
        "mountainbiking",
        "mountainbiken",
        "mountainbikerit",
        "vtt",
        "btt",
        "マウンテンバイク"
    )

    private val BIKE_GC_ALIASES = setOf(
        "bike",
        "cycling",
        "biking",
        "ride",
        "road",
        "radfahren",
        "radeln",
        "radfahrt",
        "bici",
        "ciclismo",
        "vélo",
        "velo",
        "cyclisme",
        "giro",
        "バイク",
        "サイクリング",
        "ライド",
        "fietsen",
        "fiets",
        "rit",
        "wielrennen",
        "rower",
        "kolarstwo",
        "jazda",
        "pedalada"
    ) + GRAVEL_GC_ALIASES + MTB_GC_ALIASES
    private val BIKE_TCX_ALIASES = setOf(
        "biking",
        "radfahren",
        "ciclismo",
        "vélo",
        "velo",
        "サイクリング",
        "fietsen",
        "kolarstwo"
    )
    private val BIKE_STRAVA_ALIASES = setOf(
        "ride",
        "virtualride",
        "virtual ride",
        "ebikeride",
        "e-bike ride",
        "velomobile",
        "handcycle"
    ) + GRAVEL_STRAVA_ALIASES + MTB_STRAVA_ALIASES
    private val BIKE_UI_TOKENS = setOf(
        "bike",
        "cycling",
        "biking",
        "radfahren",
        "radeln",
        "radfahrt",
        "bici",
        "ciclismo",
        "vélo",
        "velo",
        "cyclisme",
        "バイク",
        "サイクリング",
        "fietsen",
        "fiets",
        "wielrennen",
        "rower",
        "kolarstwo",
        "pedalada"
    ) + GRAVEL_UI_TOKENS + MTB_UI_TOKENS

    private val HIKE_GC_ALIASES = setOf(
        "hike",
        "hiking",
        "wandern",
        "wanderung",
        "senderismo",
        "randonnée",
        "randonnee",
        "escursione",
        "escursionismo",
        "ハイキング",
        "hiken",
        "wędrówka",
        "wedrowka",
        "wędrówki",
        "wedrowki",
        "trilha",
        "caminhada"
    )
    // "caminhada" is excluded from HIKE_TCX_ALIASES because pt TCX_Sport_Types[1] uses "Caminhada" for Walking.
    private val HIKE_TCX_ALIASES = setOf(
        "hike",
        "hiking",
        "wandern",
        "wanderung",
        "senderismo",
        "randonnée",
        "randonnee",
        "escursione",
        "escursionismo",
        "ハイキング",
        "hiken",
        "wędrówka",
        "wedrowka",
        "wędrówki",
        "wedrowki",
        "trilha"
    )
    private val HIKE_UI_TOKENS = HIKE_TCX_ALIASES

    private val WALK_GC_ALIASES = setOf(
        "walk",
        "walking",
        "indoor walking",
        "indoor_walking",
        "gehen",
        "spaziergang",
        "spazieren",
        "caminar",
        "marche",
        "marcher",
        "camminata",
        "camminare",
        "ウォーク",
        "ウォーキング",
        "wandelen",
        "wandeling",
        "spacer",
        "chodzenie",
        "caminhar"
    )
    private val WALK_TCX_ALIASES = setOf(
        "walking",
        "gehen",
        "caminar",
        "marche",
        "camminata",
        "ウォーキング",
        "wandelen",
        "chodzenie",
        "caminhada"
    )
    private val WALK_UI_TOKENS = setOf(
        "walk",
        "walking",
        "gehen",
        "spaziergang",
        "spazieren",
        "caminar",
        "marche",
        "marcher",
        "camminata",
        "camminare",
        "ウォーク",
        "ウォーキング",
        "wandelen",
        "wandeling",
        "spacer",
        "chodzenie",
        "caminhar"
    )

    private val RUN_GC_ALIASES = setOf(
        "run",
        "running",
        "trailrun",
        "trail run",
        "trail running",
        "laufen",
        "lauf",
        "correr",
        "carrera",
        "course",
        "corsa",
        "ラン",
        "ランニング",
        "トレイルラン",
        "hardlopen",
        "loop",
        "bieg",
        "bieganie",
        "corrida"
    )
    private val RUN_STRAVA_ALIASES = setOf(
        "run",
        "trailrun",
        "trail run",
        "virtualrun",
        "virtual run"
    )
    private val RUN_TCX_ALIASES = setOf(
        "running",
        "laufen",
        "correr",
        "course",
        "corsa",
        "ランニング",
        "hardlopen",
        "bieganie",
        "corrida"
    )
    private val RUN_UI_TOKENS = setOf(
        "run",
        "running",
        "trailrun",
        "laufen",
        "lauf",
        "correr",
        "carrera",
        "course",
        "corsa",
        "ラン",
        "ランニング",
        "トレイルラン",
        "hardlopen",
        "bieg",
        "bieganie",
        "corrida"
    )

    private enum class CanonicalDiscipline {
        SWIM,
        CYCLING_GRAVEL,
        CYCLING_MTB,
        CYCLING_GENERIC,
        HIKE,
        WALK,
        RUN,
        OTHER
    }

    private data class SportContext(
        val bSportType: BSportType,
        val gcName: String?,
        val gcSubSport: String?,
        val stravaName: String?,
        val tcxName: String?,
        val uiName: String,
        val indoorTrainerSession: Boolean,
        val isIndoorSportType: Boolean,
        val poolLengthMeters: Float?,
        val poolLengthUnit: DisplayMeasure?
    )

    /**
     * Returns deduplicated canonical Golden Cheetah SubSport suggestions ordered with the most
     * relevant presets for the given sport metadata first (`REQ-SET-143.3`).
     */
    @JvmStatic
    fun recommendedGcSubSportsFor(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiName: String?
    ): List<String> {
        val orderedGroups = when (classify(bSportType, gcName, stravaName, tcxName, uiName)) {
            CanonicalDiscipline.CYCLING_GRAVEL,
            CanonicalDiscipline.CYCLING_MTB,
            CanonicalDiscipline.CYCLING_GENERIC -> listOf(
                CYCLING_GC_SUBSPORT_PRESETS,
                RUN_WALK_GC_SUBSPORT_PRESETS,
                GENERAL_GC_SUBSPORT_PRESETS
            )
            CanonicalDiscipline.RUN,
            CanonicalDiscipline.WALK,
            CanonicalDiscipline.HIKE -> listOf(
                RUN_WALK_GC_SUBSPORT_PRESETS,
                CYCLING_GC_SUBSPORT_PRESETS,
                GENERAL_GC_SUBSPORT_PRESETS
            )
            CanonicalDiscipline.SWIM,
            CanonicalDiscipline.OTHER -> listOf(
                GENERAL_GC_SUBSPORT_PRESETS,
                CYCLING_GC_SUBSPORT_PRESETS,
                RUN_WALK_GC_SUBSPORT_PRESETS
            )
        }
        val merged = LinkedHashSet<String>()
        orderedGroups.forEach { group -> merged.addAll(group) }
        return merged.toList()
    }

    /**
     * Returns `true` when the supplied sport metadata represents a swimming sport.
     */
    @JvmStatic
    fun isSwimmingSport(
        gcName: String?,
        stravaName: String?,
        tcxName: String?
    ): Boolean {
        val gcLower = normalize(gcName)
        val stravaLower = normalize(stravaName)
        val tcxLower = normalize(tcxName)
        return tcxLower.contains("swim") ||
            tcxLower in SWIM_TCX_ALIASES ||
            stravaLower == "swim" ||
            gcLower in SWIM_GC_ALIASES
    }

    /**
     * Resolves canonical Golden Cheetah `Sport` and optional `SubSport` tags from [SportTypesRepository]
     * applying configurable `gcSubSport` override & indoor session precedence (`REQ-DAT-027`, `REQ-SET-143.2`).
     */
    @JvmStatic
    fun resolveGoldenCheetahTags(
        context: Context,
        sportTypesRepo: SportTypesRepository,
        sportTypeId: Long,
        indoorTrainerSession: Boolean
    ): GoldenCheetahSportTags {
        val sc = readSportContext(context, sportTypesRepo, sportTypeId, indoorTrainerSession)
        return resolveGoldenCheetahTags(
            bSportType = sc.bSportType,
            gcName = sc.gcName,
            stravaName = sc.stravaName,
            tcxName = sc.tcxName,
            uiName = sc.uiName,
            isIndoorSession = sc.indoorTrainerSession,
            hasPoolLength = (sc.poolLengthMeters ?: 0.0f) > 0.0f,
            configuredGcSubSport = sc.gcSubSport,
            isIndoorSportType = sc.isIndoorSportType
        )
    }

    /**
     * Resolves canonical Golden Cheetah `Sport` and optional `SubSport` tags (`REQ-DAT-027`).
     */
    @JvmStatic
    fun resolveGoldenCheetahTags(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiName: String?,
        isIndoorSession: Boolean,
        hasPoolLength: Boolean
    ): GoldenCheetahSportTags = resolveGoldenCheetahTags(
        bSportType = bSportType,
        gcName = gcName,
        stravaName = stravaName,
        tcxName = tcxName,
        uiName = uiName,
        isIndoorSession = isIndoorSession,
        hasPoolLength = hasPoolLength,
        configuredGcSubSport = null,
        isIndoorSportType = false
    )

    /**
     * Resolves canonical Golden Cheetah `Sport` and optional `SubSport` tags with 3-tier precedence:
     * (1) workout-level [isIndoorSession] on indoor-capable disciplines (`Bike*`, `Run`, `Walk`, `Swim`),
     * (2) explicit non-blank [configuredGcSubSport] across all sport types (incl. custom/`OTHER`),
     * (3) automatic `ATT-10079` canonical fallback when [configuredGcSubSport] is blank (`REQ-SET-143.2`).
     */
    @JvmStatic
    @Suppress("LongParameterList")
    fun resolveGoldenCheetahTags(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiName: String?,
        isIndoorSession: Boolean,
        hasPoolLength: Boolean,
        configuredGcSubSport: String?,
        isIndoorSportType: Boolean = false
    ): GoldenCheetahSportTags {
        val discipline = classify(bSportType, gcName, stravaName, tcxName, uiName)
        val sport = resolveGoldenCheetahSportName(discipline, gcName)
        val normalizedOverride = configuredGcSubSport?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveIndoor = isIndoorSession || isIndoorSportType || isVirtualStravaSport(stravaName)
        val indoorOverride = if (isIndoorSession) resolveIndoorOverrideGcSubSport(discipline) else null
        val subSport = indoorOverride
            ?: normalizedOverride
            ?: resolveFallbackGcSubSport(discipline, effectiveIndoor, hasPoolLength)
        return GoldenCheetahSportTags(sport = sport, subSport = subSport)
    }

    private fun resolveGoldenCheetahSportName(discipline: CanonicalDiscipline, gcName: String?): String =
        when (discipline) {
            CanonicalDiscipline.SWIM -> GC_SPORT_SWIM
            CanonicalDiscipline.CYCLING_GRAVEL,
            CanonicalDiscipline.CYCLING_MTB,
            CanonicalDiscipline.CYCLING_GENERIC -> GC_SPORT_BIKE
            CanonicalDiscipline.HIKE,
            CanonicalDiscipline.WALK -> GC_SPORT_WALK
            CanonicalDiscipline.RUN -> GC_SPORT_RUN
            CanonicalDiscipline.OTHER -> gcName?.trim().orEmpty()
        }

    private fun resolveIndoorOverrideGcSubSport(discipline: CanonicalDiscipline): String? =
        when (discipline) {
            CanonicalDiscipline.SWIM -> GC_SUBSPORT_LAP_SWIMMING
            CanonicalDiscipline.CYCLING_GRAVEL,
            CanonicalDiscipline.CYCLING_MTB,
            CanonicalDiscipline.CYCLING_GENERIC -> GC_SUBSPORT_INDOOR_CYCLING
            CanonicalDiscipline.WALK -> GC_SUBSPORT_INDOOR_WALKING
            CanonicalDiscipline.RUN -> GC_SUBSPORT_TREADMILL
            CanonicalDiscipline.HIKE,
            CanonicalDiscipline.OTHER -> null
        }

    private fun resolveFallbackGcSubSport(
        discipline: CanonicalDiscipline,
        effectiveIndoor: Boolean,
        hasPoolLength: Boolean
    ): String? = when (discipline) {
        CanonicalDiscipline.SWIM -> if (effectiveIndoor || hasPoolLength) GC_SUBSPORT_LAP_SWIMMING else null
        CanonicalDiscipline.CYCLING_GRAVEL ->
            if (effectiveIndoor) GC_SUBSPORT_INDOOR_CYCLING else GC_SUBSPORT_GRAVEL_CYCLING
        CanonicalDiscipline.CYCLING_MTB ->
            if (effectiveIndoor) GC_SUBSPORT_INDOOR_CYCLING else GC_SUBSPORT_MOUNTAIN
        CanonicalDiscipline.CYCLING_GENERIC -> if (effectiveIndoor) GC_SUBSPORT_INDOOR_CYCLING else null
        CanonicalDiscipline.HIKE -> GC_SUBSPORT_HIKING
        CanonicalDiscipline.WALK -> if (effectiveIndoor) GC_SUBSPORT_INDOOR_WALKING else null
        CanonicalDiscipline.RUN -> if (effectiveIndoor) GC_SUBSPORT_TREADMILL else null
        CanonicalDiscipline.OTHER -> null
    }

    /**
     * Resolves canonical Garmin FIT [Sport], [SubSport], and pool length from [SportTypesRepository].
     */
    @JvmStatic
    fun resolveFitSport(
        context: Context,
        sportTypesRepo: SportTypesRepository,
        sportTypeId: Long,
        indoorTrainerSession: Boolean
    ): FitSportMapping {
        val sc = readSportContext(context, sportTypesRepo, sportTypeId, indoorTrainerSession)
        val hasPoolLength = (sc.poolLengthMeters ?: 0.0f) > 0.0f
        val mapped = resolveFitSport(
            bSportType = sc.bSportType,
            gcName = sc.gcName,
            stravaName = sc.stravaName,
            tcxName = sc.tcxName,
            uiName = sc.uiName,
            isIndoorSession = sc.indoorTrainerSession || sc.isIndoorSportType,
            hasPoolLength = hasPoolLength
        )
        return mapped.copy(
            sessionPoolLengthMeters = sc.poolLengthMeters,
            sessionPoolLengthUnit = sc.poolLengthUnit
        )
    }

    /**
     * Resolves canonical Garmin FIT [Sport] and [SubSport] enums (`REQ-DAT-018`).
     */
    @JvmStatic
    fun resolveFitSport(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiName: String?,
        isIndoorSession: Boolean,
        hasPoolLength: Boolean
    ): FitSportMapping {
        val effectiveIndoor = isIndoorSession || isVirtualStravaSport(stravaName)
        val discipline = classify(bSportType, gcName, stravaName, tcxName, uiName)
        return when (discipline) {
            CanonicalDiscipline.SWIM -> FitSportMapping(
                sport = Sport.SWIMMING,
                subSport = if (effectiveIndoor || hasPoolLength) SubSport.LAP_SWIMMING else SubSport.GENERIC
            )
            CanonicalDiscipline.CYCLING_GRAVEL -> FitSportMapping(
                sport = Sport.CYCLING,
                subSport = if (effectiveIndoor) SubSport.INDOOR_CYCLING else SubSport.GRAVEL_CYCLING
            )
            CanonicalDiscipline.CYCLING_MTB -> FitSportMapping(
                sport = Sport.CYCLING,
                subSport = if (effectiveIndoor) SubSport.INDOOR_CYCLING else SubSport.MOUNTAIN
            )
            CanonicalDiscipline.CYCLING_GENERIC -> FitSportMapping(
                sport = Sport.CYCLING,
                subSport = if (effectiveIndoor) SubSport.INDOOR_CYCLING else SubSport.GENERIC
            )
            CanonicalDiscipline.HIKE -> FitSportMapping(
                sport = Sport.HIKING,
                subSport = SubSport.GENERIC
            )
            CanonicalDiscipline.WALK -> FitSportMapping(
                sport = Sport.WALKING,
                subSport = if (effectiveIndoor) SubSport.INDOOR_WALKING else SubSport.GENERIC
            )
            CanonicalDiscipline.RUN -> FitSportMapping(
                sport = Sport.RUNNING,
                subSport = if (effectiveIndoor) SubSport.TREADMILL else SubSport.GENERIC
            )
            CanonicalDiscipline.OTHER -> FitSportMapping(
                sport = if (effectiveIndoor) Sport.FITNESS_EQUIPMENT else Sport.GENERIC,
                subSport = SubSport.GENERIC
            )
        }
    }

    private fun readSportContext(
        context: Context,
        sportTypesRepo: SportTypesRepository,
        sportTypeId: Long,
        indoorTrainerSession: Boolean
    ): SportContext {
        val bSport = sportTypesRepo.getBSportType(sportTypeId)
        val tcxName = sportTypesRepo.getTcxName(sportTypeId)
        val stravaName = sportTypesRepo.getStravaName(sportTypeId)
        val gcName = sportTypesRepo.getGcName(sportTypeId)
        val gcSubSport = sportTypesRepo.getGcSubSport(sportTypeId)
        val uiName = sportTypesRepo.getUIName(sportTypeId)
        val isIndoorSport = sportTypesRepo.isIndoorSportType(sportTypeId) ||
            SportTypesRepository.isIndoorName(gcName) ||
            isVirtualStravaSport(stravaName)

        var poolLengthMeters: Float? = null
        var poolLengthUnit: DisplayMeasure? = null
        val isSwim = isSwimmingSport(gcName, stravaName, tcxName) ||
            (bSport == BSportType.UNKNOWN && tokenize(uiName).any { it in SWIM_GC_ALIASES })
        if (isSwim) {
            val configuredPoolLengthMeters = SettingsDataStoreJavaHelper.getDefaultPoolLengthMeters(context)
            if (configuredPoolLengthMeters > 0.0f) {
                poolLengthMeters = configuredPoolLengthMeters
                val unit = SettingsDataStoreJavaHelper.getDefaultPoolLengthUnit(context)
                poolLengthUnit = if (unit == PoolLengthUnit.YARDS) {
                    DisplayMeasure.STATUTE
                } else {
                    DisplayMeasure.METRIC
                }
            }
        }

        return SportContext(
            bSportType = bSport,
            gcName = gcName,
            gcSubSport = gcSubSport,
            stravaName = stravaName,
            tcxName = tcxName,
            uiName = uiName,
            indoorTrainerSession = indoorTrainerSession,
            isIndoorSportType = isIndoorSport,
            poolLengthMeters = poolLengthMeters,
            poolLengthUnit = poolLengthUnit
        )
    }

    private fun classify(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiName: String?
    ): CanonicalDiscipline {
        val gcLower = normalize(gcName)
        val stravaLower = normalize(stravaName)
        val tcxLower = normalize(tcxName)
        val uiTokens = tokenize(uiName)

        return when {
            isSwimming(bSportType, gcName, stravaName, tcxName, uiTokens) -> CanonicalDiscipline.SWIM
            isCycling(bSportType, gcLower, stravaLower, tcxLower, uiTokens) -> when {
                isGravel(gcLower, stravaLower, uiTokens) -> CanonicalDiscipline.CYCLING_GRAVEL
                isMtb(gcLower, stravaLower, uiTokens) -> CanonicalDiscipline.CYCLING_MTB
                else -> CanonicalDiscipline.CYCLING_GENERIC
            }
            isHike(gcLower, stravaLower, tcxLower, uiTokens) -> CanonicalDiscipline.HIKE
            isWalk(gcLower, stravaLower, tcxLower, uiTokens) -> CanonicalDiscipline.WALK
            isRun(bSportType, gcLower, stravaLower, tcxLower, uiTokens) -> CanonicalDiscipline.RUN
            else -> CanonicalDiscipline.OTHER
        }
    }

    private fun isVirtualStravaSport(stravaName: String?): Boolean =
        normalize(stravaName) in VIRTUAL_STRAVA_ALIASES

    private fun isSwimming(
        bSportType: BSportType?,
        gcName: String?,
        stravaName: String?,
        tcxName: String?,
        uiTokens: Set<String>
    ): Boolean = isSwimmingSport(gcName, stravaName, tcxName) ||
        (bSportType == BSportType.UNKNOWN && uiTokens.any { it in SWIM_GC_ALIASES })

    private fun isCycling(
        bSportType: BSportType?,
        gcLower: String,
        stravaLower: String,
        tcxLower: String,
        uiTokens: Set<String>
    ): Boolean = bSportType == BSportType.BIKE ||
        gcLower in BIKE_GC_ALIASES ||
        stravaLower in BIKE_STRAVA_ALIASES ||
        tcxLower in BIKE_TCX_ALIASES ||
        (bSportType != BSportType.RUN && uiTokens.any { it in BIKE_UI_TOKENS })

    private fun isRun(
        bSportType: BSportType?,
        gcLower: String,
        stravaLower: String,
        tcxLower: String,
        uiTokens: Set<String>
    ): Boolean = bSportType == BSportType.RUN ||
        gcLower in RUN_GC_ALIASES ||
        stravaLower in RUN_STRAVA_ALIASES ||
        tcxLower.contains("run") ||
        tcxLower in RUN_TCX_ALIASES ||
        uiTokens.any { it in RUN_UI_TOKENS }

    private fun isGravel(gcLower: String, stravaLower: String, uiTokens: Set<String>): Boolean =
        gcLower in GRAVEL_GC_ALIASES ||
            stravaLower in GRAVEL_STRAVA_ALIASES ||
            uiTokens.any { it in GRAVEL_UI_TOKENS }

    private fun isMtb(gcLower: String, stravaLower: String, uiTokens: Set<String>): Boolean =
        gcLower in MTB_GC_ALIASES ||
            stravaLower in MTB_STRAVA_ALIASES ||
            uiTokens.any { it in MTB_UI_TOKENS } ||
            hasMultiTokenMtbPhrase(uiTokens)

    private fun hasMultiTokenMtbPhrase(uiTokens: Set<String>): Boolean {
        val enMtb = uiTokens.contains("mountain") && uiTokens.contains("bike")
        val esMtb = uiTokens.contains("bicicleta") &&
            (uiTokens.contains("montaña") || uiTokens.contains("montana"))
        val plMtb = uiTokens.contains("rower") &&
            (uiTokens.contains("górskim") || uiTokens.contains("gorskim") || uiTokens.contains("górski"))
        return enMtb || esMtb || plMtb
    }

    private fun isHike(
        gcLower: String,
        stravaLower: String,
        tcxLower: String,
        uiTokens: Set<String>
    ): Boolean {
        val directHike = gcLower in HIKE_GC_ALIASES ||
            stravaLower == "hike" ||
            tcxLower.contains("hike") ||
            tcxLower in HIKE_TCX_ALIASES
        val explicitWalk = gcLower in WALK_GC_ALIASES || stravaLower == "walk"
        val caminhadaHike = uiTokens.contains("caminhada") &&
            !uiTokens.contains("rápida") &&
            !uiTokens.contains("rapida") &&
            tcxLower != "caminhada"
        return directHike || (!explicitWalk && (uiTokens.any { it in HIKE_UI_TOKENS } || caminhadaHike))
    }

    private fun isWalk(
        gcLower: String,
        stravaLower: String,
        tcxLower: String,
        uiTokens: Set<String>
    ): Boolean = gcLower in WALK_GC_ALIASES ||
        stravaLower == "walk" ||
        tcxLower.contains("walk") ||
        tcxLower in WALK_TCX_ALIASES ||
        uiTokens.any { it in WALK_UI_TOKENS }

    private fun normalize(value: String?): String =
        value?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun tokenize(value: String?): Set<String> {
        val norm = normalize(value)
        if (norm.isEmpty()) return emptySet()
        return norm.split(NON_ALNUM_REGEX).filterTo(HashSet()) { it.isNotEmpty() }
    }
}
