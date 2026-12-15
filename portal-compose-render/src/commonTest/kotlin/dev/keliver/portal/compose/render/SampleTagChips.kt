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
package dev.keliver.portal.compose.render

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * A screen's tag chips with the loop written `forEach`, the form portal-ingest reads as a Repeat
 * (SampleCard's `for` stays RawCode). The canvas tests draw this one for the Repeat, the 50% clip, the
 * theme background and a Text bound to the item. A test-side sample: no product sample has a `forEach`
 * outside a scope-receiving widget.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SampleTagChips(tags: List<String>) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    tags.forEach { tag ->
      Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(tag, fontSize = 12.sp, textAlign = TextAlign.Center)
      }
    }
  }
}
