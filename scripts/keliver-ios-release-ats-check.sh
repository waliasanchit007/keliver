#!/usr/bin/env bash
#
# keliver-ios-release-ats-check: which Info.plist files a scaffolded iOS host's release build refuses for
# allowing http:// (checkReleaseUrls in its build.gradle, docs/DEVICE_HOST.md).
#
#   scripts/keliver-ios-release-ats-check.sh <host-ios directory> <disposable-parent>
#
# Runs only that Gradle task, once per case: no Xcode build, no simulator. The host's HostConfig.kt must have
# https:// servers, https://bundles.example.com and https://api.example.com/v1; the script writes them and puts the
# file back. keliver-new-ios-host-selftest.sh --build runs this on the host it scaffolded. Also by hand, on the
# host scripts/keliver-ios-template-compile.sh keeps: build/ios-template-compile/0.5-release/demo/host-ios.
# Exit 0: every case as expected; 1: some were not; 2: wrong usage.
set -uo pipefail
H="$(cd "${1:?usage: $0 <host-ios directory> <disposable-parent>}" 2>/dev/null && pwd -P)" || { echo "no such directory: $1" >&2; exit 2; }
mkdir -p "${2:?usage: $0 <host-ios directory> <disposable-parent>}" || exit 2
W="$(mktemp -d "$(cd "$2" && pwd -P)/ats.XXXXXX")" || exit 2
GW="$H/gradlew"; [ -x "$GW" ] || GW="$H/../gradlew"
[ -x "$GW" ] || { echo "no gradlew in $H or above it" >&2; exit 2; }
CONFIG="$(find "$H/src/iosMain" -name HostConfig.kt | head -1)"
[ -f "$CONFIG" ] || { echo "no HostConfig.kt in $H/src/iosMain" >&2; exit 2; }
cp "$CONFIG" "$W/HostConfig.kt.keep"
trap 'cp "$W/HostConfig.kt.keep" "$CONFIG"' EXIT
sed -e 's#^\(internal const val BUNDLE_SERVER: String = \)"[^"]*"#\1"https://bundles.example.com"#' \
  -e 's#^\(internal const val API_BASE_URL: String = \)"[^"]*"#\1"https://api.example.com/v1"#' "$W/HostConfig.kt.keep" > "$CONFIG"
grep -q '"https://bundles.example.com"' "$CONFIG" && grep -q '"https://api.example.com/v1"' "$CONFIG" \
  || { echo "could not write the servers into $CONFIG" >&2; exit 2; }

pass=0; fail=0
# case_ <refused|passes> <text its output must have, or -> <what> <the NSAppTransportSecurity value, or a whole file from <?xml> [gradle flags]
case_() {
  local want="$1" text="$2" what="$3" body="$4" log rc got; shift 4
  log="$W/$((pass + fail)).log"
  case "$body" in
    '<?xml'*|bplist*) printf '%s\n' "$body" > "$W/Info.plist" ;;
    *) { printf '%s\n' '<?xml version="1.0" encoding="UTF-8"?>' \
           '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">' \
           '<plist version="1.0"><dict><key>CFBundleName</key><string>Demo</string>'
         [ -z "$body" ] || printf '<key>NSAppTransportSecurity</key>\n%s\n' "$body"
         printf '</dict></plist>\n'; } > "$W/Info.plist" ;;
  esac
  ( cd "$W" && SRCROOT="$W" INFOPLIST_FILE=Info.plist "$GW" --console=plain -p "$H" "$@" checkReleaseUrls ) > "$log" 2>&1 < /dev/null; rc=$?
  # A build that failed for another reason is neither.
  got=error; [ "$rc" = 0 ] && got=passes
  [ "$rc" != 0 ] && grep -qE 'must not ship App Transport Security exceptions|cannot be checked for App Transport Security' "$log" && got=refused
  if [ "$got" = "$want" ] && { [ "$text" = - ] || grep -qF -- "$text" "$log"; }; then
    printf '  PASS  %s: %s\n' "$want" "$what"; pass=$((pass + 1))
  else
    printf '  FAIL  %s: wanted %s with "%s", got %s (rc=%s), %s: %s\n' "$what" "$want" "$text" "$got" "$rc" "$log" \
      "$(grep -A2 'What went wrong' "$log" | tail -n +2 | tr '\n' ' ')"; fail=$((fail + 1))
  fi
}
# domain <name> [key value-tag]...: an NSExceptionDomains with one domain
domain() {
  local name="$1" keys=''; shift
  while [ $# -gt 1 ]; do keys="$keys<key>$1</key><$2/>"; shift 2; done
  printf '<dict><key>NSExceptionDomains</key><dict><key>%s</key><dict>%s</dict></dict></dict>' "$name" "$keys"
}
HTTP=NSExceptionAllowsInsecureHTTPLoads; SUB=NSIncludesSubdomains
MEDIA="$(domain media.example.org "$HTTP" true)"
ALLOW=-Pkeliver.releaseHttpDomains

case_ passes - "no App Transport Security settings" ''
case_ passes - "an empty dictionary" '<dict/>'
for key in NSAllowsArbitraryLoads NSAllowsLocalNetworking NSAllowsArbitraryLoadsInWebContent; do
  case_ refused "has $key" "$key true" "<dict><key>$key</key><true/></dict>"
done
case_ passes - "every global switch false" \
  '<dict><key>NSAllowsArbitraryLoads</key><false/><key>NSAllowsLocalNetworking</key><false/><key>NSAllowsArbitraryLoadsForMedia</key><false/></dict>'
case_ refused "has NSAllowsArbitraryLoads" "a switch set by a build setting" '<dict><key>NSAllowsArbitraryLoads</key><string>$(ALLOW_HTTP)</string></dict>'
case_ refused "has NSAllowsArbitraryLoads" "a switch given twice, false and true" \
  '<dict><key>NSAllowsArbitraryLoads</key><false/><key>NSAllowsArbitraryLoads</key><true/></dict>'
case_ passes - "a switch's name in a comment only" '<dict><!-- <key>NSAllowsArbitraryLoads</key><true/> --></dict>'
case_ refused "has NSAllowsArbitraryLoads" "a global switch, even with a domain named" '<dict><key>NSAllowsArbitraryLoads</key><true/></dict>' "$ALLOW=media.example.org"
case_ passes - "a domain's exception false" "$(domain media.example.org "$HTTP" false "$SUB" true)"
case_ passes - "a domain with a stricter rule only" "$(domain api.example.com NSRequiresCertificateTransparency true)"
case_ refused "allows http:// to media.example.org. Remove the exception, or" "a domain the host never calls, by default" "$MEDIA"
case_ refused "allows http:// to media.example.org" "the older name of the exception" "$(domain media.example.org NSTemporaryExceptionAllowsInsecureHTTPLoads true)"
case_ passes "warning: this release allows http:// to media.example.org (" "that domain, named, with a warning" "$MEDIA" "$ALLOW=cdn.example.net, Media.Example.org"
case_ refused "allows http:// to media.example.org" "another domain named" "$MEDIA" "$ALLOW=example.org"
case_ refused "allows http:// to media.example.org" "a wildcard named" "$MEDIA" "$ALLOW=*"
case_ refused "it covers api.example.com" "the API's own domain, though named" "$(domain API.example.com. "$HTTP" true)" "$ALLOW=api.example.com"
case_ refused "it covers bundles.example.com" "a parent of the bundle server's domain, with its subdomains, though named" \
  "$(domain example.com "$HTTP" true "$SUB" true)" "$ALLOW=example.com"
case_ passes "allows http:// to example.com (" "that parent without its subdomains, named" "$(domain example.com "$HTTP" true)" "$ALLOW=example.com"
case_ refused "NSAppTransportSecurity is not a dictionary" "settings that are not a dictionary" '<string>$(ATS)</string>'
case_ refused "cannot be checked" "a file that is not XML" 'bplist00'
case_ refused "it declares entities of its own" "a file with its own entities" \
  '<?xml version="1.0"?><!DOCTYPE plist [<!ENTITY k "NSAllowsArbitraryLoads">]><plist version="1.0"><dict/></plist>'

# A device's own key, and what Xcode could change after the check.
plist() { printf '<?xml version="1.0" encoding="UTF-8"?>\n<plist version="1.0"><dict>%s</dict></plist>' "$1"; }
ANY='<dict><key>NSAllowsArbitraryLoads</key><true/></dict>'
case_ refused "has NSAllowsArbitraryLoads" "a device's own settings, NSAppTransportSecurity~iphone" "$(plist "<key>NSAppTransportSecurity~iphone</key>$ANY")"
case_ refused "allows http:// to media.example.org" "a device's own domains and switch" \
  '<dict><key>NSExceptionDomains~ipad</key><dict><key>media.example.org</key><dict><key>NSExceptionAllowsInsecureHTTPLoads~ipad</key><true/></dict></dict></dict>'
export INFOPLIST_PREPROCESS=YES
case_ refused "INFOPLIST_PREPROCESS is on" "a preprocessed Info.plist" ''
export INFOPLIST_PREPROCESS=NO
case_ passes - "the same with INFOPLIST_PREPROCESS = NO" ''
unset INFOPLIST_PREPROCESS
case_ refused "holds loose text, '#include" "an #include at the top" "$(plist '
#include "more.plist"
')"
case_ refused "holds loose text, '#include" "an #include in the settings" '<dict>
#include "more.plist"
</dict>'
case_ refused 'the key $(ATS) is a build setting' "a build setting as a top-level key" "$(plist "<key>\$(ATS)</key>$ANY")"
case_ refused 'the key $(KEY) is a build setting' "a build setting as a key in the settings" '<dict><key>$(KEY)</key><true/></dict>'
case_ refused 'the key ${API_HOST} is a build setting' "a build setting as a domain" "$(domain '${API_HOST}' "$HTTP" false)"

# Weaker TLS, for the host's own servers only.
tls() { printf '<dict><key>NSExceptionDomains</key><dict><key>%s</key><dict><key>NSIncludesSubdomains</key><true/><key>%s</key>%s</dict></dict></dict>' "$1" "$2" "$3"; }
case_ refused "lowers TLS for api.example.com (NSExceptionMinimumTLSVersion)" "TLS 1.0 for the API" "$(tls api.example.com NSExceptionMinimumTLSVersion '<string>TLSv1.0</string>')"
case_ refused "which covers bundles.example.com" "no forward secrecy for a parent of the bundle server's domain" "$(tls example.com NSExceptionRequiresForwardSecrecy '<false/>')"
case_ passes - "TLS 1.3 for the API" "$(tls api.example.com NSExceptionMinimumTLSVersion '<string>TLSv1.3</string>')"
case_ passes - "TLS 1.0 for a domain that is not the host's" "$(tls media.example.org NSExceptionMinimumTLSVersion '<string>TLSv1.0</string>')"

echo "checkReleaseUrls and App Transport Security: $pass passed, $fail failed"
[ "$fail" = 0 ]
