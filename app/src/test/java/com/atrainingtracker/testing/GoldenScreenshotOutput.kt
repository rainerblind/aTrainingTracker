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

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * Resolves screenshot output locations for unit/Compose UI tests (`ATT-9847`).
 *
 * By default, screenshots are written into untracked `app/build/outputs/test-screenshots/` so
 * running tests never mutates git-tracked walkthrough or evidence PNGs in place. Tracked golden
 * paths are written only when `-DupdateGoldenScreenshots=true` is explicitly enabled.
 */
object GoldenScreenshotOutput {

    const val UPDATE_GOLDEN_SCREENSHOTS_PROP = "updateGoldenScreenshots"
    const val DEFAULT_OUTPUT_DIR = "app/build/outputs/test-screenshots"
    private const val PNG_QUALITY = 100

    /**
     * Returns true when explicit golden-screenshot regeneration is enabled via system property.
     */
    fun isGoldenUpdateEnabled(): Boolean =
        java.lang.Boolean.getBoolean(UPDATE_GOLDEN_SCREENSHOTS_PROP)

    /**
     * Locates the repository root whether Gradle runs tests from `app/` or the repo root.
     */
    fun findRepoRoot(): File =
        if (File("..", "docs/engineering").exists()) File("..") else File(".")

    /**
     * Resolves [trackedRelativePath] to `app/build/outputs/test-screenshots/<name>` by default,
     * or to the tracked path under [repoRoot] when [updateGolden] is true.
     */
    fun resolveOutputFile(
        trackedRelativePath: String,
        repoRoot: File = findRepoRoot(),
        updateGolden: Boolean = isGoldenUpdateEnabled()
    ): File = if (updateGolden) {
        File(repoRoot, trackedRelativePath)
    } else {
        File(repoRoot, "$DEFAULT_OUTPUT_DIR/${File(trackedRelativePath).name}")
    }

    /**
     * Compresses [bitmap] as PNG to the file resolved for [trackedRelativePath], creating parent
     * directories as needed.
     */
    fun saveBitmapPng(
        bitmap: Bitmap,
        trackedRelativePath: String,
        repoRoot: File = findRepoRoot(),
        updateGolden: Boolean = isGoldenUpdateEnabled()
    ): File {
        val outFile = resolveOutputFile(
            trackedRelativePath = trackedRelativePath,
            repoRoot = repoRoot,
            updateGolden = updateGolden
        )
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
        }
        return outFile
    }
}
