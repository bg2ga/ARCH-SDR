#!/bin/bash
# ARCH SDRplay/audio watchdog. Recovers a wedged RSP1, SDRplay API, or
# OpenWebRX DSP without waiting for a manual power cycle.
set -u

exec 9>/run/sdrplay-watchdog.lock
flock -n 9 || exit 0

STATE_DIR=/run/sdrplay-watchdog
LAST_RECOVERY_FILE=${STATE_DIR}/last-recovery
mkdir -p "${STATE_DIR}"

now=$(date +%s)
last_recovery=$(cat "${LAST_RECOVERY_FILE}" 2>/dev/null || echo $((now - 300)))
case "${last_recovery}" in
    ''|*[!0-9]*) last_recovery=$((now - 300)) ;;
esac
if [ "${last_recovery}" -gt "${now}" ]; then
    last_recovery=$((now - 300))
fi
if [ $((now - last_recovery)) -lt 45 ]; then
    exit 0
fi

RSP1_PATH=/sys/bus/usb/devices/1-1
rsp1_present=0
lsusb -d 1df7:2500 >/dev/null 2>&1 && rsp1_present=1
openwebrx_active=0
systemctl is-active --quiet openwebrx && openwebrx_active=1
gateway_active=0
systemctl is-active --quiet arch-sdr-gateway && gateway_active=1

needs_recovery=0
reason=""

find_sdrplay() {
    timeout 12 SoapySDRUtil --find="driver=sdrplay" 2>&1 | grep -q 'Found device'
}

reset_usb() {
    logger -t sdrplay-watchdog "resetting RSP1 USB port"
    usbreset 1df7:2500 >/dev/null 2>&1 || true
    sleep 2
    if [ -e "${RSP1_PATH}" ]; then
        echo 1-1 > /sys/bus/usb/drivers/usb/unbind 2>/dev/null || true
        sleep 2
        echo 1-1 > /sys/bus/usb/drivers/usb/bind 2>/dev/null || true
        sleep 3
    fi
}

recover_stack() {
    logger -t sdrplay-watchdog "${reason}; recovering SDRplay/OpenWebRX"
    systemctl --no-block stop openwebrx.service 2>/dev/null || true
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        systemctl is-active --quiet openwebrx || break
        sleep 1
    done
    if systemctl is-active --quiet openwebrx; then
        systemctl kill -s SIGKILL openwebrx.service 2>/dev/null || true
        sleep 1
    fi
    systemctl reset-failed openwebrx.service 2>/dev/null || true

    systemctl restart sdrplay.service 2>/dev/null || true
    sleep 3
    if ! find_sdrplay; then
        reset_usb
        systemctl restart sdrplay.service 2>/dev/null || true
        sleep 3
    fi
    systemctl start openwebrx.service 2>/dev/null || true
    sleep 12
    date +%s > "${LAST_RECOVERY_FILE}"
    logger -t sdrplay-watchdog "recovery finished openwebrx=$(systemctl is-active openwebrx) gateway=$(systemctl is-active arch-sdr-gateway)"
}

if [ "${rsp1_present}" -eq 1 ]; then
    stream_errors=$(journalctl -u openwebrx --since "@${last_recovery}" --no-pager -o cat 2>/dev/null | grep -E 'readStream timed out|ServiceNotResponding|no sdrplay device matches' | tail -1 || true)
    if [ -n "${stream_errors}" ]; then
        needs_recovery=1
        reason="detected SDRplay stream/API failure"
    fi

    if [ "${needs_recovery}" -eq 0 ] && [ "${openwebrx_active}" -eq 1 ] && [ "${gateway_active}" -eq 1 ]; then
        health=$(timeout 4 curl -fsS http://127.0.0.1:8073/arch-sdr/api/audio-health 2>/dev/null || true)
        if [ -n "${health}" ]; then
            stale=$(printf '%s' "${health}" | python3 -c 'import json,sys
try:
 d=json.load(sys.stdin)
 age=d.get("lastAudioAge")
 stale=d.get("online") and d.get("connected") and d.get("dspStarted") and d.get("presetId") and (age is None or float(age)>18)
 print("1" if stale else "0")
except Exception:
 print("0")' 2>/dev/null || true)
            if [ "${stale}" = "1" ]; then
                active_us=$(systemctl show openwebrx -p ActiveEnterTimestampMonotonic --value 2>/dev/null || true)
                now_us=$(awk '{printf "%.0f", $1 * 1000000}' /proc/uptime)
                case "${active_us}" in
                    ''|*[!0-9]*) active_us=${now_us} ;;
                esac
                if [ $((now_us - active_us)) -ge 45000000 ]; then
                    needs_recovery=1
                    reason="audio frames stalled"
                fi
            fi
        fi
    fi
fi

if [ "${needs_recovery}" -eq 0 ] && [ "${rsp1_present}" -eq 1 ] && [ "${openwebrx_active}" -eq 1 ]; then
    active_us=$(systemctl show openwebrx -p ActiveEnterTimestampMonotonic --value 2>/dev/null || true)
    now_us=$(awk '{printf "%.0f", $1 * 1000000}' /proc/uptime)
    case "${active_us}" in
        ''|*[!0-9]*) active_us=${now_us} ;;
    esac
    if [ $((now_us - active_us)) -ge 120000000 ]; then
        status_json=$(timeout 8 curl -fsS http://127.0.0.1:8073/status.json 2>/dev/null || true)
        if printf '%s' "${status_json}" | grep -qE '"[[:space:]]*sdrs[[:space:]]*"[[:space:]]*:[[:space:]]*\[[[:space:]]*\]'; then
            needs_recovery=1
            reason="OpenWebRX reports no SDR devices"
        fi
    fi
fi


if [ "${needs_recovery}" -eq 1 ]; then
    recover_stack
    exit 0
fi

if [ "${gateway_active}" -eq 0 ]; then
    logger -t sdrplay-watchdog "ARCH gateway stopped; starting it"
    systemctl --no-block start arch-sdr-gateway.service 2>/dev/null || true
fi
if [ "${rsp1_present}" -eq 1 ] && [ "${openwebrx_active}" -eq 0 ]; then
    logger -t sdrplay-watchdog "OpenWebRX stopped; starting it"
    systemctl --no-block start openwebrx.service 2>/dev/null || true
fi

exit 0


