#!/usr/bin/env python3
"""
device_testing/run_sys4_apk_integration.py
=================================
ASPICE SYS.4 Real APK System Interface Integration Verification Runner
(ATT-9520 / Finding C-06, REQ-PRO-140, TST-PRO-140).

Executes the 6 unified system interface integration measures (SYS-INT-001..006,
mapped 1:1 to SYS-IF-01..06) against the real debug APK (com.atrainingtracker.debug)
on emulator-5554 via AndroidJUnit4 instrumentation
(SystemInterfaceIntegrationAndroidTest), verifies host BLE/GPS simulator wire
parity via SimulatorSelfTestRunner, inspects emulator logcat for crashes/ANRs,
and writes commit-SHA & UTC-timestamp-bound evidence JSON with
executes_android_app=True.

Pure Python 3 standard library + repository tools only.
"""

import argparse
import datetime
import glob
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from typing import Any, Dict, List, Optional, Sequence, Tuple

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

from run_simulator_self_tests import SimulatorSelfTestRunner

TARGET_TEST_CLASS = "com.atrainingtracker.trainingtracker.SystemInterfaceIntegrationAndroidTest"
TARGET_PACKAGE = "com.atrainingtracker.debug"
DEFAULT_SERIAL = "emulator-5554"

# Unified 1:1 SYS-INT-001..006 <-> SYS-IF-01..06 specification catalog
SYS_INT_CATALOG: List[Dict[str, Any]] = [
    {
        "id": "SYS-INT-001",
        "sys_if": "SYS-IF-01",
        "name": "BLE GATT Telemetry, Radar Threat Stream & Watchdog Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-02"],
        "sysreqs": [
            "SYSREQ-TRK-001",
            "SYSREQ-TRK-002",
            "SYSREQ-TRK-007",
            "SYSREQ-TRK-011",
            "SYSREQ-TRK-012",
            "SYSREQ-DEX-007",
        ],
        "android_method": "sysInt001_bleGattTelemetryAndRadarWatchdog",
        "pass_criteria": (
            "BLE HR (0x2A37 BPM+RR), Cycling Power (0x2A63 Watts/Balance/Cadence), "
            "and Varia Radar V2 (6a4e3204) packets decode into MySensorManager and "
            "RadarStateRepository on APK ART runtime; 3,500 ms watchdog transitions to DISCONNECTED_ERROR."
        ),
    },
    {
        "id": "SYS-INT-002",
        "sys_if": "SYS-IF-02",
        "name": "ANT+ Wireless IPC Radar Decoding & Bike Light Control Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-03"],
        "sysreqs": ["SYSREQ-TRK-001", "SYSREQ-TRK-007"],
        "android_method": "sysInt002_antPlusRadarIpcAndLightControl",
        "pass_criteria": (
            "ANT+ Radar (0x28) Page 0x30 multi-target frames decode into RadarStateRepository "
            "(source=ANT_PLUS) with watchdog fail-safe; ANT+ Bike Light (0x23) builds valid "
            "mode-control command payloads and honors device filtering."
        ),
    },
    {
        "id": "SYS-INT-003",
        "sys_if": "SYS-IF-03",
        "name": "GNSS Location Provider Acquisition & Null-Island Rejection Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-04"],
        "sysreqs": [
            "SYSREQ-TRK-003",
            "SYSREQ-TRK-004",
            "SYSREQ-TRK-008",
            "SYSREQ-TRK-009",
        ],
        "android_method": "sysInt003_gnssLocationProviderAndNullIslandRejection",
        "pass_criteria": (
            "GeoUtils.isValidGpsCoordinate(0.0, 0.0) rejects null-island coordinates while accepting "
            "Munich fixes; SpeedAndLocationDevice_GPS binds Android LocationManager.GPS_PROVIDER on "
            "APK runtime and propagates consecutive Munich route fixes into MySensorManager "
            "LATITUDE/LONGITUDE/SPEED_mps/DISTANCE_m."
        ),
    },
    {
        "id": "SYS-INT-004",
        "sys_if": "SYS-IF-04",
        "name": "Platform Lifecycle, Foreground Service, Barometer & Safety Audio Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-04"],
        "sysreqs": [
            "SYSREQ-TRK-005",
            "SYSREQ-TRK-006",
            "SYSREQ-TRK-007",
            "SYSREQ-TRK-008",
            "SYSREQ-TRK-009",
            "SYSREQ-TRK-010",
            "SYSREQ-TRK-012",
            "SYSREQ-TRK-013",
        ],
        "android_method": "sysInt004_platformFgsBarometerAndAudioLifecycle",
        "pass_criteria": (
            "MainActivityWithNavigation launches and TrackerService enters active Foreground Service "
            "state with live OS notification, barometric altitude sensor initialization, and "
            "USAGE_MEDIA/USAGE_ALARM audio attributes, followed by clean stop and workout cleanup."
        ),
    },
    {
        "id": "SYS-INT-005",
        "sys_if": "SYS-IF-05",
        "name": "Cloud REST (Strava Upload/Rate-Limit & Open-Meteo DEM) Mocked Endpoint Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-05"],
        "sysreqs": [
            "SYSREQ-DEX-003",
            "SYSREQ-DEX-004",
            "SYSREQ-DEX-006",
            "SYSREQ-DEX-008",
        ],
        "android_method": "sysInt005_cloudRestStravaAndDemMockEndpoint",
        "pass_criteria": (
            "StravaUploader multipart FIT upload (/api/v3/uploads -> 201, poll -> ready) persists "
            "strava_activity_id in real APK SQLite and classifies HTTP 429/503 retryably; "
            "ElevationService parses mocked Open-Meteo DEM response into ElevationCacheDatabaseManager."
        ),
    },
    {
        "id": "SYS-INT-006",
        "sys_if": "SYS-IF-06",
        "name": "Persistent Storage, SQLite VFS, Multi-Format Export & Backup Security Integration",
        "interfacing_elements": ["SYS-EL-01", "SYS-EL-04"],
        "sysreqs": [
            "SYSREQ-TRK-003",
            "SYSREQ-TRK-008",
            "SYSREQ-TRK-010",
            "SYSREQ-TRK-011",
            "SYSREQ-TRK-012",
            "SYSREQ-TRK-013",
            "SYSREQ-DEX-001",
            "SYSREQ-DEX-002",
            "SYSREQ-DEX-005",
            "SYSREQ-DEX-006",
            "SYSREQ-DEX-007",
            "SYSREQ-DEX-008",
        ],
        "android_method": "sysInt006_sqlitePersistenceExportAndBackupSecurity",
        "pass_criteria": (
            "Real Android SQLite workout exports decodable FIT (Garmin Decode CRC valid), well-formed "
            "TCX/GPX XML, and CSV; BackupManager .attbackup excludes auth_credentials_prefs.xml; "
            "SecureZipExtractor rejects Zip Slip path traversal."
        ),
    },
]

LOGCAT_CRASH_PATTERNS = (
    re.compile(r"FATAL EXCEPTION", re.IGNORECASE),
    re.compile(r"ANR in com\.atrainingtracker\.debug"),
    re.compile(r"ForegroundServiceDidNotStartInTimeException"),
    re.compile(r"ForgottenCoroutineScopeException"),
    re.compile(r"AndroidRuntime.*com\.atrainingtracker\.debug"),
)


def get_git_commit(repo_root: str = REPO_ROOT) -> str:
    try:
        res = subprocess.run(
            ["git", "-C", repo_root, "rev-parse", "HEAD"],
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
        if res.returncode == 0 and res.stdout.strip():
            return res.stdout.strip()
    except Exception:
        pass
    return "UNKNOWN"


def check_logcat_clean(logcat_text: str) -> Tuple[bool, List[str]]:
    """Inspect emulator logcat output for fatal crashes, ANRs, or FGS exceptions."""
    findings: List[str] = []
    for line in logcat_text.splitlines():
        if any(pat.search(line) for pat in LOGCAT_CRASH_PATTERNS):
            findings.append(line.strip()[:240])
            if len(findings) >= 20:
                break
    return len(findings) == 0, findings


def evaluate_logcat_result(returncode: int, stdout: str, stderr: str = "") -> Tuple[bool, List[str]]:
    """Fail closed when adb logcat -d exits non-zero; otherwise inspect logcat text."""
    if returncode != 0:
        detail = stderr.strip()[:200] or "no stderr output"
        return False, [f"adb logcat -d failed with exit code {returncode}: {detail}"]
    return check_logcat_clean(stdout)


def parse_connected_junit_xml(xml_paths: Sequence[str]) -> Dict[str, Dict[str, Any]]:
    """Parse AndroidJUnit4 connectedDebugAndroidTest XML files keyed by test method name."""
    parsed: Dict[str, Dict[str, Any]] = {}
    for path in xml_paths:
        if not os.path.isfile(path):
            continue
        root = ET.parse(path).getroot()
        suites = [root] if root.tag == "testsuite" else list(root.findall("testsuite"))
        for suite in suites:
            for tc in suite.findall("testcase"):
                classname = tc.attrib.get("classname", "")
                if classname and not classname.endswith("SystemInterfaceIntegrationAndroidTest"):
                    continue
                method = tc.attrib.get("name", "").strip()
                if not method:
                    continue
                try:
                    duration_ms = round(float(tc.attrib.get("time", "0")) * 1000.0, 2)
                except ValueError:
                    duration_ms = 0.0
                failure_el = tc.find("failure")
                error_el = tc.find("error")
                skipped_el = tc.find("skipped")
                if failure_el is not None:
                    status = "FAIL"
                    msg = (failure_el.attrib.get("message") or (failure_el.text or "")).strip()[:500]
                elif error_el is not None:
                    status = "FAIL"
                    msg = (error_el.attrib.get("message") or (error_el.text or "")).strip()[:500]
                elif skipped_el is not None:
                    status = "SKIPPED"
                    msg = (skipped_el.attrib.get("message") or "Test was skipped").strip()[:500]
                else:
                    status = "PASS"
                    msg = "Verified on real debug APK via AndroidJUnit4 instrumentation"
                parsed[method] = {
                    "classname": classname or TARGET_TEST_CLASS,
                    "method": method,
                    "status": status,
                    "passed": status == "PASS",
                    "duration_ms": duration_ms,
                    "message": msg,
                }
    return parsed


def build_sys4_evidence_report(
    method_results: Dict[str, Dict[str, Any]],
    git_commit: str,
    target_device: Dict[str, Any],
    simulator_parity: Dict[str, Any],
    logcat_clean: bool,
    logcat_findings: List[str],
    timestamp_utc: Optional[str] = None,
) -> Dict[str, Any]:
    """Assemble structured commit-SHA-bound ASPICE SYS.4 APK integration evidence JSON."""
    ts = timestamp_utc or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    test_results: Dict[str, Dict[str, Any]] = {}
    passed_count = 0
    failed_count = 0

    for spec in SYS_INT_CATALOG:
        method = spec["android_method"]
        measured = method_results.get(method)
        if measured is None:
            passed = False
            status = "NOT_EXECUTED"
            duration_ms = 0.0
            message = f"Instrumented test method {method} was not found in connected AndroidTest XML output"
        else:
            passed = bool(measured["passed"])
            status = measured["status"]
            duration_ms = float(measured["duration_ms"])
            message = measured["message"]

        if passed:
            passed_count += 1
        else:
            failed_count += 1

        test_results[spec["id"]] = {
            "sys_if": spec["sys_if"],
            "name": spec["name"],
            "interfacing_elements": spec["interfacing_elements"],
            "sysreqs": spec["sysreqs"],
            "android_test": f"{TARGET_TEST_CLASS}#{method}",
            "status": status,
            "passed": passed,
            "duration_ms": duration_ms,
            "pass_criteria": spec["pass_criteria"],
            "message": message,
        }

    executed_any = any(spec["android_method"] in method_results for spec in SYS_INT_CATALOG)
    overall_pass = (
        executed_any
        and failed_count == 0
        and passed_count == len(SYS_INT_CATALOG)
        and logcat_clean
        and bool(simulator_parity.get("passed", False))
    )

    return {
        "schema_version": "2.0.0",
        "title": "ASPICE SYS.4 Real APK System Interface Integration Verification Report",
        "classification": "sys4-apk-emulator-integration",
        "executes_android_app": executed_any,
        "release_gate": True,
        "target_package": TARGET_PACKAGE,
        "instrumentation_class": TARGET_TEST_CLASS,
        "target_device": target_device,
        "timestamp": ts,
        "timestamp_utc": ts,
        "git_commit": git_commit,
        "overall_status": "PASS" if overall_pass else "FAIL",
        "total_test_cases": len(SYS_INT_CATALOG),
        "passed_test_cases": passed_count,
        "failed_test_cases": failed_count,
        "logcat_clean": logcat_clean,
        "logcat_findings": logcat_findings,
        "simulator_wire_parity": simulator_parity,
        "test_results": test_results,
    }


def _adb_getprop(serial: str, prop: str) -> str:
    try:
        res = subprocess.run(
            ["adb", "-s", serial, "shell", "getprop", prop],
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
        if res.returncode == 0:
            return res.stdout.strip()
    except Exception:
        pass
    return "UNKNOWN"


def run_simulator_wire_parity() -> Dict[str, Any]:
    """Run non-gating pure-Python simulator self-tests to confirm wire-format parity."""
    runner = SimulatorSelfTestRunner(verbose=False)
    ok = runner.execute_all()
    return {
        "classification": "developer-simulator-self-tests",
        "executes_android_app": False,
        "passed": ok,
        "total": len(runner.results),
        "passed_count": sum(1 for r in runner.results.values() if r["passed"]),
        "test_ids": sorted(runner.results.keys()),
    }


HEX_SHA_RE = re.compile(r"^[0-9a-fA-F]{7,40}$")


def validate_emulator_serial(serial: str) -> str:
    """Enforce Rule 7.6 emulator-only policy for autonomous SYS.4 runs (ATT-10278 / G-03)."""
    cleaned = str(serial or "").strip()
    if not cleaned.startswith("emulator-"):
        raise ValueError(
            f"Refusing non-emulator target serial '{serial}'. "
            "Autonomous SYS.4 verification is strictly restricted to emulator-* devices (Rule 7.6 / ATT-10278)."
        )
    return cleaned


def execute_live_emulator_sys4(
    repo_root: str = REPO_ROOT,
    serial: str = DEFAULT_SERIAL,
) -> Tuple[Dict[str, Dict[str, Any]], Dict[str, Any], bool, List[str]]:
    """Execute SystemInterfaceIntegrationAndroidTest on the real APK on emulator-5554."""
    serial = validate_emulator_serial(serial)
    xml_dir = os.path.join(repo_root, "app", "build", "outputs", "androidTest-results", "connected", "debug")
    for stale in glob.glob(os.path.join(xml_dir, "**", "*.xml"), recursive=True):
        try:
            os.remove(stale)
        except OSError:
            pass

    target_device = {
        "serial": serial,
        "model": _adb_getprop(serial, "ro.product.model"),
        "android_version": _adb_getprop(serial, "ro.build.version.release"),
        "api_level": _adb_getprop(serial, "ro.build.version.sdk"),
        "abi": _adb_getprop(serial, "ro.product.cpu.abi"),
    }

    subprocess.run(["adb", "-s", serial, "logcat", "-c"], check=False, timeout=15)
    subprocess.run(
        ["adb", "-s", serial, "shell", "appops", "set", TARGET_PACKAGE, "android:mock_location", "allow"],
        check=False,
        timeout=15,
    )

    env = os.environ.copy()
    env["ANDROID_SERIAL"] = serial
    gradle_cmd = [
        "./gradlew",
        ":app:connectedPlayDebugAndroidTest",
        f"-Pandroid.testInstrumentationRunnerArguments.class={TARGET_TEST_CLASS}",
    ]
    proc = subprocess.run(
        gradle_cmd,
        cwd=repo_root,
        env=env,
        capture_output=True,
        text=True,
        timeout=900,
        check=False,
    )
    if proc.stdout:
        print(proc.stdout[-4000:])
    if proc.returncode != 0 and proc.stderr:
        print(proc.stderr[-2000:], file=sys.stderr)

    logcat_proc = subprocess.run(
        ["adb", "-s", serial, "logcat", "-d", "-v", "time"],
        capture_output=True,
        text=True,
        timeout=30,
        check=False,
    )
    logcat_clean, logcat_findings = evaluate_logcat_result(
        logcat_proc.returncode,
        logcat_proc.stdout,
        logcat_proc.stderr,
    )

    xml_files = sorted(glob.glob(os.path.join(xml_dir, "**", "*.xml"), recursive=True))
    method_results = parse_connected_junit_xml(xml_files)
    return method_results, target_device, logcat_clean, logcat_findings


def write_json_report(report: Dict[str, Any], output_path: str) -> None:
    parent = os.path.dirname(os.path.abspath(output_path))
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as fh:
        json.dump(report, fh, indent=2)
        fh.write("\n")
    print(f"Wrote SYS.4 APK integration evidence: {output_path}")


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Execute real ASPICE SYS.4 integration verification (SYS-INT-001..006) on the debug APK."
    )
    parser.add_argument(
        "--output",
        default=os.path.join(REPO_ROOT, "docs", "engineering", "test_evidence", "sys4_integration_results.json"),
        help="Destination JSON path for commit-SHA-bound SYS.4 APK evidence.",
    )
    parser.add_argument(
        "--release-copy",
        default=None,
        help="Optional secondary JSON copy path (e.g. docs/releases/V5.0.0/system_integration_results.json).",
    )
    parser.add_argument(
        "--serial",
        default=DEFAULT_SERIAL,
        help="Target emulator serial (default: emulator-5554).",
    )
    parser.add_argument(
        "--from-xml",
        nargs="+",
        default=None,
        help="Parse pre-existing connectedDebugAndroidTest JUnit XML file(s) instead of invoking Gradle/ADB.",
    )
    parser.add_argument(
        "--commit-sha",
        default=None,
        help="Explicit 7-40 hex git commit SHA that produced --from-xml artifacts (required with --from-xml; ATT-10278).",
    )
    parser.add_argument(
        "--logcat-file",
        default=None,
        help="Path to captured emulator logcat file for --from-xml verification (required for PASS; ATT-10278).",
    )
    args = parser.parse_args(argv)

    try:
        validated_serial = validate_emulator_serial(args.serial)
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        return 1

    sim_parity = run_simulator_wire_parity()

    if args.from_xml:
        sha_clean = str(args.commit_sha or "").strip()
        if not HEX_SHA_RE.match(sha_clean):
            print(
                "Error: --from-xml requires an explicit 7-40 hex --commit-sha binding the XML artifacts "
                "to the exact tested commit (refusing silent HEAD stamping; ATT-10278 / G-03).",
                file=sys.stderr,
            )
            return 1
        commit_sha = sha_clean
        method_results = parse_connected_junit_xml(args.from_xml)
        target_device = {
            "serial": validated_serial,
            "model": "from-junit-xml",
            "android_version": "unknown",
            "api_level": "unknown",
            "abi": "unknown",
        }
        if not args.logcat_file:
            logcat_clean, logcat_findings = (
                False,
                ["--from-xml invoked without --logcat-file: logcat not verified (ATT-10278 / G-03)."],
            )
        elif not os.path.isfile(args.logcat_file):
            logcat_clean, logcat_findings = (
                False,
                [f"--logcat-file not found or unreadable: {args.logcat_file}"],
            )
        else:
            try:
                with open(args.logcat_file, "r", encoding="utf-8", errors="replace") as lfh:
                    logcat_clean, logcat_findings = check_logcat_clean(lfh.read())
            except OSError as err:
                logcat_clean, logcat_findings = False, [f"Failed reading --logcat-file '{args.logcat_file}': {err}"]
    else:
        commit_sha = get_git_commit(REPO_ROOT)
        method_results, target_device, logcat_clean, logcat_findings = execute_live_emulator_sys4(
            repo_root=REPO_ROOT,
            serial=validated_serial,
        )

    report = build_sys4_evidence_report(
        method_results=method_results,
        git_commit=commit_sha,
        target_device=target_device,
        simulator_parity=sim_parity,
        logcat_clean=logcat_clean,
        logcat_findings=logcat_findings,
    )
    write_json_report(report, args.output)
    if args.release_copy:
        write_json_report(report, args.release_copy)

    print(
        f"SYS.4 APK Integration Verdict: {report['overall_status']} "
        f"({report['passed_test_cases']}/{report['total_test_cases']} passed, "
        f"executes_android_app={report['executes_android_app']}, logcat_clean={report['logcat_clean']})"
    )
    return 0 if report["overall_status"] == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
