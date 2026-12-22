#!/system/bin/sh
# NF5 B5: the production reveal's table (docs/nf5-b5/README.md). Runs on the phone (the end of run.sh) or on a Mac:
# `sh analyse.sh <out>`, <out> holding run.sh's <stage>.txt files (any of them; nodefn-<label>.txt too).
#
# Prints (1) one line per arm, size and step: how many opens, tap to data drawn, tap to the first draw, the
# preparation calls, (2) one line per gate of docs/SHOW_BEFORE_COMPUTE.md section 7 "(B) Open": the number, its limit and
# MET, MISSED or NOT MEASURED, with the number of opens behind it, and (3) the node functions' comparison.
# A gate is NOT MEASURED when its arms were not run or produced no usable open (never a pass by default), and for the three
# the kit cannot measure at all (B-5, B-7, B-8, and B-10's counts), with the reason.
#
# Knobs (environment): WARM=3 (the first opens of a launch are dropped, as the bench's own summaries do), LIMIT_B1=100,
# LIMIT_B2=150 (ms, tap to data drawn), FRAME=16.7 (one frame: the first draw within native's + FRAME), FETCH_DATA=100 (the owner's
# 100 ms of B-1f's data), BUDGET=100 (the owner's provisional preparation call limit), PARK=95 (B-9's percent), NOISE=0
# (ms a "no slower than" gate (B-3, B-4) tolerates; 0 is the gate as written).
D=${1:-.}
WARM=${WARM:-3}
LIMIT_B1=${LIMIT_B1:-100}
LIMIT_B2=${LIMIT_B2:-150}
FRAME=${FRAME:-16.7}
FETCH_DATA=${FETCH_DATA:-100}
BUDGET=${BUDGET:-100}
PARK=${PARK:-95}
NOISE=${NOISE:-0}
FILES=""
for f in quick retain prep fetch browse frame; do
  [ -f "$D/$f.txt" ] && FILES="$FILES $D/$f.txt"
done
for f in "$D"/nodefn-*.txt; do
  [ -f "$f" ] && FILES="$FILES $f"
done
if [ -z "$FILES" ]; then
  echo "no results in $D"
  exit 0
fi
# shellcheck disable=SC2086
awk -v warm="$WARM" -v lim1="$LIMIT_B1" -v lim2="$LIMIT_B2" -v frame="$FRAME" -v fetchdata="$FETCH_DATA" \
  -v budget="$BUDGET" -v park="$PARK" -v noise="$NOISE" '
function num(s, fld,   m) {
  if (match(s, "\"" fld "\":-?[0-9.eE]+")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:/, "", m); return m + 0 }
  return "-"
}
function str(s, fld,   m) {
  if (match(s, "\"" fld "\":\"[^\"]*\"")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:"/, "", m); sub(/"$/, "", m); return m }
  return "-"
}
function add(k, metric, v,   c) {
  c = ++cnt[k, metric]
  vals[k, metric, c] = v + 0
  if (!((k, metric) in mx) || v + 0 > mx[k, metric]) mx[k, metric] = v + 0
}
# The p-th nearest rank of a metric (p = 0.5 is the lower-middle value, what the bench calls its median for odd n; the mean of the
# two middle values for even n).
function pct(k, metric, p,   n, i, j, t, a, idx) {
  n = cnt[k, metric]
  if (n == 0) return "-"
  for (i = 1; i <= n; i++) a[i] = vals[k, metric, i]
  for (i = 2; i <= n; i++) { t = a[i]; for (j = i - 1; j >= 1 && a[j] > t; j--) a[j + 1] = a[j]; a[j + 1] = t }
  if (p == 0.5) return (n % 2 == 1) ? a[(n + 1) / 2] : (a[n / 2] + a[n / 2 + 1]) / 2
  idx = int(p * n); if (idx < p * n) idx++
  if (idx < 1) idx = 1
  return a[idx]
}
function fmt(x) { return (x == "-") ? "-" : sprintf("%.1f", x) }
function key(stage, arm, size, extras, step) { return stage "|" arm "|" size "|" extras "|" step }
function ver(number, limit, n) {
  if (n == 0 || number == "-") return "NOT MEASURED"
  return (number + 0 <= limit + 0) ? "MET" : "MISSED"
}
function gate(id, what, number, limit, n,   v) {
  v = ver(number, limit, n)
  printf "%-6s %-58s %8s  limit %-6s %-12s (%d opens)\n", id, what, fmt(number), limit, v, n
}
function gate_na(id, what, why) { printf "%-6s %-58s %8s  limit %-6s %-12s %s\n", id, what, "-", "-", "NOT MEASURED", why }
# min of two counts
function mn(a, b) { return (a < b) ? a : b }
# Difference of two medians, "-" when either is missing.
function diff(ka, kb, metric) {
  if (cnt[ka, metric] == 0 || cnt[kb, metric] == 0) return "-"
  return pct(ka, metric, 0.5) - pct(kb, metric, 0.5)
}

/"b5":"start"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  stage = str(line, "stage"); arm = str(line, "arm"); size = str(line, "size"); extras = str(line, "extras")
  launches[stage, arm, size, extras]++
  d = str(line, "date"); if (!(d in dseen)) { dseen[d] = 1; ndates++; dlist = dlist (dlist == "" ? "" : ",") d }
  next
}
/"b5":"timeout"/ { timeouts++; next }
/"error"/ { print "FAILED " $0; failed++; next }
/"b1":"case"/ {
  # nodefn: the sample kit full case, per launch.
  line = $0; sub(/^[0-9]+ /, "", line)
  k = "nodefn|" arm
  add(k, "unpaused", num(line, "unpausedMs")); add(k, "unpausedP90", num(line, "unpausedP90Ms"))
  if (!(arm in ndarm)) { ndarm[arm] = 1; ndorder[++ndn] = arm }
  next
}
/"bench":"mainlog"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  k = key(stage, arm, size, extras, "open")
  mlname[k, str(line, "maxName")]++
  if (!((k, "top") in mltop)) mltop[k, "top"] = str(line, "top")
  mlseen[k]++
  next
}
/"bench":"(open|open-prep|back|reload)"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  step = str(line, "bench"); i = num(line, "i")
  k = key(stage, arm, size, extras, step)
  if (!(k in kseen)) { kseen[k] = 1; korder[++nk] = k; kstage[k] = stage; karm[k] = arm; ksize[k] = size; kextras[k] = extras; kstep[k] = step }
  if (line ~ /"timeout":true/) { ktimeout[k]++; next }
  all[k]++
  # Cumulative counters (the guest listener): the largest seen is the run so far; every open counts for the 100 ms.
  for (m = 1; m <= 5; m++) {
    name = (m == 1) ? "n_parked" : (m == 2) ? "n_disposed" : (m == 3) ? "n_leaked" : (m == 4) ? "n_dropped" : "n_prepMaxMs"
    v = num(line, name)
    if (v != "-") { if (!((k, name) in top) || v > top[k, name]) top[k, name] = v }
  }
  if (step == "back") pops[k]++
  v = num(line, "n_prepCalls"); if (v != "-") { callsall[k] += v; opensWithCalls[k]++ }
  if (i > warm || step == "reload") {
    dr = num(line, "drawn"); fd = num(line, "firstDraw")
    if (dr != "-") add(k, "drawn", dr)
    if (fd != "-") add(k, "first", fd)
    if (dr != "-" && fd != "-") { paired[k]++; if (dr - fd > 8) shellFirst[k]++ }
    v = num(line, "n_prepMaxMs"); if (v != "-") add(k, "prepmax", v)
    v = num(line, "n_prepSumMs"); if (v != "-") add(k, "prepsum", v)
    v = num(line, "n_prepCalls"); if (v != "-") add(k, "prepcalls", v)
    v = num(line, "n_prepOver100"); if (v != "-") overs[k] += v
    v = num(line, "n_landedInPrep"); if (v != "-") landed[k] += v
    v = num(line, "n_mainBusyUs"); if (v != "-") add(k, "busy", v / 1000)
    v = num(line, "n_mainMaxUs"); if (v != "-") add(k, "maxmsg", v / 1000)
    v = num(line, "n_mainFrameUs"); if (v != "-") add(k, "framemsg", v / 1000)
  }
  # The 100 ms covers every open of the run, the warm-up ones too (the first preparation is the coldest).
  v = num(line, "n_prepMaxMs"); if (v != "-") { add(k, "prepmaxall", v) }
  next
}
END {
  if (ndates > 1) {
    print "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS: " dlist
    print "!! (an earlier run next to this one? run.sh moves an old out/ aside; do not read these as one run)"
  } else if (ndates == 1) {
    print "-- run date: " dlist
  }
  if (failed) print "!! FAILED lines: " failed
  if (timeouts) print "!! TIMEOUTS: " timeouts " launches ended by the launch timeout"
  print ""
  print "== arms (ms from the tap; drawn = the destination'"'"'s data in the window, first = the first draw after the tap)"
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    n = cnt[k, "drawn"]
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    printf "%-7s %-6s %s %-14s %-10s n=%-3d drawn %s / %s (p50 / p90)  first %s / %s", kstage[k], karm[k], ksize[k], ex, kstep[k], n,
      fmt(pct(k, "drawn", 0.5)), fmt(pct(k, "drawn", 0.9)), fmt(pct(k, "first", 0.5)), fmt(pct(k, "first", 0.9))
    if (cnt[k, "prepcalls"] > 0) printf "  prep: calls/open %s, largest call p90 %s max %s ms", fmt(pct(k, "prepcalls", 0.5)), fmt(pct(k, "prepmax", 0.9)), fmt(mx[k, "prepmax"])
    if (ktimeout[k]) printf "  TIMEOUTS %d", ktimeout[k]
    printf "\n"
  }
  print ""
  print "== gates (docs/SHOW_BEFORE_COMPUTE.md section 7, (B) Open)"
  # Keys of the arms the gates read.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"
    sz = (z == 1) ? "simple" : "heavy"
    lim = (z == 1) ? lim1 : lim2
    gid = (z == 1) ? "1" : "2"
    nat = key("quick", "nat", s, "", "open"); prep = key("quick", "prep", s, "", "open"); rev = key("quick", "rev", s, "", "open")
    gate("B-" gid, sz " open, tap to data drawn (rev, the real tap)", pct(rev, "drawn", 0.5), lim, cnt[rev, "drawn"])
    if (cnt[nat, "drawn"] > 0 || cnt[prep, "drawn"] > 0)
      printf "         for reference: native %s, prepkind %s, reveal %s (p50 ms; expected %s with the reveal)\n", fmt(pct(nat, "drawn", 0.5)), fmt(pct(prep, "drawn", 0.5)), fmt(pct(rev, "drawn", 0.5)), (z == 1) ? "120-150" : "225-275"
    d = diff(rev, nat, "first")
    gate("B-" gid "r", sz ": first draw over native" "'"'"'s (reveal)", d, frame, mn(cnt[rev, "first"], cnt[nat, "first"]))
    gate("B-" gid "r", sz ": data as B-" gid, pct(rev, "drawn", 0.5), lim, cnt[rev, "drawn"])
  }
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    natf = key("fetch", "natf", s, "", "open"); revf = key("fetch", "revf", s, "", "open"); prepf = key("fetch", "prepf", s, "", "open")
    gate("B-1f", sz ": first draw over native,detailfetch" "'"'"'s", diff(revf, natf, "first"), frame, mn(cnt[revf, "first"], cnt[natf, "first"]))
    gate("B-1f", sz ": data drawn over native,detailfetch" "'"'"'s", diff(revf, natf, "drawn"), fetchdata, mn(cnt[revf, "drawn"], cnt[natf, "drawn"]))
    # B-6: reported, never judged (the gate says "reported against x=prepkind").
    quickprep = key("quick", "prep", s, "", "open")
    if (cnt[prepf, "drawn"] > 0 && cnt[quickprep, "drawn"] > 0)
      printf "B-6    %-58s %8s  reported      (detailfetch minus the same arm without it, prepkind, p50 ms)\n", sz ": detailfetch against prepkind", fmt(pct(prepf, "drawn", 0.5) - pct(quickprep, "drawn", 0.5))
    else
      printf "B-6    %-58s %8s  reported      NOT MEASURED (needs fetch and quick, prepkind)\n", sz ": detailfetch against prepkind", "-"
  }
  # B-3: a tap while a preparation call runs. Against the same arm'"'"'s ordinary open (quick).
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    base = key("quick", "rev", s, "", "open")
    for (e = 0; e <= 40; e += 40) {
      kk = key("prep", "rev", s, "--ei prepdelay " e, "open-prep")
      n = cnt[kk, "drawn"]
      what = sz ": open-prep (tap " e " ms after the page) minus a plain open"
      if (n == 0) { gate_na("B-3", what, "no open-prep was run (stage prep)"); continue }
      if (landed[kk] + 0 == 0) { gate_na("B-3", what, "the tap never met a preparation (n_landedInPrep 0 of " n " opens): move prepdelay, then read again"); continue }
      gate("B-3", what ", landed in " landed[kk] " of " n, diff(kk, base, "drawn"), noise, n)
    }
  }
  # B-4: back, against `retainhost` as shipped.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ret = key("retain", "ret", s, "", "back")
    for (a = 1; a <= 2; a++) {
      arm = (a == 1) ? "prep" : "rev"
      kb = key("quick", arm, s, "", "back")
      gate("B-4", sz ": back, " arm " minus retainhost", diff(kb, ret, "drawn"), noise, mn(cnt[kb, "drawn"], cnt[ret, "drawn"]))
    }
  }
  gate_na("B-5", "the generated inertness tests, zero calls out", "a JVM test (keliver-nav-testing), not a phone measurement")
  gate_na("B-7", "iOS simulator, the same arms", "needs the iOS bench (not in this kit; B4g and ios-host.yml)")
  gate_na("B-8", "layout shift (I4b), largest move of a first-viewport node", "needs frame-by-frame node bounds; no probe in this kit")
  # B-9: parks against disposals, over the browsing script.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ko = key("browse", "rev", s, "", "open"); kb = key("browse", "rev", s, "", "back")
    n = pops[kb] + 0
    if (n == 0) { gate_na("B-9", sz ": detail kind parks / pops over the browsing script", "browse was not run"); continue }
    p = 100 * top[ko, "n_parked"] / n
    printf "B-9    %-58s %7.1f%%  limit %s%%   %-12s (%d pops; parked %s, disposed %s, leaked %s, dropped %s)\n", sz ": detail kind parks / pops, browsing script", p, park, (p >= park) ? "MET" : "MISSED", n, top[ko, "n_parked"] + 0, top[ko, "n_disposed"] + 0, top[ko, "n_leaked"] + 0, top[ko, "n_dropped"] + 0
  }
  # B-10: the reveal outcomes have no telemetry in this stack.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ko = key("browse", "rev", s, "", "open")
    if (paired[ko] > 0)
      printf "B-10   %-58s %8s  limit -       NOT MEASURED (the shell was drawn before the data on %d of %d opens: a proxy; declines, skips and timeouts are counted by B4f'"'"'s telemetry, not in this stack)\n", sz ": reveal outcomes over the script", "-", shellFirst[ko] + 0, paired[ko]
    else
      gate_na("B-10", sz ": reveal outcomes over the script", "browse was not run; and declines, skips and timeouts need B4f'"'"'s telemetry")
  }
  # The 100 ms: the largest preparation call (every open of the run, the first preparation included).
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    big = "-"; nopen = 0; tot = 0
    for (q = 1; q <= nk; q++) {
      k = korder[q]
      if (ksize[k] != s || kstep[k] != "open" || cnt[k, "prepmaxall"] == 0) continue
      nopen += cnt[k, "prepmaxall"]; tot += callsall[k]
      if (big == "-" || mx[k, "prepmaxall"] > big) big = mx[k, "prepmaxall"]
    }
    if (tot == 0) gate_na("100ms", sz ": the largest preparation call", "no preparation call was reported (no prepkind arm ran, or the listener saw none)")
    else gate("100ms", sz ": the largest preparation call (" tot " calls)", big, budget, nopen)
  }
  # What the main thread did in the tap'"'"'s frame (stage frame).
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (kstage[k] != "frame" || kstep[k] != "open" || cnt[k, "busy"] == 0) continue
    best = ""; bn = 0
    for (key2 in mlname) { split(key2, kp, SUBSEP); if (kp[1] == k && mlname[key2] > bn) { bn = mlname[key2]; best = kp[2] } }
    printf "FRAME  %-6s %s: main-thread messages from the tap to the frame of its first draw: busy p50 %s ms (p90 %s), longest message p50 %s ms, the frame'"'"'s own %s ms; longest most often: %s (%d of %d); e.g. %s\n", karm[k], ksize[k], fmt(pct(k, "busy", 0.5)), fmt(pct(k, "busy", 0.9)), fmt(pct(k, "maxmsg", 0.5)), fmt(pct(k, "framemsg", 0.5)), best, bn, mlseen[k], mltop[k, "top"]
  }
  # The generated node functions (#558): the same heavy shell by the two builds.
  print ""
  print "== generated node functions (the heavy shell composed in one go, x=b1,heavy, by two builds)"
  if (ndn < 2) {
    print "NODEFN NOT MEASURED: " (ndn + 0) " build(s) in the results; run `LABEL=main run.sh --continue nodefn` and `LABEL=direct-stubs run.sh --continue nodefn`, one per installed APK"
  } else {
    # `main` is the baseline when there is one (the files are read in name order); else the first two as they came.
    a = ("main" in ndarm) ? "main" : ndorder[1]
    b = (ndorder[1] != a) ? ndorder[1] : ndorder[2]
    ma = pct("nodefn|" a, "unpaused", 0.5); mb = pct("nodefn|" b, "unpaused", 0.5)
    pa = pct("nodefn|" a, "unpaused", 0.9); pb = pct("nodefn|" b, "unpaused", 0.9)
    printf "NODEFN %s: median %s ms (%d launches); %s: median %s ms (%d launches); ratio %.3f (%+.1f%%; SPEED.md expects about -8%% for the heavy shell)\n", a, fmt(ma), cnt["nodefn|" a, "unpaused"], b, fmt(mb), cnt["nodefn|" b, "unpaused"], mb / ma, 100 * (mb / ma - 1)
  }
}
' $FILES
