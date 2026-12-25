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
package dev.keliver.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json

/** With the JSON settings Zipline's bridge uses (as [ThemeSnapshotJsonTest]). */
class BackGestureEventTest {
  private val json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
  }

  @Test fun itCrossesWithAndWithoutAPlace() {
    val finger = BackGestureEvent(progress = 0.25f, swipeEdge = BackGestureEvent.EDGE_RIGHT, x = 12.5f, y = 300f)
    val button = BackGestureEvent(progress = 0f, swipeEdge = BackGestureEvent.EDGE_NONE)
    for (event in listOf(finger, button)) {
      val wire = json.encodeToString(BackGestureEvent.serializer(), event)
      assertThat(json.decodeFromString(BackGestureEvent.serializer(), wire)).isEqualTo(event)
    }
  }

  /** A later host may send more: this guest reads what it knows. */
  @Test fun aFieldFromLaterIsIgnored() {
    val event = json.decodeFromString(BackGestureEvent.serializer(), """{"progress":0.5,"swipeEdge":0,"frameTimeMillis":7}""")
    assertThat(event).isEqualTo(BackGestureEvent(0.5f, BackGestureEvent.EDGE_LEFT))
  }

  @Test fun whatJsonCannotCarryIsRefusedWhereItIsMade() {
    assertFailsWith<IllegalArgumentException> { BackGestureEvent(Float.NaN, BackGestureEvent.EDGE_LEFT) }
    assertFailsWith<IllegalArgumentException> { BackGestureEvent(0f, BackGestureEvent.EDGE_LEFT, x = Float.NaN) }
  }
}
