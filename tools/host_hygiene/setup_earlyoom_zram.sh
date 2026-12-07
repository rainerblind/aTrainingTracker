#!/usr/bin/env bash
# setup_earlyoom_zram.sh
# Idempotent host OS OOM responsiveness & compressed RAM swap setup (ATT-10242).
# Configures:
#   1. earlyoom (-m 5 -s 10) with critical daemon protection (--avoid) and
#      runaway build/language_server prioritization (--prefer).
#   2. systemd-zram-generator (/etc/systemd/zram-generator.conf) for fast
#      compressed RAM swap (zstd, priority 100) ahead of disk swap (/swap.img).
#
# Supports --dry-run (no root required) and --check (read-only status check).

set -euo pipefail

DRY_RUN=0
CHECK_ONLY=0
ENABLE_ZRAM=1

# earlyoom matches --avoid/--prefer against 15-byte truncated /proc/<pid>/comm
# (e.g. systemd-journald -> systemd-journal, qemu-system-x86_64 -> qemu-system-x86).
EARLYOOM_AVOID_REGEX='(^|/)(systemd|systemd-journal(d)?|snapd|gnome-shell|sshd|dbus-daemon)$'
EARLYOOM_PREFER_REGEX='(^|/)(language_server.*|java|gradle|qemu-system.*)$'
# Note: systemd EnvironmentFile + ExecStart passes $EARLYOOM_ARGS without shell quote stripping,
# so regexes (which contain no whitespace) must not be wrapped in inner quotes.
EARLYOOM_ARGS_VALUE="-m 5 -s 10 -r 60 --avoid ${EARLYOOM_AVOID_REGEX} --prefer ${EARLYOOM_PREFER_REGEX}"

EARLYOOM_DEFAULT_FILE="/etc/default/earlyoom"
ZRAM_CONF_FILE="/etc/systemd/zram-generator.conf"

usage() {
    cat <<'EOF'
Usage: setup_earlyoom_zram.sh [OPTIONS]

Options:
  --dry-run   Print planned apt/systemd commands and config files without modifying the host.
  --check     Check current earlyoom and zram status read-only (no sudo required).
  --no-zram   Configure earlyoom only and skip systemd-zram-generator setup.
  -h, --help  Show this help message.
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --dry-run)
            DRY_RUN=1
            shift
            ;;
        --check)
            CHECK_ONLY=1
            shift
            ;;
        --no-zram)
            ENABLE_ZRAM=0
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

log() {
    printf '[setup-earlyoom-zram] %s\n' "$*"
}

print_configs() {
    cat <<EOF
--- $EARLYOOM_DEFAULT_FILE ---
EARLYOOM_ARGS="${EARLYOOM_ARGS_VALUE}"
EOF
    if (( ENABLE_ZRAM )); then
        cat <<EOF
--- $ZRAM_CONF_FILE ---
[zram0]
zram-size = min(ram / 2, 8192)
compression-algorithm = zstd
swap-priority = 100
EOF
    fi
}

run_check() {
    log "Checking earlyoom status:"
    if command -v systemctl >/dev/null 2>&1; then
        systemctl is-enabled earlyoom 2>/dev/null || true
        systemctl is-active earlyoom 2>/dev/null || true
    fi
    if [[ -f "$EARLYOOM_DEFAULT_FILE" ]]; then
        cat "$EARLYOOM_DEFAULT_FILE"
    else
        log "$EARLYOOM_DEFAULT_FILE not present."
    fi

    log "Checking swap / zram devices:"
    if command -v swapon >/dev/null 2>&1; then
        swapon --show || true
    fi
    if [[ -f "$ZRAM_CONF_FILE" ]]; then
        cat "$ZRAM_CONF_FILE"
    else
        log "$ZRAM_CONF_FILE not present."
    fi

    log "AC-5 24h language_server RSS+Swap sampling snippet:"
    cat <<'EOF'
python3 tools/host_memory_hygiene.py --json | jq '{rss_mib: .language_server.rss_mib, swap_mib: .language_server.swap_mib, total_mib: .language_server.total_mib, pids: .language_server.pids, host_available_mib: .host_available_mib}'
EOF
}

if (( CHECK_ONLY )); then
    run_check
    exit 0
fi

if (( DRY_RUN )); then
    log "DRY-RUN: No system changes will be made."
    if (( ENABLE_ZRAM )); then
        log "DRY-RUN: apt-get update && apt-get install -y earlyoom systemd-zram-generator"
    else
        log "DRY-RUN: apt-get update && apt-get install -y earlyoom"
    fi
    print_configs
    log "DRY-RUN: systemctl enable --now earlyoom && systemctl restart earlyoom"
    if (( ENABLE_ZRAM )); then
        log "DRY-RUN: systemctl daemon-reload && systemctl start systemd-zram-setup@zram0.service && swapon --show"
    fi
    exit 0
fi

if [[ "$(id -u)" -ne 0 ]]; then
    printf 'Error: setup_earlyoom_zram.sh must be run with sudo/root unless --dry-run or --check is used.\n' >&2
    printf 'Example: sudo bash %s\n' "${BASH_SOURCE[0]}" >&2
    exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update
if (( ENABLE_ZRAM )); then
    apt-get install -y earlyoom systemd-zram-generator
else
    apt-get install -y earlyoom
fi

cat >"$EARLYOOM_DEFAULT_FILE" <<EOF
# Managed by tools/host_hygiene/setup_earlyoom_zram.sh (ATT-10242)
EARLYOOM_ARGS="${EARLYOOM_ARGS_VALUE}"
EOF

systemctl enable --now earlyoom
systemctl restart earlyoom
log "earlyoom enabled and restarted."

if (( ENABLE_ZRAM )); then
    cat >"$ZRAM_CONF_FILE" <<'EOF'
# Managed by tools/host_hygiene/setup_earlyoom_zram.sh (ATT-10242)
[zram0]
zram-size = min(ram / 2, 8192)
compression-algorithm = zstd
swap-priority = 100
EOF
    systemctl daemon-reload
    systemctl start systemd-zram-setup@zram0.service
    log "zram0 swap device configured and started."
fi

log "Verification:"
systemctl --no-pager --full status earlyoom || true
swapon --show || true
