#!/usr/bin/env bash
# Creates the draft release vVERSION at COMMIT with the APK in DIST, in place of an earlier draft of
# the same version, or of every release and tag with FRESH=true. It is published by hand once the
# APK has been tested; GitHub then creates the tag.
# Usage: scripts/publish-release.sh VERSION DIST COMMIT
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/github-api.sh"

version=$1
dist=$2
commit=$3

# An earlier draft of this version goes; with FRESH=true every release and tag goes.
github_pages "/repos/$GITHUB_REPOSITORY/releases" \
  | jq -r --arg tag "v$version" --arg fresh "${FRESH:-false}" \
    'select($fresh == "true" or (.draft and .tag_name == $tag)) | .id' \
  | while read -r old; do
    github_api DELETE "/repos/$GITHUB_REPOSITORY/releases/$old" > /dev/null
  done
if [[ "${FRESH:-false}" == "true" ]]; then
  github_api GET "/repos/$GITHUB_REPOSITORY/git/matching-refs/tags" | jq -r '.[].ref' \
    | while read -r ref; do
      github_api DELETE "/repos/$GITHUB_REPOSITORY/git/$ref" > /dev/null
    done
fi

release_id=$(github_api POST "/repos/$GITHUB_REPOSITORY/releases" \
  -d "$(jq -n --arg tag "v$version" --arg commit "$commit" --rawfile notes "$dist/notes.md" \
    '{tag_name: $tag, target_commitish: $commit, name: $tag, body: $notes, draft: true}')" \
  | jq -r '.id')
for file in "$dist"/*.apk; do
  github_upload_asset "$release_id" "$file"
done
github_api GET "/repos/$GITHUB_REPOSITORY/releases/$release_id" | jq -r '.html_url'
