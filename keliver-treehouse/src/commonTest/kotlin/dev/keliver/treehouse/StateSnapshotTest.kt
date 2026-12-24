/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlin.test.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The wire form of a guest's saved state: a text the host does not read (SavedValuesTest has what is in it). */
class StateSnapshotTest {
  /** Zipline's JSON has no serializers module for what a guest saved, and the host's must not need one. */
  private val json = Json { useArrayPolymorphism = true }

  @Test
  fun theHostCarriesTheGuestsTextWithoutReadingIt() {
    val text = """{"1k2j3":[["a kind of value","this host has never heard of"]]}"""
    val wire = json.encodeToString(StateSnapshot(text))
    val carried = json.decodeFromString<StateSnapshot>(wire)
    assertThat(carried.content).isEqualTo(text)
    assertThat(carried.notSaved).isEmpty()
  }

  @Test
  fun theTypesThatCouldNotBeSavedTravelBesideIt() {
    val wire = json.encodeToString(StateSnapshot("{}", listOf("Tab")))
    assertThat(wire).isEqualTo("""{"content":"{}","notSaved":["Tab"]}""")
    assertThat(json.decodeFromString<StateSnapshot>(wire).notSaved).isEqualTo(listOf("Tab"))
  }
}
