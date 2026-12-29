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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollbar
import com.atrainingtracker.trainingtracker.ui.components.core.calculateAccumulatedProgress
import com.atrainingtracker.trainingtracker.ui.components.core.calculateScrollProgress
import com.atrainingtracker.trainingtracker.ui.components.core.calculateTargetIndexFromProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests verifying [FastScrollbar] scroll calculations and index targeting (ATT-861, REQ-UI-139, TST-UI-092).
 */
class FastScrollbarTest {

    @Test
    @Tst("TST-UI-093")
    fun calculateScrollProgress_zeroOrInvalidItems_returnsZero() {
        assertEquals(0f, calculateScrollProgress(firstVisibleIndex = 0, firstVisibleOffset = 0, itemSize = 100, totalItems = 0), 0.001f)
        assertEquals(0f, calculateScrollProgress(firstVisibleIndex = 0, firstVisibleOffset = 0, itemSize = 0, totalItems = 10), 0.001f)
        assertEquals(0f, calculateScrollProgress(firstVisibleIndex = -1, firstVisibleOffset = 0, itemSize = -10, totalItems = -5), 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateScrollProgress_atStartOfList_returnsZero() {
        val progress = calculateScrollProgress(
            firstVisibleIndex = 0,
            firstVisibleOffset = 0,
            itemSize = 200,
            totalItems = 20
        )
        assertEquals(0f, progress, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateScrollProgress_midwayThroughList_calculatesAccurateFraction() {
        val progress = calculateScrollProgress(
            firstVisibleIndex = 5,
            firstVisibleOffset = 0,
            itemSize = 200,
            totalItems = 10
        )
        assertEquals(0.5f, progress, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateScrollProgress_partialItemOffset_addsFractionalProgress() {
        val progress = calculateScrollProgress(
            firstVisibleIndex = 2,
            firstVisibleOffset = 100,
            itemSize = 200,
            totalItems = 10
        )
        assertEquals(0.25f, progress, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateScrollProgress_exceedingBounds_isCoercedBetweenZeroAndOne() {
        val negativeProgress = calculateScrollProgress(
            firstVisibleIndex = -5,
            firstVisibleOffset = -100,
            itemSize = 100,
            totalItems = 10
        )
        assertEquals(0f, negativeProgress, 0.001f)

        val overflowProgress = calculateScrollProgress(
            firstVisibleIndex = 15,
            firstVisibleOffset = 50,
            itemSize = 100,
            totalItems = 10
        )
        assertEquals(1f, overflowProgress, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateAccumulatedProgress_continuousSmallDeltas_accumulatesWithoutTruncation() {
        var progress = 0.0f
        val trackLengthPx = 2000.0f
        val frameDeltaPx = 5.0f

        for (i in 1..60) {
            progress = calculateAccumulatedProgress(progress, frameDeltaPx, trackLengthPx)
        }

        assertEquals(0.15f, progress, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateAccumulatedProgress_boundsClamping_clampsBetweenZeroAndOne() {
        val clampedBottom = calculateAccumulatedProgress(currentProgress = 0.9f, dragDeltaY = 500f, trackLengthPx = 1000f)
        assertEquals(1.0f, clampedBottom, 0.001f)

        val clampedTop = calculateAccumulatedProgress(currentProgress = 0.1f, dragDeltaY = -500f, trackLengthPx = 1000f)
        assertEquals(0.0f, clampedTop, 0.001f)

        val invalidTrack = calculateAccumulatedProgress(currentProgress = 0.5f, dragDeltaY = 50f, trackLengthPx = 0f)
        assertEquals(0.5f, invalidTrack, 0.001f)
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateTargetIndexFromProgress_mapsCleanlyAcrossEntireList() {
        val totalItems = 20

        assertEquals(0, calculateTargetIndexFromProgress(progress = 0.0f, totalItems = totalItems))
        assertEquals(19, calculateTargetIndexFromProgress(progress = 1.0f, totalItems = totalItems))
        assertEquals(10, calculateTargetIndexFromProgress(progress = 0.5f, totalItems = totalItems))
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateTargetIndexFromProgress_dragDownAndUp_updatesTargetIndex() {
        val downProgress = calculateAccumulatedProgress(currentProgress = 0.2f, dragDeltaY = 300f, trackLengthPx = 1000f)
        assertEquals(5, calculateTargetIndexFromProgress(progress = downProgress, totalItems = 10))

        val upProgress = calculateAccumulatedProgress(currentProgress = 0.8f, dragDeltaY = -400f, trackLengthPx = 1000f)
        assertEquals(4, calculateTargetIndexFromProgress(progress = upProgress, totalItems = 10))
    }

    @Test
    @Tst("TST-UI-093")
    fun calculateTargetIndexFromProgress_edgeCases_handlesZeroAndOneItem() {
        assertEquals(0, calculateTargetIndexFromProgress(progress = 0.5f, totalItems = 0))
        assertEquals(0, calculateTargetIndexFromProgress(progress = 0.5f, totalItems = 1))
        assertEquals(0, calculateTargetIndexFromProgress(progress = -1.0f, totalItems = 10))
        assertEquals(9, calculateTargetIndexFromProgress(progress = 2.0f, totalItems = 10))
    }
}
