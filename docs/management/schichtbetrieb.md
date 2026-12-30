# Schichtbetrieb nach Höchstmaß — Automatic Agile Agentic ASPICE (`AAA+`)

**Document ID**: `DOC-MGT-SCHICHT`  
**Document Identifier**: `SCHICHT-OPS-ATT`  
**Standard**: ASPICE 4.0 `MAN.3` / `SUP.1` / `SUP.8` (Continuous Multi-Agent Shift Operations)  
**Target Release**: `V5.0.0` | **Version**: 1.2.2  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  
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
  * **Entkoppelte Menschen-Queues, Async-First PO-Aufsicht & `PO_AWAY`-Urlaubsmodus (`ATT-10665`, `REQ-PRO-190`)**: Fertige `Final Review (Human)`-Tickets und PO-Action-Items landen in **`Bereit für PO Abnahme` (`453`)**, physische Outdoor-/Hardware-Systemtests in **`Bereit für PO Systemtest` (`454`)** — KI-Schichten blockieren nie auf menschliche Geräte-Tests. Kontinuierliche asynchrone PO-Abnahmen in `453` (`Erledigt` + PO-Kommentar) gelten als vollwertige primäre wöchentliche `MAN.3`/`SUP.10`-Aufsicht (`ASYNC_ACTIVE`, ohne `NOT_PERFORMED`-Fehlalarme). Geplante PO-Abwesenheiten werden append-only über `baseline_manager.py po-away set --start <YYYY-MM-DD> --end <YYYY-MM-DD> --note "<Grund>"` (`PLANNED_ABSENCE` in `po_sessions.jsonl`) deklariert: Abweichungs-Alarme und automatisches Montags-PO-Session-Routing werden wahrheitsgemäß unterdrückt (null synthetische Freigaben; `Erledigt` bleibt 100 % menschlich), während die 3-Schicht-Fabrik weiterhin normal in `453`/`454` liefert und `[Schicht-Handoff]` den `PO_AWAY`-Status kennzeichnet. Das formale `Last-Approved-Baseline`-Batch-Stamping erfolgt meilensteinbezogen (z. B. `V5.0.0-rc1`, GA) oder bei expliziten On-Demand-PO-Sessions.

---

## 2. Kanonisches Schichtbuch & Leitplanken

* **Kanonischer Ablageort des Schichtbuchs (`ATT-10664`, `REQ-PRO-177`)**:
  1. **Pro Schicht (schlanke Übergabe, 3×/Tag)**: Ein prägnanter Append-Only-Kommentar (`<= 15` Zeilen, `[Schicht-Handoff: <SCHICHT>]` via `jira_util.py --as coordinator post-schicht-handoff`) direkt im rollierenden Ticket **`Wochen Review & Retro - <YYYY>-KW<ww>`** (`ATT-232`) — ohne eigene Schicht-Retro-Tickets, `Sprint_Review_and_Retro_*.md`, Schicht-`risk_register.md`-Edits, `sprint_*/manifest.md` oder `sprint/*`-Tags. Die Daily-Tier-2-Aktualität (`<= 24 h`) wird lokal über `baseline_manager.py record-tier2-pass` in `~/.cache/att_schicht_apks/tier2_state.json` verfolgt.
  2. **Wochen-Zeremonie (1×/Woche + pro Release)**: Vollständige Metriken (`sprint-metrics`), `export-gates`, stratifiziertes `qa-audit --weekly <YYYY-KWww>` (`>= 5%` -> `docs/engineering/qa_audits/weekly_audit_<YYYY>_<KWww>.md`), `docs/management/risk_register.md`-Review (`<= 30 KB`, Archiv in `docs/engineering/risk_register_archive_2026.md`), formale Retro-Zusammenfassung sowie genau ein unveränderliches wöchentliches SUP.8-Baseline-Tag + Manifest (`weekly/YYYY-KWww` -> `docs/releases/weekly_YYYY-KWww/manifest.md`).
* **Pflichtfelder jedes Schicht-Handoff-Eintrags (`<= 15` Zeilen)**:
  1. **Repository- & Tier-2-Stand**: Schicht-ID, `develop`-Commit-SHA und Tier-2-Modus/Status (`Merge-Safety` vs. `Daily Tier-2`).
  2. **Lieferumfang & Velocity**: Fertiggestellte Tickets (`Final Review (Human)` -> `453`) inkl. Story Points (`SP`).
  3. **Hot WIP Carryover**: Aktiv übergebene `feature/<KEY>`-Branches inkl. Pre-`kill_all`-Snapshot-SHA.
  4. **Abschlussstand-APK & `453`-Archiv**: Status des gestempelten `playDebug`-APKs (`~/.cache/att_schicht_apks/latest.json`) und Anzahl nach `453` archivierter Tickets.
  5. **Blocker, Eskalationen & CL3–CL5-Hinweise**: Offene Blocker, Human-Gates oder 1-Zeilen-Beobachtungen für die Wochen-Retro.
* **Verbindliche Leitplanken**:
  * **Harter Schnitt statt Parallelbetrieb**: Niemals zwei Schichtführer gleichzeitig auf demselben Workspace/Sprint-Branch; deterministische Sequenz `CLOSE_SCHICHT -> SCHICHT_CLOSED -> Spawn Next Schicht`.
  * **Verweise statt Kopien**: Nur Ticket-Keys, Branch-Namen, Commit-SHAs, Kennzahlen und Dateipfade — keine kopierten Code- oder Ticket-Texte.
  * **Single Source of Truth**: Der neue Schichtführer vertraut nicht altem Chat-Kontext, sondern verifiziert Git, Jira, das letzte Schichtbuch und das Risikoregister direkt (*Trust, but verify*).

---

## 3. Der 3-Phasen-Schichtwechsel (`05:00` / `15:00` / `22:00`)

Ausführbare Routine: [`.agents/skills/schicht-orchestrator/SKILL.md`](../.agents/skills/schicht-orchestrator/SKILL.md) (Master) & [`.agents/skills/sprint-planner/SKILL.md`](../.agents/skills/sprint-planner/SKILL.md) (Schichtführer).

### Phase 1: Wrap-up, Freeze & Lean Tier-2 (Alter Schichtführer auf `CLOSE_SCHICHT`)
1. **Merge-Freeze & Pre-`kill_all` WIP-Snapshot (`ATT-9967`)**: Merges auf `sprint/<CLOSING_SCHICHT>` einfrieren; alle uncommitteten Änderungen auf aktiven `feature/<KEY>`-Worktrees als `wip(<KEY>): pre-Schichtwechsel snapshot` sichern, **bevor** `manage_subagents(Action="kill_all")` die Worktrees auflöst.
2. **Pre-Tier-2 Prozess- & Speicherbereinigung (`ATT-10390`)**: Direkt nach `kill_all` und vor dem Tier-2-Gate `python3 tools/parallel_sprint_lock.py --cleanup-orphaned-gradle` und `python3 device_testing/agent_emulator.py shutdown` ausführen.
3. **Two-Mode Lean Tier-2 Integration Gate (`Rule 7.5`, `ATT-10424`)**: `baseline_manager.py check-tier2-mode` wählt Fast Merge-Safety Gate (`01_Früh`/`03_Nacht` innerhalb `24 h`) oder Daily Tier-2 Gate (`02_Spät` / `> 24 h`-Rollover mit `:app:lintPlayDebug -PskipTestSourceLint=true`, kumulativen Tests & `tools/test_*.py`); Voll-Suite, `:app:detekt` & Kover laufen 1× wöchentlich.
4. **Schlanker Schicht-Handoff, Merge & Abschlussstand-APK (`Rule 2.2`, `ATT-9960`, `ATT-10664`)**: `--no-ff`-Merge nach `develop`, `sprint/<SCHICHT>` löschen, `baseline_manager.py record-tier2-pass` (`~/.cache/att_schicht_apks/tier2_state.json`), gestempeltes `playDebug`-APK (`-PstampGitHash=true -PstampSchichtName=<SCHICHT>`) bauen/archivieren (`archive-apk --install-if-attached`), `./gradlew --stop` + `agent_emulator.py shutdown`, Jira-Sprint schließen, `archive-po-acceptance` nach `453`, `<= 15`-Zeilen-Handoff via `post-schicht-handoff` in `Wochen Review & Retro` posten (formale Zeremonie, `risk_register.md`, `qa-audit --weekly` & `weekly/YYYY-KWww`-Baseline laufen 1×/Woche), `SCHICHT_CLOSED` an Master senden und sauber beenden.

### Phase 2: Übergabe & Hygiene-Check (Master Orchestrator)
1. Verifiziert sauberen `develop`-Stand und `0` aktive `sprint/*`-Branches (`state = IDLE`).
2. Archiviert ältere Schicht-Chats (`archive_schicht_chats.py`) und prüft `host_memory_hygiene.py` (fail-open; bei installiertem Watchdog optional geplanter `IDLE`-Neustart, ohne Helper dedupliziertes Backlog-Ticket und weiter).
3. Prüft offenes Carryover-WIP oder `Vom PO Freigegeben` (`447`); existiert Arbeit, spawnt der Master einen frischen `Schicht`-Coordinator (`--model=gemini-4-neon-high`).

### Phase 3: Schichtantritt / Bootstrapping (*Trust, but verify* — Neuer Schichtführer)
1. Liest `.agents/rules/aspice_governance.md` (`Rule 1.1`), prüft `git status` / `develop` / `jira_util.py list` sowie die letzten `[Schicht-Handoff: ...]`-Einträge in `Wochen Review & Retro`.
2. Zweigt `sprint/<NEW_SCHICHT>` von `develop` ab, übernimmt aktives WIP (`carryover-wip`), füllt freie Lanes per JIT (`pack-sprint <NEW_SPRINT_ID> --lanes 3`), führt `ensure-weekly-retro` / `ensure-weekly-reviews` aus und startet die 3 parallelen Lanes.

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
| `1.2.0` | 2026-12-25 | Lane 2 Author (`ATT-10664`, `--as agent1`) | `ATT-10664` | Streamlined per-`Schicht` ceremony cadence (`21×/wk -> 1×/week` formal ceremony in `Wochen Review & Retro` + per-release, `REQ-PRO-177`): replaced per-`Schicht` retro files/tickets, `risk_register.md` edits, and `sprint/*` tags/manifests with `<= 15`-line `post-schicht-handoff` comments + host-local `record-tier2-pass` (`tier2_state.json`) and consolidated weekly `weekly/YYYY-KWww` `SUP.8` baselines & `weekly_audit_*.md` QA sampling. |
| `1.2.1` | 2026-12-30 | Lane 3 Author (`ATT-10665`, `--as agent1`) | `ATT-10665` | Documented async-first `MAN.3`/`SUP.10` PO oversight (`ASYNC_ACTIVE`), explicit append-only `PO_AWAY` (`PLANNED_ABSENCE`) vacation mode via `baseline_manager.py po-away` (keeping `453`/`454` delivery & human-only `Erledigt` intact), and milestone-scoped `Last-Approved-Baseline` batch stamping (`REQ-PRO-190`). |
| `1.2.2` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Updated `agent_emulator.py` shutdown command path from `tools/` to `device_testing/` (`REQ-PRO-192`). |
