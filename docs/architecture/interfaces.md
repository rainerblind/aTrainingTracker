# Software Interface Specifications: aTrainingTracker (ASPICE 4.0 SWE.2.BP1)

**Document ID**: `DOC-ARC-IF`  
**Version**: 1.0.9  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

This document formalizes the software interface specifications of **aTrainingTracker** in accordance with **Automotive SPICE (ASPICE v4.0) SWE.2 Base Practice 1 (Specify static aspects of the software architecture — interfaces of software elements)**.

Each architectural interface defines its provider, consumer, operations, data schemas, threading contracts, and error handling protocols.

---

## 1. Interface Specification Matrix

| Interface ID | Boundary | Provider Element | Consumer Element | Protocol / Mechanism | Threading Contract |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `IF-SWE-01` | UI $\to$ ViewModel | ViewModels (`TrackingViewModel`, `TrackOnMapAftermathViewModel`) | Jetpack Compose Composables | Unidirectional MVI / `StateFlow` | `Dispatchers.Main` |
| `IF-SWE-02` | ViewModel $\to$ Repository | Repositories (`WorkoutRepository`, `BANALServiceRepository`) | ViewModels | Asynchronous Coroutines (`suspend fun`) | `Dispatchers.IO` |
| `IF-SWE-03` | Inter-Service Ingestion | `BANALServiceComm` (Local Binder on `BANALService`), `RadarLightController`, `IndirectTpmsEstimator`, `DualWheelTpmsEstimator` | `TrackerService`, `BANALService` | Android Local Binder IPC, Broadcasts & Sensor Estimators | Service Thread / Binder Pool |
| `IF-SWE-04` | Hardware $\to$ Services | Hardware HAL (BLE Gatt, ANT+ Plugin, Location Provider, Polar PFTP/PMD via `PolarOfflineGattCoordinator`) | `BANALService`, `TrackerService`, `PolarH10OfflineController`, `PolarVeritySenseOfflineController`, `PolarOnlineStreamingBridge` | System Callbacks (`onCharacteristicChanged`) & Polar BleApi | Hardware Callback Thread / `Dispatchers.IO` |
| `IF-SWE-05` | Service/Repo $\to$ Domain & Clustering | Pure JVM Calculators (`AutoPauseManager`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `ClimbDetector`) + SQLite/Context Engine (`WorkoutClusterEngine` via `ClusterWorkoutDataPort`) | Services, Repositories & `ClusterWorkoutDataPort` | Pure JVM Synchronous Methods (Calculators) & Synchronized Port/SQLite (`clusterLock`) | Caller Thread (`Dispatchers.IO` for Clustering/DB) |
| `IF-SWE-06` | Service/Repo $\to$ SQLite | Database Managers (`WorkoutSamplesDatabaseManager`) | `TrackerService`, Repositories | SQLite WAL Mode & Synchronized Transactions | `dbDispatcher` / `Dispatchers.IO` |
| `IF-SWE-07` | Repository $\to$ Exporters | Exporters (`FitFileWriter`, `GPXFileWriter`, `TCXFileWriter`) | `ExportManager`, `WorkoutRepository` | Streaming File Writers & Serializers | `Dispatchers.IO` (WorkManager) |
| `IF-SWE-08` | Repository $\to$ Cloud APIs | Cloud Endpoints (`StravaUploader`, `HealthConnectManager`, `HealthConnectHrvImporter`, `HealthConnectMorningCheckExporter`) | `ExportManager`, UI Controllers, `HrvReadinessRepository` | REST (OkHttp) & HealthConnectClient | `Dispatchers.IO` (WorkManager) |

---

## 2. Detailed Software Interface Specifications

### 2.1 IF-SWE-01: Presentation Layer UI to ViewModel (Jetpack Compose MVI)
* **Provider**: Lifecycle ViewModels (`TrackingViewModel`, `ControlTrackingViewModel`, `TrackOnMapAftermathViewModel`, `MapFragmentWithTrackViewModel`).
* **Consumer**: Declarative Jetpack Compose Composables (`TrackingTabsScreen`, `TrackOnMapScreen`, `WorkoutSummariesTabbedScreen`).
* **Operations / Method Signatures**:
  * `val uiState: StateFlow<TrackingScreenState>`: Observable read-only stream of immutable tracking screen state (`TrackingViewModel`).
  * `val mapState: StateFlow<TrackingMapState>`: Observable stream of tracking map state (`TrackingViewModel`).
  * `val uiState: StateFlow<AftermathMapUIState>`: Observable stream of workout aftermath map state (`TrackOnMapAftermathViewModel`).
  * `fun updateScreenMode(mode: ScreenMode)`: Updates display mode between data fields and map (`TrackingViewModel`).
  * `fun onStartTracking()`: Dispatches workout tracking start action (`ControlTrackingViewModel`).
  * `fun onPauseTracking()`: Dispatches workout pause action (`ControlTrackingViewModel`).
  * `fun onResumeTracking()`: Dispatches workout resume action (`ControlTrackingViewModel`).
  * `fun onStopTracking()`: Dispatches workout stop action (`ControlTrackingViewModel`).
* **Data Payloads / Schemas**:
  * Immutable Kotlin state models (`TrackingScreenState`, `TrackingMapState`, `AftermathMapUIState`, `ScreenMode`).
  * Telemetry primitives formatted via canonical display utilities (`DistanceFormatter`, `AltitudeFormatter`, `SpeedFormatter`).
* **Concurrency & Threading**:
  * State emission collected on `Dispatchers.Main` via `collectAsStateWithLifecycle()`.
  * ViewModel coroutines operate under `viewModelScope` with cancellation bound to UI lifecycle.
* **Error Handling & Fault Tolerance**:
  * Flow exceptions intercepted via `.catch { emit(...) }` or defensive fallbacks.
  * Zero `MutableState` mutations during composition; defensive fallbacks for missing or uninitialized sensors.

### 2.2 IF-SWE-02: ViewModel to Repository Layer
* **Provider**: Domain Repositories (`WorkoutRepository`, `BANALServiceRepository`, `SportTypesRepository`, `LiveSegmentsRepository`).
* **Consumer**: ViewModels (`TrackingViewModel`, `ControlTrackingViewModel`, `TrackOnMapAftermathViewModel`, `EquipmentViewModel`).
* **Operations / Method Signatures**:
  * `suspend fun loadWorkout(id: Long)`: Asynchronously loads workout entity into active memory (`WorkoutRepository`).
  * `fun getWorkoutById(id: Long): Flow<WorkoutData?>`: Reactive stream of workout record and live database updates (`WorkoutRepository`).
  * `fun saveWorkout(userEditedWorkout: WorkoutData?)`: Transactional update of workout metadata (`WorkoutRepository`).
  * `suspend fun recalculateSwimWorkout(workoutId: Long, poolLengthMeters: Double, lengthCount: Int): Boolean`: Recalculates pool swim distance, pace, and extrema (`SwimWorkoutAdjustCard` / `SwimmingSection` workflow) (`WorkoutRepository`).
  * `fun updateExtremaValue(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType, value: Double, position: LatLng? = null)`: Records updated sensor extremum with 6-param `(..., count: Int?)` overload (`WorkoutRepository`).
  * `val allFilteredSensorData: StateFlow<List<FilteredSensorData<*>>>`: Hot shared flow of live filtered sensor telemetry (`BANALServiceRepository`).
* **Data Payloads / Schemas**:
  * Domain DTOs (`WorkoutData`, `LapData`, `SensorType`, `ExtremaType`, `SportType`, `FilteredSensorData`).
* **Concurrency & Threading**:
  * All I/O operations execute under `Dispatchers.IO` using structured concurrency.
* **Error Handling & Fault Tolerance**:
  * Null-safe queries returning `null` or empty collections rather than throwing unchecked runtime exceptions.
  * Sealed `Result<T>` hierarchies for network-backed repository operations.

### 2.3 IF-SWE-03: Service Layer Inter-Service Communication (TrackerService $\leftrightarrow$ BANALService, RadarLight & TPMS)
* **Provider**: `BANALServiceComm` (Local Binder exposed by `BANALService`), `RadarLightController` (`SmartRadarLightEngine`, `SmartBrakeLightDetector`), `IndirectTpmsEstimator`, and `DualWheelTpmsEstimator`.
* **Consumer**: `TrackerService`, `BANALService`, and `RadarLightDeviceClient`.
* **Operations / Method Signatures**:
  * `fun getAllFilteredSensorData(): List<FilteredSensorData<?>>`: 1-Hz batch poll of active physical/virtual sensors (`BANALServiceComm`).
  * `fun getBestSensorData(sensorType: SensorType): SensorData`: Priority-resolved single metric query (`BANALServiceComm`).
  * `fun setLightMode(mode: RadarLightMode): Boolean`: Dispatches debounced tail-light mode selection to `RadarLightDeviceClient` (`RadarLightController`).
  * `fun onGatedStep(dist3dMeters: Double, wheelRevDelta: Double): IndirectTpmsEstimator.TpmsAlertResult?`: Evaluates single-wheel CUSUM deflation/puncture drift (`IndirectTpmsEstimator`).
  * `fun processTelemetry(frontDistanceMeters: Double, rearDistanceMeters: Double, speedMps: Double, yawRateRadPerSec: Double?, frontCalibrationMeters: Double = ..., rearCalibrationMeters: Double = ...): DualWheelTpmsEstimator.DualWheelTpmsAlert?`: Evaluates dual-wheel differential puncture alerts (`DualWheelTpmsEstimator`).
  * `Intent(RESET_ACCUMULATORS_INTENT)` / `Intent(REQUEST_PAUSE_TRACKING)`: IPC action broadcast signaling.
* **Data Payloads / Schemas**:
  * `SensorData<T>` and `FilteredSensorData` holding timestamp, raw value, smoothed value, and sensor address.
  * Filter configuration models (`FilterData`) and `SensorType` enum tokens.
* **Concurrency & Threading**:
  * Thread-safe shared memory via synchronized methods and volatile atomic state holders.
* **Error Handling & Fault Tolerance**:
  * Volatile Binder reference guarded by null checks (`if (mBanalComm != null)`).
  * Graceful fallback when `BANALService` is unbinding or restarting during background telemetry interruptions.

### 2.4 IF-SWE-04: Hardware & Sensors to Service Layer (incl. Polar PFTP & PMD)
* **Provider**: Android Bluetooth LE subsystem, ANT+ Plugin API, Google Play Fused Location Provider, and Polar BleApi PFTP/PMD (`PolarOfflineGattCoordinator`).
* **Consumer**: `BANALService`, `TrackerService`, `PolarH10OfflineController`, `PolarVeritySenseOfflineController`, and `PolarOnlineStreamingBridge`.
* **Operations / Method Signatures**:
  * `BluetoothGattCallback.onCharacteristicChanged(...)`: Raw GATT characteristic byte notification.
  * `AntPluginPcc.IPluginAccessResultReceiver`: ANT+ channel establishment and event delivery.
  * `LocationListener.onLocationChanged(Location)`: GPS / Fused Location coordinate packet.
  * `fun stopAndBackfillWorkoutBlocking(context: Context, workoutId: Long, baseFileName: String, startTimeMs: Long = ...): Boolean`: Stops Polar PFTP offline flash recording and backfills missing HR/RR telemetry (`PolarH10OfflineController`) (`PolarVeritySenseOfflineController`).
  * `fun getAddress(): String`: Exposes persistent BLE MAC address for single-GATT PMD live streaming arbitration (`PolarOnlineStreamingBridge`).
* **Data Payloads / Schemas**:
  * Bluetooth SIG GATT byte streams (Heart Rate Measurement `0x2A37`, Cycling Power `0x2A63`, RSC `0x2A53`).
  * Android `android.location.Location` objects (latitude, longitude, altitude, speed, bearing, accuracy).
* **Concurrency & Threading**:
  * Callbacks received on OS binder/driver threads; immediately dispatched into service worker pipelines.
* **Error Handling & Fault Tolerance**:
  * Exponential backoff for GATT reconnection (`MyBTLEDevice`); `3.5 s` (`3500 ms`) radar packet-silence watchdogs (`BTLERadarDevice`/`ANTBikeRadarDevice`) and event-driven `MySensorManager` priority fallback via `ProxySensor#setSourceSensor()` (`REQ-NFR-008`).
  * Runtime permission checks (`ACCESS_FINE_LOCATION`, `BLUETOOTH_SCAN`) prevent security crashes.

### 2.5 IF-SWE-05: Services & Repositories to Domain Calculators & Route Clustering
* **Provider**:
  * Pure JVM Domain Calculators (`AutoPauseManager`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `ClimbDetector`).
  * Android/SQLite Spatial Clustering Engine (`WorkoutClusterEngine` in `database/`, holding `appContext` and `clusterLock`, persisting clusters via `WorkoutClusterRepository` and workout summaries via `ClusterWorkoutDataPort`).
* **Consumer**: `TrackerService`, `WorkoutRepository`, `LiveSegmentsRepository`, and `WorkoutClusterRepository` (implementing/bridging `ClusterWorkoutDataPort` without upward `database -> ui.*` imports).
* **Operations / Method Signatures**:
  * `fun evaluateTick(currentSpeedMps: Double?, packetTimestampMs: Long, currentTimestampMs: Long, sportType: BSportType, config: AutoPauseConfig, manualPauseLocked: Boolean, hasSpeedSource: Boolean = ...): AutoPauseTransition`: Evaluates debounce auto-pause (`AutoPauseManager`).
  * `fun calculateNormalizedPower(powerSamplesWatts: List<Double?>, sampleIntervalSec: Double = 1.0): Double?`: Computes 30s Coggan rolling weighted power (`PowerPhysiologyCalculator`).
  * `fun calculate(powerSamples: List<Double?>?, hrSamples: List<Double?>?, workoutId: Long = 0L, dt: Double = 1.0, timestampsSec: List<Long>? = null): CardioPowerDynamicsRecord?`: Identifies 1st-order Output-Error dynamical Power-HR parameters and cardiac drift (`PowerHrDynamicsCalculator`).
  * `fun suggestCluster(start: LatLng, end: LatLng, apex: LatLng, distance: Double, workoutName: String? = null, candidateSportTypes: Set<BSportType>, minAltPos: LatLng? = null, maxAltPos: LatLng? = null, cachedClusters: List<WorkoutCluster>? = null, scoreThreshold: Double = ..., workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null): WorkoutCluster?`: Spatial route cluster suggestion for completed workout (`WorkoutClusterEngine`).
  * `fun findApexFromPoints(start: LatLng, points: List<LatLng>, end: LatLng? = null): LatLng`: Determines furthest apex waypoint from route polyline (`WorkoutClusterEngine`).
  * `fun getWorkoutClusterId(workoutId: Long): Long`: Queries workout-to-cluster assignment across the decoupled persistence boundary (`ClusterWorkoutDataPort`).
  * `fun detectClimbs(points: List<PathPoint>, minLengthMeters: Double = ..., minGradePercent: Double = ..., minGainMeters: Double = ..., routeId: Long? = null, context: Context? = null): List<Climb>`: Detects steep climb segments from workout elevation profile (`ClimbDetector`).
* **Data Payloads / Schemas**:
  * `AutoPauseTransition`, `CardioPowerDynamicsRecord`, `WorkoutCluster`, `ClusterWorkoutSnapshot`, `LatLng`, `PathPoint`, `Climb`, and Skiba $W'_{\text{bal}}$ parameters.
* **Concurrency & Threading**:
  * Pure JVM calculators execute synchronously and statelessly on caller thread (strict re-entrancy).
  * `WorkoutClusterEngine` synchronizes stateful cluster/SQLite mutations under `clusterLock` on `Dispatchers.IO` / background executor threads via `ClusterWorkoutDataPort`.
* **Error Handling & Fault Tolerance**:
  * Guarded against division-by-zero (`Double.NaN` / `Double.POSITIVE_INFINITY` prevention).
  * Post-trim emptiness checks in moving-average and sliding-window accumulators.

### 2.6 IF-SWE-06: TrackerService & Repositories to Persistence Layer (SQLite)
* **Provider**: SQLite Database Managers (`WorkoutSamplesDatabaseManager`, `WorkoutSummariesDatabaseManager`, `LapsDatabaseManager`, `WorkoutClusterDatabaseManager`).
* **Consumer**: `TrackerService`, `WorkoutRepository`, `KnownLocationsRepository`.
* **Operations / Method Signatures**:
  * `fun recordLiveSample(baseFileName: String, workoutId: Long, samplingValues: ContentValues, summaryValues: ContentValues, extremaUpdates: List<ExtremaUpdate>, streamIncrement: StreamIncrement?, name2Type: Map<String, SensorValueType>?, onSampleFailure: LiveSampleFailureCallback? = null): Boolean`: 1-Hz bulk time-series insert (`WorkoutRepository`, using acyclic `tracker.model` DTOs `ExtremaUpdate` and `StreamIncrement`, `REQ-PRO-143.4`).
  * `fun createNewTable(workoutName: String, sensorTypes: List<SensorType>)`: Creates dynamic SQLite table for new workout telemetry (`WorkoutSamplesDatabaseManager`).
  * `fun updateWorkoutData(workoutData: WorkoutSummaryUpdate)`: Atomic update of aggregate workout summary record (`WorkoutSummariesDatabaseManager`).
  * `fun insertCluster(cluster: WorkoutCluster): Long`: Inserts spatial route cluster definition (`WorkoutClusterDatabaseManager`).
  * `fun saveCardioPowerDynamics(workoutId: Long, record: CardioPowerDynamicsRecord)`: Persists identified dynamical parameters (`WorkoutRepository`).
* **Data Payloads / Schemas**:
  * Android `ContentValues`, typed SQLite tables, `WorkoutData`, `WorkoutCluster`, `CardioPowerDynamicsRecord`.
* **Concurrency & Threading**:
  * `KnownLocationsRepository` utilizes dedicated single-threaded `dbDispatcher`.
  * Other database managers route queries via `Dispatchers.IO` using SQLite WAL mode and synchronized transaction blocks.
* **Error Handling & Fault Tolerance**:
  * Automated resource reclamation via `use {}` and `try-with-resources`.
  * Non-destructive schema migration (`onUpgrade` parity) preventing table drops or historical telemetry data loss.

### 2.7 IF-SWE-07: Repository Layer to File Exporters
* **Provider**: Serializers and File Writers (`FitFileWriter`, `TCXFileWriter`, `GPXFileWriter` extending `BaseFileWriter` / `BaseExporter`).
* **Consumer**: `ExportManager`, `WorkoutRepository`.
* **Operations / Method Signatures**:
  * `fun export(exportInfo: ExportInfo): ExportResult`: Executes streaming file generation and serialization (`BaseExporter`).
  * `suspend fun exportWorkoutTo(workoutId: Long, fileFormat: FileFormat)`: Orchestrates workout export and writer dispatch (`WorkoutRepository`).
* **Data Payloads / Schemas**:
  * `ExportInfo`, `ExportResult`, `FileFormat`, `WorkoutExportHeader`.
* **Concurrency & Threading**:
  * Executed asynchronously on `Dispatchers.IO` or scheduled background `WorkManager` workers.
* **Error Handling & Fault Tolerance**:
  * Two-phase atomic writes using `.tmp` files to prevent partial or corrupted file artifacts upon process termination.

### 2.8 IF-SWE-08: Repository Layer to Cloud APIs & Health Connect
* **Provider**: External Network Clients (`StravaUploader`, `DropboxUploader`, `HealthConnectManager`, `HealthConnectHrvImporter`, `HealthConnectMorningCheckExporter`, `HealthConnectMorningCheckMapper`).
* **Consumer**: `ExportManager`, `TrainingApplication`, `EditWorkoutScreen`, `HrvReadinessRepository`.
* **Operations / Method Signatures**:
  * `fun export(exportInfo: ExportInfo): ExportResult`: Direct OkHttp REST multipart upload (`StravaUploader`) or Dropbox API v2 export (`DropboxUploader`).
  * `suspend fun syncWorkout(context: Context, workoutData: ExportableWorkoutSnapshot, force: Boolean = false): Result<Unit>`: Idempotent session and telemetry sync to Android Health Connect (`HealthConnectManager`).
  * `suspend fun importRecentHrv(context: Context, daysBack: Int = 14, repository: HrvReadinessRepository = ..., clientOverride: HealthConnectClient? = null): Result<Int>`: Per-permission multi-signal nocturnal HRV, resting heart rate, and overnight sleep ingestion (`HealthConnectHrvImporter`, `REQ-PER-031`, `REQ-SET-153.6`).
  * `fun exportEntryAsync(context: Context, entry: HrvReadinessEntry, skipSleepExport: Boolean = false)`: Opt-in, echo-loop-safe asynchronous Morning Check HRV, resting heart rate, and sleep upsert to Android Health Connect (`HealthConnectMorningCheckExporter`).
* **Data Payloads / Schemas**:
  * `ExportInfo`, `ExportResult`, `ExportableWorkoutSnapshot`, `HealthConnectClient`.
* **Concurrency & Threading**:
  * Asynchronous coroutines executed on `Dispatchers.IO` via OkHttp and AndroidX Health Connect Client.
* **Error Handling & Fault Tolerance**:
  * Automated token expiration handling and silent token refresh.
  * Exponential backoff retry policies for network failures; Health Connect permission checking prior to invocation.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-ARC-IF` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Documented Swim (`recalculateSwimWorkout`), RadarLight (`RadarLightController`), TPMS (`IndirectTpmsEstimator`, `DualWheelTpmsEstimator`), Polar PFTP/PMD (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`, `PolarOnlineStreamingBridge`), and truthful `IF-SWE-05` persistence/callback boundary (`WorkoutClusterEngine` + `ClusterWorkoutDataPort`) (`REQ-PRO-130.2`). |
| `1.0.2` | 2026-11-27 | Lane 1 Author (`ATT-9791`, `--as agent1`) | `ATT-9791` | Added `minAltValue: Double? = null, maxAltValue: Double? = null` to `IF-SWE-05` `WorkoutClusterEngine.suggestCluster` signature for vertical-relief altitude-extrema gating (`REQ-SET-065`). |
| `1.0.3` | 2026-11-27 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Re-aligned `IF-SWE-04` error-handling note with `BTLERadarDevice`/`ANTBikeRadarDevice` 3.5 s watchdog and `MySensorManager`/`ProxySensor` event-driven priority fallback (`REQ-NFR-008`). |
| `1.0.4` | 2026-11-30 | Lane 1 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Updated `IF-SWE-06` `WorkoutRepository.recordLiveSample()` DTO parameter types to acyclic `tracker.model.ExtremaUpdate` and `tracker.model.StreamIncrement` (`REQ-PRO-143.4`). |
| `1.0.5` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Updated `IF-SWE-03` `DualWheelTpmsEstimator.processTelemetry()` parameter `yawRateRadPerSec` to nullable `Double?` to prevent silent `0.0` cornering-gate bypass (`REQ-SEN-037.3`, `REQ-SEN-037.4`). |
| `1.0.6` | 2026-12-22 | Lane 1 Author (`ATT-10860`, `--as agent1`) | `ATT-10860` | Grounded `HealthConnectMorningCheckExporter` (`exportEntryAsync`) and `HealthConnectMorningCheckMapper` under `IF-SWE-08` for opt-in Morning Check HRV, resting HR, and sleep export (`REQ-SET-153`, `Rule 8.7`). |
| `1.0.7` | 2026-12-29 | Lane 3 Author (`ATT-10139`, `--as agent1`) | `ATT-10139` | Updated `IF-SWE-06` `WorkoutSummariesDatabaseManager.updateWorkoutData()` parameter type to decoupled `database.WorkoutSummaryUpdate` (`REQ-DAT-055.1`, `Rule 8.7`). |
| `1.0.8` | 2027-01-01 | Lane 3 Author (`ATT-11026`, `--as agent1`) | `ATT-11026` | Updated `IF-SWE-08` `HealthConnectHrvImporter.importRecentHrv()` contract for per-permission multi-signal nocturnal HRV, resting heart rate, and overnight sleep ingestion without requiring HRV records (`REQ-PER-031`, `REQ-SET-153.6`, `Rule 8.7`). |
| `1.0.9` | 2027-01-01 | Lane 1 Author (`ATT-10197`, `--as agent1`) | `ATT-10197` | Updated `IF-SWE-08` `HealthConnectManager.syncWorkout()` parameter and data schema from `ui.aftermath.WorkoutData` to decoupled `repositories.ExportableWorkoutSnapshot` (`REQ-ARC-015.1`, `Rule 8.7`). |
