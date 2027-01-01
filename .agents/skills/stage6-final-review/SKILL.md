---
name: stage6-final-review
description: Executes Stage 6 ('Final Review (Agent)') of the agile ASPICE lifecycle. Conducts an independent, zero-context, adversarial Cold Final Review (Anthropic Claude claude-sonnet-5-5-high M405 for Tier A with tagged M532 fallback; Model "flash" Hydrogen High M530 for Tier C; Model "pro" Gemini Helium xhigh M562 for routine Tier B; strictly Model "inherit" Gemini 4 Neon High M532 for complex/graphical Tier B or bounce escalations) of git diff sprint/<SPRINT_NAME>...feature/<KEY>, enforces up to 5 autonomous healing bounces on feature/<KEY>, and triggers atomic --merge-ticket squash onto sprint/<SPRINT_NAME> strictly post-PASS before advancing to 'Final Review (Human)'.
---

# Skill: stage6-final-review

## Overview
This skill guides the agent through **Stage 6 (`Final Review (Agent)` / Gate 6)**. While Stages 1–5 (`Analysis` $\rightarrow$ `Test Spec` $\rightarrow$ `Implementation Plan` $\rightarrow$ `Implementation` $\rightarrow$ `Test`) are executed by a persistent Epic-scoped subagent pair (`Rule 7.2`, `Rule 7.4`), **Stage 6 (`Final Review (Agent)`)** introduces an orthogonal Swiss Cheese defensive barrier ($p_6$).

A freshly spawned **Cold Reviewer** — with **zero shared conversational history** from Stages 1–5 — acts as a **skeptical, adversarial Principal Engineer** auditing the ticket branch diff (`git diff sprint/<SPRINT_NAME>...feature/<KEY>`) and machine-generated evidence bundle (`docs/engineering/test_evidence/tickets/<KEY>/`) *before* atomic squash integration onto `sprint/<SPRINT_NAME>` and *before* the ticket reaches the human Product Owner (`Final Review (Human)`), with up to **5 autonomous healing bounces** (`BOUNCE 1/5 .. 5/5`, `ATT-9546`).

### Second-Vendor Routing & Quota/Outage Fallback Provenance (`ATT-9546`, `ATT-10105`, `ATT-10563`)
* **`tier-a` (High Risk)**: Check `swarm(action="models", all=true)` first. When Claude quota > `0%`, spawn an independent **Anthropic Claude** conversation via `agentapi new-conversation --model=claude-sonnet-5-5-high --title="Stage 6 (Claude): <KEY>"` (`planModel=MODEL_PLACEHOLDER_M405`) passing the ticket key, `feature/<KEY>`, `git diff sprint/<SPRINT_NAME>...feature/<KEY>`, evidence bundle path, and Coordinator `conversationId` callback. The reviewer executes `final-review-verdict <KEY> PASS|BOUNCE ... --vendor anthropic --model claude-sonnet-5-5-high --reviewer-conv-id=<CONV_ID> --plan-model=MODEL_PLACEHOLDER_M405` and replies `STAGE6_DONE <KEY> PASS|BOUNCE` via `agentapi send-message`.
* **0% Quota Zero-Wait Fast-Path (`ATT-10563`)**: Always inspect `swarm(action="models", all=true)` BEFORE spawning any Claude conversation. If **both** `claude-sonnet-5-5-high` (`M405`) and `claude-opus-5-5-high` (`M402`) report `0%` quota remaining, fall back immediately (`0s` wait, zero probe conversations spawned, no `--probe-conv-id` required) to Gemini 4 Neon (High) with `--fallback-reason=claude_quota_exhausted`.
* **3-Minute Parallel Sonnet + Opus Probe (`ATT-10105`, `ATT-10563`, `Q49-01`)**: Whenever quota > `0%` and `claude-sonnet-5-5-high` (`M405`) stalls at `0` planner steps (or an upstream outage is suspected), probe **`claude-sonnet-5-5-high` (`M405`) and `claude-opus-5-5-high` (`M402`, `planModel=MODEL_PLACEHOLDER_M402`, registered as `anthropic` in `KNOWN_STAGE6_PLAN_MODEL_VENDORS`) IN PARALLEL** with a **3-minute** stall threshold (cutting worst-case outage wait from `20 min` sequential to `3 min` parallel; NO GPT models). If Opus responds, complete the independent review with `--vendor anthropic --model claude-opus-5-5-high --reviewer-conv-id=<CONV_ID> --plan-model=MODEL_PLACEHOLDER_M402`.
* **60-Minute Schicht Circuit Breaker & Resumed Bounce Refreshed Probes (`ATT-10563`, `ATT-11028`)**: Once one fresh 3-minute parallel probe confirms both Sonnet (`M405`) and Opus (`M402`) stalled at `0` steps (`>= 3 min`), subsequent `tier-a` tickets within the next **60 minutes** (`<= 60 min`) may fall back immediately (`0s` wait) to Gemini 4 Neon (High) by citing that timestamped circuit-breaker probe (`--circuit-breaker --probe-ts=<ORIGIN_UTC> --sonnet-probe-conv-id=<M405_ID> --opus-probe-conv-id=<M402_ID>`). Once `> 60 min` elapses, a fresh 3-minute parallel Sonnet+Opus probe is mandatory. On **resumed Stage 6 bounce re-reviews** (same `--reviewer-conv-id` that already authored a prior `[FINAL REVIEW (AGENT) — BOUNCE X/5]` comment on `<KEY>`), when healing exceeds 60 minutes, the resumed reviewer may cite a freshly executed post-bounce parallel Sonnet+Opus probe (`probe.created_at > prior_bounce_dt`, `0` steps, stalled `>= 180s` and `<= 60 min` old at verdict time) without killing or re-spawning the reviewer conversation; first-pass reviewers and replacement reviewers remain strictly bound by pre-spawn `reviewer.created_at - probe.created_at >= 180s` (`ATT-10790`).
* **Controlled Gemini Fallback (`claude_quota_exhausted` | `anthropic_upstream_outage`) & Mandatory Provenance (`ATT-10105`, `ATT-10563`, `Q49-02`, `ATT-10050` S-01)**: Only if **both** `claude-sonnet-5-5-high` (`M405`) and `claude-opus-5-5-high` (`M402`) are unavailable — either both at `0%` quota (`--fallback-reason=claude_quota_exhausted`, `0s` fast-path) OR a fresh 3-minute parallel probe confirms both stalled at `0` steps (`>= 3 min`) or an active `<= 60 min` circuit-breaker probe is cited (`--fallback-reason=anthropic_upstream_outage`, **strictly forward-looking** and NEVER retroactively reclassifying historical KW49 verdicts) — fall back to **Gemini 4 Neon (High)** (`Model: "inherit"`, `MODEL_PLACEHOLDER_M532`). `tools/jira_util.py` hard-enforces:
  1. Controlled `--fallback-reason` enum strictly in `{claude_quota_exhausted, anthropic_upstream_outage}` (unvalidated free text is rejected with exit `1`).
  2. Mandatory `--quota-probe`, `--reviewer-conv-id`, and `--plan-model` (exit `1` if omitted).
  3. Fresh per-verdict or valid `<= 60 min` circuit-breaker probe (`--probe-conv-id=<CLAUDE_PROBE_CONV_ID>`, distinct from `--reviewer-conv-id`, plus `--probe-ts=<ISO_UTC>` and `--circuit-breaker` when reusing an active `<= 60 min` Schicht circuit-breaker probe; un-timestamped or `> 60 min` probe reuse is rejected by `jira_util.py` and flagged as stale in `method_scorecard.py`).
  4. PO deviation visibility (`method_scorecard.py` surfaces `anthropic_upstream_outage` fallbacks and stale probe alerts while recognizing valid `<= 60 min` circuit-breaker citations) and post-hoc Claude re-review queue tracking in [`docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`](../../docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md).
* **`tier-b` / `tier-c` (3-Tier Google Routing & Explicit `--plan-model` Provenance — `Rule 7.2`, `ATT-10767`)**:
  On a `gemini-4-neon-high` Coordinator, `invoke_subagent` tiers resolve deterministically:
  * `Model: "flash"` = **Gemini 4 Hydrogen High** (`MODEL_PLACEHOLDER_M530`) $\rightarrow$ **`tier-c`** Stage 6 Cold Review.
  * `Model: "pro"` = **Gemini Helium xhigh** (`MODEL_PLACEHOLDER_M562`) $\rightarrow$ **routine `tier-b`** (non-graphical, non-complex) Stage 6 Cold Review.
  * `Model: "inherit"` = **Gemini 4 Neon High** (`MODEL_PLACEHOLDER_M532`) $\rightarrow$ strictly for **complex (`concurrency`/`DB`/`BLE`/`ANT+`/`DSP`) or graphical (`Rule 8.5` UI/Canvas/Chart/Icon) `tier-b` tasks** and **Stage 6 Bounce 2–5 escalations** — explicitly **NOT** `Model: "pro"`.
  Always pass explicit `--vendor google --model <model_id> --plan-model=<MODEL_PLACEHOLDER_...>` on Stage 6 verdicts (or allow `jira_util.py` to auto-resolve from `ANTIGRAVITY_CONVERSATION_ID` when omitted on non-Tier-A), e.g.:
  * `tier-c`: `--vendor google --model gemini-4-hydrogen-tiered-high --plan-model MODEL_PLACEHOLDER_M530`
  * Routine `tier-b`: `--vendor google --model gemini-helium-tiered-xhigh --plan-model MODEL_PLACEHOLDER_M562`
  * Complex/graphical `tier-b` or Bounce 2–5: `--vendor google --model gemini-4-neon-high --plan-model MODEL_PLACEHOLDER_M532`

---

## Mandatory Anti-Rubber-Stamping Rules

1. **Strict Scope Limit (1–3 Tickets Max per Review Turn/Subagent)**:
   - **NEVER** batch 10–16 tickets into a single Cold Reviewer invocation. Large batches cause LLM fatigue and superficial `git show --stat` rubber-stamping.
   - Each Cold Reviewer invocation MUST audit **1 ticket** (or at most **2–3 tightly coupled tickets** modifying the same subsystem) so it can read every modified production file and its callers/callees line by line.
2. **Strict Anti-Anchoring (Do NOT Read `walkthrough.md` First)**:
   - The Cold Reviewer MUST **NOT** read the implementing agent's `walkthrough.md`, `plan.md`, or `analysis.md` before auditing the code. Reading the author's self-justification anchors the reviewer and hides blind spots.
   - Start strictly from:
     1. The original Jira ticket requirements (`python3 tools/jira_util.py show <TICKET_KEY>`),
     2. The full production & test diff (`git diff sprint/<SPRINT_NAME>...feature/<KEY> -- app/src/main/ app/src/test/ tools/`), and
     3. The **full surrounding production source files** (`read_file` on the modified classes and their callers/callees in the `feature/<KEY>` worktree).
3. **Full Production Code Diff Inspection + Mandatory Live Emulator/Simulator Verification (`emulator-5554`) & Visual `read_file` Critique (`Rule 3.3`, ASPICE `SWE.6` / `SYS.5`)**:
   - Running only `git diff --stat` / `git show --stat` is a **severe governance violation**. You MUST read every line of production code in `git diff sprint/<SPRINT_NAME>...feature/<KEY>` plus the surrounding methods/classes in the `feature/<KEY>` working tree.
   - **Live Target Verification on `emulator-5554` & Simulators (All App UI / Compose / Activity / Fragment / Manifest / Resource / Service / Runtime Tickets — `ATT-9581`)**:
     1. Run **incremental** targeted unit tests strictly matching the ticket's modified/adjacent test classes using the **persistent warm verify worktree** (`~/.cache/att_wt_verify_warm` in detached `HEAD` at `feature/<KEY>` so `app/build/` stays warm across reviews in `~30–60s`, never corrupting `feature/<KEY>` or `sprint/<SPRINT_NAME>`, and keeping `ANT-Android-SDKs` clean without symlinks):
        `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/<KEY> --timeout 1800 --cmd-timeout 600 -- ./gradlew :app:testDebugUnitTest --rerun --tests <TicketTouchedSuites>`
        (**NEVER `--rerun-tasks`**, **NEVER `-PstampGitHash=true`**, and never bare `timeout <N> ./gradlew` without `--foreground` on a PTY; for Python-only/tooling diffs, run `python3 -m unittest -v tools/test_*.py`; defer full-repo `build.*` contract suites to the Lean Tier-2 `Schichtwechsel` Gate).
     2. **Non-UI `installDebug` Skip Guard (`ATT-9581`)**: Check whether `git diff sprint/<SPRINT_NAME>...feature/<KEY>` touches any UI, Compose, Activity, Fragment, Manifest, resource, Service, or Android runtime file via:
        `python3 device_testing/agent_emulator.py check-install-required --base sprint/<SPRINT_NAME> --head feature/<KEY>`
        If `INSTALL_REQUIRED=false` (pure tooling/docs/tests or pure JVM domain/parser logic with zero UI/runtime changes), **skip** Steps 2–5 (`installDebug` + emulator launch) cleanly and rely on the incremental JVM/Python unit tests + full diff/code audit.
     3. When `INSTALL_REQUIRED=true`, wrap the **entire** live emulator verification session (Steps 3–6 below: `installDebug` + `am start` + `uiautomator dump` + `input tap` + `logcat` + `screencap`) inside a single exclusive lock via **`python3 device_testing/agent_emulator.py exec --ensure -- bash -c '...'`** (`Rule 9.3`: acquires `/tmp/att_emulator.lock` as the outer lock, logs lock wait/hold telemetry to `stderr` + `~/.cache/att_emulator_lock_telemetry.jsonl`, and sets `ANDROID_SERIAL=emulator-5554` & `ATT_AGENT_MODE=1`; NEVER nest `agent_emulator.py exec` inside `parallel_sprint_lock.py`!). Inside that locked session, install the `feature/<KEY>` build via the warm verify worktree (`python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/<KEY> -- ./gradlew installDebug` — acquires `/tmp/att_build_merge.lock` strictly inside `/tmp/att_emulator.lock` and releases it before `adb` UI steps, reusing cached Kotlin/Java outputs without `-PstampGitHash=true`; verify fresh install via `Installed on 1 device.` and `adb -s emulator-5554 shell dumpsys package com.atrainingtracker.debug | grep lastUpdateTime`).
     4. Launch `com.atrainingtracker.debug` (`adb -s emulator-5554 shell am start -n com.atrainingtracker.debug/com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation`), navigate to the modified screen(s)/dialog(s), resolve tap coordinates deterministically via `uiautomator dump` before `adb -s emulator-5554 shell input tap`, and exercise the real interactive flow (including sensor simulators such as `device_testing/ble_radar_simulator.py`, mock streams, or seeded SQLite workouts).
     5. Inspect `adb -s emulator-5554 logcat -d` to verify zero crashes, zero self-cancelling coroutine exceptions (`ForgottenCoroutineScopeException`), zero ANRs, zero silent platform-state validator errors (e.g., `AudioTrack entered STATE_UNINITIALIZED`, GATT callback/CCCD errors, or unregistered `SensorManager` listeners), and zero multi-second UI stalls when a sensor is disconnected.
     6. Capture a live verification screenshot (`adb -s emulator-5554 exec-out screencap -p > /tmp/stage6_<KEY>_verify.png`) and inspect it with `read_file`.
     *(`--merge-ticket` acquires `/tmp/att_build_merge.lock` strictly after `final-review-verdict PASS`).*
   - **Mandatory `read_file` Visual Critique of All Screenshots & Images (`Rule 8.5`, `ATT-9743`)**:
     - Call `read_file` on **every** `.png`/`.jpg` asset created, modified, or referenced by the ticket (`docs/engineering/walkthroughs/img/*.png`, `docs/guide/img/*.png`, `docs/store_presence/screenshots/*.png`, and `/tmp/stage6_<KEY>_verify.png`).
     - Verify the 4-point Visual Self-Inspection Checklist: (1) *Orientation & Geometry*, (2) *Color Mapping & M3 Track/Stop-Dot Artifacts*, (3) *Typography & Wrapping/Ellipsizing* (explicitly treating **mid-word wrapping / awkward single-character orphan breaks** such as `"Ruheta / g"` [`ATT-9741`] on chips, segmented buttons, or buttons as a defect), and (4) *Touch Ergonomics & Finger Occlusion*.
     - For UI tickets touching multi-option chips, segmented buttons, or tab rows, verify that at least one **stress locale (`de` or `pl`)** was inspected in addition to `en` (or the Robolectric multi-locale overflow helper ran and passed) and that long cards/screens were scrolled so below-the-fold controls are visually checked.
     - Execute `BOUNCE` immediately if:
       * Any screenshot does not match its caption/section heading (swapped images or legacy V4 XML views).
       * Any screenshot shows an idle/unstarted workout (`"Nicht gestartet"`, `0,0 km/h`, `-- bpm`), a zoomed-out world map (zoom level 0), or scrolled content overlapping the Android status bar.
       * Any chip, segmented button, or button shows mid-word wrapping / single-character orphan breaks (`"Ruheta / g"`), clipping, or unintended ellipsizing, or below-the-fold controls on long cards were left uninspected / unverified in a stress locale (`de` or `pl`).
       * Badges, icons, or text are illegible at phone scale, or chart axes violate domain/physiological semantics (e.g., inverted effort direction).
   - **4-Point Real-Device Failure-Mode Audit**:
     1. *Self-Cancelling Composable Scopes*: Never launch an async action on a `rememberCoroutineScope()` inside a conditional Composable (`if (showBanner)`) that disappears when clicked (must use `viewModelScope` or screen-level scope).
     2. *Existing SQLite / SharedPreferences Upgrade Path*: New columns/fields (e.g., `disModelNumber`) must handle already-paired devices in an existing user database where the field is initially `null` or empty.
     3. *Sensor Threshold Hysteresis*: Warning colors or UI state transitions driven by live sensor streams must include hysteresis/deadbands so boundary values (e.g., `50.0 km/h`) do not oscillate at 1–5 Hz.
     4. *Disconnected Sensor Fast-Fail*: Stop-time / sync hooks must check connectivity/advertising state before blocking UI transitions for 15–45 seconds.
4. **Adversarial Bug-Hunter Mindset & `tier-c` Behavior-Change Guard (`ATT-9542`)**:
   - Do **not** look for excuses to pass a ticket. Assume the implementing pair missed at least one subtle edge case, lifecycle race, sibling screen/protocol, or unit mismatch, and actively hunt for it. If you find *any* genuine defect, incomplete wiring, compiler warning, broken edge case, or governance discrepancy, you **MUST** execute `BOUNCE` (never excuse or rationalize it in `<thinking>`).
   - **`tier-c` Fast Lane Verification (`ATT-9542`)**: On `tier-c` tickets (which intentionally omit per-ticket stage documents and run on Flash), verify targeted tests (or UI screenshots) pass AND inspect whether the diff changes user-visible behavior. If a `tier-c` ticket alters user-visible behavior without updating living `REQ`/`TST` specs, **BOUNCE** requiring either the `REQ`/`TST` update or upward escalation via `python3 tools/jira_util.py --as coordinator set-tier <KEY> tier-b --reason "Changes user-visible behavior"`.
5. **Mandatory `Pros` vs. `Cons / Defects Identified` & *"Would You Recommend Its Approval?"* Gate (`Rule 63` — `ATT-4670`)**:
   - For every ticket, explicitly formulate **Pros** and **Cons / Defects Identified**, and answer the question: ***"Would you recommend its approval?"***
   - Whereas Ceremony 2 (under *"No code changes during Review"*) turned *Cons / Defects Identified* into *"Accept with Follow-Up Bug Ticket"*, **Stage 6 (`Final Review (Agent)`)** exists to heal those defects *before* the human review: **if *Cons / Defects Identified* is non-empty, your answer to *"Would you recommend its approval?"* MUST be `NO — BOUNCE`**, returning the ticket to `Implementation` so it is fixed immediately rather than deferring a follow-up ticket.

---

## 6-Point Adversarial Code & Architecture Audit (`--as agent2`)

For each ticket in `Final Review (Agent)`, trace the implementation across all 6 dimensions:

1. **End-to-End Execution & Lifecycle Trace (Callers $\rightarrow$ Callees $\rightarrow$ Storage/UI)**:
   - Open the modified production classes and trace every caller and callee.
   - Are new classes, methods, dialogs, `SensorType` enums, or settings preferences actually wired and reachable from live production entry points (`Rule 81`)?
   - What happens across lifecycle boundaries: workout pause/resume/stop, new workout start (are accumulators/buffers cleared?), sensor disconnect/reconnect (are listeners re-registered or leaked?), app backgrounding/process recreation, or dialog dismissal?
2. **Math, Units, & Protocol Forensics**:
   - Check every formula, threshold, and unit conversion: milliseconds vs. seconds, UTC epoch vs. monotonic/relative timestamps, `m/s` vs. `km/h`, `<` vs. `<=`, window boundary off-by-one errors, division by zero, `NaN`/`Infinity` propagation, and null/empty collection handling.
   - Check hardware/file protocol and Android platform state-machine lifecycles (AOSP `AudioTrack.MODE_STATIC` starting in `STATE_NO_STATIC_DATA` and reaching `STATE_INITIALIZED` only post-`write()`, ANT+ vs. BLE `BluetoothGatt` callback/CCCD state transitions, `SensorManager` listener registration/unregistration, FIT/TCX/GPX timestamp & field semantics, SQLite cursor/transaction safety).
3. **Sibling & Counterpart Parity**:
   - If a bug was fixed or a feature added in one place (e.g., `AdvancedTuningScreen`, BLE radar, or workout export), did the author miss its sibling counterpart (e.g., `AdvancedTuningDialog`, ANT+ radar, `LegacyImportEngine`, or dark/light theme)?
4. **Concurrency, Threading, & 1-Hz Loop Performance**:
   - Is any SQLite query, SharedPreferences read, object allocation, or uncached baseline calculation happening on the Main UI thread or inside a 1-Hz sensor callback?
   - Are shared mutable state / `SnapshotStateObserver` / coroutine flows accessed safely across threads?
   - Are there any new Kotlin/Java compiler warnings (e.g., always-true/false conditions, unchecked casts, deprecated APIs)?
5. **UI/UX, Material 3 Guidelines (`docs/design_guidelines.md`), & 9-Language Localization**:
   - Are any user-facing strings hardcoded in Kotlin or English-only instead of localized across all 9 language `strings.xml` files?
   - Can Compose layouts collapse to `0px` height/width, clip text, or leave ghost tap targets when hidden?
   - **Mandatory `docs/design_guidelines.md` Bounce Triggers** (execute `BOUNCE` immediately if any of these appear in the diff):
     - **Binary / 3-Way Exclusive Choices**: Using `FilterChip` instead of `SingleChoiceSegmentedButtonRow` / `SegmentedButton(..., icon = {})` (or `TuningSegmentedButtonRow`).
     - **Expert Settings (`ui/settings/tuning/categories/`)**: Using raw unscaled `Switch(`, raw `Slider(`, raw `FilterChip(`, custom `titleSmall` headings, or nested `ElevatedCard(` inside an `ExpertCategoryCard` instead of the standardized components in `TuningFormControls.kt` (`TuningToggleItem`, `TuningSliderItem`, `TuningSegmentedButtonRow`, `TuningDropdownRow`).
     - **Side-by-Side Action Buttons & Stress-Locale (`de`/`pl`) Chip/Button Wrapping (`ATT-9743`)**: Side-by-side `Row` buttons where longer German labels (e.g., *"Messung speichern"*) wrap onto two lines on phone screens, multi-option chips / segmented buttons / tab rows exhibiting mid-word wrapping or single-character orphan breaks (e.g., `"Ruheta / g"`, `ATT-9741`) in stress locales (`de`/`pl`) or missing stress-locale / scrolled below-the-fold verification, or where a warning/discard recommendation still highlights the "Save" button as the filled primary CTA instead of swapping primary/secondary emphasis.
6. **Test Authenticity & Hygiene Verification**:
   - Inspect `git diff sprint/<SPRINT_NAME>...feature/<KEY> -- app/src/test/`. Do the unit tests instantiate and exercise the **real production class/method**, or do they test a tautological mock / local copy that would pass even if the production code were deleted?
   - **Platform State-Machine Validator Mandate (`ATT-10788` / `Q51-01`, `docs/coding_standards.md` §5.1a)**: Whenever the diff adds or modifies an Android platform-state validator (`AudioTrack`, `BluetoothGatt`, `Sensor` / `SensorManager`), verify at least one real platform state-machine test (e.g., Robolectric `ShadowAudioTrack` / `ShadowBluetoothGatt` / `ShadowSensorManager`, or authentic AOSP initial-to-terminal state transitions such as `STATE_NO_STATIC_DATA -> write() -> STATE_INITIALIZED`) or an explicit on-device/emulator smoke step asserting real framework init and clean `logcat`. **BOUNCE** if tests only stub terminal states upfront (e.g., stubbing `AudioTrack.STATE_INITIALIZED` pre-`write()`).
   - **Lean Android Testing Pyramid & Anti-Fragmentation Bounce Trigger (`ATT-11088`, `REQ-PRO-195`, `Rule 8.10.4`, `docs/coding_standards.md` §5.4a)**: Inspect `git diff sprint/<SPRINT_NAME>...feature/<KEY> -- app/src/test/` and **BOUNCE** if the diff: (a) introduces an unnecessary net-new `<= 3`-test Robolectric micro-file when a canonical component or screen test suite already exists (or exceeds **1** consolidated Robolectric `createComposeRule()` UI test class per screen/dialog); (b) wraps pure-JVM-testable ViewModel, reducer, repository, formatter, math, or parser logic in `RobolectricTestRunner` without requiring `createComposeRule()` UI, real SQLite/Android lifecycle, or `§5.1a` platform shadows; or (c) converts a retired signature-only `Class.forName("...Kt")` reflection stub 1-for-1 into a new Robolectric class instead of deleting it and repointing `@Tst` to pure-JVM or consolidated screen suites.
   - Are there any cross-ticket collateral files accidentally included in `feature/<KEY>`?
   - Are tier-appropriate deliverables present (`tier-a`: 4 canonical deliverables `docs/engineering/{analysis,test_specs,plans,walkthroughs}/<KEY>_*.md`; `tier-b`: combined `docs/engineering/tickets/<KEY>.md`; `tier-c`: zero per-ticket stage docs per `Rule 8.4`) and all `REQ-XXX` / `TST-XXX` marked `[Verified]`? (Enforced deterministically by `jira_util.py`).
   - **Opt-In MedTech Profile Gate (`ATT-10844`)**: *Applies ONLY if ticket carries `medtech-profile` or touches physiological ECG/HRV/respiration modules (skip on ordinary tickets).* Verify pure-JVM DSP segregation (§3.2 of `docs/engineering/medtech/iec62304_profile.md`), required Hazard/SOUP/Use-Error/Dossier evidence, and **BOUNCE** immediately on any CE/EU MDR/FDA/"medical-grade"/diagnostic claim or missing `🐞` non-medical ECG disclaimer.

---

## Recording the Stage 6 Verdict (`final-review-verdict`)

> **Shell Safety Mandate (`ATT-9519` / Finding C-05)**: **NEVER** pass review text inside double-quoted bash strings (`"..."`) because bash executes backticked identifiers as commands and silently strips them. Always pass review text via **`@file`** or single-quoted stdin heredoc (**`- <<'EOF'`**).

### Case A — `BOUNCE` (5-Bounce Healing Loop $\rightarrow$ `Implementation` / `Analysis` / `Zu erledigen`)
Whenever **any** functional bug, lifecycle leak, math/unit flaw, missing counterpart wiring, compiler warning, fake test, or documentation defect is found:
```bash
python3 tools/jira_util.py --as agent2 final-review-verdict <TICKET_KEY> BOUNCE - --bounce-target=implementation <<'EOF'
h3. Cold Final Review (Agent) — Defect Report
* *Finding 1 (<Category>)*: <Exact File:Line & root cause explanation>
* *Finding 2 (<Category>)*: <Exact File:Line & root cause explanation>
* *Required Fix*: <Concrete code & test remediation required>
* *Verification*: <Exact test command that must pass>
EOF
```
- **Bounces `1/5` through `5/5`**:
  1. `jira_util.py` tags the comment `[FINAL REVIEW (AGENT) — BOUNCE X/5]`, transitions `<TICKET_KEY>` back to `Implementation` (or `Analysis` / `Zu erledigen`), reopens target/downstream subtasks where Jira allows, and assigns `<TICKET_KEY>` to `agent1`. Because `feature/<KEY>` was NOT prematurely merged, `sprint/<SPRINT_NAME>` remains completely unpolluted.
  2. The implementing agent/pair fixes the defect on `feature/<KEY>`, runs the targeted tests and `verify_requirement_governance.py`, re-submits Stage 4/5 (`submit-stage` / `gate-verdict`, reusing active/reopened subtasks or numbered bounce subtasks when `Erledigt` has `transitions: []`), commits cleanly on `feature/<KEY>`, and advances back to `Final Review (Agent)`.
  3. The Cold Reviewer re-audits `git diff sprint/<SPRINT_NAME>...feature/<KEY>` and records `final-review-verdict <TICKET_KEY> PASS - <<'EOF'` (or another `BOUNCE`).
- **Escalation After 5 Bounces (`> 5`)**:
  - If a 6th bounce is triggered, `jira_util.py` automatically tags `[FINAL REVIEW (AGENT) — ESCALATED AFTER 5 BOUNCES]`, transitions `<TICKET_KEY>` to `Final Review (Human)`, and assigns it to `human` so the Product Owner can inspect the disputed `feature/<KEY>` branch during Ceremony 2 without an infinite loop or unapproved sprint-branch pollution.

### Case B — `PASS` (`I.O.` $\rightarrow$ Atomic Sprint Merge & `Final Review (Human)`)
Only when all 6 adversarial audit dimensions are verified clean (or after all bounced defects have been healed and re-verified), record the `PASS` verdict via `@file` or single-quoted stdin heredoc (`- <<'EOF'`) with explicit `--vendor`, `--model`, `--plan-model`, and `--reviewer-conv-id` provenance, and then execute the single atomic `--merge-ticket` squash onto `sprint/<SPRINT_NAME>` (`parallel_sprint_lock.py` refuses squash-merge if no `[FINAL REVIEW (AGENT) — PASS]` verdict record exists on the ticket):
```bash
python3 tools/jira_util.py --as agent2 final-review-verdict <TICKET_KEY> PASS - \
  --vendor <anthropic|google> --model <model_id> --plan-model <MODEL_PLACEHOLDER_...> --reviewer-conv-id <CONV_ID> <<'EOF'
h3. Cold Final Review (Agent) — Executive Summary
* *Commit*: <FEATURE_HEAD_SHA>
* *What Changed*: <1-2 concise bullets summarizing the production change>
* *Adversarial Audit Checks*: <Specific callers, lifecycle paths, math boundaries, and counterpart classes inspected>
* *Pros (Was ist gut/gelungen?)*:
  * <Clean architectural separation, invariant protection, realistic test assertions>
* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch, verbesserungsbedürftig oder unvollständig?)*:
  * <Enumerate any observed flaws/quirks, or 'Keine kritischen Mängel festgestellt'>
* *Würdest du das freigeben? (Freigabe-Empfehlung)*:
  * **JA — Freigabe empfohlen** (bzw. **NEIN — BOUNCE** if any defect found) mit prägnanter Begründung.
* *Requirements & Tests Verified*: <REQ-XXX / TST-XXX> (<TestClassName> — 100% pass)
* *Residual Risk / Human Focus*: <Low/Medium — specific area for PO spot-check on Pixel 10 if applicable>
EOF
```
This atomically verifies deliverable/requirement hygiene, validates presence of the mandatory review ceremony questions, posts `[FINAL REVIEW (AGENT) — PASS]`, transitions `<TICKET_KEY>` to `Final Review (Human)`, and assigns it to `human`. Immediately upon `PASS` receipt (`Final Review (Human)`), the Coordinator launches `--merge-ticket` in the background to integrate `feature/<KEY>` onto `sprint/<SPRINT_NAME>` as strictly one squashed atomic commit (`REQ-PRO-125`) **and in parallel** runs `python3 tools/jira_util.py --as coordinator pack-sprint <SPRINT_ID> --lanes 3` and dispatches the newly pulled disjoint-Epic ticket's Stage 1–3 Author subagent (in its isolated `Workspace: "share"` worktree for lock-free analysis/spec/planning; never blocking lane refill behind `/tmp/att_build_merge.lock` while honoring `pack-barrier` fences per `ATT-11028`):
```bash
python3 tools/parallel_sprint_lock.py --merge-ticket <TICKET_KEY> --sprint sprint/<SPRINT_NAME> --summary "<TICKET_KEY>: <Concise Ticket Summary>"
```
