#!/usr/bin/env python3
"""
tools/baseline_manager.py
ASPICE SUP.8 (BP5/BP6/BP7) / REQ-PRO-119 / TST-PRO-119

Manages immutable annotated baseline tags, deterministic baseline content manifests
(docs/releases/<baseline>/manifest.md), and dry-run-by-default branch/tag hygiene audits.
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unicodedata
import zipfile
from typing import Any, Callable, Dict, List, Optional, Tuple


PROTECTED_BRANCHES = frozenset({"master", "develop", "HEAD"})
_SWEEP_REPORT_FILENAME_RE = re.compile(r"^\d{4}-\d{2}-\d{2}_sweep\.md$")
_SWEEP_VERDICT_RE = re.compile(r"\*\*Verdict\*\*:\s*`?([A-Za-z0-9_-]+)`?")
_SWEEP_ROW_VERDICT_RE = re.compile(r"\|\s*`(PASS|FAIL)`\s*\|")
DEFAULT_MAX_ARCHIVED_APKS = 10
DEFAULT_MAX_ARCHIVED_BETA_BUNDLES = 10
REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
DEFAULT_TIER2_STATE_FILENAME = "tier2_state.json"
TIER2_STATE_ENV_VAR = "ATT_TIER2_STATE_FILE"
_WEEKLY_HYPHEN_STEM_RE = re.compile(r"^(weekly_\d{4})-(KW\d{2})$", re.IGNORECASE)
_ARCHIVE_APK_FILENAME_RE = re.compile(r"^aTrainingTracker-.+\.apk$")
_BETA_BUMP_COMMIT_RE = re.compile(r"^(?:chore\((?:beta|baseline)\)|ATT-\d+):\s*bump\s+versionCode\b", re.IGNORECASE)
_BETA_NOISE_COMMIT_RE = re.compile(
    r"^(?:(?:chore|wip)(?:\s*\([^)\r\n]*\))?\s*!?:|ATT-\d+:\s*bump\s+versionCode\b|Merge\b)",
    re.IGNORECASE,
)
_BETA_INTERNAL_SUBJECT_RE = re.compile(
    r"(?:^(?:ATT-\d+\s*:\s*)?(?:[GQC]\d{2}-\d+|Process-Escape\b|Weekly\s+(?:Dual-Vendor|Second-Vendor|Full\s+Test\s+Suite|Read-Only\s+Reddit|Emulator|QA|ASPICE)\b|Play\s+Store\s+Open\s+Testing\s+Release\b|Review\s*&\s*Retro\b|Wochen\s+Review\b))|"
    r"\b(?:aspice|method_scorecard|verify_requirement_governance|baseline_manager|jira_util|auto_gate|flake_register|post_hoc_claude|po_weekly_session|pack-sprint|Q1-Q5|ratchet\s+baseline|SourceTextReadingAuditContractTest|UiReflectionOnlyTestAuditContractTest)\b",
    re.IGNORECASE,
)
_BETA_INTERNAL_ONLY_PREFIXES = ("tools/", "device_testing/", "docs/", ".agents/", ".github/", "scripts/", ".githooks/")
_BETA_JIRA_PREFIX_RE = re.compile(r"^(?:ATT-\d+\s*:\s*)+", re.IGNORECASE)
_BETA_AUDIT_CODE_PREFIX_RE = re.compile(r"^(?:[GQC]\d{2}-\d+(?:/[GQC]\d{2}-\d+)*\s*:\s*)+", re.IGNORECASE)
_BETA_TRAILING_REF_RE = re.compile(r"\s*\((?:(?:ATT-\d+|[GQC]\d{2}-\d+|KW\d+)(?:[,/\s-]+(?:ATT-\d+|[GQC]\d{2}-\d+|KW\d+))*)\)\s*$", re.IGNORECASE)
_BETA_SIG_ENTRY_RE = re.compile(r"^META-INF/ATRAININ\.(RSA|SF)$", re.IGNORECASE)
_VERSION_CODE_RE = re.compile(r"(versionCode\s*=\s*)(\d+)")
TIER2_MODE_MERGE_SAFETY = "merge-safety"
TIER2_MODE_DAILY = "daily"
TIER2_MODE_LABEL_MERGE_SAFETY = "Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)"
TIER2_MODE_LABEL_DAILY = "Daily Tier-2 Gate"
TIER2_MODE_LABEL_DAILY_ROLLOVER = "Daily Tier-2 Gate (Rollover after skipped 02_Spät)"
DEFAULT_DAILY_TIER2_MAX_AGE_HOURS = 24.0
REMOTE_SYNC_LAG_THRESHOLD = 50
_SCHICHT_02_SPAET_RE = re.compile(r"(?:^|[/_-])02_sp(?:ä|ae?)t(?:$|[/_-])", re.IGNORECASE)
_STRINGS_XML_RE = re.compile(r"(?:^|/)values[^/]*/strings[^/]*\.xml$")
_ATT_KEY_RE = re.compile(r"\bATT-\d+\b")
RELEASE_APPROVAL_SCHEMA_VERSION = "1.0"
DEFAULT_CUTLINE_KEY = "ATT-5314"
PO_APPROVED_SPRINT_ID, PO_ACCEPTANCE_SPRINT_ID, PO_SYSTEMTEST_SPRINT_ID = 447, 453, 454
PROTECTED_PO_SPRINT_IDS = frozenset({447, 453, 454})
ALLOWED_APPROVAL_DECISIONS = frozenset({"APPROVED", "REJECTED"})
MIN_APPROVAL_RATIONALE_LEN = 15
OPEN_RELEASE_SCOPE_JQL = "project = ATT AND issuetype not in subTaskIssueTypes() AND issuetype != Epic AND status != Erledigt ORDER BY rank ASC"
OPEN_RELEASE_SCOPE_FIELDS = ["summary", "status", "issuetype", "priority", "labels", "customfield_10016", "customfield_10020", "customfield_10206"]
_APPROVAL_APPROVER_BLOCKLIST_RE = re.compile(r"(?:\b(?:agent1|agent2|coordinator|ai[\s_-]*agent|gemini|claude|bot|qa|pending|tbd|todo|fixme|n/?a|placeholder|none|unknown)\b|<[^<>\n]{1,60}>|\[[^\[\]\n]{1,60}\])", re.IGNORECASE)
_APPROVAL_RATIONALE_PLACEHOLDER_RE = re.compile(r"(?:\b(?:tbd|todo|fixme|n/?a|placeholder|lorem\s+ipsum)\b|<[^<>\n]{1,60}>|\[[^\[\]\n]{1,60}\])", re.IGNORECASE)
_RELEASE_MARKER_SUMMARY_RE = re.compile(r"^--\s*Release\s+.+--$", re.IGNORECASE)
_SEPARATOR_SUMMARY_RE = re.compile(r"^[-=]{2,}.*[-=]{2,}$")
_SEVERITY_LABEL_MAP = {"severity-critical": "critical", "severity-major": "major", "severity-minor": "minor"}
_TIER_VALUES = frozenset({"tier-a", "tier-b", "tier-c"})
DEFAULT_PLAY_DEBUG_APK_REL = "app/build/outputs/apk/play/debug/app-play-debug.apk"
LEGACY_DEBUG_APK_REL = "app/build/outputs/apk/debug/app-debug.apk"
DEFAULT_PLAY_RELEASE_AAB_REL = "app/build/outputs/bundle/playRelease/app-play-release.aab"
LEGACY_RELEASE_AAB_REL = "app/build/outputs/bundle/release/app-release.aab"
DEFAULT_PLAY_RELEASE_MAPPING_REL = "app/build/outputs/mapping/playRelease/mapping.txt"
LEGACY_RELEASE_MAPPING_REL = "app/build/outputs/mapping/release/mapping.txt"
DEFAULT_OPENSOURCE_RELEASE_APK_REL = "app/build/outputs/apk/opensource/release/app-opensource-release.apk"
DEFAULT_OPENSOURCE_BUILDCONFIG_REL = "app/build/generated/source/buildConfig/opensource/release/com/atrainingtracker/BuildConfig.java"
OPENSOURCE_APPLICATION_ID = "com.atrainingtracker.opensource"
_SEMVER_RELEASE_RE = re.compile(r"^[0-9]+(\.[0-9]+){1,3}(?:-[A-Za-z0-9._-]+)?$")


def _resolve_artifact_path(
    rel_or_abs: str,
    default_rel: str,
    legacy_rel: Optional[str],
    repo_root: str,
) -> str:
    """Resolves flavor-qualified artifact path, falling back to mirrored legacy path only for defaults."""
    primary = rel_or_abs if os.path.isabs(rel_or_abs) else os.path.join(repo_root, rel_or_abs)
    if not os.path.isfile(primary) and legacy_rel and rel_or_abs == default_rel:
        legacy = os.path.join(repo_root, legacy_rel)
        if os.path.isfile(legacy):
            return legacy
    return primary


def _run_git(args: List[str], repo_root: str, check: bool = True, timeout: int = 60) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["git"] + args,
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=check,
        timeout=timeout,
    )


def _ref_exists(ref_name: str, repo_root: str) -> bool:
    res = _run_git(["rev-parse", "-q", "--verify", ref_name], repo_root, check=False)
    return res.returncode == 0


def sanitize_baseline_dirname(baseline: str) -> str:
    """Converts a baseline tag (e.g. 'sprint/2026-11-17_02_Spät' or 'V5.0.0') into a single directory name."""
    cleaned = baseline.strip().strip("/")
    return cleaned.replace("/", "_")


def get_default_apk_cache_dir() -> str:
    """Returns the default local cache directory for Schicht Abschlussstand APKs."""
    return os.path.expanduser("~/.cache/att_schicht_apks")


def get_default_beta_bundle_dir() -> str:
    """Returns the default local cache directory for staged Play Store Open Testing bundles."""
    return os.path.expanduser("~/.cache/att_beta_bundles")


def normalize_schicht_name(raw: Optional[str]) -> str:
    """
    ASCII-normalizes a Schicht name identically to app/build.gradle's normalizeSchichtName:
    replaces German umlauts/ß (ä->ae, ö->oe, ü->ue, ß->ss), strips combining marks,
    sanitizes non-[A-Za-z0-9._-] characters to '_', collapses repeated '_' and '-',
    and trims leading/trailing '-', '_', and '.'.
    """
    if raw is None:
        return ""
    s = str(raw).strip()
    if not s:
        return ""
    for src, dst in (
        ("ä", "ae"), ("Ä", "Ae"),
        ("ö", "oe"), ("Ö", "Oe"),
        ("ü", "ue"), ("Ü", "Ue"),
        ("ß", "ss"),
    ):
        s = s.replace(src, dst)
    s = unicodedata.normalize("NFD", s)
    s = "".join(ch for ch in s if unicodedata.category(ch) != "Mn")
    s = re.sub(r"[^A-Za-z0-9._-]", "_", s)
    s = re.sub(r"_+", "_", s)
    s = re.sub(r"-+", "-", s)
    return s.strip("-_.")


def _read_base_debug_version_name(repo_root: str) -> str:
    """Reads defaultConfig.versionName from app/build.gradle (fallback '5.0.0-dev')."""
    build_gradle = os.path.join(repo_root, "app", "build.gradle")
    if os.path.isfile(build_gradle):
        try:
            with open(build_gradle, "r", encoding="utf-8") as f:
                content = f.read()
            m = re.search(r'versionName\s*=\s*["\']([^"\']+)["\']', content)
            if m:
                return m.group(1).strip()
        except OSError:
            pass
    return "5.0.0-dev"


def _resolve_git_sha_pair(target_ref: Optional[str], repo_root: str) -> Tuple[str, str]:
    """Resolves (commit_sha, short_sha) for target_ref or HEAD, falling back cleanly if non-git."""
    ref = target_ref.strip() if target_ref and target_ref.strip() else "HEAD"
    full_res = _run_git(["rev-parse", "--verify", f"{ref}^{{commit}}"], repo_root, check=False)
    short_res = _run_git(["rev-parse", "--short", f"{ref}^{{commit}}"], repo_root, check=False)
    if full_res.returncode == 0 and short_res.returncode == 0:
        return full_res.stdout.strip(), short_res.stdout.strip()
    if target_ref and target_ref.strip():
        raw = target_ref.strip()
        short = raw[:8] if len(raw) > 12 else raw
        return raw, short
    return "", ""


def _sha_matches(cached_sha: Optional[str], target_sha: Optional[str]) -> bool:
    """Returns True if cached_sha and target_sha match exactly or by >=7-char hex prefix."""
    a = (cached_sha or "").strip().lower()
    b = (target_sha or "").strip().lower()
    if not a or not b:
        return False
    if a == b:
        return True
    if len(a) >= 7 and len(b) >= 7:
        return a.startswith(b) or b.startswith(a)
    return False


def _detect_attached_physical_serials(adb_bin: str = "adb") -> List[str]:
    """Returns serials of connected physical Android devices (skipping emulator-*)."""
    try:
        res = subprocess.run([adb_bin, "devices"], capture_output=True, text=True, check=False, timeout=10)
    except (OSError, subprocess.TimeoutExpired):
        return []
    if res.returncode != 0:
        return []
    serials: List[str] = []
    for line in res.stdout.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("List of devices") or stripped.startswith("*"):
            continue
        parts = stripped.split()
        if len(parts) >= 2 and parts[1] == "device" and not parts[0].startswith("emulator-"):
            serials.append(parts[0])
    return serials


def _atomic_write_json(target_path: str, payload: Dict[str, Any]) -> None:
    """Atomically writes a JSON file via temp file + os.replace."""
    parent = os.path.dirname(os.path.abspath(target_path))
    os.makedirs(parent, exist_ok=True)
    tmp_path = f"{target_path}.tmp.{os.getpid()}"
    with open(tmp_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, indent=2, ensure_ascii=False)
        f.write("\n")
    os.replace(tmp_path, target_path)


def _atomic_update_symlink(target_name: str, link_path: str) -> None:
    """Atomically replaces a symlink via temporary symlink + os.replace."""
    parent = os.path.dirname(os.path.abspath(link_path))
    os.makedirs(parent, exist_ok=True)
    tmp_link = f"{link_path}.tmp.{os.getpid()}"
    if os.path.lexists(tmp_link):
        os.unlink(tmp_link)
    os.symlink(target_name, tmp_link)
    os.replace(tmp_link, link_path)


def _prune_apk_archives(
    cache_dir: str,
    keep_count: int = DEFAULT_MAX_ARCHIVED_APKS,
    protected_filename: Optional[str] = None,
) -> List[str]:
    """Retains at most keep_count most recent archived APKs (plus companion .json metadata) in cache_dir."""
    if keep_count < 1:
        keep_count = 1
    entries: List[Tuple[int, str]] = []
    if not os.path.isdir(cache_dir):
        return []
    for name in os.listdir(cache_dir):
        full = os.path.join(cache_dir, name)
        if os.path.islink(full) or not os.path.isfile(full):
            continue
        if not _ARCHIVE_APK_FILENAME_RE.match(name):
            continue
        st = os.stat(full)
        entries.append((st.st_mtime_ns, name))

    # Newest first; keep protected_filename always at the top if present
    entries.sort(key=lambda item: (1 if item[1] == protected_filename else 0, item[0], item[1]), reverse=True)
    to_prune = entries[keep_count:]
    pruned: List[str] = []
    for _, name in to_prune:
        apk_file = os.path.join(cache_dir, name)
        meta_file = os.path.join(cache_dir, name[:-4] + ".json")
        try:
            os.remove(apk_file)
            pruned.append(apk_file)
        except OSError:
            pass
        if os.path.isfile(meta_file) and not os.path.islink(meta_file):
            try:
                os.remove(meta_file)
            except OSError:
                pass
    return pruned


def archive_schicht_apk(
    apk_path: str = DEFAULT_PLAY_DEBUG_APK_REL,
    schicht: str = "",
    commit_sha: Optional[str] = None,
    version_name: Optional[str] = None,
    cache_dir: Optional[str] = None,
    max_keep: int = DEFAULT_MAX_ARCHIVED_APKS,
    install_if_attached: bool = False,
    serial: Optional[str] = None,
    repo_root: str = ".",
    adb_bin: str = "adb",
) -> Tuple[bool, Dict[str, Any], str]:
    """
    ATT-9960 / ATT-10385: Copies a Schicht-stamped playDebug APK to ~/.cache/att_schicht_apks/,
    atomically updates latest.apk symlink and latest.json sidecar, prunes old archives
    beyond max_keep (default 10), and optionally installs onto an attached physical phone.
    """
    src_apk = _resolve_artifact_path(apk_path, DEFAULT_PLAY_DEBUG_APK_REL, LEGACY_DEBUG_APK_REL, repo_root)
    if not os.path.isfile(src_apk):
        return False, {}, f"ERROR: Source APK not found at '{src_apk}'."

    ascii_schicht = normalize_schicht_name(schicht)
    if not ascii_schicht:
        return False, {}, f"ERROR: Schicht name '{schicht}' normalized to an empty string."

    resolved_sha, short_sha = _resolve_git_sha_pair(commit_sha, repo_root)
    if not resolved_sha:
        return False, {}, "ERROR: Could not resolve commit SHA (pass --sha explicitly or run in a git repository)."

    eff_version_name = (version_name or "").strip()
    if not eff_version_name:
        base_ver = _read_base_debug_version_name(repo_root)
        eff_version_name = f"{base_ver}-{ascii_schicht}-{short_sha}" if short_sha else f"{base_ver}-{ascii_schicht}"

    safe_ver = re.sub(r"[^A-Za-z0-9._-]", "_", eff_version_name).strip("-_.")
    eff_cache_dir = os.path.abspath(os.path.expanduser(cache_dir or get_default_apk_cache_dir()))
    os.makedirs(eff_cache_dir, exist_ok=True)

    dest_filename = f"aTrainingTracker-{safe_ver}.apk"
    dest_apk_path = os.path.join(eff_cache_dir, dest_filename)
    tmp_apk_path = f"{dest_apk_path}.tmp.{os.getpid()}"
    shutil.copy2(src_apk, tmp_apk_path)
    os.replace(tmp_apk_path, dest_apk_path)

    h = hashlib.sha256()
    with open(dest_apk_path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    apk_sha256 = h.hexdigest()
    apk_size = os.path.getsize(dest_apk_path)

    archived_at_utc = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    latest_apk_path = os.path.join(eff_cache_dir, "latest.apk")
    latest_json_path = os.path.join(eff_cache_dir, "latest.json")
    per_apk_json_path = os.path.join(eff_cache_dir, f"aTrainingTracker-{safe_ver}.json")

    metadata: Dict[str, Any] = {
        "schicht": schicht.strip(),
        "ascii_schicht": ascii_schicht,
        "commit_sha": resolved_sha,
        "short_sha": short_sha,
        "version_name": eff_version_name,
        "apk_path": dest_apk_path,
        "latest_apk_path": latest_apk_path,
        "filename": dest_filename,
        "size_bytes": apk_size,
        "sha256": apk_sha256,
        "archived_at_utc": archived_at_utc,
    }

    _atomic_update_symlink(dest_filename, latest_apk_path)
    _atomic_write_json(per_apk_json_path, metadata)
    _atomic_write_json(latest_json_path, metadata)
    pruned = _prune_apk_archives(eff_cache_dir, keep_count=max_keep, protected_filename=dest_filename)

    attached_serials = [serial.strip()] if (serial and serial.strip()) else _detect_attached_physical_serials(adb_bin=adb_bin)
    chosen_serial = attached_serials[0] if attached_serials else None
    install_cmd = f"{adb_bin} -s {chosen_serial or '<physical_serial>'} install -r {dest_apk_path}"

    installed = False
    install_status = "not_requested"
    install_detail = ""
    if install_if_attached:
        if not chosen_serial:
            install_status = "skipped_no_device"
            install_detail = "No physical Android device attached (emulator-* ignored); archived for later PO review."
        else:
            try:
                res = subprocess.run(
                    [adb_bin, "-s", chosen_serial, "install", "-r", dest_apk_path],
                    capture_output=True,
                    text=True,
                    check=False,
                    timeout=60,
                )
            except subprocess.TimeoutExpired:
                install_status = "timeout"
                install_detail = f"adb install timed out after 60s on {chosen_serial}"
                report = {
                    **metadata,
                    "pruned_apks": pruned,
                    "installed": False,
                    "install_status": install_status,
                    "install_serial": chosen_serial,
                    "install_command": install_cmd,
                    "install_detail": install_detail,
                }
                return False, report, f"ERROR: adb install timed out on {chosen_serial}: {install_detail}"
            if res.returncode == 0:
                installed = True
                install_status = "installed"
                install_detail = (res.stdout or "").strip() or f"Installed onto {chosen_serial}"
            else:
                install_status = "failed"
                install_detail = (res.stderr or res.stdout or "").strip()
                report = {
                    **metadata,
                    "pruned_apks": pruned,
                    "installed": False,
                    "install_status": install_status,
                    "install_serial": chosen_serial,
                    "install_command": install_cmd,
                    "install_detail": install_detail,
                }
                return False, report, f"ERROR: adb install failed on {chosen_serial}: {install_detail}"

    report = {
        **metadata,
        "pruned_apks": pruned,
        "installed": installed,
        "install_status": install_status,
        "install_serial": chosen_serial,
        "install_command": install_cmd,
        "install_detail": install_detail,
    }
    msg = (
        f"ARCHIVED {dest_apk_path} (versionName={eff_version_name}, sha={short_sha}, "
        f"pruned={len(pruned)}, install={install_status})"
    )
    return True, report, msg


def resolve_cached_apk(
    target_sha: Optional[str] = None,
    cache_dir: Optional[str] = None,
    repo_root: str = ".",
    serial: Optional[str] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """
    ATT-9960: Verifies whether ~/.cache/att_schicht_apks/latest.apk + latest.json exist,
    point to a readable APK, and match target_sha (defaults to `git rev-parse --short develop`).
    """
    eff_cache_dir = os.path.abspath(os.path.expanduser(cache_dir or get_default_apk_cache_dir()))
    latest_apk_path = os.path.join(eff_cache_dir, "latest.apk")
    latest_json_path = os.path.join(eff_cache_dir, "latest.json")

    raw_target = (target_sha or "").strip()
    ref_to_check = raw_target if raw_target else ("develop" if _ref_exists("refs/heads/develop", repo_root) else "HEAD")
    _, eff_target_sha = _resolve_git_sha_pair(ref_to_check, repo_root)

    base_report: Dict[str, Any] = {
        "matched": False,
        "status": "missing",
        "target_sha": eff_target_sha,
        "cache_dir": eff_cache_dir,
        "latest_apk_path": latest_apk_path,
        "latest_json_path": latest_json_path,
    }

    if not os.path.isfile(latest_json_path) or not os.path.exists(latest_apk_path):
        return False, base_report, f"MISSING: No cached Schicht APK found at {latest_apk_path}"

    resolved_apk_path = os.path.realpath(latest_apk_path)
    if not os.path.isfile(resolved_apk_path) or os.path.getsize(resolved_apk_path) == 0:
        return False, {**base_report, "status": "missing"}, f"MISSING: Cached APK symlink target invalid ({resolved_apk_path})"

    try:
        with open(latest_json_path, "r", encoding="utf-8") as f:
            meta = json.load(f)
    except (OSError, ValueError) as exc:
        return False, {**base_report, "status": "corrupt"}, f"MISSING: Could not parse {latest_json_path}: {exc}"

    cached_commit = str(meta.get("commit_sha") or "").strip()
    cached_short = str(meta.get("short_sha") or "").strip()
    matched = _sha_matches(cached_short, eff_target_sha) or _sha_matches(cached_commit, eff_target_sha)
    eff_serial = (serial or "").strip() or "<physical_serial>"
    install_cmd = f"adb -s {eff_serial} install -r {latest_apk_path}"

    report = {
        **base_report,
        **meta,
        "matched": matched,
        "status": "matched" if matched else "stale",
        "resolved_apk_path": resolved_apk_path,
        "install_command": install_cmd,
    }
    if not matched:
        return (
            False,
            report,
            f"STALE: Cached APK is at {cached_short or cached_commit} ({meta.get('ascii_schicht', '?')}), expected {eff_target_sha}",
        )
    return (
        True,
        report,
        f"MATCHED: {latest_apk_path} -> {os.path.basename(resolved_apk_path)} (sha={cached_short or cached_commit}, versionName={meta.get('version_name')})",
    )


def create_annotated_tag(
    baseline: str,
    target_ref: str = "HEAD",
    message: Optional[str] = None,
    repo_root: str = ".",
) -> Tuple[bool, str]:
    """
    REQ-PRO-119.1: Creates an immutable annotated Git tag, refusing to overwrite an
    existing tag or collide with a local/remote branch of the same name.
    """
    tag_name = baseline.strip()
    if not tag_name:
        return False, "ERROR: Baseline tag name cannot be empty."

    commit_res = _run_git(["rev-parse", "--verify", f"{target_ref}^{{commit}}"], repo_root, check=False)
    if commit_res.returncode != 0:
        return False, f"ERROR: Target ref '{target_ref}' is not a valid commit: {commit_res.stderr.strip()}"
    commit_sha = commit_res.stdout.strip()

    if _ref_exists(f"refs/tags/{tag_name}", repo_root):
        return (
            False,
            f"ERROR: Tag 'refs/tags/{tag_name}' already exists. Force overwrite is prohibited (REQ-PRO-119.1).",
        )

    for branch_ref in (f"refs/heads/{tag_name}", f"refs/remotes/origin/{tag_name}"):
        if _ref_exists(branch_ref, repo_root):
            return (
                False,
                f"ERROR: Ref collision detected: '{branch_ref}' exists with the same name as tag '{tag_name}' (REQ-PRO-119.1).",
            )

    tag_msg = message.strip() if message and message.strip() else f"Immutable baseline {tag_name} at {commit_sha[:8]}"
    tag_res = _run_git(["tag", "-a", tag_name, commit_sha, "-m", tag_msg], repo_root, check=False)
    if tag_res.returncode != 0:
        return False, f"ERROR: Failed to create annotated tag '{tag_name}': {tag_res.stderr.strip()}"

    obj_type_res = _run_git(["cat-file", "-t", f"refs/tags/{tag_name}"], repo_root, check=False)
    obj_type = obj_type_res.stdout.strip()
    if obj_type != "tag":
        return False, f"ERROR: Created tag '{tag_name}' has unexpected object type '{obj_type}' (expected 'tag')."

    return True, f"CREATED annotated tag '{tag_name}' -> {commit_sha} (type={obj_type})"


def _parse_master_index_counts(index_path: str, kind: str) -> Dict[str, Any]:
    """Parses Total / Verified / Implemented / Planned counts from docs/requirements.md or docs/tests.md."""
    result: Dict[str, Any] = {
        "path": index_path,
        "exists": False,
        "total": 0,
        "verified": 0,
        "implemented": 0,
        "planned": 0,
    }
    if not os.path.isfile(index_path):
        return result

    with open(index_path, "r", encoding="utf-8") as f:
        content = f.read()

    result["exists"] = True
    total_pat = r"\*\*Total Living Requirements\*\*:\s*(\d+)" if kind == "req" else r"\*\*Total Living Tests\*\*:\s*(\d+)"
    m_total = re.search(total_pat, content)
    if m_total:
        result["total"] = int(m_total.group(1))

    row_pattern = re.compile(r"^\|\s*\[[^\]]+\]\([^)]+\)\s*\|[^|]*\|[^|]*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|$", re.MULTILINE)
    rows = row_pattern.findall(content)
    if rows:
        result["total"] = result["total"] or sum(int(r[0]) for r in rows)
        result["verified"] = sum(int(r[1]) for r in rows)
        result["implemented"] = sum(int(r[2]) for r in rows)
        result["planned"] = sum(int(r[3]) for r in rows)
    return result


def _lookup_sprint_id_from_metrics(repo_root: str, baseline: str) -> Optional[str]:
    """Resolves sprint_id for a sprint/<name> baseline from docs/engineering/metrics/process_metrics.jsonl."""
    cleaned = baseline.strip()
    if not (cleaned.startswith("sprint/") or cleaned.startswith("sprint_")):
        return None
    target_name = cleaned[len("sprint/"):] if cleaned.startswith("sprint/") else cleaned[len("sprint_"):]
    if not target_name:
        return None
    metrics_path = os.path.join(repo_root, "docs", "engineering", "metrics", "process_metrics.jsonl")
    if not os.path.isfile(metrics_path):
        return None
    try:
        with open(metrics_path, "r", encoding="utf-8") as f:
            lines = f.read().splitlines()
        for line in reversed(lines):
            line_s = line.strip()
            if not line_s:
                continue
            try:
                entry = json.loads(line_s)
            except ValueError:
                continue
            s_name = str(entry.get("sprint_name") or "").strip()
            s_id = entry.get("sprint_id")
            if s_name.lower() == target_name.lower() and s_id is not None:
                return str(s_id).strip()
    except OSError:
        return None
    return None


def _load_sibling_tool_module(filename: str, mod_stem: str):
    """Loads a sibling tools/<filename> module without colliding with unrelated cached sys.modules."""
    import importlib.util
    sibling_path = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), filename))
    for mod_name in (mod_stem, f"tools.{mod_stem}"):
        cached = sys.modules.get(mod_name)
        if cached is not None and os.path.abspath(getattr(cached, "__file__", "") or "") == sibling_path:
            return cached
    if not os.path.isfile(sibling_path):
        return None
    spec = importlib.util.spec_from_file_location(f"_att_sibling_{mod_stem}", sibling_path)
    if spec is None or spec.loader is None:
        return None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def _load_sibling_generate_test_evidence():
    return _load_sibling_tool_module("generate_test_evidence.py", "generate_test_evidence")


def _load_sibling_auto_gate():
    return _load_sibling_tool_module("auto_gate.py", "auto_gate")


def _collect_test_evidence(
    repo_root: str,
    baseline: str,
    test_evidence_path: Optional[str] = None,
    sprint_id: Optional[str] = None,
) -> Dict[str, Any]:
    """Resolves sprint/release test evidence JSON or Markdown in docs/engineering/test_evidence/."""
    norm = sanitize_baseline_dirname(baseline)
    evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
    chosen = None

    if test_evidence_path:
        explicit = test_evidence_path if os.path.isabs(test_evidence_path) else os.path.join(repo_root, test_evidence_path)
        if os.path.isfile(explicit):
            chosen = explicit
    else:
        stems = [norm]
        if norm.lower() not in stems:
            stems.append(norm.lower())
        slash_norm = baseline.replace("/", "_")
        if slash_norm not in stems:
            stems.append(slash_norm)
        for existing_stem in list(stems):
            u_stem = _WEEKLY_HYPHEN_STEM_RE.sub(r"\1_\2", existing_stem)
            if u_stem not in stems:
                stems.append(u_stem)
            if u_stem.lower() not in stems:
                stems.append(u_stem.lower())

        eff_sprint_id = str(sprint_id).strip() if sprint_id is not None and str(sprint_id).strip() else _lookup_sprint_id_from_metrics(repo_root, baseline)
        if eff_sprint_id:
            sid_stem = eff_sprint_id if eff_sprint_id.lower().startswith("sprint_") else f"sprint_{eff_sprint_id}"
            if sid_stem not in stems:
                stems.append(sid_stem)
            if sid_stem.lower() not in stems:
                stems.append(sid_stem.lower())

        candidates: List[str] = []
        for stem in stems:
            candidates.append(os.path.join(evidence_dir, f"{stem}.json"))
            candidates.append(os.path.join(evidence_dir, f"{stem}.md"))
        chosen = next((c for c in candidates if os.path.isfile(c)), None)

        # Case-insensitive fallback scan inside evidence_dir
        if not chosen and os.path.isdir(evidence_dir):
            entries = {fn.lower(): os.path.join(evidence_dir, fn) for fn in sorted(os.listdir(evidence_dir))}
            for stem in stems:
                for ext in (".json", ".md"):
                    cand_path = entries.get(f"{stem.lower()}{ext}")
                    if cand_path and os.path.isfile(cand_path):
                        chosen = cand_path
                        break
                if chosen:
                    break

    if not chosen:
        return {"found": False, "rel_path": "NONE", "summary": "No matching test evidence file found"}

    rel_path = os.path.relpath(chosen, repo_root).replace("\\", "/")
    if chosen.endswith(".json"):
        try:
            with open(chosen, "r", encoding="utf-8") as f:
                data = json.load(f)
            ut = data.get("unit_tests", {})
            passed = int(ut.get("passed", 0))
            total = int(ut.get("total", 0))
            failures = int(ut.get("failures", 0))
            errors = int(ut.get("errors", 0))
            verdict = "PASS" if (total > 0 and failures == 0 and errors == 0) else "CHECK"
            md_companion = chosen[:-5] + ".md"
            display_path = os.path.relpath(md_companion, repo_root).replace("\\", "/") if os.path.isfile(md_companion) else rel_path
            lint_obj = data.get("lint") if isinstance(data.get("lint"), dict) else {}
            ev_lint_status = data.get("lint_status") if data.get("lint_status") is not None else lint_obj.get("lint_status")
            ev_lint_errors = data.get("lint_errors") if data.get("lint_errors") is not None else lint_obj.get("lint_errors")
            ev_lint_seconds = data.get("lint_seconds") if data.get("lint_seconds") is not None else lint_obj.get("lint_seconds")
            return {
                "found": True,
                "rel_path": display_path,
                "summary": f"{verdict} ({passed}/{total} passed, {failures} failures, {errors} errors)",
                "lint_status": ev_lint_status,
                "lint_errors": ev_lint_errors,
                "lint_seconds": ev_lint_seconds,
            }
        except Exception as exc:
            return {"found": True, "rel_path": rel_path, "summary": f"Present (JSON parse warning: {exc})"}

    with open(chosen, "r", encoding="utf-8") as f:
        text = f.read()
    m_res = re.search(r"\*\*Overall Test Result\*\*:\s*\*\*([^*]+)\*\*", text)
    summary = m_res.group(1).strip() if m_res else "Present"
    m_ls = re.search(r"^\-\s+\*\*lint_status\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    m_le = re.search(r"^\-\s+\*\*lint_errors\*\*:\s*`(\d+)`", text, re.MULTILINE)
    m_lsec = re.search(r"^\-\s+\*\*lint_seconds\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    ev_lint_seconds = None
    if m_lsec and m_lsec.group(1).strip().upper() != "N/A":
        try:
            ev_lint_seconds = float(m_lsec.group(1).strip())
        except ValueError:
            ev_lint_seconds = None
    return {
        "found": True,
        "rel_path": rel_path,
        "summary": summary,
        "lint_status": m_ls.group(1).strip() if m_ls else None,
        "lint_errors": int(m_le.group(1)) if m_le else None,
        "lint_seconds": ev_lint_seconds,
    }


def _collect_latest_emulator_sweep_deviation(repo_root: str) -> Optional[str]:
    """
    REQ-PRO-138.1 / REQ-PRO-138.2: Inspects the lexicographically latest YYYY-MM-DD_sweep.md
    under docs/engineering/emulator_sweeps/. Returns an Open Release Deviation string if the
    verdict is FAIL or missing/unparseable (fail-closed); returns None on PASS or no reports.
    """
    sweep_dir = os.path.join(repo_root, "docs", "engineering", "emulator_sweeps")
    if not os.path.isdir(sweep_dir):
        return None
    sweep_files = sorted(
        name
        for name in os.listdir(sweep_dir)
        if _SWEEP_REPORT_FILENAME_RE.match(name) and os.path.isfile(os.path.join(sweep_dir, name))
    )
    if not sweep_files:
        return None

    latest_name = sweep_files[-1]
    latest_path = os.path.join(sweep_dir, latest_name)
    rel_path = f"docs/engineering/emulator_sweeps/{latest_name}"
    try:
        with open(latest_path, "r", encoding="utf-8") as f:
            content = f.read()
    except OSError as exc:
        return f"**DEVIATION**: Latest emulator sweep `{rel_path}` could not be read ({exc}) (REQ-PRO-135 / SUP.9)"

    m_verdict = _SWEEP_VERDICT_RE.search(content)
    verdict = m_verdict.group(1).strip().upper() if m_verdict else "UNKNOWN"
    if verdict == "PASS":
        return None

    row_verdicts = _SWEEP_ROW_VERDICT_RE.findall(content)
    total_runs = len(row_verdicts)
    failed_runs = sum(1 for v in row_verdicts if v == "FAIL")
    run_detail = f" ({failed_runs}/{total_runs} runs failed)" if total_runs > 0 else ""
    return (
        f"**DEVIATION**: Latest emulator sweep `{rel_path}` verdict is `{verdict}`{run_detail} "
        f"— see sweep report for diagnostics (REQ-PRO-135 / SUP.9)"
    )


def _collect_open_risks_and_deviations(repo_root: str, norm_dir: str) -> Dict[str, List[str]]:
    """Collects High/Medium risks from docs/management/risk_register.md and open deviations from verification_summary.md and emulator sweeps."""
    high_medium_risks: List[str] = []
    risk_path = os.path.join(repo_root, "docs", "management", "risk_register.md")
    if os.path.isfile(risk_path):
        with open(risk_path, "r", encoding="utf-8") as f:
            for line in f:
                m = re.match(r"^\|\s*\*\*(RISK-\d+)\*\*\s*\|[^|]*\|\s*\*\*([^*]+)\*\*[^|]*\|\s*\d+\s*\|\s*\d+\s*\|\s*\*\*(\d+)\*\*\s*\|\s*\*\*(High|Medium)\*\*", line)
                if m:
                    high_medium_risks.append(f"{m.group(1)} ({m.group(4)}, E={m.group(3)}): {m.group(2).strip()}")

    open_deviations: List[str] = []
    summary_path = os.path.join(repo_root, "docs", "releases", norm_dir, "verification_summary.md")
    if os.path.isfile(summary_path):
        with open(summary_path, "r", encoding="utf-8") as f:
            for line in f:
                if line.strip().startswith("- [ ] **DEVIATION**:"):
                    open_deviations.append(line.strip()[len("- [ ] "):])

    sweep_deviation = _collect_latest_emulator_sweep_deviation(repo_root)
    if sweep_deviation:
        open_deviations.append(sweep_deviation)

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    try:
        import po_weekly_session
    except ImportError:
        po_weekly_session = None

    if po_weekly_session is not None:
        reviews_dir = os.path.join(repo_root, "docs", "engineering", "reviews")
        po_sessions_path = os.path.join(reviews_dir, "po_sessions.jsonl")
        for dev in po_weekly_session.collect_open_review_deviations(
            po_sessions_path=po_sessions_path,
            reviews_dir=reviews_dir,
        ):
            w = dev.get("iso_week") or "?"
            st = dev.get("status") or "NOT_PERFORMED"
            reason = dev.get("deviation") or "PO session not performed"
            src = dev.get("source")
            src_suffix = f" [{src}]" if src and src != "po_sessions.jsonl" else ""
            open_deviations.append(
                f"**OPEN DEVIATION**: Weekly PO Decision Session `{w}` — `{st}` ({reason}){src_suffix} (ATT-9516 / SUP.8)"
            )

    return {"risks": high_medium_risks, "deviations": open_deviations}


def _extract_governance_failure_summary(
    stdout: str,
    stderr: str,
    max_items: int = 12,
    max_len: int = 240,
) -> List[str]:
    """Extract concise unique ERROR/FAIL diagnostic lines from verify_requirement_governance.py output."""
    combined = f"{stdout or ''}\n{stderr or ''}"
    items: List[str] = []
    seen = set()
    for raw in combined.splitlines():
        line = " ".join(raw.strip().split())
        if not line:
            continue
        is_fail = line.startswith(("ERROR:", "FAIL:", "ERROR ", "FAIL ")) or line.startswith("| Total Errors |")
        if not is_fail:
            continue
        if len(line) > max_len:
            line = line[: max_len - 3] + "..."
        if line not in seen:
            seen.add(line)
            items.append(line)
        if len(items) >= max_items:
            break
    if not items:
        tail = [" ".join(ln.strip().split()) for ln in combined.splitlines() if ln.strip()][-5:]
        for line in tail:
            if len(line) > max_len:
                line = line[: max_len - 3] + "..."
            if line not in seen:
                seen.add(line)
                items.append(line)
    return items


def _resolve_governance_details(
    repo_root: str,
    override: Optional[str] = None,
    base_ref: Optional[str] = None,
    exclude_baseline: Optional[str] = None,
) -> Tuple[str, List[str]]:
    """Run verify_requirement_governance.py and return (status_str, failure_diagnostics)."""
    if override and override.strip():
        return override.strip(), []
    gov_script = os.path.join(repo_root, "tools", "verify_requirement_governance.py")
    if not os.path.isfile(gov_script):
        return "UNKNOWN (verify_requirement_governance.py not found)", []
    cmd = [sys.executable, gov_script]
    if base_ref and base_ref.strip():
        cmd.extend(["--base-ref", base_ref.strip()])
    env = None
    if exclude_baseline and exclude_baseline.strip():
        env = dict(os.environ)
        env["ATT_EXCLUDE_BASELINE"] = exclude_baseline.strip()
    res = subprocess.run(
        cmd,
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
        env=env,
        timeout=120,
    )
    if res.returncode == 0:
        return "PASS (exit 0)", []
    diag = _extract_governance_failure_summary(res.stdout, res.stderr)
    return f"FAIL (exit {res.returncode})", diag


def _resolve_governance_status(
    repo_root: str,
    override: Optional[str] = None,
    base_ref: Optional[str] = None,
) -> str:
    status_str, _ = _resolve_governance_details(repo_root, override=override, base_ref=base_ref)
    return status_str


def _get_worktree_branches(repo_root: str) -> set:
    """Returns local branch names currently checked out in any Git worktree or HEAD."""
    wt_branches = set()
    wt_res = _run_git(["worktree", "list", "--porcelain"], repo_root, check=False)
    if wt_res.returncode == 0:
        for line in wt_res.stdout.splitlines():
            stripped = line.strip()
            if stripped.startswith("branch refs/heads/"):
                wt_branches.add(stripped[len("branch refs/heads/"):].strip())
    br_res = _run_git(["branch"], repo_root, check=False)
    if br_res.returncode == 0:
        for line in br_res.stdout.splitlines():
            stripped = line.strip()
            if stripped.startswith("+ ") or stripped.startswith("* "):
                wt_branches.add(stripped[2:].strip())
    return wt_branches


def check_remote_sync_lag(
    local_ref: str = "develop",
    remote_ref: str = "origin/develop",
    warn_threshold: int = 1,
    repo_root: str = ".",
) -> Dict[str, Any]:
    """
    Non-blocking check reporting how many commits local_ref is ahead/behind remote_ref.
    Never mutates refs or fails baseline generation when remote is unreachable/absent.
    """
    local_full = local_ref if local_ref.startswith("refs/") else f"refs/heads/{local_ref}"
    remote_full = remote_ref if remote_ref.startswith("refs/") else f"refs/remotes/{remote_ref}"
    if not (_ref_exists(local_full, repo_root) and _ref_exists(remote_full, repo_root)):
        return {
            "checked": False,
            "local_ref": local_ref,
            "remote_ref": remote_ref,
            "ahead": 0,
            "behind": 0,
            "warning": None,
        }

    res = _run_git(["rev-list", "--left-right", "--count", f"{remote_ref}...{local_ref}"], repo_root, check=False)
    if res.returncode != 0:
        return {
            "checked": False,
            "local_ref": local_ref,
            "remote_ref": remote_ref,
            "ahead": 0,
            "behind": 0,
            "warning": None,
        }

    parts = res.stdout.strip().split()
    behind = int(parts[0]) if len(parts) >= 2 and parts[0].isdigit() else 0
    ahead = int(parts[1]) if len(parts) >= 2 and parts[1].isdigit() else 0

    warning = None
    if ahead >= warn_threshold or behind > 0:
        warning = (
            f"WARNING: Remote sync lag detected: local '{local_ref}' is {ahead} commit(s) ahead "
            f"and {behind} commit(s) behind '{remote_ref}'. Run 'git push origin {local_ref}' "
            f"to keep remote CI in sync (ATT-9900)."
        )

    return {
        "checked": True,
        "local_ref": local_ref,
        "remote_ref": remote_ref,
        "ahead": ahead,
        "behind": behind,
        "warning": warning,
    }


def _collect_local_branch_status(base_ref: str, repo_root: str) -> Tuple[str, set, List[str], List[str]]:
    """Returns (current_branch, worktree_branches, merged_prunable, unmerged_local) against base_ref."""
    cur_res = _run_git(["rev-parse", "--abbrev-ref", "HEAD"], repo_root, check=False)
    current_branch = cur_res.stdout.strip() if cur_res.returncode == 0 else ""
    wt_branches = _get_worktree_branches(repo_root)

    merged_local: List[str] = []
    if _ref_exists(f"refs/heads/{base_ref}", repo_root) or _ref_exists(base_ref, repo_root):
        m_res = _run_git(["branch", "--merged", base_ref], repo_root, check=False)
        if m_res.returncode == 0:
            for line in m_res.stdout.splitlines():
                name = line.strip().lstrip("*+ ").strip()
                if (
                    name
                    and name != base_ref
                    and name not in PROTECTED_BRANCHES
                    and name != current_branch
                    and name not in wt_branches
                ):
                    merged_local.append(name)

    unmerged_local: List[str] = []
    if _ref_exists(f"refs/heads/{base_ref}", repo_root) or _ref_exists(base_ref, repo_root):
        u_res = _run_git(["branch", "--no-merged", base_ref], repo_root, check=False)
        if u_res.returncode == 0:
            for line in u_res.stdout.splitlines():
                name = line.strip().lstrip("*+ ").strip()
                if name:
                    unmerged_local.append(name)

    return current_branch, wt_branches, merged_local, unmerged_local


def prune_stale_local_branches(
    base_ref: str = "develop",
    execute: bool = False,
    target_branches: Optional[List[str]] = None,
    repo_root: str = ".",
) -> Tuple[bool, Dict[str, Any], str]:
    """
    Safely inspects and optionally prunes strictly merged stale local branches via `git branch -d`.
    Never deletes PROTECTED_BRANCHES, base_ref, current HEAD branch, active worktree branches,
    or any branch with unmerged commits (ATT-9900).
    """
    current_branch, wt_branches, merged_local, unmerged_local = _collect_local_branch_status(base_ref, repo_root)
    remote_sync = check_remote_sync_lag(local_ref=base_ref, repo_root=repo_root)

    deleted_branches: List[str] = []
    skipped_active: List[str] = []
    if execute:
        candidates = target_branches if target_branches else merged_local
        for br in candidates:
            if br in PROTECTED_BRANCHES or br == base_ref or br == current_branch or br in wt_branches:
                skipped_active.append(br)
                continue
            if br not in merged_local:
                return (
                    False,
                    {"deleted_branches": deleted_branches, "remote_sync": remote_sync},
                    f"ERROR: Refusing to prune unmerged or protected branch '{br}' (history preservation invariant).",
                )
            anc_res = _run_git(["merge-base", "--is-ancestor", f"refs/heads/{br}", base_ref], repo_root, check=False)
            if anc_res.returncode != 0:
                return (
                    False,
                    {"deleted_branches": deleted_branches, "remote_sync": remote_sync},
                    f"ERROR: Refusing to prune non-ancestor branch '{br}' relative to '{base_ref}'.",
                )
            del_res = _run_git(["branch", "-d", br], repo_root, check=False)
            if del_res.returncode != 0:
                return (
                    False,
                    {"deleted_branches": deleted_branches, "remote_sync": remote_sync},
                    f"ERROR: git branch -d {br} failed: {del_res.stderr.strip()}",
                )
            deleted_branches.append(br)

    report = {
        "mode": "prune" if execute else "dry-run",
        "base_ref": base_ref,
        "stale_merged_branches": merged_local,
        "stale_merged_count": len(merged_local),
        "unmerged_local_branches": unmerged_local,
        "unmerged_local_count": len(unmerged_local),
        "skipped_worktree_branches": sorted(skipped_active),
        "deleted_branches": deleted_branches,
        "remote_sync": remote_sync,
    }
    msg = (
        f"BRANCH HYGIENE ({report['mode']}): stale_merged={len(merged_local)}, "
        f"unmerged_local={len(unmerged_local)}, deleted={len(deleted_branches)}"
    )
    if remote_sync.get("warning"):
        msg = f"{msg}\n{remote_sync['warning']}"
    return True, report, msg


def _parse_utc_iso8601(raw: Optional[str]) -> Optional[datetime.datetime]:
    """Parses ISO-8601 UTC/offset timestamp strings into timezone-aware UTC datetimes."""
    s = (raw or "").strip()
    if not s:
        return None
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    try:
        dt = datetime.datetime.fromisoformat(s)
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=datetime.timezone.utc)
    return dt.astimezone(datetime.timezone.utc)


def _is_02_spaet_schicht(name: Optional[str]) -> bool:
    """Returns True when a Schicht or baseline name denotes the daily 02_Spät window."""
    raw = (name or "").strip()
    if not raw:
        return False
    if _SCHICHT_02_SPAET_RE.search(raw):
        return True
    norm = normalize_schicht_name(raw)
    return bool(_SCHICHT_02_SPAET_RE.search(norm))


def _compute_changed_files(base_ref: Optional[str], target_ref: str, repo_root: str) -> List[str]:
    """Returns sorted list of files modified between base_ref and target_ref."""
    if not base_ref or not base_ref.strip():
        return []
    b = base_ref.strip()
    t = (target_ref or "HEAD").strip()
    for sep in ("...", ".."):
        res = _run_git(["-c", "core.quotePath=false", "diff", "--name-only", f"{b}{sep}{t}"], repo_root, check=False)
        if res.returncode == 0:
            return sorted({ln.strip() for ln in res.stdout.splitlines() if ln.strip()})
    return []


def _parse_manifest_metadata(manifest_path: str, repo_root: str) -> Dict[str, Any]:
    """Extracts structured metadata from a docs/releases/<baseline>/manifest.md file."""
    with open(manifest_path, "r", encoding="utf-8") as f:
        text = f.read()

    def _m(pat: str) -> str:
        match = re.search(pat, text, re.MULTILINE)
        return match.group(1).strip() if match else ""

    baseline = _m(r"^\-\s+\*\*Baseline Tag\*\*:\s*`([^`]+)`")
    commit_sha = _m(r"^\-\s+\*\*Baseline Commit\*\*:\s*`([^`]+)`")
    generated_utc = _m(r"^\-\s+\*\*Generated \(UTC\)\*\*:\s*`([^`]+)`")
    governance_status = _m(r"^\-\s+\*\*Governance Status[^*]*\*\*:\s*`([^`]+)`")
    governance_disposition = _m(r"^\-\s+\*\*Governance Disposition\*\*:\s*`([^`]+)`")
    tier2_mode_raw = _m(r"^\-\s+\*\*Tier-2 Mode\*\*:\s*`([^`]+)`")
    evidence_artifact = _m(r"^\-\s+\*\*Test Evidence Artifact\*\*:\s*`([^`]+)`")
    evidence_summary = _m(r"^\-\s+\*\*Test Evidence Summary\*\*:\s*(.+)$")
    lint_status = _m(r"^\-\s+\*\*lint_status\*\*:\s*`([^`]+)`")
    lint_errors_raw = _m(r"^\-\s+\*\*lint_errors\*\*:\s*`([^`]+)`")
    lint_seconds_raw = _m(r"^\-\s+\*\*lint_seconds\*\*:\s*`([^`]+)`")
    lint_errors_val: Optional[int] = None
    if lint_errors_raw:
        try:
            lint_errors_val = int(lint_errors_raw)
        except ValueError:
            lint_errors_val = None
    lint_seconds_val: Optional[float] = None
    if lint_seconds_raw and lint_seconds_raw.upper() != "N/A":
        try:
            lint_seconds_val = float(lint_seconds_raw)
        except ValueError:
            lint_seconds_val = None

    dirname = os.path.basename(os.path.dirname(manifest_path))
    if not baseline and dirname.startswith("sprint_"):
        baseline = "sprint/" + dirname[len("sprint_"):]
    elif not baseline and dirname.startswith("weekly_"):
        baseline = "weekly/" + dirname[len("weekly_"):]

    tier2_lower = tier2_mode_raw.lower()
    if tier2_mode_raw:
        is_daily = ("daily" in tier2_lower) and ("merge-safety" not in tier2_lower)
    else:
        # Pre-ATT-10424 historical manifests lacked Tier-2 Mode; treat 02_Spät, sprint-evidence,
        # or weekly-evidence baselines as Daily/Weekly Tier-2.
        has_sprint_ev = bool(
            evidence_artifact
            and evidence_artifact != "NONE"
            and evidence_artifact.startswith("docs/engineering/test_evidence/sprint_")
        )
        has_weekly_ev = bool(
            evidence_artifact
            and evidence_artifact != "NONE"
            and evidence_artifact.startswith("docs/engineering/test_evidence/weekly_")
        )
        is_daily = _is_02_spaet_schicht(baseline or dirname) or has_sprint_ev or has_weekly_ev

    return {
        "baseline": baseline,
        "dirname": dirname,
        "manifest_rel": os.path.relpath(manifest_path, repo_root).replace("\\", "/"),
        "commit_sha": commit_sha,
        "generated_utc": generated_utc,
        "generated_dt": _parse_utc_iso8601(generated_utc),
        "governance_status": governance_status,
        "governance_disposition": governance_disposition,
        "has_valid_fail_disposition": bool(
            governance_disposition and parse_governance_disposition(governance_disposition)[0]
        ),
        "tier2_mode_raw": tier2_mode_raw,
        "is_daily_tier2": is_daily,
        "test_evidence_artifact": evidence_artifact,
        "test_evidence_summary": evidence_summary,
        "lint_status": lint_status,
        "lint_errors": lint_errors_val,
        "lint_seconds": lint_seconds_val,
    }


def get_default_tier2_state_path() -> str:
    return os.path.join(get_default_apk_cache_dir(), DEFAULT_TIER2_STATE_FILENAME)


def _resolve_tier2_state_path(state_file: Optional[str] = None) -> Tuple[str, bool]:
    if state_file and str(state_file).strip():
        return os.path.expanduser(str(state_file).strip()), True
    env_val = (os.environ.get(TIER2_STATE_ENV_VAR) or "").strip()
    return (os.path.expanduser(env_val), True) if env_val else (get_default_tier2_state_path(), False)


def _normalize_baseline_key(raw: Optional[str]) -> str:
    s = (raw or "").strip()
    for prefix in ("sprint/", "sprint_", "weekly/", "weekly_"):
        if s.lower().startswith(prefix):
            return s[len(prefix):].lower()
    return s.lower()


def record_tier2_pass(
    schicht: str, mode: str = TIER2_MODE_DAILY, target_ref: str = "HEAD",
    evidence_path: Optional[str] = None, state_file: Optional[str] = None,
    repo_root: str = ".", recorded_utc: Optional[str] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """ATT-10664 / REQ-PRO-177.2: Atomically records Tier-2 pass into tier2_state.json."""
    cleaned_schicht = (schicht or "").strip()
    if not cleaned_schicht:
        return False, {}, "ERROR: Schicht or baseline name cannot be empty."
    eff_mode = (mode or TIER2_MODE_DAILY).strip().lower()
    if eff_mode not in (TIER2_MODE_DAILY, TIER2_MODE_MERGE_SAFETY):
        return False, {}, f"ERROR: Invalid Tier-2 mode '{mode}' (expected daily|merge-safety)."
    commit_sha, short_sha = _resolve_git_sha_pair(target_ref, repo_root)
    if not commit_sha:
        return False, {}, f"ERROR: Target ref '{target_ref}' is not a valid commit in '{repo_root}'."
    ts = (recorded_utc or "").strip() or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    if _parse_utc_iso8601(ts) is None:
        return False, {}, f"ERROR: Invalid UTC timestamp '{ts}'."
    target_state_path, _ = _resolve_tier2_state_path(state_file)
    existing: Dict[str, Any] = {}
    if os.path.isfile(target_state_path):
        try:
            with open(target_state_path, "r", encoding="utf-8") as fh:
                loaded = json.load(fh)
            if isinstance(loaded, dict):
                existing = loaded
        except Exception:
            existing = {}
    entry = {
        "schicht": cleaned_schicht, "mode": eff_mode, "commit_sha": commit_sha,
        "short_sha": short_sha, "generated_utc": ts, "evidence_path": (evidence_path or "").strip() or "NONE",
    }
    payload: Dict[str, Any] = dict(existing)
    payload["schema_version"] = "1.0"
    payload["last_run"] = entry
    if eff_mode == TIER2_MODE_DAILY:
        payload["last_daily"] = entry
        payload.update(entry)
    _atomic_write_json(target_state_path, payload)
    return True, {"state_file": target_state_path, "entry": entry, "last_daily": payload.get("last_daily")}, f"RECORDED Tier-2 pass ({eff_mode}) for '{cleaned_schicht}' @ {short_sha} -> {target_state_path}"


def _load_daily_tier2_state(
    repo_root: str = ".", exclude_baseline: Optional[str] = None, state_file: Optional[str] = None,
) -> Optional[Dict[str, Any]]:
    state_path, _ = _resolve_tier2_state_path(state_file)
    if not state_path or not os.path.isfile(state_path):
        return None
    try:
        with open(state_path, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        return None
    if not isinstance(data, dict):
        return None
    rec = data.get("last_daily")
    if not isinstance(rec, dict):
        rec = data if str(data.get("mode") or "").strip().lower() == TIER2_MODE_DAILY else None
    if not isinstance(rec, dict) or str(rec.get("mode") or "").strip().lower() != TIER2_MODE_DAILY:
        return None
    schicht_name = str(rec.get("schicht") or "").strip()
    commit_sha = str(rec.get("commit_sha") or "").strip()
    generated_utc = str(rec.get("generated_utc") or "").strip()
    generated_dt = _parse_utc_iso8601(generated_utc)
    if not schicht_name or not commit_sha or generated_dt is None:
        return None
    if exclude_baseline and _normalize_baseline_key(schicht_name) == _normalize_baseline_key(exclude_baseline):
        return None
    if not _ref_exists(f"{commit_sha}^{{commit}}", repo_root):
        return None
    ev_path = str(rec.get("evidence_path") or "NONE").strip() or "NONE"
    return {
        "baseline": schicht_name, "dirname": sanitize_baseline_dirname(schicht_name), "manifest_rel": state_path,
        "commit_sha": commit_sha, "generated_utc": generated_utc, "generated_dt": generated_dt,
        "governance_status": "PASS", "governance_disposition": "", "has_valid_fail_disposition": False,
        "tier2_mode_raw": TIER2_MODE_LABEL_DAILY, "is_daily_tier2": True, "test_evidence_artifact": ev_path,
        "test_evidence_summary": f"Recorded Daily Tier-2 pass ({schicht_name} @ {commit_sha[:8]})", "source": "tier2_state",
    }


def find_latest_daily_tier2_baseline(
    repo_root: str = ".", exclude_baseline: Optional[str] = None, state_file: Optional[str] = None,
) -> Optional[Dict[str, Any]]:
    """ATT-10424 / ATT-10664: Resolves newest valid Daily/Weekly Tier-2 baseline across tier2_state.json, sprint_*, and weekly_* manifests."""
    candidates_meta: List[Dict[str, Any]] = []
    state_meta = _load_daily_tier2_state(repo_root=repo_root, exclude_baseline=exclude_baseline, state_file=state_file)
    if state_meta is not None:
        candidates_meta.append(state_meta)
    releases_dir = os.path.join(repo_root, "docs", "releases")
    if os.path.isdir(releases_dir):
        exclude_dir = sanitize_baseline_dirname(exclude_baseline) if exclude_baseline else None
        excl_norm = _normalize_baseline_key(exclude_baseline) if exclude_baseline else ""
        for d in sorted(
            (d for d in os.listdir(releases_dir) if d.startswith(("sprint_", "weekly_")) and os.path.isfile(os.path.join(releases_dir, d, "manifest.md"))),
            reverse=True,
        ):
            if (exclude_dir and d == exclude_dir) or (excl_norm and _normalize_baseline_key(d) == excl_norm):
                continue
            meta = _parse_manifest_metadata(os.path.join(releases_dir, d, "manifest.md"), repo_root)
            if meta.get("is_daily_tier2"):
                candidates_meta.append(meta)
    if not candidates_meta:
        return None
    epoch_min = datetime.datetime(1970, 1, 1, tzinfo=datetime.timezone.utc)
    return max(candidates_meta, key=lambda m: (m.get("generated_dt") or epoch_min, str(m.get("dirname") or "")))


def determine_tier2_gate_mode(
    schicht_or_baseline: str,
    target_ref: str = "HEAD",
    develop_ref: str = "develop",
    repo_root: str = ".",
    now_utc: Optional[datetime.datetime] = None,
    max_age_hours: float = DEFAULT_DAILY_TIER2_MAX_AGE_HOURS,
    force_mode: Optional[str] = None,
    state_file: Optional[str] = None,
) -> Dict[str, Any]:
    """
    ATT-10424 / ATT-10664 / REQ-PRO-162.1 / REQ-PRO-177.2: Deterministically resolves Ceremony 2 gate cadence:
      - 02_Spät: Daily Tier-2 Gate evaluating cumulative diff since latest Daily Tier-2 baseline.
      - 01_Früh / 03_Nacht: Fast Merge-Safety Gate unless > max_age_hours (24h) elapsed since
        latest Daily Tier-2 baseline (or none exists) AND cumulative app/ changes exist.
    """
    cleaned = (schicht_or_baseline or "").strip()
    is_02_spaet = _is_02_spaet_schicht(cleaned)
    latest_daily = find_latest_daily_tier2_baseline(
        repo_root=repo_root,
        exclude_baseline=cleaned,
        state_file=state_file,
    )

    eff_now = now_utc or datetime.datetime.now(datetime.timezone.utc)
    if eff_now.tzinfo is None:
        eff_now = eff_now.replace(tzinfo=datetime.timezone.utc)
    else:
        eff_now = eff_now.astimezone(datetime.timezone.utc)

    hours_since: Optional[float] = None
    if latest_daily and latest_daily.get("generated_dt") is not None:
        hours_since = round((eff_now - latest_daily["generated_dt"]).total_seconds() / 3600.0, 2)

    cumulative_base_ref: Optional[str] = None
    if latest_daily:
        tag_cand = latest_daily.get("baseline") or ""
        sha_cand = latest_daily.get("commit_sha") or ""
        if tag_cand and _ref_exists(f"refs/tags/{tag_cand}", repo_root):
            cumulative_base_ref = tag_cand
        elif sha_cand and _ref_exists(f"{sha_cand}^{{commit}}", repo_root):
            cumulative_base_ref = sha_cand

    has_develop = bool(develop_ref and _ref_exists(develop_ref, repo_root))
    if not cumulative_base_ref and has_develop:
        cumulative_base_ref = develop_ref

    # Current-Schicht diff against develop (handling post-merge commit target via parent^1..target when target == develop)
    target_sha, _ = _resolve_git_sha_pair(target_ref, repo_root)
    develop_sha, _ = _resolve_git_sha_pair(develop_ref, repo_root) if has_develop else ("", "")
    if has_develop and target_sha and develop_sha and target_sha == develop_sha:
        # Target is already the merged develop tip; inspect merge parents if it is a --no-ff merge commit
        p2 = _run_git(["rev-parse", "-q", "--verify", f"{target_sha}^2"], repo_root, check=False)
        if p2.returncode == 0:
            schicht_changed = _compute_changed_files(f"{target_sha}^1", target_sha, repo_root)
        else:
            schicht_changed = []
    elif has_develop:
        schicht_changed = _compute_changed_files(develop_ref, target_ref, repo_root)
    else:
        schicht_changed = []

    cumulative_changed = (
        _compute_changed_files(cumulative_base_ref, target_ref, repo_root)
        if cumulative_base_ref
        else list(schicht_changed)
    )

    schicht_app_files = [f for f in schicht_changed if f.startswith("app/")]
    cumulative_app_files = [f for f in cumulative_changed if f.startswith("app/")]
    schicht_strings_files = [f for f in schicht_changed if _STRINGS_XML_RE.search(f)]
    schicht_tools_or_agents_files = [
        f for f in schicht_changed if f.startswith(("tools/", "device_testing/", ".agents/"))
    ]
    ag_mod = _load_sibling_auto_gate()
    odometry_re = getattr(ag_mod, "_ODOMETRY_REPLAY_PATH_RE", None)
    slow_corpus_suites = tuple(getattr(ag_mod, "ODOMETRY_SLOW_CORPUS_SUITES", ("com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest",)))
    cumulative_odometry_replay_files = [f for f in cumulative_changed if odometry_re.search(f)] if odometry_re is not None else []

    rollover = False
    forced = (force_mode or "").strip().lower() or None
    if forced in (TIER2_MODE_MERGE_SAFETY, TIER2_MODE_DAILY):
        mode = forced
        reason = f"forced_{forced}"
    elif is_02_spaet:
        mode = TIER2_MODE_DAILY
        reason = "scheduled_02_spaet"
    else:
        if latest_daily is None and len(cumulative_app_files) > 0:
            mode = TIER2_MODE_DAILY
            reason = "no_prior_daily_baseline_with_app_changes"
            rollover = True
        elif hours_since is not None and hours_since > max_age_hours and len(cumulative_app_files) > 0:
            mode = TIER2_MODE_DAILY
            reason = "skipped_02_spaet_over_24h_with_app_changes"
            rollover = True
        else:
            mode = TIER2_MODE_MERGE_SAFETY
            reason = "within_24h_of_daily_tier2" if latest_daily else "no_app_changes_pending"

    if mode == TIER2_MODE_DAILY:
        mode_label = TIER2_MODE_LABEL_DAILY_ROLLOVER if rollover else TIER2_MODE_LABEL_DAILY
    else:
        mode_label = TIER2_MODE_LABEL_MERGE_SAFETY

    latest_daily_out = None
    if latest_daily:
        latest_daily_out = {
            k: v for k, v in latest_daily.items() if k != "generated_dt"
        }

    run_slow_corpus_replay = (mode == TIER2_MODE_DAILY) and (len(cumulative_odometry_replay_files) > 0)
    daily_extra_android_suites = list(slow_corpus_suites) if run_slow_corpus_replay else []

    return {
        "schicht": cleaned,
        "target_ref": target_ref,
        "develop_ref": develop_ref,
        "mode": mode,
        "mode_label": mode_label,
        "is_02_spaet": is_02_spaet,
        "rollover": rollover,
        "reason": reason,
        "hours_since_last_daily": hours_since,
        "max_age_hours": max_age_hours,
        "latest_daily_baseline": latest_daily_out,
        "cumulative_base_ref": cumulative_base_ref,
        "cumulative_changed_count": len(cumulative_changed),
        "cumulative_app_files": cumulative_app_files,
        "cumulative_app_count": len(cumulative_app_files),
        "cumulative_odometry_replay_files": cumulative_odometry_replay_files,
        "schicht_changed_count": len(schicht_changed),
        "schicht_app_files": schicht_app_files,
        "schicht_app_count": len(schicht_app_files),
        "schicht_strings_files": schicht_strings_files,
        "schicht_tools_or_agents_files": schicht_tools_or_agents_files,
        "run_merge_safety_android_compile": len(schicht_app_files) > 0,
        "run_translation_parity": len(schicht_strings_files) > 0,
        "run_python_tests": (mode == TIER2_MODE_DAILY) or (len(schicht_tools_or_agents_files) > 0),
        "run_android_daily_tier2": (mode == TIER2_MODE_DAILY) and (len(cumulative_app_files) > 0),
        "run_slow_corpus_replay": run_slow_corpus_replay,
        "daily_extra_android_suites": daily_extra_android_suites,
        "run_export_test_evidence": mode == TIER2_MODE_DAILY,
    }


def check_tier2_mode(
    schicht_or_baseline: str,
    target_ref: str = "HEAD",
    develop_ref: str = "develop",
    repo_root: str = ".",
    now_utc: Optional[datetime.datetime] = None,
    max_age_hours: float = DEFAULT_DAILY_TIER2_MAX_AGE_HOURS,
    force_mode: Optional[str] = None,
    state_file: Optional[str] = None,
) -> Dict[str, Any]:
    """
    ATT-10562 / ATT-10664 / REQ-PRO-162 / REQ-PRO-177.2: Programmatic entrypoint matching CLI `check-tier2-mode`.
    Delegates to `determine_tier2_gate_mode(...)`.
    """
    return determine_tier2_gate_mode(
        schicht_or_baseline=schicht_or_baseline,
        target_ref=target_ref,
        develop_ref=develop_ref,
        repo_root=repo_root,
        now_utc=now_utc,
        max_age_hours=max_age_hours,
        force_mode=force_mode,
        state_file=state_file,
    )


def format_merge_safety_fast_exit_message(
    schicht_or_baseline: str,
    report: Optional[Dict[str, Any]] = None,
) -> str:
    """Formats the explicit Merge-Safety Gate fast-exit notice for export-test-evidence (ATT-10562)."""
    cleaned = (schicht_or_baseline or "").strip()
    if cleaned.startswith("sprint_"):
        cleaned = cleaned[len("sprint_"):]
    baseline_tag = cleaned if cleaned.startswith("sprint/") else f"sprint/{cleaned}"
    rep = report or {}
    mode_val = rep.get("mode") or TIER2_MODE_MERGE_SAFETY
    mode_label = rep.get("mode_label") or TIER2_MODE_LABEL_MERGE_SAFETY
    reason = rep.get("reason") or "within_24h_of_daily_tier2"
    return (
        f"FAST-EXIT (ATT-10562 / REQ-PRO-162): Tier-2 gate mode for '{cleaned}' resolved to "
        f"'{mode_val}' ({mode_label}, reason={reason}).\n"
        "Skipping export-test-evidence (no Gradle test suite execution or synthetic sprint XMLs required).\n"
        f"Proceed directly to baseline_manager.py --tier2-mode auto "
        f"(python3 tools/baseline_manager.py manifest {baseline_tag} --tier2-mode auto).\n"
        "(Pass --force only if an explicit override is intended.)"
    )


def _extract_schicht_ticket_keys(
    repo_root: str,
    target_ref: str,
    base_ref: Optional[str] = None,
) -> List[str]:
    """Extracts unique ATT-<N> ticket keys from commits in the Schicht range."""
    target_sha, _ = _resolve_git_sha_pair(target_ref, repo_root)
    if not target_sha:
        return []
    rev_spec = None
    if base_ref and _ref_exists(base_ref, repo_root):
        base_sha, _ = _resolve_git_sha_pair(base_ref, repo_root)
        if base_sha and base_sha != target_sha:
            rev_spec = f"{base_sha}..{target_sha}"
        else:
            p2 = _run_git(["rev-parse", "-q", "--verify", f"{target_sha}^2"], repo_root, check=False)
            if p2.returncode == 0:
                rev_spec = f"{target_sha}^1..{target_sha}"
    if not rev_spec:
        rev_spec = target_sha
    res = _run_git(["log", "--format=%s", rev_spec], repo_root, check=False)
    if res.returncode != 0:
        return []
    seen = set()
    ordered: List[str] = []
    for line in res.stdout.splitlines():
        subj = line.strip()
        if subj.startswith("Merge ") or subj.startswith("chore("):
            continue
        for m in _ATT_KEY_RE.findall(subj):
            if m not in seen:
                seen.add(m)
                ordered.append(m)
    return ordered


def _collect_ticket_evidence_bundles(
    repo_root: str,
    target_ref: str,
    base_ref: Optional[str] = None,
    ticket_keys: Optional[List[str]] = None,
) -> List[Dict[str, Any]]:
    """
    Collects and verifies per-ticket SHA-256 evidence bundles under
    docs/engineering/test_evidence/tickets/<KEY>/ for Merge-Safety Gate manifests.
    """
    explicit = ticket_keys is not None
    keys = [k.strip().upper() for k in ticket_keys if k and k.strip()] if explicit else _extract_schicht_ticket_keys(
        repo_root=repo_root, target_ref=target_ref, base_ref=base_ref
    )
    results: List[Dict[str, Any]] = []
    for key in keys:
        bundle_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", key)
        manifest_path = os.path.join(bundle_dir, "manifest.json")
        summary_path = os.path.join(bundle_dir, "evidence_summary.json")
        bundle_rel = f"docs/engineering/test_evidence/tickets/{key}/"
        manifest_rel = f"{bundle_rel}manifest.json"

        if not os.path.isfile(manifest_path):
            if explicit:
                results.append({
                    "ticket_key": key,
                    "bundle_rel": bundle_rel,
                    "manifest_rel": manifest_rel,
                    "valid": False,
                    "summary": "MISSING manifest.json",
                })
            continue

        valid = True
        verdict = "UNKNOWN"
        commit_short = ""
        err_note = ""
        try:
            with open(manifest_path, "r", encoding="utf-8") as mf:
                m_data = json.load(mf)
            files_map = m_data.get("files") if isinstance(m_data, dict) else None
            if not isinstance(files_map, dict) or "evidence_summary.json" not in files_map:
                valid = False
                err_note = "manifest.json missing evidence_summary.json"
            else:
                bundle_real = os.path.realpath(bundle_dir)
                for rel_item, expected_val in files_map.items():
                    full_item = os.path.join(bundle_dir, rel_item)
                    if not os.path.realpath(full_item).startswith(bundle_real + os.sep) or not os.path.isfile(full_item):
                        valid = False
                        err_note = f"missing hashed artifact {rel_item}"
                        break
                    exp_sha = expected_val.get("sha256") if isinstance(expected_val, dict) else expected_val
                    if _sha256_file(full_item) != exp_sha:
                        valid = False
                        err_note = f"SHA-256 mismatch for {rel_item}"
                        break
            commit_short = str(m_data.get("commit_sha") or "")[:8]
            if valid and os.path.isfile(summary_path):
                with open(summary_path, "r", encoding="utf-8") as sf:
                    s_data = json.load(sf)
                verdict = str(s_data.get("verdict") or "UNKNOWN").strip().upper()
                if verdict != "PASS":
                    valid = False
                    err_note = f"verdict={verdict}"
        except Exception as exc:
            valid = False
            err_note = str(exc)

        summary_str = (
            f"PASS (SHA-256 verified @ {commit_short})"
            if valid
            else f"INVALID ({err_note or verdict})"
        )
        results.append({
            "ticket_key": key,
            "bundle_rel": bundle_rel,
            "manifest_rel": manifest_rel,
            "valid": valid,
            "verdict": verdict,
            "commit_sha": commit_short,
            "summary": summary_str,
        })
    return results


_GOVERNANCE_DISPOSITION_TOKEN_RE = re.compile(r"^(?:accepted-deviation:ATT-\d+|fixed-by:[0-9a-fA-F]{7,40})$")


def parse_governance_disposition(raw: Optional[str]) -> Tuple[bool, str, str]:
    """
    ATT-10795 (C51-05): Validate explicit manifest FAIL disposition tokens:
    `accepted-deviation:<ATT-N>` or `fixed-by:<sha>` (comma-separated allowed).
    Returns (valid, normalized_disposition, error_msg).
    """
    cleaned = str(raw or "").strip().strip("`").strip()
    if not cleaned:
        return False, "", "ERROR: Governance disposition cannot be empty (expected accepted-deviation:<KEY> or fixed-by:<sha>)."
    tokens = [t.strip() for t in cleaned.split(",") if t.strip()]
    if not tokens:
        return False, "", "ERROR: Governance disposition cannot be empty (expected accepted-deviation:<KEY> or fixed-by:<sha>)."
    normalized: List[str] = []
    for tok in tokens:
        if not _GOVERNANCE_DISPOSITION_TOKEN_RE.match(tok):
            return (
                False,
                "",
                f"ERROR: Invalid governance disposition '{tok}' (expected 'accepted-deviation:ATT-<N>' or 'fixed-by:<sha>').",
            )
        if tok.startswith("fixed-by:"):
            tok = f"fixed-by:{tok[len('fixed-by:'):].lower()}"
        normalized.append(tok)
    return True, ", ".join(normalized), ""


def set_manifest_disposition(
    manifest_or_baseline: str,
    disposition: str,
    repo_root: str = ".",
) -> Tuple[bool, str, str]:
    """
    ATT-10795 (C51-05): Record or update `- **Governance Disposition**:` on a FAIL manifest.md.
    """
    ok_disp, norm_disp, err_disp = parse_governance_disposition(disposition)
    if not ok_disp:
        return False, "", err_disp

    cand = manifest_or_baseline.strip()
    if os.path.isfile(cand):
        manifest_path = cand
    else:
        rel_cand = os.path.join(repo_root, cand)
        if os.path.isfile(rel_cand):
            manifest_path = rel_cand
        else:
            norm_dir = sanitize_baseline_dirname(cand)
            manifest_path = os.path.join(repo_root, "docs", "releases", norm_dir, "manifest.md")

    if not os.path.isfile(manifest_path):
        return False, "", f"ERROR: Manifest not found: {manifest_path}"

    with open(manifest_path, "r", encoding="utf-8") as fh:
        text = fh.read()

    if not re.search(r"^\-\s+\*\*Governance Status[^*]*\*\*:\s*`FAIL", text, re.MULTILINE):
        return False, manifest_path, f"ERROR: Manifest {manifest_path} does not log Governance Status: FAIL."

    lines = text.splitlines()
    disp_line = f"- **Governance Disposition**: `{norm_disp}`"
    existing_idx = next(
        (i for i, ln in enumerate(lines) if ln.startswith("- **Governance Disposition**:")),
        None,
    )
    if existing_idx is not None:
        lines[existing_idx] = disp_line
    else:
        insert_idx = None
        for i, ln in enumerate(lines):
            if ln.startswith("- **Governance Failure Diagnostics**:"):
                j = i + 1
                while j < len(lines) and lines[j].startswith("  - "):
                    j += 1
                insert_idx = j
                break
        if insert_idx is None:
            for i, ln in enumerate(lines):
                if re.match(r"^\-\s+\*\*Governance Status[^*]*\*\*:", ln):
                    insert_idx = i + 1
                    break
        if insert_idx is None:
            insert_idx = len(lines)
        lines.insert(insert_idx, disp_line)

    with open(manifest_path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + ("\n" if text.endswith("\n") or True else ""))

    return True, manifest_path, f"UPDATED Governance Disposition on {manifest_path} -> {norm_disp}"


def generate_baseline_manifest(
    baseline: str,
    target_ref: str = "HEAD",
    test_evidence_path: Optional[str] = None,
    governance_status: Optional[str] = None,
    out_path: Optional[str] = None,
    repo_root: str = ".",
    sprint_id: Optional[str] = None,
    allow_failed_governance: bool = False,
    allow_missing_evidence: bool = False,
    prune_stale_branches: bool = False,
    tier2_mode: str = "auto",
    ticket_keys: Optional[List[str]] = None,
    base_ref: str = "develop",
    release_artifacts_path: Optional[str] = None,
    governance_diagnostics: Optional[List[str]] = None,
    governance_disposition: Optional[str] = None,
    state_file: Optional[str] = None,
    lint_status: Optional[str] = None,
    lint_errors: Optional[int] = None,
    lint_seconds: Optional[float] = None,
    lint_xml_path: Optional[str] = None,
    allow_failure: bool = False,
) -> Tuple[bool, str, str]:
    """
    REQ-PRO-119.2 / REQ-PRO-162.2: Generates deterministic docs/releases/<baseline>/manifest.md aggregating
    commit SHA, REQ/TST counts, test evidence (or Merge-Safety Gate per-ticket SHA-256 bundles +
    latest Daily Tier-2 baseline), open risks/deviations, and governance status.
    Refuses with non-zero status if governance fails or test evidence is missing (NONE)
    unless explicitly overridden (ATT-9500 / Finding M16).
    """
    baseline_name = baseline.strip()
    if not baseline_name:
        return False, "", "ERROR: Baseline name cannot be empty."

    norm_disposition = ""
    if governance_disposition is not None:
        ok_disp, norm_disposition, err_disp = parse_governance_disposition(governance_disposition)
        if not ok_disp:
            return False, "", err_disp

    commit_res = _run_git(["rev-parse", "--verify", f"{target_ref}^{{commit}}"], repo_root, check=False)
    if commit_res.returncode != 0:
        return False, "", f"ERROR: Target ref '{target_ref}' is not a valid commit: {commit_res.stderr.strip()}"
    commit_sha = commit_res.stdout.strip()

    subject_res = _run_git(["show", "-s", "--format=%s (%cI)", commit_sha], repo_root, check=False)
    commit_info = subject_res.stdout.strip() if subject_res.returncode == 0 else commit_sha[:8]

    tag_exists = _ref_exists(f"refs/tags/{baseline_name}", repo_root)
    tag_type = "MISSING"
    if tag_exists:
        t_res = _run_git(["cat-file", "-t", f"refs/tags/{baseline_name}"], repo_root, check=False)
        tag_type = t_res.stdout.strip() or "UNKNOWN"

    norm_dir = sanitize_baseline_dirname(baseline_name)
    if baseline_name.startswith(("sprint/", "sprint_")):
        baseline_type = "sprint"
    elif baseline_name.startswith(("weekly/", "weekly_")):
        baseline_type = "weekly"
    else:
        baseline_type = "release"

    req_counts = _parse_master_index_counts(os.path.join(repo_root, "docs", "requirements.md"), "req")
    tst_counts = _parse_master_index_counts(os.path.join(repo_root, "docs", "tests.md"), "tst")
    evidence = _collect_test_evidence(
        repo_root, baseline_name, test_evidence_path=test_evidence_path, sprint_id=sprint_id
    )

    eff_tier2_mode = (tier2_mode or "auto").strip().lower()
    if eff_tier2_mode not in ("auto", TIER2_MODE_MERGE_SAFETY, TIER2_MODE_DAILY):
        return False, "", f"ERROR: Invalid --tier2-mode '{tier2_mode}' (expected auto|merge-safety|daily)."

    gate_info: Optional[Dict[str, Any]] = None
    ticket_bundles: List[Dict[str, Any]] = []
    if baseline_type == "sprint":
        force_arg = None if eff_tier2_mode == "auto" else eff_tier2_mode
        gate_info = determine_tier2_gate_mode(
            baseline_name,
            target_ref=target_ref,
            develop_ref=base_ref,
            repo_root=repo_root,
            force_mode=force_arg,
            state_file=state_file,
        )
        ticket_bundles = _collect_ticket_evidence_bundles(
            repo_root=repo_root,
            target_ref=target_ref,
            base_ref=base_ref,
            ticket_keys=ticket_keys,
        )
        # If explicit sprint evidence exists under auto mode, treat as Daily Tier-2 unless forced merge-safety
        if eff_tier2_mode == "auto" and evidence.get("found"):
            gate_info["mode"] = TIER2_MODE_DAILY
            gate_info["mode_label"] = (
                TIER2_MODE_LABEL_DAILY_ROLLOVER if gate_info.get("rollover") else TIER2_MODE_LABEL_DAILY
            )

    invalid_bundles = [b for b in ticket_bundles if not b.get("valid")]
    valid_bundles = [b for b in ticket_bundles if b.get("valid")]
    is_merge_safety = bool(gate_info and gate_info.get("mode") == TIER2_MODE_MERGE_SAFETY)
    latest_daily = gate_info.get("latest_daily_baseline") if gate_info else None
    has_merge_safety_evidence = is_merge_safety and (bool(valid_bundles) or latest_daily is not None) and not invalid_bundles

    gte_mod = _load_sibling_generate_test_evidence()
    if gte_mod is None:
        return False, "", "ERROR: Unable to load sibling tools/generate_test_evidence.py for lint resolution."
    try:
        has_explicit_lint = (
            lint_status is not None
            or lint_errors is not None
            or lint_seconds is not None
            or lint_xml_path is not None
        )
        if is_merge_safety and not has_explicit_lint:
            if evidence.get("lint_status"):
                lint_info = gte_mod.resolve_lint_evidence(
                    repo_root=repo_root,
                    lint_status=evidence.get("lint_status"),
                    lint_errors=evidence.get("lint_errors"),
                    lint_seconds=evidence.get("lint_seconds"),
                )
            else:
                lint_info = gte_mod.resolve_lint_evidence(
                    repo_root=repo_root,
                    lint_status=gte_mod.LINT_STATUS_SKIPPED,
                )
        else:
            lint_info = gte_mod.resolve_lint_evidence(
                repo_root=repo_root,
                lint_status=lint_status,
                lint_errors=lint_errors,
                lint_seconds=lint_seconds,
                lint_xml_path=lint_xml_path,
            )
            if not has_explicit_lint and not lint_info.get("xml_files") and evidence.get("lint_status"):
                lint_info = gte_mod.resolve_lint_evidence(
                    repo_root=repo_root,
                    lint_status=evidence.get("lint_status"),
                    lint_errors=evidence.get("lint_errors"),
                    lint_seconds=evidence.get("lint_seconds"),
                )
            elif lint_info.get("lint_seconds") is None and evidence.get("lint_seconds") is not None:
                if not has_explicit_lint or lint_info["lint_status"] == evidence.get("lint_status"):
                    lint_info["lint_seconds"] = evidence.get("lint_seconds")
    except ValueError as exc:
        return False, "", f"ERROR: {exc}"

    if (lint_info["lint_errors"] > 0 or lint_info["lint_status"] == "FAIL") and not allow_failure:
        return (
            False,
            "",
            f"ERROR: Android Lint failed (lint_status={lint_info['lint_status']}, "
            f"lint_errors={lint_info['lint_errors']}); refusing to emit baseline manifest '{baseline_name}'. "
            "Fix Android Lint errors first or pass --allow-failure explicitly.",
        )

    risks_devs = _collect_open_risks_and_deviations(repo_root, norm_dir)
    # Pass target_ref (or exact commit_sha when target_ref == "develop") so verify_requirement_governance.py
    # validates the merged baseline commit instead of scanning leftover sprint/* branches (ATT-9900).
    gov_base_ref = commit_sha if target_ref.strip() == "develop" else target_ref.strip()
    gov_status, resolved_gov_diags = _resolve_governance_details(
        repo_root,
        override=governance_status,
        base_ref=gov_base_ref,
        exclude_baseline=baseline_name if baseline_type in ("sprint", "weekly") else None,
    )
    gov_diags: List[str] = []
    for item in list(governance_diagnostics or []) + list(resolved_gov_diags or []):
        cleaned = " ".join(str(item or "").strip().split())
        if cleaned and cleaned not in gov_diags:
            gov_diags.append(cleaned)
    gov_failed = not gov_status.strip().upper().startswith("PASS")

    if not allow_failed_governance and gov_failed:
        diag_suffix = f" Diagnostics: {'; '.join(gov_diags[:3])}" if gov_diags else ""
        return (
            False,
            "",
            f"ERROR: Governance verification failed ({gov_status}); refusing to emit baseline manifest "
            f"(ATT-9500 / M16). Fix governance or pass --allow-failed-governance explicitly.{diag_suffix}",
        )

    if not allow_missing_evidence:
        if is_merge_safety:
            if invalid_bundles:
                bad_list = ", ".join(f"{b['ticket_key']} ({b['summary']})" for b in invalid_bundles)
                return (
                    False,
                    "",
                    f"ERROR: Invalid per-ticket evidence bundle(s) under Merge-Safety Gate for '{baseline_name}': {bad_list}.",
                )
            if not evidence.get("found") and not has_merge_safety_evidence:
                return (
                    False,
                    "",
                    f"ERROR: Test evidence artifact missing (NONE) for baseline '{baseline_name}'; refusing to emit "
                    f"baseline manifest (ATT-9500 / M16). Provide --test-evidence, --tickets with SHA-256 bundles, "
                    f"a prior Daily Tier-2 baseline, or pass --allow-missing-evidence explicitly.",
                )
        elif not evidence.get("found"):
            return (
                False,
                "",
                f"ERROR: Test evidence artifact missing (NONE) for baseline '{baseline_name}'; refusing to emit "
                f"baseline manifest (ATT-9500 / M16). Provide --test-evidence / --sprint-id or pass "
                f"--allow-missing-evidence explicitly.",
            )

    generated_utc = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    target_file = out_path or os.path.join(repo_root, "docs", "releases", norm_dir, "manifest.md")
    os.makedirs(os.path.dirname(target_file), exist_ok=True)

    # Non-blocking remote sync lag & stale local branch hygiene check (ATT-9900 / ATT-10517)
    _, prune_rep, _ = prune_stale_local_branches(
        base_ref="develop", execute=prune_stale_branches, repo_root=repo_root
    )
    remote_sync_info = prune_rep.get("remote_sync") or {}
    remote_ahead = int(remote_sync_info.get("ahead", 0) or 0)
    remote_behind = int(remote_sync_info.get("behind", 0) or 0)
    remote_lag_exceeded = bool(remote_sync_info.get("checked") and remote_ahead > REMOTE_SYNC_LAG_THRESHOLD)

    lines = [
        f"# Baseline Content Manifest: {baseline_name}",
        "",
        f"- **Baseline Tag**: `{baseline_name}` (Type: `{baseline_type}`, Git Tag Type: `{tag_type}`)",
        f"- **Baseline Commit**: `{commit_sha}` — {commit_info}",
        f"- **Generated (UTC)**: `{generated_utc}`",
        f"- **Governance Status (`verify_requirement_governance.py`)**: `{gov_status}`",
    ]
    if gov_failed:
        diag_items = gov_diags or [
            "Diagnostic summary unavailable (explicit --governance-status override without verifier output)."
        ]
        lines.append("- **Governance Failure Diagnostics**:")
        for d_line in diag_items:
            lines.append(f"  - `{d_line}`")
        disp_value = norm_disposition or "PENDING (requires accepted-deviation:<KEY> or fixed-by:<sha>)"
        lines.append(f"- **Governance Disposition**: `{disp_value}`")
    if gate_info:
        lines.append(f"- **Tier-2 Mode**: `{gate_info['mode_label']}`")
        lines.append(
            f"- **Cumulative Diff Base**: `{gate_info.get('cumulative_base_ref') or 'NONE'}` "
            f"({gate_info.get('cumulative_app_count', 0)} `app/` file(s) changed)"
        )

    lines.extend([
        "",
        "## 1. Living Documentation & Traceability Inventory",
        "",
        "| Artifact | Total | Verified | Implemented | Planned |",
        "| :--- | :---: | :---: | :---: | :---: |",
        f"| `docs/requirements.md` | {req_counts['total']} | {req_counts['verified']} | {req_counts['implemented']} | {req_counts['planned']} |",
        f"| `docs/tests.md` | {tst_counts['total']} | {tst_counts['verified']} | {tst_counts['implemented']} | {tst_counts['planned']} |",
        "",
        "## 2. Verification & Test Evidence",
    ])

    if is_merge_safety and not evidence.get("found"):
        lines.append(
            "- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`"
        )
        lines.append(
            f"- **Test Evidence Summary**: Merge-Safety Gate PASS ({len(valid_bundles)} per-ticket bundle(s) verified)"
        )
    else:
        lines.append(f"- **Test Evidence Artifact**: `{evidence['rel_path']}`")
        lines.append(f"- **Test Evidence Summary**: {evidence['summary']}")

    lint_sec_str = (
        f"{float(lint_info['lint_seconds']):.2f}"
        if lint_info.get("lint_seconds") is not None
        else "N/A"
    )
    lines.append(f"- **lint_status**: `{lint_info['lint_status']}`")
    lines.append(f"- **lint_errors**: `{lint_info['lint_errors']}`")
    lines.append(f"- **lint_seconds**: `{lint_sec_str}`")

    if gate_info and latest_daily:
        lines.append(
            f"- **Latest Daily Tier-2 Baseline**: `{latest_daily['manifest_rel']}` "
            f"(`{latest_daily.get('baseline') or 'UNKNOWN'}`, {latest_daily.get('test_evidence_summary') or 'Present'})"
        )
    if ticket_bundles:
        lines.append(f"- **Per-Ticket Evidence Bundles**: {len(ticket_bundles)}")
        for b in ticket_bundles:
            lines.append(f"  - `{b['ticket_key']}`: `{b['bundle_rel']}` — {b['summary']}")

    summary_rel = f"docs/releases/{norm_dir}/verification_summary.md"
    sys5_rel = f"docs/releases/{norm_dir}/sys_verification_record.md"
    if os.path.isfile(os.path.join(repo_root, summary_rel)):
        lines.append(f"- **Release Verification Summary**: `{summary_rel}`")
    if os.path.isfile(os.path.join(repo_root, sys5_rel)):
        lines.append(f"- **SYS.5 Verification Record**: `{sys5_rel}`")

    lines.extend([
        "",
        "## 3. Open Risks & Deviations",
        f"- **Active High/Medium Risks (`docs/management/risk_register.md`)**: {len(risks_devs['risks'])}",
    ])
    for r in risks_devs["risks"]:
        lines.append(f"  - {r}")
    deviations_out = list(risks_devs["deviations"])
    if gov_failed:
        first_diag = gov_diags[0] if gov_diags else "see Governance Failure Diagnostics above"
        disp_suffix = f" [disposition: {norm_disposition}]" if norm_disposition else " [disposition: PENDING]"
        deviations_out.append(f"Governance verification failed ({gov_status}): {first_diag}{disp_suffix}")
    if remote_lag_exceeded:
        deviations_out.append(
            f"origin/develop sync lag exceeds {REMOTE_SYNC_LAG_THRESHOLD} commits: "
            f"local 'develop' is {remote_ahead} commit(s) ahead and {remote_behind} commit(s) behind 'origin/develop'."
        )
    if (lint_info["lint_errors"] > 0 or lint_info["lint_status"] == "FAIL") and allow_failure:
        deviations_out.append(
            f"Android Lint failed (lint_status={lint_info['lint_status']}, "
            f"lint_errors={lint_info['lint_errors']}) [override: --allow-failure]"
        )
    lines.append(f"- **Open Release Deviations**: {len(deviations_out)}")
    for d in deviations_out:
        lines.append(f"  - {d}")
    if remote_lag_exceeded:
        lines.append(
            f"- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is "
            f"`{remote_ahead}` commit(s) ahead (> `{REMOTE_SYNC_LAG_THRESHOLD}` threshold) and "
            f"`{remote_behind}` behind `origin/develop` (`git push origin develop` recommended)."
        )

    rel_art_data = _load_release_artifacts_metadata(repo_root, norm_dir, explicit_path=release_artifacts_path)
    if baseline_type == "release" and rel_art_data:
        play_aab = rel_art_data.get("play_aab") or {}
        play_map = rel_art_data.get("play_mapping") or {}
        os_apk = rel_art_data.get("opensource_apk") or {}
        lines.extend([
            "",
            "## 4. Dual-Flavor Release Artifacts (Play AAB & GitHub Open Source APK)",
            f"- **Google Play Bundle (`playRelease`)**: `{play_aab.get('filename') or 'app-play-release.aab'}` "
            f"(SHA-256: `{play_aab.get('sha256') or 'NONE'}`, Signature Verified: `{bool(play_aab.get('signature_verified'))}`)",
            f"- **Play R8 Mapping**: `{play_map.get('filename') or 'mapping.txt'}` "
            f"(SHA-256: `{play_map.get('sha256') or 'NONE'}`)",
            f"- **GitHub Open Source APK (`opensourceRelease`)**: `{os_apk.get('filename') or 'NONE'}` "
            f"(SHA-256: `{os_apk.get('sha256') or 'NONE'}`, Checksum File: `{os_apk.get('sha256_filename') or 'NONE'}`, "
            f"`apksigner` Verified: `{bool(os_apk.get('signature_verified'))}`, "
            f"`applicationId`: `{os_apk.get('application_id') or 'UNKNOWN'}`, "
            f"`IS_OPEN_SOURCE_BUILD`: `{os_apk.get('is_open_source_build')}`)",
        ])
    lines.append("")

    with open(target_file, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))

    # ATT-10664 / REQ-PRO-177.2: Auto-update Tier-2 recency state on daily/weekly baselines,
    # guarding the default host cache path strictly to the live REPO_ROOT so temp-repo tests stay isolated.
    if (baseline_type == "weekly") or (gate_info and gate_info.get("mode") == TIER2_MODE_DAILY):
        resolved_state, is_explicit_state = _resolve_tier2_state_path(state_file)
        if is_explicit_state or os.path.realpath(repo_root) == os.path.realpath(REPO_ROOT):
            try:
                record_tier2_pass(
                    schicht=baseline_name,
                    mode=TIER2_MODE_DAILY,
                    target_ref=commit_sha,
                    evidence_path=evidence.get("rel_path"),
                    state_file=resolved_state,
                    repo_root=repo_root,
                    recorded_utc=generated_utc,
                )
            except Exception:
                pass

    remote_warn = remote_sync_info.get("warning")
    if remote_lag_exceeded:
        print(
            f"WARNING: origin/develop lag threshold exceeded ({remote_ahead} > {REMOTE_SYNC_LAG_THRESHOLD} commits ahead, "
            f"{remote_behind} behind). Run 'git push origin develop' (and tags) (ATT-10517 / G50-04).",
            file=sys.stderr,
        )
    elif remote_warn:
        print(remote_warn, file=sys.stderr)
    if prune_stale_branches:
        deleted = prune_rep.get("deleted_branches") or []
        if deleted:
            print(f"Pruned {len(deleted)} merged stale local branch(es): {', '.join(deleted)}", file=sys.stderr)
    elif prune_rep.get("stale_merged_count", 0) > 0:
        print(
            f"WARNING: {prune_rep['stale_merged_count']} merged stale local branch(es) detected "
            f"relative to 'develop'. Run 'python3 tools/baseline_manager.py --prune-stale-branches' "
            f"to prune safely.",
            file=sys.stderr,
        )

    return True, target_file, f"GENERATED manifest at {target_file}"


def audit_and_cleanup_branches(
    base_ref: str = "develop",
    execute: bool = False,
    confirm_po: bool = False,
    target_branches: Optional[List[str]] = None,
    repo_root: str = ".",
) -> Tuple[bool, Dict[str, Any], str]:
    """
    REQ-PRO-119.5: Dry-run-by-default branch and tag hygiene audit. Refuses destructive
    execution without --confirm-po and only deletes merged local branches via git branch -d.
    """
    if execute and not confirm_po:
        return (
            False,
            {},
            "ERROR: Destructive cleanup requires explicit --confirm-po authorization (REQ-PRO-119.5).",
        )

    current_branch, wt_branches, merged_local, unmerged_local = _collect_local_branch_status(base_ref, repo_root)
    remote_sync = check_remote_sync_lag(local_ref=base_ref, repo_root=repo_root)

    stale_remote: List[str] = []
    r_res = _run_git(["branch", "-r", "--merged", base_ref], repo_root, check=False)
    if r_res.returncode == 0:
        for line in r_res.stdout.splitlines():
            name = line.strip()
            if not name or "->" in name:
                continue
            short = name.replace("origin/", "", 1)
            if short not in PROTECTED_BRANCHES:
                stale_remote.append(name)

    lightweight_tags: List[str] = []
    tag_collisions: List[str] = []
    t_res = _run_git(["for-each-ref", "--format=%(refname:short) %(objecttype)", "refs/tags"], repo_root, check=False)
    if t_res.returncode == 0:
        for line in t_res.stdout.splitlines():
            parts = line.rsplit(" ", 1)
            if len(parts) != 2:
                continue
            t_name, t_type = parts
            if t_type == "commit":
                lightweight_tags.append(t_name)
            if _ref_exists(f"refs/heads/{t_name}", repo_root) or _ref_exists(f"refs/remotes/origin/{t_name}", repo_root):
                tag_collisions.append(t_name)

    deleted_branches: List[str] = []
    if execute and confirm_po:
        candidates = target_branches if target_branches else merged_local
        for br in candidates:
            if br in PROTECTED_BRANCHES or br == current_branch or br in wt_branches:
                continue
            if br not in merged_local:
                return (
                    False,
                    {"deleted_branches": deleted_branches},
                    f"ERROR: Refusing to delete unmerged or protected branch '{br}' (history preservation invariant).",
                )
            del_res = _run_git(["branch", "-d", br], repo_root, check=False)
            if del_res.returncode != 0:
                return False, {"deleted_branches": deleted_branches}, f"ERROR: git branch -d {br} failed: {del_res.stderr.strip()}"
            deleted_branches.append(br)

    report = {
        "mode": "execute" if (execute and confirm_po) else "dry-run",
        "base_ref": base_ref,
        "merged_local_branches": merged_local,
        "stale_merged_count": len(merged_local),
        "unmerged_local_branches": unmerged_local,
        "unmerged_local_count": len(unmerged_local),
        "stale_remote_branches": stale_remote,
        "lightweight_tags_count": len(lightweight_tags),
        "lightweight_tags": lightweight_tags,
        "tag_branch_collisions": tag_collisions,
        "deleted_branches": deleted_branches,
        "remote_sync": remote_sync,
    }
    msg = (
        f"CLEANUP ({report['mode']}): merged_local={len(merged_local)}, "
        f"stale_remote={len(stale_remote)}, lightweight_tags={len(lightweight_tags)}, "
        f"collisions={len(tag_collisions)}, deleted={len(deleted_branches)}"
    )
    if remote_sync.get("warning"):
        msg = f"{msg}\n{remote_sync['warning']}"
    return True, report, msg


def _read_gradle_version_info(build_gradle_path: str) -> Tuple[str, int]:
    """Reads (versionName, versionCode) from app/build.gradle."""
    with open(build_gradle_path, "r", encoding="utf-8") as f:
        content = f.read()
    m_name = re.search(r'versionName\s*=\s*["\']([^"\']+)["\']', content)
    m_code = _VERSION_CODE_RE.search(content)
    if not m_name or not m_code:
        raise ValueError(f"Could not parse versionName/versionCode from {build_gradle_path}")
    return m_name.group(1).strip(), int(m_code.group(2))


def get_latest_beta_tag_info(repo_root: str = ".") -> Optional[Tuple[str, int]]:
    """Returns (tag_name, unix_timestamp) for latest beta/* tag via %(creatordate:unix)."""
    res = _run_git(["for-each-ref", "--sort=-creatordate", "--format=%(refname:short) %(creatordate:unix)", "refs/tags/beta/*"], repo_root, check=False)
    for line in (res.stdout.splitlines() if res.returncode == 0 else ()):
        parts = line.strip().rsplit(" ", 1)
        if len(parts) == 2 and parts[1].isdigit():
            return parts[0], int(parts[1])
    return None


def count_substantive_commits_since_tag(since_tag: Optional[str], target_ref: str = "HEAD", repo_root: str = ".") -> int:
    """Counts non-merge commits in <since_tag>..<target_ref> excluding pure bump versionCode commits."""
    rev_spec = f"{since_tag}..{target_ref}" if since_tag else target_ref
    res = _run_git(["log", "--no-merges", "--format=%s", rev_spec], repo_root, check=False)
    return 0 if res.returncode != 0 else sum(1 for ln in res.stdout.splitlines() if ln.strip() and not _BETA_BUMP_COMMIT_RE.match(ln.strip()))


def plan_beta_release(schicht_name: str, release_date: Optional[str] = None, force: bool = False, target_ref: str = "HEAD", repo_root: str = ".") -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-144.2: Computes deterministic beta release metadata, no-new-commits guard, and tag collision check."""
    schicht_clean = (schicht_name or "").strip()
    schicht_slug = normalize_schicht_name(schicht_clean)
    if not schicht_slug:
        return False, {}, "ERROR: --schicht must contain at least one alphanumeric character."
    date_str = (release_date or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")).strip()
    if not re.match(r"^\d{4}-\d{2}-\d{2}$", date_str):
        return False, {}, f"ERROR: Invalid --date '{date_str}'. Expected YYYY-MM-DD."
    try:
        version_name, current_vc = _read_gradle_version_info(os.path.join(repo_root, "app", "build.gradle"))
    except (OSError, ValueError) as exc:
        return False, {}, f"ERROR: {exc}"
    base_version = re.sub(r"-dev$", "", version_name)
    beta_tag = f"beta/{date_str}_{schicht_slug}"
    latest_info = get_latest_beta_tag_info(repo_root)
    latest_beta_tag = latest_info[0] if latest_info else None
    substantive = count_substantive_commits_since_tag(latest_beta_tag, target_ref, repo_root)
    should_skip = latest_beta_tag is not None and substantive == 0 and not force
    report = {
        "base_version": base_version, "current_version_code": current_vc, "next_version_code": current_vc + 1,
        "beta_version_name": f"{base_version}-beta.{date_str}", "schicht_name": schicht_clean, "schicht_slug": schicht_slug,
        "release_date": date_str, "beta_tag": beta_tag,
        "play_store_release_name": f"V{base_version}-beta ({date_str} · {schicht_clean})",
        "latest_beta_tag": latest_beta_tag, "commits_since_last_beta": substantive, "should_skip": should_skip, "force": bool(force),
    }
    if not should_skip:
        for ref in (f"refs/tags/{beta_tag}", f"refs/heads/{beta_tag}", f"refs/remotes/origin/{beta_tag}"):
            if _ref_exists(ref, repo_root):
                return False, report, f"ERROR: Ref '{ref}' already exists; overwriting immutable beta tag prohibited (REQ-PRO-119.1)."
    return True, report, f"BETA_PLAN: {'SKIP (no substantive commits)' if should_skip else f'READY ({beta_tag}, vc={current_vc + 1})'}"


def bump_gradle_version_code(next_version_code: int, build_gradle_path: Optional[str] = None, repo_root: str = ".") -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-144.2: Monotonically updates versionCode in app/build.gradle while preserving literal versionName."""
    path = build_gradle_path or os.path.join(repo_root, "app", "build.gradle")
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read()
    except OSError as exc:
        return False, {}, f"ERROR: Cannot read {path}: {exc}"
    m = _VERSION_CODE_RE.search(content)
    if not m:
        return False, {}, f"ERROR: versionCode assignment not found in {path}"
    old_vc = int(m.group(2))
    if next_version_code <= old_vc:
        return False, {"old_version_code": old_vc, "new_version_code": next_version_code}, f"ERROR: Monotonic versionCode violation ({next_version_code} <= {old_vc})."
    with open(path, "w", encoding="utf-8") as f:
        f.write(_VERSION_CODE_RE.sub(rf"\g<1>{next_version_code}", content, count=1))
    return True, {"old_version_code": old_vc, "new_version_code": next_version_code, "path": path}, f"BUMPED: versionCode {old_vc} -> {next_version_code} in {path}"


def _clean_beta_user_subject(raw_subject: str) -> str:
    """Strips internal Jira keys and audit tags from a commit subject for Play Store release notes (ATT-10536)."""
    s = " ".join((raw_subject or "").strip().split())
    s = _BETA_JIRA_PREFIX_RE.sub("", s).strip()
    s = _BETA_AUDIT_CODE_PREFIX_RE.sub("", s).strip()
    s = _BETA_TRAILING_REF_RE.sub("", s).strip()
    return s


def _is_internal_only_commit(sha: str, repo_root: str) -> bool:
    """Returns True when every path modified by `sha` lives under internal tooling/docs/agent directories."""
    if not sha:
        return False
    res = _run_git(["diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha], repo_root, check=False)
    if res.returncode != 0:
        return False
    paths = [p.strip().replace("\\", "/") for p in res.stdout.splitlines() if p.strip()]
    if not paths:
        return False
    return all(p.startswith(_BETA_INTERNAL_ONLY_PREFIXES) for p in paths)


def generate_beta_release_notes(
    schicht_name: str, release_date: Optional[str] = None, since_tag: Optional[str] = None,
    out_dir: str = "build-evidence/beta-whatsnew", max_chars: int = 500, target_ref: str = "HEAD", repo_root: str = ".",
    custom_notes: Optional[str] = None, custom_notes_file: Optional[str] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-144.2 / ATT-10536: Generates <= 500-char user-facing whatsnew-en-US (curated override or filtered highlights)."""
    date_str = (release_date or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")).strip()
    resolved_since = (since_tag or "").strip() or None
    if not resolved_since:
        latest_beta = get_latest_beta_tag_info(repo_root)
        if latest_beta:
            resolved_since = latest_beta[0]
        else:
            v_tags = [t.strip() for t in _run_git(["tag", "-l", "V*", "--sort=-creatordate"], repo_root, check=False).stdout.splitlines() if t.strip()]
            resolved_since = v_tags[0] if v_tags else None

    override_text = None
    if custom_notes_file:
        if not os.path.isfile(custom_notes_file):
            return False, {}, f"ERROR: Custom release notes file not found: '{custom_notes_file}'."
        with open(custom_notes_file, "r", encoding="utf-8") as cf:
            override_text = cf.read().strip()
    elif custom_notes is not None:
        override_text = str(custom_notes).strip()

    if override_text is not None:
        if not override_text:
            return False, {}, "ERROR: Custom beta release notes must be non-empty."
        if len(override_text) > max_chars:
            return False, {"char_count": len(override_text), "max_chars": max_chars}, (
                f"ERROR: Custom beta release notes exceed Play Store limit ({len(override_text)} > {max_chars} chars)."
            )
        os.makedirs(out_dir, exist_ok=True)
        whatsnew_path = os.path.join(out_dir, "whatsnew-en-US")
        with open(whatsnew_path, "w", encoding="utf-8") as f:
            f.write(override_text)
        report = {
            "whatsnew_path": whatsnew_path,
            "char_count": len(override_text),
            "max_chars": max_chars,
            "included_count": len([ln for ln in override_text.splitlines() if ln.strip()]),
            "omitted_count": 0,
            "filtered_internal_count": 0,
            "curated": True,
            "since_tag": resolved_since,
            "notes": override_text,
        }
        return True, report, f"BETA_NOTES: wrote curated {whatsnew_path} ({len(override_text)}/{max_chars} chars)"

    git_args = ["log", "--no-merges", "--format=%H%x1f%s"] + ([f"{resolved_since}..{target_ref}"] if resolved_since else ["-n40", target_ref])
    subjects, seen = [], set()
    filtered_internal = 0
    for raw in _run_git(git_args, repo_root, check=False).stdout.splitlines():
        if "\x1f" in raw:
            sha, raw_subj = raw.split("\x1f", 1)
        else:
            sha, raw_subj = "", raw
        subj = " ".join(raw_subj.strip().split())
        if not subj or _BETA_NOISE_COMMIT_RE.match(subj):
            continue
        if _BETA_INTERNAL_SUBJECT_RE.search(subj) or _is_internal_only_commit(sha.strip(), repo_root):
            filtered_internal += 1
            continue
        cleaned = _clean_beta_user_subject(subj)
        if not cleaned or cleaned in seen:
            continue
        seen.add(cleaned)
        subjects.append(cleaned)
    header = f"What's New ({date_str}):"
    lines, included = [header], 0
    for idx, subj in enumerate(subjects):
        rem = len(subjects) - (idx + 1)
        reserve = len(f"\n... and {rem} more changes.") if rem > 0 else 0
        if len("\n".join(lines + [f"- {subj}"])) + reserve <= max_chars:
            lines.append(f"- {subj}")
            included += 1
        else:
            break
    omitted = len(subjects) - included
    if included == 0:
        notes = f"{header}\n- Maintenance, stability, and test improvements."[:max_chars]
    else:
        if omitted > 0:
            suffix = f"... and {omitted} more change{'s' if omitted != 1 else ''}."
            while len(lines) > 1 and len("\n".join(lines + [suffix])) > max_chars:
                lines.pop()
                included -= 1
                omitted += 1
                suffix = f"... and {omitted} more change{'s' if omitted != 1 else ''}."
            lines.append(suffix)
        notes = "\n".join(lines)[:max_chars]
    os.makedirs(out_dir, exist_ok=True)
    whatsnew_path = os.path.join(out_dir, "whatsnew-en-US")
    with open(whatsnew_path, "w", encoding="utf-8") as f:
        f.write(notes)
    report = {
        "whatsnew_path": whatsnew_path,
        "char_count": len(notes),
        "max_chars": max_chars,
        "included_count": included,
        "omitted_count": omitted,
        "filtered_internal_count": filtered_internal,
        "curated": False,
        "since_tag": resolved_since,
        "notes": notes,
    }
    return True, report, f"BETA_NOTES: wrote {whatsnew_path} ({len(notes)}/{max_chars} chars, {included} items, {omitted} omitted, {filtered_internal} internal filtered)"


def _sha256_file(path: str) -> str:
    """Computes lowercase hex SHA-256 digest of a file."""
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_bundle_signature(aab_path: str) -> Tuple[bool, List[str], str]:
    """REQ-PRO-144.3: Verifies signed AAB JAR signature entries (META-INF/ATRAININ.SF & .RSA)."""
    if not os.path.isfile(aab_path):
        return False, [], f"ERROR: App Bundle not found at '{aab_path}'."
    try:
        with zipfile.ZipFile(aab_path, "r") as zf:
            matched = sorted(n for n in zf.namelist() if _BETA_SIG_ENTRY_RE.match(n))
    except (OSError, zipfile.BadZipFile) as exc:
        return False, [], f"ERROR: Failed to inspect AAB archive '{aab_path}': {exc}"
    exts = {os.path.splitext(n)[1].upper() for n in matched}
    if ".SF" not in exts or ".RSA" not in exts:
        return False, matched, f"ERROR: Signed bundle missing ATRAININ.(RSA|SF) entries in '{aab_path}' (found: {matched})."
    return True, matched, f"SIG_VERIFIED: {', '.join(matched)}"


def _prune_beta_bundle_archives(
    cache_dir: str,
    keep_count: int = DEFAULT_MAX_ARCHIVED_BETA_BUNDLES,
    protected_dirname: Optional[str] = None,
) -> List[str]:
    """Retains at most keep_count most recent beta bundle directories in cache_dir."""
    if keep_count < 1:
        keep_count = 1
    if not os.path.isdir(cache_dir):
        return []
    entries: List[Tuple[int, str]] = []
    for name in os.listdir(cache_dir):
        full = os.path.join(cache_dir, name)
        if os.path.islink(full) or not os.path.isdir(full) or not name.startswith("beta_"):
            continue
        entries.append((os.stat(full).st_mtime_ns, name))
    entries.sort(key=lambda item: (1 if item[1] == protected_dirname else 0, item[0], item[1]), reverse=True)
    pruned: List[str] = []
    for _, name in entries[keep_count:]:
        target = os.path.join(cache_dir, name)
        try:
            shutil.rmtree(target)
            pruned.append(target)
        except OSError:
            pass
    return pruned


def format_beta_handoff_comment(evidence: Dict[str, Any]) -> str:
    """REQ-PRO-144.3: Formats structured Jira audit & PO Play Console upload handoff comment."""
    notes = evidence.get("release_notes", "")
    return (
        f"h4. Play Store Open Testing (Beta) Bundle Staged (Option A)\n"
        f"* Schicht: {evidence.get('schicht_name', '')}\n"
        f"* Commit SHA: {evidence.get('commit_sha', '')}\n"
        f"* Version: {evidence.get('version_name', '')} (versionCode: {evidence.get('version_code', '')})\n"
        f"* Annotated Tag: {evidence.get('beta_tag', '')}\n"
        f"* Play Store Release Name: {evidence.get('play_store_release_name', '')} (Track: Open Testing / beta)\n"
        f"* Signed AAB: `{evidence.get('aab_path', '')}` (SHA-256: `{evidence.get('aab_sha256', '')}`)\n"
        f"* R8 Mapping: `{evidence.get('mapping_path', '')}`\n"
        f"* What's New File: `{evidence.get('whatsnew_path', '')}`\n"
        f"* Evidence JSON: `{evidence.get('evidence_path', '')}`\n"
        f"* Latest Symlink: `{evidence.get('latest_symlink', '')}`\n"
        f"* PO Action: Upload `app-release.aab` + `mapping.txt` to Google Play Console -> Testing -> Open testing (`beta`), paste release name & What's New below.\n"
        f"* What's New (<= 500 chars):\n"
        f"{{code}}\n{notes}\n{{code}}"
    )


def _run_secrets_hygiene_check(repo_root: str) -> Tuple[bool, str]:
    """Runs check_secrets_hygiene.py against repo_root."""
    local_script = os.path.join(repo_root, "tools", "check_secrets_hygiene.py")
    tool_script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "check_secrets_hygiene.py")
    script = local_script if os.path.isfile(local_script) else tool_script
    if not os.path.isfile(script):
        return False, f"ERROR: check_secrets_hygiene.py not found at '{script}'."
    res = subprocess.run(
        [sys.executable, script, "--repo-root", repo_root],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
        timeout=120,
    )
    output = (res.stdout or res.stderr or "").strip()
    return res.returncode == 0, output


def _atomic_copy_file(src_path: str, dest_path: str) -> None:
    """Copies src_path atomically to dest_path via temp file + os.replace."""
    parent = os.path.dirname(os.path.abspath(dest_path))
    os.makedirs(parent, exist_ok=True)
    tmp_path = f"{dest_path}.tmp.{os.getpid()}"
    shutil.copy2(src_path, tmp_path)
    os.replace(tmp_path, dest_path)


def resolve_primary_repo_root(repo_root: str = ".") -> Tuple[str, str, bool]:
    """
    REQ-PRO-144.2: Resolves (current_worktree_root, primary_worktree_root, is_linked_worktree)
    using `git rev-parse --path-format=absolute --git-common-dir`.
    """
    abs_fallback = os.path.abspath(repo_root)
    top_res = _run_git(["rev-parse", "--path-format=absolute", "--show-toplevel"], abs_fallback, check=False)
    current_root = (
        os.path.abspath(top_res.stdout.strip())
        if top_res.returncode == 0 and top_res.stdout.strip()
        else abs_fallback
    )
    common_res = _run_git(["rev-parse", "--path-format=absolute", "--git-common-dir"], abs_fallback, check=False)
    primary_root = current_root
    if common_res.returncode == 0 and common_res.stdout.strip():
        common_dir = os.path.abspath(common_res.stdout.strip())
        if os.path.basename(common_dir) == ".git":
            primary_root = os.path.dirname(common_dir)
    is_linked = os.path.realpath(current_root) != os.path.realpath(primary_root)
    return current_root, primary_root, is_linked


def _parse_properties_map(path: str) -> Dict[str, str]:
    """Parses active key=value entries from a Java .properties file."""
    props: Dict[str, str] = {}
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        for raw_line in f:
            stripped = raw_line.strip()
            if not stripped or stripped.startswith("#") or stripped.startswith("!"):
                continue
            m = re.match(r"^([^=:\s][^=:]*?)\s*[=:]\s*(.*)$", stripped)
            if m:
                props[m.group(1).strip()] = m.group(2).strip()
    return props


def _rewrite_keystore_property(release_bytes: bytes, resolved_keystore: str) -> bytes:
    """Rewrites relative keyStore property lines in release.properties bytes to resolved_keystore."""
    text = release_bytes.decode("utf-8", errors="replace")
    out_lines: List[str] = []
    replaced = False
    for line in text.splitlines(keepends=True):
        m = re.match(r"^(\s*keyStore\s*[=:]\s*)(.*?)(\r?\n?)$", line)
        if m and not line.lstrip().startswith(("#", "!")):
            out_lines.append(f"{m.group(1)}{resolved_keystore}{m.group(3)}")
            replaced = True
        else:
            out_lines.append(line)
    if not replaced:
        sep = "" if not text or text.endswith(("\n", "\r")) else "\n"
        out_lines.append(f"{sep}keyStore={resolved_keystore}\n")
    return "".join(out_lines).encode("utf-8")


def _write_private_file_bytes(dest_path: str, data: bytes) -> None:
    """Atomically writes data to dest_path with strict 0o600 permissions."""
    parent = os.path.dirname(os.path.abspath(dest_path))
    os.makedirs(parent, exist_ok=True)
    tmp_path = f"{dest_path}.tmp.{os.getpid()}"
    fd = os.open(tmp_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    f_obj = None
    try:
        os.chmod(tmp_path, 0o600)
        f_obj = os.fdopen(fd, "wb")
        with f_obj:
            f_obj.write(data)
    except Exception:
        if f_obj is None:
            try:
                os.close(fd)
            except OSError:
                pass
        if os.path.lexists(tmp_path):
            os.unlink(tmp_path)
        raise
    os.chmod(tmp_path, 0o600)
    os.replace(tmp_path, dest_path)
    os.chmod(dest_path, 0o600)


def _prepare_beta_local_configs(
    current_root: str,
    primary_root: str,
    is_linked: bool,
    dry_run: bool = False,
) -> Tuple[bool, List[str], List[str], str]:
    """
    REQ-PRO-144.2: Validates real non-empty secrets.properties (failing closed if missing, empty,
    or identical/default-only vs secrets.defaults.properties), app/google-services.json,
    release.properties, and referenced keyStore (resolved relative to source worktree).
    When running in a linked secondary worktree where any of those gitignored files are absent
    locally and dry_run=False, hydrates them ephemerally with 0o600 permissions and returns
    (True, staged_cleanup_paths, hydrated_rel_paths, "OK").
    """
    def _pick_source(rel_path: str) -> Tuple[Optional[str], bool]:
        local_p = os.path.join(current_root, rel_path)
        if os.path.lexists(local_p):
            return local_p, False
        if is_linked:
            primary_p = os.path.join(primary_root, rel_path)
            if os.path.lexists(primary_p):
                return primary_p, True
        return None, False

    # 1. Validate secrets.properties (fail closed on missing, empty, or matching secrets.defaults.properties)
    secrets_src, secrets_from_primary = _pick_source("secrets.properties")
    if not secrets_src or not os.path.isfile(secrets_src):
        return (
            False,
            [],
            [],
            f"ERROR: Missing real secrets.properties in worktree '{current_root}'"
            + (f" and primary worktree '{primary_root}'" if is_linked else "")
            + ". Refusing silent fallback to secrets.defaults.properties.",
        )
    with open(secrets_src, "rb") as sf:
        secrets_bytes = sf.read()
    secrets_text = secrets_bytes.decode("utf-8", errors="replace")
    if not secrets_bytes or not secrets_text.strip():
        return (
            False,
            [],
            [],
            f"ERROR: secrets.properties at '{secrets_src}' is empty. Refusing silent fallback to secrets.defaults.properties.",
        )
    secrets_map = _parse_properties_map(secrets_src)
    non_empty_secrets = {k: v for k, v in secrets_map.items() if v}
    if not non_empty_secrets:
        return (
            False,
            [],
            [],
            f"ERROR: secrets.properties at '{secrets_src}' contains no active non-empty key=value pairs. "
            "Refusing silent fallback to secrets.defaults.properties.",
        )

    defaults_src, _ = _pick_source("secrets.defaults.properties")
    if defaults_src and os.path.isfile(defaults_src):
        with open(defaults_src, "rb") as df:
            defaults_bytes = df.read()
        defaults_text = defaults_bytes.decode("utf-8", errors="replace")
        if secrets_bytes == defaults_bytes or secrets_text.strip() == defaults_text.strip():
            return (
                False,
                [],
                [],
                f"ERROR: secrets.properties at '{secrets_src}' is identical to secrets.defaults.properties. "
                "Refusing Play Store Beta build with dummy/default secrets.",
            )
        defaults_map = _parse_properties_map(defaults_src)
        if defaults_map and all(v == defaults_map.get(k) for k, v in non_empty_secrets.items()):
            return (
                False,
                [],
                [],
                f"ERROR: secrets.properties at '{secrets_src}' only contains default placeholder values "
                "matching secrets.defaults.properties. Refusing Play Store Beta build with dummy/default secrets.",
            )

    # 2. Validate app/google-services.json
    gs_rel = os.path.join("app", "google-services.json")
    gs_src, gs_from_primary = _pick_source(gs_rel)
    if not gs_src or not os.path.isfile(gs_src):
        return (
            False,
            [],
            [],
            f"ERROR: Missing app/google-services.json in worktree '{current_root}'"
            + (f" and primary worktree '{primary_root}'" if is_linked else "")
            + ".",
        )
    with open(gs_src, "rb") as gf:
        gs_bytes = gf.read()
    if not gs_bytes or not gs_bytes.decode("utf-8", errors="replace").strip():
        return False, [], [], f"ERROR: app/google-services.json at '{gs_src}' is empty."

    # 3. Validate release.properties and referenced keyStore
    rel_src, rel_from_primary = _pick_source("release.properties")
    if not rel_src or not os.path.isfile(rel_src):
        return (
            False,
            [],
            [],
            f"ERROR: Missing release.properties in worktree '{current_root}'"
            + (f" and primary worktree '{primary_root}'" if is_linked else "")
            + ".",
        )
    with open(rel_src, "rb") as rf:
        rel_bytes = rf.read()
    if not rel_bytes or not rel_bytes.decode("utf-8", errors="replace").strip():
        return False, [], [], f"ERROR: release.properties at '{rel_src}' is empty."
    rel_props = _parse_properties_map(rel_src)
    key_alias = rel_props.get("keyAlias", "").strip()
    raw_keystore = rel_props.get("keyStore", "").strip()
    if not key_alias or not raw_keystore:
        return (
            False,
            [],
            [],
            f"ERROR: release.properties at '{rel_src}' must define non-empty keyStore and keyAlias.",
        )

    rel_base_dir = primary_root if rel_from_primary else current_root
    if os.path.isabs(raw_keystore):
        resolved_keystore = raw_keystore
    else:
        resolved_keystore = os.path.abspath(os.path.join(rel_base_dir, raw_keystore))
        if not os.path.isfile(resolved_keystore) and not rel_from_primary and is_linked:
            resolved_keystore = os.path.abspath(os.path.join(primary_root, raw_keystore))

    if not os.path.isfile(resolved_keystore) or os.path.getsize(resolved_keystore) <= 0:
        return (
            False,
            [],
            [],
            f"ERROR: Referenced release keyStore '{raw_keystore}' (resolved: '{resolved_keystore}') "
            "is missing or empty.",
        )

    # 4. Hydrate absent gitignored files into linked secondary worktree with 0o600 permissions
    planned_stages: List[Tuple[str, str, bytes]] = []
    if secrets_from_primary:
        planned_stages.append(("secrets.properties", os.path.join(current_root, "secrets.properties"), secrets_bytes))
    if gs_from_primary:
        planned_stages.append(("app/google-services.json", os.path.join(current_root, gs_rel), gs_bytes))
    if rel_from_primary:
        hydrated_rel_bytes = (
            rel_bytes
            if os.path.isabs(raw_keystore)
            else _rewrite_keystore_property(rel_bytes, resolved_keystore)
        )
        planned_stages.append(("release.properties", os.path.join(current_root, "release.properties"), hydrated_rel_bytes))
    elif not os.path.isabs(raw_keystore) and is_linked:
        local_ks = os.path.abspath(os.path.join(current_root, raw_keystore))
        cur_real = os.path.realpath(current_root)
        local_ks_real = os.path.realpath(local_ks)
        if not os.path.lexists(local_ks) and (local_ks_real.startswith(cur_real + os.sep)):
            with open(resolved_keystore, "rb") as kf:
                planned_stages.append((raw_keystore, local_ks, kf.read()))
    if is_linked:
        local_props_src, local_props_from_primary = _pick_source("local.properties")
        if local_props_from_primary and local_props_src and os.path.isfile(local_props_src):
            with open(local_props_src, "rb") as lpf:
                planned_stages.append(("local.properties", os.path.join(current_root, "local.properties"), lpf.read()))

    if dry_run:
        return True, [], [rel_name for rel_name, _, _ in planned_stages], "OK"

    staged_paths: List[str] = []
    hydrated_rels: List[str] = []
    try:
        for rel_name, dest_path, data in planned_stages:
            _write_private_file_bytes(dest_path, data)
            staged_paths.append(dest_path)
            hydrated_rels.append(rel_name)
    except Exception:
        for p in reversed(staged_paths):
            if os.path.lexists(p):
                try:
                    os.unlink(p)
                except OSError:
                    pass
        raise

    return True, staged_paths, hydrated_rels, "OK"


def _build_beta_bump_commit_message(
    ticket_key: Optional[str],
    next_version_code: int,
    beta_tag: str,
    *,
    agent_role: Optional[str] = None,
    agent_model: Optional[str] = None,
    reviewed_by: Optional[str] = None,
    reviewer_model: Optional[str] = None,
    reviewer_vendor: Optional[str] = None,
    human_approved: Optional[str] = None,
) -> str:
    """Builds the versionCode bump commit message with canonical ATT-9525 agent trailers."""
    commit_subject = (
        f"{ticket_key}: bump versionCode to {next_version_code} for {beta_tag}"
        if ticket_key
        else f"chore(baseline): bump versionCode to {next_version_code} for {beta_tag}"
    )
    resolved_role = (
        (agent_role or "").strip()
        or (os.environ.get("ATT_AGENT_ROLE") or "").strip()
        or (os.environ.get("AGENT_ROLE") or "").strip()
        or (os.environ.get("JIRA_ACTOR") or "").strip()
        or None
    )
    psl = _import_tool_module("parallel_sprint_lock")
    full_msg = psl.format_commit_with_trailers(
        commit_subject,
        agent_role=resolved_role,
        agent_model=agent_model,
        reviewed_by=reviewed_by,
        reviewer_model=reviewer_model,
        reviewer_vendor=reviewer_vendor,
        human_approved=human_approved,
    )
    valid, issues = psl.validate_commit_trailers(full_msg)
    if not valid:
        raise ValueError(f"Missing or invalid commit trailer(s): {', '.join(issues)}")
    return full_msg


def stage_beta_bundle(
    schicht_name: str,
    ticket_key: Optional[str] = None,
    release_date: Optional[str] = None,
    force: bool = False,
    dry_run: bool = False,
    allow_dirty: bool = False,
    allow_non_develop: bool = False,
    cache_dir: Optional[str] = None,
    max_keep: int = DEFAULT_MAX_ARCHIVED_BETA_BUNDLES,
    aab_rel_path: str = DEFAULT_PLAY_RELEASE_AAB_REL,
    mapping_rel_path: str = DEFAULT_PLAY_RELEASE_MAPPING_REL,
    repo_root: str = ".",
    build_runner: Optional[Callable[[List[str], str], subprocess.CompletedProcess]] = None,
    secrets_checker: Optional[Callable[[str], Tuple[bool, str]]] = None,
    agent_role: Optional[str] = None,
    agent_model: Optional[str] = None,
    reviewed_by: Optional[str] = None,
    reviewer_model: Optional[str] = None,
    reviewer_vendor: Optional[str] = None,
    human_approved: Optional[str] = None,
    custom_notes: Optional[str] = None,
    custom_notes_file: Optional[str] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """
    REQ-PRO-144.2 / ATT-10162 / ATT-10320 (Option A):
    Locally builds, signature-verifies, tags, and archives a signed Play Store Open Testing (.aab)
    bundle + R8 mapping.txt + <=500-char whatsnew-en-US + beta_release_evidence.json without gh CLI.
    Hardened for linked secondary git worktrees with fail-closed secrets.properties validation,
    0600 ephemeral config hydration, and guaranteed finally cleanup.
    """
    clean_ticket = (ticket_key or "").strip() or None
    if clean_ticket and not re.match(r"^ATT-\d+$", clean_ticket):
        return False, {}, f"ERROR: Invalid --ticket '{clean_ticket}'. Expected ATT-<digits>."

    if not allow_non_develop:
        br_res = _run_git(["rev-parse", "--abbrev-ref", "HEAD"], repo_root, check=False)
        cur_branch = br_res.stdout.strip() if br_res.returncode == 0 else ""
        if cur_branch != "develop":
            return False, {"branch": cur_branch}, f"ERROR: Must run on clean 'develop' branch (got '{cur_branch}'; pass --allow-non-develop to override)."

    if not allow_dirty:
        st_res = _run_git(["status", "--porcelain"], repo_root, check=False)
        if st_res.returncode != 0:
            return False, {}, f"ERROR: git status failed in '{repo_root}'."
        if st_res.stdout.strip():
            return False, {}, f"ERROR: Working tree is not clean in '{repo_root}'; commit or stash changes first."

    sec_fn = secrets_checker or _run_secrets_hygiene_check
    sec_ok, sec_msg = sec_fn(repo_root)
    if not sec_ok:
        return False, {}, f"ERROR: Secret hygiene check failed: {sec_msg}"

    ok_plan, plan, plan_msg = plan_beta_release(
        schicht_name=schicht_name, release_date=release_date, force=force, target_ref="HEAD", repo_root=repo_root
    )
    if not ok_plan:
        return False, plan, plan_msg
    if plan.get("should_skip"):
        return True, {**plan, "skipped": True, "dry_run": bool(dry_run)}, f"BETA_STAGE: SKIPPED (no substantive commits since {plan.get('latest_beta_tag')})"

    current_root, primary_root, is_linked = resolve_primary_repo_root(repo_root)
    cfg_ok, staged_cleanup_paths, hydrated_rels, cfg_msg = _prepare_beta_local_configs(
        current_root=current_root,
        primary_root=primary_root,
        is_linked=is_linked,
        dry_run=dry_run,
    )
    if not cfg_ok:
        return False, plan, cfg_msg

    try:
        beta_tag = plan["beta_tag"]
        next_vc = plan["next_version_code"]
        beta_version_name = plan["beta_version_name"]
        bundle_dirname = sanitize_baseline_dirname(beta_tag)
        eff_cache_dir = os.path.abspath(os.path.expanduser(cache_dir or get_default_beta_bundle_dir()))
        bundle_dir = os.path.join(eff_cache_dir, bundle_dirname)
        latest_symlink = os.path.join(eff_cache_dir, "latest")
        try:
            commit_msg = _build_beta_bump_commit_message(
                clean_ticket,
                next_vc,
                beta_tag,
                agent_role=agent_role,
                agent_model=agent_model,
                reviewed_by=reviewed_by,
                reviewer_model=reviewer_model,
                reviewer_vendor=reviewer_vendor,
                human_approved=human_approved,
            )
        except ValueError as exc:
            return False, plan, f"ERROR: Invalid commit trailer metadata: {exc}"

        with tempfile.TemporaryDirectory() as tmp_notes_dir:
            ok_notes, notes_rep, notes_msg = generate_beta_release_notes(
                schicht_name=plan["schicht_name"],
                release_date=plan["release_date"],
                since_tag=plan.get("latest_beta_tag"),
                out_dir=tmp_notes_dir,
                max_chars=500,
                target_ref="HEAD",
                repo_root=repo_root,
                custom_notes=custom_notes,
                custom_notes_file=custom_notes_file,
            )
            if not ok_notes:
                return False, plan, notes_msg
            notes_text = notes_rep["notes"]
            tmp_whatsnew = notes_rep["whatsnew_path"]

            if dry_run:
                dry_evidence = {
                    "dry_run": True,
                    "skipped": False,
                    "ticket_key": clean_ticket,
                    "schicht_name": plan["schicht_name"],
                    "schicht_slug": plan["schicht_slug"],
                    "commit_sha": _resolve_git_sha_pair("HEAD", repo_root)[0],
                    "version_code": next_vc,
                    "version_name": beta_version_name,
                    "beta_tag": beta_tag,
                    "play_store_release_name": plan["play_store_release_name"],
                    "tracks": "beta",
                    "commit_message": commit_msg,
                    "primary_worktree": primary_root,
                    "is_linked_worktree": is_linked,
                    "hydrated_configs": hydrated_rels,
                    "archive_dir": bundle_dir,
                    "latest_symlink": latest_symlink,
                    "aab_path": os.path.join(bundle_dir, "app-release.aab"),
                    "mapping_path": os.path.join(bundle_dir, "mapping.txt"),
                    "whatsnew_path": os.path.join(bundle_dir, "whatsnew-en-US"),
                    "evidence_path": os.path.join(bundle_dir, "beta_release_evidence.json"),
                    "release_notes": notes_text,
                }
                dry_evidence["jira_handoff_comment"] = format_beta_handoff_comment(dry_evidence)
                return True, dry_evidence, f"BETA_STAGE (dry-run): READY {beta_tag} (v{beta_version_name} / {next_vc}) -> {bundle_dir}"

            gradle_path = os.path.join(repo_root, "app", "build.gradle")
            with open(gradle_path, "r", encoding="utf-8") as f:
                orig_gradle = f.read()

            def _restore_gradle() -> None:
                with open(gradle_path, "w", encoding="utf-8") as gf:
                    gf.write(orig_gradle)

            pre_bump_sha, _ = _resolve_git_sha_pair("HEAD", repo_root)
            ok_bump, _, bump_msg = bump_gradle_version_code(next_vc, build_gradle_path=gradle_path, repo_root=repo_root)
            if not ok_bump:
                _restore_gradle()
                return False, plan, bump_msg

            gradle_cmd = ["./gradlew", ":app:bundlePlayRelease", f"-PbetaVersionName={beta_version_name}"]
            try:
                if build_runner is not None:
                    build_res = build_runner(gradle_cmd, repo_root)
                else:
                    build_res = subprocess.run(gradle_cmd, cwd=repo_root, capture_output=True, text=True, check=False, timeout=1200)
            except Exception as exc:
                _restore_gradle()
                return False, plan, f"ERROR: Gradle bundlePlayRelease raised exception: {exc}"

            if build_res.returncode != 0:
                _restore_gradle()
                detail = (build_res.stderr or build_res.stdout or "").strip()[-800:]
                return False, plan, f"ERROR: Gradle bundlePlayRelease failed (exit {build_res.returncode}): {detail}"

            src_aab = _resolve_artifact_path(aab_rel_path, DEFAULT_PLAY_RELEASE_AAB_REL, LEGACY_RELEASE_AAB_REL, repo_root)
            sig_ok, sig_entries, sig_msg = verify_bundle_signature(src_aab)
            if not sig_ok:
                _restore_gradle()
                return False, plan, sig_msg

            src_mapping = _resolve_artifact_path(mapping_rel_path, DEFAULT_PLAY_RELEASE_MAPPING_REL, LEGACY_RELEASE_MAPPING_REL, repo_root)
            if not os.path.isfile(src_mapping):
                _restore_gradle()
                return False, plan, f"ERROR: R8 mapping.txt not found at '{src_mapping}'."

            add_res = _run_git(["add", "app/build.gradle"], repo_root, check=False)
            if add_res.returncode != 0:
                _restore_gradle()
                return False, plan, f"ERROR: git add app/build.gradle failed: {add_res.stderr.strip()}"
            commit_res = _run_git(["commit", "-m", commit_msg], repo_root, check=False)
            if commit_res.returncode != 0:
                _run_git(["reset", "HEAD", "app/build.gradle"], repo_root, check=False)
                _restore_gradle()
                return False, plan, f"ERROR: git commit failed: {(commit_res.stderr or commit_res.stdout).strip()}"

            final_sha, short_sha = _resolve_git_sha_pair("HEAD", repo_root)
            tag_msg = f"Play Store Open Testing (beta) {beta_tag} ({plan['schicht_name']}, v{beta_version_name} / {next_vc})"
            try:
                tag_ok, tag_msg_out = create_annotated_tag(beta_tag, target_ref=final_sha, message=tag_msg, repo_root=repo_root)
            except Exception as exc:
                _run_git(["reset", "--hard", pre_bump_sha], repo_root, check=False)
                return False, plan, f"ERROR: Tag creation raised exception ({exc}); rolled back bump commit to {pre_bump_sha}."
            if not tag_ok:
                _run_git(["reset", "--hard", pre_bump_sha], repo_root, check=False)
                return False, plan, tag_msg_out

            os.makedirs(bundle_dir, exist_ok=True)
            dest_aab = os.path.join(bundle_dir, "app-release.aab")
            dest_mapping = os.path.join(bundle_dir, "mapping.txt")
            dest_whatsnew = os.path.join(bundle_dir, "whatsnew-en-US")
            dest_evidence = os.path.join(bundle_dir, "beta_release_evidence.json")
            _atomic_copy_file(src_aab, dest_aab)
            _atomic_copy_file(src_mapping, dest_mapping)
            _atomic_copy_file(tmp_whatsnew, dest_whatsnew)

            evidence: Dict[str, Any] = {
                "dry_run": False,
                "skipped": False,
                "ticket_key": clean_ticket,
                "schicht_name": plan["schicht_name"],
                "schicht_slug": plan["schicht_slug"],
                "pre_bump_sha": pre_bump_sha,
                "commit_sha": final_sha,
                "short_sha": short_sha,
                "version_code": next_vc,
                "version_name": beta_version_name,
                "beta_tag": beta_tag,
                "bundle_dirname": bundle_dirname,
                "play_store_release_name": plan["play_store_release_name"],
                "tracks": "beta",
                "commit_message": commit_msg,
                "primary_worktree": primary_root,
                "is_linked_worktree": is_linked,
                "hydrated_configs": hydrated_rels,
                "archive_dir": bundle_dir,
                "latest_symlink": latest_symlink,
                "aab_path": dest_aab,
                "aab_sha256": _sha256_file(dest_aab),
                "aab_size_bytes": os.path.getsize(dest_aab),
                "mapping_path": dest_mapping,
                "mapping_sha256": _sha256_file(dest_mapping),
                "whatsnew_path": dest_whatsnew,
                "whatsnew_char_count": notes_rep["char_count"],
                "evidence_path": dest_evidence,
                "signature_verified": True,
                "signature_entries": sig_entries,
                "release_notes": notes_text,
                "staged_at_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            }
            evidence["jira_handoff_comment"] = format_beta_handoff_comment(evidence)
            _atomic_write_json(dest_evidence, evidence)
            _atomic_update_symlink(bundle_dirname, latest_symlink)
            _atomic_write_json(os.path.join(eff_cache_dir, "latest.json"), evidence)
            pruned = _prune_beta_bundle_archives(eff_cache_dir, keep_count=max_keep, protected_dirname=bundle_dirname)
            evidence["pruned_bundles"] = pruned
            _atomic_write_json(dest_evidence, evidence)
            _atomic_write_json(os.path.join(eff_cache_dir, "latest.json"), evidence)
            return True, evidence, f"BETA_STAGE: STAGED {beta_tag} (v{beta_version_name} / {next_vc}) -> {bundle_dir} (pruned={len(pruned)})"
    finally:
        for staged_path in reversed(staged_cleanup_paths):
            if os.path.lexists(staged_path):
                try:
                    os.unlink(staged_path)
                except OSError:
                    pass


def _atomic_write_text(target_path: str, content: str) -> None:
    """Atomically writes UTF-8 text via temp file + os.replace."""
    os.makedirs(os.path.dirname(os.path.abspath(target_path)), exist_ok=True)
    tmp_path = f"{target_path}.tmp.{os.getpid()}"
    with open(tmp_path, "w", encoding="utf-8") as f:
        f.write(content)
    os.replace(tmp_path, target_path)


def _import_tool_module(module_name: str):
    """Imports a sibling tools/<module_name>.py module cleanly."""
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    try:
        return __import__(f"tools.{module_name}", fromlist=[module_name])
    except ImportError:
        return __import__(module_name)


def _resolve_release_dossier_dir(release_tag: str, repo_root: str) -> Tuple[bool, Dict[str, str], str]:
    """REQ-PRO-163.1/.2: Single-segment traversal-safe dossier path co-located via normalize_release_tag."""
    raw = (release_tag or "").strip()
    if not raw or raw in (".", "..") or "/" in raw or "\\" in raw or ".." in raw or not re.match(r"^[A-Za-z0-9][A-Za-z0-9._-]*$", raw):
        return False, {}, f"ERROR: Invalid --release '{release_tag}': expected a single safe segment [A-Za-z0-9._-] without '/', '\\', or '..'."
    grvs = _import_tool_module("generate_release_verification_summary")
    _, dossier_tag, version_code = grvs.normalize_release_tag(raw, repo_root=repo_root)
    if not dossier_tag or dossier_tag in (".", "..") or "/" in dossier_tag or "\\" in dossier_tag or ".." in dossier_tag:
        return False, {}, f"ERROR: Normalized dossier tag '{dossier_tag}' is unsafe."
    releases_root = os.path.realpath(os.path.join(repo_root, "docs", "releases"))
    dossier_dir = os.path.realpath(os.path.join(releases_root, dossier_tag))
    if not dossier_dir.startswith(releases_root + os.sep):
        return False, {}, f"ERROR: Resolved release directory '{dossier_dir}' escapes '{releases_root}'."
    return True, {"release_tag": raw, "dossier_tag": dossier_tag, "version_code": version_code or "", "dossier_dir": dossier_dir, "dossier_rel": f"docs/releases/{dossier_tag}"}, "OK"


def _resolve_strict_commit_sha(ref_value: str, repo_root: str, flag_name: str = "--target-ref") -> Tuple[bool, str, str, str]:
    """Fail-closed commit resolution for --target-ref / --from-ref."""
    ref = (ref_value or "").strip()
    if not ref:
        return False, "", "", f"ERROR: {flag_name} cannot be empty."
    full_res = _run_git(["rev-parse", "--verify", f"{ref}^{{commit}}"], repo_root, check=False)
    if full_res.returncode != 0:
        return False, "", "", f"ERROR: Could not resolve {flag_name} '{ref}' to a valid commit: {(full_res.stderr or full_res.stdout or '').strip()}"
    full_sha = full_res.stdout.strip()
    short_res = _run_git(["rev-parse", "--short", full_sha], repo_root, check=False)
    return True, full_sha, (short_res.stdout.strip() if short_res.returncode == 0 else full_sha[:8]), "OK"


def _evaluate_candidate_governance(repo_root: str, target_sha: str, governance_checker: Optional[Callable[[str, str], str]] = None) -> Dict[str, Any]:
    """REQ-PRO-163.1/.2: Runs verify_requirement_governance.py on target_sha (using a clean detached worktree if target_sha != HEAD or dirty)."""
    if governance_checker is not None:
        status = str(governance_checker(repo_root, target_sha) or "").strip() or "FAIL (empty)"
        return {"passed": status.upper().startswith("PASS"), "status": status, "evaluated_in": "injected"}
    head_sha, _ = _resolve_git_sha_pair("HEAD", repo_root)
    st_res = _run_git(["status", "--porcelain"], repo_root, check=False)
    if head_sha and head_sha == target_sha and st_res.returncode == 0 and not st_res.stdout.strip():
        status = _resolve_governance_status(repo_root, base_ref=target_sha)
        return {"passed": status.strip().upper().startswith("PASS"), "status": status, "evaluated_in": "repo_root"}
    tmp_wt = tempfile.mkdtemp(prefix="att_gov_eval_")
    wt_added = False
    try:
        add_res = _run_git(["worktree", "add", "--detach", tmp_wt, target_sha], repo_root, check=False)
        if add_res.returncode != 0:
            return {"passed": False, "status": f"FAIL (detached worktree error: {(add_res.stderr or add_res.stdout or '').strip()})", "evaluated_in": "detached_worktree_failed"}
        wt_added = True
        wt_gov = os.path.join(tmp_wt, "tools", "verify_requirement_governance.py")
        gov_script = wt_gov if os.path.isfile(wt_gov) else os.path.join(repo_root, "tools", "verify_requirement_governance.py")
        if not os.path.isfile(gov_script):
            status = "UNKNOWN (verify_requirement_governance.py not found)"
        else:
            res = subprocess.run([sys.executable, gov_script, "--base-ref", target_sha], cwd=tmp_wt, capture_output=True, text=True, check=False, timeout=120)
            status = "PASS (exit 0)" if res.returncode == 0 else f"FAIL (exit {res.returncode})"
        return {"passed": status.strip().upper().startswith("PASS"), "status": status, "evaluated_in": "detached_worktree"}
    finally:
        if wt_added:
            _run_git(["worktree", "remove", "--force", tmp_wt], repo_root, check=False)
        shutil.rmtree(tmp_wt, ignore_errors=True)


def _validate_approver_and_rationale(approver: Optional[str], decision: Optional[str], raw_rationale: Optional[str]) -> Tuple[bool, Dict[str, str], str]:
    """REQ-PRO-163.2: Enforces human approver (_is_human_approver + blocklist), APPROVED/REJECTED decision, and non-placeholder >=15-char rationale."""
    eff_decision = (decision or "").strip().upper()
    if eff_decision not in ALLOWED_APPROVAL_DECISIONS:
        return False, {}, f"ERROR: Invalid --decision '{decision}': expected {sorted(ALLOWED_APPROVAL_DECISIONS)}."
    eff_approver = (approver or "").strip()
    if not eff_approver or _APPROVAL_APPROVER_BLOCKLIST_RE.search(eff_approver):
        return False, {}, f"ERROR: --approver '{eff_approver}' rejected as empty, non-human, or placeholder identity."
    try:
        vrg = _import_tool_module("verify_requirement_governance")
        if hasattr(vrg, "_is_human_approver") and not vrg._is_human_approver(eff_approver):
            return False, {}, f"ERROR: --approver '{eff_approver}' rejected as non-human or placeholder identity."
    except ImportError:
        pass
    raw_rat = (raw_rationale or "").strip()
    if not raw_rat:
        return False, {}, "ERROR: --rationale is required (literal text or @path/to/file)."
    if raw_rat.startswith("@"):
        rat_path = os.path.expanduser(raw_rat[1:].strip())
        if not rat_path or not os.path.isfile(rat_path):
            return False, {}, f"ERROR: Rationale file not found: '{rat_path}'."
        try:
            with open(rat_path, "r", encoding="utf-8") as rf:
                eff_rationale = rf.read().strip()
        except OSError as exc:
            return False, {}, f"ERROR: Could not read rationale file '{rat_path}': {exc}"
    else:
        eff_rationale = raw_rat
    if len(eff_rationale) < MIN_APPROVAL_RATIONALE_LEN:
        return False, {}, f"ERROR: --rationale must be at least {MIN_APPROVAL_RATIONALE_LEN} characters (got {len(eff_rationale)})."
    if _APPROVAL_RATIONALE_PLACEHOLDER_RE.search(eff_rationale):
        return False, {}, "ERROR: --rationale contains forbidden placeholder text (TBD/TODO/FIXME/N/A/placeholder/<...>/[...])."
    return True, {"approver": eff_approver, "decision": eff_decision, "rationale": eff_rationale}, "OK"


def _extract_active_or_future_sprint(fields: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    """Returns active sprint, else protected/first future sprint, else None (Product Backlog / sprint EMPTY)."""
    sprints = fields.get("customfield_10020") or []
    if not isinstance(sprints, list):
        return None
    active = protected_future = first_future = None
    for sp in sprints:
        if not isinstance(sp, dict):
            continue
        state = str(sp.get("state") or "").strip().lower()
        try:
            sid_int = int(sp["id"]) if sp.get("id") is not None else None
        except (TypeError, ValueError):
            sid_int = None
        if state == "active":
            active = {**sp, "id": sid_int, "state": "active"}
        elif state == "future":
            norm = {**sp, "id": sid_int, "state": "future"}
            if sid_int in PROTECTED_PO_SPRINT_IDS and protected_future is None:
                protected_future = norm
            elif first_future is None:
                first_future = norm
    return active or protected_future or first_future


def _extract_issue_severity(labels: List[str]) -> str:
    lowered = {str(lbl).strip().lower() for lbl in (labels or []) if lbl}
    return next((sev for lbl, sev in _SEVERITY_LABEL_MAP.items() if lbl in lowered), "unspecified")


def _extract_issue_tier(fields: Dict[str, Any], labels: List[str]) -> str:
    hit = next((str(lbl).strip().lower() for lbl in (labels or []) if str(lbl).strip().lower() in _TIER_VALUES), None)
    if hit:
        return hit
    cf = fields.get("customfield_10206")
    low = str((cf.get("value") if isinstance(cf, dict) else cf) or "").strip().lower()
    return low if low in _TIER_VALUES else "unclassified"


def _is_ceremony_or_marker_issue(issue: Dict[str, Any], jira_util_mod=None) -> bool:
    key = str(issue.get("key") or "").strip().upper()
    summary = str((issue.get("fields") or {}).get("summary") or "").strip()
    if key == "ATT-232" or _RELEASE_MARKER_SUMMARY_RE.match(summary) or _SEPARATOR_SUMMARY_RE.match(summary):
        return True
    return bool(jira_util_mod is not None and hasattr(jira_util_mod, "is_ceremony_retro_ticket") and jira_util_mod.is_ceremony_retro_ticket(issue))


def _classify_open_scope_tickets(open_issues: List[Dict[str, Any]], cutline_key: str, included_ticket_keys: set, jira_util_mod=None) -> Dict[str, Any]:
    """REQ-PRO-163.1/.3: Snapshots unmerged open tickets in 447/453/454/Active Schicht/Backlog>cutline (never dumping V5.1+ if cutline missing)."""
    norm_cutline = (cutline_key or DEFAULT_CUTLINE_KEY).strip().upper()
    cutline_idx, cutline_issue = next(((i, iss) for i, iss in enumerate(open_issues or []) if str(iss.get("key") or "").strip().upper() == norm_cutline), (None, None))
    cutline_sprint = _extract_active_or_future_sprint((cutline_issue or {}).get("fields") or {}) if cutline_issue else None
    cutline_in_backlog = bool(cutline_idx is not None and cutline_sprint is None)
    if cutline_idx is None:
        warnings = [f"Cutline marker '{norm_cutline}' not found in open Jira issues; Product Backlog items were NOT guessed/dumped (preserving V5.1+ boundary)."]
    elif cutline_sprint is not None:
        warnings = [f"Cutline marker '{norm_cutline}' is in sprint '{cutline_sprint.get('name') or cutline_sprint.get('id')}' (not Product Backlog); 0 Product Backlog items sliced."]
    else:
        warnings = []
    tickets, by_priority, total_sp = [], {}, 0.0
    by_queue = {"po_approved_447": 0, "po_acceptance_453": 0, "po_systemtest_454": 0, "active_schicht": 0, "backlog_above_cutline": 0}
    by_severity = {"critical": 0, "major": 0, "minor": 0, "unspecified": 0}
    by_tier = {"tier-a": 0, "tier-b": 0, "tier-c": 0, "unclassified": 0}
    for idx, iss in enumerate(open_issues or []):
        key = str(iss.get("key") or "").strip().upper()
        if not key or key == norm_cutline or key in included_ticket_keys or _is_ceremony_or_marker_issue(iss, jira_util_mod):
            continue
        fields = iss.get("fields") or {}
        sp_obj = _extract_active_or_future_sprint(fields)
        sid = sp_obj.get("id") if sp_obj else None
        queue = (
            "active_schicht" if (sp_obj and sp_obj.get("state") == "active")
            else "po_approved_447" if sid == PO_APPROVED_SPRINT_ID
            else "po_acceptance_453" if sid == PO_ACCEPTANCE_SPRINT_ID
            else "po_systemtest_454" if sid == PO_SYSTEMTEST_SPRINT_ID
            else ("backlog_above_cutline" if (sp_obj is None and cutline_in_backlog and idx < cutline_idx) else None)
        )
        if queue is None:
            continue
        labels = list(fields.get("labels") or [])
        sev, tier = _extract_issue_severity(labels), _extract_issue_tier(fields, labels)
        prio = str((fields.get("priority") or {}).get("name") or "Unspecified").strip()
        try:
            sp_val = float(fields["customfield_10016"]) if fields.get("customfield_10016") is not None else None
        except (TypeError, ValueError):
            sp_val = None
        if sp_val is not None:
            total_sp = round(total_sp + sp_val, 1)
        by_queue[queue] += 1
        by_severity[sev] += 1
        by_priority[prio] = by_priority.get(prio, 0) + 1
        by_tier[tier] += 1
        tickets.append({"key": key, "summary": str(fields.get("summary") or "").strip(), "status": str((fields.get("status") or {}).get("name") or "Unknown").strip(), "issuetype": str((fields.get("issuetype") or {}).get("name") or "Unknown").strip(), "queue": queue, "priority": prio, "severity": sev, "tier": tier, "story_points": sp_val})
    return {
        "total_count": len(tickets), "total_sp": round(total_sp, 1), "by_queue": by_queue,
        "by_severity": by_severity, "by_priority": dict(sorted(by_priority.items())), "by_tier": by_tier,
        "tickets": tickets, "cutline_key": norm_cutline, "cutline_found": cutline_in_backlog,
        "cutline_in_backlog": cutline_in_backlog, "cutline_sprint_id": cutline_sprint.get("id") if cutline_sprint else None,
        "cutline_sprint_name": cutline_sprint.get("name") if cutline_sprint else None, "warnings": warnings,
    }


def _collect_included_acceptance_with_sp(from_ref: Optional[str], target_ref: str, repo_root: str, role: str, jira_util_mod, acceptance_checker=None, accepted_issues_fetcher=None) -> Tuple[bool, Dict[str, Any]]:
    """REQ-PRO-163.1/.2: Runs check_release_acceptance via custom issue_fetcher requesting customfield_10016 (jira_util.py untouched)."""
    if acceptance_checker is not None:
        ok, rep = acceptance_checker(from_ref, target_ref, repo_root, role)
        if "accepted_sp" not in rep:
            rep = {**rep, "accepted_sp": round(sum(float(t.get("story_points") or 0.0) for t in (rep.get("accepted_tickets") or [])), 1)}
        return bool(ok), rep
    sp_by_key: Dict[str, Optional[float]] = {}

    def _fetch_with_sp(keys: List[str]) -> List[Dict[str, Any]]:
        if accepted_issues_fetcher is not None:
            fetched = accepted_issues_fetcher(keys) or []
        else:
            cfg = jira_util_mod.get_config()
            fetched = [iss for i in range(0, len(keys), 50) for iss in (jira_util_mod.paged_jql_search(f"key in ({', '.join(keys[i:i+50])})", ["summary", "status", "issuetype", "labels", "customfield_10016"], role=role, config=cfg) or [])]
        for iss in fetched:
            if isinstance(iss, dict) and iss.get("key"):
                raw_sp = (iss.get("fields") or {}).get("customfield_10016")
                try:
                    sp_by_key[iss["key"]] = float(raw_sp) if raw_sp is not None else None
                except (TypeError, ValueError):
                    sp_by_key[iss["key"]] = None
        return fetched

    ok, rep = jira_util_mod.check_release_acceptance(from_ref=from_ref, to_ref=target_ref, repo_root=repo_root, role=role, issue_fetcher=_fetch_with_sp, print_output=False)
    enriched, total_sp = [], 0.0
    for item in rep.get("accepted_tickets") or []:
        sp_val = sp_by_key.get(item["key"])
        if sp_val is not None:
            total_sp = round(total_sp + sp_val, 1)
        enriched.append({**item, "story_points": sp_val})
    return bool(ok), {**rep, "accepted_tickets": enriched, "accepted_sp": round(total_sp, 1)}


def _inspect_weekly_timers_and_deviations(repo_root: str, jira_util_mod, weekly_overdue_checker=None, review_deviations_collector=None) -> Dict[str, Any]:
    if weekly_overdue_checker is not None:
        timer_map = dict(weekly_overdue_checker(repo_root) or {})
    else:
        timer_map = {
            "code_review": bool(jira_util_mod.is_weekly_review_overdue(repo_root=repo_root)),
            "aspice_audit": bool(jira_util_mod.is_weekly_aspice_audit_overdue(repo_root=repo_root)),
            "emulator_sweep": bool(jira_util_mod.is_weekly_emulator_sweep_overdue(repo_root=repo_root)),
            "full_test_suite": bool(jira_util_mod.is_weekly_full_test_suite_overdue(repo_root=repo_root)),
        }
    if review_deviations_collector is not None:
        open_review_devs = list(review_deviations_collector(repo_root) or [])
    else:
        try:
            pws = _import_tool_module("po_weekly_session")
            rdir = os.path.join(repo_root, "docs", "engineering", "reviews")
            open_review_devs = list(pws.collect_open_review_deviations(po_sessions_path=os.path.join(rdir, "po_sessions.jsonl"), reviews_dir=rdir) or [])
        except ImportError:
            open_review_devs = []
    return {
        "weekly_timers": timer_map, "weekly_timers_overdue": sorted(k for k, v in timer_map.items() if v),
        "open_review_deviations": open_review_devs, "emulator_sweep_deviation": _collect_latest_emulator_sweep_deviation(repo_root),
    }


def inspect_release_approval_gates(
    release_tag: str, target_ref: str, from_ref: Optional[str] = None, cutline_key: str = DEFAULT_CUTLINE_KEY,
    repo_root: str = ".", role: str = "coordinator", acceptance_checker=None, accepted_issues_fetcher=None,
    open_issues_fetcher=None, governance_checker=None, weekly_overdue_checker=None, sys5_collector=None,
    verification_gate_checker=None, review_deviations_collector=None, max_dossier_age_days: float = 7.0,
    dossier_freshness_checker=None, freshness_now=None,
) -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-163.1/.2: Inspects hard gates on target_ref and snapshots open Deferred Known Issues & waivers."""
    ok_dir, dir_info, dir_msg = _resolve_release_dossier_dir(release_tag, repo_root)
    if not ok_dir:
        return False, {}, dir_msg
    ok_sha, target_sha, target_short, sha_msg = _resolve_strict_commit_sha(target_ref, repo_root, "--target-ref")
    if not ok_sha:
        return False, {}, sha_msg
    if from_ref and from_ref.strip():
        ok_from, _, _, from_msg = _resolve_strict_commit_sha(from_ref, repo_root, "--from-ref")
        if not ok_from:
            return False, {}, from_msg
    jira_util_mod, grvs = _import_tool_module("jira_util"), _import_tool_module("generate_release_verification_summary")
    acc_ok, acc_rep = _collect_included_acceptance_with_sp(from_ref, target_sha, repo_root, role, jira_util_mod, acceptance_checker, accepted_issues_fetcher)
    gov_res = _evaluate_candidate_governance(repo_root, target_sha, governance_checker=governance_checker)
    sys5_raw = sys5_collector(repo_root, dir_info["release_tag"]) if sys5_collector is not None else grvs.collect_sys5_summary(repo_root, dir_info["release_tag"])
    sys5_devs = list(sys5_raw.get("deviations") or [])
    vs_ok, vs_msgs = verification_gate_checker(repo_root, dir_info["release_tag"]) if verification_gate_checker is not None else grvs.check_release_gate(repo_root, dir_info["release_tag"])
    if open_issues_fetcher is not None:
        open_issues = list(open_issues_fetcher() or [])
    else:
        open_issues = list(jira_util_mod.paged_jql_search(OPEN_RELEASE_SCOPE_JQL, OPEN_RELEASE_SCOPE_FIELDS, role=role, config=jira_util_mod.get_config()) or [])
    included_keys = {str(t.get("key") or "").strip().upper() for t in (acc_rep.get("accepted_tickets") or []) + (acc_rep.get("blocked_tickets") or []) if t.get("key")}
    deferred = _classify_open_scope_tickets(open_issues, cutline_key, included_keys, jira_util_mod)
    waived_items = _inspect_weekly_timers_and_deviations(repo_root, jira_util_mod, weekly_overdue_checker, review_deviations_collector)
    if dossier_freshness_checker is not None:
        freshness_rep = dict(dossier_freshness_checker(repo_root, dir_info["dossier_tag"], target_sha, max_dossier_age_days) or {})
    else:
        vrg = _import_tool_module("verify_requirement_governance")
        freshness_rep = vrg.check_release_dossier_freshness(
            repo_root=repo_root, release_tag=dir_info["dossier_tag"], target_ref=target_sha,
            max_age_days=max_dossier_age_days, now=freshness_now, include_released=True,
        )
    return True, {
        "schema_version": RELEASE_APPROVAL_SCHEMA_VERSION, "release_tag": dir_info["release_tag"],
        "sanitized_release_tag": dir_info["dossier_tag"], "dossier_tag": dir_info["dossier_tag"],
        "dossier_dir": dir_info["dossier_dir"], "dossier_rel": dir_info["dossier_rel"],
        "target_ref": target_ref, "target_commit_sha": target_sha, "target_short_sha": target_short,
        "from_ref": acc_rep.get("from_ref") or from_ref or "",
        "included_scope": {
            "accepted_count": len(acc_rep.get("accepted_tickets") or []),
            "accepted_sp": round(float(acc_rep.get("accepted_sp") or 0.0), 1),
            "ignored_ceremony_count": len(acc_rep.get("ignored_ceremony_keys") or []),
            "accepted_tickets": list(acc_rep.get("accepted_tickets") or []),
        },
        "hard_gates": {
            "release_acceptance": {"passed": bool(acc_ok), "blocked_count": len(acc_rep.get("blocked_tickets") or []), "blocked_tickets": list(acc_rep.get("blocked_tickets") or [])},
            "governance_parity": gov_res,
            "sys5_verification": {"passed": bool(sys5_raw.get("available")) and not sys5_devs, "available": bool(sys5_raw.get("available")), "path": sys5_raw.get("path") or f"{dir_info['dossier_rel']}/sys_verification_record.md", "deviations": sys5_devs},
            "verification_summary": {"passed": bool(vs_ok), "path": f"{dir_info['dossier_rel']}/verification_summary.md", "messages": list(vs_msgs or [])},
        },
        "dossier_freshness": freshness_rep,
        "deferred_known_issues": deferred, "waived_items": waived_items, "_open_issues": open_issues,
    }, "OK"


def render_release_approval_markdown(payload: Dict[str, Any], preview: bool = False) -> str:
    """Renders deterministic Markdown for SPL.2 Management Release Approval preview or signed record."""
    hg, inc, defr, waived, ja = payload["hard_gates"], payload["included_scope"], payload["deferred_known_issues"], payload["waived_items"], payload.get("jira_actions") or {}
    lines = [f"# SPL.2 Management Release Approval: {payload['release_tag']}{' (PREVIEW ONLY — NOT APPROVED)' if preview else ''}", ""]
    if preview:
        lines.extend(["> [!NOTE]", "> **PREVIEW ONLY — NOT APPROVED**: Generated by `prepare-release-approval` for interactive PO review. No approval decision recorded and no Jira tickets modified.", ""])
    lines.extend([
        f"- **Release Tag**: `{payload['release_tag']}` (Dossier: `{payload['dossier_rel']}/`)",
        f"- **Candidate Target Ref**: `{payload['target_ref']}` -> `{payload['target_commit_sha']}` (`{payload['target_short_sha']}`)",
        f"- **Base Release Ref**: `{payload.get('from_ref') or 'N/A'}`",
        f"- **Decision**: **`{payload.get('decision', 'PREVIEW_ONLY')}`**",
        f"- **Approver**: `{payload.get('approver') or 'PENDING PO SIGN-OFF'}`",
        f"- **Recorded (UTC / Local)**: `{payload.get('recorded_at_utc', '')}` / `{payload.get('recorded_at_local', '')}`",
        "", "## 1. Non-Waivable Hard Gate Verification", "", "| Hard Gate | Required | Verdict | Details |", "| :--- | :---: | :---: | :--- |",
    ])
    ra, gp, s5, vs = hg["release_acceptance"], hg["governance_parity"], hg["sys5_verification"], hg["verification_summary"]
    ra_det = f"All {inc['accepted_count']} product ticket(s) in range are `Erledigt`" if ra["passed"] else f"BLOCKED: {ra['blocked_count']} non-`Erledigt`: " + ", ".join(f"{b['key']} [{b['status']}]" for b in (ra.get("blocked_tickets") or [])[:10])
    s5_req, vs_req = bool(hg.get("require_sys5", False)), bool(hg.get("require_verification_summary", False))
    lines.extend([
        f"| `check-release-acceptance` (`Erledigt`-only) | YES | `{'PASS' if ra['passed'] else 'FAIL'}` | {ra_det} |",
        f"| Living-Doc Governance (`verify_requirement_governance.py`) | YES | `{'PASS' if gp['passed'] else 'FAIL'}` | `{gp['status']}` (`{gp.get('evaluated_in', 'repo_root')}`) |",
        f"| `SYS.5` Physical Verification (`sys_verification_record.md`) | {'YES' if s5_req else 'PRE-TAG'} | `{'PASS' if s5['passed'] else ('FAIL' if s5_req else 'PENDING')}` | `{s5['path']}` — {'OK' if s5['passed'] else '; '.join((s5.get('deviations') or ['missing'])[:3])} |",
        f"| `SWE.6` Release Verification (`verification_summary.md`) | {'YES' if vs_req else 'PRE-TAG'} | `{'PASS' if vs['passed'] else ('FAIL' if vs_req else 'PENDING')}` | `{vs['path']}` — {'; '.join((vs.get('messages') or ['missing'])[:2])} |",
    ])
    df_rep = payload.get("dossier_freshness") or {}
    if df_rep:
        df_dos = (df_rep.get("dossiers") or [{}])[0]
        df_stale = bool(df_rep.get("stale", False))
        df_reasons = df_dos.get("stale_reasons") or []
        df_det = (f"STALE (> {df_rep.get('max_age_days', 7.0):g}d / lagging SHA): " + "; ".join(df_reasons[:4])) if df_stale else f"All active artifacts fresh (<= {df_rep.get('max_age_days', 7.0):g}d & current vs `{payload['target_short_sha']}`)"
        lines.append(f"| Release Dossier Freshness (`{payload['dossier_rel']}/`) | ADVISORY | `{'STALE' if df_stale else 'FRESH'}` | {df_det} |")
    lines.extend([
        "", "## 2. Included Human-Accepted Scope (`Erledigt`)",
        f"- **Included Accepted Product Tickets**: `{inc['accepted_count']}` (`{inc['accepted_sp']:.1f}` SP) in `{payload.get('from_ref') or 'ROOT'}..{payload['target_short_sha']}` (Ignored Ceremony: `{inc['ignored_ceremony_count']}`)",
        "", "## 3. Signed Management Rationale", payload.get("rationale") or "_Pending interactive PO rationale (`record-release-approval --rationale ...`)._",
        "", "## 4. Deferred Known Issues Snapshot (Waived Residual Risk for Next Release)",
        f"- **Total Deferred Open Tickets**: `{defr['total_count']}` (`{defr['total_sp']:.1f}` SP) — `Vom PO Freigegeben` (`447`) left **100% untouched** for ongoing `Schichten` on `develop`.",
        f"- **By Queue**: `447={defr['by_queue'].get('po_approved_447', 0)}`, `453={defr['by_queue'].get('po_acceptance_453', 0)}`, `454={defr['by_queue'].get('po_systemtest_454', 0)}`, `active_schicht={defr['by_queue'].get('active_schicht', 0)}`, `backlog_above_cutline={defr['by_queue'].get('backlog_above_cutline', 0)}`",
        f"- **By Severity**: `critical={defr['by_severity'].get('critical', 0)}`, `major={defr['by_severity'].get('major', 0)}`, `minor={defr['by_severity'].get('minor', 0)}`, `unspecified={defr['by_severity'].get('unspecified', 0)}`",
        f"- **By Tier**: `tier-a={defr['by_tier'].get('tier-a', 0)}`, `tier-b={defr['by_tier'].get('tier-b', 0)}`, `tier-c={defr['by_tier'].get('tier-c', 0)}`, `unclassified={defr['by_tier'].get('unclassified', 0)}`",
    ])
    if defr.get("by_priority"):
        lines.append("- **By Priority**: " + ", ".join(f"`{k}={v}`" for k, v in defr["by_priority"].items()))
    for w in defr.get("warnings") or []:
        lines.append(f"- **Warning**: {w}")
    lines.append("")
    if defr["tickets"]:
        lines.extend(["| Key | Queue | Type | Priority | Severity | Tier | SP | Status | Summary |", "| :--- | :--- | :--- | :--- | :--- | :--- | ---: | :--- | :--- |"])
        for t in defr["tickets"]:
            sp_disp = f"{t['story_points']:.1f}" if t.get("story_points") is not None else "-"
            lines.append(f"| `{t['key']}` | `{t['queue']}` | {t['issuetype']} | {t['priority']} | {t['severity']} | {t['tier']} | {sp_disp} | {t['status']} | {str(t.get('summary') or '').replace('|', chr(92) + '|')} |")
    else:
        lines.append("_Zero open unmerged tickets in scope._")
    lines.extend([
        "", "## 5. Waived Weekly Timers & Historical Review Deviations",
        f"- **Overdue Weekly Pillars**: `{', '.join(waived['weekly_timers_overdue']) if waived['weekly_timers_overdue'] else 'NONE'}`",
        f"- **Open PO Review Deviations**: `{len(waived['open_review_deviations'])}`",
    ])
    for dev in waived["open_review_deviations"]:
        lines.append(f"  - `{dev.get('iso_week', '?')}` — `{dev.get('status', 'NOT_PERFORMED')}` ({dev.get('deviation', 'PO session not performed')})")
    if waived.get("emulator_sweep_deviation"):
        lines.append(f"- **Emulator Sweep Deviation**: {waived['emulator_sweep_deviation']}")
    lines.extend([
        "", "## 6. Post-Approval Jira & Cut-Line Audit",
        f"- **Cut-Line Marker (`--cutline-key`)**: `{defr.get('cutline_key')}` (Found: `{defr.get('cutline_found')}`, Advanced: `{bool(ja.get('cutline_advanced', False))}`)",
        f"- **Release Ticket**: `{ja.get('release_ticket') or 'NONE'}` | **Commented Tickets**: `{', '.join(ja.get('commented_tickets') or []) or 'NONE'}`",
        f"- **`Vom PO Freigegeben` (`447`) Mutated**: `{bool(ja.get('queue_447_mutated', False))}`",
    ])
    if ja.get("jira_errors"):
        lines.append(f"- **Jira Post-Approval Errors**: `{'; '.join(ja['jira_errors'])}`")
    lines.append("")
    return "\n".join(lines)


def prepare_release_approval(release_tag: str, target_ref: str, from_ref: Optional[str] = None, cutline_key: str = DEFAULT_CUTLINE_KEY, out_path: Optional[str] = None, repo_root: str = ".", role: str = "coordinator", **seams: Any) -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-163.1: Builds deterministic SPL.2 release approval preview (never fabricates PO approval)."""
    ok, insp, err = inspect_release_approval_gates(release_tag, target_ref, from_ref, cutline_key, repo_root, role, **seams)
    if not ok:
        return False, {}, err
    now_utc = datetime.datetime.now(datetime.timezone.utc)
    payload = {k: v for k, v in insp.items() if not k.startswith("_")}
    payload.update({
        "preview": True, "decision": "PREVIEW_ONLY", "approver": None, "rationale": None,
        "recorded_at_utc": now_utc.strftime("%Y-%m-%dT%H:%M:%SZ"), "recorded_at_local": now_utc.astimezone().isoformat(timespec="seconds"),
        "jira_actions": {"cutline_key": payload["deferred_known_issues"]["cutline_key"], "cutline_advanced": False, "release_ticket": None, "commented_tickets": [], "queue_447_mutated": False},
    })
    markdown = render_release_approval_markdown(payload, preview=True)
    payload["markdown_preview"] = markdown
    if out_path:
        eff_out = out_path if os.path.isabs(out_path) else os.path.join(repo_root, out_path)
        json_out = (eff_out[:-3] + ".json") if eff_out.endswith(".md") else (eff_out + ".json")
        _atomic_write_text(eff_out, markdown)
        _atomic_write_json(json_out, {k: v for k, v in payload.items() if k != "markdown_preview"})
        payload["preview_md_path"], payload["preview_json_path"] = eff_out, json_out
    return True, payload, markdown


def _rank_cutline_at_top_strict(marker_key: str, open_issues: List[Dict[str, Any]], role: str, jira_util_mod, rank_fn=None) -> Dict[str, Any]:
    """REQ-PRO-163.3: Guards marker_key is in Product Backlog (sprint EMPTY, never 447/453/454) and ranks strictly (raising on error)."""
    norm_key = (marker_key or "").strip().upper()
    marker_idx = first_other_idx = first_other_key = None
    for idx, iss in enumerate(open_issues or []):
        k = str(iss.get("key") or "").strip().upper()
        sp_obj = _extract_active_or_future_sprint(iss.get("fields") or {})
        if k == norm_key:
            if sp_obj is not None:
                raise ValueError(f"Refusing --advance-cutline '{norm_key}': ticket is in sprint '{sp_obj.get('name') or sp_obj.get('id')}' (must be in Product Backlog with sprint EMPTY; Rule 9.1).")
            marker_idx = idx
        elif sp_obj is None and first_other_key is None:
            first_other_idx, first_other_key = idx, k
    if marker_idx is None:
        raise ValueError(f"Refusing --advance-cutline '{norm_key}': cut-line marker not found in open Jira issues.")
    if first_other_key is None or (first_other_idx is not None and marker_idx < first_other_idx):
        return {"advanced": True, "already_at_top": True, "ranked_before": first_other_key}
    if rank_fn is not None:
        rank_fn(norm_key, first_other_key)
    else:
        base = jira_util_mod.get_config()["JIRA_URL"].rstrip("/")
        jira_util_mod.jira_request(f"{base}/rest/agile/1.0/issue/rank", method="PUT", payload={"issues": [norm_key], "rankBeforeIssue": first_other_key}, role=role)
    return {"advanced": True, "already_at_top": False, "ranked_before": first_other_key}


def format_release_approval_jira_comment(payload: Dict[str, Any], cutline_advanced: bool, is_cutline_ticket: bool = False) -> str:
    inc, defr, waived = payload["included_scope"], payload["deferred_known_issues"], payload["waived_items"]
    heading = f"h4. SPL.2 Management Release Approval & Cut-Line Advancement ({payload['release_tag']})" if (is_cutline_ticket and cutline_advanced) else f"h4. SPL.2 Management Release Approval ({payload['release_tag']})"
    cut_note = f"Advanced `{defr['cutline_key']}` to top of Product Backlog (`0` open backlog items above cut-line)" if cutline_advanced else f"Not advanced (`{defr['cutline_key']}`)"
    return (
        f"{heading}\n* Decision: *{payload['decision']}* by {payload['approver']} ({payload['recorded_at_utc']})\n"
        f"* Candidate Target: `{payload['target_ref']}` (`{payload['target_commit_sha']}`)\n"
        f"* Included Human-Accepted (`Erledigt`) Scope: {inc['accepted_count']} ticket(s) / {inc['accepted_sp']:.1f} SP\n"
        f"* Deferred Known Issues Snapshot: {defr['total_count']} open ticket(s) / {defr['total_sp']:.1f} SP (critical={defr['by_severity'].get('critical', 0)}, major={defr['by_severity'].get('major', 0)}, minor={defr['by_severity'].get('minor', 0)})\n"
        f"* Waived Overdue Weekly Pillars: {', '.join(waived['weekly_timers_overdue']) if waived['weekly_timers_overdue'] else 'NONE'} | Open PO Review Deviations: {len(waived['open_review_deviations'])}\n"
        f"* `Vom PO Freigegeben` (`447`) Continuity: 100% untouched for ongoing `Schichten` on `develop`\n"
        f"* Cut-Line Marker: {cut_note}\n* Approval Artifact: `{payload.get('artifact_md_rel') or payload['dossier_rel'] + '/management_release_approval.md'}`\n* Signed Rationale: {payload['rationale']}"
    )


def record_release_approval(
    release_tag: str, target_ref: str, approver: str, decision: str, rationale: str,
    from_ref: Optional[str] = None, cutline_key: str = DEFAULT_CUTLINE_KEY, release_ticket: Optional[str] = None,
    advance_cutline: Optional[str] = None, require_sys5: bool = False, require_verification_summary: bool = False,
    out_path: Optional[str] = None, repo_root: str = ".", role: str = "coordinator", rank_fn=None, comment_fn=None, **seams: Any,
) -> Tuple[bool, Dict[str, Any], str]:
    """REQ-PRO-163.2/.3: Fail-closed signed SPL.2 Management Release Approval writer with two-phase atomic Jira truthfulness."""
    ok_val, val_info, val_msg = _validate_approver_and_rationale(approver, decision, rationale)
    if not ok_val:
        return False, {}, val_msg
    eff_cutline_key = (advance_cutline or cutline_key or DEFAULT_CUTLINE_KEY).strip().upper()
    ok_insp, insp, insp_msg = inspect_release_approval_gates(release_tag, target_ref, from_ref, eff_cutline_key, repo_root, role, **seams)
    if not ok_insp:
        return False, {}, insp_msg
    eff_decision, hg = val_info["decision"], insp["hard_gates"]
    hg["require_sys5"], hg["require_verification_summary"] = bool(require_sys5), bool(require_verification_summary)
    gate_failures: List[str] = []
    if not hg["release_acceptance"]["passed"]:
        gate_failures.append(f"check-release-acceptance failed ({hg['release_acceptance']['blocked_count']} non-Erledigt product ticket(s))")
    if not hg["governance_parity"]["passed"]:
        gate_failures.append(f"candidate governance parity failed ({hg['governance_parity']['status']})")
    if require_sys5 and not hg["sys5_verification"]["passed"]:
        gate_failures.append(f"SYS.5 attestation failed ({'; '.join(hg['sys5_verification'].get('deviations') or ['missing'])})")
    if require_verification_summary and not hg["verification_summary"]["passed"]:
        gate_failures.append(f"verification_summary.md gate failed ({'; '.join(hg['verification_summary'].get('messages') or ['missing'])})")
    hg["all_required_passed"], hg["hard_failures"] = (not gate_failures), list(gate_failures)
    blocking_failures = list(gate_failures) if eff_decision == "APPROVED" else []
    if eff_decision == "APPROVED" and advance_cutline:
        adv_key = advance_cutline.strip().upper()
        adv_issue = next((i for i in (insp.get("_open_issues") or []) if str(i.get("key") or "").strip().upper() == adv_key), None)
        adv_sp = _extract_active_or_future_sprint(adv_issue.get("fields") or {}) if adv_issue else None
        if adv_issue is None:
            blocking_failures.append(f"--advance-cutline marker '{adv_key}' not found in open Jira issues")
        elif adv_sp is not None:
            blocking_failures.append(f"--advance-cutline marker '{adv_key}' is in sprint '{adv_sp.get('name') or adv_sp.get('id')}' (must be in Product Backlog; Rule 9.1)")
    if blocking_failures:
        err_msg = "ERROR: Refusing Management Release Approval — non-waivable hard gate(s) failed: " + "; ".join(blocking_failures)
        return False, {**{k: v for k, v in insp.items() if not k.startswith("_")}, "error": err_msg, "hard_failures": blocking_failures}, err_msg

    md_path = (out_path if os.path.isabs(out_path) else os.path.join(repo_root, out_path)) if out_path else os.path.join(insp["dossier_dir"], "management_release_approval.md")
    json_path = ((md_path[:-3] + ".json") if md_path.endswith(".md") else (md_path + ".json")) if out_path else os.path.join(insp["dossier_dir"], "management_release_approval.json")
    now_utc = datetime.datetime.now(datetime.timezone.utc)
    clean_rel_ticket = release_ticket.strip().upper() if release_ticket and release_ticket.strip() else None
    clean_adv_cutline = advance_cutline.strip().upper() if advance_cutline and advance_cutline.strip() else None
    payload = {k: v for k, v in insp.items() if not k.startswith("_")}
    payload.update({
        "preview": False, "decision": eff_decision, "approver": val_info["approver"], "rationale": val_info["rationale"],
        "recorded_at_utc": now_utc.strftime("%Y-%m-%dT%H:%M:%SZ"), "recorded_at_local": now_utc.astimezone().isoformat(timespec="seconds"),
        "artifact_md_path": md_path, "artifact_json_path": json_path,
        "artifact_md_rel": os.path.relpath(md_path, repo_root).replace("\\", "/"), "artifact_json_rel": os.path.relpath(json_path, repo_root).replace("\\", "/"),
        "jira_actions": {"cutline_key": payload["deferred_known_issues"]["cutline_key"], "advance_cutline_requested": clean_adv_cutline, "cutline_advanced": False, "release_ticket": clean_rel_ticket, "commented_tickets": [], "queue_447_mutated": False, "jira_errors": []},
    })
    # Phase A: Truthful pre-Jira atomic write
    _atomic_write_text(md_path, render_release_approval_markdown(payload, preview=False))
    _atomic_write_json(json_path, payload)
    # Phase B: Strict Jira mutations + truthful post-Jira atomic rewrite
    jira_util_mod, jira_errors, cutline_advanced = _import_tool_module("jira_util"), [], False
    if eff_decision == "APPROVED" and clean_adv_cutline:
        try:
            _rank_cutline_at_top_strict(clean_adv_cutline, insp.get("_open_issues") or [], role, jira_util_mod, rank_fn=rank_fn)
            cutline_advanced = True
        except (Exception, SystemExit) as exc:
            jira_errors.append(f"rank {clean_adv_cutline} failed: {exc}")
    comment_targets: List[str] = []
    if not jira_errors:
        if clean_rel_ticket:
            comment_targets.append(clean_rel_ticket)
        if eff_decision == "APPROVED" and clean_adv_cutline and clean_adv_cutline not in comment_targets:
            comment_targets.append(clean_adv_cutline)
    commented: List[str] = []
    for tgt in comment_targets:
        body = format_release_approval_jira_comment(payload, cutline_advanced=cutline_advanced, is_cutline_ticket=bool(clean_adv_cutline and tgt == clean_adv_cutline))
        try:
            if comment_fn is not None:
                comment_fn(tgt, body, role)
            else:
                jira_util_mod.add_comment(tgt, body, role=role)
            commented.append(tgt)
        except (Exception, SystemExit) as exc:
            jira_errors.append(f"comment {tgt} failed: {exc}")
    if clean_adv_cutline or clean_rel_ticket:
        payload["jira_actions"].update({"cutline_advanced": cutline_advanced, "commented_tickets": commented, "jira_errors": jira_errors})
        _atomic_write_text(md_path, render_release_approval_markdown(payload, preview=False))
        _atomic_write_json(json_path, payload)
    if jira_errors:
        err_msg = f"ERROR: Jira post-approval mutation failed ({'; '.join(jira_errors)}). Truthful approval artifact retained at {md_path} and {json_path}."
        return False, {**payload, "error": err_msg}, err_msg
    return True, payload, f"RECORDED {eff_decision} release approval for {payload['release_tag']} ({payload['target_short_sha']}) -> {md_path} (cutline_advanced={cutline_advanced}, commented={commented})"


def _load_release_artifacts_metadata(
    repo_root: str,
    norm_dir: str,
    explicit_path: Optional[str] = None,
) -> Optional[Dict[str, Any]]:
    """Loads staged dual-flavor release_artifacts.json metadata if available."""
    candidates: List[str] = []
    if explicit_path and explicit_path.strip():
        p = explicit_path.strip()
        candidates.append(p if os.path.isabs(p) else os.path.join(repo_root, p))
    else:
        candidates.extend([
            os.path.join(repo_root, "docs", "releases", norm_dir, "release_artifacts.json"),
            os.path.join(repo_root, "build-evidence", "releases", norm_dir, "release_artifacts.json"),
        ])
    for cand in candidates:
        if os.path.isfile(cand):
            try:
                with open(cand, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict):
                    return data
            except (OSError, ValueError):
                return None
    return None


def _find_android_build_tool(tool_name: str, explicit_bin: Optional[str] = None) -> Optional[str]:
    """Locates an Android SDK build-tools binary (e.g. apksigner, aapt2) deterministically."""
    if explicit_bin and explicit_bin.strip():
        cand = os.path.expanduser(explicit_bin.strip())
        return cand if os.path.isfile(cand) else None
    sdk_roots = [
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        os.path.expanduser("~/Android/Sdk"),
    ]
    for sdk_root in sdk_roots:
        if not sdk_root:
            continue
        bt_dir = os.path.join(os.path.expanduser(sdk_root), "build-tools")
        if not os.path.isdir(bt_dir):
            continue
        for ver in sorted(os.listdir(bt_dir), reverse=True):
            cand = os.path.join(bt_dir, ver, tool_name)
            if os.path.isfile(cand):
                return cand
    return shutil.which(tool_name)


def _verify_apk_apksigner(
    apk_path: str,
    apksigner_bin: Optional[str] = None,
    apksigner_runner: Optional[Callable[[List[str]], subprocess.CompletedProcess]] = None,
) -> Tuple[bool, str, str]:
    """Verifies APK signature via Android SDK apksigner verify --verbose (v2+ scheme)."""
    if not os.path.isfile(apk_path) or os.path.getsize(apk_path) <= 0:
        return False, "", f"ERROR: Signed APK not found or empty at '{apk_path}'."
    tool_path = "apksigner" if apksigner_runner is not None and not apksigner_bin else _find_android_build_tool("apksigner", apksigner_bin)
    if not tool_path:
        return False, "", "ERROR: Android SDK 'apksigner' binary not found (set ANDROID_HOME or pass --apksigner)."
    cmd = [tool_path, "verify", "--verbose", apk_path]
    try:
        res = apksigner_runner(cmd) if apksigner_runner is not None else subprocess.run(cmd, capture_output=True, text=True, check=False, timeout=60)
    except (OSError, subprocess.TimeoutExpired) as exc:
        return False, "", f"ERROR: apksigner invocation failed: {exc}"
    combined = ((res.stdout or "") + "\n" + (res.stderr or "")).strip()
    if res.returncode != 0:
        return False, combined, f"ERROR: apksigner verification failed for '{apk_path}' (rc={res.returncode}): {combined[-400:]}"
    m_v2 = re.search(r"Verified using v2 scheme.*?:\s*(true|false)", combined, re.IGNORECASE)
    if m_v2 and m_v2.group(1).lower() != "true":
        return False, combined, f"ERROR: APK '{apk_path}' is missing v2 signature scheme."
    m_signers = re.search(r"Number of signers:\s*(\d+)", combined, re.IGNORECASE)
    if m_signers and int(m_signers.group(1)) < 1:
        return False, combined, f"ERROR: APK '{apk_path}' reported 0 signers."
    return True, combined, "APKSIGNER_VERIFIED (v2 scheme)"


def _inspect_opensource_apk_metadata(
    apk_path: str,
    repo_root: str = ".",
    aapt2_bin: Optional[str] = None,
    inspector: Optional[Callable[[str, str], Dict[str, Any]]] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """
    Verifies opensourceRelease APK identity (applicationId == com.atrainingtracker.opensource)
    and IS_OPEN_SOURCE_BUILD == true flag via injected inspector, aapt2/BuildConfig, or APK binary inspection.
    """
    if inspector is not None:
        info = dict(inspector(apk_path, repo_root) or {})
        app_id = str(info.get("application_id") or "").strip()
        is_os = info.get("is_open_source_build") is True
        if app_id != OPENSOURCE_APPLICATION_ID:
            return False, info, f"ERROR: Open Source APK applicationId mismatch: got '{app_id}', expected '{OPENSOURCE_APPLICATION_ID}'."
        if not is_os:
            return False, info, "ERROR: Open Source APK failed IS_OPEN_SOURCE_BUILD == true verification."
        return True, info, "OK"

    app_id = ""
    aapt2_path = _find_android_build_tool("aapt2", aapt2_bin)
    if aapt2_path:
        res = subprocess.run([aapt2_path, "dump", "badging", apk_path], capture_output=True, text=True, check=False, timeout=30)
        if res.returncode == 0:
            m_pkg = re.search(r"package:\s*name='([^']+)'", res.stdout or "")
            if m_pkg:
                app_id = m_pkg.group(1).strip()

    if not app_id:
        try:
            with zipfile.ZipFile(apk_path, "r") as zf:
                if "AndroidManifest.xml" in zf.namelist():
                    manifest_raw = zf.read("AndroidManifest.xml")
                    utf16_target = OPENSOURCE_APPLICATION_ID.encode("utf-16-le")
                    utf8_target = OPENSOURCE_APPLICATION_ID.encode("utf-8")
                    if utf16_target in manifest_raw or utf8_target in manifest_raw:
                        app_id = OPENSOURCE_APPLICATION_ID
        except (OSError, zipfile.BadZipFile) as exc:
            return False, {}, f"ERROR: Failed to inspect APK '{apk_path}': {exc}"

    if app_id != OPENSOURCE_APPLICATION_ID:
        return False, {"application_id": app_id}, (
            f"ERROR: Open Source APK applicationId mismatch: got '{app_id or 'UNKNOWN'}', expected '{OPENSOURCE_APPLICATION_ID}'."
        )

    is_open_source_build: Optional[bool] = None
    bc_path = os.path.join(repo_root, DEFAULT_OPENSOURCE_BUILDCONFIG_REL)
    if os.path.isfile(bc_path):
        with open(bc_path, "r", encoding="utf-8", errors="replace") as bf:
            bc_text = bf.read()
        m_bc = re.search(r"IS_OPEN_SOURCE_BUILD\s*=\s*(?:Boolean\.parseBoolean\(\"?)?(true|false)", bc_text)
        if m_bc:
            is_open_source_build = m_bc.group(1).lower() == "true"

    if is_open_source_build is None:
        gradle_path = os.path.join(repo_root, "app", "build.gradle")
        if os.path.isfile(gradle_path):
            with open(gradle_path, "r", encoding="utf-8", errors="replace") as gf:
                g_text = gf.read()
            m_os_block = re.search(r"opensource\s*\{([\s\S]*?)\}", g_text)
            if m_os_block:
                m_field = re.search(r'buildConfigField\s+["\']boolean["\']\s*,\s*["\']IS_OPEN_SOURCE_BUILD["\']\s*,\s*["\'](true|false)["\']', m_os_block.group(1))
                if m_field:
                    is_open_source_build = m_field.group(1).lower() == "true"

    if is_open_source_build is not True:
        return False, {"application_id": app_id, "is_open_source_build": is_open_source_build}, (
            f"ERROR: Open Source APK failed IS_OPEN_SOURCE_BUILD == true verification (observed={is_open_source_build})."
        )
    return True, {"application_id": app_id, "is_open_source_build": True}, "OK"


def format_release_artifacts_jira_comment(report: Dict[str, Any]) -> str:
    """Formats a Jira audit comment summarizing dual Play AAB & GitHub Open Source APK artifacts."""
    play_aab = report.get("play_aab") or {}
    play_map = report.get("play_mapping") or {}
    os_apk = report.get("opensource_apk") or {}
    return (
        f"h4. Dual-Flavor Signed Release Artifacts Generated (ATT-10385)\n"
        f"* Version: {report.get('version', '')} (Tag: {report.get('release_tag', '')}, Commit: {report.get('short_sha', '')})\n"
        f"* Google Play Bundle (`playRelease`): `{play_aab.get('path', '')}` (SHA-256: `{play_aab.get('sha256', '')}`, `ATRAININ.(RSA|SF)` verified)\n"
        f"* Play R8 Mapping: `{play_map.get('path', '')}` (SHA-256: `{play_map.get('sha256', '')}`)\n"
        f"* GitHub Open Source APK (`opensourceRelease`): `{os_apk.get('path', '')}` "
        f"(SHA-256: `{os_apk.get('sha256', '')}`, checksum: `{os_apk.get('sha256_path', '')}`, "
        f"`apksigner` v2 verified, `applicationId={os_apk.get('application_id', '')}`, `IS_OPEN_SOURCE_BUILD={os_apk.get('is_open_source_build')}`)"
    )


def stage_release_artifacts(
    version: str,
    tag: Optional[str] = None,
    out_dir: Optional[str] = None,
    aab_rel_path: str = DEFAULT_PLAY_RELEASE_AAB_REL,
    mapping_rel_path: str = DEFAULT_PLAY_RELEASE_MAPPING_REL,
    opensource_apk_rel_path: str = DEFAULT_OPENSOURCE_RELEASE_APK_REL,
    skip_build: bool = False,
    dry_run: bool = False,
    repo_root: str = ".",
    build_runner: Optional[Callable[[List[str], str], subprocess.CompletedProcess]] = None,
    apksigner_bin: Optional[str] = None,
    apksigner_runner: Optional[Callable[[List[str]], subprocess.CompletedProcess]] = None,
    aapt2_bin: Optional[str] = None,
    apk_metadata_inspector: Optional[Callable[[str, str], Dict[str, Any]]] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """
    ATT-10385 / REQ-PRO-168.2: Builds, signature-verifies, and archives both formal release artifacts:
      1. Google Play Bundle (:app:bundlePlayRelease -> app-play-release.aab + mapping.txt, ATRAININ.(RSA|SF) verified)
      2. GitHub Open Source APK (:app:assembleOpensourceRelease -> aTrainingTracker-v<VERSION>-opensource.apk + .sha256,
         apksigner verified + applicationId == com.atrainingtracker.opensource + IS_OPEN_SOURCE_BUILD == true)
    """
    clean_ver = (version or "").strip().lstrip("vV")
    if not clean_ver or "-dev" in clean_ver or not _SEMVER_RELEASE_RE.match(clean_ver):
        return False, {}, f"ERROR: Invalid production --version '{version}'. Expected clean semver without '-dev' (e.g. 5.0.0)."

    release_tag = (tag or f"V{clean_ver}").strip()
    if not release_tag or "/" in release_tag or "\\" in release_tag or ".." in release_tag:
        return False, {}, f"ERROR: Invalid --tag '{release_tag}': expected a single safe tag segment."

    norm_dir = sanitize_baseline_dirname(release_tag)
    eff_out_dir = (
        (out_dir if os.path.isabs(out_dir) else os.path.join(repo_root, out_dir))
        if (out_dir and out_dir.strip())
        else os.path.join(repo_root, "build-evidence", "releases", norm_dir)
    )
    os_apk_filename = f"aTrainingTracker-v{clean_ver}-opensource.apk"
    os_apk_sha_filename = f"{os_apk_filename}.sha256"
    gradle_cmd = ["./gradlew", ":app:bundlePlayRelease", ":app:assembleOpensourceRelease"]
    commit_sha, short_sha = _resolve_git_sha_pair("HEAD", repo_root)

    if dry_run:
        dry_report = {
            "dry_run": True,
            "version": clean_ver,
            "release_tag": release_tag,
            "commit_sha": commit_sha,
            "short_sha": short_sha,
            "gradle_cmd": gradle_cmd,
            "out_dir": eff_out_dir,
            "play_aab": {"filename": "app-play-release.aab", "path": os.path.join(eff_out_dir, "app-play-release.aab")},
            "play_mapping": {"filename": "mapping.txt", "path": os.path.join(eff_out_dir, "mapping.txt")},
            "opensource_apk": {
                "filename": os_apk_filename,
                "sha256_filename": os_apk_sha_filename,
                "path": os.path.join(eff_out_dir, os_apk_filename),
                "sha256_path": os.path.join(eff_out_dir, os_apk_sha_filename),
                "application_id": OPENSOURCE_APPLICATION_ID,
                "is_open_source_build": True,
            },
            "metadata_path": os.path.join(eff_out_dir, "release_artifacts.json"),
        }
        return True, dry_report, f"RELEASE_ARTIFACTS (dry-run): READY {release_tag} (v{clean_ver}) -> {eff_out_dir}"

    if not skip_build:
        try:
            build_res = (
                build_runner(gradle_cmd, repo_root)
                if build_runner is not None
                else subprocess.run(gradle_cmd, cwd=repo_root, capture_output=True, text=True, check=False, timeout=1200)
            )
        except Exception as exc:
            return False, {}, f"ERROR: Dual release Gradle build raised exception: {exc}"
        if build_res.returncode != 0:
            detail = (build_res.stderr or build_res.stdout or "").strip()[-800:]
            return False, {}, f"ERROR: Dual release Gradle build failed (exit {build_res.returncode}): {detail}"

    src_aab = _resolve_artifact_path(aab_rel_path, DEFAULT_PLAY_RELEASE_AAB_REL, LEGACY_RELEASE_AAB_REL, repo_root)
    sig_ok, sig_entries, sig_msg = verify_bundle_signature(src_aab)
    if not sig_ok:
        return False, {}, sig_msg

    src_mapping = _resolve_artifact_path(mapping_rel_path, DEFAULT_PLAY_RELEASE_MAPPING_REL, LEGACY_RELEASE_MAPPING_REL, repo_root)
    if not os.path.isfile(src_mapping) or os.path.getsize(src_mapping) <= 0:
        return False, {}, f"ERROR: Play R8 mapping.txt missing or empty at '{src_mapping}'."

    src_os_apk = _resolve_artifact_path(opensource_apk_rel_path, DEFAULT_OPENSOURCE_RELEASE_APK_REL, None, repo_root)
    apk_sig_ok, apk_sig_out, apk_sig_msg = _verify_apk_apksigner(
        src_os_apk, apksigner_bin=apksigner_bin, apksigner_runner=apksigner_runner
    )
    if not apk_sig_ok:
        return False, {}, apk_sig_msg

    meta_ok, apk_meta, meta_msg = _inspect_opensource_apk_metadata(
        src_os_apk, repo_root=repo_root, aapt2_bin=aapt2_bin, inspector=apk_metadata_inspector
    )
    if not meta_ok:
        return False, apk_meta, meta_msg

    os.makedirs(eff_out_dir, exist_ok=True)
    dest_aab = os.path.join(eff_out_dir, "app-play-release.aab")
    dest_aab_sha = os.path.join(eff_out_dir, "app-play-release.aab.sha256")
    dest_mapping = os.path.join(eff_out_dir, "mapping.txt")
    dest_mapping_sha = os.path.join(eff_out_dir, "mapping.txt.sha256")
    dest_os_apk = os.path.join(eff_out_dir, os_apk_filename)
    dest_os_apk_sha = os.path.join(eff_out_dir, os_apk_sha_filename)
    dest_metadata = os.path.join(eff_out_dir, "release_artifacts.json")

    _atomic_copy_file(src_aab, dest_aab)
    _atomic_copy_file(src_mapping, dest_mapping)
    _atomic_copy_file(src_os_apk, dest_os_apk)

    aab_sha = _sha256_file(dest_aab)
    mapping_sha = _sha256_file(dest_mapping)
    os_apk_sha = _sha256_file(dest_os_apk)

    _atomic_write_text(dest_aab_sha, f"{aab_sha}  app-play-release.aab\n")
    _atomic_write_text(dest_mapping_sha, f"{mapping_sha}  mapping.txt\n")
    _atomic_write_text(dest_os_apk_sha, f"{os_apk_sha}  {os_apk_filename}\n")

    report: Dict[str, Any] = {
        "dry_run": False,
        "version": clean_ver,
        "release_tag": release_tag,
        "commit_sha": commit_sha,
        "short_sha": short_sha,
        "gradle_cmd": gradle_cmd,
        "out_dir": eff_out_dir,
        "staged_at_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "play_aab": {
            "filename": "app-play-release.aab",
            "path": dest_aab,
            "sha256_path": dest_aab_sha,
            "sha256": aab_sha,
            "size_bytes": os.path.getsize(dest_aab),
            "signature_verified": True,
            "signature_entries": sig_entries,
        },
        "play_mapping": {
            "filename": "mapping.txt",
            "path": dest_mapping,
            "sha256_path": dest_mapping_sha,
            "sha256": mapping_sha,
            "size_bytes": os.path.getsize(dest_mapping),
        },
        "opensource_apk": {
            "filename": os_apk_filename,
            "sha256_filename": os_apk_sha_filename,
            "path": dest_os_apk,
            "sha256_path": dest_os_apk_sha,
            "sha256": os_apk_sha,
            "size_bytes": os.path.getsize(dest_os_apk),
            "signature_verified": True,
            "apksigner_detail": apk_sig_out[:400],
            "application_id": apk_meta["application_id"],
            "is_open_source_build": True,
        },
        "metadata_path": dest_metadata,
    }
    report["jira_summary_comment"] = format_release_artifacts_jira_comment(report)
    _atomic_write_json(dest_metadata, report)
    return True, report, f"RELEASE_ARTIFACTS: STAGED {release_tag} (Play AAB + {os_apk_filename}) -> {eff_out_dir}"


def _resolve_prior_iso_week(today: Optional[datetime.date] = None) -> str:
    ref_day = today or datetime.date.today()
    prev_day = ref_day - datetime.timedelta(days=7)
    y, w, _ = prev_day.isocalendar()
    return f"{y}-KW{w:02d}"


def run_weekly_closeout(
    iso_week: Optional[str] = None,
    target_ref: str = "develop",
    repo_root: str = ".",
    role: str = "coordinator",
    qa_model: str = "gemini-4-neon-high",
    qa_vendor: str = "google",
    dry_run: bool = False,
    skip_metrics_backfill: bool = False,
    skip_qa_audit: bool = False,
    skip_scorecard: bool = False,
    post_jira: bool = False,
    allow_missing_evidence: bool = False,
    allow_failed_governance: bool = False,
    metrics_backfill_fn: Optional[Callable[..., Any]] = None,
    qa_audit_fn: Optional[Callable[..., Any]] = None,
    scorecard_fn: Optional[Callable[..., Any]] = None,
    tag_fn: Optional[Callable[..., Tuple[bool, str]]] = None,
    manifest_fn: Optional[Callable[..., Tuple[bool, str, str]]] = None,
) -> Tuple[bool, Dict[str, Any], str]:
    """
    ATT-11007 / REQ-PRO-197.3: Deterministic Monday week-close orchestration executing:
      1) weekly process_metrics.jsonl backfill (Jira completeDate-anchored)
      2) weekly stratified >= 5% QA audit (qa-audit --weekly <YYYY-KWww>)
      3) weekly method_scorecard.py rollup (+ optional Wochen Review & Retro post)
      4) immutable weekly/<YYYY-KWww> annotated SUP.8 tag + docs/releases/weekly_<YYYY-KWww>/manifest.md
    Idempotent across re-runs (never overwrites existing annotated tags or QA audits); fail-closed on errors.
    """
    raw_week = (iso_week or "").strip() or _resolve_prior_iso_week()
    m_wk = re.match(r"^(\d{4})-(?:KW|W)(\d{2})$", raw_week, re.IGNORECASE)
    if not m_wk:
        return False, {}, f"ERROR: Invalid ISO week '{raw_week}' (expected YYYY-KWww)."
    wk_year, wk_num = int(m_wk.group(1)), int(m_wk.group(2))
    if not (1 <= wk_num <= 53):
        return False, {}, f"ERROR: ISO week number out of range in '{raw_week}'."
    week_label = f"{wk_year}-KW{wk_num:02d}"
    baseline_tag = f"weekly/{week_label}"
    qa_audit_rel = f"docs/engineering/qa_audits/weekly_audit_{wk_year}_KW{wk_num:02d}.md"
    manifest_rel = f"docs/releases/weekly_{week_label}/manifest.md"
    qa_audit_abs = os.path.join(repo_root, qa_audit_rel)

    commit_sha, short_sha = _resolve_git_sha_pair(target_ref, repo_root)
    if not commit_sha:
        return False, {}, f"ERROR: Target ref '{target_ref}' is not a valid commit in '{repo_root}'."

    steps: Dict[str, Dict[str, Any]] = {}
    errors: List[str] = []

    # Step 1: Backfill missing closed Schichten for week into process_metrics.jsonl
    if skip_metrics_backfill:
        steps["metrics_backfill"] = {"status": "SKIPPED_BY_FLAG"}
    elif dry_run:
        steps["metrics_backfill"] = {"status": "DRY_RUN", "week": week_label}
    else:
        try:
            if metrics_backfill_fn is not None:
                res_bf = metrics_backfill_fn(week_label, role=role, repo_root=repo_root)
            else:
                ju_mod = _import_tool_module("jira_util")
                res_bf = ju_mod.backfill_week_process_metrics(week_label, role=role, repo_root=repo_root)
            steps["metrics_backfill"] = {"status": "COMPLETED", "result": res_bf}
        except Exception as exc:
            err_msg = f"metrics_backfill failed: {exc}"
            steps["metrics_backfill"] = {"status": "FAILED", "error": str(exc)}
            errors.append(err_msg)

    # Step 2: Stratified >= 5% Weekly QA Audit (qa-audit --weekly <YYYY-KWww>)
    if skip_qa_audit:
        steps["qa_audit"] = {"status": "SKIPPED_BY_FLAG", "path": qa_audit_rel}
    elif os.path.isfile(qa_audit_abs):
        steps["qa_audit"] = {"status": "SKIPPED_EXISTING", "path": qa_audit_rel}
    elif dry_run:
        steps["qa_audit"] = {"status": "DRY_RUN", "path": qa_audit_rel, "model": qa_model, "vendor": qa_vendor}
    else:
        try:
            if qa_audit_fn is not None:
                qa_res = qa_audit_fn(
                    weekly=week_label, role="qa", repo_root=repo_root,
                    model=qa_model, vendor=qa_vendor, allow_detached=True,
                )
            else:
                ju_mod = _import_tool_module("jira_util")
                qa_res = ju_mod.qa_audit(
                    weekly=week_label, role="qa", repo_root=repo_root,
                    model=qa_model, vendor=qa_vendor, allow_detached=True,
                )
            steps["qa_audit"] = {"status": "COMPLETED", "path": qa_audit_rel, "result": qa_res}
        except Exception as exc:
            err_msg = f"qa_audit failed: {exc}"
            steps["qa_audit"] = {"status": "FAILED", "path": qa_audit_rel, "error": str(exc)}
            errors.append(err_msg)

    # Step 3: Weekly Method Scorecard Rollup
    if skip_scorecard:
        steps["method_scorecard"] = {"status": "SKIPPED_BY_FLAG"}
    elif dry_run:
        steps["method_scorecard"] = {"status": "DRY_RUN", "week": week_label, "post_jira": bool(post_jira)}
    elif steps.get("metrics_backfill", {}).get("status") == "FAILED":
        steps["method_scorecard"] = {"status": "BLOCKED_BY_PRIOR_ERROR"}
    else:
        try:
            if scorecard_fn is not None:
                sc_res = scorecard_fn(
                    iso_week=week_label, repo_root=repo_root, ref=target_ref, role=role, post_jira=post_jira,
                )
            else:
                ms_mod = _import_tool_module("method_scorecard")
                pm_path = os.path.join(repo_root, "docs", "engineering", "metrics", "process_metrics.jsonl")
                bl_path = os.path.join(repo_root, "docs", "engineering", "metrics", "baseline_2026-KW47.json")
                ps_path = os.path.join(repo_root, "docs", "engineering", "reviews", "po_sessions.jsonl")
                sc_path = os.path.join(repo_root, "docs", "engineering", "metrics", "method_scorecard.jsonl")
                card = ms_mod.compute_scorecard(
                    iso_week=week_label, repo_root=repo_root, ref=target_ref,
                    baseline_path=bl_path, process_metrics_path=pm_path, po_sessions_path=ps_path,
                    query_jira=True, role=role,
                )
                ms_mod.persist_scorecard_jsonl(card, jsonl_path=sc_path)
                if post_jira:
                    ms_mod.post_scorecard_to_weekly_retro(card, role=role)
                sc_res = {
                    "iso_week": week_label,
                    "schichten_completed": card.get("schichten_completed"),
                    "completed_tickets": (card.get("throughput") or {}).get("completed_tickets"),
                    "completed_story_points": (card.get("throughput") or {}).get("completed_story_points"),
                }
            steps["method_scorecard"] = {"status": "COMPLETED", "result": sc_res}
        except Exception as exc:
            err_msg = f"method_scorecard failed: {exc}"
            steps["method_scorecard"] = {"status": "FAILED", "error": str(exc)}
            errors.append(err_msg)

    # Step 4a: Immutable weekly/<YYYY-KWww> annotated SUP.8 tag
    tag_exists = _ref_exists(f"refs/tags/{baseline_tag}", repo_root)
    if dry_run:
        steps["weekly_tag"] = {
            "status": "SKIPPED_EXISTING" if tag_exists else "DRY_RUN",
            "tag": baseline_tag,
            "target_sha": short_sha,
        }
    elif tag_exists:
        t_res = _run_git(["cat-file", "-t", f"refs/tags/{baseline_tag}"], repo_root, check=False)
        t_type = t_res.stdout.strip()
        if t_type == "tag":
            steps["weekly_tag"] = {"status": "SKIPPED_EXISTING", "tag": baseline_tag, "tag_type": t_type}
        else:
            err_msg = f"weekly_tag failed: existing tag '{baseline_tag}' has non-annotated type '{t_type}'"
            steps["weekly_tag"] = {"status": "FAILED", "tag": baseline_tag, "error": err_msg}
            errors.append(err_msg)
    elif errors:
        steps["weekly_tag"] = {"status": "BLOCKED_BY_PRIOR_ERROR", "tag": baseline_tag}
    else:
        eff_tag_fn = tag_fn or create_annotated_tag
        ok_tag, msg_tag = eff_tag_fn(
            baseline_tag, target_ref=commit_sha, message=f"Weekly baseline {baseline_tag}", repo_root=repo_root,
        )
        if ok_tag:
            steps["weekly_tag"] = {"status": "COMPLETED", "tag": baseline_tag, "message": msg_tag}
        else:
            steps["weekly_tag"] = {"status": "FAILED", "tag": baseline_tag, "error": msg_tag}
            errors.append(f"weekly_tag failed: {msg_tag}")

    # Step 4b: Weekly SUP.8 baseline manifest (docs/releases/weekly_<YYYY-KWww>/manifest.md)
    if dry_run:
        steps["weekly_manifest"] = {"status": "DRY_RUN", "path": manifest_rel}
    elif errors:
        steps["weekly_manifest"] = {"status": "BLOCKED_BY_PRIOR_ERROR", "path": manifest_rel}
    else:
        eff_man_fn = manifest_fn or generate_baseline_manifest
        man_target = baseline_tag if _ref_exists(f"refs/tags/{baseline_tag}", repo_root) else commit_sha
        ok_man, man_path, msg_man = eff_man_fn(
            baseline_tag,
            target_ref=man_target,
            repo_root=repo_root,
            allow_missing_evidence=allow_missing_evidence,
            allow_failed_governance=allow_failed_governance,
        )
        if ok_man:
            steps["weekly_manifest"] = {"status": "COMPLETED", "path": man_path or manifest_rel, "message": msg_man}
        else:
            steps["weekly_manifest"] = {"status": "FAILED", "path": manifest_rel, "error": msg_man}
            errors.append(f"weekly_manifest failed: {msg_man}")

    ok_all = len(errors) == 0
    report = {
        "iso_week": week_label,
        "baseline_tag": baseline_tag,
        "target_ref": target_ref,
        "commit_sha": commit_sha,
        "short_sha": short_sha,
        "dry_run": bool(dry_run),
        "ok": ok_all,
        "steps": steps,
        "errors": errors,
        "allowlisted_artifacts": [
            "docs/engineering/metrics/process_metrics.jsonl",
            "docs/engineering/metrics/method_scorecard.jsonl",
            qa_audit_rel,
            manifest_rel,
        ],
    }
    if ok_all:
        mode_lbl = "DRY-RUN" if dry_run else "COMPLETED"
        msg = f"WEEKLY_CLOSEOUT {mode_lbl}: {week_label} ({baseline_tag} @ {short_sha})"
    else:
        msg = f"WEEKLY_CLOSEOUT FAILED ({week_label}): " + "; ".join(errors)
    return ok_all, report, msg


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="ASPICE SUP.8 Baseline Manager (REQ-PRO-119).")
    parser.add_argument("--repo-root", default=".", help="Repository root path (default: .)")
    parser.add_argument(
        "--prune-stale-branches",
        action="store_true",
        help="Safely prune merged stale local branches via git branch -d (never deletes worktree/unmerged branches).",
    )
    parser.add_argument("--base", default="develop", help="Base integration branch for top-level branch pruning (default: develop)")
    parser.add_argument("--json", action="store_true", help="Print JSON report for top-level branch pruning")
    sub = parser.add_subparsers(dest="command", required=False)

    p_tag = sub.add_parser("tag", help="Create an immutable annotated baseline tag (refuses overwrites/collisions).")
    p_tag.add_argument("baseline", help="Tag name (e.g. sprint/2026-11-17_02_Spät or V5.0.0__273)")
    p_tag.add_argument("--target", default="HEAD", help="Target commit/ref (default: HEAD)")
    p_tag.add_argument("-m", "--message", default=None, help="Annotation message")

    p_man = sub.add_parser("manifest", help="Generate docs/releases/<baseline>/manifest.md.")
    p_man.add_argument("baseline", help="Baseline name/tag")
    p_man.add_argument("--target", default="HEAD", help="Target commit/ref (default: HEAD)")
    p_man.add_argument("--sprint-id", default=None, help="Numeric Jira sprint ID fallback for sprint_<id>.md/json resolution")
    p_man.add_argument("--test-evidence", default=None, help="Explicit test evidence file path")
    p_man.add_argument("--governance-status", default=None, help="Override governance status string")
    p_man.add_argument("--allow-failed-governance", action="store_true", help="Allow manifest emission even if governance verification failed")
    p_man.add_argument("--allow-missing-evidence", action="store_true", help="Allow manifest emission even if test evidence artifact is missing (NONE)")
    p_man.add_argument("--prune-stale-branches", action="store_true", help="Prune merged stale local branches after generating manifest")
    p_man.add_argument("--tier2-mode", choices=["auto", TIER2_MODE_MERGE_SAFETY, TIER2_MODE_DAILY], default="auto", help="Tier-2 gate mode for sprint manifests (default: auto)")
    p_man.add_argument("--tickets", nargs="*", default=None, help="Optional explicit ticket keys (ATT-*) whose SHA-256 evidence bundles should be linked in manifest.md")
    p_man.add_argument("--base-ref", default="develop", help="Base integration branch for Schicht diff & ticket extraction (default: develop)")
    p_man.add_argument("--release-artifacts", default=None, help="Optional path to staged release_artifacts.json for release manifests")
    p_man.add_argument("--governance-disposition", default=None, help="Explicit disposition when Governance Status is FAIL (accepted-deviation:<KEY> or fixed-by:<sha>)")
    p_man.add_argument("--out", default=None, help="Explicit output path")
    p_man.add_argument("--state-file", default=None, help="Optional path to host-local tier2_state.json")
    p_man.add_argument("--lint-status", default=None, help="Android Lint status (PASS, FAIL, SKIPPED, NOT_RUN)")
    p_man.add_argument("--lint-errors", type=int, default=None, help="Non-baseline Android Lint error count")
    p_man.add_argument("--lint-seconds", type=float, default=None, help="Android Lint execution duration in seconds")
    p_man.add_argument("--lint-xml", default=None, help="Explicit path to lint-results-*.xml")
    p_man.add_argument("--allow-failure", action="store_true", help="Allow manifest emission when Android Lint fails or lint_errors > 0")

    p_disp = sub.add_parser("set-manifest-disposition", help="Record accepted-deviation:<KEY> or fixed-by:<sha> on an existing FAIL manifest.md (ATT-10795).")
    p_disp.add_argument("target", help="Baseline name (e.g. sprint/2026-12-19_02_Spät) or path to manifest.md")
    p_disp.add_argument("--disposition", required=True, help="Canonical disposition (accepted-deviation:ATT-<N> or fixed-by:<sha>)")

    p_t2 = sub.add_parser("check-tier2-mode", help="Resolve Ceremony 2 gate mode (merge-safety vs daily), cumulative diff base, and conditional test triggers (ATT-10424).")
    p_t2.add_argument("schicht", help="Closing Schicht or baseline name (e.g. 2026-12-10_03_Nacht or sprint/2026-12-10_02_Spät)")
    p_t2.add_argument("--target", default="HEAD", help="Target commit/ref of the closing Schicht (default: HEAD)")
    p_t2.add_argument("--develop", default="develop", help="Integration branch ref (default: develop)")
    p_t2.add_argument("--max-age-hours", type=float, default=DEFAULT_DAILY_TIER2_MAX_AGE_HOURS, help="Rollover age threshold in hours when 02_Spät is skipped (default: 24.0)")
    p_t2.add_argument("--force-mode", choices=[TIER2_MODE_MERGE_SAFETY, TIER2_MODE_DAILY], default=None, help="Force a specific Tier-2 gate mode")
    p_t2.add_argument("--state-file", default=None, help="Optional path to host-local tier2_state.json")
    p_t2.add_argument("--json", action="store_true", help="Print JSON report")

    p_rec = sub.add_parser("record-tier2-pass", help="Record a completed Daily/Merge-Safety Tier-2 pass into host-local tier2_state.json (ATT-10664).")
    p_rec.add_argument("--schicht", required=True, help="Schicht or weekly baseline name (e.g. 2026-12-25_02_Spät)")
    p_rec.add_argument("--mode", choices=[TIER2_MODE_DAILY, TIER2_MODE_MERGE_SAFETY], default=TIER2_MODE_DAILY, help="Completed Tier-2 gate mode (default: daily)")
    p_rec.add_argument("--sha", "--target", dest="target_ref", default="HEAD", help="Target commit SHA or ref (default: HEAD)")
    p_rec.add_argument("--evidence", default=None, help="Optional test evidence path")
    p_rec.add_argument("--state-file", default=None, help="Optional override path for tier2_state.json")
    p_rec.add_argument("--json", action="store_true", help="Print JSON report")

    p_clean = sub.add_parser("cleanup-audit", help="Dry-run-by-default branch and tag hygiene audit.")
    p_clean.add_argument("--base", default="develop", help="Base integration branch (default: develop)")
    p_clean.add_argument("--execute", action="store_true", help="Delete merged local branches (requires --confirm-po)")
    p_clean.add_argument("--confirm-po", action="store_true", help="Explicit PO confirmation for branch deletion")
    p_clean.add_argument("--prune-stale-branches", action="store_true", help="Safely prune merged stale local branches via git branch -d")
    p_clean.add_argument("--branches", nargs="*", default=None, help="Specific merged local branches to delete")
    p_clean.add_argument("--json", action="store_true", help="Print JSON report")

    p_rel = sub.add_parser(
        "check-release-acceptance",
        help="Verify all product tickets in git release range are human-accepted (Erledigt) in Jira (ATT-9516).",
    )
    p_rel.add_argument("--from-ref", default=None, help="Base release tag/commit (defaults to latest V* tag)")
    p_rel.add_argument("--to-ref", default="HEAD", help="Target release head ref (default: HEAD)")
    p_rel.add_argument("--as", dest="role", default="coordinator", help="Jira actor role (default: coordinator)")
    p_rel.add_argument("--offline", action="store_true", help="Skip live Jira sys_verification_record.md sync check when offline")
    p_rel.add_argument("--json", action="store_true", help="Print JSON report")

    p_arch = sub.add_parser(
        "archive-apk",
        help="Archive a Schicht-stamped debug APK to ~/.cache/att_schicht_apks/, update latest.apk/latest.json, and prune old archives (ATT-9960).",
    )
    p_arch.add_argument("--schicht", required=True, help="Schicht name (e.g. 2026-12-01_01_Früh)")
    p_arch.add_argument("--apk", default=DEFAULT_PLAY_DEBUG_APK_REL, help="Path to built playDebug APK")
    p_arch.add_argument("--sha", default=None, help="Commit SHA or ref (defaults to HEAD)")
    p_arch.add_argument("--version-name", default=None, help="Override stamped versionName")
    p_arch.add_argument("--cache-dir", default=None, help="Override APK cache directory (default: ~/.cache/att_schicht_apks)")
    p_arch.add_argument("--max-keep", type=int, default=DEFAULT_MAX_ARCHIVED_APKS, help="Maximum archived APKs to keep (default: 10)")
    p_arch.add_argument("--install-if-attached", action="store_true", help="Install archived APK onto attached physical phone if connected")
    p_arch.add_argument("--serial", default=None, help="Explicit physical device serial for --install-if-attached")
    p_arch.add_argument("--json", action="store_true", help="Print JSON report")

    p_res = sub.add_parser(
        "resolve-cached-apk",
        help="Check whether ~/.cache/att_schicht_apks/latest.apk matches target SHA for fast PO Review install (ATT-9960).",
    )
    p_res.add_argument("--sha", default=None, help="Expected commit SHA (defaults to short SHA of develop/HEAD)")
    p_res.add_argument("--cache-dir", default=None, help="Override APK cache directory (default: ~/.cache/att_schicht_apks)")
    p_res.add_argument("--serial", default=None, help="Physical device serial for suggested install command")
    p_res.add_argument("--print-path", action="store_true", help="Print only latest.apk path on match")
    p_res.add_argument("--json", action="store_true", help="Print JSON report")

    p_bp = sub.add_parser("beta-release-plan", help="Plan weekly Play Store Open Testing (beta) release metadata & guards (ATT-9982).")
    p_bp.add_argument("--schicht", required=True, help="Schicht name (e.g. 2026-12-01_01_Früh)")
    p_bp.add_argument("--date", default=None, help="Override UTC release date YYYY-MM-DD")
    p_bp.add_argument("--target", default="HEAD", help="Target ref (default: HEAD)")
    p_bp.add_argument("--force", action="store_true", help="Allow beta release even with zero new substantive commits")
    p_bp.add_argument("--json", action="store_true", help="Print JSON report")

    p_bv = sub.add_parser("bump-version-code", help="Monotonically bump versionCode in app/build.gradle (ATT-9982).")
    p_bv.add_argument("--version-code", type=int, required=True, help="Target strictly greater integer versionCode")
    p_bv.add_argument("--build-gradle", default=None, help="Optional path to app/build.gradle")
    p_bv.add_argument("--json", action="store_true", help="Print JSON report")

    p_bn = sub.add_parser("generate-beta-notes", help="Generate <= 500-char whatsnew-en-US per-track beta release notes (ATT-9982).")
    p_bn.add_argument("--schicht", required=True, help="Schicht name")
    p_bn.add_argument("--date", default=None, help="Override UTC date YYYY-MM-DD")
    p_bn.add_argument("--since-tag", default=None, help="Previous beta/* tag ref")
    p_bn.add_argument("--out-dir", default="build-evidence/beta-whatsnew", help="Output directory for whatsnew-en-US")
    p_bn.add_argument("--max-chars", type=int, default=500, help="Maximum Play Store character limit (default: 500)")
    p_bn.add_argument("--target", default="HEAD", help="Target ref (default: HEAD)")
    p_bn.add_argument("--notes", default=None, help="Optional curated user-facing Play Store release notes text (<= max_chars)")
    p_bn.add_argument("--notes-file", default=None, help="Optional file containing curated user-facing Play Store release notes (<= max_chars)")
    p_bn.add_argument("--json", action="store_true", help="Print JSON report")

    p_sb = sub.add_parser("stage-beta-bundle", help="Build, verify, tag, and stage signed Play Store Open Testing (.aab) bundle locally (ATT-10162).")
    p_sb.add_argument("--schicht", required=True, help="Schicht name (e.g. 2026-12-07_02_Spät)")
    p_sb.add_argument("--ticket", default=None, help="Jira ticket key (e.g. ATT-10162)")
    p_sb.add_argument("--date", default=None, help="Override UTC release date YYYY-MM-DD")
    p_sb.add_argument("--force", action="store_true", help="Allow beta build even with zero new substantive commits")
    p_sb.add_argument("--dry-run", action="store_true", help="Validate preconditions, plan, and preview release notes without mutating files or git")
    p_sb.add_argument("--notes", default=None, help="Optional curated user-facing Play Store release notes text (<= 500 chars)")
    p_sb.add_argument("--notes-file", default=None, help="Optional file containing curated user-facing Play Store release notes (<= 500 chars)")
    p_sb.add_argument("--allow-dirty", action="store_true", help="Bypass clean working tree check (testing/override)")
    p_sb.add_argument("--allow-non-develop", action="store_true", help="Bypass 'develop' branch check (testing/override)")
    p_sb.add_argument("--cache-dir", default=None, help="Override archive directory (default: ~/.cache/att_beta_bundles)")
    p_sb.add_argument("--max-keep", type=int, default=DEFAULT_MAX_ARCHIVED_BETA_BUNDLES, help="Max archived beta bundles to retain (default: 10)")
    p_sb.add_argument("--aab", default=DEFAULT_PLAY_RELEASE_AAB_REL, help="Path to built playRelease AAB")
    p_sb.add_argument("--mapping", default=DEFAULT_PLAY_RELEASE_MAPPING_REL, help="Path to playRelease R8 mapping.txt")
    p_sb.add_argument("--as", dest="agent_role", default=None, help="Agent role for ATT-9525 commit trailers (defaults to ATT_AGENT_ROLE / AGENT_ROLE / JIRA_ACTOR / agent1)")
    p_sb.add_argument("--agent-model", default=None, help="Agent model for ATT-9525 commit trailer (defaults to AGENT_MODEL / ATT_AGENT_MODEL / unspecified)")
    p_sb.add_argument("--reviewed-by", default=None, help="Reviewed-by trailer override for ATT-9525 commit trailers")
    p_sb.add_argument("--reviewer-model", default=None, help="Reviewer model for Reviewed-by ATT-9525 commit trailer")
    p_sb.add_argument("--reviewer-vendor", default=None, help="Reviewer vendor for Reviewed-by ATT-9525 commit trailer")
    p_sb.add_argument("--json", action="store_true", help="Print JSON report")

    p_sra = sub.add_parser("stage-release-artifacts", help="Build, verify, and stage dual Play AAB and GitHub Open Source APK release artifacts (ATT-10385).")
    p_sra.add_argument("--version", required=True, help="Clean production versionName without -dev (e.g. 5.0.0)")
    p_sra.add_argument("--tag", default=None, help="Release tag name (defaults to V<version>)")
    p_sra.add_argument("--out-dir", default=None, help="Output directory (defaults to build-evidence/releases/<tag>/)")
    p_sra.add_argument("--aab", default=DEFAULT_PLAY_RELEASE_AAB_REL, help="Path to built playRelease AAB")
    p_sra.add_argument("--mapping", default=DEFAULT_PLAY_RELEASE_MAPPING_REL, help="Path to playRelease R8 mapping.txt")
    p_sra.add_argument("--opensource-apk", default=DEFAULT_OPENSOURCE_RELEASE_APK_REL, help="Path to built opensourceRelease APK")
    p_sra.add_argument("--apksigner", default=None, help="Optional explicit apksigner binary path")
    p_sra.add_argument("--aapt2", default=None, help="Optional explicit aapt2 binary path")
    p_sra.add_argument("--skip-build", action="store_true", help="Verify and stage pre-built artifacts without invoking Gradle")
    p_sra.add_argument("--dry-run", action="store_true", help="Preview dual release staging plan without building or copying files")
    p_sra.add_argument("--json", action="store_true", help="Print JSON report")

    p_pra = sub.add_parser("prepare-release-approval", help="Preview SPL.2 Management Release Approval gates, Deferred Known Issues & waivers (ATT-10381).")
    for flg, kw in (("--release", {"required": True}), ("--target-ref", {"required": True}), ("--from-ref", {"default": None}), ("--cutline-key", {"default": DEFAULT_CUTLINE_KEY}), ("--max-dossier-age-days", {"type": float, "default": 7.0}), ("--out", {"default": None}), ("--as", {"dest": "role", "default": "coordinator"}), ("--json", {"action": "store_true"})):
        p_pra.add_argument(flg, **kw)

    p_rra = sub.add_parser("record-release-approval", help="Record signed SPL.2 Management Release Approval, Deferred Known Issues & cut-line advancement (ATT-10381).")
    for flg, kw in (("--release", {"required": True}), ("--target-ref", {"required": True}), ("--approver", {"required": True}), ("--decision", {"required": True, "choices": sorted(ALLOWED_APPROVAL_DECISIONS)}), ("--rationale", {"required": True}), ("--from-ref", {"default": None}), ("--cutline-key", {"default": DEFAULT_CUTLINE_KEY}), ("--release-ticket", {"default": None}), ("--advance-cutline", {"default": None}), ("--require-sys5", {"action": "store_true"}), ("--require-verification-summary", {"action": "store_true"}), ("--out", {"default": None}), ("--as", {"dest": "role", "default": "coordinator"}), ("--json", {"action": "store_true"})):
        p_rra.add_argument(flg, **kw)

    p_away = sub.add_parser("po-away", help="Manage explicit append-only PO_AWAY (PLANNED_ABSENCE) windows in po_sessions.jsonl (ATT-10665).")
    p_away.add_argument("action", choices=("set", "status", "clear"), help="Action: set, status, or clear")
    p_away.add_argument("--start", default=None, help="Start date YYYY-MM-DD (required for 'set')")
    p_away.add_argument("--end", default=None, help="End date YYYY-MM-DD (required for 'set')")
    p_away.add_argument("--date", default=None, help="Target/effective date YYYY-MM-DD (for 'status' or 'clear'; defaults to today)")
    p_away.add_argument("--note", default="", help="Optional absence or return note")
    p_away.add_argument("--po-sessions", default=None, help="Optional override path to po_sessions.jsonl")
    p_away.add_argument("--json", action="store_true", help="Print JSON output")

    p_sb_doc = sub.add_parser("stamp-baseline", help="Milestone-scoped or on-demand human-gated Last-Approved-Baseline batch doc stamping (ATT-10665).")
    p_sb_doc.add_argument("--milestone", default=None, help="Release milestone label (e.g. V5.0.0-rc1, V5.0.0)")
    p_sb_doc.add_argument("--week", default=None, help="Optional ISO week label (YYYY-KWww) when stamping an on-demand weekly session")
    p_sb_doc.add_argument("--baseline-sha", required=True, help="Git commit SHA anchored in po_sessions.jsonl")
    p_sb_doc.add_argument("--approver", default="", help="Authentic named human PO approver")
    p_sb_doc.add_argument("--doc", action="append", default=None, help="Specific governed doc path(s) to stamp")
    p_sb_doc.add_argument("--all", action="store_true", help="Stamp all governed DOC-* work products")
    p_sb_doc.add_argument("--confirm-human-po", action="store_true", help="Explicit confirmation of live human PO authorization (REQ-PRO-120)")
    p_sb_doc.add_argument("--as", dest="role", default="human", help="Actor role (default: human; autonomous agent roles rejected)")
    p_sb_doc.add_argument("--po-sessions", default=None, help="Optional override path to po_sessions.jsonl")
    p_sb_doc.add_argument("--json", action="store_true", help="Print JSON output")

    p_wc = sub.add_parser(
        "weekly-closeout",
        help="Deterministic Monday weekly closeout: backfill process_metrics.jsonl, qa-audit --weekly, method_scorecard rollup, and weekly/<YYYY-KWww> SUP.8 tag + manifest (ATT-11007).",
    )
    p_wc.add_argument("--week", default=None, help="Target ISO week YYYY-KWww (defaults to prior ISO week)")
    p_wc.add_argument("--target", default="develop", help="Target git ref for weekly baseline tag/manifest (default: develop)")
    p_wc.add_argument("--qa-model", default="gemini-4-neon-high", help="QA audit model identifier (default: gemini-4-neon-high)")
    p_wc.add_argument("--qa-vendor", default="google", help="QA audit vendor (default: google)")
    p_wc.add_argument("--as", dest="role", default="coordinator", help="Coordinator role for backfill/scorecard (default: coordinator)")
    p_wc.add_argument("--dry-run", action="store_true", help="Preview closeout plan without mutating git or files")
    p_wc.add_argument("--skip-metrics-backfill", action="store_true", help="Skip Jira weekly process_metrics.jsonl backfill")
    p_wc.add_argument("--skip-qa-audit", action="store_true", help="Skip weekly stratified QA audit")
    p_wc.add_argument("--skip-scorecard", action="store_true", help="Skip weekly method_scorecard rollup")
    p_wc.add_argument("--post-jira", action="store_true", help="Post weekly scorecard comment onto Wochen Review & Retro")
    p_wc.add_argument("--allow-missing-evidence", action="store_true", help="Pass --allow-missing-evidence to weekly manifest generation")
    p_wc.add_argument("--allow-failed-governance", action="store_true", help="Pass --allow-failed-governance to weekly manifest generation")
    p_wc.add_argument("--json", action="store_true", help="Print JSON report")

    args = parser.parse_args(argv)
    if args.command is None:
        if args.prune_stale_branches:
            ok, report, msg = prune_stale_local_branches(
                base_ref=args.base, execute=True, repo_root=args.repo_root
            )
            if args.json and ok:
                print(json.dumps(report, indent=2, ensure_ascii=False))
            else:
                print(msg, file=sys.stdout if ok else sys.stderr)
            return 0 if ok else 1
        parser.error("the following arguments are required: command")

    if args.command == "tag":
        ok, msg = create_annotated_tag(args.baseline, target_ref=args.target, message=args.message, repo_root=args.repo_root)
        print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "manifest":
        ok, _, msg = generate_baseline_manifest(
            args.baseline,
            target_ref=args.target,
            test_evidence_path=args.test_evidence,
            governance_status=args.governance_status,
            out_path=args.out,
            repo_root=args.repo_root,
            sprint_id=args.sprint_id,
            allow_failed_governance=args.allow_failed_governance,
            allow_missing_evidence=args.allow_missing_evidence,
            prune_stale_branches=args.prune_stale_branches,
            tier2_mode=args.tier2_mode,
            ticket_keys=args.tickets,
            base_ref=args.base_ref,
            release_artifacts_path=args.release_artifacts,
            governance_disposition=args.governance_disposition,
            state_file=args.state_file,
            lint_status=args.lint_status,
            lint_errors=args.lint_errors,
            lint_seconds=args.lint_seconds,
            lint_xml_path=args.lint_xml,
            allow_failure=args.allow_failure,
        )
        print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "set-manifest-disposition":
        ok, _, msg = set_manifest_disposition(args.target, args.disposition, repo_root=args.repo_root)
        print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "check-tier2-mode":
        report = determine_tier2_gate_mode(
            args.schicht,
            target_ref=args.target,
            develop_ref=args.develop,
            repo_root=args.repo_root,
            max_age_hours=args.max_age_hours,
            force_mode=args.force_mode,
            state_file=args.state_file,
        )
        if args.json:
            print(json.dumps(report, indent=2, ensure_ascii=False))
        else:
            print(
                f"TIER2_MODE: {report['mode']} ({report['mode_label']}) | reason={report['reason']} | "
                f"cumulative_base={report.get('cumulative_base_ref') or 'NONE'} "
                f"(app_files={report['cumulative_app_count']}) | "
                f"run_android_daily_tier2={report['run_android_daily_tier2']} | "
                f"run_slow_corpus_replay={report['run_slow_corpus_replay']} | "
                f"run_translation_parity={report['run_translation_parity']} | "
                f"run_python_tests={report['run_python_tests']}"
            )
        return 0

    if args.command == "record-tier2-pass":
        ok, report, msg = record_tier2_pass(
            schicht=args.schicht, mode=args.mode, target_ref=args.target_ref,
            evidence_path=args.evidence, state_file=args.state_file, repo_root=args.repo_root,
        )
        print(json.dumps(report, indent=2, ensure_ascii=False) if (args.json and ok) else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "cleanup-audit":
        if args.prune_stale_branches:
            ok, report, msg = prune_stale_local_branches(
                base_ref=args.base,
                execute=True,
                target_branches=args.branches,
                repo_root=args.repo_root,
            )
        else:
            ok, report, msg = audit_and_cleanup_branches(
                base_ref=args.base,
                execute=args.execute,
                confirm_po=args.confirm_po,
                target_branches=args.branches,
                repo_root=args.repo_root,
            )
        if args.json and ok:
            print(json.dumps(report, indent=2, ensure_ascii=False))
        else:
            print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "check-release-acceptance":
        tools_dir = os.path.dirname(os.path.abspath(__file__))
        if tools_dir not in sys.path:
            sys.path.insert(0, tools_dir)
        try:
            from tools import jira_util
        except ImportError:
            import jira_util

        ok, report = jira_util.check_release_acceptance(
            from_ref=args.from_ref,
            to_ref=args.to_ref,
            repo_root=args.repo_root,
            role=args.role,
            print_output=(not args.json),
            offline=args.offline,
        )
        if args.json:
            print(json.dumps(report, indent=2, ensure_ascii=False))
        return 0 if ok else 1

    if args.command == "archive-apk":
        ok, report, msg = archive_schicht_apk(
            apk_path=args.apk,
            schicht=args.schicht,
            commit_sha=args.sha,
            version_name=args.version_name,
            cache_dir=args.cache_dir,
            max_keep=args.max_keep,
            install_if_attached=args.install_if_attached,
            serial=args.serial,
            repo_root=args.repo_root,
        )
        if args.json:
            print(json.dumps(report, indent=2, ensure_ascii=False))
        else:
            print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "resolve-cached-apk":
        ok, report, msg = resolve_cached_apk(
            target_sha=args.sha,
            cache_dir=args.cache_dir,
            repo_root=args.repo_root,
            serial=args.serial,
        )
        if args.json:
            print(json.dumps(report, indent=2, ensure_ascii=False))
        elif args.print_path:
            if ok:
                print(report["latest_apk_path"])
        else:
            print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "beta-release-plan":
        ok, report, msg = plan_beta_release(
            schicht_name=args.schicht, release_date=args.date, force=args.force, target_ref=args.target, repo_root=args.repo_root
        )
        print(json.dumps(report, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "bump-version-code":
        ok, report, msg = bump_gradle_version_code(
            next_version_code=args.version_code, build_gradle_path=args.build_gradle, repo_root=args.repo_root
        )
        print(json.dumps(report, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "generate-beta-notes":
        ok, report, msg = generate_beta_release_notes(
            schicht_name=args.schicht, release_date=args.date, since_tag=args.since_tag,
            out_dir=args.out_dir, max_chars=args.max_chars, target_ref=args.target, repo_root=args.repo_root,
            custom_notes=args.notes, custom_notes_file=args.notes_file,
        )
        out_obj = report if ok else ({**report, "error": msg} if isinstance(report, dict) else {"error": msg})
        print(json.dumps(out_obj, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "stage-beta-bundle":
        ok, report, msg = stage_beta_bundle(
            schicht_name=args.schicht,
            ticket_key=args.ticket,
            release_date=args.date,
            force=args.force,
            dry_run=args.dry_run,
            allow_dirty=args.allow_dirty,
            allow_non_develop=args.allow_non_develop,
            cache_dir=args.cache_dir,
            max_keep=args.max_keep,
            aab_rel_path=args.aab,
            mapping_rel_path=args.mapping,
            repo_root=args.repo_root,
            agent_role=args.agent_role,
            agent_model=args.agent_model,
            reviewed_by=args.reviewed_by,
            reviewer_model=args.reviewer_model,
            reviewer_vendor=args.reviewer_vendor,
            custom_notes=args.notes,
            custom_notes_file=args.notes_file,
        )
        out_obj = report if ok else ({**report, "error": msg} if isinstance(report, dict) else {"error": msg})
        print(json.dumps(out_obj, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "stage-release-artifacts":
        ok, report, msg = stage_release_artifacts(
            version=args.version,
            tag=args.tag,
            out_dir=args.out_dir,
            aab_rel_path=args.aab,
            mapping_rel_path=args.mapping,
            opensource_apk_rel_path=args.opensource_apk,
            skip_build=args.skip_build,
            dry_run=args.dry_run,
            repo_root=args.repo_root,
            apksigner_bin=args.apksigner,
            aapt2_bin=args.aapt2,
        )
        print(json.dumps(report, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "prepare-release-approval":
        ok, report, msg = prepare_release_approval(args.release, args.target_ref, from_ref=args.from_ref, cutline_key=args.cutline_key, out_path=args.out, repo_root=args.repo_root, role=args.role, max_dossier_age_days=args.max_dossier_age_days)
        out_str = json.dumps({k: v for k, v in report.items() if k != "markdown_preview"} if ok else {"error": msg}, indent=2, ensure_ascii=False) if args.json else msg
        print(out_str, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "record-release-approval":
        ok, report, msg = record_release_approval(args.release, args.target_ref, args.approver, args.decision, args.rationale, from_ref=args.from_ref, cutline_key=args.cutline_key, release_ticket=args.release_ticket, advance_cutline=args.advance_cutline, require_sys5=args.require_sys5, require_verification_summary=args.require_verification_summary, out_path=args.out, repo_root=args.repo_root, role=args.role)
        out_obj = report if ok else ({**report, "error": msg} if report else {"error": msg})
        print(json.dumps(out_obj, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    if args.command == "po-away":
        pws = _import_tool_module("po_weekly_session")
        sessions_path = args.po_sessions or os.path.join(args.repo_root, "docs", "engineering", "reviews", "po_sessions.jsonl")
        try:
            if args.action == "set":
                if not args.start or not args.end:
                    print("ERROR: po-away set requires --start YYYY-MM-DD and --end YYYY-MM-DD.", file=sys.stderr)
                    return 1
                rec = pws.set_po_away_window(args.start, args.end, note=args.note, po_sessions_path=sessions_path)
                if args.json:
                    print(json.dumps(rec, indent=2, ensure_ascii=False, sort_keys=True))
                else:
                    print(f"PO_AWAY set: PLANNED_ABSENCE {rec['start_date']}..{rec['end_date']} (weeks={','.join(rec['iso_weeks'])}) — {rec['note'] or 'no note'}")
                return 0
            if args.action == "clear":
                rec = pws.clear_po_away_window(effective_date=args.date, note=args.note, po_sessions_path=sessions_path)
                if args.json:
                    print(json.dumps(rec, indent=2, ensure_ascii=False, sort_keys=True))
                else:
                    print(f"PO_AWAY cleared from {rec['cleared_date']} — {rec['note'] or 'PO returned'}")
                return 0
            active = pws.get_active_po_absence(target_date=args.date, po_sessions_path=sessions_path)
            payload = {"active": active is not None, "status": "PLANNED_ABSENCE" if active else "ACTIVE", "window": active}
            if args.json:
                print(json.dumps(payload, indent=2, ensure_ascii=False, sort_keys=True))
            elif active:
                print(f"PO_AWAY ACTIVE (PLANNED_ABSENCE): {active['start_date']}..{active['end_date']} — {active.get('note') or 'no note'}")
            else:
                print("PO_AWAY INACTIVE (PO active / normal async-first mode).")
            return 0
        except ValueError as exc:
            print(f"ERROR: {exc}", file=sys.stderr)
            return 1

    if args.command == "stamp-baseline":
        if not args.all and not args.doc:
            print("ERROR: stamp-baseline requires --all or at least one --doc.", file=sys.stderr)
            return 1
        if not args.milestone and not args.week:
            print("ERROR: stamp-baseline requires --milestone or --week.", file=sys.stderr)
            return 1
        pws = _import_tool_module("po_weekly_session")
        sessions_path = args.po_sessions or os.path.join(args.repo_root, "docs", "engineering", "reviews", "po_sessions.jsonl")
        try:
            updated = pws.stamp_approved_baseline_in_docs(
                iso_week=args.week,
                baseline_sha=args.baseline_sha,
                approver=args.approver,
                doc_paths=None if args.all else args.doc,
                repo_root=args.repo_root,
                po_sessions_path=sessions_path,
                require_session_record=True,
                require_trailer_commit=True,
                role=args.role,
                confirm_human_po=args.confirm_human_po,
                require_explicit_confirm=True,
                milestone=args.milestone,
            )
        except ValueError as exc:
            print(f"ERROR: {exc}", file=sys.stderr)
            return 1
        out = {"anchor": args.milestone or args.week, "baseline_sha": args.baseline_sha, "stamped_docs": updated, "count": len(updated)}
        if args.json:
            print(json.dumps(out, indent=2, ensure_ascii=False))
        else:
            print(f"Stamped {len(updated)} governed document(s) to '{out['anchor']} @ {args.baseline_sha[:8]}'.")
        return 0

    if args.command == "weekly-closeout":
        ok, report, msg = run_weekly_closeout(
            iso_week=args.week,
            target_ref=args.target,
            repo_root=args.repo_root,
            role=args.role,
            qa_model=args.qa_model,
            qa_vendor=args.qa_vendor,
            dry_run=args.dry_run,
            skip_metrics_backfill=args.skip_metrics_backfill,
            skip_qa_audit=args.skip_qa_audit,
            skip_scorecard=args.skip_scorecard,
            post_jira=args.post_jira,
            allow_missing_evidence=args.allow_missing_evidence,
            allow_failed_governance=args.allow_failed_governance,
        )
        print(json.dumps(report, indent=2, ensure_ascii=False) if args.json else msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    return 1


if __name__ == "__main__":
    sys.exit(main())
