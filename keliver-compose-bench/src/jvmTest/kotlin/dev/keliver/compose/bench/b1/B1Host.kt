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
package dev.keliver.compose.bench.b1

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory
import dev.keliver.compose.core.composeui.GeneratedWidget
import dev.keliver.compose.core.composeui.HostBackDispatcher
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.core.composeui.applyGenerated
import dev.keliver.compose.core.composeui.applyScoped
import dev.keliver.compose.core.widget.ExtraRetained
import dev.keliver.compose.core.widget.ExtraRetainedEntry
import dev.keliver.compose.core.widget.KeliverComposeCoreWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.nf5.b1.B1Wire
import dev.keliver.nf5.b1.EntryState
import dev.keliver.nf5.b1.RevealControl
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.widget.Widget

/*
 * NF5 B1, the host half of the spike (docs/nf5-b1/README.md): gate A's retained container with
 * (B)'s explicit entry states, the epoch rule with `Pending` (I14), and the reveal (3.2, I12, I13),
 * as TEST code. It is gate A's NF1 container (Retained.kt) extended, installed through a widget
 * factory that delegates every other widget to the generated one, so the shipped prototype's
 * container is unchanged. What B4 does differently is in the README.
 */

/** `REVEAL_LIMIT` (tap to live), the indicator's start, and `CANCEL_LIMIT` (decision 2), in ms. */
internal const val REVEAL_LIMIT = 1_000L
internal const val INDICATOR_AT = 700L
internal const val CANCEL_LIMIT = 1_000L

/** One entry of the B1 container (also a content-epoch marker, a reveal target or the control entry, by key). */
internal class B1HostEntry :
  ExtraRetainedEntry<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null
  var key: String? by mutableStateOf(null)
    private set
  var hostBack: Boolean by mutableStateOf(false)
    private set
  override val content: ScopedChildren = ScopedChildren()

  /** The host this entry belongs to (for a reveal target's registration). */
  var host: B1Host? = null

  override fun key(key: String) {
    this.key = key
  }

  override fun hostBack(hostBack: Boolean) {
    this.hostBack = hostBack
  }

  // The core entry's declared state and epoch (NF5 B0): the spike carries both in the key (B1Wire), so these stay unset.
  override fun state(state: Int) = Unit

  override fun epoch(epoch: Int) = Unit

  val parsed: B1Wire.EntryKey? get() = B1Wire.parseEntryKey(key)
  val id: String? get() = parsed?.id

  /** ContentEpoch: the epoch of the applied content root (a nested entry keyed `@epoch=N`); null: none yet. */
  val contentEpoch: Int? get() = (content.widgets.firstOrNull() as? B1HostEntry)?.key?.let(B1Wire::parseContentEpoch)

  /** NF5 B1 sections: the section placeholders (`@section=k`) under this entry, in tree order. */
  fun sectionEntries(): List<B1HostEntry> = allWidgetsUnder(this).filterIsInstance<B1HostEntry>().filter { it.key?.startsWith("@section=") == true }

  /**
   * Every ContentEpoch root of the entry: its own and each section's, null for a root not applied yet
   * (a section's placeholder with no content root is a section still being prepared).
   */
  val contentEpochs: List<Int?> get() = listOf(contentEpoch) + sectionEntries().map { it.contentEpoch }

  /** I14 with sections: every root of the entry is at [epoch]. */
  fun allContentAt(epoch: Int): Boolean = contentEpochs.all { it == epoch }

  /** The epoch at which state and content last agreed (I14). */
  var effectiveEpoch: Int = -1

  /** The guest-declared state, effective only when its epoch is its content's; else null (`Pending`). */
  val effective: EntryState?
    get() {
      val p = parsed ?: return null
      return if (allContentAt(p.epoch)) p.state else null
    }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val kind = B1Wire.parseReveals(key)
    if (kind != null) {
      // Modifier.revealsPrepared(kind)'s host side: the row inside is a reveal target. (B4: the
      // generated click dispatch reads LocalRevealTarget; the spike checks the widget at the sink.)
      val row = content.widgets.firstOrNull()
      DisposableEffect(row, kind) {
        val h = host
        if (row != null && h != null) h.targets[row] = kind
        onDispose { if (row != null) h?.targets?.remove(row) }
      }
    }
    Box(incoming.applyGenerated(modifier, this)) { content.Render(this) }
  }
}

/** The widgets directly under [w]: an entry's content, or the children of any generated widget (by its fields). */
private fun childrenOf(w: Widget<*>): List<Widget<*>> {
  if (w is B1HostEntry) return w.content.widgets
  val out = mutableListOf<Widget<*>>()
  var cls: Class<*>? = w.javaClass
  while (cls != null) {
    for (f in cls.declaredFields) {
      f.isAccessible = true
      val v = f.get(w)
      if (v is ScopedChildren) out += v.widgets
    }
    cls = cls.superclass
  }
  return out
}

/** Every widget under [w] (not [w] itself), depth first in tree order: a drawn tree's node identities. */
internal fun allWidgetsUnder(w: Widget<*>): List<Widget<*>> = childrenOf(w).flatMap { listOf(it) + allWidgetsUnder(it) }

/** The host's states for one token (3.2). */
internal sealed class Reveal {
  abstract val token: Int
  abstract val entryId: String

  /** The entry shown at the tap (the list): what `Cancelled` draws. */
  abstract val tapShown: String?

  data class Revealed(override val token: Int, override val entryId: String, override val tapShown: String?, val start: Long) : Reveal()
  data class Binding(override val token: Int, override val entryId: String, override val tapShown: String?, val start: Long) : Reveal()

  /** Declined for another destination: the shell stays until [replacement] is effective (decision 15). */
  data class Declining(override val token: Int, override val entryId: String, override val tapShown: String?, val start: Long, val replacement: String?) : Reveal()

  data class Cancelled(
    override val token: Int,
    override val entryId: String,
    override val tapShown: String?,
    val since: Long,
    val heldBack: Boolean = false,
    /** `CANCEL_LIMIT` passed: back is no longer held, the callback is gone, the list stays until the ack. */
    val released: Boolean = false,
  ) : Reveal()
}

/**
 * Host state kept with `TreehouseAppContent` (M6): the reveal, its token, the back callback's
 * container-level holder (N4, M1), the limits' clock, the reveal targets, and the counts. The
 * container widget and this outlive a view (activity recreation); [reset] is a code swap.
 */
internal class B1Host(
  /** The host's clock (ms): the test's main clock. */
  private val now: () -> Long,
) {
  lateinit var guest: B1Guest
  var container: B1Container? = null
  var reveal: Reveal? by mutableStateOf(null)
  private var nextToken = 0
  val targets = HashMap<Widget<*>, String>()
  val counts = mutableListOf<String>()

  /** Whether the host is started: the limits count only then (they pause at ON_STOP). */
  var started = true
    set(value) {
      if (field && !value) stoppedAt = now()
      if (!field && value) pausedFor += now() - stoppedAt
      field = value
    }
  private var stoppedAt = 0L
  private var pausedFor = 0L

  /** The limits' time: the host's clock less the time spent stopped. */
  fun elapsed(): Long = (if (started) now() else stoppedAt) - pausedFor

  // The reveal's back callback and its container-level holder.
  private var dispatcher: HostBackDispatcher? = null
  private var callback: OnBackPressedCallback? = null
  private var cancellable: Cancellable? = null

  /** Whether a reveal back callback is registered on a dispatcher (tests). */
  val callbackRegistered: Boolean get() = cancellable != null

  /** The holder entering a composition with [d]: re-adds the current callback there, last (M1). */
  fun attach(d: HostBackDispatcher) {
    dispatcher = d
    callback?.let { cancellable = d.addCallback(it) }
  }

  /** The holder leaving its composition: removes the callback from that dispatcher (N4). */
  fun detach() {
    cancellable?.cancel()
    cancellable = null
    dispatcher = null
  }

  private fun addCallback() {
    val cb = object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() = onRevealBack()
    }
    callback = cb
    cancellable = dispatcher?.addCallback(cb)
  }

  private fun removeCallback() {
    cancellable?.cancel()
    cancellable = null
    callback = null
  }

  /** A code swap (or the guest replaced): the reveal state is reset and its callback removed (M6, H2). */
  fun reset() {
    removeCallback()
    reveal = null
    shellPressed = false
  }

  /**
   * Every event the host's widgets send. A click from a reveal target (the generated click dispatch
   * in B4) may reveal: then `reveal(t)` and the click go to the guest in ONE task. While a shell is
   * up, a click from anywhere else is dropped (pointer events below the revealed entry are consumed).
   */
  fun onEvent(event: dev.keliver.protocol.Event) {
    val c = container
    if (collecting != null) {
      collecting!! += event
      return
    }
    if (c == null || containerSending) {
      guest.post(event)
      return
    }
    val widget = guest.widgetOf(event.id)
    val r = reveal
    if (r is Reveal.Revealed || r is Reveal.Binding || r is Reveal.Declining) {
      counts += "dropped click under the shell"
      return
    }
    val kind = widget?.let(targets::get)
    if (kind == null) {
      guest.post(event)
      return
    }
    if (r != null) {
      counts += "revealSkipped($kind, outstanding)"
      guest.post(event)
      return
    }
    val entry = c.entries().firstOrNull { it.parsed?.kind == kind && it.effective == EntryState.Prepared }
    if (entry == null) {
      counts += "revealSkipped($kind, notPrepared)"
      guest.post(event)
      return
    }
    val token = ++nextToken
    reveal = Reveal.Revealed(token, entry.id!!, c.displayed()?.id, elapsed())
    addCallback()
    // One task: reveal(t) first, then the click (UiEventSink.sendEvents in B4).
    collecting = mutableListOf()
    c.sendToGuest(B1Wire.revealEvent(token, entry.id!!, kind))
    val together = collecting!! + event
    collecting = null
    guest.postTogether(*together.toTypedArray())
  }

  private var collecting: MutableList<dev.keliver.protocol.Event>? = null

  /** The container is sending one of its own events (back, reveal, cancel, live): not a click. */
  var containerSending = false

  /** Back while a reveal is up or cancelled (the reveal's own callback, ahead of every other). */
  private fun onRevealBack() {
    when (val r = reveal) {
      is Reveal.Revealed, is Reveal.Binding, is Reveal.Declining -> cancel(r)
      is Reveal.Cancelled -> if (!r.released && !r.heldBack) reveal = r.copy(heldBack = true) else counts += "back dropped while cancelled"
      null -> Unit
    }
  }

  private fun cancel(r: Reveal) {
    shellPressed = false
    reveal = Reveal.Cancelled(r.token, r.entryId, r.tapShown, elapsed())
    container?.sendToGuest(B1Wire.cancelEvent(r.token))
  }

  /**
   * After each batch the host applied, and on every host frame: the reveal's transitions (3.2's
   * table), from the guest's answers and ack (the control entry) and the entries' effective states.
   */
  fun resolve() {
    resolveReveal()
    indicatorShown = indicator()
  }

  /** What the container draws: the indicator's slot is filled (read in composition, updated each frame). */
  var indicatorShown by mutableStateOf(false)
    private set

  private fun resolveReveal() {
    val c = container ?: return
    c.updateEffectiveEpochs()
    val ctl: RevealControl? = c.control()
    when (val r = reveal) {
      null -> Unit
      is Reveal.Revealed -> {
        if (elapsed() - r.start >= REVEAL_LIMIT) return timeout(r, "Revealed")
        val answer = ctl?.answers?.firstOrNull { it.token == r.token } ?: return
        when {
          answer.bind && answer.arg == r.entryId -> {
            reveal = Reveal.Binding(r.token, r.entryId, r.tapShown, r.start)
            resolveReveal()
          }
          answer.bind || answer.arg == "otherKind" -> {
            counts += "revealDeclined(otherKind)"
            reveal = Reveal.Declining(r.token, r.entryId, r.tapShown, r.start, c.declaredShown()?.id)
            resolveReveal()
          }
          else -> {
            counts += "revealDeclined(${answer.arg})"
            end()
          }
        }
      }
      is Reveal.Binding -> {
        if (elapsed() - r.start >= REVEAL_LIMIT) return timeout(r, "Binding")
        val entry = c.entry(r.entryId)
        if (entry != null && entry.effective == EntryState.Shown) {
          end()
          c.sendToGuest(B1Wire.liveEvent(r.token))
          counts += "live ${r.token}"
        }
      }
      is Reveal.Declining -> {
        if (elapsed() - r.start >= REVEAL_LIMIT) return timeout(r, "Declining")
        val replacement = r.replacement?.let(c::entry)
        if (replacement == null || replacement.effective == EntryState.Shown) end()
      }
      is Reveal.Cancelled -> {
        if (!r.released && elapsed() - r.since >= CANCEL_LIMIT) {
          counts += "cancelTimeout"
          removeCallback()
          reveal = r.copy(released = true, heldBack = false)
          if (r.heldBack) dispatcher?.onBackPressed()
          return resolveReveal()
        }
        if (ctl == null || ctl.ackToken < r.token) return
        val reached = ctl.eAck.all { (id, epoch) -> c.entry(id)?.let { it.effectiveEpoch >= epoch } ?: true }
        if (!reached) return
        val held = r.heldBack && !r.released
        removeCallback()
        reveal = null
        if (held) dispatcher?.onBackPressed()
      }
    }
  }

  private fun timeout(r: Reveal, state: String) {
    counts += "revealTimeout($state)"
    cancel(r)
  }

  private fun end() {
    removeCallback()
    reveal = null
    shellPressed = false
  }

  /** A press on the inert shell (consumed): the indicator shows at once (3.2). */
  var shellPressed by mutableStateOf(false)

  /** Whether the reveal's indicator shows: from `INDICATOR_AT` after the tap, or at a press, while the shell is up. */
  fun indicator(): Boolean {
    val r = reveal
    val start = when (r) {
      is Reveal.Revealed -> r.start
      is Reveal.Binding -> r.start
      is Reveal.Declining -> r.start
      else -> return false
    }
    return shellPressed || elapsed() - start >= INDICATOR_AT
  }
}

/**
 * Gate A's retained container with (B): every entry declares its state and epoch; the host draws
 * an entry only when its content is at that epoch (I14), else it is `Pending` and the nearest drawable
 * entry below is drawn; a reveal overrides that for the revealed entry (N1), drawn inert; `Cancelled`
 * draws the entry shown at the tap. NF1's host back is kept for live entries.
 */
internal class B1Container(private val host: B1Host) :
  ExtraRetained<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null
  override val entries: ScopedChildren = ScopedChildren()
  private var guestHandled by mutableIntStateOf(0)
  private var sent by mutableIntStateOf(0)
  private var hostShown: String? by mutableStateOf(null)
  private var onBack: ((String) -> Unit)? = null

  init {
    host.container = this
  }

  override fun backHandled(backHandled: Int) {
    guestHandled = backHandled
    if (backHandled >= sent) hostShown = null
  }

  override fun onBack(onBack: (String) -> Unit) {
    this.onBack = onBack
  }

  // The core container's reveal properties (NF5 B4): the spike's own reveal travels in the entry keys, so a guest
  // built from the spike's code never sets these, and the double ignores them.
  override fun revealAnswers(revealAnswers: String) = Unit

  override fun revealAck(revealAck: String) = Unit

  override fun reveal(reveal: ((Int, String) -> Unit)?) = Unit

  override fun cancelReveal(cancelReveal: ((Int) -> Unit)?) = Unit

  override fun revealLive(revealLive: ((Int) -> Unit)?) = Unit

  fun sendToGuest(event: String) {
    host.containerSending = true
    try {
      onBack?.invoke(event)
    } finally {
      host.containerSending = false
    }
  }

  fun entries(): List<B1HostEntry> = entries.widgets.mapNotNull { (it as? B1HostEntry)?.takeIf { e -> e.parsed != null } }

  fun entry(id: String): B1HostEntry? = entries().firstOrNull { it.id == id }

  fun control(): RevealControl? = entries.widgets.firstNotNullOfOrNull { B1Wire.parseControl((it as? B1HostEntry)?.key) }

  fun declaredShown(): B1HostEntry? = entries().lastOrNull { it.parsed?.state == EntryState.Shown }

  fun updateEffectiveEpochs() {
    for (e in entries()) {
      val p = e.parsed ?: continue
      if (e.allContentAt(p.epoch) && p.epoch > e.effectiveEpoch) e.effectiveEpoch = p.epoch
    }
  }

  /** The entry the ordinary rules draw: the effective Shown one, else the nearest drawable below it (I14). */
  private fun ordinary(): B1HostEntry? {
    val all = entries()
    val shown = hostShown
    if (shown != null && guestHandled < sent) all.firstOrNull { it.id == shown }?.let { return it }
    val declared = all.indexOfLast { it.parsed?.state == EntryState.Shown }
    if (declared < 0) return null
    if (all[declared].effective == EntryState.Shown) return all[declared]
    return (declared - 1 downTo 0).map { all[it] }.firstOrNull { it.effective == EntryState.Retained || it.effective == EntryState.Shown }
  }

  /** The entry drawn now, and whether it is inert (a shell under a reveal). */
  fun displayedWithInert(): Pair<B1HostEntry?, Boolean> {
    return when (val r = host.reveal) {
      is Reveal.Revealed, is Reveal.Binding, is Reveal.Declining -> {
        val revealed = entry(r.entryId)
        if (revealed != null) revealed to true else (r.tapShown?.let(::entry) ?: ordinary()) to false
      }
      is Reveal.Cancelled -> (r.tapShown?.let(::entry) ?: ordinary()) to false
      null -> ordinary() to false
    }
  }

  fun displayed(): B1HostEntry? = displayedWithInert().first

  /** NF1: the host goes back from a live entry with `hostBack` to the drawable entry below it. */
  private fun keyBelowShown(): String? {
    if (host.reveal != null) return null
    val all = entries()
    val shown = displayed() ?: return null
    if (!shown.hostBack || shown.effective != EntryState.Shown || onBack == null) return null
    val index = all.indexOf(shown)
    return (index - 1 downTo 0).map { all[it] }.firstOrNull { it.effective == EntryState.Retained }?.id
  }

  fun goBack(): Boolean {
    val id = keyBelowShown() ?: return false
    hostShown = id
    sent++
    sendToGuest(B1Wire.backEvent(id))
    return true
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val dispatcher = LocalB1Dispatcher.current
    // The reveal callback's container-level holder (N4): entered once per composition of the
    // container, not keyed on any token; it re-adds the current callback when it enters (M1).
    DisposableEffect(dispatcher) {
      if (dispatcher != null) host.attach(dispatcher)
      onDispose { host.detach() }
    }
    val enabled = keyBelowShown() != null
    DisposableEffect(dispatcher, enabled) {
      val cancellable = if (dispatcher != null && enabled) {
        dispatcher.addCallback(
          object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
              if (!goBack()) {
                isEnabled = false
                dispatcher.onBackPressed()
              }
            }
          },
        )
      } else {
        null
      }
      onDispose { cancellable?.cancel() }
    }
    // The limits: a frame loop while a reveal is outstanding (frames stop while the host is stopped).
    val outstanding = host.reveal != null
    if (outstanding) {
      LaunchedEffect(Unit) {
        while (true) withFrameMillis { host.resolve() }
      }
    }
    val (shown, inert) = displayedWithInert()
    val indicator = inert && host.indicatorShown
    val widgets = entries.widgets
    Layout(
      modifier = incoming.applyGenerated(modifier, this)
        // Pointer events below a revealed shell are consumed from the click on (H4).
        .then(if (inert) Modifier.pointerInput(Unit) { consumeAll { host.shellPressed = true } } else Modifier),
      content = {
        for (widget in widgets) {
          key(widget) {
            val hidden = widget !== shown
            Box(
              Modifier
                .then(if (hidden) Modifier.clearAndSetSemantics {} else Modifier)
                .then(if (!hidden && inert) Modifier.clearAndSetSemantics { contentDescription = "Loading" } else Modifier),
              propagateMinConstraints = true,
            ) {
              widget.value(Modifier.applyScoped(widget.modifier, null))
              if (!hidden && indicator) Box(Modifier.fillMaxSize().testTag("revealIndicator"))
            }
          }
        }
      },
    ) { measurables, constraints ->
      val index = widgets.indexOfFirst { it === shown }
      val placeable = if (index >= 0) measurables[index].measure(constraints) else null
      layout(placeable?.width ?: constraints.minWidth, placeable?.height ?: constraints.minHeight) {
        placeable?.place(0, 0)
      }
    }
  }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.consumeAll(onPress: () -> Unit) {
  awaitPointerEventScope {
    while (true) {
      val changes = awaitPointerEvent(PointerEventPass.Initial).changes
      if (changes.any { it.pressed && !it.previousPressed }) onPress()
      changes.forEach { it.consume() }
    }
  }
}

/** The host back dispatcher the container's callbacks use (the platform's, in a template). */
internal val LocalB1Dispatcher = androidx.compose.runtime.staticCompositionLocalOf<HostBackDispatcher?> { null }

/** The core group's host: the generated renderers, [core] the one whose extras the caller replaces. */
internal fun coreRootSystem(
  core: KeliverComposeCoreWidgetFactory<@Composable (Modifier) -> Unit> = ComposeUiKeliverComposeCoreWidgetFactory(),
): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> = KeliverComposeWidgetSystem(
  KeliverCompose = object : KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit> {},
  KeliverComposeCore = core,
  KeliverComposeCoil = null,
  KeliverComposeMaterial3Pickers = null,
  KeliverComposeMaterial3Overlays = null,
  absentWidget = {
    object : Widget<@Composable (Modifier) -> Unit> {
      override val value: @Composable (Modifier) -> Unit = {}
      override var modifier: KeliverModifier = KeliverModifier
    }
  },
)

/** The core group's host with the B1 container and entry; every other widget the generated one. */
internal fun b1CoreSystem(host: B1Host): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> {
  val base = ComposeUiKeliverComposeCoreWidgetFactory()
  val factory = object : KeliverComposeCoreWidgetFactory<@Composable (Modifier) -> Unit> by base {
    override fun ExtraRetained(): ExtraRetained<@Composable (Modifier) -> Unit> = B1Container(host)
    override fun ExtraRetainedEntry(): ExtraRetainedEntry<@Composable (Modifier) -> Unit> = B1HostEntry().also { it.host = host }
  }
  return coreRootSystem(factory)
}
