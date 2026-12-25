#!/bin/bash
# Walks through the app on a simulated iPad, or iPhone, and leaves pictures of its screens in shots. The second word names one part of the walk.
cd "$(dirname "$0")/../.."; mkdir -p shots/books
name="${1:-iPad}"; mkdir -p "shots/$name"
device=$(xcrun simctl list devices available | grep -E "$name (Air|Pro|1|\()" | head -1 | grep -oE "[0-9A-F-]{36}")
cp app/src/test/resources/amintiri.pdf shots/books/Amintiri.pdf
cp apple/ios/UITests/Scan.pdf shots/books/Scan.pdf
python3 - <<'P'
p = "Stau câteodată și-mi aduc aminte ce vremi și ce oameni mai erau în părțile noastre pe când începusem și eu a mă ridica băiețaș la casa părinților mei. "
text = "\n\n".join(f"Capitolul {c}\n\n" + "\n\n".join(f"Paragraful {n}. " + p * 3 for n in range(1, 13)) for c in range(1, 6))
open("shots/books/Povestea casei.txt", "w").write("Povestea casei\n\n" + text)
P
xcrun simctl boot "$device" 2>/dev/null; xcrun simctl bootstatus "$device" -b >/dev/null
xcrun simctl install "$device" out/Build/Products/Debug-iphonesimulator/Voxify.app; xcrun simctl privacy "$device" grant microphone ro.voxify.app
TEST_RUNNER_SHOTS="$PWD/shots/$name" TEST_RUNNER_BOOKS="$PWD/shots/books/Povestea casei.txt|$PWD/shots/books/Amintiri.pdf|$PWD/shots/books/Scan.pdf" \
xcodebuild test-without-building -project apple/ios/Voxify.xcodeproj -scheme Voxify -destination "id=$device" -derivedDataPath out ${2:+-only-testing:UITests/Tour/$2} > shots/test.txt 2>&1
result=$?
grep -E "MISSING|LABELS|error:|Test Case|\*\* TEST" shots/test.txt | cut -c1-3200
find ~/Library/Logs/DiagnosticReports -name 'Voxify*' | head -2 | while read -r f; do echo "CRASH $f"; python3 - "$f" <<'P'
import json,sys
t=open(sys.argv[1]).read().split("\n",1)[1]; d=json.loads(t)
print(json.dumps(d.get("exception")),json.dumps(d.get("asi"))[:3000])
images=d["usedImages"]
for th in d["threads"]:
    if th.get("triggered"):
        for f in th["frames"][:40]: print("  ",images[f["imageIndex"]].get("name"),f.get("symbol",""))
P
done
xcrun simctl spawn "$device" log show --last 15m --style compact --predicate 'process == "Voxify" AND eventMessage CONTAINS "Voxify reads"' 2>/dev/null | grep "reads pictures" | head -3 | sed "s/^/LABELS /" 
for f in "shots/$name"/*.jpg; do sips -Z 1100 -s formatOptions 45 "$f" >/dev/null; done
exit $result
