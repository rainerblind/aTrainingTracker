# Multi-OS & 9-Language Emulator Sweep Archive

* **Requirement / Ticket**: `REQ-PRO-135` / `ATT-8222`, `ATT-9743`
* **Runner**: `python3 tools/run_multi_os_emulator_sweep.py`
* **Naming Convention**: `YYYY-MM-DD_sweep.md` + screenshot artifacts under `img/YYYY-MM-DD/`.
* **Scroll & Stress-Locale Protocol (`ATT-9743`)**: Scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) MUST be explicitly scrolled when inspecting stress locales (`de`, `pl`, `es`, `fr`, `pt`) so below-the-fold chip/button rows and mid-word orphan breaks (e.g., `"Ruheta / g"`) are captured and visually verified.
* **Device Safety**: Enforces `REQ-TST-004` (`emulator-*`-only, strictly serial 1-AVD-at-a-time execution; physical devices never targeted).
