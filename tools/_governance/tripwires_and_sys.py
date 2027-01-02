"""Modularized governance subsystem `tripwires_and_sys` behind `tools/verify_requirement_governance.py`."""

import argparse
import ast
import bisect
import csv
import datetime
import hashlib
import json
import math
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from _governance.diagnostics import _facade_file, _log_swallowed_exception, gov

ALLOWLIST_COMPOSABLES = {
    "Theme",
    "ATrainingTrackerTheme",
    "TrainingTrackerTheme",
}

GRANDFATHERED_UNGROUNDED_SYMBOLS = {
    "backup_rules.xml",
    "BikeBellAudioSynthesizer.java",
    "MapViewportHelper.kt",
    "SoundEngine.java",
    "RadarThreatView.kt",
    "StravaUploader.java",
    "GoogleDriveUploader.java",
    "auth_credentials_prefs.xml",
    "WorkoutDataHelper.java",
    "WorkoutDataMapper.java",
    "LegacyImportEngine.java",
    "StravaUploadHelper.kt",
    "DatabaseHelper.java",
}


def find_composable_callers(func_name, search_dir, exclude_file=None):
    """
    Searches search_dir (e.g. app/src/main) for production callers of func_name.
    Excludes the declaration itself and callers located inside @Preview functions.
    """
    callers = []
    if not os.path.isdir(search_dir):
        return callers

    call_pattern = re.compile(rf"\b{re.escape(func_name)}\s*\(")
    decl_pattern = re.compile(rf"\bfun\s+(?:<[^>]+>\s+)?{re.escape(func_name)}\b")

    for root, _, files in os.walk(search_dir):
        for f in files:
            if not (f.endswith(".kt") or f.endswith(".java")):
                continue
            fp = os.path.join(root, f)
            is_same_file = bool(exclude_file and os.path.normpath(fp) == os.path.normpath(exclude_file))

            try:
                with open(fp, "r", encoding="utf-8", errors="ignore") as fh:
                    content = fh.read()
            except Exception as _exc:
                _log_swallowed_exception(f"tripwires_and_sys.find_composable_callers({fp})", _exc)
                continue

            if not call_pattern.search(content):
                continue

            lines = content.splitlines()
            in_preview = False
            brace_depth = 0
            saw_open_brace = False
            pending_preview = False

            for idx, line in enumerate(lines, 1):
                stripped = line.strip()

                if re.search(r"@(Preview|PreviewLightDark|DevicePreview|PreviewScreenSizes|PreviewParameter)\b", stripped):
                    pending_preview = True

                if re.search(r"\bfun\s+[A-Za-z0-9_]+\s*\(", stripped):
                    if pending_preview or "preview" in stripped.lower():
                        in_preview = True
                        brace_depth = 0
                        saw_open_brace = False
                    pending_preview = False

                if in_preview:
                    open_count = line.count("{")
                    close_count = line.count("}")
                    if open_count > 0:
                        saw_open_brace = True
                    brace_depth += open_count - close_count
                    if saw_open_brace and brace_depth <= 0:
                        in_preview = False
                    continue

                if call_pattern.search(line):
                    if is_same_file and decl_pattern.search(line):
                        continue
                    if stripped.startswith("//") or stripped.startswith("*"):
                        continue
                    callers.append(f"{fp}:{idx}")
                    break
        if callers:
            break
    return callers


def extract_added_composables(diff_text):
    """
    Extracts newly added non-preview, non-private @Composable function names and file paths from a git diff.
    Returns list of (func_name, file_path).
    """
    added_composables = []
    current_file = None
    file_lines = {}

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            if current_file.startswith("app/src/main/") and current_file.endswith(".kt"):
                file_lines.setdefault(current_file, [])
        elif current_file and current_file.startswith("app/src/main/") and current_file.endswith(".kt"):
            file_lines[current_file].append(line)

    for fp, lines in file_lines.items():
        pending_preview = False
        pending_composable = False
        for line in lines:
            if not line.startswith("+") or line.startswith("+++"):
                if line.startswith(" ") and not line.strip().startswith("@"):
                    pending_preview = False
                    pending_composable = False
                continue

            stripped = line[1:].strip()
            if not stripped:
                continue

            if re.search(r"@(Preview|PreviewLightDark|DevicePreview|PreviewScreenSizes|PreviewParameter)\b", stripped):
                pending_preview = True

            if "@Composable" in stripped:
                pending_composable = True

            m_fun = re.search(r"\bfun\s+(?:<[^>]+>\s+)?([A-Za-z0-9_]+)\s*\(", stripped)
            if m_fun:
                func_name = m_fun.group(1)
                is_private = bool(re.search(r"\bprivate\s+fun\b", stripped))
                is_preview = pending_preview or bool(re.search(r"@(Preview|PreviewLightDark|DevicePreview)\b", stripped)) or func_name.endswith("Preview")
                is_composable = pending_composable or ("@Composable" in stripped)

                if is_composable and not is_preview and not is_private:
                    if func_name not in ALLOWLIST_COMPOSABLES:
                        added_composables.append((func_name, fp))

                pending_preview = False
                pending_composable = False

    return added_composables


def verify_composable_islands(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Zero-Caller @Composable Island Check (Rule 81 / REQ-PRO-041.5).
    Detects newly added non-@Preview, non-private @Composable declarations in modified
    app/src/main/**/*.kt files and verifies at least one production call site exists in app/src/main/.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    if diff_text is None:
        diff_text = gov.get_git_diff(base_ref=base_ref, target_paths=["app/src/main/"])

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero Composable islands detected (no modified UI files)."]

    added_composables = extract_added_composables(diff_text)
    if not added_composables:
        return True, ["PASS: Zero unmounted Composable islands detected in git diff."]

    main_dir = os.path.join(repo_root, "app/src/main")
    errors = []
    checked_count = 0

    for func_name, decl_fp in added_composables:
        checked_count += 1
        full_decl_path = os.path.join(repo_root, decl_fp) if not os.path.isabs(decl_fp) else decl_fp
        callers = find_composable_callers(func_name, main_dir, exclude_file=full_decl_path)
        if not callers:
            errors.append(
                f"Zero-caller @Composable island detected: '{func_name}' in {decl_fp} "
                f"has zero production call sites in app/src/main/ (only preview or uncalled)."
            )

    if errors:
        return False, errors
    return True, [f"PASS: Verified {checked_count} newly added @Composable component(s) have valid production callers."]


def verify_repository_encapsulation(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Repository Encapsulation Guard (Rule 81 / coding_standards.md Sec 2.5 / REQ-PRO-041.5).
    Rejects any non-private method or property exposing *DatabaseManager, *DbHelper,
    SQLiteDatabase, or Cursor in modified/added *Repository.kt and *Repository.java files.
    """
    if diff_text is None:
        diff_text = gov.get_git_diff(base_ref=base_ref, target_paths=["app/src/main/"])

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero repository encapsulation violations detected."]

    current_file = None
    errors = []
    prohibited_types_re = r"\b(?:[A-Za-z0-9_]*DatabaseManager|[A-Za-z0-9_]*DbHelper|SQLiteDatabase|Cursor)\b"

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            continue
        if not current_file or not (current_file.endswith("Repository.kt") or current_file.endswith("Repository.java")):
            continue
        if not line.startswith("+") or line.startswith("+++"):
            continue

        stripped = line[1:].strip()
        if not stripped or stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*") or stripped.startswith("import "):
            continue

        if stripped.startswith("private ") or " private val " in stripped or " private var " in stripped or " private fun " in stripped:
            continue

        is_fun_returning_prohibited = re.search(
            rf"\bfun\s+[A-Za-z0-9_]+\s*\([^)]*\)\s*:\s*.*?" + prohibited_types_re, stripped
        )
        is_prop_with_prohibited = re.search(
            rf"\b(?:val|var)\s+[A-Za-z0-9_]+\s*:\s*.*?" + prohibited_types_re, stripped
        )
        is_getter_name = re.search(
            r"\bfun\s+get[A-Za-z0-9_]*(?:DatabaseManager|DbHelper|Database|Cursor)\s*\(", stripped
        )
        is_java_prohibited = re.search(
            rf"(?:public|protected)?\s+" + prohibited_types_re + r"\s+(?:get[A-Za-z0-9_]*|[A-Za-z0-9_]+)\s*\(", stripped
        )

        if is_fun_returning_prohibited or is_prop_with_prohibited or is_getter_name or is_java_prohibited:
            errors.append(
                f"Repository encapsulation violation in {current_file}: "
                f"Non-private member '{stripped}' exposes SQLite/DatabaseManager internals."
            )

    if errors:
        return False, errors
    return True, ["PASS: Repository encapsulation verified (zero leaky DatabaseManager/Cursor members)."]


def verify_architecture_and_system_specs(diff_text=None, repo_root=None, base_ref="develop"):
    """
    Architecture & System Spec Grounding & SYSREQ Bidirectional Equality Guard (Rule 81 / REQ-PRO-041.5).
    Verifies that every backticked source file in modified architecture/system markdown files exists
    in the repository and that declared SYSREQ-* IDs match allocated IDs.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    if diff_text is None:
        diff_text = gov.get_git_diff(
            base_ref=base_ref,
            target_paths=["docs/architecture.md", "docs/architecture/", "docs/system/"],
        )

    if not diff_text or not diff_text.strip():
        return True, ["PASS: Zero architecture or system specification modifications detected."]

    errors = []
    current_file = None
    sysreq_files_modified = False

    # Index existing filenames in repository for fast basename lookup
    all_repo_basenames = set()
    for root, _, files in os.walk(repo_root):
        if ".git" in root:
            continue
        for f in files:
            all_repo_basenames.add(f)

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            if current_file.startswith("docs/system"):
                sysreq_files_modified = True
            continue

        if not current_file or not (current_file.startswith("docs/architecture") or current_file.startswith("docs/system")):
            continue

        if not line.startswith("+") or line.startswith("+++"):
            continue

        # Extract backticked filenames
        ticks = re.findall(r"`([^`\n]+\.(?:kt|java|xml))`", line[1:])
        for t in ticks:
            if t in GRANDFATHERED_UNGROUNDED_SYMBOLS:
                continue
            direct_path = os.path.join(repo_root, t)
            base_name = os.path.basename(t)
            if not os.path.isfile(direct_path) and base_name not in all_repo_basenames:
                errors.append(
                    f"Ungrounded architecture/system symbol in {current_file}: "
                    f"'{t}' does not resolve to an authentic file in the repository."
                )

    if sysreq_files_modified:
        declared_ids = set()
        sysreq_dir = os.path.join(repo_root, "docs/system")
        if os.path.isdir(sysreq_dir):
            for fn in os.listdir(sysreq_dir):
                if fn.startswith("sysreq_") and fn.endswith(".md"):
                    with open(os.path.join(sysreq_dir, fn), "r", encoding="utf-8") as fh:
                        for m in re.finditer(r"SYSREQ-[A-Z0-9_-]+", fh.read()):
                            clean_id = m.group(0).rstrip("-_")
                            if clean_id != "SYSREQ-XXX" and re.match(r"^SYSREQ-[A-Z]+-\d+$", clean_id):
                                declared_ids.add(clean_id)

        allocated_ids = set()
        sys_arch_fp = os.path.join(repo_root, "docs/system/system_architecture.md")
        if os.path.isfile(sys_arch_fp):
            with open(sys_arch_fp, "r", encoding="utf-8") as fh:
                for m in re.finditer(r"SYSREQ-[A-Z0-9_-]+", fh.read()):
                    clean_id = m.group(0).rstrip("-_")
                    if clean_id != "SYSREQ-XXX" and re.match(r"^SYSREQ-[A-Z]+-\d+$", clean_id):
                        allocated_ids.add(clean_id)

        missing_allocation = declared_ids - allocated_ids
        missing_declaration = allocated_ids - declared_ids

        if missing_allocation:
            errors.append(
                f"SYSREQ allocation mismatch: {', '.join(sorted(missing_allocation))} "
                f"declared in docs/system/sysreq_*.md but missing from allocation in docs/system/system_architecture.md."
            )
        if missing_declaration:
            errors.append(
                f"SYSREQ declaration mismatch: {', '.join(sorted(missing_declaration))} "
                f"allocated in docs/system/system_architecture.md but missing declaration in docs/system/sysreq_*.md."
            )

    if errors:
        return False, errors
    return True, ["PASS: Architecture & system specification code-grounding and SYSREQ parity verified."]


SWE_DERIVED_PREFIX_RATIONALES = {
    "UI": "Jetpack Compose layouts, M3 theme tokens, typography, animations, and touch ergonomics govern internal UI presentation without external hardware/RF/cloud interfaces.",
    "UNT": "Unit-system display formatters (km/mi, m/ft, pace/speed) perform pure software presentation conversions over internal SI primitives.",
    "HRV": "Morning wellness logging, subjective readiness scores, and post-workout HRV/DFA chart views are software-internal analytics/UI (live RR/PPI acquisition traces via REQ-TRK-* to SYSREQ-TRK-012).",
    "PER": "Post-workout period aggregations and chart scrubbers compute software-internal statistics over already-persisted SQLite samples.",
    "PERF": "Post-workout performance curves and physiological summary models are software-internal computations over persisted local telemetry.",
    "SPT": "Sport-profile display metadata and history filtering operate strictly within internal software layers.",
    "WKO": "Post-workout editing, cropping, and summary presentation operate strictly on already-persisted local SQLite workout records.",
    "LOC": "Known-location management UI and geofence label presentation are software-internal metadata workflows.",
    "MON": "Supporter badge presentation and in-app billing UI state govern internal software monetization UX.",
    "PRI": "Privacy-zone hiding radii and screen-sharing redaction are software-internal display/export filters.",
    "SET": "Athlete profile screens, preference persistence, and 9-language localization tables govern internal software configuration.",
    "REV": "Race/epic showcase views, jubilee auto-naming, manual race logs, and in-app review prompting are software-internal engagement workflows.",
    "STP": "Google Play Store listings, promotional graphics, and store metadata are release-distribution artifacts external to runtime system interfaces.",
    "ARC": "Internal software layering and architectural conformance rules govern SWE.2/SWE.3 construction rather than external system boundaries.",
    "BLD": "Gradle build configuration, compiler flags, and CI build hygiene govern software construction tooling.",
    "BUG": "Defect-lifecycle governance and regression bug tracking govern engineering process operations.",
    "INT": "Software integration test harness contracts govern SWE.5 internal component verification.",
    "LIV": "Structured debug logging and observability hygiene govern internal software diagnostics.",
    "LOG": "Runtime logging format and rate-limiting rules govern internal software diagnostics.",
    "MAN": "Project planning, risk registers, and management baselines govern MAN.3 engineering operations.",
    "NFR": "Software-internal non-functional budgets and micro-benchmarks govern SWE implementation quality.",
    "PRO": "Agile Agentic ASPICE (AAA) workflow, gate, and governance rules govern engineering process execution.",
    "REG": "Regression bisection and root-cause verification rules govern engineering maintenance workflows.",
    "SEC": "Software-internal static security hygiene and input-sanitization rules govern SWE construction.",
    "SIM": "Pure-Python developer sensor simulators govern offline host test tooling (non-gating, no Android runtime).",
    "STB": "ViewModel lifecycle, coroutine cancellation, and memory-churn guards govern software-internal runtime stability.",
    "STR": "String-resource hygiene and localization parity rules govern internal resource packaging.",
    "TOOL": "Developer CLI utilities and automation scripts under tools/ govern engineering operations.",
    "TST": "Automated unit, Compose UI, and instrumented test harness contracts govern SWE.4/SWE.6 verification tooling.",
}

SWE_DERIVED_PREFIXES = frozenset(SWE_DERIVED_PREFIX_RATIONALES.keys())

SYSTEM_REFINED_PREFIXES = {
    "CON", "FIL", "FUSION", "SEN", "TRK", "WEA",
    "DAT", "EXP", "EXT", "MIG",
    "GEO", "MAP", "NAV", "ROU",
    "CLM", "RAD",
}

LEGACY_UNLINKED_SYS_REFINEMENT_REQS = frozenset()


def verify_system_software_traceability(
    repo_root=None,
    fail_on_missing_coverage=True,
    fail_on_dangling_sysreq=True,
    fail_on_unclassified_swe=False,
    baseline_allowlist=None,
    fail_on_stakeholder_gaps=None,
    fail_on_forward_reverse_mismatch=None,
    fail_on_undocumented_prefix_exemption=None,
):
    """
    ASPICE SYS.1 / SYS.2 BP5 / SWE.1 BP5 System-to-Software Requirement Traceability Guard
    (REQ-PRO-076, REQ-PRO-102, REQ-PRO-103, REQ-PRO-152).
    Verifies that:
      1. All cited SYSREQ-* identifiers exist in docs/system/sysreq_*.md (no dangling SYSREQs).
      2. 100% of declared system requirements have verified coverage by >= 1 software requirement.
      3. Under fail_on_unclassified_swe=True (--check-reverse-sys-trace), all SYSTEM_REFINED_PREFIXES
         requirements either trace to >= 1 parent SYSREQ or carry explicit 'Derived (SW-only)' rationale.
      4. When docs/system/stakeholder_requirements.md is present (or fail_on_stakeholder_gaps=True),
         100% of declared STK-* are refined by >= 1 SYSREQ-* and 100% of declared SYSREQ-* trace upward
         to >= 1 declared STK-* with zero dangling STK-* citations (REQ-PRO-152.1).
      5. When docs/system/system_software_traceability.md is present (or fail_on_forward_reverse_mismatch=True),
         forward SYS -> SWE links in system_software_traceability.md and sysreq_*.md §4 match reverse
         '- **System Requirement(s)**:' links across docs/requirements/req_*.md with zero mismatches (REQ-PRO-152.3).
      6. When docs/system/system_software_traceability.md is present (or fail_on_undocumented_prefix_exemption=True),
         every requirement prefix belongs to SYSTEM_REFINED_PREFIXES or SWE_DERIVED_PREFIX_RATIONALES with
         a non-empty rationale documented in system_software_traceability.md §3 (zero silent exemptions; REQ-PRO-152.3).
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    if baseline_allowlist is None:
        baseline_allowlist = LEGACY_UNLINKED_SYS_REFINEMENT_REQS

    diagnostics = []
    errors = []

    sysreq_dir = os.path.join(repo_root, "docs/system")
    stk_file = os.path.join(sysreq_dir, "stakeholder_requirements.md")
    trc_file = os.path.join(sysreq_dir, "system_software_traceability.md")
    if fail_on_stakeholder_gaps is None:
        fail_on_stakeholder_gaps = os.path.isfile(stk_file)
    if fail_on_forward_reverse_mismatch is None:
        fail_on_forward_reverse_mismatch = os.path.isfile(trc_file)
    if fail_on_undocumented_prefix_exemption is None:
        fail_on_undocumented_prefix_exemption = os.path.isfile(trc_file)

    # 1. Discover declared SYSREQs in docs/system/sysreq_*.md (and capture STK-* upward traces)
    declared_sysreqs = set()
    sysreq_to_stk = {}
    stk_pat = re.compile(r"(?<![A-Za-z0-9_-])STK-\d{3}(?![A-Za-z0-9_-])")
    stk_field_pat = re.compile(
        r"^\s*[-*]\s*\*{0,2}Stakeholder Requirement\(s\)\*{0,2}\s*:\s*(.*)$",
        re.IGNORECASE | re.MULTILINE,
    )
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.startswith("sysreq_") and fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    text = fh.read()
                for m in re.finditer(r"^#{2,4}\s+(SYSREQ-[A-Z0-9_-]+)", text, re.MULTILINE):
                    clean_id = m.group(1).rstrip("-_")
                    if clean_id != "SYSREQ-XXX":
                        declared_sysreqs.add(clean_id)
                for sec in re.split(r"(?=^#{2,4}\s+SYSREQ-[A-Z0-9_-]+:)", text, flags=re.MULTILINE):
                    m_head = re.match(r"^#{2,4}\s+(SYSREQ-[A-Z0-9_-]+):", sec.strip())
                    if not m_head:
                        continue
                    sid = m_head.group(1).rstrip("-_")
                    if sid == "SYSREQ-XXX":
                        continue
                    m_stk = stk_field_pat.search(sec)
                    sysreq_to_stk[sid] = set(stk_pat.findall(m_stk.group(1))) if m_stk else set()

    if not declared_sysreqs:
        errors.append("No system requirements declared under docs/system/sysreq_*.md.")

    # 1b. Stakeholder Requirements (SYS.1 <-> SYS.2) validation
    declared_stks = set()
    dangling_stk_citations = []
    if os.path.isfile(stk_file):
        with open(stk_file, "r", encoding="utf-8") as fh:
            stk_text = fh.read()
        for m in re.finditer(r"^\s*[-*]\s*\*{0,2}`(STK-\d{3})`", stk_text, re.MULTILINE):
            declared_stks.add(m.group(1))
        if not declared_stks:
            declared_stks.update(stk_pat.findall(stk_text))

    if fail_on_stakeholder_gaps:
        if not declared_stks:
            errors.append("No stakeholder requirements (STK-NNN) declared in docs/system/stakeholder_requirements.md.")
        else:
            for sid, stks in sorted(sysreq_to_stk.items()):
                for stk in sorted(stks):
                    if stk not in declared_stks:
                        dangling_stk_citations.append(f"{sid} cites undeclared stakeholder requirement {stk}")
            if os.path.isdir(sysreq_dir):
                for fn in sorted(os.listdir(sysreq_dir)):
                    if fn.endswith(".md"):
                        with open(os.path.join(sysreq_dir, fn), "r", encoding="utf-8") as fh:
                            for line_no, line in enumerate(fh, 1):
                                for stk in stk_pat.findall(line):
                                    if stk not in declared_stks:
                                        dangling_stk_citations.append(
                                            f"docs/system/{fn}:{line_no} cites undeclared stakeholder requirement {stk}"
                                        )

    covered_stks = {stk for stks in sysreq_to_stk.values() for stk in stks if stk in declared_stks}
    uncovered_stks = sorted(declared_stks - covered_stks)
    sysreqs_missing_stk = sorted(s for s in declared_sysreqs if not (sysreq_to_stk.get(s, set()) & declared_stks))
    stk_coverage_pct = round(len(covered_stks) / max(1, len(declared_stks)) * 100.0, 1) if declared_stks else 0.0

    if fail_on_stakeholder_gaps and declared_stks:
        if dangling_stk_citations:
            errors.append(f"Dangling stakeholder requirement citation(s): {'; '.join(sorted(set(dangling_stk_citations)))}")
        if uncovered_stks:
            errors.append(f"Stakeholder requirement(s) with zero refining SYSREQ-*: {', '.join(uncovered_stks)}")
        if sysreqs_missing_stk:
            errors.append(f"SYSREQ(s) missing upward Stakeholder Requirement(s) (STK-*): {', '.join(sysreqs_missing_stk)}")

    # 2. Build SYS-to-SWE mapping from system matrices and requirements
    sys_to_swe = {s: set() for s in declared_sysreqs}
    forward_trc_pairs = set()
    forward_spec_pairs = set()
    reverse_refined_pairs = set()
    req_boundary_pat = re.compile(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])")
    sys_boundary_pat = re.compile(r"(?<![A-Za-z0-9_-])SYSREQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])")
    sys_field_pat = re.compile(
        r"^\s*[-*]\s*\*{0,2}(?:System Requirements?|System Requirement\(s\)|Derives from)\*{0,2}\s*:\s*(.*)$",
        re.IGNORECASE | re.MULTILINE,
    )
    derived_sw_only_pat = re.compile(
        r"Derived\s*\(\s*SW[- ]only\s*\)\s*(?:`?\s*[:\-\—]+\s*(.+))?",
        re.IGNORECASE,
    )

    def _is_system_refined_req(req_id):
        parts = req_id.split("-")
        return len(parts) >= 2 and parts[1] in SYSTEM_REFINED_PREFIXES

    # 2a. Forward traceability tables in docs/system/*.md (excluding Change History & prefix rationale prose)
    concrete_req_pat = re.compile(r"^REQ-[A-Z]+-\d+$")
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    text = fh.read()
                # Strip Change History table so historical audit entries never pollute live traceability
                body_text = re.split(r"^##\s+Change History\b", text, maxsplit=1, flags=re.MULTILINE)[0]
                if fn == "system_software_traceability.md":
                    m_sec = re.search(r"^##\s+2\..*?(?=^##\s+3\.|\Z)", body_text, re.DOTALL | re.MULTILINE)
                    scan_text = m_sec.group(0) if m_sec else body_text
                elif fn.startswith("sysreq_"):
                    m_sec = re.search(r"^##\s+4\..*?(?=^##\s+5\.|\Z)", body_text, re.DOTALL | re.MULTILINE)
                    scan_text = m_sec.group(0) if m_sec else body_text
                else:
                    scan_text = body_text

                for line in scan_text.splitlines():
                    if "|" in line:
                        sys_matches = [
                            s.rstrip("-_")
                            for s in sys_boundary_pat.findall(line)
                            if re.match(r"^SYSREQ-[A-Z]+-\d+$", s.rstrip("-_"))
                        ]
                        req_matches = [
                            r.rstrip("-_")
                            for r in req_boundary_pat.findall(line)
                            if concrete_req_pat.match(r.rstrip("-_"))
                        ]
                        refined_reqs = [r for r in req_matches if _is_system_refined_req(r)]
                        if sys_matches and refined_reqs:
                            for s_clean in sys_matches:
                                if s_clean in sys_to_swe:
                                    sys_to_swe[s_clean].update(refined_reqs)
                                    for r_clean in refined_reqs:
                                        if fn == "system_software_traceability.md":
                                            forward_trc_pairs.add((s_clean, r_clean))
                                        elif fn.startswith("sysreq_"):
                                            forward_spec_pairs.add((s_clean, r_clean))

    # 2b. Software requirements in docs/requirements/*.md
    req_dir = os.path.join(repo_root, "docs/requirements")
    swe_req_ids = set()
    swe_refinement_reqs = set()
    swe_derived_sw_only_map = {}
    dangling_sysreq_citations = []
    observed_prefixes = set()

    if os.path.isdir(req_dir):
        for fn in sorted(os.listdir(req_dir)):
            if fn.startswith("req_") and fn.endswith(".md"):
                fp = os.path.join(req_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    content = fh.read()

                req_sections = re.split(r"(?=^#{2,4}\s+REQ-[A-Z0-9_-]+:)", content, flags=re.MULTILINE)
                for section in req_sections:
                    m_head = re.match(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):", section.strip())
                    if not m_head:
                        continue
                    current_req = m_head.group(1).rstrip("-_")
                    swe_req_ids.add(current_req)
                    parts = current_req.split("-")
                    if len(parts) >= 2:
                        observed_prefixes.add(parts[1])
                    is_sys_refined = _is_system_refined_req(current_req)
                    if is_sys_refined:
                        swe_refinement_reqs.add(current_req)

                    # Always check entire section for dangling SYSREQ-* citations
                    for m_sys in sys_boundary_pat.finditer(section):
                        raw_sys = m_sys.group(0).rstrip("-_")
                        if raw_sys in ("SYSREQ-XXX", "SYSREQ-TRK", "SYSREQ-DEX"):
                            continue
                        if not re.match(r"^SYSREQ-[A-Z]+-\d+$", raw_sys):
                            continue
                        if raw_sys not in declared_sysreqs:
                            dangling_sysreq_citations.append(
                                f"{fn} [{current_req}] cites undeclared system requirement {raw_sys}"
                            )

                    if is_sys_refined:
                        m_field = sys_field_pat.search(section)
                        if m_field:
                            field_val = m_field.group(1).strip()
                            m_der = derived_sw_only_pat.search(field_val)
                            if m_der:
                                rationale = (m_der.group(1) or "").strip()
                                if len(rationale) >= 5:
                                    swe_derived_sw_only_map[current_req] = rationale
                            else:
                                for m_sys in sys_boundary_pat.finditer(field_val):
                                    raw_sys = m_sys.group(0).rstrip("-_")
                                    if raw_sys in declared_sysreqs:
                                        sys_to_swe[raw_sys].add(current_req)
                                        reverse_refined_pairs.add((raw_sys, current_req))
                        else:
                            # Legacy fallback when section lacks structured System Requirement(s) field
                            for m_sys in sys_boundary_pat.finditer(section):
                                raw_sys = m_sys.group(0).rstrip("-_")
                                if raw_sys in declared_sysreqs:
                                    sys_to_swe[raw_sys].add(current_req)
                                    reverse_refined_pairs.add((raw_sys, current_req))

    # 3. Check for dangling SYSREQs in docs/system/
    if os.path.isdir(sysreq_dir):
        for fn in sorted(os.listdir(sysreq_dir)):
            if fn.endswith(".md"):
                fp = os.path.join(sysreq_dir, fn)
                with open(fp, "r", encoding="utf-8") as fh:
                    for line_no, line in enumerate(fh, 1):
                        for m_sys in re.finditer(r"SYSREQ-[A-Z0-9_-]+", line):
                            raw_sys = m_sys.group(0).rstrip("-_")
                            if raw_sys in ("SYSREQ-XXX", "SYSREQ-TRK", "SYSREQ-DEX"):
                                continue
                            if not re.match(r"^SYSREQ-[A-Z]+-\d+$", raw_sys):
                                continue
                            if raw_sys not in declared_sysreqs:
                                dangling_sysreq_citations.append(
                                    f"docs/system/{fn}:{line_no} cites undeclared system requirement {raw_sys}"
                                )

    if dangling_sysreq_citations:
        msg = f"Dangling or undeclared SYSREQ reference(s) detected: {'; '.join(sorted(dangling_sysreq_citations))}"
        if fail_on_dangling_sysreq:
            errors.append(msg)
        else:
            diagnostics.append(f"WARNING: {msg}")

    # 3b. Exact forward <-> reverse SYS <-> SWE pair parity (REQ-PRO-152.3)
    reverse_only_links = sorted(reverse_refined_pairs - forward_trc_pairs) if os.path.isfile(trc_file) else []
    forward_only_links = sorted(forward_trc_pairs - reverse_refined_pairs) if os.path.isfile(trc_file) else []
    spec_trc_mismatches = sorted(forward_spec_pairs ^ forward_trc_pairs) if (os.path.isfile(trc_file) and forward_spec_pairs) else []

    if fail_on_forward_reverse_mismatch:
        if reverse_only_links:
            sample = ", ".join(f"{s}<-{r}" for s, r in reverse_only_links[:10])
            errors.append(
                f"Reverse-only SYS<->SWE orphan link(s) missing from system_software_traceability.md "
                f"({len(reverse_only_links)}): {sample}"
            )
        if forward_only_links:
            sample = ", ".join(f"{s}->{r}" for s, r in forward_only_links[:10])
            errors.append(
                f"Forward-only SYS<->SWE link(s) in system_software_traceability.md missing from req_*.md "
                f"({len(forward_only_links)}): {sample}"
            )
        if spec_trc_mismatches:
            sample = ", ".join(f"{s}<->{r}" for s, r in spec_trc_mismatches[:10])
            errors.append(
                f"Mismatch between sysreq_*.md §4 and system_software_traceability.md §2 "
                f"({len(spec_trc_mismatches)}): {sample}"
            )

    # 3c. Explicit per-prefix tailoring rationale verification (zero silent exemptions; REQ-PRO-152.3)
    undocumented_prefixes = []
    if fail_on_undocumented_prefix_exemption:
        known_prefixes = SYSTEM_REFINED_PREFIXES | SWE_DERIVED_PREFIXES
        for pref in sorted(observed_prefixes - known_prefixes):
            undocumented_prefixes.append(f"{pref} (unclassified prefix in docs/requirements/)")
        trc_sec3 = ""
        if os.path.isfile(trc_file):
            with open(trc_file, "r", encoding="utf-8") as fh:
                trc_full = fh.read()
            m_sec3 = re.search(r"## 3\..*?(?=^## 4\.|\Z)", trc_full, re.DOTALL | re.MULTILINE)
            trc_sec3 = m_sec3.group(0) if m_sec3 else ""
        for pref, rat in sorted(SWE_DERIVED_PREFIX_RATIONALES.items()):
            if not isinstance(rat, str) or len(rat.strip()) < 20:
                undocumented_prefixes.append(f"{pref} (missing/short rationale in SWE_DERIVED_PREFIX_RATIONALES)")
            elif trc_sec3 and f"`{pref}`" not in trc_sec3:
                undocumented_prefixes.append(f"{pref} (missing from system_software_traceability.md §3)")
        if undocumented_prefixes:
            errors.append(
                f"Undocumented or silent SWE-derived prefix exemption(s): {', '.join(undocumented_prefixes)}"
            )

    # 4. Coverage calculation (forward SYSREQ->SWE and reverse System-Refinement SWE->SYSREQ/Derived)
    covered_sysreqs = {s for s, reqs in sys_to_swe.items() if len(reqs) > 0}
    uncovered_sysreqs = declared_sysreqs - covered_sysreqs
    coverage_pct = round(len(covered_sysreqs) / max(1, len(declared_sysreqs)) * 100.0, 1)

    covered_swe_refinement_reqs = {
        r for reqs in sys_to_swe.values() for r in reqs if _is_system_refined_req(r)
    }
    if swe_refinement_reqs:
        covered_swe_refinement_reqs &= swe_refinement_reqs
    swe_refinement_total_count = len(swe_refinement_reqs)
    swe_refinement_covered_count = len(covered_swe_refinement_reqs)
    swe_refinement_coverage_pct = (
        round(swe_refinement_covered_count / swe_refinement_total_count * 100.0, 2)
        if swe_refinement_total_count > 0
        else 0.0
    )
    swe_to_sys_map = {
        r: sorted([s for s, reqs in sys_to_swe.items() if r in reqs])
        for r in sorted(covered_swe_refinement_reqs)
    }
    unlinked_swe_refinement_reqs = sorted(swe_refinement_reqs - covered_swe_refinement_reqs)

    classified_swe_reqs = covered_swe_refinement_reqs | (set(swe_derived_sw_only_map.keys()) & swe_refinement_reqs)
    unclassified_swe_refinement_reqs = sorted(swe_refinement_reqs - classified_swe_reqs)
    reverse_classified_count = len(classified_swe_reqs)
    reverse_classified_pct = (
        round(reverse_classified_count / swe_refinement_total_count * 100.0, 2)
        if swe_refinement_total_count > 0
        else 0.0
    )

    if uncovered_sysreqs:
        msg = f"SYSREQ coverage gap: {', '.join(sorted(uncovered_sysreqs))} have zero refining software requirements."
        if fail_on_missing_coverage:
            errors.append(msg)
        else:
            diagnostics.append(f"WARNING: {msg}")

    if fail_on_unclassified_swe:
        unbaselined = [r for r in unclassified_swe_refinement_reqs if r not in baseline_allowlist]
        if unbaselined:
            errors.append(
                f"Unclassified System-Refinement SWE requirement(s) missing SYSREQ-* or Derived (SW-only) "
                f"rationale ({len(unbaselined)}): {', '.join(unbaselined[:15])}"
                + (f" ... (+{len(unbaselined) - 15} more)" if len(unbaselined) > 15 else "")
            )

    report = {
        "declared_stakeholder_reqs": sorted(list(declared_stks)),
        "stakeholder_count": len(declared_stks),
        "stakeholder_coverage_pct": stk_coverage_pct,
        "uncovered_stakeholder_reqs": uncovered_stks,
        "sysreqs_missing_stakeholder": sysreqs_missing_stk,
        "dangling_stakeholder_citations": sorted(set(dangling_stk_citations)),
        "declared_sysreqs": sorted(list(declared_sysreqs)),
        "sysreq_count": len(declared_sysreqs),
        "covered_sysreqs": sorted(list(covered_sysreqs)),
        "covered_count": len(covered_sysreqs),
        "coverage_pct": coverage_pct,
        "uncovered_sysreqs": sorted(list(uncovered_sysreqs)),
        "sys_to_swe_map": {k: sorted(list(v)) for k, v in sys_to_swe.items()},
        "dangling_sysreq_citations": dangling_sysreq_citations,
        "forward_reverse_mismatches": len(reverse_only_links) + len(forward_only_links) + len(spec_trc_mismatches),
        "reverse_only_links": reverse_only_links,
        "forward_only_links": forward_only_links,
        "spec_trc_mismatches": spec_trc_mismatches,
        "undocumented_prefixes": undocumented_prefixes,
        "swe_derived_prefix_count": len(SWE_DERIVED_PREFIX_RATIONALES),
        "total_swe_reqs_count": len(swe_req_ids),
        "swe_refinement_total_count": swe_refinement_total_count,
        "swe_refinement_covered_count": swe_refinement_covered_count,
        "swe_refinement_coverage_pct": swe_refinement_coverage_pct,
        "swe_to_sys_map": swe_to_sys_map,
        "unlinked_swe_refinement_reqs": unlinked_swe_refinement_reqs,
        "swe_derived_sw_only_count": len(swe_derived_sw_only_map),
        "swe_derived_sw_only_map": dict(sorted(swe_derived_sw_only_map.items())),
        "unclassified_swe_refinement_reqs": unclassified_swe_refinement_reqs,
        "reverse_classified_count": reverse_classified_count,
        "reverse_classified_pct": reverse_classified_pct,
    }

    if errors:
        return False, [f"ERROR: {e}" for e in errors] + diagnostics, report

    stk_summary = (
        f"{len(covered_stks)}/{len(declared_stks)} STK-* covered; "
        if declared_stks
        else ""
    )
    diagnostics.append(
        f"PASS: 100% System-to-Software requirement traceability verified "
        f"({stk_summary}{len(covered_sysreqs)}/{len(declared_sysreqs)} SYSREQs covered by software requirements; "
        f"{swe_refinement_covered_count}/{swe_refinement_total_count} "
        f"[{swe_refinement_coverage_pct}%] SYSREQ-linked, "
        f"{len(swe_derived_sw_only_map)} Derived (SW-only), "
        f"{reverse_classified_count}/{swe_refinement_total_count} [{reverse_classified_pct}%] classified; "
        f"0 forward/reverse mismatches; zero dangling SYSREQs)."
    )
    return True, diagnostics, report


DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS = 7.0
_RELEASE_DOSSIER_DIR_RE = re.compile(r"^V\d+\.\d+.*$")
_RELEASE_TAG_VC_RE = re.compile(r"^(.+?)__(\d+)$")
_HEX_SHA_RE = re.compile(r"^[0-9a-fA-F]{7,40}$")
_DOSSIER_ARTIFACTS = (
    ("system_integration_results.json", True),
    ("verification_summary.md", True),
    ("management_release_approval.md", False),
)


def _run_freshness_git(args, repo_root, timeout=15):
    try:
        return subprocess.run(["git", *args], cwd=repo_root, capture_output=True, text=True, check=False, timeout=timeout)
    except (OSError, subprocess.TimeoutExpired) as exc:
        _log_swallowed_exception("tripwires_and_sys._run_freshness_git", exc)
        return None


def _parse_utc_timestamp(raw_value):
    text = str(raw_value or "").strip().strip("`")
    if not text:
        return None
    for fmt in ("%Y-%m-%d %H:%M:%S UTC", "%Y-%m-%d %H:%M:%S", "%Y-%m-%d"):
        try:
            return datetime.datetime.strptime(text, fmt).replace(tzinfo=datetime.timezone.utc)
        except ValueError:
            _unmatched = fmt
    try:
        dt = datetime.datetime.fromisoformat(text[:-1] + "+00:00" if text.endswith("Z") else text)
        return dt.replace(tzinfo=datetime.timezone.utc) if dt.tzinfo is None else dt.astimezone(datetime.timezone.utc)
    except ValueError:
        return None


def _normalize_dossier_tag_for_freshness(raw_tag, repo_root):
    cleaned = str(raw_tag or "").strip()
    if not cleaned or cleaned in (".", "..") or "/" in cleaned or "\\" in cleaned or ".." in cleaned:
        raise ValueError(f"Invalid release tag '{raw_tag}': must be a single safe path segment.")
    m = _RELEASE_TAG_VC_RE.match(cleaned)
    base_tag = m.group(1) if m else cleaned
    return cleaned if os.path.isdir(os.path.join(repo_root, "docs", "releases", cleaned)) else base_tag


def _is_shipped_release_tag(repo_root, dossier_tag):
    res = _run_freshness_git(["tag", "-l", dossier_tag, f"{dossier_tag}__*"], repo_root)
    return bool(res is not None and res.returncode == 0 and any(l.strip() for l in res.stdout.splitlines()))


def _resolve_freshness_target_sha(repo_root, target_ref=None):
    if target_ref is not None:
        eff_ref = str(target_ref).strip()
        if not eff_ref:
            return "", "", ""
    else:
        dev_res = _run_freshness_git(["rev-parse", "-q", "--verify", "refs/heads/develop"], repo_root)
        eff_ref = "develop" if (dev_res is not None and dev_res.returncode == 0) else "HEAD"
    res = _run_freshness_git(["rev-parse", "--verify", f"{eff_ref}^{{commit}}"], repo_root)
    if res is not None and res.returncode == 0 and _HEX_SHA_RE.fullmatch(res.stdout.strip()):
        full_sha = res.stdout.strip().lower()
        return eff_ref, full_sha, full_sha[:8]
    return eff_ref, "", ""


def _extract_dossier_artifact_metadata(dossier_dir, filename):
    fpath = os.path.join(dossier_dir, filename)
    if not os.path.isfile(fpath):
        return None, None, None
    try:
        with open(fpath, "r", encoding="utf-8") as fh:
            text = fh.read()
    except OSError as exc:
        return None, None, f"unreadable ({exc})"
    if filename == "system_integration_results.json":
        try:
            data = json.loads(text)
            return ((data.get("timestamp_utc") or data.get("timestamp")), data.get("git_commit"), None) if isinstance(data, dict) else (None, None, "invalid JSON object")
        except ValueError as exc:
            return None, None, f"malformed JSON ({exc})"
    if filename == "verification_summary.md":
        m_ts = re.search(r"\*\*Generation Timestamp\*\*:\s*`?([^`\n]+?)`?(?:\s{2,}|\s*$)", text, re.MULTILINE)
        m_sha = re.search(r"\*\*Baseline Commit\*\*:\s*`?([0-9a-fA-F]{7,40})`?", text)
        return (m_ts.group(1).strip() if m_ts else None), (m_sha.group(1).strip() if m_sha else None), None
    m_ts = re.search(r"\*\*Recorded\s*\(UTC\s*/\s*Local\)\*\*:\s*`?([^`/\n]+)`?", text)
    m_sha = re.search(r"\*\*Candidate Target Ref\*\*:[^\n]*->\s*`?([0-9a-fA-F]{7,40})`?", text) or re.search(r"\*\*Baseline Commit\*\*:\s*`?([0-9a-fA-F]{7,40})`?", text)
    raw_ts, raw_sha = (m_ts.group(1).strip() if m_ts else None), (m_sha.group(1).strip() if m_sha else None)
    if not raw_ts or not raw_sha:
        json_path = os.path.join(dossier_dir, "management_release_approval.json")
        if os.path.isfile(json_path):
            try:
                with open(json_path, "r", encoding="utf-8") as jh:
                    jdata = json.load(jh)
                if isinstance(jdata, dict):
                    raw_ts = raw_ts or (str(jdata["recorded_at_utc"]).strip() if jdata.get("recorded_at_utc") else None)
                    raw_sha = raw_sha or (str(jdata["target_commit_sha"]).strip() if jdata.get("target_commit_sha") else None)
            except (OSError, ValueError) as exc:
                _log_swallowed_exception("tripwires_and_sys._extract_dossier_artifact_metadata:json_fallback", exc)
    return raw_ts, raw_sha, None


def _evaluate_artifact_sha_lag(repo_root, raw_sha, target_sha, unresolved_target=False):
    if not target_sha:
        return {"sha_status": "UNRESOLVED_TARGET_REF" if unresolved_target else "UNCHECKED", "sha_lagging": bool(unresolved_target), "commits_behind": None, "non_release_files_changed": 0}
    cand = str(raw_sha or "").strip().lower()
    if not _HEX_SHA_RE.fullmatch(cand):
        return {"sha_status": "MISSING_OR_INVALID_SHA", "sha_lagging": True, "commits_behind": None, "non_release_files_changed": 0}
    if cand == target_sha or target_sha.startswith(cand) or cand.startswith(target_sha):
        return {"sha_status": "CURRENT", "sha_lagging": False, "commits_behind": 0, "non_release_files_changed": 0}
    anc = _run_freshness_git(["merge-base", "--is-ancestor", cand, target_sha], repo_root)
    if anc is None or anc.returncode != 0:
        return {"sha_status": "DIVERGED_OR_UNKNOWN", "sha_lagging": True, "commits_behind": None, "non_release_files_changed": 0}
    cnt_res = _run_freshness_git(["rev-list", "--count", f"{cand}..{target_sha}"], repo_root)
    commits_behind = int(cnt_res.stdout.strip()) if (cnt_res is not None and cnt_res.returncode == 0 and cnt_res.stdout.strip().isdigit()) else None
    diff_res = _run_freshness_git(["diff", "--name-only", f"{cand}..{target_sha}"], repo_root)
    if diff_res is not None and diff_res.returncode == 0:
        non_release = [p.strip().replace("\\", "/") for p in diff_res.stdout.splitlines() if p.strip() and not p.strip().replace("\\", "/").startswith("docs/releases/")]
        if not non_release:
            return {"sha_status": "CURRENT_DOCS_ONLY", "sha_lagging": False, "commits_behind": commits_behind or 0, "non_release_files_changed": 0}
        return {"sha_status": "LAGGING", "sha_lagging": True, "commits_behind": commits_behind, "non_release_files_changed": len(non_release)}
    return {"sha_status": "LAGGING", "sha_lagging": True, "commits_behind": commits_behind, "non_release_files_changed": 0}


def check_release_dossier_freshness(
    repo_root=None, release_tag=None, target_ref=None,
    max_age_days=DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS, now=None, include_released=False,
):
    """REQ-PRO-200.1 (ATT-11011): Evaluates release dossier freshness (> max_age_days / lagging SHA) with shipped-tag auto-scan exemption."""
    max_days = float(max_age_days)
    if not math.isfinite(max_days) or max_days <= 0:
        raise ValueError(f"max_age_days must be a positive finite number, got {max_age_days!r}.")
    root = os.path.abspath(repo_root) if repo_root else os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    ref_now = datetime.datetime.now(datetime.timezone.utc) if now is None else (now.replace(tzinfo=datetime.timezone.utc) if now.tzinfo is None else now.astimezone(datetime.timezone.utc))
    eff_ref, target_sha, target_short = _resolve_freshness_target_sha(root, target_ref=target_ref)
    target_ref_error = f"explicit target_ref '{eff_ref}' could not be resolved to a valid git commit SHA" if (target_ref is not None and not target_sha) else None
    releases_root = os.path.join(root, "docs", "releases")
    explicit_mode = release_tag is not None
    tags_to_check = (
        [_normalize_dossier_tag_for_freshness(release_tag, root)] if explicit_mode
        else (sorted(d for d in os.listdir(releases_root) if _RELEASE_DOSSIER_DIR_RE.match(d) and os.path.isdir(os.path.join(releases_root, d))) if os.path.isdir(releases_root) else [])
    )
    dossiers, skipped_released, stale_tags = [], [], []
    for tag in tags_to_check:
        shipped = _is_shipped_release_tag(root, tag)
        if shipped and not explicit_mode and not include_released:
            skipped_released.append(tag)
            continue
        dossier_dir, dossier_rel = os.path.join(releases_root, tag), f"docs/releases/{tag}"
        if not os.path.isdir(dossier_dir):
            dossiers.append({"release_tag": tag, "dossier_rel": dossier_rel, "exists": False, "is_released": shipped, "stale": True, "stale_reasons": [f"{dossier_rel}/ does not exist"], "artifacts": {fn: {"exists": False, "status": "missing", "stale": req} for fn, req in _DOSSIER_ARTIFACTS}})
            stale_tags.append(tag)
            continue
        artifacts, stale_reasons = {}, []
        for fname, required_if_active in _DOSSIER_ARTIFACTS:
            if not os.path.isfile(os.path.join(dossier_dir, fname)):
                art_stale = bool(required_if_active)
                artifacts[fname] = {"exists": False, "status": "missing", "stale": art_stale, "age_days": None, "timestamp_utc": None, "commit_sha": None, "sha_status": "MISSING", "reasons": [f"{fname} missing"] if art_stale else []}
                if art_stale:
                    stale_reasons.append(f"{fname}: missing")
                continue
            raw_ts, raw_sha, parse_err = _extract_dossier_artifact_metadata(dossier_dir, fname)
            art_reasons, age_days, ts_iso = [], None, None
            if parse_err:
                art_reasons.append(parse_err)
                sha_eval = {"sha_status": "UNPARSEABLE", "sha_lagging": True, "commits_behind": None, "non_release_files_changed": 0}
            else:
                parsed_dt = _parse_utc_timestamp(raw_ts)
                if parsed_dt is None:
                    art_reasons.append("missing or unparseable timestamp")
                else:
                    ts_iso = parsed_dt.strftime("%Y-%m-%dT%H:%M:%SZ")
                    age_days = round((ref_now - parsed_dt).total_seconds() / 86400.0, 2)
                    if age_days > max_days:
                        art_reasons.append(f"stale age {age_days:.1f}d > {max_days:g}d")
                sha_eval = _evaluate_artifact_sha_lag(root, raw_sha, target_sha, unresolved_target=bool(target_ref_error))
                if sha_eval["sha_lagging"]:
                    behind = sha_eval["commits_behind"]
                    art_reasons.append(target_ref_error if sha_eval["sha_status"] == "UNRESOLVED_TARGET_REF" else (f"lagging {eff_ref} ({target_short}) by {behind} commit(s)" if behind is not None else f"SHA {str(raw_sha or 'NONE')[:8]} {sha_eval['sha_status'].lower()} vs {eff_ref} ({target_short})"))
            art_stale = bool(art_reasons)
            artifacts[fname] = {"exists": True, "status": "stale" if art_stale else "fresh", "stale": art_stale, "age_days": age_days, "timestamp_utc": ts_iso, "commit_sha": str(raw_sha).strip() if raw_sha else None, "sha_status": sha_eval["sha_status"], "commits_behind": sha_eval["commits_behind"], "non_release_files_changed": sha_eval["non_release_files_changed"], "reasons": art_reasons}
            stale_reasons.extend(f"{fname}: {r}" for r in art_reasons)
        is_stale = bool(stale_reasons)
        dossiers.append({"release_tag": tag, "dossier_rel": dossier_rel, "exists": True, "is_released": shipped, "stale": is_stale, "stale_reasons": stale_reasons, "artifacts": artifacts})
        if is_stale:
            stale_tags.append(tag)
    return {"evaluated_at_utc": ref_now.strftime("%Y-%m-%dT%H:%M:%SZ"), "target_ref": eff_ref, "target_commit_sha": target_sha, "target_short_sha": target_short, "target_ref_error": target_ref_error, "max_age_days": max_days, "stale": bool(stale_tags or target_ref_error), "stale_count": len(stale_tags), "stale_tags": stale_tags, "skipped_released_tags": skipped_released, "dossiers": dossiers}


def verify_release_dossier_freshness(
    repo_root=None, release_tag=None, target_ref=None,
    max_age_days=DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS, now=None, fail_on_stale=False, include_released=False,
):
    """REQ-PRO-200.1 (ATT-11011): Advisory WARNING by default; fail-closed ERROR when fail_on_stale=True or explicit target_ref is unresolvable."""
    report = check_release_dossier_freshness(repo_root=repo_root, release_tag=release_tag, target_ref=target_ref, max_age_days=max_age_days, now=now, include_released=include_released)
    if report.get("target_ref_error"):
        return False, [f"ERROR: Release dossier freshness check failed (ATT-11011): {report['target_ref_error']}."]
    skipped = report["skipped_released_tags"]
    skip_note = f"; skipped {len(skipped)} shipped release(s): {', '.join(skipped)}" if skipped else ""
    if not report["stale"]:
        return True, [f"PASS: Release dossier freshness verified ({len(report['dossiers'])} active dossier(s) fresh <= {report['max_age_days']:g}d vs {report['target_ref']}@{report['target_short_sha'] or 'N/A'}{skip_note})."]
    prefix = "ERROR" if fail_on_stale else "WARNING"
    msgs = [f"{prefix}: Release dossier '{dos['dossier_rel']}/' is stale vs {report['target_ref']}@{report['target_short_sha'] or 'N/A'} (> {report['max_age_days']:g}d / lagging SHA — ATT-11011): {'; '.join(dos['stale_reasons'])}." for dos in report["dossiers"] if dos["stale"]]
    return (not fail_on_stale), msgs


