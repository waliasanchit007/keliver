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
package dev.keliver.compose.core.composeui.themescope.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Search
import dev.keliver.compose.material3.AlertDialog
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.ButtonDefaults
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.CardDefaults
import dev.keliver.compose.material3.DividerDefaults
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.material3.IconButtonDefaults
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.LocalContentColor
import dev.keliver.compose.material3.LocalTextStyle
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.OutlinedButton
import dev.keliver.compose.material3.ProvideTextStyle
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

// What a screen reads in one place and uses in another (review of #605, BLOCKING 1): in Compose `LocalContentColor.current`,
// `LocalTextStyle.current` and what a `*Defaults` function returns are values, of the place where they were read.

/** Read outside, used in a library's slot. The app themes nothing here: this is any screen with a Button in it. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInSlotsPanel(dark: Boolean) {
  val tint = LocalContentColor.current
  val style = LocalTextStyle.current
  Column(Modifier.background(if (dark) Color(0xFF90A4AE) else Color(0xFFFFFFFF))) {
    Button(onClick = {}) {
      Icon(Icons.Filled.Search, contentDescription = null, tint = tint)
      Text("Styled", color = tint.copy(alpha = 0.6f), style = style)
      Text("Button's")
    }
    Button(onClick = {}) {
      val buttons = LocalContentColor.current
      val buttonStyle = LocalTextStyle.current
      Card {
        Text("The button's colour", color = buttons, style = style.copy(fontWeight = FontWeight.Bold))
        Text("Merged", style = style.merge(TextStyle(letterSpacing = 3.sp, color = tint)))
        Text("The button's style", style = buttonStyle)
        Row {
          Box(Modifier.size(20.dp).background(buttons).border(3.dp, tint, RoundedCornerShape(4.dp)))
          Text(buildAnnotatedString { withStyle(SpanStyle(color = buttons)) { append("span") } })
        }
      }
    }
    ListItem(
      headlineContent = { Text("Headline", style = style) },
      supportingContent = { Text("Supporting", color = tint) },
      leadingContent = { Icon(Icons.Filled.Search, contentDescription = null, tint = tint) },
    )
  }
}

/** Read outside a theme, a colour or a text style of the app's own, and used in it, through a library's slot too. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInScopesPanel(dark: Boolean) {
  val outer = LocalContentColor.current
  val outerStyle = LocalTextStyle.current
  Column {
    AppTheme(dark) {
      Surface {
        Column {
          val inner = LocalContentColor.current
          val innerStyle = LocalTextStyle.current
          Text("Outer in inner", color = outer, style = outerStyle)
          CompositionLocalProvider(LocalContentColor provides Color(0xFFD81B60)) {
            val pink = LocalContentColor.current
            Text("Inner", color = inner)
            Text("Outer", color = outer.copy(alpha = 0.5f))
            Button(onClick = {}) {
              Icon(Icons.Filled.Search, contentDescription = null, tint = pink)
              Icon(Icons.Filled.Search, contentDescription = null, tint = inner)
              Icon(Icons.Filled.Search, contentDescription = null, tint = outer)
            }
          }
          ProvideTextStyle(MaterialTheme.typography.titleLarge) {
            val large = LocalTextStyle.current
            Text("Inner style", style = innerStyle)
            Text("Outer style", style = outerStyle.copy(color = inner))
            Button(onClick = {}) { Text("Large", style = large.merge(TextStyle(fontWeight = FontWeight.Light))) }
          }
          CompositionLocalProvider(LocalContentColor provides outer, LocalTextStyle provides outerStyle) { Text("Given again") }
        }
      }
    }
  }
}

/** What `*Defaults` returned outside, used in a theme and in a slot: colours, shapes and a border of where they were made. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedDefaultsPanel(dark: Boolean) {
  val buttons = ButtonDefaults.buttonColors()
  val ownButtons = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = LocalContentColor.current)
  val cards = CardDefaults.cardColors()
  val cardShape = CardDefaults.shape
  val border = ButtonDefaults.outlinedButtonBorder(enabled = true)
  val divider = DividerDefaults.color
  val icons = IconButtonDefaults.iconButtonColors()
  Column {
    AppTheme(dark) {
      Surface {
        Column {
          Button(onClick = {}, colors = buttons) { Text("Outer") }
          Button(onClick = {}, colors = ownButtons) { Text("Outer, own") }
          Button(onClick = {}) {
            Text("Inner")
            IconButton(onClick = {}, colors = icons) { Icon(Icons.Filled.Search, contentDescription = null) }
          }
          Card(colors = cards, shape = cardShape) { Text("Outer card") }
          Card { Text("Inner card") }
          OutlinedButton(onClick = {}, border = border) { Text("Outer border") }
          HorizontalDivider(thickness = 4.dp, color = divider)
          val innerDivider = DividerDefaults.color
          MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(outlineVariant = Color.Red)) {
            HorizontalDivider(thickness = 4.dp, color = innerDivider)
            HorizontalDivider(thickness = 4.dp, color = divider)
            HorizontalDivider(thickness = 4.dp)
          }
        }
      }
    }
  }
}

/** Read on the page, used in a window: a window is drawn elsewhere and is still in the place where it was written. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInDialogPanel(dark: Boolean) {
  CompositionLocalProvider(LocalContentColor provides if (dark) Color(0xFF00897B) else Color(0xFF6A1B9A)) {
    val tint = LocalContentColor.current
    val style = LocalTextStyle.current
    val colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)
    AlertDialog(
      onDismissRequest = {},
      confirmButton = { TextButton(onClick = {}, colors = colors) { Text("Confirm") } },
      dismissButton = { TextButton(onClick = {}) { Text("Dismiss", color = tint, style = style) } },
      icon = { Icon(Icons.Filled.Search, contentDescription = null, tint = tint) },
      title = { Text("Title", color = tint) },
      text = { Text("Text", style = style) },
    )
  }
}

/** The same for a menu. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInMenuPanel(dark: Boolean) {
  AppTheme(dark) {
    Surface {
      Box(Modifier.size(300.dp, 300.dp)) {
        val tint = LocalContentColor.current
        val style = LocalTextStyle.current
        DropdownMenu(expanded = true, onDismissRequest = {}) {
          DropdownMenuItem(
            text = { Text("Page's", color = tint, style = style) },
            onClick = {},
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = tint) },
          )
          DropdownMenuItem(text = { Text("Menu's") }, onClick = {})
        }
      }
    }
  }
}

private class Held {
  var color by mutableStateOf(Color.Unspecified)
  var style by mutableStateOf(TextStyle.Default)
}

/** A colour and a style kept in a holder and used by a part of the screen that is not below the one that read them. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInHolderPanel(dark: Boolean) {
  val held = remember { Held() }
  val tint = LocalContentColor.current
  val movable = remember(tint) { movableContentOf { Text("Moved", color = tint) } }
  Column {
    AppTheme(dark) {
      CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
        ProvideTextStyle(MaterialTheme.typography.titleLarge) {
          held.color = LocalContentColor.current
          held.style = LocalTextStyle.current
          Text("Source")
        }
      }
    }
    AppTheme(!dark) { Surface { Text("Held", color = held.color.copy(alpha = 0.7f), style = held.style) } }
    Button(onClick = {}) {
      Text("Held", color = held.color, style = held.style.copy(fontWeight = FontWeight.Normal))
      if (dark) movable()
    }
    if (!dark) movable()
  }
}
