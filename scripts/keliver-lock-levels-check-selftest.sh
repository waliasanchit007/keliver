#!/usr/bin/env bash
#
# keliver-lock-levels-check-selftest — scripts/keliver-lock-levels-check.py on a throwaway git repository:
# a base commit with a product lock and an extras lock, and heads that add at the next level (pass), at the
# base's level (the U69 case: two pull requests both wrote it), a member and a wire field at the base's level,
# change a level, reset the lock (pass), and add a lock the base lacks (pass). Shell and python3 only.
#
#   scripts/keliver-lock-levels-check-selftest.sh <disposable-parent>
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent>}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-lock-levels-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
has(){ grep -qF -- "$2" <<< "$1" && ok "$3" || bad "$3 (missing: $2)"; }
lacks(){ grep -qF -- "$2" <<< "$1" && bad "$3 (found: $2)" || ok "$3"; }

R="$RUN/repo"; mkdir -p "$R/keliver-compose-generator"
git -C "$R" init -q
git -C "$R" config user.email t@example.invalid; git -C "$R" config user.name t
git -C "$R" config commit.gpgsign false

# The base: level 2 on both. The product lock has an entry at 1 and one at 2 (with a wire field each); the
# extras lock has an extra at 1 with a member at 2.
PRODUCT_BASE='{"group":"core","level":2,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":2,"wire":{"y":2}}}}'
EXTRAS_BASE='{"group":"core-extras","level":2,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1},"property:b":{"name":"b","type":"kotlin.Int","since":2}}}}}'
put(){ printf '%s\n' "$2" > "$R/keliver-compose-generator/$1.lock.json"; }
put core "$PRODUCT_BASE"; put core-extras "$EXTRAS_BASE"
git -C "$R" add -A; git -C "$R" commit -q -m base
BASE="$(git -C "$R" rev-parse HEAD)"

run(){ (cd "$R" && python3 -I "$ROOT/scripts/keliver-lock-levels-check.py" --base "$BASE" 2>&1); }

# 1. Unchanged heads pass.
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "unchanged locks pass" || bad "unchanged locks pass (rc=$rc: $out)"

# 2. A new product entry at the NEXT level (3) passes.
put core '{"group":"core","level":3,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":2,"wire":{"y":2}},"C":{"tag":3,"since":3,"wire":{"z":3}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "a new entry at the next level passes" || bad "a new entry at the next level passes (rc=$rc: $out)"

# 3. U69: a new product entry at the base's level (2): two pull requests wrote the same level.
put core '{"group":"core","level":2,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":2,"wire":{"y":2}},"C":{"tag":3,"since":2,"wire":{"z":2}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a new entry at the base's level is refused" || bad "a new entry at the base's level is refused (rc=$rc)"
has "$out" "core.lock.json: widgets/C/since is new at level 2, but the base is already at level 2" "it names the entry"
has "$out" "U69" "it names the bug"

# 4. A new wire field of an existing entry at the base's level.
put core '{"group":"core","level":2,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1,"w":2}},"B":{"tag":2,"since":2,"wire":{"y":2}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a new wire field at the base's level is refused" || bad "a new wire field at the base's level is refused (rc=$rc)"
has "$out" "widgets/A/wire/w is new at level 2" "it names the wire field"

# 5. A changed level on an existing entry.
put core '{"group":"core","level":3,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":3,"wire":{"y":2}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a changed since is refused" || bad "a changed since is refused (rc=$rc)"
has "$out" "widgets/B/since changed from level 2 to 3" "it names the change"
put core "$PRODUCT_BASE"

# 6. The extras lock: a new member at the base's level is refused, at the next level passes.
put core-extras '{"group":"core-extras","level":2,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1},"property:b":{"name":"b","type":"kotlin.Int","since":2},"property:c":{"name":"c","type":"kotlin.Int","since":2}}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "an extras member at the base's level is refused" || bad "an extras member at the base's level is refused (rc=$rc)"
has "$out" "core-extras.lock.json: modifiers/500/members/property:c/since is new at level 2" "it names the member"
lacks "$out" "REFUSED keliver-compose-generator/core.lock.json" "the unchanged product lock is not refused"
put core-extras '{"group":"core-extras","level":3,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1},"property:b":{"name":"b","type":"kotlin.Int","since":2},"property:c":{"name":"c","type":"kotlin.Int","since":3}}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "an extras member at the next level passes" || bad "an extras member at the next level passes (rc=$rc: $out)"

# 7. A pre-freeze reset (the lock regenerated at level 1) is reported and passed.
put core-extras '{"group":"core-extras","level":1,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1}}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "a reset passes" || bad "a reset passes (rc=$rc: $out)"
has "$out" "a pre-freeze reset (level 1, every \`since\` 1), passed" "and says so"
put core-extras "$EXTRAS_BASE"

# 7b. A lower level that is not a clean level-1 regeneration is refused: level 1 with a `since` above 1, and
# a lowered level that is not 1 (level 2 against a base at 3 is not a reset either).
put core-extras '{"group":"core-extras","level":1,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":2}}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a lower level with a since above 1 is refused" || bad "a lower level with a since above 1 is refused (rc=$rc: $out)"
has "$out" "is not a reset (modifiers/500/members/property:a/since is at level 2)" "it names the stamp"
put core-extras "$EXTRAS_BASE"
put core '{"group":"core","level":3,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":2,"wire":{"y":2}},"C":{"tag":3,"since":3,"wire":{"z":3}}}}'
git -C "$R" add -A; git -C "$R" commit -q -m level3
BASE="$(git -C "$R" rev-parse HEAD)"
put core "$PRODUCT_BASE"
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a lower level that is not 1 is refused" || bad "a lower level that is not 1 is refused (rc=$rc: $out)"
has "$out" "is not a reset (level 2)" "it names the level"
put core '{"group":"core","level":3,"widgets":{"A":{"tag":1,"since":1,"wire":{"x":1}},"B":{"tag":2,"since":2,"wire":{"y":2}},"C":{"tag":3,"since":3,"wire":{"z":3}}}}'

# 7c. The reset is refused when the base lock is frozen (a deleted lock regenerates at level 1 without the flag).
FROZEN='{"group":"core-extras","level":2,"frozen":true,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1},"property:b":{"name":"b","type":"kotlin.Int","since":2}}}}}'
put core-extras "$FROZEN"
git -C "$R" add -A; git -C "$R" commit -q -m frozen
BASE="$(git -C "$R" rev-parse HEAD)"
put core-extras '{"group":"core-extras","level":1,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1}}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a clean reset of a frozen lock is refused" || bad "a clean reset of a frozen lock is refused (rc=$rc: $out)"
has "$out" "the base lock is frozen" "it says the base is frozen"
put core-extras "$FROZEN"
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "a frozen lock at its own level passes" || bad "a frozen lock at its own level passes (rc=$rc: $out)"

# 7d. The extras lock has no frozen flag: once the base holds its frozen copy, a clean reset is refused too.
EXTRAS_AT2='{"group":"core-extras","level":2,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1},"property:b":{"name":"b","type":"kotlin.Int","since":2}}}}}'
EXTRAS_RESET='{"group":"core-extras","level":1,"widgets":{},"modifiers":{"500":{"name":"ExtraA","since":1,"members":{"property:a":{"name":"a","type":"kotlin.Int","since":1}}}}}'
put core-extras "$EXTRAS_AT2"
mkdir -p "$R/keliver-compose-generator/src/test/resources/product-0.5.0"
printf '%s\n' "$EXTRAS_AT2" > "$R/keliver-compose-generator/src/test/resources/product-0.5.0/core-extras.lock.json"
git -C "$R" add -A; git -C "$R" commit -q -m extras-frozen-copy
BASE="$(git -C "$R" rev-parse HEAD)"
put core-extras "$EXTRAS_RESET"
out="$(run)"; rc=$?
[[ $rc -eq 1 ]] && ok "a clean reset of the extras lock is refused once the base holds its frozen copy" || bad "a clean reset of the extras lock is refused once the base holds its frozen copy (rc=$rc: $out)"
has "$out" "the base already holds the frozen copy" "it names the copy"
put core-extras "$EXTRAS_AT2"
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "the extras lock at its own level passes with the copy in the base" || bad "the extras lock at its own level passes with the copy in the base (rc=$rc: $out)"

# 8. A lock the base lacks is not compared.
put newgroup '{"group":"new","level":1,"widgets":{"N":{"tag":1,"since":1,"wire":{}}}}'
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "a new lock passes" || bad "a new lock passes (rc=$rc: $out)"
has "$out" "new lock (not on the base)" "and says so"

# 9. The values lock's `forms` (design 45.3) against the base's. The base: level 3, form `spec` at v1 (level 3, golden hash h1).
put newgroup '{"group":"new","level":1,"widgets":{"N":{"tag":1,"since":1,"wire":{}}}}'
form(){ printf '"%s":{"version":%s,"versions":{%s},"source":"S.kt","goldens":{%s}}' "$1" "$2" "$3" "$4"; }
vals(){ printf '{"group":"values","level":%s,"forms":{%s}}' "$1" "$2"; }
SPEC1="$(form spec 1 '"1":3' '"1":"h1"')"
put values "$(vals 3 "$SPEC1")"
git -C "$R" add -A; git -C "$R" commit -q -m values-base
BASE="$(git -C "$R" rev-parse HEAD)"
expect_refused(){ out="$(run)"; rc=$?; [[ $rc -eq 1 ]] && ok "$1" || bad "$1 (rc=$rc: $out)"; has "$out" "$2" "$1: it says why"; }
expect_pass(){ out="$(run)"; rc=$?; [[ $rc -eq 0 ]] && ok "$1" || bad "$1 (rc=$rc: $out)"; }

# 9a. A new form with its first version passes at the base's level (naming raises no level).
put values "$(vals 3 "$SPEC1,$(form other 1 '"1":3' '"1":"h2"')")"
expect_pass "a new form at the base's level passes"
# 9b. A form removed.
put values "$(vals 3 "")"
expect_refused "a removed form is refused" "forms/spec was removed"
# 9c. A recorded version's level changed.
put values "$(vals 4 "$(form spec 1 '"1":4' '"1":"h1"')")"
expect_refused "a recorded version's changed level is refused" "forms/spec/versions/1 changed from level 3 to 4"
# 9d. A recorded golden hash changed, and removed.
put values "$(vals 3 "$(form spec 1 '"1":3' '"1":"h9"')")"
expect_refused "a changed golden hash is refused" "forms/spec/goldens/1 changed"
put values "$(vals 3 "$(form spec 1 '"1":3' '')")"
expect_refused "a removed golden hash is refused" "forms/spec/goldens/1 was removed"
# 9e. A recorded version removed (and the version lowered).
put values "$(vals 3 "$(form spec 1 '"2":4' '"1":"h1"')")"
expect_refused "a removed recorded version is refused" "forms/spec/versions/1 was removed"
# 9f. A version added to an EXISTING form at the base's level (two pull requests raise at one level) is refused; at the next level it passes.
put values "$(vals 3 "$(form spec 2 '"1":3,"2":3' '"1":"h1","2":"h2"')")"
expect_refused "a version added at the base's level is refused" "forms/spec/versions/2 is new at level 3"
put values "$(vals 4 "$(form spec 2 '"1":3,"2":4' '"1":"h1","2":"h2"')")"
expect_pass "a version added at the next level passes"
# 9g. A stray `since` on a form that is new at the base's level is refused (the old entry shape).
put values '{"group":"values","level":3,"forms":{"spec":{"version":1,"versions":{"1":3},"source":"S.kt","goldens":{"1":"h1"}},"other":{"version":1,"since":3,"versions":{"1":3},"source":"S.kt","goldens":{}}}}'
expect_refused "a form with a since at the base's level is refused" "forms/other/since is new at level 3"
# 9h. The pre-freeze reset of the values lock (level 1, versions at 1) still passes.
put values "$(vals 1 "$(form spec 1 '"1":1' '"1":"h1"')")"
out="$(run)"; rc=$?
[[ $rc -eq 0 ]] && ok "a reset of the values lock passes" || bad "a reset of the values lock passes (rc=$rc: $out)"

echo "keliver-lock-levels-check-selftest: $pass passed, $fail failed"
rm -rf "$RUN"
[[ $fail -eq 0 ]]
