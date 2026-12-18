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

import app.cash.zipline.Zipline
import dev.keliver.compose.core.modifier.ExtraSemantics
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.host.ProtocolMismatchHandler
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * MS4-45 slice 2 (review M2): how the host decodes the semantics modifier (tag 511) with the Json Treehouse really uses
 * (`zipline.json`). The wire allows a property to be added to a modifier:
 * - a bundle from before `actions` and `onAction` (the keys absent) decodes on a new host, the defaults filling in;
 * - a host from before the fields is a host that decodes the same element with an unknown key: pinned here with an
 *   element carrying a key no version of 511 has, which Zipline's Json ignores, so the modifier still applies.
 * The freeze policy is stricter than the wire (MS4-23's extras lock, design §33.2; owner, 2026-12-16): after the freeze, a
 * property added to an existing extra moves the extras level, so every older host REFUSES the bundle rather than apply
 * the modifier without the new semantics ("refuse, not limit", Q5).
 */
class SemanticsWireJsonTest {
  private val tag = ModifierTag(CORE_WIRE_OFFSET + 511)

  private fun decode(element: ModifierElement): ExtraSemantics {
    val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    try {
      return runBlocking(dispatcher) {
        val zipline = Zipline.create(dispatcher)
        try {
          val protocol = KeliverComposeHostProtocol.create(zipline.json, ProtocolMismatchHandler.Throwing)
          protocol.createModifier(element) as ExtraSemantics
        } finally {
          zipline.close()
        }
      }
    } finally {
      dispatcher.close()
    }
  }

  @Test fun aBundleFromBeforeTheTwoFieldsDecodesWithTheirDefaults() {
    val m = decode(
      ModifierElement(
        tag,
        buildJsonObject {
          put("block", JsonPrimitive("[]"))
          put("mergeDescendants", JsonPrimitive(false))
          put("clear", JsonPrimitive(true))
        },
      ),
    )
    assertEquals("[]", m.block)
    assertEquals(true, m.clear)
    assertEquals("[]", m.actions)
    assertEquals(-1, m.onAction)
  }

  @Test fun anElementWithAnUnknownKeyStillDecodesAndTheKeyIsIgnored() {
    val m = decode(
      ModifierElement(
        tag,
        buildJsonObject {
          put("block", JsonPrimitive("[]"))
          put("mergeDescendants", JsonPrimitive(true))
          put("clear", JsonPrimitive(false))
          put("actions", JsonPrimitive("[{\"k\":\"onClick\"}]"))
          put("onAction", JsonPrimitive(3))
          put("aFutureField", JsonPrimitive("ignored"))
        },
      ),
    )
    assertEquals(true, m.mergeDescendants)
    assertEquals("[{\"k\":\"onClick\"}]", m.actions)
    assertEquals(3, m.onAction)
  }
}
