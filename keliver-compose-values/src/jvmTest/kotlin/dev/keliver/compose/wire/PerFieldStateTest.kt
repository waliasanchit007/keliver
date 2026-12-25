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

package dev.keliver.compose.wire

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive

class PerFieldStateTest {
  private fun report(vararg values: Pair<Int, Int>) = RemoteReport(fields = values.associate { it.first to JsonPrimitive(it.second) })

  private fun changedBy(block: () -> Unit): Set<Any> {
    val changed = HashSet<Any>()
    val handle = Snapshot.registerApplyObserver { set, _ -> changed.addAll(set) }
    block()
    Snapshot.sendApplyNotifications()
    handle.dispose()
    return changed
  }

  private fun readBy(block: () -> Unit): Set<Any> {
    val read = HashSet<Any>()
    Snapshot.observe(readObserver = { read.add(it) }) { block() }
    return read
  }

  @Test fun aReportOfOneFieldDoesNotInvalidateAReaderOfAnother() {
    val o = RemoteObject("a", 1)
    o.onHostReport(report(1 to 1, 2 to 1))
    Snapshot.sendApplyNotifications()
    val read = readBy { o.read(1) }
    assertTrue(changedBy { o.onHostReport(report(2 to 2)) }.none { it in read }, "field 2 invalidated a reader of field 1")
    assertTrue(changedBy { o.onHostReport(report(1 to 3)) }.any { it in read })
    assertEquals(JsonPrimitive(3), o.read(1))
  }

  @Test fun aReaderOfAFieldWithNoValueYetSeesItsFirstOne() {
    val o = RemoteObject("a", 1)
    var value: Any? = null
    val read = readBy { value = o.read(1) }
    assertEquals(null, value)
    assertTrue(changedBy { o.onHostReport(report(1 to 1)) }.any { it in read })
    assertEquals(JsonPrimitive(1), o.read(1))
  }
}
