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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.calls.composeui.GeneratedReplay
import dev.keliver.compose.wire.CallRecordWire

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): the Compose value of a call record a guest passed as a
 * widget's own parameter, made by the generated replay (the same constructor, factory or constant call),
 * once per distinct record.
 *
 * Null when this host cannot make it: a record from a newer guest (a producer appended to the values lock
 * after this host was built), or one whose result is not a [T]. The mismatch is reported once and the
 * renderer passes Compose's own default, as an unknown `*Defaults` factory does. Never a crash in composition.
 */
@dev.keliver.RedwoodCodegenApi // MS4-17h (§40): a based group's renderers and scoped modifiers (material3-overlays' `menuAnchor`) call it too.
@Composable
public inline fun <reified T : Any> CallRecordWire.replayAs(): T? = remember(this) {
  val made = try {
    GeneratedReplay.replay(json)
  } catch (e: Exception) {
    reportMismatchOnce("call record $json: ${e.message}; Compose's default instead")
    return@remember null
  }
  made as? T ?: run {
    reportMismatchOnce("call record $json makes a ${made::class.simpleName}, not a ${T::class.simpleName}; Compose's default instead")
    null
  }
}
