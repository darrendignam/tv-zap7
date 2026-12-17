#!/usr/bin/env bash
# Builds, tests and lints the app in Docker; the host needs nothing but Docker.
# Usage: tools/build.sh [gradle task ...]   default: testReleaseUnitTest lintRelease assembleRelease
# The Gradle cache and the debug signing key live in a named volume (GRADLE_VOLUME, default zap7-gradle).
# Keep using the same volume: an APK signed with another key will not install over the one on the TV.
# With ZAP7_KEYSTORE set, the release is signed with that key instead (docs/BUILDING.md#signing).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IMAGE="${IMAGE:-zap7-android-build}"
GRADLE_VOLUME="${GRADLE_VOLUME:-zap7-gradle}"
TASKS=("$@")
[ ${#TASKS[@]} -gt 0 ] || TASKS=(testReleaseUnitTest lintRelease assembleRelease)

if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "Building the $IMAGE image once (downloads the Android SDK)..." >&2
  docker build --platform linux/amd64 -t "$IMAGE" "$ROOT/tools/docker"
fi

SIGNING=()
if [ -n "${ZAP7_KEYSTORE:-}" ]; then
  [ -f "$ZAP7_KEYSTORE" ] || { echo "ZAP7_KEYSTORE: no such file: $ZAP7_KEYSTORE" >&2; exit 1; }
  SIGNING=(-v "$(cd "$(dirname "$ZAP7_KEYSTORE")" && pwd)/$(basename "$ZAP7_KEYSTORE"):/keystore:ro"
    -e ZAP7_KEYSTORE=/keystore -e ZAP7_KEYSTORE_PASSWORD -e ZAP7_KEY_ALIAS -e ZAP7_KEY_PASSWORD)
fi

docker run --rm --platform linux/amd64 --user "$(id -u):$(id -g)" \
  -v "$ROOT:/work" -v "$GRADLE_VOLUME:/gradle" -w /work ${SIGNING[@]+"${SIGNING[@]}"} \
  "$IMAGE" sh ./gradlew --no-daemon --console=plain "${TASKS[@]}"

for apk in "$ROOT"/app/build/outputs/apk/*/*.apk; do
  [ -f "$apk" ] && echo "APK: ${apk#"$ROOT"/} ($(wc -c < "$apk" | tr -d ' ') B)"
done
exit 0
