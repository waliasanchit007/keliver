#!/usr/bin/env bash
#
# keliver-api-diff-selftest — keliver-api-diff.sh on a throwaway git repository with a base tag and a
# changed head: added / removed declarations, a new module, a removed artifact, a guarded publishing(),
# a legacy artifact, a gatea name, a klib dump. Shell only, no network, no Gradle.
#
#   scripts/keliver-api-diff-selftest.sh <disposable-parent>
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent>}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-api-diff-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
has(){ grep -qF -- "$2" <<< "$1" && ok "$3" || bad "$3 (missing: $2)"; }
lacks(){ grep -qF -- "$2" <<< "$1" && bad "$3 (found: $2)" || ok "$3"; }

R="$RUN/repo"; mkdir -p "$R"
git -C "$R" init -q
git -C "$R" config user.email t@example.invalid; git -C "$R" config user.name t
git -C "$R" config commit.gpgsign false; git -C "$R" config tag.gpgsign false
mkdir -p "$R/keliver-a/api" "$R/keliver-gone" "$R/keliver-material-x/api" "$R/keliver-k/api"
PUB=$'plugins {}\nredwoodBuild {\n  publishing()\n}\n'
printf '%s' "$PUB" > "$R/keliver-a/build.gradle"
printf '%s' "$PUB" > "$R/keliver-gone/build.gradle"
printf '%s' "$PUB" > "$R/keliver-material-x/build.gradle"
printf '%s' "$PUB" > "$R/keliver-k/build.gradle"
cat > "$R/keliver-a/api/keliver-a.api" <<'EOF'
public final class dev/keliver/A {
  public fun <init> ()V
	public final fun keep ()V
  public final fun gone ()V
}
EOF
cat > "$R/keliver-material-x/api/keliver-material-x.api" <<'EOF'
public final class dev/keliver/M {
  public fun <init> ()V
}
EOF
cat > "$R/keliver-k/api/keliver-k.klib.api" <<'EOF'
// Klib ABI Dump
// Targets: [iosArm64]
// Library unique name: <dev.keliver:k>
final class dev.keliver/K { // dev.keliver/K|null[0]
    final fun keep(): kotlin/Int // dev.keliver/K.keep|keep(){}[0]
    final fun old(): kotlin/Int // dev.keliver/K.old|old(){}[0]
    final val K$stableprop // dev.keliver/K.K$stableprop|{}K$stableprop[0]
}
EOF
git -C "$R" add -A && git -C "$R" commit -qm base && git -C "$R" tag v0.4.1

# Head: A loses gone() and gains added() and a gatea name; the klib renumbers a signature and drops old();
# a new module appears; keliver-gone stops publishing; a guarded publishing() is prototype-only.
cat > "$R/keliver-a/api/keliver-a.api" <<'EOF'
public final class dev/keliver/A {
  public fun <init> ()V
  public final fun keep ()V
  public final fun added ()V
  public final fun gateaThing ()V
}
EOF
cat > "$R/keliver-k/api/keliver-k.klib.api" <<'EOF'
// Klib ABI Dump
// Targets: [iosArm64]
// Library unique name: <dev.keliver:k>
final class dev.keliver/K { // dev.keliver/K|null[1]
    final fun keep(): kotlin/Int // dev.keliver/K.keep|keep(){}[1]
}
EOF
printf 'plugins {}\n' > "$R/keliver-gone/build.gradle"
mkdir -p "$R/keliver-new/api" "$R/keliver-proto"
printf '%s' "$PUB" > "$R/keliver-new/build.gradle"
printf 'public final class dev/keliver/N {\n  public fun <init> ()V\n}\n' > "$R/keliver-new/api/keliver-new.api"
printf "redwoodBuild {\n  if (rootProject.hasProperty('p')) publishing()\n}\n" > "$R/keliver-proto/build.gradle"
git -C "$R" add -A && git -C "$R" commit -qm head

OUT="$RUN/report.md"
bash "$ROOT/scripts/keliver-api-diff.sh" --repo "$R" "$OUT" 2>"$RUN/err" || cat "$RUN/err"
rep="$(cat "$OUT")"

echo "=== the report"
has "$rep" '# API diff: v0.4.1' "names the base"
has "$rep" 'Published modules at' "has the summary"
has "$rep" 'public final fun gone ()V`' "lists the JVM removal"
has "$rep" 'final fun old(): kotlin/Int`' "lists the klib removal, signature comment ignored"
lacks "$rep" 'K$stableprop`' "a synthetic \$stableprop removal is counted, not listed"
has "$rep" '(+1 synthetic)' "the synthetic removal is counted"
lacks "$rep" 'final fun keep(): kotlin/Int`' "a renumbered klib signature is not a removal"
has "$rep" '| `keliver-a` | changed | +2 / -1 |' "counts the JVM additions and removals"
has "$rep" '| `keliver-k` | changed | - | +0 / -1 (+1 synthetic) |' "counts the klib change"
has "$rep" '| `keliver-new` | **new** |' "a new module is reported as new"
has "$rep" 'keliver-new (+2 declarations)' "lists the new module"
has "$rep" '- `keliver-gone`' "an artifact no longer published is listed"
has "$rep" 'keliver-a `keliver-a.api`: gateaThing' "names the gatea name"
has "$rep" '- `keliver-material-x`' "lists the legacy artifact"
has "$rep" '## Guarded (prototype-only)' "has the guarded section"
has "$rep" '- `keliver-proto`' "lists the guarded module"
lacks "$rep" '| `keliver-proto` |' "a guarded module is not diffed as published"
has "$rep" '**+4 added, −2 removed**' "the totals (keliver-a +2/-1, keliver-k -1, keliver-new +2)"

echo "=== stdout and refusal"
so="$(bash "$ROOT/scripts/keliver-api-diff.sh" --repo "$R" 2>/dev/null)"
has "$so" '# API diff: v0.4.1' "prints to stdout with no file argument"
bash "$ROOT/scripts/keliver-api-diff.sh" --repo "$R" --base nope >/dev/null 2>&1 && bad "an unknown base ref must be refused" || ok "an unknown base ref is refused"

echo "=== $pass passed, $fail failed"
rm -rf "$RUN"
[ "$fail" -eq 0 ]
