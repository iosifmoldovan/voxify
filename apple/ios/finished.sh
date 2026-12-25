#!/bin/bash
# Makes the finished app. With a team and a key of App Store Connect it is signed and sent to TestFlight.
set -eo pipefail
cd "$(dirname "$0")/../.."
make=(xcodebuild archive -project apple/ios/Voxify.xcodeproj -scheme Voxify -configuration Release -destination 'generic/platform=iOS' -archivePath out/Voxify.xcarchive "CURRENT_PROJECT_VERSION=${BUILD:-1}")
if [ -z "$TEAM" ]; then
  "${make[@]}" CODE_SIGNING_ALLOWED=NO > build.txt 2>&1 || { grep -E "error|FAILED" build.txt | head -40; exit 1; }
  mkdir -p out/Payload && cp -R out/Voxify.xcarchive/Products/Applications/Voxify.app out/Payload/
  (cd out && zip -qr ../Voxify-nesemnat.ipa Payload)
  du -sh out/Payload/Voxify.app Voxify-nesemnat.ipa
else
  key="$RUNNER_TEMP/key.p8"; printf '%s' "$KEY" > "$key"; trap 'rm -f "$key"' EXIT
  sign=(-allowProvisioningUpdates -authenticationKeyPath "$key" -authenticationKeyID "$KEY_ID" -authenticationKeyIssuerID "$ISSUER")
  "${make[@]}" "DEVELOPMENT_TEAM=$TEAM" CODE_SIGN_STYLE=Automatic "${sign[@]}" > build.txt 2>&1 || { grep -E "error|FAILED" build.txt | head -40; exit 1; }
  cat > out/export.plist <<P
<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>method</key><string>app-store-connect</string><key>destination</key><string>upload</string><key>teamID</key><string>$TEAM</string></dict></plist>
P
  xcodebuild -exportArchive -archivePath out/Voxify.xcarchive -exportOptionsPlist out/export.plist -exportPath out/sent "${sign[@]}"
fi
