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
package dev.keliver.portaldevice.host

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.GeneratedHostProtocol
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The host against the widget groups' locks: every group a 0.5 app can use, at its lock's level. */
@OptIn(RedwoodCodegenApi::class)
class WidgetGroupsTest {
  private val root = lock("root")

  /** Each group's lock, by the type the root schema depends on. */
  private val groups = mapOf(
    "dev.keliver.compose.core.KeliverComposeCore" to lock("core"),
    "dev.keliver.compose.coil.KeliverComposeCoil" to lock("coil"),
    "dev.keliver.compose.material3pickers.KeliverComposeMaterial3Pickers" to lock("material3-pickers"),
    "dev.keliver.compose.material3overlays.KeliverComposeMaterial3Overlays" to lock("material3-overlays"),
  )

  @Test
  fun everyGroupOfTheRootIsHere() {
    assertEquals(root.getValue("dependencies").jsonObject.keys, groups.keys)
    assertNotNull(pickersFactory())
    assertNotNull(overlaysFactory())
  }

  @Test
  fun theHostAnnouncesEachLocksLevel() {
    val expected = groups.map { (type, lock) -> dependencyTag(type).toString() to level(lock) }.toMap() +
      mapOf("values" to level(lock("values")), "extras" to level(lock("core-extras")))
    assertEquals(expected, HOST_COMPOSE_LEVELS)
  }

  @Test
  fun theProtocolKnowsEveryWidgetOfEveryLock() {
    val protocol = LINE_HOST_PROTOCOL_FACTORY.create() as GeneratedHostProtocol
    for ((type, lock) in groups) {
      val tags = lock.getValue("widgets").jsonObject.values.map { it.jsonObject.getValue("tag").jsonPrimitive.int }
      assertKnown(protocol, type, tags)
    }
    // The extras are widgets of core whose lock names them by their tag.
    val extras = lock("core-extras").getValue("widgets").jsonObject.keys.map { it.toInt() }
    assertKnown(protocol, "dev.keliver.compose.core.KeliverComposeCore", extras)
  }

  private fun assertKnown(protocol: GeneratedHostProtocol, type: String, tags: List<Int>) {
    assertTrue(tags.isNotEmpty(), "$type's lock names no widget")
    val unknown = tags.filter { protocol.widget(WidgetTag(dependencyTag(type) * 1_000_000 + it)) == null }
    assertEquals(emptyList(), unknown, "widgets of $type this host does not know")
  }

  private fun dependencyTag(type: String): Int =
    root.getValue("dependencies").jsonObject.getValue(type).jsonObject.getValue("tag").jsonPrimitive.int

  private fun level(lock: JsonObject): Int = lock.getValue("level").jsonPrimitive.int

  private fun lock(name: String): JsonObject =
    Json.parseToJsonElement(File("../keliver-compose-generator/$name.lock.json").readText()).jsonObject
}
