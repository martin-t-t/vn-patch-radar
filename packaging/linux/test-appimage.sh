#!/usr/bin/env bash
# Starts the AppImage given as argument on a virtual screen, and checks that it opens a window.
set -euo pipefail

export XDG_DATA_HOME
XDG_DATA_HOME=$(mktemp -d)
Xvfb :99 -screen 0 1280x800x24 >/dev/null 2>&1 &
screen=$!
export DISPLAY=:99
sleep 2

"$1" --appimage-extract-and-run >app.log 2>&1 &
app=$!
trap 'kill $app $screen 2>/dev/null || true' EXIT

for _ in $(seq 30); do
    kill -0 $app 2>/dev/null || { echo "The app stopped:"; cat app.log; exit 1; }
    if xwininfo -root -tree | grep -q '"VN Patch Radar"' && [ -s "$XDG_DATA_HOME/vn-patch-radar/data.db" ]; then
        sleep 5
        import -window root screenshot.png
        kill -0 $app
        echo "The window opened and the database was created."
        exit 0
    fi
    sleep 1
done
echo "No window after 30 seconds:"
cat app.log
exit 1
