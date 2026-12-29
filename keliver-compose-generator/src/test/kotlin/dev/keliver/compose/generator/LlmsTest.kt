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

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * MS4-34: `llms.txt` and the agent guide are generated from the catalog. A small fixture pins the output's
 * shape; the staleness check's three failures are exercised on a temporary output root; and the real catalog
 * is generated and checked against what is checked in (the same check `checkComposeApiLlms` runs).
 */
class LlmsTest {
  private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

  private val editor = obj(
    """
    {"group": "demo", "widgets": [
      {"name": "Greeting", "compose": "demo.Greeting", "guest": "dev.keliver.demo.Greeting", "palette": "demo", "tag": 1, "schemaClass": "GenGreeting1",
       "doc": "Says [hello](https://example.com) to [name]. A second sentence.",
       "params": [
         {"name": "name", "kind": "string", "type": "kotlin.String"},
         {"name": "modifier", "kind": "modifier"},
         {"name": "loud", "kind": "boolean", "type": "kotlin.Boolean", "default": "false", "defaultCase": "literal"},
         {"name": "onTap", "kind": "event", "eventArgs": []},
         {"name": "onRename", "kind": "event", "nullable": true, "default": "null", "defaultCase": "literal", "eventArgs": [{"name": "newValue", "type": "kotlin.String"}]},
         {"name": "onMove", "kind": "event", "eventArgs": [{"name": "from", "type": "kotlin.Int"}, {"type": "dev.keliver.compose.ui.unit.Dp"}]},
         {"name": "onOld", "kind": "event"},
         {"name": "transform", "kind": "unsupported", "default": "null", "nullable": true}]},
      {"name": "Panel", "compose": "demo.Panel", "guest": "dev.keliver.demo.Panel", "palette": "demo", "tag": 2, "schemaClass": "GenPanel1",
       "optIn": ["demo.ExperimentalDemoApi"],
       "params": [
         {"name": "title", "kind": "string", "type": "kotlin.String", "nullable": true, "default": "null", "defaultCase": "literal"},
         {"name": "content", "kind": "slot", "scope": "dev.keliver.demo.PanelScope"},
         {"name": "footer", "kind": "slot", "optional": true}]},
      {"name": "Frame", "compose": "demo.Frame", "guest": "dev.keliver.demo.Frame", "palette": "demo", "tag": 3, "schemaClass": "GenFrame1",
       "params": [
         {"name": "content", "kind": "slot", "slotArg": "padding"},
         {"name": "inlineContent", "kind": "slot", "slotArg": "inline", "optional": true, "default": "mapOf()"},
         {"name": "decorationBox", "kind": "slot", "slotArg": "placer"},
         {"name": "progress", "kind": "function0", "type": "kotlin.Function0", "nullable": true},
         {"name": "range", "kind": "closedFloatingPointRange", "type": "kotlin.ranges.ClosedFloatingPointRange", "default": "0f..1f"},
         {"name": "items", "kind": "lazy-content"},
         {"name": "leading", "kind": "slot", "optional": true, "default": "null"}]}
    ],
    "modifiers": [
      {"name": "tint", "compose": "demo.tint", "guest": "dev.keliver.demo.tint", "palette": "demo", "tag": 1, "schemaClass": "GenTint1",
       "doc": "Tints the content.",
       "params": [{"name": "color", "kind": "color", "type": "dev.keliver.compose.ui.graphics.Color"}]},
      {"name": "weight", "compose": "demo.PanelScope.weight", "guest": "dev.keliver.demo.PanelScope.weight", "scope": "dev.keliver.demo.PanelScope",
       "palette": "demo", "tag": 2, "schemaClass": "GenWeight1", "params": [{"name": "weight", "kind": "float", "type": "kotlin.Float"}]}
    ]}
    """.trimIndent(),
  )

  private val config = obj(
    """
    {"stubMessages": [
      {"match": ["demo.Layout", "demo.SubLayout"], "kind": "never", "message": "custom layouts run on the host.\nUse Panel."},
      {"match": ["demo.Later"], "kind": "notYet", "message": "planned."},
      {"match": ["demo.Greeting"], "kind": "never", "message": "the Painter overload does not cross."},
      {"match": ["demo.Greeting"], "kind": "never", "message": "the Painter overload does not cross."}],
     "extraStubs": [{"name": "demo.LocalContext", "kind": "val", "message": "a guest has no Android."}],
     "typeMessages": {"demo.Measured": "measured on the host."}}
    """.trimIndent(),
  )

  private val screen = """
    import dev.keliver.demo.Greeting
    import dev.keliver.compose.ui.Modifier

    @Composable fun Hello() { Greeting("x", modifier = Modifier) }
  """.trimIndent()

  private fun input(widgetsEditor: JsonObject = editor, workedScreen: String = screen) = LlmsInput(
    title = "Demo",
    summary = "A demo catalog.",
    groups = listOf(
      LlmsGroup("demo", "Demo group", "The demo widgets.", "widgets", false, listOf("dev.keliver:demo"), widgetsEditor, config, emptyList()),
      LlmsGroup("extra", "Extra group", "An optional one.", "widgets", true, listOf("dev.keliver:extra"), widgetsEditor, null, emptyList()),
      LlmsGroup("icons-demo", "Demo icons", "Some icons.", "icons", false, emptyList(), null, null, listOf("Filled.Home", "AutoMirrored.Filled.ArrowBack")),
    ),
    workedScreen = workedScreen,
    workedScreenValueImports = setOf("dev.keliver.compose.ui.Modifier"),
  )

  @Test fun theGroupPageListsEveryParameterKindDefaultSlotAndOptIn() {
    val page = llmsFiles(input()).getValue("docs/agent/demo.md")
    assertEquals(
      """
      # Demo group

      <!-- Generated by :keliver-compose-generator:generateComposeApiLlms from the catalog. Do not edit. -->

      The demo widgets.

      **Depend on:** `dev.keliver:demo`. Always present.

      Widgets: 3 (overloads: 3). Modifiers: 2 (overloads: 2). Write them exactly as in Compose; the parameter order and names are Compose's. A parameter shown as `unsupported` must be left out; an event is shown as its callback type, `onValueChange: (String) -> Unit` (a nullable one `onCheckedChange: ((Boolean) -> Unit)?`): the guest receives each call with those arguments, and an argument Compose names is shown with its name;`() -> …` is a lambda the host evaluates every frame, returning what Compose's does (`progress` a `Float`, `contentWindowInsets` a `WindowInsets`, `offset` an `IntOffset`); a slot shown `(optional)` may be omitted; a default ending in `…` is cut here, so leave the argument out to get it. The value types (`Color`, `Dp`, `Arrangement`, `Alignment`, `TextStyle`, …) and their imports are on the *Value mirrors* page; `Modifier` has no import beyond `dev.keliver.compose.ui.Modifier`.

      ## Widgets

      ### `import dev.keliver.demo.*`

      - `Frame(content: @Composable (PaddingValues) -> Unit, inlineContent: Map<String, InlineTextContent> (optional), decorationBox: @Composable (innerTextField: @Composable () -> Unit) -> Unit, progress: (() -> …)?, range: ClosedFloatingPointRange<Float> = 0f..1f, items: LazyListScope.() -> Unit, leading: @Composable () -> Unit (optional))`
      - `Greeting(name: String, modifier: Modifier = Modifier, loud: Boolean = false, onTap: () -> Unit, onRename: ((newValue: String) -> Unit)? = null, onMove: (from: Int, Dp) -> Unit, onOld: event lambda, transform: unsupported = null (leave it out))` — Says hello to name.
      - `Panel(title: String? = null, content: @Composable PanelScope.() -> Unit, footer: @Composable () -> Unit (optional))` **Opt in:** `@OptIn(ExperimentalDemoApi::class)`.

      ## Modifiers

      ### `import dev.keliver.demo.*`

      - `Modifier.tint(color: Color)` — Tints the content.
      - `Modifier.weight(weight: Float)` (in `PanelScope`)

      ## Not supported

      These names exist in the guest so that using one fails to compile with a message; they are not silently missing. `never` cannot run in a guest by design, `notYet` is planned, `curated` has a short replacement.

      ### never

      - other overloads of `Greeting`: the Painter overload does not cross.
      - `Layout`, `SubLayout`: custom layouts run on the host. Use Panel.
      - `LocalContext`: a guest has no Android.

      ### notYet

      - `Later`: planned.

      ### Parameter types that do not cross

      A parameter of one of these types is left out (or refused) with this message:

      - `Measured`: measured on the host.

      """.trimIndent(),
      page,
    )
  }

  @Test fun llmsTxtHasTheLlmstxtOrgShapeAndLinksEveryPage() {
    val files = llmsFiles(input())
    assertEquals(
      """
      # Demo

      > A demo catalog.

      Generated from the catalog by `:keliver-compose-generator:generateComposeApiLlms`; do not edit. Paths are relative to the repository root; documents that live only in the repository are linked absolutely.

      ## Start here

      - [Agent guide](docs/AGENT_GUIDE.md): how a screen is written (compiled examples), data over HTTP, what replaces a ViewModel and what state survives, tests, and the rules
      - [0.5 quick start](docs/QUICKSTART_0.5.md): a new app, a second screen, your API, your hosts
      - [Moving a Compose screen](docs/MOVING_A_COMPOSE_SCREEN.md): imports, `viewModel()` and Hilt, navigation and back, icons
      - [Notes for a new adopter (0.5.0)](docs/ADOPTER_NOTES_0.5.0.md): what this release is, what a first app needs, Google's samples as examples

      ## Widgets, modifiers and values

      - [Demo group](docs/agent/demo.md): The demo widgets.
      - [Demo icons](docs/agent/icons-demo.md): Some icons.

      ## Separate dependencies

      - [Extra group](docs/agent/extra.md): An optional one.

      ## Reference

      - [The generated packages](docs/GENERATED_PACKAGES.md): what each generated package family is and where it comes from
      - [Design of the generated API](docs/COMPOSE_GENERATOR_DESIGN.md): how the catalog is made from Compose
      - [Known bugs](docs/KNOWN_BUGS.md)

      """.trimIndent(),
      files.getValue("llms.txt"),
    )
    assertEquals(setOf("llms.txt", "docs/AGENT_GUIDE.md", "docs/agent/demo.md", "docs/agent/extra.md", "docs/agent/icons-demo.md"), files.keys)
    val guide = files.getValue("docs/AGENT_GUIDE.md")
    assertTrue("```kotlin\n$screen\n```" in guide, guide)
    assertTrue("(agent/extra.md) (separate dependency)" in guide, guide)
    assertTrue("older widget grammar" in guide, "the guide warns that SCREEN_ARCHITECTURE's UI examples are the legacy grammar")
    for (said in listOf("dev.keliver:keliver-nav", "pops on back", "dev.keliver:keliver-http", "`viewModel()`", "MOVING_A_COMPOSE_SCREEN.md", "`--overlays --pickers`")) {
      assertTrue(said in guide, "the guide says: $said")
    }
    assertTrue("`Icons.AutoMirrored.Filled.ArrowBack`" in files.getValue("docs/agent/icons-demo.md"))
  }

  @Test fun theOutputDoesNotDependOnTheOrderOfTheMetadata() {
    val shuffled = JsonObject(
      editor + mapOf(
        "widgets" to kotlinx.serialization.json.JsonArray(editor.getValue("widgets").let { (it as kotlinx.serialization.json.JsonArray).reversed() }),
        "modifiers" to kotlinx.serialization.json.JsonArray(editor.getValue("modifiers").let { (it as kotlinx.serialization.json.JsonArray).reversed() }),
      ),
    )
    assertEquals(llmsFiles(input()), llmsFiles(input(widgetsEditor = shuffled)))
  }

  @Test fun aWorkedScreenThatNamesSomethingTheCatalogLacksFailsTheGeneration() {
    val e = assertFailsWith<IllegalArgumentException> { llmsFiles(input(workedScreen = screen + "\nimport dev.keliver.compose.material3.Gone")) }
    assertTrue("dev.keliver.compose.material3.Gone" in e.message.orEmpty(), e.message)
  }

  /** MS4-11: an app group writes the same editor metadata format (no config, no scope, no opt-in), so the same page renders it. */
  @Test fun anAppGroupsEditorMetadataRendersWithoutAConfig() {
    val app = obj(
      """
      {"group": "fixture", "widgets": [
        {"name": "SectionCard", "compose": "example.app.SectionCard", "guest": "dev.keliver.example.app.SectionCard", "palette": "example.app", "tag": 2, "schemaClass": "GenSectionCard1",
         "doc": "A card with a title, and the caller's content below it (a slot).",
         "params": [{"name": "title", "kind": "string", "type": "kotlin.String"}, {"name": "modifier", "kind": "modifier"}, {"name": "content", "kind": "slot"}]},
        {"name": "ProductRow", "compose": "example.app.ProductRow", "guest": "dev.keliver.example.app.ProductRow", "palette": "example.app", "tag": 3, "schemaClass": "GenProductRow1",
         "params": [{"name": "tint", "kind": "color", "type": "dev.keliver.compose.ui.graphics.Color", "default": "MaterialTheme.colorScheme.primary", "defaultCase": "expression"}]}
      ], "modifiers": []}
      """.trimIndent(),
    )
    val group = LlmsGroup("app", "This app's components", "The app's own.", "widgets", false, emptyList(), app, null, emptyList())
    val page = llmsFiles(LlmsInput("App", "An app.", listOf(group), screen, setOf("dev.keliver.compose.ui.Modifier"))).getValue("docs/agent/app.md")
    assertTrue("**Depend on:** (built into the app's own build). Always present." in page, page)
    assertTrue("- `SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit)` — A card with a title, and the caller's content below it (a slot)." in page, page)
    assertTrue("- `ProductRow(tint: Color = MaterialTheme.colorScheme.primary)`" in page, page)
    assertTrue("### `import dev.keliver.example.app.*`" in page, page)
    assertFalse("Not supported" in page, "an app group has no config, so no stub section")
  }

  /** MS4-34 slice 2a: the plugin's entry writes the app group's page, and its check fails on a missing, edited or stale one. */
  @Test fun anAppAgentPageIsWrittenAndItsCheckFailsWhenItIsMissingOrDiffers() {
    val dir = kotlin.io.path.createTempDirectory("app-agent-page").toFile()
    try {
      val editorFile = File(dir, "shop.editor.json").also {
        it.writeText(
          """{"group": "shop", "widgets": [{"name": "PriceTag", "compose": "shop.PriceTag", "guest": "dev.keliver.shop.PriceTag", "palette": "shop", "tag": 1, "schemaClass": "GenPriceTag1", "doc": "Shows a price.", "params": [{"name": "amount", "kind": "string", "type": "kotlin.String"}]}], "modifiers": []}""",
        )
      }
      val out = File(dir, "docs/agent/shop.md")
      assertEquals(listOf("shop.md is missing"), runAppAgentPage("shop", "Shop", "The shop.", editorFile, out, check = true))
      assertEquals(emptyList(), runAppAgentPage("shop", "Shop", "The shop.", editorFile, out, check = false))
      val page = out.readText()
      assertTrue("# Shop" in page && "`PriceTag(amount: String)` — Shows a price." in page && "(built into the app's own build)" in page, page)
      assertTrue("<!-- Generated by generateKeliverAppComponents from the app's component metadata. Do not edit. -->" in page, page)
      assertTrue("generateComposeApiLlms" !in page, page)
      assertEquals(emptyList(), runAppAgentPage("shop", "Shop", "The shop.", editorFile, out, check = true))
      val missing = assertFailsWith<IllegalArgumentException> { appAgentPageMain(arrayOf("--group", "shop", "--title")) }
      assertEquals("missing --title", missing.message)
      out.appendText("hand edit\n")
      assertEquals(listOf("shop.md differs from a fresh generation"), runAppAgentPage("shop", "Shop", "The shop.", editorFile, out, check = true))
      assertEquals(emptyList(), runAppAgentPage("shop", "Shop", "The shop.", editorFile, out, check = false))
      assertEquals(page, out.readText())
    } finally {
      dir.deleteRecursively()
    }
  }

  /** Ruling 2026-12-14: relative in the repository, a `--base-url` for a served copy, repo-only documents absolute and pinned. */
  @Test fun linksAreRelativeUnlessABaseUrlOrAPinnedRepoBaseIsGiven() {
    val plain = llmsFiles(input()).getValue("llms.txt")
    assertTrue("(docs/agent/demo.md)" in plain && "(docs/GENERATED_PACKAGES.md)" in plain, plain)
    val served = llmsFiles(input(), baseUrl = "https://docs.example.org/keliver/").getValue("llms.txt")
    assertTrue("(https://docs.example.org/keliver/docs/agent/demo.md)" in served, served)
    assertTrue("(https://docs.example.org/keliver/docs/AGENT_GUIDE.md)" in served, served)
    val pinned = llmsFiles(
      LlmsInput("Demo", "d", input().groups, screen, setOf("dev.keliver.compose.ui.Modifier"), repoDocsBase = "https://example.org/blob/v0.5.0"),
    )
    val txt = pinned.getValue("llms.txt")
    assertTrue("[Known bugs](https://example.org/blob/v0.5.0/docs/KNOWN_BUGS.md)" in txt, txt)
    assertTrue("[Agent guide](docs/AGENT_GUIDE.md)" in txt, "the generated pages stay relative: $txt")
    assertTrue("(https://example.org/blob/v0.5.0/docs/SCREEN_ARCHITECTURE.md)" in pinned.getValue("docs/AGENT_GUIDE.md"))
    assertTrue("(https://example.org/blob/v0.5.0/docs/ADOPTER_NOTES_0.5.0.md)" in txt && "(https://example.org/blob/v0.5.0/docs/ADOPTER_NOTES_0.5.0.md)" in pinned.getValue("docs/AGENT_GUIDE.md"))
  }

  /** N1: Compose makes the modifier required where it is the overload's only parameter (`Box(modifier)`, `Spacer(modifier)`). */
  @Test fun aModifierThatIsTheOnlyParameterHasNoDefault() {
    val e = obj(
      """
      {"group": "demo", "widgets": [
        {"name": "Gap", "compose": "demo.Gap", "guest": "dev.keliver.demo.Gap", "palette": "demo", "tag": 1, "schemaClass": "GenGap1", "params": [{"name": "modifier", "kind": "modifier"}]},
        {"name": "Gap", "compose": "demo.Gap", "guest": "dev.keliver.demo.Gap", "palette": "demo", "tag": 2, "schemaClass": "GenGap2",
         "params": [{"name": "modifier", "kind": "modifier"}, {"name": "size", "kind": "float", "type": "kotlin.Float"}]}],
       "modifiers": []}
      """.trimIndent(),
    )
    val page = llmsFiles(input(widgetsEditor = e)).getValue("docs/agent/demo.md")
    assertTrue("- `Gap(modifier: Modifier)`" in page, page)
    assertTrue("- `Gap(modifier: Modifier = Modifier, size: Float)`" in page, page)
  }

  /** The repository-only documents are pinned to a release tag; it must follow the library version (0.4.1 now, so 0.5.0). */
  @Test fun theRepoDocsPinFollowsTheLibraryVersion() {
    val version = Regex("KELIVER_VERSION = \"(\\d+)\\.(\\d+)\\.(\\d+)\"").find(File("../build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt").readText())!!
    val (major, minor, patch) = version.destructured
    val tag = loadLlmsInput(File("llms.json")).repoDocsBase.substringAfterLast("/blob/")
    val allowed = setOf("v$major.$minor.$patch", "v$major.${minor.toInt() + 1}.0")
    assertTrue(tag in allowed, "llms.json's repoDocsBase pins $tag; the library is at $major.$minor.$patch, so it must be one of $allowed (update it with the release)")
  }

  /** M2: a value type a group declares unsupported is not offered on the values page. */
  @Test fun theValuesPageOmitsWhatTheConfigsDeclareUnsupported() {
    val values = obj(
      """
      {"types": {
        "androidx.compose.animation.ContentTransform": {"kind": "call-record", "guest": "dev.keliver.calls.compose.animation.ContentTransform", "import": "dev.keliver.calls.compose.animation.ContentTransform", "interface": false,
          "producers": [{"tag": 1, "key": "androidx.compose.animation.ContentTransform#<init>(a:Float)", "call": "ctor", "params": [{"name": "a", "type": "Float", "optional": false, "vararg": false}]}]},
        "androidx.compose.animation.EnterTransition": {"kind": "call-record", "guest": "dev.keliver.calls.compose.animation.EnterTransition", "import": "dev.keliver.calls.compose.animation.EnterTransition", "interface": true,
          "producers": [
            {"tag": 2, "key": "androidx.compose.animation.slideInHorizontally(animationSpec:FiniteAnimationSpec<IntOffset>,initialOffsetX:Function1<Int,Int>)", "call": "package_fn", "params": []},
            {"tag": 5, "key": "androidx.compose.animation.unveilIn(animationSpec:FiniteAnimationSpec<Color>,initialColor:Color)", "call": "package_fn",
             "params": [{"name": "initialColor", "type": "Color", "optional": true, "vararg": false}]},
            {"tag": 3, "key": "androidx.compose.animation.EnterTransition.Companion#None", "call": "static", "params": []},
            {"tag": 4, "key": "androidx.compose.animation.EnterTransition#plus(enter:EnterTransition)", "call": "member", "params": [{"name": "enter", "type": "EnterTransition", "optional": false, "vararg": false}]}]},
        "androidx.compose.ui.layout.HorizontalAlignmentLine": {"kind": "call-record", "guest": "dev.keliver.calls.compose.ui.layout.HorizontalAlignmentLine", "import": "dev.keliver.compose.ui.layout.HorizontalAlignmentLine", "interface": false,
          "producers": [{"tag": 6, "key": "androidx.compose.ui.layout.FirstBaseline", "call": "package_prop", "params": []}]},
        "androidx.compose.ui.text.font.Font": {"kind": "call-record", "guest": "dev.keliver.calls.compose.ui.text.font.Font", "import": "dev.keliver.calls.compose.ui.text.font.Font", "interface": true,
          "producers": [{"tag": 7, "key": "androidx.compose.ui.text.font.Font(resId:Int)", "call": "package_fn", "params": []}]},
        "androidx.compose.ui.text.TextStyle": {"kind": "call-record", "guest": "dev.keliver.calls.compose.ui.text.TextStyle", "interface": false, "producers": []},
        "androidx.compose.foundation.Indication": {"kind": "call-record", "guest": "dev.keliver.calls.compose.foundation.Indication", "import": "dev.keliver.calls.compose.foundation.Indication", "interface": true, "producers": []},
        "androidx.compose.foundation.layout.FlexBoxConfig": {"kind": "call-record", "guest": "dev.keliver.calls.compose.foundation.layout.FlexBoxConfig", "import": "dev.keliver.calls.compose.foundation.layout.FlexBoxConfig", "interface": false, "producers": []}}}
      """.trimIndent(),
    )
    val config = obj(
      """{"stubMessages": [
        {"match": ["androidx.compose.foundation.Indication"], "kind": "curated", "message": "no."},
        {"match": ["androidx.compose.foundation.layout.Flex*"], "kind": "notYet", "message": "not yet."}],
        "extraStubs": [{"name": "androidx.compose.ui.layout.HorizontalAlignmentLine", "kind": "fun", "params": ["merger"], "message": "no."},
          {"name": "androidx.compose.ui.text.font.Font", "kind": "fun", "params": ["resId"], "message": "no."}]}""",
    )
    val groups = listOf(
      LlmsGroup("core", "Core", "c", "widgets", false, emptyList(), obj("""{"widgets": [], "modifiers": []}"""), config, emptyList()),
      LlmsGroup("values", "Values", "v", "values", false, emptyList(), values, null, emptyList()),
    )
    val page = llmsFiles(LlmsInput("D", "d", groups, screen, setOf("dev.keliver.compose.ui.Modifier"))).getValue("docs/agent/values.md")
    assertTrue("ContentTransform" in page, page)
    // The import is the one a screen writes, and a record that has none (it has Keliver's marker) is not offered.
    assertTrue("`import dev.keliver.compose.ui.layout.HorizontalAlignmentLine`" in page, page)
    assertFalse("### `TextStyle`" in page, page)
    // A stubbed FUNCTION with a type's name (making a line of one's own) says nothing about the type's values; a property has no `()`.
    assertTrue("### `HorizontalAlignmentLine`" in page && "- `FirstBaseline`\n" in page, page)
    assertFalse("Indication" in page || "FlexBoxConfig" in page || "`Font" in page, page)
    assertTrue("3 more exist" in page, page)
    // A producer with no owner in its key is a top-level function: its name and parameters, no junk after them.
    // (Only the parameters that cross are listed: a spec and a lambda are not producers' arguments.)
    assertTrue("- `slideInHorizontally()`" in page && "- `unveilIn(initialColor: Color = …)`" in page, page)
    assertTrue("- `EnterTransition.None`" in page && "- `<EnterTransition>.plus(enter: EnterTransition)`" in page, page)
    assertFalse(".androidx" in page, page)
  }

  /** M3: the hand-written mirrors are read from the sources: public top-level declarations, without the wire plumbing. */
  @Test fun theMirrorsPageListsThePublicDeclarationsOfTheSources() {
    val root = Files.createTempDirectory("mirrors").toFile()
    File(root, "ui/unit").mkdirs()
    File(root, "wire").mkdirs()
    File(root, "ui/unit/Dp.kt").writeText(
      """
      package dev.keliver.compose.ui.unit

      @Immutable
      @JvmInline
      public value class Dp(public val value: Float)

      @Stable public val Int.dp: Dp get() = Dp(toFloat())

      @Stable public val Float.dp: Dp get() = Dp(this)

      public object DpCodec : JsonCodec<Dp>("x")

      internal fun hidden() {}

      @RedwoodCodegenApi
      public fun plumbing() {}

      public typealias Spacing = Dp

      @OptIn(KeliverGeneratedApi::class)
      public class IntOffset(public val x: Int)

      @OptIn(KeliverGeneratedApi::class) public class IntSize(public val w: Int)

      @KeliverGeneratedApi public fun entryPoint() {}

      public class ShapeReference

      public object FocusRemoteMembers
      """.trimIndent(),
    )
    File(root, "wire/Wire.kt").writeText("package dev.keliver.compose.wire\n\npublic object Wire\n")
    val decls = scanMirrors(root)
    // N2: `@OptIn(KeliverGeneratedApi::class)` uses the marker (the type stays); only the marker itself hides (`entryPoint`).
    assertEquals(
      listOf("Dp:class", "Int.dp:val", "Float.dp:val", "Spacing:typealias", "IntOffset:class", "IntSize:class").sorted(),
      decls.map { "${it.name}:${it.kind}" }.sorted(),
    )
    val group = LlmsGroup("value-mirrors", "Mirrors", "m", "mirrors", false, listOf("dev.keliver:values"), null, null, emptyList(), decls)
    val page = llmsFiles(LlmsInput("D", "d", listOf(group), "import dev.keliver.compose.ui.unit.dp\nimport dev.keliver.compose.ui.unit.Dp")).getValue("docs/agent/value-mirrors.md")
    assertTrue("### `import dev.keliver.compose.ui.unit.*`" in page, page)
    assertTrue("- `dp` — extension property on `Float`; extension property on `Int`" in page, page)
    assertTrue("- `Dp` — class" in page, page)
    assertFalse("Codec" in page || "plumbing" in page || "Wire" in page, page)
  }

  /** Rule 1: wire tag tables (`*Members`) are not something a screen writes. */
  @Test fun wireTagTablesAreNotListed() {
    val root = Files.createTempDirectory("mirrors-plumbing").toFile()
    File(root, "Tags.kt").writeText(
      """
      package dev.keliver.compose.material3

      public object TopAppBarScrollBehaviorMembers

      public object FocusRemoteMembers

      public object ButtonDefaults
      """.trimIndent(),
    )
    assertEquals(listOf("ButtonDefaults"), scanMirrors(root).map { it.name })
  }

  /** Rule 2: a root of generated sources contributes its `*Defaults` objects and nothing else. */
  @Test fun generatedSourcesContributeOnlyTheirDefaultsObjects() {
    val root = Files.createTempDirectory("mirrors-generated").toFile()
    File(root, "Generated.kt").writeText(
      """
      package dev.keliver.compose.material3

      public object TopAppBarDefaults : dev.keliver.compose.material3.TopAppBarScrollBehaviors {
        public const val TopAppBarScrollBehavior: Int = 1004
      }

      public object TopAppBarScrollBehaviorMembers

      public object SomeHelper

      @Deprecated(level = DeprecationLevel.ERROR, message = "stub")
      @dev.keliver.compose.KeliverErrorStub
      public object ModalBottomSheetDefaults

      public class TopAppBarColors

      public fun TopAppBar() {}
      """.trimIndent(),
    )
    assertEquals(listOf("TopAppBarDefaults:object"), scanMirrors(root, defaultsOnly = true).map { "${it.name}:${it.kind}" })
    assertTrue(scanMirrors(root).any { it.name == "TopAppBarColors" }, "without the flag the whole file is read, as before")
  }

  @Test fun theRealMirrorsPageListsTopAppBarDefaultsAndNoWireTables() {
    val mirrors = llmsFiles(loadLlmsInput(File("llms.json"))).getValue("docs/agent/value-mirrors.md")
    assertTrue("`TopAppBarDefaults` — object" in mirrors, "TopAppBarDefaults (generated, core-compose) is listed")
    assertTrue("`ButtonDefaults` — object" in mirrors, "the hand-written Defaults stay")
    assertFalse(Regex("`\\w+Members` ").containsMatchIn(mirrors), "no wire tag table")
    assertFalse("`ModalBottomSheetDefaults`" in mirrors, "no generated error stub")
  }

  @Test fun summarizeKeepsTheFirstSentenceAndDropsLinks() {
    assertEquals("Buttons help people.", summarize("[Material Design button](https://m3.material.io/x) Buttons help people. More."))
    assertEquals("FlowRow is a layout.", summarize("[FlowRow] is a layout. More."))
    assertEquals("Shows a thing.", summarize("Shows a [thing]. Then more."))
    assertEquals("Shows a thing.", summarize("Shows a [thing](https://x.y/z).\n  Then more."))
    assertEquals("e.g. a value stays whole", summarize("e.g. a value stays whole"))
    assertEquals(null, summarize("  "))
    assertEquals(10, summarize("abcdefghijklmnop", max = 10)!!.length)
  }

  // ---- the staleness check ----

  private fun fixtureRoot(): Pair<File, File> {
    val dir = Files.createTempDirectory("llms-check").toFile()
    File(dir, "editor.json").writeText(editor.toString())
    File(dir, "screen.kt").writeText("// region keliver-agent-guide-screen\n$screen\n// endregion\n")
    val config = File(dir, "llms.json")
    config.writeText(
      """
      {"title": "Demo", "summary": "A demo.", "workedScreen": "screen.kt",
       "workedScreenValueImports": ["dev.keliver.compose.ui.Modifier"],
       "groups": [{"name": "demo", "title": "Demo group", "summary": "The demo.", "kind": "widgets", "artifacts": ["dev.keliver:demo"], "editor": "editor.json"}]}
      """.trimIndent(),
    )
    val out = File(dir, "out").also { it.mkdirs() }
    return config to out
  }

  @Test fun aFreshGenerationPassesTheCheckAndAnEditFailsIt() {
    val (config, out) = fixtureRoot()
    assertFalse(runLlms(config, out, check = true).problems.isEmpty(), "nothing is written yet: every file is missing")
    assertEquals(emptyList(), runLlms(config, out, check = false).problems)
    assertEquals(emptyList(), runLlms(config, out, check = true).problems)
    val page = File(out, "docs/agent/demo.md")
    page.writeText(page.readText() + "hand edit\n")
    val problems = runLlms(config, out, check = true).problems
    assertEquals(listOf("docs/agent/demo.md differs from a fresh generation"), problems)
    runLlms(config, out, check = false)
    assertEquals(emptyList(), runLlms(config, out, check = true).problems)
  }

  @Test fun aNewWidgetInTheCatalogMakesTheCheckedInFilesStale() {
    val (config, out) = fixtureRoot()
    runLlms(config, out, check = false)
    val editorFile = File(config.parentFile, "editor.json")
    editorFile.writeText(editorFile.readText().replace("\"name\":\"Panel\"", "\"name\":\"Panel2\""))
    val problems = runLlms(config, out, check = true).problems
    assertTrue(problems.any { it.startsWith("docs/agent/demo.md differs") }, problems.toString())
    assertTrue(problems.any { it.startsWith("llms.txt") }.not(), "llms.txt lists pages, not widgets, so it stays fresh: $problems")
  }

  @Test fun aPageNoGroupWritesAnyMoreIsStaleAndGenerationDeletesIt() {
    val (config, out) = fixtureRoot()
    runLlms(config, out, check = false)
    val orphan = File(out, "docs/agent/gone.md").also { it.writeText("old") }
    assertEquals(listOf("docs/agent/gone.md is not written by any group (stale)"), runLlms(config, out, check = true).problems)
    runLlms(config, out, check = false)
    assertFalse(orphan.exists())
  }

  // ---- the real catalog ----

  /** What `checkComposeApiLlms` runs, as a test: the checked-in files are what the checked-in catalog generates. */
  @Test fun theCheckedInFilesMatchTheCatalog() {
    val result = runLlms(File("llms.json"), File(".."), check = true)
    assertEquals(emptyList(), result.problems)
  }

  /** The review of #438 (H1, M1, M2, M3), pinned on the real pages. */
  @Test fun theRealPagesCarrySlotArgsOverloadStubsAndTheValueMirrors() {
    val files = llmsFiles(loadLlmsInput(File("llms.json")))
    val core = files.getValue("docs/agent/core.md")
    assertTrue(Regex("- `Scaffold\\(.*content: @Composable \\(PaddingValues\\) -> Unit").containsMatchIn(core), "Scaffold's content takes the padding")
    assertTrue(Regex("- `Text\\(.*inlineContent: Map<String, InlineTextContent>").containsMatchIn(core), "Text's inlineContent is a map")
    assertTrue("decorationBox: @Composable (innerTextField: @Composable () -> Unit) -> Unit" in core, "BasicTextField's decoration box takes the inner field")
    assertFalse("Function0" in core, "no raw Function0 label")
    assertTrue("other overloads of `Slider`" in core, "Slider has a page entry, so its stub is about other overloads")
    assertFalse(Regex("^- `Slider`", RegexOption.MULTILINE).containsMatchIn(core), "Slider is not 'not supported'")
    // Two states have members of one name (`canScrollBackward`), so the state objects are left out of this.
    val listed = (core.substringBefore("## State objects") + core.substringAfter("## State objects").substringAfter("\n## ")).lines().filter { it.startsWith("- ") }
    assertEquals(listed.size, listed.distinct().size, "no duplicate lines")
    val values = files.getValue("docs/agent/values.md")
    assertFalse("### `Indication`" in values, "Indication is declared unsupported by core")
    val mirrors = files.getValue("docs/agent/value-mirrors.md")
    for (expected in listOf("import dev.keliver.compose.ui.graphics.*", "`Color`", "`dp`", "`Arrangement`", "`Alignment`", "`MaterialTheme`", "`TextStyle`", "`FontWeight`", "`Modifier`")) {
      assertTrue(expected in mirrors, "$expected is on the mirrors page")
    }
    assertFalse("Codec" in mirrors, "the wire codecs are plumbing")
    for (listed in listOf("`IntOffset`", "`IntSize`", "`PaddingValues`", "`InlineTextContent`")) assertTrue(listed in mirrors, "$listed has an import on the mirrors page")
    for (plumbing in listOf("FocusRemoteMembers", "ShapeReference")) assertFalse(plumbing in mirrors, "$plumbing is plumbing")
    assertTrue("- `Box(modifier: Modifier)`" in core && "- `Spacer(modifier: Modifier)`" in core, "the modifier-only overloads have a required modifier")
    assertFalse(".androidx" in values, "no producer line carries its key")
    assertFalse("calls.compose.ui.graphics.PathFillType" in values, "Path.fillType takes the value class, so the record is not offered")
    assertTrue("`PathBuilder`" in mirrors && "PathFillType" in mirrors, "the class it takes is on the mirrors page")
    assertTrue("`androidx.compose.ui.geometry.Offset`" in files.getValue("docs/agent/icons-core.md"), "what an icon file keeps")
    val txt = files.getValue("llms.txt")
    assertFalse("SCREEN_ARCHITECTURE" in txt, "llms.txt does not send an agent to the legacy examples")
    assertFalse("## Optional" in txt)
  }

  /** `Modifier.draggable` and its like are not in the editor metadata, so the page reads them from the sources. */
  @Test fun handWrittenModifiersAreListedAndErrorsAreNot() {
    val root = Files.createTempDirectory("hand-written").toFile()
    File(root, "Drag.kt").writeText(
      """
      package dev.keliver.compose.demo

      /** Compose's. */
      public fun <T> Modifier.slide(
        state: SlideState<T>,
        onStop: suspend (Float) -> Unit = NoStop,
        enabled: Boolean = (1 > 0),
      ): Modifier = this

      @Deprecated(REASON, level = DeprecationLevel.ERROR)
      public fun Modifier.slide(state: Any?): Modifier = this

      @Composable
      public fun rememberSlideState(onDelta: (Float) -> Unit): SlideState = TODO()

      @Composable
      @KeliverGeneratedApi
      public fun rememberSlideBinding(): Any = TODO()

      public fun notComposable(): Int = 1
      """.trimIndent(),
    )
    File(root, "GeneratedDrag.kt").writeText("package dev.keliver.compose.demo\n\npublic fun Modifier.generated(): Modifier = this\n")
    File(root, "Plumbing.kt").writeText("package dev.keliver.compose.internal\n\npublic fun Modifier.wire(): Modifier = this\n")
    assertEquals(
      listOf(
        "Modifier.slide(state: SlideState<T>, onStop: suspend (Float) -> Unit = …, enabled: Boolean = (1 > 0))",
        "rememberSlideState(onDelta: (Float) -> Unit)",
      ),
      scanHandWritten(root).map { it.signature },
    )
    val core = llmsFiles(loadLlmsInput(File("llms.json"))).getValue("docs/agent/core.md")
    for (listed in listOf("Modifier.draggable(state: DraggableState, orientation: Orientation", "rememberDraggableState(onDelta", "Modifier.anchoredDraggable(", "Modifier.drawBehind(", "LazyListScope.items(")) {
      assertTrue("- `$listed" in core, "$listed is on the core page")
    }
  }

  /** A state's block is what the sources declare: a new member shows up by itself, and plumbing and stubs do not. */
  @Test fun aStatesMembersAreReadFromTheSources() {
    val root = Files.createTempDirectory("states").toFile()
    File(root, "Slide.kt").writeText(
      """
      package dev.keliver.compose.demo

      public class SlideState(public val initial: Int = 0) {
        public var offset: Float by mutableStateOf(0f)
        public var page: Int = 0
          private set
        public val remote: RemoteObject = TODO()
        private val hidden: Int = 0
        public suspend fun slideTo(mode: SlideMode) {}
        @Deprecated("no", level = DeprecationLevel.ERROR)
        public fun gone(): Nothing = TODO()
      }

      public enum class SlideMode { Fast, Slow }

      @Composable
      public fun rememberSlideState(initial: Int = 0): SlideState = TODO()

      public fun SlideState.reset() {}

      public object SlideDefaults {
        public fun behaviour(): SlideState = TODO()
      }
      """.trimIndent(),
    )
    val group = LlmsGroup("demo", "Demo", "s", "widgets", false, emptyList(), null, null, emptyList(), stateTypes = listOf("SlideState"))
    val input = LlmsInput("D", "d", listOf(group), "", guestApi = readGuestApi(listOf(root)))
    val page = stateSections(input).getValue("demo")
    assertTrue("### `SlideState`: `import dev.keliver.compose.demo.SlideState`" in page, page)
    for (line in listOf("`SlideDefaults.behaviour()`", "`SlideState(initial: Int = 0)`", "`rememberSlideState(initial: Int = 0)`")) assertTrue(line in page, page)
    for (line in listOf("- `initial: Int`", "- `var offset: Float`", "- `page: Int`", "- `suspend slideTo(mode: SlideMode)`", "- `reset()` (`import dev.keliver.compose.demo.reset`)", "- `dev.keliver.compose.demo.SlideMode`: `Fast`, `Slow`")) {
      assertTrue("$line\n" in page, "$line in: $page")
    }
    for (absent in listOf("remote", "hidden", "gone")) assertFalse(absent in page, "$absent in: $page")
    val e = assertFailsWith<IllegalArgumentException> {
      stateSections(LlmsInput("D", "d", listOf(LlmsGroup("demo", "Demo", "s", "widgets", false, emptyList(), null, null, emptyList(), stateTypes = listOf("GoneState"))), "", guestApi = input.guestApi))
    }
    assertTrue("GoneState" in e.message.orEmpty(), e.message)
  }

  /**
   * The pages against the checked-in ABI dumps, which the source scanner does not read: every public member a dump has of a
   * documented state is in that state's block. A stub returns `Nothing` or takes `Any?`.
   */
  @Test fun everyMemberTheApiDumpsHaveOfAStateIsOnItsPage() {
    val files = llmsFiles(loadLlmsInput(File("llms.json")))
    val dumps = File("..").listFiles()!!.filter { it.name.startsWith("keliver-compose-") }
      .flatMap { File(it, "api").listFiles()?.filter { f -> f.name.endsWith(".klib.api") }.orEmpty() }
      .map { it.readText().replace("\r\n", "\n") }
    val heading = Regex("""^### `(\w+)`: `import ([\w.]+)\.\w+`$""", RegexOption.MULTILINE)
    val member = Regex("""^ {4}(?:final|open|abstract) (?:suspend )?(?:inline )?(val|var|fun) (?:<[^>]*> )?([\w-]+)""")
    // Members public behind an opt-in for generated code are not for a screen, and a dump does not say which they are.
    val sources = File("..").listFiles()!!.filter { it.name.startsWith("keliver-compose-") }
      .flatMap { File(it, "src/commonMain/kotlin").walkTopDown().filter { f -> f.name.endsWith(".kt") }.toList() }
      .map { it.readText() }
    // A dump also lists what is `@PublishedApi internal`.
    val optedIn = Regex("""(?:@KeliverGeneratedApi\s+public|@PublishedApi\s+internal) (?:suspend )?(?:inline )?(?:val|var|fun) (\w+)""")
    fun forGeneratedCode(type: String): Set<String> = sources.filter { Regex("""\bclass $type\b""").containsMatchIn(it) }
      .flatMap { text -> optedIn.findAll(text).map { it.groupValues[1] }.toList() }.toSet()
    val documented = mutableListOf<String>()
    var checked = 0
    for ((path, page) in files) {
      for (match in heading.findAll(page)) {
        val (name, pkg) = match.destructured
        documented += name
        val block = page.substring(match.range.last + 1).substringBefore("\n###").substringBefore("\n## ")
        val opening = Regex("""^[\w ]*(?:class|interface) ${Regex.escape("$pkg/$name")}\b.*\{ // .*$""", RegexOption.MULTILINE)
        for (dump in dumps) {
          val start = opening.find(dump) ?: continue
          val lines = dump.substring(start.range.last + 1).substringBefore("\n}").lines()
          for ((i, line) in lines.withIndex()) {
            val (kind, memberName) = member.find(line)?.destructured ?: continue
            if (memberName in setOf("remote", "wire", "onHostReport", "equals", "hashCode", "toString")) continue
            if (memberName in forGeneratedCode(name)) continue
            // A property's type is on its getter's line.
            val signature = (line.substringBefore(" // ") + if (kind == "fun") "" else lines.getOrNull(i + 1).orEmpty().substringBefore(" // "))
            if ("kotlin/Nothing" in signature || "kotlin/Any?" in signature || "dev.keliver.compose.remote/" in signature) continue
            val shown = if (kind == "fun") "$memberName(" else "$memberName: "
            assertTrue(shown in block, "$path: $name.$memberName is in the ABI and not on the page:\n$block")
            checked++
          }
        }
      }
    }
    for (name in listOf("DatePickerState", "SheetState", "SnackbarHostState", "DrawerState", "LazyListState", "LazyGridState", "PagerState", "ScrollState", "TooltipState", "TextFieldState", "FocusRequester", "CarouselState")) {
      assertTrue(name in documented, "$name has a block")
    }
    assertEquals(documented.distinct(), documented, "each state is documented once")
    assertTrue(checked > 100, "members compared: $checked")
  }

  /** What two agents had to guess (docs/AGENT_TEST.md). */
  @Test fun thePagesSayWhatAnAgentHadToGuess() {
    val files = llmsFiles(loadLlmsInput(File("llms.json")))
    val mirrors = files.getValue("docs/agent/value-mirrors.md").lines()
    for ((type, constant) in listOf("Role" to "Switch", "GridCells" to "Adaptive(minSize: Dp)", "TextOverflow" to "Ellipsis", "ContentScale" to "Crop", "Typography" to "bodyLarge", "ColorScheme" to "onSurfaceVariant")) {
      assertTrue(mirrors.any { it.startsWith("- `$type` ") && constant in it }, "$type lists $constant")
    }
    // Members of a type the companion types otherwise (`Alignment.Vertical`), and the objects a sealed type nests.
    fun constants(type: String) = mirrors.single { it.startsWith("- `$type` ") }.substringAfter(": ").substringBefore(". Make: ").substringBefore(". Members: ").split(", ")
    for ((type, names) in mapOf(
      "Alignment" to listOf("Center", "CenterVertically", "CenterHorizontally", "Top", "Bottom", "Start", "End"),
      "PageSize" to listOf("Fill", "Fixed(pageSize: Dp)"),
      "TextFieldLineLimits" to listOf("Default", "SingleLine"),
      "Icons" to listOf("Default", "Filled"),
      "Shapes" to listOf("medium"),
      "LineHeightStyle" to listOf("Alignment.Center", "Trim.Both", "Mode.Fixed"),
    )) {
      assertTrue(constants(type).containsAll(names), "$type lists $names: ${constants(type)}")
    }
    for (plumbing in listOf("ExplicitNull", "ofCall", "spanProblems", "Host")) {
      assertFalse(mirrors.any { Regex("""\b$plumbing\b""").containsMatchIn(it.substringAfter(" — ", "")) }, "$plumbing is not for a screen")
    }
    // How to make one, and what a class of the screen's own implements.
    for ((type, form) in listOf("SelectableDates" to "isSelectableYear(year: Int): Boolean", "ColorPainter" to "ColorPainter(color: Color)", "PaddingValues" to "PaddingValues(all: Dp)")) {
      assertTrue(mirrors.any { it.startsWith("- `$type` ") && form in it }, "$type shows $form")
    }
    assertFalse(mirrors.any { "DefaultsCall" in it }, "a *Defaults value is made by its factory")
    // A member extension is called on its receiver, and two that differ only in it are two.
    val density = mirrors.single { it.startsWith("- `Density` ") }
    for (member in listOf("`Dp.toPx(): Float`", "`Dp.roundToPx(): Int`", "`Int.toDp(): Dp`", "`Float.toDp(): Dp`")) {
      assertTrue(member in density, "Density lists $member: $density")
    }
    // Nothing is said to be implementable that the host would not run.
    assertTrue("CubicBezierEasing" in mirrors.single { it.startsWith("- `Easing` ") }, "an Easing of the screen's own does not reach the host")
    assertTrue(mirrors.none { "may implement" in it })
    assertTrue(mirrors.any { "KeyframesSpec(config: KeyframesSpec.KeyframesSpecConfig<T>)" in it }, "a nested type is named with its owner")
    val states = files.getValue("docs/agent/core.md")
    assertFalse("component1" in states, "destructuring is not how a requester is made")
    assertTrue(mirrors.none { it.substringBefore(" — ").removeSuffix("`").run { endsWith("Wire") || endsWith("WireCheck") || endsWith("HapticCodes") } }, "wire types are not listed")
    assertTrue("- `dev.keliver.compose.ui.focus.FocusDirection`: `Next`, `Previous`" in states, "FocusDirection has its import and values")
    val host = files.getValue("docs/agent/core.md").lines().filter { it.startsWith("- `SnackbarHost(") }
    assertEquals(1, host.size, "$host")
    assertTrue("snackbar: @Composable (SnackbarData) -> Unit" in host.single(), host.single())
    val pickers = files.getValue("docs/agent/material3-pickers.md")
    assertTrue("UTC milliseconds" in pickers)
    assertTrue("(`import dev.keliver.compose.material3.rememberDatePickerState`)" in pickers, "a `remember…` function has its import, also from its state's package")
    // One name, one import: `TileMode` has a mirror, and that is the one `BlurEffect` and `Brush` take.
    val imports = files.getValue("docs/agent/values.md").lines().filter { it.startsWith("`import ") }
    assertTrue(imports.isNotEmpty() && imports.none { it.startsWith("`import dev.keliver.calls.") }, "$imports")
    val guide = files.getValue("docs/AGENT_GUIDE.md")
    for (said in listOf("nav.pop()", "showSnackbar(", "rememberCoroutineScope()", "UTC milliseconds", "foundation.lazy.grid.items", "`rememberSaveable` keeps `null`")) {
      assertTrue(said in guide, "the guide says $said")
    }
    assertTrue("`dev.keliver.coil3.…`" in guide && "`device/Main.kt`; `keliver-new-device-target.sh` writes it" in guide, "the guide says Coil's package and where the app starts")
    val core = files.getValue("docs/agent/core.md")
    for (grid in listOf("lazy.grid", "lazy.staggeredgrid")) {
      val pkg = "dev.keliver.compose.foundation.$grid"
      val widgets = core.substringAfter("## Widgets\n").substringAfter("### `import $pkg.*`").substringBefore("### `import ")
      assertTrue("`import $pkg.items`" in widgets, "the $grid widgets name their items import: $widgets")
    }
    // A default is shown without its packages, and none that is left is cut inside a package name.
    assertFalse(Regex("""= (?:[a-z_][A-Za-z0-9_]*\.){3}""") in core, "no default is spelled with its whole package")
  }

  @Test fun theGuideCarriesTheExampleAppAndItsTest() {
    val guide = llmsFiles(loadLlmsInput(File("llms.json"))).getValue("docs/AGENT_GUIDE.md")
    for (heading in listOf("Data over HTTP", "Instead of a ViewModel", "Not a JVM", "Your own icons", "An example app of plain screens", "Test a screen")) {
      assertTrue("### $heading\n" in guide, "the guide has: $heading")
    }
    assertTrue("fun ShopApp(state: ProductsState, onSignOut: () -> Unit)" in guide && "import kotlin.test.Test\n" in guide, "both files are embedded, the test with its imports")
    assertTrue("fun KeepCoveredScreens(" in guide && "import dev.keliver.nav.core.CoreKeliverNavFrame\n" in guide, "and the retention opt-in, with its imports")
    assertFalse("### An example app" in llmsFiles(input()).getValue("docs/AGENT_GUIDE.md"), "without an example the section is left out")
    val e = assertFailsWith<IllegalArgumentException> {
      llmsFiles(LlmsInput("D", "d", emptyList(), "", appExample = "import dev.keliver.compose.material3.Gone"))
    }
    assertTrue("dev.keliver.compose.material3.Gone" in e.message.orEmpty(), e.message)
  }

  @Test fun everyCoreWidgetAndModifierIsOnItsPage() {
    val input = loadLlmsInput(File("llms.json"))
    val core = input.groups.single { it.name == "core" }
    val page = llmsFiles(input).getValue("docs/agent/core.md")
    val names = core.editor!!.let { e -> listOf("widgets", "modifiers").flatMap { k -> (e.getValue(k) as kotlinx.serialization.json.JsonArray).map { it.jsonObject } } }
    assertTrue(names.size > 100, "core has well over a hundred declarations: ${names.size}")
    for (n in names) {
      val name = (n.getValue("name") as kotlinx.serialization.json.JsonPrimitive).content
      assertTrue("$name(" in page, "$name is missing from docs/agent/core.md")
    }
    assertNotNull(Regex("## Not supported").find(page), "core's stub messages are listed")
    assertTrue("@OptIn(ExperimentalLayoutApi::class)" in page, "FlowRow's opt-in is shown")
  }
}
