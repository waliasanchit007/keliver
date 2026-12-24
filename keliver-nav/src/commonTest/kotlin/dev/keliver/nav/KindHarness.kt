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
package dev.keliver.nav

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalHub
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalHostSignals
import dev.keliver.compose.LocalOnBackPressedDispatcher
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/** A node of the test tree: what a host would be sent, as plain data. */
@OptIn(ExperimentalKeliverNavApi::class)
internal class KNode(var name: String) {
  val children = mutableListOf<KNode>()
  var key: String? = null
  var state: KeliverNavEntryState? = null
  var epoch: Int? = null

  /** The pane title the content root was given (an epoch root only); null: none. */
  var pane: String? = null

  fun dump(): String {
    val tag = when {
      state != null -> "[${state!!.name.first()}$epoch]"
      epoch != null -> "($epoch${if (pane != null) " \"$pane\"" else ""})"
      else -> ""
    }
    return name + tag + (if (children.isEmpty()) "" else children.joinToString(",", "[", "]") { it.dump() })
  }

  /** The nodes named [name], at any depth. */
  fun all(name: String): List<KNode> = (if (this.name == name) listOf(this) else emptyList()) + children.flatMap { it.all(name) }
}

internal class KApplier(root: KNode) : AbstractApplier<KNode>(root) {
  var inserts = 0
  var removes = 0

  override fun insertTopDown(index: Int, instance: KNode) {
    current.children.add(index, instance)
    inserts++
  }

  override fun insertBottomUp(index: Int, instance: KNode) = Unit

  override fun remove(index: Int, count: Int) {
    current.children.remove(index, count)
    removes += count
  }

  override fun move(from: Int, to: Int, count: Int) {
    current.children.move(from, to, count)
  }

  override fun onClear() {
    root.children.clear()
  }
}

/** A frame that builds [KNode]s: the container is `stack`, an entry `entry[<state><epoch>]` once it declares, its content root `epoch(<n>)`. */
@OptIn(ExperimentalKeliverNavApi::class)
internal object KFrame : KeliverNavKindFrame {
  @Composable
  override fun HostStack(backHandled: Int, onBack: (entryId: String) -> Unit, content: @Composable () -> Unit) {
    ComposeNode<KNode, Applier<*>>(factory = { KNode("stack") }, update = {}, content = content)
  }

  @Composable
  override fun HostEntry(entryId: String, hostBack: Boolean, content: @Composable () -> Unit) {
    ComposeNode<KNode, Applier<*>>(factory = { KNode("entry") }, update = { set(entryId) { key = it } }, content = content)
  }

  @Composable
  override fun Stack(content: @Composable () -> Unit) = HostStack(0, {}, content)

  @Composable
  override fun Entry(visible: Boolean, content: @Composable () -> Unit) = HostEntry("", false, content)

  @Composable
  override fun KindEntry(entryId: String, state: KeliverNavEntryState, epoch: Int, hostBack: Boolean, kind: String, onNode: (Any) -> Unit) {
    ComposeNode<KNode, Applier<*>>(
      factory = { KNode("entry") },
      update = {
        set(entryId) { key = it }
        set(state) { this.state = it }
        set(epoch) { this.epoch = it }
        set(onNode) { it(this) }
      },
      content = {},
    )
  }

  @Composable
  override fun DeclaredEntry(entryId: String, state: KeliverNavEntryState, epoch: Int, hostBack: Boolean, content: @Composable () -> Unit) {
    ComposeNode<KNode, Applier<*>>(
      factory = { KNode("entry") },
      update = {
        set(entryId) { key = it }
        set(state) { this.state = it }
        set(epoch) { this.epoch = it }
      },
      content = { EpochRoot(epoch, null, content) },
    )
  }

  @Composable
  override fun EntryContent(content: @Composable () -> Unit) = content()

  @Composable
  override fun EpochRoot(epoch: Int, paneTitle: String?, content: @Composable () -> Unit) {
    ComposeNode<KNode, Applier<*>>(
      factory = { KNode("epoch") },
      update = {
        set(epoch) { this.epoch = it }
        set(paneTitle) { pane = it }
      },
      content = content,
    )
  }
}

@Composable
internal fun Leaf(name: String) {
  // The name is a property, so a leaf shown for another route is the same node (a host's Text with new text).
  ComposeNode<KNode, Applier<*>>(factory = { KNode(name) }, update = { set(name) { this.name = it } })
}

internal sealed interface KRoute {
  data object Home : KRoute
  data class Profile(val id: Int) : KRoute
  data class Order(val id: Int) : KRoute
  data object Plain : KRoute
}

/** A composition driven by hand, as [KeliverNavRetentionTest]'s: [frame] is one guest frame, [settle] runs frames until quiet. */
internal class KHarness(val scope: TestScope, isolated: Boolean = false) {
  val root = KNode("root")
  val applier = KApplier(root)
  private val clock = BroadcastFrameClock()

  /**
   * What the guest scope's handler was told (StandardAppLifecycle reports each to the host): the plain path's effects and
   * every entry's take this handler. [isolated] gives the recomposer a root job of its own, as the guest's scope has, so
   * a failing effect is reported to the handler (and does not end the test's scope).
   */
  val uncaught = mutableListOf<Throwable>()
  private val handler = CoroutineExceptionHandler { _, e -> uncaught += e }
  private val recomposer = Recomposer(scope.coroutineContext + clock + handler + (if (isolated) Job() else EmptyCoroutineContext))
  private val composition = Composition(applier, recomposer)
  private var frameNanos = 0L

  init {
    scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
  }

  fun setContent(content: @Composable () -> Unit) {
    composition.setContent(content)
    Snapshot.sendApplyNotifications()
    scope.runCurrent()
  }

  /** One guest frame: the tasks that are due, the frame, the tasks it started. */
  fun frame() {
    Snapshot.sendApplyNotifications()
    scope.runCurrent()
    frameNanos += 16_000_000L
    clock.sendFrame(frameNanos)
    Snapshot.sendApplyNotifications()
    scope.runCurrent()
  }

  fun settle(frames: Int = 10) {
    repeat(frames) { frame() }
  }

  /** True while something waits for a guest frame: a closed gate must leave this false (it waits on state, not frames). */
  val framesAsked: Boolean get() = clock.hasAwaiters

  /** Moves the test's virtual clock (the idle gate's timer runs on it), then runs what became due. */
  fun advance(millis: Long) {
    Snapshot.sendApplyNotifications()
    scope.testScheduler.advanceTimeBy(millis)
    scope.runCurrent()
    Snapshot.sendApplyNotifications()
    scope.runCurrent()
  }

  /** Runs [block] in the next frame's callback, after the callbacks that wait for that frame already. */
  fun inNextFrame(block: () -> Unit) {
    runTasks()
    scope.backgroundScope.launch(clock) { withFrameNanos { block() } }
    scope.runCurrent()
  }

  /** Runs what is due, no frame (a click's task). */
  fun runTasks() {
    Snapshot.sendApplyNotifications()
    scope.runCurrent()
  }

  fun close() {
    composition.dispose()
    recomposer.cancel()
  }
}

/** The host features of a retained container 2 (and 1, as a host that has the one has the other). */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
internal val Container2: Set<String> = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)

/** What a test's screens log, in the order it happened. */
internal class Probe {
  val log = mutableListOf<String>()
  operator fun plusAssign(line: String) {
    log += line
  }
}

/** A back dispatcher that takes callbacks and does nothing with them: the entries' trackers need one to delegate to. */
internal object NoBackDispatcher : OnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
    override fun cancel() = Unit
  }
}

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun FeaturesProvided(features: Set<String>, signals: Any? = null, content: @Composable () -> Unit) {
  CompositionLocalProvider(
    LocalHostFeatures provides features,
    LocalHostSignals provides signals as HostSignalHub?,
    LocalOnBackPressedDispatcher provides NoBackDispatcher,
    content = content,
  )
}
