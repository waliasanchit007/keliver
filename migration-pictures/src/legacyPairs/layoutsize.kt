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
package pictures.pairs

import androidx.compose.runtime.Composable
import dev.keliver.Modifier
import dev.keliver.layout.compose.Column
import dev.keliver.material.compose.Text
import dev.keliver.ui.Dp

// RedwoodLayout's Size modifier: its own file, because the material `size(widthDp, heightDp)` modifier has the same name
// and one file imports one of them (pairs.kt imports the material one).
@Composable fun pair_LayoutSize() {
  Column {
    Text(text = "sized", modifier = Modifier.size(Dp(120.0), Dp(40.0)))
  }
}
