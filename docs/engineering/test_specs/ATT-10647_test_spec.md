# Stage 2 Requirement & Test Specification: ATT-10647 — Fix MODE_STATIC AudioTrack STATE_NO_STATIC_DATA Rejection

**Ticket**: [ATT-10647](https://atrainingtracker.atlassian.net/browse/ATT-10647) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Refined IDs**: `REQ-TRK-063.2.3`, `TST-TRK-063.2` (1:1 symmetric) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-18

---

## 1. Formal Requirement Refinement (`REQ-TRK-063.2.3` — `[Planned]`)
* **System Requirement(s)**: `SYSREQ-TRK-005` (restores `SYSREQ-TRK-006` audio conformance; zero new `SYSREQ-*` or `SYS.3` external interfaces)
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit (plus On-Device / Emulator Smoke)
* **Living Shards**: `docs/requirements/req_tracking_cockpit_part2.md` (`v1.0.154`), `docs/tests/tst_tracking_cockpit_part2.md` (`v1.0.283`)

### Refined Normative Clause (`REQ-PRO-161` `Q1`–`Q5` Compliant — Single `SHALL`)
* **`REQ-TRK-063.2.3`** (*AOSP MODE_STATIC Lifecycle Validation & Native Handle Release*): Static audio track creation in `RadarAudioSynthesizer` and `BikeBellAudioSynthesizer` (via shared `StaticAudioTrackValidator`) SHALL enforce the authentic AOSP `MODE_STATIC` lifecycle—rejecting `AudioTrack.STATE_UNINITIALIZED` (or any pre-write state other than `STATE_NO_STATIC_DATA`/`STATE_INITIALIZED`) prior to `write()`, requiring non-empty PCM with complete `write(pcmData, 0, pcmData.size) == pcmData.size`, and verifying post-write `AudioTrack.STATE_INITIALIZED`—immediately logging the actual state or write result, releasing any failed or throwing native handle, and returning `null` so playback calls degrade safely without handle leaks or illegal-state crashes.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-063.2.3` in `docs/requirements/req_tracking_cockpit_part2.md` (`TST-TRK-063.2` in `docs/tests/tst_tracking_cockpit_part2.md`).
2. **Historical Origin & Commit Trace**: `85790a1b` (`ATT-5086`), `ATT-5649`, `68d5765c` (`ATT-10218` — introduced `REQ-TRK-063.2.3` & `validateLoadedStaticTrack()`).
3. **Root Reason for Existing Formulation**: `ATT-10218` added native handle validation to prevent leaks and illegal-state crashes on HAL allocation or write failures, but checked `track.state != STATE_INITIALIZED` before `write()` while mocks returned `STATE_INITIALIZED` pre-write, inadvertently rejecting real AOSP `MODE_STATIC` tracks starting in `STATE_NO_STATIC_DATA (2)`.
4. **Preservation of Core Invariants**: Retains zero handle leaks across every failure/exception branch, §3.4 warm `MODE_STATIC` replay (`pause() + playbackHeadPosition = 0 + play()`, zero `track.stop()`), `USAGE_MEDIA`/`USAGE_ALARM`, `setPreferredDevice` speaker routing, zero `Context` retention, finite volume/gain/pitch guards, zero SQLite/UI/string changes.

---

## 2. 9-Language Localization Parity Audit
`Localization Parity: N/A - 0 string changes` (zero added, modified, or removed string keys across EN, DE, ES, FR, IT, JA, NL, PL, PT).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-TRK-063.2")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-TRK-063.2` (Happy Path — Authentic AOSP) | `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt` | **Given** a newly constructed `MODE_STATIC` `AudioTrack` in `STATE_NO_STATIC_DATA (2)` that transitions to `STATE_INITIALIZED (1)` upon `write(pcm, 0, pcm.size) == pcm.size` (and also pre-write `STATE_INITIALIZED`), **When** `createAndValidateStaticTrack()` runs, **Then** `write()` is called once with exact bounds, `release()` is NOT called, and the initialized track is returned. | `REQ-TRK-063.2.3` |
| `TST-TRK-063.2` (Pre-Write Failure) | `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt` | **Given** an `AudioTrack` in `STATE_UNINITIALIZED (0)` pre-write (or empty PCM `ByteArray(0)`), **When** `createAndValidateStaticTrack()` runs, **Then** `write()` is NEVER called, `track.release()` is called once, and `null` is returned. | `REQ-TRK-063.2.3` |
| `TST-TRK-063.2` (Write Failure / Partial / Throw) | `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt` | **Given** a track in `STATE_NO_STATIC_DATA` where `write()` returns `< 0` (`ERROR_INVALID_OPERATION` / `ERROR_DEAD_OBJECT`), returns partial bytes (`< pcm.size`, incl. `0`), or throws `IllegalStateException`, **When** `createAndValidateStaticTrack()` runs, **Then** `track.release()` is called once and `null` is returned. | `REQ-TRK-063.2.3` |
| `TST-TRK-063.2` (Post-Write Failure) | `RadarAudioSynthesizerTest.kt`, `BikeBellAudioSynthesizerTest.kt` | **Given** a track in `STATE_NO_STATIC_DATA` where `write()` returns `pcm.size` but post-write `track.state` remains `STATE_NO_STATIC_DATA` (or becomes `STATE_UNINITIALIZED`), **When** `createAndValidateStaticTrack()` runs, **Then** `track.release()` is called once and `null` is returned. | `REQ-TRK-063.2.3` |
| `TST-TRK-063.2` (Live AOSP Smoke) | `emulator-5554` (`adb logcat`) | **Given** the debug APK installed on live `emulator-5554`, **When** a cycling workout starts and bike bell / radar audio preview triggers, **Then** `logcat` contains zero `AudioTrack entered STATE_UNINITIALIZED` / unexpected-state warnings from `RadarAudioSynth` or `BikeBellAudioSynth` and zero crashes/exceptions. | `REQ-TRK-063.2.3` |
