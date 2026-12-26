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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

private const val CARD_ASPECT_RATIO = 0.8f
private const val PREVIEW_MAX_HEIGHT_DP = 360
private const val PREVIEW_CORNER_RADIUS_DP = 12
private const val SEGMENT_HEIGHT_DP = 36
private const val ACTION_ICON_SIZE_DP = 18
private const val ERROR_ICON_SIZE_DP = 32
private const val LOADING_SPINNER_SIZE_DP = 28
private const val SURFACE_DARK_THRESHOLD = 0.5

/**
 * Coordinates safe native [Bitmap] disposal between Compose's [DisposableEffect] and off-thread
 * PNG compression so a preview bitmap is never recycled while drawn or exported (`REQ-SPT-010.1`).
 */
internal class PreviewBitmapHandle(val bitmap: Bitmap) {
    private val lock = Any()
    private var inUseByExport = false
    private var disposeRequested = false

    fun tryPinForExport(): Bitmap? = synchronized(lock) {
        if (disposeRequested || bitmap.isRecycled) null else bitmap.also { inUseByExport = true }
    }

    fun releaseExportPin() = synchronized(lock) {
        inUseByExport = false
        recycleIfEligibleLocked()
    }

    fun dispose() = synchronized(lock) {
        disposeRequested = true
        recycleIfEligibleLocked()
    }

    private fun recycleIfEligibleLocked() {
        if (disposeRequested && !inUseByExport && !bitmap.isRecycled) bitmap.recycle()
    }
}

private sealed interface PreviewRenderState {
    data object Loading : PreviewRenderState
    data class Ready(val handle: PreviewBitmapHandle) : PreviewRenderState
    data object Error : PreviewRenderState
}

/**
 * Modal bottom sheet presenting a live rendered Athlete Passport PNG preview, a Material 3
 * Dark/Light card style switcher, and stacked Share Image / Share as Text actions
 * (`REQ-SPT-006`, `ATT-9842`, `docs/design_guidelines.md` §1.1 & §5.3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportingJourneyShareSheet(
    data: SportingJourneyData,
    tier: SupporterTier,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    isImperial: Boolean = rememberIsImperial(),
    cardRenderer: suspend (Context, SportingJourneyData, SupporterTier, PassportCardTheme, Boolean, Locale) -> Bitmap =
        SportingJourneyCardRenderer::renderBitmap
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val scope = rememberCoroutineScope()
    val defaultTheme = if (TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < SURFACE_DARK_THRESHOLD) {
        PassportCardTheme.DARK_OBSIDIAN
    } else {
        PassportCardTheme.CLEAN_LIGHT
    }

    var selectedTheme by remember { mutableStateOf(defaultTheme) }
    var renderState by remember { mutableStateOf<PreviewRenderState>(PreviewRenderState.Loading) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var isExporting by remember { mutableStateOf(false) }

    val activeHandle = (renderState as? PreviewRenderState.Ready)?.handle
    DisposableEffect(activeHandle) { onDispose { activeHandle?.dispose() } }

    LaunchedEffect(data, tier, selectedTheme, isImperial, locale, retryNonce) {
        renderState = PreviewRenderState.Loading
        renderState = renderPreviewBitmapState {
            cardRenderer(context, data, tier, selectedTheme, isImperial, locale)
        }
    }

    AppModalBottomSheet(
        title = stringResource(R.string.sporting_journey_share_preview_title),
        onDismissRequest = onDismissRequest,
        icon = Icons.Default.Share,
        showCloseButton = true,
        modifier = modifier.testTag("sporting_journey_share_sheet")
    ) {
        SportingJourneyShareSheetBody(
            selectedTheme = selectedTheme,
            previewBitmap = activeHandle?.bitmap,
            isExporting = isExporting,
            previewError = renderState is PreviewRenderState.Error,
            onRetryPreview = { retryNonce++ },
            onSelectTheme = { if (!isExporting) selectedTheme = it },
            onShareImage = {
                val handle = activeHandle ?: return@SportingJourneyShareSheetBody
                if (isExporting) return@SportingJourneyShareSheetBody
                launchPinnedPassportExport(
                    scope = scope,
                    handle = handle,
                    onExportStateChanged = { isExporting = it },
                    onFinished = onDismissRequest
                ) { pinnedBitmap ->
                    SportingJourneyShareHelper.sharePassportImage(
                        context, pinnedBitmap, data, tier, isImperial = isImperial, locale = locale
                    )
                }
            },
            onShareText = {
                SportingJourneyShareHelper.sharePassport(context, data, tier, isImperial = isImperial, locale = locale)
                onDismissRequest()
            }
        )
    }
}

internal fun launchPinnedPassportExport(
    scope: CoroutineScope,
    handle: PreviewBitmapHandle,
    onExportStateChanged: (Boolean) -> Unit,
    onFinished: () -> Unit,
    exportAction: suspend (Bitmap) -> Unit
) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        if (!isActive) return@launch
        val pinnedBitmap = handle.tryPinForExport() ?: return@launch
        onExportStateChanged(true)
        try {
            exportAction(pinnedBitmap)
        } finally {
            handle.releaseExportPin()
            onExportStateChanged(false)
            onFinished()
        }
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend fun renderPreviewBitmapState(render: suspend () -> Bitmap): PreviewRenderState {
    var rendered: Bitmap? = null
    return try {
        rendered = render()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val handle = PreviewBitmapHandle(rendered)
        rendered = null
        PreviewRenderState.Ready(handle)
    } catch (ce: CancellationException) {
        rendered?.takeIf { !it.isRecycled }?.recycle()
        throw ce
    } catch (_: OutOfMemoryError) {
        rendered?.takeIf { !it.isRecycled }?.recycle()
        PreviewRenderState.Error
    } catch (_: Exception) {
        rendered?.takeIf { !it.isRecycled }?.recycle()
        PreviewRenderState.Error
    }
}

/**
 * Stateless presentation body of [SportingJourneyShareSheet] for deterministic Compose UI
 * verification and Light/Dark/AMOLED Preview rendering (`REQ-SPT-006`, `REQ-SPT-010.1`).
 */
@Composable
fun SportingJourneyShareSheetBody(
    selectedTheme: PassportCardTheme,
    previewBitmap: Bitmap?,
    isExporting: Boolean,
    onSelectTheme: (PassportCardTheme) -> Unit,
    onShareImage: () -> Unit,
    onShareText: () -> Unit,
    modifier: Modifier = Modifier,
    previewError: Boolean = false,
    onRetryPreview: () -> Unit = {}
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val safeBitmap = previewBitmap?.takeIf { !it.isRecycled }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_share_sheet_body"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PassportThemeSegmentedRow(
            selectedTheme = selectedTheme,
            enabled = !isExporting,
            palette = palette,
            onSelectTheme = onSelectTheme
        )
        PassportPreviewFrame(
            previewBitmap = safeBitmap,
            previewError = previewError,
            palette = palette,
            onRetryPreview = onRetryPreview
        )
        Spacer(modifier = Modifier.height(4.dp))
        PassportShareActionStack(
            canShareImage = safeBitmap != null && !isExporting,
            isExporting = isExporting,
            onShareImage = onShareImage,
            onShareText = onShareText
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PassportThemeSegmentedRow(
    selectedTheme: PassportCardTheme,
    enabled: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onSelectTheme: (PassportCardTheme) -> Unit
) {
    val options = listOf(
        PassportCardTheme.DARK_OBSIDIAN to R.string.sporting_journey_card_theme_dark,
        PassportCardTheme.CLEAN_LIGHT to R.string.sporting_journey_card_theme_light
    )
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_share_theme_switcher")
    ) {
        options.forEachIndexed { index, (themeOption, labelRes) ->
            val tag = if (themeOption == PassportCardTheme.DARK_OBSIDIAN) {
                "sporting_journey_share_theme_dark"
            } else {
                "sporting_journey_share_theme_light"
            }
            SegmentedButton(
                selected = selectedTheme == themeOption,
                onClick = { onSelectTheme(themeOption) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.accentContainer,
                    activeContentColor = palette.onAccentContainer,
                    activeBorderColor = palette.accent,
                    inactiveContainerColor = palette.cardSurface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    inactiveBorderColor = palette.cardBorder
                ),
                modifier = Modifier.testTag(tag)
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selectedTheme == themeOption) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PassportPreviewFrame(
    previewBitmap: Bitmap?,
    previewError: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onRetryPreview: () -> Unit
) {
    Surface(
        modifier = Modifier
            .heightIn(max = PREVIEW_MAX_HEIGHT_DP.dp)
            .aspectRatio(CARD_ASPECT_RATIO)
            .testTag("sporting_journey_share_preview_card"),
        shape = RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        when {
            previewBitmap != null && !previewBitmap.isRecycled -> {
                val imageBitmap = remember(previewBitmap) { previewBitmap.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = stringResource(R.string.sporting_journey_card_preview_cd),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("sporting_journey_share_preview_image")
                )
            }
            previewError -> PassportPreviewErrorPlaceholder(onRetryPreview = onRetryPreview)
            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("sporting_journey_share_preview_loading"),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = palette.accent,
                    modifier = Modifier.size(LOADING_SPINNER_SIZE_DP.dp)
                )
            }
        }
    }
}

@Composable
private fun PassportPreviewErrorPlaceholder(onRetryPreview: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).testTag("sporting_journey_share_preview_error"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.BrokenImage, contentDescription = null,
            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(ERROR_ICON_SIZE_DP.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.sporting_journey_card_preview_error),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onRetryPreview,
            shape = RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp),
            modifier = Modifier.testTag("sporting_journey_share_preview_retry")
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.sporting_journey_card_preview_retry),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PassportShareActionStack(
    canShareImage: Boolean,
    isExporting: Boolean,
    onShareImage: () -> Unit,
    onShareText: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onShareImage,
            enabled = canShareImage,
            shape = RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp),
            modifier = Modifier.fillMaxWidth().testTag("sporting_journey_share_image_cta")
        ) {
            if (isExporting) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp))
            } else {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sporting_journey_share_image_cta),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        OutlinedButton(
            onClick = onShareText,
            enabled = !isExporting,
            shape = RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp),
            modifier = Modifier.fillMaxWidth().testTag("sporting_journey_share_text_cta")
        ) {
            Icon(
                Icons.AutoMirrored.Filled.TextSnippet, contentDescription = null,
                modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sporting_journey_share_text_cta),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShareSheetPreviewWrapper(
    darkTheme: Boolean,
    amoled: Boolean,
    selectedTheme: PassportCardTheme,
    previewError: Boolean = false
) {
    ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
        AppBottomSheetContent("Share Athlete Passport", onDismissRequest = {}, icon = Icons.Default.Share) {
            SportingJourneyShareSheetBody(
                selectedTheme = selectedTheme,
                previewBitmap = null,
                isExporting = false,
                previewError = previewError,
                onSelectTheme = {},
                onShareImage = {},
                onShareText = {}
            )
        }
    }
}

@Preview(name = "Share Sheet Light", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetLightPreview() =
    ShareSheetPreviewWrapper(darkTheme = false, amoled = false, selectedTheme = PassportCardTheme.CLEAN_LIGHT)

@Preview(name = "Share Sheet Dark", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetDarkPreview() =
    ShareSheetPreviewWrapper(darkTheme = true, amoled = false, selectedTheme = PassportCardTheme.DARK_OBSIDIAN)

@Preview(name = "Share Sheet AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetAmoledPreview() =
    ShareSheetPreviewWrapper(darkTheme = true, amoled = true, selectedTheme = PassportCardTheme.DARK_OBSIDIAN)

@Preview(name = "Share Sheet Error", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetErrorPreview() =
    ShareSheetPreviewWrapper(
        darkTheme = false, amoled = false, selectedTheme = PassportCardTheme.CLEAN_LIGHT, previewError = true
    )
