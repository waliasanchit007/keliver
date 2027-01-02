# Drawings that follow an animation

`val sweep by animateFloatAsState(target)` read inside `Canvas { drawArc(sweepAngle = sweep, …) }` moves in Compose. In
Keliver 0.5.0 it compiles and jumps: the guest's value is the target, and a recorded number is a literal. This is how such a
drawing moves from 0.5.1, with nothing changed in the screen.

## The idea

The guest runs the block at several values of what it reads, compares the recordings, and sends **how each number depends on the
value** beside the still drawing. The host runs the animation, computes the numbers in its draw phase and replays. Nothing crosses
while it moves. This is the per-frame lambdas' method (design §37), applied to a whole recording.

## What works

| Read in the block | |
|---|---|
| `animateFloatAsState`, `animateDpAsState`, `animateColorAsState` | host, every frame |
| `updateTransition().animateFloat/Dp/Color`, `rememberInfiniteTransition().animateFloat/Color` | host, every frame |
| A gesture's per-frame fields: `SwipeToDismissBoxState.progress`, `requireOffset()`; `AnchoredDraggableState`'s | host, every frame |
| `Animatable` (guest-clocked), a pager's or a list's state | as in 0.5.0: ordinary state, recorded again when it changes |
| `animateOffsetAsState`, `animateSizeAsState` | not in the guest: a compile error. Use two `animateFloatAsState` |

**One value on its way at a time.** A drawing may read up to 16 such values, and follows the one that moves; the others count as
numbers where they stand. When two of them are on their way at once it shows their targets at once, says so, and follows again when
they have arrived. Give each value that moves at the same time **a `Canvas` of its own**, one over the other in a `Box`, or animate
one value and compute the rest from it. The reason is that sampling cannot be made safe there: what two values decide together
(`if (p > 0.8f && q < 0.2f)`) may hold between any number of trial runs, and no run says that such a condition exists. For one value the
runs are a sixteenth of its range apart, and the limit below is a true one. The form on the wire can say how a number follows two
values, so a later guest may do more on the same host.

**Arithmetic.** Any function of the value, because it is sampled, not parsed: `+ − × ÷`, `lerp`, `coerceIn`, `min`, `max`, `sin`,
`cos`, `sqrt`, an easing. `size` is a constant of the recording, as today. A colour works channel by channel: the value itself,
`copy(alpha = …)`, `lerp(colour, colour, p)`.

**A colour counts as one value.** Its four channels are sampled apart, and the drawing is then compared with the block at 17 or more
places on the colour's own way from where it was to its target (Compose mixes in Oklab, a straight line there). So
`if (c.red > 0.5f && c.blue > 0.5f)` is drawn right or refused aloud. A colour that goes to a **third** colour before it has arrived,
or through keyframes, leaves that line: it is refused aloud, and followed again after it has arrived. Turned round it goes back the way it came.

**`derivedStateOf`.** A derived value of an animated one is followed as the value itself: each trial run has a snapshot of its own, in
which the derived value is computed again, and which is then thrown away. Nothing else in the app sees it. A gesture's field behind a
`derivedStateOf` is refused aloud: compute from the field in the drawing itself.

**Control flow.** `if (sweep > 0f) drawArc(…)`, a colour that switches at 0.9: the block is cut where its commands change, and each
part has its own commands. At most 8 parts.

**Refused:** a loop whose count follows the value, text made from the value, several values on their way at once, a block that throws
in the animation's range, more than 112 trial runs for one recording (restarts included), a form that with the drawing is more than a
host reads (100,000 arrays and objects, 10,000 commands), state read in the block that changes on every frame. The drawing then stays
at the target, as in 0.5.0, and **says so once, in every build**, naming the place, the value, the reason and what to do. It never
throws: 0.5.0 screens with such drawings run today. After three refusals in a row it is not tried again; a cause that passes
(`Color.Unspecified` before a picture has given its colour) does not count. For state that changes on every frame it is tried again
after a second, and each time after a pause twice as long, up to a minute.

## The wire

The block's array stays the still drawing, byte for byte. One command follows it: `{"c":-52,"a":{"form":F}}` (`-51` is the
layer's form). `F`, `@form recorded-draw v1`, is closed: a host refuses an unknown key and draws the still drawing.

```
F       = {"v":1,"in":[INPUT…],"parts":[PART…]?}        no parts: nothing moves yet, but the host starts its animations
INPUT   = {"anim":<animated-ref>,"t":"f"|"dp"|"c","to":<target>} | {"remote":{"obj":…,"cls":…,"m":…}}
PART    = {"when":[[i,from|null,below|null]…]?,"do":[commands]?,"out":[MOVE…]?}      no "do": the still drawing's commands
MOVE    = {"at":[path to a number],"n":NUMBER} | {"at":…,"argb":[NUMBER×4]} | {"at":…,"xy":[NUMBER×2]}     (xy: a packed CornerRadius)
NUMBER  = 5 | {"i":x,"f":CURVE} | {"i":x,"j":y,"a":CURVE,"b":CURVE,"g":CURVE}                    (a(x) + (b(x) − a(x))·g(y))
CURVE   = {"x":[cuts…]?,"p":[PIECE…]}
PIECE   = [c] | [c,slope] | {"q":[c0,c1,c2,c3,x0,x1]} a cubic | {"s":[c,a,b,w,x0]} c + a·sin(w(x−x0)) + b·cos(w(x−x0))
```

At the checked values a curve is within 1/2000 of how far its number moves, and never more than 1/50 of a pixel off. Between them a
jump of a few hundredths of a pixel may be taken for a part of the curve. For a colour input `i` is `[input,channel]` (0 alpha, 1 red,
2 green, 3 blue). At rest the host draws the still drawing itself, to the last digit. Beyond the range sampled a curve goes on
straight.

**The range sampled.** For a value whose targets lie in 0..1 it is 0..1, so progress that comes in steps is fitted once. For any
other it is the targets so far; one that leaves them widens the range by as much again. On top comes what the animation adds outside
the targets: 5% and the overshoot for a spring, half the way for an easing that leaves 0..1; keyframes count as targets. When a new
animation goes further than the last one did (a tween there, a bouncy spring back), the fit is made again. A gesture's offset is
sampled to ±4096 pixels, a progress over its domain.

**Limits.**

- **The narrowest band of a condition that is surely seen is 1/16 of the range sampled**: `if (p > 0.85f && p < 0.98f)` for a value
  in 0..1 is seen, one 0.05 wide may not be (then it is not drawn while it moves). For a gesture's offset it is 40 pixels near 0 and
  grows outwards: 160 at 360, 1000 at 2000. What a number does inside so narrow a band counts too: a dip, or a jump and back.
- A condition that holds only where the value stands at its target (`if (p == 1f)`), or only where it sets off, is seen however narrow
  it is: both are always looked at. What is so at another single value (`if (p == 0.5f)`) is not.
- **When a value has arrived** is the guest's reckoning: one and a half times the animation's duration and 200 ms after the target
  changed (a spring's is worked out from its stiffness). On a phone told to animate slowly (Developer options) it may still be on its
  way when another value starts: the drawing then shows its target at once.
- A value first read while it is on its way, or read again after the drawing could not follow, is at its target at once: the host
  starts it at the first target it is told. That is said once, in every build. Read a value every time the drawing is recorded, also
  where nothing is drawn from it.
- An endless animation or a gesture stands still in a page's first frames, until it is known how the drawing follows it.
- On Kotlin/JS a condition such as `p >= 0.9f` may change one `Float` later.
- What the block captured, or state it reads, changed: the last fit is used again only if it holds at rest, at every one of the 17
  values and on both sides of each cut. A change that shows at none of these is as unseen as a narrow band.

## Compatibility

- **No lock level moves.** A new host feature, **`keliver.recordedDraw@2`** (it requires `@1`), says that the host evaluates the
  form. The guest asks at run time. Naming a new form raises no level (`FormsLock.withForms`).
- **A bundle that does not use this** sends the same bytes, has the same `keliver.compose`, and runs on 0.5.0.
- **A bundle that uses it runs on a 0.5.0 host too.** That host does not declare `@2`, so the guest sends exactly 0.5.0's bytes:
  the drawing at its target, correct at rest. It is not skipped by level, because a still drawing is right and a missing bundle is
  not. If the command reached such a host anyway, the host would skip it and report it.
- **An old bundle on a new host** never sends the command.
- **Limits of the form that a later guest may not pass:** 16 values, 16 parts, 512 pieces, 10,000 moved numbers. They may be raised
  only behind a new feature, and never lowered (`ValueLimitsAreNeverLoweredTest`).
- **How the form grows.** Never by a new version of `recorded-draw`: a form's version is part of the values lock, and raising it
  would raise the level of every bundle. A later grammar is a **new form with its own name and its own command tag**, asked for by its
  own feature (`keliver.recordedDraw@3`). Naming a new form raises no level. The guest sends the form the host declares, so a host
  with `@2` keeps getting this one.
- **`size` is not an input.** A new size records again, as for a still drawing: the old drawing shows until the host's report has
  come back. As an input it would be a second value that moves with the first (`size.width * p`), which a drawing does not follow, and
  two more sampled values in most drawings, on every open. If it is wanted, it comes as the new form above.
- **The host template** declares `@2` only when the Keliver libraries it is built with have it, so new tools do not make an app on
  the 0.5.0 libraries promise it.

## The message

Without `@2`, a debug build reports each moving value read in a recorded drawing once, with the place and what to do. It is guest
code, so it also works on a 0.5.0 host. With `@2` every build says once why a drawing does not follow, and when a value is at its
target at once because the host was told of it on its way. A debug build also says once when a drawing jumped because it was not known
in time how it follows.

## Cost

- **An open:** one recording, as for a still drawing. Nothing is sampled in a page's first frame, and nothing at all while every
  animation read has arrived. A gesture's field and an infinite animation never count as arrived: a drawing that reads one is sampled
  in the frames after the page has opened (each swipe row of a list, too), and again when what it captured changes.
- **A new target:** the block is sampled over the guest's next frames. All drawings of the page share one budget for each frame
  (`DrawingBudget`, 1 to 2.6 ms on a laptop); what was sent before stays on screen meanwhile. So to a new target a drawing sets off at
  least one frame late, a big one a few, and several together later still. The budget is counted in work, not in time, so a drawing
  arrives after the same number of guest frames on every run.
- **Never more than ten guest frames late.** If it is not known by then, the drawing is sent at its target, as on 0.5.0, and what is
  found after that is for the next target. It then stays at its target, also when that changes once more, until the host's animation
  is over: it does not go back on its way. A debug build reports such a jump once. Alone on a page all drawings of the table below
  are found in time. **A crowded page is not:** of eight small, different drawings that change together five jump the first time. Ten
  charts of 12 bars all jump the first time, and some of them the next times. A gesture or an infinite animation follows as soon as it
  is known.
- **The next targets inside the range seen so far:** the form is checked at a few points and used again.

  Guest time in Zipline's QuickJS on a Mac, median of 30 (a slow phone takes several times as long); in brackets how often the
  block ran. `:keliver-compose-bench:profileQuickJs -Pkeliver.guestProfile=true -PprofileArgs=drawings=1` repeats it:

  | | still drawing | first new target | its longest frame | next ones |
  |---|---|---|---|---|
  | a ring | 0.2 ms (1) | 2.8 ms (23) | 2.1 ms of 3 | 1.5 ms (6) |
  | a ring that appears above 0 and turns green at 0.9 | 0.2 ms (1) | 4.4 ms (31) | 2.6 ms of 3 | 1.6 ms (6) |
  | a needle (`sin`, `cos`) | 0.1 ms (1) | 2.7 ms (23) | 2.5 ms of 2 | 1.1 ms (6) |
  | 30 bars that grow together | 1.0 ms (1) | 13.9 ms (23) | 2.3 ms of 10 | 7.7 ms (6) |
  | 5 bars that grow one after another (`coerceIn`) | 0.2 ms (1) | 13.8 ms (49) | 2.0 ms of 10 | 2.3 ms (6) |
  | a colour | 0.1 ms (1) | 6.6 ms (43) | 2.6 ms of 4 | 4.3 ms (25) |
  | two values, one of them moving | 0.1 ms (1) | 2.9 ms (23) | 2.6 ms of 2 | 1.3 ms (6) |

  A frame that only samples takes 1 to 2.6 ms. The first and the last also record the drawing, and the last writes its form as JSON, in
  one piece (2.3 ms for 30 bars, against 1.0 ms for the same drawing still). **The floor** for a ring is about 1.5 ms, what "next ones"
  costs: the recording, a few runs that check, and the form's JSON. The 17 runs that see a band of 1/16 come on top; fewer would be
  cheaper and would miss wider bands.
- **A frame:** no guest work. The host makes one JSON literal for each changed number, and one new object for each command around
  one. Its replay then decodes **every** command of the drawing, as it does for each draw of any recorded drawing: 2 for the ring
  above, 30 for the 30 bars, and 41 for a chart with one moving line over 40 still ones. Keeping the decoded form of the still
  ones would need generated code that draws from decoded values; the replay has none today. A drawing with many still commands is
  cheaper with those in a `Canvas` of their own.
