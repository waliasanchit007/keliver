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

    override fun sendEvent(event: Event) = Unit

    override fun depthFirstWalk(visitor: ProtocolWidget.ChildrenVisitor) = Unit
  }
}
