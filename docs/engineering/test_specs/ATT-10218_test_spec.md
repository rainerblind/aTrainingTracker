# Stage 2 Requirement & Test Specification: ATT-10218 — Radar Alert Manager, AudioTrack & Spatial Math Resilience

**Ticket**: [ATT-10218](https://atrainingtracker.atlassian.net/browse/ATT-10218) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Refined IDs**: `REQ-TRK-063` (`.2.3`, `.3.3`, `.6.4`), `REQ-TRK-065` (`.1.3`, `.2.2`, `.3.3`, `.3.4`, `.5.5`), `TST-TRK-063` (`.2`, `.3`, `.6`), `TST-TRK-065` (`.1`–`.4`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-16

---

## 1. Formal Requirement Refinements (`REQ-TRK-063`, `REQ-TRK-065` — `[Planned]`)
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-006` (zero new `SYSREQ-*` or `SYS.3` external interfaces)
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit
- **Living Shards**: `docs/requirements/req_tracking_cockpit_part2.md` (`v1.0.144`), `docs/tests/tst_tracking_cockpit_part2.md` (`v1.0.267`)

### Added Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant — Single `SHALL` per Sub-Requirement)
* **`REQ-TRK-063.2.3`** (*AudioTrack Initialization Validation & Native Handle Release*): Static audio track creation in `RadarAudioSynthesizer` and `BikeBellAudioSynthesizer` SHALL verify `AudioTrack.STATE_INITIALIZED` and non-negative PCM write results, immediately releasing any uninitialized or failed native handle and returning `null` so playback calls degrade safely without native handle leaks or illegal-state crashes.
* **`REQ-TRK-063.3.3`** (*Zero-Max-Volume Speaker Boost Guard*): Before computing a boosted speaker volume for `AudioManager.STREAM_MUSIC`, `RadarAlertManager` SHALL verify `getStreamMaxVolume(STREAM_MUSIC) > 0` and skip hardware volume boosting safely whenever the reported maximum stream volume is non-positive.
* **`REQ-TRK-063.6.4`** (*Structured Cancellation & Lock-Free Alert IPC*): `RadarAlertManager` SHALL rethrow `CancellationException` during reactive configuration collection and release its telemetry state lock prior to executing `AudioManager`, `Vibrator`, `AudioTrack`, or `RadarSnoozeController` IPC so Main-thread restore and teardown callbacks cannot contend with 4–8 Hz radar alert IPC.
* **`REQ-TRK-065.1.3`** (*Finite Spatial Gain & Playback Parameter Guard*): `RadarSpatialAudioMath.computeStereoGains()` and `RadarAudioSynthesizer` playback gain/volume clamping SHALL reject non-finite (`NaN`, `±Infinity`) inputs with safe centered/bounded defaults so corrupt telemetry never propagates `NaN` to `AudioTrack.setVolume()` or `setStereoVolume()`.
* **`REQ-TRK-065.2.2`** (*Finite Approach-Speed Pitch Guard*): `RadarSpatialAudioMath.computeSpeedPitch()` SHALL return neutral pitch `1.0f` whenever `approachSpeedMps` is `null` or non-finite (`!isFinite()`), preventing `NaN` or `±Infinity` from crashing `PlaybackParams`.
* **`REQ-TRK-065.3.3`** (*Chime-Restore Lane-State Preservation*): Post-chime audio focus and speaker-volume restoration SHALL preserve active `laneTrackStates` (clearing only on `stop()`/`release()` or departed-target pruning) so active target cooldowns and lateral tracking survive every chime.
* **`REQ-TRK-065.3.4`** (*Finite Lateral-Offset Transition Guard*): `RadarSpatialAudioMath.isLaneChangeToSafePassing()` SHALL return `false` whenever either the prior or current lateral offset is non-finite (`NaN` or `±Infinity`).
* **`REQ-TRK-065.5.5`** (*Off-Main Preview Synthesis, Application Context & Focus/Boost Parity*): Standalone Settings audio preview (`RadarAlertManager.playAudioPreview()`) SHALL execute PCM synthesis and track creation off the UI thread, bind cached preview audio resources strictly to `applicationContext` (never retaining an `Activity`), apply transient audio focus ducking and speaker volume boost/restore parity when no active tracking manager exists, and restore/release preview audio state cleanly in `releasePreviewSynthesizer()`.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-063` and `REQ-TRK-065` in `docs/requirements/req_tracking_cockpit_part2.md` (`TST-TRK-063`, `TST-TRK-065` in `docs/tests/tst_tracking_cockpit_part2.md`).
2. **Historical Origin & Commit Trace**: `85790a1b` (`ATT-5086`), `28fb9956` (`ATT-5120`), `1ad742ba` (`ATT-6709` — duplicated `laneTrackStates.clear()` into `restoreRunnable`), `6f43d744` (`ATT-6705`), `ccb56bcf` (`ATT-7580`), `a63fb34d` (`ATT-10548`).
3. **Root Reason for Existing Formulation**: `laneTrackStates.clear()` was copy-pasted alongside `restoreSpeakerVolumeLocked()` in `ATT-6709`; `createStaticTrack()` assumed `AudioTrack` throws on failure; standalone preview bypassed focus/boost/off-Main dispatch; `coerceIn()` assumed finite inputs and `maxVol >= 1`.
4. **Preservation of Core Invariants**: Retains warm `MODE_STATIC` replay (zero `track.stop()`, §3.4), `USAGE_MEDIA`/`USAGE_ALARM`, monotonic `elapsedRealtime()` debounce/cooldowns, `< 800 ms` `FAST_APPROACHING` bypass, `SYSTEM_DEFAULT` speaker boost & centered stereo collapse without headphones, synchronous `stop()`/`restoreRunnable` restore, `RadarSnoozeController` manual-resume override ordering, zero SQLite/string/UI-layout changes.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (zero new or modified string keys across EN, DE, ES, FR, IT, JA, NL, PL, PT).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-TRK-*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-TRK-063.2` | `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt` | **Given** static track creation returns `STATE_UNINITIALIZED` or `write()` returns `< 0`, **When** `createStaticTrack()` runs, **Then** `track.release()` is called, `null` is returned, and `play()`/`ring()`/`startRoll()` degrade safely without throwing; non-finite volume/gain/pitch inputs are safely clamped. | `REQ-TRK-063.2.3`, `REQ-TRK-065.1.3` |
| `TST-TRK-063.3` | `RadarAlertManagerTest.kt` | **Given** `getStreamMaxVolume(STREAM_MUSIC) == 0` with speaker boost enabled, **When** an alert chime triggers, **Then** boost skips safely without `IllegalArgumentException` or `setStreamVolume()` calls. | `REQ-TRK-063.3.3` |
| `TST-TRK-063.6` | `RadarAlertManagerTest.kt` | **Given** `tuningConfigFlow` throws `CancellationException`, **When** `RadarAlertManager` collects it, **Then** `CancellationException` propagates cleanly; **Given** `vibrate()`/`AudioManager` IPC runs during `onRadarStateUpdated()`, **When** concurrent `restoreRunnable`/`stop()` executes, **Then** `stateLock` is not held across IPC and zero deadlock occurs. | `REQ-TRK-063.6.4` |
| `TST-TRK-065.1`, `.2` | `RadarSpatialAudioMathTest.kt` | **Given** `Float.NaN`, `+Infinity`, or `-Infinity` inputs, **When** `computeStereoGains()`, `computeSpeedPitch()`, and `isLaneChangeToSafePassing()` run, **Then** they return `(1.0f, 1.0f)`, `1.0f`, and `false` respectively. | `REQ-TRK-065.1.3`, `REQ-TRK-065.2.2`, `REQ-TRK-065.3.4` |
| `TST-TRK-065.3` | `RadarAlertManagerTest.kt` | **Given** a target triggers a lane-change tick and the 350 ms `restoreRunnable` executes, **When** subsequent jitter frames arrive within `3,000 ms`, **Then** `laneTrackStates` is preserved and zero duplicate ticks fire (clearing only on `stop()`/`release()` or departed-target `retainAll`). | `REQ-TRK-065.3.3` |
| `TST-TRK-065.4` | `RadarAlertManagerTest.kt`, `RadarSettingsSectionTest.kt` | **Given** `activeInstance == null` and an `Activity` context, **When** `playAudioPreview()` runs, **Then** `applicationContext` is used (never retaining the `Activity`), audio focus + speaker boost + 350 ms restore parity apply, `releasePreviewSynthesizer()` restores & closes cleanly, and `RadarSettingsSection` dispatches preview taps onto the background `previewDispatcher`. | `REQ-TRK-065.5.5` |
