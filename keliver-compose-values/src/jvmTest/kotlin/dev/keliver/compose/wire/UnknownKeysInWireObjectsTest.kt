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
package dev.keliver.compose.wire

import dev.keliver.compose.foundation.ScrollStateWireCodec
import dev.keliver.compose.foundation.lazy.LazyListStateWireCodec
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

/** A newer peer adds a key to any object of a remote wire: the older one reads the rest. */
class UnknownKeysInWireObjectsTest {
  private val command = """{"seq":1,"member":2,"args":{"n":1},"new":true}"""
  private val wire = """{"id":"a","type":1,"init":{},"observed":[1],"commands":[$command],"restore":[],"thresholds":{},"new":{"x":1}}"""

  @Test fun aRemoteObjectWireAndItsCommands() {
    val decoded = Json.decodeFromString(RemoteObjectWire.serializer(), wire)
    assertEquals(2, decoded.commands.single().member)
  }

  @Test fun aRemoteReport() {
    val decoded = Json.decodeFromString(
      RemoteReport.serializer(),
      """{"fields":{"1":2},"done":{},"failed":{},"cancelled":[],"settled":{},"new":[1]}""",
    )
    assertEquals(1, decoded.fields.size)
  }

  @Test fun aListsStateAndItsFields() {
    val list = LazyListStateWireCodec.fromJson(Json.parseToJsonElement("""{"i":3,"o":4,"s":5,"new":1,"r":$wire}"""))
    assertEquals(3, list.initialIndex)
    assertEquals(1, list.fields?.commands?.size)
  }

  @Test fun aScrollState() {
    assertEquals(7, ScrollStateWireCodec.fromJson(Json.parseToJsonElement("""{"i":7,"s":1,"new":1}""")).initial)
  }
}
