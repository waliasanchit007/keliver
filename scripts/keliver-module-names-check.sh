#!/usr/bin/env bash
# Fails when a build file, a script or a workflow of this checkout names a Gradle module that
# settings.gradle does not include (MS4-40 S5: a deleted or renamed module must take its names with it).
#
# What it reads:
#   - the root build's *.gradle and *.gradle.kts: project(':x') and projects.x (builds with their own
#     settings file, such as sample/, have their own module names and are skipped);
#   - scripts/*.sh and .github/workflows/*.yml: task paths (:keliver-x:task) and module
#     directories (keliver-x/build/, keliver-x/src/) of names that start with one of $PREFIXES;
#   - *.gradle, *.gradle.kts and *.kt: directories named by file('keliver-x/…'), File("../keliver-x") or a '../keliver-x/…'
#     string, which must exist in the checkout.
# It does not read comments as different from code, and it skips a name built from a variable.
#
#   bash scripts/keliver-module-names-check.sh [checkout]
set -euo pipefail

cd "${1:-$(dirname "${BASH_SOURCE[0]}")/..}"
PREFIXES='keliver|portal|migration|app-components|web-spike|editor-e2e'

# Every name on an `include` line, conditional ones too; `$it` in a name stands for any word.
modules="$(sed -nE "/^[[:space:]]*include[[:space:](]/p" settings.gradle |
  grep -oE "['\"]:[^'\"]+['\"]" | tr -d "\"'" | sed -E 's/^://; s/\$\{?it\}?/*/g')"
[ -n "$modules" ] || { echo "module names: settings.gradle has no include line" >&2; exit 1; }

known() { # $1 = a name, $2 = the names or patterns it may be (default: the module paths)
  local pattern
  while IFS= read -r pattern; do
    # shellcheck disable=SC2254 # the unquoted pattern is the point
    case "$1" in $pattern) return 0 ;; esac
  done <<<"${2:-$modules}"
  return 1
}

flat() { tr -d '-' | tr ':' '.' | tr '[:upper:]' '[:lower:]'; }
accessors="$(printf '%s\n' "$modules" | flat)"

failed=0
bad() { # $1 = file:line, $2 = what it names, $3 = who does not have it
  echo "$1: names $2, which ${3:-settings.gradle does not include}" >&2
  failed=1
}

# grep that finds nothing is not an error; any other grep failure is.
matches() { grep -HnoE "$1" "$2" || [ $? -eq 1 ]; }

separate="$(git ls-files --cached --others --exclude-standard -- '*/settings.gradle' '*/settings.gradle.kts' |
  sed -E 's|/[^/]*$|/|')"
# The reference apps are builds of their own too, some with a settings file that bootstrap.sh writes.
separate="$separate
reference/"

while IFS= read -r file; do
  [ -f "$file" ] || continue
  skip=0
  while IFS= read -r dir; do
    case "$file" in "$dir"*) [ -n "$dir" ] && skip=1 ;; esac
  done <<<"$separate"
  [ "$skip" -eq 0 ] || continue
  while IFS=: read -r path line match; do
    name="$(printf '%s' "$match" | sed -E "s/^[^'\"]*['\"]://; s/['\"].*$//")"
    case "$name" in '' | *'$'*) continue ;; esac # '' is an included build's own root
    known "$name" || bad "$path:$line" "project(':$name')"
  done < <(matches "project\\([[:space:]]*(path[[:space:]]*[:=][[:space:]]*)?['\"]:[^'\"]*['\"]" "$file")
  while IFS=: read -r path line match; do
    name="$(printf '%s' "${match#*projects.}" | sed -E 's/\.(dependencyProject|path)$//' | flat)"
    known "$name" "$accessors" || bad "$path:$line" "projects.${match#*projects.}"
  done < <(matches "(^|[^A-Za-z0-9_.])projects(\\.[A-Za-z][A-Za-z0-9_]*)+" "$file")
done < <(git ls-files --cached --others --exclude-standard -- '*.gradle' '*.gradle.kts')

for file in scripts/*.sh .github/workflows/*.yml; do
  [ -f "$file" ] || continue
  case "$file" in scripts/keliver-module-names-check*) continue ;; esac # its own examples
  while IFS=: read -r path line match; do
    name="${match#*:}"
    name="${name%:*}"
    known "$name" || bad "$path:$line" "the task path :$name:${match##*:}"
  done < <(matches "(^|[[:space:]\"'=(]):($PREFIXES)[A-Za-z0-9_-]*(:[A-Za-z0-9_-]+)+" "$file")
  while IFS=: read -r path line match; do
    name="$(printf '%s' "$match" | sed -E 's@/(build|src)/$@@; s@^.*[^A-Za-z0-9_-]@@')"
    known "$name" || bad "$path:$line" "the module directory $name/"
  done < <(matches "(^|[[:space:]\"'=(]|(ROOT|REPO)[}]?\"?/)($PREFIXES)[A-Za-z0-9_-]*/(build|src)/" "$file")
done

# A directory named by file()/File() or by a `../` path, in a build file or a Kotlin source: the checkout must still have a
# file under a directory of that name (a module, or a plain folder).
dirs="$(git ls-files --cached --others --exclude-standard | sed -nE 's|/[^/]*$||p' | tr '/' '\n' | sort -u)"
while IFS=: read -r path line match; do
  [ -n "$path" ] || continue
  name="$(printf '%s' "$match" | sed -E "s@[/'\"]\$@@; s@^.*[/'\"]@@")"
  grep -qxF -- "$name" <<<"$dirs" || bad "$path:$line" "the directory $name/" "the checkout does not have"
done < <(git grep --untracked -noE "((^|[^A-Za-z0-9_])[fF]ile\\([[:space:]]*['\"](\\.\\./)*|['\"](\\.\\./)+)($PREFIXES)[A-Za-z0-9_-]*[/'\"]" \
  -- '*.gradle' '*.gradle.kts' '*.kt' || [ $? -eq 1 ])

[ "$failed" -eq 0 ] || exit 1
echo "module names: every name in the build files, scripts and workflows is a module of settings.gradle"
