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
  ExperimentalTestApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  dev.keliver.compose.material3.ExperimentalMaterial3Api::class,
)
@file:Suppress("DEPRECATION")

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.material3.BasicAlertDialog
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.focus.FocusRequester
import dev.keliver.compose.ui.focus.focusRequester
import dev.keliver.compose.ui.focus.onFocusChanged
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType as GuestHapticType
import dev.keliver.compose.ui.platform.LocalClipboardManager as GuestLocalClipboardManager
import dev.keliver.compose.ui.platform.LocalHapticFeedback as GuestLocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalUriHandler as GuestLocalUriHandler
import dev.keliver.compose.ui.semantics.contentDescription
import dev.keliver.compose.ui.semantics.onClick
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.launch

/**
 * The first widget of a composition watches its channels for all the others (design §45.8). Here that widget leaves, and comes
 * back, on a screen that uses each thing a widget's modifier chain or a platform local can do: none of them may stop working.
 */
class FirstWidgetLeavesTest {
  private val log = mutableListOf<String>()

  private val haptics = object : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
      log += "haptic"
    }
  }
  private val uris = object : UriHandler {
    override fun openUri(uri: String) {
      log += "open $uri"
    }
  }
  private val clipboard = object : ClipboardManager {
    override fun getText(): AnnotatedString? = null

    override fun setText(annotatedString: AnnotatedString) {
      log += "clip ${annotatedString.text}"
    }

    override fun getClip(): ClipEntry? = null

    override fun setClip(clipEntry: ClipEntry?) = Unit

    override val nativeClipboard: NativeClipboard get() = java.awt.datatransfer.Clipboard("test")
  }

  private var firstShown by mutableStateOf(true)
  private var row by mutableIntStateOf(0)
  private var asked by mutableStateOf(false)

  @AfterTest fun forget() {
    ChannelLedger.reset()
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(6) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.start(guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1)) { guest() }
    }
    setContent {
      CompositionLocalProvider(
        LocalHapticFeedback provides haptics,
        LocalUriHandler provides uris,
        LocalClipboardManager provides clipboard,
      ) { Box(Modifier.size(300.dp)) { host.root.Render(null) } }
    }
    sync(host)
    return host
  }

  @Composable
  private fun Copy() {
    val clip = GuestLocalClipboardManager.current
    Text("copy", modifier = GuestModifier.clickable { clip.setText(GuestAnnotatedString("copied")) })
  }

  /**
   * Login is popped, a row of the home list changes, the row scrolls away (the guest keeps it composed, the host does not), and
   * only then a menu asks for the clipboard for the first time. The row must not be the widget that carries the command.
   */
  @Test fun aMenuCopiesAfterTheRowThatChangedLastScrolledAway() = runComposeUiTest {
    val host = start {
      if (firstShown) Text("login")
      LazyColumn(GuestModifier.guestSize(200.guestDp, 100.guestDp)) {
        items(30) { index -> Text(if (index == 0) "row 0, $row likes" else "row $index", modifier = GuestModifier.guestHeight(50.guestDp)) }
      }
      if (asked) Copy()
    }
    firstShown = false
    sync(host)
    row = 1
    sync(host)
    onNodeWithText("row 0, 1 likes").assertExists()
    onNode(hasScrollToIndexAction()).performScrollToIndex(4)
    sync(host)
    onNodeWithText("row 0, 1 likes").assertDoesNotExist()
    asked = true
    sync(host)
    onNodeWithText("copy").performClick()
    sync(host)
    assertEquals(listOf("clip copied"), log)
    host.close()
  }

  /** The widget that is next in line leaves too, in the frame after the first one: the third takes the channel. */
  @Test fun twoWidgetsThatLeaveOneFrameApart() = runComposeUiTest {
    var secondShown by mutableStateOf(true)
    val host = start {
      if (firstShown) Text("first")
      if (secondShown) Text("second")
      Copy()
    }
    firstShown = false
    Snapshot.sendApplyNotifications()
    host.pump()
    secondShown = false
    sync(host)
    onNodeWithText("copy").performClick()
    sync(host)
    assertEquals(listOf("clip copied"), log)
    host.close()
  }

  private var composed = 0

  @Composable
  private fun Loaded(uri: dev.keliver.compose.ui.platform.UriHandler) {
    composed++
    Text("loaded", modifier = GuestModifier.clickable { uri.openUri("https://example.com") })
  }

  /** A loading screen at the composition's root replaced by its content, with a channel in use: the app's code runs once. */
  @Test fun theContentThatReplacesALoadingScreenIsComposedOnce() = runComposeUiTest {
    val host = start {
      val uri = GuestLocalUriHandler.current
      if (firstShown) Text("loading") else Loaded(uri)
    }
    firstShown = false
    sync(host)
    onNodeWithText("loaded").performClick()
    sync(host)
    assertEquals(listOf("open https://example.com"), log)
    assertEquals(1, composed, "the app's own code")
    host.close()
  }

  /**
   * [use] does the thing once, and [log] says so, in every state: the first widget there, gone (with another widget changed
   * since), back, gone again.
   */
  private fun everyState(expected: String, use: ComposeUiTest.(GuestOnHost) -> Unit, subject: @Composable () -> Unit) = runComposeUiTest {
    val host = start {
      if (firstShown) Text("first")
      Column {
        Text("row $row")
        subject()
      }
    }
    for (state in listOf("there", "gone", "back", "gone again")) {
      firstShown = state == "there" || state == "back"
      sync(host)
      row++
      sync(host)
      log.clear()
      use(host)
      sync(host)
      assertEquals(listOf(expected), log, "the first widget is $state")
    }
    host.close()
  }

  @Test fun clipboard() = everyState("clip copied", { onNodeWithText("copy").performClick() }) { Copy() }

  @Test fun uriHandler() = everyState("open https://example.com", { onNodeWithText("link").performClick() }) {
    val uri = GuestLocalUriHandler.current
    Text("link", modifier = GuestModifier.clickable { uri.openUri("https://example.com") })
  }

  @Test fun haptics() = everyState("haptic", { onNodeWithText("buzz").performClick() }) {
    val haptic = GuestLocalHapticFeedback.current
    Text("buzz", modifier = GuestModifier.clickable { haptic.performHapticFeedback(GuestHapticType.Confirm) })
  }

  /** Two targets, asked for in turn, as a focus asked for twice changes nothing the second time. */
  @Test fun focusRequester() {
    val requesters = listOf(FocusRequester(), FocusRequester())
    var turn = 0
    everyState("focused", { requesters[turn++ % 2].requestFocus() }) {
      for (requester in requesters) {
        GuestBox(
          GuestModifier.guestSize(20.guestDp).focusRequester(requester)
            .onFocusChanged { if (it.isFocused) log += "focused" }.focusable(),
        )
      }
    }
  }

  @Test fun semanticsAction() = everyState(
    "action",
    { onNodeWithContentDescription("target").performSemanticsAction(SemanticsActions.OnClick) },
  ) {
    GuestBox(
      GuestModifier.guestSize(20.guestDp).semantics {
        contentDescription = "target"
        onClick {
          log += "action"
          true
        }
      },
    )
  }

  @Test fun draggable() = everyState(
    "dragged",
    {
      onNodeWithText("drag").performTouchInput {
        down(center)
        repeat(4) { moveBy(Offset(20f, 0f)) }
        up()
      }
    },
  ) {
    Text(
      "drag",
      modifier = GuestModifier.guestSize(100.guestDp, 20.guestDp)
        .draggable(rememberDraggableState { }, Orientation.Horizontal, onDragStopped = { log += "dragged" }),
    )
  }

  /** The command goes to the host, which reports the page it is on. */
  @Test fun pager() = everyState("turned", { onNodeWithText("turn").performClick() }) {
    val pages = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pages.currentPage) { log += "turned" }
    Text("turn", modifier = GuestModifier.clickable { scope.launch { pages.scrollToPage((pages.currentPage + 1) % 3) } })
    HorizontalPager(pages, GuestModifier.guestSize(100.guestDp, 40.guestDp)) { page -> Text("page $page") }
  }

  /** The dialog is another window of the host; the channel's widget stays in the first one. */
  @Test fun dialog() = everyState(
    "haptic",
    { host ->
      asked = true
      sync(host)
      onNodeWithText("in the dialog").performClick()
      sync(host)
      asked = false
      sync(host)
      onNodeWithText("in the dialog").assertDoesNotExist()
    },
  ) {
    if (asked) {
      BasicAlertDialog(onDismissRequest = {}) {
        val haptic = GuestLocalHapticFeedback.current
        Text("in the dialog", modifier = GuestModifier.clickable { haptic.performHapticFeedback(GuestHapticType.Confirm) })
      }
    }
  }
}
