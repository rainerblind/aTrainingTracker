# Schichtbetrieb nach Höchstmaß — Automatic Agile Agentic ASPICE (`AAA+`)

**Document ID**: `DOC-MGT-SCHICHT`  
**Document Identifier**: `SCHICHT-OPS-ATT`  
**Standard**: ASPICE 4.0 `MAN.3` / `SUP.1` / `SUP.8` (Continuous Multi-Agent Shift Operations)  
**Target Release**: `V5.0.0` | **Version**: 1.1.0  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  
**Governing Rules & Skills**: [`.agents/rules/aspice_governance.md`](../.agents/rules/aspice_governance.md) (`Rule 2`, `Rule 7`, `Rule 9`), [`.agents/skills/schicht-orchestrator/SKILL.md`](../.agents/skills/schicht-orchestrator/SKILL.md), [`.agents/skills/sprint-planner/SKILL.md`](../.agents/skills/sprint-planner/SKILL.md), and [`docs/project_protocol.md`](../project_protocol.md)

---

> **Leitmotiv:** *Höchstmaß* definiert den Qualitäts- und ASPICE-Anspruch – **Automatic Agile Agentic ASPICE (`AAA+`)** liefert den kontinuierlichen 3-Schicht-Takt, die deterministische Übergabe und das persistente Schichtbuch für den 24/7-Multi-Agenten-Betrieb ohne Context Rot.

---

## 0. Einordnung: 4-Stufen-Adoptionspfad (Progressive Adoption Ladder)

Andere Projekte können und sollen nicht von Tag 1 in den vollautomatischen 24/7-Schichtbetrieb springen. **Höchstmaß** führt Teams über vier aufeinander aufbauende Vertrauensstufen von einzelner Ticket-Begleitung bis zu **`AAA+`**:

| Adoptionsstufe | Bezeichnung | Rolle des Menschen (PO) | Grad der Agenten-Autonomie |
| :--- | :--- | :--- | :--- |
| **Stage 1A** | **Human-Gated Agentic ASPICE** | Prüft jede einzelne Stage und jedes Artefakt (Analysis, Spec, Plan, Impl, Verification). | Baut Regeln, Skills, Coding-/Design-Standards und Qualitätskalibrierung auf. |
| **Stage 1B** | **Ticket-Autonomous Agentic ASPICE** | Führt nur noch das **Final Review** am fertigen Ticket durch. | Agenten durchlaufen alle Stufen eines Einzeltickets eigenständig mit unabhängigen Agent-zu-Agent-Gates. |
| **Stage 2** | **`AAA` (*Agile Agentic ASPICE*)** | Sprint-Start-Screening (Ceremony 1), Sprint-Ende-Abnahme & Retro (Ceremony 2). | Sprint-autonome Ausführung über parallele Lanes, Risiko-Tiers (`tier-a`/`b`/`c`), `auto_gate.py` & SPC-Metriken. |
| **Stage 3** | **`AAA+` (*Automatic Agile Agentic ASPICE*)** | Asynchrone Pflege von `Vom PO Freigegeben` (`447`), Abnahme in `453`, Feldtests in `454` & wöchentliche PO-Session. | Kontinuierlicher 3-Schicht-Betrieb (`01_Früh`, `02_Spät`, `03_Nacht`) mit Two-Tier-Master-Orchestrator, deterministischem Schichtwechsel, JIT-Pull, Stage-6-Kalt-Review & automatischem Abschlussstand-APK-Archiv. |

*(Historische Einordnung im eigenen Projektverlauf: Vibe-Coding $\rightarrow$ Augenmaß $\rightarrow$ Sorgfältig $\rightarrow$ Höchstmaß [`AAA`] $\rightarrow$ Schichtbetrieb nach Höchstmaß [`AAA+`]; visualisiert in [`docs/presentations/vorgehensmodell/`](../presentations/vorgehensmodell/index.html).)*

---

## 1. Takt, Two-Tier-Architektur & Parallelität (`05:00` / `15:00` / `22:00`)

Jede Schicht entspricht einem eigenen Jira-Sprint (`YYYY-MM-DD_0x_Schichtname`) und einem dedizierten Integrations-Branch `sprint/<SCHICHT_NAME>` ab `develop`:

| Schicht | Zeitfenster (Lokalzeit) | Dauer | Namenskonvention | Schwerpunkt |
| :--- | :--- | :---: | :--- | :--- |
| **`01_Früh`** | `05:00 – 15:00` | 10 h | `YYYY-MM-DD_01_Früh` | Tagesbetrieb, hohe Durchsatzkapazität, parallele PO-Abnahme auf `453` |
| **`02_Spät`** | `15:00 – 22:00` | 7 h | `YYYY-MM-DD_02_Spät` | Konsolidierender Nachmittags-/Abendbetrieb, Follow-up-Umsetzung |
| **`03_Nacht`** | `22:00 – 05:00` | 7 h | `YYYY-MM-DD_03_Nacht` | Vollautonomer Nachtbetrieb inkl. Abschlussstand-APK für die Morgen-Abnahme |

* **Two-Tier Master $\leftrightarrow$ Per-`Schicht` Coordinator (`.agents/skills/schicht-orchestrator/SKILL.md`, `Rule 2.1`)**:
  * **Tier 0 — Master Orchestrator**: Eine extrem schlanke Konversation (`gemini-4-neon-medium`) ohne Ticket-/Code-Kontext. Steuert ausschließlich die Zustandsmaschine `IDLE -> RUNNING -> CLOSING -> RUNNING` um `05:00`, `15:00` und `22:00` Uhr, archiviert alte Schicht-Chats, prüft Host-Speicherhygiene (`tools/host_memory_hygiene.py`, fail-open) und spawnt jede neue Schicht als frische Top-Level-Konversation.
  * **Tier 1 — Schichtführer (`Schicht` Coordinator)**: Pro Schicht eine brandneue Top-Level-Konversation (`agentapi new-conversation --model=gemini-4-neon-high`, `nestingDepth: 0`) mit 100 % frischem Kontextfenster — kein schichtübergreifender Context Rot.
* **3 parallele JIT-Lanes & geschützte 4-Tier-Queues (`Rule 7.2`, `Rule 9.1`)**:
  * **Just-in-Time Pull (`pack-sprint <SPRINT_ID> --lanes 3`)**: Zieht streng 1 höchstpriorisiertes Ticket pro freier, Epic-disjunkter Lane aus **`Vom PO Freigegeben` (`447`)** in strikter `ORDER BY rank ASC`-Reihenfolge (kein Upfront-Hoarding, kein Überspringen durch Nachfolger-Epics).
  * **Risiko-Tiers (`tier-a`/`b`/`c`) & Modell-Routing**: Routine-Tickets nutzen `Flash`; komplexe/grafische Aufgaben und Bounce-2–5-Eskalationen nutzen `Neon (High)` (`inherit`); `tier-a` Stage-6-Cold-Review nutzt unabhängiges **Anthropic Claude** (mit dokumentiertem Fallback bei Ausfall/Quota).
  * **Entkoppelte Menschen-Queues**: Fertige `Final Review (Human)`-Tickets und PO-Action-Items landen in **`Bereit für PO Abnahme` (`453`)**, physische Outdoor-/Hardware-Systemtests in **`Bereit für PO Systemtest` (`454`)** — KI-Schichten blockieren nie auf menschliche Geräte-Tests.

---

## 2. Kanonisches Schichtbuch & Leitplanken

* **Kanonischer Ablageort des Schichtbuchs**:
  1. **Pro Schicht (persistentes Schichtbuch)**: `docs/engineering/retros/Sprint_Review_and_Retro_<RETRO_KEY>.md` (ergänzt durch das unveränderliche SUP.8-Manifest `docs/releases/sprint_<SCHICHT_NAME>/manifest.md`).
  2. **Wochen-Konsolidierung**: Automatischer Rollup (`sprint-metrics --record --post-to-retro` + `post-weekly-rollup`) in das rollierende Ticket **`Wochen Review & Retro - <YYYY>-KW<ww>`** (`ATT-232`).
* **Pflichtfelder jedes Schichtbuch-Eintrags**:
  1. **Repository- & Baseline-Stand**: Schicht-ID, `sprint/<SCHICHT_NAME>`-Tag, `develop`-Commit-SHA und Abschlussstand-APK-Referenz (`~/.cache/att_schicht_apks/latest.json`).
  2. **Lieferumfang & Velocity**: Fertiggestellte Tickets (`Final Review (Human)` -> `453`) inkl. Commit-SHAs und Story Points (`SP`).
  3. **Hot WIP Carryover**: Aktiv übergebene `feature/<KEY>`-Branches inkl. sauberem Pre-`kill_all`-Snapshot-SHA und nächstem konkreten Schritt.
  4. **Build-, Test- & Governance-Status**: Lean Tier-2 Ergebnisse (Android-Suites, Python-Suites, `:app:lintDebug`, Statische Baselines, `verify_requirement_governance.py`).
  5. **Entscheidungen, Erkenntnisse & Prozessvorschläge**: Warum-Begründungen, SPC-/FTPR-RCAs und strukturierte Vorschläge (strikt unter `Rule 2.7` Write-Allowlist).
  6. **QA-Audit, Blocker/Human-Gates & Risiko-Delta**: Ergebnis des unabhängigen `--as qa qa-audit`, offene Eskalationen und `docs/management/risk_register.md`-Fortschreibung.
* **Verbindliche Leitplanken**:
  * **Harter Schnitt statt Parallelbetrieb**: Niemals zwei Schichtführer gleichzeitig auf demselben Workspace/Sprint-Branch; deterministische Sequenz `CLOSE_SCHICHT -> SCHICHT_CLOSED -> Spawn Next Schicht`.
  * **Verweise statt Kopien**: Nur Ticket-Keys, Branch-Namen, Commit-SHAs, Kennzahlen und Dateipfade — keine kopierten Code- oder Ticket-Texte.
  * **Single Source of Truth**: Der neue Schichtführer vertraut nicht altem Chat-Kontext, sondern verifiziert Git, Jira, das letzte Schichtbuch und das Risikoregister direkt (*Trust, but verify*).

---

## 3. Der 3-Phasen-Schichtwechsel (`05:00` / `15:00` / `22:00`)

Ausführbare Routine: [`.agents/skills/schicht-orchestrator/SKILL.md`](../.agents/skills/schicht-orchestrator/SKILL.md) (Master) & [`.agents/skills/sprint-planner/SKILL.md`](../.agents/skills/sprint-planner/SKILL.md) (Schichtführer).

### Phase 1: Wrap-up, Freeze & Lean Tier-2 (Alter Schichtführer auf `CLOSE_SCHICHT`)
1. **Merge-Freeze & Pre-`kill_all` WIP-Snapshot (`ATT-9967`)**: Merges auf `sprint/<CLOSING_SCHICHT>` einfrieren; alle uncommitteten Änderungen auf aktiven `feature/<KEY>`-Worktrees als `wip(<KEY>): pre-Schichtwechsel snapshot` sichern, **bevor** `manage_subagents(Action="kill_all")` die Worktrees auflöst.
2. **Pre-Tier-2 Prozess- & Speicherbereinigung (`ATT-10390`)**: Direkt nach `kill_all` und vor dem Tier-2-Gate `python3 tools/parallel_sprint_lock.py --cleanup-orphaned-gradle` und `python3 tools/agent_emulator.py shutdown` ausführen.
3. **Lean Tier-2 Integration Gate (`Rule 7.5`)**: Inkrementelles `:app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin :app:testDebugUnitTest --rerun --tests ...`, Python-Tests (`tools/test_*.py`), `verify_requirement_governance.py` und `check_static_analysis_baselines.py --require-pmd --base-ref develop` (Voll-Suite, `:app:detekt` & Kover laufen 1× wöchentlich).
4. **Schichtbuch, Merge, Tag & Abschlussstand-APK (`Rule 2.2`, `ATT-9960`)**: `sprint-metrics`, `export-gates`, `export-test-evidence --no-kover`, `--as qa qa-audit`, `risk_register.md`, `Sprint_Review_and_Retro_<KEY>.md`, `post-weekly-rollup`, `close-retro`, `--no-ff`-Merge nach `develop`, unveränderliches Tag + SUP.8-Manifest, danach auf finalem `develop` HEAD gestempeltes Debug-APK (`-PstampGitHash=true -PstampSchichtName=<SCHICHT>`) bauen/archivieren (`archive-apk --install-if-attached`), `./gradlew --stop` + `agent_emulator.py shutdown`, `archive-po-acceptance` nach `453`, `SCHICHT_CLOSED` an Master senden und sauber beenden.

### Phase 2: Übergabe & Hygiene-Check (Master Orchestrator)
1. Verifiziert sauberen `develop`-Stand und `0` aktive `sprint/*`-Branches (`state = IDLE`).
2. Archiviert ältere Schicht-Chats (`archive_schicht_chats.py`) und prüft `host_memory_hygiene.py` (fail-open; bei installiertem Watchdog optional geplanter `IDLE`-Neustart, ohne Helper dedupliziertes Backlog-Ticket und weiter).
3. Prüft offenes Carryover-WIP oder `Vom PO Freigegeben` (`447`); existiert Arbeit, spawnt der Master einen frischen `Schicht`-Coordinator (`--model=gemini-4-neon-high`).

### Phase 3: Schichtantritt / Bootstrapping (*Trust, but verify* — Neuer Schichtführer)
1. Liest `.agents/rules/aspice_governance.md` (`Rule 1.1`), prüft `git status` / `develop` / `jira_util.py list`, das letzte Schichtbuch (`Sprint_Review_and_Retro_*.md`), den letzten QA-Audit und `docs/management/risk_register.md`.
2. Zweigt `sprint/<NEW_SCHICHT>` von `develop` ab, übernimmt aktives WIP (`carryover-wip`), füllt freie Lanes per JIT (`pack-sprint <NEW_SPRINT_ID> --lanes 3`), protokolliert Ceremony-1-Risikoprüfung und startet die 3 parallelen Lanes.

*Operativer Nachweis (`ATT-8499` AC-4)*: Über **40 aufeinanderfolgende `AAA+`-Schichten** (`2026-KW48` bis `2026-KW50`, z. B. deterministischer Schichtwechsel `2026-12-09_03_Nacht` @ `b2aca9ee` $\rightarrow$ `2026-12-10_01_Früh`) wurden vollständig verlustfrei über dieses Protokoll durchlaufen.

---

## 4. Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | Sprint Coordinator (`ATT-8944`) | `Interactive-PO` | Aligned `schichtbetrieb.md` with live `05:00`/`15:00`/`22:00` `Schicht` sprints, 3 parallel lanes, `Pro` routing for complex/graphical tasks only, Lean Tier-2 at `Schichtwechsel` + weekly full suite, and direct next-`Schicht` start. |
| `1.0.1` | 2026-11-19 | Review Coordinator (`Interactive-PO`) | `ATT-8223` | Mandated automatic per-Schicht weekly rollup into the rolling `Wochen Review & Retro` ticket (`sprint-metrics --post-to-retro` scorecard rollup + `post-weekly-rollup --retro-file ...` qualitative Retro/QA rollup) during Schichtwechsel Phase 1. |
| `1.0.2` | 2026-11-19 | Sprint Coordinator (`Interactive-PO`) | `ATT-9055` | Aligned Option 1 Neon (`inherit`)/`flash` routing and incremental `--rerun` (never `--rerun-tasks`) Tier-1/Lean Tier-2 execution across `Rule 7.1/7.2/7.5`, Stage 4–6 skills, and `schichtbetrieb.md`. |
| `1.0.3` | 2026-11-19 | Sprint Coordinator (`Interactive-PO`) | `ATT-9055` | Enabled cross-worktree Gradle `FROM-CACHE` stability by keeping debug `versionNameSuffix` constant by default in `app/build.gradle` and scoping `-PstampGitHash=true` (`5.0.0-dev-<sha>`) to `Schichtwechsel` `Pixel 10` deploys (`Rule 8.6`). |
| `1.1.0` | 2026-12-10 | Review & Method Coordinator (`Interactive-PO`) & Rainer Blind (PO) | `ATT-8499` | Integrated official **`AAA+` (*Automatic Agile Agentic ASPICE*)** branding, 4-stage Progressive Adoption Ladder (`Stage 1A -> 1B -> 2 AAA -> 3 AAA+`), Two-Tier Master $\leftrightarrow$ Per-`Schicht` Coordinator protocol (`schicht-orchestrator/SKILL.md`), canonical persistent Schichtbuch specification, JIT 3-lane pull, pre-`kill_all` WIP snapshot & orphan Gradle cleanup, Abschlussstand APK archiving, and verified multi-Schicht handoff evidence. |
