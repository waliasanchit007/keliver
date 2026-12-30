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
NUMBER  = 5 | {"i":input,"f":CURVE} | {"i":x,"j":y,"a":CURVE,"b":CURVE,"g":CURVE}                (a(x) + b(x)·g(y))
CURVE   = {"x":[cuts…]?,"p":[PIECE…]}    PIECE = [c] | [c,slope] in x | [c0,c1,c2,c3] in x − the piece's start
```

A straight line is exact. Other curves are cubics within 1/2000 of a pixel at the checked points. For a colour
input `i` is `[input,channel]` (0 alpha, 1 red, 2 green, 3 blue). Outside the sampled range (half its width beyond the targets
on each side, for a spring's overshoot) a curve continues straight.

**Between the points** the guest does not look. A spike narrower than the samples is not seen: the same limit as §37's.

## Compatibility

- **No lock level moves.** A new host feature, **`keliver.recordedDraw@2`** (it requires `@1`), says that the host evaluates the
  form. The guest asks at run time. Naming a new form raises no level (`FormsLock.withForms`).
- **A bundle that does not use this** sends the same bytes, has the same `keliver.compose`, and runs on 0.5.0.
- **A bundle that uses it runs on a 0.5.0 host too.** That host does not declare `@2`, so the guest sends exactly 0.5.0's bytes:
  the drawing at its target, correct at rest. It is not skipped by level, because a still drawing is right and a missing bundle is
  not. If the command reached such a host anyway, the host would skip it and report it.
- **An old bundle on a new host** never sends the command.

## The message

Without `@2`, a debug build reports each moving value read in a recorded drawing once, with the place and what to do. It is guest
code, so it also works on a 0.5.0 host.

## Cost

- **An open:** one recording, as for a still drawing, when the value has had one target only: nothing can move yet, so nothing is
  sampled. The first new target, or an infinite transition, samples: about 10 runs for straight lines, 20 to 60 with a clamp or
  a sine, about 25 more for each cut.
- **The next targets inside the range seen so far:** the form is checked at a few points (about 5 runs) and used again.
- **A frame:** no guest work. The host allocates the changed numbers only (one JSON literal and its text each); the commands around
  them are the same objects.
