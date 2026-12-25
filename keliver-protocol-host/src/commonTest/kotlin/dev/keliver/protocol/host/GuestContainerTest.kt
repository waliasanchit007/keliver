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
@file:OptIn(RedwoodCodegenApi::class, RedwoodLeakApi::class)

package dev.keliver.protocol.host

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.leaks.RedwoodLeakApi
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.widget.GuestContainer
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test

/** The container keeps things for a guest by ids each guest counts from the start: it hears of a new one before its first widgets. */
class GuestContainerTest {
  private class CountingContainer(
    private val children: FakeChildren = FakeChildren(),
  ) : Widget.Children<String> by children,
    GuestContainer {
    /** How many widgets were here as each guest started. */
    val starts = mutableListOf<Int>()

    override fun guestStarting() {
      starts += widgets.size
    }
  }

  private val protocol = FakeProtocol(RecordingProtocolMismatchHandler())
  private val container = CountingContainer()

  private fun guest() = HostProtocolAdapter(
    guestVersion = RedwoodVersion("0.5.0"),
    container = container,
    protocol = protocol,
    widgetSystem = object : WidgetSystem<String> {
      override fun apply(value: String, element: Modifier.UnscopedElement) = Unit
    },
    eventSink = UiEventSink { },
    leakDetector = LeakDetector.none(),
  )

  private fun HostProtocolAdapter<String>.add(id: Int, index: Int) = sendChanges(
    listOf(Create(Id(id), WidgetTag(1)), ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(id), index))
      .map { UiChange.fromProtocol(protocol, it)!! },
  )

  @Test fun theContainerIsToldOfEachGuestOnceBeforeItsFirstChanges() {
    val first = guest()
    assertThat(container.starts).isEmpty()
    first.add(1, 0)
    first.add(2, 1)
    assertThat(container.starts).containsExactly(0)

    // The next guest is made while the first is on screen, and takes its place with its first changes.
    val second = guest()
    assertThat(container.starts).containsExactly(0)
    first.close()
    container.remove(0, 2)
    second.add(1, 0)
    assertThat(container.starts).containsExactly(0, 0)
  }
}
