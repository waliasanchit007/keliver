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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.EventDelivery
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.material3.RangeSlider
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.ui.text.input.TextFieldValue
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Design §57.1: the generated widgets of a slider and of a text field ask the runtime whether their event waits, before anything of the
 * app's runs and before a text event is counted. What the runtime makes of the answer is `EventQueueTest`'s (keliver-treehouse-guest).
 */
class ValueEventsAskTest {
  private val asked = mutableListOf<String>()
  private var waits = true
  private val handled = mutableListOf<Any>()

  @AfterTest fun reset() {
    EventDelivery.current = null
  }

  private fun check(asks: String, first: JsonElement, second: JsonElement, expected: Any, content: @Composable () -> Unit) {
    val host = KindGuestHost()
    try {
      host.setContent(content)
      host.settle()
      // With no runtime that queues, an event is handled at once.
      host.toGuest(Event(Id(1), EventTag(2), listOf(first)))
      host.settle()
      assertEquals(1, handled.size)

      EventDelivery.current = object : EventDelivery {
        override fun newestIsEnough(): Boolean = waits.also { asked += "newest" }
        override fun textIsAhead(): Boolean = waits.also { asked += "text" }
        override fun isAReport() = Unit
      }
      val batches = host.batches.size
      host.toGuest(Event(Id(1), EventTag(2), listOf(second)))
      host.settle()
      assertEquals(listOf(asks), asked)
      assertEquals(1, handled.size)
      // Not even the count of a text field's events has moved.
      assertEquals(batches, host.batches.size)

      waits = false
      host.toGuest(Event(Id(1), EventTag(2), listOf(second)))
      assertEquals(expected, handled.last())
      assertEquals(2, handled.size)
    } finally {
      host.close()
    }
  }

  @Test fun aSlider() {
    var value by mutableStateOf(0f)
    check("newest", JsonPrimitive(0.25f), JsonPrimitive(0.5f), 0.5f) {
      Slider(value, onValueChange = {
        handled += it
        value = it
      })
    }
  }

  @Test fun aRangeSlider() {
    var value by mutableStateOf(0f..1f)
    val first = JsonArray(listOf(JsonPrimitive(0f), JsonPrimitive(0.5f)))
    val second = JsonArray(listOf(JsonPrimitive(0.25f), JsonPrimitive(0.5f)))
    check("newest", first, second, 0.25f..0.5f) {
      RangeSlider(value, onValueChange = {
        handled += it
        value = it
      })
    }
  }

  @Test fun aField() {
    var value by mutableStateOf("")
    check("text", JsonPrimitive("a"), JsonPrimitive("ab"), "ab") {
      BasicTextField(value, onValueChange = {
        handled += it
        value = it
      })
    }
  }

  @Test fun aFieldWithItsSelection() {
    var value by mutableStateOf(TextFieldValue(""))
    fun wire(text: String) = JsonArray(listOf(JsonPrimitive(text)) + listOf(text.length, text.length, -1, -1).map(::JsonPrimitive))
    check("text", wire("a"), wire("ab"), "ab") {
      BasicTextField(value, onValueChange = {
        handled += it.text
        value = it
      })
    }
  }
}
