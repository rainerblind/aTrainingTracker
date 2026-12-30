#!/usr/bin/env python3
"""
BLE Cycling Rearview Radar Simulator for aTrainingTracker
Emulates a Garmin Varia Radar BLE peripheral (UUID 6a4e3200-667b-11e3-949a-0800200c9a66) with:
- High-Resolution 2D V2 Target Stream (UUID 6a4e3204-667b-11e3-949a-0800200c9a66)
- Legacy V1 Target Stream (UUID 6a4e3203-667b-11e3-949a-0800200c9a66)
- Bidirectional Tail Light Control (UUID 6a4e3202-667b-11e3-949a-0800200c9a66)
- Battery Service (UUID 0x180F) with Battery Level (0x2A19)
- Device Information (UUID 0x180A) with Model Number (0x2A24) & Manufacturer Name (0x2A29)

Requirement: REQ-SIM-002 (REQ-SIM-002.1..5)
Tests: TST-SIM-002 (TST-SIM-002.1..9), device_testing/test_ble_radar_simulator.py

Usage:
    python3 device_testing/ble_radar_simulator.py                     # Default: V2 Stream, RTL515, Pairable LESC Just-Works
    python3 device_testing/ble_radar_simulator.py --require-bonding   # Enforce encryption on V2 (6a4e3204) -> V1 fallback until bonded
    python3 device_testing/ble_radar_simulator.py --reset-bond AA:BB:CC:DD:EE:FF  # Remove BlueZ bond before starting
    python3 device_testing/ble_radar_simulator.py --no-pairable       # Disable Adapter1.Pairable / Agent1 registration
    python3 device_testing/ble_radar_simulator.py --v1                # Prefer Legacy V1 characteristic
    python3 device_testing/ble_radar_simulator.py --stvzo             # Emulate RTL516 (StVZO model, no flashing modes)
    python3 device_testing/ble_radar_simulator.py --battery 80        # Custom initial battery level
"""

import sys
import os
import argparse
import math
import random
import re
import signal
import struct
import threading
import time
import dbus
import dbus.exceptions
import dbus.mainloop.glib
import dbus.service
from gi.repository import GLib

# -----------------------------------------------------------------------------
# D-Bus & BlueZ Interfaces & UUIDs
# -----------------------------------------------------------------------------
BLUEZ_SERVICE_NAME = 'org.bluez'
DBUS_OM_IFACE = 'org.freedesktop.DBus.ObjectManager'
DBUS_PROP_IFACE = 'org.freedesktop.DBus.Properties'

ADAPTER_IFACE = 'org.bluez.Adapter1'
DEVICE_IFACE = 'org.bluez.Device1'
AGENT_MANAGER_IFACE = 'org.bluez.AgentManager1'
AGENT_IFACE = 'org.bluez.Agent1'
AGENT_PATH = '/org/bluez/example/agent'
AGENT_CAPABILITY_NO_INPUT_NO_OUTPUT = 'NoInputNoOutput'
BLUEZ_ERROR_DOES_NOT_EXIST = 'org.bluez.Error.DoesNotExist'
BLUEZ_ERROR_ALREADY_EXISTS = 'org.bluez.Error.AlreadyExists'

GATT_MANAGER_IFACE = 'org.bluez.GattManager1'
GATT_SERVICE_IFACE = 'org.bluez.GattService1'
GATT_CHRC_IFACE = 'org.bluez.GattCharacteristic1'
GATT_DESC_IFACE = 'org.bluez.GattDescriptor1'

LE_ADVERTISING_MANAGER_IFACE = 'org.bluez.LEAdvertisingManager1'
LE_ADVERTISEMENT_IFACE = 'org.bluez.LEAdvertisement1'

# Garmin Varia Primary Radar Service & Characteristics
RADAR_SERVICE_UUID = '6a4e3200-667b-11e3-949a-0800200c9a66'
RADAR_LIGHT_CONTROL_UUID = '6a4e3202-667b-11e3-949a-0800200c9a66'
RADAR_V1_CHARACTERISTIC_UUID = '6a4e3203-667b-11e3-949a-0800200c9a66'
RADAR_V2_CHARACTERISTIC_UUID = '6a4e3204-667b-11e3-949a-0800200c9a66'

# Garmin RearVue 820 Tail Light Control Service & Characteristics (REQ-CON-031.1, REQ-SIM-002.3)
RADAR_CONTROL_SERVICE_UUID = '6a4e2f00-667b-11e3-949a-0800200c9a66'
RADAR_CONTROL_WRITE_UUID = '6a4e2f11-667b-11e3-949a-0800200c9a66'
RADAR_CONTROL_NOTIFY_UUID = '6a4e2f14-667b-11e3-949a-0800200c9a66'

# RearVue 820 Tail Light Modes
REARVUE_MODE_OFF = 0x1F
REARVUE_MODE_SOLID = 0x11
REARVUE_MODE_PELOTON = 0x12
REARVUE_MODE_DAY_FLASH = 0x13
REARVUE_MODE_NIGHT_FLASH = 0x14

REARVUE_TO_LEGACY_MAP = {
    REARVUE_MODE_OFF: 0x00,          # RadarLightMode.OFF
    REARVUE_MODE_SOLID: 0x01,        # RadarLightMode.SOLID
    REARVUE_MODE_PELOTON: 0x05,      # RadarLightMode.PELOTON
    REARVUE_MODE_DAY_FLASH: 0x07,    # RadarLightMode.DAY_FLASH
    REARVUE_MODE_NIGHT_FLASH: 0x06,  # RadarLightMode.NIGHT_FLASH
}

LEGACY_TO_REARVUE_MAP = {
    0x00: REARVUE_MODE_OFF,
    0x01: REARVUE_MODE_SOLID,
    0x05: REARVUE_MODE_PELOTON,
    0x07: REARVUE_MODE_DAY_FLASH,
    0x06: REARVUE_MODE_NIGHT_FLASH,
}

# RearVue 820 persistent 07 01 <mode> codes (1..5) and 6a4e2f14 0-based slot indices (0..4) (ATT-10710)
REARVUE_PERSISTENT_TO_LEGACY_MAP = {
    0x01: 0x01,  # SOLID
    0x02: 0x05,  # PELOTON
    0x03: 0x06,  # NIGHT_FLASH
    0x04: 0x07,  # DAY_FLASH
    0x05: 0x00,  # OFF
}

LEGACY_TO_REARVUE_SLOT_MAP = {
    0x01: 0x00,  # SOLID -> slot 0
    0x05: 0x01,  # PELOTON -> slot 1
    0x06: 0x02,  # NIGHT_FLASH -> slot 2
    0x07: 0x03,  # DAY_FLASH -> slot 3
    0x00: 0x04,  # OFF -> slot 4
}

# Standard BLE Services
BATTERY_SERVICE_UUID = '0000180f-0000-1000-8000-00805f9b34fb'
BATTERY_LEVEL_CHARACTERISTIC_UUID = '00002a19-0000-1000-8000-00805f9b34fb'

DEVICE_INFO_SERVICE_UUID = '0000180a-0000-1000-8000-00805f9b34fb'
MODEL_NUMBER_CHARACTERISTIC_UUID = '00002a24-0000-1000-8000-00805f9b34fb'
MANUFACTURER_NAME_CHARACTERISTIC_UUID = '00002a29-0000-1000-8000-00805f9b34fb'

# Protocol Constants
PACKET_TYPE_THREAT = 0x00
PACKET_TYPE_V2_THREAT = 0x01


# -----------------------------------------------------------------------------
# Protocol Data Types & Enumerations
# -----------------------------------------------------------------------------
class ThreatLevel:
    NONE = 0
    APPROACHING = 1
    FAST_APPROACHING = 2


class VehicleSizeCategory:
    UNKNOWN_OR_LIGHT = 0
    CAR = 1
    TRUCK_OR_BUS = 2


class LaneState:
    UNKNOWN = 0
    IN_RIDER_LANE = 1
    CHANGING_LANE = 2
    PASSING_LANE = 3


class V2TargetClass:
    """Authentic Garmin Varia RearVue 820 BLE V2 byte[1] threat classification enum (REQ-CON-030.3.3, REQ-SIM-002.5)."""
    UNKNOWN = 4          # 0x04
    LOW_STABLE = 13      # 0x0D
    LOW = 16             # 0x10
    NORMAL = 23          # 0x17
    NORMAL_STABLE = 26   # 0x1A
    HIGH = 36            # 0x24


class RadarLightMode:
    OFF = 0x00
    SOLID = 0x01
    PELOTON = 0x05
    NIGHT_FLASH = 0x06
    DAY_FLASH = 0x07

    NAMES = {
        0x00: "OFF",
        0x01: "SOLID",
        0x05: "PELOTON",
        0x06: "NIGHT_FLASH",
        0x07: "DAY_FLASH",
    }

    @classmethod
    def name_of(cls, mode_byte):
        return cls.NAMES.get(mode_byte, f"UNKNOWN(0x{mode_byte:02X})")

    @classmethod
    def is_valid(cls, mode_byte):
        return mode_byte in cls.NAMES


class RadarTargetState:
    """Represents a simulated kinematic radar target."""
    def __init__(self, target_id, range_m, speed_mps, lateral_m=-1.8,
                 threat_level=ThreatLevel.APPROACHING,
                 size_category=VehicleSizeCategory.CAR,
                 lane_state=LaneState.PASSING_LANE,
                 length_m=None, width_m=None,
                 v2_target_class=None,
                 is_phantom_preset=False):
        self.target_id = int(target_id)
        self.range_m = float(range_m)
        self.speed_mps = float(speed_mps)
        self.lateral_m = float(lateral_m)
        self.threat_level = int(threat_level)
        self.size_category = int(size_category)
        self.lane_state = int(lane_state)
        self.v2_target_class = int(v2_target_class) if v2_target_class is not None else None
        self.is_phantom_preset = bool(is_phantom_preset)

        if length_m is not None:
            self.length_m = float(length_m)
        else:
            self.length_m = 10.0 if self.size_category == VehicleSizeCategory.TRUCK_OR_BUS else (4.5 if self.size_category == VehicleSizeCategory.CAR else 2.0)

        if width_m is not None:
            self.width_m = float(width_m)
        else:
            self.width_m = 2.5 if self.size_category == VehicleSizeCategory.TRUCK_OR_BUS else (1.8 if self.size_category == VehicleSizeCategory.CAR else 0.8)

    def copy(self):
        return RadarTargetState(
            self.target_id, self.range_m, self.speed_mps, self.lateral_m,
            self.threat_level, self.size_category, self.lane_state,
            self.length_m, self.width_m,
            self.v2_target_class, self.is_phantom_preset
        )


# -----------------------------------------------------------------------------
# Pure Protocol Serializers, Security Config & MAC Helpers (TST-PRO-005.6 stdlib)
# -----------------------------------------------------------------------------
V2_SECURITY_FLAGS = ('notify', 'encrypt-notify', 'secure-notify')
_MAC_ADDRESS_RE = re.compile(r'^[0-9A-F]{2}(:[0-9A-F]{2}){5}$')


def resolve_v2_characteristic_flags(require_bonding=False, v2_security=None):
    """
    Resolves BlueZ GattCharacteristic1 Flags for the V2 characteristic (6a4e3204).
    V1 (6a4e3203) always remains unencrypted ['notify'] so unbonded clients fall back cleanly.
    """
    if v2_security is not None:
        normalized = str(v2_security).strip().lower()
        alias_map = {
            'notify': 'notify',
            'encrypt': 'encrypt-notify',
            'encrypt-notify': 'encrypt-notify',
            'secure': 'secure-notify',
            'secure-notify': 'secure-notify',
        }
        if normalized not in alias_map:
            raise ValueError(
                f"Unsupported V2 security flag: {v2_security!r}. "
                f"Expected one of {V2_SECURITY_FLAGS}."
            )
        flag = alias_map[normalized]
        if require_bonding and flag == 'notify':
            raise ValueError("--require-bonding cannot be combined with unencrypted 'notify'")
        return [flag]
    return ['encrypt-notify'] if require_bonding else ['notify']


def normalize_mac_address(mac):
    """Normalizes a Bluetooth MAC address to uppercase colon-separated AA:BB:CC:DD:EE:FF."""
    if not isinstance(mac, str):
        raise ValueError(f"Invalid Bluetooth MAC address: {mac!r}")
    cleaned = mac.strip().upper().replace('-', ':').replace('_', ':')
    if ':' not in cleaned and len(cleaned) == 12 and all(c in '0123456789ABCDEF' for c in cleaned):
        cleaned = ':'.join(cleaned[i:i + 2] for i in range(0, 12, 2))
    if not _MAC_ADDRESS_RE.match(cleaned):
        raise ValueError(f"Invalid Bluetooth MAC address: {mac!r}")
    return cleaned


def device_object_path(adapter_path, mac):
    """Builds the BlueZ Device1 D-Bus object path /org/bluez/<hciX>/dev_XX_XX_XX_XX_XX_XX."""
    if not adapter_path or not isinstance(adapter_path, str):
        raise ValueError(f"Invalid BlueZ adapter path: {adapter_path!r}")
    normalized = normalize_mac_address(mac)
    return f"{adapter_path.rstrip('/')}/dev_{normalized.replace(':', '_')}"


def compute_advertising_pdu_size(local_name: str, service_uuids: list) -> int:
    """
    Computes total legacy Bluetooth LE advertisement PDU length in bytes.
    Enforces the 31-byte legacy advertisement PDU constraint.
    """
    # Flags structure: 1 byte len + 1 byte type (0x01) + 1 byte flags = 3 bytes
    flags_len = 3

    # Service UUIDs structure: 1 byte len + 1 byte type + sum(uuid_bytes)
    uuid_data_len = 0
    for u in service_uuids:
        clean = u.replace('-', '')
        if len(clean) == 4:
            uuid_data_len += 2
        elif len(clean) == 32:
            uuid_data_len += 16
        else:
            uuid_data_len += 16
    uuid_ad_len = (1 + 1 + uuid_data_len) if uuid_data_len > 0 else 0

    # Local Name structure: 1 byte len + 1 byte type (0x09) + len(name.encode('utf-8'))
    name_bytes = local_name.encode('utf-8')
    name_ad_len = 1 + 1 + len(name_bytes)

    return flags_len + uuid_ad_len + name_ad_len


class RadarPayloadBuilder:
    """
    Binary packet serializer for Garmin Varia BLE Radar protocols:
    - High-Resolution V2 (6a4e3204):
      * Authentic: len == 2 idle heartbeat [0x02, 0x00], len >= 11 (2 + 9*N) target frame [0x02, 0x38] + 9-byte structs
      * Synthetic fallback: len == 1 idle [0x01], len == 1 + 8*N [0x01] + 8-byte structs
    - Legacy V1 (6a4e3203):
      * Authentic: sequence header ((counter & 0x0F) << 4) | 0x02, 1-byte idle [seq], 1 + 3*N [seq, 0x80 | (tid & 0x7F), range_m, flag]
      * Synthetic fallback: 1-byte idle [0x00], 1 + 3*N [0x00, tid, range_m, (threat << 4) | speed]
    """

    @staticmethod
    def pack_v2_target_range(lateral_m, range_m):
        """
        Packs signed 11-bit lateral X (*10) and signed 13-bit range Y (*10) into 24-bit LE bytes.
        """
        x_val = max(-1024, min(1023, int(round(lateral_m * 10.0))))
        x_bits = x_val & 0x7FF

        y_val = max(-4096, min(4095, int(round(range_m * 10.0))))
        y_bits = y_val & 0x1FFF

        packed = x_bits | (y_bits << 11)
        b0 = packed & 0xFF
        b1 = (packed >> 8) & 0xFF
        b2 = (packed >> 16) & 0xFF
        return b0, b1, b2

    @staticmethod
    def unpack_v2_target_range(b0, b1, b2):
        """
        Unpacks 24-bit LE bytes into lateral X offset (m) and range Y (m).
        """
        packed = (b0 & 0xFF) | ((b1 & 0xFF) << 8) | ((b2 & 0xFF) << 16)
        x_bits = packed & 0x7FF
        if x_bits & 0x400:
            x_bits -= 0x800
        lateral_m = x_bits * 0.1

        y_bits = (packed >> 11) & 0x1FFF
        if y_bits & 0x1000:
            y_bits -= 0x2000
        range_m = y_bits * 0.1
        return lateral_m, range_m

    @staticmethod
    def resolve_v2_target_class(target):
        """Resolves authentic Garmin BLE V2 byte[1] threat-class enum value (REQ-SIM-002.5)."""
        if getattr(target, 'v2_target_class', None) is not None:
            return int(target.v2_target_class) & 0xFF
        abs_lat = abs(float(target.lateral_m))
        if target.threat_level == ThreatLevel.FAST_APPROACHING:
            return V2TargetClass.HIGH
        if target.threat_level == ThreatLevel.APPROACHING:
            if abs_lat > 10.0:
                return V2TargetClass.LOW
            if float(target.speed_mps) <= 4.0:
                return V2TargetClass.NORMAL
            return V2TargetClass.NORMAL_STABLE
        if abs_lat > 6.0:
            return V2TargetClass.LOW
        return V2TargetClass.UNKNOWN

    @staticmethod
    def build_v2_payload(targets, authentic=True):
        if not authentic:
            payload = [PACKET_TYPE_V2_THREAT]
            for t in targets:
                tid = int(t.target_id) & 0xFF
                range_raw = max(0, min(65535, int(round(t.range_m * 10.0))))
                range_lo = range_raw & 0xFF
                range_hi = (range_raw >> 8) & 0xFF

                speed_raw = max(-32768, min(32767, int(round(t.speed_mps * 10.0))))
                speed_bytes = struct.pack('<h', speed_raw)

                lat_raw = max(-32768, min(32767, int(round(t.lateral_m * 10.0))))
                lat_bytes = struct.pack('<h', lat_raw)

                threat_bits = int(t.threat_level) & 0x03
                size_bits = (int(t.size_category) & 0x03) << 2
                lane_bits = (int(t.lane_state) & 0x03) << 4
                size_and_threat = threat_bits | size_bits | lane_bits

                payload.extend([
                    tid,
                    range_lo, range_hi,
                    speed_bytes[0], speed_bytes[1],
                    lat_bytes[0], lat_bytes[1],
                    size_and_threat
                ])
            return payload

        # Authentic Garmin Varia V2 layout
        if not targets:
            return [0x02, 0x00]

        payload = [0x02, 0x38]
        for t in targets:
            tid = int(t.target_id) & 0xFF
            target_class = RadarPayloadBuilder.resolve_v2_target_class(t)

            b0, b1, b2 = RadarPayloadBuilder.pack_v2_target_range(t.lateral_m, t.range_m)

            length_raw = max(0, min(255, int(round(t.length_m / 0.25))))
            width_raw = max(0, min(255, int(round(t.width_m / 0.25))))

            # Speed Y: signed int8 * 0.5 m/s closing speed (negative = approaching)
            speed_y_val = max(-128, min(127, int(round(-t.speed_mps / 0.5))))
            speed_y = speed_y_val & 0xFF

            # Speed X: lateral speed or 0x80 sentinel
            speed_x = 0x80

            payload.extend([
                tid,
                target_class,
                b0, b1, b2,
                length_raw,
                width_raw,
                speed_y,
                speed_x
            ])
        return payload

    @staticmethod
    def build_v1_payload(targets, seq_counter=0, authentic=True):
        if not authentic:
            payload = [PACKET_TYPE_THREAT]
            for t in targets:
                tid = int(t.target_id) & 0xFF
                range_m = max(0, min(255, int(round(t.range_m))))
                threat_bits = (int(t.threat_level) & 0x03) << 4
                speed_mps = max(0, min(15, int(round(t.speed_mps)))) & 0x0F
                speed_and_threat = threat_bits | speed_mps
                payload.extend([tid, range_m, speed_and_threat])
            return payload

        # Authentic Garmin Varia V1 layout
        seq = ((int(seq_counter) & 0x0F) << 4) | 0x02
        if not targets:
            return [seq]

        payload = [seq]
        for t in targets:
            vid = 0x80 | (int(t.target_id) & 0x7F)
            range_m = max(0, min(255, int(round(t.range_m))))
            flag = 0x01 if t.threat_level == ThreatLevel.FAST_APPROACHING else 0x00
            payload.extend([vid, range_m, flag])
        return payload


# -----------------------------------------------------------------------------
# Kinematics Engine & Presets
# -----------------------------------------------------------------------------
class RadarKinematicsEngine:
    """
    Manages kinematic radar targets at 5 Hz (200 ms interval),
    interactive presets, tail light state, and watchdog starvation.
    """
    def __init__(self, tick_rate_hz=5.0, is_stvzo=False):
        self.tick_rate_hz = float(tick_rate_hz)
        self.dt = 1.0 / self.tick_rate_hz
        self.is_stvzo = bool(is_stvzo)
        self._lock = threading.RLock()
        self.targets = []
        self.light_mode = RadarLightMode.SOLID
        self.threat_mode = 0 if self.is_stvzo else 1
        self.brake_light = 1
        self.orientation = 0
        self.system_settings_reserved_high = 0
        self.seq_counter = 0
        self.starve_ticks_remaining = 0
        self.country_loop_active = False
        self._country_loop_cooldown_ticks = 0
        self._next_target_id = 20

    def _allocate_target_id(self, preferred_id=None):
        """Returns a unique active target ID in 1..124 (excluding V1 invalid sentinel 0x7D/125)."""
        active_ids = {t.target_id for t in self.targets}
        if preferred_id is not None and preferred_id not in active_ids:
            return preferred_id

        for _ in range(124):
            candidate = self._next_target_id
            self._next_target_id = 20 if self._next_target_id >= 124 else self._next_target_id + 1
            if candidate not in active_ids:
                return candidate

        for candidate in range(1, 125):
            if candidate not in active_ids:
                return candidate
        return None

    def is_starving(self):
        with self._lock:
            return self.starve_ticks_remaining > 0

    def trigger_watchdog_starvation(self, duration_sec=4.5):
        with self._lock:
            self.starve_ticks_remaining = int(math.ceil(duration_sec * self.tick_rate_hz))
        print(f"[WATCHDOG] Starvation active: Suppressing radar notifications for {duration_sec:.1f}s "
              f"({self.starve_ticks_remaining} ticks) to trigger client 3500ms timeout...")

    def set_light_mode(self, mode_byte):
        if not RadarLightMode.is_valid(mode_byte):
            print(f"[LIGHT ERROR] Invalid light mode byte: 0x{mode_byte:02X}")
            return False
        with self._lock:
            if self.is_stvzo and mode_byte in (RadarLightMode.PELOTON, RadarLightMode.NIGHT_FLASH, RadarLightMode.DAY_FLASH):
                print(f"[LIGHT WARNING] StVZO mode active: Flashing mode {RadarLightMode.name_of(mode_byte)} "
                      f"restricted -> setting SOLID (0x01)")
                mode_byte = RadarLightMode.SOLID
            self.light_mode = mode_byte
        print(f"[LIGHT] Phone switched Radar Tail Light -> {RadarLightMode.name_of(mode_byte)} (0x{mode_byte:02X})")
        return True

    def get_system_settings_indication(self):
        with self._lock:
            threat_byte = (self.threat_mode & 0x0F) << 4
            config_byte = (
                (self.system_settings_reserved_high & 0xF0)
                | ((self.brake_light & 0x03) << 2)
                | (self.orientation & 0x03)
            )
            return [0x20, 0x04, 0x01, threat_byte, config_byte]

    def set_system_settings(self, threat_byte, config_byte):
        with self._lock:
            requested_threat = (int(threat_byte) >> 4) & 0x0F
            if self.is_stvzo and requested_threat != 0:
                print("[SYSTEM] StVZO mode active: clamping RearVue threat_mode -> 0 (OFF)")
                self.threat_mode = 0
            else:
                self.threat_mode = 1 if requested_threat != 0 else 0
            self.system_settings_reserved_high = int(config_byte) & 0xF0
            self.brake_light = (int(config_byte) >> 2) & 0x03
            self.orientation = int(config_byte) & 0x03
            print(
                f"[SYSTEM] RearVue 0x04 settings -> threat_mode={self.threat_mode}, "
                f"brake_light={self.brake_light}, orientation={self.orientation}"
            )
            return self.get_system_settings_indication()

    def spawn_preset(self, key):
        key = key.lower()
        single_presets = {
            'c': (1, 140.0, 12.0, -1.8, ThreatLevel.APPROACHING, VehicleSizeCategory.CAR, LaneState.PASSING_LANE, "Single Car"),
            'f': (2, 160.0, 22.0, -2.0, ThreatLevel.FAST_APPROACHING, VehicleSizeCategory.CAR, LaneState.PASSING_LANE, "Fast Car"),
            't': (3, 150.0, 15.0, -2.2, ThreatLevel.APPROACHING, VehicleSizeCategory.TRUCK_OR_BUS, LaneState.PASSING_LANE, "Truck/Bus"),
            'p': (4, 120.0, 14.0, -1.1, ThreatLevel.APPROACHING, VehicleSizeCategory.CAR, LaneState.CHANGING_LANE, "Close Pass (<1.5m)"),
        }
        with self._lock:
            if key in single_presets:
                pref_id, range_m, speed_mps, lateral_m, threat, size_cat, lane, label = single_presets[key]
                tid = self._allocate_target_id(preferred_id=pref_id)
                if tid is None:
                    print(f"[TRAFFIC] Cannot spawn {label}: all 124 V1/V2 target IDs are active")
                    return
                self._upsert_target(RadarTargetState(
                    target_id=tid, range_m=range_m, speed_mps=speed_mps, lateral_m=lateral_m,
                    threat_level=threat, size_category=size_cat, lane_state=lane
                ))
                print(f"[TRAFFIC] Spawned {label} (ID={tid}, Range={range_m:.0f}m, Speed={speed_mps:.0f}m/s, Lateral={lateral_m:.1f}m)")
            elif key == 'm':
                # 3-car convoy
                convoy_ids = []
                for pref_id, range_m in ((11, 100.0), (12, 130.0), (13, 160.0)):
                    tid = self._allocate_target_id(preferred_id=pref_id)
                    if tid is None:
                        break
                    convoy_ids.append(tid)
                    self._upsert_target(RadarTargetState(
                        target_id=tid, range_m=range_m, speed_mps=14.0, lateral_m=-1.8,
                        threat_level=ThreatLevel.APPROACHING, size_category=VehicleSizeCategory.CAR,
                        lane_state=LaneState.PASSING_LANE
                    ))
                print(f"[TRAFFIC] Spawned 3-Car Convoy (IDs={','.join(str(i) for i in convoy_ids)} at 100m, 130m, 160m)")
            elif key == 'g':
                # Off-corridor high-speed phantom ghost burst (mimics RearVue 820 tid=62, REQ-SIM-002.5)
                tid = self._allocate_target_id(preferred_id=62)
                if tid is None:
                    print("[TRAFFIC] Cannot spawn Off-Corridor Phantom: all 124 V1/V2 target IDs are active")
                    return
                self._upsert_target(RadarTargetState(
                    target_id=tid, range_m=80.0, speed_mps=38.0, lateral_m=-24.0,
                    threat_level=ThreatLevel.NONE, size_category=VehicleSizeCategory.UNKNOWN_OR_LIGHT,
                    lane_state=LaneState.PASSING_LANE, length_m=0.0, width_m=0.0,
                    v2_target_class=V2TargetClass.HIGH, is_phantom_preset=True
                ))
                print(f"[TRAFFIC] Spawned Off-Corridor Phantom Ghost (ID={tid}, Range=80m, Speed=38m/s, Lateral=-24.0m, byte[1]=HIGH->LOW)")
            elif key == 'l':
                self.country_loop_active = not self.country_loop_active
                status = "AKTIV" if self.country_loop_active else "DEAKTIVIERT"
                print(f"[TRAFFIC] Country Loop: {status}")
            elif key == '0':
                self.clear_targets()
                print("[TRAFFIC] All-Clear: Alle Ziele entfernt.")

    def _upsert_target(self, target):
        with self._lock:
            for idx, existing in enumerate(self.targets):
                if existing.target_id == target.target_id:
                    self.targets[idx] = target
                    return
            self.targets.append(target)

    def clear_targets(self):
        with self._lock:
            self.targets.clear()

    def tick(self, dt=None):
        with self._lock:
            if dt is None:
                dt = self.dt

            # Watchdog starvation check
            if self.starve_ticks_remaining > 0:
                self.starve_ticks_remaining -= 1
                if self.starve_ticks_remaining == 0:
                    print("[WATCHDOG] Starvation ended: Resumed radar threat notifications.")
                return None

            self.seq_counter = (self.seq_counter + 1) & 0x0F

            # Country loop traffic generation
            if self.country_loop_active:
                if self._country_loop_cooldown_ticks > 0:
                    self._country_loop_cooldown_ticks -= 1
                elif len(self.targets) < 3:
                    is_truck = random.random() < 0.25
                    size = VehicleSizeCategory.TRUCK_OR_BUS if is_truck else VehicleSizeCategory.CAR
                    speed = random.uniform(12.0, 20.0)
                    threat = ThreatLevel.FAST_APPROACHING if speed > 18.0 else ThreatLevel.APPROACHING
                    tid = self._allocate_target_id()
                    if tid is not None:
                        self._upsert_target(RadarTargetState(
                            target_id=tid, range_m=random.uniform(130.0, 160.0), speed_mps=speed,
                            lateral_m=random.uniform(-2.2, -1.6), threat_level=threat,
                            size_category=size, lane_state=LaneState.PASSING_LANE
                        ))
                    self._country_loop_cooldown_ticks = int(random.uniform(6.0, 12.0) * self.tick_rate_hz)

            # Update target positions
            active = []
            for t in self.targets:
                t.range_m -= t.speed_mps * dt
                if t.is_phantom_preset and t.range_m < 60.0 and t.v2_target_class == V2TargetClass.HIGH:
                    t.v2_target_class = V2TargetClass.LOW
                if t.range_m > 0.0:
                    active.append(t)
                else:
                    print(f"[TRAFFIC] Target {t.target_id} passed rider (overtake completed, removed)")

            self.targets = active
            return list(self.targets)


# -----------------------------------------------------------------------------
# BlueZ D-Bus GATT Server Infrastructure
# -----------------------------------------------------------------------------
class InvalidArgsException(dbus.exceptions.DBusException):
    _dbus_error_name = 'org.bluez.Error.InvalidArguments'


class NotSupportedException(dbus.exceptions.DBusException):
    _dbus_error_name = 'org.bluez.Error.NotSupported'


class Advertisement(dbus.service.Object):
    PATH_BASE = '/org/bluez/example/advertisement'

    def __init__(self, bus, index, advertising_type):
        self.path = self.PATH_BASE + str(index)
        self.bus = bus
        self.ad_type = advertising_type
        self.service_uuids = None
        self.manufacturer_data = None
        self.solicit_uuids = None
        self.service_data = None
        self.local_name = 'VariaSim'
        self.include_tx_power = False
        self.data = None
        dbus.service.Object.__init__(self, bus, self.path)

    def get_properties(self):
        properties = dict()
        properties['Type'] = self.ad_type
        if self.service_uuids is not None:
            properties['ServiceUUIDs'] = dbus.Array(self.service_uuids, signature='s')
        if self.solicit_uuids is not None:
            properties['SolicitUUIDs'] = dbus.Array(self.solicit_uuids, signature='s')
        if self.manufacturer_data is not None:
            properties['ManufacturerData'] = dbus.Dictionary(self.manufacturer_data, signature='qv')
        if self.service_data is not None:
            properties['ServiceData'] = dbus.Dictionary(self.service_data, signature='sv')
        if self.local_name is not None:
            properties['LocalName'] = dbus.String(self.local_name)
        if self.include_tx_power:
            properties['IncludeTxPower'] = dbus.Boolean(self.include_tx_power)
        if self.data is not None:
            properties['Data'] = dbus.Dictionary(self.data, signature='yv')
        return {LE_ADVERTISEMENT_IFACE: properties}

    def get_path(self):
        return dbus.ObjectPath(self.path)

    @dbus.service.method(DBUS_PROP_IFACE, in_signature='s', out_signature='a{sv}')
    def GetAll(self, interface):
        if interface != LE_ADVERTISEMENT_IFACE:
            raise InvalidArgsException()
        return self.get_properties()[LE_ADVERTISEMENT_IFACE]

    @dbus.service.method(LE_ADVERTISEMENT_IFACE, in_signature='', out_signature='')
    def Release(self):
        print(f'{self.path}: Advertisement Released')


class RadarAdvertisement(Advertisement):
    def __init__(self, bus, index):
        super().__init__(bus, index, 'peripheral')
        self.service_uuids = [RADAR_SERVICE_UUID]
        self.local_name = 'VariaSim'
        self.include_tx_power = False


class Application(dbus.service.Object):
    def __init__(self, bus):
        self.path = '/'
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
            chrcs = service.get_characteristics()
            for chrc in chrcs:
                response[chrc.get_path()] = chrc.get_properties()
                descs = chrc.get_descriptors()
                for desc in descs:
                    response[desc.get_path()] = desc.get_properties()
        return response


class Service(dbus.service.Object):
    PATH_BASE = '/org/bluez/example/service'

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
            raise InvalidArgsException()
        return self.get_properties()[GATT_SERVICE_IFACE]


class Characteristic(dbus.service.Object):
    PATH_BASE = '/org/bluez/example/characteristic'

    def __init__(self, bus, index, uuid, flags, service):
        self.path = self.PATH_BASE + str(index)
        self.bus = bus
        self.uuid = uuid
        self.flags = flags
        self.service = service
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
            raise InvalidArgsException()
        return self.get_properties()[GATT_CHRC_IFACE]

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
    def ReadValue(self, options):
        raise NotSupportedException()

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='aya{sv}')
    def WriteValue(self, value, options):
        raise NotSupportedException()

    @dbus.service.method(GATT_CHRC_IFACE)
    def StartNotify(self):
        raise NotSupportedException()

    @dbus.service.method(GATT_CHRC_IFACE)
    def StopNotify(self):
        raise NotSupportedException()

    @dbus.service.signal(DBUS_PROP_IFACE, signature='sa{sv}as')
    def PropertiesChanged(self, interface, changed, invalidated):
        if changed and 'Value' in changed:
            self.last_notified_value = list(changed['Value'])


# -----------------------------------------------------------------------------
# Garmin Varia Radar GATT Characteristics
# -----------------------------------------------------------------------------
class RadarV2Characteristic(Characteristic):
    """Garmin Varia V2 High-Resolution 2D Target Stream (6a4e3204)."""
    def __init__(self, bus, index, service, flags=None):
        resolved_flags = list(flags) if flags is not None else ['notify']
        super().__init__(bus, index, RADAR_V2_CHARACTERISTIC_UUID, resolved_flags, service)
        self.notifying = False

    def StartNotify(self):
        if not self.notifying:
            self.notifying = True
            print("[RADAR V2] Client subscribed to V2 2D Target Stream notifications.")

    def StopNotify(self):
        if self.notifying:
            self.notifying = False
            print("[RADAR V2] Client unsubscribed from V2 Target Stream.")

    def send_targets(self, targets):
        if self.notifying:
            payload = RadarPayloadBuilder.build_v2_payload(targets, authentic=True)
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray(payload)},
                []
            )


class RadarV1Characteristic(Characteristic):
    """Garmin Varia V1 Legacy Target Stream (6a4e3203)."""
    def __init__(self, bus, index, service):
        super().__init__(bus, index, RADAR_V1_CHARACTERISTIC_UUID, ['notify'], service)
        self.notifying = False

    def StartNotify(self):
        if not self.notifying:
            self.notifying = True
            print("[RADAR V1] Client subscribed to V1 Legacy Target Stream notifications.")

    def StopNotify(self):
        if self.notifying:
            self.notifying = False
            print("[RADAR V1] Client unsubscribed from V1 Target Stream.")

    def send_targets(self, targets, seq_counter=0):
        if self.notifying:
            payload = RadarPayloadBuilder.build_v1_payload(targets, seq_counter=seq_counter, authentic=True)
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray(payload)},
                []
            )


class RadarLightControlCharacteristic(Characteristic):
    """Garmin Varia Tail Light Control (6a4e3202). Supports Read & Write."""
    def __init__(self, bus, index, service, engine):
        super().__init__(bus, index, RADAR_LIGHT_CONTROL_UUID, ['read', 'write', 'notify'], service)
        self.engine = engine
        self.notifying = False
        self.peer_notify_char = None

    def set_peer_notify_char(self, char):
        self.peer_notify_char = char

    def ReadValue(self, options):
        return dbus.ByteArray([self.engine.light_mode])

    def notify_light_mode(self, mode_byte):
        if self.notifying:
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray([mode_byte])},
                []
            )

    def WriteValue(self, value, options):
        if not value:
            raise InvalidArgsException("Empty write payload")
        mode_byte = int(value[0])
        success = self.engine.set_light_mode(mode_byte)
        if not success:
            raise InvalidArgsException(f"Invalid light mode byte: {mode_byte}")
        self.notify_light_mode(self.engine.light_mode)
        if self.peer_notify_char:
            self.peer_notify_char.notify_light_mode(self.engine.light_mode)

    def StartNotify(self):
        self.notifying = True

    def StopNotify(self):
        self.notifying = False


class RadarService(Service):
    def __init__(self, bus, index, engine, require_bonding=False, v2_flags=None):
        super().__init__(bus, index, RADAR_SERVICE_UUID, True)
        self.engine = engine
        resolved_v2_flags = (
            list(v2_flags) if v2_flags is not None
            else resolve_v2_characteristic_flags(require_bonding=require_bonding)
        )
        self.v2_char = RadarV2Characteristic(bus, 0, self, flags=resolved_v2_flags)
        self.v1_char = RadarV1Characteristic(bus, 1, self)
        self.light_char = RadarLightControlCharacteristic(bus, 2, self, engine)
        self.add_characteristic(self.v2_char)
        self.add_characteristic(self.v1_char)
        self.add_characteristic(self.light_char)


# -----------------------------------------------------------------------------
# Garmin RearVue 820 Tail Light Control Service (6a4e2f00)
# -----------------------------------------------------------------------------
class RadarControlWriteCharacteristic(Characteristic):
    """Garmin RearVue 820 Tail Light Command characteristic (6a4e2f11)."""
    def __init__(self, bus, index, service, engine, notify_char=None, legacy_char=None):
        super().__init__(bus, index, RADAR_CONTROL_WRITE_UUID, ['write', 'indicate'], service)
        self.engine = engine
        self.notify_char = notify_char
        self.legacy_char = legacy_char
        self.notifying = False

    def set_peers(self, notify_char, legacy_char):
        self.notify_char = notify_char
        self.legacy_char = legacy_char

    def StartNotify(self):
        self.notifying = True
        print("[REARVUE LIGHT] Client subscribed to 6a4e2f11 control indications.")

    def StopNotify(self):
        self.notifying = False
        print("[REARVUE LIGHT] Client unsubscribed from 6a4e2f11 control indications.")

    def WriteValue(self, value, options):
        # Garmin RearVue 820 requires 6a4e2f11 CCCD indications enabled before accepting writes (REQ-CON-031.6)
        if not self.notifying:
            raise InvalidArgsException("6a4e2f11 control indications (CCCD 0x2902) must be enabled before writing")
        if not value:
            raise InvalidArgsException("Empty RearVue control write payload")
        b0 = int(value[0])
        if b0 == 0x04:
            if len(value) == 1:
                indication_payload = self.engine.get_system_settings_indication()
            elif len(value) >= 3:
                indication_payload = self.engine.set_system_settings(int(value[1]), int(value[2]))
            else:
                raise InvalidArgsException(f"Invalid RearVue 0x04 payload length: len={len(value)}")
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray(indication_payload)},
                []
            )
            return
        if b0 == 0x07:
            # Persistent taillight mode command: 07 01 <mode> (1=SOLID..5=OFF) (REQ-CON-031.2.2, ATT-10710)
            if len(value) < 3 or int(value[1]) != 0x01:
                raise InvalidArgsException(f"Invalid RearVue 0x07 payload: len={len(value)}")
            mode_code = int(value[2])
            legacy_mode = REARVUE_PERSISTENT_TO_LEGACY_MAP.get(mode_code)
            if legacy_mode is None:
                raise InvalidArgsException(f"Unknown RearVue 0x07 persistent mode code: 0x{mode_code:02X}")
            if not self.engine.set_light_mode(legacy_mode):
                raise InvalidArgsException(f"Engine rejected light mode: {legacy_mode}")
            indication_payload = [0x20, 0x07, 0x01]
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray(indication_payload)},
                []
            )
            if self.notify_char:
                self.notify_char.notify_light_mode(self.engine.light_mode)
            if self.legacy_char:
                self.legacy_char.notify_light_mode(self.engine.light_mode)
            return
        # Legacy transient override format: 06 09 01 TT
        if len(value) < 4:
            raise InvalidArgsException(f"Payload too short for RearVue control: len={len(value)}")
        b1, b2, b3 = int(value[1]), int(value[2]), int(value[3])
        if b0 != 0x06 or b1 != 0x09 or b2 != 0x01:
            raise InvalidArgsException(f"Invalid RearVue control header: {b0:02X} {b1:02X} {b2:02X}")
        legacy_mode = REARVUE_TO_LEGACY_MAP.get(b3)
        if legacy_mode is None:
            raise InvalidArgsException(f"Unknown RearVue light mode byte: 0x{b3:02X}")
        success = self.engine.set_light_mode(legacy_mode)
        if not success:
            raise InvalidArgsException(f"Engine rejected light mode: {legacy_mode}")
        rearvue_mode = LEGACY_TO_REARVUE_MAP.get(self.engine.light_mode, REARVUE_MODE_OFF)
        slot = LEGACY_TO_REARVUE_SLOT_MAP.get(self.engine.light_mode, 0x04)
        indication_payload = [0x01, slot, 0xFF, rearvue_mode]
        self.PropertiesChanged(
            GATT_CHRC_IFACE,
            {'Value': dbus.ByteArray(indication_payload)},
            []
        )
        if self.notify_char:
            self.notify_char.notify_light_mode(self.engine.light_mode)
        if self.legacy_char:
            self.legacy_char.notify_light_mode(self.engine.light_mode)


class RadarControlNotifyCharacteristic(Characteristic):
    """Garmin RearVue 820 Tail Light State notification characteristic (6a4e2f14)."""
    def __init__(self, bus, index, service, engine):
        super().__init__(bus, index, RADAR_CONTROL_NOTIFY_UUID, ['notify'], service)
        self.engine = engine
        self.notifying = False

    def StartNotify(self):
        self.notifying = True
        print("[REARVUE LIGHT] Client subscribed to 6a4e2f14 slot notifications.")

    def StopNotify(self):
        self.notifying = False
        print("[REARVUE LIGHT] Client unsubscribed from 6a4e2f14 slot notifications.")

    def notify_light_mode(self, legacy_mode):
        if self.notifying:
            rearvue_mode = LEGACY_TO_REARVUE_MAP.get(legacy_mode, REARVUE_MODE_OFF)
            slot = LEGACY_TO_REARVUE_SLOT_MAP.get(legacy_mode, 0x04)
            payload = [0x01, slot, 0xFF, rearvue_mode]
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray(payload)},
                []
            )


class RadarControlService(Service):
    def __init__(self, bus, index, engine):
        super().__init__(bus, index, RADAR_CONTROL_SERVICE_UUID, True)
        self.engine = engine
        self.notify_char = RadarControlNotifyCharacteristic(bus, 0, self, engine)
        self.write_char = RadarControlWriteCharacteristic(bus, 1, self, engine, notify_char=self.notify_char)
        self.add_characteristic(self.notify_char)
        self.add_characteristic(self.write_char)


# -----------------------------------------------------------------------------
# Battery & Device Information Services
# -----------------------------------------------------------------------------
class BatteryLevelCharacteristic(Characteristic):
    def __init__(self, bus, index, service, initial_battery=100):
        super().__init__(bus, index, BATTERY_LEVEL_CHARACTERISTIC_UUID, ['read', 'notify'], service)
        self.battery_level = initial_battery
        self.notifying = False

    def ReadValue(self, options):
        return dbus.ByteArray([self.battery_level])

    def StartNotify(self):
        self.notifying = True

    def StopNotify(self):
        self.notifying = False

    def set_battery(self, level):
        self.battery_level = max(0, min(100, int(level)))
        if self.notifying:
            self.PropertiesChanged(
                GATT_CHRC_IFACE,
                {'Value': dbus.ByteArray([self.battery_level])},
                []
            )


class BatteryService(Service):
    def __init__(self, bus, index, initial_battery=100):
        super().__init__(bus, index, BATTERY_SERVICE_UUID, True)
        self.battery_char = BatteryLevelCharacteristic(bus, 0, self, initial_battery)
        self.add_characteristic(self.battery_char)


class ModelNumberCharacteristic(Characteristic):
    def __init__(self, bus, index, service, model_number="RTL515"):
        super().__init__(bus, index, MODEL_NUMBER_CHARACTERISTIC_UUID, ['read'], service)
        self.model_number = model_number

    def ReadValue(self, options):
        return dbus.ByteArray(self.model_number.encode('utf-8'))


class ManufacturerNameCharacteristic(Characteristic):
    def __init__(self, bus, index, service):
        super().__init__(bus, index, MANUFACTURER_NAME_CHARACTERISTIC_UUID, ['read'], service)

    def ReadValue(self, options):
        return dbus.ByteArray(b"Garmin")


class DeviceInfoService(Service):
    def __init__(self, bus, index, model_number="RTL515"):
        super().__init__(bus, index, DEVICE_INFO_SERVICE_UUID, True)
        self.add_characteristic(ModelNumberCharacteristic(bus, 0, self, model_number))
        self.add_characteristic(ManufacturerNameCharacteristic(bus, 1, self))


# -----------------------------------------------------------------------------
# BlueZ Pairing Agent, Adapter Pairable Lifecycle & Bond Reset Helpers
# -----------------------------------------------------------------------------
def _is_dbus_error(exc, error_name):
    """Checks whether a D-Bus or mock exception matches a BlueZ D-Bus error name."""
    getter = getattr(exc, 'get_dbus_name', None)
    if callable(getter) and getter() == error_name:
        return True
    if getattr(exc, '_dbus_error_name', None) == error_name:
        return True
    return error_name in str(exc)


class JustWorksAgent(dbus.service.Object):
    """
    Minimal headless BlueZ org.bluez.Agent1 with capability NoInputNoOutput
    so BLE LESC Just-Works bonding succeeds automatically without desktop dialogs.
    """
    def __init__(self, bus, path=AGENT_PATH):
        self.path = path
        self.bus = bus
        self.released = False
        self.canceled = False
        self.authorized_devices = []
        self.confirmed_passkeys = []
        if bus is not None:
            dbus.service.Object.__init__(self, bus, self.path)

    def get_path(self):
        return dbus.ObjectPath(self.path)

    @dbus.service.method(AGENT_IFACE, in_signature='', out_signature='')
    def Release(self):
        self.released = True
        print("[PAIRING] BlueZ Agent1 released.")

    @dbus.service.method(AGENT_IFACE, in_signature='o', out_signature='s')
    def RequestPinCode(self, device):
        print(f"[PAIRING] RequestPinCode for {device} -> returning 0000")
        return "0000"

    @dbus.service.method(AGENT_IFACE, in_signature='os', out_signature='')
    def DisplayPinCode(self, device, pincode):
        print(f"[PAIRING] DisplayPinCode for {device}: {pincode}")

    @dbus.service.method(AGENT_IFACE, in_signature='o', out_signature='u')
    def RequestPasskey(self, device):
        print(f"[PAIRING] RequestPasskey for {device} -> returning 0")
        return dbus.UInt32(0)

    @dbus.service.method(AGENT_IFACE, in_signature='ouq', out_signature='')
    def DisplayPasskey(self, device, passkey, entered):
        print(f"[PAIRING] DisplayPasskey for {device}: {int(passkey):06d} (entered={int(entered)})")

    @dbus.service.method(AGENT_IFACE, in_signature='ou', out_signature='')
    def RequestConfirmation(self, device, passkey):
        self.confirmed_passkeys.append((str(device), int(passkey)))
        print(f"[PAIRING] Auto-confirming RequestConfirmation for {device} (passkey={int(passkey):06d})")

    @dbus.service.method(AGENT_IFACE, in_signature='o', out_signature='')
    def RequestAuthorization(self, device):
        self.authorized_devices.append(str(device))
        print(f"[PAIRING] Auto-authorizing Just-Works pairing for {device}")

    @dbus.service.method(AGENT_IFACE, in_signature='os', out_signature='')
    def AuthorizeService(self, device, uuid):
        print(f"[PAIRING] Auto-authorizing service {uuid} for {device}")

    @dbus.service.method(AGENT_IFACE, in_signature='', out_signature='')
    def Cancel(self):
        self.canceled = True
        print("[PAIRING] BlueZ Agent1 pairing request canceled.")


class AdapterPairableManager:
    """
    Saves previous org.bluez.Adapter1 Pairable / PairableTimeout state,
    enables Pairable=True with PairableTimeout=0, and restores prior values on exit.
    """
    def __init__(self, adapter_props):
        self.adapter_props = adapter_props
        self.previous_pairable = None
        self.previous_timeout = None
        self.active = False
        self._restored = False

    def enable(self):
        self.previous_pairable = bool(self.adapter_props.Get(ADAPTER_IFACE, 'Pairable'))
        self.previous_timeout = int(self.adapter_props.Get(ADAPTER_IFACE, 'PairableTimeout'))
        self.adapter_props.Set(ADAPTER_IFACE, 'PairableTimeout', dbus.UInt32(0))
        try:
            self.adapter_props.Set(ADAPTER_IFACE, 'Pairable', dbus.Boolean(True))
        except Exception:
            try:
                self.adapter_props.Set(ADAPTER_IFACE, 'PairableTimeout', dbus.UInt32(self.previous_timeout))
            except Exception:
                pass
            raise
        self.active = True
        self._restored = False
        print(
            f"[PAIRING] Adapter1 Pairable=True, PairableTimeout=0 "
            f"(previous: Pairable={self.previous_pairable}, PairableTimeout={self.previous_timeout}s)"
        )

    def restore(self):
        if not self.active or self._restored:
            return
        self._restored = True
        self.active = False
        if self.previous_timeout is not None:
            try:
                self.adapter_props.Set(ADAPTER_IFACE, 'PairableTimeout', dbus.UInt32(self.previous_timeout))
            except Exception as exc:
                print(f"[PAIRING WARN] Failed to restore PairableTimeout: {exc}")
        if self.previous_pairable is not None:
            try:
                self.adapter_props.Set(ADAPTER_IFACE, 'Pairable', dbus.Boolean(self.previous_pairable))
            except Exception as exc:
                print(f"[PAIRING WARN] Failed to restore Pairable: {exc}")
        print(
            f"[PAIRING] Restored Adapter1 state "
            f"(Pairable={self.previous_pairable}, PairableTimeout={self.previous_timeout}s)"
        )


class AgentRegistrationManager:
    """Registers and cleanly unregisters a JustWorksAgent via org.bluez.AgentManager1."""
    def __init__(self, agent_manager, agent, capability=AGENT_CAPABILITY_NO_INPUT_NO_OUTPUT):
        self.agent_manager = agent_manager
        self.agent = agent
        self.capability = capability
        self.registered = False

    def register(self):
        agent_path = self.agent.get_path()
        try:
            self.agent_manager.RegisterAgent(agent_path, self.capability)
        except Exception as exc:
            if _is_dbus_error(exc, BLUEZ_ERROR_ALREADY_EXISTS):
                self.agent_manager.UnregisterAgent(agent_path)
                self.agent_manager.RegisterAgent(agent_path, self.capability)
            else:
                raise
        self.registered = True
        try:
            self.agent_manager.RequestDefaultAgent(agent_path)
        except Exception as exc:
            print(f"[PAIRING WARN] RequestDefaultAgent({agent_path}) failed: {exc}")
        print(f"[PAIRING] Registered BlueZ Agent1 at {agent_path} (capability={self.capability})")

    def unregister(self):
        if not self.registered:
            return
        self.registered = False
        agent_path = self.agent.get_path()
        try:
            self.agent_manager.UnregisterAgent(agent_path)
            print(f"[PAIRING] Unregistered BlueZ Agent1 at {agent_path}")
        except Exception as exc:
            if not _is_dbus_error(exc, BLUEZ_ERROR_DOES_NOT_EXIST):
                print(f"[PAIRING WARN] Failed to unregister Agent1 {agent_path}: {exc}")


def remove_bonded_device(adapter_iface, adapter_path, mac):
    """
    Invokes org.bluez.Adapter1.RemoveDevice for the given MAC address.
    Returns True if removed, or False if BlueZ reported org.bluez.Error.DoesNotExist.
    """
    normalized_mac = normalize_mac_address(mac)
    dev_path = device_object_path(adapter_path, normalized_mac)
    try:
        adapter_iface.RemoveDevice(dbus.ObjectPath(dev_path))
        print(f"[PAIRING] Removed bonded BlueZ device {normalized_mac} ({dev_path}).")
        return True
    except Exception as exc:
        if _is_dbus_error(exc, BLUEZ_ERROR_DOES_NOT_EXIST):
            print(f"[PAIRING] No existing BlueZ device for {normalized_mac} ({dev_path}); nothing to reset.")
            return False
        raise


def build_arg_parser():
    """Builds the CLI argument parser for ble_radar_simulator.py."""
    parser = argparse.ArgumentParser(description="BLE Garmin Varia Cycling Radar Simulator for aTrainingTracker")
    parser.add_argument("--v1", action="store_true", help="Prefer legacy V1 characteristic stream")
    parser.add_argument("--v2", action="store_true", help="Prefer high-resolution V2 stream (default)")
    parser.add_argument("--stvzo", action="store_true", help="Emulate RTL516 StVZO model (disables flashing modes)")
    parser.add_argument("--model", type=str, default=None, help="Custom DIS Model Number string")
    parser.add_argument("--battery", type=int, default=100, help="Initial battery percentage (0-100, default: 100)")

    pair_group = parser.add_mutually_exclusive_group()
    pair_group.add_argument(
        "--pairable", dest="pairable", action="store_const", const=True, default=None,
        help="Enable BlueZ Adapter1.Pairable and register headless Just-Works Agent1 (default in V2/RearVue mode)"
    )
    pair_group.add_argument(
        "--no-pairable", dest="pairable", action="store_const", const=False,
        help="Disable automatic Adapter1.Pairable and headless Agent1 registration"
    )

    parser.add_argument(
        "--require-bonding", action="store_true",
        help="Configure V2 (6a4e3204) with encrypted notify flags while keeping V1 (6a4e3203) unencrypted"
    )
    parser.add_argument(
        "--v2-security", choices=["encrypt-notify", "secure-notify"], default=None,
        help="BlueZ GATT flag for V2 (6a4e3204) when bonding is enforced (default: encrypt-notify)"
    )
    parser.add_argument(
        "--reset-bond", type=str, default=None, metavar="MAC",
        help="Remove existing BlueZ bond/device for MAC via Adapter1.RemoveDevice before starting"
    )
    parser.add_argument(
        "--reset-bond-only", action="store_true",
        help="Exit immediately after executing --reset-bond <MAC>"
    )
    return parser


def resolve_simulator_config(args):
    """Resolves pure simulator configuration from parsed CLI arguments."""
    model_number = args.model if args.model else ("RTL516" if args.stvzo else "RTL515")
    is_v2_mode = bool(args.v2 or not args.v1)
    v2_flags = resolve_v2_characteristic_flags(
        require_bonding=bool(args.require_bonding),
        v2_security=args.v2_security,
    )
    bonding_enforced = v2_flags != ['notify']
    if args.pairable is not None:
        pairable = bool(args.pairable)
    else:
        pairable = bool(is_v2_mode or bonding_enforced or "rearvue" in model_number.lower())

    reset_bond_mac = normalize_mac_address(args.reset_bond) if args.reset_bond else None
    if args.reset_bond_only and not reset_bond_mac:
        raise ValueError("--reset-bond-only requires --reset-bond <MAC>")

    return {
        "model_number": model_number,
        "is_stvzo": bool(args.stvzo),
        "battery": int(args.battery),
        "is_v2_mode": is_v2_mode,
        "pairable": pairable,
        "require_bonding": bonding_enforced,
        "v2_flags": v2_flags,
        "v1_flags": ["notify"],
        "reset_bond_mac": reset_bond_mac,
        "reset_bond_only": bool(args.reset_bond_only),
    }


# -----------------------------------------------------------------------------
# Adapter Helper & CLI Loop
# -----------------------------------------------------------------------------
def find_adapter(bus):
    remote_om = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, '/'), DBUS_OM_IFACE)
    objects = remote_om.GetManagedObjects()
    for o, props in objects.items():
        if GATT_MANAGER_IFACE in props and LE_ADVERTISING_MANAGER_IFACE in props:
            return o
    return None


def keyboard_input_loop(engine, battery_char, loop):
    print("\n--- Interaktive Tastenbefehle ---")
    print(" c : Einzelnes Auto (140m -> 0m @ 12m/s, APPROACHING)")
    print(" f : Schnelles Auto (160m -> 0m @ 22m/s, FAST_APPROACHING)")
    print(" t : LKW / Bus (150m -> 0m @ 15m/s, TRUCK_OR_BUS)")
    print(" p : Enges Überholmanöver / Close Pass (<1.5m lateral)")
    print(" m : 3er-Konvoi (100m, 130m, 160m)")
    print(" g : Off-Corridor Phantom-Geist (80m @ 38m/s, lat=-24m, byte[1]=HIGH->LOW)")
    print(" l : Zufällige Landstraßen-Verkehrsschleife an/aus")
    print(" 0 : Alle Ziele sofort löschen (All-Clear)")
    print(" w : Watchdog-Starvation (4.5s Pause -> 3500ms Client Timeout)")
    print(" b<0-100> : Batterie-Level ändern (z.B. b20)")
    print(" q : Beenden")
    print("---------------------------------\n")

    while True:
        try:
            line = sys.stdin.readline()
            if not line:
                break
            line = line.strip().lower()
            if not line:
                continue

            if line in ('c', 'f', 't', 'p', 'm', 'g', 'l', '0'):
                engine.spawn_preset(line)
            elif line == 'w':
                engine.trigger_watchdog_starvation(4.5)
            elif line.startswith('b'):
                try:
                    val = int(line[1:])
                    battery_char.set_battery(val)
                    print(f" -> Batterie auf {battery_char.battery_level}% gesetzt")
                except ValueError:
                    print("Ungültige Batterie-Eingabe (z.B. b15)")
            elif line == 'q':
                print("Beende Simulator...")
                loop.quit()
                break
            else:
                print("Unbekannter Befehl (c, f, t, p, m, l, 0, w, b<Zahl>, q)")
        except (EOFError, KeyboardInterrupt):
            loop.quit()
            break


def main():
    parser = build_arg_parser()
    args = parser.parse_args()
    try:
        config = resolve_simulator_config(args)
    except ValueError as exc:
        parser.error(str(exc))

    model_number = config["model_number"]

    pdu_size = compute_advertising_pdu_size('VariaSim', [RADAR_SERVICE_UUID])
    if pdu_size > 31:
        print(f"[FEHLER] Advertising PDU ({pdu_size} Bytes) überschreitet BLE-Limit (31 Bytes)!")
        sys.exit(1)

    dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
    bus = dbus.SystemBus()

    adapter = find_adapter(bus)
    if not adapter:
        print("[FEHLER] Kein Bluetooth-Adapter mit BLE-GATT-Unterstützung gefunden!")
        sys.exit(1)

    adapter_obj = bus.get_object(BLUEZ_SERVICE_NAME, adapter)
    if config["reset_bond_mac"]:
        adapter_iface = dbus.Interface(adapter_obj, ADAPTER_IFACE)
        remove_bonded_device(adapter_iface, adapter, config["reset_bond_mac"])
        if config["reset_bond_only"]:
            return

    adapter_props = dbus.Interface(adapter_obj, DBUS_PROP_IFACE)
    adapter_props.Set(ADAPTER_IFACE, 'Powered', dbus.Boolean(True))

    pairable_manager = None
    agent_manager_helper = None
    service_manager = dbus.Interface(adapter_obj, GATT_MANAGER_IFACE)
    ad_manager = dbus.Interface(adapter_obj, LE_ADVERTISING_MANAGER_IFACE)

    engine = RadarKinematicsEngine(tick_rate_hz=5.0, is_stvzo=config["is_stvzo"])

    app = Application(bus)
    radar_service = RadarService(
        bus, 0, engine,
        require_bonding=config["require_bonding"],
        v2_flags=config["v2_flags"],
    )
    control_service = RadarControlService(bus, 1, engine)
    battery_service = BatteryService(bus, 2, initial_battery=config["battery"])
    device_info_service = DeviceInfoService(bus, 3, model_number=model_number)

    # Link cross-service light notification peers
    radar_service.light_char.set_peer_notify_char(control_service.notify_char)
    control_service.write_char.set_peers(control_service.notify_char, radar_service.light_char)

    app.add_service(radar_service)
    app.add_service(control_service)
    app.add_service(battery_service)
    app.add_service(device_info_service)

    ad = RadarAdvertisement(bus, 0)

    loop = GLib.MainLoop()

    # 5 Hz Radar notification tick timer (200 ms)
    def on_radar_tick():
        targets = engine.tick()
        if targets is not None:
            radar_service.v2_char.send_targets(targets)
            radar_service.v1_char.send_targets(targets, seq_counter=engine.seq_counter)
        return True

    GLib.timeout_add(200, on_radar_tick)

    def _request_shutdown(*_args):
        if loop.is_running():
            loop.quit()
        return False

    for sig in (signal.SIGINT, signal.SIGTERM):
        try:
            GLib.unix_signal_add(GLib.PRIORITY_DEFAULT, sig, _request_shutdown)
        except (AttributeError, ValueError):
            signal.signal(sig, lambda _s, _f: GLib.idle_add(_request_shutdown))

    try:
        if config["pairable"]:
            pairable_manager = AdapterPairableManager(adapter_props)
            pairable_manager.enable()
            agent = JustWorksAgent(bus)
            bluez_agent_mgr = dbus.Interface(
                bus.get_object(BLUEZ_SERVICE_NAME, '/org/bluez'),
                AGENT_MANAGER_IFACE,
            )
            agent_manager_helper = AgentRegistrationManager(bluez_agent_mgr, agent)
            agent_manager_helper.register()
        elif config["require_bonding"]:
            print("[PAIRING WARN] --require-bonding active with --no-pairable; unbonded clients cannot bond.")

        print("[*] Starte Garmin Varia BLE Radar Simulator...")
        print(f"[*] Modell: {model_number} (StVZO: {config['is_stvzo']}), Batterie: {battery_service.battery_char.battery_level}%")
        print(f"[*] Advertising PDU: {pdu_size} Bytes (Limit: 31 Bytes)")
        print(
            f"[*] Pairing: {'Pairable + Just-Works Agent1 (NoInputNoOutput)' if config['pairable'] else 'Disabled (--no-pairable)'} | "
            f"V2 Flags: {config['v2_flags']} | V1 Flags: {config['v1_flags']}"
        )
        print("[*] Radar Services: V2 (0x3204), V1 (0x3203), Light Control (0x3202), RearVue Control (0x2F00/0x2F11/0x2F14)")
        print("[*] Registriere GATT Application...")
        service_manager.RegisterApplication(
            app.get_path(), {},
            reply_handler=lambda: print("[OK] GATT Services registriert."),
            error_handler=lambda e: print(f"[FEHLER] GATT Fehler: {e}")
        )

        print(f"[*] Starte BLE Advertising als '{ad.local_name}' mit Radar UUID {RADAR_SERVICE_UUID}...")
        ad_manager.RegisterAdvertisement(
            ad.get_path(), {},
            reply_handler=lambda: print("[OK] Advertising aktiv. Garmin Varia Radar ist jetzt sichtbar!"),
            error_handler=lambda e: print(f"[FEHLER] Advertising Fehler: {e}")
        )

        input_thread = threading.Thread(
            target=keyboard_input_loop,
            args=(engine, battery_service.battery_char, loop),
            daemon=True
        )
        input_thread.start()

        loop.run()
    except KeyboardInterrupt:
        pass
    finally:
        try:
            ad_manager.UnregisterAdvertisement(ad.get_path())
        except Exception:
            pass
        try:
            service_manager.UnregisterApplication(app.get_path())
        except Exception:
            pass
        if agent_manager_helper is not None:
            agent_manager_helper.unregister()
        if pairable_manager is not None:
            pairable_manager.restore()


if __name__ == '__main__':
    main()
