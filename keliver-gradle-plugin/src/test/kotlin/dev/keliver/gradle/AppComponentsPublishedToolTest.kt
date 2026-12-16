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
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.prop
import java.io.File
import org.gradle.testkit.runner.BuildTask
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome.FAILED
import org.gradle.testkit.runner.TaskOutcome.SUCCESS
import org.junit.Test

/**
 * MS4-54: `dev.keliver.app-components` outside this repository. The plugin resolves
 * `dev.keliver:keliver-compose-generator:<plugin version>` from a Maven repository (not the in-repo project),
 * so an adopter's build runs the generator that was published in build-support's "tool" mode.
 *
 * The repository is `build/localMaven` (the repository every module's `LocalMaven` publication task writes,
 * under the repo's build directory: disposable, never ~/.m2). The `test` task publishes the generator, the
 * annotation, and the plugin there first. A copy of `app-components-fixture`'s `components` module and the
 * checked-in files it is compared against is built in a project of its own under `build/`, with no
 * `dev.keliver.internal` property, so only published coordinates can resolve.
 *
 * The build needs Compose's desktop jars (Maven Central / Google): it is not hermetic. CI's runners fetch
 * them for the repository's own build already; offline, run the other tests with `--tests` filters.
 */
class AppComponentsPublishedToolTest {
  private val repoRoot = File("..").canonicalFile
  private val localMaven = File(repoRoot, "build/localMaven")

  /** A fresh copy of the fixture app under build/, rewritten to resolve everything from [localMaven]. */
  private fun publishedFixture(name: String): File {
    val dir = File(repoRoot, "build/app-components-published/$name").canonicalFile
    dir.deleteRecursively()
    val source = File(repoRoot, "app-components-fixture")
    for (module in listOf("components", "schema", "compose", "composeui", "root-schema", "docs")) {
      val from = File(source, module)
      // Not each module's build/ or .kotlin/: stale output, and wasted I/O after the full-graph build.
      from.walkTopDown().onEnter { it.name != "build" && it.name != ".kotlin" }.filter { it.isFile }.forEach {
        it.copyTo(File(dir, "$module/${it.relativeTo(from).path}"), overwrite = true)
      }
    }
    // Only the checked-in inputs and outputs are compared; the siblings are plain directories (not in settings).

    val components = File(dir, "components/build.gradle")
    val original = components.readText()
    val annotationsDep = "implementation projects.keliverComposeAnnotations"
    check(annotationsDep in original) { "app-components-fixture/components/build.gradle changed: update this test" }
    components.writeText(original.replace(annotationsDep, "implementation 'dev.keliver:keliver-compose-annotations:$redwoodVersion'"))

    val catalog = File(repoRoot, "gradle/libs.versions.toml").absolutePath
    File(dir, "settings.gradle").writeText(
      """
      |rootProject.name = 'app-components-published'
      |include ':components'
      |dependencyResolutionManagement {
      |  versionCatalogs { libs { from(files('$catalog')) } }
      |}
      |
      """.trimMargin(),
    )
    File(dir, "gradle.properties").writeText("kotlin.mpp.stability.nowarn=true\n")
    val repositories = """
      |maven { url = uri('${localMaven.toURI()}') }
      |mavenCentral()
      |google()
    """.trimMargin()
    File(dir, "build.gradle").writeText(
      """
      |buildscript {
      |  dependencies {
      |    classpath 'dev.keliver:keliver-gradle-plugin:$redwoodVersion'
      |    classpath libs.kotlin.gradlePlugin
      |    classpath libs.kotlin.composePlugin
      |  }
      |  repositories {
      |    $repositories
      |  }
      |}
      |allprojects {
      |  repositories {
      |    $repositories
      |  }
      |}
      |
      """.trimMargin(),
    )
    return dir
  }

  private fun runner(dir: File, vararg tasks: String): GradleRunner =
    GradleRunner.create()
      .withProjectDir(dir)
      .withArguments(*tasks, "--no-build-cache", "--stacktrace")
      .withDebug(true) // Do not use a daemon.

  /** The generator resolves as a published artifact at the plugin's version, never as a project. */
  @Test fun theGeneratorResolvesFromTheRepositoryNotTheProject() {
    val dir = publishedFixture("resolves")
    val result = runner(dir, ":components:dependencies", "--configuration", "keliverComposeGenerator").build()
    assertThat(result.output).contains("dev.keliver:keliver-compose-generator:$redwoodVersion")
    assertThat(result.output).doesNotContain("project :keliver-compose-generator")
    // An unresolvable artifact prints "<coordinate> FAILED" and still contains the coordinate.
    assertThat(result.output).doesNotContain("FAILED")
    // The repository's metadata was read: the generator's own dependencies (the compiler's PSI) came with it.
    assertThat(result.output).contains("org.jetbrains.kotlin:kotlin-compiler-embeddable")
    // The module's own metadata: its dependencies come with it (the compiler's PSI), so the javaexec classpath is complete.
    assertThat(File(localMaven, "dev/keliver/keliver-compose-generator/$redwoodVersion/keliver-compose-generator-$redwoodVersion.pom").exists())
      .isEqualTo(true)
  }

  /** The published generator runs the plugin's check on a copy of the fixture app, and it passes: nothing is stale. */
  @Test fun checkKeliverAppComponentsRunsOnThePublishedGenerator() {
    val dir = publishedFixture("check")
    val result = runner(dir, ":components:checkKeliverAppComponents").build()
    assertThat(result.task(":components:checkKeliverAppComponents")!!).prop(BuildTask::getOutcome).isEqualTo(SUCCESS)
  }

  /** The check really ran the tool: a hand-edited generated file is reported stale by the published jar. */
  @Test fun theCheckFailsOnAStaleFile() {
    val dir = publishedFixture("stale")
    val generated = File(dir, "schema/src/main/kotlin/example/app/schema/Generated.kt")
    generated.appendText("\n// hand edit\n")
    val result = runner(dir, ":components:checkKeliverAppComponents").buildAndFail()
    assertThat(result.task(":components:checkKeliverAppComponents")!!).prop(BuildTask::getOutcome).isEqualTo(FAILED)
    assertThat(result.output).contains("checkKeliverAppComponents failed")
  }

  /** MS4-34: the app group's agent page is part of the check, and `generateKeliverAppComponents` restores it. */
  @Test fun theCheckFailsOnAStaleAgentPageAndGenerateRestoresIt() {
    val dir = publishedFixture("agent-page")
    val page = File(dir, "docs/agent/fixture.md")
    val fresh = page.readText()
    assertThat(fresh).contains("`PriceTag(")
    page.appendText("\nhand edit\n")
    val failed = runner(dir, ":components:checkKeliverAppComponents").buildAndFail()
    assertThat(failed.output).contains("the agent page fixture.md is stale")
    runner(dir, ":components:generateKeliverAppComponents").build()
    assertThat(page.readText()).isEqualTo(fresh)
  }
}
