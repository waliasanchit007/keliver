/*
 * What this host does for a REVEAL (NF5 B4f, docs/nf5-b4/DESIGN.md 4f): a tap on a row an app marked `revealsPrepared(kind)` shows
 * that kind's prepared screen at once, before the guest has run the tap. HostFeatures.kt declares `keliver.nav.reveal@1` because
 * this host does all of it: the container draws and takes input for it (Keliver's core composeui library, nothing here), the
 * platform file gives it a back (Android: the activity's back dispatcher, KeliverPlatformReveal.kt; iOS has none: the shell's own
 * back button is the back and VoiceOver's escape reaches it) and tells a screen reader the screen changed once the bound screen
 * is drawn (iOS `.screenChanged`; Android's pane title does it), and this file counts what happened. Nothing reveals unless the
 * app marks a row. The Android and iOS hosts ship the same file.
 */
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.core.composeui.ProvideRevealReports

/**
 * What the reveal did, counted since the process started: one counter per `name(kind, detail)`, and the tap-to-live times of the
 * reveals that went live. Main thread only (the container reports from the frame). A report costs its key (one short string),
 * one map lookup and one increment, and in a release build nothing else: the timing mark a debug or benchmark build also writes
 * (`KeliverTiming.mark`) has its text built only where marks exist ([PLATFORM_REVEAL_MARKS] is a constant).
 *
 * Read [line] for the one text line of everything counted (the device rows read it; an app may show it in a debug screen):
 * `reveal: live=2 (ms 38 52) declined[profile:noNavigation]=1 skipped[profile:notPrepared]=3 timeout=0 cancelTimeout=0`.
 *
 * It also counts what became of every entry the container keeps (NF5 B2, gate B-9), kind or none: `nav.parked` and `nav.disposed`
 * (`detail` `removedShown`, `dropped` or `popped`; an entry of no kind is `-`), appended once one was reported:
 * ` parked=3 disposed=2 removedShown=1 parked[item]=3 disposed[item:removedShown]=1 disposed[-:popped]=1`. `removedShown` is what the
 * container saw (the wire carries no dispose reason, so it cannot say the park check failed): see `EntryLifeReports.kt` in
 * keliver-compose-core-composeui. The exact `leaked` is the guest listener's.
 *
 * In a Debug build (where [PLATFORM_MEASURES_SHIFT] is true; not a benchmark build, whose frames the NF5 readings are taken from) the
 * container also measures the layout shift of each reveal that went live (NF5 B2, I4b, gate B-8: the largest move, in dp, of a node of
 * the shell between the reveal's frame and the data's), and the line carries ` shiftProbe=on` and, per live reveal, ` shift=2 (dp 0.0
 * 0.5) maxdp=0.5`. Any other build measures nothing and the line has neither.
 */
internal object KeliverRevealCounts {
  private val counts = LinkedHashMap<String, Int>()
  private val liveMillis = ArrayList<Long>()
  private val shiftDp = ArrayList<Double>()

  /** The `nav.` counts from the container: `nav.revealDeclined`, `nav.revealSkipped`, `nav.revealTimeout`, `nav.cancelTimeout`, `nav.revealLive`, `nav.layoutShift`, `nav.parked`, `nav.disposed`. */
  fun record(name: String, kind: String, detail: String?) {
    if (name == "nav.revealLive") {
      detail?.toLongOrNull()?.let { if (liveMillis.size < MAX_TIMES) liveMillis += it }
    }
    if (name == "nav.layoutShift") {
      detail?.toDoubleOrNull()?.let { if (shiftDp.size < MAX_TIMES) shiftDp += it }
    }
    // An entry of no kind (a screen that declares none) is counted under "-".
    val shownKind = kind.ifEmpty { "-" }
    val key = if (detail == null || name == "nav.revealLive" || name == "nav.layoutShift") "$name[$shownKind]" else "$name[$shownKind:$detail]"
    counts[key] = (counts[key] ?: 0) + 1
    // The mark's text is built only where marks exist (a debug or benchmark build; null here in a release build).
    mark?.invoke(name, kind, detail)
  }

  /**
   * Where each report's timing mark goes: the platform's `KeliverTiming.mark` in a build that has marks, null in a release build
   * (nothing is built or called there: [PLATFORM_REVEAL_MARKS] is a constant); a unit test replaces it.
   */
  internal var mark: ((name: String, kind: String, detail: String?) -> Unit)? = if (PLATFORM_REVEAL_MARKS) ::platformRevealMark else null

  /** How often [name] happened, over every kind and detail. */
  fun count(name: String): Int = counts.entries.filter { it.key.startsWith("$name[") }.sumOf { it.value }

  /** Whether anything was reported since the process started (or the last [reset]). */
  fun anyReported(): Boolean = counts.isNotEmpty()

  /** The tap-to-live time of each reveal that went live, in milliseconds, oldest first (at most [MAX_TIMES]). */
  fun liveTimes(): List<Long> = liveMillis.toList()

  /** One line, stable order: the five names, then each kind and reason that happened. */
  fun line(): String = buildString {
    append("reveal: live=").append(count("nav.revealLive"))
    append(" (ms")
    for (t in liveMillis) append(' ').append(t)
    append(')')
    append(" timeout=").append(count("nav.revealTimeout"))
    append(" cancelTimeout=").append(count("nav.cancelTimeout"))
    // The host measures the shell's moves (a Debug build): a live reveal with no `shift=` below is then a fault, not "not measured".
    if (PLATFORM_MEASURES_SHIFT) append(" shiftProbe=on")
    // NF5 B2 (I4b, B-8): the layout shift of each reveal that went live, in dp, where the host measures (a Debug or benchmark build).
    if (shiftDp.isNotEmpty()) {
      append(" shift=").append(shiftDp.size).append(" (dp")
      for (d in shiftDp) append(' ').append(d)
      append(") maxdp=").append(shiftDp.max())
    }
    // NF5 B2 (B-9): what became of the entries the container keeps, over every kind and the screens of none. Only once one was
    // reported, so a host that never navigates writes the line it always did.
    val parked = count("nav.parked")
    val disposed = count("nav.disposed")
    if (parked + disposed > 0) {
      // `removedShown`: what the host SAW (a kind's entry removed while shown). Not "leaked": the wire has no dispose reason, and a
      // replaceAll reads the same. B-9 reads the guest listener's exact `leaked` (n_leaked), never this.
      append(" parked=").append(parked).append(" disposed=").append(disposed).append(" removedShown=").append(countDetail("nav.disposed", "removedShown"))
    }
    for ((key, n) in counts) {
      if (key.startsWith("nav.revealDeclined") || key.startsWith("nav.revealSkipped")) append(' ').append(key.removePrefix("nav.reveal").replaceFirstChar { it.lowercase() }).append('=').append(n)
    }
    for ((key, n) in counts) {
      if (key.startsWith("nav.parked") || key.startsWith("nav.disposed")) append(' ').append(key.removePrefix("nav.")).append('=').append(n)
    }
  }

  /** How often [name] was reported with [detail], over every kind. */
  fun countDetail(name: String, detail: String): Int =
    counts.entries.filter { it.key.startsWith("$name[") && it.key.endsWith(":$detail]") }.sumOf { it.value }

  /**
   * Writes [line] through [write] when something was reported and it differs from what was written last: the app's going to the
   * background reaches here from the lifecycle's `ON_STOP` and, on iOS, from UIKit's own notification too ([PlatformAppBackground]),
   * and one background is one line, not two.
   */
  fun logSummary(signal: String, write: (String) -> Unit) {
    if (!anyReported()) return
    val now = line()
    if (now == lastLogged) return
    lastLogged = now
    // The line names the signal that wrote it (`via=UIKit` or `via=ON_STOP`): a device run shows which one the host hears.
    write("$now via=$signal")
  }

  private var lastLogged: String? = null

  /** Forgets everything (a test, or a debug screen's reset). */
  fun reset() {
    counts.clear()
    liveMillis.clear()
    shiftDp.clear()
    lastLogged = null
  }

  private const val MAX_TIMES = 64
}

/** The timing mark of one report, `reveal.<name>_<kind>_<detail>` made tidy (and `.ms<detail>` for a live one): built only where marks exist. */
internal fun revealMarkName(name: String, kind: String, detail: String?): String {
  val key = if (detail == null || name == "nav.revealLive") "$name[$kind]" else "$name[$kind:$detail]"
  val tidy = key.map { if (it.isLetterOrDigit() || it == '.' || it == '-') it else '_' }.joinToString("")
  return "reveal.$tidy${if (name == "nav.revealLive") ".ms${detail ?: ""}" else ""}"
}

/**
 * The reveal's host half around the guest's content: the container's reports go to [KeliverRevealCounts], the platform's back is
 * given to the container ([backEnabled] false for content composed hidden beneath the one on show, which takes no back) and a
 * live reveal tells the screen reader once its bound screen is drawn (iOS). Declared in HostFeatures.kt as `keliver.nav.reveal@1`.
 */
@Composable
internal fun KeliverRevealHost(backEnabled: Boolean, content: @Composable () -> Unit) {
  // The counts leave the process in ONE line, when the app goes to the background (and only if a reveal was ever reported): a
  // device row reads it from the log; a release build logs nothing else of the reveal.
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  // A host that measures says so once, as a mark, so that a kit reading the marks alone (no summary line) can tell "measured and
  // nothing reported" from "not measured" (NF5-K8).
  if (PLATFORM_MEASURES_SHIFT) remember { KeliverRevealCounts.mark?.invoke("nav.shiftProbe", "", "on") }
  DisposableEffect(lifecycle) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_STOP) KeliverRevealCounts.logSummary("ON_STOP", ::platformRevealLog)
    }
    lifecycle.addObserver(observer)
    onDispose { lifecycle.removeObserver(observer) }
  }
  // iOS: the same line from UIKit's own "entered the background" too, so it does not depend on which lifecycle the hosted view
  // controller reports (nothing on Android, whose activity lifecycle is the signal). The same line is not written twice.
  PlatformAppBackground(onBackground = { KeliverRevealCounts.logSummary("UIKit", ::platformRevealLog) })
  ProvideRevealReports(
    onReport = KeliverRevealCounts::record,
    afterBindDraw = { platformScreenChanged() },
    // I4b (B-8): a node-by-node check of the shell's moves puts a callback on every widget, so only in a Debug build (not benchmark:
    // the NF5 frame and Perfetto readings are taken on benchmark builds, and the probe would be in them).
    measureLayoutShift = PLATFORM_MEASURES_SHIFT,
  ) {
    PlatformRevealBack(backEnabled, content)
  }
}
