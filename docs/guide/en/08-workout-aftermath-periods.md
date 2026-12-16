# Chapter 8: Workout Aftermath, Periods 2.0 & Annual Analytics

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Detailed Workout Retrospective, Header Actions & Radar Traffic

Following session completion and storage, **aTrainingTracker** opens a holistic retrospective breakdown organized into customizable tabs (**Overview**, **Map & Charts**, **Zones**, plus *Power Curve* and *Pauses* when available):

- **Unified Header Action Icons**: In the top-right header, a subtle divider separates global display configuration (**`[Tune]`** – *Display & tabs for all workouts*) from per-workout actions (**`[⇄]`** change favorite route, **`[Edit]`** edit this workout, **`[Share]`** share this workout).
- **Overview & Core Metrics**: Active/total duration, distance, climbing, WP/RI/Load/VI, EF & Pw:Hr, Skiba W'bal battery, gear, and notes at a glance.
- **Radar Traffic Summary (`RadarTrafficSummaryCard`)**: For rides recorded with a rearview radar, a dedicated card reports total vehicles passed, traffic density (*veh/km* & *veh/h*), max closing and vehicle speeds, high-threat passes, and (with V2 radars) minimum passing clearance, close-pass warnings, and heavy-vehicle share—paired with pass hotspot markers on the map.
- **Post-Workout ERTS Smoothing**: Enabled under *Expert Settings → Sensors & GPS Filter*, automatic bidirectional **Extended Rauch-Tung-Striebel (ERTS)** forward-backward smoothing refines GPS trajectories and elevation profiles after saving without phase lag.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Workout Overview with Header Icons & Radar Traffic Summary" /></a>
  <br/><sub><em>Overview tab with unified header actions, core metrics & Radar Traffic Summary</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 DFA α1 Analytics & Swimming Retrospective

For workouts recorded with an HRV chest strap or swimming setup, **aTrainingTracker** provides specialized analytical cards:

- **3-Zone DFA α1 Graph (Inverted Y-Axis)**: Inside the telemetry chart stack, **DFA α1** renders across `[0.2 – 1.4]` with 3-zone background bands (Green/Orange/Red) and an **inverted Y-axis** so higher physiological strain (lower α1) rises visually upward just like heart rate and power.
- **DFA α1 Scatter Plot & Threshold Estimates**: **DFA α1 Aerobic Threshold Dynamics** plots α1 against heart rate, power, or pace with an ordinary least-squares regression line and `T1`/`T2` crosshairs, complemented by confidence-gated **HRVT1 / HRVT2 estimates** (with consensus-guarded zone updates) and **Autonomic Durability** (DFA α1 drift between fresh and late segments).
- **Swimming Retrospective (`SwimmingSection` & `SwimWorkoutAdjustCard`)**:
  - Pre-activate the *Swimming* sport type and default pool length (`25 m`, `50 m`, `25 yd`, or *Custom*) in *Expert Settings → Swimming & Pool*.
  - After a pool session (e.g. synced from *Polar Verity Sense Swim Mode*), use the **Swim Settings** card directly inside Workout Details to switch pool length or step the length count with **`+`/`-`**—automatically recalculating total distance and swim pace on the spot.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="DFA α1 Graph with Inverted Y-Axis & Scatter Plot" /></a>
  <br/><sub><em>3-zone DFA α1 time-series (inverted Y-axis) & aerobic threshold scatter plot</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Periods 2.0: Weeks, Months & Years

To understand periodization cycles and long-term athletic volume across calendar boundaries:

- **Calendar Aggregation**: Transition smoothly between daily, weekly, monthly, and yearly summaries.
- **Weekly & Monthly Cards**:
  - Summarizes duration, distance, and elevation gain paired with daily mini-bar charts.
  - Highlights the longest session of each period with route map previews and telemetry summary.
- **Sport Filtering**: Filter by cycling, running, or other activities to isolate specific training disciplines.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Periods 2.0 Weekly View" /></a>
  <br/><sub><em>Weekly cards with activity bar charts & route maps</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Yearly Activity Contribution Grid

Under the annual view, the **Yearly Activity Grid** visualizes every single calendar day of the training season:

- **Sport Color-Coding**:
  - Contribution cells are color-coded based on the primary discipline of the day: **Blue** for cycling, **Orange** for running, and **Turquoise** for other activities.
- **4-Level Quartile Intensity**:
  - Color saturation scales across four intensity quartiles (from subtle pastel to deep saturated hues).
  - Promotes athletic consistency, turning workout adherence and rest intervals into a compelling visual mosaic.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Yearly Activity Contribution Grid" /></a>
  <br/><sub><em>Annual activity grid with sport-coded 4-quartile intensity blocks</em></sub>
</td>
</tr>
</table>

---

[Previous Chapter: Physiology & Training Zones](07-physiology-training-zones.md) | [Next Chapter: Data Sovereignty & Export](09-export-cloud-sync.md) | [Back to Table of Contents](index.md)
