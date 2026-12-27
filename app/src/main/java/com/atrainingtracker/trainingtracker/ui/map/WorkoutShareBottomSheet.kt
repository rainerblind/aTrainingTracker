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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.helpers.saveAndShare
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummaryFormatter
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

private const val TAG_WORKOUT_SHARE_SHEET = "WorkoutShareBottomSheet"
private const val MIN_PREVIEW_ASPECT = 0.5f
private const val MAX_PREVIEW_ASPECT = 2.0f
private const val PREVIEW_WIDTH_FRACTION = 0.92f
private const val ATTACHED_GRID_COLUMNS = 3
private const val THUMBNAIL_MAX_DIM_PX = 240
private const val OPTION_CARD_BG_ALPHA = 0.5f

/**
 * Bottom sheet allowing athletes to select their preferred workout share mode:
 * - Option A: Classic Map & Analytics composite snapshot (Header + Map + Profile + Analytics + Footer)
 * - Option B: Photo with GPS track silhouette, key stats, and branding overlay with a zero-permission
 *   2-tier cascade (1. Attached workout photos -> 2. System Photo Picker) (REQ-UI-447 / ATT-30, ATT-10168)
 */
private class ShareBitmapPool {
    val inFlight = mutableSetOf<Bitmap>()
    val pendingRecycle = mutableSetOf<Bitmap>()

    fun recycleOrDefer(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            if (inFlight.contains(bitmap)) pendingRecycle.add(bitmap) else bitmap.recycle()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutShareBottomSheet(
    workoutData: WorkoutData,
    onDismissRequest: () -> Unit,
    onSelectMapSnapshot: () -> Unit,
    attachedPhotos: List<Uri> = emptyList(),
    initialPhotoUri: Uri? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var composedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isComposing by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var showAttachedPhotosTier by remember { mutableStateOf(false) }
    var composeJob by remember { mutableStateOf<Job?>(null) }
    val bitmapPool = remember { ShareBitmapPool() }

    DisposableEffect(composedBitmap) {
        val current = composedBitmap
        onDispose { bitmapPool.recycleOrDefer(current) }
    }

    val composePhoto: (Uri) -> Unit = { uri ->
        composeJob?.cancel()
        lateinit var launchedJob: Job
        launchedJob = launchComposePhotoJob(
            scope = scope, context = context, uri = uri, workoutData = workoutData,
            onStart = { isComposing = true },
            onComposed = { composed ->
                composedBitmap = composed
                showAttachedPhotosTier = false
            },
            onFinished = { if (composeJob === launchedJob) isComposing = false }
        )
        composeJob = launchedJob
    }

    LaunchedEffect(initialPhotoUri) {
        if (initialPhotoUri != null && composedBitmap == null) composePhoto(initialPhotoUri)
    }

    val launchPicker = rememberSharePhotoPickerLauncher(composePhoto)
    val startCascade: () -> Unit = {
        if (attachedPhotos.isNotEmpty()) showAttachedPhotosTier = true else launchPicker()
    }
    val activePreview = composedBitmap?.takeIf { !it.isRecycled }
    AppModalBottomSheet(
        title = stringResource(resolveShareSheetTitleRes(activePreview != null, showAttachedPhotosTier)),
        icon = Icons.Default.Share, scrollable = !showAttachedPhotosTier, onDismissRequest = onDismissRequest
    ) {
        WorkoutShareSheetBody(
            isComposing, isSharing, activePreview, showAttachedPhotosTier, workoutData, attachedPhotos,
            onSharePreview = { bmp ->
                launchShareComposedPhoto(
                    scope, context, bmp, workoutData, bitmapPool, { isSharing = it }, onDismissRequest
                )
            },
            onChooseDifferentPhoto = {
                composedBitmap = null
                startCascade()
            },
            onSelectAttachedPhoto = composePhoto, onBrowseAllPhotos = launchPicker,
            onDismissRequest = onDismissRequest, onSelectMapSnapshot = onSelectMapSnapshot,
            onStartPhotoCascade = startCascade
        )
    }
}

@Composable
private fun rememberSharePhotoPickerLauncher(onPhotoSelected: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPhotoSelected(uri) }
    return {
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

@Composable
private fun WorkoutShareSheetBody(
    isComposing: Boolean,
    isSharing: Boolean,
    activePreview: Bitmap?,
    showAttachedPhotosTier: Boolean,
    workoutData: WorkoutData,
    attachedPhotos: List<Uri>,
    onSharePreview: (Bitmap) -> Unit,
    onChooseDifferentPhoto: () -> Unit,
    onSelectAttachedPhoto: (Uri) -> Unit,
    onBrowseAllPhotos: () -> Unit,
    onDismissRequest: () -> Unit,
    onSelectMapSnapshot: () -> Unit,
    onStartPhotoCascade: () -> Unit
) {
    when {
        isComposing -> Box(
            modifier = Modifier.fillMaxWidth().height(200.dp),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
        activePreview != null -> WorkoutSharePreviewContent(
            bitmap = activePreview,
            isSharing = isSharing,
            isComposing = isComposing,
            onShareClick = { onSharePreview(activePreview) },
            onChooseDifferentPhoto = onChooseDifferentPhoto
        )
        showAttachedPhotosTier -> WorkoutShareAttachedPhotosContent(
            attachedPhotos = attachedPhotos, onSelectPhoto = onSelectAttachedPhoto, onBrowseAll = onBrowseAllPhotos
        )
        else -> WorkoutShareModeSelectionContent(
            workoutData = workoutData, onDismissRequest = onDismissRequest,
            onSelectMapSnapshot = onSelectMapSnapshot, onStartPhotoCascade = onStartPhotoCascade
        )
    }
}

private fun resolveShareSheetTitleRes(hasPreview: Boolean, showAttachedTier: Boolean): Int = when {
    hasPreview -> R.string.share_preview_title
    showAttachedTier -> R.string.workout_photos_title
    else -> R.string.share_workout_title
}

private fun launchComposePhotoJob(
    scope: CoroutineScope,
    context: Context,
    uri: Uri,
    workoutData: WorkoutData,
    onStart: () -> Unit,
    onComposed: (Bitmap) -> Unit,
    onFinished: () -> Unit
): Job = scope.launch {
    onStart()
    try {
        val outcome = runCatching {
            decodeAndComposeWorkoutPhoto(context, uri, workoutData, onComposed)
        }
        outcome.onFailure { error ->
            if (error is CancellationException) throw error
            Log.e(TAG_WORKOUT_SHARE_SHEET, "Failed to compose workout photo overlay", error)
            showSharePhotoLoadError(context)
        }
    } finally {
        onFinished()
    }
}

private suspend fun decodeAndComposeWorkoutPhoto(
    context: Context,
    uri: Uri,
    workoutData: WorkoutData,
    onComposed: (Bitmap) -> Unit
) {
    val photo = withContext(Dispatchers.IO) { PhotoTrackOverlayComposer.decodeSampledBitmap(context, uri) }
    if (photo == null) {
        showSharePhotoLoadError(context)
        return
    }
    var composed: Bitmap? = null
    try {
        composed = withContext(Dispatchers.Default) {
            PhotoTrackOverlayComposer.composeOverlay(context, photo, workoutData)
        }
    } finally {
        if (composed !== photo && !photo.isRecycled) photo.recycle()
    }
    try {
        coroutineContext.ensureActive()
        onComposed(composed)
    } catch (e: CancellationException) {
        if (!composed.isRecycled) composed.recycle()
        throw e
    }
}

private suspend fun showSharePhotoLoadError(context: Context) {
    withContext(Dispatchers.Main) {
        Toast.makeText(context, R.string.share_error_photo_load, Toast.LENGTH_SHORT).show()
    }
}

private fun launchShareComposedPhoto(
    scope: CoroutineScope,
    context: Context,
    bitmapToShare: Bitmap,
    workoutData: WorkoutData,
    bitmapPool: ShareBitmapPool,
    onSharingChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit
) {
    if (bitmapToShare.isRecycled) return
    scope.launch {
        onSharingChange(true)
        bitmapPool.inFlight.add(bitmapToShare)
        var shouldDismiss = false
        try {
            val radarSummary = workoutData.radarTrafficSummary ?: workoutData.fileBaseName?.let { fileBase ->
                withContext(Dispatchers.IO) {
                    WorkoutRepository.getInstance(context).getRadarTrafficSummary(fileBase)
                }
            }
            val summaryText = RadarTrafficSummaryFormatter.format(radarSummary, context)
            saveAndShare(context, bitmapToShare, "workout_photo_${workoutData.id}.png", summaryText)
            shouldDismiss = true
        } finally {
            bitmapPool.inFlight.remove(bitmapToShare)
            if (bitmapPool.pendingRecycle.remove(bitmapToShare) && !bitmapToShare.isRecycled) {
                bitmapToShare.recycle()
            }
            onSharingChange(false)
        }
        if (shouldDismiss) onDismissRequest()
    }
}

@Composable
private fun WorkoutSharePreviewContent(
    bitmap: Bitmap,
    isSharing: Boolean,
    isComposing: Boolean,
    onShareClick: () -> Unit,
    onChooseDifferentPhoto: () -> Unit
) {
    val aspect = (bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f))
        .coerceIn(MIN_PREVIEW_ASPECT, MAX_PREVIEW_ASPECT)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.share_preview_title),
            modifier = Modifier
                .fillMaxWidth(PREVIEW_WIDTH_FRACTION)
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(12.dp))
        )
        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = onShareClick,
            enabled = !isSharing && !isComposing,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isSharing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.share_cta_button))
            }
        }
        OutlinedButton(onClick = onChooseDifferentPhoto, modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.Default.AddPhotoAlternate,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.share_choose_photo))
        }
    }
}

@Composable
private fun WorkoutShareAttachedPhotosContent(
    attachedPhotos: List<Uri>,
    onSelectPhoto: (Uri) -> Unit,
    onBrowseAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.share_photos_attached_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (attachedPhotos.size <= ATTACHED_GRID_COLUMNS) 120.dp else 240.dp)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(ATTACHED_GRID_COLUMNS),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(attachedPhotos) { uri ->
                    UriThumbnailGridItem(uri = uri, onClick = { onSelectPhoto(uri) })
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedButton(onClick = onBrowseAll, modifier = Modifier.fillMaxWidth()) {
            Icon(imageVector = Icons.Default.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.workout_photos_show_all))
        }
    }
}

@Composable
private fun WorkoutShareModeSelectionContent(
    workoutData: WorkoutData,
    onDismissRequest: () -> Unit,
    onSelectMapSnapshot: () -> Unit,
    onStartPhotoCascade: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ShareModeOptionCard(
            title = stringResource(R.string.share_option_map_snapshot),
            description = stringResource(R.string.share_option_map_snapshot_desc),
            icon = Icons.Default.Map,
            onClick = {
                onDismissRequest()
                onSelectMapSnapshot()
            }
        )
        ShareModeOptionCard(
            title = stringResource(R.string.share_option_photo_track),
            description = stringResource(R.string.share_option_photo_track_desc),
            icon = Icons.Default.AddPhotoAlternate,
            onClick = {
                if (workoutData.mapPolyline.isEmpty()) {
                    Toast.makeText(context, R.string.share_error_no_gps, Toast.LENGTH_SHORT).show()
                } else {
                    onStartPhotoCascade()
                }
            }
        )
    }
}

@Composable
private fun UriThumbnailGridItem(
    uri: Uri,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(uri) { mutableStateOf(true) }

    DisposableEffect(bitmap) {
        val current = bitmap
        onDispose { if (current != null && !current.isRecycled) current.recycle() }
    }
    LaunchedEffect(uri) {
        isLoading = true
        var decoded: Bitmap? = null
        try {
            decoded = withContext(Dispatchers.IO) {
                PhotoTrackOverlayComposer.decodeSampledBitmap(context, uri, maxDim = THUMBNAIL_MAX_DIM_PX)
            }
            ensureActive()
            bitmap = decoded
            decoded = null
        } finally {
            if (decoded != null && !decoded.isRecycled) decoded.recycle()
            isLoading = false
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val activeBitmap = bitmap?.takeIf { !it.isRecycled }
            when {
                activeBitmap != null -> Image(
                    bitmap = activeBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                isLoading -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                else -> Icon(
                    imageVector = Icons.Default.AddPhotoAlternate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun ShareModeOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = OPTION_CARD_BG_ALPHA)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
