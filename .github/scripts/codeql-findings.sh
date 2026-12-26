#!/usr/bin/env bash
# Lists every CodeQL finding with its place in the code. Fails when there is one.
set -euo pipefail

findings=$(find "$1" -name '*.sarif' -exec jq -r '
  .runs[] as $run | $run.results[]
  | .locations[0].physicalLocation as $place
  | "\(.ruleId) \($place.artifactLocation.uri):\($place.region.startLine // 0) \(.message.text | gsub("\n"; " "))"' {} +)
files=$(find "$1" -name '*.sarif' -exec jq -r '[.runs[].artifacts // [] | length] | add' {} + | paste -sd+ | bc)

echo "Files with findings or metrics in the report: $files"
if [ -n "$findings" ]; then
  echo "$findings" | tee -a "$GITHUB_STEP_SUMMARY"
  exit 1
fi
echo "CodeQL found nothing." | tee -a "$GITHUB_STEP_SUMMARY"
