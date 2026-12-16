/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.buildsupport

import org.gradle.api.tasks.TaskContainer
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.dsl.KotlinJsTargetDsl

interface RedwoodBuildExtension {
  fun targets(group: TargetGroup)
  fun targets(modifiedGroup: ModifiedTargetGroup)

  /**
   * Enable artifact publishing and Dokka documentation generation.
   *
   * The published `artifactId` will be set to the project name.
   */
  fun publishing()

  /**
   * Publish a build tool that consumers reach only through `javaexec` or a resolved classpath
   * (MS4-54): the same POM, Dokka/javadoc, sources, signing and BOM entry as [publishing], but NO
   * explicit-API mode and NO API dump, because nothing links against its classes as API.
   * Only a JVM-only module belongs here.
   */
  fun toolPublishing()

  /** Bundle a zip with dependencies and startup scripts for a CLI. */
  fun cliApplication(name: String, mainClass: String)

  /**
   * Bundle a zip of a Zipline application's compiled `.zipline` files ready for embedding.
   *
   * @name Name of the Treehouse application. Will be used to prefix the Zipline manifest file.
   */
  fun ziplineApplication(name: String)

  /** Consume a Zipline application in an Android application and embed it within assets. */
  fun embedZiplineApplication(dependencyNotation: Any)

  fun TaskContainer.generateComposeHelpers(packageName: String): TaskProvider<CopyPastaTask>

  fun TaskContainer.generateFlexboxHelpers(packageName: String): TaskProvider<CopyPastaTask>

  /** Confirm all snapshot `@Test` functions also have names starting with `test`. */
  fun sharedSnapshotTests()
}

enum class TargetGroup {
  /** Common targets supported by core modules which are not specific to any platform. */
  Common,

  /** Same as [Common], but with an additional Android target rather than relying on JVM. */
  CommonWithAndroid,

  /** Tooling only runs on the JVM. */
  Tooling,

  /** All toolkit targets for common modules. Includes JVM but not Android. */
  ToolkitAllWithoutAndroid,
  ToolkitAndroid,
  ToolkitIos,
  ToolkitHtml,
  ToolkitComposeUi,

  /** [TreehouseHost] + [TreehouseGuest] */
  TreehouseCommon,

  /** Guest code which runs inside Treehouse. This also includes the JVM for easier testing. */
  TreehouseGuest,

  /** Host code which supports loading Treehouse guest code. */
  TreehouseHost,
  ;

  fun plus(modifier: TargetModifier): ModifiedTargetGroup {
    return ModifiedTargetGroup(this, mapOf(modifier.key to modifier))
  }
}

sealed interface TargetModifier {
  val key: Key<*>
  interface Key<V : Any>
}

enum class JsTests : TargetModifier {
  Browser,
  NodeJs,
  Both,
  ;

  fun applyTo(dsl: KotlinJsTargetDsl) {
    when (this) {
      Browser -> dsl.browser()
      NodeJs -> dsl.nodejs()
      Both -> dsl.apply {
        browser()
        nodejs()
      }
    }
  }

  override val key get() = Companion
  companion object : TargetModifier.Key<JsTests>
}

/**
 * Opt a module into a Compose-for-Web (Wasm) target. Unlike [JsTests], which
 * picks the sub-environment of an always-present `js()` target, `wasmJs` is an
 * *additional* target that only the Compose-for-Web render chain wants — so it's
 * applied per-module via `targets(group + WasmJs.Browser)` rather than enabled
 * for a whole [TargetGroup]. This keeps the web target first-class without a
 * shared-group denylist.
 */
enum class WasmJs : TargetModifier {
  Browser,
  ;

  fun applyTo(kotlin: KotlinMultiplatformExtension) {
    when (this) {
      Browser -> kotlin.wasmJs { browser() }
    }
  }

  override val key get() = Companion
  companion object : TargetModifier.Key<WasmJs>
}

class ModifiedTargetGroup(
  val group: TargetGroup,
  private val modifiers: Map<TargetModifier.Key<*>, TargetModifier>,
) {
  operator fun <V : Any> get(key: TargetModifier.Key<V>): V? {
    @Suppress("UNCHECKED_CAST")
    return modifiers[key] as V?
  }

  operator fun <V : Any> get(key: TargetModifier.Key<V>, default: V): V {
    return get(key) ?: default
  }

  operator fun plus(modifier: TargetModifier): ModifiedTargetGroup {
    return ModifiedTargetGroup(group, modifiers + (modifier.key to modifier))
  }
}
