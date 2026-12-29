# Canonical ASPICE 4.0 Audit Evidence Store: aTrainingTracker

**Document Identifier**: `ASPICE-AUDITS-ATT`  
**Standard**: ASPICE 4.0 `SUP.1.BP1` (Ensure independence of quality assurance), `SUP.1.BP5` (Summarize & communicate QA results/records — PAM 3.1 `SUP.1.BP6`)  
**Governing Ticket**: [ATT-8212](https://atrainingtracker.atlassian.net/browse/ATT-8212), [ATT-9517](https://atrainingtracker.atlassian.net/browse/ATT-9517) | **Requirement**: `REQ-PRO-096`  
**Cadence**: Weekly ("in der Regel wöchentlich", $\le 7$ days)  
**Dual Vendors**: Google Gemini + Anthropic Claude  

> **Historical Citation Correction (`ATT-9517`, Finding `C-03`)**: Prior revisions of this README and archived 2026-11-15 / 2026-11-21 audit headers cited `GP 2.1.6` for QA independence and PAM 3.1 `SUP.1.BP6` for quality records. Under ASPICE PAM 4.0, `GP 2.1.6` is interface management (*Manage the interfaces between involved parties*), QA independence is **`SUP.1.BP1`**, and quality reporting/records is **`SUP.1.BP5`**. Archived 2026-11-15 and 2026-11-21 audit records remain preserved verbatim without retroactive alteration (with the reconciliation note in `2026-11-21_dual_vendor_aspice_audit.md` §4).

---

## Purpose & Scope
This directory serves as the canonical version-controlled repository for all independent cross-vendor ASPICE 4.0 process and evidence audits across aTrainingTracker.

To eliminate single-model bias and guarantee organizational/technical role independence (`SUP.1.BP1`), every weekly audit is performed independently by **both Google Gemini and Anthropic Claude**, evaluating:
1. **ASPICE VDA Scope Compliance**: SWE.1, SWE.2, SWE.3, SWE.4, SWE.5, SWE.6, SUP.1, SUP.8, SUP.9, SUP.10, MAN.3.
2. **Quality Gate Integrity**: Verification of Gate 1–5 verdicts against authentic repository evidence (detecting false passes or unverified gates).
3. **Living Documentation & Traceability Parity**: Bidirectional mathematical parity across master tables and domain shards (`docs/requirements/` $\leftrightarrow$ `docs/tests/`).
4. **Evidence Authenticity**: Ensuring no document claims activities that did not take place.

---

## File Naming Convention
* Standard format: `YYYY-MM-DD_dual_vendor_aspice_audit.md` (e.g. `2026-11-15_dual_vendor_aspice_audit.md`).
* Audits (along with Weekly Code Reviews, Multi-OS Emulator Sweeps, Full Test Suite runs, and Weekly Second-Vendor QA Samples `docs/engineering/qa_audits/weekly_qa_YYYY_KWww.md`) are automatically scheduled at `rank-top` of the Product Backlog via `tools/jira_util.py ensure-weekly-reviews` whenever `>= 6` days have elapsed since the latest completed record (`Rule 3.5`).

## Weekly Verification Checklist
* **Scoped Retro-Allowlist Check (`Rule 2.7` / `ATT-9902`)**: Default `verify_requirement_governance.py` on a freshly rolled sprint branch only scans `develop..HEAD` (0 `chore(ceremony2)` commits). Weekly ASPICE audits MUST explicitly scope the autonomous-close allowlist check to the audited week start:
  ```bash
  python3 tools/verify_requirement_governance.py --check-retro-allowlist --base-ref <week_start>
  ```
* **Weekly Second-Vendor QA Sample (`ATT-9546` / `Rule 3.5`)**: Cross-check `docs/engineering/qa_audits/weekly_qa_YYYY_KWww.md` and verify `quota_probe` / `agentapi` `planModel` provenance on any Tier-A Stage 6 fallback verdicts (`ATT-9902`).
