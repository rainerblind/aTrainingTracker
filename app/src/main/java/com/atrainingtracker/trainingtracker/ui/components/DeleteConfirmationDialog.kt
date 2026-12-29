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

package com.atrainingtracker.trainingtracker.ui.components

import android.content.res.Configuration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * A unified dialog for confirming the deletion of any item (REQ-UI-2807).
 *
 * Uses [AppDialogActions.DestructiveConfirmButton] so every delete confirmation across Light,
 * Dark, and AMOLED themes presents the canonical high-contrast red destructive CTA.
 */
@Composable
fun DeleteConfirmationDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(R.string.delete),
    dismissText: String = stringResource(R.string.Cancel),
    confirmButtonModifier: Modifier = Modifier
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                modifier = confirmButtonModifier,
                text = confirmText
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = dismissText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Preview(showBackground = true, name = "Delete Dialog - Light")
@Composable
private fun PreviewDeleteConfirmationDialogLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        DeleteConfirmationDialog(
            title = "Delete Workout",
            message = "This action permanently removes the recorded workout.",
            onConfirm = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Delete Dialog - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewDeleteConfirmationDialogDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        DeleteConfirmationDialog(
            title = "Delete Workout",
            message = "This action permanently removes the recorded workout.",
            onConfirm = {},
            onDismiss = {}
        )
    }
}

