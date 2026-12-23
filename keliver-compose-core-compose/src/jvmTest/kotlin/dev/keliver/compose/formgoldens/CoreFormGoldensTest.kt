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
@file:OptIn(InternalCallApi::class)

package dev.keliver.compose.formgoldens

import dev.keliver.calls.compose.ui.semantics.RecordingSemanticsPropertyReceiver
import dev.keliver.calls.runtime.CallRecord
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.semantics.SemanticsActionEntry
import dev.keliver.compose.ui.semantics.SemanticsActionRecording
import dev.keliver.compose.wire.CallRecordWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Design §45.3: the call record and the semantics-actions list against the goldens the generator writes from `forms.goldens.json`. */
class CoreFormGoldensTest {
  @Test fun theCallRecordGolden() {
    val receiver = CallRecord(530, JsonObject(mapOf("1" to JsonPrimitive(3))))
    val record = CallRecord(40, JsonObject(mapOf("1" to JsonPrimitive("a\"b"), "2" to JsonPrimitive(true))), on = receiver)
    assertEquals(FormGoldens.CALL_RECORD, CallRecordWire.Codec.toJson(CallRecordWire(record.toJson())).toString())
  }

  @Test fun theSemanticsActionsGolden() {
    val recording = SemanticsActionRecording(RecordingSemanticsPropertyReceiver())
    recording.set(SemanticsActionEntry("onClick", "Open", null))
    recording.set(SemanticsActionEntry("customActions", "Share \"it\"", null, nullAction = true))
    recording.set(SemanticsActionEntry("fillableData", null, null, text = "a\nb"))
    assertEquals(FormGoldens.SEMANTICS_ACTIONS, recording.toJson())
  }
}
