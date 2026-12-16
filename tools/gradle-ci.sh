#!/usr/bin/env bash
# Retry transient repository and wrapper download failures only.
set -uo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  ./gradlew "$@" --console=plain 2>&1 | tee "$log"
  status=( "${PIPESTATUS[@]}" )
  if (( status[1] != 0 )); then exit 1; fi
  if (( status[0] == 0 )); then exit 0; fi
  if (( attempt == 3 )) || ! grep -Eiq 'Received status code (429|50[0234])|Could not (GET|HEAD)|Download.*timeout|SocketTimeoutException|Temporary failure in name resolution|Connection reset' "$log"; then
    exit "${status[0]}"
  fi
  sleep $((attempt * 30))
done
