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

import dev.keliver.compose.remote.RemoteReport

/**
 * A dispatcher of a guest composition's channel (the focus manager, the platform commands): its wire moves between widgets,
 * and a command must run once however many hosts of it see it (design §45.8).
 */
internal interface OncePerChannel

/**
 * What the host has run of each channel, by the object's id (unique across guests) and the command's sequence number. A
 * command seen again is not run; it is acknowledged again with the same outcome, so the guest takes it off the wire.
 * Main thread only. Bounded: the oldest channels, and each channel's oldest commands, are forgotten.
 */
internal object ChannelLedger {
  private const val CHANNELS = 64
  private const val COMMANDS = 256

  /** Null outcome: claimed, not finished (the commands of a channel never suspend, so it is not seen in practice). */
  private val channels = LinkedHashMap<String, LinkedHashMap<Int, RemoteReport?>>()

  /** True the first time [seq] of [id] is seen: the caller runs it. */
  fun claim(id: String, seq: Int): Boolean {
    val commands = channels.remove(id) ?: LinkedHashMap()
    channels[id] = commands
    if (channels.size > CHANNELS) channels.remove(channels.keys.first())
    if (seq in commands) return false
    commands[seq] = null
    if (commands.size > COMMANDS) commands.remove(commands.keys.first())
    return true
  }

  fun finished(id: String, seq: Int, outcome: RemoteReport) {
    channels[id]?.let { if (seq in it) it[seq] = outcome }
  }

  /** What [seq] of [id] ended with, or a plain "done". */
  fun outcome(id: String, seq: Int): RemoteReport = channels[id]?.get(seq) ?: RemoteReport(done = mapOf(seq to kotlinx.serialization.json.JsonNull))

  /** Tests: forget everything. */
  fun reset() {
    channels.clear()
  }
}
