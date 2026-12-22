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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.widget.Widget

/**
 * A content widget that counts what the container does with it and what input reaches it. With [size] it has a fixed size, at
 * [top] below its parent's origin (so one entry can hold several rows).
 */
@OptIn(ExperimentalFoundationApi::class)
internal class DrawProbe(
  initialText: String,
  private val size: Pair<Dp, Dp>? = null,
  private val top: Dp = 0.dp,
) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  var text by mutableStateOf(initialText)
  var measures = 0
  var placements = 0
  var lastConstraints: Constraints? = null
  var lastWidth = 0
  var lastHeight = 0

  /** Where it was last positioned, in the root. */
  var bounds: androidx.compose.ui.geometry.Rect? = null

  /** The clicks and long clicks its own handler got, and every pointer event it saw at all (a raw observer). */
  var clicks = 0
  var longClicks = 0
  var rawEvents = 0

  /** Called in its click handler, for a test that wants the click to do something (reveal, say). */
  var onClick: () -> Unit = {}

  /** How many times its remembered state was created: 1 while the node lives, more if the container recreated it. */
  var rememberInits = 0

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    remember { ++rememberInits }
    val sized = if (size != null) Modifier.offset(y = top).size(size.first, size.second) else Modifier
    Layout(
      content = { BasicText(text) },
      modifier = incoming
        .then(sized)
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .combinedClickable(onLongClick = { longClicks++ }) {
          clicks++
          onClick()
        }
        .pointerInput(Unit) {
          awaitPointerEventScope {
            while (true) {
              awaitPointerEvent(PointerEventPass.Main)
              rawEvents++
            }
          }
        },
    ) { measurables, constraints ->
      measures++
      lastConstraints = constraints
      val placeables = measurables.map { it.measure(constraints) }
      lastWidth = placeables.maxOf { it.width }
      lastHeight = placeables.maxOf { it.height }
      layout(lastWidth, lastHeight) {
        placements++
        placeables.forEach { it.place(0, 0) }
      }
    }
  }
}

internal class DrawBack : HostBackDispatcher {
  val callbacks = mutableListOf<OnBackPressedCallback>()

  /** How many callbacks were ever added (a test counts: an app without reveals registers what it always did), and removed. */
  var adds = 0
    private set
  var removes = 0
    private set

  /** Presses that no enabled callback took: the activity's (what the platform dispatcher does with them). */
  var activityBacks = 0
    private set

  override fun onBackPressed() {
    if (!press()) activityBacks++
  }

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    callbacks += onBackPressedCallback
    adds++
    return object : Cancellable {
      override fun cancel() {
        if (callbacks.remove(onBackPressedCallback)) removes++
      }
    }
  }

  /** A real press, as the user makes it: the newest enabled callback takes it, else the activity does. */
  fun userBack() {
    if (!press()) activityBacks++
  }

  fun press(): Boolean {
    val callback = callbacks.lastOrNull { it.isEnabled } ?: return false
    callback.handleOnBackPressed()
    return true
  }
}

/**
 * The container as the host's protocol applier builds it, driven by hand: one call is one applied batch. Its reveal clock is
 * [now], set by the test (no test reads a real clock); what the machine asked for and sent is in [effects], [cancels], [lives].
 */
internal class DrawHost(handlesReveals: Boolean = true) {
  var now = 0L
  val container = ComposeUiExtraRetained().also { it.revealClock = { now } }
  val back = DrawBack()
  val backsToGuest = mutableListOf<String>()
  val probes = mutableMapOf<String, DrawProbe>()
  val effects = mutableListOf<RevealEffect>()
  val reveals = mutableListOf<Pair<Int, String>>()
  val cancels = mutableListOf<Int>()
  val lives = mutableListOf<Int>()
  private val entries = mutableMapOf<String, ComposeUiExtraRetainedEntry>()

  init {
    container.onBack { backsToGuest += it }
    container.revealEffectSink = { effects += it }
    // A guest without `reveal@1` sets none of the three handles.
    if (handlesReveals) {
      container.reveal { token, key -> reveals += token to key }
      container.cancelReveal { cancels += it }
      container.revealLive { lives += it }
    }
  }

  /** The batch that creates an entry on top of the stack, declaring [state] at [epoch] (state 0 declares nothing). */
  fun addEntry(key: String, state: Int = 0, epoch: Int = 0, hostBack: Boolean = true) {
    val entry = ComposeUiExtraRetainedEntry()
    entry.key(key)
    entry.hostBack(hostBack)
    if (state != ENTRY_STATE_UNDECLARED) {
      entry.state(state)
      entry.epoch(epoch)
    }
    entries[key] = entry
    container.entries.insert(container.entries.widgets.size, entry)
  }

  /** The batch that removes an entry. */
  fun removeEntry(key: String) {
    val entry = entries.remove(key) ?: return
    val index = container.entries.widgets.indexOf(entry)
    container.entries.remove(index, 1)
    probes.remove(key)
  }

  /** The batch that moves an entry: its newest declared `(state, epoch)`. */
  fun declare(key: String, state: Int, epoch: Int) {
    entries.getValue(key).state(state)
    entries.getValue(key).epoch(epoch)
  }

  /** The batch that applies an entry's content root `ContentEpoch(epoch)` holding [text] (one probe, kept across epochs). */
  fun content(key: String, epoch: Int, text: String, size: Pair<Dp, Dp>? = null) {
    val entry = entries.getValue(key)
    val root = entry.content.widgets.firstOrNull() as? ComposeUiExtraContentEpoch
    if (root == null) {
      val newRoot = ComposeUiExtraContentEpoch()
      newRoot.epoch(epoch)
      val probe = DrawProbe(text, size)
      probes[key] = probe
      newRoot.content.insert(0, probe)
      entry.content.insert(0, newRoot)
    } else {
      root.epoch(epoch)
      probes.getValue(key).text = text
    }
  }

  /** The batch that applies a content root holding several sized probes, named [names], one under another (rows 60 dp apart). */
  fun rows(key: String, epoch: Int, names: List<String>) {
    val entry = entries.getValue(key)
    val newRoot = ComposeUiExtraContentEpoch()
    newRoot.epoch(epoch)
    names.forEachIndexed { i, name ->
      val probe = DrawProbe(name, 200.dp to 40.dp, (i * 60).dp)
      probes[name] = probe
      newRoot.content.insert(i, probe)
    }
    entry.content.insert(0, newRoot)
  }

  /** The batch that moves an entry's applied content root to [epoch], its nodes as they are (what a bound shell does). */
  fun bumpContent(key: String, epoch: Int) {
    (entries.getValue(key).content.widgets.single() as ComposeUiExtraContentEpoch).epoch(epoch)
  }

  fun entry(key: String): ComposeUiExtraRetainedEntry = entries.getValue(key)

  fun effectiveOf(key: String): EffectiveState = container.effectiveState(container.entries.widgets.indexOf(entries.getValue(key)))

  // ---- the guest's side of the wire, as the host's applier hands it over -------------------------------------------------

  /** The container's answers property: one `Bind` per token given. */
  fun answers(vararg answers: String) {
    container.revealAnswers("[" + answers.joinToString(",") + "]")
  }

  private var neutral = 1000

  /**
   * A guest batch the reveal does not care about, as far as the container can see it: an ack for a token nobody holds (the machine
   * ignores it; the container's batch stamp changes, as for any batch that touches what the reveal reads).
   */
  fun neutralBatch() {
    container.revealAck("""{"t":${neutral++},"e":{}}""")
  }

  fun bind(token: Int, key: String) = """{"t":$token,"o":"bind","k":"$key"}"""

  fun decline(token: Int, reason: String) = """{"t":$token,"o":"$reason"}"""

  fun ack(token: Int, vararg entries: Pair<String, Int>) {
    container.revealAck("""{"t":$token,"e":{${entries.joinToString(",") { "\"${it.first}\":${it.second}" }}}}""")
  }
}

/** One apply, then the host's frame. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.batch(change: () -> Unit) {
  runOnIdle { change() }
  Snapshot.sendApplyNotifications()
  waitForIdle()
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.startHost(
  host: DrawHost,
  containerModifier: Modifier = Modifier.size(200.dp),
  extra: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
  setContent {
    CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
      extra { host.container.value(containerModifier) }
    }
  }
}
