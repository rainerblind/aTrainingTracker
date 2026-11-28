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

package com.atrainingtracker.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Verifies [GoldenScreenshotOutput] defaults to `app/build/outputs/test-screenshots/` and writes
 * to tracked `docs/engineering/walkthroughs/img/` only when `-DupdateGoldenScreenshots=true` (`ATT-9847`).
 */
class GoldenScreenshotOutputTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveOutputFile_defaultsOutsideTrackedWalkthroughDir() {
        val fakeRoot = tempFolder.newFolder("repo")
        val trackedRel = "docs/engineering/walkthroughs/img/ATT-8846_morning_hrv_force_full.png"
        val prev = System.getProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP)
        try {
            System.clearProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP)
            assertFalse(GoldenScreenshotOutput.isGoldenUpdateEnabled())

            val outFile = GoldenScreenshotOutput.resolveOutputFile(
                trackedRelativePath = trackedRel,
                repoRoot = fakeRoot
            )
            val expected = File(
                fakeRoot,
                "${GoldenScreenshotOutput.DEFAULT_OUTPUT_DIR}/ATT-8846_morning_hrv_force_full.png"
            )
            assertEquals(expected.canonicalPath, outFile.canonicalPath)
            assertFalse(outFile.path.contains("docs/engineering/walkthroughs/img"))
        } finally {
            restoreProp(prev)
        }
    }

    @Test
    fun resolveOutputFile_usesTrackedWalkthroughDirOnlyWhenOptedIn() {
        val fakeRoot = tempFolder.newFolder("repo_opt_in")
        val trackedRel = "docs/engineering/walkthroughs/img/ATT-9177_morning_hrv_optical_ppi.png"
        val prev = System.getProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP)
        try {
            System.setProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP, "true")
            assertTrue(GoldenScreenshotOutput.isGoldenUpdateEnabled())

            val outFile = GoldenScreenshotOutput.resolveOutputFile(
                trackedRelativePath = trackedRel,
                repoRoot = fakeRoot
            )
            assertEquals(File(fakeRoot, trackedRel).canonicalPath, outFile.canonicalPath)
        } finally {
            restoreProp(prev)
        }
    }

    private fun restoreProp(previous: String?) {
        if (previous == null) {
            System.clearProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP)
        } else {
            System.setProperty(GoldenScreenshotOutput.UPDATE_GOLDEN_SCREENSHOTS_PROP, previous)
        }
    }
}
