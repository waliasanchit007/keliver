# NF5 B5: the A12 kit for the production reveal

Status: draft (2026-12-22). Sections 1 and 2 say where the arms live and what they are; the run sheet is at the end.

## 1. Where the arms live (step 1, decided before code)

The kit must measure the PRODUCTION container: keliver-nav's kinds on the core group's root protocol, the retained
container of `keliver-compose-core-composeui`, and the real tap (`Modifier.revealsPrepared`, which only the core group
wires: `RevealClick.kt` is emitted for groups that list `RevealsPrepared`, and `gatea` does not). Four places were
compared:

| Place | Native, retained "as shipped" and prepared in ONE APK, same screens | Production container | Cost |
|---|---|---|---|
| the threeway bench as it is (`sample/threeway-guest`, `ThreewayActivity`) | yes (native and `retainhost`) | **no**: gatea's prototype container and hand-written frames; `revealsPrepared` does nothing there | 0 |
| the reference app (`reference/inventory/app-0.5`) | **no native arm**; one APK per bundle (the CI row rewrites `Main.kt` and republishes), a relay in the loop | yes | a driver for another app; no same-session comparison |
| a brand-new small guest and host | yes, if written | yes | a second driver, recorder, summary and run kit |
| **the threeway bench plus a second guest module on the core group** | **yes**: `form=native` is the existing native copy of the same screens; the new guest is the same `ThreewayScreens.kt` on the root protocol; the activity, driver, tap, recorder, summary and kit scripts are the existing ones | **yes** | small: one guest module, one host form, one app |

**Chosen: the last.** The bench already has what the comparison needs and what costs days to build: the native copy of
the screens (`ThreewayScreens.kt`, imports rewritten), a driver that taps at fixed positions and times the tap to the
drawn destination, and the kit shape of #531. It lacked the production guest. The new module `:threeway-core-guest`
takes the bench's `commonMain` and `ThreewayScreens.kt` **as they are** (a `srcDir`, no copy: one source for native,
gatea and core, so the numbers compare) and replaces only what is group-specific: the protocol factory (the root's),
the app's navigation (keliver-nav's `KeliverNavHost` with kinds, instead of the bench's `ThreewayStack`), and, on the
host, the widget system, the protocol and the **declared features** (chosen by `x=core`). Both guests are in the same
APK, so every arm is one `am start` away from the others, in one session.

What stays on the prototype group, on purpose: the B1 shell kit (`x=b1`) and A6's cached frame. They measure the guest's
composition cost, which does not depend on the group. This PR does not touch them.
