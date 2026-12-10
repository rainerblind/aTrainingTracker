---
name: schicht-orchestrator
description: Project-agnostic Master Orchestrator skill for AAA+ (Automatic Agile Agentic ASPICE) continuous 3-Schicht autonomous delivery. Enforces deterministic sequential Schichtwechsel handoffs between a lightweight Master Orchestrator and fresh Per-Schicht Coordinators with zero race conditions and zero cross-Schicht context drift.
---

# Skill: schicht-orchestrator (`AAA+` Shift Operations)

## Overview
This skill implements **Stage 3 (`AAA+` — Automatic Agile Agentic ASPICE)** of the Höchstmaß progressive adoption ladder via a **Two-Tier Master $\leftrightarrow$ Per-`Schicht` Coordinator** topology:
* **Tier 0 — Master Orchestrator**: One ultra-lightweight long-lived conversation holding zero ticket/code context. Owns strictly the `Schichtwechsel` schedule (`05:00` / `15:00` / `22:00` local time), the deterministic state machine (`IDLE -> RUNNING -> CLOSING -> RUNNING`), clean baseline verification on `develop`, and spawning a fresh Coordinator for each new `Schicht`.
* **Tier 1 — Per-`Schicht` Coordinator (Schichtführer)**: A brand-new top-level conversation spawned per `Schicht` (`YYYY-MM-DD_01_Früh`, `YYYY-MM-DD_02_Spät`, `YYYY-MM-DD_03_Nacht`). Owns strictly one `Schicht`: Ceremony 1, parallel disjoint-Epic JIT execution across isolated worktrees, Ceremony 2 Lean Tier-2 integration, persistent **Schichtbuch** (`docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`), `--no-ff` merge to `develop` + immutable tag, then notifies Master `SCHICHT_CLOSED` and stops cleanly.

## Guardrails
1. **Hard Cut — Never Two Overlapping Coordinators**: Only one `Schicht` Coordinator may operate on the active `sprint/<SCHICHT_NAME>` integration branch at any time.
2. **References Over Copies**: The persistent Schichtbuch records ticket keys, branch names, commit SHAs, verification metrics, and file paths — never duplicated prose or code dumps.
3. **Trust, But Verify**: Every incoming `Schicht` Coordinator bootstraps directly from Git (`develop`, `sprint/*`, `feature/*`), the issue tracker, the latest Schichtbuch, QA audit, and risk register — never from the previous Coordinator's chat history.

## 3-Phase Deterministic `Schichtwechsel` Protocol

### Phase 1 — Wrap-up & Freeze (Closing `Schicht` Coordinator on `CLOSE_SCHICHT`)
1. Freeze merges onto `sprint/<CLOSING_SCHICHT>`.
2. Snapshot any dirty tracked/untracked work on active `feature/<KEY>` worktrees (`wip(<KEY>): pre-Schichtwechsel snapshot`) **before** terminating lane subagents.
3. Terminate active subagents and reap any orphaned build/test workers or idle emulators before running the Lean Tier-2 Integration Gate.
4. Execute Lean Tier-2 Gate (incremental build, lint, targeted/integration tests, governance & baseline checks).
5. Write the persistent **Schichtbuch** (`docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` covering baseline SHA, delivered tickets/SP, preserved hot WIP carryovers, test/lint evidence, decisions/retro proposals, QA audit, and risk delta) and roll up insights into the rolling weekly retro ticket.
6. Merge `sprint/<CLOSING_SCHICHT>` `--no-ff` into `develop`, create an immutable annotated tag + release manifest, archive completed `Final Review (Human)` items into the decoupled PO Acceptance queue, notify Master `SCHICHT_CLOSED`, and stop cleanly.

### Phase 2 — Handoff & Hygiene Check (Master Orchestrator)
1. Confirm `develop` is clean and zero `sprint/*` branches remain (`state = IDLE`).
2. Run optional host memory hygiene and archive old idle `Schicht` conversations.
3. Query active carryover WIP and the PO-approved queue; if eligible work exists, spawn a fresh `Schicht` Coordinator conversation for the new window (skip spawning an empty `Schicht` when both queues are empty).

### Phase 3 — Shift Bootstrap (*Trust, But Verify* — New `Schicht` Coordinator)
1. Reload governance rules (`.agents/rules/aspice_governance.md`), inspect `git status` / `develop`, query the issue tracker, and read the latest Schichtbuch, QA audit, and risk register.
2. Branch `sprint/<NEW_SCHICHT>` from updated `develop`, carry active WIP (`carryover-wip`), pull 1 highest-ranked disjoint-Epic ticket per free lane via Just-in-Time pull (`pack-sprint --lanes 3`), record Ceremony 1 risk review, and start parallel execution.
