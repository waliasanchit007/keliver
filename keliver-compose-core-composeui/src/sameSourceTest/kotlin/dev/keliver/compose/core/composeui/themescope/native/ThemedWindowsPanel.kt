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
package dev.keliver.compose.core.composeui.themescope.native

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

/** A sheet written in an app's theme is drawn in a window and has that theme; a colour of the page's is the page's in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SheetPanel(dark: Boolean) {
  Column {
    Text("Behind")
    AppTheme(dark) {
      Surface {
        val page = LocalContentColor.current
        ModalBottomSheet(onDismissRequest = {}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
          Text("In the sheet")
          Text("Page's", color = page)
          Button(onClick = {}) { Text("Page's in a Button", color = page) }
        }
      }
    }
  }
}

/** A tooltip in an app's theme, and the page's colour in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TooltipPanel(dark: Boolean) {
  val state = rememberTooltipState(isPersistent = true)
  LaunchedEffect(Unit) { state.show() }
  AppTheme(dark) {
    Surface {
      Column {
        val page = LocalContentColor.current
        Box(Modifier.size(10.dp, 160.dp))
        TooltipBox(
          positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
          tooltip = {
            PlainTooltip {
              Column {
                Text("Tooltip")
                Text("Page's", color = page)
              }
            }
          },
          state = state,
        ) { Button(onClick = {}) { Text("Anchor") } }
      }
    }
  }
}

/** A snackbar the screen draws, and one its `SnackbarHost` shows, in an app's theme. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SnackbarPanel(dark: Boolean) {
  val shown = remember { SnackbarHostState() }
  LaunchedEffect(Unit) { shown.showSnackbar("Saved", actionLabel = "Undo", duration = SnackbarDuration.Indefinite) }
  AppTheme(dark) {
    Surface {
      Column {
        val page = LocalContentColor.current
        Snackbar(action = { TextButton(onClick = {}) { Text("Undo") } }) { Text("Mine") }
        Snackbar { Text("Page's", color = page) }
        SnackbarHost(shown)
      }
    }
  }
}

/** The items of a list in an app's theme, with the page's colour in a slot of each. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ListPanel(dark: Boolean) {
  AppTheme(dark) {
    Surface {
      val page = LocalContentColor.current
      LazyColumn {
        items(4) { index ->
          ListItem(
            headlineContent = { Text("Row $index") },
            supportingContent = { Text("Supporting") },
            leadingContent = { Icon(Icons.Filled.Search, contentDescription = null, tint = page) },
            trailingContent = { Text("9") },
          )
        }
      }
    }
  }
}

/** Colours read on the page and in a Button, drawn with in the Button by an app's own drawing. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CapturedInDrawingPanel(dark: Boolean) {
  AppTheme(dark) {
    Surface {
      val page = LocalContentColor.current
      Button(onClick = {}) {
        val button = LocalContentColor.current
        Canvas(Modifier.size(24.dp)) {
          drawCircle(page)
          drawRect(button, size = Size(8f, 8f))
        }
        Box(Modifier.size(24.dp).drawBehind { drawRect(page.copy(alpha = 0.5f)) })
        Box(Modifier.size(24.dp).drawBehind { drawRect(button) })
      }
    }
  }
}
