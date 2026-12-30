#!/usr/bin/env bash
#
# keliver-freeze-rehearsal — performs the 0.5.0 freeze on a TEMPORARY COPY of this checkout and shows that the guards then
# really check something (docs/MS4_PLAN.md C3 and C3a; design §33.1 "At the freeze", §33.2; RELEASING.md, "The 0.5.0 freeze").
# Nothing frozen is ever written to the checkout, committed or pushed: the script copies the tracked files to a fresh
# directory, works there, and refuses to run on the checkout itself (or on any directory that is not a fresh, empty one).
#
#   scripts/keliver-freeze-rehearsal.sh [--work <new-or-empty-dir>] [--keep] [--evidence <dir>] [--skip-regenerate]
#
# Steps, all in the copy:
#   1. C3a, the extras' reset: delete core-extras.lock.json and regenerate (generateComposeApi, a Gradle call of its own);
#      it must come back at level 1 with every `since` 1, and scripts/keliver-lock-levels-check.py must pass it as "a pre-freeze reset".
#   2. The freeze: scripts/keliver-freeze-locks.sh (the real release step's lock half), then regenerate again: every lock must
#      come back byte-identical to its copy, and checkComposeApi must be green on the frozen locks.
#   3. The guards on the good freeze: OptionalGroupMoveTest and ExtrasLockTest pass, and the test output shows all seven copies
#      were compared (a guard that compares nothing is not a pass).
#   4. Broken freezes, one at a time, each restored afterwards: the guard that must catch it is run and must FAIL, with the
#      message that names the break (a failure for another reason does not count). A broken freeze that passes is a FAIL here.
# The evidence (the Gradle logs) is written under the work directory (<work>/evidence) unless --evidence names another
# directory outside the checkout; the copy is deleted at the end (unless --keep), the evidence stays. Every refusal (the
# checkout, a directory inside it or around it, a non-empty work directory, evidence inside the checkout) comes BEFORE anything
# is created: scripts/keliver-freeze-rehearsal-selftest.sh shows it.
# Exit 0 only if every step and every broken freeze behaved. The Gradle calls use the copy's ./gradlew (JAVA_HOME 17), so run it
# through the machine's usual wrapper (agents: scripts/ via script.sh). No size run, no device, no network beyond Gradle's own.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
WORK=""; KEEP=0; EVIDENCE=""; REGEN=1 # evidence: <work>/evidence unless --evidence says otherwise
while [[ $# -gt 0 ]]; do
  case "$1" in
    --work) WORK="${2:?--work needs a directory}"; shift 2 ;;
    --keep) KEEP=1; shift ;;
    --evidence) EVIDENCE="${2:?--evidence needs a directory}"; shift 2 ;;
    --skip-regenerate) REGEN=0; shift ;; # tests of this script only: skip steps 1-2's Gradle regeneration
    -h|--help) sed -n '2,25p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) echo "error: unknown argument $1" >&2; exit 2 ;;
  esac
done

MARK=".keliver-freeze-rehearsal-copy"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
step(){ echo; echo "== $1"; }

# --- the refusal: never the checkout, never a non-empty directory, never a copy of a copy ---------------------------------
[[ -e "$ROOT/$MARK" ]] && { echo "error: $ROOT is itself a rehearsal copy; run the script from a real checkout" >&2; exit 2; }
# Every refusal comes BEFORE anything is created: the paths are resolved without making them (the nearest existing ancestor
# is resolved, the rest is appended), so a refused run leaves nothing behind, not even an empty directory.
resolve(){ # <path> -> absolute, symlink-free path of a path that may not exist yet
  local p="$1" rest="" d
  [[ "$p" == /* ]] || p="$PWD/$p"
  while [[ ! -e "$p" ]]; do rest="/$(basename "$p")$rest"; d="$(dirname "$p")"; [[ "$d" == "$p" ]] && break; p="$d"; done
  if [[ -d "$p" ]]; then echo "$(cd "$p" && pwd -P)$rest"; else echo "$(cd "$(dirname "$p")" && pwd -P)/$(basename "$p")$rest"; fi
}
inside_checkout(){ case "$1/" in "$ROOT"/*) return 0 ;; esac; return 1; }
if [[ -z "$WORK" ]]; then
  # a fresh temporary directory is made by the system, outside any checkout; refused below if TMPDIR is inside this one
  tmpbase="$(resolve "${TMPDIR:-/tmp}")"
  inside_checkout "$tmpbase" && { echo "error: TMPDIR ($tmpbase) is inside the checkout; give --work a directory outside it" >&2; exit 2; }
else
  WORK="$(resolve "$WORK")"
  inside_checkout "$WORK" && { echo "error: refusing to run on the checkout itself or inside it ($WORK is under $ROOT)" >&2; exit 2; }
  case "$ROOT/" in
    "$WORK"/*) echo "error: refusing to run on the checkout itself or around it ($WORK contains $ROOT)" >&2; exit 2 ;;
  esac
  [[ ! -e "$WORK" || ( -d "$WORK" && -z "$(ls -A "$WORK")" ) ]] || { echo "error: $WORK is not an empty directory; the rehearsal needs a fresh directory" >&2; exit 2; }
fi
if [[ -n "$EVIDENCE" ]]; then
  EVIDENCE="$(resolve "$EVIDENCE")"
  inside_checkout "$EVIDENCE" && { echo "error: refusing to write evidence inside the checkout ($EVIDENCE is under $ROOT)" >&2; exit 2; }
  [[ ! -e "$EVIDENCE" || -d "$EVIDENCE" ]] || { echo "error: --evidence $EVIDENCE exists and is not a directory" >&2; exit 2; }
fi
# --- from here on the script may create things ---
if [[ -z "$WORK" ]]; then
  WORK="$(mktemp -d "${TMPDIR:-/tmp}/keliver-freeze-rehearsal-XXXXXX")" || exit 2
  WORK="$(cd "$WORK" && pwd -P)"
else
  mkdir -p "$WORK" || exit 2
fi
[[ -n "$EVIDENCE" ]] || EVIDENCE="$WORK/evidence"
mkdir -p "$EVIDENCE" || exit 2
W="$WORK/copy"; mkdir -p "$W"

# Every mutating helper calls this first: a path that is the checkout, or has no marker, is never touched.
assert_copy(){
  [[ "$W" != "$ROOT" && -f "$W/$MARK" && "$(cd "$W" && pwd -P)" != "$ROOT" ]] || { echo "error: $W is not the rehearsal copy; refusing" >&2; exit 2; }
}

# The copy goes (unless --keep); the evidence stays where it was written (under the work directory by default).
cleanup(){ if [[ $KEEP -eq 0 ]]; then rm -rf "$W" "$WORK/extras-before-reset.json"; else echo "kept: $WORK"; fi; echo "evidence: $EVIDENCE"; }
trap cleanup EXIT

GEN="keliver-compose-generator"
LOCKS_DIR="$GEN/src/test/resources/product-0.5.0"
gradle(){ ( cd "$W" && ./gradlew --console=plain "$@" ); }
git_w(){ git -C "$W" -c user.email=rehearsal@example.invalid -c user.name=rehearsal -c commit.gpgsign=false "$@"; }

step "copying the tracked files of $ROOT (working tree, no build outputs) to $W"
( cd "$ROOT" && git ls-files -z | tar --null -T - -cf - ) | ( cd "$W" && tar -xf - ) || { echo "error: copy failed" >&2; exit 2; }
: > "$W/$MARK"
[[ -d "$W/$GEN" ]] || { echo "error: the copy has no $GEN" >&2; exit 2; }
assert_copy
# A throwaway repository that tracks only the locks: its commits are the BASE (before the reset) and FROZEN (after the
# freeze) that scripts/keliver-lock-levels-check.py compares against. It lives in the copy and is deleted with it.
git_w init -q
LOCK_PATHS=()
while IFS= read -r p; do LOCK_PATHS+=("$p"); done < <(cd "$W" && ls "$GEN"/*.lock.json)
LOCK_PATHS+=("$LOCKS_DIR")
RELEASED=keliver-compose-core-composeui/src/jvmTest/resources/released   # F3a: the released wire strings
LOCK_PATHS+=("$RELEASED")
git_w add -f -- ${LOCK_PATHS[@]+"${LOCK_PATHS[@]}"} 2>/dev/null
git_w commit -q -m base --allow-empty || exit 2
BASE="$(git_w rev-parse HEAD)"
ok "copy made; the checkout's locks are the BASE commit $BASE (never committed anywhere else)"
EXTRAS_LEVEL_BEFORE="$(grep -m1 '^  "level":' "$W/$GEN/core-extras.lock.json" | tr -dc '0-9')"
echo "  the extras lock is at level $EXTRAS_LEVEL_BEFORE before the reset"

levels(){ ( cd "$W" && python3 -I scripts/keliver-lock-levels-check.py --base "$1" --dir "$GEN" ); }

# --- step 1: C3a, the extras' reset ---------------------------------------------------------------------------------------
# What C3a asks of the extras lock: level 1 and every `since` 1 (a regenerated lock), so a bundle carrying `extras@N` of the
# old numbering is on the reset list. The check itself is reused below on a lock that was NOT reset, to show it refuses.
extras_is_reset(){ # <extras lock file>
  local f="$1" level sinces
  level="$(grep -m1 '^  "level":' "$f" | tr -dc '0-9')"
  sinces="$(grep -o '"since": [0-9]*' "$f" | sort -u | tr '\n' ' ')"
  [[ "$level" == "1" && "$sinces" == '"since": 1 ' ]] || { echo "the extras lock is at level $level with ${sinces:-no since}: not reset"; return 1; }
}

step "1. C3a: reset the extras lock (delete, regenerate), then check it came back at level 1"
assert_copy
cp "$W/$GEN/core-extras.lock.json" "$WORK/extras-before-reset.json"
rm -f "$W/$GEN/core-extras.lock.json"
if [[ $REGEN -eq 1 ]]; then
  gradle generateComposeApi > "$EVIDENCE/1-regenerate-after-reset.log" 2>&1 && ok "generateComposeApi after the reset (log: 1-regenerate-after-reset.log)" || { bad "generateComposeApi after the reset failed (see $EVIDENCE/1-regenerate-after-reset.log)"; tail -20 "$EVIDENCE/1-regenerate-after-reset.log"; exit 1; }
else
  echo "  (--skip-regenerate: the extras lock is replaced by a level-1 lock written by hand; for this script's own tests only)"
  sed -e 's/"level": [0-9]*,/"level": 1,/' -e 's/"since": [0-9]*/"since": 1/' "$WORK/extras-before-reset.json" > "$W/$GEN/core-extras.lock.json"
fi
msg="$(extras_is_reset "$W/$GEN/core-extras.lock.json")" && ok "the regenerated extras lock is at level 1, every since 1" || { bad "$msg"; exit 1; }
out="$(levels "$BASE" 2>&1)"; rc=$?
[[ $rc -eq 0 ]] && ok "scripts/keliver-lock-levels-check.py passes the lowered level as a pre-freeze reset (base level $EXTRAS_LEVEL_BEFORE)" || { bad "the levels check refused the reset: $out"; exit 1; }
# The reset check refuses a lock that was not reset (the original, level $EXTRAS_LEVEL_BEFORE).
if [[ "$EXTRAS_LEVEL_BEFORE" != "1" ]]; then
  msg="$(extras_is_reset "$WORK/extras-before-reset.json")" && bad "BROKEN FREEZE not caught: a level NOT reset (extras at $EXTRAS_LEVEL_BEFORE) passed the reset check" || ok "BROKEN FREEZE caught: a level not reset: $msg"
fi

# --- step 2: the freeze --------------------------------------------------------------------------------------------------
step "2. the freeze: scripts/keliver-freeze-locks.sh, then regenerate and check"
assert_copy
bash "$W/scripts/keliver-freeze-locks.sh" "$W" > "$EVIDENCE/2-freeze.log" 2>&1 && ok "$(tr '\n' ';' < "$EVIDENCE/2-freeze.log")" || { bad "the freeze helper failed: $(cat "$EVIDENCE/2-freeze.log")"; exit 1; }
SEVEN=(core coil material3-pickers material3-overlays root values core-extras)
if [[ $REGEN -eq 1 ]]; then
  gradle generateComposeApi > "$EVIDENCE/2-regenerate-frozen.log" 2>&1 && ok "generateComposeApi on the frozen locks" || { bad "generateComposeApi on the frozen locks failed (see $EVIDENCE/2-regenerate-frozen.log)"; tail -20 "$EVIDENCE/2-regenerate-frozen.log"; exit 1; }
  same=1; for g in "${SEVEN[@]}"; do cmp -s "$W/$GEN/$g.lock.json" "$W/$LOCKS_DIR/$g.lock.json" || { bad "regeneration changed $g.lock.json against its frozen copy"; same=0; }; done
  [[ $same -eq 1 ]] && ok "regeneration reproduced all seven locks byte for byte (the frozen flag included)"
  gradle checkComposeApi > "$EVIDENCE/2-checkComposeApi-frozen.log" 2>&1 && ok "checkComposeApi on the frozen locks" || { bad "checkComposeApi failed on the frozen locks (see $EVIDENCE/2-checkComposeApi-frozen.log)"; tail -20 "$EVIDENCE/2-checkComposeApi-frozen.log"; }
fi
cp "$W/$RELEASED/released-strings.jsonl" "$W/$RELEASED/released-strings-0.5.0.jsonl"   # F3a
git_w add -f -- ${LOCK_PATHS[@]+"${LOCK_PATHS[@]}"}; git_w commit -q -m frozen || exit 2
FROZEN="$(git_w rev-parse HEAD)"
out="$(levels "$BASE" 2>&1)"; rc=$?
[[ $rc -eq 0 ]] && ok "the levels check passes BASE -> frozen (the reset and the flags only)" || bad "the levels check refused the frozen tree against BASE: $out"
out="$(levels "$FROZEN" 2>&1)"; rc=$?
[[ $rc -eq 0 ]] && ok "the levels check passes FROZEN -> FROZEN" || bad "the levels check refused an unchanged frozen tree: $out"

# --- step 3/4: the guards -------------------------------------------------------------------------------------------------
# `--rerun`: the tests read the locks through File(), which Gradle does not track as inputs; without it a broken lock would be UP-TO-DATE.
run_tests(){ # <log>
  gradle :keliver-compose-generator:test --tests '*OptionalGroupMoveTest' --tests '*ExtrasLockTest' --rerun --no-build-cache > "$1" 2>&1
}
restore(){ assert_copy; git_w checkout -q "$FROZEN" -- ${LOCK_PATHS[@]+"${LOCK_PATHS[@]}"}; }
first_edit(){ # <file> <awk pattern with one capture-free regex> <awk replacement program>; edits the first match only
  local f="$W/$1"; assert_copy
  awk -v pat="$2" 'BEGIN{done=0} { if (!done && $0 ~ pat) { done=1; '"$3"' } print }' "$f" > "$f.tmp" && mv "$f.tmp" "$f"
  ! cmp -s "$f" <(git_w show "$FROZEN:$1") || { echo "error: the mutation of $1 changed nothing" >&2; exit 2; }
}

step "3. the guards on the good freeze"
run_tests "$EVIDENCE/3-guards-good.log" && ok "OptionalGroupMoveTest and ExtrasLockTest pass on the frozen tree" || { bad "the guards failed on the good freeze (see $EVIDENCE/3-guards-good.log)"; tail -30 "$EVIDENCE/3-guards-good.log"; }
XML="$W/$GEN/build/test-results/test/TEST-dev.keliver.compose.generator.OptionalGroupMoveTest.xml"
seen="$(grep -o 'product-0.5.0 frozen fixtures: \[[^]]*\]' "$XML" 2>/dev/null | head -1)"
n=0; for g in "${SEVEN[@]}"; do [[ "$seen" == *"$g.lock.json"* ]] && n=$((n + 1)); done
[[ $n -eq 7 ]] && ok "non-vacuous: OptionalGroupMoveTest compared all seven copies ($seen)" || bad "OptionalGroupMoveTest saw $n of the seven copies: ${seen:-no fixtures line}"
XMLX="$W/$GEN/build/test-results/test/TEST-dev.keliver.compose.generator.ExtrasLockTest.xml"
grep -q 'extras lock compared with its frozen copy' "$XMLX" 2>/dev/null && ok "non-vacuous: ExtrasLockTest compared the extras lock with its frozen copy" || bad "ExtrasLockTest did not report comparing the extras lock with its copy"

step "4. broken freezes: each must make its guard FAIL, with the message that names it"
broken(){ # <name> <guard: tests|levels:<base>> <needle> <mutation function>
  local name="$1" guard="$2" needle="$3" mutate="$4" log rc
  log="$EVIDENCE/4-$(echo "$name" | tr ' /' '--' | tr -cd 'A-Za-z0-9._-').log"
  assert_copy; "$mutate"
  case "$guard" in
    tests) run_tests "$log"; rc=$? ;;
    levels:*) levels "${guard#levels:}" > "$log" 2>&1; rc=$? ;;
  esac
  restore
  if [[ $rc -eq 0 ]]; then bad "NOT CAUGHT: $name (the guard '$guard' passed on a broken freeze)"
  elif grep -qF -- "$needle" "$log"; then ok "caught: $name  [$guard: \"$needle\"]"
  else bad "$name: the guard failed, but not with \"$needle\" (see $log)"; fi
}
m_tag_moved(){ first_edit "$GEN/core.lock.json" '"tag": [0-9]+' 'sub(/"tag": [0-9]+/, "\"tag\": 9999")'; }
m_root_tag_moved(){ first_edit "$GEN/root.lock.json" '"tag": [0-9]+' 'sub(/"tag": [0-9]+/, "\"tag\": 9999")'; }
m_wire_name(){
  local f="$W/$GEN/core.lock.json"; assert_copy
  awk '{ if (prev ~ /"wire": \{/ && !done) { sub(/"[A-Za-z0-9_.]+":/, "\"renamed_wire\":"); done = 1 } print; prev = $0 }' "$f" > "$f.tmp" && mv "$f.tmp" "$f"
}
m_entry_name(){ first_edit "$GEN/core.lock.json" '"name": "Gen[A-Za-z0-9]*"' 'sub(/"name": "Gen/, "\"name\": \"Renamed")'; }
# The maintainer copied the extras lock BEFORE resetting it (the copy holds the old numbering, the tree the reset one).
m_extras_copied_before_reset(){ assert_copy; cp "$WORK/extras-before-reset.json" "$W/$LOCKS_DIR/core-extras.lock.json"; }
m_group_level(){ first_edit "$GEN/core.lock.json" '^  "level": [0-9]+' 'sub(/[0-9]+/, "1")'; }
m_values_not_copied(){ rm -f "$W/$LOCKS_DIR/values.lock.json"; }
m_extras_not_copied(){ rm -f "$W/$LOCKS_DIR/core-extras.lock.json"; }
m_none_copied(){ rm -f "$W/$LOCKS_DIR"/*.lock.json; }
m_not_frozen(){ grep -v '"frozen": true' "$W/$GEN/coil.lock.json" | awk '{l[NR]=$0} END{for(i=1;i<=NR;i++){ if(i==NR-1) sub(/,$/,"",l[i]); print l[i]}}' > "$W/$GEN/coil.lock.json.tmp" && mv "$W/$GEN/coil.lock.json.tmp" "$W/$GEN/coil.lock.json"; }
m_copy_not_frozen(){ grep -v '"frozen": true' "$W/$LOCKS_DIR/material3-pickers.lock.json" | awk '{l[NR]=$0} END{for(i=1;i<=NR;i++){ if(i==NR-1) sub(/,$/,"",l[i]); print l[i]}}' > "$W/$LOCKS_DIR/m.tmp" && mv "$W/$LOCKS_DIR/m.tmp" "$W/$LOCKS_DIR/material3-pickers.lock.json"; }

m_nothing(){ :; }
m_string_changed(){ first_edit "$RELEASED/released-strings.jsonl" '"wire":"' 'sub(/"wire":"/, "\"wire\":\" ")'; }
m_strings_copy_short(){ assert_copy; head -n 1 "$W/$RELEASED/released-strings.jsonl" > "$W/$RELEASED/released-strings-0.5.0.jsonl"; }
# The extras lock has no frozen flag: after the freeze a delete-and-regenerate (level 1, every since 1) matches the copy's
# numbering, and the levels check is the only guard that refuses it once the lock had reached level 2 or more. The BASE of this
# case is a post-freeze main whose extras lock is at level 2 (the copy in the tree); the head is the reset one.
first_edit "$GEN/core-extras.lock.json" '^  "level": [0-9]+' 'sub(/[0-9]+/, "2")'
git_w add -f -- ${LOCK_PATHS[@]+"${LOCK_PATHS[@]}"}; git_w commit -q -m extras-level-2 || exit 2
EXTRAS_AT_2="$(git_w rev-parse HEAD)"
restore

broken "a tag moved (core.lock.json)"                    tests "core.lock.json: the checked-in lock no longer holds the frozen one" m_tag_moved
broken "a dependency tag moved (root.lock.json)"          tests "root.lock.json: the checked-in lock no longer holds the frozen one" m_root_tag_moved
broken "an entry's generated name changed"                tests "changed its tag or name"                                           m_entry_name
broken "a wire name changed (a parameter no longer sent)" tests "stopped sending a parameter"                                       m_wire_name
broken "the extras copied BEFORE their reset"             tests "the extras lock's level went from"                                 m_extras_copied_before_reset
broken "a group level lowered after the freeze"           levels:"$FROZEN" "a frozen lock is never reset"                            m_group_level
broken "values.lock.json not copied"                      tests "the freeze copied only"                                            m_values_not_copied
broken "core-extras.lock.json not copied"                 tests "the freeze copied only"                                            m_extras_not_copied
broken "no lock copied at all (flags set)"                tests "the freeze copied only"                                            m_none_copied
broken "a group lock not frozen (coil)"                   tests "the freeze set \"frozen\": true in only"                          m_not_frozen
broken "a copy not frozen (pickers)"                      tests "is not marked frozen"                                              m_copy_not_frozen
broken "the extras reset again after the freeze (level 2 -> 1)" levels:"$EXTRAS_AT_2" "the base already holds the frozen copy" m_nothing
broken "a released string changed after the freeze"      levels:"$FROZEN" "released strings changed or removed"                m_string_changed
broken "the strings' copy is short at the freeze"         levels:"$BASE"   "a new copy must hold every line"                    m_strings_copy_short

step "result"
echo "  evidence: $EVIDENCE"
echo "  $pass passed, $fail failed"
[[ $fail -eq 0 ]]
