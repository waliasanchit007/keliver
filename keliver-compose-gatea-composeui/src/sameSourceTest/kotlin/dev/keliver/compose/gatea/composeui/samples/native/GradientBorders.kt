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
package dev.keliver.compose.gatea.composeui.samples.native

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Gradient borders and backgrounds through the old entry (review of #576, blocking 1): `border = BorderStroke(w, brush)` and the brush modifiers. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun GradientBorders() {
  val gradient = Brush.horizontalGradient(listOf(Color(0xFFD32F2F), Color(0xFF1976D2)))
  val shape = RoundedCornerShape(12.dp)
  Column(Modifier.padding(16.dp)) {
    Button(onClick = {}, border = BorderStroke(3.dp, gradient)) { Text("Button") }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = {}, border = BorderStroke(3.dp, gradient)) { Text("Outlined") }
    Spacer(Modifier.height(8.dp))
    Card(modifier = Modifier.fillMaxWidth(), shape = shape, border = BorderStroke(3.dp, gradient)) { Text("Card", Modifier.padding(12.dp)) }
    Spacer(Modifier.height(8.dp))
    Surface(modifier = Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface, border = BorderStroke(3.dp, gradient)) {
      Text("Surface", Modifier.padding(12.dp))
    }
    Spacer(Modifier.height(8.dp))
    Text("Modifiers", Modifier.fillMaxWidth().background(gradient, shape).border(2.dp, gradient, shape).padding(12.dp))
  }
}
