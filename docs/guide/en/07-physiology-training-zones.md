# Chapter 7: Physiology, Training Zones & Performance Analytics

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Coggan 7-Zone Power Model, FTP, CP & W'

Rigorous training prescription demands mathematically grounded physiological thresholds. Under **Profile & Zones** (*Profil & Zonen*), configure your personal power and heart rate thresholds:

- **Functional Threshold Power (FTP)**: Foundation for Coggan's classic 7-zone power distribution (from *Z1 Active Recovery* through *Z4 Lactate Threshold* to *Z6/Z7 Anaerobic Capacity*).
- **Critical Power (CP) & Anaerobic Work Capacity (W')**:
  - `CP`: True asymptote of sustainable aerobic metabolism in watts.
  - `W'`: Finite anaerobic battery available above CP, measured in kilojoules (kJ).
  - **Built-In 2-Point CP/W' Estimator**: Input any two maximal all-out efforts to compute CP and W' algebraically.
- **Heart Rate Zones**: Automated zone boundaries computed using Karvonen Heart Rate Reserve formulas accounting for resting and maximum pulse rates.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Coggan 7-Zone Power Model" /></a>
  <br/><sub><em>Configuring Coggan cycling power zones in Profile & Zones</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Scientific Telemetry Metrics & Zone Histograms

During and after your sessions, **aTrainingTracker** computes state-of-the-art exercise physiology metrics and high-resolution distribution histograms:

- **Weighted Power ($\text{WP}$)**: Weighted power reflecting the true physiological cost of non-steady efforts (surges, hills, descents).
- **Relative Intensity ($\text{RI}$)**: Ratio of WP to your current FTP ($\text{RI} = \text{WP} / \text{FTP}$).
- **Training Load ($\text{Load}$)**: Holistic physiological dose of the session:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Skiba Anaerobic Battery ($W'_{\text{bal}}$)**: Real-time estimate of remaining anaerobic work capacity and replenishment rates during sub-CP recoveries.
- **Efficiency Factor ($\text{EF}$) & Aerobic Decoupling ($\text{Pw:Hr}$)**: Work rate to cardiac output ratio. Cardiac drift ($\text{Pw:Hr} > 5\%$) indicates cardiovascular fatigue.
- **Power & Heart Rate Histograms**: Inside the **Zones** tab, switch seamlessly between *Bars*, *Columns*, and fine-grained *Histogram* views to inspect exact time-in-zone distributions.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Power & Heart Rate Distribution" /></a>
  <br/><sub><em>Heart rate & power zone distribution histograms in the Zones tab</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Training Load & Form

The integrated load & form tracker models your longitudinal athletic development based on the Banister impulse-response model:

- **Fitness (42 days)**: Exponentially weighted training load across the past 42 days (blue curve).
- **Fatigue (7 days)**: Acute fatigue accrued over the past 7 days (pink curve).
- **Form (Balance)**: Balance between fitness and fatigue ($\text{Form} = \text{Fitness} - \text{Fatigue}$, orange curve). Positive form values indicate race readiness.
- **Acute:Chronic Workload Ratio (ACWR)** & **7-Day Ramp Rate**: Safeguard against overtraining injuries and guide peak performance tapering.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Training Load & Form" /></a>
  <br/><sub><em>Training load and form curves (Fitness, Fatigue, Form)</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV, Live DFA α1 & Morning Readiness

Starting with V5.0.0, **aTrainingTracker** includes an end-to-end Heart Rate Variability suite for real-time aerobic threshold guidance and daily recovery tracking:

- **Beat-to-Beat RR Interval Streaming**: Use an unsmoothed ECG chest strap (e.g. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*) for accurate beat-to-beat telemetry. Sensors applying internal firmware smoothing are automatically flagged with a warning.
- **Live Cockpit Tiles (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** runs over a rolling 2-minute window (updated every 5 seconds), and **rMSSD** over 60 seconds.
  - The **3-Zone Gauge Bar** signals autonomic intensity at a glance: **Aerobic > 0.75** (Green, Zone 2), **Threshold Transition 0.50–0.75** (Orange, Zone 3), and **Anaerobic < 0.50** (Red, Zone 4).
  - A configurable artifact gate (default `5.0%`, tunable `3.0%–5.0%`) suppresses noisy windows automatically.
- **HRV Tab in `Profile & Zones` & Guided DFA α1 Threshold Test**:
  - Customize your `T1` (default `0.75`) and `T2` (default `0.50`) thresholds and cockpit gauge styling in the **HRV (DFA α1)** tab.
  - Tap **Start Guided Threshold Test** to run a **Progressive Step Test** (3- or 4-minute steps) or a **Continuous Ramp Test** (MRT-adjusted) for Cycling (watts) or Running (pace). Once DFA α1 remains below `0.45` for 60 s, both `HRVT1` and `HRVT2` are captured submaximally without riding to exhaustion.
- **Morning HRV Check & Health Connect**:
  - Perform a 60 s or 120 s resting reading upon waking (ECG chest strap or *Polar Verity Sense* optical PPI stored in an isolated optical baseline, with adaptive auto-extension on motion artifacts), optionally paired with **Morning Sleep & Wellness** (sleep duration, quality, energy, muscle feel, and context tags).
  - Track your 7-day rolling mean against your 60-day SWC baseline corridor in the **HRV Readiness Trend**, or optionally import nocturnal resting HRV, resting heart rate, and sleep sessions locally from **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="HRV (DFA α1) Zones & Threshold Test" /></a>
  <br/><sub><em>HRV (DFA α1) tab in Profile & Zones with 3-zone bar & guided test</em></sub>
</td>
</tr>
</table>

---

[Previous Chapter: Favorite Routes](06-automatic-route-clustering.md) | [Next Chapter: Workout Aftermath & Periods](08-workout-aftermath-periods.md) | [Back to Table of Contents](index.md)
