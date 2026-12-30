#!/usr/bin/env bash
# Runs the UI tests (Gradle task testUi) directly, once per IDE in UI_TEST_PLATFORM_VERSIONS
# (comma-separated build numbers), each with the plugin built against that IDE. IDE windows open.
# Usually started by `./gradlew uiTest -PuiTestContainer=false`; extra arguments are passed on to Gradle.
# Reports land in build/ui-test/<build>/.
set -euo pipefail

cd "$(dirname "$0")/.."
versions="${UI_TEST_PLATFORM_VERSIONS:?comma-separated IDE build numbers}"
out="$PWD/build/ui-test"
rm -rf "$out" && mkdir -p "$out"

status=0
for version in ${versions//,/ }; do
  echo "=== UI tests in IU-$version"
  # Otherwise a run that fails before testing would leave the report of the previous IDE behind
  rm -rf build/reports/tests/testUi
  # Started from `./gradlew uiTest`, the outer build still holds the locks of .gradle/, so use a cache directory of its own.
  ./gradlew --console=plain --project-cache-dir "$PWD/build/ui-test-gradle" testUi -PplatformVersion="$version" "$@" || status=1
  mkdir -p "$out/$version/report"
  if [ -d build/reports/tests/testUi ]; then cp -R build/reports/tests/testUi/. "$out/$version/report/"; fi
done
exit "$status"
