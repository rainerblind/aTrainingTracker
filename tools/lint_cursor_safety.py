#!/usr/bin/env python3
"""
tools/lint_cursor_safety.py

Static architecture guard enforcing REQ-DAT-043 / TST-DAT-039 / REQ-PRO-187.1:
Ensures all SQLite queries across Java and Kotlin source files under app/src/main/java
use try-with-resources, Kotlin .use/.mapRows, or try-finally close; prohibits unclosed
chained calls (.query(...).moveToFirst()); enforces @CursorProvider contracts; and verifies
that any @SuppressCursorAudit annotations have not expired.
"""

import os
import re
import sys
from datetime import date, datetime

TARGET_DIRECTORIES = [
    "app/src/main/java/com/atrainingtracker/banalservice/database",
    "app/src/main/java/com/atrainingtracker/trainingtracker/database",
    "app/src/main/java/com/atrainingtracker/trainingtracker/exporter",
    "app/src/main/java/com/atrainingtracker/trainingtracker/segments",
    "app/src/main/java/com/atrainingtracker/trainingtracker/smartwatch/pebble",
]
SOURCE_ROOT = "app/src/main/java"
EXCLUDED_PREFIXES = (
    "DatabaseConstants",
    "CursorUtils",
    "CursorProvider",
    "SuppressCursorAudit",
    "DatabaseExtensions",
)

QUERY_PATTERN = re.compile(r"\.(?:rawQuery|query)\s*\(")
SUPPRESS_ANNOTATION_PATTERN = re.compile(
    r'@SuppressCursorAudit\s*\(\s*ticketId\s*=\s*"([^"]+)"\s*,\s*reason\s*=\s*"([^"]+)"\s*,\s*expiryDate\s*=\s*"([^"]+)"\s*\)'
)
SAFE_CHAINED_COMBINATORS = frozenset({"use", "mapRows"})
_CONTROL_FLOW_KEYWORDS = frozenset({"if", "else", "for", "while", "switch", "catch", "try", "when", "synchronized"})
_KOTLIN_DECL_BOUNDARY_RE = re.compile(
    r"^(?:@|fun\b|private\b|protected\b|internal\b|public\b|override\b|open\b|abstract\b|final\b|"
    r"suspend\b|inline\b|operator\b|infix\b|tailrec\b|companion\b|val\b|var\b|"
    r"object\b|class\b|interface\b|enum\b|sealed\b|data\b|init\b|\})"
)


def sanitize_jvm_source(content, is_kotlin=False, mask_strings=True):
    """
    Strips // and /* ... */ comments (supporting nested block comments in Kotlin) and
    optionally masks string/char literal interiors with spaces, preserving all newlines
    so character-offset line numbers remain exact.
    """
    out = []
    n = len(content)
    i = 0
    while i < n:
        ch = content[i]
        nxt = content[i + 1] if i + 1 < n else ""

        # Line comment // ...
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and content[i] != "\n":
                out.append(" ")
                i += 1
            continue

        # Block comment /* ... */ (nested in Kotlin)
        if ch == "/" and nxt == "*":
            out.append("  ")
            i += 2
            depth = 1
            while i < n and depth > 0:
                if is_kotlin and content[i] == "/" and i + 1 < n and content[i + 1] == "*":
                    out.append("  ")
                    i += 2
                    depth += 1
                elif content[i] == "*" and i + 1 < n and content[i + 1] == "/":
                    out.append("  ")
                    i += 2
                    depth -= 1
                else:
                    out.append("\n" if content[i] == "\n" else " ")
                    i += 1
            continue

        # Kotlin raw triple-quoted string """ ... """
        if is_kotlin and content[i : i + 3] == '"""':
            out.append('"""' if not mask_strings else "   ")
            i += 3
            while i < n:
                if content[i : i + 3] == '"""':
                    # Handle extra trailing quotes like """"
                    while i < n and content[i] == '"':
                        out.append('"' if not mask_strings else " ")
                        i += 1
                    break
                c = content[i]
                out.append("\n" if c == "\n" else (c if not mask_strings else " "))
                i += 1
            continue

        # Standard double-quoted string "..."
        if ch == '"':
            out.append('"' if not mask_strings else " ")
            i += 1
            while i < n:
                c = content[i]
                if c == "\\" and i + 1 < n:
                    out.append("\\" if not mask_strings else " ")
                    out.append("\n" if content[i + 1] == "\n" else (content[i + 1] if not mask_strings else " "))
                    i += 2
                    continue
                if c == '"':
                    out.append('"' if not mask_strings else " ")
                    i += 1
                    break
                if c == "\n":
                    out.append("\n")
                    i += 1
                    break
                out.append(c if not mask_strings else " ")
                i += 1
            continue

        # Character literal '.' or '\.' (skip Kotlin labels/unbound apostrophes)
        if ch == "'" and i + 2 < n:
            if content[i + 1] == "\\" and i + 3 < n and content[i + 3] == "'":
                out.append(content[i : i + 4] if not mask_strings else "    ")
                i += 4
                continue
            if content[i + 1] != "'" and content[i + 1] != "\n" and content[i + 2] == "'":
                out.append(content[i : i + 3] if not mask_strings else "   ")
                i += 3
                continue

        out.append(ch)
        i += 1

    return "".join(out)


def find_matching_paren(text, open_paren_idx):
    """Returns index of closing ')' matching text[open_paren_idx] == '(', or -1."""
    if open_paren_idx < 0 or open_paren_idx >= len(text) or text[open_paren_idx] != "(":
        return -1
    depth = 0
    for idx in range(open_paren_idx, len(text)):
        c = text[idx]
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return idx
    return -1


def find_matching_brace(text, open_brace_idx):
    """Returns index of closing '}' matching text[open_brace_idx] == '{', or -1."""
    if open_brace_idx < 0 or open_brace_idx >= len(text) or text[open_brace_idx] != "{":
        return -1
    depth = 0
    for idx in range(open_brace_idx, len(text)):
        c = text[idx]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                return idx
    return -1


def has_matching_catch(clean_content, try_close_brace_idx, exception_names):
    """
    Walks all consecutive `catch (...) { ... }` clauses following a `try { ... }` block
    and returns True if any catch clause declares one of `exception_names`.
    """
    pos = try_close_brace_idx + 1
    exc_re = re.compile(r"\b(?:" + "|".join(re.escape(e) for e in exception_names) + r")\b")
    while pos < len(clean_content):
        tail = clean_content[pos:]
        ws_len = len(tail) - len(tail.lstrip())
        pos += ws_len
        catch_match = re.match(r"\bcatch\s*\(", clean_content[pos:])
        if not catch_match:
            break
        paren_open = pos + catch_match.end() - 1
        paren_close = find_matching_paren(clean_content, paren_open)
        if paren_close == -1:
            break
        catch_param = clean_content[paren_open + 1 : paren_close]
        if exc_re.search(catch_param):
            return True
        brace_open = clean_content.find("{", paren_close + 1)
        if brace_open == -1 or clean_content[paren_close + 1 : brace_open].strip():
            break
        brace_close = find_matching_brace(clean_content, brace_open)
        if brace_close == -1:
            break
        pos = brace_close + 1
    return False


def _split_leading_annotations(stripped):
    """Splits leading @Annotation / @Annotation(...) tokens from the rest of a line."""
    pos = 0
    n = len(stripped)
    while pos < n:
        ws = pos
        while ws < n and stripped[ws].isspace():
            ws += 1
        if ws >= n or stripped[ws] != "@":
            break
        m = re.match(r"@[A-Za-z_][A-Za-z0-9_.:]*", stripped[ws:])
        if not m:
            break
        pos = ws + m.end()
        ws_paren = pos
        while ws_paren < n and stripped[ws_paren].isspace():
            ws_paren += 1
        if ws_paren < n and stripped[ws_paren] == "(":
            close_paren = find_matching_paren(stripped, ws_paren)
            if close_paren == -1:
                return stripped, ""
            pos = close_paren + 1
    return stripped[:pos].strip(), stripped[pos:].lstrip()


def _is_method_header(stripped, is_kotlin=False):
    if not stripped:
        return False
    first_word = re.match(r"([A-Za-z_][A-Za-z0-9_]*)", stripped)
    if first_word and first_word.group(1) in _CONTROL_FLOW_KEYWORDS:
        return False
    if is_kotlin:
        return bool(re.search(r"\bfun\s+", stripped))
    if re.search(r"\b(?:class|interface|enum|record)\b", stripped):
        return False
    if re.search(
        r"\b(?:public|protected|private|static|final|synchronized)\b.*\(.*\).*(?:throws\s+[^{]+)?\s*\{",
        stripped,
    ):
        return True
    if re.match(r"^[A-Za-z_][A-Za-z0-9_<>,\s\[\]?]*\([^)]*\)\s*(?:throws\s+[^{]+)?\{", stripped):
        return True
    return stripped.endswith("{") and "(" in stripped


def parse_methods(content, is_kotlin=False):
    """
    Extracts methods/functions with their annotations and bodies from Java or Kotlin content.
    Expects comment/string-sanitized content (or sanitizes internally if needed) so braces
    inside string/char literals never skew brace depth.
    Returns a list of dicts: {'annotations': str, 'body': str, 'start_line': int, 'start_offset': int, 'end_offset': int}
    """
    lines = content.splitlines(keepends=True)
    line_offsets = []
    pos = 0
    for ln in lines:
        line_offsets.append(pos)
        pos += len(ln)

    methods = []
    brace_depth = 0
    in_method = False
    method_entry_depth = 0
    current_method_lines = []
    current_start_line = 1
    current_start_offset = 0
    current_annotations = []
    current_annotation_spans = []
    in_expr_body = False

    def _emit_method(end_off):
        methods.append(
            {
                "annotations": "\n".join(current_annotations),
                "annotation_spans": list(current_annotation_spans),
                "body": "".join(current_method_lines),
                "start_line": current_start_line,
                "start_offset": current_start_offset,
                "end_offset": end_off,
            }
        )

    i = 0
    while i < len(lines):
        line = lines[i]
        stripped = line.strip()

        if not in_method:
            header_candidate = stripped
            if stripped.startswith("@"):
                leading_ws = len(line) - len(line.lstrip())
                annot_part, header_candidate = _split_leading_annotations(stripped)
                current_annotations.append(annot_part)
                annot_span_end = (
                    line_offsets[i] + leading_ws + len(annot_part)
                    if header_candidate
                    else line_offsets[i] + len(line)
                )
                current_annotation_spans.append((line_offsets[i] + leading_ws, annot_span_end))
                # Handle inline annotation + method/fun on same line (Java & Kotlin)
                if _is_method_header(header_candidate, is_kotlin=is_kotlin):
                    pass
                else:
                    brace_depth += line.count("{") - line.count("}")
                    if header_candidate and ("{" in header_candidate or ";" in header_candidate):
                        current_annotations = []
                        current_annotation_spans = []
                    i += 1
                    continue

            is_header = _is_method_header(header_candidate, is_kotlin=is_kotlin)
            if is_header and (is_kotlin or brace_depth >= 1):
                line_delta = line.count("{") - line.count("}")
                # Check for Kotlin single-expression function (`fun foo(...): T = ...`)
                has_open_brace = "{" in line
                if is_kotlin and not has_open_brace and ("=" in line or i + 1 < len(lines)):
                    in_method = True
                    method_entry_depth = brace_depth
                    current_start_line = i + 1
                    current_start_offset = line_offsets[i]
                    current_method_lines = [line]
                    brace_depth += line_delta
                    in_expr_body = True
                    i += 1
                    continue

                if has_open_brace:
                    in_method = True
                    method_entry_depth = brace_depth
                    current_start_line = i + 1
                    current_start_offset = line_offsets[i]
                    current_method_lines = [line]
                    brace_depth += line_delta
                    in_expr_body = False
                    if brace_depth <= method_entry_depth:
                        _emit_method(line_offsets[i] + len(line))
                        in_method = False
                        current_method_lines = []
                        current_annotations = []
                        current_annotation_spans = []
                    i += 1
                    continue

            brace_depth += line.count("{") - line.count("}")
            if not stripped.startswith("@") and stripped:
                # Preserve multiline annotation arguments (including closing ')' line) via cumulative paren balance
                annot_paren_balance = sum(a.count("(") - a.count(")") for a in current_annotations)
                if annot_paren_balance > 0:
                    current_annotations.append(stripped)
                    current_annotation_spans.append((line_offsets[i], line_offsets[i] + len(line)))
                elif not stripped.startswith(")") and not stripped.startswith(","):
                    current_annotations = []
                    current_annotation_spans = []
        else:
            if in_expr_body:
                expr_paren_balance = sum(l.count("(") - l.count(")") for l in current_method_lines)
                _, decl_candidate = _split_leading_annotations(stripped) if stripped.startswith("@") else ("", stripped)
                is_decl_boundary = (
                    brace_depth == method_entry_depth
                    and expr_paren_balance <= 0
                    and (stripped.startswith("@") or bool(_KOTLIN_DECL_BOUNDARY_RE.match(decl_candidate)))
                )
                if is_decl_boundary:
                    _emit_method(line_offsets[i])
                    in_method = False
                    in_expr_body = False
                    current_method_lines = []
                    current_annotations = []
                    current_annotation_spans = []
                    continue
                # For Kotlin expression body, switch to block mode once top-level '{' opens on signature/body continuation
                elif stripped.startswith("{") or (brace_depth == method_entry_depth and stripped.endswith("{") and "=" not in stripped):
                    in_expr_body = False

            current_method_lines.append(line)
            brace_depth += line.count("{") - line.count("}")
            if not in_expr_body and brace_depth <= method_entry_depth:
                _emit_method(line_offsets[i] + len(line))
                in_method = False
                current_method_lines = []
                current_annotations = []
                current_annotation_spans = []

        i += 1

    if in_method and current_method_lines:
        _emit_method(len(content))

    return methods


def _is_inside_java_try_with_resources(body, query_offset):
    """
    Returns True iff `query_offset` lies inside an open `try (...)` resource header
    (i.e. parenthesis depth from `try (` never returned to 0 before `query_offset`).
    Immune to unrelated closed `try (...) { ... }` blocks earlier in the method.
    """
    prefix = body[:query_offset]
    for try_match in re.finditer(r"\btry\s*\(", prefix):
        open_idx = try_match.end() - 1
        depth = 0
        enclosed = True
        for k in range(open_idx, query_offset):
            c = prefix[k]
            if c == "(":
                depth += 1
            elif c == ")":
                depth -= 1
                if depth == 0:
                    enclosed = False
                    break
            elif c == "{" and depth == 0:
                enclosed = False
                break
        if enclosed and depth >= 1:
            return True
    return False


def _extract_assigned_cursor_var(body, query_start_offset):
    """
    If the query at `query_start_offset` is assigned to a variable (e.g. `val cursor = db.query(...)`
    or `Cursor c = db.query(...)`), returns the variable name, else None.
    """
    window_start = max(0, query_start_offset - 200)
    eq_idx = body.rfind("=", window_start, query_start_offset)
    if eq_idx == -1:
        return None
    if eq_idx > 0 and body[eq_idx - 1] in "=!<>":
        return None
    if eq_idx + 1 < len(body) and body[eq_idx + 1] in "=>":
        return None
    between = body[eq_idx + 1 : query_start_offset]
    if any(ch in between for ch in ";{}"):
        return None

    lhs_start = max(
        body.rfind("\n", 0, eq_idx),
        body.rfind(";", 0, eq_idx),
        body.rfind("{", 0, eq_idx),
    ) + 1
    lhs = body[lhs_start:eq_idx].strip()
    m = re.match(
        r"^(?:(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)(?:\s*:\s*[^=]+)?|(?:[A-Za-z_][A-Za-z0-9_<>?.\[\]]*\s+)+([A-Za-z_][A-Za-z0-9_]*)|([A-Za-z_][A-Za-z0-9_]*))$",
        lhs,
    )
    if not m:
        return None
    return m.group(1) or m.group(2) or m.group(3)


def _find_finally_for_try(body, try_open_brace_idx):
    """
    Given the '{' of a `try { ... }` block, walks balanced braces over the try body
    and any chained `catch (...) { ... }` blocks, then returns the `finally { ... }`
    body substring (using balanced braces) or None.
    """
    try_close = find_matching_brace(body, try_open_brace_idx)
    if try_close == -1:
        return None
    pos = try_close + 1
    while pos < len(body):
        rest = body[pos:]
        ws = len(rest) - len(rest.lstrip())
        pos += ws
        catch_m = re.match(r"\bcatch\s*\(", body[pos:])
        if catch_m:
            p_open = pos + catch_m.end() - 1
            p_close = find_matching_paren(body, p_open)
            if p_close == -1:
                return None
            b_open = body.find("{", p_close + 1)
            if b_open == -1 or body[p_close + 1 : b_open].strip():
                return None
            b_close = find_matching_brace(body, b_open)
            if b_close == -1:
                return None
            pos = b_close + 1
            continue
        fin_m = re.match(r"\bfinally\s*\{", body[pos:])
        if fin_m:
            f_open = pos + fin_m.end() - 1
            f_close = find_matching_brace(body, f_open)
            if f_close == -1:
                return None
            return body[f_open : f_close + 1]
        break
    return None


def _is_kotlin_or_finally_shielded(body, query_match_start, paren_end):
    """
    Returns True if a query call is closed via Kotlin `.use` / `?.use` / `.mapRows` / `?.mapRows`
    (chained directly or via an assigned local cursor variable) or an enclosing / immediately
    following `try { ... } finally { ... close() }` block (parsed with balanced braces).
    """
    if paren_end != -1:
        after = body[paren_end + 1 :].lstrip()
        comb_match = re.match(r"^(?:\?\.|\.)\s*([A-Za-z_][A-Za-z0-9_]*)\b", after)
        if comb_match and comb_match.group(1) in SAFE_CHAINED_COMBINATORS:
            return True

    var_name = _extract_assigned_cursor_var(body, query_match_start)
    if var_name:
        after_call_idx = paren_end + 1 if paren_end != -1 else query_match_start
        tail = body[after_call_idx:]
        # Truncate tail at any shadowing/reassignment of var_name
        reassign_m = re.search(
            rf"(?:^|[;\n{{])\s*(?:(?:val|var)\s+)?{re.escape(var_name)}\s*(?::[^=\n]+)?=(?![=>])",
            tail,
        )
        effective_tail = tail[: reassign_m.start()] if reassign_m else tail
        if re.search(rf"\b{re.escape(var_name)}\s*\??\.\s*(?:use|mapRows)\b", effective_tail):
            return True

        close_re = re.compile(
            rf"\b(?:{re.escape(var_name)}\s*\??\.\s*close\s*\(|closeQuietly\s*\(\s*{re.escape(var_name)}\s*\))"
        )
        # Case A: query itself is inside an enclosing `try { ... } finally { ... close() }`
        for try_m in re.finditer(r"\btry\s*\{", body[:query_match_start]):
            try_open = try_m.end() - 1
            try_close = find_matching_brace(body, try_open)
            if try_close != -1 and try_open < query_match_start < try_close:
                if reassign_m and (after_call_idx + reassign_m.start()) < try_close:
                    continue
                finally_body = _find_finally_for_try(body, try_open)
                if finally_body and close_re.search(finally_body):
                    return True

        # Case B: `val c = db.query(...)` is immediately followed (only whitespace / optional ';') by `try { ... } finally { ... close() }`
        imm_m = re.match(r"^[;\s]*try\s*\{", effective_tail)
        if imm_m:
            try_open = after_call_idx + imm_m.end() - 1
            try_close = find_matching_brace(body, try_open)
            if try_close != -1 and not (reassign_m and (after_call_idx + reassign_m.start()) < try_close):
                finally_body = _find_finally_for_try(body, try_open)
                if finally_body and close_re.search(finally_body):
                    return True
    return False


def _audit_chunk_queries(body, start_line, filename, violations, covered_offsets=None, body_offset=0):
    for match in QUERY_PATTERN.finditer(body):
        q_start = match.start()
        if covered_offsets is not None:
            abs_offset = body_offset + q_start
            if any(lo <= abs_offset < hi for lo, hi in covered_offsets):
                continue

        open_paren_idx = match.end() - 1
        close_paren_idx = find_matching_paren(body, open_paren_idx)

        if _is_inside_java_try_with_resources(body, q_start):
            continue
        if _is_kotlin_or_finally_shielded(body, q_start, close_paren_idx):
            continue

        line_offset = body[:q_start].count("\n")
        line_start = body.rfind("\n", 0, q_start) + 1
        line_end = body.find("\n", q_start)
        if line_end == -1:
            line_end = len(body)
        snippet = body[line_start:line_end].strip()
        violations.append(
            f"{filename}:{start_line + line_offset}: Unshielded SQLite query not enclosed in try-with-resources: '{snippet}'"
        )


def audit_file_content(content, filename="<string>", check_date=None):
    """
    Audits a single file's content string. Returns a list of violation strings.
    """
    if check_date is None:
        check_date = date.today()

    is_kotlin = filename.endswith(".kt")
    violations = []
    comment_free = sanitize_jvm_source(content, is_kotlin=is_kotlin, mask_strings=False)

    # 1. Check for expired or malformed @SuppressCursorAudit across comment-free content
    for match in SUPPRESS_ANNOTATION_PATTERN.finditer(comment_free):
        ticket_id, reason, expiry_str = match.groups()
        if not re.match(r"^ATT-\d+$", ticket_id):
            violations.append(
                f"{filename}: Invalid ticketId '{ticket_id}' in @SuppressCursorAudit (must match ATT-\\d+)"
            )
        try:
            exp_date = datetime.strptime(expiry_str, "%Y-%m-%d").date()
            if exp_date < check_date:
                violations.append(
                    f"{filename}: Expired @SuppressCursorAudit (ticket: {ticket_id}, expired on {expiry_str}, reason: '{reason}')"
                )
        except ValueError:
            violations.append(
                f"{filename}: Invalid expiryDate format '{expiry_str}' in @SuppressCursorAudit (must be YYYY-MM-DD)"
            )

    # Mask string and char literals for structural/brace/query scanning
    clean_content = sanitize_jvm_source(content, is_kotlin=is_kotlin, mask_strings=True)

    # 2. Check for prohibited chained calls like db.query(...).moveToFirst()
    for match in QUERY_PATTERN.finditer(clean_content):
        open_paren_idx = match.end() - 1
        end = find_matching_paren(clean_content, open_paren_idx)
        if end != -1 and end + 1 < len(clean_content):
            remainder = clean_content[end + 1 :].lstrip()
            if (remainder.startswith(".") or remainder.startswith("?.")) and not remainder.startswith(".."):
                comb_match = re.match(r"^(?:\?\.|\.)\s*([A-Za-z_][A-Za-z0-9_]*)\b", remainder)
                if comb_match and comb_match.group(1) in SAFE_CHAINED_COMBINATORS:
                    continue
                line_no = clean_content[: match.start()].count("\n") + 1
                matched_text = clean_content[match.start() : end + 1] + "."
                violations.append(
                    f"{filename}:{line_no}: Prohibited chained cursor query call detected: '{matched_text}' creates unclosed anonymous cursor"
                )

    # 3. Method-level audit
    methods = parse_methods(clean_content, is_kotlin=is_kotlin)
    covered_ranges = []
    for m in methods:
        covered_ranges.append((m["start_offset"], m["end_offset"]))
        # Strict per-method annotations: string-masked `annotations` for @CursorProvider,
        # exact contiguous `annotation_spans` from `comment_free` for @SuppressCursorAudit(...).
        if "@CursorProvider" in m["annotations"]:
            continue

        spans = m.get("annotation_spans") or []
        annotations_raw = "\n".join(comment_free[s:e] for s, e in spans) if spans else ""
        suppress_match = SUPPRESS_ANNOTATION_PATTERN.search(annotations_raw)
        if suppress_match:
            _, _, expiry_str = suppress_match.groups()
            try:
                exp_date = datetime.strptime(expiry_str, "%Y-%m-%d").date()
                if exp_date >= check_date:
                    continue
            except ValueError:
                pass

        _audit_chunk_queries(m["body"], m["start_line"], filename, violations)

    # 4. Catch any queries outside parsed methods (e.g., init blocks or field initializers)
    _audit_chunk_queries(clean_content, 1, filename, violations, covered_offsets=covered_ranges, body_offset=0)

    return violations


def run_audit(root_dir="."):
    all_violations = []
    seen_paths = set()
    source_root = os.path.join(root_dir, SOURCE_ROOT)
    scan_dirs = [source_root] if os.path.isdir(source_root) else [os.path.join(root_dir, d) for d in TARGET_DIRECTORIES]

    for full_dir in scan_dirs:
        if not os.path.exists(full_dir):
            continue
        for root, _, files in os.walk(full_dir):
            for file in sorted(files):
                if not file.endswith((".java", ".kt")):
                    continue
                if file.startswith(EXCLUDED_PREFIXES):
                    continue
                file_path = os.path.abspath(os.path.join(root, file))
                if file_path in seen_paths:
                    continue
                seen_paths.add(file_path)
                with open(file_path, "r", encoding="utf-8", errors="replace") as f:
                    content = f.read()
                violations = audit_file_content(content, filename=os.path.relpath(file_path, root_dir))
                all_violations.extend(violations)
    return all_violations


if __name__ == "__main__":
    project_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    violations = run_audit(project_root)
    if violations:
        print(f"FAILED: Found {len(violations)} cursor safety violations violating REQ-DAT-043:")
        for v in violations:
            print(f"  - {v}")
        sys.exit(1)
    else:
        print("SUCCESS: 100% of Java/Kotlin database queries are protected by try-with-resources, .use/.mapRows, or @CursorProvider.")
        sys.exit(0)
