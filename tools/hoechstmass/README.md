# Höchstmaß — The AAA Coding Framework
**Agile · Agentic · ASPICE — Precision Software Engineering with Autonomous AI Pairs**

> *„Power without control can become destructive. Power guided by intelligence becomes excellence.“*  
> — **ChatGPT**

> **Höchst·maß** `/ˈhøːçstˌmaːs/` *(German, neuter)* — ***Höchst-*** (*highest / supreme*) + ***-maß*** (*measure / precision*, as in *Maßarbeit* = bespoke precision craftsmanship): the utmost degree of engineering precision, rigor, and reliability.

---

## 🤖 Don't Read This Alone — Ask Your Agent

**Höchstmaß is an agent-first engineering framework.** Its real specification lives in machine-readable rules (`.agents/rules/`), executable skills (`.agents/skills/`), and the full protocol ([`docs/project_protocol.md`](docs/project_protocol.md)). Rather than memorizing pages of process prose, point your coding agent directly at this directory and let it explain and tailor the framework to your project:

> **1. Understand the framework in 2 minutes**  
> *"Read `tools/hoechstmass/docs/project_protocol.md`, `.agents/rules/aspice_governance.md`, and `.agents/skills/`. Explain how Höchstmaß's 6-Stage risk-tiered AAA workflow works, what changes for me as the human PO, and how it compares to my current workflow."*
>
> **2. Inspect the honest empirical data**  
> *"Summarize the Lean AAA v2 experiment results, the Gemini vs. Claude dual-vendor audit lessons, and the honest ASPICE capability status (`PA 1.1`–`PA 5.2`) from `tools/hoechstmass/docs/project_protocol.md`."*
>
> **3. Bootstrap it step by step (Stage 1A → `AAA+`)**  
> *"Help me adopt Höchstmaß in this repo: adapt `docs/coding_standards.md` and `docs/design_guidelines.md` to my tech stack, wire `.agents/` and `templates/`, and walk me through starting at Stage 1A before scaling toward `AAA` sprints and `AAA+` continuous 3-Schicht operations."*

---

## What Is AAA? (From the Inside Out)

Höchstmaß sits between chaotic **"Vibe Coding"** and slow waterfall bureaucracy by nesting three layers from the **inside out**:

1. **ASPICE (Core Task Structure)**: A risk-tiered **6-Stage** lifecycle (**Stage 1** Analysis → **Stage 2** Req & Test Spec → **Stage 3** Impl Plan + Code Lock → **Stage 4** Construction → **Stage 5** Verification & Walkthrough → **Stage 6** Cold Final Review), with deterministic automated gates and explicit human sign-off.
2. **Agentic (Adversarial Execution)**: No model grades its own homework — authoring (`agent1`) and auditing (`agent2`) alternate model tiers (`pro` ↔ `flash`), reinforced by cross-vendor critiques (**Claude** codebase/ASPICE audits and **ChatGPT** cold-eye UX reviews). Every action and quote keeps strict human-vs-AI provenance.
3. **Agile (Outer Cadence)**: Atomic tickets are bundled into sprints with upfront PO screening, parallel disjoint-Epic execution, unified human review, and closed-loop retrospectives.

## 5-Layer Swiss Cheese Defense

Defects only reach production if they slip through five statistically decorrelated barriers — **Layer 1** (executing agent) through **Layer 5** (cross-vendor **Claude** & **ChatGPT** audits), targeting $P(\text{escaped defect}) = \prod_{i=1}^{5} p_i$:

![Höchstmaß 5-Layer Swiss Cheese Defense Model](assets/swiss_cheese_layers.svg)

## Honest Empirical Results (Lean AAA v2)

Evaluated in a controlled two-week production experiment (`KW48–KW49`, 40 shifts, 339 tickets, `846 SP`) against the `KW47` baseline:
* **Higher delivery, less prose**: Weekly velocity rose **`+35.1%`** (`313 → 423 SP/wk`) and production code share rose **`+11.1 pp`** (`18.6% → 29.7%`), while per-ticket prose dropped **`-66.8%`** and living spec churn dropped **`-85.7%`**.
* **Stronger real gates, zero field escapes**: Tier-A Gate 3 hit `71.5%` yield, Stage 6 Cold Review intercepted `45.2%` of tickets, and post-release `field-escape` bugs stayed **`0`**.
* **No inflated ASPICE claims**: Blind dual-vendor audits exposed a systematic producer-vendor upward offset; Höchstmaß therefore publishes only the stricter independent **Claude** profile (**`9/15` CL 1, `0/15` CL 2**) and marks Levels 2–5 explicitly as **`[Target / Not Yet Claimed]`**.

## Progressive Adoption Ladder (`Stage 1A → AAA+`)

Do not jump straight into unattended 24/7 multi-agent shifts on day one — climb intentionally (details in [`docs/project_protocol.md`](docs/project_protocol.md) and [`docs/management/schichtbetrieb.md`](../../docs/management/schichtbetrieb.md)):
* **Stage 1A (Human-Gated)** → review every stage deliverable while calibrating rules & standards.
* **Stage 1B (Ticket-Autonomous)** → agents execute all stages per ticket; human performs only Final Review.
* **Stage 2 (`AAA` — Agile Agentic ASPICE)** → sprint-level parallel lanes, risk tiers (`A`/`B`/`C`), automated gates & retros.
* **Stage 3 (`AAA+` — Automatic Agile Agentic ASPICE)** → continuous 3-Schicht delivery (`01_Früh`, `02_Spät`, `03_Nacht`) via a Two-Tier Master Orchestrator ↔ Fresh Per-`Schicht` Coordinator, deterministic `Schichtwechsel`, persistent **Schichtbuch**, and decoupled PO queues.

## Where Your Agent Finds Everything

| Path | Purpose |
| :--- | :--- |
| [`docs/project_protocol.md`](docs/project_protocol.md) | Full protocol, ISO/IEC 33020 `PA 1.1`–`PA 5.2` roadmap, Lean AAA v2 scorecard, Dual-Vendor audit & `AAA+` ladder |
| [`.agents/rules/aspice_governance.md`](.agents/rules/aspice_governance.md) | Universal **9 Core** in-sprint governance rules |
| [`.agents/skills/`](.agents/skills/) | 12 project-agnostic agent skills (`stage1`–`stage6`, `sprint-planner`, `schicht-orchestrator`, `jira-workflow`, `regression-bisect`, `brainstormer`, `release-manager`) |
| [`templates/`](templates/) & [`docs/`](docs/) | Starter deliverables, coding standards, design guidelines & community governance |
| [`tools/`](tools/) & [`examples/`](examples/) | Reference CLI automation scripts and Android Jetpack Compose scaffold |

## Entry Barrier & Human Discipline

Höchstmaß is **not** a zero-effort plug-and-play toy. It requires dedicated issue-tracker/role automation (`agent1`, `agent2`, `coordinator`, `human`) and real **Human Discipline**: resisting ad-hoc hacks outside tickets, respecting the Code Lock, and investing focused human attention in upfront screening and final acceptance. For teams willing to pay that price — with their agents as guides — the payoff is a fast, deterministic, auditable engineering engine.
