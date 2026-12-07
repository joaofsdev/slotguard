# VHS (https://github.com/charmbracelet/vhs) records terminal sessions as GIFs. Its image has bash
# but not curl, which scripts/race.sh needs, so this adds it. See docs/demo/race.tape.
FROM ghcr.io/charmbracelet/vhs:v2.0.0
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*
