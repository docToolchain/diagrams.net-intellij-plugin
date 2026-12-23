# Runs the UI tests (Gradle task testUi) on a virtual display.
# Built and started by scripts/ui-test-container.sh.
FROM eclipse-temurin:25-jdk-noble

RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      xvfb x11-utils rsync git unzip \
      fontconfig fonts-dejavu-core fonts-liberation \
      libxext6 libxrender1 libxtst6 libxi6 libxrandr2 libfreetype6 libgtk-3-0 libnss3 libasound2t64 \
      libgbm1 libxss1 libxcomposite1 libxdamage1 libxkbcommon0 libdrm2 libatk-bridge2.0-0 libcups2 libegl1 \
 && rm -rf /var/lib/apt/lists/*

COPY run.sh /usr/local/bin/run-ui-test
ENTRYPOINT ["/usr/local/bin/run-ui-test"]
