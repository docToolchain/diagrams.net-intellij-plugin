#!/usr/bin/env bash
# Inside the container: copy the sources, start a virtual display and run the UI tests.
set -euo pipefail

# The IDE suspends its embedded browser (JCEF) when it runs as root, so drop to the image's user "ubuntu".
# Volumes created by earlier, root-only runs are handed over once.
# /out is the host's build directory: it keeps its owner, and the results are copied there as root afterwards,
# owned like /out itself (the host user with Docker, root = the host user with rootless Podman).
results=/work/.ui-test-results
if [ "$(id -u)" = 0 ]; then
  for dir in /work /home/ubuntu/.gradle; do
    [ "$(stat -c %u "$dir")" = 1000 ] || chown -R ubuntu:ubuntu "$dir"
  done
  status=0
  runuser -u ubuntu -- env HOME=/home/ubuntu "$0" "$@" || status=$?
  rm -rf /out/* && mkdir -p /out
  if [ -d "$results" ]; then
    cp -r "$results"/. /out/
    chown -R "$(stat -c %u:%g /out)" /out
  fi
  exit "$status"
fi

# The build output stays in the container volume, apart from the host's build directory.
rsync -a --delete --exclude /build/ --exclude /.gradle/ --exclude /.intellijPlatform/ --exclude /.kotlin/ \
  --exclude /.idea/ --exclude /out/ --exclude .git /src/ /work/
cd /work

export DISPLAY=:99
Xvfb "$DISPLAY" -screen 0 1920x1200x24 -nolisten tcp 2>/dev/null &
for _ in $(seq 50); do xdpyinfo >/dev/null 2>&1 && break; sleep 0.1; done

versions="${UI_TEST_PLATFORM_VERSIONS:?comma-separated IDE build numbers}"
rm -rf "$results" && mkdir -p "$results"

# Once per IDE, each with the plugin built against it.
status=0
for version in ${versions//,/ }; do
  echo "=== UI tests in IU-$version"
  # Otherwise a run that fails before testing would export the report and IDE logs of an earlier run
  # (the work volume keeps them between runs)
  rm -rf build/reports/tests/testUi "out/ide-tests/tests/IU-$version"
  ./gradlew --no-daemon --console=plain testUi -PplatformVersion="$version" "$@" || status=1

  # Test report and IDE logs (idea.log, screenshots, UI hierarchy), to see what went wrong without entering the container.
  mkdir -p "$results/$version"
  cp -r build/reports/tests/testUi "$results/$version/report" 2>/dev/null || true
  # The directory is missing if the run failed before the IDE started (e.g. compilation, download).
  [ -d "out/ide-tests/tests/IU-$version" ] || continue
  find "out/ide-tests/tests/IU-$version" -type d -name log -prune | while read -r log; do
    mkdir -p "$results/$version/$(dirname "$log")" && cp -r "$log" "$results/$version/$log"
  done
done

exit "$status"
