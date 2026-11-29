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
package dev.keliver.treehouse.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalFrameListening
import kotlin.test.Test

/**
 * NF5 A4a, the root observer (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 4; invariant I3): the first
 * touch, key or focus event inside a `TreehouseContent` given a [FrameObserver] calls `inputSeen()`,
 * and the observer consumes nothing. After a ready edge, `laidOut()` is called once the layout that
 * follows has finished, and nothing ticks while no edge waits.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverBackApi::class, KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class)
class FrameInputTest {
  private val platform = FakePlatformBackDispatcher()

  private class Recording : FrameObserver {
    var inputs = 0
    var layouts = 0
    var starved = 0
    override var finished = false
    override var layoutWanted: (() -> Unit)? = null
    override var onFinished: (() -> Unit)? = null
    override fun inputSeen() {
      inputs++
    }

    override fun laidOut() {
      layouts++
    }

    override fun layoutStarved() {
      starved++
    }
  }

  /** What a widget in the content saw of the recorder's listening, when it composed. */
  private var listeningSeen: FrameListening? = null
  private var composedListening: Boolean? = null

  /** What the guest drew: a clickable square and a focusable one. */
  private inner class Child(private val clicks: () -> Unit) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = {
      val listening = LocalFrameListening.current
      listeningSeen = listening
      composedListening = listening?.isListening
      Box {
        Box(Modifier.testTag("button").size(80.dp).clickable { clicks() })
        Box(Modifier.testTag("field").size(80.dp).focusable())
      }
    }
  }

  private var clicks = 0

  private fun ComposeUiTest.show(observer: FrameObserver?): FakeApp {
    val app = FakeApp("guest", platform.received)
    setContent { Content(app, observer) }
    waitForIdle()
    // Bind: the guest's widgets arrive in the view the content bound.
    for (view in app.boundViews.keys) {
      @Suppress("UNCHECKED_CAST")
      (view.children as Widget.Children<@Composable (Modifier) -> Unit>).insert(0, Child { clicks++ })
    }
    waitForIdle()
    return app
  }

  @Composable
  private fun Content(app: FakeApp, observer: FrameObserver?) {
    CompositionLocalProvider(LocalDesktopBackDispatcher provides platform) {
      if (observer == null) {
        TreehouseContent(
          treehouseApp = app,
          widgetSystem = NoWidgets,
          contentSource = { error("the fake content never asks for a UI") },
          backEnabled = true,
        )
      } else {
        TreehouseContent(
          treehouseApp = app,
          widgetSystem = NoWidgets,
          contentSource = { error("the fake content never asks for a UI") },
          backEnabled = true,
          frameObserver = observer,
        )
      }
    }
  }

  private fun ComposeUiTest.node(tag: String): SemanticsNodeInteraction = onNodeWithTag(tag)

  @Test fun aTouchIsInputAndStillReachesTheChild() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    assertThat(observer.inputs).isEqualTo(0)

    node("button").performTouchInput { click() }

    assertThat(observer.inputs).isGreaterThan(0)
    assertThat(clicks).isEqualTo(1) // the observer consumed nothing
  }

  @Test fun aMousePressIsInputButAHoverIsNot() = runComposeUiTest {
    val observer = Recording()
    show(observer)

    node("button").performMouseInput { moveTo(center) }
    assertThat(observer.inputs).isEqualTo(0)

    node("button").performMouseInput { press() }
    assertThat(observer.inputs).isGreaterThan(0)
  }

  @Test fun aFocusIsInput() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    assertThat(observer.inputs).isEqualTo(0)

    node("field").performSemanticsAction(SemanticsActions.RequestFocus)
    waitForIdle()

    assertThat(observer.inputs).isGreaterThan(0)
  }

  @Test fun aKeyIsInput() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    node("field").performSemanticsAction(SemanticsActions.RequestFocus)
    waitForIdle()
    val afterFocus = observer.inputs

    node("field").performKeyInput {
      keyDown(Key.A)
      keyUp(Key.A)
    }

    assertThat(observer.inputs).isGreaterThan(afterFocus)
  }

  @Test fun noInputMeansNoCall() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    waitForIdle()
    assertThat(observer.inputs).isEqualTo(0)
  }

  @Test fun withoutAnObserverTheContentIsAsBefore() = runComposeUiTest {
    show(null)
    node("button").performTouchInput { click() }
    assertThat(clicks).isEqualTo(1)
  }

  @Test fun theLayoutPassAfterAReadyEdgeAsksOnceAfterTwoFrames() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    assertThat(observer.layoutWanted).isNotNull()
    assertThat(observer.layouts).isEqualTo(0) // nothing ticks while no edge waits
    mainClock.autoAdvance = false

    // Two edges in the same frame (a second batch arrived): one decision, after the latest layout.
    observer.layoutWanted!!.invoke()
    observer.layoutWanted!!.invoke()
    mainClock.advanceTimeByFrame()
    assertThat(observer.layouts).isEqualTo(0)
    mainClock.advanceTimeByFrame()
    mainClock.advanceTimeByFrame()
    assertThat(observer.layouts).isEqualTo(1)

    mainClock.advanceTimeByFrame()
    mainClock.advanceTimeByFrame()
    assertThat(observer.layouts).isEqualTo(1)
  }

  @Test fun aGuestThatBatchesEveryFrameStarvesTheWaitAndSaysSo() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    mainClock.autoAdvance = false

    // Every request restarts the wait; after MAX_LAYOUT_RESTARTS in a row the watch gives up.
    repeat(MAX_LAYOUT_RESTARTS) { observer.layoutWanted!!.invoke() }
    assertThat(observer.starved).isEqualTo(0)
    observer.layoutWanted!!.invoke()
    assertThat(observer.starved).isEqualTo(1)
    repeat(4) { mainClock.advanceTimeByFrame() }
    assertThat(observer.layouts).isEqualTo(0) // the cancelled wait never asks

    // A decision resets the count: the next requests start over.
    observer.layoutWanted!!.invoke()
    repeat(4) { mainClock.advanceTimeByFrame() }
    assertThat(observer.layouts).isEqualTo(1)
  }

  @Test fun textsListenWhileTheObserverIsUnfinishedAndLetGoWhenItIs() = runComposeUiTest {
    val observer = Recording()
    show(observer)
    val listening = listeningSeen
    assertThat(listening).isNotNull()
    assertThat(composedListening).isEqualTo(true)
    var released = 0
    listening!!.track { released++ }

    observer.finished = true
    assertThat(listening.isListening).isEqualTo(false)
    observer.onFinished!!.invoke()
    assertThat(released).isEqualTo(1)
    observer.onFinished!!.invoke()
    assertThat(released).isEqualTo(1) // each release runs once
  }

  @Test fun withoutAnObserverNothingListens() = runComposeUiTest {
    show(null)
    assertThat(listeningSeen).isNull()
  }

  @Test fun leavingTheCompositionUnsetsTheWish() = runComposeUiTest {
    val observer = Recording()
    val app = FakeApp("guest", platform.received)
    var shown by mutableStateOf(true)
    setContent { if (shown) Content(app, observer) }
    waitForIdle()
    assertThat(observer.layoutWanted).isNotNull()

    shown = false
    waitForIdle()

    assertThat(observer.layoutWanted).isNull()
  }
}
