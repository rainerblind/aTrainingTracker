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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.InflateException
import org.xmlpull.v1.XmlPullParserException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconVariant
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LightPrimary
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.google.accompanist.drawablepainter.rememberDrawablePainter

private const val DRAWER_LOG_TAG = "AppNavigationDrawer"
private const val DRAWER_DIVIDER_ALPHA = 0.12f
private const val DRAWER_SELECTED_BG_ALPHA = 0.12f
private const val FALLBACK_STATUS_BAR_DP = 36
private const val HEADER_CONTENT_HEIGHT_DP = 76
private const val HEADER_ICON_SIZE_DP = 46
private const val ADAPTIVE_FOREGROUND_SCALE = 1.81f
private const val HEADER_TITLE_FONT_SP = 21
private const val GROUP_HEADER_FONT_SP = 14
private const val ITEM_TITLE_FONT_SP = 14
private const val ITEM_HEIGHT_DP = 40

/**
 * Declarative Jetpack Compose Navigation Drawer replacing the legacy `NavigationView`.
 *
 * Delivers compact item density (ATT-243), deterministic non-reflective UI layout (ATT-516),
 * and reactive tracking state updates.
 */
@Composable
fun AppNavigationDrawer(
    selectedItemId: Int,
    startTrackingTitleRes: Int,
    onItemSelected: (Int) -> Unit
) {
    val groups = remember(startTrackingTitleRes) {
        createDrawerGroups(startTrackingTitleRes)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            DrawerHeader()

            groups.forEachIndexed { index, group ->
                DrawerGroupView(
                    group = group,
                    selectedItemId = selectedItemId,
                    onItemSelected = onItemSelected
                )
                if (index < groups.size - 1) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = DRAWER_DIVIDER_ALPHA)
                    )
                }
            }
            Spacer(
                modifier = Modifier
                    .navigationBarsPadding()
                    .height(24.dp)
            )
        }
    }
}

/**
 * Top header displaying application branding, icon, and title over the landscape background image.
 */
@Composable
fun DrawerHeader() {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusBarHeight = if (topInset > 0.dp) topInset else FALLBACK_STATUS_BAR_DP.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_CONTENT_HEIGHT_DP.dp + statusBarHeight)
    ) {
        val context = LocalContext.current
        DrawerHeaderBackground(context = context)
        val proFeatureManager = remember(context) {
            ProFeatureManager.getInstance(context.applicationContext)
        }
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        DrawerHeaderBrandingRow(
            activeVariant = LauncherIconVariant.fromTier(effectiveTier),
            statusBarHeight = statusBarHeight
        )
    }
}

@Composable
private fun DrawerHeaderBackground(context: android.content.Context) {
    val headerDrawable = remember(context) {
        loadDrawerDrawableSafely(
            context = context,
            resId = R.drawable.menu_header_background,
            label = "menu_header_background"
        )
    }
    if (headerDrawable != null) {
        Image(
            painter = rememberDrawablePainter(drawable = headerDrawable),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillWidth,
            alignment = Alignment.BottomCenter
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    }
}

@Composable
private fun DrawerHeaderBrandingRow(
    activeVariant: LauncherIconVariant,
    statusBarHeight: androidx.compose.ui.unit.Dp
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = statusBarHeight, bottom = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier.size(HEADER_ICON_SIZE_DP.dp),
            contentAlignment = Alignment.Center
        ) {
            val iconRes = if (activeVariant == LauncherIconVariant.STANDARD) {
                R.drawable.logo_512
            } else {
                activeVariant.foregroundRes
            }
            val iconModifier = if (activeVariant == LauncherIconVariant.STANDARD) {
                Modifier.size(HEADER_ICON_SIZE_DP.dp)
            } else {
                Modifier
                    .size(HEADER_ICON_SIZE_DP.dp)
                    .graphicsLayer {
                        scaleX = ADAPTIVE_FOREGROUND_SCALE
                        scaleY = ADAPTIVE_FOREGROUND_SCALE
                    }
            }
            Image(
                painter = safePainterResource(
                    id = iconRes,
                    fallback = Icons.AutoMirrored.Filled.DirectionsRun
                ),
                contentDescription = null,
                modifier = iconModifier,
                contentScale = ContentScale.Fit
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(id = R.string.TrainingTracker),
            color = LightPrimary,
            fontSize = HEADER_TITLE_FONT_SP.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Section view rendering a category header and its child navigation rows.
 * Supports collapsible accordion sections for secondary categories (REQ-UI-397.3).
 */
@Composable
fun DrawerGroupView(
    group: DrawerGroup,
    selectedItemId: Int,
    onItemSelected: (Int) -> Unit
) {
    var isExpanded by remember(group.titleRes) {
        mutableStateOf(isDrawerGroupInitiallyExpanded(group, selectedItemId))
    }

    LaunchedEffect(selectedItemId) {
        if (group.collapsible && group.items.any { isDrawerItemSelected(it.id, selectedItemId) }) {
            isExpanded = true
        }
    }

    val headerColor = MaterialTheme.colorScheme.primary

    Column {
        if (group.collapsible) {
            DrawerCollapsibleGroupHeader(
                title = stringResource(id = group.titleRes),
                isExpanded = isExpanded,
                headerColor = headerColor,
                onToggle = { isExpanded = !isExpanded }
            )
        } else {
            Text(
                text = stringResource(id = group.titleRes),
                color = headerColor,
                fontSize = GROUP_HEADER_FONT_SP.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
            )
        }
        if (isExpanded) {
            group.items.forEach { item ->
                DrawerItemView(
                    item = item,
                    isSelected = isDrawerItemSelected(item.id, selectedItemId),
                    onClick = { onItemSelected(item.id) }
                )
            }
        }
    }
}

@Composable
private fun DrawerCollapsibleGroupHeader(
    title: String,
    isExpanded: Boolean,
    headerColor: Color,
    onToggle: () -> Unit
) {
    val stateDesc = stringResource(
        id = if (isExpanded) {
            R.string.accessibility_state_expanded
        } else {
            R.string.accessibility_state_collapsed
        }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = stateDesc
            }
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = headerColor,
            fontSize = GROUP_HEADER_FONT_SP.sp,
            fontWeight = FontWeight.SemiBold
        )
        Icon(
            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = headerColor,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Resolves the unselected navigation drawer item text and monochrome icon tint color for [colorScheme].
 *
 * Light mode uses the canonical navy dark blue (`#000080`, matching `values/color.xml` `color_on_surface`),
 * while Dark and AMOLED surfaces use [ColorScheme.onSurface] (`#E3E2E6` / `#FFFFFF`) for high contrast (ATT-11042).
 */
internal fun resolveDrawerUnselectedColor(colorScheme: ColorScheme): Color =
    if (TelemetryGraphColor.isDarkSurface(colorScheme)) {
        colorScheme.onSurface
    } else {
        TTColor.NavigationDrawerUnselectedLight
    }

/**
 * Single navigation item row configured for compact density (ATT-243: 40dp height).
 */
@Composable
fun DrawerItemView(
    item: DrawerItemConfig,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val selectedColor = MaterialTheme.colorScheme.primary
    val unselectedColor = resolveDrawerUnselectedColor(MaterialTheme.colorScheme)
    val contentColor = if (isSelected) selectedColor else unselectedColor
    val backgroundColor = if (isSelected) {
        selectedColor.copy(alpha = DRAWER_SELECTED_BG_ALPHA)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ITEM_HEIGHT_DP.dp)
            .clickable(onClick = onClick)
            .background(backgroundColor)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val drawable = remember(item.iconRes, context, configuration) {
            if (item.iconRes != 0) {
                loadDrawerDrawableSafely(
                    context = context,
                    resId = item.iconRes,
                    label = "drawer icon 0x${Integer.toHexString(item.iconRes)}"
                )
            } else {
                null
            }
        }
        if (drawable != null) {
            Image(
                painter = rememberDrawablePainter(drawable),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = if (item.tintIcon) ColorFilter.tint(contentColor) else null
            )
        } else {
            Spacer(modifier = Modifier.size(24.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = stringResource(id = item.titleRes),
            fontSize = ITEM_TITLE_FONT_SP.sp,
            color = contentColor,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun loadDrawerDrawableSafely(
    context: android.content.Context,
    resId: Int,
    label: String
): Drawable? = try {
    ContextCompat.getDrawable(context, resId)
} catch (e: Resources.NotFoundException) {
    Log.w(DRAWER_LOG_TAG, "Resource not found for $label, using fallback", e)
    null
} catch (e: InflateException) {
    Log.w(DRAWER_LOG_TAG, "InflateException loading $label, using fallback", e)
    null
} catch (e: XmlPullParserException) {
    Log.w(DRAWER_LOG_TAG, "XmlPullParserException loading $label, using fallback", e)
    null
} catch (e: IllegalArgumentException) {
    Log.w(DRAWER_LOG_TAG, "Invalid resource for $label, using fallback", e)
    null
} catch (e: OutOfMemoryError) {
    Log.w(DRAWER_LOG_TAG, "OOM loading $label, using fallback", e)
    null
}

@Preview(name = "Navigation Drawer - Light", showBackground = true)
@Preview(
    name = "Navigation Drawer - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AppNavigationDrawerPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        AppNavigationDrawer(
            selectedItemId = R.id.drawer_workouts,
            startTrackingTitleRes = R.string.tab_start,
            onItemSelected = {}
        )
    }
}
