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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Educational and medical guidance sheet for Heart Rate Variability (HRV) metrics and aerobic threshold pacing
 * conforming to REQ-TRK-061.5, Rule 71 (theme color centralization), and Rule 72 (zero nested verticalScroll).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HrvInfoBottomSheet(
    onDismissRequest: () -> Unit,
    signalQualityStatus: HrvSignalQualityStatus? = null,
    dfaA1ThresholdT1: Float = 0.75f,
    dfaA1ThresholdT2: Float = 0.50f,
    prioritizeMorningCheckInfo: Boolean = false,
    modifier: Modifier = Modifier
) {
    AppModalBottomSheet(
        title = stringResource(R.string.hrv_info_title),
        onDismissRequest = onDismissRequest,
        icon = Icons.Default.Favorite,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (signalQualityStatus == HrvSignalQualityStatus.SMOOTHED_STREAM ||
                signalQualityStatus == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
            ) {
                HrvInfoSectionCard(
                    icon = Icons.Default.WarningAmber,
                    title = stringResource(R.string.hrv_info_smoothed_warning_title),
                    description = stringResource(R.string.hrv_info_smoothed_warning_desc),
                    isWarning = true,
                    modifier = Modifier.testTag("hrv_info_smoothed_warning_card")
                )
            }

            if (prioritizeMorningCheckInfo) {
                HrvMorningCheckInfoSections()
            }

            HrvCoreInfoSections(
                dfaA1ThresholdT1 = dfaA1ThresholdT1,
                dfaA1ThresholdT2 = dfaA1ThresholdT2
            )

            if (!prioritizeMorningCheckInfo) {
                HrvMorningCheckInfoSections()
            }

            HrvInfoSectionCard(
                icon = Icons.Default.WarningAmber,
                title = stringResource(R.string.hrv_info_disclaimer_title),
                description = stringResource(R.string.hrv_info_disclaimer_desc),
                isWarning = true
            )

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = onDismissRequest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.close))
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HrvCoreInfoSections(
    dfaA1ThresholdT1: Float,
    dfaA1ThresholdT2: Float
) {
    HrvInfoSectionCard(
        icon = Icons.Default.Info,
        title = stringResource(R.string.hrv_info_trailing_lag_title),
        description = stringResource(R.string.hrv_info_trailing_lag_desc)
    )

    HrvInfoSectionCard(
        icon = Icons.Default.Favorite,
        title = stringResource(R.string.hrv_info_sensor_recommendation_title),
        description = stringResource(R.string.hrv_info_sensor_recommendation_desc)
    )

    HrvInfoSectionCard(
        icon = Icons.Default.Info,
        title = stringResource(R.string.hrv_info_zones_title),
        description = stringResource(R.string.hrv_info_zones_desc_fmt, dfaA1ThresholdT1, dfaA1ThresholdT2)
    )
}

@Composable
private fun HrvMorningCheckInfoSections() {
    HrvInfoSectionCard(
        icon = Icons.Default.Info,
        title = stringResource(R.string.hrv_info_morning_protocol_title),
        description = stringResource(R.string.hrv_info_morning_protocol_desc),
        modifier = Modifier.testTag("hrv_info_morning_protocol_card")
    )

    HrvInfoSectionCard(
        icon = Icons.Default.Bedtime,
        title = stringResource(R.string.hrv_info_wellness_title),
        description = stringResource(R.string.hrv_info_wellness_desc),
        modifier = Modifier.testTag("hrv_info_wellness_card")
    )
}

@Composable
private fun HrvInfoSectionCard(
    icon: ImageVector,
    title: String,
    description: String,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val cardColors = if (isWarning) {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    } else {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    val iconTint = if (isWarning) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = cardColors
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = if (isWarning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Preview(name = "Light Mode", showBackground = true)
@Composable
private fun HrvInfoBottomSheetLightPreview() {
    ATrainingTrackerTheme {
        HrvInfoBottomSheet(
            onDismissRequest = {},
            dfaA1ThresholdT1 = 0.75f,
            dfaA1ThresholdT2 = 0.50f
        )
    }
}

@Preview(name = "Dark Mode", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun HrvInfoBottomSheetDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        HrvInfoBottomSheet(
            onDismissRequest = {},
            signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
            dfaA1ThresholdT1 = 0.80f,
            dfaA1ThresholdT2 = 0.55f
        )
    }
}

@Preview(name = "AMOLED Mode", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun HrvInfoBottomSheetAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HrvInfoBottomSheet(
            onDismissRequest = {},
            dfaA1ThresholdT1 = 0.75f,
            dfaA1ThresholdT2 = 0.50f
        )
    }
}
