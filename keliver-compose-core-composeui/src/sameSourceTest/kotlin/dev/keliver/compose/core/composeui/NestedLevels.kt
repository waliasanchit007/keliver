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

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.animation.Crossfade
import dev.keliver.compose.animation.SharedTransitionLayout
import dev.keliver.compose.animation.animateContentSize
import dev.keliver.compose.core.compose.ExtraContentEpoch
import dev.keliver.compose.core.compose.ExtraEntrySection
import dev.keliver.compose.core.compose.ExtraRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.horizontalScroll
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.BoxWithConstraints
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.FlowColumn
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.absoluteOffset
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.requiredHeight
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyHorizontalGrid
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyHorizontalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.VerticalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.text.BasicText
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.foundation.text.InlineTextContent
import dev.keliver.compose.foundation.text.appendInlineContent
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.AssistChip
import dev.keliver.compose.material3.Badge
import dev.keliver.compose.material3.BadgedBox
import dev.keliver.compose.material3.BottomAppBar
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.CenterAlignedTopAppBar
import dev.keliver.compose.material3.DismissibleDrawerSheet
import dev.keliver.compose.material3.DismissibleNavigationDrawer
import dev.keliver.compose.material3.DockedSearchBar
import dev.keliver.compose.material3.ElevatedAssistChip
import dev.keliver.compose.material3.ElevatedButton
import dev.keliver.compose.material3.ElevatedCard
import dev.keliver.compose.material3.ElevatedFilterChip
import dev.keliver.compose.material3.ElevatedSuggestionChip
import dev.keliver.compose.material3.ExposedDropdownMenuBox
import dev.keliver.compose.material3.ExtendedFloatingActionButton
import dev.keliver.compose.material3.FilledIconButton
import dev.keliver.compose.material3.FilledIconToggleButton
import dev.keliver.compose.material3.FilledTonalButton
import dev.keliver.compose.material3.FilledTonalIconButton
import dev.keliver.compose.material3.FilledTonalIconToggleButton
import dev.keliver.compose.material3.FilterChip
import dev.keliver.compose.material3.FloatingActionButton
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.material3.IconToggleButton
import dev.keliver.compose.material3.InputChip
import dev.keliver.compose.material3.LargeFloatingActionButton
import dev.keliver.compose.material3.LargeTopAppBar
import dev.keliver.compose.material3.LeadingIconTab
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.MaterialTheme as GuestMaterialTheme
import dev.keliver.compose.material3.MediumTopAppBar
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.MultiChoiceSegmentedButtonRow
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.NavigationDrawerItem
import dev.keliver.compose.material3.NavigationRail
import dev.keliver.compose.material3.NavigationRailItem
import dev.keliver.compose.material3.OutlinedButton
import dev.keliver.compose.material3.OutlinedCard
import dev.keliver.compose.material3.OutlinedIconButton
import dev.keliver.compose.material3.OutlinedIconToggleButton
import dev.keliver.compose.material3.OutlinedSecureTextField
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.PermanentDrawerSheet
import dev.keliver.compose.material3.PermanentNavigationDrawer
import dev.keliver.compose.material3.PrimaryScrollableTabRow
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.ProvideTextStyle
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.ScrollableTabRow
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.SearchBarDefaults
import dev.keliver.compose.material3.SecondaryScrollableTabRow
import dev.keliver.compose.material3.SecondaryTabRow
import dev.keliver.compose.material3.SecureTextField
import dev.keliver.compose.material3.SegmentedButton
import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
import dev.keliver.compose.material3.SmallFloatingActionButton
import dev.keliver.compose.material3.Snackbar
import dev.keliver.compose.material3.SuggestionChip
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.SwipeToDismissBox
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.TabRow
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.material3.WideNavigationRail
import dev.keliver.compose.material3.WideNavigationRailItem
import dev.keliver.compose.material3.carousel.HorizontalCenteredHeroCarousel
import dev.keliver.compose.material3.carousel.HorizontalMultiBrowseCarousel
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshBox
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.draw.rotate
import dev.keliver.compose.ui.draw.scale
import dev.keliver.compose.ui.draw.shadow
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.text.Placeholder
import dev.keliver.compose.ui.text.PlaceholderVerticalAlign
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.TreeWeights
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One level of a widget kind as a guest sends it, nested on the host as many times as asked: what each kind costs the UI thread's
 * stack per level (StackLevelsIosTest measures it; NestedLevelsTest checks that the copies build and draw). The guest composes the
 * level once around a marker text; its wire (every batch until the host has nothing more to ask, as a lazy list's window or a
 * subcomposing box needs) is copied with new ids, each copy where the marker was in the one before.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
internal object NestedLevels {
  private const val MARKER = "nested-levels-marker"

  private val tabRowSize: Modifier get() = Modifier.width(400.dp).height(400.dp)

  /** The kinds measured, by name. */
  val kinds: Map<String, @Composable (@Composable () -> Unit) -> Unit> = linkedMapOf(
    "box" to { hole -> Box { hole() } },
    "card" to { hole -> Card { hole() } },
    "surface" to { hole -> Surface { hole() } },
    "scaffold" to { hole -> Scaffold { hole() } },
    // A scrolling level needs a bounded height inside the one above (Compose refuses an unbounded one): one height element each.
    "lazyColumn" to { hole -> LazyColumn(Modifier.height(400.dp)) { item { hole() } } },
    "boxWithConstraints" to { hole -> BoxWithConstraints { hole() } },
    "pager" to { hole -> HorizontalPager(rememberPagerState { 1 }) { hole() } },
    "animatedVisibility" to { hole -> AnimatedVisibility(true) { hole() } },
    "animatedContent" to { hole -> AnimatedContent(1) { hole() } },
    "verticalScroll" to { hole -> Box(Modifier.height(400.dp).verticalScroll(rememberScrollState())) { hole() } },
    "clickable" to { hole -> Box(Modifier.clickable {}) { hole() } },
    "graphicsLayer" to { hole -> Box(Modifier.graphicsLayer(alpha = 0.5f)) { hole() } },
    "clip" to { hole -> Box(Modifier.clip(RoundedCornerShape(8.dp))) { hole() } },
    "rotation" to { hole -> Box(Modifier.graphicsLayer(rotationZ = 1f)) { hole() } },
    // Many modifiers that each draw into a layer of their own, for few weight units: the worst for Android's drawing thread.
    "layers" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.graphicsLayer(alpha = 0.5f) }) { hole() } },
    "clips" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.clip(RoundedCornerShape(8.dp)) }) { hole() } },
    "rotations" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.graphicsLayer(rotationZ = 1f) }) { hole() } },
    "honest" to { hole -> Scaffold(Modifier.height(400.dp)) { LazyColumn { item { Card { Row { Column { hole() } } } } } } },
    // Layout containers. Skipped: ExtraLazyItem (only inside a lazy list; lazyColumn's item is it).
    "row" to { hole -> Row { hole() } },
    "column" to { hole -> Column { hole() } },
    "flowRow" to { hole -> FlowRow { hole() } },
    "flowColumn" to { hole -> FlowColumn { hole() } },
    "lazyRow" to { hole -> LazyRow(Modifier.width(400.dp)) { item { hole() } } },
    "lazyVerticalGrid" to { hole -> LazyVerticalGrid(GridCells.Fixed(1), Modifier.height(400.dp)) { item { hole() } } },
    "lazyHorizontalGrid" to { hole -> LazyHorizontalGrid(GridCells.Fixed(1), Modifier.width(400.dp).height(400.dp)) { item { hole() } } },
    "lazyVerticalStaggeredGrid" to { hole ->
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(1), Modifier.height(400.dp)) { item { hole() } }
    },
    "lazyHorizontalStaggeredGrid" to { hole ->
      LazyHorizontalStaggeredGrid(StaggeredGridCells.Fixed(1), Modifier.width(400.dp).height(400.dp)) { item { hole() } }
    },
    "verticalPager" to { hole -> VerticalPager(rememberPagerState { 1 }, Modifier.height(400.dp)) { hole() } },
    "horizontalMultiBrowseCarousel" to { hole ->
      HorizontalMultiBrowseCarousel(rememberCarouselState { 1 }, 200.dp, Modifier.width(400.dp).height(400.dp)) { hole() }
    },
    "horizontalUncontainedCarousel" to { hole ->
      HorizontalUncontainedCarousel(rememberCarouselState { 1 }, 200.dp, Modifier.width(400.dp).height(400.dp)) { hole() }
    },
    "horizontalCenteredHeroCarousel" to { hole ->
      HorizontalCenteredHeroCarousel(rememberCarouselState { 1 }, Modifier.width(400.dp).height(400.dp)) { hole() }
    },
    // Animation. Skipped: AnimatedVisibility's MutableTransitionState forms (not in the guest API).
    "columnAnimatedVisibility" to { hole -> Column { AnimatedVisibility(true) { hole() } } },
    "rowAnimatedVisibility" to { hole -> Row { AnimatedVisibility(true) { hole() } } },
    "crossfade" to { hole -> Crossfade(1) { hole() } },
    "sharedTransitionLayout" to { hole -> SharedTransitionLayout { hole() } },
    // Theme scopes.
    "materialTheme" to { hole -> GuestMaterialTheme { hole() } },
    "provideTextStyle" to { hole -> ProvideTextStyle(TextStyle.Default) { hole() } },
    // The retained stack and its epoch and section containers.
    "retained" to { hole -> ExtraRetained(backHandled = 0, onBack = {}) { ExtraRetainedEntry(key = "shown", hostBack = false) { hole() } } },
    "contentEpoch" to { hole -> ExtraContentEpoch(epoch = 0) { hole() } },
    "entrySection" to { hole -> ExtraEntrySection(contentEpoch = 0) { hole() } },
    // Surfaces and cards.
    "surfaceClickable" to { hole -> Surface(onClick = {}) { hole() } },
    "surfaceSelectable" to { hole -> Surface(selected = true, onClick = {}) { hole() } },
    "surfaceToggleable" to { hole -> Surface(checked = true, onCheckedChange = {}) { hole() } },
    "cardClickable" to { hole -> Card(onClick = {}) { hole() } },
    "elevatedCard" to { hole -> ElevatedCard { hole() } },
    "elevatedCardClickable" to { hole -> ElevatedCard(onClick = {}) { hole() } },
    "outlinedCard" to { hole -> OutlinedCard { hole() } },
    "outlinedCardClickable" to { hole -> OutlinedCard(onClick = {}) { hole() } },
    // Buttons and chips.
    "button" to { hole -> Button(onClick = {}) { hole() } },
    "textButton" to { hole -> TextButton(onClick = {}) { hole() } },
    "outlinedButton" to { hole -> OutlinedButton(onClick = {}) { hole() } },
    "elevatedButton" to { hole -> ElevatedButton(onClick = {}) { hole() } },
    "filledTonalButton" to { hole -> FilledTonalButton(onClick = {}) { hole() } },
    "iconButton" to { hole -> IconButton(onClick = {}) { hole() } },
    "filledIconButton" to { hole -> FilledIconButton(onClick = {}) { hole() } },
    "filledTonalIconButton" to { hole -> FilledTonalIconButton(onClick = {}) { hole() } },
    "outlinedIconButton" to { hole -> OutlinedIconButton(onClick = {}) { hole() } },
    "iconToggleButton" to { hole -> IconToggleButton(checked = true, onCheckedChange = {}) { hole() } },
    "filledIconToggleButton" to { hole -> FilledIconToggleButton(checked = true, onCheckedChange = {}) { hole() } },
    "filledTonalIconToggleButton" to { hole -> FilledTonalIconToggleButton(checked = true, onCheckedChange = {}) { hole() } },
    "outlinedIconToggleButton" to { hole -> OutlinedIconToggleButton(checked = true, onCheckedChange = {}) { hole() } },
    "floatingActionButton" to { hole -> FloatingActionButton(onClick = {}) { hole() } },
    "smallFloatingActionButton" to { hole -> SmallFloatingActionButton(onClick = {}) { hole() } },
    "largeFloatingActionButton" to { hole -> LargeFloatingActionButton(onClick = {}) { hole() } },
    "extendedFloatingActionButton" to { hole -> ExtendedFloatingActionButton(onClick = {}) { hole() } },
    // The hole is in the icon slot: nested in the text slot, the deepest level did not draw.
    "extendedFloatingActionButtonIcon" to { hole -> ExtendedFloatingActionButton(text = {}, icon = { hole() }, onClick = {}) },
    "assistChip" to { hole -> AssistChip(onClick = {}, label = { hole() }) },
    "elevatedAssistChip" to { hole -> ElevatedAssistChip(onClick = {}, label = { hole() }) },
    "filterChip" to { hole -> FilterChip(selected = true, onClick = {}, label = { hole() }) },
    "elevatedFilterChip" to { hole -> ElevatedFilterChip(selected = true, onClick = {}, label = { hole() }) },
    "inputChip" to { hole -> InputChip(selected = true, onClick = {}, label = { hole() }) },
    "suggestionChip" to { hole -> SuggestionChip(onClick = {}, label = { hole() }) },
    "elevatedSuggestionChip" to { hole -> ElevatedSuggestionChip(onClick = {}, label = { hole() }) },
    "singleChoiceSegmentedButtonRow" to { hole ->
      SingleChoiceSegmentedButtonRow { SegmentedButton(selected = true, onClick = {}, shape = RectangleShape, label = { hole() }) }
    },
    "multiChoiceSegmentedButtonRow" to { hole ->
      MultiChoiceSegmentedButtonRow { SegmentedButton(checked = true, onCheckedChange = {}, shape = RectangleShape, label = { hole() }) }
    },
    // Badges, list items, switches, snackbars and refresh.
    "badge" to { hole -> Badge { hole() } },
    "badgedBox" to { hole -> BadgedBox(badge = {}) { hole() } },
    "listItem" to { hole -> ListItem(headlineContent = { hole() }) },
    "switch" to { hole -> Switch(checked = true, onCheckedChange = {}, thumbContent = { hole() }) },
    // Skipped: SnackbarHost (its slot composes only while a message shows).
    "snackbar" to { hole -> Snackbar { hole() } },
    "swipeToDismissBox" to { hole -> SwipeToDismissBox(rememberSwipeToDismissBoxState(), backgroundContent = {}) { hole() } },
    "pullToRefreshBox" to { hole -> PullToRefreshBox(isRefreshing = false, onRefresh = {}) { hole() } },
    // Text and text fields (a slot of each).
    "text" to { hole ->
      Text(
        buildAnnotatedString { appendInlineContent("hole") },
        inlineContent = mapOf("hole" to InlineTextContent(Placeholder(300.sp, 300.sp, PlaceholderVerticalAlign.Top)) { hole() }),
      )
    },
    "basicText" to { hole ->
      BasicText(
        buildAnnotatedString { appendInlineContent("hole") },
        inlineContent = mapOf("hole" to InlineTextContent(Placeholder(300.sp, 300.sp, PlaceholderVerticalAlign.Top)) { hole() }),
      )
    },
    "basicTextField" to { hole -> BasicTextField(value = "", onValueChange = {}, decorationBox = { hole() }) },
    "textField" to { hole -> TextField(value = "", onValueChange = {}, leadingIcon = { hole() }) },
    "textFieldState" to { hole -> TextField(state = remember { TextFieldState() }, leadingIcon = { hole() }) },
    "outlinedTextField" to { hole -> OutlinedTextField(value = "", onValueChange = {}, leadingIcon = { hole() }) },
    "outlinedTextFieldState" to { hole -> OutlinedTextField(state = remember { TextFieldState() }, leadingIcon = { hole() }) },
    "secureTextField" to { hole -> SecureTextField(state = remember { TextFieldState() }, leadingIcon = { hole() }) },
    "outlinedSecureTextField" to { hole -> OutlinedSecureTextField(state = remember { TextFieldState() }, leadingIcon = { hole() }) },
    // Bars, rails, tabs and drawers.
    "topAppBar" to { hole -> TopAppBar(title = { hole() }) },
    "centerAlignedTopAppBar" to { hole -> CenterAlignedTopAppBar(title = { hole() }) },
    // Medium and large bars compose their title twice (the collapsed and the expanded row), so a bar in a title doubles at each
    // level: the hole is in the actions, composed once.
    "mediumTopAppBar" to { hole -> MediumTopAppBar(title = {}, actions = { hole() }) },
    "largeTopAppBar" to { hole -> LargeTopAppBar(title = {}, actions = { hole() }) },
    "bottomAppBar" to { hole -> BottomAppBar { hole() } },
    "bottomAppBarActions" to { hole -> BottomAppBar(actions = { hole() }) },
    "navigationBar" to { hole -> NavigationBar { hole() } },
    "navigationBarItem" to { hole -> NavigationBar { NavigationBarItem(selected = true, onClick = {}, icon = { hole() }) } },
    "navigationRail" to { hole -> NavigationRail { hole() } },
    "navigationRailItem" to { hole -> NavigationRailItem(selected = true, onClick = {}, icon = { hole() }) },
    // The rail pads its content from the top: without a height of its own the constraints run out after some levels.
    "wideNavigationRail" to { hole -> WideNavigationRail(modifier = Modifier.requiredHeight(400.dp)) { hole() } },
    "wideNavigationRailItem" to { hole ->
      WideNavigationRailItem(selected = true, onClick = {}, icon = { hole() }, label = null, railExpanded = false)
    },
    // A tab row asks its tabs for their intrinsic size, which a tab row inside refuses (it subcomposes) unless its own size is
    // fixed: each is given one.
    "primaryTabRow" to { hole -> PrimaryTabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "secondaryTabRow" to { hole -> SecondaryTabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "primaryScrollableTabRow" to { hole -> PrimaryScrollableTabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "secondaryScrollableTabRow" to { hole -> SecondaryScrollableTabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "scrollableTabRow" to { hole -> ScrollableTabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "tabRow" to { hole -> TabRow(selectedTabIndex = 0, modifier = tabRowSize) { hole() } },
    "tab" to { hole -> Tab(selected = true, onClick = {}, text = { hole() }) },
    "tabColumn" to { hole -> Tab(selected = true, onClick = {}) { hole() } },
    "leadingIconTab" to { hole -> LeadingIconTab(selected = true, onClick = {}, text = { hole() }, icon = {}) },
    "modalNavigationDrawer" to { hole -> ModalNavigationDrawer(drawerContent = {}) { hole() } },
    "dismissibleNavigationDrawer" to { hole -> DismissibleNavigationDrawer(drawerContent = {}) { hole() } },
    "permanentNavigationDrawer" to { hole -> PermanentNavigationDrawer(drawerContent = {}) { hole() } },
    "modalDrawerSheet" to { hole -> ModalDrawerSheet { hole() } },
    "dismissibleDrawerSheet" to { hole -> DismissibleDrawerSheet { hole() } },
    "permanentDrawerSheet" to { hole -> PermanentDrawerSheet { hole() } },
    "navigationDrawerItem" to { hole -> NavigationDrawerItem(label = { hole() }, selected = true, onClick = {}) },
    // The overlays group. Skipped, each a window or a popup of its own that does not nest in place: Dialog, Popup, AlertDialog,
    // BasicAlertDialog, ModalBottomSheet, DropdownMenu, ExposedDropdownMenu, PlainTooltip and RichTooltip (only in a tooltip's popup).
    // DropdownMenuItem lives only in a menu. From the pickers group: DatePickerDialog and TimePickerDialog (windows), TimePicker and
    // TimeInput (no slot), DatePicker and DateRangePicker (their title slots sit on a whole calendar; no screen nests there).
    "bottomSheetScaffold" to { hole -> BottomSheetScaffold(sheetContent = {}, modifier = Modifier.height(400.dp)) { hole() } },
    "tooltipBox" to { hole ->
      TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(), tooltip = {}, state = rememberTooltipState()) { hole() }
    },
    "exposedDropdownMenuBox" to { hole -> ExposedDropdownMenuBox(expanded = false, onExpandedChange = {}) { hole() } },
    "searchBar" to { hole -> SearchBar(inputField = { hole() }, expanded = false, onExpandedChange = {}) {} },
    "dockedSearchBar" to { hole -> DockedSearchBar(inputField = { hole() }, expanded = false, onExpandedChange = {}) {} },
    "searchBarInputField" to { hole ->
      SearchBarDefaults.InputField(
        query = "",
        onQueryChange = {},
        onSearch = {},
        expanded = false,
        onExpandedChange = {},
        leadingIcon = { hole() },
      )
    },
    // Modifier elements that draw into a layer, 20 of each on one box (layers, clips and rotations above are three more).
    // Skipped: clipToBounds, blur, dropShadow and innerShadow (not in the guest API), sharedElement and sharedBounds (need a shared
    // transition's and a visibility's scope on each element).
    "recordedLayers" to twenty { graphicsLayer { alpha = 0.5f } },
    "alphas" to twenty { alpha(0.5f) },
    "shadows" to twenty { shadow(4.dp) },
    "rotates" to twenty { rotate(1f) },
    "scales" to twenty { scale(0.99f) },
    "scalesXY" to twenty { scale(0.99f, 0.99f) },
    "offsets" to twenty { offset { IntOffset(1, 0) } },
    "absoluteOffsets" to twenty { absoluteOffset { IntOffset(1, 0) } },
    "animateContentSizes" to twenty { animateContentSize() },
    "animateContentSizesAligned" to twenty { animateContentSize(alignment = Alignment.TopStart) },
    // Each scroll gives what is inside it an unbounded size, so each needs a bound of its own.
    "scrollsVertical" to twenty { height(400.dp).verticalScroll(rememberScrollState()) },
    "scrollsHorizontal" to twenty { width(400.dp).horizontalScroll(rememberScrollState()) },
    // maskClip exists only inside a carousel's item.
    "maskClips" to { hole ->
      HorizontalUncontainedCarousel(rememberCarouselState { 1 }, 200.dp, Modifier.width(400.dp).height(400.dp)) {
        var masked: Modifier = Modifier
        repeat(20) { masked = masked.maskClip(RoundedCornerShape(8.dp)) }
        Box(masked) { hole() }
      }
    },
  )

  /** A level of one box with 20 of one modifier element. */
  private fun twenty(add: @Composable Modifier.() -> Modifier): @Composable (@Composable () -> Unit) -> Unit = { hole ->
    var modifier: Modifier = Modifier
    repeat(20) { modifier = modifier.add() }
    Box(modifier) { hole() }
  }

  /**
   * What [draw] did: the refusal, if any, the guest's nodes and modifier elements per level, and whether the deepest copy's marker
   * drew (every level above it composed).
   */
  class Drawn(
    val refused: Throwable?,
    val nodesPerLevel: Int,
    val elementsPerLevel: Int,
    val markerShown: Boolean,
    /** What one level weighs on a path, as the host adapter weighs it: each node and element with its drawing layers (TreeWeights). */
    val weightPerLevel: Int,
  )

  /** [levels] nested copies of [kind]'s level, drawn under the root. [maxTreeWeight] is the adapter's limit. */
  fun draw(kind: String, levels: Int, maxTreeWeight: Int = 1_000_000_000): Drawn {
    val level = kinds.getValue(kind)
    var drawn: Drawn? = null
    runComposeUiTest {
      val tap = EventTap()
      val host = guestOnHost(tap = tap, maxTreeWeight = maxTreeWeight) {
        // A recorded layer (graphicsLayer) is sent only to a host that draws recordings.
        CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { level { Text(MARKER) } }
      }
      try {
        setContent { MaterialTheme { host.root.Render(null) } }
        repeat(6) {
          waitForIdle()
          host.pump()
        }
        waitForIdle()
        val captured = host.wire.flatMap { Json.decodeFromString(ListSerializer(Change.serializer()), it) }
        // From here the host's events (the copies' lists asking for windows) go nowhere: the guest has none of these ids.
        tap.hold = true
        val (batch, nodes, elements) = nest(captured, levels)
        val refused = runCatching { host.applyRaw(batch) }.exceptionOrNull()
        waitForIdle()
        val shown = onAllNodesWithText(MARKER).fetchSemanticsNodes().isNotEmpty()
        drawn = Drawn(refused, nodes, elements, shown, weightPerLevel(captured))
      } finally {
        host.close()
      }
    }
    return drawn!!
  }

  private val protocol = KeliverComposeHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)

  /**
   * One level's weight: every node of the guest's tree but the marker text, with its last modifier change's elements, weighed by the
   * root's drawing-layer table. Exact where a level is one chain (box, clip, layers, clips, rotations: each node holds the next); for a
   * kind with nodes beside the chain (a scaffold's bars) it is an upper bound, so the level count "at the limit" is never too high.
   */
  @OptIn(KeliverFrameMarksApi::class)
  private fun weightPerLevel(captured: List<Change>): Int {
    val marker = captured.filterIsInstance<PropertyChange>().first { MARKER in it.value.toString() }.id
    val nodes = captured.filterIsInstance<Create>().filter { it.id != marker }
    val modifiers = captured.filterIsInstance<ModifierChange>().filter { it.id != marker }.groupBy { it.id }.mapValues { it.value.last() }
    return nodes.sumOf { node ->
      TreeWeights.widgetWeight(protocol.widgetLayers(node.tag)) +
        modifiers[node.id]?.elements.orEmpty().filterNot { FrameCacheTags.isReserved(it.tag.value) }
          .sumOf { TreeWeights.elementWeight(protocol.modifierLayers(it.tag)) }
    }
  }

  private fun nest(captured: List<Change>, levels: Int): Triple<List<Change>, Int, Int> {
    val marker = captured.filterIsInstance<PropertyChange>().first { MARKER in it.value.toString() }.id
    val hole = captured.filterIsInstance<ChildrenChange.Add>().first { it.childId == marker }
    val rootAdds = captured.filterIsInstance<ChildrenChange.Add>().filter { it.id == Id.Root }
    val stride = captured.maxOf { maxOf(it.id.value, (it as? ChildrenChange.Add)?.childId?.value ?: 0) } + 1
    fun Id.at(k: Int) = if (this == Id.Root) this else Id(value + (k + 1) * stride)

    val batch = ArrayList<Change>()
    // The guest's own tree leaves first: the copies replace it.
    repeat(rootAdds.size) { batch += ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false) }
    // The deepest copy first, so that each copy's hole takes a child that exists already.
    for (k in levels - 1 downTo 0) {
      val last = k == levels - 1
      for (change in captured) {
        if (!last && change.id == marker) continue
        batch += when (change) {
          is Create -> Create(change.id.at(k), change.tag)
          is PropertyChange -> PropertyChange(change.id.at(k), change.widgetTag, change.propertyTag, change.value)
          is ModifierChange -> ModifierChange(change.id.at(k), change.elements)
          is ChildrenChange.Add -> when {
            change.id == Id.Root && k > 0 -> continue
            change.id == Id.Root -> ChildrenChange.Add(Id.Root, change.tag, change.childId.at(k), change.index)
            change === hole && !last -> ChildrenChange.Add(hole.id.at(k), hole.tag, rootAdds.first().childId.at(k + 1), hole.index)
            else -> ChildrenChange.Add(change.id.at(k), change.tag, change.childId.at(k), change.index)
          }
          is ChildrenChange.Move -> ChildrenChange.Move(change.id.at(k), change.tag, change.fromIndex, change.toIndex, change.count)
          is ChildrenChange.Remove -> if (change.id == Id.Root) continue else ChildrenChange.Remove(change.id.at(k), change.tag, change.index, change.detach)
        }
      }
    }
    val nodes = captured.filterIsInstance<Create>().count { it.id != marker }
    val elements = captured.filterIsInstance<ModifierChange>().filter { it.id != marker }.groupBy { it.id }.values.sumOf { it.last().elements.size }
    return Triple(batch, nodes, elements)
  }
}
