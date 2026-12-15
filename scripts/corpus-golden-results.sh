#!/usr/bin/env bash
#
# MS4-33: merges the two platforms' golden results into one table.
#
#   scripts/corpus-golden-results.sh <parts-dir> <out-dir>   (markdown summary on stdout)
#
# <parts-dir> holds the downloaded artifacts (corpus-golden-android/, corpus-golden-ios/) or any directory in which
# `find` locates an android golden.tsv and an ios golden.tsv (each line: id TAB pixel verdict TAB semantics verdict, the
# format of CorpusShared.kt's goldenLine). Writes <out-dir>/results.tsv (every sample, both platforms, both verdicts),
# the controls, and prints the counts. A missing platform is said so, never counted as equal.
set -uo pipefail
PARTS="${1:?usage: $0 <parts-dir> <out-dir>}"
OUT="$(mkdir -p "${2:?}" && cd "$2" && pwd -P)"
android="$(find "$PARTS" -path '*android*' -name golden.tsv 2>/dev/null | head -1)"
ios="$(find "$PARTS" -path '*ios*' -name golden.tsv 2>/dev/null | head -1)"
android_control="$(find "$PARTS" -path '*android*' -name control.tsv 2>/dev/null | head -1)"
ios_control="$(find "$PARTS" -path '*ios*' -name control.tsv 2>/dev/null | head -1)"
[ -n "$android" ] || android=/dev/null
[ -n "$ios" ] || ios=/dev/null

{
  printf 'sample\tandroid pixels\tandroid semantics\tios pixels\tios semantics\n'
  awk -F'\t' '
    FILENAME == ARGV[1] { ap[$1] = $2; as[$1] = $3; if (!($1 in seen)) { seen[$1] = 1; order[n++] = $1 }; next }
    { ip[$1] = $2; is[$1] = $3; if (!($1 in seen)) { seen[$1] = 1; order[n++] = $1 } }
    END { for (i = 0; i < n; i++) { id = order[i]
      printf "%s\t%s\t%s\t%s\t%s\n", id, (id in ap ? ap[id] : "not run"), (id in as ? as[id] : "not run"), (id in ip ? ip[id] : "not run"), (id in is ? is[id] : "not run") } }
  ' "$android" "$ios"
} > "$OUT/results.tsv"
: > "$OUT/controls.tsv"
for f in "$android_control" "$ios_control"; do
  [ -n "$f" ] && [ -f "$f" ] && { cat "$f"; echo; } >> "$OUT/controls.tsv"
done

count() { awk -F'\t' -v col="$1" -v pat="$2" 'NR > 1 && $col ~ pat' "$OUT/results.tsv" | wc -l | tr -d ' '; }
total="$(awk 'END { print NR - 1 }' "$OUT/results.tsv")"
echo "### Corpus golden screens (MS4-33)"
echo
echo "| platform | samples | pixels equal | pixels differ | pixels not compared | failed | semantics equal | semantics differ | not run |"
echo "|---|---|---|---|---|---|---|---|---|"
echo "| android emulator | $total | $(count 2 '^equal$') | $(count 2 '^differ') | $(count 2 '^not compared') | $(count 2 '^failed') | $(count 3 '^equal$') | $(count 3 '^differ') | $(count 2 '^not run$') |"
echo "| ios simulator | $total | $(count 4 '^equal$') | $(count 4 '^differ') | $(count 4 '^not compared') | $(count 4 '^failed') | $(count 5 '^equal$') | $(count 5 '^differ') | $(count 4 '^not run$') |"
echo
echo "Android's overlay samples (dialogs, sheets, menus: a window of their own) have no pixel comparison: they are counted under \"pixels not compared\", never as equal."
echo
echo "Controls (each must differ):"
echo '```'
if [ -s "$OUT/controls.tsv" ]; then cat "$OUT/controls.tsv"; else echo "no control result was written"; fi
echo '```'
echo
echo "Samples that differ somewhere (first 60; the artifact lists all):"
echo '```'
awk -F'\t' 'NR > 1 && (($2 !~ /^equal$/ && $2 !~ /^not compared/) || $3 !~ /^equal$/ || $4 !~ /^equal$/ || $5 !~ /^equal$/) { print substr($1, 1, 90) " | a-px " substr($2, 1, 30) " | a-sem " substr($3, 1, 30) " | i-px " substr($4, 1, 30) " | i-sem " substr($5, 1, 30) }' "$OUT/results.tsv" | head -60
echo '```'
