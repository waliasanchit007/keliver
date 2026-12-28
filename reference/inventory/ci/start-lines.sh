# Sourced by ci/device.sh and ci/ios.sh: what a host's start says it did, under either start
# policy (docs/DEVICE_HOST.md, "Start policy"). Each helper takes the console or logcat file
# first, and holds the parallel route to the same property the network-first line proves:
#
# - network-first (and a parallel start whose lookup named another release) loads the release the
#   lookup named from the network: "loading <url> (index sequence N, channel …, host version …)",
#   then codeLoadSuccess sequence N from the network.
# - a parallel start whose lookup named the cached release, at the sha256 that release was
#   loaded at, shows the cached load and loads nothing else: "start policy: parallel: the lookup
#   confirms the cached release: <url> (index sequence N, …)", one codeLoadSuccess, sequence N
#   from the cache.
#
# A host from before the start policy (a published tools zip's) says only the first.
# Numbers are matched whole: sequence 1 is not sequence 10, floor 4 is not floor 40.

# has FILE STRING: a line holds STRING (as is, not a pattern), not followed by a digit.
has(){
  awk -v s="$2" '{ l = $0; while ((i = index(l, s)) > 0) { if (substr(l, i + length(s), 1) !~ /[0-9]/) { found = 1; exit } l = substr(l, i + 1) } } END { exit !found }' "$1"
}

# showed_early FILE: the server was slower than the 3 s a parallel start waits, so the stored release showed (EarlyStart.kt).
showed_early(){ grep -qF "the stored release shows now" "$1"; }
# start_again FILE: may the launch helpers start the app once more? Only after an early start in which nothing failed: a crash
# must stay in the log its step reads (one that proved healthy before counts nothing), and another start would count another.
start_again(){
  showed_early "$1" && ! grep -qE "crash rollback: sequence [0-9]+ (failed on this install|SET ASIDE|set aside after)|KeliverHost: uncaughtException|Uncaught Kotlin exception|FATAL EXCEPTION|Fatal signal" "$1"
}
# slow_log FILE: where the launch helpers keep the log of an early start they repeated.
slow_log(){ case "$1" in *.console.txt) echo "${1%.console.txt}.slow.console.txt" ;; *) echo "${1%.txt}.slow.txt" ;; esac; }

# took_release FILE URL N [EXTRA]: the lookup named URL, at index sequence N (then EXTRA, e.g.
# ", channel stable"), and that release is what this start runs.
took_release(){
  local f="$1" url="$2" n="$3" extra="${4:-}"
  if has "$f" "loading $url (index sequence $n$extra"; then
    # Not when the stored release showed first, the server being slow: what the lookup named is then an update (EarlyStart.kt).
    ! showed_early "$f" || return 1
    # From the network: a cached load (a start's dropped one, or the W5 fall-back) is not it.
    grep -qE "codeLoadSuccess modules=[0-9]+ sequence=$n source=network" "$f"
  elif has "$f" "start policy: parallel: the lookup confirms the cached release: $url (index sequence $n$extra" \
    || has "$f" "start policy: network-first: the lookup confirms the cached release: $url (index sequence $n$extra" \
    || has "$f" "the lookup, late, found nothing newer: $url (index sequence $n$extra"; then
    grep -qE "codeLoadSuccess modules=[0-9]+ sequence=$n source=cache" "$f" \
      && ! grep "codeLoadSuccess" "$f" | grep -qv "sequence=$n source=cache"
  else
    return 1
  fi
}

# loaded_new FILE URL N [EXTRA]: as took_release, for a release this install had not run: it came from the network, in this
# start or in the slow one just before it (slow_log), which stored it for this one.
loaded_new(){
  local net="codeLoadSuccess modules=[0-9]+ sequence=$3 source=network" slow
  slow="$(slow_log "$1")"
  took_release "$@" || return 1
  grep -qE "$net" "$1" || { [ -f "$slow" ] && showed_early "$slow" && grep -qE "$net" "$slow"; }
}

# floor_raised FILE FROM TO: this start, or the slow one just before it, raised the rollback floor.
floor_raised(){
  local line="rollback floor raised: $2 -> $3([^0-9]|$)" slow
  slow="$(slow_log "$1")"
  grep -qE "$line" "$1" || { [ -f "$slow" ] && grep -qE "$line" "$slow"; }
}

# took_release_floor FILE URL N FLOOR: as took_release (no EXTRA), and the start ran with rollback
# floor FLOOR (network-first: on its "loading" line; parallel: on its "starting from the cached
# bundle" line, the same floor the cached load was held to).
took_release_floor(){
  local f="$1" url="$2" n="$3" floor="$4"
  took_release "$f" "$url" "$n" || return 1
  grep -F "loading $url (" "$f" | grep -qE "; rollback floor $floor([^0-9]|$)" \
    || has "$f" "starting from the cached bundle (last loaded from $url); rollback floor $floor"
}

# cache_start_after_failed_lookup FILE [URL-PREFIX]: the lookup failed and this start went to the
# cached bundle (last loaded from URL-PREFIX…): network-first after its lookup, parallel at once,
# shown because the lookup then failed (its cached load is held to the key and the floor as
# network-first's is).
cache_start_after_failed_lookup(){
  local f="$1" from="${2:-}"
  grep -qF "lookup failed; starting from the cached bundle (last loaded from $from" "$f" && return 0
  grep -qF "starting from the cached bundle (last loaded from $from" "$f" \
    && grep -qE "start policy: parallel: the lookup(, late,)? failed" "$f"
}

# refused_release FILE URL WHY: this start went to URL (network-first on its lookup's word, or a parallel start from the
# cache, its lookup naming the same release), said WHY it refused it, and loaded nothing at all.
refused_release(){
  local f="$1" url="$2" why="$3"
  grep -qF "$why" "$f" && ! grep -q "codeLoadSuccess" "$f" || return 1
  grep -qF "KeliverHost: loading $url (" "$f" && return 0
  grep -qF "KeliverHost: starting from the cached bundle (last loaded from $url)" "$f" \
    && grep -qE "start policy: (parallel|network-first): the lookup(, late, found nothing newer| confirms the cached release): " "$f" \
    && grep -F "start policy: " "$f" | grep -qF ": $url ("
}

# lookups_in FILE: how many lookups named a release to start (one line per such lookup, either
# policy): the host's own "loading <url> (" line, not a reason line that quotes a URL after "loading".
lookups_in(){
  grep -cE "KeliverHost: loading https?://[^ ]+ \(|KeliverHost: start policy: (parallel|network-first): the lookup( confirms the cached release|, late, found nothing newer): https?://" "$1"
}
