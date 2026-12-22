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
@file:OptIn(ExperimentalRecipeExpansions::class)

package dev.keliver.portal.compose.render

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-30 follow-up (owner decision 8): an app component's instance is drawn by expanding the component's body with the
 * instance's arguments, tagged with the instance; what cannot be expanded is a labelled placeholder.
 */
class CanvasComponentTest {
  private val box = "dev.keliver.compose.foundation.layout.Box#1"
  private val column = "dev.keliver.compose.foundation.layout.Column#4"
  private val text = "dev.keliver.compose.material3.Text#7"

  private fun lit(s: String) = PropValue.Lit("s", s = s)

  private fun w(h: Long, type: String, props: Map<String, PropValue> = emptyMap(), children: List<DocNode> = emptyList()) =
    DocNode.Widget(Handle(h), type, props, emptyMap(), children)

  private fun text(h: Long, value: PropValue) = w(h, text, mapOf("text" to value))

  private fun instance(h: Long, name: String, vararg args: Pair<String, PropValue>, children: List<DocNode> = emptyList()) =
    w(h, name, args.toMap(), children)

  /** `Badge(label)`: a Box around a Text reading the parameter. */
  private val badge = TestComponent(
    name = "Badge",
    body = w(-10, box, children = listOf(text(-11, PropValue.Bind("label")))),
    params = setOf("label"),
    defaults = mapOf("label" to "Default"),
  )

  /** `Card(title)`: a Column holding a Badge that reads the Card's parameter (a nested component). */
  private val card = TestComponent(
    name = "Card",
    body = w(-20, column, children = listOf(instance(-21, "Badge", "label" to PropValue.Bind("title")))),
    params = setOf("title"),
  )

  private val components = listOf(badge, card).associateBy { it.name }

  private fun env(problems: MutableList<String> = mutableListOf(), tags: Boolean = false, extra: List<CanvasComponent> = emptyList()): CanvasEnv {
    val all = components + extra.associateBy { it.name }
    return testEnv(problem = { problems += it }, tagNodes = tags, component = { all[it] })
  }

  private fun wire(root: DocNode, env: CanvasEnv): String {
    val g = GuestWire { ComposeCanvas(root, env) }
    return g.take().also { g.cancel() }
  }

  private fun badgeInline(label: String) = w(-1, box, children = listOf(text(-2, lit(label))))

  private fun tagCount(wire: String, handle: Long) = Regex(Regex.escape("$EDITOR_NODE_TAG$handle") + "(?![0-9])").findAll(wire).count()

  @Test fun anInstanceDrawsWhatItsBodyDrawsWithTheArgument() {
    val problems = mutableListOf<String>()
    val actual = wire(w(1, column, children = listOf(instance(100, "Badge", "label" to lit("Hi")))), env(problems))
    val expected = wire(w(1, column, children = listOf(badgeInline("Hi"))), env())
    assertEquals(expected, actual)
    assertEquals(emptyList(), problems)
  }

  @Test fun aComponentUsedTwiceDrawsEachWithItsOwnArgument() {
    val screen = w(1, column, children = listOf(instance(100, "Badge", "label" to lit("A")), instance(101, "Badge", "label" to lit("B"))))
    val expected = w(1, column, children = listOf(badgeInline("A"), badgeInline("B")))
    assertEquals(wire(expected, env()), wire(screen, env()))
  }

  @Test fun anArgumentThatIsABindingReadsTheCallersValue() {
    val screen = w(1, column, children = listOf(instance(100, "Badge", "label" to PropValue.Bind("subtitle"))))
    val bound = testEnv(bind = { if (it == "subtitle") "From screen" else null }, component = { components[it] })
    assertEquals(wire(w(1, column, children = listOf(badgeInline("From screen"))), env()), wire(screen, bound))
  }

  @Test fun anOmittedArgumentTakesTheSignaturesDefault() {
    val screen = w(1, column, children = listOf(instance(100, "Badge")))
    assertEquals(wire(w(1, column, children = listOf(badgeInline("Default"))), env()), wire(screen, env()))
  }

  @Test fun aNestedComponentGetsTheOuterInstancesArgument() {
    val screen = w(1, column, children = listOf(instance(100, "Card", "title" to lit("Deep"))))
    val expected = w(1, column, children = listOf(w(-20, column, children = listOf(badgeInline("Deep")))))
    assertEquals(wire(expected, env()), wire(screen, env()))
  }

  @Test fun everyDrawnWidgetOfAnInstanceCarriesTheInstancesTag() {
    val screen = w(1, column, children = listOf(instance(100, "Card", "title" to lit("Deep")), instance(101, "Badge", "label" to lit("B"))))
    val text = wire(screen, env(tags = true))
    // Card: its Column, the nested Badge's Box and Text carry the OUTER instance (100); the Badge instance 101 has two.
    assertEquals(3, tagCount(text, 100))
    assertEquals(2, tagCount(text, 101))
    for (inner in listOf(-10L, -11L, -20L, -21L)) assertEquals(0, tagCount(text, inner), "the body's own node $inner is not a selection target")
    assertEquals(1, tagCount(text, 1), "the screen's own Column keeps its own tag")
  }

  @Test fun theInstancesContentFillsTheComponentsSlotWithItsOwnTags() {
    val frame = TestComponent(
      name = "Frame",
      body = w(-30, box, children = listOf(w(-31, "Slot", mapOf("name" to lit("content"))))),
      slots = setOf("content"),
    )
    val screen = w(1, column, children = listOf(instance(100, "Frame", children = listOf(text(7, lit("Inside"))))))
    val text = wire(screen, env(tags = true, extra = listOf(frame)))
    assertEquals(1, tagCount(text, 100), "the Box is the instance's")
    assertEquals(1, tagCount(text, 7), "the slotted Text keeps its own handle: a click selects it, not the instance")
    assertEquals(wire(w(1, column, children = listOf(w(-1, box, children = listOf(text(-2, lit("Inside")))))), env()), wire(screen, env(extra = listOf(frame))))
  }

  @Test fun aComponentWithNoBodyIsAPlaceholderAtTheInstanceWithItsReason() {
    val opaque = TestComponent(name = "Opaque", body = null, reason = "body contains code outside the portal grammar (opaque)")
    val problems = mutableListOf<String>()
    val text = wire(w(1, column, children = listOf(instance(100, "Opaque"))), env(problems, tags = true, extra = listOf(opaque)))
    assertTrue("▢ Opaque: body contains code outside the portal grammar (opaque)" in text, "the box says what it is")
    assertEquals(2, tagCount(text, 100), "its box and its label are the instance")
    assertEquals(listOf("Opaque is an app component drawn as a placeholder: body contains code outside the portal grammar (opaque)"), problems)
  }

  @Test fun aComponentThatContainsItselfIsAPlaceholderNotALoop() {
    val loop = TestComponent(name = "Loop", body = w(-40, column, children = listOf(instance(-41, "Loop"))))
    val problems = mutableListOf<String>()
    val text = wire(w(1, column, children = listOf(instance(100, "Loop"))), env(problems, extra = listOf(loop)))
    assertTrue("▢ Loop: a component that contains itself" in text)
    assertEquals(1, problems.size)
  }

  @Test fun twoComponentsThatContainEachOtherAreAPlaceholderAtTheSecondUseNotALoop() {
    val a = TestComponent(name = "Ping", body = w(-60, column, children = listOf(instance(-61, "Pong"))))
    val b = TestComponent(name = "Pong", body = w(-70, box, children = listOf(instance(-71, "Ping"))))
    val problems = mutableListOf<String>()
    val text = wire(w(1, column, children = listOf(instance(100, "Ping"))), env(problems, tags = true, extra = listOf(a, b)))
    // Ping's Column and Pong's Box are drawn; Ping again (inside Pong) is the placeholder, named and reported once.
    assertTrue("▢ Ping: a component that contains itself" in text, text)
    assertEquals(listOf("Ping is an app component drawn as a placeholder: a component that contains itself"), problems)
    assertEquals(4, tagCount(text, 100), "Ping's Column, Pong's Box, the placeholder's box and label: all the screen's instance")
    for (inner in listOf(-60L, -61L, -70L, -71L)) assertEquals(0, tagCount(text, inner))
  }

  @Test fun aComponentWithSeveralSlotsFillsEachFromTheInstancesMatchingContent() {
    val two = TestComponent(
      name = "TwoSlots",
      body = w(
        -80,
        column,
        children = listOf(
          w(-81, box, children = listOf(w(-82, "Slot", mapOf("name" to lit("header"))))),
          w(-83, box, children = listOf(w(-84, "Slot", mapOf("name" to lit("footer"))))),
        ),
      ),
      slots = setOf("header", "footer"),
    )
    val screen = w(
      1,
      column,
      children = listOf(
        instance(
          100,
          "TwoSlots",
          children = listOf(
            w(101, "slot:header", children = listOf(text(7, lit("Top")))),
            w(102, "slot:footer", children = listOf(text(8, lit("Bottom")))),
          ),
        ),
      ),
    )
    val problems = mutableListOf<String>()
    val actual = wire(screen, env(problems, extra = listOf(two)))
    val expected = w(1, column, children = listOf(w(-80, column, children = listOf(w(-81, box, children = listOf(text(-1, lit("Top")))), w(-83, box, children = listOf(text(-2, lit("Bottom"))))))))
    assertEquals(wire(expected, env()), actual)
    assertEquals(emptyList(), problems, "no `Slot is not a widget of the generated catalog`")
  }

  private val padded = mapOf(
    "0:padding#2" to PropValue.Lit("b", b = true),
    "0:padding#2.horizontal" to PropValue.Lit("c", s = "20"),
    "0:padding#2.vertical" to PropValue.Lit("c", s = "20"),
  )

  private fun withModifiers(node: DocNode.Widget, modifiers: Map<String, PropValue>) = node.copy(modifiers = modifiers)

  @Test fun anExpandedInstancesModifiersWrapTheExpansionInABox() {
    val screen = w(1, column, children = listOf(withModifiers(instance(100, "Badge", "label" to lit("Hi")), padded)))
    val problems = mutableListOf<String>()
    val actual = wire(screen, env(problems))
    val wrapper = DocNode.Widget(Handle(-9), box, emptyMap(), padded, listOf(badgeInline("Hi")))
    assertEquals(wire(w(1, column, children = listOf(wrapper)), env()), actual, "the padding is the instance's, around what the body draws")
    assertTrue(actual != wire(w(1, column, children = listOf(badgeInline("Hi"))), env()), "and it changes what is drawn")
    assertEquals(emptyList(), problems)
  }

  private val row = "dev.keliver.compose.foundation.layout.Row#3"

  private fun scoped(key: String, vararg args: Pair<String, PropValue>): Map<String, PropValue> =
    mapOf("0:$key" to PropValue.Lit("b", b = true)) + args.associate { (n, v) -> "0:$key.$n" to v }

  /** Re-review: the instance's own modifiers read the CALLER's scopes, so a Row's `weight` reaches an instance in it. */
  @Test fun anInstanceInARowDrawsWithItsWeight() {
    val weight = scoped("weight#12", "weight" to PropValue.Lit("d", d = 1.0))
    val problems = mutableListOf<String>()
    val screen = w(1, row, children = listOf(withModifiers(instance(100, "Badge", "label" to lit("Hi")), weight)))
    val actual = wire(screen, env(problems))
    val wrapper = DocNode.Widget(Handle(-9), box, emptyMap(), weight, listOf(badgeInline("Hi")))
    assertEquals(wire(w(1, row, children = listOf(wrapper)), env()), actual)
    assertEquals(emptyList(), problems, "the RowScope reached the modifier")
    assertTrue(actual != wire(w(1, row, children = listOf(badgeInline("Hi"))), env()), "the weight is drawn")
  }

  @Test fun anInstanceInAColumnDrawsWithItsAlign() {
    val align = scoped("align#15", "alignment" to PropValue.Lit("c", s = "1"))
    val problems = mutableListOf<String>()
    val screen = w(1, column, children = listOf(withModifiers(instance(100, "Badge", "label" to lit("Hi")), align)))
    val actual = wire(screen, env(problems))
    val wrapper = DocNode.Widget(Handle(-9), box, emptyMap(), align, listOf(badgeInline("Hi")))
    assertEquals(wire(w(1, column, children = listOf(wrapper)), env()), actual)
    assertEquals(emptyList(), problems)
    assertTrue(actual != wire(w(1, column, children = listOf(badgeInline("Hi"))), env()), "the align is drawn")
  }

  private val forwards = "portal.forwardsModifier" to PropValue.Lit("b", b = true)

  /** MS4-30: a body that forwards `modifier` to one widget: the instance's modifiers go on THAT widget, no wrapper Box. */
  @Test fun aForwardedModifierGoesOnTheBodysWidgetNotAWrapper() {
    val chip = TestComponent(name = "Chip", body = w(-90, box, mapOf(forwards)), params = emptySet())
    val screen = w(1, column, children = listOf(withModifiers(instance(100, "Chip"), padded)))
    val problems = mutableListOf<String>()
    val actual = wire(screen, env(problems, extra = listOf(chip)))
    val direct = DocNode.Widget(Handle(-9), box, emptyMap(), padded)
    assertEquals(wire(w(1, column, children = listOf(direct)), env()), actual)
    assertTrue(actual != wire(w(1, column, children = listOf(w(-9, box))), env()), "the padding is drawn")
    assertEquals(emptyList(), problems)
  }

  @Test fun theBodysOwnChainFollowsTheInstancesModifiers() {
    val own = mapOf(
      "0:padding#2" to PropValue.Lit("b", b = true),
      "0:padding#2.horizontal" to PropValue.Lit("c", s = "4"),
      "0:padding#2.vertical" to PropValue.Lit("c", s = "4"),
    )
    val chip = TestComponent(name = "Chip", body = DocNode.Widget(Handle(-90), box, mapOf(forwards), own))
    val screen = w(1, column, children = listOf(withModifiers(instance(100, "Chip"), padded)))
    val both = padded + own.mapKeys { (k, _) -> k.replaceFirst("0:", "1:") }
    val expected = w(1, column, children = listOf(DocNode.Widget(Handle(-9), box, emptyMap(), both)))
    assertEquals(wire(expected, env()), wire(screen, env(extra = listOf(chip))))
  }

  @Test fun aForwardedModifierStillReadsTheCallersScope() {
    val weight = scoped("weight#12", "weight" to PropValue.Lit("d", d = 1.0))
    val chip = TestComponent(name = "Chip", body = w(-90, box, mapOf(forwards)))
    val problems = mutableListOf<String>()
    val actual = wire(w(1, row, children = listOf(withModifiers(instance(100, "Chip"), weight))), env(problems, extra = listOf(chip)))
    assertEquals(wire(w(1, row, children = listOf(DocNode.Widget(Handle(-9), box, emptyMap(), weight))), env()), actual)
    assertEquals(emptyList(), problems, "the RowScope reached the instance's modifier")
  }

  /** MS4-30: a Compose-typed parameter holds its wire JSON (the instance's literal, or the signature's default); a bound argument decodes it. */
  @Test fun aColorArgumentIsDecodedWhereTheBodyBindsIt() {
    val tint = TestComponent(
      name = "Tint",
      body = w(-91, text, mapOf("text" to lit("Hi"), "color" to PropValue.Bind("color"))),
      params = setOf("color"),
      defaults = mapOf("color" to "4278190335"),
    )
    val problems = mutableListOf<String>()
    fun drawn(vararg args: Pair<String, PropValue>) = wire(w(1, column, children = listOf(instance(100, "Tint", *args))), env(problems, extra = listOf(tint)))
    fun inline(color: String) = wire(w(1, column, children = listOf(w(-9, text, mapOf("text" to lit("Hi"), "color" to PropValue.Lit("c", s = color))))), env())
    assertEquals(inline("4280229663"), drawn("color" to PropValue.Lit("c", s = "4280229663")))
    assertEquals(inline("4278190335"), drawn(), "a color left out takes the signature's default")
    assertTrue(inline("4280229663") != inline("4278190335"))
    assertEquals(emptyList(), problems)
  }

  /** A `Shape` parameter holds its wire JSON too: a bound `clip(shape)` decodes the instance's literal, or the signature's default. */
  @Test fun aShapeArgumentIsDecodedWhereTheBodyBindsIt() {
    val round = "{\"rr\":[\"50%\",\"50%\",\"50%\",\"50%\"]}"
    val square = "{\"rr\":[\"0%\",\"0%\",\"0%\",\"0%\"]}"
    fun clipped(shape: PropValue) = mapOf("0:clip#24" to PropValue.Lit("b", b = true), "0:clip#24.shape" to shape)
    val clip = TestComponent(
      name = "Clip",
      body = DocNode.Widget(Handle(-92), box, emptyMap(), clipped(PropValue.Bind("shape"))),
      params = setOf("shape"),
      defaults = mapOf("shape" to square),
    )
    val problems = mutableListOf<String>()
    fun drawn(vararg args: Pair<String, PropValue>) = wire(w(1, column, children = listOf(instance(100, "Clip", *args))), env(problems, extra = listOf(clip)))
    fun inline(shape: String) = wire(w(1, column, children = listOf(DocNode.Widget(Handle(-9), box, emptyMap(), clipped(PropValue.Lit("c", s = shape))))), env())
    assertEquals(inline(round), drawn("shape" to PropValue.Lit("c", s = round)))
    assertEquals(inline(square), drawn(), "a shape left out takes the signature's default")
    assertTrue(inline(round) != inline(square))
    assertEquals(emptyList(), problems)
  }

  @Test fun aPlaceholdersBoxCarriesTheInstancesModifiersFirst() {
    val opaque = TestComponent(name = "Opaque", body = null, reason = "opaque")
    val plain = wire(w(1, column, children = listOf(instance(100, "Opaque"))), env(extra = listOf(opaque)))
    val sized = wire(w(1, column, children = listOf(withModifiers(instance(100, "Opaque"), padded))), env(extra = listOf(opaque)))
    assertTrue(plain != sized, "the instance's padding changes the placeholder box")
    assertTrue("▢ Opaque: opaque" in sized)
  }

  @Test fun anInstanceModifierThatIsNotAComposeOneIsReportedNotSilentlyDropped() {
    val problems = mutableListOf<String>()
    val legacy = withModifiers(instance(100, "Badge", "label" to lit("Hi")), mapOf("Padding.allDp" to PropValue.Lit("i", i = 8)))
    wire(w(1, column, children = listOf(legacy)), env(problems))
    assertEquals(listOf("Badge: the instance's modifier `Padding` is not a Compose modifier; it is not drawn"), problems)
  }

  @Test fun aNameThatIsNoComponentIsStillAMissingWidget() {
    val problems = mutableListOf<String>()
    wire(w(1, column, children = listOf(instance(100, "Unknown"))), env(problems))
    assertEquals(listOf("Unknown is not a widget of the generated catalog"), problems)
    assertFalse(problems.any { "placeholder" in it })
  }

  /** U83 (c): a component the canvas cannot draw shows its name and its text arguments in reading order, from literals and bindings. */
  @Test fun aPlaceholderShowsTheInstancesTextArgumentsInReadingOrder() {
    val opaque = TestComponent(name = "Opaque", body = null, params = setOf("title", "size", "subtitle"), reason = "its body is the host's")
    val call = instance(
      100,
      "Opaque",
      "title" to lit("Inventory"),
      "size" to PropValue.Lit("c", s = "\"28sp\""),
      "subtitle" to PropValue.Bind("summary"),
    )
    val problems = mutableListOf<String>()
    val text = wire(
      w(1, column, children = listOf(call)),
      testEnv(bind = { if (it == "summary") "12 items" else null }, problem = { problems += it }, component = { if (it == "Opaque") opaque else null }),
    )
    assertTrue("▢ Opaque “Inventory” “12 items”: its body is the host's" in text, text)
    assertFalse("28sp" in text, "a Compose value is not text")
  }

  private fun styledText(vararg args: Pair<String, PropValue>) = TestComponent(
    name = "StyledText",
    body = null,
    params = setOf("text", "fontSize", "bold", "colorArgb", "align", "maxLines", "overflow", "italic", "underline", "strikethrough", "weight", "colorRole", "lineHeightSp", "letterSpacingX100"),
    defaults = mapOf("fontSize" to 14, "bold" to false, "weight" to 0),
    reason = "its body is the host's",
    expand = RecipeExpansions.unguarded("StyledText"),
  ).let { it to instance(100, "StyledText", *args) }

  private fun styled(vararg args: Pair<String, PropValue>, problems: MutableList<String> = mutableListOf()): String {
    val (component, call) = styledText(*args)
    return wire(w(1, column, children = listOf(call)), env(problems, extra = listOf(component)))
  }

  /** What the recipe's body `Text(text = text, fontSize = fontSize.sp, fontWeight = ...)` sends, written out by hand. */
  private fun textNode(vararg more: Pair<String, PropValue>) = w(
    -1,
    text,
    mapOf(
      "text" to lit("a"),
      "fontSize" to PropValue.Lit("c", s = "\"14sp\""),
      "fontWeight" to PropValue.Lit("c", s = "400"),
      "fontStyle" to PropValue.Lit("c", s = "0"),
      "textAlign" to PropValue.Lit("c", s = "5"),
      "overflow" to PropValue.Lit("c", s = "1"),
    ) + more.toMap(),
  )

  @Test fun styledTextDrawsItsTextSizeAndWeightNotAPlaceholder() {
    val problems = mutableListOf<String>()
    val plain = styled("text" to lit("a"), problems = problems)
    assertEquals(emptyList(), problems, "nothing is reported: the recipe is drawn")
    assertFalse("▢" in plain)
    assertEquals(wire(w(1, column, children = listOf(textNode())), env()), plain, "the defaults: 14sp, regular")
    val big = styled("text" to lit("a"), "fontSize" to PropValue.Lit("i", i = 28), "bold" to PropValue.Lit("b", b = true))
    assertEquals(
      wire(w(1, column, children = listOf(textNode("fontSize" to PropValue.Lit("c", s = "\"28sp\""), "fontWeight" to PropValue.Lit("c", s = "700")))), env()),
      big,
      "size 28, bold",
    )
    assertTrue(plain != big, "a changed size or weight changes the wire")
    assertTrue(plain != styled("text" to lit("b")), "a changed text changes the wire")
    val weighted = styled("text" to lit("a"), "weight" to PropValue.Lit("i", i = 600), "bold" to PropValue.Lit("b", b = true))
    assertEquals(wire(w(1, column, children = listOf(textNode("fontWeight" to PropValue.Lit("c", s = "600")))), env()), weighted, "weight wins over bold")
  }

  @Test fun styledTextTakesItsTextFromABindingAndItsColourFromARole() {
    val (component, call) = styledText("text" to PropValue.Bind("summary"), "colorRole" to PropValue.Lit("i", i = 6), "maxLines" to PropValue.Lit("i", i = 2))
    val actual = wire(
      w(1, column, children = listOf(call)),
      testEnv(bind = { if (it == "summary") "12 items" else null }, component = { if (it == "StyledText") component else null }),
    )
    val expected = wire(
      w(
        1,
        column,
        children = listOf(
          textNode(
            "text" to lit("12 items"),
            "color" to PropValue.Lit("c", s = "{\"ref\":\"colorScheme.onSurfaceVariant\"}"),
            "maxLines" to PropValue.Lit("i", i = 2),
          ),
        ),
      ),
      env(),
    )
    assertEquals(expected, actual)
  }

  @Test fun aComponentWithABodyIsNotExpandedByItsExpand() {
    val badgeWithExpand = TestComponent(name = "Badge", body = badge.body, params = badge.params, expand = { error("a body wins") })
    val actual = wire(w(1, column, children = listOf(instance(100, "Badge", "label" to lit("Hi")))), env(extra = listOf(badgeWithExpand)))
    assertEquals(wire(w(1, column, children = listOf(badgeInline("Hi"))), env()), actual)
  }

  private val styledTextTypes = mapOf(
    "text" to "String", "modifier" to "Modifier", "fontSize" to "Int", "bold" to "Boolean", "colorArgb" to "Int", "align" to "Int",
    "maxLines" to "Int", "overflow" to "Int", "lineHeightSp" to "Int", "letterSpacingX100" to "Int", "italic" to "Boolean",
    "underline" to "Boolean", "strikethrough" to "Boolean", "weight" to "Int", "colorRole" to "Int",
  )

  /** U83: only the recipe itself (package, exact parameter types, known fingerprint) is expanded; anything else is the box that says "edited". */
  @Test fun onlyTheKnownRecipeIsExpanded() {
    val f = RecipeExpansions.STYLED_TEXT_FINGERPRINT
    val ok = RecipeExpansions.resolve("StyledText", "legacy.recipes", styledTextTypes, f, "d")
    assertTrue(ok.expand != null, "the recipe: expanded")
    val refused = listOf(
      RecipeExpansions.resolve("StyledText", "legacy.recipes", styledTextTypes, "0".repeat(64), "d"), // edited: another fingerprint
      RecipeExpansions.resolve("StyledText", "legacy.recipes", styledTextTypes, null, "d"), // no fingerprint
      RecipeExpansions.resolve("StyledText", "my.app", styledTextTypes, f, "d"), // the same name in another package
      RecipeExpansions.resolve("StyledText", null, styledTextTypes, f, "d"),
      RecipeExpansions.resolve("StyledText", "legacy.recipes", styledTextTypes + ("fontSize" to "Long"), f, "d"), // another type
      RecipeExpansions.resolve("StyledText", "legacy.recipes", styledTextTypes - "weight", f, "d"), // another signature
    )
    for (r in refused) {
      assertEquals(null, r.expand)
      assertEquals("edited: the editor cannot draw it yet", r.reason)
    }
    val other = RecipeExpansions.resolve("Badge", "legacy.recipes", styledTextTypes, f, "its body is the host's")
    assertEquals(null, other.expand, "no other name is a recipe")
    assertEquals("its body is the host's", other.reason, "its own reason stands")
  }

  @Test fun aColourRoleAboveNineIsUnspecifiedAsTheRecipeHasItAndLetterSpacingIsFixedDecimals() {
    // The recipe: `colorRole > 0 -> colorForRole(role)` (Unspecified above 9), so `colorArgb` is not consulted.
    val above = styled("text" to lit("a"), "colorRole" to PropValue.Lit("i", i = 10), "colorArgb" to PropValue.Lit("i", i = -16711936))
    assertEquals(wire(w(1, column, children = listOf(textNode())), env()), above)
    val argb = styled("text" to lit("a"), "colorArgb" to PropValue.Lit("i", i = -16711936))
    assertEquals(wire(w(1, column, children = listOf(textNode("color" to PropValue.Lit("c", s = "4278255360")))), env()), argb, "role 0 reads colorArgb")
    for ((hundredths, shown) in listOf(150 to "1.5", -25 to "-0.25", 300 to "3", 5 to "0.05", -100 to "-1", 1234 to "12.34")) {
      val s = styled("text" to lit("a"), "letterSpacingX100" to PropValue.Lit("i", i = hundredths))
      assertEquals(wire(w(1, column, children = listOf(textNode("letterSpacing" to PropValue.Lit("c", s = "\"${shown}sp\"")))), env()), s, "$hundredths")
    }
  }

  /** U83: the box names at most three text arguments, each cut at 40 characters with its line breaks flattened. */
  @Test fun theFallbackBoxCapsWhatItShowsOfTheCallsText() {
    val opaque = TestComponent(name = "Opaque", body = null, params = setOf("a", "b", "c", "d"), reason = "r")
    val long = "x".repeat(60)
    val call = instance(100, "Opaque", "a" to lit("one\ntwo\r\nthree"), "b" to lit(long), "c" to lit("third"), "d" to lit("fourth"))
    val text = wire(w(1, column, children = listOf(call)), testEnv(component = { if (it == "Opaque") opaque else null }))
    assertTrue("▢ Opaque “one two three” “${"x".repeat(40)}…” “third”: r" in text, text)
    assertFalse("fourth" in text, "the fourth is not shown")
    assertFalse("x".repeat(41) in text)
  }

  @Test fun aBodyEventRunsTheInstancesActionWithTheRightArgument() {
    val fired = mutableListOf<Pair<String, Any?>>()
    val tap = TestComponent(name = "Tap", body = w(-50, box), events = setOf("onTap", "onPick"))
    val instance = instance(100, "Tap", "onTap" to PropValue.Action("restock"), "onPick" to PropValue.Action("open", "it"))
    val outer = testEnv(action = { n, a -> fired += n to a }, component = { if (it == "Tap") tap else null })
    val inside = outer.inComponent(ComponentFrame(100, instance, tap, outer, emptyMap(), ScopeChain.Empty, listOf("Tap")))
    inside.action("onTap", null)
    inside.action("onPick", 5)
    inside.action("elsewhere", "x")
    assertEquals(listOf<Pair<String, Any?>>("restock" to null, "open" to 5, "elsewhere" to "x"), fired)
  }
}
