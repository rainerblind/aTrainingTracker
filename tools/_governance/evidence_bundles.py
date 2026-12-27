"""Modularized governance subsystem `evidence_bundles` behind `tools/verify_requirement_governance.py`."""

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

EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS = 1796018800  # 2026-11-30T07:06:40+01:00 (post-ATT-9896 baseline)
LEGACY_INFLIGHT_BUNDLE_TICKETS = frozenset({"ATT-9894", "ATT-9895"})
# ATT-10512: Cutoff past 2026-12-13_02_Spät merge window so ATT-10512 & concurrent in-flight lanes
# do not self-fail before the new --merge-ticket reconciliation lands; any bundle carrying
# integrated_commit is enforced immediately regardless of timestamp.
INTEGRATION_ANCESTRY_CUTOFF_UTC = datetime.datetime(2026, 12, 13, 21, 0, 0, tzinfo=datetime.timezone.utc)
LEGACY_INFLIGHT_ANCESTRY_TICKETS = frozenset({"ATT-10512", "ATT-8977", "ATT-10477", "ATT-10460"})
# ATT-10504 / Q50-05: Enforce diff-added/modified *Test*.kt coverage in junit_summary.json
# on post-cutoff bundles while grandfathering historical pre-ATT-10504 bundles unless explicitly requested.
DIFF_TEST_COMPLETENESS_CUTOFF_UTC = datetime.datetime(2026, 12, 14, 0, 15, 0, tzinfo=datetime.timezone.utc)
_SHA256_HEX_RE = re.compile(r"^[0-9a-f]{64}$")
_JVM_TEST_ANNOTATION_RE = re.compile(
    r"^@(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory)$"
)
_JVM_RUNWITH_ANNOTATION_RE = re.compile(
    r"^@(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:RunWith|Suite)$"
)
_JVM_PACKAGE_DECL_RE = re.compile(r"^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*;?", re.MULTILINE)
_JVM_CLASS_MODIFIERS = frozenset({
    "public", "internal", "protected", "private", "open", "abstract", "final",
    "sealed", "inner", "static", "data", "enum", "value", "inline", "annotation",
    "companion", "expect", "actual", "external",
})
_JVM_DECL_RESET_KEYWORDS = frozenset({
    "fun", "val", "var", "interface", "object", "package", "import", "typealias",
})
_JVM_TOKEN_RE = re.compile(
    r"`[^`\n]+`|@[A-Za-z_][A-Za-z0-9_.]*|[A-Za-z_][A-Za-z0-9_]*|[{}();:.=]|\n"
)


def _consume_jvm_char_literal(text, i, n, out):
    """Consume a single-quoted char literal after opening ' and return new index."""
    while i < n:
        c = text[i]
        if c == "\\" and i + 1 < n:
            out.append("\n" if text[i + 1] == "\n" else "  ")
            i += 2
            continue
        if c == "'":
            out.append(" ")
            return i + 1
        if c == "\n":
            out.append("\n")
            return i + 1
        out.append(" ")
        i += 1
    return i


def _consume_jvm_template_expr(text, i, n, out):
    """Consume a Kotlin ${...} string template expression after '${' and return index after '}'."""
    brace_depth = 1
    while i < n and brace_depth > 0:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and nxt == "*":
            c_depth = 1
            out.append("  ")
            i += 2
            while i < n and c_depth > 0:
                if text[i] == "/" and i + 1 < n and text[i + 1] == "*":
                    c_depth += 1
                    out.append("  ")
                    i += 2
                elif text[i] == "*" and i + 1 < n and text[i + 1] == "/":
                    c_depth -= 1
                    out.append("  ")
                    i += 2
                else:
                    out.append("\n" if text[i] == "\n" else " ")
                    i += 1
            continue
        if text.startswith('"""', i):
            out.append("   ")
            i = _consume_jvm_raw_string(text, i + 3, n, out)
            continue
        if ch == '"':
            out.append(" ")
            i = _consume_jvm_quoted_string(text, i + 1, n, out)
            continue
        if ch == "`":
            out.append(" ")
            i += 1
            while i < n and text[i] not in ("`", "\n"):
                out.append(" ")
                i += 1
            if i < n and text[i] == "`":
                out.append(" ")
                i += 1
            continue
        if ch == "'":
            out.append(" ")
            i = _consume_jvm_char_literal(text, i + 1, n, out)
            continue
        if ch == "{":
            brace_depth += 1
            out.append(" ")
            i += 1
            continue
        if ch == "}":
            brace_depth -= 1
            out.append(" ")
            i += 1
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _consume_jvm_raw_string(text, i, n, out):
    """Consume Kotlin/Java triple-quoted raw string after opening '\"\"\"' (handles trailing >=3 quotes and ${...})."""
    while i < n:
        ch = text[i]
        if ch == '"':
            q = 0
            while i + q < n and text[i + q] == '"':
                q += 1
            out.append(" " * q)
            i += q
            if q >= 3:
                return i
            continue
        if text.startswith("${", i):
            out.append("  ")
            i = _consume_jvm_template_expr(text, i + 2, n, out)
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _consume_jvm_quoted_string(text, i, n, out):
    """Consume a double-quoted string after opening '\"' (handles escapes and Kotlin ${...} templates)."""
    while i < n:
        ch = text[i]
        if ch == "\\" and i + 1 < n:
            out.append("\n" if text[i + 1] == "\n" else "  ")
            i += 2
            continue
        if ch == '"':
            out.append(" ")
            return i + 1
        if text.startswith("${", i):
            out.append("  ")
            i = _consume_jvm_template_expr(text, i + 2, n, out)
            continue
        out.append("\n" if ch == "\n" else " ")
        i += 1
    return i


def _strip_jvm_comments_and_strings(text):
    """Strip //, nested /* ... */, raw/quoted strings (${...}-aware), and char literals while preserving newlines."""
    out = []
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and nxt == "*":
            depth = 1
            out.append("  ")
            i += 2
            while i < n and depth > 0:
                if text[i] == "/" and i + 1 < n and text[i + 1] == "*":
                    depth += 1
                    out.append("  ")
                    i += 2
                elif text[i] == "*" and i + 1 < n and text[i + 1] == "/":
                    depth -= 1
                    out.append("  ")
                    i += 2
                else:
                    out.append("\n" if text[i] == "\n" else " ")
                    i += 1
            continue
        if text.startswith('"""', i):
            out.append("   ")
            i = _consume_jvm_raw_string(text, i + 3, n, out)
            continue
        if ch == '"':
            out.append(" ")
            i = _consume_jvm_quoted_string(text, i + 1, n, out)
            continue
        if ch == "`":
            out.append("`")
            i += 1
            while i < n and text[i] not in ("`", "\n"):
                out.append(text[i])
                i += 1
            if i < n and text[i] == "`":
                out.append("`")
                i += 1
            continue
        if ch == "'":
            out.append(" ")
            i = _consume_jvm_char_literal(text, i + 1, n, out)
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def extract_runnable_test_classes_from_jvm_source(source_text, rel_path=None):
    """
    Parse a Kotlin/Java test source file and return (runnable_suite_fqcns, gradle_filter_fqcns).
    - runnable_suite_fqcns: concrete non-private class FQCNs (using '$' for nested inner classes)
      that contain @Test/@ParameterizedTest/@RepeatedTest/@TestFactory, @RunWith/@Suite, or
      inherit from a test base class.
    - gradle_filter_fqcns: unique outer/top-level FQCNs suitable for Gradle `--tests` execution.
    Excludes abstract/sealed/private classes, interfaces, objects, enums, and helper classes without tests.
    """
    cleaned = _strip_jvm_comments_and_strings(source_text or "")
    m_pkg = _JVM_PACKAGE_DECL_RE.search(cleaned)
    if m_pkg:
        pkg = m_pkg.group(1)
    elif rel_path:
        norm_rel = gov._normalize_repo_rel_path(rel_path)
        m_dir = re.match(r"^app/src/(?:test|testPlay|testOpensource)/(?:java|kotlin)/(.+)/[^/]+\.(?:kt|java)$", norm_rel)
        pkg = m_dir.group(1).replace("/", ".") if m_dir else ""
    else:
        pkg = ""

    tokens = _JVM_TOKEN_RE.findall(cleaned)
    n_tok = len(tokens)
    brace_depth = 0
    paren_depth = 0
    scope_stack = []
    pending_mods = []
    pending_has_runwith = False
    pending_class = None
    in_inheritance_clause = False
    all_classes = []
    prev_sig_tok = ""

    i = 0
    while i < n_tok:
        tok = tokens[i]
        if tok == "\n":
            i += 1
            continue
        if tok == "(":
            paren_depth += 1
        elif tok == ")":
            paren_depth = max(0, paren_depth - 1)
        elif tok == "{":
            brace_depth += 1
            if paren_depth == 0 and pending_class is not None:
                pending_class["body_depth"] = brace_depth
                scope_stack.append(pending_class)
                all_classes.append(pending_class)
                pending_class = None
            else:
                scope_stack.append({"kind": "other", "body_depth": brace_depth})
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
        elif tok == "}":
            if scope_stack and scope_stack[-1]["body_depth"] == brace_depth:
                scope_stack.pop()
            brace_depth = max(0, brace_depth - 1)
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                pending_class = None
                in_inheritance_clause = False
        elif tok == ";":
            if paren_depth == 0:
                pending_mods.clear()
                pending_has_runwith = False
                pending_class = None
                in_inheritance_clause = False
        elif paren_depth == 0:
            if tok in ("package", "import") and brace_depth == 0 and prev_sig_tok != ".":
                pending_class = None
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
                while i + 1 < n_tok and tokens[i + 1] not in ("\n", ";"):
                    i += 1
                prev_sig_tok = ""
                i += 1
                continue
            if pending_class is not None:
                if (
                    tok == "class"
                    or tok in _JVM_DECL_RESET_KEYWORDS
                    or tok in _JVM_CLASS_MODIFIERS
                    or tok.startswith("@")
                ) and prev_sig_tok != ".":
                    # Bodyless class declaration (`class SubTest : BaseTest()`) finished before next decl
                    all_classes.append(pending_class)
                    pending_class = None
                    in_inheritance_clause = False
                    continue
                if tok in (":", "extends"):
                    in_inheritance_clause = True
                elif in_inheritance_clause and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tok):
                    if tok not in ("implements", "where"):
                        pending_class["supertypes"].append(tok)
            elif tok.startswith("@"):
                if (
                    _JVM_TEST_ANNOTATION_RE.match(tok)
                    and scope_stack
                    and scope_stack[-1]["kind"] == "class"
                    and scope_stack[-1]["body_depth"] == brace_depth
                ):
                    scope_stack[-1]["has_direct_test"] = True
                elif _JVM_RUNWITH_ANNOTATION_RE.match(tok):
                    pending_has_runwith = True
            elif tok == "class" and prev_sig_tok != ".":
                in_class_context = (not scope_stack) or (
                    scope_stack[-1]["kind"] == "class" and scope_stack[-1]["body_depth"] == brace_depth
                )
                if in_class_context and i + 1 < n_tok and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tokens[i + 1]):
                    cls_name = tokens[i + 1]
                    mods = set(pending_mods)
                    enclosing = scope_stack[-1] if scope_stack else None
                    outer_private = any(
                        s.get("is_private") for s in scope_stack if s.get("kind") == "class"
                    )
                    is_private = "private" in mods
                    is_non_runnable = (
                        bool(mods & {"abstract", "sealed", "enum", "annotation"})
                        or is_private
                        or outer_private
                    )
                    fqcn = (
                        f"{enclosing['fqcn']}${cls_name}"
                        if enclosing is not None
                        else (f"{pkg}.{cls_name}" if pkg else cls_name)
                    )
                    pending_class = {
                        "kind": "class",
                        "name": cls_name,
                        "fqcn": fqcn,
                        "body_depth": None,
                        "is_runnable_kind": not is_non_runnable,
                        "is_private": is_private,
                        "has_direct_test": False,
                        "has_runwith": pending_has_runwith,
                        "supertypes": [],
                    }
                    pending_mods.clear()
                    pending_has_runwith = False
                    in_inheritance_clause = False
                    prev_sig_tok = cls_name
                    i += 2
                    continue
                pending_mods.clear()
                pending_has_runwith = False
            elif tok in _JVM_CLASS_MODIFIERS and prev_sig_tok != ".":
                pending_mods.append(tok)
            elif tok in _JVM_DECL_RESET_KEYWORDS and prev_sig_tok != ".":
                pending_class = None
                pending_mods.clear()
                pending_has_runwith = False
                in_inheritance_clause = False
            else:
                pending_mods.clear()
                pending_has_runwith = False
        prev_sig_tok = tok
        i += 1

    if pending_class is not None:
        all_classes.append(pending_class)

    test_base_names = {
        cls["name"]
        for cls in all_classes
        if cls["has_direct_test"] or cls["has_runwith"]
    }
    runnable_suites = []
    seen_suites = set()
    gradle_filters = []
    seen_filters = set()
    for cls in all_classes:
        extends_test = any(
            st in test_base_names or st.endswith(("Test", "Tests", "TestCase"))
            for st in cls.get("supertypes") or ()
        )
        if cls["is_runnable_kind"] and (cls["has_direct_test"] or cls["has_runwith"] or extends_test):
            fqcn = cls["fqcn"]
            if fqcn not in seen_suites:
                seen_suites.add(fqcn)
                runnable_suites.append(fqcn)
            outer_fqcn = fqcn.split("$", 1)[0]
            if outer_fqcn not in seen_filters:
                seen_filters.add(outer_fqcn)
                gradle_filters.append(outer_fqcn)
    return runnable_suites, gradle_filters


def extract_runnable_test_classes_from_jvm_file(file_path, rel_path=None):
    """Read a Kotlin/Java file and return (runnable_suite_fqcns, gradle_filter_fqcns)."""
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as fh:
            text = fh.read()
    except OSError:
        return [], []
    return extract_runnable_test_classes_from_jvm_source(text, rel_path=rel_path)


def _normalize_repo_rel_with_root(path_str, repo_root=None):
    norm = gov._normalize_repo_rel_path(path_str)
    if not norm:
        return ""
    if repo_root:
        for base in {os.path.abspath(repo_root), os.path.realpath(repo_root)}:
            prefix = base.replace("\\", "/").rstrip("/") + "/"
            if norm.startswith(prefix):
                norm = norm[len(prefix):].lstrip("./")
                break
    return norm


def is_unit_test_source_candidate(rel_path):
    """Return True iff rel_path is a *Test*.kt/.java file under app/src/{test,testPlay,testOpensource}/ (excluding androidTest/)."""
    norm = gov._normalize_repo_rel_path(rel_path)
    if not norm.startswith(("app/src/test/", "app/src/testPlay/", "app/src/testOpensource/")) or norm.startswith("app/src/androidTest/"):
        return False
    base = os.path.basename(norm)
    return ("Test" in base) and base.endswith((".kt", ".java"))


def discover_required_diff_test_classes(changed_files, repo_root=None, deferred_suites=None):
    """
    Return sorted runnable test suite FQCNs from diff-added/modified app/src/test/**/*Test*.kt(.java)
    files present on disk, excluding androidTest/, abstract/non-@Test helpers, and deferred suites.
    """
    root = repo_root or os.getcwd()
    deferred_set = {str(s).strip() for s in (deferred_suites or ()) if str(s).strip()}
    required = []
    seen = set()
    for raw_path in (changed_files or ()):
        rel = _normalize_repo_rel_with_root(raw_path, repo_root=root)
        if not is_unit_test_source_candidate(rel):
            continue
        full = os.path.join(root, rel)
        if not os.path.isfile(full):
            continue
        runnable_suites, _ = extract_runnable_test_classes_from_jvm_file(full, rel_path=rel)
        for fqcn in runnable_suites:
            outer = fqcn.split("$", 1)[0]
            if fqcn in deferred_set or outer in deferred_set:
                continue
            if fqcn not in seen:
                seen.add(fqcn)
                required.append(fqcn)
    return sorted(required)


def verify_junit_summary_covers_diff_tests(junit_summary_data, required_classes):
    """
    Verify every required diff-added/modified runnable test class appears in junit_summary.json
    with >= 1 executed test (tests - skipped >= 1).
    Returns (ok: bool, errors: list[str]).
    """
    req = list(required_classes or ())
    if not req:
        return True, []
    if not isinstance(junit_summary_data, dict) or not isinstance(junit_summary_data.get("suites"), list):
        return False, [
            "junit_summary.json missing valid suites list for diff-modified test class(es): "
            + ", ".join(req)
        ]
    executed_by_suite = {}
    for s in junit_summary_data.get("suites") or []:
        if not isinstance(s, dict):
            continue
        name = str(s.get("name") or "").strip()
        if not name:
            continue
        try:
            tests = int(s.get("tests", 0) or 0)
            skipped = int(s.get("skipped", 0) or 0)
        except (TypeError, ValueError) as _exc:
            _log_swallowed_exception(f"evidence_bundles.suite_counts({name})", _exc)
            continue
        executed = max(0, tests - skipped)
        executed_by_suite[name] = executed_by_suite.get(name, 0) + executed

    missing = []
    zero_exec = []
    for fqcn in req:
        if fqcn not in executed_by_suite:
            missing.append(fqcn)
        elif executed_by_suite[fqcn] < 1:
            zero_exec.append(fqcn)

    errors = []
    if missing:
        errors.append(
            "Missing diff-added/modified runnable test class(es) in junit_summary.json: "
            + ", ".join(missing)
        )
    if zero_exec:
        errors.append(
            "Diff-added/modified runnable test class(es) recorded 0 executed tests in junit_summary.json: "
            + ", ".join(zero_exec)
        )
    return len(errors) == 0, errors


def _parse_iso_utc(ts_value):
    """Parses an ISO-8601 timestamp into a timezone-aware UTC datetime, or returns None."""
    raw = str(ts_value or "").strip()
    if not raw:
        return None
    if raw.endswith("Z"):
        raw = raw[:-1] + "+00:00"
    try:
        dt = datetime.datetime.fromisoformat(raw)
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=datetime.timezone.utc)
    return dt.astimezone(datetime.timezone.utc)


def _is_git_worktree(repo_root):
    """Returns True if repo_root is inside a Git working tree."""
    if not repo_root or not os.path.isdir(repo_root):
        return False
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--is-inside-work-tree"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        return res.returncode == 0 and res.stdout.strip().lower() == "true"
    except Exception:
        return False


def _is_commit_ancestor_of_refs(repo_root, sha, refs=None):
    """
    Returns True if sha is a valid Git commit object and is an ancestor of at least one ref
    in refs (default: ['HEAD']). Used to enforce ATT-10512 post-squash reachability.
    """
    clean_sha = str(sha or "").strip()
    if not clean_sha or clean_sha in ("UNKNOWN", "UNKNOWN_COMMIT"):
        return False
    try:
        obj_res = subprocess.run(
            ["git", "cat-file", "-t", clean_sha],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if obj_res.returncode != 0 or obj_res.stdout.strip() != "commit":
            return False
        target_refs = list(refs) if refs else ["HEAD"]
        for ref in target_refs:
            anc_res = subprocess.run(
                ["git", "merge-base", "--is-ancestor", clean_sha, str(ref).strip()],
                cwd=repo_root,
                capture_output=True,
                text=True,
                check=False,
                timeout=30,
            )
            if anc_res.returncode == 0:
                return True
    except Exception:
        return False
    return False


def _verify_weekly_manifest_integrity(manifest_path):
    """Validates a companion weekly_*.manifest.json SHA-256 file map (stdlib-only)."""
    import hashlib
    if not os.path.isfile(manifest_path):
        return False, [f"ERROR: Weekly manifest missing: {manifest_path}"], None
    try:
        with open(manifest_path, "r", encoding="utf-8") as mf:
            manifest = json.load(mf)
    except Exception as exc:
        return False, [f"ERROR: Failed to parse weekly manifest {manifest_path}: {exc}"], None
    if not isinstance(manifest, dict):
        return False, [f"ERROR: Weekly manifest {manifest_path} must be a JSON object."], None
    files_map = manifest.get("files")
    if not isinstance(files_map, dict) or not files_map:
        return False, [f"ERROR: Weekly manifest {manifest_path} missing non-empty files hash map."], manifest
    manifest_dir = os.path.dirname(os.path.abspath(manifest_path))
    errors = []
    for rel_name, expected_sha in sorted(files_map.items()):
        target_file = os.path.join(manifest_dir, rel_name)
        if not os.path.isfile(target_file):
            errors.append(f"ERROR: Weekly manifest artifact missing: {rel_name}")
            continue
        h = hashlib.sha256()
        with open(target_file, "rb") as fh:
            for chunk in iter(lambda: fh.read(65536), b""):
                h.update(chunk)
        if h.hexdigest() != expected_sha:
            errors.append(
                f"ERROR: Weekly manifest SHA-256 mismatch for {rel_name}: expected {expected_sha}, got {h.hexdigest()}"
            )
    if errors:
        return False, errors, manifest
    return True, [], manifest


def _validate_generated_by_provenance(prov, label, errors):
    """Validate ATT-9896 generated_by tool provenance metadata."""
    if not isinstance(prov, dict):
        errors.append(f"{label} missing generated_by provenance dict")
        return
    if prov.get("tool") != "tools/auto_gate.py":
        errors.append(f"{label} generated_by.tool must be 'tools/auto_gate.py' (got {prov.get('tool')!r})")
    ver = prov.get("version")
    if not isinstance(ver, str) or not ver.strip():
        errors.append(f"{label} generated_by.version missing or empty")
    sha = prov.get("script_sha256")
    if not isinstance(sha, str) or not _SHA256_HEX_RE.match(sha):
        errors.append(f"{label} generated_by.script_sha256 must be a valid 64-char SHA-256 hex digest")


def _count_junit_xml_cases(xml_path):
    """Count total <testcase> elements inside a JUnit XML file."""
    import xml.etree.ElementTree as ET
    root = ET.parse(xml_path).getroot()
    suites = [root] if root.tag == "testsuite" else list(root.findall("testsuite"))
    return sum(len(s.findall("testcase")) for s in suites)


VALID_JUNIT_OVERALL_STATUSES = frozenset({"PASS", "FAIL", "SKIPPED"})


def _validate_junit_summary_payload(
    js,
    label,
    ticket_key,
    summary,
    errors,
    require_provenance=True,
    require_overall_status=False,
):
    """Validate compact junit_summary.json or archived legacy_junit_summary.json payload."""
    if not isinstance(js, dict):
        errors.append(f"{label} must be a JSON object")
        return None
    if js.get("ticket_key") != ticket_key:
        errors.append(f"{label} ticket_key mismatch: expected {ticket_key}, got {js.get('ticket_key')}")
    if summary and js.get("commit_sha") != summary.get("commit_sha"):
        errors.append(f"{label} commit_sha does not match evidence_summary.json")
    if require_provenance:
        _validate_generated_by_provenance(js.get("generated_by"), label, errors)
    if require_overall_status or "overall_status" in js:
        ost = js.get("overall_status")
        if not isinstance(ost, str) or ost not in VALID_JUNIT_OVERALL_STATUSES:
            errors.append(
                f"{label} overall_status must be one of {sorted(VALID_JUNIT_OVERALL_STATUSES)} (got {ost!r})"
            )

    totals = js.get("totals")
    suites = js.get("suites")
    if not isinstance(totals, dict) or not isinstance(suites, list):
        errors.append(f"{label} missing valid totals/suites")
        return None

    sum_tests = sum_fail = sum_err = sum_skip = 0
    for idx, s in enumerate(suites):
        if not isinstance(s, dict):
            errors.append(f"{label} suite[{idx}] must be an object")
            continue
        if not s.get("name") or not s.get("source_xml"):
            errors.append(f"{label} suite[{idx}] missing name/source_xml")
        s_sha = s.get("source_xml_sha256")
        if not isinstance(s_sha, str) or not _SHA256_HEX_RE.match(s_sha):
            errors.append(f"{label} suite[{idx}] missing valid source_xml_sha256")
        try:
            sum_tests += int(s.get("tests", 0))
            sum_fail += int(s.get("failures", 0))
            sum_err += int(s.get("errors", 0))
            sum_skip += int(s.get("skipped", 0))
        except (TypeError, ValueError):
            errors.append(f"{label} suite[{idx}] has non-integer counts")

    if totals.get("suites") != len(suites):
        errors.append(f"{label} totals.suites ({totals.get('suites')}) != len(suites) ({len(suites)})")
    for k_name, recomputed in (
        ("tests", sum_tests),
        ("failures", sum_fail),
        ("errors", sum_err),
        ("skipped", sum_skip),
    ):
        if totals.get(k_name) != recomputed:
            errors.append(f"{label} totals.{k_name} ({totals.get(k_name)}) != suite sum ({recomputed})")

    return sum_tests, len(suites)


def _resolve_ticket_diff_changed_files(
    repo_root,
    ticket_key,
    base_ref=None,
    commit_sha=None,
    integrated_commit=None,
):
    """
    Resolve changed file paths scoped to `ticket_key` without cross-ticket bleed on multi-ticket
    sprint/develop branches. Returns list[str] (possibly empty).
    """
    def _git_lines(args):
        res = subprocess.run(
            ["git", "-C", repo_root] + list(args),
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if res.returncode != 0:
            return None
        return [ln.strip() for ln in res.stdout.splitlines() if ln.strip()]

    def _ref_exists(ref_name):
        if not ref_name:
            return False
        res = subprocess.run(
            ["git", "-C", repo_root, "rev-parse", "--verify", str(ref_name).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        return res.returncode == 0

    def _diff_tree_for_commits(shas):
        collected = set()
        for sha in shas:
            lines = _git_lines(["-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha])
            if lines:
                collected.update(gov._normalize_repo_rel_path(p) for p in lines)
        return sorted(collected)

    cur_branch_lines = _git_lines(["rev-parse", "--abbrev-ref", "HEAD"])
    cur_branch = cur_branch_lines[0] if cur_branch_lines else ""

    eff_base = base_ref if _ref_exists(base_ref) else ("develop" if _ref_exists("develop") else None)

    def _working_tree_changed():
        wt = set()
        for cmd in (
            ["diff", "--name-only"],
            ["diff", "--cached", "--name-only"],
            ["ls-files", "--others", "--exclude-standard"],
        ):
            for p in (_git_lines(cmd) or []):
                wt.add(gov._normalize_repo_rel_path(p))
        return wt

    def _msg_attributed_to_ticket(msg_text):
        first_ln = (msg_text.strip().splitlines()[0] if msg_text and msg_text.strip() else "").strip()
        first_keys = gov._extract_commit_ticket_keys(first_ln)
        if first_keys:
            return ticket_key in first_keys
        return ticket_key in gov._extract_commit_ticket_keys(msg_text or "")

    def _commit_belongs_to_ticket(sha):
        if not sha or not _ref_exists(sha):
            return False
        res = subprocess.run(
            ["git", "-C", repo_root, "log", "-n", "1", "--format=%B", str(sha).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        if res.returncode != 0:
            return False
        return _msg_attributed_to_ticket(res.stdout)

    # Find commits in range (eff_base..HEAD or recent HEAD) specifically attributed to ticket_key
    z_args = ["log", "--no-merges", "-z", "--format=%H%x1f%B"]
    if eff_base:
        z_args.append(f"{eff_base}..HEAD")
    else:
        z_args.extend(["-n", "50", "HEAD"])
    z_res = subprocess.run(
        ["git", "-C", repo_root] + z_args,
        capture_output=True,
        text=True,
        check=False,
        timeout=30,
    )
    matched_shas = []
    other_ticket_commits_present = False
    if z_res.returncode == 0 and z_res.stdout:
        for rec in z_res.stdout.split("\x00"):
            if "\x1f" not in rec:
                continue
            sha, msg = rec.split("\x1f", 1)
            sha = sha.strip()
            if not sha:
                continue
            first_ln = (msg.strip().splitlines()[0] if msg.strip() else "").strip()
            msg_keys = gov._extract_commit_ticket_keys(first_ln) or gov._extract_commit_ticket_keys(msg)
            if _msg_attributed_to_ticket(msg):
                matched_shas.append(sha)
            elif msg_keys:
                other_ticket_commits_present = True

    # 1. Active ticket feature branch: if sprint/other-ticket commits sit ahead of eff_base (e.g.
    # default base_ref='develop' after rebasing onto sprint/*), isolate strictly to ticket_key's
    # commits + working tree; otherwise diff eff_base...HEAD + working tree.
    if cur_branch == f"feature/{ticket_key}":
        changed = _working_tree_changed()
        if other_ticket_commits_present:
            if matched_shas:
                changed.update(_diff_tree_for_commits(matched_shas))
            return sorted(changed)
        if eff_base:
            for p in (_git_lines(["diff", "--name-only", f"{eff_base}...HEAD"]) or []):
                changed.add(gov._normalize_repo_rel_path(p))
        return sorted(changed)

    # 2. Commits specifically attributed to ticket_key in eff_base..HEAD
    if matched_shas:
        return _diff_tree_for_commits(matched_shas)

    # 3. Bounded HEAD history lookup attributed strictly to ticket_key (handles post-squash
    # commits where integrated_commit in manifest.json points to the ancestral parent commit).
    grep_res = subprocess.run(
        [
            "git", "-C", repo_root, "log", "--no-merges", "--fixed-strings",
            f"--grep={ticket_key}", "-n", "20", "-z", "--format=%H%x1f%B", "HEAD",
        ],
        capture_output=True,
        text=True,
        check=False,
        timeout=30,
    )
    if grep_res.returncode == 0 and grep_res.stdout:
        grep_shas = []
        for rec in grep_res.stdout.split("\x00"):
            if "\x1f" not in rec:
                continue
            sha, msg = rec.split("\x1f", 1)
            sha = sha.strip()
            if sha and _msg_attributed_to_ticket(msg):
                grep_shas.append(sha)
        if grep_shas:
            return _diff_tree_for_commits(grep_shas)

    # 4. Only inspect integrated_commit when it ITSELF is attributed to ticket_key (never when
    # it is the --merge-ticket ancestral parent commit of another ticket).
    if integrated_commit and _commit_belongs_to_ticket(integrated_commit):
        dt_files = _diff_tree_for_commits([integrated_commit])
        if dt_files:
            return dt_files

    # 5. Fallback to commit_sha diff-tree when it resolves directly and is not attributed to
    # a different ticket (handles pre-squash feature commits without ticket-prefixed messages).
    if commit_sha and _ref_exists(commit_sha):
        res_cs = subprocess.run(
            ["git", "-C", repo_root, "log", "-n", "1", "--format=%B", str(commit_sha).strip()],
            capture_output=True,
            text=True,
            check=False,
            timeout=30,
        )
        cs_msg = res_cs.stdout if res_cs.returncode == 0 else ""
        cs_first = (cs_msg.strip().splitlines()[0] if cs_msg.strip() else "").strip()
        cs_keys = gov._extract_commit_ticket_keys(cs_first) or gov._extract_commit_ticket_keys(cs_msg)
        if not cs_keys or ticket_key in cs_keys:
            return _diff_tree_for_commits([commit_sha])

    # 6. Pre-squash non-integration branch fallback (strictly exclude detached HEAD and feature/<OTHER>)
    is_unrelated_branch = (
        cur_branch in ("", "HEAD", "develop")
        or cur_branch.startswith(("sprint/", "feature/"))
        or other_ticket_commits_present
    )
    if eff_base and not is_unrelated_branch:
        changed = _working_tree_changed()
        for p in (_git_lines(["diff", "--name-only", f"{eff_base}...HEAD"]) or []):
            changed.add(gov._normalize_repo_rel_path(p))
        return sorted(changed)
    return []


def verify_ticket_evidence_bundle(
    ticket_key,
    repo_root=None,
    require_provenance=False,
    require_ancestry=None,
    ancestry_refs=None,
    base_ref=None,
    changed_files=None,
    require_diff_tests=None,
):
    """
    ATT-9544 / ATT-9896 / ATT-10512 / ATT-10504: Verify a per-ticket machine-generated evidence bundle at
    docs/engineering/test_evidence/tickets/<KEY>/:
      - manifest.json SHA-256 hashes, commit_sha, run_started_utc
      - evidence_summary.json + mandatory screenshots for UI tickets
      - Compact junit_summary.json (no raw junit/*.xml copies) OR legacy junit/*.xml bundles
      - JUnit total cross-check against evidence_summary.json android_test_summary.ran
      - Diff-added/modified runnable app/src/test/**/*Test*.kt completeness in junit_summary.json
      - Tool provenance (generated_by) when present or when require_provenance=True
      - Commit / integrated_commit ancestry on sprint/develop/HEAD refs (post-cutoff or require_ancestry=True)
    """
    import hashlib
    root = repo_root or os.getcwd()
    bundle_dir = os.path.join(root, "docs", "engineering", "test_evidence", "tickets", ticket_key)
    manifest_path = os.path.join(bundle_dir, "manifest.json")
    if not os.path.isfile(manifest_path):
        return False, [f"ERROR: Per-ticket evidence manifest missing: docs/engineering/test_evidence/tickets/{ticket_key}/manifest.json"]
    try:
        with open(manifest_path, "r", encoding="utf-8") as f:
            manifest = json.load(f)
    except Exception as exc:
        return False, [f"ERROR: Failed to parse {manifest_path}: {exc}"]

    errors = []
    if not isinstance(manifest, dict):
        return False, [f"ERROR: Ticket evidence bundle verification failed for {ticket_key}: manifest.json must be a JSON object"]

    if not manifest.get("commit_sha") or manifest.get("commit_sha") == "UNKNOWN":
        errors.append("manifest.json missing valid commit_sha")
    if not manifest.get("run_started_utc"):
        errors.append("manifest.json missing run_started_utc")
    files = manifest.get("files") or {}
    if not isinstance(files, dict) or "evidence_summary.json" not in files:
        errors.append("manifest.json missing evidence_summary.json entry")

    bundle_real = os.path.realpath(bundle_dir)
    if isinstance(files, dict):
        for rel, expected_hash in files.items():
            full = os.path.join(bundle_dir, rel)
            full_real = os.path.realpath(full)
            if not full_real.startswith(bundle_real + os.sep):
                errors.append(f"Listed evidence artifact escapes bundle directory: {rel}")
                continue
            if not os.path.isfile(full):
                errors.append(f"Listed evidence artifact missing: {rel}")
                continue
            h = hashlib.sha256()
            with open(full, "rb") as fh:
                for chunk in iter(lambda: fh.read(65536), b""):
                    h.update(chunk)
            expected_sha = expected_hash.get("sha256") if isinstance(expected_hash, dict) else expected_hash
            if h.hexdigest() != expected_sha:
                errors.append(f"SHA-256 mismatch on evidence artifact: {rel}")

    summary = None
    summary_path = os.path.join(bundle_dir, "evidence_summary.json")
    if os.path.isfile(summary_path):
        try:
            with open(summary_path, "r", encoding="utf-8") as sf:
                summary = json.load(sf)
            if not isinstance(summary, dict):
                errors.append("evidence_summary.json must be a JSON object")
                summary = None
            else:
                if summary.get("ticket_key") and summary.get("ticket_key") != ticket_key:
                    errors.append(
                        f"evidence_summary.json ticket_key mismatch: expected {ticket_key}, got {summary.get('ticket_key')}"
                    )
                if summary.get("ui_touching") and not summary.get("screenshots"):
                    errors.append("UI ticket evidence bundle contains zero screenshots")
                if str(summary.get("verdict") or "").strip().upper() == "PASS" and summary.get("run_tests") is False:
                    if not summary.get("reuse_junit_xmls") and summary.get("prod_or_test_changed"):
                        errors.append("evidence_summary.json recorded verdict=PASS with --skip-tests on prod/test changes")
                    elif summary.get("reuse_junit_xmls"):
                        if summary.get("python_prod_or_test_changed"):
                            errors.append(
                                "evidence_summary.json recorded verdict=PASS with --skip-tests --reuse-junit-xmls despite Python changes"
                            )
                        reused_cnt = int((summary.get("android_test_summary") or {}).get("reused_xml_count") or 0)
                        if summary.get("android_prod_or_test_changed") and reused_cnt == 0:
                            errors.append(
                                "evidence_summary.json recorded verdict=PASS with --skip-tests --reuse-junit-xmls and 0 reused XMLs"
                            )
        except Exception as exc:
            errors.append(f"Invalid evidence_summary.json: {exc}")

    # ATT-10512 (C50-02): Enforce commit_sha or integrated_commit ancestry on HEAD / sprint / develop refs
    man_commit = str(manifest.get("commit_sha") or manifest.get("commit") or "").strip()
    sum_commit = str((summary or {}).get("commit_sha") or (summary or {}).get("commit") or "").strip() if summary else ""
    if man_commit and sum_commit and man_commit != sum_commit:
        errors.append(f"manifest.json commit_sha ({man_commit}) does not match evidence_summary.json ({sum_commit})")
    man_integrated = str(manifest.get("integrated_commit") or "").strip()
    sum_integrated = str((summary or {}).get("integrated_commit") or "").strip() if summary else ""
    if summary is not None and bool(man_integrated) != bool(sum_integrated):
        errors.append(
            f"integrated_commit asymmetry between manifest.json ({man_integrated or 'None'}) "
            f"and evidence_summary.json ({sum_integrated or 'None'})"
        )
    elif man_integrated and sum_integrated and man_integrated != sum_integrated:
        errors.append(
            f"manifest.json integrated_commit ({man_integrated}) does not match evidence_summary.json ({sum_integrated})"
        )
    effective_commit = man_commit or sum_commit
    effective_integrated = sum_integrated if summary is not None else man_integrated
    if summary is not None and man_integrated != sum_integrated:
        effective_integrated = ""
    parsed_run_ts = _parse_iso_utc(manifest.get("run_started_utc") or (summary or {}).get("run_started_utc"))
    in_git = _is_git_worktree(root)
    if require_ancestry is False:
        enforce_ancestry = False
    elif require_ancestry is True:
        enforce_ancestry = True
    else:
        is_post_cutoff_ticket = (
            ticket_key not in LEGACY_INFLIGHT_ANCESTRY_TICKETS
            and parsed_run_ts is not None
            and parsed_run_ts >= INTEGRATION_ANCESTRY_CUTOFF_UTC
        )
        enforce_ancestry = bool(
            in_git
            and (
                bool(effective_integrated)
                or is_post_cutoff_ticket
            )
        )
    if enforce_ancestry:
        if not in_git:
            errors.append(
                "Cannot verify commit/integrated_commit ancestry outside a Git repository (ATT-10512)"
            )
        else:
            candidates = [c for c in (effective_commit, effective_integrated) if c]
            if not any(_is_commit_ancestor_of_refs(root, c, refs=ancestry_refs) for c in candidates):
                errors.append(
                    f"Neither commit ({effective_commit or 'None'}) nor integrated_commit "
                    f"({effective_integrated or 'None'}) is an ancestor of HEAD (ATT-10512)"
                )

    junit_summary_path = os.path.join(bundle_dir, "junit_summary.json")
    is_compact = (
        os.path.isfile(junit_summary_path)
        or (isinstance(files, dict) and "junit_summary.json" in files)
        or (isinstance(summary, dict) and "junit_summary_file" in summary)
    )
    enforce_strict_provenance = bool(require_provenance and ticket_key not in LEGACY_INFLIGHT_BUNDLE_TICKETS)

    compact_js_data = None
    if is_compact:
        junit_dir = os.path.join(bundle_dir, "junit")
        has_raw_xmls_on_disk = os.path.isdir(junit_dir) and any(
            fn.lower().endswith(".xml") for fn in os.listdir(junit_dir)
        )
        has_raw_xmls_in_manifest = isinstance(files, dict) and any(
            rel.startswith("junit/") and rel.lower().endswith(".xml") for rel in files
        )
        if has_raw_xmls_on_disk or has_raw_xmls_in_manifest:
            errors.append("Compact evidence bundle must not contain raw junit/*.xml blobs (ATT-9896)")
        if not isinstance(files, dict) or "junit_summary.json" not in files:
            errors.append("manifest.json missing junit_summary.json entry")
        if not os.path.isfile(junit_summary_path):
            errors.append("junit_summary.json missing")
        else:
            try:
                with open(junit_summary_path, "r", encoding="utf-8") as jf:
                    js = json.load(jf)
                compact_js_data = js
                counts = _validate_junit_summary_payload(
                    js,
                    "junit_summary.json",
                    ticket_key,
                    summary,
                    errors,
                    require_provenance=True,
                )
                if counts is not None and summary is not None:
                    sum_tests, suite_len = counts
                    and_ran = (summary.get("android_test_summary") or {}).get("ran")
                    conn_ran = (summary.get("connected_android_test_summary") or {}).get("ran") or 0
                    if and_ran is not None and (int(and_ran) + int(conn_ran)) != sum_tests:
                        errors.append(
                            f"JUnit total mismatch: evidence_summary android_test_summary.ran ({and_ran}) + connected ({conn_ran}) != junit_summary totals.tests ({sum_tests})"
                        )
                    sum_junit_totals = summary.get("junit_totals")
                    if isinstance(sum_junit_totals, dict):
                        if sum_junit_totals.get("tests") != sum_tests or sum_junit_totals.get("suites") != suite_len:
                            errors.append("evidence_summary.json junit_totals does not match junit_summary.json")
                    if "generated_by" in summary and js.get("generated_by") != summary.get("generated_by"):
                        errors.append("junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid junit_summary.json: {exc}")
    else:
        if enforce_strict_provenance:
            errors.append("Post-cutoff evidence bundle missing compact junit_summary.json (ATT-9896)")
        legacy_summary_path = os.path.join(bundle_dir, "legacy_junit_summary.json")
        has_legacy_summary = os.path.isfile(legacy_summary_path) or (
            isinstance(files, dict) and "legacy_junit_summary.json" in files
        )
        if has_legacy_summary:
            junit_dir = os.path.join(bundle_dir, "junit")
            has_raw_xmls_on_disk = os.path.isdir(junit_dir) and any(
                fn.lower().endswith(".xml") for fn in os.listdir(junit_dir)
            )
            has_raw_xmls_in_manifest = isinstance(files, dict) and any(
                rel.startswith("junit/") and rel.lower().endswith(".xml") for rel in files
            )
            if has_raw_xmls_on_disk or has_raw_xmls_in_manifest:
                errors.append("Migrated legacy evidence bundle must not contain raw junit/*.xml blobs (ATT-10129)")
            if not isinstance(files, dict) or "legacy_junit_summary.json" not in files:
                errors.append("manifest.json missing legacy_junit_summary.json entry")
            if not os.path.isfile(legacy_summary_path):
                errors.append("legacy_junit_summary.json missing")
            else:
                try:
                    with open(legacy_summary_path, "r", encoding="utf-8") as lf:
                        ljs = json.load(lf)
                    counts = _validate_junit_summary_payload(
                        ljs,
                        "legacy_junit_summary.json",
                        ticket_key,
                        summary,
                        errors,
                        require_provenance=False,
                        require_overall_status=True,
                    )
                    if counts is not None and isinstance(summary, dict):
                        sum_tests, _ = counts
                        and_ran = (summary.get("android_test_summary") or {}).get("ran")
                        if and_ran is not None and int(and_ran) != sum_tests:
                            errors.append(
                                f"Legacy JUnit summary total mismatch: legacy_junit_summary totals.tests ({sum_tests}) != evidence_summary android_test_summary.ran ({and_ran})"
                            )
                except Exception as exc:
                    errors.append(f"Invalid legacy_junit_summary.json: {exc}")
        elif isinstance(summary, dict):
            xml_rels = summary.get("junit_xml_files") or []
            and_ran = (summary.get("android_test_summary") or {}).get("ran")
            if xml_rels and and_ran is not None:
                xml_total = 0
                for rx in xml_rels:
                    xp = os.path.join(bundle_dir, rx)
                    if os.path.isfile(xp):
                        try:
                            xml_total += _count_junit_xml_cases(xp)
                        except Exception as exc:
                            errors.append(f"Failed to parse legacy JUnit XML {rx}: {exc}")
                if xml_total != int(and_ran):
                    errors.append(
                        f"Legacy JUnit XML total mismatch: parsed {xml_total} testcase(s) != evidence_summary android_test_summary.ran ({and_ran})"
                    )
            elif and_ran is not None and int(and_ran) > 0 and not xml_rels:
                errors.append(
                    f"evidence_summary.json claims android_test_summary.ran={and_ran} with zero JUnit XML files"
                )

    conn_summary_path = os.path.join(bundle_dir, "android_test_junit_summary.json")
    has_conn_summary = (
        os.path.isfile(conn_summary_path)
        or (isinstance(files, dict) and "android_test_junit_summary.json" in files)
        or (isinstance(summary, dict) and bool(summary.get("android_test_junit_summary_file")))
        or (isinstance(summary, dict) and bool(summary.get("connected_android_test_summary")))
    )
    if has_conn_summary:
        if not isinstance(files, dict) or "android_test_junit_summary.json" not in files:
            errors.append("manifest.json missing android_test_junit_summary.json entry")
        if not os.path.isfile(conn_summary_path):
            errors.append("android_test_junit_summary.json missing")
        else:
            try:
                with open(conn_summary_path, "r", encoding="utf-8") as af:
                    cs = json.load(af)
                if not isinstance(cs, dict):
                    errors.append("android_test_junit_summary.json must be a JSON object")
                else:
                    if cs.get("ticket_key") != ticket_key:
                        errors.append(
                            f"android_test_junit_summary.json ticket_key mismatch: expected {ticket_key}, got {cs.get('ticket_key')}"
                        )
                    if summary and cs.get("commit_sha") != summary.get("commit_sha"):
                        errors.append("android_test_junit_summary.json commit_sha does not match evidence_summary.json")
                    _validate_generated_by_provenance(cs.get("generated_by"), "android_test_junit_summary.json", errors)
                    c_totals = cs.get("totals")
                    c_suites = cs.get("suites")
                    if not isinstance(c_totals, dict) or not isinstance(c_suites, list):
                        errors.append("android_test_junit_summary.json missing valid totals/suites")
                    else:
                        c_tests = c_fail = c_err = c_skip = 0
                        for idx, s in enumerate(c_suites):
                            if not isinstance(s, dict):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] must be an object")
                                continue
                            if not s.get("name") or not s.get("source_xml"):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] missing name/source_xml")
                            s_sha = s.get("source_xml_sha256")
                            if not isinstance(s_sha, str) or not _SHA256_HEX_RE.match(s_sha):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] missing valid source_xml_sha256")
                            try:
                                c_tests += int(s.get("tests", 0))
                                c_fail += int(s.get("failures", 0))
                                c_err += int(s.get("errors", 0))
                                c_skip += int(s.get("skipped", 0))
                            except (TypeError, ValueError):
                                errors.append(f"android_test_junit_summary.json suite[{idx}] has non-integer counts")
                        if c_totals.get("suites") != len(c_suites):
                            errors.append(
                                f"android_test_junit_summary.json totals.suites ({c_totals.get('suites')}) != len(suites) ({len(c_suites)})"
                            )
                        for k_name, recomputed in (
                            ("tests", c_tests),
                            ("failures", c_fail),
                            ("errors", c_err),
                            ("skipped", c_skip),
                        ):
                            if c_totals.get(k_name) != recomputed:
                                errors.append(
                                    f"android_test_junit_summary.json totals.{k_name} ({c_totals.get(k_name)}) != suite sum ({recomputed})"
                                )
                        if summary is not None:
                            c_ran = (summary.get("connected_android_test_summary") or {}).get("ran")
                            if c_ran is not None and int(c_ran) != c_tests:
                                errors.append(
                                    f"Connected JUnit total mismatch: evidence_summary connected_android_test_summary.ran ({c_ran}) != android_test_junit_summary totals.tests ({c_tests})"
                                )
                            sum_c_totals = summary.get("connected_junit_totals")
                            if isinstance(sum_c_totals, dict) and (
                                sum_c_totals.get("tests") != c_tests or sum_c_totals.get("suites") != len(c_suites)
                            ):
                                errors.append("evidence_summary.json connected_junit_totals does not match android_test_junit_summary.json")
                            if "generated_by" in summary and cs.get("generated_by") != summary.get("generated_by"):
                                errors.append("android_test_junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid android_test_junit_summary.json: {exc}")

    py_summary_path = os.path.join(bundle_dir, "python_junit_summary.json")
    has_python_summary = (
        os.path.isfile(py_summary_path)
        or (isinstance(files, dict) and "python_junit_summary.json" in files)
        or (isinstance(summary, dict) and bool(summary.get("python_junit_summary_file")))
    )
    if has_python_summary:
        if not isinstance(files, dict) or "python_junit_summary.json" not in files:
            errors.append("manifest.json missing python_junit_summary.json entry")
        if not os.path.isfile(py_summary_path):
            errors.append("python_junit_summary.json missing")
        else:
            try:
                with open(py_summary_path, "r", encoding="utf-8") as pf:
                    ps = json.load(pf)
                if not isinstance(ps, dict):
                    errors.append("python_junit_summary.json must be a JSON object")
                else:
                    if ps.get("ticket_key") != ticket_key:
                        errors.append(
                            f"python_junit_summary.json ticket_key mismatch: expected {ticket_key}, got {ps.get('ticket_key')}"
                        )
                    if summary and ps.get("commit_sha") != summary.get("commit_sha"):
                        errors.append("python_junit_summary.json commit_sha does not match evidence_summary.json")
                    _validate_generated_by_provenance(ps.get("generated_by"), "python_junit_summary.json", errors)
                    p_totals = ps.get("totals")
                    p_cases = ps.get("testcases")
                    if not isinstance(p_totals, dict) or not isinstance(p_cases, list):
                        errors.append("python_junit_summary.json missing valid totals/testcases")
                    else:
                        if p_cases:
                            if p_totals.get("tests") != len(p_cases):
                                errors.append(
                                    f"python_junit_summary.json totals.tests ({p_totals.get('tests')}) != len(testcases) ({len(p_cases)})"
                                )
                            c_pass = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "PASS")
                            c_fail = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "FAIL")
                            c_err = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "ERROR")
                            c_skip = sum(1 for c in p_cases if isinstance(c, dict) and c.get("status") == "SKIP")
                            for k_name, cnt in (("passed", c_pass), ("failures", c_fail), ("errors", c_err), ("skipped", c_skip)):
                                if k_name in p_totals and p_totals.get(k_name) != cnt:
                                    errors.append(
                                        f"python_junit_summary.json totals.{k_name} ({p_totals.get(k_name)}) != testcase count ({cnt})"
                                    )
                        if summary is not None:
                            py_ran = (summary.get("python_test_summary") or {}).get("ran")
                            if py_ran is not None and int(py_ran) != int(p_totals.get("tests", 0)):
                                errors.append(
                                    f"Python total mismatch: evidence_summary python_test_summary.ran ({py_ran}) != python_junit_summary totals.tests ({p_totals.get('tests')})"
                                )
                            sum_py_totals = summary.get("python_totals")
                            if isinstance(sum_py_totals, dict) and sum_py_totals.get("tests") != p_totals.get("tests"):
                                errors.append("evidence_summary.json python_totals does not match python_junit_summary.json")
                            if "generated_by" in summary and ps.get("generated_by") != summary.get("generated_by"):
                                errors.append("python_junit_summary.json generated_by does not match evidence_summary.json")
            except Exception as exc:
                errors.append(f"Invalid python_junit_summary.json: {exc}")

    has_prov_fields = (
        is_compact
        or (isinstance(manifest, dict) and "generated_by" in manifest)
        or (isinstance(summary, dict) and "generated_by" in summary)
    )
    if enforce_strict_provenance or has_prov_fields:
        if summary is not None:
            _validate_generated_by_provenance(summary.get("generated_by"), "evidence_summary.json", errors)
        _validate_generated_by_provenance(manifest.get("generated_by"), "manifest.json", errors)
        if (
            summary is not None
            and isinstance(summary.get("generated_by"), dict)
            and isinstance(manifest.get("generated_by"), dict)
            and summary.get("generated_by") != manifest.get("generated_by")
        ):
            errors.append("manifest.json generated_by does not match evidence_summary.json")

    if require_diff_tests is False:
        enforce_diff_tests = False
    elif require_diff_tests is True:
        enforce_diff_tests = True
    else:
        enforce_diff_tests = bool(
            (parsed_run_ts is not None and parsed_run_ts >= DIFF_TEST_COMPLETENESS_CUTOFF_UTC)
            or (parsed_run_ts is None and changed_files is not None)
        )
    if enforce_diff_tests:
        if changed_files is not None:
            effective_changed = list(changed_files)
        elif in_git:
            effective_changed = _resolve_ticket_diff_changed_files(
                root,
                ticket_key,
                base_ref=base_ref,
                commit_sha=effective_commit,
                integrated_commit=effective_integrated,
            )
        else:
            effective_changed = []
        deferred_from_summary = set()
        if isinstance(summary, dict):
            for df in (summary.get("deferred_wall_clock_suites") or ()):
                deferred_from_summary.add(str(df).strip())
            for df in (summary.get("deferred_suites") or ()):
                deferred_from_summary.add(str(df).strip())
        required_diff_classes = discover_required_diff_test_classes(
            effective_changed,
            repo_root=root,
            deferred_suites=deferred_from_summary,
        )
        if required_diff_classes:
            cov_ok, cov_errs = verify_junit_summary_covers_diff_tests(compact_js_data, required_diff_classes)
            if not cov_ok:
                errors.extend(cov_errs)

    if errors:
        return False, [f"ERROR: Ticket evidence bundle verification failed for {ticket_key}: " + "; ".join(errors)]
    return True, [f"PASS: Per-ticket evidence bundle verified for {ticket_key} ({len(files)} SHA-256 hashed files)."]

