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

import app.cash.zipline.gradle.ZiplineCompileTask
import app.cash.zipline.gradle.ZiplineExtension
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

/**
 * The compatibility gate's manifest half (MS4-23, docs/COMPOSE_GENERATOR_DESIGN.md §33), applied by a guest that
 * builds a Zipline bundle:
 *
 * ```
 * plugins {
 *   id("app.cash.zipline")
 *   id("dev.keliver.compose-manifest")
 * }
 * ```
 *
 * `keliverComposeManifest` reads the generated `ComposeApi` constants (`keliver.compose[<key>@<level>]`) from the
 * guest's JS main compilation output and its JS runtime classpath, and the plugin puts the value
 * (`10@19,18@2,100@2,extras@1,values@1`: each generated group's dependency tag and the level the guest compiled against,
 * and the extras' and values locks') into `zipline { metadata }` as `keliver.compose`. The manifest the compile writes then
 * carries it, and the signing block signs it with the rest. Hosts admit the bundle only when they declare those
 * levels. Nobody writes the value by hand: a compile whose manifest says anything other than the derived value
 * (a hand-written `keliver.compose`) fails.
 *
 * The same scan reads each generated bridge contract's `<Name>Bridge.MANIFEST_ITEM`
 * (`keliver.bridges[ShopActions@2#<shape>]`, docs/BRIDGE_CODEGEN_DESIGN.md, B4) and puts `keliver.bridges`
 * (`name@min#shape`, sorted by name, `,`-joined) into the metadata (MS4-26); a guest that uses no bridge carries
 * none, and a hand-written `keliver.bridges` fails the compile as a hand-written `keliver.compose` does.
 *
 * It also applies [SavedEnumsCompilerPlugin], because every guest applies this plugin: a screen's saved enums come back. And
 * [KeliverPicturesPlugin], for the pictures in the guest's `composeResources/drawable`.
 */
@Suppress("unused") // Invoked reflectively by Gradle.
public class KeliverComposeManifestPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val extension = project.extensions.create("keliverComposeManifest", KeliverComposeManifestExtension::class.java)
    val task = project.tasks.register(TASK_NAME, KeliverComposeManifestTask::class.java) {
      it.description = "Derives the bundle's keliver.compose (generated groups and levels) from the generated ComposeApi constants"
      it.outputFile.convention(project.layout.buildDirectory.file("keliver/compose-manifest.txt"))
      it.bridgesFile.convention(project.layout.buildDirectory.file("keliver/bridges-manifest.txt"))
      it.requiredKeys.convention(extension.requiredKeys)
    }
    // A project that applies the app components plugin has a group of its own (key 100): its item must be found.
    // (The documented layout applies that plugin to the host-side module, not to the bundle module: there the
    // bundle module names the key itself, `keliverComposeManifest { requiredKeys.add("100") }`.)
    project.plugins.withId("dev.keliver.app-components") { extension.requiredKeys.add(ComposeManifest.APP_COMPONENTS_KEY) }
    project.plugins.apply(KeliverPicturesPlugin::class.java)
    project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
      project.plugins.apply(SavedEnumsCompilerPlugin::class.java)
      val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
      // Zipline compiles the js target (wasm targets are KotlinJsIrTargets too, and are not bundles).
      kotlin.targets.matching { it.platformType == KotlinPlatformType.js }.configureEach { target ->
        val main = target.compilations.getByName("main")
        task.configure {
          it.classpath.from(main.output.classesDirs)
          it.classpath.from(main.runtimeDependencyFiles ?: project.files())
        }
      }
    }
    project.plugins.withId("app.cash.zipline") {
      val zipline = project.extensions.getByType(ZiplineExtension::class.java)
      val output = task.flatMap { it.outputFile }
      val bridgesOutput = task.flatMap { it.bridgesFile }
      // Read when the compile reads its inputs (after this task, which it depends on). Before that the file does
      // not exist and nothing is added: the check below then fails a manifest that lacks the derived value.
      zipline.metadata.putAll(
        output.map { f ->
          val value = f.asFile.takeIf { it.isFile }?.readText()?.trim().orEmpty()
          if (value.isEmpty()) emptyMap() else mapOf(ComposeManifest.METADATA_KEY to value)
        },
      )
      // MS4-26: keliver.bridges, from the generated bridge contracts' MANIFEST_ITEMs, the same way.
      zipline.metadata.putAll(
        bridgesOutput.map { f ->
          val value = f.asFile.takeIf { it.isFile }?.readText()?.trim().orEmpty()
          if (value.isEmpty()) emptyMap() else mapOf(ComposeManifest.BRIDGES_METADATA_KEY to value)
        },
      )
      project.tasks.withType(ZiplineCompileTask::class.java).configureEach { compile ->
        compile.dependsOn(task)
        compile.inputs.file(output).withPropertyName("keliverComposeManifest").withPathSensitivity(PathSensitivity.NONE)
        compile.inputs.file(bridgesOutput).withPropertyName("keliverBridgesManifest").withPathSensitivity(PathSensitivity.NONE)
        compile.doLast {
          val manifest = File(compile.outputDir.get().asFile, "manifest.zipline.json")
          if (!manifest.isFile) return@doLast
          val derived = output.get().asFile.readText().trim()
          val written = ComposeManifest.manifestValue(manifest.readText()).orEmpty()
          if (written != derived) {
            throw GradleException(
              "keliver: ${manifest.path} says ${ComposeManifest.METADATA_KEY} = '$written', but the generated ComposeApi constants " +
                "this guest compiles against give '$derived'. The value is derived (MS4-23): remove any ${ComposeManifest.METADATA_KEY} " +
                "written into zipline { metadata } by hand.",
            )
          }
          val derivedBridges = bridgesOutput.get().asFile.readText().trim()
          val writtenBridges = ComposeManifest.manifestBridges(manifest.readText()).orEmpty()
          if (writtenBridges != derivedBridges) {
            throw GradleException(
              "keliver: ${manifest.path} says ${ComposeManifest.BRIDGES_METADATA_KEY} = '$writtenBridges', but the generated bridge " +
                "contracts this guest compiles against give '$derivedBridges'. The value is derived (MS4-26): remove any " +
                "${ComposeManifest.BRIDGES_METADATA_KEY} written into zipline { metadata } by hand (e.g. " +
                "metadata.put('keliver.bridges', ...)); the plugin writes it from each <Name>Bridge's MANIFEST_ITEM.",
            )
          }
        }
      }
    }
  }
}

private const val TASK_NAME = "keliverComposeManifest"

/**
 * `keliverComposeManifest { requiredKeys.add("100") }` (MS4-23 R3): keys whose `keliver.compose[<key>@<level>]` item
 * the guest's JS classpath MUST hold. A required key that no klib carries fails the build instead of reading as "not
 * needed". An app with components names `100` in its bundle module (the sibling module that holds the generated key-100
 * group is where it comes from); applying `dev.keliver.app-components` to this module adds it too.
 */
public abstract class KeliverComposeManifestExtension {
  /** Dependency tags (`10`, `100`, ...), `extras` or `values`. */
  public abstract val requiredKeys: SetProperty<String>
}

/** Writes the guest's `keliver.compose` value (empty: the guest uses no generated group) to [outputFile]. */
@DisableCachingByDefault(because = "Reading the classpath is cheaper than a cache round trip")
public abstract class KeliverComposeManifestTask : DefaultTask() {
  /** The guest's JS main compilation output and its JS runtime classpath. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  public abstract val classpath: ConfigurableFileCollection

  /** Keys the classpath must hold an item for (the extension's `requiredKeys`). */
  @get:Input
  public abstract val requiredKeys: SetProperty<String>

  @get:OutputFile
  public abstract val outputFile: RegularFileProperty

  /** Where the guest's `keliver.bridges` value (empty: the guest uses no bridge) is written (MS4-26). */
  @get:OutputFile
  public abstract val bridgesFile: RegularFileProperty

  @TaskAction
  internal fun derive() {
    val scanned = try {
      ComposeManifest.inspect(classpath.files)
    } catch (e: ComposeManifest.Malformed) {
      throw GradleException("keliver: ${e.message}")
    }
    // Fail closed (MS4-23 R3): a group that is on the classpath, or the app's, but whose item was not found.
    val invalid = requiredKeys.get().filterNot { ComposeManifest.isValidKey(it) }
    if (invalid.isNotEmpty()) {
      throw GradleException("keliver: keliverComposeManifest { requiredKeys } names $invalid: a key is a dependency tag (1 to 2000), 'extras' or 'values'")
    }
    val problems = ComposeManifest.crossCheck(scanned, requiredKeys.get())
    if (problems.isNotEmpty()) {
      throw GradleException(problems.joinToString("\n") { "keliver: $it" })
    }
    val value = ComposeManifest.format(scanned.levels)
    outputFile.get().asFile.apply { parentFile.mkdirs() }.writeText(value + "\n")
    logger.info("keliver: ${ComposeManifest.METADATA_KEY} = '$value'")
    val bridges = ComposeManifest.formatBridges(scanned.bridges)
    bridgesFile.get().asFile.apply { parentFile.mkdirs() }.writeText(bridges + "\n")
    logger.info("keliver: ${ComposeManifest.BRIDGES_METADATA_KEY} = '$bridges'")
  }
}
