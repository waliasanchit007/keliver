/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.foundation.text

import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.sp

/** Compose's `TextAutoSizeDefaults`: what `TextAutoSize.StepBased()` uses for a bound that is left out (docs/COMPOSE_GENERATOR_DESIGN.md §61). */
public object TextAutoSizeDefaults {
  /** The smallest size `TextAutoSize.StepBased` tries, unless it is given another. */
  public val MinFontSize: TextUnit = 12.sp

  /** The largest size `TextAutoSize.StepBased` tries, unless it is given another. */
  public val MaxFontSize: TextUnit = 112.sp
}
