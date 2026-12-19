#!/usr/bin/env bash
# ADR 0058: zips the Android app templates for a release with its version filled in:
#   android-app.zip          distribution/android-app/ (Hello World: plain Android + SDK), catalog composecast = <version>
#   android-app-no-code.zip  distribution/android-app-no-code/ (plugin + shell), plugin version = <version>
# Used by the Release workflow (assets job); run locally to check: ./scripts/package-app-templates.sh 0.17.0 /tmp/x
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=${1:?usage: package-app-templates.sh <version without v> <output dir>}
OUT=${2:?usage: package-app-templates.sh <version without v> <output dir>}
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+ ]] || { echo "not a version: $VERSION"; exit 1; }
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

for name in android-app android-app-no-code; do
  # git archive: only committed files (no build/, .gradle/, local.properties); gradlew stays executable.
  git archive --format=tar --prefix="$name/" HEAD "distribution/$name" | tar -x -C "$WORK" --strip-components=1
done
sed -i.bak -E "s|^composecast = \"[^\"]*\"|composecast = \"$VERSION\"|" "$WORK/android-app/gradle/libs.versions.toml"
sed -i.bak -E "s|(id\(\"io.composecast.app\"\) version )\"[^\"]*\"|\1\"$VERSION\"|" "$WORK/android-app-no-code/build.gradle.kts"
find "$WORK" -name '*.bak' -delete
grep -q "composecast = \"$VERSION\"" "$WORK/android-app/gradle/libs.versions.toml"
grep -q "version \"$VERSION\"" "$WORK/android-app-no-code/build.gradle.kts"

for name in android-app android-app-no-code; do
  rm -f "$OUT/$name.zip"
  (cd "$WORK" && zip -qr "$OUT/$name.zip" "$name")
done
echo "app templates for $VERSION: $OUT/android-app.zip $OUT/android-app-no-code.zip"
