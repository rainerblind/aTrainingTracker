# Stage 1: Problem Domain & Root Cause Analysis — ATT-10647: Fix MODE_STATIC AudioTrack STATE_NO_STATIC_DATA Rejection

**Ticket**: `ATT-10647` (`2 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-18_01_Früh` (`3239bf98`) | **Branch**: `feature/ATT-10647` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Domain Problem & Root Cause Analysis
* **Field Failure Evidence**: On real Android hardware (Google Pixel 10, `5.0.0-dev-2026-12-16_03_Nacht-74be946d`, workout `2026-12-17_060455`), all **5 radar alert tracks** in `RadarAudioSynthesizer` (`approach`, `fastThreat`, `allClear`, `disconnect`, `laneChangeTick`) and both **bike bell tracks** in `BikeBellAudioSynthesizer` (`singleStrike`, `roll`) logged `AudioTrack entered STATE_UNINITIALIZED; releasing handle` at workout start, immediately released their native handles, and returned `null` — completely silencing both safety-critical radar threat chimes and the cockpit bike bell.
* **Verified Root Cause (Regression from `ATT-10218` / `68d5765c`)**:
  * In `RadarAudioSynthesizer.kt:305-323` and `BikeBellAudioSynthesizer.kt:485-503`, `validateLoadedStaticTrack(track, pcmData)` evaluates `if (track.state != AudioTrack.STATE_INITIALIZED)` **before** calling `track.write(pcmData, 0, pcmData.size)`.
  * Per AOSP `AudioTrack` contract for `AudioTrack.MODE_STATIC`:
    1. A validly constructed `MODE_STATIC` `AudioTrack` begins in `AudioTrack.STATE_NO_STATIC_DATA` (`2`), **not** `AudioTrack.STATE_INITIALIZED` (`1`).
    2. It transitions `STATE_NO_STATIC_DATA (2) -> STATE_INITIALIZED (1)` **only after** `track.write(...)` loads the static PCM buffer.
    3. Native allocation failure is signaled by `AudioTrack.STATE_UNINITIALIZED` (`0`).
  * `ATT-10218` unit tests missed this defect because mocked `AudioTrack` instances were stubbed to return `STATE_INITIALIZED` *before* `write()` was called.

---

## 2. Independent Peer Review, Codebase Audit & Blind Spots (4-Augen-Prinzip — Rules 68–70)
1. **Exhaustive `app/src/main/` Audio API Audit**:
   | File | Audio API | Affected? | Notes |
   | :--- | :--- | :---: | :--- |
   | `.../audio/radar/RadarAudioSynthesizer.kt` (`485` LoC) | `AudioTrack` (`MODE_STATIC`, 5 tracks) | **YES** | `validateLoadedStaticTrack()` (`:305-323`) rejects `STATE_NO_STATIC_DATA` pre-write |
   | `.../audio/BikeBellAudioSynthesizer.kt` (`624` LoC) | `AudioTrack` (`MODE_STATIC`, 2 tracks) | **YES** | `validateLoadedStaticTrack()` (`:485-503`) rejects `STATE_NO_STATIC_DATA` pre-write |
   | `.../routes/NavigationAudioAlertManager.kt` | `ToneGenerator` | No | Zero `AudioTrack` / `MODE_STATIC` usage |
   | `.../tracker/autopause/AutoPauseManager.kt` | `ToneGenerator` | No | Zero `AudioTrack` / `MODE_STATIC` usage |
   * Zero other `AudioTrack`, `MODE_STATIC`, `MODE_STREAM`, `SoundPool`, or `MediaPlayer` sites exist anywhere in `app/src/main/`.
2. **Blind Spots Uncovered Beyond Ticket Prompt**:
   * **Partial / Zero-Byte Static Write Truncation & Empty PCM**: Checking only `written < 0` admits `written == 0` or partial writes (`0 < written < pcmData.size`), silently truncating chimes/bells. Enforcing `pcmData.isNotEmpty()` and `written == pcmData.size` rejects negative error codes (`< 0`), zero writes, and partial writes alike.
   * **Diagnostic Log Fidelity & Non-Canonical Pre-Write States**: Logging `"entered STATE_UNINITIALIZED"` unconditionally when `state != STATE_INITIALIZED` masked `STATE_NO_STATIC_DATA (2)` in field logs. Rejecting `preWriteState != STATE_NO_STATIC_DATA && preWriteState != STATE_INITIALIZED` (and post-write `postWriteState != STATE_INITIALIZED`) while logging the actual state integer avoids misleading telemetry.
   * **DRY Drift Risk (`docs/coding_standards.md` §1.1)**: `ATT-10218` duplicated identical `validateLoadedStaticTrack` logic across both synthesizers. Extracting one shared `internal object StaticAudioTrackValidator` (`com.atrainingtracker.trainingtracker.audio`) called by `validateLoadedStaticTrack()` in both classes guarantees single-source lifecycle parity while retaining per-class `TAG` logs and `@VisibleForTesting` `createAndValidateStaticTrack` seams.
3. **Side-Effect & Caller Compatibility Check**: `RadarAlertManager` (`TrackerService` + Settings preview) and `TrackingTabsViewModel` (bike bell) consume the returned `AudioTrack?` via `playTrack()`/`ring()`/`startRoll()` warm replay (`pause() + playbackHeadPosition = 0 + play()`), which requires `STATE_INITIALIZED` post-write and remains 100% intact. Existing unit tests injecting `audioTrackFactory = { mockk(relaxed = true) }` bypass `createStaticTrack()` and stay 100% green.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-063.2.3` (*AudioTrack Initialization Validation & Native Handle Release*) in `docs/requirements/req_tracking_cockpit_part2.md` and `TST-TRK-063.2` in `docs/tests/tst_tracking_cockpit_part2.md`.
2. **Historical Origin & Commit Trace**: `85790a1b` (`ATT-5086`, radar audio engine), `bac64ff9`/`ATT-5649` (bike bell warm static replay), and `68d5765c` (`ATT-10218`, added `REQ-TRK-063.2.3` & `validateLoadedStaticTrack()`).
3. **Root Reason for Existing Formulation**: `ATT-10218` added `validateLoadedStaticTrack()` to prevent native `AudioTrack` handle leaks and `IllegalStateException` crashes when HAL allocation fails (`STATE_UNINITIALIZED`) or `write()` returns an error code. Its wording omitted the AOSP `MODE_STATIC` pre-write (`STATE_NO_STATIC_DATA`) vs. post-write (`STATE_INITIALIZED`) transition order.
4. **Preservation of Core Invariants**: Preserves zero native `AudioTrack` handle leaks on `STATE_UNINITIALIZED`, write error, partial write, post-write non-`STATE_INITIALIZED`, or exception; preserves §3.4 warm `MODE_STATIC` replay (zero `track.stop()`), `USAGE_MEDIA` (radar) / `USAGE_ALARM` (bike bell), speaker routing (`setPreferredDevice`), zero `Context` field retention, finite volume/gain/pitch guards, zero SQLite/UI/localization changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`2 SP`, `tier-a`, no split)**: Shared `StaticAudioTrackValidator.kt`, `validateLoadedStaticTrack()` wiring in `RadarAudioSynthesizer.kt` and `BikeBellAudioSynthesizer.kt`, authentic AOSP `MODE_STATIC` unit tests in `RadarAudioSynthesizerTest.kt` and `BikeBellAudioSynthesizerTest.kt`, living spec refinement (`REQ-TRK-063.2.3`, `TST-TRK-063.2`), and live `emulator-5554` verification confirming zero `STATE_UNINITIALIZED` warnings on real AOSP `AudioTrack`.
* **Out of Scope**: `RadarAlertManager.kt`, `RadarAudioFocusBoostController.kt`, `ToneGenerator` classes, UI/Compose screens, SQLite schemas, or localization strings (`0` string changes).

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-TRK-063.2.3` in `docs/requirements/req_tracking_cockpit_part2.md` (`REQ-PRO-161` `Q1`–`Q5` compliant) and `TST-TRK-063.2` in `docs/tests/tst_tracking_cockpit_part2.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: None — restores conformance with existing `SYSREQ-TRK-005` / `SYSREQ-TRK-006`; zero new external interfaces, HAL sensors, or permissions.
* **Affected Architecture Elements**: New `StaticAudioTrackValidator.kt` (`<= 60 / 1,500` LoC), `RadarAudioSynthesizer.kt` (`485 -> <= 485 / 1,500` LoC), `BikeBellAudioSynthesizer.kt` (`624 -> <= 624 / 1,500` LoC). No SWE.3 `docs/architecture/detailed_design/` files cover radar/bell audio (`0` SWE.3 updates required).
* **Verification Impact & Test Surface**: `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt`, `RadarAlertManagerTest.kt`, `ArchitectureConformanceContractTest.kt`, plus live `emulator-5554` real-AOSP `AudioTrack` logcat verification.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — directly restores safety-critical cycling rearview radar threat chimes and cockpit bike bell on real Android hardware. Mitigated by strict pre-write/full-write/post-write validation, `runCatching { track.release() }` leak safety on every failure branch, authentic AOSP state-transition unit tests, live emulator check, and Gate 3 review prior to `app/src/` edits.
