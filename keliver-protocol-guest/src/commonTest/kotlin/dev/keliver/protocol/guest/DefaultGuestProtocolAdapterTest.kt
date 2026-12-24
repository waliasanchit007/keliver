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
package dev.keliver.protocol.guest

import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

@OptIn(RedwoodCodegenApi::class)
class DefaultGuestProtocolAdapterTest {
  @Test fun staleRemovedNodeEventsAreIgnoredButUnallocatedIdsStillFail() {
    val mismatchHandler = RecordingProtocolMismatchHandler()
    val adapter = DefaultGuestProtocolAdapter(
      hostVersion = RedwoodVersion("1.0.0"),
      widgetSystemFactory = TestWidgetSystemFactory,
      mismatchHandler = mismatchHandler,
    )
    val id = adapter.nextId()
    adapter.root.insert(0, TestWidget(id))
    adapter.root.remove(0, 1)
    adapter.takeChanges()

    adapter.sendEvent(Event(id, EventTag(1)))
    assertEquals(listOf("Stale ID ${id.value} for event tag 1"), mismatchHandler.events)

    adapter.sendEvent(Event(Id(id.value + 1), EventTag(1)))
    assertEquals(
      listOf(
        "Stale ID ${id.value} for event tag 1",
        "Unknown ID ${id.value + 1} for event tag 1",
      ),
      mismatchHandler.events,
    )

    val defaultAdapter = DefaultGuestProtocolAdapter(
      hostVersion = RedwoodVersion("1.0.0"),
      widgetSystemFactory = TestWidgetSystemFactory,
    )
    assertFailsWith<IllegalArgumentException> {
      defaultAdapter.sendEvent(Event(Id(1), EventTag(1)))
    }
  }

  /** §47: a host report is one event with the tag negated; the widget gets its calls one by one, in order. */
  @Test fun aReportIsTheEventOncePerArgument() {
    val mismatchHandler = RecordingProtocolMismatchHandler()
    val adapter = DefaultGuestProtocolAdapter(RedwoodVersion("1.0.0"), mismatchHandler)
    val widget = TestWidget(adapter.nextId())
    adapter.root.insert(0, widget)

    adapter.sendEvent(Event(widget.id, EventTag(-1000), listOf(JsonPrimitive(-11), JsonPrimitive(-21), JsonPrimitive(3))))
    adapter.sendEvent(Event(widget.id, EventTag(1000), listOf(JsonPrimitive(3))))
    assertEquals(
      listOf(-11, -21, 3, 3).map { Event(widget.id, EventTag(1000), listOf(JsonPrimitive(it))) },
      widget.events,
    )
    assertEquals(emptyList(), mismatchHandler.events)
  }

  /** A newer host's report this guest cannot read is told once and left out whole: never thrown, never half applied. */
  @Test fun aReportThatCannotBeReadIsReportedAndHarmless() {
    val mismatchHandler = RecordingProtocolMismatchHandler()
    val adapter = DefaultGuestProtocolAdapter(RedwoodVersion("1.0.0"), mismatchHandler)
    val widget = TestWidget(adapter.nextId())
    adapter.root.insert(0, widget)

    val unreadable = listOf(
      emptyList(),
      listOf(JsonPrimitive(-11), JsonPrimitive("3")),
      listOf(JsonPrimitive(-11), JsonPrimitive(0.5), JsonPrimitive(3)),
      listOf(JsonPrimitive(1L shl 40)),
      listOf(JsonPrimitive(-11), JsonNull),
      listOf(JsonArray(listOf(JsonPrimitive(1))), JsonPrimitive(3)),
      // Its words, and no handle to say whose they are: they must not wait for the next report's.
      listOf(JsonPrimitive(-11), JsonPrimitive(-21)),
      // A handle in the middle: two reports in one, or neither.
      listOf(JsonPrimitive(-11), JsonPrimitive(3), JsonPrimitive(-21), JsonPrimitive(4)),
    )
    for (args in unreadable) adapter.sendEvent(Event(widget.id, EventTag(-1000), args))
    assertEquals(emptyList(), widget.events)
    assertEquals(List(unreadable.size) { "Unknown event -1000 for 1" }, mismatchHandler.events)

    // The next report reads as if they had never come.
    adapter.sendEvent(Event(widget.id, EventTag(-1000), listOf(JsonPrimitive(-31), JsonPrimitive(3))))
    assertEquals(listOf(-31, 3).map { Event(widget.id, EventTag(1000), listOf(JsonPrimitive(it))) }, widget.events)
  }

  private fun DefaultGuestProtocolAdapter(hostVersion: RedwoodVersion, mismatchHandler: ProtocolMismatchHandler) =
    DefaultGuestProtocolAdapter(hostVersion = hostVersion, widgetSystemFactory = TestWidgetSystemFactory, mismatchHandler = mismatchHandler)

  private object TestWidgetSystemFactory : ProtocolWidgetSystemFactory {
    override fun create(
      guestAdapter: GuestProtocolAdapter,
      mismatchHandler: ProtocolMismatchHandler,
    ): WidgetSystem<Unit> = object : WidgetSystem<Unit> {
      override fun apply(value: Unit, element: Modifier.UnscopedElement) = Unit
    }

    override fun <T : Modifier.Element> modifierTagAndSerializationStrategy(
      element: T,
    ) = ModifierTag(1) to null
  }

  private class TestWidget(
    override val id: Id,
  ) : ProtocolWidget {
    override val tag: WidgetTag = WidgetTag(1)
    override var removeIndex: Int = ProtocolWidget.INVALID_INDEX
    override var modifier: Modifier = Modifier

    val events = mutableListOf<Event>()

    override fun sendEvent(event: Event) {
      events += event
    }

    override fun depthFirstWalk(visitor: ProtocolWidget.ChildrenVisitor) = Unit
  }
}
