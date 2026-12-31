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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The same-source samples (shared by the JVM and iOS pixel tests) differ only in their imports. */
class SameSourceFilesTest {
  @Test fun onlyImportsDiffer() {
    val dir = File("src/sameSourceTest/kotlin/dev/keliver/compose/core/composeui/samples")
    // MS4-20b: the animation family's pairs live in their own directory, outside the corpus the portal-ingest test
    // inventories (transition APIs are not in the ingest grammar) and outside the size harness's sample app.
    val familyDir = File("src/sameSourceTest/kotlin/dev/keliver/compose/core/composeui/animationfamily")
    fun body(f: File) = f.readLines().filterNot {
      it.startsWith("import ") ||
        it.startsWith("package ") ||
        // the formatter puts a blank line after the guest's file annotation
        it.isBlank() ||
        it.startsWith("//") ||
        it.startsWith("@file:OptIn(dev.keliver.compose.animation.core.KeliverGuestClockedAnimation") // MS4-21: guest-only
    }
    val scrollAxisDir = File("src/sameSourceTest/kotlin/dev/keliver/compose/core/composeui/scrollaxis")
    for (entry in listOf("SampleCard.kt", "SampleOrders.kt", "ItemDetail.kt", "GradientBorders.kt", "AnimatedPanel.kt", "FoundationPanel.kt", "SlotSamples.kt", "M3Panel.kt", "M3InputsPanel.kt", "M3InputsMore.kt", "M3ValueFields.kt", "OverlaysPanel.kt", "NavigationPanel.kt", "ContainersPanel.kt", "ExposedDropdownPanel.kt").map { dir to it } + (familyDir to "AnimationFamily.kt") + (familyDir to "SharedTransitionPanels.kt") + (familyDir to "SlidePanels.kt") + (scrollAxisDir to "ScrollAxisPanel.kt") + (File(dir.parentFile, "lazyheaders") to "LazyHeadersAndSpans.kt") + (File(dir.parentFile, "modifierplaces") to "ModifierPlaces.kt") + (File(dir.parentFile, "gestures") to "GestureSamples.kt") + (File(dir.parentFile, "gestures") to "PanSamples.kt") + (File(dir.parentFile, "gestures") to "ScrollBehaviorSamples.kt") + (File(dir.parentFile, "gestures") to "AnchoredSamples.kt") + (File(dir.parentFile, "movingdrawings") to "MovingDrawingPanel.kt") + (File(dir.parentFile, "movingdrawings") to "MovingDrawingMore.kt") + (File(dir.parentFile, "windows") to "WindowsAndDates.kt") + (File(dir.parentFile, "themescope") to "ThemeScopePanel.kt") + (File(dir.parentFile, "themescope") to "CapturedPanel.kt") + (File(dir.parentFile, "themescope") to "SlotStylesPanel.kt") + (File(dir.parentFile, "themescope") to "ThemedWindowsPanel.kt")) {
      val (base, sample) = entry
      assertEquals(body(File(base, "native/$sample")), body(File(base, "guest/$sample")), sample)
      val guestImports = File(base, "guest/$sample").readLines().filter { it.startsWith("import ") }
      val nativeImports = File(base, "native/$sample").readLines().filter { it.startsWith("import ") }
      // Sorted: the formatter orders imports lexically, and the rewrite changes a prefix.
      assertEquals(nativeImports.sorted(), guestImports.map { it.replace("import dev.keliver.compose.", "import androidx.compose.") }.sorted(), sample)
    }
  }

  /**
   * The iOS simulator app's copy of the sample data (GateBSampleData) is the tests' data, in the same
   * order. The app draws the core group (MS4-40 S3).
   * The file is a declared input of this task (build.gradle).
   */
  @Test fun simulatorAppDataIsTheTestData() {
    val copy = File("../keliver-compose-gateb-sample-guest/src/commonMain/kotlin/dev/keliver/compose/gateb/sample/GateBSamples.kt")
      .readText().substringAfter("object GateBSampleData")
    // Its string literals in declaration order: orders, then the card's title, quantity and tags.
    val expected = SameSourceTest.orders.flatMap { listOf(it.first, it.second) } +
      SameSourceTest.CARD_TITLE + SameSourceTest.CARD_QUANTITY + SameSourceTest.tags
    assertEquals(expected, Regex("\"([^\"]*)\"").findAll(copy).map { it.groupValues[1] }.toList())
  }
}
