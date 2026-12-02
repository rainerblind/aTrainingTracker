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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.launch
import java.util.Locale

private const val CARD_ASPECT_RATIO = 0.8f
private const val PREVIEW_MAX_HEIGHT_DP = 360
private const val PREVIEW_CORNER_RADIUS_DP = 12
private const val SEGMENT_HEIGHT_DP = 36
private const val ACTION_ICON_SIZE_DP = 18
private const val LOADING_SPINNER_SIZE_DP = 28
private const val SURFACE_DARK_THRESHOLD = 0.5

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
    isImperial: Boolean = resolveIsImperial()
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val scope = rememberCoroutineScope()
    val defaultTheme = if (TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < SURFACE_DARK_THRESHOLD) {
        PassportCardTheme.DARK_OBSIDIAN
    } else {
        PassportCardTheme.CLEAN_LIGHT
    }

    var selectedTheme by remember { mutableStateOf(defaultTheme) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isExporting by remember { mutableStateOf(false) }

    LaunchedEffect(data, tier, selectedTheme, isImperial, locale) {
        previewBitmap = SportingJourneyCardRenderer.renderBitmap(
            context = context,
            data = data,
            tier = tier,
            theme = selectedTheme,
            isImperial = isImperial,
            locale = locale
        )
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
            previewBitmap = previewBitmap,
            isExporting = isExporting,
            onSelectTheme = { selectedTheme = it },
            onShareImage = {
                val bitmap = previewBitmap ?: return@SportingJourneyShareSheetBody
                if (isExporting) return@SportingJourneyShareSheetBody
                isExporting = true
                scope.launch {
                    try {
                        SportingJourneyShareHelper.sharePassportImage(
                            context = context,
                            bitmap = bitmap,
                            data = data,
                            tier = tier
                        )
                    } finally {
                        isExporting = false
                        onDismissRequest()
                    }
                }
            },
            onShareText = {
                SportingJourneyShareHelper.sharePassport(context, data, tier)
                onDismissRequest()
            }
        )
    }
}

/**
 * Stateless presentation body of [SportingJourneyShareSheet] for deterministic Compose UI
 * verification and Light/Dark/AMOLED `@Preview` rendering (`REQ-SPT-006`).
 */
@Composable
fun SportingJourneyShareSheetBody(
    selectedTheme: PassportCardTheme,
    previewBitmap: Bitmap?,
    isExporting: Boolean,
    onSelectTheme: (PassportCardTheme) -> Unit,
    onShareImage: () -> Unit,
    onShareText: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_share_sheet_body"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PassportThemeSegmentedRow(
            selectedTheme = selectedTheme,
            palette = palette,
            onSelectTheme = onSelectTheme
        )
        PassportPreviewFrame(
            previewBitmap = previewBitmap,
            palette = palette
        )
        Spacer(modifier = Modifier.height(4.dp))
        PassportShareActionStack(
            canShareImage = previewBitmap != null && !isExporting,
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
    palette: TTColor.SportingJourneyPalette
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
        if (previewBitmap != null) {
            Image(
                bitmap = previewBitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.sporting_journey_card_preview_cd),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("sporting_journey_share_preview_image")
            )
        } else {
            Box(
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
private fun PassportShareActionStack(
    canShareImage: Boolean,
    isExporting: Boolean,
    onShareImage: () -> Unit,
    onShareText: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onShareImage,
            enabled = canShareImage,
            shape = RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sporting_journey_share_image_cta")
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp)
                )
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
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sporting_journey_share_text_cta")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.TextSnippet,
                contentDescription = null,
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

@Preview(name = "Share Sheet Light", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        AppBottomSheetContent(
            title = "Share Athlete Passport",
            onDismissRequest = {},
            icon = Icons.Default.Share
        ) {
            SportingJourneyShareSheetBody(
                selectedTheme = PassportCardTheme.CLEAN_LIGHT,
                previewBitmap = null,
                isExporting = false,
                onSelectTheme = {},
                onShareImage = {},
                onShareText = {}
            )
        }
    }
}

@Preview(name = "Share Sheet Dark", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        AppBottomSheetContent(
            title = "Share Athlete Passport",
            onDismissRequest = {},
            icon = Icons.Default.Share
        ) {
            SportingJourneyShareSheetBody(
                selectedTheme = PassportCardTheme.DARK_OBSIDIAN,
                previewBitmap = null,
                isExporting = false,
                onSelectTheme = {},
                onShareImage = {},
                onShareText = {}
            )
        }
    }
}

@Preview(name = "Share Sheet AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyShareSheetAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        AppBottomSheetContent(
            title = "Share Athlete Passport",
            onDismissRequest = {},
            icon = Icons.Default.Share
        ) {
            SportingJourneyShareSheetBody(
                selectedTheme = PassportCardTheme.DARK_OBSIDIAN,
                previewBitmap = null,
                isExporting = false,
                onSelectTheme = {},
                onShareImage = {},
                onShareText = {}
            )
        }
    }
}
