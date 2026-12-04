#!/usr/bin/env python3
"""
Auto-archive older closed Schicht and Stage 6 Cold Review conversations via
Antigravity's local ConversationService Connect HTTP+JSON API (ATT-10062).

Safety invariants:
- Strictly uses ListConversations and UpdateConversation ({"annotations": {"archived": True}}).
- NEVER calls DeleteConversation.
- NEVER archives the calling conversation (ANTIGRAVITY_CONVERSATION_ID),
  non-idle conversations (runState != RUN_STATE_IDLE), pinned/starred chats,
  or unmatched interactive PO chats.
"""

from __future__ import annotations

import argparse
import datetime as dt
import http.client
import json
import os
import re
import sys
import urllib.error
import urllib.request
from typing import Any, Callable, Dict, Iterable, List, Optional, Sequence, Set, Tuple

DEFAULT_KEEP_SCHICHTEN = 3
DEFAULT_STAGE6_FALLBACK_HOURS = 24.0
DEFAULT_PAGE_SIZE = 20
DEFAULT_TIMEOUT_SECONDS = 30.0
MAX_PAGES = 100

ALLOWED_METHODS = frozenset({"ListConversations", "GetConversation", "UpdateConversation"})
API_ERRORS = (
    urllib.error.URLError,
    urllib.error.HTTPError,
    http.client.HTTPException,
    TimeoutError,
    OSError,
    json.JSONDecodeError,
)

SCHICHT_TITLE_RE = re.compile(r"^Schicht\s+\d{4}-\d{2}-\d{2}_0[123]_\w+")
STAGE6_TITLE_RE = re.compile(
    r"^(?:\[?\s*Stage\s*6\b|Cold\s+(?:Final\s+)?Review\b|Final\s+Review\s*\(Agent\)|"
    r"ATT-\d+[\s:_-]+(?:Stage\s*6|Cold\s+(?:Final\s+)?Review|Final\s+Review\s*\(Agent\))\b)",
    re.IGNORECASE,
)
MASTER_TITLE_RE = re.compile(
    r"^(?:\[?\s*Master\b|Schicht\s+Master\b|.*master\s*orchestrator\b|.*schichtbetrieb.*\bcoordinator\b|.*\bmain\s*coordinator\b)",
    re.IGNORECASE,
)

SCHICHT_TAGS = frozenset({"schicht", "schicht-coordinator"})
STAGE6_TAGS = frozenset({"stage6", "stage-6", "cold-review", "final-review-agent"})
MASTER_PROTECTED_TAGS = frozenset({"master", "master-orchestrator", "schicht-master"})

_MIN_UTC = dt.datetime.min.replace(tzinfo=dt.timezone.utc)


def parse_rfc3339(ts_str: Optional[str]) -> Optional[dt.datetime]:
    """Parse an RFC 3339 timestamp string into a UTC-aware datetime, or None."""
    if not ts_str or not isinstance(ts_str, str):
        return None
    raw = ts_str.strip()
    if not raw:
        return None
    if raw.endswith("Z"):
        raw = raw[:-1] + "+00:00"
    try:
        parsed = dt.datetime.fromisoformat(raw)
    except ValueError:
        return None
    if parsed.tzinfo is None:
        return parsed.replace(tzinfo=dt.timezone.utc)
    return parsed.astimezone(dt.timezone.utc)


def effective_title(conv: Dict[str, Any]) -> str:
    """Return annotations.title if non-empty, otherwise fall back to state.summary."""
    annotations = conv.get("annotations") or {}
    state = conv.get("state") or {}
    title = str(annotations.get("title") or "").strip()
    if title:
        return title
    return str(state.get("summary") or "").strip()


def collect_tags(conv: Dict[str, Any]) -> Set[str]:
    """Return lowercased union of metadata.tags and annotations.tags."""
    metadata = conv.get("metadata") or {}
    annotations = conv.get("annotations") or {}
    tags: Set[str] = set()
    for source in (metadata.get("tags"), annotations.get("tags")):
        if isinstance(source, (list, tuple, set)):
            for item in source:
                text = str(item or "").strip().lower()
                if text:
                    tags.add(text)
    return tags


def is_top_level_conversation(conv: Dict[str, Any]) -> bool:
    """Return True if the conversation has no parentConversationId."""
    metadata = conv.get("metadata") or {}
    return not str(metadata.get("parentConversationId") or "").strip()


def classify_conversation(conv: Dict[str, Any]) -> Optional[str]:
    """
    Classify a conversation strictly by allowlist patterns/tags into:
    - "schicht": Top-level Schicht Coordinator conversation
    - "stage6": Stage 6 / Cold Final Review conversation
    - None: Protected or unmatched (e.g., Master Orchestrator, interactive PO chats)
    """
    title = effective_title(conv)
    tags = collect_tags(conv)

    if (title and MASTER_TITLE_RE.match(title)) or (tags & MASTER_PROTECTED_TAGS):
        return None

    if title and STAGE6_TITLE_RE.match(title):
        return "stage6"
    if tags & STAGE6_TAGS:
        return "stage6"

    if is_top_level_conversation(conv):
        if title and SCHICHT_TITLE_RE.match(title):
            return "schicht"
        if tags & SCHICHT_TAGS:
            return "schicht"

    return None


def get_protection_reason(conv: Dict[str, Any], excluded_ids: Set[str]) -> Optional[str]:
    """Return protection reason if conversation must never be archived, else None."""
    conv_id = str(conv.get("id") or "").strip()
    if not conv_id:
        return "missing_id"
    if conv_id in excluded_ids:
        return "excluded_self_or_master"

    annotations = conv.get("annotations") or {}
    if annotations.get("archived") is True:
        return "already_archived"
    if annotations.get("pinned") is True:
        return "pinned"
    if annotations.get("starred") is True:
        return "starred"

    state = conv.get("state") or {}
    run_state = str(state.get("runState") or "").strip()
    if run_state != "RUN_STATE_IDLE":
        return f"non_idle:{run_state or 'UNKNOWN'}"

    return None


def _conversation_recency_dt(conv: Dict[str, Any]) -> Optional[dt.datetime]:
    state = conv.get("state") or {}
    metadata = conv.get("metadata") or {}
    return parse_rfc3339(state.get("updateTime")) or parse_rfc3339(metadata.get("createTime"))


def _conversation_start_dt(conv: Dict[str, Any]) -> Optional[dt.datetime]:
    metadata = conv.get("metadata") or {}
    state = conv.get("state") or {}
    return parse_rfc3339(metadata.get("createTime")) or parse_rfc3339(state.get("updateTime"))


def _recency_sort_key(conv: Dict[str, Any]) -> Tuple[dt.datetime, dt.datetime, str]:
    state = conv.get("state") or {}
    metadata = conv.get("metadata") or {}
    upd = parse_rfc3339(state.get("updateTime"))
    crt = parse_rfc3339(metadata.get("createTime"))
    primary = upd or crt or _MIN_UTC
    secondary = crt or upd or _MIN_UTC
    return (primary, secondary, str(conv.get("id") or ""))


class ConversationServiceClient:
    """Minimal Connect HTTP+JSON client for Antigravity ConversationService."""

    def __init__(
        self,
        ls_address: str,
        csrf_token: str,
        timeout: float = DEFAULT_TIMEOUT_SECONDS,
        urlopen_fn: Optional[Callable[..., Any]] = None,
    ) -> None:
        self.ls_address = ls_address.strip().rstrip("/")
        self.csrf_token = csrf_token.strip()
        self.timeout = timeout
        self._urlopen = urlopen_fn or urllib.request.urlopen

    def call(self, method: str, payload: Dict[str, Any]) -> Dict[str, Any]:
        if method not in ALLOWED_METHODS:
            raise ValueError(f"Forbidden ConversationService method: {method}")
        base_url = self.ls_address if self.ls_address.startswith(("http://", "https://")) else f"http://{self.ls_address}"
        url = f"{base_url}/product.v1.ConversationService/{method}"
        body = json.dumps(payload).encode("utf-8")
        req = urllib.request.Request(
            url,
            data=body,
            method="POST",
            headers={
                "Content-Type": "application/json",
                "Connect-Protocol-Version": "1",
                "x-antigravity-csrf-token": self.csrf_token,
            },
        )
        with self._urlopen(req, timeout=self.timeout) as resp:
            raw = resp.read()
        if isinstance(raw, bytes):
            raw = raw.decode("utf-8")
        return json.loads(raw) if raw else {}

    def list_conversations_paged(
        self,
        *,
        include_archived: bool = False,
        page_size: int = DEFAULT_PAGE_SIZE,
        max_pages: int = MAX_PAGES,
        project_id: Optional[str] = None,
        raise_on_partial: bool = False,
    ) -> Tuple[List[Dict[str, Any]], bool, Optional[str]]:
        if page_size < 1:
            raise ValueError("page_size must be >= 1")
        if max_pages < 1:
            raise ValueError("max_pages must be >= 1")

        conversations: List[Dict[str, Any]] = []
        seen_tokens: Set[str] = set()
        page_token: Optional[str] = None
        partial_pagination = False
        pagination_warning: Optional[str] = None

        for page_idx in range(max_pages):
            payload: Dict[str, Any] = {
                "pageSize": page_size,
                "includeArchived": include_archived,
            }
            if project_id:
                payload["projectId"] = project_id
            if page_token:
                payload["pageToken"] = page_token

            try:
                data = self.call("ListConversations", payload)
            except API_ERRORS as exc:
                if page_idx == 0 or raise_on_partial:
                    raise
                if hasattr(exc, "close"):
                    try:
                        exc.close()
                    except Exception:
                        pass
                partial_pagination = True
                pagination_warning = (
                    f"Partial pagination: stopped on page {page_idx} after collecting "
                    f"{len(conversations)} conversation(s): {exc}"
                )
                print(f"WARNING: {pagination_warning}", file=sys.stderr)
                break

            batch = data.get("conversations") or []
            if isinstance(batch, list):
                conversations.extend(batch)

            next_token = str(data.get("nextPageToken") or "").strip()
            if not next_token or next_token in seen_tokens:
                break
            seen_tokens.add(next_token)
            page_token = next_token

        return conversations, partial_pagination, pagination_warning

    def list_conversations(
        self,
        *,
        include_archived: bool = False,
        page_size: int = DEFAULT_PAGE_SIZE,
        max_pages: int = MAX_PAGES,
        project_id: Optional[str] = None,
        raise_on_partial: bool = False,
    ) -> List[Dict[str, Any]]:
        conversations, _, _ = self.list_conversations_paged(
            include_archived=include_archived,
            page_size=page_size,
            max_pages=max_pages,
            project_id=project_id,
            raise_on_partial=raise_on_partial,
        )
        return conversations

    def archive_conversation(self, conversation_id: str) -> Dict[str, Any]:
        return self.call(
            "UpdateConversation",
            {
                "conversationId": conversation_id,
                "annotations": {"archived": True},
            },
        )


def plan_archives(
    conversations: Sequence[Dict[str, Any]],
    *,
    excluded_ids: Optional[Iterable[str]] = None,
    keep_schichten: int = DEFAULT_KEEP_SCHICHTEN,
    stage6_fallback_hours: float = DEFAULT_STAGE6_FALLBACK_HOURS,
    now: Optional[dt.datetime] = None,
) -> Dict[str, Any]:
    """
    Compute which conversations should be archived vs. kept visible without mutating state.
    """
    if keep_schichten < 0:
        raise ValueError("keep_schichten must be >= 0")

    excluded: Set[str] = {str(cid).strip() for cid in (excluded_ids or ()) if str(cid or "").strip()}
    schicht_visible: List[Dict[str, Any]] = []
    stage6_visible: List[Dict[str, Any]] = []
    skipped: List[Dict[str, Any]] = []

    for conv in conversations:
        annotations = conv.get("annotations") or {}
        if annotations.get("archived") is True:
            skipped.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": classify_conversation(conv),
                    "reason": "already_archived",
                }
            )
            continue

        category = classify_conversation(conv)
        if category == "schicht":
            schicht_visible.append(conv)
        elif category == "stage6":
            stage6_visible.append(conv)
        else:
            skipped.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": None,
                    "reason": "unmatched_or_protected",
                }
            )

    schicht_visible.sort(key=_recency_sort_key, reverse=True)
    kept_schichten = schicht_visible[:keep_schichten]
    older_schichten = schicht_visible[keep_schichten:]

    to_archive: List[Dict[str, Any]] = []
    kept: List[Dict[str, Any]] = []

    for conv in kept_schichten:
        kept.append(
            {
                "id": conv.get("id"),
                "title": effective_title(conv),
                "category": "schicht",
                "reason": f"within_last_{keep_schichten}_schichten",
            }
        )

    for conv in older_schichten:
        prot = get_protection_reason(conv, excluded)
        if prot:
            kept.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "schicht",
                    "reason": prot,
                }
            )
        else:
            to_archive.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "schicht",
                    "reason": f"older_than_last_{keep_schichten}_schichten",
                }
            )

    if keep_schichten > 0 and len(kept_schichten) >= keep_schichten:
        kept_starts = [t for t in (_conversation_start_dt(c) for c in kept_schichten) if t is not None]
        if kept_starts:
            stage6_cutoff = min(kept_starts)
            cutoff_source = f"oldest_kept_schicht_start({stage6_cutoff.isoformat()})"
        else:
            now_utc = now or dt.datetime.now(dt.timezone.utc)
            stage6_cutoff = now_utc - dt.timedelta(hours=stage6_fallback_hours)
            cutoff_source = f"fallback_hours({stage6_fallback_hours}h)"
    else:
        now_utc = now or dt.datetime.now(dt.timezone.utc)
        stage6_cutoff = now_utc - dt.timedelta(hours=stage6_fallback_hours)
        cutoff_source = f"fallback_hours({stage6_fallback_hours}h)"

    for conv in stage6_visible:
        prot = get_protection_reason(conv, excluded)
        if prot:
            kept.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "stage6",
                    "reason": prot,
                }
            )
            continue

        conv_dt = _conversation_recency_dt(conv)
        if conv_dt is None:
            kept.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "stage6",
                    "reason": "missing_timestamp",
                }
            )
        elif conv_dt < stage6_cutoff:
            to_archive.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "stage6",
                    "reason": "older_than_retention_window",
                }
            )
        else:
            kept.append(
                {
                    "id": conv.get("id"),
                    "title": effective_title(conv),
                    "category": "stage6",
                    "reason": "within_retention_window",
                }
            )

    return {
        "keep_schichten": keep_schichten,
        "stage6_cutoff": stage6_cutoff.isoformat(),
        "stage6_cutoff_source": cutoff_source,
        "to_archive": to_archive,
        "kept": kept,
        "skipped": skipped,
    }


def execute_archive_plan(
    client: ConversationServiceClient,
    *,
    excluded_ids: Optional[Iterable[str]] = None,
    keep_schichten: int = DEFAULT_KEEP_SCHICHTEN,
    stage6_fallback_hours: float = DEFAULT_STAGE6_FALLBACK_HOURS,
    page_size: int = DEFAULT_PAGE_SIZE,
    max_pages: int = MAX_PAGES,
    project_id: Optional[str] = None,
    dry_run: bool = False,
    strict: bool = False,
    now: Optional[dt.datetime] = None,
) -> Dict[str, Any]:
    """List conversations, plan archive actions, and archive eligible chats unless dry_run=True."""
    conversations, partial_pagination, pagination_warning = client.list_conversations_paged(
        include_archived=False,
        page_size=page_size,
        max_pages=max_pages,
        project_id=project_id,
        raise_on_partial=strict,
    )
    plan = plan_archives(
        conversations,
        excluded_ids=excluded_ids,
        keep_schichten=keep_schichten,
        stage6_fallback_hours=stage6_fallback_hours,
        now=now,
    )

    archived: List[Dict[str, Any]] = []
    errors: List[Dict[str, Any]] = []

    if not dry_run:
        for entry in plan["to_archive"]:
            conv_id = str(entry["id"])
            try:
                client.archive_conversation(conv_id)
                archived.append(entry)
            except API_ERRORS as exc:
                errors.append({"id": conv_id, "title": entry.get("title"), "error": str(exc)})
                if hasattr(exc, "close"):
                    try:
                        exc.close()
                    except Exception:
                        pass

    if dry_run:
        status = "dry_run"
    elif errors:
        status = "partial_error"
    elif partial_pagination:
        status = "partial_pagination"
    else:
        status = "ok"

    return {
        "status": status,
        "dry_run": dry_run,
        "partial_pagination": partial_pagination,
        "pagination_warning": pagination_warning,
        "scanned_count": len(conversations),
        "archived_count": len(archived),
        "planned_archive_count": len(plan["to_archive"]),
        "archived": archived if not dry_run else [],
        "to_archive": plan["to_archive"],
        "kept": plan["kept"],
        "skipped": plan["skipped"],
        "errors": errors,
        "stage6_cutoff": plan["stage6_cutoff"],
        "stage6_cutoff_source": plan["stage6_cutoff_source"],
    }


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Auto-archive older closed Schicht and idle Stage 6 review chats via ConversationService."
    )
    parser.add_argument(
        "--keep-schichten",
        type=int,
        default=DEFAULT_KEEP_SCHICHTEN,
        help=f"Number of most recent Schicht conversations to keep visible (default: {DEFAULT_KEEP_SCHICHTEN}).",
    )
    parser.add_argument(
        "--stage6-fallback-hours",
        type=float,
        default=DEFAULT_STAGE6_FALLBACK_HOURS,
        help=f"Fallback age threshold in hours for Stage 6 chats when < keep-schichten exist (default: {DEFAULT_STAGE6_FALLBACK_HOURS}).",
    )
    parser.add_argument(
        "--page-size",
        type=int,
        default=DEFAULT_PAGE_SIZE,
        help=f"ListConversations pageSize per request (default: {DEFAULT_PAGE_SIZE}).",
    )
    parser.add_argument(
        "--max-pages",
        type=int,
        default=MAX_PAGES,
        help=f"Maximum ListConversations pages to scan (default: {MAX_PAGES}).",
    )
    parser.add_argument(
        "--project-id",
        default=None,
        help="Optional Antigravity projectId filter for ListConversations.",
    )
    parser.add_argument(
        "--exclude-id",
        action="append",
        default=[],
        help="Conversation ID to exclude (merged with ANTIGRAVITY_CONVERSATION_ID).",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Report which conversations would be kept vs. archived without modifying anything.",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Exit non-zero if ConversationService env vars are missing or an API/pagination error occurs.",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=DEFAULT_TIMEOUT_SECONDS,
        help=f"HTTP request timeout in seconds (default: {DEFAULT_TIMEOUT_SECONDS}).",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Emit structured JSON summary.",
    )
    return parser


def _print_summary(result: Dict[str, Any]) -> None:
    mode = "DRY-RUN" if result.get("dry_run") else "ARCHIVE"
    partial_tag = " partial_pagination=true" if result.get("partial_pagination") else ""
    print(
        f"[{mode}] scanned={result.get('scanned_count', 0)} "
        f"planned={result.get('planned_archive_count', 0)} "
        f"archived={result.get('archived_count', 0)} "
        f"kept={len(result.get('kept', []))} "
        f"skipped={len(result.get('skipped', []))}"
        f"{partial_tag} "
        f"(stage6_cutoff={result.get('stage6_cutoff_source')})"
    )
    if result.get("pagination_warning"):
        print(f"  WARNING: {result['pagination_warning']}", file=sys.stderr)
    for item in result.get("to_archive", []):
        verb = "WOULD_ARCHIVE" if result.get("dry_run") else "ARCHIVE"
        print(f"  {verb}: [{item['category']}] {item['id']} ({item['title']!r}) — {item['reason']}")
    for item in result.get("kept", []):
        print(f"  KEEP: [{item['category']}] {item['id']} ({item['title']!r}) — {item['reason']}")
    for err in result.get("errors", []):
        print(f"  ERROR: {err['id']} ({err.get('title')!r}) — {err['error']}", file=sys.stderr)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _build_parser().parse_args(argv)
    if args.keep_schichten < 0:
        print("Error: --keep-schichten must be >= 0.", file=sys.stderr)
        return 2
    if args.page_size < 1:
        print("Error: --page-size must be >= 1.", file=sys.stderr)
        return 2
    if args.max_pages < 1:
        print("Error: --max-pages must be >= 1.", file=sys.stderr)
        return 2

    ls_address = os.environ.get("ANTIGRAVITY_LS_ADDRESS", "").strip()
    csrf_token = os.environ.get("ANTIGRAVITY_CSRF_TOKEN", "").strip()
    if not ls_address or not csrf_token:
        msg = "SKIP: ANTIGRAVITY_LS_ADDRESS or ANTIGRAVITY_CSRF_TOKEN not set; skipping conversation archive."
        if args.json:
            print(json.dumps({"status": "skipped_missing_env", "message": msg}, indent=2))
        else:
            print(msg, file=sys.stderr)
        return 1 if args.strict else 0

    excluded_ids: List[str] = list(args.exclude_id or [])
    caller_id = os.environ.get("ANTIGRAVITY_CONVERSATION_ID", "").strip()
    if caller_id:
        excluded_ids.append(caller_id)

    client = ConversationServiceClient(ls_address=ls_address, csrf_token=csrf_token, timeout=args.timeout)
    try:
        result = execute_archive_plan(
            client,
            excluded_ids=excluded_ids,
            keep_schichten=args.keep_schichten,
            stage6_fallback_hours=args.stage6_fallback_hours,
            page_size=args.page_size,
            max_pages=args.max_pages,
            project_id=args.project_id,
            dry_run=args.dry_run,
            strict=args.strict,
        )
    except API_ERRORS + (ValueError,) as exc:
        msg = f"WARNING: ConversationService auto-archive failed: {exc}"
        if args.json:
            print(json.dumps({"status": "error", "error": str(exc)}, indent=2))
        else:
            print(msg, file=sys.stderr)
        return 1 if args.strict else 0

    if args.json:
        print(json.dumps(result, indent=2, sort_keys=True))
    else:
        _print_summary(result)

    if result.get("errors") and args.strict:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
