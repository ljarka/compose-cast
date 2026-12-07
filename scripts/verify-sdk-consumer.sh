#!/usr/bin/env bash
# T-061: proves that an external Android app builds against the published SDK alone —
# distribution/android-sdk-sample/ uses no io.composecast.app plugin and no app-shell. Publishes
# everything into build/maven-dry-run, copies the sample into an empty directory pointed at that
# repository, and builds debug + release (R8 shrinking). Part of ./scripts/verify.sh (full).
#
#   ./scripts/verify-sdk-consumer.sh            build both APKs
#   ./scripts/verify-sdk-consumer.sh --install  also install the debug APK on the running emulator
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD

# Agent shells do not load ~/.zshrc; find JDK 21 if JAVA_HOME is not set (CI sets it).
if [[ -z "${JAVA_HOME:-}" ]]; then
  for candidate in /opt/homebrew/opt/openjdk@21 /usr/lib/jvm/java-21-openjdk-amd64 /usr/lib/jvm/temurin-21-jdk-amd64; do
    if [[ -x "$candidate/bin/java" ]]; then export JAVA_HOME="$candidate"; break; fi
  done
fi
[[ -n "${JAVA_HOME:-}" ]] || { echo "JDK 21 not found: set JAVA_HOME"; exit 1; }

VERSION=0.1.0-SNAPSHOT
REPO="$ROOT/build/maven-dry-run"
APP=$(mktemp -d)
trap 'rm -rf "$APP"' EXIT

# The sample must stay a plain SDK consumer (comments may mention the plugin/shell; builds may not).
if grep -rqE 'id\("io\.composecast\.app"\)|io\.composecast:app-shell' distribution/android-sdk-sample; then
  echo "distribution/android-sdk-sample must not use the io.composecast.app plugin or app-shell"; exit 1
fi

echo "Publishing $VERSION to build/maven-dry-run"
rm -rf "$REPO"
./gradlew --console=plain -q -PcomposecastVersion=$VERSION publish

cp -R distribution/android-sdk-sample/. "$APP/"
# The dry-run version: rewrite the sample's own catalog (same pattern as verify-app-repository.sh).
sed -i.bak "s|composecast = \"0.1.0\"|composecast = \"$VERSION\"|" "$APP/gradle/libs.versions.toml"
rm "$APP/gradle/libs.versions.toml.bak"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -z "$sdk" && -f local.properties ]] && sdk=$(sed -n 's/^sdk.dir=//p' local.properties)
[[ -n "$sdk" ]] || { echo "Android SDK not found (ANDROID_HOME or local.properties)"; exit 1; }
echo "sdk.dir=$sdk" > "$APP/local.properties"

echo "Building the SDK consumer sample (debug + release with R8)"
./gradlew --console=plain -q -p "$APP" \
  -PcomposecastRepo="file://$REPO" \
  assembleDebug assembleRelease

debug_apk=$(find "$APP/app/build/outputs/apk/debug" -name '*.apk' | head -1)
release_apk=$(find "$APP/app/build/outputs/apk/release" -name '*.apk' | head -1)
[[ -f "$debug_apk" && -f "$release_apk" ]] || { echo "Missing APK (debug: $debug_apk, release: $release_apk)"; exit 1; }

if [[ "${1:-}" == "--install" ]]; then
  "${sdk}/platform-tools/adb" install -r "$debug_apk"
fi
echo "verify sdk consumer: OK (release minified: $(basename "$release_apk"))"
