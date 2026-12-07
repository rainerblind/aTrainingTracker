#!/usr/bin/env bash
# att-antigravity-watchdog.sh
# External systemd --user boundary-restart and crash-recovery helper for Antigravity
# (ATT-10242 / companion to tools/host_memory_hygiene.py ATT-10241).
#
# Behavior:
# 1. Manual opt-out guard (AC-4): If $ATT_HYGIENE_DIR/manual_stop exists, log and exit 0.
# 2. Planned boundary restart (AC-2 & AC-3): When $ATT_HYGIENE_DIR/restart_requested.json exists,
#    independently verify:
#      (a) git -C "$ATT_REPO_DIR" branch --list 'sprint/*' is empty, AND
#      (b) schicht_master_state.json exists, parses cleanly, and reports "state": "IDLE".
#    If either check fails, log a clear warning and exit 0 without touching Antigravity.
#    When both pass, gracefully stop Antigravity (SIGTERM + grace wait + fallback SIGKILL),
#    remove restart_requested.json, and relaunch Antigravity in the graphical session.
# 3. Crash / unexpected-exit recovery: If restart_requested.json is absent, manual_stop is absent,
#    ATT_CRASH_RECOVERY=1 (default), and Antigravity is not running, relaunch Antigravity.

set -euo pipefail

ATT_REPO_DIR="${ATT_REPO_DIR:-/home/rainer/AndroidStudioProjects/aTrainingTracker}"
ATT_HYGIENE_DIR="${ATT_HYGIENE_DIR:-$HOME/.cache/att_host_hygiene}"
ATT_BRAIN_ROOT="${ATT_BRAIN_ROOT:-$HOME/.gemini/antigravity/brain}"
ATT_MASTER_STATE_FILE="${ATT_MASTER_STATE_FILE:-}"
ATT_RESTART_CMD="${ATT_RESTART_CMD:-}"
ATT_STOP_CMD="${ATT_STOP_CMD:-}"
ATT_CHECK_ALIVE_CMD="${ATT_CHECK_ALIVE_CMD:-}"
ATT_DRY_RUN="${ATT_DRY_RUN:-0}"
ATT_CRASH_RECOVERY="${ATT_CRASH_RECOVERY:-1}"
ATT_STOP_GRACE_SEC="${ATT_STOP_GRACE_SEC:-15}"
ATT_ANTIGRAVITY_BIN="${ATT_ANTIGRAVITY_BIN:-/snap/bin/antigravity}"

TRIGGER_FILE="$ATT_HYGIENE_DIR/restart_requested.json"
MANUAL_STOP_FILE="$ATT_HYGIENE_DIR/manual_stop"
LOCK_FILE="$ATT_HYGIENE_DIR/watchdog.lock"

log() {
    printf '[att-antigravity-watchdog %s] %s\n' "$(date '+%Y-%m-%dT%H:%M:%S%z')" "$*"
}

warn() {
    printf '[att-antigravity-watchdog %s] WARNING: %s\n' "$(date '+%Y-%m-%dT%H:%M:%S%z')" "$*" >&2
}

is_truthy() {
    case "${1:-0}" in
        1|true|TRUE|yes|YES|on|ON) return 0 ;;
        *) return 1 ;;
    esac
}

resolve_master_state_file() {
    if [[ -n "$ATT_MASTER_STATE_FILE" ]]; then
        printf '%s\n' "$ATT_MASTER_STATE_FILE"
        return 0
    fi

    # Prefer the master_conversation_id recorded inside restart_requested.json.
    if [[ -f "$TRIGGER_FILE" ]] && command -v python3 >/dev/null 2>&1; then
        local master_id=""
        master_id="$(python3 - "$TRIGGER_FILE" <<'PY' 2>/dev/null || true
import json, sys
try:
    with open(sys.argv[1], "r", encoding="utf-8") as fh:
        data = json.load(fh)
    if isinstance(data, dict):
        val = str(data.get("master_conversation_id") or "").strip()
        if val:
            print(val)
except Exception:
    pass
PY
)"
        if [[ -n "$master_id" ]]; then
            printf '%s/%s/scratch/schicht_master_state.json\n' "$ATT_BRAIN_ROOT" "$master_id"
            return 0
        fi
    fi

    # Fallback: most recently modified schicht_master_state.json under ATT_BRAIN_ROOT.
    if [[ -d "$ATT_BRAIN_ROOT" ]]; then
        local newest=""
        newest="$(python3 - "$ATT_BRAIN_ROOT" <<'PY' 2>/dev/null || true
import glob, os, sys
pattern = os.path.join(sys.argv[1], "*", "scratch", "schicht_master_state.json")
candidates = [p for p in glob.glob(pattern) if os.path.isfile(p)]
if len(candidates) == 1:
    print(candidates[0])
elif len(candidates) > 1:
    candidates.sort(key=os.path.getmtime, reverse=True)
    print(candidates[0])
PY
)"
        if [[ -n "$newest" ]]; then
            printf '%s\n' "$newest"
            return 0
        fi
    fi

    return 1
}

verify_idle_boundary() {
    if ! command -v git >/dev/null 2>&1; then
        warn "git binary not found; refusing boundary restart."
        return 1
    fi

    if [[ ! -d "$ATT_REPO_DIR" ]] || ! git -C "$ATT_REPO_DIR" rev-parse --git-dir >/dev/null 2>&1; then
        warn "ATT_REPO_DIR is not a valid git repository ($ATT_REPO_DIR); refusing boundary restart."
        return 1
    fi

    local sprint_branches=""
    if ! sprint_branches="$(git -C "$ATT_REPO_DIR" branch --list 'sprint/*' 2>/dev/null)"; then
        warn "Failed to query git sprint/* branches in $ATT_REPO_DIR; refusing boundary restart."
        return 1
    fi
    if [[ -n "${sprint_branches//[[:space:]]/}" ]]; then
        warn "Active sprint/* branch(es) detected (${sprint_branches//$'\n'/, }); refusing boundary restart."
        return 1
    fi

    local state_file=""
    if ! state_file="$(resolve_master_state_file)" || [[ -z "$state_file" ]]; then
        warn "schicht_master_state.json path could not be resolved; refusing boundary restart."
        return 1
    fi

    if [[ ! -f "$state_file" ]]; then
        warn "Master state file missing ($state_file); refusing boundary restart."
        return 1
    fi

    if ! command -v python3 >/dev/null 2>&1; then
        warn "python3 not found to validate $state_file; refusing boundary restart."
        return 1
    fi

    local state_check=""
    state_check="$(python3 - "$state_file" <<'PY' 2>/dev/null || printf 'PARSE_ERROR\n'
import json, sys
try:
    with open(sys.argv[1], "r", encoding="utf-8") as fh:
        data = json.load(fh)
    if not isinstance(data, dict):
        print("NOT_DICT")
    else:
        state = str(data.get("state") or "").strip().upper()
        print(f"STATE:{state or 'UNSET'}")
except Exception as exc:
    print(f"PARSE_ERROR:{exc}")
PY
)"
    if [[ "$state_check" != "STATE:IDLE" ]]; then
        warn "Master state is not IDLE ($state_check in $state_file); refusing boundary restart."
        return 1
    fi

    return 0
}

find_antigravity_pids() {
    local uid
    uid="$(id -u)"
    # Strictly anchor argv[0] to Antigravity binary/installation paths so unrelated shells,
    # scripts, or non-Antigravity language servers are never matched.
    pgrep -u "$uid" -f '^(/snap/antigravity/[^ ]*/antigravity|[^ ]*/antigravity/antigravity|(/snap/antigravity/|[^ ]*/antigravity/)([^ ]*/)?language_server)( |$)' 2>/dev/null \
        | grep -v -E "^($$|${BASHPID:-$$})$" || true
}

check_antigravity_alive() {
    if [[ -n "$ATT_CHECK_ALIVE_CMD" ]]; then
        bash -c "$ATT_CHECK_ALIVE_CMD"
        return $?
    fi

    local uid
    uid="$(id -u)"
    pgrep -u "$uid" -f '^(/snap/antigravity/[^ ]*/antigravity|[^ ]*/antigravity/antigravity)( |$)' >/dev/null 2>&1
}

stop_antigravity() {
    if [[ -n "$ATT_STOP_CMD" ]]; then
        log "Running ATT_STOP_CMD..."
        bash -c "$ATT_STOP_CMD"
        return $?
    fi

    local pids=""
    pids="$(find_antigravity_pids)"
    if [[ -z "${pids//[[:space:]]/}" ]]; then
        log "No running Antigravity/language_server processes found to stop."
        return 0
    fi

    log "Sending SIGTERM to Antigravity processes: ${pids//$'\n'/ }"
    # shellcheck disable=SC2086
    kill -TERM $pids 2>/dev/null || true

    local waited=0
    while (( waited < ATT_STOP_GRACE_SEC )); do
        pids="$(find_antigravity_pids)"
        if [[ -z "${pids//[[:space:]]/}" ]]; then
            log "Antigravity exited gracefully after ${waited}s."
            return 0
        fi
        sleep 1
        waited=$(( waited + 1 ))
    done

    pids="$(find_antigravity_pids)"
    if [[ -n "${pids//[[:space:]]/}" ]]; then
        warn "Antigravity still alive after ${ATT_STOP_GRACE_SEC}s; sending SIGKILL to: ${pids//$'\n'/ }"
        # shellcheck disable=SC2086
        kill -KILL $pids 2>/dev/null || true
        sleep 1
    fi
    return 0
}

import_graphical_session_env() {
    if command -v systemctl >/dev/null 2>&1; then
        local line key val
        while IFS= read -r line; do
            key="${line%%=*}"
            val="${line#*=}"
            case "$key" in
                DISPLAY|WAYLAND_DISPLAY|XDG_RUNTIME_DIR|DBUS_SESSION_BUS_ADDRESS|XAUTHORITY)
                    if [[ -z "${!key:-}" && -n "$val" ]]; then
                        export "${key}=${val}"
                    fi
                    ;;
            esac
        done < <(systemctl --user show-environment 2>/dev/null || true)
    fi

    if [[ -z "${XDG_RUNTIME_DIR:-}" ]]; then
        export XDG_RUNTIME_DIR="/run/user/$(id -u)"
    fi
    if [[ -z "${DISPLAY:-}" && -z "${WAYLAND_DISPLAY:-}" ]]; then
        export DISPLAY=":0"
    fi
}

relaunch_antigravity() {
    # Release lock FD 9 so a detached background Antigravity process never holds watchdog.lock.
    if [[ "${_WATCHDOG_LOCK_HELD:-0}" == "1" ]]; then
        flock -u 9 2>/dev/null || true
        exec 9>&- || true
        _WATCHDOG_LOCK_HELD=0
    fi

    if [[ -n "$ATT_RESTART_CMD" ]]; then
        log "Running ATT_RESTART_CMD..."
        bash -c "$ATT_RESTART_CMD"
        return $?
    fi

    import_graphical_session_env
    local bin="$ATT_ANTIGRAVITY_BIN"
    if [[ ! -x "$bin" ]]; then
        bin="$(command -v antigravity 2>/dev/null || true)"
    fi
    if [[ -z "$bin" || ! -x "$bin" ]]; then
        warn "Antigravity executable not found ($ATT_ANTIGRAVITY_BIN); cannot relaunch."
        return 1
    fi

    log "Relaunching Antigravity ($bin) in graphical session (DISPLAY=${DISPLAY:-unset}, WAYLAND_DISPLAY=${WAYLAND_DISPLAY:-unset})..."
    nohup "$bin" </dev/null >/dev/null 2>&1 &
    return 0
}

main() {
    mkdir -p "$ATT_HYGIENE_DIR"

    _WATCHDOG_LOCK_HELD=0
    if command -v flock >/dev/null 2>&1; then
        exec 9>"$LOCK_FILE"
        if ! flock -n 9; then
            log "Another watchdog instance is running; exiting."
            exit 0
        fi
        _WATCHDOG_LOCK_HELD=1
    fi

    # AC-4: Manual opt-out guard suppresses both planned boundary restarts and crash recovery.
    if [[ -e "$MANUAL_STOP_FILE" ]]; then
        log "Manual opt-out flag present ($MANUAL_STOP_FILE); skipping boundary restart and crash recovery."
        exit 0
    fi

    # AC-2 & AC-3: Planned boundary restart when restart_requested.json is present.
    if [[ -f "$TRIGGER_FILE" ]]; then
        log "Detected restart trigger: $TRIGGER_FILE"
        if ! verify_idle_boundary; then
            warn "Boundary safety guard failed; keeping $TRIGGER_FILE untouched and exiting without restart."
            exit 0
        fi

        if is_truthy "$ATT_DRY_RUN"; then
            log "DRY_RUN=1: Verified IDLE boundary (0 sprint/* branches, IDLE state). Would stop Antigravity, remove $TRIGGER_FILE, and relaunch."
            exit 0
        fi

        stop_antigravity
        rm -f "$TRIGGER_FILE"
        log "Removed $TRIGGER_FILE after graceful stop."
        relaunch_antigravity
        exit 0
    fi

    # Crash / unexpected-exit recovery when no restart trigger is pending.
    if is_truthy "$ATT_CRASH_RECOVERY"; then
        if check_antigravity_alive; then
            exit 0
        fi
        if is_truthy "$ATT_DRY_RUN"; then
            log "DRY_RUN=1: Antigravity is not running and manual_stop is absent; would relaunch."
            exit 0
        fi
        log "Antigravity is not running and manual_stop is absent; triggering crash-recovery relaunch."
        relaunch_antigravity
        exit 0
    fi

    exit 0
}

if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
    main "$@"
fi
