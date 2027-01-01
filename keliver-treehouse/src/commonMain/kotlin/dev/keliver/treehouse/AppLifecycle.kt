/*
 * Copyright (C) 2023 Square, Inc.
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

import app.cash.zipline.ZiplineService
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import kotlin.native.ObjCName
import kotlinx.serialization.Contextual

@ObjCName("AppLifecycle", exact = true)
public interface AppLifecycle : ZiplineService {
  /**
   * The Redwood version of the guest.
   * This may be used to alter the behavior to work around bugs discovered in the future, and to
   * ensure the serialized protocol remains compatible with what the guest expects.
   */
  public val guestProtocolVersion: RedwoodVersion

  public fun start(host: Host)

  public fun sendFrame(timeNanos: @Contextual Long)

  /**
   * One of the host's signals (NF5 B3b: `dev.keliver.compose.HostSignalCodes`: a touch is down or a fling runs, the system
   * warned about memory, the app is in front or in the background). **A host calls it only after the guest said it wants
   * signals** ([Host.hostSignalsWanted]) **and declared `keliver.hostSignals@1`**, so a guest built before it never receives
   * the call. It does not ask for a frame. Added in 0.5.0.
   */
  public fun hostSignal(code: Int) {}

  /**
   * The file of this guest's bundle whose sha256 is [sha256] (64 lower-case hex digits), in base64; null when the bundle has none
   * (docs/COMPOSE_GENERATOR_DESIGN.md §61). **A host calls it only for a hash the guest sent**, and the guest sends one only to a
   * host that declared `keliver.ownPictures@1`, so a guest built before it never receives the call. It says nothing about what the
   * file is: the host checks the bytes against the hash, and then as what it wants to use them for. Added in 0.5.1.
   */
  public fun bundledFile(sha256: String): String? = null

  /** Platform features to the guest application. */
  public interface Host : ZiplineService {
    /**
     * The Redwood version of the host.
     * This may be used to alter the behavior to work around bugs discovered in the future, and to
     * ensure the serialized protocol remains compatible with what the host expects.
     */
    public val hostProtocolVersion: RedwoodVersion

    /**
     * The optional features this host has, by name (its `TreehouseApp.Spec.hostFeatures`). Added in
     * 0.5.0: a guest asking an older host gets a `ZiplineApiMismatchException`, which it must read as
     * "no features".
     */
    public val hostFeatures: List<String>

    public fun requestFrame()

    /**
     * The guest wants the host's signals ([AppLifecycle.hostSignal]) while [wanted] is true, and none while it is false.
     * Sent when the first listener arrives and when the last one leaves; **a guest sends it only to a host that declared
     * `keliver.hostSignals@1`**. A host that gets it replays the current state (a finger down, the app in the background)
     * and then sends changes only. Added in 0.5.0: a host older than it fails the call with a `ZiplineApiMismatchException`,
     * which the guest reads as "no signals".
     */
    public fun hostSignalsWanted(wanted: Boolean) {}

    /** Notify the host that an event was unrecognized and will be ignored. */
    public fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag)

    /**
     * Notify the host that an event was received for a node that no longer exists.
     * That event will be ignored.
     */
    public fun onUnknownEventNode(id: Id, tag: EventTag)

    /** Handle an uncaught exception. The app is now in an undefined state and must be stopped. */
    public fun handleUncaughtException(exception: Throwable)
  }
}
