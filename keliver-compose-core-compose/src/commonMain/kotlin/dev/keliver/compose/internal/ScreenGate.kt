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
@file:OptIn(ExperimentalKeliverBackApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.remote.CommandGate
import kotlin.random.Random

/** A command sent from [presence]'s screen in [visit] waits until that screen is seen, and is dropped once the visit ends. */
private class ScreenGate(private val presence: KeliverScreenPresence, private val visit: Int) : CommandGate {
  override val isOpen: Boolean get() = presence.isSeen && presence.visit == visit
  override val isDead: Boolean get() = presence.isGone || presence.visit != visit
}

/**
 * The gate of a command sent now from [this] screen: null (sent at once) when there is no screen or it is seen. Reads
 * without observing: a click handler or an effect is not a composition.
 */
internal fun KeliverScreenPresence?.gateNow(): CommandGate? = this?.let { p ->
  Snapshot.withoutReadObservation { if (p.isSeen) null else ScreenGate(p, p.visit) }
}

/**
 * A channel object's id is unique across guests: the host remembers, by id, what it has run, so a guest reloaded with a
 * fresh counter must not repeat one (design §45.8).
 */
internal fun channelId(id: String): String = "$id-${Random.nextLong().toULong().toString(36)}"
