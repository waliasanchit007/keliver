#!/usr/bin/env bash
#
# keliver-api-diff — candidate check C2 (docs/MS4_PLAN.md): the API of every PUBLISHED module, diffed
# against a released tag (default v0.4.1), as a Markdown report.
#
#   scripts/keliver-api-diff.sh [--base <ref>] [--head <ref>] [--repo <dir>] [<report-file>]
#
# * Reads ONLY checked-in files through `git show <ref>:<path>`: <module>/api/*.api (JVM) and
#   <module>/api/*.klib.api. It never builds, so it cannot disagree with what apiCheck guards.
# * "Published" = the module's build.gradle calls `publishing()` unguarded. A guarded call
#   (`if (rootProject.hasProperty('keliverComposePrototype')) publishing()`) is local-Maven-only
#   prototype publishing and is listed separately, not diffed as published.
# * A declaration is its line in the dump together with its enclosing declarations (so a member
#   moving to another class is one removal and one addition); klib signature comments are ignored.
# * A klib dump's `// Targets:` lists (the header's and each top-level declaration's) are compared too:
#   a platform target removed is reported (a break for a consumer on that platform).
# * A removal is a binary break: every one is listed. A published module absent now but published
#   at the base is reported as a removed artifact (its old version stays on Maven Central).
# * Prints the report to stdout, or writes it to <report-file>.
#
# Exit status is 0 whenever the report was produced (it is a report, not a gate).
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }

BASE="v0.4.1"; HEAD_REF="HEAD"; REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"; OUT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --base) BASE="${2:?--base needs a ref}"; shift 2 ;;
    --head) HEAD_REF="${2:?--head needs a ref}"; shift 2 ;;
    --repo) REPO="${2:?--repo needs a directory}"; shift 2 ;;
    -h|--help) sed -n '2,19p' "${BASH_SOURCE[0]}"; exit 0 ;;
    -*) echo "unknown option $1" >&2; exit 2 ;;
    *) OUT="$1"; shift ;;
  esac
done

# Q17: no artifact of the 0.4 widget schema line is published at 0.5.0.
LEGACY_RE='^(keliver-material-.*|portal-render|portal-legacy-catalog)$'
# The 0.4 line's other widget-schema siblings, reported for the reviewer to judge (not named by Q17).
SIBLING_RE='^(keliver-ui-basic-.*|keliver-layout-.*|keliver-lazylayout-.*)$'

g() { git -C "$REPO" "$@"; }
g rev-parse --verify --quiet "$BASE^{commit}" >/dev/null || { echo "base ref '$BASE' not found in $REPO" >&2; exit 2; }
g rev-parse --verify --quiet "$HEAD_REF^{commit}" >/dev/null || { echo "head ref '$HEAD_REF' not found in $REPO" >&2; exit 2; }
BASE_SHA="$(g rev-parse --short=9 "$BASE^{commit}")"; HEAD_SHA="$(g rev-parse --short=9 "$HEAD_REF^{commit}")"

TMP="$(mktemp -d "${TMPDIR:-/tmp}/keliver-api-diff-XXXXXX")"
trap 'rm -rf "$TMP"' EXIT

# <ref> -> the top-level modules whose build.gradle calls publishing() unguarded / guarded.
# Only TOP-LEVEL directories are scanned (no nested published module exists), and a `publishing()` call
# is matched by line: a commented-out one is not "unguarded" and would be listed as guarded.
published() { # <ref> <guarded|unguarded>
  local ref="$1" mode="$2" f dir
  g ls-tree --name-only "$ref" | while IFS= read -r dir; do
    f="$(g show "$ref:$dir/build.gradle" 2>/dev/null)" || continue
    if [ "$mode" = unguarded ]; then
      printf '%s\n' "$f" | grepq -Eq '^[[:space:]]*publishing\(\)[[:space:]]*(//.*)?$' && echo "$dir"
    elif [ "$mode" = legacy ]; then
      # MS4-53 slice 3 (Q17): `if (rootProject.hasProperty('keliverLegacy')) publishing()`: publishes only with -PkeliverLegacy.
      printf '%s\n' "$f" | grep -E "hasProperty\(['\"]keliverLegacy['\"]\).*publishing\(\)" | grepq -Evq '^[[:space:]]*//' && echo "$dir"
    else
      printf '%s\n' "$f" | grep -E 'publishing\(\)' | grep -Ev 'keliverLegacy' | grepq -Evq '^[[:space:]]*publishing\(\)[[:space:]]*(//.*)?$' \
        && ! printf '%s\n' "$f" | grepq -Eq '^[[:space:]]*publishing\(\)[[:space:]]*(//.*)?$' && echo "$dir"
    fi
  done | LC_ALL=C sort -u
}

# <ref> <module> -> the modules a PUBLISHED module's POM would name: its main-source-set `api`/`implementation`/
# `runtimeOnly` project dependencies (`project(':x')` and the `projects.camelCase` accessor), as directory names.
# Test source sets (`xxxTest { dependencies { … } }`) and `testImplementation` lines are not in the POM and are skipped.
pom_deps() {
  g show "$1:$2/build.gradle" 2>/dev/null | awk '
    { line = $0 }
    skip > 0 { o = gsub(/\{/, "{", line); c = gsub(/\}/, "}", line); skip += o - c; next }
    /^[[:space:]]*[A-Za-z]*[Tt]est[A-Za-z]*[[:space:]]*\{/ { o = gsub(/\{/, "{", line); c = gsub(/\}/, "}", line); skip = o - c; if (skip < 0) skip = 0; next }
    /^[[:space:]]*\/\// { next }
    /^[[:space:]]*(api|implementation|runtimeOnly)[[:space:]]*\(?[[:space:]]*(project\(|projects\.)/ {
      if (match($0, /project\([[:space:]]*["'"'"']:[A-Za-z0-9_-]+["'"'"']/)) {
        d = substr($0, RSTART, RLENGTH); sub(/^project\([[:space:]]*["'"'"']:/, "", d); sub(/["'"'"']$/, "", d); print d
      } else if (match($0, /projects\.[A-Za-z0-9_.]+/)) {
        d = substr($0, RSTART + 9, RLENGTH - 9); gsub(/[A-Z]/, "-&", d); print tolower(d)
      }
    }' | LC_ALL=C sort -u
}

# <ref> <path> -> sorted unique "<declaration key><TAB><targets>" lines of one dump on stdout (empty if the
# file is absent). Targets (klib dumps only) are the comma-separated list of the declaration's top-level
# declaration: the latest `// Targets: [...]` line before it (reset at each blank line), else the header's.
# A JVM dump has none.
tkeys() {
  g show "$1:$2" 2>/dev/null | awk '
    /^\/\/ Targets: \[/ {
      t = $0; sub(/^\/\/ Targets: \[/, "", t); sub(/\].*$/, "", t); gsub(/, */, ",", t)
      if (hdr == "") hdr = t
      cur = t; next
    }
    /^\/\/ Alias: / {
      al = $0; sub(/^\/\/ Alias: /, "", al)
      an = al; sub(/ *=>.*$/, "", an)
      av = al; sub(/^.*=> *\[/, "", av); sub(/\].*$/, "", av); gsub(/, */, ",", av)
      alias[an] = av; next
    }
    /^$/ { cur = hdr; next }
    /^[[:space:]]*\/\// { next }
    {
      line = $0
      gsub(/\t/, "  ", line)
      sub(/[[:space:]]+\/\/ .*$/, "", line)
      match(line, /^ */); d = RLENGTH; txt = substr(line, d + 1)
      if (txt == "}" || txt == "") next
      if (d == 0) top = cur
      for (k in stack) if (k + 0 >= d) delete stack[k]
      stack[d] = txt
      path = ""
      for (i = 0; i < d; i++) if (i in stack) path = path stack[i] " > "
      nout++; okey[nout] = path txt; otop[nout] = top
    }
    # Each alias (`// Alias: ios => [iosArm64, ...]`) is replaced by the list its OWN dump gives, so a
    # base and a head with different alias definitions compare by real targets.
    END {
      for (j = 1; j <= nout; j++) {
        n = split(otop[j], ts, ","); res = ""
        for (i = 1; i <= n; i++) res = res (res == "" ? "" : ",") ((ts[i] in alias) ? alias[ts[i]] : ts[i])
        printf "%s\t%s\n", okey[j], res
      }
    }' | LC_ALL=C sort -u
}

# The declaration keys only (the targets column dropped). Only TOP-LEVEL directories are scanned for
# modules (the repository has no nested published module), and a declaration is compared by its text.
keys() { tkeys "$@" | cut -f1 | LC_ALL=C sort -u; }

# <ref> <path> -> the header's `// Targets:` list, one target per line, sorted (empty for a JVM dump).
header_targets() {
  g show "$1:$2" 2>/dev/null | grepq -m1 '^// Targets: \[' | sed 's/^\/\/ Targets: \[//; s/\].*$//' \
    | tr ',' '\n' | sed 's/^ *//' | grep -v '^$' | LC_ALL=C sort -u
}

dumps() { # <ref> <module> -> file names under <module>/api/
  g ls-tree -r --name-only "$1" "$2/api/" 2>/dev/null | sed "s|^$2/api/||"
}

published "$HEAD_REF" unguarded > "$TMP/head.pub"
published "$BASE" unguarded > "$TMP/base.pub"
published "$HEAD_REF" guarded > "$TMP/head.guarded"
published "$HEAD_REF" legacy > "$TMP/head.legacygated"

# POM check: a published module must not name a legacy module (LEGACY_RE or a -PkeliverLegacy one) or any module that
# is not itself published (a consumer could not resolve it). Reads the module's build.gradle at HEAD_REF.
: > "$TMP/pomwarn"
while IFS= read -r m; do
  [ -n "$m" ] || continue
  while IFS= read -r d; do
    [ -n "$d" ] || continue
    if printf '%s\n' "$d" | grepq -Eq "$LEGACY_RE" || grep -qx "$d" "$TMP/head.legacygated"; then
      echo "- \`$m\` names the legacy module \`$d\`" >> "$TMP/pomwarn"
    elif ! grep -qx "$d" "$TMP/head.pub"; then
      echo "- \`$m\` names \`$d\`, which is not published" >> "$TMP/pomwarn"
    fi
  done < <(pom_deps "$HEAD_REF" "$m")
done < "$TMP/head.pub"

: > "$TMP/table"; : > "$TMP/removals"; : > "$TMP/gatea"; : > "$TMP/new"; : > "$TMP/nodump"; : > "$TMP/targets"
n_tg_hdr=0; n_tg_decl=0
tot_add=0; tot_rem=0; tot_syn=0; n_mod=0; n_new=0; n_changed=0; n_gatea_mod=0

while IFS= read -r m; do
  [ -n "$m" ] || continue
  n_mod=$((n_mod + 1))
  is_new=false
  [ -z "$(g ls-tree --name-only "$BASE" "$m/" 2>/dev/null)" ] && is_new=true
  files="$( { dumps "$BASE" "$m"; dumps "$HEAD_REF" "$m"; } | LC_ALL=C sort -u)"
  if [ -z "$files" ]; then
    echo "$m" >> "$TMP/nodump"
    continue
  fi
  m_add=0; m_rem=0; cell_jvm="-"; cell_klib="-"
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    keys "$BASE" "$m/api/$f" > "$TMP/b.keys"
    keys "$HEAD_REF" "$m/api/$f" > "$TMP/h.keys"
    LC_ALL=C comm -13 "$TMP/b.keys" "$TMP/h.keys" > "$TMP/added"
    LC_ALL=C comm -23 "$TMP/b.keys" "$TMP/h.keys" > "$TMP/removed.all"
    # The Compose compiler's synthetic members (`$stableprop`, `ComposableSingletons` `getLambda$<hash>`)
    # are not source API: counted, not listed.
    grep -E '\$stableprop|getLambda\$[0-9-]' "$TMP/removed.all" > "$TMP/removed.syn" || true
    grep -vE '\$stableprop|getLambda\$[0-9-]' "$TMP/removed.all" > "$TMP/removed" || true
    s="$(wc -l < "$TMP/removed.syn" | tr -d ' ')"; tot_syn=$((tot_syn + s))
    a="$(wc -l < "$TMP/added" | tr -d ' ')"; r="$(wc -l < "$TMP/removed" | tr -d ' ')"
    m_add=$((m_add + a)); m_rem=$((m_rem + r))
    cell="+$a / -$r"; [ "$s" -gt 0 ] && cell="$cell (+$s synthetic)"
    case "$f" in
      *.klib.api) [ "$cell_klib" = "-" ] && cell_klib="$cell" || cell_klib="$cell_klib; $cell" ;;
      *) [ "$cell_jvm" = "-" ] && cell_jvm="$cell" || cell_jvm="$cell_jvm; $cell" ;;
    esac
    if [ "$r" -gt 0 ]; then
      { echo "#### \`$m\` — \`$f\` ($r removed)"; echo; sed 's/^/- `/; s/$/`/' "$TMP/removed"; echo; } >> "$TMP/removals"
    fi
    case "$f" in
      *.klib.api)
        # Platform targets dropped: the header list (the library no longer ships for a platform) and each
        # top-level declaration's own list (a declaration no longer ships for one). Both are binary
        # breaks for a consumer on that platform; the `//` lines they live on are invisible to keys().
        if g cat-file -e "$HEAD_REF:$m/api/$f" 2>/dev/null; then
          header_targets "$BASE" "$m/api/$f" > "$TMP/b.tg"; header_targets "$HEAD_REF" "$m/api/$f" > "$TMP/h.tg"
          LC_ALL=C comm -23 "$TMP/b.tg" "$TMP/h.tg" | paste -sd, - > "$TMP/tg.hdr"
          if [ -s "$TMP/tg.hdr" ]; then
            n_tg_hdr=$((n_tg_hdr + 1))
            echo "- \`$m\` — \`$f\`: library header lost **$(sed 's/,/, /g' "$TMP/tg.hdr")**" >> "$TMP/targets"
          fi
          tkeys "$BASE" "$m/api/$f" > "$TMP/b.tkeys"; tkeys "$HEAD_REF" "$m/api/$f" > "$TMP/h.tkeys"
          awk -F'\t' '
            function lost(b, h,   nb, i, bs, hs, out) {
              nb = split(b, bs, ","); split(h, hs, ","); for (i in hs) have[hs[i]] = 1
              out = ""; for (i = 1; i <= nb; i++) if (!(bs[i] in have)) out = out (out == "" ? "" : ", ") bs[i]
              for (i in have) delete have[i]
              return out
            }
            NR == FNR { if (index($1, " > ") == 0) bt[$1] = bt[$1] "," $2; next }
            index($1, " > ") == 0 && ($1 in bt) && $2 != "" {
              l = lost(substr(bt[$1], 2), $2)
              if (l != "") { n[l]++; if (n[l] <= 3) ex[l] = ex[l] "`" $1 "` " }
            }
            END { for (l in n) printf "%d\t%s\t%s\n", n[l], l, ex[l] }' "$TMP/b.tkeys" "$TMP/h.tkeys" > "$TMP/tg.decl"
          while IFS=$'\t' read -r cnt lst exs; do
            [ -n "$cnt" ] || continue
            n_tg_decl=$((n_tg_decl + cnt))
            echo "- \`$m\` — \`$f\`: **$cnt** top-level declaration(s) lost **$lst** (e.g. $exs)" >> "$TMP/targets"
          done < <(LC_ALL=C sort -k2 "$TMP/tg.decl")
        fi ;;
    esac
    if g show "$HEAD_REF:$m/api/$f" 2>/dev/null | grepq -qi gatea; then
      g show "$HEAD_REF:$m/api/$f" | grep -oiE '[A-Za-z0-9_./]*gatea[A-Za-z0-9_]*' | LC_ALL=C sort -u | sed "s|^|$m \`$f\`: |" >> "$TMP/gatea"
    fi
  done <<< "$files"
  gcount=0
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    c="$(g show "$HEAD_REF:$m/api/$f" 2>/dev/null | grep -ci gatea || true)"
    gcount=$((gcount + c))
  done <<< "$files"
  [ "$gcount" -gt 0 ] && n_gatea_mod=$((n_gatea_mod + 1))
  tot_add=$((tot_add + m_add)); tot_rem=$((tot_rem + m_rem))
  status="changed"
  if $is_new; then status="**new**"; n_new=$((n_new + 1)); echo "$m (+$m_add declarations)" >> "$TMP/new"
  elif [ "$m_add" -eq 0 ] && [ "$m_rem" -eq 0 ]; then status="unchanged"
  else n_changed=$((n_changed + 1)); fi
  echo "| \`$m\` | $status | $cell_jvm | $cell_klib | $gcount |" >> "$TMP/table"
done < "$TMP/head.pub"

# Artifacts published at the base that this ref no longer publishes (binary break for a user of the
# new version: nothing to resolve; the old version stays on Maven Central).
LC_ALL=C comm -23 "$TMP/base.pub" "$TMP/head.pub" > "$TMP/gone"
n_gone="$(wc -l < "$TMP/gone" | tr -d ' ')"
n_rem_decl="$(grep -c '^#### ' "$TMP/removals" || true)"
grep -E "$LEGACY_RE" "$TMP/head.pub" > "$TMP/legacy" || true
# Legacy modules gated behind -PkeliverLegacy are not published by default: the modules named by LEGACY_RE or carrying
# the flag, plus any module in head.legacygated (e.g. portal-editor-legacy), listed for the record.
grep -E "$SIBLING_RE" "$TMP/head.pub" > "$TMP/siblings" || true
n_gatea_lines="$(wc -l < "$TMP/gatea" | tr -d ' ')"

emit() {
  echo "# API diff: $BASE ($BASE_SHA) → $HEAD_REF ($HEAD_SHA)"
  echo
  echo "Generated by \`scripts/keliver-api-diff.sh\` from the checked-in \`.api\` / \`.klib.api\` dumps only (nothing was built)."
  echo
  echo "## Summary"
  echo
  echo "- Published modules at $HEAD_SHA: **$n_mod** ($n_new new since $BASE, $n_changed changed, $(wc -l < "$TMP/nodump" | tr -d ' ') without a dump)"
  echo "- Declarations: **+$tot_add added, −$tot_rem removed** (summed over JVM and klib dumps, so a declaration in both counts twice); a further $tot_syn removed declarations are the Compose compiler's synthetic members (\`\$stableprop\`, \`getLambda\$<hash>\`; not source API, not listed)"
  echo "- Dumps with removals (each a binary break): **$n_rem_decl**; artifacts published at $BASE and not now: **$n_gone**"
  echo "- Platform targets removed (klib dumps; each a break for a consumer on that platform): **$n_tg_hdr** dump header(s), **$n_tg_decl** top-level declaration(s) (see \"Platform targets removed\")"
  echo "- Dumps still containing a \`gatea\` name: **$n_gatea_mod** module(s), $n_gatea_lines distinct (module, name) pair(s)"
  echo "- Legacy artifacts (Q17: \`keliver-material-*\`, \`portal-render\`, \`portal-legacy-catalog\`) still published: **$(wc -l < "$TMP/legacy" | tr -d ' ')**; behind \`-PkeliverLegacy\` (not published by default): **$(wc -l < "$TMP/head.legacygated" | tr -d ' ')**"
  echo "- Published modules whose POM names a legacy or an unpublished module: **$(wc -l < "$TMP/pomwarn" | tr -d ' ')**"
  echo
  echo "## Removals (binary breaks)"
  echo
  if [ -s "$TMP/removals" ]; then cat "$TMP/removals"; else echo "None."; echo; fi
  echo "## Platform targets removed"
  echo
  if [ -s "$TMP/targets" ]; then cat "$TMP/targets"; else echo "None."; fi
  echo
  echo "## Artifacts published at $BASE and no longer published"
  echo
  if [ -s "$TMP/gone" ]; then sed 's/^/- `/; s/$/`/' "$TMP/gone"; else echo "None."; fi
  echo
  echo "## \`gatea\` names in the dumps"
  echo
  if [ -s "$TMP/gatea" ]; then sed 's/^/- /' "$TMP/gatea"; else echo "None: no dump contains \`gatea\`."; fi
  echo
  echo "## Legacy artifacts still published (the 0.4 widget schema line)"
  echo
  if [ -s "$TMP/legacy" ]; then sed 's/^/- `/; s/$/`/' "$TMP/legacy"; else echo "None."; fi
  echo
  echo "Legacy modules behind \`-PkeliverLegacy\` (published only with the flag; neither Central workflow passes it):"
  echo
  if [ -s "$TMP/head.legacygated" ]; then sed 's/^/- `/; s/$/`/' "$TMP/head.legacygated"; else echo "None."; fi
  echo
  echo "Published modules whose POM names a legacy or an unpublished module (main source sets' \`api\`/\`implementation\` project dependencies):"
  echo
  if [ -s "$TMP/pomwarn" ]; then cat "$TMP/pomwarn"; else echo "None."; fi
  echo
  echo "Siblings of the 0.4 widget-schema line that Q17 does not name (for the reviewer to judge):"
  echo
  if [ -s "$TMP/siblings" ]; then sed 's/^/- `/; s/$/`/' "$TMP/siblings"; else echo "None."; fi
  echo
  echo "## Required at 0.5.0 (C2 / MS4-54)"
  echo
  if grep -qx 'keliver-compose-generator' "$TMP/head.pub"; then echo "- \`keliver-compose-generator\` is published."
  # The generator is a tool: it calls toolPublishing(), and has no API dump to compare.
  elif git -C "$REPO" show "$HEAD_REF:keliver-compose-generator/build.gradle" 2>/dev/null | grepq -Eq '^[[:space:]]*toolPublishing\(\)'; then
    echo "- \`keliver-compose-generator\` is published in tool mode (no API dump)."
  else echo "- \`keliver-compose-generator\` is **not** published at $HEAD_SHA (MS4-54 not landed)."; fi
  echo
  echo "## Guarded (prototype-only) \`publishing()\`: not diffed, local Maven at most"
  echo
  if [ -s "$TMP/head.guarded" ]; then sed 's/^/- `/; s/$/`/' "$TMP/head.guarded"; else echo "None."; fi
  echo
  echo "## Published modules without an \`api/\` dump"
  echo
  if [ -s "$TMP/nodump" ]; then sed 's/^/- `/; s/$/`/' "$TMP/nodump"; else echo "None."; fi
  echo
  echo "## New modules (all declarations are additions)"
  echo
  if [ -s "$TMP/new" ]; then sed 's/^/- /' "$TMP/new"; else echo "None."; fi
  echo
  echo "## Per module (declarations added / removed; gatea = dump lines containing \`gatea\`)"
  echo
  echo "| Module | Status | JVM | klib | gatea |"
  echo "|---|---|---|---|---|"
  cat "$TMP/table"
}

if [ -n "$OUT" ]; then emit > "$OUT"; echo "wrote $OUT" >&2; else emit; fi
