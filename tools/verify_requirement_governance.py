#!/usr/bin/env python3
"""
verify_requirement_governance.py

Enforces Chesterton's Fence requirement archaeology governance (REQ-PRO-022 / TST-PRO-015).
Ensures that whenever an existing requirement in docs/requirements.md is modified, relaxed,
or replaced, an auditable archaeological investigation section is present with all 4 mandatory fields:
  1. Original Requirement ID & Target
  2. Historical Origin & Commit Trace
  3. Root Reason for Existing Formulation
  4. Preservation of Core Invariants

Net-new requirements (novel requirement IDs absent from the base comparison) bypass this check cleanly.

Invariants:
  - Strictly Python 3 standard library (no pip packages).
  - Deterministic exit codes: 0 = valid / compliant, 1 = schema failure.
"""

import ast
import csv
import datetime
import json
import math
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile


def tst(*ids):
    """
    Method-level TST traceability decorator for Python unittest methods (ATT-9515 / Finding C-01).

    Usage:
        @tst("TST-PRO-099")
        def test_something(self):
            ...
    """
    def _decorator(func):
        existing = list(getattr(func, "__tst_ids__", ()))
        existing.extend(str(tid) for tid in ids)
        setattr(func, "__tst_ids__", tuple(existing))
        return func

    return _decorator


# Doc-lint / governance / static-document contract tests (ATT-9515 / Finding C-01 AC 3).
# Allowed strictly for process specifications (TST-PRO-*); excluded from backing behavioral SW TST-*.
DOC_LINT_CONTRACT_TEST_CLASSES = frozenset({
    "AspiceSweAuditContractTest",
    "AdrCompletenessContractTest",
    "ArchitectureConformanceContractTest",
    "DeadCodeEliminationContractTest",
    "DetailedDesignParityContractTest",
    "HardcodedStringsAndUnitsContractTest",
    "InterfaceSignatureDriftContractTest",
    "JavaCoreMigrationStrategyContractTest",
    "NonFunctionalRequirementsContractTest",
    "PlayStoreListingContractTest",
    "PromoVideoAssetsContractTest",
    "ReadmePlayStoreBadgeContractTest",
    "ReleaseCiAndLintConfigContractTest",
    "SourceTextReadingAuditContractTest",
    "SystemArchitectureDesignContractTest",
    "SystemContextContractTest",
    "SystemDataExchangeRequirementsContractTest",
    "SystemLiveTrackingRequirementsContractTest",
    "SystemRequirementsContractTest",
    "SystemVerificationContractTest",
    "SystemVerificationProtocolContractTest",
    "ThemeColorCentralizationAuditTest",
    "UiReflectionOnlyTestAuditContractTest",
    "test_aspice_swe_audit",
    "test_auto_gate",
    "test_baseline_manager",
    "test_doc_and_system_contracts",
    "test_generate_release_verification_summary",
    "test_generate_test_evidence",
    "test_jira_accounts",
    "test_jira_story_points",
    "test_jira_util",
    "test_method_scorecard",
    "test_po_weekly_session",
    "test_shard_living_docs",
    "test_sprint_metrics",
    "test_verify_requirement_governance",
})


def is_doc_lint_contract_test(file_path="", class_name=None):
    """
    Returns True if the given test source file or class name is a document-lint / governance
    contract suite that may only verify process specs (TST-PRO-*), not behavioral SW TST-* (ATT-9515).
    """
    stem = os.path.splitext(os.path.basename(file_path or ""))[0]
    leaf = (class_name or "").split(".")[-1].split("$")[0]
    if stem in DOC_LINT_CONTRACT_TEST_CLASSES or leaf in DOC_LINT_CONTRACT_TEST_CLASSES:
        return True
    if re.match(r"^System.*ContractTest$", stem) or re.match(r"^System.*ContractTest$", leaf):
        return True
    return False


def is_tst_allowed_for_test_source(tst_id, file_path="", class_name=None, exclude_doc_lint_for_sw=True):
    """
    Checks whether a test source file/class is permitted to provide verification evidence for tst_id.
    - Doc-lint contract tests are permitted strictly for TST-PRO-* (AC 3).
    - Non-doc-lint Python tools/test_*.py suites retain domain-prefix scoping.
    """
    if exclude_doc_lint_for_sw and is_doc_lint_contract_test(file_path, class_name):
        return tst_id.startswith("TST-PRO-")
    norm_fp = (file_path or "").replace("\\", "/")
    is_tool_script = norm_fp.startswith("tools/") or norm_fp == "tools" or norm_fp.endswith(".py")
    if is_tool_script:
        allowed_tool_prefixes = (
            "TST-PRO-",
            "TST-STR-",
            "TST-TOOL-",
            "TST-STB-",
            "TST-TST-",
            "TST-SIM-",
            "TST-TRK-017",
        )
        return tst_id.startswith(allowed_tool_prefixes)
    return True

MANDATORY_FIELDS = [
    r"Original Requirement ID & Target",
    r"Historical Origin & Commit Trace",
    r"Root Reason for Existing Formulation",
    r"Preservation of Core Invariants",
]

HEADER_PATTERN = re.compile(
    r"(?:#{2,4}|h[2-4]\.)\s*(?:\d+(?:\.\d+)*[.\)]\s*)?Requirement Archaeology & Chesterton's Fence Audit",
    re.IGNORECASE,
)

REQ_ROW_PATTERN = re.compile(
    r"^[+-](?:\|\s*\*\*REQ-([A-Z0-9_-]+)\*\*|#{2,4}\s*REQ-([A-Z0-9_-]+))",
    re.MULTILINE,
)

# All legacy duplicates fully resolved in ATT-6123 (SWE.1 BP5, SWE.6 BP4, REQ-PRO-066.6)
LEGACY_DUPLICATE_IDS = frozenset()

# Known legacy dangling references pending backfill in A-08.x (ATT-6127..6135, SWE.1 BP5, SWE.6 BP4, REQ-PRO-070)
LEGACY_DANGLING_TST_REFS = frozenset()

LEGACY_DANGLING_REQ_REFS = frozenset()

# Legacy unbacked [Verified] TST ratchet reconciled to 0 in ATT-8145 (SWE.4/6 BP4/5, SWE.1 BP5, REQ-PRO-099, REQ-PRO-101)
LEGACY_UNBACKED_VERIFIED_TSTS = frozenset()

# Known legacy requirements claiming [Verified] without TST citations pending backfill in ATT-6127..ATT-6135 (SWE.1 BP3, SWE.6 BP3, REQ-PRO-073)
LEGACY_UNGROUNDED_VERIFIED_REQS = frozenset({
    "REQ-CON-007", "REQ-CON-011", "REQ-CON-012", "REQ-CON-013", "REQ-CON-014",
    "REQ-CON-015", "REQ-CON-016", "REQ-CON-017", "REQ-CON-018", "REQ-CON-019", "REQ-CON-020",
    "REQ-CON-021", "REQ-CON-022", "REQ-CON-023", "REQ-DAT-007", "REQ-DAT-009",
    "REQ-DAT-011", "REQ-DAT-012", "REQ-DAT-013", "REQ-DAT-014", "REQ-DAT-015", "REQ-DAT-016",
    "REQ-DAT-017", "REQ-DAT-018", "REQ-DAT-019", "REQ-DAT-020", "REQ-DAT-021", "REQ-DAT-022",
    "REQ-DAT-023", "REQ-DAT-024", "REQ-DAT-025", "REQ-DAT-026", "REQ-DAT-027", "REQ-DAT-028",
    "REQ-DAT-029", "REQ-DAT-030", "REQ-DAT-031", "REQ-DAT-032", "REQ-DAT-033", "REQ-DAT-034",
    "REQ-DAT-035", "REQ-DAT-036", "REQ-DAT-037", "REQ-EXP-008", "REQ-EXP-010", "REQ-EXP-013",
    "REQ-EXP-018", "REQ-EXP-019", "REQ-EXP-020", "REQ-EXP-021", "REQ-EXP-022", "REQ-EXT-009",
    "REQ-EXT-010", "REQ-EXT-011", "REQ-EXT-012", "REQ-FIL-013", "REQ-FIL-014", "REQ-FIL-015",
    "REQ-GEO-001", "REQ-GEO-002", "REQ-LOC-001", "REQ-LOC-002", "REQ-MAP-019", "REQ-MAP-020",
    "REQ-MAP-021", "REQ-MAP-022", "REQ-MAP-023", "REQ-MAP-024", "REQ-MAP-025", "REQ-MAP-026",
    "REQ-MAP-027", "REQ-MAP-028", "REQ-MAP-029", "REQ-MAP-030", "REQ-MAP-031", "REQ-MAP-032",
    "REQ-MAP-033", "REQ-MAP-034", "REQ-MAP-035", "REQ-MAP-036", "REQ-MAP-038", "REQ-MAP-039",
    "REQ-MAP-040", "REQ-MAP-041", "REQ-MAP-042", "REQ-MAP-044", "REQ-MAP-045", "REQ-MAP-046",
    "REQ-MAP-047", "REQ-MAP-048", "REQ-MAP-049", "REQ-MAP-050", "REQ-MAP-051", "REQ-MAP-052",
    "REQ-MAP-053", "REQ-MAP-054", "REQ-MAP-055", "REQ-MAP-056", "REQ-MIG-024", "REQ-MIG-025",
    "REQ-MIG-026", "REQ-MIG-027", "REQ-MIG-028", "REQ-MIG-029", "REQ-MIG-030", "REQ-MIG-031",
    "REQ-MIG-032", "REQ-MIG-033", "REQ-MIG-034", "REQ-MIG-035", "REQ-MIG-036", "REQ-MIG-037",
    "REQ-MIG-038", "REQ-MIG-039", "REQ-MIG-040", "REQ-MIG-041", "REQ-MIG-042", "REQ-MIG-043",
    "REQ-MIG-044", "REQ-MIG-045", "REQ-MIG-046", "REQ-MIG-047", "REQ-NAV-043", "REQ-NAV-056",
    "REQ-PER-012", "REQ-PER-013", "REQ-PER-014", "REQ-PER-015", "REQ-PER-016", "REQ-PER-017",
    "REQ-PER-018", "REQ-PRI-004", "REQ-PRI-005", "REQ-PRI-006", "REQ-PRI-007", "REQ-SEN-020",
    "REQ-SEN-021", "REQ-SET-058", "REQ-SET-059", "REQ-SET-064", "REQ-SET-065", "REQ-SET-066",
    "REQ-SET-067", "REQ-SET-068", "REQ-SET-069", "REQ-SET-070", "REQ-SET-071", "REQ-SET-072",
    "REQ-SET-073", "REQ-SET-074", "REQ-SET-075", "REQ-SET-076", "REQ-SET-077", "REQ-SET-078",
    "REQ-SET-079", "REQ-SET-081", "REQ-SET-082", "REQ-TRK-002",
    "REQ-TRK-010", "REQ-TRK-011", "REQ-TRK-012", "REQ-TRK-013", "REQ-TRK-014", "REQ-TRK-015",
    "REQ-TRK-016", "REQ-TRK-017", "REQ-TRK-018", "REQ-TRK-019", "REQ-TRK-020", "REQ-TRK-021",
    "REQ-TRK-022", "REQ-TRK-023", "REQ-TRK-024", "REQ-TRK-025", "REQ-TRK-026", "REQ-TRK-027",
    "REQ-TRK-028", "REQ-TRK-029", "REQ-TRK-030", "REQ-TRK-031", "REQ-TRK-032", "REQ-TRK-033",
    "REQ-TRK-034", "REQ-TRK-036", "REQ-TRK-037",
})

# All legacy missing-Description requirements backfilled and LEGACY_MISSING_DESCRIPTION_REQS removed in ATT-10447 (Wave 4 / REQ-PRO-161.5).



# Ensure tools/ is importable whether loaded as `verify_requirement_governance` or `tools.verify_requirement_governance`.
_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.append(_TOOLS_DIR)

from _governance.diagnostics import (
    _facade,
    _facade_attr,
    _facade_file,
    _log_swallowed_exception,
    _register_originals,
    active_facade,
    gov,
    sync_twin_overrides,
)
_register_originals(globals())
from _governance.diff_archaeology import (
    ALLOWED_ENGINEERING_ENTRIES,
    IMPACT_DIMENSIONS,
    IMPACT_HEADER_PATTERN,
    _ISO_WEEK_RE,
    _SENSOR_CONST_START_RE,
    _SENSOR_ENUM_DECL_RE,
    _SENSOR_PLACEHOLDER_UNITS,
    _SENSOR_TYPE_REL_PATH,
    _SENSOR_UNITS_DOC_REL_PATH,
    _find_enclosing_req_in_lines,
    _parse_sensor_type_constants,
    _parse_sensor_units_doc_table,
    _scan_diff_requirements,
    _strip_java_line_comment,
    get_git_diff,
    parse_diff_requirements,
    parse_iso_week,
    resolve_weekly_base_ref,
    validate_archaeology_section,
    validate_impact_analysis_section,
    verify_sensor_type_javadocs,
    verify_stage1_impact_analysis,
    verify_tier_b_ticket_deliverable,
)
from _governance.evidence_bundles import (
    DIFF_TEST_COMPLETENESS_CUTOFF_UTC,
    EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS,
    INTEGRATION_ANCESTRY_CUTOFF_UTC,
    LEGACY_INFLIGHT_ANCESTRY_TICKETS,
    LEGACY_INFLIGHT_BUNDLE_TICKETS,
    VALID_JUNIT_OVERALL_STATUSES,
    _JVM_CLASS_MODIFIERS,
    _JVM_DECL_RESET_KEYWORDS,
    _JVM_PACKAGE_DECL_RE,
    _JVM_RUNWITH_ANNOTATION_RE,
    _JVM_TEST_ANNOTATION_RE,
    _JVM_TOKEN_RE,
    _SHA256_HEX_RE,
    _consume_jvm_char_literal,
    _consume_jvm_quoted_string,
    _consume_jvm_raw_string,
    _consume_jvm_template_expr,
    _count_junit_xml_cases,
    _is_commit_ancestor_of_refs,
    _is_git_worktree,
    _normalize_repo_rel_with_root,
    _parse_iso_utc,
    _resolve_ticket_diff_changed_files,
    _strip_jvm_comments_and_strings,
    _validate_generated_by_provenance,
    _validate_junit_summary_payload,
    _verify_weekly_manifest_integrity,
    discover_required_diff_test_classes,
    extract_runnable_test_classes_from_jvm_file,
    extract_runnable_test_classes_from_jvm_source,
    is_unit_test_source_candidate,
    verify_junit_summary_covers_diff_tests,
    verify_ticket_evidence_bundle,
)
from _governance.gate_and_audit_checks import (
    POST_HOC_REREVIEW_QUEUE_START_DATE,
    QA_AUDIT_AUXILIARY_FILES,
    _SPRINT_GATE_FILE_DATE_RE,
    _collect_open_sys_verification_rows,
    _collect_po_session_review_deviations,
    _gate_verdict_sort_key,
    _has_repo_jira_config,
    _is_legacy_agent2_qa_audit,
    _is_matching_closed_systemtest,
    _is_tier_a_ticket_offline,
    _parse_rereview_queue_ticket_keys,
    _validate_single_qa_audit,
    _validate_weekly_qa_sample,
    collect_open_po_session_deviations,
    is_iso_week_covered_by_po_away,
    parse_po_absence_windows,
    verify_gate_records,
    verify_independent_reviews,
    verify_post_cutoff_ticket_evidence_bundles,
    verify_post_hoc_rereview_queue_completeness,
    verify_qa_audits,
    verify_sprint_metrics,
    verify_sys_verification_record_sync,
)
from _governance.commit_hygiene import (
    CEREMONY_PRODUCT_GUARD_CUTOFF_TS,
    RETRO_ALLOWLIST_CUTOFF_TS,
    RETRO_ALLOWLIST_PATTERNS,
    RETRO_GRANDFATHERED_SHAS,
    RETRO_PROTECTED_EXACT,
    RETRO_PROTECTED_PREFIXES,
    _BASELINE_NON_TICKET_PREFIXES,
    _BASELINE_SUBJECT_RE,
    _CEREMONY_RETRO_SUBJECT_RE,
    _CEREMONY_SUBJECT_LEAD_KEY_RE,
    _CEREMONY_SUBJECT_OUTER_LEAD_RE,
    _CEREMONY_SUBJECT_TRAILING_KEY_RE,
    _CHORE_SUBJECT_RE,
    _FEATURE_REF_PREFIXES,
    _GATED_BUILD_FILES,
    _INTEGRATION_REF_EXACT,
    _INTEGRATION_REF_PREFIXES,
    _INTERACTIVE_PO_RE,
    _NON_RETRO_BASELINE_RE,
    _WEEKLY_CHORE_SUBJECT_RE,
    _WEEKLY_PO_DEVIATION_FILE_RE,
    _WEEKLY_RETRO_MARKER_RE,
    _classify_commit_ticket_tier_offline,
    _collect_develop_commits_since_prior_baseline,
    _collect_retro_ceremony_ticket_keys,
    _evaluate_commit_hygiene_entry,
    _evaluate_retro_commit_files,
    _extract_ceremony_subject_ticket_keys,
    _extract_commit_ticket_keys,
    _get_commit_changed_files,
    _get_commit_changed_files_checked,
    _has_valid_interactive_po_trailer,
    _has_vendor_qualified_reviewed_by,
    _is_gated_code_or_test_path,
    _is_non_code_weekly_chore_files,
    _is_png_cap_governed_path,
    _is_product_src_path,
    _is_retro_allowlisted_path,
    _is_retro_protected_path,
    _is_unmerged_feature_branch,
    _is_unspecified_model_value,
    _load_gate3_keys,
    _load_tier_changes_map,
    _normalize_repo_rel_path,
    _validate_commit_trailer_value,
    verify_commit_hygiene,
    verify_conflict_markers,
    verify_develop_direct_commits_since_baseline,
    verify_engineering_png_caps,
    verify_retro_write_allowlist,
)
from _governance.living_docs_and_orphans import (
    DanglingReference,
    DanglingReferencesList,
    TraceabilityOrphansResult,
    _load_shard_sources,
    _verify_merge_safety_manifest_evidence,
    find_code_traceability_orphans,
    find_dangling_references,
    find_duplicate_heading_ids,
    find_traceability_orphans,
    load_traceability_baseline,
    verify_code_traceability_orphans,
    verify_dangling_references,
    verify_engineering_directory_structure,
    verify_living_doc_directory_layout,
    verify_master_table_parity,
    verify_test_evidence,
    verify_tests_field_format,
    verify_traceability_orphans,
    verify_unique_ids,
)
from _governance.req_quality import (
    ALLOWED_PRIORITIES,
    ALLOWED_TYPES,
    ALLOWED_VERIFICATION_METHODS,
    CoverageCategoryResult,
    REQ_QUALITY_CANONICAL_STATUSES,
    REQ_QUALITY_CODIFICATION_CUTOFF_TS,
    REQ_QUALITY_IMPL_LEAK_PATTERNS,
    REQ_QUALITY_PROCESS_EXEMPT_PREFIXES,
    REQ_QUALITY_PROCESS_LEAK_PATTERNS,
    REQ_QUALITY_TERMINAL_STATUSES,
    REQ_QUALITY_UNVERIFIABLE_PATTERNS,
    TraceabilityCoverageReport,
    _REQ_QUALITY_DESC_START_RE,
    _REQ_QUALITY_RETIRED_POINTER_RE,
    _REQ_QUALITY_SECTION_STOP_RE,
    _WEEKLY_NON_TERMINAL_HEADING_STATUS_RE,
    _WEEKLY_REQ_METADATA_LINE_RE,
    _count_normative_shalls,
    _extract_req_description_body,
    _is_weekly_metadata_only_req_edit,
    _resolve_weekly_req_quality_base,
    _strip_fenced_code_blocks,
    calculate_req_field_coverage,
    evaluate_requirement_quality,
    extract_living_test_ids,
    find_missing_requirement_attributes,
    find_ungrounded_verified_requirements,
    format_req_field_coverage,
    verify_req_descriptions,
    verify_requirement_attributes,
    verify_requirement_evidence_status,
    verify_requirement_quality,
)
from _governance.tst_evidence_extract import (
    _KT_COMMENT_OR_STRING_RE,
    _KT_METHOD_MODIFIERS,
    _KT_TOKEN_RE,
    _TST_BASE_RE,
    _TST_NAME_TOKEN_RE,
    _TST_TAG_RE,
    _collect_test_files_for_scanning,
    _extract_diff_verified_tsts,
    _extract_kt_java_method_tst_links,
    _extract_python_method_tst_links,
    _normalize_junit_method_name,
    _normalize_tst_base_id,
    _overlay_live_junit_onto_baseline,
    _strip_kotlin_java_comments,
    calculate_traceability_coverage,
    correlate_test_results_to_tsts,
    extract_legacy_comment_tst_tags,
    extract_method_level_tst_details,
    extract_method_level_tst_links,
    extract_test_code_tags,
    format_coverage_json,
    format_coverage_markdown,
    load_archived_baseline_test_results,
    load_verified_tst_ratchet_baseline,
    parse_junit_xml_results,
    verify_coverage_thresholds,
)
from _governance.tst_evidence_verify import (
    _build_executed_class_sets,
    _classify_test_runner_domain,
    _collect_test_file_index,
    _commits_match,
    _count_tst_domains,
    _get_git_changed_files_since_commit,
    _get_git_head_commit,
    _is_loc_class_executed,
    compute_verified_tst_ratchet_burndown,
    compute_verified_tst_rebaseline_report,
    format_verified_tst_ratchet_burndown_markdown,
    format_verified_tst_rebaseline_markdown,
    has_verified_test_evidence,
    triage_unbacked_verified_tsts,
    verify_verified_test_evidence,
)
from _governance.shard_maintenance import (
    _split_living_doc_blocks,
    find_specs_for_ticket,
    recalculate_master_index_tables,
    revert_verified_specs_for_ticket,
    verify_shard_header_counts,
    verify_shard_sizes,
)
from _governance.tripwires_and_sys import (
    ALLOWLIST_COMPOSABLES,
    DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS,
    GRANDFATHERED_UNGROUNDED_SYMBOLS,
    LEGACY_UNLINKED_SYS_REFINEMENT_REQS,
    SWE_DERIVED_PREFIXES,
    SWE_DERIVED_PREFIX_RATIONALES,
    SYSTEM_REFINED_PREFIXES,
    check_release_dossier_freshness,
    extract_added_composables,
    find_composable_callers,
    verify_architecture_and_system_specs,
    verify_composable_islands,
    verify_release_dossier_freshness,
    verify_repository_encapsulation,
    verify_system_software_traceability,
)
from _governance.work_products import (
    COMMIT_HYGIENE_CUTOFF_TS,
    COMMIT_TRAILER_HYGIENE_CUTOFF_TS,
    DOC_HEADER_CUTOFF_TS,
    INTERACTIVE_PO_LANE_CUTOFF_TS,
    PNG_CAP_EXTENSION_CUTOFF_TS,
    PNG_CAP_GOVERNED_PREFIXES,
    PNG_CAP_MAX_BYTES,
    PO_SESSION_APPEND_ONLY_CUTOFF_TS,
    TIER_A_EXPLICIT_MODEL_CUTOFF_TS,
    _ADR_EXTRA_STATUS,
    _AGENT_CONTAMINATION_TRAILER_RE,
    _BASELINE_VALUE_RE,
    _COMMIT_TICKET_KEY_RE,
    _COMMIT_TRAILER_LINE_RE,
    _CONFLICT_MARKER_LINE_RE,
    _HUMAN_APPROVED_LINE_RE,
    _HUMAN_TRAILER_RE,
    _INTERACTIVE_PO_TRAILER_RE,
    _KNOWN_MODEL_IN_ROLE_RE,
    _KNOWN_ROLE_IN_MODEL_RE,
    _PNG_CAP_BUNDLE_SCREENSHOT_RE,
    _PO_OVERRIDE_NO_TICKET_RE,
    _PO_SESSION_TRAILER_BASELINE_RE,
    _PRE_CUTOFF_CUMULATIVE_SESSION_WEEKS,
    _PRE_CUTOFF_LEGACY_PO_SESSIONS,
    _REVIEWED_BY_VENDOR_MODEL_RE,
    _RISK_TIER_TRAILER_RE,
    _RULE_1_3_DOCUMENTED_COMMIT_DEVIATIONS,
    _SYNTHETIC_HUMAN_APPROVED_RE,
    _TRAILER_CONTAINER_RE,
    _TRAILER_TICKET_OR_SPEC_RE,
    _UNAPPROVED_APPROVER_RE,
    _UNSPECIFIED_MODEL_TOKENS,
    _VALID_DOC_STATUSES,
    _VERIFICATION_TRAILER_RE,
    _WORKING_TIP_CLEAN_RE,
    _WORKING_TIP_DELTA_RE,
    _approved_session_keys,
    _commit_has_unapproved_agent_contamination,
    _git_run_checked,
    _git_show_path_at,
    _has_documented_rule_1_3_commit_deviation,
    _inspect_git_path_signoff,
    _is_authentic_po_session_record,
    _is_human_approver,
    _is_syntactic_po_session_record,
    _po_session_row_signature,
    _resolve_first_parent_log_base,
    _resolve_git_base_ref,
    _resolve_require_signed,
    _semver_tuple,
    _sha_prefix_match,
    _snapshot_matches_approved_row,
    _split_header_and_body,
    _strip_header_and_history,
    _upsert_header_field,
    _validate_po_session_record,
    bump_work_product_header_on_edit,
    discover_governed_work_products,
    is_authentic_baseline_anchor,
    is_valid_milestone_label,
    load_authentic_po_sessions,
    parse_last_approved_baseline,
    parse_work_product_header,
    parse_working_tip_state,
    resolve_latest_po_sessions,
    verify_po_sessions_ledger,
    verify_work_product_headers,
)
from _governance.cli import (
    _classify_governance_error,
    format_weekly_summary_table,
    main,
    summarize_governance_errors,
)


def _with_twin_overrides(fn):
    def _wrapped(*args, **kwargs):
        with sync_twin_overrides(globals()):
            return fn(*args, **kwargs)
    _wrapped.__name__ = fn.__name__
    _wrapped.__doc__ = fn.__doc__
    return _wrapped


@_with_twin_overrides
def verify_governance(
    deliverable_text=None,
    diff_text=None,
    base_ref="develop",
    skip_tripwires=False,
    fail_on_duplicates=False,
    fail_on_dangling=False,
    fail_on_unverified=False,
    enforce_attributes=True,
    min_req_tst_coverage=None,
    min_tst_code_coverage=None,
    max_code_without_spec=None,
    min_bidirectional_coverage=None,
    baseline_path=None,
    fail_on_orphans=True,
    repo_root=None,
    check_req_quality=None,
    weekly=False,
    require_signed=None,
    offline=False,
    issue_fetcher=None,
):
    """
    Main governance validation entrypoint.
    Enforces engineering directory structure, master table parity, unique requirement and test IDs,
    bidirectional reference integrity (REQ-PRO-070), evidence-based status rules (REQ-PRO-073),
    optional coverage threshold ratchets (REQ-PRO-071), Rule 81 deterministic tripwires (composable islands,
    repository encapsulation, architecture/system spec grounding), and Chesterton's Fence archaeology on modified requirements.
    Runs all applicable checks without fail-fast short-circuiting and aggregates every failure (REQ-PRO-154.1 / C49-01).
    Returns (success: bool, diagnostics: list[str]).
    """
    diagnostics = []
    overall_ok = True

    def _record(ok, diag, prefix_error=False):
        nonlocal overall_ok
        if not ok:
            overall_ok = False
            if prefix_error:
                diagnostics.extend(
                    [d if str(d).startswith("ERROR") else f"ERROR: {d}" for d in diag]
                )
            else:
                diagnostics.extend(diag)
        else:
            diagnostics.extend(diag)

    eng_dir = os.path.join(repo_root, "docs", "engineering") if repo_root else "docs/engineering"
    dir_ok, dir_errors = verify_engineering_directory_structure(eng_dir=eng_dir)
    _record(dir_ok, dir_errors)

    layout_ok, layout_diag = verify_living_doc_directory_layout(repo_root=repo_root)
    _record(layout_ok, layout_diag)

    parity_ok, parity_errors = verify_master_table_parity(repo_root=repo_root)
    if parity_ok:
        diagnostics.append("PASS: Living documentation master tables match all 9 domain shards with 100% parity.")
    else:
        _record(False, parity_errors, prefix_error=True)

    unique_ok, unique_diag = verify_unique_ids(
        repo_root=repo_root, fail_on_duplicates=fail_on_duplicates
    )
    _record(unique_ok, unique_diag)

    links_ok, links_diag = verify_dangling_references(
        repo_root=repo_root, fail_on_dangling=fail_on_dangling
    )
    _record(links_ok, links_diag)

    evidence_ok, evidence_diag = verify_requirement_evidence_status(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        fail_on_unverified=fail_on_unverified,
    )
    _record(evidence_ok, evidence_diag)

    verified_tst_ok, verified_tst_diag = verify_verified_test_evidence(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        weekly=weekly,
    )
    _record(verified_tst_ok, verified_tst_diag)

    tests_ok, tests_diag = verify_tests_field_format(repo_root=repo_root)
    _record(tests_ok, tests_diag)

    attrs_ok, attrs_diag = verify_requirement_attributes(
        repo_root=repo_root,
        diff_text=diff_text,
        base_ref=base_ref,
        enforce_attributes=enforce_attributes,
    )
    _record(attrs_ok, attrs_diag)

    orphans_ok, orphans_diag, _ = verify_traceability_orphans(
        repo_root=repo_root,
        baseline_path=baseline_path,
        fail_on_orphans=fail_on_orphans,
    )
    _record(orphans_ok, orphans_diag)

    headers_ok, headers_diag = verify_shard_header_counts(repo_root=repo_root)
    _record(headers_ok, headers_diag)

    size_ok, size_diag = verify_shard_sizes(repo_root=repo_root)
    _record(size_ok, size_diag)

    desc_ok, desc_diag, _ = verify_req_descriptions(repo_root=repo_root)
    _record(desc_ok, desc_diag)

    run_req_quality = (diff_text is None) if check_req_quality is None else bool(check_req_quality)
    if run_req_quality:
        qual_ok, qual_diag, _ = verify_requirement_quality(
            repo_root=repo_root,
            diff_text=diff_text,
            base_ref=base_ref,
            weekly=weekly,
            check_all=(diff_text is None),
        )
        _record(qual_ok, qual_diag)

    code_orphans_ok, code_orphans_diag, _ = verify_code_traceability_orphans(repo_root=repo_root)
    _record(code_orphans_ok, code_orphans_diag)

    if (
        min_req_tst_coverage is not None
        or min_tst_code_coverage is not None
        or max_code_without_spec is not None
        or min_bidirectional_coverage is not None
    ):
        cov_report = calculate_traceability_coverage(repo_root=repo_root)
        cov_ok, cov_diag = verify_coverage_thresholds(
            cov_report,
            min_req_tst_coverage=min_req_tst_coverage,
            min_tst_code_coverage=min_tst_code_coverage,
            max_code_without_spec=max_code_without_spec,
            min_bidirectional_coverage=min_bidirectional_coverage,
        )
        _record(cov_ok, cov_diag)

    if not skip_tripwires:
        islands_ok, islands_diag = verify_composable_islands(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(islands_ok, islands_diag, prefix_error=True)

        repo_ok, repo_diag = verify_repository_encapsulation(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(repo_ok, repo_diag, prefix_error=True)

        specs_ok, specs_diag = verify_architecture_and_system_specs(
            diff_text=diff_text, repo_root=repo_root, base_ref=base_ref
        )
        _record(specs_ok, specs_diag, prefix_error=True)

    sys_ok, sys_diag, _ = verify_system_software_traceability(repo_root=repo_root)
    _record(sys_ok, sys_diag)

    retro_ok, retro_diag = verify_retro_write_allowlist(base_ref=base_ref, repo_root=repo_root)
    _record(retro_ok, retro_diag)

    hdr_ok, hdr_diag = verify_work_product_headers(
        repo_root=repo_root,
        base_ref=base_ref,
        check_diff=(diff_text is None),
        require_signed=require_signed,
    )
    _record(hdr_ok, hdr_diag)

    cm_ok, cm_diag = verify_conflict_markers(repo_root=repo_root)
    _record(cm_ok, cm_diag)

    ch_ok, ch_diag = verify_commit_hygiene(repo_root=repo_root, base_ref=base_ref)
    _record(ch_ok, ch_diag)

    dev_ok, dev_diag = verify_develop_direct_commits_since_baseline(repo_root=repo_root)
    _record(dev_ok, dev_diag)

    eb_ok, eb_diag = verify_post_cutoff_ticket_evidence_bundles(repo_root=repo_root, base_ref=base_ref)
    _record(eb_ok, eb_diag)

    png_ok, png_diag = verify_engineering_png_caps(repo_root=repo_root, base_ref=base_ref)
    _record(png_ok, png_diag)

    st_ok, st_diag = verify_sensor_type_javadocs(repo_root=repo_root, require_file=False)
    _record(st_ok, st_diag)

    rq_ok, rq_diag = verify_post_hoc_rereview_queue_completeness(repo_root=repo_root)
    _record(rq_ok, rq_diag)

    sys5_sync_ok, sys5_sync_diag = verify_sys_verification_record_sync(
        repo_root=repo_root,
        issue_fetcher=issue_fetcher,
        offline=offline,
    )
    _record(sys5_sync_ok, sys5_sync_diag)

    rf_ok, rf_diag = verify_release_dossier_freshness(
        repo_root=repo_root,
        fail_on_stale=False,
    )
    _record(rf_ok, rf_diag)

    if diff_text is None:
        diff_text = get_git_diff(base_ref=base_ref, repo_root=repo_root)

    modified_reqs, added_reqs, deleted_reqs = parse_diff_requirements(diff_text, repo_root=repo_root)

    if not modified_reqs and not deleted_reqs:
        # No existing requirements modified or deleted
        if added_reqs:
            diagnostics.append(
                f"Net-new requirement(s) detected: {', '.join(sorted(added_reqs))}. "
                f"Bypassing archaeology check cleanly."
            )
        else:
            diagnostics.append("Zero requirement modifications detected.")
        return overall_ok, diagnostics

    # Existing requirements were modified or removed
    flagged_reqs = modified_reqs.union(deleted_reqs)
    diagnostics.append(
        f"Modified/Altered existing requirement(s) detected: {', '.join(sorted(flagged_reqs))}."
    )

    if not deliverable_text:
        if weekly:
            diagnostics.append(
                f"INFO: --weekly multi-commit mode: skipping single-deliverable --text-file "
                f"archaeology check across {len(flagged_reqs)} modified/altered requirement(s)."
            )
            return overall_ok, diagnostics
        diagnostics.append(
            "ERROR: Existing requirements were modified, but no deliverable text was provided "
            "for archaeology audit validation."
        )
        return False, diagnostics

    is_valid, errors = validate_archaeology_section(deliverable_text)
    if not is_valid:
        diagnostics.append("ERROR: Requirement Archaeology & Chesterton's Fence Audit failed validation:")
        diagnostics.extend([f"  - {e}" for e in errors])
        return False, diagnostics

    diagnostics.append(
        "PASS: Requirement Archaeology & Chesterton's Fence Audit successfully verified with all 4 mandatory fields."
    )
    return overall_ok, diagnostics


_register_originals(globals())

if __name__ == "__main__":
    main()
