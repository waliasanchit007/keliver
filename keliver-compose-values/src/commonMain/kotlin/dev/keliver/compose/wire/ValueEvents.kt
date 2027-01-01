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

package dev.keliver.compose.wire

import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery

/**
 * Whether a slider's new value is left out for now, because a newer one may already wait (docs/COMPOSE_GENERATOR_DESIGN.md
 * §57.1). The generated widget asks before it calls the app's handler; the runtime delivers the newest value again.
 */
@KeliverGeneratedApi
public fun newestIsEnough(): Boolean = EventDelivery.current?.newestIsEnough() == true

/**
 * Whether a field's new text waits until the host has been sent what the app changed (docs/COMPOSE_GENERATOR_DESIGN.md §57.1).
 * The generated widget asks before it counts the event and calls the app's handler; the runtime delivers the event again.
 */
@KeliverGeneratedApi
public fun textIsAhead(): Boolean = EventDelivery.current?.textIsAhead() == true

/** The event being delivered is a report of the host's own (a size, a position, an image's state), not a touch (§37.6). */
@KeliverGeneratedApi
public fun eventIsAReport() {
  EventDelivery.current?.isAReport()
}
