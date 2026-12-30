#!/usr/bin/env python3
"""
Unit test suite for device_testing/ble_radar_simulator.py.
Verifies Garmin Varia BLE V1/V2 binary payload encoding, authentic 24-bit coordinate packing,
Garmin RearVue 820 Control Service (6a4e2f00) write/notify operations, legacy tail light sync,
kinematics engine physics and presets, watchdog starvation, 31-byte advertising PDU budget,
and Python standard library compliance (TST-PRO-005.6).

Requirement: REQ-SIM-002 (REQ-SIM-002.1..8)
Test Spec: TST-SIM-002 (TST-SIM-002.1..9)
"""

import ast
import os
import struct
import sys
import unittest
from unittest.mock import MagicMock

import dbus
import dbus.exceptions

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)


def tst(*_ids):
    """Lightweight TST traceability decorator (parsed via AST by verify_requirement_governance.py)."""
    def _decorator(func):
        return func
    return _decorator


from ble_radar_simulator import (
    ADAPTER_IFACE,
    AGENT_CAPABILITY_NO_INPUT_NO_OUTPUT,
    AGENT_PATH,
    BLUEZ_ERROR_ALREADY_EXISTS,
    BLUEZ_ERROR_DOES_NOT_EXIST,
    GATT_CHRC_IFACE,
    AdapterPairableManager,
    AgentRegistrationManager,
    JustWorksAgent,
    RadarService,
    RadarV1Characteristic,
    RadarV2Characteristic,
    build_arg_parser,
    compute_advertising_pdu_size,
    device_object_path,
    normalize_mac_address,
    remove_bonded_device,
    resolve_simulator_config,
    resolve_v2_characteristic_flags,
    RadarKinematicsEngine,
    RadarLightMode,
    RadarPayloadBuilder,
    RadarTargetState,
    ThreatLevel,
    V2TargetClass,
    VehicleSizeCategory,
    LaneState,
    PACKET_TYPE_THREAT,
    PACKET_TYPE_V2_THREAT,
    RADAR_SERVICE_UUID,
    RADAR_CONTROL_SERVICE_UUID,
    RadarControlService,
    RadarControlWriteCharacteristic,
    RadarControlNotifyCharacteristic,
    RadarLightControlCharacteristic,
    InvalidArgsException,
)


class TestBleRadarSimulator(unittest.TestCase):

    # -------------------------------------------------------------------------
    # TST-SIM-002.1: V2 Binary Threat Stream Payload Encoding Test
    # -------------------------------------------------------------------------
    def test_v2_payload_encoding(self):
        """
        Verify V2 2D target stream binary serialization (characteristic 6a4e3204):
        - Authentic mode (default):
          * Empty target list emits 2-byte idle heartbeat [0x02, 0x00].
          * Target frames: 2-byte LE header [0x02, 0x38] + N * 9 bytes:
            +0: targetId (uint8)
            +1: targetClass (36 TRUCK, 23 CAR, 16 UNKNOWN/LIGHT)
            +2..4: 24-bit LE packed coordinate word (11-bit lateral X, 13-bit range Y)
            +5: lengthMeters (uint8, 0.25m units)
            +6: widthMeters (uint8, 0.25m units)
            +7: speedY (int8, 0.5 m/s units, negative = approaching)
            +8: speedX (int8, 0.5 m/s units, 0x80 sentinel)
          * Total length: 2 + 9*N bytes.
        - Synthetic fallback (authentic=False):
          * Empty target list returns [0x01].
          * Target frames: 1 + 8*N bytes.
        """
        # --- Authentic Garmin Varia V2 Stream ---
        # Case 1: Empty target list -> Authentic 2-byte idle heartbeat
        empty_payload = RadarPayloadBuilder.build_v2_payload([], authentic=True)
        self.assertEqual(empty_payload, [0x02, 0x00])
        self.assertEqual(len(empty_payload), 2)

        # Case 2: Single target (approaching car)
        target1 = RadarTargetState(
            target_id=1, range_m=140.0, speed_mps=12.0, lateral_m=-1.8,
            threat_level=ThreatLevel.APPROACHING, size_category=VehicleSizeCategory.CAR,
            lane_state=LaneState.PASSING_LANE
        )
        payload1 = RadarPayloadBuilder.build_v2_payload([target1], authentic=True)
        self.assertEqual(len(payload1), 11)  # 2 + 9*1
        self.assertEqual(payload1[0:2], [0x02, 0x38])  # 2-byte LE header
        self.assertEqual(payload1[2], 1)  # targetId
        self.assertEqual(payload1[3], V2TargetClass.NORMAL_STABLE)  # 26 = approaching in-corridor (> 4 m/s)

        # Unpack 24-bit packed range word
        b0, b1, b2 = payload1[4], payload1[5], payload1[6]
        lat_unpacked, range_unpacked = RadarPayloadBuilder.unpack_v2_target_range(b0, b1, b2)
        self.assertAlmostEqual(lat_unpacked, -1.8, places=1)
        self.assertAlmostEqual(range_unpacked, 140.0, places=1)

        # Length and Width (0.25m resolution) convey VehicleSizeCategory faithfully
        self.assertEqual(payload1[7], int(round(4.5 / 0.25)))  # lengthMeters (4.5 m -> CAR)
        self.assertEqual(payload1[8], int(round(1.8 / 0.25)))  # widthMeters (1.8 m -> CAR)

        # Speed Y: closing speed 12.0 m/s -> -24 int8 -> 0xE8 uint8
        expected_speed_y = (-24) & 0xFF
        self.assertEqual(payload1[9], expected_speed_y)
        self.assertEqual(payload1[10], 0x80)  # speedX sentinel

        # Case 3: Multiple targets verifying byte[1] threat-class enum vs byte[5]/byte[6] physical size
        target2 = RadarTargetState(
            target_id=2, range_m=80.5, speed_mps=20.0, lateral_m=1.2,
            threat_level=ThreatLevel.FAST_APPROACHING, size_category=VehicleSizeCategory.TRUCK_OR_BUS,
            lane_state=LaneState.CHANGING_LANE
        )
        target3 = RadarTargetState(
            target_id=3, range_m=15.0, speed_mps=8.5, lateral_m=-0.5,
            threat_level=ThreatLevel.APPROACHING, size_category=VehicleSizeCategory.UNKNOWN_OR_LIGHT,
            lane_state=LaneState.IN_RIDER_LANE
        )
        target_slow = RadarTargetState(
            target_id=4, range_m=22.0, speed_mps=3.0, lateral_m=-1.5,
            threat_level=ThreatLevel.APPROACHING, size_category=VehicleSizeCategory.CAR,
            lane_state=LaneState.CHANGING_LANE
        )
        target_low = RadarTargetState(
            target_id=5, range_m=50.0, speed_mps=12.0, lateral_m=-18.0,
            threat_level=ThreatLevel.APPROACHING, size_category=VehicleSizeCategory.CAR,
            lane_state=LaneState.PASSING_LANE
        )
        target_explicit_low_stable = RadarTargetState(
            target_id=6, range_m=30.0, speed_mps=5.0, lateral_m=-2.0,
            threat_level=ThreatLevel.NONE, size_category=VehicleSizeCategory.CAR,
            v2_target_class=V2TargetClass.LOW_STABLE
        )
        target_unknown = RadarTargetState(
            target_id=7, range_m=12.0, speed_mps=0.0, lateral_m=-1.0,
            threat_level=ThreatLevel.NONE, size_category=VehicleSizeCategory.UNKNOWN_OR_LIGHT
        )
        payload_multi = RadarPayloadBuilder.build_v2_payload(
            [target1, target2, target3, target_slow, target_low, target_explicit_low_stable, target_unknown],
            authentic=True
        )
        self.assertEqual(len(payload_multi), 2 + 9 * 7)
        self.assertEqual(payload_multi[0:2], [0x02, 0x38])

        # Verify target 2 (Fast Truck -> byte[1]=HIGH(36), length=10.0m, width=2.5m)
        off2 = 2 + 9 * 1
        self.assertEqual(payload_multi[off2], 2)
        self.assertEqual(payload_multi[off2 + 1], V2TargetClass.HIGH)
        self.assertEqual(payload_multi[off2 + 5], int(round(10.0 / 0.25)))
        self.assertEqual(payload_multi[off2 + 6], int(round(2.5 / 0.25)))
        lat2, range2 = RadarPayloadBuilder.unpack_v2_target_range(
            payload_multi[off2 + 2], payload_multi[off2 + 3], payload_multi[off2 + 4]
        )
        self.assertAlmostEqual(lat2, 1.2, places=1)
        self.assertAlmostEqual(range2, 80.5, places=1)

        # Verify target 3 (Approaching Light -> byte[1]=NORMAL_STABLE(26), NOT 16/LOW; size in byte[5]/byte[6]=2.0x0.8m)
        off3 = 2 + 9 * 2
        self.assertEqual(payload_multi[off3], 3)
        self.assertEqual(payload_multi[off3 + 1], V2TargetClass.NORMAL_STABLE)
        self.assertEqual(payload_multi[off3 + 5], int(round(2.0 / 0.25)))
        self.assertEqual(payload_multi[off3 + 6], int(round(0.8 / 0.25)))

        # Verify remaining authentic Garmin threat-class enum values (23=NORMAL, 16=LOW, 13=LOW_STABLE, 4=UNKNOWN)
        self.assertEqual(payload_multi[2 + 9 * 3 + 1], V2TargetClass.NORMAL)
        self.assertEqual(payload_multi[2 + 9 * 4 + 1], V2TargetClass.LOW)
        self.assertEqual(payload_multi[2 + 9 * 5 + 1], V2TargetClass.LOW_STABLE)
        self.assertEqual(payload_multi[2 + 9 * 6 + 1], V2TargetClass.UNKNOWN)

        # Verify copy() preserves v2_target_class and is_phantom_preset
        copied = target_explicit_low_stable.copy()
        self.assertEqual(copied.v2_target_class, V2TargetClass.LOW_STABLE)
        self.assertFalse(copied.is_phantom_preset)

        # --- Backward-Compatible Synthetic Layout ---
        empty_synth = RadarPayloadBuilder.build_v2_payload([], authentic=False)
        self.assertEqual(empty_synth, [PACKET_TYPE_V2_THREAT])
        payload1_synth = RadarPayloadBuilder.build_v2_payload([target1], authentic=False)
        self.assertEqual(len(payload1_synth), 9)  # 1 + 8*1
        self.assertEqual(payload1_synth[0], PACKET_TYPE_V2_THREAT)

    # -------------------------------------------------------------------------
    # TST-SIM-002.1b: 24-Bit Coordinate Packing Round-Trip Boundary Test
    # -------------------------------------------------------------------------
    def test_v2_packed_range_roundtrip(self):
        """
        Verify mathematical 24-bit little-endian range word packing/unpacking:
        - 11-bit signed lateral X offset (*10, -1024..1023).
        - 13-bit signed longitudinal Y range (*10, -4096..4095).
        - Enforces zero bit-drift across negative and extreme physical boundaries.
        """
        test_cases = [
            (-1.8, 140.0),
            (-10.0, 175.0),
            (0.0, 0.0),
            (1.5, 50.0),
            (-0.1, 15.2),
            (3.4, 160.8),
            (-102.4, 409.5),  # 11-bit min / 13-bit max signed bounds
            (102.3, 0.0),     # 11-bit max signed bound
        ]
        for lat, rng in test_cases:
            b0, b1, b2 = RadarPayloadBuilder.pack_v2_target_range(lat, rng)
            unpacked_lat, unpacked_rng = RadarPayloadBuilder.unpack_v2_target_range(b0, b1, b2)
            self.assertAlmostEqual(
                unpacked_lat, lat, places=1,
                msg=f"Lateral bit drift for input {lat}m -> {unpacked_lat}m"
            )
            self.assertAlmostEqual(
                unpacked_rng, rng, places=1,
                msg=f"Range bit drift for input {rng}m -> {unpacked_rng}m"
            )

    # -------------------------------------------------------------------------
    # TST-SIM-002.2: V1 Authentic Sequence Header & Threat Stream Test
    # -------------------------------------------------------------------------
    def test_v1_payload_encoding(self):
        """
        Verify V1 target stream binary serialization (characteristic 6a4e3203):
        - Authentic mode (default):
          * Sequence counter cycling in high nibble: seq = ((counter & 0x0F) << 4) | 0x02.
          * Empty target list emits 1-byte link-alive heartbeat [seq].
          * Target frames: [seq] + N * 3 bytes:
            +0: 0x80 | (targetId & 0x7F) (bit 7 valid vehicle indicator)
            +1: rangeMeters (uint8, 0..255m)
            +2: flag (0x01 if FAST_APPROACHING else 0x00)
          * Total length: 1 + 3*N bytes.
        - Synthetic fallback (authentic=False):
          * Header byte 0x00, total length 1 + 3*N bytes.
        """
        # --- Authentic Garmin Varia V1 Stream ---
        # Case 1: Empty target list -> 1-byte link-alive heartbeat
        empty_payload0 = RadarPayloadBuilder.build_v1_payload([], seq_counter=0, authentic=True)
        self.assertEqual(empty_payload0, [0x02])
        self.assertEqual(len(empty_payload0), 1)

        empty_payload5 = RadarPayloadBuilder.build_v1_payload([], seq_counter=5, authentic=True)
        self.assertEqual(empty_payload5, [0x52])
        self.assertEqual(len(empty_payload5), 1)

        # Case 2: Single target (approaching)
        target = RadarTargetState(target_id=5, range_m=42.4, speed_mps=11.2, threat_level=ThreatLevel.APPROACHING)
        payload = RadarPayloadBuilder.build_v1_payload([target], seq_counter=1, authentic=True)
        self.assertEqual(len(payload), 4)  # 1 + 3*1
        self.assertEqual(payload[0], 0x12)  # seq header
        self.assertEqual(payload[1], 0x80 | 5)  # bit 7 valid vehicle flag
        self.assertEqual(payload[2], 42)  # range meters
        self.assertEqual(payload[3], 0x00)  # flag (APPROACHING)

        # Case 3: Fast approaching target
        target_fast = RadarTargetState(target_id=9, range_m=88.0, speed_mps=22.0, threat_level=ThreatLevel.FAST_APPROACHING)
        payload_fast = RadarPayloadBuilder.build_v1_payload([target_fast], seq_counter=2, authentic=True)
        self.assertEqual(len(payload_fast), 4)
        self.assertEqual(payload_fast[0], 0x22)
        self.assertEqual(payload_fast[1], 0x80 | 9)
        self.assertEqual(payload_fast[2], 88)
        self.assertEqual(payload_fast[3], 0x01)  # flag (FAST_APPROACHING)

        # --- Backward-Compatible Synthetic Layout ---
        empty_synth = RadarPayloadBuilder.build_v1_payload([], authentic=False)
        self.assertEqual(empty_synth, [PACKET_TYPE_THREAT])
        payload_synth = RadarPayloadBuilder.build_v1_payload([target], authentic=False)
        self.assertEqual(len(payload_synth), 4)
        self.assertEqual(payload_synth[0], PACKET_TYPE_THREAT)
        self.assertEqual(payload_synth[1], 5)
        self.assertEqual(payload_synth[2], 42)

    # -------------------------------------------------------------------------
    # TST-SIM-002.3: Tail Light Control & RearVue 820 Service 6a4e2f00 Test
    # -------------------------------------------------------------------------
    def test_light_control_read_write(self):
        """
        Verify bidirectional tail light mode state machine on characteristic 6a4e3202:
        - Valid modes: 0x00 (OFF), 0x01 (SOLID), 0x05 (PELOTON), 0x06 (NIGHT_FLASH), 0x07 (DAY_FLASH).
        - set_light_mode updates internal state and returns True.
        - Invalid modes are rejected (returns False).
        - StVZO mode restrictions: When is_stvzo=True, flashing modes are restricted to SOLID (0x01).
        """
        engine = RadarKinematicsEngine(is_stvzo=False)

        # Default mode is SOLID (0x01)
        self.assertEqual(engine.light_mode, RadarLightMode.SOLID)

        # Switch to DAY_FLASH
        self.assertTrue(engine.set_light_mode(RadarLightMode.DAY_FLASH))
        self.assertEqual(engine.light_mode, RadarLightMode.DAY_FLASH)

        # Switch to PELOTON
        self.assertTrue(engine.set_light_mode(RadarLightMode.PELOTON))
        self.assertEqual(engine.light_mode, RadarLightMode.PELOTON)

        # Switch to NIGHT_FLASH
        self.assertTrue(engine.set_light_mode(RadarLightMode.NIGHT_FLASH))
        self.assertEqual(engine.light_mode, RadarLightMode.NIGHT_FLASH)

        # Switch to OFF
        self.assertTrue(engine.set_light_mode(RadarLightMode.OFF))
        self.assertEqual(engine.light_mode, RadarLightMode.OFF)

        # Invalid mode byte rejected
        self.assertFalse(engine.set_light_mode(0x42))
        self.assertEqual(engine.light_mode, RadarLightMode.OFF)

        # StVZO Compliance: Flashing modes restricted to SOLID
        engine_stvzo = RadarKinematicsEngine(is_stvzo=True)
        self.assertTrue(engine_stvzo.set_light_mode(RadarLightMode.DAY_FLASH))
        self.assertEqual(engine_stvzo.light_mode, RadarLightMode.SOLID, "StVZO must clamp DAY_FLASH to SOLID")

        self.assertTrue(engine_stvzo.set_light_mode(RadarLightMode.NIGHT_FLASH))
        self.assertEqual(engine_stvzo.light_mode, RadarLightMode.SOLID, "StVZO must clamp NIGHT_FLASH to SOLID")

        self.assertTrue(engine_stvzo.set_light_mode(RadarLightMode.OFF))
        self.assertEqual(engine_stvzo.light_mode, RadarLightMode.OFF, "StVZO permits OFF")

    def test_rearvue_light_control_service(self):
        """
        Verify Garmin RearVue 820 dedicated Control Service 6a4e2f00 (REQ-SIM-002.3, TST-CON-031.6):
        - Characteristic 6a4e2f11 advertises ['write', 'indicate'] (never 'write-without-response').
        - Characteristic 6a4e2f11 rejects writes until 0x2902 CCCD indications are enabled (StartNotify).
        - Characteristic 6a4e2f11 accepts 4-byte command '06 09 01 TT' and emits 6a4e2f11 indication.
        - Characteristic 6a4e2f14 emits 4-byte slot notifications '01 00 ff TT'.
        - Bidirectional synchronization with legacy 6a4e3202 characteristic.
        - Invalid command formats rejected with InvalidArgsException.
        """
        engine = RadarKinematicsEngine(is_stvzo=False)

        # Instantiate characteristics headlessly (bus=None)
        notify_char = RadarControlNotifyCharacteristic(None, 0, None, engine)
        notify_char.StartNotify()

        legacy_char = RadarLightControlCharacteristic(None, 2, None, engine)
        legacy_char.StartNotify()

        write_char = RadarControlWriteCharacteristic(
            None, 1, None, engine, notify_char=notify_char, legacy_char=legacy_char
        )
        legacy_char.set_peer_notify_char(notify_char)

        # TST-CON-031.6: 6a4e2f11 MUST expose ['write', 'indicate'] (no write-without-response)
        self.assertEqual(write_char.flags, ['write', 'indicate'])
        self.assertNotIn('write-without-response', write_char.flags)

        # 0. Writes rejected before 6a4e2f11 CCCD StartNotify() is enabled
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x07, 0x01, 0x04], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x06, 0x09, 0x01, 0x13], {})

        # Enable 6a4e2f11 CCCD indications
        write_char.StartNotify()

        # 1. Test persistent 07 01 <1..5> round-trip for all 5 modes (ATT-10710 / TST-CON-031.6)
        persistent_cases = [
            (0x01, RadarLightMode.SOLID, 0x00, 0x11),
            (0x02, RadarLightMode.PELOTON, 0x01, 0x12),
            (0x03, RadarLightMode.NIGHT_FLASH, 0x02, 0x14),
            (0x04, RadarLightMode.DAY_FLASH, 0x03, 0x13),
            (0x05, RadarLightMode.OFF, 0x04, 0x1F),
        ]
        for mode_code, expected_legacy, expected_slot, expected_type in persistent_cases:
            write_char.WriteValue([0x07, 0x01, mode_code], {})
            self.assertEqual(engine.light_mode, expected_legacy)
            self.assertEqual(write_char.last_notified_value, [0x20, 0x07, 0x01])
            self.assertEqual(notify_char.last_notified_value, [0x01, expected_slot, 0xFF, expected_type])
            self.assertEqual(legacy_char.last_notified_value, [expected_legacy])

        # 2. Legacy 06 09 01 TT override compatibility with authentic 0..4 slot emission
        write_char.WriteValue([0x06, 0x09, 0x01, 0x13], {})
        self.assertEqual(engine.light_mode, RadarLightMode.DAY_FLASH)
        self.assertEqual(write_char.last_notified_value, [0x01, 0x03, 0xFF, 0x13])
        self.assertEqual(notify_char.last_notified_value, [0x01, 0x03, 0xFF, 0x13])
        self.assertEqual(legacy_char.last_notified_value, [RadarLightMode.DAY_FLASH])

        write_char.WriteValue([0x06, 0x09, 0x01, 0x12], {})
        self.assertEqual(engine.light_mode, RadarLightMode.PELOTON)
        self.assertEqual(notify_char.last_notified_value, [0x01, 0x01, 0xFF, 0x12])
        self.assertEqual(legacy_char.last_notified_value, [RadarLightMode.PELOTON])

        write_char.WriteValue([0x06, 0x09, 0x01, 0x1F], {})
        self.assertEqual(engine.light_mode, RadarLightMode.OFF)
        self.assertEqual(notify_char.last_notified_value, [0x01, 0x04, 0xFF, 0x1F])
        self.assertEqual(legacy_char.last_notified_value, [RadarLightMode.OFF])

        write_char.WriteValue([0x06, 0x09, 0x01, 0x11], {})
        self.assertEqual(engine.light_mode, RadarLightMode.SOLID)
        self.assertEqual(notify_char.last_notified_value, [0x01, 0x00, 0xFF, 0x11])
        self.assertEqual(legacy_char.last_notified_value, [RadarLightMode.SOLID])

        # 5. Test invalid commands rejected with InvalidArgsException
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x07, 0x01], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x07, 0x01, 0x09], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x06, 0x09], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x00, 0x00, 0x00, 0x11], {})
        with self.assertRaises(InvalidArgsException):
            write_char.WriteValue([0x06, 0x09, 0x01, 0x99], {})

        # 6. Test legacy 6a4e3202 write triggers RearVue 6a4e2f14 notification with authentic slot 0x02
        legacy_char.WriteValue([RadarLightMode.NIGHT_FLASH], {})
        self.assertEqual(engine.light_mode, RadarLightMode.NIGHT_FLASH)
        self.assertEqual(legacy_char.last_notified_value, [RadarLightMode.NIGHT_FLASH])
        self.assertEqual(notify_char.last_notified_value, [0x01, 0x02, 0xFF, 0x14])

    # -------------------------------------------------------------------------
    # TST-SIM-002.4: Kinematics Engine Physics & Traffic Presets Test
    # -------------------------------------------------------------------------
    def test_kinematics_engine_and_presets(self):
        """
        Verify kinematics engine progression and presets:
        - Target distance closes each tick: r_{t+1} = r_t - v * dt.
        - Target removed upon pass completion (range <= 0.0m).
        - Presets 'c', 'f', 't', 'p', 'm', '0' spawn expected configurations.
        """
        engine = RadarKinematicsEngine(tick_rate_hz=5.0)  # dt = 0.200s

        # 1. Physics update: Car at 10.0m approaching at 10.0 m/s
        target = RadarTargetState(target_id=1, range_m=10.0, speed_mps=10.0)
        engine._upsert_target(target)

        # Tick 1: 10.0 - 10.0*0.2 = 8.0m
        active = engine.tick()
        self.assertEqual(len(active), 1)
        self.assertAlmostEqual(active[0].range_m, 8.0, places=2)

        # Tick 2: 8.0 - 2.0 = 6.0m
        active = engine.tick()
        self.assertEqual(len(active), 1)
        self.assertAlmostEqual(active[0].range_m, 6.0, places=2)

        # 3 more ticks: 4.0m, 2.0m, 0.0m -> removed on next tick
        engine.tick()  # 4.0m
        engine.tick()  # 2.0m
        active = engine.tick()  # 0.0m -> removed
        self.assertEqual(len(active), 0, "Target must be removed upon completing pass (range <= 0.0m)")

        # 2. Test Presets
        engine.clear_targets()

        # Preset 'c': Single car
        engine.spawn_preset('c')
        self.assertEqual(len(engine.targets), 1)
        self.assertEqual(engine.targets[0].target_id, 1)
        self.assertEqual(engine.targets[0].size_category, VehicleSizeCategory.CAR)

        # Preset 'f': Fast car
        engine.spawn_preset('f')
        self.assertEqual(len(engine.targets), 2)
        fast_car = [t for t in engine.targets if t.target_id == 2][0]
        self.assertEqual(fast_car.threat_level, ThreatLevel.FAST_APPROACHING)
        self.assertAlmostEqual(fast_car.speed_mps, 22.0)

        # Preset 't': Heavy truck/bus
        engine.spawn_preset('t')
        truck = [t for t in engine.targets if t.target_id == 3][0]
        self.assertEqual(truck.size_category, VehicleSizeCategory.TRUCK_OR_BUS)

        # Preset 'p': Close pass (< 1.5m passing distance)
        engine.spawn_preset('p')
        close_pass = [t for t in engine.targets if t.target_id == 4][0]
        self.assertLess(abs(close_pass.lateral_m), 1.5, "Close pass lateral offset must be < 1.5m")
        self.assertEqual(close_pass.lane_state, LaneState.CHANGING_LANE)

        # Preset 'm': 3-car convoy
        engine.clear_targets()
        engine.spawn_preset('m')
        self.assertEqual(len(engine.targets), 3)
        self.assertEqual([t.target_id for t in engine.targets], [11, 12, 13])

        # Preset 'g': Off-corridor high-speed phantom ghost (80m @ 38m/s, lat=-24m, HIGH->LOW at < 60m)
        engine.clear_targets()
        engine.spawn_preset('g')
        engine.spawn_preset('f')  # Real fast car must NOT downgrade at < 60m
        ghost = [t for t in engine.targets if t.is_phantom_preset][0]
        real_fast = [t for t in engine.targets if not t.is_phantom_preset][0]
        self.assertEqual(ghost.target_id, 62)
        self.assertEqual(ghost.v2_target_class, V2TargetClass.HIGH)
        self.assertEqual(ghost.length_m, 0.0)
        self.assertEqual(ghost.width_m, 0.0)
        self.assertAlmostEqual(ghost.lateral_m, -24.0)
        self.assertTrue(ghost.copy().is_phantom_preset)
        self.assertEqual(ghost.copy().v2_target_class, V2TargetClass.HIGH)

        # Advance 0.6 s (3 ticks): ghost drops from 80m -> 57.2m (< 60m -> downgrades to LOW=16)
        for _ in range(3):
            engine.tick(0.2)
        self.assertEqual(ghost.v2_target_class, V2TargetClass.LOW)
        # Advance real fast car below 60m -> stays HIGH (36), never downgraded by phantom logic
        real_fast.range_m = 55.0
        engine.tick(0.2)
        self.assertEqual(RadarPayloadBuilder.resolve_v2_target_class(real_fast), V2TargetClass.HIGH)

        # Preset '0': All-clear
        engine.spawn_preset('0')
        self.assertEqual(len(engine.targets), 0)

    def test_repeated_preset_spawns_keep_concurrent_targets(self):
        """
        Spawning the same preset multiple times in succession must allocate unique target_ids
        so earlier cars continue approaching instead of being overwritten at 140m.
        """
        engine = RadarKinematicsEngine(tick_rate_hz=5.0)

        engine.spawn_preset('c')
        for _ in range(10):
            engine.tick()  # Car 1 advances 24m (140m -> 116m)

        engine.spawn_preset('c')
        engine.spawn_preset('c')
        self.assertEqual(len(engine.targets), 3)

        ids = [t.target_id for t in engine.targets]
        self.assertEqual(len(set(ids)), 3)
        self.assertAlmostEqual(engine.targets[0].range_m, 116.0, places=3)
        self.assertAlmostEqual(engine.targets[1].range_m, 140.0, places=3)
        self.assertAlmostEqual(engine.targets[2].range_m, 140.0, places=3)

        for key in ('f', 't', 'p', 'f', 't', 'p'):
            engine.spawn_preset(key)
        all_ids = [t.target_id for t in engine.targets]
        self.assertEqual(len(all_ids), 9)
        self.assertEqual(len(set(all_ids)), 9)
        self.assertTrue(all(1 <= tid <= 124 for tid in all_ids))

    # -------------------------------------------------------------------------
    # TST-SIM-002.5: Watchdog Starvation & 31-Byte PDU Budget Audit Test
    # -------------------------------------------------------------------------
    def test_watchdog_and_pdu_budget(self):
        """
        Verify watchdog starvation timing and BLE advertisement PDU constraint:
        - Watchdog starvation command 'w' suppresses notifications for >= 4.5s (23 ticks @ 5 Hz).
        - While starving, tick() returns None to indicate suppressed transmission.
        - Resumes normal target emission after starvation expires.
        - Legacy BLE advertising PDU budget <= 31 bytes.
        - Enforces that adding 6a4e2f00 to advertisement would violate 31B limit.
        """
        engine = RadarKinematicsEngine(tick_rate_hz=5.0)  # 200ms per tick
        engine.spawn_preset('c')
        self.assertEqual(len(engine.targets), 1)

        # Trigger 4.5s starvation -> 23 ticks
        engine.trigger_watchdog_starvation(duration_sec=4.5)
        self.assertTrue(engine.is_starving())

        # For 23 ticks, tick() must return None (notification suppressed)
        for tick_idx in range(23):
            self.assertTrue(engine.is_starving(), f"Must be starving at tick {tick_idx}")
            result = engine.tick()
            self.assertIsNone(result, f"Tick {tick_idx} must return None during starvation")

        # Starvation now ended
        self.assertFalse(engine.is_starving())
        resumed = engine.tick()
        self.assertIsNotNone(resumed)
        self.assertIsInstance(resumed, list)

        # PDU Budget Calculation
        # Flags (3B) + 128-bit UUID (18B) + LocalName 'VariaSim' (10B) = 31B
        pdu_size = compute_advertising_pdu_size('VariaSim', [RADAR_SERVICE_UUID])
        self.assertEqual(pdu_size, 31, "Advertising PDU size for VariaSim must be exactly 31 bytes")
        self.assertLessEqual(pdu_size, 31, "Advertising PDU size must not exceed legacy 31-byte limit")

        # Proving invariant REQ-SIM-002.4: 6a4e2f00 must NOT be advertised
        pdu_with_control = compute_advertising_pdu_size('VariaSim', [RADAR_SERVICE_UUID, RADAR_CONTROL_SERVICE_UUID])
        self.assertGreater(pdu_with_control, 31, "Advertising both services exceeds 31-byte budget")
        self.assertEqual(pdu_with_control, 47)

        # Longer local name must exceed 31 bytes
        oversized = compute_advertising_pdu_size('VariaSimulator', [RADAR_SERVICE_UUID])
        self.assertGreater(oversized, 31, "14-char name must exceed 31-byte budget")

    # -------------------------------------------------------------------------
    # TST-SIM-002.6: Python Standard Library Compliance Test (AST Audit)
    # -------------------------------------------------------------------------
    def test_python_stdlib_compliance_ast(self):
        """
        Enforce TST-PRO-005.6: Zero non-stdlib external dependencies (no numpy, scipy, etc.).
        Inspects AST of device_testing/ble_radar_simulator.py and this test file.
        """
        files_to_check = [
            os.path.join(TOOLS_DIR, "ble_radar_simulator.py"),
            os.path.join(TOOLS_DIR, "test_ble_radar_simulator.py"),
        ]

        allowed_modules = {
            "sys", "os", "argparse", "math", "random", "re", "signal", "struct",
            "threading", "time", "dbus", "gi", "unittest", "ast", "ble_radar_simulator"
        }

        for file_path in files_to_check:
            with open(file_path, "r", encoding="utf-8") as f:
                tree = ast.parse(f.read(), filename=file_path)

            imported = set()
            for node in ast.walk(tree):
                if isinstance(node, ast.Import):
                    for alias in node.names:
                        imported.add(alias.name.split(".")[0])
                elif isinstance(node, ast.ImportFrom):
                    if node.module:
                        imported.add(node.module.split(".")[0])

            disallowed = imported - allowed_modules
            self.assertEqual(
                disallowed,
                set(),
                f"Disallowed third-party dependency found in {os.path.basename(file_path)}: {disallowed} (violates TST-PRO-005.6)"
            )

    # -------------------------------------------------------------------------
    # TST-SIM-002.7: CLI Flags & V2 Characteristic Encryption Flag Selection
    # -------------------------------------------------------------------------
    @tst("TST-SIM-002.7")
    def test_cli_pairable_and_v2_encryption_flags(self):
        """
        Verify CLI flag resolution and GATT characteristic security flags:
        - Default V2 mode enables pairable=True, V2 ['notify'], V1 ['notify'].
        - --no-pairable disables pairable; --v1 defaults pairable=False unless --pairable or RearVue model.
        - --require-bonding configures V2 (6a4e3204) with ['encrypt-notify'] while V1 (6a4e3203) stays ['notify'].
        - --v2-security secure-notify configures V2 with ['secure-notify'].
        """
        parser = build_arg_parser()

        cfg_default = resolve_simulator_config(parser.parse_args([]))
        self.assertTrue(cfg_default["pairable"])
        self.assertFalse(cfg_default["require_bonding"])
        self.assertEqual(cfg_default["v2_flags"], ["notify"])
        self.assertEqual(cfg_default["v1_flags"], ["notify"])

        cfg_no_pair = resolve_simulator_config(parser.parse_args(["--no-pairable"]))
        self.assertFalse(cfg_no_pair["pairable"])

        cfg_v1 = resolve_simulator_config(parser.parse_args(["--v1"]))
        self.assertFalse(cfg_v1["pairable"])

        cfg_v1_pair = resolve_simulator_config(parser.parse_args(["--v1", "--pairable"]))
        self.assertTrue(cfg_v1_pair["pairable"])

        cfg_rearvue = resolve_simulator_config(parser.parse_args(["--v1", "--model", "RearVue 820"]))
        self.assertTrue(cfg_rearvue["pairable"])

        cfg_bond = resolve_simulator_config(parser.parse_args(["--require-bonding"]))
        self.assertTrue(cfg_bond["pairable"])
        self.assertTrue(cfg_bond["require_bonding"])
        self.assertEqual(cfg_bond["v2_flags"], ["encrypt-notify"])
        self.assertEqual(cfg_bond["v1_flags"], ["notify"])

        cfg_secure = resolve_simulator_config(
            parser.parse_args(["--require-bonding", "--v2-security", "secure-notify"])
        )
        self.assertEqual(cfg_secure["v2_flags"], ["secure-notify"])
        self.assertEqual(cfg_secure["v1_flags"], ["notify"])

        cfg_sec_only = resolve_simulator_config(parser.parse_args(["--v2-security", "secure-notify"]))
        self.assertTrue(cfg_sec_only["require_bonding"])
        self.assertEqual(cfg_sec_only["v2_flags"], ["secure-notify"])

        with self.assertRaises(ValueError):
            resolve_simulator_config(parser.parse_args(["--reset-bond-only"]))
        with self.assertRaises(ValueError):
            resolve_v2_characteristic_flags(require_bonding=True, v2_security="notify")
        with self.assertRaises(ValueError):
            resolve_v2_characteristic_flags(v2_security="bogus-flag")

        # RadarService instantiation (bus=None) preserves V1 ['notify'] while enforcing V2 flags
        engine = RadarKinematicsEngine()
        svc_open = RadarService(None, 0, engine)
        self.assertEqual(svc_open.v2_char.flags, ["notify"])
        self.assertEqual(svc_open.v1_char.flags, ["notify"])

        svc_bonded = RadarService(None, 0, engine, require_bonding=True)
        self.assertEqual(svc_bonded.v2_char.flags, ["encrypt-notify"])
        self.assertEqual(svc_bonded.v1_char.flags, ["notify"])

        svc_secure = RadarService(None, 0, engine, v2_flags=["secure-notify"])
        self.assertEqual(svc_secure.v2_char.flags, ["secure-notify"])
        self.assertEqual(svc_secure.v1_char.flags, ["notify"])

        v2_custom = RadarV2Characteristic(None, 0, svc_bonded, flags=["encrypt-notify"])
        self.assertEqual(v2_custom.flags, ["encrypt-notify"])
        v1_char = RadarV1Characteristic(None, 1, svc_bonded)
        self.assertEqual(v1_char.flags, ["notify"])

    # -------------------------------------------------------------------------
    # TST-SIM-002.8: Adapter Pairable Lifecycle & Headless Just-Works Agent1
    # -------------------------------------------------------------------------
    @tst("TST-SIM-002.8")
    def test_adapter_pairable_lifecycle_and_just_works_agent(self):
        """
        Verify Adapter1.Pairable / PairableTimeout save+restore lifecycle and
        headless NoInputNoOutput Agent1 registration/unregistration & callbacks.
        """
        adapter_props = MagicMock()
        state = {"Pairable": False, "PairableTimeout": 180}

        def _get_prop(iface, prop):
            self.assertEqual(iface, ADAPTER_IFACE)
            return state[prop]

        def _set_prop(iface, prop, val):
            self.assertEqual(iface, ADAPTER_IFACE)
            state[prop] = bool(val) if prop == "Pairable" else int(val)

        adapter_props.Get.side_effect = _get_prop
        adapter_props.Set.side_effect = _set_prop

        pairable_mgr = AdapterPairableManager(adapter_props)
        pairable_mgr.enable()
        self.assertTrue(pairable_mgr.active)
        self.assertTrue(state["Pairable"])
        self.assertEqual(state["PairableTimeout"], 0)
        adapter_props.Set.assert_any_call(ADAPTER_IFACE, "PairableTimeout", dbus.UInt32(0))
        adapter_props.Set.assert_any_call(ADAPTER_IFACE, "Pairable", dbus.Boolean(True))

        pairable_mgr.restore()
        self.assertFalse(pairable_mgr.active)
        self.assertFalse(state["Pairable"])
        self.assertEqual(state["PairableTimeout"], 180)

        # Idempotent second restore does not emit extra Set calls
        set_count_after_restore = adapter_props.Set.call_count
        pairable_mgr.restore()
        self.assertEqual(adapter_props.Set.call_count, set_count_after_restore)

        # Rollback PairableTimeout if setting Pairable=True fails
        failing_props = MagicMock()
        failing_props.Get.side_effect = lambda _iface, prop: False if prop == "Pairable" else 120

        def _fail_on_pairable(_iface, prop, _val):
            if prop == "Pairable":
                raise RuntimeError("D-Bus Set Pairable failed")

        failing_props.Set.side_effect = _fail_on_pairable
        failing_mgr = AdapterPairableManager(failing_props)
        with self.assertRaises(RuntimeError):
            failing_mgr.enable()
        self.assertFalse(failing_mgr.active)
        failing_props.Set.assert_any_call(ADAPTER_IFACE, "PairableTimeout", dbus.UInt32(120))

        # Restore still attempts Pairable even if PairableTimeout restore raises
        partial_restore_props = MagicMock()
        partial_restore_props.Get.side_effect = lambda _iface, prop: False if prop == "Pairable" else 90
        calls = []

        def _partial_set(_iface, prop, val):
            calls.append((prop, val))
            if len(calls) > 2 and prop == "PairableTimeout":
                raise RuntimeError("timeout restore error")

        partial_restore_props.Set.side_effect = _partial_set
        partial_mgr = AdapterPairableManager(partial_restore_props)
        partial_mgr.enable()
        partial_mgr.restore()
        self.assertIn(("Pairable", dbus.Boolean(False)), calls)

        # Headless JustWorksAgent callbacks (bus=None)
        agent = JustWorksAgent(None)
        self.assertEqual(str(agent.get_path()), AGENT_PATH)
        dev_path = "/org/bluez/hci0/dev_AA_BB_CC_DD_EE_FF"
        self.assertEqual(agent.RequestPinCode(dev_path), "0000")
        self.assertEqual(int(agent.RequestPasskey(dev_path)), 0)
        agent.DisplayPinCode(dev_path, "1234")
        agent.DisplayPasskey(dev_path, 123456, 0)
        agent.RequestConfirmation(dev_path, 0)
        agent.RequestAuthorization(dev_path)
        agent.AuthorizeService(dev_path, RADAR_SERVICE_UUID)
        agent.Cancel()
        agent.Release()
        self.assertEqual(agent.authorized_devices, [dev_path])
        self.assertEqual(agent.confirmed_passkeys, [(dev_path, 0)])
        self.assertTrue(agent.canceled)
        self.assertTrue(agent.released)

        # AgentRegistrationManager normal register & unregister
        agent_manager_mock = MagicMock()
        reg_mgr = AgentRegistrationManager(agent_manager_mock, agent)
        reg_mgr.register()
        self.assertTrue(reg_mgr.registered)
        agent_manager_mock.RegisterAgent.assert_called_once_with(
            dbus.ObjectPath(AGENT_PATH), AGENT_CAPABILITY_NO_INPUT_NO_OUTPUT
        )
        agent_manager_mock.RequestDefaultAgent.assert_called_once_with(dbus.ObjectPath(AGENT_PATH))

        reg_mgr.unregister()
        self.assertFalse(reg_mgr.registered)
        agent_manager_mock.UnregisterAgent.assert_called_once_with(dbus.ObjectPath(AGENT_PATH))
        # Idempotent second unregister
        reg_mgr.unregister()
        self.assertEqual(agent_manager_mock.UnregisterAgent.call_count, 1)

        # AlreadyExists recovery + DoesNotExist tolerant unregister
        already_exists_exc = dbus.exceptions.DBusException("Already exists")
        already_exists_exc._dbus_error_name = BLUEZ_ERROR_ALREADY_EXISTS
        does_not_exist_exc = dbus.exceptions.DBusException("Does not exist")
        does_not_exist_exc._dbus_error_name = BLUEZ_ERROR_DOES_NOT_EXIST

        recovery_mgr_mock = MagicMock()
        recovery_mgr_mock.RegisterAgent.side_effect = [already_exists_exc, None]
        recovery_mgr_mock.RequestDefaultAgent.side_effect = RuntimeError("not privileged")
        recovery_mgr_mock.UnregisterAgent.side_effect = [None, does_not_exist_exc]

        reg_recovery = AgentRegistrationManager(recovery_mgr_mock, agent)
        reg_recovery.register()
        self.assertTrue(reg_recovery.registered)
        self.assertEqual(recovery_mgr_mock.RegisterAgent.call_count, 2)
        reg_recovery.unregister()
        self.assertFalse(reg_recovery.registered)

    # -------------------------------------------------------------------------
    # TST-SIM-002.9: Repeatable Bond Reset (--reset-bond) & MAC Normalization
    # -------------------------------------------------------------------------
    @tst("TST-SIM-002.9")
    def test_reset_bond_mac_normalization_and_remove_device(self):
        """
        Verify MAC address normalization, BlueZ device object path construction,
        Adapter1.RemoveDevice invocation, and graceful DoesNotExist handling.
        """
        self.assertEqual(normalize_mac_address("aa:bb:cc:dd:ee:ff"), "AA:BB:CC:DD:EE:FF")
        self.assertEqual(normalize_mac_address("aa-bb-cc-dd-ee-ff"), "AA:BB:CC:DD:EE:FF")
        self.assertEqual(normalize_mac_address("aa_bb_cc_dd_ee_ff"), "AA:BB:CC:DD:EE:FF")
        self.assertEqual(normalize_mac_address(" aabbccddeeff "), "AA:BB:CC:DD:EE:FF")

        for bad_mac in ("", "invalid", "AA:BB:CC", "GG:HH:II:JJ:KK:LL", None):
            with self.assertRaises(ValueError):
                normalize_mac_address(bad_mac)

        self.assertEqual(
            device_object_path("/org/bluez/hci0", "11-22-33-aa-bb-cc"),
            "/org/bluez/hci0/dev_11_22_33_AA_BB_CC",
        )
        with self.assertRaises(ValueError):
            device_object_path("", "AA:BB:CC:DD:EE:FF")

        adapter_iface = MagicMock()
        removed = remove_bonded_device(adapter_iface, "/org/bluez/hci0", "11:22:33:aa:bb:cc")
        self.assertTrue(removed)
        adapter_iface.RemoveDevice.assert_called_once_with(
            dbus.ObjectPath("/org/bluez/hci0/dev_11_22_33_AA_BB_CC")
        )

        # Graceful handling of org.bluez.Error.DoesNotExist
        does_not_exist = dbus.exceptions.DBusException("Device does not exist")
        does_not_exist._dbus_error_name = BLUEZ_ERROR_DOES_NOT_EXIST
        adapter_iface.RemoveDevice.side_effect = does_not_exist
        self.assertFalse(remove_bonded_device(adapter_iface, "/org/bluez/hci1", "aa-bb-cc-dd-ee-ff"))

        # Unexpected D-Bus error propagates
        other_err = dbus.exceptions.DBusException("Permission denied")
        other_err._dbus_error_name = "org.bluez.Error.Failed"
        adapter_iface.RemoveDevice.side_effect = other_err
        with self.assertRaises(dbus.exceptions.DBusException):
            remove_bonded_device(adapter_iface, "/org/bluez/hci0", "AA:BB:CC:DD:EE:FF")

    @tst("TST-CON-078.1")
    def test_rearvue_0x04_system_settings_query_write_and_stvzo_clamp(self):
        """
        Verify RearVue 820 6a4e2f11 command 0x04 query/write RMW preservation and StVZO threat_mode clamping.
        """
        engine = RadarKinematicsEngine(is_stvzo=False)
        engine.brake_light = 2  # FLASHING
        engine.orientation = 1  # HORIZONTAL
        svc = RadarControlService(None, 0, engine)
        write_char = svc.write_char
        write_char.StartNotify()

        emitted = []
        write_char.PropertiesChanged = lambda iface, changed, invalidated: emitted.append(list(changed["Value"]))

        # 1. 1-byte [0x04] query returns [0x20, 0x04, 0x01, 0x10, 0x09] (status=0x01 SUCCESS, threat=1, brake=2, orient=1)
        write_char.WriteValue(dbus.ByteArray([0x04]), {})
        self.assertEqual(emitted[-1], [0x20, 0x04, 0x01, 0x10, 0x09])

        # 2. 3-byte [0x04, 0x00, 0x09] disables threat_mode while preserving brake=2 & orient=1
        write_char.WriteValue(dbus.ByteArray([0x04, 0x00, 0x09]), {})
        self.assertEqual(engine.threat_mode, 0)
        self.assertEqual(engine.brake_light, 2)
        self.assertEqual(engine.orientation, 1)
        self.assertEqual(emitted[-1], [0x20, 0x04, 0x01, 0x00, 0x09])

        # 3. StVZO simulator clamps threat_mode = 0 even when client writes 0x10
        stvzo_engine = RadarKinematicsEngine(is_stvzo=True)
        stvzo_svc = RadarControlService(None, 0, stvzo_engine)
        stvzo_char = stvzo_svc.write_char
        stvzo_char.StartNotify()
        stvzo_emitted = []
        stvzo_char.PropertiesChanged = lambda iface, changed, invalidated: stvzo_emitted.append(list(changed["Value"]))
        stvzo_char.WriteValue(dbus.ByteArray([0x04, 0x10, 0x04]), {})
        self.assertEqual(stvzo_engine.threat_mode, 0)
        self.assertEqual(stvzo_emitted[-1], [0x20, 0x04, 0x01, 0x00, 0x04])


if __name__ == "__main__":
    unittest.main()
