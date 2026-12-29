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

package com.atrainingtracker.trainingtracker.ui.aftermath.photos

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapTestTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private const val PREVIEW_DECODE_MAX_DIM = 1200

/**
 * Preview bottom sheet displaying a full photo preview (or swipeable/steppable multi-photo group
 * from the Full-Screen Workout map), capture timestamp, caption, deletion action, and direct
 * handoff to [WorkoutShareBottomSheet] (`REQ-UI-448.2` / `ATT-43`, `REQ-MAP-079.5` / `ATT-9905`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutPhotoPreviewBottomSheet(
    photo: WorkoutPhotoEntry,
    onDismissRequest: () -> Unit,
    onDeletePhoto: (WorkoutPhotoEntry) -> Unit,
    onShareOverlay: (WorkoutPhotoEntry) -> Unit,
    photos: List<WorkoutPhotoEntry> = listOf(photo),
    initialIndex: Int = 0
) {
    val effectivePhotos = remember(photos, photo) { photos.ifEmpty { listOf(photo) } }
    val safeInitialIndex = initialIndex.coerceIn(0, effectivePhotos.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { effectivePhotos.size }
    )
    val coroutineScope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage.coerceIn(0, effectivePhotos.lastIndex)
    val activePhoto = effectivePhotos[currentPage]
    var showDeleteConfirm by remember { mutableStateOf(false) }

    AppModalBottomSheet(
        title = activePhoto.caption?.takeIf { it.isNotBlank() } ?: stringResource(R.string.workout_photos_title),
        icon = Icons.Default.PhotoCamera,
        onDismissRequest = onDismissRequest
    ) {
        WorkoutPhotoPreviewSheetBody(
            effectivePhotos = effectivePhotos,
            activePhoto = activePhoto,
            pagerState = pagerState,
            currentPage = currentPage,
            onStepToPage = { target -> coroutineScope.launch { pagerState.animateScrollToPage(target) } },
            onShare = {
                onDismissRequest()
                onShareOverlay(activePhoto)
            },
            onRequestDelete = { showDeleteConfirm = true }
        )
    }

    if (showDeleteConfirm) {
        WorkoutPhotoDeleteConfirmationDialog(
            onDismiss = { showDeleteConfirm = false },
            onConfirmDelete = {
                showDeleteConfirm = false
                onDismissRequest()
                onDeletePhoto(activePhoto)
            }
        )
    }
}

@Composable
private fun WorkoutPhotoPreviewSheetBody(
    effectivePhotos: List<WorkoutPhotoEntry>,
    activePhoto: WorkoutPhotoEntry,
    pagerState: androidx.compose.foundation.pager.PagerState,
    currentPage: Int,
    onStepToPage: (Int) -> Unit,
    onShare: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (effectivePhotos.size > 1) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .testTag(WorkoutPhotoMapTestTags.PREVIEW_PAGER)
            ) { page ->
                WorkoutPhotoPreviewImageBox(photo = effectivePhotos[page])
            }
            WorkoutPhotoPreviewStepperRow(
                currentPage = currentPage,
                totalCount = effectivePhotos.size,
                onPrevious = { onStepToPage((currentPage - 1).coerceAtLeast(0)) },
                onNext = { onStepToPage((currentPage + 1).coerceAtMost(effectivePhotos.lastIndex)) }
            )
        } else {
            WorkoutPhotoPreviewImageBox(photo = activePhoto)
        }

        WorkoutPhotoPreviewMetadata(photo = activePhoto)
        Spacer(modifier = Modifier.height(4.dp))
        WorkoutPhotoPreviewActions(
            onShare = onShare,
            onRequestDelete = onRequestDelete
        )
    }
}

@Composable
private fun WorkoutPhotoPreviewImageBox(
    photo: WorkoutPhotoEntry,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var fullBitmap by remember(photo.filePath) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(photo.filePath) { mutableStateOf(true) }

    LaunchedEffect(photo.filePath) {
        isLoading = true
        fullBitmap = withContext(Dispatchers.IO) {
            PhotoTrackOverlayComposer.decodeSampledBitmap(context, photo.uri, maxDim = PREVIEW_DECODE_MAX_DIM)
        }
        isLoading = false
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = fullBitmap
        when {
            bmp != null -> {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = photo.caption ?: stringResource(R.string.workout_photos_title),
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Fit
                )
            }
            isLoading -> CircularProgressIndicator()
            else -> Text(
                text = stringResource(R.string.share_error_photo_load),
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun WorkoutPhotoPreviewStepperRow(
    currentPage: Int,
    totalCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onPrevious,
            enabled = currentPage > 0,
            modifier = Modifier.testTag(WorkoutPhotoMapTestTags.PREVIEW_PREV_BUTTON)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.NavigateBefore,
                contentDescription = stringResource(R.string.workout_photo_preview_previous)
            )
        }
        Text(
            text = stringResource(R.string.workout_photo_preview_counter, currentPage + 1, totalCount),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(WorkoutPhotoMapTestTags.PREVIEW_COUNTER)
        )
        IconButton(
            onClick = onNext,
            enabled = currentPage < totalCount - 1,
            modifier = Modifier.testTag(WorkoutPhotoMapTestTags.PREVIEW_NEXT_BUTTON)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                contentDescription = stringResource(R.string.workout_photo_preview_next)
            )
        }
    }
}

@Composable
private fun WorkoutPhotoPreviewMetadata(photo: WorkoutPhotoEntry) {
    if (photo.takenAtMs != null && photo.takenAtMs > 0L) {
        val formattedDate = remember(photo.takenAtMs) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(photo.takenAtMs))
        }
        Text(
            text = formattedDate,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (!photo.caption.isNullOrBlank()) {
        Text(
            text = photo.caption,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun WorkoutPhotoPreviewActions(
    onShare: () -> Unit,
    onRequestDelete: () -> Unit
) {
    // Rule 73: Full-width stacked action buttons
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onShare,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Share,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.workout_photos_share_overlay))
        }

        OutlinedButton(
            onClick = onRequestDelete,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.workout_photos_delete))
        }
    }
}

@Composable
private fun WorkoutPhotoDeleteConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.workout_photos_delete)) },
        text = { Text(stringResource(R.string.workout_photos_delete_confirm)) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirmDelete,
                text = stringResource(R.string.delete)
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
