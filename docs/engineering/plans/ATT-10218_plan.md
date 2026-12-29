# Stage 3 Implementation Plan: ATT-10218 — Radar Alert Manager, AudioTrack & Spatial Math Resilience

**Ticket**: [ATT-10218](https://atrainingtracker.atlassian.net/browse/ATT-10218) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-TRK-063` (`.2.3`, `.3.3`, `.6.4`), `REQ-TRK-065` (`.1.3`, `.2.2`, `.3.3`, `.3.4`, `.5.5`) | **Tests**: `TST-TRK-063` (`.2`, `.3`, `.6`), `TST-TRK-065` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-16

---

## 1. SWE.2 Architectural Design & Concurrency Plan
* **1A. DRY Shared `RadarAudioFocusBoostController.kt` (`REQ-TRK-063.3.3`, `.4`, `REQ-TRK-065.3.3`, `.5.5`)**:
  * Extract `internal class RadarAudioFocusBoostController(audioManager, handler, chimeDurationMs)` in `com.atrainingtracker.trainingtracker.audio.radar` owning leaf `audioLock`, `savedStreamVolume`, `isVolumeBoosted`, `activeFocusRequest`, `audioEpoch`, and `restoreRunnable` (`350 ms`).
  * `prepareAndScheduleRestore(expectedEpoch, audioAttributes, shouldBoost, volumePercent): Boolean`: under leaf `audioLock`, verifies `expectedEpoch == audioEpoch`, requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, boosts `STREAM_MUSIC` ONLY when `shouldBoost && maxVol > 0` (`if (maxVol <= 0) return`) and `currentVol < targetVol`, and reschedules `restoreRunnable` (`350 ms`). **Never touches `laneTrackStates`.**
  * `cancelAndRestore(bumpEpoch: Boolean = true)`: under leaf `audioLock`, optionally bumps `audioEpoch` (preventing a racing chime from boosting after `stop()`/`release()`), removes pending `restoreRunnable`, restores `savedStreamVolume` (`flags = 0`), and abandons audio focus synchronously. Reused by both `RadarAlertManager` instances and standalone `playAudioPreview()`.
* **1B. `RadarAlertManager.kt` Hardening & Flat Depth-1 Lock Split (`REQ-TRK-063.6.4`, `REQ-TRK-065.3.3`, `.5.5`)**:
  * Remove `laneTrackStates.clear()` from `restoreRunnable` (cleared strictly in `stop()`/`release()` and pruned per-frame via `laneTrackStates.keys.retainAll(activeTargetIds)`).
  * In `init` `tuningConfigFlow.collect`, catch `ce: CancellationException` and `throw ce` before `catch (t: Throwable)`.
  * Split `evaluateThreatAndLightLocked()` into flat depth-1 phases (zero nested locks, zero Binder IPC under `stateLock`):
    1. **Phase 0 (`stateLock`, pure in-memory)**: read `isReleased`, `now`, `config`, `epoch`; compute `pelotonSuppressed` and `urbanMuteDelta`.
    2. **Phase 1 (unlocked)**: call `RadarSnoozeController.setPelotonSyncActive` / `setUrbanMuteActive`; snapshot `routineSuppressed` & `fastSuppressed`.
    3. **Phase 2 (`stateLock`, pure in-memory)**: prune/update `laneTrackStates`, collect `pendingLaneTicks`, evaluate disconnect/fast/debounce/approach/all-clear transitions into immutable `pendingAlert`.
    4. **Phase 3 (unlocked `try/finally`)**: execute `pendingLaneTicks` and `pendingAlert` (`vibrate()` lock-free; `playChime()` uses `audioFocusBoostController` leaf `audioLock` and releases it before `synthesizer.play*()`), then `finally` notifies `RadarSnoozeController.onRadarStateUpdated` / `onThreatLevelChanged` (preserving exact manual-resume override semantics).
  * In companion `playAudioPreview(context, type, config)`: normalize `appContext = context.applicationContext ?: context`; construct `RadarAudioSynthesizer(appContext, am)` **outside** `previewLock` guarded by `previewGeneration` epoch (closing immediately if `releasePreviewSynthesizer()` raced during construction); apply full transient focus + speaker boost (`maxVol > 0`) + 350 ms restore via `previewAudioController`; restore & close cleanly in `releasePreviewSynthesizer()`.
* **1C. `AudioTrack.STATE_UNINITIALIZED` Cleanup & Finite Math (`RadarAudioSynthesizer.kt`, `BikeBellAudioSynthesizer.kt`, `RadarSpatialAudioMath.kt`)**:
  * Remove `private val` on `context: Context? = null` in both synthesizers so neither retains any `Context` field.
  * In `createStaticTrack()` of both synthesizers (via `@VisibleForTesting internal` track-validation helper so existing relaxed-mock `audioTrackFactory` tests stay 100% intact): verify `track.state == AudioTrack.STATE_INITIALIZED` and `track.write(pcmData, 0, pcmData.size) >= 0`; on uninitialized state, negative write, or exception, call `runCatching { track.release() }` and return `null`.
  * Guard `.isFinite()` in `RadarSpatialAudioMath.computeSpeedPitch()` (`-> 1.0f`), `isLaneChangeToSafePassing()` (`-> false`), preserve `computeStereoGains()` finite guard, and add `.isFinite()` defense-in-depth before `.coerceIn()` in `RadarAudioSynthesizer.playTrack()` and `BikeBellAudioSynthesizer.ring()`/`startRoll()`.
* **1D. Off-Main Settings Preview Dispatch & UI Consistency (`RadarSettingsSection.kt`, `docs/design_guidelines.md`)**:
  * Add optional `previewDispatcher: CoroutineDispatcher = Dispatchers.Default` to `RadarSettingsSection` (zero changes to `AdvancedTuningScreen.kt:552`) and dispatch all 5 preview `AssistChip` `onClick` lambdas via `coroutineScope.launch(previewDispatcher) { RadarAlertManager.playAudioPreview(context, type, tuningConfig) }`.
  * **UI Consistency**: Zero visual, layout, theme, component, or string changes (preserves existing §1.2 `AssistChip` action buttons and 9-locale parity). **SWE.2/SWE.3 (`REQ-PRO-114`)**: Zero new subsystems/DBs; no `docs/architecture/detailed_design/` doc covers radar/bell audio.

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Baseline `wc -l` verified on `feature/ATT-10218` (`0` edits in `app/src/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `.../audio/radar/RadarAudioFocusBoostController.kt` | `0 (new)` | `<= 200 / 1,500` | Shared leaf-locked audio focus, `maxVol > 0` speaker boost, `audioEpoch` guard & 350 ms restore |
| `.../audio/radar/RadarAlertManager.kt` | `910` | `<= 1,050 / 1,500` | Remove `laneTrackStates.clear()` from restore, flat lock split, `CancellationException` rethrow, `appContext` + focus/boost preview parity (0-Detekt decomposed helpers) |
| `.../audio/radar/RadarAudioSynthesizer.kt` | `444` | `<= 490 / 1,500` | Drop `Context` field retention, `STATE_UNINITIALIZED` + write-error release, finite playTrack guards |
| `.../audio/BikeBellAudioSynthesizer.kt` | `584` | `<= 625 / 1,500` | Drop `Context` field retention, `STATE_UNINITIALIZED` + write-error release, `maxVol > 0` & finite volume guards |
| `.../audio/radar/RadarSpatialAudioMath.kt` | `127` | `<= 145 / 1,500` | `Float.isFinite()` guards in `computeSpeedPitch()` & `isLaneChangeToSafePassing()` |
| `.../ui/settings/radar/RadarSettingsSection.kt` | `504` | `<= 525 / 1,500` | Offload preview `AssistChip` clicks onto `previewDispatcher = Dispatchers.Default` |
| `.../test/.../{RadarAlertManager,RadarAudioSynthesizer,BikeBellAudioSynthesizer,RadarSpatialAudioMath,RadarSettingsSection}Test.kt` | existing | `<= 1,500` each | Targeted `@Tst("TST-TRK-063.*")` & `@Tst("TST-TRK-065.*")` regression tests |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-TRK-065.1.3`, `.2.2`, `.3.4`)**: Add `isFinite()` guards in `RadarSpatialAudioMath.kt` and `@Tst("TST-TRK-065.1/.2/.3")` tests in `RadarSpatialAudioMathTest.kt`.
3. **Step 2 (`REQ-TRK-063.2.3`)**: Remove `private val` Context retention, add `STATE_UNINITIALIZED` + negative `write()` release and finite volume/gain/pitch guards in `RadarAudioSynthesizer.kt` & `BikeBellAudioSynthesizer.kt`; add `@Tst("TST-TRK-063.2")` tests in both synthesizer test suites.
4. **Step 3 (`REQ-TRK-063.3.3`, `.6.4`, `REQ-TRK-065.3.3`, `.5.5`)**: Extract `RadarAudioFocusBoostController.kt`, refactor `RadarAlertManager.kt` (remove `laneTrackStates.clear()` from restore, flat lock split, `CancellationException` rethrow, `appContext` + focus/boost + `previewGeneration` parity), and wire `previewDispatcher = Dispatchers.Default` in `RadarSettingsSection.kt`.
5. **Step 4 (`TST-TRK-063.3/.6`, `TST-TRK-065.3/.4`)**: Add `@Tst` regression tests in `RadarAlertManagerTest.kt` and `RadarSettingsSectionTest.kt`, run Tier-1 tests, `:app:detekt`, `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10218 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Preserves §3.4 warm `MODE_STATIC` replay (zero `track.stop()`), `USAGE_MEDIA`/`USAGE_ALARM`, monotonic `elapsedRealtime()`, `< 800 ms` `FAST_APPROACHING` bypass, `SYSTEM_DEFAULT` speaker boost & centered stereo collapse without headphones, synchronous `stop()`/`restoreRunnable` restore, `RadarSnoozeController` manual-resume override ordering, zero SQLite/string/UI-layout changes; `Rule 81` production reachability intact (`TrackerService` -> `RadarAlertManager`, `AdvancedTuningScreen` -> `RadarSettingsSection`, `TrackingTabsViewModel` -> `BikeBellAudioSynthesizer`).
* **Concurrency & Dispatcher Ownership**: Strict depth-1 lock DAG — `stateLock`, `audioLock`, `previewLock`, `synthesizer.lock`, and `RadarSnoozeController.lock` are NEVER nested. `RadarStateRepository` collectors run on `Dispatchers.Default`; `restoreRunnable` executes on Main `Handler` acquiring only leaf `audioLock`; `RadarSettingsSection` preview synthesis runs on `Dispatchers.Default` (`previewDispatcher`) with `previewGeneration` epoch cleanup on `onDispose`.
* **Failure & Rollback Behavior**: `STATE_UNINITIALIZED` or failed `write()` releases native `AudioTrack` immediately and degrades to no-op `null`; `maxVol <= 0` skips boost safely; non-finite math inputs return neutral `(1.0f, 1.0f)` / `1.0f` / `false`; `CancellationException` rethrows cleanly; isolated `feature/ATT-10218` branch enables single-commit revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-TRK-063.2/.3/.6`, `TST-TRK-065.1/.2/.3/.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManagerTest" --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarAudioSynthesizerTest" --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarSpatialAudioMathTest" --tests "com.atrainingtracker.trainingtracker.audio.BikeBellAudioSynthesizerTest" --tests "com.atrainingtracker.trainingtracker.ui.settings.radar.RadarSettingsSectionTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
