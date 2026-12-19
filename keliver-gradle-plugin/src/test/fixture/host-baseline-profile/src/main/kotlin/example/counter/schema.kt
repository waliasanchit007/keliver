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
package example.counter

import dev.keliver.schema.Children
import dev.keliver.schema.ComposeGroup
import dev.keliver.schema.Schema
import dev.keliver.schema.Widget

@ComposeGroup("counter")
@Schema(
  [
    GenCounterBox1::class,
  ],
)
interface Counter

// Marked as a generated group (@ComposeGroup above), so the plugin's profile also lists the group's host renderers
// and the value codecs (MS4-14, design §44; MS4-14c).
@Widget(1)
data class GenCounterBox1(
  @Children(1) val children: () -> Unit,
)
