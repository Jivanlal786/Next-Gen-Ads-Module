#!/usr/bin/env bash
# Lists every CodeQL finding with its place in the code. An error, a warning or anything about security fails the run.
# Notes are style hints. View Binding writes the files under build/ anew each time, so their findings
# can't be fixed here. Only a security finding counts there.
set -euo pipefail

all=$(find "$1" -name '*.sarif' -exec jq -r '
  .runs[] as $run
  | ([$run.tool.driver.rules[]?, ($run.tool.extensions[]?.rules[]?)] | map({key: .id, value: .}) | from_entries) as $rules
  | $run.results[]
  | $rules[.ruleId] as $rule
  | .locations[0].physicalLocation as $place
  | (if $rule.properties["security-severity"] then "security" else .level // $rule.defaultConfiguration.level // "warning" end) as $level
  | "\($level) \(.ruleId) \($place.artifactLocation.uri):\($place.region.startLine // 0) \(.message.text | gsub("\n"; " "))"
' {} +)

own=$(grep -vE '^(error|warning|note|none) [^ ]+ [^ ]*/build/generated/' <<<"$all" || true)
serious=$(grep -E '^(error|warning|security) ' <<<"$own" || true)
{
  echo "### CodeQL"
  echo "In our code: $(grep -c . <<<"$own" || true), of which must be fixed: $(grep -c . <<<"$serious" || true)."
  echo "In generated code: $(grep -c '/build/generated/' <<<"$all" || true)."
  echo '```'
  echo "${all:-Nothing found.}"
  echo '```'
} | tee -a "$GITHUB_STEP_SUMMARY"
[[ -z "$serious" ]]
