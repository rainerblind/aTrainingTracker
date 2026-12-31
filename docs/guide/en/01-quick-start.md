# Chapter 1: Quick Start & First Workout

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 The Start Tab & Sport Selection

When you open **aTrainingTracker**, you begin right on the **Start** tab—ready to press Start immediately with just your smartphone, or pair external sensors from casual rides and 5Ks all the way up to a Marathon or Ironman:

- **Sensor Status Bar (at the top)**: Gives you an instant overview of which internal and external telemetry sources are active (elapsed time, GPS fix, altitude, storage, plus speed, cadence, heart rate, and power once connected).
- **Known Locations**: If you launch a workout at a saved reference location (e.g. *"Home detected"*), the app automatically calibrates the barometric altimeter to the stored true elevation.
- **Sensor Scan (`Scan`)**: Whenever you have paired ANT+ or Bluetooth LE sensors, the app automatically scans for them upon launch. Tap **Scan** to initiate a new search cycle at any time.
- **Starting Recording**: Tapping the large blue **Play button** starts your workout.
  - *Permission flow:* On first launch, the app asks step-by-step for the required runtime permissions: **Location** (for GPS tracks), **Notifications** (for ongoing status in the notification shade), **Nearby Devices / Bluetooth** (if BLE sensors are paired), **Background Location ("Allow all the time")**, and an exemption from **Battery Optimization** so Android does not terminate long rides with the screen locked.
- **Sport Types (`Run`, `Bike`, `Other`)**: While only GPS or a heart rate strap is active, the sport type defaults to *Other*. Once a bike sensor (speed, cadence, or power meter) connects, the app switches automatically to **Bike**; with a foot pod, it switches to **Run**. You can also tap any sport type manually at any time.
- **Select Route (bottom)**: Optionally load a GPX course from your files or history for live map and elevation profile navigation.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Start Tab & Sport Selection" /></a>
  <br/><sub><em>The Start tab before recording begins</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Live Cockpit & Quick Start

Swipe left (or tap **Standard**, **Power**, **Map**, or **Laps** in the top tab row) to enter the live telemetry cockpit:

- **Clean Telemetry Tiles with Live Sparklines**: Displays active duration, distance, time of day, speed, cadence, heart rate, and power—enriched with 5-minute rolling sparklines and color-coded zone gauge bars.
- **Direct Start from Cockpit**: If you swipe into the cockpit before recording starts, a compact **Not started** banner lets you start recording directly without switching back to the *Start* tab.
- **Radar Overlay, Tail Light & Bike Bell**: An optional edge overlay tracks approaching vehicles, while the bottom quick actions keep the **Radar Tail Light switch** (when supported) and the prominent orange **Bell button** within thumb reach (short tap for a single chime, press and hold for continuous ringing).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Standard Live Cockpit" /></a>
  <br/><sub><em>Active live cockpit with zone gauges, sparklines, radar & bell</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Auto-Pause, Manual Pause & Stop

During your workout, **aTrainingTracker** handles stops and pauses seamlessly:

- **Automatic Pause (`Auto-Pause`)**: Whenever you stop and your speed drops below the configured threshold, the app automatically engages **Auto-Pause** and halts active workout time. A yellow banner appears in the cockpit—if you wish to continue recording while standing still, simply tap **Resume now**.
- **Manual Pause**: To pause the session manually, switch to the leftmost tab (labeled **Tracking** during an active ride) and tap the large **Pause** symbol.
- **Resume or Stop**: Once paused, the first tab is labeled **Pause** and displays two large action buttons:
  - **Resume (Play)**: Resumes active recording.
  - **Stop (Square)**: Terminates the session, saves the workout immediately into the local SQLite database, and initiates automatic background export.
- **Live Sensor Status & Segments**: Even while paused, the *Pause* tab continues showing your connected sensors and calibration status at a glance; out on the road, approaching Strava Live Segments also slide up automatically in the cockpit (see Chapter 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Auto-Pause & Live Segment" /></a>
  <br/><sub><em>Auto-Pause banner & live segment preview in cockpit</em></sub>
</td>
</tr>
</table>

---

[Next Chapter: Sensors & Hardware](02-sensors-dual-protocol.md) | [Back to Table of Contents](index.md)
