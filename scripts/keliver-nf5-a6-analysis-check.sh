#!/usr/bin/env bash
#
# keliver-nf5-a6-analysis-check — the self-test of NF5 A6's pre-registered analysis
# (docs/nf5-a6/analyse.sh; docs/nf5-a6/README.md, "The dry run"). No device and no build:
#
#   bash scripts/keliver-nf5-a6-analysis-check.sh
#
# Runs analyse.sh (with N=5, NA5=3) on synthetic runs whose verdicts are known, and compares its
# "== verdicts" block with the expected one:
#   - docs/nf5-a6/fixtures/met:   every gate MET (A-6 REPORTED); the unmeasured first launches carry
#                                 values that would fail a gate, so dropping them is checked too;
#   - docs/nf5-a6/fixtures/mixed: one gate of each outcome: MET, INVALID (too few valid launches),
#                                 NOT MET by the rule (A-2b to decision 8, A-3, A-4), NOT MET by A-5's
#                                 draw sequence, by an A-7 case, and by A-8's A-4;
#   - an empty run:               every gate NO DATA.
# Exits non-zero on any difference, or if the analysis printed an error. The copies and outputs are
# in build/nf5-a6-analysis-check/ (the analysis writes its tables beside its inputs).
set -euo pipefail
NAME=keliver-nf5-a6-analysis-check
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
WORK="$ROOT/build/$NAME"
rm -rf "$WORK"
mkdir -p "$WORK/empty"
cat > "$WORK/empty/expected.txt" <<'EOF'
A-1 NO DATA
A-2 NO DATA
A-2b NO DATA
A-3 NO DATA
A-4 NO DATA
A-5 NO DATA
A-6 NO DATA
A-7 NO DATA
A-8 NO DATA
EOF
cp -R "$ROOT/docs/nf5-a6/fixtures/met" "$ROOT/docs/nf5-a6/fixtures/mixed" "$WORK/"

failed=0
for run in met mixed empty; do
  out="$WORK/$run.out"
  if ! N=5 NA5=3 sh "$ROOT/docs/nf5-a6/analyse.sh" "$WORK/$run" > "$out" 2>&1; then
    echo "$NAME: analyse.sh exited non-zero on $run; its output:" >&2; cat "$out" >&2; failed=1; continue
  fi
  # An awk or shell error inside the analysis would not change its exit code: refuse its output.
  if grep -n -E 'awk:|syntax error|not found|unexpected|integer expression' "$out" >&2; then
    echo "$NAME: analyse.sh printed an error on $run (above)" >&2; failed=1
  fi
  sed -n '/^== verdicts$/,$p' "$out" | tail -n +2 > "$WORK/$run.verdicts"
  if diff -u "$WORK/$run/expected.txt" "$WORK/$run.verdicts"; then
    echo "$NAME: $run: the verdicts are the expected ones ($(wc -l < "$WORK/$run.verdicts" | tr -d ' ') gates)"
  else
    echo "$NAME: $run: the verdicts differ from $run/expected.txt (above); the full output is $out" >&2
    failed=1
  fi
done
[ "$failed" = 0 ] || exit 1
echo "$NAME: all three runs gave their expected verdicts"
