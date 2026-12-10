# Höchstmaß — Automatic Agile Agentic ASPICE (`AAA+`)
**Precision Software Engineering with Autonomous AI Agents**

> **Höchst·maß** `/ˈhøːçstˌmaːs/` *(German, neuter)* — ***Höchst-*** (*highest / supreme*) + ***-maß*** (*measure / precision*, as in *Maßarbeit* = bespoke craftsmanship): the utmost degree of engineering precision, rigor, and reliability.

*(Currently incubated inside `aTrainingTracker` under `tools/hoechstmass/`; structured to stand alone as its own repository.)*

---

## The Core Idea: Built From the Inside Out (`ASPICE → AAA+`)

Modern software development is split between two uncomfortable extremes. On one side are teams already leaning heavily on AI coding agents — moving fast with **"Vibe Coding,"** yet increasingly uneasy about waves of changes whose side effects nobody fully understands; many adopters already feel the urge to have a second agent review the first agent's changes. On the other side are teams still hesitant to adopt AI coding at all, sticking to slow, heavy processes because they don't trust unconstrained agents near serious software.

**Höchstmaß** turns that review instinct into a disciplined, maybe somewhat excessive engineering process. Instead of inventing ad-hoc rules for AI, it builds on proven methods trusted for decades:

### 1. **ASPICE** — The Engineering Core
Automotive SPICE (ASPICE) is a proven engineering discipline from safety-critical automotive software. Its core rule is simple: **never jump straight into code.** Understand the problem, specify requirements and tests, plan the architecture, implement cleanly, and verify objectively.

At its heart is **bidirectional traceability (`REQ ↔ TST`)**: every requirement links to its test, and every test links back to its requirement. Requirements without tests are worthless — they are just unverified wishes. Tests without requirements are equally worthless — they merely confirm the current behavior; without knowing *why* a test exists, nobody can tell a real invariant from an accidental detail.

For humans alone, however, ASPICE often feels like slow, painful bureaucracy — writing and maintaining specs, plans, test matrices, and traceability links by hand is tedious.

### 2. **Agentic ASPICE** — Why AI + ASPICE Works So Well
When AI coding agents run an ASPICE workflow, the classic weaknesses of both sides **cancel each other out**:

* **ASPICE fixes AI's weaknesses:** Autonomous agents move at 100× speed and naturally take the path of least resistance — skipping edge cases, hallucinating assumptions, or losing the plot as context windows fill up. ASPICE's deliberate *speed bumps* (plan before code, independent adversarial review where no model grades its own homework, deterministic checks, and living specs on disk) give agents **guardrails and infinite context**.
* **AI fixes ASPICE's weakness:** Agents thrive on structured specifications and never get bored maintaining specs, walkthroughs, and traceability links. The rigor that exhausts humans takes agents seconds — and turns erratic code generation into repeatable engineering.
* **Bidirectional traceability turns tests into real guardrails:** Tests protect every already-working feature. Agents are free to change and refactor code as long as all tests stay green — and because of bidirectional traceability (`REQ ↔ TST`), green tests imply that all specified requirements still hold. Even when a test fails, the agent can follow the link back to the requirement to judge whether it genuinely broke required behavior or whether the test itself was imperfectly written — preventing unintended side effects, silent regressions, and blind test-weakening.

### 3. **Agile Agentic ASPICE (`AAA`)** — Adding Sprints Around the Core
Single-ticket Agentic ASPICE already delivers solid work, but a human supervising one ticket at a time still becomes a clocked **"agent babysitter."**

Wrapping an **Agile sprint cadence** around Agentic ASPICE changes the human's role and turns the workflow into a self-improving loop:
* **Half-day sprints instead of 1–3 weeks:** Traditional human sprints last one to three weeks; because AI agents execute dramatically faster, `AAA` compresses a full sprint down to **roughly half a day**. You plan in the morning and let the agents work through the tickets during the day; in the evening you hold the review and retrospective, immediately followed by planning the overnight sprint — waking up the next morning to the next review, retro, and planning cycle.
* **Focused human leverage:** Instead of constant micro-prompting, the human invests focused time where judgment actually matters — prioritizing and screening the backlog at sprint start, answering hard decisions, and reviewing finished increments at sprint end.
* **Continuous improvement through the Retrospective:** Every failure, slip, or friction point during a sprint is discussed in the retrospective and turned into concrete improvements. Originally, we expected the retro to be mainly a channel for human feedback — yet in practice, the agents themselves began using the exact same channel to surface friction, debug edge cases, and improve the rules and underlying scripts that power their skills.

### 4. **Automatic Agile Agentic ASPICE (`AAA+`)** — The Continuous Factory (*Schichtbetrieb*)
Half-day sprints are remarkably productive — yet they create a very real pain point: review, retrospective, and planning can easily take **up to two hours** (not counting brainstorming sessions). If you cannot spare that block in the morning or evening to close one sprint and kick off the next, the entire engine sits idle — and missing a single handoff costs you half a day of `AAA` execution, roughly **one to two weeks of traditional work**.

Once sprints run reliably, automating the cadence itself is a genuine game-changer. **`AAA+`** breaks that bottleneck by turning Agile sprints into a **continuous 3-*Schicht* software factory (*Schichtbetrieb*)** *(German: Schicht = industrial work shift)* — delivering relentless, round-the-clock engineering progress on your schedule, not the sprint clock's:
* **Fresh context & parallel lanes every *Schicht*:** A lightweight orchestrator runs consecutive *Schichten* (`01_Früh`, `02_Spät`, `03_Nacht`), starting each *Schicht* with a fresh coordinator, a clean context window (so context rot never accumulates), and parallel agent lanes working concurrently on independent epics.
* **Deterministic *Schichtwechsel* handoffs:** Each *Schicht* integrates verified work, records a persistent *Schichtbuch*, and passes in-flight work cleanly to the next *Schicht*.
* **Decoupled human & machine cadences:** Agents pull PO-approved work just-in-time and deliver verified tickets into a human acceptance queue — running continuously while **the human keeps exclusive authority over priorities, final acceptance, and releases**.

---

## A Fair Warning: Entry Barrier & Human Discipline

Höchstmaß is **not** a zero-effort plug-and-play toy — and you do **not** start at `AAA+` on day one. Teams climb this exact ladder from the inside out: starting with human-gated single tickets and adding autonomy only as trust, rules, and tooling mature.

It also requires dedicated issue-tracker/role separation (`agent1`, `agent2`, `coordinator`, `qa`, `human`) and real **Human Discipline**: resisting quick hacks outside tickets, respecting the code lock, and investing focused human attention in prioritization and final acceptance. For engineers willing to pay that price — with their own agents as guides — the payoff is a fast, auditable, continuously running software factory.

---

## 🤖 Now Ask Your Agent (All the Little Gears)

The core idea above is straightforward — **but making it work in practice is like fine clockwork: dozens of small gears have to mesh in perfect alignment.** Risk tiers, quality gates, role separation, branch isolation, living specifications, independent reviews, and *Schichtwechsel* handoffs all interlock.

Trying to document every single gear in static prose so that every reader — from curious newcomer to seasoned systems architect — immediately gets the right level of detail is practically impossible.

**The good news:** every gear is *already* specified in full, unambiguous detail inside `.agents/rules/`, `.agents/skills/`, and `docs/project_protocol.md` — because the agents themselves run on these exact files.

So instead of wading through a static manual, **point your own AI coding agent at this folder and turn it into your personal guide.** You control the zoom level (*"explain it like I'm 5"* vs. *"give me all the technical details"*), ask follow-up questions, challenge assumptions, and explore how it fits your own workflow:

> **1. Explore at your own depth (ELI5 ↔ Full Detail)**  
> *"Read `docs/project_protocol.md`, `.agents/rules/aspice_governance.md`, and `.agents/skills/` in this Höchstmaß folder. Start with an 'explain it like I'm 5' explanation of how all the gears fit together — then pause for my questions so we can zoom into whatever details I want."*  
> *(Or replace the second sentence with: "Give me all the technical details on risk tiers, gates, multi-vendor reviews, and `AAA+` Schichtbetrieb.")*
>
> **2. Inspect the evidence, limits & trade-offs**  
> *"Using `docs/project_protocol.md`, summarize the empirical results, the dual-vendor (Gemini vs. Claude) audit findings, and the honest ASPICE capability status (`PA 1.1`–`PA 5.2`). Where are the real trade-offs and failure modes?"*
>
> **3. Adopt it step by step (Inside Out)**  
> *"Help me adopt Höchstmaß in my repository starting small (human-gated Agentic ASPICE first, before scaling to `AAA` sprints and `AAA+` Schichtbetrieb). Adapt `docs/coding_standards.md` and `docs/design_guidelines.md` to my tech stack and propose a minimal first step."*

### Where Your Agent Finds Everything

| Path | Purpose |
| :--- | :--- |
| [`docs/project_protocol.md`](docs/project_protocol.md) | Full protocol, Swiss Cheese defense, ISO/IEC 33020 `PA 1.1`–`PA 5.2` matrix & empirical scorecard |
| [`.agents/rules/aspice_governance.md`](.agents/rules/aspice_governance.md) | Binding in-sprint governance rules |
| [`.agents/skills/`](.agents/skills/) | 12 project-agnostic agent skills (`stage1`–`stage6`, `sprint-planner`, `schicht-orchestrator`, `jira-workflow`, `regression-bisect`, `brainstormer`, `release-manager`) |
| [`templates/`](templates/) & [`docs/`](docs/) | Starter deliverables, coding standards & design guidelines |
| [`tools/`](tools/) & [`examples/`](examples/) | Reference CLI automation scripts and Android Jetpack Compose example |
