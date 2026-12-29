#!/usr/bin/env bash
# Runs the UI tests (Gradle task testUi) in a Linux container on a virtual display,
# once per IDE in UI_TEST_PLATFORM_VERSIONS (comma-separated build numbers), each with the plugin built against that IDE.
# Results land in build/ui-test/<build>/; Gradle and IDE downloads are cached in container volumes.
# Usually started by `./gradlew uiTest`; extra arguments are passed on to Gradle in the container.
set -euo pipefail

cd "$(dirname "$0")/.."
engine="${CONTAINER_ENGINE:-}"
if [ -z "$engine" ]; then
  for candidate in docker podman; do
    if command -v "$candidate" >/dev/null && "$candidate" info >/dev/null 2>&1; then
      engine="$candidate"
      break
    fi
  done
fi
[ -n "$engine" ] || { echo "Neither Docker nor Podman is available" >&2; exit 1; }

image=diagrams-net-ui-test
out="$PWD/build/ui-test"
mkdir -p "$out"

"$engine" build --quiet --tag "$image" docker/ui-test >/dev/null
"$engine" run --rm \
  --shm-size=1g \
  --volume "$PWD:/src:ro" \
  --volume diagrams-net-ui-test-gradle:/home/ubuntu/.gradle \
  --volume diagrams-net-ui-test-work:/work \
  --volume "$out:/out" \
  --env UI_TEST_PLATFORM_VERSIONS="${UI_TEST_PLATFORM_VERSIONS:?comma-separated IDE build numbers}" \
  "$image" "$@"
