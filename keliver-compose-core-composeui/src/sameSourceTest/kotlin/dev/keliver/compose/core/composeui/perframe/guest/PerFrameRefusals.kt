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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui.perframe.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive

// MS4-51b (verify review of #422): lambdas refused with NO animated read, whose build must still come from the host.

/**
 * `progress = { … }` reading only a remote object's field that its class does not list as per-frame (no `perFrame`
 * metadata): refused in slice 1, an ordinary observed read since slice 2a (design §37.1), so a constant of the form.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameRemoteOnlyPanel() {
  val state = remember { RemoteObject("swipe", 1, name = "SwipeToDismissBoxState").apply { seed(1, JsonPrimitive(0.25f)) } }
  LinearProgressIndicator(progress = { state.read(1)!!.jsonPrimitive.float })
}

/** `Modifier.offset { … }` reading a value nothing observes (a plain counter), refused as unobservable. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameUnobservableOffsetPanel() {
  val counter = remember { IntArray(1) }
  Box(
    Modifier.offset {
      counter[0]++
      IntOffset(counter[0], 0)
    }.size(40.dp),
  )
}
