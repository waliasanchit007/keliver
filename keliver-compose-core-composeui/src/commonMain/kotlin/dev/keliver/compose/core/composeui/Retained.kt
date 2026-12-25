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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraEntryKind
import dev.keliver.compose.core.widget.ExtraContentEpoch
import dev.keliver.compose.core.widget.ExtraEntrySection
import dev.keliver.compose.core.widget.ExtraRetained
import dev.keliver.compose.core.widget.ExtraRetainedEntry
import dev.keliver.composeui.CoveredBack
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.widget.EventBatch
import dev.keliver.widget.compose.LocalHostInput
import kotlinx.coroutines.delay

/**
 * A host's back dispatcher for retained stacks ([ExtraRetained]): the platform dispatcher the guest's
 * `BackHandler`s reach, which can also dispatch a press again ([onBackPressed]).
 */
public interface HostBackDispatcher : OnBackPressedDispatcher {
  /**
   * Dispatches a back press to the newest enabled callback, as the platform does for a real press.
   * A stack whose callback took a press it can no longer handle (a second press in the frame of the
   * first) disables that callback and passes the press on through this, so it is never swallowed.
   */
  public fun onBackPressed()
}

/**
 * The host's back dispatcher for retained stacks ([ExtraRetained]): a stack whose shown entry allows
 * it adds a callback here, and goes back on the host, in the frame of the press, with no guest round
 * trip. Null (the default) turns host back off: every back goes to the guest, as without the
 * container. A host provides it around its guest content, over the same platform dispatcher the
 * guest's `BackHandler`s reach. A stack adds its callback each time it becomes enabled, so on a
 * dispatcher where the newest enabled callback wins (Android's) it is ahead of callbacks added
 * before, such as an app's root `BackHandler` that pops the same stack in the guest. A hidden entry
 * of a stack sees null here, so a stack nested in it never takes a press.
 *
 * Not a static local: every entry's slot provides it, and the value changes as the entry is hidden
 * or shown, in the frame of a host back. A static local's change recomposes everything under the
 * slot without skipping (the whole retained screen: about 100 widgets on the three-way prototype's
 * heavy detail, the NF1 gate's 56.5 ms back); this one recomposes only its readers.
 *
 * Prototype only. Known gaps, to close before gate A leaves the prototype:
 * - Host back is ahead of an enabled guest `BackHandler` registered earlier OUTSIDE the stack (a
 *   root-level sheet's, say): the guest refuses a press only for a handler in the entry it leaves.
 *   Until that is fixed, overlays that take back must live inside an entry.
 * - No predictive back: this container does not use [OnBackPressedCallback]'s started, progressed
 *   and cancelled hooks, so on Android 14+ the switch happens on commit, with no swipe preview. iOS's back swipe goes to
 *   the guest's handlers (TreehouseContent; nothing provides this there), so iOS stays on the guest
 *   round trip.
 * - Registration order at start-up: the guest's root `BackHandler` registers asynchronously; if it
 *   lands after the stack's callback it is newer and takes presses (safe, but host back is off)
 *   until the stack's callback is added again.
 * - Every host wires this by hand, and forgetting it silently turns host back off.
 *   `TreehouseContent` should provide it from the dispatcher it already builds, and it should be
 *   marked experimental.
 */
public val LocalHostBackDispatcher: ProvidableCompositionLocal<HostBackDispatcher?> =
  compositionLocalOf { null }

/**
 * NF5 B4f: the back dispatcher of the REVEAL alone: the one place the reveal's own callback is added (the callback that takes a back
 * press from a tap on a marked row until the guest has answered, so a press shows the list again). It turns NOTHING else on: the
 * container's retained back (NF1, [LocalHostBackDispatcher]) stays as the host left it, so a host that gives the reveal the
 * activity's dispatcher and leaves [LocalHostBackDispatcher] null goes back exactly as it did before the reveal existed (every back
 * to the guest). Null (the default) falls back to [LocalHostBackDispatcher], which is how a host that provides only that one (the
 * NF1 prototypes) had the reveal's back; null in both: the reveal has no system back; the shell's own back button and the accessibility escape
 * are the way (iOS). A hidden entry sees null, as for [LocalHostBackDispatcher].
 */
public val LocalRevealBackDispatcher: ProvidableCompositionLocal<HostBackDispatcher?> =
  compositionLocalOf { null }

/**
 * Whether the content is in a hidden entry of a retained stack ([ExtraRetained]). Host renderers
 * that animate on their own (the shimmer) stop while it is true, so a hidden entry costs no frames, and
 * the generated windows (a dialog, a sheet, a menu, a tooltip) are closed: they open when the entry is
 * shown ([GeneratedWindow]).
 */
public val LocalRetainedHidden: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * A retained stack (NF1). Shows the guest's last entry, or, after a back it handled itself, the
 * entry it went back to until the guest has handled every back sent ([backHandled]). Hidden entries
 * stay composed (native state survives) but are not measured or placed (so not drawn and given no
 * input), expose no semantics, refuse focus traversal, and lose focus when they are hidden.
 */
internal class ComposeUiExtraRetained :
  ExtraRetained<@Composable (Modifier) -> Unit>,
  GeneratedWidget,
  RevealHost {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  private var guestHandled by mutableIntStateOf(0)
  private var onBack: ((String) -> Unit)? by mutableStateOf(null)

  /** Back events sent to the guest. */
  private var sent by mutableIntStateOf(0)

  /** The key of the entry the host went back to, while the guest has not handled every back. */
  private var hostShown: String? by mutableStateOf(null)

  override val entries: ScopedChildren = ScopedChildren()

  /** What the container's layout and frame loop did (plain counters, not state; a test reads them, nothing else does). */
  internal val counts = RetainedCounts()

  override fun backHandled(backHandled: Int) {
    guestHandled = backHandled
    if (backHandled >= sent) hostShown = null
  }

  override fun onBack(onBack: (String) -> Unit) {
    this.onBack = onBack
  }

  // NF5 B4a (extras level 6, docs/SHOW_BEFORE_COMPUTE.md 3.2): the reveal's wire. Nothing draws from it yet (B4b); an older
  // bundle sets none of it, and "" and null are what the container held before it existed.
  // The texts are parsed once, in the setter (they change once per tap at most); a read, which B4b's per-frame resolve does
  // every frame, is a read of snapshot state and parses nothing.
  /** The guest's answers to the reveal tokens, as it last said them; none for a guest that says nothing. */
  internal var revealAnswers: List<RevealAnswer> by mutableStateOf(emptyList())
    private set

  /** The guest's newest ack of a `cancelReveal`. */
  internal var revealAck: RevealAck? by mutableStateOf(null)
    private set

  /** `reveal(token, entryKey)`, the guest's handle; null until a guest that handles reveals sets it. */
  internal var sendReveal: ((Int, String) -> Unit)? by mutableStateOf(null)
    private set

  /** `cancelReveal(token)`. */
  internal var sendCancelReveal: ((Int) -> Unit)? by mutableStateOf(null)
    private set

  /** `revealLive(token)`. */
  internal var sendRevealLive: ((Int) -> Unit)? by mutableStateOf(null)
    private set

  override fun revealAnswers(revealAnswers: String) {
    this.revealAnswers = RevealWireText.answers(revealAnswers)
  }

  override fun revealAck(revealAck: String) {
    this.revealAck = RevealWireText.ack(revealAck)
  }

  override fun reveal(reveal: ((Int, String) -> Unit)?) {
    sendReveal = reveal
  }

  override fun cancelReveal(cancelReveal: ((Int) -> Unit)?) {
    sendCancelReveal = cancelReveal
  }

  override fun revealLive(revealLive: ((Int) -> Unit)?) {
    sendRevealLive = revealLive
  }

  /**
   * Whether any entry declares a state (NF5 B0). A guest that declares none, every guest built before
   * `keliver.nav.retainedContainer@2`, gets the container as it was: the last entry is shown, the others
   * hidden, and back goes one entry down.
   */
  internal val statesDeclared: Boolean
    get() = entries.widgets.any { it is ComposeUiExtraRetainedEntry && it.state != ENTRY_STATE_UNDECLARED }

  /** The entry's effective state: the legacy order rule for a guest that declares none. */
  internal fun effectiveState(index: Int): EffectiveState {
    val entry = entries.widgets.getOrNull(index) as? ComposeUiExtraRetainedEntry ?: return EffectiveState.Retained
    if (!statesDeclared) return if (index == entries.widgets.lastIndex) EffectiveState.Shown else EffectiveState.Retained
    return entry.effective()
  }

  // ---- NF5 B4b: the reveal, drawn (docs/SHOW_BEFORE_COMPUTE.md 3.2, 3.5) -------------------------------------------------

  /** The time the reveal's limits read, in milliseconds. A test injects its own; production reads the monotonic clock. */
  internal var revealClock: () -> Long = ::monotonicMillis

  /** The host's half of the reveal protocol (B4a). Null state: no reveal, and the container draws exactly as before B4b. */
  internal val revealMachine = RevealStateMachine { revealClock() }

  /** Where B4c (the click dispatch), B4d (the back callback) and B4f (telemetry) hear the machine's effects; sends are done here. */
  internal var revealEffectSink: ((RevealEffect) -> Unit)? = null

  /** B4f: the host's [LocalRevealReports] as this container's last composition saw it (a plain field, read where a report is made). */
  internal var revealReports: ((name: String, kind: String, detail: String?) -> Unit)? = null

  /** NF5 B2, I4b: the layout-shift probe of a host that asked to measure (Debug and benchmark builds); null everywhere else. */
  internal var shiftProbe: LayoutShiftProbe? = null

  /** A finger went down on an inert shell: the indicator shows at once (3.2). Cleared when the shell is no longer inert. */
  private var shellPressed by mutableStateOf(false)

  /** Whether the default indicator is up; written by the frame loop and by a press on the shell, read in composition. */
  private var indicatorOn by mutableStateOf(false)

  private val keeperOnce by lazy(LazyThreadSafetyMode.NONE) { FocusKeeper().also { it.layerWanted = ::drawnInert } }

  /** B4e: gives a field's focus back after a reveal that did not end live. Null (and never made) for a guest that cannot reveal. */
  internal val focusKeeper: FocusKeeper? get() = if (sendReveal != null) keeperOnce else null

  /** B4e: whether the inert shell's one node is a live region yet (from [REVEAL_LIVE_REGION_DELAY_MS] after the tap); the frame loop writes it. */
  private var liveRegionOn by mutableStateOf(false)

  private val revealView = object : RevealView {
    override val answers: List<RevealAnswer> get() = revealAnswers
    override val ack: RevealAck? get() = revealAck
    override val declaredShown: String?
      get() = entries.widgets.lastOrNull { (it as? ComposeUiExtraRetainedEntry)?.state == ENTRY_STATE_SHOWN }
        ?.let { (it as ComposeUiExtraRetainedEntry).key }

    override fun inContainer(key: String): Boolean = entryByKey(key) != null

    override fun isShown(key: String): Boolean = entryByKey(key)?.effective() == EffectiveState.Shown

    override fun effectiveEpoch(key: String): Int? = entryByKey(key)?.noteEffectiveEpoch()
  }

  private fun entryByKey(key: String?): ComposeUiExtraRetainedEntry? {
    if (key == null) return null
    return entries.widgets.firstOrNull { (it as? ComposeUiExtraRetainedEntry)?.key == key } as? ComposeUiExtraRetainedEntry
  }

  private fun indexOfKey(key: String?): Int {
    if (key == null) return -1
    return entries.widgets.indexOfFirst { (it as? ComposeUiExtraRetainedEntry)?.key == key }
  }

  /** The key of the entry on screen now (what the tap saw as "shown"), null if none. */
  internal fun displayedKey(): String? = (entries.widgets.getOrNull(display().index) as? ComposeUiExtraRetainedEntry)?.key

  /**
   * What to draw, asked of the machine (3.2): with no reveal, the ordinary rules ([shownIndex]), untouched. Under one:
   * - `Revealed` and `Binding`: the revealed entry, whatever its effective state says (it overrides `Pending`, for its own entry only,
   *   N1), inert: its current content, the shell until the bind's content is applied, then that content. A `Binding` entry whose
   *   state and content agree is live in this very frame (I14), whether or not the machine has taken its next step yet.
   * - `Declining`: the shell until what replaces it is effective, then the ordinary rules (so no list frame shows between).
   * - `Cancelled`: the entry shown at the tap, whatever the guest declares `Shown` meanwhile.
   * - The revealed entry is gone: the entry shown at the tap (the list), live, in that frame.
   */
  internal fun display(): RevealDisplay {
    val r = revealMachine.state ?: return RevealDisplay(shownIndex, false)
    val tapShown = indexOfKey(r.shownAtTap).takeIf { it >= 0 }
    val index = indexOfKey(r.entryKey)
    return when (r) {
      is RevealState.Revealed -> if (index < 0) RevealDisplay(tapShown ?: shownIndex, false) else RevealDisplay(index, true)
      is RevealState.Binding -> when {
        index < 0 -> RevealDisplay(tapShown ?: shownIndex, false)
        (entries.widgets[index] as? ComposeUiExtraRetainedEntry)?.effective() == EffectiveState.Shown -> RevealDisplay(index, false)
        else -> RevealDisplay(index, true)
      }
      is RevealState.Declining -> {
        val replacement = r.replacement
        val replaced = replacement == null || indexOfKey(replacement) < 0 || revealView.isShown(replacement)
        when {
          replaced -> RevealDisplay(shownIndex, false)
          index < 0 -> RevealDisplay(tapShown ?: shownIndex, false)
          else -> RevealDisplay(index, true)
        }
      }
      is RevealState.Cancelled -> RevealDisplay(tapShown ?: shownIndex, false)
    }
  }

  /**
   * One host frame while a reveal is outstanding, and after any batch a driver cares to resolve: the machine's transitions.
   *
   * It runs BEFORE the frame's composition. A section that joins an entry in the same batch that binds it has not registered yet,
   * so the machine can see the entry effective, end `Binding` and send `revealLive` a frame before the section holds it `Pending`.
   * Nothing guards that here: the design forbids late sections (a section is a direct part of the chrome from the skeleton's first
   * apply, SECTIONS.md, and [EntrySections]), so such an entry is the guest's error, drawn for one frame with the section at 0.
   */
  internal fun resolveReveal() {
    entries.widgets.forEach { (it as? ComposeUiExtraRetainedEntry)?.noteEffectiveEpoch() }
    val before = revealMachine.state
    val effects = revealMachine.resolve(revealView)
    applyRevealEffects(effects)
    // The tap-to-live time: the machine's own clock from the tap, read where the live entry was seen (the state is gone by now).
    if (before != null && effects.any { it is RevealEffect.SendLive }) {
      val start = when (before) {
        is RevealState.Revealed -> before.start
        is RevealState.Binding -> before.start
        else -> null
      }
      if (start != null) revealReports?.invoke("nav.revealLive", before.kind, (revealMachine.elapsed() - start).toString())
      shiftProbe?.live()
    } else if (before != null && revealMachine.state == null) {
      shiftProbe?.abort()
    }
    // The guest's own callbacks are added asynchronously and the newest wins: the reveal's goes in again in a frame in which a guest
    // batch was applied (a batch is applied between two frames, and the callbacks its composition adds arrive before the next one),
    // so a `BackHandler` that composes in the bound detail never gets ahead of it. In a quiet frame nothing was added, so nothing is
    // done: on Android 33 and later a re-add is a register and an unregister of the platform's callback (two binder calls) in
    // every frame of the reveal. "Applied a batch" is what the container can see of it: the answers, the ack and each entry's key,
    // state and epochs ([batchStamp]); a batch that changes nothing of those cannot bind the screen the reveal waits for.
    if (revealMachine.backCallbackRegistered && batchStamp() != readdStamp) addRevealBackCallback()
    if (!revealMachine.inert) shellPressed = false
    indicatorOn = revealMachine.indicatorVisible(shellPressed)
    liveRegionOn = (revealMachine.sinceTap() ?: -1L) >= REVEAL_LIVE_REGION_DELAY_MS
  }

  /** B4e: the escape gesture on the shell's one node is the reveal's back. */
  private fun revealEscape(): Boolean = revealBack()

  /** The machine's effects: the sends here (reveal itself goes with the click, in B4c's one task), all of them on to the sink. */
  internal fun applyRevealEffects(effects: List<RevealEffect>) {
    for (effect in effects) {
      when (effect) {
        is RevealEffect.SendCancel -> sendCancelReveal?.invoke(effect.token)
        is RevealEffect.SendLive -> sendRevealLive?.invoke(effect.token)
        is RevealEffect.Telemetry -> revealReports?.invoke(effect.name, effect.kind, effect.detail)
        RevealEffect.AddBackCallback -> addRevealBackCallback()
        RevealEffect.RemoveBackCallback -> removeRevealBackCallback()
        RevealEffect.RedispatchBack -> redispatchBack()
        else -> Unit
      }
      revealEffectSink?.invoke(effect)
    }
  }

  // ---- NF5 B4d: the reveal's back (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13) -------------------------------------------------

  /** The host's back dispatcher as the container's last composition saw it: the tap reaches it without waiting for a frame. */
  private var hostDispatcher: HostBackDispatcher? = null

  /** What the guest's applied batches looked like to this container when the reveal's callback was last added ([batchStamp]). */
  private var readdStamp = 0

  /**
   * A number that changes when a guest batch changed what the reveal reads: the answers and the ack on the wire, and each entry's
   * key, state, epoch and applied content's epoch. Plain ints and no allocation; read once per frame while a callback is registered.
   */
  private fun batchStamp(): Int {
    var h = revealAnswers.hashCode() * 31 + (revealAck?.hashCode() ?: 0)
    for (widget in entries.widgets) {
      val entry = widget as? ComposeUiExtraRetainedEntry ?: continue
      h = h * 31 + (entry.key?.hashCode() ?: 0)
      h = h * 31 + entry.state
      h = h * 31 + entry.epoch
      h = h * 31 + (entry.contentEpoch ?: -1)
    }
    return h
  }

  /** The reveal's own callback on [hostDispatcher], null when none is registered. */
  private var revealBackRegistration: Cancellable? = null

  /**
   * Registered in the very call that starts the reveal (the tap's), as the newest callback, so it is ahead of the guest's own and
   * of this container's retained back (whose callback only goes away when the container next recomposes): no frame has a back
   * that closes the app or reaches the guest. Never two: a callback still there is removed first. A host with no dispatcher
   * (null [LocalHostBackDispatcher]) registers nothing, and [revealBack] is the way back (iOS has no system back).
   */
  private fun addRevealBackCallback() {
    removeRevealBackCallback()
    readdStamp = batchStamp()
    val dispatcher = hostDispatcher ?: return
    counts.revealBackAdds++
    revealBackRegistration = dispatcher.addCallback(
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          // The machine says no only when it has nothing of its own (released, or no reveal): pass the press on, never swallow it.
          if (!revealBack()) {
            isEnabled = false
            dispatcher.onBackPressed()
          }
        }
      },
    )
  }

  private fun removeRevealBackCallback() {
    revealBackRegistration?.cancel()
    revealBackRegistration = null
  }

  /**
   * A held back is released ([RevealEffect.RedispatchBack], once, the reveal's callback already gone) as a back on the list: the
   * stack's own back if it can go back now (what its callback would take), else the host's dispatcher, which hands it to the
   * guest's callback if the guest's last reported back state is enabled and to the activity otherwise. The one seam of the
   * redispatch; each target has a test.
   */
  private fun redispatchBack() {
    if (goBack()) return
    // At the ack (no reveal left) the guest's back state travels on a flow of its own, not ordered with the ack's batch: the
    // callback of a guest whose list is the root may still say "enabled", and its stale `pop()` would swallow the press. The press
    // waits one host frame for the state to land. At `CANCEL_LIMIT` (the reveal still `Cancelled`) the state is long fresh.
    if (revealMachine.state == null) {
      redispatchPending = true
      return
    }
    hostDispatcher?.onBackPressed()
  }

  /** A held back released by the ack, waiting for the next host frame (the guest's back state has landed by then). */
  private var redispatchPending by mutableStateOf(false)

  @Composable
  private fun PendingRedispatch() {
    if (!redispatchPending) return
    LaunchedEffect(Unit) {
      withFrameMillis { }
      redispatchPending = false
      if (!goBack()) hostDispatcher?.onBackPressed()
    }
  }

  /** B4c's plug: a click on a row marked `revealsPrepared(kind)`, [preparedEntryKey] the kind's entry if it is effectively `Prepared`. */
  internal fun revealTap(kind: String, preparedEntryKey: String?): RevealTap {
    // A guest without `reveal@1` has nothing to send: a reveal here would start a token no ack ever ends.
    if (sendReveal == null) return RevealTap.Skipped("unsupported", emptyList())
    val tap = revealMachine.tap(kind, preparedEntryKey, displayedKey())
    if (tap is RevealTap.Reveal) {
      fingers.noteTap()
      // I4b: the shell is on screen from here, so the places its nodes take now are the reveal's frame.
      shiftProbe?.armShell(kind)
    }
    shellPressed = false
    applyRevealEffects(tap.effects)
    return tap
  }

  /**
   * NF5 B4c (3.2): the click of a row marked `revealsPrepared(kind)`, [send] being the row's own click (what would go to the
   * guest). If the guest handles reveals ([sendReveal]) and this container has an entry of [kind] that is effectively `Prepared`
   * and no reveal is outstanding, the entry is revealed (drawn in this frame, the machine takes its token) and `reveal(t)` and
   * the click leave in ONE task, `reveal` first ([EventBatch]); otherwise the click goes alone, exactly as an unmarked row's.
   */
  override fun clickWithReveal(kind: String, send: () -> Unit) {
    val sendReveal = sendReveal
    if (sendReveal == null || kind.isEmpty()) {
      send()
      return
    }
    val prepared = entries.widgets.firstOrNull {
      it is ComposeUiExtraRetainedEntry && it.kind == kind && it.effective() == EffectiveState.Prepared
    } as? ComposeUiExtraRetainedEntry
    when (val tap = revealTap(kind, prepared?.key)) {
      is RevealTap.Reveal -> EventBatch.together {
        sendReveal(tap.token, prepared!!.key!!)
        send()
      }
      is RevealTap.Skipped -> {
        // A click that arrives while an entry is inert is DROPPED (a keyboard's Enter, a screen reader's click: neither sends a
        // pointer event the container could consume, 3.2 "B4c"). In `Cancelled` the machine is not inert and the click goes on:
        // H4's re-tap after a back must reach the guest.
        if (tap.reason == "outstanding" && revealMachine.inert) return
        send()
      }
    }
  }

  /** The fingers down in this container: a finger down at a tap never clicks (H4). */
  private val fingers = Fingers()

  /** Where the shell's own back buttons are (`Modifier.revealBack()`), and the container's coordinates they are read in. */
  private val backTargets = RevealBackTargets()

  /** Whether the container reads its own place (only a container that can reveal does: a test reads it, nothing else does). */
  internal val revealPlaced: Boolean get() = backTargets.container != null

  override fun revealBackTarget(token: Any, owner: Any?, coordinates: androidx.compose.ui.layout.LayoutCoordinates?) {
    backTargets.set(token, owner, coordinates)
  }

  /**
   * The reveal's own back: the callback's, the accessibility escape's (`revealBack()` is its name), and a tap on the shell's own
   * back button. True if the reveal took it.
   */
  internal fun revealBack(): Boolean {
    val (consumed, effects) = revealMachine.back()
    applyRevealEffects(effects)
    return consumed
  }

  /** A code swap, or the guest replaced: no reveal, no inert shell, no callback (M6). A new container needs no call: it starts so. */
  internal fun resetReveal() {
    applyRevealEffects(revealMachine.reset())
    removeRevealBackCallback()
    redispatchPending = false
    shellPressed = false
    indicatorOn = false
    liveRegionOn = false
  }

  /** Whether the default indicator is on screen now (an inert shell, once its time has come or a finger pressed on it). */
  internal val indicatorShown: Boolean get() = drawnInert() && indicatorOn

  /**
   * Whether what is DRAWN is an inert shell: what input follows, read at the event (the machine can be inert while the list is
   * drawn live: its entry removed by the guest, or a decline whose shell is gone). No object is made when no reveal is outstanding.
   */
  private fun drawnInert(): Boolean = revealMachine.state != null && display().inert

  private fun onShellPressed() {
    shellPressed = true
    indicatorOn = true
  }

  /**
   * The reveal's frame loop: frames are asked for ONLY while a token is outstanding, and the loop leaves the composition the
   * frame the token ends, so an idle container asks for none (a test counts). The limits read the injected clock, not the
   * frame's time. The host's lifecycle pauses them: the platform's own owner ([LocalLifecycleOwner], which Compose Multiplatform
   * provides on Android and on iOS) is "started" at STARTED or above, as frames are (Android stops them at `ON_STOP`, iOS's
   * display link in the background), and the machine stops counting with them. Read only while a reveal is outstanding: an
   * ordinary screen has no coroutine for it. No template or host code feeds it, and nothing is public.
   */
  @Composable
  private fun RevealLoop() {
    val state = revealMachine.state
    if (state != null) {
      val lifecycle = LocalLifecycleOwner.current.lifecycle
      LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.collect { revealMachine.setStarted(it.isAtLeast(Lifecycle.State.STARTED)) }
      }
    }
    if (state is RevealState.Cancelled && state.released) {
      // No limit is left to count: the list stays until the guest's ack (N3), and a frame every vsync would wait for it for
      // as long as it takes, perhaps for ever. Resolve again when the ack or an entry changes, and not before.
      LaunchedEffect(Unit) {
        snapshotFlow { releasedWatch() }.collect { resolveReveal() }
      }
    } else if (state != null) {
      LaunchedEffect(Unit) {
        while (true) {
          counts.framesAsked++
          withFrameMillis { resolveReveal() }
        }
      }
    }
  }

  /** What a released `Cancelled` waits on: the ack, and every entry's declared state and content (all that the machine reads then). */
  private fun releasedWatch(): List<Any?> = listOf(revealAck) + entries.widgets.map { widget ->
    (widget as? ComposeUiExtraRetainedEntry)?.let { listOf(it.key, it.state, it.epoch, it.contentEpoch, it.effective()) }
  }

  /** The index of the entry on screen under the ordinary rules (no reveal). */
  internal val shownIndex: Int
    get() {
      val widgets = entries.widgets
      val shown = hostShown
      if (shown != null && guestHandled < sent) {
        val index = widgets.indexOfFirst { (it as? ComposeUiExtraRetainedEntry)?.key == shown }
        if (index >= 0) {
          if (!statesDeclared) return index
          // The host went back to this entry. If it stopped being drawable before the guest answered (Pending), the
          // nearest drawable entry BELOW it shows: never the entry the user left, which sits above it (I14).
          return nearestDrawableAtOrBelow(index)
        }
      }
      if (!statesDeclared) return widgets.lastIndex
      // I14: anchored on the topmost entry the guest declares `Shown`. If its content agrees it shows; while it is
      // `Pending` the nearest drawable entry below it shows. A `Prepared` entry is skipped, and an earlier state of
      // an entry is never used. With no `Shown` declared (a parked stack), the topmost drawable entry.
      val anchor = widgets.indices.lastOrNull { (widgets[it] as? ComposeUiExtraRetainedEntry)?.state == ENTRY_STATE_SHOWN }
      return nearestDrawableAtOrBelow(anchor ?: widgets.lastIndex)
    }

  /** The highest drawable entry at [from] or under it, or -1. */
  private fun nearestDrawableAtOrBelow(from: Int): Int {
    for (index in from downTo 0) {
      if (effectiveState(index).drawable) return index
    }
    return -1
  }

  /**
   * Whether a back press now would be handled here, on the host. Every condition [goBack] needs is
   * here, so [goBack] fails only when this is false: a callback that passes a press on (and disables
   * itself) is then removed and added again as this changes. (If this goes false and true again within
   * one frame, a callback that disabled itself on the failed press stays off until it next changes.)
   */
  internal val canGoBack: Boolean
    get() = keyBelowShown() != null

  /**
   * The key of the entry below the shown one, if the host may go back to it; else null. A `Prepared` or
   * `Pending` entry is never a back target: back goes to the nearest drawable entry below.
   */
  private fun keyBelowShown(): String? {
    // Under a reveal back is the reveal's (B4d), until it is cancelled. A cancelled reveal draws the entry shown at the tap (the
    // list), and a back on it is the stack's own back computed from THAT entry, without the reveal: a back released at
    // `CANCEL_LIMIT`, and every later one while the ack is awaited, goes to the entry below the list, and reaches the guest or the
    // activity only when the list is the root.
    val reveal = revealMachine.state
    val index = when (reveal) {
      null -> shownIndex
      is RevealState.Cancelled -> indexOfKey(reveal.shownAtTap)
      else -> return null
    }
    if (index <= 0 || onBack == null) return null
    val widgets = entries.widgets
    if ((widgets[index] as? ComposeUiExtraRetainedEntry)?.hostBack != true) return null
    for (below in index - 1 downTo 0) {
      if (effectiveState(below).drawable) return (widgets[below] as? ComposeUiExtraRetainedEntry)?.key
    }
    return null
  }

  /** Shows the entry below the shown one and tells the guest; false if this stack cannot go back. */
  internal fun goBack(): Boolean {
    val key = keyBelowShown() ?: return false
    hostShown = key
    sent++
    onBack?.invoke(key)
    return true
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    counts.compositions++
    val display = display()
    val shown = display.index
    val inert = display.inert
    // A section registers with its entry while the entry's content composes, after the read above (NF5 B0b). Where Compose
    // does not recompose for a write made after a read in the same pass (the first composition), a mismatch after the
    // pass is noticed here and recomposes once more, so the slots' `hidden` flags never stay stale.
    var settle by remember { mutableIntStateOf(0) }
    settle
    SideEffect { if (display() != display) settle++ }
    RevealLoop()
    PendingRedispatch()
    // Derived: read through it, the container's own body is not what reads the machine's state here (B4e). With no reveal possible
    // there is no keeper, no focus bookkeeping and no node of it.
    val revealing by remember { derivedStateOf { revealMachine.state != null } }
    val keeper = focusKeeper
    if (keeper != null) BindFocusKeeper(keeper)
    val enabled = canGoBack
    val dispatcher = LocalHostBackDispatcher.current
    // B4f: the host's reports, as this composition saw them (a plain field, read where a report is made).
    val reports = LocalRevealReports.current
    SideEffect { revealReports = reports }
    // NF5 B2: what becomes of each entry the container keeps (parked, disposed), reported to the same host seam. Not watched without one.
    if (reports != null) LaunchedEffect(reports) { watchEntryLife(reports) }
    // NF5 B2, I4b: the layout-shift probe, only for a host that asked (a Debug or benchmark build) and reports. It reads its clock
    // while a reveal that went live is inside its window, a frame at a time, and reports once.
    val measureShift = LocalMeasureLayoutShift.current
    val probe = remember(measureShift, reports) {
      if (measureShift && reports != null) LayoutShiftProbe({ revealClock() }) { kind, dp -> reports("nav.layoutShift", kind, dp) } else null
    }
    if (probe != null) {
      probe.density = LocalDensity.current.density
      // One timer for the window, not a frame callback every vsync (that would run in the frames the reveal is measured by).
      LaunchedEffect(probe.waiting) {
        while (probe.waiting) {
          delay(probe.remainingMs())
          probe.finishIfDue()
        }
      }
    }
    SideEffect { shiftProbe = probe }
    // B4d: the tap registers the reveal's callback on this dispatcher in its own call, and the container leaving the composition
    // (a code swap, the guest's death, a recreation, the view detached) takes the reveal and its callback with it.
    DisposableEffect(this) { onDispose { resetReveal() } }
    // The prototype's attach and detach (N4): the callback follows the dispatcher this container sees. A different dispatcher takes
    // it over (it is added there as the newest); none (the container's entry is hidden) removes it, for the callback must not act for
    // a hidden screen. A held back released while there is none is dropped, as a swap drops it.
    // B4f: the reveal's own seam first, the retained stack's (NF1) when the host provides only that one.
    val revealDispatcher = LocalRevealBackDispatcher.current ?: dispatcher
    DisposableEffect(revealDispatcher) {
      hostDispatcher = revealDispatcher
      if (revealMachine.backCallbackRegistered) addRevealBackCallback()
      onDispose {
        removeRevealBackCallback()
        if (hostDispatcher === revealDispatcher) hostDispatcher = null
      }
    }
    // Added each time it becomes enabled (and removed when it is not): the newest callback.
    DisposableEffect(dispatcher, enabled) {
      val cancellable: Cancellable? = if (dispatcher != null && enabled) {
        dispatcher.addCallback(
          object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
              // A second press in the frame of the first can find this stack unable to go back
              // before recomposition removes the callback: pass it on rather than swallow it.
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
      // The stack's own callback was just added as the newest: while a reveal holds its callback on the same dispatcher, that goes
      // in again behind it (it is what a per-frame re-add used to do for this case). Only where a host provides both locals.
      if (cancellable != null && revealMachine.backCallbackRegistered && hostDispatcher === dispatcher) addRevealBackCallback()
      onDispose { cancellable?.cancel() }
    }
    val widgets = entries.widgets
    // Whether a finger is down inside this container: a Prepared entry is measured only while none is (3.2, M5).
    // The container cannot tell about a fling, or a touch outside it, until B3's signals.
    val input = remember { InputActive() }
    val hostInput = LocalHostInput.current
    Layout(
      modifier = incoming.applyGenerated(modifier, this).then(
        // Only a container that can reveal needs its place (the back buttons are read in it): an ordinary one adds no node.
        if (sendReveal != null) Modifier.onGloballyPositioned { backTargets.container = it } else Modifier,
      ).then(
        // The layout-shift probe measures places from the container's origin (a Debug host only).
        if (probe != null) Modifier.onGloballyPositioned { probe.container = it } else Modifier,
      ).pointerInput(input) {
        awaitPointerEventScope {
          while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            input.active = event.changes.any { it.pressed }
            // I4b: a finger moves nodes for its own reasons (a scroll), so a measurement it overlaps is not one.
            if (input.active) shiftProbe?.abort()
            // H4: from the click on, every pointer change is consumed before any entry sees it, including a finger that goes
            // down in the very frame of the click, on what the PREVIOUS layout drew (the hit path is chosen before this
            // container recomposes). Read here, at the event, and not from a modifier composed for it: that one would wait
            // for the frame. What is consumed is what is DRAWN inert (the machine can be inert while the list shows live: its entry
            // removed, a decline whose shell is gone), and the fingers that were down when the reveal began, until they lift (a
            // finger that sent nothing while inert would else click the list, or the live entry, on its lift). A guest that cannot
            // reveal (no `reveal@1`) never starts one: nothing here for it.
            if (sendReveal != null) {
              val inertNow = drawnInert()
              fingers.onEvent(event.changes, inertNow, ::onShellPressed)
              // B4d: a tap on the shell's own back button (the shell hears nothing itself) is the reveal's back.
              val displayed = if (inertNow) entries.widgets.getOrNull(display().index) else null
              if (backTargets.onEvent(event.changes, inertNow, displayed, viewConfiguration.touchSlop)) revealBack()
            }
          }
        }
      },
      content = {
        for (index in widgets.indices) {
          val widget = widgets[index]
          key(widget) {
            val isInert = inert && index == shown
            RetainedSlot(hidden = index != shown, inert = isInert, revealing = revealing, keeper = keeper) {
              // NF5 B4c: a row marked `revealsPrepared` finds this container through the local (RevealClick.kt).
              CompositionLocalProvider(
                LocalRevealHost provides this@ComposeUiExtraRetained,
                LocalRevealEntry provides widget,
                LocalLayoutShiftProbe provides probe,
                LocalEntryVisit provides (widget as? ComposeUiExtraRetainedEntry)?.let { if (it.kind.isEmpty()) null else it.epoch },
              ) {
                widget.value(Modifier.applyScoped(widget.modifier, null))
              }
            }
          }
        }
        // The layer over the shell is a sibling of the entries, after them (so on top, and hit first), and not part of the entry's
        // slot: the entry's constraints and size are the ones it had before the tap. New touches meet it first and stop there.
        if (inert) InertLayer(onPress = ::onShellPressed, indicator = indicatorOn, live = liveRegionOn, onDismiss = ::revealEscape, keeper = keeper)
      },
    ) { measurables, constraints ->
      counts.layouts++
      // Only the shown entry is placed: a hidden one is not laid out, drawn or hit. Decided HERE, from the state as the
      // composition left it, not from `shown` read before the entries' own content composed: a section registers with its
      // entry while that content composes (NF5 B0b), after this container read the entry as effective, and this frame
      // must not place an entry whose section has just joined and not caught up (I14). Only the slots' `hidden` flag
      // (semantics, focus) is corrected by the next recomposition, one frame later. State read here is observed.
      // With no reveal outstanding (every ordinary screen) no display object is made.
      val displayNow = if (revealMachine.state != null) display() else null
      val shownNow = displayNow?.index ?: shownIndex
      counts.placedInert = displayNow?.inert == true
      val placeable = measurables.getOrNull(shownNow)?.measure(constraints)
      if (placeable != null) counts.measured++
      // A Prepared entry is measured with the same constraints, while idle, and never placed, so the reveal's
      // frame only places it. The read of `input.active` lays this out again when the finger lifts; it is not read
      // for a guest that declares no state (`&&` short-circuits), so an old guest never re-lays out on a touch.
      // NF5 B3b: where the host observes the content's pointers (`LocalHostInput`), "user input active" is ITS answer: a
      // touch anywhere in the content (a nested scroll too; a touch in a menu, dialog or sheet, a window of its own, is seen by
      // the guest widgets of its slots, `ScopedChildren.Render(scope, window = true)`), a fling, and the two frames after a lift.
      // So the measure never lands in the first frame after a lift, which is a fling's first frame in the visible tree's
      // layout. Without an observer (the editor, a test) the container's own touches are all it knows.
      // `statesDeclared` comes FIRST: a guest that declares no state never reads either answer, so it never lays out again
      // for a touch, a lift or a fling (the `&&` short-circuits before any snapshot state is read).
      if (statesDeclared && !(hostInput?.active ?: input.active)) {
        for (index in 0 until minOf(measurables.size, widgets.size)) {
          if (index != shownNow && effectiveState(index) == EffectiveState.Prepared) {
            measurables[index].measure(constraints)
            counts.measured++
          }
        }
      }
      // The layer over an inert shell (the last child, after the entries) takes the size the shell has: it asks nothing of it.
      val layer = measurables.getOrNull(widgets.size)?.measure(Constraints.fixed(placeable?.width ?: 0, placeable?.height ?: 0))
      // The first viewport is the container's own height (an entry that fills it, as a screen does).
      shiftProbe?.viewportHeightPx = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable?.height ?: constraints.minHeight
      layout(placeable?.width ?: constraints.minWidth, placeable?.height ?: constraints.minHeight) {
        counts.placedIndex = if (placeable != null) shownNow else -1
        if (placeable != null) counts.placed++
        placeable?.place(0, 0)
        layer?.place(0, 0)
      }
    }
  }
}

/**
 * One entry's slot: semantics cleared, focus refused and dropped while [hidden]. A hidden entry also
 * sees no [LocalHostBackDispatcher] (a stack nested in it never takes a press) and
 * [LocalRetainedHidden] true (host animations in it stop).
 */
@Composable
private fun RetainedSlot(
  hidden: Boolean,
  inert: Boolean = false,
  revealing: Boolean = false,
  keeper: FocusKeeper? = null,
  content: @Composable () -> Unit,
) {
  val focus = remember { FocusHolder() }
  val focusManager = LocalFocusManager.current
  // An inert shell (a revealed entry, NF5 B4b) is placed but is neither in semantics nor focusable; the layer over it has the one node (B4e).
  val unreachable = hidden || inert
  SideEffect { focus.keepOrDropFocus(unreachable, revealing, keeper, focusManager) }
  Box(
    Modifier
      .then(if (unreachable) Modifier.clearAndSetSemantics {} else Modifier)
      .onFocusChanged { focus.hasFocus = it.hasFocus }
      .focusProperties { onEnter = { if (focus.hidden) cancelFocusChange() } }
      .nameFocusGroup(focus, keeper) // before the group: it names the group, so the group can remember which child had focus (B4e)
      .focusGroup()
      .giveFocusBack(focus, keeper),
    propagateMinConstraints = true,
  ) {
    CompositionLocalProvider(
      LocalHostBackDispatcher provides if (unreachable) null else LocalHostBackDispatcher.current,
      LocalRevealBackDispatcher provides if (unreachable) null else LocalRevealBackDispatcher.current,
      // A stack nested in a hidden entry is hidden with it, also its shown entry; the same for an inert shell.
      LocalRetainedHidden provides (hidden || LocalRetainedHidden.current),
      LocalRetainedInert provides (inert || LocalRetainedInert.current),
    ) {
      // Nor do the platform's own handlers in it: Material's in a drawer left open, an app widget's.
      CoveredBack(covered = unreachable, content = content)
    }
  }
}

/** One entry of a retained stack: its key, whether the host may go back from it, and its content. */
internal class ComposeUiExtraRetainedEntry :
  ExtraRetainedEntry<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  var key: String? by mutableStateOf(null)
    private set
  var hostBack: Boolean by mutableStateOf(false)
    private set

  /** The newest declared state, [ENTRY_STATE_UNDECLARED] for a guest that declares none. */
  var state: Int by mutableIntStateOf(ENTRY_STATE_UNDECLARED)
    private set

  /** The epoch the newest declared [state] was declared at. */
  var epoch: Int by mutableIntStateOf(0)
    private set

  override fun key(key: String) {
    this.key = key
  }

  override fun state(state: Int) {
    this.state = state
  }

  override fun epoch(epoch: Int) {
    this.epoch = epoch
  }

  /**
   * The id of the kind this entry is the prepared entry of (NF5 B4c, extras level 7: the `ExtraEntryKind` modifier on the entry);
   * "" for an entry of no kind. Read at a tap, not at every frame, so it is no state of its own: the modifier is.
   */
  val kind: String
    get() {
      var kind = ""
      modifier.forEachUnscoped { if (it is ExtraEntryKind) kind = it.kind }
      return kind
    }

  /** The epoch of the applied content root, null until a root that carries one has been applied. */
  val contentEpoch: Int?
    get() = content.widgets.firstNotNullOfOrNull { (it as? ComposeUiExtraContentEpoch)?.epoch }

  /** The sections composed under this entry's content (NF5 B0b): empty for an entry that has none, which is B0's rule. */
  internal val sections = EntrySections()

  /**
   * I14: the newest declared `(state, epoch)` takes effect only when its epoch is the applied content's AND, with
   * sections (B0b), every section's: until then the entry is [EffectiveState.Pending]. Never an earlier state's.
   */
  fun effective(): EffectiveState {
    if (state == ENTRY_STATE_UNDECLARED) return EffectiveState.Retained
    if (contentEpoch != epoch || !sections.allAt(epoch)) return EffectiveState.Pending
    return when (state) {
      ENTRY_STATE_SHOWN -> EffectiveState.Shown
      ENTRY_STATE_RETAINED -> EffectiveState.Retained
      ENTRY_STATE_PREPARED -> EffectiveState.Prepared
      else -> EffectiveState.Pending // a state this host does not know: never drawn
    }
  }

  /** The newest epoch at which this entry's declared epoch and its applied content agreed (0: never seen to). */
  private var effectiveEpoch = 0

  /** Records, and returns, the newest epoch at which the entry's declared epoch and its content agreed (the ack's end condition). */
  fun noteEffectiveEpoch(): Int {
    if (state != ENTRY_STATE_UNDECLARED && contentEpoch == epoch && sections.allAt(epoch) && epoch > effectiveEpoch) effectiveEpoch = epoch
    return effectiveEpoch
  }

  override fun hostBack(hostBack: Boolean) {
    this.hostBack = hostBack
  }

  override val content: ScopedChildren = ScopedChildren()

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    // Derived: a bind or a park, which declares another state, does not recompose this.
    val declares by remember { derivedStateOf { state != ENTRY_STATE_UNDECLARED } }
    CompositionLocalProvider(
      LocalEntrySections provides sections,
      LocalEntryDeclaresState provides (declares || LocalEntryDeclaresState.current),
    ) {
      Box(incoming.applyGenerated(modifier, this)) { content.Render(this) }
    }
  }
}

/**
 * The sections of one retained entry (NF5 B0b, SHOW_BEFORE_COMPUTE.md 3.5). A section registers with the nearest
 * enclosing entry (the entry provides this through [LocalEntrySections]) when it is COMPOSED under it, in the
 * composition itself and not in an effect, so a section the guest attached in the same batch as the chrome is known
 * before that frame is drawn; it unregisters when it leaves the composition (removed, or the entry is). The host never
 * walks a widget tree and uses no reflection.
 *
 * The rule: a registered section holds its entry [EffectiveState.Pending] until its own [ComposeUiExtraEntrySection.contentEpoch]
 * equals the entry's declared epoch. An entry with no registered section behaves exactly as B0's. A section that is
 * not composed holds nothing, and a section that registered and is later detached stops holding it. What the host
 * cannot do is time a section that stays attached and never sends its epoch out: that entry stays Pending, exactly as
 * an entry whose chrome root never reaches the declared epoch does in B0 (the guest's state wins: it drops or
 * re-declares the entry).
 *
 * **Sections must not be lazy.** A section inside a lazy item (a `LazyColumn` row) composes during MEASURE, after layout
 * chose the entry to place: scrolled onto a `Shown` entry it joins late, so the entry is drawn for one frame with the
 * section at 0 and then goes `Pending` until the section's epoch arrives. That is the late-section hazard (SECTIONS.md,
 * B2 requirement 4), and the host does not fix it: a section is a direct part of the chrome from the skeleton's first
 * apply, and a list kind's rows live inside ONE section. Pinned by `aSectionComposedByALazyItemJoinsLateAndHoldsTheShownEntryPending`.
 *
 * Each composition of a section is its own registration object, so a section composed twice (or its group recreated in
 * one pass) is never unregistered by the end of the other.
 *
 * **The back-press window.** Between a batch that adds a section and the next composition the section is not registered
 * yet; a back press in that window can pick an entry below whose new section is behind, and is sent to the guest as the
 * back target. The entry is never drawn (layout decides from the composed state), so the window shows nothing wrong; the
 * guest answers the back with its own state.
 */
internal class EntrySections {
  private val registered = mutableStateListOf<SectionRegistration>()

  fun register(registration: SectionRegistration) {
    if (Snapshot.withoutReadObservation { registered.none { it === registration } }) registered.add(registration)
  }

  fun unregister(registration: SectionRegistration) {
    registered.removeAll { it === registration }
  }

  /** Whether every registered section carries [epoch]. A section's 0 is "not composed yet" and never matches. */
  fun allAt(epoch: Int): Boolean = registered.all { it.section.contentEpoch != 0 && it.section.contentEpoch == epoch }
}

internal val LocalEntrySections: ProvidableCompositionLocal<EntrySections?> = compositionLocalOf { null }

/**
 * The visit of the KIND entry whose content this is: its declared epoch, which the guest changes at every bind and every park. Null
 * for an entry of no kind (never parked: nothing to reset) and outside a retained container. A host-owned scroll state reads it
 * (`K_LazyListStateWire.toCompose`) and starts again at the wire's initial position when it changes, so that a parked entry's list
 * does not open the next item at the previous item's scroll position (NF5 B2, S1_USAGE "Lists in a prepared entry").
 */
internal val LocalEntryVisit: ProvidableCompositionLocal<Int?> = compositionLocalOf { null }

/** One composition's registration of [section] in [sections] while this is remembered, abandoned compositions included. */
internal class SectionRegistration(
  private val sections: EntrySections?,
  val section: ComposeUiExtraEntrySection,
) : RememberObserver {
  init {
    sections?.register(this)
  }

  override fun onRemembered() {}

  override fun onForgotten() {
    sections?.unregister(this)
  }

  override fun onAbandoned() {
    sections?.unregister(this)
  }
}

/**
 * `ExtraEntrySection`: a section of a state-declaring entry, composed by a separate guest composition. Transparent: it adds
 * no layout of its own.
 */
internal class ComposeUiExtraEntrySection :
  ExtraEntrySection<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  /** The epoch the section's content was composed for; 0 until the guest has composed one. */
  var contentEpoch: Int by mutableIntStateOf(0)
    private set

  override fun contentEpoch(contentEpoch: Int) {
    this.contentEpoch = contentEpoch
  }

  override val content: ScopedChildren = ScopedChildren()

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val sections = LocalEntrySections.current
    remember(sections) { SectionRegistration(sections, this) }
    Box(incoming.applyGenerated(modifier, this), propagateMinConstraints = true) { content.Render(this) }
  }
}

// The wire values of `ExtraRetainedEntry.state`: the schema's `ENTRY_STATE_*` constants (the host module does not
// depend on the schema; a jvm test compares them).
internal const val ENTRY_STATE_UNDECLARED: Int = 0
internal const val ENTRY_STATE_SHOWN: Int = 1
internal const val ENTRY_STATE_RETAINED: Int = 2
internal const val ENTRY_STATE_PREPARED: Int = 3

/**
 * An entry's state as the host applies it (NF5 B0, I14): the declared state once its content agrees with
 * it, else [Pending]. Only [Shown] and [Retained] entries can be drawn or be back targets.
 */
internal enum class EffectiveState(val drawable: Boolean) {
  Shown(true),
  Retained(true),
  Prepared(false),
  Pending(false),
}

/** NF5 B4b: how often the container laid out, measured and placed an entry, and how many frames its reveal loop asked for. */
internal class RetainedCounts {
  var layouts = 0

  /** How many times the container's own content composed (its first composition and each recomposition). */
  var compositions = 0
  var measured = 0
  var placed = 0
  var framesAsked = 0

  /** How many times the reveal's own back callback was registered on the host's dispatcher (the platform's binder calls on Android 33+). */
  var revealBackAdds = 0

  /** The index of the entry the last layout placed, -1 if none: what is on screen. An index, so no state is read in placement. */
  var placedIndex = -1

  /** Whether the entry the last layout placed was an inert shell. */
  var placedInert = false
}

private class InputActive {
  var active: Boolean by mutableStateOf(false)
}

/** `ExtraContentEpoch`: the content root of a state-declaring entry. Transparent: it adds no layout. */
internal class ComposeUiExtraContentEpoch :
  ExtraContentEpoch<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  var epoch: Int by mutableIntStateOf(0)
    private set

  override fun epoch(epoch: Int) {
    this.epoch = epoch
  }

  override val content: ScopedChildren = ScopedChildren()

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    Box(incoming.applyGenerated(modifier, this), propagateMinConstraints = true) { content.Render(this) }
  }
}
