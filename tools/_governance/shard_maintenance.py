"""Modularized governance subsystem `shard_maintenance` behind `tools/verify_requirement_governance.py`."""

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

def verify_shard_header_counts(repo_root=None):
    """
    Verifies that declared **Total Requirements / Tests** header counts match parsed section headings
    across all 18 living documentation shards with 100% parity (REQ-PRO-104.2).
    Returns (success: bool, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    specs = [
        ("docs/requirements", "REQ", "Total Requirements"),
        ("docs/tests", "TST", "Total Tests"),
    ]
    errors = []
    checked_shards = 0
    for shard_dir_rel, prefix, header_label in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            checked_shards += 1
            tot = 0
            declared_header = None
            with open(fp, "r", encoding="utf-8") as f:
                for line in f:
                    if declared_header is None:
                        m_hdr = re.search(r"\*\*Total (?:Requirements|Tests)\*\*:\s*(\d+)", line)
                        if m_hdr:
                            declared_header = int(m_hdr.group(1))
                    m_sec = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if m_sec:
                        tot += 1

            if declared_header is None:
                errors.append(f"ERROR: {fn} missing '**{header_label}**: N' header count.")
            elif declared_header != tot:
                errors.append(
                    f"ERROR: {fn} header count ({declared_header}) does not match actual {prefix} count ({tot})."
                )

    if errors:
        return False, errors
    return True, [f"PASS: All {checked_shards} domain shard header counts match parsed sections with 100% parity."]


def verify_shard_sizes(repo_root=None, max_lines=4000):
    """
    Verifies all living documentation shards under docs/requirements/ and docs/tests/
    do not exceed max_lines using pure Python stdlib (REQ-PRO-093.3, REQ-PRO-127.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    total_shards = 0
    errors = []
    for rel_dir in ("docs/requirements", "docs/tests"):
        abs_dir = os.path.join(repo_root, rel_dir)
        if not os.path.isdir(abs_dir):
            continue
        for fn in sorted(os.listdir(abs_dir)):
            if not fn.endswith(".md"):
                continue
            abs_fp = os.path.join(abs_dir, fn)
            if not os.path.isfile(abs_fp):
                continue
            total_shards += 1
            with open(abs_fp, "r", encoding="utf-8") as fh:
                line_count = sum(1 for _ in fh)
            if line_count > max_lines:
                errors.append(
                    f"ERROR: {rel_dir}/{fn} ({line_count} lines) exceeds {max_lines}-line shard limit (REQ-PRO-093.3)."
                )
    if errors:
        return False, errors
    return True, [
        f"PASS: All {total_shards} domain shards are within line limits (limit: {max_lines} lines)."
    ]


def recalculate_master_index_tables(repo_root=None):
    """
    Recalculates summary tables ('Total', 'Verified', 'Planned / Open') and total requirement/test
    counts in docs/requirements.md and docs/tests.md based on actual parsed section headings
    in the 9 domain shards under docs/requirements/ and docs/tests/ (ATT-5431, REQ-PRO-041.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    specs = [
        ("docs/requirements.md", "docs/requirements", "REQ"),
        ("docs/tests.md", "docs/tests", "TST"),
    ]
    recalculated = []
    for master_rel, shard_dir_rel, prefix in specs:
        abs_shard_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_shard_dir):
            continue
        shard_counts = {}
        for fn in sorted(os.listdir(abs_shard_dir)):
            if not fn.endswith(".md"):
                continue
            fp = os.path.join(abs_shard_dir, fn)
            tot = ver = impl = plan = 0
            with open(fp, "r", encoding="utf-8") as f:
                for line in f:
                    m = re.match(r"^(#{2,4})\s*(" + prefix + r"-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
                    if not m:
                        continue
                    tot += 1
                    if "[Verified]" in line:
                        ver += 1
                    elif "[Implemented]" in line:
                        impl += 1
                    elif "[Retired]" in line or "[Superseded]" in line:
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

        master_fp = os.path.join(repo_root, master_rel)
        if not os.path.exists(master_fp):
            continue
        with open(master_fp, "r", encoding="utf-8") as f:
            master_lines = f.readlines()

        grand_total = sum(c[0] for c in shard_counts.values())
        grand_verified = sum(c[1] for c in shard_counts.values())
        grand_implemented = sum(c[2] for c in shard_counts.values())
        grand_planned = sum(c[3] for c in shard_counts.values())

        new_lines = []
        changed = False
        for line in master_lines:
            new_line = line
            if re.search(r"\|\s*Total\s*\|\s*Verified\s*\|\s*Planned\s*/\s*Open\s*\|", line):
                new_line = re.sub(
                    r"\|\s*Total\s*\|\s*Verified\s*\|\s*Planned\s*/\s*Open\s*\|",
                    "| Total | Verified | Implemented | Planned / Open |",
                    line,
                )
            elif re.search(r"\|\s*:---\s*:\s*\|\s*:---\s*:\s*\|\s*:---\s*:\s*\|", line) and line.count(":---:") == 3:
                new_line = line.rstrip() + " :---: |\n"
            m_link = re.search(r"\((?:requirements|tests)/((?:req|tst)_[^)]+\.md)\)", line)
            if m_link:
                s_name = m_link.group(1)
                if s_name in shard_counts:
                    t, v, i, p = shard_counts[s_name]
                    new_line = re.sub(
                        r"\|\s*\d+\s*\|\s*\d+(?:\s*\|\s*\d+)?\s*\|\s*\d+\s*\|(\s*)$",
                        rf"| {t} | {v} | {i} | {p} |\1",
                        line,
                    )
            elif "links to the " in line:
                new_line = re.sub(
                    r"(links to the )\d+( domain-sharded)",
                    rf"\g<1>{len(shard_counts)}\g<2>",
                    line,
                )
            elif "Total Living " in line:
                new_line = re.sub(
                    r"(\*\*Total Living (?:Requirements|Tests)\*\*:\s*)\d+(\s*across )\d+(\s*domain shards\.)",
                    rf"\g<1>{grand_total}\g<2>{len(shard_counts)}\g<3>",
                    line,
                )
            if new_line != line:
                changed = True
            new_lines.append(new_line)

        if changed:
            joined = gov.bump_work_product_header_on_edit(
                "".join(new_lines), master_rel, repo_root=repo_root
            )
            with open(master_fp, "w", encoding="utf-8") as f:
                f.write(joined)
            msg = f"Recalculated master index table in {master_rel}: Total={grand_total}, Verified={grand_verified}, Implemented={grand_implemented}, Planned={grand_planned}."
            print(msg)
            recalculated.append(msg)
        else:
            recalculated.append(f"Master index table in {master_rel} is already up to date.")
    return recalculated


def _split_living_doc_blocks(lines, prefix):
    """Parses a REQ or TST shard into heading blocks: list of dicts {id, base_id, start_idx, end_idx, heading, body_lines}."""
    heading_re = re.compile(rf"^###\s+({prefix}-[A-Z]+-\d+(?:\.\d+)?)[^:\n]*:\s*(.+)$")
    blocks = []
    cur = None
    for idx, line in enumerate(lines):
        stripped = line.strip()
        m = heading_re.match(stripped)
        if m:
            if cur is not None:
                cur["end_idx"] = idx
                blocks.append(cur)
            raw_id = m.group(1)
            cur = {
                "id": raw_id,
                "base_id": raw_id.split(".")[0],
                "start_idx": idx,
                "end_idx": len(lines),
                "heading": line,
                "body_lines": [],
            }
            continue
        if cur is not None:
            if stripped.startswith("## ") or stripped == "---":
                cur["end_idx"] = idx
                blocks.append(cur)
                cur = None
            else:
                cur["body_lines"].append(line)
    if cur is not None:
        cur["end_idx"] = len(lines)
        blocks.append(cur)
    return blocks


def find_specs_for_ticket(ticket_key, repo_root=None):
    """
    Locates owning REQ-* and TST-* specification blocks for `ticket_key` across
    docs/requirements/*.md and docs/tests/*.md (ATT-9516 / REQ-PRO-142.2).
    Matches heading (ATT-XXXX) or - **Tickets**: / - **Ticket**: / - **Jira**: lines,
    plus bidirectional - **Tests**: / - **Requirement(s)**: cross-references.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    tk = str(ticket_key or "").strip().upper()
    if not tk:
        return {"reqs": [], "tsts": []}

    tk_re = re.compile(rf"\b{re.escape(tk)}\b", re.IGNORECASE)
    meta_ticket_re = re.compile(r"^\s*-\s*\*\*(?:Tickets?|Jira)\*\*\s*:", re.IGNORECASE)
    tests_ref_re = re.compile(r"^\s*-\s*\*\*Tests?\*\*\s*:\s*(.+)$", re.IGNORECASE)
    reqs_ref_re = re.compile(
        r"^\s*-\s*\*\*(?:Requirement(?:\(s\)|s)?(?:\s+Covered)?|Target\s+Requirement|Verifies)\*\*\s*:\s*(.+)$",
        re.IGNORECASE,
    )
    req_id_re = re.compile(r"\bREQ-[A-Z]+-\d+\b")
    tst_id_re = re.compile(r"\bTST-[A-Z]+-\d+\b")

    all_reqs = []
    all_tsts = []

    for shard_dir_rel, prefix, bucket in (
        ("docs/requirements", "REQ", all_reqs),
        ("docs/tests", "TST", all_tsts),
    ):
        abs_dir = os.path.join(repo_root, shard_dir_rel)
        if not os.path.isdir(abs_dir):
            continue
        for fname in sorted(os.listdir(abs_dir)):
            if not fname.endswith(".md"):
                continue
            rel_path = f"{shard_dir_rel}/{fname}"
            abs_path = os.path.join(abs_dir, fname)
            with open(abs_path, "r", encoding="utf-8") as f:
                lines = f.read().splitlines(keepends=True)
            for blk in _split_living_doc_blocks(lines, prefix):
                blk["rel_path"] = rel_path
                blk["abs_path"] = abs_path
                direct = bool(tk_re.search(blk["heading"]))
                linked_tests = set()
                linked_reqs = set()
                for bl in blk["body_lines"]:
                    if meta_ticket_re.match(bl) and tk_re.search(bl):
                        direct = True
                    m_t = tests_ref_re.match(bl)
                    if m_t:
                        linked_tests.update(tst_id_re.findall(m_t.group(1)))
                    m_r = reqs_ref_re.match(bl)
                    if m_r:
                        linked_reqs.update(req_id_re.findall(m_r.group(1)))
                blk["direct_match"] = direct
                blk["linked_tests"] = linked_tests
                blk["linked_reqs"] = linked_reqs
                bucket.append(blk)

    matched_req_ids = {b["base_id"] for b in all_reqs if b["direct_match"]}
    matched_tst_ids = {b["base_id"] for b in all_tsts if b["direct_match"]}

    # Fixed-point bidirectional traversal (forward and reverse REQ <-> TST edges)
    changed = True
    while changed:
        changed = False
        for b in all_reqs:
            if b["base_id"] in matched_req_ids:
                before = len(matched_tst_ids)
                matched_tst_ids.update(b["linked_tests"])
                if len(matched_tst_ids) != before:
                    changed = True
            elif b["linked_tests"] & matched_tst_ids:
                matched_req_ids.add(b["base_id"])
                changed = True
        for b in all_tsts:
            if b["base_id"] in matched_tst_ids:
                before = len(matched_req_ids)
                matched_req_ids.update(b["linked_reqs"])
                if len(matched_req_ids) != before:
                    changed = True
            elif b["linked_reqs"] & matched_req_ids:
                matched_tst_ids.add(b["base_id"])
                changed = True

    return {
        "reqs": [b for b in all_reqs if b["base_id"] in matched_req_ids],
        "tsts": [b for b in all_tsts if b["base_id"] in matched_tst_ids],
    }


def revert_verified_specs_for_ticket(
    ticket_key,
    defect_key=None,
    reason=None,
    repo_root=None,
    sync_indexes=True,
):
    """
    Reverts [Verified] REQ-* and TST-* specifications linked to `ticket_key` back to
    [Implemented] (Reverted: <defect_label>) with explicit `- **Reverted By**:` linkage
    and synchronizes master index tables (ATT-9516 / REQ-PRO-142.2).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    matches = find_specs_for_ticket(ticket_key, repo_root=repo_root)
    defect_label = str(defect_key).strip() if defect_key and str(defect_key).strip() else "PO Rejection"
    reason_clean = str(reason).strip() if reason and str(reason).strip() else f"Reverted on {defect_label}"
    today_iso = datetime.date.today().isoformat()

    reverted_reqs = []
    reverted_tsts = []
    already_non_verified = []
    modified_files = []

    blocks_by_file = {}
    for kind, blk_list in (("REQ", matches["reqs"]), ("TST", matches["tsts"])):
        for blk in blk_list:
            blocks_by_file.setdefault((blk["abs_path"], blk["rel_path"]), []).append((kind, blk))

    for (abs_path, rel_path), items in sorted(blocks_by_file.items()):
        with open(abs_path, "r", encoding="utf-8") as f:
            lines = f.read().splitlines(keepends=True)

        file_changed = False
        # Process from bottom to top so line insertions preserve earlier indices
        for kind, blk in sorted(items, key=lambda pair: pair[1]["start_idx"], reverse=True):
            h_idx = blk["start_idx"]
            heading_line = lines[h_idx]
            has_verified = bool(re.search(r"\[(?:Status:\s*)?Verified[^\]]*\]", heading_line, re.IGNORECASE))
            if not has_verified:
                already_non_verified.append(blk["base_id"])
                continue

            cleaned_heading = re.sub(r"[ \t]*\(Reverted:[^)]*\)", "", heading_line, flags=re.IGNORECASE)
            new_heading = re.sub(
                r"\[(?:Status:\s*)?Verified[^\]]*\]",
                f"[Implemented] (Reverted: {defect_label})",
                cleaned_heading,
                count=1,
                flags=re.IGNORECASE,
            )
            lines[h_idx] = new_heading
            file_changed = True

            # Insert or update `- **Reverted By**:` line cleanly inside block metadata
            revert_bullet = f"- **Reverted By**: `{defect_label}` ({today_iso}) — {reason_clean}\n"
            existing_rev_idx = None
            insert_idx = h_idx + 1
            for bi in range(h_idx + 1, blk["end_idx"]):
                stripped_b = lines[bi].strip()
                if stripped_b.startswith("- **Reverted By**:"):
                    existing_rev_idx = bi
                    break
                if re.match(r"^-\s*\*\*(?:Target Release|Tests?|Requirement\(s\)|Tickets?|Jira|Priority|Type|Verification Method)\*\*:", stripped_b):
                    insert_idx = bi + 1
            if existing_rev_idx is not None:
                lines[existing_rev_idx] = revert_bullet
            else:
                lines.insert(insert_idx, revert_bullet)

            if kind == "REQ":
                reverted_reqs.append(blk["base_id"])
            else:
                reverted_tsts.append(blk["base_id"])

        if file_changed:
            new_content = gov.bump_work_product_header_on_edit("".join(lines), rel_path, repo_root=repo_root)
            with open(abs_path, "w", encoding="utf-8") as f:
                f.write(new_content)
            modified_files.append(rel_path)

    if modified_files and sync_indexes:
        recalculate_master_index_tables(repo_root=repo_root)

    return {
        "ticket_key": ticket_key,
        "defect_key": defect_key,
        "defect_label": defect_label,
        "reverted_reqs": sorted(set(reverted_reqs)),
        "reverted_tsts": sorted(set(reverted_tsts)),
        "already_non_verified": sorted(set(already_non_verified)),
        "modified_files": modified_files,
    }

