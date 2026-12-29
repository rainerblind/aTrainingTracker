# Rule 1.3 Documented Deviation (`Dokumentierte Abweichungserlaubnis`): ATT-9882

* **Deviation ID**: `DEV-RULE15-ATT9882`
* **Governing Ticket**: `ATT-9882` (*Set up GitHub Sponsors (`FUNDING.yml` & `README`) for Open-Source and Höchstmaß Supporters*, `Erledigt`, `V5.0.0`)
* **Remediation & Audit Reference**: `ATT-10795` (per `2026-KW51` Dual-Vendor ASPICE 4.0 Cross-Audit `ATT-10699`, Findings `G51-01` & `C51-05`)
* **Rule Deviated From**: `Rule 1.5` (`Interactive-PO` Direct-Commit Lane — mandatory `Interactive-PO:` / `Agent-Model:` trailers and ticket `manifest.json`)
* **Recorded Date**: `2026-12-21`

## 1. Exact Immutable Commits Covered
1. `5b708e67f9e7b1d8930b10a2d709ec8c20471320` (`2026-12-19T20:03:56+01:00`, Author: `Rainer Blind <rainer.blind@gmail.com>`)
   * Subject: `ATT-9882: Add GitHub Sponsors FUNDING.yml and README link`
   * Files touched: `.github/FUNDING.yml`, `README.md` (`0` gated `app/src/`, `tools/`, `build.gradle*`, or test paths).
2. `fdf5991eb8cea1faee361452c8cf41a7efde7d48` (`2026-12-19T20:24:09+01:00`, Author: `Rainer Blind <rainer.blind@gmail.com>`)
   * Subject: `ATT-9882: Remove ASPICE wording from README Sponsors bullet`
   * Files touched: `README.md` (`0` gated `app/src/`, `tools/`, `build.gradle*`, or test paths).

## 2. Rationale, Risk Assessment & Non-Modification Invariant
* **Root Cause**: The human Product Owner executed direct configuration/documentation commits on `develop` during live GitHub Sponsors onboarding one day after `ATT-10517` (`d39d8f80`) codified `Rule 1.5`, without appending `Interactive-PO:` / `Agent-Model:` trailers or generating `docs/engineering/test_evidence/tickets/ATT-9882/manifest.json`.
* **Risk Assessment**: **Negligible / Nil**. Only `.github/FUNDING.yml` and `README.md` were modified; zero Android production, test, build, or governance tooling files were touched, and `ATT-9882` was reviewed and accepted to `Erledigt` by the Product Owner on `2026-12-19`.
* **Why Git History Is Not Rewritten**: Rewriting `5b708e67` or `fdf5991e` on `develop` would invalidate immutable annotated `sprint/*` baseline tags (`sprint/2026-12-19_02_Spät`, `sprint/2026-12-19_03_Nacht`, `sprint/2026-12-20_01_Früh`, etc., `REQ-PRO-119.1`).

## 3. Corrective & Preventive Actions (`ATT-10795`)
1. **Manifest Dispositions**: Recorded `accepted-deviation:ATT-9882` in `docs/releases/sprint_2026-12-19_02_Spät/manifest.md`, `docs/releases/sprint_2026-12-19_03_Nacht/manifest.md`, and `docs/releases/sprint_2026-12-20_01_Früh/manifest.md` (and `Governance Disposition` support in `tools/baseline_manager.py`).
2. **SHA-Pinned Verifier Disposition**: `tools/verify_requirement_governance.py` recognizes strictly the two immutable commit SHAs above (`5b708e67f9e7b1d8930b10a2d709ec8c20471320`, `fdf5991eb8cea1faee361452c8cf41a7efde7d48`) while preserving `100%` `Rule 1.5` enforcement on all other commits.
3. **PO Friction Reduction**: Added `.gitmessage-interactive-po` and `python3 tools/po_weekly_session.py po-commit` for automatic `Interactive-PO:` / `Agent-Model:` trailer generation.
