#!/usr/bin/env bash
# Creates the GitHub release vVERSION at COMMIT (GitHub creates the tag) with the files in DIST.
# Usage: scripts/publish-release.sh VERSION DIST COMMIT
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/github-api.sh"

version=$1
dist=$2
commit=$3

release_id=$(github_api POST "/repos/$GITHUB_REPOSITORY/releases" \
  -d "$(jq -n --arg tag "v$version" --arg commit "$commit" --rawfile notes "$dist/notes.md" \
    '{tag_name: $tag, target_commitish: $commit, name: $tag, body: $notes, draft: true}')" \
  | jq -r '.id')
for file in "$dist"/*.apk "$dist"/*.sha256; do
  github_upload_asset "$release_id" "$file"
done
# Published only after all assets are uploaded, so the release is never visible half-finished.
github_api PATCH "/repos/$GITHUB_REPOSITORY/releases/$release_id" -d '{"draft": false}' \
  | jq -r '.html_url'
