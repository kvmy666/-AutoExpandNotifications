#!/usr/bin/env bash
#
# run.sh — fire one AutoExpand device scenario and check the capture.
#
#   ./tools/notif-scenarios/run.sh --list
#   ./tools/notif-scenarios/run.sh DEV-H1
#
# This lane NEVER installs the APK and NEVER restarts SystemUI. The PM installs
# the debug build and unlocks the phone first. The script refuses to post while
# the phone is asleep or locked, and it uses only the configured test device.
#
set -euo pipefail

SERIAL="192.168.100.245:6666"
ADB=(adb -s "$SERIAL")
REPO="/home/abdulkarim/AutoExpandNotifications"
OUTROOT="$REPO/.pm/device/R2"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CHECK=(python3 -I "$HERE/check.py")

PKG="io.github.kvmy666.autoexpand"
ACTION_TEST="$PKG.TEST"
ACTION_CANCEL="$PKG.CANCEL_TEST"
ACTION_SET_PREF="$PKG.SET_PREF"
RECEIVER_TEST="$PKG/.debug.TestTriggerReceiver"
RECEIVER_PREF="$PKG/.DebugPrefReceiver"
REC_DEVICE="/sdcard/ae_r2_screenrecord.mp4"

die() {
    echo "STOP: $*" >&2
    exit 1
}

if [[ $# -eq 1 && "$1" == "--list" ]]; then
    exec "${CHECK[@]}" --list
fi

if [[ $# -ne 1 ]]; then
    cat >&2 <<'EOF'
usage: run.sh <scenario-id>
       run.sh --list
EOF
    exit 1
fi

ID="$1"
if ! PLAN="$("${CHECK[@]}" --print-plan "$ID" 2>/dev/null)"; then
    die "unknown scenario '$ID' (run --list)"
fi

MODE="$(awk '$1 == "MODE" {print $2; exit}' <<<"$PLAN")"
COVERS="$(sed -n 's/^COVERS //p' <<<"$PLAN" | head -1)"
NOTE="$(sed -n 's/^NOTE //p' <<<"$PLAN" | head -1)"

if [[ "$MODE" == "manual" ]]; then
    echo "$ID is MANUAL — $COVERS"
    [[ -n "$NOTE" ]] && echo "note: $NOTE"
    sed -n 's/^MANUAL //p' <<<"$PLAN" | sed 's/^/  /'
    exit 2
fi

# ---- device presence ------------------------------------------------------ #

if ! adb devices | awk -v s="$SERIAL" '$1 == s && $2 == "device" {found = 1} END {exit !found}'; then
    die "device $SERIAL is not present (adb devices). Never fall back to another device."
fi

# ---- screen state --------------------------------------------------------- #

POWER="$("${ADB[@]}" shell dumpsys power 2>/dev/null || true)"
AWAKE=0
grep -q 'mWakefulness=Awake' <<<"$POWER" && AWAKE=1
grep -q 'Display Power: state=ON' <<<"$POWER" && AWAKE=1
if [[ "$AWAKE" -ne 1 ]]; then
    die "phone is asleep. UNLOCK/WAKE THE PHONE AND RERUN — no notification was posted."
fi

WINDOW="$("${ADB[@]}" shell dumpsys window 2>/dev/null || true)"
if grep -Eq 'mDreamingLockscreen=true|mShowingLockscreen=true|isStatusBarKeyguard=true' <<<"$WINDOW"; then
    die "phone is keyguard-locked. UNLOCK/WAKE THE PHONE AND RERUN — no notification was posted."
fi

# ---- output directory ----------------------------------------------------- #

STAMP="$(date +%Y%m%d-%H%M%S)"
DIR="$OUTROOT/$ID/$STAMP"
mkdir -p "$DIR"

CAPTURE_AFTER="$(awk '$1 == "CAPTURE_AFTER" {print $2; exit}' <<<"$PLAN")"
[[ -n "$CAPTURE_AFTER" ]] || CAPTURE_AFTER=0

log_step() {
    printf '%s\n' "$*" >>"$DIR/meta.txt"
}

{
    echo "scenario=$ID"
    echo "covers=$COVERS"
    [[ -n "$NOTE" ]] && echo "note=$NOTE"
    echo "device=$SERIAL"
    echo "time_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "time_local=$(date +%Y-%m-%dT%H:%M:%S%z)"
    echo "wake=Awake"
    echo "keyguard=off"
    echo "capture_after_step=$CAPTURE_AFTER"
    echo "capture_offsets_requested_ms=0,300,1000"
    echo "probe_required_for_hud=1"
    echo "note=debug build must already be installed; this script does not install or restart SystemUI"
    echo "prefs_relevant:"
    if ! "${ADB[@]}" shell content query --uri "content://$PKG.prefs" 2>/dev/null \
        | grep -E 'key=(notif_engine_mode|notif_engine_v2|expand_headsup_enabled|disable_headsup_hooks_enabled|disable_headsup_popup_enabled|expand_group_parents_enabled|expand_group_children_enabled|expand_lockscreen_enabled|notif_debug_logging|notif_probe_enabled)' \
        | sed 's/^/  /'; then
        echo "  prefs_unavailable"
    fi
} >"$DIR/meta.txt"

# ---- clear old test rows, start logcat ------------------------------------ #

"${ADB[@]}" shell am broadcast -a "$ACTION_CANCEL" -n "$RECEIVER_PREF" >/dev/null 2>&1 || true
sleep 0.3

"${ADB[@]}" shell logcat -G 16M >/dev/null 2>&1 || true
"${ADB[@]}" logcat -c >/dev/null 2>&1 || true
"${ADB[@]}" logcat -v threadtime >"$DIR/log.txt" 2>&1 &
LOG_PID=$!

REC_PID=""
cleanup() {
    if [[ -n "${LOG_PID:-}" ]]; then
        kill "$LOG_PID" 2>/dev/null || true
        wait "$LOG_PID" 2>/dev/null || true
    fi
    if [[ -n "${REC_PID:-}" ]]; then
        kill "$REC_PID" 2>/dev/null || true
        wait "$REC_PID" 2>/dev/null || true
    fi
}
trap cleanup EXIT

sleep 0.4

"${ADB[@]}" shell screenrecord --time-limit 5 "$REC_DEVICE" >/dev/null 2>&1 &
REC_PID=$!

# ---- step execution ------------------------------------------------------- #

fire_kind() {
    local kind="$1" delay="$2"
    echo "fire kind=$kind delay_ms=$delay"
    "${ADB[@]}" shell am broadcast \
        -a "$ACTION_TEST" \
        -n "$RECEIVER_TEST" \
        --es kind "$kind" \
        --el delay_ms "$delay" >/dev/null
}

fire_shell_post() {
    local tag="$1" title="$2"
    echo "fire shell_post tag=$tag"
    "${ADB[@]}" shell cmd notification post -t "$title" "$tag" "AutoExpand R2 scenario $tag" >/dev/null 2>&1 || true
}

fire_cancel() {
    echo "fire cancel"
    "${ADB[@]}" shell am broadcast -a "$ACTION_CANCEL" -n "$RECEIVER_PREF" >/dev/null 2>&1 || true
}

run_shell_cmd() {
    local cmd="$1"
    echo "fire shell_cmd=$cmd"
    # shellcheck disable=SC2206
    local parts=($cmd)
    "${ADB[@]}" shell "${parts[@]}" >/dev/null 2>&1 || true
}

capture_frames() {
    local t0 t shot
    t0="$(date +%s%3N)"
    "${ADB[@]}" exec-out screencap -p >"$DIR/frame_0000.png" 2>/dev/null || true
    t="$(date +%s%3N)"; log_step "frame_0000_actual_ms=$((t - t0))"
    sleep 0.3
    "${ADB[@]}" exec-out screencap -p >"$DIR/frame_0300.png" 2>/dev/null || true
    t="$(date +%s%3N)"; log_step "frame_0300_actual_ms=$((t - t0))"
    sleep 0.7
    "${ADB[@]}" exec-out screencap -p >"$DIR/frame_1000.png" 2>/dev/null || true
    t="$(date +%s%3N)"; log_step "frame_1000_actual_ms=$((t - t0))"
}

STEP_INDEX=0
while IFS= read -r line; do
    [[ "$line" == STEP\ * ]] || continue
    read -r _ action arg1 arg2 <<<"$line"
    case "$action" in
        kind)        fire_kind "$arg1" "${arg2:-0}" ;;
        sleep)       sleep "$arg1" ;;
        shell_post)  fire_shell_post "$arg1" "${arg2:-AutoExpand_R2}" ;;
        shell_cmd)   run_shell_cmd "${line#STEP shell_cmd }" ;;
        cancel)      fire_cancel ;;
        none)        ;;
        *)           die "unknown plan step '$action'" ;;
    esac

    if [[ "$STEP_INDEX" -eq "$CAPTURE_AFTER" ]]; then
        echo "capture after step $STEP_INDEX"
        capture_frames
    fi
    STEP_INDEX=$((STEP_INDEX + 1))
done <<<"$PLAN"

# ---- stop capture, save artefacts ----------------------------------------- #

sleep 1
if [[ -n "${LOG_PID:-}" ]]; then
    kill "$LOG_PID" 2>/dev/null || true
    wait "$LOG_PID" 2>/dev/null || true
    LOG_PID=""
fi
if [[ -n "${REC_PID:-}" ]]; then
    wait "$REC_PID" 2>/dev/null || true
    REC_PID=""
fi
if "${ADB[@]}" pull "$REC_DEVICE" "$DIR/screenrecord.mp4" >/dev/null 2>&1; then
    "${ADB[@]}" shell rm -f "$REC_DEVICE" >/dev/null 2>&1 || true
else
    rm -f "$DIR/screenrecord.mp4"
    log_step "screenrecord=unavailable"
fi

# ---- check ---------------------------------------------------------------- #

set +e
"${CHECK[@]}" "$ID" "$DIR" | tee "$DIR/check.txt"
RC=${PIPESTATUS[0]}
set -e

echo
echo "capture: $DIR"
echo "result : $DIR/check.txt"
exit "$RC"
