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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box as NativeBox
import androidx.compose.foundation.layout.Column as NativeColumn
import androidx.compose.foundation.layout.aspectRatio as nativeAspectRatio
import androidx.compose.foundation.layout.height as nativeHeight
import androidx.compose.foundation.layout.size as nativeSize
import androidx.compose.foundation.layout.width as nativeWidth
import androidx.compose.foundation.layout.windowInsetsPadding as nativeWindowInsetsPadding
import androidx.compose.foundation.rememberScrollState as nativeScrollState
import androidx.compose.foundation.verticalScroll as nativeVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as NativeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier as NativeModifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp as NativeDp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp as nativeDp
import androidx.compose.ui.unit.em as nativeEm
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp as nativeSp
import androidx.compose.ui.unit.width
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.keyframes
import dev.keliver.compose.core.modifier.GenDefaultMinSize1
import dev.keliver.compose.core.modifier.GenHeightIn1
import dev.keliver.compose.core.modifier.GenOffset1
import dev.keliver.compose.core.modifier.GenPadding1
import dev.keliver.compose.core.modifier.GenPadding3
import dev.keliver.compose.core.modifier.GenRequiredHeight1
import dev.keliver.compose.core.modifier.GenSize1
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.IntrinsicSize
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.WindowInsets
import dev.keliver.compose.foundation.layout.add
import dev.keliver.compose.foundation.layout.asPaddingValues
import dev.keliver.compose.foundation.layout.aspectRatio
import dev.keliver.compose.foundation.layout.defaultMinSize
import dev.keliver.compose.foundation.layout.fillMaxHeight
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.heightIn
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.paddingFromBaseline
import dev.keliver.compose.foundation.layout.requiredHeight
import dev.keliver.compose.foundation.layout.requiredHeightIn
import dev.keliver.compose.foundation.layout.requiredSize
import dev.keliver.compose.foundation.layout.requiredSizeIn
import dev.keliver.compose.foundation.layout.requiredWidth
import dev.keliver.compose.foundation.layout.requiredWidthIn
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.sizeIn
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.layout.widthIn
import dev.keliver.compose.foundation.layout.windowInsetsBottomHeight
import dev.keliver.compose.foundation.layout.windowInsetsPadding
import dev.keliver.compose.foundation.layout.windowInsetsStartWidth
import dev.keliver.compose.foundation.layout.windowInsetsTopHeight
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.text.BasicText
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.foundation.text.InlineTextContent
import dev.keliver.compose.foundation.text.appendInlineContent
import dev.keliver.compose.foundation.text.input.TextFieldLineLimits
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Badge
import dev.keliver.compose.material3.BadgedBox
import dev.keliver.compose.material3.BottomAppBar
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.LargeTopAppBar
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.material3.MediumTopAppBar
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.PrimaryScrollableTabRow
import dev.keliver.compose.material3.SegmentedButton
import dev.keliver.compose.material3.SegmentedButtonDefaults
import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.material3.TopAppBarDefaults
import dev.keliver.compose.material3.VerticalDivider
import dev.keliver.compose.material3.carousel.HorizontalCenteredHeroCarousel
import dev.keliver.compose.material3.carousel.HorizontalMultiBrowseCarousel
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.material3.rememberTopAppBarState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.draw.scale
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.ui.text.Placeholder
import dev.keliver.compose.ui.text.PlaceholderVerticalAlign
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.style.BaselineShift
import dev.keliver.compose.ui.text.style.TextGeometricTransform
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException

/** Lengths and text sizes no layout can hold: the host limits them, on every platform; Compose itself throws while it lays out. */
@OptIn(ExperimentalTestApi::class)
class HugeSizesTest {
  private val values = listOf(Float.NaN, -1e30f, -1e6f, -5f, 1e4f, 3e4f, 5e4f, 1e5f, 1e6f, 6e6f, 5e8f, 1e30f)

  private val places: List<Pair<String, @Composable (Float) -> Unit>> = listOf(
    "size" to { v -> Box(Modifier.size(v.dp)) { Text("a") } },
    "size of two" to { v -> Box(Modifier.size(v.dp, 20_000.dp)) { Text("a") } },
    "width" to { v -> Box(Modifier.width(v.dp)) { Text("a") } },
    "height" to { v -> Box(Modifier.height(v.dp)) { Text("a") } },
    "width then height" to { v -> Box(Modifier.width(v.dp).height(v.dp)) { Text("a") } },
    "required height then width" to { v -> Box(Modifier.requiredHeight(v.dp).requiredWidth(v.dp)) { Text("a") } },
    "a height in a required width" to { v -> Box(Modifier.requiredWidth(v.dp)) { Box(Modifier.height(v.dp)) { Text("a") } } },
    "requiredSize" to { v -> Box(Modifier.requiredSize(v.dp)) { Text("a") } },
    "requiredSize of two" to { v -> Box(Modifier.requiredSize(20_000.dp, v.dp)) { Text("a") } },
    "sizeIn, least" to { v -> Box(Modifier.sizeIn(minWidth = v.dp, minHeight = v.dp)) { Text("a") } },
    "sizeIn, most" to { v -> Box(Modifier.sizeIn(maxWidth = v.dp, maxHeight = v.dp)) { Text("a") } },
    "widthIn and heightIn" to { v -> Box(Modifier.widthIn(min = v.dp).heightIn(max = v.dp)) { Text("a") } },
    "requiredSizeIn" to { v -> Box(Modifier.requiredSizeIn(minWidth = v.dp, maxHeight = v.dp)) { Text("a") } },
    "requiredWidthIn and requiredHeightIn" to { v -> Box(Modifier.requiredWidthIn(min = v.dp).requiredHeightIn(min = v.dp)) { Text("a") } },
    "defaultMinSize" to { v -> Box(Modifier.defaultMinSize(v.dp, v.dp)) { Text("a") } },
    "padding" to { v -> Box(Modifier.padding(v.dp)) { Text("a") } },
    "offset" to { v -> Box(Modifier.offset(v.dp, v.dp)) { Text("a") } },
    "padding, top only, of an empty box" to { v -> Box(Modifier.padding(top = v.dp)) },
    "aspectRatio" to { v -> Box(Modifier.fillMaxWidth().aspectRatio(v)) },
    "a tall aspectRatio" to { v -> Box(Modifier.fillMaxWidth().aspectRatio(1f / v)) { Text("a") } },
    "aspectRatio from the height" to { v -> Box(Modifier.height(500.dp).aspectRatio(v, matchHeightConstraintsFirst = true)) { Text("a") } },
    "aspectRatio in a height of its content" to { v -> Box(Modifier.height(IntrinsicSize.Min).aspectRatio(1f / v)) { Text("a") } },
    "windowInsetsTopHeight" to { v -> Box(Modifier.windowInsetsTopHeight(WindowInsets(top = v.dp))) },
    "windowInsetsBottomHeight in pixels" to { v -> Box(Modifier.windowInsetsBottomHeight(WindowInsets(bottom = v.toInt()))) },
    "windowInsetsStartWidth" to { v -> Box(Modifier.windowInsetsStartWidth(WindowInsets(left = v.dp))) },
    "windowInsetsPadding" to { v -> Box(Modifier.windowInsetsPadding(WindowInsets(v.dp, v.dp, v.dp, v.dp))) { Text("a") } },
    "windowInsetsPadding of added insets" to { v ->
      val some = WindowInsets(top = v.toInt(), bottom = v.toInt())
      Box(Modifier.windowInsetsPadding(some.add(some).add(some))) { Text("a") }
    },
    "windowInsetsTopHeight of many insets" to { v ->
      val some = WindowInsets(top = v.toInt())
      Box(Modifier.windowInsetsTopHeight((1..20).fold(some) { sum, _ -> sum.add(some) }))
    },
    "insets as padding values" to { v -> Box(Modifier.padding(WindowInsets(top = v.dp).asPaddingValues())) { Text("a") } },
    "lines with a line height in em" to { v -> Text("a\n".repeat(12), fontSize = v.sp, lineHeight = v.em) },
    "spans in spans, in em" to { v ->
      val span = SpanStyle(fontSize = v.em)
      Text(buildAnnotatedString { withStyle(span) { withStyle(span) { withStyle(span) { append("font") } } } })
    },
    "a placeholder" to { v -> Inline(v.sp) },
    "a placeholder in em" to { v -> Inline(v.em) },
    "fontSize" to { v -> Text("font", fontSize = v.sp) },
    "fontSize in em" to { v -> Text("font", fontSize = v.em) },
    "lineHeight" to { v -> Text("line", lineHeight = v.sp) },
    "letterSpacing" to { v -> Text("letter", letterSpacing = v.sp) },
    "the fontSize of a style" to { v -> Text("font", style = TextStyle(fontSize = v.sp)) },
    "the fontSize of a span" to { v -> Text(buildAnnotatedString { withStyle(SpanStyle(fontSize = v.sp)) { append("font") } }) },
  )

  private val lengths = listOf(Float.NaN, -1e30f, -100f, -5f, 0f, 1e-30f, 110f, 300f, 2.5e4f, 5e4f, 1e30f)
  private val fractions = listOf(-1e30f, -1f, 0f, 1e-30f, 3f, 200f, 1e30f)
  private val counts = listOf(-2e9f, -1f, 0f, 1f, 1_000f, 1e4f, 2e9f)

  /** Every other number a layout uses: lengths of widgets (many of them used twice, or times a count), fractions, weights and counts. */
  @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
  private val more: List<Triple<String, List<Float>, @Composable (Float) -> Unit>> = listOf(
    Triple("a padding in a height of its content", lengths) { v -> Box(Modifier.height(IntrinsicSize.Min).padding(v.dp)) { Text("a") } },
    Triple("a size in a height of its content", lengths) { v -> Box(Modifier.height(IntrinsicSize.Min).size(v.dp)) { Text("a") } },
    Triple("a size in a width of its content", lengths) { v -> Box(Modifier.width(IntrinsicSize.Max).size(v.dp)) { Text("a") } },
    // Two of the largest size do not fit in one: `Constraints` holds one, and what a screen adds up stays its own.
    Triple("two sizes in a height of their content", lengths.filter { it <= 2.5e4f }) { v ->
      Column(Modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.size(v.dp))
        Box(Modifier.size(v.dp))
      }
    },
    Triple("a style's text indent", lengths) { v -> Text("a b c", style = TextStyle(textIndent = TextIndent(v.sp, v.sp))) },
    Triple("a style's text scale", fractions) { v -> Text("a b c", style = TextStyle(textGeometricTransform = TextGeometricTransform(v, 0f))) },
    Triple("a style's text skew", fractions) { v -> Text("a b c", style = TextStyle(textGeometricTransform = TextGeometricTransform(1f, v))) },
    Triple("a style's baseline shift", fractions) { v -> Text(buildAnnotatedString { withStyle(SpanStyle(baselineShift = BaselineShift(v))) { append("a") } }) },
    Triple("a text's baseline shift", fractions) { v -> Text("a b c", style = TextStyle(baselineShift = BaselineShift(v))) },
    Triple("minLines", counts) { v -> Text("a", minLines = v.toInt()) },
    Triple("minLines of large text", counts) { v -> Text("a", fontSize = 60.sp, minLines = v.toInt()) },
    Triple("maxLines", counts) { v -> Text("a", maxLines = v.toInt()) },
    Triple("minLines of a BasicText", counts) { v -> BasicText("a", minLines = v.toInt()) },
    Triple("minLines of a TextField", counts) { v -> TextField("a", {}, minLines = v.toInt()) },
    Triple("minLines of an OutlinedTextField", counts) { v -> OutlinedTextField("a", {}, minLines = v.toInt()) },
    Triple("minLines of a BasicTextField", counts) { v -> BasicTextField("a", {}, minLines = v.toInt()) },
    Triple("the line limits of a TextField", counts.filter { it >= 1f }) { v ->
      TextField(rememberTextFieldState("a"), lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = v.toInt()))
    },
    Triple("fillMaxWidth", fractions) { v -> Box(Modifier.fillMaxWidth(v)) { Text("a") } },
    Triple("fillMaxHeight", fractions) { v -> Box(Modifier.height(500.dp)) { Box(Modifier.fillMaxHeight(v)) { Text("a") } } },
    Triple("fillMaxSize", fractions) { v -> Box(Modifier.size(500.dp)) { Box(Modifier.fillMaxSize(v)) { Text("a") } } },
    Triple("fillParentMaxHeight", fractions) { v -> LazyColumn(Modifier.height(500.dp)) { item { Box(Modifier.fillParentMaxHeight(v)) { Text("a") } } } },
    Triple("fillParentMaxWidth", fractions) { v -> LazyRow { item { Box(Modifier.fillParentMaxWidth(v)) { Text("a") } } } },
    Triple("fillParentMaxSize", fractions) { v -> LazyRow(Modifier.height(500.dp)) { item { Box(Modifier.fillParentMaxSize(v)) { Text("a") } } } },
    Triple("weight", fractions) { v ->
      Row {
        Box(Modifier.weight(v)) { Text("a") }
        Box(Modifier.weight(v)) { Text("b") }
        Box(Modifier.weight(1f)) { Text("c") }
      }
    },
    Triple("weight in a height", fractions) { v ->
      Column(Modifier.height(500.dp)) {
        Box(Modifier.weight(v)) { Text("a") }
        Box(Modifier.weight(v, fill = false)) { Text("b") }
      }
    },
    Triple("maxItemsInEachRow", counts) { v -> FlowRow(maxItemsInEachRow = v.toInt()) { repeat(3) { Text("a") } } },
    Triple("maxLines of a FlowRow", counts) { v -> FlowRow(maxLines = v.toInt()) { repeat(3) { Text("a") } } },
    Triple("the spacing of a Column", lengths) { v -> Column(verticalArrangement = Arrangement.spacedBy(v.dp)) { repeat(3) { Text("a") } } },
    Triple("the spacing of a Row", lengths) { v -> Row(horizontalArrangement = Arrangement.spacedBy(v.dp)) { repeat(3) { Text("a") } } },
    Triple("the spacing of a Row with weights", lengths) { v ->
      Row(horizontalArrangement = Arrangement.spacedBy(v.dp)) { repeat(9) { Box(Modifier.weight(1f)) { Text("a") } } }
    },
    Triple("the spacing of a Row in a height of its content", lengths) { v ->
      Row(Modifier.width(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(v.dp)) { repeat(9) { Text("a") } }
    },
    Triple("the spacings of a FlowRow", lengths) { v ->
      FlowRow(horizontalArrangement = Arrangement.spacedBy(v.dp), verticalArrangement = Arrangement.spacedBy(v.dp)) { repeat(9) { Text("a") } }
    },
    Triple("the spacing and padding of a LazyColumn", lengths) { v ->
      LazyColumn(Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(v.dp), contentPadding = PaddingValues(v.dp)) { items(5) { Text("a") } }
    },
    Triple("the content padding of a LazyRow", lengths) { v -> LazyRow(contentPadding = PaddingValues(v.dp)) { items(5) { Text("a") } } },
    Triple("the spacing of a grid", lengths) { v ->
      LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp), verticalArrangement = Arrangement.spacedBy(v.dp)) {
        items(7) { Text("a") }
      }
    },
    Triple("the spacing of a grid of many columns", lengths) { v ->
      LazyVerticalGrid(GridCells.Fixed(10_000), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp)) { items(7) { Text("a") } }
    },
    Triple("the content padding of a grid", lengths) { v ->
      LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(300.dp), contentPadding = PaddingValues(v.dp)) { items(7) { Text("a") } }
    },
    Triple("the cells of an adaptive grid", lengths.filter { it > 0f }) { v -> LazyVerticalGrid(GridCells.Adaptive(v.dp), Modifier.height(300.dp)) { items(7) { Text("a") } } },
    Triple("the cells of a grid of a fixed size", lengths.filter { it > 0f }) { v -> LazyVerticalGrid(GridCells.FixedSize(v.dp), Modifier.height(300.dp)) { items(7) { Text("a") } } },
    Triple("the spacing of an adaptive grid", lengths) { v ->
      LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp)) { items(7) { Text("a") } }
    },
    Triple("the spacing of a grid of a fixed size", lengths) { v ->
      LazyVerticalGrid(GridCells.FixedSize(100.dp), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp)) { items(7) { Text("a") } }
    },
    Triple("the spacings of a staggered grid", lengths) { v ->
      LazyVerticalStaggeredGrid(
        StaggeredGridCells.Fixed(3),
        Modifier.height(300.dp),
        verticalItemSpacing = v.dp,
        horizontalArrangement = Arrangement.spacedBy(v.dp),
      ) { items(7) { Text("a") } }
    },
    Triple("the spacing of an adaptive staggered grid", lengths) { v ->
      LazyVerticalStaggeredGrid(StaggeredGridCells.Adaptive(100.dp), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp)) {
        items(7) { Text("a") }
      }
    },
    Triple("the spacing of a staggered grid of a fixed size", lengths) { v ->
      LazyVerticalStaggeredGrid(StaggeredGridCells.FixedSize(100.dp), Modifier.height(300.dp), horizontalArrangement = Arrangement.spacedBy(v.dp)) {
        items(7) { Text("a") }
      }
    },
    Triple("the content padding of a staggered grid", lengths) { v ->
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(3), Modifier.height(300.dp), contentPadding = PaddingValues(v.dp)) { items(7) { Text("a") } }
    },
    Triple("the spacing of a pager", lengths) { v -> HorizontalPager(rememberPagerState { 5 }, Modifier.height(100.dp), pageSpacing = v.dp) { Text("a") } },
    Triple("the spacing of a pager of fixed pages", lengths) { v ->
      HorizontalPager(rememberPagerState { 5 }, Modifier.height(100.dp), pageSize = PageSize.Fixed(100.dp), pageSpacing = v.dp) { Text("a") }
    },
    Triple("the pages of a pager", lengths) { v -> HorizontalPager(rememberPagerState { 5 }, Modifier.height(100.dp), pageSize = PageSize.Fixed(v.dp)) { Text("a") } },
    Triple("the content padding of a pager", lengths) { v -> HorizontalPager(rememberPagerState { 5 }, Modifier.height(100.dp), contentPadding = PaddingValues(v.dp)) { Text("a") } },
    Triple("the items of a browse carousel", lengths) { v -> HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, v.dp, Modifier.height(100.dp)) { Text("a") } },
    Triple("the spacing of a browse carousel", lengths) { v ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), itemSpacing = v.dp) { Text("a") }
    },
    Triple("the least small item of a browse carousel", lengths) { v ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), minSmallItemWidth = v.dp) { Text("a") }
    },
    Triple("the largest small item of a browse carousel", lengths) { v ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), maxSmallItemWidth = v.dp) { Text("a") }
    },
    Triple("the content padding of a browse carousel", lengths) { v ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), contentPadding = PaddingValues(v.dp)) { Text("a") }
    },
    Triple("the items of an uncontained carousel", lengths) { v -> HorizontalUncontainedCarousel(rememberCarouselState { 5 }, v.dp, Modifier.height(100.dp)) { Text("a") } },
    Triple("the spacing of an uncontained carousel", lengths) { v ->
      HorizontalUncontainedCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), itemSpacing = v.dp) { Text("a") }
    },
    Triple("the content padding of an uncontained carousel", lengths) { v ->
      HorizontalUncontainedCarousel(rememberCarouselState { 5 }, 100.dp, Modifier.height(100.dp), contentPadding = PaddingValues(v.dp)) { Text("a") }
    },
    Triple("the items of a hero carousel", lengths) { v -> HorizontalCenteredHeroCarousel(rememberCarouselState { 5 }, Modifier.height(100.dp), maxItemWidth = v.dp) { Text("a") } },
    Triple("the spacing of a hero carousel", lengths) { v -> HorizontalCenteredHeroCarousel(rememberCarouselState { 5 }, Modifier.height(100.dp), itemSpacing = v.dp) { Text("a") } },
    Triple("the least small item of a hero carousel", lengths) { v ->
      HorizontalCenteredHeroCarousel(rememberCarouselState { 5 }, Modifier.height(100.dp), minSmallItemWidth = v.dp) { Text("a") }
    },
    Triple("the largest small item of a hero carousel", lengths) { v ->
      HorizontalCenteredHeroCarousel(rememberCarouselState { 5 }, Modifier.height(100.dp), maxSmallItemWidth = v.dp) { Text("a") }
    },
    Triple("the content padding of a hero carousel", lengths) { v ->
      HorizontalCenteredHeroCarousel(rememberCarouselState { 5 }, Modifier.height(100.dp), contentPadding = PaddingValues(v.dp)) { Text("a") }
    },
    Triple("edgePadding of a scrollable tab row", lengths) { v -> PrimaryScrollableTabRow(0, edgePadding = v.dp) { repeat(3) { Tab(it == 0, {}) { Text("a") } } } },
    Triple("minTabWidth of a scrollable tab row", lengths) { v -> PrimaryScrollableTabRow(0, minTabWidth = v.dp) { repeat(3) { Tab(it == 0, {}) { Text("a") } } } },
    Triple("a top app bar's height", lengths) { v -> TopAppBar({ Text("a") }, expandedHeight = v.dp) },
    Triple("a scrolling top app bar's height", lengths) { v ->
      TopAppBar({ Text("a") }, expandedHeight = v.dp, scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior())
    },
    Triple("a scrolling top app bar's offsets", fractions) { v ->
      TopAppBar({ Text("a") }, scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState(v, v, v)))
    },
    Triple("a scrolling large app bar's offsets", fractions) { v ->
      LargeTopAppBar({ Text("a") }, scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState(v, v, v)))
    },
    Triple("an icon's own size", lengths) { v ->
      // In a row that scrolls in a column that does, neither side of it is limited.
      val icon = ImageVector.Builder("own", v.dp, v.dp, 24f, 24f).addPath(addPathNodes("M0 0h24v24h-24z"), fill = SolidColor(Color.Red)).build()
      LazyRow { item { Icon(icon, null) } }
    },
    Triple("both small items of a browse carousel", lengths) { v ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 5 }, v.dp, Modifier.height(100.dp), v.dp, minSmallItemWidth = v.dp, maxSmallItemWidth = (-5).dp) { Text("a") }
    },
    Triple("a medium app bar's expanded height", lengths) { v -> MediumTopAppBar({ Text("a") }, expandedHeight = v.dp) },
    Triple("a medium app bar's collapsed height", lengths) { v -> MediumTopAppBar({ Text("a") }, collapsedHeight = v.dp) },
    Triple("both heights of a scrolling large app bar", lengths) { v ->
      LargeTopAppBar({ Text("a") }, collapsedHeight = v.dp, expandedHeight = v.dp, scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior())
    },
    Triple("the thickness of a HorizontalDivider", lengths) { v -> HorizontalDivider(thickness = v.dp) },
    Triple("the thickness of a VerticalDivider", lengths) { v -> Row(Modifier.height(40.dp)) { VerticalDivider(thickness = v.dp) } },
    Triple("the stroke and gap of a circular indicator", lengths) { v -> CircularProgressIndicator({ 0.4f }, strokeWidth = v.dp, gapSize = v.dp) },
    Triple("the gap of a linear indicator", lengths) { v -> LinearProgressIndicator({ 0.4f }, gapSize = v.dp) },
    Triple("the space of a segmented row", lengths) { v ->
      SingleChoiceSegmentedButtonRow(space = v.dp) { repeat(3) { SegmentedButton(it == 0, {}, SegmentedButtonDefaults.itemShape(it, 3)) { Text("a") } } }
    },
    Triple("the content padding of a Button", lengths) { v -> Button({}, contentPadding = PaddingValues(v.dp)) { Text("a") } },
    Triple("the content padding of a TextField", lengths) { v -> TextField(rememberTextFieldState("a"), label = { Text("b") }, contentPadding = PaddingValues(v.dp)) },
    Triple("the content padding of an OutlinedTextField", lengths) { v ->
      OutlinedTextField(rememberTextFieldState("a"), label = { Text("b") }, contentPadding = PaddingValues(v.dp))
    },
    Triple("the content padding of a BottomAppBar", lengths) { v -> BottomAppBar(contentPadding = PaddingValues(v.dp)) { Text("a") } },
    Triple("elevations", lengths) { v -> Surface(tonalElevation = v.dp, shadowElevation = v.dp) { Text("a") } },
    Triple("a corner", lengths) { v -> Surface(shape = RoundedCornerShape(v.dp)) { Text("a") } },
    Triple("a cut corner", lengths) { v -> Box(Modifier.size(40.dp).clip(CutCornerShape(v.dp))) },
    Triple("a border", lengths) { v -> Box(Modifier.size(40.dp).border(v.dp, Color.Red, RoundedCornerShape(4.dp))) },
    Triple("a distance from a baseline", lengths) { v -> Text("a", Modifier.paddingFromBaseline(top = v.dp, bottom = v.dp)) },
    Triple("a distance from a baseline in sp", lengths) { v -> Text("a", Modifier.paddingFromBaseline(top = v.sp, bottom = v.sp)) },
    Triple("a scale", fractions) { v -> Box(Modifier.scale(v)) { Text("a") } },
    Triple("a slider's value", fractions) { v -> Slider(v, {}) },
    Triple("a slider's range", fractions) { v -> Slider(0f, {}, valueRange = v..1e30f, steps = 3) },
    Triple("a badge's offset", lengths) { v -> BadgedBox({ Badge(Modifier.offset(v.dp, v.dp)) { Text("1") } }) { Text("a") } },
  )

  @Test fun noNumberOfALayoutEndsTheHost() {
    val thrown = mutableListOf<String>()
    quietly {
      for ((name, values, content) in more) {
        for (value in values) {
          try {
            draw(5f) { content(value) }
          } catch (_: SerializationException) {
            assertTrue(value.isNaN(), "$name($value) is not sent")
          } catch (e: Throwable) {
            thrown += "$name($value): ${e::class.simpleName}: ${e.message?.take(110)}"
          }
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  /** Each value in each place, in a scroll (where nothing else limits a height), measured and drawn at a phone's density. */
  @Test fun noLengthEndsTheHost() {
    val thrown = mutableListOf<String>()
    quietly {
      for ((name, content) in places) {
        for (value in values) {
          try {
            draw(3f) { content(value) }
          } catch (_: SerializationException) {
            // A ratio or an inset that is no number: the guest's own encoder refuses it, so it never comes to the host.
            assertTrue(value.isNaN(), "$name($value) is not sent")
          } catch (e: Throwable) {
            thrown += "$name($value): ${e::class.simpleName}: ${e.message?.take(110)}"
          }
        }
      }
      // The largest size there is, on the densest screen, with the largest text a phone offers.
      for (name in listOf("size", "width", "height", "requiredSize", "padding", "windowInsetsPadding", "a placeholder", "a placeholder in em")) {
        try {
          draw(5f, fontScale = 2f) { places.first { it.first == name }.second(1e6f) }
        } catch (e: Throwable) {
          thrown += "$name at density 5: ${e.message?.take(110)}"
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  /**
   * `Infinity` means something in the size modifiers only, where nothing changes; anywhere else it is as any other length that is too
   * large. These are the modifiers as the host reads them; [aGuestsInfinityIsNoLimit] writes one.
   */
  @Test fun infinityEndsNoHost() {
    val thrown = mutableListOf<String>()
    quietly {
      for (v in listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
        for ((name, modifier) in modifiersOf(GuestDp(v))) {
          try {
            drawNative { NativeBox(NativeModifier.applyGenerated(modifier, null)) }
          } catch (e: Throwable) {
            thrown += "$name($v): ${e.message?.take(110)}"
          }
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  /** A guest's `widthIn(max = Dp.Infinity)` once reached the host as 0 (JSON has no infinity), and what it held had no width. */
  @Test fun aGuestsInfinityIsNoLimit() {
    val reports = mutableListOf<String>()
    quietly({ reports += it }) {
      val free = boundsOfText(Modifier)
      assertTrue(free.width > NativeDp(0f) && free.height > NativeDp(0f), "$free")
      assertEquals(free, boundsOfText(Modifier.widthIn(max = GuestDp.Infinity).heightIn(max = GuestDp.Infinity)))
      assertEquals(free, boundsOfText(Modifier.sizeIn(maxWidth = GuestDp.Infinity, maxHeight = GuestDp.Infinity)))
    }
    assertTrue(reports.isEmpty(), "$reports")
  }

  private fun boundsOfText(modifier: Modifier): DpRect {
    var bounds: DpRect? = null
    runComposeUiTest {
      val host = guestOnHost { Box(modifier) { Text("infinite") } }
      try {
        setContent { MaterialTheme { host.root.Render(null) } }
        waitForIdle()
        host.pump()
        bounds = onNodeWithText("infinite").getUnclippedBoundsInRoot()
      } finally {
        host.close()
      }
    }
    return bounds!!
  }

  private fun modifiersOf(long: GuestDp): Map<String, Modifier> = mapOf(
    "padding, top only" to object : GenPadding3 {
      override val start = GuestDp(0f)
      override val top = long
      override val end = GuestDp(0f)
      override val bottom = GuestDp(0f)
    },
    "padding" to object : GenPadding1 {
      override val all = long
    },
    "offset" to object : GenOffset1 {
      override val x = long
      override val y = long
    },
    "defaultMinSize" to object : GenDefaultMinSize1 {
      override val minWidth = long
      override val minHeight = long
    },
    "size" to object : GenSize1 {
      override val size = long
    },
    "requiredHeight" to object : GenRequiredHeight1 {
      override val height = long
    },
    "heightIn" to object : GenHeightIn1 {
      override val min = long
      override val max = long
    },
  )

  /** The two ends of the animation are ordinary; a keyframe between them is not. */
  @Test fun aHugeKeyframeEndsNoHost() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      runComposeUiTest {
        mainClock.autoAdvance = false
        val tall = mutableStateOf(false)
        val host = guestOnHost {
          Column(Modifier.verticalScroll(rememberScrollState())) {
            val height by animateDpAsState(
              if (tall.value) 60.dp else 40.dp,
              keyframes {
                durationMillis = 300
                1e6f.dp at 100
              },
            )
            Box(Modifier.width(40.dp).height(height))
          }
        }
        try {
          setContent { CompositionLocalProvider(LocalDensity provides Density(3f)) { MaterialTheme { host.root.Render(null) } } }
          mainClock.advanceTimeByFrame()
          tall.value = true
          Snapshot.sendApplyNotifications()
          host.pump()
          repeat(12) {
            mainClock.advanceTimeBy(32)
            onRoot().captureToImage()
          }
        } finally {
          host.close()
        }
      }
    }
    assertEquals(1, said.size, said.joinToString("\n"))
  }

  /** What is limited is said, once. */
  @Test fun aLimitedValueIsReportedOnce() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      draw(3f) {
        for (v in listOf(6e6f, 7e6f)) {
          Box(Modifier.padding(v.dp))
          Text("a", fontSize = v.sp)
          Box(Modifier.requiredSize((v / 200).dp))
          Text("a", minLines = v.toInt())
          PrimaryScrollableTabRow(0, minTabWidth = -v.dp) { Tab(true, {}) { Text("a") } }
          HorizontalUncontainedCarousel(rememberCarouselState { 2 }, 100.dp, Modifier.height(100.dp), contentPadding = PaddingValues((v / 1_000).dp)) { Text("a") }
        }
      }
    }
    // A length, a text size, a size of both axes, the lines, the tab width and the carousel.
    assertEquals(6, said.size, said.joinToString("\n"))
  }

  /** A size the ratio makes too long is a smaller one of that ratio. */
  @Test fun aLimitedRatioIsKept() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      // As wide as the window it would be some 500,000 pixels high.
      val size = sizeOf { limitedAspectRatio(0.002f, false) }
      assertEquals(0.002f, size.width / size.height.toFloat(), 0.0001f, size.toString())
      assertTrue(size.height > 10_000, size.toString())
    }
    assertEquals(1, said.size, said.joinToString("\n"))
  }

  /** Compose draws these: the limits leave them as they are, `Infinity` and `Unspecified` included. */
  @Test fun whatComposeCanHoldIsNotLimited() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      val sizes = listOf(
        40f to 60f,
        2_000f to 2_000f,
        100f to 20_000f,
        20_000f to 100f,
        Float.NaN to 30_000f,
        2_000f to Float.POSITIVE_INFINITY,
        Float.POSITIVE_INFINITY to Float.NaN,
      )
      for ((w, h) in sizes) {
        assertEquals(sizeOf { nativeSize(w.nativeDp, h.nativeDp) }, sizeOf { limitedSize(w.nativeDp, h.nativeDp) }, "size($w, $h)")
        assertEquals(sizeOf { nativeWidth(w.nativeDp).nativeHeight(h.nativeDp) }, sizeOf { limitedWidth(w.nativeDp).limitedHeight(h.nativeDp) }, "$w then $h")
      }
      // Every ratio whose size fits, in a height that is given (500 dp) and one that is not, and in one the ratio cannot keep to.
      for (ratio in listOf(0.01f, 0.3f, 1f, 1.5f, 16f / 9f, 40f)) {
        for (heightFirst in listOf(false, true)) {
          for (around in listOf<NativeModifier.() -> NativeModifier>({ this }, { nativeHeight(500.nativeDp) }, { nativeSize(90.nativeDp, 70.nativeDp) })) {
            assertEquals(
              sizeOf { around().nativeAspectRatio(ratio, heightFirst) },
              sizeOf { around().limitedAspectRatio(ratio, heightFirst) },
              "aspectRatio($ratio, $heightFirst)",
            )
          }
        }
      }
      for (v in listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -20f, 50_000f)) assertEquals(NativeDp(v), GuestDp(v).toComposeSize())
      for (v in listOf(-20f, 25_000f)) assertEquals(NativeDp(v), GuestDp(v).toCompose())
      // The numbers of the widgets' layouts, below zero where Compose allows it.
      for (v in listOf(-1_000f, -8f, 0f, 1_000f)) assertEquals(NativeDp(v), NativeDp(v).asSpacing())
      for (v in listOf(-32f, -8f, 0f, 1f, 200f)) assertEquals(NativeDp(v), NativeDp(v).asSegmentedSpace())
      for (v in listOf(-45f, 0f, 52f, 400f)) assertEquals(NativeDp(v), NativeDp(v).asTabRowEdge(90.nativeDp))
      for (v in listOf(-20f, 0f, 8f)) assertEquals(NativeDp(v), NativeDp(v).asCarouselSpacing(NativeDp.Unspecified))
      for (v in listOf(0f, 1f, 186f, 1_000f)) assertEquals(NativeDp(v), NativeDp(v).asCarouselItem())
      for (v in listOf(0f, 0.3f, 1f, 1.5f, 10f)) assertEquals(v, v.asParentFraction())
      for (v in listOf(-0.5f, 0.5f, 10f)) assertEquals(v, v.asBaselineShift())
      assertEquals(1_000, limitedMinLines(1_000, Int.MAX_VALUE))
      assertEquals(3, limitedMinLines(2_000_000, 3))
      assertTrue(GuestDp(Float.NaN).toCompose().value.isNaN())
      assertTrue(GuestDp(Float.NaN).toComposeSize().value.isNaN())
      assertEquals(1_000.nativeSp, 1_000.sp.toCompose())
      assertEquals(10.nativeEm, 10.em.toCompose())
      // Added insets, one of them below zero, as Compose adds them.
      var padded = IntSize.Zero
      drawNative {
        val insets = WindowInsets(top = 40.dp, left = 6.dp).add(WindowInsets(top = (-8).dp)).toCompose()
        NativeBox(NativeModifier.onSizeChanged { padded = it }.nativeWindowInsetsPadding(insets).nativeSize(10.nativeDp))
      }
      assertEquals(IntSize(48, 126), padded)
    }
    assertEquals(emptyList(), said)
  }

  /** The reason for the limits: Compose throws on the same values, on every platform. If this fails, look whether they are still needed. */
  @Test fun composeItselfThrows() {
    val ofText = assertFails { drawNative { NativeText("font", fontSize = 1e30f.nativeSp) } }
    assertTrue("is out of range" in ofText.message.orEmpty(), ofText.toString())
    val ofSize = assertFails { drawNative { NativeBox(NativeModifier.nativeSize(50_000.nativeDp)) } }
    assertTrue("Can't represent" in ofSize.message.orEmpty(), ofSize.toString())
  }

  private fun sizeOf(modifier: NativeModifier.() -> NativeModifier): IntSize {
    var size = IntSize.Zero
    drawNative { NativeBox(NativeModifier.onSizeChanged { size = it }.modifier()) { NativeText("a") } }
    assertTrue(size != IntSize.Zero, "nothing was laid out")
    return size
  }

  private fun drawNative(content: @Composable () -> Unit) = runComposeUiTest {
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(3f)) {
        MaterialTheme { NativeColumn(NativeModifier.nativeVerticalScroll(nativeScrollState())) { content() } }
      }
    }
    waitForIdle()
  }

  @Composable
  private fun Inline(size: TextUnit) {
    val inline = InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.Center)) { Box(Modifier.fillMaxSize()) }
    Text(buildAnnotatedString { appendInlineContent("box", "[box]") }, fontSize = 100.sp, inlineContent = mapOf("box" to inline))
  }

  private fun draw(density: Float, fontScale: Float = 1f, content: @Composable () -> Unit) = runComposeUiTest {
    val host = guestOnHost { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) { content() } }
    try {
      setContent { CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) { MaterialTheme { host.root.Render(null) } } }
      waitForIdle()
      host.pump()
      onRoot().captureToImage()
    } finally {
      host.close()
    }
  }
}

/** Runs [block] with the host's reports going to [sink], each new one once. */
internal fun quietly(sink: (String) -> Unit = {}, block: () -> Unit) {
  val before = GeneratedMismatches.sink
  GeneratedMismatches.sink = sink
  GeneratedMismatches.reset()
  dev.keliver.compose.wire.WireMismatches.reset()
  connectWireMismatches()
  try {
    block()
  } finally {
    GeneratedMismatches.sink = before
    GeneratedMismatches.reset()
    dev.keliver.compose.wire.WireMismatches.reset()
  }
}
