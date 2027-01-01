/*
 * Copyright (C) 2027 Keliver contributors.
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

import app.cash.zipline.ZiplineApiMismatchException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Asks the running guest for the files of its bundle ([AppLifecycle.bundledFile], docs/COMPOSE_GENERATOR_DESIGN.md §61). One per
 * app, kept across code loads: a file is named by its sha256, so it is the same file in whichever code has it.
 */
internal class GuestFiles {
  /** A started guest. Compared by identity. */
  private class Guest(val session: CodeSession<*>, val lifecycle: AppLifecycle)

  private class Answer(val file: String?)

  private val guest = MutableStateFlow<Guest?>(null)

  /** On the Zipline thread, once [lifecycle] has started. */
  fun started(session: CodeSession<*>, lifecycle: AppLifecycle) {
    guest.value = Guest(session, lifecycle)
  }

  /** On the Zipline thread, before the guest is closed. */
  fun stopped(session: CodeSession<*>) {
    val current = guest.value
    if (current?.session === session) guest.compareAndSet(current, null)
  }

  /**
   * Waits for a guest when none runs, and asks the next one when it ends before it answered. Null when the guest has no such file,
   * or is older than the question. A guest that fails here has failed as in any other call.
   */
  suspend fun read(sha256: String): String? {
    var ended: Guest? = null
    while (true) {
      val asked = guest.first { it != null && it !== ended }!!
      ask(asked, sha256)?.let { return it.file }
      ended = asked
    }
  }

  /** Null when [asked] ended first. */
  private suspend fun ask(asked: Guest, sha256: String): Answer? {
    val answer = CompletableDeferred<Answer?>()
    val session = asked.session
    session.scope.launch(session.dispatchers.zipline) {
      val file = try {
        asked.lifecycle.bundledFile(sha256)
      } catch (_: ZiplineApiMismatchException) {
        null
      }
      answer.complete(Answer(file))
    }.invokeOnCompletion { answer.complete(null) }
    return answer.await()
  }
}
