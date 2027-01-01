/*
 * Copyright (C) 2027 Keliver contributors.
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
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.ir.JsIrBinary
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrTarget

/**
 * The guest's own pictures (docs/COMPOSE_GENERATOR_DESIGN.md §61), applied by [KeliverComposeManifestPlugin]: every PNG, JPEG and WebP
 * file in `src/jsMain/composeResources/drawable` (or commonMain's) becomes `Res.drawable.<name>`, as in a Compose Multiplatform module, and
 * a module of its own in the Zipline bundle. A project without such a directory is not touched.
 */
internal class KeliverPicturesPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val extension = project.extensions.create("keliverPictures", KeliverPicturesExtension::class.java)
    extension.packageOfResClass.convention(
      project.provider { Pictures.packageOfResClass(project.group.toString(), project.name) },
    )
    project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
      project.afterEvaluate { wire(project, extension) }
    }
  }

  private fun wire(project: Project, extension: KeliverPicturesExtension) {
    val sets = listOf("commonMain", "jsMain").filter { set ->
      project.file("src/$set/composeResources").listFiles().orEmpty().any { it.isDirectory && Pictures.isDrawable(it.name) }
    }
    if (sets.isEmpty()) return
    val pictures = project.tasks.register("keliverPictures", KeliverPicturesTask::class.java) { task ->
      task.description = "Writes Res.drawable and one bundle module for each picture in composeResources/drawable"
      for (set in sets) task.resources.from(project.fileTree("src/$set/composeResources"))
      task.packageOfResClass.set(extension.packageOfResClass)
      task.sources.set(project.layout.buildDirectory.dir("generated/keliver/pictures/kotlin"))
      task.modules.set(project.layout.buildDirectory.dir("keliver/pictures/modules"))
    }
    val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
    kotlin.sourceSets.getByName(sets.first()).kotlin.srcDir(pictures.flatMap { it.sources })

    project.plugins.withId("app.cash.zipline") {
      val compiles = project.tasks.withType(ZiplineCompileTask::class.java)
      for (target in kotlin.targets.withType(KotlinJsIrTarget::class.java)) {
        for (binary in target.binaries.withType(JsIrBinary::class.java)) {
          // The name Zipline gives it: a task of the fork's plugin and of the original's alike.
          val name = binary.linkTaskName + "Zipline"
          if (name in compiles.names) addModules(project, compiles.named(name), target, binary, pictures)
        }
      }
    }
  }

  /** Zipline compiles a directory, so the linked modules and the pictures are put in one. */
  private fun addModules(
    project: Project,
    compiled: TaskProvider<ZiplineCompileTask>,
    target: KotlinJsIrTarget,
    binary: JsIrBinary,
    pictures: TaskProvider<KeliverPicturesTask>,
  ) {
    val input = project.layout.buildDirectory.dir("keliver/pictures/${binary.linkTaskName}")
    val together = project.tasks.register(compiled.name + "Input", Sync::class.java) { sync ->
      sync.from(binary.linkTask.flatMap { it.destinationDirectory })
      sync.from(pictures.flatMap { it.modules })
      sync.into(input)
    }
    val linked = target.outputModuleName.map { "./$it.js" }
    compiled.configure { compile ->
      compile.dependsOn(together)
      compile.inputDir.set(input)
      // Zipline takes the last module for the main one when it is not told, and that may be a picture.
      if (!compile.mainModuleId.isPresent) compile.mainModuleId.set(linked)
      compile.doFirst { _ ->
        val main = compile.mainModuleId.get()
        if (!compile.inputDir.get().file(main).asFile.isFile) {
          throw GradleException("keliver: the guest's main module $main is not among the linked modules. Name it in zipline { mainModuleId.set(\"./<module>.js\") }.")
        }
      }
    }
  }
}

/** `keliverPictures { packageOfResClass.set("com.example.app.resources") }`, as `compose.resources { packageOfResClass = … }`. */
public abstract class KeliverPicturesExtension {
  /** The package of `Res`: `<group>.<module>.generated.resources` when nothing is set, as in a Compose Multiplatform module. */
  public abstract val packageOfResClass: Property<String>
}

/** Reads the pictures, refuses what a host would not draw, and writes `Res` and the modules. */
@CacheableTask
public abstract class KeliverPicturesTask : DefaultTask() {
  /** Everything under `composeResources`. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  public abstract val resources: ConfigurableFileCollection

  @get:Input
  public abstract val packageOfResClass: Property<String>

  /** `Res.kt`. */
  @get:OutputDirectory
  public abstract val sources: DirectoryProperty

  /** One `.js` file per picture. */
  @get:OutputDirectory
  public abstract val modules: DirectoryProperty

  @TaskAction
  internal fun write() {
    val files = resources.files.filter { it.isFile && !it.name.startsWith(".") && Pictures.isDrawable(it.parentFile.name) }
    val pictures = try {
      Pictures.read(files.sortedBy { it.path })
    } catch (e: Pictures.Refused) {
      throw GradleException("keliver: ${e.message}")
    }
    val source = sources.get().asFile.emptied()
    val packageName = packageOfResClass.get()
    source.resolve("Res.kt").writeText(Pictures.resClass(packageName, pictures))
    val modules = modules.get().asFile.emptied()
    for (picture in pictures.distinctBy { it.sha256 }) {
      modules.resolve(Pictures.moduleName(picture.sha256)).writeText(Pictures.module(picture))
    }
    val bytes = pictures.distinctBy { it.sha256 }.sumOf { it.bytes.size }
    logger.info("keliver: ${pictures.size} pictures, $bytes bytes, in the bundle")
    if (bytes > Pictures.MANY_BYTES) {
      logger.warn(
        "keliver: the pictures in composeResources have ${bytes / 1024} KB together, and the first opening of the app waits for all of " +
          "them. Save them smaller (WebP), or load the large ones with AsyncImage.",
      )
    }
  }

  private fun File.emptied(): File = apply {
    deleteRecursively()
    mkdirs()
  }
}

/** The pictures of a guest: which files are taken, and what is written for them. */
internal object Pictures {
  class Refused(message: String) : Exception(message)

  class Picture(val name: String, val file: File, val bytes: ByteArray, val widthDp: Float, val heightDp: Float, val dpi: Int) {
    val sha256: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
  }

  // What a host takes (BundledPictures, keliver-compose-core-composeui): a file it refuses would be an empty space on every phone.
  private const val MAX_FILE_BYTES = 4 * 1024 * 1024
  private const val MAX_PIXELS = 8_000_000
  private val SIZE_DP = 0.1f..4096f

  const val MANY_BYTES = 1024 * 1024

  private val DPI = mapOf("ldpi" to 120, "mdpi" to 160, "hdpi" to 240, "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640)
  private val PICTURES = setOf("png", "jpg", "jpeg", "webp")

  fun isDrawable(directory: String): Boolean = directory == "drawable" || directory.startsWith("drawable-")

  /** As the Compose plugin names it. */
  fun packageOfResClass(group: String, module: String): String =
    listOf(group, module).filter { it.isNotEmpty() }.joinToString(".") { identifier(it.lowercase()) } + ".generated.resources"

  private fun identifier(name: String): String = name.replace('-', '_').let { if (it.firstOrNull()?.isDigit() == true) "_$it" else it }

  /**
   * One picture per name. A name that has files for several densities takes the densest: a bundle is the same on every phone, and a denser
   * picture is scaled down where it is not needed.
   */
  fun read(files: List<File>): List<Picture> = files.map(::read).groupBy { it.name }.map { (name, all) ->
    val best = all.maxOf { it.dpi }
    all.singleOrNull { it.dpi == best } ?: throw Refused(
      "${all.filter { it.dpi == best }.joinToString(" and ") { it.file.path }} are both Res.drawable.$name. Rename one.",
    )
  }.sortedBy { it.name }

  private fun read(file: File): Picture {
    val extension = file.extension.lowercase()
    if (extension == "xml" || extension == "svg") {
      throw Refused(
        "${file.path} is a vector, which a bundle carries as code: put its ImageVector file in the app and draw it with Icon or Image " +
          "(docs/MOVING_A_COMPOSE_SCREEN.md, \"Icons and images\"). composeResources/drawable takes PNG, JPEG and WebP.",
      )
    }
    if (extension !in PICTURES) throw Refused("${file.path} is no PNG, JPEG or WebP file, which is what composeResources/drawable takes. Take it out, or save it as one.")
    val name = identifier(file.name.substringBeforeLast('.'))
    if (!name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) || name.all { it == '_' }) {
      throw Refused("${file.path}: its name becomes Res.drawable.<name>, so it may hold letters, digits, - and _ only. Rename it.")
    }
    val qualifier = file.parentFile.name.removePrefix("drawable").removePrefix("-")
    val dpi = if (qualifier.isEmpty()) {
      160
    } else {
      DPI[qualifier] ?: throw Refused(
        "${file.path}: of a directory's qualifiers only the density is supported (${DPI.keys.joinToString { "drawable-$it" }}). For another " +
          "theme or language, give the picture a name of its own and choose it in the screen.",
      )
    }
    if (file.length() > MAX_FILE_BYTES) throw Refused("${file.path} has more than $MAX_FILE_BYTES bytes, which no host takes. Save it smaller, or load it with AsyncImage.")
    val bytes = file.readBytes()
    val header = PictureFile.read(bytes) ?: throw Refused("${file.path} is no PNG, JPEG or WebP file by its content, or is cut off. Save it again.")
    header.problem?.let { throw Refused("${file.path} $it.") }
    if (header.width.toLong() * header.height > MAX_PIXELS) {
      throw Refused("${file.path} has ${header.width} x ${header.height} pixels; a host takes $MAX_PIXELS. Save it smaller.")
    }
    val width = header.width * 160f / dpi
    val height = header.height * 160f / dpi
    if (width !in SIZE_DP || height !in SIZE_DP) {
      throw Refused("${file.path} would be $width x $height dp, and a picture is 0.1 to 4096 dp wide and high. Put it in a denser directory (drawable-xxhdpi), or save it smaller.")
    }
    return Picture(name, file, bytes, width, height, dpi)
  }

  /** The same for the same picture, whatever else is in the app: a phone that has it does not download it again. */
  fun moduleName(sha256: String): String = "keliver-file-${sha256.take(32)}.js"

  /**
   * What `keliver-treehouse-guest` reads (`FileInBundle`): `globalThis.keliverFiles`, by sha256, in base64. **Never changed**: an app may
   * have another version of the library than of this plugin. It is a module that exports nothing, as Zipline wants its modules.
   */
  fun module(picture: Picture): String =
    "define(['exports'], function (exports) {\n" +
      "  (globalThis.keliverFiles = globalThis.keliverFiles || {})[\"${picture.sha256}\"] = \"${Base64.getEncoder().encodeToString(picture.bytes)}\";\n" +
      "});\n"

  fun resClass(packageName: String, pictures: List<Picture>): String = buildString {
    append("// Written by dev.keliver.compose-manifest from composeResources/drawable. Do not edit.\n")
    append("@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)\n")
    append("@file:Suppress(\"ktlint\", \"ClassName\", \"ObjectPropertyName\", \"RedundantVisibilityModifier\", \"unused\")\n\n")
    append("package ${packageName.split('.').joinToString(".") { "`$it`" }}\n\n")
    append("import dev.keliver.org.jetbrains.compose.resources.DrawableResource\n\n")
    append("internal object Res {\n  internal object drawable\n}\n")
    for (p in pictures) {
      append("\n/** ${p.file.parentFile.name}/${p.file.name} */\n")
      append("internal val Res.drawable.`${p.name}`: DrawableResource by lazy { ")
      append("DrawableResource.of(\"${p.name}\", \"${p.sha256}\", ${p.widthDp}f, ${p.heightDp}f) }\n")
    }
  }
}
