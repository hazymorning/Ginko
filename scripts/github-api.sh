# shellcheck shell=bash
# Token passed as -H @file via builtin printf: argv is world-readable.
GITHUB_REPOSITORY="${GITHUB_REPOSITORY:-$(git -C "$(dirname "${BASH_SOURCE[0]}")" remote get-url origin | sed -E 's#^.*github\.com[:/]##; s#\.git$##')}"

github_api() {
  local method=$1 path=$2
  shift 2
  curl --fail-with-body --silent --show-error --location -X "$method" \
    -H "Accept: ${GITHUB_ACCEPT:-application/vnd.github+json}" \
    -H "Content-Type: application/json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    ${GH_TOKEN:+-H @<(printf 'Authorization: Bearer %s\n' "$GH_TOKEN")} \
    "https://api.github.com$path" "$@"
}

github_pages() {
  local path=$1 page=1 items
  while :; do
    # Returns on errors itself: errexit doesn't stop it in a pipeline.
    items=$(github_api GET "$path?per_page=100&page=$page") || return
    jq -c '.[]' <<< "$items" || return
    [[ $(jq 'length' <<< "$items") -lt 100 ]] && return
    page=$((page + 1))
  done
}

github_upload_asset() {
  local release_id=$1 file=$2 name=${3:-$(basename "$2")}
  curl --fail-with-body --silent --show-error -X POST \
    -H "Accept: application/vnd.github+json" \
    -H "Content-Type: application/octet-stream" \
    ${GH_TOKEN:+-H @<(printf 'Authorization: Bearer %s\n' "$GH_TOKEN")} \
    --data-binary "@$file" \
    "https://uploads.github.com/repos/$GITHUB_REPOSITORY/releases/$release_id/assets?name=$name" > /dev/null
}
