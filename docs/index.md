# aTrainingTracker Online User Guide & Feature Showcase

Welcome to the official **aTrainingTracker** User Guide!

aTrainingTracker is an open-source, privacy-first athletic computer and telemetry tracking application for Android. It combines high-performance multi-protocol sensor connectivity (BLE + native ANT+), Cycling Rearview Radar & Smart Tail Light control, Polar H10/Verity Sense offline backup & 200 Hz IMU dynamics, unified ATT-Fused 3D odometry & barometric EKF/ERTS smoothing, real-time HRV & DFA α1 threshold analytics, Strava Live Segments, automated *Lieblingsstrecken* route clustering, and full Coggan/Skiba sports science analytics into an intuitive, customizable cockpit.

---

## Select Language / Sprache wählen

<div style="display: flex; gap: 20px; margin: 24px 0;">
  <a href="guide/de/" style="font-size: 1.2em; font-weight: bold; text-decoration: none; padding: 12px 24px; background: #0288D1; color: white; border-radius: 8px;">🇩🇪 Deutsch (Benutzerhandbuch)</a>
  <a href="guide/en/" style="font-size: 1.2em; font-weight: bold; text-decoration: none; padding: 12px 24px; background: #0288D1; color: white; border-radius: 8px;">🇬🇧 English (User Guide)</a>
</div>

---

## Chapters Overview / Kapitelübersicht

| # | Deutsch | English |
|---|---------|---------|
| 1 | [Schnellstart & Erstes Training](guide/de/01-quick-start.md) | [Quick Start & First Ride/Run](guide/en/01-quick-start.md) |
| 2 | [Sensoren, Geräte & Dual-Protokoll-Hardware](guide/de/02-sensors-dual-protocol.md) | [Sensors, Devices & Dual-Protocol Hardware](guide/en/02-sensors-dual-protocol.md) |
| 3 | [Ausrüstung & Sensor-Matrix](guide/de/03-equipment-sensor-matrix.md) | [Equipment & Sensor Matrix](guide/en/03-equipment-sensor-matrix.md) |
| 4 | [Anpassbares Live-Cockpit & Tracking-Tabs](guide/de/04-live-cockpit-tabs.md) | [Customizable Live Cockpit & Tracking Tabs](guide/en/04-live-cockpit-tabs.md) |
| 5 | [Karten, GPX-Routen, Höhenprofile & Strava Live Segmente](guide/de/05-maps-routes-climbs-segments.md) | [Maps, GPX Routes, Climb Profiles & Strava Live Segments](guide/en/05-maps-routes-climbs-segments.md) |
| 6 | [Lieblingsstrecken & Routen-Clustering](guide/de/06-automatic-route-clustering.md) | [Route Clustering & Automated Intelligence](guide/en/06-automatic-route-clustering.md) |
| 7 | [Physiologie, Trainingszonen & Leistungsanalyse](guide/de/07-physiology-training-zones.md) | [Physiology, Training Zones & Performance Analytics](guide/en/07-physiology-training-zones.md) |
| 8 | [Workout-Auswertung, Perioden 2.0 & Jahresstatistiken](guide/de/08-workout-aftermath-periods.md) | [Workout Aftermath, Periods 2.0 & Lifetime Statistics](guide/en/08-workout-aftermath-periods.md) |
| 9 | [Datensouveränität, Export & Cloud-Synchronisation](guide/de/09-export-cloud-sync.md) | [Data Sovereignty, Export & Cloud Sync](guide/en/09-export-cloud-sync.md) |

---

## Key Highlights & Philosophy

- **100% Local Data Ownership & Free Core**: Your workout records and GPS tracks reside securely on your own device in an open SQLite database. Recording, maps, all smartphone sensors (GPS, ATT-Fused, barometer), 1 external BLE/ANT+ sensor, and offline GPX/TCX/FIT exports remain 100% free and ad-free forever; optional Pay-What-You-Want Supporter plans unlock unlimited external sensors.
- **Dual-Protocol Hardware, Radar & Polar Ecosystem**: Connect Bluetooth LE and native ANT+ sensors seamlessly with failover, Cycling Rearview Radar (BLE V1/V2 & ANT+ `0x28`/`0x23`), Polar H10/Verity Sense offline flash backfill, 200 Hz IMU running dynamics, and unified ATT-Fused 3D sensor fusion.
- **Professional Sports Science & HRV Analytics**: Calculate Weighted Power ($\text{WP}$), Relative Intensity ($\text{RI}$), Training Load ($\text{Load}$), Skiba Anaerobic Work Capacity balance ($W'_{\text{bal}}$), real-time HRV & DFA $\alpha_1$ aerobic thresholds, and longitudinal Training Load & Form (Fitness, Fatigue, Form).
