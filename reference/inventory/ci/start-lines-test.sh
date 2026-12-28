#!/usr/bin/env bash
# start-lines.sh's helpers, replayed against log lines in the hosts' own formats (KeliverHost.kt and
# MainViewController.kt), under both start policies, with the cases each must refuse. Run by
# ci/device.sh and ci/ios.sh before any device step: a helper that passed something it should not
# would hide a failed check. Prints one line; exit 0 when every case holds.
#   bash ci/start-lines-test.sh
set -u
. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)/start-lines.sh"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0; failed=""
case_ok(){ pass=$((pass+1)); }
case_bad(){ fail=$((fail+1)); failed="$failed; $1"; }
U4=https://10.0.2.2:8443/bundles/v4/manifest.zipline.json
U5=https://10.0.2.2:8443/bundles/v5/manifest.zipline.json
SRC4="(index sequence 4, channel stable (host: stable), host version 1, manifest sha256 0123456789ab…)"

# Network-first (a host from before the start policy, and a parallel start whose lookup named another release).
cat > "$T/nf" <<EOF
11-15 03:22:12.000 1 1 D KeliverHost: loading $U4 $SRC4; rollback floor 4
11-15 03:22:12.137 1 2 D KeliverHost: codeLoadSuccess modules=42 sequence=4 source=network
EOF
took_release "$T/nf" "$U4" 4 && case_ok || case_bad "network-first took v4"
took_release "$T/nf" "$U4" 4 ", channel stable" && case_ok || case_bad "network-first took v4 on stable"
took_release "$T/nf" "$U5" 5 && case_bad "network-first: v5 was not named" || case_ok
took_release_floor "$T/nf" "$U4" 4 4 && case_ok || case_bad "network-first floor 4"
took_release_floor "$T/nf" "$U4" 4 5 && case_bad "network-first: the floor was not 5" || case_ok
[ "$(lookups_in "$T/nf")" = 1 ] && case_ok || case_bad "network-first: one lookup"
# The named release did not load; only a cached load did (a parallel start's dropped held load,
# or the W5 fall-back): not taken.
{ echo "11-15 03:22:12.000 1 1 D KeliverHost: loading $U4 $SRC4; rollback floor 4"
  echo "11-15 03:22:12.137 1 2 D KeliverHost: codeLoadSuccess modules=42 sequence=4 source=cache"
  echo "11-15 03:22:12.300 1 2 E KeliverHost: codeLoadFailed: manifest sha256 mismatch"; } > "$T/nf-cache"
took_release "$T/nf-cache" "$U4" 4 && case_bad "network-first: only a cached load succeeded" || case_ok
took_release_floor "$T/nf-cache" "$U4" 4 4 && case_bad "network-first floor: only a cached load succeeded" || case_ok
# Numbers are whole: floor 4 is not 40, sequence 1 is not 10.
sed 's/rollback floor 4$/rollback floor 40/' "$T/nf" > "$T/nf-40"
took_release_floor "$T/nf-40" "$U4" 4 4 && case_bad "network-first: floor 40 is not floor 4" || case_ok
took_release_floor "$T/nf-40" "$U4" 4 40 && case_ok || case_bad "network-first: floor 40"
U1=https://10.0.2.2:8443/bundles/v1/manifest.zipline.json
{ echo "KeliverHost: loading $U1 (index sequence 10, channel stable (host: stable), host version 1, manifest sha256 0123456789ab…); rollback floor 9"
  echo "KeliverHost: codeLoadSuccess modules=42 sequence=10 source=network"; } > "$T/nf-10"
took_release "$T/nf-10" "$U1" 1 && case_bad "network-first: index sequence 10 is not 1" || case_ok
took_release "$T/nf-10" "$U1" 10 && case_ok || case_bad "network-first: index sequence 10"
{ echo "KeliverHost: loading $U1 (index sequence 1, channel stable (host: stable), host version 1, manifest sha256 0123456789ab…); rollback floor 1"
  echo "KeliverHost: codeLoadSuccess modules=42 sequence=10 source=network"; } > "$T/nf-1-10"
took_release "$T/nf-1-10" "$U1" 1 && case_bad "network-first: codeLoadSuccess sequence 10 is not 1" || case_ok
# A reason line that quotes the URL after "loading" (an upgraded install's first parallel start,
# the legacy lookup) is not a second lookup.
{ echo "KeliverHost: start policy: parallel: no sha256 is recorded for the cached manifest, so the lookup cannot confirm it: loading $U4 from the network; the cached load is dropped (not shown)"
  cat "$T/nf"; } > "$T/nf-reason"
[ "$(lookups_in "$T/nf-reason")" = 1 ] && case_ok || case_bad "a reason line is not a second lookup"
{ echo "KeliverHost: start policy: parallel: the relay's legacy lookup cannot confirm the cached release: loading $U4"
  cat "$T/nf"; } > "$T/nf-legacy"
[ "$(lookups_in "$T/nf-legacy")" = 1 ] && case_ok || case_bad "the legacy lookup's reason line is not a second lookup"

# Parallel, the lookup confirming the cached release.
cat > "$T/par" <<EOF
11-15 03:22:11.000 1 1 I KeliverHost: start policy: parallel (the default); this start: parallel, the cached release loads while the lookup runs; it shows once the lookup confirms it or fails
11-15 03:22:11.001 1 1 D KeliverHost: starting from the cached bundle (last loaded from $U4); rollback floor 4
11-15 03:22:12.137 1 2 D KeliverHost: codeLoadSuccess modules=42 sequence=4 source=cache
11-15 03:22:12.199 1 1 I KeliverHost: start policy: parallel: the lookup confirms the cached release: $U4 $SRC4
EOF
took_release "$T/par" "$U4" 4 && case_ok || case_bad "parallel took v4"
took_release "$T/par" "$U4" 4 ", channel stable" && case_ok || case_bad "parallel took v4 on stable"
took_release "$T/par" "$U4" 4 ", channel beta" && case_bad "parallel: not beta" || case_ok
took_release "$T/par" "$U5" 5 && case_bad "parallel: v5 was not named" || case_ok
took_release_floor "$T/par" "$U4" 4 4 && case_ok || case_bad "parallel floor 4"
took_release_floor "$T/par" "$U4" 4 9 && case_bad "parallel: the floor was not 9" || case_ok
sed 's/rollback floor 4$/rollback floor 40/' "$T/par" > "$T/par-40"
took_release_floor "$T/par-40" "$U4" 4 4 && case_bad "parallel: floor 40 is not floor 4" || case_ok
[ "$(lookups_in "$T/par")" = 1 ] && case_ok || case_bad "parallel: one lookup"
# Something else loaded too, or the cache held another sequence than the one named: not taken.
{ cat "$T/par"; echo "11-15 03:22:13.000 1 2 D KeliverHost: codeLoadSuccess modules=42 sequence=5 source=network"; } > "$T/par-more"
took_release "$T/par-more" "$U4" 4 && case_bad "parallel: another load besides the confirmed cache" || case_ok
sed 's/sequence=4 source=cache/sequence=3 source=cache/' "$T/par" > "$T/par-other"
took_release "$T/par-other" "$U4" 4 && case_bad "parallel: the cache ran sequence 3" || case_ok
# No confirmation (the line 8ad28f1da's hosts logged): not taken.
grep -v "confirms" "$T/par" > "$T/par-none"
took_release "$T/par-none" "$U4" 4 && case_bad "parallel: nothing confirmed" || case_ok

# A server slower than 3 s: the stored release showed first (EarlyStart.kt).
EARLY="KeliverHost: start policy: parallel: the lookup has not answered after 3000 ms: the stored release shows now, and what is newer is an update"
{ grep -v "confirms" "$T/par"; echo "$EARLY"; echo "KeliverHost: start policy: parallel: the lookup, late, found nothing newer: $U4 $SRC4"; } > "$T/late-same"
took_release "$T/late-same" "$U4" 4 && case_ok || case_bad "early: the late lookup named v4"
showed_early "$T/late-same" && case_ok || case_bad "early: seen as an early start"
showed_early "$T/par" && case_bad "early: a confirmed start is not one" || case_ok
showed_early "$T/nf" && case_bad "early: a network-first start is not one" || case_ok
# The launch helpers start the app once more after an early start, but not when the stored release crashed in it.
start_again "$T/late-same" && case_ok || case_bad "start again: the server was slow, nothing failed"
start_again "$T/par" && case_bad "start again: a confirmed start needs none" || case_ok
{ cat "$T/late-same"; echo "KeliverHost: crash rollback: sequence 4 failed on this install (its code threw): 1 of 2; at 2 it is set aside"; } > "$T/late-crash"
start_again "$T/late-crash" && case_bad "start again: it would count a second failure" || case_ok
{ cat "$T/late-same"; echo "KeliverHost: crash rollback: sequence 4 SET ASIDE after 2 failures on this install (the last: its code threw)"; } > "$T/late-aside"
start_again "$T/late-aside" && case_bad "start again: the set-aside start is the one to read" || case_ok
{ cat "$T/late-same"; echo "KeliverHost: crash rollback: sequence 2 is set aside; starting from sequence 1, the newest that proved healthy"; } > "$T/late-skips"
start_again "$T/late-skips" && case_ok || case_bad "start again: an earlier set-aside release counts nothing now"
[ "$(lookups_in "$T/late-same")" = 1 ] && case_ok || case_bad "early: one lookup"
{ grep -v "confirms" "$T/par"; echo "$EARLY"; echo "KeliverHost: start policy: parallel: the lookup, late, found sequence 5; it loads now, for the next start or a check that applies it"
  echo "KeliverHost: loading $U5 (index sequence 5, channel stable (host: stable), host version 1, manifest sha256 0123456789ab…); rollback floor 4"
  echo "KeliverHost: codeLoadSuccess modules=42 sequence=5 source=network"; } > "$T/late-new"
took_release "$T/late-new" "$U5" 5 && case_bad "early: v5 loaded for the next start, it is not what this one runs" || case_ok
[ "$(lookups_in "$T/late-new")" = 1 ] && case_ok || case_bad "early: one lookup named v5"
{ grep -v "confirms" "$T/par"; echo "$EARLY"; echo "KeliverHost: start policy: parallel: the lookup, late, failed"; } > "$T/late-fail"
cache_start_after_failed_lookup "$T/late-fail" && case_ok || case_bad "early: the lookup failed late"
took_release "$T/late-fail" "$U4" 4 && case_bad "early: no lookup named v4" || case_ok
{ cat "$T/late-same"; echo "KeliverHost: uncaughtException java.lang.IllegalStateException: boom"; } > "$T/late-throws"
start_again "$T/late-throws" && case_bad "start again: a healthy release that threw is in this log" || case_ok
{ cat "$T/late-same"; echo "12-29 02:00:00.000 1 1 F libc    : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)"; } > "$T/late-native"
start_again "$T/late-native" && case_bad "start again: a native crash is in this log" || case_ok
[ "$(slow_log /e/P4.console.txt) $(slow_log /e/logcat-v2.txt)" = "/e/P4.slow.console.txt /e/logcat-v2.slow.txt" ] && case_ok || case_bad "slow_log's names"
# A release new to this install: from the network in this start, or stored by the slow start just before it.
loaded_new "$T/nf" "$U4" 4 && case_ok || case_bad "new: v4 came from the network"
loaded_new "$T/par" "$U4" 4 && case_bad "new: v4 was stored before, by no slow start" || case_ok
sed "s,$U4,$U5,; s/sequence 4,/sequence 5,/; s/sequence=4/sequence=5/" "$T/par" > "$T/new.txt"
{ cat "$T/late-new"; } > "$T/new.slow.txt"
echo "KeliverHost: rollback floor raised: 4 -> 5" >> "$T/new.txt"
loaded_new "$T/new.txt" "$U5" 5 && case_ok || case_bad "new: v5, stored by the slow start, runs"
loaded_new "$T/new.txt" "$U4" 4 && case_bad "new: v4 is not what runs" || case_ok
loaded_new "$T/new.slow.txt" "$U5" 5 && case_bad "new: the slow start itself did not run v5" || case_ok
floor_raised "$T/new.txt" 4 5 && case_ok || case_bad "new: the floor went from 4 to 5"
floor_raised "$T/new.txt" 3 4 && case_bad "new: no raise from 3 to 4" || case_ok
grep -v "source=network" "$T/late-new" > "$T/new.slow.txt"
loaded_new "$T/new.txt" "$U5" 5 && case_bad "new: the slow start had not loaded v5 either" || case_ok
rm -f "$T/new.slow.txt"
loaded_new "$T/new.txt" "$U5" 5 && case_bad "new: no slow start, so v5 was stored before" || case_ok
# A network-first start (a newer release was seen before) whose lookup names the stored release after all.
sed 's/start policy: parallel: the lookup/start policy: network-first: the lookup/' "$T/par" > "$T/nf-confirms"
took_release "$T/nf-confirms" "$U4" 4 && case_ok || case_bad "network-first: the stored release confirmed"

# A failed lookup, then the cache: network-first and parallel.
echo "KeliverHost: lookup failed; starting from the cached bundle (last loaded from $U4); rollback floor 9" > "$T/fail-nf"
printf '%s\n' "KeliverHost: starting from the cached bundle (last loaded from $U4); rollback floor 9" \
  "KeliverHost: start policy: parallel: the lookup failed: the cached release, as network-first would show" > "$T/fail-par"
cache_start_after_failed_lookup "$T/fail-nf" && case_ok || case_bad "network-first: failed lookup"
cache_start_after_failed_lookup "$T/fail-nf" "https://10.0.2.2:8443/bundles/v4/" && case_ok || case_bad "network-first: failed lookup, v4"
cache_start_after_failed_lookup "$T/fail-par" "https://10.0.2.2:8443/bundles/v4/" && case_ok || case_bad "parallel: failed lookup, v4"
cache_start_after_failed_lookup "$T/fail-par" "https://10.0.2.2:8443/bundles/v6/" && case_bad "parallel: the cache was not v6" || case_ok
cache_start_after_failed_lookup "$T/par" && case_bad "parallel: a confirmed lookup did not fail" || case_ok

# A release refused for its signature: network-first (the field's hosts) and parallel (today's), nothing loaded.
U11=https://localhost:8443/bundles/v11/manifest.zipline.json
WHY="manifest signature for key portal-ed25519 did not verify"
printf '%s\n' "KeliverHost: loading $U11 (index sequence 11, channel stable (host: stable), host version 1, manifest sha256 414b…); rollback floor 11" \
  "Uncaught Kotlin exception: kotlin.IllegalStateException: $WHY!" > "$T/ref-nf"
printf '%s\n' "KeliverHost: starting from the cached bundle (last loaded from $U11); rollback floor 11" \
  "Uncaught Kotlin exception: kotlin.IllegalStateException: $WHY!" \
  "KeliverHost: start policy: parallel: the lookup confirms the cached release: $U11 (index sequence 11, channel stable (host: stable), host version 1, manifest sha256 98de…)" > "$T/ref-par"
for r in nf par; do
  refused_release "$T/ref-$r" "$U11" "$WHY" && case_ok || case_bad "$r: v11 refused"
  refused_release "$T/ref-$r" "$U4" "$WHY" && case_bad "$r: v4 was not tried" || case_ok
  grep -v "did not verify" "$T/ref-$r" > "$T/ref-$r-quiet"
  refused_release "$T/ref-$r-quiet" "$U11" "$WHY" && case_bad "$r: nothing said why" || case_ok
  { cat "$T/ref-$r"; echo "KeliverHost: codeLoadSuccess modules=42 sequence=11 source=network"; } > "$T/ref-$r-loaded"
  refused_release "$T/ref-$r-loaded" "$U11" "$WHY" && case_bad "$r: it loaded" || case_ok
done
# As logcat prints it, and a parallel start whose confirmed cache failed and whose second try, from the network, ran.
sed 's/^/12-26 03:22:11.001  2484  2484 D /' "$T/ref-par" > "$T/ref-logcat"
refused_release "$T/ref-logcat" "$U11" "$WHY" && case_ok || case_bad "logcat: v11 refused"
{ cat "$T/ref-par"; echo "KeliverHost: loading $U11 from the network"; echo "KeliverHost: codeLoadSuccess modules=42 sequence=11 source=network"; } > "$T/ref-retried"
refused_release "$T/ref-retried" "$U11" "$WHY" && case_bad "parallel: the second try loaded v11" || case_ok
grep -v "confirms" "$T/ref-par" > "$T/ref-par-alone"
refused_release "$T/ref-par-alone" "$U11" "$WHY" && case_bad "parallel: no lookup named v11" || case_ok

echo "start-lines: $pass cases passed, $fail failed${failed:+ ($failed)}"
[ "$fail" = 0 ]
