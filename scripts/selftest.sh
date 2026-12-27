A=ro.voxify.app
adb install -r $(ls app/build/outputs/apk/release/*.apk | head -1) || exit 1
adb logcat -c; see() { adb logcat -d -s SELFTEST AndroidRuntime:E > log.txt; }
adb shell monkey -p $A -c android.intent.category.LAUNCHER 1 > /dev/null
wait_for() { for i in $(seq 1 $2); do see; grep -q "$1" log.txt && return 0; grep -q "BROKEN\|FATAL" log.txt && return 1; sleep 1; done; echo "no $1"; return 1; }
pic() { adb exec-out screencap -p > /tmp/p.png; convert /tmp/p.png -resize 45% -quality 70 /tmp/p.jpg; base64 -w 3000 /tmp/p.jpg | sed "s/^/SCREEN $1.jpg /"; }
tap() { python3 scripts/tap.py "$1"; sleep 3; }
adb shell pm grant $A android.permission.POST_NOTIFICATIONS
wait_for "ASK sheet" 200 || { cat log.txt; exit 1; }; pic e0; tap "Carte de prob"; pic e1; tap "Ascult"; pic e2; tap "Vocea: "; pic e3; adb shell input keyevent BACK; sleep 2; adb shell setprop debug.sheet 1
wait_for "ASK liana" 600; tap "Vocea: "; pic e4; tap "Liana"; adb shell setprop debug.liana 1
wait_for "ASK phone" 260; pic e5; tap "Vocea telefonului"; adb shell setprop debug.phone 1; sleep 3; pic e6
wait_for "ASK back" 100; tap "Liana"; adb shell setprop debug.back 1
wait_for "ROUND ONE DONE" 200; tap "Toate set"; pic e7
see; cat log.txt
