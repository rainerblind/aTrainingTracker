#!/usr/bin/env python3
"""
parallel_sprint_lock.py

Provides POSIX flock-based mutual exclusion (REQ-PRO-041.2, TST-PRO-041.2) for concurrent
sprint operations across disjoint domain Epics.
Serializes resource-heavy Gradle test runs and post-Stage-6 git squash-merges onto sprint/<SPRINT_NAME>.
Provides the deterministic --merge-ticket subcommand for collision-free multi-worktree merges.

Default lock path: /tmp/att_build_merge.lock
Invariants:
  - Strictly Python 3 standard library (no pip packages).
  - Deterministic exit code propagation from wrapped commands.
  - Safe timeout handling and guaranteed lock release on termination or error.
"""

import argparse
import contextlib
import errno
import fcntl
import os
import re
import shutil
import signal
import subprocess
import sys
import threading
import time

DEFAULT_LOCK_FILE = "/tmp/att_build_merge.lock"
DEFAULT_TIMEOUT_SEC = 600.0
POLL_INTERVAL_SEC = 0.25
CMD_TIMEOUT_EXIT_CODE = 124
DEFAULT_WARM_VERIFY_WORKTREE = os.path.expanduser("~/.cache/att_wt_verify_warm")
WARM_WORKTREE_ENV_VAR = "ATT_WARM_VERIFY_WORKTREE"
WARM_CONFIG_SYMLINKS = ("local.properties", "secrets.properties", ".env.jira")


def _acquire_flock_with_sigalrm(fd, lock_path, timeout_sec):
    """
    Acquires blocking kernel LOCK_EX on the main thread with an interruptible SIGALRM
    itimer deadline, saving and restoring any prior SIGALRM handler and ITIMER_REAL.
    """
    if timeout_sec is None:
        while True:
            try:
                fcntl.flock(fd, fcntl.LOCK_EX)
                return
            except InterruptedError:
                continue

    timeout_val = float(timeout_sec)
    prev_handler = signal.getsignal(signal.SIGALRM)
    prev_itimer = signal.getitimer(signal.ITIMER_REAL)
    wait_start = time.monotonic()
    deadline = wait_start + timeout_val
    lock_acquired = False

    def _alarm_handler(_signum, _frame):
        if lock_acquired:
            return
        raise TimeoutError(
            f"Timeout ({timeout_val:.1f}s) exceeded waiting for lock on {lock_path}"
        )

    try:
        signal.signal(signal.SIGALRM, _alarm_handler)
        while True:
            remaining = deadline - time.monotonic()
            if remaining <= 0.0:
                raise TimeoutError(
                    f"Timeout ({timeout_val:.1f}s) exceeded waiting for lock on {lock_path}"
                )
            signal.setitimer(signal.ITIMER_REAL, remaining)
            try:
                fcntl.flock(fd, fcntl.LOCK_EX)
                lock_acquired = True
                return
            except InterruptedError:
                continue
    finally:
        elapsed = time.monotonic() - wait_start
        signal.setitimer(signal.ITIMER_REAL, 0.0, 0.0)
        signal.signal(signal.SIGALRM, prev_handler)
        old_rem, old_interval = prev_itimer
        if old_rem > 0.0 or old_interval > 0.0:
            restored_rem = max(1e-6, old_rem - elapsed) if old_rem > 0.0 else 0.0
            signal.setitimer(signal.ITIMER_REAL, restored_rem, old_interval)


def _acquire_flock_non_main_thread(fd, lock_path, timeout_sec, poll_interval):
    """
    Thread-safe fallback when sprint_lock runs off the main thread (where SIGALRM
    cannot be registered). Uses blocking LOCK_EX when timeout_sec is None, or
    bounded LOCK_NB polling when a finite timeout is requested.
    """
    if timeout_sec is None:
        while True:
            try:
                fcntl.flock(fd, fcntl.LOCK_EX)
                return
            except InterruptedError:
                continue

    timeout_val = float(timeout_sec)
    deadline = time.monotonic() + timeout_val
    sleep_step = max(0.01, min(float(poll_interval), 0.05))
    while True:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            return
        except OSError as exc:
            if exc.errno not in (errno.EACCES, errno.EAGAIN, errno.EWOULDBLOCK):
                raise
            remaining = deadline - time.monotonic()
            if remaining <= 0.0:
                raise TimeoutError(
                    f"Timeout ({timeout_val:.1f}s) exceeded waiting for lock on {lock_path}"
                )
            time.sleep(min(sleep_step, remaining))


@contextlib.contextmanager
def sprint_lock(
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
    poll_interval=POLL_INTERVAL_SEC,
):
    """
    Context manager acquiring an exclusive POSIX flock on lock_path.
    Uses a fast non-blocking probe followed by fair blocking kernel LOCK_EX guarded
    by SIGALRM on the main thread (with safe fallback for non-main threads).
    Releases lock and closes fd in finally block.
    """
    lock_dir = os.path.dirname(os.path.abspath(lock_path))
    if lock_dir and not os.path.exists(lock_dir):
        os.makedirs(lock_dir, exist_ok=True)

    if os.environ.get("ATT_SPRINT_LOCK_HELD") == "1" and lock_path == DEFAULT_LOCK_FILE:
        yield -1
        return

    fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o666)
    acquired = False
    prev_env = os.environ.get("ATT_SPRINT_LOCK_HELD")

    try:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            acquired = True
        except OSError as exc:
            if exc.errno not in (errno.EACCES, errno.EAGAIN, errno.EWOULDBLOCK):
                raise

        if not acquired:
            if timeout_sec is not None and float(timeout_sec) <= 0.0:
                raise TimeoutError(
                    f"Timeout ({float(timeout_sec):.1f}s) exceeded waiting for lock on {lock_path}"
                )
            print(
                f"[flock] Waiting for lock on {lock_path} (held by concurrent worker)...",
                file=sys.stderr,
                flush=True,
            )
            can_use_sigalrm = (
                threading.current_thread() is threading.main_thread()
                and hasattr(signal, "SIGALRM")
                and hasattr(signal, "setitimer")
            )
            if can_use_sigalrm:
                _acquire_flock_with_sigalrm(fd, lock_path, timeout_sec)
            else:
                _acquire_flock_non_main_thread(fd, lock_path, timeout_sec, poll_interval)
            acquired = True

        if lock_path == DEFAULT_LOCK_FILE:
            os.environ["ATT_SPRINT_LOCK_HELD"] = "1"
        yield fd
    finally:
        if acquired and lock_path == DEFAULT_LOCK_FILE:
            if prev_env is None:
                os.environ.pop("ATT_SPRINT_LOCK_HELD", None)
            else:
                os.environ["ATT_SPRINT_LOCK_HELD"] = prev_env
        if acquired:
            try:
                fcntl.flock(fd, fcntl.LOCK_UN)
            except OSError:
                pass
        try:
            os.close(fd)
        except OSError:
            pass


def _terminate_process_group(proc, pgid=None):
    """Terminates the child process group (SIGTERM then SIGKILL) before reaping."""
    if pgid is not None and hasattr(os, "killpg"):
        for sig, pause in ((signal.SIGTERM, 0.1), (signal.SIGKILL, 0.0)):
            try:
                os.killpg(pgid, sig)
            except (ProcessLookupError, PermissionError, OSError):
                pass
            if pause > 0:
                time.sleep(pause)
    else:
        try:
            proc.terminate()
            time.sleep(0.1)
            proc.kill()
        except OSError:
            pass
    try:
        proc.wait(timeout=2.0)
    except (subprocess.TimeoutExpired, OSError):
        pass


def _run_subprocess(cmd, cwd=None, cmd_timeout_sec=None):
    """
    Runs cmd with stdin=DEVNULL in its own session (preventing PTY SIGTTIN/SIGTTOU
    lock wedges), enforces optional cmd_timeout_sec, and cleanly terminates the
    entire child process tree on timeout or interruption.
    """
    if cmd_timeout_sec is not None and float(cmd_timeout_sec) <= 0.0:
        raise ValueError(f"cmd_timeout_sec must be > 0, got {cmd_timeout_sec}")

    use_shell = isinstance(cmd, str)
    cmd_arg = cmd if use_shell else list(cmd)
    timeout_val = float(cmd_timeout_sec) if cmd_timeout_sec is not None else None

    popen_kwargs = {
        "shell": use_shell,
        "cwd": cwd,
        "stdin": subprocess.DEVNULL,
    }
    if os.name == "posix":
        popen_kwargs["start_new_session"] = True

    proc = subprocess.Popen(cmd_arg, **popen_kwargs)
    pgid = proc.pid if os.name == "posix" else None
    try:
        return proc.wait(timeout=timeout_val)
    except subprocess.TimeoutExpired:
        _terminate_process_group(proc, pgid=pgid)
        print(
            f"[cmd-timeout] Command exceeded {timeout_val:.1f}s timeout; terminated process tree.",
            file=sys.stderr,
            flush=True,
        )
        return CMD_TIMEOUT_EXIT_CODE
    except BaseException:
        _terminate_process_group(proc, pgid=pgid)
        raise


def is_lock_busy(lock_path=DEFAULT_LOCK_FILE):
    """Returns True if the lock is currently held by another process."""
    if not os.path.exists(lock_path):
        return False
    try:
        fd = os.open(lock_path, os.O_RDWR, 0o666)
    except OSError:
        return False

    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        fcntl.flock(fd, fcntl.LOCK_UN)
        return False
    except (BlockingIOError, IOError, OSError):
        return True
    finally:
        try:
            os.close(fd)
        except OSError:
            pass


def run_locked(
    cmd,
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
    cmd_timeout_sec=None,
):
    """
    Executes cmd under an exclusive POSIX flock.
    cmd can be a list of string args or a single shell string.
    Returns the subprocess exit code (124 if cmd_timeout_sec is exceeded).
    """
    if cmd_timeout_sec is not None and float(cmd_timeout_sec) <= 0.0:
        raise ValueError(f"cmd_timeout_sec must be > 0, got {cmd_timeout_sec}")
    with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
        return _run_subprocess(cmd, cmd_timeout_sec=cmd_timeout_sec)


def git_cmd(args, cwd=None, check=True):
    """Executes a git command with output capture and error checking."""
    cmd = ["git"] + args
    res = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)
    if check and res.returncode != 0:
        err = res.stderr.strip() if res.stderr else res.stdout.strip()
        raise RuntimeError(f"Git command failed: {' '.join(cmd)}: {err}")
    return res


def get_worktrees(cwd=None):
    """
    Parses 'git worktree list --porcelain'.
    Returns list of dicts: [{'path': ..., 'head': ..., 'branch': ...}, ...]
    The first entry is always the main worktree.
    """
    res = git_cmd(["worktree", "list", "--porcelain"], cwd=cwd, check=True)
    worktrees = []
    current = {}
    for raw_line in res.stdout.splitlines():
        line = raw_line.strip()
        if not line:
            if current:
                worktrees.append(current)
                current = {}
            continue
        if line.startswith("worktree "):
            current["path"] = os.path.abspath(line[len("worktree "):].strip())
        elif line.startswith("HEAD "):
            current["head"] = line[len("HEAD "):].strip()
        elif line.startswith("branch "):
            current["branch"] = line[len("branch "):].strip()
        elif line == "detached":
            current["detached"] = True
        elif line == "bare":
            current["bare"] = True
    if current:
        worktrees.append(current)
    return worktrees


def guard_submodules(cwd):
    """Restores ANT-Android-SDKs if it was accidentally replaced by a filesystem symlink."""
    submodule_path = os.path.join(cwd, "ANT-Android-SDKs")
    if os.path.islink(submodule_path):
        print(f"[merge-ticket] Detected symlink at {submodule_path}, removing symlink...", file=sys.stderr)
        try:
            os.unlink(submodule_path)
            subprocess.run(["git", "checkout", "HEAD", "--", "ANT-Android-SDKs"], cwd=cwd, check=False)
        except OSError:
            pass


def guard_submodules_staged(cwd):
    """Unstages ANT-Android-SDKs if staged as a symlink (mode 120000)."""
    res = subprocess.run(["git", "diff", "--cached", "--raw"], cwd=cwd, capture_output=True, text=True)
    if res.returncode == 0:
        for line in res.stdout.splitlines():
            if "ANT-Android-SDKs" in line and "120000" in line:
                print("[merge-ticket] Resetting staged symlink for ANT-Android-SDKs...", file=sys.stderr)
                subprocess.run(["git", "reset", "HEAD", "--", "ANT-Android-SDKs"], cwd=cwd, check=False)
                break


def format_commit_with_trailers(summary, agent_role=None, agent_model=None, reviewed_by=None):
    """
    Appends standard git commit trailers to the atomic commit message (REQ-PRO-108.3).
    Auto-detects from environment if not explicitly provided.
    """
    msg = (summary or "").strip()

    role = agent_role or os.environ.get("AGENT_ROLE") or os.environ.get("JIRA_ACTOR") or "agent1"
    model = agent_model or os.environ.get("AGENT_MODEL") or "flash"
    reviewer = reviewed_by or os.environ.get("REVIEWED_BY") or "Agent 2 (Reviewer)"

    trailers = []
    if role:
        trailers.append(f"Agent-Role: {role}")
    if model:
        trailers.append(f"Agent-Model: {model}")
    if reviewer:
        trailers.append(f"Reviewed-by: {reviewer}")

    if trailers:
        if "Agent-Role:" not in msg and "Agent-Model:" not in msg:
            msg = f"{msg}\n\n" + "\n".join(trailers)

    return msg


def validate_commit_trailers(commit_message):
    """
    Validates presence of mandatory ASPICE commit trailers (REQ-PRO-108.3).
    Returns (is_valid: bool, missing: list[str]).
    """
    required = ["Agent-Role:", "Agent-Model:", "Reviewed-by:"]
    missing = [t for t in required if t not in (commit_message or "")]
    return (len(missing) == 0), missing


GOVERNED_INDEX_FILES = ("docs/requirements.md", "docs/tests.md")


def _is_worktree_dirty(wt_path):
    """Returns True if wt_path has staged, unstaged, or untracked changes."""
    res = git_cmd(["status", "--porcelain"], cwd=wt_path, check=True)
    return bool(res.stdout.strip())


def _stage_living_doc_updates(cwd):
    """Explicitly stages governed living-doc index/shard updates produced by --sync-indexes."""
    candidates = list(GOVERNED_INDEX_FILES) + ["docs/requirements", "docs/tests"]
    existing = [p for p in candidates if os.path.exists(os.path.join(cwd, p))]
    if not existing:
        return
    res = git_cmd(["status", "--porcelain", "--"] + existing, cwd=cwd, check=False)
    if res.returncode == 0 and res.stdout.strip():
        git_cmd(["add", "--"] + existing, cwd=cwd)


def _rebase_onto_sprint_with_index_recovery(current_wt, sprint_ref):
    """
    Rebases HEAD onto sprint_ref, auto-resolving conflicts strictly limited to
    generated master indexes (docs/requirements.md, docs/tests.md) so --sync-indexes
    can deterministically recalculate them. Aborts on any other conflict.
    """
    res = subprocess.run(["git", "rebase", sprint_ref], cwd=current_wt, capture_output=True, text=True)
    if res.returncode == 0:
        return

    env = os.environ.copy()
    env["GIT_EDITOR"] = "true"
    allowed = set(GOVERNED_INDEX_FILES)

    for _ in range(30):
        unmerged_res = git_cmd(["diff", "--name-only", "--diff-filter=U"], cwd=current_wt, check=False)
        conflicted = [line.strip() for line in unmerged_res.stdout.splitlines() if line.strip()]
        if not conflicted or not set(conflicted).issubset(allowed):
            err_msg = res.stderr.strip() or res.stdout.strip() or f"conflicted files: {conflicted}"
            subprocess.run(["git", "rebase", "--abort"], cwd=current_wt, check=False)
            raise RuntimeError(f"Rebase onto {sprint_ref} failed with non-index conflicts: {err_msg}")

        git_cmd(["checkout", "--ours", "--"] + conflicted, cwd=current_wt)
        git_cmd(["add", "--"] + conflicted, cwd=current_wt)
        cont = subprocess.run(
            ["git", "rebase", "--continue"],
            cwd=current_wt,
            capture_output=True,
            text=True,
            env=env,
        )
        if cont.returncode == 0:
            return
        # If resolving to --ours left the rebased commit empty, skip it cleanly
        diff_cached = git_cmd(["diff", "--cached", "--quiet"], cwd=current_wt, check=False)
        still_unmerged = git_cmd(["diff", "--name-only", "--diff-filter=U"], cwd=current_wt, check=False)
        if diff_cached.returncode == 0 and not still_unmerged.stdout.strip():
            skip = subprocess.run(
                ["git", "rebase", "--skip"],
                cwd=current_wt,
                capture_output=True,
                text=True,
                env=env,
            )
            if skip.returncode == 0:
                return
            res = skip
        else:
            res = cont

    subprocess.run(["git", "rebase", "--abort"], cwd=current_wt, check=False)
    raise RuntimeError(f"Rebase onto {sprint_ref} exceeded max index conflict resolution iterations.")


def _verify_stage6_verdict_or_raise(clean_key, main_wt, verify_stage6_verdict=None):
    """
    ATT-9519 / Finding C-05 / ATT-9518 C-04:
    Refuses squash-merge if no [FINAL REVIEW (AGENT) — PASS] verdict comment exists in Jira,
    or if ticket_key is not a valid ATT-* key (closing non-numeric Stage-6 bypasses when Jira
    credentials are present).
    """
    if verify_stage6_verdict is False:
        return
    if not re.match(r"^ATT-[A-Za-z0-9_-]+$", clean_key or ""):
        raise RuntimeError(
            f"Refusing --merge-ticket with invalid ticket key '{clean_key}'; expected ATT-<N> (REQ-PRO-151.2 / C-04)."
        )
    if verify_stage6_verdict is None:
        if os.environ.get("ATT_SKIP_MERGE_VERDICT_CHECK") == "1":
            return
        has_env = os.path.exists(os.path.join(main_wt, ".env.jira")) or bool(os.environ.get("JIRA_API_TOKEN"))
        if not has_env:
            return
    if not re.match(r"^ATT-\d+$", clean_key or ""):
        raise RuntimeError(
            f"Refusing --merge-ticket with non-numeric Jira ticket key '{clean_key}' while Stage 6 verdict enforcement is active (C-04)."
        )

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    has_pass, msg = jira_util.verify_stage6_pass_verdict(clean_key)
    if not has_pass:
        raise RuntimeError(msg)
    print(f"[merge-ticket] {msg}", file=sys.stderr)


def _get_staged_files(cwd):
    """Returns repo-relative paths currently staged in the index."""
    res = git_cmd(["diff", "--cached", "--name-only"], cwd=cwd, check=True)
    return [line.strip() for line in res.stdout.splitlines() if line.strip()]


_MERGE_GATED_BUILD_FILES = frozenset({
    "app/build.gradle",
    "app/build.gradle.kts",
    "build.gradle",
    "build.gradle.kts",
    "settings.gradle",
    "settings.gradle.kts",
    "gradle.properties",
    "app/proguard-rules.pro",
})


def _validate_merge_commit_hygiene(staged_files, full_commit_msg, clean_key):
    """
    Reject un-gated chore(...) merges touching gated code/test/build files or summaries
    missing the ticket key before committing onto sprint/* (REQ-PRO-151.2 / C-04).
    """
    first_line = (full_commit_msg.strip().splitlines()[0] if full_commit_msg.strip() else "").strip()
    is_chore = bool(re.match(r"^chore\s*(?:\([^)]*\))?\s*:", first_line, re.IGNORECASE))
    has_interactive_po = bool(re.search(r"^\s*Interactive-PO\s*:\s*\S+", full_commit_msg, re.MULTILINE | re.IGNORECASE))
    gated = [
        p for p in (staged_files or [])
        if p.startswith(("app/src/", "tools/"))
        or p in _MERGE_GATED_BUILD_FILES
        or p.endswith(("Test.kt", "Test.java"))
        or (os.path.basename(p).startswith("test_") and p.endswith(".py"))
    ]
    if is_chore and gated and not has_interactive_po:
        return False, (
            f"Refusing --merge-ticket chore(...) commit '{first_line}' touching gated code/test/build path(s) "
            f"({', '.join(gated[:5])}) (REQ-PRO-151.2 / C-04)."
        )
    if re.match(r"^ATT-\d+$", clean_key or "") and not re.search(r"\bATT-\d+\b", full_commit_msg or ""):
        return False, (
            f"Refusing --merge-ticket commit summary '{first_line}' missing mandatory ATT-<N> ticket key (C-04)."
        )
    return True, ""


def _has_kotlin_or_java_changes(paths):
    """Returns True if any path in paths is a Kotlin or Java source/test file."""
    return any(str(p).strip().lower().endswith((".kt", ".java")) for p in (paths or []))


def _rollback_merge_ticket_state(
    current_wt,
    sprint_sha,
    orig_branch,
    existing_fb,
    in_feature_wt,
    detached_feat_wt=None,
):
    """
    Cleanly rolls back staged/squashed index and working-tree changes on compile smoke failure
    so sprint_ref, feature/<KEY>, and the worktree are never left in a broken or dirty state.
    """
    subprocess.run(["git", "reset", "--hard", sprint_sha], cwd=current_wt, capture_output=True, text=True, check=False)
    subprocess.run(["git", "clean", "-fd"], cwd=current_wt, capture_output=True, text=True, check=False)
    if orig_branch and orig_branch != "HEAD":
        subprocess.run(["git", "checkout", orig_branch], cwd=current_wt, capture_output=True, text=True, check=False)
    if detached_feat_wt and existing_fb and not in_feature_wt:
        subprocess.run(["git", "-C", detached_feat_wt, "checkout", existing_fb], capture_output=True, text=True, check=False)


def _run_post_squash_compile_smoke_check(current_wt, main_wt, compile_smoke_check=None):
    """
    Runs a fast incremental :app:compileDebugUnitTestKotlin smoke check on staged squashed changes
    whenever Kotlin/Java files changed (never --rerun-tasks, never -PstampGitHash=true).
    Returns (passed: bool, details: str).
    """
    if compile_smoke_check is False:
        return True, "Post-squash compile smoke check skipped (explicitly disabled)."
    if compile_smoke_check is None and os.environ.get("ATT_SKIP_MERGE_COMPILE_CHECK") == "1":
        return True, "Post-squash compile smoke check skipped (ATT_SKIP_MERGE_COMPILE_CHECK=1)."

    staged_files = _get_staged_files(current_wt)
    if not _has_kotlin_or_java_changes(staged_files):
        return True, "Post-squash compile smoke check skipped (no Kotlin/Java files changed)."

    gradlew_path = os.path.join(current_wt, "gradlew")
    if not os.path.isfile(gradlew_path):
        if compile_smoke_check is True:
            return False, f"Post-squash compile smoke check failed: gradlew not found at '{gradlew_path}'."
        return True, "Post-squash compile smoke check skipped (gradlew not present in worktree)."

    if os.path.realpath(current_wt) != os.path.realpath(main_wt):
        if os.path.exists(os.path.join(main_wt, "local.properties")):
            _ensure_warm_config_links(current_wt, (main_wt,))
        if os.path.exists(os.path.join(main_wt, "ANT-Android-SDKs", ".git")):
            _ensure_warm_submodules(current_wt, main_wt)

    cmd = ["./gradlew", ":app:compileDebugUnitTestKotlin"]
    print(f"[merge-ticket] Running incremental post-squash compile smoke check: {' '.join(cmd)}", file=sys.stderr)
    res = subprocess.run(cmd, cwd=current_wt, capture_output=True, text=True)
    if res.returncode == 0:
        return True, "Post-squash :app:compileDebugUnitTestKotlin smoke check passed."

    combined = "\n".join(part.strip() for part in (res.stdout, res.stderr) if part and part.strip())
    tail = "\n".join(combined.splitlines()[-25:]) if combined else "(no Gradle output captured)"
    return (
        False,
        f"Post-squash :app:compileDebugUnitTestKotlin failed (exit={res.returncode}); "
        f"rolled back index/working tree cleanly.\n{tail}",
    )


def _merge_ticket_impl(
    ticket_key,
    sprint=None,
    summary=None,
    cwd=None,
    agent_role=None,
    agent_model=None,
    reviewed_by=None,
    verify_stage6_verdict=None,
    compile_smoke_check=None,
):
    """
    Internal execution logic for --merge-ticket.
    Must be invoked under sprint_lock.
    """
    if cwd is None:
        cwd = os.getcwd()

    current_wt = os.path.abspath(git_cmd(["rev-parse", "--show-toplevel"], cwd=cwd).stdout.strip())
    worktrees = get_worktrees(cwd=current_wt)
    if not worktrees:
        raise RuntimeError("No git worktrees found.")

    main_wt = worktrees[0]["path"]

    # Normalize ticket key and feature branch
    clean_key = ticket_key
    if clean_key.startswith("feature/"):
        clean_key = clean_key[len("feature/"):]
    elif clean_key.startswith("feat/"):
        clean_key = clean_key[len("feat/"):]
    feature_branches = [f"feature/{clean_key}", f"feat/{clean_key}"]

    if not summary:
        summary = f"{clean_key}: Implement {clean_key}"

    # Determine / normalize sprint branch
    if not sprint:
        main_branch = worktrees[0].get("branch", "")
        if main_branch.startswith("refs/heads/sprint/"):
            sprint = main_branch[len("refs/heads/"):]
        else:
            current_branch = git_cmd(["rev-parse", "--abbrev-ref", "HEAD"], cwd=current_wt).stdout.strip()
            if current_branch.startswith("sprint/"):
                sprint = current_branch
            else:
                raise RuntimeError("Sprint branch not specified and could not be auto-detected.")

    sprint_ref = sprint
    if sprint_ref.startswith("refs/heads/"):
        sprint_ref = sprint_ref[len("refs/heads/"):]
    if not sprint_ref.startswith("sprint/"):
        sprint_ref = f"sprint/{sprint_ref}"

    res_sprint = git_cmd(["show-ref", "--verify", f"refs/heads/{sprint_ref}"], cwd=current_wt, check=False)
    if res_sprint.returncode != 0:
        raise RuntimeError(f"Local sprint branch '{sprint_ref}' does not exist.")

    # ATT-9519 / Finding C-05: Refuse squash-merge unless Stage 6 PASS verdict record exists in Jira
    _verify_stage6_verdict_or_raise(clean_key, main_wt, verify_stage6_verdict=verify_stage6_verdict)

    print(f"[merge-ticket] Merging {clean_key} into {sprint_ref}...", file=sys.stderr)
    print(f"[merge-ticket] Current worktree: {current_wt}", file=sys.stderr)
    print(f"[merge-ticket] Main worktree: {main_wt}", file=sys.stderr)

    # 1. Guard against submodule symlink corruption
    guard_submodules(current_wt)

    # Locate an existing feature branch if present (supports post-Stage-6 invocation from another worktree)
    existing_fb = None
    for fb in feature_branches:
        if git_cmd(["show-ref", "--verify", f"refs/heads/{fb}"], cwd=current_wt, check=False).returncode == 0:
            existing_fb = fb
            break

    current_branch = git_cmd(["rev-parse", "--abbrev-ref", "HEAD"], cwd=current_wt).stdout.strip()
    current_head_sha = git_cmd(["rev-parse", "HEAD"], cwd=current_wt).stdout.strip()
    in_feature_wt = True
    if existing_fb:
        feature_sha = git_cmd(["rev-parse", f"refs/heads/{existing_fb}"], cwd=current_wt).stdout.strip()
        in_feature_wt = (current_branch == existing_fb) or (
            current_branch == "HEAD" and current_head_sha == feature_sha
        )

    detached_feat_wt = None
    if existing_fb and not in_feature_wt:
        # Cross-worktree invocation: fail fast on dirty unrelated worktree (never blind git add -A)
        if _is_worktree_dirty(current_wt):
            raise RuntimeError(
                f"Current worktree '{current_wt}' has uncommitted changes; refusing cross-worktree --merge-ticket for '{clean_key}'."
            )
        feature_full_ref = f"refs/heads/{existing_fb}"
        for wt in worktrees:
            if wt.get("branch") == feature_full_ref:
                feat_wt = wt["path"]
                guard_submodules(feat_wt)
                if _is_worktree_dirty(feat_wt):
                    raise RuntimeError(
                        f"Feature worktree '{feat_wt}' on '{existing_fb}' has uncommitted changes; commit before post-Stage-6 merge."
                    )
                git_cmd(["-C", feat_wt, "checkout", "--detach", feature_full_ref], cwd=current_wt)
                detached_feat_wt = feat_wt
        git_cmd(["checkout", "--detach", feature_full_ref], cwd=current_wt)
    else:
        # 2. Detach HEAD first so uncommitted wip commit does not advance sprint_ref if already on it
        git_cmd(["checkout", "--detach", "HEAD"], cwd=current_wt)

        # 3. Stage and commit uncommitted changes in ticket's own worktree
        git_cmd(["add", "-A"], cwd=current_wt)
        guard_submodules_staged(current_wt)
        diff_cached = git_cmd(["diff", "--cached", "--quiet"], cwd=current_wt, check=False)
        if diff_cached.returncode != 0:
            git_cmd(["commit", "-m", f"wip({clean_key})"], cwd=current_wt)

    # 4. Rebase onto local sprint branch (auto-recovering conflicts strictly on governed index files)
    _rebase_onto_sprint_with_index_recovery(current_wt, sprint_ref)

    # Soft-reset onto sprint_ref to collapse all ticket changes onto a single commit
    git_cmd(["reset", "--soft", sprint_ref], cwd=current_wt)

    # 5. Recalculate living documentation master indexes if verify tool exists
    gov_tool = os.path.join(current_wt, "tools", "verify_requirement_governance.py")
    if not os.path.exists(gov_tool):
        gov_tool = os.path.join(main_wt, "tools", "verify_requirement_governance.py")

    if os.path.exists(gov_tool):
        print("[merge-ticket] Recalculating living documentation master indexes...", file=sys.stderr)
        subprocess.run([sys.executable, gov_tool, "--sync-indexes"], cwd=current_wt, check=False)

    # Explicitly stage updated living-doc indexes/shards only (no blind git add -A)
    guard_submodules(current_wt)
    _stage_living_doc_updates(current_wt)
    guard_submodules_staged(current_wt)

    # Create the single atomic commit if there are changes
    diff_final = git_cmd(["diff", "--cached", "--quiet"], cwd=current_wt, check=False)
    sprint_sha = git_cmd(["rev-parse", f"refs/heads/{sprint_ref}"], cwd=current_wt).stdout.strip()
    if diff_final.returncode != 0:
        # ATT-9898: Verify squashed Kotlin/Java changes compile before finalizing squash commit
        smoke_ok, smoke_msg = _run_post_squash_compile_smoke_check(
            current_wt, main_wt, compile_smoke_check=compile_smoke_check
        )
        if not smoke_ok:
            _rollback_merge_ticket_state(
                current_wt=current_wt,
                sprint_sha=sprint_sha,
                orig_branch=current_branch,
                existing_fb=existing_fb,
                in_feature_wt=in_feature_wt,
                detached_feat_wt=detached_feat_wt,
            )
            raise RuntimeError(smoke_msg)
        print(f"[merge-ticket] {smoke_msg}", file=sys.stderr)

        full_commit_msg = format_commit_with_trailers(
            summary, agent_role=agent_role, agent_model=agent_model, reviewed_by=reviewed_by
        )
        hyg_ok, hyg_msg = _validate_merge_commit_hygiene(
            _get_staged_files(current_wt), full_commit_msg, clean_key
        )
        if not hyg_ok:
            _rollback_merge_ticket_state(
                current_wt=current_wt,
                sprint_sha=sprint_sha,
                orig_branch=current_branch,
                existing_fb=existing_fb,
                in_feature_wt=in_feature_wt,
                detached_feat_wt=detached_feat_wt,
            )
            raise RuntimeError(hyg_msg)
        git_cmd(["commit", "-m", full_commit_msg], cwd=current_wt)
        new_sha = git_cmd(["rev-parse", "HEAD"], cwd=current_wt).stdout.strip()
    else:
        new_sha = git_cmd(["rev-parse", "HEAD"], cwd=current_wt).stdout.strip()
        print(f"[merge-ticket] Note: No staged diff detected against {sprint_ref}.", file=sys.stderr)

    # 5. Fast-forward sprint_ref without branch checkout collision
    if new_sha != sprint_sha:
        worktrees = get_worktrees(cwd=current_wt)
        sprint_full_ref = f"refs/heads/{sprint_ref}"
        sprint_worktree = None
        for wt in worktrees:
            if wt.get("branch") == sprint_full_ref:
                sprint_worktree = wt["path"]
                break

        if sprint_worktree:
            print(
                f"[merge-ticket] Fast-forwarding {sprint_ref} at worktree '{sprint_worktree}' to {new_sha[:8]}...",
                file=sys.stderr,
            )
            git_cmd(["-C", sprint_worktree, "merge", "--ff-only", new_sha], cwd=current_wt)
        else:
            print(
                f"[merge-ticket] Updating branch ref {sprint_ref} directly to {new_sha[:8]}...",
                file=sys.stderr,
            )
            git_cmd(["branch", "-f", sprint_ref, new_sha], cwd=current_wt)

    # 6. Detach any sibling worktree from feature_branches and delete them
    worktrees = get_worktrees(cwd=current_wt)
    for fb in feature_branches:
        feature_full_ref = f"refs/heads/{fb}"
        for wt in worktrees:
            if wt.get("branch") == feature_full_ref:
                wt_path = wt["path"]
                print(f"[merge-ticket] Detaching worktree '{wt_path}' from {fb}...", file=sys.stderr)
                git_cmd(["-C", wt_path, "checkout", "--detach", sprint_ref], cwd=current_wt)

        # Delete feature branch if it exists
        res_feat = git_cmd(["show-ref", "--verify", feature_full_ref], cwd=current_wt, check=False)
        if res_feat.returncode == 0:
            print(f"[merge-ticket] Deleting branch {fb}...", file=sys.stderr)
            git_cmd(["branch", "-D", fb], cwd=current_wt, check=False)

    # Clean up any temporary branches
    for temp_name in [f"temp_{clean_key}", f"temp_sprint_{clean_key}"]:
        temp_full = f"refs/heads/{temp_name}"
        if git_cmd(["show-ref", "--verify", temp_full], cwd=current_wt, check=False).returncode == 0:
            git_cmd(["branch", "-D", temp_name], cwd=current_wt, check=False)

    # Leave current worktree cleanly aligned at sprint_ref
    if current_wt == main_wt:
        git_cmd(["checkout", sprint_ref], cwd=current_wt, check=False)
    else:
        git_cmd(["checkout", "--detach", sprint_ref], cwd=current_wt, check=False)

    print(f"[merge-ticket] Successfully merged {clean_key} onto {sprint_ref} ({new_sha[:8]}).", file=sys.stderr)
    return 0


def run_merge_ticket(
    ticket_key,
    sprint=None,
    summary=None,
    cwd=None,
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
    agent_role=None,
    agent_model=None,
    reviewed_by=None,
    verify_stage6_verdict=None,
    compile_smoke_check=None,
):
    """
    Deterministically squash-merges ticket_key onto sprint branch under exclusive POSIX flock.
    """
    with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
        return _merge_ticket_impl(
            ticket_key,
            sprint=sprint,
            summary=summary,
            cwd=cwd,
            agent_role=agent_role,
            agent_model=agent_model,
            reviewed_by=reviewed_by,
            verify_stage6_verdict=verify_stage6_verdict,
            compile_smoke_check=compile_smoke_check,
        )


def _git_common_dir(wt_path):
    """Returns the resolved git common dir for a worktree path."""
    raw = git_cmd(["rev-parse", "--git-common-dir"], cwd=wt_path).stdout.strip()
    if not os.path.isabs(raw):
        raw = os.path.join(wt_path, raw)
    return os.path.realpath(raw)


def _ensure_warm_submodules(warm_wt, main_wt):
    """Initializes ANT-Android-SDKs as a clean git submodule without symlinks."""
    gitmodules_path = os.path.join(warm_wt, ".gitmodules")
    if not os.path.isfile(gitmodules_path):
        return
    with open(gitmodules_path, "r", encoding="utf-8", errors="replace") as f:
        if "ANT-Android-SDKs" not in f.read():
            return

    guard_submodules(warm_wt)
    sdk_dir = os.path.join(warm_wt, "ANT-Android-SDKs")
    sdk_git = os.path.join(sdk_dir, ".git")
    sdk_readme = os.path.join(sdk_dir, "README.md")

    # Clean stale non-submodule symlink container before git submodule update
    if os.path.isdir(sdk_dir) and not os.path.exists(sdk_git) and not os.path.isfile(sdk_readme):
        shutil.rmtree(sdk_dir, ignore_errors=True)

    ref_sdk = os.path.join(main_wt, "ANT-Android-SDKs")
    needs_init = not os.path.isfile(sdk_readme)
    if not needs_init:
        status_res = git_cmd(["status", "--porcelain", "--", "ANT-Android-SDKs"], cwd=warm_wt, check=False)
        needs_init = status_res.returncode == 0 and bool(status_res.stdout.strip())

    if needs_init:
        sub_cmd = ["submodule", "update", "--init"]
        if os.path.isdir(ref_sdk) and os.path.exists(os.path.join(ref_sdk, ".git")):
            sub_cmd.extend(["--reference", ref_sdk])
        sub_cmd.append("ANT-Android-SDKs")
        git_cmd(sub_cmd, cwd=warm_wt)


def _ensure_warm_config_links(warm_wt, search_roots):
    """Links ignored local Gradle/Jira config files into warm_wt when present in main/caller worktree."""
    for cfg_name in WARM_CONFIG_SYMLINKS:
        dst = os.path.join(warm_wt, cfg_name)
        if os.path.lexists(dst):
            if os.path.islink(dst) and not os.path.exists(dst):
                os.unlink(dst)
            else:
                continue
        for root in search_roots:
            cand = os.path.join(root, cfg_name)
            if os.path.exists(cand):
                os.symlink(os.path.realpath(cand), dst)
                break


def prepare_warm_verify_worktree(ref="HEAD", warm_dir=None, cwd=None):
    """
    Prepares or reuses a persistent detached-HEAD warm verify worktree (default
    ~/.cache/att_wt_verify_warm) checked out to `ref`, preserving ignored build
    outputs (app/build/, .gradle/, .kotlin/) without touching feature/* or sprint/* branches.
    Must be called under sprint_lock.
    """
    caller_cwd = os.path.abspath(cwd or os.getcwd())
    current_wt = os.path.abspath(git_cmd(["rev-parse", "--show-toplevel"], cwd=caller_cwd).stdout.strip())
    worktrees = get_worktrees(cwd=current_wt)
    if not worktrees:
        raise RuntimeError("No git worktrees found.")
    main_wt = worktrees[0]["path"]

    target_ref = (ref or "HEAD").strip()
    target_sha = git_cmd(["rev-parse", "--verify", f"{target_ref}^{{commit}}"], cwd=current_wt).stdout.strip()

    raw_warm = warm_dir or os.environ.get(WARM_WORKTREE_ENV_VAR) or DEFAULT_WARM_VERIFY_WORKTREE
    warm_wt = os.path.abspath(os.path.expanduser(raw_warm))

    real_warm = os.path.realpath(warm_wt)
    if real_warm in (os.path.realpath(main_wt), os.path.realpath(current_wt)):
        raise RuntimeError(
            f"Warm verify worktree path '{warm_wt}' must be separate from main/caller worktrees."
        )
    for wt in worktrees:
        if os.path.realpath(wt["path"]) == real_warm and wt.get("branch"):
            raise RuntimeError(
                f"Refusing to reuse '{warm_wt}' as warm verify worktree because branch "
                f"'{wt['branch']}' is checked out there."
            )

    if os.path.exists(warm_wt):
        common_cur = _git_common_dir(current_wt)
        res_warm = git_cmd(["rev-parse", "--git-common-dir"], cwd=warm_wt, check=False)
        if res_warm.returncode != 0:
            raise RuntimeError(f"Warm verify path '{warm_wt}' exists but is not a git worktree.")
        if _git_common_dir(warm_wt) != common_cur:
            raise RuntimeError(
                f"Warm verify worktree '{warm_wt}' belongs to a different git repository."
            )
        subprocess.run(["git", "-C", warm_wt, "rebase", "--abort"], capture_output=True)
        subprocess.run(["git", "-C", warm_wt, "merge", "--abort"], capture_output=True)
        guard_submodules(warm_wt)
        git_cmd(["checkout", "--detach", "--force", target_sha], cwd=warm_wt)
        # Clean untracked non-ignored files only (never -x, preserving app/build/, .gradle/, .kotlin/)
        git_cmd(["clean", "-fd"], cwd=warm_wt)
    else:
        git_cmd(["worktree", "prune"], cwd=current_wt, check=False)
        parent_dir = os.path.dirname(warm_wt)
        if parent_dir:
            os.makedirs(parent_dir, exist_ok=True)
        git_cmd(["worktree", "add", "--detach", warm_wt, target_sha], cwd=current_wt)

    _ensure_warm_submodules(warm_wt, main_wt)
    _ensure_warm_config_links(warm_wt, (main_wt, current_wt))

    actual_sha = git_cmd(["rev-parse", "HEAD"], cwd=warm_wt).stdout.strip()
    actual_abbrev = git_cmd(["rev-parse", "--abbrev-ref", "HEAD"], cwd=warm_wt).stdout.strip()
    if actual_sha != target_sha or actual_abbrev != "HEAD":
        raise RuntimeError(
            f"Warm verify worktree '{warm_wt}' failed detached checkout check "
            f"(HEAD={actual_sha}, abbrev={actual_abbrev}, expected={target_sha})."
        )

    return {"warm_dir": warm_wt, "commit_sha": target_sha, "ref": target_ref}


def run_in_warm_worktree(
    cmd=None,
    ref="HEAD",
    warm_dir=None,
    cwd=None,
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
    cmd_timeout_sec=None,
):
    """
    Prepares the persistent warm verify worktree at `ref` (detached HEAD) under flock
    and optionally executes `cmd` inside it, propagating its exit code (124 on cmd timeout).
    """
    if cmd_timeout_sec is not None and float(cmd_timeout_sec) <= 0.0:
        raise ValueError(f"cmd_timeout_sec must be > 0, got {cmd_timeout_sec}")
    with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
        info = prepare_warm_verify_worktree(ref=ref, warm_dir=warm_dir, cwd=cwd)
        print(
            f"[verify-warm] Prepared detached {info['ref']} ({info['commit_sha'][:8]}) at {info['warm_dir']}",
            file=sys.stderr,
            flush=True,
        )
        if not cmd:
            print(info["warm_dir"])
            return 0
        return _run_subprocess(
            cmd,
            cwd=info["warm_dir"],
            cmd_timeout_sec=cmd_timeout_sec,
        )


def main():
    parser = argparse.ArgumentParser(
        description="POSIX flock serialization wrapper for parallel sprint execution (REQ-PRO-041.2).",
        usage="%(prog)s [options] [--] <command> [args...]",
    )
    parser.add_argument(
        "--lock-file",
        default=os.environ.get("ATT_LOCK_FILE", DEFAULT_LOCK_FILE),
        help=f"Path to lock file (default: {DEFAULT_LOCK_FILE} or $ATT_LOCK_FILE).",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=float(os.environ.get("ATT_LOCK_TIMEOUT", DEFAULT_TIMEOUT_SEC)),
        help=f"Timeout in seconds waiting for lock (default: {DEFAULT_TIMEOUT_SEC}s or $ATT_LOCK_TIMEOUT).",
    )
    parser.add_argument(
        "--cmd-timeout",
        type=float,
        default=None,
        metavar="SEC",
        help="Optional timeout in seconds for the wrapped command itself (terminates child process tree cleanly, exits 124, and releases lock without PTY SIGTTOU).",
    )
    parser.add_argument(
        "--check-status",
        action="store_true",
        help="Check whether lock is currently held and exit (0=unlocked, 1=locked).",
    )
    parser.add_argument(
        "--merge-ticket",
        metavar="KEY",
        help="Deterministically squash-merge ticket KEY onto the sprint branch under flock.",
    )
    parser.add_argument(
        "--sprint",
        help="Sprint branch name (e.g. sprint/2026-46.3). Defaults to active sprint branch.",
    )
    parser.add_argument(
        "--summary",
        help="Atomic commit summary for the merged ticket.",
    )
    parser.add_argument(
        "--agent-role",
        default=None,
        help="Producing agent role for commit trailer (REQ-PRO-108.3).",
    )
    parser.add_argument(
        "--agent-model",
        default=None,
        help="Producing agent model tier for commit trailer (REQ-PRO-108.3).",
    )
    parser.add_argument(
        "--reviewed-by",
        default=None,
        help="Reviewer identity for commit trailer (REQ-PRO-108.3).",
    )
    parser.add_argument(
        "--skip-verdict-check",
        action="store_true",
        help="Bypass mandatory Stage 6 PASS Jira verdict verification (only for isolated tests / PO deviation).",
    )
    parser.add_argument(
        "--verify-warm",
        action="store_true",
        help="Prepare/reuse persistent warm verify worktree (~/.cache/att_wt_verify_warm) detached at --ref under flock and run command inside it.",
    )
    parser.add_argument(
        "--ref",
        default="HEAD",
        help="Git ref/branch/SHA to check out detached in warm verify worktree (default: HEAD).",
    )
    parser.add_argument(
        "--warm-dir",
        default=None,
        help=f"Warm verify worktree path override (default: {DEFAULT_WARM_VERIFY_WORKTREE} or ${WARM_WORKTREE_ENV_VAR}).",
    )
    parser.add_argument(
        "cmd",
        nargs=argparse.REMAINDER,
        help="Command to run under lock.",
    )

    args = parser.parse_args()

    if args.cmd_timeout is not None and args.cmd_timeout <= 0.0:
        parser.error("--cmd-timeout must be > 0")

    if args.check_status:
        busy = is_lock_busy(args.lock_file)
        if busy:
            print(f"LOCKED: {args.lock_file} is held by another process.")
            sys.exit(1)
        else:
            print(f"UNLOCKED: {args.lock_file} is free.")
            sys.exit(0)

    if args.merge_ticket:
        try:
            ret = run_merge_ticket(
                ticket_key=args.merge_ticket,
                sprint=args.sprint,
                summary=args.summary,
                lock_path=args.lock_file,
                timeout_sec=args.timeout,
                agent_role=args.agent_role,
                agent_model=args.agent_model,
                reviewed_by=args.reviewed_by,
                verify_stage6_verdict=(False if args.skip_verdict_check else None),
            )
            sys.exit(ret)
        except TimeoutError as te:
            print(f"ERROR: {te}", file=sys.stderr)
            sys.exit(124)
        except Exception as exc:
            print(f"ERROR: Failed to merge ticket {args.merge_ticket}: {exc}", file=sys.stderr)
            sys.exit(1)

    cmd = args.cmd
    if cmd and cmd[0] == "--":
        cmd = cmd[1:]

    if args.verify_warm:
        try:
            ret = run_in_warm_worktree(
                cmd=cmd,
                ref=args.ref,
                warm_dir=args.warm_dir,
                lock_path=args.lock_file,
                timeout_sec=args.timeout,
                cmd_timeout_sec=args.cmd_timeout,
            )
            sys.exit(ret)
        except TimeoutError as te:
            print(f"ERROR: {te}", file=sys.stderr)
            sys.exit(124)
        except Exception as exc:
            print(f"ERROR: Failed warm verify execution: {exc}", file=sys.stderr)
            sys.exit(1)

    if not cmd:
        parser.print_help(sys.stderr)
        sys.exit(2)

    try:
        ret = run_locked(
            cmd,
            lock_path=args.lock_file,
            timeout_sec=args.timeout,
            cmd_timeout_sec=args.cmd_timeout,
        )
        sys.exit(ret)
    except TimeoutError as te:
        print(f"ERROR: {te}", file=sys.stderr)
        sys.exit(124)
    except Exception as exc:
        print(f"ERROR: Failed to run command under lock: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
