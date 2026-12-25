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
package dev.keliver.capabilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A failure crosses the bridge as the text of its stack trace, and is itself again on the other side. */
class HostHttpFailedTest {
  @Test
  fun everyKindSurvivesTheBridge() {
    for (kind in HostHttpFailureKind.entries) {
      val read = assertNotNull(HostHttpFailed.fromHostMessage(HostHttpFailed(kind, "a reason: with a colon").stackTraceToString()))
      assertEquals(kind, read.kind)
      assertEquals("HostHttp ${kind.wireName}: a reason: with a colon", read.message)
    }
  }

  @Test
  fun aKindThisKeliverDoesNotKnowIsOther() {
    val read = assertNotNull(HostHttpFailed.fromHostMessage("dev.keliver.capabilities.HostHttpFailed: HostHttp paused: until noon\n\tat a.b(c)"))
    assertEquals(HostHttpFailureKind.Other, read.kind)
    assertEquals("HostHttp other: paused: until noon", read.message)
  }

  @Test
  fun neitherTheClassNorASecondLineIsRead() {
    // A host's subclass, renamed by its minifier; and the 0.4 line's refusal.
    for (text in listOf("a.b\$c: HostHttp refused: no\n\tat x", "com.app.host.HostHttpRefused: HostHttp refused: no")) {
      val read = assertNotNull(HostHttpFailed.fromHostMessage(text))
      assertEquals(HostHttpFailureKind.Refused, read.kind)
      assertEquals("HostHttp refused: no", read.message)
    }
    assertEquals("HostHttp other: one two", HostHttpFailed(HostHttpFailureKind.Other, "one\r\n  two\n").message)
    assertNull(HostHttpFailed.fromHostMessage("java.io.IOException: closed\nCaused by: HostHttp refused: no"))
    assertNull(HostHttpFailed.fromHostMessage("java.io.IOException: a HostHttp refused: no"))
    assertNull(HostHttpFailed.fromHostMessage(""))
    assertNull(HostHttpFailed.fromHostMessage(null))
  }
}
