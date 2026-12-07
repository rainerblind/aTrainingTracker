# Host OS OOM & Antigravity Watchdog Hygiene (`ATT-10242`)

Companion host-side hardening scripts for [`tools/host_memory_hygiene.py`](../host_memory_hygiene.py) (`ATT-10241` / `REQ-PRO-150`).

## Components

| File | Purpose |
| :--- | :--- |
| `att-antigravity-watchdog.sh` | `systemd --user` boundary-restart & crash-recovery script. Enforces `manual_stop` opt-out (`AC-4`), active `sprint/*` branch guard + `schicht_master_state.json == "IDLE"` guard (`AC-3`), graceful stop + `restart_requested.json` cleanup + session relaunch (`AC-2`), and unexpected-exit relaunch. |
| `att-antigravity-watchdog.service` | `systemd --user` oneshot unit (`KillMode=process`). |
| `att-antigravity-watchdog.timer` | 60-second timer (`OnBootSec=60s`, `OnUnitActiveSec=60s`). |
| `install_user_watchdog.sh` | Idempotent installer copying script to `~/.local/bin/att-antigravity-watchdog.sh`, units to `~/.config/systemd/user/`, writing `~/.cache/att_host_hygiene/helper_installed`, and enabling the timer. |
| `setup_earlyoom_zram.sh` | Idempotent `sudo` host setup for `earlyoom` (`-m 5 -s 10`, protecting 15-byte Linux `comm` names `systemd`, `systemd-journal`/`systemd-journald`, `snapd`, `gnome-shell`, `sshd`, `dbus-daemon`; preferring `language_server*`, `java`, `gradle`, `qemu-system*`) and compressed `zram` swap (`systemd-zram-generator`). Supports `--dry-run` and `--check`. |

## PO Activation Commands

1. **Install `earlyoom` + `zram` (`sudo`, one-time host setup)**:
   ```bash
   sudo bash tools/host_hygiene/setup_earlyoom_zram.sh
   ```
2. **Install & enable user-space Antigravity watchdog (no `sudo`)**:
   ```bash
   bash tools/host_hygiene/install_user_watchdog.sh
   ```
3. **Verify activation**:
   ```bash
   systemctl status earlyoom --no-pager
   swapon --show
   systemctl --user status att-antigravity-watchdog.timer --no-pager
   ```
4. **Pause automatic restarts/recovery intentionally (`AC-4`)**:
   ```bash
   touch ~/.cache/att_host_hygiene/manual_stop
   # Remove when resuming unattended Schichten:
   rm -f ~/.cache/att_host_hygiene/manual_stop
   ```
5. **Sample 24h `language_server` RSS + Swap baseline (`AC-5`)**:
   ```bash
   python3 tools/host_memory_hygiene.py --json
   # Or quick /proc one-liner:
   ps -C language_server -o pid,rss,vsz,etimes,cmd && grep -E 'VmRSS|VmSwap' /proc/$(pgrep -x language_server | head -n1)/status
   ```
