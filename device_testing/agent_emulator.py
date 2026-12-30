#!/usr/bin/env python3
"""
agent_emulator.py - Android Emulator Lifecycle & Guardrail Manager (ATT-6506 / REQ-TST-004)

Manages Android emulator (emulator-5554) auto-boot, app permission configuration,
mock-location enablement, and golden database seeding for autonomous agent testing,
while enforcing a strict physical-phone guardrail in Phase 2.

Invariants:
- Strictly Python 3 standard library (no pip packages per TST-PRO-005.6).
- Zero production code modifications (app/src/main/ untouched).
- Prevents autonomous agents from modifying connected physical USB devices during Phase 2.
"""

import argparse
from contextlib import contextmanager
import fcntl
import json
import os
import re
import shutil
import subprocess
import sys
import time
from typing import Callable, Dict, Iterator, List, NamedTuple, Optional, Sequence, Tuple
import xml.etree.ElementTree as ET


DEFAULT_PACKAGE = "com.atrainingtracker.debug"
DEFAULT_AVD = "Pixel_8_Android_15"
FALLBACK_AVD = "Pixel_7_Android_36"
TARGET_SERIAL = "emulator-5554"
MIN_SDK_VERSION = 26
API_26_30_RANGE: Tuple[int, int] = (26, 30)
API_26_30_PREFERRED_AVDS: Tuple[str, ...] = (
    "Pixel_4_Android_11",
    "Pixel_3a_Android_10",
    "Pixel_3_Android_9",
    "Nexus_5X_Android_8",
)
API_26_30_ROBOLECTRIC_TEST_CLASS = (
    "com.atrainingtracker.trainingtracker.Api26To30PermissionBoundaryMatrixTest"
)
API_26_30_ROBOLECTRIC_SDKS: Tuple[int, ...] = (26, 28, 30, 31, 34)
DEFAULT_MAIN_ACTIVITY = "com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation"
DEFAULT_GOLDEN_DIR = os.path.join(os.path.dirname(__file__), "golden_db")
DEFAULT_EMULATOR_LOCK = "/tmp/att_emulator.lock"
DEFAULT_LOCK_TIMEOUT_SEC = 1800.0
EMULATOR_LOCK_ENV_VAR = "ATT_EMULATOR_LOCK_HELD"
EMULATOR_LOCK_OWNER_PID_ENV_VAR = "ATT_EMULATOR_LOCK_OWNER_PID"
EMULATOR_LOCK_PATH_ENV_VAR = "ATT_EMULATOR_LOCK_PATH"
SPRINT_LOCK_ENV_VAR = "ATT_SPRINT_LOCK_HELD"
SPRINT_LOCK_OWNER_PID_ENV_VAR = "ATT_SPRINT_LOCK_OWNER_PID"
SPRINT_LOCK_PATH_ENV_VAR = "ATT_SPRINT_LOCK_PATH"
LOCK_ENV_VARS_TO_STRIP = (
    EMULATOR_LOCK_ENV_VAR,
    EMULATOR_LOCK_OWNER_PID_ENV_VAR,
    EMULATOR_LOCK_PATH_ENV_VAR,
    SPRINT_LOCK_ENV_VAR,
    SPRINT_LOCK_OWNER_PID_ENV_VAR,
    SPRINT_LOCK_PATH_ENV_VAR,
)
DEFAULT_EMULATOR_TELEMETRY_PATH = os.path.expanduser("~/.cache/att_emulator_lock_telemetry.jsonl")
EMULATOR_TELEMETRY_ENV_VAR = "ATT_EMULATOR_TELEMETRY_PATH"

RUNTIME_BUILD_FILES = {
    "app/build.gradle",
    "app/build.gradle.kts",
    "build.gradle",
    "build.gradle.kts",
    "settings.gradle",
    "settings.gradle.kts",
    "gradle.properties",
    "gradle/libs.versions.toml",
    "app/proguard-rules.pro",
}
RUNTIME_PATH_SEGMENTS = (
    "/ui/",
    "/compose/",
    "/activities/",
    "/fragments/",
    "/dialogs/",
    "/views/",
    "/widgets/",
    "/notifications/",
    "/services/",
    "/tracker/",
    "/banalservice/",
    "/database/",
    "/receivers/",
    "/providers/",
    "/audio/",
    "/location/",
    "/cloud/",
    "/onlinecommunities/",
    "/smartwatch/",
    "/batterysaver/",
    "/monetization/",
)
RUNTIME_FILENAME_SUFFIXES = (
    "Screen.kt",
    "Screen.java",
    "Dialog.kt",
    "Dialog.java",
    "Sheet.kt",
    "Sheet.java",
    "Theme.kt",
    "Activity.kt",
    "Activity.java",
    "Fragment.kt",
    "Fragment.java",
    "Service.kt",
    "Service.java",
    "Receiver.kt",
    "Receiver.java",
    "Provider.kt",
    "Provider.java",
    "View.kt",
    "View.java",
    "Widget.kt",
    "Widget.java",
    "Application.kt",
    "Application.java",
    "Adapter.kt",
    "Adapter.java",
)
RUNTIME_CONTENT_RE = re.compile(
    r"@Composable\b|androidx\.compose\.|:\s*(?:AppCompat)?Activity\b|:\s*Fragment\b|"
    r":\s*Service\b|:\s*BroadcastReceiver\b|:\s*ContentProvider\b|"
    r"\bextends\s+(?:AppCompatActivity|ComponentActivity|Fragment|Service|BroadcastReceiver|ContentProvider)\b"
)


def _resolve_telemetry_path(lock_path: str, telemetry_path: Optional[str] = None) -> Optional[str]:
    """Resolves JSONL lock telemetry path; skips default file for custom test lock paths."""
    if telemetry_path is not None:
        return os.path.abspath(os.path.expanduser(telemetry_path)) if telemetry_path else None
    env_path = os.environ.get(EMULATOR_TELEMETRY_ENV_VAR)
    if env_path is not None:
        return os.path.abspath(os.path.expanduser(env_path)) if env_path else None
    if lock_path == DEFAULT_EMULATOR_LOCK:
        return os.path.abspath(DEFAULT_EMULATOR_TELEMETRY_PATH)
    return None


def _append_lock_telemetry(telemetry_file: Optional[str], record: Dict[str, object]) -> None:
    """Appends one lock telemetry JSON line best-effort (never fails the caller)."""
    if not telemetry_file:
        return
    try:
        parent = os.path.dirname(telemetry_file)
        if parent:
            os.makedirs(parent, exist_ok=True)
        with open(telemetry_file, "a", encoding="utf-8") as fh:
            fh.write(json.dumps(record, sort_keys=True) + "\n")
    except OSError:
        pass


def sanitized_daemon_env(base_env: Optional[Dict[str, str]] = None) -> Dict[str, str]:
    """Returns a copy of base_env with all ATT_*_LOCK_* env vars stripped for detached daemons (REQ-PRO-181.1)."""
    env = dict(os.environ if base_env is None else base_env)
    for key in LOCK_ENV_VARS_TO_STRIP:
        env.pop(key, None)
    return env


def _normalize_lock_path(lock_path: str) -> str:
    return os.path.realpath(os.path.abspath(str(lock_path)))


def _same_lock_path(path_a: str, path_b: str) -> bool:
    return _normalize_lock_path(path_a) == _normalize_lock_path(path_b)


def _is_ancestor_pid(target_pid: int) -> bool:
    """Returns True if target_pid (> 1) is an active ancestor of the current process."""
    if not isinstance(target_pid, int) or target_pid <= 1:
        return False
    cur = os.getpid()
    seen = set()
    while cur > 1 and cur not in seen:
        seen.add(cur)
        try:
            with open(f"/proc/{cur}/stat", "r", encoding="utf-8") as fh:
                stat_txt = fh.read()
            rparen = stat_txt.rfind(")")
            if rparen < 0:
                return False
            fields = stat_txt[rparen + 2:].split()
            ppid = int(fields[1])
        except (OSError, ValueError, IndexError):
            return False
        if ppid == target_pid:
            return True
        cur = ppid
    return False


def _is_flock_held_externally(lock_path: str) -> bool:
    """Returns True if another process currently holds an exclusive flock on lock_path."""
    if not os.path.exists(lock_path):
        return False
    try:
        fd = os.open(lock_path, os.O_RDWR, 0o600)
    except OSError:
        return False
    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        fcntl.flock(fd, fcntl.LOCK_UN)
        return False
    except (BlockingIOError, IOError, OSError):
        return True
    finally:
        try:
            os.close(fd)
        except OSError:
            pass


def _is_reentrant_emulator_lock(lock_path: str) -> bool:
    """Allow re-entrancy only for the default lock bound to this PID or an active ancestor holding the flock."""
    if not _same_lock_path(lock_path, DEFAULT_EMULATOR_LOCK):
        return False
    if os.environ.get(EMULATOR_LOCK_ENV_VAR) != "1":
        return False
    owner_raw = (os.environ.get(EMULATOR_LOCK_OWNER_PID_ENV_VAR) or "").strip()
    if not owner_raw:
        return False
    try:
        owner_pid = int(owner_raw)
    except ValueError:
        return False
    env_path = (os.environ.get(EMULATOR_LOCK_PATH_ENV_VAR) or "").strip()
    if env_path and not _same_lock_path(env_path, lock_path):
        return False
    if owner_pid == os.getpid():
        return True
    return _is_ancestor_pid(owner_pid) and _is_flock_held_externally(lock_path)


@contextmanager
def emulator_session_lock(
    lock_path: str = DEFAULT_EMULATOR_LOCK,
    timeout_sec: float = DEFAULT_LOCK_TIMEOUT_SEC,
    poll_interval_sec: float = 0.25,
    telemetry_path: Optional[str] = None,
) -> Iterator[None]:
    """
    Exclusive POSIX flock serializing all emulator-5554 lifecycle and UI sessions
    (installDebug + am start + uiautomator + input tap + screencap + logcat).

    Logs wait duration to stderr and appends wait/hold telemetry JSONL for empirical
    Option-2 evaluation (whether a 2nd headless emulator slot is warranted).

    Deadlock-prevention invariant (canonical lock hierarchy):
      /tmp/att_emulator.lock MUST always be acquired OUTSIDE /tmp/att_build_merge.lock.
      Nesting emulator_session_lock inside parallel_sprint_lock.py (ATT_SPRINT_LOCK_HELD=1)
      is rejected immediately to prevent AB-BA deadlocks across parallel lanes.
    """
    if _is_reentrant_emulator_lock(lock_path):
        yield
        return

    is_default_lock = _same_lock_path(lock_path, DEFAULT_EMULATOR_LOCK)
    if is_default_lock and (
        os.environ.get(SPRINT_LOCK_ENV_VAR) == "1"
        or bool((os.environ.get(SPRINT_LOCK_OWNER_PID_ENV_VAR) or "").strip())
    ):
        raise RuntimeError(
            "Lock-order inversion detected: ATT_SPRINT_LOCK_HELD=1 (/tmp/att_build_merge.lock) is already held. "
            "To prevent AB-BA deadlocks, always wrap emulator sessions with "
            "'python3 device_testing/agent_emulator.py exec --ensure -- ...' as the OUTER wrapper "
            "(never nest agent_emulator.py inside parallel_sprint_lock.py)."
        )

    lock_dir = os.path.dirname(os.path.abspath(lock_path))
    if lock_dir and not os.path.exists(lock_dir):
        os.makedirs(lock_dir, exist_ok=True)

    fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o600)
    try:
        os.fchmod(fd, 0o600)
    except OSError:
        pass

    resolved_tel = _resolve_telemetry_path(lock_path, telemetry_path)
    start_time = time.monotonic()
    acquired_at: Optional[float] = None
    wait_sec = 0.0
    contended = False
    warned = False
    prev_env = os.environ.get(EMULATOR_LOCK_ENV_VAR)
    prev_pid_env = os.environ.get(EMULATOR_LOCK_OWNER_PID_ENV_VAR)
    prev_path_env = os.environ.get(EMULATOR_LOCK_PATH_ENV_VAR)
    try:
        while True:
            try:
                fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
                acquired_at = time.monotonic()
                wait_sec = acquired_at - start_time
                contended = warned or wait_sec >= 0.05
                if is_default_lock:
                    os.environ[EMULATOR_LOCK_ENV_VAR] = "1"
                    os.environ[EMULATOR_LOCK_OWNER_PID_ENV_VAR] = str(os.getpid())
                    os.environ[EMULATOR_LOCK_PATH_ENV_VAR] = _normalize_lock_path(lock_path)
                print(
                    f"[emulator-lock] Acquired {lock_path} (wait={wait_sec:.3f}s, contended={str(contended).lower()})",
                    file=sys.stderr,
                    flush=True,
                )
                break
            except (BlockingIOError, IOError, OSError):
                elapsed = time.monotonic() - start_time
                if elapsed >= timeout_sec:
                    print(
                        f"[emulator-lock] Timeout after {elapsed:.3f}s waiting for {lock_path}",
                        file=sys.stderr,
                        flush=True,
                    )
                    _append_lock_telemetry(
                        resolved_tel,
                        {
                            "timestamp_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                            "lock_path": lock_path,
                            "pid": os.getpid(),
                            "wait_sec": round(elapsed, 4),
                            "hold_sec": 0.0,
                            "contended": True,
                            "timed_out": True,
                        },
                    )
                    raise TimeoutError(
                        f"Timeout ({timeout_sec:.1f}s) exceeded waiting for emulator session lock on {lock_path}"
                    )
                if not warned and elapsed >= 1.0:
                    print(
                        f"[emulator-lock] Waiting for exclusive emulator session lock on {lock_path} "
                        f"(held by another lane/Stage-6 reviewer)...",
                        file=sys.stderr,
                        flush=True,
                    )
                    warned = True
                time.sleep(poll_interval_sec)
        yield
    finally:
        if acquired_at is not None:
            hold_sec = time.monotonic() - acquired_at
            _append_lock_telemetry(
                resolved_tel,
                {
                    "timestamp_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                    "lock_path": lock_path,
                    "pid": os.getpid(),
                    "wait_sec": round(wait_sec, 4),
                    "hold_sec": round(hold_sec, 4),
                    "contended": contended,
                    "timed_out": False,
                },
            )
            if is_default_lock:
                for env_key, prev_val in (
                    (EMULATOR_LOCK_ENV_VAR, prev_env),
                    (EMULATOR_LOCK_OWNER_PID_ENV_VAR, prev_pid_env),
                    (EMULATOR_LOCK_PATH_ENV_VAR, prev_path_env),
                ):
                    if prev_val is None:
                        os.environ.pop(env_key, None)
                    else:
                        os.environ[env_key] = prev_val
        try:
            if acquired_at is not None:
                fcntl.flock(fd, fcntl.LOCK_UN)
        finally:
            os.close(fd)


def summarize_lock_telemetry(telemetry_path: Optional[str] = None) -> Dict[str, object]:
    """Aggregates /tmp/att_emulator.lock wait/hold telemetry for Option 2 capacity decisions."""
    path = telemetry_path or os.environ.get(EMULATOR_TELEMETRY_ENV_VAR) or DEFAULT_EMULATOR_TELEMETRY_PATH
    path = os.path.abspath(os.path.expanduser(path))
    waits: List[float] = []
    holds: List[float] = []
    contended_count = 0
    timeout_count = 0

    if os.path.isfile(path):
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            for raw in fh:
                raw = raw.strip()
                if not raw:
                    continue
                try:
                    entry = json.loads(raw)
                except ValueError:
                    continue
                w = float(entry.get("wait_sec", 0.0) or 0.0)
                h = float(entry.get("hold_sec", 0.0) or 0.0)
                waits.append(w)
                holds.append(h)
                if entry.get("contended"):
                    contended_count += 1
                if entry.get("timed_out"):
                    timeout_count += 1

    total = len(waits)
    sorted_waits = sorted(waits)
    p95_wait = sorted_waits[int(0.95 * (total - 1))] if total else 0.0
    return {
        "telemetry_path": path,
        "total_sessions": total,
        "contended_sessions": contended_count,
        "timeouts": timeout_count,
        "total_wait_sec": round(sum(waits), 3),
        "avg_wait_sec": round(sum(waits) / total, 3) if total else 0.0,
        "max_wait_sec": round(max(waits), 3) if total else 0.0,
        "p95_wait_sec": round(p95_wait, 3),
        "total_hold_sec": round(sum(holds), 3),
        "avg_hold_sec": round(sum(holds) / total, 3) if total else 0.0,
    }


def get_diff_changed_files(
    base_ref: str,
    head_ref: str = "HEAD",
    repo_root: Optional[str] = None,
) -> List[str]:
    """Returns sorted list of changed repo-relative file paths for git diff base_ref...head_ref."""
    cmd = ["git"]
    if repo_root:
        cmd.extend(["-C", repo_root])
    cmd.extend(["diff", "--name-only", f"{base_ref}...{head_ref}"])
    res = subprocess.run(cmd, capture_output=True, text=True, timeout=30)
    if res.returncode != 0:
        err = res.stderr.strip() or res.stdout.strip()
        raise RuntimeError(f"Failed to compute git diff {base_ref}...{head_ref}: {err}")
    return sorted({line.strip().replace("\\", "/") for line in res.stdout.splitlines() if line.strip()})


def classify_stage6_install_need(
    changed_files: Sequence[str],
    repo_root: Optional[str] = None,
) -> Dict[str, object]:
    """
    Determines whether Stage 6 Cold Review requires building & installing the debug APK
    onto the emulator (`installDebug`), or can skip it cleanly on non-UI / non-runtime diffs.

    Triggers installDebug whenever the diff touches any UI, Compose, Activity, Fragment,
    Manifest, Android resource/asset, Service/Receiver/Provider, runtime sensor/DB, or
    Gradle APK build configuration file.
    """
    matched: List[Dict[str, str]] = []
    for raw_path in changed_files:
        norm = raw_path.strip().replace("\\", "/")
        if not norm:
            continue
        base = os.path.basename(norm)
        reason: Optional[str] = None

        if norm in RUNTIME_BUILD_FILES:
            reason = "gradle_build_config"
        elif base == "AndroidManifest.xml" or norm.endswith("/AndroidManifest.xml"):
            reason = "android_manifest"
        elif norm.startswith(("app/src/main/res/", "app/src/main/assets/")):
            reason = "android_resource_or_asset"
        elif norm.startswith("app/src/main/"):
            if any(seg in norm for seg in RUNTIME_PATH_SEGMENTS):
                reason = "android_ui_or_runtime_package"
            elif base.endswith(RUNTIME_FILENAME_SUFFIXES) or "Compose" in base:
                reason = "android_component_filename"
            elif repo_root and norm.endswith((".kt", ".java")):
                full_path = os.path.join(repo_root, norm)
                if os.path.isfile(full_path):
                    try:
                        with open(full_path, "r", encoding="utf-8", errors="replace") as fh:
                            if RUNTIME_CONTENT_RE.search(fh.read()):
                                reason = "android_runtime_or_compose_symbol"
                    except OSError:
                        pass

        if reason:
            matched.append({"file": norm, "reason": reason})

    install_required = len(matched) > 0
    if install_required:
        summary = f"Android UI/runtime files touched ({len(matched)} of {len(changed_files)} changed file(s))"
    else:
        summary = f"Non-UI/non-runtime diff ({len(changed_files)} changed file(s)); installDebug can be skipped"

    return {
        "install_required": install_required,
        "changed_files_count": len(changed_files),
        "matched_files": matched,
        "reason": summary,
    }


def exec_locked_session(
    cmd: Sequence[str],
    ensure: bool = False,
    seed: bool = False,
    pre_test_hygiene: bool = False,
    preferred_avd: Optional[str] = None,
    boot_timeout_sec: int = 120,
    lock_timeout_sec: float = DEFAULT_LOCK_TIMEOUT_SEC,
    lock_path: str = DEFAULT_EMULATOR_LOCK,
    target_serial: str = TARGET_SERIAL,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
    telemetry_path: Optional[str] = None,
    skip_if_non_ui: bool = False,
    base_ref: Optional[str] = None,
    head_ref: str = "HEAD",
    repo_root: Optional[str] = None,
) -> int:
    """
    Executes a complete emulator verification session (e.g. installDebug + am start +
    uiautomator + taps + screencap + logcat) atomically under /tmp/att_emulator.lock.
    When `skip_if_non_ui` is True with `base_ref`, inspects `git diff base_ref...head_ref`
    before acquiring the emulator lock and skips cleanly with exit code 0 on non-UI diffs.
    """
    if not cmd:
        raise ValueError("exec requires a non-empty command after '--'.")

    if skip_if_non_ui:
        if not base_ref:
            raise ValueError("--skip-if-non-ui requires --base-ref (e.g. sprint/<SPRINT_NAME>).")
        changed = get_diff_changed_files(base_ref=base_ref, head_ref=head_ref, repo_root=repo_root)
        classification = classify_stage6_install_need(changed, repo_root=repo_root)
        if not classification["install_required"]:
            print(
                f"[emulator] Skipping emulator session ({classification['reason']}).",
                file=sys.stderr,
                flush=True,
            )
            return 0

    with emulator_session_lock(
        lock_path=lock_path,
        timeout_sec=lock_timeout_sec,
        telemetry_path=telemetry_path,
    ):
        active_serial = target_serial
        if ensure:
            active_serial = ensure_emulator(
                preferred_avd=preferred_avd,
                timeout_sec=boot_timeout_sec,
                target_serial=target_serial,
                adb_bin=adb_bin,
                seed=seed,
                package=package,
            )
        if pre_test_hygiene:
            prepare_emulator_pre_test_hygiene(
                serial=active_serial,
                package=package,
                adb_bin=adb_bin,
            )
        child_env = os.environ.copy()
        child_env["ANDROID_SERIAL"] = active_serial
        child_env["ATT_AGENT_MODE"] = "1"
        if _same_lock_path(lock_path, DEFAULT_EMULATOR_LOCK):
            child_env[EMULATOR_LOCK_ENV_VAR] = "1"
            child_env[EMULATOR_LOCK_OWNER_PID_ENV_VAR] = str(os.getpid())
            child_env[EMULATOR_LOCK_PATH_ENV_VAR] = _normalize_lock_path(lock_path)
        proc = subprocess.run(list(cmd), env=child_env, timeout=lock_timeout_sec)
        return proc.returncode

CORE_DATABASES = [
    "WorkoutSummaries.db",
    "RouteClusters.db",
    "Climbs.db",
    "PeriodSummaries.db",
    "HrvReadiness.db",
    "Devices.db",
    "Equipment.db",
    "SportType.db",
]

CORE_PERMISSIONS = [
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_CONNECT",
]


class AdbDevice:
    """Represents an attached ADB device."""

    def __init__(self, serial: str, state: str, is_emulator: bool, model: str = "", product: str = ""):
        self.serial = serial
        self.state = state
        self.is_emulator = is_emulator
        self.model = model
        self.product = product

    def __repr__(self) -> str:
        kind = "EMULATOR" if self.is_emulator else "PHYSICAL"
        return f"<AdbDevice {self.serial} ({kind}) state={self.state} model={self.model}>"


def parse_adb_devices(output: str) -> List[AdbDevice]:
    """Parses output of 'adb devices -l' into structured AdbDevice objects."""
    devices = []
    lines = output.strip().splitlines()
    for line in lines:
        line = line.strip()
        if not line or line.startswith("List of devices"):
            continue

        parts = line.split()
        if len(parts) < 2:
            continue

        serial = parts[0]
        state = parts[1]
        is_emulator = serial.startswith("emulator-")

        model = ""
        product = ""
        for token in parts[2:]:
            if token.startswith("model:"):
                model = token.split(":", 1)[1]
            elif token.startswith("product:"):
                product = token.split(":", 1)[1]

        devices.append(AdbDevice(serial, state, is_emulator, model, product))
    return devices


def get_adb_devices(adb_bin: str = "adb") -> List[AdbDevice]:
    """Runs 'adb devices -l' and returns parsed AdbDevice list."""
    try:
        res = subprocess.run([adb_bin, "devices", "-l"], capture_output=True, text=True, check=True, timeout=15)
        return parse_adb_devices(res.stdout)
    except Exception as e:
        raise RuntimeError(f"Failed to query ADB devices via '{adb_bin} devices -l': {e}")


def resolve_target_device(
    device_serial: Optional[str] = None,
    agent_mode: Optional[bool] = None,
    adb_bin: str = "adb",
) -> str:
    """
    Resolves the target ADB device serial respecting the Two-Tier Device Policy:
    1. If agent_mode is active (--agent or ATT_AGENT_MODE=1), strictly prohibits targeting physical USB phones.
    2. When multiple devices are attached, prioritizes 'emulator-5554' / running emulators.
    """
    if agent_mode is None:
        agent_mode = os.environ.get("ATT_AGENT_MODE") == "1"

    if device_serial is None:
        device_serial = os.environ.get("ANDROID_SERIAL")

    devices = get_adb_devices(adb_bin)

    if device_serial:
        serial = device_serial.strip()
        is_emu = serial.startswith("emulator-")
        if agent_mode and not is_emu:
            raise RuntimeError(
                f"Physical-Phone Guardrail Violation: Agent mode is active (ATT_AGENT_MODE=1 or --agent), "
                f"but target device '{serial}' is a physical USB device. Autonomous agents must target "
                f"an Android emulator (e.g. emulator-5554) during Stages 1–5!"
            )
        return serial

    # No serial specified: check connected emulators
    online_emulators = [d for d in devices if d.is_emulator and d.state == "device"]
    if online_emulators:
        for emu in online_emulators:
            if emu.serial == TARGET_SERIAL:
                return emu.serial
        return online_emulators[0].serial

    if agent_mode:
        raise RuntimeError(
            "Physical-Phone Guardrail Violation: Agent mode is active (ATT_AGENT_MODE=1 or --agent), "
            "but no Android emulator is running. Run 'python3 device_testing/agent_emulator.py ensure' to boot an emulator!"
        )

    # Non-agent mode: return physical device if present
    online_physical = [d for d in devices if not d.is_emulator and d.state == "device"]
    if online_physical:
        return online_physical[0].serial

    if devices:
        return devices[0].serial

    raise RuntimeError("No connected Android device found via ADB. Connect a device or run 'agent_emulator.py ensure'.")


def find_emulator_binary() -> str:
    """Locates the Android SDK emulator executable."""
    home_sdk = os.path.expanduser("~/Android/Sdk/emulator/emulator")
    if os.path.isfile(home_sdk) and os.access(home_sdk, os.X_OK):
        return home_sdk

    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk_root = os.environ.get(env_var)
        if sdk_root:
            bin_path = os.path.join(sdk_root, "emulator", "emulator")
            if os.path.isfile(bin_path) and os.access(bin_path, os.X_OK):
                return bin_path

    which_path = shutil.which("emulator")
    if which_path:
        return which_path

    raise FileNotFoundError(
        "Could not find Android SDK 'emulator' executable in ~/Android/Sdk/emulator, "
        "$ANDROID_HOME, $ANDROID_SDK_ROOT, or PATH."
    )


def get_available_avds(emulator_bin: Optional[str] = None) -> List[str]:
    """Returns list of installed Android Virtual Devices (AVDs)."""
    bin_path = emulator_bin or find_emulator_binary()
    try:
        res = subprocess.run([bin_path, "-list-avds"], capture_output=True, text=True, check=True, timeout=30)
        return [line.strip() for line in res.stdout.strip().splitlines() if line.strip()]
    except Exception as e:
        raise RuntimeError(f"Failed to query available AVDs via '{bin_path} -list-avds': {e}")


def is_boot_completed(serial: str, adb_bin: str = "adb") -> bool:
    """Checks if target device has completed sys.boot_completed."""
    try:
        res = subprocess.run(
            [adb_bin, "-s", serial, "shell", "getprop", "sys.boot_completed"],
            capture_output=True,
            text=True,
            timeout=5,
        )
        return res.stdout.strip() == "1"
    except Exception:
        return False


def tune_emulator_settings(serial: str, adb_bin: str = "adb") -> None:
    """Wakes keyguard and disables animation scales for deterministic Compose UI execution."""
    cmds = [
        ["shell", "input", "keyevent", "82"],  # Unlock / Menu
        ["shell", "settings", "put", "global", "window_animation_scale", "0.0"],
        ["shell", "settings", "put", "global", "transition_animation_scale", "0.0"],
        ["shell", "settings", "put", "global", "animator_duration_scale", "0.0"],
        ["shell", "settings", "put", "global", "verifier_verify_adb_installs", "0"],
        ["shell", "settings", "put", "global", "package_verifier_enable", "0"],
    ]
    for cmd in cmds:
        try:
            subprocess.run([adb_bin, "-s", serial] + cmd, capture_output=True, text=True, timeout=10)
        except Exception:
            pass


def ensure_emulator(
    preferred_avd: Optional[str] = None,
    timeout_sec: int = 120,
    target_serial: str = TARGET_SERIAL,
    adb_bin: str = "adb",
    seed: bool = False,
    package: str = DEFAULT_PACKAGE,
) -> str:
    """
    Ensures an emulator instance is running and fully booted.
    If not running, boots preferred AVD, waits for sys.boot_completed,
    tunes animation scales, optionally seeds databases, and returns serial.
    """
    devices = get_adb_devices(adb_bin)
    for d in devices:
        if d.is_emulator and d.state == "device":
            if is_boot_completed(d.serial, adb_bin):
                tune_emulator_settings(d.serial, adb_bin)
                if seed:
                    configure_app(d.serial, package=package, adb_bin=adb_bin)
                    seed_db(target_serial=d.serial, package=package, adb_bin=adb_bin)
                return d.serial

    # Boot emulator
    emu_bin = find_emulator_binary()
    avds = get_available_avds(emu_bin)
    if not avds:
        raise RuntimeError("No AVDs found. Please create an AVD such as Pixel_8_Android_15.")

    chosen_avd = preferred_avd
    if not chosen_avd:
        for cand in [DEFAULT_AVD, FALLBACK_AVD]:
            if cand in avds:
                chosen_avd = cand
                break
    if not chosen_avd:
        chosen_avd = avds[0]

    boot_cmd = [emu_bin, "-avd", chosen_avd]
    # Launch in background detached session with stripped lock env vars (REQ-PRO-181.1)
    subprocess.Popen(
        boot_cmd,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        start_new_session=True,
        env=sanitized_daemon_env(),
    )

    start_time = time.time()
    active_serial = None
    while time.time() - start_time < timeout_sec:
        devs = get_adb_devices(adb_bin)
        for d in devs:
            if d.is_emulator and d.state == "device":
                if is_boot_completed(d.serial, adb_bin):
                    active_serial = d.serial
                    break
        if active_serial:
            break
        time.sleep(2)

    if not active_serial:
        raise TimeoutError(f"Emulator failed to complete boot within {timeout_sec} seconds.")

    tune_emulator_settings(active_serial, adb_bin)

    if seed:
        configure_app(active_serial, package=package, adb_bin=adb_bin)
        seed_db(target_serial=active_serial, package=package, adb_bin=adb_bin)

    return active_serial


def wait_for_emulators_detached(
    serials: Sequence[str],
    adb_bin: str = "adb",
    timeout_sec: float = 15.0,
    poll_interval_sec: float = 0.25,
    devices_fn: Optional[Callable] = None,
    sleep_fn: Callable[[float], None] = time.sleep,
) -> List[str]:
    """
    Polls `adb devices` until every serial in `serials` disappears or `timeout_sec` elapses.
    Returns any serials still present in `adb devices` when the bounded wait finishes.
    """
    target_serials = [s for s in serials if s]
    if not target_serials:
        return []
    get_devs = devices_fn or get_adb_devices
    wait_budget = max(0.0, float(timeout_sec))
    step = max(0.05, float(poll_interval_sec))
    elapsed = 0.0
    remaining = list(target_serials)

    while True:
        try:
            current_serials = {d.serial for d in get_devs(adb_bin)}
            remaining = [s for s in target_serials if s in current_serials]
        except Exception:
            remaining = []
            break
        if not remaining or elapsed >= wait_budget:
            break
        iter_start = time.monotonic()
        sleep_dt = min(step, max(0.0, wait_budget - elapsed))
        sleep_fn(sleep_dt)
        actual_dt = time.monotonic() - iter_start
        elapsed += max(actual_dt, sleep_dt)

    return remaining


def shutdown_emulators(
    serial: Optional[str] = None,
    adb_bin: str = "adb",
    timeout_sec: int = 15,
    runner: Optional[Callable] = None,
    devices_fn: Optional[Callable] = None,
    sleep_fn: Callable[[float], None] = time.sleep,
    detach_timeout_sec: Optional[float] = None,
    poll_interval_sec: float = 0.25,
) -> Dict[str, object]:
    """
    Cleanly shuts down running Android emulator instances (`emulator-*`) via
    `adb -s <emu> emu kill` (with `adb -s <emu> shell reboot -p` fallback) and
    waits with a bounded timeout for stopped serials to detach from `adb devices`.

    Safety invariants (ATT-10241 / REQ-PRO-150.1):
    - Strictly refuses any non-emulator (physical USB) serial.
    - No-op with exit status `"noop"` when no emulator is running.
    - Handles missing/unreachable ADB gracefully without crashing Ceremony 2.
    """
    run_fn = runner or subprocess.run
    get_devs = devices_fn or get_adb_devices

    target: Optional[str] = None
    if serial is not None:
        target = serial.strip()
        if target and not target.startswith("emulator-"):
            raise RuntimeError(
                f"Physical-Phone Guardrail Violation: shutdown only targets 'emulator-*' instances, "
                f"refusing physical device '{target}'."
            )

    try:
        devices = list(get_devs(adb_bin))
    except Exception as exc:
        return {
            "status": "noop_adb_unavailable",
            "stopped": [],
            "failed": [],
            "still_attached": [],
            "skipped_physical": [],
            "warning": str(exc),
        }

    skipped_physical = [d.serial for d in devices if not d.is_emulator]
    emus = [
        d.serial
        for d in devices
        if d.is_emulator and (not target or d.serial == target)
    ]
    if not emus:
        return {
            "status": "noop",
            "stopped": [],
            "failed": [],
            "still_attached": [],
            "skipped_physical": skipped_physical,
        }

    stopped: List[str] = []
    failed: List[Dict[str, str]] = []
    for emu_serial in emus:
        if not emu_serial.startswith("emulator-"):
            continue
        killed = False
        last_err = ""
        try:
            res = run_fn(
                [adb_bin, "-s", emu_serial, "emu", "kill"],
                capture_output=True,
                text=True,
                timeout=timeout_sec,
            )
            if getattr(res, "returncode", 1) == 0:
                killed = True
            else:
                last_err = (getattr(res, "stderr", "") or getattr(res, "stdout", "") or "").strip()
        except Exception as exc:
            last_err = str(exc)

        if not killed:
            # Graceful ADB-scoped fallback (never touches host processes or physical phones)
            try:
                fb = run_fn(
                    [adb_bin, "-s", emu_serial, "shell", "reboot", "-p"],
                    capture_output=True,
                    text=True,
                    timeout=timeout_sec,
                )
                if getattr(fb, "returncode", 1) == 0:
                    killed = True
                else:
                    fb_err = (getattr(fb, "stderr", "") or getattr(fb, "stdout", "") or "").strip()
                    if fb_err:
                        last_err = f"{last_err}; fallback: {fb_err}" if last_err else fb_err
            except Exception as exc:
                last_err = f"{last_err}; fallback: {exc}" if last_err else str(exc)

        if killed:
            stopped.append(emu_serial)
        else:
            failed.append({"serial": emu_serial, "error": last_err or "emu kill failed"})

    wait_budget = max(0.0, float(timeout_sec if detach_timeout_sec is None else detach_timeout_sec))
    still_attached = wait_for_emulators_detached(
        stopped,
        adb_bin=adb_bin,
        timeout_sec=wait_budget,
        poll_interval_sec=poll_interval_sec,
        devices_fn=get_devs,
        sleep_fn=sleep_fn,
    )
    if still_attached:
        still_set = set(still_attached)
        stopped = [s for s in stopped if s not in still_set]
        for emu_serial in still_attached:
            failed.append(
                {
                    "serial": emu_serial,
                    "error": f"timed out waiting for '{emu_serial}' to detach from adb devices after {wait_budget:.1f}s",
                }
            )

    status = "ok" if not failed else ("partial_error" if stopped else "error")
    return {
        "status": status,
        "stopped": stopped,
        "failed": failed,
        "still_attached": still_attached,
        "skipped_physical": skipped_physical,
    }


def configure_app(
    serial: str = TARGET_SERIAL,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
) -> None:
    """Grants runtime permissions and sets mock location appops on emulator."""
    run_fn = runner or subprocess.run
    for perm in CORE_PERMISSIONS:
        run_fn(
            [adb_bin, "-s", serial, "shell", "pm", "grant", package, perm],
            capture_output=True,
            text=True,
            timeout=10,
        )

    # Set mock location appops for app and Android shell UID (2000)
    run_fn(
        [adb_bin, "-s", serial, "shell", "appops", "set", package, "android:mock_location", "allow"],
        capture_output=True,
        text=True,
        timeout=10,
    )
    run_fn(
        [adb_bin, "-s", serial, "shell", "appops", "set", "2000", "android:mock_location", "allow"],
        capture_output=True,
        text=True,
        timeout=10,
    )
    run_fn(
        [adb_bin, "-s", serial, "shell", "dumpsys", "deviceidle", "whitelist", f"+{package}"],
        capture_output=True,
        text=True,
        timeout=10,
    )


def sync_from_physical(
    source_serial: Optional[str] = None,
    golden_dir: str = DEFAULT_GOLDEN_DIR,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
) -> List[str]:
    """Pulls core SQLite databases non-destructively from physical device via run-as."""
    if not source_serial:
        devices = get_adb_devices(adb_bin)
        physical = [d for d in devices if not d.is_emulator and d.state == "device"]
        if not physical:
            raise RuntimeError("No physical Android device connected to sync databases from.")
        source_serial = physical[0].serial

    os.makedirs(golden_dir, exist_ok=True)
    synced_files = []

    for db_name in CORE_DATABASES:
        local_path = os.path.join(golden_dir, db_name)
        # Stream database non-destructively via exec-out run-as
        cmd = [adb_bin, "-s", source_serial, "exec-out", "run-as", package, "cat", f"databases/{db_name}"]
        try:
            res = subprocess.run(cmd, capture_output=True, timeout=15)
            if res.returncode == 0 and len(res.stdout) > 0 and not res.stdout.startswith(b"cat:"):
                with open(local_path, "wb") as f:
                    f.write(res.stdout)
                synced_files.append(db_name)
        except Exception:
            pass

    return synced_files


def seed_db(
    target_serial: str = TARGET_SERIAL,
    golden_dir: str = DEFAULT_GOLDEN_DIR,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
) -> List[str]:
    """Pushes golden databases to the target emulator via run-as."""
    if not os.path.isdir(golden_dir):
        # Auto-sync from physical device if connected
        try:
            sync_from_physical(golden_dir=golden_dir, package=package, adb_bin=adb_bin)
        except Exception:
            return []

    # Ensure target app databases directory exists
    subprocess.run(
        [adb_bin, "-s", target_serial, "shell", "run-as", package, "mkdir", "-p", "databases"],
        capture_output=True,
        text=True,
        timeout=10,
    )

    seeded = []
    for db_name in CORE_DATABASES:
        local_path = os.path.join(golden_dir, db_name)
        if not os.path.isfile(local_path) or os.path.getsize(local_path) == 0:
            continue

        remote_tmp = f"/data/local/tmp/{db_name}"
        # Push to tmp
        push_res = subprocess.run([adb_bin, "-s", target_serial, "push", local_path, remote_tmp], capture_output=True, timeout=60)
        if push_res.returncode != 0:
            continue

        # Copy into package database sandbox and adjust permissions
        install_cmd = (
            f"run-as {package} cp {remote_tmp} databases/{db_name} && "
            f"run-as {package} chmod 660 databases/{db_name} && "
            f"rm -f {remote_tmp}"
        )
        sub_res = subprocess.run(
            [adb_bin, "-s", target_serial, "shell", install_cmd],
            capture_output=True,
            text=True,
            timeout=10,
        )
        if sub_res.returncode == 0:
            seeded.append(db_name)

    return seeded


# =====================================================================
# C49-11 / ATT-10130: Pre-Test Hygiene, API 26-30 Inspection &
# Multi-Screen / Scrolled-Card / Dark-Mode Sweep Plan & Runner Helpers
# =====================================================================

_ANDROID_VERSION_TO_API: Dict[str, int] = {
    "8": 26,
    "8.0": 26,
    "8.1": 27,
    "9": 28,
    "9.0": 28,
    "10": 29,
    "10.0": 29,
    "11": 30,
    "11.0": 30,
    "12": 31,
    "12.0": 31,
    "12L": 32,
    "13": 33,
    "13.0": 33,
    "14": 34,
    "14.0": 34,
    "15": 35,
    "15.0": 35,
    "16": 36,
    "16.0": 36,
    "17": 37,
    "17.0": 37,
}

SWEEP_STRESS_LOCALES: Tuple[str, ...] = ("de", "pl", "ja")
SWEEP_SCREEN_CATEGORIES: Tuple[str, ...] = (
    "start",
    "drawer",
    "hrv",
    "morning_hrv",
    "settings",
    "display",
    "zones",
)


class SweepScreenSpec(NamedTuple):
    """Declarative specification for one multi-screen / scrolled-card / dark-mode sweep state."""

    screen_id: str
    category: str
    description: str
    open_drawer: bool = False
    drawer_labels: Tuple[str, ...] = ()
    expand_drawer_group_labels: Tuple[str, ...] = ()
    secondary_tap_labels: Tuple[str, ...] = ()
    scroll_swipes: int = 0
    dark_mode: bool = False
    locales: Tuple[str, ...] = ("de", "pl", "ja")


_SETTINGS_GROUP_LABELS: Tuple[str, ...] = ("Settings", "Einstellungen", "Ustawienia", "設定")


SWEEP_STRESS_SCREEN_SPECS: Tuple[SweepScreenSpec, ...] = (
    SweepScreenSpec(
        screen_id="dark_start",
        category="start",
        description="Start Tracking screen (Dark Mode)",
        open_drawer=False,
        drawer_labels=(),
        scroll_swipes=0,
        dark_mode=True,
        locales=("de", "pl"),
    ),
    SweepScreenSpec(
        screen_id="drawer",
        category="drawer",
        description="Navigation Drawer",
        open_drawer=True,
        drawer_labels=(),
        scroll_swipes=0,
        dark_mode=False,
        locales=("de", "pl", "ja"),
    ),
    SweepScreenSpec(
        screen_id="workouts_scrolled",
        category="workouts",
        description="Workouts list screen (scrolled)",
        open_drawer=True,
        drawer_labels=("Workouts", "Einheiten", "Treningi", "履歴"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de",),
    ),
    SweepScreenSpec(
        screen_id="hrv_scrolled",
        category="hrv",
        description="Periods & HRV Readiness overview (scrolled)",
        open_drawer=True,
        drawer_labels=("Periods", "Zeiträume", "Okresy", "期間"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de", "pl", "ja"),
    ),
    SweepScreenSpec(
        screen_id="dark_hrv_scrolled",
        category="hrv",
        description="Periods & HRV Readiness overview (Dark Mode, scrolled)",
        open_drawer=True,
        drawer_labels=("Periods", "Zeiträume", "Okresy", "期間"),
        scroll_swipes=1,
        dark_mode=True,
        locales=("de",),
    ),
    SweepScreenSpec(
        screen_id="morning_hrv_scrolled",
        category="morning_hrv",
        description="Morning HRV Check screen via Fitness & Physiology CTA (scrolled)",
        open_drawer=True,
        drawer_labels=("Fitness & Physiology", "Fitness & Physiologie", "Kondycja i fizjologia", "フィットネスと生理学"),
        secondary_tap_labels=("Measure Morning HRV", "Morgendliche HRV messen", "Zmierz poranne HRV", "朝のHRVを測定"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de", "pl", "ja"),
    ),
    SweepScreenSpec(
        screen_id="dark_morning_hrv_scrolled",
        category="morning_hrv",
        description="Morning HRV Check screen via Fitness & Physiology CTA (Dark Mode, scrolled)",
        open_drawer=True,
        drawer_labels=("Fitness & Physiology", "Fitness & Physiologie", "Kondycja i fizjologia", "フィットネスと生理学"),
        secondary_tap_labels=("Measure Morning HRV", "Morgendliche HRV messen", "Zmierz poranne HRV", "朝のHRVを測定"),
        scroll_swipes=1,
        dark_mode=True,
        locales=("de",),
    ),
    SweepScreenSpec(
        screen_id="settings_scrolled",
        category="settings",
        description="Expert Settings screen inside Settings drawer group (scrolled)",
        open_drawer=True,
        expand_drawer_group_labels=_SETTINGS_GROUP_LABELS,
        drawer_labels=("Expert Settings", "Experten-Einstellungen", "Ustawienia eksperckie", "エキスパート設定"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de", "pl"),
    ),
    SweepScreenSpec(
        screen_id="display_scrolled",
        category="display",
        description="Display Settings screen inside Settings drawer group (scrolled)",
        open_drawer=True,
        expand_drawer_group_labels=_SETTINGS_GROUP_LABELS,
        drawer_labels=("Display", "Ekran", "画面"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de", "pl", "ja"),
    ),
    SweepScreenSpec(
        screen_id="zones",
        category="zones",
        description="Training Zones screen inside Settings drawer group (scrolled)",
        open_drawer=True,
        expand_drawer_group_labels=_SETTINGS_GROUP_LABELS,
        drawer_labels=("Training Zones", "Trainings Zonen", "Strefy treningowe", "トレーニングゾーン"),
        scroll_swipes=1,
        dark_mode=False,
        locales=("de", "pl"),
    ),
)

_DRAWER_ICON_DESCS: Tuple[str, ...] = (
    "Open navigation drawer",
    "Navigate up",
    "Navigation",
    "Menu",
    "Menü",
    "Navigationsleiste öffnen",
    "Otwórz panel nawigacji",
    "Nawigacja",
    "ナビゲーション ドロワーを開く",
    "メニュー",
)
_BOUNDS_RE = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def assert_emulator_only_serial(serial: str) -> str:
    """REQ-TST-004: Rejects any non-emulator serial before mutating ADB state."""
    if not serial or not str(serial).strip().startswith("emulator-"):
        raise RuntimeError(
            f"Physical-Phone Guardrail Violation (REQ-TST-004): Target serial '{serial}' is not "
            "an Android emulator ('emulator-*'). Physical devices (e.g. Pixel 10) are strictly forbidden."
        )
    return str(serial).strip()


def infer_avd_api_level(avd_name: str) -> Optional[int]:
    """Infers integer Android API level from an AVD name (e.g. Pixel_4_Android_11 -> 30, Pixel_8_Android_15 -> 35)."""
    raw = (avd_name or "").strip()
    if not raw:
        return None
    m_api = re.search(r"(?:^|[_\-\s])API[_\-\s]?(\d+)(?:$|[_\-\s])", raw, re.IGNORECASE)
    if m_api:
        return int(m_api.group(1))
    m_ver = re.search(r"Android[_\-\s]?(\d+(?:\.\d+)?L?)", raw, re.IGNORECASE)
    if m_ver:
        ver_tok = m_ver.group(1).upper()
        if ver_tok in _ANDROID_VERSION_TO_API:
            return _ANDROID_VERSION_TO_API[ver_tok]
        if ver_tok.isdigit() and int(ver_tok) >= 21:
            return int(ver_tok)
    return None


def find_android_sdk_root(sdk_root: Optional[str] = None) -> Optional[str]:
    """Locates the Android SDK root directory."""
    candidates = [
        sdk_root,
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        os.path.expanduser("~/Android/Sdk"),
    ]
    for cand in candidates:
        if cand and os.path.isdir(cand):
            return os.path.abspath(cand)
    return None


def get_installed_system_image_apis(sdk_root: Optional[str] = None) -> List[int]:
    """Returns sorted distinct integer API levels installed under <sdk_root>/system-images/."""
    resolved = find_android_sdk_root(sdk_root)
    if not resolved:
        return []
    sys_img_dir = os.path.join(resolved, "system-images")
    if not os.path.isdir(sys_img_dir):
        return []
    apis = set()
    for entry in os.listdir(sys_img_dir):
        m = re.match(r"^android-(\d+)", entry.strip())
        if m and os.path.isdir(os.path.join(sys_img_dir, entry)):
            apis.add(int(m.group(1)))
    return sorted(apis)


def inspect_api_26_30_coverage(
    available_avds: Optional[Sequence[str]] = None,
    sdk_root: Optional[str] = None,
) -> Dict[str, object]:
    """
    REQ-PRO-135.6 (ATT-10130 / C49-11): Inspects installed AVDs and SDK system images for
    Android 8-11 (API 26-30, minSdk=26) coverage and reports the Robolectric API 26..30 matrix.
    """
    if available_avds is None:
        try:
            avd_list = get_available_avds()
        except Exception:
            avd_list = []
    else:
        avd_list = [str(a).strip() for a in available_avds if str(a).strip()]

    min_api, max_api = API_26_30_RANGE
    api_26_30_avds: List[Dict[str, object]] = []
    for avd in avd_list:
        api = infer_avd_api_level(avd)
        if api is not None and min_api <= api <= max_api:
            api_26_30_avds.append({"avd": avd, "api": api})

    installed_apis = get_installed_system_image_apis(sdk_root=sdk_root)
    api_26_30_images = [api for api in installed_apis if min_api <= api <= max_api]
    has_avd = len(api_26_30_avds) > 0
    has_img = len(api_26_30_images) > 0
    if has_avd:
        status = "AVD_AND_ROBOLECTRIC_AVAILABLE"
        recommendation = (
            f"Run serial sweep including API 26-30 AVD(s) {[x['avd'] for x in api_26_30_avds]} "
            f"plus {API_26_30_ROBOLECTRIC_TEST_CLASS}."
        )
    elif has_img:
        status = "SYSTEM_IMAGE_WITHOUT_AVD_ROBOLECTRIC_FALLBACK"
        recommendation = (
            f"API 26-30 system image(s) {api_26_30_images} installed without an AVD; "
            f"execute {API_26_30_ROBOLECTRIC_TEST_CLASS} across SDKs {list(API_26_30_ROBOLECTRIC_SDKS)}."
        )
    else:
        status = "ROBOLECTRIC_MATRIX_ONLY"
        recommendation = (
            f"No API 26-30 AVD/system-image installed (installed images: {installed_apis}); "
            f"execute ./gradlew :app:testDebugUnitTest --rerun --tests {API_26_30_ROBOLECTRIC_TEST_CLASS} "
            f"covering minSdk=26 permission/runtime boundaries across SDKs {list(API_26_30_ROBOLECTRIC_SDKS)}."
        )

    return {
        "min_sdk": MIN_SDK_VERSION,
        "api_range": [min_api, max_api],
        "installed_system_image_apis": installed_apis,
        "api_26_30_system_images": api_26_30_images,
        "api_26_30_avds": api_26_30_avds,
        "has_api_26_30_avd": has_avd,
        "has_api_26_30_system_image": has_img,
        "robolectric_matrix_test": API_26_30_ROBOLECTRIC_TEST_CLASS,
        "robolectric_sdks": list(API_26_30_ROBOLECTRIC_SDKS),
        "status": status,
        "recommendation": recommendation,
    }


def set_night_mode(
    serial: str,
    dark_mode: bool,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
) -> None:
    """REQ-PRO-135.1: Switches UI dark/light mode on emulator via `cmd uimode night`."""
    assert_emulator_only_serial(serial)
    run_fn = runner or subprocess.run
    mode_arg = "yes" if dark_mode else "no"
    run_fn(
        [adb_bin, "-s", serial, "shell", "cmd", "uimode", "night", mode_arg],
        capture_output=True,
        text=True,
        timeout=15,
    )


def dismiss_system_anr_dialogs(
    serial: str = TARGET_SERIAL,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
    sleep_fn: Optional[Callable] = None,
) -> List[str]:
    """
    REQ-PRO-135.1: Closes system dialogs and recovers from OS-level launcher ANRs
    (e.g. `Pixel Launcher isn't responding`) on emulator-* devices prior to tests.
    """
    assert_emulator_only_serial(serial)
    run_fn = runner or subprocess.run
    sleep = sleep_fn or time.sleep
    actions: List[str] = []

    try:
        run_fn(
            [adb_bin, "-s", serial, "shell", "am", "broadcast", "-a", "android.intent.action.CLOSE_SYSTEM_DIALOGS"],
            capture_output=True,
            text=True,
            timeout=15,
        )
        actions.append("close_system_dialogs")
    except (subprocess.TimeoutExpired, TimeoutError):
        # Cold-boot ActivityManager broadcast queues (e.g. API 31) can transiently time out CLOSE_SYSTEM_DIALOGS.
        actions.append("close_system_dialogs_timeout")

    win_res = run_fn(
        [adb_bin, "-s", serial, "shell", "dumpsys", "window", "windows"],
        capture_output=True,
        text=True,
        timeout=15,
    )
    win_out = (getattr(win_res, "stdout", "") or "") + "\n" + (getattr(win_res, "stderr", "") or "")
    has_anr = (
        "Application Not Responding" in win_out
        or "isn't responding" in win_out
        or "AppErrorDialog" in win_out
    )
    if has_anr or "nexuslauncher" in win_out.lower():
        if has_anr:
            run_fn(
                [adb_bin, "-s", serial, "shell", "am", "force-stop", "com.google.android.apps.nexuslauncher"],
                capture_output=True,
                text=True,
                timeout=15,
            )
            run_fn(
                [adb_bin, "-s", serial, "shell", "input", "keyevent", "4"],
                capture_output=True,
                text=True,
                timeout=10,
            )
            sleep(0.5)
            actions.append("force_stop_nexuslauncher_and_dismiss_anr")
    return actions


def clear_stale_app_data(
    serial: str = TARGET_SERIAL,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
) -> bool:
    """
    REQ-PRO-135.1 / REQ-TST-004: Clears stale app SQLite databases and preferences strictly on
    emulator-* instances (`pm clear`) so stale schemas (e.g. SportType.db v5) cannot pollute sweeps.
    """
    assert_emulator_only_serial(serial)
    run_fn = runner or subprocess.run
    res = run_fn(
        [adb_bin, "-s", serial, "shell", "pm", "clear", package],
        capture_output=True,
        text=True,
        timeout=20,
    )
    out = (getattr(res, "stdout", "") or "").strip()
    return getattr(res, "returncode", 1) == 0 and ("Success" in out or out == "")


def prepare_emulator_pre_test_hygiene(
    serial: str = TARGET_SERIAL,
    package: str = DEFAULT_PACKAGE,
    clear_app_data: bool = True,
    dismiss_anr: bool = True,
    regrant_permissions: bool = True,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
    sleep_fn: Optional[Callable] = None,
) -> Dict[str, object]:
    """
    REQ-PRO-135.1: Runs pre-test emulator hygiene (dismiss system ANR dialogs, clear stale
    app data via pm clear, and re-grant runtime permissions + mock location appops) on emulator-* only.
    """
    assert_emulator_only_serial(serial)
    anr_actions: List[str] = []
    if dismiss_anr:
        anr_actions = dismiss_system_anr_dialogs(serial=serial, adb_bin=adb_bin, runner=runner, sleep_fn=sleep_fn)

    cleared = False
    if clear_app_data:
        cleared = clear_stale_app_data(serial=serial, package=package, adb_bin=adb_bin, runner=runner)
        if regrant_permissions:
            configure_app(serial=serial, package=package, adb_bin=adb_bin, runner=runner)

    return {
        "serial": serial,
        "package": package,
        "dismissed_anr_actions": anr_actions,
        "cleared_app_data": cleared,
        "regranted_permissions": bool(clear_app_data and regrant_permissions),
    }


def build_multi_screen_sweep_plan(
    os_avds: Optional[Sequence[str]] = None,
    locales: Optional[Sequence[str]] = None,
    reference_avd: str = DEFAULT_AVD,
    screen_specs: Sequence[SweepScreenSpec] = SWEEP_STRESS_SCREEN_SPECS,
) -> List[Dict[str, object]]:
    """
    REQ-PRO-135.1 (ATT-10130 / C49-11): Builds the complete structured emulator sweep plan
    covering Multi-OS AVDs, all 9 supported locales, and multi-screen / scrolled-card / dark-mode
    states (>= 28 states total across Start, Drawer, HRV, Morning HRV, Settings, Display, Zones).
    """
    avd_list = list(os_avds) if os_avds is not None else ["Pixel_5_Android_12", DEFAULT_AVD, FALLBACK_AVD]
    locale_list = list(locales) if locales is not None else ["en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt"]
    rotating_locales = ("en", "de", "fr", "ja")

    plan: List[Dict[str, object]] = []
    for idx, avd in enumerate(avd_list):
        loc = rotating_locales[idx % len(rotating_locales)]
        plan.append({
            "phase": "multi_os",
            "avd": avd,
            "locale": loc,
            "screen_id": "start",
            "category": "start",
            "dark_mode": (avd == DEFAULT_AVD),
            "scroll_swipes": 0,
            "open_drawer": False,
            "drawer_labels": [],
            "expand_drawer_group_labels": [],
            "secondary_tap_labels": [],
            "label": loc,
        })

    for loc in locale_list:
        plan.append({
            "phase": "locale_start",
            "avd": reference_avd,
            "locale": loc,
            "screen_id": "start",
            "category": "start",
            "dark_mode": False,
            "scroll_swipes": 0,
            "open_drawer": False,
            "drawer_labels": [],
            "expand_drawer_group_labels": [],
            "secondary_tap_labels": [],
            "label": f"loc_{loc}",
        })

    for spec in screen_specs:
        for loc in spec.locales:
            plan.append({
                "phase": "multi_screen_stress",
                "avd": reference_avd,
                "locale": loc,
                "screen_id": spec.screen_id,
                "category": spec.category,
                "description": spec.description,
                "dark_mode": spec.dark_mode,
                "scroll_swipes": spec.scroll_swipes,
                "open_drawer": spec.open_drawer,
                "drawer_labels": list(spec.drawer_labels),
                "expand_drawer_group_labels": list(spec.expand_drawer_group_labels),
                "secondary_tap_labels": list(spec.secondary_tap_labels),
                "label": f"stress_{loc}_{spec.screen_id}",
            })
    return plan


def find_matching_node_center(
    xml_text: str,
    candidate_labels: Sequence[str],
) -> Optional[Tuple[int, int]]:
    """
    Parses uiautomator XML and returns center (x, y) for first node matching text or content-desc.
    Prefers exact matches across all candidate labels before falling back to substring matches
    (preventing e.g. 'Settings' from matching 'Expert Settings').
    """
    if not xml_text or not xml_text.strip() or not candidate_labels:
        return None
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return None
    normalized_targets = [lbl.strip().lower() for lbl in candidate_labels if lbl and lbl.strip()]
    if not normalized_targets:
        return None

    nodes = list(root.iter())
    for exact_only in (True, False):
        for target in normalized_targets:
            for elem in nodes:
                text_val = (elem.attrib.get("text") or "").strip().lower()
                desc_val = (elem.attrib.get("content-desc") or "").strip().lower()
                matched = (
                    (target == text_val or target == desc_val)
                    if exact_only
                    else (target in text_val or target in desc_val)
                )
                if matched:
                    m = _BOUNDS_RE.match((elem.attrib.get("bounds") or "").strip())
                    if m:
                        x1, y1, x2, y2 = int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4))
                        if x2 > x1 and y2 > y1:
                            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def _dump_ui_xml(
    serial: str,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
    dump_path: str = "/data/local/tmp/att_sweep_dump.xml",
) -> str:
    run_fn = runner or subprocess.run
    run_fn([adb_bin, "-s", serial, "shell", "rm", "-f", dump_path], capture_output=True, text=True, timeout=15)
    try:
        run_fn([adb_bin, "-s", serial, "shell", "uiautomator", "dump", dump_path], capture_output=True, text=True, timeout=30)
        cat_res = run_fn([adb_bin, "-s", serial, "shell", "cat", dump_path], capture_output=True, text=True, timeout=15)
        return getattr(cat_res, "stdout", "") or ""
    finally:
        try:
            run_fn([adb_bin, "-s", serial, "shell", "rm", "-f", dump_path], capture_output=True, text=True, timeout=15)
        except Exception:
            pass


def _find_and_tap_node(
    serial: str,
    labels: Sequence[str],
    adb_bin: str,
    run_fn: Callable,
    sleep: Callable,
    scroll_coords: Tuple[str, str, str, str, str],
    xml_text: Optional[str] = None,
) -> Optional[str]:
    """Locate a node by labels (scrolling once if not visible), tap it, and return None on success or XML on failure."""
    cur_xml = xml_text if xml_text is not None else _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
    pt = find_matching_node_center(cur_xml, labels)
    if pt is None:
        run_fn([adb_bin, "-s", serial, "shell", "input", "swipe", *scroll_coords], capture_output=True, text=True, timeout=15)
        sleep(0.3)
        cur_xml = _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
        pt = find_matching_node_center(cur_xml, labels)
    if pt is None:
        return None
    run_fn([adb_bin, "-s", serial, "shell", "input", "tap", str(pt[0]), str(pt[1])], capture_output=True, text=True, timeout=15)
    sleep(0.4)
    return cur_xml


def _optimize_sweep_screenshot_png(shot_path: str) -> None:
    """Best-effort in-place PNG downscale/compression via tools/auto_gate.py --optimize-png (ATT-10517)."""
    if not shot_path or not os.path.isfile(shot_path):
        return
    if os.path.getsize(shot_path) <= 512:
        return
    auto_gate_cli = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tools", "auto_gate.py")
    if not os.path.isfile(auto_gate_cli):
        return
    try:
        subprocess.run(
            [sys.executable, auto_gate_cli, "--optimize-png", shot_path],
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
    except Exception:
        pass


def execute_multi_screen_sweep_steps(
    serial: str,
    avd_name: str,
    screenshots_dir: str,
    plan_steps: Optional[Sequence[Dict[str, object]]] = None,
    package: str = DEFAULT_PACKAGE,
    adb_bin: str = "adb",
    runner: Optional[Callable] = None,
    set_locale_fn: Optional[Callable] = None,
    bounds_fn: Optional[Callable] = None,
    logcat_fn: Optional[Callable] = None,
    sleep_fn: Optional[Callable] = None,
    strict_navigation: bool = True,
) -> List[Dict[str, object]]:
    """
    REQ-PRO-135.1: Executes multi-screen, scrolled-card, and dark-mode stress sweep steps
    on a booted emulator-* instance, returning structured per-step verification records.
    Fails closed whenever required drawer, collapsible-group, or secondary CTA navigation misses.
    """
    assert_emulator_only_serial(serial)
    run_fn = runner or subprocess.run
    sleep = sleep_fn or time.sleep
    steps = (
        list(plan_steps)
        if plan_steps is not None
        else [s for s in build_multi_screen_sweep_plan(reference_avd=avd_name) if s["phase"] == "multi_screen_stress"]
    )

    os.makedirs(screenshots_dir, exist_ok=True)
    results: List[Dict[str, object]] = []
    last_locale: Optional[str] = None
    last_dark: Optional[bool] = None

    try:
        for step in steps:
            loc = str(step.get("locale") or "de")
            screen_id = str(step.get("screen_id") or "start")
            label = str(step.get("label") or f"stress_{loc}_{screen_id}")
            dark_mode = bool(step.get("dark_mode", False))
            open_drawer = bool(step.get("open_drawer", False))
            drawer_labels = list(step.get("drawer_labels") or [])
            expand_group_labels = list(step.get("expand_drawer_group_labels") or [])
            secondary_tap_labels = list(step.get("secondary_tap_labels") or [])
            scroll_swipes = int(step.get("scroll_swipes") or 0)

            step_err: Optional[str] = None
            nav_matched = True
            log_defects: List[str] = []
            bounds_defects: List[object] = []
            shot_path: Optional[str] = None

            try:
                if set_locale_fn is not None and loc != last_locale:
                    set_locale_fn(serial, package, loc)
                    last_locale = loc
                if dark_mode != last_dark:
                    set_night_mode(serial, dark_mode, adb_bin=adb_bin, runner=run_fn)
                    last_dark = dark_mode

                run_fn([adb_bin, "-s", serial, "logcat", "-c"], capture_output=True, text=True, timeout=15)
                run_fn(
                    [adb_bin, "-s", serial, "shell", "am", "force-stop", package],
                    capture_output=True,
                    text=True,
                    timeout=15,
                )
                start_res = run_fn(
                    [adb_bin, "-s", serial, "shell", "am", "start", "-W", "-S", "-n", f"{package}/{DEFAULT_MAIN_ACTIVITY}"],
                    capture_output=True,
                    text=True,
                    timeout=30,
                )
                start_out = f"{getattr(start_res, 'stdout', '') or ''}\n{getattr(start_res, 'stderr', '') or ''}"
                if "Error:" in start_out or "Status: timeout" in start_out:
                    raise RuntimeError(f"am start -W failed on {screen_id}: {start_out.strip()[:240]}")
                sleep(0.5)

                if open_drawer:
                    start_xml = _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
                    menu_pt = find_matching_node_center(start_xml, _DRAWER_ICON_DESCS)
                    if menu_pt is not None:
                        run_fn([adb_bin, "-s", serial, "shell", "input", "tap", str(menu_pt[0]), str(menu_pt[1])], capture_output=True, text=True, timeout=15)
                    else:
                        run_fn([adb_bin, "-s", serial, "shell", "input", "swipe", "20", "1200", "700", "1200", "250"], capture_output=True, text=True, timeout=15)
                    sleep(0.4)

                    if drawer_labels:
                        drawer_xml = _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
                        item_pt = find_matching_node_center(drawer_xml, drawer_labels)
                        if item_pt is None and expand_group_labels:
                            # Expand collapsible group (e.g. drawer__settings) only if target child is not already visible
                            if _find_and_tap_node(
                                serial,
                                expand_group_labels,
                                adb_bin=adb_bin,
                                run_fn=run_fn,
                                sleep=sleep,
                                scroll_coords=("360", "1600", "360", "600", "250"),
                                xml_text=drawer_xml,
                            ) is not None:
                                drawer_xml = _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
                                item_pt = find_matching_node_center(drawer_xml, drawer_labels)
                        if item_pt is not None:
                            run_fn([adb_bin, "-s", serial, "shell", "input", "tap", str(item_pt[0]), str(item_pt[1])], capture_output=True, text=True, timeout=15)
                            sleep(0.5)
                        elif _find_and_tap_node(
                            serial,
                            drawer_labels,
                            adb_bin=adb_bin,
                            run_fn=run_fn,
                            sleep=sleep,
                            scroll_coords=("360", "1600", "360", "600", "250"),
                            xml_text=drawer_xml,
                        ) is None:
                            nav_matched = False
                            if strict_navigation:
                                raise RuntimeError(f"Drawer item not found for {screen_id} ({drawer_labels})")
                        else:
                            sleep(0.1)

                if secondary_tap_labels and nav_matched:
                    if _find_and_tap_node(
                        serial,
                        secondary_tap_labels,
                        adb_bin=adb_bin,
                        run_fn=run_fn,
                        sleep=sleep,
                        scroll_coords=("540", "1600", "540", "600", "250"),
                    ) is None:
                        nav_matched = False
                        if strict_navigation:
                            raise RuntimeError(
                                f"Secondary navigation target not found for {screen_id} ({secondary_tap_labels})"
                            )
                    else:
                        sleep(0.1)

                for _ in range(max(0, scroll_swipes)):
                    run_fn([adb_bin, "-s", serial, "shell", "input", "swipe", "540", "1800", "540", "500", "300"], capture_output=True, text=True, timeout=15)
                    sleep(0.3)

                final_xml = _dump_ui_xml(serial, adb_bin=adb_bin, runner=run_fn)
                if not final_xml.strip():
                    raise RuntimeError(f"Empty uiautomator XML for multi-screen step '{label}'")

                shot_path = os.path.join(screenshots_dir, f"{avd_name}_{label}.png")
                shot_res = run_fn([adb_bin, "-s", serial, "exec-out", "screencap", "-p"], capture_output=True, timeout=20)
                png_bytes = getattr(shot_res, "stdout", b"") or b""
                if getattr(shot_res, "returncode", 1) != 0 or not isinstance(png_bytes, (bytes, bytearray)) or not png_bytes.startswith(b"\x89PNG"):
                    raise RuntimeError(f"screencap failed on '{label}'")
                with open(shot_path, "wb") as sf:
                    sf.write(png_bytes)
                _optimize_sweep_screenshot_png(shot_path)

                log_res = run_fn([adb_bin, "-s", serial, "logcat", "-d", "-v", "time"], capture_output=True, text=True, timeout=20)
                if logcat_fn is not None:
                    log_defects = list(logcat_fn(getattr(log_res, "stdout", "") or "", package=package))
                if bounds_fn is not None:
                    bounds_defects = list(bounds_fn(final_xml))
            except Exception as exc:
                step_err = str(exc)

            passed = (step_err is None) and nav_matched and (not log_defects) and (not bounds_defects)
            results.append({
                "avd_name": avd_name,
                "locale": loc,
                "screen_id": screen_id,
                "category": step.get("category", screen_id),
                "dark_mode": dark_mode,
                "scrolled": scroll_swipes > 0,
                "nav_matched": nav_matched,
                "label": label,
                "serial": serial,
                "passed": passed,
                "logcat_defects": log_defects,
                "bounds_defects": bounds_defects,
                "screenshot_path": shot_path,
                "error": step_err,
            })
    finally:
        if last_dark:
            try:
                set_night_mode(serial, False, adb_bin=adb_bin, runner=run_fn)
            except Exception:
                pass

    return results


def build_cli_parser() -> argparse.ArgumentParser:
    """Builds CLI argument parser for agent_emulator."""
    parser = argparse.ArgumentParser(
        description="Android Emulator Lifecycle & Physical-Phone Guardrail Utility (ATT-6506 / REQ-TST-004)"
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    # ensure
    p_ensure = subparsers.add_parser("ensure", help="Ensure emulator is booted and ready")
    p_ensure.add_argument("--avd", default=None, help=f"Preferred AVD name (default: {DEFAULT_AVD})")
    p_ensure.add_argument("--timeout", type=int, default=120, help="Boot timeout in seconds (default: 120)")
    p_ensure.add_argument("--serial", default=TARGET_SERIAL, help="Target serial (default: emulator-5554)")
    p_ensure.add_argument("--seed", action="store_true", help="Configure app permissions and seed databases")
    p_ensure.add_argument("--package", default=DEFAULT_PACKAGE, help=f"Target package (default: {DEFAULT_PACKAGE})")

    # configure-app
    p_config = subparsers.add_parser("configure-app", help="Configure app permissions and mock location")
    p_config.add_argument("--serial", default=TARGET_SERIAL, help="Target emulator serial")
    p_config.add_argument("--package", default=DEFAULT_PACKAGE, help=f"Target package (default: {DEFAULT_PACKAGE})")

    # seed-db
    p_seed = subparsers.add_parser("seed-db", help="Seed debug databases into emulator")
    p_seed.add_argument("--target", default=TARGET_SERIAL, help="Target emulator serial")
    p_seed.add_argument("--golden-dir", default=DEFAULT_GOLDEN_DIR, help="Golden database directory")
    p_seed.add_argument("--package", default=DEFAULT_PACKAGE, help="Target package name")

    # sync-from-physical
    p_sync = subparsers.add_parser("sync-from-physical", help="Extract databases from connected physical phone")
    p_sync.add_argument("--source", default=None, help="Physical source device serial")
    p_sync.add_argument("--golden-dir", default=DEFAULT_GOLDEN_DIR, help="Directory to store extracted snapshots")
    p_sync.add_argument("--package", default=DEFAULT_PACKAGE, help="Target package name")

    # devices
    subparsers.add_parser("devices", help="List attached ADB devices categorized")

    # resolve-target
    p_res = subparsers.add_parser("resolve-target", help="Resolve target ADB device enforcing policy")
    p_res.add_argument("--serial", default=None, help="Explicit target serial")
    p_res.add_argument("--agent", action="store_true", help="Enforce agent mode physical-phone guardrail")

    # exec (exclusive locked emulator session)
    p_exec = subparsers.add_parser(
        "exec",
        help="Run a complete emulator verification session exclusively under /tmp/att_emulator.lock",
    )
    p_exec.add_argument("--ensure", action="store_true", help="Ensure emulator is booted and tuned before running command")
    p_exec.add_argument("--seed", action="store_true", help="With --ensure, also configure permissions and seed golden DBs")
    p_exec.add_argument("--pre-test-hygiene", action="store_true", help="Dismiss system ANRs and pm clear stale app data on emulator before executing command")
    p_exec.add_argument("--avd", default=None, help=f"Preferred AVD name when --ensure is set (default: {DEFAULT_AVD})")
    p_exec.add_argument("--boot-timeout", type=int, default=120, help="Emulator boot timeout in seconds (default: 120)")
    p_exec.add_argument("--timeout", type=float, default=DEFAULT_LOCK_TIMEOUT_SEC, help="Lock wait timeout in seconds (default: 1800)")
    p_exec.add_argument("--lock-file", default=DEFAULT_EMULATOR_LOCK, help=f"Lock file path (default: {DEFAULT_EMULATOR_LOCK})")
    p_exec.add_argument("--telemetry-file", default=None, help=f"Lock telemetry JSONL path (default: {DEFAULT_EMULATOR_TELEMETRY_PATH})")
    p_exec.add_argument("--skip-if-non-ui", action="store_true", help="Skip emulator session cleanly if git diff base-ref...head-ref has zero UI/runtime files")
    p_exec.add_argument("--base-ref", default=None, help="Base git ref for --skip-if-non-ui (e.g. sprint/<SPRINT_NAME>)")
    p_exec.add_argument("--head-ref", default="HEAD", help="Head git ref for --skip-if-non-ui (default: HEAD)")
    p_exec.add_argument("--repo-root", default=None, help="Repository root for git diff / symbol inspection (default: cwd)")
    p_exec.add_argument("--serial", default=TARGET_SERIAL, help="Target emulator serial (default: emulator-5554)")
    p_exec.add_argument("--package", default=DEFAULT_PACKAGE, help=f"Target package (default: {DEFAULT_PACKAGE})")
    p_exec.add_argument("cmd", nargs=argparse.REMAINDER, help="Command to execute under the emulator session lock (prefix with --)")

    # check-install-required
    p_chk = subparsers.add_parser(
        "check-install-required",
        help="Classify whether Stage 6 diff touches UI/runtime files requiring emulator installDebug",
    )
    p_chk.add_argument("--base", "--base-ref", dest="base_ref", required=True, help="Base git ref (e.g. sprint/<SPRINT_NAME>)")
    p_chk.add_argument("--head", "--head-ref", dest="head_ref", default="HEAD", help="Head git ref (default: HEAD or feature/<KEY>)")
    p_chk.add_argument("--repo-root", default=".", help="Repository root (default: .)")
    p_chk.add_argument("--json", action="store_true", help="Print JSON classification result")

    # lock-stats
    p_stats = subparsers.add_parser(
        "lock-stats",
        help="Summarize /tmp/att_emulator.lock wait/hold telemetry for Option 2 capacity decisions",
    )
    p_stats.add_argument("--telemetry-file", default=None, help=f"Telemetry JSONL path (default: {DEFAULT_EMULATOR_TELEMETRY_PATH})")
    p_stats.add_argument("--json", action="store_true", help="Print JSON summary")

    # pre-test-hygiene
    p_hyg = subparsers.add_parser(
        "pre-test-hygiene",
        help="Dismiss system ANR dialogs and clear stale app data on emulator-* before connectedDebugAndroidTest",
    )
    p_hyg.add_argument("--serial", default=TARGET_SERIAL, help="Target emulator serial (default: emulator-5554)")
    p_hyg.add_argument("--package", default=DEFAULT_PACKAGE, help=f"Target package (default: {DEFAULT_PACKAGE})")
    p_hyg.add_argument("--no-clear", action="store_true", help="Skip pm clear of stale app data")
    p_hyg.add_argument("--no-dismiss-anr", action="store_true", help="Skip OS ANR/launcher dialog dismissal")
    p_hyg.add_argument("--json", action="store_true", help="Print JSON hygiene report")

    # sweep-plan
    p_plan = subparsers.add_parser(
        "sweep-plan",
        help="Print structured multi-screen / scrolled-card / dark-mode emulator sweep plan (>= 28 states)",
    )
    p_plan.add_argument("--ref-avd", default=DEFAULT_AVD, help=f"Reference AVD name (default: {DEFAULT_AVD})")
    p_plan.add_argument("--json", action="store_true", help="Print JSON sweep plan")

    # check-api26-30
    p_api = subparsers.add_parser(
        "check-api26-30",
        help="Inspect installed AVDs & SDK system images for minSdk=26 (API 26-30) coverage and Robolectric matrix",
    )
    p_api.add_argument("--sdk-root", default=None, help="Android SDK root (default: $ANDROID_HOME or ~/Android/Sdk)")
    p_api.add_argument("--json", action="store_true", help="Print JSON coverage report")

    # shutdown (Ceremony 2 idle emulator cleanup)
    p_shut = subparsers.add_parser(
        "shutdown",
        help="Cleanly shut down running emulator-* instances under /tmp/att_emulator.lock (no-op if none)",
    )
    p_shut.add_argument("--serial", default=None, help="Optional emulator-* serial (default: all running emulator-* instances)")
    p_shut.add_argument("--timeout", type=int, default=15, help="ADB emu kill timeout in seconds (default: 15)")
    p_shut.add_argument("--lock-file", default=DEFAULT_EMULATOR_LOCK, help=f"Lock file path (default: {DEFAULT_EMULATOR_LOCK})")
    p_shut.add_argument("--json", action="store_true", help="Print JSON shutdown report")

    return parser


def main() -> None:
    parser = build_cli_parser()
    args = parser.parse_args()

    try:
        if args.command == "ensure":
            with emulator_session_lock():
                serial = ensure_emulator(
                    preferred_avd=args.avd,
                    timeout_sec=args.timeout,
                    target_serial=args.serial,
                    seed=args.seed,
                    package=args.package,
                )
            print(serial)

        elif args.command == "configure-app":
            with emulator_session_lock():
                configure_app(serial=args.serial, package=args.package)
            print(f"Configured permissions and mock location for {args.package} on {args.serial}.")

        elif args.command == "seed-db":
            with emulator_session_lock():
                seeded = seed_db(target_serial=args.target, golden_dir=args.golden_dir, package=args.package)
            print(f"Seeded {len(seeded)} database(s) onto {args.target}: {', '.join(seeded)}")

        elif args.command == "sync-from-physical":
            synced = sync_from_physical(source_serial=args.source, golden_dir=args.golden_dir, package=args.package)
            print(f"Successfully extracted {len(synced)} database(s) from physical device to {args.golden_dir}.")

        elif args.command == "devices":
            devs = get_adb_devices()
            print(f"{'SERIAL':<22} {'TYPE':<10} {'STATE':<10} {'MODEL':<20} {'PRODUCT'}")
            print("-" * 75)
            for d in devs:
                kind = "EMULATOR" if d.is_emulator else "PHYSICAL"
                print(f"{d.serial:<22} {kind:<10} {d.state:<10} {d.model:<20} {d.product}")

        elif args.command == "resolve-target":
            target = resolve_target_device(device_serial=args.serial, agent_mode=args.agent)
            print(target)

        elif args.command == "exec":
            cmd = list(args.cmd)
            if cmd and cmd[0] == "--":
                cmd = cmd[1:]
            if not cmd:
                parser.error("exec requires a command (e.g. agent_emulator.py exec --ensure -- bash -c '...')")
            rc = exec_locked_session(
                cmd=cmd,
                ensure=args.ensure,
                seed=args.seed,
                pre_test_hygiene=args.pre_test_hygiene,
                preferred_avd=args.avd,
                boot_timeout_sec=args.boot_timeout,
                lock_timeout_sec=args.timeout,
                lock_path=args.lock_file,
                target_serial=args.serial,
                package=args.package,
                telemetry_path=args.telemetry_file,
                skip_if_non_ui=args.skip_if_non_ui,
                base_ref=args.base_ref,
                head_ref=args.head_ref,
                repo_root=args.repo_root,
            )
            sys.exit(rc)

        elif args.command == "check-install-required":
            repo_root = os.path.abspath(args.repo_root)
            changed = get_diff_changed_files(args.base_ref, args.head_ref, repo_root=repo_root)
            classification = classify_stage6_install_need(changed, repo_root=repo_root)
            if args.json:
                print(json.dumps(classification, indent=2, sort_keys=True))
            else:
                flag = "true" if classification["install_required"] else "false"
                print(f"INSTALL_REQUIRED={flag} ({classification['reason']})")
                for item in classification["matched_files"]:
                    print(f"  - {item['file']} [{item['reason']}]")

        elif args.command == "lock-stats":
            summary = summarize_lock_telemetry(telemetry_path=args.telemetry_file)
            if args.json:
                print(json.dumps(summary, indent=2, sort_keys=True))
            else:
                print(
                    f"sessions={summary['total_sessions']} contended={summary['contended_sessions']} "
                    f"timeouts={summary['timeouts']} total_wait={summary['total_wait_sec']}s "
                    f"avg_wait={summary['avg_wait_sec']}s p95_wait={summary['p95_wait_sec']}s "
                    f"max_wait={summary['max_wait_sec']}s avg_hold={summary['avg_hold_sec']}s "
                    f"path={summary['telemetry_path']}"
                )

        elif args.command == "pre-test-hygiene":
            with emulator_session_lock():
                hyg = prepare_emulator_pre_test_hygiene(
                    serial=args.serial,
                    package=args.package,
                    clear_app_data=not args.no_clear,
                    dismiss_anr=not args.no_dismiss_anr,
                )
            if args.json:
                print(json.dumps(hyg, indent=2, sort_keys=True))
            else:
                print(
                    f"Pre-test hygiene complete on {hyg['serial']} ({hyg['package']}): "
                    f"cleared={hyg['cleared_app_data']}, anr_actions={hyg['dismissed_anr_actions']}"
                )

        elif args.command == "sweep-plan":
            plan = build_multi_screen_sweep_plan(reference_avd=args.ref_avd)
            if args.json:
                print(json.dumps({"total_states": len(plan), "steps": plan}, indent=2, sort_keys=True))
            else:
                print(f"Structured multi-screen sweep plan: {len(plan)} state(s)")
                for idx, step in enumerate(plan, start=1):
                    print(
                        f"  {idx:02d}. [{step['phase']}] avd={step['avd']} locale={step['locale']} "
                        f"screen={step['screen_id']} dark={step['dark_mode']} scroll={step['scroll_swipes']}"
                    )

        elif args.command == "check-api26-30":
            report = inspect_api_26_30_coverage(sdk_root=args.sdk_root)
            if args.json:
                print(json.dumps(report, indent=2, sort_keys=True))
            else:
                print(
                    f"API 26-30 Coverage Status: {report['status']} | "
                    f"AVDs={report['api_26_30_avds']} | SystemImages={report['api_26_30_system_images']} | "
                    f"Robolectric={report['robolectric_matrix_test']}"
                )
                print(f"Recommendation: {report['recommendation']}")

        elif args.command == "shutdown":
            with emulator_session_lock(lock_path=args.lock_file):
                report = shutdown_emulators(
                    serial=args.serial,
                    timeout_sec=args.timeout,
                )
            if args.json:
                print(json.dumps(report, indent=2, sort_keys=True))
            else:
                if report["status"].startswith("noop"):
                    warn = report.get("warning")
                    suffix = f" ({warn})" if warn else ""
                    print(f"Emulator shutdown: no running emulator-* instances{suffix}.")
                else:
                    print(
                        f"Emulator shutdown [{report['status']}]: stopped={report['stopped']} "
                        f"failed={report['failed']} skipped_physical={report['skipped_physical']}"
                    )

    except Exception as e:
        print(f"Error: {e}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
