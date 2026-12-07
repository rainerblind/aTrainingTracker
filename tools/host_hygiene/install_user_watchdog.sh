#!/usr/bin/env bash
# install_user_watchdog.sh
# Idempotent user-space installer for att-antigravity-watchdog (ATT-10242).
# Installs script to ~/.local/bin, systemd --user units to ~/.config/systemd/user,
# writes ~/.cache/att_host_hygiene/helper_installed for tools/host_memory_hygiene.py,
# and optionally enables & starts att-antigravity-watchdog.timer.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DRY_RUN=0
NO_ENABLE=0

usage() {
    cat <<'EOF'
Usage: install_user_watchdog.sh [OPTIONS]

Options:
  --no-enable   Install files and helper_installed marker without running systemctl --user enable --now.
  --dry-run     Print planned operations without modifying any files or systemd units.
  -h, --help    Show this help message.
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --no-enable)
            NO_ENABLE=1
            shift
            ;;
        --dry-run)
            DRY_RUN=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            printf 'Unknown option: %s\n' "$1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

BIN_DIR="$HOME/.local/bin"
SYSTEMD_USER_DIR="$HOME/.config/systemd/user"
HYGIENE_DIR="${ATT_HYGIENE_DIR:-$HOME/.cache/att_host_hygiene}"
MARKER_FILE="$HYGIENE_DIR/helper_installed"

SRC_SCRIPT="$SCRIPT_DIR/att-antigravity-watchdog.sh"
SRC_SERVICE="$SCRIPT_DIR/att-antigravity-watchdog.service"
SRC_TIMER="$SCRIPT_DIR/att-antigravity-watchdog.timer"

DST_SCRIPT="$BIN_DIR/att-antigravity-watchdog.sh"
DST_SERVICE="$SYSTEMD_USER_DIR/att-antigravity-watchdog.service"
DST_TIMER="$SYSTEMD_USER_DIR/att-antigravity-watchdog.timer"

for req in "$SRC_SCRIPT" "$SRC_SERVICE" "$SRC_TIMER"; do
    if [[ ! -f "$req" ]]; then
        printf 'Error: Required source file missing: %s\n' "$req" >&2
        exit 1
    fi
done

log() {
    printf '[install-user-watchdog] %s\n' "$*"
}

if (( DRY_RUN )); then
    log "DRY-RUN: mkdir -p $BIN_DIR $SYSTEMD_USER_DIR $HYGIENE_DIR"
    log "DRY-RUN: install -m 0755 $SRC_SCRIPT $DST_SCRIPT"
    log "DRY-RUN: install -m 0644 $SRC_SERVICE $DST_SERVICE"
    log "DRY-RUN: install -m 0644 $SRC_TIMER $DST_TIMER"
    log "DRY-RUN: write marker $MARKER_FILE"
    if (( NO_ENABLE )); then
        log "DRY-RUN: --no-enable set; skipping systemctl --user daemon-reload && systemctl --user enable --now att-antigravity-watchdog.timer"
    else
        log "DRY-RUN: systemctl --user daemon-reload && systemctl --user enable --now att-antigravity-watchdog.timer"
    fi
    exit 0
fi

mkdir -p "$BIN_DIR" "$SYSTEMD_USER_DIR" "$HYGIENE_DIR"
install -m 0755 "$SRC_SCRIPT" "$DST_SCRIPT"
install -m 0644 "$SRC_SERVICE" "$DST_SERVICE"
install -m 0644 "$SRC_TIMER" "$DST_TIMER"

cat >"$MARKER_FILE" <<EOF
installed_at=$(date -Iseconds)
script=$DST_SCRIPT
unit=att-antigravity-watchdog.timer
EOF

log "Installed $DST_SCRIPT (+x)"
log "Installed $DST_SERVICE and $DST_TIMER"
log "Wrote helper marker: $MARKER_FILE"

if (( NO_ENABLE )); then
    log "--no-enable specified; run manually to activate:"
    printf '  systemctl --user daemon-reload && systemctl --user enable --now att-antigravity-watchdog.timer\n'
    exit 0
fi

log "Running: systemctl --user daemon-reload && systemctl --user enable --now att-antigravity-watchdog.timer"
systemctl --user daemon-reload
systemctl --user enable --now att-antigravity-watchdog.timer
log "Watchdog timer enabled and active."
