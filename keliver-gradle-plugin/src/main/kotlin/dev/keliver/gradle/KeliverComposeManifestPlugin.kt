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
import org.gradle.api.provider.Property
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
 * (`10@19,18@2,100@2,values@1`: each generated group's dependency tag and the level the guest compiled against, and
 * the values lock's) into `zipline { metadata }` as `keliver.compose`. The manifest the compile writes then
 * carries it, and the signing block signs it with the rest. Hosts admit the bundle only when they declare those
 * levels. Nobody writes the value by hand: a compile whose manifest says anything other than the derived value
 * (a hand-written `keliver.compose`) fails.
 */
@Suppress("unused") // Invoked reflectively by Gradle.
public class KeliverComposeManifestPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val task = project.tasks.register(TASK_NAME, KeliverComposeManifestTask::class.java) {
      it.description = "Derives the bundle's keliver.compose (generated groups and levels) from the generated ComposeApi constants"
      it.outputFile.convention(project.layout.buildDirectory.file("keliver/compose-manifest.txt"))
      it.appComponents.convention(false)
    }
    // A project that applies the app components plugin has a group of its own (key 100): its item must be found.
    project.plugins.withId("dev.keliver.app-components") { task.configure { it.appComponents.set(true) } }
    project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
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
      // Read when the compile reads its inputs (after this task, which it depends on). Before that the file does
      // not exist and nothing is added: the check below then fails a manifest that lacks the derived value.
      zipline.metadata.putAll(
        output.map { f ->
          val value = f.asFile.takeIf { it.isFile }?.readText()?.trim().orEmpty()
          if (value.isEmpty()) emptyMap() else mapOf(ComposeManifest.METADATA_KEY to value)
        },
      )
      project.tasks.withType(ZiplineCompileTask::class.java).configureEach { compile ->
        compile.dependsOn(task)
        compile.inputs.file(output).withPropertyName("keliverComposeManifest").withPathSensitivity(PathSensitivity.NONE)
        compile.doLast {
          val derived = output.get().asFile.readText().trim()
          val manifest = File(compile.outputDir.get().asFile, "manifest.zipline.json")
          if (!manifest.isFile) return@doLast
          val written = ComposeManifest.manifestValue(manifest.readText()).orEmpty()
          if (written != derived) {
            throw GradleException(
              "keliver: ${manifest.path} says ${ComposeManifest.METADATA_KEY} = '$written', but the generated ComposeApi constants " +
                "this guest compiles against give '$derived'. The value is derived (MS4-23): remove any ${ComposeManifest.METADATA_KEY} " +
                "written into zipline { metadata } by hand.",
            )
          }
        }
      }
    }
  }
}

private const val TASK_NAME = "keliverComposeManifest"

/** Writes the guest's `keliver.compose` value (empty: the guest uses no generated group) to [outputFile]. */
@DisableCachingByDefault(because = "Reading the classpath is cheaper than a cache round trip")
public abstract class KeliverComposeManifestTask : DefaultTask() {
  /** The guest's JS main compilation output and its JS runtime classpath. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  public abstract val classpath: ConfigurableFileCollection

  /** True when the project applies `dev.keliver.app-components`: the app's group (key 100) must then be found. */
  @get:Input
  public abstract val appComponents: Property<Boolean>

  @get:OutputFile
  public abstract val outputFile: RegularFileProperty

  @TaskAction
  internal fun derive() {
    val scanned = try {
      ComposeManifest.inspect(classpath.files)
    } catch (e: ComposeManifest.Malformed) {
      throw GradleException("keliver: ${e.message}")
    }
    // Fail closed (MS4-23 R3): a group that is on the classpath, or the app's, but whose item was not found.
    val problems = ComposeManifest.crossCheck(scanned, appComponents.get())
    if (problems.isNotEmpty()) {
      throw GradleException(problems.joinToString("\n") { "keliver: $it" })
    }
    val value = ComposeManifest.format(scanned.levels)
    outputFile.get().asFile.apply { parentFile.mkdirs() }.writeText(value + "\n")
    logger.info("keliver: ${ComposeManifest.METADATA_KEY} = '$value'")
  }
}
