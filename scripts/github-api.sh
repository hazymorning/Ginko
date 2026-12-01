# shellcheck shell=bash
# Shared helpers for the release scripts; source this file.
# Uses GH_TOKEN when set (GitHub Actions); GITHUB_REPOSITORY defaults to this repository's origin.
# The token reaches curl as a header file (-H @file), never as an argument: any process can read
# another's arguments in /proc/<pid>/cmdline. printf is a builtin and starts no process.
GITHUB_REPOSITORY="${GITHUB_REPOSITORY:-$(git -C "$(dirname "${BASH_SOURCE[0]}")" remote get-url origin | sed -E 's#^.*github\.com[:/]##; s#\.git$##')}"

# The draft release that keeps the signing key (scripts/signing-key.sh).
# shellcheck disable=SC2034 # read by the scripts that source this file
SIGNING_KEY_RELEASE="Signing key"

github_api() { # github_api METHOD PATH [curl options...]; GITHUB_ACCEPT overrides the Accept header
  local method=$1 path=$2
  shift 2
  curl --fail-with-body --silent --show-error --location -X "$method" \
    -H "Accept: ${GITHUB_ACCEPT:-application/vnd.github+json}" \
    -H "Content-Type: application/json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    ${GH_TOKEN:+-H @<(printf 'Authorization: Bearer %s\n' "$GH_TOKEN")} \
    "https://api.github.com$path" "$@"
}

github_pages() { # github_pages PATH: every item of a list endpoint, one JSON object per line
  local path=$1 page=1 items
  while :; do
    # Returns on errors itself: in a pipeline, as it mostly runs, errexit does not stop it.
    items=$(github_api GET "$path?per_page=100&page=$page") || return
    jq -c '.[]' <<< "$items" || return
    [[ $(jq 'length' <<< "$items") -lt 100 ]] && return
    page=$((page + 1))
  done
}

github_upload_asset() { # github_upload_asset RELEASE_ID FILE [NAME]
  local release_id=$1 file=$2 name=${3:-$(basename "$2")}
  curl --fail-with-body --silent --show-error -X POST \
    -H "Accept: application/vnd.github+json" \
    -H "Content-Type: application/octet-stream" \
    ${GH_TOKEN:+-H @<(printf 'Authorization: Bearer %s\n' "$GH_TOKEN")} \
    --data-binary "@$file" \
    "https://uploads.github.com/repos/$GITHUB_REPOSITORY/releases/$release_id/assets?name=$name" > /dev/null
}
