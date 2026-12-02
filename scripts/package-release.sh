#!/usr/bin/env bash
# Usage: scripts/package-release.sh VERSION APK DIST
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

version=$1
apk=$2
dist=$3
sdk="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$root/local.properties")}"
apksigner=$(find "$sdk/build-tools" -mindepth 2 -maxdepth 2 -name apksigner | sort -V | tail -1)

"$apksigner" verify --verbose "$apk"
mkdir -p "$dist"
cp "$apk" "$dist/ginko-$version.apk"

"$root/scripts/release-notes.sh" "$version" > "$dist/notes.md"
