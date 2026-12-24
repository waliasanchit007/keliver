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
package dev.keliver.compose.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonPrimitive

class RemoteReportSupersedingTest {
  private fun v(i: Int) = JsonPrimitive(i)

  @Test
  fun aNewerValueReportReplacesAnOlderOneAndKeepsItsOtherFields() {
    val older = RemoteReport(fields = mapOf(1 to v(1), 2 to v(2)), settled = mapOf(1 to v(1), 3 to v(3)))
    val merged = RemoteReport(fields = mapOf(1 to v(10))).superseding(older) as RemoteReport
    assertEquals(mapOf(1 to v(10), 2 to v(2)), merged.fields)
    // The older settled value of field 1 would be applied after the new one: it is left out.
    assertEquals(mapOf(3 to v(3)), merged.settled)
  }

  @Test
  fun theSettledValuesAreAKindOfTheirOwn() {
    val fields = RemoteReport(fields = mapOf(1 to v(1)))
    val settled = RemoteReport(settled = mapOf(1 to v(1)))
    assertNotEquals(fields.supersedeKind, settled.supersedeKind)
    assertEquals(settled.supersedeKind, RemoteReport(settled = mapOf(2 to v(2))).supersedeKind)
  }

  @Test
  fun acknowledgementsAreNeverReplaced() {
    val values = RemoteReport(fields = mapOf(1 to v(1)))
    for (ack in listOf(RemoteReport(done = mapOf(1 to v(0))), RemoteReport(failed = mapOf(1 to "x")), RemoteReport(cancelled = listOf(1)))) {
      assertNull(values.superseding(ack), "$ack must be delivered")
      assertNull(ack.superseding(values), "$ack must be delivered")
    }
  }
}
