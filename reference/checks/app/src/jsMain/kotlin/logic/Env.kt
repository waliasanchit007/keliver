package checks.logic

import kotlin.time.TimeSource

/**
 * What the screens need from the device, behind interfaces: the device wires them (device/Main.kt, the host's HostHttp and the
 * screen's close), the JVM test passes fakes. Ordinary Compose has no capability for either, so an app author writes these.
 */
interface Web {
  suspend fun send(method: String, path: String, query: Map<String, String> = emptyMap(), body: String? = null): WebResponse
}

class WebResponse(val status: Int, val body: String, val headers: Map<String, String> = emptyMap()) {
  fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

class ChecksEnv(
  val web: Web,
  /**
   * Closes the whole Keliver screen (on Android: the activity; on iOS: back to the chooser). Null when the screen was
   * opened without a route: the host then gives the guest nothing to close itself with (the Close check says so).
   */
  val closeScreen: (() -> Unit)?,
  /** Blocks the guest for this long: the "Slow" switch. The test passes a fake that records instead. */
  val stall: (Long) -> Unit = ::busyWait,
)

/** How long the "Slow" switch blocks the guest. */
const val SLOW_MILLIS = 300L

/** Keeps the thread busy, as slow app code in an event handler would (a `delay` would not block anything). */
fun busyWait(millis: Long) {
  val start = TimeSource.Monotonic.markNow()
  while (start.elapsedNow().inWholeMilliseconds < millis) {
    // spin
  }
}
