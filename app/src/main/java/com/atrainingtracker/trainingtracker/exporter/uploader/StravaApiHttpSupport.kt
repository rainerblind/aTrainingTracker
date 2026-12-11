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

package com.atrainingtracker.trainingtracker.exporter.uploader

import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.exporter.BaseExporter.ExportResult
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSummaryUpdateData
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

internal sealed class StravaApiResult<out T> {
    data class Success<T>(val data: T) : StravaApiResult<T>()
    data class NotFound(val message: String) : StravaApiResult<Nothing>()
    data class TransientError(val statusCode: Int?, val message: String) : StravaApiResult<Nothing>()
    data class AuthError(val statusCode: Int?, val message: String) : StravaApiResult<Nothing>()
    data class ClientError(val statusCode: Int?, val message: String) : StravaApiResult<Nothing>()
    data class Cancelled(val message: String = "Export cancelled") : StravaApiResult<Nothing>()
}

internal data class UpdateOutcome(
    val exportResult: ExportResult,
    val isConfirmedNotFound: Boolean = false
)

/**
 * Pure HTTP error classification, radar-summary deduplication, default-title matching,
 * and form-body assembly helpers for [StravaUploader] (`REQ-EXP-055`, `ATT-10193`).
 */
internal object StravaApiHttpSupport {
    private const val TAG = "StravaUploader"

    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_SERVER_ERROR_MIN = 500
    private const val HTTP_SERVER_ERROR_MAX = 599
    private const val MILLIS_PER_SECOND = 1000L
    private const val MIN_DURATION_TOLERANCE_SEC = 900L
    private const val DURATION_TOLERANCE_RATIO = 0.25
    private const val ACHIEVEMENT_TYPE_KOM = 2
    private const val ACHIEVEMENT_TYPE_PR = 3

    private const val NAME = "name"
    private const val TYPE = "type"
    private const val GEAR_ID = "gear_id"
    private const val DESCRIPTION = "description"
    private const val COMMUTE = "commute"
    private const val TRAINER = "trainer"
    private const val SPORT_TYPE = "sport_type"
    private const val WORKOUT_TYPE = "workout_type"

    private val FALLBACK_DATE_PATTERNS = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd_HHmmss",
        "yyyy-MM-dd_HH-mm-ss"
    )
    private val BIKE_STRAVA_TYPES = setOf(
        "ride", "mountainbikeride", "gravelride", "virtualride",
        "ebikeride", "handcycle", "velomobile"
    )
    private val RUN_STRAVA_TYPES = setOf("run", "trailrun", "virtualrun")
    private val PR_ACHIEVEMENT_TYPES = setOf("pr", "kom", "overall")

    private val RADAR_SUMMARY_LINE_REGEX = Regex("""📡\s*[^\n:]{1,24}:""")

    private val EMOJI_CLEANUP_REGEX = (
        """[\p{So}\p{Sk}\u2600-\u27BF\uFE00-\uFE0F]""" +
            """|\uD83C[\uDF00-\uDFFF]|\uD83D[\uDC00-\uDE4F]|\uD83E[\uDD00-\uDFFF]"""
        ).toRegex()

    private val DEFAULT_NAME_PATTERNS: List<Regex> = buildDefaultNamePatterns()

    private fun buildDefaultNamePatterns(): List<Regex> {
        val germanSports = "(?:Radfahrt|Fahrt|Ausfahrt|Rennradfahrt|Mountainbike-Fahrt|" +
            "Gravel-Fahrt|E-Bike-Fahrt|Lauf|Dauerlauf|Wanderung|Spaziergang|Training|" +
            "Schwimmen|Workout|Aktivität|Krafttraining|Yoga|Rollerski)"
        val germanTimeOfDay = "(?:am\\s+(?:Morgen|Vormittag|Mittag|Nachmittag|Abend)|in\\s+der\\s+Nacht|nachts)"
        val germanTimePrefix = "(?:Morgen|Vormittags?|Mittags?|Nachmittags?|Abend|Nacht)"

        val englishTimePrefix = "(?:Morning|Lunch|Afternoon|Evening|Night)"
        val englishSports = "(?:Ride|Run|Walk|Hike|Swim|Workout|Activity|Weight\\s+Training|" +
            "Weight\\s+Session|Gravel\\s+Ride|Mountain\\s+Bike\\s+Ride|E-Bike\\s+Ride|" +
            "Virtual\\s+Ride|Virtual\\s+Run|Row|Rowing|Paddle|Yoga)"

        val frenchSports = "(?:Sortie\\s+vélo|Course\\s+à\\s+pied|Course|Marche|" +
            "Randonnée|Natation|Entraînement|Activité)"
        val frenchTime = "(?:le\\s+matin|en\\s+matinée|à\\s+midi|l'après-midi|en\\s+soirée|le\\s+soir|la\\s+nuit)"

        val spanishSports = "(?:Salida\\s+(?:en\\s+)?(?:bicicleta|bici)|Carrera|Paseo|Caminata|" +
            "Ruta\\s+a\\s+pie|Ruta\\s+en\\s+(?:bici|bicicleta)|Natación|Entrenamiento|Actividad)"
        val spanishTime = "(?:por\\s+la\\s+(?:mañana|tarde|noche)|al\\s+mediodía|del\\s+mediodía)"
        val spanishAdjective = "(?:matutin[ao]|vespertin[ao]|nocturn[ao])"
        val spanishShortSports = "(?:Salida|Carrera|Paseo|Caminata|Ruta|Natación|Entrenamiento|Actividad)"

        val italianSports = "(?:Giro|Corsa|Camminata|Nuotata|Passeggiata|Escursione|Attività|Allenamento)"
        val italianAdjectives = "(?:mattutin[oa]|pomeridian[oa]|serale|notturn[oa])"
        val italianTime = "(?:del\\s+mattino|del\\s+pomeriggio|della\\s+sera|di\\s+notte|a\\s+pranzo|di\\s+mezzogiorno)"

        val portugueseSports = "(?:Pedalada|Corrida|Caminhada|Trilha|Natação|Treino|Atividade)"
        val portugueseAdjectives = "(?:matinal|vespertin[ao]|noturn[ao])"
        val portugueseTime = "(?:de\\s+manhã|à\\s+tarde|ao\\s+meio-dia|à\\s+noite)"

        val dutchTimePrefix = "(?:Ochtend|Middag|Namiddag|Avond|Nacht|Lunch)"
        val dutchSports = "(?:rit|fietstocht|loop|hardloopsessie|wandeling|zwemsessie|training|workout|activiteit)"

        val polishAdjectives = "(?:Porann[ay]|Popołudniow[ay]|Wieczorn[ay]|Nocn[ay]|Południow[ay])"
        val polishSports = "(?:jazda(?:\\s+na\\s+rowerze)?|bieg|spacer|wędrówka|trening|pływanie|aktywność)"

        val japaneseTimePrefix = "(?:朝|午前|昼|午後|夕方|夜|ナイト)"
        val japaneseSports = "(?:サイクリング|ライド|ラン|ウォーク|ウォーキング|ハイキング|スイム|ワークアウト|アクティビティ|トレーニング)"

        return listOf(
            "^$germanSports\\s+$germanTimeOfDay$",
            "^$germanTimePrefix(?:-|\\s+)$germanSports$",
            "^$englishTimePrefix\\s+$englishSports$",
            "^$frenchSports\\s+$frenchTime$",
            "^$spanishSports\\s+$spanishTime$",
            "^$spanishShortSports\\s+$spanishAdjective$",
            "^$italianSports\\s+$italianAdjectives$",
            "^$italianSports\\s+$italianTime$",
            "^$portugueseSports\\s+$portugueseAdjectives$",
            "^$portugueseSports\\s+$portugueseTime$",
            "^$dutchTimePrefix(?:-|\\s+)?$dutchSports$",
            "^$polishAdjectives\\s+$polishSports$",
            "^$japaneseTimePrefix(?:の)?$japaneseSports$"
        ).map { it.toRegex(RegexOption.IGNORE_CASE) }
    }

    fun isDefaultStravaName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val cleaned = name.replace(EMOJI_CLEANUP_REGEX, "").trim()
        return DEFAULT_NAME_PATTERNS.any { it.matches(cleaned) }
    }

    fun toFailureUpdateOutcome(result: StravaApiResult<*>): UpdateOutcome = when (result) {
        is StravaApiResult.NotFound -> UpdateOutcome(
            ExportResult(false, false, result.message),
            isConfirmedNotFound = true
        )
        is StravaApiResult.TransientError -> UpdateOutcome(ExportResult(false, true, result.message))
        is StravaApiResult.AuthError -> UpdateOutcome(ExportResult(false, false, result.message))
        is StravaApiResult.ClientError -> UpdateOutcome(ExportResult(false, false, result.message))
        is StravaApiResult.Cancelled -> UpdateOutcome(ExportResult(false, false, result.message))
        is StravaApiResult.Success -> UpdateOutcome(ExportResult(false, false, "Unexpected non-failure result"))
    }

    fun resolveUpdatePreconditionFailure(
        isCancelled: Boolean,
        activityId: String?,
        summaryData: WorkoutSummaryUpdateData?,
        sportName: String?
    ): UpdateOutcome? = when {
        isCancelled -> UpdateOutcome(ExportResult(false, false, "Export cancelled"))
        activityId.isNullOrEmpty() ->
            UpdateOutcome(ExportResult(true, false, "Update skipped: No Activity ID"))
        summaryData == null ->
            UpdateOutcome(ExportResult(false, false, "Could not find workout summary"))
        sportName == null ->
            UpdateOutcome(ExportResult(true, false, "Update skipped: Sport mapping set to 'No upload'"))
        else -> null
    }

    fun classifyHttpFailure(
        responseCode: Int,
        responseMessage: String,
        bodyStr: String?,
        rateLimitInfo: String?
    ): StravaApiResult<Nothing> = when {
        responseCode == HTTP_NOT_FOUND ->
            StravaApiResult.NotFound("Strava resource not found ($HTTP_NOT_FOUND)")
        responseCode == HTTP_TOO_MANY_REQUESTS -> {
            Log.w(TAG, "Rate limit exceeded from Strava ($HTTP_TOO_MANY_REQUESTS): $rateLimitInfo")
            val suffix = rateLimitInfo?.let { " [$it]" } ?: ""
            StravaApiResult.TransientError(
                HTTP_TOO_MANY_REQUESTS,
                "Strava rate limit exceeded ($HTTP_TOO_MANY_REQUESTS)$suffix"
            )
        }
        responseCode in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX ->
            StravaApiResult.TransientError(responseCode, "Strava server error ($responseCode)")
        responseCode == HTTP_UNAUTHORIZED ->
            StravaApiResult.AuthError(HTTP_UNAUTHORIZED, "Strava authentication failed ($HTTP_UNAUTHORIZED)")
        else ->
            StravaApiResult.ClientError(responseCode, "API Error ($responseCode): ${bodyStr ?: responseMessage}")
    }

    fun executeJsonRequest(
        client: OkHttpClient,
        request: Request,
        actionLabel: String
    ): StravaApiResult<JSONObject> = try {
        client.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string()?.takeIf { it.isNotBlank() }
            val limit = response.header("X-RateLimit-Limit")
            val usage = response.header("X-RateLimit-Usage")
            val rateLimitInfo = if (limit != null || usage != null) "limit=$limit, usage=$usage" else null
            when {
                !response.isSuccessful ->
                    classifyHttpFailure(response.code, response.message, bodyStr, rateLimitInfo)
                bodyStr == null ->
                    StravaApiResult.ClientError(response.code, "Empty response from Strava")
                else ->
                    StravaApiResult.Success(JSONObject(bodyStr))
            }
        }
    } catch (e: IOException) {
        Log.e(TAG, "Network error $actionLabel", e)
        StravaApiResult.TransientError(null, "Network error: ${e.message}")
    } catch (e: JSONException) {
        Log.e(TAG, "Malformed JSON $actionLabel", e)
        StravaApiResult.ClientError(null, "Malformed JSON $actionLabel: ${e.message}")
    } catch (e: IllegalArgumentException) {
        Log.e(TAG, "Invalid request $actionLabel", e)
        StravaApiResult.ClientError(null, "Error $actionLabel: ${e.message}")
    } catch (e: IllegalStateException) {
        Log.e(TAG, "Invalid client state $actionLabel", e)
        StravaApiResult.ClientError(null, "Error $actionLabel: ${e.message}")
    }

    /**
     * Returns true when [description] already contains a formatted radar traffic summary across
     * any supported locale (e.g. EN/DE `"📡 Radar:"`, FR `"📡 Radar :"`, JA `"📡 レーダー:"`)
     * so re-uploads and retries remain idempotent (`REQ-EXP-055.3`, `REQ-RAD-007`).
     */
    fun containsRadarSummary(description: String, formattedRadar: String): Boolean {
        if (description.isBlank() || formattedRadar.isBlank()) return false
        val localizedPrefix = formattedRadar.substringBefore(':', missingDelimiterValue = "").trim()
        val hasPrefix = localizedPrefix.isNotEmpty() && description.contains(localizedPrefix)
        return description.contains(formattedRadar) ||
            hasPrefix ||
            RADAR_SUMMARY_LINE_REGEX.containsMatchIn(description)
    }

    fun appendRadarSummary(description: String?, formattedRadar: String?): String? = when {
        formattedRadar.isNullOrBlank() -> description
        description.isNullOrBlank() -> formattedRadar
        containsRadarSummary(description, formattedRadar) -> description
        else -> "$description\n\n$formattedRadar"
    }

    fun buildSportTypeFormBody(sportName: String): FormBody = FormBody.Builder()
        .add(TYPE, sportName)
        .add(SPORT_TYPE, sportName)
        .build()

    fun buildMetadataFormBody(
        exportInfo: ExportInfo,
        summaryData: WorkoutSummaryUpdateData,
        isDuplicate: Boolean,
        gearId: String?,
        finalDescription: String?
    ): FormBody {
        val formBuilder = FormBody.Builder()
        val name = summaryData.workoutName
        if (!isDuplicate && !name.isNullOrBlank() && name != exportInfo.fileBaseName) {
            formBuilder.add(NAME, name)
        }
        if (!isDuplicate && !gearId.isNullOrEmpty()) {
            formBuilder.add(GEAR_ID, gearId)
        }
        if (!finalDescription.isNullOrEmpty()) {
            formBuilder.add(DESCRIPTION, finalDescription)
        }
        if (!isDuplicate) {
            formBuilder.add(TRAINER, summaryData.trainer.toString())
            formBuilder.add(COMMUTE, summaryData.commute.toString())
        }
        resolveRaceWorkoutType(summaryData)?.let { formBuilder.add(WORKOUT_TYPE, it) }
        return formBuilder.build()
    }

    private fun resolveRaceWorkoutType(summaryData: WorkoutSummaryUpdateData): String? = when {
        !summaryData.race -> null
        summaryData.bSportType == BSportType.BIKE -> "11"
        summaryData.bSportType == BSportType.RUN -> "1"
        else -> null
    }

    fun resolveStravaGearId(activityJson: JSONObject): String? {
        val direct = activityJson.optString(GEAR_ID).takeIf { it.isNotBlank() && it != "null" }
        return direct ?: activityJson.optJSONObject("gear")?.optString("id")
            ?.takeIf { it.isNotBlank() && it != "null" }
    }

    fun resolveStravaSportType(activityJson: JSONObject): String? {
        val direct = activityJson.optString(SPORT_TYPE).takeIf { it.isNotBlank() && it != "null" }
        return direct ?: activityJson.optString(TYPE).takeIf { it.isNotBlank() && it != "null" }
    }

    fun parseTimeToEpochSeconds(timeStr: String): Long? {
        if (timeStr.isBlank()) {
            Log.w(TAG, "Cannot parse blank timeStr to epoch seconds")
            return null
        }
        val parsed = parseInstantOrNull(timeStr)
            ?: FALLBACK_DATE_PATTERNS.firstNotNullOfOrNull { pattern ->
                parseUtcPatternOrNull(timeStr, pattern)
            }
        if (parsed == null) {
            Log.w(TAG, "Failed to parse time string '$timeStr' with any supported date format; returning null")
        }
        return parsed
    }

    private fun parseInstantOrNull(timeStr: String): Long? = try {
        java.time.Instant.parse(timeStr).epochSecond
    } catch (_: java.time.format.DateTimeParseException) {
        null
    }

    private fun parseUtcPatternOrNull(timeStr: String, pattern: String): Long? = try {
        val fmt = java.text.SimpleDateFormat(pattern, java.util.Locale.ROOT).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
            isLenient = false
        }
        fmt.parse(timeStr)?.time?.div(MILLIS_PER_SECOND)
    } catch (_: java.text.ParseException) {
        null
    }

    fun isSportCompatible(localSport: BSportType?, stravaType: String?): Boolean {
        val hasKnownSport = localSport != null &&
            localSport != BSportType.UNKNOWN &&
            localSport != BSportType.CONFLICT
        if (!hasKnownSport || stravaType.isNullOrBlank()) return true
        val typeLower = stravaType.trim().lowercase(java.util.Locale.ROOT)
        return when (localSport) {
            BSportType.BIKE -> typeLower in BIKE_STRAVA_TYPES
            BSportType.RUN -> typeLower in RUN_STRAVA_TYPES
            else -> true
        }
    }

    fun isDurationCompatible(localDurationSec: Long?, stravaElapsedSec: Long?): Boolean {
        val missingLocal = localDurationSec == null || localDurationSec <= 0L
        val missingStrava = stravaElapsedSec == null || stravaElapsedSec <= 0L
        if (missingLocal || missingStrava) return true
        val diff = kotlin.math.abs(stravaElapsedSec!! - localDurationSec!!)
        val maxAllowedDiff = maxOf(
            MIN_DURATION_TOLERANCE_SEC,
            (localDurationSec * DURATION_TOLERANCE_RATIO).toLong()
        )
        return diff <= maxAllowedDiff
    }

    fun extractSegmentPrUpdates(activityJson: JSONObject?): List<Pair<Long, Int>> {
        val efforts = activityJson?.optJSONArray("segment_efforts") ?: return emptyList()
        val updates = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until efforts.length()) {
            val effort = efforts.optJSONObject(i)
            val elapsedTime = effort?.optInt("elapsed_time", 0) ?: 0
            val segmentId = effort?.let { extractSegmentId(it) } ?: 0L
            val validEffort = effort != null && elapsedTime > 0 && segmentId > 0L
            if (validEffort && isNewSegmentPr(effort!!)) {
                updates.add(segmentId to elapsedTime)
            }
        }
        return updates
    }

    private fun extractSegmentId(effort: JSONObject): Long {
        val segmentObj = effort.optJSONObject("segment")
        return when {
            segmentObj != null && segmentObj.has("id") && !segmentObj.isNull("id") ->
                segmentObj.optLong("id")
            effort.has("segment_id") && !effort.isNull("segment_id") ->
                effort.optLong("segment_id")
            else -> 0L
        }
    }

    private fun isNewSegmentPr(effort: JSONObject): Boolean {
        val prRank = if (effort.has("pr_rank") && !effort.isNull("pr_rank")) effort.optInt("pr_rank") else null
        val komRank = if (effort.has("kom_rank") && !effort.isNull("kom_rank")) effort.optInt("kom_rank") else null
        return prRank == 1 || komRank == 1 || hasRankOnePrAchievement(effort.optJSONArray("achievements"))
    }

    private fun hasRankOnePrAchievement(achArray: org.json.JSONArray?): Boolean {
        if (achArray == null) return false
        var matched = false
        var index = 0
        while (index < achArray.length() && !matched) {
            val ach = achArray.optJSONObject(index)
            if (ach != null) {
                val type = ach.optString("type").lowercase(java.util.Locale.ROOT)
                val typeId = ach.optInt("type_id", -1)
                val rank = if (ach.has("rank") && !ach.isNull("rank")) ach.optInt("rank") else 1
                val isPrType = type in PR_ACHIEVEMENT_TYPES ||
                    typeId == ACHIEVEMENT_TYPE_KOM ||
                    typeId == ACHIEVEMENT_TYPE_PR
                matched = rank == 1 && isPrType
            }
            index++
        }
        return matched
    }
}
