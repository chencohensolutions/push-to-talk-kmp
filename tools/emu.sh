#!/usr/bin/env bash
# Drive the emulator (or a phone) as text, no screenshots (docs/emulator-driving.md).
#   tools/emu.sh ui                 compact list of what is on screen: id | text | desc | centre | flags
#   tools/emu.sh tap <id>           tap the control with that tag / id (or a text with  text:Hello)
#   tools/emu.sh hold <id> [ms]     press and hold (Push), default 1500 ms
#   tools/emu.sh slide <id> <dx> <dy> [ms]   press, move by dx,dy pixels, release (hands-free lock)
#   tools/emu.sh type <id> <text>   tap the field, then type
#   tools/emu.sh wait <id> [secs]   wait until it is on screen (default 10)
#   tools/emu.sh state              the app's TalkState line now (debug build)
#   tools/emu.sh expect <key=value> [secs]   wait until the TalkState line has it, e.g. pill=joined
#   tools/emu.sh open <hen|testbot...>        Chats tab, then that chat's row; refuses real people
#   tools/emu.sh go <hen|testbot...>          straight into that chat (no taps: the notification's open-chat intent)
#   tools/emu.sh lab                          the UI lab
#   tools/emu.sh anim [0|1|status]            the three animation scales (tools/anim.sh; no value: toggle)
#   tools/emu.sh shot <file.png>              a screenshot to a file, only to judge looks
#   tools/emu.sh rec <secs> <file.mp4>        a screen recording, only to judge motion
# Flags: C clickable, F focused, S selected, x disabled.
# Test traffic goes only to hen and the testbots, never to a real person.
# ADB_SERIAL=emulator-5554 picks the device when several are connected.
set -euo pipefail
PKG=com.chencohen.ptt
ADB=(adb ${ADB_SERIAL:+-s "$ADB_SERIAL"})

dump() {  # prints tab-separated nodes: id text desc cx cy flags
  local xml i
  for i in 1 2 3; do
    # --windows: without it only the active window is dumped, so the floating bar (an overlay) is never seen.
    xml=$("${ADB[@]}" exec-out uiautomator dump --windows /dev/tty 2>/dev/null | sed 's/UI hierchary dumped.*//;s/UI hierarchy dumped.*//') && [[ "$xml" == *"<hierarchy"* ]] && break
    sleep 1   # the dump fails while an animation never idles
  done
  python3 -I - "$xml" <<'PY'
import sys, re, xml.etree.ElementTree as ET
raw = sys.argv[1]
raw = raw[raw.index("<?xml"):] if "<?xml" in raw else raw
root = ET.fromstring(raw)
for n in root.iter("node"):
    pkg = n.get("package", "")
    if pkg == "com.android.systemui" or "inputmethod" in pkg:   # status bar, keyboard: noise
        continue
    rid = n.get("resource-id", "").replace("com.chencohen.ptt:id/", "")
    text, desc = n.get("text", ""), n.get("content-desc", "")
    if not (rid or text or desc):
        continue
    if rid.startswith("android:id/") and not text and not desc:
        continue
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
    if not m:
        continue
    l, t, r, b = map(int, m.groups())
    flags = "".join(c for c, k in (("C", "clickable"), ("F", "focused"), ("S", "selected")) if n.get(k) == "true")
    if n.get("enabled") == "false":
        flags += "x"
    print("\t".join([rid, text, desc, f"{(l+r)//2},{(t+b)//2}", flags]))
PY
}

find_xy() {  # id -> "x y"
  local key="$1" col=1 want="$1"
  if [[ "$key" == text:* ]]; then col=2; want="${key#text:}"; fi
  dump | awk -F'\t' -v col="$col" -v want="$want" '($col==want){split($4,a,","); print a[1], a[2]; exit}'
}

need_xy() { local xy; xy=$(find_xy "$1"); [[ -n "$xy" ]] || { echo "not on screen: $1" >&2; exit 1; }; echo "$xy"; }

state() { "${ADB[@]}" shell am broadcast -n $PKG/.DebugTriggers -a state --es chat x >/dev/null 2>&1 || true; sleep 0.3; "${ADB[@]}" logcat -d -s TalkState:I | tail -1 | sed 's/^.*TalkState: //'; }

cmd="${1:-ui}"; shift || true
case "$cmd" in
  ui)    dump | sed $'s/\t/ | /g' ;;
  tap)   read -r x y <<<"$(need_xy "$1")"; "${ADB[@]}" shell input tap "$x" "$y" ;;
  hold)  read -r x y <<<"$(need_xy "$1")"; "${ADB[@]}" shell input swipe "$x" "$y" "$x" "$y" "${2:-1500}" ;;
  slide) read -r x y <<<"$(need_xy "$1")"; "${ADB[@]}" shell input swipe "$x" "$y" "$((x+$2))" "$((y+$3))" "${4:-600}" ;;
  type)  read -r x y <<<"$(need_xy "$1")"; "${ADB[@]}" shell input tap "$x" "$y"; sleep 0.4; "${ADB[@]}" shell input text "${2// /%s}" ;;
  wait)  end=$((SECONDS+${2:-10})); until [[ -n "$(find_xy "$1")" ]]; do (( SECONDS < end )) || { echo "timeout waiting for $1" >&2; exit 1; }; sleep 0.5; done ;;
  state) state ;;
  expect) end=$((SECONDS+${2:-10})); until [[ "$(state)" == *"$1"* ]]; do (( SECONDS < end )) || { echo "timeout: wanted $1, have: $(state)" >&2; exit 1; }; sleep 0.5; done ;;
  open)  case "$1" in hen|testbot|testbot2|testbot3) ;; *) echo "refusing: only hen and the testbots (never real people)" >&2; exit 2 ;; esac
         "$0" tap home-tab-chats; sleep 0.5; "$0" tap "text:$1" ;;
  go)    case "$1" in hen|testbot|testbot2|testbot3) ;; *) echo "refusing: only hen and the testbots (never real people)" >&2; exit 2 ;; esac
         "${ADB[@]}" shell am start -W -n $PKG/.MainActivity -a $PKG.OPEN_CHAT --es user "$1" >/dev/null ;;
  lab)   "${ADB[@]}" shell am start -W -n $PKG/.uilab.UiLabActivity >/dev/null ;;
  anim)  ADB_SERIAL="${ADB_SERIAL:-}" "$(dirname "$0")/anim.sh" "${1:-toggle}" ;;
  shot)  "${ADB[@]}" exec-out screencap -p > "${1:?file.png}"; echo "$1" ;;
  rec)   "${ADB[@]}" shell screenrecord --time-limit "${1:?secs}" /sdcard/emu-rec.mp4; "${ADB[@]}" pull -q /sdcard/emu-rec.mp4 "${2:?file.mp4}"; "${ADB[@]}" shell rm /sdcard/emu-rec.mp4; echo "$2" ;;
  *) sed -n 2,21p "$0"; exit 1 ;;
esac
