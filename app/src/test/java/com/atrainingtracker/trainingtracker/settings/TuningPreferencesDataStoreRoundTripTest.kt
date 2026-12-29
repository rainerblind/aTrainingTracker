/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldVariant
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontFamily
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontWeight
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Round-trip persistence, [BoundedPref], dependent clamp, and legacy fallback/mirror
 * characterization tests for [TuningPreferencesDataStore] (REQ-SET-121 / TST-SET-123).
 */
// Linked test specs: TST-SET-123, TST-SET-123.1, TST-SET-123.2, TST-SET-123.3
@OptIn(ExperimentalCoroutinesApi::class)
class TuningPreferencesDataStoreRoundTripTest {

    private fun TestScope.createStore(
        backing: InMemoryPreferencesDataStore = InMemoryPreferencesDataStore()
    ): Pair<TuningPreferencesDataStore, InMemoryPreferencesDataStore> {
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        val store = TuningPreferencesDataStore.createForTesting(
            context = mockContext,
            testScope = backgroundScope,
            dataStoreOverride = backing
        )
        return store to backing
    }

    /**
     * TST-SET-123.1: Verifies that saveTuningConfig persists all non-derived, non-hardcoded fields
     * of TuningConfig (including the 4 Auto-Pause keys) and tuningConfigFlow emits an equal snapshot
     * verified across every backing field via reflection.
     */
    @Test
    fun saveTuningConfig_roundTripsAllPersistedFieldsIncluding4AutoPauseKeys_TST_SET_123_1() =
        runTest(UnconfinedTestDispatcher()) {
            val (store, _) = createStore()
            val defaults = TuningConfig()

            val custom = TuningConfig(
                elevationXAxisDomain = ProfileXAxisDomain.TIME,
                telemetryXAxisDomain = ProfileXAxisDomain.DISTANCE,
                cockpitFontFamily = CockpitFontFamily.MONOSPACE,
                cockpitFontWeight = CockpitFontWeight.BOLD,
                sensorFieldVariant = SensorFieldVariant.ELEVATED_CARDS,
                fullDimFactor = 0.15f,
                mediumDimFactor = 0.70f,
                slopeFlatThreshold = 3.5f,
                slopeSteepThreshold = 9.0f,
                wakeupDurationSec = 30,
                downwardDelaySec = 7,
                gpsAccuracyThresholdMeters = 120.0f,
                altitudeFilterWindowSec = 42,
                slopeMinSpeedMps = 1.2f,
                postWorkoutErtsSmoothingEnabled = true,
                rawSensorRetentionPolicy = RawSensorRetentionPolicy.DAYS_7,
                recordSmartphoneRawTelemetryEnabled = true,
                paceCeilingMinKm = 4.5f,
                showLiveClimbs = false,
                climbMinLengthMeters = 800.0f,
                climbMinGradientPercent = 4.5f,
                climbScoringFormula = ClimbScoringFormula.STRAVA_GARMIN,
                turnPromptsEnabled = false,
                turnAudioAlertsEnabled = false,
                turnCueCountdownDistanceMeters = 180.0f,
                offRouteCorridorThresholdMeters = 90.0f,
                sensorFieldCornerRadius = 12.0f,
                sensorFieldBorderThickness = 2.5f,
                sensorFieldBorderContrast = 0.65f,
                routeSelectionRadiusKm = 4.5f,
                navigationCueTransparency = 0.75f,
                navigationCueDismissDurationSec = 8,
                elevationSmoothingSigmaMeters = 33.0f,
                // mapFollowMe* are permanently hardcoded per REQ-MAP-050
                suppressAntMissingAdapterDialog = true,
                autoFollowUniqueRouteEnabled = false,
                clusterTolEndpoints = 320.0f,
                clusterTolApex = 250.0f,
                clusterTolDistance = 0.12f,
                clusterTolAltitudePos = 180.0f,
                clusterUseSportType = false,
                clusterUseAltitudePos = false,
                clusterScoreThreshold = 1.9f,
                askOnNewClusterDuringImport = true,
                knownLocationsMinStarts = 8,
                autoPauseBikeEnabled = false,
                autoPauseRunEnabled = true,
                autoPauseOtherEnabled = true,
                startInAutoPauseEnabled = true,
                autoPauseBikeSpeedThreshold = 5,
                autoPauseBikeDebounceSec = 6,
                autoPauseBikeResumeDebounceSec = 7,
                autoPauseRunSpeedThreshold = 4,
                autoPauseRunDebounceSec = 9,
                autoPauseRunResumeDebounceSec = 11,
                autoPauseOtherSpeedThreshold = 3,
                autoPauseOtherDebounceSec = 19,
                autoPauseOtherResumeDebounceSec = 23,
                // Derived legacy Auto-Pause fields match Bike values
                autoPauseSpeedThresholdKmh = 5.0f,
                autoPauseDebounceSec = 6,
                enableCogganPowerMetrics = false,
                showCogganPowerInWorkoutSummary = false,
                enablePmcModel = true,
                enableAerobicEfficiencyModel = true,
                showAerobicEfficiencyInWorkoutSummary = false,
                enableCriticalPowerModel = true,
                showCriticalPowerInWorkoutSummary = false,
                enableCardioPowerDynamics = true,
                showCardioPowerInWorkoutSummary = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = false,
                sleepInputMode = SleepInputMode.DURATION_SLIDER,
                enableMorningEnergy = false,
                enableMuscleSoreness = true,
                enableContextTags = true,
                showMorningCheckOnStartScreen = false,
                morningCheckCutoffHour = 10,
                dfaA1ThresholdT1 = 0.95f,
                dfaA1ThresholdT2 = 0.65f,
                hrvArtifactGateThresholdPercent = 4.0f,
                radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
                radarEdgeSide = RadarEdgeSide.LEFT,
                radarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                radarAudioAlertMode = RadarAudioAlertMode.FAST_ONLY,
                radarAlertVolume = 55,
                radarSpeakerBoost = false,
                radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
                radarHapticAlert = false,
                radarLightDefaultMode = RadarLightMode.PELOTON,
                radarLightControlMode = RadarLightControlMode.MANUAL,
                radarHardwareThreatFlashInOff = true,
                radarHardwareThreatFlashInAuto = true,
                radarHardwareThreatFlashInFixed = false,
                radarBrakeLightEnabled = false,
                radarPelotonAudioSync = false,
                radarSmartUrbanMute = true,
                radarSpatialAudioEnabled = false,
                radarSpeedPitchModulation = false,
                radarTrafficOrientation = RadarTrafficOrientation.LEFT_HAND,
                radarLaneChangeTickEnabled = false,
                radarClosePassThresholdM = 2.0f,
                defaultPoolLengthMeters = 50.0f,
                defaultPoolLengthUnit = PoolLengthUnit.YARDS,
                carDrivingReminderEnabled = false,
                carDrivingReminderAudioEnabled = false,
                showStepLength = false,
                showVerticalOscillation = false,
                showGroundContactTime = true,
                showVerticalRatio = true,
                showGroundContactBalance = true
            )

            // Guard against future TuningConfig additions silently falling back to defaults in tests
            val excludedFromDiffCheck = setOf(
                "mapFollowMeInitialZoom",
                "mapFollowMeSpeedZoomEnabled",
                "mapFollowMeCruisingZoom",
                "mapFollowMeTiltAngle",
                "mapFollowMeLookaheadPaddingPercent",
                "mapFollowMeSpeedSmoothingAlpha",
                "mapFollowMeBearingSmoothingAlpha",
                "autoPauseSpeedThresholdKmh",
                "autoPauseDebounceSec"
            )
            val fields = TuningConfig::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
            assertEquals("Expected all 116 TuningConfig backing fields to be inspected", 116, fields.size)
            for (field in fields) {
                field.isAccessible = true
                if (field.name !in excludedFromDiffCheck) {
                    assertNotEquals(
                        "Test fixture field '${field.name}' must differ from TuningConfig() default",
                        field.get(defaults),
                        field.get(custom)
                    )
                }
            }

            store.saveTuningConfig(custom)
            val reloaded = store.tuningConfigFlow.first()

            for (field in fields) {
                field.isAccessible = true
                assertEquals(
                    "Round-trip mismatch on TuningConfig.${field.name}",
                    field.get(custom),
                    field.get(reloaded)
                )
            }
            assertEquals(custom, reloaded)
        }

    /**
     * TST-SET-123.2: Verifies BoundedPref descriptors, dependent clamps, 0 -> DEFAULT rule,
     * DFA a1 threshold gap invariant, and legacy key fallbacks/mirrors preserve exact behavior.
     */
    @Test
    fun boundedPref_dependentClampsZeroRuleAndLegacyMirrors_preserveExactBehavior_TST_SET_123_2() =
        runTest(UnconfinedTestDispatcher()) {
            val backing = InMemoryPreferencesDataStore(
                preferencesOf(
                    TuningPreferencesDataStore.KEY_FULL_DIM_FACTOR to 0.45f,
                    TuningPreferencesDataStore.KEY_MEDIUM_DIM_FACTOR to 0.30f, // < fullDim -> clamps >= 0.45f
                    TuningPreferencesDataStore.KEY_SLOPE_FLAT to 4.5f,
                    TuningPreferencesDataStore.KEY_SLOPE_STEEP to 3.0f, // < slopeFlat -> clamps >= 4.5f
                    TuningPreferencesDataStore.KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC to 0, // 0 -> DEFAULT (4)
                    TuningPreferencesDataStore.KEY_RADAR_ALERT_VOLUME to 200, // > 100 -> 100
                    TuningPreferencesDataStore.KEY_PROFILE_X_AXIS_DOMAIN to ProfileXAxisDomain.TIME.name,
                    TuningPreferencesDataStore.KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH to 4.2f,
                    TuningPreferencesDataStore.KEY_AUTO_PAUSE_DEBOUNCE_SEC to 9
                )
            )
            val (store, _) = createStore(backing)

            val fromLegacyRead = store.tuningConfigFlow.first()
            assertEquals(0.45f, fromLegacyRead.fullDimFactor, 0.0001f)
            assertEquals(0.45f, fromLegacyRead.mediumDimFactor, 0.0001f)
            assertEquals(4.5f, fromLegacyRead.slopeFlatThreshold, 0.0001f)
            assertEquals(4.5f, fromLegacyRead.slopeSteepThreshold, 0.0001f)
            assertEquals(TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC, fromLegacyRead.navigationCueDismissDurationSec)
            assertEquals(100, fromLegacyRead.radarAlertVolume)
            assertEquals(ProfileXAxisDomain.TIME, fromLegacyRead.elevationXAxisDomain)
            // Legacy auto-pause fallback + debounce clamp (bike max = 20, run max = 20, other max = 60)
            assertEquals(4, fromLegacyRead.autoPauseBikeSpeedThreshold)
            assertEquals(9, fromLegacyRead.autoPauseBikeDebounceSec)

            // Write out-of-range + inverted dependent values through saveTuningConfig
            store.saveTuningConfig(
                TuningConfig(
                    fullDimFactor = 0.48f,
                    mediumDimFactor = 0.25f,
                    slopeFlatThreshold = 4.0f,
                    slopeSteepThreshold = 2.0f,
                    navigationCueDismissDurationSec = 0,
                    dfaA1ThresholdT1 = 0.60f,
                    dfaA1ThresholdT2 = 0.60f, // violates 0.05f gap -> T1 bumped to 0.65f
                    autoPauseBikeResumeDebounceSec = 99, // max 20
                    autoPauseRunResumeDebounceSec = 0, // min 1
                    autoPauseOtherResumeDebounceSec = 999 // max 60
                )
            )
            val saved = store.tuningConfigFlow.first()
            assertEquals(0.48f, saved.fullDimFactor, 0.0001f)
            assertEquals(0.48f, saved.mediumDimFactor, 0.0001f)
            assertEquals(4.0f, saved.slopeFlatThreshold, 0.0001f)
            assertEquals(4.0f, saved.slopeSteepThreshold, 0.0001f)
            assertEquals(TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC, saved.navigationCueDismissDurationSec)
            assertEquals(0.65f, saved.dfaA1ThresholdT1, 0.0001f)
            assertEquals(0.60f, saved.dfaA1ThresholdT2, 0.0001f)
            assertEquals(20, saved.autoPauseBikeResumeDebounceSec)
            assertEquals(1, saved.autoPauseRunResumeDebounceSec)
            assertEquals(60, saved.autoPauseOtherResumeDebounceSec)

            // Verify single-setter legacy mirrors & clamps
            store.updateAutoPauseBikeSpeedThreshold(5)
            store.updateAutoPauseBikeDebounceSec(12)
            store.updateNavigationCueDismissDurationSec(0)
            val prefsAfter = backing.data.first()
            assertEquals(5.0f, prefsAfter[TuningPreferencesDataStore.KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH] ?: -1f, 0.0001f)
            assertEquals(12, prefsAfter[TuningPreferencesDataStore.KEY_AUTO_PAUSE_DEBOUNCE_SEC])
            assertEquals(
                TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC,
                prefsAfter[TuningPreferencesDataStore.KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC]
            )
        }

    /**
     * TST-SET-123.3: Verifies BoundedPref utility contract directly and confirms TuningPreferencesDataStore
     * retains a non-public constructor.
     */
    @Test
    fun boundedPref_contractAndPrivateConstructor_verified_TST_SET_123_3() {
        val intPref = BoundedPref(TuningPreferencesDataStore.KEY_MORNING_CHECK_CUTOFF_HOUR, 8, 6, 11)
        assertEquals(6, intPref.clamp(2))
        assertEquals(11, intPref.clamp(20))
        assertEquals(9, intPref.clamp(9))
        assertEquals(8, intPref.read(preferencesOf()))
        assertEquals(11, intPref.read(preferencesOf(TuningPreferencesDataStore.KEY_MORNING_CHECK_CUTOFF_HOUR to 99)))

        val publicCtors = TuningPreferencesDataStore::class.java.declaredConstructors.filter {
            !it.isSynthetic && Modifier.isPublic(it.modifiers)
        }
        assertTrue("TuningPreferencesDataStore must keep non-public constructors", publicCtors.isEmpty())
    }

    /**
     * TST-TRK-062.5 / ATT-9815: Verifies lossless upgrade migration from legacy KEY_RADAR_EDGE_SIDE = "FULL_SCREEN"
     * to RadarOverlayMode.SMART_OVERLAY + RadarEdgeSide.RIGHT, and independent persistence of overlayMode and edgeSide.
     */
    @Test
    fun radarOverlayMode_migratesLegacyFullScreenAndPersistsIndependentEdgeSide() = runTest(UnconfinedTestDispatcher()) {
        val backing = InMemoryPreferencesDataStore(
            preferencesOf(TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE to RadarEdgeSide.FULL_SCREEN.name)
        )
        val (store, _) = createStore(backing)

        val migrated = store.tuningConfigFlow.first()
        assertEquals(RadarOverlayMode.SMART_OVERLAY, migrated.radarOverlayMode)
        assertEquals(RadarEdgeSide.RIGHT, migrated.radarEdgeSide)

        // Switching edge to LEFT keeps SMART_OVERLAY active
        store.updateRadarEdgeSide(RadarEdgeSide.LEFT)
        val afterEdgeSwitch = store.tuningConfigFlow.first()
        assertEquals(RadarOverlayMode.SMART_OVERLAY, afterEdgeSwitch.radarOverlayMode)
        assertEquals(RadarEdgeSide.LEFT, afterEdgeSwitch.radarEdgeSide)

        // Switching mode to COMPACT_STRIP preserves LEFT edge preference
        store.updateRadarOverlayMode(RadarOverlayMode.COMPACT_STRIP)
        val afterModeSwitch = store.tuningConfigFlow.first()
        assertEquals(RadarOverlayMode.COMPACT_STRIP, afterModeSwitch.radarOverlayMode)
        assertEquals(RadarEdgeSide.LEFT, afterModeSwitch.radarEdgeSide)
    }

    /**
     * Regression test (ATT-9815 Stage 6): When an external DataStore edit occurs while an `editAndSync`
     * mutation is in flight (`activeEdits > 0`), `init`'s collector must flag `pendingCollectResync` so
     * `editAndSync`'s `finally` block re-syncs `_tuningConfigStateFlow` / `getTuningConfig()` without
     * losing the concurrent edit or livelocking.
     */
    @Test
    fun editAndSync_interleavedExternalEdit_resyncsCachedConfigWithoutStaleLoss() = runTest(UnconfinedTestDispatcher()) {
        val delegate = InMemoryPreferencesDataStore(preferencesOf())
        var injectInterleavedEdit = false
        val interleavedDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> get() = delegate.data
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                val updated = delegate.updateData(transform)
                if (injectInterleavedEdit) {
                    injectInterleavedEdit = false
                    // Simulate a concurrent external `dataStore.edit` firing while `activeEdits > 0`
                    // (after `editAndSync` captures `updated`, before `editAndSync` decrements `activeEdits`).
                    delegate.updateData { current ->
                        current.toMutablePreferences().apply {
                            this[TuningPreferencesDataStore.KEY_ENABLE_COGGAN_POWER_METRICS] = true
                        }.toPreferences()
                    }
                }
                return updated
            }
        }
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        val store = TuningPreferencesDataStore.createForTesting(
            context = mockContext,
            testScope = backgroundScope,
            dataStoreOverride = interleavedDataStore
        )

        injectInterleavedEdit = true
        store.updateRadarOverlayMode(RadarOverlayMode.SMART_OVERLAY)

        val cached = store.getTuningConfig()
        assertEquals(RadarOverlayMode.SMART_OVERLAY, cached.radarOverlayMode)
        assertTrue(
            "Interleaved external dataStore.edit during editAndSync must be reflected in cached TuningConfig",
            cached.enableCogganPowerMetrics
        )
        assertTrue(
            "Interleaved external dataStore.edit during editAndSync must be reflected in tuningConfigStateFlow",
            store.tuningConfigStateFlow.value.enableCogganPowerMetrics
        )
    }

    /**
     * TST-TRK-062.5 / REQ-TRK-062.5.1 (ATT-10655): Verifies legacy persisted `tuning_radar_clear_mode`
     * values (`"SLIM_RAIL"`, `"BADGE_ONLY"`) from upgraded installations or `.attbackup` restores
     * load cleanly without exception, are purged by [TuningPreferencesDataStore.createPreferencesMigration],
     * and are removed on [TuningPreferencesDataStore.resetToDefaults], while `RadarClearMode` is retired.
     */
    @Test
    @Tst("TST-TRK-062.5")
    fun legacyRadarClearModeKey_ignoredOnReadPurgedByMigrationAndFactoryReset_tstTrk062_5() =
        runTest(UnconfinedTestDispatcher()) {
            val legacyClearModeKey = stringPreferencesKey("tuning_radar_clear_mode")
            val migration = TuningPreferencesDataStore.createPreferencesMigration(
                context = null,
                sharedPreferencesProvider = { null }
            )

            for (legacyValue in listOf("SLIM_RAIL", "BADGE_ONLY", "AUTO_HIDE_3S")) {
                val legacyPrefs = preferencesOf(
                    legacyClearModeKey to legacyValue,
                    TuningPreferencesDataStore.KEY_RADAR_OVERLAY_MODE to RadarOverlayMode.COMPACT_STRIP.name,
                    TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE to RadarEdgeSide.LEFT.name
                )
                val (store, backing) = createStore(InMemoryPreferencesDataStore(legacyPrefs))

                // 1. Direct read (e.g., pre-migration or restored .attbackup) ignores legacy key cleanly
                val loaded = store.tuningConfigFlow.first()
                assertEquals(RadarOverlayMode.COMPACT_STRIP, loaded.radarOverlayMode)
                assertEquals(RadarEdgeSide.LEFT, loaded.radarEdgeSide)

                // 2. One-time DataMigration detects and purges legacy key while preserving sibling radar prefs
                assertTrue(
                    "Migration must trigger when legacy $legacyValue is persisted",
                    migration.shouldMigrate(legacyPrefs)
                )
                val migrated = migration.migrate(legacyPrefs)
                assertFalse(
                    "Migrated preferences must not retain legacy tuning_radar_clear_mode ($legacyValue)",
                    migrated.contains(legacyClearModeKey)
                )
                assertEquals(RadarEdgeSide.LEFT.name, migrated[TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE])
                assertFalse(
                    "Migration must not re-trigger once legacy key is purged",
                    migration.shouldMigrate(migrated)
                )

                // 3. Factory reset explicitly removes legacy key even if migration had not yet run
                store.resetToDefaults()
                val afterReset = backing.data.first()
                assertFalse(
                    "resetToDefaults() must purge legacy tuning_radar_clear_mode ($legacyValue)",
                    afterReset.contains(legacyClearModeKey)
                )
            }

            // 4. Retired RadarClearMode enum must no longer exist on the classpath
            val classFound = try {
                Class.forName("com.atrainingtracker.trainingtracker.settings.RadarClearMode")
                true
            } catch (_: ClassNotFoundException) {
                false
            }
            assertFalse("Retired RadarClearMode enum must be completely removed", classFound)
        }

    /**
     * TST-TRK-098.1 / REQ-TRK-062.5.1 / REQ-TRK-098.1 (ATT-10654): Verifies legacy persisted
     * `tuning_radar_full_screen_marker_style` values (`"COMPACT_BADGE"`, `"TOP_DOWN_VEHICLES"`)
     * from upgraded devices or restored `.attbackup` archives load cleanly without exception, are
     * purged by `createPreferencesMigration()`, `saveTuningConfig()`, and `resetToDefaults()`, and
     * the retired `RadarFullScreenMarkerStyle` enum is completely absent from the classpath.
     */
    @Test
    @Tst("TST-TRK-098.1")
    fun legacyRadarFullScreenMarkerStyleKey_ignoredOnReadPurgedByMigrationSaveAndReset_tstTrk098_1() =
        runTest(UnconfinedTestDispatcher()) {
            val legacyStyleKey = TuningPreferencesDataStore.LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE
            val migration = TuningPreferencesDataStore.createPreferencesMigration(
                context = null,
                sharedPreferencesProvider = { null }
            )

            for (legacyValue in listOf("COMPACT_BADGE", "TOP_DOWN_VEHICLES", "UNKNOWN_LEGACY_STYLE")) {
                val legacyPrefs = preferencesOf(
                    TuningPreferencesDataStore.KEY_RADAR_OVERLAY_MODE to RadarOverlayMode.SMART_OVERLAY.name,
                    TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE to RadarEdgeSide.LEFT.name,
                    legacyStyleKey to legacyValue
                )
                val backing = InMemoryPreferencesDataStore(legacyPrefs)
                val (store, _) = createStore(backing)

                // 1. Direct read ignores legacy key without throwing and preserves sibling radar preferences
                val loaded = store.tuningConfigFlow.first()
                assertEquals(RadarOverlayMode.SMART_OVERLAY, loaded.radarOverlayMode)
                assertEquals(RadarEdgeSide.LEFT, loaded.radarEdgeSide)

                // 2. One-time DataMigration detects and purges legacy key while preserving sibling radar prefs
                assertTrue(
                    "Migration must trigger when legacy $legacyValue is persisted",
                    migration.shouldMigrate(legacyPrefs)
                )
                val migrated = migration.migrate(legacyPrefs)
                assertFalse(
                    "Migrated preferences must not retain legacy tuning_radar_full_screen_marker_style ($legacyValue)",
                    migrated.contains(legacyStyleKey)
                )
                assertEquals(RadarOverlayMode.SMART_OVERLAY.name, migrated[TuningPreferencesDataStore.KEY_RADAR_OVERLAY_MODE])
                assertEquals(RadarEdgeSide.LEFT.name, migrated[TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE])
                assertFalse(
                    "Migration must not re-trigger once legacy key is purged",
                    migration.shouldMigrate(migrated)
                )

                // 3. saveTuningConfig() purges legacy key even if migration had not yet run
                store.saveTuningConfig(loaded)
                val afterSave = backing.data.first()
                assertFalse(
                    "saveTuningConfig() must purge legacy tuning_radar_full_screen_marker_style ($legacyValue)",
                    afterSave.contains(legacyStyleKey)
                )

                // 4. Factory reset explicitly removes legacy key even when re-seeded directly (e.g. .attbackup restore)
                val backingForReset = InMemoryPreferencesDataStore(legacyPrefs)
                val (storeForReset, _) = createStore(backingForReset)
                storeForReset.resetToDefaults()
                val afterReset = backingForReset.data.first()
                assertFalse(
                    "resetToDefaults() must purge legacy tuning_radar_full_screen_marker_style ($legacyValue)",
                    afterReset.contains(legacyStyleKey)
                )
            }

            // 5. Retired RadarFullScreenMarkerStyle enum must no longer exist on the classpath
            val classFound = try {
                Class.forName("com.atrainingtracker.trainingtracker.settings.RadarFullScreenMarkerStyle")
                true
            } catch (_: ClassNotFoundException) {
                false
            }
            assertFalse("Retired RadarFullScreenMarkerStyle enum must be completely removed", classFound)
        }

    /**
     * TST-TRK-098.1 / REQ-TRK-062.5.1 (ATT-10692, AC-1 & AC-2):
     * Fresh install with empty preferences defaults to SMART_OVERLAY + TOP_DOWN_VEHICLES,
     * existing user's explicit COMPACT_STRIP preference is strictly preserved,
     * RadarSmartOverlayVehicleStyle persists under dedicated key with safeEnumValueOf fallback,
     * and legacy COMPACT_BADGE never resurfaces.
     */
    @Test
    @Tst("TST-TRK-098.1")
    fun freshInstallDefaultsSmartOverlayTopDown_preservesExplicitCompactStripAndRetroStyle_tstTrk098_1() =
        runTest(UnconfinedTestDispatcher()) {
            // 1. Fresh install (empty DataStore) -> SMART_OVERLAY + TOP_DOWN_VEHICLES
            val (freshStore, _) = createStore(InMemoryPreferencesDataStore(preferencesOf()))
            val freshConfig = freshStore.tuningConfigFlow.first()
            assertEquals(RadarOverlayMode.SMART_OVERLAY, freshConfig.radarOverlayMode)
            assertEquals(RadarOverlayMode.SMART_OVERLAY, freshStore.radarOverlayModeFlow.first())
            assertEquals(RadarEdgeSide.RIGHT, freshConfig.radarEdgeSide)
            assertEquals(RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES, freshConfig.radarSmartOverlayVehicleStyle)
            assertEquals(
                RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
                freshStore.radarSmartOverlayVehicleStyleFlow.first()
            )

            // 2. Existing user who explicitly saved COMPACT_STRIP keeps COMPACT_STRIP
            val existingPrefs = preferencesOf(
                TuningPreferencesDataStore.KEY_RADAR_OVERLAY_MODE to RadarOverlayMode.COMPACT_STRIP.name,
                TuningPreferencesDataStore.KEY_RADAR_EDGE_SIDE to RadarEdgeSide.LEFT.name,
                TuningPreferencesDataStore.LEGACY_KEY_RADAR_FULL_SCREEN_MARKER_STYLE to "COMPACT_BADGE"
            )
            val (upgradeStore, _) = createStore(InMemoryPreferencesDataStore(existingPrefs))
            val upgraded = upgradeStore.tuningConfigFlow.first()
            assertEquals(RadarOverlayMode.COMPACT_STRIP, upgraded.radarOverlayMode)
            assertEquals(RadarEdgeSide.LEFT, upgraded.radarEdgeSide)
            assertEquals(
                "Legacy COMPACT_BADGE must never override TOP_DOWN_VEHICLES default",
                RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
                upgraded.radarSmartOverlayVehicleStyle
            )

            // 3. Dedicated RadarSmartOverlayVehicleStyle persistence & safeEnumValueOf fallback
            freshStore.updateRadarSmartOverlayVehicleStyle(RadarSmartOverlayVehicleStyle.RETRO_PIXEL)
            assertEquals(
                RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                freshStore.radarSmartOverlayVehicleStyleFlow.first()
            )
            assertEquals(
                RadarSmartOverlayVehicleStyle.RETRO_PIXEL,
                freshStore.tuningConfigFlow.first().radarSmartOverlayVehicleStyle
            )

            val corruptStylePrefs = preferencesOf(
                TuningPreferencesDataStore.KEY_RADAR_SMART_OVERLAY_VEHICLE_STYLE to "COMPACT_BADGE"
            )
            val (corruptStore, _) = createStore(InMemoryPreferencesDataStore(corruptStylePrefs))
            assertEquals(
                "Unknown/retired style string must safely deserialize to TOP_DOWN_VEHICLES",
                RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES,
                corruptStore.radarSmartOverlayVehicleStyleFlow.first()
            )
        }
}
