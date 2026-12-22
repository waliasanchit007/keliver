#!/system/bin/sh
# NF5 B1: the A12 shells run's table (docs/nf5-b1/README.md, "A12 shells run"). Runs on the phone (the
# end of run.sh) or on a Mac: `sh analyse.sh <out>`, <out> holding run.sh's <arm>.txt files (any of them).
# Reads the kit's `"b1":"case"` lines (B1ShellsKit.kt) and prints, per launch and case, the unpaused
# composition (median, p90) and per slice budget the slices, the largest slice (median of the
# per-composition largest, its p90) and their sum. Then one verdict per case against the slice budget
# of docs/SHOW_BEFORE_COMPUTE.md 3.7 (8 ms of guest work per slice on the A12; BUDGET=<ms> to change):
#   one-go       the unpaused composition's p90 is within the budget in every launch: no slices
#   slices@<n>   it is not, but the largest slice's p90 at <n> checks per slice is, in every launch
#                (the largest such <n>: the fewest slices)
#   neither      no way fits: app-structured slices (decision 1 (b)) or a longer tap delay
#
# The new arms (docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell and the animated-values arm"
# and "Review round"; each file may be the only one in <out>):
#   sections.txt  `"b1":"calls"` lines (a sectioned shell, one section per call, each call followed by its
#                 frame, `emit`): per launch the per-call table (call, emit and call + emit: median, p90,
#                 max) and the largest call + emit; the verdict is that largest's p90 against BUDGET
#                 (`BUDGET=100`) in every launch: `sections-fit` or `sections-over`. The same file's
#                 `"b1":"fresh"` lines (the tap's cheap form: composed fresh in one call + its frame) print
#                 call, emit and the total, and the sectioned shell's total against the plain one's.
#   bind.txt      `"b1":"bind"` lines (the sectioned shell's bind, SECTIONS.md "Bind cost"): the bind in one
#                 command (`all`: what SECTIONS.md's A12 column reads), then per step (step 0: the write's call +
#                 the main composition's emit; steps 1..: ONE command, the composition's frame and the guest's
#                 frame, one number); `sumMs` is the median of the sums, not the bind's cost; the verdict is the largest step's
#                 p90 against BUDGET: `steps-fit` or `steps-over` (G itself is not judged: no design fits 25)
#   anim.txt, animheavy.txt  `"b1":"anim"` lines (N value rows beside the detail, plain against animated; the
#                 held effects released and the frame run inside the timed command; a LOWER BOUND, since the released
#                 effects only go back on the guest's event loop, which `nowframe` does not run): per launch and N the
#                 median of the rounds' medians for each kind and animated minus plain; the verdict per N is the
#                 worst launch's difference against the HEADROOM, G 25 ms minus R0's G for the simple kind
#                 (22.4 ms: 2.6 ms; `HEADROOM=<ms>`): `ok` or `OVER`. The heavy kind has no R0 G: its
#                 differences are printed without a verdict (`HEADROOM_HEAVY=<ms>` gives them a bar).
# Every launch's start line carries its date (run.sh); the files of one analysis from different days, or some
# without a start line next to some with one, are reported loudly at the top and the bottom (`!!`).
D=${1:-.}
BUDGET=${BUDGET:-8}
HEADROOM=${HEADROOM:-2.6}
HEADROOM_HEAVY=${HEADROOM_HEAVY:--}
FILES="$D/shells.txt $D/heavy.txt $D/sections.txt $D/bind.txt $D/anim.txt $D/animheavy.txt"

# The run dates (the start lines' `date`) of each file, and a loud line when they are not all one day.
dates_report() {
  info=""
  all=""
  for f in $FILES; do
    [ -f "$f" ] || continue
    d=$(grep -h '"b1":"start"' "$f" | grep -o '"date":"[^"]*"' | cut -d'"' -f4 | sort -u | tr '\n' ',')
    [ -n "$d" ] || d=undated
    info="$info $(basename "$f" .txt)=${d%,}"
    all="$all $d"
  done
  [ -n "$info" ] || return 0
  distinct=$(( $(echo "$all" | tr ' ,' '\n\n' | grep -v '^$' | sort -u | wc -l) ))
  if [ "$distinct" -gt 1 ]; then
    echo "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS, OR SOME HAVE NO START DATE:$info"
    echo "!! (an earlier run's results next to this one's? run.sh moves an old out/ aside; do not read these as one run)"
  else
    echo "-- run dates:$info"
  fi
}
dates_report
for f in $FILES; do
  [ -f "$f" ] || continue
  echo "== $(basename "$f" .txt)"
  label=$(basename "$f" .txt)
  headroom=$HEADROOM
  [ "$label" = animheavy ] && headroom=$HEADROOM_HEAVY
  awk -v budget="$BUDGET" -v headroom="$headroom" -v label="$label" '
    function med(key, n,   i, j, t, a) {
      for (i = 1; i <= n; i++) a[i] = vals[key, i]
      for (i = 2; i <= n; i++) { t = a[i]; for (j = i - 1; j >= 1 && a[j] > t; j--) a[j + 1] = a[j]; a[j + 1] = t }
      return (n % 2 == 1) ? a[(n + 1) / 2] : (a[n / 2] + a[n / 2 + 1]) / 2
    }
    function num(s, key,   m) {
      if (match(s, "\"" key "\":-?[0-9.eE]+")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:/, "", m); return m }
      return "-"
    }
    function str(s, key,   m) {
      if (match(s, "\"" key "\":\"[^\"]*\"")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:"/, "", m); sub(/"$/, "", m); return m }
      return "-"
    }
    /"b1":"start"/ { starts++; if (starts == 1) firststart = str($0, "date") " " str($0, "time"); next }
    /"b1":"failed"/ || (/"error"/ && !/"b1":"case"/ && !/"b1":"calls"/ && !/"b1":"fresh"/ && !/"b1":"bind"/ && !/"b1":"anim"/) { print "FAILED " $0; failed++; next }
    /"b1":"calls"/ {
      c = str($0, "case")
      if (!(c in cseen)) { cseen[c] = 1; corder[++ncases] = c; cfit[c] = 1 }
      cl[c]++
      if ($0 ~ /"error"/) { print c ": ERROR " str($0, "error"); cfit[c] = 0; cbad[c] = 1; failed++; next }
      head = $0; sub(/"perCall".*/, "", head)
      printf "%-14s launch %d: %s sections, %s calls; start %s ms + emit %s ms; largest call + emit %s ms (p90 %s, max %s; the call alone p90 %s); sum %s ms; nop %s ms\n", c, cl[c],
        num(head, "sections"), num(head, "calls"), num(head, "startMs"), num(head, "startEmitMs"), num(head, "largestMedianMs"), num(head, "largestP90Ms"),
        num(head, "largestMaxMs"), num(head, "largestCallP90Ms"), num(head, "sumMs"), num(head, "nopMs")
      n = split($0, parts, "\\{\"call\":")
      for (i = 2; i <= n; i++) {
        p = parts[i]; k = p; sub(/[^0-9].*/, "", k)
        printf "%-14s   call %-3s call %s ms (p90 %s, max %s) + emit %s ms (p90 %s, max %s) = %s ms (p90 %s, max %s)\n", "", k,
          num(p, "callMedianMs"), num(p, "callP90Ms"), num(p, "callMaxMs"), num(p, "emitMedianMs"), num(p, "emitP90Ms"), num(p, "emitMaxMs"),
          num(p, "totalMedianMs"), num(p, "totalP90Ms"), num(p, "totalMaxMs")
      }
      if (num(head, "largestP90Ms") + 0 > budget) cfit[c] = 0
      next
    }
    /"b1":"fresh"/ {
      c = str($0, "case")
      if (!(c in fseen)) { fseen[c] = 1; forder[++nfresh] = c }
      fl[c]++
      if ($0 ~ /"error"/) { print c ": ERROR " str($0, "error"); fbad[c] = 1; failed++; next }
      printf "%-14s launch %d: call %s ms (p90 %s, max %s) + emit %s ms (p90 %s, max %s) = %s ms (p90 %s, max %s); nop %s ms\n", c, fl[c],
        num($0, "callMedianMs"), num($0, "callP90Ms"), num($0, "callMaxMs"), num($0, "emitMedianMs"), num($0, "emitP90Ms"), num($0, "emitMaxMs"),
        num($0, "totalMedianMs"), num($0, "totalP90Ms"), num($0, "totalMaxMs"), num($0, "nopMs")
      ftot[c] += num($0, "totalMedianMs")
      next
    }
    /"b1":"bind"/ {
      c = str($0, "case")
      if (!(c in bseen)) { bseen[c] = 1; border[++nbind] = c; bfit[c] = 1 }
      bl[c]++
      if ($0 ~ /"error"/) { print c ": ERROR " str($0, "error"); bfit[c] = 0; bbad[c] = 1; failed++; next }
      head = $0; sub(/"perStep".*/, "", head)
      printf "%-14s launch %d: %s sections, %s steps; the bind in ONE command %s ms (p90 %s, max %s); per composition, largest %s ms (p90 %s, max %s); sumMs %s ms (median of the sums, not the cost of the bind: read all); nop %s ms\n", c, bl[c],
        num(head, "sections"), num(head, "steps"), num(head, "allMedianMs"), num(head, "allP90Ms"), num(head, "allMaxMs"),
        num(head, "largestMedianMs"), num(head, "largestP90Ms"), num(head, "largestMaxMs"), num(head, "sumMs"), num(head, "nopMs")
      n = split($0, parts, "\\{\"step\":")
      for (i = 2; i <= n; i++) {
        p = parts[i]; k = p; sub(/[^0-9].*/, "", k)
        if (num(p, "callMedianMs") == "-") {
          # Steps 1..: ONE command (the composition frame and the guest frame), one number.
          printf "%-14s   step %-3s %s ms (p90 %s, max %s)  [one command: the composition frame + the guest frame]\n", "", k,
            num(p, "totalMedianMs"), num(p, "totalP90Ms"), num(p, "totalMaxMs")
        } else {
          printf "%-14s   step %-3s call %s ms (p90 %s, max %s) + emit %s ms (p90 %s, max %s) = %s ms (p90 %s, max %s)\n", "", k,
            num(p, "callMedianMs"), num(p, "callP90Ms"), num(p, "callMaxMs"), num(p, "emitMedianMs"), num(p, "emitP90Ms"), num(p, "emitMaxMs"),
            num(p, "totalMedianMs"), num(p, "totalP90Ms"), num(p, "totalMaxMs")
        }
      }
      if (num(head, "largestP90Ms") + 0 > budget) bfit[c] = 0
      next
    }
    /"b1":"anim"/ {
      if ($0 ~ /"error"/) { print label ": ERROR " str($0, "error"); abad = 1; failed++; next }
      an = num($0, "n") + 0; ak = str($0, "kind"); ar = num($0, "round") + 0
      # A launch starts at its first N, plain, round 1.
      if (!nseen) { firstn = an; nseen = 1 }
      if (ar == 1 && an == firstn && ak == "plain") alaunch++
      if (!(an in ns)) { ns[an] = 1; norder[++nn] = an }
      printf "anim launch %d round %d n=%-2d %-8s unpaused %s ms (p90 %s, max %s; guest clock %s)\n", alaunch, ar, an, ak,
        num($0, "unpausedMs"), num($0, "unpausedP90Ms"), num($0, "unpausedMaxMs"), num($0, "unpausedGuestMs")
      key = alaunch "|" an "|" ak
      cnt[key "m"]++; vals[key "m", cnt[key "m"]] = num($0, "unpausedMs") + 0
      cnt[key "p"]++; vals[key "p", cnt[key "p"]] = num($0, "unpausedP90Ms") + 0
      next
    }
    /"b1":"case"/ {
      c = str($0, "case")
      if (c == "full") c = (str($0, "x") ~ /heavy/) ? "full-heavy" : "full-simple"
      if (!(c in seen)) { seen[c] = 1; order[++cases] = c; onego[c] = 1 }
      launches[c]++
      if ($0 ~ /"error"/) { print c ": ERROR " str($0, "error"); onego[c] = 0; bad[c] = 1; next }
      head = $0; sub(/"budgets".*/, "", head)
      printf "%-12s launch %d: unpaused %s ms (p90 %s, max %s; guest clock %s); nop %s ms\n", c, launches[c],
        num(head, "unpausedMs"), num(head, "unpausedP90Ms"), num(head, "unpausedMaxMs"), num(head, "unpausedGuestMs"), num(head, "nopMs")
      if (num(head, "unpausedP90Ms") + 0 > budget) onego[c] = 0
      n = split($0, parts, "\\{\"budget\":")
      for (i = 2; i <= n; i++) {
        p = parts[i]; b = p; sub(/[^0-9].*/, "", b)
        printf "%-12s   budget %-8s %s slices, largest %s ms (p90 %s, max %s), median slice %s, sum %s ms, start %s\n", "", b,
          num(p, "slices"), num(p, "sliceMaxMedianMs"), num(p, "sliceMaxP90Ms"), num(p, "sliceMaxMaxMs"), num(p, "sliceMedianMs"), num(p, "sumMs"), num(p, "startMs")
        key = c SUBSEP b
        if (!(key in fits)) { fits[key] = 1; bud[c, ++nb[c]] = b }
        if (num(p, "sliceMaxP90Ms") + 0 > budget) fits[key] = 0
      }
    }
    END {
      if (starts) print "-- this file: " starts " launch(es), the first started " firststart
      else if (cases + ncases + nfresh + nbind + nn > 0) print "-- this file has no start line: its date is unknown"
      if (cases > 0 || ncases > 0) print "-- verdicts (budget " budget " ms per slice)"
      for (k = 1; k <= cases; k++) {
        c = order[k]
        if (bad[c]) { print c ": NO VERDICT (an error)"; continue }
        if (onego[c]) { print c ": one-go (" launches[c] " launches)"; continue }
        v = "neither"
        # The largest budget that fits (the fewest slices).
        for (j = 1; j <= nb[c]; j++) if (fits[c, bud[c, j]]) v = "slices@" bud[c, j]
        print c ": " v " (" launches[c] " launches)"
      }
      for (k = 1; k <= ncases; k++) {
        c = corder[k]
        if (cbad[c]) { print c ": NO VERDICT (an error)"; continue }
        print c ": " (cfit[c] ? "sections-fit" : "sections-over") " (largest call + emit p90 against " budget " ms in every launch; " cl[c] " launches)"
      }
      if (nfresh > 0) print "-- the tap-time cheap form: composed fresh in one call + its frame (the mean of the launches medians)"
      for (k = 1; k <= nfresh; k++) {
        c = forder[k]
        if (fbad[c]) { print c ": NO VERDICT (an error)"; continue }
        base = c; sub(/-s[0-9]+$/, "", base)
        line = c ": " sprintf("%.2f", ftot[c] / fl[c]) " ms"
        if (base != c && (base in ftot) && !fbad[base]) line = line sprintf(" against %s %.2f ms: %+.1f%%", base, ftot[base] / fl[base], 100 * (ftot[c] / fl[c] - ftot[base] / fl[base]) / (ftot[base] / fl[base]))
        print line " (" fl[c] " launches; no bar: the owner reads it against the 100 ms limit and the sections)"
      }
      for (k = 1; k <= nbind; k++) {
        c = border[k]
        if (!nbindhead) { print "-- verdicts (the bind: largest step call + emit p90 against " budget " ms in every launch; G 25 is not judged: SECTIONS.md, no design fits it)"; nbindhead = 1 }
        if (bbad[c]) { print c ": NO VERDICT (an error)"; continue }
        print c ": " (bfit[c] ? "steps-fit" : "steps-over") " (" bl[c] " launches)"
      }
      if (nn > 0) {
        print "-- animated minus plain (median of the rounds), per launch"
        for (l = 1; l <= alaunch; l++) {
          for (j = 1; j <= nn; j++) {
            an = norder[j]
            pk = l "|" an "|plain"; ak2 = l "|" an "|animated"
            if (!(cnt[pk "m"] && cnt[ak2 "m"])) continue
            pm = med(pk "m", cnt[pk "m"]); am = med(ak2 "m", cnt[ak2 "m"])
            pp = med(pk "p", cnt[pk "p"]); ap = med(ak2 "p", cnt[ak2 "p"])
            d = am - pm
            printf "launch %d n=%-2d plain %.2f ms (p90 %.2f), animated %.2f ms (p90 %.2f): minus %.2f ms (p90 minus %.2f)\n", l, an, pm, pp, am, ap, d, ap - pp
            if (!(an in worst) || d > worst[an]) worst[an] = d
          }
        }
        if (headroom == "-") print "-- the worst launch animated minus plain (no verdict: " label " has no R0 G to take a headroom from)"
        else print "-- verdicts (animated minus plain, the worst launch, against the headroom " headroom " ms = G 25 minus R0 G 22.4)"
        over = 0
        for (j = 1; j <= nn; j++) {
          an = norder[j]
          if (!(an in worst)) continue
          if (an > 0 && headroom != "-" && worst[an] > headroom + 0) over = 1
          if (an == 0) t = "noise floor: no rows, not judged"
          else if (headroom == "-") t = "no bar"
          else t = (worst[an] > headroom + 0) ? "OVER" : "ok"
          printf "n=%d: %.2f ms (%s)\n", an, worst[an], t
        }
        if (abad) print label ": NO VERDICT (an error)"
        else if (headroom == "-") print label ": no verdict (the heavy kind has no R0 G; read the differences) (" alaunch " launches)"
        else print label ": " (over ? "animated-over" : "animated-ok") " (" alaunch " launches)"
        if (!abad) print "-- " label ": the animated difference is a LOWER BOUND (no animation effect runs inside the timed command, only the composition and the batch): animated-ok is not proof the animations fit; animated-over is."
      }
      if (failed) print "FAILED lines: " failed
    }
  ' "$f"
done
dates_report
