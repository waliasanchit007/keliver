/*
 * Copyright (C) 2024 Square, Inc.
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
import assertk.assertions.isEqualTo
import com.example.redwood.testapp.compose.TestScope
import com.example.redwood.testapp.compose.backgroundColor
import com.example.redwood.testapp.protocol.guest.TestSchemaProtocolWidgetSystemFactory
import com.example.redwood.testapp.widget.TestSchemaWidgetSystem
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.ProtocolWidget
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind.STRING
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromDynamic
import kotlinx.serialization.modules.SerializersModule

/**
 * Confirm that [FastGuestProtocolAdapter] behaves the same as [DefaultGuestProtocolAdapter].
 */
@OptIn(ExperimentalSerializationApi::class, RedwoodCodegenApi::class)
class FastGuestProtocolAdapterTest {
  @Test fun staleRemovedNodeEventsAreIgnoredButUnallocatedIdsStillFail() {
    val staleEvents = mutableListOf<Event>()
    val unknownEvents = mutableListOf<Event>()
    val mismatchHandler = object : ProtocolMismatchHandler {
      override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) {
        error("unexpected unknown event tag")
      }

      override fun onUnknownEventNode(id: Id, tag: EventTag) {
        unknownEvents += Event(id, tag)
      }

      override fun onStaleEventNode(id: Id, tag: EventTag) {
        staleEvents += Event(id, tag)
      }
    }
    val adapter = FastGuestProtocolAdapter(
      hostVersion = guestRedwoodVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
      mismatchHandler = mismatchHandler,
    )
    adapter.initChangesSink(
      changesSinkService = object : ChangesSinkService {
        override fun sendChanges(changes: List<Change>) = Unit
      },
      sendChanges = { _, _ -> Unit },
    )
    val widgetSystem = adapter.widgetSystem as TestSchemaWidgetSystem<Unit>
    val button = widgetSystem.TestSchema.Button()
    adapter.root.insert(0, button)
    adapter.root.remove(0, 1)
    adapter.emitChanges()

    val staleId = (button as ProtocolWidget).id
    val eventTag = EventTag(1)
    adapter.sendEvent(Event(staleId, eventTag))
    adapter.sendEvent(Event(Id(staleId.value + 1), eventTag))

    assertThat(staleEvents).isEqualTo(listOf(Event(staleId, eventTag)))
    assertThat(unknownEvents).isEqualTo(listOf(Event(Id(staleId.value + 1), eventTag)))
  }

  /**
   * §47: a host report (the tag negated) is the event once per argument here too, on the adapter a Zipline guest runs. The test
   * schema has no event that takes an Int, so what is seen is the calls' tag: this button does not know it, once per word.
   */
  @Test fun aReportIsTheEventOncePerArgumentAndAnUnreadableOneIsReported() {
    val unknown = mutableListOf<Int>()
    val adapter = FastGuestProtocolAdapter(
      hostVersion = guestRedwoodVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
      mismatchHandler = object : ProtocolMismatchHandler {
        override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) {
          unknown += tag.value
        }

        override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected unknown node")
      },
    )
    val button = (adapter.widgetSystem as TestSchemaWidgetSystem<Unit>).TestSchema.Button()
    adapter.root.insert(0, button)
    val id = (button as ProtocolWidget).id

    adapter.sendEvent(Event(id, EventTag(-999), listOf(JsonPrimitive(-11), JsonPrimitive(3))))
    assertThat(unknown).isEqualTo(listOf(999, 999))
    unknown.clear()
    adapter.sendEvent(Event(id, EventTag(-999), listOf(JsonPrimitive("a newer form"), JsonPrimitive(3))))
    assertThat(unknown).isEqualTo(listOf(-999))
    unknown.clear()
    adapter.sendEvent(Event(id, EventTag(-999), listOf(JsonPrimitive(-11), JsonPrimitive(-21)))) // no handle: refused whole
    adapter.sendEvent(Event(id, EventTag(-999), listOf(JsonPrimitive(-31), JsonPrimitive(3))))
    assertThat(unknown).isEqualTo(listOf(-999, 999, 999))
  }

  @Test fun consistentWithDefaultGuestProtocolAdapter() {
    assertChangesEqual { root, widgetSystem ->
      val button = widgetSystem.TestSchema.Button()
      button.onClick { error("unexpected call") }
      root.insert(0, button)
      button.text("Click Me")

      val textInput = widgetSystem.TestSchema.TextInput()
      root.insert(1, textInput)
      textInput.modifier = Modifier.backgroundColor(0xff0000u)
      textInput.text("hello")

      root.move(0, 1, 1)
      root.remove(0, 2)
    }
  }

  @Test fun consistentWithDefaultGuestProtocolAdapterForModifiers() {
    assertChangesEqual { root, widgetSystem ->
      with(object : TestScope {}) {
        val button = widgetSystem.TestSchema.Button()
        button.modifier = Modifier
          .backgroundColor(0xff0000u)
          .customType(5.seconds)
          .customTypeWithDefault(10.seconds, "sup")
          .customTypeStateless()
        root.insert(0, button)
      }
    }
  }

  /** Test our special case for https://github.com/Kotlin/kotlinx.serialization/issues/2713 */
  @Test fun consistentWithDefaultGuestProtocolAdapterForUint() {
    assertChangesEqual { root, widgetSystem ->
      val button = widgetSystem.TestSchema.Button()
      button.color(0xffeeddccu)
    }
  }

  private fun assertChangesEqual(
    block: (Widget.Children<Unit>, TestSchemaWidgetSystem<Unit>) -> Unit,
  ) {
    val json = Json {
      useArrayPolymorphism = true
      serializersModule = SerializersModule {
        contextual(Duration::class, DurationIsoSerializer)
        contextual(UInt::class, UInt.serializer())
      }
    }

    val fastUpdates = collectChangesFromFastGuestProtocolAdapter(json, block)
    val defaultUpdates = collectChangesFromDefaultGuestProtocolAdapter(json, block)
    assertThat(fastUpdates).isEqualTo(defaultUpdates)
  }

  private fun collectChangesFromDefaultGuestProtocolAdapter(
    json: Json,
    block: (Widget.Children<Unit>, TestSchemaWidgetSystem<Unit>) -> Unit,
  ): List<Change> {
    val guestAdapter = DefaultGuestProtocolAdapter(
      // Use latest guest version as the host version to avoid any compatibility behavior.
      hostVersion = guestRedwoodVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
      json = json,
      mismatchHandler = ProtocolMismatchHandler.Throwing,
    )

    val result = mutableListOf<Change>()
    guestAdapter.initChangesSink(
      object : ChangesSinkService {
        override fun sendChanges(changes: List<Change>) {
          result += changes
        }
      },
    )

    block(
      guestAdapter.root,
      guestAdapter.widgetSystem as TestSchemaWidgetSystem<Unit>,
    )
    guestAdapter.emitChanges()

    return result
  }

  private fun collectChangesFromFastGuestProtocolAdapter(
    json: Json,
    block: (Widget.Children<Unit>, TestSchemaWidgetSystem<Unit>) -> Unit,
  ): List<Change> {
    val guest = FastGuestProtocolAdapter(
      // Use latest guest version as the host version to avoid any compatibility behavior.
      hostVersion = guestRedwoodVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
      json = json,
      mismatchHandler = ProtocolMismatchHandler.Throwing,
    )

    val result = mutableListOf<Change>()
    guest.initChangesSink(
      changesSinkService = object : ChangesSinkService {
        override fun sendChanges(changes: List<Change>) {
        }
      },
      sendChanges = { _, args ->
        result += json.decodeFromDynamic<List<Change>>(args.single())
        Unit
      },
    )

    block(
      guest.root,
      guest.widgetSystem as TestSchemaWidgetSystem<Unit>,
    )
    guest.emitChanges()

    return result
  }

  object DurationIsoSerializer : KSerializer<Duration> {
    override val descriptor get() = PrimitiveSerialDescriptor("Duration", STRING)
    override fun serialize(encoder: Encoder, value: Duration) = encoder.encodeString(value.toIsoString())

    override fun deserialize(decoder: Decoder): Duration {
      return Duration.parseIsoString(decoder.decodeString())
    }
  }
}
