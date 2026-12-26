#!/usr/bin/env python3
"""
Static Architecture Guard: lint_lifecycle_safety.py
Enforces REQ-STB-016 / REQ-PRO-187.2 (Lifecycle Exception Hardening).

Scans app/src/main for unguarded Context.startService, Context.startForegroundService,
ContextCompat.startForegroundService, and Context.unregisterReceiver invocations that could
throw IllegalStateException, SecurityException, or IllegalArgumentException.
"""

import os
import re
import sys

_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

from lint_cursor_safety import find_matching_brace, find_matching_paren, has_matching_catch, sanitize_jvm_source

UNSAFE_PATTERNS = [
    (
        "startService",
        re.compile(r"(?<![A-Za-z0-9_])(?!safeStartService\b)(?:[A-Za-z0-9_]*StartService|startService)\s*\("),
        "Unguarded startService invocation without LifecycleUtils / safeStartService wrapper",
    ),
    (
        "startForegroundService",
        re.compile(
            r"(?<![A-Za-z0-9_])(?!safeStartForegroundService\b)(?:[A-Za-z0-9_]*StartForegroundService|startForegroundService)\s*\("
        ),
        "Unguarded startForegroundService invocation without safeStartForegroundService or try/catch guard",
    ),
    (
        "unregisterReceiver",
        re.compile(
            r"(?<![A-Za-z0-9_])(?!safeUnregisterReceiver\b)(?:[A-Za-z0-9_]*UnregisterReceiver|unregisterReceiver)\s*\("
        ),
        "Unguarded unregisterReceiver invocation without LifecycleUtils / safeUnregisterReceiver wrapper",
    ),
]

_LIFECYCLE_EXCEPTIONS = (
    "IllegalStateException",
    "ForegroundServiceStartNotAllowedException",
    "SecurityException",
    "Exception",
    "Throwable",
)


def _is_inside_try_or_run_catching(clean_content, offset):
    """
    Returns True iff `offset` lies inside a `runCatching { ... }` block or a `try { ... }`
    block where ANY chained `catch (...)` clause handles lifecycle/runtime exceptions.
    """
    for m in re.finditer(r"\brunCatching\s*\{", clean_content[:offset]):
        open_idx = m.end() - 1
        close_idx = find_matching_brace(clean_content, open_idx)
        if close_idx != -1 and open_idx < offset < close_idx:
            return True

    for m in re.finditer(r"\btry\s*\{", clean_content[:offset]):
        open_idx = m.end() - 1
        close_idx = find_matching_brace(clean_content, open_idx)
        if close_idx != -1 and open_idx < offset < close_idx:
            if has_matching_catch(clean_content, close_idx, _LIFECYCLE_EXCEPTIONS):
                return True
    return False


def _is_in_guarded_default_lambda(clean_content, offset):
    """
    Checks if `offset` sits inside a Kotlin function default-parameter lambda
    (`paramName: ... = { ... }`) whose own block body invokes `paramName(...)` strictly
    inside try/catch or runCatching with zero un-invoked alias/argument escapes.
    """
    for fun_match in re.finditer(r"\bfun\s+[A-Za-z_][A-Za-z0-9_]*\s*\(", clean_content[:offset]):
        paren_open = fun_match.end() - 1
        paren_close = find_matching_paren(clean_content, paren_open)
        if paren_close == -1 or not (paren_open < offset < paren_close):
            continue
        param_region = clean_content[paren_open:offset]
        candidates = list(
            re.finditer(r"\b([A-Za-z_][A-Za-z0-9_]*)\s*:\s*(?:\([^)]*\)\s*->\s*[^=]+|[^=,:]+)=\s*\{", param_region)
        )
        if not candidates:
            continue
        last_param = candidates[-1]
        lambda_open = paren_open + last_param.end() - 1
        lambda_close = find_matching_brace(clean_content, lambda_open)
        if lambda_close == -1 or not (lambda_open < offset < lambda_close):
            continue
        param_name = last_param.group(1)

        # Require a block body belonging to THIS function (no '=' single-expression jump to next function)
        body_open = clean_content.find("{", paren_close + 1)
        if body_open == -1:
            continue
        between = clean_content[paren_close + 1 : body_open]
        if "=" in between or ";" in between or re.search(r"\bfun\b", between):
            continue
        body_close = find_matching_brace(clean_content, body_open)
        if body_close == -1:
            continue
        body = clean_content[body_open : body_close + 1]

        # Reject alias/argument escapes (`val fn = starter`, `run(starter)`, etc.):
        # every occurrence of `param_name` in `body` must be a direct `param_name(...)` call inside try/catch or runCatching.
        refs = list(re.finditer(rf"\b{re.escape(param_name)}\b", body))
        if not refs:
            continue
        all_guarded = True
        for ref in refs:
            after_ref = body[ref.end() :].lstrip()
            if not after_ref.startswith("("):
                all_guarded = False
                break
            if not _is_inside_try_or_run_catching(body, ref.start()):
                all_guarded = False
                break
        if all_guarded:
            return True
    return False


def scan_content(content, filepath="<string>"):
    """Scans source text for unguarded lifecycle service/receiver calls."""
    violations = []
    if filepath.endswith("LifecycleUtils.kt") or filepath.endswith("LifecycleUtils.java"):
        return violations

    is_kotlin = filepath.endswith(".kt")
    clean_content = sanitize_jvm_source(content, is_kotlin=is_kotlin, mask_strings=True)
    raw_lines = content.splitlines()

    for kind, pattern, message in UNSAFE_PATTERNS:
        for match in pattern.finditer(clean_content):
            pos = match.start()
            if kind == "startForegroundService":
                if _is_inside_try_or_run_catching(clean_content, pos) or _is_in_guarded_default_lambda(
                    clean_content, pos
                ):
                    continue
            line_no = clean_content[:pos].count("\n") + 1
            snippet = raw_lines[line_no - 1].strip() if 0 <= line_no - 1 < len(raw_lines) else ""
            violations.append((filepath, line_no, message, snippet))
    return violations


def scan_file(filepath):
    if filepath.endswith("LifecycleUtils.kt") or filepath.endswith("LifecycleUtils.java"):
        return []
    with open(filepath, "r", encoding="utf-8", errors="ignore") as f:
        content = f.read()
    return scan_content(content, filepath=filepath)


def main():
    root_dir = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "app", "src", "main"))
    if not os.path.exists(root_dir):
        print(f"Error: Directory not found: {root_dir}")
        sys.exit(1)

    all_violations = []
    for dirpath, _, filenames in os.walk(root_dir):
        for fname in sorted(filenames):
            if fname.endswith((".java", ".kt")):
                fpath = os.path.join(dirpath, fname)
                all_violations.extend(scan_file(fpath))

    if all_violations:
        print(f"FAILED: Found {len(all_violations)} lifecycle safety violation(s):")
        for fpath, lno, msg, snippet in all_violations:
            rel_path = os.path.relpath(fpath, os.path.dirname(__file__) + "/..")
            print(f"  {rel_path}:{lno}: {msg} -> `{snippet}`")
        sys.exit(1)
    else:
        print(
            "PASS: Lifecycle safety audit passed. Zero unguarded startService, startForegroundService, or unregisterReceiver call sites found."
        )
        sys.exit(0)


if __name__ == "__main__":
    main()
