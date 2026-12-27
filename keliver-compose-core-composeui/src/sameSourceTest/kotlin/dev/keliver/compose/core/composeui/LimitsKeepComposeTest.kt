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

import androidx.compose.foundation.layout.Arrangement as NativeArrangement
import androidx.compose.foundation.layout.Box as NativeBox
import androidx.compose.foundation.layout.Column as NativeColumn
import androidx.compose.foundation.layout.PaddingValues as NativePaddingValues
import androidx.compose.foundation.layout.Row as NativeRow
import androidx.compose.foundation.layout.WindowInsets as NativeWindowInsets
import androidx.compose.foundation.layout.asPaddingValues as nativeAsPaddingValues
import androidx.compose.foundation.layout.fillMaxSize as nativeFillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth as nativeFillMaxWidth
import androidx.compose.foundation.layout.height as nativeHeight
import androidx.compose.foundation.layout.requiredWidth as nativeRequiredWidth
import androidx.compose.foundation.lazy.grid.GridCells as NativeGridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid as NativeVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar as NativeLargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar as NativeMediumTopAppBar
import androidx.compose.material3.PrimaryScrollableTabRow as NativePrimaryScrollableTabRow
import androidx.compose.material3.Scaffold as NativeScaffold
import androidx.compose.material3.SegmentedButton as NativeSegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults as NativeSegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow as NativeSegmentedRow
import androidx.compose.material3.Tab as NativeTab
import androidx.compose.material3.Text as NativeText
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel as NativeHeroCarousel
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel as NativeBrowseCarousel
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel as NativeUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState as nativeCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier as NativeModifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag as nativeTestTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp as nativeDp
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.WindowInsets
import dev.keliver.compose.foundation.layout.asPaddingValues
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.material3.LargeTopAppBar
import dev.keliver.compose.material3.MediumTopAppBar
import dev.keliver.compose.material3.PrimaryScrollableTabRow
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.SegmentedButton
import dev.keliver.compose.material3.SegmentedButtonDefaults
import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.carousel.HorizontalCenteredHeroCarousel
import dev.keliver.compose.material3.carousel.HorizontalMultiBrowseCarousel
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.ui.LayoutDirection as HostLayoutDirection
import dev.keliver.ui.UiConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow

/** The widgets whose numbers the host limits ([HugeSizesTest]) lay an ordinary screen out as plain Compose does: each child, where and how large. */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class LimitsKeepComposeTest {
  @Test fun aBrowseCarousel() = same(
    {
      NativeBrowseCarousel(
        nativeCarouselState { 9 },
        186.nativeDp,
        NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG),
        itemSpacing = 8.nativeDp,
        contentPadding = NativePaddingValues(horizontal = 16.nativeDp),
      ) { NativeItem(it) }
    },
    {
      HorizontalMultiBrowseCarousel(
        rememberCarouselState { 9 },
        186.dp,
        Modifier.height(100.dp).testTag(TAG),
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) { Item(it) }
    },
  )

  @Test fun anUncontainedCarousel() = same(
    {
      NativeUncontainedCarousel(
        nativeCarouselState { 9 },
        186.nativeDp,
        NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG),
        itemSpacing = 8.nativeDp,
        contentPadding = NativePaddingValues(horizontal = 16.nativeDp),
      ) { NativeItem(it) }
    },
    {
      HorizontalUncontainedCarousel(
        rememberCarouselState { 9 },
        186.dp,
        Modifier.height(100.dp).testTag(TAG),
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) { Item(it) }
    },
  )

  @Test fun aHeroCarousel() = same(
    {
      NativeHeroCarousel(
        nativeCarouselState { 9 },
        NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG),
        itemSpacing = 8.nativeDp,
        contentPadding = NativePaddingValues(horizontal = 16.nativeDp),
      ) { NativeItem(it) }
    },
    {
      HorizontalCenteredHeroCarousel(
        rememberCarouselState { 9 },
        Modifier.height(100.dp).testTag(TAG),
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) { Item(it) }
    },
  )

  /** A screen that measures first has a width of 0 for one frame; Compose draws an item or a few. */
  @Test fun aBrowseCarouselOfItemsOfNoWidth() = same(
    { NativeBrowseCarousel(nativeCarouselState { 2_000 }, 0.nativeDp, NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG)) { NativeItem(it) } },
    { HorizontalMultiBrowseCarousel(rememberCarouselState { 2_000 }, 0.dp, Modifier.height(100.dp).testTag(TAG)) { Item(it) } },
  )

  @Test fun anUncontainedCarouselOfItemsOfNoWidth() = same(
    { NativeUncontainedCarousel(nativeCarouselState { 2_000 }, 0.nativeDp, NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG)) { NativeItem(it) } },
    { HorizontalUncontainedCarousel(rememberCarouselState { 2_000 }, 0.dp, Modifier.height(100.dp).testTag(TAG)) { Item(it) } },
  )

  /** Never hundreds of items, with a spacing and a padding too; a hero carousel, which Compose cannot lay out, keeps its room. */
  @Test fun noWidthIsNeverHundredsOfItems() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      for (spacing in listOf(-8, 0, 8)) {
        for (padding in listOf(0, 16)) {
          val around = PaddingValues(horizontal = padding.dp)
          val browse = guestLayout {
            HorizontalMultiBrowseCarousel(rememberCarouselState { 2_000 }, 0.dp, Modifier.height(100.dp).testTag(TAG), itemSpacing = spacing.dp, contentPadding = around) { Item(it) }
          }
          val uncontained = guestLayout {
            HorizontalUncontainedCarousel(rememberCarouselState { 2_000 }, 0.dp, Modifier.height(100.dp).testTag(TAG), itemSpacing = spacing.dp, contentPadding = around) { Item(it) }
          }
          val hero = guestLayout {
            HorizontalCenteredHeroCarousel(rememberCarouselState { 2_000 }, Modifier.height(100.dp).testTag(TAG), maxItemWidth = 0.dp, itemSpacing = spacing.dp, contentPadding = around) { Item(it) }
          }
          assertTrue(browse.size < 20, "browse, spacing $spacing, padding $padding: ${browse.size}")
          assertTrue(uncontained.size < 20, "uncontained, spacing $spacing, padding $padding: ${uncontained.size}")
          // The carousel itself, as wide and as high as the others, and no item.
          assertEquals(browse.filter { it.startsWith(TAG) }, hero, "hero, spacing $spacing, padding $padding")
        }
      }
    }
    assertEquals(0, said.count { "maxItemWidth" in it }, said.joinToString("\n"))
    assertEquals(1, reportsOfHero((-1).dp).size)
    assertEquals(1, reportsOfHero(0.5.dp).size)
  }

  private fun reportsOfHero(largest: Dp): List<String> {
    val said = mutableListOf<String>()
    quietly(said::add) { guestLayout { HorizontalCenteredHeroCarousel(rememberCarouselState { 9 }, Modifier.height(100.dp), maxItemWidth = largest) { Item(it) } } }
    return said
  }

  /** An item of an unspecified width has none, and so its spacing takes away no more than that of an item of 0. */
  @Test fun anUnspecifiedWidthWithANegativeSpacing() {
    val carousels = listOf<@Composable (Dp) -> Unit>(
      { w -> HorizontalMultiBrowseCarousel(rememberCarouselState { 2_000 }, w, Modifier.height(100.dp).testTag(TAG), itemSpacing = (-8).dp) { Item(it) } },
      { w -> HorizontalUncontainedCarousel(rememberCarouselState { 2_000 }, w, Modifier.height(100.dp).testTag(TAG), itemSpacing = (-8).dp) { Item(it) } },
    )
    for (carousel in carousels) {
      val said = mutableListOf<String>()
      quietly(said::add) { assertEquals(guestLayout { carousel(0.dp) }, guestLayout { carousel(Dp.Unspecified) }) }
      assertEquals(1, said.count { "overlap" in it }, said.joinToString("\n"))
      said.clear()
      quietly(said::add) { guestLayout { carousel(Dp.Unspecified) } }
      assertEquals(1, said.count { "overlap" in it }, said.joinToString("\n"))
    }
  }

  /** From the 0 of a screen's first frame to the width it measured: as a carousel that had it from the start. */
  @Test fun aHeroCarouselWhoseWidthComesLater() {
    val width = mutableStateOf(0)
    same(
      { NativeHeroCarousel(nativeCarouselState { 9 }, NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG), maxItemWidth = 200.nativeDp, itemSpacing = 8.nativeDp) { NativeItem(it) } },
      { HorizontalCenteredHeroCarousel(rememberCarouselState { 9 }, Modifier.height(100.dp).testTag(TAG), maxItemWidth = width.value.dp, itemSpacing = 8.dp) { Item(it) } },
      later = { width.value = 200 },
    )
  }

  @Test fun aCarouselPaddedByInsets() = same(
    {
      NativeUncontainedCarousel(
        nativeCarouselState { 9 },
        186.nativeDp,
        NativeModifier.nativeHeight(100.nativeDp).nativeTestTag(TAG),
        contentPadding = NativeWindowInsets(left = 24.nativeDp, right = 10.nativeDp).nativeAsPaddingValues(),
      ) { NativeItem(it) }
    },
    {
      HorizontalUncontainedCarousel(
        rememberCarouselState { 9 },
        186.dp,
        Modifier.height(100.dp).testTag(TAG),
        contentPadding = WindowInsets(left = 24.dp, right = 10.dp).asPaddingValues(),
      ) { Item(it) }
    },
  )

  @Test fun aCarouselPaddedByAScaffold() = same(
    {
      NativeScaffold(topBar = { NativeMediumTopAppBar({ NativeText("title") }) }) { inner ->
        NativeBrowseCarousel(nativeCarouselState { 9 }, 186.nativeDp, NativeModifier.nativeHeight(300.nativeDp).nativeTestTag(TAG), contentPadding = inner) { NativeItem(it) }
      }
    },
    {
      Scaffold(topBar = { MediumTopAppBar({ Text("title") }) }) { inner ->
        HorizontalMultiBrowseCarousel(rememberCarouselState { 9 }, 186.dp, Modifier.height(300.dp).testTag(TAG), contentPadding = inner) { Item(it) }
      }
    },
  )

  @Test fun carouselsFromRightToLeft() = same(
    {
      val padding = NativePaddingValues(start = 40.nativeDp, end = 10.nativeDp)
      NativeBrowseCarousel(nativeCarouselState { 9 }, 186.nativeDp, NativeModifier.nativeHeight(60.nativeDp).nativeTestTag(TAG), contentPadding = padding) { NativeItem(it) }
      NativeUncontainedCarousel(nativeCarouselState { 9 }, 186.nativeDp, NativeModifier.nativeHeight(60.nativeDp).nativeTestTag(TAG), contentPadding = padding) { NativeItem(it) }
      NativeHeroCarousel(nativeCarouselState { 9 }, NativeModifier.nativeHeight(60.nativeDp).nativeTestTag(TAG), contentPadding = padding) { NativeItem(it) }
    },
    {
      val padding = PaddingValues(start = 40.dp, end = 10.dp)
      HorizontalMultiBrowseCarousel(rememberCarouselState { 9 }, 186.dp, Modifier.height(60.dp).testTag(TAG), contentPadding = padding) { Item(it) }
      HorizontalUncontainedCarousel(rememberCarouselState { 9 }, 186.dp, Modifier.height(60.dp).testTag(TAG), contentPadding = padding) { Item(it) }
      HorizontalCenteredHeroCarousel(rememberCarouselState { 9 }, Modifier.height(60.dp).testTag(TAG), contentPadding = padding) { Item(it) }
    },
    direction = LayoutDirection.Rtl,
  )

  @Test fun aSegmentedRow() = same(
    {
      NativeSegmentedRow(NativeModifier.nativeTestTag(TAG)) {
        repeat(3) { NativeSegmentedButton(it == 1, {}, NativeSegmentedButtonDefaults.itemShape(it, 3)) { NativeText("choice $it") } }
      }
    },
    {
      SingleChoiceSegmentedButtonRow(Modifier.testTag(TAG)) {
        repeat(3) { SegmentedButton(it == 1, {}, SegmentedButtonDefaults.itemShape(it, 3)) { Text("choice $it") } }
      }
    },
  )

  @Test fun anAdaptiveGrid() = same(
    {
      NativeVerticalGrid(
        NativeGridCells.Adaptive(100.nativeDp),
        NativeModifier.nativeHeight(300.nativeDp).nativeTestTag(TAG),
        horizontalArrangement = NativeArrangement.spacedBy(8.nativeDp),
        verticalArrangement = NativeArrangement.spacedBy((-2).nativeDp),
      ) { items(14) { NativeText("cell $it", NativeModifier.nativeFillMaxWidth()) } }
    },
    {
      LazyVerticalGrid(
        GridCells.Adaptive(100.dp),
        Modifier.height(300.dp).testTag(TAG),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy((-2).dp),
      ) { items(14) { Text("cell $it", Modifier.fillMaxWidth()) } }
    },
  )

  @Test fun aScrollableTabRow() = same(
    {
      NativePrimaryScrollableTabRow(1, NativeModifier.nativeTestTag(TAG)) {
        repeat(5) { NativeTab(it == 1, {}, text = { NativeText("tab number $it") }) }
      }
    },
    {
      PrimaryScrollableTabRow(1, Modifier.testTag(TAG)) {
        repeat(5) { Tab(it == 1, {}, text = { Text("tab number $it") }) }
      }
    },
  )

  @Test fun aMediumAppBar() = same(
    { NativeMediumTopAppBar({ NativeText("title") }, NativeModifier.nativeTestTag(TAG), navigationIcon = { NativeText("back") }, actions = { NativeText("more") }) },
    { MediumTopAppBar({ Text("title") }, Modifier.testTag(TAG), navigationIcon = { Text("back") }, actions = { Text("more") }) },
  )

  @Test fun aLargeAppBar() = same(
    { NativeLargeTopAppBar({ NativeText("title") }, NativeModifier.nativeTestTag(TAG), navigationIcon = { NativeText("back") }, actions = { NativeText("more") }) },
    { LargeTopAppBar({ Text("title") }, Modifier.testTag(TAG), navigationIcon = { Text("back") }, actions = { Text("more") }) },
  )

  /** The other spacings the host limits. */
  @Test fun aRowAndAColumnWithSpacing() = same(
    {
      NativeColumn(NativeModifier.nativeTestTag(TAG), NativeArrangement.spacedBy(12.nativeDp)) {
        NativeRow(horizontalArrangement = NativeArrangement.spacedBy((-4).nativeDp)) { repeat(3) { NativeText("a$it") } }
        repeat(3) { NativeText("b$it") }
      }
    },
    {
      Column(Modifier.testTag(TAG), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) { repeat(3) { Text("a$it") } }
        repeat(3) { Text("b$it") }
      }
    },
  )

  /** An unspecified height of an app bar is its default, also where the other height is on the wrong side of that. */
  @Test fun anAppBarWithOneHeight() {
    fun bars(collapsed: Dp, expanded: Dp): List<List<String>> = listOf(
      guestLayout { MediumTopAppBar({ Text("title") }, Modifier.testTag(TAG), collapsedHeight = collapsed, expandedHeight = expanded) },
      guestLayout { LargeTopAppBar({ Text("title") }, Modifier.testTag(TAG), collapsedHeight = collapsed, expandedHeight = expanded) },
    )
    fun native(collapsed: Int, medium: Int, large: Int): List<List<String>> = listOf(
      nativeLayout {
        NativeMediumTopAppBar({ NativeText("title") }, NativeModifier.nativeTestTag(TAG), collapsedHeight = collapsed.nativeDp, expandedHeight = medium.nativeDp)
      },
      nativeLayout {
        NativeLargeTopAppBar({ NativeText("title") }, NativeModifier.nativeTestTag(TAG), collapsedHeight = collapsed.nativeDp, expandedHeight = large.nativeDp)
      },
    )
    val said = mutableListOf<String>()
    quietly(said::add) {
      // Compose's own defaults: 64 dp, and 112 or 152 dp.
      assertEquals(native(64, 112, 152), bars(Dp.Unspecified, Dp.Unspecified))
      assertEquals(native(40, 112, 152), bars(40.dp, Dp.Unspecified))
      assertEquals(native(64, 100, 100), bars(Dp.Unspecified, 100.dp))
      assertEquals(emptyList(), said)
      assertEquals(native(200, 200, 200), bars(200.dp, Dp.Unspecified))
      assertEquals(native(64, 64, 64), bars(Dp.Unspecified, 50.dp))
    }
    assertEquals(1, said.size, said.joinToString("\n"))
  }

  /** A new composition with the same padding measures nothing again, and a carousel of no width is not a mistake to report. */
  @Test fun theRoomOfACarousel() {
    @Composable
    fun room(padding: Int) = NativeModifier.roomForItems(PaddingValues(padding.dp).toCompose())
    val rooms = mutableListOf<NativeModifier>()
    runComposeUiTest {
      setContent { for (padding in listOf(8, 8, 9)) rooms += room(padding) }
      waitForIdle()
    }
    assertEquals(rooms[0], rooms[1])
    assertNotEquals(rooms[0], rooms[2])
    fun reports(width: Int): Int {
      val said = mutableListOf<String>()
      quietly(said::add) {
        runComposeUiTest {
          setContent { NativeBox(NativeModifier.nativeRequiredWidth(width.nativeDp).then(room(8))) }
          waitForIdle()
        }
      }
      return said.size
    }
    assertEquals(0, reports(0))
    assertEquals(1, reports(6))
    assertEquals(0, reports(40))
  }

  @Composable
  private fun NativeItem(index: Int) = NativeText("item $index", NativeModifier.nativeFillMaxSize())

  @Composable
  private fun Item(index: Int) = Text("item $index", Modifier.fillMaxSize())

  /** [later]: what the guest's screen changes once it is drawn. */
  private fun same(
    native: @Composable () -> Unit,
    guest: @Composable () -> Unit,
    direction: LayoutDirection = LayoutDirection.Ltr,
    later: (() -> Unit)? = null,
  ) {
    val expected = nativeLayout(direction, native)
    assertTrue(expected.size in 2..30, "plain Compose: $expected")
    val said = mutableListOf<String>()
    quietly(said::add) { assertEquals(expected.joinToString("\n"), guestLayout(direction, later, guest).joinToString("\n")) }
    assertEquals(emptyList(), said)
  }

  private fun nativeLayout(direction: LayoutDirection = LayoutDirection.Ltr, content: @Composable () -> Unit): List<String> {
    var found = emptyList<String>()
    runComposeUiTest {
      setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f), LocalLayoutDirection provides direction) { MaterialTheme { NativeColumn { content() } } }
      }
      waitForIdle()
      found = layoutOfNodes()
    }
    return found
  }

  private fun guestLayout(
    direction: LayoutDirection = LayoutDirection.Ltr,
    later: (() -> Unit)? = null,
    content: @Composable () -> Unit,
  ): List<String> {
    var found = emptyList<String>()
    runComposeUiTest {
      val towards = if (direction == LayoutDirection.Rtl) HostLayoutDirection.Rtl else HostLayoutDirection.Ltr
      val configuration = MutableStateFlow(UiConfiguration(density = 2.0, layoutDirection = towards))
      val host = guestOnHost(density = 2.0, uiConfigurations = configuration) { Column { content() } }
      try {
        setContent {
          CompositionLocalProvider(LocalDensity provides Density(2f), LocalLayoutDirection provides direction) { MaterialTheme { host.root.Render(null) } }
        }
        // The host says which items it shows, and the guest sends them.
        fun settle() = repeat(5) {
          waitForIdle()
          host.pump()
        }
        settle()
        if (later != null) {
          later()
          Snapshot.sendApplyNotifications()
          settle()
        }
        waitForIdle()
        found = layoutOfNodes()
      } finally {
        host.close()
      }
    }
    return found
  }

  /** The widget and every text in it: which, where and how large, in pixels. */
  private fun ComposeUiTest.layoutOfNodes(): List<String> {
    fun SemanticsNode.placed(name: String) = "$name at ${positionInRoot.x}, ${positionInRoot.y}: ${size.width} x ${size.height}"
    val widget = onAllNodes(hasTestTag(TAG), useUnmergedTree = true).fetchSemanticsNodes().map { it.placed(TAG) }
    val texts = onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
      .map { it.placed(it.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()) }
    return widget + texts.sorted()
  }

  private companion object {
    const val TAG = "the widget"
  }
}
