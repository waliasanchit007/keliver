#!/system/bin/sh
# NF5 B1: the A12 shells run's table (docs/nf5-b1/README.md, "A12 shells run"). Runs on the phone (the
# end of run.sh) or on a Mac: `sh analyse.sh <out>`, <out> holding run.sh's shells.txt and heavy.txt.
# Reads the kit's `"b1":"case"` lines (B1ShellsKit.kt) and prints, per launch and case, the unpaused
# composition (median, p90) and per slice budget the slices, the largest slice (median of the
# per-composition largest, its p90) and their sum. Then one verdict per case against the slice budget
# of docs/SHOW_BEFORE_COMPUTE.md 3.7 (8 ms of guest work per slice on the A12; BUDGET=<ms> to change):
#   one-go       the unpaused composition's p90 is within the budget in every launch: no slices
#   slices@<n>   it is not, but the largest slice's p90 at <n> checks per slice is, in every launch
#                (the largest such <n>: the fewest slices)
#   neither      no way fits: app-structured slices (decision 1 (b)) or a longer tap delay
#
# The sections and animated-values arms (docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell and
# the animated-values arm"; each file may be the only one in <out>):
#   sections.txt  `"b1":"calls"` lines (a sectioned shell, one section per call): per launch the per-call
#                 table (median, p90, max) and the largest call; the verdict is the largest call's p90
#                 against BUDGET (`BUDGET=100`) in every launch: `sections-fit` or `sections-over`
#   anim.txt, animheavy.txt  `"b1":"anim"` lines (N value rows beside the detail, plain against animated):
#                 per launch and N the median of the rounds' medians for each kind and animated minus plain;
#                 the verdict per N is the worst launch's difference against G (25 ms; `G=<ms>`): `ok` or `OVER`
D=${1:-.}
BUDGET=${BUDGET:-8}
G=${G:-25}
for f in $D/shells.txt $D/heavy.txt $D/sections.txt $D/anim.txt $D/animheavy.txt; do
  [ -f $f ] || continue
  echo "== $(basename $f .txt)"
  awk -v budget=$BUDGET -v g=$G '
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
    /"b1":"failed"/ || (/"error"/ && !/"b1":"case"/ && !/"b1":"calls"/ && !/"b1":"anim"/) { print "FAILED " $0; failed++; next }
    /"b1":"calls"/ {
      c = str($0, "case")
      if (!(c in cseen)) { cseen[c] = 1; corder[++ncases] = c; cfit[c] = 1 }
      cl[c]++
      if ($0 ~ /"error"/) { print c ": ERROR " str($0, "error"); cfit[c] = 0; cbad[c] = 1; next }
      head = $0; sub(/"perCall".*/, "", head)
      printf "%-12s launch %d: %s sections, %s calls; start %s ms; largest call %s ms (p90 %s, max %s); sum %s ms; nop %s ms\n", c, cl[c],
        num(head, "sections"), num(head, "calls"), num(head, "startMs"), num(head, "callMaxMedianMs"), num(head, "callMaxP90Ms"),
        num(head, "callMaxMaxMs"), num(head, "sumMs"), num(head, "nopMs")
      n = split($0, parts, "\\{\"call\":")
      for (i = 2; i <= n; i++) {
        p = parts[i]; k = p; sub(/[^0-9].*/, "", k)
        printf "%-12s   call %-3s median %s ms (p90 %s, max %s)\n", "", k, num(p, "medianMs"), num(p, "p90Ms"), num(p, "maxMs")
      }
      if (num(head, "callMaxP90Ms") + 0 > budget) cfit[c] = 0
      next
    }
    /"b1":"anim"/ {
      if ($0 ~ /"error"/) { print "anim: ERROR " str($0, "error"); abad = 1; next }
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
        print c ": " (cfit[c] ? "sections-fit" : "sections-over") " (largest call p90 against " budget " ms in every launch; " cl[c] " launches)"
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
        print "-- verdicts (animated minus plain, the worst launch, against G " g " ms)"
        over = 0
        for (j = 1; j <= nn; j++) {
          an = norder[j]
          if (!(an in worst)) continue
          if (an > 0 && worst[an] > g) over = 1
          printf "n=%d: %.2f ms (%s)\n", an, worst[an], (an == 0) ? "noise floor: no rows, not judged" : ((worst[an] > g) ? "OVER" : "ok")
        }
        if (abad) print "anim: NO VERDICT (an error)"
        else print "anim: " (over ? "animated-over" : "animated-ok") " (" alaunch " launches)"
      }
      if (failed) print "FAILED lines: " failed
    }
  ' $f
done
