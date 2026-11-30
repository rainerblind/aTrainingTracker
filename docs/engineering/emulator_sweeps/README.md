# Multi-OS & 9-Language Emulator Sweep Archive

* **Requirement / Ticket**: `REQ-PRO-135`, `REQ-TST-005` / `ATT-8222`, `ATT-9743`, `ATT-9922`
* **Runner**: `python3 tools/run_multi_os_emulator_sweep.py`
* **Naming Convention**: `YYYY-MM-DD_sweep.md` + screenshot artifacts under `img/YYYY-MM-DD/`.
* **Scroll & Stress-Locale Protocol (`ATT-9743`)**: Scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) MUST be explicitly scrolled when inspecting stress locales (`de`, `pl`, `es`, `fr`, `pt`) so below-the-fold chip/button rows and mid-word orphan breaks (e.g., `"Ruheta / g"`) are captured and visually verified.
* **Extended Instrumented Suite (`REQ-TST-005` / `ATT-9922`)**:
  * **Weekly & Pre-Release Execution**: Run the full on-device instrumented suite on `emulator-5554` wrapped inside the exclusive emulator lock (`Rule 9.3`):
    ```bash
    python3 tools/agent_emulator.py exec --ensure -- ./gradlew connectedDebugAndroidTest
    ```
    This executes `GoldenWorkoutE2eAndroidTest`, `ActivityLifecycleResilienceAndroidTest`, `MultiLocaleUiSweepAndroidTest`, `DeepSubscreensMultiLocaleComposeAndroidTest`, `DialogsMultiLocaleComposeAndroidTest`, `SystemInterfaceIntegrationAndroidTest`, `AppSmokeAndroidTest`, and card visual tests on real Android ART.
  * **Daily `Schicht` Cadence (`Rule 7.5`)**: Do **not** run full `connectedDebugAndroidTest` on every daily ticket unless `app/src/androidTest/` is modified; daily Tier-1 loops execute targeted JVM unit tests (plus `:app:compileDebugAndroidTestKotlin` only when `androidTest/` changes) so `Schicht` velocity remains fast.
* **Device Safety**: Enforces `REQ-TST-004` (`emulator-*`-only, strictly serial 1-AVD-at-a-time execution; physical devices never targeted).
