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
package dev.keliver.compose.core.composeui

import androidx.compose.ui.test.ExperimentalTestApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusOverlays as nativeCorpusOverlays
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusPickers as nativeCorpusPickers
import dev.keliver.compose.core.composeui.samples.native.generatedIconCorpus as nativeIconCorpus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-05a, the oracle over the generated corpus: every sample of the generated same-source corpus
 * (keliver-compose-generator's CorpusEmit.kt: per lock entry of the core group, an all-defaults and an
 * all-explicit call, and each remote object created) is rendered natively on Compose and as a guest
 * through the real protocol into the generated host renderers; the two images must not differ in one
 * pixel. One parameterised test (the corpus is a list, not a method per sample), shared by the JVM and
 * the iOS simulator like [SameSourceTest].
 *
 * A sample that differs is never hidden: it goes into [KNOWN_DIFFERENCES] with the widget and a reason,
 * and each is a follow-up. The test fails on a difference not listed there, and on a listed one that now
 * renders equal (the list may only shrink).
 */
@OptIn(ExperimentalTestApi::class)
class CorpusTest {
  @Test fun everySampleRendersTheSamePixelsAsNativeCompose() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform (the nightly runs it; KELIVER_IOS_CORPUS=1)")
    // Core's samples, then the optional groups' (SIZE_OPTIONS step 3: what moved out of core is sampled in the group's own file), then the icons'.
    val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
    val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus
    assertEquals(native.map { it.id }, guest.map { it.id }, "the two generated copies list the same samples in the same order")
    val results = mutableListOf<Pair<String, String>>()
    val blank = mutableListOf<String>()
    val nativeHashes = mutableMapOf<String, Int>()
    // MS4-05b: the semantics oracle reads the same rendering (one pass, not two): unmerged trees, native vs guest.
    val semantics = mutableListOf<Pair<String, SemanticsResult>>()
    for (i in native.indices) {
      val id = native[i].id
      val outcome = try {
        val o = differences(i, native[i], guest[i])
        if (!o.drew) blank += id
        nativeHashes[id] = o.nativeHash
        semantics += id to SemanticsResult(o.nativeSemantics, o.guestSemantics)
        if (o.pixels == 0) "equal" else "${o.pixels} differing pixels"
      } catch (e: Throwable) {
        "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
      }
      results += id to outcome
    }
    writeArtifact("corpus/results.txt", results.joinToString("\n") { "${it.first}: ${it.second}" }.encodeToByteArray())
    writeArtifact("corpus/blank.txt", blank.joinToString("\n").encodeToByteArray())
    // MS4-33: the golden results, one line per sample with both verdicts, in the format of the Android run's (goldenLine).
    // The control's two rows are control.tsv (theOracleSeesADifference).
    val semanticsById = semantics.toMap()
    val golden = results.map { (id, text) ->
      val pixel = when {
        text == "equal" -> "equal"
        text.startsWith("failed:") -> text
        else -> "differ: ${text.removeSuffix(" differing pixels")} pixels"
      }
      goldenLine(id, pixel, semanticsById[id]?.let { semanticsVerdict(it.difference) } ?: "not compared: the sample failed to render")
    }
    writeArtifact("corpus/golden.tsv", golden.joinToString("\n").encodeToByteArray())
    writeArtifact("corpus/semantics.txt", semantics.joinToString("\n") { (id, r) -> "$id: ${r.difference.ifEmpty { "equal" }}" }.encodeToByteArray())
    // A known difference excuses differing pixels only: a sample on the list that fails to render still fails.
    val unexpected = results.filter { it.second != "equal" && (it.first !in KNOWN_DIFFERENCES || it.second.startsWith("failed:")) }
      .map { "${it.first}: ${it.second}" }
    val nowEqual = results.filter { it.second == "equal" && it.first in KNOWN_DIFFERENCES }.map { it.first }
    val unknown = KNOWN_DIFFERENCES.keys.filter { id -> native.none { it.id == id } }
    // H2b: an explicit sample must look different from its defaults sample, or its arguments are not observable
    // (a host that dropped them all would still match). The exceptions are listed, with why.
    // The no-wrap sample (softWrap = false) is held to it too: if the text ever got short enough not to wrap, it would show nothing.
    val unobserved = native.map { it.id }.filter { it.endsWith("#explicit") || it.endsWith("#nowrap") }.filter { sample ->
      val defaults = sample.removeSuffix("#explicit").removeSuffix("#nowrap") + "#defaults"
      nativeHashes[defaults] != null && nativeHashes[defaults] == nativeHashes[sample]
    }
    println("corpus: ${results.size} samples, ${results.count { it.second == "equal" }} equal, ${KNOWN_DIFFERENCES.size} known differences, ${blank.size} draw nothing, ${unobserved.size} explicit samples look like their defaults")
    // The semantics oracle (SemanticsOracle): no expected differences for the generated corpus. A sample that failed to render is reported above.
    val semanticsProblems = checkSemantics(semantics, EXPECTED_SEMANTICS_DIFFERENCES)
    println("semantics corpus: ${semantics.size} samples, ${semantics.count { it.second.difference.isEmpty() }} equal, ${EXPECTED_SEMANTICS_DIFFERENCES.size} expected differences")
    assertEquals(emptyList(), semanticsProblems, "samples whose unmerged semantics trees differ between native Compose and the guest")
    assertEquals(emptyList(), unexpected, "samples that differ between native Compose and the generated guest, and are not in the known-differences list")
    assertEquals(emptyList(), nowEqual, "known differences that now render equal: remove them from the list")
    assertEquals(emptyList(), unknown, "known differences that name no sample")
    // A sample that draws nothing proves nothing: the exact list is asserted, so a new one cannot slip in
    // and a fixed one must leave the list.
    assertEquals(EXPECTED_BLANK.keys.sorted(), blank.sorted(), "the samples that draw nothing on the native side (EXPECTED_BLANK, with why)")
    assertEquals(UNOBSERVABLE.keys.sorted(), unobserved.sorted(), "explicit samples that look like their defaults sample (UNOBSERVABLE, with why)")
  }

  /** The oracle sees a difference: a native sample against a guest sample of another mode must not match. */
  @Test fun theOracleSeesADifference() {
    if (!corpusEnabled()) return
    val native = nativeCorpus
    val guest = guestCorpus
    val a = native.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#defaults") && "contentAlignment" in it.id }
    val b = guest.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#explicit") && "contentAlignment" in it.id }
    assertTrue(a >= 0 && b >= 0, "the Box samples exist")
    val pixelControl = differences(a, native[a], guest[b])
    assertTrue(pixelControl.pixels > 0, "a different guest sample must differ from the native one")
    // MS4-33's control, the semantics side: a host that drops an Icon's content description draws the same pixels, and the trees differ.
    val icon = native.indexOfFirst { it.id.startsWith("Icon(imageVector,") && it.id.endsWith("#explicit") }
    assertTrue(icon >= 0, "the Icon sample exists")
    val semanticsControl = renderPair(icon, native[icon], guest[icon], HostFault.IconDropsContentDescription, artifacts = "corpus-control")
    assertTrue(semanticsControl.pixels == 0, "the fault changes no pixel of the Icon sample")
    val semanticsDiff = SemanticsOracle.difference(semanticsControl.nativeSemantics, semanticsControl.guestSemantics)
    assertTrue(semanticsDiff.isNotEmpty(), "the semantics trees of the faulty host and native Compose must differ")
    writeArtifact(
      "corpus/control.tsv",
      listOf(
        goldenLine("control: ${native[a].id} (native) against ${guest[b].id} (guest)", pixelVerdict(pixelControl.pixels), semanticsVerdict(SemanticsOracle.difference(pixelControl.nativeSemantics, pixelControl.guestSemantics))),
        goldenLine("control: ${native[icon].id} against a host that drops contentDescription", pixelVerdict(semanticsControl.pixels), semanticsVerdict(semanticsDiff)),
      ).joinToString("\n").encodeToByteArray(),
    )
  }

  /**
   * MS4-05a's host-fault canary: a host whose renderer drops one property must make the corpus FAIL on
   * exactly the samples that set it. Each fault runs the samples of its widget (plus a Box and a Spacer
   * as controls, which the fault does not touch): EVERY sample that sets the property differs, the rest
   * stay equal. One fault per widget family: text, surface, icon, divider, the row and column layouts, and Material 3's
   * button, chip, card and list item colours and a progress track colour.
   * If a fault went unseen, the samples could not see a host bug.
   */
  @Test fun aHostThatDropsAPropertyMakesTheCorpusFail() {
    if (!corpusEnabled()) return
    val native = nativeCorpus
    val guest = guestCorpus
    val problems = mutableListOf<String>()
    // The guest's picture without any fault, per sample: a sample that is a known difference from native anyway (an infinite
    // animation drawn in another clock phase) shows a fault by changing from this one, not by differing from native.
    // It is captured TWICE, and the two must agree: the method is only sound if one sample's guest picture repeats.
    val baseline = mutableMapOf<Int, Int>()
    fun baselineOf(i: Int): Int = baseline.getOrPut(i) {
      val first = differences(i, native[i], guest[i]).guestHash
      val second = differences(i, native[i], guest[i]).guestHash
      if (first != second) problems += "${native[i].id}: the guest picture is not repeatable (two fault-free captures differ), so a fault cannot be told from the baseline"
      first
    }
    for ((fault, widget, setsIt) in FAULTS) {
      val indices = native.indices.filter { i -> native[i].id.startsWith("$widget(") || native[i].id.startsWith("Box(") || native[i].id.startsWith("Spacer(") }
      val differing = indices.filter { i ->
        val faulty = differences(i, native[i], guest[i], fault)
        if (native[i].id in KNOWN_DIFFERENCES) {
          faulty.guestHash != baselineOf(i)
        } else {
          faulty.pixels != 0
        }
      }.map { native[it].id }
      val seen = differing.filter { it.startsWith("$widget(") }
      // EVERY sample of the widget the fault targets must show it (not any one of them).
      val targeted = indices.map { native[it].id }.filter { id -> id.startsWith("$widget(") && setsIt.any { it in id } }
      if (targeted.isEmpty()) problems += "$fault: $widget has no samples for $setsIt"
      (targeted - seen.toSet()).takeIf { it.isNotEmpty() }?.let { problems += "$fault: the corpus must see the fault in every sample of $widget that sets the property ($setsIt); missed $it, saw $seen" }
      // A known-difference sample the fault does not target (the indeterminate indicator's defaults sample, with no trackColor)
      // must equal its baseline under the fault, or the baseline comparison would "see" a fault that is not there.
      seen.filter { it in KNOWN_DIFFERENCES && it !in targeted }.takeIf { it.isNotEmpty() }?.let { problems += "$fault: untargeted known-difference samples changed from their baseline: $it" }
      differing.filter { !it.startsWith("$widget(") }.takeIf { it.isNotEmpty() }?.let { problems += "$fault: the controls (a Box and a Spacer) are not affected by it, but $it differ" }
    }
    assertEquals(emptyList(), problems)
  }

  // The harness is shared with the semantics oracle and Google's samples (CorpusHarness.kt, MS4-05b).
  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  private fun differences(index: Int, native: CorpusEntry, guest: CorpusEntry, fault: HostFault? = null): PairOutcome =
    renderPair(index, native, guest, fault, features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1))

  private companion object {

    /**
     * MS4-16's indeterminate progress indicators run an infinite animation, so the picture depends on the phase
     * the clock is in when it is taken. The corpus draws the native copy first and the guest's through the protocol
     * afterwards, so the two are in different phases (the differing-pixel counts were 56 to 239 across the indicators and
     * builds; one guest picture does repeat between two captures, which the canary asserts). M3Progress (same-source pair, clock paused) pins that the two draw the same picture in the same
     * phase. Follow-up: a corpus sample mode that pauses the clock (MS4-05b).
     */
    fun indeterminateProgress(): Map<String, String> = listOf(
      "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#defaults",
      "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#explicit",
      "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#defaults",
      "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#explicit",
    ).associateWith { "an infinite animation: native and guest are drawn in different clock phases; pinned equal with the clock paused by M3Progress (SameSourceTest)" }

    /**
     * The corpus's known differences (see [CorpusTest]): a sample id (`<declaration>#<mode>`) → what was
     * seen and the widget it belongs to. Each is a follow-up. Listed: the indeterminate progress indicators (an
     * infinite animation; pinned equal by SameSourceTest's M3Progress) and PullToRefreshBox's refreshing indicator
     * (the same spinning arc; its refreshing frame is not yet pinned with the clock paused).
     */
    val KNOWN_DIFFERENCES: Map<String, String> = indeterminateProgress() + mapOf(
      "PullToRefreshBox(isRefreshing,onRefresh,modifier,state,contentAlignment,indicator,content)#defaults" to
        "isRefreshing = true draws the host's refreshing indicator, a spinning arc (an infinite animation, 33 pixels of the arc): native and guest " +
        "are drawn in different clock phases, as for the indeterminate progress indicators. ContainersTest pins the held-pull and end frames equal " +
        "with the clock under its hand (MS4-18)",
    )

    /** The generated corpus's semantics differences (sample id → the oracle's exact difference text). None today. */
    val EXPECTED_SEMANTICS_DIFFERENCES: Map<String, String> = mapOf()

    /** The samples whose native image is one colour (nothing drawn), each with why. Asserted exactly. */
    val EXPECTED_BLANK: Map<String, String> = listOf(
      "AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "ColumnScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "RowScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
    ).associateWith {
      "visible = false is the opposite of the defaults sample's true, so the content is hidden: a host that ignores `visible` draws it and the sample differs. " +
        "The enter and exit transitions are not run (a follow-up: a sample that toggles visibility)"
    } + mapOf(
      "ExposedDropdownMenuBoxScope.exposedDropdownSize(matchAnchorWidth)#defaults" to "it sizes the menu it modifies, and the sample's box is closed (nothing drawn); " +
        "ExposedDropdownTest's ExposedDropdownDefaultsPanel opens both menus and compares them pixel by pixel (MS4-17h2)",
      "DropdownMenu(expanded,onDismissRequest,modifier,offset,scrollState,properties,shape,containerColor,tonalElevation,shadowElevation,border,content)#explicit" to
        "expanded = false is the opposite of the defaults sample's true, so the menu is closed: a host that ignores `expanded` opens it and the sample " +
        "differs. Its styling arguments are seen by OverlaysTest's open menu (MS4-18)",
      "Tab(selected,onClick,modifier,enabled,text,icon,selectedContentColor,unselectedContentColor,interactionSource)#defaults" to
        "`text` and `icon` default to null and a Tab draws no background of its own, so the tab is empty; the explicit sample passes both (MS4-18)",
    )

    /** The explicit samples whose native image equals their defaults sample's, each with why. Asserted exactly. */
    val UNOBSERVABLE: Map<String, String> = run {
      val semantic = "draws nothing: a semantics, focus, visibility or click argument; the host tests (FocusTest, PressSignalTest, the frame hooks) cover its effect"
      val layout = "the hosted box wraps a 24 x 16 dp child, so a wrap-content alignment or an aspect ratio finds no extra room to show; a sample in a larger frame is a follow-up (MS4-05b)"
      val scroll = "the content fits, so it does not scroll; a scrolling sample is a follow-up (MS4-05b)"
      val animation = "no size change happens, so the animation spec and the alignment have nothing to animate; a follow-up that changes the size"
      val popup = "the tooltip is a popup, which this corpus's capture of the slot does not include (the anchor is all it draws); TooltipsTest draws both tooltips " +
        "and compares them pixel by pixel (MS4-17b)"
      mapOf(
        "BasicAlertDialog(onDismissRequest,modifier,properties,content)#explicit" to "its only crossing argument is the modifier (`properties` does not cross), and the " +
          "dialog centres its content, so a padding with no background moves nothing; a follow-up with a background modifier (MS4-05b)",
        "ExposedDropdownMenuBoxScope.menuAnchor(type,enabled)#explicit" to "the anchor draws nothing itself: it tells the menu where its field is and makes the field open it; " +
          "ExposedDropdownTest draws the open menu at the anchor and compares it pixel by pixel, and its taps reach the guest (MS4-17h)",
        "TooltipScope.PlainTooltip(modifier,caretShape,maxWidth,shape,contentColor,containerColor,tonalElevation,shadowElevation,content)#explicit" to popup,
        "TooltipScope.RichTooltip(modifier,title,action,caretShape,maxWidth,shape,colors,tonalElevation,shadowElevation,text)#explicit" to popup,
        "animateContentSize(animationSpec,alignment,finishedListener)#explicit" to animation,
        "animateContentSize(animationSpec,finishedListener)#explicit" to animation,
        "aspectRatio(ratio,matchHeightConstraintsFirst)#explicit" to layout,
        "clickable(enabled,onClickLabel,role,interactionSource,onClick)#explicit" to semantic,
        "focusable(enabled,interactionSource)#explicit" to semantic,
        "horizontalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
        "onFirstVisible(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
        "onVisibilityChanged(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
        "selectable(selected,enabled,role,interactionSource,onClick)#explicit" to semantic,
        "toggleable(value,enabled,role,interactionSource,onValueChange)#explicit" to semantic,
        "triStateToggleable(state,enabled,role,interactionSource,onClick)#explicit" to semantic,
        "verticalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
        "wrapContentHeight(align,unbounded)#explicit" to layout,
        "wrapContentSize(align,unbounded)#explicit" to layout,
        "wrapContentWidth(align,unbounded)#explicit" to layout,
      )
    }

    /** The canary's faults: the fault, the widget it is in, and the explicit-sample parts that set the property. */
    val FAULTS: List<Triple<HostFault, String, List<String>>> = listOf(
      Triple(HostFault.TextIgnoresColor, "Text", listOf("#explicit")),
      // The fault wraps the plain Surface's renderer only (the clickable, selectable and toggleable ones are other widgets).
      Triple(HostFault.SurfaceIgnoresContentColor, "Surface", listOf("(modifier,shape,color,contentColor,tonalElevation,shadowElevation,border,content)#explicit")),
      // The ImageVector overload only: the painter one is another widget (GenIcon2), which the fault does not wrap.
      Triple(HostFault.IconIgnoresTint, "Icon", listOf("(imageVector,contentDescription,modifier,tint)#explicit")),
      Triple(HostFault.DividerIgnoresColor, "HorizontalDivider", listOf("#explicit")),
      Triple(HostFault.RowIgnoresArrangement, "Row", listOf("#explicit")),
      Triple(HostFault.ColumnIgnoresArrangement, "Column", listOf("#explicit")),
      // Material 3 (M3 of the review of #388): the colour arguments of buttons, chips, cards, list items and a progress track.
      Triple(HostFault.ButtonIgnoresColors, "Button", listOf("#explicit")),
      Triple(HostFault.AssistChipIgnoresColors, "AssistChip", listOf("#explicit")),
      Triple(HostFault.CardIgnoresColors, "Card", listOf("(modifier,shape,colors,elevation,border,content)#explicit")),
      Triple(HostFault.ListItemIgnoresColors, "ListItem", listOf("#explicit")),
      Triple(HostFault.LinearProgressIgnoresTrackColor, "LinearProgressIndicator", listOf("#explicit")),
    )
  }
}
