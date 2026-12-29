# Stage 3 Implementation Plan: ATT-10647 — Fix MODE_STATIC AudioTrack STATE_NO_STATIC_DATA Rejection

**Ticket**: [ATT-10647](https://atrainingtracker.atlassian.net/browse/ATT-10647) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-TRK-063.2.3` | **Tests**: `TST-TRK-063.2` | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-18

---

## 1. SWE.2 Architectural Design & Sibling Audit
* **1A. Shared DRY Validator (`StaticAudioTrackValidator.kt`, `com.atrainingtracker.trainingtracker.audio`)**:
  * Extract `internal object StaticAudioTrackValidator` with `fun validateAndLoad(track: AudioTrack, pcmData: ByteArray, tag: String): AudioTrack?` implementing the exact AOSP `MODE_STATIC` state machine:
    1. **Pre-write guard**: Read `val preWriteState = track.state`. Accept `AudioTrack.STATE_NO_STATIC_DATA` (`2`) and `AudioTrack.STATE_INITIALIZED` (`1`); if `preWriteState != AudioTrack.STATE_NO_STATIC_DATA && preWriteState != AudioTrack.STATE_INITIALIZED` (catching `STATE_UNINITIALIZED == 0` and any unexpected state), log the actual `preWriteState` via `Log.w(tag, ...)`, release safely (`runCatching { track.release() }`), and return `null` without invoking `write()`.
    2. **Non-empty PCM guard**: If `pcmData.isEmpty()`, log warning via `Log.w(tag, ...)`, `runCatching { track.release() }`, and return `null` without invoking `write()`.
    3. **Full-buffer static write**: Execute `val written = track.write(pcmData, 0, pcmData.size)`. Verify `written == pcmData.size` (rejecting all negative error codes `< 0`, zero writes `== 0`, and partial writes `< pcmData.size`). On mismatch, log `$written/${pcmData.size}`, `runCatching { track.release() }`, and return `null`.
    4. **Post-write guard**: Read `val postWriteState = track.state`. If `postWriteState != AudioTrack.STATE_INITIALIZED`, log the actual `postWriteState`, `runCatching { track.release() }`, and return `null`.
    5. **Success**: Return `track` intact without calling `release()`.
* **1B. Synthesizer Wiring (`RadarAudioSynthesizer.kt`, `BikeBellAudioSynthesizer.kt`)**:
  * Delegate `validateLoadedStaticTrack(track, pcmData)` in both `RadarAudioSynthesizer.kt:305` and `BikeBellAudioSynthesizer.kt:485` to `StaticAudioTrackValidator.validateAndLoad(track, pcmData, TAG)`.
  * Preserve existing `@VisibleForTesting internal fun createAndValidateStaticTrack(pcmData, trackCreator)` seams and outer `try { ... } catch (t: Throwable) { runCatching { track?.release() }; ...; null }` exception-safety cleanup (single release on throw; no double-release on clean `null` return).
* **1C. Exhaustive Sibling Audit (`app/src/main/`)**:
  * Repo-wide grep across `app/src/main/` (`AudioTrack|MODE_STATIC|MODE_STREAM|STATE_NO_STATIC_DATA|STATE_INITIALIZED|STATE_UNINITIALIZED|SoundPool|MediaPlayer|ToneGenerator`) confirmed **exactly 2** `AudioTrack` / `MODE_STATIC` sites: `RadarAudioSynthesizer.kt` (5 tracks) and `BikeBellAudioSynthesizer.kt` (2 tracks). Zero other `AudioTrack`/`SoundPool`/`MediaPlayer` usages exist (`NavigationAudioAlertManager.kt` and `AutoPauseManager.kt` use `ToneGenerator`, unaffected).
* **1D. UI Consistency & SWE.2/SWE.3 (`REQ-PRO-114`)**: Zero UI/Compose/layout/string changes (`Localization Parity: N/A - 0 string changes`), zero SQLite schema changes, and zero `docs/architecture/detailed_design/` files cover radar/bell audio synthesizers.

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Baseline `wc -l` verified on `feature/ATT-10647` (`0` edits in `app/src/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `.../audio/StaticAudioTrackValidator.kt` | `0 (new)` | `<= 60 / 1,500` | DRY AOSP `MODE_STATIC` pre-write, full-write & post-write validator + leak-free release |
| `.../audio/radar/RadarAudioSynthesizer.kt` | `485` | `<= 485 / 1,500` | Delegate `validateLoadedStaticTrack()` to `StaticAudioTrackValidator` (`TAG = "RadarAudioSynth"`) |
| `.../audio/BikeBellAudioSynthesizer.kt` | `624` | `<= 624 / 1,500` | Delegate `validateLoadedStaticTrack()` to `StaticAudioTrackValidator` (`TAG = "BikeBellAudioSynth"`) |
| `.../test/.../RadarAudioSynthesizerTest.kt` | `236` | `<= 350 / 1,500` | Authentic AOSP `MODE_STATIC` happy/negative `@Tst("TST-TRK-063.2")` unit tests |
| `.../test/.../BikeBellAudioSynthesizerTest.kt` | `617` | `<= 720 / 1,500` | Authentic AOSP `MODE_STATIC` happy/negative `@Tst("TST-TRK-063.2")` unit tests |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-TRK-063.2.3`)**: Add `StaticAudioTrackValidator.kt` and update `validateLoadedStaticTrack()` in `RadarAudioSynthesizer.kt` and `BikeBellAudioSynthesizer.kt`.
3. **Step 2 (`TST-TRK-063.2`)**: Upgrade `@Tst("TST-TRK-063.2")` tests in `RadarAudioSynthesizerTest.kt` and `BikeBellAudioSynthesizerTest.kt` to model authentic AOSP `MODE_STATIC` (`STATE_NO_STATIC_DATA -> write(pcm) == pcm.size -> STATE_INITIALIZED`), pre-write `STATE_INITIALIZED`, pre-write `STATE_UNINITIALIZED` (0 `write()` calls), empty PCM, negative `write()`, partial/zero `write()`, post-write non-`STATE_INITIALIZED`, and exception throw release.
4. **Step 3 (Tier-1 Unit, Static Analysis & Live `emulator-5554` Verification)**: Run targeted JVM tests, `:app:detekt`, and live `emulator-5554` smoke via `python3 tools/agent_emulator.py exec --ensure -- ...` (install debug APK, start cycling workout / trigger bike bell and radar audio preview, capture filtered `adb -s emulator-5554 logcat` proving zero `AudioTrack entered STATE_UNINITIALIZED` or unexpected-state warnings on real AOSP `AudioTrack` and zero crashes/exceptions).
5. **Step 4 (Stage 5 Living Docs & Evidence Bundle)**: Promote `REQ-TRK-063` & `TST-TRK-063` to `[Verified]` (`tst_tracking_cockpit_part2.md <= 4,000` lines), sync indexes, author concise `docs/engineering/walkthroughs/ATT-10647_walkthrough.md`, and run `tools/auto_gate.py --ticket ATT-10647 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Preserves §3.4 warm `MODE_STATIC` replay (`pause() + playbackHeadPosition = 0 + play()`, zero `track.stop()`), `USAGE_MEDIA` (radar) / `USAGE_ALARM` (bike bell), `setPreferredDevice` routing, zero `Context` retention, finite volume/gain/pitch clamping, zero SQLite/string/UI changes; `Rule 81` production reachability verified (`TrackerService -> RadarAlertManager -> RadarAudioSynthesizer`, `RadarSettingsSection -> RadarAlertManager.playAudioPreview -> RadarAudioSynthesizer`, `TrackingTabsViewModel -> BikeBellAudioSynthesizer`).
* **Concurrency & Dispatcher Ownership**: `StaticAudioTrackValidator.validateAndLoad()` is stateless and executes synchronously during synthesizer track construction (`RadarAlertManager` init / `Dispatchers.Default` preview init / `TrackingTabsViewModel` bell init) before tracks are exposed to `synchronized(lock)` playback/close methods; zero new locks or shared mutable state introduced.
* **Failure & Rollback Behavior**: Every failure path (pre-write `STATE_UNINITIALIZED`/unknown state, empty PCM, negative/zero/partial `write()`, post-write non-`STATE_INITIALIZED`, or thrown `Throwable`) releases the native handle via `runCatching { track.release() }` and returns `null`, allowing `playTrack()`/`ring()`/`startRoll()` to degrade cleanly as no-ops; single-commit `feature/ATT-10647` enables clean atomic revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-TRK-063.2`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarAudioSynthesizerTest" --tests "com.atrainingtracker.trainingtracker.audio.BikeBellAudioSynthesizerTest" --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManagerTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
