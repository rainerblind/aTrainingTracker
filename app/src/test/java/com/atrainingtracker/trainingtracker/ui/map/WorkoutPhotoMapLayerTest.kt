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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral unit tests for Full-Screen Workout map photo coordinate resolution, in-workout GPS
 * timestamp interpolation, co-located Haversine grouping, framed thumbnail bitmap rendering,
 * missing-file fallback, and bounded LRU cache eviction (`REQ-MAP-079`, `TST-MAP-079`).
 */
// Linked test specs: TST-MAP-079, TST-MAP-079.1, TST-MAP-079.2, TST-MAP-079.3
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutPhotoMapLayerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        WorkoutPhotoMarkerIconCache.clear()
    }

    @After
    fun tearDown() {
        WorkoutPhotoMarkerIconCache.clear()
    }

    private fun sampleTimestampedTrack(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.1000, 11.5000), timeSec = 0L),
        PathPoint(distance = 1_000.0, latLng = LatLng(48.1100, 11.5100), timeSec = 600L),
        PathPoint(distance = 2_000.0, latLng = LatLng(48.1200, 11.5200), timeSec = 1_200L)
    )

    private fun samplePolylineOnlyTrack(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.1000, 11.5000), timeSec = 0L),
        PathPoint(distance = 0.0, latLng = LatLng(48.1100, 11.5000), timeSec = 0L),
        PathPoint(distance = 0.0, latLng = LatLng(48.1200, 11.5000), timeSec = 0L)
    )

    // Linked test specs: TST-MAP-079.1
    @Tst("TST-MAP-079", "TST-MAP-079.1")
    @Test
    fun resolveWorkoutPhotoLocations_prefersValidExifAndInterpolatesMissingOrNullIsland() {
        val workoutStartS = 1_760_000_000L
        val workoutStartMs = workoutStartS * 1_000L
        val exifPhoto = WorkoutPhotoEntry(
            id = 1L,
            workoutId = 42L,
            filePath = "/tmp/exif.jpg",
            takenAtMs = workoutStartMs + 900_000L,
            latitude = 48.1055,
            longitude = 11.5055
        )
        val interpolatedPhoto = WorkoutPhotoEntry(
            id = 2L,
            workoutId = 42L,
            filePath = "/tmp/interp.jpg",
            takenAtMs = workoutStartMs + 300_000L, // halfway between 0s and 600s
            latitude = null,
            longitude = null
        )
        val nullIslandPhoto = WorkoutPhotoEntry(
            id = 3L,
            workoutId = 42L,
            filePath = "/tmp/null_island.jpg",
            takenAtMs = workoutStartMs + 900_000L, // halfway between 600s and 1200s
            latitude = 0.0,
            longitude = 0.0
        )

        val resolved = resolveWorkoutPhotoLocations(
            photos = listOf(exifPhoto, interpolatedPhoto, nullIslandPhoto),
            trackPoints = sampleTimestampedTrack(),
            workoutStartTimeS = workoutStartS,
            workoutDurationSec = 1_200L
        )

        assertEquals(3, resolved.size)
        assertFalse(resolved[0].isInterpolated)
        assertEquals(48.1055, resolved[0].position.latitude, 1e-6)
        assertEquals(11.5055, resolved[0].position.longitude, 1e-6)

        assertTrue(resolved[1].isInterpolated)
        assertEquals(48.1050, resolved[1].position.latitude, 1e-5)
        assertEquals(11.5050, resolved[1].position.longitude, 1e-5)

        assertTrue(resolved[2].isInterpolated)
        assertEquals(48.1150, resolved[2].position.latitude, 1e-5)
        assertEquals(11.5150, resolved[2].position.longitude, 1e-5)
    }

    // Linked test specs: TST-MAP-079.1
    @Tst("TST-MAP-079.1")
    @Test
    fun resolveWorkoutPhotoLocations_interpolatesAlongPolylineOnlyTrack() {
        val workoutStartS = 1_760_000_000L
        val workoutStartMs = workoutStartS * 1_000L
        val midPhoto = WorkoutPhotoEntry(
            id = 10L,
            workoutId = 42L,
            filePath = "/tmp/mid.jpg",
            takenAtMs = workoutStartMs + 500_000L, // 50% of 1000s
            latitude = null,
            longitude = null
        )

        val resolved = resolveWorkoutPhotoLocations(
            photos = listOf(midPhoto),
            trackPoints = samplePolylineOnlyTrack(),
            workoutStartTimeS = workoutStartS,
            workoutDurationSec = 1_000L
        )

        assertEquals(1, resolved.size)
        assertTrue(resolved.first().isInterpolated)
        assertEquals(48.1100, resolved.first().position.latitude, 1e-4)
        assertEquals(11.5000, resolved.first().position.longitude, 1e-4)
    }

    // Linked test specs: TST-MAP-079.1
    @Tst("TST-MAP-079.1")
    @Test
    fun resolveWorkoutPhotoLocations_skipsOutOfWindowTimestampMissingTimestampOrTracklessWorkout() {
        val workoutStartS = 1_760_000_000L
        val workoutStartMs = workoutStartS * 1_000L
        val beforeStart = WorkoutPhotoEntry(1L, 42L, "/tmp/before.jpg", takenAtMs = workoutStartMs - 1_000L)
        val afterEnd = WorkoutPhotoEntry(2L, 42L, "/tmp/after.jpg", takenAtMs = workoutStartMs + 1_201_000L)
        val noTimestamp = WorkoutPhotoEntry(3L, 42L, "/tmp/no_ts.jpg", takenAtMs = null)
        val inWindow = WorkoutPhotoEntry(4L, 42L, "/tmp/in_win.jpg", takenAtMs = workoutStartMs + 600_000L)

        val withTrack = resolveWorkoutPhotoLocations(
            photos = listOf(beforeStart, afterEnd, noTimestamp),
            trackPoints = sampleTimestampedTrack(),
            workoutStartTimeS = workoutStartS,
            workoutDurationSec = 1_200L
        )
        assertTrue("Out-of-window and untimestamped photos without EXIF must be skipped", withTrack.isEmpty())

        val withoutTrack = resolveWorkoutPhotoLocations(
            photos = listOf(inWindow),
            trackPoints = emptyList(),
            workoutStartTimeS = workoutStartS,
            workoutDurationSec = 1_200L
        )
        assertTrue("Trackless workout photo without EXIF must be skipped gracefully", withoutTrack.isEmpty())
    }

    // Linked test specs: TST-MAP-079.2
    @Tst("TST-MAP-079.2")
    @Test
    fun groupColocatedWorkoutPhotos_clustersWithinRadiusChronologicallyAndSeparatesDistantShots() {
        val basePos = LatLng(48.1370, 11.5750)
        val nearbyPos1 = LatLng(48.13708, 11.57508) // ~10.7 m from basePos
        val nearbyPos2 = LatLng(48.13712, 11.57510) // ~15.3 m from basePos
        val distantPos = LatLng(48.1390, 11.5780)   // ~315 m away

        assertTrue(
            GeoUtils.haversineDistanceMeters(
                basePos.latitude,
                basePos.longitude,
                nearbyPos2.latitude,
                nearbyPos2.longitude
            ) < DEFAULT_PHOTO_GROUP_RADIUS_METERS
        )

        val pLate = WorkoutPhotoEntry(3L, 42L, "/tmp/p3.jpg", takenAtMs = 3_000L, latitude = nearbyPos2.latitude, longitude = nearbyPos2.longitude)
        val pEarly = WorkoutPhotoEntry(1L, 42L, "/tmp/p1.jpg", takenAtMs = 1_000L, latitude = basePos.latitude, longitude = basePos.longitude)
        val pMid = WorkoutPhotoEntry(2L, 42L, "/tmp/p2.jpg", takenAtMs = 2_000L, latitude = nearbyPos1.latitude, longitude = nearbyPos1.longitude)
        val pFar = WorkoutPhotoEntry(4L, 42L, "/tmp/p4.jpg", takenAtMs = 4_000L, latitude = distantPos.latitude, longitude = distantPos.longitude)

        val resolved = listOf(
            ResolvedWorkoutPhotoLocation(pLate, nearbyPos2, false),
            ResolvedWorkoutPhotoLocation(pFar, distantPos, false),
            ResolvedWorkoutPhotoLocation(pEarly, basePos, false),
            ResolvedWorkoutPhotoLocation(pMid, nearbyPos1, false)
        )

        val groups = groupColocatedWorkoutPhotos(resolved)
        assertEquals(2, groups.size)

        val summitGroup = groups[0]
        assertEquals(3, summitGroup.count)
        assertEquals("3", summitGroup.badgeText)
        assertEquals(listOf(1L, 2L, 3L), summitGroup.photos.map { it.id })
        assertEquals(
            (basePos.latitude + nearbyPos1.latitude + nearbyPos2.latitude) / 3.0,
            summitGroup.position.latitude,
            1e-6
        )

        val singleGroup = groups[1]
        assertEquals(1, singleGroup.count)
        assertNull("Single photo marker must not show count badge", singleGroup.badgeText)
        assertEquals(4L, singleGroup.primaryPhoto.id)
    }

    // Linked test specs: TST-MAP-079.2
    @Tst("TST-MAP-079.2")
    @Test
    fun formatPhotoGroupBadge_handlesBoundaryValues() {
        assertNull(formatPhotoGroupBadge(0))
        assertNull(formatPhotoGroupBadge(1))
        assertEquals("2", formatPhotoGroupBadge(2))
        assertEquals("99", formatPhotoGroupBadge(99))
        assertEquals("99+", formatPhotoGroupBadge(100))
        assertEquals("99+", formatPhotoGroupBadge(250))
    }

    // Linked test specs: TST-MAP-079.3
    @Tst("TST-MAP-079.3")
    @Test
    fun renderMarkerBitmapOffMain_decodesRealJpegAndFallsBackGracefullyOnMissingFile() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val jpegFile = writeTestJpeg("summit.jpg", Color.rgb(34, 139, 34))
        val validEntry = WorkoutPhotoEntry(1L, 42L, jpegFile.absolutePath, takenAtMs = 1_000L, latitude = 48.13, longitude = 11.57)
        val missingEntry = WorkoutPhotoEntry(2L, 42L, File(tempFolder.root, "deleted_photo.jpg").absolutePath, takenAtMs = 2_000L, latitude = 48.13, longitude = 11.57)

        // Real JPEG with count badge in light mode
        val groupWithRealPhoto = WorkoutPhotoMarkerGroup(
            id = "g1",
            position = LatLng(48.13, 11.57),
            photos = listOf(missingEntry, validEntry), // first missing -> falls back to second readable photo!
            badgeText = "2"
        )
        val renderedReal = WorkoutPhotoMarkerIconCache.renderMarkerBitmapOffMain(
            context = context,
            group = groupWithRealPhoto,
            isDark = false,
            density = 2f
        )
        assertTrue(renderedReal.bitmap.width > 80)
        assertTrue(renderedReal.bitmap.height > 80)
        assertTrue(renderedReal.byteCount > 0)

        // Completely missing file renders camera placeholder cleanly in dark mode without throwing
        val missingOnlyGroup = WorkoutPhotoMarkerGroup(
            id = "g2",
            position = LatLng(48.14, 11.58),
            photos = listOf(missingEntry),
            badgeText = null
        )
        val renderedFallback = WorkoutPhotoMarkerIconCache.renderMarkerBitmapOffMain(
            context = context,
            group = missingOnlyGroup,
            isDark = true,
            density = 2f
        )
        assertNotNull(renderedFallback.bitmap)
        assertTrue(renderedFallback.bitmap.width > 80)
        assertTrue(renderedFallback.bitmap.height > 80)
    }

    // Linked test specs: TST-MAP-079.3
    @Tst("TST-MAP-079.3")
    @Test
    fun markerIconCache_enforcesMaxEntriesAndMaxCacheBytesCeilings() {
        val fakeDescriptor = mockk<BitmapDescriptor>(relaxed = true)

        // 1. Entry-count ceiling (MAX_ENTRIES = 64)
        repeat(WorkoutPhotoMarkerIconCache.MAX_ENTRIES + 12) { idx ->
            val key = WorkoutPhotoMarkerIconCache.CacheKey(
                groupId = "g_$idx",
                primaryFilePath = "/tmp/p_$idx.jpg",
                badgeText = null,
                isDark = false,
                densityBits = java.lang.Float.floatToRawIntBits(2f)
            )
            WorkoutPhotoMarkerIconCache.put(key, fakeDescriptor, byteCount = 4_096)
        }
        assertEquals(WorkoutPhotoMarkerIconCache.MAX_ENTRIES, WorkoutPhotoMarkerIconCache.size())
        assertTrue(WorkoutPhotoMarkerIconCache.currentBytes() <= WorkoutPhotoMarkerIconCache.MAX_CACHE_BYTES)

        // Oldest entry (g_0) must have been evicted; newest must still exist
        val oldestKey = WorkoutPhotoMarkerIconCache.CacheKey("g_0", "/tmp/p_0.jpg", null, false, java.lang.Float.floatToRawIntBits(2f))
        val newestIdx = WorkoutPhotoMarkerIconCache.MAX_ENTRIES + 11
        val newestKey = WorkoutPhotoMarkerIconCache.CacheKey("g_$newestIdx", "/tmp/p_$newestIdx.jpg", null, false, java.lang.Float.floatToRawIntBits(2f))
        assertNull(WorkoutPhotoMarkerIconCache.getCached(oldestKey))
        assertNotNull(WorkoutPhotoMarkerIconCache.getCached(newestKey))

        // 2. Byte-budget ceiling (MAX_CACHE_BYTES = 4 MiB)
        WorkoutPhotoMarkerIconCache.clear()
        val oneMiB = 1024 * 1024
        repeat(6) { idx ->
            val key = WorkoutPhotoMarkerIconCache.CacheKey("big_$idx", "/tmp/big_$idx.jpg", null, true, java.lang.Float.floatToRawIntBits(3f))
            WorkoutPhotoMarkerIconCache.put(key, fakeDescriptor, byteCount = oneMiB)
        }
        assertEquals(4, WorkoutPhotoMarkerIconCache.size())
        assertEquals(WorkoutPhotoMarkerIconCache.MAX_CACHE_BYTES, WorkoutPhotoMarkerIconCache.currentBytes())

        WorkoutPhotoMarkerIconCache.clear()
        assertEquals(0, WorkoutPhotoMarkerIconCache.size())
        assertEquals(0, WorkoutPhotoMarkerIconCache.currentBytes())
    }

    // Linked test specs: TST-MAP-079.3
    @Tst("TST-MAP-079.3")
    @Test
    fun resolveOrRenderPhotoMarkerDescriptor_rerendersOnThemeAndDensityChangeAndRecyclesIntermediateBitmaps() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val jpegFile = writeTestJpeg("theme_switch.jpg", Color.rgb(60, 120, 210))
        val entry = WorkoutPhotoEntry(101L, 42L, jpegFile.absolutePath, takenAtMs = 1_000L, latitude = 48.13, longitude = 11.57)
        val group = WorkoutPhotoMarkerGroup("theme_g1", LatLng(48.13, 11.57), listOf(entry), badgeText = "2")

        val lightKey = WorkoutPhotoMarkerIconCache.buildKey(group, isDark = false, density = 2f)
        val darkKey = WorkoutPhotoMarkerIconCache.buildKey(group, isDark = true, density = 2f)
        val highDensityKey = WorkoutPhotoMarkerIconCache.buildKey(group, isDark = false, density = 3f)
        assertNotEquals("Light and Dark keys must be distinct", lightKey, darkKey)
        assertNotEquals("Density changes must produce distinct keys", lightKey, highDensityKey)

        val capturedBitmaps = mutableListOf<Bitmap>()
        val lightDesc = mockk<BitmapDescriptor>(relaxed = true)
        val darkDesc = mockk<BitmapDescriptor>(relaxed = true)
        val descriptors = ArrayDeque(listOf(lightDesc, darkDesc))

        val resolvedLight = resolveOrRenderPhotoMarkerDescriptor(
            context = context,
            group = group,
            isDark = false,
            density = 2f,
            descriptorFactory = { bmp ->
                capturedBitmaps.add(bmp)
                descriptors.removeFirst()
            }
        )
        assertSame(lightDesc, resolvedLight)
        assertEquals(1, capturedBitmaps.size)
        assertTrue("Intermediate rendered Light bitmap must be recycled after descriptor conversion", capturedBitmaps[0].isRecycled)

        // Repeat lookup with same key must hit cache without re-rendering
        val cachedLight = resolveOrRenderPhotoMarkerDescriptor(
            context = context,
            group = group,
            isDark = false,
            density = 2f,
            descriptorFactory = { error("Cache hit must not invoke descriptorFactory") }
        )
        assertSame(lightDesc, cachedLight)

        // Toggling to Dark mode must re-render cleanly and recycle intermediate Dark bitmap
        val resolvedDark = resolveOrRenderPhotoMarkerDescriptor(
            context = context,
            group = group,
            isDark = true,
            density = 2f,
            descriptorFactory = { bmp ->
                capturedBitmaps.add(bmp)
                descriptors.removeFirst()
            }
        )
        assertSame(darkDesc, resolvedDark)
        assertNotSame(resolvedLight, resolvedDark)
        assertEquals(2, capturedBitmaps.size)
        assertTrue("Intermediate rendered Dark bitmap must be recycled after descriptor conversion", capturedBitmaps[1].isRecycled)
        assertEquals(2, WorkoutPhotoMarkerIconCache.size())
    }

    private fun writeTestJpeg(name: String, color: Int): File {
        val file = tempFolder.newFile(name)
        val bmp = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }
}
