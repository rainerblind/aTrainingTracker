#!/usr/bin/env python3
"""
BLE Cycling Power Simulator for aTrainingTracker
Emulates a Bluetooth Low Energy Cycling Power Service (UUID 0x1818) with:
- Cycling Power Measurement (UUID 0x2A63)
- Cycling Power Feature (UUID 0x2A65)
- Cycling Power Control Point (UUID 0x2A66) — CPS v1.1 Indications (0x0C, 0x10, 0x04, 0x05 -> 0x20)
- Cycling Power Sensor Location (UUID 0x2A5D)

Usage:
    python3 device_testing/ble_power_simulator.py [--spider]
"""

import argparse
import sys
import dbus
import dbus.exceptions
import dbus.mainloop.glib
import dbus.service
import threading
import time
from gi.repository import GLib

BLUEZ_SERVICE_NAME = 'org.bluez'
DBUS_OM_IFACE = 'org.freedesktop.DBus.ObjectManager'
DBUS_PROP_IFACE = 'org.freedesktop.DBus.Properties'

GATT_MANAGER_IFACE = 'org.bluez.GattManager1'
GATT_SERVICE_IFACE = 'org.bluez.GattService1'
GATT_CHRC_IFACE = 'org.bluez.GattCharacteristic1'
GATT_DESC_IFACE = 'org.bluez.GattDescriptor1'

LE_ADVERTISING_MANAGER_IFACE = 'org.bluez.LEAdvertisingManager1'
LE_ADVERTISEMENT_IFACE = 'org.bluez.LEAdvertisement1'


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
        self.local_name = 'ATT Power Sim'
        self.include_tx_power = False
        self.data = None
        if bus is not None:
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


CYCLING_POWER_SERVICE_UUID = '00001818-0000-1000-8000-00805f9b34fb'
CYCLING_POWER_MEASUREMENT_UUID = '00002a63-0000-1000-8000-00805f9b34fb'
CYCLING_POWER_FEATURE_UUID = '00002a65-0000-1000-8000-00805f9b34fb'
CYCLING_POWER_CONTROL_POINT_UUID = '00002a66-0000-1000-8000-00805f9b34fb'
SENSOR_LOCATION_UUID = '00002a5d-0000-1000-8000-00805f9b34fb'

FEATURE_BIT_PEDAL_POWER_BALANCE = 1 << 0
FEATURE_BIT_CRANK_REVOLUTION_DATA = 1 << 3
FEATURE_BIT_OFFSET_COMPENSATION = 1 << 9
FEATURE_BIT_CRANK_LENGTH_ADJUSTMENT = 1 << 12
FEATURE_BIT_ENHANCED_OFFSET_COMPENSATION = 1 << 19

OPCODE_SET_CRANK_LENGTH = 0x04
OPCODE_REQUEST_CRANK_LENGTH = 0x05
OPCODE_START_OFFSET_COMPENSATION = 0x0C
OPCODE_START_ENHANCED_OFFSET_COMPENSATION = 0x10
OPCODE_RESPONSE_CODE = 0x20

RESPONSE_SUCCESS = 0x01
RESPONSE_OP_CODE_NOT_SUPPORTED = 0x02
RESPONSE_INVALID_OPERAND = 0x03
RESPONSE_OPERATION_FAILED = 0x04
ENHANCED_FAILURE_INCORRECT_CALIBRATION_POSITION = 0x01


class CyclingPowerAdvertisement(Advertisement):
    def __init__(self, bus, index):
        super().__init__(bus, index, 'peripheral')
        # Standard 16-bit BLE UUID so Android's ScanFilter matches exactly like a physical sensor
        self.service_uuids = ['1818']
        self.local_name = 'ATT-Pwr'
        self.include_tx_power = False


class Application(dbus.service.Object):
    def __init__(self, bus):
        self.path = '/'
        self.services = []
        if bus is not None:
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
    def __init__(self, bus, index, uuid, flags, service):
        self.path = service.path + '/char' + str(index)
        self.bus = bus
        self.uuid = uuid
        self.service = service
        self.flags = flags
        self.descriptors = []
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
        pass


class CyclingPowerFeatureCharacteristic(Characteristic):
    # UUID 0x2A65: Cycling Power Feature
    # Bit 0: Pedal Power Balance (0x01), Bit 3: Crank Rev (0x08), Bit 9: Offset Comp (0x200),
    # Bit 12: Crank Length Adjustment (0x1000, omitted in spider mode), Bit 19: Enhanced Offset Comp (0x80000)
    def __init__(self, bus, index, service, spider_mode=False):
        super().__init__(bus, index, CYCLING_POWER_FEATURE_UUID, ['read'], service)
        self.spider_mode = bool(spider_mode)
        self._rebuild_value()

    def _rebuild_value(self):
        mask = (
            FEATURE_BIT_PEDAL_POWER_BALANCE
            | FEATURE_BIT_CRANK_REVOLUTION_DATA
            | FEATURE_BIT_OFFSET_COMPENSATION
            | FEATURE_BIT_ENHANCED_OFFSET_COMPENSATION
        )
        if not self.spider_mode:
            mask |= FEATURE_BIT_CRANK_LENGTH_ADJUSTMENT
        self.value = list(mask.to_bytes(4, byteorder='little'))

    def set_spider_mode(self, enabled):
        self.spider_mode = bool(enabled)
        self._rebuild_value()

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
    def ReadValue(self, options):
        mode = "Spider (no crank length)" if self.spider_mode else "Pedal (with crank length)"
        print(f"[*] Read CyclingPowerFeature (0x2A65) -> {mode} {self.value}")
        return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')


class CyclingPowerControlPointCharacteristic(Characteristic):
    # UUID 0x2A66: Cycling Power Control Point (CPS v1.1: write + indicate)
    def __init__(self, bus, index, service, meas_char, feature_char):
        super().__init__(bus, index, CYCLING_POWER_CONTROL_POINT_UUID, ['write', 'indicate'], service)
        self.meas_char = meas_char
        self.feature_char = feature_char
        self.indicating = False
        self.crank_length_half_mm = 345  # 172.5 mm in 0.5 mm units
        self.simulated_offset = 512      # Signed 16-bit zero-offset value
        self.last_indication = None

    def _build_response_payload(self, raw_bytes):
        if not raw_bytes:
            return [OPCODE_RESPONSE_CODE, 0x00, RESPONSE_INVALID_OPERAND]
        op = int(raw_bytes[0]) & 0xFF

        if op == OPCODE_START_OFFSET_COMPENSATION:
            if self.meas_char.cadence > 0:
                return [OPCODE_RESPONSE_CODE, op, RESPONSE_OPERATION_FAILED]
            offset_bytes = list(int(self.simulated_offset).to_bytes(2, byteorder='little', signed=True))
            return [OPCODE_RESPONSE_CODE, op, RESPONSE_SUCCESS] + offset_bytes

        if op == OPCODE_START_ENHANCED_OFFSET_COMPENSATION:
            if self.meas_char.cadence > 0:
                return [
                    OPCODE_RESPONSE_CODE,
                    op,
                    RESPONSE_OPERATION_FAILED,
                    ENHANCED_FAILURE_INCORRECT_CALIBRATION_POSITION,
                ]
            offset_bytes = list(int(self.simulated_offset).to_bytes(2, byteorder='little', signed=True))
            return [OPCODE_RESPONSE_CODE, op, RESPONSE_SUCCESS] + offset_bytes

        if op == OPCODE_REQUEST_CRANK_LENGTH:
            if self.feature_char.spider_mode:
                return [OPCODE_RESPONSE_CODE, op, RESPONSE_OP_CODE_NOT_SUPPORTED]
            crank_bytes = list(int(self.crank_length_half_mm).to_bytes(2, byteorder='little', signed=False))
            return [OPCODE_RESPONSE_CODE, op, RESPONSE_SUCCESS] + crank_bytes

        if op == OPCODE_SET_CRANK_LENGTH:
            if self.feature_char.spider_mode:
                return [OPCODE_RESPONSE_CODE, op, RESPONSE_OP_CODE_NOT_SUPPORTED]
            if len(raw_bytes) != 3:
                return [OPCODE_RESPONSE_CODE, op, RESPONSE_INVALID_OPERAND]
            units = (int(raw_bytes[1]) & 0xFF) | ((int(raw_bytes[2]) & 0xFF) << 8)
            if units < 220 or units > 475:  # 110.0 .. 237.5 mm in 0.5 mm units
                return [OPCODE_RESPONSE_CODE, op, RESPONSE_INVALID_OPERAND]
            self.crank_length_half_mm = units
            return [OPCODE_RESPONSE_CODE, op, RESPONSE_SUCCESS]

        return [OPCODE_RESPONSE_CODE, op, RESPONSE_OP_CODE_NOT_SUPPORTED]

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='aya{sv}')
    def WriteValue(self, value, options):
        raw_bytes = [int(b) & 0xFF for b in value]
        response = self._build_response_payload(raw_bytes)
        self.last_indication = response
        print(f"[*] Write CyclingPowerControlPoint (0x2A66): {raw_bytes} -> Indicate {response}")
        if self.indicating:
            dbus_val = dbus.Array([dbus.Byte(b) for b in response], signature='y')
            self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': dbus_val}, [])

    @dbus.service.method(GATT_CHRC_IFACE)
    def StartNotify(self):
        self.indicating = True
        print("[*] Client enabled 0x2A66 Control Point Indications.")

    @dbus.service.method(GATT_CHRC_IFACE)
    def StopNotify(self):
        self.indicating = False
        print("[*] Client disabled 0x2A66 Control Point Indications.")


class SensorLocationCharacteristic(Characteristic):
    # UUID 0x2A5D: Sensor Location (13 = Left and Right Pedals, 4 = Left Crank, 5 = Right Crank)
    def __init__(self, bus, index, service):
        super().__init__(bus, index, SENSOR_LOCATION_UUID, ['read'], service)
        self.value = [13]  # Left and Right Pedals

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
    def ReadValue(self, options):
        print(f"[*] Read SensorLocation (0x2A5D) -> Pedals")
        return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')


class CyclingPowerMeasurementCharacteristic(Characteristic):
    # UUID 0x2A63: Cycling Power Measurement
    def __init__(self, bus, index, service):
        super().__init__(bus, index, CYCLING_POWER_MEASUREMENT_UUID, ['notify'], service)
        self.notifying = False
        self.power = 200  # Watts
        self.cadence = 85  # RPM
        self.pedal_balance = 50.0  # Percentage Right (0.0..100.0) or None when disabled
        self.cumulative_crank_revs = 0
        self.last_crank_event_time = 0  # 1/1024 seconds
        self.timer_id = None

    def build_payload(self):
        # Flags: 16-bit uint (0x0020 = Crank Revolution Data Present)
        flags = 0x0020
        balance_bytes = []
        if self.pedal_balance is not None:
            flags |= 0x0001  # Pedal Power Balance Present (Bit 0). Bit 1 = 0 (Left Reference)
            raw_balance = max(0, min(200, int(round(self.pedal_balance * 2))))
            balance_bytes = [raw_balance]

        flags_bytes = list(flags.to_bytes(2, byteorder='little'))

        # Instantaneous Power: 16-bit signed integer
        power_clamped = max(-32768, min(32767, int(self.power)))
        power_bytes = list(power_clamped.to_bytes(2, byteorder='little', signed=True))

        # Crank revolution calculation
        if self.cadence > 0:
            revs_per_sec = self.cadence / 60.0
            self.cumulative_crank_revs = (self.cumulative_crank_revs + int(round(revs_per_sec))) % 65536
            # Event time in 1/1024s
            time_delta_1024 = int(round(1024.0 / revs_per_sec)) if revs_per_sec > 0 else 0
            self.last_crank_event_time = (self.last_crank_event_time + time_delta_1024) % 65536

        crank_rev_bytes = list(self.cumulative_crank_revs.to_bytes(2, byteorder='little'))
        crank_time_bytes = list(self.last_crank_event_time.to_bytes(2, byteorder='little'))

        payload = flags_bytes + power_bytes + balance_bytes + crank_rev_bytes + crank_time_bytes
        return dbus.Array([dbus.Byte(b) for b in payload], signature='y')

    def send_notification(self):
        if not self.notifying:
            return False
        val = self.build_payload()
        self.PropertiesChanged(GATT_CHRC_IFACE, {'Value': val}, [])
        return True

    @dbus.service.method(GATT_CHRC_IFACE)
    def StartNotify(self):
        if self.notifying:
            return
        self.notifying = True
        bal_str = f", Balance {self.pedal_balance:.1f}%" if self.pedal_balance is not None else ""
        print(f"[*] Client connected & subscribed to Cycling Power notifications! (Sende {self.power}W, {self.cadence}RPM{bal_str})")
        self.timer_id = GLib.timeout_add(1000, self.send_notification)

    @dbus.service.method(GATT_CHRC_IFACE)
    def StopNotify(self):
        if not self.notifying:
            return
        self.notifying = False
        print(f"[*] Client unsubscribed from notifications.")
        if self.timer_id:
            GLib.source_remove(self.timer_id)
            self.timer_id = None


class CyclingPowerService(Service):
    def __init__(self, bus, index, spider_mode=False):
        super().__init__(bus, index, CYCLING_POWER_SERVICE_UUID, True)
        self.measurement_char = CyclingPowerMeasurementCharacteristic(bus, 0, self)
        self.feature_char = CyclingPowerFeatureCharacteristic(bus, 1, self, spider_mode=spider_mode)
        self.control_point_char = CyclingPowerControlPointCharacteristic(
            bus, 3, self, self.measurement_char, self.feature_char
        )
        self.add_characteristic(self.measurement_char)
        self.add_characteristic(self.feature_char)
        self.add_characteristic(SensorLocationCharacteristic(bus, 2, self))
        self.add_characteristic(self.control_point_char)


DEVICE_INFO_SERVICE_UUID = '0000180a-0000-1000-8000-00805f9b34fb'
MANUFACTURER_NAME_UUID = '00002a29-0000-1000-8000-00805f9b34fb'


class ManufacturerNameCharacteristic(Characteristic):
    # UUID 0x2A29: Manufacturer Name String
    def __init__(self, bus, index, service):
        super().__init__(bus, index, MANUFACTURER_NAME_UUID, ['read'], service)
        self.value = [ord(c) for c in "ATT-Simulator"]

    @dbus.service.method(GATT_CHRC_IFACE, in_signature='a{sv}', out_signature='ay')
    def ReadValue(self, options):
        print("[*] Read ManufacturerName (0x2A29) -> 'ATT-Simulator'")
        return dbus.Array([dbus.Byte(b) for b in self.value], signature='y')


class DeviceInfoService(Service):
    def __init__(self, bus, index):
        super().__init__(bus, index, DEVICE_INFO_SERVICE_UUID, True)
        self.add_characteristic(ManufacturerNameCharacteristic(bus, 0, self))


def find_adapter(bus):
    remote_om = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, '/'), DBUS_OM_IFACE)
    objects = remote_om.GetManagedObjects()
    for o, props in objects.items():
        if GATT_MANAGER_IFACE in props.keys() and LE_ADVERTISING_MANAGER_IFACE in props.keys():
            return o
    return None


def format_status(meas_char):
    if meas_char.pedal_balance is not None:
        left = 100.0 - meas_char.pedal_balance
        right = meas_char.pedal_balance
        bal_desc = f"{right:.1f} % (L/R: {left:.0f}/{right:.0f})"
    else:
        bal_desc = "deaktiviert"
    return f" -> Leistung: {meas_char.power} W | Kadenz: {meas_char.cadence} RPM | Balance: {bal_desc}"


def handle_cli_command(line, meas_char):
    """
    Processes a single CLI line command against a CyclingPowerMeasurementCharacteristic.
    Returns tuple (status_msg, should_quit).
    """
    line = line.strip()
    if not line:
        return "", False

    if line == '+':
        meas_char.power += 10
    elif line == '-':
        meas_char.power = max(0, meas_char.power - 10)
    elif line.startswith('w'):
        try:
            meas_char.power = int(line[1:].strip())
        except ValueError:
            print("Ungültige Watt-Eingabe (z.B. w250)")
    elif line.startswith('c'):
        try:
            meas_char.cadence = int(line[1:].strip())
        except ValueError:
            print("Ungültige Cadence-Eingabe (z.B. c90)")
    elif line.startswith('b'):
        arg = line[1:].strip().lower()
        if arg == 'off':
            meas_char.pedal_balance = None
        else:
            try:
                val = float(arg)
                if 0.0 <= val <= 100.0:
                    meas_char.pedal_balance = val
                else:
                    print("Ungültiger Balance-Bereich: Erlaubt sind 0.0 bis 100.0 % (z.B. b 50, b 54, b 40, b off)")
            except ValueError:
                print("Ungültige Balance-Eingabe (z.B. b 50, b 54, b off)")
    elif line == 'q':
        return "Beende Simulator...", True
    else:
        print("Unbekannter Befehl (+, -, w<Zahl>, c<Zahl>, b <0-100> / b off, q)")

    return format_status(meas_char), False


def keyboard_input_loop(meas_char, loop):
    print("\n" + "=" * 65)
    print("  ATT BLE Cycling Power Simulator RUNNING")
    print("=" * 65)
    print("  Steuerung im Terminal:")
    print("    [+] / [-]         : Leistung um 10 W erhöhen / verringern")
    print("    [w<Zahl>]         : Exakte Wattzahl (z.B. w250 für 250 W)")
    print("    [c<Zahl>]         : Trittfrequenz (z.B. c90 für 90 RPM)")
    print("    [b <0-100>|off]   : Pedal Power Balance % (z.B. b 50, b 54, b off)")
    print("    [q]               : Beenden")
    print("=" * 65)
    print(format_status(meas_char) + "\n")

    while True:
        try:
            line = input().strip()
            msg, should_quit = handle_cli_command(line, meas_char)
            if msg:
                print(msg)
            if should_quit:
                loop.quit()
                break
        except (EOFError, KeyboardInterrupt):
            loop.quit()
            break


def main():
    parser = argparse.ArgumentParser(description="ATT BLE Cycling Power Simulator (0x1818 / 0x2A63 / 0x2A65 / 0x2A66)")
    parser.add_argument('--spider', action='store_true', help='Emulate spider power meter (omit 0x2A65 Bit 12 crank length)')
    args = parser.parse_args()

    dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
    bus = dbus.SystemBus()

    adapter = find_adapter(bus)
    if not adapter:
        print("[FEHLER] Kein Bluetooth-Adapter mit BLE-GATT-Unterstützung gefunden!")
        print("Stelle sicher, dass Bluetooth aktiviert ist (z.B. 'sudo systemctl start bluetooth').")
        sys.exit(1)

    adapter_props = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, adapter), DBUS_PROP_IFACE)
    adapter_props.Set('org.bluez.Adapter1', 'Powered', dbus.Boolean(True))

    service_manager = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, adapter), GATT_MANAGER_IFACE)
    ad_manager = dbus.Interface(bus.get_object(BLUEZ_SERVICE_NAME, adapter), LE_ADVERTISING_MANAGER_IFACE)

    app = Application(bus)
    cp_service = CyclingPowerService(bus, 0, spider_mode=args.spider)
    app.add_service(cp_service)
    app.add_service(DeviceInfoService(bus, 1))

    ad = CyclingPowerAdvertisement(bus, 0)

    loop = GLib.MainLoop()

    print("[*] Starte BLE Cycling Power Simulator (Build 20:04 Uhr)...")
    print("[*] Registriere GATT Application (Cycling Power 0x1818 & Device Info 0x180A)...")
    service_manager.RegisterApplication(app.get_path(), {},
                                        reply_handler=lambda: print("[OK] GATT Service registriert."),
                                        error_handler=lambda e: print(f"[FEHLER] GATT Fehler: {e}"))

    print(f"[*] Starte BLE Advertising als '{ad.local_name}' mit UUID {ad.service_uuids}...")
    ad_manager.RegisterAdvertisement(ad.get_path(), {},
                                     reply_handler=lambda: print("[OK] Advertising aktiv. Gerät ist jetzt sichtbar!"),
                                     error_handler=lambda e: print(f"[FEHLER] Advertising Fehler: {e}"))

    # Starte interaktive Tastatureingabe in separatem Thread
    input_thread = threading.Thread(target=keyboard_input_loop, args=(cp_service.measurement_char, loop), daemon=True)
    input_thread.start()

    try:
        loop.run()
    except KeyboardInterrupt:
        pass
    finally:
        try:
            ad_manager.UnregisterAdvertisement(ad.get_path())
        except Exception:
            pass


if __name__ == '__main__':
    main()
