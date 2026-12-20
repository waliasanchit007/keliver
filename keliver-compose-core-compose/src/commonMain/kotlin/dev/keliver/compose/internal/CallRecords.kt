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

package dev.keliver.compose.internal

import dev.keliver.calls.runtime.CallRecorded
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.wire.CallRecordWire

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a call-recorded value passed as a widget's own
 * parameter (`TextField(keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))`) travels as
 * the record it is; the host's renderer replays it into the widget call. The generated stubs call this.
 */
public fun callRecordWire(value: CallRecorded): CallRecordWire = CallRecordWire(value.call.toJson())
