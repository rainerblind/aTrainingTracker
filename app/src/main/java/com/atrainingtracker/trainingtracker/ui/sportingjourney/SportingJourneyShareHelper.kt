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

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.IllegalFormatException
import java.util.Locale

private const val PNG_QUALITY_MAX = 100
private const val METERS_PER_KM = 1000.0
private const val TEMP_PNG_PREFIX = "athlete_passport_"
private const val TEMP_PNG_SUFFIX = ".tmp"

/**
 * Outcome of [SportingJourneyShareHelper.sharePassportImage] (`REQ-SPT-006`, `ATT-9842`).
 */
enum class ShareDispatchResult {
    IMAGE_SHARED,
    TEXT_FALLBACK
}

/**
 * Formats and shares the Athlete Passport card via Android [Intent.ACTION_SEND] (REQ-SPT-004, REQ-SPT-005).
 */
object SportingJourneyShareHelper {

    private fun getStringSafe(
        context: Context?,
        locale: Locale,
        resId: Int,
        defaultFormat: String,
        vararg args: Any
    ): String {
        val resolved = try {
            if (args.isEmpty()) context?.getString(resId) else context?.getString(resId, *args)
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: IllegalFormatException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        return when {
            !resolved.isNullOrBlank() -> resolved
            args.isEmpty() -> defaultFormat
            else -> try {
                String.format(locale, defaultFormat, *args)
            } catch (_: IllegalFormatException) {
                defaultFormat
            }
        }
    }

    /**
     * Resolves the localized display name for [tier] across all 9 supported locales (`REQ-SPT-010.2`).
     */
    internal fun resolveLocalizedTierLabel(
        context: Context?,
        tier: SupporterTier,
        locale: Locale = Locale.getDefault()
    ): String {
        val (resId, fallback) = when (tier) {
            SupporterTier.PIONEER -> R.string.sporting_journey_tier_pioneer to "Pioneer"
            SupporterTier.DIAMOND -> R.string.sporting_journey_tier_diamond to "Diamond Sponsor"
            SupporterTier.GOLD -> R.string.sporting_journey_tier_gold to "Gold Sponsor"
            SupporterTier.SILVER -> R.string.sporting_journey_tier_silver to "Silver Supporter"
            SupporterTier.BRONZE -> R.string.sporting_journey_tier_bronze to "Bronze Supporter"
            SupporterTier.OPEN_SOURCE -> R.string.sporting_journey_tier_open_source to "Open Source"
            SupporterTier.FREE -> R.string.sporting_journey_tier_athlete to "Athlete"
        }
        return getStringSafe(context, locale, resId, fallback)
    }

    private fun StringBuilder.appendLoc(
        context: Context?,
        locale: Locale,
        resId: Int,
        fallback: String,
        vararg args: Any
    ): StringBuilder = appendLine(getStringSafe(context, locale, resId, fallback, *args))
    internal fun resolveLocalizedHorizonLabel(
        context: Context?,
        horizon: SportingHorizon,
        locale: Locale = Locale.getDefault()
    ): String = when (horizon) {
        is SportingHorizon.AllTime -> getStringSafe(
            context, locale, R.string.sporting_journey_horizon_all_time, "All-Time"
        )
        is SportingHorizon.Year -> horizon.year.toString()
    }

    /**
     * Builds the formatted summary passport text stamped with the user's active tier.
     * Complies with user distance/elevation units (REQ-SPT-005.5, REQ-SPT-010.2) and [locale].
     */
    fun buildShareText(
        context: Context?,
        data: SportingJourneyData,
        tier: SupporterTier,
        isMetric: Boolean = !resolveIsImperial(),
        locale: Locale = Locale.getDefault()
    ): String {
        val tierTitle = resolveLocalizedTierLabel(context, tier, locale).uppercase(locale)
        val horizonLabel = resolveLocalizedHorizonLabel(context, data.horizon, locale)
        val unit = if (isMetric) MyUnits.METRIC else MyUnits.IMPERIAL
        val distanceFormatter = DistanceFormatter()
        val unlockedCount = data.achievements.count { it.isUnlocked }
        val divider = "━━━━━━━━━━━━━━━━━━━━━━━━━━━━"

        return buildString {
            appendLoc(
                context, locale, R.string.sporting_journey_share_passport_header,
                "aTrainingTracker • Official Athlete Passport"
            )
            appendLine(divider)
            appendLoc(
                context, locale, R.string.sporting_journey_share_tier_horizon,
                "Tier: %1\$s | Horizon: %2\$s", tierTitle, horizonLabel
            ).appendLine()
            appendHeroMetricLines(context, data.heroTotals, unit, locale, distanceFormatter)
            appendHiddenGemsLines(context, data.hiddenGems, unit, locale, distanceFormatter)
            appendLoc(
                context, locale, R.string.sporting_journey_share_trophies,
                "Secret Trophies: %1\$d / %2\$d Unlocked", unlockedCount, data.achievements.size
            )
            appendLine(divider)
            append(
                getStringSafe(
                    context, locale, R.string.sporting_journey_share_footer,
                    "Recorded 100% offline with aTrainingTracker (2012–2026)"
                )
            )
        }
    }

    private fun StringBuilder.appendHeroMetricLines(
        context: Context?,
        totals: SportingHeroTotals,
        unit: MyUnits,
        locale: Locale,
        distanceFormatter: DistanceFormatter
    ) {
        val distStr = distanceFormatter.formatWithPrecision(
            totals.totalDistanceKm * METERS_PER_KM, decimals = 1, unit = unit, locale = locale
        )
        val elevStr = AltitudeFormatter().formatWholeWithUnits(
            totals.totalElevationM.toDouble(), unit = unit, locale = locale
        )
        val eqPctStr = String.format(locale, "%.1f", totals.equatorPercentage)
        val everestStr = String.format(locale, "%.2f", totals.everestMultiplier)
        val hoursWithUnit = "${String.format(locale, "%,.1f", totals.totalActiveHours)} h"
        val daysStr = String.format(locale, "%.1f", totals.nonstopDays)
        appendLoc(
            context, locale, R.string.sporting_journey_share_distance,
            "Distance: %1\$s (%2\$s%% of Equator)", distStr, eqPctStr
        )
        appendLoc(
            context, locale, R.string.sporting_journey_share_elevation,
            "Vertical Ascent: %1\$s (%2\$s× Mt. Everest)", elevStr, everestStr
        )
        appendLoc(
            context, locale, R.string.sporting_journey_share_active_time,
            "Active Time: %1\$s (%2\$s days nonstop)", hoursWithUnit, daysStr
        )
    }

    private fun StringBuilder.appendHiddenGemsLines(
        context: Context?,
        gems: SportingHiddenGems,
        unit: MyUnits,
        locale: Locale,
        distanceFormatter: DistanceFormatter
    ) {
        if (gems.pedalRevolutions > 0) {
            appendLoc(
                context, locale, R.string.sporting_journey_share_pedal_revs,
                "Pedal Revolutions: %1\$s", String.format(locale, "%,d", gems.pedalRevolutions)
            )
        }
        if (gems.estimatedHeartbeats > 0) {
            appendLoc(
                context, locale, R.string.sporting_journey_share_heartbeats,
                "Training Heartbeats: %1\$s", String.format(locale, "%,d", gems.estimatedHeartbeats)
            )
        }
        if (gems.mechanicalKwh > 0) {
            val ebikeRange = distanceFormatter.formatWithPrecision(
                gems.ebikeKmEquivalent * METERS_PER_KM, decimals = 0, unit = unit, locale = locale
            )
            appendLoc(
                context, locale, R.string.sporting_journey_share_mechanical_work,
                "Mechanical Output: %1\$s kWh (%2\$s e-bike range)",
                String.format(locale, "%.1f", gems.mechanicalKwh), ebikeRange
            )
        }
    }

    const val SHARED_JOURNEY_DIR: String = "shared_journey"
    const val PASSPORT_PNG_FILENAME: String = "athlete_passport.png"

    fun cleanupStaleSharedImages(cacheDir: File, keepFileName: String? = null) {
        val dir = File(cacheDir, SHARED_JOURNEY_DIR)
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { if (it.isFile && it.name != keepFileName) it.delete() }
    }

    /**
     * Atomically writes [bitmap] as a lossless PNG into `cacheDir/shared_journey/` via a
     * same-directory temporary file and atomic replacement, then purges stale siblings
     * (`REQ-SPT-006.3`, `REQ-SPT-010.2`).
     */
    fun writePassportPngToCache(context: Context, bitmap: Bitmap, fileName: String = PASSPORT_PNG_FILENAME): File {
        if (bitmap.isRecycled) throw IOException("Cannot export a recycled passport bitmap")
        val targetDir = resolveSharedJourneyDir(context)
        val outFile = File(targetDir, fileName)
        val tempFile = File.createTempFile(TEMP_PNG_PREFIX, TEMP_PNG_SUFFIX, targetDir)
        var committed = false
        try {
            FileOutputStream(tempFile).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY_MAX, stream)) {
                    throw IOException("Bitmap PNG compression failed")
                }
                stream.flush()
            }
            moveAtomically(tempFile, outFile)
            committed = true
            cleanupStaleSharedImages(targetDir.parentFile ?: targetDir, keepFileName = fileName)
            return outFile
        } finally {
            if (!committed && tempFile.exists()) tempFile.delete()
        }
    }

    private fun moveAtomically(tempFile: File, outFile: File) {
        try {
            Files.move(
                tempFile.toPath(), outFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tempFile.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: UnsupportedOperationException) {
            if (outFile.exists() && !outFile.delete()) throw IOException("Failed to replace existing passport PNG")
            if (!tempFile.renameTo(outFile)) throw IOException("Failed to rename temporary passport PNG")
        }
    }

    private fun resolveSharedJourneyDir(context: Context): File {
        val cacheDir = context.cacheDir ?: throw IOException("Cache directory unavailable")
        val targetDir = File(cacheDir, SHARED_JOURNEY_DIR)
        if (!targetDir.exists() && !targetDir.mkdirs()) throw IOException("Failed to create shared journey directory")
        return targetDir
    }

    fun buildImageShareIntent(
        context: Context,
        imageUri: Uri,
        caption: String,
        locale: Locale = Locale.getDefault()
    ): Intent {
        val subject = getStringSafe(context, locale, R.string.sporting_journey_share_title, "aTrainingTracker Passport")
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, caption)
            clipData = buildSafeClipData(context, subject, imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Exports [bitmap] via `FileProvider` and dispatches Android's native share chooser.
     * Falls back cleanly to localized `text/plain` sharing via [sharePassport] if export fails.
     */
    @Suppress("LongParameterList")
    suspend fun sharePassportImage(
        context: Context,
        bitmap: Bitmap,
        data: SportingJourneyData,
        tier: SupporterTier,
        isImperial: Boolean = resolveIsImperial(),
        locale: Locale = Locale.getDefault(),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        pngWriter: (Context, Bitmap) -> File = { ctx, bmp -> writePassportPngToCache(ctx, bmp) },
        uriResolver: (Context, File) -> Uri = { ctx, file ->
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        },
        intentDispatcher: (Context, Intent) -> Unit = { ctx, intent -> ctx.startActivity(intent) }
    ): ShareDispatchResult = try {
        val file = withContext(ioDispatcher) { pngWriter(context, bitmap) }
        val contentUri = uriResolver(context, file)
        val caption = buildShareText(context, data, tier, isMetric = !isImperial, locale = locale)
        val sendIntent = buildImageShareIntent(context, contentUri, caption, locale)
        val chooserTitle = getStringSafe(context, locale, R.string.sporting_journey_share_card, "Share Passport")
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        intentDispatcher(context, chooser)
        ShareDispatchResult.IMAGE_SHARED
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        sharePassport(context, data, tier, isImperial, locale, intentDispatcher)
        ShareDispatchResult.TEXT_FALLBACK
    }

    private fun buildSafeClipData(context: Context, label: String, uri: Uri): ClipData = try {
        ClipData.newUri(context.contentResolver, label, uri)
    } catch (_: Exception) {
        ClipData.newRawUri(label, uri)
    }

    /**
     * Dispatches the plain-text share sheet via [Intent.ACTION_SEND] (`REQ-SPT-004`, `REQ-SPT-010.2`).
     */
    fun sharePassport(
        context: Context,
        data: SportingJourneyData,
        tier: SupporterTier,
        isImperial: Boolean = resolveIsImperial(),
        locale: Locale = Locale.getDefault(),
        intentDispatcher: (Context, Intent) -> Unit = { ctx, intent -> ctx.startActivity(intent) }
    ) {
        val shareText = buildShareText(context, data, tier, isMetric = !isImperial, locale = locale)
        val subject = getStringSafe(
            context, locale, R.string.sporting_journey_share_title, "aTrainingTracker Athlete Passport"
        )
        val chooserTitle = getStringSafe(context, locale, R.string.sporting_journey_share_card, "Share Passport")
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, shareText)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            intentDispatcher(context, chooser)
        } catch (_: Exception) {
            // Safe fallback when no share target activity is installed
        }
    }
}
