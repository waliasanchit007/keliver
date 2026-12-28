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
package dev.keliver.material.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column as FoundationColumn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card as M3Card
import androidx.compose.material3.Checkbox as M3Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch as M3Switch
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextField as M3TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage as CoilAsyncImage
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.material.widget.AsyncImage
import dev.keliver.material.widget.BottomSheet
import dev.keliver.material.widget.Card
import dev.keliver.material.widget.Checkbox
import dev.keliver.material.widget.Chip
import dev.keliver.material.widget.Divider
import dev.keliver.material.widget.IconButton
import dev.keliver.material.widget.ScrollableColumn
import dev.keliver.material.widget.StyledText
import dev.keliver.material.widget.Switch
import dev.keliver.material.widget.TextField
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.ComposeWidgetChildren

internal class ComposeUiStyledText : StyledText<@Composable (Modifier) -> Unit> {
  private var text by mutableStateOf("")
  private var fontSize by mutableStateOf(14)
  private var bold by mutableStateOf(false)
  private var colorArgb by mutableStateOf(0)
  private var align by mutableStateOf(0)
  private var maxLines by mutableStateOf(0)
  private var overflow by mutableStateOf(0)
  private var lineHeightSp by mutableStateOf(0)
  private var letterSpacingX100 by mutableStateOf(0)
  private var italic by mutableStateOf(false)
  private var underline by mutableStateOf(false)
  private var strikethrough by mutableStateOf(false)
  private var weight by mutableStateOf(0)
  private var colorRole by mutableStateOf(0)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    val decoration = when {
      underline && strikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
      underline -> TextDecoration.Underline
      strikethrough -> TextDecoration.LineThrough
      else -> null
    }
    M3Text(
      text = text,
      fontSize = fontSize.sp,
      fontWeight = when {
        weight in 100..900 -> FontWeight(weight)
        bold -> FontWeight.Bold
        else -> FontWeight.Normal
      },
      fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
      textDecoration = decoration,
      lineHeight = if (lineHeightSp > 0) lineHeightSp.sp else TextUnit.Unspecified,
      letterSpacing = if (letterSpacingX100 != 0) (letterSpacingX100 / 100f).sp else TextUnit.Unspecified,
      color = when {
        colorRole > 0 -> colorForRole(colorRole)
        colorArgb == 0 -> Color.Unspecified
        else -> Color(colorArgb)
      },
      textAlign = when (align) {
        1 -> TextAlign.Center
        2 -> TextAlign.End
        3 -> TextAlign.Justify
        else -> TextAlign.Start
      },
      overflow = when (overflow) {
        1 -> TextOverflow.Ellipsis
        2 -> TextOverflow.Visible
        else -> TextOverflow.Clip
      },
      maxLines = if (maxLines <= 0) Int.MAX_VALUE else maxLines,
      modifier = m,
    )
  }
  override fun text(text: String) {
    this.text = text
  }
  override fun fontSize(fontSize: Int) {
    this.fontSize = fontSize
  }
  override fun bold(bold: Boolean) {
    this.bold = bold
  }
  override fun colorArgb(colorArgb: Int) {
    this.colorArgb = colorArgb
  }
  override fun align(align: Int) {
    this.align = align
  }
  override fun maxLines(maxLines: Int) {
    this.maxLines = maxLines
  }
  override fun overflow(overflow: Int) {
    this.overflow = overflow
  }
  override fun lineHeightSp(lineHeightSp: Int) {
    this.lineHeightSp = lineHeightSp
  }
  override fun letterSpacingX100(letterSpacingX100: Int) {
    this.letterSpacingX100 = letterSpacingX100
  }
  override fun italic(italic: Boolean) {
    this.italic = italic
  }
  override fun underline(underline: Boolean) {
    this.underline = underline
  }
  override fun strikethrough(strikethrough: Boolean) {
    this.strikethrough = strikethrough
  }
  override fun weight(weight: Int) {
    this.weight = weight
  }
  override fun colorRole(colorRole: Int) {
    this.colorRole = colorRole
  }
}

internal class ComposeUiCard : Card<@Composable (Modifier) -> Unit> {
  override val children: Widget.Children<@Composable (Modifier) -> Unit> = ComposeWidgetChildren()
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    M3Card(modifier = m) { (children as ComposeWidgetChildren).Render() }
  }
}

internal class ComposeUiSwitch : Switch<@Composable (Modifier) -> Unit> {
  private var checked by mutableStateOf(false)
  private var enabled by mutableStateOf(true)
  private var onCheckedChange by mutableStateOf<((Boolean) -> Unit)?>(null)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    M3Switch(
      checked = checked,
      onCheckedChange = { onCheckedChange?.invoke(it) },
      enabled = enabled,
      modifier = m,
    )
  }
  override fun checked(checked: Boolean) {
    this.checked = checked
  }
  override fun enabled(enabled: Boolean) {
    this.enabled = enabled
  }
  override fun onCheckedChange(onCheckedChange: ((Boolean) -> Unit)?) {
    this.onCheckedChange = onCheckedChange
  }
}

internal class ComposeUiCheckbox : Checkbox<@Composable (Modifier) -> Unit> {
  private var checked by mutableStateOf(false)
  private var enabled by mutableStateOf(true)
  private var onCheckedChange by mutableStateOf<((Boolean) -> Unit)?>(null)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    M3Checkbox(
      checked = checked,
      onCheckedChange = { onCheckedChange?.invoke(it) },
      enabled = enabled,
      modifier = m,
    )
  }
  override fun checked(checked: Boolean) {
    this.checked = checked
  }
  override fun enabled(enabled: Boolean) {
    this.enabled = enabled
  }
  override fun onCheckedChange(onCheckedChange: ((Boolean) -> Unit)?) {
    this.onCheckedChange = onCheckedChange
  }
}

internal class ComposeUiTextField : TextField<@Composable (Modifier) -> Unit> {
  private var incoming by mutableStateOf("")
  private var placeholderState by mutableStateOf("")
  private var onValueChange by mutableStateOf<((String) -> Unit)?>(null)
  private var align by mutableStateOf(0)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    // Host-local editing buffer: typing updates `local` immediately so the field
    // is responsive, instead of being frozen waiting on the async guest echo of
    // `value`. Guest-driven (programmatic) changes are adopted when `incoming`
    // actually differs from what we're showing.
    var local by remember { mutableStateOf(TextFieldValue(incoming, TextRange(incoming.length))) }
    LaunchedEffect(incoming) {
      if (incoming != local.text) local = TextFieldValue(incoming, TextRange(incoming.length))
    }
    M3TextField(
      value = local,
      onValueChange = {
        local = it
        onValueChange?.invoke(it.text)
      },
      // Aligned placeholders fill the field so the alignment shows; at the default (start) the
      // placeholder keeps its own width, as before, so it never widens an unsized field.
      placeholder = { M3Text(placeholderState, modifier = alignedPlaceholder(align), textAlign = fieldTextAlign(align)) },
      singleLine = true,
      textStyle = LocalTextStyle.current.copy(textAlign = fieldTextAlign(align)),
      modifier = m,
    )
  }
  override fun text(text: String) {
    this.incoming = text
  }
  override fun placeholder(placeholder: String) {
    this.placeholderState = placeholder
  }
  override fun onValueChange(onValueChange: ((String) -> Unit)?) {
    this.onValueChange = onValueChange
  }
  override fun align(align: Int) {
    this.align = align
  }
}

/**
 * A text field's placeholder modifier: full width when [align] is center or end, so the alignment
 * shows. (Give such a field a width: an unsized one then grows to the space it is offered.)
 */
internal fun alignedPlaceholder(align: Int): Modifier = if (align == 1 || align == 2) Modifier.fillMaxWidth() else Modifier

/** A text field's `align`: 0 start, 1 center, 2 end. */
internal fun fieldTextAlign(align: Int): TextAlign = when (align) {
  1 -> TextAlign.Center
  2 -> TextAlign.End
  else -> TextAlign.Start
}

internal class ComposeUiDivider : Divider<@Composable (Modifier) -> Unit> {
  private var thickness by mutableStateOf(1)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    HorizontalDivider(modifier = m, thickness = thickness.dp)
  }
  override fun thickness(thickness: Int) {
    this.thickness = thickness
  }
}

internal class ComposeUiChip : Chip<@Composable (Modifier) -> Unit> {
  private var label by mutableStateOf("")
  private var onClick by mutableStateOf<(() -> Unit)?>(null)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    AssistChip(
      onClick = { onClick?.invoke() },
      label = { M3Text(label) },
      modifier = m,
    )
  }
  override fun label(label: String) {
    this.label = label
  }
  override fun onClick(onClick: (() -> Unit)?) {
    this.onClick = onClick
  }
}

internal class ComposeUiIconButton(
  private val imageLoader: ImageLoader,
) : IconButton<@Composable (Modifier) -> Unit> {
  private var imageUrl by mutableStateOf("")
  private var onClick by mutableStateOf<(() -> Unit)?>(null)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    M3IconButton(onClick = { onClick?.invoke() }, modifier = m) {
      CoilAsyncImage(model = imageUrl, imageLoader = imageLoader, contentDescription = null)
    }
  }
  override fun imageUrl(imageUrl: String) {
    this.imageUrl = imageUrl
  }
  override fun onClick(onClick: (() -> Unit)?) {
    this.onClick = onClick
  }
}

internal class ComposeUiAsyncImage(
  private val imageLoader: ImageLoader,
) : AsyncImage<@Composable (Modifier) -> Unit> {
  private var url by mutableStateOf("")
  private var contentScale by mutableStateOf(0)
  private var onClick by mutableStateOf<(() -> Unit)?>(null)
  private var widthDp by mutableStateOf(0)
  private var heightDp by mutableStateOf(0)
  private var blurDp by mutableStateOf(0)
  private var fillWidth by mutableStateOf(false)
  private var tintArgb by mutableStateOf(0)
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { incoming ->
    var m = incoming
    if (fillWidth) {
      m = m.fillMaxWidth()
    } else if (widthDp > 0) {
      m = m.width(widthDp.guestSize)
    }
    if (heightDp > 0) m = m.height(heightDp.guestSize)
    if (blurDp > 0) m = m.blur(blurDp.dp)
    CoilAsyncImage(
      model = url,
      imageLoader = imageLoader,
      contentDescription = null,
      colorFilter = if (tintArgb != 0) ColorFilter.tint(Color(tintArgb)) else null,
      contentScale = if (fillWidth) {
        ContentScale.FillWidth
      } else {
        when (contentScale) {
          1 -> ContentScale.Crop
          2 -> ContentScale.FillBounds
          else -> ContentScale.Fit
        }
      },
      modifier = onClick?.let { cb -> m.clickable { cb() } } ?: m,
    )
  }
  override fun url(url: String) {
    this.url = url
  }
  override fun contentScale(contentScale: Int) {
    this.contentScale = contentScale
  }
  override fun onClick(onClick: (() -> Unit)?) {
    this.onClick = onClick
  }
  override fun widthDp(widthDp: Int) {
    this.widthDp = widthDp
  }
  override fun heightDp(heightDp: Int) {
    this.heightDp = heightDp
  }
  override fun blurDp(blurDp: Int) {
    this.blurDp = blurDp
  }
  override fun fillWidth(fillWidth: Boolean) {
    this.fillWidth = fillWidth
  }
  override fun tintArgb(tintArgb: Int) {
    this.tintArgb = tintArgb
  }
}

internal class ComposeUiScrollableColumn : ScrollableColumn<@Composable (Modifier) -> Unit> {
  override val children: Widget.Children<@Composable (Modifier) -> Unit> = ComposeWidgetChildren()
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { m ->
    // A vertical scroll needs a bounded height. Inside something that is itself vertically
    // unbounded (another scrolling column, a lazy list item) Compose throws ("measured with an
    // infinity maximum height"), which took a whole screen down on a device. There the parent
    // already scrolls, so this column lays its children out at full height instead.
    // BoxWithConstraints is a SubcomposeLayout: it cannot answer intrinsic-size queries
    // (IntrinsicSize.Min/Max on a parent), which plain verticalScroll could.
    BoxWithConstraints(modifier = m) {
      val scroll = if (constraints.hasBoundedHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
      FoundationColumn(modifier = scroll) {
        (children as ComposeWidgetChildren).Render()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
internal class ComposeUiBottomSheet : BottomSheet<@Composable (Modifier) -> Unit> {
  internal var visible by mutableStateOf(false)
    private set
  private var onDismiss by mutableStateOf<(() -> Unit)?>(null)
  private var contentPaddingDp by mutableStateOf(0)
  override val children: Widget.Children<@Composable (Modifier) -> Unit> = ComposeWidgetChildren()
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { _ ->
    // Fully expanded: a sheet taller than half the screen otherwise stops half way, cutting off
    // the end of its content (often its buttons).
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Closed by the guest: slide out, as a sheet the user dismissed does, instead of vanishing.
    // Reopened while still on screen (mid slide-out): slide back in. ModalBottomSheet shows
    // itself only when it first enters composition, so it would otherwise stop part-way.
    LaunchedEffect(visible) {
      if (visible) {
        if (sheetState.isVisible) sheetState.show()
      } else if (sheetState.isVisible) {
        sheetState.hide()
      }
    }
    if (visible || sheetState.isVisible) {
      ModalBottomSheet(
        onDismissRequest = { dismissed() },
        sheetState = sheetState,
        // The theme's surface (a guest Theme can set it), not Material's surfaceContainerLow.
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        // fillMaxWidth so Constraint.Fill children get a width; navigationBarsPadding
        // + imePadding so content (text fields) lifts above the soft keyboard,
        // matching native ModalBottomSheet ime insets.
        var m: Modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
        if (contentPaddingDp > 0) m = m.padding(contentPaddingDp.dp)
        FoundationColumn(modifier = m) {
          (children as ComposeWidgetChildren).Render()
        }
      }
    }
  }

  /**
   * The user dismissed the sheet (swipe, scrim, Back); Material reports it once the sheet has
   * slid out. The guest's [onDismiss] decides what happens next. With no [onDismiss] the sheet
   * closes itself, so it never stays composed but hidden (the guest's own `visible` then still
   * says true: it reopens the sheet by setting false, then true).
   */
  internal fun dismissed() {
    val onDismiss = onDismiss
    if (onDismiss != null) onDismiss() else visible = false
  }

  override fun visible(visible: Boolean) {
    this.visible = visible
  }
  override fun onDismiss(onDismiss: (() -> Unit)?) {
    this.onDismiss = onDismiss
  }
  override fun contentPaddingDp(contentPaddingDp: Int) {
    this.contentPaddingDp = contentPaddingDp
  }
}
