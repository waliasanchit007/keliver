/*
 * Copyright (C) 2021 Square, Inc.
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

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import com.example.redwood.testapp.compose.Button
import com.example.redwood.testapp.compose.Button2
import com.example.redwood.testapp.compose.TestRow
import com.example.redwood.testapp.protocol.guest.TestSchemaProtocolWidgetSystemFactory
import dev.keliver.compose.WidgetVersion
import dev.keliver.layout.compose.Box
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Row
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.ValueChange
import dev.keliver.protocol.WidgetTag
import dev.keliver.testing.TestRedwoodComposition
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.basic.compose.Text
import kotlin.test.Test
import kotlin.test.fail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive

class ProtocolTest {
  // Use latest guest version as the host version to avoid any compatibility behavior.
  private val latestVersion = guestRedwoodVersion

  @Test fun widgetVersionPropagated() = runTest {
    val guestAdapter = DefaultGuestProtocolAdapter(
      hostVersion = latestVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
    )
    val composition = ProtocolRedwoodComposition(
      scope = this + BroadcastFrameClock(),
      guestAdapter = guestAdapter,
      widgetVersion = 22U,
      onBackPressedDispatcher = object : OnBackPressedDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
          return object : Cancellable {
            override fun cancel() = Unit
          }
        }
      },
      saveableStateRegistry = null,
      uiConfigurations = MutableStateFlow(UiConfiguration()),
    )

    var actualDisplayVersion = 0U
    composition.setContent {
      actualDisplayVersion = WidgetVersion
    }
    composition.cancel()

    assertThat(actualDisplayVersion).isEqualTo(22U)
  }

  @Test fun protocolChangeOrder() = runTest {
    val (composition) = testProtocolComposition()

    composition.setContent {
      TestRow {
        Text("hey")
        TestRow {
          Text("hello")
        }
      }
    }

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // Row
        Create(Id(1), WidgetTag(1)),
        ModifierChange(Id(1)),
        // Text
        Create(Id(2), WidgetTag(1000002)),
        // text
        PropertyChange(Id(2), WidgetTag(1000002), PropertyTag(1), JsonPrimitive("hey")),
        ModifierChange(Id(2)),
        ChildrenChange.Add(Id(1), ChildrenTag(1), Id(2), 0),
        // Row
        Create(Id(3), WidgetTag(1)),
        ModifierChange(Id(3)),
        // Text
        Create(Id(4), WidgetTag(1000002)),
        // text
        PropertyChange(Id(4), WidgetTag(1000002), PropertyTag(1), JsonPrimitive("hello")),
        ModifierChange(Id(4)),
        ChildrenChange.Add(Id(3), ChildrenTag(1), Id(4), 0),
        ChildrenChange.Add(Id(1), ChildrenTag(1), Id(3), 1),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      ),
    )
  }

  @Test fun protocolAlwaysSendsInitialLambdaPresence() = runTest {
    val (composition) = testProtocolComposition()
    composition.setContent {
      Button("hi", onClick = null)
      Button("hi", onClick = {})
      Button2("hi", onClick = {})
    }

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // Button
        Create(Id(1), WidgetTag(4)),
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(1), JsonPrimitive("hi")),
        // onClick
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(2), JsonPrimitive(false)),
        // color
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(3), JsonPrimitive(0u)),
        ModifierChange(Id(1)),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
        // Button
        Create(Id(2), WidgetTag(4)),
        // text
        PropertyChange(Id(2), WidgetTag(4), PropertyTag(1), JsonPrimitive("hi")),
        // onClick
        PropertyChange(Id(2), WidgetTag(4), PropertyTag(2), JsonPrimitive(true)),
        // color
        PropertyChange(Id(2), WidgetTag(4), PropertyTag(3), JsonPrimitive(0u)),
        ModifierChange(Id(2)),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(2), 1),
        // Button2
        Create(Id(3), WidgetTag(7)),
        // text
        PropertyChange(Id(3), WidgetTag(7), PropertyTag(1), JsonPrimitive("hi")),
        // onClick
        PropertyChange(Id(3), WidgetTag(7), PropertyTag(2), JsonPrimitive(true)),
        ModifierChange(Id(3)),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(3), 2),
      ),
    )
  }

  @Test fun protocolSkipsNullableLambdaChangeOfSamePresence() = runTest {
    val (composition, guest) = testProtocolComposition()

    var state by mutableIntStateOf(0)
    composition.setContent {
      Button(
        "state: $state",
        onClick = when (state) {
          0 -> {
            { state = 1 }
          }

          1 -> {
            { state = 2 }
          }

          2 -> {
            null
          }

          3 -> {
            null
          }

          else -> fail()
        },
      )
    }

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // Button
        Create(Id(1), WidgetTag(4)),
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(1), JsonPrimitive("state: 0")),
        // onClick
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(2), JsonPrimitive(true)),
        // color
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(3), JsonPrimitive(0u)),
        ModifierChange(Id(1)),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      ),
    )

    // Invoke the onClick lambda to move the state from 0 to 1.
    guest.sendEvent(Event(Id(1), EventTag(2)))

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(1), JsonPrimitive("state: 1")),
      ),
    )

    // Invoke the onClick lambda to move the state from 1 to 2.
    guest.sendEvent(Event(Id(1), EventTag(2)))

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(1), JsonPrimitive("state: 2")),
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(2), JsonPrimitive(false)),
      ),
    )

    // Manually advance state from 2 to 3 to test null to null case.
    state = 3

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // text
        PropertyChange(Id(1), WidgetTag(4), PropertyTag(1), JsonPrimitive("state: 3")),
      ),
    )
  }

  @Test fun protocolSkipsNonNullLambdaChange() = runTest {
    val (composition, guest) = testProtocolComposition()

    var state by mutableIntStateOf(0)
    composition.setContent {
      Button2(
        "state: $state",
        onClick = when (state) {
          0 -> {
            { state = 1 }
          }

          1 -> {
            { state = 2 }
          }

          else -> fail()
        },
      )
    }

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // Button2
        Create(Id(1), WidgetTag(7)),
        // text
        PropertyChange(Id(1), WidgetTag(7), PropertyTag(1), JsonPrimitive("state: 0")),
        // onClick
        PropertyChange(Id(1), WidgetTag(7), PropertyTag(2), JsonPrimitive(true)),
        ModifierChange(Id(1)),
        ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      ),
    )

    // Invoke the onClick lambda to move the state from 0 to 1.
    guest.sendEvent(Event(Id(1), EventTag(2)))

    assertThat(composition.awaitSnapshot()).isEqualTo(
      listOf(
        // text
        PropertyChange(Id(1), WidgetTag(7), PropertyTag(1), JsonPrimitive("state: 1")),
      ),
    )
  }

  // docs/KNOWN_BUGS.md U14: this and multipleMovableContentButOnlyOneReused were ignored until 0.5.0.
  @Test fun movableContentSameRecomposition() = runTest {
    val (composition) = testProtocolComposition()

    var state by mutableIntStateOf(0)
    composition.setContent {
      val oneTwoThree = remember {
        movableContentOf {
          Box {
            Text("one")
            Text("two")
            Text("three")
          }
        }
      }
      when (state) {
        0 -> Row { oneTwoThree() }
        1 -> Column { oneTwoThree() }
      }
    }

    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      // Row to Root
      Create(Id(1), WidgetTag(2000001)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      // Box
      Create(Id(2), WidgetTag(2000004)),
      // Text("one") to Box
      Create(Id(3), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(3), 0),
      // Text("two") to Box
      Create(Id(4), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(4), 1),
      // Text("three") to Box
      Create(Id(5), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(5), 2),
      // Box to Row
      ChildrenChange.Add(Id(1), ChildrenTag(1), Id(2), 0),
    )

    state = 1
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      // Box from Row
      ChildrenChange.Remove(Id(1), ChildrenTag(1), 0, detach = true),
      // Row from Root
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      // Column to Root
      Create(Id(6), WidgetTag(2000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(6), 0),
      // Box to Column
      ChildrenChange.Add(Id(6), ChildrenTag(1), Id(2), 0),
    )
  }

  @Test fun multipleMovableContentButOnlyOneReused() = runTest {
    val (composition) = testProtocolComposition()

    var state by mutableIntStateOf(0)
    composition.setContent {
      val one = remember { movableContentOf { Text("one") } }
      val two = remember { movableContentOf { Text("two") } }
      val three = remember { movableContentOf { Text("three") } }
      when (state) {
        0 -> {
          one()
          two()
          three()
        }
        1 -> {
          two()
        }
      }
    }

    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      Create(Id(1), WidgetTag(1000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      Create(Id(2), WidgetTag(1000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(2), 1),
      Create(Id(3), WidgetTag(1000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(3), 2),
    )

    state = 1
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = true),
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(2), 0),
    )
  }

  /** Compose removes both siblings in one call; the host takes the changes one by one, each at index 0, so the first is the first sibling's. */
  @Test fun onlyTheSecondOfTwoSiblingsMoves() = runTest {
    val (composition) = testProtocolComposition()

    var wide by mutableStateOf(false)
    composition.setContent {
      val header = remember { movableContentOf { Text("header") } }
      val details = remember { movableContentOf { Text("details") } }
      if (wide) {
        Row { details() }
      } else {
        header()
        details()
      }
    }
    composition.awaitSnapshot()

    wide = true
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = true),
      Create(Id(3), WidgetTag(2000001)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(3), 0),
      ChildrenChange.Add(Id(3), ChildrenTag(1), Id(2), 0),
    )
  }

  /**
   * When a keyed row goes and others stay, Compose removes the row and then takes the player out of it. The host has forgotten the row by
   * then, so the player's change goes first.
   */
  @Test fun contentMovesOutOfAKeyedRowThatIsRemoved() = runTest {
    val (composition) = testProtocolComposition()

    var rows by mutableStateOf(listOf(1, 2))
    composition.setContent {
      val player = remember { movableContentOf { Text("player") } }
      for (row in rows) {
        key(row) {
          Row { Row { if (row == 1) player() } }
        }
      }
      if (1 !in rows) player()
    }
    val first = composition.awaitSnapshot()
    val player = first.filterIsInstance<Create>().single { it.tag != WidgetTag(2000001) }.id
    val parent = first.filterIsInstance<ChildrenChange.Add>().single { it.childId == player }.id

    rows = listOf(2)
    assertThat(composition.awaitSnapshot().filterIsInstance<ChildrenChange>()).containsExactly(
      ChildrenChange.Remove(parent, ChildrenTag(1), 0, detach = true),
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, player, 1),
    )
  }

  @Test fun onlyTheFirstOfTwoSiblingsMoves() = runTest {
    val (composition) = testProtocolComposition()

    var wide by mutableStateOf(false)
    composition.setContent {
      val header = remember { movableContentOf { Text("header") } }
      val details = remember { movableContentOf { Text("details") } }
      if (wide) {
        Row { header() }
      } else {
        header()
        details()
      }
    }
    composition.awaitSnapshot()

    wide = true
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = true),
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      Create(Id(3), WidgetTag(2000001)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(3), 0),
      ChildrenChange.Add(Id(3), ChildrenTag(1), Id(1), 0),
    )
  }

  @Test fun movableContentMultipleRecompositions() = runTest {
    val (composition) = testProtocolComposition()

    var state by mutableIntStateOf(0)
    composition.setContent {
      val oneTwoThree = remember {
        movableContentOf {
          Box {
            Text("one")
            Text("two")
            Text("three")
          }
        }
      }
      when (state) {
        0 -> Row { oneTwoThree() }
        1 -> Text("hey")
        2 -> Column { oneTwoThree() }
      }
    }

    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      // Row to Root
      Create(Id(1), WidgetTag(2000001)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
      // Box
      Create(Id(2), WidgetTag(2000004)),
      // Text("one") to Box
      Create(Id(3), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(3), 0),
      // Text("two") to Box
      Create(Id(4), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(4), 1),
      // Text("three") to Box
      Create(Id(5), WidgetTag(1000002)),
      ChildrenChange.Add(Id(2), ChildrenTag(1), Id(5), 2),
      // Box to Row
      ChildrenChange.Add(Id(1), ChildrenTag(1), Id(2), 0),
    )

    state = 1
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      // Box from Row
      ChildrenChange.Remove(Id(1), ChildrenTag(1), 0, detach = false),
      // Row from Root
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      // Text("hey") to Root
      Create(Id(6), WidgetTag(1000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(6), 0),
    )

    state = 2
    assertThat(composition.awaitSnapshot().filter { it !is ValueChange }).containsExactly(
      // Text from Root
      ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false),
      // Column to Root
      Create(Id(7), WidgetTag(2000002)),
      ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(7), 0),
      // Box
      Create(Id(8), WidgetTag(2000004)),
      // Text("one") to Box
      Create(Id(9), WidgetTag(1000002)),
      ChildrenChange.Add(Id(8), ChildrenTag(1), Id(9), 0),
      // Text("two") to Box
      Create(Id(10), WidgetTag(1000002)),
      ChildrenChange.Add(Id(8), ChildrenTag(1), Id(10), 1),
      // Text("three") to Box
      Create(Id(11), WidgetTag(1000002)),
      ChildrenChange.Add(Id(8), ChildrenTag(1), Id(11), 2),
      // Box to Column
      ChildrenChange.Add(Id(7), ChildrenTag(1), Id(8), 0),
    )
  }

  private fun TestScope.testProtocolComposition(
    hostVersion: RedwoodVersion = latestVersion,
  ): Pair<TestRedwoodComposition<List<Change>>, GuestProtocolAdapter> {
    val guestAdapter = DefaultGuestProtocolAdapter(
      hostVersion = hostVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
    )
    val composition = TestRedwoodComposition(
      scope = backgroundScope,
      widgetSystem = guestAdapter.widgetSystem,
      container = guestAdapter.root,
    ) {
      guestAdapter.takeChanges()
    }
    backgroundScope.coroutineContext.job.invokeOnCompletion {
      composition.cancel()
    }
    return composition to guestAdapter
  }
}
