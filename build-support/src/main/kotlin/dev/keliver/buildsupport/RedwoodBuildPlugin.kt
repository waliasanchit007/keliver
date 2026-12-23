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

import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.gradle.BaseExtension
import com.diffplug.gradle.spotless.SpotlessExtension
import com.diffplug.gradle.spotless.SpotlessTask
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import dev.keliver.buildsupport.JsTests.NodeJs
import dev.keliver.buildsupport.TargetGroup.Common
import dev.keliver.buildsupport.TargetGroup.CommonWithAndroid
import dev.keliver.buildsupport.TargetGroup.Tooling
import dev.keliver.buildsupport.TargetGroup.ToolkitAllWithoutAndroid
import dev.keliver.buildsupport.TargetGroup.ToolkitAndroid
import dev.keliver.buildsupport.TargetGroup.ToolkitComposeUi
import dev.keliver.buildsupport.TargetGroup.ToolkitHtml
import dev.keliver.buildsupport.TargetGroup.ToolkitIos
import dev.keliver.buildsupport.TargetGroup.TreehouseCommon
import dev.keliver.buildsupport.TargetGroup.TreehouseGuest
import dev.keliver.buildsupport.TargetGroup.TreehouseHost
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.validation.ApiValidationExtension
import kotlinx.validation.ExperimentalBCVApi
import org.gradle.accessors.dm.LibrariesForLibs
import org.gradle.api.Action
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.java.TargetJvmEnvironment
import org.gradle.api.plugins.AppliedPlugin
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.plugins.JavaPlugin.TEST_TASK_NAME
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.TaskContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Zip
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
import org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED
import org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED
import org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED
import org.jetbrains.dokka.gradle.DokkaTaskPartial
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJsCompile
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation.Companion.TEST_COMPILATION_NAME
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.gradle.tasks.FatFrameworkTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.jetbrains.kotlin.konan.target.KonanTarget

// Default Gradle coordinate group. `dev.keliver` is the project's own
// reverse-DNS namespace, verified on Maven Central via the keliver.dev
// domain — so both GitHub Packages and Central publish under it directly,
// no override needed. Because the Gradle plugin IDs are also `dev.keliver.*`,
// their marker artifacts fall under this owned namespace too (which is what
// lets the Gradle plugin publish to Central at all). The `keliverGroupId`
// property remains a general escape hatch for forks that need different
// coordinates. See docs/MAVEN_CENTRAL_SETUP.md.
private const val KELIVER_GROUP_ID = "dev.keliver"

private fun Project.keliverGroupId(): String =
  providers.gradleProperty("keliverGroupId").getOrElse(KELIVER_GROUP_ID)

// HEY! If you change the major version update release.yaml doc folder.
// Overridable via the `keliverVersion` Gradle property — e.g. a Maven
// Central release passes `-PkeliverVersion=0.1.0` (no `-SNAPSHOT`) because
// the Central *deployment* flow only accepts release versions; the default
// keeps `-SNAPSHOT` for ongoing development after the 0.1.0 release.
private const val KELIVER_VERSION = "0.4.1"

private fun Project.keliverVersion(): String =
  providers.gradleProperty("keliverVersion").getOrElse(KELIVER_VERSION)

private val isCiEnvironment = System.getenv("CI") == "true"

/** Set by ci.yml's Build job: debug iOS simulator links never come from the build cache. */
private const val LINK_WITHOUT_BUILD_CACHE_ENV = "KELIVER_CI_LINK_WITHOUT_BUILD_CACHE"

/**
 * Matches a file that gets the Keliver license header: every file that does NOT start with a
 * Redwood-derived "Square, Inc." notice, which it keeps (Apache 2.0, section 4(c)). Spotless
 * applies (and checks) the header only to such files; it normalizes line endings to `\n` before
 * its steps run.
 *
 * Only a notice dated 2025 or earlier counts as Redwood-derived (in a range, both years): the
 * fork began in 2026 and upstream Redwood had no later Square notice at the fork base
 * (`7da0b0445`), so a "2026 Square, Inc." file is a Keliver file copied from a template and is
 * given the Keliver header. Upstream is still active: before porting an upstream file dated 2026
 * or later, widen this exemption, or Spotless replaces Square's notice (a section 4(c) breach).
 *
 * A file that starts with The Android Open Source Project's notice keeps it too (MS4-05b: Google's
 * Compose samples, vendored unchanged under `keliver-compose-google-samples/vendored/`, which is
 * outside every `src/` so ktlint never reformats them either; this rule keeps their notice if one
 * is ever copied into a source set). **This exemption is repo-wide, not scoped to that folder**: any
 * Kotlin or Java file anywhere in the repository that begins with an AOSP notice keeps it and gets no
 * Keliver header (legally the right default for copied code; a Keliver-authored file must not start with one).
 *
 * Spotless replaces everything before the first [KELIVER_HEADER_DELIMITER] line with the header,
 * so a short Keliver notice is made the full one, and a comment written above the package line
 * is replaced: a file's own documentation goes below its package/import block, or into the KDoc
 * of its main declaration.
 */
internal const val GETS_KELIVER_HEADER =
  """\A(?!/\*\n \* Copyright \(C\) 20(1\d|2[0-5])(-20(1\d|2[0-5]))? Square, Inc\.\n)""" +
    """(?!/\*\n \* Copyright (\(C\) )?\d{4}(-\d{4})? The Android Open Source Project\n)"""

/**
 * Where a Kotlin file's license header ends: its first `package`, `@file` or `import` line
 * (Spotless's default), or, in a root-package file with none of them, the first KDoc. A file
 * with neither fails `spotlessCheck` and `spotlessApply` ("Unable to find delimiter").
 */
internal const val KELIVER_HEADER_DELIMITER = """(package |@file|import |/\*\*)"""

@Suppress("unused") // Invoked reflectively by Gradle.
class RedwoodBuildPlugin : Plugin<Project> {
  private lateinit var libs: LibrariesForLibs

  override fun apply(target: Project) {
    target.group = target.keliverGroupId()
    target.version = target.keliverVersion()

    libs = target.extensions.getByName("libs") as LibrariesForLibs

    target.extensions.add(
      RedwoodBuildExtension::class.java,
      "redwoodBuild",
      RedwoodBuildExtensionImpl(target),
    )

    target.configureCommonSpotless()
    target.configureCommonTesting()
    target.configureSkikoForWebTests()
    target.configureJsTestTimeouts()
    target.configureCommonAndroid()
    target.configureCommonKotlin()
    // NF2: Keliver's Zipline fork, the only one (ZiplineFork.kt).
    target.configureZiplineGuestLongAsBigInt()
    target.refuseUpstreamZipline()
  }

  private fun Project.configureCommonSpotless() {
    plugins.apply("com.diffplug.spotless")
    val spotless = extensions.getByName("spotless") as SpotlessExtension
    // New files get the Keliver contributors notice. Files derived from Redwood keep their
    // Square, Inc. notice (Apache 2.0, section 4(c)): the header step skips any file that already
    // starts with one dated 2025 or earlier (GETS_KELIVER_HEADER), so neither spotlessCheck nor spotlessApply touches it.
    val licenseHeaderFile = rootProject.file("gradle/license-header.txt")
    spotless.apply {
      // The nested build-support Gradle project contains Java sources. Use our root project to
      // target its sources rather than duplicating the Spotless setup in multiple places.
      if (path == ":") {
        java {
          it.target("build-support/keliver-settings/src/**/*.java")
          it.googleJavaFormat(libs.googleJavaFormat.get().version)
          it.licenseHeaderFile(licenseHeaderFile)
            .onlyIfContentMatches(GETS_KELIVER_HEADER)
        }
      }

      kotlin {
        // The nested build-support Gradle project contains Kotlin sources. Use our root project to
        // target its sources rather than duplicating the Spotless setup in multiple places.
        if (path == ":") {
          it.target("build-support/src/**/*.kt")
        } else {
          it.target("src/**/*.kt")
          // Avoid 'build' folders within test fixture projects which may contain generated sources.
          it.targetExclude("src/test/fixture/**/build/**")
        }
        it.ktlint(libs.ktlint.get().version)
          .customRuleSets(
            listOf(
              libs.ktlintComposeRules.get().toString(),
            ),
          )
          .editorConfigOverride(
            mapOf(
              // Named, not left to ktlint's default. With the style implicit, a fresh JVM (every CI
              // run, `--no-daemon`) did not report the `&&` chain in Defaults.kt that a warm
              // daemon did, so a pull request passed what main's CI rejected (#377, 2026-12-04).
              // "intellij_idea" is the style the effective properties already showed.
              "ktlint_code_style" to "intellij_idea",
              // Named, not left to ktlint's default: left unset, ktlint 1.3.1 ran `condition-wrapping`
              // in some fresh JVMs and not in others (the same file passed and failed alternately, locally
              // and on CI, in fresh JVMs with no build cache: #420's SpanStyle.kt, 2026-12-12; #377's
              // Defaults.kt was the same rule). Disabled, as intellij_idea is meant to leave it (naming the
              // style alone did not keep it off): an `&&` chain may wrap several operands per line, and a
              // chain already one operand per line still passes.
              "ktlint_standard_condition-wrapping" to "disabled",
              // The other rules ktlint 1.3.1 documents as run only under `ktlint_official` ("only run when
              // `ktlint_code_style` is set to `ktlint_official` or when the rule is enabled explicitly": ktlint's standard
              // rules page, documentation/snapshot/docs/rules/standard.md, read 2026-12-13, not at the 1.3.1 tag) and its
              // experimental rules (off unless `ktlint_standard_<id> = enabled`: rules/experimental.md), named off as
              // condition-wrapping is, so no fresh JVM can turn one on. Disabling only removes findings. Cited from those two
              // pages only; a rule 1.3.1 gates in code without saying so in its docs is not listed. Re-check this list on a
              // ktlint upgrade: a rule that leaves experimental status would otherwise stay disabled unnoticed.
              "ktlint_standard_blank-line-before-declaration" to "disabled",
              "ktlint_standard_chain-method-continuation" to "disabled",
              "ktlint_standard_if-else-bracing" to "disabled",
              "ktlint_standard_if-else-wrapping" to "disabled",
              "ktlint_standard_multiline-expression-wrapping" to "disabled",
              "ktlint_standard_no-blank-line-in-list" to "disabled",
              "ktlint_standard_no-consecutive-comments" to "disabled",
              "ktlint_standard_no-empty-first-line-in-class-body" to "disabled",
              "ktlint_standard_string-template-indent" to "disabled",
              "ktlint_standard_try-catch-finally-spacing" to "disabled",
              "ktlint_standard_blank-lines-between-when-conditions" to "disabled",
              "ktlint_standard_kdoc" to "disabled",
              "ktlint_standard_mixed-condition-operators" to "disabled",
              "ktlint_standard_square-brackets-spacing" to "disabled",
              // Lowercase names are great for grouping multiple functions and/or types.
              "ktlint_standard_filename" to "disabled",
              // Making something an expression body should be a choice around readability.
              "ktlint_standard_function-expression-body" to "disabled",
              "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
              "ktlint_compose_compositionlocal-allowlist" to "disabled",
              // mutableStateOf(0) -> mutableIntStateOf(0) is a performance change to the host
              // renderers' widget state (about 85 properties in keliver-material-composeui),
              // to be made and measured on its own, not as a lint fix.
              "ktlint_compose_mutable-state-autoboxing" to "disabled",
            ),
          )
        it.licenseHeaderFile(licenseHeaderFile, KELIVER_HEADER_DELIMITER)
          .onlyIfContentMatches(GETS_KELIVER_HEADER)
      }
    }

    // `--rerun-tasks` makes Spotless's incremental task process no files when the previous run left
    // its output under build/spotless-clean (a run that failed always does), so the next
    // `spotlessCheck --rerun-tasks` PASSES on a file CI rejects (alternating fail/pass, #339,
    // #345, #354). Refuse it rather than report a check that did not run. Drop it: a plain
    // `spotlessCheck` re-checks every changed file. The flag and the path are read at configuration
    // time, so the action captures neither the Project nor the task.
    val rerunTasks = gradle.startParameter.isRerunTasks
    tasks.withType(SpotlessTask::class.java).configureEach { task ->
      val path = task.path
      task.doFirst {
        check(!rerunTasks) {
          "$path: --rerun-tasks makes Spotless skip files and report a false pass (see " +
            "CLAUDE.md). Run it without --rerun-tasks; to force a re-check, delete the module's " +
            "build/spotless-clean directory."
        }
      }
    }
  }

  private fun Project.configureCommonTesting() {
    tasks.withType(AbstractTestTask::class.java).configureEach { task ->
      task.testLogging {
        if (isCiEnvironment) {
          it.events = setOf(FAILED, SKIPPED, PASSED)
        }
        it.exceptionFormat = FULL
      }
    }
  }

  private fun Project.configureCommonAndroid() {
    plugins.withId("com.android.base") {
      val android = extensions.getByName("android") as BaseExtension
      android.apply {
        // 37: Zipline 1.28.0's and AndroidX Compose 1.12's Android artifacts require it (their AAR
        // metadata's minCompileSdk), so consumers of either compile against 37 too.
        compileSdkVersion(37)
        compileOptions {
          it.sourceCompatibility = JavaVersion.VERSION_11
          it.targetCompatibility = JavaVersion.VERSION_11
        }
        defaultConfig {
          // 23 for every Android artifact: AndroidX Compose (since 1.11) and Zipline 1.28.0 need it.
          it.minSdk = 23
          it.targetSdk = 33
        }
        lintOptions {
          it.isCheckDependencies = true
          it.isCheckReleaseBuilds = false // Full lint runs as part of 'build' task.
        }
      }
    }

    plugins.withId("com.android.application") {
      val android = extensions.getByName("android") as BaseExtension
      android.packagingOptions.apply {
        // Keep native symbols for diagnosing sample application crashes.
        doNotStrip("**/*.so")
      }
      val androidComponents = extensions.getByType(AndroidComponentsExtension::class.java)
      androidComponents.beforeVariants {
        // Disable the release build type for sample applications because we never need it.
        if (it.buildType == "release") {
          it.enable = false
        }
      }
    }

    // Work around Guava problem. See https://github.com/cashapp/paparazzi/issues/906.
    plugins.withId("app.cash.paparazzi") {
      dependencies.constraints {
        it.add("testImplementation", "com.google.guava:guava") {
          it.attributes {
            it.attribute(
              TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
              objects.named(TargetJvmEnvironment::class.java, TargetJvmEnvironment.STANDARD_JVM),
            )
          }
          it.because(
            "LayoutLib and sdk-common depend on Guava's -jre published variant." +
              "See https://github.com/cashapp/paparazzi/issues/906.",
          )
        }
      }

      // These modules compile against 37 (AndroidX Compose 1.12 requires it), but Paparazzi 1.3's
      // layoutlib is older: it copies android.os.Build from layoutlib's _Original_Build and fails
      // on the nested classes API 37 added. Its tests run against API 35's android.jar instead.
      // Paparazzi 2.0 (AGP 9 support) needs a Java 21 runtime; drop this when the build moves.
      val sdkDir = (extensions.getByName("android") as BaseExtension).sdkDirectory
      val testAndroidJar = File(sdkDir, "platforms/android-35/android.jar")
      tasks.withType(Test::class.java).configureEach { test ->
        // Only AGP's unit-test tasks (testDebugUnitTest, testReleaseUnitTest), where Paparazzi
        // runs. A Kotlin Multiplatform module's desktop jvmTest is a Test task too, and must keep
        // Gradle's reporter and stay free of android.jar.
        if (!(test.name.startsWith("test") && test.name.endsWith("UnitTest"))) return@configureEach
        test.doFirst {
          // Paparazzi 1.3 installs its own HTML test reporter (reflectively, through the internal
          // AbstractTestTask.setTestReporter); it calls a Gradle-internal API that Gradle 9.6+
          // changed (TestResultsProvider.hasOutput) and fails the task after the tests pass.
          // Swap in a no-op one the same way. The JUnit XML results are kept; only Paparazzi's
          // HTML report is lost. Note that these tasks only render the snapshots; they compare
          // nothing. Only verifyPaparazzi* fails on a visual change, and CI does not run it.
          val setter = AbstractTestTask::class.java.declaredMethods.single { it.name == "setTestReporter" }
          val reporterType = setter.parameterTypes.single()
          val noOp = Proxy.newProxyInstance(reporterType.classLoader, arrayOf(reporterType)) { _, _, _ -> null }
          setter.isAccessible = true
          setter.invoke(test, noOp)

          check(testAndroidJar.isFile) { "Paparazzi tests need the API 35 SDK platform: $testAndroidJar" }
          // AGP puts a (mockable) copy of compileSdk's android.jar on the unit-test classpath.
          test.classpath = test.classpath.filter { it.name != "android.jar" } +
            files(testAndroidJar)
        }
      }
    }
  }

  private fun Project.configureCommonKotlin() {
    tasks.withType(KotlinCompilationTask::class.java).configureEach {
      it.compilerOptions.freeCompilerArgs.addAll(
        // https://kotlinlang.org/docs/whatsnew13.html#progressive-mode
        "-progressive",
        "-Xexpect-actual-classes",
      )
    }

    val javaVersion = JavaVersion.VERSION_11
    tasks.withType(KotlinJvmCompile::class.java).configureEach {
      it.compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(javaVersion.toString()))
        freeCompilerArgs.addAll(
          // The Kotlin 2.2+ spelling of -Xjvm-default=all (deprecated, a warning on 2.4).
          "-jvm-default=no-compatibility",
        )
      }
    }
    // Kotlin requires the Java compatibility matches.
    tasks.withType(JavaCompile::class.java).configureEach {
      it.sourceCompatibility = javaVersion.toString()
      it.targetCompatibility = javaVersion.toString()
    }

    withKotlinPlugins {
      // Apply opt-in annotations everywhere except the test-app schema where we want to ensure the
      // generated code isn't relying on them (without also generating appropriate opt-ins).
      if (!path.startsWith(":test-app:schema:")) {
        sourceSets.configureEach {
          it.languageSettings.optIn("dev.keliver.leaks.RedwoodLeakApi")
          it.languageSettings.optIn("dev.keliver.yoga.RedwoodYogaApi")
          it.languageSettings.optIn("kotlin.experimental.ExperimentalObjCName")
          it.languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
          it.languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
        }
      }
    }

    plugins.withId("org.jetbrains.kotlin.multiplatform") {
      val kotlin = extensions.getByName("kotlin") as KotlinMultiplatformExtension

      // Compose runtime 1.11 still depends on kotlinx-coroutines 1.9.0, whose klibs were built
      // against Kotlin 2.0 and call the old SubclassOptInRequired(KClass) constructor, which the
      // Kotlin 2.4 stdlib no longer has. A module that gets coroutines only through Compose then
      // fails to link a JS/wasm executable. The constraint is published in the Gradle module
      // metadata, so consumers of these libraries resolve the Kotlin 2.4-built coroutines too.
      dependencies.constraints.add("commonMainApi", libs.kotlinx.coroutines.core.get().toString()) {
        it.because("coroutines < 1.11 klibs do not link against the Kotlin 2.4 stdlib")
      }

      // We set the JVM target (the bytecode version) above for all Kotlin-based Java bytecode
      // compilations, but we also need to set the JDK API version for the Kotlin JVM targets to
      // prevent linking against newer JDK APIs (the Android targets link against the android.jar).
      kotlin.targets.withType(KotlinJvmTarget::class.java) { target ->
        target.compilations.configureEach {
          it.compileTaskProvider.configure { task ->
            task.compilerOptions.freeCompilerArgs.add("-Xjdk-release=$javaVersion")
          }
        }
      }

      kotlin.targets.withType(KotlinNativeTarget::class.java) { target ->
        target.binaries.withType(Framework::class.java) {
          it.linkerOpts += "-lsqlite3"
        }
      }

      // Disable the release linking tasks because we never need it for iOS sample applications.
      // TODO Switch to https://youtrack.jetbrains.com/issue/KT-54424 when it is supported.
      kotlin.targets.withType(KotlinNativeTarget::class.java) { target ->
        target.binaries.configureEach {
          if (it.buildType == NativeBuildType.RELEASE) {
            it.linkTaskProvider.configure {
              it.enabled = false
            }
          }
        }
      }
      tasks.withType(FatFrameworkTask::class.java).configureEach {
        if (it.name.contains("Release")) {
          it.enabled = false
        }
      }

      // ci.yml's Build job keeps Kotlin/Native's library caches between runs (its kn-caches
      // steps) and sets this variable. Kotlin/Native builds a library's cache only while a link
      // that needs it runs, so a debug simulator link that Gradle's build cache serves FROM-CACHE
      // builds none. The first save from main after #322 took all six simulator test links from
      // the build cache and kept 8.8 MiB of about 129. With this, those links always run on CI:
      // on warm caches a link takes about a minute, and a link whose inputs changed (most pull
      // requests change one) gains nothing from the build cache anyway.
      if (providers.environmentVariable(LINK_WITHOUT_BUILD_CACHE_ENV).orNull == "true") {
        kotlin.targets.withType(KotlinNativeTarget::class.java) { target ->
          if (target.konanTarget == KonanTarget.IOS_SIMULATOR_ARM64) {
            target.binaries.configureEach { binary ->
              if (binary.buildType == NativeBuildType.DEBUG) {
                binary.linkTaskProvider.configure { link ->
                  link.outputs.doNotCacheIf(
                    "$LINK_WITHOUT_BUILD_CACHE_ENV: Kotlin/Native builds its library caches " +
                      "only while a link runs",
                  ) { true }
                }
              }
            }
          }
        }
      }
    }

    tasks.withType(KotlinJsCompile::class.java) {
      it.compilerOptions.freeCompilerArgs.addAll(
        // https://github.com/JetBrains/compose-multiplatform/issues/3421
        // Kotlin 2.4 cannot turn partial linkage off (-Xpartial-linkage is deprecated); reporting
        // its findings as errors keeps an unlinkable call a compile failure, as "disable" did.
        "-Xpartial-linkage-loglevel=ERROR",
        // https://github.com/JetBrains/compose-multiplatform/issues/3418
        "-Xklib-enable-signature-clash-checks=false",
        // Translate capturing lambdas into anonymous JS functions rather than hoisting parameters
        // and creating a named sibling function. Only affects targets which produce actual JS.
        "-Xir-generate-inline-anonymous-functions",
      )
    }
  }
}

private class RedwoodBuildExtensionImpl(private val project: Project) : RedwoodBuildExtension {
  override fun targets(modifiedGroup: ModifiedTargetGroup) {
    when (modifiedGroup.group) {
      Common -> {
        project.applyKotlinMultiplatform {
          iosTargets()
          modifiedGroup[JsTests, NodeJs].applyTo(js())
          modifiedGroup[WasmJs]?.applyTo(this) // opt-in Compose-for-Web (Wasm)
          jvm()
        }
        // Needed for lint in downstream Android projects to analyze this dependency.
        project.plugins.apply("com.android.lint")
      }
      CommonWithAndroid -> {
        project.plugins.apply("com.android.library")
        project.applyKotlinMultiplatform {
          androidTarget().publishLibraryVariants("release")
          iosTargets()
          modifiedGroup[JsTests, NodeJs].applyTo(js())
          modifiedGroup[WasmJs]?.applyTo(this) // opt-in Compose-for-Web (Wasm)
          jvm()
        }
      }
      Tooling -> {
        project.applyKotlinJvm {
          // Not every project needs this, but it's cheap to do everywhere.
          project.injectTestSourcesForParsing(this)
        }
        // Needed for lint in downstream Android projects to analyze this dependency.
        project.plugins.apply("com.android.lint")
      }
      ToolkitAllWithoutAndroid -> {
        project.applyKotlinMultiplatform {
          iosTargets()
          js().browser()
          modifiedGroup[WasmJs]?.applyTo(this) // opt-in Compose-for-Web (Wasm)
          jvm()
        }
        // Needed for lint in downstream Android projects to analyze this dependency.
        project.plugins.apply("com.android.lint")
      }
      ToolkitAndroid -> {
        project.plugins.apply("com.android.library")
        project.plugins.apply("org.jetbrains.kotlin.android")
      }
      ToolkitIos -> {
        project.applyKotlinMultiplatform {
          iosTargets()
        }
      }
      ToolkitHtml -> {
        project.applyKotlinMultiplatform {
          js().browser()
        }
      }
      ToolkitComposeUi -> {
        project.plugins.apply("com.android.library")
        project.applyKotlinMultiplatform {
          androidTarget().publishLibraryVariants("release")
          iosTargets()
          js().browser() // Compose-for-Web (legacy js canvas)
          modifiedGroup[WasmJs]?.applyTo(this) // opt-in Compose-for-Web (Wasm canvas — skiko)
          jvm()
        }
      }
      TreehouseCommon -> {
        project.plugins.apply("com.android.library")
        project.applyKotlinMultiplatform {
          androidTarget().publishLibraryVariants("release")
          iosTargets()
          js().nodejs()
          jvm()
        }
      }
      TreehouseGuest -> {
        project.applyKotlinMultiplatform {
          js().nodejs()
          // Opt-in, for guest libraries the browser editor also loads (keliver-nav, ED2). Never on a
          // Zipline-dependent module: Zipline has no wasm target.
          modifiedGroup[WasmJs]?.applyTo(this)
          jvm() // For easier testing.
        }
      }
      TreehouseHost -> {
        project.plugins.apply("com.android.library")
        project.applyKotlinMultiplatform {
          androidTarget().publishLibraryVariants("release")
          iosTargets()
          jvm()
        }
      }
    }
  }

  private fun Project.injectTestSourcesForParsing(kotlin: KotlinJvmProjectExtension) {
    // In order to simplify writing test schemas, inject the test sources and
    // test classpath as properties into the test runtime. This allows testing
    // the FIR-based parser on sources written inside the test case. Cool!
    tasks.named(TEST_TASK_NAME, Test::class.java).configure {
      val compilation = kotlin.target.compilations.getByName(TEST_COMPILATION_NAME)

      val sources = compilation.defaultSourceSet.kotlin.sourceDirectories.files
      it.systemProperty("redwood.internal.sources", sources.joinToString(File.pathSeparator))

      val classpath = project.configurations.getByName(compilation.compileDependencyConfigurationName).files
      it.systemProperty("redwood.internal.classpath", classpath.joinToString(File.pathSeparator))

      // FIR is heap hungry.
      it.maxHeapSize = "2g"
      // Each FIR parse leaves memory behind that the next test class does not get back, so one test
      // JVM for a whole module slows to a crawl and then runs out of heap. On CI the recovered
      // test-app fixture's codegen tests took 3.6 minutes on main and failed with OutOfMemoryError
      // once one more parsing test was added (2026-12-04, #376). A fresh JVM every few classes
      // bounds what piles up.
      it.forkEvery = 4
    }
  }

  override fun targets(group: TargetGroup) {
    targets(ModifiedTargetGroup(group, emptyMap()))
  }

  override fun publishing() = publishing(tool = false)

  override fun toolPublishing() = publishing(tool = true)

  private fun publishing(tool: Boolean) {
    val isBom = project.path == ":keliver-bom"
    if (tool) {
      // A tool has no API dump: a multiplatform module would publish klibs nobody tracks.
      project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
        error("Project ${project.path}: toolPublishing() is for JVM-only tools; a multiplatform module uses publishing().")
      }
    }

    project.plugins.apply("com.vanniktech.maven.publish")

    val publishing = project.extensions.getByName("publishing") as PublishingExtension
    publishing.apply {
      repositories {
        it.maven {
          it.name = "LocalMaven"
          it.url = project.rootProject.layout.buildDirectory.asFile.get().resolve("localMaven").toURI()
        }

        // Want to push to an internal repository for testing?
        // Set the following properties in ~/.gradle/gradle.properties.
        //
        // internalUrl=YOUR_INTERNAL_URL
        // internalUsername=YOUR_USERNAME
        // internalPassword=YOUR_PASSWORD
        //
        // Then run the following command to publish a new internal release:
        //
        // ./gradlew publishAllPublicationsToInternalRepository -DRELEASE_SIGNING_ENABLED=false
        val internalUrl = project.providers.gradleProperty("internalUrl")
        val internalUsername = project.providers.gradleProperty("internalUsername")
        val internalPassword = project.providers.gradleProperty("internalPassword")
        if (internalUrl.isPresent && internalUsername.isPresent && internalPassword.isPresent) {
          it.maven {
            it.name = "internal"
            it.setUrl(internalUrl)
            it.credentials {
              it.username = internalUsername.get()
              it.password = internalPassword.get()
            }
          }
        }
      }
    }

    val mavenPublishing = project.extensions.getByName("mavenPublishing") as MavenPublishBaseExtension
    mavenPublishing.apply {
      // Auto-publish the Central deployment once it validates (default).
      // Pass `-PkeliverAutoRelease=false` to upload in "review" mode: the
      // deployment lands in the Sonatype portal as VALIDATED-but-unpublished
      // so a human can inspect it and click Publish (or Drop). Useful for a
      // first release / dry run before committing to an immutable publish.
      val autoRelease = project.providers.gradleProperty("keliverAutoRelease")
        .map { it.toBoolean() }.getOrElse(true)
      publishToMavenCentral(automaticRelease = autoRelease)
      if (project.providers.systemProperty("RELEASE_SIGNING_ENABLED").getOrElse("true").toBoolean()) {
        signAllPublications()
      }

      // `project.group` / `project.version` are set from `keliverGroupId()`
      // / `keliverVersion()` in apply(), so the coordinate honors the
      // `-PkeliverGroupId=` and `-PkeliverVersion=` overrides (e.g. the
      // io.github.* vanity namespace + a non-SNAPSHOT version for a Maven
      // Central release).
      coordinates(project.group.toString(), project.name, project.version.toString())

      pom { pom ->
        pom.name.set(project.name)
        pom.description.set(
          "Server-driven UI for Compose Multiplatform — a production-hardened " +
            "fork of Cash App Redwood. Render Kotlin Compose UI on Android and iOS " +
            "from JavaScript bundles delivered over the network.",
        )
        // Inception year of the Keliver fork (the upstream Cash App Redwood
        // project's inception is preserved in the credit / licensing copy
        // of the README and LICENSE).
        pom.inceptionYear.set("2026")
        pom.url.set("https://github.com/waliasanchit007/keliver")

        pom.licenses {
          it.license { license ->
            license.name.set("Apache-2.0")
            license.url.set("https://www.apache.org/licenses/LICENSE-2.0")
            license.distribution.set("repo")
          }
        }

        pom.developers {
          it.developer { developer ->
            developer.id.set("waliasanchit007")
            developer.name.set("Sanchit Walia")
            developer.url.set("https://github.com/waliasanchit007")
          }
        }

        pom.scm { scm ->
          scm.url.set("https://github.com/waliasanchit007/keliver")
          scm.connection.set("scm:git:git://github.com/waliasanchit007/keliver.git")
          scm.developerConnection.set("scm:git:ssh://git@github.com/waliasanchit007/keliver.git")
        }
      }
    }

    if (!isBom) {
      project.plugins.apply("org.jetbrains.dokka")

      // DokkaTaskPartial configures subprojects for multimodule docs
      // All options: https://kotlinlang.org/docs/dokka-gradle.html#configuration-options
      project.tasks.withType(DokkaTaskPartial::class.java) { task ->
        task.dokkaSourceSets.configureEach {
          it.suppressGeneratedFiles.set(false) // document generated code
        }
      }

      // A tool (MS4-54) is reached only through javaexec: no explicit API, no API dump.
      if (tool) return

      // Published modules should be explicit about their API visibility.
      var explicit = false
      project.withKotlinPlugins {
        explicitApi()
        explicit = true
      }
      project.afterEvaluate {
        check(explicit) {
          """Project "${project.path}" has unknown Kotlin plugin which needs explicit API tracking"""
        }
      }

      // Published modules should track their public API.
      project.plugins.apply("org.jetbrains.kotlinx.binary-compatibility-validator")
      val apiValidation = project.extensions.getByName("apiValidation") as ApiValidationExtension

      @OptIn(ExperimentalBCVApi::class)
      apiValidation.apply {
        klib.enabled = true

        // CI runs API checks on Linux (ci.yml's linux-build), where Kotlin cross-compiles the Apple
        // klibs, so all possible Kotlin targets are available there too (its "Apple klibs were built
        // here" step checks it). Setting this to true will allow us to catch when targets are removed.
        klib.strictValidation = isCiEnvironment

        nonPublicMarkers += listOf(
          // Codegen-specific API only supports the exact same version as which did the generation.
          "dev.keliver.RedwoodCodegenApi",
          // The yoga module is an implementation detail of our layouts.
          "dev.keliver.yoga.RedwoodYogaApi",
          // MS4-07's generated error stubs: DeprecationLevel.ERROR, so nothing compiled can call them.
          "dev.keliver.compose.KeliverErrorStub",
          // NF5's cached-frame marker reader: its shape is expected to change.
          "dev.keliver.protocol.KeliverFrameMarksApi",
          // keliver-nav's harness hook (LocalKeliverNavEntryLoopContext): only two jvmTest rigs in
          // keliver-compose-core-composeui use it, and it must stay reachable across modules, so it is public but not frozen.
          "dev.keliver.nav.KeliverNavTestingApi",
          // MS4-30's editor hook (LocalWidgetDecorator): the editor is its only user and ships with the same version,
          // so its shape may change in any release.
          "dev.keliver.compose.core.composeui.KeliverWidgetDecoratorApi",
        )
      }
    }
  }

  override fun cliApplication(name: String, mainClass: String) {
    project.plugins.apply("application")

    val application = project.extensions.getByName("application") as JavaApplication
    application.applicationName = name
    application.mainClass.set(mainClass)

    // A zip and tar are configured by default. We don't care about tar.
    project.tasks.named("distTar").configure { task ->
      task.enabled = false
    }

    // Build an exploded application directory by default for local testing.
    project.tasks.named("assemble").configure { task ->
      task.dependsOn(project.tasks.named("installDist"))
    }

    // If this module is also being published, attach the bundled application zip so that we get
    // free versioned hosting from Maven Central.
    project.plugins.withId("maven-publish") {
      val publishing = project.extensions.getByName("publishing") as PublishingExtension
      publishing.publications.withType(MavenPublication::class.java).configureEach { publication ->
        publication.artifact(project.tasks.named("distZip")) {
          // We must specify a classifier or else the pom's packaging value will change to
          // no longer reflect the primary build artifact.
          it.classifier = "cli"
        }
      }
    }
  }

  override fun ziplineApplication(name: String) {
    var hasZipline = false
    project.afterEvaluate {
      check(hasZipline) {
        "Project ${project.path} must have Zipline plugin to create Zipline application"
      }
    }
    project.plugins.withId("app.cash.zipline") {
      hasZipline = true

      val prepareTask = project.tasks.register("prepareEmbeddedZiplineApp", ZiplineAppEmbedTask::class.java) {
        // Note: This makes assumptions about our setup having a JS target with the default name.
        it.files.from(project.tasks.named("compileProductionExecutableKotlinJsZipline"))
        it.appName.set(name)
        it.outputDirectory.set(project.layout.buildDirectory.dir("treehouse"))
      }

      // Only a single file can be used as an artifact so zip up the compiled contents.
      val zipTask = project.tasks.register("zipEmbeddedZiplineApp", Zip::class.java) {
        it.from(prepareTask)
        it.destinationDirectory.set(project.layout.buildDirectory.dir("libs"))
        it.archiveClassifier.set("zipline")
      }

      val ziplineConfiguration = project.configurations.register("zipline") {
        it.isVisible = false
        it.isCanBeResolved = false
        it.isCanBeConsumed = true
        it.attributes {
          it.attribute(ziplineAttribute, ZIPLINE_ATTRIBUTE_VALUE)
        }
      }
      project.artifacts.add(ziplineConfiguration.name, zipTask)
    }
  }

  override fun embedZiplineApplication(dependencyNotation: Any) {
    var hasApplication = false
    project.afterEvaluate {
      check(hasApplication) {
        "Project ${project.path} must have Android Application plugin to embed Zipline application"
      }
    }
    project.plugins.withId("com.android.application") {
      hasApplication = true

      // Note: This will crash if you call it twice. We don't need this today, so it's not supported.
      val ziplineConfiguration = project.configurations.register("zipline") {
        it.isVisible = false
        it.isCanBeResolved = true
        it.isCanBeConsumed = false
        it.attributes {
          it.attribute(ziplineAttribute, ZIPLINE_ATTRIBUTE_VALUE)
        }
      }
      project.dependencies.add(ziplineConfiguration.name, dependencyNotation)

      val extractTask = project.tasks.register("extractEmbeddedZiplineApplication", ZiplineAppExtractTask::class.java) {
        it.inputFiles.from(ziplineConfiguration)
      }

      val androidComponents = project.extensions.getByType(AndroidComponentsExtension::class.java)
      androidComponents.onVariants {
        val assets = checkNotNull(it.sources.assets) {
          "Project ${project.path} assets must be enabled to embed Zipline application"
        }
        assets.addGeneratedSourceDirectory(extractTask, ZiplineAppExtractTask::outputDirectory)
      }
    }
  }

  override fun TaskContainer.generateComposeHelpers(packageName: String): TaskProvider<CopyPastaTask> {
    return create("composeHelpers", packageName)
  }

  override fun TaskContainer.generateFlexboxHelpers(packageName: String): TaskProvider<CopyPastaTask> {
    return create("flexboxHelpers", packageName)
  }

  private fun TaskContainer.create(fileName: String, packageName: String): TaskProvider<CopyPastaTask> {
    return register(fileName, CopyPastaTask::class.java) {
      it.fileName.set(fileName)
      it.packageName.set(packageName)
    }
  }

  override fun sharedSnapshotTests() {
    project.plugins.apply("com.google.devtools.ksp")
    project.dependencies.add("kspJvm", project.project(":build-support-ksp-processor"))
  }
}

private val ziplineAttribute = Attribute.of("zipline", String::class.java)
private const val ZIPLINE_ATTRIBUTE_VALUE = "yep"

private fun Project.withKotlinPlugins(block: KotlinProjectExtension.() -> Unit) {
  val handler = Action<AppliedPlugin> {
    val kotlin = extensions.getByName("kotlin") as KotlinProjectExtension
    kotlin.block()
  }
  pluginManager.withPlugin("org.jetbrains.kotlin.android", handler)
  pluginManager.withPlugin("org.jetbrains.kotlin.jvm", handler)
  pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform", handler)
}

private fun Project.applyKotlinJvm(block: KotlinJvmProjectExtension.() -> Unit) {
  pluginManager.apply("org.jetbrains.kotlin.jvm")
  val kotlin = extensions.getByType(KotlinJvmProjectExtension::class.java)
  kotlin.block()
}

private fun Project.applyKotlinMultiplatform(block: KotlinMultiplatformExtension.() -> Unit) {
  pluginManager.apply("org.jetbrains.kotlin.multiplatform")
  val kotlin = extensions.getByType(KotlinMultiplatformExtension::class.java)
  kotlin.block()
  kotlin.applyDefaultHierarchyTemplate()
}

private fun KotlinMultiplatformExtension.iosTargets() {
  iosArm64()
  iosSimulatorArm64()
  // No iosX64 (Intel simulators): Compose Multiplatform 1.11 no longer publishes it.
}
