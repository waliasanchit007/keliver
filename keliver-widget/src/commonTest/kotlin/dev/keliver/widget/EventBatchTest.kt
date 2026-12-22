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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.widget

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventBatchTest {
  private class Sink {
    val flushed = mutableListOf<List<Any>>()
    val direct = mutableListOf<Any>()

    fun send(event: Any) {
      if (EventBatch.take(this, event) { flushed += it }) return
      direct += event
    }
  }

  @Test fun outsideABatchAnEventIsTheSinksOwn() {
    val sink = Sink()
    sink.send("a")
    assertEquals(listOf<Any>("a"), sink.direct)
    assertEquals(emptyList(), sink.flushed)
    assertFalse(EventBatch.isOpen)
  }

  @Test fun insideABatchTheEventsLeaveTogetherInOrderWhenItEnds() {
    val sink = Sink()
    EventBatch.together {
      assertTrue(EventBatch.isOpen)
      sink.send("reveal")
      sink.send("click")
      assertEquals(emptyList(), sink.flushed, "nothing leaves before the batch ends")
    }
    assertEquals(listOf(listOf<Any>("reveal", "click")), sink.flushed, "one flush, in order")
    assertEquals(emptyList(), sink.direct)
    assertFalse(EventBatch.isOpen)
  }

  @Test fun eachSinkGetsItsOwnFlush() {
    val a = Sink()
    val b = Sink()
    EventBatch.together {
      a.send(1)
      b.send(2)
      a.send(3)
    }
    assertEquals(listOf(listOf<Any>(1, 3)), a.flushed)
    assertEquals(listOf(listOf<Any>(2)), b.flushed)
  }

  @Test fun aNestedBatchJoinsTheOuterOne() {
    val sink = Sink()
    EventBatch.together {
      sink.send(1)
      EventBatch.together { sink.send(2) }
      assertEquals(emptyList(), sink.flushed, "the inner batch did not flush")
    }
    assertEquals(listOf(listOf<Any>(1, 2)), sink.flushed)
  }

  @Test fun aBatchThatThrowsStillFlushesAndCloses() {
    val sink = Sink()
    assertFailsWith<IllegalStateException> {
      EventBatch.together {
        sink.send("a")
        error("boom")
      }
    }
    assertEquals(listOf(listOf<Any>("a")), sink.flushed)
    assertFalse(EventBatch.isOpen)
  }
}
