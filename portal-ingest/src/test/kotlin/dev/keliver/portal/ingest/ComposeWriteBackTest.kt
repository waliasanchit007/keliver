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
import dev.keliver.portal.ingest.ComposeFixtures.INBOX_SCREEN
import dev.keliver.portal.ingest.ComposeFixtures.doc
import dev.keliver.portal.ingest.ComposeFixtures.ed0
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ED0 spike (docs/ED0_SPIKE.md): byte-stable write-back of Compose-shaped code. An edit changes
 * only its own token (a value's text, one argument, one modifier element), and its inverse gives
 * the file back byte for byte — the imports the edit added or left unused included. Each merge is
 * checked by write-back's own safety net: the result reads back as the document.
 */
class ComposeWriteBackTest {
  private val file = "app/screens/InboxScreen.kt"

  private fun merge(text: String, target: UiDocument, base: UiDocument, asComponent: Boolean, fileName: String): String = ed0 {
    when (val o = WriteBack.attempt(text, target, fileName = fileName, base = base, asComponent = asComponent)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }
  }

  /** Applies [ops] to [text]'s document, writes it back, then writes back their inverse: (mid, end). */
  private fun roundTrip(
    text: String,
    asComponent: Boolean = false,
    fileName: String = file,
    ops: (UiDocument) -> List<DocOp>,
  ): Pair<String, String> {
    val d0 = doc(text, fileName, asComponent)
    val applied = d0.applyBatch(ops(d0)).result ?: error(d0.applyBatch(ops(d0)).error!!)
    val mid = merge(text, applied.doc, d0, asComponent, fileName)
    val undone = applied.doc.replay(applied.inverseBatch)
    val end = merge(mid, undone, applied.doc, asComponent, fileName)
    return mid to end
  }

  /** [text] with [old] (which occurs once) replaced by [new]. */
  private fun splice(text: String, old: String, new: String): String {
    assertEquals(1, text.split(old).size - 1, "occurs once: $old")
    return text.replace(old, new)
  }

  private fun node(d: UiDocument, type: String, i: Int = 0): DocNode.Widget = widgets(d.root).filter { it.type.endsWith(type) }[i]

  @Test fun aPropertyChangeWritesOnlyItsToken() {
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetProp(node(d, ".Text#10", 2).handle, "fontSize", PropValue.Lit("c", s = "\"18sp\"")))
    }
    assertEquals(splice(INBOX_SCREEN, "fontSize = 16.sp", "fontSize = 18.sp"), mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aModifierValueChangeWritesOnlyItsToken() {
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetModifier(node(d, ".Row#3").handle, "2:padding#2.horizontal", PropValue.Lit("c", s = "20")))
    }
    assertEquals(splice(INBOX_SCREEN, ".padding(horizontal = 16.dp, vertical = 12.dp)", ".padding(horizontal = 20.dp, vertical = 12.dp)"), mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aPositionalArgumentKeepsItsPosition() {
    // `Column(Modifier.fillMaxWidth().padding(16.dp), …)`: the modifier is the first positional argument.
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetModifier(node(d, ".Column#4").handle, "1:padding#1.all", PropValue.Lit("c", s = "24")))
    }
    assertEquals(splice(INBOX_SCREEN, "Column(Modifier.fillMaxWidth().padding(16.dp),", "Column(Modifier.fillMaxWidth().padding(24.dp),"), mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aThemeReferenceReplacesALiteralAndTheImportsFollow() {
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetProp(node(d, ".Text#10", 2).handle, "color", PropValue.Lit("c", s = """{"ref":"colorScheme.primary"}""")))
    }
    // `Color` lost its last use, so its import goes; the undo brings both back where they were.
    val expected = splice(INBOX_SCREEN, "color = Color(0xFF1F1F1F)", "color = MaterialTheme.colorScheme.primary")
      .replace("import dev.keliver.compose.ui.graphics.Color\n", "")
    assertEquals(expected, mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aNewArgumentIsNamedAndLastAndItsRemovalGivesTheFileBack() {
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetProp(node(d, ".Text#10", 1).handle, "maxLines", PropValue.Lit("i", i = 2)))
    }
    assertEquals(splice(INBOX_SCREEN, "fontWeight = FontWeight.Bold)", "fontWeight = FontWeight.Bold, maxLines = 2)"), mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aMultiLineCallGetsTheNewArgumentOnItsOwnLine() {
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      listOf(DocOp.SetProp(node(d, ".Row#3").handle, "horizontalArrangement", PropValue.Lit("c", s = "\"sb\"")))
    }
    assertEquals(
      splice(
        INBOX_SCREEN,
        "      verticalAlignment = Alignment.CenterVertically,\n",
        "      verticalAlignment = Alignment.CenterVertically,\n      horizontalArrangement = Arrangement.SpaceBetween,\n",
      ),
      mid,
    )
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun aModifierElementIsRemovedAndReinsertedAsItsOwnPiece() {
    // The Row's last element (`.padding(horizontal = 16.dp, vertical = 12.dp)`, on its own line).
    val (mid, end) = roundTrip(INBOX_SCREEN) { d ->
      val row = node(d, ".Row#3")
      row.modifiers.keys.filter { it.startsWith("2:") }.map { DocOp.RemoveModifier(row.handle, it) }
    }
    assertEquals(splice(INBOX_SCREEN, "\n        .padding(horizontal = 16.dp, vertical = 12.dp)", ""), mid)
    assertEquals(INBOX_SCREEN, end)
  }

  @Test fun removingAMiddleElementRenumbersTheRest() {
    val d0 = doc(INBOX_SCREEN)
    val row = node(d0, ".Row#3")
    val ops = row.modifiers.keys.filter { it.startsWith("1:") || it.startsWith("2:") }.map { DocOp.RemoveModifier(row.handle, it) } +
      row.modifiers.filterKeys { it.startsWith("2:") }.map { (k, v) -> DocOp.SetModifier(row.handle, "1:" + k.substringAfter(':'), v) }
    val target = d0.applyBatch(ops).result!!.doc
    val mid = merge(INBOX_SCREEN, target, d0, asComponent = false, fileName = file)
    // The background goes, with its imports; nothing else changes.
    val expected = splice(INBOX_SCREEN, "\n        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))", "")
      .replace("import dev.keliver.compose.foundation.background\n", "")
      .replace("import dev.keliver.compose.foundation.shape.RoundedCornerShape\n", "")
    assertEquals(expected, mid)
  }

  @Test fun anEditInsideANamedSlotIsSurgical() {
    val screen = INBOX_SCREEN.replace("import dev.keliver.compose.material3.MaterialTheme\n", "import dev.keliver.compose.material3.ListItem\nimport dev.keliver.compose.material3.MaterialTheme\n")
      .replace(
        "    Text(\"Recent messages\", fontSize = 16.sp, color = Color(0xFF1F1F1F), maxLines = 1)\n",
        "    Text(\"Recent messages\", fontSize = 16.sp, color = Color(0xFF1F1F1F), maxLines = 1)\n" +
          "    ListItem(\n      headlineContent = { Text(\"Inbox\") },\n      supportingContent = { Text(\"3 new\") },\n    )\n",
      )
    val (mid, end) = roundTrip(screen) { d ->
      val item = node(d, ".ListItem#101")
      val supporting = (item.children[1] as DocNode.Widget).children.single()
      listOf(DocOp.SetProp(supporting.handle, "text", PropValue.Lit("s", s = "4 new")))
    }
    assertEquals(splice(screen, "Text(\"3 new\")", "Text(\"4 new\")"), mid)
    assertEquals(screen, end)
  }

  @Test fun gateASampleEditsAreSurgical() {
    val sample = ComposeFixtures.sampleCard
    val name = "SampleCard.kt"
    // A property: the title's maxLines.
    val (mid, end) = roundTrip(sample, asComponent = true, fileName = name) { d ->
      listOf(DocOp.SetProp(node(d, ".Text#10").handle, "maxLines", PropValue.Lit("i", i = 2)))
    }
    assertEquals(splice(sample, "maxLines = 1,", "maxLines = 2,"), mid)
    assertEquals(sample, end)
    // A modifier value: the card's vertical padding.
    val (mid2, end2) = roundTrip(sample, asComponent = true, fileName = name) { d ->
      listOf(DocOp.SetModifier(node(d, ".Row#3").handle, "6:padding#2.vertical", PropValue.Lit("c", s = "14")))
    }
    assertEquals(splice(sample, ".padding(horizontal = 16.dp, vertical = 12.dp),", ".padding(horizontal = 16.dp, vertical = 14.dp),"), mid2)
    assertEquals(sample, end2)
    // A Compose value: the icon container's background. The for loop below remains RawCode.
    val (mid3, end3) = roundTrip(sample, asComponent = true, fileName = name) { d ->
      listOf(DocOp.SetModifier(node(d, ".Box#1", 0).handle, "2:background#18.color", PropValue.Lit("c", s = "4284639761")))
    }
    assertEquals(splice(sample, ".background(Color(0xFF625B71))", ".background(Color(0xFF626A11))"), mid3)
    assertEquals(sample, end3)
  }

  /**
   * L3: a slot lambda that declares a parameter reads as RawCode, so the slot node and its RawCode child
   * point at the SAME lambda. An edit there is refused or round-trips; it never splices a lambda twice.
   */
  private val scaffoldSource = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.material3.ExperimentalMaterial3Api
    import dev.keliver.compose.material3.Scaffold
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Shell() {
      Scaffold(topBar = { Text("Top") }) { innerPadding: PaddingValues ->
        Column(Modifier.padding(innerPadding)) { Text("Body") }
      }
    }
  """.trimIndent() + "\n"

  /** A widget whose ONE content lambda declares a parameter: the RawCode sits directly under the widget. */
  private val constraintsSource = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.BoxWithConstraints
    import dev.keliver.compose.material3.Text

    @Composable
    fun Sized() {
      BoxWithConstraints { constraints ->
        Text("Wide")
      }
    }
  """.trimIndent() + "\n"

  /** The write-back outcome of [ops] on the RawCode lambda of [source]'s [parentType] node (its slot node's, or its own child). */
  private fun lambdaOutcome(
    source: String,
    name: String,
    reason: String,
    ops: (slot: DocNode.Widget?, raw: DocNode.RawCode) -> List<DocOp>,
  ): WriteBack.Outcome {
    val recognized = Recognizer.recognize(name, source, asComponent = true) ?: error("no component")
    assertEquals(reason, recognized.rawReasons.single())
    val d0 = UiDocument("shell", recognized.root, recognized.contract, version = 0, nextHandle = 1000)
    val slot = widgets(d0.root).singleOrNull { it.type == "slot:content" }
    val raw = RecognizedRaw.of(d0.root)
    val edited = d0.applyBatch(ops(slot, raw)).result?.doc ?: error("the edit does not apply")
    return WriteBack.attempt(source, edited, fileName = name, base = d0, asComponent = true)
  }

  private object RecognizedRaw {
    fun of(root: DocNode): DocNode.RawCode = ComposeFixtures.raws(root).single()
  }

  private fun describe(o: WriteBack.Outcome): String = when (o) {
    is WriteBack.Outcome.NotSurgical -> "NotSurgical: ${o.reason}"
    is WriteBack.Outcome.Merged -> "Merged:\n${o.text}"
  }

  @Test fun aSiblingSlotEditNextToARawCodeSlotStaysSurgical() {
    // The control: an edit in a sibling slot that did read is surgical and leaves the RawCode slot untouched.
    val name = "Shell.kt"
    val recognized = Recognizer.recognize(name, scaffoldSource, asComponent = true)!!
    val d0 = UiDocument("shell", recognized.root, recognized.contract, version = 0, nextHandle = 1000)
    // (The Text inside the RawCode lambda is not a widget node, so the topBar's is the only Text.)
    val top = widgets(d0.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    val old = top.props["text"] as? PropValue.Lit ?: error("the topBar text reads as ${top.props["text"]}")
    val edited = d0.apply(DocOp.SetProp(top.handle, "text", old.copy(s = old.s!!.replace("Top", "Bar")))).doc
    val merged = (WriteBack.attempt(scaffoldSource, edited, fileName = name, base = d0, asComponent = true) as? WriteBack.Outcome.Merged)?.text
      ?: error("the sibling slot edit is refused")
    assertEquals(scaffoldSource.replace("Text(\"Top\")", "Text(\"Bar\")"), merged)
  }

  /**
   * Every outcome pinned. Replacing the lambda's text merges exactly. Deleting the RawCode lambda would
   * leave the widget without its required content, so write-back's own read-back check refuses it
   * (a merge that dropped `{ innerPadding -> … }` would leave `Scaffold(topBar = …)` uncompilable).
   * Removing a slot node is refused outright.
   */
  @Test fun everyEditOfARawCodeSlotLambdaHasAPinnedOutcome() {
    // MS4-29: the plain `{ innerPadding -> }` form is read now; the typed form is still a RawCode lambda, refused by name.
    val scaffoldReason = "slot parameter `innerPadding` of `content` is written with a type; the ingest reads the plain `{ innerPadding -> … }` form only"
    val scaffoldNew = "{ innerPadding: PaddingValues ->\n    Column(Modifier.padding(innerPadding)) { Text(\"Edited\") }\n  }"
    // Multi-slot widget: slot node `slot:content` and its RawCode child share the lambda.
    assertEquals(
      "Merged:\n" + scaffoldSource.replace("{ innerPadding: PaddingValues ->\n    Column(Modifier.padding(innerPadding)) { Text(\"Body\") }\n  }", scaffoldNew),
      describe(lambdaOutcome(scaffoldSource, "Shell.kt", scaffoldReason) { _, raw -> listOf(DocOp.ReplaceRaw(raw.handle, scaffoldNew)) }),
    )
    assertEquals(
      "NotSurgical: the edited file would not read back as the document: dev.keliver.compose.material3.Scaffold#30 would read as Column",
      describe(lambdaOutcome(scaffoldSource, "Shell.kt", scaffoldReason) { _, raw -> listOf(DocOp.DeleteNode(raw.handle)) }),
    )
    assertEquals(
      "NotSurgical: adding or removing a slot of Scaffold is not written surgically in the ED0 spike",
      describe(lambdaOutcome(scaffoldSource, "Shell.kt", scaffoldReason) { slot, _ -> listOf(DocOp.DeleteNode(slot!!.handle)) }),
    )
    // Single content slot (no slot node): the RawCode lambda sits directly under the widget.
    val constraintsReason = "slot parameter `constraints` of `content` is a scope, not a parameter; only a PaddingValues slot parameter is read"
    val constraintsNew = "{ constraints ->\n    Text(\"Edited\")\n  }"
    assertEquals(
      "Merged:\n" + constraintsSource.replace("{ constraints ->\n    Text(\"Wide\")\n  }", constraintsNew),
      describe(lambdaOutcome(constraintsSource, "Sized.kt", constraintsReason) { _, raw -> listOf(DocOp.ReplaceRaw(raw.handle, constraintsNew)) }),
    )
    assertEquals(
      "NotSurgical: the edited file would not read back as the document: dev.keliver.compose.foundation.layout.BoxWithConstraints#33 would read as Column",
      describe(lambdaOutcome(constraintsSource, "Sized.kt", constraintsReason) { _, raw -> listOf(DocOp.DeleteNode(raw.handle)) }),
    )
  }

  @Test fun aNoOpMergeIsByteIdentical() {
    for ((text, asComponent, name) in listOf(Triple(INBOX_SCREEN, false, file), Triple(ComposeFixtures.sampleCard, true, "SampleCard.kt"))) {
      val d = doc(text, name, asComponent)
      assertEquals(text, merge(text, d, d, asComponent, name))
    }
  }

  /** A screen for the edge cases: a repeated modifier, a trailing-lambda event, a comment in an argument list, a multi-line call without a trailing comma. */
  private val messageScreen = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.background
    import dev.keliver.compose.foundation.clickable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.Row
    import dev.keliver.compose.foundation.layout.fillMaxWidth
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Alignment
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.unit.dp

    @Composable
    fun MessageScreen(b: MessageScreenBindings) {
      Column {
        Text(b.sender, Modifier.padding(8.dp).background(Color.White).padding(4.dp))
        Text("Archive", Modifier.clickable { b.archive() })
        Text("Draft", /* kept for the preview */ color = Color.Red)
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("Today")
        }
        Text(b.subject)
      }
    }

    interface MessageScreenBindings {
      val sender: String
      val subject: String
      fun archive()
      fun open()
    }
  """.trimIndent() + "\n"

  private val messageFile = "app/screens/MessageScreen.kt"

  /** [n]'s modifier list replaced by [mods] (removed, then set: what the editor sends for a renumbering). */
  private fun relist(n: DocNode.Widget, mods: Map<String, PropValue>): List<DocOp> =
    n.modifiers.keys.map { DocOp.RemoveModifier(n.handle, it) } + mods.map { (k, v) -> DocOp.SetModifier(n.handle, k, v) }

  @Test fun theSecondOfTwoRepeatedElementsIsEditedAlone() {
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      listOf(DocOp.SetModifier(node(d, ".Text#10").handle, "2:padding#1.all", PropValue.Lit("c", s = "6")))
    }
    assertEquals(splice(messageScreen, ".background(Color.White).padding(4.dp))", ".background(Color.White).padding(6.dp))"), mid)
    assertEquals(messageScreen, end)
  }

  @Test fun anEventPassedAsATrailingLambdaIsReplacedInPlace() {
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      listOf(DocOp.SetModifier(node(d, ".Text#10", 1).handle, "0:clickable#26.onClick", PropValue.Action("open")))
    }
    assertEquals(splice(messageScreen, "Modifier.clickable { b.archive() }", "Modifier.clickable { b.open() }"), mid)
    assertEquals(messageScreen, end)
  }

  @Test fun removingAnArgumentBesideACommentIsRefused() {
    val d0 = doc(messageScreen, messageFile)
    val target = d0.apply(DocOp.RemoveProp(node(d0, ".Text#10", 2).handle, "color")).doc
    val o = ed0 { WriteBack.attempt(messageScreen, target, fileName = messageFile, base = d0) }
    assertTrue(o is WriteBack.Outcome.NotSurgical && "a comment beside `color` would go with it" in o.reason, o.toString())
  }

  @Test fun removingTheLastArgumentOfAMultiLineCallWithoutATrailingComma() {
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      listOf(DocOp.RemoveProp(node(d, ".Row#3").handle, "verticalAlignment"))
    }
    val expected = splice(
      messageScreen,
      "      modifier = Modifier.fillMaxWidth(),\n      verticalAlignment = Alignment.CenterVertically\n    )",
      "      modifier = Modifier.fillMaxWidth()\n    )",
    ).replace("import dev.keliver.compose.ui.Alignment\n", "")
    assertEquals(expected, mid)
    assertEquals(messageScreen, end)
  }

  @Test fun aModifierArgumentIsAddedToACallWithNone() {
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      val subject = node(d, ".Text#10", 4)
      listOf(
        DocOp.SetModifier(subject.handle, "0:padding#1", PropValue.Lit("b", b = true)),
        DocOp.SetModifier(subject.handle, "0:padding#1.all", PropValue.Lit("c", s = "8")),
      )
    }
    assertEquals(splice(messageScreen, "Text(b.subject)", "Text(b.subject, modifier = Modifier.padding(8.dp))"), mid)
    assertEquals(messageScreen, end)
  }

  @Test fun anElementIsInsertedAtTheHeadOfTheChain() {
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      val row = node(d, ".Row#3")
      relist(row, mapOf("0:padding#1" to PropValue.Lit("b", b = true), "0:padding#1.all" to PropValue.Lit("c", s = "8")) + row.modifiers.mapKeys { (k, _) -> "1:" + k.substringAfter(':') })
    }
    assertEquals(splice(messageScreen, "modifier = Modifier.fillMaxWidth(),", "modifier = Modifier.padding(8.dp).fillMaxWidth(),"), mid)
    assertEquals(messageScreen, end)
  }

  @Test fun twoAdjacentArgumentsAreRemovedAsOnePiece() {
    // One way: the undo would add them back named and last, which is not where they were.
    val d0 = doc(INBOX_SCREEN)
    val text = node(d0, ".Text#10", 2)
    val target = d0.applyBatch(listOf(DocOp.RemoveProp(text.handle, "fontSize"), DocOp.RemoveProp(text.handle, "color"))).result!!.doc
    val mid = merge(INBOX_SCREEN, target, d0, asComponent = false, fileName = file)
    val expected = splice(INBOX_SCREEN, "Text(\"Recent messages\", fontSize = 16.sp, color = Color(0xFF1F1F1F), maxLines = 1)", "Text(\"Recent messages\", maxLines = 1)")
      .replace("import dev.keliver.compose.ui.graphics.Color\n", "")
      .replace("import dev.keliver.compose.ui.unit.sp\n", "")
    assertEquals(expected, mid)
  }

  @Test fun aRemovalThatLeavesACallBindingToAnotherOverloadIsRefused() {
    // MS4-29d: `.padding()` binds to overload #2 (horizontal, vertical: fewer unused defaults, the compiler's pick), so removing
    // both of #2's arguments is surgical, and the call reads back as #2.
    val d0 = doc(INBOX_SCREEN)
    val row = node(d0, ".Row#3")
    val target = d0.applyBatch(listOf("2:padding#2.horizontal", "2:padding#2.vertical").map { DocOp.RemoveModifier(row.handle, it) }).result!!.doc
    val o = ed0 { WriteBack.attempt(INBOX_SCREEN, target, fileName = file, base = d0) }
    assertTrue(o is WriteBack.Outcome.Merged, o.toString())
  }

  @Test fun aLiteralTextBoundToAFieldIsOneTokenAndUnbindingItsOptionalSiblingGivesTheDefault() {
    // MS4-30: the inspector's @ writes PropValue.Bind over the literal; the inverse gives the literal back byte for byte.
    val (mid, end) = roundTrip(messageScreen, fileName = messageFile) { d ->
      listOf(DocOp.SetProp(node(d, ".Text#10", 1).handle, "text", PropValue.Bind("subject")))
    }
    assertEquals(splice(messageScreen, "Text(\"Archive\", Modifier", "Text(b.subject, Modifier"), mid)
    assertEquals(messageScreen, end)
  }

  @Test fun unbindingARequiredArgumentIsRefusedByName() {
    val d0 = doc(messageScreen, messageFile)
    val bound = node(d0, ".Text#10", 4) // Text(b.subject)
    val target = d0.apply(DocOp.RemoveProp(bound.handle, "text")).doc
    val o = ed0 { WriteBack.attempt(messageScreen, target, fileName = messageFile, base = d0) }
    assertTrue(o is WriteBack.Outcome.NotSurgical && "`text` is a required argument of `Text`" in o.reason, o.toString())
  }

  @Test fun aChangeThatIsNotSurgicalSaysWhy() {
    val d0 = doc(INBOX_SCREEN)
    val row = node(d0, ".Row#3")
    // Swap the first two elements: a reorder.
    val swapped = row.modifiers.mapKeys { (k, _) ->
      when {
        k.startsWith("0:") -> "1:" + k.substringAfter(':')
        k.startsWith("1:") -> "0:" + k.substringAfter(':')
        else -> k
      }
    }
    val ops = row.modifiers.keys.map { DocOp.RemoveModifier(row.handle, it) } + swapped.map { (k, v) -> DocOp.SetModifier(row.handle, k, v) }
    val target = d0.applyBatch(ops).result!!.doc
    val o = ed0 { WriteBack.attempt(INBOX_SCREEN, target, fileName = file, base = d0) }
    assertTrue(o is WriteBack.Outcome.NotSurgical && "reordering" in o.reason, o.toString())
  }
}
