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

package com.atrainingtracker.trainingtracker.ui.components.core

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R

/**
 * Reusable Material 3 modal bottom sheet container with standardized edge-to-edge system insets.
 *
 * Provides a consistent presentation across dialogs, drawer settings, and configuration sheets:
 * 1. Automatically applies [navigationBarsPadding] and [imePadding] so content and bottom controls
 *    safely avoid navigation bars and software keyboards across all Android devices.
 * 2. Standard [MinimumDragHandle] with minimal vertical footprint.
 * 3. Header row featuring an optional leading icon, localized title, and close dismiss button.
 * 4. Content body with optional scrolling support.
 * 5. Optional bottom action bar slot separated by a subtle divider.
 * 6. Rule 73 Stacked Button Ergonomics: The [actions] slot is a horizontal [RowScope]. Never pack
 *    3 or more buttons or multi-word German labels (> 15 chars) horizontally inside [actions].
 *    Instead, place primary and secondary CTAs as vertically stacked full-width buttons ([Button],
 *    [FilledTonalButton], [OutlinedButton] with `Modifier.fillMaxWidth()`) at the bottom of the
 *    [content] body, leaving only a single full-width dismiss [TextButton] in [actions] (modeled
 *    after `FirstJubileeCelebrationDialog`).
 *
 * @param title Localized title text for the sheet.
 * @param onDismissRequest Callback invoked when the sheet is dismissed.
 * @param modifier Optional modifier applied to the root container.
 * @param sheetState Bottom sheet state controller.
 * @param icon Optional leading icon (vector) displayed before the title.
 * @param iconPainter Optional leading icon (painter/drawable) displayed before the title.
 * @param iconTint Tint applied to the leading icon (defaults to primary; use [Color.Unspecified] for sport logos).
 * @param scrollable Whether the content body should automatically provide vertical scrolling.
 * @param headerActions Optional composable slot for actions in the header row.
 * @param actions Optional composable slot for bottom action buttons (horizontal [RowScope]).
 *        Per Rule 73, whenever a dialog has >= 3 buttons or long localized labels, stack CTAs
 *        vertically in [content] and place only a single dismiss action in [actions].
 * @param showCloseButton Whether to render a top-right close button (defaults to `actions == null`).
 * @param content Composable slot containing the main content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalBottomSheet(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    scrollable: Boolean = true,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    showCloseButton: Boolean = (actions == null),
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = BottomSheetDesign.SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = BottomSheetDesign.SheetTonalElevation,
        dragHandle = { MinimumDragHandle() },
        modifier = modifier
    ) {
        AppBottomSheetBody(
            title = title,
            onDismissRequest = onDismissRequest,
            icon = icon,
            iconPainter = iconPainter,
            iconTint = iconTint,
            scrollable = scrollable,
            headerActions = headerActions,
            actions = actions,
            showCloseButton = showCloseButton,
            content = content
        )
    }
}

/**
 * Standalone bottom sheet content container with Material 3 [Surface], drag handle, header, body, and actions.
 * Used directly inside native Compose ModalBottomSheet containers to render a single bottom sheet window.
 *
 * @param title Localized title text for the sheet.
 * @param onDismissRequest Callback invoked when the sheet is dismissed.
 * @param modifier Optional modifier applied to the root container.
 * @param icon Optional leading icon (vector) displayed before the title.
 * @param iconPainter Optional leading icon (painter/drawable) displayed before the title.
 * @param iconTint Tint applied to the leading icon (defaults to primary; use [Color.Unspecified] for sport logos).
 * @param scrollable Whether the content body should automatically provide vertical scrolling.
 * @param headerActions Optional composable slot for actions in the header row.
 * @param actions Optional composable slot for bottom action buttons.
 * @param showCloseButton Whether to render a top-right close button (defaults to `actions == null`).
 * @param content Composable slot containing the main content.
 */
@Composable
fun AppBottomSheetContent(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    scrollable: Boolean = true,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    showCloseButton: Boolean = (actions == null),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BottomSheetDesign.SheetShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = BottomSheetDesign.SheetTonalElevation,
        border = BorderStroke(
            BottomSheetDesign.BorderWidth,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = SHEET_CONTENT_BORDER_ALPHA)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            MinimumDragHandle(
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            AppBottomSheetBody(
                title = title,
                onDismissRequest = onDismissRequest,
                icon = icon,
                iconPainter = iconPainter,
                iconTint = iconTint,
                scrollable = scrollable,
                headerActions = headerActions,
                actions = actions,
                showCloseButton = showCloseButton,
                content = content
            )
        }
    }
}

private const val SHEET_CONTENT_BORDER_ALPHA = 0.6f

@Composable
private fun AppBottomSheetBody(
    title: String,
    onDismissRequest: () -> Unit,
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    scrollable: Boolean = true,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    showCloseButton: Boolean = (actions == null),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        AppBottomSheetHeaderRow(
            title = title,
            icon = icon,
            iconPainter = iconPainter,
            iconTint = iconTint,
            headerActions = headerActions,
            showCloseButton = showCloseButton,
            onDismissRequest = onDismissRequest
        )

        HorizontalDivider()

        AppBottomSheetContentSlot(
            scrollable = scrollable,
            hasActions = actions != null,
            content = content,
            modifier = Modifier.weight(1f, fill = false)
        )

        if (actions != null) {
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions()
            }
        }
    }
}

@Composable
private fun AppBottomSheetHeaderRow(
    title: String,
    icon: ImageVector?,
    iconPainter: Painter?,
    iconTint: Color,
    headerActions: (@Composable RowScope.() -> Unit)?,
    showCloseButton: Boolean,
    onDismissRequest: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = iconTint
                )
                Spacer(modifier = Modifier.width(12.dp))
            } else if (iconPainter != null) {
                Icon(
                    painter = iconPainter,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = iconTint
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (headerActions != null) {
                headerActions()
            }
            if (showCloseButton) {
                IconButton(onClick = onDismissRequest) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppBottomSheetContentSlot(
    scrollable: Boolean,
    hasActions: Boolean,
    content: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    if (scrollable) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
            Spacer(modifier = Modifier.height(16.dp))
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (hasActions) modifier else Modifier)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
        }
    }
}

