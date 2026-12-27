/*
 * Copyright (C) 2022 Square, Inc.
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

import app.cash.zipline.EventListener as ZiplineEventListener
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.ProtocolMismatchHandler

internal interface EventPublisher {
  val ziplineEventListener: ZiplineEventListener

  val widgetProtocolMismatchHandler: ProtocolMismatchHandler

  fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag)

  fun onUnknownEventNode(id: Id, tag: EventTag)

  fun onUncaughtException(exception: Throwable)

  /** What [exception] is told as: another one if a limit ended the guest, null if it only follows from a failure that was told. */
  fun failureToTell(exception: Throwable): Throwable? = exception

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /** A call into the guest failed with [exception], and its caller goes on without the answer. On the Zipline dispatcher. */
  fun failureCaught(exception: Throwable) {}

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /** The guest's engine may not be closed: see [GuestGuard.engineIsLost]. */
  val engineIsLost: Boolean get() = false

  /** The session starts: [tell] gets what fails outside of a call into the guest from now on. Throws what failed so before. */
  fun onSessionStart(tell: (Throwable) -> Unit) {}

  /** What this code session runs, once its manifest has loaded: what a saved state is matched against. */
  @KeliverGuestStateApi
  val guestBundle: GuestBundle? get() = null

  fun guestStateNotRestored(reason: String) {}

  fun guestStateNotSaved(reason: String) {}

  fun close()
}
