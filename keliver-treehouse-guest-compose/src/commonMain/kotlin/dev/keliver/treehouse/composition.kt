/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.treehouse

import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalHub
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalHostSignals
import dev.keliver.compose.RedwoodComposition

// Inline at callsite once https://github.com/Kotlin/kotlinx.serialization/issues/1454 is fixed.
public fun RedwoodComposition.bind(treehouseUi: TreehouseUi) {
  setContent {
    treehouseUi.Show()
  }
}

/** [bind], with [hostFeatures] provided as [LocalHostFeatures] to the whole UI. */
@ExperimentalKeliverHostFeaturesApi
public fun RedwoodComposition.bind(treehouseUi: TreehouseUi, hostFeatures: Set<String>) {
  bind(treehouseUi, hostFeatures, null)
}

/** [bind], with [hostSignals] provided as [LocalHostSignals] too (null: the host sends no signals). NF5 B3b. */
@ExperimentalKeliverHostFeaturesApi
public fun RedwoodComposition.bind(treehouseUi: TreehouseUi, hostFeatures: Set<String>, hostSignals: HostSignalHub?) {
  setContent {
    CompositionLocalProvider(LocalHostFeatures provides hostFeatures, LocalHostSignals provides hostSignals) {
      treehouseUi.Show()
    }
  }
}
