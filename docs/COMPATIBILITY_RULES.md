# Compatibility rules after 0.5.0

For whoever changes Keliver itself.

Store apps stay on people's phones. A bundle published today must run on a host built months ago,
or that host must refuse it cleanly. A new host must also still draw the bundles already published.
The generated locks were frozen for 0.5.0 (`"frozen": true`, with copies in
`keliver-compose-generator/src/test/resources/product-0.5.0/`), and these rules hold for every change. A lock is never reset
again. A bundle or a host built from `main` before the freeze fits no released one: build it again.

This page is about the **wire**: what hosts and bundles send each other. Source and binary API of
the Kotlin libraries is [`API_STABILITY.md`](API_STABILITY.md). The design and reasons are in
[`COMPOSE_GENERATOR_DESIGN.md`](COMPOSE_GENERATOR_DESIGN.md), §12 and §33.

Three words used below:

- **Lock:** a `*.lock.json` file in `keliver-compose-generator`. It records every tag and the level each one came with.
- **Level:** a number per lock. A bundle says which levels it needs, and a host which it has.
- **Released host:** a store app built with 0.5.0 or later, already on phones.

## What you may change

| Change | On released hosts |
|---|---|
| Guest-only code: a stub's body, a guest helper, an error message, KDoc | Nothing. The bundle brings its own guest code |
| How a host draws something, with the same wire | Nothing until the store app is updated. No level moves, so a guest cannot ask for the new drawing |
| Add a widget, overload, modifier, value producer, extra or group | The level goes up: **released hosts skip bundles built with it** ([below](#what-a-raised-level-means-for-peoples-phones)) |
| Add a property with a default to an existing entry | The same: the level goes up |
| Rename a property or event of a hand-written extra widget, keeping its tag | Nothing on the wire: widgets go by tag. **Never rename one of a generated widget** (the lock keeps it by name), nor a modifier's member (the wire keeps it by name) |
| Raise a value form's version (`@form name vN`) | The values level goes up: released hosts skip bundles built with it |

After any of these: merge the base branch, run `generateComposeApi` in its own Gradle call, then
`:keliver-compose-generator:checkComposeApi`, `redwoodApiCheck` and `apiCheck`. Never hand-edit a lock or a
generated file.

## What you must never change

"Checked by" names what fails in CI. "Nothing" means only review stands there.

### Tags and locks

| Rule | A change that breaks it | On phones, then | Checked by |
|---|---|---|---|
| **A lock entry is never removed or renamed. Its tags and its `since` level never change.** Counters never go back | Dropping an overload Compose removed; giving a widget a new tag | A new host cannot draw bundles already published, or draws another widget in its place | `checkAppendOnly` (`Lock.kt`), at every generation and in `checkComposeApi`. Tests: `GeneratorTest.lockIsAppendOnly`, `AppComponentsTest.aRemovedComponentFailsTheAppendOnlyCheck`. **Entries newer than the 0.5.0 copies: nothing**, if a bad merge drops one and you regenerate: review every line a lock loses |
| **Property, event and children tags are only appended**, and never retyped | Making property 3 an `Int` instead of a `String` | A value lands in the wrong property, or fails to decode and the screen's content goes down | `redwoodApiCheck` against `keliver-api.xml`. The locks hold the tags; they hold types only for extras and generated remote objects. **Regenerating a deleted XML gets past the first**: review the XML's diff |
| **The hidden event tags are reserved on every widget:** 1000 (`modifierEvent`: clicks, gestures and semantics actions of its modifiers) and 1001 (`windowBack`: back inside a window, a drawer's sheet or a search bar). Negative event tags are reserved on every widget | Using 1001 for another event | Taps or back do nothing, or reach the wrong handler | `ExtrasLockTest.theHiddenEventTagsAreReserved` |
| **The numbers of the hand-written remote types** (`HandWrittenRemoteTypes`, 1001 to 1008) **and of their members never change and are never reused.** They are not event tags, though some numbers are the same | Giving 1004 to another class | State or commands reach the wrong object | `HandWrittenRemoteTypesTest` for the numbers. **Their members' numbers: nothing** |
| A group's dependency tag (core 10, coil 17, pickers 18, overlays 19) never changes and is never reused. No group is removed | Swapping two groups' tags | Every widget of the group becomes unknown, or another group's | `checkRootAppendOnly` (`Root.kt`); `GeneratorTest.aChangedRootDependencyTagFailsTheGuard`, `swappedDependencyTagsFailTheGuard`, `aRemovedGroupFailsTheGuardAndANewGroupIsAppended` |
| A declaration never moves to another group once its lock is frozen. A frozen lock never unfreezes | Moving a date picker from pickers to core | Published bundles name a tag the new host no longer has | `OptionalGroupMoveTest.aMoveIsRefusedAfterTheFreeze`, `aFrozenLockNeverUnfreezes` |

### Fields and levels

| Rule | A change that breaks it | On phones, then | Checked by |
|---|---|---|---|
| **Add nothing under a level that already exists** (under `@1`, say). Anything new gets a higher level than the base branch has | Two pull requests both add a property at level 2 | A host with only the first says "level 2" and takes a bundle that needs the second. The property is ignored; an unknown widget takes the content down | `scripts/keliver-lock-levels-check.py` on pull requests. **On a push to main it only reports after the merge** |
| **A field added to an existing entry needs a default** | A required `elevation` on an existing modifier | A new host cannot decode bundles built before it: the content goes down | `WireDefaults.kt` (`WireDefaultsTest`), with nine named exceptions from before the freeze. Extras: `ExtrasLockTest.aNewMemberWithoutADefaultIsRefusedByName`. **Not checked for app components** |
| **A default that a guest leaves out is final:** never added later, never taken away, never given another value. That is a modifier member's, a widget parameter's whose default is an expression, a `*Defaults` factory's, and a recorded value's or scope member's | `enabled = true` becomes `enabled = false` | A released host fills in its own default and does the opposite. If it has none, the content goes down | The locks record each one's text (`defaults`; `value` in the extras' lock), and the generator refuses another text or none: `DefaultsLockTest`; extras (modifiers): `ExtrasLockTest.aModifierExtrasChangedDefaultIsRefused`, `theLockRecordsEachMembersDefault`. Added later, extras: `theLockIsAppendOnlyFromTheFrozenCopy` (after the freeze). A lock merged wrongly: `keliver-lock-levels-check.py` compares every one with the base branch's. The same value written differently: list it in the config's `sameDefaults`; to keep the old value: `defaultOverrides` (not for a factory). A change that is meant (the old value was a bug): `changedDefaults`, `{"<entry>#<parameter>": {"text": …, "reason": …}}`, which the lock keeps; released hosts still draw the old value. An extra has no such way: add a new member. **Not checked: a name whose own value changes in Compose (`ButtonDefaults.shape`), and app components** |

### JSON inside values

| Rule | A change that breaks it | On phones, then | Checked by |
|---|---|---|---|
| **A value's JSON never changes without a level you raise by hand** ([how](#when-a-level-goes-up)) | A brush sends `"to"` where it sent `"end"` | Released hosts take the bundle, as no level moved, and draw a stand-in | Forms with a `@form` line: `FormsLockTest`, `FormGoldensTest`, `CoreFormGoldensTest`, `RevealFormGoldensTest`. They notice only what a golden contains. **Any other JSON: nothing** |
| A recorded golden never changes, and a form is never removed | Editing `forms.goldens.json` to make a test pass | As above | `FormsLockTest.aFormNeedsAGoldenAtItsVersionAndARecordedGoldenCannotChange`; `keliver-lock-levels-check.py` against the base branch |
| **A value decoder never throws on a name or key it does not know.** It draws a stated stand-in and reports it once | A `when` that ends in `error(...)` | One new name in a bundle takes the content down | `UnknownFormsAreNeverThrownTest`, `UnknownFormTest`, `UnknownNamesAreReportedTest`. Per-frame forms are refused whole and draw their fallback value |
| **The names a guest writes beside the arguments of a recorded text style's calls never change:** `name` on call 553 (a registered font), `alignment`, `trim`, `mode` on 671 (a `LineHeightStyle`), `theme` on 533 and 534 (a theme style, or `LocalTextStyle`), and beside it `up` (how many places further out a `LocalTextStyle` was read: each library slot, `MaterialTheme`, `ProvideTextStyle` or provided content colour or text style is one; -1 is a place that is not around the drawing) and `known` (the names of the arguments the screen did not set). **A host with the style uses its own for every argument in `known`, and lets every other argument win over its style; a host without the style draws them all.** A guest names in `known` each argument it only knows. 0.5.0 does not read these names and draws the arguments alone, so they moved no level. A host never refuses a name it does not know there, nor one in `known` | Sending the font's name as `family`; sending a theme's size without naming it in `known` | Released hosts draw the default font and say nothing; they draw the size of another theme, or of the theme before it changed | `DrawnTextWireTest` (the names), `DrawnTextStyleTest` and `DrawnTextTest` (what wins), `DrawnTextOn050Test` (0.5.0's published classes) |
| A new name inside a value (a shape, a colour, an arrangement) is a change of its JSON | A new `*Defaults` shape name with no level | A stand-in, reported once (`UnknownNamesAreReportedTest`) | **Nothing**. The two such names 0.5.0 ships with are accepted (KNOWN_BUGS U60) |
| **Which slots are places never changes for an existing widget** (a Button's content is one, a Row's is none), nor does the meaning of `up`: how many places further out than its widget a colour, text style or `*Defaults` value was read (design §51) | A Row's content becomes a place; a theme scope (widget 511) stops being one | A colour or text style read outside a slot and used inside it is another one, silently | `PlacesEmitTest.aSlotNeverStartsOrStopsBeingAPlace`, against `place-slots.txt` (review every line that changes), and `guestAndHostCountTheSameSlots`. `PlacesTest` for `up`. **The slots of extras: nothing** |
| A JSON string member of an extra keeps its declared `@jsonShape` line. Add a new member instead | A new key in modifier 511's `actions` | Released hosts miss it, or misread the string | `ExtrasLockTest.aChangeOfAJsonInStringMembersShapeIsRefused`. **It locks the comment's text**, not the encoder or decoder |

### The protocol

| Rule | A change that breaks it | On phones, then | Checked by |
|---|---|---|---|
| **Never add a `Change` type.** The six (`create`, `property`, `modifier`, `add`, `move`, `remove`) keep their names and fields. Extend with a widget, a modifier or a property | A `replace` change that saves two messages | A released host cannot decode the batch, and no level stops the bundle: the content goes down | `ProtocolTest.changeTypesAreFinal`, `ProtocolTest.changes` |
| The root ids (node 0, children 99999) and an event's JSON never change | Renaming an event's `args` field | Nothing draws, or taps are lost | `ProtocolTest.constants`, `eventNonEmptyArgs` |
| **A host report is one event: tag -1000, args `[-1 - w0, -1 - w1, …, handle]`.** All are `Int`s; each word is 0 or more before encoding; one handle, 0 or more, stands last. Words keep their place, unit and packing. New words are only appended; a new meaning is a new kind. Reports without a kind word never get one. Acknowledgement status 3 is never used. Guests read single `Int`s on tag 1000 for ever. An acknowledgement report holds acknowledgements only: every word is one | A float, string or second handle in the args; a word inserted before others | Bad args: released bundles drop the report and say "unknown event -1000"; positions, drags and scroll values stop. Inserted word: read as another value, silently | `DefaultGuestProtocolAdapterTest`, `FastGuestProtocolAdapterTest`, `ReportUiEventTest`, `HostReportsTest`. Word order and meaning: **nothing** |
| A Zipline service between guest and host keeps its functions' signatures | A new parameter on a host service's function. **A new function is unsafe too:** a released host lacks it, and no level stops the bundle. Use a new service, or a new host feature that the guest asks about before it calls (`HostHttpProvider.executeWithProgress`, `keliver.hostHttp@3`), or handle the failed call | The guest's call fails | `ziplineApiCheck` against each module's `api/zipline-api.toml`, until someone runs `ziplineApiDump`, which accepts either change |
| **A limit on what a host takes from a guest is never lowered, and a weight it counts with never raised:** the weight of a path in the widget tree (`TreeWeights`: widget 14, modifier element 3, a drawing layer 11, so a widget weighs the larger of 14 and 11 per layer its host code nests and an element that makes layers 11 per layer, each member's layer count as its schema's `@DrawingLayers` says in 0.5.0, at most 1,134, and the stack formula, which gives 1,134 at 8 MB and from 2,091,096 bytes up, 559 at an iPhone's default 1,032,192 bytes and for a stack the host cannot read; an app's own `maxTreeWeight` too, once released), the widgets of a session (100,000), the children of a widget (10,000), the depth of a value (100) and the reader's nesting (400 levels), a recording's draw commands (10,000) and arrays or objects (100,000), lazy positions (1,000,000), sticky headers (10,000, past which the first ones stick), annotations (10,000), keyboard default actions run in a frame (8), and an icon's paths and groups (1,000), group depth (32), path text (100,000) and gradient colours (1,000), and gradient coordinates (±1e9 px); from 0.5.1 a picture of the bundle (4 MiB a file, 8,000,000 pixels each, 32,000,000 for all that are on screen together) | A path limit of 800 where 0.5.0 has 1,134, after a new measurement; an app that sets `maxTreeWeight` in one release and leaves it out in the next | After the app's update a bundle that ran before is refused and its screen ends, or draws without the part past the limit. No level stops the bundle | `HostLimitsAreNeverLoweredTest` (keliver-compose-core-composeui; `theDrawingLayersOfEveryMember` pins each member's count by tag) and `ValueLimitsAreNeverLoweredTest` (keliver-compose-values). A member without `@DrawingLayers`: the generator (a generated member in neither of its config's `drawingLayers` lists) and `DrawingLayersTest` (keliver-compose-generator). The ranges that sizes and numbers are brought into, and an app's own `maxTreeWeight`: **nothing**. Raising a limit is allowed, but hosts released before keep theirs: a screen that needs the new one ends there. **A layer found later cannot be added:** a member the table calls plain (or gives fewer layers than its host code nests) keeps its weight, since raising it would refuse trees that released hosts take. That is what the margin of two is for: a path may hold 103 layers (1,134 / 11) where Android's drawing thread draws 214, and the other half covers the window's and the platform's layers above the root and layers the table missed. A new member declares its layers before its first release. **An app component's count is in its lock:** `@KeliverAppComponent(drawingLayers = n)` (2 when left out) is recorded per entry in `keliver-app.lock.json`, and the generator refuses a raise after it is recorded and allows a lower count (`AppComponentsTest`). **A protocol generated by older tools answers 0 layers** for every member (the interface's default), so a host built from it weighs 14 and 3 and has no drawing-thread protection until the app regenerates with 0.5.0's tools |
| **A command added to a hand-written state object (a text field's, focus, a list's, scroll) gets a host feature of its own**, which the guest asks about before it sends the command and does without where it is missing. A generated state object needs none: its commands are in the lock and raise the level | A new focus command sent under `keliver.focus@1` | The bundle is taken, as no level moved, and the host answers only after the call: "unknown command …: this host does not have it". Where nobody waits for the answer, nothing happens and nobody is told | **Nothing** |
| The name a service is bound under never changes (`HostHttp`, `HostSqlDriver`, `storage`, `PortalPresenter`) | Renaming `HostHttp` in the host templates | The guest does not find the service | `HostPermanentNamesTest.theServicesAGuestFindsByName`. `KeliverTrace` is not in it: only debug and benchmark builds bind it |
| **A storage or SQL call that the host refuses, or ends, throws an exception whose message begins `HostStorage refused:`, `HostSqlDriver refused:` or `HostSqlDriver ended the statement:`, for ever.** That text is all a guest can tell it by. The guest gets a `ZiplineException`, whose message has the host's class name before that text, on the same first line, and the host's stack frames after it: `java.lang.IllegalArgumentException: HostSqlDriver refused: …` from Android, `kotlin.IllegalArgumentException: …` from iOS. So a guest looks for the text in the first line (`"HostSqlDriver refused:" in e.message.orEmpty().lineSequence().first()`); `startsWith` never matches. The class name, and what follows the text, may change | Rewording `refused` to `rejected` | A published bundle that tells a refusal from a database that failed takes the one for the other | `HostRefusalTextsTest` for all three on both platforms, `SqlHostStorageTest` for storage, `HostRefusalInGuestTest` for what a real guest gets from a JVM host. The class name from iOS: **nothing** |
| **A host declares a service's feature only while it binds the service.** `keliver.hostHttp@2` and `@3` are declared while an API base is set (`HostFeatures.declaredWith`) | A feature declared always, for a service that a setting switches off | The guest is told yes, and its call fails | `HostFeaturesTemplateTest`, `HostServicesFeatureTest` for HTTP. A new service that depends on a setting: **nothing** |

### What a build writes into a guest

`keliver-saved-enums-compiler`, applied by the Gradle plugin, writes calls to `keliver-treehouse-guest` into a guest's own code. An app may
have the plugin at one version and the library at another, and a published library may already hold such calls.

| Rule | A change that breaks it | In a build, then | Checked by |
|---|---|---|---|
| **`registerSavedEnum(String, KClass, () -> Array)` is never changed or removed.** Add a function with a new name | A fourth parameter | An older plugin warns and registers nothing: every enum in a `rememberSaveable` needs a `Saver`. A library compiled before no longer links | `apiCheck` (`keliver-treehouse-guest.klib.api`) shows it; an overload beside it is harmless: `FixtureTest.aProductionGuestKeepsItsEnumsUnlessTheSwitchIsOff` |
| **A file of the bundle is a module that sets `globalThis.keliverFiles["<sha256>"]` to the file's base64 text**, and `keliver-treehouse-guest` reads it there (`AppLifecycle.bundledFile`, design §61). Add another way beside it | The library reads another name | A bundle built with an older plugin and the newer library has no pictures: their space stays empty, and the host says so once | `GuestLimitsAppTest.theHostReadsAFileOfTheBundleFromTheRunningGuest` (the library's side), `PicturesFixtureTest` (the plugin's) |

**If you must break one:** don't. Add a new entry (overload, extra, form version or service name)
beside the old one, and keep the host drawing the old one. If that is impossible, stop and ask the
owner: installed hosts and published bundles cannot be repaired.

## When a level goes up

You almost never type a level. The generator raises it.

- **A group** (core, coil, pickers, overlays, an app's components): one step per generation that
  appends anything.
- **Extras** (hand-written widgets and modifiers, tags 500 and up): one step when an extra or a member of one is added.
- **Values:** one step when a producer or member is added, or a form's version is raised.

**By hand, in three cases:**

1. **A value's JSON changes** what a host would draw, without any new lock entry. Raise that form's
   `@form <name> vN` line, add its golden to `forms.goldens.json`, then regenerate. Give a value that has no
   `@form` line one first. Nothing notices if you forget, unless the change touches an existing golden.
2. **A host feature** (`keliver.<name>@N` in the templates' `HostFeatures.kt`) changes behaviour a
   guest depends on. `HostFeaturesTemplateTest` checks the declarations against each other. **It does
   not know that a behaviour changed.** A level never moves because a host renderer changed with the
   same wire.
3. **An existing widget becomes a window** (`Emitter.isWindow` starts to say yes to it), or is added to a
   group's `contentBack` list. It then has the `windowBack` event, which no lock holds, so the generator raises nothing and a host of the old
   level would meet an event it does not know. Raise the group's level.

## What a raised level means for people's phones

**A host that is behind does not get the bundle.** Say this out loud before you raise one.

**What the person sees:**

- The app works, and keeps showing the last bundle it could run. New screens and fixes do not arrive until
  they update the app from the store.
- On a first start with no older entry to fall back to: the app's own "unavailable" view, or by default "No bundle".

**What the author reads:**

- When the index says the bundle is too new (the normal case), the host skips it and **reports nothing**.
  Only a host with nothing else to show reports `no-bundle`. So a release that reaches few phones is the sign to look for.
- When a bundle is refused as it loads (network or cache), the host's log says
  `compose refused: the bundle needs 18@3; this host has level 0`, and the report's reason is `compose-missing`.

**So the release order is: ship the store app first, then publish bundles that need it.**

How it is decided:

- The bundle's signed manifest carries `keliver.compose`, for example `10@19,extras@1,values@4`.
  The Gradle plugin derives it from what the guest was compiled against. The index copies it into
  `constraints.compose`.
- The rule is **whole levels**. A bundle built on a newer core is refused even if it uses none of the
  new things. The same holds for extras and values.
- Adding one defaulted property to an existing extra refuses every older host, though it could have
  ignored the field. The owner chose "refuse, not limit".
- Hosts from before this gate skip any entry with a constraint they do not know.
- A 0.5 host refuses a bundle with no `keliver.compose` (reason `compose-legacy`): the guest was built without
  the `dev.keliver.compose-manifest` plugin. A 0.4 host takes it.

Checked by `ComposeGateTest` (it compiles the templates' `BundleIndex.kt`), `BundleIndexTest`, and
the manifest plugin's `FixtureTest`. `bridges` and `engine` work the same way (`BridgeGateTest`,
`EngineGateTest`).

**Unknown things that get past the gate:** a host ignores an unknown modifier, property, event or
children tag and reports it once (`schema-mismatch`; `SchemaMismatchTest`). An unknown **widget** is reported too,
but the next change that names it fails and takes the content down. Only a widget of an optional group the
host was built without keeps its place and draws nothing (`AbsentGroupTest`).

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
| `lastGoodRecordUrl`, with `-<key>` (Android) | the URL the four names beside `lastGoodManifestUrl` were recorded for, written with them. When `lastGoodManifestUrl` holds another, a host before the record wrote last, and the four are removed at the next start; so are four names without this one (hosts built from this repository before 0.5.0) | the four names are taken for another host's: a start without them |
| `lastGoodRecord`, with `-<key>` (iOS) | the same five, in one value: `1` (its format), the sequence, the sha256, the engine, the module digest and the URL, on lines of their own. `lastGoodManifestUrl` stays beside it with the same URL, for a host before the record; when it holds another URL, or there is no record, such a host wrote last, and the five names above are read | the same |
| `highestSequence`, with `-<key>` | the rollback floor | the protection: an older signed release runs again |
| `crashLedger`, `crashCandidate`, `crashHealthy`, each `-<key>` | crash rollback's records: `2;trial;failures;running;setAside;healthy;pid;markedAt` (a `1;` record is still read), and a kept release as `sequence`, URL and manifest on lines of their own | a release that was set aside is tried again, and there is none to go back to |
| `startPolicyOverride`, `newestSeenSequence`, `checkedChannel`, each `-<key>` | what the last lookup said about the start | one start by the app's own setting |
| `startUnfinished`, with `-<key>` | the starts in a row that ran a stored release and ended before their lookup did: `1;count;pid;markedAt` (pid and time 0 on iOS); no value: none | two more starts in which a stored release that ends the app keeps a newer one out |
| `crashLate`, with `-<key>` (0.5 line) | the kept manifest of a release that loaded for a later start, written as `crashHealthy` is | that release cannot be gone back to when its first start reads the cache |
| `guestWipes`, `guestWipeUnfinished`, `guestWipeDatabaseGone` (0.5 line) | how many times the guest's data was wiped, whether the last wipe has yet to finish, and whether only images or saved frames are left of it | a wipe that was cut short is not finished, and a frame saved before a wipe may show; without the third alone, the next start deletes the database a new guest has written |
| `installId` | staged rollouts and reports | the install's place in every rollout |
| `writtenAt` (Android) | another number in each write that Android might skip because nothing in it changed; no host reads it | nothing |
| `keliver-frames`, files `*.klvf` that begin with `KLVF` and a version byte (1) | saved first frames: Android `noBackupFilesDir`, iOS `Library/Caches` | one start without a frame; another format raises the version |
| `keliver-state 1`, under the key `dev.keliver.guestState` | the guest's state in the activity's saved state | what a screen had saved; another format raises the number |
| `bundles/index.json`, `bundles/latest`, `bundles/events` | what a host asks its bundle server for | every server already set up |
| `keliver.sequence`, `keliver.channel`, `keliver.requires`, `keliver.engine`, `keliver.bridges`, `keliver.compose`, `keliver.app` | a manifest's signed metadata | the check each one is for |
| `sequence`, `channel`, `bridges`, `engine`, `compose`, `app` | the items of `keliver.requires`: the checks a host says it makes | every bundle that requires the item: the hosts refuse it |
| `keliver-ed25519-<16 hex>` (the public key's first digits), `portal-ed25519` (always last) | the signatures of a manifest, each found by its key's name ([`KEY_ROTATION.md`](KEY_ROTATION.md)) | every new bundle: installed hosts refuse it |
| `format`, `entries`, `startPolicy`; of an entry `sequence`, `channel`, `constraints`, `widgetVersion`, `capabilities`, `manifest`, `manifestSha256` | the fields of `index.json` that a host reads | every new bundle: installed hosts find none (`startPolicy`: the release owner's override) |
| `rollout`, `minHostVersion`, `maxHostVersion`, `bridges` (`min`, `shape`), `engine`, `compose`, `requires` | an entry's `constraints` | the entry: a host skips one with a constraint it does not know |
| `keliver.nav.retainedContainer@2`, `keliver.nav.reveal@1`, `keliver.schemaMismatchReports@1`, `keliver.recordedDraw@1`, `keliver.focus@1`, `keliver.animatedContent@1`, `keliver.sharedTransition@1`, `keliver.themeSnapshot@1`, `keliver.hostSignals@1`, `keliver.hostHttp@2`, `keliver.hostHttp@3`, `keliver.hostStorage@1`, `keliver.hostSql@1`, `keliver.backGesture@1`, `keliver.drawnText@1`, `keliver.cachedFrame@1`; `keliver.ownPictures@1` (declared by the library itself, from 0.5.1); `keliver.compose.<group>@N` | what a host tells a guest it can do. A higher level is added; one that is declared stays | the feature, in every published bundle that asks for it: the guest does without, or refuses the call |

An app's bridge cannot take one of the service names, or one that begins with `Keliver`: the host refuses it, so
**a new name a host binds takes it from the apps that use it already**. `storage` did on the 0.5 line
([`DEVICE_HOST.md`](DEVICE_HOST.md), "An app that bound its own storage"); a name that begins with `Keliver` would not have.
Names that only a debug build reads (the bundle server set on the phone, the debug link) are not in the table and may change.

Checked by `HostPermanentNamesTest`, which reads the hosts as they are scaffolded for 0.5 and this table.

## Locks at the freeze

RELEASING.md's rows F1–F6 freeze them and copy them to
`keliver-compose-generator/src/test/resources/product-0.5.0/`. `OptionalGroupMoveTest` and
`ExtrasLockTest` then hold every later lock append-only against those copies. **Before the copies
exist, those comparisons pass without comparing anything.** Never edit or delete a copy.

The strings themselves are held the same way. `ReleasedStringsTest` (core-composeui) decodes every line of
`released/released-strings.jsonl` with the host's reader; a new form or kind adds a line, and RELEASING.md's F3a copies the
file, after which a line of the copy is final: `scripts/keliver-lock-levels-check.py` compares it with the base branch as
it does the locks. `ReleasedCommandsTest` (core-composeui) reads the hand-written objects' commands and `init` keys as literals. `HandWrittenMemberNumbersTest` (values)
fixes the member numbers of the hand-written state objects, and `ReleasedHostReportsTest` (core-compose) the host's reports
as a guest reads them.
