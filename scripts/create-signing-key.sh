#!/usr/bin/env bash
# Makes the key that signs Voxify and hands it to GitHub, which then publishes an installable APK after every push.
# Run once. Needs a JDK (keytool) and the GitHub CLI (https://cli.github.com), signed in with: gh auth login
set -euo pipefail

repo="${VOXIFY_REPO:-iosifmoldovan/voxify}"
folder="${VOXIFY_KEY_FOLDER:-$HOME/voxify-signing}"
key="$folder/voxify.jks"
properties="$folder/signing.properties"

command -v keytool >/dev/null || { echo "Lipsește keytool. Instalează un JDK."; exit 1; }
command -v gh >/dev/null || { echo "Lipsește GitHub CLI: https://cli.github.com"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "Rulează întâi: gh auth login"; exit 1; }

if [ -e "$key" ]; then
    # A new key would lock every installed copy out of updates.
    echo "Cheia există deja în $folder și o folosesc pe aceea."
    password="$(sed -n 's/^storePassword=//p' "$properties")"
else
    mkdir -p "$folder"
    chmod 700 "$folder"
    password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
    VOXIFY_PASSWORD="$password" keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias voxify -keyalg RSA -keysize 4096 \
        -validity 18250 -dname "CN=Voxify" -storepass:env VOXIFY_PASSWORD -keypass:env VOXIFY_PASSWORD
    path="$key"
    if command -v cygpath >/dev/null; then path="$(cygpath -m "$key")"; fi
    printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=voxify\nkeyPassword=%s\n' "$path" "$password" "$password" > "$properties"
    chmod 600 "$key" "$properties"
fi

base64 < "$key" | tr -d '\r\n' | gh secret set SIGNING_KEY --repo "$repo"
printf '%s' "$password" | gh secret set SIGNING_PASSWORD --repo "$repo"
gh workflow run build.yml --repo "$repo" --ref main

echo
echo "Gata. În câteva minute versiunea semnată apare la:"
echo "https://github.com/$repo/releases/latest"
echo
echo "IMPORTANT: păstrează o copie a folderului $folder într-un loc sigur."
echo "Fără el nu mai poți actualiza aplicația peste cea instalată."
