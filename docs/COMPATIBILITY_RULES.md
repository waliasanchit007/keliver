# Compatibility rules after 0.5.0

For whoever changes Keliver itself.

Store apps stay on people's phones. A bundle published today must run on a host built months ago,
or that host must refuse it cleanly. Once `v0.5.0` is tagged, the generated locks are frozen and
these rules hold for every change.

Until then they may still be broken on purpose: no lock says `"frozen": true` yet, and they can be reset
(RELEASING.md, "Before the freeze"). No bundle carrying `keliver.compose` goes to a channel a 0.5
host reads before the freeze.

This page is about the **wire**: what hosts and bundles send each other. Source and binary API of
the Kotlin libraries is [`API_STABILITY.md`](API_STABILITY.md). The design and reasons are in
[`COMPOSE_GENERATOR_DESIGN.md`](COMPOSE_GENERATOR_DESIGN.md), §12 and §33.

"Checked by" names what fails when you break the rule. "Nothing" means only review stands there.

## What may never change

| Rule | Checked by |
|---|---|
| **A lock entry is never removed or renamed, and its tag and `since` level never change.** Tag and level counters never go back. | `checkAppendOnly` (`Lock.kt`), run at every generation and by `checkComposeApi` in CI. Tests: `GeneratorTest.lockIsAppendOnly`, `AppComponentsTest.aRemovedComponentFailsTheAppendOnlyCheck`, `OptionalGroupMoveTest` |
| Moving a declaration to another group is possible only while its lock is not frozen. A frozen lock never unfreezes. | `checkAppendOnly`; `OptionalGroupMoveTest.aMoveIsRefusedAfterTheFreeze`, `aFrozenLockNeverUnfreezes` |
| A group's dependency tag (core 10, coil 17, pickers 18, overlays 19) never changes, is never reused, and no group is removed. | The root lock; `GeneratorTest.aChangedRootDependencyTagFailsTheGuard`, `swappedDependencyTagsFailTheGuard`, `aRemovedGroupFailsTheGuardAndANewGroupIsAppended` |
| A widget, property, event or modifier in a schema is never removed, retagged or retyped. | `redwoodApiCheck` and `redwoodApiGenerate` against `keliver-api.xml` (`ApiTest`). **Deleting the XML and regenerating gets past it**, so review a regenerated file |
| A new field on an existing widget or modifier needs a default or a fallback. | `WireDefaults.kt` (`WireDefaultsTest`), with nine named exceptions from before the freeze. **Not for app components** |
| Property tags 1000 (`modifierEvent`) and 1001 (`windowBack`) of every generated widget are the generator's own events. They are never reused or given another meaning. | **Nothing in a lock**: they are constants of `Emit.kt`, visible in each `keliver-api.xml` |
| A new property of a hand-written extra (tags 500 and up) needs a default, and may not lose it. | `ExtrasLockTest.aNewMemberWithoutADefaultIsRefusedByName`, `aMemberAddedLaterWithoutADefaultIsRefusedEvenWhenTheLockAlreadyHasIt` |
| **Add no field under a level that already exists** (under `@1`, say). Anything new gets a higher level than the base branch has. | `scripts/keliver-lock-levels-check.py` in CI (self-test: `keliver-lock-levels-check-selftest.sh`). It refuses a new `since` at or below the base's level. **On a push to main it only reports after the merge** |
| **A value's JSON never changes meaning without a new level.** A named form (`@form name vN`) needs a golden at its version, and a recorded golden cannot change. | `FormsLockTest`; `FormGoldensTest`, `CoreFormGoldensTest`, `RevealFormGoldensTest` (15 forms) |
| A JSON string member of an extra (511 `actions`, 505 `transition`) keeps its declared `@jsonShape` line. Add a new member instead. | `ExtrasLockTest.aChangeOfAJsonInStringMembersShapeIsRefused`. **It locks the comment text only.** It cannot see the encoder or decoder |
| Any other JSON on the wire (no `@form`, no `@jsonShape`) only gains new keys, each with a default. | **Nothing** beyond codec tests that you can edit together with the code |
| A Zipline service between guest and host keeps its saved call ids. | `ziplineApiCheck` against each module's `api/zipline-api.toml` |
| The protocol's `Change` types (`create`, `property`, `modifier`, `add`, `move`, `remove`) are not added to, renamed or reshaped. A host cannot decode a `Change` it does not know. | **Nothing refuses a new one.** `ProtocolTest.changes` pins the JSON of the existing ones, and `apiCheck` makes a new class visible in the `.api` dump. Extend through widgets, modifiers and properties instead |

**If you must break one:** don't. Add a new entry (overload, extra, form version or service name)
beside the old one, and keep the host drawing the old one. If that is impossible, stop and ask the
owner: installed hosts and published bundles cannot be repaired.

## When a level goes up

You almost never type a level. The generator raises it.

- **A group** (core, coil, pickers, overlays, an app's components): one step per generation that
  appends anything.
- **Extras:** one step when an extra or a member of one is added.
- **Values:** one step when a producer or member is added, or a form's version is raised.

**By hand, in three cases:**

1. **A value's JSON changes** what a host would draw, without any new lock entry. Raise that form's
   `@form <name> vN` line, add its golden, then regenerate. Nothing notices if you forget, unless the
   change touches an existing golden.
2. **A host feature** (`keliver.<name>@N` in the templates' `HostFeatures.kt`) changes behaviour a
   guest depends on. `HostFeaturesTemplateTest` checks the declarations against each other. **It does
   not know that a behaviour changed.** A level never moves because a host renderer changed with the
   same wire.
3. **An existing widget becomes a window** (`Emitter.isWindow` starts to say yes to it). It then has
   the `windowBack` event, which no lock holds, so the generator raises nothing and a host of the old
   level would meet an event it does not know. Raise the group's level.

Never hand-edit a lock or a generated file. Merge the base branch, regenerate (`generateComposeApi`
in its own Gradle call), then check.

## What a raised level means for people's phones

**A host that is behind does not get the bundle.** Say this out loud before you raise one.

- The bundle's signed manifest carries `keliver.compose`, for example `10@19,extras@1,values@4`.
  The Gradle plugin derives it from what the guest was compiled against. The index copies it into
  `constraints.compose`.
- At lookup, the host **skips** an entry needing a level it lacks. It keeps the bundle it has, or takes
  an older entry it can run.
- At load (network or cache) it **refuses**: `compose refused: the bundle needs 18@3; this host has
  level 0`, reported as `compose-missing`.
- The rule is **whole levels**. A bundle built on a newer core is refused even if it uses none of the
  new things. The same holds for extras and values.
- Adding one defaulted property to an existing extra refuses every older host, though it could have
  ignored the field. The owner chose "refuse, not limit".
- So release order is: **ship the store app first**, then publish bundles that need it.
- Hosts from before this gate skip any entry with a constraint they do not know.

Checked by `ComposeGateTest` (it compiles the templates' `BundleIndex.kt`), `BundleIndexTest`, and
the manifest plugin's `FixtureTest`. `bridges` and `engine` work the same way (`BridgeGateTest`,
`EngineGateTest`). A guest built without the `dev.keliver.compose-manifest` plugin writes no
`keliver.compose` and a host admits it ungated (KNOWN_BUGS U50).

**Unknown things that get past the gate:** a host ignores an unknown widget, modifier, property or
children tag and reports it (`ProtocolMismatchHandlerTest`, `SchemaMismatchTest`). An unknown extra
**widget** instead throws and takes the content down.

## Bridges (an app's own native calls)

Their versions are the app author's job. See [`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md#raise-the-version).
**Nothing checks** that version 3 still honours version 2: a host compares contract shapes only when
the versions are equal.

## Locks at the freeze

RELEASING.md's rows F1–F6 freeze them and copy them to
`keliver-compose-generator/src/test/resources/product-0.5.0/`. `OptionalGroupMoveTest` and
`ExtrasLockTest` then hold every later lock append-only against those copies. **Before the copies
exist, those comparisons pass without comparing anything.**
