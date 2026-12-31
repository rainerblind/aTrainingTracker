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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.database.Cursor
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryRowDto
import com.atrainingtracker.trainingtracker.repositories.WorkoutDataMapper

/**
 * Test-only cursor convenience adapters keeping legacy `WorkoutDataMapper*Test` suites decoupled
 * from the production mapper after `WorkoutDataMapper` eliminated all raw `Cursor` coupling
 * (`REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
internal fun WorkoutDataMapper.readCursorSnapshot(cursor: Cursor): WorkoutDataMapper.RawCursorSnapshot =
    readRowSnapshot(WorkoutSummaryRowDto.fromCursor(cursor))

internal fun WorkoutDataMapper.fromCursor(cursor: Cursor): WorkoutData =
    fromRow(WorkoutSummaryRowDto.fromCursor(cursor))

internal fun WorkoutDataMapper.fromCursor(
    cursor: Cursor,
    batch: WorkoutDataMapper.BatchMetadata,
    reconcile: Boolean = false
): WorkoutData = fromRow(WorkoutSummaryRowDto.fromCursor(cursor), batch, reconcile)
