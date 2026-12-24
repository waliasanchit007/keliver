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
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.treehouse.GuestBundle
import dev.keliver.treehouse.GuestStateKeeper
import dev.keliver.treehouse.KeliverGuestStateApi
import dev.keliver.treehouse.RunningGuest
import dev.keliver.treehouse.StateSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
 * guest starts again. A first sign-in is not such a change: what was done before it is the same person's.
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
  // A fixed key, not `rememberSaveable`'s: that one hashes every `key(…)` around the content, and a host's `key(app)` hashes by identity,
  // so after a process death it would find nothing. Two contents on one screen are told apart by their order, as Compose does.
  val saver = remember(registry) {
    GuestStateSaver(if (shown) registry?.consumeRestored(GUEST_STATE_KEY) as? ByteArray else null, owner)
  }
  SideEffect { saver.owner = owner }
  if (registry != null && shown) {
    DisposableEffect(registry, saver) {
      val entry = registry.registerProvider(GUEST_STATE_KEY) { saver.save() }
      onDispose { entry.unregister() }
    }
  }
  return saver
}

/**
 * Keeps one content's guest's state as bytes the platform saves: a header that says what it belongs to, then the guest's own text. Main
 * thread only.
 *
 * [restored]: what the platform gave back. It is given to the first guest that starts, and to no later one: a guest that starts again (a
 * crash, a newer bundle) starts clean, so a state that crashes its guest cannot crash the next one too.
 */
internal class GuestStateSaver(
  restored: ByteArray?,
  var owner: () -> GuestStateOwner,
  /** Waits for a job at most that many milliseconds, and returns whether it ended; a test passes its own. */
  private val waitFor: (Job, Long) -> Boolean = ::blockFor,
) : GuestStateKeeper {
  /** What the platform gave back, until a guest has taken it. */
  private var pending: ByteArray? = restored
  private var guest: RunningGuest? = null

  /** [GuestStateOwner.personChanges] when [guest] started. */
  private var startedAfterChanges: Int = 0

  override fun guestStarting(guest: RunningGuest): StateSnapshot? {
    if (this.guest?.started == true) pending = null
    this.guest = guest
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
    this.guest = null
    pending = null
  }

  /** What the platform is to save now, or null for nothing. */
  fun save(): ByteArray? {
    val guest = guest ?: return pending
    // Its code is loading, or it composes for the first time: nobody has touched it, so what it was given is still what it is.
    if (!guest.started) return pending
    pending = null
    val owner = owner()
    if (owner.personChanges != startedAfterChanges) {
      guest.stateNotSaved(PERSON_REPLACED)
      return null
    }
    val bundle = guest.bundle ?: return null.also { guest.stateNotSaved("the guest's code was not loaded from a manifest") }
    val snapshot = try {
      val answer = guest.requestSnapshot()
      if (!waitFor(answer, ANSWER_LIMIT_MILLIS)) {
        answer.cancel()
        guest.stateNotSaved("the guest did not answer within $ANSWER_LIMIT_MILLIS ms: it was busy")
        return null
      }
      runBlocking { answer.await() } ?: return null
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
    /**
     * The most a content may save. Android passes the whole activity's saved state in one Binder transaction, whose buffer is 1 MB for
     * the whole process and half of that for a one-way call such as this one; past it the process crashes
     * (`TransactionTooLargeException`), and Google's advice is about 50 KB. An eighth of the buffer leaves room for the app's own native
     * screens and for a second content.
     */
    const val SIZE_LIMIT_BYTES: Int = 128 * 1024

    /**
     * The longest the main thread waits for the guest's answer, which takes a few milliseconds unless the guest is in the middle of
     * something long. Below 700 ms, from where Android counts a frame as frozen, and far below the 5 s of an ANR. The app is leaving the
     * screen as it waits.
     */
    const val ANSWER_LIMIT_MILLIS: Long = 500
  }
}

private fun blockFor(job: Job, millis: Long): Boolean = job.isCompleted || runBlocking { withTimeoutOrNull(millis) { job.join() } } != null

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
  "the person signed in was replaced while this guest ran, so it may hold the one before's data; the next guest to start saves again"

private const val GUEST_STATE_KEY ="dev.keliver.guestState"
private const val BROUGHT_BACK_KEY = "dev.keliver.broughtBack"
