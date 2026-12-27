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

import android.app.Application
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Timer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseQueryResult
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Direct behavioral unit & Robolectric Compose UI test suite for `WorkoutPauseMapLayer.kt`
 * (`REQ-WKO-042.4`, `REQ-STB-027.3`, `REQ-UI-2824.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutPauseMapLayerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        WorkoutPausePillIconCache.clear()
    }

    @After
    fun tearDown() {
        WorkoutPausePillIconCache.clear()
        WorkoutPauseRepository.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun samplePause(
        id: Long = 1L,
        type: WorkoutPauseType = WorkoutPauseType.AUTO,
        durationSec: Long = 45L,
        distanceM: Double? = 4_250.0
    ) = WorkoutPause(
        id = id,
        workoutId = 42L,
        pauseType = type,
        startTimeMs = 1_700_000_000_000L,
        endTimeMs = 1_700_000_000_000L + durationSec * 1000L,
        durationSec = durationSec,
        latitude = 48.7758,
        longitude = 9.1829,
        distanceM = distanceM,
        source = WorkoutPauseSource.EXPLICIT
    )

    @Test
    @Tst("TST-UI-2824.4")
    fun testResolvePauseAccentColorAndIcon_coversAllTypesInLightAndDark() {
        assertEquals(TTColor.PauseAutoAccentLight, resolvePauseAccentColor(WorkoutPauseType.AUTO, isDarkTheme = false))
        assertEquals(TTColor.PauseAutoAccentDark, resolvePauseAccentColor(WorkoutPauseType.AUTO, isDarkTheme = true))
        assertEquals(TTColor.PauseManualAccentLight, resolvePauseAccentColor(WorkoutPauseType.MANUAL, isDarkTheme = false))
        assertEquals(TTColor.PauseManualAccentDark, resolvePauseAccentColor(WorkoutPauseType.MANUAL, isDarkTheme = true))
        assertEquals(TTColor.PauseUnknownAccentLight, resolvePauseAccentColor(WorkoutPauseType.UNKNOWN, isDarkTheme = false))
        assertEquals(TTColor.PauseUnknownAccentDark, resolvePauseAccentColor(WorkoutPauseType.UNKNOWN, isDarkTheme = true))

        assertEquals(Icons.Default.PauseCircleOutline, resolvePauseTypeIcon(WorkoutPauseType.AUTO))
        assertEquals(Icons.Default.Pause, resolvePauseTypeIcon(WorkoutPauseType.MANUAL))
        assertEquals(Icons.Default.Timer, resolvePauseTypeIcon(WorkoutPauseType.UNKNOWN))
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testWorkoutPausePillIconCache_rendersBitmapsCachesHitsEvictsLruAndClears() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Render pill bitmaps for all 3 types in Light & Dark, selected & unselected
        for (type in WorkoutPauseType.entries) {
            val lightBmp = WorkoutPausePillIconCache.renderPillBitmap(2f, type, "0:45", isDark = false, isSelected = false)
            val darkBmp = WorkoutPausePillIconCache.renderPillBitmap(2f, type, "0:45", isDark = true, isSelected = true)
            assertTrue(lightBmp.width > 0 && lightBmp.height > 0)
            assertEquals(lightBmp.width, darkBmp.width)
            assertNotEquals(
                "Light and dark pill centers must render distinct surface colors",
                lightBmp.getPixel(lightBmp.width / 2, lightBmp.height - 8),
                darkBmp.getPixel(darkBmp.width / 2, darkBmp.height - 8)
            )
            lightBmp.recycle()
            darkBmp.recycle()
        }

        // Null descriptor factory must not poison cache
        val nullResult = WorkoutPausePillIconCache.getOrCreate(
            context = context,
            pauseType = WorkoutPauseType.AUTO,
            durationLabel = "0:45",
            isDark = false,
            isSelected = false,
            descriptorFactory = { null }
        )
        assertNull(nullResult)
        assertEquals(0, WorkoutPausePillIconCache.size())

        // Cache hit returns identical descriptor instance; LRU caps at 96 entries
        val descriptorA = mockk<BitmapDescriptor>()
        var createdCount = 0
        val first = WorkoutPausePillIconCache.getOrCreate(
            context = context,
            pauseType = WorkoutPauseType.MANUAL,
            durationLabel = "1:00",
            isDark = false,
            isSelected = false,
            descriptorFactory = {
                createdCount++
                descriptorA
            }
        )
        val second = WorkoutPausePillIconCache.getOrCreate(
            context = context,
            pauseType = WorkoutPauseType.MANUAL,
            durationLabel = "1:00",
            isDark = false,
            isSelected = false,
            descriptorFactory = {
                createdCount++
                mockk()
            }
        )
        assertSame(descriptorA, first)
        assertSame(descriptorA, second)
        assertEquals(1, createdCount)

        for (i in 0 until 110) {
            WorkoutPausePillIconCache.getOrCreate(
                context = context,
                pauseType = WorkoutPauseType.AUTO,
                durationLabel = "${i}s",
                isDark = false,
                isSelected = false,
                descriptorFactory = { mockk() }
            )
        }
        assertEquals("Cache must evict eldest entries beyond MAX_ENTRIES (96)", 96, WorkoutPausePillIconCache.size())

        WorkoutPausePillIconCache.clear()
        assertEquals(0, WorkoutPausePillIconCache.size())
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testWorkoutPauseCalloutCard_rendersTypeDurationDistanceAndDispatchesDismiss() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var pause by mutableStateOf(samplePause(type = WorkoutPauseType.MANUAL, durationSec = 192L, distanceM = 12_800.0))
        var dismissClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                WorkoutPauseCalloutCard(
                    pause = pause,
                    onDismiss = { dismissClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CARD).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.workout_pause_type_manual)).assertIsDisplayed()
        composeRule.onNodeWithText("3:12").assertIsDisplayed()
        composeRule.onNodeWithText("•", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CLOSE_BUTTON).performClick()
        assertEquals(1, dismissClicks)

        // Switching to UNKNOWN with null distance omits distance separator cleanly (< 60s uses Ns compact format)
        composeRule.runOnUiThread {
            pause = samplePause(id = 3L, type = WorkoutPauseType.UNKNOWN, durationSec = 30L, distanceM = null)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.workout_pause_type_unknown)).assertIsDisplayed()
        composeRule.onNodeWithText("30s").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testRememberWorkoutDetailPauses_returnsOverridePausesWithoutRepositoryQuery() {
        val overrideList = listOf(samplePause(id = 9L, type = WorkoutPauseType.AUTO, durationSec = 25L))
        val events = MutableSharedFlow<WorkoutMutationEvent>(extraBufferCapacity = 2)
        var resolved: List<WorkoutPause> = emptyList()

        composeRule.setContent {
            ATrainingTrackerTheme {
                resolved = rememberWorkoutDetailPauses(
                    workoutId = 42L,
                    cropSignature = 0L,
                    overridePauses = overrideList,
                    mutationEvents = events
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(overrideList, resolved)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    @Tst("TST-UI-2824.4")
    fun testRememberWorkoutDetailPauses_nullOverrideSubscribesAndReloadsOnMatchingMutationEvents() {
        val initialPause = samplePause(id = 10L, type = WorkoutPauseType.AUTO, durationSec = 25L)
        val updatedPause = samplePause(id = 11L, type = WorkoutPauseType.MANUAL, durationSec = 95L)
        val mockRepo = mockk<WorkoutPauseRepository>()
        coEvery { mockRepo.getPausesForWorkout(42L) } returnsMany listOf(
            WorkoutPauseQueryResult(listOf(initialPause), WorkoutPauseSource.EXPLICIT),
            WorkoutPauseQueryResult(listOf(initialPause, updatedPause), WorkoutPauseSource.EXPLICIT),
            WorkoutPauseQueryResult(emptyList(), WorkoutPauseSource.EXPLICIT)
        )
        WorkoutPauseRepository.setInstanceForTesting(mockRepo)

        val events = MutableSharedFlow<WorkoutMutationEvent>(extraBufferCapacity = 4)
        var resolved: List<WorkoutPause> = emptyList()

        composeRule.setContent {
            ATrainingTrackerTheme {
                resolved = rememberWorkoutDetailPauses(
                    workoutId = 42L,
                    cropSignature = 0L,
                    overridePauses = null,
                    mutationEvents = events
                )
            }
        }
        composeRule.waitForIdle()

        assertTrue("mutationEvents must be actively subscribed when overridePauses is null", events.subscriptionCount.value > 0)
        assertEquals(listOf(initialPause), resolved)
        coVerify(exactly = 1) { mockRepo.getPausesForWorkout(42L) }

        // Non-matching workoutId must NOT trigger repository reload
        events.tryEmit(WorkoutMutationEvent.Finalized(workoutId = 99L))
        composeRule.waitForIdle()
        coVerify(exactly = 1) { mockRepo.getPausesForWorkout(42L) }

        // Matching Finalized event must reload updated pauses
        events.tryEmit(WorkoutMutationEvent.Finalized(workoutId = 42L))
        composeRule.waitForIdle()
        assertEquals(listOf(initialPause, updatedPause), resolved)
        coVerify(exactly = 2) { mockRepo.getPausesForWorkout(42L) }

        // Matching Deleted event must reload again
        events.tryEmit(WorkoutMutationEvent.Deleted(workoutId = 42L))
        composeRule.waitForIdle()
        assertEquals(emptyList<WorkoutPause>(), resolved)
        coVerify(exactly = 3) { mockRepo.getPausesForWorkout(42L) }
    }
}
