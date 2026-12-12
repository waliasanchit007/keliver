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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
 * MS4-49: inline content in a line of text. A coloured box that fills its placeholder (Google's own sample), and entries
 * whose composable uses the ALTERNATE TEXT it is called with and holds state of its own: the id "count" is used twice,
 * so there are two instances with a state each; an entry no annotation names is not composed (its effect does not run).
 * [onEvent] reports each tap's "alternate text + count" and the unused entry's effect.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InlineContentPanel(onEvent: (String) -> Unit) {
  val text = buildAnnotatedString {
    append("Pay with ")
    appendInlineContent("card", "[card]")
    append(" or ")
    appendInlineContent("count", "[count]")
    append(" or ")
    appendInlineContent("count", "[again]")
    append(" today")
  }
  val inlineContent = mapOf(
    "card" to InlineTextContent(Placeholder(width = 1.5.em, height = 1.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)) {
      Box(modifier = Modifier.fillMaxSize().background(color = Color(0xFFC62828)))
    },
    "count" to InlineTextContent(Placeholder(width = 70.sp, height = 20.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)) { alternate ->
      var taps by remember { mutableStateOf(0) }
      Box(
        modifier = Modifier.fillMaxSize().background(color = Color(0xFF2E7D32)).clickable {
          taps += 1
          onEvent("$alternate$taps")
        },
      ) { Text("$alternate$taps", color = Color.White) }
    },
    "unused" to InlineTextContent(Placeholder(width = 10.sp, height = 10.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)) {
      val report by rememberUpdatedState(onEvent)
      LaunchedEffect(Unit) { report("unused") }
    },
  )
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Text(text, inlineContent = inlineContent)
  }
}
