"""Modularized governance subsystem `living_docs_and_orphans` behind `tools/verify_requirement_governance.py`."""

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

def _verify_merge_safety_manifest_evidence(target_id, candidates, repo_root):
    """
    REQ-PRO-162.3 / ATT-10424: Validates a Merge-Safety Gate docs/releases/<baseline>/manifest.md
    that omits synthetic sprint XMLs and instead references per-ticket SHA-256 bundles and/or
    the latest Daily Tier-2 baseline manifest.
    Returns (handled: bool, ok: bool, diagnostics: list[str]).
    """
    releases_dir = os.path.join(repo_root, "docs", "releases")
    manifest_path = None
    for cand in candidates:
        cand_p = os.path.join(releases_dir, cand, "manifest.md")
        if os.path.isfile(cand_p):
            manifest_path = cand_p
            break
    if not manifest_path:
        return False, False, []

    try:
        with open(manifest_path, "r", encoding="utf-8") as f:
            text = f.read()
    except OSError as exc:
        return True, False, [f"ERROR: Failed to read manifest {manifest_path}: {exc}"]

    m_mode = re.search(r"^\-\s+\*\*Tier-2 Mode\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    if not m_mode or "merge-safety" not in m_mode.group(1).lower():
        return False, False, []

    ticket_keys = []
    seen_keys = set()
    for tkey in re.findall(r"docs/engineering/test_evidence/tickets/(ATT-\d+)/", text):
        if tkey not in seen_keys:
            seen_keys.add(tkey)
            ticket_keys.append(tkey)

    m_daily = re.search(r"^\-\s+\*\*Latest Daily Tier-2 Baseline\*\*:\s*`([^`]+)`", text, re.MULTILINE)
    daily_rel = m_daily.group(1).strip() if m_daily else ""

    errors = []
    verified_tickets = 0
    for tkey in ticket_keys:
        ok_b, diag_b = gov.verify_ticket_evidence_bundle(tkey, repo_root=repo_root, require_provenance=False)
        if not ok_b:
            errors.extend(diag_b)
            continue
        summary_p = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", tkey, "evidence_summary.json")
        if os.path.isfile(summary_p):
            try:
                with open(summary_p, "r", encoding="utf-8") as sf:
                    s_data = json.load(sf)
                verdict = str(s_data.get("verdict") or "").strip().upper()
                if verdict != "PASS":
                    errors.append(
                        f"ERROR: Referenced per-ticket evidence bundle {tkey} has non-PASS verdict '{verdict}'."
                    )
                    continue
            except Exception as exc:
                errors.append(f"ERROR: Failed to parse {summary_p}: {exc}")
                continue
        verified_tickets += 1

    daily_ok = False
    if daily_rel:
        daily_abs = os.path.join(repo_root, daily_rel)
        if not os.path.isfile(daily_abs):
            errors.append(
                f"ERROR: Merge-Safety Gate manifest '{manifest_path}' references missing Daily Tier-2 baseline '{daily_rel}'."
            )
        else:
            daily_ok = True

    if not errors and verified_tickets == 0 and not daily_ok:
        errors.append(
            f"ERROR: Merge-Safety Gate manifest '{manifest_path}' lacks both verified per-ticket SHA-256 bundles "
            f"and a valid Latest Daily Tier-2 Baseline reference."
        )

    if errors:
        return True, False, errors

    return True, True, [
        f"PASS: Verified Merge-Safety Gate manifest for target '{target_id}' "
        f"({manifest_path}, {verified_tickets} per-ticket bundle(s), daily_baseline={'yes' if daily_ok else 'none'})."
    ]


def verify_test_evidence(target_id=None, repo_root=None, require_ancestry=None, ancestry_refs=None):
    """
    REQ-PRO-100.4 / TST-PRO-100.2 / REQ-PRO-162.3 / REQ-PRO-153.3:
    Verifies that persistent test and coverage evidence records in docs/engineering/test_evidence/
    conform to schema and report zero test failures, recognizes Merge-Safety Gate manifests
    referencing per-ticket SHA-256 bundles and the latest Daily Tier-2 baseline without synthetic sprint XMLs,
    and enforces weekly_*.manifest.json SHA-256 integrity + commit/integrated_commit ancestry on post-cutoff baselines.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
    in_git = gov._is_git_worktree(repo_root)

    def _validate_weekly_record(json_path, data):
        fname = os.path.basename(json_path)
        if not fname.startswith("weekly_"):
            return []
        rec_errors = []
        stem = fname[:-5]
        manifest_path = os.path.join(os.path.dirname(json_path), f"{stem}.manifest.json")
        manifest_data = None
        if os.path.isfile(manifest_path):
            m_ok, m_errs, manifest_data = gov._verify_weekly_manifest_integrity(manifest_path)
            if not m_ok:
                rec_errors.extend(m_errs)
        ts_val = gov._parse_iso_utc(data.get("timestamp"))
        eff_commit = str(data.get("commit") or "").strip()
        eff_integrated = str(data.get("integrated_commit") or "").strip()
        if isinstance(manifest_data, dict):
            m_int = str(manifest_data.get("integrated_commit") or "").strip()
            if bool(eff_integrated) != bool(m_int):
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} integrated_commit ({eff_integrated or 'None'}) "
                    f"asymmetric with manifest ({m_int or 'None'})."
                )
                eff_integrated = ""
            elif m_int and eff_integrated and m_int != eff_integrated:
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} integrated_commit ({eff_integrated}) != manifest ({m_int})."
                )
                eff_integrated = ""

        if require_ancestry is False:
            check_anc = False
        elif require_ancestry is True:
            check_anc = True
        else:
            check_anc = bool(
                in_git
                and (
                    (ts_val is not None and ts_val >= gov.INTEGRATION_ANCESTRY_CUTOFF_UTC)
                    or bool(eff_integrated)
                )
            )
        if check_anc:
            if not os.path.isfile(manifest_path):
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} missing companion SHA-256 manifest {stem}.manifest.json (ATT-10512)."
                )
            if not in_git:
                rec_errors.append(
                    f"ERROR: Weekly evidence {fname} ancestry verification requires a Git repository (ATT-10512)."
                )
            else:
                cands = [c for c in (eff_commit, eff_integrated) if c]
                if not any(gov._is_commit_ancestor_of_refs(repo_root, c, refs=ancestry_refs) for c in cands):
                    rec_errors.append(
                        f"ERROR: Weekly evidence {fname} neither commit ({eff_commit or 'None'}) nor "
                        f"integrated_commit ({eff_integrated or 'None'}) is an ancestor of HEAD (ATT-10512)."
                    )
        return rec_errors

    if target_id and str(target_id).strip():
        clean_target = str(target_id).strip()
        slug = clean_target.replace("/", "_")
        candidates = [
            slug,
            f"sprint_{slug}" if not slug.startswith("sprint_") else slug,
            slug.replace("sprint_", "", 1) if slug.startswith("sprint_") else slug,
        ]
        weekly_norm = re.sub(r"^(weekly_\d{4})-(KW\d{2})$", r"\1_\2", slug, flags=re.IGNORECASE)
        if weekly_norm not in candidates:
            candidates.append(weekly_norm)

        found_json = None
        if os.path.isdir(evidence_dir):
            for cand in candidates:
                cand_p = os.path.join(evidence_dir, f"{cand}.json")
                if os.path.isfile(cand_p):
                    found_json = cand_p
                    break

        if not found_json:
            handled, ok_ms, diag_ms = _verify_merge_safety_manifest_evidence(
                clean_target, candidates, repo_root
            )
            if handled:
                return ok_ms, diag_ms
            if not os.path.isdir(evidence_dir):
                return False, [f"ERROR: Test evidence directory does not exist: {evidence_dir} (REQ-PRO-100.1)."]
            return False, [
                f"ERROR: Missing test evidence record for target '{target_id}'. "
                f"Expected one of {[os.path.join('docs/engineering/test_evidence', f'{c}.json') for c in candidates]}."
            ]

        try:
            with open(found_json, "r", encoding="utf-8") as f:
                data = json.load(f)
            unit_tests = data.get("unit_tests", {})
            failures = unit_tests.get("failures", 0)
            errors = unit_tests.get("errors", 0)
            if failures > 0 or errors > 0:
                return False, [f"ERROR: Test evidence for '{target_id}' reports {failures} failure(s) and {errors} error(s)."]
            w_errs = _validate_weekly_record(found_json, data)
            if w_errs:
                return False, w_errs
        except Exception as e:
            return False, [f"ERROR: Failed to parse test evidence JSON {found_json}: {e}"]

        return True, [f"PASS: Verified test evidence record for target '{target_id}' ({found_json})."]

    if not os.path.isdir(evidence_dir):
        return False, [f"ERROR: Test evidence directory does not exist: {evidence_dir} (REQ-PRO-100.1)."]

    all_files = sorted(os.listdir(evidence_dir))
    json_files = [f for f in all_files if f.endswith(".json") and not f.endswith(".manifest.json")]

    if not json_files:
        readme_path = os.path.join(evidence_dir, "README.md")
        if os.path.isfile(readme_path):
            return True, [f"PASS: docs/engineering/test_evidence/ is canonical and clean (README.md verified)."]
        return False, [f"ERROR: docs/engineering/test_evidence/ contains neither evidence records nor README.md."]

    diagnostics = []
    has_failing = False
    for jf in json_files:
        jp = os.path.join(evidence_dir, jf)
        try:
            with open(jp, "r", encoding="utf-8") as f:
                data = json.load(f)
            unit_tests = data.get("unit_tests", {})
            failures = unit_tests.get("failures", 0)
            errors = unit_tests.get("errors", 0)
            if failures > 0 or errors > 0:
                diagnostics.append(f"ERROR: Test evidence {jf} reports {failures} failure(s) and {errors} error(s).")
                has_failing = True
            w_errs = _validate_weekly_record(jp, data)
            if w_errs:
                diagnostics.extend(w_errs)
                has_failing = True
        except Exception as e:
            diagnostics.append(f"ERROR: Failed to parse test evidence {jf}: {e}")
            has_failing = True

    if has_failing:
        return False, diagnostics

    return True, [f"PASS: Verified {len(json_files)} test evidence record(s) in {evidence_dir} with 0 failures."]




def verify_engineering_directory_structure(eng_dir="docs/engineering"):
    """
    Verifies that docs/engineering/ contains only canonical ASPICE directories and approved files
    (no stray folders like summaries/, impl_plans/, test_reports/, implementation/, or stray symlinks),
    and enforces canonical test_evidence directory layout (Rule 8.4, REQ-PRO-100.1, REQ-PRO-067.3).
    """
    if not os.path.isdir(eng_dir):
        return True, []
    test_results_path = os.path.join(eng_dir, "test_results")
    if os.path.lexists(test_results_path):
        return False, [
            f"ERROR: {test_results_path} symlink is obsolete and retired (REQ-PRO-067.3, REQ-PRO-100). Use docs/engineering/test_evidence/ instead."
        ]
    unexpected = sorted(set(os.listdir(eng_dir)) - gov.ALLOWED_ENGINEERING_ENTRIES)
    if unexpected:
        return False, [
            f"ERROR: Non-canonical entries found in {eng_dir}/: {', '.join(unexpected)}. "
            f"Allowed entries: {', '.join(sorted(gov.ALLOWED_ENGINEERING_ENTRIES))}."
        ]
    return True, []


def verify_living_doc_directory_layout(repo_root=None):
    """
    Fail-closed enforcement of canonical living documentation directory layout (REQ-PRO-129.3).
    - docs/requirements/ MUST contain strictly regular files matching req_*.md (no SCRUM-*_plan.md or stray entries).
    - docs/tests/ MUST contain strictly regular files matching tst_*.md.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    layout_rules = [
        ("docs/requirements", "req_"),
        ("docs/tests", "tst_"),
    ]
    errors = []
    for rel_dir, required_prefix in layout_rules:
        abs_dir = os.path.join(repo_root, rel_dir)
        if not os.path.isdir(abs_dir):
            continue
        for entry in sorted(os.listdir(abs_dir)):
            abs_entry = os.path.join(abs_dir, entry)
            if (
                os.path.islink(abs_entry)
                or not os.path.isfile(abs_entry)
                or not entry.startswith(required_prefix)
                or not entry.endswith(".md")
            ):
                errors.append(
                    f"ERROR: Non-canonical entry '{entry}' in {rel_dir}/ "
                    f"(expected regular '{required_prefix}*.md' shard only, REQ-PRO-129.3)."
                )
    if errors:
        return False, errors
    return True, ["PASS: Living documentation directories contain only canonical req_*.md and tst_*.md shards."]


def verify_master_table_parity(repo_root=None):
    """
    Verifies that the summary tables in docs/requirements.md and docs/tests.md have 100% mathematical
    parity with actual parsed ### REQ-* and ### TST-* headings across the 9 domain shards (ATT-5431).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    errors = []
    specs = [
        ("docs/requirements.md", "docs/requirements", "REQ"),
        ("docs/tests.md", "docs/tests", "TST"),
    ]
    for master_rel, shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        shard_counts = {}
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            with open(fp, "r", encoding="utf-8") as f:
                lines = f.readlines()
            tot = ver = impl = plan = 0
            for l in lines:
                m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", l.strip())
                if not m:
                    continue
                tot += 1
                if "[Verified]" in l:
                    ver += 1
                elif "[Implemented]" in l:
                    impl += 1
                elif "[Retired]" in l or "[Superseded]" in l:
                    pass  # Terminal archive status: counted in Total, excluded from Planned / Open (REQ-PRO-161.3)
                else:
                    plan += 1
            shard_counts[fn] = (tot, ver, impl, plan)

            header_label = "Total Requirements" if prefix == "REQ" else "Total Tests"
            with open(fp, "r", encoding="utf-8") as f:
                shard_content = f.read()
            new_shard_content = re.sub(
                r"\*\*Total (?:Requirements|Tests)\*\*:\s*\d+",
                f"**{header_label}**: {tot}",
                shard_content,
                count=1,
            )
            if new_shard_content != shard_content:
                shard_rel = f"{shard_dir_rel}/{fn}"
                new_shard_content = gov.bump_work_product_header_on_edit(
                    new_shard_content, shard_rel, repo_root=repo_root
                )
                with open(fp, "w", encoding="utf-8") as f:
                    f.write(new_shard_content)

            header_label = "Total Requirements" if prefix == "REQ" else "Total Tests"
            with open(fp, "r", encoding="utf-8") as f:
                shard_content = f.read()
            new_shard_content = re.sub(
                r"\*\*Total (?:Requirements|Tests)\*\*:\s*\d+",
                f"**{header_label}**: {tot}",
                shard_content,
                count=1,
            )
            if new_shard_content != shard_content:
                shard_rel = f"{shard_dir_rel}/{fn}"
                new_shard_content = gov.bump_work_product_header_on_edit(
                    new_shard_content, shard_rel, repo_root=repo_root
                )
                with open(fp, "w", encoding="utf-8") as f:
                    f.write(new_shard_content)

        master_fp = os.path.join(repo_root, master_rel)
        if not os.path.exists(master_fp):
            continue
        with open(master_fp, "r", encoding="utf-8") as f:
            master_lines = f.readlines()

        grand_total = sum(c[0] for c in shard_counts.values())
        shards_checked = 0
        for lno, line in enumerate(master_lines, 1):
            m_preamble = re.search(r"links to the (\d+) domain-sharded", line)
            if m_preamble:
                stated_preamble = int(m_preamble.group(1))
                if stated_preamble != len(shard_counts):
                    errors.append(
                        f"{master_rel}:{lno}: Preamble shard count mismatch: "
                        f"Stated={stated_preamble}, Actual filesystem shard count={len(shard_counts)}."
                    )
            m_link = re.search(r"\((?:requirements|tests)/((?:req|tst)_[^)]+\.md)\)", line)
            if m_link:
                s_name = m_link.group(1)
                m_cells_4 = re.search(r"\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*$", line)
                m_cells_3 = re.search(r"\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*$", line)
                if m_cells_4:
                    t = int(m_cells_4.group(1))
                    v = int(m_cells_4.group(2))
                    i = int(m_cells_4.group(3))
                    p = int(m_cells_4.group(4))
                elif m_cells_3:
                    t = int(m_cells_3.group(1))
                    v = int(m_cells_3.group(2))
                    i = 0
                    p = int(m_cells_3.group(3))
                else:
                    errors.append(f"{master_rel}:{lno}: Table row for {s_name} missing numeric counts.")
                    continue
                shards_checked += 1
                if s_name in shard_counts:
                    exp_t, exp_v, exp_i, exp_p = shard_counts[s_name]
                    if (t, v, i, p) != (exp_t, exp_v, exp_i, exp_p):
                        errors.append(
                            f"{master_rel}:{lno}: Count mismatch for {s_name}: "
                            f"Table has Total={t}, Verified={v}, Implemented={i}, Planned={p}; "
                            f"Shard has Total={exp_t}, Verified={exp_v}, Implemented={exp_i}, Planned={exp_p}."
                        )
                else:
                    errors.append(f"{master_rel}:{lno}: Shard {s_name} referenced in table does not exist.")
            elif "Total Living " in line:
                m_tot = re.search(r"\*\*Total Living (?:Requirements|Tests)\*\*:\s*(\d+)", line)
                if m_tot:
                    reported_total = int(m_tot.group(1))
                    if reported_total != grand_total:
                        errors.append(
                            f"{master_rel}:{lno}: Grand total mismatch: "
                            f"Reported={reported_total}, Actual parsed sum={grand_total}."
                        )
                m_shards = re.search(r"across (\d+) domain shards", line)
                if m_shards:
                    reported_shards = int(m_shards.group(1))
                    if reported_shards != len(shard_counts):
                        errors.append(
                            f"{master_rel}:{lno}: Summary shard count mismatch: "
                            f"Reported={reported_shards}, Actual filesystem shard count={len(shard_counts)}."
                        )

        if shards_checked != len(shard_counts):
            errors.append(
                f"{master_rel}: Shard count mismatch: Table checked {shards_checked} shards, "
                f"filesystem has {len(shard_counts)} shards."
            )

    return len(errors) == 0, errors


def find_duplicate_heading_ids(repo_root=None):
    """
    Scans docs/requirements/*.md and docs/tests/*.md for requirement and test headings.
    Returns a dict mapping duplicate ID -> list of (relative_file_path, line_number) tuples.
    Only entries with len(occurrences) > 1 are included in the returned dict (REQ-PRO-066.1).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    specs = [
        ("docs/requirements", "REQ"),
        ("docs/tests", "TST"),
    ]
    seen = {}
    for shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            rel_path = os.path.join(shard_dir_rel, fn)
            abs_fp = os.path.join(abs_shard_dir, fn)
            with open(abs_fp, "r", encoding="utf-8") as f:
                for lno, line in enumerate(f, 1):
                    m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if m:
                        item_id = m.group(2)
                        seen.setdefault(item_id, []).append((rel_path, lno))

    return {item_id: locs for item_id, locs in sorted(seen.items()) if len(locs) > 1}


def verify_unique_ids(repo_root=None, fail_on_duplicates=False, legacy_allowlist=None):
    """
    Verifies that all ### REQ-* and ### TST-* heading IDs are unique (REQ-PRO-066 / TST-PRO-066).
    Reports every duplicate with file and line.

    If fail_on_duplicates is True (or --enforce-unique / --fail-on-duplicates CLI flag):
      Fails if ANY duplicate is detected, reporting file and line for each occurrence.
    If fail_on_duplicates is False (default):
      Known legacy duplicates present in legacy_allowlist (or LEGACY_DUPLICATE_IDS) are reported
      as WARNINGs without failing validation, preserving CI green status until ATT-6123.
      Any NEW duplicate ID (not in the allowlist) causes validation to fail.

    Returns (success: bool, diagnostics: list[str]).
    """
    if legacy_allowlist is None:
        legacy_allowlist = gov.LEGACY_DUPLICATE_IDS

    duplicates = find_duplicate_heading_ids(repo_root=repo_root)
    diagnostics = []

    if not duplicates:
        diagnostics.append("PASS: All REQ and TST heading IDs are unique across living documentation shards.")
        return True, diagnostics

    legacy_dups = {k: v for k, v in duplicates.items() if k in legacy_allowlist}
    new_dups = {k: v for k, v in duplicates.items() if k not in legacy_allowlist}

    for item_id, locs in sorted(duplicates.items()):
        loc_str = ", ".join(f"{fp}:{lno}" for fp, lno in locs)
        is_legacy = item_id in legacy_allowlist
        tag = "WARNING (Legacy duplicate)" if (is_legacy and not fail_on_duplicates) else "ERROR (Duplicate ID)"
        diagnostics.append(f"{tag}: {item_id} appears {len(locs)} times: {loc_str}")

    if fail_on_duplicates:
        diagnostics.insert(0, f"ERROR: Duplicate REQ/TST IDs detected ({len(duplicates)} duplicates).")
        return False, diagnostics

    if new_dups:
        diagnostics.insert(
            0,
            f"ERROR: {len(new_dups)} new duplicate REQ/TST ID(s) detected outside legacy allowlist: "
            f"{', '.join(sorted(new_dups.keys()))}."
        )
        return False, diagnostics

    diagnostics.insert(
        0,
        f"PASS: Zero new duplicate REQ/TST IDs detected ({len(legacy_dups)} legacy duplicates tolerated pending ATT-6123)."
    )
    return True, diagnostics


class DanglingReference:
    """Represents a single dangling reference from a living doc entry to a missing heading."""
    def __init__(self, source_file, line_no, source_id, target_id, target_type):
        self.source_file = source_file
        self.line_no = line_no
        self.source_id = source_id
        self.target_id = target_id
        self.target_type = target_type

    def __iter__(self):
        return iter((self.source_file, self.line_no, self.source_id, self.target_id))

    def __getitem__(self, item):
        if isinstance(item, int):
            return (self.source_file, self.line_no, self.source_id, self.target_id)[item]
        return getattr(self, item)

    def __repr__(self):
        return f"DanglingReference({self.source_file}:{self.line_no} [{self.source_id}] -> {self.target_id})"

    def __eq__(self, other):
        if isinstance(other, (tuple, list)):
            return (self.source_file, self.line_no, self.source_id, self.target_id) == tuple(other)
        if isinstance(other, DanglingReference):
            return (self.source_file, self.line_no, self.source_id, self.target_id) == (
                other.source_file,
                other.line_no,
                other.source_id,
                other.target_id,
            )
        return False


class DanglingReferencesList(list):
    """List containing all dangling references, with dictionary and attribute access for backward compatibility."""
    def __init__(self, dangling_tsts=None, dangling_reqs=None):
        tsts = list(dangling_tsts or [])
        reqs = list(dangling_reqs or [])
        super().__init__(tsts + reqs)
        self.dangling_tsts = tsts
        self.dangling_reqs = reqs

    def __getitem__(self, item):
        if item == "dangling_tsts":
            return self.dangling_tsts
        elif item == "dangling_reqs":
            return self.dangling_reqs
        return super().__getitem__(item)

    def get(self, key, default=None):
        if key == "dangling_tsts":
            return self.dangling_tsts
        elif key == "dangling_reqs":
            return self.dangling_reqs
        return default

    def __contains__(self, item):
        if item in ("dangling_tsts", "dangling_reqs"):
            return True
        return super().__contains__(item)


def _load_shard_sources(shards_arg, default_dir_rel, repo_root):
    """
    Normalizes shard inputs into a list of (rel_path, lines) tuples.
    Supports:
      - None (scans default_dir_rel under repo_root)
      - directory path (str)
      - dict: {rel_path: str_content_or_lines}
      - list/tuple of file paths
    """
    if shards_arg is None:
        abs_dir = os.path.join(repo_root, default_dir_rel) if repo_root else default_dir_rel
        if not os.path.isdir(abs_dir):
            return []
        result = []
        for fn in sorted(os.listdir(abs_dir)):
            if fn.endswith(".md"):
                rel_path = os.path.join(default_dir_rel, fn)
                abs_fp = os.path.join(abs_dir, fn)
                with open(abs_fp, "r", encoding="utf-8") as f:
                    result.append((rel_path, f.readlines()))
        return result
    elif isinstance(shards_arg, str) and os.path.isdir(shards_arg):
        result = []
        for fn in sorted(os.listdir(shards_arg)):
            if fn.endswith(".md"):
                rel_path = os.path.join(os.path.basename(shards_arg), fn)
                abs_fp = os.path.join(shards_arg, fn)
                with open(abs_fp, "r", encoding="utf-8") as f:
                    result.append((rel_path, f.readlines()))
        return result
    elif isinstance(shards_arg, dict):
        result = []
        for k, v in sorted(shards_arg.items()):
            if isinstance(v, str):
                lines = v.splitlines(keepends=True)
            else:
                lines = list(v)
            result.append((k, lines))
        return result
    elif isinstance(shards_arg, (list, tuple)):
        result = []
        for item in shards_arg:
            if isinstance(item, str) and os.path.isfile(item):
                with open(item, "r", encoding="utf-8") as f:
                    result.append((item, f.readlines()))
        return result
    return []


def find_dangling_references(req_shards=None, tst_shards=None, repo_root=None):
    """
    Extracts all cited TST IDs from the 'Tests' field of every REQ and verifies they match an existing ### TST-* heading.
    Extracts all cited REQ IDs from the 'Requirements' field of every TST and verifies they match an existing ### REQ-* heading.
    Reports all dangling references with source file, line, and missing target ID (REQ-PRO-070.1, REQ-PRO-070.2).

    Returns a DanglingReferencesList (supports list operations, attribute access (.dangling_tsts, .dangling_reqs),
    and dict key indexing ['dangling_tsts'], ['dangling_reqs']).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

    # 1. Discover all declared headings
    known_req_ids = set()
    known_tst_ids = set()

    for rel_path, lines in loaded_reqs:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_req_ids.add(m.group(2))

    for rel_path, lines in loaded_tsts:
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                known_tst_ids.add(m.group(2))

    dangling_tsts = []
    dangling_reqs = []

    # 2. Extract cited TST IDs in REQ entries
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                cur_req = m_h.group(2)
            m_f = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
            if m_f:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                for c in cites:
                    if c not in known_tst_ids:
                        dangling_tsts.append(
                            DanglingReference(
                                source_file=rel_path,
                                line_no=lno,
                                source_id=cur_req or "UNKNOWN",
                                target_id=c,
                                target_type="TST",
                            )
                        )

    # 3. Extract cited REQ IDs in TST entries
    for rel_path, lines in loaded_tsts:
        cur_tst = None
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                cur_tst = m_h.group(2)
            m_f = re.match(
                r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
                line,
                re.IGNORECASE,
            )
            if m_f:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                for c in cites:
                    if c not in known_req_ids:
                        dangling_reqs.append(
                            DanglingReference(
                                source_file=rel_path,
                                line_no=lno,
                                source_id=cur_tst or "UNKNOWN",
                                target_id=c,
                                target_type="REQ",
                            )
                        )

    return DanglingReferencesList(dangling_tsts=dangling_tsts, dangling_reqs=dangling_reqs)


def verify_tests_field_format(repo_root=None):
    """
    Verifies that all 'Tests:' fields in docs/requirements/*.md contain strictly backticked
    TST IDs (format `TST-[A-Z0-9_-]+`) or standardized placeholders (None, Planned, Review,
    Manual inspection) per REQ-PRO-075 (ATT-6125).
    Rejects truncated sentence fragments, dangling boolean checks, source code filenames (.kt, .java, .xml),
    and trailing inline metadata.
    Returns (is_ok: bool, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    pattern = re.compile(
        r"^(`TST-[A-Z0-9_-]+`|`?(?:None|Planned|Review|Manual inspection)`?)(\s*,\s*(`TST-[A-Z0-9_-]+`|`?(?:None|Planned|Review|Manual inspection)`?))*$",
        re.IGNORECASE,
    )

    req_dir = os.path.join(repo_root, "docs", "requirements")
    if not os.path.isdir(req_dir):
        return True, ["PASS: No requirement shards found to validate."]

    req_files = sorted(
        [
            os.path.join(req_dir, f)
            for f in os.listdir(req_dir)
            if f.startswith("req_") and f.endswith(".md")
        ]
    )
    diagnostics = []
    errors = []

    for fpath in req_files:
        rel_path = os.path.relpath(fpath, repo_root)
        with open(fpath, "r", encoding="utf-8") as fp:
            cur_req = None
            for idx, line in enumerate(fp):
                m_req = re.match(r"^(#{2,4})\s*(\[)?(REQ-[A-Z0-9_-]+)", line.strip())
                if m_req:
                    cur_req = m_req.group(3)
                m_test = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
                if m_test and cur_req:
                    val = m_test.group(1).strip()
                    # Check for unclosed backticks
                    if val.count("`") % 2 != 0:
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] unclosed backtick in Tests field: '{val}'"
                        )
                        continue
                    # Check for source code files
                    if re.search(r"\.(?:kt|java|xml)\b", val):
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] source code file in Tests field: '{val}'"
                        )
                        continue
                    # Check against conforming pattern
                    if not pattern.match(val):
                        errors.append(
                            f"ERROR: {rel_path}:{idx+1} [{cur_req}] invalid Tests field format: '{val}'"
                        )

    if errors:
        diagnostics.append(f"FAIL: {len(errors)} Tests field format violation(s) detected across requirement shards (REQ-PRO-075):")
        diagnostics.extend(errors)
        return False, diagnostics

    diagnostics.append("PASS: All Tests fields in requirement shards conform to valid TST ID and placeholder syntax (REQ-PRO-075).")
    return True, diagnostics


def verify_dangling_references(
    repo_root=None,
    fail_on_dangling=False,
    legacy_tst_allowlist=None,
    legacy_req_allowlist=None,
    req_shards=None,
    tst_shards=None,
):
    """
    Verifies that all cited REQ and TST references resolve to authentic headings (REQ-PRO-070 / TST-PRO-070).
    Reports all dangling references with source file, line number, source ID, and missing target ID.

    If fail_on_dangling is True (or --enforce-links / --fail-on-dangling CLI flag):
      Fails if ANY dangling reference is detected (including legacy items).
    If fail_on_dangling is False (default):
      Known legacy dangling references present in allowlists are reported as WARNINGs without failing validation.
      Any NEW dangling reference (not in the allowlist) causes validation to fail.

    Returns (success: bool, diagnostics: list[str]).
    """
    if legacy_tst_allowlist is None:
        legacy_tst_allowlist = gov.LEGACY_DANGLING_TST_REFS
    if legacy_req_allowlist is None:
        legacy_req_allowlist = gov.LEGACY_DANGLING_REQ_REFS

    dangling = find_dangling_references(req_shards=req_shards, tst_shards=tst_shards, repo_root=repo_root)
    diagnostics = []

    if not dangling:
        diagnostics.append("PASS: All cited REQ and TST references resolve to authentic headings.")
        return True, diagnostics

    new_dangling = []
    legacy_dangling = []

    for ref in dangling:
        is_legacy = (
            (ref.target_type == "TST" and ref.target_id in legacy_tst_allowlist)
            or (ref.target_type == "REQ" and ref.target_id in legacy_req_allowlist)
        )
        if is_legacy and not fail_on_dangling:
            legacy_dangling.append(ref)
            tag = "WARNING (Legacy dangling reference)"
        else:
            new_dangling.append(ref)
            tag = "ERROR (Dangling reference)"

        diagnostics.append(
            f"{tag}: {ref.source_file}:{ref.line_no} [{ref.source_id}] cites non-existent {ref.target_id}."
        )

    if fail_on_dangling:
        diagnostics.insert(
            0,
            f"ERROR: Dangling REQ/TST references detected ({len(dangling)} references, strict enforcement active)."
        )
        return False, diagnostics

    if new_dangling:
        diagnostics.insert(
            0,
            f"ERROR: {len(new_dangling)} new dangling REQ/TST reference(s) detected outside legacy allowlist: "
            f"{', '.join(sorted(set(r.target_id for r in new_dangling)))}."
        )
        return False, diagnostics

    diagnostics.insert(
        0,
        f"PASS: Zero new dangling REQ/TST references detected ({len(legacy_dangling)} legacy references tolerated pending A-08.x)."
    )
    return True, diagnostics


class TraceabilityOrphansResult:
    """Represents the outcome of bidirectional REQ-TST orphan discovery (REQ-PRO-087, REQ-PRO-127.1)."""
    def __init__(
        self,
        declared_reqs,
        declared_tsts,
        orphan_reqs,
        dangling_req_cites,
        tsts_without_reqs,
        asymmetric_req_to_tst=None,
        asymmetric_tst_to_req=None,
    ):
        self.declared_reqs = set(declared_reqs)
        self.declared_tsts = set(declared_tsts)
        self.orphan_reqs = sorted(orphan_reqs)
        self.dangling_req_cites = list(dangling_req_cites)
        self.tsts_without_reqs = sorted(tsts_without_reqs)
        self.asymmetric_req_to_tst = sorted(asymmetric_req_to_tst or [])
        self.asymmetric_tst_to_req = sorted(asymmetric_tst_to_req or [])


def load_traceability_baseline(baseline_path=None, repo_root=None):
    """
    Loads and validates the JSON traceability orphan baseline (REQ-PRO-087.3).
    Returns dict: {"orphan_requirements": set(str), "metadata": dict, "raw": dict, "path": str, "exists": bool}.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    if baseline_path is None:
        baseline_path = os.path.join(repo_root, "tools", "traceability_baseline.json")
    elif not os.path.isabs(baseline_path):
        baseline_path = os.path.join(repo_root, baseline_path)

    if not os.path.isfile(baseline_path):
        return {
            "orphan_requirements": set(),
            "metadata": {},
            "raw": {},
            "path": baseline_path,
            "exists": False,
        }

    with open(baseline_path, "r", encoding="utf-8") as f:
        data = json.load(f)

    orphans = set(data.get("orphan_requirements", []))
    return {
        "orphan_requirements": orphans,
        "metadata": data.get("metadata", {}),
        "raw": data,
        "path": baseline_path,
        "exists": True,
    }


def find_traceability_orphans(req_shards=None, tst_shards=None, repo_root=None):
    """
    Computes bidirectional REQ-TST traceability orphans across living doc shards (REQ-PRO-087).
    Discovers:
      1. All declared REQ IDs in requirement shards.
      2. All declared TST IDs in test shards.
      3. All REQ IDs cited by TST entries across supported fields:
         'Requirements:', 'Requirement(s):', 'Target Requirement:', 'Requirements Covered:', 'Verifies:'.
      4. Orphan REQs: declared REQs not cited by ANY test specification.
      5. Dangling target REQs: REQs cited by TSTs that do not exist in declared REQs.
      6. TSTs without REQs: TSTs that do not cite any REQ.
    Returns TraceabilityOrphansResult.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    loaded_reqs = _load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = _load_shard_sources(tst_shards, "docs/tests", repo_root)

    known_req_ids = set()
    req_to_tsts = {}
    tst_citation_pattern = re.compile(
        r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)",
        re.IGNORECASE,
    )
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                clean_id = m.group(2).rstrip("-_")
                if clean_id not in ("REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN"):
                    known_req_ids.add(clean_id)
                    cur_req = clean_id
                    req_to_tsts.setdefault(cur_req, set())
                else:
                    cur_req = None
                continue
            m_t = tst_citation_pattern.match(line)
            if m_t and cur_req:
                t_cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_t.group(1))
                for tc in t_cites:
                    clean_tc = tc.rstrip("-_")
                    if clean_tc not in ("TST-XXX", "TST-DOM-NNN"):
                        req_to_tsts[cur_req].add(clean_tc)

    known_tst_ids = set()
    tst_to_reqs = {}
    cited_req_ids = set()
    dangling_cites = []
    tsts_without_reqs = []

    req_citation_pattern = re.compile(
        r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
        re.IGNORECASE,
    )

    for rel_path, lines in loaded_tsts:
        cur_tst = None
        cur_tst_has_cites = False
        for lno, line in enumerate(lines, 1):
            m_h = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m_h:
                if cur_tst and not cur_tst_has_cites:
                    tsts_without_reqs.append(cur_tst)
                cur_tst = m_h.group(2).rstrip("-_")
                cur_tst_has_cites = False
                if cur_tst not in ("TST-XXX", "TST-DOM-NNN"):
                    known_tst_ids.add(cur_tst)
                    tst_to_reqs.setdefault(cur_tst, set())
                else:
                    cur_tst = None
            m_f = req_citation_pattern.match(line)
            if m_f and cur_tst:
                val = m_f.group(1)
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", val)
                clean_cites = [
                    c.rstrip("-_")
                    for c in cites
                    if c.rstrip("-_") not in ("REQ-XXX", "REQ-DOM-NNN", "REQ-DOM-XXX", "REQ-NNN")
                ]
                if clean_cites:
                    cur_tst_has_cites = True
                    for c in clean_cites:
                        cited_req_ids.add(c)
                        tst_to_reqs[cur_tst].add(c)
                        if c not in known_req_ids:
                            dangling_cites.append(
                                DanglingReference(
                                    source_file=rel_path,
                                    line_no=lno,
                                    source_id=cur_tst,
                                    target_id=c,
                                    target_type="REQ",
                                )
                            )
        if cur_tst and not cur_tst_has_cites:
            tsts_without_reqs.append(cur_tst)

    orphan_reqs = sorted(known_req_ids - cited_req_ids)

    asymmetric_req_to_tst = []
    for req_id in sorted(req_to_tsts):
        for tst_id in sorted(req_to_tsts[req_id]):
            if req_id not in tst_to_reqs.get(tst_id, set()):
                asymmetric_req_to_tst.append((req_id, tst_id))

    asymmetric_tst_to_req = []
    for tst_id in sorted(tst_to_reqs):
        for req_id in sorted(tst_to_reqs[tst_id]):
            if req_id in known_req_ids and tst_id not in req_to_tsts.get(req_id, set()):
                asymmetric_tst_to_req.append((tst_id, req_id))

    return TraceabilityOrphansResult(
        declared_reqs=known_req_ids,
        declared_tsts=known_tst_ids,
        orphan_reqs=orphan_reqs,
        dangling_req_cites=dangling_cites,
        tsts_without_reqs=tsts_without_reqs,
        asymmetric_req_to_tst=asymmetric_req_to_tst,
        asymmetric_tst_to_req=asymmetric_tst_to_req,
    )


def verify_traceability_orphans(
    repo_root=None,
    baseline_path=None,
    fail_on_orphans=True,
    req_shards=None,
    tst_shards=None,
):
    """
    Verifies machine-verified bidirectional requirement-to-test traceability (REQ-PRO-087 / ASPICE Finding F4).
    Enforces Acceptance Criteria 1, 2, and 3:
      - Criterion 1: Fails on any requirement without a verifying test that is not in the baseline.
      - Criterion 2: Fails on any test referencing a non-existent requirement.
      - Criterion 3: Fails if new orphans are added (ratchet inflation) or baseline count grows.
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    diagnostics = []
    errors = []

    res = find_traceability_orphans(req_shards=req_shards, tst_shards=tst_shards, repo_root=repo_root)
    baseline_info = load_traceability_baseline(baseline_path=baseline_path, repo_root=repo_root)
    baseline_orphans = baseline_info["orphan_requirements"]

    # 1. Check Criterion 2: Tests referencing non-existent requirements
    if res.dangling_req_cites:
        for ref in res.dangling_req_cites:
            msg = f"ERROR (Criterion 2): {ref.source_file}:{ref.line_no} [{ref.source_id}] references non-existent requirement {ref.target_id}."
            errors.append(msg)
            diagnostics.append(msg)

    # 2. Check tests without requirements
    if res.tsts_without_reqs:
        for tst in res.tsts_without_reqs:
            msg = f"ERROR: Test specification {tst} does not declare any requirement in 'Verifies:' / 'Requirement(s):' field."
            errors.append(msg)
            diagnostics.append(msg)

    # 3. Check Criterion 1: Requirements without verifying test not in baseline
    unbaselined_orphans = sorted(set(res.orphan_reqs) - baseline_orphans)
    if unbaselined_orphans:
        for req in unbaselined_orphans:
            msg = f"ERROR (Criterion 1): Requirement {req} has no verifying test and is not recorded in traceability baseline."
            errors.append(msg)
            diagnostics.append(msg)

    # 4. Check Criterion 3: Ratchet monotonicity & baseline staleness
    # If an orphan in the baseline has been resolved, the baseline MUST shrink (|B_{t+1}| <= |B_t|)
    stale_orphans = sorted(baseline_orphans - set(res.orphan_reqs))
    if stale_orphans and baseline_info["exists"]:
        msg = (
            f"ERROR (Criterion 3 Ratchet): Traceability baseline contains {len(stale_orphans)} resolved requirement(s): "
            f"{', '.join(stale_orphans)}. Baseline must shrink when orphans are resolved (|B_next| <= |B_curr|). "
            f"Update {os.path.relpath(baseline_info['path'], repo_root)}."
        )
        errors.append(msg)
        diagnostics.append(msg)

    if len(res.orphan_reqs) > len(baseline_orphans) and baseline_info["exists"]:
        msg = (
            f"ERROR (Criterion 3 Ratchet): Current orphan count ({len(res.orphan_reqs)}) exceeds baseline count "
            f"({len(baseline_orphans)}). Traceability baseline can only shrink, never grow."
        )
        if msg not in errors:
            errors.append(msg)
            diagnostics.append(msg)

    # 5. Check Criterion 4: Symmetric REQ <-> TST edge equality (REQ-PRO-127.1)
    # Baselined legacy orphan REQs remain tolerated until resolved in traceability_baseline.json.
    unbaselined_asymmetric_req_to_tst = [
        (r, t) for (r, t) in res.asymmetric_req_to_tst if r not in baseline_orphans
    ]
    for req_id, tst_id in unbaselined_asymmetric_req_to_tst:
        msg = (
            f"ERROR (Criterion 4 Symmetric REQ->TST): Requirement {req_id} cites {tst_id} in 'Tests:', "
            f"but {tst_id} does not cite {req_id} back."
        )
        errors.append(msg)
        diagnostics.append(msg)

    for tst_id, req_id in res.asymmetric_tst_to_req:
        msg = (
            f"ERROR (Criterion 4 Symmetric TST->REQ): Test {tst_id} cites {req_id}, "
            f"but {req_id} does not cite {tst_id} back in 'Tests:'."
        )
        errors.append(msg)
        diagnostics.append(msg)

    report = {
        "total_reqs": len(res.declared_reqs),
        "total_tsts": len(res.declared_tsts),
        "orphan_count": len(res.orphan_reqs),
        "orphan_reqs": res.orphan_reqs,
        "unbaselined_orphans": unbaselined_orphans,
        "stale_orphans": stale_orphans,
        "dangling_cites": [ref.target_id for ref in res.dangling_req_cites],
        "asymmetric_req_to_tst": unbaselined_asymmetric_req_to_tst,
        "asymmetric_tst_to_req": list(res.asymmetric_tst_to_req),
        "baseline_count": len(baseline_orphans),
    }

    if errors:
        if fail_on_orphans:
            diagnostics.insert(0, f"ERROR: Traceability orphan governance failed with {len(errors)} violation(s).")
            return False, diagnostics, report
        else:
            diagnostics.insert(0, f"WARNING: Traceability orphan governance detected {len(errors)} violation(s) (non-blocking).")
            return True, diagnostics, report

    diagnostics.append(
        f"PASS: 100% REQ-TST bidirectional traceability verified ({len(res.orphan_reqs)} legacy orphans tolerated in baseline)."
    )
    return True, diagnostics, report


def find_code_traceability_orphans(
    repo_root=None,
    search_dirs=None,
    req_shards=None,
    tst_shards=None,
):
    """
    Scans codebase (app/src/main, app/src/test, app/src/androidTest, and tools/) for cited
    REQ-* and TST-* tokens and asserts that each cited token resolves to an authentic declared
    heading in living documentation (REQ-PRO-104.1).
    Returns (orphan_reqs: dict[str, list], orphan_tsts: dict[str, list], scanned_files: int).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    known_req_ids = set()
    req_dir = os.path.join(repo_root, "docs/requirements")
    if os.path.isdir(req_dir):
        for fn in os.listdir(req_dir):
            if fn.endswith(".md"):
                with open(os.path.join(req_dir, fn), "r", encoding="utf-8") as f:
                    for line in f:
                        m = re.match(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):?", line.strip())
                        if m:
                            known_req_ids.add(m.group(1))

    known_tst_ids = set()
    tst_dir = os.path.join(repo_root, "docs/tests")
    if os.path.isdir(tst_dir):
        for fn in os.listdir(tst_dir):
            if fn.endswith(".md"):
                with open(os.path.join(tst_dir, fn), "r", encoding="utf-8") as f:
                    for line in f:
                        m = re.match(r"^#{2,4}\s+(TST-[A-Z0-9_-]+):?", line.strip())
                        if m:
                            known_tst_ids.add(m.group(1))

    if search_dirs is None:
        search_dirs = [
            "app/src/main",
            "app/src/play",
            "app/src/opensource",
            "app/src/test",
            "app/src/testPlay",
            "app/src/testOpensource",
            "app/src/androidTest",
            "tools",
            "device_testing",
        ]

    req_pat = re.compile(r"(?<![A-Za-z0-9_-])REQ-[A-Z]+-[0-9]+(?:\.[0-9]+)?(?![A-Za-z0-9_-])")
    tst_pat = re.compile(r"(?<![A-Za-z0-9_-])TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?(?![A-Za-z0-9_-])")

    ignored_file_patterns = {
        "test_verify_requirement_governance.py",
        "traceability_baseline.json",
        "verified_tst_ratchet_baseline.json",
    }

    orphan_reqs = {}
    orphan_tsts = {}
    scanned_files = 0

    for s_dir in search_dirs:
        abs_s_dir = os.path.join(repo_root, s_dir)
        if not os.path.isdir(abs_s_dir):
            continue
        is_tools = s_dir in ("tools", "device_testing") or s_dir.startswith(("tools/", "device_testing/"))
        for root, dirs, files in os.walk(abs_s_dir):
            for f in files:
                if f in ignored_file_patterns or f.endswith(".pyc") or f.endswith(".class"):
                    continue
                if is_tools and (f.startswith("test_") or "/test" in root or "\\test" in root):
                    continue
                if not (f.endswith(".kt") or f.endswith(".java") or f.endswith(".xml") or f.endswith(".py")):
                    continue
                scanned_files += 1
                fp = os.path.join(root, f)
                rel_fp = os.path.relpath(fp, repo_root)
                with open(fp, "r", encoding="utf-8", errors="ignore") as fh:
                    content = fh.read()
                has_req = "REQ-" in content
                has_tst = "TST-" in content
                if not has_req and not has_tst:
                    continue
                for line_no, line in enumerate(content.splitlines(), 1):
                    if has_req and "REQ-" in line:
                        for m in req_pat.finditer(line):
                            token = m.group(0)
                            base_id = token.split(".")[0]
                            if (
                                base_id.startswith("REQ-SIM-")
                                or base_id.startswith("REQ-XXX")
                                or base_id.startswith("REQ-DOM-")
                                or base_id.startswith("REQ-NNN")
                                or (is_tools and base_id in ("REQ-TST-005", "REQ-TST-006"))
                            ):
                                continue
                            if base_id not in known_req_ids:
                                orphan_reqs.setdefault(base_id, []).append((rel_fp, line_no))

                    if has_tst and "TST-" in line:
                        for m in tst_pat.finditer(line):
                            token = m.group(0)
                            base_id = token.split(".")[0]
                            if (
                                base_id.startswith("TST-SIM-")
                                or base_id.startswith("TST-XXX")
                                or base_id.startswith("TST-DOM-")
                                or base_id.startswith("TST-NNN")
                                or (is_tools and base_id in ("TST-TST-005", "TST-TST-006", "TST-XXX-001"))
                            ):
                                continue
                            if base_id not in known_tst_ids:
                                orphan_tsts.setdefault(base_id, []).append((rel_fp, line_no))

    return orphan_reqs, orphan_tsts, scanned_files


def verify_code_traceability_orphans(
    repo_root=None,
    search_dirs=None,
    fail_on_orphans=True,
):
    """
    Verifies that zero orphan REQ or TST identifiers exist in production or test code (REQ-PRO-104.1).
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    orphan_reqs, orphan_tsts, scanned_count = find_code_traceability_orphans(
        repo_root=repo_root, search_dirs=search_dirs
    )
    diagnostics = []
    errors = []

    if orphan_reqs:
        for req_id, occurrences in sorted(orphan_reqs.items()):
            msg = f"ERROR: Code orphan requirement {req_id} cited in {len(occurrences)} location(s), e.g. {occurrences[0][0]}:{occurrences[0][1]}."
            errors.append(msg)
            diagnostics.append(msg)

    if orphan_tsts:
        for tst_id, occurrences in sorted(orphan_tsts.items()):
            msg = f"ERROR: Code orphan test specification {tst_id} cited in {len(occurrences)} location(s), e.g. {occurrences[0][0]}:{occurrences[0][1]}."
            errors.append(msg)
            diagnostics.append(msg)

    report = {
        "orphan_req_count": len(orphan_reqs),
        "orphan_tst_count": len(orphan_tsts),
        "orphan_reqs": sorted(orphan_reqs.keys()),
        "orphan_tsts": sorted(orphan_tsts.keys()),
        "scanned_files": scanned_count,
    }

    if errors:
        if fail_on_orphans:
            diagnostics.insert(0, f"ERROR: Code-to-shard traceability orphan check failed with {len(errors)} orphan(s).")
            return False, diagnostics, report
        else:
            diagnostics.insert(0, f"WARNING: Code-to-shard traceability orphan check detected {len(errors)} orphan(s) (non-blocking).")
            return True, diagnostics, report

    diagnostics.append(
        f"PASS: Zero code-to-shard requirement or test orphans detected in codebase ({scanned_count} files scanned)."
    )
    return True, diagnostics, report



