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
import hashlib
import importlib.util
import json
import math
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
DEFAULT_MERGE_TIMEOUT_SEC = 1800.0
POLL_INTERVAL_SEC = 0.25
CMD_TIMEOUT_EXIT_CODE = 124
DEFAULT_WARM_VERIFY_WORKTREE = os.path.expanduser("~/.cache/att_wt_verify_warm")
WARM_WORKTREE_ENV_VAR = "ATT_WARM_VERIFY_WORKTREE"
WARM_CONFIG_SYMLINKS = (
    "local.properties",
    "secrets.properties",
    ".env.jira",
    ".env.jira.agent1",
    ".env.jira.agent2",
    ".env.jira.coordinator",
    ".env.jira.qa",
)
SPRINT_LOCK_ENV_VAR = "ATT_SPRINT_LOCK_HELD"
SPRINT_LOCK_OWNER_PID_ENV_VAR = "ATT_SPRINT_LOCK_OWNER_PID"
SPRINT_LOCK_PATH_ENV_VAR = "ATT_SPRINT_LOCK_PATH"
POST_SQUASH_COMPILE_TIMEOUT_SEC = 900.0
POST_SQUASH_COMPILE_TIMEOUT_ENV_VAR = "ATT_POST_SQUASH_COMPILE_TIMEOUT"
DEFAULT_GIT_CMD_TIMEOUT_SEC = 120.0
DEFAULT_REPO_WORKTREE_MARKERS = (
    "att_wt_verify_warm",
    "aTrainingTracker",
    ".gemini/antigravity/worktrees/",
)
DEFAULT_PROCESS_GRACE_SEC = 1.0
KOTLIN_COMPILE_DAEMON_MAIN_CLASS = "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"
GRADLE_LIVE_PARENT_MAIN_CLASSES = frozenset({
    "org.gradle.launcher.daemon.bootstrap.GradleDaemon",
    "org.gradle.launcher.GradleMain",
    "org.gradle.wrapper.GradleWrapperMain",
})
DEFAULT_KOTLIN_THRASH_OLD_PCT = 98.0
DEFAULT_KOTLIN_THRASH_MIN_SAMPLES = 2
DEFAULT_KOTLIN_THRASH_SAMPLE_INTERVAL_SEC = 1.5
DEFAULT_KOTLIN_WATCHDOG_POLL_SEC = 10.0
DEFAULT_KOTLIN_WATCHDOG_MIN_SAMPLES = 3
DEFAULT_KOTLIN_WATCHDOG_MIN_FGC_DELTA = 2


class _SignalInterrupt(BaseException):
    """Internal signal exception so finally/lock cleanup runs on SIGTERM/SIGINT."""

    def __init__(self, signum):
        super().__init__(f"Received termination signal {signum}")
        self.signum = signum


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


def _normalize_lock_path(lock_path):
    return os.path.realpath(os.path.abspath(str(lock_path)))


def _same_lock_path(path_a, path_b):
    return _normalize_lock_path(path_a) == _normalize_lock_path(path_b)


def _is_ancestor_pid(target_pid):
    """Returns True if target_pid (> 1) is an active ancestor of the current process."""
    if not isinstance(target_pid, int) or target_pid <= 1:
        return False
    cur = os.getpid()
    seen = set()
    while cur > 1 and cur not in seen:
        seen.add(cur)
        try:
            with open(f"/proc/{cur}/stat", "r", encoding="utf-8") as fh:
                stat_txt = fh.read()
            rparen = stat_txt.rfind(")")
            if rparen < 0:
                return False
            fields = stat_txt[rparen + 2:].split()
            ppid = int(fields[1])
        except (OSError, ValueError, IndexError):
            return False
        if ppid == target_pid:
            return True
        cur = ppid
    return False


def _is_flock_held_externally(lock_path):
    """Returns True if another process currently holds an exclusive flock on lock_path."""
    if not os.path.exists(lock_path):
        return False
    try:
        fd = os.open(lock_path, os.O_RDWR, 0o600)
    except OSError:
        return False
    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        fcntl.flock(fd, fcntl.LOCK_UN)
        return False
    except OSError as exc:
        if exc.errno in (errno.EACCES, errno.EAGAIN, errno.EWOULDBLOCK):
            return True
        return False
    finally:
        try:
            os.close(fd)
        except OSError:
            pass


def _is_reentrant_sprint_lock(lock_path):
    """Allow re-entrancy only for the default lock bound to this PID or an active ancestor holding the flock."""
    if not _same_lock_path(lock_path, DEFAULT_LOCK_FILE):
        return False
    if os.environ.get(SPRINT_LOCK_ENV_VAR) != "1":
        return False
    owner_raw = (os.environ.get(SPRINT_LOCK_OWNER_PID_ENV_VAR) or "").strip()
    if not owner_raw:
        return False
    try:
        owner_pid = int(owner_raw)
    except ValueError:
        return False
    env_path = (os.environ.get(SPRINT_LOCK_PATH_ENV_VAR) or "").strip()
    if env_path and not _same_lock_path(env_path, lock_path):
        return False
    if owner_pid == os.getpid():
        return True
    return _is_ancestor_pid(owner_pid) and _is_flock_held_externally(lock_path)


def _audit_skip_merge_env(env_var, context_label):
    """Fail closed unless non-empty ATT_SKIP_MERGE_REASON is provided, and emit an audit warning."""
    reason = (os.environ.get("ATT_SKIP_MERGE_REASON") or "").strip()
    if not reason:
        raise RuntimeError(
            f"Refusing unaudited {env_var}=1 bypass for {context_label}: "
            f"set non-empty ATT_SKIP_MERGE_REASON to document the override (REQ-PRO-181.2)."
        )
    print(
        f"[merge-ticket][AUDIT-BYPASS] {env_var}=1 active for {context_label} (reason={reason})",
        file=sys.stderr,
        flush=True,
    )
    return f"{env_var} ({reason})"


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

    if _is_reentrant_sprint_lock(lock_path):
        yield -1
        return

    fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o600)
    try:
        os.fchmod(fd, 0o600)
    except OSError:
        pass
    acquired = False
    is_default_lock = _same_lock_path(lock_path, DEFAULT_LOCK_FILE)
    prev_env = os.environ.get(SPRINT_LOCK_ENV_VAR)
    prev_pid_env = os.environ.get(SPRINT_LOCK_OWNER_PID_ENV_VAR)
    prev_path_env = os.environ.get(SPRINT_LOCK_PATH_ENV_VAR)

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

        if is_default_lock:
            os.environ[SPRINT_LOCK_ENV_VAR] = "1"
            os.environ[SPRINT_LOCK_OWNER_PID_ENV_VAR] = str(os.getpid())
            os.environ[SPRINT_LOCK_PATH_ENV_VAR] = _normalize_lock_path(lock_path)
        yield fd
    finally:
        if acquired and is_default_lock:
            for env_key, prev_val in (
                (SPRINT_LOCK_ENV_VAR, prev_env),
                (SPRINT_LOCK_OWNER_PID_ENV_VAR, prev_pid_env),
                (SPRINT_LOCK_PATH_ENV_VAR, prev_path_env),
            ):
                if prev_val is None:
                    os.environ.pop(env_key, None)
                else:
                    os.environ[env_key] = prev_val
        if acquired:
            try:
                fcntl.flock(fd, fcntl.LOCK_UN)
            except OSError:
                pass
        try:
            os.close(fd)
        except OSError:
            pass


def _is_process_group_alive(pgid):
    """Returns True if any non-reaped process remains in POSIX process group pgid."""
    if pgid is None or not hasattr(os, "killpg"):
        return False
    try:
        os.killpg(pgid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    except OSError:
        return False


def _terminate_process_group(proc, pgid=None, grace_sec=DEFAULT_PROCESS_GRACE_SEC):
    """
    Terminates the entire child process group (SIGTERM, bounded wait checking both
    leader and group liveness, then SIGKILL fallback) before reaping.
    """
    proc_exited = proc.poll() is not None
    if pgid is not None and hasattr(os, "killpg"):
        if proc_exited and not _is_process_group_alive(pgid):
            return
        try:
            os.killpg(pgid, signal.SIGTERM)
        except (ProcessLookupError, PermissionError, OSError):
            pass

        deadline = time.monotonic() + max(0.0, float(grace_sec))
        while time.monotonic() < deadline:
            proc_exited = proc.poll() is not None
            if proc_exited and not _is_process_group_alive(pgid):
                break
            time.sleep(min(0.02, max(0.0, deadline - time.monotonic())))

        proc_exited = proc.poll() is not None
        if not proc_exited or _is_process_group_alive(pgid):
            try:
                os.killpg(pgid, signal.SIGKILL)
            except (ProcessLookupError, PermissionError, OSError):
                pass
    else:
        if proc_exited:
            return
        try:
            proc.terminate()
        except OSError:
            pass
        deadline = time.monotonic() + max(0.0, float(grace_sec))
        while proc.poll() is None and time.monotonic() < deadline:
            time.sleep(min(0.02, max(0.0, deadline - time.monotonic())))
        if proc.poll() is None:
            try:
                proc.kill()
            except OSError:
                pass

    try:
        proc.wait(timeout=2.0)
    except (subprocess.TimeoutExpired, OSError):
        pass


def _is_gradle_command(cmd):
    """Returns True when cmd invokes gradlew/gradle directly or inside a shell snippet."""
    if not cmd:
        return False
    if isinstance(cmd, (list, tuple)):
        head_base = os.path.basename(str(cmd[0])).lower()
        if head_base in ("gradlew", "gradlew.bat", "gradle"):
            return True
        if head_base in _WRAPPER_SHELLS:
            return any(
                re.search(r"(?:^|[\s;|&/])gradlew(?:\.bat)?(?:\s|$)", str(arg))
                for arg in cmd[1:]
            )
        return False
    return bool(re.search(r"(?:^|[\s;|&/])gradlew(?:\.bat)?(?:\s|$)", str(cmd)))


def _run_subprocess(
    cmd,
    cwd=None,
    cmd_timeout_sec=None,
    kotlin_watchdog=None,
    watchdog_poll_sec=DEFAULT_KOTLIN_WATCHDOG_POLL_SEC,
    watchdog_min_samples=DEFAULT_KOTLIN_WATCHDOG_MIN_SAMPLES,
    watchdog_min_fgc_delta=DEFAULT_KOTLIN_WATCHDOG_MIN_FGC_DELTA,
    watchdog_old_threshold_pct=DEFAULT_KOTLIN_THRASH_OLD_PCT,
    watchdog_proc_root="/proc",
    watchdog_jstat_bin=None,
    watchdog_run_fn=None,
    watchdog_kill_fn=None,
):
    """
    Runs cmd with stdin=DEVNULL in its own session (preventing PTY SIGTTIN/SIGTTOU
    lock wedges), propagates SIGTERM/SIGINT to the child process group while
    cleanly restoring previous signal handlers, and enforces optional cmd_timeout_sec.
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

    use_watchdog = (
        kotlin_watchdog
        if kotlin_watchdog is not None
        else (
            _is_gradle_command(cmd)
            and os.environ.get("ATT_DISABLE_KOTLIN_DAEMON_GUARD") != "1"
        )
    )
    watchdog = None
    if use_watchdog:
        watchdog = _KotlinDaemonWatchdog(
            poll_interval_sec=watchdog_poll_sec,
            min_samples=watchdog_min_samples,
            min_fgc_delta=watchdog_min_fgc_delta,
            old_threshold_pct=watchdog_old_threshold_pct,
            proc_root=watchdog_proc_root,
            jstat_bin=watchdog_jstat_bin,
            run_fn=watchdog_run_fn,
            kill_fn=watchdog_kill_fn,
        )
        watchdog.start()

    installed_handlers = {}
    if threading.current_thread() is threading.main_thread():
        def _on_signal(signum, _frame):
            raise _SignalInterrupt(signum)

        for sig_name in ("SIGINT", "SIGTERM"):
            sig = getattr(signal, sig_name, None)
            if sig is None:
                continue
            prev_handler = signal.getsignal(sig)
            if prev_handler == signal.SIG_IGN:
                continue
            installed_handlers[sig] = prev_handler
            signal.signal(sig, _on_signal)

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
    except _SignalInterrupt as sig_exc:
        # Ignore re-entrant termination signals while tearing down the child group.
        for sig in installed_handlers:
            signal.signal(sig, signal.SIG_IGN)
        _terminate_process_group(proc, pgid=pgid)
        if sig_exc.signum == getattr(signal, "SIGINT", None):
            raise KeyboardInterrupt from sig_exc
        raise
    except BaseException:
        _terminate_process_group(proc, pgid=pgid)
        raise
    finally:
        if watchdog is not None:
            watchdog.stop()
        for sig, prev_handler in installed_handlers.items():
            signal.signal(sig, prev_handler)


def is_lock_busy(lock_path=DEFAULT_LOCK_FILE):
    """Returns True if the lock is currently held by another process."""
    if not os.path.exists(lock_path):
        return False
    try:
        fd = os.open(lock_path, os.O_RDWR, 0o600)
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
    guard_active = (
        _is_gradle_command(cmd)
        and os.environ.get("ATT_DISABLE_KOTLIN_DAEMON_GUARD") != "1"
    )
    with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
        if guard_active:
            guard_kotlin_compile_daemons()
        try:
            return _run_subprocess(cmd, cmd_timeout_sec=cmd_timeout_sec)
        finally:
            if guard_active:
                guard_kotlin_compile_daemons()


def git_cmd(args, cwd=None, check=True, timeout=DEFAULT_GIT_CMD_TIMEOUT_SEC):
    """Executes a git command with output capture, bounded timeout, and error checking."""
    cmd = ["git"] + args
    res = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)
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
            subprocess.run(["git", "checkout", "HEAD", "--", "ANT-Android-SDKs"], cwd=cwd, check=False, timeout=60)
        except OSError:
            pass


def guard_submodules_staged(cwd):
    """Unstages ANT-Android-SDKs if staged as a symlink (mode 120000)."""
    res = subprocess.run(["git", "diff", "--cached", "--raw"], cwd=cwd, capture_output=True, text=True, timeout=60)
    if res.returncode == 0:
        for line in res.stdout.splitlines():
            if "ANT-Android-SDKs" in line and "120000" in line:
                print("[merge-ticket] Resetting staged symlink for ANT-Android-SDKs...", file=sys.stderr)
                subprocess.run(["git", "reset", "HEAD", "--", "ANT-Android-SDKs"], cwd=cwd, check=False, timeout=60)
                break


_TRAILER_TICKET_OR_SPEC_RE = re.compile(r"\b(?:ATT-\d+|REQ-[A-Z]+-\d+|TST-[A-Z]+-\d+)\b", re.IGNORECASE)
_TRAILER_CONTAINER_RE = re.compile(r"^\s*[\[\{].*[\]\}]\s*$")
_KNOWN_MODEL_IN_ROLE_RE = re.compile(
    r"^(?:flash|pro|unspecified|(?:gemini|claude|gpt|sonnet|opus|haiku)-[a-z0-9._-]+)$",
    re.IGNORECASE,
)
_KNOWN_ROLE_IN_MODEL_RE = re.compile(
    r"^(?:agent1|agent2|coordinator|qa|human|agent\s*2(?:\s*\([^)]*\))?)$",
    re.IGNORECASE,
)
_SYNTHETIC_HUMAN_APPROVED_RE = re.compile(
    r"^(?:agent1|agent2|coordinator|qa|ai(?:\s+agent)?|antigravity|auto|bot|none|n/a|tbd|pending|unspecified|flash|pro|(?:gemini|claude|gpt)-[a-z0-9._-]+)$",
    re.IGNORECASE,
)
_TRAILER_LINE_RE = re.compile(r"^(Agent-Role|Agent-Model|Reviewed-by|Human-Approved):(.*)$")
_INTERACTIVE_PO_LINE_RE = re.compile(r"^\s*Interactive-PO\s*:\s*\S+", re.MULTILINE | re.IGNORECASE)
_REVIEWED_BY_VENDOR_MODEL_RE = re.compile(
    r"\b([a-z][a-z0-9_-]*)/([a-z0-9][a-z0-9._-]*)\b",
    re.IGNORECASE,
)
_UNSPECIFIED_MODEL_TOKENS = frozenset({"", "unspecified", "none", "null", "unknown", "n/a", "tbd", "pending"})
_KNOWN_PLAN_MODEL_METADATA = {
    "MODEL_PLACEHOLDER_M402": {"vendor": "anthropic", "model": "claude-opus-5-5-high"},
    "MODEL_PLACEHOLDER_M405": {"vendor": "anthropic", "model": "claude-sonnet-5-5-high"},
    "MODEL_PLACEHOLDER_M532": {"vendor": "google", "model": "gemini-4-neon-high"},
    "MODEL_PLACEHOLDER_M530": {"vendor": "google", "model": "gemini-4-flash"},
    "MODEL_PLACEHOLDER_M562": {"vendor": "google", "model": "gemini-helium-tiered-xhigh"},
}


def _infer_vendor_for_model(model_name):
    """Infer canonical AI vendor ('anthropic', 'google', 'openai', 'human') from model ID or placeholder."""
    raw = str(model_name or "").strip()
    if not raw:
        return None
    if raw in _KNOWN_PLAN_MODEL_METADATA:
        return _KNOWN_PLAN_MODEL_METADATA[raw]["vendor"]
    low = raw.lower()
    if low in _UNSPECIFIED_MODEL_TOKENS:
        return None
    if "/" in low:
        prefix = low.split("/", 1)[0].strip()
        if prefix in ("anthropic", "google", "openai", "human"):
            return prefix
    if low.startswith(("claude-", "sonnet-", "opus-", "haiku-")):
        return "anthropic"
    if low.startswith("gemini-") or low in ("flash", "pro", "flash-lite", "flash_lite", "hydrogen", "helium"):
        return "google"
    if low.startswith("gpt-"):
        return "openai"
    if low == "human-only":
        return "human"
    return None


def _is_unspecified_model_value(raw_val):
    """Return True if a model trailer value is missing, unspecified, or has an unspecified component."""
    cleaned = (raw_val or "").strip().lower()
    if cleaned in _UNSPECIFIED_MODEL_TOKENS:
        return True
    if "/" in cleaned:
        parts = [p.strip() for p in cleaned.split("/", 1)]
        if any(p in _UNSPECIFIED_MODEL_TOKENS for p in parts):
            return True
    return False


def _has_vendor_qualified_reviewed_by(raw_val):
    """Return True iff Reviewed-by carries a non-unspecified '<vendor>/<model>' token."""
    cleaned = (raw_val or "").strip()
    if not cleaned or cleaned.lower() in _UNSPECIFIED_MODEL_TOKENS:
        return False
    for m in _REVIEWED_BY_VENDOR_MODEL_RE.finditer(cleaned):
        vendor = m.group(1).strip().lower()
        model = m.group(2).strip().lower()
        if (
            len(vendor) >= 2
            and len(model) >= 2
            and m.group(0).lower() != "n/a"
            and vendor not in _UNSPECIFIED_MODEL_TOKENS
            and model not in _UNSPECIFIED_MODEL_TOKENS
        ):
            return True
    return False


def _validate_and_clean_trailer_value(field_name, value):
    """
    Validates a commit trailer value so shifted/misaligned fields (e.g. ATT-* keys in Agent-Role,
    ['REQ-*'] in Agent-Model, ['TST-*'] in Reviewed-by, or synthetic Human-Approved) fail closed.
    """
    if not isinstance(value, str):
        raise ValueError(
            f"Trailer '{field_name}' expects a string value, got {type(value).__name__}: {value!r}"
        )
    if "\n" in value or "\r" in value:
        raise ValueError(f"Trailer '{field_name}' must be single-line (no newlines).")
    cleaned = value.strip()
    if not cleaned:
        raise ValueError(f"Trailer '{field_name}' cannot be empty.")
    if _TRAILER_CONTAINER_RE.match(cleaned):
        raise ValueError(f"Trailer '{field_name}' contains a shifted container literal: '{cleaned}'.")
    if _TRAILER_TICKET_OR_SPEC_RE.search(cleaned):
        raise ValueError(
            f"Trailer '{field_name}' contains a shifted ticket/REQ/TST identifier: '{cleaned}'."
        )
    if field_name == "Agent-Role":
        if _KNOWN_MODEL_IN_ROLE_RE.match(cleaned) or "reviewer" in cleaned.lower():
            raise ValueError(f"Trailer 'Agent-Role' appears shifted to a model/reviewer value: '{cleaned}'.")
    elif field_name == "Agent-Model":
        if _KNOWN_ROLE_IN_MODEL_RE.match(cleaned) or "reviewer" in cleaned.lower():
            raise ValueError(f"Trailer 'Agent-Model' appears shifted to a role/reviewer value: '{cleaned}'.")
    elif field_name == "Human-Approved":
        if _SYNTHETIC_HUMAN_APPROVED_RE.match(cleaned):
            raise ValueError(
                f"Trailer 'Human-Approved' rejects synthetic/non-human approver '{cleaned}'."
            )
    return cleaned


def _format_reviewed_by_value(reviewed_by=None, reviewer_vendor=None, reviewer_model=None):
    """Formats the Reviewed-by trailer using explicit reviewer or Stage 6 vendor/model provenance."""
    if reviewed_by is not None and not isinstance(reviewed_by, str):
        raise ValueError(f"Trailer 'Reviewed-by' expects a string, got {type(reviewed_by).__name__}.")
    if reviewer_vendor is not None and not isinstance(reviewer_vendor, str):
        raise ValueError(f"reviewer_vendor expects a string, got {type(reviewer_vendor).__name__}.")
    if reviewer_model is not None and not isinstance(reviewer_model, str):
        raise ValueError(f"reviewer_model expects a string, got {type(reviewer_model).__name__}.")

    explicit_rev = (reviewed_by or "").strip() or (os.environ.get("REVIEWED_BY") or "").strip() or None
    vendor_clean = (
        (reviewer_vendor or "").strip()
        or (os.environ.get("REVIEWER_VENDOR") or "").strip()
        or (os.environ.get("STAGE6_REVIEWER_VENDOR") or "").strip()
        or None
    )
    model_clean = (
        (reviewer_model or "").strip()
        or (os.environ.get("REVIEWER_MODEL") or "").strip()
        or (os.environ.get("STAGE6_REVIEWER_MODEL") or "").strip()
        or None
    )

    if vendor_clean and vendor_clean.lower() in ("none", "null"):
        vendor_clean = None
    if model_clean and model_clean.lower() in ("none", "null"):
        model_clean = None

    if vendor_clean is not None:
        vendor_clean = _validate_and_clean_trailer_value("reviewer_vendor", vendor_clean)
    if model_clean is not None:
        model_clean = _validate_and_clean_trailer_value("reviewer_model", model_clean)

    if model_clean and model_clean.lower() not in _UNSPECIFIED_MODEL_TOKENS and (
        not vendor_clean or vendor_clean.lower() in _UNSPECIFIED_MODEL_TOKENS
    ):
        inferred_vendor = _infer_vendor_for_model(model_clean)
        if inferred_vendor:
            vendor_clean = inferred_vendor

    prov_tag = None
    if vendor_clean and model_clean:
        prov_tag = (
            "unspecified"
            if vendor_clean.lower() == "unspecified" and model_clean.lower() == "unspecified"
            else f"{vendor_clean}/{model_clean}"
        )
    elif model_clean:
        prov_tag = model_clean
    elif vendor_clean:
        prov_tag = f"{vendor_clean}/unspecified" if vendor_clean.lower() != "unspecified" else "unspecified"

    if explicit_rev:
        base_rev = _validate_and_clean_trailer_value("Reviewed-by", explicit_rev)
        if prov_tag and prov_tag.lower() != "unspecified":
            has_model = model_clean and model_clean.lower() != "unspecified" and model_clean in base_rev
            has_prov = prov_tag in base_rev
            if not has_prov and not has_model:
                if base_rev.endswith(">") and " <" in base_rev:
                    head, email_part = base_rev.rsplit(" <", 1)
                    base_rev = f"{head} [{prov_tag}] <{email_part}"
                else:
                    base_rev = f"{base_rev} [{prov_tag}]"
        return _validate_and_clean_trailer_value("Reviewed-by", base_rev)

    return _validate_and_clean_trailer_value(
        "Reviewed-by", f"Agent 2 (Reviewer, {prov_tag or 'unspecified'})"
    )


def format_commit_with_trailers(
    summary,
    agent_role=None,
    agent_model=None,
    reviewed_by=None,
    *,
    reviewer_model=None,
    reviewer_vendor=None,
    human_approved=None,
):
    """
    Appends standard git commit trailers to the atomic commit message (REQ-PRO-108.3, ATT-9525).
    Records actual executed model(s) (falling back to 'unspecified', never hardcoded 'flash'),
    prevents shifted/misaligned trailer fields, and emits Human-Approved strictly when genuine
    human PO approval is explicitly provided.
    """
    msg = (summary or "").strip()

    if agent_role is not None and not isinstance(agent_role, str):
        raise ValueError(f"Trailer 'Agent-Role' expects a string, got {type(agent_role).__name__}.")
    if agent_model is not None and not isinstance(agent_model, str):
        raise ValueError(f"Trailer 'Agent-Model' expects a string, got {type(agent_model).__name__}.")
    if human_approved is not None and not isinstance(human_approved, str):
        raise ValueError(f"Trailer 'Human-Approved' expects a string, got {type(human_approved).__name__}.")

    role = _validate_and_clean_trailer_value(
        "Agent-Role",
        (agent_role or "").strip()
        or (os.environ.get("AGENT_ROLE") or "").strip()
        or (os.environ.get("JIRA_ACTOR") or "").strip()
        or "agent1",
    )
    model = _validate_and_clean_trailer_value(
        "Agent-Model",
        (agent_model or "").strip()
        or (os.environ.get("AGENT_MODEL") or "").strip()
        or (os.environ.get("ATT_AGENT_MODEL") or "").strip()
        or "unspecified",
    )
    reviewer = _format_reviewed_by_value(
        reviewed_by=reviewed_by,
        reviewer_vendor=reviewer_vendor,
        reviewer_model=reviewer_model,
    )

    trailers = [
        f"Agent-Role: {role}",
        f"Agent-Model: {model}",
        f"Reviewed-by: {reviewer}",
    ]

    if human_approved is not None and human_approved.strip():
        ha_val = _validate_and_clean_trailer_value("Human-Approved", human_approved)
        trailers.append(f"Human-Approved: {ha_val}")

    if trailers:
        has_existing = any(_TRAILER_LINE_RE.match(line.strip()) for line in msg.splitlines())
        if not has_existing:
            msg = f"{msg}\n\n" + "\n".join(trailers)

    return msg


def validate_commit_trailers(commit_message, *, require_explicit_models=False):
    """
    Validates presence and non-shifted formatting of mandatory ASPICE commit trailers (REQ-PRO-108.3, ATT-9525).
    When require_explicit_models=True (tier-a commits per ATT-10510 / Q50-12), also rejects
    'Agent-Model: unspecified' and vendorless 'Reviewed-by' trailers.
    Returns (is_valid: bool, missing_or_invalid: list[str]).
    """
    found = {}
    for line in (commit_message or "").splitlines():
        m = _TRAILER_LINE_RE.match(line.strip())
        if m:
            found[m.group(1)] = m.group(2)

    issues = []
    for req_key in ("Agent-Role", "Agent-Model", "Reviewed-by"):
        if req_key not in found:
            issues.append(f"{req_key}:")
            continue
        try:
            _validate_and_clean_trailer_value(req_key, found[req_key])
        except ValueError as exc:
            issues.append(f"{req_key}: ({exc})")

    if "Human-Approved" in found:
        try:
            _validate_and_clean_trailer_value("Human-Approved", found["Human-Approved"])
        except ValueError as exc:
            issues.append(f"Human-Approved: ({exc})")

    if require_explicit_models:
        has_ipo = bool(_INTERACTIVE_PO_LINE_RE.search(commit_message or ""))
        if "Agent-Model" in found and _is_unspecified_model_value(found["Agent-Model"]):
            issues.append(
                f"Agent-Model: (tier-a commit rejects unspecified Agent-Model '{found['Agent-Model'].strip()}' per ATT-10510 / Q50-12)"
            )
        if not has_ipo and "Reviewed-by" in found and not _has_vendor_qualified_reviewed_by(found["Reviewed-by"]):
            issues.append(
                f"Reviewed-by: (tier-a commit requires '<vendor>/<model>' in Reviewed-by, got '{found['Reviewed-by'].strip()}' per ATT-10510 / Q50-12)"
            )

    return (len(issues) == 0), issues


GOVERNED_INDEX_FILES = ("docs/requirements.md", "docs/tests.md")
POST_HOC_REREVIEW_QUEUE_REL_PATH = "docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md"
TIER_CHANGES_REL_PATH = "docs/engineering/metrics/tier_changes.jsonl"


def _get_pruned_worktrees(cwd):
    """Defensively prunes stale worktree metadata before listing active worktrees."""
    git_cmd(["worktree", "prune"], cwd=cwd, check=False)
    return get_worktrees(cwd=cwd)


def _extract_clean_append_only_tier_changes(wt_path):
    """
    Verifies that HEAD..working+staged changes to TIER_CHANGES_REL_PATH consist
    strictly of clean, tracked, append-only JSONL lines (zero deletions, zero edits to
    existing lines, every non-empty added line parses as a JSON object).
    Returns the list of appended lines (each ending with '\\n') if valid, else None.
    """
    t_abs = os.path.join(wt_path, TIER_CHANGES_REL_PATH)
    if not os.path.isfile(t_abs):
        return None
    tracked_res = git_cmd(["ls-files", "--error-unmatch", "--", TIER_CHANGES_REL_PATH], cwd=wt_path, check=False)
    if tracked_res.returncode != 0:
        return None
    status_res = git_cmd(["status", "--porcelain", "--", TIER_CHANGES_REL_PATH], cwd=wt_path, check=False)
    if status_res.returncode != 0 or not status_res.stdout.strip():
        return None
    for st_line in status_res.stdout.splitlines():
        if len(st_line) < 2 or st_line[:2] not in (" M", "M ", "MM"):
            return None

    def _parse_append_only_diff(diff_args):
        diff_res = git_cmd(diff_args, cwd=wt_path, check=False)
        if diff_res.returncode != 0:
            return None
        added = []
        for raw_ln in (diff_res.stdout or "").splitlines():
            if raw_ln.startswith(("diff ", "index ", "--- ", "+++ ", "@@ ")):
                continue
            if raw_ln.startswith("\\") or raw_ln.startswith("-"):
                return None
            if raw_ln.startswith("+"):
                payload = raw_ln[1:]
                if not payload.strip():
                    return None
                try:
                    parsed = json.loads(payload)
                except (ValueError, TypeError):
                    return None
                if not isinstance(parsed, dict):
                    return None
                added.append(payload if payload.endswith("\n") else f"{payload}\n")
                continue
            return None
        return added

    if _parse_append_only_diff(["diff", "-U0", "--cached", "--", TIER_CHANGES_REL_PATH]) is None:
        return None
    added_lines = _parse_append_only_diff(["diff", "-U0", "HEAD", "--", TIER_CHANGES_REL_PATH])
    if not added_lines:
        return None
    return added_lines


def _stash_and_reset_tier_changes(wt_path, preserved_map):
    """
    Extracts clean append-only TIER_CHANGES_REL_PATH additions from wt_path into
    preserved_map and resets the index/working tree copy back to HEAD so git
    rebase/checkout/merge and git add -A never clobber or commit them.
    """
    added_lines = _extract_clean_append_only_tier_changes(wt_path)
    if not added_lines:
        return None
    git_cmd(["reset", "HEAD", "--", TIER_CHANGES_REL_PATH], cwd=wt_path, check=False)
    git_cmd(["checkout", "--", TIER_CHANGES_REL_PATH], cwd=wt_path, check=True)
    preserved_map[wt_path] = added_lines
    return added_lines


def _restore_append_only_tier_changes(wt_path, appended_lines):
    """
    Re-applies preserved append-only TIER_CHANGES_REL_PATH lines to wt_path without
    duplicating entries already committed on the target branch.
    """
    if not appended_lines or not wt_path or not os.path.isdir(wt_path):
        return
    t_abs = os.path.join(wt_path, TIER_CHANGES_REL_PATH)
    existing_raw = ""
    if os.path.isfile(t_abs):
        with open(t_abs, "r", encoding="utf-8") as fh:
            existing_raw = fh.read()
    existing_set = {ln.rstrip("\r\n") for ln in existing_raw.splitlines() if ln.strip()}
    to_append = [ln for ln in appended_lines if ln.rstrip("\r\n") not in existing_set]
    if not to_append:
        return
    os.makedirs(os.path.dirname(t_abs), exist_ok=True)
    needs_newline = bool(existing_raw) and not existing_raw.endswith("\n")
    with open(t_abs, "a", encoding="utf-8") as fh:
        if needs_newline:
            fh.write("\n")
        for ln in to_append:
            fh.write(ln if ln.endswith("\n") else f"{ln}\n")


def _get_dirty_paths(wt_path):
    """Returns set of repo-relative paths that have staged, unstaged, or untracked changes."""
    res = git_cmd(["status", "--porcelain", "-z"], cwd=wt_path, check=True)
    raw = res.stdout or ""
    if not raw:
        return set()
    dirty = set()
    entries = raw.split("\x00")
    i = 0
    while i < len(entries):
        entry = entries[i]
        if len(entry) >= 4:
            status_code = entry[:2]
            path_part = entry[3:].replace("\\", "/")
            dirty.add(path_part)
            if status_code[0] in ("R", "C") and i + 1 < len(entries):
                i += 1
        i += 1
    return dirty


def _is_worktree_dirty(wt_path):
    """Returns True if wt_path has staged, unstaged, or untracked changes."""
    return bool(_get_dirty_paths(wt_path))


def _extract_sole_ticket_rereview_queue_row_or_none(wt_path, ticket_key):
    """
    Verify that HEAD..working+staged changes to POST_HOC_REREVIEW_QUEUE_REL_PATH consist
    strictly of a single added table row for `ticket_key` (zero deletions, zero edits to
    other lines/tickets). Returns that row line if valid, else None (so unrelated edits
    are never discarded by --merge-ticket).
    """
    q_abs = os.path.join(wt_path, POST_HOC_REREVIEW_QUEUE_REL_PATH)
    if not os.path.isfile(q_abs):
        return None
    tracked_res = git_cmd(["ls-files", "--error-unmatch", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=wt_path, check=False)
    if tracked_res.returncode != 0:
        return None
    diff_res = git_cmd(["diff", "-U0", "HEAD", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=wt_path, check=False)
    if diff_res.returncode != 0:
        return None
    added_lines = []
    for raw_ln in (diff_res.stdout or "").splitlines():
        if raw_ln.startswith(("diff ", "index ", "--- ", "+++ ", "@@ ", "\\ ")):
            continue
        if raw_ln.startswith("-"):
            return None
        if raw_ln.startswith("+"):
            added_lines.append(raw_ln[1:])
    if len(added_lines) != 1:
        return None
    sole_line = added_lines[0]
    pat = re.compile(rf"^\|\s*P\d+\s*\|\s*`?{re.escape(ticket_key)}`?\s*\|", re.IGNORECASE)
    if not pat.match(sole_line.strip()):
        return None
    return sole_line if sole_line.endswith("\n") else f"{sole_line}\n"


def _extract_rereview_queue_row_for_ticket(wt_path, ticket_key):
    """Extracts the queue table line for ticket_key from post_hoc_claude_rereview_queue.md if present."""
    q_abs = os.path.join(wt_path, POST_HOC_REREVIEW_QUEUE_REL_PATH)
    if not os.path.isfile(q_abs):
        return None
    pat = re.compile(rf"^\|\s*P\d+\s*\|\s*`?{re.escape(ticket_key)}`?\s*\|", re.IGNORECASE)
    with open(q_abs, "r", encoding="utf-8") as fh:
        for line in fh:
            if pat.match(line.strip()):
                return line if line.endswith("\n") else f"{line}\n"
    return None


def _fold_carried_rereview_queue_row(wt_path, ticket_key, carried_row):
    """Inserts carried_row into the Forward Cohort table of post_hoc_claude_rereview_queue.md if absent and stages it."""
    if not carried_row:
        return
    q_abs = os.path.join(wt_path, POST_HOC_REREVIEW_QUEUE_REL_PATH)
    if not os.path.isfile(q_abs):
        return
    if _extract_rereview_queue_row_for_ticket(wt_path, ticket_key) is not None:
        return
    with open(q_abs, "r", encoding="utf-8") as fh:
        lines = fh.readlines()

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    new_lines = jira_util.insert_post_hoc_rereview_queue_row_lines(lines, carried_row)
    with open(q_abs, "w", encoding="utf-8") as fh:
        fh.writelines(new_lines)
    git_cmd(["add", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=wt_path)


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
    res = subprocess.run(["git", "rebase", sprint_ref], cwd=current_wt, capture_output=True, text=True, timeout=120)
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
            subprocess.run(["git", "rebase", "--abort"], cwd=current_wt, check=False, timeout=60)
            raise RuntimeError(f"Rebase onto {sprint_ref} failed with non-index conflicts: {err_msg}")

        git_cmd(["checkout", "--ours", "--"] + conflicted, cwd=current_wt)
        git_cmd(["add", "--"] + conflicted, cwd=current_wt)
        cont = subprocess.run(
            ["git", "rebase", "--continue"],
            cwd=current_wt,
            capture_output=True,
            text=True,
            env=env,
            timeout=120,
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
                timeout=120,
            )
            if skip.returncode == 0:
                return
            res = skip
        else:
            res = cont

    subprocess.run(["git", "rebase", "--abort"], cwd=current_wt, check=False, timeout=60)
    raise RuntimeError(f"Rebase onto {sprint_ref} exceeded max index conflict resolution iterations.")


def _load_jira_config_if_worktree_missing(jira_util_mod, current_wt, main_wt, role="agent2"):
    """Loads .env.jira from main_wt when executing --merge-ticket from a worktree without .env.jira."""
    cur_env = os.path.join(current_wt, ".env.jira")
    main_env = os.path.join(main_wt, ".env.jira")
    if not os.path.exists(cur_env) and os.path.exists(main_env) and hasattr(jira_util_mod, "load_env_config"):
        return jira_util_mod.load_env_config(custom_path=main_env, role=role)
    return None


def _verify_stage6_verdict_or_raise(clean_key, main_wt, verify_stage6_verdict=None, current_wt=None):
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
            return _audit_skip_merge_env("ATT_SKIP_MERGE_VERDICT_CHECK", clean_key)
        has_env = os.path.exists(os.path.join(main_wt, ".env.jira")) or bool(os.environ.get("JIRA_API_TOKEN"))
        if not has_env:
            return None
    if not re.match(r"^ATT-\d+$", clean_key or ""):
        raise RuntimeError(
            f"Refusing --merge-ticket with non-numeric Jira ticket key '{clean_key}' while Stage 6 verdict enforcement is active (C-04)."
        )

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import jira_util

    cfg = _load_jira_config_if_worktree_missing(jira_util, current_wt or main_wt, main_wt, role="agent2")
    eff_repo_root = current_wt or main_wt
    if cfg is not None:
        has_pass, msg = jira_util.verify_stage6_pass_verdict(clean_key, config=cfg, repo_root=eff_repo_root)
    else:
        has_pass, msg = jira_util.verify_stage6_pass_verdict(clean_key, repo_root=eff_repo_root)
    if not has_pass:
        raise RuntimeError(msg)
    print(f"[merge-ticket] {msg}", file=sys.stderr)


def _resolve_jira_stage6_provenance(clean_key, current_wt, main_wt, verify_stage6_verdict=None):
    """
    Auto-extracts Stage 6 reviewer vendor/model and optional author_model from Jira
    [STAGE6-PROVENANCE ...] comments when Jira credentials are active (ATT-9525).
    Also checks [ACTOR-PROVENANCE ...] comments for agent1 author_model (ATT-10510).
    Returns a dict (empty dict if unavailable).
    """
    if verify_stage6_verdict is False or not re.match(r"^ATT-\d+$", clean_key or ""):
        return {}
    if verify_stage6_verdict is None and os.environ.get("ATT_SKIP_MERGE_VERDICT_CHECK") == "1":
        return {}
    has_env = (
        os.path.exists(os.path.join(main_wt, ".env.jira"))
        or os.path.exists(os.path.join(current_wt, ".env.jira"))
        or bool(os.environ.get("JIRA_API_TOKEN"))
    )
    if verify_stage6_verdict is None and not has_env:
        return {}

    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    try:
        import jira_util
        if not hasattr(jira_util, "get_stage6_provenance"):
            return {}
        cfg = _load_jira_config_if_worktree_missing(jira_util, current_wt, main_wt, role="agent2")
        if cfg is not None:
            prov = jira_util.get_stage6_provenance(clean_key, config=cfg)
        else:
            prov = jira_util.get_stage6_provenance(clean_key)
        prov_dict = dict(prov) if isinstance(prov, dict) else {}
        if not prov_dict.get("author_model") and hasattr(jira_util, "get_actor_provenance"):
            try:
                actor_rec = (
                    jira_util.get_actor_provenance(clean_key, actor_role="agent1", config=cfg)
                    if cfg is not None
                    else jira_util.get_actor_provenance(clean_key, actor_role="agent1")
                )
                if isinstance(actor_rec, dict) and actor_rec.get("model") not in (None, "", "none", "unspecified"):
                    prov_dict["author_model"] = actor_rec["model"]
            except Exception:
                pass
        return prov_dict
    except (Exception, SystemExit):
        return {}


def _resolve_actor_agentapi_metadata_for_merge(conv_id=None):
    """
    Resolve actor's agentapi metadata (model, vendor, plan_model, requested_model, conv_id)
    for --merge-ticket commit trailer defaulting without failing offline tests (ATT-10510 / Q50-12).
    """
    tools_dir = os.path.dirname(os.path.abspath(__file__))
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    try:
        import jira_util
        if hasattr(jira_util, "resolve_actor_agentapi_metadata"):
            meta = jira_util.resolve_actor_agentapi_metadata(conv_id=conv_id)
            if isinstance(meta, dict):
                return meta
    except Exception:
        pass

    raw_cid = (conv_id or "").strip() if conv_id is not None else ""
    if not raw_cid:
        raw_cid = (os.environ.get("ANTIGRAVITY_CONVERSATION_ID") or "").strip()
    if not raw_cid:
        src_meta = (os.environ.get("ANTIGRAVITY_SOURCE_METADATA") or "").strip()
        if src_meta:
            try:
                parsed = json.loads(src_meta)
                if isinstance(parsed, dict):
                    raw_cid = str(
                        parsed.get("conversationId")
                        or (parsed.get("tool") or {}).get("conversationId")
                        or ""
                    ).strip()
            except Exception:
                raw_cid = ""
    if not raw_cid:
        return {}
    try:
        proc = subprocess.run(
            ["agentapi", "get-conversation-metadata", raw_cid],
            capture_output=True,
            text=True,
            timeout=5,
            check=False,
        )
        if proc.returncode != 0 or not proc.stdout.strip():
            return {}
        payload = json.loads(proc.stdout)
        meta = (payload.get("response") or {}).get("conversationMetadata", {}).get("metadata", {}) or {}
        planner_cfg = (meta.get("staticConfig") or {}).get("cascadeConfig", {}).get("plannerConfig") or {}
        if not planner_cfg:
            planner_cfg = (meta.get("agentScript") or {}).get("config", {}).get("cascadeConfig", {}).get("plannerConfig") or {}
        plan_model = str(planner_cfg.get("planModel") or "").strip() or None
        req_model = str(planner_cfg.get("requestedModel") or "").strip() or None
        resolved_model = None
        if req_model and req_model.lower() not in _UNSPECIFIED_MODEL_TOKENS and not req_model.startswith("MODEL_PLACEHOLDER_"):
            resolved_model = req_model
        elif plan_model and plan_model in _KNOWN_PLAN_MODEL_METADATA:
            resolved_model = _KNOWN_PLAN_MODEL_METADATA[plan_model]["model"]
        elif plan_model and plan_model.lower() not in _UNSPECIFIED_MODEL_TOKENS:
            resolved_model = plan_model
        resolved_vendor = (
            _KNOWN_PLAN_MODEL_METADATA[plan_model]["vendor"]
            if plan_model in _KNOWN_PLAN_MODEL_METADATA
            else _infer_vendor_for_model(resolved_model)
        )
        return {
            "conv_id": raw_cid,
            "plan_model": plan_model,
            "requested_model": req_model,
            "model": resolved_model,
            "vendor": resolved_vendor,
        }
    except Exception:
        return {}


def _resolve_evidence_author_provenance(clean_key, current_wt):
    """Read author_model / author_plan_model from per-ticket evidence_summary.json if present."""
    if not clean_key or not current_wt:
        return None
    ev_path = os.path.join(
        current_wt, "docs", "engineering", "test_evidence", "tickets", clean_key, "evidence_summary.json"
    )
    if not os.path.isfile(ev_path):
        return None
    try:
        with open(ev_path, "r", encoding="utf-8") as sf:
            data = json.load(sf) or {}
        cand = str(data.get("author_model") or "").strip()
        if not cand and data.get("author_plan_model") in _KNOWN_PLAN_MODEL_METADATA:
            cand = _KNOWN_PLAN_MODEL_METADATA[data["author_plan_model"]]["model"]
        if cand and not _is_unspecified_model_value(cand):
            return cand
    except Exception:
        pass
    return None


def _extract_feature_branch_author_model(current_wt, sprint_ref, pre_squash_commit):
    """Inspect pre-squash commits in sprint_ref..pre_squash_commit for an explicit Agent-Model trailer."""
    if not current_wt or not sprint_ref or not pre_squash_commit:
        return None
    try:
        res = git_cmd(
            ["log", "--format=%B%x1e", f"{sprint_ref}..{pre_squash_commit}"],
            cwd=current_wt,
            check=False,
        )
        if res.returncode != 0:
            return None
        for msg in (res.stdout or "").split("\x1e"):
            for line in msg.splitlines():
                m = _TRAILER_LINE_RE.match(line.strip())
                if m and m.group(1) == "Agent-Model":
                    val = m.group(2).strip()
                    if val and not _is_unspecified_model_value(val):
                        return val
    except Exception:
        pass
    return None


def _is_tier_a_ticket_for_merge(clean_key, current_wt, main_wt, jira_prov=None, verify_stage6_verdict=None):
    """Deterministically detect whether clean_key is tier-a using evidence, stage docs, tier log, or Jira."""
    if not clean_key:
        return False
    for root in (current_wt, main_wt):
        if not root:
            continue
        ev_path = os.path.join(root, "docs", "engineering", "test_evidence", "tickets", clean_key, "evidence_summary.json")
        if os.path.isfile(ev_path):
            try:
                with open(ev_path, "r", encoding="utf-8") as sf:
                    rt = str((json.load(sf) or {}).get("risk_tier") or "").strip().lower()
                if rt in ("tier-a", "tier-b", "tier-c"):
                    return rt == "tier-a"
            except Exception:
                pass
        if os.path.isfile(os.path.join(root, "docs", "engineering", "tickets", f"{clean_key}.md")):
            return False
        for rel_dir, suffix in (
            ("docs/engineering/analysis", f"{clean_key}_analysis.md"),
            ("docs/engineering/plans", f"{clean_key}_plan.md"),
            ("docs/engineering/test_specs", f"{clean_key}_test_spec.md"),
        ):
            if os.path.isfile(os.path.join(root, rel_dir, suffix)):
                return True
        tier_log = os.path.join(root, "docs", "engineering", "metrics", "tier_changes.jsonl")
        if os.path.isfile(tier_log):
            latest_tier = None
            try:
                with open(tier_log, "r", encoding="utf-8", errors="replace") as tf:
                    for line in tf:
                        line = line.strip()
                        if not line:
                            continue
                        try:
                            rec = json.loads(line)
                        except Exception:
                            continue
                        if str(rec.get("issue_key") or "").strip().upper() == clean_key:
                            nt = str(rec.get("new_tier") or "").strip().lower()
                            if nt in ("tier-a", "tier-b", "tier-c"):
                                latest_tier = nt
                if latest_tier in ("tier-a", "tier-b", "tier-c"):
                    return latest_tier == "tier-a"
            except Exception:
                pass
    if isinstance(jira_prov, dict) and str(jira_prov.get("fallback") or "").strip().lower() not in ("", "none"):
        return True
    return False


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
        if p.startswith(("app/src/", "tools/", "device_testing/"))
        or p in _MERGE_GATED_BUILD_FILES
        or p.endswith(("Test.kt", "Test.java"))
        or (os.path.basename(p).startswith("test_") and p.endswith(".py"))
    ]
    if is_chore and gated and not has_interactive_po:
        return False, (
            f"Refusing --merge-ticket chore(...) commit '{first_line}' touching gated code/test/build path(s) "
            f"({', '.join(gated[:5])}) (REQ-PRO-151.2 / C-04)."
        )
    if re.match(r"^ATT-\d+$", clean_key or "") and not re.search(
        rf"\b{re.escape(clean_key)}\b", full_commit_msg or "", re.IGNORECASE
    ):
        return False, (
            f"Refusing --merge-ticket commit summary '{first_line}' missing exact ticket key '{clean_key}' (REQ-PRO-181.2 / C-04)."
        )
    return True, ""


def _has_kotlin_or_java_changes(paths):
    """Returns True if any path in paths is a Kotlin or Java source/test file."""
    return any(str(p).strip().lower().endswith((".kt", ".java")) for p in (paths or []))


def _sha256_file(path):
    """Computes lowercase hex SHA-256 digest of a file."""
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _load_sibling_generate_test_evidence():
    """Loads sibling tools/generate_test_evidence.py cleanly without module name collisions."""
    sibling_path = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "generate_test_evidence.py"))
    if not os.path.isfile(sibling_path):
        return None
    cached = sys.modules.get("generate_test_evidence")
    if cached is not None and os.path.abspath(getattr(cached, "__file__", "") or "") == sibling_path:
        return cached
    spec = importlib.util.spec_from_file_location("_att_sibling_gte_merge", sibling_path)
    if spec is None or spec.loader is None:
        return None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def _compute_staged_non_evidence_tree_sha(cwd):
    """
    Computes a deterministic SHA-256 digest of all staged index entries outside
    docs/engineering/test_evidence/ so evidence bundles bind cryptographically to the
    exact integrated source/doc state of the single atomic squash commit (ATT-10512).
    """
    res = git_cmd(["ls-files", "--stage"], cwd=cwd, check=False)
    if res.returncode != 0:
        return None
    h = hashlib.sha256()
    for line in sorted(res.stdout.splitlines()):
        if not line.strip() or "\t" not in line:
            continue
        meta, path = line.split("\t", 1)
        norm_path = path.strip().replace("\\", "/")
        if norm_path.startswith("docs/engineering/test_evidence/"):
            continue
        h.update(f"{meta.strip()}\t{norm_path}\n".encode("utf-8"))
    return h.hexdigest()


def _upsert_weekly_markdown_integration_lines(md_text, integrated_commit, sprint_ref, drift_line):
    """Updates or inserts Integrated Commit, Evidence As-Of SHA, and Drift Since Baseline lines in weekly_*.md."""
    lines = md_text.splitlines()
    int_line = f"- **Integrated Commit**: `{integrated_commit}` (`{sprint_ref}`)"

    def _upsert_after(prefix_to_replace, anchor_prefix, new_line):
        for idx, ln in enumerate(lines):
            if ln.startswith(prefix_to_replace):
                lines[idx] = new_line
                return
        for idx, ln in enumerate(lines):
            if ln.startswith(anchor_prefix):
                lines.insert(idx + 1, new_line)
                return
        lines.append(new_line)

    _upsert_after("- **Integrated Commit**:", "- **Git Commit**:", int_line)
    short_int = integrated_commit[:8] if integrated_commit else ""
    for idx, ln in enumerate(lines):
        if ln.startswith("- **Evidence As-Of**:"):
            m_ts = re.match(r"^- \*\*Evidence As-Of\*\*:\s*`([^`]+)`\s*@\s*`[^`]+`", ln)
            if m_ts:
                ts_val = m_ts.group(1)
                lines[idx] = (
                    f"- **Evidence As-Of**: `{ts_val}` @ `{integrated_commit}` "
                    f"(snapshot as of `{short_int}`; commits landed later are outside this run)"
                )
            break
    if drift_line:
        _upsert_after("- **Drift Since Baseline**:", "- **Overall Test Result**:", drift_line)
    return "\n".join(lines) + ("\n" if md_text.endswith("\n") or lines else "")


def _reconcile_evidence_bundles_at_merge(current_wt, sprint_ref, sprint_sha, pre_squash_commit, clean_key):
    """
    ATT-10512 (AC 1 / REQ-PRO-125.1): Reconciles staged per-ticket evidence bundles
    (docs/engineering/test_evidence/tickets/<KEY>/) and staged weekly baselines
    (docs/engineering/test_evidence/weekly_*.json/.md/.manifest.json) prior to the
    single atomic squash commit:
      - Records integrated_commit = sprint_sha (ancestral parent of the squash commit)
      - Preserves original commit_sha / commit as pre_squash_commit for auditability
      - Binds integrated_source_tree_sha over the staged non-evidence index
      - Computes weekly drift_since_baseline (app/src/main & app/src/test changed files)
      - Recomputes SHA-256 digests in manifest.json / weekly_*.manifest.json and re-stages.
    """
    staged = _get_staged_files(current_wt)
    if not staged:
        return

    source_tree_sha = _compute_staged_non_evidence_tree_sha(current_wt)
    reconciled_paths = []

    # 1. Per-ticket evidence bundle for clean_key (when staged by this ticket)
    ticket_prefix = f"docs/engineering/test_evidence/tickets/{clean_key}/"
    if any(p.startswith(ticket_prefix) for p in staged):
        bundle_dir = os.path.join(current_wt, "docs", "engineering", "test_evidence", "tickets", clean_key)
        summary_path = os.path.join(bundle_dir, "evidence_summary.json")
        manifest_path = os.path.join(bundle_dir, "manifest.json")
        if os.path.isfile(summary_path) and os.path.isfile(manifest_path):
            with open(summary_path, "r", encoding="utf-8") as sf:
                summary = json.load(sf)
            with open(manifest_path, "r", encoding="utf-8") as mf:
                manifest = json.load(mf)
            if isinstance(summary, dict) and isinstance(manifest, dict):
                orig_sha = str(summary.get("commit_sha") or manifest.get("commit_sha") or pre_squash_commit or "").strip()
                integration_fields = {
                    "integrated_commit": sprint_sha,
                    "integrated_sprint": sprint_ref,
                    "pre_squash_commit": orig_sha,
                    "integration_ancestry_verified": True,
                }
                if source_tree_sha:
                    integration_fields["integrated_source_tree_sha"] = source_tree_sha

                summary.update(integration_fields)
                with open(summary_path, "w", encoding="utf-8") as sf:
                    json.dump(summary, sf, indent=2, sort_keys=True)

                manifest.update(integration_fields)
                files_map = manifest.get("files")
                if isinstance(files_map, dict):
                    for rel_name in list(files_map.keys()):
                        abs_art = os.path.join(bundle_dir, rel_name)
                        if os.path.isfile(abs_art):
                            files_map[rel_name] = _sha256_file(abs_art)
                with open(manifest_path, "w", encoding="utf-8") as mf:
                    json.dump(manifest, mf, indent=2, sort_keys=True)

                reconciled_paths.extend([
                    os.path.join("docs", "engineering", "test_evidence", "tickets", clean_key, "evidence_summary.json"),
                    os.path.join("docs", "engineering", "test_evidence", "tickets", clean_key, "manifest.json"),
                ])

    # 2. Weekly baselines staged by this ticket (e.g. weekly_2026_KW50.json/.md/.manifest.json)
    weekly_jsons = [
        p for p in staged
        if p.startswith("docs/engineering/test_evidence/weekly_")
        and p.endswith(".json")
        and not p.endswith(".manifest.json")
    ]
    if weekly_jsons:
        gte_mod = _load_sibling_generate_test_evidence()
        for w_rel in weekly_jsons:
            w_abs = os.path.join(current_wt, w_rel)
            if not os.path.isfile(w_abs):
                continue
            with open(w_abs, "r", encoding="utf-8") as wf:
                w_data = json.load(wf)
            if not isinstance(w_data, dict):
                continue
            orig_commit = str(w_data.get("commit") or pre_squash_commit or "").strip()
            existing_drift = w_data.get("drift_since_baseline")
            pre_squash_drift = None
            drift_summary = None
            drift_line = None
            if gte_mod is not None and hasattr(gte_mod, "compute_baseline_drift"):
                pre_squash_drift = gte_mod.compute_baseline_drift(
                    repo_root=current_wt,
                    baseline_commit=orig_commit,
                    target_ref=sprint_sha,
                    baseline_target=w_data.get("target"),
                    cached=True,
                )
                prior_base = (
                    str(existing_drift.get("baseline_commit") or "").strip()
                    if isinstance(existing_drift, dict) and existing_drift.get("available")
                    else ""
                )
                if prior_base and prior_base != orig_commit:
                    drift_summary = gte_mod.compute_baseline_drift(
                        repo_root=current_wt,
                        baseline_commit=prior_base,
                        target_ref=sprint_sha,
                        baseline_target=existing_drift.get("baseline_target"),
                        cached=True,
                    )
                else:
                    drift_summary = pre_squash_drift
                drift_line = gte_mod.format_drift_since_baseline_line(drift_summary)

            w_data["integrated_commit"] = sprint_sha
            w_data["integrated_sprint"] = sprint_ref
            w_data["pre_squash_commit"] = orig_commit
            w_data["integration_ancestry_verified"] = True
            if source_tree_sha:
                w_data["integrated_source_tree_sha"] = source_tree_sha
            if pre_squash_drift is not None:
                w_data["pre_squash_integration_drift"] = pre_squash_drift
            if drift_summary is not None:
                w_data["drift_since_baseline"] = drift_summary
            c_meta = w_data.get("commit_metadata")
            if isinstance(c_meta, dict):
                c_meta["integrated_commit"] = sprint_sha
                c_meta["integrated_sprint"] = sprint_ref
                c_meta["is_reachable_on_branch"] = True
                branches = list(c_meta.get("reachable_branches") or [])
                if sprint_ref not in branches:
                    branches.append(sprint_ref)
                c_meta["reachable_branches"] = sorted(set(branches))

            with open(w_abs, "w", encoding="utf-8") as wf:
                json.dump(w_data, wf, indent=2)
            reconciled_paths.append(w_rel)

            stem_rel = w_rel[:-5]
            md_rel = f"{stem_rel}.md"
            md_abs = os.path.join(current_wt, md_rel)
            if os.path.isfile(md_abs):
                with open(md_abs, "r", encoding="utf-8") as mf:
                    md_text = mf.read()
                updated_md = _upsert_weekly_markdown_integration_lines(
                    md_text,
                    integrated_commit=sprint_sha,
                    sprint_ref=sprint_ref,
                    drift_line=drift_line,
                )
                with open(md_abs, "w", encoding="utf-8") as mf:
                    mf.write(updated_md)
                reconciled_paths.append(md_rel)

            man_rel = f"{stem_rel}.manifest.json"
            man_abs = os.path.join(current_wt, man_rel)
            if os.path.isfile(man_abs):
                with open(man_abs, "r", encoding="utf-8") as mmf:
                    man_data = json.load(mmf)
                if isinstance(man_data, dict):
                    man_data["integrated_commit"] = sprint_sha
                    man_data["integrated_sprint"] = sprint_ref
                    man_data["pre_squash_commit"] = orig_commit
                    man_data["integration_ancestry_verified"] = True
                    if source_tree_sha:
                        man_data["integrated_source_tree_sha"] = source_tree_sha
                    if isinstance(c_meta, dict):
                        man_data["commit_metadata"] = c_meta
                    man_files = man_data.get("files")
                    if isinstance(man_files, dict):
                        man_dir = os.path.dirname(man_abs)
                        for rel_name in list(man_files.keys()):
                            art_abs = os.path.join(man_dir, rel_name)
                            if os.path.isfile(art_abs):
                                man_files[rel_name] = _sha256_file(art_abs)
                    with open(man_abs, "w", encoding="utf-8") as mmf:
                        json.dump(man_data, mmf, indent=2, sort_keys=True)
                    reconciled_paths.append(man_rel)

    if reconciled_paths:
        git_cmd(["add", "--"] + sorted(set(reconciled_paths)), cwd=current_wt)
        print(
            f"[merge-ticket] Reconciled {len(set(reconciled_paths))} evidence artifact(s) with integrated_commit {sprint_sha[:8]}.",
            file=sys.stderr,
        )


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
    subprocess.run(["git", "reset", "--hard", sprint_sha], cwd=current_wt, capture_output=True, text=True, check=False, timeout=60)
    subprocess.run(["git", "clean", "-fd"], cwd=current_wt, capture_output=True, text=True, check=False, timeout=60)
    if orig_branch and orig_branch != "HEAD":
        subprocess.run(["git", "checkout", orig_branch], cwd=current_wt, capture_output=True, text=True, check=False, timeout=60)
    if detached_feat_wt and existing_fb and not in_feature_wt:
        subprocess.run(["git", "-C", detached_feat_wt, "checkout", existing_fb], capture_output=True, text=True, check=False, timeout=60)


def _resolve_post_squash_compile_timeout(explicit_timeout=None, default_timeout=None):
    """
    Resolves effective post-squash compile timeout with precedence:
    --cmd-timeout > $ATT_POST_SQUASH_COMPILE_TIMEOUT > POST_SQUASH_COMPILE_TIMEOUT_SEC (900.0s).
    Validates finite positive numeric values.
    """
    if default_timeout is None:
        default_timeout = POST_SQUASH_COMPILE_TIMEOUT_SEC
    if explicit_timeout is not None:
        try:
            val = float(explicit_timeout)
        except (TypeError, ValueError) as exc:
            raise ValueError(
                f"Invalid post-squash compile timeout {explicit_timeout!r}; expected positive number of seconds."
            ) from exc
        if not math.isfinite(val) or val <= 0.0:
            raise ValueError(f"Post-squash compile timeout must be finite and > 0, got {explicit_timeout!r}.")
        return val
    env_raw = (os.environ.get(POST_SQUASH_COMPILE_TIMEOUT_ENV_VAR) or "").strip()
    if env_raw:
        try:
            env_val = float(env_raw)
        except ValueError as exc:
            raise ValueError(
                f"Invalid {POST_SQUASH_COMPILE_TIMEOUT_ENV_VAR}={env_raw!r}; expected positive number of seconds."
            ) from exc
        if not math.isfinite(env_val) or env_val <= 0.0:
            raise ValueError(
                f"Invalid {POST_SQUASH_COMPILE_TIMEOUT_ENV_VAR}={env_raw!r}; timeout must be finite and > 0."
            )
        return env_val
    return float(default_timeout)


def _run_post_squash_compile_smoke_check(
    current_wt,
    main_wt,
    compile_smoke_check=None,
    compile_timeout_sec=None,
    sprint_ref=None,
    feature_ref=None,
    sprint_sha=None,
    skip_verdict_check=False,
    sprint_head_unchanged=None,
):
    """
    Runs a fast incremental :app:compilePlayDebugUnitTestKotlin --max-workers=1 smoke check on staged
    squashed changes whenever Kotlin/Java files changed (never --rerun-tasks, never -PstampGitHash=true).
    Skips redundant Gradle launches when sprint HEAD has not moved since the verified feature merge-base
    and Stage 6 verdict checking was not bypassed.
    Returns (passed: bool, details: str).
    """
    if compile_smoke_check is False:
        return True, "Post-squash compile smoke check skipped (explicitly disabled)."
    if compile_smoke_check is None and os.environ.get("ATT_SKIP_MERGE_COMPILE_CHECK") == "1":
        bypass_audit = _audit_skip_merge_env("ATT_SKIP_MERGE_COMPILE_CHECK", current_wt)
        return True, f"Post-squash compile smoke check skipped ({bypass_audit})."

    staged_files = _get_staged_files(current_wt)
    if not _has_kotlin_or_java_changes(staged_files):
        return True, "Post-squash compile smoke check skipped (no Kotlin/Java files changed)."

    if compile_smoke_check is None and not skip_verdict_check:
        unchanged = sprint_head_unchanged
        if unchanged is None and sprint_ref and feature_ref:
            target_sprint_sha = sprint_sha
            if not target_sprint_sha:
                sp_res = git_cmd(["rev-parse", sprint_ref], cwd=current_wt, check=False)
                target_sprint_sha = sp_res.stdout.strip() if sp_res.returncode == 0 else ""
            mb_res = git_cmd(["merge-base", sprint_ref, feature_ref], cwd=current_wt, check=False)
            mb_sha = mb_res.stdout.strip() if mb_res.returncode == 0 else ""
            unchanged = bool(target_sprint_sha) and mb_sha == target_sprint_sha
        if unchanged:
            return (
                True,
                "Post-squash compile smoke check skipped (sprint HEAD unchanged since verified feature merge-base)",
            )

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

    cmd = ["./gradlew", ":app:compilePlayDebugUnitTestKotlin", "--max-workers=1"]
    eff_timeout = _resolve_post_squash_compile_timeout(compile_timeout_sec)
    print(f"[merge-ticket] Running incremental post-squash compile smoke check: {' '.join(cmd)}", file=sys.stderr)
    proc = subprocess.Popen(
        cmd,
        cwd=current_wt,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        start_new_session=True,
    )
    pgid = proc.pid
    if hasattr(os, "getpgid"):
        try:
            pgid = os.getpgid(proc.pid)
        except OSError:
            pgid = proc.pid
    try:
        stdout_txt, stderr_txt = proc.communicate(timeout=eff_timeout)
    except subprocess.TimeoutExpired:
        _terminate_process_group(proc, pgid=pgid)
        try:
            proc.communicate(timeout=5)
        except Exception:
            pass
        return (
            False,
            f"Post-squash :app:compilePlayDebugUnitTestKotlin timed out after {eff_timeout:.0f}s; "
            f"rolled back index/working tree cleanly.",
        )
    if proc.returncode == 0:
        return True, "Post-squash :app:compilePlayDebugUnitTestKotlin smoke check passed."

    combined = "\n".join(part.strip() for part in (stdout_txt, stderr_txt) if part and part.strip())
    tail = "\n".join(combined.splitlines()[-25:]) if combined else "(no Gradle output captured)"
    return (
        False,
        f"Post-squash :app:compilePlayDebugUnitTestKotlin failed (exit={proc.returncode}); "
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
    reviewer_model=None,
    reviewer_vendor=None,
    human_approved=None,
    verify_stage6_verdict=None,
    compile_smoke_check=None,
    cmd_timeout_sec=None,
):
    """
    Internal execution logic for --merge-ticket.
    Must be invoked under sprint_lock.
    """
    if cwd is None:
        cwd = os.getcwd()

    resolved_compile_timeout = _resolve_post_squash_compile_timeout(cmd_timeout_sec)

    current_wt = os.path.abspath(git_cmd(["rev-parse", "--show-toplevel"], cwd=cwd).stdout.strip())
    worktrees = _get_pruned_worktrees(current_wt)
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
    merge_bypasses = []
    verdict_bypass = _verify_stage6_verdict_or_raise(
        clean_key, main_wt, verify_stage6_verdict=verify_stage6_verdict, current_wt=current_wt
    )
    if verdict_bypass:
        merge_bypasses.append(verdict_bypass)
    skip_verdict_check = (verify_stage6_verdict is False) or bool(verdict_bypass)

    # ATT-9525 / ATT-10510: Auto-extract Stage 6 provenance from Jira and actor agentapi metadata
    resolved_role = (
        (agent_role or "").strip()
        or (os.environ.get("AGENT_ROLE") or "").strip()
        or (os.environ.get("JIRA_ACTOR") or "").strip()
        or "agent1"
    )
    resolved_agent_model = (
        (agent_model or "").strip()
        or (os.environ.get("AGENT_MODEL") or "").strip()
        or (os.environ.get("ATT_AGENT_MODEL") or "").strip()
        or None
    )
    resolved_rev_model = (
        (reviewer_model or "").strip()
        or (os.environ.get("REVIEWER_MODEL") or "").strip()
        or (os.environ.get("STAGE6_REVIEWER_MODEL") or "").strip()
        or None
    )
    resolved_rev_vendor = (
        (reviewer_vendor or "").strip()
        or (os.environ.get("REVIEWER_VENDOR") or "").strip()
        or (os.environ.get("STAGE6_REVIEWER_VENDOR") or "").strip()
        or None
    )
    jira_prov = {}
    if not (resolved_agent_model and resolved_rev_model and resolved_rev_vendor):
        jira_prov = _resolve_jira_stage6_provenance(
            clean_key, current_wt, main_wt, verify_stage6_verdict=verify_stage6_verdict
        )
        if jira_prov:
            if not resolved_rev_vendor and jira_prov.get("vendor") not in (None, "", "none", "unspecified"):
                resolved_rev_vendor = jira_prov.get("vendor")
            if not resolved_rev_model:
                cand_rev_model = (
                    jira_prov.get("model")
                    or jira_prov.get("requested_model")
                    or jira_prov.get("plan_model")
                )
                if cand_rev_model and cand_rev_model not in ("none", "null", "unspecified"):
                    if cand_rev_model in _KNOWN_PLAN_MODEL_METADATA:
                        resolved_rev_model = _KNOWN_PLAN_MODEL_METADATA[cand_rev_model]["model"]
                        if not resolved_rev_vendor:
                            resolved_rev_vendor = _KNOWN_PLAN_MODEL_METADATA[cand_rev_model]["vendor"]
                    else:
                        resolved_rev_model = cand_rev_model
            if (not resolved_rev_model or not resolved_rev_vendor) and jira_prov.get("conv_id"):
                conv_meta = _resolve_actor_agentapi_metadata_for_merge(conv_id=jira_prov.get("conv_id"))
                if not resolved_rev_model and conv_meta.get("model"):
                    resolved_rev_model = conv_meta["model"]
                if not resolved_rev_vendor and conv_meta.get("vendor"):
                    resolved_rev_vendor = conv_meta["vendor"]
            if not resolved_agent_model and jira_prov.get("author_model") not in (None, "", "none", "unspecified"):
                resolved_agent_model = jira_prov.get("author_model")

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
    carried_queue_row = None
    preserved_tier_changes = {}
    wip_committed = False
    try:
        if existing_fb and not in_feature_wt:
            # Cross-worktree invocation: fail fast on dirty unrelated worktree (never blind git add -A)
            cur_dirty = _get_dirty_paths(current_wt)
            allowed_dirty = {POST_HOC_REREVIEW_QUEUE_REL_PATH, TIER_CHANGES_REL_PATH}
            if cur_dirty - allowed_dirty:
                raise RuntimeError(
                    f"Current worktree '{current_wt}' has uncommitted changes; refusing cross-worktree --merge-ticket for '{clean_key}'."
                )
            if POST_HOC_REREVIEW_QUEUE_REL_PATH in cur_dirty:
                carried_queue_row = _extract_sole_ticket_rereview_queue_row_or_none(current_wt, clean_key)
                if carried_queue_row is None:
                    raise RuntimeError(
                        f"Current worktree '{current_wt}' has uncommitted changes in '{POST_HOC_REREVIEW_QUEUE_REL_PATH}'; "
                        f"refusing cross-worktree --merge-ticket for '{clean_key}'."
                    )
            cur_tier_lines = None
            if TIER_CHANGES_REL_PATH in cur_dirty:
                cur_tier_lines = _extract_clean_append_only_tier_changes(current_wt)
                if cur_tier_lines is None:
                    raise RuntimeError(
                        f"Current worktree '{current_wt}' has uncommitted non-append-only changes in '{TIER_CHANGES_REL_PATH}'; "
                        f"refusing cross-worktree --merge-ticket for '{clean_key}'."
                    )

            # Refresh worktree list after defensive prune right before inspecting sibling feature worktrees
            worktrees = _get_pruned_worktrees(current_wt)
            feature_full_ref = f"refs/heads/{existing_fb}"
            feat_wt_actions = []
            for wt in worktrees:
                if wt.get("branch") == feature_full_ref:
                    feat_wt = wt["path"]
                    if not os.path.isdir(feat_wt):
                        print(f"[merge-ticket] Skipping missing worktree path '{feat_wt}' after prune.", file=sys.stderr)
                        continue
                    guard_submodules(feat_wt)
                    feat_dirty = _get_dirty_paths(feat_wt)
                    if feat_dirty - allowed_dirty:
                        raise RuntimeError(
                            f"Feature worktree '{feat_wt}' on '{existing_fb}' has uncommitted changes; commit before post-Stage-6 merge."
                        )
                    feat_row = None
                    if POST_HOC_REREVIEW_QUEUE_REL_PATH in feat_dirty:
                        feat_row = _extract_sole_ticket_rereview_queue_row_or_none(feat_wt, clean_key)
                        if feat_row is None or (carried_queue_row is not None and carried_queue_row != feat_row):
                            raise RuntimeError(
                                f"Feature worktree '{feat_wt}' on '{existing_fb}' has uncommitted changes in "
                                f"'{POST_HOC_REREVIEW_QUEUE_REL_PATH}'; commit before post-Stage-6 merge."
                            )
                    feat_tier_lines = None
                    if TIER_CHANGES_REL_PATH in feat_dirty:
                        feat_tier_lines = _extract_clean_append_only_tier_changes(feat_wt)
                        if feat_tier_lines is None:
                            raise RuntimeError(
                                f"Feature worktree '{feat_wt}' on '{existing_fb}' has uncommitted non-append-only changes in "
                                f"'{TIER_CHANGES_REL_PATH}'; commit before post-Stage-6 merge."
                            )
                    feat_wt_actions.append((feat_wt, feat_row, feat_tier_lines))

            if carried_queue_row is not None and POST_HOC_REREVIEW_QUEUE_REL_PATH in cur_dirty:
                git_cmd(["reset", "HEAD", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=current_wt, check=False)
                git_cmd(["checkout", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=current_wt, check=False)
            if cur_tier_lines is not None:
                _stash_and_reset_tier_changes(current_wt, preserved_tier_changes)

            for feat_wt, feat_row, feat_tier_lines in feat_wt_actions:
                if feat_row is not None:
                    carried_queue_row = feat_row
                    git_cmd(["-C", feat_wt, "reset", "HEAD", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=current_wt, check=False)
                    git_cmd(["-C", feat_wt, "checkout", "--", POST_HOC_REREVIEW_QUEUE_REL_PATH], cwd=current_wt, check=False)
                if feat_tier_lines is not None:
                    _stash_and_reset_tier_changes(feat_wt, preserved_tier_changes)
                git_cmd(["-C", feat_wt, "checkout", "--detach", feature_full_ref], cwd=current_wt)
                detached_feat_wt = feat_wt
            git_cmd(["checkout", "--detach", feature_full_ref], cwd=current_wt)
        else:
            # Isolate clean append-only tier_changes.jsonl before git add -A so concurrent PO set-tier entries never leak into ticket commits
            if TIER_CHANGES_REL_PATH in _get_dirty_paths(current_wt):
                _stash_and_reset_tier_changes(current_wt, preserved_tier_changes)

            # 2. Detach HEAD first so uncommitted wip commit does not advance sprint_ref if already on it
            git_cmd(["checkout", "--detach", "HEAD"], cwd=current_wt)

            # 3. Stage and commit uncommitted changes in ticket's own worktree
            git_cmd(["add", "-A"], cwd=current_wt)
            guard_submodules_staged(current_wt)
            diff_cached = git_cmd(["diff", "--cached", "--quiet"], cwd=current_wt, check=False)
            if diff_cached.returncode != 0:
                git_cmd(["commit", "-m", f"wip({clean_key})"], cwd=current_wt)
                wip_committed = True

        # 4. Rebase onto local sprint branch (auto-recovering conflicts strictly on governed index files)
        pre_squash_commit = git_cmd(["rev-parse", "HEAD"], cwd=current_wt).stdout.strip()
        sprint_sha_pre = git_cmd(["rev-parse", f"refs/heads/{sprint_ref}"], cwd=current_wt).stdout.strip()
        merge_base_res = git_cmd(
            ["merge-base", f"refs/heads/{sprint_ref}", pre_squash_commit],
            cwd=current_wt,
            check=False,
        )
        merge_base_sha = merge_base_res.stdout.strip() if merge_base_res.returncode == 0 else ""
        sprint_head_unchanged = (
            bool(existing_fb)
            and not wip_committed
            and bool(sprint_sha_pre)
            and merge_base_sha == sprint_sha_pre
        )
        _rebase_onto_sprint_with_index_recovery(current_wt, sprint_ref)

        # Soft-reset onto sprint_ref to collapse all ticket changes onto a single commit
        git_cmd(["reset", "--soft", sprint_ref], cwd=current_wt)

        # 5. Recalculate living documentation master indexes if verify tool exists
        gov_tool = os.path.join(current_wt, "tools", "verify_requirement_governance.py")
        if not os.path.exists(gov_tool):
            gov_tool = os.path.join(main_wt, "tools", "verify_requirement_governance.py")

        if os.path.exists(gov_tool):
            print("[merge-ticket] Recalculating living documentation master indexes...", file=sys.stderr)
            sync_res = subprocess.run(
                [sys.executable, gov_tool, "--sync-indexes"],
                cwd=current_wt,
                capture_output=True,
                text=True,
                check=False,
                timeout=120,
            )
            if sync_res.returncode != 0:
                sync_err = (sync_res.stderr or sync_res.stdout or "").strip()
                raise RuntimeError(
                    f"Living-doc --sync-indexes failed (exit={sync_res.returncode}): {sync_err}"
                )

        # Explicitly stage updated living-doc indexes/shards only (no blind git add -A)
        guard_submodules(current_wt)
        _stage_living_doc_updates(current_wt)
        _fold_carried_rereview_queue_row(current_wt, clean_key, carried_queue_row)
        guard_submodules_staged(current_wt)

        # Create the single atomic commit if there are changes
        diff_final = git_cmd(["diff", "--cached", "--quiet"], cwd=current_wt, check=False)
        sprint_sha = git_cmd(["rev-parse", f"refs/heads/{sprint_ref}"], cwd=current_wt).stdout.strip()
        if diff_final.returncode != 0:
            # ATT-10512: Reconcile staged per-ticket & weekly evidence bundles with integrated_commit & SHA-256 manifests
            _reconcile_evidence_bundles_at_merge(
                current_wt=current_wt,
                sprint_ref=sprint_ref,
                sprint_sha=sprint_sha,
                pre_squash_commit=pre_squash_commit,
                clean_key=clean_key,
            )
            # ATT-9898 / ATT-11029: Verify squashed Kotlin/Java changes compile before finalizing squash commit
            smoke_ok, smoke_msg = _run_post_squash_compile_smoke_check(
                current_wt,
                main_wt,
                compile_smoke_check=compile_smoke_check,
                compile_timeout_sec=resolved_compile_timeout,
                skip_verdict_check=skip_verdict_check,
                sprint_head_unchanged=sprint_head_unchanged,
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

            # ATT-10510 / Q50-12: Default Agent-Model and Reviewed-by from evidence bundle, branch trailers, and actor agentapi metadata
            if not resolved_agent_model:
                resolved_agent_model = _resolve_evidence_author_provenance(clean_key, current_wt)
            if not resolved_agent_model:
                resolved_agent_model = _extract_feature_branch_author_model(current_wt, sprint_ref, pre_squash_commit)
            if not resolved_agent_model or (
                resolved_role.lower() == "agent2" and (not resolved_rev_model or not resolved_rev_vendor)
            ):
                actor_meta = _resolve_actor_agentapi_metadata_for_merge()
                if actor_meta:
                    if resolved_role.lower() == "agent2":
                        if not resolved_rev_model and actor_meta.get("model"):
                            resolved_rev_model = actor_meta["model"]
                        if not resolved_rev_vendor and actor_meta.get("vendor"):
                            resolved_rev_vendor = actor_meta["vendor"]
                    elif not resolved_agent_model and actor_meta.get("model"):
                        resolved_agent_model = actor_meta["model"]
            if resolved_rev_model and not resolved_rev_vendor:
                resolved_rev_vendor = _infer_vendor_for_model(resolved_rev_model)

            full_commit_msg = format_commit_with_trailers(
                summary,
                agent_role=agent_role,
                agent_model=resolved_agent_model,
                reviewed_by=reviewed_by,
                reviewer_model=resolved_rev_model,
                reviewer_vendor=resolved_rev_vendor,
                human_approved=human_approved,
            )
            if compile_smoke_check is None and os.environ.get("ATT_SKIP_MERGE_COMPILE_CHECK") == "1":
                comp_reason = (os.environ.get("ATT_SKIP_MERGE_REASON") or "").strip()
                if comp_reason:
                    merge_bypasses.append(f"ATT_SKIP_MERGE_COMPILE_CHECK ({comp_reason})")
            if merge_bypasses:
                bypass_lines = "\n".join(f"Merge-Bypass: {b}" for b in merge_bypasses)
                full_commit_msg = f"{full_commit_msg.rstrip()}\n{bypass_lines}"
            hyg_ok, hyg_msg = _validate_merge_commit_hygiene(
                _get_staged_files(current_wt), full_commit_msg, clean_key
            )
            if hyg_ok and _is_tier_a_ticket_for_merge(
                clean_key, current_wt, main_wt, jira_prov=jira_prov, verify_stage6_verdict=verify_stage6_verdict
            ):
                tr_ok, tr_issues = validate_commit_trailers(full_commit_msg, require_explicit_models=True)
                if not tr_ok:
                    hyg_ok = False
                    hyg_msg = (
                        f"Tier-A commit trailer check failed for {clean_key} (ATT-10510 / Q50-12): "
                        + "; ".join(tr_issues)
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
            worktrees = _get_pruned_worktrees(current_wt)
            sprint_full_ref = f"refs/heads/{sprint_ref}"
            sprint_worktree = None
            for wt in worktrees:
                if wt.get("branch") == sprint_full_ref:
                    sprint_worktree = wt["path"]
                    break

            if sprint_worktree and os.path.isdir(sprint_worktree):
                if os.path.realpath(sprint_worktree) != os.path.realpath(current_wt):
                    if TIER_CHANGES_REL_PATH in _get_dirty_paths(sprint_worktree):
                        _stash_and_reset_tier_changes(sprint_worktree, preserved_tier_changes)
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

        # 6. Detach any sibling worktree from feature_branches & ticket helper/review branches and delete them (ATT-10298)
        worktrees = _get_pruned_worktrees(current_wt)
        extra_ticket_branches = _collect_ticket_helper_branches(clean_key, cwd=current_wt)
        branches_to_delete = list(dict.fromkeys(list(feature_branches) + extra_ticket_branches))
        for fb in branches_to_delete:
            feature_full_ref = f"refs/heads/{fb}"
            skip_dirty = False
            for wt in worktrees:
                if wt.get("branch") == feature_full_ref:
                    wt_path = wt["path"]
                    if not os.path.isdir(wt_path):
                        continue
                    if fb not in feature_branches:
                        st = git_cmd(["-C", wt_path, "status", "--porcelain"], cwd=current_wt, check=False)
                        if st.returncode == 0 and st.stdout.strip():
                            print(f"[merge-ticket] Preserving dirty helper worktree '{wt_path}' on {fb}.", file=sys.stderr)
                            skip_dirty = True
                            break
                    print(f"[merge-ticket] Detaching worktree '{wt_path}' from {fb}...", file=sys.stderr)
                    git_cmd(["-C", wt_path, "checkout", "--detach", sprint_ref], cwd=current_wt)
            if skip_dirty:
                continue

            # Delete local branch if it exists
            res_feat = git_cmd(["show-ref", "--verify", feature_full_ref], cwd=current_wt, check=False)
            if res_feat.returncode == 0:
                print(f"[merge-ticket] Deleting branch {fb}...", file=sys.stderr)
                git_cmd(["branch", "-D", fb], cwd=current_wt, check=False)

            # Best-effort prune matching remote branch if tracked under refs/remotes/origin/ (ATT-10298)
            remote_ref = f"refs/remotes/origin/{fb}"
            if git_cmd(["show-ref", "--verify", remote_ref], cwd=current_wt, check=False).returncode == 0:
                print(f"[merge-ticket] Pruning remote branch origin/{fb}...", file=sys.stderr)
                git_cmd(["push", "origin", "--delete", fb], cwd=current_wt, check=False)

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
    finally:
        for wt_path, tier_lines in preserved_tier_changes.items():
            _restore_append_only_tier_changes(wt_path, tier_lines)


_MANAGED_TICKET_BRANCH_RE = re.compile(
    r"^(?:feature|review)/(ATT-\d+)(?:[-_./].*)?$",
    re.IGNORECASE,
)
_COMMIT_TICKET_KEY_RE = re.compile(r"\b(ATT-\d+)\b", re.IGNORECASE)


def _collect_ticket_helper_branches(ticket_key, cwd=None):
    """Returns local feature/<KEY>* and review/<KEY>* branches associated with `ticket_key` (ATT-10298)."""
    clean_upper = str(ticket_key or "").strip().upper()
    if not clean_upper:
        return []
    res = git_cmd(
        ["for-each-ref", "--format=%(refname:short)", "refs/heads/feature", "refs/heads/review"],
        cwd=cwd,
        check=False,
    )
    if res.returncode != 0:
        return []
    matched = []
    for raw in res.stdout.splitlines():
        name = raw.strip()
        m = _MANAGED_TICKET_BRANCH_RE.match(name)
        if m and m.group(1).upper() == clean_upper:
            matched.append(name)
    return sorted(set(matched))


def _collect_merged_ticket_timestamps(base_ref, cwd=None):
    """Maps uppercase ATT-<N> ticket keys merged onto `base_ref` to their latest commit timestamp."""
    res = git_cmd(["log", "--format=%ct%x1f%s", base_ref], cwd=cwd, check=False)
    if res.returncode != 0:
        return {}
    latest = {}
    for line in res.stdout.splitlines():
        if "\x1f" not in line:
            continue
        ts_str, subj = line.split("\x1f", 1)
        subj_clean = subj.strip()
        if not subj_clean or subj_clean.lower().startswith("wip("):
            continue
        try:
            ts_val = int(ts_str.strip())
        except ValueError:
            ts_val = 0
        for m in _COMMIT_TICKET_KEY_RE.finditer(subj_clean):
            key = m.group(1).upper()
            if key not in latest or ts_val > latest[key]:
                latest[key] = ts_val
    return latest


def cleanup_merged_branches(
    cwd=None,
    base_ref="develop",
    dry_run=False,
    include_remote=False,
    active_ticket_keys=None,
    lock_path=None,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
):
    """
    ATT-10298: Deterministically prunes stale local (and optionally remote) `feature/ATT-*` and
    `review/ATT-*` branches whose work is already merged on `base_ref` (ancestor OR squash-merged
    with no newer commits on the branch), while strictly preserving checked-out worktree branches,
    active/carryover WIP tickets, reopened branches with newer commits, and non-ATT branches.
    """
    def _impl():
        work_cwd = cwd or os.getcwd()
        base_check = git_cmd(["rev-parse", "--verify", "--quiet", base_ref], cwd=work_cwd, check=False)
        if base_check.returncode != 0:
            raise RuntimeError(f"Base ref '{base_ref}' does not exist in '{work_cwd}'.")

        worktrees = get_worktrees(cwd=work_cwd)
        checked_out_branches = set()
        protected_keys = {str(k).strip().upper() for k in (active_ticket_keys or ()) if str(k).strip()}
        for wt in worktrees:
            br = wt.get("branch") or ""
            if br.startswith("refs/heads/"):
                short_br = br[len("refs/heads/"):]
                checked_out_branches.add(short_br)
                m_wt = _MANAGED_TICKET_BRANCH_RE.match(short_br)
                if m_wt:
                    protected_keys.add(m_wt.group(1).upper())

        merged_ts = _collect_merged_ticket_timestamps(base_ref, cwd=work_cwd)

        def _classify(branch_name, git_ref_for_check):
            m = _MANAGED_TICKET_BRANCH_RE.match(branch_name)
            if not m:
                return False, "non_att_branch"
            tkey = m.group(1).upper()
            if branch_name in checked_out_branches or tkey in protected_keys:
                return False, "active_worktree_or_wip"
            anc = git_cmd(["merge-base", "--is-ancestor", git_ref_for_check, base_ref], cwd=work_cwd, check=False)
            if anc.returncode == 0:
                return True, "ancestor_of_base"
            if tkey in merged_ts:
                tip_res = git_cmd(["log", "-n", "1", "--format=%ct", git_ref_for_check], cwd=work_cwd, check=False)
                try:
                    tip_ts = int(tip_res.stdout.strip()) if tip_res.returncode == 0 else 0
                except ValueError:
                    tip_ts = 0
                if tip_ts and tip_ts <= merged_ts[tkey] + 60:
                    return True, "squash_merged_on_base"
                return False, "newer_commits_after_merge"
            return False, "unmerged_wip"

        local_res = git_cmd(
            ["for-each-ref", "--format=%(refname:short)", "refs/heads/feature", "refs/heads/review"],
            cwd=work_cwd,
            check=False,
        )
        local_branches = sorted(b.strip() for b in local_res.stdout.splitlines() if b.strip())

        deleted, would_delete, preserved = [], [], []
        for br in local_branches:
            ok_del, reason = _classify(br, f"refs/heads/{br}")
            if ok_del:
                entry = {"branch": br, "reason": reason}
                if dry_run:
                    would_delete.append(entry)
                else:
                    del_res = git_cmd(["branch", "-D", br], cwd=work_cwd, check=False)
                    if del_res.returncode == 0:
                        deleted.append(entry)
                    else:
                        preserved.append({"branch": br, "reason": f"delete_failed: {del_res.stderr.strip()}"})
            else:
                preserved.append({"branch": br, "reason": reason})

        remote_deleted, remote_would_delete, remote_preserved = [], [], []
        if include_remote:
            rem_res = git_cmd(
                ["for-each-ref", "--format=%(refname:short)", "refs/remotes/origin/feature", "refs/remotes/origin/review"],
                cwd=work_cwd,
                check=False,
            )
            rem_branches = sorted(b.strip() for b in rem_res.stdout.splitlines() if b.strip())
            for rbr in rem_branches:
                short_name = rbr[len("origin/"):] if rbr.startswith("origin/") else rbr
                ok_del, reason = _classify(short_name, f"refs/remotes/{rbr}")
                if ok_del:
                    entry = {"branch": rbr, "reason": reason}
                    if dry_run:
                        remote_would_delete.append(entry)
                    else:
                        push_res = git_cmd(["push", "origin", "--delete", short_name], cwd=work_cwd, check=False)
                        if push_res.returncode == 0:
                            remote_deleted.append(entry)
                        else:
                            remote_preserved.append({"branch": rbr, "reason": f"remote_delete_failed: {push_res.stderr.strip()}"})
                else:
                    remote_preserved.append({"branch": rbr, "reason": reason})

        return {
            "base_ref": base_ref,
            "dry_run": bool(dry_run),
            "include_remote": bool(include_remote),
            "deleted": deleted,
            "would_delete": would_delete,
            "preserved": preserved,
            "remote_deleted": remote_deleted,
            "remote_would_delete": remote_would_delete,
            "remote_preserved": remote_preserved,
        }

    if lock_path:
        with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
            return _impl()
    return _impl()


def run_merge_ticket(
    ticket_key,
    sprint=None,
    summary=None,
    cwd=None,
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_MERGE_TIMEOUT_SEC,
    agent_role=None,
    agent_model=None,
    reviewed_by=None,
    reviewer_model=None,
    reviewer_vendor=None,
    human_approved=None,
    verify_stage6_verdict=None,
    compile_smoke_check=None,
    cmd_timeout_sec=None,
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
            reviewer_model=reviewer_model,
            reviewer_vendor=reviewer_vendor,
            human_approved=human_approved,
            verify_stage6_verdict=verify_stage6_verdict,
            compile_smoke_check=compile_smoke_check,
            cmd_timeout_sec=cmd_timeout_sec,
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
        subprocess.run(["git", "-C", warm_wt, "rebase", "--abort"], capture_output=True, timeout=60)
        subprocess.run(["git", "-C", warm_wt, "merge", "--abort"], capture_output=True, timeout=60)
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
    guard_active = (
        _is_gradle_command(cmd)
        and os.environ.get("ATT_DISABLE_KOTLIN_DAEMON_GUARD") != "1"
    )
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
        if guard_active:
            guard_kotlin_compile_daemons()
        try:
            return _run_subprocess(
                cmd,
                cwd=info["warm_dir"],
                cmd_timeout_sec=cmd_timeout_sec,
            )
        finally:
            if guard_active:
                guard_kotlin_compile_daemons()


def _read_proc_ppid(pid_dir):
    """Reads PPID from /proc/<pid>/stat safely, handling spaces/parens in comm."""
    stat_path = os.path.join(pid_dir, "stat")
    try:
        with open(stat_path, "r", encoding="utf-8", errors="replace") as fh:
            raw = fh.read().strip()
    except OSError:
        return None
    rparen = raw.rfind(")")
    if rparen == -1:
        return None
    fields = raw[rparen + 1 :].split()
    if len(fields) < 2:
        return None
    try:
        return int(fields[1])
    except ValueError:
        return None


def collect_ancestor_pids(pid=None, proc_root="/proc"):
    """Returns {pid} union all ancestor PIDs up to init/1 so caller & parents are immune."""
    cur = int(os.getpid() if pid is None else pid)
    ancestors = {cur}
    if not proc_root or not os.path.isdir(proc_root):
        ppid = os.getppid()
        if ppid > 1:
            ancestors.add(ppid)
        return ancestors

    while cur > 1:
        ppid = _read_proc_ppid(os.path.join(proc_root, str(cur)))
        if ppid is None or ppid <= 0 or ppid in ancestors:
            break
        ancestors.add(ppid)
        cur = ppid
    return ancestors


def _discover_repo_worktree_markers(cwd=None):
    """Builds deduplicated cmdline substrings identifying this repo's worktrees."""
    markers = list(DEFAULT_REPO_WORKTREE_MARKERS)
    candidates = [
        DEFAULT_WARM_VERIFY_WORKTREE,
        os.path.realpath(DEFAULT_WARM_VERIFY_WORKTREE),
    ]
    base_cwd = os.path.abspath(cwd or os.getcwd())
    try:
        top = git_cmd(["rev-parse", "--show-toplevel"], cwd=base_cwd, check=True).stdout.strip()
        if top:
            candidates.extend([os.path.abspath(top), os.path.realpath(top)])
        for wt in get_worktrees(cwd=top or base_cwd):
            wt_path = wt.get("path")
            if wt_path:
                candidates.extend([os.path.abspath(wt_path), os.path.realpath(wt_path)])
    except Exception:
        pass

    for item in candidates:
        if item and item not in markers:
            markers.append(item)
    return markers


_GRADLE_JAVA_MAIN_CLASSES = frozenset({
    "org.gradle.wrapper.GradleWrapperMain",
    "org.gradle.launcher.GradleMain",
    "org.gradle.launcher.daemon.bootstrap.GradleDaemon",
    "worker.org.gradle.process.internal.worker.GradleWorkerMain",
})
_WRAPPER_SHELLS = frozenset({"sh", "bash", "dash", "zsh"})
_GRADLEW_NAMES = frozenset({"gradlew", "gradlew.bat"})


def _has_repo_worktree_path(args, markers):
    """Returns True if any argument references a repo worktree marker at a path boundary."""
    for arg in args:
        for marker in markers:
            if not marker:
                continue
            if marker.endswith(os.sep):
                pattern = rf"(?:^|[/:=]){re.escape(marker)}"
            else:
                pattern = rf"(?:^|[/:=]){re.escape(marker)}(?:$|[/:])"
            if re.search(pattern, arg):
                return True
    return False


def _read_proc_cmdline(pid_dir):
    """Reads and decodes NUL-delimited cmdline arguments from /proc/<pid>/cmdline."""
    cmdline_path = os.path.join(pid_dir, "cmdline")
    try:
        with open(cmdline_path, "rb") as fh:
            raw = fh.read()
    except OSError:
        return None
    if not raw:
        return None
    args = [
        part.decode("utf-8", errors="replace")
        for part in raw.split(b"\x00")
        if part
    ]
    return args or None


def _read_proc_uid(pid_dir):
    """Reads real UID from /proc/<pid>/status safely, returning None if absent/unreadable."""
    status_path = os.path.join(pid_dir, "status")
    try:
        with open(status_path, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                if line.startswith("Uid:"):
                    parts = line.split()
                    if len(parts) >= 2:
                        return int(parts[1])
                    return None
    except (OSError, ValueError):
        return None
    return None


def _is_java_exec_cmdline(cmdline_args):
    """Returns True if cmdline_args invokes java/java.exe directly or via flock."""
    if not cmdline_args:
        return False
    argv0_base = os.path.basename(cmdline_args[0]).lower()
    return argv0_base in ("java", "java.exe") or (
        argv0_base == "flock"
        and any(os.path.basename(a).lower() in ("java", "java.exe") for a in cmdline_args[1:])
    )


def _find_java_exec_arg(cmdline_args):
    """Returns the java executable path from cmdline_args, or None."""
    if not cmdline_args:
        return None
    argv0_base = os.path.basename(cmdline_args[0]).lower()
    if argv0_base in ("java", "java.exe"):
        return cmdline_args[0]
    if argv0_base == "flock":
        for arg in cmdline_args[1:]:
            if os.path.basename(arg).lower() in ("java", "java.exe"):
                return arg
    return None


def is_repo_gradle_process(cmdline_args, repo_markers=None):
    """
    Returns True strictly for Gradle wrapper executables or Java Gradle launcher/worker/
    test-executor processes whose arguments reference one of this repository's worktrees.
    """
    if not cmdline_args:
        return False

    argv0_base = os.path.basename(cmdline_args[0]).lower()
    markers = list(repo_markers) if repo_markers is not None else list(DEFAULT_REPO_WORKTREE_MARKERS)

    # 1. Direct ./gradlew or shell executing /path/to/gradlew (rejects bash -c / vim / git / rg)
    is_wrapper_exec = False
    if argv0_base in _GRADLEW_NAMES:
        is_wrapper_exec = _has_repo_worktree_path([cmdline_args[0]], markers)
    elif argv0_base in _WRAPPER_SHELLS and len(cmdline_args) >= 2:
        script_arg = cmdline_args[1]
        if os.path.basename(script_arg).lower() in _GRADLEW_NAMES:
            is_wrapper_exec = _has_repo_worktree_path([script_arg], markers)
    if is_wrapper_exec:
        return True

    # 2. Java JVM process (or flock wrapping java) running a Gradle main class / wrapper jar
    if not _is_java_exec_cmdline(cmdline_args):
        return False

    rest = cmdline_args[1:]
    has_gradle_marker = any(
        arg in _GRADLE_JAVA_MAIN_CLASSES
        or arg.strip("'\"").startswith("Gradle Test Executor")
        or arg.endswith("/gradle-wrapper.jar")
        or arg.endswith("/gradle-worker.jar")
        for arg in rest
    )
    if not has_gradle_marker:
        return False

    return _has_repo_worktree_path(cmdline_args, markers)


def is_kotlin_compile_daemon_process(cmdline_args):
    """Returns True strictly for Java processes running KotlinCompileDaemon."""
    if not _is_java_exec_cmdline(cmdline_args):
        return False
    return KOTLIN_COMPILE_DAEMON_MAIN_CLASS in cmdline_args[1:]


def is_live_gradle_parent_process(cmdline_args):
    """Returns True for live Gradle wrapper/launcher/daemon parent processes."""
    if not cmdline_args:
        return False
    argv0_base = os.path.basename(cmdline_args[0]).lower()
    if argv0_base in _GRADLEW_NAMES:
        return True
    if argv0_base in _WRAPPER_SHELLS and len(cmdline_args) >= 2:
        if os.path.basename(cmdline_args[1]).lower() in _GRADLEW_NAMES:
            return True
    if not _is_java_exec_cmdline(cmdline_args):
        return False
    return any(arg in GRADLE_LIVE_PARENT_MAIN_CLASSES for arg in cmdline_args[1:])


def scan_orphaned_gradle_processes(
    proc_root="/proc",
    repo_markers=None,
    self_pid=None,
    ancestor_pids=None,
):
    """
    Scans /proc for repo-scoped Gradle wrapper/worker processes while strictly
    excluding caller PID, ancestor PIDs, and unrelated Java/non-Gradle processes.
    """
    if not proc_root or not os.path.isdir(proc_root):
        return []

    cur_pid = int(os.getpid() if self_pid is None else self_pid)
    excluded = set(ancestor_pids) if ancestor_pids is not None else collect_ancestor_pids(cur_pid, proc_root=proc_root)
    excluded.add(cur_pid)
    markers = list(repo_markers) if repo_markers is not None else list(DEFAULT_REPO_WORKTREE_MARKERS)

    try:
        entries = os.listdir(proc_root)
    except OSError:
        return []

    matches = []
    for entry in entries:
        if not entry.isdigit():
            continue
        pid = int(entry)
        if pid <= 1 or pid in excluded:
            continue

        pid_dir = os.path.join(proc_root, entry)
        cmdline_args = _read_proc_cmdline(pid_dir)
        if not cmdline_args or not is_repo_gradle_process(cmdline_args, repo_markers=markers):
            continue

        matches.append(
            {
                "pid": pid,
                "ppid": _read_proc_ppid(pid_dir),
                "cmdline": cmdline_args,
            }
        )

    matches.sort(key=lambda item: item["pid"])
    return matches


def scan_kotlin_compile_daemons(
    proc_root="/proc",
    self_pid=None,
    ancestor_pids=None,
    owner_uid=None,
):
    """
    Scans /proc for KotlinCompileDaemon JVMs owned by the current user (when UID
    is readable), classifying each daemon as orphaned when its PPID <= 1 or its
    parent PID is not a live GradleDaemon/GradleMain/GradleWrapperMain process.
    """
    if not proc_root or not os.path.isdir(proc_root):
        return []

    cur_pid = int(os.getpid() if self_pid is None else self_pid)
    excluded = set(ancestor_pids) if ancestor_pids is not None else collect_ancestor_pids(cur_pid, proc_root=proc_root)
    excluded.add(cur_pid)
    expected_uid = os.getuid() if (owner_uid is None and hasattr(os, "getuid")) else owner_uid

    try:
        entries = os.listdir(proc_root)
    except OSError:
        return []

    live_gradle_pids = set()
    candidates = []
    for entry in entries:
        if not entry.isdigit():
            continue
        pid = int(entry)
        if pid <= 1:
            continue
        pid_dir = os.path.join(proc_root, entry)
        cmdline_args = _read_proc_cmdline(pid_dir)
        if not cmdline_args:
            continue

        if is_live_gradle_parent_process(cmdline_args):
            live_gradle_pids.add(pid)

        if pid in excluded or not is_kotlin_compile_daemon_process(cmdline_args):
            continue

        if expected_uid is not None:
            proc_uid = _read_proc_uid(pid_dir)
            if proc_uid is not None and proc_uid != expected_uid:
                continue

        candidates.append(
            {
                "pid": pid,
                "ppid": _read_proc_ppid(pid_dir),
                "cmdline": cmdline_args,
            }
        )

    for item in candidates:
        ppid = item["ppid"]
        item["orphaned"] = ppid is None or ppid <= 1 or ppid not in live_gradle_pids

    candidates.sort(key=lambda item: item["pid"])
    return candidates


def resolve_jstat_binary(cmdline_args=None, jstat_bin=None):
    """
    Resolves jstat from explicit override, the daemon's own JDK bin directory,
    PATH, or JAVA_HOME/bin. Returns None when unavailable (fail-open).
    """
    if jstat_bin is not None:
        return jstat_bin or None

    java_arg = _find_java_exec_arg(cmdline_args)
    if java_arg:
        java_dir = os.path.dirname(java_arg)
        if java_dir:
            for name in ("jstat", "jstat.exe"):
                cand = os.path.join(java_dir, name)
                if os.path.isfile(cand) and os.access(cand, os.X_OK):
                    return cand

    which_jstat = shutil.which("jstat")
    if which_jstat:
        return which_jstat

    java_home = (os.environ.get("JAVA_HOME") or "").strip()
    if java_home:
        for name in ("jstat", "jstat.exe"):
            cand = os.path.join(java_home, "bin", name)
            if os.path.isfile(cand) and os.access(cand, os.X_OK):
                return cand

    return None


def _parse_jstat_float(raw):
    text = (raw or "").strip()
    if not text or text in ("-", "?"):
        return None
    return float(text.replace(",", "."))


def parse_jstat_gcutil_output(output_text):
    """
    Parses `jstat -gcutil <pid>` stdout (handling ParallelGC/G1GC '-' columns and
    locale comma decimals) into {'old_pct', 'fgc', 'fgct', ...}, or None.
    """
    lines = [ln.strip() for ln in (output_text or "").splitlines() if ln.strip()]
    if len(lines) < 2:
        return None
    headers = lines[0].split()
    values = lines[-1].split()
    if len(headers) != len(values):
        return None
    row = dict(zip(headers, values))
    try:
        old_pct = _parse_jstat_float(row.get("O"))
        fgc_float = _parse_jstat_float(row.get("FGC"))
        fgct = _parse_jstat_float(row.get("FGCT"))
    except ValueError:
        return None
    if old_pct is None or fgc_float is None or fgct is None:
        return None

    parsed = {
        "old_pct": old_pct,
        "fgc": int(round(fgc_float)),
        "fgct": fgct,
    }
    for key, out_key in (("E", "eden_pct"), ("GCT", "gct")):
        try:
            val = _parse_jstat_float(row.get(key))
            if val is not None:
                parsed[out_key] = val
        except ValueError:
            pass
    return parsed


def sample_jstat_gcutil(pid, cmdline_args=None, jstat_bin=None, run_fn=None, timeout_sec=5.0):
    """
    Samples `jstat -gcutil <pid>` safely with LC_ALL=C. Returns parsed dict or None
    on missing jstat, subprocess error, timeout, or unparseable output (fail-open).
    """
    jstat_path = resolve_jstat_binary(cmdline_args=cmdline_args, jstat_bin=jstat_bin)
    if not jstat_path:
        return None

    runner = run_fn or subprocess.run
    env = dict(os.environ)
    env["LC_ALL"] = "C"
    env["LANG"] = "C"
    try:
        res = runner(
            [jstat_path, "-gcutil", str(pid)],
            capture_output=True,
            text=True,
            timeout=timeout_sec,
            env=env,
        )
    except (OSError, subprocess.SubprocessError, ValueError):
        return None

    if getattr(res, "returncode", 1) != 0:
        return None
    return parse_jstat_gcutil_output(getattr(res, "stdout", ""))


def is_kotlin_daemon_thrashing(
    samples,
    old_threshold_pct=DEFAULT_KOTLIN_THRASH_OLD_PCT,
    min_samples=DEFAULT_KOTLIN_THRASH_MIN_SAMPLES,
    min_fgc_delta=1,
    min_fgct_delta=0.0,
):
    """
    Returns True strictly when the trailing `min_samples` jstat snapshots all show
    OldGen >= old_threshold_pct AND monotonically rising FGC count + FGCT time.
    """
    if not samples or len(samples) < min_samples:
        return False

    window = samples[-min_samples:]
    for idx, sample in enumerate(window):
        if sample.get("old_pct", 0.0) < old_threshold_pct:
            return False
        if idx > 0:
            prev = window[idx - 1]
            if sample["fgc"] < prev["fgc"] or sample["fgct"] < prev["fgct"]:
                return False

    fgc_delta = window[-1]["fgc"] - window[0]["fgc"]
    fgct_delta = window[-1]["fgct"] - window[0]["fgct"]
    return fgc_delta >= min_fgc_delta and fgct_delta > min_fgct_delta


def guard_kotlin_compile_daemons(
    proc_root="/proc",
    dry_run=False,
    check_thrash=True,
    old_threshold_pct=DEFAULT_KOTLIN_THRASH_OLD_PCT,
    min_samples=DEFAULT_KOTLIN_THRASH_MIN_SAMPLES,
    sample_interval_sec=DEFAULT_KOTLIN_THRASH_SAMPLE_INTERVAL_SEC,
    min_fgc_delta=1,
    grace_sec=DEFAULT_PROCESS_GRACE_SEC,
    kill_fn=None,
    jstat_bin=None,
    run_fn=None,
    sleep_fn=None,
    self_pid=None,
    ancestor_pids=None,
    owner_uid=None,
):
    """
    Detects and (unless dry_run=True) reaps orphaned and Full-GC-thrashing
    KotlinCompileDaemon processes while leaving healthy daemons, caller/ancestor
    PIDs, and unrelated host JVMs untouched, failing open cleanly if jstat is absent.
    """
    daemons = scan_kotlin_compile_daemons(
        proc_root=proc_root,
        self_pid=self_pid,
        ancestor_pids=ancestor_pids,
        owner_uid=owner_uid,
    )
    orphaned_targets = [d for d in daemons if d["orphaned"]]
    parented = [d for d in daemons if not d["orphaned"]]

    thrashing_targets = []
    thrash_reasons = {}
    jstat_available = None

    if check_thrash and parented:
        histories = {}
        suspects = []
        for daemon in parented:
            sample = sample_jstat_gcutil(
                daemon["pid"],
                cmdline_args=daemon["cmdline"],
                jstat_bin=jstat_bin,
                run_fn=run_fn,
            )
            if sample is not None:
                jstat_available = True
                if sample["old_pct"] >= old_threshold_pct:
                    histories[daemon["pid"]] = [sample]
                    suspects.append(daemon)
            elif jstat_available is None:
                jstat_available = resolve_jstat_binary(daemon["cmdline"], jstat_bin=jstat_bin) is not None

        sleeper = sleep_fn or time.sleep
        for _ in range(max(0, min_samples - 1)):
            if not suspects:
                break
            if sample_interval_sec > 0.0:
                sleeper(sample_interval_sec)
            next_suspects = []
            for daemon in suspects:
                sample = sample_jstat_gcutil(
                    daemon["pid"],
                    cmdline_args=daemon["cmdline"],
                    jstat_bin=jstat_bin,
                    run_fn=run_fn,
                )
                if sample is None or sample["old_pct"] < old_threshold_pct:
                    continue
                histories[daemon["pid"]].append(sample)
                next_suspects.append(daemon)
            suspects = next_suspects

        for daemon in suspects:
            hist = histories.get(daemon["pid"], [])
            if is_kotlin_daemon_thrashing(
                hist,
                old_threshold_pct=old_threshold_pct,
                min_samples=min_samples,
                min_fgc_delta=min_fgc_delta,
            ):
                thrashing_targets.append(daemon)
                first_s, last_s = hist[0], hist[-1]
                thrash_reasons[daemon["pid"]] = (
                    f"fgc-thrash O={last_s['old_pct']:.2f}% "
                    f"FGC={first_s['fgc']}->{last_s['fgc']} "
                    f"FGCT={first_s['fgct']:.1f}s->{last_s['fgct']:.1f}s"
                )

    reaped_pids = []
    sigkilled_pids = []
    skipped_pids = []

    if not dry_run:
        to_reap = [(d["pid"], f"orphaned (ppid={d['ppid']})") for d in orphaned_targets]
        to_reap.extend((d["pid"], thrash_reasons[d["pid"]]) for d in thrashing_targets)
        for pid, reason in to_reap:
            outcome = _reap_pid(pid, kill_fn=kill_fn, grace_sec=grace_sec)
            print(
                f"[kotlin-daemon-guard] Terminated KotlinCompileDaemon PID {pid} ({reason}, outcome={outcome}).",
                file=sys.stderr,
                flush=True,
            )
            if outcome in ("terminated", "sigkilled"):
                reaped_pids.append(pid)
                if outcome == "sigkilled":
                    sigkilled_pids.append(pid)
            elif outcome == "permission_denied":
                skipped_pids.append(pid)

    return {
        "dry_run": bool(dry_run),
        "scanned_pids": [d["pid"] for d in daemons],
        "orphaned_pids": [d["pid"] for d in orphaned_targets],
        "thrashing_pids": [d["pid"] for d in thrashing_targets],
        "reaped_pids": reaped_pids,
        "sigkilled_pids": sigkilled_pids,
        "skipped_pids": skipped_pids,
        "jstat_available": jstat_available,
    }


class _KotlinDaemonWatchdog:
    """
    Lightweight background watchdog monitoring KotlinCompileDaemon via jstat -gcutil
    during locked Gradle commands so Full-GC wedges fail fast instead of stalling 15 min.
    """

    def __init__(
        self,
        poll_interval_sec=DEFAULT_KOTLIN_WATCHDOG_POLL_SEC,
        min_samples=DEFAULT_KOTLIN_WATCHDOG_MIN_SAMPLES,
        min_fgc_delta=DEFAULT_KOTLIN_WATCHDOG_MIN_FGC_DELTA,
        old_threshold_pct=DEFAULT_KOTLIN_THRASH_OLD_PCT,
        proc_root="/proc",
        jstat_bin=None,
        run_fn=None,
        kill_fn=None,
        grace_sec=DEFAULT_PROCESS_GRACE_SEC,
    ):
        self.poll_interval_sec = max(0.01, float(poll_interval_sec))
        self.min_samples = max(2, int(min_samples))
        self.min_fgc_delta = max(1, int(min_fgc_delta))
        self.old_threshold_pct = float(old_threshold_pct)
        self.proc_root = proc_root
        self.jstat_bin = jstat_bin
        self.run_fn = run_fn
        self.kill_fn = kill_fn
        self.grace_sec = grace_sec
        self._stop_event = threading.Event()
        self._histories = {}
        self._thread = None
        self.terminated_pids = []

    def poll_once(self):
        daemons = scan_kotlin_compile_daemons(proc_root=self.proc_root)
        active_pids = {d["pid"] for d in daemons}
        for stale_pid in list(self._histories.keys()):
            if stale_pid not in active_pids:
                self._histories.pop(stale_pid, None)

        for daemon in daemons:
            pid = daemon["pid"]
            sample = sample_jstat_gcutil(
                pid,
                cmdline_args=daemon["cmdline"],
                jstat_bin=self.jstat_bin,
                run_fn=self.run_fn,
            )
            if sample is None or sample["old_pct"] < self.old_threshold_pct:
                self._histories.pop(pid, None)
                continue
            hist = self._histories.setdefault(pid, [])
            hist.append(sample)
            if len(hist) > self.min_samples:
                del hist[: len(hist) - self.min_samples]
            if is_kotlin_daemon_thrashing(
                hist,
                old_threshold_pct=self.old_threshold_pct,
                min_samples=self.min_samples,
                min_fgc_delta=self.min_fgc_delta,
            ):
                first_s, last_s = hist[0], hist[-1]
                outcome = _reap_pid(pid, kill_fn=self.kill_fn, grace_sec=self.grace_sec)
                print(
                    f"[kotlin-daemon-guard] Watchdog terminated thrashing KotlinCompileDaemon PID {pid} "
                    f"(O={last_s['old_pct']:.2f}%, FGC={first_s['fgc']}->{last_s['fgc']}, "
                    f"FGCT={first_s['fgct']:.1f}s->{last_s['fgct']:.1f}s, outcome={outcome}).",
                    file=sys.stderr,
                    flush=True,
                )
                self._histories.pop(pid, None)
                if outcome in ("terminated", "sigkilled"):
                    self.terminated_pids.append(pid)

    def _run(self):
        while not self._stop_event.wait(self.poll_interval_sec):
            try:
                self.poll_once()
            except Exception:
                pass

    def start(self):
        self._thread = threading.Thread(target=self._run, name="kotlin-daemon-watchdog", daemon=True)
        self._thread.start()

    def stop(self):
        self._stop_event.set()
        if self._thread is not None:
            self._thread.join(timeout=2.0)


def _reap_pid(pid, kill_fn=None, grace_sec=DEFAULT_PROCESS_GRACE_SEC, poll_interval=0.05):
    """
    Sends SIGTERM to pid, polls for exit up to grace_sec, and falls back to SIGKILL.
    Returns status: 'terminated', 'sigkilled', 'already_exited', or 'permission_denied'.
    """
    sender = kill_fn or os.kill
    try:
        sender(pid, signal.SIGTERM)
    except ProcessLookupError:
        return "already_exited"
    except PermissionError:
        return "permission_denied"

    deadline = time.monotonic() + max(0.0, float(grace_sec))
    step = max(0.01, float(poll_interval))
    while True:
        try:
            sender(pid, 0)
        except ProcessLookupError:
            return "terminated"
        except PermissionError:
            return "permission_denied"
        remaining = deadline - time.monotonic()
        if remaining <= 0.0:
            break
        time.sleep(min(step, remaining))

    try:
        sender(pid, signal.SIGKILL)
        return "sigkilled"
    except ProcessLookupError:
        return "terminated"
    except PermissionError:
        return "permission_denied"


def cleanup_orphaned_gradle(
    lock_path=DEFAULT_LOCK_FILE,
    timeout_sec=DEFAULT_TIMEOUT_SEC,
    proc_root="/proc",
    repo_markers=None,
    repo_root=None,
    dry_run=False,
    grace_sec=DEFAULT_PROCESS_GRACE_SEC,
    kill_fn=None,
    stop_daemon_fn=None,
    self_pid=None,
    ancestor_pids=None,
    jstat_bin=None,
    run_fn=None,
    sleep_fn=None,
    owner_uid=None,
):
    """
    Scans and reaps orphaned repo-scoped Gradle wrapper/worker processes AND
    orphaned/thrashing KotlinCompileDaemon processes BEFORE acquiring
    /tmp/att_build_merge.lock (so an orphan holding the lock never deadlocks cleanup),
    then acquires the lock strictly to run `./gradlew --stop` (ATT-10390 / ATT-10578).
    """
    resolved_root = os.path.abspath(
        repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    )
    markers = (
        list(repo_markers)
        if repo_markers is not None
        else _discover_repo_worktree_markers(cwd=resolved_root)
    )

    targets = scan_orphaned_gradle_processes(
        proc_root=proc_root,
        repo_markers=markers,
        self_pid=self_pid,
        ancestor_pids=ancestor_pids,
    )
    reaped_pids = []
    sigkilled_pids = []
    skipped_pids = []
    daemon_stop_invoked = False
    daemon_stop_rc = None

    if not dry_run:
        # Reap orphans BEFORE acquiring sprint_lock so a lock-holding orphan never deadlocks cleanup.
        for target in targets:
            pid = target["pid"]
            outcome = _reap_pid(pid, kill_fn=kill_fn, grace_sec=grace_sec)
            if outcome in ("terminated", "sigkilled"):
                reaped_pids.append(pid)
                if outcome == "sigkilled":
                    sigkilled_pids.append(pid)
            elif outcome == "permission_denied":
                skipped_pids.append(pid)

    kotlin_daemon_cleanup = guard_kotlin_compile_daemons(
        proc_root=proc_root,
        dry_run=dry_run,
        check_thrash=True,
        grace_sec=grace_sec,
        kill_fn=kill_fn,
        jstat_bin=jstat_bin,
        run_fn=run_fn,
        sleep_fn=sleep_fn,
        self_pid=self_pid,
        ancestor_pids=ancestor_pids,
        owner_uid=owner_uid,
    )

    if not dry_run:
        with sprint_lock(lock_path=lock_path, timeout_sec=timeout_sec):
            if stop_daemon_fn is not None:
                daemon_stop_invoked = True
                daemon_stop_rc = int(stop_daemon_fn(resolved_root))
            else:
                gradlew_path = os.path.join(resolved_root, "gradlew")
                if os.path.isfile(gradlew_path):
                    daemon_stop_invoked = True
                    daemon_stop_rc = _run_subprocess(
                        [gradlew_path, "--stop"],
                        cwd=resolved_root,
                        cmd_timeout_sec=60.0,
                    )

    return {
        "dry_run": bool(dry_run),
        "lock_path": lock_path,
        "matched_pids": [t["pid"] for t in targets],
        "reaped_pids": reaped_pids,
        "sigkilled_pids": sigkilled_pids,
        "skipped_pids": skipped_pids,
        "targets": targets,
        "kotlin_daemon_cleanup": kotlin_daemon_cleanup,
        "daemon_stop_invoked": daemon_stop_invoked,
        "daemon_stop_rc": daemon_stop_rc,
    }


def _resolve_cli_lock_timeout(explicit_timeout, default_timeout=DEFAULT_TIMEOUT_SEC):
    """Resolves effective CLI lock timeout: explicit --timeout > $ATT_LOCK_TIMEOUT > default_timeout."""
    if explicit_timeout is not None:
        return float(explicit_timeout)
    env_val = (os.environ.get("ATT_LOCK_TIMEOUT") or "").strip()
    if env_val:
        return float(env_val)
    return float(default_timeout)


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
        default=None,
        help=(
            f"Timeout in seconds waiting for lock (default: {DEFAULT_TIMEOUT_SEC}s, "
            f"or {DEFAULT_MERGE_TIMEOUT_SEC}s for --merge-ticket, or $ATT_LOCK_TIMEOUT)."
        ),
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
        help="Producing agent model ID for commit trailer (REQ-PRO-108.3, ATT-9525; defaults to 'unspecified').",
    )
    parser.add_argument(
        "--reviewed-by",
        default=None,
        help="Reviewer identity for commit trailer (REQ-PRO-108.3).",
    )
    parser.add_argument(
        "--reviewer-model",
        default=None,
        help="Stage 6 reviewer model ID for Reviewed-by trailer (ATT-9525, e.g. claude-sonnet-5-5-high).",
    )
    parser.add_argument(
        "--reviewer-vendor",
        default=None,
        help="Stage 6 reviewer vendor for Reviewed-by trailer (ATT-9525, e.g. anthropic, google).",
    )
    parser.add_argument(
        "--human-approved",
        default=None,
        help="Explicit genuine human PO approval string for Human-Approved trailer (never fabricated).",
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
        "--cleanup-orphaned-gradle",
        action="store_true",
        help="Reap orphaned repo-scoped Gradle wrapper/worker processes and run ./gradlew --stop under flock.",
    )
    parser.add_argument(
        "--cleanup-merged-branches",
        action="store_true",
        help="Prune stale merged local (and optional --delete-remote) feature/ATT-* and review/ATT-* branches under flock (ATT-10298).",
    )
    parser.add_argument(
        "--base-ref",
        default="develop",
        help="Base ref for --cleanup-merged-branches (default: develop).",
    )
    parser.add_argument(
        "--delete-remote",
        action="store_true",
        help="With --cleanup-merged-branches, also prune merged origin/feature/ATT-* and origin/review/ATT-* remote branches.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="With --cleanup-orphaned-gradle or --cleanup-merged-branches, report matches without mutating processes or refs.",
    )
    parser.add_argument(
        "cmd",
        nargs=argparse.REMAINDER,
        help="Command to run under lock.",
    )

    args = parser.parse_args()

    if args.cmd_timeout is not None and (not math.isfinite(args.cmd_timeout) or args.cmd_timeout <= 0.0):
        parser.error("--cmd-timeout must be a finite number > 0")

    if args.check_status:
        busy = is_lock_busy(args.lock_file)
        if busy:
            print(f"LOCKED: {args.lock_file} is held by another process.")
            sys.exit(1)
        else:
            print(f"UNLOCKED: {args.lock_file} is free.")
            sys.exit(0)

    if args.cleanup_orphaned_gradle:
        try:
            summary = cleanup_orphaned_gradle(
                lock_path=args.lock_file,
                timeout_sec=_resolve_cli_lock_timeout(args.timeout, DEFAULT_TIMEOUT_SEC),
                dry_run=args.dry_run,
            )
            print(json.dumps(summary, indent=2))
            rc = summary.get("daemon_stop_rc")
            sys.exit(0 if rc in (None, 0) else int(rc))
        except _SignalInterrupt as sig_exc:
            sys.exit(128 + sig_exc.signum)
        except TimeoutError as te:
            print(f"ERROR: {te}", file=sys.stderr)
            sys.exit(124)
        except Exception as exc:
            print(f"ERROR: Failed orphaned Gradle cleanup: {exc}", file=sys.stderr)
            sys.exit(1)

    if args.cleanup_merged_branches:
        try:
            summary = cleanup_merged_branches(
                base_ref=args.base_ref,
                dry_run=args.dry_run,
                include_remote=args.delete_remote,
                lock_path=(None if args.dry_run else args.lock_file),
                timeout_sec=_resolve_cli_lock_timeout(args.timeout, DEFAULT_TIMEOUT_SEC),
            )
            print(json.dumps(summary, indent=2))
            sys.exit(0)
        except TimeoutError as te:
            print(f"ERROR: {te}", file=sys.stderr)
            sys.exit(124)
        except Exception as exc:
            print(f"ERROR: Failed merged branch cleanup: {exc}", file=sys.stderr)
            sys.exit(1)

    if args.merge_ticket:
        try:
            ret = run_merge_ticket(
                ticket_key=args.merge_ticket,
                sprint=args.sprint,
                summary=args.summary,
                lock_path=args.lock_file,
                timeout_sec=_resolve_cli_lock_timeout(args.timeout, DEFAULT_MERGE_TIMEOUT_SEC),
                agent_role=args.agent_role,
                agent_model=args.agent_model,
                reviewed_by=args.reviewed_by,
                reviewer_model=args.reviewer_model,
                reviewer_vendor=args.reviewer_vendor,
                human_approved=args.human_approved,
                verify_stage6_verdict=(False if args.skip_verdict_check else None),
                cmd_timeout_sec=args.cmd_timeout,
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
                timeout_sec=_resolve_cli_lock_timeout(args.timeout, DEFAULT_TIMEOUT_SEC),
                cmd_timeout_sec=args.cmd_timeout,
            )
            sys.exit(ret)
        except _SignalInterrupt as sig_exc:
            sys.exit(128 + sig_exc.signum)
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
            timeout_sec=_resolve_cli_lock_timeout(args.timeout, DEFAULT_TIMEOUT_SEC),
            cmd_timeout_sec=args.cmd_timeout,
        )
        sys.exit(ret)
    except _SignalInterrupt as sig_exc:
        sys.exit(128 + sig_exc.signum)
    except TimeoutError as te:
        print(f"ERROR: {te}", file=sys.stderr)
        sys.exit(124)
    except Exception as exc:
        print(f"ERROR: Failed to run command under lock: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
