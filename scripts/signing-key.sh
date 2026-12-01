#!/usr/bin/env bash
# Writes the release signing key to DIR/release.p12 and its password to DIR/release-password.txt,
# from the draft release that keeps them. The first release creates the key and that draft. Drafts
# are visible only with write access to the repository.
# Usage: scripts/signing-key.sh DIR
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/github-api.sh"

dir=$1
umask 077
mkdir -p "$dir"

release_id=$(github_pages "/repos/$GITHUB_REPOSITORY/releases" \
  | jq -rs --arg name "$SIGNING_KEY_RELEASE" 'map(select(.draft and .name == $name))[0].id // empty')

if [[ -n "$release_id" ]]; then
  assets=$(github_api GET "/repos/$GITHUB_REPOSITORY/releases/$release_id/assets")
  for name in release.p12 release-password.txt; do
    asset_id=$(jq -r --arg name "$name" '.[] | select(.name == $name) | .id' <<< "$assets")
    if [[ -z "$asset_id" ]]; then
      echo "The draft release \"$SIGNING_KEY_RELEASE\" has no $name" >&2
      exit 1
    fi
    GITHUB_ACCEPT=application/octet-stream \
      github_api GET "/repos/$GITHUB_REPOSITORY/releases/assets/$asset_id" -o "$dir/$name"
  done
  echo "Loaded the signing key"
  exit 0
fi

# The password goes to keytool as a file, never as an argument other processes could read.
openssl rand -hex 24 | tr -d '\n' > "$dir/release-password.txt"
keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$dir/release.p12" \
  -storepass:file "$dir/release-password.txt" -keypass:file "$dir/release-password.txt" \
  -alias release -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Ginko" > /dev/null

body="The app's signing key. Do not delete or publish this draft: without the key, updates can no longer be installed over the installed app."
release_id=$(github_api POST "/repos/$GITHUB_REPOSITORY/releases" \
  -d "$(jq -n --arg name "$SIGNING_KEY_RELEASE" --arg body "$body" \
    '{tag_name: "signing-key", name: $name, body: $body, draft: true}')" \
  | jq -r '.id')
github_upload_asset "$release_id" "$dir/release.p12"
github_upload_asset "$release_id" "$dir/release-password.txt"
echo "Created the signing key and kept it in the draft release \"$SIGNING_KEY_RELEASE\""
