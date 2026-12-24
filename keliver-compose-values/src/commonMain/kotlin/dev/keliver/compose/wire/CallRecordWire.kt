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
package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * A G1 call record (docs/COMPOSE_GENERIC_MECHANISMS.md §1.1, MS4-42) sent as a widget's own parameter
 * (MS4-17d, docs/COMPOSE_GENERATOR_DESIGN.md §30): `TextField(keyboardOptions = KeyboardOptions(…))`.
 *
 * [json] is the record exactly as the guest's mirror built it (`{"call":<values lock tag>,"args":{…}}`,
 * `"on"` for a call on a recorded value); the host's generated replay (`GeneratedReplay`, keliver-compose-calls-composeui)
 * makes the same call on Compose. The schema names this one class for every call-record parameter, so the
 * widget's wire does not depend on the values module's mirrors (and a host links none of them).
 *
 * @form call-record v1
 */
@Immutable
@Serializable(with = CallRecordWire.Codec::class)
public class CallRecordWire(public val json: JsonElement) {
  override fun equals(other: Any?): Boolean = other is CallRecordWire && other.json == json
  override fun hashCode(): Int = json.hashCode()
  override fun toString(): String = "CallRecordWire($json)"

  @KeliverGeneratedApi
  public object Codec : JsonCodec<CallRecordWire>("dev.keliver.compose.wire.CallRecordWire") {
    override fun toJson(value: CallRecordWire): JsonElement = value.json
    override fun fromJson(json: JsonElement): CallRecordWire = CallRecordWire(json)
    override fun harmless(): CallRecordWire = CallRecordWire(kotlinx.serialization.json.JsonArray(emptyList()))
  }
}
