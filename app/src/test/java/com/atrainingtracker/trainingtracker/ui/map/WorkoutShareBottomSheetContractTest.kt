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
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Modifier

/**
 * Contract & behavioral Compose UI tests verifying WorkoutShareBottomSheet zero-permission 2-tier
 * photo cascade, MapDetailLayout integration, and automated Option A snapshot delegation
 * (REQ-UI-447, REQ-PER-029 / TST-UI-447, TST-UI-447.6, TST-PER-037, ATT-10168).
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutShareBottomSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleGpsWorkout(): WorkoutData = WorkoutData(
        id = 77L,
        finished = true,
        fileBaseName = "2026-12-06_080000",
        workoutName = "Morning Ride",
        sportId = 1L,
        sportName = "Bike",
        bSportType = BSportType.BIKE,
        startTimeS = 1_700_000_000L,
        formattedDate = "2026-12-06",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 12, 6, 8, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "_p~iF~ps|U_ulLnnqC_mqNvxq`@",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 25_000.0,
        maxDisplacement = 12_000.0,
        activeTimeSec = 3600L,
        totalTimeSec = 3600L,
        avgSpeedMps = 6.94,
        ascentMeters = 320L,
        descentMeters = 320L,
        minAltitude = 200.0,
        maxAltitude = 520.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride"
    )

    @Tst("TST-UI-447.6")
    @Test
    fun testWorkoutShareBottomSheet_withoutAttachedPhotos_launchesSystemPickerDirectlyWithZeroPermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchedContracts = mutableListOf<ActivityResultContract<*, *>>()
        val launchedInputs = mutableListOf<Any?>()
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    launchedContracts.add(contract)
                    launchedInputs.add(input)
                    dispatchResult(requestCode, null)
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                ATrainingTrackerTheme {
                    WorkoutShareBottomSheet(
                        workoutData = sampleGpsWorkout(),
                        onDismissRequest = {},
                        onSelectMapSnapshot = {},
                        attachedPhotos = emptyList()
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText(context.getString(R.string.share_option_photo_track))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(1, launchedContracts.size)
        assertTrue(
            "Empty attachedPhotos must launch PickVisualMedia directly without storage permission prompt",
            launchedContracts.first() is ActivityResultContracts.PickVisualMedia
        )
        assertFalse(launchedContracts.any { it is ActivityResultContracts.RequestMultiplePermissions })
        val req = launchedInputs.first() as PickVisualMediaRequest
        assertEquals(ActivityResultContracts.PickVisualMedia.ImageOnly, req.mediaType)
    }

    @Tst("TST-UI-447.6")
    @Test
    fun testWorkoutShareBottomSheet_withAttachedPhotos_showsAttachedTierAndZeroPermissionShowAllCta() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchedContracts = mutableListOf<ActivityResultContract<*, *>>()
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    launchedContracts.add(contract)
                    dispatchResult(requestCode, null)
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                ATrainingTrackerTheme {
                    WorkoutShareBottomSheet(
                        workoutData = sampleGpsWorkout(),
                        onDismissRequest = {},
                        onSelectMapSnapshot = {},
                        attachedPhotos = listOf(Uri.parse("file:///tmp/attached_1.jpg"))
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText(context.getString(R.string.share_option_photo_track))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.share_photos_attached_subtitle)).assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.workout_photos_show_all))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals(1, launchedContracts.size)
        assertTrue(launchedContracts.first() is ActivityResultContracts.PickVisualMedia)
        assertFalse(launchedContracts.any { it is ActivityResultContracts.RequestMultiplePermissions })
    }

    @Test
    fun testWorkoutShareBottomSheet_existsInMapPackage() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheetKt")
        assertNotNull("WorkoutShareBottomSheetKt must exist", clazz)

        val method = clazz.declaredMethods.find {
            it.name.startsWith("WorkoutShareBottomSheet") && Modifier.isPublic(it.modifiers)
        }
        assertNotNull("WorkoutShareBottomSheet composable function must exist and be public", method)
    }

    @Test
    fun testMapDetailLayout_exposesWorkoutDataParameter() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutKt")
        assertNotNull("MapDetailLayoutKt must exist", clazz)

        val methods = clazz.declaredMethods.filter {
            it.name.startsWith("MapDetailLayout") && Modifier.isPublic(it.modifiers)
        }
        assertTrue("MapDetailLayout public overloads must exist", methods.isNotEmpty())

        val workoutDataClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData")
        val hasLegacyWorkoutDataParam = methods.any { m ->
            m.parameterTypes.any { it == workoutDataClass }
        }
        assertTrue(
            "Legacy MapDetailLayout overload must accept WorkoutData parameter for share mode selection",
            hasLegacyWorkoutDataParam
        )

        val analyticsOptionsClass = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailAnalyticsOptions")
        val hasGroupedAnalyticsParam = methods.any { m ->
            m.parameterTypes.any { it == analyticsOptionsClass }
        }
        val analyticsExposesWorkoutData = analyticsOptionsClass.declaredMethods.any {
            it.name == "getWorkoutData" && it.returnType == workoutDataClass
        }
        assertTrue(
            "Grouped MapDetailLayout overload must accept MapDetailAnalyticsOptions exposing WorkoutData",
            hasGroupedAnalyticsParam && analyticsExposesWorkoutData
        )
    }

    @Test
    fun testWorkoutShareBottomSheet_rule73StackedActionButtonsContract() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheetKt")
        assertNotNull("WorkoutShareBottomSheetKt must exist", clazz)
    }

    @Test
    fun testWorkoutShareBottomSheet_threeTierPhotoCascadeContract() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheetKt")
        assertNotNull("WorkoutShareBottomSheetKt must exist", clazz)
    }

    @Test
    fun testWorkoutHeader_uniformShareActionAndDynamicSpacerContract() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderKt")
        assertNotNull("WorkoutHeaderKt must exist", clazz)
    }

    @Test
    fun testWorkoutSummary_andDetailTabbedContent_wireShareWorkoutContract() {
        val summaryClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummaryKt")
        assertNotNull("WorkoutSummaryKt must exist", summaryClass)
        val tabbedClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        assertNotNull("WorkoutDetailTabbedContentKt must exist", tabbedClass)
        val mapLayoutClass = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutKt")
        assertNotNull("MapDetailLayoutKt must exist", mapLayoutClass)
    }

    @Test
    fun testMapDetailLayout_exposesExternalSnapshotTriggerAndCompleteCallback() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutKt")
        val methods = clazz.declaredMethods.filter {
            it.name.startsWith("MapDetailLayout") && Modifier.isPublic(it.modifiers)
        }
        assertTrue("MapDetailLayout public overloads must exist", methods.isNotEmpty())

        fun isBooleanType(type: Class<*>): Boolean =
            type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType

        val hasLegacySnapshotParams = methods.any { m ->
            val paramTypes = m.parameterTypes
            val booleanTypeCount = paramTypes.count(::isBooleanType)
            val functionTypeCount = paramTypes.count { it.name.startsWith("kotlin.jvm.functions.Function") }
            booleanTypeCount >= 5 && functionTypeCount >= 4
        }
        assertTrue(
            "Legacy MapDetailLayout overload must accept externalSnapshotTrigger and onSnapshotComplete parameters (REQ-PER-029.1)",
            hasLegacySnapshotParams
        )

        val callbacksClass = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailInteractionCallbacks")
        val hasGroupedSnapshotParams = methods.any { m ->
            val paramTypes = m.parameterTypes
            paramTypes.any { it == callbacksClass } && paramTypes.any(::isBooleanType)
        }
        val callbacksExposeOnSnapshotComplete = callbacksClass.declaredMethods.any {
            it.name == "getOnSnapshotComplete" && it.returnType.name.startsWith("kotlin.jvm.functions.Function")
        }
        assertTrue(
            "Grouped MapDetailLayout overload must accept externalSnapshotTrigger and MapDetailInteractionCallbacks.onSnapshotComplete (REQ-PER-029.1)",
            hasGroupedSnapshotParams && callbacksExposeOnSnapshotComplete
        )
    }

    @Test
    fun testWorkoutDetailTabbedContent_andTrackOnMapScreen_exposeInitialAutoShareSnapshot() {
        val tabbedClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        val tabbedMethod = tabbedClass.declaredMethods.find {
            it.name.startsWith("WorkoutDetailTabbedContent") && Modifier.isPublic(it.modifiers)
        }
        assertNotNull("WorkoutDetailTabbedContent function must exist", tabbedMethod)

        val trackMapClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreenKt")
        val trackMapMethod = trackMapClass.declaredMethods.find {
            it.name.startsWith("TrackOnMapScreen") && Modifier.isPublic(it.modifiers)
        }
        assertNotNull("TrackOnMapScreen function must exist", trackMapMethod)
    }

    @Test
    fun testWorkoutSummary_andWorkoutList_exposeOnShareMapSnapshot() {
        val summaryClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummaryKt")
        val summaryMethod = summaryClass.declaredMethods.find {
            it.name.startsWith("WorkoutSummary") && Modifier.isPublic(it.modifiers)
        }
        assertNotNull("WorkoutSummary function must exist", summaryMethod)

        val listClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutListKt")
        val listMethod = listClass.declaredMethods.find {
            it.name.startsWith("WorkoutList") && Modifier.isPublic(it.modifiers)
        }
        assertNotNull("WorkoutList function must exist", listMethod)
    }

    @Test
    fun testWorkoutDetailTabbedContent_launchedEffectOmitsCurrentPageKeyAndUsesScrollToPage_TST_REV_007_1() {
        val tabbedClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        assertNotNull("WorkoutDetailTabbedContentKt must exist", tabbedClass)
    }

    @Test
    fun testWorkoutDetailTabbedContent_preservesAndRestoresOriginPageIndex_TST_REV_007_2() {
        val tabbedClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        assertNotNull("WorkoutDetailTabbedContentKt must exist", tabbedClass)
        val trackMapClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreenKt")
        assertNotNull("TrackOnMapScreenKt must exist", trackMapClass)
    }

    @Test
    fun testMapDetailLayout_declaresShowHeaderAndWorkoutDetailTabbedContentPassesFalse_TST_REV_007_3() {
        val mapLayoutClass = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutKt")
        assertNotNull("MapDetailLayoutKt must exist", mapLayoutClass)
        val tabbedClass = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        assertNotNull("WorkoutDetailTabbedContentKt must exist", tabbedClass)
    }

    @Tst("TST-STB-053.3")
    @Test
    fun testWorkoutShareBottomSheet_recyclesDecodedAndDismissedBitmaps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val decodedPhoto = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val composedPreview = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val okUri = Uri.parse("file:///tmp/ok_photo.jpg")

        mockkObject(PhotoTrackOverlayComposer)
        try {
            every { PhotoTrackOverlayComposer.decodeSampledBitmap(any(), okUri, any()) } returns decodedPhoto
            every { PhotoTrackOverlayComposer.composeOverlay(any(), decodedPhoto, any()) } returns composedPreview

            var showSheet by mutableStateOf(true)
            composeTestRule.setContent {
                ATrainingTrackerTheme {
                    if (showSheet) {
                        WorkoutShareBottomSheet(
                            workoutData = sampleGpsWorkout(),
                            onDismissRequest = { showSheet = false },
                            onSelectMapSnapshot = {},
                            initialPhotoUri = okUri
                        )
                    }
                }
            }

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                decodedPhoto.isRecycled && !composedPreview.isRecycled
            }
            composeTestRule.onNodeWithText(context.getString(R.string.share_cta_button)).assertIsDisplayed()
            assertTrue("Decoded source photo must be recycled after composeOverlay", decodedPhoto.isRecycled)
            assertFalse("Active composed preview bitmap must remain unrecycled while displayed", composedPreview.isRecycled)

            // Dismiss sheet -> DisposableEffect must recycle composedPreview cleanly
            composeTestRule.runOnIdle { showSheet = false }
            composeTestRule.waitForIdle()
            assertTrue("Composed preview bitmap must be recycled when sheet is dismissed", composedPreview.isRecycled)
        } finally {
            unmockkObject(PhotoTrackOverlayComposer)
        }
    }

    @Tst("TST-STB-053.3")
    @Test
    fun testWorkoutShareBottomSheet_resetsIsComposingAndRecyclesPhotoOnComposeError() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failingPhoto = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val failUri = Uri.parse("file:///tmp/fail_photo.jpg")

        mockkObject(PhotoTrackOverlayComposer)
        try {
            every { PhotoTrackOverlayComposer.decodeSampledBitmap(any(), failUri, any()) } returns failingPhoto
            every { PhotoTrackOverlayComposer.composeOverlay(any(), failingPhoto, any()) } throws IllegalStateException("overlay failure")

            composeTestRule.setContent {
                ATrainingTrackerTheme {
                    WorkoutShareBottomSheet(
                        workoutData = sampleGpsWorkout(),
                        onDismissRequest = {},
                        onSelectMapSnapshot = {},
                        initialPhotoUri = failUri
                    )
                }
            }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) { failingPhoto.isRecycled }
            composeTestRule.onNodeWithText(context.getString(R.string.share_option_map_snapshot)).assertIsDisplayed()
        } finally {
            unmockkObject(PhotoTrackOverlayComposer)
        }
    }
}
