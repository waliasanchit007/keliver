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
@file:OptIn(ExperimentalKeliverAppComponentsApi::class)

package example.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/** A price label, on a tinted chip when highlighted (a background draws no layer of its own). */
@KeliverAppComponent(drawingLayers = 0)
@Composable
fun PriceTag(amount: String, modifier: Modifier = Modifier, highlighted: Boolean = false) {
  val shape = RoundedCornerShape(6.dp)
  Text(
    text = amount,
    modifier = modifier
      .background(if (highlighted) Color(0xFFFFE082) else Color(0xFFE0E0E0), shape)
      .padding(horizontal = 8.dp, vertical = 4.dp),
    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
  )
}

/** A card with a title, and the caller's content below it (a slot). A Card draws two layers. */
@KeliverAppComponent(drawingLayers = 2)
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Card(modifier) {
    Column(Modifier.padding(12.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(8.dp))
      content()
    }
  }
}

/**
 * A product row: an event (`onAdd`), a nullable parameter with a literal default (`subtitle`) and a
 * parameter whose default is an expression the host evaluates under its theme (`tint`).
 */
@KeliverAppComponent
@Composable
fun ProductRow(
  title: String,
  onAdd: () -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  tint: Color = MaterialTheme.colorScheme.primary,
) {
  Column(modifier) {
    Text(title, color = tint, style = MaterialTheme.typography.titleSmall)
    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = onAdd) { Text("Add") }
  }
}
