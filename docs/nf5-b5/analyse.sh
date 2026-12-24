#!/system/bin/sh
# NF5 B5: the production reveal's table (docs/nf5-b5/README.md). Runs on the phone (the end of run.sh) or on a Mac:
# `sh analyse.sh <out>`, <out> holding run.sh's <stage>.txt files (any of them; nodefn-<label>.txt too) and its run.log.
#
# THE RULE: no number is printed as MET or MISSED unless the row proves that its opens are what the gate asks about. Every open is
# put in ONE word from what the app and the host reported about it (README section 4):
#   revealed            the guest had the entry complete at the tap AND the container reported a live reveal (n_atTap 2, n_hLive)
#   prepared            complete at the tap, the arm has no reveal (fprep, fprepf)
#   prepared-noreveal   complete at the tap, but the container did not reveal (declined, skipped, timeout)
#   parked              the entry had been popped and was kept (n_atTap 3): a rebind, not a fresh preparation
#   landed              the tap came while the preparation was half done (n_atTap 1): the open was composed inline
#   inline-none         nothing was prepared (n_atTap 0)
#   inline-tooslow      nothing usable was prepared and the production rule had marked the kind too slow (n_tooSlowMarked; a slow call
#                       that marked nothing is not this word, it is counted in the SLOW lines)
#   dropped             the entry was kept (n_atTap 3) and the tap dropped it, so the detail was composed inline (a fault: see RETAP)
#   plain               an arm with no kinds (nat, ret) or a back or a reload
# A row takes only its OWN word (fprep: prepared, frev and revi: revealed, rev and prep: parked, B-3: landed); the others are
# counted and shown per arm, never mixed in. A row whose own opens are fewer than half of its arm is NOT MEASURED.
#
# LAUNCHES. Every number is the median of the PER-LAUNCH medians (one launch = one process, the unit of the spread). The verdict
# against a limit is made only when the limit lies outside the t-interval of the launch medians (Student, 95%); a difference of two
# arms is judged against its limit with the interval of the difference. Otherwise: NOT DISTINGUISHABLE, with how many launches per
# arm would settle it and what they cost in minutes. One launch has no spread: never a verdict.
#
# Knobs (environment): WARM=3, LIMIT_B1=100, LIMIT_B2=150 (ms, tap to data drawn, frame END), FRAME=16.7 (one frame, used when the
# run did not report the display rate: the first draw end within native s + FRAME), FETCH_DATA=100, BUDGET=100 (the owner s
# provisional call limit, ms), PARK=95, NOISE=0 (ms a no-slower-than gate tolerates), MIN_PER_LAUNCH=1.25 (the cost of a launch).
D=${1:-.}
WARM=${WARM:-3}
LIMIT_B1=${LIMIT_B1:-100}
LIMIT_B2=${LIMIT_B2:-150}
FRAME=${FRAME:-16.7}
FETCH_DATA=${FETCH_DATA:-100}
BUDGET=${BUDGET:-100}
PARK=${PARK:-95}
NOISE=${NOISE:-0}
MIN_PER_LAUNCH=${MIN_PER_LAUNCH:-1.25}
FILES=""
for f in quick back retap prep fetch browse frame; do
  [ -f "$D/$f.txt" ] && FILES="$FILES $D/$f.txt"
done
for f in "$D"/nodefn-*.txt; do
  [ -f "$f" ] && FILES="$FILES $f"
done
if [ -z "$FILES" ]; then
  echo "no results in $D"
  exit 0
fi
COMPILE=$(grep -h '^COMPILE' "$D/run.log" 2>/dev/null | head -1)
# shellcheck disable=SC2086
awk -v warm="$WARM" -v lim1="$LIMIT_B1" -v lim2="$LIMIT_B2" -v frame="$FRAME" -v fetchdata="$FETCH_DATA" \
  -v budget="$BUDGET" -v park="$PARK" -v noise="$NOISE" -v mpl="$MIN_PER_LAUNCH" -v compile="$COMPILE" '
function num(s, fld,   m) {
  if (match(s, "\"" fld "\":-?[0-9.eE]+")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:/, "", m); return m + 0 }
  return "-"
}
function str(s, fld,   m) {
  if (match(s, "\"" fld "\":\"[^\"]*\"")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:"/, "", m); sub(/"$/, "", m); return m }
  return "-"
}
function fmt(x) { return (x == "-") ? "-" : sprintf("%.1f", x) }
function srt(a, n,   i, j, t) {
  for (i = 2; i <= n; i++) { t = a[i]; for (j = i - 1; j >= 1 && a[j] > t; j--) a[j + 1] = a[j]; a[j + 1] = t }
}
function pq(a, n, p,   idx) {
  if (n == 0) return "-"
  if (p == 0.5) return (n % 2 == 1) ? a[(n + 1) / 2] : (a[n / 2] + a[n / 2 + 1]) / 2
  idx = int(p * n); if (idx < p * n) idx++
  if (idx < 1) idx = 1
  return a[idx]
}
# gadd(name, launch, value): one observation of a launch.
function gadd(nm, L, v,   c) {
  if (!((nm, L) in gc)) { gc[nm, L] = 0; glist[nm, ++gln[nm]] = L }
  c = ++gc[nm, L]; gv[nm, L, c] = v + 0
}
# gstat(name, p): the p-quantile of each launch (LM), then S_n launches, S_med the median of them, S_lo, S_hi, S_sd, S_opens.
function gstat(nm, p,   k, L, n, i, tmp, srtd, sum, mean, ss) {
  S_n = gln[nm] + 0; S_opens = 0; S_med = "-"; S_lo = "-"; S_hi = "-"; S_sd = 0
  if (S_n == 0) return 0
  for (k = 1; k <= S_n; k++) {
    L = glist[nm, k]; n = gc[nm, L]; S_opens += n
    for (i = 1; i <= n; i++) tmp[i] = gv[nm, L, i]
    srt(tmp, n)
    LM[k] = pq(tmp, n, p)
    srtd[k] = LM[k]
  }
  srt(srtd, S_n)
  S_med = pq(srtd, S_n, 0.5); S_lo = srtd[1]; S_hi = srtd[S_n]
  sum = 0; for (k = 1; k <= S_n; k++) sum += LM[k]
  mean = sum / S_n; ss = 0
  for (k = 1; k <= S_n; k++) ss += (LM[k] - mean) * (LM[k] - mean)
  S_sd = (S_n > 1) ? sqrt(ss / (S_n - 1)) : 0
  return S_n
}
function lmlist(n,   k, s) { s = ""; for (k = 1; k <= n && k <= 8; k++) s = s (k > 1 ? " " : "") sprintf("%.1f", LM[k]); return s }
# Student t, 95% two-sided, by degrees of freedom.
function tq(df) {
  if (df <= 1) return 12.7; if (df == 2) return 4.3; if (df == 3) return 3.18; if (df == 4) return 2.78; if (df == 5) return 2.57
  if (df == 6) return 2.45; if (df == 7) return 2.36; if (df <= 9) return 2.26; if (df <= 14) return 2.14; if (df <= 29) return 2.05
  return 1.96
}
# The launches per arm that would settle a gate whose number is m away from its limit, the launch-to-launch spread being sdA (and sdB).
function need(m, sdA, sdB, one,   n, h) {
  if (m <= 0) return 0
  for (n = 3; n <= 40; n++) {
    h = tq(n - 1) * sqrt(one ? sdA * sdA / n : (sdA * sdA + sdB * sdB) / n)
    if (h < m) return n
  }
  return 0
}
function minOf(a, b) { return (a < b) ? a : b }
# verdict: V (word), VH (half-width of the interval), set from the number, its spread and the launches behind it.
function verdict(num_, limit, nA, sdA, nB, sdB, one,   se, h, t) {
  VH = 0
  if (nA < 2 || (!one && nB < 2)) { V = "NOT DISTINGUISHABLE"; VW = "one launch has no spread"; return }
  se = one ? sdA / sqrt(nA) : sqrt(sdA * sdA / nA + sdB * sdB / nB)
  t = tq((one ? nA : minOf(nA, nB)) - 1)
  h = t * se; VH = h
  if (num_ + h <= limit) V = "MET"
  else if (num_ - h > limit) V = "MISSED"
  else { V = "NOT DISTINGUISHABLE"; VW = "the limit is inside " sprintf("%.1f", num_) " +- " sprintf("%.1f", h) }
}
# One gate line and its notes. units: the arms in the gate (launch cost).
function pgate(id, what, number, limit, nA, sdA, nB, sdB, one, units, opens, lmtxt,   m, n, cost) {
  verdict(number, limit, nA, sdA, nB, sdB, one)
  printf "%-6s %-66s %8s  limit %-6s %s\n", id, what, fmt(number), limit, V
  printf "         (%d launches%s, %d opens; launch medians %s; sd %.1f)\n", nA, one ? "" : " and " nB, opens, lmtxt, sdA
  if (V == "NOT DISTINGUISHABLE") {
    m = number - limit; if (m < 0) m = -m
    n = need(m, sdA, sdB, one)
    if (n == 0) printf "         %s; no launch count settles it (the number sits on the limit or the spread is large): read the launch medians\n", VW
    else {
      cost = (n - minOf(nA, one ? nA : nB)) * units * mpl
      printf "         %s; about %d launches per arm settle it (now %d): +%d x %d arms = about %.0f min\n", VW, n, minOf(nA, one ? nA : nB), n - minOf(nA, one ? nA : nB), units, cost
    }
  }
}
function pna(id, what, why) { printf "%-6s %-66s %8s  limit %-6s %-12s %s\n", id, what, "-", "-", "NOT MEASURED", why }
function karm(a) { return (a == "prep" || a == "rev" || a == "fprep" || a == "frev" || a == "revi" || a == "fprepf" || a == "frevf") }
function revarm(a) { return (a == "rev" || a == "frev" || a == "revi" || a == "frevf") }
function ownof(a) {
  if (a == "fprep" || a == "fprepf") return "prepared"
  if (a == "frev" || a == "frevf" || a == "revi") return "revealed"
  if (a == "rev" || a == "prep") return "parked"
  return "plain"
}
function howof(a, at, marked, live, landed) {
  if (!karm(a)) return "plain"
  if (at == "-") return "unknown"
  if (marked && at < 2) return "inline-tooslow"
  # The finger met a preparation (the host: a call in flight at the DOWN or the UP, the container s notPrepared skip over an entry
  # that existed at the click, or an entry half done at the click). Judged first: the guest handles the click AFTER the call, so by
  # the click the entry reads complete (at 2) and the container, which had not got it yet, did not reveal: that is a landing.
  if (landed + 0 == 1 && at >= 1) return "landed"
  if (at == 3) return "parked"
  if (at == 2) return (live + 0 > 0) ? "revealed" : (revarm(a) ? "prepared-noreveal" : "prepared")
  if (at == 1) return "landed"
  return "inline-none"
}
# isopen(step): a detail comes on screen (open, the aimed open-prep, the quick re-tap open-re).
function isopen(st) { return (st == "open" || st == "open-prep" || st == "open-re") }
function med(nm) { gstat(nm, 0.5); return S_med }
function ky(stage, arm, size, extras, step) { return stage "|" arm "|" size "|" extras "|" step }
function nmx(ku, how, metric) { return ku "~" how "~" metric }
# rowok(ku, own): the share of the arm s post-warm opens that are of the own word; sets R_tot, R_own.
function rowok(ku, own) { R_tot = wtot[ku] + 0; R_own = wc[ku, own] + 0; return (R_tot > 0 && R_own * 2 >= R_tot) }
function mixtxt(ku,   w, s, i) {
  s = ""
  for (i = 1; i <= nw; i++) { w = words[i]; if (wc[ku, w] > 0) s = s (s == "" ? "" : ", ") w " " wc[ku, w] }
  return (s == "") ? "no opens" : s
}
function framesTxt(ms) { return sprintf("%.2f", ms / frameMs) }
# kfault(message): one broken relation. kmed(key): the median of the key s data-minus-destination differences (ms).
function kfault(m) { kitfault++; kmsg[kitfault] = m }
function kmed(k,   j, n, t) {
  n = sdn[k] + 0
  for (j = 1; j <= n; j++) t[j] = sdiff[k, j]
  srt(t, n)
  return pq(t, n, 0.5)
}

BEGIN {
  nw = 8; words[1] = "revealed"; words[2] = "prepared"; words[3] = "prepared-noreveal"; words[4] = "parked"; words[5] = "landed"
  words[6] = "inline-none"; words[7] = "inline-tooslow"; words[8] = "plain"; words[9] = "unknown"; words[10] = "dropped"; nw = 10
}
/"b5":"start"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  stage = str(line, "stage"); arm = str(line, "arm"); size = str(line, "size"); extras = str(line, "extras")
  NL++; Lid = NL; lstage[Lid] = stage; larm[Lid] = arm; lsize[Lid] = size
  launches[stage, arm, size, extras]++
  d = str(line, "date"); if (!(d in dseen)) { dseen[d] = 1; ndates++; dlist = dlist (dlist == "" ? "" : ",") d }
  next
}
/"b5":"timeout"/ { timeouts++; next }
/"error"/ { print "FAILED " $0; failed++; next }
/"b1":"case"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  if (!(arm in ndarm)) { ndarm[arm] = 1; ndorder[++ndn] = arm }
  gadd("nd~" arm, Lid, num(line, "unpausedMs"))
  next
}
/"bench":"mainlog"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  k = ky(stage, arm, size, extras, "open")
  mlname[k, str(line, "maxName")]++
  if (!((k, "top") in mltop)) mltop[k, "top"] = str(line, "top")
  mlseen[k]++
  next
}
/"bench":"(open|open-prep|open-re|back|reload)"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  step = str(line, "bench"); i = num(line, "i")
  # The prep stage arms differ in their lap targets only (the tap is aimed, no delay is guessed): one key per arm and size.
  kex = (stage == "prep") ? "" : extras
  k = ky(stage, arm, size, kex, step)
  if (!(k in kseen)) { kseen[k] = 1; korder[++nk] = k; kstage[k] = stage; karm_[k] = arm; ksize[k] = size; kextras[k] = kex; kstep[k] = step }
  if (line ~ /"timeout":true/) { ktimeout[k]++; next }
  if (!((k, Lid) in kl)) { kl[k, Lid] = 1; klaunches[k]++ }
  # Cumulative counters (the guest listener): the largest seen is the run so far.
  for (m = 1; m <= 4; m++) {
    name = (m == 1) ? "n_parked" : (m == 2) ? "n_disposed" : (m == 3) ? "n_leaked" : "n_dropped"
    v = num(line, name)
    if (v != "-") { if (!((k, name) in top) || v > top[k, name]) top[k, name] = v }
  }
  if (step == "back") pops[k]++
  at = num(line, "n_atTap"); ts = num(line, "n_tooSlow"); live = num(line, "n_hLive"); lnd = num(line, "n_landed")
  # Whether the product MARKED the kind too slow, as the guest was told. A build before n_tooSlowMarked says only that a call was slow:
  # the mark is then read from the open itself (inline after a slow call), which a dropped entry looks like too.
  mk = num(line, "n_tooSlowMarked")
  marked = (mk != "-") ? (mk > 0) : (ts != "-" && ts > 0 && at < 2)
  how = isopen(step) ? howof(arm, at, marked, live, lnd) : "plain"
  # Whether the tap bound the entry the guest had (n_bound); a build that does not say it: complete or kept at the tap, and not dropped.
  bd = num(line, "n_bound")
  if (bd == "-") bd = (at != "-" && at >= 2 && num(line, "n_landedInPrep") != 1) ? 1 : 0
  # A kept entry that the tap dropped, and composed the detail inline. On the re-tap a kept entry that was bound is `parked`,
  # whatever the container skipped (it is the row s own question).
  if (at == 3 && !bd) how = "dropped"
  else if (step == "open-re" && at == 3) how = "parked"
  # The verdict of the stage retap (RETAP below): the re-taps of ALL laps, so a drop in the warm-up counts, and the opens after it.
  if (stage == "retap" && karm(arm) && (step == "open-re" || (step == "open" && i > warm))) { rtaps[k]++; rbound[k] += bd }
  # A back is of two kinds, by what the open before it was: one that bound the entry (it is parked now) or one that did not.
  atb = (step == "back") ? num(line, "n_atTapBack") : "-"
  kept = (atb == 2 || atb == 3)
  if (atb != "-") how = "after-atTap" atb
  # The sanity evidence (the KIT FAULT checks in END): every post-warm open of every arm, and any back or reload row that carries a
  # destination or a first draw (a back has none: "first draw" is any draw there).
  du = num(line, "drawnUs"); deu = num(line, "drawnEndUs"); su = num(line, "destUs"); seu = num(line, "destEndUs")
  if (isopen(step)) {
    if (i > warm) {
      sopens[k]++
      if (su == "-" || seu == "-") smissing[k]++
      if (du == "-" || deu == "-") sdatamissing[k]++
      if (su != "-" && seu != "-" && du != "-" && deu != "-") {
        sdn[k]++; sdiff[k, sdn[k]] = (deu - seu) / 1000
        if (deu - seu < -1000) sneg[k]++
        if (seu < su || deu < du) sorder[k]++
        # A REVEALED open shows its shell at the tap s own frame, the data comes after the guest s answer: the destination s first draw
        # is well before the data s (the second dry run read frev equal to its data: the probe had never run).
        if (how == "revealed") { srev[k]++; if (deu - seu < 10000) srevlate[k]++ }
      }
      if (line ~ /"firstDraw/) soldfd[k]++
    }
  } else if (line ~ /"destUs"|"destEndUs"|"firstDraw/) sbackfd[k]++
  hz = num(line, "n_hz10"); if (hz != "-" && hz > 0) { nhz++; hzs[nhz] = hz }
  # What the container reported (the host s tally): sums over the opens of a stage, for B-10.
  if (live != "-") {
    hseen[k]++
    hl[k] += live; hd[k] += num(line, "n_hDeclined"); hs[k] += num(line, "n_hSkipped"); hn[k] += num(line, "n_hNotPrepared"); ht[k] += num(line, "n_hTimeout")
    if (how == "parked" && live > 0 && i > warm) plive[k]++
  }
  # The 100 ms rows read the quick stage only (the fresh arms: every open has its own preparation windows).
  if (stage == "quick" && karm(arm) && (step == "open" || step == "open-prep")) {
    # B1 call + emit is the duration of the FRAME THAT HELD EACH CALL, looked up by the host from the guest own report of the
    # call (n_cf*: the calls of the open since the last tap, each found in the host frame log by when it ran). The window fields
    # (n_pf*: every frame between the data of the last back or reload and this tap) are the context. The first open of a launch
    # carries every call since the launch (the cold ones): its own lines.
    pmv = num(line, "n_prepMaxMs"); cfv = num(line, "n_cfMaxUs"); pfv = num(line, "n_pfMaxUs"); calls = num(line, "n_prepCalls")
    cfc = num(line, "n_cfCalls"); cff = num(line, "n_cfFound"); cfm = num(line, "n_cfMissing"); cfb = num(line, "n_cfBelow")
    sz = (size == "s") ? "simple" : "heavy"
    if (i == 1) {
      if (pmv != "-") coldCall[sz] = coldCall[sz] (coldCall[sz] == "" ? "" : " ") sprintf("%.0f", pmv)
      if (cfv != "-" && cff > 0) coldFrame[sz] = coldFrame[sz] (coldFrame[sz] == "" ? "" : " ") sprintf("%.1f", cfv / 1000)
    }
    if (calls != "-") tcalls[sz] += calls
    if (cfc != "-") {
      cfcalls[sz] += cfc; cffound[sz] += cff; cfmissing[sz] += cfm; cfbelow[sz] += cfb; cfseen[sz]++
      if (!((sz, Lid) in cfL)) { cfL[sz, Lid] = 1; cflaunch[sz]++ }
    }
    v = num(line, "n_prepOver100"); if (v != "-") over100call[sz] += v
    v = num(line, "n_pfOver100"); if (v != "-") over100frame[sz] += v
    v = num(line, "n_pfOver200"); if (v != "-") over200frame[sz] += v
    v = num(line, "n_pfFrames"); if (v != "-") tframes[sz] += v
    if (i > 1) {
      if (pmv != "-") { gadd("pm~" sz, Lid, pmv); if (!(("pmmax", sz) in pmx) || pmv > pmx["pmmax", sz]) pmx["pmmax", sz] = pmv }
      # An open whose calls were found: the longest of the frames of its calls. An open with no call found says nothing (never a 0).
      if (cfv != "-" && cff > 0) {
        gadd("pf~" sz, Lid, cfv / 1000)
        if (heavyN[sz] < 80) { heavyN[sz]++; heavyList[sz, heavyN[sz]] = cfv / 1000 }
        if (!(("pfmax", sz) in pmx) || cfv / 1000 > pmx["pfmax", sz]) pmx["pfmax", sz] = cfv / 1000
      }
    }
  }
  # The calls over twice the limit seen in a launch so far (an open reports the calls since the last tap): how many slow calls the
  # production rule needed before it marked the kind is READ here, not assumed (one marked it in the second dry run, two do now).
  if (karm(arm) && isopen(step)) {
    for (cc = 0; cc < 8; cc++) {
      v = num(line, "n_pcm" cc)
      if (v != "-" && v > 2 * budget) {
        slowseen[k, Lid]++; slowcalls[k]++
        if (slowseen[k, Lid] == 1) slowlaunches[k]++
        if (slowcalls[k] <= 12) slowtxt[k] = slowtxt[k] " " i ":" v
      }
    }
  }
  if (karm(arm) && isopen(step) && marked) {
    if (!((k, Lid) in tsL)) {
      tsL[k, Lid] = 1; tsn[k]++; if (!(k in tsfirst) || i < tsfirst[k]) tsfirst[k] = i
      sc = slowseen[k, Lid] + 0
      if (!(k in tsslowmin) || sc < tsslowmin[k]) tsslowmin[k] = sc
      if (!(k in tsslowmax) || sc > tsslowmax[k]) tsslowmax[k] = sc
    }
    v = num(line, "n_tooSlowMs"); if (v != "-" && (!(k in tsms) || v > tsms[k])) tsms[k] = v
  }
  if (i > warm || step == "reload") {
    wtot[k]++; wc[k, how]++
    # ALL times of an open are the host, microseconds on one monotonic clock, from the UP: the draw of the data (start, frame end) and
    # the first draw of the DESTINATION (start, frame end). `click` is the guest own mark (wall-clock ms): the wait only.
    dr = (du == "-") ? "-" : du / 1000; de = (deu == "-") ? "-" : deu / 1000
    fd = (su == "-") ? "-" : su / 1000; fe = (seu == "-") ? "-" : seu / 1000
    cl = num(line, "click"); wu = num(line, "n_upLeftUs")
    # hh 3: a back whose open had bound the entry (n_atTapBack 2 or 3): the backs that park one, what B-4 asks about.
    for (hh = 1; hh <= 3; hh++) {
      w2 = (hh == 1) ? how : (hh == 2) ? "all" : "after-kept"
      if (hh == 3 && !kept) continue
      if (dr != "-") gadd(nmx(k, w2, "drawn"), Lid, dr)
      if (de != "-") gadd(nmx(k, w2, "dEnd"), Lid, de)
      if (fd != "-") gadd(nmx(k, w2, "first"), Lid, fd)
      if (fe != "-") gadd(nmx(k, w2, "fEnd"), Lid, fe)
      if (cl != "-") gadd(nmx(k, w2, "click"), Lid, cl)
      if (wu != "-") gadd(nmx(k, w2, "upleft"), Lid, wu / 1000)
      # What the guest still did after the back s own frame (B5Probes.kt, BackFrames): the shell of the popped detail composes there.
      afm = num(line, "n_afterMaxUs")
      if (afm != "-") {
        gadd(nmx(k, w2, "afMax"), Lid, afm / 1000)
        gadd(nmx(k, w2, "afSum"), Lid, num(line, "n_afterSumUs") / 1000)
        gadd(nmx(k, w2, "afOwn"), Lid, num(line, "n_afterOwnUs") / 1000)
        v = num(line, "n_afterEndUs"); if (v > 0) gadd(nmx(k, w2, "afEnd"), Lid, v / 1000)
      }
    }
    if (dr != "-" && fd != "-") { paired[k]++; if (dr - fd > 8) shellFirst[k]++ }
    v = num(line, "n_aimMissed"); if (v != "-") aimmissed[k] += v
    v = num(line, "n_aimed"); if (v != "-") aimed_[k] += v
    v = num(line, "n_prepMaxMs"); if (v != "-") gadd(nmx(k, "all", "prepmax"), Lid, v)
    v = num(line, "n_prepCalls"); if (v != "-") gadd(nmx(k, "all", "prepcalls"), Lid, v)
    v = num(line, "n_landedInPrep"); if (v != "-") landed[k] += v
    v = num(line, "n_mainBusyUs"); if (v != "-") gadd(nmx(k, "all", "busy"), Lid, v / 1000)
    v = num(line, "n_mainMaxUs"); if (v != "-") gadd(nmx(k, "all", "maxmsg"), Lid, v / 1000)
    v = num(line, "n_mainFrameUs"); if (v != "-") gadd(nmx(k, "all", "framemsg"), Lid, v / 1000)
  }
  next
}
END {
  frameMs = frame + 0
  if (nhz > 0) { for (q = 1; q <= nhz; q++) hzsorted[q] = hzs[q]; srt(hzsorted, nhz); frameMs = 10000 / pq(hzsorted, nhz, 0.5); hzTxt = sprintf("display %.1f Hz, one frame = %.1f ms", pq(hzsorted, nhz, 0.5) / 10, frameMs) }
  else hzTxt = "display rate not reported: one frame taken as " frame " ms (FRAME)"
  if (ndates > 1) {
    print "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS: " dlist
    print "!! (an earlier run next to this one? run.sh moves an old out/ aside; do not read these as one run)"
  } else if (ndates == 1) {
    print "-- run date: " dlist
  }
  print "-- " hzTxt
  if (compile == "") print "-- compile state of the app: NOT RECORDED (no COMPILE line in run.log)"
  else print "-- compile state of the app: " substr(compile, index(compile, " ") + 1)
  if (failed) print "!! FAILED lines: " failed
  if (timeouts) print "!! TIMEOUTS: " timeouts " launches ended by the launch timeout"
  print ""
  # ---- THE OWN CHECK OF THE KIT, on this very output. A relation that must hold if the kit measures what it says is asserted here; when
  # one is broken the output carries `KIT FAULT` lines and NO verdicts (the numbers below are then printed as information only).
  print "== sanity (relations the kit asserts on this output; a broken one is printed as a fault of the kit, and then there are no verdicts)"
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (isopen(kstep[k])) {
      a = karm_[k]; id = kstage[k] " " a " " ksize[k]
      if (sopens[k] == 0) continue
      if (smissing[k] > 0) kfault(sprintf("%s: %d of %d post-warm opens carry no destination first draw (destUs, destEndUs)%s", id, smissing[k], sopens[k], (soldfd[k] > 0) ? "; these lines carry the OLD firstDraw, which is ANY draw of the window after the UP (a press highlight, a ripple, the list s own frame): it is not the destination s first draw" : ""))
      if (sdatamissing[k] > 0) kfault(sprintf("%s: %d of %d post-warm opens carry no drawnUs/drawnEndUs (microseconds on the kit s clock): an older build", id, sdatamissing[k], sopens[k]))
      if (sneg[k] > 0) kfault(sprintf("%s: in %d of %d opens the destination s first draw ENDS AFTER the data s draw ends: the destination is drawn no later than its own data", id, sneg[k], sdn[k]))
      if (srevlate[k] > 0) kfault(sprintf("%s: in %d of %d REVEALED opens the destination s first draw is less than 10 ms before its data (a revealed open puts the shell on screen at the tap s own frame, well before the data: the destination probe did not see the shell)", id, srevlate[k], srev[k]))
      if (sorder[k] > 0) kfault(sprintf("%s: in %d opens a frame ends before it starts", id, sorder[k]))
      if (sdn[k] > 0) {
        md = kmed(k)
        # nat, ret: one frame composes both, the destination s first draw IS the data s draw (the same frame, two messages apart).
        # fprep, prep: a prepared entry bound at the click and not revealed shows its content at once: near its data (one frame).
        if ((a == "nat" || a == "ret") && (md > 3 || md < -3)) {
          kfault(sprintf("%s: the destination first draws %.1f ms from its data on an arm that composes both in one frame (median of %d opens; must be within 3 ms)", id, md, sdn[k]))
        } else if ((a == "fprep" || a == "prep") && md > frameMs + 2) {
          kfault(sprintf("%s: the destination first draws %.1f ms before its data on a prepared, unrevealed open (median of %d opens; must be within one frame, %.1f ms)", id, md, sdn[k], frameMs))
        } else {
          printf "SANE   %-7s %-6s %s: data minus destination first draw (frame ends), median %.1f ms over %d opens\n", kstage[k], a, ksize[k], md, sdn[k]
        }
      }
    } else if (sbackfd[k] > 0) kfault(sprintf("%s %s %s %s rows carry a first draw or a destination (%d lines): a back or a reload has none (any draw of the window would be a press highlight)", kstage[k], karm_[k], ksize[k], kstep[k], sbackfd[k]))
  }
  for (z = 1; z <= 2; z++) {
    sz = (z == 1) ? "simple" : "heavy"
    if (tcalls[sz] > 0 && cfseen[sz] == 0) kfault(sprintf("100ms %s: %d preparation calls were reported and the host s log has no call-to-frame lookup (n_cf*): an older build, whose window of frames missed the frames that held the calls (the dry run read call + emit 0.0 and MET)", sz, tcalls[sz]))
    if (cfcalls[sz] > 0) {
      if (cffound[sz] == 0) kfault(sprintf("100ms %s: %d preparation calls were reported and NO frame of the host s log holds any of them (the windows miss the frames of the calls)", sz, cfcalls[sz]))
      else if (cfmissing[sz] * 4 > cfcalls[sz]) kfault(sprintf("100ms %s: %d of %d preparation calls have no frame (more than a quarter: the frame log and the calls are not on one clock)", sz, cfmissing[sz], cfcalls[sz]))
      else printf "SANE   100ms %s: %d of %d preparation calls found in the host s frame log\n", sz, cffound[sz], cfcalls[sz]
      if (cfbelow[sz] > 0) kfault(sprintf("100ms %s: for %d calls the frame that holds the call is SHORTER than the call alone (call + emit below the call): impossible", sz, cfbelow[sz]))
    }
  }
  if (kitfault == 0) print "SANE   (no relation is broken)"
  else {
    for (q = 1; q <= kitfault; q++) print "KIT FAULT " kmsg[q]
    print "!! KIT FAULT: " kitfault " relation(s) broken. The numbers below are printed for information; there are NO VERDICTS (MET, MISSED or a difference) on this output."
  }
  print ""
  print "== arms (ms from the tap s UP, microseconds on one monotonic clock; every metric is the median of the per-launch medians;"
  print "==       dEnd = data drawn, END of the frame message; fEnd = the DESTINATION s first draw (the first frame in which a node of the"
  print "==       destination is drawn), END of the frame message; - on a back or a reload (no destination); neither is the frame PRESENTED)"
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    gstat(nmx(k, "all", "dEnd"), 0.5); dm = S_med; dn = S_n; dsd = S_sd
    if (dn == 0) { gstat(nmx(k, "all", "drawn"), 0.5); dm = S_med; dn = S_n; dsd = S_sd; dlab = "drawn(start)" } else dlab = "dEnd"
    gstat(nmx(k, "all", "fEnd"), 0.5); fm = S_med
    printf "%-7s %-6s %s %-14s %-10s launches=%d opens=%-3d %s p50 %s (sd %.1f)  fEnd p50 %s", kstage[k], karm_[k], ksize[k], ex, kstep[k], klaunches[k], wtot[k] + 0, dlab, fmt(dm), dsd, fmt(fm)
    gstat(nmx(k, "all", "prepcalls"), 0.5)
    if (S_n > 0) printf "  prep calls/open %s", fmt(S_med)
    if (ktimeout[k]) printf "  TIMEOUTS %d", ktimeout[k]
    printf "\n"
  }
  print ""
  print "== how each open was opened (post warm-up; the rows below take only their own kind, the others are only counted here)"
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (!isopen(kstep[k])) continue
    if (!karm(karm_[k])) continue
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    if (kstep[k] == "open-re") ex = "re-tap"
    printf "OPENS  %-7s %-6s %s %-14s %s\n", kstage[k], karm_[k], ksize[k], ex, mixtxt(k)
    if (plive[k] > 0) printf "         (%d of the parked opens were also revealed live by the container)\n", plive[k]
    # The older proxy, for every reveal row: the shell was drawn before the data (the first draw more than 8 ms before the data draw).
    if (revarm(karm_[k]) && paired[k] > 0) printf "         shell drawn before the data on %d of %d opens (the proxy; the container s own counts above are the proof)\n", shellFirst[k] + 0, paired[k]
    own = ownof(karm_[k])
    if (kstep[k] == "open" && wtot[k] > 0 && wc[k, own] * 2 < wtot[k]) printf "!! %s %s %s: only %d of %d opens were %s: the rows of this arm are NOT MEASURED\n", kstage[k], karm_[k], ksize[k], wc[k, own] + 0, wtot[k], own
  }
  print ""
  if (kitfault > 0) {
    print "== gates, the 100 ms, too-slow kinds, the main thread: NOT PRINTED (KIT FAULT above: no verdicts on this output)"
  } else {
  print "== gates (docs/SHOW_BEFORE_COMPUTE.md section 7, (B) Open)"
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    lim = (z == 1) ? lim1 : lim2; gid = (z == 1) ? "1" : "2"
    nat = ky("quick", "nat", s, "", "open"); fp = ky("quick", "fprep", s, "", "open"); fr = ky("quick", "frev", s, "", "open")
    # B-1 / B-2: the data drawn (frame END), the FRESH reveal arm, its revealed opens only.
    what = sz " open, tap to data drawn, frame end (frev: fresh, revealed opens)"
    if (!rowok(fr, "revealed")) pna("B-" gid, what, "frev: " R_own " of " R_tot " opens were revealed (" mixtxt(fr) ")")
    else {
      gstat(nmx(fr, "revealed", "dEnd"), 0.5)
      if (S_n == 0) pna("B-" gid, what, "the host reported no drawnEnd (an older build?)")
      else pgate("B-" gid, what, S_med, lim, S_n, S_sd, 0, 0, 1, 1, S_opens, lmlist(S_n))
    }
    ref = ""
    gstat(nmx(nat, "all", "dEnd"), 0.5); ref = ref sprintf("native %s (%d)", fmt(S_med), S_opens)
    if (rowok(fp, "prepared")) { gstat(nmx(fp, "prepared", "dEnd"), 0.5); ref = ref sprintf(", fresh prepared, no reveal %s (%d)", fmt(S_med), S_opens) }
    pk = ky("back", "rev", s, "", "open")
    if (rowok(pk, "parked")) { gstat(nmx(pk, "parked", "dEnd"), 0.5); ref = ref sprintf(", PARKED rebinds (rev) %s (%d)", fmt(S_med), S_opens) }
    else ref = ref ", parked rebinds (rev): " mixtxt(pk)
    printf "         for reference, p50 ms (opens): %s; expected %s with the reveal\n", ref, (z == 1) ? "120-150" : "225-275"
    # B-1r / B-2r: the first draw END over native s, in ms and in frames.
    what = sz ": destination first draw end over native (frev, revealed; draw end, not presented)"
    if (!rowok(fr, "revealed")) pna("B-" gid "r", what, "frev: " R_own " of " R_tot " opens were revealed (" mixtxt(fr) ")")
    else {
      gstat(nmx(fr, "revealed", "fEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(nat, "all", "fEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
      if (an == 0 || bn == 0) pna("B-" gid "r", what, "no destEndUs on one side (native: " bn " launches; frev: " an ")")
      else {
        pgate("B-" gid "r", what, am_ - bm, frame, an, asd, bn, bsd, 0, 2, aop, alm)
        printf "         first draws in frames (end): native %s, reveal %s, difference %s frame(s); one frame = %.1f ms, a limit on the frame grid: one frame late passes, one frame + 1 ms does not\n", framesTxt(bm), framesTxt(am_), framesTxt(am_ - bm), frameMs
      }
    }
    what = sz ": data as B-" gid " (frame end)"
    printf "%-6s %s: see B-%s above (the same number)\n", "B-" gid "r", what, gid
  }
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    nf = ky("fetch", "natf", s, "", "open"); rf = ky("fetch", "frevf", s, "", "open"); pf_ = ky("fetch", "fprepf", s, "", "open")
    what = sz ": destination first draw end over native,detailfetch (frevf, revealed)"
    if (!rowok(rf, "revealed")) { pna("B-1f", what, "frevf: " R_own " of " R_tot " opens were revealed (" mixtxt(rf) ")") ; pna("B-1f", sz ": data drawn over native,detailfetch", "same") }
    else {
      gstat(nmx(rf, "revealed", "fEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(nf, "all", "fEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
      if (an == 0 || bn == 0) pna("B-1f", what, "an arm has no opens (stage fetch)")
      else {
        pgate("B-1f", what, am_ - bm, frame, an, asd, bn, bsd, 0, 2, aop, alm)
        printf "         first draws in frames: native %s, reveal %s\n", framesTxt(bm), framesTxt(am_)
      }
      gstat(nmx(rf, "revealed", "dEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(nf, "all", "dEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
      if (an == 0 || bn == 0) pna("B-1f", sz ": data drawn over native,detailfetch", "an arm has no opens (stage fetch)")
      else pgate("B-1f", sz ": data drawn end over native,detailfetch (frevf, revealed)", am_ - bm, fetchdata, an, asd, bn, bsd, 0, 2, aop, alm)
    }
    # B-6: reported, never judged: detailfetch against the same fresh prepared arm without it.
    qp = ky("quick", "fprep", s, "", "open")
    if (rowok(pf_, "prepared") && rowok(qp, "prepared")) {
      gstat(nmx(pf_, "prepared", "dEnd"), 0.5); x1 = S_med
      gstat(nmx(qp, "prepared", "dEnd"), 0.5); x2 = S_med
      printf "B-6    %-66s %8s  reported      (fprepf minus fprep, fresh prepared opens only, p50 ms)\n", sz ": detailfetch against prepkind", fmt(x1 - x2)
    } else printf "B-6    %-66s %8s  reported      NOT MEASURED (needs fetch and quick, fresh prepared opens)\n", sz ": detailfetch against prepkind", "-"
  }
  # B-3: a tap while a preparation runs. The tap is AIMED from the guest s frames (no delay is guessed); an open counts only when
  # the host saw the finger meet a preparation (a call in flight at the DOWN or the UP, or the container s notPrepared skip over an
  # entry that existed at the click: word `landed`), against the same steps without preparation (ret, navprep: aimed at the first
  # frame by the same rule). The production row is revi (the idle gate, the host s signals); rev (no gate) is reported.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    base = ky("prep", "ret", s, "", "open-prep")
    gstat(nmx(base, "all", "dEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd; bop = S_opens
    gstat(nmx(base, "all", "click"), 0.5); bclick = S_med
    for (rr = 1; rr <= 2; rr++) {
      arm3 = (rr == 1) ? "rev" : "revi"
      prod = (arm3 == "revi")
      kk = ky("prep", arm3, s, "", "open-prep")
      what = sz ": " (prod ? "PRODUCTION gate (idle + signals)" : "no gate (reported)") ", tap aimed at a preparation, landed, minus none"
      if (wtot[kk] == 0) { pna("B-3", what, prod ? "no open-prep was run (stage prep)" : "the kit does not run the no-gate arm (it landed 2 of 33 and 1 of 33 taps in the second dry run); the production row is the one B-3 judges"); continue }
      if (wc[kk, "landed"] == 0) { pna("B-3", what, "no tap landed in a preparation in " klaunches[kk] " launch(es) (" wtot[kk] " opens: " mixtxt(kk) "; aim missed " aimmissed[kk] + 0 " times): the aim from the frames found no call to meet"); continue }
      gstat(nmx(kk, "landed", "dEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(kk, "landed", "click"), 0.5); aclick = S_med
      gstat(nmx(kk, "landed", "upleft"), 0.5); aleft = S_med
      if (bn == 0) { pna("B-3", what, "the baseline (ret, navprep) was not run"); continue }
      if (prod) pgate("B-3", what, am_ - bm, noise, an, asd, bn, bsd, 0, 2, aop, alm)
      else { printf "%-6s %-66s %8s  limit %-6s %-12s (%d landed opens of %d; launch medians %s; sd %.1f)\n", "B-3", what, fmt(am_ - bm), noise, "REPORTED", wc[kk, "landed"], wtot[kk], alm, asd }
      printf "         landed %d of %d opens in %d launch(es), the other opens of this row: %s; aim missed %d times\n", wc[kk, "landed"], wtot[kk], klaunches[kk], mixtxt(kk), aimmissed[kk] + 0
      printf "         the wait the tap saw: the guest was busy %s ms after the UP (landed opens, median); click minus tap %s ms landed against %s ms without preparation\n", fmt(aleft), fmt(aclick), fmt(bclick)
    }
  }
  # B-4: back through the host (the system back key, bench sysback), against retainhost as shipped. Judged on the backs that PARK an
  # entry only (n_atTapBack 2 or 3); a back after an inline open parks nothing and is the ret arm s own back.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    rt = ky("back", "ret", s, "", "back")
    gstat(nmx(rt, "all", "dEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
    for (a = 1; a <= 2; a++) {
      arm = (a == 1) ? "prep" : "rev"
      kb = ky("back", arm, s, "", "back")
      what = sz ": back that parks an entry (system back), " arm " minus retainhost"
      gstat(nmx(kb, "all", "dEnd"), 0.5); allb = S_opens
      gstat(nmx(kb, "after-kept", "dEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      if (allb == 0 || bn == 0) pna("B-4", what, "stage back was not run for both arms")
      else if (an == 0) pna("B-4", what, "none of the " allb " backs parked an entry (n_atTapBack 2 or 3): " ((wc[kb, "plain"] > 0) ? "the rows do not say what was open before them, an older build" : "the opens before them were inline"))
      else pgate("B-4", what, am_ - bm, noise, an, asd, bn, bsd, 0, 2, aop, alm)
      # The same backs split by the open before them (n_atTap: 2 or 3 bound the kept entry, 0 or 1 left nothing to park).
      byOpen = ""
      for (v = 0; v <= 3; v++) {
        gstat(nmx(kb, "after-atTap" v, "dEnd"), 0.5)
        if (S_n > 0) byOpen = byOpen sprintf("%sn_atTap %d: %s ms (%d backs, %d launches)", (byOpen == "" ? "" : "; "), v, fmt(S_med), S_opens, S_n)
      }
      if (byOpen != "") printf "         %s %s backs by the open before: %s\n", sz, arm, byOpen
    }
  }
  # AFTER: the work a back moved out of its own frame (the popped detail s shell, composed when the list is on screen). Reported.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    for (a = 1; a <= 3; a++) {
      arm = (a == 1) ? "ret" : (a == 2) ? "prep" : "rev"
      kb = ky("back", arm, s, "", "back"); wd = (arm == "ret") ? "all" : "after-kept"
      if (wtot[kb] + 0 == 0) { if (a == 1) printf "AFTER  %s: NOT MEASURED (stage back was not run)\n", sz; continue }
      own = med(nmx(kb, wd, "afOwn")); mx = med(nmx(kb, wd, "afMax")); an = S_n; aop = S_opens; alm = lmlist(S_n)
      if (an == 0) { printf "AFTER  %s %-4s: NOT MEASURED (no %s with n_after* fields: an older build, or no back parked an entry)\n", sz, arm, (arm == "ret") ? "back" : "back that parked an entry"; continue }
      sm = med(nmx(kb, wd, "afSum")); en = med(nmx(kb, wd, "afEnd")); ln_ = S_opens
      printf "AFTER  %s %-4s: the guest after the back s own frame (%s ms): longest frame p50 %s ms (launch medians %s), all of them %s ms, the last frame of 8 ms or more ends %s ms after the UP (%d of %d backs have one; %d launches)   reported\n", sz, arm, fmt(own), fmt(mx), alm, fmt(sm), fmt(en), ln_, aop, an
    }
  }
  # RETAP: a row tapped as soon as the back drew the list (stage retap, bench sysretap). The times are reported: what a user who is that
  # quick gets. One line is JUDGED: every re-tap and every open after the warm-up binds the kept entry. #589 first dropped it at every
  # quick tap; the first drop came in the warm-up laps, so the table said only `inline-none` and nothing failed.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    kr = ky("retap", "ret", s, "", "open-re")
    bm = med(nmx(kr, "all", "dEnd")); bn = S_n; bclick = med(nmx(kr, "all", "click"))
    if (bn == 0) { printf "RETAP  %s: NOT MEASURED (stage retap was not run: `run.sh --continue retap`)\n", sz; continue }
    for (a = 1; a <= 2; a++) {
      arm = (a == 1) ? "prep" : "rev"
      kk = ky("retap", arm, s, "", "open-re"); ko = ky("retap", arm, s, "", "open")
      am_ = med(nmx(kk, "all", "dEnd")); an = S_n; aop = S_opens; alm = lmlist(S_n)
      if (an == 0) { printf "RETAP  %s %-4s: NOT MEASURED (the arm has no re-tap)\n", sz, arm; continue }
      vv = (rbound[kk] == rtaps[kk] && rbound[ko] == rtaps[ko]) ? "MET" : "MISSED"
      printf "RETAP  %s %-4s: the kept entry was bound on %d of %d re-taps and on %d of %d opens after warm-up   %s\n", sz, arm, rbound[kk], rtaps[kk], rbound[ko], rtaps[ko], vv
      if (vv == "MISSED") printf "!! RETAP %s %s: MISSED. A person who browses quickly gets the detail composed at the tap instead of the kept one%s\n", sz, arm, (tsn[ko] + tsn[kk] > 0) ? " (the kind was marked too slow in this stage: see TOOSLOW)" : ""
      aclick = med(nmx(kk, "all", "click")); kbm = med(nmx(kk, "parked", "dEnd")); dbm = med(nmx(kk, "dropped", "dEnd")); obm = med(nmx(ko, "parked", "dEnd"))
      printf "RETAP  %s %-4s: tap to data drawn, frame end, %s ms (launch medians %s; %d taps, %d launches); minus retainhost s re-tap (%s ms) %s ms   reported\n", sz, arm, fmt(am_), alm, aop, an, fmt(bm), fmt(am_ - bm)
      printf "         the kept entry was bound on %d of %d taps (%s ms; an ordinary tap later on: %s ms), dropped at the tap on %d (%s ms); the tap waited %s ms for the guest, retainhost s %s ms\n", wc[kk, "parked"] + 0, wtot[kk], fmt(kbm), fmt(obm), wc[kk, "dropped"] + 0, fmt(dbm), fmt(aclick), fmt(bclick)
      if (wc[kk, "parked"] + wc[kk, "dropped"] < wtot[kk]) printf "         the other taps: %s\n", mixtxt(kk)
    }
  }
  pna("B-5", "the generated inertness tests, zero calls out", "a JVM test (keliver-nav-testing), not a phone measurement")
  pna("B-7", "iOS simulator, the same arms", "needs the iOS bench (not in this kit; B4g and ios-host.yml)")
  pna("B-8", "layout shift (I4b), largest move of a first-viewport node", "needs frame-by-frame node bounds; no probe in this kit")
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ko = ky("browse", "rev", s, "", "open"); kb = ky("browse", "rev", s, "", "back")
    n = pops[kb] + 0
    if (n == 0) { pna("B-9", sz ": detail kind parks / pops over the browsing script", "browse was not run"); continue }
    if (tsn[ko] > 0) { pna("B-9", sz ": detail kind parks / pops over the browsing script", "the production rule marked the kind too slow in " tsn[ko] " of " klaunches[ko] " launches, so its opens were INLINE and nothing was parked as designed (see TOOSLOW): not measured, not a verdict"); continue }
    p = 100 * top[ko, "n_parked"] / n
    printf "B-9    %-66s %7.1f%%  limit %s%%   %-12s (%d pops; parked %s, disposed %s, leaked %s, dropped %s)\n", sz ": detail kind parks / pops, browsing script", p, park, (p >= park) ? "MET" : "MISSED", n, top[ko, "n_parked"] + 0, top[ko, "n_disposed"] + 0, top[ko, "n_leaked"] + 0, top[ko, "n_dropped"] + 0
  }
  # B-10: the reveal outcomes over the browsing script, from the container s own reports (the host s tally).
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ko = ky("browse", "rev", s, "", "open")
    if (hseen[ko] == 0) { pna("B-10", sz ": reveal outcomes over the script", "browse was not run, or the host reported no reveal counts"); continue }
    if (tsn[ko] > 0) { pna("B-10", sz ": reveal outcomes over the script", "the production rule marked the kind too slow in " tsn[ko] " of " klaunches[ko] " launches, so its opens were INLINE and no reveal was tried (see TOOSLOW): not measured, not a verdict"); continue }
    vv = (ht[ko] == 0 && hd[ko] == 0) ? "MET" : "MISSED"
    printf "B-10   %-66s %8s  limit %-6s %-12s (%d opens: live %d, declined %d, timeouts %d, skipped notPrepared %d of %d skipped)\n", sz ": no revealTimeout, no cancelTimeout, no decline (the script opens one kind)", "-", "0", vv, hseen[ko], hl[ko], hd[ko], ht[ko], hn[ko], hs[ko]
  }
  # The 100 ms: call + emit (the guest frames of the preparation window, upper bound) and the call alone (the listener, ms, lower bound).
  print ""
  print "== the 100 ms (call + emit: the duration of the guest FRAME that held each preparation call, found in the host s log of sendFrame by when the call"
  print "==   ran: the call, the compose around it and the batch it sends, on the kit s monotonic clock in microseconds to tenths. It can hold other work of that"
  print "==   frame: an UPPER bound. Call only: keliver-nav s own clock in whole ms, truncated: a LOWER bound. A frame is never shorter than the call it holds, and"
  print "==   a row with no call found is NOT MEASURED, never MET.) The verdict is B1 s: the p90 of the largest of an open s calls, in EVERY launch."
  for (z = 1; z <= 2; z++) {
    sz = (z == 1) ? "simple" : "heavy"
    if (tcalls[sz] == 0 && cfcalls[sz] == 0) { pna("100ms", sz ": preparation calls", "no preparation call was reported (no kind arm ran)"); continue }
    printf "100ms  %s: calls reported %d (frame found for %d, none for %d); call only > 100 ms: %d; the window frames between a back or reload and the tap: %d (> 100 ms: %d, > 200 ms: %d)\n", sz, cfcalls[sz] + 0, cffound[sz] + 0, cfmissing[sz] + 0, over100call[sz] + 0, tframes[sz] + 0, over100frame[sz] + 0, over200frame[sz] + 0
    gstat("pf~" sz, 0.9)
    if (S_n == 0 || cffound[sz] == 0) pna("100ms", sz ": call + emit", "no preparation call was found in a frame (never MET without a measurement)")
    else if (S_n < cflaunch[sz]) pna("100ms", sz ": call + emit", "only " S_n " of " cflaunch[sz] " launches have a call found in a frame (never MET on part of the launches)")
    else {
      worst = S_hi; bad = 0; for (k2 = 1; k2 <= S_n; k2++) if (LM[k2] > budget) bad++
      vv = (bad == 0) ? "MET" : "MISSED"
      printf "100ms  %-66s %8s  limit %-6s %-12s (%d launches, %d opens with a call found; p90 per launch %s; the largest single frame %s ms)\n", sz ": call + emit, p90 of an open s largest call frame, every launch", fmt(worst), budget, vv, S_n, S_opens, lmlist(S_n), fmt(pmx["pfmax", sz])
    }
    gstat("pm~" sz, 0.9)
    if (S_n > 0) printf "100ms  %s: call only (lower bound, whole ms): p90 per launch %s; the largest %s ms\n", sz, lmlist(S_n), fmt(pmx["pmmax", sz])
    if (coldCall[sz] != "" || coldFrame[sz] != "") printf "100ms  %s: the first cold call after launch (open 1 of each launch): call only %s ms; frames since launch, longest, %s ms (this one holds the list s load)\n", sz, (coldCall[sz] == "") ? "-" : coldCall[sz], (coldFrame[sz] == "") ? "-" : coldFrame[sz]
    if (sz == "heavy" && heavyN[sz] > 0) {
      s2 = ""; for (j = 1; j <= heavyN[sz]; j++) hl_[j] = heavyList[sz, j]
      srt(hl_, heavyN[sz])
      for (j = heavyN[sz]; j >= 1 && j > heavyN[sz] - 12; j--) s2 = s2 sprintf("%.1f ", hl_[j])
      printf "100ms  heavy: every window s longest frame, %d of them, the 12 largest (ms): %s\n", heavyN[sz], s2
    }
  }
  # The slow calls, apart from what the rule made of them: one alone marks nothing (the garbage collector runs in one preparation of a
  # dozen on the A12, at the same open of every launch).
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (slowcalls[k] + 0 == 0) continue
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    printf "SLOW   %s %s %s %s: %d call(s) over %d ms in %d of %d launches (open:ms%s%s); the kind was marked too slow in %d\n", kstage[k], karm_[k], ksize[k], ex, slowcalls[k], 2 * budget, slowlaunches[k], klaunches[k], slowtxt[k], (slowcalls[k] > 12) ? " ..." : "", tsn[k] + 0
  }
  # Kinds the production rule marked too slow, and what a user then gets.
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (tsn[k] + 0 == 0) continue
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    nslow = (tsslowmin[k] == tsslowmax[k]) ? sprintf("%d", tsslowmin[k]) : sprintf("%d to %d", tsslowmin[k], tsslowmax[k])
    printf "TOOSLOW %s %s %s %s: in %d of %d launches the production rule marked the kind too slow, after %s slow call(s) (a call over twice the %s ms limit; the longest %s ms, first seen at open %s; the rule is the build s own, this is the number the launches show); from then on its opens are INLINE: %d opens (%s). A user then gets an ordinary open (the detail composed at the tap, no reveal) for the rest of the session. This is an answer, not a fault of the kit; a launch like this one measures NO reveal outcome (B-9 and B-10 say NOT MEASURED for it).\n", kstage[k], karm_[k], ksize[k], ex, tsn[k], klaunches[k], nslow, budget, fmt(tsms[k]), tsfirst[k], wc[k, "inline-tooslow"] + 0, mixtxt(k)
  }
  # What the main thread did in the tap s frame (stage frame).
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (kstage[k] != "frame" || kstep[k] != "open") continue
    gstat(nmx(k, "all", "busy"), 0.5); if (S_n == 0) continue
    b1 = S_med
    gstat(nmx(k, "all", "maxmsg"), 0.5); b2 = S_med
    gstat(nmx(k, "all", "framemsg"), 0.5); b3 = S_med
    best = ""; bn2 = 0
    for (key2 in mlname) { split(key2, kp, SUBSEP); if (kp[1] == k && mlname[key2] > bn2) { bn2 = mlname[key2]; best = kp[2] } }
    printf "FRAME  %-6s %s: main-thread messages from the tap to the frame of its first draw: busy p50 %s ms, longest message p50 %s ms, the frame s own %s ms; longest most often: %s (%d of %d); e.g. %s\n", karm_[k], ksize[k], fmt(b1), fmt(b2), fmt(b3), best, bn2, mlseen[k], mltop[k, "top"]
  }
  }
  print ""
  print "== generated node functions (the heavy shell composed in one go, x=b1,heavy, by the installed builds)"
  if (ndn < 2) {
    print "NODEFN NOT MEASURED: " (ndn + 0) " build(s) in the results; run `LABEL=main`, `LABEL=direct-stubs` and `LABEL=main2` (run.sh --continue nodefn), each after installing its APK and the profile"
  } else {
    # Baseline: every main* launch pooled (main, main2); the other build: direct-stubs (or the first other label).
    other = ""
    for (q = 1; q <= ndn; q++) if (ndorder[q] !~ /^main/) { other = ndorder[q]; break }
    if (other == "") print "NODEFN NOT MEASURED: only main builds in the results (no direct-stubs)"
    else {
      mp = 0
      for (q = 1; q <= ndn; q++) if (ndorder[q] ~ /^main/) { nmv = "nd~" ndorder[q]; for (kk2 = 1; kk2 <= gln[nmv]; kk2++) { L2 = glist[nmv, kk2]; for (c2 = 1; c2 <= gc[nmv, L2]; c2++) gadd("nd~mainpool", ++mp, gv[nmv, L2, c2]) } }
      gstat("nd~mainpool", 0.5); mn = S_n; mm = S_med; msd = S_sd
      gstat("nd~" other, 0.5); on = S_n; om = S_med; osd = S_sd
      drift = ""
      if (("nd~main" in gln) && ("nd~main2" in gln)) { gstat("nd~main", 0.5); d1 = S_med; gstat("nd~main2", 0.5); drift = sprintf("; main drifted %.1f ms between its two installs (%.1f%%)", S_med - d1, 100 * (S_med - d1) / d1) }
      r = om / mm
      verdict(om - mm, 0, on, osd, mn, msd, 0)
      printf "NODEFN main (all installs): median %s ms (%d launches); %s: median %s ms (%d launches); ratio %.3f (%+.1f%%; SPEED.md expects about -8%% for the heavy shell)%s\n", fmt(mm), mn, other, fmt(om), on, r, 100 * (r - 1), drift
      if (on < 2 || mn < 2) print "NODEFN verdict: NOT DISTINGUISHABLE (a build has one launch)"
      else printf "NODEFN verdict: %s (difference %.1f ms, interval +- %.1f ms)\n", (V == "MET") ? "direct-stubs FASTER" : (V == "MISSED") ? "direct-stubs SLOWER" : "NOT DISTINGUISHABLE", om - mm, VH
    }
  }
}
' $FILES
