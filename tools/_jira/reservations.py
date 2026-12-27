"""Modularized Jira subsystem `reservations` behind `tools/jira_util.py`."""

import base64
import contextlib
import fcntl
import hashlib
import json
import math
import os
import random
import re
import ssl
import subprocess
import sys
import tempfile
import time
import urllib.request
from datetime import date, datetime, timedelta, timezone
from urllib.parse import urlencode
from _jira.diagnostics import _facade_file, _log_swallowed_exception, ju

ID_RESERVATION_LOCK_FILE = "/tmp/att_id_reservation.lock"


@contextlib.contextmanager
def id_reservation_lock(lock_path=ID_RESERVATION_LOCK_FILE, timeout_sec=30.0, poll_interval=0.05):
    """Acquires exclusive POSIX flock on lock_path for atomic ID reservations (REQ-PRO-106.1)."""
    lock_dir = os.path.dirname(os.path.abspath(lock_path))
    if lock_dir and not os.path.exists(lock_dir):
        os.makedirs(lock_dir, exist_ok=True)

    fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o600)
    try:
        os.fchmod(fd, 0o600)
    except OSError as _exc:
        _log_swallowed_exception("reservations.id_reservation_lock:15", _exc)
    start_time = time.time()
    acquired = False
    try:
        while True:
            try:
                fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
                acquired = True
                break
            except (BlockingIOError, IOError, OSError):
                elapsed = time.time() - start_time
                if elapsed >= timeout_sec:
                    raise TimeoutError(f"Timeout ({timeout_sec:.1f}s) exceeded waiting for reservation lock on {lock_path}")
                time.sleep(poll_interval)
        yield fd
    finally:
        if acquired:
            try:
                fcntl.flock(fd, fcntl.LOCK_UN)
            except OSError as _exc:
                _log_swallowed_exception("reservations.id_reservation_lock:35", _exc)
        try:
            os.close(fd)
        except OSError as _exc:
            _log_swallowed_exception("reservations.id_reservation_lock:39", _exc)


def resolve_shared_ledger_path(ledger_dir=None):
    """
    Resolves the shared ID reservation ledger path (REQ-PRO-106.1).
    Prioritizes explicit ledger_dir (for test isolation), then git common dir, then .git fallback.
    """
    if ledger_dir:
        return os.path.join(os.path.abspath(ledger_dir), "att_id_reservations.json")
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
            capture_output=True,
            text=True,
            check=True,
            timeout=30,
        )
        cdir = res.stdout.strip()
        if cdir and os.path.isdir(cdir):
            return os.path.join(cdir, "att_id_reservations.json")
    except Exception as _exc:
        _log_swallowed_exception("reservations.resolve_shared_ledger_path:61", _exc)
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--git-common-dir"],
            capture_output=True,
            text=True,
            check=True,
            timeout=30,
        )
        cdir = res.stdout.strip()
        if cdir:
            return os.path.abspath(os.path.join(cdir, "att_id_reservations.json"))
    except Exception as _exc:
        _log_swallowed_exception("reservations.resolve_shared_ledger_path:74", _exc)
    return os.path.abspath(os.path.join(".git", "att_id_reservations.json"))


def load_reservation_ledger(ledger_path):
    """Loads reservation ledger data, returning {'version': 1, 'reservations': []} if absent/corrupt."""
    if not os.path.exists(ledger_path):
        return {"version": 1, "reservations": []}
    try:
        with open(ledger_path, "r", encoding="utf-8") as f:
            data = json.load(f)
            if isinstance(data, dict) and "reservations" in data:
                return data
            elif isinstance(data, list):
                return {"version": 1, "reservations": data}
    except Exception as _exc:
        _log_swallowed_exception("reservations.load_reservation_ledger:90", _exc)
    return {"version": 1, "reservations": []}


def save_reservation_ledger(ledger_path, data):
    """Atomically saves reservation ledger data via temp file and os.replace."""
    d = os.path.dirname(ledger_path)
    if d and not os.path.exists(d):
        os.makedirs(d, exist_ok=True)
    temp_path = f"{ledger_path}.tmp.{os.getpid()}"
    with open(temp_path, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, sort_keys=True)
    os.replace(temp_path, ledger_path)


def purge_expired_reservations(ledger_data):
    """Purges expired reservations based on ISO expires_at timestamp (REQ-PRO-106.4)."""
    now_iso = ju.datetime.now(timezone.utc).isoformat()
    active = []
    purged = []
    for item in ledger_data.get("reservations", []):
        exp = item.get("expires_at")
        if exp and exp < now_iso:
            purged.append(item)
        else:
            active.append(item)
    ledger_data["reservations"] = active
    return purged


def get_max_allocated_id(domain, id_type, repo_root=None, ledger_data=None):
    """
    Computes maximum allocated ID for a given domain and type by scanning:
    1. Local living doc shards (docs/requirements/*.md or docs/tests/*.md)
    2. Local sprint/* branches in git
    3. Active reservations in ledger_data
    (REQ-PRO-106.2)
    """
    domain = domain.strip().upper()
    id_type = id_type.strip().upper()
    max_id = 0
    pat = re.compile(rf"\b{re.escape(id_type)}-{re.escape(domain)}-(\d+)\b")

    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(ju._tools_dir, ".."))

    # 1. Local filesystem scan
    target_dirs = []
    if id_type == "REQ":
        target_dirs.append(os.path.join(repo_root, "docs", "requirements"))
        target_dirs.append(os.path.join(repo_root, "docs"))
    else:
        target_dirs.append(os.path.join(repo_root, "docs", "tests"))
        target_dirs.append(os.path.join(repo_root, "docs"))

    for tdir in target_dirs:
        if os.path.isdir(tdir):
            for fname in os.listdir(tdir):
                if fname.endswith(".md"):
                    fpath = os.path.join(tdir, fname)
                    try:
                        with open(fpath, "r", encoding="utf-8", errors="ignore") as f:
                            content = f.read()
                            for m in pat.finditer(content):
                                num = int(m.group(1))
                                if num > max_id:
                                    max_id = num
                    except Exception as _exc:
                        _log_swallowed_exception("reservations.get_max_allocated_id:158", _exc)

    # 2. Scan sprint/* branches in git if available
    try:
        res = subprocess.run(
            ["git", "for-each-ref", "--format=%(refname:short)", "refs/heads/sprint/"],
            capture_output=True,
            text=True,
            cwd=repo_root,
            timeout=30,
        )
        branches = [b.strip() for b in res.stdout.splitlines() if b.strip()]
        for br in branches:
            file_pattern = "docs/requirements/*.md" if id_type == "REQ" else "docs/tests/*.md"
            res2 = subprocess.run(
                ["git", "grep", "-h", "-o", "-E", f"{id_type}-{domain}-[0-9]+", br, "--", file_pattern],
                capture_output=True,
                text=True,
                cwd=repo_root,
                timeout=30,
            )
            for line in res2.stdout.splitlines():
                m = pat.search(line.strip())
                if m:
                    num = int(m.group(1))
                    if num > max_id:
                        max_id = num
    except Exception as _exc:
        _log_swallowed_exception("reservations.get_max_allocated_id:186", _exc)

    # 3. Active reservations in ledger
    if ledger_data:
        for item in ledger_data.get("reservations", []):
            if item.get("domain", "").upper() == domain and item.get("type", "").upper() == id_type:
                m = pat.search(item.get("id", ""))
                if m:
                    num = int(m.group(1))
                    if num > max_id:
                        max_id = num

    return max_id


def reserve_id(domain, id_type, ticket, count=1, specific_id=None, ttl_days=7, ledger_dir=None, repo_root=None):
    """
    Atomically reserves count IDs under POSIX flock (REQ-PRO-106.1, REQ-PRO-106.2).
    Returns list of reserved ID strings (e.g. ['REQ-PRO-106', 'TST-PRO-106']).
    """
    domain = domain.strip().upper()
    id_type = id_type.strip().upper()
    ticket = ticket.strip().upper()
    ledger_path = resolve_shared_ledger_path(ledger_dir)

    types_to_reserve = []
    if id_type in ("BOTH", "ALL"):
        types_to_reserve = ["REQ", "TST"]
    elif id_type in ("REQ", "TST"):
        types_to_reserve = [id_type]
    else:
        raise ValueError(f"Invalid id_type '{id_type}'. Expected REQ, TST, or BOTH.")

    reserved_ids = []
    with id_reservation_lock():
        ledger_data = load_reservation_ledger(ledger_path)
        purge_expired_reservations(ledger_data)

        now = ju.datetime.now(timezone.utc)
        now_iso = now.isoformat()
        expires_at = (now + timedelta(days=ttl_days)).isoformat()

        if specific_id is not None:
            for t in types_to_reserve:
                if isinstance(specific_id, int):
                    num = specific_id
                elif str(specific_id).isdigit():
                    num = int(specific_id)
                else:
                    m = re.search(r"(\d+)$", str(specific_id))
                    num = int(m.group(1)) if m else None
                if num is None:
                    raise ValueError(f"Could not parse numeric ID from specific_id='{specific_id}'")
                id_str = f"{t}-{domain}-{num:03d}" if num < 1000 else f"{t}-{domain}-{num}"

                for item in ledger_data.get("reservations", []):
                    if item.get("id", "").upper() == id_str.upper():
                        if item.get("ticket", "").upper() != ticket:
                            raise ValueError(f"ID '{id_str}' is already reserved by ticket '{item.get('ticket')}'")

                ledger_data["reservations"] = [
                    r for r in ledger_data.get("reservations", [])
                    if not (r.get("id", "").upper() == id_str.upper() and r.get("ticket", "").upper() == ticket)
                ]
                ledger_data["reservations"].append({
                    "id": id_str,
                    "type": t,
                    "domain": domain,
                    "ticket": ticket,
                    "reserved_at": now_iso,
                    "expires_at": expires_at,
                })
                reserved_ids.append(id_str)
        else:
            if id_type in ("BOTH", "ALL"):
                req_max = get_max_allocated_id(domain, "REQ", repo_root=repo_root, ledger_data=ledger_data)
                tst_max = get_max_allocated_id(domain, "TST", repo_root=repo_root, ledger_data=ledger_data)
                start_num = max(req_max, tst_max) + 1
                for offset in range(count):
                    curr_num = start_num + offset
                    for t in ["REQ", "TST"]:
                        id_str = f"{t}-{domain}-{curr_num:03d}" if curr_num < 1000 else f"{t}-{domain}-{curr_num}"
                        ledger_data["reservations"].append({
                            "id": id_str,
                            "type": t,
                            "domain": domain,
                            "ticket": ticket,
                            "reserved_at": now_iso,
                            "expires_at": expires_at,
                        })
                        reserved_ids.append(id_str)
            else:
                curr_max = get_max_allocated_id(domain, id_type, repo_root=repo_root, ledger_data=ledger_data)
                start_num = curr_max + 1
                for offset in range(count):
                    curr_num = start_num + offset
                    id_str = f"{id_type}-{domain}-{curr_num:03d}" if curr_num < 1000 else f"{id_type}-{domain}-{curr_num}"
                    ledger_data["reservations"].append({
                        "id": id_str,
                        "type": id_type,
                        "domain": domain,
                        "ticket": ticket,
                        "reserved_at": now_iso,
                        "expires_at": expires_at,
                    })
                    reserved_ids.append(id_str)

        save_reservation_ledger(ledger_path, ledger_data)

    return reserved_ids


def release_id(ticket, id_str=None, ledger_dir=None):
    """Releases active reservations for ticket (and optionally id_str) (REQ-PRO-106.4)."""
    ticket = ticket.strip().upper()
    ledger_path = resolve_shared_ledger_path(ledger_dir)
    with id_reservation_lock():
        ledger_data = load_reservation_ledger(ledger_path)
        purge_expired_reservations(ledger_data)
        remaining = []
        released = []
        for item in ledger_data.get("reservations", []):
            match_ticket = item.get("ticket", "").upper() == ticket
            match_id = (id_str is None) or (item.get("id", "").upper() == id_str.strip().upper())
            if match_ticket and match_id:
                released.append(item)
            else:
                remaining.append(item)
        ledger_data["reservations"] = remaining
        save_reservation_ledger(ledger_path, ledger_data)
    return released


def list_reservations(domain=None, ticket=None, ledger_dir=None):
    """Lists active, non-expired reservations (REQ-PRO-106.4)."""
    ledger_path = resolve_shared_ledger_path(ledger_dir)
    with id_reservation_lock():
        ledger_data = load_reservation_ledger(ledger_path)
        purge_expired_reservations(ledger_data)
        save_reservation_ledger(ledger_path, ledger_data)
        res = ledger_data.get("reservations", [])
        if domain:
            res = [r for r in res if r.get("domain", "").upper() == domain.strip().upper()]
        if ticket:
            res = [r for r in res if r.get("ticket", "").upper() == ticket.strip().upper()]
        return res


def verify_stage2_id_reservations(subtask_key, text_or_file, parent_key=None, ledger_dir=None, repo_root=None):
    """
    Verifies that all newly introduced REQ-* and TST-* IDs in Stage 2 deliverable
    are reserved for parent_key in the shared reservation ledger (REQ-PRO-106.3).
    Returns (success: bool, errors: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(ju._tools_dir, ".."))

    content = ""
    if parent_key:
        cand = os.path.join(repo_root, "docs", "engineering", "test_specs", f"{parent_key}_test_spec.md")
        if os.path.exists(cand):
            try:
                with open(cand, "r", encoding="utf-8") as f:
                    content = f.read()
            except Exception as _exc:
                _log_swallowed_exception("reservations.verify_stage2_id_reservations:351", _exc)
    if not content and text_or_file:
        if text_or_file.startswith("@") and os.path.exists(text_or_file[1:]):
            try:
                with open(text_or_file[1:], "r", encoding="utf-8") as f:
                    content = f.read()
            except Exception as _exc:
                _log_swallowed_exception("reservations.verify_stage2_id_reservations:358", _exc)
        else:
            content = text_or_file

    if not content:
        return True, []

    id_pat = re.compile(r"\b(REQ-[A-Z]+-\d+|TST-[A-Z]+-\d+)\b")
    candidate_ids = set()

    lines = content.splitlines()
    in_target_section = False
    for line in lines:
        if re.search(r"##\s+(?:1\.\s+Requirement\s+Specification|4\.\s+Test\s+Specification|5\.\s+Traceability\s+Matrix)", line, re.IGNORECASE):
            in_target_section = True
        elif re.search(r"##\s+(?:2\.\s+Requirement\s+Archaeology|3\.\s+Acceptance\s+Criteria)", line, re.IGNORECASE):
            in_target_section = False

        if in_target_section or re.search(r"(?:###|Requirement\s+Mapping:|Test\s+Spec\s+ID:)\s*(?:REQ|TST)-[A-Z]+-\d+", line):
            for m in id_pat.finditer(line):
                candidate_ids.add(m.group(1))

    if not candidate_ids:
        for m in id_pat.finditer(content):
            candidate_ids.add(m.group(1))

    # Filter out IDs that already exist in git base (HEAD~1, master, or base sprint)
    net_new_ids = set()
    for cid in candidate_ids:
        exists_in_base = False
        try:
            res = subprocess.run(
                ["git", "grep", "-q", "-E", rf"\b{re.escape(cid)}\b", "HEAD~1", "--", "docs/requirements/*.md", "docs/tests/*.md"],
                capture_output=True,
                cwd=repo_root,
                timeout=30,
            )
            if res.returncode == 0:
                exists_in_base = True
        except Exception as _exc:
            _log_swallowed_exception("reservations.verify_stage2_id_reservations:398", _exc)

        if not exists_in_base:
            net_new_ids.add(cid)

    if not net_new_ids:
        return True, []

    ledger_path = resolve_shared_ledger_path(ledger_dir)
    ledger_data = load_reservation_ledger(ledger_path)
    purge_expired_reservations(ledger_data)

    errors = []
    res_map = {}
    for r in ledger_data.get("reservations", []):
        res_map[r.get("id", "").upper()] = r.get("ticket", "").upper()

    parent_norm = (parent_key or "").strip().upper()
    for nid in sorted(net_new_ids):
        owner = res_map.get(nid.upper())
        if not owner:
            errors.append(
                f"ID '{nid}' has not been reserved for ticket '{parent_key}' in the shared reservation ledger. Run 'jira_util.py reserve-id' first."
            )
        elif parent_norm and owner != parent_norm:
            errors.append(
                f"ID '{nid}' is reserved for ticket '{owner}', not '{parent_key}'."
            )

    return (len(errors) == 0), errors


