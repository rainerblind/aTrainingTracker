"""Modularized governance subsystem `tst_evidence_extract` behind `tools/verify_requirement_governance.py`."""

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

_TST_TAG_RE = re.compile(r"(?<![A-Za-z0-9_-])(TST-[A-Z]+-[0-9]+(?:[\._-][A-Za-z0-9_-]+)*)")
_TST_BASE_RE = re.compile(r"^(TST-[A-Z]+-[0-9]+)")
_TST_NAME_TOKEN_RE = re.compile(r"(?<![A-Za-z0-9])TST[_-]([A-Z]+)[_-]([0-9]+)", re.IGNORECASE)
_AT_TST_RE = re.compile(r"@(?:[A-Za-z_][A-Za-z0-9_]*\.)*Tst\b")
_PKG_DECL_RE = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)", re.MULTILINE)
_IDENT_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
_MNAME_TOK_RE = re.compile(r"^(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)$")
_KT_COMMENT_OR_STRING_RE = re.compile(
    r'`[^`]*`|"""[\s\S]*?"{3,}|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])\'|//[^\n]*|/\*[\s\S]*?\*/'
)
_KT_TOKEN_RE = re.compile(
    r"`[^`]+`"
    r'|"""[\s\S]*?"{3,}'
    r'|"(?:\\.|[^"\\])*"'
    r"|'(?:\\.|[^'\\])'"
    r"|@[A-Za-z_][A-Za-z0-9_.]*"
    r"|\b[A-Za-z_][A-Za-z0-9_]*\b"
    r"|[{}();]"
)
_KT_BRACE_OR_STR_RE = re.compile(
    r"`[^`]+`"
    r'|"""[\s\S]*?"{3,}'
    r'|"(?:\\.|[^"\\])*"'
    r"|'(?:\\.|[^'\\])'"
    r"|[{}]"
)
_METHOD_LINKS_CACHE = {}
_METHOD_LINKS_CACHE_MAX = 8192
_KT_METHOD_MODIFIERS = frozenset({
    "public", "private", "protected", "internal", "open", "final", "abstract",
    "override", "suspend", "static", "synchronized", "inline", "tailrec",
    "operator", "infix", "external", "actual", "expect", "strictfp", "native",
})


def _normalize_tst_base_id(raw_tag):
    """Normalizes TST-XXX-001.1 / TST_XXX_001_2 -> base TST-XXX-001."""
    if not raw_tag:
        return None
    cleaned = re.sub(r"^TST[_-]([A-Za-z]+)[_-]([0-9]+)", lambda m: f"TST-{m.group(1).upper()}-{m.group(2)}", raw_tag.strip())
    m = _TST_BASE_RE.match(cleaned)
    return m.group(1) if m else None


def _strip_kotlin_java_comments(text):
    """Strips // and /* ... */ (including KDoc/Javadoc /** ... */) while preserving line numbers, strings, and backticks."""
    def _repl(match):
        tok = match.group(0)
        if tok[0] in ('"', "'", "`"):
            return tok
        nl_count = tok.count("\n")
        return " " + ("\n" * nl_count) if nl_count else " "

    return _KT_COMMENT_OR_STRING_RE.sub(_repl, text)


def _collect_test_files_for_scanning(test_sources=None, repo_root=None):
    """Collects (rel_fp, text) pairs from app/src/{test,androidTest} and tools/test_*.py (or explicit test_sources)."""
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    files_to_scan = []
    if test_sources is None:
        for sub_dir in ("app/src/test", "app/src/testPlay", "app/src/testOpensource", "app/src/androidTest"):
            abs_dir = os.path.join(repo_root, sub_dir)
            if os.path.isdir(abs_dir):
                for root, _, files in os.walk(abs_dir):
                    for f in sorted(files):
                        if f.endswith(".kt") or f.endswith(".java"):
                            abs_fp = os.path.join(root, f)
                            rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/")
                            with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                                files_to_scan.append((rel_fp, fh.read()))
        for py_dir_name in ("tools", "device_testing"):
            py_dir = os.path.join(repo_root, py_dir_name)
            if os.path.isdir(py_dir):
                for f in sorted(os.listdir(py_dir)):
                    if f.startswith("test_") and f.endswith(".py"):
                        abs_fp = os.path.join(py_dir, f)
                        rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/")
                        with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                            files_to_scan.append((rel_fp, fh.read()))
    elif isinstance(test_sources, str) and os.path.isdir(test_sources):
        for root, _, files in os.walk(test_sources):
            for f in sorted(files):
                if f.endswith(".kt") or f.endswith(".java") or (f.startswith("test_") and f.endswith(".py")):
                    abs_fp = os.path.join(root, f)
                    rel_fp = os.path.relpath(abs_fp, repo_root).replace(os.sep, "/") if repo_root else abs_fp
                    with open(abs_fp, "r", encoding="utf-8", errors="ignore") as fh:
                        files_to_scan.append((rel_fp, fh.read()))
    elif isinstance(test_sources, dict):
        for k, v in sorted(test_sources.items()):
            txt = v if isinstance(v, str) else "".join(v)
            files_to_scan.append((k.replace(os.sep, "/"), txt))
    elif isinstance(test_sources, (list, tuple)):
        for item in test_sources:
            if isinstance(item, tuple) and len(item) == 2:
                k, v = item
                txt = v if isinstance(v, str) else "".join(v)
                files_to_scan.append((k.replace(os.sep, "/"), txt))
            elif isinstance(item, str) and os.path.isfile(item):
                with open(item, "r", encoding="utf-8", errors="ignore") as fh:
                    files_to_scan.append((item.replace(os.sep, "/"), fh.read()))

    return files_to_scan


def _extract_kt_java_method_tst_links(rel_fp, text):
    """
    Parses a Kotlin or Java test file strictly for method-level TST links (ATT-9515 / C-01):
      - @Tst("TST-...") / @Tst(ids = ["TST-..."]) annotations directly attached to a fun/void declaration
      - Canonical TST[_-]<DOM>[_-]<NUM> tokens in the test method name (including Kotlin backtick names)
    Strictly rejects file-level comments, KDoc/Javadoc, class-level @Tst, and body string literals.
    Returns list of dicts: {file, class, method, line, raw_tag, base_id, link_kind}.
    """
    if "Tst" not in text and "TST" not in text and "tst" not in text:
        return []
    cache_key = ("kt", rel_fp, hashlib.blake2b(text.encode("utf-8", "ignore"), digest_size=16).digest())
    cached = _METHOD_LINKS_CACHE.get(cache_key)
    if cached is not None:
        return [dict(r) for r in cached]
    if not _AT_TST_RE.search(text) and not _TST_NAME_TOKEN_RE.search(text):
        if len(_METHOD_LINKS_CACHE) < _METHOD_LINKS_CACHE_MAX:
            _METHOD_LINKS_CACHE[cache_key] = ()
        return []
    cleaned = _strip_kotlin_java_comments(text)
    if not _AT_TST_RE.search(cleaned) and not _TST_NAME_TOKEN_RE.search(cleaned):
        if len(_METHOD_LINKS_CACHE) < _METHOD_LINKS_CACHE_MAX:
            _METHOD_LINKS_CACHE[cache_key] = ()
        return []
    pkg_match = _PKG_DECL_RE.search(cleaned)
    pkg_name = pkg_match.group(1) if pkg_match else ""
    fallback_cls = os.path.splitext(os.path.basename(rel_fp))[0]

    # Lazily compute C-indexed newline offsets for O(log N) bisect line lookup
    results = []
    _nl_offsets = None

    def _line_of(pos):
        nonlocal _nl_offsets
        if _nl_offsets is None:
            offs = []
            idx = cleaned.find("\n")
            while idx != -1:
                offs.append(idx)
                idx = cleaned.find("\n", idx + 1)
            _nl_offsets = offs
        return bisect.bisect_left(_nl_offsets, pos) + 1

    brace_depth = 0
    class_stack = []  # list of (class_name, open_brace_depth)
    pending_class_name = None
    pending_tst_ann = []  # list of (line_no, raw_tag, base_id)

    def _current_fqcn():
        if class_stack:
            cls_chain = "$".join(name for name, _ in class_stack)
        else:
            cls_chain = fallback_cls
        return f"{pkg_name}.{cls_chain}" if pkg_name else cls_chain

    # Stream tokens with a cursor so method bodies are skipped via _KT_BRACE_OR_STR_RE
    # without materializing identifier/literal tokens inside method bodies.
    pos = 0
    text_len = len(cleaned)
    while pos < text_len:
        m_tok = _KT_TOKEN_RE.search(cleaned, pos)
        if m_tok is None:
            break
        tok = m_tok.group(0)
        pos = m_tok.end()

        if tok == "{":
            brace_depth += 1
            if pending_class_name:
                class_stack.append((pending_class_name, brace_depth))
                pending_class_name = None
            pending_tst_ann.clear()
            continue

        if tok == "}":
            brace_depth = max(0, brace_depth - 1)
            while class_stack and brace_depth < class_stack[-1][1]:
                class_stack.pop()
            pending_class_name = None
            pending_tst_ann.clear()
            continue

        if tok == ";":
            pending_class_name = None
            pending_tst_ann.clear()
            continue

        # Handle annotations: @Tst(...) or other annotations @Test, @Suppress(...), etc.
        if tok[0] == "@":
            ann_leaf = tok.rsplit(".", 1)[-1].lstrip("@")
            arg_strings = []
            m_next = _KT_TOKEN_RE.search(cleaned, pos)
            if m_next is not None and m_next.group(0) == "(":
                pdepth = 1
                pos = m_next.end()
                while pos < text_len and pdepth > 0:
                    m_sub = _KT_TOKEN_RE.search(cleaned, pos)
                    if m_sub is None:
                        pos = text_len
                        break
                    sub = m_sub.group(0)
                    pos = m_sub.end()
                    if sub == "(":
                        pdepth += 1
                    elif sub == ")":
                        pdepth -= 1
                    elif ann_leaf == "Tst" and sub[0] == '"':
                        arg_strings.append((_line_of(m_sub.start()), sub.strip('"')))
            if ann_leaf == "Tst":
                for s_line, raw_s in arg_strings:
                    for m in _TST_TAG_RE.finditer(raw_s):
                        raw = m.group(1).rstrip(".")
                        base_id = _normalize_tst_base_id(raw)
                        if base_id:
                            pending_tst_ann.append((s_line, raw, base_id))
            continue

        # Class / object / interface declarations discard any misplaced class-level @Tst
        if tok in ("class", "object", "interface"):
            pending_tst_ann.clear()
            m_cls = _KT_TOKEN_RE.search(cleaned, pos)
            if m_cls is not None and _IDENT_RE.match(m_cls.group(0)):
                pending_class_name = m_cls.group(0)
                pos = m_cls.end()
            continue

        # Keep pending_tst_ann across method modifiers (public, suspend, override, etc.)
        if tok in _KT_METHOD_MODIFIERS:
            continue

        # Kotlin `fun` or Java `void` method declaration
        if tok in ("fun", "void"):
            m_first = _KT_TOKEN_RE.search(cleaned, pos)
            if m_first is not None:
                first_tok = m_first.group(0)
                if first_tok[0] == "`" or _IDENT_RE.match(first_tok):
                    # Look ahead at most 7 tokens for receiver `Type.methodName(`
                    name_match = m_first
                    scan_pos = m_first.end()
                    m_after_name = None
                    steps = 0
                    while steps < 7:
                        m_cand = _KT_TOKEN_RE.search(cleaned, scan_pos)
                        if m_cand is None:
                            break
                        cand_tok = m_cand.group(0)
                        if cand_tok in ("(", "{", ";", "}"):
                            m_after_name = m_cand
                            break
                        if _MNAME_TOK_RE.match(cand_tok):
                            name_match = m_cand
                        scan_pos = m_cand.end()
                        steps += 1
                    if m_after_name is not None and m_after_name.group(0) == "(":
                        raw_mname = name_match.group(0)
                        clean_mname = raw_mname.strip("`")
                        m_line = _line_of(name_match.start())
                        fqcn = _current_fqcn()

                        for ann_line, raw_tag, base_id in pending_tst_ann:
                            results.append({
                                "file": rel_fp,
                                "class": fqcn,
                                "method": clean_mname,
                                "line": ann_line,
                                "raw_tag": raw_tag,
                                "base_id": base_id,
                                "link_kind": "annotation",
                            })

                        for tm in _TST_NAME_TOKEN_RE.finditer(clean_mname):
                            base_id = f"TST-{tm.group(1).upper()}-{tm.group(2)}"
                            raw_tag = tm.group(0)
                            results.append({
                                "file": rel_fp,
                                "class": fqcn,
                                "method": clean_mname,
                                "line": m_line,
                                "raw_tag": raw_tag,
                                "base_id": base_id,
                                "link_kind": "method_name",
                            })

                        pending_tst_ann.clear()
                        # Advance past parameter list (...)
                        pos = m_after_name.end()
                        pdepth = 1
                        while pos < text_len and pdepth > 0:
                            m_p = _KT_TOKEN_RE.search(cleaned, pos)
                            if m_p is None:
                                pos = text_len
                                break
                            pt = m_p.group(0)
                            pos = m_p.end()
                            if pt == "(":
                                pdepth += 1
                            elif pt == ")":
                                pdepth -= 1

                        # Scan up to 12 tokens for opening `{` of method body
                        look_pos = pos
                        entered_body = False
                        for _ in range(12):
                            m_l = _KT_TOKEN_RE.search(cleaned, look_pos)
                            if m_l is None:
                                break
                            tl = m_l.group(0)
                            if tl == "{":
                                body_end_depth = brace_depth
                                brace_depth += 1
                                pos = m_l.end()
                                entered_body = True
                                break
                            if tl in (";", "}", "@Test", "@Tst", "fun", "void"):
                                break
                            look_pos = m_l.end()

                        if entered_body:
                            # Fast-skip method body scanning only braces and string literals
                            for m_b in _KT_BRACE_OR_STR_RE.finditer(cleaned, pos):
                                bt = m_b.group(0)
                                if bt == "{":
                                    brace_depth += 1
                                elif bt == "}":
                                    brace_depth -= 1
                                    while class_stack and brace_depth < class_stack[-1][1]:
                                        class_stack.pop()
                                    if brace_depth <= body_end_depth:
                                        pos = m_b.end()
                                        break
                            else:
                                pos = text_len
                        continue

        # Any other token (val, var, import, package, etc.) breaks annotation attachment
        if tok in ("val", "var", "const", "companion", "import", "package", "enum"):
            pending_tst_ann.clear()

    if len(_METHOD_LINKS_CACHE) < _METHOD_LINKS_CACHE_MAX:
        _METHOD_LINKS_CACHE[cache_key] = tuple(dict(r) for r in results)
    return results


def _extract_python_method_tst_links(rel_fp, text):
    """
    Parses a Python test file via AST strictly for method-level TST links (ATT-9515 / C-01):
      - @tst("TST-...") / @vrg.tst("TST-...") decorator on def test_* functions/methods
      - Canonical tst_<dom>_<num> / TST_<DOM>_<NUM> tokens in def test_* method names
    Strictly rejects # comments, module/class/method docstrings, and body fixture string literals.
    Returns list of dicts: {file, class, method, line, raw_tag, base_id, link_kind}.
    """
    cache_key = ("py", rel_fp, hashlib.blake2b(text.encode("utf-8", "ignore"), digest_size=16).digest())
    cached = _METHOD_LINKS_CACHE.get(cache_key)
    if cached is not None:
        return [dict(r) for r in cached]
    try:
        tree = ast.parse(text)
    except SyntaxError:
        return []

    mod_stem = os.path.splitext(os.path.basename(rel_fp))[0]
    results = []

    def _extract_strings_from_ast(node):
        found = []
        if isinstance(node, ast.Constant) and isinstance(node.value, str):
            found.append(node.value)
        elif isinstance(node, (ast.List, ast.Tuple, ast.Set)):
            for elt in node.elts:
                found.extend(_extract_strings_from_ast(elt))
        return found

    def _visit_func(func_node, class_name):
        if not func_node.name.startswith("test"):
            return
        # 1. @tst(...) decorator
        for dec in func_node.decorator_list:
            if isinstance(dec, ast.Call):
                fn = dec.func
                is_tst_dec = (
                    (isinstance(fn, ast.Name) and fn.id == "tst")
                    or (isinstance(fn, ast.Attribute) and fn.attr == "tst")
                )
                if is_tst_dec:
                    raw_strings = []
                    for arg in dec.args:
                        raw_strings.extend(_extract_strings_from_ast(arg))
                    for kw in dec.keywords:
                        if kw.arg in ("ids", "id", "tst_ids"):
                            raw_strings.extend(_extract_strings_from_ast(kw.value))
                    for raw_s in raw_strings:
                        for m in _TST_TAG_RE.finditer(raw_s):
                            raw = m.group(1).rstrip(".")
                            base_id = _normalize_tst_base_id(raw)
                            if base_id:
                                results.append({
                                    "file": rel_fp,
                                    "class": class_name,
                                    "method": func_node.name,
                                    "line": getattr(dec, "lineno", func_node.lineno),
                                    "raw_tag": raw,
                                    "base_id": base_id,
                                    "link_kind": "decorator",
                                })

        # 2. Canonical TST token in def test_* method name
        for tm in _TST_NAME_TOKEN_RE.finditer(func_node.name):
            base_id = f"TST-{tm.group(1).upper()}-{tm.group(2)}"
            results.append({
                "file": rel_fp,
                "class": class_name,
                "method": func_node.name,
                "line": func_node.lineno,
                "raw_tag": tm.group(0),
                "base_id": base_id,
                "link_kind": "method_name",
            })

    for node in tree.body:
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            _visit_func(node, mod_stem)
        elif isinstance(node, ast.ClassDef):
            cls_fqcn = f"{mod_stem}.{node.name}"
            for item in node.body:
                if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef)):
                    _visit_func(item, cls_fqcn)

    if len(_METHOD_LINKS_CACHE) < _METHOD_LINKS_CACHE_MAX:
        _METHOD_LINKS_CACHE[cache_key] = tuple(dict(r) for r in results)
    return results


def extract_method_level_tst_details(
    test_sources=None,
    repo_root=None,
    exclude_doc_lint_for_sw=True,
    _preloaded_files=None,
):
    """
    Extracts strictly method-level TST links across Kotlin/Java and Python test suites (ATT-9515 / C-01).
    Returns:
      {
        "by_method": {(file_path, class_name, method_name): set(base_tst_ids)},
        "by_tst": {base_tst_id: [{"file", "class", "method", "line", "raw_tag", "link_kind", "is_doc_lint"}]},
        "doc_lint_excluded": {base_tst_id: [...]},
      }
    """
    files_to_scan = (
        _preloaded_files
        if _preloaded_files is not None
        else _collect_test_files_for_scanning(test_sources=test_sources, repo_root=repo_root)
    )
    by_method = {}
    by_tst = {}
    doc_lint_excluded = {}

    for rel_fp, text in files_to_scan:
        if rel_fp.endswith(".py"):
            entries = _extract_python_method_tst_links(rel_fp, text)
        elif rel_fp.endswith((".kt", ".java")):
            entries = _extract_kt_java_method_tst_links(rel_fp, text)
        else:
            continue

        seen_per_method_tst = set()
        for ent in entries:
            base_id = ent["base_id"]
            cls_name = ent["class"]
            m_name = ent["method"]
            is_dl = gov.is_doc_lint_contract_test(rel_fp, cls_name)
            allowed = gov.is_tst_allowed_for_test_source(
                base_id,
                file_path=rel_fp,
                class_name=cls_name,
                exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
            )
            record = {
                "file": rel_fp,
                "class": cls_name,
                "method": m_name,
                "line": ent["line"],
                "raw_tag": ent["raw_tag"],
                "link_kind": ent["link_kind"],
                "is_doc_lint": is_dl,
            }
            if not allowed:
                if is_dl and not base_id.startswith("TST-PRO-"):
                    doc_lint_excluded.setdefault(base_id, []).append(record)
                continue

            dedup_key = (rel_fp, cls_name, m_name, base_id, ent["link_kind"])
            if dedup_key in seen_per_method_tst:
                continue
            seen_per_method_tst.add(dedup_key)

            by_method.setdefault((rel_fp, cls_name, m_name), set()).add(base_id)
            by_tst.setdefault(base_id, []).append(record)

    return {
        "by_method": by_method,
        "by_tst": by_tst,
        "doc_lint_excluded": doc_lint_excluded,
    }


def extract_method_level_tst_links(test_sources=None, repo_root=None, exclude_doc_lint_for_sw=True):
    """
    Returns {(file_path, class_name, method_name): set(base_tst_ids)} strictly from method-level
    @Tst(...) / @tst(...) / canonical test method names (ATT-9515 / Finding C-01 AC 1 & AC 3).
    Zero comment-only / KDoc / file-level false positives.
    """
    return extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
    )["by_method"]


def extract_legacy_comment_tst_tags(test_sources=None, repo_root=None, _preloaded_files=None):
    """
    Legacy full-text scanner retained strictly for computing the truthful re-baseline delta between
    pre-ATT-9515 comment/KDoc string presence and authentic method-level links (Finding C-01).
    """
    files_to_scan = (
        _preloaded_files
        if _preloaded_files is not None
        else _collect_test_files_for_scanning(test_sources=test_sources, repo_root=repo_root)
    )
    synthetic_gov_tests = {
        "test_verify_requirement_governance.py",
        "test_generate_test_evidence.py",
        "test_jira_accounts.py",
        "test_shard_living_docs.py",
    }

    code_tags = {}
    for rel_fp, text in files_to_scan:
        if "TST-" not in text and "tst-" not in text:
            continue
        is_tool_script = rel_fp.startswith("tools") or rel_fp.endswith(".py")
        is_synthetic_gov = os.path.basename(rel_fp) in synthetic_gov_tests
        for lno, line in enumerate(text.splitlines(), 1):
            if "TST-" not in line and "tst-" not in line:
                continue
            for m in _TST_TAG_RE.finditer(line):
                raw = m.group(1).rstrip(".")
                m_base = _TST_BASE_RE.match(raw)
                base_id = m_base.group(1) if m_base else raw
                if is_tool_script and is_synthetic_gov and not base_id.startswith("TST-PRO-"):
                    continue
                if is_tool_script and not is_synthetic_gov and not base_id.startswith(
                    ("TST-PRO-", "TST-STR-", "TST-TOOL-", "TST-STB-", "TST-TST-", "TST-SIM-", "TST-TRK-017")
                ):
                    continue
                code_tags.setdefault(base_id, []).append({
                    "file": rel_fp,
                    "line": lno,
                    "raw_tag": raw,
                    "link_kind": "legacy_text",
                })

    return code_tags


def extract_test_code_tags(
    test_sources=None,
    repo_root=None,
    include_legacy_comments=False,
    exclude_doc_lint_for_sw=True,
):
    """
    Extracts test code TST links across test source files (ATT-9515 / Finding C-01).
    By default (include_legacy_comments=False), extracts STRICTLY method-level links
    (@Tst(...), @tst(...), and canonical test method names) and excludes doc-lint contract tests
    from backing behavioral SW TST-* specifications.
    Set include_legacy_comments=True only for legacy re-baseline delta diagnostics.
    Returns dict: {base_id: [{"file", "class", "method", "line", "raw_tag", "link_kind", "is_doc_lint"}]}.
    """
    if include_legacy_comments:
        return extract_legacy_comment_tst_tags(test_sources=test_sources, repo_root=repo_root)
    return extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
    )["by_tst"]


def calculate_traceability_coverage(
    req_shards=None,
    tst_shards=None,
    test_sources=None,
    repo_root=None,
):
    """
    Computes bidirectional REQ-TST traceability and test code existence coverage across 4 categories (REQ-PRO-071):
      - Category 1: REQs without TST citation (REQ-PRO-071.1)
      - Category 2: TSTs without test code (REQ-PRO-071.2)
      - Category 3: Code tags without spec (REQ-PRO-071.3)
      - Category 4: TSTs not cited back by their REQ (REQ-PRO-071.4)
    Returns TraceabilityCoverageReport.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    loaded_reqs = gov._load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = gov._load_shard_sources(tst_shards, "docs/tests", repo_root)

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

    # 2. Extract cited TSTs in REQs' Tests field
    req_to_tsts = {r: set() for r in known_req_ids}
    for rel_path, lines in loaded_reqs:
        cur_req = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                cur_req = m.group(2)
            m_f = re.match(r"^\s*[-*]\s*\*{0,2}Tests?\*{0,2}\s*:\s*(.*)", line, re.IGNORECASE)
            if m_f and cur_req:
                cites = re.findall(r"(?<![A-Za-z0-9_-])TST-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_f.group(1))
                req_to_tsts[cur_req].update(cites)

    # 3. Extract cited REQs in TSTs' Requirements field
    tst_to_reqs = {t: set() for t in known_tst_ids}
    for rel_path, lines in loaded_tsts:
        cur_tst = None
        for line in lines:
            m = re.match(r"^(#{2,4})\s*(TST-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                cur_tst = m.group(2)
            m_f = re.match(
                r"^\s*[-*]\s*\*{0,2}(?:Requirements?|Requirement\(s\)|Target Requirement|Requirements Covered|Verifies)\*{0,2}\s*:\s*(.*)",
                line,
                re.IGNORECASE,
            )
            if m_f and cur_tst:
                cites = re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])", m_f.group(1))
                tst_to_reqs[cur_tst].update(cites)

    # 4. Scan test code tags
    code_tsts = extract_test_code_tags(test_sources=test_sources, repo_root=repo_root)

    # Category 1: REQs without TST
    reqs_without_tst = sorted([r for r in known_req_ids if not req_to_tsts.get(r)])
    total_reqs = len(known_req_ids)
    covered_reqs = total_reqs - len(reqs_without_tst)
    pct_cat1 = (covered_reqs / total_reqs * 100.0) if total_reqs > 0 else 100.0
    cat1 = gov.CoverageCategoryResult(
        name="Category 1",
        description="REQs citing at least one TST in 'Tests' field",
        covered_count=covered_reqs,
        total_count=total_reqs,
        gap_count=len(reqs_without_tst),
        percentage=pct_cat1,
        gap_items=reqs_without_tst,
    )

    # Category 2: TSTs without test code
    tsts_without_code = sorted([t for t in known_tst_ids if t not in code_tsts])
    total_tsts = len(known_tst_ids)
    covered_tsts = total_tsts - len(tsts_without_code)
    pct_cat2 = (covered_tsts / total_tsts * 100.0) if total_tsts > 0 else 100.0
    cat2 = gov.CoverageCategoryResult(
        name="Category 2",
        description="TST specifications with matching test code tag in test directory",
        covered_count=covered_tsts,
        total_count=total_tsts,
        gap_count=len(tsts_without_code),
        percentage=pct_cat2,
        gap_items=tsts_without_code,
    )

    # Category 3: Code tags without spec
    code_tags_without_spec = sorted([b for b in code_tsts.keys() if b not in known_tst_ids])
    total_code_tsts = len(code_tsts)
    covered_code_tags = total_code_tsts - len(code_tags_without_spec)
    pct_cat3 = (covered_code_tags / total_code_tsts * 100.0) if total_code_tsts > 0 else 100.0
    cat3 = gov.CoverageCategoryResult(
        name="Category 3",
        description="Code tags with matching TST heading in living documentation",
        covered_count=covered_code_tags,
        total_count=total_code_tsts,
        gap_count=len(code_tags_without_spec),
        percentage=pct_cat3,
        gap_items=code_tags_without_spec,
        details={b: code_tsts[b] for b in code_tags_without_spec},
    )

    # Category 4: TSTs not cited back by their REQ
    tsts_not_cited_back = []
    tst_back_details = {}
    for t in sorted(known_tst_ids):
        cited = tst_to_reqs.get(t, set())
        if not cited:
            tsts_not_cited_back.append(t)
            tst_back_details[t] = ["<NO_CITED_REQS>"]
        else:
            unciting = [r for r in sorted(cited) if t not in req_to_tsts.get(r, set())]
            if unciting:
                tsts_not_cited_back.append(t)
                tst_back_details[t] = unciting

    covered_bidirectional = total_tsts - len(tsts_not_cited_back)
    pct_cat4 = (covered_bidirectional / total_tsts * 100.0) if total_tsts > 0 else 100.0
    cat4 = gov.CoverageCategoryResult(
        name="Category 4",
        description="TST specifications cited back by all of their referenced REQs",
        covered_count=covered_bidirectional,
        total_count=total_tsts,
        gap_count=len(tsts_not_cited_back),
        percentage=pct_cat4,
        gap_items=tsts_not_cited_back,
        details=tst_back_details,
    )

    return gov.TraceabilityCoverageReport(
        cat1=cat1,
        cat2=cat2,
        cat3=cat3,
        cat4=cat4,
        metadata={"repo_root": repo_root},
    )


def format_coverage_markdown(report):
    """Formats a TraceabilityCoverageReport into a GitHub-style Markdown matrix."""
    lines = [
        "# ASPICE Traceability & Verification Coverage Report (REQ-PRO-071)",
        "",
        "| Category | Metric Description | Covered / Compliant | Total | Gap Count | Coverage % |",
        "| :--- | :--- | :--- | :--- | :--- | :--- |",
        f"| **Category 1** | REQs with TST Citation | {report.cat1.covered_count} | {report.cat1.total_count} | {report.cat1.gap_count} | {report.cat1.percentage:.2f}% |",
        f"| **Category 2** | TSTs with Test Code | {report.cat2.covered_count} | {report.cat2.total_count} | {report.cat2.gap_count} | {report.cat2.percentage:.2f}% |",
        f"| **Category 3** | Code Tags with Valid Spec | {report.cat3.covered_count} | {report.cat3.total_count} | {report.cat3.gap_count} | {report.cat3.percentage:.2f}% |",
        f"| **Category 4** | TSTs Cited Back by REQs | {report.cat4.covered_count} | {report.cat4.total_count} | {report.cat4.gap_count} | {report.cat4.percentage:.2f}% |",
        "",
        "### Category Summaries:",
        f"* **Category 1 (REQs without TST)**: {report.cat1.gap_count} requirements cite no test specification in their 'Tests' field.",
        f"* **Category 2 (TSTs without test code)**: {report.cat2.gap_count} test specifications have no matching test method in the test directory.",
    ]

    if report.cat3.gap_count > 0:
        sample = ", ".join(report.cat3.gap_items[:15])
        suffix = f" ... (+{report.cat3.gap_count - 15} more)" if report.cat3.gap_count > 15 else ""
        lines.append(f"* **Category 3 (Code tags without spec)**: {report.cat3.gap_count} unique test tags in test code have no living document heading: {sample}{suffix}.")
    else:
        lines.append("* **Category 3 (Code tags without spec)**: 0 code tags without spec (100% matched).")

    lines.append(
        f"* **Category 4 (TSTs not cited back)**: {report.cat4.gap_count} test specifications are not cited back by their referenced requirements."
    )
    return "\n".join(lines)


def format_coverage_json(report):
    """Formats a TraceabilityCoverageReport as a formatted JSON string."""
    return json.dumps(report.to_dict(), indent=2)


def verify_coverage_thresholds(
    report,
    min_req_tst_coverage=None,
    min_tst_code_coverage=None,
    max_code_without_spec=None,
    min_bidirectional_coverage=None,
):
    """
    Evaluates coverage metrics against optional ratcheting thresholds (REQ-PRO-071.5).
    Returns (success: bool, diagnostics: list[str]).
    """
    diagnostics = []
    failures = []

    if min_req_tst_coverage is not None:
        if report.cat1.percentage < min_req_tst_coverage:
            msg = (
                f"ERROR: Gate violated: REQ-TST coverage {report.cat1.percentage:.2f}% is below threshold "
                f"{min_req_tst_coverage:.2f}% (Category 1: {report.cat1.covered_count}/{report.cat1.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: REQ-TST coverage {report.cat1.percentage:.2f}% meets threshold {min_req_tst_coverage:.2f}%."
            )

    if min_tst_code_coverage is not None:
        if report.cat2.percentage < min_tst_code_coverage:
            msg = (
                f"ERROR: Gate violated: TST-to-code coverage {report.cat2.percentage:.2f}% is below threshold "
                f"{min_tst_code_coverage:.2f}% (Category 2: {report.cat2.covered_count}/{report.cat2.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: TST-to-code coverage {report.cat2.percentage:.2f}% meets threshold {min_tst_code_coverage:.2f}%."
            )

    if max_code_without_spec is not None:
        if report.cat3.gap_count > max_code_without_spec:
            msg = (
                f"ERROR: Gate violated: Code tags without spec count {report.cat3.gap_count} exceeds maximum allowed "
                f"{max_code_without_spec} (Category 3)."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: Code tags without spec count {report.cat3.gap_count} within maximum allowed {max_code_without_spec}."
            )

    if min_bidirectional_coverage is not None:
        if report.cat4.percentage < min_bidirectional_coverage:
            msg = (
                f"ERROR: Gate violated: Bidirectional REQ-TST coverage {report.cat4.percentage:.2f}% is below threshold "
                f"{min_bidirectional_coverage:.2f}% (Category 4: {report.cat4.covered_count}/{report.cat4.total_count})."
            )
            failures.append(msg)
            diagnostics.append(msg)
        else:
            diagnostics.append(
                f"PASS: Bidirectional REQ-TST coverage {report.cat4.percentage:.2f}% meets threshold {min_bidirectional_coverage:.2f}%."
            )

    if failures:
        return False, diagnostics

    if not diagnostics:
        diagnostics.append("PASS: Coverage calculated successfully (no thresholds configured).")
    return True, diagnostics


def parse_junit_xml_results(
    results_dir=None,
    archive_path=None,
    repo_root=None,
):
    """
    Parses JUnit XML test results from directory or zip archive (REQ-PRO-099.1).
    Returns dict:
      {
         "testcases": [...],
         "summary": {"total": int, "passed": int, "failures": int, "errors": int, "skipped": int, "time": float},
         "by_tst": { "TST-XXX": { "status": "PASS"|"FAIL"|"ERROR", "failing_cases": [...], "passing_cases": [...] } }
      }
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    testcases = []
    summary = {
        "total": 0,
        "passed": 0,
        "failures": 0,
        "errors": 0,
        "skipped": 0,
        "time": 0.0,
    }
    by_tst = {}

    xml_contents = []

    # 1. Directory search
    search_dirs = []
    if results_dir:
        search_dirs.append(results_dir)
    else:
        cand1 = os.path.join(repo_root, "app/build/test-results")
        if os.path.isdir(cand1):
            search_dirs.append(cand1)
        cand2 = os.path.join(repo_root, "build-evidence")
        if os.path.isdir(cand2):
            search_dirs.append(cand2)

    for s_dir in search_dirs:
        if os.path.isdir(s_dir):
            for root, dirs, files in os.walk(s_dir):
                for f in sorted(files):
                    if f.endswith(".xml") and (f.startswith("TEST-") or "test" in f.lower()):
                        abs_p = os.path.join(root, f)
                        try:
                            with open(abs_p, "rb") as fh:
                                xml_contents.append((abs_p, fh.read()))
                        except Exception as e:
                            print(f"Warning: Failed reading {abs_p}: {e}", file=sys.stderr)

    # 2. Archive search if no directory files found or if archive_path explicitly provided
    if not xml_contents or archive_path:
        archives = []
        if archive_path and os.path.isfile(archive_path):
            archives.append(archive_path)
        elif not xml_contents:
            cand_arc_dir = os.path.join(repo_root, "build-evidence")
            if os.path.isdir(cand_arc_dir):
                for f in sorted(os.listdir(cand_arc_dir)):
                    if f.endswith(".zip") and "junit" in f.lower():
                        archives.append(os.path.join(cand_arc_dir, f))

        for arc in archives:
            try:
                with zipfile.ZipFile(arc, "r") as z:
                    for name in z.namelist():
                        if name.endswith(".xml") and (name.startswith("TEST-") or "/TEST-" in name or "test" in name.lower()):
                            xml_contents.append((f"{arc}::{name}", z.read(name)))
            except Exception as e:
                print(f"Warning: Failed reading archive {arc}: {e}", file=sys.stderr)

    tag_pattern = re.compile(r"(?<![A-Za-z0-9])(TST-[A-Z]+-[0-9]+(?:[\._-][A-Za-z0-9_-]+)*)")
    base_pattern = re.compile(r"^(TST-[A-Z]+-[0-9]+)")

    for src_name, raw_bytes in xml_contents:
        try:
            root = ET.fromstring(raw_bytes)
            suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
            for suite in suites:
                for tc in suite.findall("testcase"):
                    cname = tc.attrib.get("classname", "")
                    name = tc.attrib.get("name", "")
                    try:
                        t_val = float(tc.attrib.get("time", 0.0) or 0.0)
                    except ValueError:
                        t_val = 0.0
                    summary["time"] += t_val
                    summary["total"] += 1

                    fail_el = tc.find("failure")
                    err_el = tc.find("error")
                    skip_el = tc.find("skipped")

                    if fail_el is not None:
                        status = "FAIL"
                        msg = fail_el.attrib.get("message", "") or (fail_el.text or "").strip()
                        summary["failures"] += 1
                    elif err_el is not None:
                        status = "ERROR"
                        msg = err_el.attrib.get("message", "") or (err_el.text or "").strip()
                        summary["errors"] += 1
                    elif skip_el is not None:
                        status = "SKIPPED"
                        msg = skip_el.attrib.get("message", "") or (skip_el.text or "").strip()
                        summary["skipped"] += 1
                    else:
                        status = "PASS"
                        msg = ""
                        summary["passed"] += 1

                    tst_ids = set()
                    # Match TST IDs strictly from the testcase method name (NOT classname) to avoid
                    # class-level bleed, and enforce AC 3 doc-lint exclusion for behavioral SW TST-*.
                    normalized_name = re.sub(r"TST[_-]([A-Za-z]+)[_-]([0-9]+)", lambda m: f"TST-{m.group(1).upper()}-{m.group(2)}", name)
                    for m in tag_pattern.finditer(normalized_name):
                        raw = m.group(1).rstrip(".")
                        mb = base_pattern.match(raw)
                        if mb:
                            tid = mb.group(1)
                            if gov.is_tst_allowed_for_test_source(tid, file_path=src_name, class_name=cname):
                                tst_ids.add(tid)

                    tc_record = {
                        "source": src_name,
                        "classname": cname,
                        "name": name,
                        "time": t_val,
                        "status": status,
                        "message": msg,
                        "tst_ids": sorted(list(tst_ids)),
                    }
                    testcases.append(tc_record)

                    for tid in tst_ids:
                        rec = by_tst.setdefault(
                            tid,
                            {"status": "UNKNOWN", "failing_cases": [], "passing_cases": [], "skipped_cases": []},
                        )
                        if status in ("FAIL", "ERROR"):
                            rec["status"] = status
                            rec["failing_cases"].append(tc_record)
                        elif status == "PASS":
                            rec["passing_cases"].append(tc_record)
                            if rec["status"] == "UNKNOWN":
                                rec["status"] = "PASS"
                        elif status == "SKIPPED":
                            rec["skipped_cases"].append(tc_record)
                            if rec["status"] == "UNKNOWN":
                                rec["status"] = "SKIPPED"
        except Exception as e:
            print(f"Warning: Failed to parse XML in {src_name}: {e}", file=sys.stderr)

    return {
        "testcases": testcases,
        "summary": summary,
        "by_tst": by_tst,
    }


def _normalize_junit_method_name(name):
    """Normalizes JUnit testcase method names (strips Kotlin backticks and parameterized [...] suffixes)."""
    clean = (name or "").strip().strip("`")
    base = re.sub(r"\[.*\]$", "", clean).strip()
    return clean, base


def correlate_test_results_to_tsts(
    test_results,
    code_tags=None,
    method_links=None,
    exclude_doc_lint_for_sw=True,
):
    """
    Correlates each JUnit <testcase classname="..." name="..."> strictly to the TST IDs bound
    to THAT specific test method (ATT-9515 / Finding C-01 AC 1, AC 3, AC 4).

    Eliminates class/file-level inflation where every testcase in a class was attributed to every
    TST string mentioned anywhere in the file. Comment-only code_tags entries (without a concrete
    'method' key) are strictly ignored.
    """
    if not test_results:
        return test_results

    testcases = test_results.get("testcases", [])
    by_tst = {}

    # Build strict (class_key, method_name) -> list of (tst_id, file_path) lookup tables.
    exact_method_map = {}  # (fqcn, method) -> set((tid, fp))
    leaf_method_map = {}   # (class_leaf, method) -> set((tid, fp))

    def _register_method_link(fp, cls_name, m_name, tid):
        if not m_name or not tid:
            return
        if not gov.is_tst_allowed_for_test_source(
            tid,
            file_path=fp or "",
            class_name=cls_name,
            exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
        ):
            return
        clean_m = m_name.strip().strip("`")
        if cls_name:
            exact_method_map.setdefault((cls_name, clean_m), set()).add((tid, fp or ""))
            leaf = cls_name.split(".")[-1]
            leaf_method_map.setdefault((leaf, clean_m), set()).add((tid, fp or ""))
            if "$" in leaf:
                leaf_method_map.setdefault((leaf.split("$")[-1], clean_m), set()).add((tid, fp or ""))
        if fp:
            stem = os.path.splitext(os.path.basename(fp))[0]
            leaf_method_map.setdefault((stem, clean_m), set()).add((tid, fp))

    if method_links:
        for key, tids in method_links.items():
            if not isinstance(key, tuple) or len(key) != 3:
                continue
            fp, cls_name, m_name = key
            for tid in tids:
                _register_method_link(fp, cls_name, m_name, tid)
    elif code_tags:
        for tid, locs in code_tags.items():
            for loc in locs:
                m_name = loc.get("method")
                if not m_name:
                    # Reject legacy comment-only / file-level entries lacking a concrete method binding
                    continue
                _register_method_link(loc.get("file", ""), loc.get("class", ""), m_name, tid)

    method_status = {}
    seen_cases_per_tst = {}

    for tc in testcases:
        cname = tc.get("classname", "") or ""
        raw_name = tc.get("name", "") or ""
        status = tc.get("status", "UNKNOWN")
        clean_name, base_name = _normalize_junit_method_name(raw_name)
        leaf = cname.split(".")[-1] if cname else ""

        method_status[(cname, clean_name)] = status
        if base_name != clean_name:
            method_status.setdefault((cname, base_name), status)
        if leaf:
            method_status.setdefault((leaf, clean_name), status)

        matched_tsts = set()

        # 1. Exact (FQCN, method) match first; fallback to (class_leaf, method)
        for cand_m in (clean_name, base_name):
            entries = exact_method_map.get((cname, cand_m))
            if not entries and leaf:
                entries = leaf_method_map.get((leaf, cand_m))
            if entries:
                for tid, fp in entries:
                    if gov.is_tst_allowed_for_test_source(
                        tid,
                        file_path=fp,
                        class_name=cname,
                        exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
                    ):
                        matched_tsts.add(tid)
                break

        # 2. Direct canonical TST IDs embedded in the testcase method name itself
        for m in _TST_NAME_TOKEN_RE.finditer(clean_name):
            base_id = f"TST-{m.group(1).upper()}-{m.group(2)}"
            if gov.is_tst_allowed_for_test_source(
                base_id,
                file_path=tc.get("source", ""),
                class_name=cname,
                exclude_doc_lint_for_sw=exclude_doc_lint_for_sw,
            ):
                matched_tsts.add(base_id)

        tc["tst_ids"] = sorted(matched_tsts)
        case_key = (cname, raw_name, status)

        for tid in matched_tsts:
            rec = by_tst.setdefault(
                tid,
                {"status": "UNKNOWN", "failing_cases": [], "passing_cases": [], "skipped_cases": []},
            )
            seen = seen_cases_per_tst.setdefault(tid, set())
            if case_key in seen:
                continue
            seen.add(case_key)

            if status in ("FAIL", "ERROR"):
                rec["failing_cases"].append(tc)
                rec["status"] = "ERROR" if status == "ERROR" or rec["status"] == "ERROR" else "FAIL"
            elif status == "PASS":
                rec["passing_cases"].append(tc)
                if rec["status"] in ("UNKNOWN", "SKIPPED"):
                    rec["status"] = "PASS"
            elif status == "SKIPPED":
                rec["skipped_cases"].append(tc)
                if rec["status"] == "UNKNOWN":
                    rec["status"] = "SKIPPED"

    test_results["by_tst"] = by_tst
    test_results["correlation_mode"] = "method_level"
    test_results["method_status"] = method_status
    return test_results


def load_archived_baseline_test_results(repo_root=None, baseline_json_path=None):
    """
    Loads the latest archived full-suite weekly baseline JSON (docs/engineering/test_evidence/weekly_*.json)
    or an explicitly supplied baseline JSON file (ATT-9515 / ATT-9497).

    If the archive contains ATT-9515 method-level `passed_methods` (or `executed_methods`), synthesizes
    per-method testcase records so exact `(class_name, method_name)` pass verification works in clean worktrees.
    For pre-ATT-9515 archives lacking `passed_methods`, reports `has_method_granularity=False` truthfully.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    target_path = baseline_json_path
    if not target_path:
        ev_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
        if os.path.isdir(ev_dir):
            weekly_files = sorted(
                (
                    f
                    for f in os.listdir(ev_dir)
                    if f.startswith("weekly_")
                    and f.endswith(".json")
                    and not f.endswith(".manifest.json")
                ),
                reverse=True,
            )
            if weekly_files:
                target_path = os.path.join(ev_dir, weekly_files[0])

    if not target_path or not os.path.isfile(target_path):
        return None

    try:
        with open(target_path, "r", encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        return None

    testcases = []
    passed_methods = data.get("passed_methods")
    failed_methods = data.get("failed_methods") or {}
    skipped_methods = data.get("skipped_methods") or {}
    has_method_granularity = isinstance(passed_methods, dict)

    if has_method_granularity:
        for cls_name, methods in sorted(passed_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "PASS",
                    "message": "",
                    "tst_ids": [],
                })
        for cls_name, methods in sorted(failed_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "FAIL",
                    "message": "Failed in archived baseline",
                    "tst_ids": [],
                })
        for cls_name, methods in sorted(skipped_methods.items()):
            for m_name in methods:
                testcases.append({
                    "source": target_path,
                    "classname": cls_name,
                    "name": m_name,
                    "time": 0.0,
                    "status": "SKIPPED",
                    "message": "Skipped in archived baseline",
                    "tst_ids": [],
                })

    return {
        "path": target_path,
        "target": data.get("target", os.path.splitext(os.path.basename(target_path))[0]),
        "commit": data.get("commit", ""),
        "integrated_commit": data.get("integrated_commit", ""),
        "overall_result": data.get("overall_result"),
        "drift_since_baseline": data.get("drift_since_baseline"),
        "timestamp": data.get("timestamp", ""),
        "unit_tests": data.get("unit_tests", {}),
        "correlation_mode": data.get("correlation_mode", "legacy_class_level"),
        "has_method_granularity": has_method_granularity,
        "tst_results": data.get("tst_results", {}),
        "testcases": testcases,
        "summary": data.get("unit_tests", {}),
        "by_tst": {},
    }


def load_verified_tst_ratchet_baseline(repo_root=None, ratchet_path=None):
    """
    Loads the shrinking legacy ratchet file (tools/verified_tst_ratchet_baseline.json) for pre-ATT-9515
    unmigrated [Verified] TSTs. Returns dict with frozenset buckets (empty if absent).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    path = ratchet_path or os.path.join(repo_root, "tools", "verified_tst_ratchet_baseline.json")
    if not path or not os.path.isfile(path):
        return {
            "exists": False,
            "path": path,
            "legacy_comment_only": frozenset(),
            "doc_lint_only_excluded": frozenset(),
            "method_linked_pending_weekly_rerun": frozenset(),
            "metadata": {},
        }
    try:
        with open(path, "r", encoding="utf-8") as fh:
            raw = json.load(fh)
        return {
            "exists": True,
            "path": path,
            "legacy_comment_only": frozenset(raw.get("legacy_comment_only", [])),
            "doc_lint_only_excluded": frozenset(raw.get("doc_lint_only_excluded", [])),
            "method_linked_pending_weekly_rerun": frozenset(raw.get("method_linked_pending_weekly_rerun", [])),
            "metadata": raw.get("metadata", {}),
        }
    except Exception:
        return {
            "exists": False,
            "path": path,
            "legacy_comment_only": frozenset(),
            "doc_lint_only_excluded": frozenset(),
            "method_linked_pending_weekly_rerun": frozenset(),
            "metadata": {},
        }


def _extract_diff_verified_tsts(diff_text):
    """
    Parses a unified git diff over docs/tests/*.md and returns the set of base TST IDs that were
    added or modified to claim [Verified] in the diff (ATT-9515 post-cutover enforcement).
    """
    if not diff_text:
        return set()
    diff_verified = set()
    in_tst_doc = False
    heading_pat = re.compile(r"^\+\s*#{2,4}\s*(TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?)[^:\n]*:\s*([^\n]+)")
    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            rel = line[6:].strip()
            in_tst_doc = rel.startswith("docs/tests/") or rel == "docs/tests.md"
            continue
        if not in_tst_doc or not line.startswith("+") or line.startswith("+++"):
            continue
        m = heading_pat.match(line)
        if m:
            base_tid = m.group(1).split(".")[0]
            rest = m.group(2)
            if "[Verified]" in rest or "Verified" in rest:
                diff_verified.add(base_tid)
    return diff_verified


def _overlay_live_junit_onto_baseline(live_results, baseline_info):
    """
    Overlays live JUnit XML testcases ON TOP OF an archived method-granularity baseline (ATT-9515 Bounce 1).
    Live results take precedence per (classname, name) while preserving all non-overwritten baseline suites,
    so a partial local run (e.g. a single suite) never discards the weekly full-suite baseline.
    """
    live_cases = (live_results or {}).get("testcases", [])
    base_cases = (baseline_info or {}).get("testcases", []) if (baseline_info and baseline_info.get("has_method_granularity")) else []

    if not base_cases:
        return live_results or {"testcases": [], "summary": {}, "by_tst": {}}
    if not live_cases:
        return {
            "testcases": list(base_cases),
            "summary": dict((baseline_info or {}).get("summary", {})),
            "by_tst": {},
        }

    merged_by_key = {}
    for tc in base_cases:
        merged_by_key[(tc.get("classname", ""), tc.get("name", ""))] = tc
    for tc in live_cases:
        merged_by_key[(tc.get("classname", ""), tc.get("name", ""))] = tc

    merged_cases = list(merged_by_key.values())
    return {
        "testcases": merged_cases,
        "summary": {
            "total": len(merged_cases),
            "passed": sum(1 for c in merged_cases if c.get("status") == "PASS"),
            "failures": sum(1 for c in merged_cases if c.get("status") == "FAIL"),
            "errors": sum(1 for c in merged_cases if c.get("status") == "ERROR"),
            "skipped": sum(1 for c in merged_cases if c.get("status") == "SKIPPED"),
            "time": sum(float(c.get("time", 0.0) or 0.0) for c in merged_cases),
        },
        "by_tst": {},
    }


