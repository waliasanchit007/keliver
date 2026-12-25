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

package dev.keliver.compose.remote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Design §58: a state's `confirmValueChange`, asked by the guest before the host needs the answer. */
class AskedAheadTest {
  private enum class Place { Hidden, Half, Full }

  private fun ahead(question: (Place) -> Boolean) = AskedAhead(Place.entries) { question }

  private fun json(text: String): JsonElement? = Json.parseToJsonElement(text)

  @Test fun onlyWhatIsRefusedCrosses() {
    assertNull(ahead { true }.toWire())
    assertEquals(json("""{"no":["Hidden"]}"""), ahead { it != Place.Hidden }.toWire())
  }

  @Test fun whatTheQuestionReadsIsObserved() {
    var dirty by mutableStateOf(true)
    val asked = ahead { !(it == Place.Hidden && dirty) }
    val read = HashSet<Any>()
    val snapshot = Snapshot.takeSnapshot { read += it }
    try {
      snapshot.enter { asked.toWire() }
    } finally {
      snapshot.dispose()
    }
    assertEquals(1, read.size, "the state the question read, so that a change of it asks again")
    dirty = false
    assertNull(asked.toWire())
  }

  /** Also pins the message Compose throws for a write in a read-only snapshot, which [AskedAhead] knows it by. */
  @Test fun aWriteIsDroppedAheadAndHappensWhenTheHostUsesTheAnswer() {
    var asking by mutableStateOf(false)
    val asked = ahead { if (it == Place.Hidden) false.also { asking = true } else true }
    assertEquals(json("""{"no":["Hidden"],"tell":["Hidden"]}"""), asked.toWire())
    assertEquals(false, asking, "asked ahead: nobody closed the sheet yet")
    asked.onAsked(JsonPrimitive("Full"))
    asked.onAsked(JsonPrimitive("An entry of a newer host"))
    assertEquals(false, asking, "an entry whose question writes nothing is not asked again")
    asked.onAsked(JsonPrimitive("Hidden"))
    assertTrue(asking)
    // `true` over `true` is no write; the host must still tell once the state is `false` again, which wakes nobody here.
    assertEquals(json("""{"no":["Hidden"],"tell":["Hidden"]}"""), asked.toWire())
  }

  @Test fun anAllowedEntryThatWritesIsToldToo() {
    var last by mutableStateOf<Place?>(null)
    val asked = ahead { true.also { _ -> if (it == Place.Full) last = it } }
    assertEquals(json("""{"tell":["Full"]}"""), asked.toWire())
    asked.onAsked(JsonPrimitive("Full"))
    assertEquals(Place.Full, last)
  }

  /** A dropped write still wakes who read the state: without the answer kept, a question that counts would be asked for ever. */
  @Test fun aQuestionThatWritesWhatItReadsIsRunOnceForTheSameValues() {
    var count by mutableStateOf(0)
    var runs = 0
    val asked = ahead {
      if (it == Place.Hidden) {
        runs++
        count++
        count > 2
      } else {
        true
      }
    }
    asked.toWire()
    val first = runs
    asked.toWire()
    // The read-only try is made each time, and fails at the write; the discarded one is not made again.
    assertEquals(first + 1, runs)
    assertEquals(0, count)
    asked.onAsked(JsonPrimitive("Hidden"))
    asked.onAsked(JsonPrimitive("Hidden"))
    assertEquals(2, count)
    assertEquals(json("""{"tell":["Hidden"]}"""), asked.toWire(), "the third close is allowed, and the guest knows it ahead")
  }

  @Test fun aListIsReadAgainEachTime() {
    val names = mutableStateListOf("a")
    var asking by mutableStateOf(0)
    val asked = ahead { it != Place.Hidden || names.isEmpty().also { _ -> asking++ } }
    assertEquals(json("""{"no":["Hidden"],"tell":["Hidden"]}"""), asked.toWire())
    names.clear()
    assertEquals(json("""{"tell":["Hidden"]}"""), asked.toWire())
  }

  @Test fun theQuestionsOwnFailureIsTheAuthors() {
    val e = assertFailsWith<IllegalStateException> { ahead { error("no such place") }.toWire() }
    assertEquals("no such place", e.message)
  }

  @Test fun aReportOfAnAnswerIsNoFieldAndSurvivesALaterReport() {
    val hidden = RemoteReport(fields = mapOf(AskedAhead.field(Place.Hidden) to JsonPrimitive("Hidden")))
    val full = RemoteReport(fields = mapOf(1 to JsonPrimitive(7), AskedAhead.field(Place.Full) to JsonPrimitive("Full")))
    assertEquals(hidden.fields + full.fields, (full.superseding(hidden) as RemoteReport).fields)
    assertTrue((hidden.fields + full.fields).filterKeys { it != 1 }.keys.all { it < 0 }, "no member of a state has such a tag")
  }
}
