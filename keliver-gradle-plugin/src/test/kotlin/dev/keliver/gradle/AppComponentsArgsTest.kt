/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.gradle

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.io.File
import org.junit.Test

/** MS4-11: the arguments the app-components task gives keliver-compose-generator (AppComponents.kt there). */
class AppComponentsArgsTest {
  @Test fun everySourceSetDirectoryIsPassedByNameAndTheRootWhenConfigured() {
    val args = appComponentsArgs(
      group = "shop",
      schemaPackage = "example.shop.schema",
      schemaName = "ShopComponents",
      lock = File("/app/keliver-app.lock.json"),
      sourceSets = mapOf("jvmMain" to listOf("/app/src/jvmMain/kotlin"), "commonMain" to listOf("/app/src/commonMain/kotlin", "/app/src/commonMain/extra")),
      classpath = listOf(File("/app/build/libs/app-jvm.jar"), File("/m2/foundation-desktop.jar")),
      schemaDir = File("/schema/src/main/kotlin"),
      guestDir = File("/compose/src/commonMain/kotlin"),
      hostDir = File("/composeui/src/commonMain/kotlin"),
      editorFile = File("/schema/shop.editor.json"),
      rootPackage = "example.shop.root",
      rootName = "ShopRoot",
      rootLock = File("/app/keliver-app-root.lock.json"),
      rootSchemaDir = File("/root-schema/src/main/kotlin"),
      keliverGroups = listOf("core", "coil"),
      check = true,
    )
    assertThat(args).isEqualTo(
      listOf(
        "--app-components",
        "--group", "shop",
        "--schema-package", "example.shop.schema",
        "--schema-name", "ShopComponents",
        "--lock", "/app/keliver-app.lock.json",
        "--source-set", "commonMain=/app/src/commonMain/kotlin",
        "--source-set", "commonMain=/app/src/commonMain/extra",
        "--source-set", "jvmMain=/app/src/jvmMain/kotlin",
        "--classpath", "/app/build/libs/app-jvm.jar${File.pathSeparator}/m2/foundation-desktop.jar",
        "--out-schema", "/schema/src/main/kotlin",
        "--out-guest", "/compose/src/commonMain/kotlin",
        "--out-host", "/composeui/src/commonMain/kotlin",
        "--out-editor", "/schema/shop.editor.json",
        "--root-package", "example.shop.root",
        "--root-name", "ShopRoot",
        "--root-lock", "/app/keliver-app-root.lock.json",
        "--out-root-schema", "/root-schema/src/main/kotlin",
        "--keliver-groups", "core,coil",
        "--check",
      ),
    )
  }

  @Test fun theAgentPageArgumentsNameTheGroupItsMetadataAndThePage() {
    val args = appAgentPageArgs("shop", "Shop", "The shop.", File("/schema/shop.editor.json"), File("/app/docs/agent/shop.md"), check = true)
    assertThat(args).isEqualTo(
      listOf(
        "--app-agent-page", "--group", "shop", "--title", "Shop", "--summary", "The shop.",
        "--editor", "/schema/shop.editor.json", "--out", "/app/docs/agent/shop.md", "--check",
      ),
    )
    assertThat(appAgentPageArgs("shop", "t", "s", File("/e"), File("/o"), check = false).contains("--check")).isEqualTo(false)
  }

  @Test fun withoutARootNoRootArgumentsAndNoCheck() {
    val args = appComponentsArgs(
      group = "shop", schemaPackage = "p", schemaName = "N", lock = File("/l"), sourceSets = mapOf("commonMain" to listOf("/c")),
      classpath = emptyList(), schemaDir = File("/s"), guestDir = File("/g"), hostDir = File("/h"), editorFile = File("/e"),
      rootPackage = null, rootName = null, rootLock = null, rootSchemaDir = null, keliverGroups = listOf("core"), check = false,
    )
    assertThat(args.filter { it.startsWith("--") }).isEqualTo(
      listOf("--app-components", "--group", "--schema-package", "--schema-name", "--lock", "--source-set", "--classpath", "--out-schema", "--out-guest", "--out-host", "--out-editor"),
    )
  }
}
