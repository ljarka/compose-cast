#!/usr/bin/env bash
# T-061: proves that external Android apps build against the published SDK alone —
# distribution/android-sdk-sample/ and the app template distribution/android-app/ (ADR 0058) use no
# io.composecast.app plugin and no app-shell. Publishes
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
for dir in distribution/android-sdk-sample distribution/android-app; do
  if grep -rqE 'id\("io\.composecast\.app"\)|io\.composecast:app-shell' "$dir"; then
    echo "$dir must not use the io.composecast.app plugin or app-shell"; exit 1
  fi
done

echo "Publishing $VERSION to build/maven-dry-run"
rm -rf "$REPO"
./gradlew --console=plain -q -PcomposecastVersion=$VERSION publish

cp -R distribution/android-sdk-sample/. "$APP/"
# The dry-run version: rewrite the sample's own catalog (same pattern as verify-app-repository.sh).
sed -i.bak -E "s|^composecast = \"[^\"]*\"|composecast = \"$VERSION\"|" "$APP/gradle/libs.versions.toml"
rm "$APP/gradle/libs.versions.toml.bak"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -z "$sdk" && -f local.properties ]] && sdk=$(sed -n 's/^sdk.dir=//p' local.properties)
[[ -n "$sdk" ]] || { echo "Android SDK not found (ANDROID_HOME or local.properties)"; exit 1; }
echo "sdk.dir=$sdk" > "$APP/local.properties"

echo "Building the SDK consumer sample (debug + release with R8)"
(cd "$APP" && ./gradlew --console=plain --stacktrace --no-daemon -PcomposecastRepo="file://$REPO" assembleDebug assembleRelease)

debug_apk=$(find "$APP/app/build/outputs/apk/debug" -name '*.apk' | head -1)
release_apk=$(find "$APP/app/build/outputs/apk/release" -name '*.apk' | head -1)
[[ -f "$debug_apk" && -f "$release_apk" ]] || { echo "Missing APK (debug: $debug_apk, release: $release_apk)"; exit 1; }

# The app template (distribution/android-app/): a Hello World a user copies and builds with its own
# wrapper; its catalog and repository are pointed at the dry run, nothing else changes.
TPL=$(mktemp -d)
trap 'rm -rf "$APP" "$TPL"' EXIT
cp -R distribution/android-app/. "$TPL/"
sed -i.bak -E "s|^composecast = \"[^\"]*\"|composecast = \"$VERSION\"|" "$TPL/gradle/libs.versions.toml"
sed -i.bak "s|https://maven.jarka.club/releases|file://$REPO|" "$TPL/settings.gradle.kts"
rm "$TPL"/gradle/*.bak "$TPL"/*.bak
echo "sdk.dir=$sdk" > "$TPL/local.properties"
echo "Building the app template (debug + release with R8, its own ./gradlew)"
(cd "$TPL" && ./gradlew --console=plain --stacktrace --no-daemon assembleDebug assembleRelease)
find "$TPL/app/build/outputs/apk/release" -name '*.apk' | grep -q . || { echo "The app template built no release APK"; exit 1; }

if [[ "${1:-}" == "--install" ]]; then
  "${sdk}/platform-tools/adb" install -r "$debug_apk"
fi
echo "verify sdk consumer: OK (sample + app template, release minified: $(basename "$release_apk"))"
