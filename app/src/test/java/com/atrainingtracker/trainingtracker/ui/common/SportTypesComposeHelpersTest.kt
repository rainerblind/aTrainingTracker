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

package com.atrainingtracker.trainingtracker.ui.common

import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.clusters.EditWorkoutClusterIdentityDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral Compose UI tests for [rememberSportTypesList] verifying off-Main `Dispatchers.IO`
 * execution, concurrent `sportTypesChanged` recomposition, and caller selection hydration
 * (`REQ-SET-134.3`, `TST-SET-134.3`, `REQ-STB-056.5`, `TST-STB-056.5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportTypesComposeHelpersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var mockRepo: SportTypesRepository

    @Before
    fun setUp() {
        mockRepo = mockk(relaxed = true)
        SportTypesRepository.resetForTesting(mockRepo)
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-STB-056.5")
    fun testRememberSportTypesList_recomposesImmediatelyOffMainOnSportTypesChanged_TST_SET_134_3() {
        val ranOnMainThread = AtomicBoolean(false)
        every { mockRepo.sportTypesList } answers {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                ranOnMainThread.set(true)
            }
            listOf(
                SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN),
                SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE)
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val sportTypes = rememberSportTypesList()
                Column {
                    sportTypes.forEach { item ->
                        Text(text = item.name)
                    }
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Bike").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Bike").assertIsDisplayed()
        composeTestRule.onNodeWithText("Swimming").assertDoesNotExist()

        every { mockRepo.sportTypesList } answers {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                ranOnMainThread.set(true)
            }
            listOf(
                SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN),
                SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE),
                SimpleSportTypeInfo(6L, "Swimming", BSportType.UNKNOWN)
            )
        }
        SportTypesRepository.notifySportTypesChanged()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Swimming").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Swimming").assertIsDisplayed()
        assertFalse("rememberSportTypesList must NEVER query SQLite on the Android Main Thread", ranOnMainThread.get())
    }

    @Test
    @Tst("TST-STB-056.5")
    fun testRememberSportTypesList_capturesEmissionDuringInitialLoad_tstStb056_5() {
        val initialLoadStarted = CountDownLatch(1)
        val allowInitialFinish = CountDownLatch(1)
        val calls = AtomicInteger(0)

        every { mockRepo.sportTypesList } answers {
            if (calls.getAndIncrement() == 0) {
                initialLoadStarted.countDown()
                allowInitialFinish.await(3, TimeUnit.SECONDS)
                listOf(SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN))
            } else {
                listOf(
                    SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN),
                    SimpleSportTypeInfo(4L, "Gravel Bike", BSportType.BIKE)
                )
            }
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val sportTypes = rememberSportTypesList()
                Column {
                    sportTypes.forEach { item -> Text(text = item.name) }
                }
            }
        }

        // Fire notifySportTypesChanged() BEFORE the initial off-Main query finishes to prove
        // the replay=0 SharedFlow event is NOT dropped during initial IO!
        org.junit.Assert.assertTrue(initialLoadStarted.await(3, TimeUnit.SECONDS))
        SportTypesRepository.notifySportTypesChanged()
        allowInitialFinish.countDown()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Gravel Bike").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Gravel Bike").assertIsDisplayed()
    }

    @Test
    @Tst("TST-STB-056.5")
    fun testEditWorkoutClusterIdentityDialog_hydratesProbableSportAfterAsyncLoad_tstStb056_5() {
        every { mockRepo.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN),
            SimpleSportTypeInfo(4L, "Gravel Bike", BSportType.BIKE)
        )

        val cluster = WorkoutCluster(
            id = 7L,
            name = "Morning Loop",
            probableSportId = 4L,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.0,
            endLng = 11.0,
            maxDispLat = 48.1,
            maxDispLng = 11.1,
            refDistance = 25_000.0,
            hitCount = 5
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditWorkoutClusterIdentityDialog(
                    cluster = cluster,
                    onConfirm = { _, _, _ -> },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Gravel Bike").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Gravel Bike").assertIsDisplayed()
    }
}
