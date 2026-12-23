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
package dev.keliver.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.RedwoodCodegenApi

/**
 * spike/core-cost (throwaway): a bump recomposes every component of every composition once, none skipped (a static local's change
 * does that). For the rare case that needs some component to run again and has no component subscribed.
 */
@RedwoodCodegenApi
public object StubEpoch {
  internal val local = staticCompositionLocalOf { 0 }
  public var epoch: Int by mutableIntStateOf(0)
}
