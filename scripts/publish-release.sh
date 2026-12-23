#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/github-api.sh"

version=$1
dist=$2
commit=$3
delete_all_earlier=${FRESH:-false}

github_pages "/repos/$GITHUB_REPOSITORY/releases" \
  | jq -r --arg tag "v$version" --arg all "$delete_all_earlier" \
    'select($all == "true" or (.draft and .tag_name == $tag)) | .id' \
  | while read -r old; do
    github_api DELETE "/repos/$GITHUB_REPOSITORY/releases/$old" > /dev/null
  done
if [[ "$delete_all_earlier" == "true" ]]; then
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
