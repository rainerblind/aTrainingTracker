# Stage 5 Verification Walkthrough: `ATT-9859`

**Ticket**: `ATT-9859` (`5 SP`, `tier-a`, Epic `ATT-166`) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-FIL-064` `[Verified]` | **Tests**: `TST-FIL-064` `[Verified]`  
**Branch**: `feature/ATT-9859` | **Base**: `sprint/2026-11-29_02_Spät` (`80d9c316`) | **Gate 3**: `ATT-9921` (`PASS`) | **Stage 6 Bounce 1/5**: Healed  
**Evidence Bundle**: [`evidence_summary.json`](../test_evidence/tickets/ATT-9859/evidence_summary.json) (`docs/engineering/test_evidence/tickets/ATT-9859/`) | **Localization Parity**: `N/A - 0 string changes`

## 1. Delivered Architecture & Exact LoC Budgets (`REQ-FIL-064.1`–`.4`)
Decomposed the 2,114-LoC legacy ATT-Fused driver pair via strict composition into cohesive controllers behind the unified 3D `AttFusedDevice` facade while preserving 100% legacy shim compatibility ahead of `ATT-9860` / `ATT-9861`:

| Production File (`banalservice/devices/`) | Role & Verified Invariants | LoC (Budget) |
| :--- | :--- | :---: |
| `AttFusedHorizontalController.kt` | 5-state `UnicycleOdometryEkf(recordSnapshots = false)`, `QuaternionGyroProjector`, `WheelCircumferenceCalibrator`, `AttFusedColdStartHelper`, `AttFusedTimestampNormalizer`, lock-free `@Volatile` `currentCarriageMode`/`currentFusedSpeedMps` | `757` (`<= 780`) |
| `AttFusedCarriageCoordinator.kt` | Cohesive carriage/yaw/sport/multisport coordinator (`PhoneCarriageClassifier`, `KinematicSportTypeDiscriminator`, `MultisportTransitionDetector`, 250-ms adaptation, `BANALService` telemetry) | `318` (`<= 800`) |
| `AttFusedCadenceController.kt` | `SmartphoneImuCadenceEstimator`, `cadenceLock`, sport-hint resolution, dynamic `CADENCE`/`STRIDES` sensor preservation | `267` (`<= 300`) |
| `AttFusedVerticalController.kt` | `KinematicAltitudeSlopeEkf`, `BarometricBucketDispersion`, `BarometricAltitudeFilter`, `2.0 m` hysteresis, `ATT-9854` `isActivelyRecording()` + buffered monotonic causal `checkReferenceAltitude(nowMs, maxRefTimestampMs)`, `onAccumulatorsReset()`, `reanchorOnResume()` | `487` (`<= 550`) |
| `AttFusedDemResolver.kt` | Background single-thread `ElevationCacheDatabaseManager` + single-flight `ElevationService` resolver, E5 dedup, `(0.0, 0.0)` / corrupt `0.0 m` seed guards, `REQ-SEN-025.7` seed upgrade, `@Volatile isShutDown` callback gate, non-blocking `shutDown()` | `177` (`<= 180`) |
| `AttFusedDevice.kt` | Unified 3D facade (`managesOwnAltitudeSensor() = true`, no-op `addSensors()`), strictly ONE `TYPE_PRESSURE` listener, shared monotonic clock, vertical fallback when horizontal GNSS sub-toggle OFF, shutdown-guarded lazy `getOrCreateDemResolver()`, axis-partitioned sensor lifecycle (`LocationUnavailable()` preservation & zero-leak no-GPS `shutDown()`), 3-level lock order (`this -> horizontal -> vertical`), injectable `autoStartScheduler`/`demResolver`/clock hooks | `479` (`<= 480`) |
| `AttFusedDeviceHardwareHelper.kt` | Shared DRY Android HAL, `AttFusedHardwareBinder`, `VerticalSensorBundle`, and `CadenceSensorHostAdapter` | `494` (`<= 800`) |
| `SpeedAndLocationDevice_ATTFused.kt` | Delegating legacy horizontal shim (`1,498 -> 402` LoC) binding `::elapsedRealtimeNanos`/`::currentTimeMillis` & `this` as `SensorEventListener`, 100% preserved API & test hooks | `402` (`<= 420`) |
| `AltitudeAndSlopeDevice_ATTFused.kt` | Delegating legacy vertical shim (`616 -> 253` LoC) keeping wall-clock polling, companion constants, & test hooks | `253` (`<= 260`) |
| `AttFusedPreferences.kt` / `AttFusedAltitudePreferences.kt` | Persistent `KEY_POSITION_FUSION_ENABLED` / `KEY_ALTITUDE_FUSION_ENABLED` (default `true`) + pairing-free `isDirect*Available()` / `getDirectEffectiveState()` (`ContextCompat.checkSelfPermission`), preserving legacy pairing guards | `115` (`<= 140`) / `178` (`<= 190`) |
| `SpeedAndLocationDevice.java` | `protected boolean managesOwnAltitudeSensor()` guarding `addSensors()` & `onNewLocation()` + null-safe `mLapDistanceSensor` | `887` (`<= 890`) |

- **Living Docs Synced**: `docs/architecture.md` (`v1.0.67`), `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.6`), `docs/requirements/req_tracking_cockpit_part3.md` (`v1.0.111`), `docs/tests/tst_tracking_cockpit_part2.md` (`v1.0.120`), `docs/requirements.md`, `docs/tests.md`.
- **Scope Hygiene**: `0` DB migrations, `0` UI/string edits, `0` edits to `DeviceType`/`DeviceManager`/`MySensorManager`/`BANALService`/`ANT-Android-SDKs`.

## 2. Verification Summary (`TST-FIL-064.1`–`.4`, Incl. Stage 6 Bounce 1/5 Heal)
- **Stage 6 Bounce 1/5 Fixes Verified**:
  - Finding 1: `AttFusedDevice.handleLocationWithHorizontal()` falls back to `handleLocationVerticalOnly()` when horizontal GNSS sub-toggle is OFF (`processLocation() == null`) & `isAltitudeFusionEnabled` (`AttFusedDeviceTest#positionEnabledWithGnssSubToggleOffStillAnchorsVerticalDemAndGps`).
  - Finding 2: `AttFusedDevice.getOrCreateDemResolver()` checks `mIsShuttingDown` under `synchronized(this)` and instantiates lazily, preventing post-shutdown executor leaks (`AttFusedDeviceTest#lateLocationOrResolverAccessAfterShutDownNeverCreatesDemResolverOrExecutor`).
- **Targeted Tier-1 + Contract Verification** (`--verify-warm --ref feature/ATT-9859`):
  - `:app:pmdMain` **PASS** (`0` issues); `:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` **PASS** (`0` new compiler warnings).
  - **New `TST-FIL-064` Suites (`20/20` PASS)**: `AttFusedDeviceTest` (`9/9`), `AttFusedDemResolverTest` (`6/6`), `AttFusedMasterTogglesTest` (`5/5`).
  - **Legacy, Guard, EKF, Replay, NFR & Contract Parity (`100%` PASS)**: `SpeedAndLocationDevice_ATTFusedTest`, `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest`, `AltitudeAndSlopeDevice_ATTFusedTest`, `EditDeviceDialogGuardsTest`, `EditDeviceDialogAltitudeGuardsTest`, `SportSpeedPriorsLoaderTest`, `MeasuredNfrBenchmarkTest`, `UnicycleOdometryEkfTest`, `KinematicAltitudeSlopeEkfTest`, `PhoneCarriageClassifierTest`, `OfflineTelemetryReplayHarnessTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`.
- **Automated Gate (`auto_gate.py --ticket ATT-9859 --tier tier-a --base-ref sprint/2026-11-29_02_Spät --reuse-junit-xmls --write-bundle --advance-jira`)**: `PASS` (`0` added Detekt findings, `check_loc_budgets` PASS, `verify_requirement_governance.py` exit `0`, SHA-256 evidence bundle committed under `docs/engineering/test_evidence/tickets/ATT-9859/`).
- **Non-UI Headless Refactor**: Zero UI/layout/composable/string changes (`Rule 8.5` screenshot gate N/A). Ready for Anthropic Claude Stage 6 Pass 2 Cold Review on `feature/ATT-9859`.
