#!/usr/bin/env bash
#
# keliver-size-linkmap — attributes an iOS executable's bytes to Kotlin packages / libraries from its
# linker map, and diffs the product route against native Compose (docs/SIZE_OPTIONS.md section 6, step 1).
#
#   scripts/keliver-size-linkmap.sh [--depth N] [--top N] [--out FILE] PRODUCT.map NATIVE.map
#
# The maps come from `keliver-compose-size-ios` (its release links write
# keliver-compose-size-ios/build/linkmap/<Name>-<target>.map with `-Wl,-map`); the size script
# (scripts/keliver-compose-size.sh) leaves them there. A map's symbol lines are
# `0xADDRESS 0xSIZE [ file] name`; the size is the symbol's bytes in the LINKED binary (dead-stripped
# symbols are not listed), so these are unstripped section bytes: code, data and strings, before
# `strip` removes the symbol table (which is why the totals are smaller than the file sizes).
# Kotlin symbols are named `kfun:<package>.<Class>#member…` (also kclass:, kvar:, ...): the package is
# the leading lower-case dotted segments, cut to --depth segments (default 4, so
# `androidx.compose.material3.l10n` is its own row). Everything without a Kotlin prefix is bucketed as
# `(native) <object file>` for C objects (QuickJS, sqlite glue), by the object file's library name,
# or `(other)`.
# Prints Markdown: the top N packages by the product's bytes with native's bytes and the difference,
# then the top N by difference. Sizes are bytes.
set -euo pipefail
NAME=keliver-size-linkmap
export LC_ALL=C # symbol names can hold bytes that are not valid UTF-8; awk must not convert them
fail() { echo "$NAME: $*" >&2; exit 1; }

DEPTH=4
TOP=20
OUT=
while [ $# -gt 0 ]; do
  case "$1" in
    --depth) DEPTH="${2:?}"; shift 2 ;;
    --top) TOP="${2:?}"; shift 2 ;;
    --out) OUT="${2:?}"; shift 2 ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    --) shift; break ;;
    -*) fail "unknown argument $1" ;;
    *) break ;;
  esac
done
[ $# -eq 2 ] || fail "usage: $NAME [--depth N] [--top N] [--out FILE] PRODUCT.map NATIVE.map"
PRODUCT=$1
NATIVE=$2
[ -f "$PRODUCT" ] || fail "no map at $PRODUCT"
[ -f "$NATIVE" ] || fail "no map at $NATIVE"

# One line per symbol: "<bucket>\t<bytes>".
attribute() {
  awk -v depth="$DEPTH" '
    /^# Object files:/ { mode = "objects"; next }
    /^# Sections:/ { mode = "sections"; next }
    /^# Symbols:/ { mode = "symbols"; next }
    /^# Dead Stripped Symbols:/ { mode = "dead"; next }
    mode == "objects" {
      # [  3] /path/to/lib.a(obj.o)  or  [  3] /path/to/obj.o
      if (match($0, /^\[ *[0-9]+\] /)) {
        idx = substr($0, 2, RLENGTH - 3) + 0
        path = substr($0, RLENGTH + 1)
        lib = path
        sub(/\(.*$/, "", lib)
        n = split(lib, parts, "/")
        base = parts[n]
        obj[idx] = base
      }
      next
    }
    mode == "symbols" {
      if ($1 !~ /^0x/) next
      size = strtonum_hex($2)
      # The symbol name starts after the "[ n]" field.
      if (!match($0, /\[ *[0-9]+\] /)) next
      file = substr($0, RSTART + 1, RLENGTH - 3) + 0
      name = substr($0, RSTART + RLENGTH)
      bucket = ""
      sub(/^_/, "", name) # Mach-O symbols carry a leading underscore: `_kfun:…`
      if (match(name, /^k[a-z]+:/)) {
        rest = substr(name, RLENGTH + 1)
        sub(/[#(].*$/, "", rest)
        n = split(rest, seg, ".")
        pkg = ""
        count = 0
        for (i = 1; i <= n && count < depth; i++) {
          c = substr(seg[i], 1, 1)
          if (c ~ /[a-z_]/) { pkg = (pkg == "" ? seg[i] : pkg "." seg[i]); count++ } else break
        }
        bucket = pkg == "" ? "(kotlin, root package)" : pkg
      } else if (name ~ /^(literal string|anon|non-lazy-pointer|l_|ltmp|__)/ || name == "") {
        bucket = "(other) " (name ~ /^literal string/ ? "literal strings" : "compiler-generated")
      } else {
        o = obj[file]
        if (o == "") o = "unknown"
        bucket = "(native) " o
      }
      total[bucket] += size
    }
    function strtonum_hex(h,   i, c, v, d) {
      v = 0
      h = tolower(substr(h, 3))
      for (i = 1; i <= length(h); i++) {
        c = substr(h, i, 1)
        d = index("0123456789abcdef", c) - 1
        v = v * 16 + d
      }
      return v
    }
    END { for (b in total) printf "%s\t%d\n", b, total[b] }
  ' "$1"
}

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
attribute "$PRODUCT" | sort > "$TMP/product.tsv"
attribute "$NATIVE" | sort > "$TMP/native.tsv"
[ -s "$TMP/product.tsv" ] || fail "no symbols in $PRODUCT (is it a ld64 map written by -Wl,-map?)"

# Joined: bucket, product, native, delta.
awk -F'\t' 'NR == FNR { n[$1] = $2; next } { p[$1] = $2 } END {
  for (b in n) if (!(b in p)) p[b] = 0
  for (b in p) printf "%s\t%d\t%d\t%d\n", b, p[b], n[b] + 0, p[b] - (n[b] + 0)
}' "$TMP/native.tsv" "$TMP/product.tsv" > "$TMP/joined.tsv"

total() { awk -F'\t' -v col="$2" '{ s += $col } END { printf "%d", s }' "$1"; }
P_TOTAL=$(total "$TMP/joined.tsv" 2)
N_TOTAL=$(total "$TMP/joined.tsv" 3)

table() {
  echo "| Package / library | Product | Native | Δ |"
  echo "|---|---|---|---|"
  sort -t$'\t' -k"$1","$1" -nr "$TMP/joined.tsv" | head -n "$TOP" |
    awk -F'\t' '{ d = $4; printf "| `%s` | %d | %d | %s%d |\n", $1, $2, $3, (d >= 0 ? "+" : ""), d }'
}

report() {
  echo "## Linker-map attribution (depth $DEPTH)"
  echo
  echo "Symbol bytes in the linked, unstripped executables: Product $P_TOTAL, Native $N_TOTAL, Δ $(( P_TOTAL - N_TOTAL ))."
  echo
  echo "### Top $TOP by Product bytes"
  echo
  table 2
  echo
  echo "### Top $TOP by Δ (Product − Native)"
  echo
  table 4
}

if [ -n "$OUT" ]; then report | tee "$OUT"; else report; fi
