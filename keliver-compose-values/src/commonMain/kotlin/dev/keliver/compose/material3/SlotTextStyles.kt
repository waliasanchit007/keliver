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
package dev.keliver.compose.material3

import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place

/**
 * The text style Material gives a widget's slot, so that `LocalTextStyle.current.fontSize` inside a Button answers what the Button draws
 * with (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"). A slot that is not named here is one whose style the guest does not know (a
 * text field's label, whose style moves; an app's own component): a read there answers nothing of the scope around it. What is DRAWN does
 * not depend on this table: the host resolves `LocalTextStyle` itself. The one exception is a text drawn in a `Canvas` on a Keliver 0.5.0
 * host, which does not read the style's name and draws the numbers from here (`textStyleWire` in keliver-compose-calls, `known`).
 *
 * Every entry is compared with Material's own slot by `SlotTextStylesTest`.
 */
@KeliverGeneratedApi
public object SlotTextStyles {
  /** [role]: the theme's style the slot takes. [over]: merged over the one around the widget, else in its place. */
  private class Style(val over: Boolean, val role: (Typography) -> TextStyle)

  private fun merged(role: (Typography) -> TextStyle) = Style(over = true, role)
  private fun replaced(role: (Typography) -> TextStyle) = Style(over = false, role)

  private val fields = listOf("TextField", "OutlinedTextField", "SecureTextField", "OutlinedSecureTextField")
  private val chips = listOf("AssistChip", "ElevatedAssistChip", "FilterChip", "ElevatedFilterChip", "InputChip")
  private val suggestions = listOf("SuggestionChip", "ElevatedSuggestionChip")

  private val styles: Map<String, Style> = listOf(
    merged { it.labelLarge } to listOf(
      "Button.content", "ElevatedButton.content", "FilledTonalButton.content", "OutlinedButton.content", "TextButton.content",
      "FloatingActionButton.content", "SmallFloatingActionButton.content", "LargeFloatingActionButton.content",
      "ExtendedFloatingActionButton.content", "ExtendedFloatingActionButton.text", "ExtendedFloatingActionButton.icon",
      "SegmentedButton.label", "DropdownMenuItem.text", "DropdownMenuItem.leadingIcon", "DropdownMenuItem.trailingIcon",
      "AlertDialog.confirmButton", "AlertDialog.dismissButton",
    ),
    merged { it.titleLarge } to listOf("TopAppBar.title", "CenterAlignedTopAppBar.title"),
    merged { it.headlineSmall } to listOf("AlertDialog.title"),
    merged { it.bodyLarge } to listOf("ListItem.headlineContent") + fields.flatMap { listOf("$it.placeholder", "$it.prefix", "$it.suffix") },
    merged { it.bodyMedium } to listOf("ListItem.supportingContent", "AlertDialog.text"),
    merged { it.bodySmall } to fields.map { "$it.supportingText" },
    merged { it.labelMedium } to listOf("NavigationBarItem.label", "NavigationRailItem.label"),
    merged { it.labelSmall } to listOf("ListItem.overlineContent", "ListItem.trailingContent", "Badge.content"),
    merged { it.titleSmall.copy(textAlign = TextAlign.Center) } to listOf("Tab.text", "LeadingIconTab.text"),
    replaced { it.labelLarge } to
      chips.flatMap { listOf("$it.label", "$it.leadingIcon", "$it.trailingIcon") } + suggestions.flatMap { listOf("$it.label", "$it.icon") } +
      listOf("InputChip.avatar", "Snackbar.action", "RichTooltip.action"),
    replaced { it.bodyMedium } to listOf("Snackbar.content", "Snackbar.dismissAction", "RichTooltip.text"),
    replaced { it.titleSmall } to listOf("RichTooltip.title"),
    replaced { it.bodySmall } to listOf("PlainTooltip.content"),
  ).flatMap { (style, slots) -> slots.map { it to style } }.toMap()

  /** The slots that leave the text style that is around their widget. */
  private val around: Set<String> = setOf(
    "Surface.content", "Card.content", "ElevatedCard.content", "OutlinedCard.content",
    "IconButton.content", "FilledIconButton.content", "FilledTonalIconButton.content", "OutlinedIconButton.content",
    "IconToggleButton.content", "FilledIconToggleButton.content", "FilledTonalIconToggleButton.content", "OutlinedIconToggleButton.content",
    "Scaffold.topBar", "Scaffold.bottomBar", "Scaffold.snackbarHost", "Scaffold.floatingActionButton", "Scaffold.content",
    "TopAppBar.navigationIcon", "TopAppBar.actions", "CenterAlignedTopAppBar.navigationIcon", "CenterAlignedTopAppBar.actions",
    "MediumTopAppBar.navigationIcon", "MediumTopAppBar.actions", "LargeTopAppBar.navigationIcon", "LargeTopAppBar.actions",
    "BottomAppBar.actions", "BottomAppBar.floatingActionButton", "BottomAppBar.content",
    "NavigationBar.content", "NavigationBarItem.icon", "NavigationRail.header", "NavigationRail.content", "NavigationRailItem.icon",
    "PrimaryTabRow.tabs", "SecondaryTabRow.tabs", "PrimaryScrollableTabRow.tabs", "SecondaryScrollableTabRow.tabs",
    "TabRow.tabs", "ScrollableTabRow.tabs", "Tab.icon", "Tab.content", "LeadingIconTab.icon",
    "ListItem.leadingContent", "BadgedBox.badge", "BadgedBox.content", "Switch.thumbContent",
    "ModalNavigationDrawer.drawerContent", "ModalNavigationDrawer.content", "DismissibleNavigationDrawer.drawerContent",
    "DismissibleNavigationDrawer.content", "PermanentNavigationDrawer.drawerContent", "PermanentNavigationDrawer.content",
    "ModalDrawerSheet.content", "DismissibleDrawerSheet.content", "PermanentDrawerSheet.content",
    "NavigationDrawerItem.label", "NavigationDrawerItem.icon", "NavigationDrawerItem.badge",
    "SwipeToDismissBox.backgroundContent", "SwipeToDismissBox.content", "PullToRefreshBox.content",
    "SingleChoiceSegmentedButtonRow.content", "MultiChoiceSegmentedButtonRow.content",
    "AlertDialog.icon", "BasicAlertDialog.content", "ModalBottomSheet.content", "BottomSheetScaffold.sheetContent", "BottomSheetScaffold.content",
    "DropdownMenu.content", "ExposedDropdownMenuBox.content", "ExposedDropdownMenu.content", "TooltipBox.tooltip", "TooltipBox.content",
  ) + fields.flatMap { listOf("$it.leadingIcon", "$it.trailingIcon") }

  /** The slots whose style the guest knows, under the generated stubs' names (`"Button.content"`). */
  public val slots: Set<String> get() = styles.keys + around

  /** What `LocalTextStyle.current` answers in [slot], the place [place]; [outer] is the style around the widget. */
  internal fun reading(slot: String, typography: Typography, outer: TextStyle, place: Place): TextStyle {
    val style = styles[slot] ?: return if (slot in around) TextStyle.localOf(place, outer) else TextStyle.localOf(place)
    return TextStyle.localOf(place, style.role(typography), outer.takeIf { style.over })
  }
}
