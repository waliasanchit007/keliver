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
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Live device updates (adoption item 6): `GET /bundles/events` is a server-sent
 * event stream that says "a new bundle is in the store" — on connect, and after
 * every publish that stored one. A debug host that holds it open while a screen
 * is on show runs its ordinary update check on each event, so a publish reaches
 * an open app without a reopen.
 *
 * An event is only a nudge. It carries the newest bundle version and nothing a
 * host acts on directly: the host reads `bundles/index.json` and verifies the
 * manifest's signature as on any other update, so a forged or replayed event
 * can at most make it look again. The stream is read-only and lives under
 * `/bundles/`, like everything a device may be given.
 *
 * Every write happens on this class's own thread, never on the relay's request
 * thread: a phone that stops reading (its send buffer full) can delay events,
 * but never a publish or any other request.
 */
internal class BundleEvents(
  /** The newest bundle version in the store, or null when there is none. */
  private val newest: () -> Int?,
  heartbeatSeconds: Long = 15,
  /** At most this many devices listen at once; more are refused (503). */
  private val maxListeners: Int = 32,
  /** At most this many listeners may share one key (the device proxy's key is the remote IP). */
  private val maxPerKey: Int = Int.MAX_VALUE,
) {
  /**
   * A listening device: its stream, and how to close its connection (the exchange, not just the stream).
   * [ready] once its preamble and first event are written; until then a heartbeat or an
   * announcement queued before them passes it by, so its stream always starts with the preamble.
   * Only the writer thread reads or sets it.
   */
  private class Listener(val out: OutputStream, val key: String?, val close: () -> Unit) {
    var ready = false
  }

  private val listeners = CopyOnWriteArrayList<Listener>()

  private val writer = Executors.newSingleThreadScheduledExecutor { r ->
    Thread(r, "bundle-events").apply { isDaemon = true }
  }.also {
    // A comment every heartbeatSeconds: proxies and phones drop an idle
    // connection, and a write is how a listener that went away is noticed.
    it.scheduleAtFixedRate({ sendAll(": keep-alive\n\n") }, heartbeatSeconds, heartbeatSeconds, TimeUnit.SECONDS)
  }

  /** How many devices are listening now (the editor's devices chip shows it). */
  val listening: Int get() = listeners.size

  /** Whether one more device may listen (one more under [key], when given). */
  fun hasRoom(key: String? = null): Boolean =
    listeners.size < maxListeners && (key == null || listeners.count { it.key == key } < maxPerKey)

  /**
   * Adds [out] and sends it the store's newest version; [close] closes its connection when it goes away.
   * When there is no room after all ([hasRoom] and this are not one step) it runs [refused], or [close] when
   * none is given (the default closes [out]), and returns false; that runs outside the lock.
   */
  fun subscribe(
    out: OutputStream,
    key: String? = null,
    /** Runs instead of [close] when there is no room (an HTTP caller answers 503 here). */
    refused: (() -> Unit)? = null,
    /**
     * Runs once the listener is counted and before anything is written to [out]: an HTTP caller
     * sends its 200 here, so a 200 is only ever answered to a counted listener. If it throws, the
     * listener is dropped and false is returned.
     */
    start: () -> Unit = {},
    // Last, so the trailing-lambda call `subscribe(out) { ex.close() }` still means close.
    close: () -> Unit = { out.close() },
  ): Boolean {
    val listener = Listener(out, key, close)
    val admitted = synchronized(this) {
      (hasRoom(key)).also { if (it) listeners += listener } // counted at once, so hasRoom() holds the limit
    }
    if (!admitted) {
      // Outside the lock: the callback does socket I/O (an HTTP 503), which must not hold other subscribers up.
      runCatching { (refused ?: close)() }
      return false
    }
    try {
      start()
    } catch (t: Throwable) {
      drop(listener) // an Error from start() must not leak the slot either
      if (t !is Exception) throw t
      return false
    }
    try {
      writer.execute {
        if (send(listener, PREAMBLE + event(newest()))) listener.ready = true else drop(listener)
      }
    } catch (_: java.util.concurrent.RejectedExecutionException) {
      drop(listener) // the relay is shutting down
    }
    return true
  }

  /** Tells every listener the store changed; call after a bundle is completely stored. Returns at once. */
  fun announce() = writer.execute { sendAll(event(newest())) }

  /** Waits until every write asked for so far has been made (tests). */
  internal fun drain() = writer.submit {}.get(5, TimeUnit.SECONDS)

  fun close() {
    writer.shutdownNow()
    listeners.forEach { runCatching { it.close() } }
    listeners.clear()
  }

  private fun sendAll(text: String) {
    for (l in listeners) if (l.ready && !send(l, text)) drop(l)
  }

  private fun send(l: Listener, text: String): Boolean = try {
    l.out.write(text.toByteArray())
    l.out.flush()
    true
  } catch (_: Exception) {
    false // an IOException mostly; anything else must not end the scheduled heartbeat either
  }

  /**
   * Forgets [l] and closes its connection. Through the exchange: closing only
   * the stream of a broken connection throws before the connection is released,
   * and its file descriptor stayed open for the relay's lifetime.
   */
  private fun drop(l: Listener) {
    listeners -= l
    runCatching { l.close() }
  }

  internal companion object {
    /**
     * Sent once, before a connection's first event: an SSE comment of 2 KiB. Some HTTP
     * clients (Apple's URLSession among them) hold back the first bytes of a response to
     * sniff its type, so a short first event could sit unread; this fills that buffer.
     */
    val PREAMBLE: String = ":" + " ".repeat(2_048) + "\n\n"

    fun event(version: Int?): String = "event: bundle\ndata: {\"version\":${version ?: "null"}}\n\n"
  }
}
