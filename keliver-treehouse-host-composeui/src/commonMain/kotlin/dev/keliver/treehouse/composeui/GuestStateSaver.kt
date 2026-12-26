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
@file:OptIn(KeliverGuestStateApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keliver.treehouse.GuestBundle
import dev.keliver.treehouse.GuestStateKeeper
import dev.keliver.treehouse.KeliverGuestStateApi
import dev.keliver.treehouse.RunningGuest
import dev.keliver.treehouse.StateSnapshot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8

/**
 * Whom and what a [TreehouseContent]'s saved state belongs to besides its release.
 *
 * [values]: the host's names and values, such as `session` (the person signed in) and `route`. The state goes to a guest only when every
 * value is what it was at the save. Only a hash of each is saved. A name says in a debug host's log what differed; it holds no `=` and no
 * line break.
 *
 * [personChanges]: how many times in this process a person who WAS signed in has been replaced, by another one or by nobody. A guest that
 * runs through such a change may hold both people's data (the back stack, what was typed), so nothing of it is saved from then on, until a
 * guest starts again. A sign-in by a person known to be signed out is not such a change: what was done before it is the same person's. The
 * first word of who is signed in is one if a guest runs already: whoever was signed in until then, the host did not know it.
 */
public class GuestStateOwner(
  public val values: Map<String, String?>,
  public val personChanges: Int = 0,
)

/**
 * The [GuestStateOwner] of each [TreehouseContent] below. Asked on the main thread when a guest starts and when its state is saved; the
 * two parts of one answer must be of one moment. Nobody by default: a host with sign-in provides it, so that nobody gets the screens of
 * the person who used the app before (the host templates do, from `session(id)`).
 */
public val LocalGuestStateOwner: ProvidableCompositionLocal<() -> GuestStateOwner> = staticCompositionLocalOf { { GuestStateOwner(emptyMap()) } }

/**
 * Which content of an activity a [TreehouseContent] below is, so that each finds its own state after a process death when the app does not
 * compose them in the order it did. It must be the same in the next process, and is read once. Null, the default: by their order. The host
 * templates provide one from the place of each `KeliverScreen` in the app's own composition.
 */
public val LocalGuestStateKey: ProvidableCompositionLocal<String?> = staticCompositionLocalOf { null }

/**
 * Whether the platform brought this screen back (a rotation, a process death) rather than opened it: what it saved is restored, so its
 * first frame is not the one a launch shows. For a host that draws or records a cached first frame.
 */
@Composable
public fun rememberBroughtBack(): Boolean {
  val registry = LocalSaveableStateRegistry.current ?: return false
  val broughtBack = remember(registry) { registry.consumeRestored(BROUGHT_BACK_KEY) != null }
  DisposableEffect(registry) {
    val entry = registry.registerProvider(BROUGHT_BACK_KEY) { true }
    onDispose { entry.unregister() }
  }
  return broughtBack
}

/**
 * The [GuestStateSaver] of one [TreehouseContent], in the platform's own saved state ([LocalSaveableStateRegistry]: on Android the
 * activity's, which survives a rotation and a process death and goes when the person swipes the app away).
 *
 * [shown] false (content composed hidden beneath the one on show) neither takes nor saves anything: the saved state is the shown one's.
 */
@Composable
internal fun rememberGuestStateSaver(shown: Boolean): GuestStateSaver {
  val registry = LocalSaveableStateRegistry.current
  val owner = LocalGuestStateOwner.current
  val saves = LocalGuestSaves.current
  // Not `rememberSaveable`'s key: that one hashes every `key(…)` around the content, and a host's `key(app)` hashes by identity, so after a
  // process death it would find nothing. Contents with one key are told apart by their order, as Compose does.
  val stateKey = LocalGuestStateKey.current
  val key = remember(registry) { if (stateKey == null) GUEST_STATE_KEY else "$GUEST_STATE_KEY/$stateKey" }
  val saver = remember(registry) {
    GuestStateSaver(if (shown) registry?.consumeRestored(key) as? ByteArray else null, owner, saves, registry)
  }
  SideEffect { saver.owner = owner }
  if (registry != null && shown) {
    DisposableEffect(registry, saver) {
      val entry = registry.registerProvider(key) { saver.save() }
      saves.add(saver)
      onDispose {
        entry.unregister()
        saves.remove(saver)
        saver.showingAgain() // An answer it still waits for is nobody's any more.
      }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, saver) {
      val observer = LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_PAUSE -> saver.pausing()
          Lifecycle.Event.ON_STOP -> saver.stopping()
          Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> saver.showingAgain()
          else -> Unit
        }
      }
      lifecycle.addObserver(observer)
      onDispose { lifecycle.removeObserver(observer) }
    }
  }
  return saver
}

/**
 * Keeps one content's guest's state as bytes the platform saves: a header that says what it belongs to, then the guest's own text. Main
 * thread only.
 *
 * The guest is asked as its screen pauses, which waits for nothing, and once more as it stops. [save], which the platform calls right
 * after, waits only for what is still missing ([GuestSaves.ANSWER_LIMIT], for all contents together). For a guest that does not answer in
 * time its answer from the pause is saved if there is one: as old as the pause that led to this save, never from an earlier showing.
 *
 * [restored]: what the platform gave back. It is given to the first guest that starts, and to no later one: a guest that starts again (a
 * crash, a newer bundle) starts clean, so a state that crashes its guest cannot crash the next one too.
 */
internal class GuestStateSaver(
  restored: ByteArray?,
  var owner: () -> GuestStateOwner,
  private val saves: GuestSaves,
  /** The contents of one registry are saved in one go. */
  private val registry: SaveableStateRegistry? = null,
) : GuestStateKeeper {
  /** What the platform gave back, until a guest has taken it. */
  private var pending: ByteArray? = restored
  private var guest: RunningGuest? = null
  private var guestStartedAt: TimeMark = saves.time.markNow()

  /** [GuestStateOwner.personChanges] when [guest] started. */
  private var startedAfterChanges: Int = 0

  /** The question that is open or whose answer nobody has used, and the answer from the pause once the guest has been asked again. */
  private var asked: Deferred<StateSnapshot?>? = null
  private var pauseAnswer: StateSnapshot? = null

  /** Stopped, and not started again: the platform may save at any moment. */
  private var stopped = false
  private var settled: Settled? = null

  private class Settled(val bytes: ByteArray?)

  override fun guestStarting(guest: RunningGuest): StateSnapshot? {
    if (this.guest?.started == true) pending = null
    forgetAnswers()
    this.guest = guest
    guestStartedAt = saves.time.markNow()
    val owner = owner()
    startedAfterChanges = owner.personChanges
    val bytes = pending ?: return null
    return when (val read = readGuestState(bytes, guest.bundle, owner.values)) {
      is GuestStateRead.Restore -> StateSnapshot(read.text)

      is GuestStateRead.Refused -> {
        pending = null
        guest.stateNotRestored(read.reason)
        null
      }
    }
  }

  override fun guestStopped(guest: RunningGuest) {
    if (this.guest !== guest) return // A newer bundle's guest has started in its place.
    forgetAnswers()
    this.guest = null
    pending = null
  }

  fun pausing() {
    forgetAnswers()
    ask()
  }

  fun stopping() {
    stopped = true
    val answer = asked
    if (answer?.isCompleted == true) {
      // Asked again: the person can have used the screen while it was paused (two windows side by side).
      pauseAnswer = if (answer.isCancelled) null else runBlocking { answer.await() }
      asked = null
    }
    ask()
  }

  /** On show again, or gone for good: an answer from before is not this showing's. */
  fun showingAgain() {
    stopped = false
    forgetAnswers()
  }

  private fun forgetAnswers() {
    asked?.cancel()
    asked = null
    pauseAnswer = null
    settled = null
  }

  /** What the platform is to save now, or null for nothing. */
  fun save(): ByteArray? {
    if (settled == null) saves.settle(this)
    val bytes = settled?.bytes
    if (!stopped) settled = null // Still on show (a host's own tab goes away, for one): the next save asks again.
    return bytes
  }

  val isSettled: Boolean get() = settled != null
  val settledSize: Int get() = settled?.bytes?.size ?: 0

  fun savesWith(other: GuestStateSaver): Boolean = (stopped && other.stopped) || (registry != null && registry === other.registry)

  /** Asks the guest unless it has been asked. Waits for nothing. */
  fun ask() {
    val guest = guest ?: return
    if (asked != null || !guest.started || guest.bundle == null || owner().personChanges != startedAfterChanges) return
    asked = guest.requestSnapshot()
  }

  /** Decides what [save] returns. [waitFor] returns whether the job ended in time. */
  fun settle(waitFor: (Job) -> Boolean) {
    settled = Settled(answer(waitFor))
  }

  fun dropSettled(reason: String) {
    settled = Settled(null)
    guest?.stateNotSaved(reason)
  }

  private fun answer(waitFor: (Job) -> Boolean): ByteArray? {
    val guest = guest ?: return pending
    if (!guest.started) {
      // It composes for the first time, so nobody has touched what it was given. But that may be what keeps it busy: saved again, it would do
      // so at every start of the app.
      if (pending == null || guestStartedAt.elapsedNow() <= FIRST_COMPOSITION_LIMIT) return pending
      guest.stateNotSaved("the guest had not ended its first composition after $FIRST_COMPOSITION_LIMIT with the state it was given")
      return null
    }
    val asked = asked
    val fromPause = pauseAnswer
    this.asked = null
    pauseAnswer = null
    val owner = owner()
    if (owner.personChanges != startedAfterChanges) {
      asked?.cancel()
      pending = null
      guest.stateNotSaved(PERSON_REPLACED)
      return null
    }
    val bundle = guest.bundle ?: return null.also { guest.stateNotSaved("the guest's code was not loaded from a manifest") }
    if (asked == null) return pending // Its first composition ended between the question and this line: nobody has touched it.
    pending = null
    val snapshot = try {
      if (waitFor(asked)) {
        runBlocking { asked.await() } ?: return null
      } else {
        asked.cancel() // An answer that comes later is of no use to this save, and too old for the next one.
        val late = "the guest did not answer within ${GuestSaves.ANSWER_LIMIT.inWholeMilliseconds} ms: it was busy"
        guest.stateNotSaved(if (fromPause == null) late else "$late; what it held as the app paused is saved instead")
        fromPause ?: return null
      }
    } catch (_: CancellationException) {
      return null // It is being unloaded.
    } catch (failure: Exception) {
      // Its message may quote what the guest saved.
      guest.stateNotSaved("the guest could not say what it holds (${failure::class.simpleName}); a guest built before Keliver 0.5.0 cannot")
      return null
    }
    if (snapshot.notSaved.isNotEmpty()) {
      guest.stateNotSaved("no value of these types was saved, for want of a Saver: ${snapshot.notSaved.joinToString()}")
    }
    val text = snapshot.content.encodeToByteArray()
    if (text.size > SIZE_LIMIT_BYTES) {
      guest.stateNotSaved("it is ${text.size} bytes, over the limit of $SIZE_LIMIT_BYTES: save what finds a thing again (an id), not the thing")
      return null
    }
    return writeGuestStateHeader(bundle, owner.values) + text
  }

  companion object {
    /** The most one content may save: half of what all of them may ([GuestSaves.ALL_CONTENTS_LIMIT_BYTES]). Google's advice is about 50 KB. */
    const val SIZE_LIMIT_BYTES: Int = 128 * 1024

    /** Longer than a healthy guest's first composition on a slow phone, and far below the 10 s after which a busy guest is ended. */
    val FIRST_COMPOSITION_LIMIT: Duration = 2.seconds
  }
}

internal sealed interface GuestStateRead {
  class Restore(val text: String) : GuestStateRead

  /** [reason] is for a developer: no saved value, and no owner's value either. */
  class Refused(val reason: String) : GuestStateRead
}

/** The format's version: its first line. A later host that changes the header changes it, and this one then starts clean and says so. */
private const val FORMAT = "keliver-state 1"

internal fun writeGuestStateHeader(bundle: GuestBundle, owner: Map<String, String?>): ByteArray = buildString {
  append(FORMAT).append('\n')
  append(bundle.sequenceLine()).append('\n')
  append(bundle.digest).append('\n')
  append(owner.ownerLine()).append('\n')
}.encodeToByteArray()

internal fun readGuestState(bytes: ByteArray, bundle: GuestBundle?, owner: Map<String, String?>): GuestStateRead {
  // The guest's text is the rest, whatever is in it.
  val parts = bytes.decodeToString().split("\n", limit = 5)
  if (parts[0] != FORMAT || parts.size != 5) return GuestStateRead.Refused("it was saved in another format, by another version of the app")
  if (bundle == null) return GuestStateRead.Refused("the guest's code was not loaded from a manifest")
  val (_, sequence, digest, savedOwner, text) = parts
  if (sequence != bundle.sequenceLine()) {
    return GuestStateRead.Refused("it was saved by the bundle with sequence $sequence, and this one's is ${bundle.sequenceLine()}")
  }
  if (digest != bundle.digest) return GuestStateRead.Refused("it was saved by another build with the same sequence ($sequence)")
  val now = owner.ownerLine()
  if (savedOwner != now) {
    val differing = (savedOwner.split(' ').toSet() - now.split(' ').toSet()) + (now.split(' ').toSet() - savedOwner.split(' ').toSet())
    val names = differing.map { it.substringBefore('=') }.filter { it.isNotEmpty() }.distinct().sorted()
    return GuestStateRead.Refused("it belongs to another ${names.joinToString(" and another ")}")
  }
  return GuestStateRead.Restore(text)
}

private fun GuestBundle.sequenceLine(): String = sequence?.replace('\n', ' ') ?: "none"

private fun Map<String, String?>.ownerLine(): String = entries
  .sortedBy { it.key }
  .joinToString(" ") { (name, value) -> "$name=${value?.encodeUtf8()?.sha256()?.hex() ?: "none"}" }

private const val PERSON_REPLACED =
  "the person signed in was replaced while this guest ran, or first named to the host then, so it may hold another person's data; the next " +
    "guest to start saves again"

private const val GUEST_STATE_KEY = "dev.keliver.guestState"
private const val BROUGHT_BACK_KEY = "dev.keliver.broughtBack"
