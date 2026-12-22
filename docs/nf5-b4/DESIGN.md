# NF5 B4: the host half of the reveal, cut into slices (draft, 2026-12-22)

Sources: [SHOW_BEFORE_COMPUTE.md](../SHOW_BEFORE_COMPUTE.md) 3.2 (the protocol), 3.5 (the row "The reveal"), 3.6, I4b, I12, I13,
I14 and section 9's B4 row; [nf5-b2/DESIGN.md](../nf5-b2/DESIGN.md) 5 and 8.1; the merged guest half (`KeliverNavReveal.kt`,
`entry/RevealEngine.kt`, `RevealEngineTest`); the container (`keliver-compose-core-composeui`'s `Retained.kt`); the
prototype (gatea jvmTest `b1/B1Host.kt`, `B1RevealProtocolTest`, `Wire.kt`, `RetainedRevealTest`).

**The rule for every slice:** it merges alone, and an app without reveals (no kinds, no `revealsPrepared` row, or a host without
`keliver.nav.reveal@1`) is exactly as before: the same wire, the same drawing, the same back. **No template declares
`reveal@1` until B4f** (a feature nobody declares changes nothing); B4f declares it (4f below; on Android that also gives the
container the activity's back dispatcher).

## 1. The slices

| Slice | What | Files | Tests (from) | Days | Needs |
|---|---|---|---|---|---|
| **B4a** (this PR) | the wire (extras level 6: `reveal`, `cancelReveal`, `revealLive` events; `revealAnswers`, `revealAck` properties; all with defaults); feature `keliver.nav.reveal@1` (requires `retainedContainer@2`), declared by no template; the guest's public seam (`KeliverNavRevealWire`, `KeliverNavRevealEvents`, `KeliverNavRevealFrame`) and `CoreKeliverNavFrame` carrying it; the host's **state machine as a plain class** with an injected clock: `Revealed`, `Binding`, `Declining`, `Cancelled`, one token, `REVEAL_LIMIT`, `CANCEL_LIMIT` (paused while stopped), the ack's end condition, reset | `Extras.kt` + `core-extras.lock.json` (generator), `KeliverHostFeatures.kt`, keliver-nav (`KeliverNavReveal*`, `KeliverNavHost`), keliver-nav-core-frame, core-composeui `RevealStateMachine.kt` (internal, drawn by nobody) | the host half of `B1RevealProtocolTest` (I12's fake-clock rows, I13's protocol rows, I14's `Cancelled` rows) as machine tests; the answer in the entry state's batch over the real protocol; golden wire; both-ways compatibility; four mutations | 1.5 | S6 |
| **B4b** | the container draws and takes input from the machine: the revealed (Prepared) entry placed inert, pointer events below it consumed, the indicator slot, `Cancelled` draws the entry shown at the tap (**`Declining` keeps the shell until what replaces it is effective**, as 3.2's "After a decline" and the prototype do: the first brief was wrong and the review agrees), the `Pending` override (N1), the frame loop that resolves, the host's lifecycle into the machine (**read from Compose Multiplatform's `LocalLifecycleOwner`, which Android and iOS both provide: at least STARTED is started; no public API, no seam, no template work**) | `Retained.kt` (placement of a measured Prepared entry) | `RetainedRevealTest`'s drawing rows, I14's two orders with their own frames, I4b, "taps on the shell", "unrelated batch", "entry removed" | 1.5 | B4a |
| **B4c** | the click: `Modifier.revealsPrepared(kind)` (a schema modifier, extras level 7), `LocalRevealTarget`, the host's dispatch of the click event sends `reveal(t)` and the click in ONE Zipline task (`UiEventSink.sendEvents`, `keliver-treehouse-host`); keliver-nav emits the modifier only where the host declares the feature | schema, generator (the click event per widget), `TreehouseAppContent.kt`, keliver-nav | non-clicks (scroll that cancels the press, long press, disabled row, trailing button), the two-finger tap, the one-task order, **a tap with no `sendReveal` skips the reveal** (`revealTap` returns `Skipped("unsupported")`, changes nothing: B4b's guard, an ordinary click, nothing sent), **a click that arrives while an entry is inert (`Skipped("outstanding")`: a keyboard, TalkBack, which send no pointer events the container could consume) must be DROPPED by B4c's dispatch, not passed on to the guest**, **B1's case "a bind refreshes a click lambda"** (the row's click handler is the newest lambda after a rebind, not the one the reveal was wired with) | 1.5 | B4b |
| **B4d** | back and the code swap: the reveal's back callback registered in the click handler with the container-level holder, the held back, release at `CANCEL_LIMIT`, `revealBack()` (**`KeliverNavBackButton` calls it**, in keliver-nav, with its own test), **the target of a back that is dispatched again** (`RedispatchBack`: the guest's own callback if its last reported back state is enabled, else the activity: the seam and a test for each), reset on a swap (no re-add on a new composition: nothing survives a recreation, 2.5) | `Retained.kt`, the host back dispatcher seam, `KeliverNavBackButton` | back at 0/20/80/200 ms, two backs within 100 ms, the guest killed / code swapped at 50 ms and between click and composition, **after a recreation in each state: no inert shell, no held back and no callback left behind** | 1 | B4c |
| **B4e** | accessibility: one busy "Loading" node, a live region from 500 ms, `paneTitle` at the bind, the heading first in traversal order; iOS `accessibilityPerformEscape` and `.screenChanged` | `Retained.kt`, the iOS host seam | I13's accessibility row (traversal order, not focus); **a focused text field in the list loses focus and the keyboard closes at the reveal (the list becomes unreachable), and focus is not given back on `Cancelled`: decide whether it is** | 0.75 | B4b |
| **B4f** | telemetry (`nav.revealDeclined/Skipped/Timeout`, `cancelTimeout`), the guest's debug failures (`otherKind` fails loudly, `lateBind`), the **template declaration of `reveal@1`** | `KeliverHost` listener, templates, `HostFeaturesTemplateTest` | counts per rule; H0's host-feature test | 0.5 | B4d, B4e |
| **B4g** | the iOS simulator check: reveal, back through `revealBack()`, escape, on `ios-host.yml` | the iOS workflow and host | I13's "on the iOS simulator" rows; **does iOS keep drawing frames while the scene is inactive (`ForegroundInactive`: the app switcher coming up, a system sheet)? B4b counts the limits then (started = lifecycle at least STARTED), which holds only if it does** | 0.5 | B4f |
| | **Total** | | | **7.25** (plan: 6; about ±1.5) | |

B4a takes more than half of what the prototype proved (the protocol and the state machine); the rest is the real container and
the host's edges, where the prototype was test code. The overrun is B4c (the click's per-widget event) and B4b (placing an entry
the container only measures today).

## 2. Where 3.2 and the merged guest half disagree (B4 decides each; none needs the owner)

1. **`revealAnswers` and `cancelAcked` are "a property of the container" (3.2).** They are two **JSON-in-string** properties
   (`@jsonShape`, locked as text, U68), as 511's `actions` is: typed lists would need a codec module the guest and the host share, and
   they do not share one (each keeps its own copy of the `ENTRY_STATE_*` constants). One property per message kind, answers and ack.
2. **`publish` (S6) is not needed on the wire.** `KeliverNavReveal.wire` is snapshot state the container's composition reads; B4a
   leaves `RevealChannel.publish` internal and unused by production.
3. **The guest checks `reveal@1` AND `retainedContainer@2` itself.** 3.2 says a host declaring `@1` without `@2` "is treated as
   declaring neither"; the check is `[KeliverHostFeatures.missingRequirements]` in keliver-nav, not in the host.
4. **The merged engine ignored `reveal(t)` where kinds are not active (`!kinds.active`), so no answer was ever sent.** Changed in the
   B4a review: the guest answers EVERY token (3.2), with kinds inactive `Decline(noNavigation)`, at once (`RevealEngine.reveal`, a
   test). The answer travels only while the container is emitted through `RevealStack`, which needs active kinds, so for a guest that
   just dropped its kinds the host's `REVEAL_LIMIT` is still the bound (I12); the host never sends a token to a guest without a
   `revealsPrepared` row, and **B4c's `tap` skips the reveal when the container has no `sendReveal`** (it is null where the host or
   the app lacks the feature or the kinds), so no token is sent that nobody could answer.
5. **"Kept with `TreehouseAppContent`" (3.5, M6): not true; decided 2026-12-22.** A rotation disposes `TreehouseContent`
   (`TreehouseContent.kt:273-277`), which closes the binding, and `TreehouseAppContent.unbind` cancels it (`:200-206`; `initView`
   requires `!initViewCalled`). So the widgets, the machine and the guest's content are all new after a recreation of the activity or the
   scene. **Decided (the maintainer): a reveal does not survive a recreation. It ends with the old view, the new view starts with no
   reveal, and nothing is held for it** (the machine is the container widget's, so "reset" needs no code; the process-wide token counter
   keeps a new machine from repeating a token). The one case a user can notice: a back pressed during a reveal, then a rotation before
   the guest's ack, may show the detail again (the new guest content restores a stack that still holds it). SHOW_BEFORE_COMPUTE 3.2 says
   so (M1's re-add and M6's survival are gone); B4d tests what can be tested (its row).
6. **`sendEvents(first, second)` does not exist** (`TreehouseAppContent.kt:634` sends one event per launch): B4c adds it.
7. **The debug failures** (`otherKind` fails loudly, `lateBind`) are in no slice of B2 (nf5-b2 8.1): B4f.

## 3. What the prototype did that the production container cannot

- **Test-code identity:** the prototype read an entry's state from its key string and found the reveal target in a `HashMap<Widget>`;
  production has typed properties and `LocalRevealTarget`.
- **One-task send** by collecting events in the sink (`collecting`); production needs the real `sendEvents` (B4c).
- **Placing a Prepared entry:** the prototype's container measured and drew whichever entry it chose; production measures only the
  shown entry plus idle-measured Prepared ones and **never places** the latter (`Retained.kt`): B4b adds a placement path for
  the revealed one and keeps it out of semantics, hit-testing and focus.
- **Time:** the prototype's `withFrameMillis` loop and its test clock; production reads the clock the machine is given (B4a) and the
  stop/start signal from the host's lifecycle (Android `ON_STOP`, iOS scene state), which differ.

## 4. What an app author writes that Compose does not have (the owner's main goal)

B4a: **nothing.** B4 as a whole: `Modifier.revealsPrepared(kind)` on a row that opens a declared kind (B4c, opt-in per row, absent
means no reveal) and, only in a custom shell with its own back button, `Modifier.revealBack()` (`KeliverNavBackButton` does it itself);
the kind declaration itself is B2's. No other app code changes.

## 4b. What B4b decided (2026-12-22)

- **`Declining` draws the shell, not the entry shown at the tap.** 3.2 and the prototype keep the shell inert until what replaces
  it is effective ("no list frame shows between"); only `Cancelled` (and an entry removed by the guest) draws the entry shown at the
  tap. `display()` in `Retained.kt` is the one function that says so, and `aDeclineForAnotherKindKeepsTheShell...` pins it.
- **Input is consumed at the event, not from a modifier composed for it.** A modifier added when the state turns inert would wait
  for the next frame, and H4's second finger lands in the frame of the click. The container's one pointer handler (already
  there for the idle-measure rule) consumes at each event **what is DRAWN inert** (`display().inert`, not the machine's `inert`:
  the machine is inert while the list shows live when its entry was removed, or a declined shell is gone), and the changes of
  every finger that was down when the tap came, until it lifts (a finger on row B before the tap sent nothing while inert, and
  its lift would click the list or the live entry). A scrim over the inert entry keeps a finger that goes down later from
  reaching it (a node that takes a hit keeps its siblings out of the hit test). The scrim and the indicator are a **sibling layer of
  the entries**, after them, not a child of the entry's slot: the entry's constraints and size do not change at the tap.
- **The indicator is a default, no slot.** `revealIndicator` as a slot would be a schema member (extras level 7+); nothing asks for it
  yet. It is a thin indeterminate bar at the top of the shell, from `REVEAL_LIMIT` less 300 ms or at once at a press.
- **The started signal is the host's own lifecycle owner, no public API.** The container reads `LocalLifecycleOwner` (already on the
  module's classpath through Compose UI; no artifact is added to any pom) while a reveal is outstanding: at least `STARTED` is
  started (`ON_PAUSE`, a dialog over the activity, does not stop; `ON_STOP` does). Android and iOS both provide an owner, so no template
  feeds anything. (The first cut had seven public symbols, `HostStarted` and its two seams; they are gone.) `revealTap` with no
  `sendReveal` (a guest without `reveal@1`) returns `Skipped("unsupported")`.
- **After `CANCEL_LIMIT` the loop stops asking for frames.** A released `Cancelled` keeps the list until the guest's ack (N3), possibly
  for ever; it resolves again only when the ack or an entry changes.
- **What is left for later slices:** a list still flinging under the shell keeps scrolling during the reveal's frames (B5 measures it
  on the A12; B3's input signal is the fix if it matters); mouse wheel and hover are consumed while inert; a parent pager is blocked
  while inert; the shell starts no nested scroll. A focused text field and iOS's inactive frames are in B4e's and B4g's rows.
- **The container never sends `reveal(t)`:** that is B4c's one task with the click. It sends `cancelReveal` and `revealLive`, and
  hands every effect to `revealEffectSink` (B4c, B4d, B4f).

## 4c. What B4c decided (2026-12-22)

- **Where the host decides "this click reveals": at the click's own lambda (option (a), restricted to two lambdas), not in the event
  sink (option (b)).** The sink sees `(widget id, event tag, arguments)`. To tell the row's click from its long press, its trailing
  button's click, a checkbox or a scroll it would need (1) a widget-by-id lookup the sink does not have, (2) a generated table of which
  event tag is each widget's `onClick`, and (3) the handle of the row's `clickable` modifier, which only the modifier chain knows; and
  it would serialize every event on the UI thread to read its tag. The generated renderer already holds the exact lambda Compose calls
  for a real click (never for a press a scroll cancelled, a press that left the row, a disabled row, or a tap on a child), so it wraps
  just two of them: the `clickable` modifier's `onClick` and a widget's own `onClick` event, in `RevealClick.click`
  (`RevealClick.kt`). A widget with no mark gets the handler itself (`revealingClick` returns the same lambda instance, so Compose
  sees no change); finding that out allocates nothing (`markOf` scans the chain with one shared non-capturing lambda, and
  `revealOf` reads the list `applyGenerated` already collected, by index; `RevealClickAllocationTest` counts bytes). Only a group
  that lists `RevealsPrepared` in `extraModifiers` (core) is emitted this way.
- **Groups with no hook** (review of #552): a marked widget of any group that does not list `RevealsPrepared` never reveals, and the
  mark travels for nothing. Today: **`gatea`** (the Gate A profile: 20 click handlers; not a shipped group) and
  **`material3-overlays`** (3: its menu items). `coil`, `icons-*`, `values`, `root`, `pickers` and `llms` have no click. The
  generator prints a note for such a group when it generates (`revealHookNote`, tested), so adding a group with a click names it.
- **The one task is `EventBatch.together`** (keliver-widget), not `UiEventSink.sendEvents(first, second)`: the container, in
  keliver-compose-core-composeui, cannot reach the sink (protocol-host is not a main dependency of the renderer module). A sink that
  can send several events in one task takes them from the open batch (`TreehouseAppContent`'s bridge does, one `launch`); one that
  cannot sends them in order, one by one, which is what every other host did already. `EventBatch` is behind `@RedwoodCodegenApi`
  (infrastructure, not for apps) and `isOpen` is internal. **The proof is at the real Zipline dispatcher**
  (`FrameTapWiringTest`, `TreehouseTester(wrapZiplineDispatcher = …)`): two events of one batch are ONE dispatch; without
  `sendTogether` it is two and the test fails. Each event of the batch is delivered on its own (`deliverEach`): a guest that throws on
  `reveal` does not take the click with it, and the first failure is rethrown after the last event.
- **A click that arrives while an entry is inert is DROPPED** (`clickWithReveal`: `Skipped("outstanding")` and the machine inert, in
  `Revealed`, `Binding` or `Declining`): a keyboard's Enter or a screen reader's click sends no pointer event the container could
  consume. In `Cancelled` (not inert) it goes to the guest: H4's re-tap after a back. **An unmarked widget under the shell cannot send
  a click at all**, so no drop is needed for it: its list entry is not placed (no pointer event), its slot has no semantics while the
  shell is inert (no screen-reader or switch click) and refuses focus (no keyboard Enter); a test reads the merged tree.
- **The entry's kind is a modifier of the entry (`ExtraEntryKind`, tag 520), not a property.** 3.2 says "that kind's entry" but nothing
  on the wire named it. A property of `ExtraRetainedEntry` would be sent, as its default, with every entry of every app (the generated
  composable sends defaults), breaking "an app without reveals sends the same bytes" (`RevealWireGoldenTest` caught it). The marker is
  sent only where the host declares `keliver.nav.reveal@1`, on the entries of kinds.
- **`revealsPrepared` is an ORDINARY function** (`Modifier.revealsPrepared(kind)` in keliver-nav-core-frame), not `@Composable`: it
  works in a plain helper, in `remember { }` and in a chain built outside composition (a test for each).
  `LocalKeliverNavRevealsPrepared` is deleted (it was never released). It keeps one check, `kind.revealable`: a kind declared
  `revealable = false` is not marked (the modifier comes back unchanged) and a debug line says so once per kind. The feature check
  it used to do was redundant: the extras@7 manifest gate means a host that accepts the bundle knows tag 519, and a host without
  `reveal@1` has `sendReveal == null`, so the click goes alone. **Bytes on a host without the feature:** one element per marked row,
  tag 519 carrying the kind's id (a short string), nothing on the entries (the kind marker, tag 520, is sent only where the host
  declares the feature); the host draws nothing from it and sends the click alone, as before (tested: the same bounds, one task of
  one event). The two wire functions (`revealsPreparedWire`, `entryKindWire`) are behind `@RedwoodCodegenApi` as well as
  `KeliverExperimentalApi`: an app cannot call them.
- **The guest binds the key the reveal NAMES** (`KindController.tryBind`: the entry of the kind whose key the outstanding token
  revealed, else the kind's first). The host picks the prepared entry in its container's order and the guest's list may order
  differently; tested with two entries of one kind in both orders, and a parked and a prepared one. A row whose click opens another
  kind is reported on the guest, loudly, once per pair (kind on the row, what the click opened): the guest does not see which row.
- **A press is "a click" exactly when Compose says so.** A long press on a `clickable` with no long-click handler still ends in
  `onClick` in Compose, and so reveals here; the schema has no `combinedClickable`/`onLongClick` today, so "a row with a long-press
  handler" cannot be written yet. The `combinedClickable` click is not wrapped (it does not exist in the schema).
- **A marked row inside a kind's own content (a sub-composition)** finds the container through `LocalRevealHost`, which the
  container provides around each entry's content; the kind's content is composed under that entry, so it works the same way (tested:
  `aMarkedRowInsideTheKindsOwnContentReachesTheGuest`). B1's case is tested for real: a click inside the detail after the bind runs the
  lambda that captured the bound route, not the shell's.

## 4c2. What the editor does with the marker (B4c editor slice, 2026-12-22)

- `.revealsPrepared(Kind)` is a hand modifier in portal-ingest (`HandModifiers`, key `revealsPrepared#519`, one argument of kind
  `kindref`): read as ONE element of the chain, in its place, its argument kept AS WRITTEN (a bare name, `Lit("s")` in the document,
  written without quotes). Any other argument and a second marker in one chain stay RawCode with a reason. No new schema; the tag 519
  is the wire element the guest sends on the row (`ExtraRevealsPrepared`); 520 is `ExtraEntryKind`, another element, on the retained
  entry.
- Every other element stays editable: an edit of another property, adding or removing another element, moving the row and undo all
  go through the ordinary chain write-back, which leaves the marker's text alone. Deleting the marker is an ordinary edit.
- The canvas draws the row as if the marker were not there (`applyHand`).
- **Not in this slice: ADDING a marker from the editor** (needs a kind picker over the file's `KindDeclaration`s, a property row
  for a `kindref`, and the import `dev.keliver.nav.core.revealsPrepared`): about 0.5 agent-day.

## 4e. What B4e decided (2026-12-22)

- **The one node is an indeterminate progress bar, with no text of ours.** The core group has no "Loading" text (its progress
  indicators carry none), and Compose's own localized names are not reachable from common code (`Strings` is internal to Material 3). A
  node with `ProgressBarRangeInfo.Indeterminate` is named by the platform in the user's language (Android: "In progress"), so the
  host adds no string. Compose has no "busy" property; an indeterminate progress bar is what it has. **What VoiceOver says for it is a
  phone check** (B4g), not a promise. The node sits on the scrim layer (`InertLayer`), the sibling of the entries: the shell's own nodes
  (`clearAndSetSemantics {}` on the slot) and the list shown at the tap (a hidden slot) stay out of semantics, so a reveal is ONE node
  in every frame from the tap to the bind.
- **Polite live region from 500 ms** (`REVEAL_LIVE_REGION_DELAY_MS`, from the machine's own clock, the one the limits read): a
  reveal that goes live sooner never queues an announcement behind the pane's title.
- **`paneTitle` (review, 2026-12-22): keliver-nav now emits it.** `KeliverNavKind.paneTitle` is `(() -> String)?` (no route argument).
  `KeliverNavKindFrame.EpochRoot(epoch, paneTitle: String?, content)` takes it; `KindStack` passes `kind.paneTitle?.invoke()` only while
  a route is BOUND to the entry (never for the shell or a parked entry, whose route is null, and the lambda is not called for them);
  `CoreKeliverNavFrame.EpochRoot` puts `Modifier.semantics { paneTitle = it }` on `ExtraContentEpoch`'s modifier. The wire had the
  carrier already (`SemanticsPropertyReceiver.paneTitle`, lock tag 934): no schema change, and a kind without a `paneTitle` sends exactly
  what it sent before (`kinds-container2.golden`). The title is in semantics in the frame the bound content goes live, so Android sends its
  window-state change then, once per visit; tested over the real protocol (`RevealPaneTitleTest`: once per visit, none for the shell or a
  parked entry, each later visit once, the pane is one node through the visit). **One or the other:** an app that sets its own
  `paneTitle` on the screen's root, or a `cachedFrame` marker's, gets two pane events and two announcements; use the kind's `paneTitle`
  or your own (said in `docs/nf5-b2/S1_USAGE.md`).
- **The heading is first in traversal order** is the app's (`Modifier.semantics { heading() }` on the title, first in the layout, which
  is Compose's default order); the container adds no node before it (the layer is gone when the entry is live), and a test pins that.
- **Focus: a focused field loses it at the reveal and gets it back, if Compose can name it.** The slot already cleared focus when
  unreachable (B4b), which closes the keyboard. Now the slot's focus group (`FocusRequester.saveFocusedChild`) remembers which child had
  it, only when a reveal is what made the slot unreachable, and `restoreFocusedChild` gives it back **in the frame the list is drawn again**
  (after that frame's layout, `onGloballyPositioned`), for `Cancelled` and for a decline that returns to the list. It is not given back
  when the reveal ends with the detail live, nor on a later ordinary return to the list: that is what happened before (a hidden entry
  loses focus for good). The keyboard is kept as it was: if it was up at the tap it is left up; if not, the platform's controller hides it
  after the focus returns (the hide in the same frame is a phone check). **The rule is: the exact field, or nothing; never another
  field, never a container; never when something else took the focus meanwhile.** Where it is given back and where not (tests:
  `RevealFocusWhereTest`; Compose 1.12's `restoreFocusedChild` asks only the group's own direct focus child):

  | The field that had focus is | Focus after a cancel |
  | --- | --- |
  | a text field or a focusable row, a direct child of the entry's layout (`Column`, `Box`) | **that field** |
  | in a `Column` with `verticalScroll` | nothing |
  | in a `LazyColumn` (text field or row) | nothing |
  | in a nested focus group (`Modifier.focusGroup()`, alone or holding both fields) | nothing |
  | a row reached with Tab (hardware keyboard), direct child | **that row** |
  | a row removed during the reveal | nothing |
  | a lazy row scrolled away (not composed) | nothing |
  | nothing had focus | nothing |
  | something outside the container (a search bar) took focus during the reveal | nothing is taken from it |

  Seeing "nobody took it": while a reveal makes the focused slot unreachable, focus moves to one 1 dp node with no semantics in the
  scrim layer (`FocusSentinel`, the keeper's), so a focus that moves to anything else is seen as an event, and nothing is restored
  then. The layer's own removal also ends its focus; that is told apart by asking the machine (`drawnInert()`), not the node. The
  keeper, the slot's requester, its position callback and the sentinel exist only for a guest that can reveal (`reveal@1`); an app
  without reveals has none of them, and its dump (semantics, focus, Tab order) equals one recorded from the container as B4b left it
  (`RevealNoRevealBaselineTest`, goldens under `no-reveal/`). `revealing` is derived, and a reveal recomposes the container at the tap,
  once when the live region starts and at the end, in no frame between (`RetainedLayoutCostTest`).
- **Clicks while inert:** nothing is reachable. The one node has no click, the shell and the list are not in semantics, and a click
  that still arrives is B4c's to drop (`Skipped("outstanding")`).
- **iOS, the Kotlin half.** The one node has the `dismiss` semantic action, which runs the reveal's back (`revealBack()`): that is the seam
  for `accessibilityPerformEscape`, IF Compose Multiplatform maps VoiceOver's escape to `Dismiss` (to confirm on the simulator, B4g). It is on
  every platform because common code cannot tell iOS from Android here: on Android TalkBack lists "Dismiss" on the loading node for the
  second or less it exists, and it cancels the reveal, as back does. A template-free `.screenChanged` needs the bind's frame as a signal:
  the container already hands `SendLive` to `revealEffectSink` in that frame (B4b), so B4f's host listener posts `.screenChanged` when it
  hears it, never at the reveal. The dismiss action answers what `revealBack()` answered (a stale node's escape is `false`).
- **Names for B4d and B4f.** Escape: `revealBack()`, through the one node's `dismiss`. `.screenChanged`: `announceScreenChanged()`
  (`FrameHandOff.kt`, internal) on `SendLive`, posted after the bind's frame is DRAWN (as A4b's `swapDrawn` does), or VoiceOver may read the
  old tree. `revealEffectSink` is internal, so B4f needs a seam for it.
- **Phone checks for B4g.** (1) A node with no label on iOS: is it an accessibility element at all? If not, the host supplies a label (then
  both the announcement and the escape depend on it). (2) A live region whose content did not change: does TalkBack speak when only the
  flag flips at 500 ms? (3) The keyboard on a window that is not edge-to-edge: `WindowInsets.ime` reads 0 there, so "the keyboard was up"
  is unknown and the keyboard is hidden after a restore. (4) `TextFieldState` fields: the keyboard opens asynchronously and may open after
  the hide. (5) VoiceOver's name for an indeterminate progress bar and its escape reaching `Dismiss`.
## 4d. What B4d decided (2026-12-22)

- **The callback is registered by the tap's own call, on the dispatcher the container's last composition saw.** `applyRevealEffects`
  handles `AddBackCallback`, `RemoveBackCallback` and `RedispatchBack` in the container (the sink still hears them, for B4f). The
  dispatcher is captured in a `SideEffect` of the container's composition (a plain field), so the tap does not wait for a frame; the
  callback is the newest on it, so it is ahead of the guest's own callbacks and of the retained stack's own (which only goes away
  when the container next recomposes). A null dispatcher registers nothing: `revealBack()` is the back (iOS; a host that provides none).
- **The one seam of the redispatch is `redispatchBack()`**: the retained stack's own back if it can go back now (what its callback
  would take: the list has an entry below it with `hostBack`; in `Cancelled` computed from the entry shown at the tap), else `HostBackDispatcher.onBackPressed()`, which the platform's
  dispatcher gives to the newest ENABLED callback, the guest's own callback when its last reported back state is enabled, and to the
  activity when none is. DESIGN's first sentence ("the guest's own callback, else the activity") named two targets; the stack's own back
  is a third, for a list that is not the root, and is what a press on that list would have reached (a test each for the three).
- **A held back is dropped, never carried, when the container leaves the composition** (a code swap, the guest's death, a
  recreation, the view detached): `DisposableEffect(container) { onDispose { resetReveal() } }` removes the callback and resets the
  machine, so there is no call a swap has to make and no callback left; a new container starts with no reveal.
- **The shell's own back button needs the wire, so it takes extras level 8: `Modifier.revealBack()` = `ExtraRevealBack` (521).** An
  inert shell hears no pointer event, so the button cannot hear its own tap: the mark reports where the widget is (`onGloballyPositioned`,
  through `LocalRevealHost`), and the container's one pointer handler turns a tap, one finger down and up on the same mark while what is
  drawn is an inert shell, into `revealBack()`. Outside an inert shell nothing acts and the button's own click runs: in a live screen it
  is an ordinary back. The element has one member, `enabled = true`, because a modifier needs one to be locked by (an object modifier
  would send no member; not tried: the generator's handling of one is unwritten).
- **`Modifier.revealBack()` and `KeliverNavBackButton` are in keliver-nav-core-frame, not keliver-nav:** they need the core group's
  wire and its `IconButton`, and keliver-nav knows no widgets (the same reason as `revealsPrepared`). `revealBack()` is an ordinary
  modifier function, like `revealsPrepared` after the B4c review: the mark (`extraRevealBack`, the generated function; no hand-written
  wire function) always travels, and a host that does not reveal ignores it (tested). `KeliverNavBackButton(onClick, modifier,
  enabled, content)` is `IconButton` with the mark; `onClick` is the app's ordinary back (`nav.pop()`), which runs live. **They are
  for a custom shell only** (review 4): a screen on core's `TopAppBar` family writes nothing (next point).
- **Core's `TopAppBar`, `CenterAlignedTopAppBar`, `MediumTopAppBar` and `LargeTopAppBar`: the `navigationIcon` slot is the back
  button, decided by the host alone.** The generated renderer wraps the slot's content in `RevealNavigationIcon` (the generator does
  it, for a group that owns `revealsPrepared`, for the four classes): a `Box` that reports its place like a mark does. In an inert
  shell a tap on it is `revealBack()`; once live it is the app's ordinary button (its own click). No wire, nothing written by the
  app. **Whatever the slot holds counts: a menu icon in `navigationIcon` is back to the list during the reveal too** (tested): the
  shell is inert for a few frames, and the list is the screen the user was on. A screen that wants no such back writes no
  `navigationIcon`. Cost: one `Box` and one `onGloballyPositioned` for a top bar inside a retained container, none outside one.
- **The hit test** (review 5, 7): only marks composed in the DISPLAYED entry count (the container provides `LocalRevealEntry` around
  each entry; a hidden entry stays composed with the places it had), the target is clipped to the container, a finger that moved
  more than the touch slop from where it went down is no tap even if it comes back, `enabled = false` on the mark is honoured, and the
  container reports its own place (`onGloballyPositioned`) only when the guest can reveal (`sendReveal != null`).
- **The reveal's callback stays ahead of the guest's (review 2).** The guest's callbacks reach the host dispatcher late and the newest
  enabled one wins, so a `BackHandler` that composes in the bound detail would get ahead of a callback added once at the tap. The
  dispatcher interface cannot say whether something newer is ahead, so the container adds it again **once per host frame while it is
  registered** (`resolveReveal`: a guest batch is applied between two frames), for at most the reveal's own limits (1 s each); one
  `remove` and one `add` on a list. When the dispatcher the container sees changes the callback moves to it; when it is none (the
  container's entry is hidden) it is removed, and a held back released then is dropped, as a swap drops it (the prototype's `attach`
  and `detach`, N4).
- **A back after the cancel is the list's own back (review 1).** In `Cancelled` the stack's back is computed from the entry shown at
  the tap, without the reveal: a back released at `CANCEL_LIMIT`, and every later one while the ack is awaited, goes to the entry below
  the list (the stack's own callback is enabled again from the release), and reaches the guest's callback or the activity only when
  the list is the root. Tested for both limits' paths, with and without an entry below, with and without a guest callback.
- **A held back released by the ack waits one host frame (review 3).** The guest's back state (`BackHandler(enabled = nav.canPop)`)
  travels on a flow of its own, not ordered with the ack's batch: at the ack the guest's callback on the host may still say "enabled"
  for a list that is the root, and its stale `pop()` would swallow the press. When the list has no entry below it, the dispatch
  goes one frame after the ack's, by which time the state has landed (a heuristic: the real latency is one Zipline round trip). At
  `CANCEL_LIMIT` the state is long fresh and the dispatch is at once. The rig has a real guest `BackHandler` whose state reaches the
  host on `flush()`, as `TreehouseAppContent.addOnBackPressedCallback` does it (late); the test fails without the wait.
- **Not done:** predictive-back animation during a reveal (see the PR: what happens today, costed). The marked widget is read by
  `RevealA11y` (B4e) from the same `revealBack()`; the container's `revealBack()` keeps its name.

## 4f. What B4f decided (2026-12-22)

- **The templates declare `keliver.nav.reveal@1` now, before B4g's simulator check** (question 1 of section 5 recommended after it).
  The slice was asked for it, and the declaration changes nothing until an app marks a row; the simulator check is still B4g's, and
  the iOS half (the escape, `.screenChanged`) is compiled but **not run** here. `HostFeaturesTemplateTest` holds both ways: the
  0.5 line declares it exactly when its `KeliverLine.kt` wires `KeliverRevealHost`, `KeliverReveal.kt` counts through
  `ProvideRevealReports`, the Android file provides `LocalRevealBackDispatcher` (no template provides `LocalHostBackDispatcher`) and the iOS file posts `.screenChanged`; the 0.4 line
  names none of it and the scaffolders copy `KeliverReveal.kt` only where the line has it (the 0.4 output is unchanged).
- **The seam from the container to the host is a composition local of a function type, `LocalRevealReports`, in core composeui**
  (`(name, kind, detail) -> Unit`: no new type), and `ProvideRevealReports(onReport, afterBindDraw) { }` provides it. The design said
  "`KeliverHost`'s listener"; that is wrong: `EventListener` is Treehouse's code-load listener (a load's events, on Zipline's thread,
  per app), and the container is UI, per content, in the host's composition. The counts are the template's: `KeliverRevealCounts`
  (one counter per `name[kind:detail]`, the tap-to-live times, **main thread, one map increment per report**), and one text line when the
  app goes to the background. They are not a `KeliverReport` (the host's report channel): its `reason` is a fixed category and its
  `detail` never leaves the device (W6), so the numbers would not have arrived anywhere; an app that wants them in its own telemetry reads
  `KeliverRevealCounts.line()` or calls `ProvideRevealReports` itself. In a debug or benchmark build each report is also a
  `KeliverTiming.mark`, **only where marks exist**: the text is built in the 0.5 line's own `timing`/`notiming` files
  (`PLATFORM_REVEAL_MARKS` is a constant), so a release build's report is its key, one map lookup and one increment. The counts line
  leaves the process through the template's `consoleLine` on iOS (never `NSLog` with a Kotlin string: it crashes; a test over the
  sources holds that) and `Log.i` on Android.
- **What is counted:** `nav.revealDeclined(kind, reason)`, `nav.revealSkipped(kind, reason)`, `nav.revealTimeout(kind, state)`,
  `nav.cancelTimeout(kind)` (the machine's own `Telemetry` effects, B4a, forwarded) and **`nav.revealLive(kind, ms)`**: the live reveal's
  tap-to-live time on the machine's clock (paused while the host is stopped, as the limits are), reported in the frame that saw the entry
  live. `RevealStateMachine` is unchanged.
- **`.screenChanged` after the bind is DRAWN:** `ProvideRevealReports` runs `afterBindDraw` in the first frame callback after the report (the
  report is made at the start of the frame that draws the bound content; the next callback is the first after it was drawn), as A4b's
  `swapDrawn` does. The test pins it (0 in the frame of the report, 1 in the next, once per live reveal). The iOS file posts
  `UIAccessibilityScreenChangedNotification` from it; Android passes nothing (the pane title, B4e). The escape gesture needs nothing
  more than B4e's `dismiss` action; what VoiceOver does with it is B4g's.
- **The reveal has a back seam of its own (review of #560, decided by the maintainer 2026-12-22).** Android gives the container the
  activity's back dispatcher through **`LocalRevealBackDispatcher`** (core composeui, `KeliverPlatformReveal.kt`; `null` for content
  composed hidden), which only `addRevealBackCallback()` and the redispatch read; NF1's host back (`LocalHostBackDispatcher`) stays null in
  the templates, exactly as before this slice, so a retained stack's back goes through the guest and an app that marks no row has no
  callback of the container's on the activity. (A host that provides only `LocalHostBackDispatcher`, the NF1 prototypes, still gives the
  reveal its back: the reveal reads its own local first and that one second.) Tests: `RevealStartTest` compares an app with a stack and no
  kinds, and one with kinds and no marked row, with a container given no dispatcher at all (main's behaviour): the same adds, the same
  backs to the activity and to the guest; and the reveal's back on its own local as in B4d.
- **The reveal's callback goes in again only after a guest batch.** B4d re-added it after every host frame of a reveal, which on Android 33
  and later is a register and an unregister of the platform's callback (two binder calls) in each frame. Now it is added in the tap's
  call and again in a frame whose container-visible inputs changed (the answers, the ack, each entry's key, state, epoch and applied
  content's epoch: `batchStamp()`), and straight after a stack callback of the container's own was added behind it on the same dispatcher.
  **What it cannot see:** a guest `BackHandler` registered by a batch that changes none of those. Closing it needs a "batch applied" count from
  `TreehouseContent` (about 0.5 day); `RevealBackReviewTest.sixtyQuietFramesOfARevealRegisterTheCallbackOnce` counts one registration over 60 quiet frames.
- **An app with kinds that marks no row costs what it did on main.** The container's reveal handle (`reveal`, `cancelReveal`,
  `revealLive`), its answers and ack, `onGloballyPositioned` and the pointer bookkeeping (all gated on the handle) and the entries' kind
  modifier (tag 520) start with the **first marked row**: `Modifier.revealsPrepared` calls `KeliverNavKind.noteRevealMark()`, and
  `KeliverNavRevealStackParams.started` (public, default true) tells the frame to set none of the five members until then; the frame's
  container is one call site, so the first mark sets them on the same node (nothing is recreated). `RevealStartTest` holds the bytes
  (the same as a host that does not declare the feature), the absent modifier node, and the wire starting on the same container. No wire
  change: the same bytes arrive, later. The first mark costs one batch (the five members and each kind entry's modifier).
- **The guest's debug failures.** `otherKind` was in B4c (reported once per pair); **`lateBind` is new**: after a `Decline(noNavigation)` of a
  kind's reveal, a navigation to a route of that kind within one second (the guest's injected `timeSource`, never the real clock in a
  test) reports once per kind, naming the kind and the delay. The guest has no debug or release flag: both are `reportDebug`
  (a console line and the controller's `debugErrors`, once per pair or kind), so "silent in release" holds only in that nothing
  repeats and nothing is sent anywhere. A reveal declined `noNavigation` for any other reason (a disabled row) is not followed by a
  navigation, so it never reports.
- **The host's `nav.parked(kind)` and `nav.disposed(kind)`: not done, costed.** The container would need to see an entry arrive in
  state Prepared after having been Shown or Retained (parked) and leave (disposed) with its kind (tag 520, there since B4c). `ScopedChildren`
  is shared by every container and has no insertion or removal hook; adding one, the diff of kinded entries per recomposition would be
  a cost in the hot path ("a counter" is the bar), and `leaked` is not on the wire (a property of `ExtraRetainedEntry`, sent with
  every entry's default, breaks the golden bytes, as tag 520's design note said: a modifier or an event, extras level 9). **About 0.75
  agent-day**: the hook and the counts (0.4), `leaked` as an entry modifier at level 9 with the guest's emit, the lock, the generator and
  the golden (0.35).
- **The reference app:** its `ItemKind` is `revealable = NF5_REVEAL_ITEM_ROW` (false, why in the source); the rows that carry the mark are
  hand-written in `logic/` (`RevealingRows`), used only when the flag is on, because `screens/inventory.kt` is the portal's file, compiled by
  several modules without `logic/`, and a mark names a kind. `nf5_kind` switches the flag on with the prepare flag: K1 to K5 are then the
  shell or the bound screen after a tap on a marked row; K6 is a back right after a tap and the row again; K7 reads the host's counts
  line. **What the rows cannot see:** whether the back arrived while the shell was up (the reveal on a screen that awaits nothing lasts
  tens of milliseconds, and `adb input` and XCUITest are slower than that), the shell's pixels (text only), VoiceOver's escape and
  TalkBack's dismiss, the iOS host's reveal at all until someone runs it on a simulator, and anything about a screen that does await
  data. None of it ran: no emulator or simulator here.

## 5. Owner questions (each with a recommendation)

1. **When do the templates declare `reveal@1`?** Recommendation: in B4f, together for Android and iOS, only after B4g's simulator check
   passes; until then no host offers it and nothing reveals.
2. **B4 is 7.25 agent-days, not 6.** Recommendation: accept; the overrun is the click's per-widget event and placement, not the protocol.
