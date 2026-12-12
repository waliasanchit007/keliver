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
package dev.keliver.compose.core.composeui.scrollaxis.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.semantics.ScrollAxisRange
import dev.keliver.compose.ui.semantics.horizontalScrollAxisRange
import dev.keliver.compose.ui.semantics.scrollBy
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.ui.semantics.testTag
import dev.keliver.compose.ui.semantics.verticalScrollAxisRange

/**
 * MS4-45's remainder: a custom scroller over its own state sets both scroll axis ranges and `scrollBy` itself.
 * The `more` button moves it. The guest copy differs only in imports (SameSourceFilesTest.onlyImportsDiffer).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScrollAxisPanel() {
  var offset by remember { mutableStateOf(40f) }
  Column(
    Modifier.semantics {
      testTag = "custom"
      verticalScrollAxisRange = ScrollAxisRange(value = { offset }, maxValue = { 200f })
      horizontalScrollAxisRange = ScrollAxisRange(value = { 5f }, maxValue = { 10f }, reverseScrolling = true)
      scrollBy { _, y ->
        offset = (offset + y).coerceIn(0f, 200f)
        true
      }
    },
  ) {
    Text("offset ${offset.toInt()}")
    TextButton(onClick = { offset += 10f }) { Text("more") }
  }
}
