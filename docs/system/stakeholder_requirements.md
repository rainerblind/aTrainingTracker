# Stakeholder Requirements Specification (ASPICE SYS.1)

**Document ID**: `DOC-SYS-STK`  
**Version**: 1.0.0  
**ASPICE Process Areas**: SYS.1 (Requirements Elicitation), SYS.2 (System Requirements Analysis, BP5 Trace Target)  
**Parent Epic**: [ATT-9494](https://atrainingtracker.atlassian.net/browse/ATT-9494) (*ASPICE 4.0 Audit Remediation*)  
**Requirement Reference**: `REQ-PRO-152` (`REQ-PRO-152.1`)  
**Test Reference**: `TST-PRO-152` (`TST-PRO-152.1`)  
**Author**: Antigravity Autonomous Engineering Pair (`ATT-9521`)  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Clean  

---

## 1. Purpose & Stakeholder Identification

This specification establishes the concise, Product-Owner-aligned **Stakeholder Requirements (`STK-001`–`STK-012`)** for **aTrainingTracker**. It provides the authoritative upward trace target required by ASPICE 4.0 **SYS.2 BP5** (*Ensure consistency and bilateral traceability of system requirements to stakeholder requirements*), capturing business goals, primary endurance athlete use cases, operational constraints, hardware/platform ecosystem boundaries, and non-functional quality expectations prior to formal PO baseline sign-off (`ATT-9501`).

### 1.1 Key Stakeholders
| Stakeholder | Role / Interest | Primary Concerns |
| :--- | :--- | :--- |
| **Product Owner & Endurance Athletes** | Primary user and product decision-maker | Reliable multi-sensor recording, outdoor traffic safety, accurate elevation/navigation, offline data ownership, zero data loss, intuitive cockpit feedback. |
| **Android OS & Google Play Ecosystem** | Target host platform & distribution channel | Android 8.0–17 compatibility, minimal Foreground Service permission surface, battery optimization compliance, privacy & billing policy adherence. |
| **Sports Sensor Hardware Ecosystem** | External BLE & ANT+ peripheral manufacturers (Polar, Garmin, Wahoo, Favero, etc.) | Standard GATT/ANT+ interoperability, resilient RF dropout recovery, bidirectional radar/light control, offline sensor flash backfill. |
| **Cloud & Health Platforms** | External training & storage services (Strava, Dropbox, Google Drive, Health Connect, Open-Meteo) | OAuth2/consent-gated data exchange, rate-limit compliance, open file format fidelity (FIT/TCX/GPX/CSV), credential isolation. |

---

## 2. Stakeholder Requirements Catalog

### 2.1 Product Goals & Primary Athlete Use Cases

* **`STK-001` — Concurrent Multi-Sensor Endurance Telemetry**: Athletes SHALL be able to discover, pair, and simultaneously record telemetry from heterogeneous BLE and ANT+ sports sensors (heart rate, cycling speed/cadence/power, running speed/cadence, peripheral battery, rearview radar) alongside onboard smartphone sensors without cross-channel interference.
* **`STK-002` — Uninterrupted Long-Duration & Background Recording**: Athletes SHALL be able to record multi-hour endurance workouts continuously with the screen turned off, across temporary wireless sensor dropouts, and recover unfinished sessions cleanly if the operating system terminates the app process.
* **`STK-003` — Accurate Positioning, Elevation, Climb & Route Guidance**: Outdoor athletes SHALL receive accurate satellite positioning, smooth barometric/terrain-calibrated altitude and slope metrics, live climb and segment progress, and hands-free GPX follow-me and turn-by-turn navigation guidance.
* **`STK-004` — Active Road-Traffic Safety & Tail-Light Control**: Cyclists SHALL receive immediate, unmistakable visual and audible warnings of approaching rear traffic from paired cycling radars, immediate notification if radar telemetry ceases, and both manual and automated ambient-light/braking control of compatible bike tail lights.
* **`STK-005` — Sensorless & Multisport Athlete Ergonomics**: Athletes training without dedicated external footpods or cadence/pressure sensors — or across swimming and multisport (triathlon/duathlon/brick) activities — SHALL benefit from smartphone inertial kinematics, carriage-aware cadence/running dynamics, indirect tire-pressure anomaly detection, multisport transition handling, and pool/open-water swim lap adjustment.
* **`STK-006` — Real-Time Physiological Pacing & Readiness Monitoring**: Endurance athletes SHALL be able to stream real-time heart-rate variability (RR intervals) and aerobic threshold indicators (DFA alpha-1) during workouts and ramp tests, while keeping optical resting pulse-interval measurements strictly isolated from ECG-only workout DFA analytics.

### 2.2 Data Portability, Cloud Integration & Disaster Recovery

* **`STK-007` — Vendor-Neutral Open Data Portability**: Athletes SHALL retain complete ownership and mobility of their training data through lossless export to standard open formats (FIT, TCX, GPX, CSV) and deduplicated import of historical workouts and bulk platform archives.
* **`STK-008` — Optional Asynchronous Cloud & Health Ecosystem Sync**: Athletes SHALL be able to optionally synchronize completed activities, equipment, routes, segments, backups, terrain elevation references, and consent-gated biometric summaries with external platforms (Strava, Dropbox, Google Drive, Android Health Connect, Open-Meteo) asynchronously without delaying live recording.
* **`STK-009` — Offline-First Autonomy & Atomic Disaster Recovery**: Core workout recording, navigation, and historical analysis SHALL function completely offline, and athletes SHALL be able to create and safely restore self-contained, atomic full-application backups (`.attbackup`) with storage pre-checks and path-traversal protection.

### 2.3 Privacy, Platform & Quality Constraints

* **`STK-010` — Privacy, Credential Isolation & Legacy Schema Stability**: Authentication tokens and OAuth secrets SHALL never be leaked into local or OS cloud backups; third-party ad/analytics tracking SDKs SHALL be omitted; and decommissioned third-party integrations (Runkeeper, TrainingPeaks, Pebble) SHALL remain inert without breaking historical user databases.
* **`STK-011` — Android Platform & Google Play Policy Compliance**: The system SHALL operate cleanly on Android 8.0 through Android 17 while requesting only the minimum necessary runtime permissions and Play-declarable foreground service types (`location` for live tracking and `shortService` for post-workout finalization).
* **`STK-012` — Deterministic Cadence, Glanceable Feedback & Reliability**: The system SHALL record time-series workouts on a deterministic 1-Hz time base, present glanceable live cockpit telemetry, deliver outdoor safety audio cues audibly even when the device ringer is silenced, and maintain crash-free, battery-efficient operation over extended endurance sessions.

---

## 3. Stakeholder-to-System Requirements Traceability Matrix (`SYS.1` $\leftrightarrow$ `SYS.2`)

Every stakeholder requirement (`STK-001`–`STK-012`) is refined by one or more black-box system requirements (`SYSREQ-*`), and 100% of all 21 system requirements trace upward to at least one stakeholder requirement:

| Stakeholder Req | Category | Short Title | Refining System Requirements (`SYSREQ-*`) |
| :--- | :--- | :--- | :--- |
| **`STK-001`** | Use Case / Ecosystem | Concurrent Multi-Sensor Endurance Telemetry | `SYSREQ-TRK-001`, `SYSREQ-TRK-007`, `SYSREQ-TRK-010`, `SYSREQ-DEX-007` |
| **`STK-002`** | Use Case / Reliability | Uninterrupted Long-Duration & Background Recording | `SYSREQ-TRK-002`, `SYSREQ-TRK-005`, `SYSREQ-TRK-013`, `SYSREQ-DEX-007` |
| **`STK-003`** | Use Case | Accurate Positioning, Elevation, Climb & Route Guidance | `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-009`, `SYSREQ-DEX-008` |
| **`STK-004`** | Safety Use Case | Active Road-Traffic Safety & Tail-Light Control | `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007` |
| **`STK-005`** | Use Case | Sensorless & Multisport Athlete Ergonomics | `SYSREQ-TRK-010`, `SYSREQ-TRK-011` |
| **`STK-006`** | Use Case | Real-Time Physiological Pacing & Readiness Monitoring | `SYSREQ-TRK-012`, `SYSREQ-DEX-006` |
| **`STK-007`** | Portability | Vendor-Neutral Open Data Portability | `SYSREQ-DEX-001`, `SYSREQ-DEX-002` |
| **`STK-008`** | Cloud / Health | Optional Asynchronous Cloud & Health Ecosystem Sync | `SYSREQ-DEX-003`, `SYSREQ-DEX-004`, `SYSREQ-DEX-006`, `SYSREQ-DEX-008` |
| **`STK-009`** | Constraint / Recovery | Offline-First Autonomy & Atomic Disaster Recovery | `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-007`, `SYSREQ-DEX-008` |
| **`STK-010`** | Privacy / Security | Privacy, Credential Isolation & Legacy Schema Stability | `SYSREQ-DEX-005`, `SYSREQ-DEX-006` |
| **`STK-011`** | Platform Constraint | Android Platform & Google Play Policy Compliance | `SYSREQ-TRK-005`, `SYSREQ-DEX-006` |
| **`STK-012`** | Quality / NFR | Deterministic Cadence, Glanceable Feedback & Reliability | `SYSREQ-TRK-003`, `SYSREQ-TRK-005`, `SYSREQ-TRK-006`, `SYSREQ-TRK-013` |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Initial stakeholder requirements baseline (`STK-001`–`STK-012`) closing Finding `C-07` (`SYS.1` / `SYS.2 BP5` trace target) ahead of PO baseline sign-off (`ATT-9501`). |
