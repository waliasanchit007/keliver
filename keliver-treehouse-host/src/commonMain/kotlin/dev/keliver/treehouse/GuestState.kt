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
package dev.keliver.treehouse

import app.cash.zipline.ZiplineManifest
import kotlinx.coroutines.Deferred
import okio.ByteString.Companion.encodeUtf8

/**
 * How `TreehouseContent` keeps a guest's saved state (`rememberSaveable`) in the platform's own. For a [TreehouseView] of Keliver's;
 * a host that uses `TreehouseContent` needs none of it, and it may change in any release.
 */
@RequiresOptIn("How a TreehouseView keeps its guest's saved state: Keliver's own, it may change in any release.")
@Retention(AnnotationRetention.BINARY)
public annotation class KeliverGuestStateApi

/** The code a guest runs: a saved state goes back only to the bundle that wrote it. */
@KeliverGuestStateApi
public class GuestBundle(
  /** The release's sequence (`keliver.sequence` in the manifest), or null for a bundle without one (a dev build). */
  public val sequence: String?,
  /** One hash over the bundle's modules, which tells two builds without a sequence apart. */
  public val digest: String,
)

/** Keeps the saved state of one [TreehouseView]'s guest. Called on [TreehouseDispatchers.ui]. */
@KeliverGuestStateApi
public interface GuestStateKeeper {
  /** The view's guest is about to start (again, after new code was loaded). Returns what it is to restore, or null to start clean. */
  public fun guestStarting(guest: RunningGuest): StateSnapshot?

  /** [guest] was unbound, replaced by newer code, or crashed: there is nothing to ask it any more. */
  public fun guestStopped(guest: RunningGuest)
}

/** The guest of one view, from [GuestStateKeeper.guestStarting] to [GuestStateKeeper.guestStopped]. */
@KeliverGuestStateApi
public interface RunningGuest {
  /** Null when the host did not load it from a manifest: its state is not kept. */
  public val bundle: GuestBundle?

  /** Whether it has composed for the first time, and so taken what it was to restore. Any thread may read it. */
  public val started: Boolean

  /** Asks the guest for its state, on its own thread. Fails when the guest cannot say (one built before Keliver 0.5.0). */
  public fun requestSnapshot(): Deferred<StateSnapshot?>

  /** Tells the app's [EventListener.guestStateNotSaved]. */
  public fun stateNotSaved(reason: String)

  /** Tells the app's [EventListener.guestStateNotRestored]. */
  public fun stateNotRestored(reason: String)
}

/** The bundle this manifest loads: its modules are in it by hash, so no two builds share a digest. */
@OptIn(KeliverGuestStateApi::class)
internal fun ZiplineManifest.guestBundle(): GuestBundle = GuestBundle(
  sequence = metadata["keliver.sequence"],
  digest = modules.entries
    .map { (id, module) -> "$id ${module.sha256.hex()}" }
    .sorted()
    .joinToString("\n")
    .encodeUtf8()
    .sha256()
    .hex(),
)
