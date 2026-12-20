# Chapter 2: Sensors, Devices & Dual-Protocol Hardware (BLE & ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Bluetooth LE & ANT+ Dual-Protocol Pairing

**aTrainingTracker** features a versatile multi-protocol sensor engine supporting simultaneous Bluetooth Low Energy (BLE) and native ANT+ device connectivity:

- **Supported Profiles**:
  - Heart Rate monitors & optical armbands (BLE Heart Rate & ANT+ HRM, including beat-to-beat RR intervals for HRV / DFA α1)
  - Cycling Power meters (BLE Cycling Power & ANT+ PWR, including Left/Right balance)
  - Cadence & Speed sensors (BLE CSC & ANT+ BSC)
  - Cycling Rearview Radar & Smart Tail Lights (BLE V1/V2 & ANT+ `0x28`/`0x23`)
  - Running Dynamics & Footpods (BLE RSC & ANT+ Stride), temperature sensors, and BLE iTPMS tire pressure sensors
- **Scanning & Management**:
  Open **All Sensors** (*Alle Sensoren*) from the navigation drawer (tabs *Connected* / *Paired* / *Known*). The app automatically scans for active transmitters in range and can periodically retry lost sensors with exponential backoff. Use the toggle switches to connect or disconnect individual sensors effortlessly, and tap the `+` button to pair new devices.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Sensor Pairing & Overview" /></a>
  <br/><sub><em>Overview of all known and paired telemetry sensors</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Smartphone Sensors, Barometric Calibration & Open-Meteo DEM

Raw GPS altitude measurements are subject to atmospheric and geometric satellite dilution ($\pm 15\text{--}30\text{ m}$). If your smartphone includes an onboard barometer, **aTrainingTracker** harnesses this high-precision pressure sensor alongside topographic elevation models:

- **Known Locations (*Lieblingsorte*)**: Define fixed reference coordinates (such as your home or regular trailhead) with known true elevation. Known Locations display enlarged **175×120 dp landscape map previews**. Starting a workout there calibrates the barometric altimeter absolutely with zero initial drift.
- **Manual Calibration**: At any time, open the **Calibrate Altitude** bottom sheet from the menu or altitude indicator icon, enter your current elevation, and optionally save the spot as a Known Location.
- **Open-Meteo DEM & Backup Sources**: Alongside barometric pressure, GPS altitude, and Google Fused Location, the *Topographic Altitude (DEM)* source matches your GPS position against locally cached route elevation models or online **Open-Meteo** DEM lookups.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Barometric Altitude Calibration" /></a>
  <br/><sub><em>Altitude calibration dialog with reference elevation input</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Sensor Priority, Redundancy Failover & Battery Telemetry

When multiple sensors report the same telemetry metric simultaneously (e.g. power via BLE and ANT+, or speed via wheel sensor vs. GPS):

1. **Hardware Wheel Sensor Beats GPS**: Direct wheel rotation counting always takes precedence over satellite Doppler speed (essential in tunnels and dense forests), with optional continuous GNSS wheel circumference auto-calibration.
2. **Seamless Failover**: If a radio link drops temporarily, the alternate protocol, **ATT-Fused**, or internal GPS instantly takes over without leaving gaps in your track record.
3. **Dual-Protocol Overview & Battery Monitoring**: In **All Sensors**, BLE transmitters (blue badges, e.g. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), native ANT+ sensors (black badges, e.g. *Magene S3+*), and internal/fusion sources (*ATT-Fused*) appear side by side with battery percentages and last-seen timestamps.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Dual-Protocol Sensor List & Battery Monitoring" /></a>
  <br/><sub><em>BLE & ANT+ sensors, ATT-Fused, radar & battery telemetry</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Cycling Rearview Radar & Smart Tail Light (BLE V1/V2 & ANT+)

Starting with V5.0.0, **aTrainingTracker** delivers comprehensive support for cycling rearview radars and smart tail lights (e.g. Garmin Varia, Magene, Bryton, Wahoo):

- **Dual-Protocol Connectivity**: Connects over **Bluetooth LE** (V1 and 2D **V2** telemetry with vehicle sizing and lateral passing clearance, including a direct Bluetooth pairing prompt when a V2-capable radar runs in legacy V1 mode) as well as native **ANT+** (Bike Radar profile `0x28` plus companion Bike Light profile `0x23`).
- **Visual Radar Overlay (`RadarEdgeOverlay`)**:
  - **Compact Strip**: Slim left- or right-edge strip with color-coded approaching target dots and threat states; automatically fades out 3 seconds after the road clears and reappears immediately on the next approaching vehicle.
  - **Smart Overlay**: Displays edge-aligned vehicles for 1D radars and full-width 2D lane positioning for V2 radars—selectable as **Compact Badge** or **Top-Down Vehicles** silhouettes (light vehicle, car, heavy truck/bus) with distance and closing speed.
- **Audio, Haptic Alerts & 1-Tap Snooze**:
  - Configurable alert modes (*All*, *Approach*, *Fast Only ≥ 30 km/h*, *Muted*), optional **3D Stereo Audio Panning** in headphones (Right-/Left-Hand Traffic, lane-change tick, speed-adaptive pitch), speaker boost, and haptic vibration.
  - **1-Tap Audio Snooze**: Temporarily silence alerts directly from the quick-switch sheet (*15 min*, *30 min*, *High-Threat Only*, or *Mute Rest of Ride*). **Peloton Mode Audio Sync** and the **Smart Urban Congestion Filter** suppress repetitive chimes in group rides or slow city queues while preserving high-speed alerts.
- **Tail Light & Deceleration Brake Light Control**:
  - Open **Radar Tail Light** (`RadarLightQuickSwitchSheet`) to select *Manual*, *Fixed Mode* (auto on/off at workout start/finish), or *Smart Auto* (adapts to ambient daylight, tunnels, dusk, and traffic), plus light modes (*Off (Radar Only)*, *Solid*, *Peloton*, *Day Flash*, *Night Flash*).
  - **StVZO Mode**: Automatically disables flashing modes on StVZO-compliant hardware.
  - **Deceleration Brake Light**: Brightens the tail light for 2.0 s during sharp smartphone IMU/GPS deceleration (automatically bypassed on radars with native hardware brake sensors such as RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Radar Smart Overlay & Tail Light Control" /></a>
  <br/><sub><em>2D Radar Smart Overlay with Tail Light & Audio Snooze sheet</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Polar H10 & Verity Sense Ecosystem

**aTrainingTracker** integrates deeply with **Polar H10** (ECG chest strap) and **Polar Verity Sense** (optical armband/swim sensor) on Android 13+ for offline memory and live IMU streaming:

- **Offline Flash Backup & Stop-Time / Aftermath Backfill**: Enable **Backup Recording** in device settings to record directly into internal sensor flash memory (HR + RR intervals on Polar H10; optical 1 Hz HR on Polar Verity Sense). After BLE dropouts or pool sessions with your phone in a locker, the app automatically backfills missing spans on workout stop—and if the immediate sync cannot reach the sensor, an aftermath retry banner (**Sync Now**) lets you download and merge the data later.
- **200 Hz Live IMU Running Dynamics & Cadence**: Over a single Polar connection, **Polar H10** streams **200 Hz chest accelerometer** data to compute live running cadence and **Running Dynamics** (*Vertical Oscillation*, *Ground Contact Time*, *GCT Balance L/R*, *Step Length*, and *Vertical Ratio*) without a separate footpod. **Polar Verity Sense** streams live ACC/GYRO data in Blue Sensor Mode for arm-based running cadence.
- **Polar Verity Sense Swim Mode**: Record pool sessions directly in the Verity Sense Swim Mode. After swimming, press the sensor button to exit Swim Mode (returning to the blue LED) and sync heart rate plus turn timestamps straight into your swimming workout (see also Chapter 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 ATT-Fused 3D Odometry & Barometric EKF

The unified virtual 3D sensor **ATT-Fused** combines horizontal odometry and vertical altitude/slope fusion inside a single configurable source:

- **Position & Speed Fusion (5-State EKF)**: Fuses **GNSS positions**, paired **wheel speed sensors** (with continuous **wheel circumference auto-calibration** against GNSS), and your phone's **3D gyroscope IMU** for uninterrupted tracking through tunnels, urban canyons, and dense forest canopy.
- **Altitude & Slope Fusion (Vertical Kalman Filter)**: Blends **Barometric Altitude**, **Topographic Altitude (DEM)** (local route cache & Open-Meteo), **GPS Altitude** for long-term drift correction, and **Speed Coupling** (standstill clamp & $\mathrm{d}h = g \cdot \mathrm{d}s$) for drift-free altitude and responsive gradient readouts with zero phantom climb gain while stopped.
- **Granular Source Toggles**: Tap **ATT-Fused** inside **All Sensors** to enable or disable the *Position & Speed* and *Altitude & Slope* sections or individual input sensors independently.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="ATT-Fused 3D Configuration" /></a>
  <br/><sub><em>Configuring ATT-Fused (Position, Speed, Altitude & Slope)</em></sub>
</td>
</tr>
</table>

---

[Previous Chapter: Quick Start](01-quick-start.md) | [Next Chapter: Equipment & Sensor Matrix](03-equipment-sensor-matrix.md) | [Back to Table of Contents](index.md)
