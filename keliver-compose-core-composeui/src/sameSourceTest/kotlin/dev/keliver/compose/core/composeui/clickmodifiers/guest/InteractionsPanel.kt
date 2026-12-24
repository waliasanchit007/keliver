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
package dev.keliver.compose.core.composeui.clickmodifiers.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.collectIsDraggedAsState
import dev.keliver.compose.foundation.interaction.collectIsFocusedAsState
import dev.keliver.compose.foundation.interaction.collectIsHoveredAsState
import dev.keliver.compose.foundation.interaction.collectIsPressedAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.Checkbox
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.dp

/**
 * Material widgets with an `interactionSource`, a clickable row with a clickable child and a hover: the guest copy differs from
 * the native one in its imports only.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InteractionsPanel() {
  val button = remember { MutableInteractionSource() }
  val card = remember { MutableInteractionSource() }
  val box = remember { MutableInteractionSource() }
  val parent = remember { MutableInteractionSource() }
  val buttonPressed by button.collectIsPressedAsState()
  val buttonFocused by button.collectIsFocusedAsState()
  val cardPressed by card.collectIsPressedAsState()
  val checkPressed by box.collectIsPressedAsState()
  val parentPressed by parent.collectIsPressedAsState()
  val parentHovered by parent.collectIsHoveredAsState()
  val slider = remember { MutableInteractionSource() }
  val field = remember { MutableInteractionSource() }
  val sliderDragged by slider.collectIsDraggedAsState()
  val fieldFocused by field.collectIsFocusedAsState()
  val plain = remember { MutableInteractionSource() }
  val plainFocused by plain.collectIsFocusedAsState()
  Column {
    Slider(value = 0.5f, onValueChange = {}, modifier = Modifier.testTag("slider"), interactionSource = slider)
    TextField(value = "x", onValueChange = {}, modifier = Modifier.testTag("field"), interactionSource = field)
    Button(onClick = {}, modifier = Modifier.testTag("button"), interactionSource = button) { Text("go") }
    Card(onClick = {}, modifier = Modifier.testTag("card"), interactionSource = card) { Text("a card") }
    Checkbox(checked = false, onCheckedChange = {}, modifier = Modifier.testTag("check"), interactionSource = box)
    Box(
      Modifier.size(120.dp).background(Color.LightGray).testTag("parent")
        .clickable(interactionSource = parent, indication = null) {},
    ) {
      Box(Modifier.size(40.dp).background(Color.Gray).testTag("child").clickable {}) {}
    }
    Box(Modifier.size(20.dp).testTag("focusable").focusable(interactionSource = plain)) {}
    Text(
      "$buttonPressed $buttonFocused $cardPressed $checkPressed $parentPressed $parentHovered $sliderDragged $fieldFocused $plainFocused",
      modifier = Modifier.testTag("pressed"),
    )
  }
}
