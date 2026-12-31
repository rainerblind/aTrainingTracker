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

package com.atrainingtracker.trainingtracker.helpers

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.LauncherIconVariant
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val PERIOD_FOOTER_HEIGHT_PX = 125
private const val FOOTER_MARGIN_PX = 24f
private const val FOOTER_LOGO_SIZE_PX = 80
private const val FOOTER_LOGO_TEXT_GAP_PX = 20f
private const val FOOTER_EMBLEM_SIZE_PX = 56
private const val FOOTER_EMBLEM_TEXT_GAP_PX = 16f
private const val WATERMARK_BASE_TEXT_SIZE_PX = 38f
private const val WATERMARK_MIN_TEXT_SIZE_PX = 18f
private const val PNG_COMPRESSION_QUALITY = 100

/**
 * Theme color tokens for share snapshot composition (ATT-1472 / REQ-UI-177).
 */
data class ShareThemeColors(
    val canvasBackground: Int,
    val footerBackground: Int,
    val footerTextColor: Int
)

/**
 * Resolves theme colors and night mode state for post-workout and period share snapshots (ATT-1472 / REQ-UI-177).
 */
object ShareThemeResolver {
    val Light = ShareThemeColors(
        canvasBackground = 0xFFFFFFFF.toInt(),
        footerBackground = 0xFFF5F5F5.toInt(),
        footerTextColor = 0xFF444444.toInt()
    )

    val Dark = ShareThemeColors(
        canvasBackground = 0xFF000000.toInt(),
        footerBackground = 0xFF1E1E1E.toInt(),
        footerTextColor = 0xFFE0E0E0.toInt()
    )

    @JvmStatic
    fun resolveColors(isDark: Boolean): ShareThemeColors = if (isDark) Dark else Light

    @JvmStatic
    fun isNightMode(context: Context): Boolean {
        val nightModeFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightModeFlags == Configuration.UI_MODE_NIGHT_YES
    }
}

/**
 * Shares a summary consisting of a Header and a Map.
 */
suspend fun combineAndShare(
    context: Context,
    header: Bitmap,
    map: Bitmap,
    isDark: Boolean = ShareThemeResolver.isNightMode(context)
) = withContext(Dispatchers.Default) {
    val colors = ShareThemeResolver.resolveColors(isDark)
    val sHeader = ensureSoftwareBitmap(header)
    val sMap = ensureSoftwareBitmap(map)

    val footerHeight = PERIOD_FOOTER_HEIGHT_PX
    val totalWidth = sHeader.width.coerceAtLeast(sMap.width)
    val totalHeight = sHeader.height + sMap.height + footerHeight

    val combined = createBitmap(totalWidth, totalHeight)
    val canvas = Canvas(combined)
    canvas.drawColor(colors.canvasBackground)

    canvas.drawBitmap(sHeader, 0f, 0f, null)
    canvas.drawBitmap(sMap, 0f, sHeader.height.toFloat(), null)

    val footerTop = (sHeader.height + sMap.height).toFloat()
    drawFooter(context, canvas, totalWidth, footerTop, footerHeight, colors)

    saveAndShare(context, combined, "period_summary.png")
}

/**
 * Composes a detailed workout snapshot consisting of a Header, Map, Elevation profile, and optional Analytics.
 */
suspend fun combineWorkoutAndShare(
    context: Context,
    header: Bitmap?,
    map: Bitmap,
    elevation: Bitmap?,
    analytics: Bitmap? = null,
    isDark: Boolean = ShareThemeResolver.isNightMode(context),
    shareText: String? = null
) = withContext(Dispatchers.Default) {
    val colors = ShareThemeResolver.resolveColors(isDark)
    val sHeader = header?.let { ensureSoftwareBitmap(it) }
    val sMap = ensureSoftwareBitmap(map)
    val sElevation = elevation?.let { ensureSoftwareBitmap(it) }
    val sAnalytics = analytics?.let { ensureSoftwareBitmap(it) }

    val footerHeight = WorkoutSnapshotLayoutCalculator.DEFAULT_FOOTER_HEIGHT
    val totalWidth = sMap.width

    val analyticsScale = if (sAnalytics != null && sAnalytics.width > 0) {
        WorkoutSnapshotLayoutCalculator.calculateScaleFactor(totalWidth, sAnalytics.width)
    } else {
        1.0f
    }
    val scaledAnalyticsHeight = if (sAnalytics != null) (sAnalytics.height * analyticsScale).toInt() else 0

    val totalHeight = WorkoutSnapshotLayoutCalculator.calculateTotalHeight(
        headerHeight = sHeader?.height ?: 0,
        mapHeight = sMap.height,
        elevationHeight = sElevation?.height ?: 0,
        analyticsHeight = scaledAnalyticsHeight,
        footerHeight = footerHeight
    )

    val combined = createBitmap(totalWidth, totalHeight)
    val canvas = Canvas(combined)
    canvas.drawColor(colors.canvasBackground)

    var currentY = 0f

    sHeader?.let {
        canvas.drawBitmap(it, 0f, currentY, null)
        currentY += it.height
    }

    canvas.drawBitmap(sMap, 0f, currentY, null)
    currentY += sMap.height

    sElevation?.let {
        canvas.drawBitmap(it, 0f, currentY, null)
        currentY += it.height
    }

    sAnalytics?.let {
        if (analyticsScale != 1.0f) {
            val matrix = Matrix().apply {
                postScale(analyticsScale, analyticsScale)
                postTranslate(0f, currentY)
            }
            canvas.drawBitmap(it, matrix, null)
        } else {
            canvas.drawBitmap(it, 0f, currentY, null)
        }
        currentY += scaledAnalyticsHeight
    }

    drawFooter(context, canvas, totalWidth, currentY, footerHeight, colors)
    saveAndShare(context, combined, "workout_summary.png", shareText)
}

internal fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
    return if (bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        bitmap
    }
}

internal fun calculateAvailableWatermarkWidth(
    totalWidth: Int,
    margin: Float = FOOTER_MARGIN_PX,
    logoSize: Int = FOOTER_LOGO_SIZE_PX,
    hasEmblem: Boolean = false,
    emblemSize: Int = FOOTER_EMBLEM_SIZE_PX
): Float {
    val textStartX = margin + logoSize + FOOTER_LOGO_TEXT_GAP_PX
    val textEndX = if (hasEmblem) {
        totalWidth.toFloat() - margin - emblemSize - FOOTER_EMBLEM_TEXT_GAP_PX
    } else {
        totalWidth.toFloat() - margin
    }
    return (textEndX - textStartX).coerceAtLeast(0f)
}

internal fun calculateWatermarkScaledTextSize(
    measuredWidth: Float,
    availableWidth: Float,
    baseTextSize: Float = WATERMARK_BASE_TEXT_SIZE_PX,
    minTextSize: Float = WATERMARK_MIN_TEXT_SIZE_PX
): Float {
    return if (measuredWidth > availableWidth && measuredWidth > 0f) {
        val scaleFactor = availableWidth / measuredWidth
        (baseTextSize * scaleFactor).coerceAtLeast(minTextSize)
    } else {
        baseTextSize
    }
}

internal fun drawFooter(
    context: Context,
    canvas: Canvas,
    width: Int,
    top: Float,
    height: Int,
    colors: ShareThemeColors
) {
    val bgPaint = Paint().apply {
        color = colors.footerBackground
        isAntiAlias = true
    }
    canvas.drawRect(0f, top, width.toFloat(), top + height, bgPaint)

    val (effectiveTier, variant) = resolveFooterBranding(context)
    drawFooterLogo(context, canvas, variant, top, height)

    val emblemRes = variant.emblemRes
    val hasEmblem = effectiveTier.isPro && emblemRes != null
    if (hasEmblem) {
        drawFooterEmblem(context, canvas, emblemRes, width, top, height)
    }

    drawFooterWatermarkText(context, canvas, width, top, height, colors, hasEmblem)
}

private fun resolveFooterBranding(context: Context): Pair<SupporterTier, LauncherIconVariant> = try {
    val proFeatureManager = ProFeatureManager.getInstance(context)
    val tier = proFeatureManager.effectiveTier.value
    tier to LauncherIconVariant.fromTier(tier)
} catch (_: Throwable) {
    SupporterTier.FREE to LauncherIconVariant.STANDARD
}

private fun drawFooterLogo(
    context: Context,
    canvas: Canvas,
    variant: LauncherIconVariant,
    top: Float,
    height: Int
) {
    val logoTop = (top + (height - FOOTER_LOGO_SIZE_PX) / 2f).toInt()
    val logoLeft = FOOTER_MARGIN_PX.toInt()
    val logoRight = logoLeft + FOOTER_LOGO_SIZE_PX
    val logoBottom = logoTop + FOOTER_LOGO_SIZE_PX

    val logoDrawable = runCatching { ContextCompat.getDrawable(context, variant.iconRes) }.getOrNull()
        ?: runCatching { ContextCompat.getDrawable(context, R.drawable.logo_512) }.getOrNull()

    if (logoDrawable != null) {
        logoDrawable.setBounds(logoLeft, logoTop, logoRight, logoBottom)
        logoDrawable.draw(canvas)
    } else {
        runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.logo_512)?.let { fallback ->
                val scaledLogo = fallback.scale(FOOTER_LOGO_SIZE_PX, FOOTER_LOGO_SIZE_PX)
                canvas.drawBitmap(scaledLogo, FOOTER_MARGIN_PX, top + (height - FOOTER_LOGO_SIZE_PX) / 2f, null)
            }
        }
    }
}

private fun drawFooterEmblem(
    context: Context,
    canvas: Canvas,
    emblemRes: Int,
    width: Int,
    top: Float,
    height: Int
) {
    runCatching {
        val emblemDrawable = ContextCompat.getDrawable(context, emblemRes) ?: return
        val emblemRight = (width - FOOTER_MARGIN_PX).toInt()
        val emblemLeft = emblemRight - FOOTER_EMBLEM_SIZE_PX
        val emblemTop = (top + (height - FOOTER_EMBLEM_SIZE_PX) / 2f).toInt()
        val emblemBottom = emblemTop + FOOTER_EMBLEM_SIZE_PX
        emblemDrawable.setBounds(emblemLeft, emblemTop, emblemRight, emblemBottom)
        emblemDrawable.draw(canvas)
    }
}

private fun drawFooterWatermarkText(
    context: Context,
    canvas: Canvas,
    width: Int,
    top: Float,
    height: Int,
    colors: ShareThemeColors,
    hasEmblem: Boolean
) {
    val availableWidth = calculateAvailableWatermarkWidth(
        totalWidth = width,
        margin = FOOTER_MARGIN_PX,
        logoSize = FOOTER_LOGO_SIZE_PX,
        hasEmblem = hasEmblem,
        emblemSize = FOOTER_EMBLEM_SIZE_PX
    )
    val textPaint = Paint().apply {
        color = colors.footerTextColor
        textSize = WATERMARK_BASE_TEXT_SIZE_PX
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        isAntiAlias = true
    }
    val trackedWith = context.getString(R.string.share_watermark_tracked_with)
    val measuredWidth = textPaint.measureText(trackedWith)
    textPaint.textSize = calculateWatermarkScaledTextSize(measuredWidth, availableWidth)

    val textBounds = Rect()
    textPaint.getTextBounds(trackedWith, 0, trackedWith.length, textBounds)
    val textY = top + (height / 2f) + (textBounds.height() / 2f)
    canvas.drawText(trackedWith, FOOTER_MARGIN_PX + FOOTER_LOGO_SIZE_PX + FOOTER_LOGO_TEXT_GAP_PX, textY, textPaint)
}

internal suspend fun saveAndShare(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    shareText: String? = null
) = withContext(Dispatchers.IO) {
    val imagesFolder = File(context.cacheDir, "images")
    if (!imagesFolder.exists()) imagesFolder.mkdirs()

    val file = File(imagesFolder, fileName)
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_COMPRESSION_QUALITY, it) }

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        if (!shareText.isNullOrBlank()) {
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        clipData = ClipData.newRawUri("Summary", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    withContext(Dispatchers.Main) {
        context.startActivity(Intent.createChooser(intent, "Share with"))
    }
}
