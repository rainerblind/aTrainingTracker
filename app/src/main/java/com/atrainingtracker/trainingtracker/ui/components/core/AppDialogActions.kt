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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R

/**
 * Standardized action bar layouts for modal bottom sheets and dialogs.
 *
 * Enforces uniform button placement, spacing, and semantic labeling per REQ-UI-150 and REQ-UI-2807:
 * - [SaveCancel]: For data-persisting dialogs. Cancel on left, primary "Save" ("Speichern") on right.
 * - [Confirm]: For informational or acknowledge sheets. Right-aligned primary "OK".
 * - [CancelOnly]: For selection sheets. Full-width text "Cancel" ("Abbrechen").
 * - [DestructiveConfirmButton]: Canonical borderless red destructive confirmation [TextButton] (`error`).
 */
object AppDialogActions {

    /**
     * Standard action layout for data-storing sheets:
     * - Left: Secondary text button (Cancel / "Abbrechen")
     * - Right: Primary filled button (Save / "Speichern")
     */
    @Composable
    fun SaveCancel(
        onSave: () -> Unit,
        onCancel: () -> Unit,
        modifier: Modifier = Modifier,
        saveText: String = stringResource(R.string.save),
        cancelText: String = stringResource(R.string.Cancel),
        saveEnabled: Boolean = true
    ) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = cancelText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onSave,
                enabled = saveEnabled,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = saveText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    /**
     * Standard action layout for informational or acknowledgement sheets:
     * - Right-aligned primary filled button (OK / "OK")
     */
    @Composable
    fun Confirm(
        onConfirm: () -> Unit,
        modifier: Modifier = Modifier,
        confirmText: String = stringResource(android.R.string.ok),
        fillMaxWidth: Boolean = false
    ) {
        if (fillMaxWidth) {
            Button(
                onClick = onConfirm,
                modifier = modifier.fillMaxWidth()
            ) {
                Text(
                    text = confirmText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = onConfirm) {
                    Text(
                        text = confirmText,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    /**
     * Standard action layout for selection sheets:
     * - Full-width text button (Cancel / "Abbrechen")
     */
    @Composable
    fun CancelOnly(
        onCancel: () -> Unit,
        modifier: Modifier = Modifier,
        cancelText: String = stringResource(R.string.Cancel)
    ) {
        TextButton(
            onClick = onCancel,
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = cancelText,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    /**
     * Canonical destructive confirmation button for all delete, purge, disconnect, and irreversible
     * confirmation dialogs across the application (REQ-UI-2807, docs/design_guidelines.md §5.3).
     *
     * Renders a borderless Material 3 [TextButton] with [MaterialTheme.colorScheme.error] text so
     * Light, Dark, and AMOLED themes clearly indicate a destructive CTA without drawing excessive
     * visual prominence via a solid red fill, while retaining standard Material 3 muted disabled
     * content styling when [enabled] is `false`.
     */
    @Composable
    fun DestructiveConfirmButton(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        text: String = stringResource(R.string.delete),
        enabled: Boolean = true,
        maxLines: Int = 1
    ) {
        TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            )
        ) {
            Text(
                text = text,
                maxLines = maxLines,
                softWrap = maxLines > 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
