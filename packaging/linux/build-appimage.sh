#!/usr/bin/env bash
# Builds the app and wraps it as an AppImage in build/packages. Runs on Linux x86-64 only, and needs a screen, which can
# be a virtual one, as the app is opened once.
set -euo pipefail
cd "$(dirname "$0")/../.."

tool_url=https://github.com/AppImage/appimagetool/releases/download/1.9.1/appimagetool-x86_64.AppImage
tool_sha=ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0
# Has FUSE built in, so that nothing needs to be installed on the Steam Deck.
runtime_url=https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-x86_64
runtime_sha=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d

fetch() { # url sha256 file
    curl --fail --silent --show-error --location --retry 3 --output "$3" "$1"
    echo "$2  $3" | sha256sum --check --quiet
}

version=$(sed -n 's/^app\.version=//p' gradle.properties)
work=build/appimage
app=$work/AppDir
rm -rf "$work"
mkdir -p "$app/usr" build/packages

./gradlew :desktopApp:rehearseStart
# With the times of the files, as Java checks them.
cp -a desktopApp/build/compose/binaries/main/app/vnpatcher/. "$app/usr/"
cp packaging/linux/vnpatcher.desktop "$app/"
cp desktopApp/src/main/resources/icon.png "$app/vnpatcher.png"
ln -s usr/bin/vnpatcher "$app/AppRun"

fetch "$tool_url" "$tool_sha" "$work/appimagetool"
fetch "$runtime_url" "$runtime_sha" "$work/runtime"
chmod +x "$work/appimagetool"
ARCH=x86_64 "$work/appimagetool" --appimage-extract-and-run --no-appstream --runtime-file "$work/runtime" \
    "$app" "build/packages/VNPatcher-$version-x86_64.AppImage"
