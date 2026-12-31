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

**Arithmetic.** Any function of one value, because it is sampled, not parsed: `+ − × ÷`, `lerp`, `coerceIn`, `min`, `max`, `sin`,
`cos`, `sqrt`, an easing. A number may follow **two** values when it is `A(x) + B(x) · g(y)` for either order (sums, products,
`centre + radius * cos(angle)`, `lerp(a, b, p) * q`). `size` is a constant of the recording, as today. A colour works channel by
channel: the value itself, `copy(alpha = …)`, `lerp(colour, colour, p)`.

**Control flow.** `if (sweep > 0f) drawArc(…)`, a colour that switches at 0.9: the block is cut where its commands change, and each
part has its own commands. At most 8 parts.

**Refused:** a loop whose count follows the value, text made from the value, a number that follows three values, a block that throws
in the animation's range, more than 96 trial runs for one recording (restarts included), a form that with the drawing is more than a
host reads (100,000 arrays and objects, 10,000 commands), state read in the block that changes on every frame. The drawing then stays at the target, as in
0.5.0, and **says so once, in every build**, naming the place, the value, the reason and what to do. It never throws: 0.5.0 screens
with such drawings run today. After three refusals in a row it is not tried again; a cause that passes (`Color.Unspecified` before a
picture has given its colour) does not count. For state that changes on every frame it is tried again after a second, and each time
after a pause twice as long, up to a minute.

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

A curve is within 1/2000 of a pixel at the checked values. For a colour input `i` is `[input,channel]` (0 alpha, 1 red,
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
  grows outwards: 160 at 360, 1000 at 2000. More than one animated value in one block: the same width, but a band that also needs
  another value in a band of its own may be missed.
- A condition that holds only where a value stands at its target (`if (p == 1f)`) is seen however narrow it is: that value is always
  looked at too. When it needs two values at their targets at once, it is drawn when both have arrived.
- A value first read at the moment its target changes jumps that once: the guest has seen one target only.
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
  come back. As an input it would need products of three values (`size.width * p`, with a second animation), which this form
  refuses, and two more sampled values in most drawings, on every open. If it is wanted, it comes as the new form above.
- **The host template** declares `@2` only when the Keliver libraries it is built with have it, so new tools do not make an app on
  the 0.5.0 libraries promise it.

## The message

Without `@2`, a debug build reports each moving value read in a recorded drawing once, with the place and what to do. It is guest
code, so it also works on a 0.5.0 host.

## Cost

- **An open:** one recording, as for a still drawing. Nothing is sampled in a page's first frame, and nothing at all while every
  animation read has arrived. A gesture's field and an infinite animation never count as arrived: a drawing that reads one is sampled
  in the frames after the page has opened (each swipe row of a list, too), and again when what it captured changes.
- **A new target:** the block is sampled over the guest's next frames. All drawings of the page share one budget for each frame
  (`DrawingBudget`, about a millisecond on a laptop); what was sent before stays on screen meanwhile. So a drawing sets off a few
  frames late, and more of them set off later still. The budget is counted in work, not in time, so a drawing arrives after the same
  number of guest frames on every run.
- **Never more than ten guest frames late.** If it is not known by then, the drawing is sent at its target, as on 0.5.0, and what is
  found after that is for the next target. Alone on a page all drawings of the table below are found in time. Ten charts of 12 bars
  that change together all jump the first time, and some of them the next times. A gesture or an infinite animation follows as
  soon as it is known.
- **The next targets inside the range seen so far:** the form is checked at a few points and used again.

  Guest time in Zipline's QuickJS on a Mac, median of 30 (a slow phone takes several times as long); in brackets how often the
  block ran. `:keliver-compose-bench:profileQuickJs -Pkeliver.guestProfile=true -PprofileArgs=drawings=1` repeats it:

  | | still drawing | first new target | its longest frame | next ones |
  |---|---|---|---|---|
  | a ring | 0.2 ms (1) | 1.5 ms (22) | 1.2 ms of 2 | 0.6 ms (4) |
  | a ring that appears above 0 and turns green at 0.9 | 0.2 ms (1) | 2.5 ms (31) | 1.3 ms of 2 | 0.8 ms (4) |
  | a needle (`sin`, `cos`) | 0.1 ms (1) | 1.2 ms (21) | 1.2 ms of 1 | 0.5 ms (4) |
  | 30 bars that grow together | 1.0 ms (1) | 12.5 ms (22) | 2.3 ms of 10 | 5.9 ms (5) |
  | 5 bars that grow one after another (`coerceIn`) | 0.2 ms (1) | 5.8 ms (37) | 1.4 ms of 6 | 1.1 ms (4) |
  | a colour | 0.1 ms (1) | 2.6 ms (26) | 1.4 ms of 2 | 0.8 ms (4) |
  | two values | 0.1 ms (1) | 2.1 ms (25) | 1.4 ms of 2 | 0.7 ms (4) |

  A frame that only samples takes 0.6 to 1.0 ms. The first and the last also record the drawing, and the last writes its form as
  JSON, in one piece (2.3 ms for 30 bars, against 1.0 ms for the same drawing still). **The floor** for a ring is about 0.6 ms, what
  "next ones" costs: the recording, a few runs that check, and the form's JSON. The 17 runs that see a band of 1/16 come on top;
  fewer would be cheaper and would miss wider bands.
- **A frame:** no guest work. The host makes one JSON literal for each changed number, and one new object for each command around
  one. Its replay then decodes **every** command of the drawing, as it does for each draw of any recorded drawing: 2 for the ring
  above, 30 for the 30 bars, and 41 for a chart with one moving line over 40 still ones. Keeping the decoded form of the still
  ones would need generated code that draws from decoded values; the replay has none today. A drawing with many still commands is
  cheaper with those in a `Canvas` of their own.
