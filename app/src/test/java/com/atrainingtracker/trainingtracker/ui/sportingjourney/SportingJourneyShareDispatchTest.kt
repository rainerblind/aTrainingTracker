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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Robolectric verification suite for FileProvider PNG export, stale cache hygiene,
 * `ClipData` / `FLAG_GRANT_READ_URI_PERMISSION`, and graceful text fallback
 * (`REQ-SPT-004`, `REQ-SPT-006`, `TST-SPT-007`, `ATT-9842`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SportingJourneyShareDispatchTest {

    private fun sampleData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.Year(2026),
        sportFilter = SportingSportFilter.CYCLING,
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 4_210.5,
            equatorPercentage = 10.5,
            totalWorkouts = 112,
            totalActiveHours = 165.0,
            nonstopDays = 6.9,
            totalElevationM = 54_200,
            everestMultiplier = 6.1,
            favoriteRoutesCount = 7
        )
    )

    @Suppress("DEPRECATION")
    private fun extractParcelableIntent(chooser: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            chooser.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    @Suppress("DEPRECATION")
    private fun extractStreamUri(sendIntent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sendIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            sendIntent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Tst("TST-SPT-007")
    @Test
    fun testWritePassportPngToCache_cleansStaleFilesAndWritesDecodablePng() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val sharedDir = File(context.cacheDir, SportingJourneyShareHelper.SHARED_JOURNEY_DIR).apply { mkdirs() }
        val staleFileA = File(sharedDir, "stale_old_card.png").apply { writeText("old") }
        val staleFileB = File(sharedDir, "orphan_temp.png").apply { writeText("orphan") }
        assertTrue(staleFileA.exists())
        assertTrue(staleFileB.exists())

        val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = sampleData(),
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        val written = SportingJourneyShareHelper.writePassportPngToCache(context, bitmap)

        assertTrue("Written PNG must exist", written.exists())
        assertTrue("Written PNG must be non-empty", written.length() > 1024L)
        assertEquals(SportingJourneyShareHelper.PASSPORT_PNG_FILENAME, written.name)
        assertFalse("Stale file A must be cleaned up", staleFileA.exists())
        assertFalse("Stale file B must be cleaned up", staleFileB.exists())

        val decoded = BitmapFactory.decodeFile(written.absolutePath)
        assertNotNull("Written file must decode cleanly as PNG bitmap", decoded)
        assertEquals(SportingJourneyCardRenderer.CARD_WIDTH, decoded!!.width)
        assertEquals(SportingJourneyCardRenderer.CARD_HEIGHT, decoded.height)
    }

    @Tst("TST-SPT-007")
    @Test
    fun testSharePassportImage_dispatchesFileProviderUriWithReadGrantAndClipData() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.PIONEER,
            theme = PassportCardTheme.CLEAN_LIGHT,
            isImperial = false,
            locale = Locale.US
        )
        var capturedChooser: Intent? = null

        val result = SportingJourneyShareHelper.sharePassportImage(
            context = context,
            bitmap = bitmap,
            data = data,
            tier = SupporterTier.PIONEER,
            ioDispatcher = Dispatchers.Unconfined,
            intentDispatcher = { _, intent -> capturedChooser = intent }
        )

        assertEquals(ShareDispatchResult.IMAGE_SHARED, result)
        val chooser = requireNotNull(capturedChooser) { "Chooser intent must be dispatched" }
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(
            "Chooser must carry FLAG_GRANT_READ_URI_PERMISSION",
            (chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )

        val target = requireNotNull(extractParcelableIntent(chooser)) { "Target ACTION_SEND intent must be present" }
        assertEquals(Intent.ACTION_SEND, target.action)
        assertEquals("image/png", target.type)
        assertTrue(
            "Send intent must carry FLAG_GRANT_READ_URI_PERMISSION",
            (target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )

        val streamUri = requireNotNull(extractStreamUri(target)) { "EXTRA_STREAM FileProvider URI must be attached" }
        assertEquals("content", streamUri.scheme)
        assertTrue(
            "URI authority must match FileProvider (${context.packageName}.fileprovider), was ${streamUri.authority}",
            streamUri.authority == "${context.packageName}.fileprovider"
        )
        assertTrue(
            "URI path must reference shared_journey/athlete_passport.png, was ${streamUri.path}",
            streamUri.path?.contains("shared_journey/${SportingJourneyShareHelper.PASSPORT_PNG_FILENAME}") == true
        )
        val clip = requireNotNull(target.clipData) { "ClipData must be set for Android 10+ share preview thumbnails" }
        assertEquals(streamUri, clip.getItemAt(0).uri)
        assertFalse("Caption EXTRA_TEXT must not be blank", target.getStringExtra(Intent.EXTRA_TEXT).isNullOrBlank())
    }

    @Tst("TST-SPT-007")
    @Test
    fun testSharePassportImage_ioFailureFallsBackGracefullyToPlainText() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.SILVER,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        var capturedChooser: Intent? = null

        val result = SportingJourneyShareHelper.sharePassportImage(
            context = context,
            bitmap = bitmap,
            data = data,
            tier = SupporterTier.SILVER,
            ioDispatcher = Dispatchers.Unconfined,
            pngWriter = { _, _ -> throw IOException("Simulated disk full") },
            intentDispatcher = { _, intent -> capturedChooser = intent }
        )

        assertEquals(ShareDispatchResult.TEXT_FALLBACK, result)
        val chooser = requireNotNull(capturedChooser) { "Fallback chooser must be dispatched" }
        val target = requireNotNull(extractParcelableIntent(chooser)) { "Fallback send intent must be present" }
        assertEquals(Intent.ACTION_SEND, target.action)
        assertEquals("text/plain", target.type)
        val text = target.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("Fallback text must include formatted passport stats, was: $text", text.contains("2026"))
    }

    @Tst("TST-SPT-007")
    @Test
    fun testSharePassportImage_cancellationExceptionRethrowsWithoutTextFallback() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val bitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        var dispatchedIntent: Intent? = null

        try {
            SportingJourneyShareHelper.sharePassportImage(
                context = context,
                bitmap = bitmap,
                data = data,
                tier = SupporterTier.GOLD,
                ioDispatcher = Dispatchers.Unconfined,
                pngWriter = { _, _ -> throw CancellationException("Sheet dismissed mid-export") },
                intentDispatcher = { _, intent -> dispatchedIntent = intent }
            )
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // Expected structured concurrency cancellation propagation
        }

        assertNull("Cancellation must not trigger spurious text/plain fallback intent", dispatchedIntent)
    }

    @Tst("TST-SPT-014.2")
    @Test
    fun testWritePassportPngToCache_atomicFailurePreservesExistingAndCleansTemp_tstSpt014_2() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val data = sampleData()
        val validBitmap = SportingJourneyCardRenderer.renderBitmapSync(
            context = context,
            data = data,
            tier = SupporterTier.GOLD,
            theme = PassportCardTheme.DARK_OBSIDIAN,
            isImperial = false,
            locale = Locale.US
        )
        val initialFile = SportingJourneyShareHelper.writePassportPngToCache(context, validBitmap)
        val initialBytes = initialFile.readBytes()
        assertTrue("Initial PNG must be non-empty", initialBytes.size > 1024)

        // 1. Failing compress() must throw IOException, leave ZERO .tmp files, and keep prior valid PNG intact
        val failingBitmap = mockk<Bitmap>()
        every { failingBitmap.isRecycled } returns false
        every { failingBitmap.compress(Bitmap.CompressFormat.PNG, 100, any()) } returns false

        try {
            SportingJourneyShareHelper.writePassportPngToCache(context, failingBitmap)
            fail("Expected IOException when Bitmap.compress returns false")
        } catch (_: IOException) {
            // Expected
        }
        val sharedDir = File(context.cacheDir, SportingJourneyShareHelper.SHARED_JOURNEY_DIR)
        val leftoverTemps = sharedDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue("No temporary .tmp files may remain after failed export, found: $leftoverTemps", leftoverTemps.isEmpty())
        assertArrayEquals(
            "Existing valid athlete_passport.png must remain intact after failed atomic write",
            initialBytes,
            initialFile.readBytes()
        )

        // 2. Recycled bitmap must fail fast before creating or corrupting cache files
        validBitmap.recycle()
        try {
            SportingJourneyShareHelper.writePassportPngToCache(context, validBitmap)
            fail("Expected IOException for recycled bitmap")
        } catch (_: IOException) {
            // Expected
        }
        assertArrayEquals(initialBytes, initialFile.readBytes())

        // 3. Forwarded isImperial & locale propagate consistently to BOTH image caption AND text fallback
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(context, "de", fontScale = 1.0f)
        val freshBitmap = Bitmap.createBitmap(64, 80, Bitmap.Config.ARGB_8888)
        var imageChooser: Intent? = null
        val imageResult = SportingJourneyShareHelper.sharePassportImage(
            context = deContext,
            bitmap = freshBitmap,
            data = data,
            tier = SupporterTier.GOLD,
            isImperial = true,
            locale = Locale.GERMANY,
            ioDispatcher = Dispatchers.Unconfined,
            pngWriter = { _, bmp -> SportingJourneyShareHelper.writePassportPngToCache(context, bmp) },
            uriResolver = { _, file ->
                Uri.parse("content://${context.packageName}.fileprovider/shared_journey/${file.name}")
            },
            intentDispatcher = { _, intent -> imageChooser = intent }
        )
        assertEquals(ShareDispatchResult.IMAGE_SHARED, imageResult)
        val imageCaption = extractParcelableIntent(requireNotNull(imageChooser))
            ?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("Image caption must use forwarded Imperial miles & German decimal comma: $imageCaption", imageCaption.contains("2.616,3 mi"))
        assertTrue("Image caption must localize Gold tier in German: $imageCaption", imageCaption.contains("GOLD-SPONSOR"))

        var fallbackChooser: Intent? = null
        val fallbackResult = SportingJourneyShareHelper.sharePassportImage(
            context = deContext,
            bitmap = freshBitmap,
            data = data,
            tier = SupporterTier.GOLD,
            isImperial = true,
            locale = Locale.GERMANY,
            ioDispatcher = Dispatchers.Unconfined,
            pngWriter = { _, _ -> throw IOException("Disk full") },
            intentDispatcher = { _, intent -> fallbackChooser = intent }
        )
        assertEquals(ShareDispatchResult.TEXT_FALLBACK, fallbackResult)
        val fallbackText = extractParcelableIntent(requireNotNull(fallbackChooser))
            ?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("Fallback text must preserve forwarded Imperial units & German locale: $fallbackText", fallbackText.contains("2.616,3 mi"))
        assertTrue("Fallback text must localize Gold tier in German: $fallbackText", fallbackText.contains("GOLD-SPONSOR"))
        freshBitmap.recycle()
    }
}
