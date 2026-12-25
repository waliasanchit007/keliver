/*
 * Copyright (C) 2021 Square, Inc.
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

import app.cash.zipline.QuickJs
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.prop
import java.io.File
import java.util.zip.ZipFile
import org.gradle.testkit.runner.BuildTask
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome.FAILED
import org.gradle.testkit.runner.TaskOutcome.SUCCESS
import org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE
import org.junit.Test

/**
 * Each test starts a Gradle build of its own with an empty TestKit home. In CI those builds read the outer job's resolved dependencies
 * from `GRADLE_RO_DEP_CACHE` (scripts/keliver-seed-ro-dep-cache.sh), so they do not ask Maven Central for hundreds of files each time and
 * meet its 429; without the variable they download as before.
 */
class FixtureTest {
  @Test fun schemaProjectAccessor() {
    val fixtureDir = File("src/test/fixture/schema-project-accessor")
    fixtureGradleRunner(fixtureDir, "clean", "assemble").build()
    assertThat(fixtureDir.resolve("widget/build/generated/redwood").walk().toList()).isNotEmpty()
  }

  @Test fun schemaProjectReference() {
    val fixtureDir = File("src/test/fixture/schema-project-reference")
    fixtureGradleRunner(fixtureDir, "clean", "assemble").build()
    assertThat(fixtureDir.resolve("widget/build/generated/redwood").walk().toList()).isNotEmpty()
  }

  @Test fun schemaApiClean() {
    val fixtureDir = File("src/test/fixture/schema-api-clean")
    fixtureGradleRunner(fixtureDir, "clean", "check").build().let { result ->
      val redwoodApiCheck = result.task(":redwoodApiCheck")!!
      assertThat(redwoodApiCheck).prop(BuildTask::getOutcome).isEqualTo(SUCCESS)
    }
    // Ensure the task is properly incremental.
    fixtureGradleRunner(fixtureDir, "redwoodApiCheck").build().let { result ->
      val redwoodApiCheck = result.task(":redwoodApiCheck")!!
      assertThat(redwoodApiCheck).prop(BuildTask::getOutcome).isEqualTo(UP_TO_DATE)
    }
  }

  @Test fun schemaApiDirty() {
    val fixtureDir = File("src/test/fixture/schema-api-dirty")

    // Ensure we have the original dirty file as the test will overwrite it.
    fixtureDir.resolve("keliver-api.xml.original")
      .copyTo(fixtureDir.resolve("keliver-api.xml"), overwrite = true)

    fixtureGradleRunner(fixtureDir, "clean", "check").buildAndFail().let { result ->
      val redwoodApiCheck = result.task(":redwoodApiCheck")!!
      assertThat(redwoodApiCheck).prop(BuildTask::getOutcome).isEqualTo(FAILED)
      assertThat(result.output).contains(
        """
        |API file does not match!
        |
        |Differences:
        | - Widget(tag=2) is missing property(tag=2) which is part of the Kotlin schema (fixable)
        | - Widget(tag=3) is missing property(tag=2) which is part of the Kotlin schema (fixable)
        |
        |Run 'redwoodApiGenerate' to automatically update the file.
        |
        """.trimMargin(),
      )
    }
    fixtureGradleRunner(fixtureDir, "redwoodApiGenerate").build()
    fixtureGradleRunner(fixtureDir, "redwoodApiCheck").build()
  }

  @Test fun schemaApiMissing() {
    val fixtureDir = File("src/test/fixture/schema-api-missing")

    // Ensure we do not have this file. It may be left over from a previous run/failure.
    fixtureDir.resolve("keliver-api.xml").delete()

    fixtureGradleRunner(fixtureDir, "clean", "check").buildAndFail().let { result ->
      val redwoodApiCheck = result.task(":redwoodApiCheck")!!
      assertThat(redwoodApiCheck).prop(BuildTask::getOutcome).isEqualTo(FAILED)
      assertThat(result.output).contains(
        """
        |API file keliver-api.xml missing!
        |
        |Run 'redwoodApiGenerate' to generate this file.
        |
        """.trimMargin(),
      )
    }
    fixtureGradleRunner(fixtureDir, "redwoodApiGenerate").build()
    fixtureGradleRunner(fixtureDir, "redwoodApiCheck").build()
  }

  @Test fun lintNoKotlinFails() {
    val fixtureDir = File("src/test/fixture/lint-no-kotlin")
    val result = fixtureGradleRunner(fixtureDir).buildAndFail()
    assertThat(result.output).contains(
      "'dev.keliver.lint' requires a compatible Kotlin plugin to be applied (root project)",
    )
  }

  @Test fun lintAndroidNoKotlinFails() {
    val fixtureDir = File("src/test/fixture/lint-android-no-kotlin")
    val result = fixtureGradleRunner(fixtureDir).buildAndFail()
    assertThat(result.output).contains(
      "'dev.keliver.lint' requires a compatible Kotlin plugin to be applied (root project)",
    )
  }

  @Test fun lintAndroid() {
    val fixtureDir = File("src/test/fixture/lint-android")
    val result = fixtureGradleRunner(fixtureDir).build()
    val lintTasks = result.tasks.map { it.path }.filter { it.startsWith(":redwoodLint") }
    assertThat(lintTasks).containsExactly(
      ":redwoodLintDebug",
      ":redwoodLintRelease",
      ":redwoodLint",
    )
  }

  @Test fun lintJvm() {
    val fixtureDir = File("src/test/fixture/lint-jvm")
    val result = fixtureGradleRunner(fixtureDir).build()
    val lintTasks = result.tasks.map { it.path }.filter { it.startsWith(":redwoodLint") }
    assertThat(lintTasks).containsExactly(
      ":redwoodLint",
    )
  }

  @Test fun lintMppAndroid() {
    val fixtureDir = File("src/test/fixture/lint-mpp-android")
    val result = fixtureGradleRunner(fixtureDir).build()
    val lintTasks = result.tasks.map { it.path }.filter { it.startsWith(":redwoodLint") }
    assertThat(lintTasks).containsExactly(
      ":redwoodLintAndroidDebug",
      ":redwoodLintAndroidRelease",
      ":redwoodLintJvm",
      ":redwoodLint",
    )
  }

  @Test fun lintMppNoAndroid() {
    val fixtureDir = File("src/test/fixture/lint-mpp-no-android")
    val result = fixtureGradleRunner(fixtureDir).build()
    val lintTasks = result.tasks.map { it.path }.filter { it.startsWith(":redwoodLint") }
    assertThat(lintTasks).containsExactly(
      ":redwoodLintJs",
      ":redwoodLintJvm",
      ":redwoodLint",
    )
  }

  @Test fun protocolWithoutModifiers() {
    // When no layout modifier are present, the serialization codegen contains unused things.
    // Ensure that it does not produce warnings (which are set to error in this build).
    val fixtureDir = File("src/test/fixture/protocol-no-modifiers")
    fixtureGradleRunner(fixtureDir).build()
  }

  @Test fun frameRulesStrict() {
    // NF5 A1 (docs/SHOW_BEFORE_COMPUTE.md 2.4): with `frameRules { strict = true }`, the check fails
    // until the review list (the values a Shell frame keeps) is checked in, then passes in `build`.
    val fixtureDir = File("src/test/fixture/frame-rules-strict")
    val review = File(fixtureDir, "widget-protocol/FramesFrameRules.review.txt")
    review.delete()
    try {
      val failed = fixtureGradleRunner(fixtureDir, ":widget-protocol:redwoodFrameRulesCheck").buildAndFail()
      assertThat(failed.output).contains("e: FramesFrameRules (strict): the review list")
      assertThat(failed.output).contains("    Frames: widget Label.enabled: kotlin.Boolean")
      // The failure names the project's own generate task, not the bare name.
      assertThat(failed.output).contains(":widget-protocol:redwoodFrameRulesGenerate")

      fixtureGradleRunner(fixtureDir, ":widget-protocol:redwoodFrameRulesGenerate").build()
      assertThat(review.readLines()).containsAtLeast("Frames: widget Label", "Frames: widget Label.enabled: kotlin.Boolean")
      assertThat(review.readText()).doesNotContain("size")

      // `build` runs the check, now passing, and compiles the generated FrameRules without warnings.
      val built = fixtureGradleRunner(fixtureDir).build()
      assertThat(built.task(":widget-protocol:redwoodFrameRulesCheck")?.outcome).isEqualTo(SUCCESS)
    } finally {
      review.delete()
    }
  }

  @Test fun hostBaselineProfile() {
    // dev.keliver.generator.host-baseline-profile, from the published plugin and codegen, on an
    // Android app and an Android library (docs/DEVICE_HOST.md, "Baseline profiles").
    val fixtureDir = File("src/test/fixture/host-baseline-profile")
    fixtureGradleRunner(fixtureDir, "clean", ":app:mergeReleaseArtProfile", ":lib:bundleReleaseAar").build()
    val rules = listOf(
      "HSPLexample/counter/protocol/host/**;->**(**)**",
      "HSPLexample/counter/widget/*;->**(**)**",
      "HSPLexample/counter/modifier/*;->**(**)**",
      "Lexample/counter/protocol/host/**;",
      "Lexample/counter/widget/*;",
      "Lexample/counter/modifier/*;",
      // MS4-14: a generated group's host renderers and the value codecs.
      "HSPLexample/counter/composeui/*;->**(**)**",
      "HSPLdev/keliver/compose/ui/**;->**(**)**",
      "HSPLdev/keliver/compose/wire/*;->**(**)**",
      "HSPLdev/keliver/compose/foundation/**;->**(**)**",
      "Lexample/counter/composeui/*;",
      "Ldev/keliver/compose/ui/**;",
      "Ldev/keliver/compose/wire/*;",
      "Ldev/keliver/compose/foundation/**;",
    )

    // The app: the rules reach the merged profile AGP compiles into the APK.
    val merged = fixtureDir.resolve("app/build/intermediates/merged_art_profile/release").walk()
      .single { it.name == "baseline-prof.txt" }
    assertThat(merged.readLines()).containsAtLeast(*rules.toTypedArray())

    // The library: the rules ship in its AAR, from which an app's build merges them.
    val aar = fixtureDir.resolve("lib/build/outputs/aar").walk().single { it.name.endsWith("release.aar") }
    val aarProfile = ZipFile(aar).use { zip ->
      zip.getEntry("baseline-prof.txt")?.let { entry -> zip.getInputStream(entry).reader().readLines() }
    }
    assertThat(aarProfile).isNotNull().containsAtLeast(*rules.toTypedArray())
  }

  /**
   * MS4-23 (design §33): the guest's signed-manifest metadata carries `keliver.compose`, derived from the generated
   * constants of a project dependency (a klib on the JS classpath) and of the guest's own compilation (an app's
   * components group), with nothing written by hand; a hand-written different value fails the compile.
   */
  @Test fun composeManifestIsDerivedFromTheGeneratedConstants() {
    val fixtureDir = File("src/test/fixture/compose-manifest")
    val compile = ":compileDevelopmentExecutableKotlinJsZipline"
    fixtureGradleRunner(fixtureDir, "clean", compile).build().let { result ->
      assertThat(result.task(":keliverComposeManifest")!!).prop(BuildTask::getOutcome).isEqualTo(SUCCESS)
    }
    val manifest = fixtureDir.walk().single { it.name == "manifest.zipline.json" && "build" in it.path }
    assertThat(ComposeManifest.manifestValue(manifest.readText())).isEqualTo("10@19,100@2,extras@1,values@1")

    fixtureGradleRunner(fixtureDir, compile, "-PhandWritten=1").buildAndFail().let { result ->
      assertThat(result.output).contains("says keliver.compose = '10@1', but the generated ComposeApi constants")
    }
  }

  private val composeFixture = File("src/test/fixture/compose-manifest")
  private val composeCompile = ":compileDevelopmentExecutableKotlinJsZipline"

  /** The `keliver.compose` the fixture's manifest carries after a compile with [args] (null: the key is absent). */
  private fun composeValueAfter(vararg args: String): String? {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, *args).build()
    val manifest = composeFixture.walk().single { it.name == "manifest.zipline.json" && "build" in it.path }
    return ComposeManifest.manifestValue(manifest.readText())
  }

  private val knownGroup = "-PgroupProject=keliver-compose-core-compose"

  /** Cross-check (R3): a known group klib on the classpath, its item found: the build passes and carries the key. */
  @Test fun aKnownGroupWithItsItemPasses() {
    assertThat(composeValueAfter(knownGroup)).isEqualTo("10@19,100@2,extras@1,values@1")
  }

  /** Cross-check (R3): a known group klib on the classpath whose item is not found fails the build. */
  @Test fun aKnownGroupWithoutItsItemFailsTheBuild() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, knownGroup, "-PnoGroupMarker=1").buildAndFail().let { result ->
      assertThat(result.task(":keliverComposeManifest")!!).prop(BuildTask::getOutcome).isEqualTo(FAILED)
      assertThat(result.output).contains("Keliver's core group, but no keliver.compose[10@<level>] item was found")
      assertThat(result.output).contains("keliver-compose-core-compose")
    }
  }

  /**
   * Cross-check (R3), the documented layout: a sibling module applies `dev.keliver.app-components` and holds the
   * generated key-100 group; the bundle module (the root) depends on it, never applies the plugin, and sets
   * `keliverComposeManifest { requiredKeys.add("100") }`. The key is found: passes, and the manifest carries it.
   */
  @Test fun aRequiredKeyFromASiblingModulePasses() {
    assertThat(composeValueAfter()).isEqualTo("10@19,100@2,extras@1,values@1")
  }

  /** The same layout with the sibling's klib lacking its item: the build fails, naming key 100 and where it comes from. */
  @Test fun aRequiredKeyMissingFromTheSiblingFailsTheBuild() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, "-PnoAppMarker=1").buildAndFail().let { result ->
      assertThat(result.task(":keliverComposeManifest")!!).prop(BuildTask::getOutcome).isEqualTo(FAILED)
      assertThat(result.output).contains("keliverComposeManifest { requiredKeys } names 100, but no keliver.compose[100@<level>] item was found")
      assertThat(result.output).contains("generateKeliverAppComponents")
    }
  }

  /** The second source of the requirement: the bundle module itself applies the app components plugin. */
  @Test fun applyingTheAppComponentsPluginToTheBundleModuleRequiresKey100Too() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, "-PappComponentsHere=1", "-PnoRequiredKeys=1", "-PnoAppMarker=1")
      .buildAndFail().let { result ->
        assertThat(result.output).contains("names 100, but no keliver.compose[100@<level>] item was found")
      }
  }

  /** A malformed required key fails the build with the rule. */
  @Test fun aMalformedRequiredKeyFailsTheBuild() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, "-PbadRequiredKey=1").buildAndFail().let { result ->
      assertThat(result.output).contains("a key is a dependency tag (1 to 2000), 'extras' or 'values'")
    }
  }

  /**
   * MS4-23 (design §33.2): core's klib must carry the extras item beside its own. A core from before the extras key
   * (ComposeApi only) fails the build, naming the extras item; with both, the manifest carries `extras@<level>`.
   */
  @Test fun aCoreKlibWithoutTheExtrasItemFailsTheBuild() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, knownGroup, "-PnoExtrasMarker=1").buildAndFail().let { result ->
      assertThat(result.task(":keliverComposeManifest")!!).prop(BuildTask::getOutcome).isEqualTo(FAILED)
      assertThat(result.output).contains("Keliver's core-extras (core's hand-written extras, ExtrasApi) group, but no keliver.compose[extras@<level>] item was found")
    }
  }

  /** Cross-check (R3): a guest that uses no generated group and requires no key is unaffected. */
  @Test fun aGuestWithNeitherIsUnaffected() {
    // The stand-in group is not a known group here (its name is not Keliver's) and carries no item, the sibling's
    // item is left out too, and the bundle module requires nothing.
    assertThat(composeValueAfter("-PnoGroupMarker=1", "-PnoAppMarker=1", "-PnoRequiredKeys=1")).isNull()
  }

  /**
   * R3 step 1, the fact the design rests on: a PRODUCTION JS compile leaves no `keliver.compose[` marker in its
   * output (nothing references `ComposeApi`, so dead-code elimination removes it), yet the manifest still carries
   * the value, because the plugin reads the klibs and not the compiled JS. A check on the output would find nothing.
   */
  @Test fun theMarkerDoesNotSurviveAProductionCompileButTheManifestStillCarriesIt() {
    fixtureGradleRunner(composeFixture, "clean", ":compileProductionExecutableKotlinJsZipline", knownGroup).build()
    val markers = composeFixture.resolve("build").walkTopDown()
      .filter { it.isFile && (it.extension == "js" || it.extension == "zipline") }
      .sumOf { String(it.readBytes(), Charsets.ISO_8859_1).windowed("keliver.compose[".length).count { w -> w == "keliver.compose[" } }
    assertThat(markers).isEqualTo(0)
    val manifest = composeFixture.walk().single { it.name == "manifest.zipline.json" && "Production" in it.path }
    assertThat(ComposeManifest.manifestValue(manifest.readText())).isEqualTo("10@19,100@2,extras@1,values@1")
  }

  /**
   * The compiled PRODUCTION guest itself, after dead-code elimination and the minifying of its names, on the engine that runs it: its
   * enums, private ones too, come back with no `Saver`, and no enum that it does not use is made. With `keliver.savedEnums=false` the
   * same guest builds, and each enum asks for a `Saver`. The switch is read through the configuration cache.
   */
  @Test fun aProductionGuestKeepsItsEnumsUnlessTheSwitchIsOff() {
    fun savedEnums(vararg args: String): List<String> {
      fixtureGradleRunner(
        composeFixture,
        "clean",
        ":compileProductionExecutableKotlinJsZipline",
        "-PwithSavedEnums=1",
        "--configuration-cache",
        *args,
      ).build()
      val modules = composeFixture.resolve("build/compileSync/js/main/productionExecutable/kotlin")
      return inQuickJs(modules, "require('./compose-manifest.js').example.guest.savedEnums()").lines()
    }

    fun needsASaver(type: String) =
      "a rememberSaveable holds $type, which cannot be saved: a rotation or a process death loses it. To keep it, pass a Saver: " +
        "rememberSaveable(saver = Saver({ it.name }, { $type.valueOf(it) })) { … }"
    assertThat(savedEnums()).containsExactly("kept", "kept", needsASaver("CharCategory"), "0 made")
    assertThat(savedEnums("-Pkeliver.savedEnums=false"))
      .containsExactly(needsASaver("Sort"), needsASaver("Newest"), needsASaver("CharCategory"), "0 made")
  }

  /** What [expression] is, with `require` for the UMD modules in [modules]. */
  private fun inQuickJs(modules: File, expression: String): String = QuickJs.create().use { engine ->
    engine.evaluate(
      """
      globalThis.console = { log: function () {} };
      globalThis.sources = {};
      globalThis.loaded = {};
      globalThis.require = function (name) {
        if (!(name in loaded)) {
          var module = loaded[name] = { exports: {} };
          sources[name](module, module.exports);
        }
        return loaded[name].exports;
      };
      """,
    )
    for (file in modules.listFiles { file -> file.extension == "js" }!!) {
      engine.evaluate("sources['./${file.name}'] = function (module, exports) {\n${file.readText()}\n};", file.name)
    }
    engine.evaluate(expression) as String
  }

  /** Review low 1: the fork's plugin ID (`dev.keliver.zipline`, what adopters apply) wires the metadata too. */
  @Test fun theForksPluginIdWiresTheManifestToo() {
    assertThat(composeValueAfter("-PziplineId=dev.keliver.zipline")).isEqualTo("10@19,100@2,extras@1,values@1")
  }

  /** The `keliver.bridges` the fixture's manifest carries after a compile with [args] (null: the key is absent). */
  private fun bridgesValueAfter(vararg args: String): String? {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, *args).build()
    val manifest = composeFixture.walk().single { it.name == "manifest.zipline.json" && "build" in it.path }
    return ComposeManifest.manifestBridges(manifest.readText())
  }

  private val bridgesValue = "Ping@1#57e682e4174104ca,ShopActions@2#41f790d0806bed0b"

  /** MS4-26: the manifest carries `keliver.bridges` from the contracts' MANIFEST_ITEMs, sorted by name, nothing written by hand. */
  @Test fun bridgesAreDerivedFromTheGeneratedContracts() {
    assertThat(bridgesValueAfter("-PwithBridges=1")).isEqualTo(bridgesValue)
    // keliver.compose is as before.
    assertThat(composeValueAfter("-PwithBridges=1")).isEqualTo("10@19,100@2,extras@1,values@1")
  }

  /** MS4-26: a guest that depends on no bridge contract carries no `keliver.bridges`. */
  @Test fun aGuestWithoutBridgesCarriesNone() {
    assertThat(bridgesValueAfter()).isNull()
  }

  /** MS4-26: a hand-written `keliver.bridges` fails the compile, whether the guest has bridges or not. */
  @Test fun aHandWrittenBridgesValueFailsTheCompile() {
    fixtureGradleRunner(composeFixture, "clean", composeCompile, "-PwithBridges=1", "-PhandWrittenBridges=Ping@1").buildAndFail().let { result ->
      assertThat(result.output).contains("says keliver.bridges = 'Ping@1', but the generated bridge contracts")
      assertThat(result.output).contains("'$bridgesValue'")
    }
    fixtureGradleRunner(composeFixture, "clean", composeCompile, "-PhandWrittenBridges=Ping@1").buildAndFail().let { result ->
      assertThat(result.output).contains("says keliver.bridges = 'Ping@1', but the generated bridge contracts")
    }
  }

  /** MS4-26: a production compile (dead-code elimination drops the constants) still carries the value. */
  @Test fun bridgesSurviveAProductionCompile() {
    fixtureGradleRunner(composeFixture, "clean", ":compileProductionExecutableKotlinJsZipline", "-PwithBridges=1").build()
    val manifest = composeFixture.walk().single { it.name == "manifest.zipline.json" && "Production" in it.path }
    assertThat(ComposeManifest.manifestBridges(manifest.readText())).isEqualTo(bridgesValue)
  }

  /** MS4-26 (review low 4): the fork's plugin id (`dev.keliver.zipline`) wires `keliver.bridges` too. */
  @Test fun theForksPluginIdWiresTheBridgesToo() {
    assertThat(bridgesValueAfter("-PwithBridges=1", "-PziplineId=dev.keliver.zipline")).isEqualTo(bridgesValue)
  }

  /** MS4-26 (review low 4): the bridge contract as a PACKED klib resolved from a (local file) Maven repository. */
  @Test fun aPackedBridgeKlibFromMavenIsRead() {
    val repo = File("build/fixture-packed-bridge-m2").absolutePath
    File(repo).deleteRecursively()
    // Both the stand-in group (the guest's other dependency) and the contract are published as packed klibs.
    fixtureGradleRunner(
      composeFixture,
      "clean",
      ":group:publishAllPublicationsToTestRepository",
      ":bridge:publishAllPublicationsToTestRepository",
      "-PpublishTo=$repo",
    ).build()
    assertThat(File(repo).walk().count { it.name.endsWith(".klib") && it.isFile }).isEqualTo(2)
    assertThat(bridgesValueAfter("-PwithBridges=1", "-PfromMaven=$repo")).isEqualTo(bridgesValue)
  }

  /** Review low 5: the group as a PACKED klib resolved from a (local file) Maven repository. */
  @Test fun aPackedKlibFromMavenIsReadAndCrossChecked() {
    // Under the module's build/, outside the fixture: the fixture's `clean` must not delete it between runs.
    val repo = File("build/fixture-packed-m2").absolutePath
    val name = "keliver-compose-core-compose"
    File(repo).deleteRecursively()
    fixtureGradleRunner(composeFixture, "clean", ":$name:publishAllPublicationsToTestRepository", knownGroup, "-PpublishTo=$repo").build()
    val klib = File(repo).walk().single { it.name.endsWith(".klib") }
    assertThat(klib.isFile).isEqualTo(true) // packed: a file, not a directory

    assertThat(composeValueAfter(knownGroup, "-PfromMaven=$repo")).isEqualTo("10@19,100@2,extras@1,values@1")

    // The same klib published WITHOUT its item: the cross-check names it and fails.
    File(repo).deleteRecursively()
    fixtureGradleRunner(composeFixture, "clean", ":$name:publishAllPublicationsToTestRepository", knownGroup, "-PnoGroupMarker=1", "-PpublishTo=$repo").build()
    fixtureGradleRunner(composeFixture, "clean", composeCompile, knownGroup, "-PfromMaven=$repo").buildAndFail().let { result ->
      assertThat(result.output).contains("Keliver's core group, but no keliver.compose[10@<level>] item was found")
    }
  }

  private fun fixtureGradleRunner(
    fixtureDir: File,
    vararg tasks: String = arrayOf("clean", "build"),
  ): GradleRunner {
    val gradleRoot = File(fixtureDir, "gradle").also { it.mkdir() }
    File("../gradle/wrapper").copyRecursively(File(gradleRoot, "wrapper"), true)

    return GradleRunner.create()
      .withProjectDir(fixtureDir)
      .withArguments(*tasks, "--no-build-cache", "--stacktrace", "-PredwoodVersion=$redwoodVersion")
      .withDebug(true) // Do not use a daemon.
  }
}
