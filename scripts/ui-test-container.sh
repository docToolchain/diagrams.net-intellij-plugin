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

# One container run at a time on this machine: all runs share the Gradle volume, and Gradle cannot hand over
# its cache locks between containers, so a second run would hang until a lock timeout.
# mkdir is atomic; a lock whose owner has gone (killed run, reboot) is taken over.
lock="${UI_TEST_LOCK_DIR:-${TMPDIR:-/tmp}/diagrams-net-ui-test.lock}"
waited=0
until mkdir "$lock" 2>/dev/null; do
  owner="$(cat "$lock/owner" 2>/dev/null || true)"
  if [ -n "$owner" ] && ! kill -0 "${owner%% *}" 2>/dev/null; then
    echo "Taking over the UI test lock of a finished run (${owner#* })"
    rm -rf "$lock"
    continue
  fi
  if [ $((waited % 30)) = 0 ]; then
    echo "Waiting for the UI tests of ${owner#* } to finish (lock $lock)"
  fi
  sleep 1
  waited=$((waited + 1))
done
echo "$$ $PWD" > "$lock/owner"
trap 'rm -rf "$lock"' EXIT

image=diagrams-net-ui-test
# One work volume per checkout, so UI tests of several worktrees can run at the same time.
# The Gradle cache is shared; the lock above keeps container runs from using it at the same time.
work_volume="diagrams-net-ui-test-work-$(printf '%s' "$PWD" | cksum | cut -d' ' -f1)"
out="$PWD/build/ui-test"
mkdir -p "$out"

"$engine" build --quiet --tag "$image" docker/ui-test >/dev/null
"$engine" run --rm \
  --shm-size=1g \
  --volume "$PWD:/src:ro" \
  --volume diagrams-net-ui-test-gradle:/home/ubuntu/.gradle \
  --volume "$work_volume:/work" \
  --volume "$out:/out" \
  --env UI_TEST_PLATFORM_VERSIONS="${UI_TEST_PLATFORM_VERSIONS:?comma-separated IDE build numbers}" \
  "$image" "$@"
