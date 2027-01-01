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
@file:OptIn(
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  androidx.compose.ui.test.ExperimentalTestApi::class,
  androidx.compose.material3.ExperimentalMaterial3Api::class,
  dev.keliver.compose.KeliverExperimentalApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.keliver.compose.remote.RemoteObjectWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * What a released guest SENDS to the hand-written state objects: the member numbers, the argument names of each command and
 * the `init` keys, all literal. Each line here is a 0.5.0 bundle's; a later host still reads it. A new command or key adds a
 * line, an existing one never changes. The commands' animation `spec` is in `released-strings.jsonl` (`command-*`).
 */
class ReleasedCommandsTest {
  private fun args(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

  private fun wire(text: String): RemoteObjectWire = Json.decodeFromString(RemoteObjectWire.serializer(), text)

  private fun <S> RemoteDispatcher<S>.run(state: S, member: Int, json: String) {
    runBlocking { invoke(state, member, args(json)) { error(it) } }
  }

  @Test fun textFieldCommands() {
    val state = TextFieldState("start")
    fun now() = "${state.text} ${state.selection.start}..${state.selection.end}"
    TextFieldStateRemote.run(state, 4, """{"text":"hello"}""")
    assertEquals("hello 5..5", now())
    TextFieldStateRemote.run(state, 5, """{"text":"world"}""")
    assertEquals("world 0..5", now())
    TextFieldStateRemote.run(state, 7, """{"start":1,"end":3}""")
    assertEquals("world 1..3", now())
    TextFieldStateRemote.run(state, 6, "{}")
    assertEquals(" 0..0", now())
  }

  @Test fun textFieldInit() = runComposeUiTest {
    var made: Any? = null
    val sent = wire(
      """{"id":"t1","type":1001,"init":{"initialText":"hello","initialSelectionStart":1,"initialSelectionEnd":4},"observed":[],"commands":[]}""",
    )
    setContent { made = handWrittenRemoteHost(sent) {} }
    waitForIdle()
    val state = made as TextFieldState
    assertEquals("hello 1..4", "${state.text} ${state.selection.start}..${state.selection.end}")
  }

  @Test fun topAppBarKinds() = runComposeUiTest {
    val made = arrayOfNulls<TopAppBarScrollBehavior>(3)
    val sent = List(3) { kind ->
      wire(
        """{"id":"b$kind","type":1004,"init":{"kind":$kind,"state":{"id":"s$kind","type":12,"init":{"initialHeightOffset":-16.0,"initialContentOffset":-8.0},"observed":[],"commands":[]}},"observed":[],"commands":[]}""",
      )
    }
    setContent { MaterialTheme { for (i in 0..2) made[i] = handWrittenRemoteHost(sent[i]) {} as TopAppBarScrollBehavior? } }
    waitForIdle()
    val read = made.map { behavior ->
      val b = checkNotNull(behavior)
      val start = "${b.state.heightOffset},${b.state.contentOffset}"
      b.state.heightOffsetLimit = -64f
      // Scrolling up, then down: pinned takes neither, enter-always takes both, exit-until-collapsed only the first.
      val up = b.nestedScrollConnection.onPreScroll(Offset(0f, -4f), NestedScrollSource.UserInput).y
      val down = b.nestedScrollConnection.onPreScroll(Offset(0f, 4f), NestedScrollSource.UserInput).y
      "pinned=${b.isPinned} $start up=$up down=$down"
    }
    assertEquals(
      listOf(
        "pinned=true -16.0,-8.0 up=0.0 down=0.0",
        "pinned=false -16.0,-8.0 up=-4.0 down=4.0",
        "pinned=false -16.0,-8.0 up=-4.0 down=0.0",
      ),
      read,
    )
  }

  @Test fun focusManagerCommands() {
    val calls = ArrayList<String>()
    val manager = object : FocusManager {
      override fun clearFocus(force: Boolean) {
        calls += "clear force=$force"
      }

      override fun moveFocus(focusDirection: FocusDirection): Boolean {
        calls += directionName(focusDirection)
        return true
      }
    }
    FocusManagerRemote.run(manager, 1, """{"force":true}""")
    for (direction in 1..8) FocusManagerRemote.run(manager, 2, """{"direction":$direction}""")
    assertEquals(listOf("clear force=true", "next", "previous", "left", "right", "up", "down", "enter", "exit"), calls)
  }

  @Test fun platformCommands() {
    val calls = ArrayList<String>()
    val platform = HostPlatform(
      keyboard = object : SoftwareKeyboardController {
        override fun show() {
          calls += "show"
        }

        override fun hide() {
          calls += "hide"
        }
      },
      uriHandler = object : UriHandler {
        override fun openUri(uri: String) {
          calls += "open $uri"
        }
      },
      clipboard = object : ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) {
          calls += "copy ${annotatedString.text}"
        }

        override fun getText(): AnnotatedString? = null

        override fun setClip(clipEntry: ClipEntry?) {
          calls += "clear clipboard=${clipEntry == null}"
        }
      },
      haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
          calls += "haptic confirm=${hapticFeedbackType == HapticFeedbackType.Confirm}"
        }
      },
    )
    PlatformCommandsRemote.run(platform, 1, """{"uri":"https://example.com"}""")
    PlatformCommandsRemote.run(platform, 2, """{"text":"copied"}""")
    PlatformCommandsRemote.run(platform, 2, """{"text":null}""")
    PlatformCommandsRemote.run(platform, 3, "{}")
    PlatformCommandsRemote.run(platform, 4, "{}")
    PlatformCommandsRemote.run(platform, 5, """{"type":2}""")
    assertEquals(listOf("open https://example.com", "copy copied", "clear clipboard=true", "show", "hide", "haptic confirm=true"), calls)
  }

  /** `SetSystemBarIcons`, from 0.5.1: `true` is dark icons, `null` says nothing about that bar. */
  @OptIn(dev.keliver.compose.KeliverExperimentalApi::class)
  @Test
  fun systemBarIconsCommand() {
    val bars = GuestSystemBars()
    bars.carried("c")
    val platform = HostPlatform(NoKeyboard, NoLinks, NoClipboard, NoHaptics, bars, "c")
    PlatformCommandsRemote.run(platform, 6, """{"status":false,"navigation":null}""")
    assertEquals(false to null, bars.darkStatusBarIcons to bars.darkNavigationBarIcons)
    PlatformCommandsRemote.run(platform, 6, """{"status":null,"navigation":true}""")
    assertEquals(null to true, bars.darkStatusBarIcons to bars.darkNavigationBarIcons)
  }

  private object NoKeyboard : SoftwareKeyboardController {
    override fun show() = Unit

    override fun hide() = Unit
  }

  private object NoLinks : UriHandler {
    override fun openUri(uri: String) = Unit
  }

  private object NoClipboard : ClipboardManager {
    override fun setText(annotatedString: AnnotatedString) = Unit

    override fun getText(): AnnotatedString? = null
  }

  private object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
  }

  @Test fun scrollCommands() {
    val state = ScrollState(0)
    ScrollStateRemote.run(state, 10, """{"value":40}""")
    assertEquals(40, state.value)
    var moved = 0f
    val scrollable = ScrollableState { delta -> delta.also { moved += it } }
    runBlocking { scrollByCommand(scrollable, 100_001, args("""{"value":12.5}""")) }
    assertEquals(12.5f, moved)
  }

  @Test fun lazyListCommands() {
    val state = LazyListState()
    LazyListStateRemote.run(state, 12, """{"index":7,"offset":3}""")
    assertEquals("7,3", "${state.firstVisibleItemIndex},${state.firstVisibleItemScrollOffset}")
  }

  /** `init`'s `initial`, `anchors`, `target` and `gen`: the host starts at 1 and the explicit target moves it. */
  @Test fun anchoredDraggableInit() =
    assertEquals("current=2 settled=2 target=2 offset=100.0 gen=9", draggableRun(""""anchors":[[1,0.0],[2,100.0]],"target":2,"gen":9""", ""))

  @Test fun anchoredDraggableSnapTo() =
    assertEquals("current=3 settled=3 target=3 offset=200.0 gen=1", draggableRun(THREE_ANCHORS, """{"seq":5,"member":2,"args":{"target":3}}"""))

  @Test fun anchoredDraggableAnimateTo() =
    assertEquals("current=3 settled=3 target=3 offset=200.0 gen=1", draggableRun(THREE_ANCHORS, """{"seq":6,"member":1,"args":{"target":3}}"""))

  @Test fun anchoredDraggableAnimateToWithDecay() = assertEquals(
    "current=3 settled=3 target=3 offset=200.0 gen=1",
    draggableRun(THREE_ANCHORS, """{"seq":7,"member":3,"args":{"target":3,"velocity":500.0}}"""),
  )

  /** A requester's `direction` reaches the group it is asked of. */
  @Test fun focusRequesterDirection() = runComposeUiTest {
    val requester = FocusRequester()
    var manager: FocusManager? = null
    val seen = ArrayList<String>()
    setContent {
      manager = LocalFocusManager.current
      Box(
        Modifier.focusRequester(requester)
          .focusProperties { onEnter = { seen += directionName(requestedFocusDirection) } }
          .focusGroup(),
      ) { Box(Modifier.size(10.dp).focusable()) }
    }
    waitForIdle()
    for (direction in 1..6) {
      runOnIdle { FocusRequesterRemote.run(requester, 1, """{"direction":$direction}""") }
      runOnIdle { checkNotNull(manager).clearFocus(force = true) }
    }
    assertEquals(listOf("next", "previous", "left", "right", "up", "down"), seen)
  }

  private fun directionName(direction: FocusDirection): String = listOf(
    FocusDirection.Next to "next",
    FocusDirection.Previous to "previous",
    FocusDirection.Left to "left",
    FocusDirection.Right to "right",
    FocusDirection.Up to "up",
    FocusDirection.Down to "down",
    FocusDirection.Exit to "exit",
    FocusDirection.Enter to "enter",
  ).first { it.first == direction }.second

  /** The interaction bits a host reports: pressed 1, focused 2, hovered 4, dragged 8. */
  @Test fun interactionBits() {
    val state = InteractionState()
    val read = listOf(
      state.apply(PressInteraction.Press(Offset.Zero)),
      state.apply(FocusInteraction.Focus()),
      state.apply(HoverInteraction.Enter()),
      state.apply(DragInteraction.Start()),
    )
    assertEquals(listOf(1, 3, 7, 15), read)
  }
}
