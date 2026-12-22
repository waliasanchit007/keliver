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

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.doc
import dev.keliver.portal.ingest.ComposeFixtures.ed0
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.recognize
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * NF5 B2 (S9, the simple half, docs/nf5-b2/DESIGN.md 1.2 to 1.4): what the editor does with a
 * `KeliverNavKind.simple` kind. BEFORE this change (pinned by the first commit of the PR): a screen taking
 * `route: Route.Detail?` was 3 RawCode for `route?.id`, `route?.title ?: ""` and the shell/data branch; a file that
 * declared a kind had the declaration invisible and the FIRST `@Composable` (a helper) taken as its screen; the host's
 * `OrderKind.Destination(route)` was one RawCode.
 */
class KindIngestTest {
  private val file = "app/screens/OrderKind.kt"

  private val header = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text
    import dev.keliver.nav.KeliverNavKind

  """.trimIndent() + "\n\n"

  /** Shape (i): a screen taking `route: Route.Detail?` (null is the shell). */
  private val routeScreen = header + """
    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column {
        Text(text = route?.id)
        Text(text = route?.title ?: "")
        if (route == null) {
          Text(text = "Loading")
        } else {
          Text(text = route.title)
        }
      }
    }
  """.trimIndent() + "\n"

  private val declaration = """
    val OrderKind = KeliverNavKind.simple<Route, Route.Detail>(
      id = "order",
      match = { it as? Route.Detail },
      paneTitle = { "Order" },
      samples = listOf(Route.Detail(1, "A")),
    ) { route -> OrderScreen(route) }
  """.trimIndent()

  /** Shape (ii): a file with a kind declaration, a helper composable first, the kind's screen, a second composable. */
  private val declFile = header + declaration + "\n\n" + """
    @Composable
    fun Helper() {
      Column { Text("helper") }
    }

    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column {
        Text(text = route?.title ?: "")
        Text(text = "fixed")
      }
    }

    @Composable
    fun Footer() {
      Column { Text("footer") }
    }
  """.trimIndent() + "\n"

  /** Shape (iii): the host's content lambda calls `OrderKind.Destination(route)`. */
  private val hostFile = """
    package app

    import androidx.compose.runtime.Composable

    @Composable
    fun App(controller: Any) {
      KeliverNavHost(controller) { route ->
        when (route) {
          is Route.Detail -> OrderKind.Destination(route)
        }
      }
    }
  """.trimIndent() + "\n"

  // ---- (i): the null-safe reads and the shell/data branch ----

  @Test fun theNullSafeReadsAndTheShellBranchIngestWithNoRawCode() {
    val rec = recognize(routeScreen, file)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(0, raws(rec.root).size)
    val texts = widgets(rec.root).filter { it.type.endsWith(".Text#10") }
    assertEquals(PropValue.Bind("id"), texts[0].props["text"])
    assertEquals(PropValue.Bind("title"), texts[1].props["text"])
    // The branch is a Condition on the route: `route == null`, its else branch reads the smart-cast route.
    val cond = widgets(rec.root).single { it.type == "Condition" }
    assertEquals(PropValue.Lit("s", s = "route"), cond.props["field"])
    assertEquals(PropValue.Lit("s", s = "null"), cond.props["test"])
  }

  @Test fun anElvisDefaultOtherThanTheEmptyStringStaysRawCodeAndSaysWhy() {
    val rec = recognize(routeScreen.replace("""route?.title ?: """"", """route?.title ?: "none""""), file)
    assertEquals(1, raws(rec.root).size)
    assertTrue(rec.rawReasons.single().contains("""route?.title ?: "none""""), rec.rawReasons.toString())
  }

  @Test fun theWholeRoutePassedOnStaysRawCodeAndSaysWhy() {
    val rec = recognize(routeScreen.replace("""Text(text = "Loading")""", "Skeleton()").replace("Text(text = route.title)", "Body(route)"), file)
    assertEquals(2, raws(rec.root).size)
    assertEquals(2, rec.rawReasons.size)
  }

  @Test fun aNullTestOnAnythingButTheRouteStaysOutsideTheGrammar() {
    val rec = recognize(routeScreen.replace("if (route == null)", "if (other == null)"), file)
    assertTrue(rec.rawReasons.any { "a kind's route" in it }, rec.rawReasons.toString())
  }

  @Test fun aScreenThatTakesItsBindingsIsNotARouteScreen() {
    val src = header + """
      @Composable
      fun S(b: SBindings?) { Column { Text(text = b.name) } }

      interface SBindings { val name: String }
    """.trimIndent() + "\n"
    val rec = recognize(src, file)
    assertFalse(rec.nullableRoute)
    assertEquals(0, raws(rec.root).size)
  }

  // ---- (ii): the declaration ----

  @Test fun aKindDeclarationIsReadAndTheScreenItCallsIsTheScreen() {
    val rec = recognize(declFile, file)
    assertEquals("OrderScreen", rec.screenName)
    val kind = rec.kinds.single()
    assertEquals("OrderKind", kind.property)
    assertEquals("order", kind.id)
    assertEquals(listOf("id", "match", "paneTitle", "samples"), kind.arguments)
    assertEquals("OrderScreen", kind.contentFunction)
    assertEquals(null, kind.why)
    assertEquals(0, raws(rec.root).size)
    assertEquals(listOf("Column#4", "Text#10", "Text#10"), widgets(rec.root).map { it.type.substringAfterLast('.') })
  }

  @Test fun theNameOfTheScreenFunctionIsTheKindsToo() {
    assertEquals("OrderScreen", declaredScreenFunctionName(file, declFile))
  }

  @Test fun contentThatIsNotOneCallOfTheRouteStaysCodeAndSaysWhy() {
    val inline = declFile.replace("{ route -> OrderScreen(route) }", "{ route -> OrderScreen(route?.title) }")
    val rec = recognize(inline, file)
    val kind = rec.kinds.single()
    assertEquals(null, kind.contentFunction)
    assertTrue("takes the route itself" in kind.why!!, kind.why)
    // No kind screen named: the file reads as before, by its first composable.
    assertEquals("Helper", rec.screenName)
  }

  // ---- (iii): the host ----

  @Test fun theHostsDestinationCallIsStillOneRawCodeTheEditorEditsTheKindsFileNotTheHost() {
    val rec = recognize(hostFile, "app/App.kt")
    assertEquals(1, raws(rec.root).size)
    assertEquals(emptyList(), rec.kinds)
  }

  // ---- write-back ----

  private fun merge(text: String, target: UiDocument, base: UiDocument): String = ed0 {
    when (val o = WriteBack.attempt(text, target, fileName = file, base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }
  }

  private fun notSurgical(text: String, target: UiDocument, base: UiDocument): String = ed0 {
    when (val o = WriteBack.attempt(text, target, fileName = file, base = base)) {
      is WriteBack.Outcome.Merged -> throw AssertionError("expected a refusal, got a write")
      is WriteBack.Outcome.NotSurgical -> o.reason
    }
  }

  private fun text(d: UiDocument, i: Int): DocNode.Widget = widgets(d.root).filter { it.type.endsWith(".Text#10") }[i]

  @Test fun anUnchangedFileIsWrittenBackByteForByte() {
    val d0 = doc(declFile, file)
    assertEquals(declFile, merge(declFile, d0, d0))
  }

  @Test fun onePropertyEditChangesOnlyItsRangeInAFileWithTheDeclarationAndASecondComposable() {
    val d0 = doc(declFile, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    val mid = merge(declFile, applied.doc, d0)
    assertEquals(declFile.replace("""Text(text = "fixed")""", """Text(text = "changed")"""), mid)
    // The inverse gives the file back, the declaration, the helper, the imports and the footer included.
    assertEquals(declFile, merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc))
  }

  @Test fun aBoundFieldIsWrittenNullSafelyWithTheShellsEmptyString() {
    val d0 = doc(declFile, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Bind("subtitle")))).result!!
    val mid = merge(declFile, applied.doc, d0)
    assertEquals(declFile.replace("""Text(text = "fixed")""", """Text(text = route?.subtitle ?: "")"""), mid)
    assertEquals(declFile, merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc))
  }

  @Test fun aBoundFieldOfANonStringArgumentIsRefusedNotWrittenWrong() {
    val d0 = doc(declFile, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "maxLines", PropValue.Bind("n")))).result!!
    val reason = notSurgical(declFile, applied.doc, d0)
    assertTrue("only for a String argument" in reason, reason)
  }

  // ---- the declaration is the author's: mutations ----

  private fun mutated(mutation: (String) -> String): String {
    val d0 = doc(declFile, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    WriteBack.afterSpliceForTest.set(mutation)
    try {
      return notSurgical(declFile, applied.doc, d0)
    } finally {
      WriteBack.afterSpliceForTest.remove()
    }
  }

  @Test fun aWriteThatDropsTheDeclarationIsRefused() {
    val reason = mutated { it.replace(declaration + "\n\n", "") }
    assertTrue("drop or reorder a kind declaration" in reason, reason)
  }

  @Test fun aWriteThatReordersTheDeclarationsArgumentsIsRefused() {
    val reason = mutated { it.replace("""id = "order",""" + "\n  " + "match = { it as? Route.Detail },", "match = { it as? Route.Detail },\n  " + """id = "order",""") }
    assertTrue("arguments of the kind" in reason, reason)
  }

  @Test fun aWriteThatRewritesAnotherArgumentOfTheDeclarationIsRefused() {
    val reason = mutated { it.replace("""paneTitle = { "Order" }""", """paneTitle = { "Orders" }""") }
    assertTrue("change the kind declaration" in reason, reason)
  }

  // ---- the ScreenState registry (MS4-28) ----

  private val withStates = declFile.replace(
    "import dev.keliver.nav.KeliverNavKind\n",
    "import dev.keliver.nav.KeliverNavKind\nimport dev.keliver.nav.NamedState\nimport dev.keliver.nav.ScreenState\n",
  ) + """

    @ScreenState("loaded")
    fun orderLoaded() = NamedState(route = Route.Detail(id = 1, title = "A"), fixtures = "order-1")

    @ScreenState("shell")
    fun orderShell() = NamedState(route = Route.Orders, fixtures = "orders")
  """.trimIndent().let { "\n" + it + "\n" }

  @Test fun theRegistryFindsStatesInAKindsFileAsInAScreensAndAnEditKeepsThem() {
    val states = ScreenStateRecognizer.recognize(file, withStates)
    assertEquals(emptyList(), states.problems)
    assertEquals(listOf("loaded", "shell"), states.states.map { it.name })
    assertEquals(listOf("Route.Detail", "Route.Orders"), states.states.map { it.routeType })
    // The generated registry reads the same file.
    val read = ScreenStateRegistryGenerator.read(listOf(ScreenStateRegistryGenerator.SourceFile("OrderKind.kt", withStates)))
    assertEquals(mapOf("OrderKind" to states), read)
    // A surgical edit of the kind's screen leaves the states, and the declaration, as they were.
    val d0 = doc(withStates, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    val mid = merge(withStates, applied.doc, d0)
    assertEquals(withStates.replace("""Text(text = "fixed")""", """Text(text = "changed")"""), mid)
    assertEquals(states, ScreenStateRecognizer.recognize(file, mid))
  }

  // ---- a real screen ----

  /** The agent guide's worked screen (AgentGuideScreenTest's compiled region), `TapScreen`, turned into a kind. */
  private fun realKindFile(): String {
    val region = File(System.getProperty("dev.keliver.portal.agentGuideScreen")).readText()
      .substringAfter("// region keliver-agent-guide-screen\n").substringBefore("// endregion")
    val screen = region.substring(region.indexOf("/** The Screen only draws"), region.indexOf("/** What the guest's"))
    val imports = region.lineSequence().filter { it.startsWith("import dev.keliver.compose") }.joinToString("\n")
    // The real screen's Column (its modifier chain and arrangement) and first Text, read through the route; the
    // TextField and Button of the Bindings form (events) are replaced by route reads and the shell/data branch.
    val body = screen.substringBefore("    TextField(")
      .replace("fun TapScreen(b: TapBindings)", "fun TapScreen(route: Route.Tap?)")
      .replace("Text(\"\${b.label}: \${b.count}\")", "Text(text = route?.label ?: \"\")") +
      "    Text(text = route?.caption ?: \"\")\n" +
      "    if (route == null) {\n      Text(text = \"Loading\")\n    } else {\n      Text(text = route.label)\n    }\n  }\n}\n"
    return "package app.screens\n\nimport androidx.compose.runtime.Composable\n$imports\nimport dev.keliver.nav.KeliverNavKind\n\n" +
      """
      val TapKind = KeliverNavKind.simple<Route, Route.Tap>(
        id = "tap",
        match = { it as? Route.Tap },
        paneTitle = { "Tap" },
        samples = listOf(Route.Tap("Taps", "x")),
      ) { route -> TapScreen(route) }

      """.trimIndent() + "\n" + body + "\n" +
      "@Composable\nfun TapFooter() {\n  Column { Text(\"footer\") }\n}\n"
  }

  @Test fun aRealScreenTurnedIntoAKindIngestsWithNoRawCodeAndWritesBackSurgically() {
    val src = realKindFile()
    val rec = recognize(src, "app/screens/TapKind.kt")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(0, raws(rec.root).size)
    assertEquals("TapScreen", rec.screenName)
    assertEquals(1, rec.kinds.size)
    val d0 = doc(src, "app/screens/TapKind.kt")
    assertEquals(src, ed0 { (WriteBack.attempt(src, d0, fileName = "app/screens/TapKind.kt", base = d0) as WriteBack.Outcome.Merged).text })
    val label = widgets(d0.root).first { it.type.endsWith(".Text#10") }
    assertNotNull(label)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(widgets(d0.root).last { it.type.endsWith(".Text#10") }.handle, "text", PropValue.Lit("s", s = "Wait")))).result!!
    val out = ed0 { (WriteBack.attempt(src, applied.doc, fileName = "app/screens/TapKind.kt", base = d0) as WriteBack.Outcome.Merged).text }
    assertEquals(src.replace("Text(text = route.label)", "Text(text = \"Wait\")"), out)
  }
}
