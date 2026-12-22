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

  /**
   * Shape (i): a kind's screen taking `route: Route.Detail?` (null is the shell). ONE spelling per place: outside the data
   * branch `route?.x ?: ""`, in it the smart-cast `route.x`.
   */
  private val routeScreen = header + declaration + "\n\n" + """
    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column {
        Text(text = route?.name ?: "")
        Text(text = route?.title ?: "")
        if (route == null) {
          Text(text = "Loading")
        } else {
          Text(text = route.title)
        }
      }
    }
  """.trimIndent() + "\n"

  private val declaration: String
    get() = """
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
    assertEquals(PropValue.Bind("name"), texts[0].props["text"])
    assertEquals(PropValue.Bind("title"), texts[1].props["text"])
    assertEquals(PropValue.Lit("s", s = "Loading"), texts[2].props["text"])
    assertEquals(PropValue.Bind("title"), texts[3].props["text"])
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
    // The reason is the unknown component (the route passed whole is not what is refused): both say so.
    assertTrue(rec.rawReasons.all { "is not a widget or project component" in it }, rec.rawReasons.toString())
  }

  // One spelling per place: any other spelling is code, and says why.
  private fun rawsOf(src: String) = recognize(src, file).let { raws(it.root).size to it.rawReasons }

  @Test fun aNullSafeReadWithNoDefaultIsRawCode() {
    val (n, why) = rawsOf(routeScreen.replace("""route?.name ?: """"", "route?.name"))
    assertEquals(1, n, why.toString())
  }

  @Test fun theSmartCastReadOutsideTheDataBranchIsRawCode() {
    val (n, _) = rawsOf(routeScreen.replace("""route?.name ?: """"", "route.name"))
    assertEquals(1, n)
  }

  @Test fun theNullSafeReadInsideTheDataBranchIsRawCode() {
    val (n, _) = rawsOf(routeScreen.replace("Text(text = route.title)", """Text(text = route?.title ?: "")"""))
    assertEquals(1, n)
  }

  @Test fun theFirstBranchOfARouteNotNullTestIsTheDataBranch() {
    val src = routeScreen.replace("if (route == null) {", "if (route != null) {").replace(
      "Text(text = \"Loading\")\n    } else {\n      Text(text = route.title)",
      "Text(text = route.title)\n    } else {\n      Text(text = \"Loading\")",
    )
    val rec = recognize(src, file)
    assertEquals(0, raws(rec.root).size, rec.rawReasons.toString())
    // and the else branch of it is not: `route.title` there is code.
    val flipped = src.replace("Text(text = \"Loading\")", "Text(text = route.title)")
    assertEquals(1, rawsOf(flipped).first)
  }

  @Test fun aNullTestOnAnythingButTheRouteStaysOutsideTheGrammar() {
    val rec = recognize(routeScreen.replace("if (route == null)", "if (other == null)"), file)
    assertTrue(rec.rawReasons.any { "a kind's route" in it }, rec.rawReasons.toString())
  }

  // Route mode belongs to a kind: a nullable first parameter that no kind calls is read as it always was (main's reading).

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

  @Test fun aNullableBindingsWhoseInterfaceIsInAnotherFileIsNotARouteScreen() {
    val src = header + """
      @Composable
      fun S(b: FooBindings?) {
        Column {
          Text(text = b.name)
          if (b == null) { Text(text = "none") }
        }
      }
    """.trimIndent() + "\n"
    val rec = recognize(src, file)
    assertFalse(rec.nullableRoute)
    // On main: `b.name` is a bind, the null test of a screen's parameter is outside the grammar.
    assertEquals(PropValue.Bind("name"), widgets(rec.root).first { it.type.endsWith(".Text#10") }.props["text"])
    assertTrue(rec.rawReasons.any { "a null test reads only a component parameter declared nullable" in it }, rec.rawReasons.toString())
  }

  @Test fun aNullableStringParameterIsNotARouteScreen() {
    val src = header + """
      @Composable
      fun S(d: String?) { Column { Text(text = d ?: "") } }
    """.trimIndent() + "\n"
    val rec = recognize(src, file)
    assertFalse(rec.nullableRoute)
    assertEquals(1, raws(rec.root).size)
    // `d?.length ?: ""`-style spellings stay code as on main: nothing is bound.
    assertEquals(emptyList(), widgets(rec.root).filter { it.props["text"] is PropValue.Bind })
  }

  @Test fun aNullableRouteParameterNoKindCallsIsNotARouteScreen() {
    val src = header + """
      @Composable
      fun S(route: Route.Detail?) {
        Column {
          Text(text = route?.title ?: "")
          Text(text = route.name)
        }
      }
    """.trimIndent() + "\n"
    val rec = recognize(src, file)
    assertFalse(rec.nullableRoute)
    // On main a `route.name` is a bind (the parameter is read as the Bindings) and `route?.title ?: ""` is code.
    assertEquals(listOf(PropValue.Bind("name")), widgets(rec.root).mapNotNull { it.props["text"] as? PropValue.Bind })
    assertEquals(1, raws(rec.root).size)
  }

  @Test fun aKindThatDoesNotPassTheRouteWholeDoesNotTurnRouteModeOn() {
    val src = declFile.replace("{ route -> OrderScreen(route) }", "{ route -> OrderScreen(route?.title) }")
      .replace("fun OrderScreen(route: Route.Detail?)", "fun OrderScreen(route: String?)")
    val rec = recognize(src, file)
    assertFalse(rec.nullableRoute)
  }

  @Test fun aKindThatPassesTheRouteWholeTurnsItOn() {
    assertTrue(recognize(declFile, file).nullableRoute)
    assertTrue(recognize(declFile.replace("{ route -> OrderScreen(route) }", "{ OrderScreen(it) }"), file).nullableRoute)
    assertTrue(recognize(declFile.replace("{ route -> OrderScreen(route) }", "{ route -> OrderScreen(route = route) }"), file).nullableRoute)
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

  /** The reified overload, `simple<Route, Route.Detail>(id = …) { }`: no `match` argument, read exactly the same, and edited without touching the declaration. */
  @Test fun aKindDeclaredWithoutMatchIsReadAsTheSame() {
    val withoutMatch = declFile.replace("  match = { it as? Route.Detail },\n", "")
    assertTrue(withoutMatch != declFile)
    val rec = recognize(withoutMatch, file)
    assertEquals("OrderScreen", rec.screenName)
    val kind = rec.kinds.single()
    assertEquals("OrderKind", kind.property)
    assertEquals("order", kind.id)
    assertEquals(listOf("id", "paneTitle", "samples"), kind.arguments)
    assertEquals("OrderScreen", kind.contentFunction)
    assertEquals(null, kind.why)
    assertEquals(0, raws(rec.root).size)
    assertEquals(declaredScreenFunctionName(file, declFile), declaredScreenFunctionName(file, withoutMatch))
    // And an edit of the screen leaves the declaration byte for byte.
    val d0 = doc(withoutMatch, file)
    assertEquals(withoutMatch, merge(withoutMatch, d0, d0))
  }

  @Test fun theNameOfTheScreenFunctionIsTheKindsToo() {
    assertEquals("OrderScreen", declaredScreenFunctionName(file, declFile))
  }

  /** [declFile] with its content lambda written as [content]. */
  private fun withContent(content: String) = declFile.replace("{ route -> OrderScreen(route) }", content)

  @Test fun aSingleCallOfAComposableOfTheFileIsTheScreenWhateverItsArguments() {
    for (content in listOf(
      "{ route -> OrderScreen(route) }",
      "{ OrderScreen(it) }",
      "{ route -> OrderScreen(route?.title) }", // DESIGN 1.2's own example
      "{ route -> OrderScreen(route = route) }",
      "{ route -> OrderScreen(route, onBack = {}) }",
      "{ route -> OrderScreen(route) { Text(\"x\") } }", // a trailing lambda
    )) {
      val rec = recognize(withContent(content), file)
      assertEquals("OrderScreen", rec.screenName, content)
      assertEquals("OrderScreen", rec.kinds.single().contentFunction, content)
      assertEquals("OrderScreen", declaredScreenFunctionName(file, withContent(content)), content)
    }
  }

  @Test fun routeModeIsOnOnlyWhenTheRouteIsPassedWhole() {
    // `OrderScreen(route?.title)` makes OrderScreen the screen, but its first parameter is not the route: read as on main.
    val rec = recognize(withContent("{ route -> OrderScreen(route?.title) }"), file)
    assertEquals("OrderScreen", rec.screenName)
    assertFalse(rec.nullableRoute)
    // the route passed to another parameter is not the screen's route either.
    assertFalse(recognize(withContent("{ route -> OrderScreen(null, route) }"), file).nullableRoute)
  }

  @Test fun aContentThatIsNotOneCallOfAComposableOfTheFileGivesTheFileNoScreen() {
    // What the editor shows then: nothing for the file (no first-@Composable guess); the kind says why.
    for (content in listOf(
      "{ route -> Column { Text(\"x\") } }", // inline content calling Column: Column is not declared here
      "{ route -> OrderScreen(route); Footer() }", // two statements
      "{ route -> Order.Screen(route) }", // a dotted call
      "{ route -> Elsewhere(route) }", // a screen declared in another file
    )) {
      val src = withContent(content)
      assertEquals(null, ed0 { Recognizer.recognize(file, src) }, content)
      assertEquals(null, declaredScreenFunctionName(file, src), content)
    }
    val kinds = KindSyntax.declarations(PsiEnv.parse(file, withContent("{ route -> OrderScreen(route); Footer() }")))
    assertTrue("not one call" in kinds.single().why!!, kinds.single().why)
  }

  @Test fun aKindBelowItsScreenIsRead() {
    val src = declFile.replace(declaration + "\n\n", "") + "\n" + declaration + "\n"
    val rec = recognize(src, file)
    assertEquals("OrderScreen", rec.screenName)
    assertTrue(rec.nullableRoute)
    assertEquals(0, raws(rec.root).size)
    val d0 = doc(src, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    assertEquals(src.replace("""Text(text = "fixed")""", """Text(text = "changed")"""), merge(src, applied.doc, d0))
  }

  @Test fun aKdocAndAnAnnotationOnTheDeclarationAreTheAuthorsAndKept() {
    val src = declFile.replace(declaration, "/** The order's kind. */\n@Suppress(\"unused\")\n$declaration")
    val d0 = doc(src, file)
    assertEquals(src, merge(src, d0, d0))
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, 1).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    val mid = merge(src, applied.doc, d0)
    assertEquals(src.replace("""Text(text = "fixed")""", """Text(text = "changed")"""), mid)
    assertEquals(src, merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc))
  }

  @Test fun twoKindsInOneFileTheEditorEditsTheFirstKindsScreenOnly() {
    val second = declaration.replace("OrderKind", "FooterKind").replace("OrderScreen", "Footer").replace("\"order\"", "\"footer\"")
    val src = declFile.replace(declaration, declaration + "\n\n" + second)
    val rec = recognize(src, file)
    assertEquals(listOf("OrderKind", "FooterKind"), rec.kinds.map { it.property })
    // The first kind's screen is the file's screen; `Footer` (the second kind's) is plain code the editor does not open.
    assertEquals("OrderScreen", rec.screenName)
    val d0 = doc(src, file)
    assertEquals(src, merge(src, d0, d0))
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

  // ---- what is read is written back the same: one spelling per place, undo included ----

  /** The file after [set]ting text [i] of [src] to a literal, and after the undo of it: the undo must be byte-identical. */
  private fun editAndUndo(src: String, i: Int): Pair<String, String> {
    val d0 = doc(src, file)
    val applied = d0.applyBatch(listOf(DocOp.SetProp(text(d0, i).handle, "text", PropValue.Lit("s", s = "changed")))).result!!
    val mid = merge(src, applied.doc, d0)
    return mid to merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc)
  }

  @Test fun undoingAnEditOfABoundTextGivesTheFileBackByteForByteInEveryPlace() {
    // 0, 1: outside the data branch (`route?.x ?: ""`); 3: in it (`route.title`).
    for (i in listOf(0, 1, 3)) {
      val (mid, back) = editAndUndo(routeScreen, i)
      assertTrue("\"changed\"" in mid, "$i: $mid")
      assertEquals(routeScreen, back, "text $i")
    }
    // The first branch of `route != null` is the data branch too.
    val notNull = routeScreen.replace("if (route == null) {", "if (route != null) {").replace(
      "Text(text = \"Loading\")\n    } else {\n      Text(text = route.title)",
      "Text(text = route.title)\n    } else {\n      Text(text = \"Loading\")",
    )
    assertEquals(notNull, editAndUndo(notNull, 2).second)
  }

  /** The Condition and its Else of [routeScreen]'s document. */
  private fun branches(d: UiDocument): Pair<DocNode.Widget, DocNode.Widget> {
    val cond = widgets(d.root).single { it.type == "Condition" }
    return cond to cond.children.filterIsInstance<DocNode.Widget>().single { it.type == "Else" }
  }

  @Test fun aBoundTextMovedBetweenTheBranchesIsWrittenInTheNewPlacesSpellingOrRefusedNeverWrongKotlin() {
    val d0 = doc(routeScreen, file)
    val (cond, otherwise) = branches(d0)
    // data -> shell, and shell -> data (the outside bound text 1 into the else block).
    for (op in listOf(
      DocOp.MoveNode(text(d0, 3).handle, cond.handle, null),
      DocOp.MoveNode(text(d0, 1).handle, otherwise.handle, null),
    )) {
      val moved = d0.applyBatch(listOf(op)).result!!.doc
      val out = ed0 { WriteBack.attempt(routeScreen, moved, fileName = file, base = d0) }
      when (out) {
        is WriteBack.Outcome.NotSurgical -> assertTrue(out.reason.isNotEmpty())
        is WriteBack.Outcome.Merged -> {
          // Written: the file reads back with no code in it, every bound text in its own place's spelling.
          val back = recognize(out.text, file)
          assertEquals(0, raws(back.root).size, out.text)
        }
      }
    }
  }

  @Test fun aNewBoundTextIsWrittenInTheSpellingOfThePlaceItGoesTo() {
    val d0 = doc(routeScreen, file)
    val (cond, otherwise) = branches(d0)
    val node = DocNode.Widget(dev.keliver.portal.document.Handle(0), text(d0, 0).type, mapOf("text" to PropValue.Bind("sub")))
    val intoData = d0.applyBatch(listOf(DocOp.InsertNode(otherwise.handle, null, node))).result!!.doc
    assertEquals(routeScreen.replace("} else {\n      Text(text = route.title)", "} else {\n      Text(route.sub)\n      Text(text = route.title)"), merge(routeScreen, intoData, d0))
    val intoShell = d0.applyBatch(listOf(DocOp.InsertNode(cond.handle, null, node))).result!!.doc
    assertEquals(
      routeScreen.replace("if (route == null) {\n      Text(text = \"Loading\")", "if (route == null) {\n      Text(route?.sub ?: \"\")\n      Text(text = \"Loading\")"),
      merge(routeScreen, intoShell, d0),
    )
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

  /** The real file `ItemDetail.kt` (Gate B-d's item-detail screen, the corpus), as read on disk. */
  private val itemDetail: String by lazy {
    File(System.getProperty("dev.keliver.portal.ms429.corpus"), "ItemDetail.kt").readText()
  }

  /** [itemDetail] with ONLY the kind's changes: the declaration, the route as first parameter, two texts bound, a shell/data branch. */
  private fun itemDetailKind(): String {
    val declaration = """
      val ItemKind = KeliverNavKind.simple<Route, Route.Item>(
        id = "item",
        match = { it as? Route.Item },
        samples = listOf(Route.Item("Steel bolts M6", "SKU 10-4471")),
      ) { route -> ItemDetail(route, onBack = {}, onAdjust = {}, onReorder = {}) }

    """.trimIndent() + "\n"
    val sku = """Text("SKU 10-4471", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)"""
    val out = itemDetail
      .replace("import androidx.compose.runtime.Composable\n", "import androidx.compose.runtime.Composable\nimport dev.keliver.nav.KeliverNavKind\n")
      .replace("// Gate B-d:", declaration + "// Gate B-d:")
      .replace("fun ItemDetail(onBack", "fun ItemDetail(route: Route.Item?, onBack")
      .replace("""Text("Steel bolts M6",""", """Text(route?.name ?: "",""")
      .replace(
        sku,
        "if (route == null) {\n                Text(\"Loading\")\n              } else {\n                " +
          sku.replace("""Text("SKU 10-4471",""", "Text(route.sku,") + "\n              }",
      )
    assertTrue(out != itemDetail && "route.sku" in out && "route?.name" in out)
    return out
  }

  @Test fun aRealScreenTurnedIntoAKindIsReadWithItsRawCodeCountAndEditsSurgically() {
    val name = "app/screens/ItemDetail.kt"
    // BEFORE: the real file as it is (no kind): its RawCode count on main's reading.
    val before = recognize(itemDetail, name)
    val rawBefore = raws(before.root).size
    // AFTER: the kind's changes only.
    val src = itemDetailKind()
    val rec = recognize(src, name)
    println("ItemDetail RawCode before: $rawBefore (${before.rawReasons.distinct()}); after the kind: ${raws(rec.root).size} (${rec.rawReasons.distinct()})")
    assertEquals("ItemDetail", rec.screenName)
    assertTrue(rec.nullableRoute)
    assertEquals(listOf("ItemKind"), rec.kinds.map { it.property })
    val d0 = doc(src, name)
    fun w(d: UiDocument, base: UiDocument, text: String) = ed0 {
      when (val o = WriteBack.attempt(text, d, fileName = name, base = base)) {
        is WriteBack.Outcome.Merged -> o.text
        is WriteBack.Outcome.NotSurgical -> throw AssertionError("not surgical: ${o.reason}")
      }
    }
    assertEquals(src, w(d0, d0, src))
    // One property edit and its undo, on a bound text and on a literal one: byte-exact outside the edit, byte-identical undone.
    val bound = widgets(d0.root).first { it.props["text"] == PropValue.Bind("name") }
    val literal = widgets(d0.root).first { it.props["text"] == PropValue.Lit("s", s = "History") }
    for ((target, was, now) in listOf(
      Triple(bound, """Text(route?.name ?: "",""", """Text("changed","""),
      Triple(literal, """"History",""", """"Past","""),
    )) {
      val applied = d0.applyBatch(listOf(DocOp.SetProp(target.handle, "text", PropValue.Lit("s", s = if (target === bound) "changed" else "Past")))).result!!
      val mid = w(applied.doc, d0, src)
      assertEquals(src.replace(was, now), mid)
      assertEquals(src, w(applied.doc.replay(applied.inverseBatch), applied.doc, mid))
    }
  }
}
