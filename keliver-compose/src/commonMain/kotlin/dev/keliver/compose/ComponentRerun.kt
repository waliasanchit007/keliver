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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.RedwoodCodegenApi

/**
 * Runs every component of ONE composition once more, none skipped: for the rare case that some component has to run again
 * and none is subscribed to the state that says so (the generated components' channels: only one widget per composition
 * reads them, so that the others do not pay for the read; this is what replaces it when it has left).
 *
 * The root of each composition provides one ([rememberComponentRerun]): [RedwoodComposition], and keliver-nav for an entry
 * that has a composition of its own. A composition whose root provides none has null, and its components subscribe one by one.
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public interface ComponentRerun {
  /** Not called in composition: it writes state. */
  public fun all()
}

/** A static local: a new value runs everything below its provider, which is what [ComponentRerun.all] is made of. */
@RedwoodCodegenApi
public val LocalComponentRerun: ProvidableCompositionLocal<ComponentRerun?> = staticCompositionLocalOf { null }

/** The value a composition's root provides for [LocalComponentRerun]: another object after each [ComponentRerun.all]. */
@RedwoodCodegenApi
@Composable
public fun rememberComponentRerun(): ComponentRerun {
  var reruns by remember { mutableIntStateOf(0) }
  return remember(reruns) {
    object : ComponentRerun {
      override fun all() {
        reruns++
      }
    }
  }
}
