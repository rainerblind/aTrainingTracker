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

package com.atrainingtracker.trainingtracker.migration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

internal const val STRAVA_ARCHIVE_GUIDE_BUTTON_TAG = "strava_archive_guide_button"
internal const val STRAVA_ARCHIVE_GUIDE_SHEET_TAG = "strava_archive_guide_sheet"
internal const val STRAVA_ARCHIVE_GUIDE_OPEN_BROWSER_TAG = "strava_archive_guide_open_browser"
internal const val STRAVA_ARCHIVE_GUIDE_CLOSE_TAG = "strava_archive_guide_close"
internal const val STRAVA_ARCHIVE_GUIDE_REASSURANCE_TAG = "strava_archive_guide_reassurance"

/**
 * Material 3 modal bottom sheet guiding athletes through requesting their Strava Bulk Export
 * archive in a web browser (`REQ-MIG-071.2`, `ATT-10637`).
 *
 * Uses [AppModalBottomSheet] with vertically stacked full-width CTAs (`Rule 73`) so long
 * localized button labels (e.g., German `"Strava im Browser öffnen"`) never clip or wrap
 * awkwardly at 130% font scale.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StravaBulkExportGuideBottomSheet(
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppModalBottomSheet(
        title = stringResource(R.string.import_strava_archive_guide_title),
        icon = Icons.AutoMirrored.Outlined.HelpOutline,
        onDismissRequest = onDismiss,
        modifier = modifier.testTag(STRAVA_ARCHIVE_GUIDE_SHEET_TAG),
        actions = {
            StravaBulkExportGuideActions(
                onOpenBrowser = onOpenBrowser,
                onDismiss = onDismiss
            )
        }
    ) {
        StravaBulkExportGuideStepsContent()
    }
}

@Composable
internal fun StravaBulkExportGuideStepsContent() {
    Text(
        text = stringResource(R.string.import_strava_archive_guide_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NumberedGuideStep(
            stepNumber = 1,
            text = stringResource(R.string.import_strava_archive_guide_step1)
        )
        NumberedGuideStep(
            stepNumber = 2,
            text = stringResource(R.string.import_strava_archive_guide_step2)
        )
        ReassuranceNoticeCard(
            text = stringResource(R.string.import_strava_archive_guide_reassurance)
        )
        NumberedGuideStep(
            stepNumber = 3,
            text = stringResource(R.string.import_strava_archive_guide_step3)
        )
    }
}

@Composable
private fun NumberedGuideStep(
    stepNumber: Int,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stepNumber.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp)
        )
    }
}

@Composable
private fun ReassuranceNoticeCard(text: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STRAVA_ARCHIVE_GUIDE_REASSURANCE_TAG),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun StravaBulkExportGuideActions(
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onOpenBrowser,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(STRAVA_ARCHIVE_GUIDE_OPEN_BROWSER_TAG)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.import_strava_archive_guide_open_browser),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(STRAVA_ARCHIVE_GUIDE_CLOSE_TAG)
        ) {
            Text(
                text = stringResource(R.string.close),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "Strava Bulk Export Guide - Light", showBackground = true)
@Composable
private fun StravaBulkExportGuidePreviewLight() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        AppBottomSheetContent(
            title = stringResource(R.string.import_strava_archive_guide_title),
            icon = Icons.AutoMirrored.Outlined.HelpOutline,
            onDismissRequest = {},
            actions = { StravaBulkExportGuideActions(onOpenBrowser = {}, onDismiss = {}) }
        ) {
            StravaBulkExportGuideStepsContent()
        }
    }
}

@Preview(name = "Strava Bulk Export Guide - Dark", showBackground = true)
@Composable
private fun StravaBulkExportGuidePreviewDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        AppBottomSheetContent(
            title = stringResource(R.string.import_strava_archive_guide_title),
            icon = Icons.AutoMirrored.Outlined.HelpOutline,
            onDismissRequest = {},
            actions = { StravaBulkExportGuideActions(onOpenBrowser = {}, onDismiss = {}) }
        ) {
            StravaBulkExportGuideStepsContent()
        }
    }
}

@Preview(name = "Strava Bulk Export Guide - AMOLED", showBackground = true)
@Composable
private fun StravaBulkExportGuidePreviewAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        AppBottomSheetContent(
            title = stringResource(R.string.import_strava_archive_guide_title),
            icon = Icons.AutoMirrored.Outlined.HelpOutline,
            onDismissRequest = {},
            actions = { StravaBulkExportGuideActions(onOpenBrowser = {}, onDismiss = {}) }
        ) {
            StravaBulkExportGuideStepsContent()
        }
    }
}
