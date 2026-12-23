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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.remote.RemoteObjectWire
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** MS4-47 slice 2, review of #433 (M1, M2): what the host does with a scroll behaviour's wire it cannot use, and with two registrations of one key. */
class ScrollBehaviorHostTest {
  private class Conn : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = Offset.Zero
  }

  @Test fun anUndecodableStateWireLeavesTheBehaviourNullAndDoesNotCrash() = runComposeUiTest {
    var result: Any? = "not composed"
    val wire = RemoteObjectWire(
      id = "sb1",
      type = HandWrittenRemoteTypes.TopAppBarScrollBehavior,
      init = JsonObject(mapOf("kind" to JsonPrimitive(1), "state" to JsonPrimitive("garbage"))),
      observed = emptyList(),
      commands = emptyList(),
    )
    setContent { result = handWrittenRemoteHost(wire) {} }
    waitForIdle()
    assertNull(result, "a state wire the host cannot decode makes no behaviour")
  }

  @Test fun aBehaviourWireWithNoStateAtAllLeavesItNullToo() = runComposeUiTest {
    var result: Any? = "not composed"
    val wire = RemoteObjectWire("sb2", HandWrittenRemoteTypes.TopAppBarScrollBehavior, JsonObject(emptyMap()), emptyList(), emptyList())
    setContent { result = handWrittenRemoteHost(wire) {} }
    waitForIdle()
    assertNull(result)
  }

  @Test fun twoRegistrationsOfOneKeyKeepTheOlderWhenTheNewerLeaves() {
    val registry = HostNestedScrollRegistry()
    val first = Conn()
    val second = Conn()
    registry.register("sb", first)
    registry.register("sb", second)
    assertSame(second, registry.resolve("sb"), "the newest wins")
    registry.unregister("sb", first)
    assertSame(second, registry.resolve("sb"), "the older leaving removes nothing of the newer")
    registry.register("sb", first)
    registry.unregister("sb", first)
    assertSame(second, registry.resolve("sb"))
    registry.unregister("sb", second)
    assertNull(registry.resolve("sb"), "the last one leaving removes the key")
  }
}
