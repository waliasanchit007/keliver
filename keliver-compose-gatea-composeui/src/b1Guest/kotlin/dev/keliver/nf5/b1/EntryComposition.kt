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
package dev.keliver.nf5.b1

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.PausableComposition
import androidx.compose.runtime.PausedComposition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.ShouldPauseCallback
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.RedwoodApplier
import dev.keliver.compose.RedwoodComposeContent
import dev.keliver.compose.RedwoodComposeNode
import dev.keliver.compose.WidgetNode
import dev.keliver.compose.gatea.widget.ExtraRetainedEntry
import dev.keliver.compose.gatea.widget.KeliverComposeGateAWidgetFactoryOwner
import dev.keliver.widget.Widget
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * A dispatcher that HOLDS every task while [held] (3.3: a Prepared or parked entry's effects do not
 * start) and passes them, in order, to [delegate] once [release]d. A coroutine started while held has
 * not run a line; one from a visit that is still alive at a park is frozen at its next resumption,
 * which the park check (I6) turns into a disposal.
 */
public class HeldDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
  public var held: Boolean = true
    private set
  private val queue = ArrayDeque<Pair<CoroutineContext, Runnable>>()

  /** Tasks waiting for a release. */
  public val heldTasks: Int get() = queue.size

  override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    if (held) queue.addLast(context to block) else delegate.dispatch(context, block)
  }

  public fun hold() {
    held = true
  }

  public fun release() {
    held = false
    while (queue.isNotEmpty()) {
      val (context, block) = queue.removeFirst()
      delegate.dispatch(context, block)
    }
  }
}

/** A queue of tasks run by [drain]: the guest's one thread (Zipline's), as a test or the profile drives it. */
public class TaskQueue : CoroutineDispatcher() {
  // A thread-safe FIFO (an unlimited channel, common to the JVM tests and the JS guest): Compose's
  // global snapshot manager may resume a recomposer through [dispatch] from another thread while
  // [drain] runs. Tasks still run only inside [drain], one at a time and in order, so the tests'
  // step-exact assertions are unchanged.
  private val queue = Channel<Runnable>(Channel.UNLIMITED)

  @OptIn(ExperimentalCoroutinesApi::class)
  public val isEmpty: Boolean get() = queue.isEmpty

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    queue.trySend(block)
  }

  public fun drain() {
    while (true) queue.tryReceive().getOrNull()?.run() ?: break
  }
}

/**
 * The main composition's Redwood applier, offset to one entry of the container: the sub-composition's
 * root is that entry's node. "One Redwood applier fed by two recomposers" (3.7), literally: every
 * operation goes to the main composition's applier (and so to one guest protocol adapter, in the order
 * the two compositions apply), after [onBeginChanges] moves it down to the entry and until
 * [onEndChanges] moves it back up. [clear] (the sub-composition disposed) does NOT reach the main
 * applier, which it would close: an entry's sub-composition is disposed with the entry, whose removal
 * from the container removes its subtree on both sides.
 */
@OptIn(RedwoodCodegenApi::class)
internal class EntryApplier(
  private val main: Applier<Any?>,
  private val entry: Any,
) : Applier<Any?> by main,
  RedwoodApplier<Any> {
  @Suppress("UNCHECKED_CAST")
  private val redwood = main as RedwoodApplier<Any>

  override val widgetSystem get() = redwood.widgetSystem

  override fun recordChanged(widget: Widget<Any>) = redwood.recordChanged(widget)

  override fun onBeginChanges() {
    main.onBeginChanges()
    main.down(entry)
  }

  override fun onEndChanges() {
    main.up()
    main.onEndChanges()
  }

  override fun clear() {
  }
}

/**
 * An entry of gate A's container whose CONTENT another composition supplies ([EntryComposition]): the
 * main composition emits the entry (its key carries the state and epoch) with no children, and hands
 * its node to [onNode] when the node is applied.
 */
@OptIn(RedwoodCodegenApi::class)
@Composable
public fun SubcomposedEntry(
  key: String,
  hostBack: Boolean,
  modifier: dev.keliver.Modifier,
  onNode: (Any) -> Unit,
) {
  RedwoodComposeNode<KeliverComposeGateAWidgetFactoryOwner<Any>, ExtraRetainedEntry<Any>, Any>(
    factory = { it.KeliverComposeGateA.ExtraRetainedEntry() },
    update = {
      set(key) {
        recordChanged()
        widget.key(it)
      }
      set(hostBack) {
        recordChanged()
        widget.hostBack(it)
      }
      set(modifier, WidgetNode.SetModifiers)
      set(onNode) { it(this) }
    },
    content = {},
  )
}

/** The entry's content children, as the generated `ExtraRetainedEntry` emits them. */
@OptIn(RedwoodCodegenApi::class)
@Composable
internal fun EntryChildren(content: @Composable () -> Unit) {
  RedwoodComposeContent.Instance.Children(ExtraRetainedEntry<Any>::content, content)
}

/**
 * One entry's content, composed by its OWN recomposer (3.4): the guest's frame clock drives it, but
 * its effects run in [held], so they do not start while the entry is Prepared or parked (3.3). The
 * first composition can be PAUSABLE ([startPaused], [slice]): the Compose runtime's public
 * `PausableComposition`, resumed one slice per frame while idle, applied when complete.
 *
 * Composition locals reach it through [locals] (the main composition's `currentCompositionLocalContext`
 * at the entry, 3.7), and its changes reach the guest protocol through [EntryApplier].
 *
 * Its recomposer's [Recomposer.changeCount] is the recompose-when-read hazard's debug counter (3.7):
 * how often this entry's content recomposed and applied.
 */
@OptIn(RedwoodCodegenApi::class)
public class EntryComposition(
  mainApplier: Applier<*>,
  entryNode: Any,
  /** Runs the recomposer's loop: a [kotlinx.coroutines.CoroutineScope] whose context has the frame clock. */
  loopScope: CoroutineScope,
  /** Where released effects run (the guest's dispatcher). */
  effects: CoroutineDispatcher,
) {
  public val held: HeldDispatcher = HeldDispatcher(effects)
  private val effectJob = Job()
  public val recomposer: Recomposer = Recomposer(held + effectJob)

  @Suppress("UNCHECKED_CAST")
  private val composition = PausableComposition(EntryApplier(mainApplier as Applier<Any?>, entryNode), recomposer)
  private val loop = loopScope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
  private var paused: PausedComposition? = null
  public var slices: Int = 0
    private set
  public var disposed: Boolean = false
    private set

  /** Whether the first composition is applied (it is at once with [setContentNow]). */
  public val isComplete: Boolean get() = paused == null

  /** Composes and applies [content] now, in one go (a fresh entry, or a tap during a slice). */
  public fun setContentNow(locals: () -> CompositionLocalContext?, content: @Composable () -> Unit) {
    composition.setContent(wrap(locals, content))
  }

  /** Starts a pausable first composition of [content]: nothing is composed until [slice]. */
  public fun startPaused(locals: () -> CompositionLocalContext?, content: @Composable () -> Unit) {
    check(paused == null)
    paused = composition.setPausableContent(wrap(locals, content))
  }

  /** One slice: composes until [shouldPause] says so; when the composition is complete, applies it. */
  public fun slice(shouldPause: ShouldPauseCallback): Boolean {
    val p = paused ?: return true
    slices++
    if (!p.resume(shouldPause)) return false
    p.apply()
    paused = null
    return true
  }

  /** Drops a first composition still being sliced (a tap during a slice, 3.4): nothing was applied. */
  public fun cancelSlices() {
    paused?.cancel()
    paused = null
  }

  /**
   * Coroutines started by this entry's effects that are still active (`LaunchedEffect`,
   * `produceState`, `rememberCoroutineScope().launch`): the park check (3.3) parks only with none.
   */
  public fun liveCoroutines(): Int = countLive(effectJob)

  private fun countLive(job: Job): Int =
    job.children.sumOf { child -> (if (child is CoroutineScope && child.isActive) 1 else 0) + countLive(child) }

  public fun dispose() {
    if (disposed) return
    disposed = true
    paused?.cancel()
    paused = null
    composition.dispose()
    recomposer.cancel()
    loop.cancel()
    effectJob.cancel()
  }

  private fun wrap(locals: () -> CompositionLocalContext?, content: @Composable () -> Unit): @Composable () -> Unit = {
    val context = locals()
    EntryChildren {
      if (context != null) CompositionLocalProvider(context, content) else content()
    }
  }
}
