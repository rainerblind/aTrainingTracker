#!/usr/bin/env python3
"""
device_testing/replay_workout.py - Synchronized TCX Workout Replay Tool
=============================================================
Replays recorded Garmin / Strava TCX activities with simultaneous
BLE Cycling Power (0x1818), BLE Heart Rate (0x180D), and ADB mock GPS
simulation on connected Android test devices.

Features:
- PyQt6 Desktop GUI with modern obsidian dark theme, transport controls,
  interactive timeline scrubber, high-glanceability digital gauges, and
  connection status badges.
- Headless CLI mode (--headless / --cli) for display-less CI runners.
- BLE GATT peripheral simulation over BlueZ D-Bus.
- ADB mock location provider injection across gps, network, and fused.

Usage:
    python3 device_testing/replay_workout.py [workout.tcx]
    python3 device_testing/replay_workout.py --headless [workout.tcx]
    python3 device_testing/replay_workout.py --no-ble --no-gps
"""

import sys
import os
import math
import time
import signal
import atexit
import argparse
import subprocess
import threading
import queue
from dataclasses import dataclass
from typing import List, Tuple, Optional, Callable, Any
import xml.etree.ElementTree as ET

# --- Non-blocking terminal input for CLI ---
try:
    import select
    import termios
    import tty
    HAS_TERMIOS = True
except ImportError:
    HAS_TERMIOS = False

# --- BlueZ DBus GATT optional imports ---
try:
    import dbus
    import dbus.exceptions
    import dbus.mainloop.glib
    import dbus.service
    from gi.repository import GLib
    HAS_DBUS = True
except ImportError:
    HAS_DBUS = False

# --- PyQt6 optional imports ---
try:
    from PyQt6.QtWidgets import (
        QApplication, QMainWindow, QWidget, QVBoxLayout, QHBoxLayout,
        QGridLayout, QPushButton, QLabel, QSlider, QComboBox, QFileDialog,
        QFrame, QPlainTextEdit
    )
    from PyQt6.QtCore import Qt, QTimer, pyqtSignal, QObject
    from PyQt6.QtGui import QFont, QPalette, QColor
    HAS_PYQT6 = True
except ImportError:
    HAS_PYQT6 = False

# --- Simulator module imports (device_testing/ble_hr_simulator.py & device_testing/ble_radar_simulator.py) ---
try:
    from device_testing.ble_hr_simulator import RrSynthesizer
    from device_testing.ble_radar_simulator import (
        RadarKinematicsEngine, RadarPayloadBuilder, RadarLightMode,
        RadarTargetState, ThreatLevel, VehicleSizeCategory, LaneState,
        compute_advertising_pdu_size,
        RADAR_CONTROL_SERVICE_UUID, RADAR_CONTROL_WRITE_UUID, RADAR_CONTROL_NOTIFY_UUID,
        REARVUE_MODE_OFF, REARVUE_MODE_SOLID, REARVUE_MODE_PELOTON,
        REARVUE_MODE_DAY_FLASH, REARVUE_MODE_NIGHT_FLASH,
        REARVUE_TO_LEGACY_MAP, LEGACY_TO_REARVUE_MAP,
        REARVUE_PERSISTENT_TO_LEGACY_MAP, LEGACY_TO_REARVUE_SLOT_MAP,
        MODEL_NUMBER_CHARACTERISTIC_UUID,
    )
except ImportError:
    try:
        from ble_hr_simulator import RrSynthesizer
        from ble_radar_simulator import (
            RadarKinematicsEngine, RadarPayloadBuilder, RadarLightMode,
            RadarTargetState, ThreatLevel, VehicleSizeCategory, LaneState,
            compute_advertising_pdu_size,
            RADAR_CONTROL_SERVICE_UUID, RADAR_CONTROL_WRITE_UUID, RADAR_CONTROL_NOTIFY_UUID,
            REARVUE_MODE_OFF, REARVUE_MODE_SOLID, REARVUE_MODE_PELOTON,
            REARVUE_MODE_DAY_FLASH, REARVUE_MODE_NIGHT_FLASH,
            REARVUE_TO_LEGACY_MAP, LEGACY_TO_REARVUE_MAP,
            REARVUE_PERSISTENT_TO_LEGACY_MAP, LEGACY_TO_REARVUE_SLOT_MAP,
            MODEL_NUMBER_CHARACTERISTIC_UUID,
        )
    except ImportError:
        RrSynthesizer = None
        RadarKinematicsEngine = None
        RadarPayloadBuilder = None
        RadarLightMode = None
        RadarTargetState = None
        ThreatLevel = None
        VehicleSizeCategory = None
        LaneState = None
        compute_advertising_pdu_size = None
        RADAR_CONTROL_SERVICE_UUID = '6a4e2f00-667b-11e3-949a-0800200c9a66'
        RADAR_CONTROL_WRITE_UUID = '6a4e2f11-667b-11e3-949a-0800200c9a66'
        RADAR_CONTROL_NOTIFY_UUID = '6a4e2f14-667b-11e3-949a-0800200c9a66'
        REARVUE_MODE_OFF = 0x1F
        REARVUE_MODE_SOLID = 0x11
        REARVUE_MODE_PELOTON = 0x12
        REARVUE_MODE_DAY_FLASH = 0x13
        REARVUE_MODE_NIGHT_FLASH = 0x14
        REARVUE_TO_LEGACY_MAP = {
            0x1F: 0x00, 0x11: 0x01, 0x12: 0x05, 0x13: 0x07, 0x14: 0x06,
        }
        LEGACY_TO_REARVUE_MAP = {
            0x00: 0x1F, 0x01: 0x11, 0x05: 0x12, 0x07: 0x13, 0x06: 0x14,
        }
        REARVUE_PERSISTENT_TO_LEGACY_MAP = {
            0x01: 0x01, 0x02: 0x05, 0x03: 0x06, 0x04: 0x07, 0x05: 0x00,
        }
        LEGACY_TO_REARVUE_SLOT_MAP = {
            0x01: 0x00, 0x05: 0x01, 0x06: 0x02, 0x07: 0x03, 0x00: 0x04,
        }
        MODEL_NUMBER_CHARACTERISTIC_UUID = '00002a24-0000-1000-8000-00805f9b34fb'


EARTH_RADIUS_METERS = 6371000.0


# ==============================================================================
# 1. Geodesic Math & Helpers
# ==============================================================================

def haversine_distance(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Calculates great-circle distance between two coordinates in meters."""
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    delta_phi = math.radians(lat2 - lat1)
    delta_lambda = math.radians(lon2 - lon1)

    a = (math.sin(delta_phi / 2.0) ** 2 +
         math.cos(phi1) * math.cos(phi2) * (math.sin(delta_lambda / 2.0) ** 2))
    c = 2.0 * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))
    return EARTH_RADIUS_METERS * c


def calculate_bearing(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Calculates forward initial azimuth bearing in degrees [0, 360)."""
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    delta_lambda = math.radians(lon2 - lon1)

    y = math.sin(delta_lambda) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(delta_lambda)
    bearing_rad = math.atan2(y, x)
    bearing_deg = math.degrees(bearing_rad)
    return (bearing_deg + 360.0) % 360.0


def format_duration(seconds: float) -> str:
    """Formats seconds into HH:MM:SS."""
    sec = int(max(0.0, seconds))
    h = sec // 3600
    m = (sec % 3600) // 60
    s = sec % 60
    return f"{h:02d}:{m:02d}:{s:02d}"


# ==============================================================================
# 2. TCX Data Structures & Parsing Engine
# ==============================================================================

@dataclass
class TcxPoint:
    time_iso: str
    time_sec: float
    lat: float
    lon: float
    ele: float = 0.0
    dist: float = 0.0
    hr: int = 0
    cadence: int = 0
    watts: int = 0
    speed_mps: float = 0.0
    bearing: float = 0.0


class TcxParser:
    """Parses Garmin/Strava TCX activities extracting timestamped trackpoints."""

    @staticmethod
    def parse_file(file_path: str) -> List[TcxPoint]:
        if not os.path.isfile(file_path):
            raise FileNotFoundError(f"TCX file not found: {file_path}")

        tree = ET.parse(file_path)
        root = tree.getroot()

        # Handle wildcard namespaces
        raw_records: List[dict] = []
        start_epoch: Optional[float] = None

        # Trackpoints may appear under Activity/Lap/Track/Trackpoint or Course/Track/Trackpoint
        for trkpt in root.iter():
            if not trkpt.tag.endswith("Trackpoint"):
                continue

            time_elem = None
            pos_elem = None
            ele_elem = None
            dist_elem = None
            hr_elem = None
            cad_elem = None
            ext_elem = None

            for child in trkpt:
                tag = child.tag.split("}")[-1] if "}" in child.tag else child.tag
                if tag == "Time":
                    time_elem = child
                elif tag == "Position":
                    pos_elem = child
                elif tag == "AltitudeMeters":
                    ele_elem = child
                elif tag == "DistanceMeters":
                    dist_elem = child
                elif tag == "HeartRateBpm":
                    hr_elem = child
                elif tag == "Cadence":
                    cad_elem = child
                elif tag == "Extensions":
                    ext_elem = child

            # Extract optional Position (LatitudeDegrees / LongitudeDegrees)
            lat: Optional[float] = None
            lon: Optional[float] = None
            if pos_elem is not None:
                lat_elem = None
                lon_elem = None
                for pchild in pos_elem:
                    ptag = pchild.tag.split("}")[-1] if "}" in pchild.tag else pchild.tag
                    if ptag == "LatitudeDegrees":
                        lat_elem = pchild
                    elif ptag == "LongitudeDegrees":
                        lon_elem = pchild
                if lat_elem is not None and lon_elem is not None and lat_elem.text and lon_elem.text:
                    try:
                        lat = float(lat_elem.text)
                        lon = float(lon_elem.text)
                    except ValueError:
                        lat = None
                        lon = None

            # Time parsing
            time_iso = time_elem.text.strip() if time_elem is not None and time_elem.text else ""
            if lat is None and lon is None and not time_iso:
                # Trackpoint has neither GPS position nor timestamp; skip
                continue

            time_sec = 0.0
            if time_iso:
                # Parse ISO-8601 timestamp e.g. 2026-10-10T10:00:00Z
                try:
                    iso_clean = time_iso.replace("Z", "+00:00")
                    import datetime
                    dt = datetime.datetime.fromisoformat(iso_clean)
                    epoch = dt.timestamp()
                    if start_epoch is None:
                        start_epoch = epoch
                    time_sec = max(0.0, epoch - start_epoch)
                except Exception:
                    time_sec = float(len(raw_records))
            else:
                time_sec = float(len(raw_records))

            # Optional Altitude
            ele: Optional[float] = None
            if ele_elem is not None and ele_elem.text:
                try:
                    ele = float(ele_elem.text)
                except ValueError:
                    ele = None

            # Optional Distance
            dist = 0.0
            has_dist = False
            if dist_elem is not None and dist_elem.text:
                try:
                    dist = float(dist_elem.text)
                    has_dist = True
                except ValueError:
                    dist = 0.0

            # Heart Rate
            hr = 0
            if hr_elem is not None:
                for val in hr_elem:
                    if val.tag.endswith("Value") and val.text:
                        try:
                            hr = int(round(float(val.text)))
                        except ValueError:
                            hr = 0

            # Cadence
            cadence = 0
            if cad_elem is not None and cad_elem.text:
                try:
                    cadence = int(round(float(cad_elem.text)))
                except ValueError:
                    cadence = 0

            # Extensions (Watts, Speed)
            watts = 0
            speed_mps = 0.0
            has_speed = False
            if ext_elem is not None:
                for ext in ext_elem.iter():
                    etag = ext.tag.split("}")[-1] if "}" in ext.tag else ext.tag
                    if etag == "Watts" and ext.text:
                        try:
                            watts = int(round(float(ext.text)))
                        except ValueError:
                            watts = 0
                    elif etag == "Speed" and ext.text:
                        try:
                            speed_mps = float(ext.text)
                            has_speed = True
                        except ValueError:
                            speed_mps = 0.0

            raw_records.append({
                "time_iso": time_iso,
                "time_sec": time_sec,
                "lat": lat,
                "lon": lon,
                "ele": ele,
                "dist": dist,
                "has_dist": has_dist,
                "hr": hr,
                "cadence": cadence,
                "watts": watts,
                "speed_mps": speed_mps,
                "has_speed": has_speed,
            })

        known_pos_indices = [
            i for i, r in enumerate(raw_records)
            if r["lat"] is not None and r["lon"] is not None
        ]
        if not known_pos_indices:
            raise ValueError(f"No valid trackpoints found in TCX file: {file_path}")

        # Linearly interpolate missing (lat, lon) across variable-interval GPS gaps (REQ-TOOL-006.1)
        first_pos_idx = known_pos_indices[0]
        for i in range(0, first_pos_idx):
            raw_records[i]["lat"] = raw_records[first_pos_idx]["lat"]
            raw_records[i]["lon"] = raw_records[first_pos_idx]["lon"]

        last_pos_idx = known_pos_indices[-1]
        for i in range(last_pos_idx + 1, len(raw_records)):
            raw_records[i]["lat"] = raw_records[last_pos_idx]["lat"]
            raw_records[i]["lon"] = raw_records[last_pos_idx]["lon"]

        for k in range(len(known_pos_indices) - 1):
            idx_a = known_pos_indices[k]
            idx_b = known_pos_indices[k + 1]
            if idx_b - idx_a <= 1:
                continue
            t_a = raw_records[idx_a]["time_sec"]
            t_b = raw_records[idx_b]["time_sec"]
            lat_a = raw_records[idx_a]["lat"]
            lon_a = raw_records[idx_a]["lon"]
            lat_b = raw_records[idx_b]["lat"]
            lon_b = raw_records[idx_b]["lon"]
            dt_ab = t_b - t_a
            for j in range(idx_a + 1, idx_b):
                if dt_ab >= 0.001:
                    alpha = max(0.0, min(1.0, (raw_records[j]["time_sec"] - t_a) / dt_ab))
                else:
                    alpha = 0.0
                raw_records[j]["lat"] = lat_a + alpha * (lat_b - lat_a)
                raw_records[j]["lon"] = lon_a + alpha * (lon_b - lon_a)

        # Linearly interpolate missing AltitudeMeters across gaps
        known_ele_indices = [i for i, r in enumerate(raw_records) if r["ele"] is not None]
        if not known_ele_indices:
            for r in raw_records:
                r["ele"] = 0.0
        else:
            first_ele_idx = known_ele_indices[0]
            for i in range(0, first_ele_idx):
                raw_records[i]["ele"] = raw_records[first_ele_idx]["ele"]
            last_ele_idx = known_ele_indices[-1]
            for i in range(last_ele_idx + 1, len(raw_records)):
                raw_records[i]["ele"] = raw_records[last_ele_idx]["ele"]
            for k in range(len(known_ele_indices) - 1):
                idx_a = known_ele_indices[k]
                idx_b = known_ele_indices[k + 1]
                if idx_b - idx_a <= 1:
                    continue
                t_a = raw_records[idx_a]["time_sec"]
                t_b = raw_records[idx_b]["time_sec"]
                ele_a = raw_records[idx_a]["ele"]
                ele_b = raw_records[idx_b]["ele"]
                dt_ab = t_b - t_a
                for j in range(idx_a + 1, idx_b):
                    if dt_ab >= 0.001:
                        alpha = max(0.0, min(1.0, (raw_records[j]["time_sec"] - t_a) / dt_ab))
                    else:
                        alpha = 0.0
                    raw_records[j]["ele"] = ele_a + alpha * (ele_b - ele_a)

        points: List[TcxPoint] = [
            TcxPoint(
                time_iso=r["time_iso"],
                time_sec=r["time_sec"],
                lat=float(r["lat"]),
                lon=float(r["lon"]),
                ele=float(r["ele"]),
                dist=float(r["dist"]),
                hr=r["hr"],
                cadence=r["cadence"],
                watts=r["watts"],
                speed_mps=float(r["speed_mps"]),
                bearing=0.0,
            )
            for r in raw_records
        ]

        # Compute cumulative distance, bearings, and fallback speed if missing (REQ-TOOL-006.1)
        cum_dist = 0.0
        for i in range(len(points)):
            step_d = 0.0
            if i > 0:
                step_d = haversine_distance(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
                cum_dist += step_d
                # Calculate forward bearing
                if step_d > 0.05:
                    points[i].bearing = calculate_bearing(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
                else:
                    points[i].bearing = points[i - 1].bearing
            else:
                if len(points) > 1:
                    points[0].bearing = calculate_bearing(points[0].lat, points[0].lon, points[1].lat, points[1].lon)

            if i > 0 and (not raw_records[i]["has_dist"] or points[i].dist <= points[i - 1].dist):
                points[i].dist = points[i - 1].dist + step_d if points[i - 1].dist > 0.0 else cum_dist

            if i > 0 and (not raw_records[i]["has_speed"] or points[i].speed_mps <= 0.0):
                dt = points[i].time_sec - points[i - 1].time_sec
                delta_d = max(0.0, points[i].dist - points[i - 1].dist)
                if delta_d == 0.0 and step_d > 0.0:
                    delta_d = step_d
                if dt >= 0.001:
                    raw_speed = delta_d / dt
                    points[i].speed_mps = raw_speed if math.isfinite(raw_speed) else 0.0
                else:
                    points[i].speed_mps = 0.0

        if len(points) > 1 and (not raw_records[0]["has_speed"] or points[0].speed_mps <= 0.0):
            for p in points[1:]:
                if p.speed_mps > 0.0 and math.isfinite(p.speed_mps):
                    points[0].speed_mps = p.speed_mps
                    break

        return points


# ==============================================================================
# 3. BLE GATT Payloads & Broadcaster
# ==============================================================================

def build_power_payload(watts: int, cadence: int, cumulative_revs: int = 0, event_time_1024: int = 0) -> List[int]:
    """Generates 8-byte BLE Cycling Power Measurement payload (UUID 0x2A63)."""
    flags = 0x0020  # Bit 5: Crank Revolution Data Present
    flags_bytes = list(flags.to_bytes(2, byteorder='little'))
    power_clamped = max(-32768, min(32767, int(watts)))
    power_bytes = list(power_clamped.to_bytes(2, byteorder='little', signed=True))
    crank_rev_bytes = list((cumulative_revs % 65536).to_bytes(2, byteorder='little'))
    crank_time_bytes = list((event_time_1024 % 65536).to_bytes(2, byteorder='little'))
    return flags_bytes + power_bytes + crank_rev_bytes + crank_time_bytes

def compute_auto_hrv_params(bpm: float) -> Tuple[float, float]:
    """
    Computes intensity-coupled DFA alpha-1 and rMSSD (ms) based on replayed TCX HR (REQ-SIM-003.1).
    - Alpha-1 curve:
        bpm <= 120: alpha-1 = 1.05
        120 < bpm <= 145: linearly interpolated from 1.05 to 0.75 (aerobic HRVT1 threshold at 145)
        145 < bpm <= 165: linearly interpolated from 0.75 to 0.50 (anaerobic HRVT2 threshold at 165)
        bpm > 165: alpha-1 = 0.50
    - rMSSD curve:
        bpm <= 120: rmssd = 60.0 ms
        120 < bpm < 170: linearly interpolated from 60.0 ms down to 10.0 ms
        bpm >= 170: rmssd = 10.0 ms
    Returns (target_alpha1, target_rmssd_ms).
    """
    bpm_val = float(bpm)
    if bpm_val <= 120.0:
        a1 = 1.05
    elif bpm_val <= 145.0:
        frac = (bpm_val - 120.0) / 25.0
        a1 = 1.05 - frac * 0.30
    elif bpm_val <= 165.0:
        frac = (bpm_val - 145.0) / 20.0
        a1 = 0.75 - frac * 0.25
    else:
        a1 = 0.50

    if bpm_val <= 120.0:
        rmssd = 60.0
    elif bpm_val >= 170.0:
        rmssd = 10.0
    else:
        frac = (bpm_val - 120.0) / 50.0
        rmssd = 60.0 - frac * 50.0

    return round(a1, 3), round(rmssd, 1)


def build_hr_payload(bpm: int, rr_raw_list: Optional[List[int]] = None, enable_rr: bool = True) -> List[int]:
    """
    Constructs BLE 0x2A37 Heart Rate Measurement payload bytes (REQ-SIM-003.1).
    When enable_rr is True and rr_raw_list is non-empty, sets Bit 4 (0x10) and appends
    little-endian uint16 values (1/1024s units). When enable_rr is False or list is empty,
    emits flags=0x00 and 8-bit BPM only.
    """
    bpm_clamped = max(0, min(255, int(bpm)))
    if not enable_rr or not rr_raw_list:
        return [0x00, bpm_clamped]

    payload = [0x10, bpm_clamped]
    for raw in rr_raw_list:
        raw_clamped = max(0, min(65535, int(raw)))
        payload.append(raw_clamped & 0xFF)
        payload.append((raw_clamped >> 8) & 0xFF)
    return payload

def build_battery_payload(level: int) -> List[int]:
    """Generates 1-byte BLE Battery Level payload (UUID 0x2A19), clamped to 0-100."""
    return [max(0, min(100, int(level)))]


# ==============================================================================
# 3. Rule 30 Host Pre-Flight Self-Diagnostics
# ==============================================================================

BLUEZ_SERVICE_NAME = 'org.bluez'
DBUS_OM_IFACE = 'org.freedesktop.DBus.ObjectManager'
DBUS_PROP_IFACE = 'org.freedesktop.DBus.Properties'
GATT_MANAGER_IFACE = 'org.bluez.GattManager1'
GATT_SERVICE_IFACE = 'org.bluez.GattService1'
GATT_CHRC_IFACE = 'org.bluez.GattCharacteristic1'
GATT_DESC_IFACE = 'org.bluez.GattDescriptor1'
LE_ADVERTISING_MANAGER_IFACE = 'org.bluez.LEAdvertisingManager1'
LE_ADVERTISEMENT_IFACE = 'org.bluez.LEAdvertisement1'

CYCLING_POWER_SERVICE_UUID = '00001818-0000-1000-8000-00805f9b34fb'
CYCLING_POWER_MEASUREMENT_UUID = '00002a63-0000-1000-8000-00805f9b34fb'
CYCLING_POWER_FEATURE_UUID = '00002a65-0000-1000-8000-00805f9b34fb'
SENSOR_LOCATION_UUID = '00002a5d-0000-1000-8000-00805f9b34fb'

HEART_RATE_SERVICE_UUID = '0000180d-0000-1000-8000-00805f9b34fb'
HEART_RATE_MEASUREMENT_UUID = '00002a37-0000-1000-8000-00805f9b34fb'
BODY_SENSOR_LOCATION_UUID = '00002a38-0000-1000-8000-00805f9b34fb'

BATTERY_SERVICE_UUID = '0000180f-0000-1000-8000-00805f9b34fb'
BATTERY_LEVEL_CHARACTERISTIC_UUID = '00002a19-0000-1000-8000-00805f9b34fb'

DEVICE_INFO_SERVICE_UUID = '0000180a-0000-1000-8000-00805f9b34fb'
MODEL_NUMBER_UUID = MODEL_NUMBER_CHARACTERISTIC_UUID
MANUFACTURER_NAME_UUID = '00002a29-0000-1000-8000-00805f9b34fb'

# Garmin Varia Primary Radar Service & Characteristics (REQ-SIM-003.3)
RADAR_SERVICE_UUID = '6a4e3200-667b-11e3-949a-0800200c9a66'
RADAR_LIGHT_CONTROL_UUID = '6a4e3202-667b-11e3-949a-0800200c9a66'
RADAR_V1_CHARACTERISTIC_UUID = '6a4e3203-667b-11e3-949a-0800200c9a66'
RADAR_V2_CHARACTERISTIC_UUID = '6a4e3204-667b-11e3-949a-0800200c9a66'

# Radar hardware profiles and tail-light display helpers (ATT-9795 / REQ-SIM-003.3)
RADAR_PROFILE_ORDER = ("rtl515", "rtl516", "rearvue820", "rvr315")

RADAR_PROFILES = {
    "rtl515": {
        "model_number": "RTL515",
        "display_name": "RTL515",
        "is_stvzo": False,
        "has_light_control": True,
        "has_rearvue_control": False,
        "supports_v2": False,
        "allowed_light_modes": (0x00, 0x05, 0x01, 0x06, 0x07),
        "allowed_traffic_presets": ("c", "f", "l", "0"),
    },
    "rtl516": {
        "model_number": "RTL516",
        "display_name": "RTL516 (StVZO)",
        "is_stvzo": True,
        "has_light_control": True,
        "has_rearvue_control": False,
        "supports_v2": False,
        "allowed_light_modes": (0x00, 0x01),
        "allowed_traffic_presets": ("c", "f", "l", "0"),
    },
    "rearvue820": {
        "model_number": "RearVue 820",
        "display_name": "RearVue 820",
        "is_stvzo": False,
        "has_light_control": True,
        "has_rearvue_control": True,
        "supports_v2": True,
        "allowed_light_modes": (0x00, 0x05, 0x01, 0x06, 0x07),
        "allowed_traffic_presets": ("c", "f", "t", "p", "l", "0"),
    },
    "rvr315": {
        "model_number": "RVR315",
        "display_name": "RVR315 (Radar-Only)",
        "is_stvzo": False,
        "has_light_control": False,
        "has_rearvue_control": False,
        "supports_v2": False,
        "allowed_light_modes": (),
        "allowed_traffic_presets": ("c", "f", "l", "0"),
    },
}

LIGHT_MODE_DISPLAY_COLORS = {
    0x00: "#90A4AE",  # OFF: dim grey
    0x05: "#EF5350",  # PELOTON: soft red
    0x01: "#E53935",  # SOLID: high-visibility glowing red
    0x06: "#FF8F00",  # NIGHT_FLASH: animated deep amber pulse/blink
    0x07: "#FFB300",  # DAY_FLASH: animated bright amber rapid blink
}

LIGHT_MODE_FLASH_MODES = {0x06, 0x07}


def normalize_radar_profile(profile: Optional[str]) -> str:
    """Normalizes a CLI or UI radar profile identifier to a canonical RADAR_PROFILES key."""
    if profile is None:
        return "rtl515"
    cleaned = str(profile).strip().lower().replace(" ", "").replace("-", "").replace("_", "")
    aliases = {
        "rtl515": "rtl515",
        "rtl516": "rtl516",
        "rearvue820": "rearvue820",
        "rvr315": "rvr315",
    }
    if cleaned not in aliases:
        raise ValueError(f"Unsupported radar profile '{profile}'. Expected one of: {', '.join(RADAR_PROFILE_ORDER)}")
    return aliases[cleaned]


def format_light_mode_display(mode_byte: int) -> str:
    """Formats a RadarLightMode byte as a human-readable label (e.g. 'DAY FLASH')."""
    if RadarLightMode:
        raw_name = RadarLightMode.name_of(int(mode_byte))
    else:
        raw_name = {
            0x00: "OFF",
            0x01: "SOLID",
            0x05: "PELOTON",
            0x06: "NIGHT_FLASH",
            0x07: "DAY_FLASH",
        }.get(int(mode_byte), f"UNKNOWN(0x{int(mode_byte):02X})")
    return raw_name.replace("_", " ")


def format_light_mode_with_hex(mode_byte: int) -> str:
    """Formats a RadarLightMode byte with its hex code (e.g. 'DAY FLASH (0x07)')."""
    return f"{format_light_mode_display(mode_byte)} (0x{int(mode_byte):02X})"


def format_light_event_line(timestamp_str: str, source: str, mode_byte: int, was_clamped: bool = False) -> str:
    """Formats a timestamped light-mode transition event line for GUI log and headless stdout."""
    clamp_tag = " [StVZO clamped]" if was_clamped else ""
    return f"[{timestamp_str}] {source} -> {format_light_mode_with_hex(mode_byte)}{clamp_tag}"


@dataclass
class PreFlightReport:
    bt_ok: bool
    bt_message: str
    bt_advice: List[str]
    adb_ok: bool
    adb_message: str
    adb_advice: List[str]
    device_serial: Optional[str] = None


class HostPreFlightDiagnostics:
    """Pre-flight self-diagnostics for host Bluetooth and ADB test devices (Rule 30)."""

    @staticmethod
    def check_bluetooth(bus=None) -> Tuple[bool, str, List[str]]:
        if not HAS_DBUS:
            return False, "Python dbus/GLib libraries missing", ["Install dependencies: sudo apt install python3-dbus python3-gi"]
        try:
            if bus is None:
                dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
                bus = dbus.SystemBus()
            remote_om = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, '/'), DBUS_OM_IFACE)
            objects = remote_om.GetManagedObjects()

            found_adapter = None
            for o, props in objects.items():
                if GATT_MANAGER_IFACE in props and LE_ADVERTISING_MANAGER_IFACE in props:
                    found_adapter = o
                    adapter_props = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, o), DBUS_PROP_IFACE)
                    powered = bool(adapter_props.Get('org.bluez.Adapter1', 'Powered'))
                    if not powered:
                        return False, f"Bluetooth adapter {o} is powered OFF", [
                            f"Power on adapter: sudo bluetoothctl power on",
                            f"Or check rfkill: sudo rfkill unblock bluetooth"
                        ]
                    return True, f"BlueZ ready on {o} (GATT + LE Advertising)", []

            return False, "No Bluetooth adapter with LE Advertising support found", [
                "Verify Bluetooth service: sudo systemctl status bluetooth",
                "Ensure Bluetooth controller supports LE Peripheral Mode"
            ]
        except Exception as e:
            return False, f"BlueZ D-Bus query failed: {e}", [
                "Start Bluetooth daemon: sudo systemctl start bluetooth",
                "Check user permissions or D-Bus policy"
            ]

    @staticmethod
    def check_adb(device_serial: Optional[str] = None, agent_mode: Optional[bool] = None) -> Tuple[bool, str, List[str], Optional[str]]:
        try:
            try:
                from agent_emulator import resolve_target_device
            except ImportError:
                from device_testing.agent_emulator import resolve_target_device
            target = resolve_target_device(device_serial=device_serial, agent_mode=agent_mode)

            # Verify mock location appops permission
            appops_res = subprocess.run(
                ["adb", "-s", target, "shell", "cmd", "appops", "get", "2000", "android:mock_location"],
                capture_output=True, text=True
            )
            out = appops_res.stdout.strip()
            if "allow" not in out:
                return False, f"Device {target} mock location NOT allowed for shell", [
                    f"Grant mock location permission: adb -s {target} shell appops set 2000 android:mock_location allow",
                    "Or set mock location app in Developer Options"
                ], target

            return True, f"ADB device {target} ready (mock location allowed)", [], target
        except FileNotFoundError:
            return False, "ADB binary not found in PATH", ["Install Android platform-tools: sudo apt install adb"], None
        except Exception as e:
            return False, f"ADB target resolution error: {e}", ["Verify ADB connection: adb devices -l"], None

    @classmethod
    def run_all(cls, bus=None, target_device: Optional[str] = None, agent_mode: Optional[bool] = None) -> PreFlightReport:
        bt_ok, bt_msg, bt_adv = cls.check_bluetooth(bus)
        adb_ok, adb_msg, adb_adv, dev = cls.check_adb(target_device, agent_mode=agent_mode)
        return PreFlightReport(
            bt_ok=bt_ok, bt_message=bt_msg, bt_advice=bt_adv,
            adb_ok=adb_ok, adb_message=adb_msg, adb_advice=adb_adv,
            device_serial=dev
        )


# ==============================================================================
# 4. BlueZ D-Bus GATT Application, Services & Advertisements
# ==============================================================================

if HAS_DBUS:
    class DBusInvalidArgsException(dbus.exceptions.DBusException):
        _dbus_error_name = 'org.bluez.Error.InvalidArguments'

    class DBusNotSupportedException(dbus.exceptions.DBusException):
        _dbus_error_name = 'org.bluez.Error.NotSupported'

    class DBusAdvertisement(dbus.service.Object):
        PATH_BASE = '/org/bluez/att/replay/adv'

        def __init__(self, bus, index, advertising_type, service_uuids, local_name):
            self.path = self.PATH_BASE + str(index)
            self.bus = bus
            self.ad_type = advertising_type
            self.service_uuids = service_uuids
            self.local_name = local_name
            dbus.service.Object.__init__(self, bus, self.path)

        def get_properties(self):
            props = {'Type': self.ad_type}
            if self.service_uuids:
                props['ServiceUUIDs'] = dbus.Array(self.service_uuids, signature='s')
            if self.local_name:
                props['LocalName'] = dbus.String(self.local_name)
            return {LE_ADVERTISEMENT_IFACE: props}

        def get_path(self):
            return dbus.ObjectPath(self.path)

        @dbus.service.method(DBUS_PROP_IFACE, in_signature='s', out_signature='a{sv}')
        def GetAll(self, interface):
            if interface != LE_ADVERTISEMENT_IFACE:
                raise DBusInvalidArgsException()
            return self.get_properties()[LE_ADVERTISEMENT_IFACE]

        @dbus.service.method(LE_ADVERTISEMENT_IFACE, in_signature='', out_signature='')
        def Release(self):
            pass

    class DBusApplication(dbus.service.Object):
        def __init__(self, bus):
            self.path = '/org/bluez/att/replay'
            self.services = []
            dbus.service.Object.__init__(self, bus, self.path)

        def get_path(self):
            return dbus.ObjectPath(self.path)

        def add_service(self, service):
            self.services.append(service)

        @dbus.service.method(DBUS_OM_IFACE, out_signature='a{oa{sa{sv}}}')
        def GetManagedObjects(self):
            response = {}
            for service in self.services:
                response[service.get_path()] = service.get_properties()
                for chrc in service.get_characteristics():
                    response[chrc.get_path()] = chrc.get_properties()
                    for desc in chrc.get_descriptors():
                        response[desc.get_path()] = desc.get_properties()
            return response

    class DBusService(dbus.service.Object):
        PATH_BASE = '/org/bluez/att/replay/service'

        def __init__(self, bus, index, uuid, primary):
            self.path = self.PATH_BASE + str(index)
            self.bus = bus
            self.uuid = uuid
            self.primary = primary
            self.characteristics = []
            self._locations = []
            if bus is not None:
                dbus.service.Object.__init__(self, bus, self.path)

        def get_properties(self):
            return {
                GATT_SERVICE_IFACE: {
                    'UUID': self.uuid,
                    'Primary': self.primary,
                    'Characteristics': dbus.Array(
                        [chrc.get_path() for chrc in self.characteristics],
                        signature='o'
                    )
                }
            }

        def get_path(self):
            return dbus.ObjectPath(self.path)

        def add_characteristic(self, characteristic):
            self.characteristics.append(characteristic)

        def get_characteristics(self):
            return self.characteristics

        @dbus.service.method(DBUS_PROP_IFACE, in_signature='s', out_signature='a{sv}')
        def GetAll(self, interface):
            if interface != GATT_SERVICE_IFACE:
                raise DBusInvalidArgsException()
            return self.get_properties()[GATT_SERVICE_IFACE]

    class DBusCharacteristic(dbus.service.Object):
        def __init__(self, bus, index, uuid, flags, service):
            self.path = service.path + '/char' + str(index) if service is not None else f'/org/bluez/att/replay/mock/char{index}'
            self.bus = bus
            self.uuid = uuid
            self.service = service
            self.flags = flags
            self.descriptors = []
            self._locations = []
            self.last_notified_value = None
            if bus is not None:
                dbus.service.Object.__init__(self, bus, self.path)

        def get_properties(self):
            return {
                GATT_CHRC_IFACE: {
                    'Service': self.service.get_path(),
                    'UUID': self.uuid,
                    'Flags': self.flags,
                    'Descriptors': dbus.Array(
                        [desc.get_path() for desc in self.descriptors],
                        signature='o'
                    )
                }
            }

        def get_path(self):
            return dbus.ObjectPath(self.path)

        def add_descriptor(self, descriptor):
            self.descriptors.append(descriptor)

        def get_descriptors(self):
            return self.descriptors

        @dbus.service.method(DBUS_PROP_IFACE, in_signature='s', out_signature='a{sv}')
        def GetAll(self, interface):
            if interface != GATT_CHRC_IFACE:
                raise DBusInvalidArgsException()
            return self.get_properties()[GATT_CHRC_IFACE]

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            raise DBusNotSupportedException()

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='aya{sv}')
        def WriteValue(self, value, options):
            raise DBusNotSupportedException()

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            raise DBusNotSupportedException()

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            raise DBusNotSupportedException()

        @dbus.service.signal(DBUS_PROP_IFACE, signature='sa{sv}as')
        def PropertiesChanged(self, interface, changed, invalidated):
            if changed and 'Value' in changed:
                self.last_notified_value = [int(b) for b in changed['Value']]

    class CyclingPowerMeasurementCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service):
            super().__init__(bus, index, CYCLING_POWER_MEASUREMENT_UUID, ['notify'], service)
            self.notifying = False
            self.power = 0
            self.cadence = 0
            self.cumulative_revs = 0
            self.event_time_1024 = 0

        def update_values(self, power: int, cadence: int, revs: int, time_1024: int):
            self.power = power
            self.cadence = cadence
            self.cumulative_revs = revs
            self.event_time_1024 = time_1024
            if self.notifying:
                payload = build_power_payload(self.power, self.cadence, self.cumulative_revs, self.event_time_1024)
                val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True
            payload = build_power_payload(self.power, self.cadence, self.cumulative_revs, self.event_time_1024)
            val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    class CyclingPowerFeatureCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service):
            super().__init__(bus, index, CYCLING_POWER_FEATURE_UUID, ['read'], service)
            self.value = [0x08, 0x00, 0x00, 0x00]  # Bit 3: Crank revs supported

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')

    class SensorLocationCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service):
            super().__init__(bus, index, SENSOR_LOCATION_UUID, ['read'], service)
            self.value = [13]  # Pedals

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')

    class HeartRateMeasurementCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service, enable_rr: bool = True, hrv_regime: str = 'auto', synthesizer=None):
            super().__init__(bus, index, HEART_RATE_MEASUREMENT_UUID, ['notify'], service)
            self.notifying = False
            self.bpm = 0
            self.enable_rr = bool(enable_rr)
            self.hrv_mode = hrv_regime if hrv_regime in ('auto', 'aerobic', 'threshold', 'anaerobic') else 'auto'
            self.synthesizer = synthesizer if synthesizer is not None else (RrSynthesizer(bpm=135, rmssd=35.0, regime='aerobic') if RrSynthesizer else None)
            self.current_a1 = 1.05
            self.current_rmssd = 35.0

        def set_hrv_mode(self, mode: str):
            if mode in ('auto', 'aerobic', 'threshold', 'anaerobic'):
                self.hrv_mode = mode
                if self.synthesizer and mode != 'auto' and hasattr(RrSynthesizer, 'REGIMES') and mode in RrSynthesizer.REGIMES:
                    self.synthesizer.set_regime(mode)
                    self.current_a1 = RrSynthesizer.REGIMES[mode]['target_a1']
                    self.current_rmssd = self.synthesizer.rmssd

        def inject_artifact(self, kind: str):
            if self.synthesizer:
                self.synthesizer.inject_artifact(kind)

        def update_values(self, bpm: int):
            self.bpm = bpm
            rr_raw = []
            if self.enable_rr and self.synthesizer:
                self.synthesizer.set_bpm(self.bpm)
                if self.hrv_mode == 'auto':
                    a1, rmssd = compute_auto_hrv_params(self.bpm)
                    self.current_a1 = a1
                    self.current_rmssd = rmssd
                    self.synthesizer.set_rmssd(rmssd)
                    phi = max(-0.5, min(0.9, (a1 - 0.5) * 1.5 - 0.2))
                    self.synthesizer.phi = phi
                elif hasattr(RrSynthesizer, 'REGIMES') and self.hrv_mode in RrSynthesizer.REGIMES:
                    self.current_a1 = RrSynthesizer.REGIMES[self.hrv_mode]['target_a1']
                    self.current_rmssd = self.synthesizer.rmssd

                if self.synthesizer.gap_ticks_remaining > 0:
                    self.synthesizer.tick_1hz(1000.0)
                    return
                rr_raw = self.synthesizer.tick_1hz(1000.0)

            if self.notifying:
                payload = build_hr_payload(self.bpm, rr_raw, enable_rr=self.enable_rr)
                val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True
            rr_raw = []
            if self.enable_rr and self.synthesizer:
                rr_raw = self.synthesizer.tick_1hz(1000.0)
            payload = build_hr_payload(self.bpm, rr_raw, enable_rr=self.enable_rr)
            val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    def _invoke_light_callback(callback, mode_byte: int, source: str, was_clamped: bool):
        if not callback:
            return
        try:
            callback(int(mode_byte), str(source), bool(was_clamped))
        except TypeError:
            callback(int(mode_byte))

    class RadarLightControlCharacteristic(DBusCharacteristic):
        # UUID 6a4e3202: Bidirectional Tail Light Control (REQ-SIM-003.3)
        def __init__(self, bus, index, service, kinematics_engine: Optional[Any] = None,
                     on_mode_changed: Optional[Callable[..., None]] = None):
            super().__init__(bus, index, RADAR_LIGHT_CONTROL_UUID,
                             ['read', 'write', 'write-without-response', 'notify'], service)
            self.engine = kinematics_engine
            self.on_mode_changed = on_mode_changed
            self.notifying = False
            self.peer_notify_char = None

        def set_peer_notify_char(self, char):
            self.peer_notify_char = char

        def notify_light_mode(self, mode_byte: int):
            if self.notifying:
                val = dbus.Array([dbus.Byte(int(mode_byte))], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            mode = self.engine.light_mode if self.engine else 0x01
            return dbus.Array([dbus.Byte(mode)], signature='y')

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='aya{sv}')
        def WriteValue(self, value, options):
            if not value or len(value) < 1:
                raise DBusInvalidArgsException("Empty light control write payload")
            requested_mode = int(value[0])
            if self.engine:
                success = self.engine.set_light_mode(requested_mode)
                if not success:
                    raise DBusInvalidArgsException(f"Invalid light mode byte: 0x{requested_mode:02X}")
                actual_mode = self.engine.light_mode
                was_clamped = bool(self.engine.is_stvzo and requested_mode != actual_mode)
                self.notify_light_mode(actual_mode)
                if self.peer_notify_char:
                    self.peer_notify_char.notify_light_mode(actual_mode)
                _invoke_light_callback(self.on_mode_changed, actual_mode, "Phone", was_clamped)

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    class RadarControlWriteCharacteristic(DBusCharacteristic):
        # UUID 6a4e2f11: Garmin RearVue 820 Tail Light Command Characteristic (REQ-SIM-003.3)
        def __init__(self, bus, index, service, kinematics_engine: Optional[Any] = None,
                     notify_char=None, legacy_char=None,
                     on_mode_changed: Optional[Callable[..., None]] = None):
            super().__init__(bus, index, RADAR_CONTROL_WRITE_UUID, ['write', 'indicate'], service)
            self.engine = kinematics_engine
            self.notify_char = notify_char
            self.legacy_char = legacy_char
            self.on_mode_changed = on_mode_changed
            self.notifying = False

        def set_peers(self, notify_char, legacy_char):
            self.notify_char = notify_char
            self.legacy_char = legacy_char

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='aya{sv}')
        def WriteValue(self, value, options):
            if not self.notifying:
                raise DBusInvalidArgsException("6a4e2f11 control indications (CCCD 0x2902) must be enabled before writing")
            if not value:
                raise DBusInvalidArgsException("Empty RearVue control payload")
            b0 = int(value[0])
            if b0 == 0x07:
                if len(value) < 3 or int(value[1]) != 0x01:
                    raise DBusInvalidArgsException(f"Invalid RearVue 0x07 payload: len={len(value)}")
                legacy_mode = REARVUE_PERSISTENT_TO_LEGACY_MAP.get(int(value[2]))
                if legacy_mode is None:
                    raise DBusInvalidArgsException(f"Unknown RearVue 0x07 mode code: 0x{int(value[2]):02X}")
                if not self.engine or not self.engine.set_light_mode(legacy_mode):
                    raise DBusInvalidArgsException(f"Engine rejected light mode: 0x{legacy_mode:02X}")
                actual_mode = self.engine.light_mode
                was_clamped = bool(self.engine.is_stvzo and legacy_mode != actual_mode)
                val = dbus.Array([dbus.Byte(b) for b in (0x20, 0x07, 0x01)], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])
                if self.notify_char:
                    self.notify_char.notify_light_mode(actual_mode)
                if self.legacy_char:
                    self.legacy_char.notify_light_mode(actual_mode)
                _invoke_light_callback(self.on_mode_changed, actual_mode, "Phone", was_clamped)
                return
            if len(value) < 4:
                raise DBusInvalidArgsException(f"Payload too short for RearVue control: len={len(value)}")
            b1, b2, b3 = int(value[1]), int(value[2]), int(value[3])
            if b0 != 0x06 or b1 != 0x09 or b2 != 0x01:
                raise DBusInvalidArgsException(f"Invalid RearVue control header: {b0:02X} {b1:02X} {b2:02X}")
            legacy_mode = REARVUE_TO_LEGACY_MAP.get(b3)
            if legacy_mode is None:
                raise DBusInvalidArgsException(f"Unknown RearVue light mode byte: 0x{b3:02X}")
            if not self.engine:
                raise DBusInvalidArgsException("Radar engine unavailable")
            if not self.engine.set_light_mode(legacy_mode):
                raise DBusInvalidArgsException(f"Engine rejected light mode: 0x{legacy_mode:02X}")
            actual_mode = self.engine.light_mode
            was_clamped = bool(self.engine.is_stvzo and legacy_mode != actual_mode)
            rearvue_mode = LEGACY_TO_REARVUE_MAP.get(actual_mode, REARVUE_MODE_OFF)
            slot = LEGACY_TO_REARVUE_SLOT_MAP.get(actual_mode, 0x04)
            indication_payload = [0x01, slot, 0xFF, rearvue_mode]
            val = dbus.Array([dbus.Byte(b) for b in indication_payload], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])
            if self.notify_char:
                self.notify_char.notify_light_mode(actual_mode)
            if self.legacy_char:
                self.legacy_char.notify_light_mode(actual_mode)
            _invoke_light_callback(self.on_mode_changed, actual_mode, "Phone", was_clamped)

    class RadarControlNotifyCharacteristic(DBusCharacteristic):
        # UUID 6a4e2f14: Garmin RearVue 820 Tail Light State Notification Characteristic (REQ-SIM-003.3)
        def __init__(self, bus, index, service, kinematics_engine: Optional[Any] = None):
            super().__init__(bus, index, RADAR_CONTROL_NOTIFY_UUID, ['notify'], service)
            self.engine = kinematics_engine
            self.notifying = False

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

        def notify_light_mode(self, legacy_mode: int):
            if self.notifying:
                rearvue_mode = LEGACY_TO_REARVUE_MAP.get(int(legacy_mode), REARVUE_MODE_OFF)
                slot = LEGACY_TO_REARVUE_SLOT_MAP.get(int(legacy_mode), 0x04)
                payload = [0x01, slot, 0xFF, rearvue_mode]
                val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

    class RadarControlService(DBusService):
        # Garmin RearVue 820 Control Service (UUID 6a4e2f00-667b-11e3-949a-0800200c9a66)
        def __init__(self, bus, index, kinematics_engine: Optional[Any] = None,
                     on_mode_changed: Optional[Callable[..., None]] = None):
            super().__init__(bus, index, RADAR_CONTROL_SERVICE_UUID, True)
            self.engine = kinematics_engine
            self.notify_char = RadarControlNotifyCharacteristic(bus, 0, self, kinematics_engine)
            self.write_char = RadarControlWriteCharacteristic(
                bus, 1, self, kinematics_engine,
                notify_char=self.notify_char,
                on_mode_changed=on_mode_changed
            )
            self.add_characteristic(self.notify_char)
            self.add_characteristic(self.write_char)

    class RadarV2Characteristic(DBusCharacteristic):
        # UUID 6a4e3204: High-Resolution 2D Target Stream (REQ-SIM-003.3)
        def __init__(self, bus, index, service):
            super().__init__(bus, index, RADAR_V2_CHARACTERISTIC_UUID, ['notify'], service)
            self.notifying = False

        def send_threats(self, targets):
            if not self.notifying or not RadarPayloadBuilder:
                return
            payload = RadarPayloadBuilder.build_v2_payload(targets)
            val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    class RadarV1Characteristic(DBusCharacteristic):
        # UUID 6a4e3203: Legacy V1 Threat Stream (REQ-SIM-003.3)
        def __init__(self, bus, index, service):
            super().__init__(bus, index, RADAR_V1_CHARACTERISTIC_UUID, ['notify'], service)
            self.notifying = False

        def send_threats(self, targets):
            if not self.notifying or not RadarPayloadBuilder:
                return
            payload = RadarPayloadBuilder.build_v1_payload(targets)
            val = dbus.Array([dbus.Byte(b) for b in payload], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    class RadarService(DBusService):
        # Primary Radar Service (UUID 6a4e3200-667b-11e3-949a-0800200c9a66)
        def __init__(self, bus, index, kinematics_engine: Optional[Any] = None,
                     on_mode_changed: Optional[Callable[..., None]] = None,
                     include_light_control: bool = True,
                     include_v2: bool = True):
            super().__init__(bus, index, RADAR_SERVICE_UUID, True)
            self.engine = kinematics_engine
            self.v2_char = None
            char_index = 0
            if include_v2:
                self.v2_char = RadarV2Characteristic(bus, char_index, self)
                self.add_characteristic(self.v2_char)
                char_index += 1
            self.v1_char = RadarV1Characteristic(bus, char_index, self)
            self.add_characteristic(self.v1_char)
            char_index += 1
            self.light_char = None
            if include_light_control:
                self.light_char = RadarLightControlCharacteristic(bus, char_index, self, kinematics_engine, on_mode_changed)
                self.add_characteristic(self.light_char)

    class BodySensorLocationCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service):
            super().__init__(bus, index, BODY_SENSOR_LOCATION_UUID, ['read'], service)
            self.value = [0x01]  # Chest

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')

    class ManufacturerNameCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service):
            super().__init__(bus, index, MANUFACTURER_NAME_UUID, ['read'], service)
            self.value = [ord(c) for c in "ATT-Replay"]

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')

    class ModelNumberCharacteristic(DBusCharacteristic):
        # UUID 0x2A24: Model Number String (REQ-SIM-003.3)
        def __init__(self, bus, index, service, model_number: str = "RTL515"):
            super().__init__(bus, index, MODEL_NUMBER_UUID, ['read'], service)
            self.model_number = str(model_number)

        def set_model_number(self, model_number: str):
            self.model_number = str(model_number)

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(b) for b in self.model_number.encode('utf-8')], signature='y')

    class BatteryLevelCharacteristic(DBusCharacteristic):
        def __init__(self, bus, index, service, initial_battery: int = 100):
            super().__init__(bus, index, BATTERY_LEVEL_CHARACTERISTIC_UUID, ['read', 'notify'], service)
            self.notifying = False
            self.battery_level = max(0, min(100, int(initial_battery)))

        def update_level(self, level: int):
            self.battery_level = max(0, min(100, int(level)))
            if self.notifying:
                val = dbus.Array([dbus.Byte(self.battery_level)], signature='y')
                self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
        def ReadValue(self, options):
            return dbus.Array([dbus.Byte(self.battery_level)], signature='y')

        @dbus.service.method(GATT_CHRC_IFACE)
        def StartNotify(self):
            self.notifying = True
            val = dbus.Array([dbus.Byte(self.battery_level)], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])

        @dbus.service.method(GATT_CHRC_IFACE)
        def StopNotify(self):
            self.notifying = False

    class CyclingPowerService(DBusService):
        def __init__(self, bus, index):
            super().__init__(bus, index, CYCLING_POWER_SERVICE_UUID, True)
            self.meas_char = CyclingPowerMeasurementCharacteristic(bus, 0, self)
            self.add_characteristic(self.meas_char)
            self.add_characteristic(CyclingPowerFeatureCharacteristic(bus, 1, self))
            self.add_characteristic(SensorLocationCharacteristic(bus, 2, self))

    class HeartRateService(DBusService):
        def __init__(self, bus, index, enable_rr: bool = True, hrv_regime: str = 'auto', synthesizer=None):
            super().__init__(bus, index, HEART_RATE_SERVICE_UUID, True)
            self.meas_char = HeartRateMeasurementCharacteristic(bus, 0, self, enable_rr=enable_rr, hrv_regime=hrv_regime, synthesizer=synthesizer)
            self.add_characteristic(self.meas_char)
            self.add_characteristic(BodySensorLocationCharacteristic(bus, 1, self))

    class DeviceInfoService(DBusService):
        def __init__(self, bus, index, model_number: str = "RTL515"):
            super().__init__(bus, index, DEVICE_INFO_SERVICE_UUID, True)
            self.manufacturer_char = ManufacturerNameCharacteristic(bus, 0, self)
            self.model_char = ModelNumberCharacteristic(bus, 1, self, model_number=model_number)
            self.add_characteristic(self.manufacturer_char)
            self.add_characteristic(self.model_char)

    class BatteryService(DBusService):
        def __init__(self, bus, index, initial_battery: int = 100):
            super().__init__(bus, index, BATTERY_SERVICE_UUID, True)
            self.battery_char = BatteryLevelCharacteristic(bus, 0, self, initial_battery)
            self.add_characteristic(self.battery_char)


class BleReplayServer:
    """Manages combined BlueZ GATT Peripheral and dual/triple advertising for Cycling Power, Heart Rate & HRV, and Garmin Varia Radar."""

    def __init__(self, enabled: bool = True, hr_battery: int = 100, power_battery: int = 100,
                 enable_rr: bool = True, enable_radar: bool = True, hrv_regime: str = 'auto',
                 radar_profile: str = 'rtl515', timestamp_provider: Optional[Callable[[], str]] = None):
        self.enabled = enabled and HAS_DBUS
        self.is_advertising = False
        self.is_hr_killed = False
        self.is_power_killed = False
        self.is_radar_killed = False
        self.enable_rr = bool(enable_rr)
        self.enable_radar = bool(enable_radar)
        self.hrv_regime = hrv_regime
        self.radar_profile = normalize_radar_profile(radar_profile)
        profile_cfg = RADAR_PROFILES[self.radar_profile]
        self.radar_model_number = profile_cfg["model_number"]
        self.hr_battery = max(0, min(100, int(hr_battery)))
        self.power_battery = max(0, min(100, int(power_battery)))
        self.current_watts = 0
        self.current_cadence = 0
        self.current_hr = 0
        self.cumulative_crank_revs = 0
        self.last_crank_event_time = 0

        self.radar_engine = RadarKinematicsEngine(
            tick_rate_hz=5.0, is_stvzo=profile_cfg["is_stvzo"]
        ) if RadarKinematicsEngine else None
        self.rr_synthesizer = RrSynthesizer(bpm=135, rmssd=35.0, regime=self.hrv_regime if self.hrv_regime != 'auto' else 'aerobic') if RrSynthesizer else None
        self.current_hrv_a1 = 1.05
        self.current_hrv_rmssd = 35.0
        self.hrv_mode = self.hrv_regime
        self.on_light_mode_changed: Optional[Callable[..., None]] = None
        self.timestamp_provider = timestamp_provider
        self.light_transition_history: List[dict] = []

        self.bus = None
        self.adapter = None
        self.app = None
        self.cp_service = None
        self.hr_service = None
        self.device_info_service = None
        self.radar_service = None
        self.radar_control_service = None
        self.cp_battery_service = None
        self.hr_battery_service = None
        self.ad_pwr = None
        self.ad_hrm = None
        self.ad_radar = None
        self.ad_manager = None
        self.service_manager = None
        self.loop = None
        self.loop_thread = None
        self._radar_running = False
        self._radar_timer_thread = None

        if HAS_DBUS:
            self._build_radar_and_info_services(bus=None)

    def _build_radar_and_info_services(self, bus):
        """Builds DeviceInfoService, RadarService, and optional RearVue RadarControlService for active profile."""
        profile_cfg = RADAR_PROFILES[self.radar_profile]
        self.radar_model_number = profile_cfg["model_number"]
        self.device_info_service = DeviceInfoService(bus, 2, model_number=self.radar_model_number)
        self.radar_service = None
        self.radar_control_service = None

        if self.enable_radar and self.radar_engine:
            self.radar_service = RadarService(
                bus, 5, self.radar_engine,
                on_mode_changed=self._handle_light_mode_changed,
                include_light_control=profile_cfg["has_light_control"],
                include_v2=profile_cfg["supports_v2"],
            )
            if profile_cfg["has_rearvue_control"]:
                self.radar_control_service = RadarControlService(
                    bus, 6, self.radar_engine,
                    on_mode_changed=self._handle_light_mode_changed
                )
                if self.radar_service.light_char:
                    self.radar_service.light_char.set_peer_notify_char(self.radar_control_service.notify_char)
                self.radar_control_service.write_char.set_peers(
                    self.radar_control_service.notify_char,
                    self.radar_service.light_char
                )

    def _detach_dbus_service(self, service):
        """Detaches a DBusService and its characteristics from the system bus before profile rebuild."""
        if not service:
            return
        for chrc in service.get_characteristics():
            try:
                chrc.remove_from_connection()
            except Exception:
                pass
        try:
            service.remove_from_connection()
        except Exception:
            pass

    def set_radar_profile(self, profile: str) -> str:
        """Switches active radar hardware profile (rtl515, rtl516, rearvue820, rvr315)."""
        normalized = normalize_radar_profile(profile)
        self.radar_profile = normalized
        profile_cfg = RADAR_PROFILES[normalized]
        self.radar_model_number = profile_cfg["model_number"]

        was_clamped = False
        if self.radar_engine:
            self.radar_engine.is_stvzo = bool(profile_cfg["is_stvzo"])
            if self.radar_engine.is_stvzo and self.radar_engine.light_mode in (0x05, 0x06, 0x07):
                self.radar_engine.set_light_mode(0x01)
                was_clamped = True

        if self.enabled and self.bus and self.app and self.service_manager:
            try:
                self.service_manager.UnregisterApplication(self.app.get_path())
            except Exception:
                pass
            for old_svc in (self.device_info_service, self.radar_service, self.radar_control_service):
                if old_svc in self.app.services:
                    self.app.services.remove(old_svc)
                self._detach_dbus_service(old_svc)
            self._build_radar_and_info_services(self.bus)
            self.app.add_service(self.device_info_service)
            if self.radar_service:
                self.app.add_service(self.radar_service)
            if self.radar_control_service:
                self.app.add_service(self.radar_control_service)
            try:
                self.service_manager.RegisterApplication(
                    self.app.get_path(), {},
                    reply_handler=lambda: None,
                    error_handler=lambda e: print(f"[!] Warning: BlueZ GATT re-register error: {e}")
                )
            except Exception as e:
                print(f"[!] Warning: Failed to re-register GATT application on profile switch: {e}")
        elif HAS_DBUS:
            self._build_radar_and_info_services(None)

        if was_clamped and self.radar_engine:
            self._push_light_notifications(self.radar_engine.light_mode)
            self._handle_light_mode_changed(self.radar_engine.light_mode, source="Sim", was_clamped=True)
        return normalized

    def _push_light_notifications(self, mode_byte: int):
        """Pushes GATT notifications to subscribed 6a4e3202 and/or 6a4e2f14 clients."""
        if self.is_radar_killed:
            return
        if self.radar_service and self.radar_service.light_char:
            self.radar_service.light_char.notify_light_mode(mode_byte)
        if self.radar_control_service and self.radar_control_service.notify_char:
            self.radar_control_service.notify_char.notify_light_mode(mode_byte)

    def set_simulator_light_mode(self, mode_byte: int) -> bool:
        """Updates tail-light mode from the simulator UI/CLI and pushes GATT notifications to the phone."""
        profile_cfg = RADAR_PROFILES[self.radar_profile]
        if not self.enable_radar or not self.radar_engine or not profile_cfg["has_light_control"]:
            return False
        requested_mode = int(mode_byte)
        if not self.radar_engine.set_light_mode(requested_mode):
            return False
        actual_mode = self.radar_engine.light_mode
        was_clamped = bool(self.radar_engine.is_stvzo and requested_mode != actual_mode)
        self._push_light_notifications(actual_mode)
        self._handle_light_mode_changed(actual_mode, source="Sim", was_clamped=was_clamped)
        return True

    def _start_radar_ticker(self):
        """Starts background 5 Hz ticker for radar kinematics progression (REQ-SIM-003.4)."""
        if self.enable_radar and self.radar_engine and not self._radar_running:
            self._radar_running = True
            def radar_worker():
                while self._radar_running:
                    time.sleep(0.2)
                    self.tick_radar(0.2)
            self._radar_timer_thread = threading.Thread(target=radar_worker, daemon=True)
            self._radar_timer_thread.start()

    def start(self):
        """Starts advertising BLE services over BlueZ D-Bus and launches 5 Hz radar ticker."""
        self._start_radar_ticker()
        if not self.enabled:
            return
        try:
            dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
            self.bus = dbus.SystemBus()

            remote_om = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, '/'), DBUS_OM_IFACE)
            objects = remote_om.GetManagedObjects()
            for o, props in objects.items():
                if GATT_MANAGER_IFACE in props and LE_ADVERTISING_MANAGER_IFACE in props:
                    self.adapter = o
                    break

            if not self.adapter:
                print("[!] Warning: No Bluetooth adapter with LE Advertising support found. BLE inactive.")
                self.is_advertising = False
                return

            # Ensure adapter powered
            adapter_props = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, self.adapter), DBUS_PROP_IFACE)
            adapter_props.Set('org.bluez.Adapter1', 'Powered', dbus.Boolean(True))

            self.service_manager = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, self.adapter), GATT_MANAGER_IFACE)
            self.ad_manager = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, self.adapter), LE_ADVERTISING_MANAGER_IFACE)

            # Create GATT application
            self.app = DBusApplication(self.bus)
            self.cp_service = CyclingPowerService(self.bus, 0)
            self.hr_service = HeartRateService(self.bus, 1, enable_rr=self.enable_rr, hrv_regime=self.hrv_regime, synthesizer=self.rr_synthesizer)
            self.app.add_service(self.cp_service)
            self.app.add_service(self.hr_service)
            self._build_radar_and_info_services(self.bus)
            self.app.add_service(self.device_info_service)
            self.cp_battery_service = BatteryService(self.bus, 3, initial_battery=self.power_battery)
            self.hr_battery_service = BatteryService(self.bus, 4, initial_battery=self.hr_battery)
            self.app.add_service(self.cp_battery_service)
            self.app.add_service(self.hr_battery_service)

            if self.radar_service:
                self.app.add_service(self.radar_service)
            if self.radar_control_service:
                self.app.add_service(self.radar_control_service)

            # Create Advertisements: ATT-Pwr (1818, 180f), ATT-HRM (180d, 180f) and VariaSim
            self.ad_pwr = DBusAdvertisement(self.bus, 0, 'peripheral', ['1818', '180f'], 'ATT-Pwr')
            self.ad_hrm = DBusAdvertisement(self.bus, 1, 'peripheral', ['180d', '180f'], 'ATT-HRM')
            if self.enable_radar:
                self.ad_radar = DBusAdvertisement(self.bus, 2, 'peripheral', [RADAR_SERVICE_UUID], 'VariaSim')

            # Register Application
            self.service_manager.RegisterApplication(
                self.app.get_path(), {},
                reply_handler=lambda: None,
                error_handler=lambda e: print(f"[!] Warning: BlueZ GATT RegisterApplication error: {e}")
            )

            # Register Advertisements
            self.ad_manager.RegisterAdvertisement(
                self.ad_pwr.get_path(), {},
                reply_handler=lambda: None,
                error_handler=lambda e: print(f"[!] Warning: BlueZ RegisterAdvertisement (ATT-Pwr) error: {e}")
            )
            self.ad_manager.RegisterAdvertisement(
                self.ad_hrm.get_path(), {},
                reply_handler=lambda: None,
                error_handler=lambda e: print(f"[!] Warning: BlueZ RegisterAdvertisement (ATT-HRM) error: {e}")
            )
            if self.ad_radar:
                self.ad_manager.RegisterAdvertisement(
                    self.ad_radar.get_path(), {},
                    reply_handler=lambda: None,
                    error_handler=lambda e: print(f"[!] Warning: BlueZ RegisterAdvertisement (VariaSim) error: {e}")
                )

            self.is_advertising = True

            # Start GLib main loop in background thread with dedicated isolated context
            def glib_worker():
                ctx = GLib.MainContext.new()
                ctx.push_thread_default()
                self.loop = GLib.MainLoop(ctx)
                try:
                    self.loop.run()
                finally:
                    try:
                        ctx.pop_thread_default()
                    except Exception:
                        pass

            self.loop_thread = threading.Thread(target=glib_worker, daemon=True)
            self.loop_thread.start()
            radar_msg = f", 'VariaSim' (Radar 0x3200, {self.radar_model_number})" if self.enable_radar else ""
            print(f"[*] BLE GATT server active: Advertising 'ATT-Pwr' (0x1818, 0x180F), 'ATT-HRM' (0x180D, 0x180F){radar_msg}.")

        except Exception as e:
            print(f"[!] Warning: BlueZ DBus error ({e}). Continuing in mock BLE mode.")
            self.is_advertising = False

    def _handle_light_mode_changed(self, mode: int, source: str = "Phone", was_clamped: bool = False):
        ts = self.timestamp_provider() if self.timestamp_provider else time.strftime("%H:%M:%S")
        formatted = format_light_event_line(ts, source, mode, was_clamped=was_clamped)
        self.light_transition_history.append({
            "timestamp": ts,
            "source": str(source),
            "mode_byte": int(mode),
            "mode_name": format_light_mode_display(mode),
            "was_clamped": bool(was_clamped),
            "formatted": formatted,
        })
        if self.on_light_mode_changed:
            try:
                self.on_light_mode_changed(int(mode), str(source), bool(was_clamped))
            except TypeError:
                try:
                    self.on_light_mode_changed(int(mode))
                except Exception:
                    pass
            except Exception:
                pass

    def spawn_radar_preset(self, preset_key: str) -> bool:
        """Spawns a radar traffic preset if supported by the active hardware profile."""
        if not self.enable_radar or not self.radar_engine:
            return False
        key = str(preset_key).strip().lower()
        profile_cfg = RADAR_PROFILES[self.radar_profile]
        if key not in profile_cfg["allowed_traffic_presets"]:
            return False
        self.radar_engine.spawn_preset(key)
        return True

    def tick_radar(self, dt: float = 0.2):
        if not self.enable_radar or not self.radar_engine:
            return
        self.radar_engine.tick(dt)
        if not self.is_radar_killed and not self.radar_engine.is_starving() and self.radar_service:
            targets = self.radar_engine.targets
            if self.radar_service.v2_char:
                self.radar_service.v2_char.send_threats(targets)
            self.radar_service.v1_char.send_threats(targets)

    def kill_radar(self):
        """Kills Garmin Varia Radar simulation: unregisters advertisement and silences notifications."""
        self.is_radar_killed = True
        if self.ad_manager and self.ad_radar:
            try:
                self.ad_manager.UnregisterAdvertisement(self.ad_radar.get_path())
            except Exception:
                pass
        self._disconnect_clients()

    def revive_radar(self):
        """Revives Garmin Varia Radar simulation: re-registers advertisement and resumes notifications."""
        self.is_radar_killed = False
        if self.ad_manager and self.ad_radar and self.is_advertising:
            try:
                self.ad_manager.RegisterAdvertisement(
                    self.ad_radar.get_path(), {},
                    reply_handler=lambda: None,
                    error_handler=lambda e: None
                )
            except Exception:
                pass

    def toggle_radar(self) -> bool:
        if self.is_radar_killed:
            self.revive_radar()
        else:
            self.kill_radar()
        return self.is_radar_killed

    def set_hrv_mode(self, mode: str):
        """Sets HRV synthesis regime in both live BlueZ and mock modes (REQ-SIM-003.2)."""
        if mode in ('auto', 'aerobic', 'threshold', 'anaerobic'):
            self.hrv_regime = mode
            self.hrv_mode = mode
            if self.rr_synthesizer and mode != 'auto' and hasattr(RrSynthesizer, 'REGIMES') and mode in RrSynthesizer.REGIMES:
                self.rr_synthesizer.set_regime(mode)
                self.current_hrv_a1 = RrSynthesizer.REGIMES[mode]['target_a1']
                self.current_hrv_rmssd = self.rr_synthesizer.rmssd
            elif mode == 'auto':
                target_bpm = self.current_hr if self.current_hr > 0 else 135
                a1, rmssd = compute_auto_hrv_params(target_bpm)
                self.current_hrv_a1 = a1
                self.current_hrv_rmssd = rmssd
                if self.rr_synthesizer:
                    self.rr_synthesizer.set_rmssd(rmssd)
                    phi = max(-0.5, min(0.9, (a1 - 0.5) * 1.5 - 0.2))
                    self.rr_synthesizer.phi = phi
            if self.hr_service and self.hr_service.meas_char:
                self.hr_service.meas_char.set_hrv_mode(mode)

    def inject_hrv_artifact(self, kind: str):
        """Injects HRV artifact or RF gap across simulator and GATT char (REQ-SIM-003.2)."""
        if self.rr_synthesizer:
            self.rr_synthesizer.inject_artifact(kind)
        if self.hr_service and self.hr_service.meas_char:
            self.hr_service.meas_char.inject_artifact(kind)

    def _disconnect_clients(self):
        """Attempts to disconnect connected BlueZ client devices to simulate hard signal drop."""
        if not self.bus:
            return
        try:
            remote_om = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, '/'), DBUS_OM_IFACE)
            objects = remote_om.GetManagedObjects()
            for path, interfaces in objects.items():
                if 'org.bluez.Device1' in interfaces:
                    props = interfaces['org.bluez.Device1']
                    if props.get('Connected', False):
                        dev_obj = dbus.Interface(self.bus.get_object(BLUEZ_SERVICE_NAME, path), 'org.bluez.Device1')
                        try:
                            dev_obj.Disconnect()
                        except Exception:
                            pass
        except Exception:
            pass

    def kill_hr(self):
        """Kills Heart Rate simulation: unregisters advertisement and silences notifications."""
        self.is_hr_killed = True
        if self.ad_manager and self.ad_hrm:
            try:
                self.ad_manager.UnregisterAdvertisement(self.ad_hrm.get_path())
            except Exception:
                pass
        self._disconnect_clients()

    def revive_hr(self):
        """Revives Heart Rate simulation: re-registers advertisement and resumes notifications."""
        self.is_hr_killed = False
        if self.ad_manager and self.ad_hrm and self.is_advertising:
            try:
                self.ad_manager.RegisterAdvertisement(
                    self.ad_hrm.get_path(), {},
                    reply_handler=lambda: None,
                    error_handler=lambda e: None
                )
            except Exception:
                pass

    def toggle_hr(self) -> bool:
        if self.is_hr_killed:
            self.revive_hr()
        else:
            self.kill_hr()
        return self.is_hr_killed

    def kill_power(self):
        """Kills Cycling Power simulation: unregisters advertisement and silences notifications."""
        self.is_power_killed = True
        if self.ad_manager and self.ad_pwr:
            try:
                self.ad_manager.UnregisterAdvertisement(self.ad_pwr.get_path())
            except Exception:
                pass
        self._disconnect_clients()

    def revive_power(self):
        """Revives Cycling Power simulation: re-registers advertisement and resumes notifications."""
        self.is_power_killed = False
        if self.ad_manager and self.ad_pwr and self.is_advertising:
            try:
                self.ad_manager.RegisterAdvertisement(
                    self.ad_pwr.get_path(), {},
                    reply_handler=lambda: None,
                    error_handler=lambda e: None
                )
            except Exception:
                pass

    def toggle_power(self) -> bool:
        if self.is_power_killed:
            self.revive_power()
        else:
            self.kill_power()
        return self.is_power_killed

    def set_hr_battery(self, level: int):
        """Updates simulated Heart Rate sensor battery level and dispatches GATT notifications."""
        self.hr_battery = max(0, min(100, int(level)))
        if not self.is_hr_killed and self.hr_battery_service and self.hr_battery_service.battery_char:
            self.hr_battery_service.battery_char.update_level(self.hr_battery)

    def set_power_battery(self, level: int):
        """Updates simulated Cycling Power meter battery level and dispatches GATT notifications."""
        self.power_battery = max(0, min(100, int(level)))
        if not self.is_power_killed and self.cp_battery_service and self.cp_battery_service.battery_char:
            self.cp_battery_service.battery_char.update_level(self.power_battery)

    def update_telemetry(self, watts: int, cadence: int, hr_bpm: int):
        """Updates internal telemetry values and dispatches BLE notifications."""
        self.current_watts = watts
        self.current_cadence = cadence
        self.current_hr = hr_bpm

        if self.enable_rr and self.rr_synthesizer:
            self.rr_synthesizer.set_bpm(self.current_hr)
            if self.hrv_mode == 'auto':
                a1, rmssd = compute_auto_hrv_params(self.current_hr)
                self.current_hrv_a1 = a1
                self.current_hrv_rmssd = rmssd
                self.rr_synthesizer.set_rmssd(rmssd)
                phi = max(-0.5, min(0.9, (a1 - 0.5) * 1.5 - 0.2))
                self.rr_synthesizer.phi = phi
            elif hasattr(RrSynthesizer, 'REGIMES') and self.hrv_mode in RrSynthesizer.REGIMES:
                self.current_hrv_a1 = RrSynthesizer.REGIMES[self.hrv_mode]['target_a1']
                self.current_hrv_rmssd = self.rr_synthesizer.rmssd

        if cadence > 0:
            revs_per_sec = cadence / 60.0
            self.cumulative_crank_revs = (self.cumulative_crank_revs + int(round(revs_per_sec))) % 65536
            delta_1024 = int(round(1024.0 / revs_per_sec)) if revs_per_sec > 0 else 0
            self.last_crank_event_time = (self.last_crank_event_time + delta_1024) % 65536

        if not self.is_power_killed and self.cp_service and self.cp_service.meas_char:
            self.cp_service.meas_char.update_values(
                self.current_watts, self.current_cadence,
                self.cumulative_crank_revs, self.last_crank_event_time
            )

        if not self.is_hr_killed and self.hr_service and self.hr_service.meas_char:
            self.hr_service.meas_char.update_values(self.current_hr)

    def stop(self):
        """Unregisters advertisements and releases BlueZ GATT resources."""
        self._radar_running = False
        if self.ad_manager:
            if self.ad_pwr:
                try:
                    self.ad_manager.UnregisterAdvertisement(self.ad_pwr.get_path())
                except Exception:
                    pass
            if self.ad_hrm:
                try:
                    self.ad_manager.UnregisterAdvertisement(self.ad_hrm.get_path())
                except Exception:
                    pass
            if self.ad_radar:
                try:
                    self.ad_manager.UnregisterAdvertisement(self.ad_radar.get_path())
                except Exception:
                    pass
        if self.loop:
            try:
                self.loop.quit()
            except Exception:
                pass
        self.is_advertising = False


# ==============================================================================
# 5. ADB Mock GPS Location Injector (Android 14+ Syntax)
# ==============================================================================

class AdbGpsInjector:
    """Injects simulated GPS fixes via ADB cmd location providers strictly adhering to Android 14+."""

    DEFAULT_PROVIDERS = ("gps", "network", "fused")

    def __init__(self, enabled: bool = True, device_serial: Optional[str] = None, agent_mode: Optional[bool] = None, speed_injection: bool = True):
        self.enabled = enabled
        self.agent_mode = agent_mode
        self.device_serial = device_serial
        self.speed_injection = speed_injection
        self._supports_speed_flag: Optional[bool] = None
        self.is_registered = False
        self.is_killed = False
        self._is_playing = False
        self._was_active_before_kill = False
        self.base_epoch_ms: int = int(time.time() * 1000)
        self._queue = queue.Queue(maxsize=5)
        self._worker_thread = None
        self._stop_event = threading.Event()
        self._lock = threading.Lock()

    def reset_epoch(self, time_sec: float = 0.0) -> None:
        """Resets the Replay Session Epoch so injected timestamps maintain relative time_sec offset."""
        self.base_epoch_ms = int(time.time() * 1000) - int(round(time_sec * 1000.0))

    def _drain_pending_locations(self) -> None:
        """Clears pending queued GPS coordinates without discarding shutdown sentinel."""
        while True:
            try:
                item = self._queue.get_nowait()
                self._queue.task_done()
                if item is None:
                    self._queue.put_nowait(None)
                    break
            except queue.Empty:
                break

    def register_providers(self) -> None:
        """Registers gps, network, and fused mock location test providers for active playback (REQ-TRK-025)."""
        if not self.enabled or not self.device_serial or self.is_killed:
            return
        with self._lock:
            if self.is_registered:
                return
            try:
                cmds = []
                for p in self.DEFAULT_PROVIDERS:
                    cmds.append(
                        f"cmd location providers add-test-provider {p} --supportsAltitude --supportsSpeed --supportsBearing 2>/dev/null ; "
                        f"cmd location providers set-test-provider-enabled {p} true"
                    )
                self._run_adb(["shell", " ; ".join(cmds)], check=False)
                self.is_registered = True
            except Exception as e:
                print(f"[!] Warning: Failed to register ADB test providers: {e}")

    def release_providers(self, force: bool = False) -> None:
        """Immediately disables and removes gps, network, and fused mock location test providers (REQ-TRK-025)."""
        with self._lock:
            self._drain_pending_locations()
            was_reg = self.is_registered
            self.is_registered = False
            if (was_reg or force) and self.device_serial:
                try:
                    cmds = [
                        f"cmd location providers set-test-provider-enabled {p} false 2>/dev/null ; "
                        f"cmd location providers remove-test-provider {p} 2>/dev/null"
                        for p in self.DEFAULT_PROVIDERS
                    ]
                    self._run_adb(["shell", " ; ".join(cmds)], check=False)
                except Exception:
                    pass

    @classmethod
    def cleanup_device_providers(cls, device_serial: Optional[str] = None) -> bool:
        """Standalone helper to remove lingering mock location test providers on the target device (REQ-TRK-025)."""
        injector = cls(enabled=True, device_serial=device_serial)
        if not injector.device_serial:
            injector.device_serial = injector.detect_device()
        if not injector.device_serial:
            return False
        injector.release_providers(force=True)
        return True

    def on_play(self) -> None:
        """Transition hook invoked when ReplayEngine enters PLAYING state (REQ-TRK-025)."""
        self._is_playing = True
        if not self.is_killed:
            self.register_providers()

    def on_pause(self) -> None:
        """Transition hook invoked when ReplayEngine enters PAUSED state or reaches EOF (REQ-TRK-025)."""
        self._is_playing = False
        self._was_active_before_kill = False
        self.release_providers()

    def on_stop(self) -> None:
        """Transition hook invoked when ReplayEngine enters STOPPED state (REQ-TRK-025)."""
        self._is_playing = False
        self._was_active_before_kill = False
        self.release_providers()

    def kill(self):
        """Suppresses mock GPS location injection and releases test providers immediately (REQ-TRK-025)."""
        self._was_active_before_kill = self._is_playing or self.is_registered
        self.is_killed = True
        self.release_providers()

    def revive(self):
        """Resumes mock GPS location injection and re-registers test providers if active (REQ-TRK-025)."""
        self.is_killed = False
        if self._is_playing or self._was_active_before_kill:
            self.register_providers()

    def toggle(self) -> bool:
        if self.is_killed:
            self.revive()
        else:
            self.kill()
        return self.is_killed

    def detect_device(self, explicit_serial: Optional[str] = None) -> Optional[str]:
        if not self.enabled:
            return None
        try:
            try:
                from agent_emulator import resolve_target_device
            except ImportError:
                from device_testing.agent_emulator import resolve_target_device
            return resolve_target_device(device_serial=explicit_serial, agent_mode=self.agent_mode)
        except Exception as e:
            print(f"[!] Target device resolution note: {e}")
            return None

    def setup(self):
        if not self.enabled:
            return
        if not self.device_serial:
            self.device_serial = self.detect_device()
        if not self.device_serial:
            self.enabled = False
            return

        try:
            # Grant mock location to Android shell (UID 2000)
            self._run_adb(["shell", "appops", "set", "2000", "android:mock_location", "allow"], check=False)
            # Proactively remove any leftover test providers from previous sessions while STOPPED (REQ-TRK-025)
            self.release_providers(force=True)

            # Start background async injection worker thread
            if not self._worker_thread or not self._worker_thread.is_alive():
                self._stop_event.clear()
                self._worker_thread = threading.Thread(target=self._worker_loop, daemon=True)
                self._worker_thread.start()
        except Exception as e:
            print(f"[!] Warning: Failed to setup ADB test providers: {e}")
            self.enabled = False

    def _worker_loop(self):
        while not self._stop_event.is_set():
            try:
                item = self._queue.get(timeout=0.1)
            except queue.Empty:
                continue
            if item is None:
                break
            with self._lock:
                if not self.is_registered or self.is_killed:
                    self._queue.task_done()
                    continue
                speed_to_inject: Optional[float] = None
                if len(item) == 4:
                    lat, lon, time_ms, spd = item
                    if self.speed_injection and (self._supports_speed_flag is not False):
                        speed_to_inject = spd
                elif len(item) == 3:
                    lat, lon, time_ms = item
                else:
                    lat, lon = item
                    time_ms = int(time.time() * 1000)
                cmds = [self.build_inject_cmd(p, lat, lon, time_ms, accuracy=2.5, speed_mps=speed_to_inject) for p in self.DEFAULT_PROVIDERS]
                res = self._run_adb(["shell", " && ".join(cmds)], check=False)
                if res is not None and res.returncode != 0 and speed_to_inject is not None:
                    err_output = (res.stderr or "") + (res.stdout or "")
                    if "Unknown option: --speed" in err_output:
                        if self._supports_speed_flag is not False:
                            print("[!] Notice: Target device does not support --speed in set-test-provider-location. Falling back to standard location injection.")
                            self._supports_speed_flag = False
                        retry_cmds = [self.build_inject_cmd(p, lat, lon, time_ms, accuracy=2.5, speed_mps=None) for p in self.DEFAULT_PROVIDERS]
                        self._run_adb(["shell", " && ".join(retry_cmds)], check=False)
            self._queue.task_done()

    def _run_adb(self, cmd_args: List[str], check: bool = False):
        if not self.device_serial:
            return None
        cmd = ["adb", "-s", self.device_serial] + cmd_args
        return subprocess.run(cmd, capture_output=True, text=True, check=check)

    @classmethod
    def build_inject_cmd(cls, provider: str, lat: float, lon: float, time_ms: int, accuracy: float = 2.5, speed_mps: Optional[float] = None) -> str:
        """Constructs Android 14+ compatible location injection shell command string."""
        cmd = f"cmd location providers set-test-provider-location {provider} --location {lat:.6f},{lon:.6f} --accuracy {accuracy:.1f} --time {time_ms}"
        if speed_mps is not None and speed_mps >= 0.0:
            cmd += f" --speed {speed_mps:.2f}"
        return cmd

    def inject_location(self, lat: float, lon: float, ele: float = 0.0, speed_mps: float = 0.0, bearing_deg: float = 0.0, time_sec: Optional[float] = None):
        if not self.enabled or not self.is_registered or self.is_killed:
            return
        if self._queue.full():
            try:
                self._queue.get_nowait()
            except queue.Empty:
                pass
        try:
            if time_sec is not None:
                timestamp_ms = self.base_epoch_ms + int(round(time_sec * 1000.0))
                self._queue.put_nowait((lat, lon, timestamp_ms, speed_mps))
            else:
                self._queue.put_nowait((lat, lon))
        except queue.Full:
            pass

    def teardown(self):
        self._stop_event.set()
        self._is_playing = False
        self._was_active_before_kill = False
        self.release_providers()
        try:
            self._queue.put_nowait(None)
        except Exception:
            pass


# ==============================================================================
# 5. Scheduled Automation Trigger Manager (ATT-3179 / REQ-TOOL-004)
# ==============================================================================

class ScheduledTriggerManager:
    """Evaluates and executes scheduled device kill/revive events during replay."""

    def __init__(self, ble: BleReplayServer, gps: AdbGpsInjector,
                 kill_hr_at: Optional[float] = None, revive_hr_at: Optional[float] = None,
                 kill_power_at: Optional[float] = None, revive_power_at: Optional[float] = None,
                 kill_gps_at: Optional[float] = None, revive_gps_at: Optional[float] = None,
                 kill_radar_at: Optional[float] = None, revive_radar_at: Optional[float] = None):
        self.ble = ble
        self.gps = gps
        self.kill_hr_at = kill_hr_at
        self.revive_hr_at = revive_hr_at
        self.kill_power_at = kill_power_at
        self.revive_power_at = revive_power_at
        self.kill_gps_at = kill_gps_at
        self.revive_gps_at = revive_gps_at
        self.kill_radar_at = kill_radar_at
        self.revive_radar_at = revive_radar_at

        self._hr_killed_triggered = False
        self._hr_revived_triggered = False
        self._power_killed_triggered = False
        self._power_revived_triggered = False
        self._gps_killed_triggered = False
        self._gps_revived_triggered = False
        self._radar_killed_triggered = False
        self._radar_revived_triggered = False

    def evaluate(self, time_sec: float):
        if self.kill_hr_at is not None and not self._hr_killed_triggered and time_sec >= self.kill_hr_at:
            self.ble.kill_hr()
            self._hr_killed_triggered = True
            print(f"[*] Scheduled event: ATT-HRM killed at {format_duration(time_sec)}")

        if self.revive_hr_at is not None and not self._hr_revived_triggered and time_sec >= self.revive_hr_at:
            self.ble.revive_hr()
            self._hr_revived_triggered = True
            print(f"[*] Scheduled event: ATT-HRM revived at {format_duration(time_sec)}")

        if self.kill_power_at is not None and not self._power_killed_triggered and time_sec >= self.kill_power_at:
            self.ble.kill_power()
            self._power_killed_triggered = True
            print(f"[*] Scheduled event: ATT-Pwr killed at {format_duration(time_sec)}")

        if self.revive_power_at is not None and not self._power_revived_triggered and time_sec >= self.revive_power_at:
            self.ble.revive_power()
            self._power_revived_triggered = True
            print(f"[*] Scheduled event: ATT-Pwr revived at {format_duration(time_sec)}")

        if self.kill_gps_at is not None and not self._gps_killed_triggered and time_sec >= self.kill_gps_at:
            self.gps.kill()
            self._gps_killed_triggered = True
            print(f"[*] Scheduled event: GPS killed at {format_duration(time_sec)}")

        if self.revive_gps_at is not None and not self._gps_revived_triggered and time_sec >= self.revive_gps_at:
            self.gps.revive()
            self._gps_revived_triggered = True
            print(f"[*] Scheduled event: GPS revived at {format_duration(time_sec)}")

        if self.kill_radar_at is not None and not self._radar_killed_triggered and time_sec >= self.kill_radar_at:
            self.ble.kill_radar()
            self._radar_killed_triggered = True
            print(f"[*] Scheduled event: Radar killed at {format_duration(time_sec)}")

        if self.revive_radar_at is not None and not self._radar_revived_triggered and time_sec >= self.revive_radar_at:
            self.ble.revive_radar()
            self._radar_revived_triggered = True
            print(f"[*] Scheduled event: Radar revived at {format_duration(time_sec)}")


# ==============================================================================
# 6. Core Replay Engine
# ==============================================================================

class ReplayEngine:
    """Manages timeline progression, transport states, and telemetry dispatch."""

    def __init__(self, points: List[TcxPoint], on_update: Optional[Callable[[TcxPoint], None]] = None, gps: Optional[AdbGpsInjector] = None):
        if not points:
            raise ValueError("ReplayEngine requires at least one trackpoint.")
        self.points = points
        self.on_update = on_update
        self.gps = gps
        self.status = "STOPPED"
        self.current_index = 0
        self.elapsed_time_sec: float = points[0].time_sec
        self.speed_multiplier = 1.0
        self.total_duration_sec = points[-1].time_sec if points[-1].time_sec > 0 else float(len(points))
        self.total_distance_m = points[-1].dist

    @property
    def current_point(self) -> TcxPoint:
        return self.points[self.current_index]

    @property
    def progress_ratio(self) -> float:
        if len(self.points) <= 1:
            return 1.0
        return self.current_index / (len(self.points) - 1)

    def play(self):
        self.status = "PLAYING"
        if self.gps is not None:
            self.gps.on_play()

    def pause(self):
        self.status = "PAUSED"
        if self.gps is not None:
            self.gps.on_pause()

    def stop(self):
        self.status = "STOPPED"
        self.current_index = 0
        self.elapsed_time_sec = self.points[0].time_sec
        if self.gps is not None:
            self.gps.on_stop()
        if self.on_update:
            self.on_update(self.current_point)

    def set_speed(self, multiplier: float):
        self.speed_multiplier = max(0.1, min(20.0, multiplier))

    def seek_ratio(self, ratio: float):
        """Seeks timeline to given ratio [0.0, 1.0]."""
        ratio = max(0.0, min(1.0, ratio))
        self.current_index = int(round(ratio * (len(self.points) - 1)))
        self.elapsed_time_sec = self.points[self.current_index].time_sec
        if self.on_update:
            self.on_update(self.current_point)

    def seek_time(self, delta_sec: float):
        """Seeks relative to current point by delta seconds."""
        cur_time = self.elapsed_time_sec
        target_time = max(0.0, min(self.total_duration_sec, cur_time + delta_sec))
        # Find closest point
        best_idx = 0
        min_diff = float("inf")
        for i, pt in enumerate(self.points):
            diff = abs(pt.time_sec - target_time)
            if diff < min_diff:
                min_diff = diff
                best_idx = i
        self.current_index = best_idx
        self.elapsed_time_sec = self.points[self.current_index].time_sec
        if self.on_update:
            self.on_update(self.current_point)

    def step(self, dt_sec: float = 1.0):
        """Advances replay by elapsed workout time (dt_sec * speed_multiplier) rather than raw array index."""
        if self.status != "PLAYING":
            return
        self.elapsed_time_sec += dt_sec * self.speed_multiplier
        idx = self.current_index
        while idx + 1 < len(self.points) and self.points[idx + 1].time_sec <= self.elapsed_time_sec + 1e-6:
            idx += 1
        self.current_index = min(idx, len(self.points) - 1)
        reached_eof = False
        if self.current_index >= len(self.points) - 1 and self.elapsed_time_sec >= self.points[-1].time_sec - 1e-6:
            self.current_index = len(self.points) - 1
            self.elapsed_time_sec = self.points[-1].time_sec
            self.status = "PAUSED"
            reached_eof = True

        if not reached_eof and self.on_update:
            self.on_update(self.current_point)

        if reached_eof and self.gps is not None:
            self.gps.on_pause()


# ==============================================================================
# 6. PyQt6 Modern Dark Desktop GUI
# ==============================================================================

if HAS_PYQT6:
    class ReplayGuiWindow(QMainWindow):
        """Modern Obsidian Dark Desktop GUI for TCX Replay & Telemetry Monitoring."""

        sig_light_mode_changed = pyqtSignal(int, str, bool)

        def __init__(self, file_path: str, engine: ReplayEngine, ble: BleReplayServer, gps: AdbGpsInjector, trigger_mgr: Optional[ScheduledTriggerManager] = None):
            super().__init__()
            self.file_path = file_path
            self.engine = engine
            self.ble = ble
            self.gps = gps
            self.engine.gps = self.gps
            self.trigger_mgr = trigger_mgr
            self.light_log_entries: List[str] = []
            self._flash_on = True
            self._flash_step = 0

            self.setWindowTitle("aTrainingTracker - TCX Workout Replay & Telemetry Simulator")
            self.resize(900, 980)
            self.setup_ui()
            self.apply_theme()

            # Wire engine & thread-safe BLE light callbacks
            self.engine.on_update = self.on_engine_update
            self.sig_light_mode_changed.connect(self._on_light_mode_signal)
            self.ble.on_light_mode_changed = self._emit_light_mode_signal

            # Playback ticker timer (runs at 10 Hz)
            self.timer = QTimer(self)
            self.timer.timeout.connect(self.on_timer_tick)
            self.timer.start(100)
            self.tick_counter = 0

            # Light blink/pulse animation timer (200 ms)
            self._light_anim_timer = QTimer(self)
            self._light_anim_timer.timeout.connect(self._on_light_anim_tick)
            self._light_anim_timer.start(200)

            # Initial display refresh
            self.on_engine_update(self.engine.current_point)

        def closeEvent(self, event):
            try:
                self.timer.stop()
                self._light_anim_timer.stop()
            except Exception:
                pass
            super().closeEvent(event)

        def _emit_light_mode_signal(self, mode_byte: int, source: str = "Phone", was_clamped: bool = False):
            try:
                self.sig_light_mode_changed.emit(int(mode_byte), str(source), bool(was_clamped))
            except RuntimeError:
                pass

        def _on_light_mode_signal(self, mode_byte: int, source: str, was_clamped: bool):
            if self.ble.light_transition_history:
                entry = self.ble.light_transition_history[-1]["formatted"]
            else:
                entry = format_light_event_line(time.strftime("%H:%M:%S"), source, mode_byte, was_clamped=was_clamped)
            self.light_log_entries.append(entry)
            self.txt_light_log.appendPlainText(entry)
            self._flash_on = True
            self._update_radar_ui()

        def _on_light_anim_tick(self):
            self._flash_step += 1
            if self.ble.radar_engine:
                mode = self.ble.radar_engine.light_mode
                if mode == 0x07:  # DAY_FLASH: rapid 200ms blink
                    self._flash_on = not self._flash_on
                elif mode == 0x06:  # NIGHT_FLASH: 600ms pulse
                    if self._flash_step % 3 == 0:
                        self._flash_on = not self._flash_on
                else:
                    self._flash_on = True
            self._apply_tail_light_indicator_style()

        def setup_ui(self):
            central = QWidget(self)
            self.setCentralWidget(central)
            main_layout = QVBoxLayout(central)
            main_layout.setSpacing(14)
            main_layout.setContentsMargins(18, 18, 18, 18)

            # --- 1. Header Bar ---
            header_layout = QHBoxLayout()
            self.lbl_file = QLabel(f"Activity: {os.path.basename(self.file_path)}")
            self.lbl_file.setFont(QFont("Inter", 13, QFont.Weight.Bold))
            self.lbl_file.setStyleSheet("color: #FFFFFF;")

            self.btn_open = QPushButton("Open TCX...")
            self.btn_open.setFixedHeight(32)
            self.btn_open.clicked.connect(self.choose_file)

            header_layout.addWidget(self.lbl_file)
            header_layout.addStretch()
            header_layout.addWidget(self.btn_open)
            main_layout.addLayout(header_layout)

            # --- 2. Telemetry Gauges Grid ---
            grid_frame = QFrame()
            grid_frame.setStyleSheet("""
                QFrame {
                    background-color: #1A1A1A;
                    border: 1px solid #2D2D2D;
                    border-radius: 10px;
                }
            """)
            grid_layout = QGridLayout(grid_frame)
            grid_layout.setSpacing(12)
            grid_layout.setContentsMargins(14, 14, 14, 14)

            self.card_power, self.val_power = self._create_card("POWER", "0", "W", "#BB86FC")
            self.card_cadence, self.val_cadence = self._create_card("CADENCE", "0", "RPM", "#03DAC6")
            self.card_hr, self.val_hr = self._create_card("HEART RATE", "0", "BPM", "#CF6679")
            self.card_speed, self.val_speed = self._create_card("SPEED", "0.0", "km/h", "#03DAC6")
            self.card_dist, self.val_dist = self._create_card("DISTANCE", "0.00", "km", "#BB86FC")
            self.card_ele, self.val_ele = self._create_card("ALTITUDE", "0", "m", "#E0E0E0")

            grid_layout.addWidget(self.card_power, 0, 0)
            grid_layout.addWidget(self.card_cadence, 0, 1)
            grid_layout.addWidget(self.card_hr, 0, 2)
            grid_layout.addWidget(self.card_speed, 1, 0)
            grid_layout.addWidget(self.card_dist, 1, 1)
            grid_layout.addWidget(self.card_ele, 1, 2)
            main_layout.addWidget(grid_frame)

            # --- 3. Timeline Scrubber ---
            timeline_box = QVBoxLayout()
            time_labels_box = QHBoxLayout()
            self.lbl_time_cur = QLabel("00:00:00")
            self.lbl_time_cur.setFont(QFont("Monospace", 10, QFont.Weight.Bold))
            self.lbl_time_cur.setStyleSheet("color: #BB86FC;")
            self.lbl_time_total = QLabel(format_duration(self.engine.total_duration_sec))
            self.lbl_time_total.setFont(QFont("Monospace", 10))
            self.lbl_time_total.setStyleSheet("color: #888888;")

            time_labels_box.addWidget(self.lbl_time_cur)
            time_labels_box.addStretch()
            time_labels_box.addWidget(self.lbl_time_total)
            timeline_box.addLayout(time_labels_box)

            self.slider = QSlider(Qt.Orientation.Horizontal)
            self.slider.setRange(0, 1000)
            self.slider.setValue(0)
            self.slider.sliderMoved.connect(self.on_slider_moved)
            timeline_box.addWidget(self.slider)
            main_layout.addLayout(timeline_box)

            # --- 4. Transport Controls Bar ---
            transport_layout = QHBoxLayout()
            self.btn_step_back = QPushButton("-10s")
            self.btn_step_back.setFixedHeight(38)
            self.btn_step_back.clicked.connect(lambda: self.engine.seek_time(-10))

            self.btn_play_pause = QPushButton("Play")
            self.btn_play_pause.setFixedHeight(38)
            self.btn_play_pause.setFixedWidth(100)
            self.btn_play_pause.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.btn_play_pause.setStyleSheet("background-color: #BB86FC; color: #000000; border-radius: 6px;")
            self.btn_play_pause.clicked.connect(self.toggle_play_pause)

            self.btn_stop = QPushButton("Stop")
            self.btn_stop.setFixedHeight(38)
            self.btn_stop.clicked.connect(self.engine.stop)

            self.btn_step_fwd = QPushButton("+10s")
            self.btn_step_fwd.setFixedHeight(38)
            self.btn_step_fwd.clicked.connect(lambda: self.engine.seek_time(10))

            self.combo_speed = QComboBox()
            self.combo_speed.setFixedHeight(38)
            self.combo_speed.addItems(["1x Speed", "2x Speed", "5x Speed", "10x Speed"])
            self.combo_speed.currentIndexChanged.connect(self.on_speed_changed)

            transport_layout.addWidget(self.btn_step_back)
            transport_layout.addWidget(self.btn_play_pause)
            transport_layout.addWidget(self.btn_stop)
            transport_layout.addWidget(self.btn_step_fwd)
            transport_layout.addStretch()
            transport_layout.addWidget(QLabel("Speed:"))
            transport_layout.addWidget(self.combo_speed)
            main_layout.addLayout(transport_layout)

            # --- 5. Sensor Battery Simulation Controls (ATT-3178 / REQ-TOOL-003) ---
            battery_frame = QFrame()
            battery_frame.setStyleSheet("""
                QFrame {
                    background-color: #1A1A1A;
                    border: 1px solid #2D2D2D;
                    border-radius: 10px;
                }
            """)
            battery_box = QVBoxLayout(battery_frame)
            battery_box.setSpacing(8)
            battery_box.setContentsMargins(14, 10, 14, 10)

            lbl_battery_header = QLabel("SENSOR BATTERY SIMULATION")
            lbl_battery_header.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            lbl_battery_header.setStyleSheet("color: #888888; border: none; background: transparent;")
            battery_box.addWidget(lbl_battery_header)

            battery_cols = QHBoxLayout()
            battery_cols.setSpacing(24)

            # Left Column: Heart Rate Monitor (ATT-HRM)
            col_hr = QVBoxLayout()
            col_hr.setSpacing(6)
            hr_top = QHBoxLayout()
            lbl_hr_name = QLabel("Heart Rate (ATT-HRM):")
            lbl_hr_name.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            lbl_hr_name.setStyleSheet("border: none; background: transparent; color: #FFFFFF;")
            self.lbl_hr_battery_val = QLabel(f"{self.ble.hr_battery}%")
            self.lbl_hr_battery_val.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self._update_battery_label_color(self.lbl_hr_battery_val, self.ble.hr_battery)
            hr_top.addWidget(lbl_hr_name)
            hr_top.addStretch()
            hr_top.addWidget(self.lbl_hr_battery_val)
            col_hr.addLayout(hr_top)

            self.slider_hr_battery = QSlider(Qt.Orientation.Horizontal)
            self.slider_hr_battery.setRange(0, 100)
            self.slider_hr_battery.setValue(self.ble.hr_battery)
            self.slider_hr_battery.valueChanged.connect(self.on_hr_battery_slider_changed)
            col_hr.addWidget(self.slider_hr_battery)

            hr_presets = QHBoxLayout()
            hr_presets.setSpacing(6)
            self.btn_hr_100 = QPushButton("100%")
            self.btn_hr_100.setFixedHeight(26)
            self.btn_hr_100.clicked.connect(lambda: self.set_hr_battery_preset(100))
            self.btn_hr_50 = QPushButton("50%")
            self.btn_hr_50.setFixedHeight(26)
            self.btn_hr_50.clicked.connect(lambda: self.set_hr_battery_preset(50))
            self.btn_hr_15 = QPushButton("15% [Low]")
            self.btn_hr_15.setFixedHeight(26)
            self.btn_hr_15.clicked.connect(lambda: self.set_hr_battery_preset(15))
            self.btn_hr_5 = QPushButton("5% [Crit]")
            self.btn_hr_5.setFixedHeight(26)
            self.btn_hr_5.clicked.connect(lambda: self.set_hr_battery_preset(5))
            hr_presets.addWidget(self.btn_hr_100)
            hr_presets.addWidget(self.btn_hr_50)
            hr_presets.addWidget(self.btn_hr_15)
            hr_presets.addWidget(self.btn_hr_5)
            col_hr.addLayout(hr_presets)
            battery_cols.addLayout(col_hr)

            # Right Column: Cycling Power (ATT-Pwr)
            col_pwr = QVBoxLayout()
            col_pwr.setSpacing(6)
            pwr_top = QHBoxLayout()
            lbl_pwr_name = QLabel("Power Meter (ATT-Pwr):")
            lbl_pwr_name.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            lbl_pwr_name.setStyleSheet("border: none; background: transparent; color: #FFFFFF;")
            self.lbl_pwr_battery_val = QLabel(f"{self.ble.power_battery}%")
            self.lbl_pwr_battery_val.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self._update_battery_label_color(self.lbl_pwr_battery_val, self.ble.power_battery)
            pwr_top.addWidget(lbl_pwr_name)
            pwr_top.addStretch()
            pwr_top.addWidget(self.lbl_pwr_battery_val)
            col_pwr.addLayout(pwr_top)

            self.slider_pwr_battery = QSlider(Qt.Orientation.Horizontal)
            self.slider_pwr_battery.setRange(0, 100)
            self.slider_pwr_battery.setValue(self.ble.power_battery)
            self.slider_pwr_battery.valueChanged.connect(self.on_pwr_battery_slider_changed)
            col_pwr.addWidget(self.slider_pwr_battery)

            pwr_presets = QHBoxLayout()
            pwr_presets.setSpacing(6)
            self.btn_pwr_100 = QPushButton("100%")
            self.btn_pwr_100.setFixedHeight(26)
            self.btn_pwr_100.clicked.connect(lambda: self.set_pwr_battery_preset(100))
            self.btn_pwr_50 = QPushButton("50%")
            self.btn_pwr_50.setFixedHeight(26)
            self.btn_pwr_50.clicked.connect(lambda: self.set_pwr_battery_preset(50))
            self.btn_pwr_15 = QPushButton("15% [Low]")
            self.btn_pwr_15.setFixedHeight(26)
            self.btn_pwr_15.clicked.connect(lambda: self.set_pwr_battery_preset(15))
            self.btn_pwr_5 = QPushButton("5% [Crit]")
            self.btn_pwr_5.setFixedHeight(26)
            self.btn_pwr_5.clicked.connect(lambda: self.set_pwr_battery_preset(5))
            pwr_presets.addWidget(self.btn_pwr_100)
            pwr_presets.addWidget(self.btn_pwr_50)
            pwr_presets.addWidget(self.btn_pwr_15)
            pwr_presets.addWidget(self.btn_pwr_5)
            col_pwr.addLayout(pwr_presets)
            battery_cols.addLayout(col_pwr)

            battery_box.addLayout(battery_cols)
            main_layout.addWidget(battery_frame)

            # --- 5a. HRV & Beat-to-Beat RR Synthesis (0x2A37 Bit 4) (ATT-6677 / REQ-SIM-003.1) ---
            hrv_frame = QFrame()
            hrv_frame.setStyleSheet("""
                QFrame {
                    background-color: #1A1A1A;
                    border: 1px solid #2D2D2D;
                    border-radius: 10px;
                }
            """)
            hrv_box = QVBoxLayout(hrv_frame)
            hrv_box.setSpacing(8)
            hrv_box.setContentsMargins(14, 10, 14, 10)

            hrv_hdr_layout = QHBoxLayout()
            lbl_hrv_header = QLabel("HRV BEAT-TO-BEAT RR SYNTHESIS (0x2A37 Bit 4)")
            lbl_hrv_header.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            lbl_hrv_header.setStyleSheet("color: #888888; border: none; background: transparent;")
            hrv_hdr_layout.addWidget(lbl_hrv_header)
            hrv_hdr_layout.addStretch()

            lbl_reg_title = QLabel("Regime:")
            lbl_reg_title.setStyleSheet("color: #AAAAAA; font-size: 10px; border: none; background: transparent;")
            self.combo_hrv_regime = QComboBox()
            self.combo_hrv_regime.setFixedHeight(26)
            self.combo_hrv_regime.addItems(["Auto-HRV", "Aerobic (a1=1.00)", "Threshold (a1=0.70)", "Anaerobic (a1=0.45)"])
            self.combo_hrv_regime.currentIndexChanged.connect(self.on_hrv_regime_changed)
            hrv_hdr_layout.addWidget(lbl_reg_title)
            hrv_hdr_layout.addWidget(self.combo_hrv_regime)
            hrv_box.addLayout(hrv_hdr_layout)

            hrv_row = QHBoxLayout()
            hrv_row.setSpacing(14)

            self.lbl_hrv_rmssd_val = QLabel("35.0 ms")
            self.lbl_hrv_rmssd_val.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self.lbl_hrv_rmssd_val.setStyleSheet("color: #03DAC6; border: none; background: transparent;")

            self.lbl_hrv_a1_val = QLabel("1.05")
            self.lbl_hrv_a1_val.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self.lbl_hrv_a1_val.setStyleSheet("color: #BB86FC; border: none; background: transparent;")

            lbl_rmssd_title = QLabel("rMSSD:")
            lbl_rmssd_title.setStyleSheet("color: #888888; border: none; background: transparent;")
            lbl_a1_title = QLabel("Target α1:")
            lbl_a1_title.setStyleSheet("color: #888888; border: none; background: transparent;")

            hrv_row.addWidget(lbl_rmssd_title)
            hrv_row.addWidget(self.lbl_hrv_rmssd_val)
            hrv_row.addSpacing(10)
            hrv_row.addWidget(lbl_a1_title)
            hrv_row.addWidget(self.lbl_hrv_a1_val)
            hrv_row.addStretch()

            lbl_art_title = QLabel("Artifacts:")
            lbl_art_title.setStyleSheet("color: #888888; border: none; background: transparent;")
            hrv_row.addWidget(lbl_art_title)

            self.btn_art_ectopic = QPushButton("Ectopic")
            self.btn_art_ectopic.setFixedHeight(24)
            self.btn_art_ectopic.clicked.connect(lambda: self.ble.inject_hrv_artifact('ectopic'))

            self.btn_art_missed = QPushButton("Missed")
            self.btn_art_missed.setFixedHeight(24)
            self.btn_art_missed.clicked.connect(lambda: self.ble.inject_hrv_artifact('missed'))

            self.btn_art_extra = QPushButton("Extra")
            self.btn_art_extra.setFixedHeight(24)
            self.btn_art_extra.clicked.connect(lambda: self.ble.inject_hrv_artifact('extra'))

            self.btn_art_gap = QPushButton("RF Gap")
            self.btn_art_gap.setFixedHeight(24)
            self.btn_art_gap.clicked.connect(lambda: self.ble.inject_hrv_artifact('gap'))

            hrv_row.addWidget(self.btn_art_ectopic)
            hrv_row.addWidget(self.btn_art_missed)
            hrv_row.addWidget(self.btn_art_extra)
            hrv_row.addWidget(self.btn_art_gap)
            hrv_box.addLayout(hrv_row)
            main_layout.addWidget(hrv_frame)

            # --- 5b. Garmin Varia BLE Radar & Tail Light (0x3200 / 0x2F00) (ATT-6677 / ATT-9795 / REQ-SIM-003.3) ---
            radar_frame = QFrame()
            radar_frame.setStyleSheet("""
                QFrame {
                    background-color: #1A1A1A;
                    border: 1px solid #2D2D2D;
                    border-radius: 10px;
                }
            """)
            radar_box = QVBoxLayout(radar_frame)
            radar_box.setSpacing(8)
            radar_box.setContentsMargins(14, 10, 14, 10)

            radar_hdr_layout = QHBoxLayout()
            lbl_radar_header = QLabel("GARMIN VARIA BLE RADAR & TAIL LIGHT (0x3200 / 0x2F00)")
            lbl_radar_header.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            lbl_radar_header.setStyleSheet("color: #888888; border: none; background: transparent;")
            radar_hdr_layout.addWidget(lbl_radar_header)
            radar_hdr_layout.addStretch()

            lbl_profile_title = QLabel("Profile:")
            lbl_profile_title.setStyleSheet("color: #AAAAAA; font-size: 10px; border: none; background: transparent;")
            self.combo_radar_profile = QComboBox()
            self.combo_radar_profile.setFixedHeight(26)
            self.combo_radar_profile.addItems([
                "RTL515",
                "RTL516 (StVZO)",
                "RearVue 820",
                "RVR315 (Radar-Only)",
            ])
            self.combo_radar_profile.setCurrentIndex(RADAR_PROFILE_ORDER.index(self.ble.radar_profile))
            self.combo_radar_profile.currentIndexChanged.connect(self.on_radar_profile_changed)

            self.lbl_stvzo_badge = QLabel("StVZO")
            self.lbl_stvzo_badge.setFont(QFont("Inter", 8, QFont.Weight.Bold))
            self.lbl_stvzo_badge.setStyleSheet(
                "background-color: #FF8F00; color: #000000; border-radius: 4px; padding: 2px 6px; border: none;"
            )
            self.lbl_stvzo_badge.setVisible(RADAR_PROFILES[self.ble.radar_profile]["is_stvzo"])

            self.lbl_radar_light_badge = QLabel("● Light: SOLID (0x01)")
            self.lbl_radar_light_badge.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            self.lbl_radar_light_badge.setStyleSheet("color: #FFA726; border: none; background: transparent;")

            radar_hdr_layout.addWidget(lbl_profile_title)
            radar_hdr_layout.addWidget(self.combo_radar_profile)
            radar_hdr_layout.addWidget(self.lbl_stvzo_badge)
            radar_hdr_layout.addSpacing(8)
            radar_hdr_layout.addWidget(self.lbl_radar_light_badge)
            radar_box.addLayout(radar_hdr_layout)

            # Visual Tail-Light Indicator + Bidirectional Mode Controls
            light_ctrl_row = QHBoxLayout()
            light_ctrl_row.setSpacing(10)

            self.lbl_tail_light_orb = QLabel("")
            self.lbl_tail_light_orb.setFixedSize(26, 26)
            self.lbl_tail_light_orb.setStyleSheet(
                "background-color: #E53935; border: 2px solid #FFFFFF; border-radius: 13px;"
            )

            self.lbl_tail_light_mode = QLabel("SOLID (0x01)")
            self.lbl_tail_light_mode.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self.lbl_tail_light_mode.setStyleSheet("color: #E53935; border: none; background: transparent;")

            light_ctrl_row.addWidget(self.lbl_tail_light_orb)
            light_ctrl_row.addWidget(self.lbl_tail_light_mode)
            light_ctrl_row.addStretch()

            self.btn_light_off = QPushButton("Off")
            self.btn_light_off.setFixedHeight(24)
            self.btn_light_off.clicked.connect(lambda: self.on_sim_light_mode_clicked(0x00))

            self.btn_light_peloton = QPushButton("Peloton")
            self.btn_light_peloton.setFixedHeight(24)
            self.btn_light_peloton.clicked.connect(lambda: self.on_sim_light_mode_clicked(0x05))

            self.btn_light_solid = QPushButton("Solid")
            self.btn_light_solid.setFixedHeight(24)
            self.btn_light_solid.clicked.connect(lambda: self.on_sim_light_mode_clicked(0x01))

            self.btn_light_night_flash = QPushButton("Night Flash")
            self.btn_light_night_flash.setFixedHeight(24)
            self.btn_light_night_flash.clicked.connect(lambda: self.on_sim_light_mode_clicked(0x06))

            self.btn_light_day_flash = QPushButton("Day Flash")
            self.btn_light_day_flash.setFixedHeight(24)
            self.btn_light_day_flash.clicked.connect(lambda: self.on_sim_light_mode_clicked(0x07))

            self._light_mode_buttons = [
                (0x00, self.btn_light_off),
                (0x05, self.btn_light_peloton),
                (0x01, self.btn_light_solid),
                (0x06, self.btn_light_night_flash),
                (0x07, self.btn_light_day_flash),
            ]

            for _, btn in self._light_mode_buttons:
                light_ctrl_row.addWidget(btn)
            radar_box.addLayout(light_ctrl_row)

            radar_row = QHBoxLayout()
            radar_row.setSpacing(10)

            self.lbl_radar_status = QLabel("ALL CLEAR (0 targets)")
            self.lbl_radar_status.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.lbl_radar_status.setStyleSheet("color: #03DAC6; border: none; background: transparent;")

            self.lbl_radar_dist = QLabel("-- m")
            self.lbl_radar_dist.setFont(QFont("Monospace", 11, QFont.Weight.Bold))
            self.lbl_radar_dist.setStyleSheet("color: #FFA726; border: none; background: transparent;")

            radar_row.addWidget(self.lbl_radar_status)
            radar_row.addWidget(self.lbl_radar_dist)
            radar_row.addStretch()

            self.btn_radar_car = QPushButton("+ Car")
            self.btn_radar_car.setFixedHeight(24)
            self.btn_radar_car.clicked.connect(lambda: self.ble.spawn_radar_preset('c'))

            self.btn_radar_fast = QPushButton("+ Fast")
            self.btn_radar_fast.setFixedHeight(24)
            self.btn_radar_fast.clicked.connect(lambda: self.ble.spawn_radar_preset('f'))

            self.btn_radar_truck = QPushButton("+ Truck")
            self.btn_radar_truck.setFixedHeight(24)
            self.btn_radar_truck.clicked.connect(lambda: self.ble.spawn_radar_preset('t'))

            self.btn_radar_close = QPushButton("+ Close (<1.5m)")
            self.btn_radar_close.setFixedHeight(24)
            self.btn_radar_close.clicked.connect(lambda: self.ble.spawn_radar_preset('p'))

            self.btn_radar_loop = QPushButton("Auto Loop")
            self.btn_radar_loop.setFixedHeight(24)
            self.btn_radar_loop.clicked.connect(self.on_toggle_radar_loop)

            self.btn_radar_clear = QPushButton("Clear")
            self.btn_radar_clear.setFixedHeight(24)
            self.btn_radar_clear.clicked.connect(lambda: self.ble.spawn_radar_preset('0'))

            self._traffic_preset_buttons = [
                ("c", self.btn_radar_car, "Spawn a standard car target (V1/V2)"),
                ("f", self.btn_radar_fast, "Spawn a fast-approaching car target (V1/V2)"),
                ("t", self.btn_radar_truck, "Spawn a Truck/Bus target (requires RearVue 820 V2 6a4e3204)"),
                ("p", self.btn_radar_close, "Spawn a Close Pass (<1.5 m) 2D lateral target (requires RearVue 820 V2 6a4e3204)"),
                ("l", self.btn_radar_loop, "Toggle randomized country-road traffic loop"),
                ("0", self.btn_radar_clear, "Clear all active radar targets"),
            ]

            for _, btn, _ in self._traffic_preset_buttons:
                radar_row.addWidget(btn)
            radar_box.addLayout(radar_row)

            # Scrollable timestamped light transition log
            self.txt_light_log = QPlainTextEdit()
            self.txt_light_log.setReadOnly(True)
            self.txt_light_log.setMaximumBlockCount(100)
            self.txt_light_log.setFixedHeight(72)
            self.txt_light_log.setFont(QFont("Monospace", 9))
            self.txt_light_log.setPlaceholderText("Tail-light transitions (Phone <-> Sim) will appear here...")
            self.txt_light_log.setStyleSheet("""
                QPlainTextEdit {
                    background-color: #121212;
                    color: #CFD8DC;
                    border: 1px solid #2D2D2D;
                    border-radius: 6px;
                    padding: 4px;
                }
            """)
            radar_box.addWidget(self.txt_light_log)
            main_layout.addWidget(radar_frame)

            # --- 6. Device Connectivity & Dropout Simulation (ATT-3179 / REQ-TOOL-004) ---
            conn_frame = QFrame()
            conn_frame.setStyleSheet("""
                QFrame {
                    background-color: #1A1A1A;
                    border: 1px solid #2D2D2D;
                    border-radius: 10px;
                }
            """)
            conn_box = QVBoxLayout(conn_frame)
            conn_box.setSpacing(8)
            conn_box.setContentsMargins(14, 10, 14, 10)

            lbl_conn_header = QLabel("DEVICE CONNECTIVITY & DROPOUT SIMULATION")
            lbl_conn_header.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            lbl_conn_header.setStyleSheet("color: #888888; border: none; background: transparent;")
            conn_box.addWidget(lbl_conn_header)

            conn_row = QHBoxLayout()
            conn_row.setSpacing(14)

            # HRM Kill/Revive
            box_hrm = QHBoxLayout()
            self.lbl_status_hrm_badge = QLabel("● ATT-HRM Active")
            self.lbl_status_hrm_badge.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.lbl_status_hrm_badge.setStyleSheet("color: #03DAC6; border: none; background: transparent;")
            self.btn_toggle_hr = QPushButton("Kill HR")
            self.btn_toggle_hr.setFixedHeight(28)
            self.btn_toggle_hr.clicked.connect(self.on_toggle_hr_clicked)
            box_hrm.addWidget(self.lbl_status_hrm_badge)
            box_hrm.addWidget(self.btn_toggle_hr)
            conn_row.addLayout(box_hrm)

            conn_row.addSpacing(10)

            # Power Meter Kill/Revive
            box_pwr = QHBoxLayout()
            self.lbl_status_pwr_badge = QLabel("● ATT-Pwr Active")
            self.lbl_status_pwr_badge.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.lbl_status_pwr_badge.setStyleSheet("color: #BB86FC; border: none; background: transparent;")
            self.btn_toggle_pwr = QPushButton("Kill Power")
            self.btn_toggle_pwr.setFixedHeight(28)
            self.btn_toggle_pwr.clicked.connect(self.on_toggle_pwr_clicked)
            box_pwr.addWidget(self.lbl_status_pwr_badge)
            box_pwr.addWidget(self.btn_toggle_pwr)
            conn_row.addLayout(box_pwr)

            conn_row.addSpacing(10)

            # GPS Kill/Revive
            box_gps = QHBoxLayout()
            self.lbl_status_gps_badge = QLabel("● GPS Active")
            self.lbl_status_gps_badge.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.lbl_status_gps_badge.setStyleSheet("color: #03DAC6; border: none; background: transparent;")
            self.btn_toggle_gps = QPushButton("Kill GPS")
            self.btn_toggle_gps.setFixedHeight(28)
            self.btn_toggle_gps.clicked.connect(self.on_toggle_gps_clicked)
            box_gps.addWidget(self.lbl_status_gps_badge)
            box_gps.addWidget(self.btn_toggle_gps)
            conn_row.addLayout(box_gps)

            conn_row.addSpacing(10)

            # Radar Kill/Revive (ATT-6677)
            box_radar = QHBoxLayout()
            self.lbl_status_radar_badge = QLabel("● Radar Active")
            self.lbl_status_radar_badge.setFont(QFont("Inter", 10, QFont.Weight.Bold))
            self.lbl_status_radar_badge.setStyleSheet("color: #FFA726; border: none; background: transparent;")
            self.btn_toggle_radar = QPushButton("Kill Radar")
            self.btn_toggle_radar.setFixedHeight(28)
            self.btn_toggle_radar.clicked.connect(self.on_toggle_radar_clicked)
            box_radar.addWidget(self.lbl_status_radar_badge)
            box_radar.addWidget(self.btn_toggle_radar)
            conn_row.addLayout(box_radar)

            conn_box.addLayout(conn_row)
            main_layout.addWidget(conn_frame)

            # --- 7. Status Footer ---
            status_layout = QHBoxLayout()
            adb_text = f"ADB: {self.gps.device_serial}" if self.gps.enabled and self.gps.device_serial else "ADB: Inactive"
            ble_text = "BLE: Advertising (ATT-Pwr + ATT-HRM)" if self.ble.is_advertising else "BLE: Standby"

            self.lbl_status_adb = QLabel(f"● {adb_text}")
            self.lbl_status_adb.setStyleSheet("color: #03DAC6; font-size: 11px;")
            self.lbl_status_ble = QLabel(f"● {ble_text}")
            self.lbl_status_ble.setStyleSheet("color: #BB86FC; font-size: 11px;")

            status_layout.addWidget(self.lbl_status_adb)
            status_layout.addSpacing(20)
            status_layout.addWidget(self.lbl_status_ble)
            status_layout.addStretch()
            main_layout.addLayout(status_layout)

        def _create_card(self, title: str, init_val: str, unit: str, color: str) -> Tuple[QWidget, QLabel]:
            card = QWidget()
            card.setStyleSheet("""
                QWidget {
                    background-color: #222222;
                    border: 1px solid #333333;
                    border-radius: 8px;
                }
            """)
            layout = QVBoxLayout(card)
            layout.setContentsMargins(12, 10, 12, 10)
            layout.setSpacing(4)

            lbl_title = QLabel(title)
            lbl_title.setFont(QFont("Inter", 9, QFont.Weight.Bold))
            lbl_title.setStyleSheet("color: #999999; border: none; background: transparent;")

            val_box = QHBoxLayout()
            lbl_val = QLabel(init_val)
            lbl_val.setFont(QFont("Monospace", 22, QFont.Weight.Bold))
            lbl_val.setStyleSheet(f"color: {color}; border: none; background: transparent;")

            lbl_unit = QLabel(unit)
            lbl_unit.setFont(QFont("Inter", 10))
            lbl_unit.setStyleSheet("color: #777777; border: none; background: transparent; padding-top: 8px;")

            val_box.addWidget(lbl_val)
            val_box.addWidget(lbl_unit)
            val_box.addStretch()

            layout.addWidget(lbl_title)
            layout.addLayout(val_box)
            return card, lbl_val

        def apply_theme(self):
            self.setStyleSheet("""
                QMainWindow {
                    background-color: #121212;
                }
                QLabel {
                    color: #E0E0E0;
                }
                QPushButton {
                    background-color: #2A2A2A;
                    color: #FFFFFF;
                    border: 1px solid #444444;
                    border-radius: 6px;
                    padding: 6px 14px;
                    font-weight: 600;
                }
                QPushButton:hover {
                    background-color: #383838;
                    border-color: #555555;
                }
                QPushButton:disabled {
                    background-color: #1C1C1C;
                    color: #666666;
                    border: 1px solid #2A2A2A;
                }
                QComboBox {
                    background-color: #2A2A2A;
                    color: #FFFFFF;
                    border: 1px solid #444444;
                    border-radius: 6px;
                    padding: 4px 10px;
                }
                QComboBox:disabled {
                    background-color: #1C1C1C;
                    color: #666666;
                    border: 1px solid #2A2A2A;
                }
                QSlider::groove:horizontal {
                    height: 6px;
                    background: #2D2D2D;
                    border-radius: 3px;
                }
                QSlider::sub-page:horizontal {
                    background: #BB86FC;
                    border-radius: 3px;
                }
                QSlider::handle:horizontal {
                    background: #FFFFFF;
                    width: 16px;
                    margin-top: -5px;
                    margin-bottom: -5px;
                    border-radius: 8px;
                }
            """)

        def choose_file(self):
            fname, _ = QFileDialog.getOpenFileName(self, "Open TCX Workout", os.path.dirname(self.file_path), "TCX Files (*.tcx)")
            if fname:
                try:
                    if self.engine is not None:
                        self.engine.stop()
                    points = TcxParser.parse_file(fname)
                    self.file_path = fname
                    self.lbl_file.setText(f"Activity: {os.path.basename(fname)}")
                    self.engine = ReplayEngine(points, on_update=self.on_engine_update, gps=self.gps)
                    self.gps.reset_epoch(self.engine.current_point.time_sec)
                    self.lbl_time_total.setText(format_duration(self.engine.total_duration_sec))
                    self.btn_play_pause.setText("Play")
                    self.btn_play_pause.setStyleSheet("background-color: #BB86FC; color: #000000; border-radius: 6px;")
                    self.on_engine_update(self.engine.current_point)
                except Exception as e:
                    self.lbl_file.setText(f"Error: {e}")

        def toggle_play_pause(self):
            if self.engine.status == "PLAYING":
                self.engine.pause()
                self.btn_play_pause.setText("Play")
                self.btn_play_pause.setStyleSheet("background-color: #BB86FC; color: #000000; border-radius: 6px;")
            else:
                self.engine.play()
                self.btn_play_pause.setText("Pause")
                self.btn_play_pause.setStyleSheet("background-color: #03DAC6; color: #000000; border-radius: 6px;")

        def on_speed_changed(self, idx: int):
            multipliers = [1.0, 2.0, 5.0, 10.0]
            if 0 <= idx < len(multipliers):
                self.engine.set_speed(multipliers[idx])

        def on_slider_moved(self, val: int):
            ratio = val / 1000.0
            self.engine.seek_ratio(ratio)
            self.gps.reset_epoch(self.engine.current_point.time_sec)

        def on_timer_tick(self):
            self.tick_counter += 1
            if self.tick_counter % 2 == 0:
                self._update_radar_ui()
            # Step engine at 1 Hz intervals (or scaled by multiplier)
            if self.engine.status == "PLAYING" and self.tick_counter % 10 == 0:
                self.engine.step()
                if self.engine.status != "PLAYING":
                    self.btn_play_pause.setText("Play")
                    self.btn_play_pause.setStyleSheet("background-color: #BB86FC; color: #000000; border-radius: 6px;")

        def on_engine_update(self, pt: TcxPoint):
            if self.trigger_mgr:
                self.trigger_mgr.evaluate(pt.time_sec)
                self._update_connectivity_ui()

            # Update gauges
            self.val_power.setText(str(pt.watts))
            self.val_cadence.setText(str(pt.cadence))
            self.val_hr.setText(str(pt.hr))
            speed_kmh = pt.speed_mps * 3.6
            self.val_speed.setText(f"{speed_kmh:.1f}")
            self.val_dist.setText(f"{pt.dist / 1000.0:.2f}")
            self.val_ele.setText(f"{int(round(pt.ele))}")

            # Update timeline
            self.lbl_time_cur.setText(format_duration(pt.time_sec))
            ratio = self.engine.progress_ratio
            self.slider.blockSignals(True)
            self.slider.setValue(int(ratio * 1000))
            self.slider.blockSignals(False)

            # Dispatch to BLE and ADB
            self.ble.update_telemetry(pt.watts, pt.cadence, pt.hr)
            self.gps.inject_location(pt.lat, pt.lon, pt.ele, pt.speed_mps, pt.bearing, time_sec=pt.time_sec)

            self._update_hrv_ui()
            self._update_radar_ui()

        def _update_battery_label_color(self, label: QLabel, level: int):
            if level <= 5:
                color = "#CF6679"  # Critical red
            elif level <= 20:
                color = "#FFA726"  # Warning amber
            else:
                color = "#BB86FC"  # Normal accent purple
            label.setStyleSheet(f"border: none; background: transparent; color: {color};")

        def on_hr_battery_slider_changed(self, val: int):
            self.lbl_hr_battery_val.setText(f"{val}%")
            self._update_battery_label_color(self.lbl_hr_battery_val, val)
            self.ble.set_hr_battery(val)

        def on_pwr_battery_slider_changed(self, val: int):
            self.lbl_pwr_battery_val.setText(f"{val}%")
            self._update_battery_label_color(self.lbl_pwr_battery_val, val)
            self.ble.set_power_battery(val)

        def set_hr_battery_preset(self, val: int):
            self.slider_hr_battery.setValue(val)

        def set_pwr_battery_preset(self, val: int):
            self.slider_pwr_battery.setValue(val)

        def on_hrv_regime_changed(self, idx: int):
            modes = ['auto', 'aerobic', 'threshold', 'anaerobic']
            if 0 <= idx < len(modes):
                self.ble.set_hrv_mode(modes[idx])
                self._update_hrv_ui()

        def on_toggle_radar_loop(self):
            if self.ble.radar_engine and self.ble.spawn_radar_preset('l'):
                active = getattr(self.ble.radar_engine, 'country_loop_active', False)
                self.btn_radar_loop.setStyleSheet("background-color: #03DAC6; color: #000;" if active else "")

        def _update_hrv_ui(self):
            self.lbl_hrv_rmssd_val.setText(f"{self.ble.current_hrv_rmssd:.1f} ms")
            self.lbl_hrv_a1_val.setText(f"{self.ble.current_hrv_a1:.2f}")

        def on_radar_profile_changed(self, idx: int):
            if 0 <= idx < len(RADAR_PROFILE_ORDER):
                self.ble.set_radar_profile(RADAR_PROFILE_ORDER[idx])
                self._update_radar_ui()

        def on_sim_light_mode_clicked(self, mode_byte: int):
            self.ble.set_simulator_light_mode(mode_byte)

        def _apply_radar_profile_capabilities(self):
            """Applies capability-based enable/disable gating across radar profile UI controls."""
            profile_cfg = RADAR_PROFILES[self.ble.radar_profile]
            radar_active = bool(self.ble.enable_radar and self.ble.radar_engine)
            self.combo_radar_profile.setEnabled(radar_active)
            self.lbl_stvzo_badge.setVisible(radar_active and bool(profile_cfg["is_stvzo"]))

            for preset_key, btn, base_tip in self._traffic_preset_buttons:
                allowed = radar_active and (preset_key in profile_cfg["allowed_traffic_presets"])
                btn.setEnabled(allowed)
                if not radar_active:
                    btn.setToolTip("Disabled: Radar simulation is turned off (--no-radar)")
                elif not allowed:
                    btn.setToolTip(f"{base_tip} — disabled on {profile_cfg['display_name']} (V1-only)")
                else:
                    btn.setToolTip(base_tip)

            for mode_byte, btn in self._light_mode_buttons:
                allowed = radar_active and (mode_byte in profile_cfg["allowed_light_modes"])
                btn.setEnabled(allowed)
                if not radar_active:
                    btn.setToolTip("Disabled: Radar simulation is turned off (--no-radar)")
                elif not profile_cfg["has_light_control"]:
                    btn.setToolTip(f"Disabled on {profile_cfg['display_name']} (Radar-only hardware has no tail light)")
                elif not allowed:
                    btn.setToolTip(f"Disabled on {profile_cfg['display_name']} (StVZO permits Off and Solid only)")
                else:
                    btn.setToolTip(f"Set tail light to {format_light_mode_display(mode_byte)}")

        def _apply_tail_light_indicator_style(self):
            profile_cfg = RADAR_PROFILES[self.ble.radar_profile]
            if not self.ble.enable_radar or not self.ble.radar_engine:
                self.lbl_tail_light_orb.setStyleSheet(
                    "background-color: #37474F; border: 2px solid #546E7A; border-radius: 13px;"
                )
                self.lbl_tail_light_mode.setText("RADAR DISABLED")
                self.lbl_tail_light_mode.setStyleSheet("color: #90A4AE; border: none; background: transparent;")
                return
            if not profile_cfg["has_light_control"]:
                self.lbl_tail_light_orb.setStyleSheet(
                    "background-color: #37474F; border: 2px solid #546E7A; border-radius: 13px;"
                )
                self.lbl_tail_light_mode.setText("RADAR ONLY (No Light)")
                self.lbl_tail_light_mode.setStyleSheet("color: #90A4AE; border: none; background: transparent;")
                return

            mode = self.ble.radar_engine.light_mode
            base_color = LIGHT_MODE_DISPLAY_COLORS.get(mode, "#FFA726")
            if mode in LIGHT_MODE_FLASH_MODES and not self._flash_on:
                orb_color = "#3A2A10"
                border_color = base_color
            else:
                orb_color = base_color
                border_color = "#FFFFFF" if mode != 0x00 else "#607D8B"

            self.lbl_tail_light_orb.setStyleSheet(
                f"background-color: {orb_color}; border: 2px solid {border_color}; border-radius: 13px;"
            )
            self.lbl_tail_light_mode.setText(format_light_mode_with_hex(mode))
            self.lbl_tail_light_mode.setStyleSheet(f"color: {base_color}; border: none; background: transparent;")

        def _update_radar_ui(self):
            profile_cfg = RADAR_PROFILES[self.ble.radar_profile]
            self._apply_radar_profile_capabilities()

            if not self.ble.enable_radar or not self.ble.radar_engine:
                self.lbl_radar_status.setText("RADAR DISABLED")
                self.lbl_radar_status.setStyleSheet("color: #888888; font-size: 11px;")
                self.lbl_radar_dist.setText("-- m")
                self.lbl_radar_light_badge.setText("● Light: DISABLED")
                self.btn_radar_loop.setStyleSheet("")
                for _, btn in self._light_mode_buttons:
                    btn.setStyleSheet("")
                self._apply_tail_light_indicator_style()
                return

            eng = self.ble.radar_engine
            active = [t for t in eng.targets if t.range_m > 0]
            if not active:
                self.lbl_radar_status.setText("ALL CLEAR (0 targets)")
                self.lbl_radar_status.setStyleSheet("color: #03DAC6; font-size: 11px;")
                self.lbl_radar_dist.setText("-- m")
            else:
                closest = min(t.range_m for t in active)
                is_close_pass = bool(
                    profile_cfg["supports_v2"]
                    and any(abs(t.lateral_m) < 1.5 and t.range_m < 15.0 for t in active)
                )
                color = "#CF6679" if is_close_pass or closest < 20.0 else "#FFA726"
                txt = f"{len(active)} VEHICLE{'S' if len(active) > 1 else ''} APPROACHING"
                if is_close_pass:
                    txt += " [CLOSE PASS!]"
                self.lbl_radar_status.setText(txt)
                self.lbl_radar_status.setStyleSheet(f"color: {color}; font-size: 11px; font-weight: bold;")
                self.lbl_radar_dist.setText(f"{closest:.1f} m")

            if not profile_cfg["has_light_control"]:
                self.lbl_radar_light_badge.setText("● Light: N/A (RVR315)")
                for _, btn in self._light_mode_buttons:
                    btn.setStyleSheet("")
            else:
                mode_name = RadarLightMode.name_of(eng.light_mode) if RadarLightMode else f"0x{eng.light_mode:02X}"
                self.lbl_radar_light_badge.setText(f"● Light: {mode_name} (0x{eng.light_mode:02X})")
                for mode_byte, btn in self._light_mode_buttons:
                    allowed = mode_byte in profile_cfg["allowed_light_modes"]
                    if allowed and eng.light_mode == mode_byte:
                        btn_color = LIGHT_MODE_DISPLAY_COLORS.get(mode_byte, "#FFA726")
                        btn.setStyleSheet(
                            f"background-color: {btn_color}; color: #000000; border: 1px solid #FFFFFF; font-weight: bold;"
                        )
                    else:
                        btn.setStyleSheet("")

            self._apply_tail_light_indicator_style()

        def _update_connectivity_ui(self):
            if self.ble.is_hr_killed:
                self.lbl_status_hrm_badge.setText("■ ATT-HRM Killed")
                self.lbl_status_hrm_badge.setStyleSheet("color: #CF6679; border: none; background: transparent;")
                self.btn_toggle_hr.setText("Revive HR")
                self.btn_toggle_hr.setStyleSheet("background-color: #CF6679; color: #000000; font-weight: bold;")
            else:
                self.lbl_status_hrm_badge.setText("● ATT-HRM Active")
                self.lbl_status_hrm_badge.setStyleSheet("color: #03DAC6; border: none; background: transparent;")
                self.btn_toggle_hr.setText("Kill HR")
                self.btn_toggle_hr.setStyleSheet("background-color: #2A2A2A; color: #FFFFFF;")

            if self.ble.is_power_killed:
                self.lbl_status_pwr_badge.setText("■ ATT-Pwr Killed")
                self.lbl_status_pwr_badge.setStyleSheet("color: #CF6679; border: none; background: transparent;")
                self.btn_toggle_pwr.setText("Revive Power")
                self.btn_toggle_pwr.setStyleSheet("background-color: #CF6679; color: #000000; font-weight: bold;")
            else:
                self.lbl_status_pwr_badge.setText("● ATT-Pwr Active")
                self.lbl_status_pwr_badge.setStyleSheet("color: #BB86FC; border: none; background: transparent;")
                self.btn_toggle_pwr.setText("Kill Power")
                self.btn_toggle_pwr.setStyleSheet("background-color: #2A2A2A; color: #FFFFFF;")

            if self.gps.is_killed:
                self.lbl_status_gps_badge.setText("■ GPS Suppressed")
                self.lbl_status_gps_badge.setStyleSheet("color: #CF6679; border: none; background: transparent;")
                self.btn_toggle_gps.setText("Revive GPS")
                self.btn_toggle_gps.setStyleSheet("background-color: #CF6679; color: #000000; font-weight: bold;")
            else:
                self.lbl_status_gps_badge.setText("● GPS Active")
                self.lbl_status_gps_badge.setStyleSheet("color: #03DAC6; border: none; background: transparent;")
                self.btn_toggle_gps.setText("Kill GPS")
                self.btn_toggle_gps.setStyleSheet("background-color: #2A2A2A; color: #FFFFFF;")

            if self.ble.is_radar_killed:
                self.lbl_status_radar_badge.setText("■ Radar Killed")
                self.lbl_status_radar_badge.setStyleSheet("color: #CF6679; border: none; background: transparent;")
                self.btn_toggle_radar.setText("Revive Radar")
                self.btn_toggle_radar.setStyleSheet("background-color: #CF6679; color: #000000; font-weight: bold;")
            else:
                self.lbl_status_radar_badge.setText("● Radar Active")
                self.lbl_status_radar_badge.setStyleSheet("color: #FFA726; border: none; background: transparent;")
                self.btn_toggle_radar.setText("Kill Radar")
                self.btn_toggle_radar.setStyleSheet("background-color: #2A2A2A; color: #FFFFFF;")

        def on_toggle_hr_clicked(self):
            self.ble.toggle_hr()
            self._update_connectivity_ui()

        def on_toggle_pwr_clicked(self):
            self.ble.toggle_power()
            self._update_connectivity_ui()

        def on_toggle_gps_clicked(self):
            self.gps.toggle()
            self._update_connectivity_ui()

        def on_toggle_radar_clicked(self):
            self.ble.toggle_radar()
            self._update_connectivity_ui()


# ==============================================================================
# 7. Headless CLI Runner
# ==============================================================================

class TerminalKeyReader:
    """Non-blocking single-keypress reader for interactive terminal sessions."""

    def __init__(self):
        self.old_settings = None
        if HAS_TERMIOS and sys.stdin.isatty():
            try:
                self.old_settings = termios.tcgetattr(sys.stdin)
                tty.setcbreak(sys.stdin.fileno())
            except Exception:
                self.old_settings = None

    def restore(self):
        if self.old_settings is not None:
            try:
                termios.tcsetattr(sys.stdin, termios.TCSADRAIN, self.old_settings)
            except Exception:
                pass
            self.old_settings = None

    def poll_key(self) -> Optional[str]:
        if not HAS_TERMIOS or not sys.stdin.isatty():
            return None
        try:
            rlist, _, _ = select.select([sys.stdin], [], [], 0)
            if rlist:
                return sys.stdin.read(1)
        except Exception:
            return None
        return None


def emit_headless_light_event(mode_byte: int, source: str = "Phone", was_clamped: bool = False,
                              timestamp_str: Optional[str] = None, stream=None) -> str:
    """Formats and writes a timestamped light-mode change event line to stdout (or provided stream)."""
    ts = timestamp_str if timestamp_str is not None else time.strftime("%H:%M:%S")
    line = format_light_event_line(ts, source, mode_byte, was_clamped=was_clamped)
    out = stream if stream is not None else sys.stdout
    out.write(f"\n[LIGHT] {line}\n")
    out.flush()
    return line


def run_headless_cli(engine: ReplayEngine, ble: BleReplayServer, gps: AdbGpsInjector, trigger_mgr: Optional[ScheduledTriggerManager] = None):
    """Runs interactive terminal dashboard for headless execution."""
    key_reader = TerminalKeyReader()
    atexit.register(key_reader.restore)

    profile_cfg = RADAR_PROFILES[ble.radar_profile]
    print("\n" + "=" * 70)
    print("  aTrainingTracker - Headless TCX Workout Replay Simulator")
    print("=" * 70)
    print(f"Points: {len(engine.points)} | Duration: {format_duration(engine.total_duration_sec)} | Distance: {engine.total_distance_m / 1000.0:.2f} km")
    print(f"BLE Sensors: ATT-HRM Battery: {ble.hr_battery}% | ATT-Pwr Battery: {ble.power_battery}% | Radar: {profile_cfg['display_name']}")
    print("Hotkeys: [Space] Play/Pause | [s] Stop | [1,2,5,0] Speed | [h] Toggle HR | [p] Toggle Power | [g] Toggle GPS | [r] Toggle Radar")
    print("         [a] HRV Regime | [e,m,x,j] HRV Artifacts | [c,f,t,k,l,0,w] Radar Presets | [v] Cycle Light Mode | [q] Quit\n")

    def on_light_changed(mode_byte: int, source: str = "Phone", was_clamped: bool = False):
        ts = ble.light_transition_history[-1]["timestamp"] if ble.light_transition_history else None
        emit_headless_light_event(mode_byte, source=source, was_clamped=was_clamped, timestamp_str=ts)

    ble.on_light_mode_changed = on_light_changed

    def on_update(pt: TcxPoint):
        if trigger_mgr:
            trigger_mgr.evaluate(pt.time_sec)
        ble.update_telemetry(pt.watts, pt.cadence, pt.hr)
        gps.inject_location(pt.lat, pt.lon, pt.ele, pt.speed_mps, pt.bearing, time_sec=pt.time_sec)

    engine.gps = gps
    engine.on_update = on_update
    gps.reset_epoch(engine.current_point.time_sec)
    engine.play()

    try:
        while True:
            t_start = time.time()
            k = key_reader.poll_key()
            if k:
                if k == ' ':
                    if engine.status == "PLAYING":
                        engine.pause()
                    else:
                        engine.play()
                elif k == 's':
                    engine.stop()
                    gps.reset_epoch(engine.current_point.time_sec)
                elif k == '1':
                    engine.set_speed(1.0)
                elif k == '2':
                    engine.set_speed(2.0)
                elif k == '5':
                    engine.set_speed(5.0)
                elif k == '0':
                    engine.set_speed(10.0)
                elif k in ('h', 'H'):
                    st = ble.toggle_hr()
                    print(f"\n[*] Hotkey: ATT-HRM {'KILLED' if st else 'REVIVED'}")
                elif k in ('p', 'P'):
                    st = ble.toggle_power()
                    print(f"\n[*] Hotkey: ATT-Pwr {'KILLED' if st else 'REVIVED'}")
                elif k in ('g', 'G'):
                    st = gps.toggle()
                    print(f"\n[*] Hotkey: GPS {'KILLED' if st else 'REVIVED'}")
                elif k in ('r', 'R'):
                    st = ble.toggle_radar()
                    print(f"\n[*] Hotkey: Radar {'KILLED' if st else 'REVIVED'}")
                elif k in ('a', 'A'):
                    regimes = ['auto', 'aerobic', 'threshold', 'anaerobic']
                    cur_idx = regimes.index(ble.hrv_regime) if ble.hrv_regime in regimes else 0
                    next_reg = regimes[(cur_idx + 1) % len(regimes)]
                    ble.set_hrv_mode(next_reg)
                    print(f"\n[*] Hotkey: HRV Mode -> {next_reg}")
                elif k == 'e':
                    ble.inject_hrv_artifact('ectopic')
                    print("\n[*] Hotkey: Injected Ectopic PVC Pair")
                elif k == 'm':
                    ble.inject_hrv_artifact('missed')
                    print("\n[*] Hotkey: Injected Missed Beat")
                elif k == 'x':
                    ble.inject_hrv_artifact('extra')
                    print("\n[*] Hotkey: Injected Extra Beat")
                elif k in ('j', 'J'):
                    ble.inject_hrv_artifact('gap')
                    print("\n[*] Hotkey: Injected RF Gap (3s)")
                elif k in ('v', 'V') and ble.radar_engine:
                    allowed_modes = list(RADAR_PROFILES[ble.radar_profile]["allowed_light_modes"])
                    if not allowed_modes:
                        print(f"\n[!] Tail light unsupported on {RADAR_PROFILES[ble.radar_profile]['display_name']}")
                    else:
                        cur_mode = ble.radar_engine.light_mode
                        idx = allowed_modes.index(cur_mode) if cur_mode in allowed_modes else -1
                        next_mode = allowed_modes[(idx + 1) % len(allowed_modes)]
                        ble.set_simulator_light_mode(next_mode)
                elif k in ('c', 'f', 't', 'k', 'l', '0', 'w') and ble.radar_engine:
                    if k == 'w':
                        ble.radar_engine.trigger_watchdog_starvation(4.5)
                    else:
                        preset_key = 'p' if k == 'k' else k
                        if not ble.spawn_radar_preset(preset_key):
                            print(f"\n[!] Radar preset '{preset_key}' disabled on {RADAR_PROFILES[ble.radar_profile]['display_name']} (requires RearVue 820 V2)")
                elif k in ('q', 'Q', '\x03'):
                    break

            if engine.status == "PLAYING":
                engine.step()

            pt = engine.current_point
            bar_len = 16
            filled = int(round(engine.progress_ratio * bar_len))
            bar = "[" + "#" * filled + "-" * (bar_len - filled) + "]"
            hr_s = "OFF" if ble.is_hr_killed else "ON"
            pwr_s = "OFF" if ble.is_power_killed else "ON"
            gps_s = "OFF" if gps.is_killed else "ON"

            hrv_str = ""
            if ble.enable_rr:
                hrv_str = f" | HRV:{ble.hrv_mode} (a1={ble.current_hrv_a1:.2f})"

            radar_str = ""
            if ble.enable_radar and ble.radar_engine:
                eng = ble.radar_engine
                active = [t for t in eng.targets if t.range_m > 0]
                closest = f"{min(t.range_m for t in active):.0f}m" if active else "--"
                light_n = RadarLightMode.name_of(eng.light_mode) if RadarLightMode else str(eng.light_mode)
                r_s = "OFF" if ble.is_radar_killed else "ON"
                radar_str = f" | Rdr:{len(active)}tgt({closest},{light_n},{r_s})"

            sys.stdout.write(
                f"\r{bar} {format_duration(pt.time_sec)} | "
                f"Pwr:{pt.watts:3d}W ({pwr_s}) | Cad:{pt.cadence:2d} | HR:{pt.hr:3d} ({hr_s}){hrv_str}{radar_str} | "
                f"GPS:{gps_s} | {engine.status} ({engine.speed_multiplier:.0f}x)   "
            )
            sys.stdout.flush()

            elapsed = time.time() - t_start
            time.sleep(max(0.01, 1.0 - elapsed))
    finally:
        key_reader.restore()
        print("\n\nSimulation stopped cleanly.")


# ==============================================================================
# 8. Main Entrypoint & Argument Dispatcher
# ==============================================================================

def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Synchronized TCX Workout Replay & Telemetry Simulator")
    parser.add_argument("tcx_file", nargs="?", default="device_testing/sample_workout.tcx", help="Path to TCX workout activity")
    parser.add_argument("--headless", "--cli", action="store_true", help="Run in headless terminal mode without GUI")
    parser.add_argument("--no-ble", action="store_true", help="Disable BlueZ BLE GATT peripheral advertising")
    parser.add_argument("--no-gps", action="store_true", help="Disable ADB mock GPS coordinate injection")
    parser.add_argument("--cleanup", action="store_true", help="Remove any lingering ADB mock location test providers (gps, network, fused) and exit")
    parser.add_argument("--device", "--serial", dest="device", help="Target ADB device serial number")
    parser.add_argument("--agent", action="store_true", help="Enforce autonomous agent mode (strictly prohibits targeting physical phone)")
    parser.add_argument("--speed", type=float, default=1.0, help="Initial playback speed multiplier")
    parser.add_argument("--hr-battery", type=int, default=100, help="Initial Heart Rate sensor battery percentage (0-100, default 100)")
    parser.add_argument("--power-battery", type=int, default=100, help="Initial Cycling Power sensor battery percentage (0-100, default 100)")
    parser.add_argument("--kill-hr-at", type=float, help="Automatically kill Heart Rate sensor at given workout elapsed seconds")
    parser.add_argument("--revive-hr-at", type=float, help="Automatically revive Heart Rate sensor at given workout elapsed seconds")
    parser.add_argument("--kill-power-at", type=float, help="Automatically kill Cycling Power sensor at given workout elapsed seconds")
    parser.add_argument("--revive-power-at", type=float, help="Automatically revive Cycling Power sensor at given workout elapsed seconds")
    parser.add_argument("--kill-gps-at", type=float, help="Automatically kill GPS location injection at given workout elapsed seconds")
    parser.add_argument("--revive-gps-at", type=float, help="Automatically revive GPS location injection at given workout elapsed seconds")
    parser.add_argument("--kill-radar-at", type=float, help="Automatically kill Garmin Varia Radar simulation at given workout elapsed seconds")
    parser.add_argument("--revive-radar-at", type=float, help="Automatically revive Garmin Varia Radar simulation at given workout elapsed seconds")
    parser.add_argument("--speed-injection", action=argparse.BooleanOptionalAction, default=True, help="Inject recorded/computed speed into ADB mock location providers (default True, falls back automatically on stock AOSP)")
    parser.add_argument("--no-rr", action="store_true", help="Disable Beat-to-Beat RR-Interval packing in BLE HR stream (emits legacy flags=0x00)")
    parser.add_argument("--no-radar", action="store_true", help="Disable Garmin Varia BLE Radar peripheral simulation")
    parser.add_argument("--radar", action="store_true", default=True, help="Enable Garmin Varia BLE Radar peripheral simulation (default True)")
    parser.add_argument("--radar-profile", choices=list(RADAR_PROFILE_ORDER), default="rtl515", help="Garmin Varia hardware profile (default rtl515)")
    parser.add_argument("--hrv-regime", choices=["auto", "aerobic", "threshold", "anaerobic"], default="auto", help="Initial HRV synthesis regime (default auto)")
    return parser


def main():
    parser = build_arg_parser()
    args = parser.parse_args()

    if args.cleanup:
        ok = AdbGpsInjector.cleanup_device_providers(device_serial=args.device)
        if ok:
            print("[*] Cleaned up ADB mock location test providers (gps, network, fused).")
            sys.exit(0)
        else:
            print("[!] Error: No connected ADB device found to clean up test providers.", file=sys.stderr)
            sys.exit(1)

    # Determine if running GUI or Headless mode
    is_gui = not (args.headless or not HAS_PYQT6 or not os.environ.get("DISPLAY"))

    # When running in GUI mode, initialize QApplication as the root desktop action
    # to ensure platform windowing/GTK initialization happens before background threads.
    app = None
    if is_gui:
        app = QApplication(sys.argv)

    # Resolve TCX file with tilde expansion
    tcx_path = os.path.abspath(os.path.expanduser(args.tcx_file))

    if not os.path.isfile(tcx_path):
        print(f"Error: Specified TCX file not found: {tcx_path}", file=sys.stderr)
        sys.exit(1)

    print(f"[*] Parsing TCX activity: {tcx_path}...")
    points = TcxParser.parse_file(tcx_path)
    print(f"[*] Loaded {len(points)} trackpoints ({points[-1].dist / 1000.0:.2f} km, {format_duration(points[-1].time_sec)}).")

    # Rule 30 Host Pre-Flight Self-Diagnostics
    print("[*] Running Rule 30 Host Pre-Flight Diagnostics...")
    report = HostPreFlightDiagnostics.run_all(target_device=args.device, agent_mode=args.agent)
    if report.bt_ok:
        print(f"  [OK] Bluetooth: {report.bt_message}")
    else:
        print(f"  [!] Bluetooth Warning: {report.bt_message}")
        for adv in report.bt_advice:
            print(f"      -> {adv}")

    if report.adb_ok:
        print(f"  [OK] ADB Location: {report.adb_message}")
    else:
        print(f"  [!] ADB Warning: {report.adb_message}")
        for adv in report.adb_advice:
            print(f"      -> {adv}")

    target_device = args.device or report.device_serial

    # Initialize subsystems
    ble_server = BleReplayServer(
        enabled=not args.no_ble,
        hr_battery=args.hr_battery,
        power_battery=args.power_battery,
        enable_rr=not args.no_rr,
        enable_radar=not args.no_radar,
        hrv_regime=args.hrv_regime,
        radar_profile=args.radar_profile,
    )
    ble_server.start()

    gps_injector = AdbGpsInjector(enabled=not args.no_gps, device_serial=target_device, agent_mode=args.agent, speed_injection=args.speed_injection)
    gps_injector.setup()

    trigger_mgr = ScheduledTriggerManager(
        ble=ble_server, gps=gps_injector,
        kill_hr_at=args.kill_hr_at, revive_hr_at=args.revive_hr_at,
        kill_power_at=args.kill_power_at, revive_power_at=args.revive_power_at,
        kill_gps_at=args.kill_gps_at, revive_gps_at=args.revive_gps_at,
        kill_radar_at=args.kill_radar_at, revive_radar_at=args.revive_radar_at
    )

    # Clean exit teardown registration
    def cleanup():
        print("\n[*] Releasing test providers and terminating BLE GATT server...")
        gps_injector.teardown()
        ble_server.stop()

    atexit.register(cleanup)
    signal.signal(signal.SIGINT, lambda s, f: sys.exit(0))
    signal.signal(signal.SIGTERM, lambda s, f: sys.exit(0))

    engine = ReplayEngine(points, gps=gps_injector)
    engine.set_speed(args.speed)

    # Dispatch to GUI or Headless
    if is_gui:
        window = ReplayGuiWindow(tcx_path, engine, ble_server, gps_injector, trigger_mgr=trigger_mgr)
        window.show()
        sys.exit(app.exec())
    else:
        if not args.headless and not HAS_PYQT6:
            print("[*] PyQt6 not found in environment. Defaulting to headless CLI mode.")
        run_headless_cli(engine, ble_server, gps_injector, trigger_mgr=trigger_mgr)


if __name__ == "__main__":
    main()
