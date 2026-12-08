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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.text.InlineTextContent
import dev.keliver.compose.foundation.text.appendInlineContent
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.Placeholder
import dev.keliver.compose.ui.text.PlaceholderVerticalAlign
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp

/**
 * MS4-49: inline content in a line of text. A coloured box that fills its placeholder (Google's own sample), and a
 * second entry that holds text and is a button: it counts its taps in the guest's state, so the content is composed with
 * the guest's state like any other. [onTap] reports each tap's count.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InlineContentPanel(onTap: (Int) -> Unit) {
  var taps by remember { mutableStateOf(0) }
  val text = buildAnnotatedString {
    append("Pay with ")
    appendInlineContent("card", "[card]")
    append(" or ")
    appendInlineContent("count", "[count]")
    append(" today")
  }
  val inlineContent = mapOf(
    "card" to InlineTextContent(Placeholder(width = 1.5.em, height = 1.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)) {
      Box(modifier = Modifier.fillMaxSize().background(color = Color(0xFFC62828)))
    },
    "count" to InlineTextContent(Placeholder(width = 40.sp, height = 20.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)) {
      Box(
        modifier = Modifier.fillMaxSize().background(color = Color(0xFF2E7D32)).clickable {
          taps += 1
          onTap(taps)
        },
      ) { Text("x$taps", color = Color.White) }
    },
  )
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Text(text, inlineContent = inlineContent)
  }
}
