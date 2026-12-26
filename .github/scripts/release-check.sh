#!/usr/bin/env bash
# Decides whether this commit may become a release, and writes its notes. The version is adsVersion in gradle.properties.
set -euo pipefail

fail() { echo "::error::$1"; exit 1; }

version=$(sed -nE 's/^adsVersion=(.*)$/\1/p' gradle.properties)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "adsVersion in gradle.properties must look like 1.2.3, but it is '$version'"

awk -v version="$version" '/^## /{ found = ($2 == version); next } found' CHANGELOG.md >release-notes.md
grep -q '[^[:space:]]' release-notes.md || fail "CHANGELOG.md has no text under '## $version'"

if [[ "$GITHUB_REF_TYPE" == tag && "$GITHUB_REF_NAME" != "v$version" ]]; then
  fail "The tag is $GITHUB_REF_NAME, but adsVersion in gradle.properties is $version"
fi

if [[ "$PUBLISH" == true ]]; then
  git merge-base --is-ancestor "$GITHUB_SHA" origin/main || fail "Only a commit on main can be released"
  # SonarQube doesn't check tags, so its result has to come from the run on main.
  green=$(gh api "repos/$GITHUB_REPOSITORY/actions/workflows/android.yml/runs?branch=main&head_sha=$GITHUB_SHA&status=success" --jq .total_count)
  [[ "$green" -gt 0 ]] || fail "Android CI is not green for this commit on main"
  if gh release view "v$version" --repo "$GITHUB_REPOSITORY" >/dev/null 2>&1; then
    fail "Version $version is already released. Raise adsVersion in gradle.properties"
  fi
fi

echo "version=$version" >>"$GITHUB_OUTPUT"
echo "publish=$PUBLISH" >>"$GITHUB_OUTPUT"
{
  echo "### Version $version"
  if [[ "$PUBLISH" == true ]]; then echo "Will be published when every check passes."; else echo "Only a try. Nothing is published."; fi
  cat release-notes.md
} | tee -a "$GITHUB_STEP_SUMMARY"
