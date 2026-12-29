#!/usr/bin/env bash
# Inside the container: copy the sources, start a virtual display and run the UI tests.
set -euo pipefail

# The IDE suspends its embedded browser (JCEF) when it runs as root, so drop to the image's user "ubuntu".
# Volumes created by earlier, root-only runs are handed over once.
if [ "$(id -u)" = 0 ]; then
  for dir in /work /home/ubuntu/.gradle /out; do
    [ "$(stat -c %u "$dir")" = 1000 ] || chown -R ubuntu:ubuntu "$dir"
  done
  exec runuser -u ubuntu -- env HOME=/home/ubuntu "$0" "$@"
fi

# The build output stays in the container volume, apart from the host's build directory.
rsync -a --delete --exclude /build/ --exclude /.gradle/ --exclude /.intellijPlatform/ --exclude /.kotlin/ \
  --exclude /.idea/ --exclude /out/ --exclude .git /src/ /work/
cd /work

export DISPLAY=:99
Xvfb "$DISPLAY" -screen 0 1920x1200x24 -nolisten tcp 2>/dev/null &
for _ in $(seq 50); do xdpyinfo >/dev/null 2>&1 && break; sleep 0.1; done

versions="${UI_TEST_PLATFORM_VERSIONS:?comma-separated IDE build numbers}"
rm -rf /out/* && mkdir -p /out

# Once per IDE, each with the plugin built against it.
status=0
for version in ${versions//,/ }; do
  echo "=== UI tests in IU-$version"
  ./gradlew --no-daemon --console=plain testUi -PplatformVersion="$version" "$@" || status=1

  # Test report and IDE logs (idea.log, screenshots, UI hierarchy), to see what went wrong without entering the container.
  mkdir -p "/out/$version"
  cp -r build/reports/tests/testUi "/out/$version/report" 2>/dev/null || true
  # The directory is missing if the run failed before the IDE started (e.g. compilation, download).
  [ -d "out/ide-tests/tests/IU-$version" ] || continue
  find "out/ide-tests/tests/IU-$version" -type d -name log -prune | while read -r log; do
    mkdir -p "/out/$version/$(dirname "$log")" && cp -r "$log" "/out/$version/$log"
  done
done

exit "$status"
