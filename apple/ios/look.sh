#!/bin/bash
# Opens the app on a simulated iPad and takes pictures of it.
set -e
app="$1"; mkdir -p shots
pad=$(xcrun simctl list devices available | grep -E "iPad (Air|Pro|\()" | head -1 | grep -oE "[0-9A-F-]{36}")
xcrun simctl boot "$pad"; xcrun simctl bootstatus "$pad" -b >/dev/null
xcrun simctl install "$pad" "$app"
take() { xcrun simctl io "$pad" screenshot --type=jpeg "shots/$1.jpg" >/dev/null 2>&1; sips -Z 1000 -s formatOptions 45 "shots/$1.jpg" >/dev/null; }
xcrun simctl launch --stdout="$PWD/shots/out.txt" --stderr="$PWD/shots/err.txt" "$pad" ro.voxify.app
sleep 12; take start
cat shots/out.txt shots/err.txt | head -60
xcrun simctl spawn "$pad" launchctl list | grep ro.voxify.app || { echo "The app is not running any more"; find ~/Library/Logs/DiagnosticReports -name 'Voxify*' -exec head -c 6000 {} \; ; exit 1; }
