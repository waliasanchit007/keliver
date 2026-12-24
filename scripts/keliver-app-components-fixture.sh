# shellcheck shell=bash
#
# SOURCED by the scaffolders' self-tests (MS4-32 slice 3): an app WITH app components, as far as the host
# scaffolders read it. Not a command.
#
#   keliver_components_fixture <app-dir> [<groups>]
#       adds, to an existing fixture app, the build files of an app that applies dev.keliver.app-components with
#       one component module and writes its generated host renderers' marker file (the scaffolder reads that the
#       generation has been done; it does not read the Kotlin). <groups> is the root's keliverGroups, as the
#       Groovy list's items (default: 'core', 'coil').
#
# The layout is app-components-fixture/'s (the plugin's own fixture): components/ applies the plugin, composeui/ is the
# host renderers' module, root-protocol-host/ speaks the app root's protocol. Package com.example.demo.

keliver_components_fixture() {
  local app="${1:?app dir}" groups="${2:-'core', 'coil'}"
  mkdir -p "$app/components" "$app/composeui/src/commonMain/kotlin/com/example/demo/schema/composeui/api" "$app/root-protocol-host"
  cat > "$app/components/build.gradle" <<EOF
apply plugin: 'org.jetbrains.kotlin.multiplatform'
apply plugin: 'dev.keliver.app-components'

keliverAppComponents {
  group = 'demo'
  schemaPackage = 'com.example.demo.schema'
  schemaName = 'DemoComponents'
  schemaDir = file('../schema/src/main/kotlin')
  guestDir = file('../compose/src/commonMain/kotlin')
  hostDir = file('../composeui/src/commonMain/kotlin')
  root {
    packageName = 'com.example.demo.root'
    name = 'DemoRoot'
    schemaDir = file('../root-schema/src/main/kotlin')
    keliverGroups = [$groups]
  }
}
EOF
  # The two locks, as far as the host's debug log reads them: the group's key (100) and one widget by its source name (tag 1).
  printf '{ "group": "demo", "level": 1, "widgets": { "com.example.demo/StyledText(text:kotlin.String)": { "tag": 1, "name": "GenStyledText1" } } }\n' > "$app/components/keliver-app.lock.json"
  printf '{ "group": "demo-root", "level": 1, "dependencies": { "com.example.demo.schema.DemoComponents": { "tag": 100, "since": 1 } } }\n' > "$app/components/keliver-app-root.lock.json"
  # The host renderers' module: consumable by both hosts (jvm() for the JVM and Android consumers, the iOS targets).
  printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\nkotlin {\n  jvm()\n  iosArm64()\n  iosSimulatorArm64()\n}\n" > "$app/composeui/build.gradle"
  printf 'apply plugin: '"'"'org.jetbrains.kotlin.multiplatform'"'"'\napply plugin: '"'"'dev.keliver.generator.protocol.host'"'"'\n\nredwoodSchema {\n  source = projects.rootSchema\n  type = '"'"'com.example.demo.root.DemoRoot'"'"'\n}\n' > "$app/root-protocol-host/build.gradle"
  printf 'package com.example.demo.schema.composeui\n' > "$app/composeui/src/commonMain/kotlin/com/example/demo/schema/composeui/Generated.kt"
  printf "include ':components', ':composeui', ':root-protocol-host'\n" >> "$app/settings.gradle"
}
