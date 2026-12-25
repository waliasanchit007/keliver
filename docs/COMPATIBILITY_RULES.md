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
| A new property of a hand-written extra (tags 500 and up) needs a default, and may not lose it. | `ExtrasLockTest.aNewMemberWithoutADefaultIsRefusedByName`, `aMemberAddedLaterWithoutADefaultIsRefusedEvenWhenTheLockAlreadyHasIt` |
| **Add no field under a level that already exists** (under `@1`, say). Anything new gets a higher level than the base branch has. | `scripts/keliver-lock-levels-check.py` in CI (self-test: `keliver-lock-levels-check-selftest.sh`). It refuses a new `since` at or below the base's level. **On a push to main it only reports after the merge** |
| **A value's JSON never changes meaning without a new level.** A named form (`@form name vN`) needs a golden at its version, and a recorded golden cannot change. | `FormsLockTest`; `FormGoldensTest`, `CoreFormGoldensTest`, `RevealFormGoldensTest` (14 forms) |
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

**By hand, in two cases:**

1. **A value's JSON changes** what a host would draw, without any new lock entry. Raise that form's
   `@form <name> vN` line, add its golden, then regenerate. Nothing notices if you forget, unless the
   change touches an existing golden.
2. **A host feature** (`keliver.<name>@N` in the templates' `HostFeatures.kt`) changes behaviour a
   guest depends on. `HostFeaturesTemplateTest` checks the declarations against each other. **It does
   not know that a behaviour changed.** A level never moves because a host renderer changed with the
   same wire.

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

## Names an installed host keeps

An app's next version finds what its last one left on the phone, and a published bundle finds its host's
services, by name only. A renamed one compiles, passes every other test, and loses the data on every phone.
Most of these names are in the 0.4 hosts people already have, so they hold **now**, not only from the freeze.
To change one, read the old name too and move what is there, as the database and the iOS bundle cache do.

`<key>` is `keliver-production-` and the first 16 hex digits of the public key. Every iOS key begins with
`keliver.` (`keliver.installId`).

| Name | Where | What a rename loses |
|---|---|---|
| `HostSqlDriver`, `HostHttp`, `storage` | the services a host binds for the guest (`storage` on the 0.5 line) | every published bundle that takes it |
| `PortalPresenter` | the service a host takes from the guest | every published bundle |
| `keliver_storage` (`name`, `value`) | the table behind `storage`, in the guest's database | what guests stored |
| `keliver/portal-app.db` in `noBackupFilesDir`; `databases/portal-app.db` with the backup switch | the guest's database, Android | the guest's data |
| `keliver-not-backed-up/portal-app.db` in Application Support; `portal-app.db` there with the switch | the guest's database, iOS | the guest's data |
| `<key>` | the directory of the downloaded bundles: Android `getDir(<key>)`, iOS Application Support | the bundles: a start without a network has none |
| `Library/Caches/<key>` | where iOS kept them before 0.5.0: a host looks there once and moves them | the same, for whoever updates from 0.4 |
| `keliver-production` | the app's name in that cache, by which its release is found there | the same |
| `keliver-host` | Android's preferences file; iOS uses the app's own `NSUserDefaults` | every row below it |
| `lastGoodManifestUrl`, `lastGoodManifestSha256`, `lastGoodEngine`, `lastGoodSequence`, `lastGoodModuleDigest`, each `-<key>` | what the cached release is | the start from the cache |
| `highestSequence`, with `-<key>` | the rollback floor | the protection: an older signed release runs again |
| `crashLedger`, `crashCandidate`, `crashHealthy`, each `-<key>` | crash rollback's records: `2;trial;failures;running;setAside;healthy;pid;markedAt` (a `1;` record is still read), and a kept release as `sequence`, URL and manifest on lines of their own | a release that was set aside is tried again, and there is none to go back to |
| `startPolicyOverride`, `newestSeenSequence`, `checkedChannel`, each `-<key>` | what the last lookup said about the start | one start by the app's own setting |
| `installId` | staged rollouts and reports | the install's place in every rollout |
| `keliver-frames`, files `*.klvf` that begin with `KLVF` and a version byte (1) | saved first frames: Android `noBackupFilesDir`, iOS `Library/Caches` | one start without a frame; another format raises the version |
| `keliver-state 1`, under the key `dev.keliver.guestState` | the guest's state in the activity's saved state | what a screen had saved; another format raises the number |
| `bundles/index.json`, `bundles/latest`, `bundles/events` | what a host asks its bundle server for | every server already set up |
| `keliver.sequence`, `keliver.channel`, `keliver.requires`, `keliver.engine`, `keliver.bridges`, `keliver.compose` | a manifest's signed metadata | the check each one is for |
| `sequence`, `channel`, `bridges`, `engine`, `compose` | the items of `keliver.requires`: the checks a host says it makes | every bundle that requires the item: the hosts refuse it |
| `keliver-ed25519-<16 hex>` (the public key's first digits), `portal-ed25519` (always last) | the signatures of a manifest, each found by its key's name ([`KEY_ROTATION.md`](KEY_ROTATION.md)) | every new bundle: installed hosts refuse it |
| `format`, `entries`, `startPolicy`; of an entry `sequence`, `channel`, `constraints`, `widgetVersion`, `capabilities`, `manifest`, `manifestSha256` | the fields of `index.json` that a host reads | every new bundle: installed hosts find none (`startPolicy`: the release owner's override) |
| `rollout`, `minHostVersion`, `maxHostVersion`, `bridges` (`min`, `shape`), `engine`, `compose`, `requires` | an entry's `constraints` | the entry: a host skips one with a constraint it does not know |
| `keliver.nav.retainedContainer@2`, `keliver.nav.reveal@1`, `keliver.schemaMismatchReports@1`, `keliver.recordedDraw@1`, `keliver.focus@1`, `keliver.animatedContent@1`, `keliver.sharedTransition@1`, `keliver.themeSnapshot@1`, `keliver.hostSignals@1`, `keliver.hostHttp@2`, `keliver.hostStorage@1`, `keliver.backGesture@1`, `keliver.cachedFrame@1`; `keliver.compose.<group>@N` | what a host tells a guest it can do. A higher level is added; one that is declared stays | the feature, in every published bundle that asks for it: the guest does without, or refuses the call |

An app's bridge cannot take one of the service names, or one that begins with `Keliver`: the host refuses it, so
**a new name a host binds takes it from the apps that use it already**. `storage` did on the 0.5 line
([`DEVICE_HOST.md`](DEVICE_HOST.md), "An app that bound its own storage"); a name that begins with `Keliver` would not have.
Names that only a debug build reads (the bundle server set on the phone, the debug link) are not in the table and may change.

Checked by `HostPermanentNamesTest`, which reads the hosts as they are scaffolded for 0.5 and this table.

## Locks at the freeze

RELEASING.md's rows F1–F6 freeze them and copy them to
`keliver-compose-generator/src/test/resources/product-0.5.0/`. `OptionalGroupMoveTest` and
`ExtrasLockTest` then hold every later lock append-only against those copies. **Before the copies
exist, those comparisons pass without comparing anything.**
