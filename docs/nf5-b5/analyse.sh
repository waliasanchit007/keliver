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
#   inline-tooslow      nothing usable was prepared and the production rule had marked the kind too slow (one call over 200 ms)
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
for f in quick back prep fetch browse frame; do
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
function howof(a, at, ts, live) {
  if (!karm(a)) return "plain"
  if (at == "-") return "unknown"
  if (ts + 0 > 0 && at < 2) return "inline-tooslow"
  if (at == 3) return "parked"
  if (at == 2) return (live + 0 > 0) ? "revealed" : (revarm(a) ? "prepared-noreveal" : "prepared")
  if (at == 1) return "landed"
  return "inline-none"
}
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

BEGIN {
  nw = 8; words[1] = "revealed"; words[2] = "prepared"; words[3] = "prepared-noreveal"; words[4] = "parked"; words[5] = "landed"
  words[6] = "inline-none"; words[7] = "inline-tooslow"; words[8] = "plain"; words[9] = "unknown"; nw = 9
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
/"bench":"(open|open-prep|back|reload)"/ {
  line = $0; sub(/^[0-9]+ /, "", line)
  step = str(line, "bench"); i = num(line, "i")
  k = ky(stage, arm, size, extras, step)
  if (!(k in kseen)) { kseen[k] = 1; korder[++nk] = k; kstage[k] = stage; karm_[k] = arm; ksize[k] = size; kextras[k] = extras; kstep[k] = step }
  if (line ~ /"timeout":true/) { ktimeout[k]++; next }
  if (!((k, Lid) in kl)) { kl[k, Lid] = 1; klaunches[k]++ }
  # Cumulative counters (the guest listener): the largest seen is the run so far.
  for (m = 1; m <= 4; m++) {
    name = (m == 1) ? "n_parked" : (m == 2) ? "n_disposed" : (m == 3) ? "n_leaked" : "n_dropped"
    v = num(line, name)
    if (v != "-") { if (!((k, name) in top) || v > top[k, name]) top[k, name] = v }
  }
  if (step == "back") pops[k]++
  at = num(line, "n_atTap"); ts = num(line, "n_tooSlow"); live = num(line, "n_hLive")
  how = (step == "open" || step == "open-prep") ? howof(arm, at, ts, live) : "plain"
  hz = num(line, "n_hz10"); if (hz != "-" && hz > 0) { nhz++; hzs[nhz] = hz }
  # What the container reported (the host s tally): sums over the opens of a stage, for B-10.
  if (live != "-") {
    hseen[k]++
    hl[k] += live; hd[k] += num(line, "n_hDeclined"); hs[k] += num(line, "n_hSkipped"); hn[k] += num(line, "n_hNotPrepared"); ht[k] += num(line, "n_hTimeout")
    if (how == "parked" && live > 0 && i > warm) plive[k]++
  }
  # The 100 ms rows read the quick stage only (the fresh arms: every open has its own preparation windows).
  if (stage == "quick" && karm(arm) && (step == "open" || step == "open-prep")) {
    # Cold first call after launch (the first open carries every call since the launch), and the 100 ms evidence.
    pmv = num(line, "n_prepMaxMs"); pfv = num(line, "n_pfMaxUs"); calls = num(line, "n_prepCalls")
    sz = (size == "s") ? "simple" : "heavy"
    if (i == 1) {
      if (pmv != "-") coldCall[sz] = coldCall[sz] (coldCall[sz] == "" ? "" : " ") sprintf("%.0f", pmv)
      if (pfv != "-") coldFrame[sz] = coldFrame[sz] (coldFrame[sz] == "" ? "" : " ") sprintf("%.1f", pfv / 1000)
    }
    if (calls != "-") tcalls[sz] += calls
    v = num(line, "n_prepOver100"); if (v != "-") over100call[sz] += v
    v = num(line, "n_pfOver100"); if (v != "-") over100frame[sz] += v
    v = num(line, "n_pfOver200"); if (v != "-") over200frame[sz] += v
    v = num(line, "n_pfFrames"); if (v != "-") tframes[sz] += v
    if (i > 1) {
      if (pmv != "-") { gadd("pm~" sz, Lid, pmv); if (!(("pmmax", sz) in pmx) || pmv > pmx["pmmax", sz]) pmx["pmmax", sz] = pmv }
      if (pfv != "-") {
        gadd("pf~" sz, Lid, pfv / 1000)
        if (heavyN[sz] < 80) { heavyN[sz]++; heavyList[sz, heavyN[sz]] = pfv / 1000 }
        if (!(("pfmax", sz) in pmx) || pfv / 1000 > pmx["pfmax", sz]) pmx["pfmax", sz] = pfv / 1000
      }
    }
  }
  if (karm(arm) && (step == "open" || step == "open-prep") && ts != "-" && ts > 0) {
    if (!((k, Lid) in tsL)) { tsL[k, Lid] = 1; tsn[k]++; if (!(k in tsfirst) || i < tsfirst[k]) tsfirst[k] = i }
    v = num(line, "n_tooSlowMs"); if (v != "-" && (!(k in tsms) || v > tsms[k])) tsms[k] = v
  }
  if (i > warm || step == "reload") {
    wtot[k]++; wc[k, how]++
    dr = num(line, "drawn"); de = num(line, "drawnEnd"); fd = num(line, "firstDraw"); fe = num(line, "firstDrawEnd"); cl = num(line, "click")
    for (hh = 1; hh <= 2; hh++) {
      w2 = (hh == 1) ? how : "all"
      if (hh == 2 && how == "all") continue
      if (dr != "-") gadd(nmx(k, w2, "drawn"), Lid, dr)
      if (de != "-") gadd(nmx(k, w2, "dEnd"), Lid, de)
      if (fd != "-") gadd(nmx(k, w2, "first"), Lid, fd)
      if (fe != "-") gadd(nmx(k, w2, "fEnd"), Lid, fe)
      if (cl != "-") gadd(nmx(k, w2, "click"), Lid, cl)
    }
    if (dr != "-" && fd != "-") { paired[k]++; if (dr - fd > 8) shellFirst[k]++ }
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
  print "== arms (ms from the tap; every metric is the median of the per-launch medians; dEnd = data drawn, END of the frame message;"
  print "==       fEnd = the first draw after the tap, END of the frame message; neither is the frame PRESENTED)"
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
    if (kstep[k] != "open" && kstep[k] != "open-prep") continue
    if (!karm(karm_[k])) continue
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    printf "OPENS  %-7s %-6s %s %-14s %s\n", kstage[k], karm_[k], ksize[k], ex, mixtxt(k)
    if (plive[k] > 0) printf "         (%d of the parked opens were also revealed live by the container)\n", plive[k]
    # The older proxy, for every reveal row: the shell was drawn before the data (the first draw more than 8 ms before the data draw).
    if (revarm(karm_[k]) && paired[k] > 0) printf "         shell drawn before the data on %d of %d opens (the proxy; the container s own counts above are the proof)\n", shellFirst[k] + 0, paired[k]
    own = ownof(karm_[k])
    if (kstep[k] == "open" && wtot[k] > 0 && wc[k, own] * 2 < wtot[k]) printf "!! %s %s %s: only %d of %d opens were %s: the rows of this arm are NOT MEASURED\n", kstage[k], karm_[k], ksize[k], wc[k, own] + 0, wtot[k], own
  }
  print ""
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
    what = sz ": first draw end over native (frev, revealed; draw end, not presented)"
    if (!rowok(fr, "revealed")) pna("B-" gid "r", what, "frev: " R_own " of " R_tot " opens were revealed (" mixtxt(fr) ")")
    else {
      gstat(nmx(fr, "revealed", "fEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(nat, "all", "fEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
      if (an == 0 || bn == 0) pna("B-" gid "r", what, "no firstDrawEnd on one side (native: " bn " launches; frev: " an ")")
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
    what = sz ": first draw end over native,detailfetch (frevf, revealed)"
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
  # B-3: a tap while a preparation runs; only the opens whose tap landed in a preparation (n_atTap 1), against the same steps
  # without preparation (ret, navprep). The production row is revi (the idle gate, the host s signals); rev (no gate) is reported.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    base = ky("prep", "ret", s, "--ei prepdelay 0", "open-prep")
    gstat(nmx(base, "all", "dEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd; bop = S_opens
    gstat(nmx(base, "all", "click"), 0.5); bclick = S_med
    for (rr = 1; rr <= 3; rr++) {
      arm3 = (rr == 1) ? "rev" : "revi"; dly = (rr == 1) ? 0 : (rr == 2) ? 300 : 340
      prod = (arm3 == "revi")
      kk = ky("prep", arm3, s, "--ei prepdelay " dly, "open-prep")
      what = sz ": " (prod ? "PRODUCTION gate (idle + signals)" : "no gate (reported)") ", tap " dly " ms, landed, minus none"
      if (wtot[kk] == 0) { pna("B-3", what, "no open-prep was run (stage prep)"); continue }
      if (wc[kk, "landed"] == 0) { pna("B-3", what, "no tap landed in a preparation: " mixtxt(kk) "; move prepdelay, then read again"); continue }
      gstat(nmx(kk, "landed", "dEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      gstat(nmx(kk, "landed", "click"), 0.5); aclick = S_med
      if (bn == 0) { pna("B-3", what, "the baseline (ret, navprep) was not run"); continue }
      if (prod) pgate("B-3", what, am_ - bm, noise, an, asd, bn, bsd, 0, 2, aop, alm)
      else { printf "%-6s %-66s %8s  limit %-6s %-12s (%d landed opens of %d; launch medians %s; sd %.1f)\n", "B-3", what, fmt(am_ - bm), noise, "REPORTED", wc[kk, "landed"], wtot[kk], alm, asd }
      printf "         the wait (click minus tap): %s ms landed against %s ms without preparation; other opens of this row: %s\n", fmt(aclick), fmt(bclick), mixtxt(kk)
    }
  }
  # B-4: back through the host (the system back key, bench sysback), against retainhost as shipped.
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    rt = ky("back", "ret", s, "", "back")
    gstat(nmx(rt, "all", "dEnd"), 0.5); bn = S_n; bm = S_med; bsd = S_sd
    for (a = 1; a <= 2; a++) {
      arm = (a == 1) ? "prep" : "rev"
      kb = ky("back", arm, s, "", "back")
      what = sz ": back (system back key), " arm " minus retainhost"
      gstat(nmx(kb, "all", "dEnd"), 0.5); an = S_n; am_ = S_med; asd = S_sd; aop = S_opens; alm = lmlist(S_n)
      if (an == 0 || bn == 0) pna("B-4", what, "stage back was not run for both arms")
      else pgate("B-4", what, am_ - bm, noise, an, asd, bn, bsd, 0, 2, aop, alm)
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
    p = 100 * top[ko, "n_parked"] / n
    printf "B-9    %-66s %7.1f%%  limit %s%%   %-12s (%d pops; parked %s, disposed %s, leaked %s, dropped %s)\n", sz ": detail kind parks / pops, browsing script", p, park, (p >= park) ? "MET" : "MISSED", n, top[ko, "n_parked"] + 0, top[ko, "n_disposed"] + 0, top[ko, "n_leaked"] + 0, top[ko, "n_dropped"] + 0
  }
  # B-10: the reveal outcomes over the browsing script, from the container s own reports (the host s tally).
  for (z = 1; z <= 2; z++) {
    s = (z == 1) ? "s" : "h"; sz = (z == 1) ? "simple" : "heavy"
    ko = ky("browse", "rev", s, "", "open")
    if (hseen[ko] == 0) { pna("B-10", sz ": reveal outcomes over the script", "browse was not run, or the host reported no reveal counts"); continue }
    vv = (ht[ko] == 0 && hd[ko] == 0) ? "MET" : "MISSED"
    printf "B-10   %-66s %8s  limit %-6s %-12s (%d opens: live %d, declined %d, timeouts %d, skipped notPrepared %d of %d skipped)\n", sz ": no revealTimeout, no cancelTimeout, no decline (the script opens one kind)", "-", "0", vv, hseen[ko], hl[ko], hd[ko], ht[ko], hn[ko], hs[ko]
  }
  # The 100 ms: call + emit (the guest frames of the preparation window, upper bound) and the call alone (the listener, ms, lower bound).
  print ""
  print "== the 100 ms (call + emit: the longest guest frame between a back or reload and the next tap, sendFrame wall time, which holds the"
  print "==   preparation call and the batch it sends, microseconds to tenths; it can hold other work of that frame: an UPPER bound. Call only: keliver-nav s"
  print "==   own clock in whole ms, truncated: a LOWER bound.) The verdict is B1 s: the p90 of the largest, in EVERY launch."
  for (z = 1; z <= 2; z++) {
    sz = (z == 1) ? "simple" : "heavy"
    if (tcalls[sz] == 0 && gln["pf~" sz] == 0) { pna("100ms", sz ": preparation calls", "no preparation call was reported (no kind arm ran)"); continue }
    printf "100ms  %s: calls reported %d, frames in the windows %d; call only > 100 ms: %d; guest frames > 100 ms: %d, > 200 ms: %d\n", sz, tcalls[sz], tframes[sz], over100call[sz], over100frame[sz], over200frame[sz]
    gstat("pf~" sz, 0.9)
    if (S_n == 0) pna("100ms", sz ": call + emit", "no frame reported (the host did not record guest frames)")
    else {
      worst = S_hi; bad = 0; for (k2 = 1; k2 <= S_n; k2++) if (LM[k2] > budget) bad++
      vv = (bad == 0) ? "MET" : "MISSED"
      printf "100ms  %-66s %8s  limit %-6s %-12s (%d launches, %d windows; p90 per launch %s; the largest single frame %s ms)\n", sz ": call + emit, p90 of the window max, every launch", fmt(worst), budget, vv, S_n, S_opens, lmlist(S_n), fmt(pmx["pfmax", sz])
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
  # Kinds the production rule marked too slow, and what a user then gets.
  for (q = 1; q <= nk; q++) {
    k = korder[q]
    if (!(k in tsn)) continue
    ex = kextras[k]; sub(/^--ei /, "", ex); if (ex == "") ex = "-"
    printf "TOOSLOW %s %s %s %s: in %d of %d launches the production rule marked the kind too slow (one call over twice the 100 ms limit: %s ms, from open %s); from then on its opens are INLINE: %d opens (%s). A user then gets an ordinary open (the detail composed at the tap, no reveal) for the rest of the session. This is an answer, not a fault of the kit.\n", kstage[k], karm_[k], ksize[k], ex, tsn[k], klaunches[k], fmt(tsms[k]), tsfirst[k], wc[k, "inline-tooslow"] + 0, mixtxt(k)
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
