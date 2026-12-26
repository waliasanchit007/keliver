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

// What the corpus is known not to show, one list for every platform: CorpusTest asserts it on the JVM and the iOS simulator, and
// CorpusGoldenAndroidTest on Android, without the samples it does not compare (they draw in a window of their own). Android kept
// a copy until 2026-12-26, which missed `combinedClickable` for three nights.

/** The samples whose native image is one colour (nothing drawn), each with why. Asserted exactly. */
internal val EXPECTED_BLANK: Map<String, String> = listOf(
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
internal val UNOBSERVABLE: Map<String, String> = run {
  val semantic = "draws nothing: a semantics, focus, visibility or click argument; the host tests (FocusTest, PressSignalTest, the frame hooks) cover its effect"
  val layout = "the hosted box wraps a 24 x 16 dp child, so a wrap-content alignment or an aspect ratio finds no extra room to show; a sample in a larger frame is a follow-up (MS4-05b)"
  val scroll = "the content fits, so it does not scroll; a scrolling sample is a follow-up (MS4-05b)"
  val animation = "no size change happens, so the animation spec and the alignment have nothing to animate; a follow-up that changes the size"
  val item = "no item is added, moved or removed in a still picture, so its specs have nothing to animate; AnimateItemSameSourceTest draws all three moving, " +
    "frame by frame against native Compose (MS4-20c)"
  val popup = "the tooltip is a popup, which this corpus's capture of the slot does not include (the anchor is all it draws); TooltipsTest draws both tooltips " +
    "and compares them pixel by pixel (MS4-17b)"
  val window = "`usePlatformDefaultWidth = false` changes nothing for content narrower than the platform's width; WindowsAndDatesTest compares a " +
    "full-width dialog pixel by pixel (design section 55)"
  val baseline = "the sample's box holds no text, so it has no baseline to pad from; BaselinesTest draws all four overloads on text and compares them pixel by pixel (§52)"
  mapOf(
    "BasicAlertDialog(onDismissRequest,modifier,properties,content)#explicit" to "$window; and a padding with no background moves nothing in a dialog that " +
      "centres its content",
    "Dialog(onDismissRequest,properties,content)#explicit" to window,
    "ExposedDropdownMenuBoxScope.menuAnchor(type,enabled)#explicit" to "the anchor draws nothing itself: it tells the menu where its field is and makes the field open it; " +
      "ExposedDropdownTest draws the open menu at the anchor and compares it pixel by pixel, and its taps reach the guest (MS4-17h)",
    "LazyGridItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit" to item,
    "LazyItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit" to item,
    "LazyStaggeredGridItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit" to item,
    "Popup(popupPositionProvider,onDismissRequest,properties,content)#explicit" to "a popup that takes the focus looks the same; WindowsAndDatesTest taps outside " +
      "one that does and one that does not close (design section 55)",
    "TooltipScope.PlainTooltip(modifier,caretShape,maxWidth,shape,contentColor,containerColor,tonalElevation,shadowElevation,content)#explicit" to popup,
    "TooltipScope.RichTooltip(modifier,title,action,caretShape,maxWidth,shape,colors,tonalElevation,shadowElevation,text)#explicit" to popup,
    "animateContentSize(animationSpec,alignment,finishedListener)#explicit" to animation,
    "animateContentSize(animationSpec,finishedListener)#explicit" to animation,
    "aspectRatio(ratio,matchHeightConstraintsFirst)#explicit" to layout,
    "clickable(enabled,onClickLabel,role,interactionSource,onClick)#explicit" to semantic,
    "combinedClickable(enabled,onClickLabel,role,onLongClickLabel,onLongClick,onDoubleClick,hapticFeedbackEnabled,interactionSource,onClick)#explicit" to semantic,
    "focusable(enabled,interactionSource)#explicit" to semantic,
    "horizontalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
    "onFirstVisible(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
    "onVisibilityChanged(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
    "paddingFrom(alignmentLine,before:Dp,after)#explicit" to baseline,
    "paddingFrom(alignmentLine,before:TextUnit,after)#explicit" to baseline,
    "paddingFromBaseline(top:Dp,bottom)#explicit" to baseline,
    "paddingFromBaseline(top:TextUnit,bottom)#explicit" to baseline,
    "selectable(selected,enabled,role,interactionSource,onClick)#explicit" to semantic,
    "toggleable(value,enabled,role,interactionSource,onValueChange)#explicit" to semantic,
    "triStateToggleable(state,enabled,role,interactionSource,onClick)#explicit" to semantic,
    "verticalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
    "wrapContentHeight(align,unbounded)#explicit" to layout,
    "wrapContentSize(align,unbounded)#explicit" to layout,
    "wrapContentWidth(align,unbounded)#explicit" to layout,
  )
}
