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
package dev.keliver.pictures

import androidx.compose.runtime.Composable

/**
 * A pair: the legacy function and the tool's conversion of it ([legacy] and [converted] are the same file's function
 * before and after `convertPairs`), and the table entries it stands for (`Schema.Member`, as `legacy-members.json` keys
 * them).
 */
class PairOf(
  val id: String,
  val covers: List<String>,
  val legacy: @Composable () -> Unit,
  val converted: @Composable () -> Unit,
  /** True: drawn inside a Column of its own side (what a widget in a real screen has as its parent); false: the layout pairs. */
  val inColumn: Boolean,
  /** True: the pair opens a window of its own, which the semantics read but a picture of the window does not hold. */
  val dialog: Boolean,
  /** True: the converted side is a host-side function (a recipe's real body), called directly in the window with no guest. */
  val direct: Boolean = false,
)

/** The pairs that ARE a container (their own Column, Row, Box, list), which a Column around them would change. */
private val LAYOUT_PAIRS = setOf(
  "Column", "Row", "Box", "Spacer", "ColumnAligned", "RowSpaced", "RowGrow", "RowFlex", "BoxAligned", "ChildMargin",
  "LayoutSize", "ScrollColumn", "LazyColumn", "LazyRow",
  // These need a bounded parent (a tab row its width, a grid or a scroll its height): their own Column, filling the window.
  "TabRow", "LazyVerticalGrid", "LazyHorizontalGrid",
  // The pairs in a parent that has a size: the parent is part of the pair.
  "DividerSized", "VerticalDividerSized", "FillWidthAspectSized", "CornersSized", "FillMaxSizeSized", "ListItemSized",
)
private val DIALOG_PAIRS = setOf("AlertDialog", "Dialog")

private fun pair(id: String, covers: String, legacy: @Composable () -> Unit, converted: @Composable () -> Unit, direct: Boolean = false) =
  PairOf(id, covers.split(' ').filter { it.isNotEmpty() }, legacy, converted, id !in LAYOUT_PAIRS, id in DIALOG_PAIRS, direct)

/** A StyledText pair: the converted side is the real host-side recipe (the converted file imports `legacy.recipes.StyledText`). */
private fun styled(id: String, legacy: @Composable () -> Unit, converted: @Composable () -> Unit) =
  pair(id, "${M}StyledText", legacy, converted, direct = true)

private const val M = "KeliverMaterial."
private const val L = "RedwoodLayout."

val PAIRS: List<PairOf> = listOf(
  pair("Text", "${M}Text", { pictures.legacy.pair_Text() }, { pictures.converted.pair_Text() }),
  pair("TextPositional", "${M}Text", { pictures.legacy.pair_TextPositional() }, { pictures.converted.pair_TextPositional() }),
  pair("Button", "${M}Button", { pictures.legacy.pair_Button() }, { pictures.converted.pair_Button() }),
  pair("ButtonColoured", "${M}Button", { pictures.legacy.pair_ButtonColoured() }, { pictures.converted.pair_ButtonColoured() }),
  pair("ButtonDisabled", "${M}Button", { pictures.legacy.pair_ButtonDisabled() }, { pictures.converted.pair_ButtonDisabled() }),
  pair("OutlinedButton", "${M}OutlinedButton", { pictures.legacy.pair_OutlinedButton() }, { pictures.converted.pair_OutlinedButton() }),
  pair("TextButton", "${M}TextButton", { pictures.legacy.pair_TextButton() }, { pictures.converted.pair_TextButton() }),
  pair("ElevatedButton", "${M}ElevatedButton", { pictures.legacy.pair_ElevatedButton() }, { pictures.converted.pair_ElevatedButton() }),
  pair("FilledTonalButton", "${M}FilledTonalButton", { pictures.legacy.pair_FilledTonalButton() }, { pictures.converted.pair_FilledTonalButton() }),
  pair("TextField", "${M}TextField", { pictures.legacy.pair_TextField() }, { pictures.converted.pair_TextField() }),
  pair("TextFieldFilled", "${M}TextField", { pictures.legacy.pair_TextFieldFilled() }, { pictures.converted.pair_TextFieldFilled() }),
  pair("OutlinedTextField", "${M}OutlinedTextField", { pictures.legacy.pair_OutlinedTextField() }, { pictures.converted.pair_OutlinedTextField() }),
  pair("OutlinedTextFieldPlain", "${M}OutlinedTextField", { pictures.legacy.pair_OutlinedTextFieldPlain() }, { pictures.converted.pair_OutlinedTextFieldPlain() }),
  pair("OutlinedTextFieldLabelled", "${M}OutlinedTextField", { pictures.legacy.pair_OutlinedTextFieldLabelled() }, { pictures.converted.pair_OutlinedTextFieldLabelled() }),
  pair("Switch", "${M}Switch", { pictures.legacy.pair_Switch() }, { pictures.converted.pair_Switch() }),
  pair("Checkbox", "${M}Checkbox", { pictures.legacy.pair_Checkbox() }, { pictures.converted.pair_Checkbox() }),
  pair("Divider", "${M}Divider", { pictures.legacy.pair_Divider() }, { pictures.converted.pair_Divider() }),
  pair("VerticalDivider", "${M}VerticalDivider", { pictures.legacy.pair_VerticalDivider() }, { pictures.converted.pair_VerticalDivider() }),
  pair("Chip", "${M}Chip", { pictures.legacy.pair_Chip() }, { pictures.converted.pair_Chip() }),
  pair("AsyncImage", "${M}AsyncImage", { pictures.legacy.pair_AsyncImage() }, { pictures.converted.pair_AsyncImage() }),
  pair("IconButton", "${M}IconButton", { pictures.legacy.pair_IconButton() }, { pictures.converted.pair_IconButton() }),
  pair("Icon", "${M}Icon", { pictures.legacy.pair_Icon() }, { pictures.converted.pair_Icon() }),
  pair("ListItem", "${M}ListItem", { pictures.legacy.pair_ListItem() }, { pictures.converted.pair_ListItem() }),
  pair("ListItemHeadlineOnly", "${M}ListItem", { pictures.legacy.pair_ListItemHeadlineOnly() }, { pictures.converted.pair_ListItemHeadlineOnly() }),
  pair("TabRow", "${M}TabRow ${M}Tab", { pictures.legacy.pair_TabRow() }, { pictures.converted.pair_TabRow() }),
  pair("AlertDialog", "${M}AlertDialog", { pictures.legacy.pair_AlertDialog() }, { pictures.converted.pair_AlertDialog() }),
  pair("Dialog", "${M}Dialog", { pictures.legacy.pair_Dialog() }, { pictures.converted.pair_Dialog() }),
  pair("Card", "${M}Card", { pictures.legacy.pair_Card() }, { pictures.converted.pair_Card() }),
  pair("ElevatedCard", "${M}ElevatedCard", { pictures.legacy.pair_ElevatedCard() }, { pictures.converted.pair_ElevatedCard() }),
  pair("OutlinedCard", "${M}OutlinedCard", { pictures.legacy.pair_OutlinedCard() }, { pictures.converted.pair_OutlinedCard() }),
  pair("Surface", "${M}Surface", { pictures.legacy.pair_Surface() }, { pictures.converted.pair_Surface() }),
  pair("FlowRow", "${M}FlowRow", { pictures.legacy.pair_FlowRow() }, { pictures.converted.pair_FlowRow() }),
  pair("FlowColumn", "${M}FlowColumn", { pictures.legacy.pair_FlowColumn() }, { pictures.converted.pair_FlowColumn() }),
  pair("LazyVerticalGrid", "${M}LazyVerticalGrid", { pictures.legacy.pair_LazyVerticalGrid() }, { pictures.converted.pair_LazyVerticalGrid() }),
  pair("LazyHorizontalGrid", "${M}LazyHorizontalGrid", { pictures.legacy.pair_LazyHorizontalGrid() }, { pictures.converted.pair_LazyHorizontalGrid() }),
  pair("Column", "${L}Column", { pictures.legacy.pair_Column() }, { pictures.converted.pair_Column() }),
  pair("Row", "${L}Row", { pictures.legacy.pair_Row() }, { pictures.converted.pair_Row() }),
  pair("Box", "${L}Box", { pictures.legacy.pair_Box() }, { pictures.converted.pair_Box() }),
  pair("Spacer", "${L}Spacer", { pictures.legacy.pair_Spacer() }, { pictures.converted.pair_Spacer() }),
  pair("ColumnAligned", "${L}Column ${L}Margin", { pictures.legacy.pair_ColumnAligned() }, { pictures.converted.pair_ColumnAligned() }),
  pair("RowSpaced", "${L}Row", { pictures.legacy.pair_RowSpaced() }, { pictures.converted.pair_RowSpaced() }),
  pair("RowGrow", "${L}Grow", { pictures.legacy.pair_RowGrow() }, { pictures.converted.pair_RowGrow() }),
  pair("RowFlex", "${L}Flex", { pictures.legacy.pair_RowFlex() }, { pictures.converted.pair_RowFlex() }),
  pair("BoxAligned", "${L}Box ${L}Margin", { pictures.legacy.pair_BoxAligned() }, { pictures.converted.pair_BoxAligned() }),
  pair("ChildMargin", "${L}Margin ${L}Width ${L}Height ${M}Background", { pictures.legacy.pair_ChildMargin() }, { pictures.converted.pair_ChildMargin() }),
  pair("LayoutSize", "${L}Size", { pictures.legacy.pair_LayoutSize() }, { pictures.converted.pair_LayoutSize() }),
  pair("ScrollColumn", "${L}Column ${M}AnimateContentSize", { pictures.legacy.pair_ScrollColumn() }, { pictures.converted.pair_ScrollColumn() }),
  pair("LazyColumn", "RedwoodLazyLayout.LazyList", { pictures.legacy.pair_LazyColumn() }, { pictures.converted.pair_LazyColumn() }),
  pair("LazyRow", "RedwoodLazyLayout.LazyList", { pictures.legacy.pair_LazyRow() }, { pictures.converted.pair_LazyRow() }),
  pair("BackgroundShaped", "${M}Background ${M}CornerRadius ${M}Border ${M}Shadow ${M}Padding", { pictures.legacy.pair_BackgroundShaped() }, { pictures.converted.pair_BackgroundShaped() }),
  pair("MaterialSize", "${M}Size", { pictures.legacy.pair_MaterialSize() }, { pictures.converted.pair_MaterialSize() }),
  pair("Offset", "${M}Offset", { pictures.legacy.pair_Offset() }, { pictures.converted.pair_Offset() }),
  pair("Rotate", "${M}Rotate", { pictures.legacy.pair_Rotate() }, { pictures.converted.pair_Rotate() }),
  pair("Scale", "${M}Scale", { pictures.legacy.pair_Scale() }, { pictures.converted.pair_Scale() }),
  pair("Alpha", "${M}Alpha", { pictures.legacy.pair_Alpha() }, { pictures.converted.pair_Alpha() }),
  pair("FillWidthAspect", "${M}FillWidth ${M}AspectRatio", { pictures.legacy.pair_FillWidthAspect() }, { pictures.converted.pair_FillWidthAspect() }),
  pair("Corners", "${M}FillMaxHeight ${M}CornerRadiusEach ${M}PaddingEach", { pictures.legacy.pair_Corners() }, { pictures.converted.pair_Corners() }),
  pair("BoxModifiers", "", { pictures.legacy.pair_BoxModifiers() }, { pictures.converted.pair_BoxModifiers() }),
  pair("FillMaxSize", "${M}FillMaxSize", { pictures.legacy.pair_FillMaxSize() }, { pictures.converted.pair_FillMaxSize() }),
  // The fill pairs again in a parent that has a size: held to equal.
  pair("DividerSized", "${M}Divider", { pictures.legacy.pair_DividerSized() }, { pictures.converted.pair_DividerSized() }),
  pair("VerticalDividerSized", "${M}VerticalDivider", { pictures.legacy.pair_VerticalDividerSized() }, { pictures.converted.pair_VerticalDividerSized() }),
  pair("FillWidthAspectSized", "${M}FillWidth ${M}AspectRatio", { pictures.legacy.pair_FillWidthAspectSized() }, { pictures.converted.pair_FillWidthAspectSized() }),
  pair("CornersSized", "${M}FillMaxHeight ${M}CornerRadiusEach ${M}PaddingEach", { pictures.legacy.pair_CornersSized() }, { pictures.converted.pair_CornersSized() }),
  pair("FillMaxSizeSized", "${M}FillMaxSize", { pictures.legacy.pair_FillMaxSizeSized() }, { pictures.converted.pair_FillMaxSizeSized() }),
  pair("ListItemSized", "${M}ListItem", { pictures.legacy.pair_ListItemSized() }, { pictures.converted.pair_ListItemSized() }),
  // StyledText: the legacy host's renderer against the recipe's real host-side body, one pair per parameter.
  styled("StyledTextPlain", { pictures.legacy.pair_StyledTextPlain() }, { pictures.converted.pair_StyledTextPlain() }),
  styled("StyledTextSizeBold", { pictures.legacy.pair_StyledTextSizeBold() }, { pictures.converted.pair_StyledTextSizeBold() }),
  styled("StyledTextColour", { pictures.legacy.pair_StyledTextColour() }, { pictures.converted.pair_StyledTextColour() }),
  styled("StyledTextColourRole", { pictures.legacy.pair_StyledTextColourRole() }, { pictures.converted.pair_StyledTextColourRole() }),
  styled("StyledTextAlign", { pictures.legacy.pair_StyledTextAlign() }, { pictures.converted.pair_StyledTextAlign() }),
  styled("StyledTextMaxLines", { pictures.legacy.pair_StyledTextMaxLines() }, { pictures.converted.pair_StyledTextMaxLines() }),
  styled("StyledTextEllipsis", { pictures.legacy.pair_StyledTextEllipsis() }, { pictures.converted.pair_StyledTextEllipsis() }),
  styled("StyledTextLineHeight", { pictures.legacy.pair_StyledTextLineHeight() }, { pictures.converted.pair_StyledTextLineHeight() }),
  styled("StyledTextSpacing", { pictures.legacy.pair_StyledTextSpacing() }, { pictures.converted.pair_StyledTextSpacing() }),
  styled("StyledTextItalic", { pictures.legacy.pair_StyledTextItalic() }, { pictures.converted.pair_StyledTextItalic() }),
  styled("StyledTextUnderline", { pictures.legacy.pair_StyledTextUnderline() }, { pictures.converted.pair_StyledTextUnderline() }),
  styled("StyledTextStrike", { pictures.legacy.pair_StyledTextStrike() }, { pictures.converted.pair_StyledTextStrike() }),
  styled("StyledTextWeight", { pictures.legacy.pair_StyledTextWeight() }, { pictures.converted.pair_StyledTextWeight() }),
)
