#!/usr/bin/env bash
# check-release.sh - validate the jar assets of a Mushroom Factory GitHub release.
#
# Usage: tools/check-release.sh [tag]        (default tag: v1.1.2)
#
# For every *.jar asset published on the release it downloads the file, prints its
# sha256, and asserts:
#   a) fabric.mod.json inside the jar parses as JSON
#   b) its "id" is mushroomfactory
#   c) "depends.minecraft" is a non-empty range and "depends.fabricloader" is present
#   d) the jar contains com/m3mo2/mushroomfactory/FarmWorker.class and
#      com/m3mo2/mushroomfactory/client/ClientFarmBot.class
#   e) the asset file name is <prefix>-<version inside the jar>.jar
#
# Exits 0 only when every jar asset passes; each failure is one "FAIL" line and
# the exit status is 1. The GitHub token is read from ~/.gh_cred (override with
# GH_CRED_FILE) and is never printed.

set -euo pipefail

REPO="${REPO:-M3-mo2/mushroom-factory}"
TAG="${1:-v1.1.2}"
ASSET_PREFIX="${ASSET_PREFIX:-mushroom-factory}"
CRED_FILE="${GH_CRED_FILE:-$HOME/.gh_cred}"

MOD_ID="mushroomfactory"
REQUIRED_CLASSES=(
  "com/m3mo2/mushroomfactory/FarmWorker.class"
  "com/m3mo2/mushroomfactory/client/ClientFarmBot.class"
)

die() { printf 'ERROR: %s\n' "$*" >&2; exit 2; }

for cmd in curl jq unzip; do
  command -v "$cmd" >/dev/null 2>&1 || die "required command not found: $cmd"
done

if command -v sha256sum >/dev/null 2>&1; then
  sha256() { sha256sum "$1" | awk '{print $1}'; }
elif command -v shasum >/dev/null 2>&1; then
  sha256() { shasum -a 256 "$1" | awk '{print $1}'; }
else
  die "need sha256sum or shasum to hash the assets"
fi

[ -r "$CRED_FILE" ] || die "cannot read GitHub token from $CRED_FILE"
TOKEN="$(tr -d '\r\n' < "$CRED_FILE")"
[ -n "$TOKEN" ] || die "$CRED_FILE is empty"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

api="https://api.github.com/repos/$REPO"
printf 'Release %s in %s\n' "$TAG" "$REPO"

# --- release metadata -------------------------------------------------------
http="$(curl -sS -o "$TMP/release.json" -w '%{http_code}' \
  -H "Authorization: Bearer $TOKEN" \
  -H "Accept: application/vnd.github+json" \
  "$api/releases/tags/$TAG")" || die "could not reach the GitHub API"
[ "$http" = "200" ] || die "GitHub API returned HTTP $http for release $TAG in $REPO"
jq -e '.assets | type == "array"' "$TMP/release.json" >/dev/null 2>&1 \
  || die "unexpected API response for release $TAG (no assets array)"

assets=0
bad_assets=0
problems=0
valid=0

while IFS=$'\t' read -r name url; do
  assets=$((assets + 1))
  printf '\nASSET %s\n' "$name"
  ok=1
  pass() { printf '  ok    %s\n' "$*"; }
  fail() { printf '  FAIL  %s\n' "$*"; ok=0; problems=$((problems + 1)); }

  jar="$TMP/$name"
  http="$(curl -sS -L -o "$jar" -w '%{http_code}' \
    -H "Authorization: Bearer $TOKEN" \
    -H "Accept: application/octet-stream" \
    "$url")" || http="000"
  if [ "$http" != "200" ]; then
    fail "download failed (HTTP $http)"
    bad_assets=$((bad_assets + 1))
    continue
  fi

  printf '  sha256 %s\n' "$(sha256 "$jar")"

  # (a)-(c), (e): metadata inside the jar
  fmj="$TMP/fabric.mod.json"
  if ! unzip -p "$jar" fabric.mod.json > "$fmj" 2>/dev/null || [ ! -s "$fmj" ]; then
    fail "jar does not contain fabric.mod.json"
  elif ! jq -e . "$fmj" >/dev/null 2>&1; then
    fail "fabric.mod.json does not parse as JSON"
  else
    pass "fabric.mod.json parses"

    id="$(jq -r '.id // ""' "$fmj")"
    if [ "$id" = "$MOD_ID" ]; then
      pass "id is $MOD_ID"
    else
      fail "id is '$id', expected '$MOD_ID'"
    fi

    mc="$(jq -r '.depends.minecraft // ""' "$fmj")"
    if [ -n "$mc" ]; then
      pass "minecraft range: $mc"
    else
      fail "depends.minecraft is missing or empty"
    fi

    fl="$(jq -r '.depends.fabricloader // ""' "$fmj")"
    if [ -n "$fl" ]; then
      pass "fabricloader range: $fl"
    else
      fail "depends.fabricloader is missing or empty"
    fi

    ver="$(jq -r '.version // ""' "$fmj")"
    expected="${ASSET_PREFIX}-${ver}.jar"
    if [ -n "$ver" ] && [ "$name" = "$expected" ]; then
      pass "asset name matches jar version $ver"
    else
      fail "asset name does not match jar version '$ver' (expected '$expected')"
    fi
  fi

  # (d): required classes
  listing="$TMP/listing.txt"
  unzip -Z1 "$jar" > "$listing" 2>/dev/null || : > "$listing"
  for cls in "${REQUIRED_CLASSES[@]}"; do
    if grep -qxF "$cls" "$listing"; then
      pass "contains $cls"
    else
      fail "missing class $cls"
    fi
  done

  if [ "$ok" -eq 1 ]; then
    valid=$((valid + 1))
  else
    bad_assets=$((bad_assets + 1))
  fi
done < <(jq -r '.assets[] | select(.name | endswith(".jar")) | [.name, .url] | @tsv' "$TMP/release.json")

[ "$assets" -gt 0 ] || die "release $TAG has no .jar assets"

if [ "$problems" -gt 0 ]; then
  printf '\nFAIL: %s jar asset(s) checked, %s valid, %s failed, %s problem(s) in release %s\n' \
    "$assets" "$valid" "$bad_assets" "$problems" "$TAG"
  exit 1
fi

printf '\nPASS: all %s jar asset(s) valid in release %s\n' "$assets" "$TAG"
