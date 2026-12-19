#!/usr/bin/env bash
# The single verification entry point. CI runs exactly this, so "green locally" == "green in CI".
#
#   ./scripts/verify.sh           full: docs, architecture, formatting, JVM build + tests, Android build + lint,
#                                 app repository build from published artifacts, screenshot verification
#   ./scripts/verify.sh --quick   docs, architecture, formatting, JVM build + tests (no Android SDK needed);
#                                 enough as a baseline only for server-only work
#   ./scripts/verify.sh --docker  only the server Docker image smoke test (scripts/verify-docker.sh;
#                                 needs Docker, separate CI job)
#   ./scripts/verify.sh --renderer  only the preview renderer image smoke test (T-048,
#                                 scripts/verify-preview-renderer.sh; JDK, Android SDK, Docker; CI job)
#
# Exits non-zero on the first failing step and says what to look at.
set -euo pipefail
cd "$(dirname "$0")/.."

QUICK=false
[[ "${1:-}" == "--quick" ]] && QUICK=true
[[ "${1:-}" == "--docker" ]] && exec ./scripts/verify-docker.sh
RENDERER=false
[[ "${1:-}" == "--renderer" ]] && RENDERER=true

# Agent shells do not load ~/.zshrc; find JDK 21 if JAVA_HOME is not set (CI sets it).
if [[ -z "${JAVA_HOME:-}" ]]; then
  for candidate in /opt/homebrew/opt/openjdk@21 /usr/lib/jvm/java-21-openjdk-amd64 /usr/lib/jvm/temurin-21-jdk-amd64; do
    if [[ -x "$candidate/bin/java" ]]; then export JAVA_HOME="$candidate"; break; fi
  done
fi
[[ -n "${JAVA_HOME:-}" ]] || { echo "JDK 21 not found: set JAVA_HOME"; exit 1; }

# Android SDK: local.properties is gitignored, so fresh checkouts/worktrees lack it.
if [[ ! -f local.properties && -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
  for candidate in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    if [[ -d "$candidate/platforms" ]]; then export ANDROID_HOME="$candidate"; break; fi
  done
fi

step() { echo; echo "=== $1"; }
$RENDERER && exec ./scripts/verify-preview-renderer.sh
gradle() { ./gradlew --console=plain "$@"; }

step "Docs consistency (ADR 0009)"
./scripts/check-docs.sh

step "Architecture rules"
./scripts/check-architecture.sh

step "Formatting (ktlint via Spotless)"
if ! gradle spotlessCheck; then
  echo; echo "Formatting violations: run ./gradlew spotlessApply and review the diff."
  exit 1
fi

step "Static analysis (detekt, T-055)"
if ! gradle detekt; then
  echo; echo "detekt violations: fix the code; raise a threshold in config/detekt/detekt.yml only with a reason."
  exit 1
fi

step "JVM modules: build + tests"
gradle :protocol:build :sdk-server:build :server-store:build :server-mcp:build :app-templates:build :server-admin:build :server-app:build

if $QUICK; then
  echo; echo "verify --quick: OK (Android and screenshots skipped)"
  exit 0
fi

step "Android modules: build + lint"
gradle :sdk-android:assembleDebug :sdk-android:lintDebug :sdk-android:testDebugUnitTest \
  :app-shell:assembleDebug :app-shell:lintDebug \
  :app-shell:testDebugUnitTest :app-template:assembleDebug :app-template:lintDebug \
  :app-preview:assembleDebug :app-preview:lintDebug :app-preview:assembleRelease \
  :app-authoring:lintDebug :app-authoring:testDebugUnitTest \
  :preview-renderer:testDebugUnitTest  # Preview: http allowed in release (T-045); phone preview renderer (T-048)
gradle -p gradle-plugins test   # included build: io.composecast.app plugin unit tests (T-044)

step "No-code app template (plugin + shell): publish dry run + build (T-024)"
./scripts/verify-app-repository.sh

step "SDK consumers (sample + app template): publish dry run + build with R8 (T-061, ADR 0058)"
./scripts/verify-sdk-consumer.sh

step "Screenshot verification (ADR 0006)"
if ! gradle :compat-tests:verifyRoborazziDebug; then
  echo
  echo "Screenshots differ. Look at compat-tests/build/outputs/roborazzi/*_compare.png."
  echo "Intentional change? ./gradlew :compat-tests:recordRoborazziDebug, LOOK at the PNGs, commit them."
  exit 1
fi

echo; echo "verify: OK"
