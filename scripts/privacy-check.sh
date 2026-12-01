#!/usr/bin/env bash
# Inspects a built APK and reports what matters for privacy and security: requested permissions,
# exported components with their intent filters, the debuggable flag, cleartext traffic and the
# network security config, backup rules, WebView metrics, known analytics, ads and crash
# reporting SDKs, and every http(s) URL compiled into the app with its host. Each finding is
# compared with the expectations below; anything unexpected makes the script exit with 1.
#
# Usage: scripts/privacy-check.sh APK
# Tools: aapt2 and dexdump of the newest Android build-tools, apkanalyzer when installed (SDK from
# ANDROID_HOME, ANDROID_SDK_ROOT or sdk.dir in local.properties), unzip, awk, grep, sort, comm.
set -euo pipefail

if [[ $# -ne 1 || ! -f $1 ]]; then
  echo "Usage: $0 APK" >&2
  exit 2
fi
apk="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z $sdk && -f $root/local.properties ]]; then
  sdk="$(sed -n 's/^sdk\.dir=//p' "$root/local.properties")"
fi
if [[ -z $sdk || ! -d $sdk/build-tools ]]; then
  echo "Android SDK not found: set ANDROID_HOME or sdk.dir in local.properties" >&2
  exit 2
fi
build_tools="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
aapt2="$build_tools/aapt2"
dexdump="$build_tools/dexdump"
apkanalyzer="$sdk/cmdline-tools/latest/bin/apkanalyzer"

# Lines of an expectation list without comments and blank lines.
expected() { sed -e 's/[[:space:]]*#.*$//' -e '/^[[:space:]]*$/d'; }

# Permissions the app requests, with the reason for each.
expected_permissions="$(expected <<'EOF'
android.permission.INTERNET                        # weather, place search, Home Assistant, hosts a template is allowed
android.permission.ACCESS_NETWORK_STATE            # WorkManager: whether a network is available
android.permission.ACCESS_LOCAL_NETWORK            # Android 17: Home Assistant in the local network
android.permission.ACCESS_COARSE_LOCATION          # "use current location" for the weather's place, only on that tap
android.permission.READ_CALENDAR                   # widget.events, asked when a template gets the calendar permission
android.permission.QUERY_ALL_PACKAGES              # app: taps and /app-icon/ for any installed app
android.permission.POST_NOTIFICATIONS              # notification of the live-update service
android.permission.HIDE_OVERLAY_WINDOWS            # hides other apps' overlays over the Home Assistant confirmation
android.permission.REQUEST_INSTALL_PACKAGES        # in-app updates, Android asks before installing
android.permission.FOREGROUND_SERVICE              # live updates while the screen is on
android.permission.FOREGROUND_SERVICE_SPECIAL_USE  # type of that service
android.permission.RECEIVE_BOOT_COMPLETED          # render widgets after a restart (WorkManager as well)
android.permission.WAKE_LOCK                       # WorkManager: finish background work
io.github.hazymorning.ginko.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION  # androidx.core: signature-only guard of receivers registered at runtime
EOF
)"

# Exported components: kind, class, the permission a caller needs, and the intent filters (items
# sorted within a filter, filters sorted). Everything else in the manifest must stay unexported.
expected_exported="$(expected <<'EOF'
activity io.github.hazymorning.ginko.ui.MainActivity permission=- filters=action=android.intent.action.MAIN,category=android.intent.category.LAUNCHER
activity io.github.hazymorning.ginko.widget.ConfigureActivity permission=- filters=action=android.appwidget.action.APPWIDGET_CONFIGURE
receiver io.github.hazymorning.ginko.widget.WidgetProvider permission=- filters=action=android.appwidget.action.APPWIDGET_UPDATE
receiver io.github.hazymorning.ginko.update.SystemEventReceiver permission=- filters=action=android.intent.action.BOOT_COMPLETED,action=android.intent.action.LOCALE_CHANGED,action=android.intent.action.MY_PACKAGE_REPLACED,action=android.intent.action.TIMEZONE_CHANGED,action=android.intent.action.TIME_SET | action=android.intent.action.PACKAGE_FULLY_REMOVED,data.scheme=package
service androidx.work.impl.background.systemjob.SystemJobService permission=android.permission.BIND_JOB_SERVICE filters=-
receiver androidx.work.impl.diagnostics.DiagnosticsReceiver permission=android.permission.DUMP filters=action=androidx.work.diagnostics.REQUEST_DIAGNOSTICS
receiver androidx.profileinstaller.ProfileInstallReceiver permission=android.permission.DUMP filters=action=androidx.profileinstaller.action.BENCHMARK_OPERATION | action=androidx.profileinstaller.action.INSTALL_PROFILE | action=androidx.profileinstaller.action.SAVE_PROFILE | action=androidx.profileinstaller.action.SKIP_FILE
EOF
)"

# The network security config, as decoded below: cleartext for a Home Assistant in the local
# network (the app itself sends the token over plain http only to local addresses), the system's
# and user-installed CAs for Home Assistant with its own CA. No pins, no bundled CAs.
expected_network_config="$(cat <<'EOF'
network-security-config
  base-config cleartextTrafficPermitted=true
    trust-anchors
      certificates src=system
      certificates src=user
EOF
)"

# Backup: templates and widget bindings only; settings (Home Assistant token, place) never.
expected_backup_rules="$(cat <<'EOF'
data-extraction-rules
  cloud-backup disableIfNoEncryptionCapabilities=true
    include domain=file path=templates/
    include domain=file path=datastore/templates.json
    include domain=file path=datastore/widgets.json
  device-transfer
    include domain=file path=templates/
    include domain=file path=datastore/templates.json
    include domain=file path=datastore/widgets.json
EOF
)"

# Hosts of URLs in the APK. The app's own code contacts only the first three, and github.com for
# an update's APK, whose address comes from the release; Home Assistant and the hosts a template
# is allowed are chosen by the user and appear in no file.
expected_hosts="$(expected <<'EOF'
api.open-meteo.com             # weather forecast for the chosen place
geocoding-api.open-meteo.com   # place search by name
api.github.com                 # newest release, at start if allowed and on request
appassets.androidplatform.net  # origin of the widget pages, answered inside the app (WebViewAssetLoader), never on the network
github.com                     # Home Assistant sign-in client id and redirect (never loaded), font source in its license
example.com                    # probe to find the default browser: resolved to an app, never loaded
homeassistant.local            # example address in the settings
www.google.com                 # weather widget: a tap opens the forecast for its place in the browser, as a web search
schemas.android.com            # XML namespace
www.apache.org                 # license texts of libraries
openfontlicense.org            # license text of the bundled font
android.googlesource.com       # toolchain note in native androidx libraries
developer.android.com          # link in a library's error message
issuetracker.google.com        # link in a library's error message
goo.gle                        # link in a library's error message
crbug.com                      # link in a library's error message
youtrack.jetbrains.com         # link in a library's error message
EOF
)"

# Analytics, advertising and crash reporting SDKs: class and package names, endpoints and file
# names, searched case-insensitively. R8 renames most classes of a release build, so the search
# covers class names, strings, the manifest and the names of all files in the APK ("all"), or,
# where library code names the package only to probe for it, all but the strings ("code"):
# OkHttp looks for the TLS provider com.google.android.gms.org.conscrypt by name.
trackers="$(cat <<'EOF'
Firebase|all|com\.google\.firebase|firebase[a-z-]*\.googleapis\.com|firebaseio\.com|app-measurement\.com
Google Analytics|all|com\.google\.android\.gms\.(analytics|measurement)|google-analytics\.com|analytics\.google\.com
AdMob / Google ads|all|com\.google\.android\.gms\.ads|com\.google\.ads\.|com\.google\.android\.ads|admob|doubleclick\.net|googlesyndication\.com|googleadservices\.com
Crashlytics|all|crashlytics
Sentry|all|io\.sentry|sentry\.io
AppsFlyer|all|appsflyer
Adjust|all|com\.adjust\.sdk|app\.adjust\.(com|net|world)
Facebook|all|com\.facebook\.|facebook\.com|fbcdn\.net
Amplitude|all|com\.amplitude|amplitude\.com
Mixpanel|all|mixpanel
Segment|all|com\.segment\.analytics|api\.segment\.io|segment\.com/
Bugsnag|all|bugsnag
OneSignal|all|onesignal
Google Play services|code|com\.google\.android\.gms|play-services-
EOF
)"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
failures=0
fail() {
  printf '  FAIL  %s\n' "$1"
  failures=$((failures + 1))
}
ok() { printf '  ok    %s\n' "$1"; }
note() { printf '        %s\n' "$1"; }
section() { printf '\n== %s\n' "$1"; }

# Decodes `aapt2 dump xmltree` into one line per element ("tag key=value ..."), indented by depth.
read -r -d '' xml_awk <<'AWK' || true
function value_of(text) {
  if (text ~ /^"/) { text = substr(text, 2); sub(/" \(Raw: .*$/, "", text); sub(/"$/, "", text) }
  return text
}
/^ *E: / {
  if (line != "") print line
  indent = match($0, /[^ ]/) - 1
  if (base == "") base = indent
  line = ""
  for (i = 0; i < (indent - base) / 4; i++) line = line "  "
  line = line $2
  next
}
/^ *A: / {
  text = $0; sub(/^ *A: /, "", text)
  split_at = index(text, "=")
  key = substr(text, 1, split_at - 1); sub(/\(0x[0-9a-fA-F]+\)$/, "", key); sub(/^.*:/, "", key)
  line = line " " key "=" value_of(substr(text, split_at + 1))
}
END { if (line != "") print line }
AWK

# Facts of the manifest: "permission NAME", "application KEY=VALUE", "meta NAME=VALUE" and
# "component EXPORTED KIND CLASS permission=P filters=F" (exported as declared; without the
# attribute, components with intent filters count as exported, providers never).
read -r -d '' manifest_awk <<'AWK' || true
function value_of(text) {
  if (text ~ /^"/) { text = substr(text, 2); sub(/" \(Raw: .*$/, "", text); sub(/"$/, "", text) }
  return text
}
function sorted(list, count, separator,    i, j, item, out) {
  for (i = 2; i <= count; i++) {
    item = list[i]
    for (j = i - 1; j >= 1 && list[j] > item; j--) list[j + 1] = list[j]
    list[j + 1] = item
  }
  out = ""
  for (i = 1; i <= count; i++) out = out (i > 1 ? separator : "") list[i]
  return out
}
function end_filter() {
  if (in_filter) filters[++filter_count] = sorted(items, item_count, ",")
  in_filter = 0; item_count = 0
}
function end_element(    exported, all) {
  end_filter()
  if (permission != "") print "permission", permission
  if (meta_name != "") print "meta", meta_name "=" meta_value
  if (kind != "") {
    exported = declared
    if (exported == "") exported = (kind != "provider" && filter_count > 0) ? "true" : "false"
    all = sorted(filters, filter_count, " | ")
    print "component", exported, kind, name, "permission=" (guard == "" ? "-" : guard), "filters=" (all == "" ? "-" : all)
  }
  permission = ""; meta_name = ""; meta_value = ""
  kind = ""; name = ""; declared = ""; guard = ""; filter_count = 0
}
/^ *E: / {
  indent = match($0, /[^ ]/) - 1
  if (base == "") base = indent
  depth = (indent - base) / 4
  path[depth] = $2
  current = depth
  if (depth <= 2) end_element(); else if (depth == 3) end_filter()
  if (depth == 2 && path[1] == "application" && $2 ~ /^(activity|activity-alias|service|receiver|provider)$/) kind = $2
  if (depth == 3 && $2 == "intent-filter" && kind != "") in_filter = 1
  next
}
/^ *A: / {
  text = $0; sub(/^ *A: /, "", text)
  split_at = index(text, "=")
  key = substr(text, 1, split_at - 1); sub(/\(0x[0-9a-fA-F]+\)$/, "", key); sub(/^.*:/, "", key)
  value = value_of(substr(text, split_at + 1))
  if (current == 1 && path[1] ~ /^uses-permission(-sdk-23)?$/) {
    if (key == "name") permission = value
  } else if (current == 1 && path[1] == "application") {
    print "application", key "=" value
  } else if (current == 2 && path[1] == "application" && path[2] == "meta-data") {
    if (key == "name") meta_name = value
    if (key == "value" || key == "resource") meta_value = value
  } else if (current == 2 && kind != "") {
    if (key == "name") name = value
    if (key == "exported") declared = value
    if (key == "permission") guard = value
  } else if (current == 4 && in_filter && path[3] == "intent-filter") {
    if (path[4] == "data") items[++item_count] = "data." key "=" value
    else if (key == "name") items[++item_count] = path[4] "=" value
  }
}
END { end_element() }
AWK

"$aapt2" dump xmltree --file AndroidManifest.xml "$apk" > "$work/manifest.txt"
awk "$manifest_awk" "$work/manifest.txt" > "$work/facts.txt"
"$aapt2" dump resources "$apk" > "$work/resources.txt"
"$aapt2" dump badging "$apk" > "$work/badging.txt" 2> /dev/null

# The file of a resource reference such as @0x7f0e0002, for example res/8G.xml.
resource_file() {
  awk -v id="${1#@}" '
    $1 == "resource" { found = ($2 == id); next }
    found && /\(file\)/ { for (i = 1; i <= NF; i++) if ($i == "(file)") { print $(i + 1); exit } }
  ' "$work/resources.txt"
}
application_attribute() { sed -n "s/^application $1=//p" "$work/facts.txt" | head -1; }

package_line="$(grep -m1 '^package:' "$work/badging.txt" || true)"
echo "privacy-check: $apk"
echo "  sha256  $(sha256sum "$apk" | cut -d' ' -f1)"
echo "  ${package_line:-package: unknown}"
grep -E '^(minSdkVersion|targetSdkVersion):' "$work/badging.txt" | sed 's/^/  /' || true
echo "  tools   $build_tools"

section "Permissions"
sed -n 's/^permission //p' "$work/facts.txt" | sort -u > "$work/permissions.txt"
printf '%s\n' "$expected_permissions" | awk '{ print $1 }' | sort -u > "$work/permissions-expected.txt"
while IFS= read -r permission; do
  if grep -qxF "$permission" "$work/permissions-expected.txt"; then
    ok "$permission"
  else
    fail "$permission (not expected)"
  fi
done < "$work/permissions.txt"
comm -13 "$work/permissions.txt" "$work/permissions-expected.txt" | sed 's/^/        expected but not requested: /'

section "Exported components"
grep '^component true ' "$work/facts.txt" | cut -d' ' -f3- | sort > "$work/exported.txt" || true
printf '%s\n' "$expected_exported" | sort > "$work/exported-expected.txt"
while IFS= read -r component; do
  read -r kind name guard filters <<< "$component"
  if grep -qxF "$component" "$work/exported-expected.txt"; then
    ok "$kind $name ($guard)"
  else
    fail "$kind $name ($guard) (not expected as exported this way)"
  fi
  filters="${filters#filters=}"
  if [[ $filters == "-" ]]; then
    note "no intent filter"
  else
    printf '%s\n' "$filters" | sed 's/ | /\n/g' | sed 's/,/, /g; s/^/        filter: /'
  fi
done < "$work/exported.txt"
comm -13 "$work/exported.txt" "$work/exported-expected.txt" | sed 's/^/        expected but not exported: /'
echo "  not exported: $(grep -c '^component false ' "$work/facts.txt" || true) components"

section "Debuggable"
if grep -q 'application-debuggable' "$work/badging.txt"; then
  fail "the APK is debuggable"
else
  ok "not debuggable (aapt2 dump badging)"
fi
if [[ "$(application_attribute testOnly)" == "true" ]]; then fail "android:testOnly is set"; fi
if [[ -x $apkanalyzer ]]; then
  note "apkanalyzer manifest debuggable: $("$apkanalyzer" manifest debuggable "$apk" 2> /dev/null)"
fi

section "Cleartext traffic and network security config"
note "android:usesCleartextTraffic: $(application_attribute usesCleartextTraffic | grep . || echo 'not set (the network security config decides)')"
network_config="$(application_attribute networkSecurityConfig)"
if [[ -z $network_config ]]; then
  fail "no network security config"
else
  file="$(resource_file "$network_config")"
  "$aapt2" dump xmltree --file "$file" "$apk" | awk "$xml_awk" > "$work/network-config.txt"
  if [[ "$(cat "$work/network-config.txt")" == "$expected_network_config" ]]; then
    ok "network security config ($file) as expected:"
  else
    fail "network security config ($file) differs from the expected one:"
  fi
  sed 's/^/        /' "$work/network-config.txt"
fi

section "Backup"
note "android:allowBackup: $(application_attribute allowBackup | grep . || echo 'not set (Android default: true)')"
note "android:fullBackupContent: $(application_attribute fullBackupContent | grep . || echo 'not set (minSdk 31 uses dataExtractionRules)')"
rules="$(application_attribute dataExtractionRules)"
if [[ -z $rules ]]; then
  fail "no data extraction rules: Android would back up all app data"
else
  file="$(resource_file "$rules")"
  "$aapt2" dump xmltree --file "$file" "$apk" | awk "$xml_awk" > "$work/backup-rules.txt"
  if [[ "$(cat "$work/backup-rules.txt")" == "$expected_backup_rules" ]]; then
    ok "data extraction rules ($file) as expected:"
  else
    fail "data extraction rules ($file) differ from the expected ones:"
  fi
  sed 's/^/        /' "$work/backup-rules.txt"
fi

section "WebView"
if grep -qxF 'meta android.webkit.WebView.MetricsOptOut=true' "$work/facts.txt"; then
  ok "android.webkit.WebView.MetricsOptOut=true (no WebView metrics upload)"
else
  fail "android.webkit.WebView.MetricsOptOut=true is missing"
fi
sed -n 's/^meta //p' "$work/facts.txt" | sed 's/^/        application meta-data: /'

section "Analytics, ads and crash reporting SDKs"
mkdir "$work/dex"
unzip -q -o "$apk" 'classes*.dex' -d "$work/dex"
for dex in "$work"/dex/classes*.dex; do
  "$dexdump" -s "$dex" 2> /dev/null > "$work/dexdump.txt"
  sed -n "s/^  Class descriptor  : 'L\(.*\);'$/\1/p" "$work/dexdump.txt" | tr '/' '.' >> "$work/classes.txt"
  sed -n -e "/^  string\[[0-9]*\] - 'skipped (not printable)'$/d" \
    -e "s/^  string\[[0-9]*\] - '\(.*\)'$/\1/p" "$work/dexdump.txt" >> "$work/strings.txt"
  # Strings dexdump does not print (not all ASCII) still hold readable runs.
  LC_ALL=C grep -aoE '[[:print:]]{6,}' "$dex" >> "$work/runs.txt" || true
done
unzip -Z1 "$apk" > "$work/entries.txt"
cat "$work/classes.txt" "$work/manifest.txt" "$work/entries.txt" > "$work/code.txt"
cat "$work/code.txt" "$work/strings.txt" "$work/runs.txt" > "$work/all.txt"
note "searched: $(wc -l < "$work/classes.txt") class names and $(wc -l < "$work/strings.txt") printable strings of $(find "$work/dex" -name '*.dex' | wc -l) dex file(s) (dexdump),"
note "$(wc -l < "$work/runs.txt") readable byte runs of the dex files, the manifest, $(wc -l < "$work/entries.txt") file names"
while IFS='|' read -r tracker scope pattern; do
  hits="$(LC_ALL=C grep -aoiE "[A-Za-z0-9._/-]*($pattern)[A-Za-z0-9._/-]*" "$work/$scope.txt" | sort -u | head -5 || true)"
  if [[ -z $hits ]]; then
    ok "$tracker: none"
  else
    fail "$tracker found:"
    printf '%s\n' "$hits" | sed 's/^/        /'
  fi
done <<< "$trackers"

section "URLs compiled into the app"
url_pattern="https?://[A-Za-z0-9._~:/?#@!\$&'()*+,;=%-]+"
# Compiled XML as namespace declarations and attribute values, so attribute names do not read as URLs.
xml_text() {
  "$aapt2" dump xmltree --file "$1" "$apk" > "$work/entry.txt" 2> /dev/null || return 1
  grep '^ *N: ' "$work/entry.txt" || true
  awk "$xml_awk" "$work/entry.txt"
}
while IFS= read -r entry; do
  case $entry in
    AndroidManifest.xml | res/*.xml)
      xml_text "$entry" || unzip -p "$apk" "$entry"
      ;;
    resources.arsc)
      "$aapt2" dump strings "$apk"
      ;;
    *)
      unzip -p "$apk" "$entry"
      ;;
  esac | { LC_ALL=C grep -aoE "$url_pattern" || true; } | sed -E "s/[).,;:']+$//" | sort -u |
    awk -v entry="$entry" '{ print $0 "\t" entry }'
done < "$work/entries.txt" > "$work/urls.tsv"
awk -F'\t' '{
  host = $1
  sub(/^[A-Za-z]+:\/\//, "", host); sub(/[\/?#].*$/, "", host); sub(/^.*@/, "", host); sub(/:[0-9]*$/, "", host)
  host = tolower(host)
  if (host !~ /^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$/) host = "-"
  print host "\t" $1 "\t" $2
}' "$work/urls.tsv" | sort -u > "$work/hosts.tsv"
printf '%s\n' "$expected_hosts" | awk '{ print $1 }' | sort -u > "$work/hosts-expected.txt"
note "$(cut -f2 "$work/hosts.tsv" | sort -u | wc -l) distinct URLs in $(cut -f3 "$work/hosts.tsv" | sort -u | wc -l) files"
for host in $(cut -f1 "$work/hosts.tsv" | grep -v '^-$' | sort -u); do
  if grep -qxF "$host" "$work/hosts-expected.txt"; then ok "$host"; else fail "$host (not expected)"; fi
  awk -F'\t' -v host="$host" '$1 == host { files[$2] = files[$2] (files[$2] == "" ? "" : ", ") $3 }
    END { for (url in files) print "        " url "  (" files[url] ")" }' "$work/hosts.tsv" | sort | awk '
    { count++; if (count <= 6) print } END { if (count > 6) print "        ... and " count - 6 " more URLs of this host" }'
done
fragments="$(awk -F'\t' '$1 == "-" { print $2 }' "$work/hosts.tsv" | sort -u | tr '\n' ' ')"
[[ -n $fragments ]] && note "without a host (prefixes and patterns in code): $fragments"

echo
if [[ $failures -eq 0 ]]; then
  echo "Result: OK, nothing unexpected"
else
  echo "Result: $failures unexpected finding(s)"
  exit 1
fi
