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
package dev.keliver.nav

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The keying advice for a simple kind (docs/SCREEN_ARCHITECTURE.md, KeliverNavKind's KDoc): `produceState(null, id)`
 * keeps item 7's value when the key changes to item 8 (a changed key restarts the producer, not the value), and
 * `remember(id) { mutableStateOf(null) }` with a `LaunchedEffect(id)` does not, in the parked shell and in item 8's
 * first frame.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindKeyingTest {
  private lateinit var current: KindRig

  private fun rig(scope: TestScope): KindRig {
    current = KindRig(
      scope,
      content = { route ->
        val id = route?.id
        val produced by produceState<String?>(null, id) { if (id != null) value = "p$id" }
        val order = remember(id) { mutableStateOf<String?>(null) }
        LaunchedEffect(id) { if (id != null) order.value = "r$id" }
        Leaf("profile:$id")
        // What each form reads in every composition, as the frame draws it.
        val line = "id=$id produceState=$produced remember=${order.value}"
        SideEffect { current.probe += line }
      },
    )
    return current
  }

  @Test
  fun produceStateKeepsTheLastItemsValueUnderTheNextAndRememberKeyedOnTheItemDoesNot() = runTest {
    val r = rig(this)
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("id=7 produceState=p7 remember=r7", r.probe.log.last(), "item 7 loaded")
      r.nav.pop()
      r.h.settle(20)
      val parked = r.probe.log.last { it.startsWith("id=null") }
      assertEquals("id=null produceState=p7 remember=null", parked, "the parked shell: produceState still holds item 7")
      r.probe.log.clear()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle(20)
      val first = r.probe.log.first { it.startsWith("id=8") }
      assertEquals(
        "id=8 produceState=p7 remember=null",
        first,
        "item 8's first frame: produceState shows item 7 (the pinned reason), remember(id) is fresh",
      )
      assertEquals("id=8 produceState=p8 remember=r8", r.probe.log.last(), "both settle on item 8 once loaded")
    } finally {
      r.close()
    }
  }
}
