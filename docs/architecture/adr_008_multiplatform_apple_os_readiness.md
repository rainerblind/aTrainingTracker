# ADR-008: Multiplatform & Apple OS Readiness — Shared Core vs. Platform Adapter Boundary

- **Document ID**: `DOC-ARC-ADR008`
- **Version**: 1.0.0
- **Status**: Reviewed
- **Approver**: Pending PO Sign-Off
- **Deciders**: Architecture Board, Product Owner (Pending Sign-Off)
- **Date**: 2027-01-01
- **Target Release**: `5.1.0` (Active Sprint: `2027-01-01_01_Früh`)
- **Parent Epic**: [ATT-431](https://issue-tracker/ATT-431) (*Clean Code*)
- **Ticket**: [ATT-11105](https://issue-tracker/ATT-11105)
- **Requirement Mapping**: `REQ-PRO-116` (`REQ-PRO-116.1`, `REQ-PRO-116.2`), `REQ-ARC-005`, `REQ-PRO-050`, `REQ-BLD-004`
- **Test Mapping**: `TST-PRO-116` (`TST-PRO-116.1`, `TST-PRO-116.2`), `AdrCompletenessContractTest`, `ArchitectureConformanceContractTest`

---

## 1. Context & Problem Statement

On the long-term product roadmap, `aTrainingTracker` targets Apple OS (iOS and watchOS) by replacing only low-level platform adapters while reusing the vast majority of its field-validated scientific calculators, DSP/sensor-fusion engines, domain state machines, reactive repositories, ViewModels, and declarative Jetpack Compose UI and Canvas charts through Kotlin Multiplatform (KMP) and Compose Multiplatform.

The current ASPICE SWE.2 architecture (`docs/architecture.md`) already separates six distinct layers and has established strong decoupling precedents:
- **Pure-Kotlin Domain & Scientific Engines**: Physiology (`PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `MmpDensityCalculator`, `HrvRmssdCalculator`), odometry/EKF/ERTS/DSP (`UnicycleOdometryEkf`, `ExtendedRtsOdometrySmoother`, `KinematicAltitudeSlopeEkf`, `ImuCadenceDsp`, `AttFusedStepLengthEstimator`), spatial/climb math (`GeoMath`, `PolylineProgressTracker`, `ClimbDetector`), session/lap state machines (`AutoPauseManager`, `NonCausalAutoPauseController`, `PostWorkoutFinalizer`, `MultisportLapCoordinator`), and streaming parsers/writers (`WorkoutParser`, `FitFileWriter`, `TCXFileWriter`).
- **Repository & DAO Encapsulation (`REQ-DAT-055`, `REQ-DAT-057`)**: Domain repositories (`WorkoutRepository`, `PeriodsRepository`, `BANALServiceRepository`) sit behind clean port/DAO boundaries (`ClusterWorkoutDataPort`, `SportingJourneyDataPorts`, `WorkoutSummariesRepositoryDao`, `WorkoutSamplesRepositoryDao`) with zero upward database-to-UI dependencies (`ArchitectureConformanceContractTest`).
- **Platform Flavor Isolation (`REQ-BLD-004`, `ATT-10819`)**: Dual `play` vs. `opensource` Gradle flavors already isolate proprietary platform SDKs behind shared interfaces and flavor-specific adapters (`SupporterBillingOfferProvider`, `SupporterBillingClient`, `PlayInAppReviewLauncher`, `FlavorCrashReporter`, `GoogleDriveAuthManager`, `SpeedAndLocationDevice_GoogleFused`).

However, without an explicit Architecture Decision Record and pragmatic day-to-day portability standards, new features risk introducing avoidable Android and Google Mobile Services lock-in into shared code (for example, leaking `android.content.Context`, `com.atrainingtracker.R` `@StringRes Int` IDs, or `com.google.android.gms.maps.model.LatLng` into domain/repository/ViewModel signatures, as seen historically in legacy `PathPoint`). At the same time, converting the Android Gradle build to a KMP multi-module project prematurely would disrupt daily Android delivery velocity before an Apple OS release milestone is scheduled.

---

## 2. Decision Drivers & Evaluated Alternatives

Key selection criteria:
1. **Maximize Long-Term Scientific & UI Reuse**: Preserve ~40k+ LOC of validated EKF/ERTS/DSP/physiology/spatial algorithms and Compose UI/chart code without maintaining diverging platform rewrites.
2. **Zero Disruption to Current Android Velocity**: Avoid premature KMP Gradle plugin churn, Xcode/CocoaPods/SwiftPM CI complexity, and speculative refactoring of untouched legacy code.
3. **Immediate Android Engineering Synergy**: Reinforce pure-JVM unit testability (`docs/coding_standards.md` §5.4a, `Rule 8.10.4`) and F-Droid (`opensource` flavor, `REQ-BLD-004`) decoupling today.
4. **Strict Harmony with `ADR-001`**: Preserve the PO-approved `Keep` strategy on legacy Java core services, BLE/ANT+ RF drivers, and SQLite managers (`TrackerService`, `BANALService`, `MyBTLEDevice`, `MyANTDevice`, `WorkoutSummariesDatabaseManager`).

### Alternative 1: Full Native Swift / SwiftUI Rewrite on Apple OS
- **Description**: Keep the Android codebase strictly Android-specific and build a separate native Swift / SwiftUI application from scratch when Apple OS development begins.
- **Evaluation**: **Rejected**. Re-implementing and re-validating ~40k+ LOC of mathematically subtle sensor-fusion, EKF/ERTS smoothing, DSP cadence/running-dynamics, physiology/HRV/MMP, and clustering engines plus ~260k+ LOC of UI and charts in Swift would permanently double feature, bug-fix, and ASPICE verification cost and create inescapable numerical drift between Android and Apple OS workout metrics.

### Alternative 2: Immediate Gradle KMP Multi-Module Conversion Today
- **Description**: Convert `:app` into Kotlin Multiplatform Gradle modules (`commonMain`, `androidMain`, `iosMain`) with `expect`/`actual` declarations and Apple toolchain targets immediately during current Android sprints.
- **Evaluation**: **Rejected**. Premature build-system conversion introduces substantial Gradle/AGP/Compose-plugin friction, CI overhead, and invasive refactoring of legacy Android/Java couplings (`ADR-001` `Keep` classes, `AndroidViewModel`, `SQLiteOpenHelper`) while Android feature velocity is high and no Apple OS release milestone is currently scheduled.

### Alternative 3: Zero-Regret KMP + Compose Multiplatform Boundary Hygiene Now, Deferred KMP Module Split Later (Selected)
- **Description**: Keep the existing single-module Android Gradle build (`:app`) unchanged today, explicitly define the target **Shared Core (`commonMain`-targetable)** vs. **Platform Adapter Shell (`androidMain` / future `iosMain`)** boundary across all 6 SWE.2 layers, and enforce pragmatic **Zero-Regret Multiplatform Portability Rules** strictly on **new and touched shared code** (`docs/coding_standards.md` §1.13). Defer Gradle KMP plugin adoption and physical module extraction until an explicit Apple OS milestone is scheduled.
- **Evaluation**: **Selected**. Delivers immediate payoffs in pure-JVM unit test speed, repository/flavor cleanliness, and zero Android/GMS lock-in for all new work at near-zero daily overhead, turning the eventual KMP/Compose Multiplatform split into a mechanical extraction rather than an invasive rewrite.

---

## 3. Decision Outcome

`aTrainingTracker` adopts **Zero-Regret KMP + Compose Multiplatform Boundary Hygiene Now, Deferred KMP Module Split Later**. All architectural design reviews (Stage 3), implementations (Stage 4), and Cold Final Reviews (Stage 6) MUST classify new or actively refactored components against the 6-layer target boundary below and enforce `docs/coding_standards.md` §1.13 for shared-core classes.

### 3.1 Six-Layer Shared Core vs. Platform Adapter Boundary

| SWE.2 Layer | Shared Core (`commonMain`-Targetable) | Android Platform Adapter Shell (`androidMain`) | Future Apple OS Adapter Shell (`iosMain`) |
| :--- | :--- | :--- | :--- |
| **1. Presentation (Compose UI, Charts & ViewModels)** | Pure Compose MVI screens, design tokens, Canvas chart & heatmap renderers (`TelemetryMetricGraphRenderer.kt`, `MmpDensityHeatmapRenderer`, `ElevationProfile.kt`), pure-Kotlin UI state reducers, and platform-free ViewModels (`TrackingViewModel`, `TrackOnMapAftermathViewModel` evolving away from `Context`/`R.string.*`). | Activity/navigation host (`MainActivityWithNavigation`), map widget wrappers (`ATrainingTrackerMap.kt`, `GoogleMapsAvailabilityGuard`, `MapsforgeOfflineTileProvider`), Android `R.string.*` edge resolution, runtime permission/share/file-picker intents. | `ComposeUIViewController` host, MapKit / MapLibre native map widget wrappers, Compose Multiplatform Resources / Apple string bundle resolution, iOS permission and share sheets. |
| **2. Domain & Scientific Calculators (SWE.3)** | Pure-Kotlin physiology, DSP, EKF/ERTS, spatial, climb, clustering, formatter, and session state-machine engines: `AutoPauseManager`, `NonCausalAutoPauseController`, `PostWorkoutFinalizer`, `MultisportLapCoordinator`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `MmpDensityCalculator`, `HrvRmssdCalculator`, `UnicycleOdometryEkf`, `ExtendedRtsOdometrySmoother`, `KinematicAltitudeSlopeEkf`, `ImuCadenceDsp`, `GeoMath`, `PolylineProgressTracker`, `ClimbDetector`, `WorkoutClusterEngine`, `DistanceFormatter`, `AltitudeFormatter`, `SpeedFormatter`, `PaceFormatter`, and pure-Kotlin coordinate value models (avoiding `com.google.android.gms.maps.model.LatLng` in new code; legacy `PathPoint` deferred until touched). | Thin Java/Android interop helpers (`MyHelper`) and Android `Locale`/`Context` formatting edges. | Thin Swift/Foundation locale and unit-formatting edge adapters. |
| **3. Background Services & Session Execution** | Pure-Kotlin session orchestration contracts and deterministic state machines (`AutoPauseManager`, `PostWorkoutFinalizer`, `MultisportLapCoordinator`, `WorkoutPostProcessingCoordinator`). | Android Foreground & bound services (`TrackerService`, `BANALService`, `WorkoutPostProcessingService`), `PARTIAL_WAKE_LOCK`, `NotificationManager`, `BroadcastReceiver`, local Binder IPC (`ADR-002`, `ADR-003`). | `HKWorkoutSession` (watchOS) / iOS Background Location, Bluetooth, and Audio execution modes, `UNUserNotificationCenter`, Darwin event bridges. |
| **4. Data Layer & Reactive Repositories** | Repository port interfaces, domain DTOs, and reactive `StateFlow`/`SharedFlow` orchestration (`WorkoutRepository`, `PeriodsRepository`, `BANALServiceRepository`, `ClusterWorkoutDataPort`, `SportingJourneyDataPorts`, `SupporterBillingOfferProvider`). | Jetpack `DataStore` & `SharedPreferences` adapters (`SettingsDataStore`, `TuningPreferencesDataStore`, `ADR-005`) and Android service-binding repository bridges. | `NSUserDefaults` / Multiplatform Settings / Keychain preference adapters and Apple OS workout/sensor reactive stream bridges. |
| **5. Persistence, Serialization, Cloud, Health & Billing** | Pure-Kotlin streaming workout parsers and binary/XML serializers (`WorkoutParser`, `FitFileWriter`, `TCXFileWriter`), pure-Kotlin billing/offer business rules (`SupporterOfferSelector`, `SupporterPurchaseProcessor`), and DAO port contracts (`WorkoutSummariesRepositoryDao`, `WorkoutSamplesRepositoryDao`). | `SQLiteOpenHelper` / `Cursor` managers (`WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `DevicesDatabaseManager`, `ADR-004`), legacy `GPXFileWriter`, `HealthConnectManager`, `HealthConnectHrvImporter`, `SupporterBillingClient` (`play` vs. `opensource`), `PlayInAppReviewLauncher`, `FlavorCrashReporter`, `GoogleDriveAuthManager`, `StravaUploader`, and `WorkManager` workers (`OfflineMapDownloadWorker`). | Native SQLite driver (`SQLDelight` / `sqlite3`) implementing the same DAO ports, `HealthKit` adapter, `StoreKit 2` billing adapter, `SKStoreReviewController`, Apple OS HTTP (`Ktor` `Darwin` / `URLSession`), and `BGTaskScheduler`. |
| **6. Hardware & External Peripherals** | Protocol-agnostic sensor types, binary packet decoders, and DSP/estimation algorithms (`BlePowerBalanceDecoder`, `RadarV2PacketDecoder`, `PolarLiveRunningCadenceEstimator`, `AttFusedStepLengthEstimator`), plus platform-neutral arbitration policies. | `BANALService` RF & sensor stack (`DeviceManager`, `MySensorManager`, `ProxySensor`, `FilterManager`, `MyBTLEDevice` over `BluetoothGatt`, `MyANTDevice` over pinned `ANT-Android-SDKs`, `PolarOnlineStreamingBridge`, `AttFusedDevice`, `SpeedAndLocationDevice_GoogleFused`, `ADR-007`). | `CoreBluetooth` (BLE GATT profiles + Polar BLE SDK for iOS), `CoreLocation` (GNSS), and `CoreMotion` (IMU/barometer/pedometer). **Platform Constraint**: Apple OS lacks native ANT+ radio/SDK support; ANT+ remains an Android-only `androidMain` adapter while BLE and internal sensors provide full cross-platform parity. |

### 3.2 Explicit Harmonization with `ADR-001` (`Keep` Strategy Unchanged)

`ADR-008` is **100% compatible with `ADR-001`** ([`adr_001_java_core_services_migration.md`](adr_001_java_core_services_migration.md)):
- Legacy Java core services (`TrackerService`, `BANALService`, `TrainingApplication`), RF peripheral drivers (`MyBTLEDevice`, `MyANTDevice`, `DeviceManager`), and SQLite managers (`WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `DevicesDatabaseManager`) **remain `Keep` in Java**.
- Because these components sit squarely inside the **Android Platform Adapter Shell (`androidMain`)**, Apple OS support will implement native `iosMain` adapters (`CoreBluetooth`, `CoreLocation`, `CoreMotion`, `HKWorkoutSession`, native SQLite) against clean Kotlin ports rather than porting Android service/HAL Java code to `commonMain`.
- No speculative rewrites, no KMP Gradle plugin conversion, and no wrappers around untouched legacy files are required under this ADR.

---

## 4. Architectural Consequences & Trade-offs

### Positive Consequences
- **Pure-JVM Test Velocity & Lean Pyramid Synergy**: Keeping new shared domain, parser, DSP, state-machine, and repository code free of `android.*`, `R.string.*`, and `com.google.android.gms.maps.model.LatLng` directly accelerates millisecond pure-JVM unit testing (`docs/coding_standards.md` §5.4a / `Rule 8.10.4`).
- **F-Droid (`opensource`) Flavor Decoupling**: Isolating Google Maps `LatLng`, Play Billing, Health Connect, and GMS Location behind pure-Kotlin domain models and port interfaces advances the tracked F-Droid map/GMS decoupling roadmap (`REQ-BLD-004`).
- **Low-Friction Path to Future KMP Split**: When the PO schedules an Apple OS milestone, shared packages can move mechanically into `commonMain` without untangling newly accumulated `Context`, `Handler`, or `LatLng` dependencies.
- **Zero Disruption Today**: Existing Gradle builds, caching, `ADR-001` stability guarantees, and Android sprint throughput remain completely untouched.

### Negative / Mitigated Consequences
- **Legacy Coupling Remains Until Touched**: Existing shared classes that predate `ADR-008` (such as `PathPoint` holding `com.google.android.gms.maps.model.LatLng` or `AndroidViewModel` subclasses holding `Application`) are not refactored immediately; mitigated by incremental opportunistic cleanup when touched and explicit tracking before the eventual KMP module split.
- **Review Discipline Required Without KMP Compiler Enforcement**: Until a physical `commonMain` Gradle source set exists, the Kotlin compiler will not automatically reject an accidental `android.*` import in a new shared class; mitigated by concrete day-to-day rules in `docs/coding_standards.md` §1.13 and Stage 3/4/6 review checklists.
- **ANT+ Platform Asymmetry on Apple OS**: iOS/watchOS devices do not include native ANT+ radios or OS support; mitigated transparently by scoping `MyANTDevice` strictly to `androidMain` while sharing BLE GATT decoders and `SensorType` abstractions across both platforms.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2027-01-01 | Lane 1 Author (`ATT-11105`, `--as agent1`) | `ATT-11105` | Authored `ADR-008` defining the 6-layer Shared Core (`commonMain`-targetable) vs. Platform Adapter Shell (`androidMain` / future `iosMain`) Apple OS multiplatform target boundary, evaluating 3 alternatives, and harmonizing with `ADR-001` `Keep` decisions. |
