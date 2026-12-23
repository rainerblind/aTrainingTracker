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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

/**
 * Educational bottom sheet explaining Training Load & Form (Fitness 42d, Fatigue 7d, Form),
 * Workload Ratio (ACWR = 7d / 28d) with its 4 semantic zones, Building Base (`28d < 20`),
 * and 7d Ramp Rate (`REQ-UI-2814.3`, modeled on [PowerHrDynamicsInfoDialog]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PmcAcwrInfoDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppModalBottomSheet(
        title = stringResource(R.string.pmc_info_dialog_title),
        icon = Icons.Default.Timeline,
        onDismissRequest = onDismissRequest,
        modifier = modifier.testTag("pmc_acwr_info_dialog"),
        actions = {
            Button(
                onClick = onDismissRequest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pmc_info_close_button")
            ) {
                Text(text = stringResource(R.string.close))
            }
        }
    ) {
        PmcAcwrInfoSheetBody()
    }
}

@Composable
internal fun PmcAcwrInfoSheetBody(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .testTag("pmc_acwr_info_body"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PmcInfoBulletsCard(
            icon = Icons.Default.Timeline,
            title = stringResource(R.string.pmc_info_core_title),
            items = listOf(
                TTColor.PmcCtlBlue to stringResource(R.string.pmc_info_fitness_desc),
                TTColor.PmcAtlMagenta to stringResource(R.string.pmc_info_fatigue_desc),
                TTColor.PmcTsbAmber to stringResource(R.string.pmc_info_form_desc)
            )
        )

        PmcInfoBulletsCard(
            icon = Icons.Default.Speed,
            title = stringResource(R.string.pmc_info_acwr_title),
            intro = stringResource(R.string.pmc_info_acwr_desc),
            items = listOf(
                TTColor.PmcOptimalBlue to stringResource(R.string.pmc_info_acwr_zone_under_desc),
                TTColor.PmcFreshGreen to stringResource(R.string.pmc_info_acwr_zone_sweet_desc),
                TTColor.PmcCautionOrange to stringResource(R.string.pmc_info_acwr_zone_caution_desc),
                MaterialTheme.colorScheme.error to stringResource(R.string.pmc_info_acwr_zone_danger_desc)
            )
        )

        PmcInfoNoteCard(
            icon = Icons.Default.Info,
            title = stringResource(R.string.pmc_info_building_base_title),
            body = stringResource(R.string.pmc_info_building_base_desc)
        )

        PmcInfoNoteCard(
            icon = Icons.AutoMirrored.Filled.TrendingUp,
            title = stringResource(R.string.pmc_info_ramp_title),
            body = stringResource(R.string.pmc_info_ramp_desc)
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun PmcInfoBulletsCard(
    icon: ImageVector,
    title: String,
    items: List<Pair<Color, String>>,
    intro: String? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (!intro.isNullOrEmpty()) {
                Text(
                    text = intro,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items.forEach { (dotColor, description) ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .size(8.dp)
                            .background(color = dotColor, shape = CircleShape)
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PmcInfoNoteCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(18.dp)
                    .padding(top = 2.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "PMC/ACWR Info Sheet Body - Light")
@Composable
private fun PmcAcwrInfoSheetBodyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PmcAcwrInfoSheetBody(modifier = Modifier.padding(12.dp))
    }
}

@Preview(showBackground = true, name = "PMC/ACWR Info Sheet Body - Dark AMOLED")
@Composable
private fun PmcAcwrInfoSheetBodyDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PmcAcwrInfoSheetBody(modifier = Modifier.padding(12.dp))
    }
}
