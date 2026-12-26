#!/usr/bin/env python3
"""
Static Architecture Guard: lint_safe_enum.py
Enforces REQ-ARC-001 / REQ-PRO-187.3 (Safe Enum Deserialization).

Scans app/src/main for unguarded Enum.valueOf invocations on external data sources
(Cursor, Intent, SharedPreferences, Bundle arguments, JSON), covering both inline calls
and multi-line variable assignments across arbitrary receiver names and string transforms
while ignoring comments and string literals and respecting try/catch and runCatching guards.
"""

import os
import re
import sys

_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

from lint_cursor_safety import find_matching_brace, find_matching_paren, has_matching_catch, sanitize_jvm_source

_PRIMITIVE_WRAPPER_TYPES = frozenset(
    {"String", "Integer", "Long", "Double", "Float", "Boolean", "Short", "Byte", "BigDecimal"}
)

_EXTERNAL_CALL_PATTERNS = (
    (
        re.compile(r"\.\s*(?:getStringExtra|getSerializableExtra)\s*\("),
        "Intent extra string read",
    ),
    (
        re.compile(r"\.\s*optString\s*\("),
        "JSON optString read",
    ),
    (
        re.compile(r"\.\s*getColumnName\s*\("),
        "Cursor column name read",
    ),
    (
        re.compile(r"\b(?:[A-Za-z_][A-Za-z0-9_]*\([^)]*\)|[A-Za-z_][A-Za-z0-9_]*)\??\.\s*getString\s*\("),
        "External getString read",
    ),
)

_ANDROID_RES_GET_STRING_RE = re.compile(
    r"(?:context|ctx|appContext|application|activity|fragment|resources|res|requireContext\(\)|getContext\(\)|getResources\(\))\??\.\s*getString\s*\(",
    re.IGNORECASE,
)
_INLINE_VALUE_OF_RE = re.compile(r"\b([A-Z][a-zA-Z0-9_]*)\.valueOf\s*\(")
_ASSIGNMENT_RE = re.compile(
    r"(?:^|[;\n{])\s*(?:(?:val|var)\s+([a-zA-Z_][a-zA-Z0-9_]*)(?:\s*:\s*[A-Za-z0-9_?<>]+)?|(?:[A-Za-z_][A-Za-z0-9_<>.]*\s+)+([a-zA-Z_][a-zA-Z0-9_]*)|([a-zA-Z_][a-zA-Z0-9_]*))\s*=\s*"
)
_ENUM_EXCEPTIONS = ("IllegalArgumentException", "Exception", "Throwable", "RuntimeException")
_CHAIN_TRANSFORMS = r"(?:\s*(?:!!|\??\.\s*(?:trim|uppercase|toUpperCase|lowercase|toLowerCase)\s*\([^)]*\)))*"


def _classify_external_expr(expr):
    """Returns a human-readable external source label if `expr` reads external data, else None."""
    for pat, label in _EXTERNAL_CALL_PATTERNS:
        for m in pat.finditer(expr):
            if label == "External getString read":
                # Exclude Android localized string resource lookups like context.getString(...)
                # (Note: string literals inside (...) are already space-masked, while R.string.* remains intact)
                open_idx = m.end() - 1
                close_idx = find_matching_paren(expr, open_idx) if open_idx >= 0 else -1
                args = expr[open_idx + 1 : close_idx] if close_idx != -1 else ""
                if "R.string." in args or _ANDROID_RES_GET_STRING_RE.search(expr[m.start() : m.end()]):
                    continue
            return label
    return None


def _is_guarded_by_try_or_run_catching(clean_content, offset):
    """
    Returns True iff `offset` is enclosed in `runCatching { ... }` or a `try { ... }`
    block where ANY chained `catch (...)` clause catches enum/runtime exceptions.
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
            if has_matching_catch(clean_content, close_idx, _ENUM_EXCEPTIONS):
                return True
    return False


def _statement_end_offset(clean_content, start_offset):
    """Finds the end of a RHS expression starting at `start_offset` respecting balanced parens/braces."""
    depth_paren = 0
    depth_brace = 0
    n = len(clean_content)
    i = start_offset
    while i < n:
        c = clean_content[i]
        if c == "(":
            depth_paren += 1
        elif c == ")":
            if depth_paren > 0:
                depth_paren -= 1
            else:
                return i
        elif c == "{":
            depth_brace += 1
        elif c == "}":
            if depth_brace > 0:
                depth_brace -= 1
            else:
                return i
        elif depth_paren == 0 and depth_brace == 0 and c in ";\n":
            return i
        i += 1
    return n


def scan_content(content, filepath="<string>"):
    """Scans source text for unguarded Enum.valueOf deserialization on external inputs."""
    violations = []
    if filepath.endswith("EnumUtils.kt") or filepath.endswith("EnumUtils.java"):
        return violations

    is_kotlin = filepath.endswith(".kt")
    clean_content = sanitize_jvm_source(content, is_kotlin=is_kotlin, mask_strings=True)
    raw_lines = content.splitlines()
    reported_offsets = set()

    # 1. Inline Enum.valueOf(<external_expr>)
    for match in _INLINE_VALUE_OF_RE.finditer(clean_content):
        enum_name = match.group(1)
        if enum_name in _PRIMITIVE_WRAPPER_TYPES:
            continue
        open_idx = match.end() - 1
        close_idx = find_matching_paren(clean_content, open_idx)
        if close_idx == -1:
            continue
        arg_expr = clean_content[open_idx + 1 : close_idx]
        source_label = _classify_external_expr(arg_expr)
        if source_label and not _is_guarded_by_try_or_run_catching(clean_content, match.start()):
            line_no = clean_content[: match.start()].count("\n") + 1
            snippet = raw_lines[line_no - 1].strip() if 0 <= line_no - 1 < len(raw_lines) else ""
            violations.append(
                (
                    filepath,
                    line_no,
                    f"Direct Enum.valueOf on {source_label} without safe deserialization",
                    snippet,
                )
            )
            reported_offsets.add(match.start())

    # 2. Multi-line / 2-line tainted variable assignments -> Enum.valueOf(var)
    tainted_vars = []
    for assign_match in _ASSIGNMENT_RE.finditer(clean_content):
        var_name = assign_match.group(1) or assign_match.group(2) or assign_match.group(3)
        if not var_name:
            continue
        rhs_start = assign_match.end()
        rhs_end = _statement_end_offset(clean_content, rhs_start)
        rhs_expr = clean_content[rhs_start:rhs_end]
        source_label = _classify_external_expr(rhs_expr)
        if source_label:
            tainted_vars.append((var_name, source_label, rhs_end))

    for var_name, source_label, rhs_end in tainted_vars:
        # Limit forward search to the enclosing brace block
        scope_end = len(clean_content)
        depth = 0
        for k in range(rhs_end, len(clean_content)):
            if clean_content[k] == "{":
                depth += 1
            elif clean_content[k] == "}":
                if depth == 0:
                    scope_end = k
                    break
                depth -= 1
        scope_text = clean_content[rhs_end:scope_end]
        use_re = re.compile(
            rf"\b([A-Z][a-zA-Z0-9_]*)\.valueOf\s*\(\s*{re.escape(var_name)}{_CHAIN_TRANSFORMS}\s*\)"
        )
        for use_match in use_re.finditer(scope_text):
            enum_name = use_match.group(1)
            if enum_name in _PRIMITIVE_WRAPPER_TYPES:
                continue
            abs_pos = rhs_end + use_match.start()
            if abs_pos in reported_offsets:
                continue
            if _is_guarded_by_try_or_run_catching(clean_content, abs_pos):
                continue
            line_no = clean_content[:abs_pos].count("\n") + 1
            snippet = raw_lines[line_no - 1].strip() if 0 <= line_no - 1 < len(raw_lines) else ""
            violations.append(
                (
                    filepath,
                    line_no,
                    f"Unguarded Enum.valueOf on variable '{var_name}' ({source_label}) without EnumUtils or try/catch",
                    snippet,
                )
            )
            reported_offsets.add(abs_pos)

    return violations


def scan_file(filepath):
    if filepath.endswith("EnumUtils.kt") or filepath.endswith("EnumUtils.java"):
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
        print(f"FAILED: Found {len(all_violations)} safe enum deserialization violation(s):")
        for fpath, lno, msg, snippet in all_violations:
            rel_path = os.path.relpath(fpath, os.path.dirname(__file__) + "/..")
            print(f"  {rel_path}:{lno}: {msg} -> `{snippet}`")
        sys.exit(1)
    else:
        print("PASS: Safe enum deserialization audit passed. Zero unguarded call sites found.")
        sys.exit(0)


if __name__ == "__main__":
    main()
