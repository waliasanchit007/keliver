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
package dev.keliver.portal.compose.render

import androidx.compose.runtime.Composable
import dev.keliver.compose.core.composeui.CorpusEntry
import dev.keliver.compose.core.composeui.samples.guest.AnimatedPanel
import dev.keliver.compose.core.composeui.samples.guest.CarouselPanel
import dev.keliver.compose.core.composeui.samples.guest.ConstraintsPanel
import dev.keliver.compose.core.composeui.samples.guest.DecoratedField
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownDefaultsPanel
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownNestedPanel
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownPanel
import dev.keliver.compose.core.composeui.samples.guest.FoundationPanel
import dev.keliver.compose.core.composeui.samples.guest.FrameClockPanel
import dev.keliver.compose.core.composeui.samples.guest.GradientBorders
import dev.keliver.compose.core.composeui.samples.guest.InlineContentPanel
import dev.keliver.compose.core.composeui.samples.guest.InsertedModifierPanel
import dev.keliver.compose.core.composeui.samples.guest.ItemDetail
import dev.keliver.compose.core.composeui.samples.guest.ListItems
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerCommands
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemIcons
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemPlain
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemStyled
import dev.keliver.compose.core.composeui.samples.guest.M3HiddenField
import dev.keliver.compose.core.composeui.samples.guest.M3InputsPanel
import dev.keliver.compose.core.composeui.samples.guest.M3LoginForm
import dev.keliver.compose.core.composeui.samples.guest.M3MentionField
import dev.keliver.compose.core.composeui.samples.guest.M3NoopField
import dev.keliver.compose.core.composeui.samples.guest.M3OpenMenu
import dev.keliver.compose.core.composeui.samples.guest.M3Panel
import dev.keliver.compose.core.composeui.samples.guest.M3PanelMore
import dev.keliver.compose.core.composeui.samples.guest.M3PhoneField
import dev.keliver.compose.core.composeui.samples.guest.M3Progress
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefresh
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefreshBranching
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefreshIndicator
import dev.keliver.compose.core.composeui.samples.guest.M3ScaffoldComplete
import dev.keliver.compose.core.composeui.samples.guest.M3SelectAllOnFocus
import dev.keliver.compose.core.composeui.samples.guest.M3SheetCommands
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarBeforeItsHost
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarCommands
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarDismissed
import dev.keliver.compose.core.composeui.samples.guest.M3StringFields
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismiss
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismissCallback
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismissInitial
import dev.keliver.compose.core.composeui.samples.guest.M3ValueFields
import dev.keliver.compose.core.composeui.samples.guest.NavigationPanel
import dev.keliver.compose.core.composeui.samples.guest.NestedScopesPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameCurvePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameDensityPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameLayerPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameProgressPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameSwipePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameTriplePanel
import dev.keliver.compose.core.composeui.samples.guest.PlacedReadout
import dev.keliver.compose.core.composeui.samples.guest.PositionReadout
import dev.keliver.compose.core.composeui.samples.guest.PressedLinkPanel
import dev.keliver.compose.core.composeui.samples.guest.RichTextFieldsPanel
import dev.keliver.compose.core.composeui.samples.guest.RichTextPanel
import dev.keliver.compose.core.composeui.samples.guest.SampleCard
import dev.keliver.compose.core.composeui.samples.guest.SampleOrders
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldArithmetic
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldList
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldScreen
import dev.keliver.compose.core.composeui.samples.guest.ScopeReceiversPanel
import dev.keliver.compose.core.composeui.samples.guest.SecureFields
import dev.keliver.compose.core.composeui.samples.guest.SizeReadout
import dev.keliver.compose.core.composeui.samples.guest.StaggeredDots
import dev.keliver.compose.core.composeui.samples.guest.SwitchColorsPadding
import dev.keliver.compose.core.composeui.samples.guest.TooltipPositionPanel
import dev.keliver.compose.core.composeui.samples.guest.TooltipsPanel
import dev.keliver.compose.core.composeui.samples.guest.VisibilityReadout
import dev.keliver.compose.core.composeui.samples.guest.WideRailPanel
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.Recognizer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-30's protocol-equality harness: every sample of the same-source corpus (the generated guest files of core,
 * the pickers, the overlays and icons-core, and the hand-written samples portal-ingest's GeneratedCorpusIngestTest
 * lists) is read by portal-ingest and, when it reads with 0 RawCode, drawn by [ComposeCanvas]; the protocol JSON
 * the canvas sends must equal the compiled sample's. What is not drawn is pinned by totals per cause (the ratchet:
 * slices 2-4 move them toward zero). The compiled guest's changes are what a device's guest sends, and the
 * same-source tests prove JVM, iOS and JS equal, so this is the canvas against a device at the protocol.
 */
class CanvasCorpusTest {
  private val guestDir = File(System.getProperty("dev.keliver.portal.corpus.guest"))

  private class Sample(
    val file: String,
    val id: String,
    val function: String,
    /** The compiled sample, or null when it cannot be called here (a parameter only a host can make). */
    val call: (@Composable () -> Unit)?,
    val binds: Map<String, Any?> = emptyMap(),
  )

  private class Outcome(val sample: Sample, val cause: String, val equal: Boolean?)

  /** Samples the canvas draws as the compiled sample does not, with the exact cause (each is a known ingest or guest difference). */
  private val exempt = mapOf(
    // The guest's factory elides the arguments equal to the default (pressed, focused, hovered elevation = defaultElevation here);
    // portal-ingest keeps all six as written. The same elevations, a different wire.
    // MS4-17e/f: S375 before four new samples were generated ahead of it (CardDefaults.outlinedCardElevation's sample).
    // MS4-20c (PR #528): S379 before the three `animateItem` explicit samples were generated ahead of it (the list's is S098).
    "Card(modifier,shape,colors,elevation,border,content)#factory CardDefaults.outlinedCardElevation(defaultElevation,pressedElevation,focusedElevation,hoveredElevation,draggedElevation,disabledElevation)" to "factory arguments equal to the default: elided by the guest, kept as written by ingest",
    // MS4-20c (§36.2): the editor canvas draws `animateItem`'s default specs (as it does `animateContentSize`'s, Gate B-e); the compiled
    // sample sends its tweens. The specs are read and kept in the document, not drawn.
    "LazyItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit" to "animateItem specs: the canvas draws the stub's default springs (Gate B-e), the compiled sample sends its tweens",
    // MS4-29f: ingest reads `animateContentSize(animationSpec = tween(300))` now, but the generated renderer takes the stub's default for an
    // animation spec by design (the canvas draws the start state: the emitter's "animation spec (Gate B-e)" rule), so the canvas sends the
    // default spring where the compiled sample sends the tween. Exact cause: the spec is read and kept in the document, not drawn.
    "animateContentSize(animationSpec,alignment,finishedListener)#explicit" to "animationSpec: the canvas draws the stub's default spring (Gate B-e), the compiled sample sends its tween",
    "animateContentSize(animationSpec,finishedListener)#explicit" to "animationSpec: the canvas draws the stub's default spring (Gate B-e), the compiled sample sends its tween",
    // MS4-29 (slot parameter): S287's content now reads and draws, so its one remaining difference shows: Scaffold's
    // `floatingActionButtonPosition = FabPosition.Center` is read by ingest and kept in the document, but the generated renderer sends the
    // stub's default (`FabPosition.End`, tag 6) for that parameter, as it does for every call record it has no codec for.
    "Scaffold(modifier,topBar,bottomBar,snackbarHost,floatingActionButton,floatingActionButtonPosition,containerColor,contentColor,contentWindowInsets,content)#explicit" to "floatingActionButtonPosition: the canvas sends the stub's default FabPosition.End, the compiled sample sends Center (tag 6)",
    // #605 (design §51): a colours factory belongs to the place it was called in. The canvas reads the call from the document, which has no
    // place, so it is not equal to the stub's default (called at the widget) and is sent as written, without `up`: the host makes the
    // widget's own default colours of it. The same colours, a different wire.
    "Card(modifier,shape,colors,elevation,border,content)#factory CardDefaults.cardColors()" to "a default colours factory, passed by name: sent as written ({\"f\":1}), elided by the compiled sample",
    "ListItem(headlineContent,modifier,overlineContent,supportingContent,leadingContent,trailingContent,colors,tonalElevation,shadowElevation)#factory ListItemDefaults.colors()" to "a default colours factory, passed by name: sent as written ({\"f\":19}), elided by the compiled sample",
    "TopAppBar(title,modifier,navigationIcon,actions,expandedHeight,windowInsets,colors,scrollBehavior)#factory TopAppBarDefaults.topAppBarColors()" to "a default colours factory, passed by name: sent as written ({\"f\":14}), elided by the compiled sample",
  )

  private fun generated(file: String, entries: List<CorpusEntry>): List<Sample> {
    val names = File(guestDir, file).readLines().filter { it.startsWith("  CorpusEntry(") }
      .map { line -> Regex("""\{ (\w+)\(\) \}""").findAll(line).last().groupValues[1] }
    assertEquals(entries.size, names.size, "$file: entries and listed functions")
    return entries.mapIndexed { i, e -> Sample(file, e.id, names[i], e.content) }
  }

  private fun hand(file: String, function: String, binds: Map<String, Any?> = emptyMap(), call: (@Composable () -> Unit)?) = Sample(file, function, function, call, binds)

  private val handSamples: List<Sample> = listOf(
    hand("M3Panel.kt", "M3Panel") { M3Panel {} },
    hand("M3Panel.kt", "M3PanelMore") { M3PanelMore {} },
    hand("M3Panel.kt", "M3Progress") { M3Progress() },
    hand("M3HiddenField.kt", "M3HiddenField") { M3HiddenField {} },
    hand("M3InputsMore.kt", "M3StringFields") { M3StringFields { it } },
    hand("M3InputsMore.kt", "M3NoopField") { M3NoopField() },
    // U76: the text fields that hold a TextFieldValue.
    hand("M3ValueFields.kt", "M3ValueFields") { M3ValueFields { it } },
    hand("M3ValueFields.kt", "M3PhoneField") { M3PhoneField() },
    hand("M3ValueFields.kt", "M3MentionField") { M3MentionField() },
    hand("M3ValueFields.kt", "M3SelectAllOnFocus") { M3SelectAllOnFocus() },
    hand("M3InputsPanel.kt", "M3InputsPanel") { M3InputsPanel {} },
    hand("SampleCard.kt", "SampleCard", mapOf("title" to "A title", "quantity" to "3 units", "tags" to emptyList<String>())) { SampleCard("A title", "3 units", emptyList()) {} },
    hand("SampleOrders.kt", "SampleOrders", mapOf("orders" to emptyList<Any?>())) { SampleOrders(emptyList(), {}) {} },
    hand("ItemDetail.kt", "ItemDetail") { ItemDetail({}, {}, {}) },
    hand("ItemDetail.kt", "StatCard", call = null),
    hand("AnimatedPanel.kt", "AnimatedPanel", mapOf("expanded" to false)) { AnimatedPanel(false) },
    hand("AnimatedPanel.kt", "FrameClockPanel", mapOf("expanded" to false)) { FrameClockPanel(false) },
    hand("AnimatedPanel.kt", "InsertedModifierPanel", mapOf("expanded" to false, "inset" to false)) { InsertedModifierPanel(false, false) },
    // #499 / U73: Google's InfiniteProgressIndicator pair; Dot takes a State a host cannot make, so it has no call.
    hand("StaggeredDots.kt", "Dot", call = null),
    hand("StaggeredDots.kt", "StaggeredDots", mapOf("fastForward" to true)) { StaggeredDots(true) },
    hand("FoundationPanel.kt", "FoundationPanel", mapOf("tags" to emptyList<String>(), "options" to emptyList<String>())) { FoundationPanel(emptyList(), emptyList()) {} },
    hand("SlotSamples.kt", "ScaffoldScreen") { ScaffoldScreen() },
    hand("SlotSamples.kt", "ConstraintsPanel") { ConstraintsPanel() },
    hand("SlotSamples.kt", "ListItems") { ListItems() },
    hand("SlotSamples.kt", "DecoratedField") { DecoratedField() },
    hand("SlotSamples.kt", "ScaffoldList") { ScaffoldList() },
    hand("SlotSamples.kt", "ScaffoldArithmetic") { ScaffoldArithmetic() },
    hand("LongList.kt", "LongList", call = null),
    hand("LongList.kt", "LongRow", call = null),
    hand("SizeCallbackSamples.kt", "SizeReadout") { SizeReadout() },
    hand("SizeCallbackSamples.kt", "PositionReadout") { PositionReadout() },
    hand("SizeCallbackSamples.kt", "PlacedReadout") { PlacedReadout() },
    hand("SizeCallbackSamples.kt", "VisibilityReadout") { VisibilityReadout() },
    hand("M3LoginForm.kt", "M3LoginForm") { M3LoginForm {} },
    hand("SecureFields.kt", "SecureFields") { SecureFields() },
    hand("SwitchColorsPadding.kt", "SwitchColorsPadding") { SwitchColorsPadding() },
    hand("RichText.kt", "RichTextPanel") { RichTextPanel {} },
    hand("RichText.kt", "PressedLinkPanel") { PressedLinkPanel {} },
    hand("RichTextFields.kt", "RichTextFieldsPanel", mapOf("variant" to 0)) { RichTextFieldsPanel(0) },
    hand("InlineContent.kt", "InlineContentPanel") { InlineContentPanel {} },
    hand("OverlaysPanel.kt", "M3OpenMenu") { M3OpenMenu() },
    hand("OverlaysPanel.kt", "M3SheetCommands") { M3SheetCommands() },
    hand("NavigationPanel.kt", "NavigationPanel") { NavigationPanel() },
    hand("WideRailPanel.kt", "WideRailPanel") { WideRailPanel() },
    hand("CarouselPanel.kt", "CarouselPanel", mapOf("kind" to 0)) { CarouselPanel(0) },
    hand("GradientBorders.kt", "GradientBorders") { GradientBorders() },
    hand("ContainersPanel.kt", "M3DrawerCommands") { M3DrawerCommands() },
    hand("ContainersPanel.kt", "M3SnackbarCommands") { M3SnackbarCommands() },
    hand("ContainersPanel.kt", "M3SnackbarBeforeItsHost") { M3SnackbarBeforeItsHost() },
    hand("ContainersPanel.kt", "M3SnackbarDismissed") { M3SnackbarDismissed() },
    hand("ContainersPanel.kt", "M3SwipeToDismiss") { M3SwipeToDismiss() },
    hand("ContainersPanel.kt", "M3SwipeToDismissCallback") { M3SwipeToDismissCallback() },
    hand("ContainersPanel.kt", "M3SwipeToDismissInitial") { M3SwipeToDismissInitial() },
    hand("ContainersPanel.kt", "M3DrawerItemStyled") { M3DrawerItemStyled() },
    hand("ContainersPanel.kt", "M3DrawerItemIcons") { M3DrawerItemIcons() },
    hand("ContainersPanel.kt", "M3DrawerItemPlain") { M3DrawerItemPlain() },
    hand("ContainersPanel.kt", "M3PullToRefresh") { M3PullToRefresh() },
    hand("ContainersPanel.kt", "M3PullToRefreshIndicator") { M3PullToRefreshIndicator() },
    hand("ContainersPanel.kt", "M3PullToRefreshBranching") { M3PullToRefreshBranching() },
    hand("ContainersPanel.kt", "M3ScaffoldComplete") { M3ScaffoldComplete() },
    hand("ScopeReceiversPanel.kt", "ScopeReceiversPanel") { ScopeReceiversPanel() },
    hand("ScopeReceiversPanel.kt", "ItalicButton", call = null),
    hand("TooltipsPanel.kt", "TooltipsPanel") { TooltipsPanel() },
    hand("NestedScopesPanel.kt", "NestedScopesPanel") { NestedScopesPanel() },
    hand("ExposedDropdownPanel.kt", "ExposedDropdownPanel") { ExposedDropdownPanel() },
    hand("ExposedDropdownDefaultsPanel.kt", "ExposedDropdownDefaultsPanel") { ExposedDropdownDefaultsPanel() },
    hand("ExposedDropdownNestedPanel.kt", "ExposedDropdownNestedPanel") { ExposedDropdownNestedPanel() },
    hand("TooltipPositionPanel.kt", "TooltipPositionPanel") { TooltipPositionPanel() },
    hand("PerFramePanel.kt", "PerFrameProgressPanel", mapOf("done" to false)) { PerFrameProgressPanel(false) },
    hand("PerFramePanel.kt", "PerFrameOffsetPanel", mapOf("moved" to false)) { PerFrameOffsetPanel(false) },
    hand("PerFramePanel.kt", "PerFrameDragPanel", call = null),
    hand("PerFramePanel.kt", "PerFrameSwipePanel", mapOf("done" to false)) { PerFrameSwipePanel(false) },
    hand("PerFramePanel.kt", "PerFrameCurvePanel") { PerFrameCurvePanel() },
    hand("PerFramePanel.kt", "PerFrameTriplePanel", mapOf("done" to false)) { PerFrameTriplePanel(false) },
    hand("PerFrameLayerPanel.kt", "PerFrameLayerPanel", mapOf("moved" to false)) { PerFrameLayerPanel(false) },
    hand("PerFrameLayerPanel.kt", "PerFrameDensityPanel", mapOf("moved" to false)) { PerFrameDensityPanel(false) },
  )

  /** A new composable in a hand sample file must be listed above (as `generated()` counts the generated files' entries). */
  @Test fun theHandSampleListNamesEveryComposableOfTheHandFiles() {
    val onDisk = (guestDir.listFiles()!!.filter { it.name.endsWith(".kt") && it.name !in generatedFiles }).associate { f ->
      val lines = f.readLines()
      f.name to lines.indices.filter { Regex("""^(private |internal )?fun (\w+\.)?\w+\(""").containsMatchIn(lines[it]) && (1..4).any { back -> lines.getOrNull(it - back) == "@Composable" } }
        .map { Regex("""fun (?:\w+\.)?(\w+)\(""").find(lines[it])!!.groupValues[1] }
    }.filterValues { it.isNotEmpty() }
    val listed = handSamples.groupBy({ it.file }, { it.function })
    assertEquals(onDisk.toSortedMap().mapValues { it.value.sorted() }, listed.toSortedMap().mapValues { it.value.sorted() }, "hand sample files and their composables")
  }

  private fun corpus(): List<Sample> = generated("GeneratedCorpus.kt", generatedCorpus) +
    generated("GeneratedCorpusPickers.kt", generatedCorpusPickers) +
    generated("GeneratedCorpusOverlays.kt", generatedCorpusOverlays) +
    generated("GeneratedIconCorpus.kt", generatedIconCorpus) +
    handSamples

  private val generatedFiles = setOf("GeneratedCorpus.kt", "GeneratedCorpusPickers.kt", "GeneratedCorpusOverlays.kt", "GeneratedIconCorpus.kt")

  /** The sample's function as a source of its own (so portal-ingest reads exactly it), in the corpus file's imports. */
  private fun sourceOf(s: Sample): String {
    val lines = File(guestDir, s.file).readText().lines()
    val lastImport = lines.indexOfLast { it.startsWith("import ") }
    val header = lines.take(lastImport + 1)
    val body = lines.drop(lastImport + 1)
    val decl = body.indexOfFirst { Regex("""^(private |internal )?fun (\w+\.)?${s.function}\(""").containsMatchIn(it) }
    require(decl >= 0) { "${s.file}: no function ${s.function}" }
    var start = decl
    while (start > 0 && body[start - 1].let { it.startsWith("@") || it.startsWith("/**") || it.startsWith(" *") || it.startsWith("//") }) start--
    var end = decl
    while (end < body.size && body[end] != "}") end++
    val chunk = body.subList(start, minOf(end + 1, body.size))
    // The hand files' other declarations stay (a helper a sample calls); the generated files' hundreds do not.
    val rest = if (s.file in generatedFiles) emptyList() else body.filterIndexed { i, _ -> i < start || i > end }
    return (header + chunk + rest).joinToString("\n")
  }

  private fun count(n: DocNode, f: (DocNode) -> Boolean): Int = (if (f(n)) 1 else 0) + ((n as? DocNode.Widget)?.children.orEmpty().sumOf { count(it, f) })

  /** A canvas problem's cause: a skip reason the generator names, or a short fixed label (never an anonymous bucket). */
  private fun causeOf(problem: String): String = when {
    "is not drawn yet: " in problem -> problem.substringAfter("is not drawn yet: ")
    Regex("""the modifier \d+:\w+#511 """).containsMatchIn(problem) -> "hand modifier 511"
    Regex("""the modifier \d+:\w+#\d+ is not drawn""").containsMatchIn(problem) -> "modifier not drawn"
    "receiver; no enclosing slot gives one" in problem -> "needs its parent's scope"
    "is code the ED0 canvas does not evaluate" in problem && problem.startsWith("a lazy") -> "lazy key not evaluated"
    "could not be read from the document" in problem -> "unreadable value"
    "is bound; the ED0 canvas draws a bound Compose value" in problem -> "bound Compose value"
    "is not a widget of the generated catalog" in problem -> "not in the generated catalog"
    "`" in problem && problem.endsWith("is missing") -> "required argument missing"
    else -> "unnamed: $problem"
  }

  private val priority = listOf("RawCode", "lazy list", "needs its parent's scope", "hand modifier 511", "K11 event", "remote state", "inline content")

  /** The problems each not-drawn sample reported, for the totals file (so no cause hides in a count). */
  private val reported = mutableMapOf<String, List<String>>()

  /**
   * MS4-29: a padding slot's handle (`Scaffold`'s measured padding) comes from a counter of the whole guest process, so the same
   * screen sent twice in one run carries different ids. Both captures of a sample start it at 1, so equal protocols are equal bytes.
   */
  private fun resetPaddingHandles() {
    val next = Class.forName("dev.keliver.compose.foundation.layout.HostPaddingValues").getDeclaredField("next")
    next.isAccessible = true
    next.setInt(null, 1)
  }

  /**
   * A `ScrollState`'s id is random (two guests of one host must not share a state), so the same screen sent twice carries two. Each id
   * a scroll report names becomes its place in the message, wherever it is sent. So does a remote object's (`"id":"r7"`), whose number
   * counts on in one process.
   */
  private fun withoutStateIds(wire: String): String {
    val scrolls = Regex("\"stateId\":\"(-?\\d+)\"").findAll(wire).map { it.groupValues[1] }.distinct().toList()
      .foldIndexed(wire) { i, text, id -> text.replace(Regex("(?<![\\d-])" + Regex.escape(id) + "(?!\\d)"), "#$i").replace("ss$id", "ss#$i") }
    return Regex("\"id\":\"(r\\d+)\"").findAll(scrolls).map { it.groupValues[1] }.distinct().toList()
      .foldIndexed(scrolls) { i, text, id -> text.replace("\"$id\"", "\"r#$i\"") }
  }

  private fun run(s: Sample): Outcome {
    val rec = Recognizer.recognize(s.file, sourceOf(s), asComponent = true)
      ?: return Outcome(s, "RawCode", null).also { reported["${s.file}:${s.function}"] = listOf("not read by the recognizer") }
    if (rec.rawReasons.isNotEmpty() || count(rec.root) { it is DocNode.RawCode } > 0) {
      // ingest's reasons, for the totals file (the causes behind the RawCode count).
      return Outcome(s, "RawCode", null).also { reported["${s.file}:${s.function}"] = rec.rawReasons.ifEmpty { listOf("RawCode node") } }
    }
    val problems = mutableListOf<String>()
    val env = testEnv(bind = { s.binds[it] }, problem = { problems += it })
    resetPaddingHandles()
    val canvas = GuestWire { ComposeCanvas(rec.root, env) }
    val actual = try {
      withoutStateIds(canvas.take())
    } finally {
      canvas.cancel()
    }
    if (problems.isNotEmpty()) {
      val causes = problems.map(::causeOf)
      reported["${s.file}:${s.function}"] = problems
      return Outcome(s, priority.firstOrNull { it in causes } ?: causes.first(), null)
    }
    val call = s.call ?: return Outcome(s, "no compiled call", null)
    resetPaddingHandles()
    val compiled = GuestWire { call() }
    val expected = try {
      withoutStateIds(compiled.take())
    } finally {
      compiled.cancel()
    }
    if (expected != actual) {
      // The two wires, for review: build/canvas-corpus-diff/<function>.{compiled,canvas}.json.
      val dir = File("build/canvas-corpus-diff").apply { mkdirs() }
      File(dir, "${s.function}.compiled.json").writeText(expected.replace("},{", "},\n{"))
      File(dir, "${s.function}.canvas.json").writeText(actual.replace("},{", "},\n{"))
    }
    return Outcome(s, "drawn", expected == actual)
  }

  /** One reason's innermost cause as a short label (the leaf of a nested "`a`: `b`: …" reason). */
  private fun rawLabel(reason: String): String {
    Regex("""an? ([\w.<>?, ]+?) value is not in the ED0 value table""").findAll(reason).lastOrNull()?.let { return "value table: ${it.groupValues[1]}" }
    return when {
      "is not an action" in reason -> "not an action"
      Regex("""slot parameter `\w+` is outside""").containsMatchIn(reason) -> "slot parameter: " + Regex("""slot parameter `(\w+)`""").find(reason)!!.groupValues[1]
      "is delegated" in reason -> "delegated local (by)"
      "is not a derived local" in reason -> "var local"
      "is not a String literal, template or binding" in reason -> "template or binding"
      "takes no trailing lambda" in reason -> "takes no trailing lambda"
      Regex("""is not an? (Boolean|Int|Float)""").containsMatchIn(reason) -> "not a " + Regex("""is not an? (Boolean|Int|Float)""").find(reason)!!.groupValues[1]
      else -> reason.replace(Regex("`[^`]*`"), "X").take(90)
    }
  }

  private fun rawCauseTable(outcomes: List<Outcome>): String {
    val perSample = outcomes.filter { it.cause == "RawCode" }.map { o ->
      val labels = reported.getValue("${o.sample.file}:${o.sample.function}").map(::rawLabel).toSet()
      labels
    }
    val withoutActions = perSample.count { "not an action" !in it }
    val rows = perSample.flatten().toSet().sorted().map { label ->
      val has = perSample.count { label in it }
      val sole = perSample.count { it == setOf(label) }
      val soleBesidesAction = perSample.count { it - "not an action" == setOf(label) && "not an action" in it }
      "$label\tsamples=$has\tonly this cause=$sole\tthis + not-an-action only=$soleBesidesAction"
    }
    return "RawCode samples ${perSample.size}; without a 'not an action' reason ${withoutActions}\n" + rows.sortedByDescending { Regex("""samples=(\d+)""").find(it)!!.groupValues[1].toInt() }.joinToString("\n") + "\n"
  }

  @Test fun everyDrawnSampleSendsTheCompiledSamplesProtocol() {
    // Old diffs would sit beside today's: start from an empty directory.
    File("build/canvas-corpus-diff").deleteRecursively()
    val all = corpus()
    val outcomes = all.map { run(it) }
    val unequal = outcomes.filter { it.equal == false && it.sample.id !in exempt }
    // The totals, one line, re-recorded from one run when a slice moves them.
    val byCause = outcomes.groupingBy { if (it.cause == "drawn") (if (it.equal == true) "drawn and equal" else "drawn, exempt or unequal") else it.cause }.eachCount().toSortedMap()
    val summary = "${outcomes.size} samples: $byCause"
    // Every sample the canvas reported on, with its problems: the causes behind the counts (a RawCode one lists ingest's reasons).
    val notDrawn = outcomes.filter { "${it.sample.file}:${it.sample.function}" in reported }
      .joinToString("\n") { "NOT DRAWN [${it.cause}] ${it.sample.file} ${it.sample.function}: ${reported.getValue("${it.sample.file}:${it.sample.function}").joinToString(" | ")}" }
    File("build/canvas-corpus-totals.txt").apply { parentFile.mkdirs() }
      .writeText(summary + "\n" + unequal.joinToString("\n") { "UNEQUAL ${it.sample.file} ${it.sample.function} ${it.sample.id}" } + "\n" + notDrawn + "\n")
    // MS4-29f: the RawCode samples grouped by ingest's innermost cause, for the PR's before/after table (no assertion).
    File("build/canvas-corpus-raw-causes.txt").writeText(rawCauseTable(outcomes))
    assertEquals(emptyList(), unequal.map { "${it.sample.file}:${it.sample.function}" }, "drawn samples whose protocol differs from the compiled sample's")
    assertEquals(EXPECTED_TOTALS, summary, "the corpus totals (re-record from build/canvas-corpus-totals.txt)")
  }

  private companion object {
    // Recorded from one run (MS4-30 slice 4; slice 1's was 206 equal, 3 exempt, 11 lazy list, 1 needs its parent's scope). The one "exempt"
    // is the named exemption above (S375). Slice 4 drew the 11 lazy lists and S003/S005 (the scope chain picks ColumnScope/RowScope's
    // AnimatedVisibility, so their exemptions are gone): 206 + 13 = 219 equal. ItalicButton (a function extending a row's scope, drawn
    // as a root) stays "needs its parent's scope". The four "unreadable value" are
    // S137-S140: horizontalScroll/verticalScroll(state = rememberScrollState()), whose document value the ScrollState codec cannot
    // read (a code reference, not a wire value): the canvas reports it and does not draw the modifier (slice 4).
    // MS4-29d moved four counts (RawCode 332 -> 323): ingest now reads what it left as RawCode. 5 grid samples (S083-S087:
    // GridCells, lazy grid item/items) read and wait for slice 4's lazy lists (lazy list 11 -> 16); 2 read and wait on remote
    // state (rememberPagerState / rememberModalBottomSheetState, remote state 41 -> 43); 2 read and draw equal (KeyboardOptions
    // and the remaining overloads, drawn and equal 206 -> 208). Samples stay 599 (main's #451 PerFrameSwipePanel and #465).
    // Merge of #444 (MS4-17h2) onto main's #449: the branch's four samples add RawCode 323 -> 326 (+3) and remote state 43 -> 44 (+1).
    // Merge of #461 (MS4-30 slice 4) onto main's #444: #444's four samples (RawCode 326, remote state 44) with slice 4's
    // drawing of the 16 parked lazy-list samples (drawn and equal 221, exempt or unequal 1, lazy grid, pager or carousel 5).
    // Merge of main (605: slice 2b's two RawCode samples, PerFrameLayerPanel and PerFrameDensityPanel) into MS4-29e (14 samples
    // read now: 2 templates over a lazy block's index, 12 carousels and staggered grids): RawCode 328 -> 314, lazy 5 -> 19.
    // MS4-29f slice 1 (BorderStroke, IntrinsicSize, ToggleableState, PageSize, Long): 16 samples read, RawCode 314 -> 298; 13 draw and
    // equal (221 -> 234) and 3 wait on the pager/carousel drawing (19 -> 22).
    // MS4-29f slice 2 (Painter and ColorFilter.tint, a String item in a template): RawCode 298 -> 293, drawn and equal 234 -> 239.
    // MS4-29f slice 3 (fadeIn()/fadeOut(), tween(…), the val before the root): RawCode 293 -> 288, drawn and equal 239 -> 242, and two samples
    // draw with a named exemption (S008, S010: the canvas takes the default for an animation spec): exempt 1 -> 3.
    // MS4-30 (app components with a forwarded modifier): ItemDetail.kt's StatCard (`Card(modifier = modifier, …)`) reads now, RawCode
    // 299 -> 298; it is drawn alone with no argument for `label`, so it is "required argument missing" (the harness gives a component
    // no values), not drawn and equal.
    // MS4-20c (#495): + four K5 samples (AnimatedContent, Crossfade: hand-written, not in the generated catalog): RawCode 288 -> 292.
    // #499 / U73: StaggeredDots.kt adds two samples (Dot, StaggeredDots), both RawCode (`graphicsLayer {}` and a private helper are not read): 609 -> 611, RawCode 292 -> 294.
    // MS4-20c (PR #528): + 3 samples (one explicit `animateItem` per scope): exempt 3 -> 4 (S098, the canvas draws the default specs) and
    // lazy grid, pager or carousel 22 -> 24 (the grid's and the staggered grid's).
    // MS4-29 (slot parameter): `Scaffold { padding -> }` and `BottomSheetScaffold` read and draw: S286, S005, S006 and ScaffoldList draw
    // and equal (a count literal `items(12)` is drawn as the indices 0 until 12), S287 draws with a named exemption (FabPosition); the hand
    // ScaffoldScreen, ScaffoldArithmetic and M3ScaffoldComplete read their padding but stay RawCode on their next cause. RawCode 298 -> 293,
    // drawn and equal 242 -> 246, exempt 4 -> 5.
    // MS4-51b (PR #523): + 1 hand sample (PerFrameTriplePanel, per-frame lambdas: RawCode).
    // Review of #576: + 4 samples (the brush modifiers' defaults and explicit ones): the canvas reads a kept static `Brush.…Gradient(…)` (BrushSource)
    // and draws it, so all four draw and equal (246 -> 250), 626 samples. The exemptions are keyed by the sample's id, which does not shift.
    // Window insets (design §46): 19 samples join. A `WindowInsets` argument is kept as written and the canvas does not evaluate it
    // (it draws without it and reports it), so those count as "unreadable value" (4 -> 22).
    // §46b: + the two `combinedClickable` samples, RawCode as the other click samples are (`{ }`, a `Role`).
    // #581: + 9 samples (zIndex, the four tab rows): 7 draw and equal (252 -> 259); the two scrollable rows that pass
    // `scrollState = rememberScrollState()` (S282, S296) are unreadable as horizontalScroll's state is (22 -> 24), 645 -> 654.
    // U76: + the four TextFieldValue hand samples (M3ValueFields, M3PhoneField, M3MentionField, M3SelectAllOnFocus), each RawCode (a `var by remember`): 660.
    // Dialog and Popup (design §55): 10 samples join (670). Six Popups without an `onDismissRequest` draw and equal (259 -> 265: the canvas sends
    // an absent callback as absent), four stay RawCode (an `onDismissRequest = { }` or an IntOffset ingest does not read): 300 -> 304.
    // Baselines (§52): + 10 samples: 5 draw and equal (265 -> 270); the 5 that name `FirstBaseline` (alignBy, paddingFrom) are
    // "modifier not drawn", the canvas having no reader for a call record: 670 -> 680.
    // Everyday API (§53): + the snackbar-state sample, RawCode as the other snackbar samples are: 681.
    // The prototype is gone: its `GradientBorders` sample moved to the product (RawCode): 682.
    // The colours factories' places (#605, §51): three samples move from equal to a named exemption (270 -> 267, 4 -> 7).
    // The overlay widgets' last parameters (§58): + a search bar's colours (RawCode, as the other search bars are) and a tooltip (remote state), 684;
    // S006 names `snackbarHost = { _ -> }`, whose argument is a state, so it is RawCode now (drawn and equal 267 -> 266).
    const val EXPECTED_TOTALS = "684 samples: {K11 event=1, RawCode=308, drawn and equal=266, drawn, exempt or unequal=7, lazy grid, pager or carousel=24, modifier not drawn=5, needs its parent's scope=1, remote state=47, required argument missing=1, unreadable value=24}"
  }
}
