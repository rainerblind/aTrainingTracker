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
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val PHOTO_CARD_WIDTH_DP = 148
private const val PHOTO_CARD_HEIGHT_DP = 156
private const val PHOTO_CARD_RADIUS_DP = 12
private const val PHOTO_MIN_DECODE_PX = 160
private const val PHOTO_MAX_DECODE_PX = 480
private const val SCRIM_TOP_ALPHA = 0.0f
private const val SCRIM_BOTTOM_ALPHA = 0.88f
private const val SCRIM_SUBTITLE_ALPHA = 0.84f

/**
 * Horizontal scrollable Visual Memories photo strip (`LazyRow`) displaying downsampled
 * workout thumbnails with date/name scrim overlays (`REQ-SPT-007.6`, `ATT-9840`).
 *
 * Tapping any thumbnail navigates straight to that workout's detail screen. Omitted when empty.
 */
@Composable
fun PhotoMemoriesStripSection(
    photos: List<SportingPhotoMemory>,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (photos.isEmpty()) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_photos_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        InsightCardHeader(
            icon = Icons.Default.PhotoLibrary,
            iconTint = palette.accent,
            title = stringResource(R.string.sporting_journey_photos_title),
            pillLabel = stringResource(R.string.sporting_journey_photos_count, photos.size),
            pillColor = palette.accent
        )
        Text(
            text = stringResource(R.string.sporting_journey_photos_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sporting_journey_photos_row"),
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items = photos, key = { it.photoId }) { memory ->
                PhotoMemoryTile(
                    memory = memory,
                    palette = palette,
                    onClick = { onWorkoutClick(memory.workoutId) }
                )
            }
        }
    }
}

@Composable
private fun PhotoMemoryTile(
    memory: SportingPhotoMemory,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(PHOTO_CARD_WIDTH_DP.dp)
            .height(PHOTO_CARD_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(PHOTO_CARD_RADIUS_DP.dp))
            .clickable(onClick = onClick)
            .testTag("sporting_journey_photo_tile_${memory.photoId}"),
        shape = RoundedCornerShape(PHOTO_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.statSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            SampledPhotoThumbnail(
                filePath = memory.filePath,
                contentDescription = memory.workoutName.ifBlank { memory.dateFormatted },
                targetDp = PHOTO_CARD_HEIGHT_DP.dp
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                TTColor.VaultPassportBgStart.copy(alpha = SCRIM_TOP_ALPHA),
                                TTColor.VaultPassportBgStart.copy(alpha = SCRIM_BOTTOM_ALPHA)
                            )
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (memory.workoutName.isNotBlank()) {
                        Text(
                            text = memory.workoutName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TTColor.VaultPassportOnBg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (memory.dateFormatted.isNotBlank()) {
                        Text(
                            text = memory.dateFormatted,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = TTColor.VaultPassportOnBg.copy(alpha = SCRIM_SUBTITLE_ALPHA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Decodes a downsampled thumbnail off the main thread (`Dispatchers.IO`) via
 * [PhotoTrackOverlayComposer.decodeSampledBitmap] to prevent OOM and UI jank (`REQ-SPT-007.6`).
 */
@Composable
internal fun SampledPhotoThumbnail(
    filePath: String,
    contentDescription: String,
    targetDp: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val maxDimPx = remember(targetDp, density) {
        (targetDp.value * density.density).roundToInt().coerceIn(PHOTO_MIN_DECODE_PX, PHOTO_MAX_DECODE_PX)
    }
    var bitmap by remember(filePath, maxDimPx) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(filePath, maxDimPx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(filePath)
                if (!file.exists() || !file.isFile) return@runCatching null
                PhotoTrackOverlayComposer.decodeSampledBitmap(
                    context = context,
                    uri = Uri.fromFile(file),
                    maxDim = maxDimPx
                )
            }.getOrNull()
        }
    }

    val decoded = bitmap
    if (decoded != null) {
        Image(
            bitmap = decoded.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize()
        )
    } else {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
