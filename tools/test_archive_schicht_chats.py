#!/usr/bin/env python3
"""Offline unit tests for tools/archive_schicht_chats.py (ATT-10062)."""

from __future__ import annotations

import datetime as dt
import http.client
import io
import json
import os
import sys
import unittest
import urllib.error
from unittest.mock import patch

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import archive_schicht_chats as archiver  # noqa: E402
from verify_requirement_governance import tst  # noqa: E402


def _make_conv(
    conv_id: str,
    *,
    title: str = "",
    summary: str = "",
    run_state: str = "RUN_STATE_IDLE",
    create_time: str = "2026-12-01T05:00:00Z",
    update_time: str = "2026-12-01T15:00:00Z",
    pinned: bool = False,
    starred: bool = False,
    archived: bool = False,
    metadata_tags=None,
    annotation_tags=None,
    parent_id: str = "",
):
    return {
        "id": conv_id,
        "metadata": {
            "createTime": create_time,
            "parentConversationId": parent_id,
            "tags": list(metadata_tags or []),
        },
        "annotations": {
            "title": title,
            "archived": archived,
            "pinned": pinned,
            "starred": starred,
            "tags": list(annotation_tags or []),
        },
        "state": {
            "summary": summary,
            "runState": run_state,
            "updateTime": update_time,
        },
    }


class _FakeHTTPResponse:
    def __init__(self, payload: dict):
        self._body = json.dumps(payload).encode("utf-8")

    def read(self) -> bytes:
        return self._body

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        return False


class FakeConversationServer:
    """In-memory mock for ConversationService HTTP+JSON calls."""

    def __init__(
        self,
        pages,
        *,
        fail_update_ids=None,
        fail_delete_ids=None,
        page_errors=None,
        update_exception_factory=None,
        allow_delete: bool = False,
    ):
        self.pages = list(pages)
        self.fail_update_ids = set(fail_update_ids or ())
        self.fail_delete_ids = set(fail_delete_ids or ())
        self.page_errors = dict(page_errors or {})
        self.update_exception_factory = update_exception_factory
        self.allow_delete = bool(allow_delete)
        self.requests = []

    def urlopen(self, req, timeout=30.0):
        url = req.full_url
        method = url.rsplit("/", 1)[-1]
        headers = {k.lower(): v for k, v in req.header_items()}
        body = json.loads(req.data.decode("utf-8")) if req.data else {}
        self.requests.append(
            {
                "url": url,
                "method": method,
                "http_method": req.get_method(),
                "headers": headers,
                "body": body,
                "timeout": timeout,
            }
        )
        if method == "DeleteConversation":
            if not self.allow_delete:
                raise AssertionError("DeleteConversation MUST NEVER be called!")
            cid = body.get("conversationId")
            if cid in self.fail_delete_ids:
                raise urllib.error.HTTPError(url, 500, "Mock Delete Error", hdrs=None, fp=io.BytesIO(b"mock delete error"))
            return _FakeHTTPResponse({})
        if method == "ListConversations":
            token = body.get("pageToken")
            idx = int(token) if token is not None else 0
            if idx in self.page_errors:
                raise self.page_errors[idx]
            return _FakeHTTPResponse(self.pages[idx])
        if method == "UpdateConversation":
            cid = body.get("conversationId")
            if cid in self.fail_update_ids:
                if self.update_exception_factory is not None:
                    raise self.update_exception_factory(url, cid)
                raise urllib.error.HTTPError(url, 500, "Mock Error", hdrs=None, fp=io.BytesIO(b"mock error"))
            return _FakeHTTPResponse({"conversation": {"id": cid, "annotations": body.get("annotations")}})
        raise AssertionError(f"Unexpected method: {method}")


class TestArchiveSchichtChats(unittest.TestCase):
    def test_ac1_keeps_last_3_schicht_and_archives_older_3_over_paginated_http(self):
        """AC1: 6 idle Schicht chats -> 3 newest kept visible, 3 oldest archived via UpdateConversation."""
        schichten = [
            _make_conv(
                "s1",
                title="Schicht 2026-12-01_01_Früh",
                create_time="2026-12-01T04:00:00Z",
                update_time="2026-12-01T14:00:00Z",
            ),
            _make_conv(
                "s2",
                title="Schicht 2026-12-01_02_Spät",
                create_time="2026-12-01T14:00:00Z",
                update_time="2026-12-01T21:00:00Z",
            ),
            _make_conv(
                "s3",
                title="Schicht 2026-12-01_03_Nacht",
                create_time="2026-12-01T21:00:00Z",
                update_time="2026-12-02T04:00:00Z",
            ),
            _make_conv(
                "s4",
                title="Schicht 2026-12-02_01_Früh",
                create_time="2026-12-02T04:00:00Z",
                update_time="2026-12-02T14:00:00Z",
            ),
            _make_conv(
                "s5",
                title="Schicht 2026-12-02_02_Spät",
                create_time="2026-12-02T14:00:00Z",
                update_time="2026-12-02T21:00:00Z",
            ),
            _make_conv(
                "s6",
                title="",
                summary="Schicht 2026-12-02_03_Nacht",
                create_time="2026-12-02T21:00:00Z",
                update_time="2026-12-03T04:00:00Z",
            ),
        ]
        # Deliberately unsorted across 2 pages to verify pagination + recency sorting
        server = FakeConversationServer(
            pages=[
                {"conversations": [schichten[1], schichten[4], schichten[0]], "nextPageToken": "1"},
                {"conversations": [schichten[5], schichten[2], schichten[3]]},
            ]
        )
        client = archiver.ConversationServiceClient(
            ls_address="127.0.0.1:43210",
            csrf_token="secret-csrf-token",
            urlopen_fn=server.urlopen,
        )

        result = archiver.execute_archive_plan(client, excluded_ids={"master-conv"}, keep_schichten=3)

        self.assertEqual("ok", result["status"])
        self.assertEqual(6, result["scanned_count"])
        self.assertEqual(3, result["archived_count"])
        archived_ids = {item["id"] for item in result["archived"]}
        kept_ids = {item["id"] for item in result["kept"]}
        self.assertEqual({"s1", "s2", "s3"}, archived_ids)
        self.assertEqual({"s4", "s5", "s6"}, kept_ids)

        # Verify Connect HTTP+JSON contract & never DeleteConversation
        methods = [r["method"] for r in server.requests]
        self.assertEqual(["ListConversations", "ListConversations", "UpdateConversation", "UpdateConversation", "UpdateConversation"], methods)
        for req in server.requests:
            self.assertEqual("POST", req["http_method"])
            self.assertEqual("application/json", req["headers"]["content-type"])
            self.assertEqual("1", req["headers"]["connect-protocol-version"])
            self.assertEqual("secret-csrf-token", req["headers"]["x-antigravity-csrf-token"])
            self.assertNotIn("DeleteConversation", req["url"])
            if req["method"] == "UpdateConversation":
                self.assertEqual({"archived": True}, req["body"]["annotations"])

    def test_ac2_archives_older_idle_stage6_and_preserves_running_and_recent(self):
        """AC2: Idle Stage 6 chats older than 3rd newest Schicht start time are archived; running & recent kept."""
        convs = [
            _make_conv("s1", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T04:00:00Z", update_time="2026-12-02T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-02_02_Spät", create_time="2026-12-02T14:00:00Z", update_time="2026-12-02T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-02_03_Nacht", create_time="2026-12-02T21:00:00Z", update_time="2026-12-03T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-03_01_Früh", create_time="2026-12-03T04:00:00Z", update_time="2026-12-03T14:00:00Z"),
            # Kept Schicht window starts at s2.createTime = 2026-12-02T14:00:00Z
            _make_conv("st6-old-1", title="Stage 6 (Claude): ATT-9001", create_time="2026-12-02T08:00:00Z", update_time="2026-12-02T09:00:00Z"),
            _make_conv("st6-old-2", title="Cold Final Review: ATT-9002", create_time="2026-12-02T11:00:00Z", update_time="2026-12-02T13:59:59Z"),
            _make_conv("st6-old-3", title="ATT-9003: Stage 6 Cold Review", create_time="2026-12-01T10:00:00Z", update_time="2026-12-01T10:30:00Z"),
            _make_conv("st6-old-running", title="Stage 6 (Claude): ATT-9004", run_state="RUN_STATE_RUNNING", create_time="2026-12-02T06:00:00Z", update_time="2026-12-02T06:30:00Z"),
            _make_conv("st6-recent", title="Stage 6 (Claude): ATT-9010", create_time="2026-12-02T15:00:00Z", update_time="2026-12-02T16:00:00Z"),
            _make_conv("st6-tagged", title="Review ATT-9011", metadata_tags=["stage6"], create_time="2026-12-02T05:00:00Z", update_time="2026-12-02T05:30:00Z"),
        ]
        server = FakeConversationServer(pages=[{"conversations": convs}])
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server.urlopen)

        result = archiver.execute_archive_plan(client, excluded_ids=set(), keep_schichten=3)

        archived_ids = {item["id"] for item in result["archived"]}
        kept_reasons = {item["id"]: item["reason"] for item in result["kept"]}

        self.assertEqual({"s1", "st6-old-1", "st6-old-2", "st6-old-3", "st6-tagged"}, archived_ids)
        self.assertEqual("non_idle:RUN_STATE_RUNNING", kept_reasons["st6-old-running"])
        self.assertEqual("within_retention_window", kept_reasons["st6-recent"])

    def test_ac3_safety_guards_never_archive_protected_or_interactive_chats(self):
        """AC3: Master, pinned, starred, running, cancelling, child, and unmatched PO chats are never archived."""
        convs = [
            _make_conv("master-1", title="Schicht 2020-01-01_01_Früh", create_time="2020-01-01T05:00:00Z", update_time="2020-01-01T15:00:00Z"),
            _make_conv("master-2", title="Master Orchestrator", create_time="2020-01-01T05:00:00Z", update_time="2020-01-01T15:00:00Z"),
            _make_conv("pinned-s", title="Schicht 2026-11-01_01_Früh", pinned=True, create_time="2026-11-01T05:00:00Z", update_time="2026-11-01T15:00:00Z"),
            _make_conv("starred-st6", title="Stage 6 (Claude): ATT-100", starred=True, create_time="2026-11-01T05:00:00Z", update_time="2026-11-01T06:00:00Z"),
            _make_conv("running-s", title="Schicht 2026-11-02_01_Früh", run_state="RUN_STATE_RUNNING", create_time="2026-11-02T05:00:00Z", update_time="2026-11-02T15:00:00Z"),
            _make_conv("cancelling-st6", title="Final Review (Agent): ATT-101", run_state="RUN_STATE_CANCELLING", create_time="2026-11-02T05:00:00Z", update_time="2026-11-02T06:00:00Z"),
            _make_conv("child-s", title="Schicht 2026-11-03_01_Früh", parent_id="master-1", create_time="2026-11-03T05:00:00Z", update_time="2026-11-03T15:00:00Z"),
            _make_conv("po-1", title="PO Review Session KW49", create_time="2026-11-01T05:00:00Z", update_time="2026-11-01T06:00:00Z"),
            _make_conv("po-2", title="Discuss Stage 6 metrics with PO", create_time="2026-11-01T05:00:00Z", update_time="2026-11-01T06:00:00Z"),
            _make_conv("po-3", title="Notes on Schicht 2026-12-01_01_Früh", create_time="2026-11-01T05:00:00Z", update_time="2026-11-01T06:00:00Z"),
            # 3 newer Schichten to push older ones outside keep=3
            _make_conv("s-new-1", title="Schicht 2026-12-03_01_Früh", create_time="2026-12-03T04:00:00Z", update_time="2026-12-03T14:00:00Z"),
            _make_conv("s-new-2", title="Schicht 2026-12-03_02_Spät", create_time="2026-12-03T14:00:00Z", update_time="2026-12-03T21:00:00Z"),
            _make_conv("s-new-3", title="Schicht 2026-12-03_03_Nacht", create_time="2026-12-03T21:00:00Z", update_time="2026-12-04T04:00:00Z"),
        ]
        server = FakeConversationServer(pages=[{"conversations": convs}])
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server.urlopen)

        result = archiver.execute_archive_plan(client, excluded_ids={"master-1"}, keep_schichten=3)

        self.assertEqual(0, result["archived_count"])
        self.assertEqual([], result["archived"])
        self.assertEqual(["ListConversations"], [r["method"] for r in server.requests])

        kept_reasons = {item["id"]: item["reason"] for item in result["kept"]}
        self.assertEqual("excluded_self_or_master", kept_reasons["master-1"])
        self.assertEqual("pinned", kept_reasons["pinned-s"])
        self.assertEqual("starred", kept_reasons["starred-st6"])
        self.assertEqual("non_idle:RUN_STATE_RUNNING", kept_reasons["running-s"])
        self.assertEqual("non_idle:RUN_STATE_CANCELLING", kept_reasons["cancelling-st6"])

        skipped_ids = {item["id"] for item in result["skipped"]}
        self.assertTrue({"master-2", "child-s", "po-1", "po-2", "po-3"}.issubset(skipped_ids))

    def test_dry_run_makes_zero_update_calls_and_prints_plan(self):
        convs = [
            _make_conv("s1", title="Schicht 2026-12-01_01_Früh", create_time="2026-12-01T05:00:00Z", update_time="2026-12-01T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-01_02_Spät", create_time="2026-12-01T15:00:00Z", update_time="2026-12-01T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-01_03_Nacht", create_time="2026-12-01T22:00:00Z", update_time="2026-12-02T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T05:00:00Z", update_time="2026-12-02T14:00:00Z"),
        ]
        server = FakeConversationServer(pages=[{"conversations": convs}])

        with patch.dict(
            os.environ,
            {
                "ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210",
                "ANTIGRAVITY_CSRF_TOKEN": "tok",
                "ANTIGRAVITY_CONVERSATION_ID": "master-conv",
            },
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server.urlopen):
            stdout = io.StringIO()
            with patch("sys.stdout", stdout):
                rc = archiver.main(["--dry-run", "--json"])

        self.assertEqual(0, rc)
        payload = json.loads(stdout.getvalue())
        self.assertEqual("dry_run", payload["status"])
        self.assertTrue(payload["dry_run"])
        self.assertEqual(1, payload["planned_archive_count"])
        self.assertEqual(0, payload["archived_count"])
        self.assertEqual(["ListConversations"], [r["method"] for r in server.requests])

    def test_missing_env_vars_graceful_handling_best_effort_vs_strict(self):
        env_without_ls = {
            k: v
            for k, v in os.environ.items()
            if k not in ("ANTIGRAVITY_LS_ADDRESS", "ANTIGRAVITY_CSRF_TOKEN")
        }
        with patch.dict(os.environ, env_without_ls, clear=True):
            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc_best_effort = archiver.main([])
            self.assertEqual(0, rc_best_effort)
            self.assertIn("ANTIGRAVITY_LS_ADDRESS", stderr.getvalue())

            stderr_strict = io.StringIO()
            with patch("sys.stderr", stderr_strict):
                rc_strict = archiver.main(["--strict"])
            self.assertEqual(1, rc_strict)

    def test_stage6_fallback_hours_when_fewer_than_3_schichten_exist(self):
        now = dt.datetime(2026, 12, 4, 12, 0, 0, tzinfo=dt.timezone.utc)
        convs = [
            _make_conv("s1", title="Schicht 2026-12-04_01_Früh", create_time="2026-12-04T05:00:00Z", update_time="2026-12-04T11:50:00Z"),
            _make_conv("st6-old", title="Stage 6 (Claude): ATT-500", create_time="2026-12-02T10:00:00Z", update_time="2026-12-02T11:00:00Z"),
            _make_conv("st6-fresh", title="Stage 6 (Claude): ATT-501", create_time="2026-12-04T06:00:00Z", update_time="2026-12-04T07:00:00Z"),
        ]
        plan = archiver.plan_archives(convs, keep_schichten=3, stage6_fallback_hours=24.0, now=now)
        self.assertEqual(["st6-old"], [item["id"] for item in plan["to_archive"]])
        kept_ids = {item["id"] for item in plan["kept"]}
        self.assertEqual({"s1", "st6-fresh"}, kept_ids)

    def test_delete_conversation_is_explicitly_blocked(self):
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok")
        with self.assertRaises(ValueError):
            client.call("DeleteConversation", {"conversationId": "s1"})

    def test_partial_update_error_reports_without_crashing_best_effort(self):
        convs = [
            _make_conv("s1", title="Schicht 2026-12-01_01_Früh", create_time="2026-12-01T05:00:00Z", update_time="2026-12-01T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-01_02_Spät", create_time="2026-12-01T15:00:00Z", update_time="2026-12-01T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-01_03_Nacht", create_time="2026-12-01T22:00:00Z", update_time="2026-12-02T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T05:00:00Z", update_time="2026-12-02T14:00:00Z"),
            _make_conv("s5", title="Schicht 2026-12-02_02_Spät", create_time="2026-12-02T15:00:00Z", update_time="2026-12-02T21:00:00Z"),
        ]
        server = FakeConversationServer(pages=[{"conversations": convs}], fail_update_ids={"s1"})
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server.urlopen)
        res = archiver.execute_archive_plan(client, keep_schichten=3)
        self.assertEqual("partial_error", res["status"])
        self.assertEqual(["s2"], [x["id"] for x in res["archived"]])
        self.assertEqual(["s1"], [x["id"] for x in res["errors"]])

    def test_schicht_orchestrator_skill_wires_archiver(self):
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "schicht-orchestrator", "SKILL.md")
        with open(skill_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        self.assertIn("archive_schicht_chats.py", content)
        self.assertIn("--keep-schichten 3", content)

    def test_defaults_and_page_size_cli_flag(self):
        self.assertEqual(20, archiver.DEFAULT_PAGE_SIZE)
        self.assertEqual(30.0, archiver.DEFAULT_TIMEOUT_SECONDS)

        server = FakeConversationServer(pages=[{"conversations": []}])
        with patch.dict(
            os.environ,
            {
                "ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210",
                "ANTIGRAVITY_CSRF_TOKEN": "tok",
            },
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server.urlopen):
            stdout = io.StringIO()
            with patch("sys.stdout", stdout):
                rc_default = archiver.main(["--dry-run", "--json"])
            self.assertEqual(0, rc_default)
            self.assertEqual(20, server.requests[-1]["body"]["pageSize"])
            self.assertEqual(30.0, server.requests[-1]["timeout"])

            stdout2 = io.StringIO()
            with patch("sys.stdout", stdout2):
                rc_custom = archiver.main(["--dry-run", "--page-size", "15", "--max-pages", "5", "--json"])
            self.assertEqual(0, rc_custom)
            self.assertEqual(15, server.requests[-1]["body"]["pageSize"])

        stderr = io.StringIO()
        with patch("sys.stderr", stderr):
            rc_invalid = archiver.main(["--page-size", "0"])
        self.assertEqual(2, rc_invalid)

    def test_partial_pagination_preserves_earlier_pages_on_timeout_best_effort_vs_strict(self):
        schichten = [
            _make_conv("s1", title="Schicht 2026-12-01_01_Früh", create_time="2026-12-01T04:00:00Z", update_time="2026-12-01T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-01_02_Spät", create_time="2026-12-01T14:00:00Z", update_time="2026-12-01T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-01_03_Nacht", create_time="2026-12-01T21:00:00Z", update_time="2026-12-02T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T04:00:00Z", update_time="2026-12-02T14:00:00Z"),
            _make_conv("s5", title="Schicht 2026-12-02_02_Spät", create_time="2026-12-02T14:00:00Z", update_time="2026-12-02T21:00:00Z"),
        ]
        # Page 0 and Page 1 succeed; Page 2 times out!
        server = FakeConversationServer(
            pages=[
                {"conversations": [schichten[4], schichten[3]], "nextPageToken": "1"},
                {"conversations": [schichten[2], schichten[1], schichten[0]], "nextPageToken": "2"},
            ],
            page_errors={2: TimeoutError("timed out on page 2")},
        )
        with patch.dict(
            os.environ,
            {"ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210", "ANTIGRAVITY_CSRF_TOKEN": "tok"},
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server.urlopen):
            stdout = io.StringIO()
            stderr = io.StringIO()
            with patch("sys.stdout", stdout), patch("sys.stderr", stderr):
                rc = archiver.main(["--json"])
            self.assertEqual(0, rc)
            payload = json.loads(stdout.getvalue())
            self.assertEqual("partial_pagination", payload["status"])
            self.assertTrue(payload["partial_pagination"])
            self.assertIn("Partial pagination", payload["pagination_warning"])
            self.assertEqual(5, payload["scanned_count"])
            self.assertEqual({"s1", "s2"}, {item["id"] for item in payload["archived"]})

            # Strict mode must fail on partial pagination error
            stderr_strict = io.StringIO()
            with patch("sys.stderr", stderr_strict):
                rc_strict = archiver.main(["--strict"])
            self.assertEqual(1, rc_strict)

    def test_page_zero_timeout_fails_cleanly(self):
        server = FakeConversationServer(pages=[], page_errors={0: TimeoutError("timed out on page 0")})
        with patch.dict(
            os.environ,
            {"ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210", "ANTIGRAVITY_CSRF_TOKEN": "tok"},
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server.urlopen):
            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc_best_effort = archiver.main([])
            self.assertEqual(0, rc_best_effort)
            self.assertIn("timed out on page 0", stderr.getvalue())

            stderr_strict = io.StringIO()
            with patch("sys.stderr", stderr_strict):
                rc_strict = archiver.main(["--strict"])
            self.assertEqual(1, rc_strict)

    def test_http_client_exception_handled_cleanly_in_list_and_update(self):
        # 1. http.client.RemoteDisconnected during UpdateConversation
        convs = [
            _make_conv("s1", title="Schicht 2026-12-01_01_Früh", create_time="2026-12-01T05:00:00Z", update_time="2026-12-01T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-01_02_Spät", create_time="2026-12-01T15:00:00Z", update_time="2026-12-01T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-01_03_Nacht", create_time="2026-12-01T22:00:00Z", update_time="2026-12-02T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T05:00:00Z", update_time="2026-12-02T14:00:00Z"),
        ]
        server = FakeConversationServer(
            pages=[{"conversations": convs}],
            fail_update_ids={"s1"},
            update_exception_factory=lambda _u, _c: http.client.RemoteDisconnected("Remote end closed connection"),
        )
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server.urlopen)
        res = archiver.execute_archive_plan(client, keep_schichten=3)
        self.assertEqual("partial_error", res["status"])
        self.assertEqual(["s1"], [e["id"] for e in res["errors"]])

        # 2. http.client.IncompleteRead on page > 0 preserves page 0
        server2 = FakeConversationServer(
            pages=[{"conversations": convs, "nextPageToken": "1"}],
            page_errors={1: http.client.IncompleteRead(b"partial")},
        )
        client2 = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server2.urlopen)
        stderr = io.StringIO()
        with patch("sys.stderr", stderr):
            res2 = archiver.execute_archive_plan(client2, keep_schichten=3, dry_run=True)
        self.assertEqual("dry_run", res2["status"])
        self.assertTrue(res2["partial_pagination"])
        self.assertEqual(["s1"], [x["id"] for x in res2["to_archive"]])

    def test_schichtbetrieb_main_coordinator_title_is_protected(self):
        convs = [
            _make_conv("live-master", title="Schichtbetrieb main coordinator", create_time="2020-01-01T00:00:00Z", update_time="2020-01-01T01:00:00Z"),
            _make_conv("alt-master", title="aTrainingTracker Master Orchestrator", create_time="2020-01-01T00:00:00Z", update_time="2020-01-01T01:00:00Z"),
            _make_conv("s1", title="Schicht 2026-12-01_01_Früh", create_time="2026-12-01T05:00:00Z", update_time="2026-12-01T14:00:00Z"),
            _make_conv("s2", title="Schicht 2026-12-01_02_Spät", create_time="2026-12-01T15:00:00Z", update_time="2026-12-01T21:00:00Z"),
            _make_conv("s3", title="Schicht 2026-12-01_03_Nacht", create_time="2026-12-01T22:00:00Z", update_time="2026-12-02T04:00:00Z"),
            _make_conv("s4", title="Schicht 2026-12-02_01_Früh", create_time="2026-12-02T05:00:00Z", update_time="2026-12-02T14:00:00Z"),
        ]
        plan = archiver.plan_archives(convs, keep_schichten=3)
        self.assertIsNone(archiver.classify_conversation(convs[0]))
        self.assertIsNone(archiver.classify_conversation(convs[1]))
        self.assertEqual(["s1"], [item["id"] for item in plan["to_archive"]])
        skipped_ids = {item["id"] for item in plan["skipped"]}
        self.assertIn("live-master", skipped_ids)
        self.assertIn("alt-master", skipped_ids)

    @tst("TST-PRO-150.4")
    def test_ac6_default_mode_never_calls_delete_and_opt_in_enforces_safety_invariants(self):
        now = dt.datetime(2026, 12, 15, 12, 0, 0, tzinfo=dt.timezone.utc)
        old_ts = "2026-11-25T10:00:00Z"  # 20 days old
        recent_ts = "2026-12-05T10:00:00Z"  # 10 days old

        convs = [
            # Eligible for pruning (archived, idle, top-level schicht/stage6, > 14d old)
            _make_conv("old-arch-s", title="Schicht 2026-11-20_01_Früh", archived=True, create_time="2026-11-20T05:00:00Z", update_time=old_ts),
            _make_conv("old-arch-st6", title="Stage 6 (Claude): ATT-8001", archived=True, create_time="2026-11-20T06:00:00Z", update_time=old_ts),
            # Child owned by pruned parent -> eligible
            _make_conv("old-arch-child", title="Subagent helper", parent_id="old-arch-s", archived=True, create_time="2026-11-20T06:00:00Z", update_time=old_ts),
            # Protected / ineligible cases:
            _make_conv("recent-arch-s", title="Schicht 2026-12-05_01_Früh", archived=True, create_time="2026-12-05T05:00:00Z", update_time=recent_ts),
            _make_conv("unarchived-s", title="Schicht 2026-11-19_01_Früh", archived=False, create_time="2026-11-19T05:00:00Z", update_time=old_ts),
            _make_conv("pinned-arch-s", title="Schicht 2026-11-18_01_Früh", archived=True, pinned=True, create_time="2026-11-18T05:00:00Z", update_time=old_ts),
            _make_conv("starred-arch-st6", title="Stage 6 (Claude): ATT-8002", archived=True, starred=True, create_time="2026-11-18T05:00:00Z", update_time=old_ts),
            _make_conv("running-arch-s", title="Schicht 2026-11-17_01_Früh", archived=True, run_state="RUN_STATE_RUNNING", create_time="2026-11-17T05:00:00Z", update_time=old_ts),
            _make_conv("master-arch", title="Master Orchestrator", archived=True, create_time="2026-11-15T05:00:00Z", update_time=old_ts),
            _make_conv("caller-arch-s", title="Schicht 2026-11-16_01_Früh", archived=True, create_time="2026-11-16T05:00:00Z", update_time=old_ts),
            _make_conv("po-arch", title="PO Review KW46", archived=True, create_time="2026-11-15T05:00:00Z", update_time=old_ts),
            _make_conv("child-of-kept", title="Stage 6 child", parent_id="recent-arch-s", archived=True, create_time="2026-11-20T06:00:00Z", update_time=old_ts),
            _make_conv("missing-upd-s", title="Schicht 2026-11-14_01_Früh", archived=True, create_time="2026-11-14T05:00:00Z", update_time=""),
        ]

        # 1. Default mode (no flag): DeleteConversation MUST NOT be called
        server_default = FakeConversationServer(pages=[{"conversations": convs}], allow_delete=False)
        with patch.dict(
            os.environ,
            {
                "ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210",
                "ANTIGRAVITY_CSRF_TOKEN": "tok",
                "ANTIGRAVITY_CONVERSATION_ID": "caller-arch-s",
            },
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server_default.urlopen):
            stdout = io.StringIO()
            with patch("sys.stdout", stdout):
                rc = archiver.main(["--json"])
        self.assertEqual(0, rc)
        self.assertFalse(any(r["method"] == "DeleteConversation" for r in server_default.requests))

        # 2. Invalid N < 1 rejected
        stderr_bad = io.StringIO()
        with patch("sys.stderr", stderr_bad):
            self.assertEqual(2, archiver.main(["--prune-archived-older-than-days", "0"]))
            self.assertEqual(2, archiver.main(["--prune-archived-older-than-days", "-3"]))
        with self.assertRaises(ValueError):
            archiver.plan_prunes(convs, older_than_days=0, now=now)

        # 3. Dry-run reports candidates without DeleteConversation or UpdateConversation
        server_dry = FakeConversationServer(pages=[{"conversations": convs}], allow_delete=False)
        client_dry = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server_dry.urlopen, allow_delete=False)
        dry_res = archiver.execute_archive_plan(
            client_dry,
            excluded_ids={"caller-arch-s"},
            keep_schichten=3,
            dry_run=True,
            now=now,
            prune_archived_older_than_days=14,
        )
        self.assertEqual("dry_run", dry_res["status"])
        self.assertEqual(3, dry_res["planned_prune_count"])
        self.assertEqual(0, dry_res["pruned_count"])
        self.assertEqual({"old-arch-s", "old-arch-st6", "old-arch-child"}, {x["id"] for x in dry_res["to_prune"]})
        self.assertEqual(["ListConversations"], [r["method"] for r in server_dry.requests])

        # 4. Opt-in execution deletes ONLY eligible archived idle allowlisted chats > 14 days
        server_prune = FakeConversationServer(pages=[{"conversations": convs}], allow_delete=True)
        client_prune = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server_prune.urlopen, allow_delete=True)
        res = archiver.execute_archive_plan(
            client_prune,
            excluded_ids={"caller-arch-s"},
            keep_schichten=3,
            dry_run=False,
            now=now,
            prune_archived_older_than_days=14,
        )
        self.assertEqual("ok", res["status"])
        self.assertEqual(3, res["pruned_count"])
        self.assertEqual({"old-arch-s", "old-arch-st6", "old-arch-child"}, {x["id"] for x in res["pruned"]})
        deleted_ids = {
            r["body"]["conversationId"]
            for r in server_prune.requests
            if r["method"] == "DeleteConversation"
        }
        self.assertEqual({"old-arch-s", "old-arch-st6", "old-arch-child"}, deleted_ids)

    @tst("TST-PRO-150.4")
    def test_opt_in_prune_unreachable_and_partial_delete_error_handling(self):
        now = dt.datetime(2026, 12, 15, 12, 0, 0, tzinfo=dt.timezone.utc)
        convs = [
            _make_conv("old-1", title="Schicht 2026-11-20_01_Früh", archived=True, update_time="2026-11-25T10:00:00Z"),
            _make_conv("old-2", title="Stage 6 (Claude): ATT-8009", archived=True, update_time="2026-11-25T10:00:00Z"),
        ]
        server = FakeConversationServer(pages=[{"conversations": convs}], fail_delete_ids={"old-1"}, allow_delete=True)
        client = archiver.ConversationServiceClient("127.0.0.1:43210", "tok", urlopen_fn=server.urlopen, allow_delete=True)
        res = archiver.execute_archive_plan(
            client,
            keep_schichten=3,
            now=now,
            prune_archived_older_than_days=14,
        )
        self.assertEqual("partial_error", res["status"])
        self.assertEqual(["old-2"], [x["id"] for x in res["pruned"]])
        self.assertEqual(["old-1"], [x["id"] for x in res["prune_errors"]])

        # Unreachable ConversationService under --prune-archived-older-than-days stays best-effort exit 0
        server_down = FakeConversationServer(pages=[], page_errors={0: TimeoutError("unreachable")})
        with patch.dict(
            os.environ,
            {"ANTIGRAVITY_LS_ADDRESS": "127.0.0.1:43210", "ANTIGRAVITY_CSRF_TOKEN": "tok"},
            clear=False,
        ), patch("urllib.request.urlopen", side_effect=server_down.urlopen):
            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                rc = archiver.main(["--prune-archived-older-than-days", "14"])
            self.assertEqual(0, rc)
            self.assertIn("unreachable", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
