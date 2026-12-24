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
package dev.keliver.compose.core.composeui.clickmodifiers.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** A box that shrinks while pressed, a click that disables itself, and a long press: the guest copy differs from the native one in its imports only. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PressPanel() {
  val shrinkSource = remember { MutableInteractionSource() }
  val onceSource = remember { MutableInteractionSource() }
  val comboSource = remember { MutableInteractionSource() }
  val shrinking by shrinkSource.collectIsPressedAsState()
  val once by onceSource.collectIsPressedAsState()
  val combo by comboSource.collectIsPressedAsState()
  var live by remember { mutableStateOf(true) }
  Column {
    Box(
      Modifier.size(if (shrinking) 30.dp else 40.dp).background(Color.LightGray).testTag("shrink")
        .clickable(interactionSource = shrinkSource, indication = null) {},
    ) {}
    Box(
      Modifier.size(40.dp).background(Color.Gray).testTag("once")
        .clickable(enabled = live, interactionSource = onceSource, indication = null) { live = false },
    ) {}
    Box(
      Modifier.size(40.dp).background(Color.DarkGray).testTag("combo")
        .combinedClickable(interactionSource = comboSource, indication = null, onLongClick = {}) {},
    ) {}
    Text("pressed $shrinking $once $combo $live", modifier = Modifier.testTag("pressed"))
  }
}
