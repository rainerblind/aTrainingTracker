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

package com.atrainingtracker.trainingtracker.cloud.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Unit test suite verifying Health Connect SDK availability lifecycle, permission sets,
 * and contract checks (REQ-SET-100, TST-SET-100).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthConnectAvailabilityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
    }

    @After
    fun tearDown() {
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
    }

    @Test
    fun testSdkStatusAvailabilityTransitions() {
        // When SDK is available
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        assertEquals(HealthConnectClient.SDK_AVAILABLE, HealthConnectManager.getSdkStatus(context))
        assertTrue(HealthConnectManager.isAvailable(context))

        // When SDK is unavailable
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE
        assertEquals(HealthConnectClient.SDK_UNAVAILABLE, HealthConnectManager.getSdkStatus(context))
        assertFalse(HealthConnectManager.isAvailable(context))

        // When update required
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED
        assertEquals(HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED, HealthConnectManager.getSdkStatus(context))
        assertFalse(HealthConnectManager.isAvailable(context))
    }

    @Test
    fun testRequiredPermissionsCompleteness() {
        val permissions = HealthConnectManager.REQUIRED_PERMISSIONS
        assertTrue(permissions.contains(HealthPermission.getWritePermission(ExerciseSessionRecord::class)))
        assertTrue(permissions.contains("android.permission.health.WRITE_EXERCISE_ROUTE"))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(HeartRateRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(PowerRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(SpeedRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(DistanceRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(ElevationGainedRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(CyclingPedalingCadenceRecord::class)))
        assertTrue(permissions.contains(HealthPermission.getWritePermission(StepsCadenceRecord::class)))
        // 9 unique permissions (CyclingPedalingCadenceRecord shares WRITE_EXERCISE with ExerciseSessionRecord)
        assertEquals(9, permissions.size)

        val morningCheckPerms = HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS
        assertTrue(morningCheckPerms.contains(HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)))
        assertTrue(morningCheckPerms.contains(HealthPermission.getWritePermission(RestingHeartRateRecord::class)))
        assertTrue(morningCheckPerms.contains(HealthPermission.getWritePermission(SleepSessionRecord::class)))
        assertEquals(3, morningCheckPerms.size)

        val recoveryReadPerms = HealthConnectManager.RECOVERY_READ_PERMISSIONS
        assertTrue(recoveryReadPerms.contains(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)))
        assertTrue(recoveryReadPerms.contains(HealthPermission.getReadPermission(RestingHeartRateRecord::class)))
        assertTrue(recoveryReadPerms.contains(HealthPermission.getReadPermission(SleepSessionRecord::class)))
        assertEquals(3, recoveryReadPerms.size)
        assertEquals(
            HealthConnectManager.HRV_READ_PERMISSIONS + HealthConnectManager.SLEEP_READ_PERMISSIONS,
            recoveryReadPerms
        )
    }

    @Tst("TST-SET-100.2")
    @Test
    fun testManifestPermissionsAndAliasDeclaration() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
            File("../app/src/main/AndroidManifest.xml")
        )
        val manifestFile = candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not find AndroidManifest.xml")
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(manifestFile)
        val root = doc.documentElement

        val usesPermissions = root.getElementsByTagName("uses-permission")
        val permissions = (0 until usesPermissions.length).map {
            (usesPermissions.item(it) as org.w3c.dom.Element).getAttribute("android:name")
        }.toSet()
        val expectedHealthPermissions = setOf(
            "android.permission.health.WRITE_EXERCISE",
            "android.permission.health.WRITE_EXERCISE_ROUTE",
            "android.permission.health.WRITE_HEART_RATE",
            "android.permission.health.WRITE_POWER",
            "android.permission.health.WRITE_SPEED",
            "android.permission.health.WRITE_DISTANCE",
            "android.permission.health.WRITE_ELEVATION_GAINED",
            "android.permission.health.WRITE_TOTAL_CALORIES_BURNED",
            "android.permission.health.WRITE_STEPS",
            "android.permission.health.READ_HEART_RATE_VARIABILITY",
            "android.permission.health.READ_RESTING_HEART_RATE",
            "android.permission.health.READ_SLEEP",
            "android.permission.health.WRITE_HEART_RATE_VARIABILITY",
            "android.permission.health.WRITE_RESTING_HEART_RATE",
            "android.permission.health.WRITE_SLEEP"
        )
        assertEquals(
            expectedHealthPermissions,
            permissions.filter { it.startsWith("android.permission.health.") }.toSet()
        )

        val activityAliases = root.getElementsByTagName("activity-alias")
        val aliasByName = (0 until activityAliases.length).associate { idx ->
            val elem = activityAliases.item(idx) as org.w3c.dom.Element
            elem.getAttribute("android:name") to elem
        }

        val rationaleAlias = aliasByName[".trainingtracker.HealthConnectRationaleActivity"]
            ?: throw AssertionError("Missing .trainingtracker.HealthConnectRationaleActivity alias")
        assertEquals("", rationaleAlias.getAttribute("android:permission"))
        val rationaleActions = rationaleAlias.getElementsByTagName("action").let { nodes ->
            (0 until nodes.length).map { (nodes.item(it) as org.w3c.dom.Element).getAttribute("android:name") }.toSet()
        }
        assertEquals(setOf("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"), rationaleActions)

        val usageAlias = aliasByName["ViewPermissionUsageActivity"]
            ?: throw AssertionError("Missing ViewPermissionUsageActivity alias")
        assertEquals("android.permission.START_VIEW_PERMISSION_USAGE", usageAlias.getAttribute("android:permission"))
        val usageActions = usageAlias.getElementsByTagName("action").let { nodes ->
            (0 until nodes.length).map { (nodes.item(it) as org.w3c.dom.Element).getAttribute("android:name") }.toSet()
        }
        assertEquals(setOf("android.intent.action.VIEW_PERMISSION_USAGE"), usageActions)
        val usageCategories = usageAlias.getElementsByTagName("category").let { nodes ->
            (0 until nodes.length).map { (nodes.item(it) as org.w3c.dom.Element).getAttribute("android:name") }.toSet()
        }
        assertEquals(setOf("android.intent.category.HEALTH_PERMISSIONS"), usageCategories)
    }

    @Test
    fun testPermissionInspectionContract() = runBlocking {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE

        val mockClient = mockk<HealthConnectClient>()
        val mockPermissionController = mockk<PermissionController>()

        coEvery { mockClient.permissionController } returns mockPermissionController
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class)
        )

        HealthConnectManager.clientProvider = { mockClient }

        // Has minimal exercise write permission
        assertTrue(HealthConnectManager.hasWriteExercisePermission(context))
        // But does not yet have ALL permissions
        assertFalse(HealthConnectManager.hasAllPermissions(context))

        // When all granted
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.REQUIRED_PERMISSIONS
        assertTrue(HealthConnectManager.hasAllPermissions(context))

        // Partial Morning Check write permissions
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getWritePermission(RestingHeartRateRecord::class)
        )
        assertEquals(2, HealthConnectManager.getGrantedMorningCheckWritePermissions(context).size)
        assertTrue(HealthConnectManager.hasAnyMorningCheckWritePermission(context))
        assertFalse(HealthConnectManager.hasAllMorningCheckWritePermissions(context))

        coEvery { mockPermissionController.getGrantedPermissions() } returns
            HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS
        assertTrue(HealthConnectManager.hasAllMorningCheckWritePermissions(context))

        // 0/3 recovery read permissions (unrelated write perms only)
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.REQUIRED_PERMISSIONS
        assertTrue(HealthConnectManager.getGrantedRecoveryReadPermissions(context).isEmpty())
        assertFalse(HealthConnectManager.hasAnyRecoveryReadPermissions(context))
        assertFalse(HealthConnectManager.hasAllRecoveryReadPermissions(context))

        // 1/3 recovery read permissions (Sleep only)
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class)
        )
        assertEquals(1, HealthConnectManager.getGrantedRecoveryReadPermissions(context).size)
        assertTrue(HealthConnectManager.hasAnyRecoveryReadPermissions(context))
        assertFalse(HealthConnectManager.hasAllRecoveryReadPermissions(context))

        // 2/3 recovery read permissions (Sleep + Resting HR, HRV denied)
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        assertEquals(2, HealthConnectManager.getGrantedRecoveryReadPermissions(context).size)
        assertTrue(HealthConnectManager.hasAnyRecoveryReadPermissions(context))
        assertFalse(HealthConnectManager.hasAllRecoveryReadPermissions(context))

        // 3/3 recovery read permissions
        coEvery { mockPermissionController.getGrantedPermissions() } returns
            HealthConnectManager.RECOVERY_READ_PERMISSIONS
        assertEquals(3, HealthConnectManager.getGrantedRecoveryReadPermissions(context).size)
        assertTrue(HealthConnectManager.hasAnyRecoveryReadPermissions(context))
        assertTrue(HealthConnectManager.hasAllRecoveryReadPermissions(context))

        // SDK unavailable -> fail-closed empty
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE
        assertTrue(HealthConnectManager.getGrantedRecoveryReadPermissions(context).isEmpty())
        assertFalse(HealthConnectManager.hasAnyRecoveryReadPermissions(context))

        // SecurityException -> fail-closed empty; CancellationException -> rethrown
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } throws SecurityException("IPC denied")
        assertTrue(HealthConnectManager.getGrantedRecoveryReadPermissions(context).isEmpty())

        coEvery { mockPermissionController.getGrantedPermissions() } throws CancellationException("cancelled")
        var rethrewCancellation = false
        try {
            HealthConnectManager.getGrantedRecoveryReadPermissions(context)
        } catch (_: CancellationException) {
            rethrewCancellation = true
        }
        assertTrue("getGrantedRecoveryReadPermissions must rethrow CancellationException", rethrewCancellation)
    }
}
