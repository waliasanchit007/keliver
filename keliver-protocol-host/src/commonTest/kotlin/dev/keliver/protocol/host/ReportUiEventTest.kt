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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.protocol.host

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.widget.EventReport
import dev.keliver.widget.EventReportMerge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

class ReportUiEventTest {
  private val out = RecordingUiEventSink()
  private val sink = ReportingUiEventSink(out)

  @Suppress("UNCHECKED_CAST")
  private val intStrategy = Int.serializer() as SerializationStrategy<Any?>

  /** A widget's generated `modifierEvent` callback. */
  private fun callback(id: Int, tag: Int = 1000): (Int) -> Unit = { arg ->
    sink.sendEvent(GeneratedUiEvent(Id(id), EventTag(tag), Json, arrayOf(arg), arrayOf(intStrategy)))
  }

  private fun event(id: Int, tag: Int, vararg args: Int) = Event(Id(id), EventTag(tag), args.map { JsonPrimitive(it) })

  private fun report(id: Int, handle: Int, vararg words: Int, merge: EventReportMerge? = EventReportMerge.Newest): UiEvent {
    EventReport.send(callback(id), words, handle, merge)
    return out.events.last()
  }

  @Test fun aReportIsOneEventWithTheCallsInOrderAndTheTagNegated() {
    EventReport.send(callback(7), intArrayOf(10, 0, 20), handle = 3)
    assertEquals(listOf(event(7, -1000, -11, -1, -21, 3)), out.events.map { it.toProtocol() })
  }

  @Test fun anEventOutsideAReportIsUnchanged() {
    callback(7)(3)
    EventReport.send(callback(7), intArrayOf(10), handle = 3)
    callback(7)(4)
    assertEquals(listOf(event(7, 1000, 3), event(7, -1000, -11, 3), event(7, 1000, 4)), out.events.map { it.toProtocol() })
    assertNull(out.events.first().supersedeKey, "a click is never replaced")
  }

  /** A handle alone (no word) is an ordinary call: nothing to join. */
  @Test fun aReportWithoutWordsIsAnOrdinaryEvent() {
    EventReport.send(callback(7), IntArray(0), handle = 3)
    assertEquals(listOf(event(7, 1000, 3)), out.events.map { it.toProtocol() })
  }

  @Test fun aNewerPositionReplacesAnOlderOneOfTheSameElementOnly() {
    val older = report(7, 3, 10, 20)
    val newer = report(7, 3, 11, 21)
    assertEquals(older.supersedeKey, newer.supersedeKey)
    assertEquals(event(7, -1000, -12, -22, 3), assertNotNull(newer.superseding(older)).toProtocol())
    assertNotEquals(older.supersedeKey, report(7, 4, 11, 21).supersedeKey, "another element of the chain")
    assertNotEquals(older.supersedeKey, report(7, (1 shl 16) or 3, 11, 21).supersedeKey, "the slot's next element")
    assertNotEquals(older.supersedeKey, report(8, 3, 11, 21).supersedeKey, "another widget")
  }

  @Test fun aReportWithoutAMergeIsAlwaysDelivered() {
    val older = report(7, 3, 1, merge = null)
    assertNull(older.supersedeKey)
    assertNull(report(7, 3, 0, merge = null).superseding(older))
  }

  /** The merge is given the words as they were sent, and its answer is what the guest gets; null keeps both. */
  @Test fun aMergeMakesTheReportThatStandsForBoth() {
    val sum = EventReportMerge { a, b -> if (a[0] == 9) null else intArrayOf(a[0] + b[0]) }
    val merged = assertNotNull(report(7, 3, 5, merge = sum).superseding(report(7, 3, 4, merge = sum)))
    assertEquals(event(7, -1000, -10, 3), merged.toProtocol())
    assertNull(report(7, 3, 1, merge = sum).superseding(merged), "the merge said no")
  }

  /** A sink that is not the host adapter's (a test's, the editor's) gets the calls one by one, as before. */
  @Test fun aPlainCallbackGetsTheCallsOneByOne() {
    val got = mutableListOf<Int>()
    EventReport.send({ got += it }, intArrayOf(10, 20), handle = 3)
    assertEquals(listOf(-11, -21, 3), got)
  }

  /** A callback that throws leaves no report open behind it. */
  @Test fun aFailedReportDoesNotTakeTheNextEvent() {
    val failure = runCatching { EventReport.send({ error("gone") }, intArrayOf(1), handle = 3) }
    assertNotNull(failure.exceptionOrNull())
    callback(7)(3)
    assertEquals(listOf(event(7, 1000, 3)), out.events.map { it.toProtocol() })
  }
}
