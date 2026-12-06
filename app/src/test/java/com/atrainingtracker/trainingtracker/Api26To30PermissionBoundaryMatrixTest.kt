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

package com.atrainingtracker.trainingtracker

import android.Manifest
import android.app.Application
import android.bluetooth.le.BluetoothLeScanner
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarSearchPreScanCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.checkAreAllPermissionsGranted
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.OnboardingStep
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.checkHasBackgroundLocationPermission
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.isStepPermissionGranted
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * Deterministic Robolectric API 26-30 (`minSdk=26`, Android 8.0-11) vs API 31+ (`Android 12+`)
 * permission and runtime boundary matrix verification (`REQ-PRO-135.6`, `TST-PRO-135.6`, `ATT-10130`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Api26To30PermissionBoundaryMatrixTest {

    private lateinit var app: Application
    private var originalSdkInt: Int = Build.VERSION.SDK_INT

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        originalSdkInt = Build.VERSION.SDK_INT
        PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
    }

    @After
    fun tearDown() {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", originalSdkInt)
        PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
    }

    private fun withSdkInt(sdkInt: Int, block: () -> Unit) {
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdkInt)
            block()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", originalSdkInt)
        }
    }

    private fun setBatteryOptimizationIgnored(ignored: Boolean) {
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(powerManager).setIgnoringBatteryOptimizations(app.packageName, ignored)
    }

    @Test
    @Tst("TST-PRO-135.6")
    fun checkAreAllPermissionsGranted_respectsApi26To30VsApi31And34Boundaries() {
        val shadowApp = Shadows.shadowOf(app)
        setBatteryOptimizationIgnored(true)
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowApp.denyPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS
        )

        // Android 8.0 (26), 9 (28), 11 (30): BLUETOOTH_CONNECT/SCAN and POST_NOTIFICATIONS do not apply
        for (api in listOf(26, 28, 30)) {
            withSdkInt(api) {
                assertTrue(
                    "API $api (minSdk 26..30) must not require BLUETOOTH_CONNECT/SCAN or POST_NOTIFICATIONS",
                    checkAreAllPermissionsGranted(app)
                )
            }
        }

        // Android 12 (31): BLUETOOTH_SCAN & BLUETOOTH_CONNECT are required, POST_NOTIFICATIONS is not
        withSdkInt(31) {
            assertFalse("API 31 must fail when BLUETOOTH_CONNECT/SCAN are denied", checkAreAllPermissionsGranted(app))
            shadowApp.grantPermissions(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            assertTrue("API 31 must pass once BLE runtime permissions are granted", checkAreAllPermissionsGranted(app))
        }

        // Android 14 (34): POST_NOTIFICATIONS is additionally required
        withSdkInt(34) {
            assertFalse("API 34 must fail when POST_NOTIFICATIONS is denied", checkAreAllPermissionsGranted(app))
            shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            assertTrue("API 34 must pass once all runtime permissions are granted", checkAreAllPermissionsGranted(app))
        }
    }

    @Test
    @Tst("TST-PRO-135.6")
    fun onboardingPermissionSteps_enforceApi26To30VsApi31PlusBoundaries() {
        val shadowApp = Shadows.shadowOf(app)
        setBatteryOptimizationIgnored(true)
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowApp.denyPermissions(
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS
        )

        // Below Q (API 26, 28): background location is implicitly covered by fine location
        for (api in listOf(26, 28)) {
            withSdkInt(api) {
                assertTrue(
                    "API $api background location must default true",
                    checkHasBackgroundLocationPermission(app)
                )
                assertTrue(
                    "API $api LOCATION step must pass with fine location",
                    isStepPermissionGranted(app, OnboardingStep.LOCATION)
                )
                assertTrue(
                    "API $api BLUETOOTH step must not require BLUETOOTH_CONNECT",
                    isStepPermissionGranted(app, OnboardingStep.BLUETOOTH)
                )
                assertTrue(
                    "API $api NOTIFICATION step must not require POST_NOTIFICATIONS",
                    isStepPermissionGranted(app, OnboardingStep.NOTIFICATION)
                )
            }
        }

        // API 30 (Android 11): background location required; BLUETOOTH_CONNECT/POST_NOTIFICATIONS not
        withSdkInt(30) {
            assertFalse(
                "API 30 background location must be checked",
                checkHasBackgroundLocationPermission(app)
            )
            assertFalse(
                "API 30 LOCATION step must wait for ACCESS_BACKGROUND_LOCATION",
                isStepPermissionGranted(app, OnboardingStep.LOCATION)
            )
            shadowApp.grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            assertTrue(
                "API 30 LOCATION step must pass once background location is granted",
                isStepPermissionGranted(app, OnboardingStep.LOCATION)
            )
            assertTrue(
                "API 30 BLUETOOTH step must still pass without BLUETOOTH_CONNECT",
                isStepPermissionGranted(app, OnboardingStep.BLUETOOTH)
            )
        }

        // API 31+: BLUETOOTH step enforces BLUETOOTH_SCAN + BLUETOOTH_CONNECT
        withSdkInt(31) {
            assertFalse(
                "API 31 BLUETOOTH step must fail when BLUETOOTH_CONNECT is denied",
                isStepPermissionGranted(app, OnboardingStep.BLUETOOTH)
            )
            shadowApp.grantPermissions(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            assertTrue(
                "API 31 BLUETOOTH step must pass once granted",
                isStepPermissionGranted(app, OnboardingStep.BLUETOOTH)
            )
        }
    }

    @Test
    @Tst("TST-PRO-135.6")
    fun polarPreScanCoordinator_respectsApi26To30LegacyBlePermissionsVsApi31Plus() {
        val shadowApp = Shadows.shadowOf(app)
        val mockScanner = mockk<BluetoothLeScanner>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            // API 26, 28, 30: BLUETOOTH_ADMIN + ACCESS_FINE_LOCATION permit pre-scan without BLUETOOTH_SCAN/CONNECT
            for (api in listOf(26, 28, 30)) {
                PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
                shadowApp.denyPermissions(
                    Manifest.permission.BLUETOOTH_ADMIN,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
                val coordinator = PolarSearchPreScanCoordinator(
                    context = app,
                    scope = scope,
                    sdkIntProvider = { api },
                    clockMsProvider = { 10_000L }
                ).apply {
                    scannerProvider = { mockScanner }
                }
                val gen = coordinator.armPreScanWatchdog(
                    timeoutMs = 5_000L,
                    shouldArm = { true },
                    onTimeout = { _, _ -> }
                )!!

                assertEquals(
                    "API $api must reject pre-scan when legacy BLUETOOTH_ADMIN/ACCESS_FINE_LOCATION are denied",
                    PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                    coordinator.startPreScan(gen, "AA:BB:CC:DD:EE:FF", "1234ABCD", { _, _ -> }, {})
                )

                shadowApp.grantPermissions(
                    Manifest.permission.BLUETOOTH_ADMIN,
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
                assertEquals(
                    "API $api must allow pre-scan with legacy BLE permissions without BLUETOOTH_SCAN/CONNECT",
                    PolarSearchPreScanCoordinator.StartResult.STARTED,
                    coordinator.startPreScan(gen, "AA:BB:CC:DD:EE:FF", "1234ABCD", { _, _ -> }, {})
                )
                coordinator.cancelWatchdogAndStopScan()
            }

            // API 31: legacy permissions alone are insufficient without BLUETOOTH_SCAN
            PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
            shadowApp.grantPermissions(
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
            shadowApp.denyPermissions(Manifest.permission.BLUETOOTH_SCAN)
            val api31Coord = PolarSearchPreScanCoordinator(
                context = app,
                scope = scope,
                sdkIntProvider = { 31 },
                clockMsProvider = { 20_000L }
            ).apply {
                scannerProvider = { mockScanner }
            }
            val gen31 = api31Coord.armPreScanWatchdog(
                timeoutMs = 5_000L,
                shouldArm = { true },
                onTimeout = { _, _ -> }
            )!!
            assertEquals(
                "API 31 must block pre-scan when BLUETOOTH_SCAN is denied",
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                api31Coord.startPreScan(gen31, "AA:BB:CC:DD:EE:FF", "1234ABCD", { _, _ -> }, {})
            )
            api31Coord.cancelWatchdogOnly()
        } finally {
            scope.cancel()
        }
    }
}
