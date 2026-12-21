#!/usr/bin/env bash
# Flip Android's three animation scales on every running emulator (ADB_SERIAL=<serial> for one device, a phone too).
#   tools/anim.sh 0        animations off: taps settle at once, `uiautomator dump` never waits on a move
#   tools/anim.sh 1        animations back to normal, to judge how a move looks or feels
#   tools/anim.sh          toggle each device (0 -> 1, anything else -> 0)
#   tools/anim.sh status   the three scales per device
#   tools/anim.sh 0.5      any other scale (5 or 10 for slow motion)
# Off is for driving and checking state; turn it back on before looking at an animation (docs/emulator-driving.md).
set -euo pipefail
KEYS=(window_animation_scale transition_animation_scale animator_duration_scale)

if [[ -n "${ADB_SERIAL:-}" ]]; then
  serials=("$ADB_SERIAL")
else
  serials=()
  while read -r s state _; do [[ "$state" == device && "$s" == emulator-* ]] && serials+=("$s"); done < <(adb devices | tail -n +2)
fi
(( ${#serials[@]} )) || { echo "no emulator running (ADB_SERIAL=<serial> for a phone)" >&2; exit 1; }

want="${1:-toggle}"
for s in "${serials[@]}"; do
  now=$(adb -s "$s" shell settings get global animator_duration_scale | tr -d '\r')
  case "$want" in
    status) echo "$s: $(for k in "${KEYS[@]}"; do printf '%s=%s ' "${k%%_*}" "$(adb -s "$s" shell settings get global "$k" | tr -d '\r')"; done)"; continue ;;
    toggle) [[ "$now" == 0 || "$now" == 0.0 ]] && v=1 || v=0 ;;
    *)      [[ "$want" =~ ^[0-9]+(\.[0-9]+)?$ ]] || { sed -n 2,8p "$0"; exit 1; }; v="$want" ;;
  esac
  adb -s "$s" shell "settings put global window_animation_scale $v; settings put global transition_animation_scale $v; settings put global animator_duration_scale $v"
  echo "$s: animations $v (was $now)"
done
