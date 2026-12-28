#!/usr/bin/env bash
# Builds the signed APK on this computer and publishes it, for when GitHub cannot build. Works in Git Bash on Windows.
# Needs the folder voxify-signing, the Android SDK (it comes with Android Studio), a JDK 21 or newer and the GitHub CLI.
set -euo pipefail

stop() { echo; echo "OPRIT: $1"; exit 1; }
major() { "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1; }
# Gradle on Windows wants C:/..., not /c/...
native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }
unixy() { if command -v cygpath >/dev/null; then cygpath -u "$1"; else printf '%s' "$1"; fi; }

find_java() {
    local home version
    for home in "${JAVA_HOME:+$(unixy "$JAVA_HOME")}" "/c/Program Files/Android/Android Studio/jbr" "$HOME"/.jdks/* \
        "/c/Program Files/Java"/* "/c/Program Files/Eclipse Adoptium"/* "/c/Program Files/Microsoft"/jdk*; do
        if [ -z "$home" ] || ! [ -e "$home/bin/javac" -o -e "$home/bin/javac.exe" ]; then continue; fi
        version="$(major "$home" || true)"
        if [ "${version:-0}" -ge 21 ] && [ "$version" -le 25 ]; then printf '%s' "$home"; return; fi
    done
}

find_sdk() {
    local home
    for home in "${ANDROID_HOME:+$(unixy "$ANDROID_HOME")}" "${LOCALAPPDATA:+$(unixy "$LOCALAPPDATA")/Android/Sdk}" "$HOME/Android/Sdk"; do
        if [ -n "$home" ] && [ -s "$home/licenses/android-sdk-license" ]; then printf '%s' "$home"; return; fi
    done
}

# Only Google's small command line tools; the build then fetches the parts it needs. The licences are for a person to read and accept.
install_sdk() {
    local sdk="$1" tools="$1/cmdline-tools/latest" answer temp
    [ -n "${LOCALAPPDATA:-}" ] || stop "lipsește Android SDK: https://developer.android.com/studio"
    if ! [ -f "$tools/bin/sdkmanager.bat" ]; then
        echo "Lipsește Android SDK. Îl pot instala din site-ul Google, fără Android Studio, în $(native "$sdk") (cam 1 GB cu tot cu piesele pentru build)."
        read -r -p "Îl instalez? [d/n] " answer
        [[ "$answer" == [dDyY]* ]] || stop "fără Android SDK nu pot face APK-ul"
        temp="$(mktemp -d)"
        curl -fL --progress-bar -o "$temp/tools.zip" "https://dl.google.com/android/repository/commandlinetools-win-14742923_latest.zip" || stop "nu am putut descărca Android SDK"
        unzip -q "$temp/tools.zip" -d "$temp" || stop "arhiva Android SDK e stricată. Încearcă din nou"
        mkdir -p "$sdk/cmdline-tools"
        mv "$temp/cmdline-tools" "$tools"
        rm -rf "$temp"
    fi
    echo
    echo "Urmează licențele Google. Citește-le și răspunde cu y la fiecare, dacă ești de acord."
    "$tools/bin/sdkmanager.bat" --licenses || true
    [ -s "$sdk/licenses/android-sdk-license" ] || stop "licențele Android SDK nu au fost acceptate"
}

# In a function, so that updating this very file while it runs does no harm.
main() {
    local repo="${VOXIFY_REPO:-iosifmoldovan/voxify}" keys="${VOXIFY_KEY_FOLDER:-$HOME/voxify-signing}/signing.properties"
    local java sdk number apk
    cd "$(dirname "$0")/.."
    [ -f "$keys" ] || stop "nu găsesc cheia de semnare în $keys"
    command -v gh >/dev/null || stop "lipsește GitHub CLI: https://cli.github.com"
    gh api "repos/$repo" --jq .full_name >/dev/null || stop "GitHub CLI nu are acces la $repo. Rulează: gh auth login (cu contul iosifmoldovan)"
    java="$(find_java)"; [ -n "$java" ] || stop "lipsește un JDK 21. Rulează: winget install EclipseAdoptium.Temurin.21.JDK, apoi încearcă din nou"
    export JAVA_HOME="$(native "$java")"
    sdk="$(find_sdk)"
    if [ -z "$sdk" ]; then sdk="$(unixy "${LOCALAPPDATA:-}")/Android/Sdk"; install_sdk "$sdk"; fi

    git fetch -q origin main
    [ -z "$(git status --porcelain --untracked-files=no)" ] || stop "sunt modificări nesalvate în $(pwd)"
    git checkout -q --detach origin/main
    # Every push has its own number on GitHub, built there or not, so versions made here and there stay in order.
    number="$(gh api "repos/$repo/actions/workflows/build.yml/runs?branch=main&per_page=1" --jq '.workflow_runs[0].run_number')"
    [[ "$number" =~ ^[0-9]+$ ]] || stop "nu am putut afla numărul versiunii"
    if gh api "repos/$repo/releases/tags/v1.0.$number" >/dev/null 2>&1; then stop "versiunea 1.0.$number este deja publicată"; fi

    echo "Fac versiunea 1.0.$number. Prima dată poate dura 10-20 de minute."
    export ANDROID_HOME="$(native "$sdk")" VOXIFY_SIGNING="$(native "$keys")" VOXIFY_BUILD="$number"
    bash ./gradlew :app:assembleRelease --console=plain || stop "build-ul nu a reușit. Trimite-i lui Claude ultimele 30 de rânduri de mai sus"
    apk="app/build/outputs/apk/release/app-release.apk"
    [ -f "$apk" ] || stop "APK-ul nu a ieșit semnat"
    cp "$apk" voxify.apk
    gh release create "v1.0.$number" voxify.apk --repo "$repo" --target "$(git rev-parse HEAD)" --latest \
        --title "Voxify 1.0.$number" --notes "$(git log -1 --format=%B)"
    echo
    echo "GATA: Voxify 1.0.$number. De pe telefon: https://github.com/$repo/releases/latest/download/voxify.apk"
}

main "$@"; exit
