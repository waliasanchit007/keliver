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

import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

/**
 * App components (MS4-11, docs/COMPOSE_GENERATOR_DESIGN.md §27): the app's own multiplatform composables,
 * marked `@KeliverAppComponent`, generated into a group of the app's by keliver-compose-generator, run in
 * the app's build. Applied to the Kotlin multiplatform module that declares the components (in commonMain,
 * with a `jvm()` target the generator reads the signatures from).
 *
 * ```
 * plugins { id("dev.keliver.app-components") }
 * keliverAppComponents {
 *   group = "shop"
 *   schemaPackage = "com.example.shop.components"
 *   schemaName = "ShopComponents"
 *   schemaDir = project(":components-schema").file("src/main/kotlin")
 *   guestDir = project(":components-compose").file("src/commonMain/kotlin")
 *   hostDir = project(":components-composeui").file("src/commonMain/kotlin")
 *   root {
 *     packageName = "com.example.shop.root"
 *     name = "ShopRoot"
 *     schemaDir = project(":root-schema").file("src/main/kotlin")
 *   }
 * }
 * ```
 *
 * `generateKeliverAppComponents` writes the group (and the app's root) and appends to the lock;
 * `checkKeliverAppComponents` (part of `check`) fails when a checked-in file differs from a fresh
 * generation, a component was removed, or the lock was edited by hand.
 */
@Suppress("unused") // Invoked reflectively by Gradle.
public class KeliverAppComponentsPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val extension = project.extensions.create("keliverAppComponents", KeliverAppComponentsExtension::class.java)
    extension.lock.convention(project.layout.projectDirectory.file("keliver-app.lock.json"))
    extension.root.lock.convention(project.layout.projectDirectory.file("keliver-app-root.lock.json"))
    extension.root.keliverGroups.convention(listOf("core"))
    extension.agentTitle.convention("This app's components")
    extension.agentSummary.convention("The app's own components, marked `@KeliverAppComponent`: write them as Compose functions, exactly as the parameters below say.")
    // The schema module's own directory (schemaDir is its src/main/kotlin).
    extension.editorFile.convention(
      project.layout.file(extension.schemaDir.map { File(it.asFile, "../../../${extension.group.get()}.editor.json").normalize() }),
    )

    val generator = project.configurations.register("keliverComposeGenerator") {
      it.isCanBeConsumed = false
      it.isVisible = false
    }
    project.dependencies.add(generator.name, project.redwoodDependency("keliver-compose-generator"))

    var hasMpp = false
    project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
      hasMpp = true
      val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
      val buildDir = project.layout.buildDirectory.asFile
      fun configure(task: KeliverAppComponentsTask, check: Boolean) {
        task.group = if (check) LifecycleBasePlugin.VERIFICATION_GROUP else "build"
        task.check.set(check)
        task.projectPath.set(project.path)
        task.toolClasspath.from(generator)
        task.appGroup.set(extension.group)
        task.schemaPackage.set(extension.schemaPackage)
        task.schemaName.set(extension.schemaName)
        task.lockFile.set(extension.lock)
        task.schemaDir.set(extension.schemaDir)
        task.guestDir.set(extension.guestDir)
        task.hostDir.set(extension.hostDir)
        task.editorFile.set(extension.editorFile)
        task.rootPackage.set(extension.root.packageName)
        task.rootName.set(extension.root.name)
        task.rootLockFile.set(extension.root.lock)
        task.rootSchemaDir.set(extension.root.schemaDir)
        task.keliverGroups.set(extension.root.keliverGroups)
        task.agentPage.set(extension.agentPage)
        task.agentTitle.set(extension.agentTitle)
        task.agentSummary.set(extension.agentSummary)
        // Every main source set, so one declared outside commonMain is found (and refused with its reason).
        task.sourceSets.set(
          project.provider {
            val build = buildDir.get()
            kotlin.sourceSets.filter(::isMainSourceSet).associate { s ->
              s.name to s.kotlin.srcDirs.filter { !it.startsWith(build) }.map { it.absolutePath }
            }
          },
        )
        task.sourceFiles.from(project.provider { kotlin.sourceSets.filter(::isMainSourceSet).map { it.kotlin.sourceDirectories } })
        // The signatures: the module's JVM jar, with the classpath it compiled against (Compose's own jars).
        val jvm = kotlin.targets.firstOrNull { it.platformType == KotlinPlatformType.jvm }
        if (jvm == null) {
          task.missingJvm.set(true)
        } else {
          val jar = project.tasks.named(jvm.artifactsTaskName, AbstractArchiveTask::class.java)
          task.classpath.from(jar.flatMap { it.archiveFile })
          task.classpath.from(project.provider { jvm.compilations.getByName("main").compileDependencyFiles })
        }
        if (check) task.stamp.set(project.layout.buildDirectory.file("keliver/app-components/check.stamp"))
      }
      project.afterEvaluate {
        val generate = project.tasks.register("generateKeliverAppComponents", KeliverAppComponentsTask::class.java) {
          it.description = "Generates the app components' group (schema, guest stubs, host renderers, editor metadata), the app's root, and appends to their locks"
          configure(it, check = false)
          // It writes into other modules' sources: never up to date, never cached.
          it.outputs.upToDateWhen { false }
        }
        val checkTask = project.tasks.register("checkKeliverAppComponents", KeliverAppComponentsTask::class.java) {
          it.description = "Fails when the app components' checked-in files differ from a fresh generation, a component was removed, or a lock was edited by hand"
          configure(it, check = true)
          it.mustRunAfter(generate)
        }
        project.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) { it.dependsOn(checkTask) }
      }
    }
    project.afterEvaluate {
      check(hasMpp) { "The dev.keliver.app-components plugin requires the Kotlin multiplatform plugin: app components are declared in commonMain." }
    }
  }
}

/** A source set the generator scans: not a test one, including AGP's legacy variants (`androidUnitTestDebug`). */
internal fun isMainSourceSet(s: org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet): Boolean = "Test" !in s.name

/** Experimental until app components are stable (Q10): the DSL may change. */
@org.gradle.api.Incubating
public abstract class KeliverAppComponentsExtension {
  /** The group's name (the lock's `group`; a short word, such as `shop`). */
  public abstract val group: Property<String>

  /** The package of the group's generated Redwood schema. */
  public abstract val schemaPackage: Property<String>

  /** The group's schema interface (`ShopComponents`). */
  public abstract val schemaName: Property<String>

  /** The group's append-only lock, in the app's repository. Default: `keliver-app.lock.json` beside the module. */
  public abstract val lock: RegularFileProperty

  /** The source root of the group's schema module (`dev.keliver.schema`), which the generator writes into. */
  public abstract val schemaDir: DirectoryProperty

  /** The commonMain source root of the group's guest module (the stubs, `dev.keliver.generator.compose`). */
  public abstract val guestDir: DirectoryProperty

  /** The commonMain source root of the group's host module (the renderers on Compose UI). */
  public abstract val hostDir: DirectoryProperty

  /** The editor metadata (MS4-10). Default: `<group>.editor.json` in the schema module. */
  public abstract val editorFile: RegularFileProperty

  /**
   * The group's agent page (MS4-34): where `generateKeliverAppComponents` writes the page that lists the app's own
   * components in the format of Keliver's `docs/agent/<group>.md` pages (so an agent writing the app's screens sees
   * them), and `checkKeliverAppComponents` checks it is fresh. Unset: no page is written or checked.
   */
  public abstract val agentPage: RegularFileProperty

  /** The agent page's title. Default: "This app's components". */
  public abstract val agentTitle: Property<String>

  /** The agent page's one-sentence summary. Default: the app's own components, generated from `@KeliverAppComponent`. */
  public abstract val agentSummary: Property<String>

  @get:org.gradle.api.tasks.Nested
  public abstract val root: KeliverAppRootExtension

  public fun root(action: org.gradle.api.Action<KeliverAppRootExtension>) {
    action.execute(root)
  }
}

/** The app's root (§27): Keliver's groups at Keliver's tags, and the app's group at 100. */
@org.gradle.api.Incubating
public abstract class KeliverAppRootExtension {
  public abstract val packageName: Property<String>
  public abstract val name: Property<String>

  /** The root's append-only lock. Default: `keliver-app-root.lock.json` beside the module. */
  public abstract val lock: RegularFileProperty

  /** The source root of the root's schema module. */
  public abstract val schemaDir: DirectoryProperty

  /** Keliver's groups the root lists: `core` (always), and `coil`, `material3pickers` or `material3overlays` when the app ships them. */
  public abstract val keliverGroups: ListProperty<String>
}

/** One run of keliver-compose-generator's app-components entry (`--app-components`), or its check. */
@DisableCachingByDefault(because = "writes into other modules' checked-in sources")
internal abstract class KeliverAppComponentsTask @Inject constructor(
  private val execOperations: ExecOperations,
) : DefaultTask() {
  @get:Classpath abstract val toolClasspath: ConfigurableFileCollection

  @get:Classpath abstract val classpath: ConfigurableFileCollection

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sourceFiles: ConfigurableFileCollection

  @get:Input abstract val sourceSets: MapProperty<String, List<String>>

  @get:Input abstract val check: Property<Boolean>

  @get:Input abstract val missingJvm: Property<Boolean>

  @get:Internal abstract val projectPath: Property<String>

  @get:Input abstract val appGroup: Property<String>

  @get:Input abstract val schemaPackage: Property<String>

  @get:Input abstract val schemaName: Property<String>

  @get:Internal abstract val lockFile: RegularFileProperty

  @get:Internal abstract val schemaDir: DirectoryProperty

  @get:Internal abstract val guestDir: DirectoryProperty

  @get:Internal abstract val hostDir: DirectoryProperty

  @get:Internal abstract val editorFile: RegularFileProperty

  @get:Input @get:Optional
  abstract val rootPackage: Property<String>

  @get:Input @get:Optional
  abstract val rootName: Property<String>

  @get:Internal abstract val rootLockFile: RegularFileProperty

  @get:Internal abstract val rootSchemaDir: DirectoryProperty

  @get:Input abstract val keliverGroups: ListProperty<String>

  @get:Internal abstract val agentPage: RegularFileProperty

  @get:Input abstract val agentTitle: Property<String>

  @get:Input abstract val agentSummary: Property<String>

  /** The check's files: what it compares (the generation's outputs and the locks), so it is up to date until one changes. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  val checkedFiles: List<File>
    get() = listOfNotNull(
      lockFile.orNull?.asFile,
      schemaDir.orNull?.asFile,
      guestDir.orNull?.asFile,
      hostDir.orNull?.asFile,
      editorFile.orNull?.asFile,
      rootLockFile.orNull?.asFile,
      rootSchemaDir.orNull?.asFile,
      agentPage.orNull?.asFile,
    ).filter { it.exists() }

  @get:OutputFile @get:Optional
  abstract val stamp: RegularFileProperty

  init {
    missingJvm.convention(false)
  }

  @TaskAction
  fun run() {
    if (missingJvm.get()) {
      throw GradleException(
        "dev.keliver.app-components: ${projectPath.get()} has no jvm() target. The generator reads an app component's " +
          "signature from the module's compiled JVM classes, as it reads Compose's desktop jars: add jvm() to its targets.",
      )
    }
    val args = appComponentsArgs(
      group = appGroup.get(),
      schemaPackage = schemaPackage.get(),
      schemaName = schemaName.get(),
      lock = lockFile.get().asFile,
      sourceSets = sourceSets.get(),
      classpath = classpath.files.toList(),
      schemaDir = schemaDir.get().asFile,
      guestDir = guestDir.get().asFile,
      hostDir = hostDir.get().asFile,
      editorFile = editorFile.get().asFile,
      rootPackage = rootPackage.orNull,
      rootName = rootName.orNull,
      rootLock = rootLockFile.orNull?.asFile,
      rootSchemaDir = rootSchemaDir.orNull?.asFile,
      keliverGroups = keliverGroups.get(),
      check = check.get(),
    )
    val result = execOperations.javaexec { exec ->
      exec.classpath = toolClasspath
      exec.mainClass.set("dev.keliver.compose.generator.MainKt")
      exec.args = args
      exec.isIgnoreExitValue = true
    }
    if (result.exitValue != 0) {
      throw GradleException(
        if (check.get()) {
          "checkKeliverAppComponents failed (the reasons are above). Run generateKeliverAppComponents, or restore the lock from version control."
        } else {
          "generateKeliverAppComponents refused to write (the reasons are above)."
        },
      )
    }
    // The agent page is rendered from the editor metadata the run above just wrote (or checked), so it comes second.
    val page = agentPage.orNull?.asFile
    if (page != null) {
      val pageResult = execOperations.javaexec { exec ->
        exec.classpath = toolClasspath
        exec.mainClass.set("dev.keliver.compose.generator.MainKt")
        exec.args = appAgentPageArgs(appGroup.get(), agentTitle.get(), agentSummary.get(), editorFile.get().asFile, page, check.get())
        exec.isIgnoreExitValue = true
      }
      if (pageResult.exitValue != 0) {
        throw GradleException(
          if (check.get()) {
            "checkKeliverAppComponents failed: the agent page ${page.name} is stale (the reason is above). Run generateKeliverAppComponents."
          } else {
            "generateKeliverAppComponents could not write the agent page ${page.name} (the reason is above)."
          },
        )
      }
    }
    stamp.orNull?.asFile?.let {
      it.parentFile.mkdirs()
      it.writeText("ok\n")
    }
  }
}

/** The generator's `--app-agent-page` arguments (Llms.kt in keliver-compose-generator). */
internal fun appAgentPageArgs(group: String, title: String, summary: String, editorFile: File, out: File, check: Boolean): List<String> = buildList {
  add("--app-agent-page")
  add("--group")
  add(group)
  add("--title")
  add(title)
  add("--summary")
  add(summary)
  add("--editor")
  add(editorFile.absolutePath)
  add("--out")
  add(out.absolutePath)
  if (check) add("--check")
}

/** The generator's `--app-components` arguments (AppComponents.kt in keliver-compose-generator). */
internal fun appComponentsArgs(
  group: String,
  schemaPackage: String,
  schemaName: String,
  lock: File,
  sourceSets: Map<String, List<String>>,
  classpath: List<File>,
  schemaDir: File,
  guestDir: File,
  hostDir: File,
  editorFile: File,
  rootPackage: String?,
  rootName: String?,
  rootLock: File?,
  rootSchemaDir: File?,
  keliverGroups: List<String>,
  check: Boolean,
): List<String> = buildList {
  add("--app-components")
  add("--group")
  add(group)
  add("--schema-package")
  add(schemaPackage)
  add("--schema-name")
  add(schemaName)
  add("--lock")
  add(lock.absolutePath)
  for ((name, dirs) in sourceSets.toSortedMap()) {
    for (dir in dirs) {
      add("--source-set")
      add("$name=$dir")
    }
  }
  add("--classpath")
  add(classpath.joinToString(File.pathSeparator) { it.absolutePath })
  add("--out-schema")
  add(schemaDir.absolutePath)
  add("--out-guest")
  add(guestDir.absolutePath)
  add("--out-host")
  add(hostDir.absolutePath)
  add("--out-editor")
  add(editorFile.absolutePath)
  if (rootPackage != null) {
    add("--root-package")
    add(rootPackage)
    add("--root-name")
    add(requireNotNull(rootName) { "keliverAppComponents.root: set name with packageName" })
    add("--root-lock")
    add(requireNotNull(rootLock).absolutePath)
    add("--out-root-schema")
    add(requireNotNull(rootSchemaDir) { "keliverAppComponents.root: set schemaDir with packageName" }.absolutePath)
    add("--keliver-groups")
    add(keliverGroups.joinToString(","))
  }
  if (check) add("--check")
}
