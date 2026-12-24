#!/usr/bin/env bash
# scripts/keliver-module-names-check.sh on a small made-up checkout: it passes when every name is
# included and fails on each way of naming a module that is not. Then it checks this checkout.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
git init -q .
mkdir -p keliver-a sample scripts .github/workflows

cat >settings.gradle <<'EOF'
include ':keliver-a'
['x', 'y'].each {
  include ":migration-group-$it"
}
if (flag) {
  include ':keliver-b-c'
}
EOF
cat >keliver-a/build.gradle <<'EOF'
implementation project(':keliver-b-c')
implementation project(path: ':migration-group-x')
implementation projects.keliverBC
implementation projects.migrationGroupY.dependencyProject
EOF
# A build of its own: its names are not the root's.
echo "include ':own'" >sample/settings.gradle
echo "implementation project(':own')" >sample/build.gradle
cat >scripts/ok.sh <<'EOF'
./gradlew :keliver-a:jvmTest ":keliver-b-c:assemble$variant" :app:installDebug
ls "$ROOT/keliver-a/build/out" keliver-b-c/src/main
EOF
# Directories that exist: a module, a plain folder, a temp-file name and a name built from a variable.
mkdir -p keliver-a/src editor-e2e/fixture
touch keliver-a/src/A.kt editor-e2e/fixture/f.kt
cat >keliver-a/src/Ok.kt <<'EOF'
val a = File("../keliver-a/src")
val b = rootProject.file('editor-e2e/fixture')
val c = File("../keliver-$name/src")
val d = File("keliver.portal.json")
val e = Files.createTempFile("keliver-gone", ".jar")
EOF

bash "$here/keliver-module-names-check.sh" "$tmp"

expect_failure() { # $1 = file, $2 = the line to add, $3 = what the message must name
  local out
  printf '%s\n' "$2" >"$1"
  if out="$(bash "$here/keliver-module-names-check.sh" "$tmp" 2>&1)"; then
    echo "selftest: passed although $1 has: $2" >&2
    exit 1
  fi
  case "$out" in
    *"$3"*) ;;
    *) echo "selftest: $1 failed without naming $3: $out" >&2; exit 1 ;;
  esac
  rm "$1"
}

expect_failure keliver-a/extra.gradle "implementation project(':keliver-gone')" "project(':keliver-gone')"
expect_failure keliver-a/extra.gradle.kts 'implementation(project(":keliver-gone"))' "project(':keliver-gone')"
expect_failure keliver-a/extra.gradle "implementation projects.keliverGone" "projects.keliverGone"
expect_failure scripts/bad.sh './gradlew :keliver-gone:jvmTest' "the task path :keliver-gone:jvmTest"
expect_failure scripts/bad.sh 'ls "$ROOT/portal-gone/build/out"' "the module directory portal-gone/"
expect_failure .github/workflows/bad.yml '      - run: ./gradlew :keliver-a:test :portal-gone:test' "the task path :portal-gone:test"

expect_failure keliver-a/extra.gradle "from(rootProject.file('keliver-gone/src/x'))" "the directory keliver-gone/"
expect_failure keliver-a/src/Bad.kt 'val x = File("../keliver-gone/src")' "the directory keliver-gone/"
expect_failure keliver-a/src/Bad.kt 'val x = "../../portal-gone"' "the directory portal-gone/"

echo "module names selftest: ok"
bash "$here/keliver-module-names-check.sh" "$here/.."
