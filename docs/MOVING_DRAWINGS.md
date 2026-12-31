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
in the animation's range, more than 400 trial runs. The drawing then stays at the target, as in 0.5.0, and **says so once, in every
build**, naming the place, the value, the reason and what to do. It never throws: 0.5.0 screens with such drawings run today.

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
2 green, 3 blue). At rest the host draws the still drawing itself, to the last digit. The range sampled is the targets seen so
far, plus what the animation adds outside them: 5% and the overshoot for a spring, half the way for an easing that leaves 0..1.
Beyond it a curve goes on straight.

**Limits.** A spike between two samples is not seen, as in §37. A value first read at the moment its target changes jumps that
once: the guest has seen one target only. On Kotlin/JS a condition such as `p >= 0.9f` may change one `Float` later.

## Compatibility

- **No lock level moves.** A new host feature, **`keliver.recordedDraw@2`** (it requires `@1`), says that the host evaluates the
  form. The guest asks at run time. Naming a new form raises no level (`FormsLock.withForms`).
- **A bundle that does not use this** sends the same bytes, has the same `keliver.compose`, and runs on 0.5.0.
- **A bundle that uses it runs on a 0.5.0 host too.** That host does not declare `@2`, so the guest sends exactly 0.5.0's bytes:
  the drawing at its target, correct at rest. It is not skipped by level, because a still drawing is right and a missing bundle is
  not. If the command reached such a host anyway, the host would skip it and report it.
- **An old bundle on a new host** never sends the command.
- **The host template** declares `@2` only when the Keliver libraries it is built with have it, so new tools do not make an app on
  the 0.5.0 libraries promise it.

## The message

Without `@2`, a debug build reports each moving value read in a recorded drawing once, with the place and what to do. It is guest
code, so it also works on a 0.5.0 host.

## Cost

- **An open:** one recording, as for a still drawing, when the value has had one target only: nothing can move yet, so nothing is
  sampled. The first new target, or an infinite transition, samples.
- **The next targets inside the range seen so far:** the form is checked at a few points and used again.

  Guest time in Zipline's QuickJS on a Mac, median of 30 (a slow phone takes several times as long); in brackets how often the
  block ran. `:keliver-compose-bench:profileQuickJs -Pkeliver.guestProfile=true -PprofileArgs=drawings=1` repeats it:

  | | still drawing | first new target | next ones |
  |---|---|---|---|
  | a ring | 0.2 ms (1) | 3.7 ms (13) | 1.1 ms (3) |
  | a ring that appears above 0 and turns green at 0.9 | 0.2 ms (1) | 12 ms (46) | 1.5 ms (5) |
  | a needle (`sin`, `cos`) | 0.1 ms (1) | 2.2 ms (13) | 0.7 ms (3) |
  | 30 bars that grow together | 1.0 ms (1) | 40 ms (13) | 12 ms (3) |
  | 5 bars that grow one after another (`coerceIn`) | 0.2 ms (1) | 74 ms (203) | 2.2 ms (3) |
- **A frame:** no guest work. The host allocates the changed numbers only (one JSON literal and its text each); the commands around
  them are the same objects.
