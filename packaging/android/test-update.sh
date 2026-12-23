#!/usr/bin/env bash
# Updates the app on an emulator like it does itself: first without any question of Android, then with them.
# Usage: test-update.sh <old.apk> <new.apk> <newest.apk>, all signed with the same key.
set -euo pipefail

app=io.github.martintt.vnpatchradar

version() { adb shell dumpsys package "$app" | sed -n 's/^ *versionName=//p' | head -1 | tr -d '\r'; }

screen() {
  adb shell uiautomator dump /data/local/tmp/screen.xml > /dev/null 2>&1 || return 0
  adb shell cat /data/local/tmp/screen.xml
}

# Taps what has one of the texts, and returns 1 when nothing has. The pattern ignores case.
tap() {
  local bounds
  bounds=$(screen | tr '>' '\n' | grep -iE "text=\"($1)\"" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | head -1) || return 1
  # shellcheck disable=SC2046
  set -- $(grep -oE '[0-9]+' <<< "$bounds")
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}

wait_for_version() {
  for _ in $(seq 30); do
    [ "$(version)" = "$1" ] && return 0
    ${2:-true} || true
    sleep 1
  done
  echo "Still version $(version) instead of $1"
  adb exec-out screencap -p > update-failure.png || true
  screen
  adb logcat -d > update-failure.txt || true
  grep -E 'TestUpdate|START u0' update-failure.txt | tail -30 || true
  exit 1
}

update_to() {
  adb push "$1" /data/local/tmp/update.apk > /dev/null
  adb shell am start -W -n "$app/.android.MainActivity" > /dev/null
  adb shell "run-as $app mkdir -p cache/updates"
  adb shell "cat /data/local/tmp/update.apk | run-as $app sh -c 'cat > cache/updates/update.apk'"
  adb shell am broadcast -n "$app/.android.TestUpdateReceiver" > /dev/null
}

allowed=
answer() {
  if [ -z "$allowed" ]; then
    if tap 'Settings'; then
      sleep 2
      tap 'Allow from this source'
      sleep 1
      adb shell input keyevent BACK
      allowed=1
      echo "Allowed the app to install updates"
    fi
  elif tap 'Update|Install'; then
    echo "Confirmed the update"
  fi
}

adb uninstall "$app" > /dev/null 2>&1 || true
adb install "$1" > /dev/null
old=$(version)
adb shell "run-as $app sh -c 'mkdir -p files && echo kept > files/test.txt'"

# Android asks when it started, or updated the app like this, less than 30 seconds ago.
while [ "$(adb shell cat /proc/uptime | cut -d. -f1)" -lt 45 ]; do sleep 2; done

new=$(basename "$2" .apk)
update_to "$2"
wait_for_version "$new"
echo "Updated from $old to $new without a question"

newest=$(basename "$3" .apk)
update_to "$3"
wait_for_version "$newest" answer
[ -n "$allowed" ]
echo "Updated to $newest after a question"

[ "$(adb shell "run-as $app cat files/test.txt" | tr -d '\r')" = kept ]
adb shell am start -W -n "$app/.android.MainActivity" | grep -q 'Status: ok'
sleep 3
adb shell pidof "$app" > /dev/null
echo "The data is still there, and the new version runs"
