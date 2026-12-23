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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutPathPreviewMap
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.roundToInt

private val RACE_MAP_PREVIEW_HEIGHT_DP = 152.dp
private val EPIC_MAP_PREVIEW_HEIGHT_DP = 184.dp
private val RACE_PHOTO_THUMBNAIL_WIDTH_DP = 80.dp
private val RACE_PHOTO_THUMBNAIL_HEIGHT_DP = 80.dp
private val EPIC_PHOTO_THUMBNAIL_WIDTH_DP = 112.dp
private val EPIC_PHOTO_THUMBNAIL_HEIGHT_DP = 84.dp
private const val SHOWCASE_PHOTO_MIN_DECODE_PX = 192
private const val SHOWCASE_PHOTO_MAX_DECODE_PX = 360

/**
 * Resolved header presentation for [MilestoneWorkoutCard] (`REQ-REV-019.3.1`, `REQ-REV-027.3.1`,
 * `ATT-10736`).
 */
internal data class ResolvedMilestoneCardHeader(
    val title: String,
    @param:DrawableRes val sportIconResId: Int,
    @param:StringRes val sportLabelRes: Int?,
    val fallbackSportName: String
)

/**
 * Resolves card title, sport icon, and sport label for a linked [workout] on [MilestoneWorkoutCard]
 * (`REQ-REV-019.3.1`, `REQ-REV-027.3.1`, `ATT-10736`).
 */
internal fun resolveLinkedRaceHeader(
    workout: WorkoutData,
    raceResult: RaceResult?,
    isRaceTab: Boolean
): ResolvedMilestoneCardHeader {
    val activeResult = raceResult?.takeIf { isRaceTab }
    val resolvedTitle = activeResult?.eventName?.trim()?.takeIf { it.isNotEmpty() }
        ?: workout.workoutName
    val resolvedRaceSport = activeResult?.bSport?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        RaceSportType.fromStorageKey(raw, fallback = workout.bSportType)
    }
    return ResolvedMilestoneCardHeader(
        title = resolvedTitle,
        sportIconResId = resolvedRaceSport?.iconResId ?: workout.bSportType.iconResId,
        sportLabelRes = resolvedRaceSport?.labelRes,
        fallbackSportName = workout.sportName
    )
}

/**
 * Trophy-grade workout showcase card for [MilestoneTab.RACES] and story-forward gallery card for
 * [MilestoneTab.EPICS] (`REQ-REV-019.3`, `REQ-REV-019.5`, `REQ-REV-019.6`, `ATT-9023`, `ATT-10737`).
 *
 * Uses harmonized aTrainingTracker Blue (`primary`) for Races vs. warm Gold/Amber (`TTColor.epicBadgeColors()`)
 * for Epics, omits redundant tab-duplicate badges (`Race` in Races, `Epic` in Epics), aligns 2×2
 * telemetry ordering across both tabs (`[Distance, Time Active] / [Pace/Speed, Ascent/NP]`),
 * elevates hero map & photo gallery framing on Epics, and renders notes as lightweight muted text.
 */
@Composable
fun MilestoneWorkoutCard(
    workout: WorkoutData,
    tab: MilestoneTab,
    isPlayServiceAvailable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    raceResult: RaceResult? = null,
    photos: List<WorkoutPhotoEntry> = emptyList()
) {
    val isRaceTab = tab == MilestoneTab.RACES
    val accentColor = if (isRaceTab) {
        MaterialTheme.colorScheme.primary
    } else {
        TTColor.epicBadgeColors().accent
    }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.workoutCard(workout.id))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Transparent)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accentColor)
            )
            MilestoneWorkoutCardBody(
                workout = workout,
                tab = tab,
                isPlayServiceAvailable = isPlayServiceAvailable,
                raceResult = raceResult,
                photos = photos,
                onClick = onClick
            )
        }
    }
}

@Composable
private fun MilestoneWorkoutCardBody(
    workout: WorkoutData,
    tab: MilestoneTab,
    isPlayServiceAvailable: Boolean,
    raceResult: RaceResult?,
    photos: List<WorkoutPhotoEntry>,
    onClick: () -> Unit
) {
    val isRaceTab = tab == MilestoneTab.RACES
    val storyText = resolveMilestoneStoryText(workout)
    val displayableRaceResult = raceResult?.takeIf { isRaceTab && it.hasShowcaseDisplayableResult() }
    val resolvedHeader = resolveLinkedRaceHeader(workout, raceResult, isRaceTab)
    val headerSportLabel = resolvedHeader.sportLabelRes?.let { stringResource(it) } ?: resolvedHeader.fallbackSportName

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MilestoneWorkoutCardHeader(workout, isRaceTab, resolvedHeader, headerSportLabel)
        displayableRaceResult?.let { MilestoneOfficialResultStrip(workout.id, it) }
        if (isPlayServiceAvailable && workout.mapPolyline.isNotBlank()) {
            MilestoneWorkoutMapHero(
                workout = workout,
                heightDp = if (isRaceTab) RACE_MAP_PREVIEW_HEIGHT_DP else EPIC_MAP_PREVIEW_HEIGHT_DP,
                onClick = onClick
            )
        }
        if (!isRaceTab && photos.isNotEmpty()) {
            MilestoneWorkoutPhotoStrip(
                workoutId = workout.id,
                photos = photos,
                thumbWidth = EPIC_PHOTO_THUMBNAIL_WIDTH_DP,
                thumbHeight = EPIC_PHOTO_THUMBNAIL_HEIGHT_DP,
                onPhotoClick = onClick
            )
        }
        MilestoneHeadlineMetricsGrid(workout = workout, isRaceTab = isRaceTab)
        if (isRaceTab && photos.isNotEmpty()) {
            MilestoneWorkoutPhotoStrip(
                workoutId = workout.id,
                photos = photos,
                thumbWidth = RACE_PHOTO_THUMBNAIL_WIDTH_DP,
                thumbHeight = RACE_PHOTO_THUMBNAIL_HEIGHT_DP,
                onPhotoClick = onClick
            )
        }
        storyText?.let { MilestoneStoryCallout(storyText = it, maxLines = if (isRaceTab) 3 else 2) }
    }
}

@Composable
private fun MilestoneWorkoutMapHero(
    workout: WorkoutData,
    heightDp: Dp,
    onClick: () -> Unit
) {
    val startTitle = workout.startLocationName?.takeIf { it.isNotBlank() }?.let {
        "${stringResource(R.string.Start)}: $it"
    }
    val endTitle = workout.endLocationName?.takeIf { it.isNotBlank() }?.let {
        "${stringResource(R.string.Stop)}: $it"
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp)
            .clip(shape)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), shape)
            .testTag(MilestoneTestTags.WORKOUT_MAP_PREVIEW)
    ) {
        WorkoutPathPreviewMap(
            workoutData = workout,
            startTitle = startTitle,
            endTitle = endTitle,
            modifier = Modifier.matchParentSize(),
            onMapClick = onClick
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MilestoneWorkoutCardHeader(
    workout: WorkoutData,
    isRaceTab: Boolean,
    resolvedHeader: ResolvedMilestoneCardHeader,
    headerSportLabel: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(
            painter = painterResource(id = resolvedHeader.sportIconResId),
            contentDescription = headerSportLabel,
            modifier = Modifier.size(32.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = resolvedHeader.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${workout.formattedDate} · $headerSportLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                // Omit redundant tab-duplicate badges: only surface cross-tab distinction when dual-tagged
                if (!isRaceTab && workout.race) {
                    MilestoneDistinctionBadge(
                        workoutId = workout.id,
                        isRace = true
                    )
                }
                if (isRaceTab && workout.epic) {
                    MilestoneDistinctionBadge(
                        workoutId = workout.id,
                        isRace = false
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestoneWorkoutPhotoStrip(
    workoutId: Long,
    photos: List<WorkoutPhotoEntry>,
    thumbWidth: Dp,
    thumbHeight: Dp,
    onPhotoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.photoStrip(workoutId)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(
            items = photos,
            key = { index, photo -> if (photo.id > 0L) photo.id else -(index + 1L) }
        ) { index, photo ->
            MilestonePhotoThumbnail(
                workoutId = workoutId,
                index = index,
                photo = photo,
                thumbWidth = thumbWidth,
                thumbHeight = thumbHeight,
                onClick = onPhotoClick
            )
        }
    }
}

@Composable
private fun MilestonePhotoThumbnail(
    workoutId: Long,
    index: Int,
    photo: WorkoutPhotoEntry,
    thumbWidth: Dp,
    thumbHeight: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetMaxDim = remember(density, thumbWidth, thumbHeight) {
        (maxOf(thumbWidth.value, thumbHeight.value) * density.density)
            .roundToInt()
            .coerceIn(SHOWCASE_PHOTO_MIN_DECODE_PX, SHOWCASE_PHOTO_MAX_DECODE_PX)
    }

    var bitmap by remember(photo.filePath, targetMaxDim) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(photo.filePath, targetMaxDim) { mutableStateOf(true) }

    LaunchedEffect(photo.filePath, targetMaxDim) {
        bitmap = withContext(Dispatchers.IO) {
            PhotoTrackOverlayComposer.decodeSampledBitmap(context, photo.uri, maxDim = targetMaxDim)
        }
        isLoading = false
    }

    val contentDescription = photo.caption?.trim()?.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.milestones_photo_thumbnail_cd, index + 1)

    Surface(
        modifier = modifier
            .size(width = thumbWidth, height = thumbHeight)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(MilestoneTestTags.photoThumbnail(workoutId, index)),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val loadedBitmap = bitmap
            if (loadedBitmap != null) {
                Image(
                    bitmap = loadedBitmap.asImageBitmap(),
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PhotoCamera,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun MilestoneDistinctionBadge(
    workoutId: Long,
    isRace: Boolean,
    modifier: Modifier = Modifier
) {
    val epicColors = TTColor.epicBadgeColors()
    val containerColor = if (isRace) MaterialTheme.colorScheme.primaryContainer else epicColors.container
    val contentColor = if (isRace) MaterialTheme.colorScheme.onPrimaryContainer else epicColors.onContainer
    val iconTint = if (isRace) MaterialTheme.colorScheme.primary else epicColors.accent
    val icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome
    val label = stringResource(if (isRace) R.string.race_badge else R.string.epic_badge)
    val border = if (isRace) null else BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.55f))

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = modifier.testTag(MilestoneTestTags.distinctionBadge(workoutId, isRace))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Unified 2×2 headline telemetry grid shared between Races and Epics (`REQ-REV-019.3.1`, `ATT-10737`):
 * Row 1: `[Distance | Active Time]`
 * Row 2: `[Pace/Speed | NP (on Race power workouts) or Ascent]`
 */
@Composable
private fun MilestoneHeadlineMetricsGrid(
    workout: WorkoutData,
    isRaceTab: Boolean,
    modifier: Modifier = Modifier
) {
    val formatters = LocalMetricFormatter.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_distance,
                label = stringResource(R.string.distance),
                value = formatters.distance.format_with_units(workout.totalDistance),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
            MetricItem(
                iconRes = R.drawable.ic_time_active,
                label = stringResource(R.string.time_active),
                value = formatters.time.format(workout.activeTimeSec),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
        }
        MilestoneSecondaryMetricsRow(workout = workout, isRaceTab = isRaceTab)
    }
}

@Composable
private fun MilestoneSecondaryMetricsRow(
    workout: WorkoutData,
    isRaceTab: Boolean
) {
    val formatters = LocalMetricFormatter.current
    val isRun = workout.bSportType == BSportType.RUN
    val speedOrPaceLabel = stringResource(if (isRun) R.string.pace else R.string.speed)
    val speedOrPaceValue = when {
        workout.avgSpeedMps <= 0.0 -> "--"
        isRun -> formatters.pace.format_with_units(1.0 / workout.avgSpeedMps)
        else -> formatters.speed.format_with_units(workout.avgSpeedMps)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (workout.avgSpeedMps > 0.0 || isRaceTab) {
            MetricItem(
                iconRes = R.drawable.ic_speed,
                label = speedOrPaceLabel,
                value = speedOrPaceValue,
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        val npWatts = workout.normalizedPowerWatts
        if (isRaceTab && npWatts != null && npWatts > 0.0) {
            MetricItem(
                iconRes = null,
                label = stringResource(R.string.normalized_power_short),
                value = stringResource(R.string.workout_power_value_watts_format, npWatts),
                layout = MetricLayout.VERTICAL,
                modifier = Modifier.weight(1f)
            )
        } else if (workout.ascentMeters > 0L || !isRaceTab) {
            MetricItem(
                iconRes = R.drawable.ic_ascent,
                label = stringResource(R.string.ascent_short),
                value = formatters.altitude.format_with_units(workout.ascentMeters),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Localized empty state placeholder explaining how to tag workouts as Race or Epic in Edit Workout
 * (`REQ-REV-019.4`, `ATT-9023`).
 */
@Composable
fun MilestoneEmptyState(
    tab: MilestoneTab,
    modifier: Modifier = Modifier
) {
    val isRace = tab == MilestoneTab.RACES
    EmptyStatePlaceholder(
        message = stringResource(
            if (isRace) R.string.milestones_empty_races_title else R.string.milestones_empty_epics_title
        ),
        hint = stringResource(
            if (isRace) R.string.milestones_empty_races_hint else R.string.milestones_empty_epics_hint
        ),
        icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome,
        modifier = modifier.testTag(
            if (isRace) MilestoneTestTags.EMPTY_RACES else MilestoneTestTags.EMPTY_EPICS
        )
    )
}

// --- PREVIEWS (Design Guidelines §4: Light & Dark, Populated & Empty) ---

private fun previewSampleRaceWorkout(): WorkoutData = WorkoutData(
    id = 101L,
    finished = true,
    fileBaseName = "race_preview",
    workoutName = "Berlin Half Marathon",
    sportId = 1L,
    sportName = "Running",
    bSportType = BSportType.RUN,
    startTimeS = 1_760_000_000L,
    formattedDate = "12.10.2026",
    formattedTime = "09:15",
    localDateTime = LocalDateTime.of(2026, 10, 12, 9, 15),
    equipmentName = "Carbon Racers",
    equipmentId = 1L,
    commute = false,
    trainer = false,
    race = true,
    epic = true,
    mapPolyline = "",
    encodedAltitudes = "",
    encodedDistances = "",
    uploadToStrava = 0,
    totalDistance = 21_100.0,
    maxDisplacement = 8_500.0,
    activeTimeSec = 5_112L,
    totalTimeSec = 5_112L,
    avgSpeedMps = 4.127,
    ascentMeters = 95L,
    descentMeters = 92L,
    minAltitude = 34.0,
    maxAltitude = 68.0,
    description = "Negative split through Tiergarten and a strong final 3 km kick to a new personal best.",
    goal = "Sub 1:26",
    method = null,
    stravaSportName = "Run"
)

private fun previewSampleEpicWorkout(): WorkoutData = WorkoutData(
    id = 202L,
    finished = true,
    fileBaseName = "epic_preview",
    workoutName = "Stelvio & Gavia Alpine Loop",
    sportId = 2L,
    sportName = "Road Cycling",
    bSportType = BSportType.BIKE,
    startTimeS = 1_755_000_000L,
    formattedDate = "18.08.2026",
    formattedTime = "06:30",
    localDateTime = LocalDateTime.of(2026, 8, 18, 6, 30),
    equipmentName = "Endurance Road",
    equipmentId = 2L,
    commute = false,
    trainer = false,
    race = false,
    epic = true,
    mapPolyline = "",
    encodedAltitudes = "",
    encodedDistances = "",
    uploadToStrava = 0,
    totalDistance = 148_500.0,
    maxDisplacement = 42_000.0,
    activeTimeSec = 23_400L,
    totalTimeSec = 26_100L,
    avgSpeedMps = 6.346,
    ascentMeters = 3_840L,
    descentMeters = 3_840L,
    minAltitude = 1_120.0,
    maxAltitude = 2_758.0,
    description = "48 hairpins into thin mountain air at sunrise, followed by an unforgettable descent into Bormio.",
    goal = null,
    method = null,
    stravaSportName = "Ride"
)

@Preview(name = "Race Showcase Light", showBackground = true)
@Preview(name = "Race Showcase Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceShowcase() {
    val sample = previewSampleRaceWorkout()
    val sampleResult = RaceResult(
        id = 1L,
        workoutId = sample.id,
        distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = 21_097.5,
        officialTimeMs = 5_112_000L,
        placeOverall = 14,
        totalFinishers = 1_240,
        ageGroup = "M40",
        placeAgeGroup = 2,
        totalAgeGroupFinishers = 180,
        bibNumber = "1482"
    )
    val samplePhotos = listOf(
        WorkoutPhotoEntry(id = 1L, workoutId = sample.id, filePath = "/preview/finish.jpg", caption = "Finish line"),
        WorkoutPhotoEntry(id = 2L, workoutId = sample.id, filePath = "/preview/medal.jpg", caption = "Medal")
    )
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MilestoneHallOfFameCard(
                    tab = MilestoneTab.RACES,
                    stats = calculateMilestoneAggregateStats(listOf(sample)),
                    officialStats = calculateRaceHallOfFameOfficialStats(listOf(sample), listOf(sampleResult))
                )
                MilestoneWorkoutCard(
                    workout = sample,
                    tab = MilestoneTab.RACES,
                    isPlayServiceAvailable = false,
                    onClick = {},
                    raceResult = sampleResult,
                    photos = samplePhotos
                )
            }
        }
    }
}

@Preview(name = "Epic Showcase Light", showBackground = true)
@Preview(name = "Epic Showcase Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewEpicShowcase() {
    val sample = previewSampleEpicWorkout()
    val samplePhotos = listOf(
        WorkoutPhotoEntry(id = 10L, workoutId = sample.id, filePath = "/preview/stelvio_1.jpg", caption = "Hairpins"),
        WorkoutPhotoEntry(id = 11L, workoutId = sample.id, filePath = "/preview/stelvio_2.jpg", caption = "Summit"),
        WorkoutPhotoEntry(id = 12L, workoutId = sample.id, filePath = "/preview/stelvio_3.jpg", caption = "Bormio")
    )
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MilestoneHallOfFameCard(
                    tab = MilestoneTab.EPICS,
                    stats = calculateMilestoneAggregateStats(listOf(sample))
                )
                MilestoneWorkoutCard(
                    workout = sample,
                    tab = MilestoneTab.EPICS,
                    isPlayServiceAvailable = false,
                    onClick = {},
                    photos = samplePhotos
                )
            }
        }
    }
}

@Preview(name = "Empty Race State Light", showBackground = true)
@Preview(name = "Empty Epic State Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewEmptyMilestoneState() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            MilestoneEmptyState(tab = MilestoneTab.RACES)
        }
    }
}
