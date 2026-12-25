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
import com.example.redwood.testapp.widget.Button
import com.example.redwood.testapp.widget.TestSchemaWidgetSystem
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.ProtocolWidget
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.widget.Widget
import kotlin.random.Random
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
   * §57: a host report (the tag negated) is the event once per argument here too, on the adapter a Zipline guest runs. The test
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

  /** U14: a widget removed and added again in one batch (`movableContentOf`) keeps its id, its first removal marked as a detach. */
  @Test fun consistentWithDefaultGuestProtocolAdapterForAMovedWidget() {
    assertChangesEqual { root, widgetSystem ->
      val row = widgetSystem.TestSchema.TestRow()
      root.insert(0, row)
      val button = widgetSystem.TestSchema.Button()
      root.insert(1, button)
      root.remove(1, 1)
      row.children.insert(0, button)
    }
  }

  /** Two siblings removed in one call, one of them added again: the host reads the removals in the siblings' order. */
  @Test fun onlyTheSecondOrOnlyTheFirstOfTwoRemovedSiblingsMoves() {
    for (moved in 0..1) {
      val changes = assertChangesEqual { root, widgetSystem ->
        val siblings = List(2) { widgetSystem.TestSchema.Button() }
        siblings.forEachIndexed { index, button -> root.insert(index, button) }
        root.remove(0, 2)
        val row = widgetSystem.TestSchema.TestRow()
        root.insert(0, row)
        row.children.insert(0, siblings[moved])
      }
      assertThat(changes.filterIsInstance<ChildrenChange.Remove>().map { it.detach }).isEqualTo(listOf(moved == 0, moved == 1))
    }
  }

  /** The buttons leave a row, and a row in it, that were removed before: their changes go before that remove. */
  @Test fun childrenLeaveARowThatIsRemovedAlready() {
    val changes = assertChangesEqual { root, widgetSystem ->
      val buttons = List(3) { widgetSystem.TestSchema.Button() }
      val inner = widgetSystem.TestSchema.TestRow()
      inner.children.insert(0, buttons[0])
      inner.children.insert(1, buttons[1])
      val outer = widgetSystem.TestSchema.TestRow()
      outer.children.insert(0, inner)
      outer.children.insert(1, buttons[2])
      root.insert(0, outer)

      root.remove(0, 1)
      inner.children.move(0, 2, 1)
      inner.children.remove(1, 1)
      outer.children.remove(1, 1)
      root.insert(0, buttons[0])
      root.insert(1, buttons[2])
    }
    val row = ChildrenTag(1)
    // The ids are in the order the widgets were made: three buttons, inner, outer.
    assertThat(changes.filterIsInstance<ChildrenChange>().dropWhile { it !is ChildrenChange.Move }).isEqualTo(
      listOf(
        ChildrenChange.Move(Id(4), row, 0, 2, 1),
        ChildrenChange.Remove(Id(4), row, 1, detach = true),
        ChildrenChange.Remove(Id(5), row, 1, detach = true),
        ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(3), 1),
      ),
    )
  }

  @Test fun consistentWithDefaultGuestProtocolAdapterForRandomMoves() {
    for (seed in 0 until 300) {
      assertChangesEqual { root, widgetSystem ->
        val random = Random(seed)
        val lists = mutableListOf(root)
        val sizes = mutableListOf(0)
        val removed = mutableListOf<Widget<Unit>>()
        repeat(40) {
          val list = random.nextInt(lists.size)
          val size = sizes[list]
          when (random.nextInt(4)) {
            0 -> {
              val row = widgetSystem.TestSchema.TestRow()
              lists[list].insert(random.nextInt(size + 1), row)
              sizes[list]++
              lists += row.children
              sizes += 0
            }

            1 -> {
              val widget = if (removed.isEmpty()) widgetSystem.TestSchema.Button() else removed.removeAt(random.nextInt(removed.size))
              lists[list].insert(random.nextInt(size + 1), widget)
              sizes[list]++
            }

            2 -> if (size > 0) {
              // Only buttons, so that what is removed holds none of the lists.
              val widgets = lists[list].widgets
              val index = random.nextInt(size)
              val count = widgets.drop(index).takeWhile { it is Button<*> }.take(random.nextInt(1, 4)).size
              if (count > 0) {
                removed += widgets.subList(index, index + count).toList()
                lists[list].remove(index, count)
                sizes[list] -= count
              }
            }

            3 -> if (size > 1) {
              val from = random.nextInt(size)
              lists[list].move(from, if (from == 0) size else 0, 1)
            }
          }
        }
      }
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
  ): List<Change> {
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
    return fastUpdates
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
