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
  ExperimentalKeliverNavKindApi::class,
  ExperimentalKeliverNavRetentionApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  RedwoodCodegenApi::class,
)

package dev.keliver.nav.testing

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** What firing one event did: [calls] it made, the [stack] after it, and what it threw. */
internal sealed interface FireResult {
  data class Done(val calls: List<String>, val stack: String, val threw: String?, val args: List<JsonElement> = emptyList()) : FireResult
  data object NotAnEvent : FireResult
  data object NeedsArguments : FireResult
}

/**
 * What an event argument is made up as, in the order tried: a Boolean (`Checkbox`, `Switch`), an Int or Double (a slider, a handle), a
 * String (a text field). Each is JSON of that type only (the guest's decoder is strict: a `true` is not a String, a `0` is not a
 * Boolean), so the one that decodes IS the event's type. A type outside these (an object, a list) is not made up: the event is
 * listed as not fired.
 */
/**
 * Whether [e], thrown by the guest's `sendEvent`, came out of the APP's handler and not out of the decoding of the event's arguments:
 * between the throw and the adapter's own frame there is a frame of a class that is neither the platform's, kotlinx's, nor the
 * protocol's generated code (an app's lambda). Decoding fails inside kotlinx.serialization and the generated protocol classes only.
 */
private fun thrownByTheAppsHandler(e: Throwable): Boolean {
  for (frame in e.stackTrace) {
    val c = frame.className
    if (c.endsWith("GuestProtocolAdapter")) return false
    val library = c.startsWith("kotlin.") || c.startsWith("kotlinx.") || c.startsWith("java.") || c.startsWith("jdk.") ||
      c.startsWith("sun.") || c.startsWith("androidx.") || c.contains("Protocol") || c.contains("Serializ")
    if (!library) return true
  }
  return false
}

private val ArgumentGuesses: List<JsonElement> = listOf(JsonPrimitive(true), JsonPrimitive(0), JsonPrimitive("keliver-test"))
private const val MAX_EVENT_ARGUMENTS = 4

/**
 * A guest with ONE kind on the stock core frame, driven by hand: the real guest Compose runtime and protocol (its changes
 * folded into a [GuestTree], nothing rendered), a retained container 2 as the host (so the kind is prepared, bound and
 * parked as on a device), a frame clock of its own, and time that is virtual (`advanceTimeBy` runs a coroutine's `delay`s).
 *
 * The app's screens are [fixtures]'s `home` (a route that is not the kind's, drawn as nothing: the test is about the kind)
 * and the kind; the app's capabilities are wrapped around both by `fixtures.provide`.
 */
internal class KindGuest<R : Any, A : R>(
  private val scope: TestScope,
  private val kind: KeliverNavKind<R, A>,
  fixtures: KindFixtures<R, A>,
  val log: KindCallLog,
) {
  private val clock = BroadcastFrameClock()
  private val job = Job()

  /** What the guest scope's handler (the one `StandardAppLifecycle` has) was told: an effect that threw, a capability that failed. */
  val uncaught = mutableListOf<Throwable>()
  private val handler = CoroutineExceptionHandler { _, e -> uncaught += e }
  private val guestScope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + clock + job + handler)

  /** The application's scope (a [KindEnvironment]'s): its own supervisor, so one job failing does not end the others. */
  private val appJob = SupervisorJob()
  private val appScope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + appJob + handler)

  /** The coroutines running in the app's scope now. */
  val appJobsAlive: Int get() = appJob.children.count { it.isActive }

  /**
   * The coroutines running under the guest's own scope now, the composition's included (so compare two counts of the same guest,
   * never one to a constant): a collector the visit started in a scope that the guest's composition keeps (one the app gave the
   * kind through its `provide`, say) is in it and outlives the park.
   */
  val guestJobsAlive: Int get() = activeDescendants(job)

  private fun activeDescendants(j: Job): Int = j.children.sumOf { (if (it.isActive) 1 else 0) + activeDescendants(it) }

  /** The routes of the stack now, bottom first. */
  val stack: List<R> get() = nav.backstack

  /** Puts the stack back to [routes] (after an event moved it), as the app would by navigating. */
  fun restoreStack(routes: List<R>) {
    if (nav.backstack == routes) return
    // Popping what was pushed keeps the kind's entry as it is; replacing the stack is for a click that went somewhere else.
    while (nav.backstack.size > routes.size && nav.backstack.take(routes.size) == routes) nav.pop()
    if (nav.backstack != routes) nav.replaceStack(routes)
    settle()
  }

  /**
   * Sends [event] with no arguments, then runs frames. [FireResult.NotAnEvent] if the property is a plain boolean,
   * [FireResult.NeedsArguments] if the event takes arguments the harness cannot make up.
   */
  fun fire(event: NodeEvent): FireResult {
    val before = log.calls.size
    // The arguments are made up from the event's type, which only the guest's own decoding knows: it reads the arguments in order,
    // so a missing one is an IndexOutOfBounds (add a slot), and a slot of the wrong type is a SerializationException (try the next
    // type). The first value that decodes is the one fired. Nothing is invoked until every argument decodes.
    val args = event.fixedArgs.toMutableList()
    val tried = mutableListOf<Int>().also { repeat(args.size) { _ -> it += 0 } }
    while (true) {
      try {
        adapter.sendEvent(Event(Id(event.id), EventTag(event.tag), args.toList()))
        break
      } catch (e: SerializationException) {
        // The decoding worked and the app's own handler threw (a SerializationException it raised itself): that is its exception,
        // not a wrong guess of an argument's type.
        if (thrownByTheAppsHandler(e)) return FireResult.Done(emptyList(), nav.backstack.toString(), "threw $e", args.toList())
        // Only a slot the search added (one past the fixed arguments) is retried with another type.
        val slot = args.lastIndex
        if (slot < event.fixedArgs.size || tried[slot] + 1 >= ArgumentGuesses.size) return FireResult.NeedsArguments
        tried[slot]++
        args[slot] = ArgumentGuesses[tried[slot]]
      } catch (e: IndexOutOfBoundsException) {
        if (thrownByTheAppsHandler(e)) return FireResult.Done(emptyList(), nav.backstack.toString(), "threw $e", args.toList())
        if (args.size >= MAX_EVENT_ARGUMENTS) return FireResult.NeedsArguments
        args += ArgumentGuesses[0]
        tried += 0
      } catch (e: IllegalArgumentException) {
        if (e.message.orEmpty().startsWith("Unknown event tag")) return FireResult.NotAnEvent
        return FireResult.Done(emptyList(), nav.backstack.toString(), "threw $e", args.toList())
      } catch (e: Throwable) {
        return FireResult.Done(emptyList(), nav.backstack.toString(), "threw $e", args.toList())
      }
    }
    runFor(3, 100)
    return FireResult.Done(log.calls.drop(before).map { it.toString() }, nav.backstack.toString(), null, args.toList())
  }

  /** The virtual time at which this guest began: its frame clock counts from there, so that two guests are at the same phase at the same age. */
  private val startMillis = scope.testScheduler.currentTime

  private val adapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  private val composition = ProtocolRedwoodComposition(
    scope = guestScope,
    guestAdapter = adapter,
    widgetVersion = UInt.MAX_VALUE,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
        override fun cancel() = Unit
      }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )
  private val folder = TreeFolder()
  private lateinit var nav: KeliverNavController<R>
  private var prepareComposed = androidx.compose.runtime.mutableStateOf(false)

  /** Every batch of changes the guest sent, in order. */
  val batches = mutableListOf<List<Change>>()

  init {
    composition.setContent {
      nav = rememberKeliverNavController(fixtures.home)
      CompositionLocalProvider(
        LocalHostFeatures provides setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
      ) {
        fixtures.provide(KindEnvironment(log, appScope, nav)) {
          // A route that is not the kind's draws nothing: the kind's routes never reach this lambda (the host emits their entry).
          val screen: @Composable (R) -> Unit = { }
          KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind), screen)
          if (prepareComposed.value) KeliverNavPrepare(nav, kind)
        }
      }
    }
    settle()
  }

  /** One guest frame, and the batch it produced folded into the tree. */
  fun frame() {
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    // The frame clock IS virtual time (never the real clock, never a count of frames): an animation written against it is at the
    // same phase in two guests of the same age. A frame sent with no time passed repeats the time of the one before.
    clock.sendFrame((scope.testScheduler.currentTime - startMillis) * 1_000_000L)
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    val changes = adapter.takeChanges()
    if (changes.isNotEmpty()) {
      batches += changes
      folder.apply(changes)
    }
  }

  fun settle(frames: Int = 12) {
    repeat(frames) { frame() }
  }

  /** [frames] frames, each after [stepMillis] of virtual time: a `delay` loop that outlives its visit shows itself. */
  fun runFor(frames: Int, stepMillis: Long) {
    repeat(frames) {
      scope.testScheduler.advanceTimeBy(stepMillis)
      frame()
    }
  }

  /** `KeliverNavPrepare` is composed (the list screen, its data there). */
  fun prepare() {
    prepareComposed.value = true
    settle()
  }

  /** The tap on [route]: the controller navigates, the guest runs frames. */
  fun bind(route: R) {
    nav.navigate(route)
    settle()
  }

  /** Back. */
  fun pop() {
    check(nav.pop()) { "nothing to pop" }
    settle()
  }

  val tree: GuestTree get() = folder.snapshot()

  fun close() {
    composition.cancel()
    guestScope.cancel()
    appScope.cancel()
    job.cancel()
  }
}
