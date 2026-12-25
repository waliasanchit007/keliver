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

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** MS4-29: every top-level composable in the same-source corpus is checked against the D6 subset. */
class GeneratedCorpusIngestTest {
  private val corpus = java.io.File(System.getProperty("dev.keliver.portal.ms429.corpus"))
  private val functions = linkedMapOf(
    "M3Panel.kt" to listOf("M3Panel", "M3PanelMore", "M3Progress"),
    // MS4-17 (#383): stateful hand-written screens (`var by remember`, a TextFieldState, event lambdas that
    // mutate local state), every row a known limit of the grammar: see the PR body.
    "M3HiddenField.kt" to listOf("M3HiddenField"),
    "M3InputsMore.kt" to listOf("M3StringFields", "M3NoopField"),
    // U76: the text fields that hold a TextFieldValue (stateful, like M3InputsMore: every row a known limit of the grammar).
    "M3ValueFields.kt" to listOf("M3ValueFields", "M3PhoneField", "M3MentionField", "M3SelectAllOnFocus"),
    "M3InputsPanel.kt" to listOf("M3InputsPanel"),
    "SampleCard.kt" to listOf("SampleCard"),
    "SampleOrders.kt" to listOf("SampleOrders"),
    "ItemDetail.kt" to listOf("ItemDetail", "StatCard"),
    "AnimatedPanel.kt" to listOf("AnimatedPanel", "FrameClockPanel", "InsertedModifierPanel"),
    // #499 / U73: Google's InfiniteProgressIndicator as a same-source pair (private Dot + StaggeredDots).
    "StaggeredDots.kt" to listOf("Dot", "StaggeredDots"),
    "FoundationPanel.kt" to listOf("FoundationPanel"),
    "SlotSamples.kt" to listOf("ScaffoldScreen", "ConstraintsPanel", "ListItems", "DecoratedField", "ScaffoldList", "ScaffoldArithmetic"),
    "LongList.kt" to listOf("LongList", "LongRow"),
    "SizeCallbackSamples.kt" to listOf("SizeReadout", "PositionReadout", "PlacedReadout", "VisibilityReadout"),
    // MS4-17d: a login form (text-field input options; stateful, like MS4-17's screens).
    "M3LoginForm.kt" to listOf("M3LoginForm"),
    // MS4-17e/f (§30.2, §30.3): secure fields on a TextFieldState, a coloured switch and padded fields (stateful like the login form).
    "SecureFields.kt" to listOf("SecureFields"),
    "SwitchColorsPadding.kt" to listOf("SwitchColorsPadding"),
    // MS4-49: rich text with links, and inline content in a line of text (an AnnotatedString is RawCode in the editor: MS4-29).
    "RichText.kt" to listOf("RichTextPanel", "PressedLinkPanel"),
    "InlineContent.kt" to listOf("InlineContentPanel"),
    // MS4-49b: one panel with a variant for each span and paragraph field past the first slice.
    "RichTextFields.kt" to listOf("RichTextFieldsPanel"),
    // MS4-18: the overlays group's open menu and a sheet driven through its SheetState.
    "OverlaysPanel.kt" to listOf("M3OpenMenu", "M3SheetCommands"),
    // MS4-18: core's navigation family (app bar, tab row, rail) on one screen.
    "NavigationPanel.kt" to listOf("NavigationPanel"),
    // MS4-50: a wide navigation rail on its state (expand command, railExpanded items).
    "WideRailPanel.kt" to listOf("WideRailPanel"),
    // MS4-50b: the three carousels on their state (scope modifiers, a tap that scrolls).
    "CarouselPanel.kt" to listOf("CarouselPanel"),
    // MS4-18 slice 2: core's containers, each driven through its state handle (drawer, snackbar, swipe, pull to refresh) and a complete Scaffold.
    // MS4-18 remainder: onDismiss, initialValue, the styled drawer items, the guest indicator (colours; a branching one).
    "ContainersPanel.kt" to listOf(
      "M3DrawerCommands", "M3SnackbarCommands", "M3SnackbarBeforeItsHost", "M3SnackbarDismissed", "M3SwipeToDismiss", "M3SwipeToDismissCallback", "M3SwipeToDismissInitial",
      "M3DrawerItemStyled", "M3DrawerItemIcons", "M3DrawerItemPlain", "M3PullToRefresh", "M3PullToRefreshIndicator", "M3PullToRefreshBranching", "M3ScaffoldComplete",
    ),
    // MS4-17b: scope-receiving widgets (segmented buttons, a navigation bar's items) and the tooltips.
    "ScopeReceiversPanel.kt" to listOf("ScopeReceiversPanel", "ItalicButton"),
    "TooltipsPanel.kt" to listOf("TooltipsPanel"),
    // MS4-17b (fix round): scope-receiving widgets under a wrapper with a scope of its own.
    "NestedScopesPanel.kt" to listOf("NestedScopesPanel"),
    // MS4-17h (§40): an exposed dropdown box (a read-only field with `menuAnchor`, a member menu): stateful, like the other hand-written screens.
    "ExposedDropdownPanel.kt" to listOf("ExposedDropdownPanel"),
    // MS4-17h review fix: anchors in a wrapper and a trailing icon, a visible tooltip with a non-default position (stateful, like the above).
    "ExposedDropdownNestedPanel.kt" to listOf("ExposedDropdownNestedPanel"),
    // MS4-17h2 (§40 (5)): Compose's own sample's shape (TrailingIcon, textFieldColors, ItemContentPadding, exposedDropdownSize): stateful too.
    "ExposedDropdownDefaultsPanel.kt" to listOf("ExposedDropdownDefaultsPanel"),
    "TooltipPositionPanel.kt" to listOf("TooltipPositionPanel"),
    // MS4-51b: per-frame value lambdas (`progress = { … }`, `Modifier.offset { … }`), which the recognizer does not read yet
    // (MS4-29's "Must also read").
    "PerFramePanel.kt" to listOf("PerFrameProgressPanel", "PerFrameOffsetPanel", "PerFrameDragPanel", "PerFrameSwipePanel", "PerFrameTriplePanel", "PerFrameCurvePanel"),
    // MS4-51b slice 2b: animated `graphicsLayer {}` setters and Density in `offset {}` (per-frame lambdas, not read yet either).
    "PerFrameLayerPanel.kt" to listOf("PerFrameLayerPanel", "PerFrameDensityPanel"),
    // Gradient borders of widgets (`onClick = {}` is the usual no-op gap).
    "GradientBorders.kt" to listOf("GradientBorders"),
  )

  /**
   * The two machine-generated files (hundreds of one-widget functions): pinned by totals, because
   * their row list would be unreviewable. Each is (functions, widget nodes, RawCode rows by cause).
   */
  private data class Totals(val functions: Int, val widgets: Int, val raws: Map<String, Int>)

  private val generatedTotals = mapOf(
    // MS4-18's navigation family: 13 widgets and a colours factory (27 samples). Their windowInsets / scrollBehavior error
    // stubs match no generated overload, and an `onClick = { }` is not an action.
    "GeneratedCorpus.kt" to Totals(
      // 347/566 + the two `#nowrap` samples (Text, BasicText: softWrap = false) + MS4-18's 27.
      // MS4-18 slice 2: + the containers (nine drawer widgets, Snackbar, SwipeToDismissBox, PullToRefreshBox: 21 samples; the three
      // states' "created and read" samples, the ones with a `var` and a template, become "as the state of" samples).
      // Scaffold's explicit sample passes `floatingActionButtonPosition = FabPosition.Center` (a call record, not in the ED0 table).
      // Both slices together (MS4-17b's 15 samples and this slice's 21 on #401's 391/668, plus the containers' states and Scaffold sample).
      // MS4-18 remainder: + NavigationDrawerItemDefaults.colors' sample (a factory, a value outside the ED0 table): 413/735.
      // MS4-17i: + the `*Defaults` factory values (colours, position providers: 73 fewer "not in the ED0 value table" rows, whose
      // next cause, an `onClick = {}` no-op, now shows: 64 more "not an action"), and the scope-receiving samples read in their
      // parents (10 fewer "matches no generated overload"): 413/807.
      // MS4-50 on top: + WideNavigationRail, WideNavigationRailItem, their two factories, WideNavigationRailState (6 samples):
      // 14 widgets read (the factory samples now read their factories and stop at the next cause: 1 "not in the ED0 value
      // table" row, 3 "not an action" rows): 419/821.
      // MS4-17c: + RangeSlider's two samples (a float range is a value outside the ED0 table: two more rows): 421/823.
      // MS4-50b on top: + the carousels' samples (8 functions, 8 widgets read; 8 more "not in the ED0 value table" rows): 429/831.
      // MS4-51b: + the per-frame overloads' 6 samples (CircularProgressIndicator and LinearProgressIndicator with
      // `progress = { … }`, `offset(offset = { … })`, `absoluteOffset(offset = { … })`): 6 more "matches no generated
      // overload" rows, because the recognizer does not read a per-frame lambda yet (MS4-29): 435/837.
      // MS4-29c: + float ranges, `remember<X>State` factories (the state samples), the lazy lists' item/items content and
      // animateContentSize()/Int colours: 93 more widgets read; "has no value type" is gone, 9 fewer "not in the ED0 value table"
      // rows, fewer "matches no generated overload" rows; "is not an action" +3 where a lazy item's content now reaches its
      // `onClick = {}`. The 7 "takes no trailing lambda" rows were the lazy lists' `{ item … }` blocks: they read now. A pager's
      // or carousel's content block is not read as a lazy list's (LazyColumn and LazyRow only).
      // MS4-29d: + GridCells, grid content, pager/sheet state factories (a literal page count), the widget API's alias names of
      // call-record types (exactly the generator's `widgetAliases`: KeyboardOptions, FabPosition, TooltipAnchorPosition,
      // NavigationItemIconPosition, ExposedDropdownMenuAnchorType, ContentType, ImeAction, KeyboardCapitalization, KeyboardType,
      // PasswordVisualTransformation, VisualTransformation; BorderStroke and IntrinsicSize are hand codecs and read as before) and the
      // overload picks (padding(), AsyncImage): 42 more widgets read, "not in the ED0 value table" 28 -> 7, "matches no generated
      // overload" 72 -> 70; the carousels' and staggered grids' content blocks, hidden behind those causes, now show their own.
      // MS4-17h2 on top: + one sample (the exposed-dropdown colours' factory is exempt; the object-member TrailingIcon is too).
      // MS4-20c: + the four K5 samples (AnimatedContent, Crossfade; #495): AnimatedContent and Crossfade are hand-written composables in
      // dev.keliver.compose.animation, not in the generated catalog, so each call is RawCode (2 + 2) and its content is not read.
      // MS4-17e/f (§30.2, §30.3): + 5 functions and 5 widgets (the two secure fields' samples, the SwitchDefaults.colors factory sample
      // and the explicit samples that now pass it or a contentPadding): one more "is not an action" row and two "not in the ED0 value
      // table" rows (not traced row by row: the cause list is the same as before, only these counts moved).
      // MS4-20c (§36.2, PR #528): + one explicit sample per `animateItem` declaration (list, grid, staggered grid; `tween(300)` for each
      // spec): 3 functions and 12 widgets, no new RawCode (measured: raws unchanged).
      // Brush crossing (core level 32): + the explicit samples of `background(brush, …)`, `border(width, brush, …)` and `scale(x, y)`, and
      // BasicTextField's cursorBrush: 4 functions, 6 widgets read. Review of #576: the recognizer keeps a static `Brush.…Gradient(…)` or
      // `SolidColor(…)` argument as written (`{"code":…}`, like a state factory): the 3 samples whose brush it did not read now bind, +6 widgets,
      // and no new "matches no generated overload" row.
      // Platform locals (core level 34): + the explicit and default samples of `zIndex` and the four tab rows (the scrollable
      // ones' `scrollState = rememberScrollState()` and `minTabWidth` read): 9 functions, 35 widgets, no new RawCode (measured: raws unchanged).
      // Window insets (design §46): the 18 inset modifiers join (+18 functions) and every widget's explicit `windowInsets` / `contentWindowInsets`
      // argument is kept as written (`keptInsets`, like a brush), so the samples that carry one still bind: +54 widgets, no new raw row.
      // consumeWindowInsets(PaddingValues) joins: +1 function, its samples +3 widgets.
      // §46b: + the two `combinedClickable` samples; their `{ }` and `Role` causes are those of the other click samples (50 -> 52).
      // Dialog and Popup join (design §55): + 10 functions and 28 widgets. Four explicit samples stay RawCode on known causes: a Dialog's
      // `onDismissRequest = { }` is not an action (151 -> 153), and a Popup that passes everything matches neither overload (52 -> 54: its
      // `offset`, an IntOffset, is not in the value table, or the same `{ }`).
      // Baselines (§52): + the ten samples of alignByBaseline, alignBy, paddingFromBaseline and paddingFrom: 30 widgets, no new RawCode.
      // Design §58: + the text field with `SearchBarDefaults.inputFieldColors(…)`: 1 function, 1 widget, read whole.
      functions = 503,
      // MS4-29e: + templates over a lazy block's or a pager's index (`"Row $index"`): 2 more widgets read, "template or binding" 5 -> 3.
      // MS4-29e: + the carousels' content lambda (a `lazy:page`) and the staggered grids' item blocks: the 13 content-block raws go,
      // 43 more widgets read, and one inner cause shows: S141's `maskBorder(border = SegmentedButtonDefaults.borderStroke(..))`
      // (a BorderStroke from a defaults call is not in the value table), "matches no generated overload" 70 -> 71.
      // MS4-29e in all, measured on main after #444: widgets 973 -> 1018.
      // MS4-29f: + BorderStroke (a solid one and the `*Defaults` borders), IntrinsicSize, ToggleableState, PageSize and Long values:
      // 39 more widgets read (1018 -> 1057), "matches no generated overload" 71 -> 57, "not in the ED0 value table" 7 -> 3, and
      // "is not an action" 148 -> 150 (two samples whose next cause, an `onClick = { }`, now shows).
      // Then Painter (`rememberVectorPainter(Icons…)`, `ColorPainter(…)`) and `ColorFilter.tint(color)`: "matches no generated overload" 57 -> 52.
      // U71 (MS4-29f): a plain `val x = <expression>` before the root stays code, not RawCode: "is not a derived local" 3 -> 0
      // (the same cause in the hand-written files is pinned by the row inventory below).
      // Then `fadeIn()` / `fadeOut()` (no arguments) and `tween(300)`: "not in the ED0 value table" 3 -> 0, "matches no generated overload"
      // 52 -> 50, and the AnimatedVisibility and animateContentSize samples' content now counts: widgets 1057 -> 1072.
      // MS4-29 (slot parameter): Scaffold's two samples (S286, S287) read their `{ padding -> Column(Modifier.padding(padding)) { … } }`
      // content: widgets 1093 -> 1101, "is outside the Compose ingest subset" 2 -> 0.
      widgets = 1266,
      raws = mapOf(
        "is not a String literal, template or binding" to 3,
        "is not an action" to 153,
        "is not in the ED0 value table" to 2,
        "matches no generated overload" to 54,
        "other: `AnimatedContent(…)` is `dev.keliver.compose.animation.AnimatedContent`, which the generated catalog does not include" to 2,
        "other: `Crossfade(…)` is `dev.keliver.compose.animation.Crossfade`, which the generated catalog does not include" to 2,
      ),
    ),
    // MS4-18: the pickers'' five widgets (TimePicker, DatePicker, DateRangePicker, the two dialogs) joined TimeInput. The picker
    // states, colours and formatters are values outside the ED0 table, and a dialog's `onDismissRequest = { }` is not an action.
    "GeneratedCorpusPickers.kt" to Totals(
      // MS4-29c: the picker states (`rememberTimePickerState()` …) are `remember<X>State` code references: 14 fewer rows.
      functions = 18,
      // MS4-08: the two explicit date picker samples pass their `title` and `headline` (a slot and its Text each): 18 -> 26.
      widgets = 26,
      raws = mapOf(
        "is not an action" to 4,
      ),
    ),
    // MS4-18: the overlays' eight widgets and the item colours joined the two states' samples. A dialog's, sheet's or menu's
    // `onDismissRequest = { }` (and the search bars' `onExpandedChange`) is not an action.
    "GeneratedCorpusOverlays.kt" to Totals(
      // MS4-17b adds the tooltips' ten samples (TooltipBox, the two tooltips, their colours and position providers, TooltipState): 29/37.
      // The raw rows now differ in their causes (the popups' states, factories and scopes are values outside the ED0 table).
      // MS4-29c: the sheet/drawer/menu states are `remember<X>State` code references (the next cause, an `onClick = {}`, shows): 29/103.
      // MS4-17h (§40) adds ExposedDropdownMenuBox, its member menu, `menuAnchor` and the modern position provider (7 samples). The
      // provider's `positioning` is a call record, a value outside the ED0 table, so the three TooltipBox samples that use it stop at it
      // (MS4-29: the editor's value table reading a call record as a factory's argument).
      // MS4-29d: the position provider's `positioning` (a call record named through its alias) reads: the three TooltipBox rows are gone.
      // MS4-17h2 on top: + `exposedDropdownSize`'s two samples (an `onExpandedChange = { }` is not an action).
      // Design §58: + the search bar with `SearchBarDefaults.colors(…)`: its `onExpandedChange = { _ -> }` is not an action (25 -> 26), so
      // only the column around it counts. The explicit BottomSheetScaffold passes the new `snackbarHost`: one more slot node, whose
      // `{ state -> … }` stays code; everything else of that sample reads as before. No other sample moved (compared one by one).
      functions = 39,
      // MS4-29 (slot parameter): BottomSheetScaffold's two samples (S005, S006) read their `{ padding -> … }` content: 118 -> 126.
      // MS4-08: the explicit one passes its `sheetDragHandle` (a slot and its Text): 128.
      widgets = 130,
      raws = mapOf(
        // MS4-17i: two samples' `*Defaults` factory (a position provider, item colours) now reads; the next cause shows.
        "is not an action" to 26,
        "other: slot parameter `_` of `snackbarHost` is a state of the screen's; only a PaddingValues slot parameter is read" to 1,
      ),
    ),
    "GeneratedIconCorpus.kt" to Totals(functions = 48, widgets = 48, raws = emptyMap()),
  )

  private data class RawExpectation(val file: String, val function: String, val text: String, val reason: String)

  private data class ReadComponent(val file: String, val component: RecognizedComponent)

  private fun topLevelComposables(name: String, source: String): List<String> =
    PsiEnv.parse(name, source).declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
      .filter { function -> function.annotationEntries.any { it.shortName?.asString() == "Composable" } }
      .mapNotNull { it.name }

  private fun readFile(name: String, names: List<String>): List<ReadComponent> {
    val source = java.io.File(corpus, name).readText()
    assertEquals(names, topLevelComposables(name, source), "$name top-level composables")
    return names.map { function ->
      ReadComponent(
        name,
        Recognizer.recognizeComponentNamed(name, source, function) ?: error("could not recognize $name::$function"),
      )
    }
  }

  private fun readCorpus(): List<ReadComponent> = functions.flatMap { (name, expectedNames) -> readFile(name, expectedNames) }

  /** The outermost cause of a RawCode row, so a generated file's rows group without listing each one. */
  private fun cause(reason: String): String = listOf(
    "matches no generated overload",
    "is not in the ED0 value table",
    "is not an action",
    "is not a String literal, template or binding",
    "is not a derived local",
    "takes no trailing lambda",
    "has no value type",
    "is outside the Compose ingest subset",
    "is ambiguous",
  ).firstOrNull { it in reason } ?: "other: $reason"

  /** M3: a new sample file can never be skipped: the directory's files are exactly the ones checked. */
  @Test fun theCorpusDirectoryHoldsExactlyTheFilesThisTestChecks() {
    val onDisk = corpus.listFiles()!!.map { it.name }.filter { it.endsWith(".kt") }.toSet()
    assertEquals(functions.keys + generatedTotals.keys, onDisk, "files in $corpus")
  }

  @Test fun generatedFilesKeepTheirTotals() {
    // Every file is compared before the assertion, so a change that moves several totals is re-recorded from one run.
    val changed = mutableListOf<String>()
    for ((name, expected) in generatedTotals) {
      val source = java.io.File(corpus, name).readText()
      val names = topLevelComposables(name, source)
      // One function at a time: a RecognizedComponent keeps its whole parsed file alive.
      var widgets = 0
      val raws = sortedMapOf<String, Int>()
      for (function in names) {
        val component = Recognizer.recognizeComponentNamed(name, source, function) ?: error("could not recognize $name::$function")
        val root = component.root ?: error("$name::$function has no body")
        widgets += ComposeFixtures.widgets(root).size
        for (raw in ComposeFixtures.raws(root)) {
          raws.merge(cause(component.rawReasonByHandle[raw.handle.v] ?: error("missing RawCode reason for ${raw.text}")), 1, Int::plus)
        }
      }
      val actual = Totals(names.size, widgets, raws)
      if (expected != actual) changed += "$name totals: expected $expected but was $actual"
    }
    assertEquals(emptyList(), changed)
  }

  @Test fun everyTopLevelComposableHasOnlyTheExactKnownRawCodeGaps() {
    val reads = readCorpus()
    val actual = reads.flatMap { (file, component) ->
      ComposeFixtures.raws(component.root ?: error("$file::${component.functionName} has no body")).map { raw ->
        RawExpectation(
          file,
          component.functionName,
          raw.text,
          component.rawReasonByHandle[raw.handle.v] ?: error("missing RawCode reason for ${raw.text}"),
        )
      }
    }
    val expected = javaClass.getResourceAsStream("/dev/keliver/portal/ingest/generated-compose-raw-expectations.json")!!
      .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonArray }
      .map { row -> row.jsonArray.map { it.jsonPrimitive.content }.let { RawExpectation(it[0], it[1], it[2], it[3]) } }
    if (expected != actual) {
      // The actual inventory, in the resource's format, for review (a changed sample needs its rows re-recorded).
      val out = java.io.File("build/generated-compose-raw-actual.json")
      out.parentFile.mkdirs()
      out.writeText(
        actual.joinToString(",\n", "[\n", "\n]\n") { r ->
          kotlinx.serialization.json.JsonArray(listOf(r.file, r.function, r.text, r.reason).map { kotlinx.serialization.json.JsonPrimitive(it) }).toString()
        },
      )
      println("MS4-29: the actual RawCode inventory is in ${out.absolutePath}")
    }
    // Row by row first, so a failure names the first changed row instead of dumping both lists.
    for (i in 0 until minOf(expected.size, actual.size)) assertEquals(expected[i], actual[i], "RawCode row $i changed")
    assertEquals(expected.size, actual.size, "number of RawCode rows")
    assertEquals(expected, actual, "exact RawCode (file, function, text, reason) inventory changed")
  }

  @Test fun composeValueEditWritesBackAndUndoRestoresTheOriginalBytes() {
    val file = "InboxScreen.kt"
    val source = ComposeFixtures.INBOX_SCREEN
    val recognized = assertNotNull(Recognizer.recognize(file, source))
    val original = UiDocument("inbox", recognized.root, recognized.contract, version = 0, nextHandle = 1000)
    val text = ComposeFixtures.widgets(recognized.root).single {
      it.type.startsWith("dev.keliver.compose.material3.Text#") && it.props["fontSize"] == PropValue.Lit("c", s = "\"16sp\"")
    }
    val edited = original.apply(DocOp.SetProp(text.handle, "fontSize", PropValue.Lit("c", s = "\"20sp\""))).doc

    val outcome = WriteBack.attempt(source, edited, fileName = file, base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("Compose value write-back refused: $outcome")
    assertEquals(source.replace("fontSize = 16.sp", "fontSize = 20.sp"), merged)

    val undo = WriteBack.attempt(merged, original, fileName = file, base = edited)
    val restored = (undo as? WriteBack.Outcome.Merged)?.text ?: error("Compose value undo refused: $undo")
    assertEquals(source, restored)
  }
}
