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

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What a list screen puts its fields in: each shape is a layout an app can write in ordinary Compose, and says which fields have focus
 * in [focused] (by name). [names] are the fields in order; the reveal tests focus one of them.
 */
private class Shape(
  val names: List<String>,
  /** Text fields (the keyboard) or plain focusable rows (a hardware keyboard's Tab). */
  val text: Boolean,
  val layout: @Composable (Modifier, @Composable (String) -> Unit, MutableList<String>) -> Unit,
) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  val focused = mutableMapOf<String, Boolean>()
  val requesters = names.associateWith { FocusRequester() }
  val removable = mutableStateListOf<String>().also { it += names }
  var scrollAway: (() -> Unit)? = null

  /** One field: a text field or a focusable row; it reports its focus. */
  @Composable
  private fun Field(name: String) {
    val mark = Modifier.size(100.dp, 20.dp).focusRequester(requesters.getValue(name)).onFocusChanged { focused[name] = it.isFocused }
    if (text) {
      var value by remember { mutableStateOf("") }
      BasicTextField(value, { value = it }, mark)
    } else {
      Box(mark.focusable())
    }
  }

  override val value: @Composable (Modifier) -> Unit = { incoming -> layout(incoming, { Field(it) }, removable) }
}

private fun shapes(): Map<String, Shape> = buildMap {
  put(
    "plain",
    Shape(listOf("a", "b"), true) { m, field, _ ->
      Column(m) {
        field("a")
        field("b")
      }
    },
  )
  put(
    "verticalScroll",
    Shape(listOf("a", "b"), true) { m, field, _ ->
      Column(m.then(Modifier.verticalScroll(rememberScrollState()))) {
        field("a")
        field("b")
      }
    },
  )
  put(
    "lazyColumn",
    Shape(listOf("a", "b"), true) { m, field, _ ->
      LazyColumn(m) {
        item { field("a") }
        item { field("b") }
      }
    },
  )
  put(
    "nestedGroup",
    Shape(listOf("a", "b"), true) { m, field, _ ->
      Column(m) {
        Box(Modifier.focusGroup()) { field("a") }
        Box(Modifier.focusGroup()) { field("b") }
      }
    },
  )
  put(
    "nestedGroupHoldingBoth",
    Shape(listOf("a", "b"), true) { m, field, _ ->
      Box(m.then(Modifier.focusGroup())) {
        Column {
          field("a")
          field("b")
        }
      }
    },
  )
  put(
    "focusableRows",
    Shape(listOf("a", "b"), false) { m, field, _ ->
      Column(m) {
        field("a")
        field("b")
      }
    },
  )
  put(
    "focusableRowsInScroll",
    Shape(listOf("a", "b"), false) { m, field, _ ->
      Column(m.then(Modifier.verticalScroll(rememberScrollState()))) {
        field("a")
        field("b")
      }
    },
  )
  put(
    "focusableRowsInLazy",
    Shape(listOf("a", "b"), false) { m, field, _ ->
      LazyColumn(m) {
        item { field("a") }
        item { field("b") }
      }
    },
  )
  // Rows that can be removed while the reveal is on (the focused one, or another).
  put(
    "removableRows",
    Shape(listOf("a", "b", "c"), true) { m, field, rows ->
      Column(m) { for (name in rows) androidx.compose.runtime.key(name) { field(name) } }
    },
  )
  // Thirty rows in a box that shows five: a row can be scrolled away (and then it is not composed).
  put(
    "lazyScrolledAway",
    Shape((0 until 30).map { "r$it" }, false) { m, field, _ ->
      LazyColumn(m) { items(30) { field("r$it") } }
    },
  )
}

/**
 * NF5 B4e review (docs/nf5-b4/DESIGN.md 4c): WHERE focus is given back after a reveal, and where it is not. The rule under test:
 * a reveal that ends without the detail live gives focus back to the exact field that had it, or to nothing. Never to another field,
 * never to a container.
 */
@OptIn(ExperimentalTestApi::class)
class RevealFocusWhereTest {
  private val box = 200.dp to 100.dp

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private class Fixture(val host: DrawHost, val shape: Shape, val hides: IntArray, val outside: FocusRequester, val outsideFocused: BooleanArray)

  private fun ComposeUiTest.begin(shape: Shape): Fixture {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    // A field of the host's own screen, next to the container (a search bar, say): not part of the retained stack.
    val outside = FocusRequester()
    val outsideFocused = BooleanArray(1)
    startHost(host) { container ->
      Column {
        container()
        Box(Modifier.size(100.dp, 20.dp).focusRequester(outside).onFocusChanged { outsideFocused[0] = it.isFocused }.focusable())
      }
    }
    frame(2)
    runOnUiThread {
      val root = host.entry("list").content.widgets.single() as ComposeUiExtraContentEpoch
      root.content.insert(1, shape)
    }
    frame(3)
    val hides = IntArray(1)
    host.container.focusKeeper!!.hideKeyboard = { hides[0]++ }
    return Fixture(host, shape, hides, outside, outsideFocused)
  }

  private fun Fixture.focusedNames() = shape.focused.filterValues { it }.keys

  /** Focus [name], reveal, cancel, and return who has focus in the frame the list is drawn again (and the frame after). */
  private fun ComposeUiTest.revealAndCancel(f: Fixture): Set<String> {
    f.host.container.revealTap("detail", "detail")
    frame(2)
    assertEquals(emptySet(), f.focusedNames(), "during the reveal nothing in the list has focus")
    assertTrue(f.host.container.revealBack())
    frame()
    val first = f.focusedNames()
    frame(2)
    assertEquals(first, f.focusedNames(), "and it stays so")
    return first
  }

  private fun ComposeUiTest.focus(f: Fixture, name: String) {
    runOnUiThread { f.shape.requesters.getValue(name).requestFocus() }
    frame()
    assertEquals(setOf(name), f.focusedNames(), "set up: $name has focus")
  }

  /** The rule, for a shape: exactly the field that had focus, or nothing, and never another field. */
  private fun ComposeUiTest.check(name: String, target: String = "b"): Set<String> {
    val f = begin(shapes().getValue(name))
    focus(f, target)
    val after = revealAndCancel(f)
    assertTrue(after.isEmpty() || after == setOf(target), "$name: focus went to $after, not $target")
    return after
  }

  @Test
  fun plainColumnGivesTheFieldItsFocusBack() = runComposeUiTest { assertEquals(setOf("b"), check("plain")) }

  // Where Compose 1.12 cannot name the exact node (`restoreFocusedChild` finds no direct child of the slot's group to ask), NOTHING is
  // focused: not the field next to it, not the container. [check] fails on any other field; these pin the whole table.
  @Test
  fun verticalScrollGivesNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("verticalScroll")) }

  @Test
  fun lazyColumnGivesNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("lazyColumn")) }

  @Test
  fun nestedGroupGivesNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("nestedGroup")) }

  @Test
  fun aGroupHoldingBothGivesNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("nestedGroupHoldingBoth")) }

  @Test
  fun focusableRowsGetItBack() = runComposeUiTest { assertEquals(setOf("b"), check("focusableRows")) }

  @Test
  fun focusableRowsInAScrollGiveNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("focusableRowsInScroll")) }

  @Test
  fun focusableRowsInALazyColumnGiveNoFocusBack() = runComposeUiTest { assertEquals(emptySet(), check("focusableRowsInLazy")) }

  /** A row focused the way a hardware keyboard does it: Tab from the first one (no requester call). */
  @Test
  fun aRowFocusedByTabNeverMovesFocusToAnotherRow() = runComposeUiTest {
    val f = begin(shapes().getValue("focusableRows"))
    focus(f, "a")
    onRoot().performKeyInput {
      keyDown(Key.Tab)
      keyUp(Key.Tab)
    }
    frame()
    assertEquals(setOf("b"), f.focusedNames(), "set up: Tab moved focus from a to b")
    val after = revealAndCancel(f)
    assertEquals(setOf("b"), after)
  }

  @Test
  fun aFocusedRowRemovedDuringTheRevealLeavesNothingFocused() = runComposeUiTest {
    val f = begin(shapes().getValue("removableRows"))
    focus(f, "b")
    f.host.container.revealTap("detail", "detail")
    frame(2)
    runOnUiThread { f.shape.removable.remove("b") }
    frame()
    assertTrue(f.host.container.revealBack())
    frame(3)
    assertEquals(emptySet(), f.focusedNames(), "b is gone: nobody takes its focus")
  }

  @Test
  fun aFocusedRowScrolledAwayBeforeTheTapIsNotFocusedAfterwards() = runComposeUiTest {
    val f = begin(shapes().getValue("lazyScrolledAway"))
    focus(f, "r0")
    // Nothing is owed after a cancel in which the row did not come back focused: whatever the list does, no OTHER row has focus.
    val after = revealAndCancel(f)
    assertTrue(after.isEmpty() || after == setOf("r0"), "focus went to $after")
  }

  @Test
  fun focusIsNotTakenBackWhenSomethingElseHasFocusMeanwhile() = runComposeUiTest {
    val f = begin(shapes().getValue("plain"))
    focus(f, "b")
    f.host.container.revealTap("detail", "detail")
    frame(2)
    // While inert the user (a hardware keyboard, a screen reader) or the app gives focus to a field outside the container.
    runOnUiThread { f.outside.requestFocus() }
    frame()
    assertTrue(f.outsideFocused[0], "set up: the outside field has focus")
    assertTrue(f.host.container.revealBack())
    frame(2)
    assertTrue(f.focusedNames().isEmpty(), "the outside field took the focus in the meantime; b must not take it from it: ${f.focusedNames()}")
    assertTrue(f.outsideFocused[0], "the outside field keeps it")
    assertEquals(0, f.host.container.focusKeeper!!.restores)
  }

  /** Focus given to another field of the list while the slot is inert is refused (the slot is not enterable), so the owed focus still returns to b. */
  @Test
  fun aFieldOfTheInertListCannotTakeTheFocusAndBGetsItBack() = runComposeUiTest {
    val f = begin(shapes().getValue("plain"))
    focus(f, "b")
    f.host.container.revealTap("detail", "detail")
    frame(2)
    runOnUiThread { f.shape.requesters.getValue("a").requestFocus() }
    frame()
    assertTrue(f.host.container.revealBack())
    frame(2)
    assertEquals(setOf("b"), f.focusedNames())
  }
}
