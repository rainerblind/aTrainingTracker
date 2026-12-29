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

package com.atrainingtracker.trainingtracker.ui.components.strava

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

@Composable
fun PoweredByStrava(
    modifier: Modifier = Modifier,
    useWhite: Boolean = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD,
    height: Dp = 42.dp
) {
    val resId = if (useWhite) {
        R.drawable.api_logo_pwrdby_strava_horiz_white
    } else {
        R.drawable.api_logo_pwrdby_strava_horiz_orange
    }

    // Use a Box with mandatory height to force scaling of the content
    Box(
        modifier = modifier.height(height),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = safePainterResource(id = resId),
            contentDescription = stringResource(R.string.strava_powered_by),
            contentScale = ContentScale.FillHeight,
            modifier = Modifier
                .fillMaxHeight()
                .wrapContentWidth()
        )
    }
}

@Preview(showBackground = true, name = "Large Logo - Light")
@Composable
private fun PreviewPoweredByStravaLarge() {
    ATrainingTrackerTheme(setWindowColors = false) {
        PoweredByStrava(height = 42.dp)
    }
}

@Preview(showBackground = true, name = "Compact Logo - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewPoweredByStravaCompact() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        PoweredByStrava(height = 16.dp)
    }
}

