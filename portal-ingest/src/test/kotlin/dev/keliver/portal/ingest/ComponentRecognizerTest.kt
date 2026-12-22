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
package dev.keliver.portal.ingest

import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.PropKind
import dev.keliver.portal.collectContract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.document.toWidgetTree
import dev.keliver.portal.exportKotlin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** C1: signature-derived component specs + component-aware screen recognition. */
class ComponentRecognizerTest {

  private val menuRow = """
    import androidx.compose.runtime.Composable
    import dev.keliver.material.compose.ListItem

    @Composable
    fun MenuRow(
      title: String,
      subtitle: String,
      icon: String = "Star",
      count: Int = 0,
      highlighted: Boolean = false,
      onClick: () -> Unit,
    ) {
      ListItem(
        headline = title,
        supporting = subtitle,
        leadingIcon = icon,
        trailingIcon = "KeyboardArrowRight",
        onClick = onClick,
      )
    }
  """.trimIndent()

  private fun named(name: String, annotated: Boolean) = """
    import androidx.compose.material3.Text
    import androidx.compose.runtime.Composable

    ${if (annotated) "@KeliverAppComponent" else ""}
    @Composable
    fun $name(text: String, fontSize: Int = 14) {
      val size = fontSize + 1
      Text(text = text)
    }
  """.trimIndent()

  /** U83: an app's own `StyledText` is not the legacy widget of that name; a plain component of that name still collides. */
  @Test fun anAppComponentMayShareALegacyWidgetsNameButNotAReservedOne() {
    val legacyName = "StyledText"
    val plain = Recognizer.recognizeComponent("$legacyName.kt", named(legacyName, annotated = false))!!.spec
    assertEquals("name '$legacyName' collides with a reserved/primitive widget", plain.diagnostic)
    val app = Recognizer.recognizeComponent("$legacyName.kt", named(legacyName, annotated = true))!!.spec
    assertTrue(app.diagnostic?.contains("collides") != true, "an app component's name is its own: ${app.diagnostic}")
    assertEquals(listOf("text", "fontSize"), app.props.map { it.name }, "its signature is read: the author's arguments are known")
    assertEquals(14, app.defaults["fontSize"])
    val reserved = Recognizer.recognizeComponent("Repeat.kt", named("Repeat", annotated = true))!!.spec
    assertEquals("name 'Repeat' collides with a reserved/primitive widget", reserved.diagnostic, "the document's own names stay reserved")
  }

  private fun recipe(pkg: String = "legacy.recipes", size: Int = 14, bold: String = "FontWeight.Bold", comment: String = "") = """
    package $pkg

    import androidx.compose.runtime.Composable
    $comment
    @KeliverAppComponent
    @Composable
    fun StyledText(text: String, fontSize: Int = $size, bold: Boolean = false) {
      val w = when {
        bold -> $bold
        else -> FontWeight.Normal
      }
      Text(text = text, fontSize = fontSize.sp, fontWeight = w)
    }
  """.trimIndent()

  private fun fingerprint(source: String) = Recognizer.recognizeComponent("StyledText.kt", source)!!.spec.fingerprint

  /** U83: the fingerprint is the file's text without comments and whitespace, nothing else. */
  @Test fun aComponentsFingerprintIgnoresCommentsAndWhitespaceAndNothingElse() {
    val original = fingerprint(recipe())
    assertNotNull(original)
    assertEquals(64, original.length)
    // Comments (line, block, KDoc), blank lines, indentation and line endings: the same.
    assertEquals(original, fingerprint(recipe(comment = "// the author's note\n/* and a block */\n/** a doc */")))
    assertEquals(original, fingerprint(recipe().replace("\n", "\r\n")))
    assertEquals(original, fingerprint(recipe().replace("  ", "      ").replace("fun StyledText(", "fun   StyledText(  ")))
    // Anything else: not.
    assertTrue(original != fingerprint(recipe(size = 15)), "a changed font size default")
    assertTrue(original != fingerprint(recipe(bold = "FontWeight.W800")), "a changed branch of the body")
    assertTrue(original != fingerprint(recipe(pkg = "my.app")), "the same name in another package")
    assertTrue(original != fingerprint(recipe().replace("Text(text = text,", "Text(text = text.trim(),")), "a changed call")
    assertTrue(original != fingerprint(recipe().replace("FontWeight.Normal", "FontWeight.Medium")), "a changed else branch")
  }

  /** U83: a component that collides, or is opaque, carries its fingerprint too (the editor must not take its name for the recipe's). */
  @Test fun everySpecCarriesItsFingerprint() {
    assertNotNull(Recognizer.recognizeComponent("StyledText.kt", named("StyledText", annotated = false))!!.spec.fingerprint)
    assertNotNull(Recognizer.recognizeComponent("StyledText.kt", named("StyledText", annotated = true))!!.spec.fingerprint)
    assertNotNull(Recognizer.recognizeComponent("Repeat.kt", named("Repeat", annotated = true))!!.spec.fingerprint)
  }

  /**
   * U83: in a mixed app a legacy screen calls `StyledText` (the legacy widget) beside the annotated recipe of the same name: the
   * screen's call stays the legacy widget, the component is the app's, and neither takes the other's spec.
   */
  @Test fun aLegacyScreenCallingStyledTextBesideTheAnnotatedRecipeKeepsTheLegacyWidget() {
    val screen = """
      @Composable
      fun Home() {
        Column {
          StyledText(text = "Hello")
          Text(text = "Legacy")
        }
      }
    """.trimIndent()
    // With no component registry the call is the legacy widget `StyledText`, as before.
    val legacy = Recognizer.recognize("Home.kt", screen)!!
    val styled = (legacy.root.children[0] as DocNode.Widget)
    assertEquals("StyledText", styled.type)
    assertEquals(emptyList(), legacy.rawReasons)
    // The annotated recipe in the same project is a component of the same name, read from its own file.
    val component = Recognizer.recognizeComponent("StyledText.kt", recipe())!!.spec
    assertTrue(component.diagnostic?.contains("collides") != true, "the annotated recipe is the app's: ${component.diagnostic}")
    assertEquals(listOf("text", "fontSize", "bold"), component.props.map { it.name })
    // The legacy widget's own spec is unchanged by the component's existence.
    assertNotNull(dev.keliver.portal.widgetSpec("StyledText"))
    // The same screen with the registry that holds the component: the call is that component's, with its signature's props.
    val withComponent = Recognizer.recognize("Home.kt", screen, MapComponentRegistry(listOf(component)))!!
    assertEquals("StyledText", (withComponent.root.children[0] as DocNode.Widget).type)
    assertEquals(emptyList(), withComponent.rawReasons)
  }

  @Test fun signatureToSpecCoversAllScalarsEventsAndDefaults() {
    val rc = Recognizer.recognizeComponent("MenuRow.kt", menuRow)
    assertNotNull(rc)
    val s = rc.spec
    assertEquals("MenuRow", s.name)
    assertTrue(s.transparent, "body is pure grammar: ${s.diagnostic}")
    assertEquals(PropKind.Text, s.props.first { it.name == "title" }.kind)
    assertEquals(PropKind.Text, s.props.first { it.name == "icon" }.kind)
    assertEquals(PropKind.Int, s.props.first { it.name == "count" }.kind)
    assertEquals(PropKind.Bool, s.props.first { it.name == "highlighted" }.kind)
    assertEquals(listOf("onClick"), s.events.map { it.name })
    assertEquals(null, s.events.first().paramType) // () -> Unit
    // Defaults parsed; required params (title/subtitle/onClick) absent.
    assertEquals("Star", s.defaults["icon"])
    assertEquals(0, s.defaults["count"])
    assertEquals(false, s.defaults["highlighted"])
    assertTrue("title" !in s.defaults)
  }

  /** E10: an Int parameter named like a colour is a Color prop (a swatch in the editor), and still writes as Int. */
  @Test fun colourNamedIntParamsAreColourProps() {
    val rc = Recognizer.recognizeComponent(
      "Tag.kt",
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.StyledText

      @Composable
      fun Tag(label: String, tintArgb: Int = 0, borderColor: Int = -1, color: Int = 0, count: Int = 0, colorRole: Int = 0) {
        StyledText(text = label, colorArgb = tintArgb)
      }
      """.trimIndent(),
    )
    assertNotNull(rc)
    val kinds = rc.spec.props.associate { it.name to it.kind }
    assertEquals(PropKind.Color, kinds["tintArgb"])
    assertEquals(PropKind.Color, kinds["borderColor"])
    assertEquals(PropKind.Color, kinds["color"])
    assertEquals(PropKind.Int, kinds["count"])
    assertEquals(PropKind.Int, kinds["colorRole"]) // a role code, not a colour
    assertEquals("Int", rc.spec.paramTypes["tintArgb"])
  }

  @Test fun bodyBareParamsBecomeBindsAndActions() {
    val rc = Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!
    val body = rc.root!!
    // ListItem(headline = title -> Bind("title"), onClick = onClick -> Action("onClick"))
    val li = body // single root
    assertEquals(dev.keliver.portal.document.PropValue.Bind("title"), li.props["headline"])
    assertEquals(dev.keliver.portal.document.PropValue.Bind("subtitle"), li.props["supporting"])
    assertEquals(dev.keliver.portal.document.PropValue.Bind("icon"), li.props["leadingIcon"])
    assertEquals(dev.keliver.portal.document.PropValue.Action("onClick"), li.props["onClick"])
    // Literal stays literal.
    assertEquals(dev.keliver.portal.document.PropValue.Lit("s", s = "KeyboardArrowRight"), li.props["trailingIcon"])
  }

  @Test fun eventWithPayloadParam() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.TextField

      @Composable
      fun LabeledField(value: String, onChange: (String) -> Unit) {
        TextField(text = value, onValueChange = { onChange(it) })
      }
    """.trimIndent()
    val rc = Recognizer.recognizeComponent("LabeledField.kt", src)!!
    val s = rc.spec
    assertEquals("String", s.events.first { it.name == "onChange" }.paramType)
    // rc.root is a DocNode tree (PropValue), s.body is the WidgetNode projection.
    val tf = rc.root!!
    assertEquals(dev.keliver.portal.document.PropValue.Action("onChange", arg = "it"), tf.props["onValueChange"])
    assertEquals(dev.keliver.portal.Action("onChange", "it"), s.body!!.props["onValueChange"])
  }

  @Test fun nestedComponentRecognizes() {
    val registry = MapComponentRegistry(listOf(Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!.spec))
    val section = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column

      @Composable
      fun MenuSection(rowTitle: String, onRow: () -> Unit) {
        Column {
          MenuRow(title = rowTitle, subtitle = "sub", onClick = onRow)
        }
      }
    """.trimIndent()
    val rc = Recognizer.recognizeComponent("MenuSection.kt", section, registry)!!
    assertTrue(rc.spec.transparent, "nested component body is grammar: ${rc.spec.diagnostic}")
    assertTrue("MenuRow" in rc.spec.dependencies)
    val col = rc.root!!
    val nested = col.children.first() as DocNode.Widget
    assertEquals("MenuRow", nested.type)
    assertEquals(dev.keliver.portal.document.PropValue.Bind("rowTitle"), nested.props["title"])
    assertEquals(dev.keliver.portal.document.PropValue.Action("onRow"), nested.props["onClick"])
  }

  @Test fun unsupportedBodyMakesComponentOpaque() {
    val src = """
      import androidx.compose.runtime.Composable
      import androidx.compose.runtime.remember
      import dev.keliver.material.compose.StyledText

      @Composable
      fun Fancy(label: String) {
        val x = remember { computeSomething() }
        StyledText(text = label)
      }
    """.trimIndent()
    val s = Recognizer.recognizeComponent("Fancy.kt", src)!!.spec
    assertTrue(!s.transparent)
    assertEquals(null, s.body)
    assertNotNull(s.diagnostic)
    // Signature spec still present so it's insertable/prop-editable.
    assertEquals(PropKind.Text, s.props.first { it.name == "label" }.kind)
  }

  @Test fun composableLambdaBecomesSingleContentSlot() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column

      @Composable
      fun Wrapper(title: String, content: @Composable () -> Unit) {
        Column { content() }
      }
    """.trimIndent()
    val rc = Recognizer.recognizeComponent("Wrapper.kt", src)!!
    val s = rc.spec
    assertTrue(s.transparent, s.diagnostic)
    assertEquals(listOf("content"), s.slots.map { it.name })
    assertTrue(s.slots.single().required)
    val column = rc.root!!
    val slot = column.children.single() as DocNode.Widget
    assertEquals("Slot", slot.type)
    assertEquals(dev.keliver.portal.document.PropValue.Lit("s", s = "content"), slot.props["name"])
  }

  @Test fun multipleContentSlotsAreOpaqueWithDiagnostic() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column

      @Composable
      fun TwoSlots(
        header: @Composable () -> Unit,
        content: @Composable () -> Unit,
      ) {
        Column { header(); content() }
      }
    """.trimIndent()
    val s = Recognizer.recognizeComponent("TwoSlots.kt", src)!!.spec
    assertTrue(!s.transparent)
    assertEquals(listOf("header", "content"), s.slots.map { it.name })
    assertTrue(s.diagnostic!!.contains("multiple content slots"), s.diagnostic!!)
  }

  @Test fun contentSlotMustBeInvokedExactlyOnce() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.StyledText

      @Composable
      fun DropsContent(content: @Composable () -> Unit) {
        StyledText(text = "fixed")
      }
    """.trimIndent()
    val s = Recognizer.recognizeComponent("DropsContent.kt", src)!!.spec
    assertTrue(!s.transparent)
    assertTrue(s.diagnostic!!.contains("exactly once"), s.diagnostic!!)
  }

  @Test fun optionalContentSlotIsOpaqueRatherThanChangingDefaultSemantics() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column

      @Composable
      fun OptionalWrapper(content: @Composable () -> Unit = { Column {} }) {
        Column { content() }
      }
    """.trimIndent()
    val s = Recognizer.recognizeComponent("OptionalWrapper.kt", src)!!.spec
    assertTrue(!s.transparent)
    assertTrue(s.slots.isEmpty())
    assertTrue(s.diagnostic!!.contains("optional content slots"), s.diagnostic!!)
  }

  @Test fun wrapperlessContentSlotIsOpaqueRatherThanAddingPreviewLayout() {
    val src = """
      import androidx.compose.runtime.Composable

      @Composable
      fun PassThrough(content: @Composable () -> Unit) {
        content()
      }
    """.trimIndent()
    val s = Recognizer.recognizeComponent("PassThrough.kt", src)!!.spec
    assertTrue(!s.transparent)
    assertTrue(s.diagnostic!!.contains("nested inside a grammar container"), s.diagnostic!!)
  }

  private val screenUsingMenuRow = """
    import androidx.compose.runtime.Composable
    import dev.keliver.layout.compose.Column

    @Composable
    fun MenuScreen(b: MenuScreenBindings) {
      Column {
        MenuRow(title = b.name, subtitle = "Account", onClick = { b.open("PROFILE") })
      }
    }

    interface MenuScreenBindings {
      val name: String
      fun open(value: String)
    }
  """.trimIndent()

  @Test fun screenUsingKnownComponentIngestsZeroRawCode() {
    val registry = MapComponentRegistry(listOf(Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!.spec))
    val rc = Recognizer.recognize("MenuScreen.kt", screenUsingMenuRow, registry)!!
    val col = rc.root
    val menu = col.children.first() as DocNode.Widget
    assertEquals("MenuRow", menu.type)
    assertTrue(!containsRaw(rc.root), "no RawCode with the registry")
    assertEquals(dev.keliver.portal.document.PropValue.Bind("name"), menu.props["title"])
    assertEquals(dev.keliver.portal.document.PropValue.Action("open", arg = "\"PROFILE\""), menu.props["onClick"])
  }

  @Test fun sameScreenWithoutRegistryIsRawCode() {
    val rc = Recognizer.recognize("MenuScreen.kt", screenUsingMenuRow)!! // Empty registry
    assertTrue(containsRaw(rc.root), "MenuRow call should be RawCode without the registry")
  }

  @Test fun screenContractTypesComponentInstanceBinds() {
    val registry = MapComponentRegistry(listOf(Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!.spec))
    val rc = Recognizer.recognize("MenuScreen.kt", screenUsingMenuRow, registry)!!
    val tree = UiDocument("m", rc.root, rc.contract, 0, 0).toWidgetTree()
    val contract = collectContract(LegacyCatalog, tree, registry)
    assertEquals(PropKind.Text, contract.fields["name"]) // title: String -> Text
    assertTrue("open" in contract.actions)
  }

  @Test fun screenWithComponentRoundTripsThroughExport() {
    val registry = MapComponentRegistry(listOf(Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!.spec))
    val rc = Recognizer.recognize("MenuScreen.kt", screenUsingMenuRow, registry)!!
    val tree = UiDocument("m", rc.root, rc.contract, 0, 0).toWidgetTree()
    val exported = exportKotlin(tree, functionName = "MenuScreen", components = registry)
    assertTrue("MenuRow(" in exported, exported)
    assertTrue("title = b.name," in exported, exported)
    assertTrue("""onClick = { b.open("PROFILE") },""" in exported, exported)
    // Re-recognize the exported screen → same component instance, still 0 RawCode.
    val rc2 = Recognizer.recognize("MenuScreen.kt", exported, registry)!!
    assertTrue(!containsRaw(rc2.root))
    val menu2 = rc2.root.children.first() as DocNode.Widget
    assertEquals("MenuRow", menu2.type)
    assertEquals(dev.keliver.portal.document.PropValue.Bind("name"), menu2.props["title"])
  }

  @Test fun slottedComponentInstanceRecognizesAndRoundTripsChildren() {
    val sectionCard = Recognizer.recognizeComponent(
      "SectionCard.kt",
      """
        import androidx.compose.runtime.Composable
        import dev.keliver.material.compose.StyledBox

        @Composable
        fun SectionCard(label: String, content: @Composable () -> Unit) {
          StyledBox(fillWidth = true, cornerRadiusDp = 16) { content() }
        }
      """.trimIndent(),
    )!!.spec
    val registry = MapComponentRegistry(
      listOf(
        Recognizer.recognizeComponent("MenuRow.kt", menuRow)!!.spec,
        sectionCard,
      ),
    )
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column

      @Composable
      fun ProfileScreen(b: ProfileScreenBindings) {
        Column {
          SectionCard(label = "ACCOUNT") {
            MenuRow(title = "Profile", subtitle = b.name, onClick = { b.open("PROFILE") })
          }
        }
      }

      interface ProfileScreenBindings {
        val name: String
        fun open(value: String)
      }
    """.trimIndent()
    val rc = Recognizer.recognize("ProfileScreen.kt", src, registry)!!
    assertTrue(!containsRaw(rc.root))
    val card = rc.root.children.single() as DocNode.Widget
    assertEquals("SectionCard", card.type)
    assertEquals(1, card.children.size)
    assertEquals("MenuRow", (card.children.single() as DocNode.Widget).type)

    val tree = UiDocument("p", rc.root, rc.contract, 0, 0).toWidgetTree()
    val exported = exportKotlin(tree, "ProfileScreen", registry)
    assertTrue("SectionCard(" in exported, exported)
    assertTrue(") {\n      MenuRow(" in exported, exported)
    val reread = Recognizer.recognize("ProfileScreen.kt", exported, registry)!!
    assertTrue(!containsRaw(reread.root), exported)
    assertEquals(1, (reread.root.children.single() as DocNode.Widget).children.size)
  }

  @Test fun requiredEmptySlotStillExportsTrailingLambda() {
    val wrapper = Recognizer.recognizeComponent(
      "Wrapper.kt",
      """
        import androidx.compose.runtime.Composable
        import dev.keliver.layout.compose.Column
        @Composable fun Wrapper(content: @Composable () -> Unit) { Column { content() } }
      """.trimIndent(),
    )!!.spec
    val registry = MapComponentRegistry(listOf(wrapper))
    val exported = exportKotlin(
      dev.keliver.portal.WidgetNode("Wrapper"),
      functionName = "EmptyScreen",
      components = registry,
    )
    assertTrue("Wrapper {\n  }" in exported, exported)
    assertTrue(!containsRaw(Recognizer.recognize("EmptyScreen.kt", exported, registry)!!.root), exported)
  }

  private fun containsRaw(n: DocNode): Boolean = when (n) {
    is DocNode.RawCode -> true
    is DocNode.Widget -> n.children.any { containsRaw(it) }
  }
}
