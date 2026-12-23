#!/usr/bin/env bash
# The installer is built while the tests run; it is only published once they are green.
# Waits for every "Build, lint and test" job of this run, and fails if one of them did.
set -euo pipefail
expected=2 # Linux and Windows
for _ in $(seq 120); do
  # One line per job: its conclusion, or its status while it runs. The API may fail now and then: try again.
  states=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID/jobs?filter=latest&per_page=100" \
    --jq '.jobs[] | select(.name | startswith("Build, lint and test")) | .conclusion // .status' | tr -d '\r') || states=""
  if grep -qE '^(failure|cancelled|timed_out|skipped|action_required|neutral|stale)$' <<< "$states"; then
    echo "Tests not green, nothing is published:"; echo "$states"; exit 1
  fi
  if [[ $(grep -c '^success$' <<< "$states") -eq $expected ]]; then echo "Tests are green."; exit 0; fi
  sleep 10
done
echo "Tests still not finished, nothing is published."; exit 1
