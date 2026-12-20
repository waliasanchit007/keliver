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
D=${1:-.}
BUDGET=${BUDGET:-8}
for f in $D/shells.txt $D/heavy.txt; do
  [ -f $f ] || continue
  echo "== $(basename $f .txt)"
  awk -v budget=$BUDGET '
    function num(s, key,   m) {
      if (match(s, "\"" key "\":-?[0-9.eE]+")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:/, "", m); return m }
      return "-"
    }
    function str(s, key,   m) {
      if (match(s, "\"" key "\":\"[^\"]*\"")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:"/, "", m); sub(/"$/, "", m); return m }
      return "-"
    }
    /"b1":"failed"/ || (/"error"/ && !/"b1":"case"/) { print "FAILED " $0; failed++; next }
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
      print "-- verdicts (budget " budget " ms per slice)"
      for (k = 1; k <= cases; k++) {
        c = order[k]
        if (bad[c]) { print c ": NO VERDICT (an error)"; continue }
        if (onego[c]) { print c ": one-go (" launches[c] " launches)"; continue }
        v = "neither"
        # The largest budget that fits (the fewest slices).
        for (j = 1; j <= nb[c]; j++) if (fits[c, bud[c, j]]) v = "slices@" bud[c, j]
        print c ": " v " (" launches[c] " launches)"
      }
      if (failed) print "FAILED lines: " failed
    }
  ' $f
done
