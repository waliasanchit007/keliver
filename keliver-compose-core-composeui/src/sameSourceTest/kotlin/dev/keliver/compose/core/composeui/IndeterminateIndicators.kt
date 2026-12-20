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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.LinearProgressIndicator

/**
 * MS4-36 slice 2c, item (9): both indeterminate progress indicators, as Material draws them (its own infinite loop). A stored frame
 * replays them at the loop's start, so they differ from the live host in the arc's phase and nowhere else
 * (`ProductCorpusFrameGateTest.indeterminateIndicatorsKeepTheirSize`). Not in `samples/guest`: that directory holds exactly the
 * files the portal's ingest test checks.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun IndeterminateIndicators() {
  Column {
    CircularProgressIndicator()
    LinearProgressIndicator()
  }
}
