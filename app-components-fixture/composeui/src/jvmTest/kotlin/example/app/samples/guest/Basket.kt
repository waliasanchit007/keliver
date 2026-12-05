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
package example.app.samples.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.example.app.PriceTag
import dev.keliver.example.app.ProductRow
import dev.keliver.example.app.SectionCard

// MS4-11: a screen that uses the fixture app's two components (SectionCard's slot holds core widgets and
// PriceTags). The native copy differs only in imports (AppComponentsSameSourceTest.onlyImportsDiffer).
@Composable
fun Basket(items: List<Pair<String, String>>, onTotal: () -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
  Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionCard("Basket", Modifier.fillMaxWidth()) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, price) in items) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name)
            PriceTag(price)
          }
        }
      }
    }
    SectionCard("Total", Modifier.clickable(onClick = onTotal)) {
      PriceTag("12.40", highlighted = true)
    }
    SectionCard("Suggested") {
      // The defaults (no subtitle, the theme's primary tint) and then explicit ones.
      ProductRow("Oat milk", onAdd = onAdd)
      ProductRow("Dark chocolate", onAdd = onAdd, subtitle = "70% cocoa", tint = Color(0xFFB3261E))
    }
  }
}
