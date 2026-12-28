#!/usr/bin/env bash
# Starts the AppImage given as argument on a virtual screen, and checks that it opens a window. Then updates a copy of it.
set -euo pipefail

export XDG_DATA_HOME
XDG_DATA_HOME=$(mktemp -d)
Xvfb :99 -screen 0 1280x800x24 >/dev/null 2>&1 &
screen=$!
export DISPLAY=:99
sleep 2

# There is no FUSE here. The app that starts after the update has to know that too.
export APPIMAGE_EXTRACT_AND_RUN=1

# By its program, as its command line can have any name.
stop_app() {
    for process in /proc/[0-9]*; do
        case $(readlink "$process/exe" || true) in
            */usr/bin/vnpatcher) kill "${process#/proc/}" 2>/dev/null || true ;;
        esac
    done
}
trap 'stop_app; kill $screen 2>/dev/null || true' EXIT

wait_for_window() {
    for _ in $(seq 40); do
        if xwininfo -root -tree | grep -q '"VNPatcher"' && [ -s "$XDG_DATA_HOME/vn-patch-radar/data.db" ]; then
            sleep 5
            xwininfo -root -tree | grep -q '"VNPatcher"'
            return
        fi
        sleep 1
    done
    echo "No window after 40 seconds:"
    cat app.log
    ps -ef || true
    return 1
}

"$1" >app.log 2>&1 &
wait_for_window
import -window root screenshot.png
echo "The window opened and the database was created."
stop_app
while xwininfo -root -tree | grep -q '"VNPatcher"'; do sleep 1; done
sleep 2

# Java starts without the archive when it does not fit, and then the app opens slowly.
JAVA_TOOL_OPTIONS="-Xshare:auto -Xlog:cds -Xlog:class+path=info -Xlog:class+load:file=classes.log" "$1" >cds.log 2>&1 &
wait_for_window
stop_app
while xwininfo -root -tree | grep -q '"VNPatcher"'; do sleep 1; done
sleep 2
if ! grep -q 'vnpatchradar.*shared objects file (top)' classes.log; then
    grep -iE 'cds|mismatch|changed' cds.log | head -20
    echo "The archive for a fast start is not used."
    exit 1
fi
echo "The archive for a fast start is used."

# One more byte makes it another file that still works.
folder=$(mktemp -d)
cp "$1" "$folder/My radar.AppImage"
cp "$1" "$folder/new"
printf x >>"$folder/new"
"$folder/My radar.AppImage" --install-update "$folder/new" >app.log 2>&1
cmp "$folder/new" "$folder/My radar.AppImage"
wait_for_window
echo "The update replaced the file and started the new version."
