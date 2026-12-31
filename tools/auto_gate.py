#!/usr/bin/env python3
"""
Automated Quality Gate & Machine-Generated Evidence Bundle CLI (ATT-9543, ATT-9544; Lean AAA v2).

Replaces low-signal agent-prose Gates 1-5 on Tier B/C (and complements Tier A's pre-impl plan review)
with deterministic machine checks:
  1. Dependency-based unit test selection & execution (Android/Gradle + Python unittest)
  2. Safety linters (cursor, lifecycle, safe enum) & governance checks (conflict markers, doc headers)
  3. Ticket deliverable placeholder/link lint
  4. Machine-generated per-ticket evidence bundle (JUnit XML + commit SHA + run UTC + UI screenshots + SHA-256 manifest)
  5. Structured tool-only Jira gate verdict table & transition to Final Review (Agent)
"""

import argparse
import ast
from collections import deque
import contextlib
import datetime as dt
import fcntl
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
_MODULE_REPO_ROOT = REPO_ROOT
AUTO_GATE_TOOL_ID = "tools/auto_gate.py"
AUTO_GATE_TOOL_VERSION = "2.0.0"
DEFAULT_BATCH_SIZE = 45
MAX_ANDROID_SUITES_PER_TICKET = 80
SCREENSHOT_MAX_WIDTH_PX = 720
SCREENSHOT_MAX_BYTES = 250 * 1024
SCREENSHOT_FALLBACK_WIDTHS = (540, 480, 360)
PNG_CAP_TARGET_PREFIXES = (
    "docs/engineering/walkthroughs/img/",
    "docs/engineering/emulator_sweeps/img/",
)
PNG_CAP_BUNDLE_SCREENSHOT_RE = re.compile(
    r"^docs/engineering/test_evidence/tickets/ATT-\d+/screenshots/.+\.png$",
    re.IGNORECASE,
)
PLACEHOLDER_RE = re.compile(r"\b(TODO|TBD|FIXME|XXX)\b|<TICKET_KEY>")
MD_LINK_RE = re.compile(r"\[[^\]]+\]\(([^)]+)\)")
UI_PATH_HINTS = ("/ui/", "compose", "res/layout/", "res/drawable/", "Theme.kt", "Screen.kt", "Dialog.kt", "Sheet.kt")
DETEKT_SOURCE_PREFIXES = (
    "app/src/main/",
    "app/src/play/",
    "app/src/opensource/",
    "app/src/test/",
    "app/src/testPlay/",
    "app/src/testOpensource/",
    "app/src/androidTest/",
)
DETEKT_XML_REL_PATH = os.path.join("app", "build", "reports", "detekt", "detekt.xml")
DEFAULT_KOTLIN_DAEMON_JVMARGS = "-Xmx6144m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError"
_DETEKT_OOM_SIGNATURES = (
    re.compile(r"(?<![A-Za-z0-9_])(?:java\.lang\.)?OutOfMemoryError\b", re.IGNORECASE),
    re.compile(r"\bJava heap space\b", re.IGNORECASE),
    re.compile(r"\bGC overhead limit exceeded\b", re.IGNORECASE),
    re.compile(r"\bExpiring Daemon because JVM heap space is exhausted\b", re.IGNORECASE),
    re.compile(r"Could not reserve enough space for .* object heap", re.IGNORECASE),
)
_DETEKT_DAEMON_CRASH_SIGNATURES = (
    re.compile(r"Could not connect to Kotlin compile daemon", re.IGNORECASE),
    re.compile(r"Daemon compilation failed", re.IGNORECASE),
    re.compile(r"Gradle build daemon disappeared unexpectedly", re.IGNORECASE),
    re.compile(r"Unable to start the daemon process", re.IGNORECASE),
    re.compile(r"Process 'Gradle Compiler Daemon' finished with non-zero exit value", re.IGNORECASE),
    re.compile(r"KotlinCompileDaemon.*(?:crash|oom|killed|died|exited|error)", re.IGNORECASE),
)
LINT_SOURCE_PREFIXES = ("app/src/main/", "app/src/play/", "app/src/opensource/")
LINT_CONFIG_FILES = ("app/build.gradle", "app/lint-baseline.xml")
LINT_XML_REL_PATH = os.path.join("app", "build", "reports", "lint-results-debug.xml")
LINT_PLAY_XML_REL_PATH = os.path.join("app", "build", "reports", "lint-results-playDebug.xml")
ANDROID_JUNIT_RESULTS_REL_DIRS = (
    os.path.join("app", "build", "test-results", "testDebugUnitTest"),
    os.path.join("app", "build", "test-results", "testPlayDebugUnitTest"),
    os.path.join("app", "build", "test-results", "testOpensourceDebugUnitTest"),
)
CONNECTED_ANDROID_TEST_RESULTS_REL_DIR = os.path.join("app", "build", "outputs", "androidTest-results", "connected")
FLAKE_REGISTER_REL_PATH = os.path.join("docs", "engineering", "metrics", "flake_register.jsonl")
GATE_RUN_HISTORY_REL_PATH = os.path.join("app", "build", "auto_gate_runs.jsonl")
JUNIT_FRESHNESS_STAMP_REL_PATH = os.path.join("app", "build", "test-results", "auto_gate_junit_stamp.json")
DEFAULT_JUNIT_CACHE_DIR = os.path.expanduser(os.path.join("~", ".cache", "att_auto_gate_xmls"))
JUNIT_CACHE_DIR_ENV = "ATT_AUTO_GATE_XML_CACHE_DIR"
DEFAULT_JUNIT_CACHE_MAX_ENTRIES = 20
JUNIT_CACHE_MAX_ENTRIES_ENV = "ATT_AUTO_GATE_XML_CACHE_MAX_ENTRIES"
JUNIT_CACHE_META_FILENAME = "cache_meta.json"
JUNIT_CACHE_LOCK_FILENAME = ".cache.lock"
_VALID_SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")


def _get_vrg_module():
    """Import sibling tools/verify_requirement_governance.py regardless of repo_root cwd."""
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import verify_requirement_governance
    return verify_requirement_governance


def get_tool_provenance():
    """Return machine provenance metadata (tool id, version, script SHA-256) for evidence bundles."""
    script_path = os.path.abspath(__file__)
    script_sha = _sha256_file(script_path) if os.path.isfile(script_path) else None
    return {
        "tool": AUTO_GATE_TOOL_ID,
        "version": AUTO_GATE_TOOL_VERSION,
        "script_sha256": script_sha,
    }


def has_python_changes(changed_files, repo_root=REPO_ROOT):
    """Return True if any changed file modifies Python code/tests under tools/*.py or device_testing/*.py."""
    for path in (changed_files or []):
        norm = _normalize_repo_rel_path(path, repo_root=repo_root)
        if norm and norm.startswith(("tools/", "device_testing/")) and norm.endswith(".py"):
            return True
    return False


def has_android_prod_or_test_changes(changed_files, repo_root=REPO_ROOT):
    """Return True if any changed file modifies Android production, flavor, or test files under app/src/."""
    for path in (changed_files or []):
        norm = _normalize_repo_rel_path(path, repo_root=repo_root)
        if norm and norm.startswith((
            "app/src/main/",
            "app/src/play/",
            "app/src/opensource/",
            "app/src/test/",
            "app/src/testPlay/",
            "app/src/testOpensource/",
            "app/src/androidTest/",
        )):
            return True
    return False


def has_prod_or_test_changes(changed_files, repo_root=REPO_ROOT):
    """Return True if any changed file modifies production (app/src/main/**, tools/*.py) or test code."""
    return has_android_prod_or_test_changes(changed_files, repo_root=repo_root) or has_python_changes(
        changed_files, repo_root=repo_root
    )


def get_head_sha(repo_root=REPO_ROOT):
    try:
        return subprocess.check_output(
            ["git", "-C", repo_root, "rev-parse", "HEAD"], text=True, stderr=subprocess.DEVNULL, timeout=30
        ).strip()
    except Exception:
        return "UNKNOWN"


def resolve_integrated_commit_for_head(repo_root=REPO_ROOT, commit_sha=None):
    """
    ATT-10512: Returns commit_sha as integrated_commit ONLY when HEAD is directly on an
    integrated sprint/* or develop branch AND commit_sha matches HEAD (never on feature/*
    branches or synthetic pre-merge/non-HEAD SHAs).
    """
    head_sha = get_head_sha(repo_root)
    if not head_sha or head_sha == "UNKNOWN":
        return None
    sha = str(commit_sha or head_sha).strip()
    if sha != head_sha:
        return None
    try:
        branch = subprocess.check_output(
            ["git", "-C", repo_root, "rev-parse", "--abbrev-ref", "HEAD"],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).strip()
    except Exception:
        return None
    if branch == "develop" or branch.startswith("sprint/"):
        return sha
    return None


def discover_changed_files(repo_root=REPO_ROOT, base_ref="develop"):
    """Return sorted repo-relative paths changed vs base_ref (plus working tree and untracked files)."""
    changed = set()
    for cmd in (
        ["git", "-C", repo_root, "diff", "--name-only", f"{base_ref}...HEAD"],
        ["git", "-C", repo_root, "diff", "--name-only"],
        ["git", "-C", repo_root, "diff", "--cached", "--name-only"],
        ["git", "-C", repo_root, "ls-files", "--others", "--exclude-standard"],
    ):
        try:
            out = subprocess.check_output(cmd, text=True, stderr=subprocess.DEVNULL, timeout=60)
            for line in out.splitlines():
                if line.strip():
                    changed.add(line.strip())
        except Exception:
            pass
    return sorted(changed)


def is_ui_touching(changed_files):
    return any(any(h in f for h in UI_PATH_HINTS) for f in changed_files if f.startswith(("app/src/main/", "app/src/play/", "app/src/opensource/")))


_NON_UI_DIR_UI_PROD_RE = re.compile(
    r"^app/src/(?:main|play|opensource)/(?:res/|"
    r"(?:java|kotlin)/.*(?:/(?:activities|fragments|views|dialogs)/|banalservice/helpers/UIHelper\.java$))"
)
_UI_TEST_PATH_RE = re.compile(
    r"^app/src/(?:test|testPlay|testOpensource|androidTest)/(?:java|kotlin)/.*/(?:ui|activities|fragments|dialogs|views)/"
)
_ROBOLECTRIC_TEST_RE = re.compile(
    r"@RunWith\s*\(\s*(?:[A-Za-z0-9_.]+\.)?(?:Parameterized)?RobolectricTestRunner(?:::class|\.class)\s*\)"
    r"|\borg\.robolectric\.(?:Parameterized)?RobolectricTestRunner\b"
)


def has_ui_prod_or_test_changes(changed_files, repo_root=REPO_ROOT):
    """Return True if changed_files touches any UI production code/resources or UI test directory (ATT-11087)."""
    norm_files = [n for f in (changed_files or []) if (n := _normalize_repo_rel_path(f, repo_root=repo_root))]
    return is_ui_touching(norm_files) or any(_NON_UI_DIR_UI_PROD_RE.search(f) or _UI_TEST_PATH_RE.search(f) for f in norm_files)


def _is_ui_robolectric_test_suite(fqcn, repo_root, source_text=None):
    """Return True iff fqcn is an app/src/test*/**/ui/** test suite using RobolectricTestRunner."""
    if ".ui." not in str(fqcn or ""):
        return False
    if source_text is None:
        src = _find_android_test_source(fqcn, repo_root)
        if not src:
            return False
        try:
            with open(src, "r", encoding="utf-8", errors="replace") as fh:
                source_text = fh.read()
        except OSError:
            return False
    return bool(_ROBOLECTRIC_TEST_RE.search(source_text))


def _path_to_fqcn(rel_path):
    m = re.match(r"app/src/(?:test|testPlay|testOpensource)/(?:java|kotlin)/(.+)\.(?:kt|java)$", rel_path)
    return m.group(1).replace("/", ".") if m else None


SHARED_INFRA_STEMS = frozenset({
    "TrainingApplication",
    "TrackerService",
    "BANALService",
    "BaseDatabaseManager",
    "DatabaseSchemaRegistry",
    "DatabaseHelper",
    "ActivityType",
    "MyHelper",
    "SensorType",
})
DATABASE_INFRA_STEMS = frozenset({
    "BaseDatabaseManager",
    "DatabaseSchemaRegistry",
    "DatabaseHelper",
})
SHARED_INFRA_CONTRACT_TESTS = (
    "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest",
    "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest",
    "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest",
    "com.atrainingtracker.trainingtracker.build.ExceptionHandlingHygieneTest",
)
# Wall-clock NFR benchmark suites deferred from concurrent per-ticket hub/transitive fan-out
# to isolated Ceremony 2 Lean Tier-2 & Weekly Full Test Suite (ATT-10404).
WALL_CLOCK_BENCHMARK_SUITES = frozenset({
    "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest",
})
# Wall-clock benchmark methods inside mixed functional+benchmark suites:
# functional tests in the suite stay active while the wall-clock method is deferred
# unless the test file itself is directly modified in the ticket's diff.
WALL_CLOCK_BENCHMARK_METHODS = {
    "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest": frozenset({
        "testPerformanceBenchmark_14400Samples_executesUnder100Ms",
    }),
}
# Heavy external-corpus suites isolated into their own Gradle executor JVM batch
# so ByteBuddy Enum.ordinal() mock advice from MockK suites cannot degrade replay throughput (ATT-10797).
ISOLATED_HEAVY_SUITES = frozenset({
    "com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest",
})
DEFAULT_ANDROID_BATCH_TIMEOUT_SEC = 1800
ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC = 2400
ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV = "ATT_ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC"
ODOMETRY_REPLAY_SUITES = ("com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest",)
ODOMETRY_SLOW_CORPUS_SUITES = ("com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest",)
_ODOMETRY_REPLAY_PATH_RE = re.compile(
    r"^app/src/(?:main|play|opensource)/(?:java|kotlin)/com/atrainingtracker/banalservice/"
    r"(?:odometry/|devices/raw/(?:PhoneRaw|SmartphoneRaw|RawSidecar|RawSensorSidecarFiles)|"
    r"devices/bluetooth_le/(?:BTLEBikeDevice|CscRevolutionTracker)|"
    r"devices/bluetooth_le/polar/(?:PolarRaw|RawTelemetryRow|PolarH10RunningDynamicsEstimator|PolarLiveRunningCadenceEstimator)|"
    r"devices/(?:AttFused|BarometricAltitudeFilter))|"
    r"^app/src/test/(?:java|kotlin)/com/atrainingtracker/banalservice/replay/"
    r"(?:OfflineTelemetryReplayHarness|OfflineReplayModels|OfflineReplayGroundTruth)\.kt$"
)
# ATT-10812 (Option A, ATT-10718 -> ATT-10833): Core banalservice/ paths (excluding pure UI packages)
# mechanically auto-escalate to tier-a so BLE/ANT+/sensor/odometry/filter/DB diffs always receive
# Gate 3 architectural review and second-vendor Stage 6 Cold Review.
_BANALSERVICE_TIER_A_PATH_RE = re.compile(
    r"^app/src/(?:main|play|opensource)/(?:java|kotlin)/com/atrainingtracker/banalservice/"
)
_BANALSERVICE_UI_EXCLUSION_RE = re.compile(
    r"^app/src/(?:main|play|opensource)/(?:java|kotlin)/com/atrainingtracker/banalservice/"
    r"(?:ui/|helpers/UIHelper\.java$)"
)
BUILD_CONFIG_FILES = frozenset({
    "app/build.gradle",
    "app/build.gradle.kts",
    "build.gradle",
    "build.gradle.kts",
    "settings.gradle",
    "settings.gradle.kts",
    "gradle.properties",
    "app/detekt-baseline.xml",
    "app/lint-baseline.xml",
    "app/pmd-baseline.xml",
    "app/src/main/AndroidManifest.xml",
    "app/src/play/AndroidManifest.xml",
    "app/src/opensource/AndroidManifest.xml",
})
# Canonical gate/governance control-plane paths whose edits auto-classify/escalate
# tickets to tier-a for second-vendor Stage 6 Cold Review (ATT-10509 / Q50-11).
CONTROL_PLANE_EXACT_PATHS = (
    "tools/auto_gate.py",
    "tools/po_weekly_session.py",
    "tools/verify_requirement_governance.py",
    ".agents/rules/aspice_governance.md",
)
CONTROL_PLANE_PATH_PREFIXES = (
    "tools/_governance/",
    "tools/_jira/",
)
CONTROL_PLANE_JIRA_UTIL_PATH = "tools/jira_util.py"
CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS = frozenset({
    "_require_agent2_role",
    "check_gate",
    "_verify_stage_subtask_has_agent2_pass",
    "gate_verdict",
    "validate_gate_verdict_content",
    "_verify_bug_stage5_fix_evidence",
    "_has_non_fix_bug_resolution",
    "verify_stage2_id_reservations",
    "final_review_verdict",
    "parse_final_review_verdict_cli_args",
    "verify_stage6_pass_verdict",
    "validate_stage6_review_structure",
    "validate_clean_review_text",
    "count_final_review_bounces",
    "_resolve_bounce_stage_ids",
    "_validate_stage6_probe_window_and_reuse",
    "extract_stage6_probe_ids",
    "normalize_stage6_quota_probe",
    "_normalize_probe_id",
    "_sanitize_provenance_token",
    "infer_vendor_for_model",
    "parse_stage6_provenance_fields",
    "parse_stage6_provenance_from_comments",
    "get_stage6_provenance",
    "parse_actor_provenance_from_comments",
    "resolve_actor_agentapi_metadata",
    "resolve_agentapi_conversation_provenance",
    "_die_stage6",
    "_resolve_auto_gate_repo_root",
    "_enforce_auto_gate_before_stage6",
    "_evaluate_auto_gate_status",
    "_has_verified_ticket_evidence_bundle",
    "append_post_hoc_rereview_queue_row",
    "insert_post_hoc_rereview_queue_row_lines",
    "_resolve_auto_escalated_origin_tier",
    "_evaluate_qa_gate_progression",
})
CONTROL_PLANE_JIRA_VERDICT_CONST_PREFIXES = (
    "ALLOWED_STAGE6_",
    "CANONICAL_STAGE6_",
    "KNOWN_STAGE6_",
    "KNOWN_PLAN_MODEL_",
    "MAX_STAGE6_",
    "STAGE6_",
    "FINAL_REVIEW_",
    "ACTOR_PROVENANCE_",
)
CONTROL_PLANE_JIRA_VERDICT_CONSTANTS = frozenset({
    "MAX_STAGE6_BOUNCES",
    "STAGE6_OUTAGE_PROBE_STALL_MINUTES",
    "STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS",
    "STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES",
    "ALLOWED_STAGE6_VENDORS",
    "ALLOWED_STAGE6_FALLBACK_REASONS",
    "CANONICAL_STAGE6_MODELS",
    "KNOWN_PLAN_MODEL_METADATA",
    "KNOWN_STAGE6_PLAN_MODEL_VENDORS",
    "KNOWN_STAGE6_PROVENANCE_KEYS",
    "STAGE6_PROVENANCE_KEY_BOUNDARY_RE",
    "STAGE6_PROVENANCE_LINE_RE",
    "STAGE6_PROBE_UUID_RE",
    "STAGE6_PROBE_TRUNCATED_UUID_RE",
    "STAGE6_PROBE_CONV_TOKEN_RE",
    "STAGE6_PROBE_CONTEXT_TOKEN_RE",
    "FINAL_REVIEW_BOUNCE_RE",
    "FINAL_REVIEW_PASS_TAG",
    "FINAL_REVIEW_ESCALATED_TAG",
    "FINAL_REVIEW_PASS_RE",
    "FINAL_REVIEW_ESCALATED_RE",
    "ACTOR_PROVENANCE_LINE_RE",
})
_CONTROL_PLANE_JIRA_FN_ALT = "|".join(re.escape(n) for n in sorted(CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS))
_CONTROL_PLANE_JIRA_CONST_PREFIX_ALT = "|".join(re.escape(p) for p in CONTROL_PLANE_JIRA_VERDICT_CONST_PREFIXES)
_JIRA_VERDICT_DIFF_TOKEN_RE = re.compile(
    r"""["'](?:final[-_]review[-_]verdict|gate[-_]verdict)["']"""
    rf"""|\bdef\s+(?:{_CONTROL_PLANE_JIRA_FN_ALT})\b"""
    rf"""|\b(?:{_CONTROL_PLANE_JIRA_FN_ALT})\s*\("""
    rf"""|\b(?:{_CONTROL_PLANE_JIRA_CONST_PREFIX_ALT})[A-Z0-9_]+\b"""
)
_AUTO_ESCALATION_REASON_TOKENS = ("att-10509", "auto-classification", "control-plane")
_UNIFIED_HUNK_RE = re.compile(r"^@@\s+-(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@(.*)$")
_JVM_PKG_RE = re.compile(r"^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*;?", re.MULTILINE)
_JVM_IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([A-Za-z_][A-Za-z0-9_.*]*)\s*;?", re.MULTILINE)
_JVM_DECL_RE = re.compile(
    r"^(?:(?:public|internal|protected|sealed|abstract|open|final|data|enum|value|inline|suspend|operator|infix|tailrec|external|static)\s+)*"
    r"(?:class|interface|object|typealias|fun|val|var)\s+(?:<[^>]+>\s+)?(?:[A-Za-z_][A-Za-z0-9_]*\s*\.\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)
_JVM_NOISE_SYMBOLS = frozenset({"main", "test", "init", "equals", "hashCode", "toString", "copy", "values", "valueOf"})


ANDROID_UNIT_TEST_SOURCE_ROOTS = (
    "app/src/test/java/",
    "app/src/test/kotlin/",
    "app/src/testPlay/java/",
    "app/src/testPlay/kotlin/",
    "app/src/testOpensource/java/",
    "app/src/testOpensource/kotlin/",
)


def _find_android_test_source(fqcn, repo_root):
    """Return the first existing .kt/.java source path for fqcn across main/play/opensource unit test roots."""
    rel_suffix = fqcn.replace(".", "/")
    for root_prefix in ANDROID_UNIT_TEST_SOURCE_ROOTS:
        for ext in (".kt", ".java"):
            cand = os.path.join(repo_root, root_prefix + rel_suffix + ext)
            if os.path.isfile(cand):
                return cand
    return None


def _is_opensource_only_test(fqcn, repo_root):
    """Return True iff fqcn exists under app/src/testOpensource/ and not under app/src/test/ or app/src/testPlay/."""
    outer = str(fqcn or "").split("$", 1)[0]
    if not outer:
        return False
    rel_suffix = outer.replace(".", "/")
    for shared_or_play in ("app/src/test/java/", "app/src/test/kotlin/", "app/src/testPlay/java/", "app/src/testPlay/kotlin/"):
        for ext in (".kt", ".java"):
            if os.path.isfile(os.path.join(repo_root, shared_or_play + rel_suffix + ext)):
                return False
    for os_root in ("app/src/testOpensource/java/", "app/src/testOpensource/kotlin/"):
        for ext in (".kt", ".java"):
            if os.path.isfile(os.path.join(repo_root, os_root + rel_suffix + ext)):
                return True
    return False


def _add_android_test_if_exists(fqcn, repo_root, android_tests):
    """Add fqcn to android_tests if the corresponding .kt or .java test source exists."""
    if _find_android_test_source(fqcn, repo_root) is not None:
        android_tests.add(fqcn)
        return True
    return False


def _strip_jvm_comments(text):
    """Strip /* ... */ and // ... comments for symbol declaration extraction."""
    no_block = re.sub(r"/\*[\s\S]*?\*/", " ", text)
    return re.sub(r"//[^\n]*", "", no_block)


def _extract_jvm_metadata(text, rel_path, extract_declarations=False):
    """
    Parse package name, explicit imports, wildcard packages, and (optionally) non-private
    top-level declarations from a Kotlin/Java source file.
    """
    header = text[:8192] if len(text) > 8192 else text
    m_pkg = _JVM_PKG_RE.search(header)
    if m_pkg:
        pkg = m_pkg.group(1)
    else:
        pkg_match = re.match(r"app/src/(?:main|test)/java/(.+)/[^/]+\.(?:kt|java)$", rel_path)
        pkg = pkg_match.group(1).replace("/", ".") if pkg_match else ""

    explicit_imports = set()
    wildcard_pkgs = set()
    for m_imp in _JVM_IMPORT_RE.finditer(header):
        imp = m_imp.group(1).strip()
        if imp.endswith(".*"):
            wildcard_pkgs.add(imp[:-2])
        else:
            explicit_imports.add(imp)

    stem = os.path.splitext(os.path.basename(rel_path))[0]
    symbols = set()
    if len(stem) >= 3:
        symbols.add(stem)
    if extract_declarations:
        cleaned = _strip_jvm_comments(text)
        for line in cleaned.splitlines():
            if not line or line[0].isspace() or line.startswith("private "):
                continue
            m_decl = _JVM_DECL_RE.match(line)
            if m_decl:
                sym = m_decl.group(1)
                if len(sym) >= 4 and sym not in _JVM_NOISE_SYMBOLS:
                    symbols.add(sym)

    return {
        "rel_path": rel_path,
        "pkg": pkg,
        "stem": stem,
        "explicit_imports": explicit_imports,
        "wildcard_pkgs": wildcard_pkgs,
        "symbols": frozenset(symbols),
    }


def _compile_jvm_target_spec(meta):
    """Compile symbol and qualified-reference regexes for fast caller matching."""
    syms = sorted(meta["symbols"])
    if not syms:
        return None
    alt = "|".join(re.escape(s) for s in syms)
    pkg = meta["pkg"]
    return {
        "rel_path": meta["rel_path"],
        "pkg": pkg,
        "stem": meta["stem"],
        "symbols": meta["symbols"],
        "sym_pat": re.compile(r"\b(?:" + alt + r")\b"),
        "qual_pat": re.compile(r"\b" + re.escape(pkg) + r"\.(?:" + alt + r")\b") if pkg else None,
        "import_prefixes": tuple(f"{pkg}.{s}" for s in syms) if pkg else (),
    }


def _jvm_source_matches_spec(text, meta, spec):
    """
    Return True if a Kotlin/Java file (parsed into meta/text) depends on spec via:
      - same-package symbol reference (without requiring an explicit import)
      - explicit or static/member import of any symbol in spec
      - wildcard import of spec['pkg'] paired with symbol usage
      - qualified package.Symbol reference
    """
    pkg = spec["pkg"]
    if pkg and meta["pkg"] == pkg:
        if spec["sym_pat"].search(text):
            return True
    if pkg:
        for imp in meta["explicit_imports"]:
            for pref in spec["import_prefixes"]:
                if imp == pref or imp.startswith(pref + "."):
                    return True
        if pkg in meta["wildcard_pkgs"] and spec["sym_pat"].search(text):
            return True
        if spec["qual_pat"] is not None and spec["qual_pat"].search(text):
            return True
    return False


_PY_FILE_IMPORTS_CACHE = {}


def _build_python_reverse_dep_graph(repo_root):
    """Build module-alias -> repo_rel map and reverse import adjacency list across tools/*.py and device_testing/*.py."""
    scan_roots = [
        (root_name, os.path.join(repo_root, root_name))
        for root_name in ("tools", "device_testing")
        if os.path.isdir(os.path.join(repo_root, root_name))
    ]
    if not scan_roots:
        return {}, {}

    py_files = []
    alias_to_rel = {}
    dir_local_aliases = {}
    for root_name, root_dir in scan_roots:
        for dirpath, dirnames, filenames in os.walk(root_dir):
            dirnames[:] = sorted(d for d in dirnames if d not in ("archive", "__pycache__"))
            for fname in sorted(filenames):
                if not fname.endswith(".py"):
                    continue
                full = os.path.join(dirpath, fname)
                rel = os.path.relpath(full, repo_root).replace(os.sep, "/")
                py_files.append((rel, full, root_dir))
                sub = os.path.relpath(full, root_dir).replace(os.sep, "/")
                mod_no_ext = os.path.splitext(sub)[0]
                rel_dir = os.path.dirname(rel)
                if os.path.basename(mod_no_ext) == "__init__":
                    pkg_mod = os.path.dirname(mod_no_ext).replace("/", ".")
                    if pkg_mod:
                        alias_to_rel[pkg_mod] = rel
                        alias_to_rel[f"{root_name}.{pkg_mod}"] = rel
                else:
                    dotted = mod_no_ext.replace("/", ".")
                    alias_to_rel[dotted] = rel
                    alias_to_rel[f"{root_name}.{dotted}"] = rel
                    dir_local_aliases.setdefault(rel_dir, {})[os.path.splitext(fname)[0]] = rel

    reverse_edges = {}
    for rel, full, root_dir in py_files:
        try:
            st = os.stat(full)
            cache_key = (full, st.st_size, st.st_mtime_ns)
        except OSError:
            continue
        imported_mods = _PY_FILE_IMPORTS_CACHE.get(cache_key)
        if imported_mods is None:
            try:
                with open(full, "r", encoding="utf-8", errors="replace") as fh:
                    src = fh.read()
            except OSError:
                continue
            imported_mods = set()
            try:
                tree = ast.parse(src, filename=rel)
                rel_dir_parts = os.path.dirname(os.path.relpath(full, root_dir)).replace(os.sep, "/").split("/")
                rel_dir_parts = [p for p in rel_dir_parts if p and p != "."]
                for node in ast.walk(tree):
                    if isinstance(node, ast.Import):
                        for alias in node.names:
                            name = alias.name
                            imported_mods.add(name)
                            if "." in name:
                                imported_mods.add(name.rsplit(".", 1)[0])
                    elif isinstance(node, ast.ImportFrom):
                        base = node.module or ""
                        if node.level and node.level > 0:
                            up = node.level - 1
                            prefix_parts = rel_dir_parts[: max(0, len(rel_dir_parts) - up)]
                            base = ".".join(prefix_parts + ([base] if base else []))
                        # Ignore marker-only `from verify_requirement_governance import tst` imports
                        if base in ("verify_requirement_governance", "tools.verify_requirement_governance") and node.names and all(
                            a.name == "tst" for a in node.names
                        ):
                            continue
                        if base:
                            imported_mods.add(base)
                            for alias in node.names:
                                if alias.name != "*":
                                    imported_mods.add(f"{base}.{alias.name}")
                        else:
                            for alias in node.names:
                                if alias.name != "*":
                                    imported_mods.add(alias.name)
            except SyntaxError:
                for m in re.finditer(r"^\s*(?:from|import)\s+([A-Za-z0-9_.]+)", src, re.MULTILINE):
                    imported_mods.add(m.group(1))
            if len(_PY_FILE_IMPORTS_CACHE) < 2048:
                _PY_FILE_IMPORTS_CACHE[cache_key] = frozenset(imported_mods)

        local_map = dir_local_aliases.get(os.path.dirname(rel), {})
        is_hoechstmass = rel.startswith("tools/hoechstmass/")
        for mod_name in imported_mods:
            target = local_map.get(mod_name) if "." not in mod_name else None
            if not target and is_hoechstmass and mod_name.startswith("tools."):
                bare_name = mod_name[len("tools."):]
                if "." not in bare_name:
                    target = local_map.get(bare_name)
            if not target:
                target = alias_to_rel.get(mod_name)
            if target and target != rel:
                reverse_edges.setdefault(target, set()).add(rel)

    return alias_to_rel, reverse_edges


def _discover_python_reverse_dependencies(changed_py_files, repo_root, max_non_test_depth=1):
    """Return all tools/test_*.py files affected by changed_py_files within bounded non-test hops."""
    if not changed_py_files:
        return set()
    _, reverse_edges = _build_python_reverse_dep_graph(repo_root)
    selected = set()
    visited = set()
    queue = deque()
    norm_changed = set()
    for rel in sorted(changed_py_files):
        if os.path.isfile(os.path.join(repo_root, rel)):
            norm_changed.add(rel)
            visited.add(rel)
            queue.append((rel, 0))
            if rel.startswith("tools/_jira/") and os.path.isfile(os.path.join(repo_root, "tools/jira_util.py")):
                norm_changed.add("tools/jira_util.py")
                if "tools/jira_util.py" not in visited:
                    visited.add("tools/jira_util.py")
                    queue.append(("tools/jira_util.py", 0))
            elif rel.startswith("tools/_governance/") and os.path.isfile(
                os.path.join(repo_root, "tools/verify_requirement_governance.py")
            ):
                norm_changed.add("tools/verify_requirement_governance.py")
                if "tools/verify_requirement_governance.py" not in visited:
                    visited.add("tools/verify_requirement_governance.py")
                    queue.append(("tools/verify_requirement_governance.py", 0))

    while queue:
        curr, depth = queue.popleft()
        base = os.path.basename(curr)
        if base.startswith("test_") and curr.endswith(".py"):
            selected.add(curr)
            continue

        cand = os.path.join(os.path.dirname(curr), f"test_{base}").replace(os.sep, "/")
        if os.path.isfile(os.path.join(repo_root, cand)):
            selected.add(cand)
        top_root = "device_testing" if curr.startswith("device_testing/") else "tools"
        root_cand = os.path.join(top_root, f"test_{base}").replace(os.sep, "/")
        if os.path.isfile(os.path.join(repo_root, root_cand)):
            selected.add(root_cand)

        # Do not transitively fan out through monolithic CLI hub jira_util.py unless jira_util.py itself changed
        if curr == "tools/jira_util.py" and curr not in norm_changed:
            continue
        for dep in sorted(reverse_edges.get(curr, ())):
            dep_is_test = os.path.basename(dep).startswith("test_") and dep.endswith(".py")
            if dep_is_test:
                selected.add(dep)
            elif depth < max_non_test_depth and dep not in visited:
                visited.add(dep)
                queue.append((dep, depth + 1))
    return selected


def _matches_same_pkg_stem_test(fname, test_pkg, direct_prod_pkg_stems):
    """Return True if fname is a <Stem>*Test or *<Stem>*Test unit test in the same package as a modified prod file."""
    for prod_pkg, prod_stem in direct_prod_pkg_stems:
        if test_pkg == prod_pkg and prod_stem in fname:
            return True
    return False


def _pkg_relation(test_pkg, target_pkgs):
    """Return 0 for exact same package, 1 for subpackage, 2 for cross-package."""
    if test_pkg in target_pkgs:
        return 0
    if any(test_pkg.startswith(p + ".") for p in target_pkgs):
        return 1
    return 2


def select_dependent_tests(
    changed_files,
    repo_root=REPO_ROOT,
    max_android_suites=MAX_ANDROID_SUITES_PER_TICKET,
    defer_wall_clock_benchmarks=True,
    include_slow_corpus=False,
    full_transitive_ui=False,
):
    """
    Tiered dependency-based regression test selection (bounded at max(cap, len(tier0))):
      - Tier 0 (unconditional, never truncated): directly modified app/src/test/ files,
        same-package <Stem>*Test / *<Stem>*Test stem unit tests, and mandatory contract,
        localization, and integration escalations.
      - Tier 1 (prioritized immediately after Tier 0): same-package and subpackage direct callers
        of modified production symbols.
      - Tier 2 (bounded by remaining budget): cross-package direct callers -> broad
        DATABASE_INFRA/SHARED_INFRA subtree escalations -> 1-hop main -> main transitive callers,
        with lexical FQCN tie-breaker (0 or None = unbounded).
      - Wall-clock NFR benchmark deferral (ATT-10404): when defer_wall_clock_benchmarks=True,
        suites in WALL_CLOCK_BENCHMARK_SUITES are deferred out of fan-out (unless directly
        edited in changed_files), and mixed suites in WALL_CLOCK_BENCHMARK_METHODS retain
        all functional methods while deferring only their wall-clock benchmark methods.
      - Transitive AST reverse-dependency discovery across tools/*.py -> tools/test_*.py (preserved 100%).
    """
    if max_android_suites is not None:
        if max_android_suites < 0:
            raise ValueError(f"max_android_suites must be >= 0, got {max_android_suites}")
        effective_cap = None if max_android_suites == 0 else int(max_android_suites)
    else:
        effective_cap = None

    directly_modified_tests = set()
    tier0_tests = set()
    tier1_tests = set()
    tier2_direct_cross_pkg = set()
    tier2_infra_escalation = set()
    transitive_only_tests = set()
    python_tests = set()
    changed_py_files = set()
    direct_prod_specs = []
    direct_prod_stems = set()
    direct_prod_pkg_stems = set()
    shared_infra_pkgs = set()
    arch_touched = False
    system_docs_touched = False
    build_config_touched = False
    baseline_config_touched = False
    strings_touched = False
    sensor_type_touched = False
    db_infra_touched = False
    shared_infra_touched = False
    odometry_or_replay_touched = False

    norm_files = [_normalize_repo_rel_path(f, repo_root=repo_root) for f in (changed_files or [])]
    norm_files = [f for f in norm_files if f]

    for f in norm_files:
        if _ODOMETRY_REPLAY_PATH_RE.search(f):
            odometry_or_replay_touched = True
        if f == "docs/architecture.md" or f.startswith("docs/architecture/"):
            arch_touched = True
        elif f.startswith("docs/system/") and f.endswith(".md"):
            system_docs_touched = True

        if f in BUILD_CONFIG_FILES or f.startswith(("config/detekt/", "config/pmd/")):
            build_config_touched = True
            if "baseline" in f or f.startswith(("config/detekt/", "config/pmd/")):
                baseline_config_touched = True

        if re.match(r"^app/src/(?:main|play|opensource)/res/values[^/]*/strings[^/]*\.xml$", f):
            strings_touched = True

        if f.startswith(ANDROID_UNIT_TEST_SOURCE_ROOTS) and f.endswith((".kt", ".java")):
            full_test_path = os.path.join(repo_root, f)
            if os.path.isfile(full_test_path):
                vrg = _get_vrg_module()
                runnable_suites, gradle_filters = vrg.extract_runnable_test_classes_from_jvm_file(
                    full_test_path, rel_path=f
                )
                if gradle_filters:
                    for gf in gradle_filters:
                        directly_modified_tests.add(gf)
                        tier0_tests.add(gf)
                else:
                    # Exclude non-test helper files (e.g. *Helpers.kt) and abstract base classes
                    # without @Test, while preserving minimal synthetic *Test.(kt|java) test stubs.
                    base_name = os.path.basename(f)
                    is_explicit_test_stem = base_name.endswith(("Test.kt", "Test.java"))
                    try:
                        with open(full_test_path, "r", encoding="utf-8", errors="replace") as tfh:
                            raw_txt = tfh.read()
                    except OSError:
                        raw_txt = ""
                    has_abstract = bool(re.search(r"\babstract\s+class\b", raw_txt))
                    if is_explicit_test_stem and not has_abstract:
                        fqcn = _path_to_fqcn(f)
                        if fqcn:
                            directly_modified_tests.add(fqcn)
                            tier0_tests.add(fqcn)
        elif f.startswith(("app/src/main/java/", "app/src/play/java/", "app/src/opensource/java/", "app/src/main/kotlin/", "app/src/play/kotlin/", "app/src/opensource/kotlin/")) and f.endswith((".kt", ".java")):
            full = os.path.join(repo_root, f)
            stem = os.path.splitext(os.path.basename(f))[0]
            if len(stem) >= 3:
                direct_prod_stems.add(stem)
            if stem == "SensorType":
                sensor_type_touched = True
            if stem in SHARED_INFRA_STEMS:
                shared_infra_touched = True
            if stem in DATABASE_INFRA_STEMS:
                db_infra_touched = True

            if os.path.isfile(full):
                try:
                    with open(full, "r", encoding="utf-8", errors="replace") as fh:
                        text = fh.read()
                    meta = _extract_jvm_metadata(text, f, extract_declarations=True)
                    spec = _compile_jvm_target_spec(meta)
                    if spec:
                        direct_prod_specs.append(spec)
                    if len(stem) >= 3:
                        direct_prod_pkg_stems.add((meta["pkg"], stem))
                    if stem in SHARED_INFRA_STEMS and meta["pkg"]:
                        shared_infra_pkgs.add(meta["pkg"])
                except OSError:
                    pass
            else:
                # Fallback when a changed path doesn't exist on disk (e.g. deleted file or synthetic test)
                pkg_match = re.match(r"app/src/(?:main|play|opensource)/(?:java|kotlin)/(.+)/[^/]+\.(?:kt|java)$", f)
                pkg = pkg_match.group(1).replace("/", ".") if pkg_match else ""
                if len(stem) >= 3:
                    direct_prod_pkg_stems.add((pkg, stem))
                    spec = _compile_jvm_target_spec({
                        "rel_path": f,
                        "pkg": pkg,
                        "stem": stem,
                        "symbols": frozenset({stem}),
                    })
                    if spec:
                        direct_prod_specs.append(spec)
                    if stem in SHARED_INFRA_STEMS and pkg:
                        shared_infra_pkgs.add(pkg)
        elif f.startswith(("tools/", "device_testing/")) and f.endswith(".py"):
            if os.path.isfile(os.path.join(repo_root, f)):
                changed_py_files.add(f)

        if f.startswith("tools/hoechstmass/"):
            hm_tools_dir = os.path.join(repo_root, "tools", "hoechstmass", "tools")
            if os.path.isdir(hm_tools_dir):
                for hm_fn in sorted(os.listdir(hm_tools_dir)):
                    if hm_fn.startswith("test_") and hm_fn.endswith(".py"):
                        hm_rel = f"tools/hoechstmass/tools/{hm_fn}"
                        if os.path.isfile(os.path.join(repo_root, hm_rel)):
                            python_tests.add(hm_rel)

    if changed_py_files:
        python_tests.update(_discover_python_reverse_dependencies(changed_py_files, repo_root))

    if arch_touched:
        for fqcn in (
            "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest",
            "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest",
            "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest",
            "com.atrainingtracker.trainingtracker.build.AdrCompletenessContractTest",
        ):
            _add_android_test_if_exists(fqcn, repo_root, tier0_tests)
        swe_audit = "tools/test_aspice_swe_audit.py"
        if os.path.isfile(os.path.join(repo_root, swe_audit)):
            python_tests.add(swe_audit)

    if system_docs_touched:
        build_dir = os.path.join(repo_root, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
        if os.path.isdir(build_dir):
            for fname in sorted(os.listdir(build_dir)):
                if fname.startswith("System") and fname.endswith(("ContractTest.kt", "ContractTest.java")):
                    rel = os.path.relpath(os.path.join(build_dir, fname), repo_root).replace(os.sep, "/")
                    fqcn = _path_to_fqcn(rel)
                    if fqcn:
                        tier0_tests.add(fqcn)
        doc_sys_py = "tools/test_doc_and_system_contracts.py"
        if os.path.isfile(os.path.join(repo_root, doc_sys_py)):
            python_tests.add(doc_sys_py)

    if build_config_touched:
        for fqcn in (
            "com.atrainingtracker.trainingtracker.build.ManifestAndBuildConfigContractTest",
            "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest",
        ):
            _add_android_test_if_exists(fqcn, repo_root, tier0_tests)
        if baseline_config_touched:
            base_py = "tools/test_check_static_analysis_baselines.py"
            if os.path.isfile(os.path.join(repo_root, base_py)):
                python_tests.add(base_py)

    if strings_touched:
        for fqcn in (
            "com.atrainingtracker.trainingtracker.localization.TranslationParityTest",
            "com.atrainingtracker.trainingtracker.localization.HardcodedStringsAndUnitsContractTest",
            "com.atrainingtracker.trainingtracker.localization.LocalizationPercentIntegrityTest",
        ):
            _add_android_test_if_exists(fqcn, repo_root, tier0_tests)

    if sensor_type_touched:
        for fqcn in (
            "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest",
            "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest",
        ):
            _add_android_test_if_exists(fqcn, repo_root, tier0_tests)
        gov_py = "tools/test_verify_requirement_governance.py"
        if os.path.isfile(os.path.join(repo_root, gov_py)):
            python_tests.add(gov_py)

    if shared_infra_touched:
        for fqcn in SHARED_INFRA_CONTRACT_TESTS:
            _add_android_test_if_exists(fqcn, repo_root, tier0_tests)
        integ_dir = os.path.join(repo_root, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "integration")
        if os.path.isdir(integ_dir):
            for fname in sorted(os.listdir(integ_dir)):
                if fname.endswith(("IntegrationTest.kt", "IntegrationTest.java")):
                    rel = os.path.relpath(os.path.join(integ_dir, fname), repo_root).replace(os.sep, "/")
                    fqcn = _path_to_fqcn(rel)
                    if fqcn:
                        tier0_tests.add(fqcn)

    if odometry_or_replay_touched:
        suites = ODOMETRY_REPLAY_SUITES + (ODOMETRY_SLOW_CORPUS_SUITES if include_slow_corpus else ())
        for fqcn in suites:
            _add_android_test_if_exists(fqcn, repo_root, tier1_tests)

    # Discover 1-hop transitive production dependents in app/src/main/java/
    transitive_specs = []
    if direct_prod_specs and not shared_infra_touched:
        main_root = os.path.join(repo_root, "app", "src", "main", "java")
        direct_paths = {s["rel_path"] for s in direct_prod_specs}
        direct_syms_all = sorted({sym for s in direct_prod_specs for sym in s["symbols"]})
        direct_prefilter = (
            re.compile(r"\b(?:" + "|".join(re.escape(sym) for sym in direct_syms_all) + r")\b")
            if direct_syms_all
            else None
        )
        if os.path.isdir(main_root) and direct_prefilter is not None:
            for dirpath, _, filenames in os.walk(main_root):
                for fname in filenames:
                    if not fname.endswith((".kt", ".java")):
                        continue
                    full = os.path.join(dirpath, fname)
                    rel = os.path.relpath(full, repo_root).replace(os.sep, "/")
                    if rel in direct_paths:
                        continue
                    try:
                        with open(full, "r", encoding="utf-8", errors="replace") as fh:
                            text = fh.read()
                    except OSError:
                        continue
                    if not direct_prefilter.search(text):
                        continue
                    meta = _extract_jvm_metadata(text, rel, extract_declarations=False)
                    if any(_jvm_source_matches_spec(text, meta, spec) for spec in direct_prod_specs):
                        t_spec = _compile_jvm_target_spec(meta)
                        if t_spec:
                            transitive_specs.append(t_spec)

    direct_prod_pkgs = {s["pkg"] for s in direct_prod_specs if s.get("pkg")}

    if direct_prod_specs or direct_prod_stems or shared_infra_touched:
        test_roots = [
            os.path.join(repo_root, "app", "src", src_dir, "java")
            for src_dir in ("test", "testPlay", "testOpensource")
        ]
        stem_pat = (
            re.compile(r"\b(?:" + "|".join(re.escape(s) for s in sorted(direct_prod_stems)) + r")\b")
            if direct_prod_stems
            else None
        )
        transitive_only_stems = {s["stem"] for s in transitive_specs if len(s["stem"]) >= 3} - direct_prod_stems
        all_syms = sorted(
            {sym for s in direct_prod_specs for sym in s["symbols"]}
            | {sym for s in transitive_specs for sym in s["symbols"]}
        )
        test_prefilter = (
            re.compile(r"\b(?:" + "|".join(re.escape(sym) for sym in all_syms) + r")\b")
            if all_syms
            else None
        )
        for test_root in test_roots:
            if not os.path.isdir(test_root):
                continue
            test_root_rel_prefix = os.path.relpath(test_root, repo_root).replace(os.sep, "/") + "/"
            for dirpath, _, filenames in os.walk(test_root):
                for fname in filenames:
                    if not fname.endswith(("Test.kt", "Test.java")):
                        continue
                    full = os.path.join(dirpath, fname)
                    rel = os.path.relpath(full, repo_root).replace(os.sep, "/")
                    fqcn = _path_to_fqcn(rel)
                    if not fqcn or fqcn in tier0_tests:
                        continue
                    test_pkg = fqcn.rpartition(".")[0]

                    # Tier 0: Same-package stem filename unit tests (<Stem>*Test / *<Stem>*Test)
                    if _matches_same_pkg_stem_test(fname, test_pkg, direct_prod_pkg_stems):
                        tier0_tests.add(fqcn)
                        continue

                    # Track broad shared-infrastructure / DB subtree escalation (Tier 2 sub_tier=1)
                    is_infra_subtree = False
                    if shared_infra_touched:
                        pkg_dir = os.path.dirname(rel)
                        pkg_dot = pkg_dir[len(test_root_rel_prefix):].replace("/", ".") if len(pkg_dir) > len(test_root_rel_prefix) else ""
                        if any(pkg_dot == sp or pkg_dot.startswith(sp + ".") for sp in shared_infra_pkgs):
                            is_infra_subtree = True
                        elif db_infra_touched and (
                            "DatabaseManager" in fname
                            or "Migration" in fname
                            or "/database/" in rel
                        ):
                            is_infra_subtree = True

                    has_transitive_stem = any(fname.startswith(s) for s in transitive_only_stems)
                    if test_prefilter is None and stem_pat is None and not has_transitive_stem:
                        if is_infra_subtree:
                            tier2_infra_escalation.add(fqcn)
                        continue

                    try:
                        with open(full, "r", encoding="utf-8", errors="replace") as fh:
                            text = fh.read()
                    except OSError:
                        if is_infra_subtree:
                            tier2_infra_escalation.add(fqcn)
                        continue

                    header = text[:8192] if len(text) > 8192 else text
                    has_pkg_decl = bool(_JVM_PKG_RE.search(header))

                    matched_direct = False
                    meta = None
                    if test_prefilter is not None and test_prefilter.search(text):
                        meta = _extract_jvm_metadata(text, rel, extract_declarations=False)
                        if any(_jvm_source_matches_spec(text, meta, spec) for spec in direct_prod_specs):
                            matched_direct = True

                    # Tightened stem_pat fallback: restricted strictly to synthetic/package-less
                    # test files (same-package files with `package` headers match via _jvm_source_matches_spec).
                    if not matched_direct and stem_pat is not None and not has_pkg_decl:
                        if stem_pat.search(text):
                            matched_direct = True

                    if matched_direct:
                        pkg_for_tier = meta["pkg"] if (meta is not None and meta.get("pkg")) else test_pkg
                        if _pkg_relation(pkg_for_tier, direct_prod_pkgs) in (0, 1) or any(
                            s["pkg"] == pkg_for_tier for s in direct_prod_specs
                        ):
                            tier1_tests.add(fqcn)
                        else:
                            tier2_direct_cross_pkg.add(fqcn)
                        continue

                    if is_infra_subtree:
                        tier2_infra_escalation.add(fqcn)
                        continue

                    if meta is not None and any(_jvm_source_matches_spec(text, meta, spec) for spec in transitive_specs):
                        transitive_only_tests.add(fqcn)
                        continue

                    if has_transitive_stem:
                        transitive_only_tests.add(fqcn)

    # Disjointness guarantees across tiers
    tier1_tests.difference_update(tier0_tests)
    tier2_direct_cross_pkg.difference_update(tier0_tests | tier1_tests)
    tier2_infra_escalation.difference_update(tier0_tests | tier1_tests | tier2_direct_cross_pkg)
    transitive_only_tests.difference_update(
        tier0_tests | tier1_tests | tier2_direct_cross_pkg | tier2_infra_escalation
    )

    # Defer full-suite wall-clock NFR benchmarks out of concurrent fan-out unless directly modified (ATT-10404)
    deferred_wall_clock_suites = set()
    if defer_wall_clock_benchmarks:
        for fqcn in sorted(WALL_CLOCK_BENCHMARK_SUITES):
            if fqcn in directly_modified_tests:
                continue
            was_selected = False
            for bucket in (
                tier0_tests,
                tier1_tests,
                tier2_direct_cross_pkg,
                tier2_infra_escalation,
                transitive_only_tests,
            ):
                if fqcn in bucket:
                    bucket.discard(fqcn)
                    was_selected = True
            if was_selected:
                deferred_wall_clock_suites.add(fqcn)

    # Defer slow real-corpus replay suite out of per-ticket fan-out unless opted in or directly edited (ATT-11087)
    deferred_slow_corpus_suites = set()
    if not include_slow_corpus:
        all_buckets = (tier0_tests, tier1_tests, tier2_direct_cross_pkg, tier2_infra_escalation, transitive_only_tests)
        for fqcn in sorted(ODOMETRY_SLOW_CORPUS_SUITES):
            if fqcn in directly_modified_tests:
                continue
            was_selected = any((bucket.discard(fqcn) or True) for bucket in all_buckets if fqcn in bucket)
            if was_selected or (odometry_or_replay_touched and _find_android_test_source(fqcn, repo_root) is not None):
                deferred_slow_corpus_suites.add(fqcn)

    # Defer transitive / infra-subtree ui/** Robolectric suites on pure non-UI diffs unless opted in (ATT-11087)
    deferred_transitive_ui_robolectric_suites = set()
    if not full_transitive_ui and not has_ui_prod_or_test_changes(norm_files, repo_root=repo_root):
        for bucket in (tier2_infra_escalation, transitive_only_tests):
            for fqcn in sorted(bucket):
                if fqcn not in directly_modified_tests and _is_ui_robolectric_test_suite(fqcn, repo_root):
                    bucket.discard(fqcn)
                    deferred_transitive_ui_robolectric_suites.add(fqcn)

    kept_tier0 = sorted(tier0_tests)

    def _tier1_priority_key(fqcn):
        test_pkg = fqcn.rpartition(".")[0]
        return (0 if test_pkg in direct_prod_pkgs else 1, fqcn)

    sorted_tier1 = sorted(tier1_tests, key=_tier1_priority_key)

    def _trans_pkg_tier(fqcn):
        return _pkg_relation(fqcn.rpartition(".")[0], direct_prod_pkgs)

    tier2_items = (
        [(0, 0, fqcn) for fqcn in tier2_direct_cross_pkg]
        + [(1, 0, fqcn) for fqcn in tier2_infra_escalation]
        + [(2, _trans_pkg_tier(fqcn), fqcn) for fqcn in transitive_only_tests]
    )
    sorted_tier2 = sorted(tier2_items)

    if effective_cap is None:
        kept_tier1 = sorted_tier1
        kept_tier2 = sorted_tier2
        deferred_tier1 = []
        deferred_tier2 = []
    else:
        rem_after_t0 = max(0, effective_cap - len(kept_tier0))
        kept_tier1 = sorted_tier1[:rem_after_t0]
        deferred_tier1 = sorted_tier1[rem_after_t0:]
        rem_after_t1 = max(0, rem_after_t0 - len(kept_tier1))
        kept_tier2 = sorted_tier2[:rem_after_t1]
        deferred_tier2 = sorted_tier2[rem_after_t1:]

    deferred_tier1_count = len(deferred_tier1)
    deferred_direct_hub_suite_count = deferred_tier1_count + sum(
        1 for sub_t, _, _ in deferred_tier2 if sub_t in (0, 1)
    )
    deferred_transitive_suite_count = sum(1 for sub_t, _, _ in deferred_tier2 if sub_t == 2)
    suites_capped = (deferred_direct_hub_suite_count + deferred_transitive_suite_count) > 0
    transitive_suites_capped = deferred_transitive_suite_count > 0

    kept_tier2_fqcns = [fqcn for _, _, fqcn in kept_tier2]
    kept_direct_and_infra_count = (
        len(kept_tier0)
        + len(kept_tier1)
        + sum(1 for sub_t, _, _ in kept_tier2 if sub_t in (0, 1))
    )
    android_tests = sorted(set(kept_tier0) | set(kept_tier1) | set(kept_tier2_fqcns))

    # Defer method-level wall-clock benchmarks inside active mixed suites unless directly modified (ATT-10404)
    deferred_benchmark_methods_by_suite = {}
    deferred_wall_clock_method_entries = set()
    if defer_wall_clock_benchmarks:
        selected_set = set(android_tests)
        for fqcn, methods in sorted(WALL_CLOCK_BENCHMARK_METHODS.items()):
            if fqcn in directly_modified_tests or fqcn not in selected_set:
                continue
            sorted_methods = sorted(methods)
            if sorted_methods:
                deferred_benchmark_methods_by_suite[fqcn] = sorted_methods
                for method_name in sorted_methods:
                    deferred_wall_clock_method_entries.add(f"{fqcn}#{method_name}")

    cap_deferred_fqcns = set(deferred_tier1) | {fqcn for _, _, fqcn in deferred_tier2}
    deferred_suites = sorted(
        deferred_wall_clock_suites | deferred_slow_corpus_suites | deferred_transitive_ui_robolectric_suites | cap_deferred_fqcns
    )
    deferred_wall_clock_benchmarks = sorted(deferred_wall_clock_suites | deferred_wall_clock_method_entries)
    vrg = _get_vrg_module()
    required_diff_test_classes = vrg.discover_required_diff_test_classes(
        norm_files,
        repo_root=repo_root,
        deferred_suites=deferred_wall_clock_suites,
    )

    return {
        "android_tests": android_tests,
        "python_tests": sorted(python_tests),
        "required_diff_test_classes": required_diff_test_classes,
        "max_android_suites": effective_cap,
        "suites_capped": suites_capped,
        "tier0_count": len(kept_tier0),
        "tier1_count": len(kept_tier1),
        "tier2_selected_count": len(kept_tier2),
        "deferred_direct_hub_suite_count": deferred_direct_hub_suite_count,
        "deferred_transitive_suite_count": deferred_transitive_suite_count,
        "direct_android_tests_count": kept_direct_and_infra_count,
        "transitive_only_candidates_count": len(transitive_only_tests),
        "transitive_suites_capped": transitive_suites_capped,
        "deferred_transitive_suites_count": deferred_transitive_suite_count,
        "deferred_suites": deferred_suites,
        "deferred_slow_corpus_suites": sorted(deferred_slow_corpus_suites),
        "deferred_transitive_ui_robolectric_suites": sorted(deferred_transitive_ui_robolectric_suites),
        "deferred_transitive_ui_robolectric_count": len(deferred_transitive_ui_robolectric_suites),
        "include_slow_corpus": bool(include_slow_corpus),
        "full_transitive_ui": bool(full_transitive_ui),
        "deferred_wall_clock_suites": sorted(deferred_wall_clock_suites),
        "deferred_wall_clock_benchmarks": deferred_wall_clock_benchmarks,
        "deferred_wall_clock_benchmark_count": len(deferred_wall_clock_benchmarks),
        "deferred_benchmark_methods_by_suite": deferred_benchmark_methods_by_suite,
    }


def _load_monolith_loc_config(repo_root=REPO_ROOT):
    """Parse ADVISORY_MONOLITH_LOC_THRESHOLD, MAX_MONOLITH_LOC_THRESHOLD, and MAX_MONOLITH_FILE_LOC_BASELINE."""
    advisory_threshold = 1500
    hard_threshold = 3000
    baseline = {}
    contract_path = os.path.join(
        repo_root,
        "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build",
        "ArchitectureConformanceContractTest.kt",
    )
    if not os.path.isfile(contract_path):
        return advisory_threshold, hard_threshold, baseline
    with open(contract_path, "r", encoding="utf-8", errors="replace") as fh:
        text = fh.read()
    m_adv = re.search(r"ADVISORY_MONOLITH_LOC_THRESHOLD\s*=\s*(\d+)", text)
    if m_adv:
        advisory_threshold = int(m_adv.group(1))
    m_thr = re.search(r"MAX_MONOLITH_LOC_THRESHOLD\s*=\s*(\d+)", text)
    if m_thr:
        hard_threshold = int(m_thr.group(1))
    m_map = re.search(
        r"MAX_MONOLITH_FILE_LOC_BASELINE\b[^=]*=\s*(?:mapOf\s*\(|\{)([\s\S]*?)\n\s*[)\}]",
        text,
    )
    if m_map:
        for entry in re.finditer(r'"([^"]+)"\s+to\s+(\d+)', m_map.group(1)):
            baseline[entry.group(1)] = int(entry.group(2))
    return advisory_threshold, hard_threshold, baseline


def _load_monolith_loc_baseline(repo_root=REPO_ROOT):
    """Parse MAX_MONOLITH_LOC_THRESHOLD and MAX_MONOLITH_FILE_LOC_BASELINE from ArchitectureConformanceContractTest.kt."""
    _, hard_threshold, baseline = _load_monolith_loc_config(repo_root=repo_root)
    return hard_threshold, baseline


def check_loc_budgets(ticket_key, tier, changed_files, repo_root=REPO_ROOT):
    """
    Deterministically check two-tier monolith LoC governance (ArchitectureConformanceContractTest parity:
    1,501..3,000 LoC non-blocking ADVISORY / WARN; > 3,000 LoC hard ceiling with grandfathered baselines)
    and any Stage 3 / Tier-B plan LoC budget table declarations against actual file line counts.
    """
    advisory_threshold, hard_threshold, baseline = _load_monolith_loc_config(repo_root)
    violations = []
    advisories = []
    checked = 0

    prod_prefixes = (
        ("app/src/main/java/", ""),
        ("app/src/play/java/", "play/"),
        ("app/src/opensource/java/", "opensource/"),
    )
    for rel in changed_files:
        norm_rel = rel.replace("\\", "/")
        matched = next(((p, pref) for p, pref in prod_prefixes if norm_rel.startswith(p)), None)
        if not (matched and norm_rel.endswith((".kt", ".java"))):
            continue
        matched_prefix, flavor_prefix = matched
        full = os.path.join(repo_root, norm_rel)
        if not os.path.isfile(full):
            continue
        checked += 1
        with open(full, "r", encoding="utf-8", errors="replace") as fh:
            loc = sum(1 for _ in fh)
        rel_key = flavor_prefix + norm_rel[len(matched_prefix):]
        ceiling = baseline.get(rel_key, hard_threshold)
        if loc > ceiling:
            kind = "monolith ceiling" if rel_key in baseline else f"{hard_threshold:,} LoC hard ceiling"
            violations.append(f"{rel_key}: {loc} LoC > {ceiling} ({kind})")
        elif advisory_threshold < loc <= hard_threshold:
            advisories.append(
                f"ADVISORY / WARN: {rel_key}: {loc} LoC in {advisory_threshold + 1}..{hard_threshold} "
                f"advisory band (confirm architectural cohesion rationale in Stage 3 / Stage 6 review)"
            )

    # Check Stage 3 / Tier-B declared LoC budgets if a plan/ticket doc exists
    plan_candidates = [
        os.path.join(repo_root, "docs", "engineering", "plans", f"{ticket_key}_plan.md"),
        os.path.join(repo_root, "docs", "engineering", "tickets", f"{ticket_key}.md"),
    ]
    source_dirs = [
        os.path.join(repo_root, "app", "src", "main", "java"),
        os.path.join(repo_root, "app", "src", "play", "java"),
        os.path.join(repo_root, "app", "src", "opensource", "java"),
    ]
    for p in plan_candidates:
        if not os.path.isfile(p):
            continue
        with open(p, "r", encoding="utf-8", errors="replace") as fh:
            lines = fh.readlines()
        for line in lines:
            s = line.strip()
            if not s.startswith("|"):
                continue
            cols = [c.strip() for c in s.strip("|").split("|")]
            if len(cols) < 3:
                continue
            file_match = re.search(r"`([A-Za-z0-9_./]+\.(?:kt|java))`", cols[0])
            if not file_match:
                continue
            target_name = file_match.group(1)
            budget_cell = cols[2]
            cap_match = re.search(r"<=\s*([0-9][0-9,]*)", budget_cell)
            if not cap_match:
                continue
            cap = int(cap_match.group(1).replace(",", ""))
            matched_files = []
            for src_dir in source_dirs:
                if not os.path.isdir(src_dir):
                    continue
                for dirpath, _, filenames in os.walk(src_dir):
                    for fn in filenames:
                        full = os.path.join(dirpath, fn)
                        rel_java = os.path.relpath(full, src_dir).replace(os.sep, "/")
                        if fn == os.path.basename(target_name) and (
                            "/" not in target_name or rel_java.endswith(target_name)
                        ):
                            matched_files.append((rel_java, full))
            if len(matched_files) == 1:
                checked += 1
                rel_java, full = matched_files[0]
                with open(full, "r", encoding="utf-8", errors="replace") as fh:
                    loc = sum(1 for _ in fh)
                if loc > cap:
                    violations.append(f"{rel_java}: {loc} LoC > {cap} (Stage 3 plan budget)")

    if violations:
        return False, violations
    summary = f"LoC budgets passed ({checked} file/budget check(s))."
    if advisories:
        summary = f"{summary} " + " | ".join(advisories)
    return True, summary


def scan_semicolon_packed_lines(content, is_kotlin):
    """
    Single-pass lexical state-machine detector for semicolon-packed multi-statement lines
    in Kotlin/Java production code (REQ-PRO-129.5 / ATT-10656).
    Symmetric with ArchitectureConformanceContractTest.findSemicolonPackedLines.
    """
    lines = content.splitlines()
    n = len(content)
    i = 0
    line_no = 1
    in_line_comment = False
    block_comment_depth = 0
    in_char_literal = False
    lex_stack = [["NORMAL"]]
    delim_stack = []
    last_word = ""
    cur_word = []
    line_tokens = {}

    def add_token(tok, ctx=None):
        line_tokens.setdefault(line_no, []).append((tok, ctx))

    def flush_word():
        nonlocal last_word, cur_word
        if cur_word:
            last_word = "".join(cur_word)
            cur_word = []

    while i < n:
        ch = content[i]
        nxt = content[i + 1] if i + 1 < n else ""
        if ch == "\n":
            flush_word()
            in_line_comment = False
            line_no += 1
            i += 1
            continue
        if in_line_comment:
            i += 1
            continue
        if block_comment_depth > 0:
            if is_kotlin and ch == "/" and nxt == "*":
                block_comment_depth += 1
                i += 2
            elif ch == "*" and nxt == "/":
                block_comment_depth -= 1
                i += 2
            else:
                i += 1
            continue
        if in_char_literal:
            if ch == "\\" and i + 1 < n:
                i += 2
            elif ch == "'":
                in_char_literal = False
                add_token("S")
                i += 1
            else:
                i += 1
            continue

        top_mode = lex_stack[-1]
        mode_name = top_mode[0]
        if mode_name == "DOUBLE_STRING":
            if ch == "\\" and i + 1 < n:
                i += 2
            elif is_kotlin and ch == "$" and nxt == "{":
                lex_stack.append(["TEMPLATE_EXPR", 1])
                i += 2
            elif ch == '"':
                lex_stack.pop()
                add_token("S")
                i += 1
            else:
                i += 1
            continue
        if mode_name == "RAW_STRING":
            if is_kotlin and ch == "$" and nxt == "{":
                lex_stack.append(["TEMPLATE_EXPR", 1])
                i += 2
            elif ch == '"' and i + 2 < n and content[i + 1] == '"' and content[i + 2] == '"':
                run_end = i + 3
                while run_end < n and content[run_end] == '"':
                    run_end += 1
                lex_stack.pop()
                add_token("S")
                i = run_end
            else:
                i += 1
            continue

        # NORMAL or TEMPLATE_EXPR
        if ch == "/" and nxt == "/":
            flush_word()
            in_line_comment = True
            i += 2
            continue
        if ch == "/" and nxt == "*":
            flush_word()
            block_comment_depth = 1
            i += 2
            continue
        if ch == '"' and i + 2 < n and content[i + 1] == '"' and content[i + 2] == '"':
            flush_word()
            lex_stack.append(["RAW_STRING"])
            i += 3
            continue
        if ch == '"':
            flush_word()
            lex_stack.append(["DOUBLE_STRING"])
            i += 1
            continue
        if ch == "'":
            flush_word()
            in_char_literal = True
            i += 1
            continue
        if ch.isalnum() or ch == "_":
            cur_word.append(ch)
            add_token("C")
            i += 1
            continue

        if cur_word:
            flush_word()
        if ch == "(":
            if not is_kotlin and last_word == "for":
                kind = "for_paren"
            elif not is_kotlin and last_word == "try":
                kind = "try_paren"
            else:
                kind = "paren"
            delim_stack.append(kind)
            last_word = ""
            add_token("(", kind)
        elif ch == ")":
            if delim_stack:
                delim_stack.pop()
            last_word = ""
            add_token(")")
        elif ch == "{":
            if mode_name == "TEMPLATE_EXPR":
                top_mode[1] += 1
            delim_stack.append("brace")
            last_word = ""
            add_token("{")
        elif ch == "}":
            last_word = ""
            if mode_name == "TEMPLATE_EXPR":
                top_mode[1] -= 1
                if top_mode[1] == 0:
                    lex_stack.pop()
                else:
                    if delim_stack:
                        delim_stack.pop()
                    add_token("}")
            else:
                if delim_stack:
                    delim_stack.pop()
                add_token("}")
        elif ch == ";":
            top_delim = delim_stack[-1] if delim_stack else None
            last_word = ""
            add_token(";", top_delim)
        elif not ch.isspace():
            last_word = ""
            add_token(ch)
        i += 1

    hits = []
    for ln, toks in sorted(line_tokens.items()):
        for idx, (tok, ctx) in enumerate(toks):
            if tok == ";" and ctx not in ("for_paren", "try_paren"):
                has_before = any(t not in ("{", ";") for t, _ in toks[:idx])
                has_after = any(t not in ("}", ")", ";") for t, _ in toks[idx + 1:])
                if has_before and has_after:
                    raw = lines[ln - 1] if 0 <= ln - 1 < len(lines) else ""
                    hits.append((ln, raw))
                    break
    return hits


_UNIFIED_HUNK_NEW_RE = re.compile(r"^@@\s+-\d+(?:,\d+)?\s+\+(\d+)(?:,(\d+))?\s+@@")


def _parse_diff_added_line_numbers(diff_text, target_rel=None):
    """Extract 1-based added/modified working-tree line numbers from unified diff -U0 output."""
    added = set()
    active_file_matches = target_rel is None
    for line in (diff_text or "").splitlines():
        if line.startswith("+++ "):
            path_part = line[4:].strip()
            if path_part.startswith("b/"):
                path_part = path_part[2:]
            active_file_matches = (target_rel is None) or (path_part == target_rel)
            continue
        if not active_file_matches:
            continue
        m = _UNIFIED_HUNK_NEW_RE.match(line)
        if m:
            start = int(m.group(1))
            count = int(m.group(2)) if m.group(2) is not None else 1
            if count > 0:
                added.update(range(start, start + count))
    return added


def _resolve_semicolon_diff_line_filters(prod_rels, base_ref, repo_root):
    """
    Resolve per-file working-tree added/modified line sets from git merge-base(base_ref, HEAD).
    Returns {rel: set[int] | None}, where None means fail-closed full-file scan (untracked,
    net-new, non-git, or diff failure).
    """
    if not base_ref:
        return {rel: None for rel in prod_rels}
    try:
        mb = subprocess.run(
            ["git", "-C", repo_root, "merge-base", base_ref, "HEAD"],
            capture_output=True, text=True, timeout=30, check=False,
        )
        merge_base = (mb.stdout or "").strip()
        if mb.returncode != 0 or not merge_base:
            return {rel: None for rel in prod_rels}
    except Exception:
        return {rel: None for rel in prod_rels}

    rename_map = {}
    try:
        rn = subprocess.run(
            ["git", "-C", repo_root, "diff", "-M", "--name-status", merge_base],
            capture_output=True, text=True, timeout=30, check=False,
        )
        if rn.returncode == 0:
            for row in (rn.stdout or "").splitlines():
                parts = row.split("\t")
                if len(parts) >= 3 and parts[0].startswith("R"):
                    rename_map[parts[2].replace("\\", "/")] = parts[1].replace("\\", "/")
    except Exception:
        pass

    filters = {}
    for rel in prod_rels:
        try:
            existed = subprocess.run(
                ["git", "-C", repo_root, "cat-file", "-e", f"{merge_base}:{rel}"],
                capture_output=True, text=True, timeout=30, check=False,
            )
            if existed.returncode == 0:
                diff_proc = subprocess.run(
                    ["git", "-C", repo_root, "diff", "-U0", merge_base, "--", rel],
                    capture_output=True, text=True, timeout=30, check=False,
                )
                if diff_proc.returncode == 0:
                    filters[rel] = _parse_diff_added_line_numbers(diff_proc.stdout, target_rel=rel)
                else:
                    filters[rel] = None
            elif rel in rename_map:
                old_rel = rename_map[rel]
                diff_proc = subprocess.run(
                    ["git", "-C", repo_root, "diff", "-M", "-U0", merge_base, "--", old_rel, rel],
                    capture_output=True, text=True, timeout=30, check=False,
                )
                if diff_proc.returncode == 0:
                    filters[rel] = _parse_diff_added_line_numbers(diff_proc.stdout, target_rel=rel)
                else:
                    filters[rel] = None
            else:
                # Untracked or net-new file absent at merge_base: fail closed (scan all lines).
                filters[rel] = None
        except Exception:
            filters[rel] = None
    return filters


def check_semicolon_packing(changed_files, base_ref=None, repo_root=REPO_ROOT):
    """
    Fail-closed anti-semicolon-packing check across modified Kotlin/Java production files
    (REQ-PRO-129.5 / ATT-10656). Scans full files lexically while scoping reported violations
    to working-tree merge-base added/modified lines for existing/renamed files and all lines
    for untracked/net-new files or non-git fixtures.
    """
    prod_prefixes = ("app/src/main/java/", "app/src/play/java/", "app/src/opensource/java/")
    targets = []
    for rel in changed_files:
        norm_rel = rel.replace("\\", "/")
        if not (norm_rel.startswith(prod_prefixes) and norm_rel.endswith((".kt", ".java"))):
            continue
        full = os.path.join(repo_root, norm_rel)
        if not os.path.isfile(full):
            continue
        targets.append((norm_rel, full))

    if not targets:
        return True, "Semicolon-packing check passed (0 production Kotlin/Java file(s) modified)."

    line_filters = _resolve_semicolon_diff_line_filters(
        [rel for rel, _ in targets], base_ref=base_ref, repo_root=repo_root
    )
    violations = []
    for norm_rel, full in targets:
        with open(full, "r", encoding="utf-8", errors="replace") as fh:
            text = fh.read()
        hits = scan_semicolon_packed_lines(text, is_kotlin=norm_rel.endswith(".kt"))
        allowed_lines = line_filters.get(norm_rel)
        if allowed_lines is not None:
            hits = [(ln, raw) for ln, raw in hits if ln in allowed_lines]
        for ln, raw in hits:
            violations.append(f"{norm_rel}:{ln}: {raw.strip()[:120]}")

    if violations:
        return False, violations
    return True, f"Semicolon-packing check passed ({len(targets)} modified production file(s) clean)."


def lint_ticket_deliverables(ticket_key, tier, repo_root=REPO_ROOT):
    """Check ticket deliverables for unresolved placeholders or broken local markdown links."""
    if tier == "tier-c":
        return True, ["Tier C fast lane: zero stage deliverables required."]
    paths = []
    if tier == "tier-b":
        cand = os.path.join(repo_root, "docs", "engineering", "tickets", f"{ticket_key}.md")
        if not os.path.isfile(cand):
            return False, [f"Missing Tier B combined deliverable: docs/engineering/tickets/{ticket_key}.md"]
        paths.append(cand)
    else:
        for sub, suffix in (
            ("analysis", f"{ticket_key}_analysis.md"),
            ("plans", f"{ticket_key}_plan.md"),
        ):
            cand = os.path.join(repo_root, "docs", "engineering", sub, suffix)
            if os.path.isfile(cand):
                paths.append(cand)
        combined_cand = os.path.join(repo_root, "docs", "engineering", "tickets", f"{ticket_key}.md")
        if os.path.isfile(combined_cand):
            paths.append(combined_cand)

    errors = []
    for p in paths:
        rel = os.path.relpath(p, repo_root)
        with open(p, "r", encoding="utf-8", errors="replace") as f:
            text = f.read()
        for m in PLACEHOLDER_RE.finditer(text):
            errors.append(f"{rel}: unresolved placeholder '{m.group(0)}'")
        for m in MD_LINK_RE.finditer(text):
            target = m.group(1).strip().split("#", 1)[0]
            if not target or target.startswith(("http://", "https://", "mailto:", "file://")):
                continue
            resolved = os.path.normpath(os.path.join(os.path.dirname(p), target))
            resolved_root = os.path.normpath(os.path.join(repo_root, target))
            if not os.path.exists(resolved) and not os.path.exists(resolved_root):
                errors.append(f"{rel}: broken relative link '{target}'")
    if errors:
        return False, errors
    return True, [f"Deliverable lint passed ({len(paths)} file(s))."]


def _parse_single_junit_xml(xml_path):
    """Parse one JUnit XML file into per-suite dicts, aggregate counts, failing names, and source SHA-256."""
    src_sha = _sha256_file(xml_path) if os.path.isfile(xml_path) else None
    try:
        root = ET.parse(xml_path).getroot()
    except Exception as exc:
        fname = os.path.basename(xml_path)
        return {
            "suites": [{
                "name": f"{fname} (XML parse error)",
                "source_xml": fname,
                "source_xml_sha256": src_sha,
                "tests": 0,
                "failures": 0,
                "errors": 1,
                "skipped": 0,
                "time": 0.0,
                "parse_error": str(exc),
            }],
            "total": 0,
            "failures": 0,
            "errors": 1,
            "skipped": 0,
            "failing_tests": [f"{fname} (XML parse error: {exc})"],
            "source_xml_sha256": src_sha,
        }

    suites = [root] if root.tag == "testsuite" else list(root.findall("testsuite"))
    suite_records = []
    total = failures = errors = skipped = 0
    failing_names = []
    executed_testcase_names = set()
    for suite in suites:
        s_total = s_failures = s_errors = s_skipped = 0
        for tc in suite.findall("testcase"):
            s_total += 1
            cls = tc.attrib.get("classname", "")
            name = tc.attrib.get("name", "")
            if tc.find("failure") is not None:
                s_failures += 1
                failing_names.append(f"{cls}.{name}".strip("."))
                if name:
                    executed_testcase_names.add(name)
            elif tc.find("error") is not None:
                s_errors += 1
                failing_names.append(f"{cls}.{name}".strip("."))
                if name:
                    executed_testcase_names.add(name)
            elif tc.find("skipped") is not None:
                s_skipped += 1
            elif name:
                executed_testcase_names.add(name)
        try:
            s_time = round(float(suite.attrib.get("time", 0.0) or 0.0), 6)
        except (TypeError, ValueError):
            s_time = 0.0
        suite_records.append({
            "name": suite.attrib.get("name") or os.path.basename(xml_path),
            "source_xml": os.path.basename(xml_path),
            "source_xml_sha256": src_sha,
            "tests": s_total,
            "failures": s_failures,
            "errors": s_errors,
            "skipped": s_skipped,
            "time": s_time,
        })
        total += s_total
        failures += s_failures
        errors += s_errors
        skipped += s_skipped

    return {
        "suites": suite_records,
        "total": total,
        "failures": failures,
        "errors": errors,
        "skipped": skipped,
        "failing_tests": failing_names,
        "testcase_names": sorted(executed_testcase_names),
        "source_xml_sha256": src_sha,
    }


def parse_junit_xml_files(xml_paths):
    """Parse JUnit XML files returning total tests, failures, errors, skipped, and failing test names."""
    total = failures = errors = skipped = 0
    failing_names = []
    testcase_names = set()
    for p in xml_paths:
        parsed = _parse_single_junit_xml(p)
        total += parsed["total"]
        failures += parsed["failures"]
        errors += parsed["errors"]
        skipped += parsed["skipped"]
        failing_names.extend(parsed["failing_tests"])
        testcase_names.update(parsed.get("testcase_names") or ())
    return {
        "total": total,
        "failures": failures,
        "errors": errors,
        "skipped": skipped,
        "failing_tests": failing_names,
        "testcase_names": sorted(testcase_names),
    }


def summarize_junit_xml_files(xml_paths, suite_kind=None):
    """
    ATT-9896 AC 1 / ATT-10130: Summarize JUnit XML files into compact per-suite metadata + source SHA-256
    and aggregate totals without copying raw XML blobs into git.
    """
    suites = []
    total_tests = total_failures = total_errors = total_skipped = 0
    total_time = 0.0
    source_xml_count = 0
    for p in (xml_paths or []):
        if not os.path.isfile(p):
            continue
        source_xml_count += 1
        parsed = _parse_single_junit_xml(p)
        for s in parsed["suites"]:
            if suite_kind:
                s = dict(s)
                s["suite_kind"] = suite_kind
            suites.append(s)
            total_tests += s["tests"]
            total_failures += s["failures"]
            total_errors += s["errors"]
            total_skipped += s["skipped"]
            total_time += float(s.get("time", 0.0) or 0.0)
    return {
        "totals": {
            "suites": len(suites),
            "source_xml_count": source_xml_count,
            "tests": total_tests,
            "failures": total_failures,
            "errors": total_errors,
            "skipped": total_skipped,
            "time_seconds": round(total_time, 6),
        },
        "suites": suites,
    }


def _get_base_commit_timestamp(repo_root=REPO_ROOT, base_ref="develop"):
    """Return unix timestamp of git merge-base(base_ref, HEAD) if inside a valid git repo, else None."""
    try:
        mb = subprocess.check_output(
            ["git", "-C", repo_root, "merge-base", base_ref, "HEAD"],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).strip()
        if not mb:
            return None
        out = subprocess.check_output(
            ["git", "-C", repo_root, "log", "-1", "--format=%ct", mb],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).strip()
        return float(out) if out else None
    except Exception:
        return None


def discover_connected_android_test_xmls(
    repo_root=REPO_ROOT,
    results_dir=None,
    base_ref="develop",
):
    """
    ATT-10130 / C49-11: Discover connectedDebugAndroidTest JUnit XML files recursively.
    - When `results_dir` is explicitly given, inspects it directly (failing if missing/empty).
    - Otherwise automatically discovers only fresh XMLs under app/build/outputs/androidTest-results/connected/
      modified on or after the current HEAD commit timestamp (or all XMLs in non-git tempdirs),
      preventing pre-HEAD connected XMLs from earlier Schicht tickets bleeding into unrelated bundles.
    """
    explicit = results_dir is not None
    if explicit:
        target_dir = results_dir if os.path.isabs(results_dir) else os.path.join(repo_root, results_dir)
    else:
        target_dir = os.path.join(repo_root, CONNECTED_ANDROID_TEST_RESULTS_REL_DIR)

    if not os.path.isdir(target_dir):
        return {
            "explicit": explicit,
            "dir": target_dir,
            "missing_explicit_dir": explicit,
            "xml_files": [],
        }

    found = []
    for dirpath, _, filenames in os.walk(target_dir):
        for fname in sorted(filenames):
            if fname.lower().endswith(".xml"):
                full = os.path.join(dirpath, fname)
                if os.path.isfile(full):
                    found.append(full)
    found.sort()

    if not explicit and found:
        head_ts = _get_head_commit_timestamp(repo_root=repo_root)
        if head_ts is not None:
            fresh = []
            for p in found:
                try:
                    if os.path.getmtime(p) >= head_ts:
                        fresh.append(p)
                except OSError:
                    pass
            found = fresh

    return {
        "explicit": explicit,
        "dir": target_dir,
        "missing_explicit_dir": False,
        "xml_files": found,
    }


def run_connected_android_test_ingestion(
    repo_root=REPO_ROOT,
    android_test_results_dir=None,
    base_ref="develop",
):
    """
    ATT-10130: Parse and validate connectedDebugAndroidTest JUnit XMLs when explicitly supplied
    or freshly present under app/build/outputs/androidTest-results/connected/.
    """
    disc = discover_connected_android_test_xmls(
        repo_root=repo_root,
        results_dir=android_test_results_dir,
        base_ref=base_ref,
    )
    xml_files = disc["xml_files"]
    if disc["explicit"] and (disc["missing_explicit_dir"] or not xml_files):
        msg = (
            f"Explicit --android-test-results-dir has no JUnit XML files: {disc['dir']}"
            if not disc["missing_explicit_dir"]
            else f"Explicit --android-test-results-dir does not exist: {disc['dir']}"
        )
        return {
            "present": True,
            "passed": False,
            "ran": 0,
            "failures": 0,
            "errors": 1,
            "skipped": 0,
            "xml_count": 0,
            "failing_tests": [msg],
            "xml_files": [],
            "results_dir": disc["dir"],
            "details": msg,
        }

    if not xml_files:
        return {
            "present": False,
            "passed": True,
            "ran": 0,
            "failures": 0,
            "errors": 0,
            "skipped": 0,
            "xml_count": 0,
            "failing_tests": [],
            "xml_files": [],
            "results_dir": disc["dir"],
            "details": "No connectedDebugAndroidTest XML results present.",
        }

    parsed = parse_junit_xml_files(xml_files)
    failing = list(parsed["failing_tests"])
    passed = (parsed["total"] > 0) and parsed["failures"] == 0 and parsed["errors"] == 0
    if parsed["total"] == 0 and not failing:
        failing.append("connectedDebugAndroidTest XML files contained 0 testcases.")
        passed = False
    details = (
        f"{parsed['total']} connected Android test(s) passed ({len(xml_files)} JUnit XML)."
        if passed
        else f"Failed connected Android test(s): {', '.join(failing)}"
    )
    return {
        "present": True,
        "passed": passed,
        "ran": parsed["total"],
        "failures": parsed["failures"],
        "errors": parsed["errors"],
        "skipped": parsed["skipped"],
        "xml_count": len(xml_files),
        "failing_tests": failing,
        "xml_files": xml_files,
        "results_dir": disc["dir"],
        "details": details,
    }


def _run_cmd(cmd, cwd, timeout=900):
    proc = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)
    return proc.returncode, proc.stdout, proc.stderr


_PYTHON_UNITTEST_JSON_RUNNER = r'''
import importlib.util
import json
import os
import sys
import time
import unittest

json_out_path = sys.argv[1]
test_file = sys.argv[2]
cwd = os.getcwd()
for p in (cwd, os.path.join(cwd, "tools"), os.path.join(cwd, "device_testing")):
    if os.path.isdir(p) and p not in sys.path:
        sys.path.insert(0, p)

norm_tf = test_file.replace("\\", "/").lstrip("./")
mod_stem = os.path.splitext(os.path.basename(norm_tf))[0]

def _load_suite(tf):
    loader = unittest.TestLoader()
    abs_tf = os.path.abspath(tf)
    rel = os.path.relpath(abs_tf, cwd)
    if not rel.startswith("..") and rel.endswith(".py"):
        dotted = os.path.splitext(rel)[0].replace(os.sep, ".")
        if all(part.isidentifier() for part in dotted.split(".")):
            try:
                return loader.loadTestsFromName(dotted)
            except Exception:
                pass
    spec = importlib.util.spec_from_file_location(mod_stem, abs_tf)
    if spec is None or spec.loader is None:
        raise ImportError(f"Cannot load Python test module from {tf}")
    mod = importlib.util.module_from_spec(spec)
    sys.modules[mod_stem] = mod
    spec.loader.exec_module(mod)
    return loader.loadTestsFromModule(mod)

def _describe_test(test):
    method_name = getattr(test, "_testMethodName", None)
    if method_name:
        cls_only = test.__class__.__name__
        classname = f"{mod_stem}.{cls_only}"
        test_id = f"{norm_tf}::{cls_only}.{method_name}"
        return test_id, classname, method_name
    raw_id = test.id() if hasattr(test, "id") else str(test)
    return f"{norm_tf}::{raw_id}", mod_stem, str(raw_id)

def _fmt_err(result_obj, test, err):
    try:
        txt = result_obj._exc_info_to_string(err, test).strip()
        if len(txt) > 2000:
            return txt[-2000:]
        return txt
    except Exception:
        return repr(err)

class _StructuredJsonTestResult(unittest.TestResult):
    def __init__(self):
        super().__init__()
        self._start_times = {}
        self._recorded_keys = set()
        self._subtest_failures = {}
        self.records = []

    def startTest(self, test):
        super().startTest(test)
        self._start_times[id(test)] = time.monotonic()

    def _elapsed(self, test):
        t0 = self._start_times.pop(id(test), None)
        return round(max(0.0, time.monotonic() - t0), 6) if t0 is not None else 0.0

    def _record(self, test, status, message=""):
        test_id, classname, name = _describe_test(test)
        key = (test_id, status)
        if key in self._recorded_keys:
            return
        self._recorded_keys.add(key)
        self.records.append({
            "test_id": test_id,
            "source_file": norm_tf,
            "classname": classname,
            "name": name,
            "status": status,
            "duration_s": self._elapsed(test),
            "message": message,
        })

    def addSuccess(self, test):
        super().addSuccess(test)
        self._record(test, "PASS", "")

    def addFailure(self, test, err):
        super().addFailure(test, err)
        self._record(test, "FAIL", _fmt_err(self, test, err))

    def addError(self, test, err):
        super().addError(test, err)
        self._record(test, "ERROR", _fmt_err(self, test, err))

    def addSkip(self, test, reason):
        super().addSkip(test, reason)
        self._record(test, "SKIP", str(reason or ""))

    def addExpectedFailure(self, test, err):
        super().addExpectedFailure(test, err)
        self._record(test, "PASS", f"expected failure: {_fmt_err(self, test, err)}")

    def addUnexpectedSuccess(self, test):
        super().addUnexpectedSuccess(test)
        self._record(test, "FAIL", "Unexpected success")

    def addSubTest(self, test, subtest, err):
        super().addSubTest(test, subtest, err)
        if err is not None:
            st_kind = "FAIL" if issubclass(err[0], test.failureException) else "ERROR"
            self._subtest_failures.setdefault(id(test), []).append((st_kind, _fmt_err(self, subtest, err)))

    def stopTest(self, test):
        sub_fails = self._subtest_failures.pop(id(test), None)
        if sub_fails:
            test_id, classname, name = _describe_test(test)
            already = any(r["test_id"] == test_id for r in self.records)
            if not already:
                status = "ERROR" if any(k == "ERROR" for k, _ in sub_fails) else "FAIL"
                msg = "\n---\n".join(m for _, m in sub_fails)
                if len(msg) > 2000:
                    msg = msg[-2000:]
                self._record(test, status, msg)
        super().stopTest(test)

res = _StructuredJsonTestResult()
suite_t0 = time.monotonic()
load_err = None
try:
    suite = _load_suite(test_file)
    suite.run(res)
except Exception as exc:
    import traceback
    load_err = traceback.format_exc()
    res.records.append({
        "test_id": f"{norm_tf}::module_load",
        "source_file": norm_tf,
        "classname": mod_stem,
        "name": "module_load",
        "status": "ERROR",
        "duration_s": round(max(0.0, time.monotonic() - suite_t0), 6),
        "message": load_err[-2000:],
    })
finally:
    total_s = round(max(0.0, time.monotonic() - suite_t0), 6)
    payload = {
        "source_file": norm_tf,
        "tests": len(res.records),
        "passed": sum(1 for r in res.records if r["status"] == "PASS"),
        "failures": sum(1 for r in res.records if r["status"] == "FAIL"),
        "errors": sum(1 for r in res.records if r["status"] == "ERROR"),
        "skipped": sum(1 for r in res.records if r["status"] == "SKIP"),
        "time_seconds": total_s,
        "testcases": res.records,
    }
    os.makedirs(os.path.dirname(os.path.abspath(json_out_path)), exist_ok=True)
    with open(json_out_path, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, indent=2, sort_keys=True)

ok = (load_err is None) and res.wasSuccessful() and payload["failures"] == 0 and payload["errors"] == 0
sys.exit(0 if ok else 1)
'''


def run_python_tests(test_files, repo_root=REPO_ROOT):
    """
    Run selected Python unit test files via a structured unittest.TestResult JSON runner (ATT-10106 / Q49-04).
    Never greps raw stdout/stderr for 'ERROR:' so error logs emitted by code-under-test cannot produce bogus failures.
    """
    if not test_files:
        return {
            "passed": True,
            "ran": 0,
            "passed_count": 0,
            "failures": 0,
            "errors": 0,
            "skipped": 0,
            "time_seconds": 0.0,
            "failing_tests": [],
            "testcases": [],
            "suites": [],
            "details": "No Python tests selected.",
        }
    import tempfile

    failing = []
    all_testcases = []
    suites = []
    ran = passed_count = failure_count = error_count = skipped_count = 0
    total_time = 0.0

    with tempfile.TemporaryDirectory(prefix="att_py_unittest_") as tmp_dir:
        for idx, tf in enumerate(test_files):
            norm_tf = _normalize_repo_rel_path(tf, repo_root=repo_root) or tf
            json_out_path = os.path.join(tmp_dir, f"py_result_{idx}.json")
            try:
                rc, out, err = _run_cmd(
                    [sys.executable, "-c", _PYTHON_UNITTEST_JSON_RUNNER, json_out_path, norm_tf],
                    cwd=repo_root,
                    timeout=900,
                )
            except subprocess.TimeoutExpired:
                failing.append(f"{norm_tf} (timed out after 900s)")
                error_count += 1
                continue
            if os.path.isfile(json_out_path):
                with open(json_out_path, "r", encoding="utf-8") as fh:
                    file_data = json.load(fh)
                tcs = list(file_data.get("testcases") or [])
                all_testcases.extend(tcs)
                f_tests = int(file_data.get("tests", len(tcs)) or 0)
                f_pass = int(file_data.get("passed", 0) or 0)
                f_fail = int(file_data.get("failures", 0) or 0)
                f_err = int(file_data.get("errors", 0) or 0)
                f_skip = int(file_data.get("skipped", 0) or 0)
                f_time = float(file_data.get("time_seconds", 0.0) or 0.0)
                suites.append({
                    "source_file": file_data.get("source_file") or norm_tf,
                    "tests": f_tests,
                    "passed": f_pass,
                    "failures": f_fail,
                    "errors": f_err,
                    "skipped": f_skip,
                    "time_seconds": round(f_time, 6),
                })
                ran += f_tests
                passed_count += f_pass
                failure_count += f_fail
                error_count += f_err
                skipped_count += f_skip
                total_time += f_time

                file_failing = [tc["test_id"] for tc in tcs if tc.get("status") in ("FAIL", "ERROR") and tc.get("test_id")]
                failing.extend(file_failing)
                if rc != 0 and not file_failing:
                    failing.append(f"{norm_tf} (exit rc={rc})")
                    error_count += 1
            else:
                if rc != 0:
                    failing.append(f"{norm_tf} (runner failed without structured JSON, rc={rc})")
                    error_count += 1
                else:
                    combined = (out or "") + "\n" + (err or "")
                    m = re.search(r"Ran (\d+) test", combined)
                    if m:
                        n = int(m.group(1))
                        ran += n
                        passed_count += n

    return {
        "passed": len(failing) == 0,
        "ran": ran,
        "passed_count": passed_count,
        "failures": failure_count,
        "errors": error_count,
        "skipped": skipped_count,
        "time_seconds": round(total_time, 6),
        "failing_tests": failing,
        "testcases": all_testcases,
        "suites": suites,
        "details": f"{ran} Python tests passed." if not failing else f"Failed: {', '.join(failing)}",
    }


def partition_test_batches(test_classes, batch_size=DEFAULT_BATCH_SIZE):
    """
    Partition test_classes deterministically into sequential chunks of at most batch_size,
    isolating ISOLATED_HEAVY_SUITES into dedicated single-class batches (ATT-10797).
    """
    if batch_size is None:
        batch_size = DEFAULT_BATCH_SIZE
    if batch_size < 1:
        raise ValueError(f"batch_size must be >= 1, got {batch_size}")
    regular = []
    isolated = []
    for fqcn in test_classes:
        if fqcn in ISOLATED_HEAVY_SUITES:
            isolated.append([fqcn])
        else:
            regular.append(fqcn)
    batches = [regular[i : i + batch_size] for i in range(0, len(regular), batch_size)]
    batches.extend(isolated)
    return batches


def resolve_isolated_heavy_suite_min_timeout(env=None):
    """Resolve minimum command timeout (seconds) for ISOLATED_HEAVY_SUITES batches (ATT-11028)."""
    env_map = os.environ if env is None else env
    raw = str(env_map.get(ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV) or "").strip()
    if not raw:
        return ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC
    try:
        parsed = int(float(raw))
        if parsed >= 1:
            return parsed
    except (ValueError, TypeError, OverflowError):
        pass
    print(
        f"WARNING: Ignoring invalid {ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV}={raw!r}; "
        f"using default {ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC}s.",
        file=sys.stderr,
    )
    return ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC


def resolve_android_batch_timeout(batch, cmd_timeout=None, env=None):
    """
    Resolve effective per-batch Gradle timeout (seconds), enforcing >= ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC
    for ISOLATED_HEAVY_SUITES batches while preserving standard timeouts for non-heavy batches (ATT-11028).
    """
    if cmd_timeout is not None:
        base_timeout = int(cmd_timeout)
        if base_timeout < 1:
            raise ValueError(f"cmd_timeout must be >= 1, got {cmd_timeout}")
    else:
        base_timeout = DEFAULT_ANDROID_BATCH_TIMEOUT_SEC
    if any(tc in ISOLATED_HEAVY_SUITES for tc in (batch or ())):
        heavy_floor = resolve_isolated_heavy_suite_min_timeout(env=env)
        return max(base_timeout, heavy_floor)
    return base_timeout


def _is_android_build_input(rel_path):
    """Return True if repo-relative rel_path is an Android source, resource, asset, or Gradle build input."""
    norm = rel_path.replace("\\", "/").lstrip("./")
    if norm.startswith(("app/build/", ".gradle/", ".kotlin/")):
        return False
    if norm.startswith(("app/src/", "gradle/", "app/build.gradle", "build.gradle", "settings.gradle")):
        return True
    if norm == "gradle.properties":
        return True
    return norm.endswith((".kt", ".java", ".xml", ".gradle", ".kts", ".properties", ".toml"))


def _max_changed_source_mtime(changed_files, repo_root=REPO_ROOT):
    """Return max st_mtime across existing Android/Gradle input files in changed_files, or None."""
    if not changed_files:
        return None
    latest = None
    for rel in changed_files:
        if not _is_android_build_input(rel):
            continue
        full = os.path.join(repo_root, rel)
        if os.path.isfile(full):
            try:
                mtime = os.path.getmtime(full)
                if latest is None or mtime > latest:
                    latest = mtime
            except OSError:
                pass
    return latest


def _read_junit_testsuite_name(xml_path):
    """
    Fast-read the root <testsuite name="..."> attribute from a JUnit XML file without
    parsing the full document. Returns None on missing, non-testsuite, or malformed XML.
    """
    try:
        with open(xml_path, "rb") as fh:
            for _, elem in ET.iterparse(fh, events=("start",)):
                tag = elem.tag.rsplit("}", 1)[-1]
                if tag == "testsuite":
                    name = str(elem.attrib.get("name") or "").strip()
                    return name or None
                if tag != "testsuites":
                    return None
    except Exception:
        return None
    return None


def _match_junit_suite_owner(suite_name, test_classes_set):
    """Return owning tc from test_classes_set when suite_name == tc or starts with f'{tc}$', else None."""
    if not suite_name or not test_classes_set:
        return None
    if suite_name in test_classes_set:
        return suite_name
    if "$" in suite_name:
        idx = suite_name.find("$")
        while idx != -1:
            prefix = suite_name[:idx]
            if prefix in test_classes_set:
                return prefix
            idx = suite_name.find("$", idx + 1)
    return None


def _find_matching_junit_xmls(xml_dir, test_classes):
    """
    Return sorted list of (full_path, tc_owner) for all TEST-*.xml files in xml_dir
    matching any tc in test_classes by exact filename (TEST-<tc>.xml / TEST-<tc>$*.xml)
    or by root <testsuite name="..."> fallback for Gradle 9.6 hash-shortened filenames.
    """
    if not os.path.isdir(xml_dir) or not test_classes:
        return []
    test_classes_set = set(test_classes)
    exact_to_tc = {f"TEST-{tc}.xml": tc for tc in test_classes_set}
    inner_prefixes = tuple(f"TEST-{tc}$" for tc in test_classes_set)
    matches = []
    for fname in sorted(os.listdir(xml_dir)):
        if not (fname.startswith("TEST-") and fname.endswith(".xml")):
            continue
        full = os.path.join(xml_dir, fname)
        if not os.path.isfile(full):
            continue
        if fname in exact_to_tc:
            matches.append((full, exact_to_tc[fname]))
        elif fname.startswith(inner_prefixes):
            stem = fname[len("TEST-") : -len(".xml")]
            owner = _match_junit_suite_owner(stem, test_classes_set)
            if owner is not None:
                matches.append((full, owner))
        else:
            suite_name = _read_junit_testsuite_name(full)
            owner = _match_junit_suite_owner(suite_name, test_classes_set)
            if owner is not None:
                matches.append((full, owner))
    return matches


def _resolve_exact_junit_xmls_by_tc(xml_dir, test_classes):
    """
    Resolve {tc: xml_path} in xml_dir for each tc in test_classes.
    Fast-paths exact TEST-<tc>.xml and falls back to <testsuite name="..."> matching tc
    for Gradle 9.6 hash-shortened XML filenames.
    """
    resolved = {}
    if not os.path.isdir(xml_dir) or not test_classes:
        return resolved
    unresolved = set()
    for tc in test_classes:
        exact = os.path.join(xml_dir, f"TEST-{tc}.xml")
        if os.path.isfile(exact):
            resolved[tc] = exact
        else:
            unresolved.add(tc)
    if not unresolved:
        return resolved
    for fname in sorted(os.listdir(xml_dir)):
        if not (fname.startswith("TEST-") and fname.endswith(".xml")):
            continue
        full = os.path.join(xml_dir, fname)
        if not os.path.isfile(full):
            continue
        suite_name = _read_junit_testsuite_name(full)
        if suite_name in unresolved:
            resolved[suite_name] = full
            unresolved.remove(suite_name)
            if not unresolved:
                break
    return resolved


def _clear_batch_junit_xmls(xml_dir, test_classes):
    """Remove pre-existing JUnit XMLs for test_classes before executing a Gradle batch."""
    for target, _ in _find_matching_junit_xmls(xml_dir, test_classes):
        if os.path.isfile(target):
            os.remove(target)


def _stage_xml_file(src_path, stage_dir):
    """Copy a JUnit XML file into stage_dir so subsequent Gradle batch runs cannot delete it."""
    os.makedirs(stage_dir, exist_ok=True)
    dst_path = os.path.join(stage_dir, os.path.basename(src_path))
    shutil.copy2(src_path, dst_path)
    return dst_path


def _atomic_write_json(target_path, payload):
    """Write JSON payload atomically via temp file in target_path's directory + os.replace."""
    parent_dir = os.path.dirname(os.path.abspath(target_path))
    if parent_dir:
        os.makedirs(parent_dir, exist_ok=True)
    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w",
            encoding="utf-8",
            dir=parent_dir,
            prefix=f".{os.path.basename(target_path)}.",
            suffix=".tmp",
            delete=False,
        ) as fh:
            tmp_path = fh.name
            json.dump(payload, fh, indent=2, sort_keys=True)
        os.replace(tmp_path, target_path)
    except BaseException:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
        raise


def _atomic_copy2_preserving_mtime(src_path, dst_path):
    """Atomically copy src_path to dst_path via temp file + os.replace while preserving mtime."""
    parent_dir = os.path.dirname(os.path.abspath(dst_path))
    if parent_dir:
        os.makedirs(parent_dir, exist_ok=True)
    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(
            dir=parent_dir,
            prefix=f".{os.path.basename(dst_path)}.",
            suffix=".tmp",
            delete=False,
        ) as fh:
            tmp_path = fh.name
        shutil.copy2(src_path, tmp_path)
        os.replace(tmp_path, dst_path)
    except BaseException:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
        raise


def _resolve_junit_cache_dir(junit_cache_dir=None):
    """Resolve persistent per-ticket/SHA JUnit XML cache root directory."""
    if junit_cache_dir is not None:
        raw = str(junit_cache_dir).strip()
        return os.path.abspath(os.path.expanduser(raw)) if raw else None
    env_raw = (os.environ.get(JUNIT_CACHE_DIR_ENV) or "").strip()
    if env_raw:
        return os.path.abspath(os.path.expanduser(env_raw))
    return os.path.abspath(os.path.expanduser(DEFAULT_JUNIT_CACHE_DIR))


def _resolve_junit_cache_max_entries(junit_cache_max_entries=None):
    """Resolve bounded LRU max entry count (>= 1) for persistent JUnit XML cache."""
    if junit_cache_max_entries is not None:
        val = int(junit_cache_max_entries)
    else:
        env_raw = (os.environ.get(JUNIT_CACHE_MAX_ENTRIES_ENV) or "").strip()
        val = int(env_raw) if env_raw else DEFAULT_JUNIT_CACHE_MAX_ENTRIES
    if val < 1:
        raise ValueError(f"junit_cache_max_entries must be >= 1, got {val}")
    return val


def _sanitize_cache_key_segment(value):
    """Sanitize a ticket key or commit SHA segment into a safe single path component."""
    cleaned = re.sub(r"[^A-Za-z0-9._-]", "_", str(value or "").strip())
    if not cleaned or cleaned in (".", ".."):
        return ""
    return cleaned


def _junit_cache_entry_dir(cache_root, ticket_key, commit_sha):
    """Return <cache_root>/<KEY>/<SHORT_SHA> path or None when key/SHA is unavailable."""
    if not cache_root or not ticket_key or not commit_sha or commit_sha == "UNKNOWN":
        return None
    safe_key = _sanitize_cache_key_segment(ticket_key)
    short_sha = _sanitize_cache_key_segment(str(commit_sha).strip()[:12])
    if not safe_key or not short_sha:
        return None
    return os.path.join(cache_root, safe_key, short_sha)


def _is_safe_cache_xml_filename(xml_name):
    """Return True iff xml_name is a single non-empty filename without path separators or traversal."""
    if not isinstance(xml_name, str) or not xml_name or xml_name != xml_name.strip():
        return False
    if xml_name in (".", ".."):
        return False
    if "/" in xml_name or "\\" in xml_name:
        return False
    return os.path.basename(xml_name) == xml_name


@contextlib.contextmanager
def _junit_cache_lock(cache_root):
    """
    Acquire an exclusive POSIX flock on <cache_root>/.cache.lock for cross-lane cache safety.
    Never acquires /tmp/att_build_merge.lock inside this lock (zero AB-BA deadlock risk).
    """
    if not cache_root:
        yield
        return
    os.makedirs(cache_root, exist_ok=True)
    lock_path = os.path.join(cache_root, JUNIT_CACHE_LOCK_FILENAME)
    with open(lock_path, "a+", encoding="utf-8") as lock_fh:
        while True:
            try:
                fcntl.flock(lock_fh.fileno(), fcntl.LOCK_EX)
                break
            except InterruptedError:
                continue
        try:
            yield
        finally:
            try:
                fcntl.flock(lock_fh.fileno(), fcntl.LOCK_UN)
            except OSError:
                pass


def _load_junit_cache_meta(entry_dir):
    """Load cache_meta.json dict from <cache_root>/<KEY>/<SHORT_SHA>/, or None."""
    if not entry_dir:
        return None
    meta_path = os.path.join(entry_dir, JUNIT_CACHE_META_FILENAME)
    if not os.path.isfile(meta_path):
        return None
    try:
        with open(meta_path, "r", encoding="utf-8", errors="replace") as fh:
            data = json.load(fh)
        return data if isinstance(data, dict) else None
    except Exception:
        return None


def _touch_cache_entry_recency(entry_dir):
    """Bump LRU recency of cache_meta.json and entry_dir without altering XML mtimes."""
    if not entry_dir or not os.path.isdir(entry_dir):
        return
    meta_path = os.path.join(entry_dir, JUNIT_CACHE_META_FILENAME)
    for target in (meta_path, entry_dir):
        if os.path.exists(target):
            try:
                os.utime(target, None)
            except OSError:
                pass


def _prune_junit_cache_unlocked(cache_root, max_entries=DEFAULT_JUNIT_CACHE_MAX_ENTRIES, active_entry_dir=None):
    """Prune oldest inactive <KEY>/<SHORT_SHA>/ cache entries by LRU recency (caller holds _junit_cache_lock)."""
    if not cache_root or not os.path.isdir(cache_root):
        return []
    if max_entries < 1:
        raise ValueError(f"max_entries must be >= 1, got {max_entries}")

    active_abs = os.path.abspath(active_entry_dir) if active_entry_dir else None
    entries = []
    try:
        key_names = sorted(os.listdir(cache_root))
    except OSError:
        return []

    for key_name in key_names:
        key_dir = os.path.join(cache_root, key_name)
        try:
            if not os.path.isdir(key_dir) or os.path.islink(key_dir):
                continue
            sha_names = sorted(os.listdir(key_dir))
        except OSError:
            continue
        for sha_name in sha_names:
            sha_dir = os.path.join(key_dir, sha_name)
            try:
                if not os.path.isdir(sha_dir) or os.path.islink(sha_dir):
                    continue
                dir_mtime = os.path.getmtime(sha_dir)
                meta_path = os.path.join(sha_dir, JUNIT_CACHE_META_FILENAME)
                meta_mtime = os.path.getmtime(meta_path) if os.path.isfile(meta_path) else 0.0
                recency = max(dir_mtime, meta_mtime)
            except OSError:
                continue
            entries.append((recency, os.path.abspath(sha_dir), key_dir))

    if len(entries) <= max_entries:
        return []

    entries.sort(key=lambda item: (item[0], item[1]))
    to_remove = len(entries) - max_entries
    pruned = []
    for _, entry_abs, key_dir in entries:
        if len(pruned) >= to_remove:
            break
        if active_abs and entry_abs == active_abs:
            continue
        shutil.rmtree(entry_abs, ignore_errors=True)
        pruned.append(entry_abs)
        try:
            if os.path.isdir(key_dir) and not os.listdir(key_dir):
                os.rmdir(key_dir)
        except OSError:
            pass
    return pruned


def _prune_junit_cache(cache_root, max_entries=DEFAULT_JUNIT_CACHE_MAX_ENTRIES, active_entry_dir=None):
    """Prune oldest inactive <KEY>/<SHORT_SHA>/ cache entries by LRU recency under _junit_cache_lock."""
    if not cache_root or not os.path.isdir(cache_root):
        return []
    if max_entries < 1:
        raise ValueError(f"max_entries must be >= 1, got {max_entries}")
    with _junit_cache_lock(cache_root):
        return _prune_junit_cache_unlocked(
            cache_root,
            max_entries=max_entries,
            active_entry_dir=active_entry_dir,
        )


def _required_wall_clock_methods(test_fqcn, deferred_benchmark_methods=None):
    """Return wall-clock benchmark methods in WALL_CLOCK_BENCHMARK_METHODS that are NOT deferred."""
    all_bench = set(WALL_CLOCK_BENCHMARK_METHODS.get(test_fqcn) or ())
    if not all_bench:
        return set()
    deferred = set((deferred_benchmark_methods or {}).get(test_fqcn) or ())
    return all_bench - deferred


def _persist_batch_junit_xmls(
    test_classes,
    xml_dir,
    ticket_key,
    commit_sha,
    junit_cache_dir=None,
    junit_cache_max_entries=None,
    deferred_benchmark_methods=None,
):
    """
    Atomically persist passing JUnit XMLs and commit-SHA metadata into
    <junit_cache_dir>/<KEY>/<SHORT_SHA>/ under _junit_cache_lock and prune oldest entries beyond max_entries.
    """
    if not ticket_key or not commit_sha or commit_sha == "UNKNOWN" or not test_classes or not os.path.isdir(xml_dir):
        return None
    cache_root = _resolve_junit_cache_dir(junit_cache_dir)
    max_entries = _resolve_junit_cache_max_entries(junit_cache_max_entries)
    entry_dir = _junit_cache_entry_dir(cache_root, ticket_key, commit_sha)
    if not entry_dir:
        return None

    with _junit_cache_lock(cache_root):
        os.makedirs(entry_dir, exist_ok=True)
        existing_meta = _load_junit_cache_meta(entry_dir)
        if existing_meta and existing_meta.get("commit_sha") == commit_sha and isinstance(existing_meta.get("suites"), dict):
            suites = dict(existing_meta["suites"])
        else:
            suites = {}
            # Clear mismatched files on hypothetical 12-char short-SHA collision with a different full SHA
            if existing_meta and existing_meta.get("commit_sha") != commit_sha:
                try:
                    for fname in os.listdir(entry_dir):
                        if fname.endswith(".xml"):
                            try:
                                os.unlink(os.path.join(entry_dir, fname))
                            except OSError:
                                pass
                except OSError:
                    pass

        now_utc = dt.datetime.now(dt.timezone.utc).isoformat()
        updated = False
        resolved_xmls = _resolve_exact_junit_xmls_by_tc(xml_dir, test_classes)
        for tc in test_classes:
            src_xml = resolved_xmls.get(tc)
            if not src_xml or not os.path.isfile(src_xml):
                continue
            parsed = _parse_single_junit_xml(src_xml)
            if parsed["total"] <= 0 or parsed["failures"] > 0 or parsed["errors"] > 0:
                continue
            new_deferred = sorted((deferred_benchmark_methods or {}).get(tc) or ())
            xml_filename = os.path.basename(src_xml)
            dst_xml = os.path.join(entry_dir, xml_filename)
            # Guard against a partial deferred run overwriting an existing complete benchmark XML at the same SHA
            if new_deferred and tc in suites and isinstance(suites[tc], dict):
                existing_meta_suite = suites[tc]
                existing_name = existing_meta_suite.get("xml_file") or xml_filename
                existing_dst = (
                    os.path.join(entry_dir, existing_name)
                    if _is_safe_cache_xml_filename(existing_name)
                    else dst_xml
                )
                existing_sha = str(existing_meta_suite.get("xml_sha256") or "").strip().lower()
                if os.path.isfile(existing_dst) and _VALID_SHA256_RE.match(existing_sha) and _sha256_file(existing_dst).lower() == existing_sha:
                    existing_parsed = _parse_single_junit_xml(existing_dst)
                    if existing_parsed["total"] > 0 and existing_parsed["failures"] == 0 and existing_parsed["errors"] == 0:
                        existing_cases = set(existing_parsed.get("testcase_names") or ())
                        new_cases = set(parsed.get("testcase_names") or ())
                        missing_from_new = set(new_deferred) & (existing_cases - new_cases)
                        if missing_from_new:
                            continue
            _atomic_copy2_preserving_mtime(src_xml, dst_xml)
            try:
                xml_mtime = os.path.getmtime(dst_xml)
            except OSError:
                continue
            suites[tc] = {
                "commit_sha": commit_sha,
                "xml_file": xml_filename,
                "xml_mtime": xml_mtime,
                "xml_sha256": parsed.get("source_xml_sha256") or _sha256_file(dst_xml),
                "tests": int(parsed["total"]),
                "deferred_benchmark_methods": new_deferred,
                "recorded_at_utc": now_utc,
            }
            updated = True

        if not updated:
            return None

        payload = {
            "schema_version": "1.0.0",
            "ticket_key": str(ticket_key),
            "commit_sha": commit_sha,
            "short_sha": os.path.basename(entry_dir),
            "updated_at_utc": now_utc,
            "suites": suites,
        }
        _atomic_write_json(os.path.join(entry_dir, JUNIT_CACHE_META_FILENAME), payload)
        _touch_cache_entry_recency(entry_dir)
        _prune_junit_cache_unlocked(cache_root, max_entries=max_entries, active_entry_dir=entry_dir)
    return entry_dir


def _discover_dirty_working_tree_files(repo_root=REPO_ROOT):
    """Return sorted repo-relative paths with uncommitted, staged, or untracked working-tree edits."""
    dirty = set(discover_changed_files(repo_root=repo_root, base_ref="HEAD"))
    try:
        out = subprocess.check_output(
            ["git", "-C", repo_root, "ls-files", "--others", "--exclude-standard"],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=30,
        )
        for line in out.splitlines():
            if line.strip():
                dirty.add(line.strip())
    except Exception:
        pass
    return sorted(dirty)


def _has_dirty_android_build_inputs(repo_root=REPO_ROOT):
    """Return True when git repo_root has uncommitted or untracked changes to Android build inputs."""
    if not os.path.exists(os.path.join(repo_root, ".git")):
        return False
    return any(_is_android_build_input(f) for f in _discover_dirty_working_tree_files(repo_root=repo_root))


def _validate_junit_xml_candidate(
    cand_path,
    min_mtime=None,
    commit_ts=None,
    allow_failing=False,
    expected_sha256=None,
    require_sha256=False,
    stamped_sha=None,
    stamped_mtime=None,
    head_sha=None,
    required_methods=None,
):
    """
    Validate a single JUnit XML candidate against mtime, HEAD commit timestamp,
    commit-SHA stamp, optional/required SHA-256 digest, testcase pass/fail counts,
    and required non-deferred benchmark method coverage.
    Returns (status, parsed_or_None, reason_or_None) where status is
    'pass', 'failing_allowed', or 'reject'.
    """
    if not os.path.isfile(cand_path):
        return "reject", None, "missing JUnit XML"
    try:
        xml_mtime = os.path.getmtime(cand_path)
    except OSError:
        return "reject", None, "unreadable JUnit XML mtime"
    if min_mtime is not None and xml_mtime < min_mtime:
        return "reject", None, "predates modified source/test file mtime"
    if commit_ts is not None and xml_mtime < commit_ts:
        return "reject", None, "predates HEAD commit timestamp"
    if head_sha and head_sha != "UNKNOWN" and stamped_sha and stamped_sha != head_sha:
        if stamped_mtime is None or xml_mtime <= float(stamped_mtime):
            return "reject", None, f"recorded for prior commit {str(stamped_sha)[:12]} != HEAD {head_sha[:12]}"
    expected_sha256_norm = expected_sha256.strip().lower() if isinstance(expected_sha256, str) else ""
    if require_sha256 and not _VALID_SHA256_RE.match(expected_sha256_norm):
        return "reject", None, "missing or invalid cached JUnit XML SHA-256"
    if expected_sha256_norm:
        try:
            actual_sha256 = _sha256_file(cand_path)
        except OSError:
            return "reject", None, "unreadable JUnit XML"
        if actual_sha256.lower() != expected_sha256_norm:
            return "reject", None, "cached JUnit XML SHA-256 mismatch"
    parsed = parse_junit_xml_files([cand_path])
    if parsed["total"] <= 0:
        return "reject", parsed, "empty or malformed JUnit XML"
    if parsed["failures"] > 0 or parsed["errors"] > 0:
        if allow_failing:
            return "failing_allowed", parsed, None
        return "reject", parsed, "prior failing/error JUnit XML"
    if required_methods:
        present_methods = set(parsed.get("testcase_names") or ())
        missing_methods = sorted(set(required_methods) - present_methods)
        if missing_methods:
            return (
                "reject",
                parsed,
                f"missing required wall-clock benchmark method(s): {', '.join(missing_methods)}",
            )
    return "pass", parsed, None


def _load_junit_freshness_stamps(repo_root=REPO_ROOT):
    """Load per-suite commit-SHA freshness stamps from gitignored app/build/test-results/."""
    stamp_path = os.path.join(repo_root, JUNIT_FRESHNESS_STAMP_REL_PATH)
    if not os.path.isfile(stamp_path):
        return {}
    try:
        with open(stamp_path, "r", encoding="utf-8", errors="replace") as fh:
            data = json.load(fh)
        suites = data.get("suites") if isinstance(data, dict) else None
        return dict(suites) if isinstance(suites, dict) else {}
    except Exception:
        return {}


def _record_junit_freshness_stamps(test_classes, xml_dir, commit_sha, repo_root=REPO_ROOT):
    """Atomically record commit_sha + xml_mtime for freshly produced JUnit XMLs."""
    if not commit_sha or commit_sha == "UNKNOWN" or not test_classes or not os.path.isdir(xml_dir):
        return
    stamp_path = os.path.join(repo_root, JUNIT_FRESHNESS_STAMP_REL_PATH)
    os.makedirs(os.path.dirname(stamp_path), exist_ok=True)
    suites = _load_junit_freshness_stamps(repo_root=repo_root)
    now_utc = dt.datetime.now(dt.timezone.utc).isoformat()
    updated = False
    resolved_xmls = _resolve_exact_junit_xmls_by_tc(xml_dir, test_classes)
    for tc in test_classes:
        cand = resolved_xmls.get(tc)
        if cand and os.path.isfile(cand):
            try:
                suites[tc] = {
                    "commit_sha": commit_sha,
                    "xml_mtime": os.path.getmtime(cand),
                    "recorded_at_utc": now_utc,
                }
                updated = True
            except OSError:
                pass
    if not updated:
        return
    payload = {"schema_version": "1.0.0", "suites": suites}
    _atomic_write_json(stamp_path, payload)


def _find_reusable_junit_xmls(
    test_classes,
    repo_root=REPO_ROOT,
    changed_files=None,
    allow_failing=False,
    stale_reasons=None,
    ticket_key=None,
    junit_cache_dir=None,
    cache_hits_out=None,
    stage_cache_dir=None,
    deferred_benchmark_methods=None,
):
    """
    Identify fresh, valid JUnit XMLs for test_classes, checking the persistent per-ticket/SHA
    cache (<junit_cache_dir>/<KEY>/<SHORT_SHA>/) first (under _junit_cache_lock, optionally
    staging cache hits atomically under lock into stage_cache_dir) and falling back to local
    app/build/test-results/testDebugUnitTest/. Enforces ATT-10319 commit-SHA, HEAD timestamp,
    dirty-source mtime, and strict SHA-256 freshness invariants.
    Returns (reusable_map {tc: xml_path}, missing_or_stale_list, failing_xmls).
    """
    xml_dir = os.path.join(repo_root, "app", "build", "test-results", "testDebugUnitTest")
    head_sha = get_head_sha(repo_root=repo_root)
    has_git_head = bool(head_sha and head_sha != "UNKNOWN")
    is_git_repo = has_git_head and os.path.exists(os.path.join(repo_root, ".git"))
    effective_changed = (
        _discover_dirty_working_tree_files(repo_root=repo_root)
        if is_git_repo
        else (
            changed_files
            if changed_files is not None
            else (discover_changed_files(repo_root=repo_root, base_ref="HEAD") if has_git_head else None)
        )
    )
    min_mtime = _max_changed_source_mtime(effective_changed, repo_root=repo_root)
    commit_ts = _get_head_commit_timestamp(repo_root=repo_root)
    stamps = _load_junit_freshness_stamps(repo_root=repo_root) if has_git_head else {}

    reusable = {}
    failing_xmls = []
    cache_reject_by_tc = {}
    cache_hit_used = False

    cache_root = _resolve_junit_cache_dir(junit_cache_dir) if (ticket_key and has_git_head) else None
    cache_entry_dir = _junit_cache_entry_dir(cache_root, ticket_key, head_sha) if cache_root else None
    if cache_root and cache_entry_dir and os.path.isdir(cache_root):
        with _junit_cache_lock(cache_root):
            cache_suites = {}
            cache_meta_reason = None
            if os.path.isdir(cache_entry_dir):
                cache_meta = _load_junit_cache_meta(cache_entry_dir)
                if isinstance(cache_meta, dict):
                    meta_sha = cache_meta.get("commit_sha")
                    if meta_sha and meta_sha != head_sha:
                        cache_meta_reason = f"recorded for prior commit {str(meta_sha)[:12]} != HEAD {head_sha[:12]}"
                    elif meta_sha == head_sha and isinstance(cache_meta.get("suites"), dict):
                        cache_suites = cache_meta["suites"]

            for tc in test_classes:
                if cache_meta_reason is not None:
                    cache_reject_by_tc[tc] = cache_meta_reason
                    continue
                if tc not in cache_suites or not isinstance(cache_suites[tc], dict):
                    continue
                suite_meta = cache_suites[tc]
                xml_name = suite_meta["xml_file"] if "xml_file" in suite_meta else f"TEST-{tc}.xml"
                if not _is_safe_cache_xml_filename(xml_name):
                    cache_reject_by_tc[tc] = "invalid cached JUnit XML filename"
                    continue
                cache_cand = os.path.join(cache_entry_dir, xml_name)
                req_methods = _required_wall_clock_methods(
                    tc, deferred_benchmark_methods=deferred_benchmark_methods
                )
                status, parsed, reason = _validate_junit_xml_candidate(
                    cache_cand,
                    min_mtime=min_mtime,
                    commit_ts=commit_ts,
                    allow_failing=allow_failing,
                    expected_sha256=suite_meta.get("xml_sha256"),
                    require_sha256=True,
                    stamped_sha=suite_meta.get("commit_sha"),
                    stamped_mtime=suite_meta.get("xml_mtime"),
                    head_sha=head_sha if has_git_head else None,
                    required_methods=req_methods,
                )
                if status in ("pass", "failing_allowed"):
                    resolved_path = _stage_xml_file(cache_cand, stage_cache_dir) if stage_cache_dir else cache_cand
                    reusable[tc] = resolved_path
                    if status == "failing_allowed":
                        failing_xmls.extend(parsed["failing_tests"])
                    cache_hit_used = True
                    if cache_hits_out is not None:
                        cache_hits_out.append(tc)
                elif reason != "missing JUnit XML":
                    cache_reject_by_tc[tc] = reason

            if cache_hit_used:
                _touch_cache_entry_recency(cache_entry_dir)

    missing_or_stale = []
    local_xml_dirs = [os.path.join(repo_root, rel_d) for rel_d in ANDROID_JUNIT_RESULTS_REL_DIRS]
    unresolved_local = [tc for tc in test_classes if tc not in reusable]
    resolved_local_by_dir = (
        {cand_dir: _resolve_exact_junit_xmls_by_tc(cand_dir, unresolved_local) for cand_dir in local_xml_dirs}
        if unresolved_local
        else {}
    )
    for tc in test_classes:
        if tc in reusable:
            continue
        cache_reject_reason = cache_reject_by_tc.get(tc)
        stamp = stamps.get(tc) if (has_git_head and isinstance(stamps.get(tc), dict)) else {}
        req_methods = _required_wall_clock_methods(
            tc, deferred_benchmark_methods=deferred_benchmark_methods
        )
        matched_cand = None
        matched_status = None
        matched_parsed = None
        last_reason = "missing JUnit XML"
        for cand_dir in local_xml_dirs:
            cand = resolved_local_by_dir.get(cand_dir, {}).get(tc) or os.path.join(cand_dir, f"TEST-{tc}.xml")
            status, parsed, reason = _validate_junit_xml_candidate(
                cand,
                min_mtime=min_mtime,
                commit_ts=commit_ts,
                allow_failing=allow_failing,
                stamped_sha=stamp.get("commit_sha"),
                stamped_mtime=stamp.get("xml_mtime"),
                head_sha=head_sha if has_git_head else None,
                required_methods=req_methods,
            )
            if status in ("pass", "failing_allowed"):
                matched_cand, matched_status, matched_parsed = cand, status, parsed
                break
            if last_reason == "missing JUnit XML" or reason != "missing JUnit XML":
                last_reason = reason

        if matched_status == "pass":
            reusable[tc] = matched_cand
            continue
        if matched_status == "failing_allowed":
            reusable[tc] = matched_cand
            failing_xmls.extend(matched_parsed["failing_tests"])
            continue

        missing_or_stale.append(tc)
        if stale_reasons is not None:
            if last_reason == "missing JUnit XML" and cache_reject_reason:
                stale_reasons[tc] = cache_reject_reason
            else:
                stale_reasons[tc] = last_reason

    return reusable, missing_or_stale, failing_xmls


def _get_head_commit_timestamp(repo_root=REPO_ROOT):
    """Return HEAD commit unix timestamp (float) if inside a valid git repo, else None."""
    try:
        out = subprocess.check_output(
            ["git", "-C", repo_root, "log", "-1", "--format=%ct", "HEAD"],
            text=True,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).strip()
        return float(out) if out else None
    except Exception:
        return None


def _resolve_batch_test_class(raw_cls, batch_classes=None):
    """Resolve simple or inner Gradle class names against batch FQCNs when unambiguous."""
    cls = str(raw_cls or "").strip()
    if not cls or "." in cls or not batch_classes:
        return cls
    base_cls, sep, suffix = cls.partition("$")
    matches = [
        tc for tc in batch_classes
        if tc.rsplit(".", 1)[-1] == base_cls
    ]
    if len(matches) == 1:
        return f"{matches[0]}{sep}{suffix}" if sep else matches[0]
    return cls


def _extract_gradle_console_failing_tests(output_text, batch_classes=None):
    """
    Parse failing JUnit test class/method identifiers from Gradle stdout/stderr
    before falling back to generic batch exit text (ATT-10515 / G50-05).
    """
    if not output_text:
        return []
    found = []
    seen = set()

    def _add(cls_name, method_name=None):
        resolved = _resolve_batch_test_class(cls_name, batch_classes=batch_classes)
        if not resolved:
            return
        m_clean = str(method_name or "").strip()
        tid = f"{resolved}.{m_clean}" if m_clean else resolved
        if tid not in seen:
            seen.add(tid)
            found.append(tid)

    gradle_failed_re = re.compile(
        r"^\s*([A-Za-z_][A-Za-z0-9_.$]*)\s+>\s+(.+?)\s+FAILED\s*$"
    )
    junit4_line_re = re.compile(
        r"^\s*\d+\)\s+([A-Za-z_][A-Za-z0-9_$.\[\]() -]+?)\(([A-Za-z_][A-Za-z0-9_.$]+)\)\s*$"
    )
    test_hash_re = re.compile(
        r"^\s*(?:Test\s+)?([A-Za-z_][A-Za-z0-9_.]*\.[A-Za-z_][A-Za-z0-9_$]*)(?:#|\.)([A-Za-z_][A-Za-z0-9_]*)\s+failed\b"
    )

    for line in str(output_text).splitlines():
        m = gradle_failed_re.match(line)
        if m:
            _add(m.group(1), m.group(2))
            continue
        m = junit4_line_re.match(line)
        if m:
            _add(m.group(2), m.group(1))
            continue
        m = test_hash_re.match(line)
        if m:
            _add(m.group(1), m.group(2))
    return found


def _snapshot_junit_xml_mtimes(xml_dir):
    """Snapshot mtime_ns (or mtime) of existing TEST-*.xml files before a Gradle batch run."""
    mtimes = {}
    if not os.path.isdir(xml_dir):
        return mtimes
    for fname in os.listdir(xml_dir):
        if fname.startswith("TEST-") and fname.endswith(".xml"):
            full = os.path.join(xml_dir, fname)
            if os.path.isfile(full):
                try:
                    mtimes[fname] = os.stat(full).st_mtime_ns
                except OSError:
                    pass
    return mtimes


def _collect_batch_junit_xmls(xml_dir, batch, batch_stage_dir, staged_xml_by_tc, pre_xml_mtimes=None):
    """
    Collect and stage JUnit XMLs for a Gradle batch, including exact TEST-<tc>.xml,
    nested TEST-<tc>$*.xml, and any newly written/updated failing TEST-*.xml files.
    """
    if not os.path.isdir(xml_dir):
        return []
    batch_xmls = []
    staged_names = set()
    batch_set = set(batch)
    inner_prefixes = tuple(f"TEST-{tc}$" for tc in batch)

    def _stage_and_record(src_path, tc_owner=None):
        fname = os.path.basename(src_path)
        if fname in staged_names:
            return
        staged = _stage_xml_file(src_path, batch_stage_dir)
        staged_names.add(fname)
        batch_xmls.append(staged)
        if tc_owner is not None:
            existing = staged_xml_by_tc.get(tc_owner)
            if existing is None:
                staged_xml_by_tc[tc_owner] = [staged]
            elif isinstance(existing, list):
                if staged not in existing:
                    existing.append(staged)
            else:
                staged_xml_by_tc[tc_owner] = [existing, staged] if staged != existing else [existing]

    for tc in batch:
        cand = os.path.join(xml_dir, f"TEST-{tc}.xml")
        if os.path.isfile(cand):
            _stage_and_record(cand, tc_owner=tc)

    for fname in sorted(os.listdir(xml_dir)):
        if not (fname.startswith("TEST-") and fname.endswith(".xml")):
            continue
        if fname in staged_names:
            continue
        full = os.path.join(xml_dir, fname)
        if not os.path.isfile(full):
            continue
        if fname.startswith(inner_prefixes):
            stem = fname[len("TEST-") : -len(".xml")]
            tc_owner = _match_junit_suite_owner(stem, batch_set)
            _stage_and_record(full, tc_owner=tc_owner)
            continue
        suite_name = _read_junit_testsuite_name(full)
        tc_owner = _match_junit_suite_owner(suite_name, batch_set)
        if tc_owner is not None:
            _stage_and_record(full, tc_owner=tc_owner)
            continue
        if pre_xml_mtimes is not None:
            try:
                cur_mtime = os.stat(full).st_mtime_ns
            except OSError:
                continue
            prev_mtime = pre_xml_mtimes.get(fname)
            if prev_mtime is None or cur_mtime > prev_mtime:
                parsed = parse_junit_xml_files([full])
                if parsed["failures"] > 0 or parsed["errors"] > 0:
                    _stage_and_record(full)
    return batch_xmls


def _inspect_prior_failing_xmls(test_classes, repo_root=REPO_ROOT, changed_files=None):
    """
    Detect prior-run failing JUnit XMLs in testDebugUnitTest/ or testPlayDebugUnitTest/
    before batch clearing overwrites them, bounded by source/commit mtime to avoid stale
    false positives from older commits.
    """
    if not test_classes:
        return []
    xml_dirs = [
        d for d in (os.path.join(repo_root, rel_d) for rel_d in ANDROID_JUNIT_RESULTS_REL_DIRS)
        if os.path.isdir(d)
    ]
    if not xml_dirs:
        return []
    min_mtime = _max_changed_source_mtime(changed_files, repo_root=repo_root)
    commit_ts = _get_head_commit_timestamp(repo_root=repo_root)
    cutoffs = [t for t in (min_mtime, commit_ts) if t is not None]
    cutoff_mtime = max(cutoffs) if cutoffs else None

    cand_paths = []
    for xml_dir in xml_dirs:
        for full, _ in _find_matching_junit_xmls(xml_dir, test_classes):
            cand_paths.append(full)

    found = []
    for cand in cand_paths:
        try:
            xml_mtime = os.path.getmtime(cand)
        except OSError:
            continue
        if cutoff_mtime is not None and xml_mtime < cutoff_mtime:
            continue
        parsed = parse_junit_xml_files([cand])
        if parsed["failures"] > 0 or parsed["errors"] > 0:
            fail_ts = dt.datetime.fromtimestamp(xml_mtime, tz=dt.timezone.utc).isoformat()
            for test_id in parsed["failing_tests"]:
                found.append({
                    "test_id": test_id,
                    "domain": "android",
                    "failed_at_utc": fail_ts,
                    "detection_mode": "overridden_failing_xml",
                })
    return found


def _iso_week_from_utc(iso_ts):
    try:
        parsed = dt.datetime.fromisoformat(str(iso_ts).replace("Z", "+00:00"))
        iso = parsed.date().isocalendar()
        return f"{iso.year}-KW{iso.week:02d}"
    except Exception:
        iso = dt.date.today().isocalendar()
        return f"{iso.year}-KW{iso.week:02d}"


_NON_TEST_DIAGNOSTIC_PREFIXES = (
    "BLOCKED:",
    "Selected ",
    "Gradle ",
    "Missing diff-added",
    "Diff-added/modified",
    "junit_summary.json",
    "Explicit --android-test-results-dir",
    "connectedDebugAndroidTest ",
    "Execution failed for task",
    "FAILURE:",
    "> Task ",
)

_NON_TEST_DIAGNOSTIC_SUBSTRINGS = (
    "exited non-zero",
    "(XML parse error:",
    "(exit rc=",
    "(runner failed without structured JSON",
    "Missing diff-added/modified runnable test class",
    "in junit_summary.json:",
    "check compilation/test logs",
)

_ANDROID_CLASS_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_.$]*$")
_PYTHON_MODULE_FILE_RE = re.compile(r"^[A-Za-z0-9_./\\-]+\.py$")
_PYTHON_DOTTED_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)+$")
_PYTHON_METHOD_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_.]*(?:\s*\([^)]*\)|\[[^\]]+\])*$")


def _split_test_id(test_id, domain="android"):
    raw = str(test_id or "").strip()
    if not raw or raw.startswith(_NON_TEST_DIAGNOSTIC_PREFIXES) or any(
        sub in raw for sub in _NON_TEST_DIAGNOSTIC_SUBSTRINGS
    ):
        return None, None
    if "::" in raw:
        cls, method = raw.split("::", 1)
        return cls.strip() or None, method.strip() or None
    if domain == "android":
        if "#" in raw:
            cls, method = raw.split("#", 1)
            return cls.strip() or None, method.strip() or None
        head = re.sub(r"(?:\([^)]*\)|\[[^\]]*\])+$", "", raw)
        if "." in head:
            cls, _ = head.rsplit(".", 1)
            if "." in cls and not cls.rsplit(".", 1)[-1][:1].isupper():
                return raw, None
            method = raw[len(cls) + 1 :]
            return cls.strip() or None, method.strip() or None
    elif domain == "python" and _PYTHON_DOTTED_RE.match(raw) and not raw.endswith(".py"):
        cls, method = raw.rsplit(".", 1)
        return cls, method
    return raw, None


def is_authentic_flake_test_id(test_id, domain="android"):
    """
    Return True iff test_id identifies a concrete JUnit or Python unittest test case
    (with class/module and method) rather than a Gradle/gate/build wrapper diagnostic.
    """
    raw = str(test_id or "").strip()
    if not raw:
        return False
    if raw.startswith(_NON_TEST_DIAGNOSTIC_PREFIXES) or any(
        sub in raw for sub in _NON_TEST_DIAGNOSTIC_SUBSTRINGS
    ):
        return False
    test_class, test_method = _split_test_id(raw, domain=domain)
    if not test_class or not test_method:
        return False
    if domain == "python":
        if test_method == "module_load":
            return False
        valid_cls = bool(
            _PYTHON_MODULE_FILE_RE.match(test_class)
            or _PYTHON_DOTTED_RE.match(test_class)
            or test_class.isidentifier()
        )
        valid_method = bool(_PYTHON_METHOD_RE.match(test_method))
        return valid_cls and valid_method
    if not _ANDROID_CLASS_RE.match(test_class):
        return False
    if any(tok in test_method for tok in ("rc=", "/", "\\")):
        return False
    return True


def _load_prior_same_commit_failures(ticket_key, commit_sha, repo_root=REPO_ROOT):
    """
    Read gitignored app/build/auto_gate_runs.jsonl for unconsumed FAIL runs on the same
    (ticket_key, commit_sha) since the latest PASS on that same (ticket_key, commit_sha).
    """
    if not ticket_key or not commit_sha or commit_sha == "UNKNOWN":
        return []
    hist_path = os.path.join(repo_root, GATE_RUN_HISTORY_REL_PATH)
    if not os.path.isfile(hist_path):
        return []
    pending = []
    with open(hist_path, "r", encoding="utf-8", errors="replace") as fh:
        for line in fh:
            s = line.strip()
            if not s:
                continue
            try:
                rec = json.loads(s)
            except json.JSONDecodeError:
                continue
            if rec.get("ticket_key") != ticket_key or rec.get("commit_sha") != commit_sha:
                continue
            if rec.get("verdict") == "PASS":
                pending = []
            elif rec.get("verdict") == "FAIL":
                pending.append(rec)
    return pending


def _record_gate_run_history(result, repo_root=REPO_ROOT):
    """Append compact gate run outcome to gitignored app/build/auto_gate_runs.jsonl."""
    commit_sha = result.get("commit_sha")
    if not commit_sha or commit_sha == "UNKNOWN":
        return
    hist_path = os.path.join(repo_root, GATE_RUN_HISTORY_REL_PATH)
    os.makedirs(os.path.dirname(hist_path), exist_ok=True)
    and_summary = result.get("android_test_summary") or {}
    py_summary = result.get("python_test_summary") or {}
    entry = {
        "ticket_key": result.get("ticket_key"),
        "commit_sha": commit_sha,
        "run_started_utc": result.get("run_started_utc"),
        "verdict": result.get("verdict"),
        "failing_tests": list(result.get("failing_tests") or []),
        "android_failing_tests": list(and_summary.get("failing_tests") or []),
        "python_failing_tests": list(py_summary.get("failing_tests") or []),
    }
    with open(hist_path, "a", encoding="utf-8") as fh:
        fh.write(json.dumps(entry, sort_keys=True) + "\n")


def append_flake_register_entries(entries, repo_root=REPO_ROOT):
    """
    Idempotently append flake entries to docs/engineering/metrics/flake_register.jsonl,
    deduplicating by (ticket_key, commit_sha, test_id, failed_at_utc).
    Returns newly appended entries.
    """
    if not entries:
        return []
    filtered_entries = [
        item for item in entries
        if is_authentic_flake_test_id(item.get("test_id"), domain=item.get("domain", "android"))
    ]
    if not filtered_entries:
        return []
    reg_path = os.path.join(repo_root, FLAKE_REGISTER_REL_PATH)
    os.makedirs(os.path.dirname(reg_path), exist_ok=True)
    seen = set()
    if os.path.isfile(reg_path):
        with open(reg_path, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                s = line.strip()
                if not s:
                    continue
                try:
                    rec = json.loads(s)
                    seen.add((
                        rec.get("ticket_key"),
                        rec.get("commit_sha"),
                        rec.get("test_id"),
                        rec.get("failed_at_utc"),
                    ))
                except json.JSONDecodeError:
                    continue
    appended = []
    with open(reg_path, "a", encoding="utf-8") as fh:
        for item in filtered_entries:
            key = (
                item.get("ticket_key"),
                item.get("commit_sha"),
                item.get("test_id"),
                item.get("failed_at_utc"),
            )
            if key in seen:
                continue
            seen.add(key)
            fh.write(json.dumps(item, sort_keys=True) + "\n")
            appended.append(item)
    return appended


def record_same_commit_flakes_if_passed(result, prior_failing_xml_tests=None, repo_root=REPO_ROOT):
    """
    Detect same-commit FAIL->PASS transitions (from prior FAIL runs on the same
    (ticket_key, commit_sha) or prior failing XMLs overridden on rerun), append them
    to flake_register.jsonl without failing PASS, and record the run outcome.
    """
    if not result.get("run_tests") or result.get("skip_tests_blocked"):
        return []
    if result.get("verdict") != "PASS":
        _record_gate_run_history(result, repo_root=repo_root)
        return []

    ticket_key = result.get("ticket_key")
    commit_sha = result.get("commit_sha") or "UNKNOWN"
    passed_at = result.get("run_started_utc") or dt.datetime.now(dt.timezone.utc).isoformat()
    iso_week = _iso_week_from_utc(passed_at)

    candidates = []
    prior_run_tests = set()
    for fail_rec in _load_prior_same_commit_failures(ticket_key, commit_sha, repo_root=repo_root):
        fail_ts = fail_rec.get("run_started_utc") or passed_at
        and_fails = list(fail_rec.get("android_failing_tests") or [])
        py_fails = list(fail_rec.get("python_failing_tests") or [])
        if not and_fails and not py_fails:
            for tid in (fail_rec.get("failing_tests") or []):
                dom = "python" if ("::" in tid or tid.startswith("test_") or tid.endswith(".py")) else "android"
                (py_fails if dom == "python" else and_fails).append(tid)
        for tid in and_fails:
            candidates.append(("android", tid, fail_ts, "prior_gate_run"))
            prior_run_tests.add(("android", tid))
        for tid in py_fails:
            candidates.append(("python", tid, fail_ts, "prior_gate_run"))
            prior_run_tests.add(("python", tid))

    for xml_item in (prior_failing_xml_tests or []):
        tid = xml_item.get("test_id")
        dom = xml_item.get("domain", "android")
        if tid and (dom, tid) not in prior_run_tests:
            candidates.append((
                dom,
                tid,
                xml_item.get("failed_at_utc") or passed_at,
                xml_item.get("detection_mode", "overridden_failing_xml"),
            ))

    entries = []
    dedup_batch = set()
    for domain, test_id, fail_ts, mode in candidates:
        if not is_authentic_flake_test_id(test_id, domain=domain):
            continue
        batch_key = (domain, test_id, fail_ts)
        if batch_key in dedup_batch:
            continue
        dedup_batch.add(batch_key)
        test_class, test_method = _split_test_id(test_id, domain=domain)
        if not test_class or not test_method:
            continue
        transition = "XML_FAIL_OVERRIDDEN->PASS" if mode == "overridden_failing_xml" else "SAME_COMMIT_FAIL->PASS"
        entries.append({
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "commit_sha": commit_sha,
            "domain": domain,
            "test_id": test_id,
            "test_class": test_class,
            "test_method": test_method,
            "tst_id": None,
            "transition": transition,
            "detection_mode": mode,
            "failed_at_utc": fail_ts,
            "passed_at_utc": passed_at,
            "iso_week": iso_week,
            "root_cause_status": "open",
            "notes": f"Detected automatically by auto_gate.py ({mode}) on {ticket_key} @ {commit_sha[:12]}.",
        })

    appended = append_flake_register_entries(entries, repo_root=repo_root)
    _record_gate_run_history(result, repo_root=repo_root)
    return appended


def collect_reused_junit_xmls(
    test_classes,
    repo_root=REPO_ROOT,
    changed_files=None,
    ticket_key=None,
    junit_cache_dir=None,
    deferred_benchmark_methods=None,
):
    """
    Collect and verify existing fresh JUnit XMLs for --skip-tests --reuse-junit-xmls,
    checking the persistent per-ticket/SHA cache first and local test-results fallback.
    Fails cleanly if any selected test lacks a fresh XML (matching HEAD commit SHA/timestamp
    and modified source mtime) or if any collected XML reports failures.
    """
    if not test_classes:
        return {
            "passed": True,
            "ran": 0,
            "failing_tests": [],
            "xml_files": [],
            "batches_executed": 0,
            "batches_total": 0,
            "reused_xml_count": 0,
            "cache_reused_xml_count": 0,
            "stale_reasons": {},
            "details": "Skipped (--skip-tests); no Android tests selected.",
        }
    stale_reasons = {}
    cache_hits = []
    cache_stage_dir = os.path.join(repo_root, "app", "build", "test-results", "auto_gate_reused_cache")
    if os.path.isdir(cache_stage_dir):
        shutil.rmtree(cache_stage_dir)
    reusable, missing_or_stale, _ = _find_reusable_junit_xmls(
        test_classes,
        repo_root=repo_root,
        changed_files=changed_files,
        allow_failing=True,
        stale_reasons=stale_reasons,
        ticket_key=ticket_key,
        junit_cache_dir=junit_cache_dir,
        cache_hits_out=cache_hits,
        stage_cache_dir=cache_stage_dir,
        deferred_benchmark_methods=deferred_benchmark_methods,
    )
    xml_files = [reusable[tc] for tc in test_classes if tc in reusable]
    parsed = parse_junit_xml_files(xml_files)
    failing = list(parsed["failing_tests"])
    if missing_or_stale:
        sample = [
            f"{tc} ({stale_reasons[tc]})" if tc in stale_reasons else tc
            for tc in missing_or_stale[:5]
        ]
        failing.append(
            f"Missing or stale JUnit XML for {len(missing_or_stale)} suite(s): {', '.join(sample)}"
            + (" ..." if len(missing_or_stale) > 5 else "")
        )
    passed = (not missing_or_stale) and parsed["failures"] == 0 and parsed["errors"] == 0
    cache_note = f", {len(cache_hits)} from ticket/SHA cache" if cache_hits else ""
    return {
        "passed": passed,
        "ran": parsed["total"],
        "failing_tests": failing,
        "xml_files": xml_files,
        "batches_executed": 0,
        "batches_total": 0,
        "reused_xml_count": len(xml_files),
        "cache_reused_xml_count": len(cache_hits),
        "stale_reasons": stale_reasons,
        "details": (
            f"Reused {parsed['total']} Android unit test results ({len(xml_files)} fresh JUnit XML{cache_note})."
            if passed
            else f"JUnit XML reuse failed: {'; '.join(failing)}"
        ),
    }


def _extract_android_test_methods(test_fqcn, repo_root=REPO_ROOT):
    """
    Parse @Test method names from the Kotlin/Java test file for test_fqcn.
    Handles @Test(...), intermediate annotations (e.g. @Tst(...)), and backticked Kotlin names.
    """
    target_path = _find_android_test_source(test_fqcn, repo_root)
    if not target_path:
        return []
    try:
        with open(target_path, "r", encoding="utf-8", errors="replace") as fh:
            cleaned = _strip_jvm_comments(fh.read())
    except OSError:
        return []

    methods = []
    saw_test_ann = False
    for raw_line in cleaned.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if re.search(r"(?:^|\s)@(?:org\.junit\.)?Test\b", line):
            saw_test_ann = True
        if not saw_test_ann:
            continue
        m_kt = re.search(r"\bfun\s+(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)\s*\(", line)
        if m_kt:
            methods.append(m_kt.group(1).strip("`"))
            saw_test_ann = False
            continue
        m_java = re.search(r"\bvoid\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(", line)
        if m_java:
            methods.append(m_java.group(1))
            saw_test_ann = False
            continue
        if line.startswith("@"):
            continue
        if re.match(r"^(?:class|object|interface|enum|sealed|data)\b", line):
            saw_test_ann = False
    return methods


def resolve_gradle_test_filters(test_classes, deferred_benchmark_methods=None, repo_root=REPO_ROOT):
    """
    Expand any suite in deferred_benchmark_methods into explicit <Suite>.<Method> Gradle --tests
    filters omitting deferred wall-clock benchmark methods while preserving all functional tests.
    Falls back to the full suite FQCN if source parsing yields zero remaining methods.
    """
    deferred_map = deferred_benchmark_methods or {}
    filters = []
    for tc in test_classes:
        excluded = set(deferred_map.get(tc) or ())
        if not excluded:
            filters.append(tc)
            continue
        all_methods = _extract_android_test_methods(tc, repo_root=repo_root)
        kept_methods = [m for m in all_methods if m not in excluded]
        if kept_methods:
            for m in kept_methods:
                filters.append(f"{tc}.{m}")
        else:
            filters.append(tc)
    return filters


def _run_unit_test_compile_parity(repo_root, cmd_timeout=None):
    """Run :app:compilePlayDebugUnitTestKotlin fallback when deferred suites leave 0 Play test batches (ATT-11087)."""
    timeout_s = resolve_android_batch_timeout([], cmd_timeout=cmd_timeout)
    try:
        rc, _, _ = _run_cmd(["./gradlew", ":app:compilePlayDebugUnitTestKotlin"], cwd=repo_root, timeout=timeout_s)
    except subprocess.TimeoutExpired:
        return False, f"Gradle :app:compilePlayDebugUnitTestKotlin timed out after {timeout_s}s (rc=124)", timeout_s
    return (True, None, timeout_s) if rc == 0 else (False, f"Gradle :app:compilePlayDebugUnitTestKotlin failed (rc={rc})", timeout_s)


def run_android_tests(
    test_classes, repo_root=REPO_ROOT, batch_size=DEFAULT_BATCH_SIZE, reuse_junit_xmls=False,
    changed_files=None, ticket_key=None, junit_cache_dir=None, junit_cache_max_entries=None,
    deferred_benchmark_methods=None, cmd_timeout=None, require_unit_test_compile_parity=False,
):
    """Run selected Gradle unit tests in bounded sequential batches via ./gradlew --rerun --tests."""
    if batch_size is None:
        batch_size = DEFAULT_BATCH_SIZE
    if batch_size < 1:
        raise ValueError(f"batch_size must be >= 1, got {batch_size}")
    if cmd_timeout is not None and int(cmd_timeout) < 1:
        raise ValueError(f"cmd_timeout must be >= 1, got {cmd_timeout}")

    if not test_classes:
        empty_res = {
            "passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "batches_executed": 0,
            "batches_total": 0, "batch_size": batch_size, "batch_timeouts_sec": [],
            "reused_xml_count": 0, "cache_reused_xml_count": 0, "unit_test_compile_parity_ran": False,
            "details": "No Android tests selected.",
        }
        if require_unit_test_compile_parity:
            ok_c, fail_c, timeout_c = _run_unit_test_compile_parity(repo_root, cmd_timeout=cmd_timeout)
            empty_res.update({
                "passed": ok_c, "failing_tests": [] if ok_c else [fail_c], "batch_timeouts_sec": [timeout_c],
                "unit_test_compile_parity_ran": True,
                "details": "No Android tests selected; :app:compilePlayDebugUnitTestKotlin compile parity passed." if ok_c else f"Android unit-test compile parity failed: {fail_c}",
            })
        return empty_res

    xml_dir = os.path.join(repo_root, "app", "build", "test-results", "testDebugUnitTest")
    stage_root = os.path.join(repo_root, "app", "build", "test-results", "auto_gate_batches")
    prior_failing_xml_tests = _inspect_prior_failing_xmls(
        test_classes, repo_root=repo_root, changed_files=changed_files
    )

    if os.path.isdir(stage_root):
        shutil.rmtree(stage_root)

    reused_stage_dir = os.path.join(stage_root, "reused")
    reused_sources = {}
    pending_tests = list(test_classes)
    stale_reasons = {}
    cache_hits = []
    if reuse_junit_xmls:
        reused_sources, pending_tests, _ = _find_reusable_junit_xmls(
            test_classes,
            repo_root=repo_root,
            changed_files=changed_files,
            allow_failing=False,
            stale_reasons=stale_reasons,
            ticket_key=ticket_key,
            junit_cache_dir=junit_cache_dir,
            cache_hits_out=cache_hits,
            stage_cache_dir=reused_stage_dir,
            deferred_benchmark_methods=deferred_benchmark_methods,
        )
        rejected_stale = {
            tc: reason
            for tc, reason in stale_reasons.items()
            if reason != "missing JUnit XML"
        }
        if rejected_stale:
            sample = ", ".join(f"{tc} ({reason})" for tc, reason in list(rejected_stale.items())[:3])
            more = f" (+{len(rejected_stale) - 3} more)" if len(rejected_stale) > 3 else ""
            print(
                f"REUSE_JUNIT_STALE: Rejected {len(rejected_stale)} stale cached JUnit XML(s); "
                f"re-running via Gradle: {sample}{more}",
                file=sys.stderr,
            )

    staged_xml_by_tc = {}
    cache_hit_set = set(cache_hits)
    for tc, src in reused_sources.items():
        src_items = src if isinstance(src, (list, tuple)) else [src]
        for s_item in src_items:
            staged_item = s_item if tc in cache_hit_set else _stage_xml_file(s_item, reused_stage_dir)
            staged_xml_by_tc.setdefault(tc, []).append(staged_item)

    head_sha = get_head_sha(repo_root=repo_root)
    dirty_android_before = _has_dirty_android_build_inputs(repo_root=repo_root)
    play_pending = [tc for tc in pending_tests if not _is_opensource_only_test(tc, repo_root)]
    opensource_pending = [tc for tc in pending_tests if _is_opensource_only_test(tc, repo_root)]
    play_xml_dir = os.path.join(repo_root, "app", "build", "test-results", "testDebugUnitTest")
    opensource_xml_dir = os.path.join(repo_root, "app", "build", "test-results", "testOpensourceDebugUnitTest")
    task_batches = []
    for batch in partition_test_batches(play_pending, batch_size=batch_size):
        task_batches.append((":app:testDebugUnitTest", play_xml_dir, batch))
    for batch in partition_test_batches(opensource_pending, batch_size=batch_size):
        task_batches.append((":app:testOpensourceDebugUnitTest", opensource_xml_dir, batch))
    batches_executed = 0
    play_batches_executed = 0
    batch_timeouts_sec = []
    failed_batch_idx = None
    batch_failure_msgs = []

    for batch_idx, (gradle_task, active_xml_dir, batch) in enumerate(task_batches, start=1):
        _clear_batch_junit_xmls(active_xml_dir, batch)
        pre_xml_mtimes = _snapshot_junit_xml_mtimes(active_xml_dir)
        cmd = ["./gradlew", gradle_task, "--rerun"]
        for test_filter in resolve_gradle_test_filters(
            batch, deferred_benchmark_methods=deferred_benchmark_methods, repo_root=repo_root
        ):
            cmd.extend(["--tests", test_filter])
        batch_timeout = resolve_android_batch_timeout(batch, cmd_timeout=cmd_timeout)
        batch_timeouts_sec.append(batch_timeout)
        timed_out_msg = None
        try:
            rc, out, err = _run_cmd(cmd, cwd=repo_root, timeout=batch_timeout)
        except subprocess.TimeoutExpired:
            timed_out_msg = (
                f"Gradle {gradle_task} batch {batch_idx}/{len(task_batches)} "
                f"timed out after {batch_timeout}s (rc=124)"
            )
            rc, out, err = 124, "", timed_out_msg
        batches_executed += 1
        if gradle_task == ":app:testDebugUnitTest":
            play_batches_executed += 1

        batch_stage_dir = os.path.join(stage_root, f"batch_{batch_idx}")
        batch_xmls = _collect_batch_junit_xmls(
            xml_dir=active_xml_dir,
            batch=batch,
            batch_stage_dir=batch_stage_dir,
            staged_xml_by_tc=staged_xml_by_tc,
            pre_xml_mtimes=pre_xml_mtimes,
        )
        if os.path.isdir(active_xml_dir):
            _record_junit_freshness_stamps(batch, active_xml_dir, head_sha, repo_root=repo_root)

        batch_parsed = parse_junit_xml_files(batch_xmls)
        batch_failing = list(batch_parsed["failing_tests"])
        if rc != 0 or batch_parsed["failures"] > 0 or batch_parsed["errors"] > 0:
            if rc != 0 and not batch_failing:
                if timed_out_msg:
                    batch_failing.append(timed_out_msg)
                else:
                    console_failing = _extract_gradle_console_failing_tests(
                        f"{out or ''}\n{err or ''}",
                        batch_classes=batch,
                    )
                    if console_failing:
                        batch_failing.extend(console_failing)
                    else:
                        batch_failing.append(
                            f"Gradle {gradle_task} batch {batch_idx}/{len(task_batches)} exited non-zero (rc={rc}; check compilation/test logs)"
                        )
            batch_failure_msgs.extend(batch_failing)
            failed_batch_idx = batch_idx
            break

        if (
            batch_xmls
            and batch_parsed["total"] > 0
            and not dirty_android_before
            and not _has_dirty_android_build_inputs(repo_root=repo_root)
        ):
            _persist_batch_junit_xmls(
                batch,
                xml_dir=active_xml_dir,
                ticket_key=ticket_key,
                commit_sha=head_sha,
                junit_cache_dir=junit_cache_dir,
                junit_cache_max_entries=junit_cache_max_entries,
                deferred_benchmark_methods=deferred_benchmark_methods,
            )

    play_reused_count = sum(1 for tc in reused_sources if not _is_opensource_only_test(tc, repo_root))
    compile_parity_ran, compile_parity_failed = False, False
    if require_unit_test_compile_parity and failed_batch_idx is None and play_batches_executed == 0 and play_reused_count == 0:
        compile_parity_ran = True
        ok_c, fail_c, timeout_c = _run_unit_test_compile_parity(repo_root, cmd_timeout=cmd_timeout)
        batch_timeouts_sec.append(timeout_c)
        if not ok_c:
            compile_parity_failed = True
            batch_failure_msgs.append(fail_c)

    batches = [b for _, _, b in task_batches]

    xml_files = []
    seen_xml_files = set()
    for tc in test_classes:
        staged_entries = staged_xml_by_tc.get(tc)
        if not staged_entries:
            continue
        entry_list = staged_entries if isinstance(staged_entries, (list, tuple)) else [staged_entries]
        for xp in entry_list:
            if xp not in seen_xml_files:
                seen_xml_files.add(xp)
                xml_files.append(xp)
    parsed = parse_junit_xml_files(xml_files)
    failing = list(parsed["failing_tests"])
    for msg in batch_failure_msgs:
        if msg not in failing:
            failing.append(msg)

    passed = (failed_batch_idx is None) and (not compile_parity_failed) and parsed["failures"] == 0 and parsed["errors"] == 0
    reused_count = len(reused_sources)
    cache_reused_count = len(cache_hits)
    stale_rejected_count = sum(1 for r in stale_reasons.values() if r != "missing JUnit XML")
    if passed:
        notes = []
        if reused_count:
            cache_note = f" ({cache_reused_count} from ticket/SHA cache)" if cache_reused_count else ""
            notes.append(f"{reused_count} reused{cache_note}")
        if stale_rejected_count:
            notes.append(f"{stale_rejected_count} stale re-run")
        if compile_parity_ran:
            notes.append(":app:compilePlayDebugUnitTestKotlin verified")
        extra = f", {', '.join(notes)}" if notes else ""
        details = (
            f"{parsed['total']} Android unit tests passed "
            f"({len(xml_files)} JUnit XML, {batches_executed} batch(es){extra})."
        )
    else:
        batch_note = f" in batch {failed_batch_idx}/{len(batches)}" if failed_batch_idx is not None else ""
        details = f"Failed Android test(s){batch_note}: {', '.join(failing)}"

    return {
        "passed": passed,
        "ran": parsed["total"],
        "failing_tests": failing,
        "xml_files": xml_files,
        "batches_executed": batches_executed,
        "batches_total": len(batches),
        "batch_size": batch_size,
        "batch_timeouts_sec": batch_timeouts_sec,
        "reused_xml_count": reused_count,
        "cache_reused_xml_count": cache_reused_count,
        "stale_xml_rejected_count": stale_rejected_count,
        "stale_reasons": stale_reasons,
        "prior_failing_xml_tests": prior_failing_xml_tests,
        "unit_test_compile_parity_ran": compile_parity_ran,
        "details": details,
    }


def _strip_leading_rel_prefix(path_str):
    s = str(path_str or "").replace("\\", "/")
    while s.startswith(("/", "./")):
        if s.startswith("./"):
            s = s[2:]
        else:
            s = s[1:]
    return s


def _is_control_plane_jira_constant(name):
    return bool(name) and (
        name in CONTROL_PLANE_JIRA_VERDICT_CONSTANTS
        or name.startswith(CONTROL_PLANE_JIRA_VERDICT_CONST_PREFIXES)
    )


def _normalize_repo_rel_path(path, repo_root=REPO_ROOT):
    """Normalize an absolute, worktree, or relative path to forward-slash repo-relative form."""
    raw = str(path or "").strip().replace("\\", "/")
    if not raw:
        return ""
    for base in {os.path.abspath(repo_root), os.path.realpath(repo_root)}:
        norm_base = base.replace("\\", "/").rstrip("/") + "/"
        if raw.startswith(norm_base):
            return _strip_leading_rel_prefix(raw[len(norm_base):])
    if "/app/src/" in raw:
        return "app/src/" + _strip_leading_rel_prefix(raw.rsplit("/app/src/", 1)[1])
    return _strip_leading_rel_prefix(raw)


def _jira_util_ast_verdict_spans(jira_util_path):
    """
    Return [(start_lineno, end_lineno, symbol_name), ...] for verdict enforcement
    functions, module-level Stage 6/verdict constants (including multi-line assignments),
    and gate-verdict/final-review-verdict CLI dispatch branches in tools/jira_util.py.
    """
    if not jira_util_path or not os.path.isfile(jira_util_path):
        return []
    try:
        with open(jira_util_path, "r", encoding="utf-8", errors="replace") as fh:
            src = fh.read()
        tree = ast.parse(src, filename=jira_util_path)
    except (OSError, SyntaxError):
        return []
    spans = []
    verdict_cli_cmds = frozenset({"gate-verdict", "gate_verdict", "final-review-verdict", "final_review_verdict"})
    for node in tree.body:
        if isinstance(node, (ast.Assign, ast.AnnAssign)):
            targets = node.targets if isinstance(node, ast.Assign) else [node.target]
            end_ln = getattr(node, "end_lineno", None) or node.lineno
            for tgt in targets:
                if isinstance(tgt, ast.Name) and _is_control_plane_jira_constant(tgt.id):
                    spans.append((node.lineno, end_ln, tgt.id))
    for node in ast.walk(tree):
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name in CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS:
            end_ln = getattr(node, "end_lineno", None) or node.lineno
            spans.append((node.lineno, end_ln, node.name))
        elif isinstance(node, ast.If) and node.body:
            matched_cmd = None
            for sub in ast.walk(node.test):
                if isinstance(sub, ast.Constant) and isinstance(sub.value, str) and sub.value in verdict_cli_cmds:
                    matched_cmd = sub.value
                    break
            if matched_cmd:
                start_ln = getattr(node.test, "lineno", node.lineno)
                end_ln = getattr(node.body[-1], "end_lineno", None) or node.body[-1].lineno
                spans.append((start_ln, end_ln, matched_cmd))
    return spans


def _collect_jira_util_diff_text(repo_root=REPO_ROOT, base_ref="develop"):
    """
    Collect unified diff hunks (-U0) for tools/jira_util.py directly from
    git merge-base(base_ref, HEAD) against the working tree so hunk coordinates
    always match working-tree AST spans even when uncommitted lines shift commits.
    """
    if base_ref:
        try:
            mb = subprocess.run(
                ["git", "-C", repo_root, "merge-base", base_ref, "HEAD"],
                capture_output=True, text=True, timeout=30, check=False,
            )
            merge_base = (mb.stdout or "").strip()
            if mb.returncode == 0 and merge_base:
                proc = subprocess.run(
                    ["git", "-C", repo_root, "diff", "-U0", merge_base, "--", CONTROL_PLANE_JIRA_UTIL_PATH],
                    capture_output=True, text=True, timeout=30, check=False,
                )
                if proc.returncode == 0:
                    return proc.stdout or ""
        except Exception:
            pass
    try:
        proc = subprocess.run(
            ["git", "-C", repo_root, "diff", "-U0", "HEAD", "--", CONTROL_PLANE_JIRA_UTIL_PATH],
            capture_output=True, text=True, timeout=30, check=False,
        )
        if proc.returncode == 0:
            return proc.stdout or ""
    except Exception:
        pass
    chunks = []
    for cmd in (
        ["git", "-C", repo_root, "diff", "-U0", "--", CONTROL_PLANE_JIRA_UTIL_PATH],
        ["git", "-C", repo_root, "diff", "-U0", "--cached", "--", CONTROL_PLANE_JIRA_UTIL_PATH],
    ):
        try:
            proc = subprocess.run(cmd, capture_output=True, text=True, timeout=30, check=False)
            if proc.returncode == 0 and proc.stdout:
                chunks.append(proc.stdout)
        except Exception:
            pass
    return "\n".join(chunks)


def _find_prior_auto_escalation_origin_tier(ticket_key, repo_root=REPO_ROOT):
    """
    Inspect docs/engineering/metrics/tier_changes.jsonl for an authentic prior ATT-10509
    control-plane auto-escalation record (action='escalate', new_tier='tier-a',
    previous_tier in ('tier-b', 'tier-c')) for ticket_key.
    Returns 'tier-b' | 'tier-c' if the latest tier-a transition was a control-plane
    auto-escalation, else None.
    """
    if not ticket_key or not repo_root:
        return None
    rel_log = os.path.join("docs", "engineering", "metrics", "tier_changes.jsonl")
    candidate_paths = [os.path.join(repo_root, rel_log)]
    # In a linked git worktree (.git is a file), also fall back to primary repo tier_changes.jsonl
    if os.path.isfile(os.path.join(repo_root, ".git")):
        try:
            proc = subprocess.run(
                ["git", "-C", repo_root, "rev-parse", "--git-common-dir"],
                capture_output=True, text=True, timeout=10, check=False,
            )
            common_dir = (proc.stdout or "").strip()
            if proc.returncode == 0 and common_dir:
                abs_common = common_dir if os.path.isabs(common_dir) else os.path.abspath(os.path.join(repo_root, common_dir))
                primary_root = os.path.dirname(abs_common)
                primary_log = os.path.join(primary_root, rel_log)
                if primary_log not in candidate_paths:
                    candidate_paths.append(primary_log)
        except Exception:
            pass

    for log_path in candidate_paths:
        if not os.path.isfile(log_path):
            continue
        latest_origin = None
        saw_ticket = False
        try:
            with open(log_path, "r", encoding="utf-8", errors="replace") as fh:
                for raw in fh:
                    line = raw.strip()
                    if not line:
                        continue
                    try:
                        rec = json.loads(line)
                    except Exception:
                        continue
                    if not isinstance(rec, dict) or rec.get("issue_key") != ticket_key:
                        continue
                    saw_ticket = True
                    new_t = str(rec.get("new_tier") or "").strip().lower()
                    prev_t = str(rec.get("previous_tier") or "").strip().lower()
                    action = str(rec.get("action") or "").strip().lower()
                    reason_l = str(rec.get("reason") or "").strip().lower()
                    if new_t == "tier-a":
                        if (
                            action == "escalate"
                            and prev_t in ("tier-b", "tier-c")
                            and any(tok in reason_l for tok in _AUTO_ESCALATION_REASON_TOKENS)
                        ):
                            latest_origin = prev_t
                        else:
                            latest_origin = None
                    elif new_t in ("tier-b", "tier-c"):
                        latest_origin = None
        except OSError:
            continue
        if saw_ticket:
            return latest_origin
    return None


def _diff_touches_jira_verdict_paths(diff_text, jira_util_path=None):
    """Return sorted matched verdict function/dispatch labels if diff_text touches gate-verdict/final-review-verdict paths."""
    if not diff_text:
        return []
    spans = _jira_util_ast_verdict_spans(jira_util_path)
    matched = set()
    in_hunk = False
    for raw_line in diff_text.splitlines():
        m_hunk = _UNIFIED_HUNK_RE.match(raw_line)
        if m_hunk:
            in_hunk = True
            new_start = int(m_hunk.group(3))
            new_len = int(m_hunk.group(4) or "1")
            context = (m_hunk.group(5) or "").strip()
            for fn in CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS:
                if re.search(rf"\b{re.escape(fn)}\b", context):
                    matched.add(fn)
            hunk_lo = new_start
            hunk_hi = new_start + (max(new_len, 1) - 1) if new_len > 0 else new_start + 1
            for fn_lo, fn_hi, fn_name in spans:
                if hunk_lo <= fn_hi and hunk_hi >= fn_lo:
                    matched.add(fn_name)
            continue
        if raw_line.startswith(("diff --git ", "+++ ", "--- ", "index ")):
            in_hunk = False
            continue
        if in_hunk and raw_line.startswith(("+", "-")):
            for m_tok in _JIRA_VERDICT_DIFF_TOKEN_RE.finditer(raw_line[1:]):
                tok = re.sub(r"^def\s+", "", m_tok.group(0).strip("\"'(").strip()).strip()
                if tok:
                    matched.add(tok)
    return sorted(matched)


def detect_control_plane_touches(
    changed_files,
    repo_root=REPO_ROOT,
    base_ref="develop",
    jira_util_diff_text=None,
):
    """
    ATT-10509 (Q50-11): Identify whether changed_files touch any gate/governance control-plane paths
    requiring automatic tier-a classification for second-vendor Stage 6 Cold Review.
    """
    exact_set = frozenset(CONTROL_PLANE_EXACT_PATHS)
    matched_paths = []
    reasons = []
    jira_matches = []
    seen_paths = set()
    for raw_path in (changed_files or []):
        norm = _normalize_repo_rel_path(raw_path, repo_root=repo_root)
        if not norm or norm in seen_paths:
            continue
        if norm in exact_set or norm.startswith(CONTROL_PLANE_PATH_PREFIXES):
            seen_paths.add(norm)
            matched_paths.append(norm)
            reasons.append(norm)
        elif _BANALSERVICE_TIER_A_PATH_RE.search(norm) and not _BANALSERVICE_UI_EXCLUSION_RE.search(norm):
            seen_paths.add(norm)
            matched_paths.append(norm)
            reasons.append(f"{norm} (banalservice core -> tier-a)")
        elif norm == CONTROL_PLANE_JIRA_UTIL_PATH:
            seen_paths.add(norm)
            diff_txt = jira_util_diff_text
            if diff_txt is None:
                diff_txt = _collect_jira_util_diff_text(repo_root=repo_root, base_ref=base_ref)
                if not diff_txt:
                    try:
                        proc = subprocess.run(
                            ["git", "-C", repo_root, "ls-files", "--others", "--exclude-standard", "--", CONTROL_PLANE_JIRA_UTIL_PATH],
                            capture_output=True, text=True, timeout=30, check=False,
                        )
                        if proc.returncode == 0 and proc.stdout.strip():
                            abs_ju = os.path.join(repo_root, CONTROL_PLANE_JIRA_UTIL_PATH)
                            if os.path.isfile(abs_ju):
                                with open(abs_ju, "r", encoding="utf-8", errors="replace") as fh:
                                    if _JIRA_VERDICT_DIFF_TOKEN_RE.search(fh.read()):
                                        jira_matches = ["untracked:jira_verdict_paths"]
                    except Exception:
                        pass
            if diff_txt and not jira_matches:
                jira_matches = _diff_touches_jira_verdict_paths(
                    diff_txt,
                    jira_util_path=os.path.join(repo_root, CONTROL_PLANE_JIRA_UTIL_PATH),
                )
            if jira_matches:
                matched_paths.append(norm)
                reasons.append(f"{norm} ({', '.join(jira_matches)})")

    matched_paths.sort()
    reasons.sort()
    return {
        "matched": bool(matched_paths),
        "paths": matched_paths,
        "reasons": reasons,
        "jira_verdict_matches": jira_matches,
    }


def discover_modified_kotlin_files(changed_files, repo_root=REPO_ROOT):
    """Return sorted existing repo-relative .kt paths under app/src/{main,test,androidTest}/."""
    kt_files = set()
    for path in (changed_files or []):
        norm = _normalize_repo_rel_path(path, repo_root=repo_root)
        if norm.startswith(DETEKT_SOURCE_PREFIXES) and norm.endswith(".kt"):
            if os.path.isfile(os.path.join(repo_root, norm)):
                kt_files.add(norm)
    return sorted(kt_files)


def parse_detekt_xml(xml_path, target_files, repo_root=REPO_ROOT):
    """
    Parse Detekt Checkstyle XML report and filter findings strictly to target_files.
    Returns dict with formatted 'findings' ('rel/path.kt:line [RuleId] message'),
    'ignored_unmodified_findings', and 'parse_error'.
    """
    target_set = {_normalize_repo_rel_path(f, repo_root=repo_root) for f in (target_files or [])}
    findings = []
    ignored_count = 0
    try:
        root = ET.parse(xml_path).getroot()
    except Exception as exc:
        return {
            "findings": [],
            "ignored_unmodified_findings": 0,
            "parse_error": f"Detekt XML parse error ({xml_path}): {exc}",
        }

    for file_el in root.findall("file"):
        rel_path = _normalize_repo_rel_path(file_el.attrib.get("name", ""), repo_root=repo_root)
        errors = file_el.findall("error")
        if rel_path in target_set:
            for err in errors:
                line = err.attrib.get("line", "?")
                source = err.attrib.get("source", "")
                rule_id = source[len("detekt."):] if source.startswith("detekt.") else (source or "Detekt")
                message = " ".join((err.attrib.get("message") or "").split())
                findings.append(f"{rel_path}:{line} [{rule_id}] {message}")
        else:
            ignored_count += len(errors)

    return {
        "findings": findings,
        "ignored_unmodified_findings": ignored_count,
        "parse_error": None,
    }


def _resolve_kotlin_daemon_jvmargs(repo_root=REPO_ROOT):
    """
    Resolve kotlin.daemon.jvmargs from repo gradle.properties (falling back to
    DEFAULT_KOTLIN_DAEMON_JVMARGS) so CLI -Pkotlin.daemon.jvmargs overrides host
    ~/.gradle/gradle.properties.
    """
    props_path = os.path.join(repo_root, "gradle.properties")
    if os.path.isfile(props_path):
        try:
            with open(props_path, encoding="utf-8") as fh:
                for raw_line in fh:
                    line = raw_line.strip()
                    if not line or line.startswith(("#", "!")):
                        continue
                    if "=" not in line:
                        continue
                    key, val = line.split("=", 1)
                    if key.strip() == "kotlin.daemon.jvmargs" and val.strip():
                        return val.strip()
        except OSError:
            pass
    return DEFAULT_KOTLIN_DAEMON_JVMARGS


def _sanitize_detekt_diag(text, limit=240):
    """Collapse whitespace and escape Markdown table pipes for single-line diagnostics."""
    return " ".join(str(text or "").split()).replace("|", "\\|")[:limit]


def _detect_detekt_infra_failure(out, err):
    """
    Inspect Gradle stdout/stderr for Kotlin daemon OOM or daemon crash signatures.
    Returns (reason, diagnostic_excerpt) or (None, None).
    """
    lines = ((err or "") + "\n" + (out or "")).splitlines()
    for line in lines:
        for pat in _DETEKT_OOM_SIGNATURES:
            if pat.search(line):
                return "kotlin_daemon_oom", _sanitize_detekt_diag(line)
    for line in lines:
        for pat in _DETEKT_DAEMON_CRASH_SIGNATURES:
            if pat.search(line):
                return "kotlin_daemon_crash", _sanitize_detekt_diag(line)
    return None, None


def run_detekt_check(changed_files, repo_root=REPO_ROOT, timeout=900):
    """
    ATT-9845 / ATT-10793: Run diff-scoped Detekt verification over modified/added .kt files.
    Fast-skips with zero Gradle overhead when 0 .kt files are modified.
    Clears stale detekt.xml before invoking ./gradlew :app:detekt --continue with an
    explicit -Pkotlin.daemon.jvmargs=... override (highest Gradle property precedence over
    host ~/.gradle/gradle.properties), and distinguishes infrastructure/daemon failures
    (missing XML, OOM, daemon crash) from Detekt code violations.
    """
    modified_kt = discover_modified_kotlin_files(changed_files, repo_root=repo_root)
    if not modified_kt:
        return {
            "passed": True,
            "skipped": True,
            "modified_kt_files": [],
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": None,
            "infra_failure": False,
            "infra_reason": None,
            "infra_diagnostics": None,
            "details": "Detekt skipped (0 modified .kt files).",
        }

    xml_path = os.path.join(repo_root, DETEKT_XML_REL_PATH)
    if os.path.isfile(xml_path):
        os.remove(xml_path)

    kotlin_daemon_jvmargs = _resolve_kotlin_daemon_jvmargs(repo_root=repo_root)
    cmd = [
        "./gradlew",
        ":app:detekt",
        "--continue",
        f"-Pkotlin.daemon.jvmargs={kotlin_daemon_jvmargs}",
    ]

    try:
        rc, out, err = _run_cmd(cmd, cwd=repo_root, timeout=timeout)
    except OSError as exc:
        diag = _sanitize_detekt_diag(exc)
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": "INFRA_FAILURE",
            "infra_failure": True,
            "infra_reason": "gradle_invocation_error",
            "infra_diagnostics": diag,
            "details": f"INFRA_FAILURE (gradle_invocation_error): Detekt failed to invoke ./gradlew: {diag}",
        }

    infra_reason, infra_diag = _detect_detekt_infra_failure(out, err)

    if not os.path.isfile(xml_path):
        tail = " ".join(((err or "") + " " + (out or "")).strip().splitlines()[-3:])
        tail_clean = _sanitize_detekt_diag(tail)
        reason = infra_reason or "missing_detekt_xml"
        diag = infra_diag or tail_clean or f"rc={rc}, missing {DETEKT_XML_REL_PATH.replace(os.sep, '/')}"
        suffix = f": {diag}" if diag else ""
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": "INFRA_FAILURE",
            "infra_failure": True,
            "infra_reason": reason,
            "infra_diagnostics": diag,
            "details": (
                f"INFRA_FAILURE ({reason}): Detekt failed without producing "
                f"{DETEKT_XML_REL_PATH.replace(os.sep, '/')} (rc={rc}){suffix}"
            ),
        }

    parsed = parse_detekt_xml(xml_path, modified_kt, repo_root=repo_root)
    if parsed["parse_error"]:
        reason = infra_reason or "detekt_xml_parse_error"
        diag = infra_diag or _sanitize_detekt_diag(parsed["parse_error"])
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": "INFRA_FAILURE",
            "infra_failure": True,
            "infra_reason": reason,
            "infra_diagnostics": diag,
            "details": f"INFRA_FAILURE ({reason}): {diag}",
        }

    findings = parsed["findings"]
    ignored = parsed["ignored_unmodified_findings"]

    if rc != 0 and infra_reason:
        diag = infra_diag or f"rc={rc}"
        if findings:
            safe_findings = "; ".join(f.replace("|", "\\|") for f in findings)
            details = (
                f"INFRA_FAILURE ({infra_reason}): Detekt/Gradle daemon failed (rc={rc}: {diag}); "
                f"additionally found {len(findings)} violation(s) in {len(modified_kt)} modified .kt file(s): "
                f"{safe_findings}"
            )
        else:
            details = (
                f"INFRA_FAILURE ({infra_reason}): Detekt/Gradle daemon failed (rc={rc}) "
                f"without modified-file code violations: {diag}"
            )
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": findings,
            "ignored_unmodified_findings": ignored,
            "failure_kind": "INFRA_FAILURE",
            "infra_failure": True,
            "infra_reason": infra_reason,
            "infra_diagnostics": diag,
            "details": details,
        }

    if findings:
        safe_findings = "; ".join(f.replace("|", "\\|") for f in findings)
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": findings,
            "ignored_unmodified_findings": ignored,
            "failure_kind": "CODE_VIOLATION",
            "infra_failure": False,
            "infra_reason": None,
            "infra_diagnostics": None,
            "details": (
                f"Detekt found {len(findings)} violation(s) in {len(modified_kt)} modified .kt file(s): "
                f"{safe_findings}"
            ),
        }

    if rc != 0 and ignored == 0:
        tail = " ".join(((err or "") + " " + (out or "")).strip().splitlines()[-3:])
        diag = _sanitize_detekt_diag(tail) or f"rc={rc} with 0 findings in XML report"
        return {
            "passed": False,
            "skipped": False,
            "modified_kt_files": modified_kt,
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": "INFRA_FAILURE",
            "infra_failure": True,
            "infra_reason": "nonzero_exit_without_findings",
            "infra_diagnostics": diag,
            "details": (
                f"INFRA_FAILURE (nonzero_exit_without_findings): Detekt exited non-zero (rc={rc}) "
                f"with 0 findings in XML report: {diag}"
            ),
        }

    return {
        "passed": True,
        "skipped": False,
        "modified_kt_files": modified_kt,
        "findings": [],
        "ignored_unmodified_findings": ignored,
        "failure_kind": None,
        "infra_failure": False,
        "infra_reason": None,
        "infra_diagnostics": None,
        "details": (
            f"Detekt passed (0 findings across {len(modified_kt)} modified .kt file(s)"
            + (f"; {ignored} pre-existing finding(s) in unmodified files ignored)." if ignored else ").")
        ),
    }


def _normalize_lint_rel_path(path, repo_root=REPO_ROOT):
    """Normalize Android Lint location path (which may be relative to app/ or repo_root)."""
    norm = _normalize_repo_rel_path(path, repo_root=repo_root)
    if norm.startswith("src/"):
        return f"app/{norm}"
    return norm


def discover_modified_lint_files(changed_files, repo_root=REPO_ROOT):
    """Return sorted existing repo-relative Android source, resource, manifest, or lint config paths."""
    targets = set()
    for path in (changed_files or []):
        norm = _normalize_repo_rel_path(path, repo_root=repo_root)
        if not norm:
            continue
        if norm.startswith(LINT_SOURCE_PREFIXES) or norm in LINT_CONFIG_FILES:
            if os.path.isfile(os.path.join(repo_root, norm)):
                targets.add(norm)
    return sorted(targets)


def parse_lint_xml(xml_path, target_files, repo_root=REPO_ROOT):
    """
    Parse Android Lint XML report (lint-results-debug.xml).
    Separates Error/Fatal findings (blocking anywhere) and modified-file findings from
    pre-existing unmodified warnings.
    """
    target_set = {_normalize_repo_rel_path(f, repo_root=repo_root) for f in (target_files or [])}
    error_findings = []
    modified_findings = []
    unmodified_warnings = 0
    try:
        root = ET.parse(xml_path).getroot()
    except Exception as exc:
        return {
            "error_findings": [],
            "modified_findings": [],
            "unmodified_warnings": 0,
            "parse_error": f"Android Lint XML parse error ({xml_path}): {exc}",
        }

    for issue_el in root.findall("issue"):
        issue_id = issue_el.attrib.get("id", "Lint")
        severity = (issue_el.attrib.get("severity") or "Warning").strip()
        message = " ".join((issue_el.attrib.get("message") or "").split())
        locs = issue_el.findall("location")
        loc_paths = []
        first_line = "?"
        for loc in locs:
            rel_p = _normalize_lint_rel_path(loc.attrib.get("file", ""), repo_root=repo_root)
            if rel_p:
                loc_paths.append(rel_p)
            if first_line == "?" and loc.attrib.get("line"):
                first_line = loc.attrib.get("line")
        primary_path = loc_paths[0] if loc_paths else "app"
        formatted = f"{primary_path}:{first_line} [{issue_id}/{severity}] {message}"
        is_error = severity.lower() in ("error", "fatal")
        touches_target = any(p in target_set for p in loc_paths)
        if is_error:
            error_findings.append(formatted)
        if touches_target:
            modified_findings.append(formatted)
        elif not is_error:
            unmodified_warnings += 1

    return {
        "error_findings": error_findings,
        "modified_findings": modified_findings,
        "unmodified_warnings": unmodified_warnings,
        "parse_error": None,
    }


def run_lint_check(changed_files, repo_root=REPO_ROOT, timeout=900):
    """
    ATT-10125 (C49-09): Run Android Lint (:app:lintDebug) ingress check when Android sources,
    resources, manifest, or lint config files changed. Fast-skips when 0 such files changed.
    """
    modified_files = discover_modified_lint_files(changed_files, repo_root=repo_root)
    if not modified_files:
        return {
            "passed": True,
            "skipped": True,
            "modified_files": [],
            "findings": [],
            "details": "Android Lint skipped (0 modified Android source/resource/config files).",
        }

    debug_xml_path = os.path.join(repo_root, LINT_XML_REL_PATH)
    play_xml_path = os.path.join(repo_root, LINT_PLAY_XML_REL_PATH)
    for stale_xml in (debug_xml_path, play_xml_path):
        if os.path.isfile(stale_xml):
            os.remove(stale_xml)

    try:
        rc, out, err = _run_cmd(["./gradlew", ":app:lintDebug"], cwd=repo_root, timeout=timeout)
    except OSError as exc:
        return {
            "passed": False,
            "skipped": False,
            "modified_files": modified_files,
            "findings": [],
            "details": f"Android Lint failed to invoke ./gradlew: {exc}",
        }

    xml_path = play_xml_path if os.path.isfile(play_xml_path) else debug_xml_path
    if not os.path.isfile(xml_path):
        if rc == 0:
            return {
                "passed": True,
                "skipped": False,
                "modified_files": modified_files,
                "findings": [],
                "details": f"Android Lint passed across {len(modified_files)} modified file(s).",
            }
        tail = " ".join(((err or "") + " " + (out or "")).strip().splitlines()[-3:])
        suffix = f": {tail[:240]}" if tail else ""
        return {
            "passed": False,
            "skipped": False,
            "modified_files": modified_files,
            "findings": [],
            "details": f"Android Lint failed without producing {LINT_XML_REL_PATH.replace(os.sep, '/')} (rc={rc}){suffix}",
        }

    parsed = parse_lint_xml(xml_path, modified_files, repo_root=repo_root)
    if parsed["parse_error"]:
        return {
            "passed": False,
            "skipped": False,
            "modified_files": modified_files,
            "findings": [],
            "details": parsed["parse_error"],
        }

    blocking = list(parsed["error_findings"])
    if blocking or rc != 0:
        if not blocking:
            blocking.append(f":app:lintDebug exited non-zero (rc={rc})")
        safe = "; ".join(f.replace("|", "\\|") for f in blocking[:10])
        return {
            "passed": False,
            "skipped": False,
            "modified_files": modified_files,
            "findings": blocking,
            "details": f"Android Lint failed with {len(blocking)} error(s): {safe}",
        }

    return {
        "passed": True,
        "skipped": False,
        "modified_files": modified_files,
        "findings": parsed["modified_findings"],
        "details": (
            f"Android Lint passed (0 errors across {len(modified_files)} modified file(s); "
            f"{len(parsed['modified_findings'])} modified warning(s), "
            f"{parsed['unmodified_warnings']} unmodified warning(s))."
        ),
    }


def run_static_analysis_baseline_check(repo_root=REPO_ROOT, base_ref="develop"):
    """
    ATT-10125 (C49-09): Run fast static analysis baseline ratchet whenever baseline XMLs exist.
    Returns check dict or None if baseline XMLs are absent (e.g. minimal temp unit-test fixtures).
    """
    from pathlib import Path
    import check_static_analysis_baselines as csab

    root = Path(repo_root)
    if not (root / csab.DETEKT_BASELINE_PATH).is_file() or not (root / csab.LINT_BASELINE_PATH).is_file():
        return None
    passed, details, messages = csab.check_baseline_ratchet(repo_root=root, base_ref=base_ref)
    summary_msgs = [m for m in messages if m.startswith(("PASS:", "FAIL:"))]
    return {
        "name": "static_analysis_baselines",
        "passed": passed,
        "details": " | ".join(summary_msgs) if summary_msgs else f"detekt={details['detekt_baseline_count']}, lint={details['lint_baseline_count']}",
    }


def resolve_jira_risk_tier(ticket_key, repo_root=REPO_ROOT, role="agent1"):
    """
    ATT-10125 (C49-05) / ATT-10278 (G-02): Query Jira customfield_10206 / labels for the ticket's authoritative risk tier.
    Resolves .env.jira* in repo_root or primary worktree via --git-common-dir fallback.
    Returns (tier_or_None, source_or_None, note_or_None).
    Skips cleanly without calling sys.exit(1) when .env.jira* / JIRA_API_TOKEN are absent (CI/offline tests).
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    base_env, role_env = jira_util.resolve_jira_env_paths(repo_root=repo_root, role=role)
    has_env = (
        os.path.isfile(base_env)
        or (bool(role_env) and os.path.isfile(role_env))
        or bool(os.environ.get("JIRA_API_TOKEN") or os.environ.get("JIRA_TOKEN"))
    )
    if not has_env:
        return None, None, "Jira risk-tier cross-check skipped (offline/no Jira config)."

    try:
        try:
            config = jira_util.get_config(role=role, repo_root=repo_root)
        except TypeError:
            config = jira_util.get_config(role=role)
        base_url = (config.get("JIRA_URL") or "").rstrip("/")
        url = f"{base_url}/rest/api/2/issue/{ticket_key}?fields=labels,{jira_util.RISK_TIER_FIELD_ID}"
        issue = jira_util.jira_request(url, role=role)
    except Exception as exc:
        return None, "error", f"Jira risk-tier lookup failed for {ticket_key}: {exc}"

    jira_tier, source = jira_util.extract_risk_tier_with_source(issue)
    return jira_tier, source, None


def check_tier_against_jira(
    claimed_tier,
    ticket_key,
    repo_root=REPO_ROOT,
    role="agent1",
    jira_tier=None,
    jira_tier_source=None,
):
    """
    ATT-10125 (C49-05): Cross-check CLI --tier against Jira customfield_10206 / labels.
    Rejects any tier downgrade (e.g. passing --tier tier-c or default tier-b for a tier-a ticket).
    Permits exact matches and upward escalation.
    Returns (passed: bool, blocked: bool, details: str, resolved_jira_tier: str | None).
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    norm_claimed = jira_util.normalize_risk_tier(claimed_tier)
    source = jira_tier_source or "provided"
    note = None
    if jira_tier is None:
        jira_tier, source, note = resolve_jira_risk_tier(ticket_key, repo_root=repo_root, role=role)
        if source == "error":
            return False, True, note, None
        if jira_tier is None:
            msg = note or f"Jira {ticket_key} has no risk tier in customfield_10206/labels; using CLI --tier '{norm_claimed}'."
            return True, False, msg, None

    norm_jira = jira_util.normalize_risk_tier(jira_tier)
    if jira_util.RISK_TIER_RANK[norm_claimed] < jira_util.RISK_TIER_RANK[norm_jira]:
        return (
            False,
            True,
            (
                f"BLOCKED: CLI --tier '{norm_claimed}' downgrades Jira {ticket_key} risk tier "
                f"'{norm_jira}' ({source}). Re-run with --tier {norm_jira} (ATT-10125, C49-05)."
            ),
            norm_jira,
        )
    if jira_util.RISK_TIER_RANK[norm_claimed] > jira_util.RISK_TIER_RANK[norm_jira]:
        return (
            True,
            False,
            f"Jira tier verified: CLI '{norm_claimed}' >= Jira '{norm_jira}' ({source}; upward escalation allowed).",
            norm_jira,
        )
    return (
        True,
        False,
        f"Jira tier verified: '{norm_claimed}' matches Jira {ticket_key} ({source}).",
        norm_jira,
    )


def run_automated_gates(
    ticket_key,
    tier="tier-b",
    repo_root=REPO_ROOT,
    base_ref="develop",
    changed_files=None,
    run_tests=True,
    batch_size=DEFAULT_BATCH_SIZE,
    reuse_junit_xmls=False,
    max_dependent_suites=None,
    max_android_suites=MAX_ANDROID_SUITES_PER_TICKET,
    run_detekt=True,
    run_lint=False,
    write_bundle=False,
    advance_jira=False,
    role="agent1",
    jira_tier=None,
    android_test_results_dir=None,
    junit_cache_dir=None,
    junit_cache_max_entries=None,
    defer_wall_clock_benchmarks=True,
    include_slow_corpus=False,
    full_transitive_ui=False,
    jira_util_diff_text=None,
    cmd_timeout=None,
):
    """Execute machine-checkable gates for a ticket and return a structured result dict."""
    if batch_size is None:
        batch_size = DEFAULT_BATCH_SIZE
    if batch_size < 1:
        raise ValueError(f"batch_size must be >= 1, got {batch_size}")
    if cmd_timeout is not None and int(cmd_timeout) < 1:
        raise ValueError(f"cmd_timeout must be >= 1, got {cmd_timeout}")
    if max_dependent_suites is not None and max_dependent_suites < 1:
        raise ValueError(f"max_dependent_suites must be >= 1, got {max_dependent_suites}")
    if max_android_suites is not None and max_android_suites < 0:
        raise ValueError(f"max_android_suites must be >= 0, got {max_android_suites}")

    run_started_utc = dt.datetime.now(dt.timezone.utc).isoformat()
    commit_sha = get_head_sha(repo_root)
    integrated_commit = resolve_integrated_commit_for_head(repo_root, commit_sha=commit_sha)
    files = changed_files if changed_files is not None else discover_changed_files(repo_root, base_ref)
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util
    norm_requested_tier = jira_util.normalize_risk_tier(tier)
    cp_info = detect_control_plane_touches(
        files,
        repo_root=repo_root,
        base_ref=base_ref,
        jira_util_diff_text=jira_util_diff_text,
    )
    control_plane_touched = bool(cp_info["matched"])
    prior_auto_esc_origin = (
        _find_prior_auto_escalation_origin_tier(ticket_key, repo_root=repo_root)
        if control_plane_touched
        else None
    )

    selected = select_dependent_tests(
        files,
        repo_root=repo_root,
        max_android_suites=max_android_suites,
        defer_wall_clock_benchmarks=defer_wall_clock_benchmarks,
        include_slow_corpus=include_slow_corpus,
        full_transitive_ui=full_transitive_ui,
    )
    ui_changed = is_ui_touching(files)
    python_changed = has_python_changes(files, repo_root=repo_root)
    android_changed = has_android_prod_or_test_changes(files, repo_root=repo_root)
    prod_or_test_changed = android_changed or python_changed
    require_test_evidence = bool(write_bundle or advance_jira)
    skip_tests_blocked = bool(
        require_test_evidence and (not run_tests) and (not reuse_junit_xmls) and prod_or_test_changed
    )

    checks = []

    # 0. Resolve Jira's authoritative risk tier FIRST (before computing auto_escalated_to_tier_a
    #    or original_risk_tier) so originally tier-a/tier-b tickets can NEVER bypass ATT-10125
    #    downgrade checks or forge auto_escalated_to_tier_a / original_risk_tier (ATT-10509).
    tier_mismatch_blocked = False
    resolved_jira_tier = None
    jira_tier_check = None
    if write_bundle or advance_jira or jira_tier is not None:
        if jira_tier is None:
            queried_tier, queried_source, queried_note = resolve_jira_risk_tier(
                ticket_key, repo_root=repo_root, role=role
            )
        else:
            queried_tier, queried_source, queried_note = jira_tier, "provided", None

        if queried_source == "error":
            tier_ok, tier_mismatch_blocked, tier_msg, resolved_jira_tier = (
                False,
                True,
                queried_note,
                None,
            )
        elif queried_tier is None:
            tier_ok, tier_mismatch_blocked, tier_msg, resolved_jira_tier = (
                True,
                False,
                queried_note or f"Jira {ticket_key} has no risk tier in customfield_10206/labels; using CLI --tier '{norm_requested_tier}'.",
                None,
            )
        else:
            norm_jira = jira_util.normalize_risk_tier(queried_tier)
            resolved_jira_tier = norm_jira
            if (
                norm_jira == "tier-a"
                and control_plane_touched
                and prior_auto_esc_origin in ("tier-b", "tier-c")
            ):
                if jira_util.RISK_TIER_RANK[norm_requested_tier] < jira_util.RISK_TIER_RANK[prior_auto_esc_origin]:
                    tier_ok = False
                    tier_mismatch_blocked = True
                    tier_msg = (
                        f"BLOCKED: CLI --tier '{norm_requested_tier}' downgrades previously auto-escalated "
                        f"Jira {ticket_key} origin tier '{prior_auto_esc_origin}' (Jira '{norm_jira}', {queried_source}). "
                        f"Re-run with --tier {prior_auto_esc_origin} or --tier tier-a (ATT-10125, ATT-10509)."
                    )
                else:
                    tier_ok = True
                    tier_mismatch_blocked = False
                    tier_msg = (
                        f"Jira tier verified: '{norm_jira}' ({queried_source}; previously auto-escalated from "
                        f"'{prior_auto_esc_origin}' via ATT-10509, CLI '--tier {norm_requested_tier}' allowed)."
                    )
            else:
                tier_ok, tier_mismatch_blocked, tier_msg, resolved_jira_tier = check_tier_against_jira(
                    claimed_tier=norm_requested_tier,
                    ticket_key=ticket_key,
                    repo_root=repo_root,
                    role=role,
                    jira_tier=norm_jira,
                    jira_tier_source=queried_source,
                )
        jira_tier_check = {
            "name": "jira_tier_crosscheck",
            "passed": tier_ok,
            "details": tier_msg,
        }

    if control_plane_touched:
        effective_tier = "tier-a"
        if tier_mismatch_blocked:
            auto_escalated_to_tier_a = False
            original_risk_tier = (
                prior_auto_esc_origin
                if (resolved_jira_tier == "tier-a" and prior_auto_esc_origin in ("tier-b", "tier-c"))
                else (resolved_jira_tier or norm_requested_tier)
            )
        elif resolved_jira_tier == "tier-a":
            if prior_auto_esc_origin in ("tier-b", "tier-c"):
                auto_escalated_to_tier_a = True
                original_risk_tier = prior_auto_esc_origin
            else:
                auto_escalated_to_tier_a = False
                original_risk_tier = "tier-a"
        elif resolved_jira_tier in ("tier-b", "tier-c"):
            auto_escalated_to_tier_a = True
            original_risk_tier = (
                norm_requested_tier if norm_requested_tier in ("tier-b", "tier-c") else resolved_jira_tier
            )
        else:
            if (
                prior_auto_esc_origin in ("tier-b", "tier-c")
                and jira_util.RISK_TIER_RANK[norm_requested_tier] >= jira_util.RISK_TIER_RANK[prior_auto_esc_origin]
            ):
                auto_escalated_to_tier_a = True
                original_risk_tier = prior_auto_esc_origin
            else:
                auto_escalated_to_tier_a = norm_requested_tier != "tier-a"
                original_risk_tier = norm_requested_tier
    else:
        effective_tier = norm_requested_tier
        original_risk_tier = (
            resolved_jira_tier if (tier_mismatch_blocked and resolved_jira_tier) else norm_requested_tier
        )
        auto_escalated_to_tier_a = False

    if control_plane_touched:
        checks.append({
            "name": "control_plane_tier_escalation",
            "passed": True,
            "details": (
                f"Auto-escalated '{original_risk_tier}' -> 'tier-a' for second-vendor Stage 6 Cold Review: "
                f"{', '.join(cp_info['reasons'])}"
                if auto_escalated_to_tier_a
                else f"Control-plane path(s) touched ({', '.join(cp_info['reasons'])}); 'tier-a' second-vendor Stage 6 Cold Review enforced."
            ),
        })
    if jira_tier_check is not None:
        checks.append(jira_tier_check)

    # 1. Dependent Tests (with --write-bundle / --advance-jira --skip-tests guard & optional suite ceiling)
    suite_count = len(selected["android_tests"])
    if skip_tests_blocked:
        if write_bundle:
            block_msg = (
                "BLOCKED: --write-bundle --skip-tests without --reuse-junit-xmls is prohibited "
                "when production (app/src/main/**, tools/*.py) or test code files changed (ATT-9896)."
            )
        else:
            block_msg = (
                "BLOCKED: --advance-jira --skip-tests without --reuse-junit-xmls is prohibited "
                "when production (app/src/main/**, tools/*.py) or test code files changed (ATT-10125, C49-05)."
            )
        py_res = {"passed": False, "ran": 0, "failing_tests": [block_msg], "details": block_msg}
        and_res = {
            "passed": False,
            "ran": 0,
            "failing_tests": [],
            "xml_files": [],
            "batches_executed": 0,
            "batches_total": 0,
            "batch_size": batch_size,
            "reused_xml_count": 0,
            "details": block_msg,
        }
    elif max_dependent_suites is not None and suite_count > max_dependent_suites:
        cap_msg = (
            f"Selected {suite_count} Android test suite(s), exceeding --max-dependent-suites={max_dependent_suites}."
        )
        py_res = {"passed": True, "ran": 0, "failing_tests": [], "details": "Skipped due to suite cap breach."}
        and_res = {
            "passed": False,
            "ran": 0,
            "failing_tests": [cap_msg],
            "xml_files": [],
            "batches_executed": 0,
            "batches_total": 0,
            "batch_size": batch_size,
            "reused_xml_count": 0,
            "details": cap_msg,
        }
    elif run_tests:
        py_res = run_python_tests(selected["python_tests"], repo_root)
        require_compile_parity = bool(selected.get("deferred_slow_corpus_suites") or selected.get("deferred_transitive_ui_robolectric_suites"))
        and_res = run_android_tests(
            selected["android_tests"],
            repo_root,
            batch_size=batch_size,
            reuse_junit_xmls=reuse_junit_xmls,
            changed_files=files,
            ticket_key=ticket_key,
            junit_cache_dir=junit_cache_dir,
            junit_cache_max_entries=junit_cache_max_entries,
            deferred_benchmark_methods=selected.get("deferred_benchmark_methods_by_suite"),
            cmd_timeout=cmd_timeout,
            require_unit_test_compile_parity=require_compile_parity,
        )
    else:
        if require_test_evidence and (python_changed or selected["python_tests"]):
            flag_label = "--write-bundle" if write_bundle else "--advance-jira"
            py_block_msg = (
                f"BLOCKED: {flag_label} --skip-tests --reuse-junit-xmls only covers Android JUnit XMLs "
                "and cannot bypass Python tests when tools/*.py or Python tests changed (ATT-9896, ATT-10125)."
            )
            py_res = {"passed": False, "ran": 0, "failing_tests": [py_block_msg], "details": py_block_msg}
            skip_tests_blocked = True
        else:
            py_res = {"passed": True, "ran": 0, "failing_tests": [], "details": "Skipped (--skip-tests)."}
        if reuse_junit_xmls:
            and_res = collect_reused_junit_xmls(
                selected["android_tests"],
                repo_root=repo_root,
                changed_files=files,
                ticket_key=ticket_key,
                junit_cache_dir=junit_cache_dir,
                deferred_benchmark_methods=selected.get("deferred_benchmark_methods_by_suite"),
            )
            if require_test_evidence and android_changed and int(and_res.get("reused_xml_count") or 0) == 0:
                flag_label = "--write-bundle" if write_bundle else "--advance-jira"
                and_block_msg = (
                    f"BLOCKED: {flag_label} --skip-tests --reuse-junit-xmls reused 0 Android JUnit XMLs "
                    "despite Android production/test changes (ATT-9896, ATT-10125)."
                )
                and_res["passed"] = False
                and_res["failing_tests"] = list(and_res.get("failing_tests") or []) + [and_block_msg]
                and_res["details"] = and_block_msg
                skip_tests_blocked = True
        else:
            and_res = {
                "passed": True,
                "ran": 0,
                "failing_tests": [],
                "xml_files": [],
                "details": "Skipped (--skip-tests).",
            }

    all_failing = py_res["failing_tests"] + and_res["failing_tests"]
    required_diff_classes = list(selected.get("required_diff_test_classes") or ())
    if (
        required_diff_classes
        and (run_tests or reuse_junit_xmls or require_test_evidence)
        and not skip_tests_blocked
        and not (max_dependent_suites is not None and suite_count > max_dependent_suites)
    ):
        probe_junit = summarize_junit_xml_files(and_res.get("xml_files") or [])
        vrg = _get_vrg_module()
        cov_ok, cov_errs = vrg.verify_junit_summary_covers_diff_tests(probe_junit, required_diff_classes)
        if not cov_ok:
            and_res["passed"] = False
            for err_msg in cov_errs:
                if err_msg not in and_res["failing_tests"]:
                    and_res["failing_tests"].append(err_msg)
                if err_msg not in all_failing:
                    all_failing.append(err_msg)
            and_res["details"] = f"{and_res['details']} | {'; '.join(cov_errs)}"
    cap_suffix = ""
    if selected.get("suites_capped") or selected.get("transitive_suites_capped"):
        cap_suffix = (
            f" | Suite cap: {selected.get('max_android_suites')} "
            f"(T0={selected.get('tier0_count', 0)}, T1={selected.get('tier1_count', 0)}, "
            f"T2={selected.get('tier2_selected_count', 0)}; "
            f"deferred direct/hub={selected.get('deferred_direct_hub_suite_count', 0)}, "
            f"deferred transitive={selected.get('deferred_transitive_suite_count', 0)})"
        )
    bench_suffix = ""
    deferred_wcb = selected.get("deferred_wall_clock_benchmarks") or []
    if deferred_wcb:
        bench_suffix = f" | Deferred wall-clock NFR benchmark(s): {', '.join(deferred_wcb)}"
    if selected.get("deferred_slow_corpus_suites"):
        bench_suffix += f" | Deferred slow corpus: {', '.join(selected['deferred_slow_corpus_suites'])}"
    if selected.get("deferred_transitive_ui_robolectric_count"):
        bench_suffix += f" | Deferred non-UI transitive UI Robolectric: {selected['deferred_transitive_ui_robolectric_count']}"
    checks.append({
        "name": "dependent_unit_tests",
        "passed": py_res["passed"] and and_res["passed"],
        "details": f"Android: {and_res['details']} | Python: {py_res['details']}{cap_suffix}{bench_suffix}",
        "failing_tests": all_failing,
    })

    # 1b. Connected AndroidTest JUnit Ingestion (ATT-10130 / C49-11)
    conn_res = run_connected_android_test_ingestion(
        repo_root=repo_root,
        android_test_results_dir=android_test_results_dir,
        base_ref=base_ref,
    )
    if conn_res.get("present"):
        all_failing.extend(conn_res["failing_tests"])
        checks.append({
            "name": "connected_android_tests",
            "passed": conn_res["passed"],
            "details": conn_res["details"],
            "failing_tests": conn_res["failing_tests"],
        })

    # 2. Diff-Scoped Detekt Verification (ATT-9845 / ATT-10793)
    if max_dependent_suites is not None and suite_count > max_dependent_suites:
        detekt_res = {
            "passed": True,
            "skipped": True,
            "modified_kt_files": [],
            "findings": [],
            "ignored_unmodified_findings": 0,
            "failure_kind": None,
            "infra_failure": False,
            "infra_reason": None,
            "infra_diagnostics": None,
            "details": "Skipped due to suite cap breach.",
        }
    elif run_detekt:
        detekt_res = run_detekt_check(files, repo_root=repo_root)
    else:
        modified_kt = [f for f in files if f.endswith(".kt")]
        if require_test_evidence and modified_kt:
            flag_label = "--write-bundle" if write_bundle else "--advance-jira"
            detekt_res = {
                "passed": False,
                "skipped": True,
                "modified_kt_files": modified_kt,
                "findings": [],
                "ignored_unmodified_findings": 0,
                "failure_kind": "skip_detekt_blocked",
                "infra_failure": False,
                "infra_reason": None,
                "infra_diagnostics": None,
                "details": (
                    f"BLOCKED: {flag_label} --skip-detekt is prohibited when Kotlin (.kt) files changed "
                    f"({len(modified_kt)} file(s): {', '.join(modified_kt[:3])}) (ATT-10278 / G-02)."
                ),
            }
        else:
            detekt_res = {
                "passed": True,
                "skipped": True,
                "modified_kt_files": [],
                "findings": [],
                "ignored_unmodified_findings": 0,
                "failure_kind": None,
                "infra_failure": False,
                "infra_reason": None,
                "infra_diagnostics": None,
                "details": "Skipped (--skip-detekt).",
            }
    detekt_chk = {
        "name": "detekt_diff",
        "passed": detekt_res["passed"],
        "details": detekt_res["details"],
    }
    if detekt_res.get("failure_kind"):
        detekt_chk["failure_kind"] = detekt_res["failure_kind"]
    if detekt_res.get("infra_failure"):
        detekt_chk["infra_failure"] = True
        if detekt_res.get("infra_reason"):
            detekt_chk["infra_reason"] = detekt_res["infra_reason"]
    checks.append(detekt_chk)

    # 2b. Android Lint Ingress Check (ATT-10125 / C49-09)
    lint_res = None
    if run_lint:
        lint_res = run_lint_check(files, repo_root=repo_root)
        checks.append({
            "name": "lint_diff",
            "passed": lint_res["passed"],
            "details": lint_res["details"],
        })

    # 2c. Static Analysis Baseline Ratchet (ATT-10125 / C49-09)
    baseline_chk = run_static_analysis_baseline_check(repo_root=repo_root, base_ref=base_ref)
    if baseline_chk is not None:
        checks.append(baseline_chk)

    # 3. Safety Linters (when app/src/{main,play,opensource}/ touched)
    if any(f.startswith(("app/src/main/", "app/src/play/", "app/src/opensource/")) for f in files):
        linter_errors = []
        for linter in ("tools/lint_cursor_safety.py", "tools/lint_lifecycle_safety.py", "tools/lint_safe_enum.py"):
            lp = os.path.join(repo_root, linter)
            if os.path.isfile(lp):
                rc, _, err = _run_cmd([sys.executable, lp], cwd=repo_root, timeout=120)
                if rc != 0:
                    linter_errors.append(f"{linter}: {err.strip() or 'failed'}")
        checks.append({
            "name": "static_safety_linters",
            "passed": len(linter_errors) == 0,
            "details": "All safety linters passed." if not linter_errors else "; ".join(linter_errors),
        })

    # 3. Deliverable Placeholder & Link Lint (origin-tier aware for auto-escalated Tier B/C)
    if auto_escalated_to_tier_a and original_risk_tier == "tier-c":
        deliv_lint_tier = "tier-c"
    elif (auto_escalated_to_tier_a or tier_mismatch_blocked) and original_risk_tier == "tier-b":
        has_tier_a_docs = (
            os.path.isfile(os.path.join(repo_root, "docs", "engineering", "analysis", f"{ticket_key}_analysis.md"))
            and os.path.isfile(os.path.join(repo_root, "docs", "engineering", "plans", f"{ticket_key}_plan.md"))
        )
        deliv_lint_tier = "tier-a" if has_tier_a_docs else "tier-b"
    else:
        deliv_lint_tier = effective_tier
    deliv_ok, deliv_msgs = lint_ticket_deliverables(ticket_key, deliv_lint_tier, repo_root=repo_root)
    checks.append({
        "name": "deliverable_lint",
        "passed": deliv_ok,
        "details": "; ".join(deliv_msgs),
    })

    # 4. LoC Budget Check (two-tier monolith governance + Stage 3 plan declared ceilings)
    loc_ok, loc_info = check_loc_budgets(ticket_key, effective_tier, files, repo_root=repo_root)
    checks.append({
        "name": "loc_budgets",
        "passed": loc_ok,
        "details": loc_info if isinstance(loc_info, str) else "; ".join(loc_info),
    })

    # 4b. Fail-Closed Anti-Semicolon-Packing Code-Golf Guard (REQ-PRO-129.5 / ATT-10656)
    semi_ok, semi_info = check_semicolon_packing(files, base_ref=base_ref, repo_root=repo_root)
    checks.append({
        "name": "semicolon_packing",
        "passed": semi_ok,
        "details": semi_info if isinstance(semi_info, str) else "; ".join(semi_info),
    })

    # 5. Conflict Markers Check
    gov_script = os.path.join(repo_root, "tools", "verify_requirement_governance.py")
    if os.path.isfile(gov_script):
        rc, out, err = _run_cmd([sys.executable, gov_script, "--check-conflict-markers"], cwd=repo_root, timeout=120)
        checks.append({
            "name": "conflict_markers",
            "passed": rc == 0,
            "details": (out.strip().splitlines()[-1] if out.strip() else err.strip() or "checked"),
        })

        # 6. Diff-Scoped Requirement Quality Check (REQ-PRO-161 / ATT-9522, Finding C-08)
        req_files_touched = any(
            f == "docs/requirements.md" or (f.startswith("docs/requirements/") and f.endswith(".md"))
            for f in files
        )
        if req_files_touched:
            rc_q, out_q, err_q = _run_cmd(
                [sys.executable, gov_script, "--check-req-quality", "--base-ref", base_ref],
                cwd=repo_root,
                timeout=120,
            )
            q_lines = [ln.strip() for ln in (out_q + "\n" + err_q).splitlines() if ln.strip()]
            q_detail = "; ".join(q_lines[-3:]) if rc_q != 0 else (q_lines[-1] if q_lines else "checked")
            checks.append({
                "name": "requirement_quality",
                "passed": rc_q == 0,
                "details": q_detail,
            })

    # 5b. Engineering PNG Size Cap Guard (ATT-10129 / ATT-10517)
    png_ok, png_detail = check_png_size_caps(files, repo_root=repo_root)
    checks.append({
        "name": "png_size_cap",
        "passed": png_ok,
        "details": png_detail,
    })

    overall_pass = all(c["passed"] for c in checks)
    compact_py_res = {k: v for k, v in py_res.items() if k not in ("testcases", "suites")}
    result = {
        "schema_version": "2.0.0",
        "ticket_key": ticket_key,
        "risk_tier": effective_tier,
        "original_risk_tier": original_risk_tier,
        "auto_escalated_to_tier_a": auto_escalated_to_tier_a,
        "control_plane_touched": control_plane_touched,
        "control_plane_matches": list(cp_info["paths"]),
        "control_plane_reasons": list(cp_info["reasons"]),
        "jira_risk_tier": resolved_jira_tier,
        "tier_mismatch_blocked": tier_mismatch_blocked,
        "commit_sha": commit_sha,
        "integrated_commit": integrated_commit,
        "run_started_utc": run_started_utc,
        "ui_touching": ui_changed,
        "prod_or_test_changed": prod_or_test_changed,
        "android_prod_or_test_changed": android_changed,
        "python_prod_or_test_changed": python_changed,
        "run_tests": bool(run_tests),
        "reuse_junit_xmls": bool(reuse_junit_xmls),
        "skip_tests_blocked": skip_tests_blocked,
        "changed_files_count": len(files),
        "required_diff_test_classes": required_diff_classes,
        "selected_tests": selected,
        "max_android_suites": selected.get("max_android_suites"),
        "suites_capped": bool(selected.get("suites_capped", False)),
        "tier0_count": int(selected.get("tier0_count", len(selected["android_tests"]))),
        "tier1_count": int(selected.get("tier1_count", 0)),
        "tier2_selected_count": int(selected.get("tier2_selected_count", 0)),
        "deferred_direct_hub_suite_count": int(selected.get("deferred_direct_hub_suite_count", 0)),
        "deferred_transitive_suite_count": int(selected.get("deferred_transitive_suite_count", 0)),
        "direct_android_tests_count": int(selected.get("direct_android_tests_count", len(selected["android_tests"]))),
        "transitive_only_candidates_count": int(selected.get("transitive_only_candidates_count", 0)),
        "transitive_suites_capped": bool(selected.get("transitive_suites_capped", False)),
        "deferred_transitive_suites_count": int(selected.get("deferred_transitive_suites_count", 0)),
        "deferred_suites": list(selected.get("deferred_suites") or []),
        "deferred_slow_corpus_suites": list(selected.get("deferred_slow_corpus_suites") or []),
        "deferred_transitive_ui_robolectric_suites": list(selected.get("deferred_transitive_ui_robolectric_suites") or []),
        "deferred_transitive_ui_robolectric_count": int(selected.get("deferred_transitive_ui_robolectric_count", 0)),
        "include_slow_corpus": bool(include_slow_corpus),
        "full_transitive_ui": bool(full_transitive_ui),
        "deferred_wall_clock_suites": list(selected.get("deferred_wall_clock_suites") or []),
        "deferred_wall_clock_benchmarks": list(selected.get("deferred_wall_clock_benchmarks") or []),
        "deferred_wall_clock_benchmark_count": int(selected.get("deferred_wall_clock_benchmark_count", 0)),
        "defer_wall_clock_benchmarks": bool(defer_wall_clock_benchmarks),
        "android_xml_files": and_res.get("xml_files", []),
        "connected_xml_files": conn_res.get("xml_files", []),
        "python_testcases": list(py_res.get("testcases") or []),
        "python_suites": list(py_res.get("suites") or []),
        "python_test_summary": compact_py_res,
        "android_test_summary": {k: v for k, v in and_res.items() if k not in ("xml_files", "prior_failing_xml_tests")},
        "connected_android_test_summary": {k: v for k, v in conn_res.items() if k != "xml_files"} if conn_res.get("present") else None,
        "detekt_summary": detekt_res,
        "detekt_findings": detekt_res.get("findings", []),
        "detekt_infra_failure": bool(detekt_res.get("infra_failure", False)),
        "lint_summary": lint_res,
        "lint_findings": lint_res.get("findings", []) if (lint_res and not lint_res.get("passed")) else [],
        "checks": checks,
        "verdict": "PASS" if overall_pass else "FAIL",
        "failing_tests": all_failing,
        "flake_events": [],
    }
    result["flake_events"] = record_same_commit_flakes_if_passed(
        result,
        prior_failing_xml_tests=and_res.get("prior_failing_xml_tests"),
        repo_root=repo_root,
    )
    return result


def _sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _compact_junit_suites(suites):
    """
    ATT-10129 AC 2: Omit zero-valued per-suite boilerplate ('failures': 0, 'errors': 0, 'skipped': 0)
    while strictly preserving required fields ('name', 'source_xml', 'source_xml_sha256', 'tests', 'time')
    and any non-zero failure/error/skipped counts or optional metadata.
    """
    compact = []
    for s in (suites or []):
        entry = {
            "name": s.get("name"),
            "source_xml": s.get("source_xml"),
            "source_xml_sha256": s.get("source_xml_sha256"),
            "tests": int(s.get("tests", 0) or 0),
            "time": s.get("time", 0.0),
        }
        for count_key in ("failures", "errors", "skipped"):
            val = int(s.get(count_key, 0) or 0)
            if val != 0:
                entry[count_key] = val
        if s.get("suite_kind"):
            entry["suite_kind"] = s["suite_kind"]
        if s.get("parse_error"):
            entry["parse_error"] = s["parse_error"]
        compact.append(entry)
    return compact


def _derive_junit_overall_status(totals, gate_verdict=None):
    """
    ATT-10129 AC 2: Derive an explicit non-null overall_status ('PASS', 'FAIL', or 'SKIPPED')
    for junit_summary.json, including zero-test doc/audit bundles.
    """
    t = totals or {}
    if int(t.get("failures", 0) or 0) > 0 or int(t.get("errors", 0) or 0) > 0:
        return "FAIL"
    if str(gate_verdict or "").strip().upper() == "FAIL":
        return "FAIL"
    if int(t.get("tests", 0) or 0) > 0:
        return "PASS"
    return "SKIPPED"


def _encode_png_candidate(img_obj, quantize_colors=None):
    """Encode a Pillow Image into PNG bytes, optionally palette-quantized with optimize=True."""
    work = img_obj
    if quantize_colors is not None:
        if work.mode in ("RGBA", "LA") or (work.mode == "P" and "transparency" in work.info):
            work = work.convert("RGBA")
        elif work.mode != "RGB":
            work = work.convert("RGB")
        from PIL import Image
        quantize_cls = getattr(Image, "Quantize", None)
        if work.mode == "RGBA":
            q_method = quantize_cls.FASTOCTREE if quantize_cls is not None else 2
        else:
            q_method = quantize_cls.MEDIANCUT if quantize_cls is not None else 0
        work = work.quantize(colors=quantize_colors, method=q_method)
    buf = io.BytesIO()
    work.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def _same_file_path(src_path, dst_path):
    """Return True if src_path and dst_path resolve to the exact same filesystem path/file."""
    try:
        if os.path.abspath(src_path) == os.path.abspath(dst_path):
            return True
        if os.path.exists(src_path) and os.path.exists(dst_path):
            return os.path.samefile(src_path, dst_path)
    except OSError:
        pass
    return False


def is_png_cap_governed_path(path_str):
    """Return True if path_str is a PNG inside a size-capped engineering screenshot directory."""
    norm = str(path_str or "").replace("\\", "/").lstrip("./")
    if not norm.lower().endswith(".png"):
        return False
    return norm.startswith(PNG_CAP_TARGET_PREFIXES) or bool(PNG_CAP_BUNDLE_SCREENSHOT_RE.match(norm))


def check_png_size_caps(changed_files, repo_root=REPO_ROOT, max_bytes=SCREENSHOT_MAX_BYTES):
    """
    ATT-10129 / ATT-10517: Verify new or modified governed PNGs under
    docs/engineering/walkthroughs/img/, docs/engineering/emulator_sweeps/img/, and
    docs/engineering/test_evidence/tickets/*/screenshots/ obey <= max_bytes (250 KB).
    """
    governed = []
    oversized = []
    for raw_path in sorted(set(changed_files or [])):
        norm = str(raw_path or "").replace("\\", "/").lstrip("./")
        if not is_png_cap_governed_path(norm):
            continue
        full = norm if os.path.isabs(norm) else os.path.join(repo_root, norm)
        if not os.path.isfile(full):
            continue
        governed.append(norm)
        sz = os.path.getsize(full)
        if sz > max_bytes:
            oversized.append(f"{norm} ({sz / 1024:.1f} KB > {max_bytes // 1024} KB cap)")

    if oversized:
        return (
            False,
            f"Oversized PNG(s) exceed {max_bytes // 1024} KB cap: {'; '.join(oversized)}. "
            "Run: python3 tools/auto_gate.py --optimize-png <path>",
        )
    if not governed:
        return True, "0 governed PNG(s) in diff."
    return True, f"{len(governed)} governed PNG(s) within {max_bytes // 1024} KB cap."


def optimize_ticket_walkthrough_pngs(
    ticket_key,
    repo_root=REPO_ROOT,
    max_width=SCREENSHOT_MAX_WIDTH_PX,
    max_bytes=SCREENSHOT_MAX_BYTES,
):
    """Compress/downscale matching docs/engineering/walkthroughs/img/<KEY>_*.png files in-place."""
    wt_img_dir = os.path.join(repo_root, "docs", "engineering", "walkthroughs", "img")
    if not os.path.isdir(wt_img_dir):
        return []
    results = []
    prefix = f"{ticket_key}_"
    for fname in sorted(os.listdir(wt_img_dir)):
        if fname.startswith(prefix) and fname.lower().endswith(".png"):
            full = os.path.join(wt_img_dir, fname)
            if os.path.isfile(full):
                res = optimize_screenshot_png(full, full, max_width=max_width, max_bytes=max_bytes)
                res["path"] = full
                results.append(res)
    return results


def optimize_screenshot_png(
    src_path,
    dst_path,
    max_width=SCREENSHOT_MAX_WIDTH_PX,
    max_bytes=SCREENSHOT_MAX_BYTES,
):
    """
    ATT-10129 / ATT-10517 AC 1: Copy and optimize/downscale PNG screenshots into ticket evidence
    bundles or in-place under walkthroughs/img & emulator_sweeps/img.
    Downscales PNGs wider than max_width (default 720px), applies PNG optimize=True and
    palette quantization when needed to stay <= max_bytes (default 250 KB), and falls back
    cleanly to shutil.copy2 (or no-op in-place) when Pillow is unavailable or on non-image files.
    Returns dict with keys: optimized, fallback, bytes, orig_bytes, width, warnings.
    """
    dst_dir = os.path.dirname(os.path.abspath(dst_path))
    if dst_dir:
        os.makedirs(dst_dir, exist_ok=True)
    orig_bytes = os.path.getsize(src_path)
    in_place = _same_file_path(src_path, dst_path)

    if not src_path.lower().endswith(".png"):
        if not in_place:
            shutil.copy2(src_path, dst_path)
        return {
            "optimized": False,
            "fallback": True,
            "bytes": os.path.getsize(dst_path),
            "orig_bytes": orig_bytes,
            "width": None,
            "warnings": [],
        }

    try:
        from PIL import Image
    except ImportError:
        if not in_place:
            shutil.copy2(src_path, dst_path)
        warnings = []
        if orig_bytes > max_bytes:
            warnings.append(
                f"WARNING: Pillow unavailable; copied {os.path.basename(dst_path)} unoptimized "
                f"({orig_bytes / 1024:.1f} KB > {max_bytes // 1024} KB cap)."
            )
        return {
            "optimized": False,
            "fallback": True,
            "bytes": os.path.getsize(dst_path),
            "orig_bytes": orig_bytes,
            "width": None,
            "warnings": warnings,
        }

    try:
        with Image.open(src_path) as im:
            im.load()
            orig_w, orig_h = im.size
            if orig_w <= 0 or orig_h <= 0:
                raise ValueError("Invalid PNG dimensions")

            resampling_cls = getattr(Image, "Resampling", Image)
            lanczos = getattr(resampling_cls, "LANCZOS", 1)

            initial_w = min(orig_w, max_width)
            best_bytes = None
            best_width = initial_w

            def _try_candidate(width_px, q_colors):
                nonlocal best_bytes, best_width
                if width_px < orig_w:
                    new_h = max(1, round(orig_h * (width_px / orig_w)))
                    resized = im.resize((width_px, new_h), lanczos)
                else:
                    resized = im
                data = _encode_png_candidate(resized, quantize_colors=q_colors)
                if best_bytes is None or len(data) < len(best_bytes):
                    best_bytes = data
                    best_width = width_px
                return data

            # 1. Try initial width lossless optimize=True
            cand = _try_candidate(initial_w, None)
            if orig_w <= max_width and orig_bytes <= len(cand) and orig_bytes <= max_bytes:
                if not in_place:
                    shutil.copy2(src_path, dst_path)
                return {
                    "optimized": False,
                    "fallback": False,
                    "bytes": orig_bytes,
                    "orig_bytes": orig_bytes,
                    "width": orig_w,
                    "warnings": [],
                }

            chosen = cand if len(cand) <= max_bytes else None

            # 2. Try palette quantization at initial width
            if chosen is None:
                cand_q256 = _try_candidate(initial_w, 256)
                if len(cand_q256) <= max_bytes:
                    chosen = cand_q256

            # 3. Progressive readable downscale ladder if still > max_bytes
            if chosen is None:
                ladder = [w for w in SCREENSHOT_FALLBACK_WIDTHS if w < initial_w]
                for step_w in ladder:
                    cand_step = _try_candidate(step_w, 256)
                    if len(cand_step) <= max_bytes:
                        chosen = cand_step
                        break
                if chosen is None:
                    floor_w = ladder[-1] if ladder else initial_w
                    cand_q128 = _try_candidate(floor_w, 128)
                    if len(cand_q128) <= max_bytes:
                        chosen = cand_q128

            warnings = []
            if chosen is None:
                chosen = best_bytes
                if len(chosen) > max_bytes:
                    warnings.append(
                        f"WARNING: Screenshot {os.path.basename(dst_path)} remains "
                        f"{len(chosen) / 1024:.1f} KB (> {max_bytes // 1024} KB cap) "
                        f"after downscaling to {best_width}px width."
                    )

            with open(dst_path, "wb") as out_f:
                out_f.write(chosen)
            return {
                "optimized": True,
                "fallback": False,
                "bytes": len(chosen),
                "orig_bytes": orig_bytes,
                "width": best_width,
                "warnings": warnings,
            }
    except Exception:
        if not in_place:
            shutil.copy2(src_path, dst_path)
        return {
            "optimized": False,
            "fallback": True,
            "bytes": os.path.getsize(dst_path),
            "orig_bytes": orig_bytes,
            "width": None,
            "warnings": [],
        }


def migrate_legacy_xml_bundles(repo_root=REPO_ROOT, dry_run=False):
    """
    ATT-10129 AC 3: Convert legacy pre-ATT-9896 raw junit/*.xml ticket bundles into
    compact legacy_junit_summary.json files (preserving every suite's original source_xml_sha256
    and test counts), remove the raw junit/*.xml files, and update manifest.json hashes cleanly.
    """
    tickets_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets")
    if not os.path.isdir(tickets_dir):
        return {"migrated_tickets": 0, "removed_xmls": 0, "errors": []}

    migrated = 0
    removed_xmls = 0
    errors = []

    for ticket_key in sorted(os.listdir(tickets_dir)):
        bundle_dir = os.path.join(tickets_dir, ticket_key)
        junit_dir = os.path.join(bundle_dir, "junit")
        if not os.path.isdir(junit_dir):
            continue
        xml_names = sorted(f for f in os.listdir(junit_dir) if f.lower().endswith(".xml"))
        if not xml_names:
            continue
        if os.path.isfile(os.path.join(bundle_dir, "junit_summary.json")):
            errors.append(f"{ticket_key}: unexpected junit/*.xml alongside compact junit_summary.json")
            continue

        manifest_path = os.path.join(bundle_dir, "manifest.json")
        summary_path = os.path.join(bundle_dir, "evidence_summary.json")
        if not os.path.isfile(manifest_path):
            errors.append(f"{ticket_key}: missing manifest.json")
            continue

        with open(manifest_path, "r", encoding="utf-8") as mf:
            manifest = json.load(mf)
        es = {}
        if os.path.isfile(summary_path):
            with open(summary_path, "r", encoding="utf-8") as sf:
                es = json.load(sf)

        xml_paths = [os.path.join(junit_dir, fn) for fn in xml_names]
        junit_data = summarize_junit_xml_files(xml_paths)
        legacy_summary = {
            "schema_version": "1.0.0-legacy-archived",
            "ticket_key": ticket_key,
            "commit_sha": manifest.get("commit_sha") or es.get("commit_sha"),
            "run_started_utc": manifest.get("run_started_utc") or es.get("run_started_utc"),
            "overall_status": _derive_junit_overall_status(
                junit_data["totals"], gate_verdict=es.get("verdict")
            ),
            "totals": junit_data["totals"],
            "suites": _compact_junit_suites(junit_data["suites"]),
        }

        if not dry_run:
            legacy_summary_path = os.path.join(bundle_dir, "legacy_junit_summary.json")
            with open(legacy_summary_path, "w", encoding="utf-8") as lf:
                json.dump(legacy_summary, lf, separators=(",", ":"), sort_keys=True)
            legacy_sha = _sha256_file(legacy_summary_path)
            legacy_size = os.path.getsize(legacy_summary_path)

            files_map = dict(manifest.get("files") or {})
            uses_dict_entries = any(isinstance(v, dict) for v in files_map.values())
            for rel_key in list(files_map.keys()):
                if rel_key.startswith("junit/") and rel_key.lower().endswith(".xml"):
                    files_map.pop(rel_key, None)
            files_map["legacy_junit_summary.json"] = (
                {"sha256": legacy_sha, "size_bytes": legacy_size} if uses_dict_entries else legacy_sha
            )
            manifest["files"] = files_map
            if "file_count" in manifest:
                manifest["file_count"] = len(files_map)
            with open(manifest_path, "w", encoding="utf-8") as mf:
                json.dump(manifest, mf, indent=2, sort_keys=True)

            shutil.rmtree(junit_dir)

        migrated += 1
        removed_xmls += len(xml_names)

    return {"migrated_tickets": migrated, "removed_xmls": removed_xmls, "errors": errors}


def build_evidence_bundle(
    result,
    repo_root=REPO_ROOT,
    screenshots=None,
    ci_run_url=None,
    require_ui_screenshot=True,
):
    """
    ATT-9544 / ATT-9896: Produce a compact machine-generated per-ticket evidence bundle under
    docs/engineering/test_evidence/tickets/<KEY>/ containing:
      - junit_summary.json (per-suite name, tests, failures, errors, skipped, time, source XML SHA-256;
        NEVER copies raw .xml blobs into junit/)
      - UI screenshots (screenshots/) — mandatory (>= 1) when result['ui_touching'] is True
      - evidence_summary.json bound to commit_sha, run_started_utc, ci_run_url, generated_by provenance, test counts
      - manifest.json with generated_by provenance & SHA-256 hashes of every artifact in the bundle
    Returns (ok, bundle_rel_dir, messages).
    """
    ticket_key = result["ticket_key"]
    bundle_rel = os.path.join("docs", "engineering", "test_evidence", "tickets", ticket_key)
    bundle_dir = os.path.join(repo_root, bundle_rel)

    if result.get("skip_tests_blocked") or (
        result.get("run_tests") is False
        and (
            (not result.get("reuse_junit_xmls") and result.get("prod_or_test_changed"))
            or (
                result.get("reuse_junit_xmls")
                and (
                    result.get("python_prod_or_test_changed")
                    or (
                        result.get("android_prod_or_test_changed")
                        and int((result.get("android_test_summary") or {}).get("reused_xml_count") or 0) == 0
                    )
                )
            )
        )
    ):
        return False, bundle_rel, [
            "ERROR: Refusing to write evidence bundle for --skip-tests bypass "
            "when production (app/src/main/**, tools/*.py) or test code files changed without valid coverage (ATT-9896)."
        ]

    # 1. Collect screenshots before writing bundle artifacts
    shot_sources = []
    for s in (screenshots or []):
        full_s = s if os.path.isabs(s) else os.path.join(repo_root, s)
        if os.path.isfile(full_s):
            shot_sources.append(full_s)
    wt_img_dir = os.path.join(repo_root, "docs", "engineering", "walkthroughs", "img")
    if os.path.isdir(wt_img_dir):
        for fname in sorted(os.listdir(wt_img_dir)):
            if fname.startswith(f"{ticket_key}_") and fname.lower().endswith((".png", ".jpg", ".jpeg")):
                full_s = os.path.join(wt_img_dir, fname)
                if full_s not in shot_sources:
                    shot_sources.append(full_s)

    if require_ui_screenshot and result.get("ui_touching") and not shot_sources:
        return False, bundle_rel, [
            f"ERROR: UI ticket {ticket_key} requires at least one before/after screenshot in the evidence bundle (ATT-9544)."
        ]

    # ATT-10504 / Q50-05: Refuse to emit a PASS bundle when any diff-added/modified runnable
    # app/src/test/**/*Test*.kt suite is absent from junit_summary.json or has < 1 executed test.
    xml_files = result.get("android_xml_files") or []
    connected_xml_files = result.get("connected_xml_files") or []
    gate_verdict = result.get("verdict")
    vrg = _get_vrg_module()
    if "required_diff_test_classes" in result:
        required_diff_classes = list(result.get("required_diff_test_classes") or ())
    elif "changed_files" in result:
        deferred_for_check = set(result.get("deferred_wall_clock_suites") or ()) | set(result.get("deferred_suites") or ())
        required_diff_classes = vrg.discover_required_diff_test_classes(
            result.get("changed_files") or (),
            repo_root=repo_root,
            deferred_suites=deferred_for_check,
        )
    else:
        required_diff_classes = []

    if connected_xml_files:
        unit_junit_data = summarize_junit_xml_files(xml_files, suite_kind="testDebugUnitTest")
        conn_junit_data = summarize_junit_xml_files(connected_xml_files, suite_kind="connectedDebugAndroidTest")
        combined_suites = list(unit_junit_data["suites"]) + list(conn_junit_data["suites"])
        junit_data = {
            "totals": {
                "suites": len(combined_suites),
                "source_xml_count": unit_junit_data["totals"]["source_xml_count"] + conn_junit_data["totals"]["source_xml_count"],
                "tests": unit_junit_data["totals"]["tests"] + conn_junit_data["totals"]["tests"],
                "failures": unit_junit_data["totals"]["failures"] + conn_junit_data["totals"]["failures"],
                "errors": unit_junit_data["totals"]["errors"] + conn_junit_data["totals"]["errors"],
                "skipped": unit_junit_data["totals"]["skipped"] + conn_junit_data["totals"]["skipped"],
                "time_seconds": round(unit_junit_data["totals"]["time_seconds"] + conn_junit_data["totals"]["time_seconds"], 6),
            },
            "suites": combined_suites,
        }
        connected_junit_totals = conn_junit_data["totals"]
    else:
        junit_data = summarize_junit_xml_files(xml_files)
        connected_junit_totals = None

    if required_diff_classes and str(gate_verdict or "").strip().upper() == "PASS":
        cov_ok, cov_errs = vrg.verify_junit_summary_covers_diff_tests(
            {"suites": _compact_junit_suites(junit_data["suites"])},
            required_diff_classes,
        )
        if not cov_ok:
            return False, bundle_rel, ["ERROR: " + "; ".join(cov_errs)]

    if os.path.isdir(bundle_dir):
        shutil.rmtree(bundle_dir)
    os.makedirs(bundle_dir, exist_ok=True)

    copied_shots = []
    screenshot_warnings = []
    if shot_sources:
        shot_dir = os.path.join(bundle_dir, "screenshots")
        os.makedirs(shot_dir, exist_ok=True)
        for src in shot_sources:
            dst = os.path.join(shot_dir, os.path.basename(src))
            shot_res = optimize_screenshot_png(src, dst)
            for warn_msg in shot_res.get("warnings") or []:
                screenshot_warnings.append(warn_msg)
                print(warn_msg, file=sys.stderr)
            copied_shots.append(os.path.relpath(dst, bundle_dir).replace(os.sep, "/"))

    # 2. Summarize JUnit XML files into compact junit_summary.json (never copying raw XML blobs)
    provenance = get_tool_provenance()
    android_test_summary_file = None
    if connected_xml_files:
        android_test_junit_summary = {
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "commit_sha": result.get("commit_sha"),
            "run_started_utc": result.get("run_started_utc"),
            "generated_by": provenance,
            "overall_status": _derive_junit_overall_status(connected_junit_totals, gate_verdict=gate_verdict),
            "totals": connected_junit_totals,
            "suites": _compact_junit_suites(conn_junit_data["suites"]),
        }
        android_test_summary_path = os.path.join(bundle_dir, "android_test_junit_summary.json")
        with open(android_test_summary_path, "w", encoding="utf-8") as af:
            json.dump(android_test_junit_summary, af, separators=(",", ":"), sort_keys=True)
        android_test_summary_file = "android_test_junit_summary.json"

    junit_overall_status = _derive_junit_overall_status(junit_data["totals"], gate_verdict=gate_verdict)
    junit_summary = {
        "schema_version": "2.0.0",
        "ticket_key": ticket_key,
        "commit_sha": result.get("commit_sha"),
        "run_started_utc": result.get("run_started_utc"),
        "generated_by": provenance,
        "overall_status": junit_overall_status,
        "totals": junit_data["totals"],
        "suites": _compact_junit_suites(junit_data["suites"]),
    }
    if android_test_summary_file:
        junit_summary["android_test_junit_summary_file"] = android_test_summary_file
        junit_summary["connected_totals"] = connected_junit_totals
    junit_summary_path = os.path.join(bundle_dir, "junit_summary.json")
    with open(junit_summary_path, "w", encoding="utf-8") as f:
        json.dump(junit_summary, f, separators=(",", ":"), sort_keys=True)

    # 2b. Emit structured python_junit_summary.json whenever Python tests ran (ATT-10106 / Q49-04)
    py_summary_in = dict(result.get("python_test_summary") or {})
    py_testcases = list(result.get("python_testcases") or py_summary_in.get("testcases") or [])
    py_suites = list(result.get("python_suites") or py_summary_in.get("suites") or [])
    py_ran = int(py_summary_in.get("ran") or 0)
    python_summary_file = None
    python_totals = None
    if py_testcases or py_ran > 0:
        if py_testcases:
            p_passed = sum(1 for tc in py_testcases if tc.get("status") == "PASS")
            p_fail = sum(1 for tc in py_testcases if tc.get("status") == "FAIL")
            p_err = sum(1 for tc in py_testcases if tc.get("status") == "ERROR")
            p_skip = sum(1 for tc in py_testcases if tc.get("status") == "SKIP")
            p_time = round(sum(float(tc.get("duration_s", 0.0) or 0.0) for tc in py_testcases), 6)
            if not py_suites:
                by_src = {}
                for tc in py_testcases:
                    src = tc.get("source_file") or tc.get("classname") or "python"
                    sb = by_src.setdefault(src, {"source_file": src, "tests": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time_seconds": 0.0})
                    sb["tests"] += 1
                    st = tc.get("status")
                    if st == "PASS":
                        sb["passed"] += 1
                    elif st == "FAIL":
                        sb["failures"] += 1
                    elif st == "ERROR":
                        sb["errors"] += 1
                    elif st == "SKIP":
                        sb["skipped"] += 1
                    sb["time_seconds"] = round(sb["time_seconds"] + float(tc.get("duration_s", 0.0) or 0.0), 6)
                py_suites = [by_src[k] for k in sorted(by_src.keys())]
            python_totals = {
                "suites": len(py_suites),
                "tests": len(py_testcases),
                "passed": p_passed,
                "failures": p_fail,
                "errors": p_err,
                "skipped": p_skip,
                "time_seconds": p_time,
            }
        else:
            python_totals = {
                "suites": len(py_suites),
                "tests": py_ran,
                "passed": int(py_summary_in.get("passed_count", py_ran if py_summary_in.get("passed") else 0) or 0),
                "failures": int(py_summary_in.get("failures", 0) or 0),
                "errors": int(py_summary_in.get("errors", 0) or 0),
                "skipped": int(py_summary_in.get("skipped", 0) or 0),
                "time_seconds": float(py_summary_in.get("time_seconds", 0.0) or 0.0),
            }
        python_junit_summary = {
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "commit_sha": result.get("commit_sha"),
            "run_started_utc": result.get("run_started_utc"),
            "generated_by": provenance,
            "overall_status": _derive_junit_overall_status(python_totals, gate_verdict=gate_verdict),
            "totals": python_totals,
            "suites": py_suites,
            "testcases": py_testcases,
        }
        python_summary_path = os.path.join(bundle_dir, "python_junit_summary.json")
        with open(python_summary_path, "w", encoding="utf-8") as pf:
            json.dump(python_junit_summary, pf, separators=(",", ":"), sort_keys=True)
        python_summary_file = "python_junit_summary.json"

    # 3. Write evidence_summary.json bound to commit SHA, run timestamp, and tool provenance
    resolved_ci = ci_run_url
    if not resolved_ci and os.environ.get("GITHUB_SERVER_URL") and os.environ.get("GITHUB_REPOSITORY") and os.environ.get("GITHUB_RUN_ID"):
        resolved_ci = f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"

    compact_py_summary = {k: v for k, v in py_summary_in.items() if k not in ("testcases", "suites")}
    overall_bundle_status = "PASS" if str(gate_verdict or "").strip().upper() == "PASS" else "FAIL"
    resolved_integrated = result.get("integrated_commit")
    if resolved_integrated is None:
        resolved_integrated = resolve_integrated_commit_for_head(repo_root, commit_sha=result.get("commit_sha"))
    summary = {
        "schema_version": "2.0.0",
        "ticket_key": ticket_key,
        "risk_tier": result.get("risk_tier"),
        "commit_sha": result.get("commit_sha"),
        "run_started_utc": result.get("run_started_utc"),
        "ci_run_url": resolved_ci,
        "generated_by": provenance,
        "verdict": gate_verdict,
        "overall_status": overall_bundle_status,
        "ui_touching": bool(result.get("ui_touching")),
        "run_tests": bool(result["run_tests"]) if "run_tests" in result else True,
        "reuse_junit_xmls": bool(result.get("reuse_junit_xmls", False)),
        "max_android_suites": result.get("max_android_suites"),
        "suites_capped": bool(result.get("suites_capped", False)),
        "tier0_count": int(result.get("tier0_count", 0)),
        "tier1_count": int(result.get("tier1_count", 0)),
        "tier2_selected_count": int(result.get("tier2_selected_count", 0)),
        "deferred_direct_hub_suite_count": int(result.get("deferred_direct_hub_suite_count", 0)),
        "deferred_transitive_suite_count": int(result.get("deferred_transitive_suite_count", 0)),
        "direct_android_tests_count": int(result.get("direct_android_tests_count", 0)),
        "transitive_only_candidates_count": int(result.get("transitive_only_candidates_count", 0)),
        "transitive_suites_capped": bool(result.get("transitive_suites_capped", False)),
        "deferred_transitive_suites_count": int(result.get("deferred_transitive_suites_count", 0)),
        "deferred_suites": list(result.get("deferred_suites") or []),
        "deferred_slow_corpus_suites": list(result.get("deferred_slow_corpus_suites") or []),
        "deferred_transitive_ui_robolectric_suites": list(result.get("deferred_transitive_ui_robolectric_suites") or []),
        "deferred_transitive_ui_robolectric_count": int(result.get("deferred_transitive_ui_robolectric_count", 0)),
        "include_slow_corpus": bool(result.get("include_slow_corpus", False)),
        "full_transitive_ui": bool(result.get("full_transitive_ui", False)),
        "deferred_wall_clock_suites": list(result.get("deferred_wall_clock_suites") or []),
        "deferred_wall_clock_benchmarks": list(result.get("deferred_wall_clock_benchmarks") or []),
        "deferred_wall_clock_benchmark_count": int(result.get("deferred_wall_clock_benchmark_count", 0)),
        "defer_wall_clock_benchmarks": bool(result.get("defer_wall_clock_benchmarks", True)),
        "prod_or_test_changed": bool(result.get("prod_or_test_changed", False)),
        "android_prod_or_test_changed": bool(result.get("android_prod_or_test_changed", False)),
        "python_prod_or_test_changed": bool(result.get("python_prod_or_test_changed", False)),
        "junit_xml_files": [],
        "junit_summary_file": "junit_summary.json",
        "junit_totals": junit_data["totals"],
        "android_test_junit_summary_file": android_test_summary_file,
        "connected_junit_totals": connected_junit_totals,
        "connected_android_test_summary": result.get("connected_android_test_summary"),
        "python_junit_summary_file": python_summary_file,
        "python_totals": python_totals,
        "screenshots": copied_shots,
        "android_test_summary": result.get("android_test_summary"),
        "python_test_summary": compact_py_summary,
        "detekt_summary": result.get("detekt_summary"),
        "checks": result.get("checks"),
    }
    if resolved_integrated:
        summary["integrated_commit"] = resolved_integrated
    if result.get("control_plane_touched") or result.get("auto_escalated_to_tier_a"):
        if result.get("original_risk_tier"):
            summary["original_risk_tier"] = result.get("original_risk_tier")
        if result.get("auto_escalated_to_tier_a"):
            summary["auto_escalated_to_tier_a"] = True
        if result.get("control_plane_matches"):
            summary["control_plane_matches"] = list(result.get("control_plane_matches"))
    # ATT-10510 / Q50-12: Record producing actor's agentapi / env model provenance when available
    actor_meta = _resolve_actor_provenance_for_bundle(result)
    for k_meta in ("author_model", "author_vendor", "author_plan_model", "author_conv_id"):
        if actor_meta.get(k_meta):
            summary[k_meta] = actor_meta[k_meta]

    summary_path = os.path.join(bundle_dir, "evidence_summary.json")
    with open(summary_path, "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=2, sort_keys=True)

    # 4. Write SHA-256 manifest.json over all artifacts in bundle_dir
    file_hashes = {}
    for dirpath, _, filenames in os.walk(bundle_dir):
        for fname in sorted(filenames):
            if fname == "manifest.json":
                continue
            full = os.path.join(dirpath, fname)
            rel = os.path.relpath(full, bundle_dir).replace(os.sep, "/")
            file_hashes[rel] = _sha256_file(full)

    manifest = {
        "schema_version": "2.0.0",
        "ticket_key": ticket_key,
        "commit_sha": result.get("commit_sha"),
        "run_started_utc": result.get("run_started_utc"),
        "ci_run_url": resolved_ci,
        "generated_by": provenance,
        "files": file_hashes,
    }
    if resolved_integrated:
        manifest["integrated_commit"] = resolved_integrated
    manifest_path = os.path.join(bundle_dir, "manifest.json")
    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2, sort_keys=True)

    py_note = (
        f"; python_junit_summary.json: {python_totals['suites']} suite(s), {python_totals['tests']} test(s)"
        if python_summary_file and python_totals
        else ""
    )
    conn_note = (
        f"; android_test_junit_summary.json: {connected_junit_totals['suites']} suite(s), {connected_junit_totals['tests']} test(s)"
        if android_test_summary_file and connected_junit_totals
        else ""
    )
    out_messages = [
        f"Evidence bundle written to {bundle_rel} "
        f"(junit_summary.json: {junit_data['totals']['suites']} suite(s), {junit_data['totals']['tests']} test(s)"
        f"{conn_note}{py_note}; {len(copied_shots)} screenshot(s), {len(file_hashes)} hashed files)."
    ]
    out_messages.extend(screenshot_warnings)
    return True, bundle_rel, out_messages


def render_gate_report_markdown(result, bundle_rel_dir=None):
    """Render strictly machine-generated structured Jira/Markdown gate report (no agent prose)."""
    marker = f"[auto-gate:{result['ticket_key']}:{result['commit_sha'][:8]}:{result['verdict']}]"
    lines = [
        f"### Automated Gate Report — {result['ticket_key']} ({result['risk_tier']}) — **{result['verdict']}**",
        f"Marker: `{marker}` | Commit: `{result['commit_sha'][:12]}` | Run UTC: `{result['run_started_utc']}`",
        "",
        "| Check | Status | Details |",
        "| :--- | :---: | :--- |",
    ]
    for c in result["checks"]:
        st = "PASS" if c["passed"] else "FAIL"
        lines.append(f"| `{c['name']}` | **{st}** | {c['details']} |")
    if result.get("failing_tests"):
        lines.append("")
        lines.append(f"**Failing Test(s)**: {', '.join(f'`{t}`' for t in result['failing_tests'])}")
    if result.get("detekt_findings"):
        lines.append("")
        lines.append("**Detekt Violation(s)**:")
        for finding in result["detekt_findings"]:
            lines.append(f"- `{finding}`")
    detekt_summary = result.get("detekt_summary") or {}
    if detekt_summary.get("infra_failure") or result.get("detekt_infra_failure"):
        lines.append("")
        reason = detekt_summary.get("infra_reason") or "infra_failure"
        diag = detekt_summary.get("infra_diagnostics") or detekt_summary.get("details") or ""
        lines.append(f"**Detekt Infra Failure (`{reason}` — not a Detekt code violation)**: `{diag}`")
    if result.get("lint_findings"):
        lines.append("")
        lines.append("**Android Lint Error(s)**:")
        for finding in result["lint_findings"]:
            lines.append(f"- `{finding}`")
    if result.get("flake_events"):
        lines.append("")
        flake_ids = ", ".join(f"`{ev['test_id']}` ({ev['transition']})" for ev in result["flake_events"])
        lines.append(
            f"**Flake Notice (non-blocking, logged to `{FLAKE_REGISTER_REL_PATH}`)**: {flake_ids}"
        )
    if result.get("suites_capped") or result.get("transitive_suites_capped"):
        lines.append("")
        label = "Transitive Hub Fan-Out Cap" if result.get("transitive_suites_capped") else "Tiered Hub Fan-Out Cap"
        deferred_trans = result.get("deferred_transitive_suite_count", result.get("deferred_transitive_suites_count", 0))
        lines.append(
            f"**{label}**: Capped selected Android suites at `max({result.get('max_android_suites')}, tier0)` "
            f"(`tier0={result.get('tier0_count', 0)}`, `tier1={result.get('tier1_count', 0)}`, "
            f"`tier2_selected={result.get('tier2_selected_count', 0)}`; "
            f"`{result.get('deferred_direct_hub_suite_count', 0)}` direct/hub suite(s) and "
            f"`{deferred_trans}` transitive suite(s) deferred to Lean Tier-2 / Weekly Full Suite)."
        )
    if result.get("deferred_wall_clock_benchmarks"):
        lines.append("")
        bench_items = ", ".join(f"`{b}`" for b in result["deferred_wall_clock_benchmarks"])
        lines.append(
            f"**Wall-Clock NFR Benchmark Deferral (ATT-10404)**: Deferred {bench_items} from "
            "concurrent per-ticket fan-out to isolated Ceremony 2 Lean Tier-2 / Weekly Full Suite."
        )
    if result.get("deferred_slow_corpus_suites"):
        slow_items = ", ".join(f"`{s}`" for s in result["deferred_slow_corpus_suites"])
        lines.extend(["", f"**Slow-Corpus Replay Deferral (ATT-11087)**: Deferred {slow_items} to Daily Tier-2 / Weekly (`--include-slow-corpus` to run per-ticket)."])
    if result.get("deferred_transitive_ui_robolectric_count"):
        lines.extend(["", f"**Non-UI Transitive UI Robolectric Cap (ATT-11087)**: Deferred `{result['deferred_transitive_ui_robolectric_count']}` transitive `ui/**` Robolectric suite(s) on pure non-UI diff (`--full-transitive-ui` to include)."])
    if bundle_rel_dir:
        lines.append(f"**Evidence Bundle**: `{bundle_rel_dir}`")
    return "\n".join(lines)


def _resolve_actor_provenance_for_bundle(result=None):
    """Best-effort resolution of the active actor's model/vendor/conv_id for evidence bundles and Jira comments."""
    res_dict = result if isinstance(result, dict) else {}
    out = {}
    explicit_model = (
        str(res_dict.get("author_model") or "").strip()
        or (os.environ.get("AGENT_MODEL") or "").strip()
        or (os.environ.get("ATT_AGENT_MODEL") or "").strip()
    )
    if explicit_model and explicit_model.lower() not in ("none", "null", "unspecified"):
        out["author_model"] = explicit_model
    try:
        tools_dir = os.path.dirname(os.path.abspath(__file__))
        if tools_dir not in sys.path:
            sys.path.insert(0, tools_dir)
        import jira_util
        if hasattr(jira_util, "resolve_actor_agentapi_metadata"):
            meta = jira_util.resolve_actor_agentapi_metadata() or {}
            if not out.get("author_model") and meta.get("model"):
                out["author_model"] = meta["model"]
            if meta.get("vendor"):
                out["author_vendor"] = meta["vendor"]
            elif out.get("author_model") and hasattr(jira_util, "infer_vendor_for_model"):
                v_inf = jira_util.infer_vendor_for_model(out["author_model"])
                if v_inf:
                    out["author_vendor"] = v_inf
            if meta.get("plan_model"):
                out["author_plan_model"] = meta["plan_model"]
            if meta.get("conv_id"):
                out["author_conv_id"] = meta["conv_id"]
    except Exception:
        pass
    return out


def advance_jira_after_auto_gate(result, bundle_rel_dir=None, role="agent1", repo_root=None):
    """Post structured gate table to Jira, auto-escalate control-plane tickets to tier-a, and advance Tier B/C (or auto-escalated) to Final Review (Agent) on PASS."""
    if result.get("skip_tests_blocked") or result.get("tier_mismatch_blocked"):
        return False
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    if (result.get("auto_escalated_to_tier_a") or result.get("control_plane_touched")) and result.get("jira_risk_tier") != "tier-a":
        reasons = result.get("control_plane_reasons") or result.get("control_plane_matches") or ["control-plane path"]
        esc_reason = (
            f"ATT-10509 auto-classification: diff touches gate/governance control-plane path(s) "
            f"({', '.join(reasons)}); escalated to tier-a for second-vendor Stage 6 Cold Review."
        )
        set_kwargs = {"reason": esc_reason, "role": role}
        if repo_root is not None:
            set_kwargs["repo_root"] = repo_root
        jira_util.set_risk_tier(result["ticket_key"], "tier-a", **set_kwargs)
        result["jira_risk_tier"] = "tier-a"

    report = render_gate_report_markdown(result, bundle_rel_dir=bundle_rel_dir)
    if role == "agent1":
        actor_meta = _resolve_actor_provenance_for_bundle(result)
        if actor_meta.get("author_model"):
            prov_parts = [f"role={role}", f"model={actor_meta['author_model']}"]
            if actor_meta.get("author_vendor"):
                prov_parts.append(f"vendor={actor_meta['author_vendor']}")
            if actor_meta.get("author_conv_id"):
                prov_parts.append(f"conv_id={actor_meta['author_conv_id']}")
            if actor_meta.get("author_plan_model"):
                prov_parts.append(f"plan_model={actor_meta['author_plan_model']}")
            report = f"{report}\n[ACTOR-PROVENANCE {' '.join(prov_parts)}]"
    jira_util.add_comment(result["ticket_key"], report, role=role)
    if result["verdict"] == "PASS" and (
        result["risk_tier"] in ("tier-b", "tier-c") or result.get("auto_escalated_to_tier_a")
    ):
        jira_util.transition_issue(result["ticket_key"], "final review (agent)", role=role, inject_context=False)
        print(f"AUTO_GATE_ADVANCED: {result['ticket_key']} ({result['risk_tier']}) passed automated gates and moved to 'Final Review (Agent)'.")
        return True
    return False


def main(argv=None):
    parser = argparse.ArgumentParser(description="Run Lean AAA v2 automated quality gates & evidence bundler (ATT-9543, ATT-9544).")
    parser.add_argument("--ticket", required=False, default=None, help="Jira ticket key (e.g. ATT-9543)")
    parser.add_argument(
        "--optimize-png",
        nargs="+",
        default=None,
        help="Compress/downscale PNG file(s) or directories in-place to <= 720px & <= 250 KB (ATT-10129 / ATT-10517)",
    )
    parser.add_argument("--tier", default="tier-b", choices=("tier-a", "tier-b", "tier-c"), help="Ticket risk tier")
    parser.add_argument("--base-ref", default="develop", help="Git base ref for changed-file discovery")
    parser.add_argument("--skip-tests", action="store_true", help="Skip test execution (lint-only dry run)")
    parser.add_argument("--skip-detekt", action="store_true", help="Skip diff-scoped Detekt verification (ATT-9845)")
    parser.add_argument("--lint", action="store_true", help="Run Android Lint (:app:lintDebug) ingress check when Android sources/resources/config changed (ATT-10125)")
    parser.add_argument(
        "--batch-size",
        type=int,
        default=DEFAULT_BATCH_SIZE,
        help=f"Maximum Android test classes per ./gradlew invocation (default: {DEFAULT_BATCH_SIZE})",
    )
    parser.add_argument(
        "--cmd-timeout",
        type=int,
        default=None,
        help=(
            f"Per-batch Android Gradle command timeout in seconds (default: {DEFAULT_ANDROID_BATCH_TIMEOUT_SEC}; "
            f"ISOLATED_HEAVY_SUITES enforce >= {ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC}s or ${ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV})"
        ),
    )
    parser.add_argument(
        "--reuse-junit-xmls",
        action="store_true",
        help="Reuse fresh passing JUnit XMLs from per-ticket/SHA cache (~/.cache/att_auto_gate_xmls/) or local test-results",
    )
    parser.add_argument(
        "--junit-cache-dir",
        default=None,
        help=f"Override persistent per-ticket/SHA JUnit XML cache root (default: {DEFAULT_JUNIT_CACHE_DIR} or ${JUNIT_CACHE_DIR_ENV})",
    )
    parser.add_argument(
        "--junit-cache-max-entries",
        type=int,
        default=None,
        help=f"Max <KEY>/<SHORT_SHA> entries retained in persistent JUnit XML cache (default: {DEFAULT_JUNIT_CACHE_MAX_ENTRIES} or ${JUNIT_CACHE_MAX_ENTRIES_ENV})",
    )
    parser.add_argument(
        "--max-dependent-suites",
        type=int,
        default=None,
        help="Optional safety ceiling on selected Android test suites (fails loudly if exceeded)",
    )
    parser.add_argument(
        "--max-android-suites",
        type=int,
        default=None,
        help=f"Cap Tier 1/Tier 2 Android test suite expansion at max(N, len(tier0)) total suites (default: {MAX_ANDROID_SUITES_PER_TICKET}; 0 = unbounded)",
    )
    parser.add_argument(
        "--no-suite-cap",
        action="store_true",
        help="Disable the 80-suite tiered hub & transitive fan-out cap (unbounded)",
    )
    parser.add_argument(
        "--include-wall-clock-benchmarks",
        action="store_true",
        help="Run deferred wall-clock NFR benchmarks even during fan-out selection (ATT-10404)",
    )
    parser.add_argument("--include-slow-corpus", action="store_true", help="Include OfflineTelemetryCorpusSlowReplayTest during per-ticket odometry/replay selection (ATT-11087)")
    parser.add_argument("--full-transitive-ui", action="store_true", help="Include transitive ui/** Robolectric suites even on pure non-UI diffs (ATT-11087)")
    parser.add_argument("--write-bundle", action="store_true", help="Generate docs/engineering/test_evidence/tickets/<KEY>/ bundle with SHA-256 manifest (ATT-9544)")
    parser.add_argument(
        "--android-test-results-dir",
        default=None,
        help="Optional directory containing connectedDebugAndroidTest JUnit XMLs (defaults to auto-discovering fresh app/build/outputs/androidTest-results/connected/**.xml)",
    )
    parser.add_argument("--screenshot", action="append", default=[], help="Path to before/after UI screenshot to include in bundle (repeatable)")
    parser.add_argument("--ci-url", default=None, help="Optional CI run URL to record in evidence bundle")
    parser.add_argument("--advance-jira", action="store_true", help="Post structured gate report to Jira and advance Tier B/C to Final Review (Agent) on PASS")
    parser.add_argument("--as", dest="role", default="agent1", help="Jira actor role")
    parser.add_argument("--json", action="store_true", help="Output JSON verdict")
    args = parser.parse_args(argv)

    if args.optimize_png:
        targets = []
        for raw_p in args.optimize_png:
            abs_p = raw_p if os.path.isabs(raw_p) else os.path.join(REPO_ROOT, raw_p)
            if os.path.isdir(abs_p):
                for dp, _, fns in os.walk(abs_p):
                    for fn in sorted(fns):
                        if fn.lower().endswith(".png"):
                            targets.append(os.path.join(dp, fn))
            elif os.path.isfile(abs_p):
                targets.append(abs_p)
            else:
                print(f"ERROR: PNG target not found: {raw_p}", file=sys.stderr)
                return 1
        any_warn = False
        for tp in sorted(set(targets)):
            res = optimize_screenshot_png(tp, tp)
            rel_tp = os.path.relpath(tp, REPO_ROOT)
            print(f"PNG {rel_tp}: {res['orig_bytes']} -> {res['bytes']} bytes (optimized={res['optimized']})")
            for w in res.get("warnings") or []:
                print(w, file=sys.stderr)
                any_warn = True
        return 0 if not any_warn else 0

    if not args.ticket:
        parser.error("the following arguments are required: --ticket (unless --optimize-png is specified)")

    if args.batch_size < 1:
        parser.error("--batch-size must be >= 1")
    if args.cmd_timeout is not None and args.cmd_timeout < 1:
        parser.error("--cmd-timeout must be >= 1")
    if args.max_dependent_suites is not None and args.max_dependent_suites < 1:
        parser.error("--max-dependent-suites must be >= 1")
    if args.max_android_suites is not None and args.max_android_suites < 0:
        parser.error("--max-android-suites must be >= 0")
    if args.junit_cache_max_entries is not None and args.junit_cache_max_entries < 1:
        parser.error("--junit-cache-max-entries must be >= 1")

    gate_kwargs = dict(
        ticket_key=args.ticket,
        tier=args.tier,
        repo_root=REPO_ROOT,
        base_ref=args.base_ref,
        run_tests=not args.skip_tests,
        batch_size=args.batch_size,
        reuse_junit_xmls=args.reuse_junit_xmls,
        max_dependent_suites=args.max_dependent_suites,
    )
    if args.no_suite_cap:
        gate_kwargs["max_android_suites"] = 0
    elif args.max_android_suites is not None:
        gate_kwargs["max_android_suites"] = args.max_android_suites
    if args.include_wall_clock_benchmarks:
        gate_kwargs["defer_wall_clock_benchmarks"] = False
    if args.include_slow_corpus:
        gate_kwargs["include_slow_corpus"] = True
    if args.full_transitive_ui:
        gate_kwargs["full_transitive_ui"] = True
    if args.skip_detekt:
        gate_kwargs["run_detekt"] = False
    if args.lint:
        gate_kwargs["run_lint"] = True
    if args.write_bundle:
        optimize_ticket_walkthrough_pngs(args.ticket, repo_root=REPO_ROOT)
        gate_kwargs["write_bundle"] = True
    if args.advance_jira:
        gate_kwargs["advance_jira"] = True
        if args.role != "agent1":
            gate_kwargs["role"] = args.role
    elif args.role != "agent1":
        gate_kwargs["role"] = args.role
    if args.android_test_results_dir:
        gate_kwargs["android_test_results_dir"] = args.android_test_results_dir
    if args.junit_cache_dir is not None:
        gate_kwargs["junit_cache_dir"] = args.junit_cache_dir
    if args.junit_cache_max_entries is not None:
        gate_kwargs["junit_cache_max_entries"] = args.junit_cache_max_entries
    if args.cmd_timeout is not None:
        gate_kwargs["cmd_timeout"] = args.cmd_timeout
    result = run_automated_gates(**gate_kwargs)
    bundle_rel = None
    if args.write_bundle:
        b_ok, bundle_rel, b_msgs = build_evidence_bundle(
            result, repo_root=REPO_ROOT, screenshots=args.screenshot, ci_run_url=args.ci_url
        )
        result["checks"].append({"name": "evidence_bundle", "passed": b_ok, "details": "; ".join(b_msgs)})
        if not b_ok:
            result["verdict"] = "FAIL"
    if args.advance_jira and not result.get("skip_tests_blocked") and not result.get("tier_mismatch_blocked"):
        advance_jira_after_auto_gate(result, bundle_rel_dir=bundle_rel, role=args.role, repo_root=REPO_ROOT)

    if result.get("flake_events"):
        flake_names = ", ".join(ev["test_id"] for ev in result["flake_events"])
        print(
            f"FLAKE_NOTICE: Logged {len(result['flake_events'])} same-commit FAIL->PASS flake(s) "
            f"to {FLAKE_REGISTER_REL_PATH}: {flake_names}",
            file=sys.stderr,
        )
    if args.json:
        print(json.dumps(result, indent=2, sort_keys=True))
    else:
        print(render_gate_report_markdown(result, bundle_rel_dir=bundle_rel))
    return 0 if result["verdict"] == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
