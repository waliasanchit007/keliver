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
package dev.keliver.compose.generator

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-11 (design §27): an app's own components, generated as the `dev.keliver.app-components` plugin's
 * task runs the generator. Each test builds a small app (sources compiled here against the same Compose
 * desktop jars the generator reads, then jarred as `jvmJar` would) in a temporary directory.
 */
class AppComponentsTest {
  private val composeApi = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi"))
    .split(File.pathSeparator).map(::File)

  private val dirs = mutableListOf<File>()

  @AfterTest fun deleteDirs() {
    dirs.forEach { it.deleteRecursively() }
    dirs.clear()
  }

  private val annotation = """
    package dev.keliver.compose.annotations
    annotation class ExperimentalKeliverAppComponentsApi
    @Retention(AnnotationRetention.SOURCE)
    annotation class KeliverAppComponent(val drawingLayers: Int = 2)
  """.trimIndent()

  private val header = """
    @file:OptIn(ExperimentalKeliverAppComponentsApi::class)
    package example.app

    import androidx.compose.material3.Text
    import androidx.compose.runtime.Composable
    import androidx.compose.ui.Modifier
    import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
    import dev.keliver.compose.annotations.KeliverAppComponent
  """.trimIndent()

  private val priceTag = """
    /** A price, highlighted or not. */
    @KeliverAppComponent
    @Composable
    fun PriceTag(amount: String, modifier: Modifier = Modifier, highlighted: Boolean = false) {
      Text(if (highlighted) "* ${'$'}amount" else amount, modifier)
    }
  """.trimIndent()

  private val sectionCard = """
    /** A titled section, with its content below the title. */
    @KeliverAppComponent
    @Composable
    fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
      // No inline composable (Column) here: this test compiles without the Compose compiler plugin.
      Text(title, modifier)
      content()
    }
  """.trimIndent()

  /** An app module: [sets] (source set → file name → text) compiled together into a jar, and the run's arguments. */
  private inner class App(val sets: Map<String, Map<String, String>>, val external: Map<String, String> = emptyMap()) {
    val dir: File = Files.createTempDirectory("keliver-app").toFile().also { dirs += it }
    val lock = File(dir, "keliver-app.lock.json")
    val rootLock = File(dir, "keliver-app-root.lock.json")
    val schema = File(dir, "schema/src/main/kotlin")
    val guest = File(dir, "compose/src/commonMain/kotlin")
    val host = File(dir, "composeui/src/commonMain/kotlin")
    val rootSchema = File(dir, "root-schema/src/main/kotlin")
    val editor = File(dir, "schema/fixture.editor.json")
    var jar: File = compile()

    fun write(sets: Map<String, Map<String, String>>) {
      File(dir, "src").deleteRecursively()
      for ((set, files) in sets) for ((name, text) in files) File(dir, "src/$set/kotlin/example/app/$name").also { it.parentFile.mkdirs() }.writeText(text)
    }

    fun compile(): File {
      write(sets)
      val annotationFile = File(dir, "annotation/Annotation.kt").also { it.parentFile.mkdirs() }.apply { writeText(annotation) }
      val out = File(dir, "classes").also { it.deleteRecursively() }
      val err = ByteArrayOutputStream()
      val stdlib = kotlin.Unit::class.java.protectionDomain.codeSource.location.path
      // Another module of the app: compiled into the jar, but not a scanned source set.
      for ((name, text) in external) File(dir, "external/$name").also { it.parentFile.mkdirs() }.writeText(text)
      val files = (File(dir, "src").walkTopDown() + File(dir, "external").walkTopDown()).filter { it.isFile }.map { it.path }.toList() + annotationFile.path
      val code = K2JVMCompiler().exec(
        PrintStream(err), "-no-stdlib", "-no-reflect", "-nowarn", "-jvm-target", "17",
        "-classpath", (listOf(stdlib) + composeApi.map { it.path }).joinToString(File.pathSeparator),
        "-d", out.path, *files.toTypedArray(),
      )
      check(code.code == 0) { "the fixture app does not compile:\n$err" }
      val jar = File(dir, "app-jvm.jar")
      ZipOutputStream(jar.outputStream()).use { zip ->
        for (f in out.walkTopDown().filter { it.isFile }) {
          zip.putNextEntry(ZipEntry(f.relativeTo(out).path))
          zip.write(f.readBytes())
          zip.closeEntry()
        }
      }
      return jar
    }

    fun args(check: Boolean = false) = AppArgs(
      group = "fixture",
      schemaPackage = "example.app.schema",
      schemaName = "FixtureComponents",
      lock = lock,
      sourceSets = sets.keys.associateWith { listOf(File(dir, "src/$it/kotlin")) },
      classpath = listOf(jar) + composeApi,
      outSchema = schema,
      outGuest = guest,
      outHost = host,
      outEditor = editor,
      rootPackage = "example.app.root",
      rootName = "FixtureRoot",
      rootLock = rootLock,
      outRootSchema = rootSchema,
      check = check,
    )

    fun run(check: Boolean = false): AppRun = runAppComponents(args(check))

    fun generated(root: File, pkg: String) = File(root, "${pkg.replace('.', '/')}/Generated.kt").readText()
  }

  private fun twoComponents() = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$priceTag\n\n$sectionCard\n")))

  @Test fun anAppExportsTwoComponentsOneWithASlotIntoItsOwnGroupAndRoot() {
    val app = twoComponents()
    val run = app.run()
    assertEquals(emptyList(), run.problems)
    assertTrue("level 1, 2 components" in run.summary, run.summary)

    val lock = lockJson.decodeFromString(Lock.serializer(), app.lock.readText())
    assertEquals("fixture", lock.group)
    assertEquals(1, lock.level)
    assertEquals(
      mapOf(
        "example.app/PriceTag(amount:kotlin.String,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean)" to 1,
        "example.app/SectionCard(title:kotlin.String,modifier:androidx.compose.ui.Modifier,content:@Composable ()->kotlin.Unit)" to 2,
      ),
      lock.widgets.mapValues { it.value.tag },
    )

    // The schema is a based group's (widgets only), and the slot is a children tag.
    val schema = app.generated(app.schema, "example.app.schema")
    assertTrue("public interface FixtureComponents" in schema, schema)
    assertTrue("@Children(3) val content" in schema, schema)
    assertTrue("plugin dev.keliver.app-components" in schema, "the header names the app's task: " + schema.take(300))
    assertTrue("keliver-compose-generator/fixture.json" !in schema)
    // MS4-14c: an app's group is not a generated Compose group, so its schema carries no @ComposeGroup marker (the baseline-profile
    // rule would otherwise count its composeui package as generated).
    assertTrue("ComposeGroup" !in schema, schema)

    // The guest stub has the function's signature in dev.keliver.<package>; the renderer calls the app's function.
    val stub = app.generated(app.guest, "dev.keliver.example.app")
    assertTrue("fun SectionCard(" in stub && "fun PriceTag(" in stub, stub)
    val renderer = app.generated(app.host, "example.app.schema.composeui")
    assertTrue("example.app.SectionCard(" in renderer || "SectionCard(" in renderer, renderer)

    // The root: Keliver's core at Keliver's tag, the app's group at 100, append-only.
    val root = app.generated(app.rootSchema, "example.app.root")
    assertTrue("Dependency(10, dev.keliver.compose.core.KeliverComposeCore::class)" in root, root)
    assertTrue("Dependency(100, example.app.schema.FixtureComponents::class)" in root, root)
    val rootLock = lockJson.decodeFromString(RootLock.serializer(), app.rootLock.readText())
    assertEquals(mapOf("dev.keliver.compose.core.KeliverComposeCore" to 10, "example.app.schema.FixtureComponents" to 100), rootLock.dependencies.mapValues { it.value.tag })

    // The editor metadata (MS4-10) lists both, with the slot.
    val editor = app.editor.readText()
    assertTrue("SectionCard" in editor && "PriceTag" in editor, editor.take(400))

    // A fresh check is up to date, and a second generation changes nothing.
    assertEquals(emptyList(), app.run(check = true).problems)
    val before = app.dir.walkTopDown().filter { it.isFile && "/src/" !in it.path && "classes" !in it.path }.associate { it.path to it.readText() }
    assertEquals(emptyList(), app.run().problems)
    assertEquals(before, app.dir.walkTopDown().filter { it.isFile && "/src/" !in it.path && "classes" !in it.path }.associate { it.path to it.readText() })
  }

  @Test fun anEventsSignatureIsRecordedWithComposesArgumentNames() {
    // MS4-34 slice 2b: each event's arguments in the editor metadata, in order, with the name where the declaration names it.
    val events = """
      @KeliverAppComponent
      @Composable
      fun Stepper(
        label: String,
        onQuantity: (quantity: Int) -> Unit,
        onPick: (String) -> Unit,
        onTap: () -> Unit,
        modifier: Modifier = Modifier,
        onMaybe: ((flag: Boolean) -> Unit)? = null,
      ) {
        Text(label, modifier)
      }
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Events.kt" to "$header\n\n$events\n")))
    assertEquals(emptyList(), app.run().problems)
    val widget = Json.parseToJsonElement(app.editor.readText()).jsonObject["widgets"]!!.jsonArray.single().jsonObject
    fun param(name: String) = widget["params"]!!.jsonArray.map { it.jsonObject }.single { it["name"]!!.jsonPrimitive.content == name }
    fun args(name: String) = param(name)["eventArgs"].toString().replace(" ", "")
    assertEquals("""[{"name":"quantity","type":"kotlin.Int"}]""", args("onQuantity"))
    assertEquals("""[{"type":"kotlin.String"}]""", args("onPick"))
    assertEquals("[]", args("onTap"))
    assertEquals("""[{"name":"flag","type":"kotlin.Boolean"}]""", args("onMaybe"))
    assertEquals("true", param("onMaybe")["nullable"].toString())
  }

  /**
   * The clamps of Compose's own counts (`maxLines`, `minLines`, `steps`, `lineHeight`) are not an app's: `maxLines = 0` is what an
   * app may mean by "unlimited", and an `Int?` has no `coerceAtLeast`, so the host would not compile.
   */
  @Test fun anAppsOwnParametersNamedLikeComposesCountsAreNotClamped() {
    val styled = """
      @KeliverAppComponent
      @Composable
      fun Styled(
        text: String,
        modifier: Modifier = Modifier,
        maxLines: Int = 0,
        minLines: Int? = null,
        steps: Int = -1,
        lineHeight: TextUnit = TextUnit.Unspecified,
      ) {
        Text(text, modifier)
      }
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Styled.kt" to "$header\nimport androidx.compose.ui.unit.TextUnit\n\n$styled\n")))
    assertEquals(emptyList(), app.run().problems)
    val renderer = app.generated(app.host, "example.app.schema.composeui")
    assertTrue("coerceAtLeast" !in renderer && "coerceIn" !in renderer && "asLineHeight" !in renderer, renderer)
  }

  @Test fun aNewComponentIsAnAppendAtTheNextTagAndLevel() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val more = """
      @KeliverAppComponent
      @Composable
      fun Note(text: String, modifier: Modifier = Modifier) {
        Text(text, modifier)
      }
    """.trimIndent()
    val grown = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$priceTag\n\n$sectionCard\n\n$more\n")))
    app.lock.copyTo(grown.lock)
    app.rootLock.copyTo(grown.rootLock)
    app.schema.copyRecursively(grown.schema)
    assertEquals(emptyList(), grown.run().problems)
    val lock = lockJson.decodeFromString(Lock.serializer(), grown.lock.readText())
    assertEquals(2, lock.level)
    assertEquals(3, lock.widgets.getValue("example.app/Note(text:kotlin.String,modifier:androidx.compose.ui.Modifier)").tag)
    assertEquals(2, lock.widgets.getValue("example.app/Note(text:kotlin.String,modifier:androidx.compose.ui.Modifier)").since)
  }

  @Test fun aRemovedComponentFailsTheAppendOnlyCheck() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    // The same app without PriceTag, keeping its lock and checked-in schema.
    val smaller = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$sectionCard\n")))
    app.lock.copyTo(smaller.lock)
    app.rootLock.copyTo(smaller.rootLock)
    app.schema.copyRecursively(smaller.schema)
    val lockBefore = smaller.lock.readText()
    for (check in listOf(true, false)) {
      val problems = smaller.run(check).problems
      assertTrue(problems.any { "example.app/PriceTag(" in it && "was removed" in it && "widget tag 1" in it }, problems.joinToString("\n"))
    }
    assertEquals(lockBefore, smaller.lock.readText(), "a refused generation writes nothing")

    // A changed signature is a new key, so the old one is removed too.
    val changed = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n${priceTag.replace("highlighted: Boolean = false", "highlighted: Boolean = false, compact: Boolean = false")}\n\n$sectionCard\n")))
    app.lock.copyTo(changed.lock)
    app.rootLock.copyTo(changed.rootLock)
    app.schema.copyRecursively(changed.schema)
    assertTrue(changed.run().problems.any { "PriceTag(" in it && "was removed" in it && "HIDDEN" in it })
  }

  /** The route the "removed" message names: the old signature stays, hidden and annotated, beside the new one (Compose's pattern, §3). */
  @Test fun aChangedSignatureKeepsItsOldTagThroughAHiddenOverload() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val hidden = """
      @Deprecated("Use the overload with compact", level = DeprecationLevel.HIDDEN)
      @KeliverAppComponent
      @Composable
      fun PriceTag(amount: String, modifier: Modifier = Modifier, highlighted: Boolean = false) {
        PriceTag(amount, modifier, highlighted, compact = false)
      }

      /** A price, highlighted or not, compact or not. */
      @KeliverAppComponent
      @Composable
      fun PriceTag(amount: String, modifier: Modifier = Modifier, highlighted: Boolean = false, compact: Boolean = false) {
        Text(if (highlighted) "* ${'$'}amount" else amount, modifier)
      }
    """.trimIndent()
    val changed = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$hidden\n\n$sectionCard\n")))
    app.lock.copyTo(changed.lock)
    app.rootLock.copyTo(changed.rootLock)
    app.schema.copyRecursively(changed.schema)
    assertEquals(emptyList(), changed.run().problems)
    val lock = lockJson.decodeFromString(Lock.serializer(), changed.lock.readText())
    assertEquals(2, lock.level)
    assertEquals(1, lock.widgets.getValue("example.app/PriceTag(amount:kotlin.String,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean)").tag)
    assertEquals(3, lock.widgets.getValue("example.app/PriceTag(amount:kotlin.String,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean,compact:kotlin.Boolean)").tag)
    // The old tag still renders, by calling the new function; the guest has one PriceTag stub, the new one.
    val renderer = changed.generated(changed.host, "example.app.schema.composeui")
    assertTrue("class ComposeUiGenPriceTag1" in renderer && "class ComposeUiGenPriceTag2" in renderer, renderer)
    val stub = changed.generated(changed.guest, "dev.keliver.example.app")
    assertEquals(1, Regex("""public fun PriceTag\(""").findAll(stub).count(), stub)
    assertTrue("compact: kotlin.Boolean = false" in stub, stub)
  }

  /** M1: the group's stale files are its own (by header); another generator's `Generated.kt` in a shared directory is left alone. */
  @Test fun anUnrelatedGeneratedFileInASharedDirectoryIsNeitherDeletedNorReportedStale() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val unrelated = File(app.guest, "other/pkg/Generated.kt").also { it.parentFile.mkdirs() }
    unrelated.writeText("// Generated by some other tool. Do not edit.\npackage other.pkg\n")
    val keliversOwn = File(app.host, "dev/keliver/compose/foo/Generated.kt").also { it.parentFile.mkdirs() }
    keliversOwn.writeText("// Generated by keliver-compose-generator from Compose's API and sources. Do not edit:\n// change keliver-compose-generator/core.json and run :keliver-compose-generator:generateComposeApi.\npackage x\n")
    assertEquals(emptyList(), app.run(check = true).problems, "check does not fail on them")
    assertEquals(emptyList(), app.run().problems)
    assertTrue(unrelated.exists() && keliversOwn.exists(), "generate leaves them")
    // Its own stale file (a copy of the group's own, with its header, in a package it no longer writes) is still found and deleted.
    val own = File(app.guest, "dev/keliver/old/Generated.kt").also { it.parentFile.mkdirs() }
    own.writeText(File(app.guest, "dev/keliver/example/app/Generated.kt").readText())
    assertTrue(app.run(check = true).problems.any { "$own is stale" in it })
    assertEquals(emptyList(), app.run().problems)
    assertTrue(!own.exists() && unrelated.exists())
  }

  /** M2: a type-only change keeps the old overload annotated beside the new one; typed specs tell them apart, each with its own tag. */
  @Test fun aTypeOnlyChangeKeepsTheOldTagBesideTheNewOverload() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val both = """
      $priceTag

      /** A price as a number. */
      @KeliverAppComponent
      @Composable
      fun PriceTag(amount: Long, modifier: Modifier = Modifier, highlighted: Boolean = false) {
        Text(amount.toString(), modifier)
      }
    """.trimIndent()
    val changed = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$both\n\n$sectionCard\n")))
    app.lock.copyTo(changed.lock)
    app.rootLock.copyTo(changed.rootLock)
    app.schema.copyRecursively(changed.schema)
    assertEquals(emptyList(), changed.run().problems)
    val lock = lockJson.decodeFromString(Lock.serializer(), changed.lock.readText())
    assertEquals(2, lock.level)
    assertEquals(1, lock.widgets.getValue("example.app/PriceTag(amount:kotlin.String,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean)").tag)
    assertEquals(3, lock.widgets.getValue("example.app/PriceTag(amount:kotlin.Long,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean)").tag)
    val stub = changed.generated(changed.guest, "dev.keliver.example.app")
    assertEquals(2, Regex("""public fun PriceTag\(""").findAll(stub).count(), stub)
    assertTrue("amount: kotlin.Long" in stub && "amount: kotlin.String" in stub, stub)
    // The overloads that stay unique keep their untyped spec: SectionCard is unchanged in the lock.
    assertEquals(2, lock.widgets.getValue("example.app/SectionCard(title:kotlin.String,modifier:androidx.compose.ui.Modifier,content:@Composable ()->kotlin.Unit)").tag)
  }

  /** M4: a default that names an app declaration cannot be copied into the stubs: refused with the reason, not a host compile failure. */
  @Test fun aDefaultThatNamesTheAppsOwnValueIsRefusedWithAReason() {
    fun app(decl: String) = App(
      mapOf(
        "commonMain" to mapOf(
          "Tint.kt" to """
            $header
            import androidx.compose.ui.graphics.Color

            $decl

            @KeliverAppComponent
            @Composable
            fun Badge(label: String, tint: Color = CardTint, modifier: Modifier = Modifier) {
              Text(label, modifier)
            }
          """.trimIndent(),
        ),
      ),
    )
    val private = app("private val CardTint = Color(0xFF123456)").run().problems
    assertEquals(1, private.size, private.joinToString("\n"))
    assertTrue("refused: example.app.Badge: parameter 'tint' defaults to `CardTint`, which names the app's private `example.app.CardTint`" in private[0], private[0])
    assertTrue("cannot see it either" in private[0], private[0])
    val public = app("val CardTint = Color(0xFF123456)").run().problems
    assertTrue(public.single().contains("which names the app's own `example.app.CardTint`") && "cannot see it either" !in public.single(), public.joinToString("\n"))
    // A literal or a Compose value as the default is fine.
    val ok = App(mapOf("commonMain" to mapOf("Tint.kt" to "$header\nimport androidx.compose.ui.graphics.Color\n\n@KeliverAppComponent\n@Composable\nfun Badge(label: String, tint: Color = Color.Red, modifier: Modifier = Modifier) {\n  Text(label, modifier)\n}\n")))
    assertEquals(emptyList(), ok.run().problems)
  }

  /** F3: a member after a `.` is not a root identifier: `MaterialTheme.shapes.medium` is fine though the app declares a top-level `medium`. */
  @Test fun aMemberAccessInADefaultIsNotMistakenForTheAppsOwnName() {
    val src = """
      package example.app

      import androidx.compose.material3.*
      import androidx.compose.runtime.Composable
      import androidx.compose.ui.Modifier
      import androidx.compose.ui.graphics.Shape
      import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
      import dev.keliver.compose.annotations.KeliverAppComponent

      val medium = 8

      @OptIn(ExperimentalKeliverAppComponentsApi::class)
      @KeliverAppComponent
      @Composable
      fun Chip(label: String, shape: Shape = MaterialTheme.shapes.medium, modifier: Modifier = Modifier) {
        Text(label, modifier)
      }
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Chip.kt" to src)))
    assertEquals(emptyList(), app.run().problems)
    assertEquals(listOf("MaterialTheme"), rootIdentifiers("MaterialTheme.shapes.medium"))
    assertEquals(listOf("RoundedCornerShape"), rootIdentifiers("RoundedCornerShape(8.dp, topEnd = 0.dp)"))
    assertEquals(listOf("Color"), rootIdentifiers("Color(0xFFE082)"))
  }

  /** F2: a default naming a declaration of another module of the app is refused by name: the guest stub could not compile it. */
  @Test fun aDefaultFromAnotherModuleOfTheAppIsRefusedByName() {
    val design = "package com.example.design\n\nobject AppSpacing {\n  val medium = androidx.compose.ui.unit.Dp(8f)\n}\n"
    fun app(imports: String) = App(
      mapOf(
        "commonMain" to mapOf(
          "Gap.kt" to """
            package example.app

            import androidx.compose.material3.Text
            import androidx.compose.runtime.Composable
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.unit.Dp
            import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
            import dev.keliver.compose.annotations.KeliverAppComponent
            $imports

            @OptIn(ExperimentalKeliverAppComponentsApi::class)
            @KeliverAppComponent
            @Composable
            fun Gap(label: String, gap: Dp = AppSpacing.medium, modifier: Modifier = Modifier) {
              Text(label, modifier)
            }
          """.trimIndent(),
        ),
      ),
      external = mapOf("com/example/design/AppSpacing.kt" to design),
    )
    val byImport = app("import com.example.design.AppSpacing").run().problems
    assertEquals(1, byImport.size, byImport.joinToString("\n"))
    assertTrue(
      "refused: example.app.Gap: parameter 'gap' defaults to `AppSpacing.medium`, which names `com.example.design.AppSpacing`, which is neither Kotlin nor a Compose declaration" in byImport[0],
      byImport[0],
    )
    // A wildcard import of another module may hold it too: refused, naming the import.
    val byStar = app("import com.example.design.*").run().problems
    assertTrue(byStar.single().contains("`AppSpacing`, which resolves to no Kotlin or Compose import") && "com.example.design" in byStar.single(), byStar.joinToString("\n"))
    // With only Compose wildcard imports a name is taken to be Compose's.
    val compose = App(mapOf("commonMain" to mapOf("Gap.kt" to "package example.app\n\nimport androidx.compose.material3.*\nimport androidx.compose.runtime.Composable\nimport androidx.compose.ui.Modifier\nimport androidx.compose.ui.graphics.Color\nimport dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi\nimport dev.keliver.compose.annotations.KeliverAppComponent\n\n@OptIn(ExperimentalKeliverAppComponentsApi::class)\n@KeliverAppComponent\n@Composable\nfun Tint(label: String, tint: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {\n  Text(label, modifier)\n}\n")))
    assertEquals(emptyList(), compose.run().problems)
  }

  /** F1: HIDDEN needs equal types for the parameters the old and the new overload share. */
  @Test fun aHiddenOverloadWhoseSuccessorChangesATypeIsRefused() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val hidden = """
      @Deprecated("Use the Long overload", level = DeprecationLevel.HIDDEN)
      @KeliverAppComponent
      @Composable
      fun PriceTag(amount: String, modifier: Modifier = Modifier, highlighted: Boolean = false) {
        Text(amount, modifier)
      }

      @KeliverAppComponent
      @Composable
      fun PriceTag(amount: Long, modifier: Modifier = Modifier, highlighted: Boolean = false) {
        Text(amount.toString(), modifier)
      }
    """.trimIndent()
    val changed = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$hidden\n\n$sectionCard\n")))
    app.lock.copyTo(changed.lock)
    app.rootLock.copyTo(changed.rootLock)
    app.schema.copyRecursively(changed.schema)
    val lockBefore = changed.lock.readText()
    val problems = changed.run().problems
    assertTrue(
      problems.single().contains("the HIDDEN overload's 'amount' is kotlin.String and its visible successor's is kotlin.Long") && "plain annotated overload" in problems.single(),
      problems.joinToString("\n"),
    )
    assertEquals(lockBefore, changed.lock.readText(), "a refused generation writes nothing")
  }

  /** L1: a missing lock is a first run only when nothing of the group exists. */
  @Test fun aMissingLockIsRefusedWhenTheGroupAlreadyExists() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    // The lock and the schema are deleted (so the schema cross-check sees nothing): the root's lock still lists the group.
    app.lock.delete()
    File(app.schema, "example/app/schema/Generated.kt").delete()
    val byRoot = app.run().problems
    assertTrue(byRoot.single().contains("the lock") && "the app's root lock lists example.app.schema.FixtureComponents" in byRoot.single(), byRoot.joinToString("\n"))
    // The root's lock is gone too, but the guest's generated file is on disk.
    app.rootLock.delete()
    val byFiles = app.run().problems
    assertTrue(byFiles.single().contains("generated files of the group exist"), byFiles.joinToString("\n"))
    assertTrue(!app.lock.exists(), "nothing was written")
    // A first run (no lock, no files) is fine.
    assertEquals(emptyList(), twoComponents().run().problems)
  }

  @Test fun aRenumberedOrDeletedLockIsRefused() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val lock = lockJson.decodeFromString(Lock.serializer(), app.lock.readText())
    // Swap the two tags, as a hand edit or a regenerated lock could.
    val swapped = lock.copy(widgets = lock.widgets.mapValues { (_, e) -> e.copy(tag = 3 - e.tag) })
    app.lock.writeText(lockJson.encodeToString(Lock.serializer(), swapped) + "\n")
    for (check in listOf(true, false)) {
      val problems = app.run(check).problems
      assertTrue(problems.any { "the lock gives GenPriceTag1 widget tag 2, the checked-in schema 1" in it }, problems.joinToString("\n"))
    }
    // Deleted: the checked-in schema still records the components.
    app.lock.delete()
    val problems = app.run().problems
    assertTrue(problems.any { "GenPriceTag1 (widget tag 1)" in it && "the lock has no entry" in it }, problems.joinToString("\n"))
    // A renumbered parameter.
    val param = lock.copy(widgets = lock.widgets.mapValues { (_, e) -> if (e.name == "GenSectionCard1") e.copy(params = e.params + ("title" to 9)) else e })
    app.lock.writeText(lockJson.encodeToString(Lock.serializer(), param) + "\n")
    assertTrue(app.run().problems.any { "GenSectionCard1.title tag 9, the checked-in schema 1" in it })
  }

  @Test fun aComponentOutsideCommonMainIsRefusedWithItsReason() {
    val jvmOnly = """
      package example.app

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.annotations.KeliverAppComponent as Exported

      @OptIn(dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi::class)
      @Exported
      @Composable
      fun DesktopOnly(label: String) {}
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$priceTag\n"), "jvmMain" to mapOf("Desktop.kt" to jvmOnly)))
    val problems = app.run().problems
    assertEquals(
      listOf(
        "refused: example.app.DesktopOnly is declared in jvmMain (example/app/Desktop.kt): an app component must be declared in commonMain, " +
          "because the host renderers are common code that the Android host, the iOS host and the editor's wasm canvas all call",
      ),
      problems,
    )
    assertTrue(!app.lock.exists() && !app.schema.exists(), "a refused generation writes nothing")
  }

  /** MS4-50 (review M1): a component in the sources that the compiled jar lacks (its package exists) still gets the jvm()-target hint. */
  @Test fun aComponentTheCompiledClassesLackStillGetsTheJvmTargetHint() {
    val app = twoComponents()
    val extra = """
      @KeliverAppComponent
      @Composable
      fun Added(label: String, modifier: Modifier = Modifier) {
        Text(label, modifier)
      }
    """.trimIndent()
    // The sources gain a component; the jar is not rebuilt, so its package is there and the function is not.
    app.write(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$priceTag\n\n$sectionCard\n\n$extra\n")))
    val problems = app.run().problems
    assertTrue(problems.any { "Added" in it && "if the module has no jvm() target" in it }, problems.toString())
  }

  @Test fun eachRuleAComponentBreaksIsNamed() {
    val bad = """
      class Holder {
        @KeliverAppComponent @Composable fun Member(label: String) {}
      }
      @KeliverAppComponent fun NotComposable(label: String) {}
      @KeliverAppComponent @Composable internal fun Hidden(label: String) {}
      @KeliverAppComponent @Composable fun String.Receiver() {}
      @KeliverAppComponent @Composable fun <T> Generic(value: T) {}
      data class User(val name: String)
      @KeliverAppComponent @Composable fun Profile(user: User, modifier: Modifier = Modifier) {}
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Bad.kt" to "$header\n\n$bad\n")))
    val problems = app.run().problems.joinToString("\n")
    for (expected in listOf(
      "example.app.Holder.Member is a member of a class",
      "example.app.NotComposable is not @Composable",
      "example.app.Hidden is internal: an app component is public",
      "example.app.Receiver has a receiver (String)",
      "example.app.Generic has type parameters",
    )) {
      assertTrue(expected in problems, "missing: $expected\nin:\n$problems")
    }
    // The structural refusals come first; with them fixed, a parameter that cannot cross is refused too.
    val profileOnly = App(mapOf("commonMain" to mapOf("Bad.kt" to "$header\n\ndata class User(val name: String)\n@KeliverAppComponent @Composable fun Profile(user: User, modifier: Modifier = Modifier) {}\n")))
    val profile = profileOnly.run().problems
    assertTrue(profile.any { it.startsWith("refused: example.app.Profile: 'user': ") && "example.app.User cannot cross to the host" in it }, profile.joinToString("\n"))
  }

  private val priceKey = "example.app/PriceTag(amount:kotlin.String,modifier:androidx.compose.ui.Modifier,highlighted:kotlin.Boolean)"
  private val cardKey = "example.app/SectionCard(title:kotlin.String,modifier:androidx.compose.ui.Modifier,content:@Composable ()->kotlin.Unit)"

  private fun layered(price: String, card: String = "@KeliverAppComponent") = App(
    mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n${priceTag.replace("@KeliverAppComponent", price)}\n\n${sectionCard.replace("@KeliverAppComponent", card)}\n")),
  )

  private fun App.layers() = lockJson.decodeFromString(Lock.serializer(), lock.readText()).widgets.mapValues { it.value.drawingLayers }

  /** Round 8: a component's drawing layers reach its schema class and its lock entry; one that names none counts 2, never 0. */
  @Test fun aComponentsDrawingLayersReachTheSchemaAndTheLock() {
    val app = layered("@KeliverAppComponent(drawingLayers = 0)", "@KeliverAppComponent(5)")
    assertEquals(emptyList(), app.run().problems)
    assertEquals(mapOf(priceKey to 0, cardKey to 5), app.layers())
    val schema = app.generated(app.schema, "example.app.schema")
    assertTrue("@DrawingLayers(5)" in schema && "@DrawingLayers(0)" in schema, schema)

    val plain = twoComponents()
    assertEquals(emptyList(), plain.run().problems)
    assertEquals(mapOf(priceKey to 2, cardKey to 2), plain.layers())
    assertEquals(2, Regex("""@DrawingLayers\(2\)""").findAll(plain.generated(plain.schema, "example.app.schema")).count())
  }

  @Test fun aCountThatIsNotWrittenOutOrIsOutOfRangeIsRefused() {
    for ((annotation, expected) in listOf(
      "@KeliverAppComponent(drawingLayers = LAYERS)" to "@KeliverAppComponent(drawingLayers = LAYERS) is not a number written out",
      "@KeliverAppComponent(drawingLayers = 17)" to "@KeliverAppComponent(drawingLayers = 17) is outside 0..16",
      "@KeliverAppComponent(drawingLayers = -1)" to "is outside 0..16",
    )) {
      val app = App(
        mapOf("commonMain" to mapOf("Components.kt" to "$header\n\nconst val LAYERS = 3\n\n${priceTag.replace("@KeliverAppComponent", annotation)}\n")),
      )
      val problems = app.run().problems
      assertTrue(problems.any { "example.app.PriceTag" in it && expected in it }, "$annotation:\n" + problems.joinToString("\n"))
      assertTrue(!app.lock.exists(), "a refused generation writes no lock")
    }
  }

  /** A released host weighs a tree by the lock's counts: a raise is refused like any breaking change, a lower count is allowed. */
  @Test fun aRaisedCountIsRefusedAndALowerOneIsAllowed() {
    val app = layered("@KeliverAppComponent(drawingLayers = 3)")
    assertEquals(emptyList(), app.run().problems)

    fun next(price: String) = layered(price).also { n ->
      app.lock.copyTo(n.lock)
      app.rootLock.copyTo(n.rootLock)
      app.schema.copyRecursively(n.schema)
    }

    val raised = next("@KeliverAppComponent(drawingLayers = 4)")
    val lockBefore = raised.lock.readText()
    val problems = raised.run().problems
    assertTrue(problems.any { "PriceTag(" in it && "raised its drawing layers from 3 to 4" in it }, problems.joinToString("\n"))
    assertEquals(lockBefore, raised.lock.readText(), "a refused generation writes nothing")

    val lowered = next("@KeliverAppComponent(drawingLayers = 1)")
    assertEquals(emptyList(), lowered.run().problems)
    assertEquals(1, lowered.layers()[priceKey])
  }

  /** A lock written before components declared layers records none: the next generation records them without a refusal. */
  @Test fun aLockWithoutCountsTakesThemWithoutARefusal() {
    val app = twoComponents()
    assertEquals(emptyList(), app.run().problems)
    val old = lockJson.decodeFromString(Lock.serializer(), app.lock.readText())
    app.lock.writeText(lockJson.encodeToString(Lock.serializer(), old.copy(widgets = old.widgets.mapValues { it.value.copy(drawingLayers = null) })))
    assertTrue("drawingLayers" !in app.lock.readText())
    assertEquals(emptyList(), app.run().problems)
    assertEquals(mapOf(priceKey to 2, cardKey to 2), app.layers())
  }

  @Test fun aSameNamedAnnotationFromAnotherPackageIsNotOurs() {
    val other = """
      package example.app

      import androidx.compose.runtime.Composable

      annotation class KeliverAppComponent

      @KeliverAppComponent
      @Composable
      fun NotExported(label: String) {}
    """.trimIndent()
    val app = App(mapOf("commonMain" to mapOf("Components.kt" to "$header\n\n$priceTag\n", "Other.kt" to other)))
    assertEquals(emptyList(), app.run().problems)
    assertEquals(listOf("GenPriceTag1"), lockJson.decodeFromString(Lock.serializer(), app.lock.readText()).widgets.values.map { it.name })
  }

  @Test fun theAppRootKeepsKeliversTagsAndPutsAppGroupsFrom100() {
    fun root(vararg deps: Pair<Int, String>) = RootConfig("app-root", "example.app.root", "AppRoot", deps.toList())
    assertEquals(emptyList(), checkAppRootTags(root(10 to "dev.keliver.compose.core.KeliverComposeCore", 17 to "dev.keliver.compose.coil.KeliverComposeCoil", 100 to "example.App")))
    assertEquals(
      listOf("Keliver's group dev.keliver.compose.core.KeliverComposeCore is at tag 10 in every root; the app's root has it at 11"),
      checkAppRootTags(root(11 to "dev.keliver.compose.core.KeliverComposeCore", 100 to "example.App")),
    )
    assertEquals(
      listOf("the app group example.App is at tag 50: tags below 100 are Keliver's"),
      checkAppRootTags(root(10 to "dev.keliver.compose.core.KeliverComposeCore", 50 to "example.App")),
    )
  }

  /** The tags the app's root gives Keliver's groups are the product root's own (keliver-compose-generator/root.json). */
  @Test fun keliversGroupsAreAtTheProductRootsTags() {
    val product = loadRootConfig(File("root.json")).dependencies.associate { (tag, type) -> type to tag }
    assertEquals(product, AppComponents.keliverGroups.values.associate { (tag, type) -> type to tag })
  }
}
