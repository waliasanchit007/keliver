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
package dev.keliver.compose.gatea.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/*
 * MS4-20b: the read log's cost on a list-heavy pass (docs/COMPOSE_GENERATOR_DESIGN.md §28). The animated
 * rows each read one `animateFloatAsState` value and pass it to `Modifier.alpha` (a read, then a matched
 * stub); the plain rows are the control, with the same widgets and a plain alpha. The difference of the
 * two in QuickJS is the log's cost. QuickJsProfile.kt `readlog=<rows>` runs them.
 */

@Composable
internal fun ReadLogRowsAnimated(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      val alpha by animateFloatAsState(if (on) 1f else 0.4f, label = "row")
      Box(Modifier.size(24.dp).alpha(alpha).background(Color(0xFF6750A4 + i)))
    }
  }
}

@Composable
internal fun ReadLogRowsPlain(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      Box(Modifier.size(24.dp).alpha(if (on) 1f else 0.4f).background(Color(0xFF6750A4 + i)))
    }
  }
}
