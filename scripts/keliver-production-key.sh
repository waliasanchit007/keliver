#!/usr/bin/env bash
#
# keliver-production-key.sh: SOURCED (never run) by keliver-new-production-host.sh and
# keliver-new-ios-host.sh: which key the host's release build trusts, and which its debug builds.
# It uses the scaffolder's variables (KEY_FILE, REAL_KEY, KEY_HEX, STORE, STORE_PUB, RESOLVE_WHY,
# PRODUCTION_KEY) and its fail().

# <file>: the key in it, lower case, without white space; nothing when it cannot be read.
keliver_key_of() {
  if [ -f "$1" ] && [ -r "$1" ]; then tr -d '[:space:]' < "$1" | tr 'A-F' 'a-f'; fi
}

# No store resolves: nothing here says whose key the release build is about to trust.
keliver_key_unchecked() {
  echo "note: it could NOT be checked whether $KEY_FILE is this app's DEVELOPMENT key ($RESOLVE_WHY)." >&2
  echo "      A release build that trusts that one runs every bundle a development portal signs: before you release," >&2
  echo "      compare it with keys/ed25519.pub in the portal store of the machine that develops this app." >&2
}

# --production-key: checks KEY_HEX (already 64 hex digits) and sets DEBUG_KEY_HEX to the store's
# PUBLIC key, or to nothing when no store resolves. A private key is compared, never printed.
keliver_check_production_key() {
  local priv
  KEY_HEX="$(keliver_key_of "$KEY_FILE")"
  DEBUG_KEY_HEX=""
  for priv in "$(dirname "$KEY_FILE")/ed25519.priv" "$(dirname "$REAL_KEY")/ed25519.priv" "${STORE:-/nonexistent}/keys/ed25519.priv"; do
    [ "$KEY_HEX" != "$(keliver_key_of "$priv")" ] \
      || fail "refusing a private key ($KEY_FILE holds the same key as $priv); the host needs the PUBLIC key."
  done
  if [ -n "$STORE_PUB" ]; then
    DEBUG_KEY_HEX="$(keliver_key_of "$STORE_PUB")"
    [[ "$DEBUG_KEY_HEX" =~ ^[0-9a-f]{64}$ ]] \
      || fail "this app's development key ($STORE_PUB) is not a 64-hex-digit Ed25519 public key."
    [ "$KEY_HEX" != "$DEBUG_KEY_HEX" ] \
      || fail "$KEY_FILE is this app's DEVELOPMENT key ($STORE_PUB), not a production key of its own. Make one with keliver-publish --new-signing-key <dir>, and pass <dir>/ed25519.pub."
  else
    echo "note: no development key was written ($RESOLVE_WHY): debug builds trust the production key too." >&2
    keliver_key_unchecked
  fi
  echo "note: a private key looks exactly like a public one; make sure $KEY_FILE is the ed25519.pub." >&2
}

# In the summary, after the key the host trusts.
keliver_key_report() {
  $PRODUCTION_KEY || return 0
  [ -z "$DEBUG_KEY_HEX" ] || echo "  debug builds     trust ${DEBUG_KEY_HEX:0:8}… instead: this app's development key ($STORE_PUB)"
  echo "                   the RELEASE build does not run the bundles your development portal signs: publish its bundles with the production key"
}

# The first next step: a production key, or how to publish with the one given.
keliver_key_next_step() {
  if $PRODUCTION_KEY; then
    echo "  bundles for the release build: KELIVER_SIGNING_KEY_FILE=<the production ed25519.priv> keliver-publish"
    echo "    (PORTAL_ADOPTER_GUIDE.md, \"Publish from CI to a static server\")"
  else
    echo "  before you release, a production key of its own: keliver-publish --new-signing-key <dir>, then scaffold the host with"
    echo "    --production-key <dir>/ed25519.pub (or change this one: DEVICE_HOST.md, \"Give production a key of its own\")"
  fi
}

# A host whose release build trusts the development key, said once, after it was written.
keliver_key_warning() {
  if ! $PRODUCTION_KEY && [ -n "$STORE_PUB" ]; then
    echo "warning: the RELEASE build of this host trusts this app's DEVELOPMENT key ($STORE_PUB), so it would run every bundle a development portal signs. Give a host you release a key of its own (--production-key)." >&2
  fi
}
