#!/usr/bin/env bash
#
# keliver-freeze-locks — the lock half of the v0.5.0 release step (RELEASING.md, "The 0.5.0 freeze"; docs/MS4_PLAN.md C3,
# design §33.2): set `"frozen": true` in the four group locks and copy the seven locks the wire is committed to to
# keliver-compose-generator/src/test/resources/product-0.5.0/, where OptionalGroupMoveTest and ExtrasLockTest hold every
# later lock to them.
#
#   scripts/keliver-freeze-locks.sh <repo-root>
#
# It changes only files under <repo-root>/keliver-compose-generator. It does NOT reset anything (the extras lock's pre-freeze
# reset, C3a, is a deleted lock and a regeneration, done BEFORE this) and it does not tag, commit or push. Refused: a tree
# where any lock is already frozen or product-0.5.0/ already holds a lock (a frozen lock never unfreezes and the copies are
# never edited). `scripts/keliver-freeze-rehearsal.sh` runs it on a temporary copy, never on a checkout.
set -euo pipefail

ROOT="${1:?usage: $0 <repo-root>}"
GEN="$ROOT/keliver-compose-generator"
DEST="$GEN/src/test/resources/product-0.5.0"
[[ -d "$GEN" && -d "$DEST" ]] || { echo "error: $ROOT has no keliver-compose-generator/ with src/test/resources/product-0.5.0/" >&2; exit 1; }

FROZEN_GROUPS=(core coil material3-pickers material3-overlays) # have a `frozen` flag
APPEND_ONLY=(root values core-extras)                           # checked append-only, no flag

for g in "${FROZEN_GROUPS[@]}" "${APPEND_ONLY[@]}"; do
  [[ -f "$GEN/$g.lock.json" ]] || { echo "error: $GEN/$g.lock.json is missing" >&2; exit 1; }
done
for g in "${FROZEN_GROUPS[@]}"; do
  if grep -q '"frozen": *true' "$GEN/$g.lock.json"; then echo "error: $g.lock.json is already frozen" >&2; exit 1; fi
done
if compgen -G "$DEST/*.lock.json" > /dev/null; then echo "error: $DEST already holds locks (they are never edited)" >&2; exit 1; fi

for g in "${FROZEN_GROUPS[@]}"; do
  f="$GEN/$g.lock.json"
  # `frozen` is the last field the generator writes: the same text a regeneration of a frozen lock produces.
  awk '{ l[NR] = $0 } END { for (i = 1; i < NR; i++) print (i == NR - 1 ? l[i] "," : l[i]); print "  \"frozen\": true"; print l[NR] }' "$f" > "$f.tmp"
  mv "$f.tmp" "$f"
  grep -q '^  "frozen": true$' "$f" || { echo "error: could not set frozen in $f" >&2; exit 1; }
done
for g in "${FROZEN_GROUPS[@]}" "${APPEND_ONLY[@]}"; do cp "$GEN/$g.lock.json" "$DEST/$g.lock.json"; done
for g in "${FROZEN_GROUPS[@]}" "${APPEND_ONLY[@]}"; do cmp -s "$GEN/$g.lock.json" "$DEST/$g.lock.json" || { echo "error: the copy of $g.lock.json differs" >&2; exit 1; }; done
echo "frozen: ${FROZEN_GROUPS[*]}"
echo "copied to src/test/resources/product-0.5.0/: ${FROZEN_GROUPS[*]} ${APPEND_ONLY[*]}"
